#!/usr/bin/env python3
"""Builds a sample dataset pack for the Train tab's "Try a sample" list.

    uv run --with pillow tools/make_sample_pack.py SPEC.json --out build/samples

SPEC.json describes the pack (see tools/samples/*.json):

    {
      "id": "invasive-plants",            letters, digits and dashes; names the files
      "name": "Invasive plants",          shown when the app has no translation for the id
      "field": "plants",                  plants, birds, animals, food, other
      "licence": "CC BY 4.0",
      "credit": "Photos: ...",            one line shown in the app
      "creditUrl": "https://doi.org/...", optional: where the credit line links
      "train": "~/datasets/x",            one folder per class (or per split, with "splits")
      "test": "~/datasets/y",             optional: held-out photos, one folder per class
      "trainPerClass": 20, "testPerClass": 4,
      "credits": "~/datasets/x/credits.csv",   optional: per-photo credits (file, photographer, licence, ...)
      "allowLicences": ["by/4.0", "zero/1.0"], with credits: keep only these licences
      "photographer": "...", "photoLicence": "...", "source": "..."   without credits: one credit for all
    }

Each photo is turned upright, converted to sRGB, scaled to at most --max-side pixels on its longer
side and saved as a JPEG with no metadata (no GPS, no camera details). The pack is a zip of stored
(uncompressed) files, which the app reads without a zip library:

    pack.json                       id, name, licence, credit and the class names
    CREDITS.csv                     every photo: file, class, split, photographer, licence, source
    README.txt
    train/<class>/<photo>.jpg       the photos the new model is made from
    test/<class>/<photo>.jpg        held-out photos for "Try it"
    preview/<class>/<n>.jpg         3 of each class's training photos, 256 px squares, shown on the new model

It also writes <id>-preview.jpg, one photo of each class in a grid, which the app shows in the list
before the pack is downloaded (built in as a drawable, or published with previewUrl).

It also writes <id>.json: the pack's entry for the Remote Config key `sample_datasets`, with its size
and SHA-256; tools/publish_content.py sample adds the URL once the pack is uploaded.
"""

import argparse
import csv
import hashlib
import io
import json
import os
import random
import re
import sys
import zipfile

from PIL import Image, ImageCms, ImageOps

IMAGE_EXTENSIONS = {".jpg", ".jpeg", ".png", ".webp", ".heic", ".heif"}
SEED = 2026
PREVIEWS = 3


def fail(message):
    sys.exit("error: " + message)


def photos_by_class(folder):
    folder = os.path.expanduser(folder)
    classes = {}
    for name in sorted(os.listdir(folder)):
        path = os.path.join(folder, name)
        if name.startswith(".") or not os.path.isdir(path):
            continue
        files = sorted(f for f in os.listdir(path) if os.path.splitext(f)[1].lower() in IMAGE_EXTENSIONS and not f.startswith("."))
        if files:
            classes[name] = [os.path.join(path, f) for f in files]
    return classes


def read_credits(spec):
    """Per-photo credits by absolute path, or None for a pack with one credit for every photo."""
    if not spec.get("credits"):
        return None
    path = os.path.expanduser(spec["credits"])
    root = os.path.dirname(path)
    credits = {}
    with open(path, newline="", encoding="utf-8") as f:
        for row in csv.DictReader(f):
            credits[os.path.normpath(os.path.join(root, row["file"]))] = row
    return credits


def allowed(credit, licences):
    return any(credit["licence"].rstrip("/").endswith(l.rstrip("/")) for l in licences)


def licence_name(url):
    match = re.search(r"/licenses/([a-z-]+)/([\d.]+)", url)
    if match:
        return "CC %s %s" % (match.group(1).upper(), match.group(2))
    if "publicdomain/zero" in url:
        return "CC0 1.0"
    return url


_srgb = ImageCms.createProfile("sRGB")


def prepared(path, max_side, quality):
    image = Image.open(path)
    image = ImageOps.exif_transpose(image)
    profile = image.info.get("icc_profile")
    if profile:
        # iPhone photos are Display P3: converted, as the JPEG is saved without its profile
        try:
            image = ImageCms.profileToProfile(image, ImageCms.ImageCmsProfile(io.BytesIO(profile)), _srgb, outputMode="RGB")
        except ImageCms.PyCMSError:
            pass
    image = image.convert("RGB")
    image.thumbnail((max_side, max_side), Image.LANCZOS)
    out = io.BytesIO()
    # No exif= or icc_profile=: the file carries no metadata
    image.save(out, "JPEG", quality=quality, optimize=True, progressive=False)
    return out.getvalue(), image.size


def square(path, side):
    image = ImageOps.exif_transpose(Image.open(path))
    profile = image.info.get("icc_profile")
    if profile:
        try:
            image = ImageCms.profileToProfile(image, ImageCms.ImageCmsProfile(io.BytesIO(profile)), _srgb, outputMode="RGB")
        except ImageCms.PyCMSError:
            pass
    return ImageOps.fit(image.convert("RGB"), (side, side), Image.LANCZOS)


def jpeg(image, quality):
    out = io.BytesIO()
    image.save(out, "JPEG", quality=quality, optimize=True)
    return out.getvalue()


def mosaic(chosen, tile=160, columns=5):
    names = sorted(chosen)
    rows = (len(names) + columns - 1) // columns
    sheet = Image.new("RGB", (tile * min(columns, len(names)), tile * rows), "white")
    for i, name in enumerate(names):
        sheet.paste(square(chosen[name][0][0], tile), ((i % columns) * tile, (i // columns) * tile))
    return sheet


def choose(spec):
    """Train and test photos per class: lists of absolute paths."""
    rng = random.Random(SEED)
    credits = read_credits(spec)
    licences = spec.get("allowLicences")

    def usable(paths):
        if credits is None:
            return list(paths)
        missing = [p for p in paths if os.path.normpath(p) not in credits]
        if missing:
            fail("no credit for %s" % missing[0])
        return [p for p in paths if not licences or allowed(credits[os.path.normpath(p)], licences)]

    train_pool = {c: usable(p) for c, p in photos_by_class(spec["train"]).items()}
    test_pool = {c: usable(p) for c, p in photos_by_class(spec["test"]).items()} if spec.get("test") else {}
    if test_pool and set(test_pool) != set(train_pool):
        fail("train and test classes differ: %s" % sorted(set(train_pool) ^ set(test_pool)))
    per_train, per_test = spec.get("trainPerClass", 20), spec.get("testPerClass", 4)
    chosen = {}
    for name in sorted(train_pool):
        train, test = list(train_pool[name]), list(test_pool.get(name, []))
        rng.shuffle(train)
        rng.shuffle(test)
        if not test_pool:
            # No separate test photos: hold some of the training folder's back
            test, train = train[:per_test], train[per_test:]
        if len(train) < per_train and spec.get("topUpFromTest"):
            # Too few usable training photos (e.g. licences left out): borrowed from the test pool
            borrow = per_train - len(train)
            train, test = train + test[:borrow], test[borrow:]
        if len(train) < per_train or len(test) < per_test:
            fail("%s: %d usable training and %d test photos, need %d and %d" % (name, len(train), len(test), per_train, per_test))
        chosen[name] = (sorted(train[:per_train]), sorted(test[:per_test]))
    return chosen, credits


def credit_row(spec, credits, path):
    if credits is None:
        return spec.get("photographer", ""), spec.get("photoLicence", spec["licence"]), spec.get("source", "")
    row = credits[os.path.normpath(path)]
    source = row.get("occurrence") or row.get("inaturalist") or row.get("image_url") or ""
    return row.get("photographer", ""), licence_name(row.get("licence", "")), source


def build(spec, out_dir, max_side, quality):
    if not re.fullmatch(r"[a-z0-9][a-z0-9-]*", spec["id"]):
        fail("id must be lowercase letters, digits and dashes")
    chosen, credits = choose(spec)
    os.makedirs(out_dir, exist_ok=True)
    zip_path = os.path.join(out_dir, spec["id"] + ".zip")
    credit_lines = io.StringIO()
    writer = csv.writer(credit_lines, lineterminator="\n")
    writer.writerow(["file", "class", "split", "photographer", "licence", "source"])
    entries = []
    for name, (train, test) in chosen.items():
        for split, paths in (("train", train), ("test", test)):
            for path in paths:
                stem = os.path.splitext(os.path.basename(path))[0]
                file = "%s/%s/%s.jpg" % (split, name, stem)
                data, _ = prepared(path, max_side, quality)
                entries.append((file, data))
                writer.writerow([file, name] + [split] + list(credit_row(spec, credits, path)))
    previews = []
    for name, (train, _) in chosen.items():
        for n, path in enumerate(train[:PREVIEWS]):
            previews.append(("preview/%s/%d.jpg" % (name, n), jpeg(square(path, 256), 80)))
    with open(os.path.join(out_dir, spec["id"] + "-preview.jpg"), "wb") as f:
        f.write(jpeg(mosaic(chosen), 82))
    classes = sorted(chosen)
    manifest = {
        "format": 1,
        "id": spec["id"],
        "name": spec["name"],
        "field": spec.get("field", "other"),
        "licence": spec["licence"],
        "credit": spec["credit"],
        "creditUrl": spec.get("creditUrl"),
        "classes": classes,
    }
    readme = (
        "%s: a sample dataset for the Med Herb Lens Train tab.\n\n%s\nLicence: %s%s\n\n"
        "train/ holds %d photos of each of the %d classes, test/ %d held-out photos of each.\n"
        "CREDITS.csv lists the photographer, licence and source of every photo.\n"
        "Photos were scaled to at most %d px on the longer side and saved without metadata.\n"
    ) % (
        spec["name"], spec["credit"], spec["licence"], "\nSource: " + spec["creditUrl"] if spec.get("creditUrl") else "",
        len(next(iter(chosen.values()))[0]), len(classes), len(next(iter(chosen.values()))[1]), max_side,
    )
    with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_STORED) as z:
        for name, data in [("pack.json", json.dumps(manifest, indent=2, ensure_ascii=False).encode()),
                           ("CREDITS.csv", credit_lines.getvalue().encode()), ("README.txt", readme.encode())] + entries + previews:
            info = zipfile.ZipInfo(name, date_time=(2026, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_STORED
            z.writestr(info, data)
    data = open(zip_path, "rb").read()
    train_count = sum(len(t) for t, _ in chosen.values())
    test_count = sum(len(t) for _, t in chosen.values())
    entry = {
        "id": spec["id"],
        "name": spec["name"],
        "field": spec.get("field", "other"),
        "classes": len(classes),
        "photos": train_count,
        "testPhotos": test_count,
        "size": len(data),
        "licence": spec["licence"],
        "credit": spec["credit"],
        "creditUrl": spec.get("creditUrl"),
        "url": "",
        "sha256": hashlib.sha256(data).hexdigest(),
    }
    with open(os.path.join(out_dir, spec["id"] + ".json"), "w") as f:
        json.dump(entry, f, indent=2, ensure_ascii=False)
    print("%s: %d classes, %d training and %d test photos, %.1f MB, sha256 %s" % (
        zip_path, len(classes), train_count, test_count, len(data) / 1e6, entry["sha256"]))


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("spec")
    parser.add_argument("--out", default="build/samples")
    parser.add_argument("--max-side", type=int, default=1024)
    parser.add_argument("--quality", type=int, default=82)
    args = parser.parse_args()
    spec = json.load(open(args.spec))
    build(spec, args.out, args.max_side, args.quality)


if __name__ == "__main__":
    main()
