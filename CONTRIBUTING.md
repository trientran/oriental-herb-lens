# Contributing to Med Herb Lens

Thank you for your interest in Med Herb Lens. Bug reports, questions, translations, photos and code
are all welcome.

## Reporting a problem or asking a question

Open an issue at [github.com/trientran/oriental-herb-lens/issues](https://github.com/trientran/oriental-herb-lens/issues).
For a bug, say which platform (Android, iOS or web), the app version (Profile shows it), what you
did, what you expected and what happened. Screenshots help. Security problems go by email to the
maintainer instead (see below), not to a public issue.

## Getting support

This is a research project maintained by one person, so answers can take a few days. Questions are
answered in the issue tracker, where others can find them later.

## Contributing code

1. Fork the repository and create a branch from `develop`.
2. Build and run the app as described in the README's "For developers" section. Files with secrets
   (`local.properties`, `google-services.json`, `GoogleService-Info.plist`, `Secrets.xcconfig`)
   are not in the repository; ask in an issue if you need help building without them.
3. Keep changes focused, and add or update tests for what you change. Shared code goes in the
   common Kotlin source sets of `core/*` and `feature/*`.
4. Run the checks before opening a pull request:

   ```bash
   ./gradlew checkModuleRules testDebugUnitTest testAndroidHostTest jsNodeTest wasmJsNodeTest lintDebug
   ./gradlew iosSimulatorArm64Test   # on a Mac
   python3 tools/check_translations.py
   ```

5. Open a pull request against `develop` and describe what it changes and why. CI runs the same
   checks on every pull request.

By contributing you agree that your contribution is licensed under the Apache License 2.0, the
licence of this repository.

## Other ways to help

- Share photos of plants from inside the app (signed in), and suggest common names.
- Improve a translation of the interface.
- Cite the app in your work (see the README).

## Code of conduct

Everyone taking part is expected to follow the [code of conduct](CODE_OF_CONDUCT.md).

## Contact

Trien Phat Tran, University of New England: [ttran72@myune.edu.au](mailto:ttran72@myune.edu.au)
