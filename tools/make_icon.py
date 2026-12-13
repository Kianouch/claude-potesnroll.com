#!/usr/bin/env python3
"""
Génère l'icône de l'appli (médiator avec les lettres « icon_letters » de forum.properties,
aux couleurs color_accent / color_brand) en VectorDrawable :
  drawable/ic_launcher_foreground.xml, drawable/ic_launcher_monochrome.xml,
  drawable/ic_stat_pnr.xml (notifications), drawable/ic_pick.xml (logo dans l'appli)
Les lettres viennent de DejaVu Sans Bold (licence libre), converties en tracés.
"""
import os

from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.ttLib import TTFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "app/src/main/res/drawable")
FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"

# Couleurs : références aux couleurs de forum.properties (générées par Gradle)
NAVY = "@color/brand"
ORANGE = "@color/brand_accent"


def config():
    """Lit forum.properties (clé=valeur)."""
    out = {}
    for line in open(os.path.join(ROOT, "forum.properties"), encoding="utf-8"):
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            out[k.strip()] = v.strip()
    return out

# Médiator (triangle arrondi pointe en bas), dans un repère 108x108
PICK = ("M54,22 C66,22 76,25 80,31 C84,37 82,46 77,56 C71,68 62,82 57.5,86.5 "
        "C55.5,88.5 52.5,88.5 50.5,86.5 C46,82 37,68 31,56 C26,46 24,37 28,31 C32,25 42,22 54,22 Z")
HIGHLIGHT = "M54,25 C64,25 73,27.5 77,32 C70,30 62,29 54,29 C46,29 38,30 31,32 C35,27.5 44,25 54,25 Z"


def text_path(text, size, cx, baseline, tracking=0.0):
    font = TTFont(FONT)
    gs, cmap, upm = font.getGlyphSet(), font.getBestCmap(), font["head"].unitsPerEm
    sc = size / upm
    widths = [gs[cmap[ord(c)]].width * sc + tracking for c in text]
    x = cx - (sum(widths) - tracking) / 2
    out = []
    for c, w in zip(text, widths):
        pen = SVGPathPen(gs, lambda v: ("%.2f" % v).rstrip("0").rstrip("."))
        gs[cmap[ord(c)]].draw(TransformPen(pen, (sc, 0, 0, -sc, x, baseline)))
        out.append(pen.getCommands())
        x += w
    return " ".join(out)


def vector(size_dp, viewport, body):
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            '<!-- Généré par tools/make_icon.py -->\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    android:width="%ddp"\n    android:height="%ddp"\n'
            '    android:viewportWidth="%s"\n    android:viewportHeight="%s">\n%s</vector>\n'
            % (size_dp, size_dp, viewport, viewport, body))


def path(d, color, extra=""):
    return '    <path\n        android:fillColor="%s"%s\n        android:pathData="%s" />\n' % (color, extra, d)


def group(body, scale, pivot=54):
    return ('    <group\n        android:pivotX="%s"\n        android:pivotY="%s"\n'
            '        android:scaleX="%s"\n        android:scaleY="%s">\n%s    </group>\n'
            % (pivot, pivot, scale, scale, body.replace("    <path", "        <path")
               .replace("\n        android:", "\n            android:")))


def main():
    text = config().get("icon_letters", "")[:5]
    if not text:
        print("icon_letters vide : icône du dépôt conservée")
        return
    # Corps réduit si les lettres sont larges, pour tenir dans le médiator
    size = min(15.5, 15.5 * 5.2 / max(len(text), 1) * (1.25 if len(text) <= 2 else 1))
    letters = text_path(text, size, 54, 45 + size * 0.36, tracking=0.2)
    dots = " ".join("M%s,45 a4.2,4.2 0 1,0 8.4,0 a4.2,4.2 0 1,0 -8.4,0 Z" % x for x in (37.3, 49.8, 62.3))
    even = '\n        android:fillType="evenOdd"'

    fg = group(path(PICK, ORANGE) + path(letters, NAVY), 0.95)
    mono = group(path(PICK + " " + letters, "#FFFFFFFF", even), 0.95)
    open(os.path.join(RES, "ic_launcher_foreground.xml"), "w").write(vector(108, 108, fg))
    open(os.path.join(RES, "ic_launcher_monochrome.xml"), "w").write(vector(108, 108, mono))
    # Petites icônes : médiator plein, trois points évidés (se lit à 24 px)
    small = ('    <group\n        android:translateX="-18"\n        android:translateY="-19">\n'
             + path(PICK + " " + dots, "#FFFFFFFF", even).replace("    <path", "        <path")
             + "    </group>\n")
    open(os.path.join(RES, "ic_stat_pnr.xml"), "w").write(vector(24, 72, small))
    logo = ('    <group\n        android:translateX="-18"\n        android:translateY="-19">\n'
            + (path(PICK, ORANGE) + path(letters, NAVY)).replace("    <path", "        <path")
            + "    </group>\n")
    open(os.path.join(RES, "ic_pick.xml"), "w").write(vector(72, 72, logo))


if __name__ == "__main__":
    main()
