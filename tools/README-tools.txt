BUCH2EPUB - convert book photos (folder or zip parts from the Eolas app) into an EPUB
(German version: README-tools.de.txt, German batch file: Buch-umwandeln.de.bat)
=======================================================

INSTALL ONCE (PowerShell, run each line separately)
  winget install -e --id Python.Python.3.12
  winget install -e --id UB-Mannheim.TesseractOCR
  py -3 -m pip install opencv-python-headless numpy pillow pyspellchecker
Then close PowerShell and open it again.
For German books also tick "German" under "Additional language data" in the Tesseract
installer (or put deu.traineddata into C:\Program Files\Tesseract-OCR\tessdata).

USE
1. Create one folder per book and put the photos in it.
   - Landscape photo = double page (gets split), portrait photo = single page.
   - Order = file names alphabetically (phone photos are usually sorted already).
   - Photo of the cover: rename the file to "cover.jpg".
   Zip parts from the Eolas app: put all parts into one folder and drag that folder
   (or the zip files) onto the bat file. Title, author, language, cover, order and
   page types then come from manifest.json, so the prompts can stay empty.
2. Drag the folder onto "Convert-book.bat". Enter title, author and language.
3. Next to the folder you get "<Title>.epub" and "<Title> - Check report.txt".

Or in PowerShell:
  py -3 buch2epub.py "D:\Books\MyBook" --title "Title" --author "Name" --lang eng
Add --clean for scans that are already straightened (e.g. from vFlat).
If the first photo is the cover (without renaming): --cover-first
German messages and report: --ui de   (or set the environment variable B2E_UI=de)

PHOTO TIPS
- Hold the book flat, shoot from above, do not cut off the page edge.
- Fingers only at the bottom edge. Shadows in the gutter are fine.

WHAT THE SCRIPT CAN / CANNOT DO
- Can: even out light and shadow, straighten skew and page curvature, recognise text,
  remove running heads/page numbers/hyphenation, detect paragraphs and chapters
  (centred ALL-CAPS lines), crop the cover, build the EPUB, check completeness
  (missing zip parts or photos, gaps in the page numbers).
- Italics: the slant of every word is measured; italic words, lines and paragraphs
  (e.g. italic introductions or verses) become italic in the EPUB. Single italic words
  inside upright text are only taken over when the slant is clear.
- Illustrations: pages of type "illustration" (Eolas app) are embedded as pictures,
  pages of type "blank" are skipped. Drawings on text pages are cut out and embedded
  where they stand (after the paragraph they interrupt); a drawing on a page without
  text comes after the next chapter heading. Small centred ornaments between paragraphs
  (scene breaks) are kept as small pictures.
- Cannot yet: footnotes, tables and columns. Pages with little text
  are listed in the check report.
- Skim the check report before reading: it lists uncertain lines and words that are
  not in the dictionary (mostly real recognition errors).

EOLAS RECEIVER (send scans from the phone to this PC over Wi-Fi)
1. Copy "eolas-receiver.py" and "Eolas-receiver.bat" into a subfolder of your books folder,
   e.g. D:\Claude\E-Books\_eolas. Books then land in D:\Claude\E-Books\<Book title>\scans.
2. Double-click "Eolas-receiver.bat". On the first start Windows asks about the firewall:
   allow "Private networks". The window shows a 6-digit pairing code.
3. In Eolas press "Send to PC" and enter the code once.
The receiver closes itself once a book has arrived completely; start it again for the next book.
(Add --stay to the bat call to keep it running.)
Start the receiver by hand before each book (Eolas reminds you).
