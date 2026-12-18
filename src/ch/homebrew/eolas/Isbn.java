package ch.homebrew.eolas;

import android.graphics.Bitmap;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;
import org.json.*;

/** ISBN-Barcode lesen (ZXing) und Buchdaten bei Open Library / Google Books abfragen. */
class Isbn {
    static class Meta { String title = "", author = "", language = "", coverUrl = ""; }

    private static final MultiFormatReader READER = new MultiFormatReader();
    static {
        Map<DecodeHintType, Object> h = new EnumMap<DecodeHintType, Object>(DecodeHintType.class);
        h.put(DecodeHintType.POSSIBLE_FORMATS, Arrays.asList(BarcodeFormat.EAN_13));
        h.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        READER.setHints(h);
    }

    /** Liefert die 13-stellige ISBN oder null. */
    static synchronized String decode(Bitmap b) {
        try {
            int w = b.getWidth(), h = b.getHeight();
            int[] px = new int[w * h];
            b.getPixels(px, 0, w, 0, 0, w, h);
            Result r = READER.decodeWithState(new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(w, h, px))));
            String t = r.getText();
            if (t != null && t.length() == 13 && (t.startsWith("978") || t.startsWith("979"))) return t;
        } catch (Exception e) { /* nichts gefunden */ }
        finally { READER.reset(); }
        return null;
    }

    static String get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000); c.setReadTimeout(10000);
        c.setRequestProperty("User-Agent", "Eolas");
        try {
            InputStream in = c.getInputStream();
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            return o.toString("UTF-8");
        } finally { c.disconnect(); }
    }

    static String lang3(String l) {
        if (l == null) return "";
        l = l.toLowerCase(Locale.US);
        if (l.length() == 3) return l;
        String[][] m = {{"en", "eng"}, {"de", "deu"}, {"fr", "fra"}, {"it", "ita"}, {"es", "spa"}, {"nl", "nld"}, {"pt", "por"}};
        for (String[] p : m) if (p[0].equals(l)) return p[1];
        return "";
    }

    static Meta lookup(String isbn) {
        Meta m = new Meta();
        try {
            JSONObject j = new JSONObject(get("https://openlibrary.org/api/books?bibkeys=ISBN:" + isbn + "&format=json&jscmd=details"));
            JSONObject e = j.optJSONObject("ISBN:" + isbn);
            if (e != null) {
                JSONObject d = e.optJSONObject("details");
                if (d != null) {
                    m.title = d.optString("title");
                    String sub = d.optString("subtitle");
                    if (sub.length() > 0 && m.title.length() > 0) m.title += ": " + sub;
                    JSONArray au = d.optJSONArray("authors");
                    if (au != null && au.length() > 0) {
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < au.length(); i++) {
                            if (i > 0) sb.append(" & ");
                            sb.append(au.getJSONObject(i).optString("name"));
                        }
                        m.author = sb.toString();
                    }
                    JSONArray lg = d.optJSONArray("languages");
                    if (lg != null && lg.length() > 0) {
                        String k = lg.getJSONObject(0).optString("key");
                        m.language = k.substring(k.lastIndexOf('/') + 1);
                    }
                }
                m.coverUrl = "https://covers.openlibrary.org/b/isbn/" + isbn + "-L.jpg?default=false";
            }
        } catch (Exception e) { /* weiter mit Google Books */ }
        if (m.title.length() == 0) {
            try {
                JSONObject j = new JSONObject(get("https://www.googleapis.com/books/v1/volumes?q=isbn:" + isbn));
                JSONArray items = j.optJSONArray("items");
                if (items != null && items.length() > 0) {
                    JSONObject v = items.getJSONObject(0).getJSONObject("volumeInfo");
                    m.title = v.optString("title");
                    String sub = v.optString("subtitle");
                    if (sub.length() > 0) m.title += ": " + sub;
                    JSONArray au = v.optJSONArray("authors");
                    if (au != null) {
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < au.length(); i++) { if (i > 0) sb.append(" & "); sb.append(au.getString(i)); }
                        m.author = sb.toString();
                    }
                    m.language = lang3(v.optString("language"));
                }
            } catch (Exception e) { /* offline oder nicht gefunden */ }
        }
        return m;
    }

    /** Lädt das Online-Cover nach cover_online.jpg, falls vorhanden. */
    static boolean downloadCover(String url, File target) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000); c.setReadTimeout(15000);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            if (o.size() < 5000) return false;
            FileOutputStream f = new FileOutputStream(target);
            try { f.write(o.toByteArray()); } finally { f.close(); }
            return true;
        } catch (Exception e) { return false; }
    }
}
