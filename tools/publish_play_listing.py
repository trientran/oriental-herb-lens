#!/usr/bin/env python3
"""Updates the Google Play listing in every language at once, like the App Store listing tool.

Reads play-store-screenshots/listing.md (short and full description per Play language; the app
name is "Med Herb Lens" everywhere) and, with --release-notes, release-notes/<version>/
play-release-notes.txt. Compares them with Google Play in an edit and prints what would change.
Without --apply the edit is thrown away, so nothing changes. With --apply the edit is committed:
listing changes go to Google's review like changes made in Play Console.

--release-notes VERSION also sets the release notes of the draft release named VERSION on
--track (internal by default). Releases already sent for review are left alone.

Environment: PLAY_SERVICE_ACCOUNT_JSON_PATH, the service account's JSON key file. Standard library
and the openssl command-line tool only.

  python3 tools/publish_play_listing.py                                  # dry run
  python3 tools/publish_play_listing.py --release-notes 2.7 --apply
"""

import argparse
import base64
import json
import os
import re
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PACKAGE = "com.uri.lee.dl"
APP_NAME = "Med Herb Lens"
API = f"https://androidpublisher.googleapis.com/androidpublisher/v3/applications/{PACKAGE}"
LIMITS = {"title": 30, "shortDescription": 80, "fullDescription": 4000, "releaseNotes": 500}
LABELS = {"title": "name", "shortDescription": "short description",
          "fullDescription": "full description"}


def b64url(data):
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def access_token(key_path):
    """An OAuth token for the service account (JWT bearer grant, RS256 signed by openssl)."""
    key = json.loads(Path(key_path).read_text())
    now = int(time.time())
    header = {"alg": "RS256", "typ": "JWT"}
    claims = {"iss": key["client_email"], "scope": "https://www.googleapis.com/auth/androidpublisher",
              "aud": key["token_uri"], "iat": now, "exp": now + 3600}
    signing_input = f"{b64url(json.dumps(header).encode())}.{b64url(json.dumps(claims).encode())}"
    with tempfile.NamedTemporaryFile("w", suffix=".pem") as pem:
        pem.write(key["private_key"])
        pem.flush()
        signature = subprocess.run(["openssl", "dgst", "-sha256", "-sign", pem.name],
                                   input=signing_input.encode(), capture_output=True,
                                   check=True).stdout
    body = urllib.parse.urlencode({"grant_type": "urn:ietf:params:oauth:grant-type:jwt-bearer",
                                   "assertion": f"{signing_input}.{b64url(signature)}"}).encode()
    with urllib.request.urlopen(urllib.request.Request(key["token_uri"], data=body), timeout=60) as r:
        return json.loads(r.read())["access_token"]


def read_listing():
    """Play language -> {title, shortDescription, fullDescription} from listing.md."""
    text = (ROOT / "play-store-screenshots/listing.md").read_text(encoding="utf-8")
    wanted = {}
    for section in re.split(r"\n(?=## )", text):
        heading = re.match(r"## .+?\(`([^`]+)`\)", section)
        if not heading:
            continue
        short = re.search(r"\*\*Short description\*\*[^\n]*\n+(.+)", section)
        full = re.search(r"\*\*Full description\*\*[^\n]*\n+```\n(.*?)\n```", section, re.S)
        if not (short and full):
            sys.exit(f"listing.md: no short or full description under {heading.group(0)!r}")
        for code in heading.group(1).split(" / "):
            wanted[code.strip()] = {"title": APP_NAME, "shortDescription": short.group(1).strip(),
                                    "fullDescription": full.group(1).strip()}
    return wanted


def read_release_notes(version):
    path = ROOT / f"release-notes/{version}/play-release-notes.txt"
    notes = {code: body.strip() for code, body in
             re.findall(r"<([A-Za-z0-9-]+)>\n(.*?)\n</\1>", path.read_text(encoding="utf-8"), re.S)}
    if not notes:
        sys.exit(f"{path.relative_to(ROOT)}: no <language> blocks")
    return notes


def check_limits(wanted, notes):
    problems = [f"{code} {LABELS.get(field, field)}: {len(text)} characters, {LIMITS[field]} max"
                for code, fields in wanted.items() for field, text in fields.items()
                if len(text) > LIMITS[field]]
    problems += [f"{code} release notes: {len(text)} characters, 500 max"
                 for code, text in notes.items() if len(text) > LIMITS["releaseNotes"]]
    if problems:
        sys.exit("Too long for Google Play:\n  " + "\n  ".join(problems))


class Play:
    def __init__(self, token):
        self.token = token

    def call(self, method, path, body=None):
        data = json.dumps(body).encode() if body is not None else None
        request = urllib.request.Request(API + path, data=data, method=method, headers={
            "Authorization": f"Bearer {self.token}", "Content-Type": "application/json"})
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                raw = response.read()
                return json.loads(raw) if raw else None
        except urllib.error.HTTPError as error:
            detail = error.read().decode(errors="replace")
            try:
                detail = json.loads(detail)["error"]["message"]
            except (ValueError, KeyError):
                pass
            raise RuntimeError(f"{method} {path}: HTTP {error.code} {detail[:600]}") from None


def find_release(releases, version):
    """The release for a version name. Play names a release "2.6 (280)" (version name, then
    version code) unless it was renamed; a plain "2.6" counts too. A draft wins over a release
    already sent, since only drafts can change."""
    def matches(name):
        name = (name or "").strip()
        return name == version or name.startswith(f"{version} (")
    found = [r for r in releases if matches(r.get("name"))]
    return next((r for r in found if r.get("status") == "draft"), found[0] if found else None)


def short(text):
    text = (text or "").replace("\n", " ")
    return text if len(text) <= 60 else text[:57] + "..."


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--release-notes", metavar="VERSION",
                        help="also set the release notes of the draft release VERSION")
    parser.add_argument("--track", default="internal", help="track of that release (default internal)")
    parser.add_argument("--apply", action="store_true", help="commit the changes (default: dry run)")
    args = parser.parse_args()

    wanted = read_listing()
    notes = read_release_notes(args.release_notes) if args.release_notes else {}
    check_limits(wanted, notes)
    play = Play(access_token(os.environ["PLAY_SERVICE_ACCOUNT_JSON_PATH"]))
    print("APPLYING CHANGES" if args.apply else "DRY RUN: nothing is changed (run with --apply to commit)")

    edit = play.call("POST", "/edits", {})["id"]
    committed = False
    try:
        details = play.call("GET", f"/edits/{edit}/details")
        print(f"App: {PACKAGE}, default language {details.get('defaultLanguage')}")
        live = {item["language"]: item for item in
                play.call("GET", f"/edits/{edit}/listings").get("listings", [])}
        print(f"Listing languages now: {', '.join(sorted(live)) or 'none'}\n")

        counts = {"added": 0, "updated": 0, "unchanged": 0}
        for code in sorted(set(wanted) | set(live)):
            if code not in wanted:
                print(f"{code}: no text in listing.md, left as it is")
                counts["unchanged"] += 1
                continue
            current = live.get(code, {})
            changed = {field: text for field, text in wanted[code].items()
                       if (current.get(field) or "").strip() != text}
            if not changed:
                counts["unchanged"] += 1
                continue
            print(f"{code}: {'add language' if code not in live else 'update'}")
            for field, text in changed.items():
                before = len(current.get(field) or "")
                print(f"  {LABELS[field]}: {before} -> {len(text)} characters  {short(text)!r}")
            play.call("PUT", f"/edits/{edit}/listings/{code}", {"language": code, **wanted[code]})
            counts["added" if code not in live else "updated"] += 1

        if args.release_notes:
            track = play.call("GET", f"/edits/{edit}/tracks/{args.track}")
            release = find_release(track.get("releases", []), args.release_notes)
            print(f"\nRelease notes, {args.track} track:")
            if release is None:
                names = ", ".join(f"{r.get('name')} ({r.get('status')})" for r in track.get("releases", []))
                print(f"  no release named {args.release_notes} (there: {names or 'none'})")
            elif release.get("status") != "draft":
                print(f"  {release.get('name')} is {release.get('status')}: left alone, only drafts change")
            else:
                current = {n["language"]: n["text"] for n in release.get("releaseNotes", [])}
                differ = sorted(c for c, t in notes.items() if current.get(c, "").strip() != t)
                print(f"  {release.get('name')}: {len(differ)} of {len(notes)} languages differ"
                      f"{': ' + ', '.join(differ) if differ else ''}")
                if differ:
                    release["releaseNotes"] = [{"language": c, "text": t} for c, t in sorted(notes.items())]
                    play.call("PUT", f"/edits/{edit}/tracks/{args.track}", track)

        verb = "" if args.apply else "would be "
        print(f"\n{counts['added']} languages {verb}added, {counts['updated']} {verb}updated, "
              f"{counts['unchanged']} unchanged")
        if args.apply:
            play.call("POST", f"/edits/{edit}:commit")
            committed = True
            print("Committed: listing changes go to Google Play's review")
        else:
            print("Nothing was changed. Run again with --apply to commit these changes.")
    finally:
        if not committed:
            try:
                play.call("DELETE", f"/edits/{edit}")
            except RuntimeError:
                pass
    return 0


if __name__ == "__main__":
    sys.exit(main())
