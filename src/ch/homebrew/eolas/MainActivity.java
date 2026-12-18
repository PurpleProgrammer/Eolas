package ch.homebrew.eolas;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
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
        Design.apply(this);
        super.onCreate(s);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Design.c("background"));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        // 12 dp Rand + 4 dp Fokus-Abstand der Buttons ergibt eine gemeinsame 16-dp-Kante.
        int p = Util.dp(this, 12), e = Util.dp(this, 4);
        root.setPadding(p, Util.dp(this, 24), p, Util.dp(this, 24));
        sv.addView(root);
        // Kopf: Marken-Icon der Familie + Wortmarke, rechts das Zahnrad für die App-Einstellungen.
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(e, 0, 0, 0);
        ImageView logo = new ImageView(this);
        logo.setImageResource(Design.brandIcon());
        head.addView(logo, new LinearLayout.LayoutParams(Util.dp(this, 40), Util.dp(this, 40)));
        TextView h = Design.text(this, getString(R.string.app_name), "text", 26);
        h.setTypeface(Design.heading());
        h.setPadding(Util.dp(this, 12), 0, 0, 0);
        head.addView(h, new LinearLayout.LayoutParams(0, -2, 1));
        ImageButton gear = new ImageButton(this);
        Design.styleIcon(gear);
        gear.setImageDrawable(new Design.Gear(this));
        gear.setContentDescription(getString(R.string.settings_title));
        gear.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { settings(); } });
        head.addView(gear, new LinearLayout.LayoutParams(Util.dp(this, 48), Util.dp(this, 48)));
        root.addView(head);
        storage = Design.text(this, "", "textMuted", 12);
        storage.setPadding(e, Util.dp(this, 12), e, Util.dp(this, 12));
        root.addView(storage);
        Button nb = Util.button(this, getString(R.string.new_book_btn), Design.Kind.PRIMARY);
        root.addView(nb, Util.lp(this, -1, -2, 0));
        nb.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            final Book b = Book.create(MainActivity.this, getString(R.string.default_title));
            BookDialog.show(MainActivity.this, b, true, new Runnable() { public void run() { scan(b); } });
        } });
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);
        setContentView(sv);
        Updater.onStatus(this, getIntent());
    }

    protected void onResume() { super.onResume(); refresh(); Updater.resumePending(this); }

    protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); Updater.onStatus(this, i); }

    protected void onStart() { super.onStart(); Updater.autoCheck(this); }

    void scan(Book b) {
        Intent i = new Intent(this, ScanActivity.class);
        i.putExtra("book", b.dir.getName());
        startActivity(i);
    }

    void refresh() {
        StatFs fs = new StatFs(getExternalFilesDir(null).getPath());
        long free = fs.getAvailableBytes();
        storage.setText(getString(R.string.storage_line, Util.mb(free), (int) (free / (5L * 1024 * 1024))));
        list.removeAllViews();
        List<Book> books = Book.all(this);
        if (books.isEmpty()) {
            TextView t = Design.text(this, getString(R.string.no_books), "textMuted", 14);
            t.setPadding(Util.dp(this, 4), Util.dp(this, 24), Util.dp(this, 4), 0);
            list.addView(t);
        }
        for (final Book b : books) list.addView(card(b));
    }

    View card(final Book b) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(Design.card(this));
        // Buttons tragen 4 dp Fokus-Abstand: Karte 12 dp + Text 4 dp = gleiche Kante wie die Buttons.
        int p = Util.dp(this, 12);
        c.setPadding(p, Util.dp(this, 14), p, p);
        LinearLayout.LayoutParams lp = Util.lp(this, -1, -2, 0);
        lp.setMargins(Util.dp(this, 4), Util.dp(this, 12), Util.dp(this, 4), 0);
        c.setLayoutParams(lp);
        TextView t = Design.text(this, b.title, "text", 17);
        t.setTypeface(Design.heading());
        t.setPadding(Util.dp(this, 4), 0, Util.dp(this, 4), 0);
        c.addView(t);
        if (b.author.length() > 0) {
            TextView au = Design.text(this, b.author, "textSecondary", 14);
            au.setPadding(Util.dp(this, 4), Util.dp(this, 2), Util.dp(this, 4), 0);
            c.addView(au);
        }
        int zips = b.zips().size();
        TextView st = new TextView(this);
        st.setText(getString(R.string.card_status, b.pages.size(), b.pageCount(),
            getString(b.cover.length() > 0 ? R.string.yes_word : R.string.missing_word), Util.mb(b.bytes()),
            zips > 0 ? getString(R.string.zip_parts, zips) : ""));
        st.setTextColor(Design.c("textMuted"));
        st.setTextSize(12);
        st.setPadding(Util.dp(this, 4), Util.dp(this, 6), Util.dp(this, 4), Util.dp(this, 8));
        c.addView(st);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        c.addView(row);
        Button scan = Util.button(this, getString(R.string.btn_scan), Design.Kind.SECONDARY);
        row.addView(scan, new LinearLayout.LayoutParams(0, -2, 1));
        scan.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { scan(b); } });
        Button fin = Util.button(this, getString(R.string.btn_finish_zip), Design.Kind.SECONDARY);
        row.addView(fin, new LinearLayout.LayoutParams(0, -2, 1));
        fin.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            if (b.pages.isEmpty()) { Toast.makeText(MainActivity.this, R.string.no_pages_yet, Toast.LENGTH_SHORT).show(); return; }
            Flow.export(MainActivity.this, b, new Runnable() { public void run() { refresh(); Flow.send(MainActivity.this, b, true); } });
        } });
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        c.addView(row2);
        if (zips > 0) {
            Button send = Util.button(this, getString(R.string.btn_send), Design.Kind.PRIMARY);
            row2.addView(send, new LinearLayout.LayoutParams(0, -2, 1));
            send.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { Flow.send(MainActivity.this, b, true); } });
        }
        Button more = Util.button(this, getString(R.string.btn_more), Design.Kind.SECONDARY);
        row2.addView(more, new LinearLayout.LayoutParams(0, -2, 1));
        more.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { more(b); } });
        return c;
    }

    void more(final Book b) {
        final String[] items = getResources().getStringArray(R.array.more_items);
        new AlertDialog.Builder(this).setTitle(b.title).setItems(items, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) {
                if (w == 0) BookDialog.show(MainActivity.this, b, false, new Runnable() { public void run() { refresh(); } });
                else if (w == 1) Flow.send(MainActivity.this, b, false);
                else if (w == 2) confirm(getString(R.string.confirm_delete_photos, b.title), new Runnable() { public void run() {
                    for (Book.Page pg : b.pages) new java.io.File(b.dir, pg.file).delete();
                    b.pages.clear(); b.save(); refresh();
                } });
                else if (w == 3) confirm(getString(R.string.confirm_delete_book, b.title), new Runnable() { public void run() {
                    Util.deleteTree(b.dir); refresh();
                } });
            }
        }).show();
    }

    /** App-Einstellungen (Zahnrad): Design, PC-Verbindung, Update. Gelten für die ganze App, nicht für ein Buch. */
    void settings() {
        String ch = Design.choice(this);
        String[] labels = getResources().getStringArray(R.array.design_items);
        String cur = labels[0];
        for (int i = 0; i < Design.CHOICES.length; i++) if (Design.CHOICES[i].equals(ch)) cur = labels[i];
        String[] items = {
            getString(R.string.settings_design, cur),
            getString(R.string.settings_pc),
            getString(R.string.settings_voice),
            getString(R.string.settings_update, Updater.currentName(this))};
        new AlertDialog.Builder(this).setTitle(R.string.settings_title).setItems(items, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) {
                if (w == 0) Design.chooser(MainActivity.this);
                else if (w == 1) PcLink.askIp(MainActivity.this, new Runnable() { public void run() { PcLink.askCode(MainActivity.this, null); } });
                else if (w == 2) new AlertDialog.Builder(MainActivity.this).setTitle(R.string.settings_voice)
                    .setMessage(R.string.voice_guide).setPositiveButton(R.string.close_btn, null).show();
                else {
                    Toast.makeText(MainActivity.this, R.string.checking_update, Toast.LENGTH_SHORT).show();
                    Updater.check(MainActivity.this, false);
                }
            }
        }).setNegativeButton(R.string.close_btn, null).show();
    }

    void confirm(String msg, final Runnable yes) {
        new AlertDialog.Builder(this).setMessage(msg).setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) { yes.run(); }
            }).show();
    }
}
