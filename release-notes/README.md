# Release notes

Store text for each release, one folder per version, kept so later releases can reuse and compare it.

- `play-release-notes.txt`: Google Play "Release notes", one block per Play locale tag (500 characters max each).
- `app-store-whats-new.txt`: App Store Connect "What's New in This Version", by App Store language name.
- `app-store-promotional-text.txt`: App Store Connect "Promotional Text" (170 characters max).
- `app-review-note.txt`: the note to App Review (4,000 characters max). The contact email is left out here, as the repository is public.

The App Store texts go up in one go with the "App Store listing" workflow (Actions tab), which also
reads `app-store-screenshots/description-all-languages.txt` and
`app-store-screenshots/subtitle-keywords-all-languages.txt`. Run it with "apply" off first to see
what would change.

The Play listing (play-store-screenshots/listing.md) and a draft release's notes go up with the
"Play listing" workflow the same way.
