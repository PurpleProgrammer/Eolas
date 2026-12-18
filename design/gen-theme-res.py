#!/usr/bin/env python3
"""Erzeugt res/values/eolas_colors.xml und res/values/eolas_themes.xml aus design/themes.json.

Die Farbwerte in themes.json sind verbindlich; dieses Skript ist die einzige Stelle, die sie in
Android-Ressourcen überträgt. Aufruf aus dem Repo-Ordner:  python3 design/gen-theme-res.py
"""
import json, os, re

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
THEMES = json.load(open(os.path.join(ROOT, "design", "themes.json"), encoding="utf-8"))["themes"]
# Kurzpräfix je Theme: Ressourcennamen dürfen keine Bindestriche enthalten.
PREFIX = {"celtic-light": "cl", "celtic-dark": "cd", "scriptorium-light": "sl", "scriptorium-dark": "sd"}
STYLE = {"celtic-light": "CelticLight", "celtic-dark": "CelticDark",
         "scriptorium-light": "ScriptoriumLight", "scriptorium-dark": "ScriptoriumDark"}


def argb(v):
    v = v.strip()
    if v.startswith("#"):
        return "#FF" + v[1:].upper()
    m = re.match(r"rgba\((\d+),\s*(\d+),\s*(\d+),\s*([\d.]+)\)", v)
    r, g, b, a = int(m.group(1)), int(m.group(2)), int(m.group(3)), float(m.group(4))
    return "#%02X%02X%02X%02X" % (round(a * 255), r, g, b)


def lum(h):
    h = h.lstrip("#")[-6:]
    c = [int(h[i:i + 2], 16) / 255 for i in (0, 2, 4)]
    c = [x / 12.92 if x <= 0.03928 else ((x + 0.055) / 1.055) ** 2.4 for x in c]
    return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2]


def contrast(a, b):
    la, lb = sorted([lum(a), lum(b)], reverse=True)
    return (la + 0.05) / (lb + 0.05)


colors, styles = [], []
for key, t in THEMES.items():
    p = PREFIX[key]
    dark = t["mode"] == "dark"
    for name, val in t.items():
        if isinstance(val, str) and (val.startswith("#") or val.startswith("rgba")):
            colors.append('    <color name="%s_%s">%s</color>' % (p, name, argb(val)))
    # Textfarbe für Dialog-Schaltflächen (Material färbt sie mit colorAccent):
    # hell = primary, dunkel = accentText, damit sie auf overlay lesbar bleiben.
    action = t["accentText"] if dark else t["primary"]
    ratio = contrast(action, t["overlay"])
    assert ratio >= 4.5, (key, ratio)
    colors.append('    <color name="%s_action">%s</color>' % (p, argb(action)))
    # Berührungs-Feedback: Textfarbe mit 12 % Deckkraft.
    colors.append('    <color name="%s_ripple">#1F%s</color>' % (p, t["text"][1:].upper()))
    base = "android:Theme.Material" + ("" if dark else ".Light")
    common = [
        ("android:colorPrimary", "@color/%s_primary" % p),
        ("android:colorPrimaryDark", "@color/%s_background" % p),
        ("android:colorAccent", "@color/%s_action" % p),
        ("android:colorControlNormal", "@color/%s_controlBorder" % p),
        ("android:colorControlActivated", "@color/%s_focus" % p),
        ("android:colorControlHighlight", "@color/%s_ripple" % p),
        ("android:textColorPrimary", "@color/%s_text" % p),
        ("android:textColorSecondary", "@color/%s_textSecondary" % p),
        ("android:textColorTertiary", "@color/%s_textMuted" % p),
        ("android:textColorHint", "@color/%s_textMuted" % p),
        ("android:textColorHighlight", "@color/%s_selection" % p),
        ("android:textColorLink", "@color/%s_accentText" % p),
        ("android:textColorAlertDialogListItem", "@color/%s_text" % p),
        ("android:progressBarStyleHorizontal", "@style/Eolas.%s.Progress" % STYLE[key]),
    ]
    s = STYLE[key]
    styles.append('    <style name="Eolas.%s" parent="%s.NoActionBar">' % (s, base))
    for k, v in common + [
        ("android:windowBackground", "@color/%s_background" % p),
        ("android:colorBackground", "@color/%s_background" % p),
        ("android:statusBarColor", "@color/%s_background" % p),
        ("android:navigationBarColor", "@color/%s_background" % p),
        ("android:windowLightStatusBar", "false" if dark else "true"),
        ("android:alertDialogTheme", "@style/Eolas.%s.Dialog" % s),
    ]:
        styles.append('        <item name="%s">%s</item>' % (k, v))
    styles.append('    </style>')
    styles.append('    <style name="Eolas.%s.Dialog" parent="%s.Dialog.Alert">' % (s, base))
    for k, v in common + [("android:colorBackground", "@color/%s_overlay" % p)]:
        styles.append('        <item name="%s">%s</item>' % (k, v))
    styles.append('    </style>')
    styles.append('    <style name="Eolas.%s.Progress" parent="android:Widget.Material.ProgressBar.Horizontal">' % s)
    styles.append('        <item name="android:progressTint">@color/%s_progressFill</item>' % p)
    styles.append('        <item name="android:progressBackgroundTint">@color/%s_progressTrack</item>' % p)
    styles.append('    </style>')

HEAD = '<?xml version="1.0" encoding="utf-8"?>\n<!-- Generiert von design/gen-theme-res.py aus design/themes.json. Nicht von Hand ändern. -->\n<resources>\n'
with open(os.path.join(ROOT, "res", "values", "eolas_colors.xml"), "w", encoding="utf-8") as f:
    f.write(HEAD + "\n".join(colors) + "\n</resources>\n")
with open(os.path.join(ROOT, "res", "values", "eolas_themes.xml"), "w", encoding="utf-8") as f:
    f.write(HEAD + "\n".join(styles) + "\n</resources>\n")
print("ok:", len(colors), "Farben,", len(THEMES), "Themes")
