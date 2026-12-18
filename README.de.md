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
- «Buch fertig» erstellt Zip-Teile (Originalfotos in voller Auflösung, höchstens 80 Fotos pro Teil) und schickt sie per WLAN an den Eolas-Empfänger auf dem PC (`tools/eolas-receiver.py`), nach `<Bücherordner>\<Buchtitel>\scans`. Danach wird nur noch der kurze Auftragstext an Claude geteilt («Senden an» das Projekt «E-Books»). «Mehr …» → «Teilen-Menü» teilt die Zips weiterhin direkt; dafür packt Eolas verkleinerte Kopien neu (höchstens 3600 px, JPEG-Qualität 85, unter 28 MB pro Teil, Gruppen zu 20), weil Claude höchstens 30 MB pro Datei und 20 Dateien pro Nachricht annimmt
- Fotos werden erst nach ausdrücklicher Bestätigung gelöscht
- **Update-Funktion:** Eolas fragt beim Start (höchstens alle 12 Stunden) und über Zahnrad → «Nach Update suchen» das neueste GitHub-Release ab, lädt die APK und startet die Installation.
- Zwei Designs, je hell und dunkel: Celtic Editorial (Standard) und Digital Scriptorium. Zahnrad oben rechts → Einstellungen → «Design»; «wie System» folgt dem Dunkelmodus des Handys. Die Farben stehen in `design/themes.json`; nach einer Änderung `python3 design/gen-theme-res.py` ausführen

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
1. `VERSION` erhöhen, committen und auf `main` pushen.
2. Die Änderungen in eine Datei schreiben und `tools/release.sh /pfad/zu/eolas.jks notes.md` ausführen. Das Skript baut die APK und pusht sie in einem Hilfs-Tag `apk-v<Version>` (ein Commit ausserhalb aller Zweige); der Workflow `.github/workflows/release.yml` legt daraus das Release `v<Version>` mit der APK an und löscht den Hilfs-Tag. Kein eigener Zweig.
3. Eolas findet das Release über «neuestes Release» beim nächsten Start oder mit «Nach Updates suchen».
