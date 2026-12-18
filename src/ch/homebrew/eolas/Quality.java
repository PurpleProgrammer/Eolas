package ch.homebrew.eolas;

import android.graphics.Bitmap;

/** Schnelle Bildprüfungen am Vorschaubild (Schärfe, Licht, Finger, abgeschnittener Rand, Stillstand, Duplikat). */
class Quality {
    static class R {
        float bright, sharp;
        boolean dark, finger, cut;
        int[] hash;
    }

    static R analyze(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int[] px = new int[w * h];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        int[] g = new int[w * h];
        int[] hist = new int[256];
        long sum = 0;
        int skinL = 0, skinR = 0, skinB = 0, nL = 0, nR = 0, nB = 0;
        int bx = (int) (w * 0.12f), by = (int) (h * 0.85f);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = px[y * w + x];
                int r = (c >> 16) & 255, gg = (c >> 8) & 255, b = c & 255;
                int v = (r * 77 + gg * 150 + b * 29) >> 8;
                g[y * w + x] = v; hist[v]++; sum += v;
                boolean skin = r > 95 && gg > 40 && b > 20 && gg < 200 && r > gg && r > b
                    && (r - gg) > 18 && (Math.max(r, Math.max(gg, b)) - Math.min(r, Math.min(gg, b))) > 20;
                if (x < bx) { nL++; if (skin) skinL++; }
                if (x >= w - bx) { nR++; if (skin) skinR++; }
                if (y >= by) { nB++; if (skin) skinB++; }
            }
        }
        R r = new R();
        float mean = sum / (float) (w * h);
        r.bright = mean;
        r.dark = mean < 70;
        r.finger = skinL > 0.10f * nL || skinR > 0.10f * nR || skinB > 0.10f * nB;

        // Schärfe: Varianz des Laplace-Filters
        double s = 0, s2 = 0; int n = 0;
        for (int y = 1; y < h - 1; y++) {
            for (int x = 1; x < w - 1; x++) {
                int i = y * w + x;
                int l = 4 * g[i] - g[i - 1] - g[i + 1] - g[i - w] - g[i + w];
                s += l; s2 += (double) l * l; n++;
            }
        }
        double m = s / n;
        r.sharp = (float) (s2 / n - m * m);

        // Papier (hell) gegen Hintergrund (dunkel) per Otsu; berührt Papier den Bildrand?
        int total = w * h; long sumAll = 0;
        for (int i = 0; i < 256; i++) sumAll += (long) i * hist[i];
        long sumB = 0; int wB = 0; double best = -1; int thr = 128;
        for (int t = 0; t < 256; t++) {
            wB += hist[t]; if (wB == 0) continue;
            int wF = total - wB; if (wF == 0) break;
            sumB += (long) t * hist[t];
            double mB = sumB / (double) wB, mF = (sumAll - sumB) / (double) wF;
            double v = (double) wB * wF * (mB - mF) * (mB - mF);
            if (v > best) { best = v; thr = t; }
        }
        long lowSum = 0, highSum = 0; int lowN = 0, highN = 0;
        for (int i = 0; i < w * h; i++) { if (g[i] <= thr) { lowSum += g[i]; lowN++; } else { highSum += g[i]; highN++; } }
        double sep = (lowN > 0 && highN > 0) ? (highSum / (double) highN - lowSum / (double) lowN) : 0;
        if (sep < 20) {
            r.cut = mean > 110;   // alles hell: Seite füllt das ganze Bild
        } else {
            int band = Math.max(3, (int) (w * 0.012f));
            int cl = 0, cr = 0, ct = 0, cb = 0;
            for (int y = 0; y < h; y++) for (int x = 0; x < band; x++) {
                if (g[y * w + x] > thr) cl++;
                if (g[y * w + (w - 1 - x)] > thr) cr++;
            }
            for (int x = 0; x < w; x++) for (int y = 0; y < band; y++) {
                if (g[y * w + x] > thr) ct++;
                if (g[(h - 1 - y) * w + x] > thr) cb++;
            }
            float fl = cl / (float) (h * band), fr = cr / (float) (h * band);
            float ft = ct / (float) (w * band), fb = cb / (float) (w * band);
            r.cut = fl > 0.5f || fr > 0.5f || ft > 0.5f || fb > 0.5f;
        }

        // 32x24-Fingerabdruck (Helligkeit je Block, ohne Gesamthelligkeit)
        int hw = 32, hh = 24;
        int[] hs = new int[hw * hh];
        long hm = 0;
        for (int by2 = 0; by2 < hh; by2++) for (int bx2 = 0; bx2 < hw; bx2++) {
            int x0 = bx2 * w / hw, x1 = (bx2 + 1) * w / hw, y0 = by2 * h / hh, y1 = (by2 + 1) * h / hh;
            long a = 0; int c = 0;
            for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) { a += g[y * w + x]; c++; }
            int v = c > 0 ? (int) (a / c) : 0;
            hs[by2 * hw + bx2] = v; hm += v;
        }
        int avg = (int) (hm / hs.length);
        for (int i = 0; i < hs.length; i++) hs[i] -= avg;
        r.hash = hs;
        return r;
    }

    /** Mittlere absolute Differenz zweier Fingerabdrücke. */
    static float diff(int[] a, int[] b) {
        if (a == null || b == null || a.length != b.length) return 999;
        long s = 0;
        for (int i = 0; i < a.length; i++) s += Math.abs(a[i] - b[i]);
        return s / (float) a.length;
    }
}
