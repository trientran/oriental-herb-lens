# User-trained models (Phase 7)

People train their own image classifier, in any field, on their own photos (plan §08). A
general-purpose **backbone** turns each photo into an **embedding** (a list of numbers that sums
it up); only a small final layer is trained, on the device, from those embeddings. The herb model
stays on ML Kit; only this feature uses LiteRT.

| Part | Where |
|---|---|
| Final-layer trainer (softmax, Adam, L2, early stopping) | `core:training`, pure Kotlin: the same code on every platform |
| `ImageEmbedder` | `core:domain` |
| Backbone on Android | LiteRT 1.4.2, Interpreter API (`core:ml` androidMain) |
| Backbone on iOS | LiteRT through `TensorFlowLiteSwift` 2.17.0 (`LiteRTEmbedder` in `MLKitBridge.swift`) |
| Backbone on the web | LiteRT.js (`core:ml` jsMain) |

## Test photos and backbones (development)

The spike's benchmark (embed a labelled photo set with each backbone, train on 16 photos per class
and on 5, test on the other 8) gave the results below; it has since been removed, as Research mode
does the same and more. The same photos and backbones still serve for development runs.

**Backbones:** MediaPipe image embedders (Apache 2.0), 224 × 224 RGB input in [0, 1]. Every
platform feeds them the photo's centre square (since 14 Oct 2026; before, the whole photo squashed
to a square): in the invasive-plants study this gained about 3.5 points of cross-device accuracy.
Models trained before then saw squashed photos, so they lose a little accuracy until retrained:

    https://storage.googleapis.com/mediapipe-models/image_embedder/mobilenet_v3_small/float32/latest/mobilenet_v3_small.tflite
    https://storage.googleapis.com/mediapipe-models/image_embedder/mobilenet_v3_large/float32/latest/mobilenet_v3_large.tflite

Put them in `test-images/backbones/`.

**Photos:** 24 GBIF photos for each of 8 herb species (most CC BY-NC: local testing only, never
shared or committed):

    tools/fetch_test_images.py --per-species 24 --out test-images/training

**Web:** serve `test-images` with CORS on port 8767, then run the dev server:

    cd test-images && python3 -c "import http.server as h
    class H(h.SimpleHTTPRequestHandler):
        def end_headers(self): self.send_header('Access-Control-Allow-Origin', '*'); super().end_headers()
    h.ThreadingHTTPServer(('127.0.0.1', 8767), H).serve_forever()"

**Android:** copy into the app's folder, then install a debug build:

    adb push test-images/training/. /sdcard/Android/data/com.uri.lee.dl/files/training/
    adb push test-images/backbones/. /sdcard/Android/data/com.uri.lee.dl/files/backbones/

**iOS:** install a debug build, then copy into its Documents folder:

    xcrun devicectl device copy to --device <id> --domain-type appDataContainer \
        --domain-identifier com.uri.lee.dl --source test-images/training --destination Documents/training

(and the same for `backbones`).

## Results (6 Oct 2026)

8 classes; test set: 8 photos per class (64). Embedding time per photo after a warm-up.

| Device | Backbone | Per photo | Train, 16/class | Accuracy | Train, 5/class | Accuracy |
|---|---|---|---|---|---|---|
| Laptop browser (Mac, Chromium, Wasm) | small (1,024-d) | 2.6 ms | 0.39 s | 66 % | 0.13 s | 61 % |
| | large (1,280-d) | 6.7 ms | 0.32 s | 69 % | 0.06 s | 61 % |
| Redmi Note 12 (Snapdragon 685, Android 15) | small | 24 ms | 1.6 s | 66 % | 0.5 s | 61 % |
| | large | 44 ms | 1.3 s | 69 % | 0.25 s | 63 % |
| iPhone 17 Pro Max (debug build) | small | 7.9 ms | 0.87 s | 66 % | 0.28 s | 61 % |
| | large | 10 ms | 1.2 s | 72 % | 0.16 s | 56 % |

Accuracy is nearly the same everywhere (the same trainer; each platform resizes photos a little
differently). It's modest here because these are 8 similar herbs from mixed-quality photos, a
hard case for a general-purpose backbone; with 64 test photos, a few points either way is noise.
Training on the iPhone is slower than in the browser because debug builds of Kotlin/Native aren't
optimised. No older iPhone was available; the slowest device, the Redmi Note 12, is still fast enough.

## Decisions from the spike

- **Backbone: mobilenet_v3_large** (10.9 MB, 1,280-d). Fast enough on a mid-range Android phone
  (44 ms a photo: 100 photos in under 5 s) and a little more accurate with enough photos.
  Downloaded on first use through the content pipeline (R2, Remote Config, checksum), so the apps
  don't grow; the web fetches it from R2.
- **Training stays in shared Kotlin** (`core:training`): at most 1.6 s for 128 photos on the
  slowest device, so no TensorFlow training API is needed on any platform.
- **LiteRT from Kotlin:** Android calls the Interpreter API directly; iOS through a small Swift
  bridge (`TensorFlowLiteSwift` links alongside ML Kit without conflicts); the web through
  LiteRT.js, like the herb model.
- **Model pack:** a small JSON file: the backbone's name and SHA-256, the class names, the
  weights and biases, and the accuracy figures. A pack only works with the backbone it was trained on.

## Study protocol (decided 6 Oct 2026)

For the paper "Training on the edge: On-device continual learning for invasive plant
classification in a North American context". The app runs every configuration itself (Research
mode) and exports the CSVs; nothing is measured by hand. Datasets and trained models go to Zenodo.

**Dataset:** about 7,000 photos of 20 invasive species, one folder per species.

**Splits:** stratified per species, random for each seed: 70 % train, 15 % validation (early
stopping), 15 % test by default (the shares can be changed). The test set is never trained on.
Or a separate test set (updated 14 Oct 2026): train on one phone's photos and test on the other's,
then the other way round, so no test photo shows a plant from the same moment as a training photo.
The dataset is then split into training and validation only.

**Seeds:** 10 per configuration (seeds 1–10). Each seed fixes the split, the order species arrive
in and the training order. `kotlin.random.Random(seed)` gives the same sequence on every
platform, so a seed means the same split and order on every device.

**Scenarios:**
- **Class-incremental:** 5 steps of 4 species, in a random order for each seed.
- **Data-incremental:** all 20 species from the start; 5 steps, each adding 20 % of the training photos.
- **Stage-incremental:** the dataset's stage folders in order: the 16 species photographed in
  Vietnam, then the 5 photographed in Australia.

**Strategies:** joint retraining on all stored embeddings (upper bound); naive fine-tuning on new
data only (lower bound); Learning without Forgetting (distillation from the previous model,
temperature 2, weight 1; stores no data); replay with a buffer of 5, 10, 20 and 50 embeddings per
species; class prototypes (nearest class mean, no training).

**Backbones:** mobilenet_v3_large (main); mobilenet_v3_small (efficiency comparison).

**Devices:** Redmi Note 12 (mid-range Android), iPhone 17 Pro Max, a laptop browser (Chrome,
macOS). Embeddings are computed once per backbone and device, then reused by every seed and
strategy; their cost is reported separately.

**Measured by the app, per step:** accuracy, top-3 accuracy, balanced accuracy, macro and
per-species precision, recall and F1, Cohen's κ, log loss, calibration error (ECE), the confusion
matrix; accuracy on old and new species; average incremental accuracy, forgetting and backward
transfer; training time and epochs; peak memory; CPU time; energy (charge counter, Android only);
thermal state. Per device: embedding and prediction time (median, 90th and 99th percentile),
model and embedding-store sizes, device and app details.

**Analysis:** mean ± SD and 95 % confidence intervals over the 10 seeds; strategies compared with
the Friedman test and Wilcoxon signed-rank post-hoc tests (paired by seed, Holm correction), with
effect sizes; devices compared on time, memory and energy, and accuracy checked for equivalence
(TOST), since the same seed should give the same result up to floating-point and image-resizing
differences.

## How it runs and what it saves

- **Backbone:** LiteRT on every platform: the LiteRT Interpreter on Android, TensorFlowLiteSwift on
  iOS, LiteRT.js (WebAssembly) on the web. Embedding uses the same .tflite file everywhere.
- **Training:** pure Kotlin (`core:training`), compiled for each platform, so the arithmetic is the
  same on every device.
- **Saved model:** a standard `.tflite`. The backbone's graph is kept byte for byte, and the head
  is added after the embedding as L2_NORMALIZATION, FULLY_CONNECTED (+ReLU with a hidden layer)
  and SOFTMAX layers. One file goes from a 224 × 224 RGB image (float, 0–1) to one probability per
  class, with `labels.txt` giving the class order. It runs in LiteRT/TensorFlow Lite anywhere.
  Checked with LiteRT.js: the same answer as the Kotlin head on 8/8 photos, probabilities within
  1e-6.
- **Resuming training:** the head is also saved as JSON (`ModelPack`) so the app can continue
  training it later without reading weights back out of the .tflite.

### Head with a hidden layer (6 Oct 2026, laptop Chrome, 8 species, 16 photos each)

| Head | mobilenet_v3_large | mobilenet_v3_small |
|---|---|---|
| Softmax layer only | 72 % | 64 % |
| 100-unit ReLU layer + softmax (Teachable Machine's design) | 72 % | 63 % |

The hidden layer doesn't help with this little data. The softmax-only head stays the default; the
hidden layer is a setting and an ablation in the study.

## Train tab (everyone)

- **Your models:** trained here, or imported (any .tflite with labels inside; models made in Herb
  Lens have them).
- **New model:** a name, a quality and photos.

  | Quality | What it uses |
  |---|---|
  | Most accurate (default) | dinov2_vits14 (22.8 MB, downloaded from R2 when first used) |
  | Fast | mobilenet_v3_small |
  | Balanced (models made before DINOv2 only) | mobilenet_v3_large |
  | Best (models made before DINOv2 only) | mobilenet_v3_large, plus two centre crops of every photo |

  A model keeps the quality it was made with, as its photos were embedded with that backbone, so
  Balanced and Best stay for the models that use them but aren't offered for new ones. In the
  invasive-plants study, DINOv2 reached about 96 % on another phone's photos against 70–80 % for
  the MobileNets; embedding a photo takes about 0.14 s on an iPhone 17 Pro Max and 0.9 s on a
  Redmi Note 12, against 5–40 ms for the MobileNets.

  Photos are collected species by species from the photo picker, or imported as a folder (a zip
  too on Android). Each photo is embedded once, when it's added; only embeddings are kept, in the
  app's files.
- **Splitting the photos:** each photo goes into training, checking (early stopping) or test
  photos by its number and the seed (70/15/15 by default). A photo keeps its share as more are
  added, so test photos are never trained on, however often the model is updated. The result
  screen reports accuracy on those test photos, per species, and the pair most often confused.
  Under the hood: the learning curves and the confusion matrix.
- **Adding species or photos later:** by default the model replays 20 earlier photos per species
  from the last model, with new species starting from their mean embedding; "Retrain all" trains
  from scratch instead. Every training option is under Advanced.
- **Honest percentages:** Calculate (streaming LDA) has fewer photos than embedding dimensions, so
  its raw scores are far too large and almost every answer, right or wrong, came out near 100 %.
  They're divided by a temperature (`Calibration`, 10-fold on the photos learnt from, never on the
  test photos), which doesn't change any answer. It's part of the saved weights, so a shared
  .tflite has it too; models trained before this need training again. Research mode is unchanged.
- **Try it:** the live camera, or a photo (which then replaces the camera with its own result).
  Predictions below Profile's minimum confidence aren't shown; with none left, it says so.
  **Unfamiliar photos** (`Familiarity`): with Most accurate models, a warning is shown with the
  results when the photo is less like its 3 nearest training photos (mean cosine similarity) than
  99 % of the training photos are like theirs, so each model has its own cutoff. Test photos and
  crops don't count, and it needs at least 20 training photos. Measured in December 2026 on the
  invasive plants and birds samples (simulated models of 2, 5 or 10 categories, 10 or 20 photos
  each): it flags 1–3 % of good new photos with 5 or 10 categories and 2–8 % with only 2 (17.5 %
  for the worst model), catches 98–100 % of everyday and generated pictures, but lets many
  look-alikes through (it caught 32–86 % of plant species a plant model never learned). The small
  MobileNet was too unreliable (1–35 % of plant photos caught by a bird model), so Fast models
  don't warn, nor do imported .tflite files without Herb Lens's photo embeddings. The backbone runs
  once: its embedding goes through the trained layers (`head.json`) and the check. A model shared
  by someone else, on a device without the backbone, uses a copy of its .tflite that outputs the
  embedding (`TfliteExport.embedder`), so nothing is downloaded.
  **Share .tflite:** the standalone model, with its labels inside, and, for Herb Lens, the trained
  layers (`herblens/model.json`) and up to 20 embeddings per species to replay
  (`herblens/replay.bin`), packed in the same way and ignored by TFLite tools.
- **Export with Python scripts** (`AnalysisExport`): a zip to use and check the model without the
  app: `model.tflite`, `labels.txt`, `head.json`, `manifest.json` (backbone, settings, how photos
  are read, the report), `embeddings.npy` with `examples.csv` (every photo of the last training,
  its species and its share: train, validation or test) and the scripts in
  `core/designsystem/.../composeResources/files/analysis/`: `predict.py` (a folder of photos),
  `evaluate.py` (labelled photos, one subfolder per species) and `reproduce.py` (recalculates the
  report from the embeddings; for Calculate models it also recalculates the model). Photos stay on
  the device. Python 3.9 to 3.12 with numpy, Pillow and ai-edge-litert. Checked on the 200-photo
  Train tab set (iPhone photos embedded in Python with the deployed DINOv2, then trained and
  exported by the app's code): `reproduce.py` matched the app's 96.7 % on 30 test photos and its
  confusion matrix, the recalculated weights within 1e-6; `evaluate.py` gave 95 % on 200 Redmi
  photos of the same species.
  Tests: `tools/analysis_tests/` (CI job `analysis-scripts`) run the scripts on a real export from
  the app (the fixture, without its model.tflite) and with a stand-in for LiteRT.
- **Importing a shared model:** one from Herb Lens can go on learning (new species or photos,
  replaying its packed sample so it keeps the old species); any other .tflite with labels inside
  can be used to identify, not trained.
- At least two species to train; the screen asks for 10 photos per species.
- **Share with everyone** (a trained model's results): uploads the same file through the upload
  Worker (`POST /models`, at most 25 MB) to R2, and lists it in Firestore (`sharedModels/{id}`:
  name, species, backbone, size, the sharer's uid, licence CC-BY-4.0). It needs sign-in, the
  sharing terms (accepted once) and names that pass `SharingRules`: 1–60 characters, 2–500
  species, no email, link or phone number, no obvious abuse. Only models trained in the app can
  be shared.
- **Models shared by others** (Your models): newest 200, listened to only while the screen is
  open. Add one (downloaded, then imported as above); report it (signed in; `modelReports`, and
  hidden for the reporter at once); hide everything its sharer shared (models and photos, on this
  device); or stop sharing your own (`DELETE /models/{id}` removes the file, uploader only). The
  administrator removes reported models in the Firestore console and bans accounts as for photos.
- **Hugging Face:** the confirm step's *Also publish it on Hugging Face (recommended)* is ticked by
  default. The entry is listed with `huggingFace: "requested"`, then the app asks the Worker
  (`POST /models/<id>/huggingface`, with the file's SHA-256). The Worker checks it's the sharer's,
  checks the names again, copies the file from R2 to `<HF_ORG>/<name>-<id>` with a model card
  (licence, species, how to use it, caution, credit to "a Med Herb Lens user", the papers to cite)
  and marks the entry `published` with `huggingFaceUrl`; the app links to it. The token is the
  Worker secret `HF_TOKEN`. If publishing fails, the entry stays `requested`: the hourly moderation
  workflow opens an issue and `tools/moderate.py publish-hf <id>` does it by hand. Stopping sharing,
  or the administrator removing a reported model, deletes the Hugging Face repository too.
- **Sharing that finishes:** the request is saved first (`ModelShareQueue`, under the app's
  `uploads/models/`), with the share's id, then run by the `UploadScheduler`: WorkManager on Android
  (it carries on after the app is swiped away, and waits for a connection), the app's scope on iOS
  (with background time) and the web, and again at every launch. Each step is safe to repeat. If it
  can't finish, the screen says it'll be shared when there's a connection; after 8 tries it gives up.
- **Encouraging sharing:** the training screen mentions that the model can be shared when it's
  done, and a trained model's results show an invitation to share until it is (the model then
  remembers its shared id).

## Sample datasets ("Try a sample")

A new user can make a first model without collecting photos. Under the Train tab's buttons,
**Try a sample** lists small packs of photos (10 to 30 categories, about 20 photos each, at most
about 50 MB); one tap shows the size, licence and credit, then downloads the pack, checks its
SHA-256, makes a new model named after it (Most accurate) and reads its training photos in, as
Import a folder does. It stops at the Train button: the user trains it. Each pack also holds a few
photos per category that the model never trains on; they stay with the model (`models/<id>/sample/`),
and Try it shows them under **Photos it hasn't seen** with the category each really is and its credit.
Try it opens on the first of them rather than the camera, and says above it that the model can only
name its own categories: with nothing else to answer, it can give a photo of anything 100 %.
The list shows a strip of each pack's photos (one per category) before it's downloaded, and the new
model shows three of each category's photos under its name, so the user sees what the pack holds.
The credit line stays on the model's page. **Explore more datasets** links to larger datasets on
Kaggle, Hugging Face, GitHub and other sites, each with a licence that allows reuse (the two
Kaggle datasets of this project, Beans, Oxford-IIIT Pet, DeepWeeds, PlantDoc, the augmented
PlantVillage leaves on Mendeley, Plant Seedlings, Fruits-360, EuroSAT), which the user downloads
there and imports. Some need rearranging into one folder per category first.

| Pack | Photos | Size | Licence | Check (DINOv2, trained on the pack) |
|---|---|---|---|---|
| `invasive-plants`: 10 species, iPhone photos to train on, Redmi photos to test | 200 + 40 | 33.2 MB | CC BY 4.0 (Zenodo 10.5281/zenodo.23473624) | 98.5 % on 200 Redmi photos, the same as at full size |
| `birds-australia`: 10 species, iNaturalist photos through GBIF | 200 + 40 | 33.5 MB | CC BY 4.0 and CC0 only; photographers in `CREDITS.csv` | 86.5 % on the other photos (83 % at full size) |

Only datasets whose licence allows redistribution are packed, with their attribution. Medical
images (X-rays and the like) are left for later; if added, they must be labelled as teaching
material, not for diagnosis.

**Making a pack:** describe it in `tools/samples/<id>.json`, then

    uv run --with pillow tools/make_sample_pack.py tools/samples/<id>.json --out build/samples

Photos are turned upright, converted to sRGB, scaled to 1024 px on the longer side and saved
without metadata (no GPS). With per-photo credits, only the licences listed are kept. The pack is
a zip of stored files (`pack.json`, `CREDITS.csv`, `README.txt`, `train/<category>/`,
`test/<category>/`, `preview/<category>/`: three 256 px squares), read in common code by
`StoredArchive`; it also writes `<id>.json` and `<id>-preview.jpg`, the strip for the list. The
built-in packs' strips are drawables (`core/designsystem/.../drawable/sample_<id>.jpg`); a pack
added through Remote Config can give one as `previewUrl`.

**Publishing:** `tools/publish_content.py sample build/samples/<id>.zip` uploads it to R2 as
`samples/<id>-<first 8 of its SHA-256>.zip`, checks it, and prints its catalog entry. The app has
the packs built in (`DefaultSampleDatasets.BUILT_IN`), so a new pack goes there with the next
release, or into the Remote Config key `sample_datasets` to add or change packs without one (see
[content-publishing.md](content-publishing.md)).

**Trying a pack before it's uploaded** (debug builds): put `samples.json` (`{"samples": [<id>.json's
entry, with "url": "<id>.zip">]}`) and the pack in the developer folder, which then replaces the list.

- Android: open the Train tab once first (the app makes the `samples` folder: one adb creates
  can't be read by the app on Android 15), then
  `adb push build/samples/. /sdcard/Android/data/com.uri.lee.dl/files/samples/`
- iOS: `xcrun devicectl device copy to … --destination Documents/samples` (simulator: the app's
  data container, `xcrun simctl get_app_container booted com.uri.lee.dl data`, then `Documents/samples/`)
- Web: a `samples/` folder in the local test-photo server's folder (port 8767, above)

## Research mode

**Opening it:** Profile → **Research mode** (the last row under App), in every build. Not
translated: it's for researchers; everyday training is the Train tab.

1. **Backbones:** MediaPipe's mobilenet_v3_small and mobilenet_v3_large (Apache 2.0) download
   from Google's public model storage, and DINOv2 ViT-S/14 (Apache 2.0, converted to LiteRT with
   8-bit weights, 22.8 MB) from the app's R2 bucket, the first time a run uses them (with a
   progress bar), then stay on the device. DINOv2 is much more accurate (about 96 % against
   75–80 % cross-device in the invasive-plants study) and slower to embed photos.
   Copies put in by hand are used instead when present: `Android/data/com.uri.lee.dl/files/backbones/`
   (adb), `Documents/backbones/` (iOS), or the local test-photo server on port 8767 (web, debug).
2. **Dataset:** one folder per species, photos inside (a wrapping folder is fine; other files,
   hidden files and `__MACOSX` are skipped). For stage-incremental runs, group the species
   folders into two or more stage folders, learnt in the order of their names (a leading number
   counts as a number): `1 Vietnam/<species>/…`, `2 Australia/<species>/…`.
   - Android: **Choose zip** or **Choose folder**. Some phones' folder pickers (Xiaomi HyperOS)
     show no folders at all; use a zip there.
   - iOS: **Choose folder** in Files; to use a zip, tap it in Files first to unpack it.
   - Web (Chrome): **Choose folder**.
   - Or, for long runs prepared from a computer, copy the dataset folder into the app's own
     `datasets/` folder; it is then offered on the screen without a picker.
     Android: `adb push <folder> /sdcard/Android/data/com.uri.lee.dl/files/datasets/`.
     iOS: Finder → the iPhone → Files → drag the folder onto Herb Lens, into `datasets` (or
     `xcrun devicectl device copy to … --destination Documents/datasets/<name>` for development builds).
3. **Test photos:** held out of the dataset (training and validation shares on sliders; at least
   5 % left to test), or **a separate test set**: another folder or zip with the same species
   folders (e.g. another phone's photos), chosen like the dataset.
4. Pick backbones, scenarios, strategies, seeds (1–10) and, optionally, the 100-unit hidden layer.
   **Start**.
5. **Leaving it running:**
   - Android: carries on with the screen off or in another app (a foreground service with a
     progress notification keeps the CPU awake).
   - iOS 26 and later: carries on with the phone locked or in another app; iOS shows the
     progress on the lock screen, and can end it if the phone gets busy. Older iOS: keep the app
     open (the screen stays on by itself).
   - Web: keep the tab open and in front, and the computer awake.
6. **If a run stops** (the app is closed or killed, the system ends it, the battery runs out):
   open Research mode again and tap **Resume**. Every finished run is saved as it goes, with the
   embeddings, so it carries on where it stopped without the dataset and without repeating rows.
7. When it's done, **Save results**: Android asks where to save, iOS opens the share sheet (Save
   to Files, AirDrop) and also keeps the zip in the app's `research/` folder (Finder, Files), the
   web downloads the zip. A stopped run can also be saved as it is (**Save results so far**).

The zip (`herblens-research-<platform>-<time>.zip`) holds:

- `README.txt`: device, dataset (photos per class, with stages), any test set, the plan and the run's log.
- `results/runs.csv`, `steps.csv`, `per_class.csv`, `confusion.csv`, `task_accuracy.csv`,
  `epochs.csv`: one row per observation, each naming device, platform, app version, dataset,
  test set ("held out" or its name), split (e.g. 70/15/15), backbone, scenario, strategy, seed and
  training settings, so files from several devices and runs stack directly.
  `steps.csv` holds the device readings: training time, memory before/after, CPU time, battery
  charge used (Android), battery level, charging state, thermal state.
- `results/embedding.csv`: backbone load time and per-photo embedding time (median, mean, p90),
  for the dataset and any test set.
- `models/<backbone>/model.tflite`: a standalone classifier trained on every photo, with its
  `labels.txt` inside and next to it; `head.json` for continuing training in the app.

For energy figures on Android, run unplugged: the charge counter only falls while discharging.
