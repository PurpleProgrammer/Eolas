package ch.homebrew.eolas;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.view.View;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.TextView;
import java.util.HashMap;
import java.util.Map;

/**
 * Zentrale Design-Tokens (Celtic Editorial / Digital Scriptorium, je Hell und Dunkel).
 * Die Farbwerte stehen in res/values/eolas_colors.xml (generiert aus design/themes.json);
 * hier werden sie nur nach Rolle abgefragt. Keine Farbwerte direkt in den Bildschirmen.
 */
final class Design {
    /** Gespeicherte Auswahl: Familie + Modus, Modus "system" folgt dem Hell/Dunkel des Geräts. */
    static final String[] CHOICES = {"celtic-system", "celtic-light", "celtic-dark",
        "scriptorium-system", "scriptorium-light", "scriptorium-dark"};
    static final String DEFAULT = "celtic-system";

    enum Kind { PRIMARY, SECONDARY, TONAL, DANGER }

    static boolean celtic = true, dark = false;
    static String prefix = "cl";
    static final Map<String, Integer> cache = new HashMap<String, Integer>();
    static Context app;

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("design", Context.MODE_PRIVATE); }

    static String choice(Context c) { return prefs(c).getString("theme", DEFAULT); }

    /** Vor setContentView aufrufen. Setzt das Android-Theme (Dialoge, Eingabefelder, Systemleisten). */
    static void apply(Activity a) {
        String ch = choice(a);
        celtic = !ch.startsWith("scriptorium");
        if (ch.endsWith("-light")) dark = false;
        else if (ch.endsWith("-dark")) dark = true;
        else dark = (a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        prefix = (celtic ? "c" : "s") + (dark ? "d" : "l");
        app = a.getApplicationContext();
        cache.clear();
        a.setTheme(celtic ? (dark ? R.style.Eolas_CelticDark : R.style.Eolas_CelticLight)
                          : (dark ? R.style.Eolas_ScriptoriumDark : R.style.Eolas_ScriptoriumLight));
        // Helle Navigationsleiste ab Android 8.1 (Konstante direkt, weil gegen API 23 kompiliert wird).
        if (!dark && Build.VERSION.SDK_INT >= 27) {
            View d = a.getWindow().getDecorView();
            d.setSystemUiVisibility(d.getSystemUiVisibility() | 0x10);
        }
    }

    /** Farbe einer Rolle aus themes.json, z. B. "surface", "textMuted", "primaryHover". */
    static int c(String role) {
        Integer v = cache.get(role);
        if (v != null) return v;
        int id = app.getResources().getIdentifier(prefix + "_" + role, "color", app.getPackageName());
        int col = app.getResources().getColor(id, null);
        cache.put(role, col);
        return col;
    }

    static int withAlpha(int color, int alpha) { return (color & 0x00FFFFFF) | (alpha << 24); }

    static int controlRadius() { return celtic ? 6 : 8; }
    static int cardRadius() { return celtic ? 10 : 12; }

    static int brandIcon() { return celtic ? R.drawable.brand_celtic : R.drawable.brand_scriptorium; }

    /** Wortmarke und redaktionelle Überschriften: Celtic Serif, Scriptorium Sans. */
    static Typeface heading() {
        return celtic ? Typeface.create(Typeface.SERIF, Typeface.BOLD) : Typeface.create("sans-serif-medium", Typeface.NORMAL);
    }

    static Typeface label() { return Typeface.create("sans-serif-medium", Typeface.NORMAL); }

    static TextView text(Context c, CharSequence s, String role, float sp) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextColor(c(role));
        t.setTextSize(sp);
        return t;
    }

    static GradientDrawable shape(Context c, int fill, int stroke, float strokeDp, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(Util.dp(c, radiusDp));
        if (strokeDp > 0) g.setStroke(Math.max(1, Util.dp(c, strokeDp)), stroke);
        return g;
    }

    /** Fläche einer Karte/eines Panels: surface mit dezenter Trennlinie. */
    static Drawable card(Context c) { return shape(c, c("surface"), c("border"), 1, cardRadius()); }

    static final int RING = 2, GAP = 2;   // Fokusrahmen 2 dp, 2 dp Abstand

    /** Ein Zustand: Fläche um RING+GAP eingerückt, darunter der Fokusrahmen (oder nichts). */
    static Drawable layer(Context c, int fill, int stroke, float strokeDp, boolean focus) {
        int in = Util.dp(c, RING + GAP);
        Drawable body = new InsetDrawable(shape(c, fill, stroke, strokeDp, controlRadius()), in);
        Drawable ring = focus
            ? shape(c, 0, c("focus"), RING, controlRadius() + RING + GAP)
            : new ColorDrawable(0);
        return new LayerDrawable(new Drawable[]{ring, body});
    }

    /** Schaltflächen-Hintergrund mit allen Zuständen aus den Tokens. */
    static void style(Button b, Kind k) {
        Context c = b.getContext();
        int fill, hover, pressed, txt, stroke; float sw;
        switch (k) {
            case PRIMARY:
                fill = c("primary"); hover = c("primaryHover"); pressed = c("primaryPressed");
                txt = c("primaryText"); stroke = 0; sw = 0; break;
            case TONAL:
                fill = c("selection"); hover = c("surfaceAlt"); pressed = c("surfaceAlt");
                txt = c("selectionText"); stroke = c("controlBorder"); sw = 0; break;
            case DANGER:
                fill = c("errorBg"); hover = c("surfaceAlt"); pressed = c("surfaceAlt");
                txt = c("error"); stroke = c("error"); sw = 1; break;
            default:
                fill = c("surface"); hover = c("surfaceAlt"); pressed = c("selection");
                txt = c("text"); stroke = c("controlBorder"); sw = 1;
        }
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{-android.R.attr.state_enabled}, layer(c, c("surfaceAlt"), c("border"), 1, false));
        s.addState(new int[]{android.R.attr.state_pressed}, layer(c, pressed, stroke, sw, false));
        s.addState(new int[]{android.R.attr.state_focused}, layer(c, fill, stroke, sw, true));
        s.addState(new int[]{android.R.attr.state_hovered}, layer(c, hover, stroke, sw, false));
        s.addState(new int[]{}, layer(c, fill, stroke, sw, false));
        b.setBackground(s);
        b.setTextColor(new ColorStateList(
            new int[][]{{-android.R.attr.state_enabled}, {android.R.attr.state_pressed}, {}},
            new int[]{c("textMuted"), k == Kind.SECONDARY ? c("selectionText") : txt, txt}));
        b.setTypeface(label());
        b.setStateListAnimator(null);   // keine Material-Erhebung/Schatten auf Buttons
    }

    /** Rahmenlose Symbol-Schaltfläche: Fläche nur bei Hover/Druck, Fokusring wie bei Buttons. */
    static void styleIcon(ImageButton b) {
        Context c = b.getContext();
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, layer(c, c("selection"), 0, 0, false));
        s.addState(new int[]{android.R.attr.state_focused}, layer(c, 0, 0, 0, true));
        s.addState(new int[]{android.R.attr.state_hovered}, layer(c, c("surfaceAlt"), 0, 0, false));
        s.addState(new int[]{}, new ColorDrawable(0));
        b.setBackground(s);
        int pad = Util.dp(c, 12);
        b.setPadding(pad, pad, pad, pad);
        b.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
    }

    /** Zahnrad als Vektor in textSecondary (kein Emoji, damit es in allen Themes gleich aussieht). */
    static class Gear extends Drawable {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final int size;
        Gear(Context c) { p.setColor(c("textSecondary")); size = Util.dp(c, 24); }
        public void draw(Canvas cv) {
            Rect b = getBounds();
            float cx = b.exactCenterX(), cy = b.exactCenterY(), r = Math.min(b.width(), b.height()) / 2f;
            float ro = r, ri = r * 0.74f;
            Path path = new Path();
            int teeth = 8;
            for (int i = 0; i < teeth * 4; i++) {
                // Zahn: zwei Punkte aussen, zwei innen, abwechselnd
                double a = Math.PI * 2 * i / (teeth * 4) - Math.PI / (teeth * 4);
                float rr = (i % 4 == 1 || i % 4 == 2) ? ro : ri;
                float x = cx + (float) (Math.cos(a) * rr), y = cy + (float) (Math.sin(a) * rr);
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            path.close();
            path.addCircle(cx, cy, r * 0.32f, Path.Direction.CCW);
            path.setFillType(Path.FillType.EVEN_ODD);
            cv.drawPath(path, p);
        }
        public int getIntrinsicWidth() { return size; }
        public int getIntrinsicHeight() { return size; }
        public void setAlpha(int a) { p.setAlpha(a); }
        public void setColorFilter(ColorFilter f) { p.setColorFilter(f); }
        public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Auswahl Familie + Modus; speichert und baut den Bildschirm neu auf. */
    static void chooser(final Activity a) {
        final String[] labels = a.getResources().getStringArray(R.array.design_items);
        int cur = 0;
        for (int i = 0; i < CHOICES.length; i++) if (CHOICES[i].equals(choice(a))) cur = i;
        new AlertDialog.Builder(a).setTitle(R.string.design_title)
            .setSingleChoiceItems(labels, cur, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) {
                    prefs(a).edit().putString("theme", CHOICES[w]).apply();
                    d.dismiss();
                    a.recreate();
                }
            }).setNegativeButton(R.string.close_btn, null).show();
    }
}
