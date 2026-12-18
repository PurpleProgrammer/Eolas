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
        h.setText(R.string.app_name);
        h.setTextSize(28);
        h.setTextColor(Color.WHITE);
        root.addView(h);
        TextView ver = new TextView(this);
        ver.setText(getString(R.string.version_line, Updater.currentName(this)));
        ver.setTextColor(0xFF64B5F6);
        ver.setPadding(0, Util.dp(this, 2), 0, Util.dp(this, 2));
        ver.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            Toast.makeText(MainActivity.this, R.string.checking_update, Toast.LENGTH_SHORT).show();
            Updater.check(MainActivity.this, false);
        } });
        root.addView(ver);
        storage = new TextView(this);
        storage.setTextColor(0xFFB0BEC5);
        storage.setPadding(0, Util.dp(this, 4), 0, Util.dp(this, 12));
        root.addView(storage);
        Button nb = Util.button(this, getString(R.string.new_book_btn), 0xFF2E7D32);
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
            TextView t = new TextView(this);
            t.setText(R.string.no_books);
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
        st.setText(getString(R.string.card_status, b.pages.size(), b.pageCount(),
            getString(b.cover.length() > 0 ? R.string.yes_word : R.string.missing_word), Util.mb(b.bytes()),
            zips > 0 ? getString(R.string.zip_parts, zips) : ""));
        st.setTextColor(0xFFB0BEC5);
        c.addView(st);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        c.addView(row);
        Button scan = Util.button(this, getString(R.string.btn_scan), 0xFF1565C0);
        row.addView(scan, new LinearLayout.LayoutParams(0, -2, 1));
        scan.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { scan(b); } });
        Button fin = Util.button(this, getString(R.string.btn_finish_zip), 0xFF6A1B9A);
        row.addView(fin, new LinearLayout.LayoutParams(0, -2, 1));
        fin.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            if (b.pages.isEmpty()) { Toast.makeText(MainActivity.this, R.string.no_pages_yet, Toast.LENGTH_SHORT).show(); return; }
            Flow.export(MainActivity.this, b, new Runnable() { public void run() { refresh(); Flow.send(MainActivity.this, b, true); } });
        } });
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        c.addView(row2);
        if (zips > 0) {
            Button send = Util.button(this, getString(R.string.btn_send), 0xFFD84315);
            row2.addView(send, new LinearLayout.LayoutParams(0, -2, 1));
            send.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { Flow.send(MainActivity.this, b, true); } });
        }
        Button more = Util.button(this, getString(R.string.btn_more), 0xFF455A64);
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
                else PcLink.askIp(MainActivity.this, new Runnable() { public void run() { PcLink.askCode(MainActivity.this, null); } });
            }
        }).show();
    }

    void confirm(String msg, final Runnable yes) {
        new AlertDialog.Builder(this).setMessage(msg).setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) { yes.run(); }
            }).show();
    }
}
