package ch.homebrew.eolas;

import android.graphics.*;
import android.media.ExifInterface;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.zip.*;
import org.json.*;

/** Packt ein Buch in nummerierte Zip-Teile mit manifest.json. */
class Exporter {
    interface Progress { void step(int done, int total); }

    static String zipNameFmt = "%1$s - Part %2$d of %3$d.zip";
    static final int MAX_PAGES = 80;
    static final long MAX_BYTES = 28L * 1000 * 1000; // Claude upload limit is 30 MB per file
    static final long MAX_BYTES_PC = 500L * 1000 * 1000; // over Wi-Fi to the PC there is no upload limit
    static final int MAX_SIDE = 3600;   // long side in pixels, ~300 dpi for a double page, enough for OCR
    static final int QUALITY = 85;      // JPEG quality of the packed copies (the original photos stay untouched)

    /** small = shrunken copies in parts below 28 MB (for uploading to Claude); otherwise the original photos (for the PC). */
    static List<File> run(Book b, Progress pr, boolean small) throws Exception {
        long maxBytes = small ? MAX_BYTES : MAX_BYTES_PC;
        File out = b.exportDir();
        File[] old = out.listFiles();
        if (old != null) for (File f : old) f.delete();

        // Shrink copies first so that more photos fit into each part (fewer uploads)
        File tmp = new File(out, ".small");
        Util.deleteTree(tmp);
        tmp.mkdirs();
        int prep = b.pages.size() + (b.cover.length() > 0 ? 1 : 0);
        int total = prep * 2, done = 0;
        File coverSmall = null;
        if (b.cover.length() > 0) {
            coverSmall = !small ? new File(b.dir, b.cover) : shrink(new File(b.dir, b.cover), new File(tmp, "cover.jpg"));
            if (pr != null) pr.step(++done, total);
        }
        List<File> smallFiles = new ArrayList<File>();
        for (int i = 0; i < b.pages.size(); i++) {
            smallFiles.add(!small ? new File(b.dir, b.pages.get(i).file) : shrink(new File(b.dir, b.pages.get(i).file), new File(tmp, String.format(Locale.US, "%04d.jpg", i + 1))));
            if (pr != null) pr.step(++done, total);
        }

        // Teile bestimmen
        List<List<Integer>> parts = new ArrayList<List<Integer>>();
        List<Integer> cur = new ArrayList<Integer>();
        long bytes = coverSmall != null ? coverSmall.length() : 0;
        for (int i = 0; i < b.pages.size(); i++) {
            long s = smallFiles.get(i).length();
            if (!cur.isEmpty() && (cur.size() >= MAX_PAGES || bytes + s > maxBytes)) {
                parts.add(cur); cur = new ArrayList<Integer>(); bytes = 0;
            }
            cur.add(i); bytes += s;
        }
        if (!cur.isEmpty() || parts.isEmpty()) parts.add(cur);

        List<File> files = new ArrayList<File>();
        String base = Book.safe(b.title);
        for (int k = 0; k < parts.size(); k++) {
            File zf = new File(out, String.format(Locale.US, zipNameFmt, base, k + 1, parts.size()));
            ZipOutputStream z = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(zf)));
            z.setLevel(0); // JPEGs lassen sich nicht weiter komprimieren
            try {
                put(z, "manifest.json", manifest(b, parts, k).getBytes("UTF-8"));
                if (k == 0 && b.cover.length() > 0) {
                    putFile(z, "cover.jpg", coverSmall);
                    if (pr != null) pr.step(++done, total);
                }
                for (int i : parts.get(k)) {
                    putFile(z, String.format(Locale.US, "%04d.jpg", i + 1), smallFiles.get(i));
                    if (pr != null) pr.step(++done, total);
                }
            } finally { z.close(); }
            files.add(zf);
        }
        Util.deleteTree(tmp);
        writeMode(out, small);
        b.exported = System.currentTimeMillis();
        b.save();
        return files;
    }

    static void writeMode(File out, boolean small) {
        try { FileOutputStream f = new FileOutputStream(new File(out, ".mode")); f.write((small ? "small" : "full").getBytes("US-ASCII")); f.close(); } catch (IOException e) { }
    }

    /** true if the current zip parts were packed as shrunken copies (or the mode is unknown). */
    static boolean isSmall(Book b) {
        try {
            FileInputStream f = new FileInputStream(new File(b.exportDir(), ".mode"));
            byte[] x = new byte[8]; int n = f.read(x); f.close();
            return !(n > 0 && new String(x, 0, n, "US-ASCII").equals("full"));
        } catch (IOException e) { return true; }
    }

    static String manifest(Book b, List<List<Integer>> parts, int k) throws JSONException {
        JSONObject j = new JSONObject();
        j.put("format", "buchscan-1");
        j.put("title", b.title); j.put("author", b.author); j.put("language", b.language);
        j.put("isbn", b.isbn);
        j.put("created", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(new Date(b.created)));
        j.put("part", k + 1); j.put("parts", parts.size());
        j.put("photos_total", b.pages.size());
        j.put("pages_total", b.pageCount());   // Buchseiten (Doppelseite = 2)
        j.put("default_mode", b.spread ? "spread" : "single");
        if (b.cover.length() > 0) {
            j.put("cover", "cover.jpg");
            j.put("cover_in_part", 1);
            j.put("cover_source", b.cover.startsWith("cover_online") ? "online" : "photo");
        } else j.put("cover", JSONObject.NULL);
        JSONArray a = new JSONArray();
        for (int p = 0; p < parts.size(); p++) {
            for (int i : parts.get(p)) {
                JSONObject o = new JSONObject();
                o.put("n", i + 1);
                o.put("file", String.format(Locale.US, "%04d.jpg", i + 1));
                o.put("type", b.pages.get(i).type);
                o.put("mode", b.pages.get(i).mode);   // spread = Doppelseite, single = Einzelseite
                o.put("book_pages", b.pages.get(i).mode.equals("spread") ? 2 : 1);
                o.put("part", p + 1);
                a.put(o);
            }
        }
        j.put("pages", a);
        return j.toString(1);
    }

    /** Writes an upright copy with the long side at most MAX_SIDE; falls back to the original if decoding fails. */
    static File shrink(File src, File dst) throws IOException {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(src.getPath(), o);
            int w = o.outWidth, h = o.outHeight;
            if (w <= 0 || h <= 0) return src;
            int sample = 1;
            while (Math.max(w, h) / (sample * 2) >= MAX_SIDE) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            Bitmap bm = BitmapFactory.decodeFile(src.getPath(), o);
            if (bm == null) return src;
            int rot = 0;
            try {
                int or = new ExifInterface(src.getPath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                rot = or == ExifInterface.ORIENTATION_ROTATE_90 ? 90 : or == ExifInterface.ORIENTATION_ROTATE_180 ? 180 : or == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
            } catch (Exception e) { }
            float sc = Math.min(1f, MAX_SIDE / (float) Math.max(bm.getWidth(), bm.getHeight()));
            if (sc < 1f || rot != 0) {
                Matrix m = new Matrix();
                m.postScale(sc, sc);
                m.postRotate(rot);
                Bitmap b2 = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
                if (b2 != bm) bm.recycle();
                bm = b2;
            }
            FileOutputStream fo = new FileOutputStream(dst);
            try { bm.compress(Bitmap.CompressFormat.JPEG, QUALITY, fo); } finally { fo.close(); bm.recycle(); }
            if (dst.length() == 0 || dst.length() >= src.length()) { dst.delete(); return src; }
            return dst;
        } catch (OutOfMemoryError e) {
            dst.delete();
            return src;
        }
    }

    static void put(ZipOutputStream z, String name, byte[] data) throws IOException {
        z.putNextEntry(new ZipEntry(name));
        z.write(data);
        z.closeEntry();
    }

    static void putFile(ZipOutputStream z, String name, File f) throws IOException {
        z.putNextEntry(new ZipEntry(name));
        FileInputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[65536]; int n;
            while ((n = in.read(buf)) > 0) z.write(buf, 0, n);
        } finally { in.close(); }
        z.closeEntry();
    }
}
