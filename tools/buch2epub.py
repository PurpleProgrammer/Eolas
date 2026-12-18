#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
buch2epub – Ordner mit Fotos/Scans eines Buchs  ->  EPUB

Aufruf:   python buch2epub.py ORDNER [--titel "..."] [--autor "..."] [--sprache eng]
Hochformat-Bilder gelten als Einzelseite, Querformat-Bilder als Doppelseite.
Ein Bild, dessen Dateiname mit "cover" beginnt, wird zum Umschlag.
"""
import argparse, csv, difflib, html, os, re, shutil, statistics, subprocess, sys, tempfile, uuid, zipfile, datetime
import numpy as np
import cv2
from PIL import Image, ImageOps

try:
    from spellchecker import SpellChecker
except Exception:
    SpellChecker = None

IMG_EXT = ('.jpg', '.jpeg', '.png', '.tif', '.tiff', '.bmp', '.webp')
SPELL_LANG = {'eng': 'en', 'deu': 'de', 'fra': 'fr', 'ita': 'it', 'spa': 'es', 'por': 'pt', 'nld': 'nl'}
SMALL = {'of', 'the', 'and', 'a', 'an', 'in', 'on', 'to', 'for', 'at', 'by', 'with', 'or', 'der', 'die', 'das', 'und', 'von', 'im', 'in', 'am', 'zu', 'de', 'la', 'le', 'et'}


UI = 'en'      # Sprache der Meldungen: 'en' (Standard) oder 'de' (--ui de)


def tr(de, en):
    return de if UI == 'de' else en


def log(*a):
    print(*a, flush=True)


# ---------------------------------------------------------------- Bilder laden
def load_gray(path):
    im = ImageOps.exif_transpose(Image.open(path)).convert('L')
    return np.array(im)


def load_rgb(path):
    return ImageOps.exif_transpose(Image.open(path)).convert('RGB')


# ---------------------------------------------------------------- Bildaufbereitung
def flatten(g):
    """Ungleichmaessiges Licht und Schatten ausgleichen."""
    bg = cv2.medianBlur(cv2.resize(g, None, fx=.125, fy=.125), 31)
    bg = cv2.resize(bg, (g.shape[1], g.shape[0]), interpolation=cv2.INTER_CUBIC)
    return cv2.divide(g, bg, scale=255)


def _band_angle(bw, y0, y1):
    band = bw[y0:y1]
    best = (0, -1)
    for a in np.arange(-8, 8.01, .25):
        M = cv2.getRotationMatrix2D((band.shape[1] / 2, band.shape[0] / 2), a, 1)
        r = cv2.warpAffine(band, M, (band.shape[1], band.shape[0]))
        sc = np.var(r.sum(axis=1))
        if sc > best[1]:
            best = (a, sc)
    return best


def straighten(n):
    """Schraeglage (auch faecherfoermig) ausgleichen."""
    s = .25
    small = cv2.resize(n, None, fx=s, fy=s)
    bw = (small < 170).astype(np.uint8)
    rows = np.where(bw.sum(axis=1) > bw.shape[1] * 0.04)[0]
    if len(rows) < 40:
        return n
    top, bot = rows.min(), rows.max()
    nb = 8
    step = (bot - top) // nb
    if step < 8:
        return n
    ang, yc = [], []
    for k in range(nb):
        y0 = top + k * step
        a, _ = _band_angle(bw, y0, y0 + step)
        ang.append(a); yc.append(y0 + step / 2)
    ang = np.array(ang); yc = np.array(yc)
    coef = np.polyfit(yc, ang, 1)
    res = ang - np.polyval(coef, yc)
    keep = np.abs(res) <= max(1.0, 2 * np.std(res))
    if keep.sum() >= 3:
        coef = np.polyfit(yc[keep], ang[keep], 1)
    H, W = n.shape
    ys, xs = np.mgrid[0:H, 0:W].astype(np.float32)
    a = np.deg2rad(np.polyval(coef, ys * s))
    mapy = ys + np.tan(a) * (xs - W / 2)
    return cv2.remap(n, xs, mapy.astype(np.float32), cv2.INTER_LINEAR, borderValue=255)


def dewarp(n, anchor):
    """Gewoelbte Textzeilen gerade ziehen. anchor: 'L' (Seite links vom Falz), 'R', 'S' (Einzelseite)."""
    s = .25
    small = cv2.resize(n, None, fx=s, fy=s, interpolation=cv2.INTER_AREA)
    bw = (small < 175).astype(np.uint8)
    h, w = bw.shape
    closed = cv2.morphologyEx(bw, cv2.MORPH_CLOSE, cv2.getStructuringElement(cv2.MORPH_RECT, (21, 1)))
    closed = cv2.dilate(closed, cv2.getStructuringElement(cv2.MORPH_RECT, (1, 3)))
    num, lab, st, _ = cv2.connectedComponentsWithStats(closed)
    lines = []
    for k in range(1, num):
        x, y, ww, hh, _a = st[k]
        if ww < 0.35 * w or hh > 40:
            continue
        m = (lab == k) & (bw > 0)
        xx, ys_ = [], []
        for c in range(x, x + ww):
            r = np.where(m[:, c])[0]
            if len(r) >= 2:
                xx.append(c); ys_.append(np.median(r))
        if len(xx) < 0.3 * w:
            continue
        xx = np.array(xx, float); ys_ = np.array(ys_)
        deg = 3 if (xx.max() - xx.min()) > 0.6 * w else 2
        co = np.polyfit(xx, ys_, deg)
        res = ys_ - np.polyval(co, xx)
        keep = np.abs(res) < 3 * max(1, np.std(res))
        co = np.polyfit(xx[keep], ys_[keep], deg)
        lines.append((np.polyval(co, xx.mean()), co, xx.min(), xx.max()))
    if len(lines) < 5:
        return n
    lines.sort(key=lambda t: t[0])
    X = np.arange(w, dtype=float)
    src, tgt = [], []
    for yc, co, x0, x1 in lines:
        frac = {'L': 0.15, 'R': 0.85, 'S': 0.5}[anchor]
        tgt.append(np.polyval(co, x0 + frac * (x1 - x0)))
        xe = np.clip(X, x0 - 0.1 * w, x1 + 0.1 * w)
        src.append(np.polyval(co, xe))
    src = np.array(src); tgt = np.array(tgt)
    o = np.argsort(tgt); src = src[o]; tgt = tgt[o]
    H, W = n.shape
    mapy = np.zeros((h, w), np.float32)
    yy = np.arange(h, dtype=float)
    for c in range(w):
        sy = np.maximum.accumulate(src[:, c])
        v = np.interp(yy, tgt, sy)
        v[yy < tgt[0]] = yy[yy < tgt[0]] + (sy[0] - tgt[0])
        v[yy > tgt[-1]] = yy[yy > tgt[-1]] + (sy[-1] - tgt[-1])
        mapy[:, c] = v
    mapy = cv2.resize(mapy, (W, H), interpolation=cv2.INTER_CUBIC) / s
    mapx = np.tile(np.arange(W, dtype=np.float32), (H, 1))
    return cv2.remap(n, mapx, mapy.astype(np.float32), cv2.INTER_CUBIC, borderValue=255)


def split_spread(g):
    H, W = g.shape
    band = g[int(H * .25):int(H * .7), :].astype(np.float32)
    prof = cv2.GaussianBlur(band.mean(axis=0).reshape(1, -1), (0, 0), sigmaX=12).ravel()
    lo, hi = int(W * .35), int(W * .65)
    x = lo + int(np.argmin(prof[lo:hi])) - int(.03 * W)
    left = g[int(H * .03):int(H * .97), int(W * .02):x + int(.005 * W)]
    right = g[int(H * .03):int(H * .97), x - int(.005 * W):int(W * .98)]
    return left, right


def drop_border_ink(ink, margin=0.01):
    """Tinte, die den Bildrand beruehrt (Finger, Falzschatten, Tischkante), entfernen.
    Die Finger liegen beim Scannen immer auf dem leeren Rand, nie auf dem Bild."""
    H, W = ink.shape
    joined = cv2.morphologyEx(ink, cv2.MORPH_CLOSE, np.ones((5, 5), np.uint8))
    num, lab, st, _ = cv2.connectedComponentsWithStats(joined)
    mx, my = int(margin * W) + 1, int(margin * H) + 1
    bad = [c for c in range(1, num) if st[c, 0] <= mx or st[c, 1] <= my
           or st[c, 0] + st[c, 2] >= W - mx or st[c, 1] + st[c, 3] >= H - my]
    if bad:
        ink = ink.copy(); ink[np.isin(lab, bad)] = 0
    return ink


def tight_crop(rgb):
    """Illustrationsseite eng auf die Zeichnung zuschneiden: Tisch, Buchrand, Falz und Finger fallen weg
    (die Finger liegen beim Scannen immer auf dem leeren Rand, nie auf dem Bild)."""
    a = np.array(rgb)
    s = 1000.0 / max(a.shape[:2])
    sm = cv2.resize(a, None, fx=s, fy=s, interpolation=cv2.INTER_AREA)
    H, W = sm.shape[:2]
    g = cv2.cvtColor(sm, cv2.COLOR_RGB2GRAY)
    bg = cv2.medianBlur(g, 31)
    hsv = cv2.cvtColor(sm, cv2.COLOR_RGB2HSV)
    skin = ((hsv[..., 0] < 25) | (hsv[..., 0] > 172)) & (hsv[..., 1] > 70) & (hsv[..., 2] > 60)   # Haut und Holz
    skin = cv2.dilate(skin.astype(np.uint8), np.ones((9, 9), np.uint8)) > 0
    paper_v = np.percentile(bg, 90)
    ink = ((g.astype(int) < bg.astype(int) - 35) & ~skin & (bg > 0.45 * paper_v)).astype(np.uint8)
    d = max(5, int(0.02 * max(H, W)))
    blob = cv2.dilate(ink, cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (d, d)))
    num, lab, st, _ = cv2.connectedComponentsWithStats(blob)
    mx, my = int(0.03 * W), int(0.03 * H)
    cand = []
    for c in range(1, num):
        x, y, w, h, _a = st[c]
        if x <= mx or y <= my or x + w >= W - mx or y + h >= H - my:
            continue                              # Finger, Tisch, Buchrand
        if max(w, h) > 10 * max(1, min(w, h)):
            continue                              # Seitenkante, Falz
        n = int(ink[lab == c].sum())
        cand.append((n, x, y, w, h))
    if not cand:
        return rgb
    best = max(cand)
    x0, y0, x1, y1 = best[1], best[2], best[1] + best[3], best[2] + best[4]
    gap = 0.06 * max(H, W)                       # nur Teile, die nahe bei der Hauptzeichnung liegen (Beschriftungen)
    rest = [c for c in cand if c is not best and c[0] >= 0.03 * best[0]]
    grew = True
    while grew:
        grew = False
        for c in list(rest):
            n, x, y, w, h = c
            if x < x1 + gap and x + w > x0 - gap and y < y1 + gap and y + h > y0 - gap:
                x0, y0, x1, y1 = min(x0, x), min(y0, y), max(x1, x + w), max(y1, y + h)
                rest.remove(c); grew = True
    m = 0.03 * max(x1 - x0, y1 - y0)
    x0, y0 = max(0, int(x0 - m)), max(0, int(y0 - m))
    x1, y1 = min(W, int(x1 + m)), min(H, int(y1 + m))
    # Ragt am Rand noch eine Fingerkuppe hinein: diesen Rand einziehen (je Seite hoechstens ein Viertel)
    lim = dict(l=x0 + (x1 - x0) // 4, r=x1 - (x1 - x0) // 4, t=y0 + (y1 - y0) // 4, b=y1 - (y1 - y0) // 4)
    for _ in range(200):
        if x1 - x0 < 20 or y1 - y0 < 20:
            break
        sx, sy = max(2, (x1 - x0) // 50), max(2, (y1 - y0) // 50)
        strips = {'l': (slice(y0, y1), slice(x0, x0 + sx)), 'r': (slice(y0, y1), slice(x1 - sx, x1)),
                  't': (slice(y0, y0 + sy), slice(x0, x1)), 'b': (slice(y1 - sy, y1), slice(x0, x1))}
        # nur einziehen, wo Haut ist und keine Zeichnung (Inhalt wird nie abgeschnitten)
        edges = {k: skin[v].mean() for k, v in strips.items() if ink[v].mean() < 0.004}
        edges = {k: v for k, v in edges.items() if v >= 0.15 and
                 {'l': x0 < lim['l'], 'r': x1 > lim['r'], 't': y0 < lim['t'], 'b': y1 > lim['b']}[k]}
        if not edges:
            break
        side = max(edges, key=edges.get)
        if side == 'l': x0 += sx
        elif side == 'r': x1 -= sx
        elif side == 't': y0 += sy
        else: y1 -= sy
    box = (int(x0 / s), int(y0 / s), int(x1 / s), int(y1 / s))
    return rgb.crop(box)


def illustration_bytes(path):
    import io
    im = load_rgb(path)
    try:
        im = tight_crop(im)
    except Exception as e:
        log(tr('   Hinweis: Zuschneiden der Illustration fehlgeschlagen:', '   Note: cropping the illustration failed:'), os.path.basename(path), '-', e)
    im.thumbnail((1600, 2000), Image.LANCZOS)
    buf = io.BytesIO(); im.save(buf, 'JPEG', quality=86)
    return buf.getvalue()


def prepare_pages(files, clean_scans, types=None):
    """Liefert Liste (Name, Bild, Typ, Bildbytes) in Lesereihenfolge."""
    out = []
    types = types or {}
    for f in files:
        base = os.path.basename(f)
        typ = types.get(base, 'text')
        if typ == 'blank':
            continue
        if typ == 'illustration':
            out.append((base, None, typ, illustration_bytes(f)))
            continue
        g = load_gray(f)
        H, W = g.shape
        parts = []
        if W > 1.15 * H:
            l, r = split_spread(g)
            parts = [(base + ' (links)', l, 'L'), (base + ' (rechts)', r, 'R')]
        else:
            parts = [(base, g, 'S')]
        for name, img, anchor in parts:
            n = flatten(img)
            if not clean_scans:
                try:
                    n = dewarp(straighten(n), anchor)
                except Exception as e:
                    log(tr('   Hinweis: Entzerren fehlgeschlagen bei', '   Note: straightening failed for'), name, '-', e)
            out.append((name, n, typ, None))
    return out


# ---------------------------------------------------------------- OCR
def find_tesseract():
    t = shutil.which('tesseract')
    if t:
        return t
    for p in (r'C:\Program Files\Tesseract-OCR\tesseract.exe',
              r'C:\Program Files (x86)\Tesseract-OCR\tesseract.exe',
              os.path.expandvars(r'%LOCALAPPDATA%\Programs\Tesseract-OCR\tesseract.exe')):
        if os.path.exists(p):
            return p
    sys.exit(tr('Tesseract wurde nicht gefunden. Installation: winget install -e --id UB-Mannheim.TesseractOCR', 'Tesseract not found. Install it with: winget install -e --id UB-Mannheim.TesseractOCR'))


def ocr_lines(img, tess, lang, tmp):
    png = os.path.join(tmp, 'seite.png')
    ok, buf = cv2.imencode('.png', img)
    buf.tofile(png)
    base = os.path.join(tmp, 'seite')
    flags = 0x08000000 if os.name == 'nt' else 0
    subprocess.run([tess, png, base, '-l', lang, '--psm', '4', 'tsv'], check=True,
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, creationflags=flags)
    rows = list(csv.DictReader(open(base + '.tsv', encoding='utf8'), delimiter='\t', quoting=csv.QUOTE_NONE))
    rows = [r for r in rows if r['level'] == '5' and r['text'].strip()]
    mark_italic(img, rows)
    groups = {}
    for r in rows:
        groups.setdefault((r['block_num'], r['par_num'], r['line_num']), []).append(r)
    out = []
    for ws in groups.values():
        ws.sort(key=lambda r: int(r['left']))
        smooth_italic(ws)
        out.append(dict(
            text=italic_text(ws),
            left=min(int(w['left']) for w in ws),
            right=max(int(w['left']) + int(w['width']) for w in ws),
            top=min(int(w['top']) for w in ws),
            bottom=max(int(w['top']) + int(w['height']) for w in ws),
            h=statistics.median(int(w['height']) for w in ws),
            conf=sum(float(w['conf']) for w in ws) / len(ws),
            words=[(int(w['left']), int(w['top']), int(w['width']), int(w['height']), float(w['conf'])) for w in ws]))
    out.sort(key=lambda l: l['top'])
    return out


# ---------------------------------------------------------------- Kursivschrift
# Tesseract (LSTM) meldet keine Schriftlage. Darum wird die Neigung jedes Worts selbst gemessen:
# die Tintenpixel werden schrittweise geschert, die Scherung mit den schaerfsten senkrechten
# Strichen ist die Neigung. Normale Schrift steht bei etwa 0 Grad, Kursivschrift bei 12-20 Grad.
# Kursive Woerter werden im Text zwischen IT0 und IT1 gesetzt und im EPUB zu <i>.
IT0, IT1 = '\ue000', '\ue001'


def word_slant(img, x, y, w, h):
    """Neigung eines Worts in Grad (positiv = nach rechts geneigt) und Punktzahl je Winkel."""
    crop = img[max(0, y):y + h, max(0, x):x + w]
    ys, xs = np.nonzero(crop < 140)
    if len(xs) < 30 or h < 6:
        return None, None
    sc = {}
    for a in range(-10, 31, 2):
        xp = np.round(xs + (ys - h) * np.tan(np.radians(a))).astype(int)
        c = np.bincount(xp - xp.min()).astype(np.float64)
        sc[a] = float((c * c).sum())
    return max(sc, key=sc.get), sc


def mark_italic(img, rows):
    """Setzt r['it'] (Kandidat kursiv) und r['itq'] (Deutlichkeit) fuer jedes Wort einer Seite."""
    meas = []
    for r in rows:
        a, sc = word_slant(img, int(r['left']), int(r['top']), int(r['width']), int(r['height']))
        meas.append((a, sc))
    upright = [a for a, _ in meas if a is not None and -8 <= a <= 8]
    base = 2 * int(round(statistics.median(upright) / 2)) if len(upright) >= 5 else 0     # Schraeglage der Aufnahme
    for r, (a, sc) in zip(rows, meas):
        r['it'] = a is not None and 9 <= a - base <= 24
        r['itq'] = sc[a] / max(1.0, sc[base]) if r['it'] else 1.0


def smooth_italic(ws):
    """Kursiv pro Zeile glaetten: ueberwiegend kursive Zeile ganz kursiv, Einzeltreffer nur wenn deutlich."""
    letters = lambda w: sum(c.isalpha() for c in w['text'])
    alpha = [c for w in ws for c in w['text'] if c.isalpha()]
    if len(alpha) >= 3 and sum(c.isupper() for c in alpha) / len(alpha) > 0.9:
        for w in ws:
            w['it'] = False          # Grossbuchstaben (Kopfzeilen, Titel) nie kursiv
        return
    tot = sum(letters(w) for w in ws) or 1
    frac = sum(letters(w) for w in ws if w['it']) / tot
    if frac >= 0.6:
        for w in ws:
            w['it'] = True
        return
    i = 0
    while i < len(ws):
        if not ws[i]['it']:
            i += 1; continue
        j = i
        while j < len(ws) and ws[j]['it']:
            j += 1
        run = ws[i:j]
        ok = (len(run) >= 2 and statistics.mean(w['itq'] for w in run) >= 1.15) or \
             (len(run) == 1 and run[0]['itq'] >= 1.35 and letters(run[0]) >= 4)
        if not ok:
            for w in run:
                w['it'] = False
        i = j


def italic_text(ws):
    out = []
    for k, w in enumerate(ws):
        t = w['text']
        if w['it'] and (k == 0 or not ws[k - 1]['it']):
            t = IT0 + t
        if w['it'] and (k == len(ws) - 1 or not ws[k + 1]['it']):
            t = t + IT1
        out.append(t)
    return ' '.join(out)


def plain(t):
    return t.replace(IT0, '').replace(IT1, '')


def tidy_marks(t):
    """Kursiv-Marken aufraeumen: leere Spannen weg, aneinanderstossende zusammenlegen, Satzzeichen ausserhalb lassen."""
    t = re.sub(IT1 + r'(\s*)' + IT0, r'\1', t)
    t = re.sub(IT0 + r'(\s*)' + IT1, r'\1', t)
    t = re.sub(IT0 + r'(\s+)', r'\1' + IT0, t)
    t = re.sub(r'(\s+)' + IT1, IT1 + r'\1', t)
    out, inside = [], False                     # Gleichgewicht sicherstellen
    for c in t:
        if c == IT0:
            if inside:
                continue
            inside = True
        elif c == IT1:
            if not inside:
                continue
            inside = False
        out.append(c)
    if inside:
        out.append(IT1)
    return ''.join(out)


def with_marks(fn, t):
    """Textfunktion (z. B. tidy) auf den Text ohne Kursiv-Marken anwenden und die Marken danach wortweise wieder setzen."""
    if IT0 not in t:
        return fn(t)
    toks, flags, inside = [], [], False
    for tok in t.split():
        f_open = IT0 in tok
        if f_open:
            inside = True
        flags.append(inside)
        if IT1 in tok:
            inside = False
        toks.append(plain(tok))
    new = fn(' '.join(toks))
    ntoks = new.split()
    key = lambda s: re.sub(r'\W', '', s.lower())
    nflags = [None] * len(ntoks)
    sm = difflib.SequenceMatcher(None, [key(x) for x in toks], [key(x) for x in ntoks], autojunk=False)
    for tag, i1, i2, j1, j2 in sm.get_opcodes():
        for j in range(j1, j2):
            if tag == 'equal':
                nflags[j] = flags[i1 + j - j1]
            elif i2 > i1:
                nflags[j] = all(flags[i1:i2]) if (j - j1) else flags[i1]
    for j in range(len(ntoks)):                 # eingefuegte Woerter erben vom Nachbarn
        if nflags[j] is None:
            nflags[j] = nflags[j - 1] if j and nflags[j - 1] is not None else False
    out = []
    for j, tok in enumerate(ntoks):
        if nflags[j] and (j == 0 or not nflags[j - 1]):
            tok = IT0 + tok
        if nflags[j] and (j == len(ntoks) - 1 or not nflags[j + 1]):
            tok = tok + IT1
        out.append(tok)
    return tidy_marks(' '.join(out))


def html_inline(t):
    """Text mit Kursiv-Marken -> XHTML."""
    t = tidy_marks(t)
    return html.escape(t, quote=False).replace(IT0, '<i>').replace(IT1, '</i>')


# ---------------------------------------------------------------- Illustrationen auf Textseiten
def find_figures(img, lines):
    """Zeichnungen und Schmuckzeichen auf einer Textseite finden.
    Liefert Liste dict(kind='img'|'orn', top, bottom, data=JPEG) und entfernt OCR-Zeilen, die in einer Zeichnung liegen."""
    import io
    H, W = img.shape
    mh = statistics.median([l['h'] for l in lines]) if lines else max(12, H // 60)
    ink = drop_border_ink((img < 150).astype(np.uint8))      # Finger und Schatten am Rand nie ins Bild
    for l in lines:                              # sicher erkannter Text ist keine Zeichnung
        for x, y, w, h, conf in l.get('words', []):
            if conf >= 70:
                ink[max(0, y - 3):y + h + 3, max(0, x - 3):x + w + 3] = 0
    k = max(3, int(mh * 0.8))
    blob = cv2.dilate(ink, cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (k, k)))
    num, lab, st, _ = cv2.connectedComponentsWithStats(blob)
    text_l = min((l['left'] for l in lines), default=int(.1 * W))
    text_r = max((l['right'] for l in lines), default=int(.9 * W))
    tcx = (text_l + text_r) / 2
    figs = []
    for c in range(1, num):
        x, y, w, h, _a = st[c]
        dens = ink[y:y + h, x:x + w].mean()
        if x <= 0.015 * W or y <= 0.015 * H or x + w >= 0.985 * W or y + h >= 0.985 * H:
            continue                             # Seitenrand, Falzschatten, Finger
        if dens < 0.01 or not (0.12 < w / max(h, 1) < 8):
            continue
        big = h >= 3 * mh and w >= 3 * mh and w * h >= 0.008 * W * H
        orn = (not big and 0.7 * mh <= h <= 3 * mh and 0.7 * mh <= w <= 1.8 * h and abs(x + w / 2 - tcx) < 0.06 * W
               and 0.12 * H < y and y + h < 0.86 * H)
        if not (big or orn):
            continue
        sub = ink[y:y + h, x:x + w]
        solid = cv2.morphologyEx(sub, cv2.MORPH_OPEN, np.ones((3, 3), np.uint8)).sum() / max(1, int(sub.sum()))
        if solid < 0.08:
            continue                             # nur Bildrauschen im Schatten, keine Striche
        if big:
            if (y + h > 0.88 * H and y > 0.7 * H) or (y < 0.15 * H and y + h < 0.3 * H):
                continue                         # Kopf- und Fussbereich: Lesezeichen, Finger, Schlussvignette, Kopfzeile
            sub = ink[y:y + h, x:x + w].copy()   # schwach erkannter Text ist kein Bild
            tot = max(1, int(sub.sum()))
            for l in lines:
                letters = sum(c.isalpha() for c in l['text'])
                if letters >= 4 and letters >= 0.6 * len(l['text'].replace(' ', '')):
                    sub[max(0, l['top'] - y):max(0, l['bottom'] - y), max(0, l['left'] - x):max(0, l['right'] - x)] = 0
            if sub.sum() < 0.75 * tot:
                continue
        if orn:                                  # Schmuckzeichen zwischen Absaetzen: frei ueber und unter sich
            near = [l for l in lines if l['bottom'] > y - 0.8 * mh and l['top'] < y + h + 0.8 * mh
                    and l['conf'] >= 60 and sum(c.isalpha() for c in l['text']) >= 3]
            if any(not (l['right'] < x or l['left'] > x + w) for l in near) or not lines:
                continue
        m = int(mh * (0.6 if big else 0.3))
        x0, y0, x1, y1 = max(0, x - m), max(0, y - m), min(W, x + w + m), min(H, y + h + m)
        crop = cv2.fastNlMeansDenoising(np.ascontiguousarray(img[y0:y1, x0:x1]), None, 15, 7, 21).astype(np.float32)
        lo, white = np.percentile(crop, 1), np.percentile(crop, 55) - 12      # Papiergrund rein weiss, Striche dunkel
        crop = np.clip((crop - lo) * 255.0 / max(1.0, white - lo), 0, 255).astype(np.uint8)
        im = Image.fromarray(crop)
        im.thumbnail((1400, 1800), Image.LANCZOS)
        buf = io.BytesIO(); im.save(buf, 'JPEG', quality=88)
        figs.append(dict(kind='img' if big else 'orn', top=y0, bottom=y1, left=x0, right=x1, data=buf.getvalue()))
    for f in figs:
        if f['kind'] == 'img':                   # Text, den Tesseract in der Zeichnung "gelesen" hat, verwerfen
            lines[:] = [l for l in lines if not (l['top'] >= f['top'] - mh * 0.5 and l['bottom'] <= f['bottom'] + mh * 0.5
                                                 and l['left'] >= f['left'] - mh and l['right'] <= f['right'] + mh)]
    figs.sort(key=lambda f: f['top'])
    return figs


# ---------------------------------------------------------------- Textaufbau
def norm_key(t):
    return re.sub(r'[^a-zäöüß]', '', t.lower())


def entry_pos(name, photo_pos, fallback):
    base = name.split(' (')[0]
    if base not in photo_pos:
        return fallback
    start, typ = photo_pos[base]
    return start + (1 if name.endswith('(rechts)') else 0)


def pnum_of(t):
    d = re.sub(r'\D', '', t)
    return int(d) if d and len(d) <= 4 else None


def completeness(pages, man, n_zips, missing, skipped_blank, has_cover):
    """Prueft, ob alles gescannt wurde. Liefert Liste von Meldungen (INFO = nur Hinweis)."""
    out = []
    parts = man.get('parts')
    if parts and n_zips < parts:
        out.append(tr('Es fehlen Zip-Teile: %d von %d gefunden. Das EPUB ist unvollstaendig, bitte alle Teile mitschicken.', 'Zip parts missing: found %d of %d. The EPUB is incomplete, please include all parts.') % (n_zips, parts))
    if missing:
        out.append(tr('%d Foto(s) laut Manifest fehlen: %s', '%d photo(s) listed in the manifest are missing: %s') % (len(missing), ', '.join(missing[:8]) + (' ...' if len(missing) > 8 else '')))
    if not has_cover:
        out.append(tr('Kein Cover vorhanden (Cover aufnehmen oder ISBN scannen).', 'No cover present (capture a cover or scan the ISBN).'))
    seq = [(p['pos'], p['pnum'], p['name']) for p in pages if p.get('pnum') and 0 < p['pnum'] < 3000 and 'pos' in p]
    if len(seq) >= 3:
        offs = [(pos, n - pos, name, n) for pos, n, name in seq]
        k = 1
        last = offs[0]
        while k < len(offs):
            cur = offs[k]
            nxt = offs[k + 1] if k + 1 < len(offs) else None
            if cur[1] == last[1]:
                last = cur
            elif nxt is not None and nxt[1] == cur[1] and abs(cur[1] - last[1]) <= 60:
                delta = cur[1] - last[1]
                if delta > 0:
                    out.append(tr('Seiten fehlen vermutlich: zwischen Seite %d (%s) und Seite %d (%s) fehlen %d Seite(n).', 'Pages probably missing: between page %d (%s) and page %d (%s) %d page(s) are missing.') % (last[3], last[2], cur[3], cur[2], delta))
                else:
                    out.append(tr('Seitenzahlen doppelt oder nicht in Reihenfolge: Seite %d (%s) folgt auf Seite %d (%s).', 'Page numbers duplicated or out of order: page %d (%s) follows page %d (%s).') % (cur[3], cur[2], last[3], last[2]))
                last = cur
            k += 1
        out.append(tr('INFO Seitenzahlen erkannt von %d bis %d (%d Seiten mit Zahl).', 'INFO Page numbers detected from %d to %d (%d pages with a number).') % (seq[0][1], seq[-1][1], len(seq)))
    else:
        out.append(tr('INFO Zu wenige Seitenzahlen erkannt, Lueckenpruefung ueber Seitenzahlen nicht moeglich.', 'INFO Too few page numbers detected, gap check by page numbers is not possible.'))
    wc = [(p['name'], sum(len(l['text'].split()) for l in p['lines'])) for p in pages if not p.get('image')]
    if wc:
        med = statistics.median(c for _, c in wc)
        thin = [n for n, c in wc if med and c < 0.25 * med]
        if thin:
            out.append(tr('Seiten mit auffaellig wenig Text (leer, vom Finger verdeckt oder unscharf?): ', 'Pages with unusually little text (blank, covered by a finger or blurry?): ') + ', '.join(thin[:10]) + (' ...' if len(thin) > 10 else ''))
    if skipped_blank:
        out.append(tr('INFO %d Foto(s) vom Typ "Leer" wurden uebersprungen.', 'INFO %d photo(s) of type "blank" were skipped.') % skipped_blank)
    return out


def remove_furniture(pages):
    """Kopfzeilen (wiederholt) und Seitenzahlen entfernen."""
    n = len(pages)
    for p in pages:     # Seitenzahl vor dem Aufraeumen merken (auch unsichere Erkennung), fuer die Vollstaendigkeitspruefung
        cand = [l for l in p['lines'] if l['top'] < 0.12 * p['H'] or l['top'] > 0.85 * p['H']]
        for l in cand[-2:] + cand[:2]:
            m = re.fullmatch(r'\W*[A-Za-z]?\s*(\d{1,4})\s*[A-Za-z]?\W*', l['text'].strip())
            if m:
                p['pnum'] = int(m.group(1)); break
    for p in pages:
        p['lines'] = [l for l in p['lines'] if not (l['conf'] < 50 or (l['conf'] < 60 and len(l['text']) < 8))]
    firsts = []
    for p in pages:
        L = p['lines']
        if L and L[0]['top'] < 0.3 * p['H']:
            firsts.append((norm_key(L[0]['text']), p))
    clusters = []
    for key, p in firsts:
        if len(key) < 3:
            continue
        for c in clusters:
            if difflib.SequenceMatcher(None, c['key'], key).ratio() > 0.8:
                c['pages'].append(p); break
        else:
            clusters.append(dict(key=key, pages=[p]))
    headers = [c for c in clusters if len(c['pages']) >= max(2, int(0.2 * n))]
    for c in headers:
        for p in c['pages']:
            L = p['lines']
            if not L:
                continue
            mh = statistics.median(l['h'] for l in L)
            if L[0]['h'] <= 1.2 * mh:      # Kopfzeilen sind klein; groessere Zeile = Kapitelueberschrift
                p['lines'] = L[1:]
    num = re.compile(r'^\W*[0-9ivxlIl]{1,5}\W*$')
    for p in pages:
        L = [l for l in p['lines'] if not (l['conf'] < 60 and len(l['text']) < 8)]
        if L and num.match(L[0]['text'].strip()) and L[0]['top'] < 0.3 * p['H'] and re.search(r'\d', L[0]['text']):
            p['pnum'] = pnum_of(L[0]['text'])
            L = L[1:]
        if L and num.match(L[-1]['text'].strip()) and re.search(r'\d', L[-1]['text']):
            p['pnum'] = pnum_of(L[-1]['text'])
            L = L[:-1]
        p['lines'] = L


def title_case(t):
    words = t.lower().split()
    return ' '.join(w if (i and w in SMALL) else w[:1].upper() + w[1:] for i, w in enumerate(words))


def fix_quotes(t):
    t = t.replace('~', '–').replace(' — ', ' – ').replace('—', '–')
    t = re.sub(r"(\w)'(\w)", r"\1’\2", t)
    t = re.sub(r'(^|[\s(\[–\ue000])\'(?=\S)', r'\1‘', t)
    t = t.replace("'", '’')
    t = re.sub(r'(^|[\s(\[–\ue000])"(?=\S)', r'\1“', t)
    t = t.replace('"', '”')
    return t


def build_blocks(pages, spell, report):
    blocks = []     # ('h', text) | ('sub', text) | ('p', text) | ('img', jpeg) | ('orn', jpeg)
    cur = None
    kept_hyphens = []
    pending = []    # Bilder, die nach dem laufenden Absatz kommen (Absatz nicht zerreissen)
    carry = []      # Bilder von Seiten ohne Text: kommen nach der naechsten Ueberschrift, vor den ersten Text

    def flush():
        nonlocal cur
        if cur:
            blocks.append(('p', cur)); cur = None
        blocks.extend(pending); pending.clear()

    def place(fig):
        if fig['kind'] == 'orn':
            flush(); blocks.append(('orn', fig['data']))
        elif cur:
            pending.append(('img', fig['data']))
        else:
            blocks.append(('img', fig['data']))

    def add(text, new):
        nonlocal cur
        if new or cur is None:
            flush(); cur = text; return
        if cur.endswith(IT1) and text.startswith(IT0):       # Kursiv geht auf der naechsten Zeile weiter
            cur = cur[:-1]; text = text[1:]
        if cur.endswith('-') and plain(text)[:1].islower():
            head = cur[:-1]
            last = re.findall(r"[A-Za-zÄÖÜäöüß]+$", head)
            first = re.match(r"[A-Za-zÄÖÜäöüß]+", text)
            joined = (last[0] + first.group(0)).lower() if last and first else ''
            keep = False
            if spell and last and first and joined not in spell and last[0].lower() in spell and first.group(0).lower() in spell:
                keep = True
            if keep:
                kept_hyphens.append(last[0] + '-' + first.group(0)); cur = cur + text
            else:
                cur = head + text
        else:
            cur += ' ' + text

    for p in pages:
        if p.get('image'):
            flush()
            blocks.append(('img', p['image']))
            continue
        L = p['lines']
        figs = list(p.get('figs') or [])
        if not L:
            carry.extend(f for f in figs if f['kind'] == 'img')
            continue
        W = p['W']
        wide = [l for l in L if (l['right'] - l['left']) > 0.5 * max(x['right'] - x['left'] for x in L)]
        bl = min(l['left'] for l in wide) if wide else min(l['left'] for l in L)
        br = max(l['right'] for l in wide) if wide else max(l['right'] for l in L)
        cx = (bl + br) / 2; bw = br - bl
        lefts = sorted(l['left'] for l in L)
        body_left = statistics.median(lefts[:max(3, len(lefts) // 2)])
        hs = [l['h'] for l in L]; mh = statistics.median(hs)
        pitches = [L[i + 1]['top'] - L[i]['top'] for i in range(len(L) - 1) if 0 < L[i + 1]['top'] - L[i]['top'] < 3 * mh]
        pitch = statistics.median(pitches) if pitches else 1.6 * mh
        head_done = False
        i = 0
        first_line = True
        while i < len(L):
            l = L[i]
            while figs and figs[0]['top'] < l['top']:
                place(figs.pop(0))
            letters = [c for c in l['text'] if c.isalpha()]
            is_head = (len(letters) >= 3 and sum(c.isupper() for c in letters) / len(letters) >= 0.9
                       and abs((l['left'] + l['right']) / 2 - cx) < 0.12 * max(bw, 1) and (l['right'] - l['left']) < 0.85 * bw)
            if is_head:
                parts = [l['text']]
                j = i + 1
                while j < len(L) and (L[j]['top'] - L[j - 1]['bottom']) < 1.6 * mh:
                    lj = L[j]; lt = [c for c in lj['text'] if c.isalpha()]
                    if len(lt) >= 3 and sum(c.isupper() for c in lt) / len(lt) >= 0.9 and abs((lj['left'] + lj['right']) / 2 - cx) < 0.12 * max(bw, 1):
                        parts.append(lj['text']); j += 1
                    else:
                        break
                flush()
                txt = title_case(plain(' '.join(parts)))
                blocks.append(('sub' if head_done else 'h', txt))
                head_done = True
                i = j; first_line = False
                continue
            if carry:
                for f in carry:
                    place(f)
                carry.clear()
            indent = (l['left'] - body_left) > 0.022 * W
            gap = (l['top'] - L[i - 1]['top']) if i > 0 else 0
            big_gap = i > 0 and gap > 1.7 * pitch
            new = indent or big_gap or (first_line and cur is None)
            if new and cur is not None and plain(l['text'])[:1].islower():
                new = False
            add(fix_quotes(l['text']), new)
            first_line = False
            i += 1
        for f in figs:
            place(f)
        # Seitenende: Absatz bleibt offen (kann auf naechster Seite weitergehen)
    flush()
    blocks.extend(('img', f['data']) for f in carry)
    report['hyphens'] = kept_hyphens
    return [(k, tidy_marks(t)) if k == 'p' else (k, t) for k, t in blocks]


# ---------------------------------------------------------------- EPUB
def split_chapters(blocks, book_title):
    chapters = []
    cur = None
    for kind, text in blocks:
        if kind == 'h':
            cur = dict(title=text, blocks=[]); chapters.append(cur)
        else:
            if cur is None:
                cur = dict(title=None, blocks=[]); chapters.append(cur)
            cur['blocks'].append((kind, text))
    if chapters and chapters[0]['title'] is None:
        chapters[0]['title'] = book_title
    return chapters


CSS = '''html{font-size:100%}
body{font-family:Georgia,"Times New Roman",serif;line-height:1.45;margin:0 5%;hyphens:auto;-webkit-hyphens:auto}
h1{font-size:1.4em;text-align:center;font-weight:normal;letter-spacing:.1em;text-transform:uppercase;margin:2.5em 0 1em;page-break-after:avoid}
p{margin:0;text-align:justify;text-indent:1.2em}
p.first,p.sub{text-indent:0}
div.ill{text-align:center;margin:1em 0;page-break-inside:avoid}
div.ill img{max-width:100%;max-height:95vh}
div.orn{text-align:center;margin:.8em 0;page-break-inside:avoid}
div.orn img{height:1.2em;width:auto}
p.sub{text-align:center;letter-spacing:.1em;text-transform:uppercase;font-size:.9em;margin-bottom:1.5em}
'''


def xhtml(title, body, cls=''):
    return ('<?xml version="1.0" encoding="utf-8"?>\n<!DOCTYPE html>\n'
            '<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" lang="LANG" xml:lang="LANG">\n'
            '<head><meta charset="utf-8"/><title>%s</title><link rel="stylesheet" type="text/css" href="style.css"/></head>\n'
            '<body%s>\n%s\n</body>\n</html>\n') % (html.escape(title), cls, body)


def crop_cover(path):
    im = load_rgb(path)
    a = np.array(im)
    h, w = a.shape[:2]
    m = max(8, int(0.03 * min(h, w)))
    border = np.concatenate([a[:m].reshape(-1, 3), a[-m:].reshape(-1, 3), a[:, :m].reshape(-1, 3), a[:, -m:].reshape(-1, 3)])
    bg = np.median(border, axis=0)
    dist = np.linalg.norm(a.astype(np.float32) - bg, axis=2)
    mask = (dist > 60).astype(np.uint8) * 255
    mask = cv2.morphologyEx(mask, cv2.MORPH_CLOSE, np.ones((41, 41), np.uint8))
    mask = cv2.morphologyEx(mask, cv2.MORPH_OPEN, np.ones((61, 61), np.uint8))
    cnts, _ = cv2.findContours(mask, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    if cnts:
        c = max(cnts, key=cv2.contourArea)
        x, y, bw, bh = cv2.boundingRect(c)
        if bw * bh > 0.25 * w * h:
            ix, iy = int(0.02 * bw), int(0.02 * bh)
            im = im.crop((x + ix, y + iy, x + bw - ix, y + bh - iy))
    im.thumbnail((1400, 1900), Image.LANCZOS)
    import io
    buf = io.BytesIO(); im.save(buf, 'JPEG', quality=86)
    return buf.getvalue()


def write_epub(out, title, author, lang_code, chapters, cover_bytes, isbn=''):
    uid = 'urn:uuid:' + str(uuid.uuid4())
    now = datetime.datetime.now(datetime.timezone.utc).strftime('%Y-%m-%dT%H:%M:%SZ')
    files = []
    images = []
    for i, ch in enumerate(chapters, 1):
        body = ['<section epub:type="chapter"><h1>%s</h1>' % html.escape(ch['title'] or title)]
        first = True
        for kind, text in ch['blocks']:
            if kind == 'img':
                images.append(text)
                body.append('<div class="ill"><img src="bild%03d.jpg" alt="Illustration"/></div>' % len(images))
                first = True
                continue
            if kind == 'orn':
                images.append(text)
                body.append('<div class="orn"><img src="bild%03d.jpg" alt="*"/></div>' % len(images))
                first = True
                continue
            cls = 'sub' if kind == 'sub' else ('first' if first else '')
            body.append('<p%s>%s</p>' % (' class="%s"' % cls if cls else '', html_inline(text)))
            first = kind == 'sub'
        body.append('</section>')
        files.append(('kap%03d.xhtml' % i, ch['title'] or title, xhtml(ch['title'] or title, '\n'.join(body)).replace('LANG', lang_code)))
    manifest = ''.join('<item id="k%d" href="%s" media-type="application/xhtml+xml"/>' % (i, f) for i, (f, _, _) in enumerate(files))
    manifest += ''.join('<item id="img%d" href="bild%03d.jpg" media-type="image/jpeg"/>' % (i, i) for i in range(1, len(images) + 1))
    spine = ''.join('<itemref idref="k%d"/>' % i for i in range(len(files)))
    cover_items = cover_spine = cover_meta = ''
    if cover_bytes:
        cover_items = ('<item id="cover-img" href="cover.jpg" media-type="image/jpeg" properties="cover-image"/>'
                       '<item id="cover" href="cover.xhtml" media-type="application/xhtml+xml"/>')
        cover_spine = '<itemref idref="cover"/>'
        cover_meta = '<meta name="cover" content="cover-img"/>'
    opf = ('<?xml version="1.0" encoding="utf-8"?>\n<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="bookid" xml:lang="%s">\n'
           '<metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="bookid">%s</dc:identifier><dc:title>%s</dc:title>'
           '<dc:creator>%s</dc:creator><dc:language>%s</dc:language>%s%s<meta property="dcterms:modified">%s</meta></metadata>\n'
           '<manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>'
           '<item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/><item id="css" href="style.css" media-type="text/css"/>%s%s</manifest>\n'
           '<spine toc="ncx">%s%s</spine></package>\n') % (lang_code, uid, html.escape(title), html.escape(author), lang_code, ('<dc:identifier>urn:isbn:%s</dc:identifier>' % isbn) if isbn else '', cover_meta, now, cover_items, manifest, cover_spine, spine)
    nav_li = ''.join('<li><a href="%s">%s</a></li>' % (f, html.escape(t)) for f, t, _ in files)
    nav = xhtml('Inhalt', '<nav epub:type="toc" id="toc"><h1>Contents</h1><ol style="list-style:none;padding-left:0">%s</ol></nav>' % nav_li).replace('LANG', lang_code)
    ncx = ('<?xml version="1.0" encoding="utf-8"?>\n<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1"><head><meta name="dtb:uid" content="%s"/></head>'
           '<docTitle><text>%s</text></docTitle><navMap>' % (uid, html.escape(title)))
    for i, (f, t, _) in enumerate(files, 1):
        ncx += '<navPoint id="n%d" playOrder="%d"><navLabel><text>%s</text></navLabel><content src="%s"/></navPoint>' % (i, i, html.escape(t), f)
    ncx += '</navMap></ncx>'
    container = ('<?xml version="1.0"?>\n<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles>'
                 '<rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>')
    with zipfile.ZipFile(out, 'w') as z:
        z.writestr(zipfile.ZipInfo('mimetype'), 'application/epub+zip', compress_type=zipfile.ZIP_STORED)
        z.writestr('META-INF/container.xml', container, zipfile.ZIP_DEFLATED)
        z.writestr('OEBPS/content.opf', opf, zipfile.ZIP_DEFLATED)
        z.writestr('OEBPS/nav.xhtml', nav, zipfile.ZIP_DEFLATED)
        z.writestr('OEBPS/toc.ncx', ncx, zipfile.ZIP_DEFLATED)
        z.writestr('OEBPS/style.css', CSS, zipfile.ZIP_DEFLATED)
        if cover_bytes:
            z.writestr('OEBPS/cover.jpg', cover_bytes, zipfile.ZIP_STORED)
            z.writestr('OEBPS/cover.xhtml', xhtml('Cover', '<div style="text-align:center"><img src="cover.jpg" alt="Cover" style="max-width:100%;max-height:100vh"/></div>', ' epub:type="cover"').replace('LANG', lang_code), zipfile.ZIP_DEFLATED)
        for f, _, c in files:
            z.writestr('OEBPS/' + f, c, zipfile.ZIP_DEFLATED)
        for i, data in enumerate(images, 1):
            z.writestr('OEBPS/bild%03d.jpg' % i, data, zipfile.ZIP_STORED)


# ---------------------------------------------------------------- Pruefbericht
def make_report(path, pages, blocks, spell, report, checks=None):
    out = [tr('PRUEFBERICHT  (%s)', 'CHECK REPORT  (%s)') % datetime.datetime.now().strftime('%d.%m.%Y %H:%M'), '']
    out.append(tr('VOLLSTAENDIGKEIT', 'COMPLETENESS'))
    out += ['  - ' + c for c in (checks or [])] or [tr('  (nichts Auffaelliges)', '  (nothing unusual)')]
    out.append('')
    wc = [sum(len(l['text'].split()) for l in p['lines']) for p in pages]
    med = statistics.median(wc) if wc else 0
    sus = [p['name'] for p, c in zip(pages, wc) if med and c < 0.35 * med]
    out.append(tr('Seiten mit auffaellig wenig Text (leer, Titelseite oder Bild?):', 'Pages with unusually little text (blank, title page or picture?):'))
    out += ['  - ' + s for s in sus] or [tr('  (keine)', '  (none)')]
    out.append('')
    lows = []
    for p in pages:
        for l in p['lines']:
            if l['conf'] < 80 and len(l['text']) > 6:
                lows.append('  %s: [%.0f %%] %s' % (p['name'], l['conf'], plain(l['text'])[:90]))
    out.append(tr('Zeilen mit unsicherer Erkennung (bitte mit dem Buch vergleichen):', 'Lines with uncertain recognition (please compare with the book):'))
    out += lows[:80] or [tr('  (keine)', '  (none)')]
    out.append('')
    if spell:
        text = ' '.join(plain(t) for k, t in blocks if k not in ('img', 'orn'))
        unk = {}
        for m in re.finditer(r"[A-Za-zÄÖÜäöüß]+(?:[’'][a-z]+)?", text):
            w = m.group(0)
            base = re.sub(r"[’'](s|t|ll|d|re|ve|m)$", '', w).lower()
            if len(base) > 2 and base not in spell and not w[0].isupper():
                unk.setdefault(w, [0, text[max(0, m.start() - 30):m.end() + 25]])[0] += 1
        out.append(tr('Woerter, die nicht im Woerterbuch stehen (Tippfehler oder Dialekt/Eigenname?):', 'Words not found in the dictionary (typo, dialect or proper name?):'))
        out += ['  %-18s x%d   ...%s...' % (w, c, ctx.replace('\n', ' ')) for w, (c, ctx) in sorted(unk.items())] or [tr('  (keine)', '  (none)')]
        out.append('')
        out.append(tr('Am Zeilenende getrennte Woerter, bei denen der Bindestrich bleibt:', 'Words split at a line end where the hyphen was kept:'))
        out += ['  ' + h for h in report.get('hyphens', [])] or [tr('  (keine)', '  (none)')]
    else:
        out.append(tr('(Rechtschreibpruefung nicht installiert: pip install pyspellchecker)', '(spell checker not installed: pip install pyspellchecker)'))
    open(path, 'w', encoding='utf-8').write('\n'.join(out) + '\n')


# ---------------------------------------------------------------- Hauptprogramm
def main():
    try:
        sys.stdout.reconfigure(encoding='utf-8', errors='replace')
    except Exception:
        pass
    ap = argparse.ArgumentParser(description=tr('Buchfotos (Ordner oder Zip-Teile der Buch-Scanner-App) -> EPUB', 'Book photos (folder or zip parts from the Eolas app) -> EPUB'))
    ap.add_argument('eingabe', nargs='+', help=tr('Ordner mit Bildern, Ordner mit Zip-Teilen oder die Zip-Dateien selbst', 'folder with images, folder with zip parts, or the zip files themselves'))
    ap.add_argument('--ui', choices=['en', 'de'], default=os.environ.get('B2E_UI', 'en'), help='language of messages and report (default en)')
    ap.add_argument('--titel', '--title', dest='titel')
    ap.add_argument('--autor', '--author', dest='autor')
    ap.add_argument('--sprache', '--lang', dest='sprache', help=tr('Tesseract-Sprache: eng, deu, fra ... (Standard: aus manifest.json, sonst eng)', 'Tesseract language: eng, deu, fra ... (default: from manifest.json, else eng)'))
    ap.add_argument('--cover-erstes', '--cover-first', dest='cover_erstes', action='store_true', help=tr('erstes Bild ist der Umschlag', 'first image is the cover'))
    ap.add_argument('--sauber', '--clean', dest='sauber', action='store_true', help=tr('Scans bereits entzerrt (z. B. vFlat): nur Licht ausgleichen', 'scans are already straightened (e.g. vFlat): only even out the light'))
    ap.add_argument('--ausgabe', '--output', dest='ausgabe', help=tr('Zieldatei .epub (Standard: neben der Eingabe)', 'target .epub file (default: next to the input)'))
    a = ap.parse_args()
    global UI
    UI = a.ui

    ein = [os.path.abspath(x.strip('"')) for x in a.eingabe]
    work = tempfile.mkdtemp(prefix='b2e_in_')
    zips = []
    for x in ein:
        if os.path.isdir(x):
            zips += sorted(os.path.join(x, f) for f in os.listdir(x) if f.lower().endswith('.zip'))
        elif x.lower().endswith('.zip'):
            zips.append(x)
    folder = ein[0] if os.path.isdir(ein[0]) else os.path.dirname(ein[0])
    if zips:
        for z in zips:
            with zipfile.ZipFile(z) as zf:
                zf.extractall(work)
        folder = work
    elif not os.path.isdir(ein[0]):
        sys.exit(tr('Eingabe ist weder Ordner noch Zip.', 'Input is neither a folder nor a zip.'))
    man = {}
    mp = os.path.join(folder, 'manifest.json')
    if os.path.exists(mp):
        import json
        man = json.load(open(mp, encoding='utf-8'))
        log(tr('Manifest: %s, %s Fotos, %s Teil(e)', 'Manifest: %s, %s photos, %s part(s)') % (man.get('title'), man.get('photos_total') or len(man.get('pages', [])), man.get('parts')))
    types = {}
    files = []
    missing = []
    photo_pos = {}     # Foto -> (Startposition in Buchseiten, Typ)
    pos_cursor = 1
    skipped_blank = 0
    if man.get('pages'):
        for pg in sorted(man['pages'], key=lambda q: q['n']):
            fp = os.path.join(folder, pg['file'])
            w = pg.get('book_pages') or (2 if pg.get('mode') == 'spread' else 1)
            photo_pos[pg['file']] = (pos_cursor, pg.get('type', 'text'))
            pos_cursor += w
            if pg.get('type') == 'blank':
                skipped_blank += 1
            if os.path.exists(fp):
                files.append(fp); types[pg['file']] = pg.get('type', 'text')
            else:
                missing.append(pg['file'])
                log(tr('Hinweis: Datei fehlt (Zip-Teil nicht dabei?):', 'Note: file missing (zip part not included?):'), pg['file'])
    else:
        files = sorted(os.path.join(folder, f) for f in os.listdir(folder)
                       if f.lower().endswith(IMG_EXT) and not f.lower().startswith(('cover', 'umschlag')))
    if not files:
        sys.exit(tr('Keine Bilder gefunden.', 'No images found.'))
    cover = None
    cp = os.path.join(folder, 'cover.jpg')
    if os.path.exists(cp):
        cover = cp
    else:
        for f in sorted(os.listdir(folder)):
            if f.lower().startswith(('cover', 'umschlag')) and f.lower().endswith(IMG_EXT):
                cover = os.path.join(folder, f); break
    if cover is None and a.cover_erstes:
        cover = files.pop(0)
    title = a.titel or man.get('title') or os.path.basename(folder)
    author = a.autor or man.get('author') or tr('Unbekannt', 'Unknown')
    lang = a.sprache or man.get('language') or 'eng'
    isbn = man.get('isbn') or ''
    code = {'eng': 'en', 'deu': 'de', 'fra': 'fr', 'ita': 'it', 'spa': 'es'}.get(lang, lang[:2])
    if a.ausgabe:
        out = a.ausgabe
    else:
        outdir = os.path.dirname(zips[0]) if zips else os.path.dirname(folder)
        out = os.path.join(outdir, re.sub(r'[^\w\- .]', '', title) + '.epub')
    tess = find_tesseract()
    spell = None
    if SpellChecker and lang in SPELL_LANG:
        spell = SpellChecker(language=SPELL_LANG[lang])

    log(tr('Bilder: %d%s', 'Images: %d%s') % (len(files), tr(', Umschlag: ', ', cover: ') + os.path.basename(cover) if cover else ''))
    log(tr('1/3 Seiten aufbereiten ...', '1/3 Preparing pages ...'))
    prepared = prepare_pages(files, a.sauber, types)
    log(tr('2/3 Text erkennen (%d Seiten) ...', '2/3 Recognising text (%d pages) ...') % len(prepared))
    pages = []
    tdir = None
    if not tempfile.gettempdir().isascii():       # Tesseract mag keine Umlaute im Pfad
        tdir = os.path.join(os.environ.get('SystemDrive', 'C:') + os.sep, 'b2e_tmp')
        os.makedirs(tdir, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=tdir) as tmp:
        for i, (name, img, typ, imgbytes) in enumerate(prepared, 1):
            if imgbytes is not None:
                pages.append(dict(name=name, W=1, H=1, lines=[], image=imgbytes, pos=entry_pos(name, photo_pos, len(pages) + 1)))
                log(tr('   Seite %d/%d  %s  (Illustration)', '   Page %d/%d  %s  (illustration)') % (i, len(prepared), name))
                continue
            H, W = img.shape
            lines = ocr_lines(img, tess, lang, tmp)
            figs = find_figures(img, lines)
            pages.append(dict(name=name, W=W, H=H, lines=lines, figs=figs, pos=entry_pos(name, photo_pos, len(pages) + 1)))
            n_it = sum(1 for l in lines if IT0 in l['text'])
            log(tr('   Seite %d/%d  %s  (%d Zeilen%s%s)', '   Page %d/%d  %s  (%d lines%s%s)') % (
                i, len(prepared), name, len(lines),
                tr(', %d mit Kursiv', ', %d with italics') % n_it if n_it else '',
                tr(', %d Bild(er)', ', %d picture(s)') % len(figs) if figs else ''))
    log(tr('3/3 EPUB bauen ...', '3/3 Building EPUB ...'))
    remove_furniture(pages)
    report = {}
    blocks = build_blocks(pages, spell, report)
    chapters = split_chapters(blocks, title)
    cover_bytes = crop_cover(cover) if cover else None
    write_epub(out, title, author, code, chapters, cover_bytes, isbn)
    rep = os.path.splitext(out)[0] + tr(' - Pruefbericht.txt', ' - Check report.txt')
    checks = completeness(pages, man, len(zips) if zips else 1, missing, skipped_blank, cover is not None)
    make_report(rep, pages, blocks, spell, report, checks)
    log(tr('\nFertig:  ', '\\nDone:    ') + out)
    log(tr('Bericht: ', 'Report:  ') + rep)
    log(tr('Kapitel: ', 'Chapters: ') + ', '.join(c['title'] for c in chapters))
    log(tr('\nVOLLSTAENDIGKEIT:', '\\nCOMPLETENESS:'))
    prob = [c for c in checks if not c.startswith('INFO')]
    for c in checks:
        log('  ' + (tr('ACHTUNG: ', 'WARNING: ') if c in prob else '') + c)
    if not prob:
        log(tr('  Nichts Auffaelliges.', '  Nothing unusual.'))
    shutil.rmtree(work, ignore_errors=True)


if __name__ == '__main__':
    main()
