package ch.homebrew.eolas;

import android.content.Context;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import org.json.*;

/** Ein Buch = ein Ordner mit Fotos und meta.json. */
class Book {
    static final String[] TYPES = {"text", "illustration", "contents", "blank", "footnotes", "title"};
    static String[] labels(Context c) { return c.getResources().getStringArray(R.array.page_types); }

    static class Page {
        String file, type = "text", mode = "spread";
    }

    File dir;
    String title = "", author = "", language = "eng", isbn = "", coverUrl = "";
    String cover = "";            // Dateiname des Covers ("" = keines)
    boolean spread = true;        // Standardmodus: Doppelseite
    long created, exported;
    List<Page> pages = new ArrayList<Page>();

    static File root(Context c) {
        File r = new File(c.getExternalFilesDir(null), "Buecher");
        r.mkdirs();
        return r;
    }

    static String safe(String s) {
        String t = s.replaceAll("[^\\p{L}\\p{N} ._-]", "").trim();
        if (t.length() > 60) t = t.substring(0, 60).trim();
        return t.length() == 0 ? "Book" : t;
    }

    static Book create(Context c, String title) {
        Book b = new Book();
        b.title = title;
        b.created = System.currentTimeMillis();
        String base = safe(title) + " " + new SimpleDateFormat("yyMMdd", Locale.US).format(new Date());
        File d = new File(root(c), base);
        int n = 2;
        while (d.exists()) d = new File(root(c), base + " " + (n++));
        d.mkdirs();
        b.dir = d;
        b.save();
        return b;
    }

    static List<Book> all(Context c) {
        List<Book> out = new ArrayList<Book>();
        File[] fs = root(c).listFiles();
        if (fs == null) return out;
        for (File f : fs) {
            Book b = load(f);
            if (b != null) out.add(b);
        }
        Collections.sort(out, new Comparator<Book>() {
            public int compare(Book a, Book b) { return a.created < b.created ? 1 : (a.created > b.created ? -1 : 0); }
        });
        return out;
    }

    static Book load(File d) {
        File m = new File(d, "meta.json");
        if (!m.isFile()) return null;
        try {
            JSONObject j = new JSONObject(Util.readText(m));
            Book b = new Book();
            b.dir = d;
            b.title = j.optString("title");
            b.author = j.optString("author");
            b.language = j.optString("language", "eng");
            b.isbn = j.optString("isbn");
            b.coverUrl = j.optString("coverUrl");
            b.cover = j.optString("cover");
            b.spread = j.optBoolean("spread", true);
            b.created = j.optLong("created");
            b.exported = j.optLong("exported");
            JSONArray a = j.optJSONArray("pages");
            if (a != null) for (int i = 0; i < a.length(); i++) {
                JSONObject p = a.getJSONObject(i);
                Page pg = new Page();
                pg.file = p.getString("f");
                pg.type = p.optString("t", "text");
                pg.mode = p.optString("m", "spread");
                if (new File(d, pg.file).isFile()) b.pages.add(pg);
            }
            return b;
        } catch (Exception e) {
            return null;
        }
    }

    void save() {
        try {
            JSONObject j = new JSONObject();
            j.put("title", title); j.put("author", author); j.put("language", language);
            j.put("isbn", isbn); j.put("coverUrl", coverUrl); j.put("cover", cover);
            j.put("spread", spread); j.put("created", created); j.put("exported", exported);
            JSONArray a = new JSONArray();
            for (Page p : pages) {
                JSONObject o = new JSONObject();
                o.put("f", p.file); o.put("t", p.type); o.put("m", p.mode);
                a.put(o);
            }
            j.put("pages", a);
            Util.writeText(new File(dir, "meta.json"), j.toString(1));
        } catch (Exception e) { /* Metadaten sind best effort */ }
    }

    /** Buchseiten: eine Doppelseitenaufnahme zählt als 2, eine Einzelseite als 1. */
    int pageCount() {
        int n = 0;
        for (Page p : pages) n += p.mode.equals("spread") ? 2 : 1;
        return n;
    }

    String nextName() {
        int max = 0;
        for (Page p : pages) {
            try { max = Math.max(max, Integer.parseInt(p.file.replace(".jpg", ""))); } catch (Exception e) { }
        }
        return String.format(Locale.US, "%04d.jpg", max + 1);
    }

    File exportDir() { File d = new File(dir, "export"); d.mkdirs(); return d; }

    List<File> zips() {
        List<File> out = new ArrayList<File>();
        File[] fs = new File(dir, "export").listFiles();
        if (fs != null) for (File f : fs) if (f.getName().endsWith(".zip")) out.add(f);
        Collections.sort(out);
        return out;
    }

    long bytes() { return Util.size(dir); }

    String typeLabel(Context c, String t) {
        String[] l = labels(c);
        for (int i = 0; i < TYPES.length; i++) if (TYPES[i].equals(t)) return l[i];
        return t;
    }
}
