package ch.homebrew.eolas;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.*;
import android.text.InputType;
import android.widget.EditText;
import android.widget.Toast;
import java.io.*;
import java.net.*;
import java.util.List;
import org.json.JSONObject;

/** Sends the zip parts of a book to the Eolas receiver on the PC (tools/eolas-receiver.py) over Wi-Fi. */
class PcLink {
    static final int TCP_PORT = 47124, UDP_PORT = 47123;

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("pc", Context.MODE_PRIVATE); }

    interface Done { void ok(String pcPath); }

    /** Entry point: find the PC, ask for the pairing code if needed, upload, then report the folder on the PC. */
    static void send(final Activity a, final Book b, final Done done) {
        if (b.zips().isEmpty()) { Toast.makeText(a, R.string.press_finish_first, Toast.LENGTH_LONG).show(); return; }
        // The receiver is started by hand on the PC and closes itself after each book.
        new AlertDialog.Builder(a).setTitle(R.string.pc_start_title).setMessage(R.string.pc_start_msg)
            .setPositiveButton(R.string.pc_start_go, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) { upload(a, b, done); }
            })
            .setNegativeButton(R.string.cancel, null).show();
    }

    static void upload(final Activity a, final Book b, final Done done) {
        final List<File> zips = b.zips();
        if (zips.isEmpty()) { Toast.makeText(a, R.string.press_finish_first, Toast.LENGTH_LONG).show(); return; }
        final ProgressDialog pd = new ProgressDialog(a);
        pd.setTitle(a.getString(R.string.pc_sending));
        pd.setMessage(a.getString(R.string.pc_searching));
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setCancelable(false);
        pd.show();
        new Thread(new Runnable() { public void run() {
            String host = null, err = null, path = null;
            boolean needCode = false;
            try {
                host = findHost(a);
                if (host == null) err = a.getString(R.string.pc_not_found);
                else {
                    int st = ping(host, code(a));
                    if (st == 401) needCode = true;
                    else if (st != 200) err = a.getString(R.string.pc_not_found);
                    else path = upload(a, b, host, zips, pd);
                }
            } catch (Exception e) { err = String.valueOf(e.getMessage()); }
            final String h = host, er = err, pa = path;
            final boolean nc = needCode;
            a.runOnUiThread(new Runnable() { public void run() {
                pd.dismiss();
                if (a.isFinishing()) return;
                if (nc) askCode(a, new Runnable() { public void run() { upload(a, b, done); } });
                else if (er != null) failed(a, b, er, done);
                else done.ok(pa);
            } });
        } }).start();
    }

    static String code(Context c) { return prefs(c).getString("code", ""); }

    static void failed(final Activity a, final Book b, String err, final Done done) {
        new AlertDialog.Builder(a).setTitle(R.string.pc_failed_title)
            .setMessage(a.getString(R.string.pc_failed_msg, err))
            .setPositiveButton(R.string.pc_retry, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) { upload(a, b, done); }
            })
            .setNeutralButton(R.string.pc_enter_ip, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) { askIp(a, new Runnable() { public void run() { upload(a, b, done); } }); }
            })
            .setNegativeButton(R.string.close_btn, null).show();
    }

    static void askCode(final Activity a, final Runnable then) {
        final EditText e = new EditText(a);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setHint("123456");
        new AlertDialog.Builder(a).setTitle(R.string.pc_code_title).setMessage(R.string.pc_code_msg).setView(e)
            .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) {
                    prefs(a).edit().putString("code", e.getText().toString().trim()).apply();
                    if (then != null) then.run();
                }
            }).setNegativeButton(R.string.close_btn, null).show();
    }

    static void askIp(final Activity a, final Runnable then) {
        final EditText e = new EditText(a);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        e.setHint("192.168.1.20");
        e.setText(prefs(a).getString("host", ""));
        new AlertDialog.Builder(a).setTitle(R.string.pc_ip_title).setMessage(R.string.pc_ip_msg).setView(e)
            .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) {
                    prefs(a).edit().putString("host", e.getText().toString().trim()).apply();
                    if (then != null) then.run();
                }
            }).setNegativeButton(R.string.close_btn, null).show();
    }

    /** Last known PC first, then a broadcast on the local network. */
    static String findHost(Context c) {
        String last = prefs(c).getString("host", "");
        if (last.length() > 0 && ping(last, code(c)) > 0) return last;
        String found = discover();
        if (found != null) prefs(c).edit().putString("host", found).apply();
        return found;
    }

    static String discover() {
        DatagramSocket s = null;
        try {
            s = new DatagramSocket();
            s.setBroadcast(true);
            s.setSoTimeout(1500);
            byte[] q = "EOLAS-DISCOVER".getBytes("US-ASCII");
            for (int round = 0; round < 3; round++) {
                s.send(new DatagramPacket(q, q.length, InetAddress.getByName("255.255.255.255"), UDP_PORT));
                byte[] buf = new byte[256];
                DatagramPacket r = new DatagramPacket(buf, buf.length);
                try {
                    s.receive(r);
                    String t = new String(r.getData(), 0, r.getLength(), "US-ASCII");
                    if (t.startsWith("EOLAS-HERE")) return r.getAddress().getHostAddress();
                } catch (SocketTimeoutException e) { }
            }
        } catch (Exception e) {
        } finally { if (s != null) s.close(); }
        return null;
    }

    /** HTTP status of /ping, or -1 if the PC is not reachable. */
    static int ping(String host, String code) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL("http://" + host + ":" + TCP_PORT + "/ping").openConnection();
            c.setConnectTimeout(2000); c.setReadTimeout(4000);
            c.setRequestProperty("X-Eolas-Code", code);
            int st = c.getResponseCode();
            c.disconnect();
            return st;
        } catch (Exception e) { return -1; }
    }

    static String q(String s) throws UnsupportedEncodingException { return URLEncoder.encode(s, "UTF-8"); }

    static String upload(final Activity a, Book b, String host, List<File> zips, final ProgressDialog pd) throws Exception {
        String book = Book.safe(b.title);
        long total = 0;
        for (File f : zips) total += f.length();
        final long tot = Math.max(1, total);
        long sent = 0;
        for (int k = 0; k < zips.size(); k++) {
            File f = zips.get(k);
            final String m = a.getString(R.string.pc_uploading, k + 1, zips.size());
            a.runOnUiThread(new Runnable() { public void run() { pd.setMessage(m); pd.setMax(1000); } });
            HttpURLConnection c = (HttpURLConnection) new URL("http://" + host + ":" + TCP_PORT + "/upload?book=" + q(book)
                + "&name=" + q(f.getName()) + "&first=" + (k == 0 ? "1" : "0")).openConnection();
            c.setRequestMethod("PUT");
            c.setDoOutput(true);
            c.setConnectTimeout(5000); c.setReadTimeout(60000);
            c.setFixedLengthStreamingMode(f.length());
            c.setRequestProperty("X-Eolas-Code", code(a));
            c.setRequestProperty("Content-Type", "application/zip");
            OutputStream out = c.getOutputStream();
            InputStream in = new FileInputStream(f);
            try {
                byte[] buf = new byte[1 << 16]; int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n); sent += n;
                    final int pr = (int) (sent * 1000 / tot);
                    a.runOnUiThread(new Runnable() { public void run() { pd.setProgress(pr); } });
                }
            } finally { in.close(); out.close(); }
            int st = c.getResponseCode();
            c.disconnect();
            if (st != 200) throw new IOException("HTTP " + st);
        }
        HttpURLConnection c = (HttpURLConnection) new URL("http://" + host + ":" + TCP_PORT + "/done?book=" + q(book)).openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setConnectTimeout(5000); c.setReadTimeout(20000);
        c.setRequestProperty("X-Eolas-Code", code(a));
        c.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
        byte[] body = Flow.prompt(a, b, zips.size()).getBytes("UTF-8");
        c.setFixedLengthStreamingMode(body.length);
        OutputStream out = c.getOutputStream();
        out.write(body); out.close();
        if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
        String resp = Updater.read(c.getInputStream());
        c.disconnect();
        return new JSONObject(resp).optString("path", book);
    }
}
