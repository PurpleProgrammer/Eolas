package ch.homebrew.eolas;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.StatFs;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.List;

public class MainActivity extends Activity {
    LinearLayout list;
    TextView storage;

    protected void onCreate(Bundle s) {
        super.onCreate(s);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFF121212);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = Util.dp(this, 16);
        root.setPadding(p, p * 2, p, p);
        sv.addView(root);
        TextView h = new TextView(this);
        h.setText("Eolas");
        h.setTextSize(28);
        h.setTextColor(Color.WHITE);
        root.addView(h);
        TextView ver = new TextView(this);
        ver.setText("Version " + Updater.currentName(this) + "  ·  Nach Update suchen");
        ver.setTextColor(0xFF64B5F6);
        ver.setPadding(0, Util.dp(this, 2), 0, Util.dp(this, 2));
        ver.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            Toast.makeText(MainActivity.this, "Suche nach Update …", Toast.LENGTH_SHORT).show();
            Updater.check(MainActivity.this, false);
        } });
        root.addView(ver);
        storage = new TextView(this);
        storage.setTextColor(0xFFB0BEC5);
        storage.setPadding(0, Util.dp(this, 4), 0, Util.dp(this, 12));
        root.addView(storage);
        Button nb = Util.button(this, "+ Neues Buch", 0xFF2E7D32);
        root.addView(nb, Util.lp(this, -1, -2, 0));
        nb.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            final Book b = Book.create(MainActivity.this, "Neues Buch");
            BookDialog.show(MainActivity.this, b, true, new Runnable() { public void run() { scan(b); } });
        } });
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);
        setContentView(sv);
    }

    protected void onResume() { super.onResume(); refresh(); Updater.resumePending(this); }

    protected void onStart() { super.onStart(); Updater.autoCheck(this); }

    void scan(Book b) {
        Intent i = new Intent(this, ScanActivity.class);
        i.putExtra("book", b.dir.getName());
        startActivity(i);
    }

    void refresh() {
        StatFs fs = new StatFs(getExternalFilesDir(null).getPath());
        long free = fs.getAvailableBytes();
        storage.setText("Frei: " + Util.mb(free) + " (reicht für ca. " + (free / (5L * 1024 * 1024)) + " Fotos)");
        list.removeAllViews();
        List<Book> books = Book.all(this);
        if (books.isEmpty()) {
            TextView t = new TextView(this);
            t.setText("Noch kein Buch. Mit «Neues Buch» starten.");
            t.setTextColor(0xFF90A4AE);
            t.setPadding(0, Util.dp(this, 24), 0, 0);
            list.addView(t);
        }
        for (final Book b : books) list.addView(card(b));
    }

    View card(final Book b) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF1E1E1E); g.setCornerRadius(Util.dp(this, 14));
        c.setBackground(g);
        int p = Util.dp(this, 14);
        c.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = Util.lp(this, -1, -2, 0);
        lp.topMargin = Util.dp(this, 12);
        c.setLayoutParams(lp);
        TextView t = new TextView(this);
        t.setText(b.title + (b.author.length() > 0 ? "\n" + b.author : ""));
        t.setTextColor(Color.WHITE); t.setTextSize(18);
        c.addView(t);
        int zips = b.zips().size();
        TextView st = new TextView(this);
        st.setText(b.pages.size() + " Fotos (" + b.pageCount() + " Seiten) · Cover " + (b.cover.length() > 0 ? "ja" : "fehlt")
            + " · " + Util.mb(b.bytes()) + (zips > 0 ? " · " + zips + " Zip-Teil" + (zips == 1 ? "" : "e") : ""));
        st.setTextColor(0xFFB0BEC5);
        c.addView(st);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        c.addView(row);
        Button scan = Util.button(this, "Scannen", 0xFF1565C0);
        row.addView(scan, new LinearLayout.LayoutParams(0, -2, 1));
        scan.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { scan(b); } });
        Button fin = Util.button(this, "Fertig / Zip", 0xFF6A1B9A);
        row.addView(fin, new LinearLayout.LayoutParams(0, -2, 1));
        fin.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            if (b.pages.isEmpty()) { Toast.makeText(MainActivity.this, "Noch keine Seiten", Toast.LENGTH_SHORT).show(); return; }
            Flow.export(MainActivity.this, b, new Runnable() { public void run() { refresh(); Flow.send(MainActivity.this, b, true); } });
        } });
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        c.addView(row2);
        if (zips > 0) {
            Button send = Util.button(this, "An Claude senden", 0xFFD84315);
            row2.addView(send, new LinearLayout.LayoutParams(0, -2, 1));
            send.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { Flow.send(MainActivity.this, b, true); } });
        }
        Button more = Util.button(this, "Mehr …", 0xFF455A64);
        row2.addView(more, new LinearLayout.LayoutParams(0, -2, 1));
        more.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { more(b); } });
        return c;
    }

    void more(final Book b) {
        final String[] items = {"Buchdaten bearbeiten", "Teilen-Menü (andere App)", "Fotos löschen (EPUB ist gut)", "Ganzes Buch löschen"};
        new AlertDialog.Builder(this).setTitle(b.title).setItems(items, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) {
                if (w == 0) BookDialog.show(MainActivity.this, b, false, new Runnable() { public void run() { refresh(); } });
                else if (w == 1) Flow.send(MainActivity.this, b, false);
                else if (w == 2) confirm("Alle Seitenfotos von «" + b.title + "» löschen? Die Zip-Dateien bleiben. Nur tun, wenn das EPUB geprüft ist.", new Runnable() { public void run() {
                    for (Book.Page pg : b.pages) new java.io.File(b.dir, pg.file).delete();
                    b.pages.clear(); b.save(); refresh();
                } });
                else confirm("«" + b.title + "» mit allen Fotos und Zip-Dateien endgültig löschen?", new Runnable() { public void run() {
                    Util.deleteTree(b.dir); refresh();
                } });
            }
        }).show();
    }

    void confirm(String msg, final Runnable yes) {
        new AlertDialog.Builder(this).setMessage(msg).setNegativeButton("Abbrechen", null)
            .setPositiveButton("Löschen", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) { yes.run(); }
            }).show();
    }
}
