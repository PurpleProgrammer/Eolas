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

    static void export(final Activity a, final Book b, final Runnable after) { export(a, b, false, after); }

    static void export(final Activity a, final Book b, final boolean small, final Runnable after) {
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
                }, small);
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

    /** Sends the zip parts to the PC; afterwards only the short request text goes to Claude. */
    static void send(Activity a, Book b, boolean directToClaude) { send(a, b, directToClaude, null); }

    /** after runs once the user is done (dialog closed or share menu opened). */
    static void send(final Activity a, final Book b, boolean directToClaude, final Runnable after) {
        if (b.zips().isEmpty()) { Toast.makeText(a, R.string.press_finish_first, Toast.LENGTH_LONG).show(); return; }
        if (!directToClaude) {
            // Upload to Claude: needs the shrunken parts below 30 MB
            if (Exporter.isSmall(b)) { share(a, b, false); if (after != null) after.run(); }
            else export(a, b, true, new Runnable() { public void run() { share(a, b, false); if (after != null) after.run(); } });
            return;
        }
        if (Exporter.isSmall(b)) {   // to the PC: repack with the original photos first
            export(a, b, false, new Runnable() { public void run() { send(a, b, true, after); } });
            return;
        }
        PcLink.send(a, b, new PcLink.Done() { public void ok(String path) {
            final String text = a.getString(R.string.pc_prompt, path, b.title,
                b.author.length() > 0 ? a.getString(R.string.by_author, b.author) : "", b.pages.size(), b.pageCount(), b.zips().size());
            try {
                ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText(a.getString(R.string.clip_label), text));
            } catch (Exception e) { }
            AlertDialog dlg = new AlertDialog.Builder(a).setTitle(R.string.pc_sent_title)
                .setMessage(a.getString(R.string.pc_sent_msg, path))
                .setPositiveButton(R.string.pc_send_request, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        Intent i = new Intent(Intent.ACTION_SEND);
                        i.setType("text/plain");
                        i.putExtra(Intent.EXTRA_TEXT, text);
                        a.startActivity(Intent.createChooser(i, a.getString(R.string.share_chooser)));
                    }
                })
                .setNegativeButton(R.string.close_btn, null).create();
            dlg.setOnDismissListener(new DialogInterface.OnDismissListener() {
                public void onDismiss(DialogInterface d) { if (after != null) after.run(); }
            });
            dlg.show();
        } });
    }

    static void copyPrompt(Context a, Book b, int parts) {
        try {
            ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText(a.getString(R.string.clip_label), prompt(a, b, parts)));
        } catch (Exception e) { }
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
