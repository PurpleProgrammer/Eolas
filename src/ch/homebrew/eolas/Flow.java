package ch.homebrew.eolas;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.database.Cursor;
import android.os.Build;
import android.content.*;
import android.net.Uri;
import android.widget.Toast;
import java.io.*;
import java.util.*;

/** Export und Senden an Claude. */
class Flow {
    static final String CLAUDE_PKG = "com.anthropic.claude";

    static void export(final Activity a, final Book b, final Runnable after) {
        final ProgressDialog pd = new ProgressDialog(a);
        pd.setTitle(a.getString(R.string.packing_title));
        Exporter.zipNameFmt = a.getString(R.string.zip_name);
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
                if (er != null) Toast.makeText(a, a.getString(R.string.pack_error, er), Toast.LENGTH_LONG).show();
                else if (after != null) after.run();
            } });
        } }).start();
    }

    static String prompt(Context c, Book b, int parts) {
        String by = b.author.length() > 0 ? c.getString(R.string.by_author, b.author) : "";
        return c.getString(R.string.prompt, b.title, by, b.pages.size(), b.pageCount(), parts);
    }

    static final String DL_DIR = "Download/Eolas/";

    /** Copies the zip parts to Downloads/Eolas, copies the request text and explains how to attach them in the project. */
    static void send(Activity a, Book b, boolean directToClaude) { send(a, b, directToClaude, null); }

    /** after runs once the user is done (dialog closed or share menu opened). */
    static void send(final Activity a, final Book b, boolean directToClaude, final Runnable after) {
        final List<File> zips = b.zips();
        if (zips.isEmpty()) { Toast.makeText(a, R.string.press_finish_first, Toast.LENGTH_LONG).show(); return; }
        if (!directToClaude || Build.VERSION.SDK_INT < 29) { share(a, b, directToClaude); if (after != null) after.run(); return; }
        copyPrompt(a, b, zips.size());
        final ProgressDialog pd = ProgressDialog.show(a, null, a.getString(R.string.saving_downloads), true, false);
        new Thread(new Runnable() { public void run() {
            String err = null;
            final StringBuilder names = new StringBuilder();
            try {
                for (File f : zips) { saveToDownloads(a, f); names.append("\n• ").append(f.getName()); }
            } catch (Exception e) { err = e.toString(); }
            final String er = err;
            a.runOnUiThread(new Runnable() { public void run() {
                pd.dismiss();
                if (a.isFinishing()) return;
                if (er != null) {
                    Toast.makeText(a, a.getString(R.string.save_downloads_failed, er), Toast.LENGTH_LONG).show();
                    share(a, b, true);
                    if (after != null) after.run();
                    return;
                }
                new AlertDialog.Builder(a).setTitle(R.string.saved_title)
                    .setMessage(a.getString(R.string.saved_msg, zips.size(), names.toString()))
                    .setPositiveButton(R.string.open_claude, new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int w) { openClaude(a); }
                    })
                    .setNeutralButton(R.string.share_directly, new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int w) { share(a, b, true); }
                    })
                    .setNegativeButton(R.string.close_btn, null)
                    .setOnDismissListener(new DialogInterface.OnDismissListener() {
                        public void onDismiss(DialogInterface d) { if (after != null) after.run(); }
                    }).show();
            } });
        } }).start();
    }

    static void copyPrompt(Context a, Book b, int parts) {
        try {
            ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText(a.getString(R.string.clip_label), prompt(a, b, parts)));
        } catch (Exception e) { }
    }

    static void openClaude(Activity a) {
        // getLaunchIntentForPackage() returns null on Android 11+ (package visibility); startActivity() is not filtered.
        Intent l = new Intent(Intent.ACTION_MAIN);
        l.addCategory(Intent.CATEGORY_LAUNCHER);
        l.setPackage(CLAUDE_PKG);
        l.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try { a.startActivity(l); }
        catch (Exception e) {
            Intent l2 = a.getPackageManager().getLaunchIntentForPackage(CLAUDE_PKG);   // visible through <queries>
            try { a.startActivity(l2); }
            catch (Exception e2) { Toast.makeText(a, R.string.claude_not_installed, Toast.LENGTH_LONG).show(); return; }
        }
        Toast.makeText(a, R.string.attach_hint, Toast.LENGTH_LONG).show();
    }

    /** Writes a file to the public Downloads/Eolas folder via MediaStore (Android 10+), replacing an older copy of ours. */
    static void saveToDownloads(Context c, File f) throws IOException {
        ContentResolver cr = c.getContentResolver();
        Uri col = Uri.parse("content://media/external/downloads");
        try {
            Cursor q = cr.query(col, new String[] { "_id" }, "relative_path=? AND _display_name=?",
                new String[] { DL_DIR, f.getName() }, null);
            if (q != null) {
                while (q.moveToNext()) {
                    try { cr.delete(ContentUris.withAppendedId(col, q.getLong(0)), null, null); } catch (Exception e) { }
                }
                q.close();
            }
        } catch (Exception e) { }
        ContentValues v = new ContentValues();
        v.put("_display_name", f.getName());
        v.put("mime_type", "application/zip");
        v.put("relative_path", DL_DIR);
        v.put("is_pending", 1);
        Uri u = cr.insert(col, v);
        if (u == null) throw new IOException("MediaStore insert failed");
        try {
            OutputStream out = cr.openOutputStream(u);
            InputStream in = new FileInputStream(f);
            try {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            } finally { in.close(); out.close(); }
            ContentValues done = new ContentValues();
            done.put("is_pending", 0);
            cr.update(u, done, null, null);
        } catch (IOException e) {
            try { cr.delete(u, null, null); } catch (Exception x) { }
            throw e;
        }
    }

    /** Share sheet, or straight to the Claude app. */
    static final int MAX_FILES = 20;   // Claude accepts at most 20 files per message

    static void share(final Activity a, final Book b, final boolean directToClaude) {
        final List<File> zips = b.zips();
        if (zips.size() <= MAX_FILES) { share(a, b, directToClaude, zips, zips.size()); return; }
        int n = (zips.size() + MAX_FILES - 1) / MAX_FILES;
        String[] items = new String[n];
        for (int k = 0; k < n; k++)
            items[k] = a.getString(R.string.batch_item, k * MAX_FILES + 1, Math.min(zips.size(), (k + 1) * MAX_FILES), zips.size());
        new AlertDialog.Builder(a).setTitle(R.string.batch_title).setItems(items, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int k) {
                share(a, b, directToClaude, zips.subList(k * MAX_FILES, Math.min(zips.size(), (k + 1) * MAX_FILES)), zips.size());
            }
        }).show();
    }

    static void share(Activity a, Book b, boolean directToClaude, List<File> zips, int allParts) {
        String text = prompt(a, b, allParts);
        copyPrompt(a, b, allParts);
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
                Toast.makeText(a, R.string.prompt_copied, Toast.LENGTH_LONG).show();
                return;
            } catch (ActivityNotFoundException e) {
                Toast.makeText(a, R.string.claude_unreachable, Toast.LENGTH_LONG).show();
            }
        }
        a.startActivity(Intent.createChooser(i, a.getString(R.string.share_chooser)));
    }
}
