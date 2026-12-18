package ch.homebrew.eolas;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/** Gibt Zip-Dateien aus dem Exportordner eines Buchs zum Teilen frei: content://.../<Buchordner>/<Datei.zip> */
public class ShareProvider extends ContentProvider {
    static final String AUTH = "ch.homebrew.eolas.share";

    static Uri uriFor(Book b, File zip) {
        return new Uri.Builder().scheme("content").authority(AUTH)
            .appendPath(b.dir.getName()).appendPath(zip.getName()).build();
    }

    private File resolve(Uri u) throws FileNotFoundException {
        List<String> seg = u.getPathSegments();
        if (seg.size() != 2) throw new FileNotFoundException();
        try {
            if (seg.get(0).equals("_update")) {
                File base = new File(getContext().getExternalFilesDir(null), "update").getCanonicalFile();
                File f = new File(base, seg.get(1)).getCanonicalFile();
                if (!f.getPath().startsWith(base.getPath() + File.separator) || !f.getName().endsWith(".apk") || !f.isFile())
                    throw new FileNotFoundException();
                return f;
            }
            File root = Book.root(getContext()).getCanonicalFile();
            File f = new File(new File(new File(root, seg.get(0)), "export"), seg.get(1)).getCanonicalFile();
            if (!f.getPath().startsWith(root.getPath() + File.separator) || !f.getName().endsWith(".zip") || !f.isFile())
                throw new FileNotFoundException();
            return f;
        } catch (java.io.IOException e) { throw new FileNotFoundException(); }
    }

    public boolean onCreate() { return true; }
    public String getType(Uri u) { return u.getLastPathSegment().endsWith(".apk") ? "application/vnd.android.package-archive" : "application/zip"; }

    public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(resolve(u), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    public Cursor query(Uri u, String[] proj, String sel, String[] args, String sort) {
        try {
            File f = resolve(u);
            MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
            c.addRow(new Object[]{f.getName(), f.length()});
            return c;
        } catch (FileNotFoundException e) { return null; }
    }

    public Uri insert(Uri u, ContentValues v) { return null; }
    public int delete(Uri u, String s, String[] a) { return 0; }
    public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
