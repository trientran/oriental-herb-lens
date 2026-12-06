#!/usr/bin/env python3
"""Updates the App Store listing in every language at once, like the Play listing upload.

Reads the texts kept in the repository:
  app-store-screenshots/description-all-languages.txt        description
  app-store-screenshots/subtitle-keywords-all-languages.txt  subtitle and keywords
  release-notes/<version>/app-store-whats-new.txt            What's New in This Version
  release-notes/<version>/app-store-promotional-text.txt     promotional text

compares them with App Store Connect and prints what would change. Nothing is written unless
--apply is given. With --apply it creates the version if it doesn't exist yet, adds the languages
the listing doesn't have (name "Med Herb Lens", the subtitle, the privacy policy and support URLs;
screenshots fall back to the primary language's), updates the fields that differ, and with
--build selects that build for the version. With --submit as well, it then submits the version
for review, once every language went through and a build is selected; the review note and
contact details are the ones already in App Store Connect.

Environment: ASC_KEY_ID, ASC_ISSUER_ID and ASC_KEY_PATH (the .p8), as for
revoke_ci_certificates.py. Standard library and the openssl command-line tool only.

  python3 tools/publish_app_store_listing.py --version 2.6              # dry run
  python3 tools/publish_app_store_listing.py --version 2.6 --build 310 --apply
  python3 tools/publish_app_store_listing.py --version 2.6 --build 310 --apply --submit
"""

import argparse
import json
import os
import re
import sys
import urllib.error
import urllib.request
from pathlib import Path

from revoke_ci_certificates import token

API = "https://api.appstoreconnect.apple.com/v1"
ROOT = Path(__file__).resolve().parent.parent
BUNDLE_ID = "com.uri.lee.dl"
APP_NAME = "Med Herb Lens"
SITE = "https://med-herb-lens.pages.dev"
PRIVACY_URL = f"{SITE}/pages/privacy-policy"

# App Store language names, as the text files use them, to App Store Connect locale codes
LOCALES = {
    "Arabic": "ar-SA", "Bangla": "bn-BD", "Catalan": "ca", "Chinese (Simplified)": "zh-Hans",
    "Chinese (Traditional)": "zh-Hant", "Croatian": "hr", "Czech": "cs", "Danish": "da",
    "Dutch": "nl-NL", "English (Australia)": "en-AU", "English (Canada)": "en-CA",
    "English (U.K.)": "en-GB", "English (U.S.)": "en-US", "Finnish": "fi", "French": "fr-FR",
    "French (Canada)": "fr-CA", "German": "de-DE", "Greek": "el", "Hebrew": "he", "Hindi": "hi",
    "Hungarian": "hu", "Indonesian": "id", "Italian": "it", "Japanese": "ja", "Korean": "ko",
    "Malay": "ms", "Malayalam": "ml", "Marathi": "mr", "Norwegian": "no", "Polish": "pl",
    "Portuguese (Brazil)": "pt-BR", "Portuguese (Portugal)": "pt-PT", "Romanian": "ro",
    "Russian": "ru", "Slovak": "sk", "Slovenian": "sl", "Spanish (Mexico)": "es-MX",
    "Spanish (Spain)": "es-ES", "Swedish": "sv", "Thai": "th", "Turkish": "tr",
    "Ukrainian": "uk", "Urdu": "ur", "Vietnamese": "vi",
}

# Languages the app and its text files have that the App Store doesn't offer
NOT_ON_APP_STORE = {"ml", "mr", "sl", "ur"}

LIMITS = {"description": 4000, "keywords": 100, "whatsNew": 4000, "promotionalText": 170,
          "subtitle": 30, "name": 30}

# Version states in which the description, keywords and What's New can still change
EDITABLE = {"PREPARE_FOR_SUBMISSION", "DEVELOPER_REJECTED", "REJECTED", "METADATA_REJECTED",
            "INVALID_BINARY", "WAITING_FOR_REVIEW"}


def split_top_level(text):
    """'French, French (Canada)' -> ['French', 'French (Canada)']: commas inside brackets stay."""
    parts, depth, current = [], 0, ""
    for char in text:
        depth += char == "("
        depth -= char == ")"
        if char == "," and depth == 0:
            parts.append(current.strip())
            current = ""
        else:
            current += char
    parts.append(current.strip())
    return [part for part in parts if part]


def languages_in(header):
    """A block header, without its count, to the languages it serves.

    'English (Australia, Canada, U.K., U.S.)' serves four; 'Spanish (Mexico), Spanish (Spain)' two.
    """
    names = []
    for part in split_top_level(header):
        match = re.fullmatch(r"(.+?) \((.+)\)", part)
        if match and "," in match.group(2):
            names += [f"{match.group(1)} ({inner.strip()})" for inner in match.group(2).split(",")]
        else:
            names.append(part)
    return names


def read_blocks(path):
    """'=== Name (count) ===' blocks of a text file, by locale code. Text before the first is notes."""
    blocks, name, lines = {}, None, []

    def flush():
        if name is None:
            return
        body = "\n".join(lines).strip("\n")
        for language in languages_in(name):
            if language not in LOCALES:
                sys.exit(f"{path.relative_to(ROOT)}: unknown App Store language {language!r}")
            blocks[LOCALES[language]] = body

    for line in path.read_text(encoding="utf-8").splitlines():
        header = re.fullmatch(r"=== (.+?) ===", line)
        if header:
            flush()
            name = re.sub(r" \(\d[\d,]*( characters)?\)$", "", header.group(1))
            lines = []
        elif name is not None:
            lines.append(line.rstrip())
    flush()
    return blocks


def wanted_texts(version):
    """locale -> {field: text} from the repository, checked against the store limits."""
    wanted = {}

    def put(path, field):
        if not path.exists():
            print(f"(no {path.relative_to(ROOT)}: {field} left as it is)")
            return
        for locale, text in read_blocks(path).items():
            wanted.setdefault(locale, {})[field] = text

    put(ROOT / "app-store-screenshots/description-all-languages.txt", "description")
    put(ROOT / f"release-notes/{version}/app-store-whats-new.txt", "whatsNew")
    put(ROOT / f"release-notes/{version}/app-store-promotional-text.txt", "promotionalText")
    path = ROOT / "app-store-screenshots/subtitle-keywords-all-languages.txt"
    for locale, block in read_blocks(path).items():
        for line in block.splitlines():
            key, _, value = line.partition(":")
            if key.strip() in ("subtitle", "keywords") and value.strip():
                wanted.setdefault(locale, {})[key.strip()] = value.strip()

    problems = [f"{locale} {field}: {len(text)} characters, {LIMITS[field]} max"
                for locale, fields in wanted.items() for field, text in fields.items()
                if len(text) > LIMITS[field]]
    if problems:
        sys.exit("Too long for the App Store:\n  " + "\n  ".join(problems))
    return wanted


class Store:
    def __init__(self, jwt, apply):
        self.jwt, self.apply = jwt, apply

    def call(self, method, path, body=None):
        data = json.dumps(body).encode() if body is not None else None
        request = urllib.request.Request(
            path if path.startswith("http") else API + path, data=data, method=method,
            headers={"Authorization": f"Bearer {self.jwt}", "Content-Type": "application/json"})
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                raw = response.read()
                return json.loads(raw) if raw else None
        except urllib.error.HTTPError as error:
            detail = error.read().decode(errors="replace")
            try:
                detail = "; ".join(f"{e.get('title')}: {e.get('detail')}"
                                   for e in json.loads(detail)["errors"])
            except (ValueError, KeyError):
                pass
            raise RuntimeError(f"{method} {path}: HTTP {error.code} {detail[:600]}") from None

    def get_all(self, path):
        items, url = [], path
        while url:
            page = self.call("GET", url)
            items += page["data"]
            url = page.get("links", {}).get("next")
        return items

    def write(self, method, path, body, what):
        print(f"  {'' if self.apply else 'would '}{what}")
        if self.apply:
            return self.call(method, path, body)
        return None


def short(text):
    text = (text or "").replace("\n", " ")
    return text if len(text) <= 60 else text[:57] + "..."


def plan_fields(current, wanted, fields):
    """The fields whose wanted text differs from what the store has."""
    return {field: wanted[field] for field in fields
            if field in wanted and (current.get(field) or "").strip() != wanted[field].strip()}


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--version", required=True, help="App Store version, e.g. 2.6")
    parser.add_argument("--build", help="build number to select for the version, e.g. 310")
    parser.add_argument("--apply", action="store_true", help="write the changes (default: dry run)")
    parser.add_argument("--submit", action="store_true",
                        help="then submit the version for review (with --apply; otherwise shows what would happen)")
    args = parser.parse_args()

    wanted = wanted_texts(args.version)
    store = Store(token(os.environ["ASC_KEY_ID"], os.environ["ASC_ISSUER_ID"],
                        os.environ["ASC_KEY_PATH"]), args.apply)
    print("APPLYING CHANGES" if args.apply else "DRY RUN: nothing is written (run with --apply to write)")

    app = store.call("GET", f"/apps?filter[bundleId]={BUNDLE_ID}")["data"]
    if not app:
        sys.exit(f"No app with bundle ID {BUNDLE_ID}")
    app_id = app[0]["id"]
    print(f"App: {app[0]['attributes']['name']} ({app_id}), primary language "
          f"{app[0]['attributes']['primaryLocale']}")

    # The version
    versions = store.call("GET", f"/apps/{app_id}/appStoreVersions?filter[platform]=IOS"
                                 f"&filter[versionString]={args.version}")["data"]
    if versions:
        version_id = versions[0]["id"]
        state = versions[0]["attributes"].get("appVersionState") or versions[0]["attributes"]["appStoreState"]
        print(f"Version {args.version}: {state}")
    else:
        version_id, state = None, "PREPARE_FOR_SUBMISSION"
        print(f"Version {args.version}: not in App Store Connect yet")
        created = store.write("POST", "/appStoreVersions", {"data": {
            "type": "appStoreVersions",
            "attributes": {"platform": "IOS", "versionString": args.version},
            "relationships": {"app": {"data": {"type": "apps", "id": app_id}}}}},
            f"create version {args.version}")
        if created:
            version_id = created["data"]["id"]
    version_editable = state in EDITABLE
    if not version_editable:
        print(f"  {state} can't change description, keywords or What's New; promotional text only")

    # The build
    if args.build:
        builds = store.call("GET", f"/builds?filter[app]={app_id}&filter[version]={args.build}"
                                   f"&filter[preReleaseVersion.version]={args.version}")["data"]
        if not builds:
            print(f"Build {args.build} of {args.version}: not found (still processing?)")
        else:
            build = builds[0]
            print(f"Build {args.build}: {build['attributes'].get('processingState')}")
            current = None
            if version_id:
                current = store.call("GET", f"/appStoreVersions/{version_id}/relationships/build")["data"]
            if current and current["id"] == build["id"]:
                print("  already selected")
            elif version_id or not args.apply:
                store.write("PATCH", f"/appStoreVersions/{version_id}/relationships/build",
                            {"data": {"type": "builds", "id": build["id"]}},
                            f"select build {args.build} for {args.version}")

    # Name and subtitle live on the app info that is being edited, not on the version
    infos = store.call("GET", f"/apps/{app_id}/appInfos")["data"]
    live = {"READY_FOR_DISTRIBUTION", "READY_FOR_SALE", "REPLACED_WITH_NEW_INFO"}
    info = next((i for i in infos if (i["attributes"].get("state") or i["attributes"].get("appStoreState")) not in live), infos[0])
    info_state = info["attributes"].get("state") or info["attributes"].get("appStoreState")
    info_locs = {loc["attributes"]["locale"]: loc for loc in
                 store.get_all(f"/appInfos/{info['id']}/appInfoLocalizations?limit=200")}
    version_locs = {}
    if version_id:
        version_locs = {loc["attributes"]["locale"]: loc for loc in store.get_all(
            f"/appStoreVersions/{version_id}/appStoreVersionLocalizations?limit=200")}
    print(f"Listing languages now: {', '.join(sorted(version_locs)) or 'none'}\n")

    version_fields = ["description", "keywords", "whatsNew", "promotionalText"]
    if not version_editable:
        version_fields = ["promotionalText"]
    counts = {"added": 0, "updated": 0, "unchanged": 0, "failed": 0}
    for locale in sorted(set(wanted) | set(version_locs)):
        texts = wanted.get(locale, {})
        print(f"{locale}:")
        if locale in NOT_ON_APP_STORE:
            print("  not an App Store language: skipped")
            continue
        if locale not in wanted:
            print("  no text in the repository: left as it is")
            counts["unchanged"] += 1
            continue
        try:
            changed = False
            # Name, subtitle and privacy policy
            if locale in info_locs:
                fields = plan_fields(info_locs[locale]["attributes"], texts, ["subtitle"])
                if fields:
                    changed = True
                    store.write("PATCH", f"/appInfoLocalizations/{info_locs[locale]['id']}",
                                {"data": {"type": "appInfoLocalizations", "id": info_locs[locale]["id"],
                                          "attributes": fields}},
                                f"subtitle: {short(info_locs[locale]['attributes'].get('subtitle'))!r} -> {short(fields['subtitle'])!r}")
            else:
                changed = True
                attributes = {"locale": locale, "name": APP_NAME, "privacyPolicyUrl": PRIVACY_URL}
                if texts.get("subtitle"):
                    attributes["subtitle"] = texts["subtitle"]
                store.write("POST", "/appInfoLocalizations", {"data": {
                    "type": "appInfoLocalizations", "attributes": attributes,
                    "relationships": {"appInfo": {"data": {"type": "appInfos", "id": info["id"]}}}}},
                    f"add language: name {APP_NAME!r}, subtitle {texts.get('subtitle', '')!r}")
                # Adding the language also adds an empty localization to the version: fill that in
                if args.apply and version_id:
                    for loc in store.get_all(f"/appStoreVersions/{version_id}/appStoreVersionLocalizations?limit=200"):
                        version_locs.setdefault(loc["attributes"]["locale"], loc)

            # Description, keywords, What's New, promotional text
            if locale in version_locs:
                current = version_locs[locale]["attributes"]
                fields = plan_fields(current, texts, version_fields)
                if version_editable and not current.get("supportUrl"):
                    fields["supportUrl"] = SITE
                if fields:
                    changed = True
                    for field, text in fields.items():
                        if field == "supportUrl":
                            continue
                        print(f"  {field}: {len(current.get(field) or '')} -> {len(text)} characters  {short(text)!r}")
                    store.write("PATCH", f"/appStoreVersionLocalizations/{version_locs[locale]['id']}",
                                {"data": {"type": "appStoreVersionLocalizations",
                                          "id": version_locs[locale]["id"], "attributes": fields}},
                                f"update {', '.join(fields)}")
            elif version_editable:
                changed = True
                attributes = {"locale": locale, "supportUrl": SITE, "marketingUrl": SITE}
                attributes.update({f: texts[f] for f in version_fields if f in texts})
                for field in version_fields:
                    if field in attributes:
                        print(f"  {field}: {len(attributes[field])} characters  {short(attributes[field])!r}")
                if version_id or not args.apply:
                    store.write("POST", "/appStoreVersionLocalizations", {"data": {
                        "type": "appStoreVersionLocalizations", "attributes": attributes,
                        "relationships": {"appStoreVersion": {"data": {"type": "appStoreVersions",
                                                                       "id": version_id}}}}},
                        f"add {', '.join(f for f in version_fields if f in attributes)}")
            if locale in version_locs or locale in info_locs:
                counts["updated" if changed else "unchanged"] += 1
                if not changed:
                    print("  up to date")
            else:
                counts["added"] += 1
        except RuntimeError as error:
            counts["failed"] += 1
            print(f"  FAILED: {error}")

    verb = "" if args.apply else "would be "
    print(f"\n{counts['added']} languages {verb}added, {counts['updated']} {verb}updated, "
          f"{counts['unchanged']} unchanged, {counts['failed']} failed"
          f"{'' if info_state is None else f' (app info: {info_state})'}")
    if counts["failed"]:
        if args.submit:
            print("Not submitted for review: fix the failures first")
        return 1
    if args.submit:
        submit(store, app_id, version_id, args)
    if not args.apply:
        print("Nothing was written. Run again with --apply to make these changes.")
    return 0


def submit(store, app_id, version_id, args):
    """Submits the version for review, as Add for Review then Submit for Review do."""
    print(f"\nSubmit {args.version} for review:")
    if not version_id:
        print(f"  would submit {args.version} once it exists")
        return
    version = store.call("GET", f"/appStoreVersions/{version_id}")["data"]["attributes"]
    state = version.get("appVersionState") or version.get("appStoreState")
    if state not in ("PREPARE_FOR_SUBMISSION", "DEVELOPER_REJECTED", "REJECTED", "METADATA_REJECTED"):
        sys.exit(f"  not submitted: version {args.version} is {state}")
    if not store.call("GET", f"/appStoreVersions/{version_id}/relationships/build")["data"] and args.apply:
        sys.exit("  not submitted: no build selected (run with --build)")
    try:
        detail = store.call("GET", f"/appStoreVersions/{version_id}/appStoreReviewDetail")["data"]
    except RuntimeError:
        detail = None
    attributes = (detail or {}).get("attributes", {})
    missing = [name for name, key in (("contact first name", "contactFirstName"),
                                       ("contact last name", "contactLastName"),
                                       ("contact phone", "contactPhone"),
                                       ("contact email", "contactEmail"))
               if not attributes.get(key)]
    if missing:
        sys.exit(f"  not submitted: App Review Information lacks {', '.join(missing)}")
    print(f"  review note: {len(attributes.get('notes') or '')} characters"
          f"{' (empty)' if not attributes.get('notes') else ''}")

    # A submission that is still being put together is reused rather than doubled
    open_ones = store.call("GET", f"/reviewSubmissions?filter[app]={app_id}&filter[platform]=IOS"
                                  "&filter[state]=READY_FOR_REVIEW&include=items")
    submission = open_ones["data"][0] if open_ones["data"] else None
    if submission is None:
        created = store.write("POST", "/reviewSubmissions", {"data": {
            "type": "reviewSubmissions", "attributes": {"platform": "IOS"},
            "relationships": {"app": {"data": {"type": "apps", "id": app_id}}}}},
            "start a review submission")
        submission = created["data"] if created else None
    else:
        print("  reusing the review submission already started")
    if submission is not None:
        items = store.get_all(f"/reviewSubmissions/{submission['id']}/items?include=appStoreVersion")
        has_version = any((item.get("relationships", {}).get("appStoreVersion", {}).get("data") or {}).get("id")
                          == version_id for item in items)
        if not has_version:
            store.write("POST", "/reviewSubmissionItems", {"data": {
                "type": "reviewSubmissionItems", "relationships": {
                    "reviewSubmission": {"data": {"type": "reviewSubmissions", "id": submission["id"]}},
                    "appStoreVersion": {"data": {"type": "appStoreVersions", "id": version_id}}}}},
                f"add {args.version} to it")
        store.write("PATCH", f"/reviewSubmissions/{submission['id']}", {"data": {
            "type": "reviewSubmissions", "id": submission["id"], "attributes": {"submitted": True}}},
            f"submit {args.version} for review")
    else:
        print(f"  would add {args.version} to it")
        print(f"  would submit {args.version} for review")
    if args.apply:
        print(f"Submitted {args.version} for review")


if __name__ == "__main__":
    sys.exit(main())
