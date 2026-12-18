# Eolas

**Language:** English · [Deutsch](README.de.md)

Android app (Irish for "knowledge, information"): photograph a book page by page with your phone camera, pack the photos into numbered zip parts with a `manifest.json`, and send them to Claude, which builds an EPUB from them. The EPUB then goes into your Calibre library via XReader.

The app UI is English by default and switches to German automatically when the phone language is German.

## Features
- Camera with frame, gutter line and optional hints (too dark, finger in the picture, page edge cut off, blurry)
- Shutter button, volume key or auto shutter
- Page types (text, illustration, contents, blank, footnotes, title page), spread or single page
- A short vibration pulse after each photo is saved
- Scan the ISBN barcode and fetch title, author, language and cover online (Open Library, Google Books)
- Several books in progress, free-space display, screen stays on
- "Book finished" creates zip parts (original photos in full resolution, at most 80 photos per part) and sends them over Wi-Fi to the Eolas receiver on the PC (`tools/eolas-receiver.py`), into `<books folder>\<Book title>\scans`. Afterwards only the short request text is shared to Claude ("Send to" the project "E-Books"). "More …" → "Share menu" still shares the zips directly; for that, Eolas repacks shrunken copies (at most 3600 px, JPEG quality 85, below 28 MB per part, batches of 20) because Claude takes at most 30 MB per file and 20 files per message
- Before packing, the app warns about anything forgotten (cover, title, author, too few photos)
- Photos are only deleted after explicit confirmation
- **Update function:** Eolas checks the latest GitHub release at start (at most every 12 hours) and on demand (gear → "Check for updates"), downloads the APK and starts the installation.
- Two designs, each light and dark: Celtic Editorial (default) and Digital Scriptorium. Gear button at the top right → Settings → "Design"; "like the system" follows the phone's dark mode. Colours come from `design/themes.json`; after changing it run `python3 design/gen-theme-res.py`

## Zip package (`manifest.json`, format `buchscan-1`)
Fields: `title`, `author`, `language` (Tesseract code), `isbn`, `part`, `parts`, `photos_total`, `pages_total`, `cover`, `pages[]` with `n`, `file`, `type` (`text|illustration|contents|blank|footnotes|title`), `mode` (`spread|single`), `book_pages`, `part`. Photos are named `0001.jpg`, `0002.jpg` ... (each part holds only a slice, the manifest is complete in every part). The cover is `cover.jpg` in part 1.

Conversion to EPUB is done by `buch2epub.py` (folder `tools/`; messages are English by default, `--ui de` for German). It also checks completeness (missing zip parts, missing photos, missing cover, gaps in the page numbers).

## Build
Requires: `aapt`, `apksigner`, `zipalign`, `dalvik-exchange`, `android-sdk-platform-23`, `libzxing-core-java`, a JDK.

```
./build.sh /path/to/eolas.jks     # writes dist/eolas-<version>.apk
```
The version lives in `VERSION` (x.y.z); the version code is x·10000 + y·100 + z. **Never put the signing key `eolas.jks` into the repo** (`.gitignore`), otherwise updates over an existing installation stop working. The password is read from `EOLAS_KS_PASS` (default: see `build.sh`).

Strings live in `res/values/strings.xml` (English, default) and `res/values-de/strings.xml` (German).

## Publish (app update)
1. Raise `VERSION`, commit and push to `main`.
2. Write the release notes into a file and run `tools/release.sh /path/to/eolas.jks notes.md`. It builds the APK and pushes it in a helper tag `apk-v<version>` (a commit outside all branches); the workflow `.github/workflows/release.yml` creates the release `v<version>` with the APK and deletes the helper tag. No extra branch.
3. Eolas finds the release via "latest release" on next start or with "Check for updates".
