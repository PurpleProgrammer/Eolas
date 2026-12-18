package ch.homebrew.eolas;

import android.app.Activity;
import android.app.ProgressDialog;
import android.content.*;
import android.net.Uri;
import android.widget.Toast;
import java.io.File;
import java.util.*;

/** Export und Senden an Claude. */
class Flow {
    static final String CLAUDE_PKG = "com.anthropic.claude";

    static void export(final Activity a, final Book b, final Runnable after) {
        final ProgressDialog pd = new ProgressDialog(a);
        pd.setTitle("Zip-Pakete werden erstellt");
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setCancelable(false);
        pd.setMax(b.pages.size() + 1);
        pd.show();
        new Thread(new Runnable() { public void run() {
            String err = null;
            try {
                Exporter.run(b, new Exporter.Progress() {
                    public void step(final int d, final int t) {
                        a.runOnUiThread(new Runnable() { public void run() { pd.setMax(t); pd.setProgress(d); } });
                    }
                });
            } catch (Exception e) { err = e.toString(); }
            final String er = err;
            a.runOnUiThread(new Runnable() { public void run() {
                pd.dismiss();
                if (er != null) Toast.makeText(a, "Fehler beim Packen: " + er, Toast.LENGTH_LONG).show();
                else if (after != null) after.run();
            } });
        } }).start();
    }

    static String prompt(Book b, int parts) {
        return "Bitte erstelle aus diesem Buch-Scan ein EPUB.\n"
            + "Buch: " + b.title + (b.author.length() > 0 ? " von " + b.author : "")
            + " (" + b.pages.size() + " Fotos mit " + b.pageCount() + " Buchseiten, " + parts + " Zip-Teil" + (parts == 1 ? "" : "e") + ").\n"
            + "Reihenfolge, Titel, Autor, Sprache, Cover und Seitentypen stehen in der manifest.json jedes Teils "
            + "(mode spread = Doppelseite, single = Einzelseite; type illustration = als Bild einbetten).\n"
            + "Ablauf: Fotos entzerren, OCR mit Tesseract in der Sprache aus dem Manifest, Kopfzeilen und Seitenzahlen entfernen, "
            + "Absätze und Kapitel erkennen, Illustrationen und Cover einbetten, EPUB 3 bauen und mit epubcheck prüfen. "
            + "Prüfe dabei, ob alle Seiten vorhanden sind (Zip-Teile komplett, Seitenzahlen lückenlos, Cover da), und sag mir ausdrücklich, was fehlt oder vergessen wurde. "
            + "Gib mir das EPUB und einen Prüfbericht mit unsicheren Stellen zurück.";
    }

    static void send(Activity a, Book b, boolean directToClaude) {
        List<File> zips = b.zips();
        if (zips.isEmpty()) { Toast.makeText(a, "Zuerst «Buch fertig» drücken", Toast.LENGTH_LONG).show(); return; }
        String text = prompt(b, zips.size());
        try {
            ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("Claude-Auftrag", text));
        } catch (Exception e) { }
        ArrayList<Uri> uris = new ArrayList<Uri>();
        for (File f : zips) uris.add(ShareProvider.uriFor(b, f));
        Intent i = new Intent(uris.size() == 1 ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE);
        i.setType("application/zip");
        if (uris.size() == 1) i.putExtra(Intent.EXTRA_STREAM, uris.get(0));
        else i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        i.putExtra(Intent.EXTRA_TEXT, text);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        ClipData cd = ClipData.newRawUri("zip", uris.get(0));
        for (int k = 1; k < uris.size(); k++) cd.addItem(new ClipData.Item(uris.get(k)));
        i.setClipData(cd);
        if (directToClaude) {
            Intent d = new Intent(i);
            d.setPackage(CLAUDE_PKG);
            try {
                a.startActivity(d);
                Toast.makeText(a, "Auftragstext ist in der Zwischenablage – im Chat einfügen", Toast.LENGTH_LONG).show();
                return;
            } catch (ActivityNotFoundException e) {
                Toast.makeText(a, "Claude-App nicht direkt erreichbar – Teilen-Menü", Toast.LENGTH_LONG).show();
            }
        }
        a.startActivity(Intent.createChooser(i, "Buch senden"));
    }
}
