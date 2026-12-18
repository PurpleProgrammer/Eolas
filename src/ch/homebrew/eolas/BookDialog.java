package ch.homebrew.eolas;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.text.InputType;
import android.widget.*;
import java.io.File;

/** Dialog für Titel, Autor, Sprache, ISBN (mit Online-Suche). */
class BookDialog {
    static EditText field(Activity a, LinearLayout box, String label, String value) {
        TextView t = Design.text(a, label, "textSecondary", 12);
        t.setPadding(0, Util.dp(a, 12), 0, 0);
        box.addView(t);
        EditText e = new EditText(a);
        e.setText(value);
        e.setSingleLine(true);
        box.addView(e);
        return e;
    }

    static void show(final Activity a, final Book b, final boolean isNew, final Runnable done) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Util.dp(a, 20);
        box.setPadding(p, p / 2, p, 0);
        final EditText title = field(a, box, a.getString(R.string.lbl_title), b.title);
        final EditText author = field(a, box, a.getString(R.string.lbl_author), b.author);
        final EditText lang = field(a, box, a.getString(R.string.lbl_lang), b.language);
        final EditText isbn = field(a, box, a.getString(R.string.lbl_isbn), b.isbn);
        isbn.setInputType(InputType.TYPE_CLASS_NUMBER);
        Button search = Util.button(a, a.getString(R.string.btn_isbn_lookup), Design.Kind.SECONDARY);
        box.addView(search, Util.lp(a, -1, -2, 4));
        search.setOnClickListener(new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                final String n = isbn.getText().toString().trim();
                if (n.length() < 10) { Toast.makeText(a, R.string.enter_isbn, Toast.LENGTH_SHORT).show(); return; }
                Toast.makeText(a, R.string.searching, Toast.LENGTH_SHORT).show();
                new Thread(new Runnable() { public void run() {
                    final Isbn.Meta m = Isbn.lookup(n);
                    a.runOnUiThread(new Runnable() { public void run() {
                        if (m.title.length() == 0) { Toast.makeText(a, R.string.nothing_found, Toast.LENGTH_LONG).show(); return; }
                        title.setText(m.title); author.setText(m.author);
                        if (m.language.length() > 0) lang.setText(m.language);
                        b.coverUrl = m.coverUrl;
                    } });
                } }).start();
            }
        });
        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        new AlertDialog.Builder(a)
            .setTitle(isNew ? R.string.dlg_new_book : R.string.dlg_book_data)
            .setView(sv)
            .setNegativeButton(R.string.cancel, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) { if (isNew) Util.deleteTree(b.dir); }
            })
            .setOnCancelListener(new DialogInterface.OnCancelListener() {
                public void onCancel(DialogInterface d) { if (isNew) Util.deleteTree(b.dir); }
            })
            .setPositiveButton(isNew ? R.string.next : R.string.save, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) {
                    b.title = title.getText().toString().trim();
                    if (b.title.length() == 0) b.title = a.getString(R.string.untitled);
                    b.author = author.getText().toString().trim();
                    b.language = lang.getText().toString().trim().length() > 0 ? lang.getText().toString().trim() : "eng";
                    b.isbn = isbn.getText().toString().trim();
                    b.save();
                    if (b.coverUrl.length() > 0 && b.cover.length() == 0) {
                        final Book bb = b;
                        new Thread(new Runnable() { public void run() {
                            if (Isbn.downloadCover(bb.coverUrl, new File(bb.dir, "cover_online.jpg"))) {
                                bb.cover = "cover_online.jpg"; bb.save();
                            }
                        } }).start();
                    }
                    if (done != null) done.run();
                }
            }).show();
    }
}
