**Sprache:** [English](README.md) · Deutsch

# Eolas

Android-App (Irisch für «Wissen, Information»): Bücher mit der Handykamera seitenweise fotografieren, als nummerierte Zip-Teile mit `manifest.json` packen und an Claude senden, das daraus ein EPUB baut. Das EPUB kommt über XReader in die Calibre-Bibliothek.

## Funktionen
- Oberfläche auf Englisch (Standard) und Deutsch; die Sprache folgt der Systemsprache des Telefons
- Kamera mit Rahmen, Falzlinie und optionalen Hinweisen (zu dunkel, Finger im Bild, Rand abgeschnitten, unscharf)
- Ein kurzer Vibrationsimpuls nach dem Speichern jedes Fotos
- Auslösen per Knopf, Lautstärketaste oder Auto-Auslöser
- Seitentypen (Text, Illustration, Inhaltsverzeichnis, leer, Fussnoten, Titelseite), Doppel- oder Einzelseite
- ISBN-Barcode scannen und Titel, Autor, Sprache und Cover online holen (Open Library, Google Books)
- Mehrere Bücher in Arbeit, freier Speicher, Bildschirm bleibt an
- «Buch fertig» erstellt Zip-Teile (je höchstens 80 Seiten oder 28 MB, unter der Upload-Grenze von Claude mit 30 MB; gepackt werden verkleinerte Kopien mit höchstens 3600 px an der langen Seite und JPEG-Qualität 85, die Originale bleiben unverändert; mehr als 20 Teile werden in Gruppen zu 20 geteilt), speichert sie in `Downloads/Eolas` und legt den Auftragstext in die Zwischenablage. Ein Hinweis erklärt, wie man sie im Claude-Projekt «E-Books» anhängt (ein Thread pro Buch); dort gibt es «Claude öffnen» und «Direkt teilen»
- Fotos werden erst nach ausdrücklicher Bestätigung gelöscht
- **Update-Funktion:** Eolas fragt beim Start (höchstens alle 12 Stunden) und auf Knopfdruck («Nach Update suchen») das neueste GitHub-Release ab, lädt die APK und startet die Installation.

## Zip-Paket (`manifest.json`, Format `buchscan-1`)
Felder: `title`, `author`, `language` (Tesseract-Code), `isbn`, `part`, `parts`, `pages_total`, `cover`, `pages[]` mit `n`, `file`, `type` (`text|illustration|contents|blank|footnotes|title`), `mode` (`spread|single`), `part`. Die Fotos heissen `0001.jpg`, `0002.jpg` … (in jedem Teil liegt nur ein Ausschnitt, das Manifest ist in jedem Teil vollständig). Das Cover liegt in Teil 1 als `cover.jpg`.

Die Umwandlung in ein EPUB macht `buch2epub.py` (Ordner `tools/`, Meldungen deutsch mit `--ui de`).

## Bauen
Benötigt: `aapt`, `apksigner`, `zipalign`, `dalvik-exchange`, `android-sdk-platform-23`, `libzxing-core-java`, JDK.

```
./build.sh /pfad/zu/eolas.jks     # schreibt dist/eolas-<Version>.apk
```
Die Version steht in `VERSION` (x.y.z); der Versionscode ist x·10000 + y·100 + z. **Den Signaturschlüssel `eolas.jks` nicht ins Repo legen** (`.gitignore`), sonst ist kein Update über die bisherige Installation mehr möglich. Das Passwort steht in `EOLAS_KS_PASS` (Standard siehe `build.sh`).

## Veröffentlichen (Update für die App)
1. `VERSION` erhöhen, bauen, `dist/NOTES.md` mit den Änderungen schreiben.
2. `dist/eolas-<Version>.apk` und `dist/NOTES.md` auf den Zweig `pakete` pushen.
3. Der Workflow `.github/workflows/release.yml` legt das Release `v<Version>` an. Eolas erkennt es beim nächsten Start.
