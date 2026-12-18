package ch.homebrew.eolas;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.*;
import android.net.Uri;
import android.widget.Toast;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.*;

/** Selbstaktualisierung über GitHub Releases (PurpleProgrammer/Eolas). */
class Updater {
    static final String API = "https://api.github.com/repos/PurpleProgrammer/Eolas/releases/latest";

    static int currentCode(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode; } catch (Exception e) { return 0; }
    }

    static String currentName(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
    }

    /** "v1.2.3" -> 10203 */
    static int codeOf(String tag) {
        String[] p = tag.replaceAll("[^0-9.]", "").split("\\.");
        int c = 0;
        for (int i = 0; i < 3; i++) c = c * 100 + (i < p.length && p[i].length() > 0 ? Integer.parseInt(p[i]) : 0);
        return c;
    }

    /** Fragt die neueste Version ab. silent = nur melden, wenn es eine neuere gibt. */
    static void check(final Activity a, final boolean silent) {
        new Thread(new Runnable() { public void run() {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(API).openConnection();
                c.setConnectTimeout(8000); c.setReadTimeout(10000);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setRequestProperty("User-Agent", "Eolas");
                if (c.getResponseCode() == 404) { msg(a, silent, a.getString(R.string.upd_none_yet)); return; }
                JSONObject j = new JSONObject(read(c.getInputStream()));
                final String tag = j.getString("tag_name");
                final String notes = j.optString("body", "");
                String url = null;
                JSONArray as = j.optJSONArray("assets");
                if (as != null) for (int i = 0; i < as.length(); i++) {
                    String n = as.getJSONObject(i).getString("name");
                    if (n.endsWith(".apk")) { url = as.getJSONObject(i).getString("browser_download_url"); break; }
                }
                if (url == null) { msg(a, silent, a.getString(R.string.upd_no_apk, tag)); return; }
                if (codeOf(tag) <= currentCode(a)) { msg(a, silent, a.getString(R.string.upd_current, currentName(a))); return; }
                final String apk = url;
                a.runOnUiThread(new Runnable() { public void run() { offer(a, tag, notes, apk); } });
            } catch (Exception e) {
                msg(a, silent, a.getString(R.string.upd_check_failed, String.valueOf(e.getMessage())));
            }
        } }).start();
    }

    static void msg(final Activity a, boolean silent, final String s) {
        if (silent) return;
        a.runOnUiThread(new Runnable() { public void run() { Toast.makeText(a, s, Toast.LENGTH_LONG).show(); } });
    }

    static String read(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[8192]; int n;
        while ((n = in.read(b)) > 0) o.write(b, 0, n);
        in.close();
        return o.toString("UTF-8");
    }

    static void offer(final Activity a, String tag, String notes, final String url) {
        new AlertDialog.Builder(a)
            .setTitle(a.getString(R.string.upd_title, tag))
            .setMessage(a.getString(R.string.upd_installed, currentName(a)) + (notes.length() > 0 ? "\n\n" + notes : ""))
            .setNegativeButton(R.string.later, null)
            .setPositiveButton(R.string.upd_now, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) { download(a, url); }
            }).show();
    }

    static void download(final Activity a, final String url) {
        final ProgressDialog pd = new ProgressDialog(a);
        pd.setTitle(a.getString(R.string.upd_downloading));
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setCancelable(false);
        pd.show();
        new Thread(new Runnable() { public void run() {
            String err = null;
            File dir = new File(a.getExternalFilesDir(null), "update");
            dir.mkdirs();
            final File apk = new File(dir, "eolas.apk");
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(10000); c.setReadTimeout(30000);
                c.setInstanceFollowRedirects(true);
                final int len = c.getContentLength();
                InputStream in = c.getInputStream();
                FileOutputStream o = new FileOutputStream(apk);
                try {
                    byte[] b = new byte[65536]; int n, done = 0;
                    while ((n = in.read(b)) > 0) {
                        o.write(b, 0, n); done += n;
                        final int dd = done;
                        a.runOnUiThread(new Runnable() { public void run() { pd.setMax(len > 0 ? len : 1); pd.setProgress(len > 0 ? dd : 0); } });
                    }
                } finally { o.close(); in.close(); }
                if (apk.length() < 100000) throw new IOException(a.getString(R.string.upd_too_small));
                FileInputStream f = new FileInputStream(apk);
                int b0 = f.read(), b1 = f.read(); f.close();
                if (b0 != 'P' || b1 != 'K') throw new IOException(a.getString(R.string.upd_bad_apk));
            } catch (Exception e) { err = e.getMessage(); }
            final String er = err;
            a.runOnUiThread(new Runnable() { public void run() {
                pd.dismiss();
                if (er != null) Toast.makeText(a, a.getString(R.string.upd_dl_failed, er), Toast.LENGTH_LONG).show();
                else install(a, apk);
            } });
        } }).start();
    }

    static File pending;

    /** Nach der Rückkehr aus den Einstellungen die bereits geladene APK installieren. */
    static void resumePending(Activity a) {
        if (pending != null && pending.exists() && canInstall(a)) {
            File f = pending; pending = null;
            install(a, f);
        }
    }

    static boolean canInstall(Activity a) {
        try {
            return (Boolean) a.getPackageManager().getClass().getMethod("canRequestPackageInstalls").invoke(a.getPackageManager());
        } catch (Exception e) { return true; }
    }

    static void install(Activity a, File apk) {
        if (!canInstall(a)) {
            pending = apk;
            Toast.makeText(a, R.string.upd_allow, Toast.LENGTH_LONG).show();
            Intent s = new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES", Uri.parse("package:" + a.getPackageName()));
            a.startActivity(s);
            return;
        }
        Toast.makeText(a, R.string.upd_starting, Toast.LENGTH_SHORT).show();
        // PackageInstaller session instead of ACTION_VIEW: the system reports back to MainActivity (onNewIntent),
        // which then shows the confirmation. ACTION_VIEW sometimes did nothing on the first try.
        try {
            android.content.pm.PackageInstaller pi = a.getPackageManager().getPackageInstaller();
            android.content.pm.PackageInstaller.SessionParams sp = new android.content.pm.PackageInstaller.SessionParams(
                android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            sp.setAppPackageName(a.getPackageName());
            int id = pi.createSession(sp);
            android.content.pm.PackageInstaller.Session s = pi.openSession(id);
            try {
                OutputStream out = s.openWrite("eolas.apk", 0, apk.length());
                InputStream in = new FileInputStream(apk);
                try {
                    byte[] b = new byte[65536]; int n;
                    while ((n = in.read(b)) > 0) out.write(b, 0, n);
                    s.fsync(out);
                } finally { in.close(); out.close(); }
                Intent cb = new Intent(a, MainActivity.class).setAction(ACTION_STATUS)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                int fl = android.app.PendingIntent.FLAG_UPDATE_CURRENT | 0x02000000; // FLAG_MUTABLE: the system adds the status extras
                s.commit(android.app.PendingIntent.getActivity(a, id, cb, fl).getIntentSender());
            } finally { s.close(); }
        } catch (Exception e) {
            Toast.makeText(a, a.getString(R.string.upd_dl_failed, String.valueOf(e.getMessage())), Toast.LENGTH_LONG).show();
        }
    }

    static final String ACTION_STATUS = "ch.homebrew.eolas.INSTALL_STATUS";

    /** Called by MainActivity with the installer's status intent. */
    static void onStatus(Activity a, Intent i) {
        if (i == null || !ACTION_STATUS.equals(i.getAction())) return;
        int st = i.getIntExtra(android.content.pm.PackageInstaller.EXTRA_STATUS, -999);
        if (st == android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = (Intent) i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { a.startActivity(confirm); } catch (Exception e) { }
            }
        } else if (st != android.content.pm.PackageInstaller.STATUS_SUCCESS
                && st != android.content.pm.PackageInstaller.STATUS_FAILURE_ABORTED) {
            String m = i.getStringExtra(android.content.pm.PackageInstaller.EXTRA_STATUS_MESSAGE);
            Toast.makeText(a, a.getString(R.string.upd_install_failed, String.valueOf(m)), Toast.LENGTH_LONG).show();
        }
        a.setIntent(new Intent(a, MainActivity.class));
    }

    /** Beim Start: höchstens alle 12 Stunden still nachsehen; heruntergeladene APK nach erfolgreichem Update löschen. */
    static void autoCheck(Activity a) {
        SharedPreferences p = a.getSharedPreferences("update", Context.MODE_PRIVATE);
        File f = new File(a.getExternalFilesDir(null), "update/eolas.apk");
        if (f.exists() && pending == null) {      // nur löschen, wenn sie nicht mehr neuer ist als die installierte Version
            try {
                android.content.pm.PackageInfo pi = a.getPackageManager().getPackageArchiveInfo(f.getPath(), 0);
                if (pi == null || pi.versionCode <= currentCode(a)) f.delete();
            } catch (Exception e) { f.delete(); }
        }
        long now = System.currentTimeMillis();
        if (now - p.getLong("last", 0) < 12L * 3600 * 1000) return;
        p.edit().putLong("last", now).apply();
        check(a, true);
    }
}
