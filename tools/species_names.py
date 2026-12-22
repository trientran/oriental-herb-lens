#!/usr/bin/env python3
"""Fills the catalog's common names in the interface's languages from the GBIF Backbone Taxonomy.

The backbone (https://doi.org/10.15468/39omei, CC BY 4.0) is where the catalog's species come from, and
carries common names from published checklists, each with its source. This adds or replaces the
`vernacularName_<code>` columns of the catalog; the scientific names, `vietnameseName` and `vernacularName`
(English) are left as they are. The app reads the names from the catalog file, so it works offline.

Only the names table is read out of GBIF's 970 MB zip, with HTTP range requests.

  python3 tools/species_names.py            shows how many species get a name in each language
  python3 tools/species_names.py --apply    writes androidApp/assets/herb_catalog.csv

It REPLACES every column it fills: names accepted from users (tools/moderate.py) in those columns are kept,
after GBIF's. Then publish the catalog (docs/content-publishing.md).
"""
import argparse
import collections
import csv
import io
import pathlib
import re
import unicodedata
import urllib.request
import zipfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
CATALOG = ROOT / "androidApp/assets/herb_catalog.csv"
LANGUAGES = ROOT / "core/domain/src/commonMain/kotlin/com/uri/lee/dl/domain/model/AppLanguages.kt"
BACKBONE = "https://hosted-datasets.gbif.org/datasets/backbone/current/backbone.zip"
PREFIX = "vernacularName_"
# In columns of their own, kept as they are; Latin "common" names are scientific ones
SKIPPED = {"en", "vi", "la"}
# GBIF's code for Norwegian without saying which: nearly always Bokmål
ALIASES = {"no": "nb"}
# Written in another script: a name in Latin letters there is a romanisation
NON_LATIN = {"ar", "be", "bg", "bn", "el", "fa", "he", "hi", "ja", "ko", "ml", "mr", "ne", "ru", "sat", "si", "sr",
             "th", "uk", "ur", "zh", "zh-Hant"}
# Historical records in 18th-century spelling
EXCLUDED_SOURCES = {"Nordic plant uses from Gunnerus and Høeg"}
MAX_NAMES = 6
MAX_LENGTH = 60


class RemoteFile(io.RawIOBase):
    """A file on the web, read in pieces as they're needed."""

    CHUNK = 8 << 20

    def __init__(self, url):
        self.url, self.position, self.start, self.data = url, 0, 0, b""
        with urllib.request.urlopen(self._request(method="HEAD"), timeout=60) as response:
            self.size = int(response.headers["Content-Length"])

    def _request(self, **kwargs):
        return urllib.request.Request(self.url, headers={"User-Agent": "species-names-script/1.0"}, **kwargs)

    def readable(self):
        return True

    def seekable(self):
        return True

    def tell(self):
        return self.position

    def seek(self, offset, whence=0):
        self.position = {0: 0, 1: self.position, 2: self.size}[whence] + offset
        return self.position

    def readinto(self, buffer):
        count = min(len(buffer), self.size - self.position)
        if count <= 0:
            return 0
        if not (self.start <= self.position and self.position + count <= self.start + len(self.data)):
            request = self._request()
            end = min(self.size, self.position + max(count, self.CHUNK)) - 1
            request.add_header("Range", "bytes=%d-%d" % (self.position, end))
            with urllib.request.urlopen(request, timeout=60) as response:
                if response.status != 206:
                    raise SystemExit("GBIF's server didn't answer the range request")
                self.data, self.start = response.read(), self.position
        begin = self.position - self.start
        buffer[:count] = self.data[begin:begin + count]
        self.position += count
        return count


def backbone_names(ids):
    """species key -> [(name, GBIF language code, source)]"""
    names = collections.defaultdict(list)
    with zipfile.ZipFile(io.BufferedReader(RemoteFile(BACKBONE), 1 << 20)) as archive:
        with archive.open("VernacularName.tsv") as table:
            lines = io.TextIOWrapper(table, encoding="utf-8")
            column = {name: i for i, name in enumerate(next(lines).rstrip("\n").split("\t"))}
            for line in lines:
                row = line.rstrip("\n").split("\t")
                if row[column["taxonID"]] in ids:
                    names[row[column["taxonID"]]].append(tuple(row[column[c]] for c in ("vernacularName", "language", "source")))
    return names


def usable(name, language, scientific):
    words = name.lower().split()
    return (
        words and len(name) <= MAX_LENGTH and not re.search(r"\d|https?:|[<>{}|;]", name)
        and any(c.isalpha() for c in name)
        and words[0] != scientific.lower().split()[0]
        and not (language in NON_LATIN and re.search(r"[A-Za-z]", name))
    )


def choose(entries, language, scientific):
    """The names in one language, those that more sources give first."""
    forms, sources, first = collections.defaultdict(collections.Counter), collections.defaultdict(set), {}
    for name, source in entries:
        for part in re.split(r"\s*[,;/]\s*", unicodedata.normalize("NFC", name)):
            part = " ".join(part.split()).strip(" .\"")
            if usable(part, language, scientific):
                key = part.casefold()
                forms[key][part] += 1
                sources[key].add(source)
                first.setdefault(key, len(first))
    ranked = sorted(forms, key=lambda key: (-len(sources[key]), first[key]))
    # The spelling most entries use; between equals, the lowercase one (ordinary words in most languages)
    return [max(forms[key].items(), key=lambda item: (item[1], item[0].swapcase()))[0] for key in ranked[:MAX_NAMES]]


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--apply", action="store_true", help="write the catalog (without it, only show the numbers)")
    args = parser.parse_args()

    codes = [c for c in re.findall(r'AppLanguage\("([\w-]+)"', LANGUAGES.read_text(encoding="utf-8")) if c not in SKIPPED]
    with CATALOG.open(encoding="utf-8", newline="") as file:
        reader = csv.DictReader(file)
        fields, rows = list(reader.fieldnames), list(reader)
    found = backbone_names({row["speciesKey"] for row in rows})

    filled = collections.Counter()
    for row in rows:
        by_language = collections.defaultdict(list)
        for name, language, source in found.get(row["speciesKey"], []):
            if source not in EXCLUDED_SOURCES:
                by_language[ALIASES.get(language, language)].append((name, source))
        for code in codes:
            names = choose(by_language.get(code, []), code, row["canonicalName"])
            known = {name.casefold() for name in names}
            names += [n for n in re.split(r"\s*;\s*", row.get(PREFIX + code) or "") if n and n.casefold() not in known]
            row[PREFIX + code] = "; ".join(names)
            filled[code] += bool(names)

    for code, count in filled.most_common():
        print("%-8s %5d species" % (code, count))
    columns = [PREFIX + code for code in codes if filled[code]]
    if not args.apply:
        print("Nothing written: run again with --apply")
        return
    with CATALOG.open("w", encoding="utf-8", newline="") as file:
        writer = csv.DictWriter(file, [f for f in fields if f not in columns] + columns, extrasaction="ignore", lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)
    print("Written: %s" % CATALOG)


if __name__ == "__main__":
    main()
