package ch.homebrew.eolas;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.AudioAttributes;
import android.media.Image;
import android.media.ImageReader;
import android.os.*;
import android.util.Size;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.util.*;

public class ScanActivity extends Activity {
    // Daten
    Book book;
    SharedPreferences prefs;
    // Kamera
    TextureView tv;
    CameraDevice cam;
    CameraCaptureSession sess;
    CaptureRequest.Builder prevB;
    ImageReader reader;
    CameraCharacteristics chars;
    HandlerThread bgThread;
    Handler bg, ui = new Handler(Looper.getMainLooper());
    Size prevSize, jpegSize;
    int sensorOri;
    boolean hasAF, torch, opening;
    final List<String> backIds = new ArrayList<String>();
    String camInfo = "";
    volatile boolean busy, waitLock;
    /** paused: finish dialog is open; stopped: book is finished, no more pictures. */
    volatile boolean paused, stopped;
    long waitSince;
    // Zustand
    boolean auto, coverNext, isbnMode, isbnBusy;
    int typeIdx = 0;
    int[] lastHash, prevHash, shotHash, curHash;
    int stillMs = 0, prevMoved = 0;
    boolean moved = true;
    float blurThr;
    File pendingFile;
    boolean pendingCover;
    // Oberfläche
    FrameLayout left;
    Overlay ov;
    TextView info;
    Button btnType, btnMode, btnAuto, btnShutter, btnVoice;
    Voice voice;
    boolean voiceOn;
    LinearLayout thumbs;
    final Map<String, Bitmap> thumbCache = new HashMap<String, Bitmap>();

    // ---------------------------------------------------------------- Oberfläche

    class Overlay extends View {
        List<String> warn = new ArrayList<String>();
        String banner = "", stats = "", count = "";
        boolean ok;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Overlay(Context c) { super(c); }
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Util.dp(getContext(), 3));
            p.setColor(Design.withAlpha(Design.c("accent"), 0xCC));
            float m = w * 0.04f;
            c.drawRoundRect(new RectF(m, m, w - m, h - m), 24, 24, p);
            boolean spread = book != null && currentSpread();
            if (spread) {
                p.setStrokeWidth(Util.dp(getContext(), 1.5f));
                p.setColor(0x88FFFFFF);
                p.setPathEffect(new DashPathEffect(new float[]{20, 14}, 0));
                c.drawLine(w / 2f, m, w / 2f, h - m, p);
                p.setPathEffect(null);
            }
            p.setStyle(Paint.Style.FILL);
            p.setTextSize(Util.dp(getContext(), 14));
            float y = Util.dp(getContext(), 30);
            p.setColor(0xAA000000);
            c.drawRect(0, 0, w, Util.dp(getContext(), 34), p);
            p.setColor(Color.WHITE);
            c.drawText(count, Util.dp(getContext(), 10), y - 4, p);
            y = Util.dp(getContext(), 60);
            if (banner.length() > 0) {
                p.setColor(Design.withAlpha(Design.c("primary"), 0xE0));
                c.drawRect(0, y - Util.dp(getContext(), 22), w, y + Util.dp(getContext(), 8), p);
                p.setColor(Design.c("primaryText"));
                c.drawText(banner, Util.dp(getContext(), 10), y, p);
                y += Util.dp(getContext(), 34);
            }
            if (!warn.isEmpty()) {
                StringBuilder sb = new StringBuilder();
                for (String s : warn) { if (sb.length() > 0) sb.append("  ·  "); sb.append(s); }
                p.setTextSize(Util.dp(getContext(), 12));
                p.setColor(Design.withAlpha(Design.c("errorBg"), 0xEE));
                c.drawRect(0, h - Util.dp(getContext(), 24), w, h, p);
                p.setColor(Design.c("error"));
                c.drawText(sb.toString(), Util.dp(getContext(), 8), h - Util.dp(getContext(), 7), p);
            }
            if (stats.length() > 0) {
                p.setTextSize(Util.dp(getContext(), 11));
                p.setColor(0xAAFFFFFF);
                c.drawText(stats, Util.dp(getContext(), 10), h - Util.dp(getContext(), 32), p);
            }
        }
    }

    boolean currentSpread() {
        return book.spread;
    }

    protected void onCreate(Bundle s) {
        Design.apply(this);
        super.onCreate(s);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("scan", MODE_PRIVATE);
        blurThr = prefs.getFloat("blurThr", 40f);
        book = Book.load(new File(Book.root(this), getIntent().getStringExtra("book")));
        if (book == null) { finish(); return; }
        coverNext = book.cover.length() == 0 && book.pages.isEmpty();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(Color.BLACK);

        left = new FrameLayout(this);
        root.addView(left, new LinearLayout.LayoutParams(0, -1, 1));
        tv = new TextureView(this);
        left.addView(tv, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        ov = new Overlay(this);
        left.addView(ov, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        left.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) { fit(r - l, b - t); }
        });
        HorizontalScrollView hs = new HorizontalScrollView(this);
        thumbs = new LinearLayout(this);
        thumbs.setOrientation(LinearLayout.HORIZONTAL);
        hs.addView(thumbs);
        hs.setVisibility(View.GONE);

        ScrollView panelScroll = new ScrollView(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(Util.dp(this, 6), Util.dp(this, 2), Util.dp(this, 6), Util.dp(this, 2));
        panelScroll.addView(panel);
        root.addView(panelScroll, new LinearLayout.LayoutParams(Util.dp(this, 168), -1));
        panelScroll.setBackgroundColor(Design.c("sidebar"));

        btnShutter = Util.button(this, getString(R.string.shutter), Design.Kind.PRIMARY);
        btnShutter.setTextSize(18);
        panel.addView(btnShutter, Util.lp(this, -1, Util.dp(this, 72), 0));
        btnShutter.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { capture(); } });
        info = new TextView(this);
        info.setTextColor(Design.c("textSecondary"));
        info.setPadding(Util.dp(this, 4), Util.dp(this, 2), Util.dp(this, 4), Util.dp(this, 4));
        info.setTextSize(12);
        panel.addView(info);
        btnType = Util.button(this, "", Design.Kind.SECONDARY);
        panel.addView(btnType, Util.lp(this, -1, -2, 0));
        btnType.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            typeIdx = (typeIdx + 1) % Book.TYPES.length; updateUi();
        } });
        btnMode = Util.button(this, "", Design.Kind.SECONDARY);
        panel.addView(btnMode, Util.lp(this, -1, -2, 0));
        btnMode.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            book.spread = !book.spread; book.save(); updateUi(); ov.invalidate();
        } });
        btnAuto = Util.button(this, "", Design.Kind.SECONDARY);
        panel.addView(btnAuto, Util.lp(this, -1, -2, 0));
        btnAuto.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { auto = !auto; stillMs = 0; updateUi(); } });
        btnVoice = Util.button(this, "", Design.Kind.SECONDARY);
        panel.addView(btnVoice, Util.lp(this, -1, -2, 0));
        btnVoice.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { toggleVoice(); } });
        voice = new Voice(this, new Runnable() { public void run() { capture(); } });
        voiceOn = prefs.getBoolean("voice", false);
        Button pagesBtn = Util.button(this, getString(R.string.btn_view_pages), Design.Kind.SECONDARY);
        panel.addView(pagesBtn, Util.lp(this, -1, -2, 0));
        pagesBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { showPages(); } });
        Button del = Util.button(this, getString(R.string.btn_delete_last), Design.Kind.DANGER);
        panel.addView(del, Util.lp(this, -1, -2, 0));
        del.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { deleteLast(); } });
        Button more = Util.button(this, getString(R.string.btn_more), Design.Kind.SECONDARY);
        panel.addView(more, Util.lp(this, -1, -2, 0));
        more.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { menu(); } });
        Button done = Util.button(this, getString(R.string.btn_finish_book), Design.Kind.TONAL);
        panel.addView(done, Util.lp(this, -1, -2, 0));
        done.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { finishBook(); } });
        for (int k = 0; k < panel.getChildCount(); k++) {
            View v = panel.getChildAt(k);
            if (v instanceof Button && v != btnShutter) { Button bb = (Button) v; bb.setMinHeight(Util.dp(this, 40)); bb.setMinimumHeight(Util.dp(this, 40)); bb.setTextSize(13); int in = Util.dp(this, Design.RING + Design.GAP); bb.setPadding(Util.dp(this, 8) + in, in, Util.dp(this, 8) + in, in); }
        }
        setContentView(root);
        updateUi();
        refreshThumbs();

        tv.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) { openCamera(); }
            public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) { }
            public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { return true; }
            public void onSurfaceTextureUpdated(SurfaceTexture st) { }
        });
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 1);
    }

    int vw, vh;

    /** Vorschau im Seitenverhältnis 4:3 einpassen. */
    void fit(int cw, int ch) {
        if (cw == 0 || ch == 0) return;
        int w, h;
        if (cw * 3 > ch * 4) { h = ch; w = ch * 4 / 3; } else { w = cw; h = cw * 3 / 4; }
        if (tv.getLayoutParams().width != w || tv.getLayoutParams().height != h) {
            tv.setLayoutParams(new FrameLayout.LayoutParams(w, h, Gravity.CENTER));
            ov.setLayoutParams(new FrameLayout.LayoutParams(w, h, Gravity.CENTER));
        }
        vw = w; vh = h;
        applyTransform();
    }

    /** Die Kamera liefert das Bild im Hochformat des Geräts; im Querformat muss es zurückgedreht werden. */
    void applyTransform() {
        if (vw == 0 || prevSize == null) return;
        int rot = getWindowManager().getDefaultDisplay().getRotation();
        Matrix m = new Matrix();
        float cx = vw / 2f, cy = vh / 2f;
        if (rot == Surface.ROTATION_90 || rot == Surface.ROTATION_270) {
            RectF view = new RectF(0, 0, vw, vh);
            RectF buf = new RectF(0, 0, prevSize.getHeight(), prevSize.getWidth());
            buf.offset(cx - buf.centerX(), cy - buf.centerY());
            m.setRectToRect(view, buf, Matrix.ScaleToFit.FILL);
            float sc = Math.max((float) vh / prevSize.getHeight(), (float) vw / prevSize.getWidth());
            m.postScale(sc, sc, cx, cy);
            m.postRotate(90 * (rot - 2), cx, cy);
        } else if (rot == Surface.ROTATION_180) m.postRotate(180, cx, cy);
        tv.setTransform(m);
    }

    void updateUi() {
        btnType.setText(getString(R.string.type_label, Book.labels(this)[typeIdx]));
        btnMode.setText(book.spread ? R.string.mode_spread : R.string.mode_single);
        btnAuto.setText(auto ? R.string.auto_on : R.string.auto_off);
        Design.style(btnAuto, auto ? Design.Kind.TONAL : Design.Kind.SECONDARY);
        btnVoice.setText(voiceOn ? R.string.voice_on : R.string.voice_off);
        Design.style(btnVoice, voiceOn ? Design.Kind.TONAL : Design.Kind.SECONDARY);
        btnShutter.setText(coverNext ? R.string.shutter_cover : R.string.shutter);
        int nb = book.pageCount();
        String c = book.title + " · " + (coverNext ? getString(R.string.cover_word)
            : (book.spread ? getString(R.string.pages_range, nb + 1, nb + 2) : getString(R.string.page_single, nb + 1)));
        ov.count = c;
        info.setText(getString(R.string.info_line, book.pages.size(), book.pageCount(), book.cover.length() > 0 ? getString(R.string.cover_suffix) : ""));
        if (isbnMode) ov.banner = getString(R.string.banner_isbn);
        else if (coverNext) ov.banner = getString(R.string.banner_cover);
        else ov.banner = "";
        ov.invalidate();
    }

    void refreshThumbs() { }

    /** Alle bisherigen Seiten in einem eigenen Fenster, damit sie die Aufnahme nicht stören. */
    void showPages() {
        final LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final HorizontalScrollView hs2 = new HorizontalScrollView(this);
        hs2.addView(row);
        final AlertDialog dlg = new AlertDialog.Builder(this).setTitle(getString(R.string.pages_dialog_title, book.pages.size(), book.pageCount()))
            .setView(hs2).setPositiveButton(R.string.close, null).create();
        fillThumbs(row, dlg);
        dlg.show();
        hs2.post(new Runnable() { public void run() { hs2.fullScroll(View.FOCUS_RIGHT); } });
    }

    void fillThumbs(LinearLayout thumbs, final AlertDialog dlg) {
        thumbs.removeAllViews();
        for (int i = 0; i < book.pages.size(); i++) {
            final int idx = i;
            final Book.Page pg = book.pages.get(i);
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackgroundColor(0xFF000000);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Util.dp(this, 90), Util.dp(this, 68));
            lp.setMargins(2, 2, 2, 2);
            thumbs.addView(iv, lp);
            iv.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { dlg.dismiss(); pageDialog(idx); } });
            Bitmap cached = thumbCache.get(pg.file);
            if (cached != null) iv.setImageBitmap(cached);
            else {
                final ImageView target = iv;
                new Thread(new Runnable() { public void run() {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inSampleSize = 16;
                    final Bitmap b = BitmapFactory.decodeFile(new File(book.dir, pg.file).getPath(), o);
                    if (b != null) { thumbCache.put(pg.file, b); ui.post(new Runnable() { public void run() { target.setImageBitmap(b); } }); }
                } }).start();
            }
        }
    }

    void pageDialog(final int idx) {
        final Book.Page pg = book.pages.get(idx);
        new AlertDialog.Builder(this).setTitle(getString(R.string.photo_dialog_title, idx + 1, book.typeLabel(this, pg.type)))
            .setItems(new String[]{getString(R.string.change_type), getString(R.string.delete)}, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) {
                    if (w == 0) {
                        new AlertDialog.Builder(ScanActivity.this).setTitle(R.string.page_type_title).setItems(Book.labels(ScanActivity.this), new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d2, int k) { pg.type = Book.TYPES[k]; book.save(); }
                        }).show();
                    } else {
                        new File(book.dir, pg.file).delete();
                        thumbCache.remove(pg.file);
                        book.pages.remove(idx); book.save(); lastHash = null; updateUi(); refreshThumbs();
                    }
                }
            }).show();
    }

    void deleteLast() {
        if (book.pages.isEmpty()) return;
        Book.Page pg = book.pages.get(book.pages.size() - 1);
        new File(book.dir, pg.file).delete();
        thumbCache.remove(pg.file);
        book.pages.remove(book.pages.size() - 1);
        book.save(); lastHash = null;
        Toast.makeText(this, R.string.last_deleted, Toast.LENGTH_SHORT).show();
        updateUi(); refreshThumbs();
    }

    void menu() {
        final String[] items = {
            getString(R.string.menu_cover), getString(R.string.menu_isbn), getString(R.string.menu_data),
            getString(torch ? R.string.torch_off : R.string.torch_on),
            getString(R.string.res_label, getString(prefs.getInt("maxMp", 13) > 20 ? R.string.res_max : R.string.res_12)),
            getString(R.string.threshold_item, (int) blurThr),
            getString(R.string.camera_item, camInfo),
            getString(prefs.getBoolean("warnOn", false) ? R.string.hints_on : R.string.hints_off),
            getString(R.string.vib_test)};
        new AlertDialog.Builder(this).setItems(items, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) {
                if (w == 0) { coverNext = true; updateUi(); }
                else if (w == 1) { isbnMode = true; updateUi(); }
                else if (w == 2) BookDialog.show(ScanActivity.this, book, false, new Runnable() { public void run() { updateUi(); } });
                else if (w == 3) { torch = !torch; applyRepeating(); }
                else if (w == 4) {
                    prefs.edit().putInt("maxMp", prefs.getInt("maxMp", 13) > 20 ? 13 : 60).apply();
                    closeCamera(); openCamera();
                } else if (w == 5) thresholdDialog();
                else if (w == 8) {
                    boolean ok = buzz(new long[]{0, 120, 100, 120});
                    Toast.makeText(ScanActivity.this, ok ? R.string.vib_ok : R.string.vib_none, Toast.LENGTH_LONG).show();
                }
                else if (w == 7) { prefs.edit().putBoolean("warnOn", !prefs.getBoolean("warnOn", false)).apply(); ov.warn = new ArrayList<String>(); ov.stats = ""; ov.invalidate(); }
                else {
                    int k = backIds.indexOf(camIdNow());
                    if (backIds.size() > 1) {
                        prefs.edit().putString("camId", backIds.get((k + 1) % backIds.size())).apply();
                        closeCamera(); openCamera();
                    }
                }
            }
        }).show();
    }

    String camIdCur = "";

    String camIdNow() { return camIdCur; }

    void thresholdDialog() {
        final EditText e = new EditText(this);
        e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        e.setText(String.valueOf((int) blurThr));
        new AlertDialog.Builder(this).setTitle(R.string.threshold_title).setView(e)
            .setPositiveButton(R.string.ok, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) {
                    try { blurThr = Float.parseFloat(e.getText().toString()); prefs.edit().putFloat("blurThr", blurThr).apply(); } catch (Exception x) { }
                }
            }).setNegativeButton(R.string.cancel, null).show();
    }

    /** Einfache Kontrolle vor dem Packen: was fehlt noch? */
    String vergessen() {
        StringBuilder sb = new StringBuilder();
        if (book.cover.length() == 0) sb.append("\n").append(getString(R.string.missing_cover));
        if (book.title.equals(getString(R.string.default_title)) || book.title.equals(getString(R.string.untitled))) sb.append("\n").append(getString(R.string.missing_title));
        if (book.author.length() == 0) sb.append("\n").append(getString(R.string.missing_author));
        if (book.pages.size() < 3) sb.append("\n").append(getString(R.string.few_photos, book.pages.size()));
        return sb.length() == 0 ? getString(R.string.nothing_odd) : getString(R.string.still_open) + sb;
    }

    void finishBook() {
        if (book.pages.isEmpty()) { Toast.makeText(this, R.string.no_pages_captured, Toast.LENGTH_SHORT).show(); return; }
        paused = true;   // no auto shutter or voice command while the question is open
        new AlertDialog.Builder(this).setTitle(R.string.finish_title)
            .setMessage(getString(R.string.finish_msg, book.pages.size(), book.pageCount(), book.cover.length() > 0 ? getString(R.string.cover_suffix) : "", vergessen()))
            .setNegativeButton(R.string.not_yet, null)
            .setOnDismissListener(new DialogInterface.OnDismissListener() {
                public void onDismiss(DialogInterface d) { if (!stopped) { paused = false; stillMs = 0; } }
            })
            .setPositiveButton(R.string.yes_btn, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) {
                    stopScanning();
                    Flow.export(ScanActivity.this, book, new Runnable() { public void run() {
                        Flow.send(ScanActivity.this, book, true, new Runnable() { public void run() { finish(); } });
                    } });
                }
            }).show();
    }

    // ---------------------------------------------------------------- Lebenszyklus

    /** Book is finished: switch off camera, auto shutter and voice command for good. */
    void stopScanning() {
        stopped = true;
        auto = false;
        ui.removeCallbacks(tick);
        if (voice != null) voice.stop();
        closeCamera();
    }

    protected void onResume() {
        super.onResume();
        if (stopped) { finish(); return; }
        bgThread = new HandlerThread("cam");
        bgThread.start();
        bg = new Handler(bgThread.getLooper());
        if (tv.isAvailable()) openCamera();
        ui.postDelayed(tick, 400);
        if (voiceOn && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) voice.start();
    }

    void toggleVoice() {
        if (!voiceOn) {
            if (!Voice.available(this)) { Toast.makeText(this, R.string.voice_unavailable, Toast.LENGTH_LONG).show(); return; }
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 2);
                return;
            }
            voiceOn = true;
            voice.start();
            Toast.makeText(this, R.string.voice_hint, Toast.LENGTH_LONG).show();
        } else { voiceOn = false; voice.stop(); }
        prefs.edit().putBoolean("voice", voiceOn).apply();
        updateUi();
    }

    protected void onPause() {
        ui.removeCallbacks(tick);
        if (voice != null) voice.stop();
        closeCamera();
        if (bgThread != null) { bgThread.quitSafely(); bgThread = null; }
        super.onPause();
    }

    public void onRequestPermissionsResult(int rc, String[] p, int[] r) {
        if (rc == 2) {
            if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) toggleVoice();
            else Toast.makeText(this, R.string.voice_denied, Toast.LENGTH_LONG).show();
            return;
        }
        if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) { if (tv.isAvailable()) openCamera(); }
        else { Toast.makeText(this, R.string.camera_denied, Toast.LENGTH_LONG).show(); finish(); }
    }

    public boolean onKeyDown(int k, KeyEvent e) {
        if (k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_UP) {
            if (e.getRepeatCount() == 0) capture();
            return true;
        }
        return super.onKeyDown(k, e);
    }

    public boolean onKeyUp(int k, KeyEvent e) {
        if (k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_UP) return true;
        return super.onKeyUp(k, e);
    }

    // ---------------------------------------------------------------- Kamera

    static Size pick(Size[] sizes, double maxPixels, double ratio, boolean largest, int maxW) {
        Size best = null;
        for (Size s : sizes) {
            if (s.getWidth() * (double) s.getHeight() > maxPixels) continue;
            if (maxW > 0 && s.getWidth() > maxW) continue;
            if (Math.abs(s.getWidth() / (double) s.getHeight() - ratio) > 0.03) continue;
            if (best == null || s.getWidth() * s.getHeight() > best.getWidth() * best.getHeight()) best = s;
        }
        return best;
    }

    void openCamera() {
        if (cam != null || opening || bg == null) return;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
        try {
            CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
            String id = null, bestId = null; long bestArea = -1;
            backIds.clear();
            for (String s : cm.getCameraIdList()) {
                CameraCharacteristics c = cm.getCameraCharacteristics(s);
                Integer f = c.get(CameraCharacteristics.LENS_FACING);
                if (f == null || f != CameraCharacteristics.LENS_FACING_BACK) continue;
                backIds.add(s);
                android.graphics.Rect pa = c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
                long area = pa == null ? 0 : (long) pa.width() * pa.height();
                if (area > bestArea) { bestArea = area; bestId = s; }
            }
            String want = prefs.getString("camId", "");
            id = backIds.contains(want) ? want : bestId;
            if (id != null) chars = cm.getCameraCharacteristics(id);
            if (id == null) { Toast.makeText(this, R.string.no_back_camera, Toast.LENGTH_LONG).show(); return; }
            sensorOri = chars.get(CameraCharacteristics.SENSOR_ORIENTATION);
            int[] afm = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
            hasAF = false;
            if (afm != null) for (int m : afm) if (m == CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE) hasAF = true;
            StreamConfigurationMap map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            double mp = prefs.getInt("maxMp", 13) * 1000000.0 + 500000;
            jpegSize = pick(map.getOutputSizes(ImageFormat.JPEG), mp, 4 / 3.0, true, 0);
            if (jpegSize == null) jpegSize = pick(map.getOutputSizes(ImageFormat.JPEG), mp, 16 / 9.0, true, 0);
            if (jpegSize == null) jpegSize = map.getOutputSizes(ImageFormat.JPEG)[map.getOutputSizes(ImageFormat.JPEG).length - 1];
            double ratio = jpegSize.getWidth() / (double) jpegSize.getHeight();
            prevSize = pick(map.getOutputSizes(SurfaceTexture.class), 1.3e6, ratio, true, 1600);
            final Size ps0 = prevSize;
            if (prevSize == null) prevSize = pick(map.getOutputSizes(SurfaceTexture.class), 1e9, ratio, true, 1600);
            if (prevSize == null) prevSize = map.getOutputSizes(SurfaceTexture.class)[0];
            float[] fl = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
            camIdCur = id;
            camInfo = getString(R.string.camera_word, id) + (fl != null && fl.length > 0 ? String.format(Locale.US, " (%.1f mm)", fl[0]) : "");
            opening = true;
            cm.openCamera(id, new CameraDevice.StateCallback() {
                public void onOpened(CameraDevice c) { cam = c; opening = false; ui.post(new Runnable() { public void run() { applyTransform(); } }); startPreview(); }
                public void onDisconnected(CameraDevice c) { c.close(); cam = null; opening = false; }
                public void onError(CameraDevice c, int e) { c.close(); cam = null; opening = false; }
            }, bg);
        } catch (Exception e) {
            opening = false;
            Toast.makeText(this, getString(R.string.err_camera, String.valueOf(e)), Toast.LENGTH_LONG).show();
        }
    }

    void startPreview() {
        try {
            SurfaceTexture st = tv.getSurfaceTexture();
            st.setDefaultBufferSize(prevSize.getWidth(), prevSize.getHeight());
            final Surface ps = new Surface(st);
            reader = ImageReader.newInstance(jpegSize.getWidth(), jpegSize.getHeight(), ImageFormat.JPEG, 2);
            reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                public void onImageAvailable(ImageReader r) { saveImage(r); }
            }, bg);
            cam.createCaptureSession(Arrays.asList(ps, reader.getSurface()), new CameraCaptureSession.StateCallback() {
                public void onConfigured(CameraCaptureSession s) {
                    sess = s;
                    try {
                        prevB = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        prevB.addTarget(ps);
                        applyRepeating();
                    } catch (Exception e) { toast(getString(R.string.err_preview, String.valueOf(e))); }
                }
                public void onConfigureFailed(CameraCaptureSession s) { toast(getString(R.string.err_session)); }
            }, bg);
        } catch (Exception e) { toast(getString(R.string.err_preview, String.valueOf(e))); }
    }

    void applyRepeating() {
        if (sess == null || prevB == null) return;
        try {
            prevB.set(CaptureRequest.CONTROL_AF_MODE, hasAF ? CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE : CaptureRequest.CONTROL_AF_MODE_AUTO);
            prevB.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
            prevB.set(CaptureRequest.FLASH_MODE, torch ? CaptureRequest.FLASH_MODE_TORCH : CaptureRequest.FLASH_MODE_OFF);
            prevB.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
            sess.setRepeatingRequest(prevB.build(), capCb, bg);
        } catch (Exception e) { }
    }

    final CameraCaptureSession.CaptureCallback capCb = new CameraCaptureSession.CaptureCallback() {
        public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest r, TotalCaptureResult res) {
            if (!waitLock) return;
            Integer af = res.get(CaptureResult.CONTROL_AF_STATE);
            boolean locked = af == null || af == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED
                || af == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED;
            if (locked || System.currentTimeMillis() - waitSince > 2000) { waitLock = false; runStill(); }
        }
    };

    void closeCamera() {
        try { if (sess != null) sess.close(); } catch (Exception e) { }
        try { if (cam != null) cam.close(); } catch (Exception e) { }
        try { if (reader != null) reader.close(); } catch (Exception e) { }
        sess = null; cam = null; reader = null; busy = false; waitLock = false;
    }

    void toast(final String s) { ui.post(new Runnable() { public void run() { Toast.makeText(ScanActivity.this, s, Toast.LENGTH_LONG).show(); } }); }

    // ---------------------------------------------------------------- Aufnahme

    void capture() {
        if (busy || paused || stopped || sess == null || cam == null) return;
        busy = true;
        shotHash = curHash;
        pendingCover = coverNext;
        pendingFile = pendingCover ? new File(book.dir, "cover.jpg") : new File(book.dir, book.nextName());
        if (!hasAF) { runStill(); return; }
        try {
            prevB.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START);
            waitLock = true; waitSince = System.currentTimeMillis();
            sess.capture(prevB.build(), capCb, bg);
            prevB.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
            bg.postDelayed(new Runnable() { public void run() { if (waitLock) { waitLock = false; runStill(); } } }, 2500);
        } catch (Exception e) { waitLock = false; runStill(); }
    }

    int jpegOrientation() {
        int deg = getWindowManager().getDefaultDisplay().getRotation() * 90;
        return (sensorOri - deg + 360) % 360;
    }

    void runStill() {
        try {
            CaptureRequest.Builder sb = cam.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            sb.addTarget(reader.getSurface());
            sb.set(CaptureRequest.CONTROL_AF_MODE, hasAF ? CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE : CaptureRequest.CONTROL_AF_MODE_AUTO);
            sb.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
            sb.set(CaptureRequest.FLASH_MODE, torch ? CaptureRequest.FLASH_MODE_TORCH : CaptureRequest.FLASH_MODE_OFF);
            sb.set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation());
            sb.set(CaptureRequest.JPEG_QUALITY, (byte) 95);
            sess.capture(sb.build(), new CameraCaptureSession.CaptureCallback() {
                public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest r, TotalCaptureResult res) { unlockFocus(); }
                public void onCaptureFailed(CameraCaptureSession s, CaptureRequest r, CaptureFailure f) { busy = false; toast(getString(R.string.err_capture_failed)); }
            }, bg);
        } catch (Exception e) { busy = false; toast(getString(R.string.err_capture, String.valueOf(e))); }
    }

    void unlockFocus() {
        try {
            prevB.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_CANCEL);
            sess.capture(prevB.build(), null, bg);
            applyRepeating();
        } catch (Exception e) { }
    }

    void saveImage(ImageReader r) {
        Image img = null;
        try {
            img = r.acquireLatestImage();
            if (img == null) return;
            ByteBuffer buf = img.getPlanes()[0].getBuffer();
            byte[] bytes = new byte[buf.remaining()];
            buf.get(bytes);
            File target = pendingFile;
            FileOutputStream o = new FileOutputStream(target);
            try { o.write(bytes); } finally { o.close(); }
            final boolean cover = pendingCover;
            final File saved = target;
            ui.post(new Runnable() { public void run() {
                if (cover) { book.cover = "cover.jpg"; coverNext = false; }
                else {
                    Book.Page pg = new Book.Page();
                    pg.file = saved.getName(); pg.type = Book.TYPES[typeIdx]; pg.mode = book.spread ? "spread" : "single";
                    book.pages.add(pg);
                    if (typeIdx != 0) typeIdx = 0;   // Sondertyp gilt nur für diese eine Seite
                }
                book.save();
                lastHash = shotHash;
                moved = false;
                stillMs = 0;
                busy = false;
                vibrateSaved();
                updateUi();
                refreshThumbs();
            } });
        } catch (Exception e) { busy = false; toast(getString(R.string.err_saving, String.valueOf(e))); }
        finally { if (img != null) img.close(); }
    }

    /** Ein Impuls, wenn das Foto gespeichert ist. */
    void vibrateSaved() { buzz(new long[]{0, 70}); }

    /** Vibration mit Alarm-Verwendung, damit die Systemeinstellung «Berührungsfeedback» sie nicht verschluckt. */
    boolean buzz(long[] pattern) {
        boolean ok = false;
        try {
            Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return false;
            AudioAttributes aa = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
            try {   // neuer Weg (Android 8+) per Reflection, da das Build-SDK älter ist
                Class<?> ve = Class.forName("android.os.VibrationEffect");
                Object eff = ve.getMethod("createWaveform", long[].class, int.class).invoke(null, pattern, -1);
                v.getClass().getMethod("vibrate", ve, AudioAttributes.class).invoke(v, eff, aa);
                ok = true;
            } catch (Throwable t) { }
            if (!ok) { v.vibrate(pattern, -1, aa); ok = true; }
        } catch (Throwable e) { }
        return ok;
    }

    // ---------------------------------------------------------------- Prüfungen im Livebild

    final Runnable tick = new Runnable() {
        public void run() {
            try { analyze(); } catch (Exception e) { }
            ui.postDelayed(this, 250);
        }
    };

    void analyze() {
        if (cam == null || sess == null || !tv.isAvailable() || busy) return;
        if (isbnMode) {
            if (isbnBusy) return;
            final Bitmap b = tv.getBitmap(800, 600);
            if (b == null) return;
            isbnBusy = true;
            new Thread(new Runnable() { public void run() {
                final String code = Isbn.decode(b);
                ui.post(new Runnable() { public void run() {
                    isbnBusy = false;
                    if (code != null && isbnMode) { isbnMode = false; vibrateSaved(); updateUi(); onIsbn(code); }
                } });
            } }).start();
            return;
        }
        Bitmap b = tv.getBitmap(320, 240);
        if (b == null) return;
        Quality.R r = Quality.analyze(b);
        b.recycle();
        curHash = r.hash;
        if (prevHash != null && Quality.diff(r.hash, prevHash) < 2.5f) stillMs += 250; else stillMs = 0;
        prevHash = r.hash;
        if (stillMs == 0 && prevMoved >= 0) moved = true;       // Bewegung seit der letzten Aufnahme (Umblättern)
        boolean warnOn = prefs.getBoolean("warnOn", false);
        List<String> w = new ArrayList<String>();
        if (warnOn) {
            if (r.dark) w.add(getString(R.string.warn_dark));
            if (r.finger) w.add(getString(R.string.warn_finger));
            if (r.cut) w.add(getString(R.string.warn_cut));
            if (stillMs >= 500 && r.sharp < blurThr) w.add(getString(R.string.warn_blur));
            ov.stats = getString(R.string.stats_line, (int) r.sharp, (int) blurThr, (int) r.bright);
        } else ov.stats = "";
        ov.warn = w;
        ov.invalidate();
        // Auto-Auslöser: Bild ruhig, hell genug und seit der letzten Aufnahme umgeblättert/bewegt
        if (auto && !r.dark && stillMs >= 900 && (moved || book.pages.isEmpty()) && !busy) capture();
    }

    void onIsbn(final String code) {
        book.isbn = code; book.save();
        Toast.makeText(this, getString(R.string.isbn_read, code), Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() { public void run() {
            final Isbn.Meta m = Isbn.lookup(code);
            if (m.title.length() > 0) {
                book.title = m.title; book.author = m.author;
                if (m.language.length() > 0) book.language = m.language;
                book.coverUrl = m.coverUrl;
                if (book.cover.length() == 0 && m.coverUrl.length() > 0
                    && Isbn.downloadCover(m.coverUrl, new File(book.dir, "cover_online.jpg"))) book.cover = "cover_online.jpg";
                book.save();
            }
            ui.post(new Runnable() { public void run() {
                if (m.title.length() == 0) Toast.makeText(ScanActivity.this, R.string.no_online_data, Toast.LENGTH_LONG).show();
                BookDialog.show(ScanActivity.this, book, false, new Runnable() { public void run() { updateUi(); } });
            } });
        } }).start();
    }
}
