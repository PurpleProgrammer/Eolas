package ch.homebrew.eolas;

import android.graphics.Bitmap;

/** Schnelle Bildprüfungen am Vorschaubild (Schärfe, Licht, Finger, abgeschnittener Rand, Stillstand, Duplikat). */
class Quality {
    static class R {
        float bright, sharp;
        boolean dark, finger, cut;
        int[] hash;
    }

    static int median(int[] hist, int total) {
        int acc = 0;
        for (int i = 0; i < 256; i++) { acc += hist[i]; if (acc * 2 >= total) return i; }
        return 128;
    }

    static R analyze(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int[] px = new int[w * h];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        int[] g = new int[w * h];
        long sum = 0;
        int band = Math.max(3, (int) (w * 0.012f));

        // Hintergrundfarbe = Median des Bildrands (Tisch). Alles, was davon abweicht, ist «Objekt» (Buch, Finger).
        int[] hr = new int[256], hg = new int[256], hb = new int[256];
        int nRing = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = px[y * w + x];
                int r = (c >> 16) & 255, gg = (c >> 8) & 255, b = c & 255;
                g[y * w + x] = (r * 77 + gg * 150 + b * 29) >> 8;
                sum += g[y * w + x];
                if (x < band || x >= w - band || y < band || y >= h - band) { hr[r]++; hg[gg]++; hb[b]++; nRing++; }
            }
        }
        int bgR = median(hr, nRing), bgG = median(hg, nRing), bgB = median(hb, nRing);

        R res = new R();
        float mean = sum / (float) (w * h);
        res.bright = mean;
        res.dark = mean < 70;

        // Finger: hautfarbene Pixel am Rand, die sich zugleich vom Hintergrund abheben
        int skinL = 0, skinR = 0, skinB = 0, nL = 0, nR = 0, nB = 0;
        int bx = (int) (w * 0.12f), by = (int) (h * 0.85f);
        int[] objSide = new int[4];   // links, rechts, oben, unten: Objektpixel im Randstreifen
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = px[y * w + x];
                int r = (c >> 16) & 255, gg = (c >> 8) & 255, b = c & 255;
                int d = Math.abs(r - bgR) + Math.abs(gg - bgG) + Math.abs(b - bgB);
                boolean obj = d > 80;
                if (x < band && obj) objSide[0]++;
                if (x >= w - band && obj) objSide[1]++;
                if (y < band && obj) objSide[2]++;
                if (y >= h - band && obj) objSide[3]++;
                boolean skin = obj && r > 95 && gg > 40 && b > 20 && gg < 200 && r > gg && r > b
                    && (r - gg) > 18 && (Math.max(r, Math.max(gg, b)) - Math.min(r, Math.min(gg, b))) > 20;
                if (x < bx) { nL++; if (skin) skinL++; }
                if (x >= w - bx) { nR++; if (skin) skinR++; }
                if (y >= by) { nB++; if (skin) skinB++; }
            }
        }
        res.finger = skinL > 0.10f * nL || skinR > 0.10f * nR || skinB > 0.10f * nB;

        // Rand abgeschnitten: das Objekt (Seite) berührt über weite Strecke den Bildrand
        res.cut = objSide[0] > 0.4f * h * band || objSide[1] > 0.4f * h * band
            || objSide[2] > 0.4f * w * band || objSide[3] > 0.4f * w * band;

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
        res.sharp = (float) (s2 / n - m * m);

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
        res.hash = hs;
        return res;
    }

    /** Mittlere absolute Differenz zweier Fingerabdrücke. */
    static float diff(int[] a, int[] b) {
        if (a == null || b == null || a.length != b.length) return 999;
        long s = 0;
        for (int i = 0; i < a.length; i++) s += Math.abs(a[i] - b[i]);
        return s / (float) a.length;
    }
}
