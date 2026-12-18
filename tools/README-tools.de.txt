BUCH2EPUB - Buchfotos (Ordner oder Zip-Teile der Eolas-App) in ein EPUB umwandeln
=======================================================

EINMALIG INSTALLIEREN (PowerShell, jede Zeile einzeln ausfuehren)
  winget install -e --id Python.Python.3.12
  winget install -e --id UB-Mannheim.TesseractOCR
  py -3 -m pip install opencv-python-headless numpy pillow pyspellchecker
Danach PowerShell einmal schliessen und neu oeffnen.
Fuer deutsche Buecher zusaetzlich: bei der Tesseract-Installation "German" unter
"Additional language data" anhaken (oder die Datei deu.traineddata in den Ordner
C:\Program Files\Tesseract-OCR\tessdata legen).

BENUTZEN
1. Pro Buch einen Ordner anlegen und die Fotos hineinlegen.
   - Querformat-Foto = Doppelseite (wird geteilt), Hochformat = Einzelseite.
   - Reihenfolge = Dateinamen alphabetisch (Handyfotos sind meist schon richtig sortiert).
   - Foto des Umschlags: Datei in "cover.jpg" umbenennen.
   Zip-Pakete der Eolas-App: alle Teile in einen Ordner legen und diesen Ordner
   (oder die Zip-Dateien) auf die Bat-Datei ziehen. Titel, Autor, Sprache, Cover,
   Reihenfolge und Seitentypen kommen dann aus der manifest.json, Eingaben koennen leer bleiben.
2. Den Ordner auf "Buch-umwandeln.de.bat" ziehen (deutsche Meldungen; die englische Fassung heisst Convert-book.bat). Titel, Autor und Sprache eingeben.
3. Neben dem Ordner entstehen "<Titel>.epub" und "<Titel> - Pruefbericht.txt".

Alternativ in PowerShell:
  py -3 buch2epub.py "D:\Buecher\MeinBuch" --titel "Titel" --autor "Name" --sprache eng --ui de
Schon entzerrte Scans (z. B. aus vFlat) mit dem Zusatz --sauber verarbeiten.
Ist das erste Foto der Umschlag, ohne Umbenennen: --cover-erstes

FOTOTIPPS
- Buch flach halten, von oben fotografieren, Seitenrand nicht abschneiden.
- Finger nur am unteren Rand. Schatten am Falz sind kein Problem.

WAS DAS SKRIPT KANN / NICHT KANN
- Kann: Licht und Schatten ausgleichen, Schraeglage und Buchwoelbung gerade ziehen,
  Text erkennen, Kopfzeilen/Seitenzahlen/Silbentrennung entfernen, Absaetze und Kapitel
  (zentrierte GROSSBUCHSTABEN-Zeilen) erkennen, Umschlag zuschneiden, EPUB bauen.
- Kursivschrift: Die Neigung jedes Worts wird gemessen; kursive Woerter, Zeilen und
  Absaetze (z. B. kursive Einleitungen oder Verse) werden im EPUB kursiv. Einzelne kursive
  Woerter mitten in normalem Text werden nur bei deutlicher Neigung uebernommen.
- Illustrationen: Seiten mit Typ "Illustration" (Eolas-App) werden als Bild eingebettet,
  Seiten mit Typ "Leer" uebersprungen. Zeichnungen auf Textseiten werden ausgeschnitten
  und an ihrer Stelle eingebettet (nach dem Absatz, den sie unterbrechen); eine Zeichnung
  auf einer Seite ohne Text steht nach der naechsten Kapitelueberschrift. Kleine zentrierte
  Schmuckzeichen zwischen Absaetzen (Szenenwechsel) bleiben als kleine Bilder erhalten.
- Kann noch nicht: Fussnoten, Tabellen und Spalten. Seiten mit wenig Text meldet der Pruefbericht.
- Den Pruefbericht vor dem Lesen kurz durchsehen: er listet unsichere Zeilen und
  Woerter, die nicht im Woerterbuch stehen (meist echte Erkennungsfehler).

EOLAS-EMPFÄNGER (Scans per WLAN vom Handy auf diesen PC schicken)
1. "eolas-receiver.py" und "Eolas-receiver.bat" in einen Unterordner des Bücherordners kopieren,
   z. B. D:\Claude\E-Books\_eolas. Die Bücher landen dann in D:\Claude\E-Books\<Buchtitel>\scans.
2. "Eolas-receiver.bat" doppelklicken. Beim ersten Start fragt Windows nach der Firewall:
   "Private Netzwerke" erlauben. Das Fenster zeigt einen 6-stelligen Kopplungscode.
3. In Eolas "An PC senden" drücken und den Code einmal eingeben.
Der Empfänger schliesst sich selbst, sobald ein Buch vollständig angekommen ist; für das nächste Buch neu starten.
(Mit --stay beim Aufruf der bat-Datei läuft er weiter.)
Den Empfänger vor jedem Buch von Hand starten (Eolas erinnert daran).
