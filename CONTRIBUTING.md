# Contributing

Ideas, bug reports and pull requests are welcome in [Issues](https://github.com/LumixX-Mensy/LuxTik/issues).

LuxTik is a small layer on top of [Hushfeed](https://github.com/SysAdminDoc/hushfeed). If a problem shows up in Hushfeed too, please report it there, so everyone gets the fix.

- The map of the code is in [docs/HUSHFEED.md](docs/HUSHFEED.md) and [concepts/patch-development.md](concepts/patch-development.md).
- Build with `./gradlew :patches:buildAndroid`. After adding or removing a patch, run `./gradlew :patches:generatePatchesList` too.
- Tests: `./gradlew :patches:test :extensions:tiktok:testDebugUnitTest`. On Windows the second one needs JDK 25, because some cases replace a file that already exists. Set `HUSHFEED_FIXTURE_DIR` to a folder with your own `tiktok-48.3.3.apk` to check the patches against the real app.
- Texts are English in the code, with the translations in `extensions/tiktok/src/main/l10n`. Run `python scripts/gen-l10n.py` after a change there.

## Putting out an update

1. Make `version` in `gradle.properties` bigger.
2. Add a section for it at the top of `CHANGELOG.md`.
3. Push to `main`. GitHub builds the patches, makes the release and updates `patches-bundle.json`, which Morphe Manager reads.

Never commit a TikTok APK or a signing key.

Code taken from another project keeps its notices, and the file gets a clear `Forked from:` URL when the origin is not already stated.
