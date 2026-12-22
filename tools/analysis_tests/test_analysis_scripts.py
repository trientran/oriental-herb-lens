"""Tests of the Python scripts that "Export with Python scripts" puts in the zip
(core/designsystem/src/commonMain/composeResources/files/analysis/).

    python3 -m unittest discover tools/analysis_tests

Needs numpy and Pillow only: LiteRT is replaced by a stand-in interpreter, so predict.py and
evaluate.py are tested without a model file. The fixture is a real export from the app (release
2.5, Android, the 10-species invasive plants model with DINOv2 and streaming LDA) without its
model.tflite: the embeddings, the trained layer, the manifest with the app's report, and the labels.
"""
import csv
import importlib
import io
import json
import shutil
import subprocess
import sys
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
SCRIPTS = ROOT / "core/designsystem/src/commonMain/composeResources/files/analysis"
FIXTURE = Path(__file__).resolve().parent / "fixture"


class ExportFolder(unittest.TestCase):
    """Each test works in a fresh copy of an exported folder: the scripts and the fixture."""

    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.dir)
        for f in SCRIPTS.iterdir():
            shutil.copy(f, self.dir)
        for f in FIXTURE.iterdir():
            shutil.copy(f, self.dir)

    def reproduce(self):
        return subprocess.run([sys.executable, "reproduce.py", "--out", "reproduced"], cwd=self.dir,
                              capture_output=True, text=True)


class ReproduceTest(ExportFolder):
    def test_reproduces_the_apps_report_and_model(self):
        result = self.reproduce()
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("Accuracy matches; photo count matches; confusion matrix matches", result.stdout)
        self.assertIn("predictions identical to the exported model's", result.stdout)
        self.assertIn("Reproduced: everything matches.", result.stdout)
        with open(self.dir / "reproduced/test_predictions.csv", newline="", encoding="utf-8") as f:
            rows = list(csv.DictReader(f))
        self.assertEqual(len(rows), 30)
        self.assertEqual(sum(r["correct"] == "True" for r in rows), 29)

    def test_reproduces_a_model_whose_scores_were_softened(self):
        head = json.loads((self.dir / "head.json").read_text())
        head["params"] = [p / 17.5 for p in head["params"]]
        (self.dir / "head.json").write_text(json.dumps(head))
        manifest = json.loads((self.dir / "manifest.json").read_text())
        self.assertNotIn("temperature", manifest)  # exports from before there was one still work
        manifest["temperature"] = 17.5
        (self.dir / "manifest.json").write_text(json.dumps(manifest))
        result = self.reproduce()
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("Reproduced: everything matches.", result.stdout)

    def test_fails_when_the_exported_weights_were_changed(self):
        head = json.loads((self.dir / "head.json").read_text())
        params = np.asarray(head["params"], dtype=np.float64)
        params[: head["dimensions"]] *= -1  # one species' weights reversed
        head["params"] = params.tolist()
        (self.dir / "head.json").write_text(json.dumps(head))
        result = self.reproduce()
        self.assertEqual(result.returncode, 1, result.stdout)
        self.assertIn("NOT reproduced", result.stdout)

    def test_fails_when_the_report_does_not_match(self):
        manifest = json.loads((self.dir / "manifest.json").read_text())
        manifest["report"]["accuracy"] = 1.0
        (self.dir / "manifest.json").write_text(json.dumps(manifest))
        result = self.reproduce()
        self.assertEqual(result.returncode, 1, result.stdout)
        self.assertIn("Accuracy DIFFERS", result.stdout)


class StandInInterpreter:
    """Stands in for LiteRT: a 'model' of three colours that answers by the photo's mean colour."""

    def __init__(self, model_path):
        self.output = None

    def allocate_tensors(self):
        pass

    def get_input_details(self):
        return [{"index": 0, "shape": np.array([1, 32, 32, 3])}]

    def get_output_details(self):
        return [{"index": 1, "shape": np.array([1, 3])}]

    def set_tensor(self, index, x):
        assert x.shape == (1, 32, 32, 3) and x.dtype == np.float32 and 0 <= x.min() and x.max() <= 1
        self.x = x

    def invoke(self):
        mean = self.x[0].mean(axis=(0, 1)).astype(np.float64)
        e = np.exp(10 * mean)
        self.output = (e / e.sum())[np.newaxis]

    def get_tensor(self, index):
        return self.output


COLOURS = {"red": (220, 20, 20), "green": (20, 220, 20), "blue": (20, 20, 220)}


class PhotoScriptsTest(ExportFolder):
    """predict.py and evaluate.py, with the stand-in interpreter."""

    def setUp(self):
        super().setUp()
        (self.dir / "labels.txt").write_text("red\ngreen\nblue\n")
        (self.dir / "model.tflite").write_bytes(b"stand-in")
        sys.path.insert(0, str(self.dir))
        self.addCleanup(sys.path.remove, str(self.dir))
        for name in ("predict", "evaluate"):
            sys.modules.pop(name, None)
        self.predict = importlib.import_module("predict")
        self.predict.interpreter_class = lambda: StandInInterpreter
        self.evaluate = importlib.import_module("evaluate")

    def photo(self, path, colour, size=(60, 40)):
        path.parent.mkdir(parents=True, exist_ok=True)
        Image.new("RGB", size, COLOURS[colour]).save(path)

    def test_read_photo_takes_the_upright_centre_square(self):
        image = Image.new("RGB", (300, 100), COLOURS["red"])
        image.paste(Image.new("RGB", (100, 100), COLOURS["green"]), (100, 0))  # the centre square
        path = self.dir / "wide.jpg"
        image.save(path, quality=95)
        x = self.predict.read_photo(path, 32)
        self.assertEqual(x.shape, (1, 32, 32, 3))
        self.assertEqual(x.dtype, np.float32)
        self.assertGreater(x[0, :, :, 1].mean(), 0.7)
        self.assertLess(x[0, :, :, 0].mean(), 0.2)

        # EXIF orientation 6 (stored sideways, shown turned 90 degrees clockwise): stored with green
        # on the left, the photo is read upright, with green at the top
        stored = Image.new("RGB", (100, 100), COLOURS["blue"])
        stored.paste(Image.new("RGB", (50, 100), COLOURS["green"]), (0, 0))
        exif = Image.Exif()
        exif[0x0112] = 6
        rotated = self.dir / "rotated.jpg"
        stored.save(rotated, exif=exif, quality=95)
        y = self.predict.read_photo(rotated, 32)
        self.assertGreater(y[0, :12, :, 1].mean(), 0.7)  # top rows green
        self.assertGreater(y[0, -12:, :, 2].mean(), 0.7)  # bottom rows blue

    def test_predict_writes_the_top_species_for_every_photo(self):
        folder = self.dir / "new"
        self.photo(folder / "a.jpg", "red")
        self.photo(folder / "sub/b.png", "blue")
        out = self.dir / "predictions.csv"
        sys.argv = ["predict.py", str(folder), "--out", str(out), "--top", "2"]
        with redirect_stdout(io.StringIO()):
            self.predict.main()
        with open(out, newline="", encoding="utf-8") as f:
            rows = list(csv.DictReader(f))
        self.assertEqual([r["file"] for r in rows], ["a.jpg", "sub/b.png"])
        self.assertEqual([r["label_1"] for r in rows], ["red", "blue"])
        self.assertIn("probability_2", rows[0])

    def test_evaluate_scores_labelled_photos_and_skips_unknown_folders(self):
        folder = self.dir / "labelled"
        for colour in ("red", "green", "blue"):
            for i in range(2):
                self.photo(folder / colour / f"{i}.jpg", colour)
        self.photo(folder / "green" / "wrong.jpg", "blue")  # a green photo the model calls blue
        self.photo(folder / "purple" / "x.jpg", "red")  # not a species of the model
        sys.argv = ["evaluate.py", str(folder), "--out", str(self.dir / "results")]
        printed = io.StringIO()
        with redirect_stdout(printed):
            self.evaluate.main()
        self.assertIn("Accuracy: 0.8571 (6 of 7)", printed.getvalue())
        with open(self.dir / "results/confusion.csv", newline="", encoding="utf-8") as f:
            rows = list(csv.reader(f))
        self.assertEqual(rows[2], ["green", "0", "2", "1"])
        with open(self.dir / "results/per_class.csv", newline="", encoding="utf-8") as f:
            green = [r for r in csv.DictReader(f) if r["species"] == "green"][0]
        self.assertAlmostEqual(float(green["recall"]), 2 / 3, places=5)

    def test_scores_handle_species_without_photos(self):
        confusion = np.array([[2, 0], [0, 0]])
        self.assertEqual(self.evaluate.scores(confusion)[1], (None, None, None, 0))


if __name__ == "__main__":
    unittest.main()
