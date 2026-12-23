# Med Herb Lens

English · [Tiếng Việt](README.vi.md)

Identify medicinal herbs with your phone's camera, browse 4,799 plant species with their Vietnamese
and English names, and train image classifiers of your own, all on your device. Med Herb Lens runs
on Android, iOS and the web.

> **A research preview.** Med Herb Lens is a research project. Its herb model is our own: it was
> trained by our team, runs on your device and knows 2,721 species, but we don't have enough photos
> yet for most of them, so its results are often wrong. No other company's identification service
> is used. Never eat a plant or use it as medicine because of what the app says.

## Get the app

- In your browser: [medherblens.com/app](https://medherblens.com/app/)
- Android: [Google Play](https://play.google.com/store/apps/details?id=com.uri.lee.dl)
- iPhone and iPad: [App Store](https://apps.apple.com/app/id6819173768)

## What it does

- **Identify.** Point the camera at a plant or pick photos; the app suggests which species it may
  be, with its confidence. *Whole view* identifies everything in sight; *Pick a plant* finds each
  plant and identifies one at a time. Identification happens on the device and works offline.
- **Browse and search.** 4,799 species from the [GBIF](https://www.gbif.org) backbone taxonomy,
  searchable by common name in any language (with or without diacritics) or scientific name. Each
  species shows its names in your language and in English, classification and full GBIF record, with
  reference photos from GBIF and iNaturalist contributors and photos shared by users.
- **Saved.** Favourites and the herbs you viewed recently.
- **Contribute.** Signed-in users share photos of herbs (with where they were taken) and suggest
  common names in any of the interface's languages. Shared photos can be reported, and a
  contributor's photos hidden.
- **In 60 languages.** The interface follows the device's language (or, on the web, the one you
  pick): English and Vietnamese, written for the app, and 58 more, machine-translated, laid out
  right to left for Arabic, Persian, Hebrew and Urdu. Species names are
  published ones from GBIF, never machine-translated: English where your language has none. The
  privacy policy and the terms stay in English and Vietnamese, and the research survey's letter in
  English.
- **Train your own model.** Collect photos of the plants you care about, train a classifier on the
  device and try it with the camera. Share it as a standard `.tflite` file that carries its own
  species list, so it works in any app that runs TensorFlow Lite models; imported into Med Herb
  Lens on another device, it can go on learning there. You can also share a model with everyone
  in the app.
- **Research mode.** Run continual-learning experiments on the device: choose a dataset, scenarios,
  strategies and seeds, leave the device running (even with the screen off), then save one archive
  with every result, the device's measurements and the trained models.
- **How to cite.** The papers behind the app, in Profile, ready to copy.

## Privacy

Photos are identified on your device and leave it only when you choose to share them. The app sends
anonymous usage statistics (such as which herbs are identified) for research, with no name, email,
photo or place; you can turn them off in Profile. No ads, no tracking. Details in the
[privacy policy](https://medherblens.com/pages/privacy-policy.html).

## Research and how to cite

If you use Med Herb Lens, its data or its code in your work, please cite:

Tran, T. P., Ud Din, F., Brankovic, L., Sanin, C., & Hester, S. M. (2025). Med Herb Lens: A
prototype AI app for medicinal plant identification. *Procedia Computer Science*, 270, 2603–2612.
[https://doi.org/10.1016/j.procs.2025.09.382](https://doi.org/10.1016/j.procs.2025.09.382)

Tran, T. P., Ud Din, F., Brankovic, L., Sanin, C., & Hester, S. M. (2026). Resource-efficient
continual learning for medicinal plant identification: A periodic retraining approach for
edge-deployed agricultural IoT applications. *IoT*, 7(3), 57.
[https://doi.org/10.3390/iot7030057](https://doi.org/10.3390/iot7030057)

## Built with

- [Kotlin Multiplatform](https://kotlinlang.org/docs/multiplatform.html) and
  [Compose Multiplatform](https://www.jetbrains.com/compose-multiplatform/): one app for Android,
  iOS and the web
- [LiteRT](https://ai.google.dev/edge/litert) (TensorFlow Lite) for on-device identification, with
  [MediaPipe](https://ai.google.dev/edge/mediapipe) image embedders as the backbones of
  user-trained models; their final layers train in shared Kotlin
- [Firebase](https://firebase.google.com): sign-in, shared photos and name suggestions, usage
  statistics, remote settings and App Check
- [Cloudflare](https://www.cloudflare.com): the website and web app (Pages), photo and model
  storage (R2) and uploads (Workers)
- [GBIF](https://www.gbif.org): the species catalog and reference photos

## License

The code is licensed under the [Apache License 2.0](LICENSE). The herb identification model, the
species catalog as compiled for the app, the documentation and website text, and images are
licensed under the [Creative Commons Attribution 4.0 International licence (CC BY 4.0)](LICENSE-CC-BY-4.0):
you may share and adapt them for any purpose, as long as you give credit (see *Research and how to
cite*). [NOTICE](NOTICE) says which is which.

Others' work the app includes keeps its own terms: the catalog draws on GBIF data, reference
photos remain their creators' (each shown with its licence, many for non-commercial use only),
the MediaPipe embedders are under Apache 2.0, and each library under its own licence. Models
people share in the app are theirs, shared under CC BY 4.0.

## Contact

Trien Phat Tran, University of New England:
[ttran72@myune.edu.au](mailto:ttran72@myune.edu.au) or [tptrien@gmail.com](mailto:tptrien@gmail.com)

<!-- about:end (the website's About page shows everything above this line) -->

## For developers

The repository holds every platform: `androidApp`, `iosApp` (Xcode), `webApp`, the shared
`composeApp`, `core/*` and `feature/*` modules, the Firebase rules (`firebase/`), the photo-upload
Worker (`workers/photo-upload`) and the website (`website/`).

```bash
./gradlew :androidApp:installDebug              # Android, on a connected device
./gradlew :webApp:jsBrowserDevelopmentRun       # the web app at http://localhost:8080
./gradlew :webApp:site                          # the whole website, with this README as its About page
```

iOS: `cd iosApp && pod install`, then open `iosApp.xcworkspace` in Xcode.

Secrets aren't in the repository: `local.properties`, `google-services.json`,
`GoogleService-Info.plist` and `Secrets.xcconfig` come from the project's maintainers.

### Building without the project's secrets

A fresh clone builds and runs without any of them. Identification, browsing, training and Research
mode work offline; sign-in, sharing photos and models, and usage statistics need the project's
Firebase and stay off.

You need a JDK 21 or newer (Gradle downloads the JDK it runs on), and for Android the Android SDK
(Android Studio installs it). For iOS: a Mac with Xcode 26 or newer and CocoaPods.

```bash
git clone https://github.com/trientran/oriental-herb-lens.git && cd oriental-herb-lens
./gradlew :androidApp:assembleDebug       # androidApp/build/outputs/apk/debug/androidApp-debug.apk
./gradlew :webApp:jsBrowserDevelopmentRun # the web app at http://localhost:8080
```

Without `google-services.json` the Android build uses `androidApp/google-services.placeholder.json`
and says so. For iOS, copy the placeholder config, then build and run in a simulator:

```bash
cp iosApp/Configuration/GoogleService-Info.placeholder.plist iosApp/iosApp/GoogleService-Info.plist
cd iosApp && LANG=en_US.UTF-8 pod install && open iosApp.xcworkspace
```

The [Fresh clone build](.github/workflows/fresh-clone.yml) workflow builds the same way on every
change; each run keeps a debug APK and the web app as artifacts that can be downloaded and
installed. The released app is on Google Play, the App Store and
[medherblens.com/app](https://medherblens.com/app/).

More in `docs/`: the [release steps](docs/release.md), [publishing the herb model and catalog](docs/content-publishing.md),
[user-trained models and Research mode](docs/user-trained-models.md), the
[security and privacy measures](docs/security.md) and the [manual test script](docs/manual-test-script.md).
