#!/usr/bin/env python3
"""
Génère le thème sombre de l'appli à partir des feuilles de style du thème SMF par défaut (Curve2).

Chaque règle qui fixe une couleur est reprise sous `html.pnr-dark`, avec la couleur transposée :
fonds sombres, textes clairs, teintes conservées. Le résultat est écrit dans
app/src/main/assets/pnr-dark.css (les retouches manuelles sont dans pnr-dark-extra.css).

Usage : make_dark_css.py DOSSIER_CSS_SMF > pnr-dark.css
"""
import colorsys
import re
import sys

FILES = ["index.css", "responsive.css", "jquery.sceditor.css", "attachments.css", "admin.css"]

NAMED = {
    "white": "#ffffff", "black": "#000000", "red": "#ff0000", "green": "#008000", "blue": "#0000ff",
    "gray": "#808080", "grey": "#808080", "silver": "#c0c0c0", "maroon": "#800000", "navy": "#000080",
    "orange": "#ffa500", "yellow": "#ffff00", "teal": "#008080", "purple": "#800080",
    "lightgray": "#d3d3d3", "lightgrey": "#d3d3d3", "darkgray": "#a9a9a9", "darkgrey": "#a9a9a9",
    "gainsboro": "#dcdcdc", "whitesmoke": "#f5f5f5", "darkred": "#8b0000", "darkgreen": "#006400",
}
COLOR_RE = re.compile(
    r"#[0-9a-fA-F]{3,8}\b|rgba?\([^)]*\)|\b(?:%s)\b" % "|".join(NAMED), re.I)


def parse_color(tok):
    t = tok.strip().lower()
    if t in NAMED:
        t = NAMED[t]
    if t.startswith("#"):
        h = t[1:]
        if len(h) in (3, 4):
            h = "".join(c * 2 for c in h)
        if len(h) not in (6, 8):
            return None
        r, g, b = (int(h[i:i + 2], 16) / 255 for i in (0, 2, 4))
        a = int(h[6:8], 16) / 255 if len(h) == 8 else 1.0
        return r, g, b, a
    m = re.match(r"rgba?\(([^)]*)\)", t)
    if m:
        parts = [p for p in re.split(r"[,\s/]+", m.group(1).strip()) if p]
        if len(parts) < 3:
            return None
        try:
            r, g, b = (float(p.rstrip("%")) / (100 if p.endswith("%") else 255) for p in parts[:3])
            a = float(parts[3].rstrip("%")) / (100 if parts[3].endswith("%") else 1) if len(parts) > 3 else 1.0
        except ValueError:
            return None
        return r, g, b, a
    return None


def fmt(r, g, b, a):
    r, g, b = (max(0, min(255, round(c * 255))) for c in (r, g, b))
    if a >= 0.999:
        return "#%02x%02x%02x" % (r, g, b)
    return "rgba(%d, %d, %d, %s)" % (r, g, b, ("%.2f" % a).rstrip("0").rstrip("."))


def map_color(tok, role):
    c = parse_color(tok)
    if c is None:
        return tok
    r, g, b, a = c
    h, l, s = colorsys.rgb_to_hls(r, g, b)
    if role == "shadow":
        return fmt(0, 0, 0, a) if l < 0.5 else fmt(1, 1, 1, min(a, 0.05))
    if role == "text":
        l2 = min(0.90, max(0.64, max(l, 1 - l)))
        s2 = min(s, 0.80)
    else:  # bg / border
        if l >= 0.5:
            l2 = 0.085 + (1 - l) * 0.62
            s2 = s * (0.45 if l2 < 0.25 else 0.8)
        else:
            l2 = l * 0.80
            s2 = s * 0.9
        if s2 < 0.14:
            h, s2 = 0.585, 0.14  # gris neutres légèrement bleutés, comme le fond de l'appli
        if role == "border":
            l2 = min(l2 + 0.08, 0.5)
            s2 *= 0.8
    r2, g2, b2 = colorsys.hls_to_rgb(h, l2, s2)
    return fmt(r2, g2, b2, a)


def role_of(prop):
    p = prop.lower()
    if p in ("color", "fill", "stroke", "caret-color", "-webkit-text-fill-color", "text-decoration-color"):
        return "text"
    if p.startswith("background"):
        return "bg"
    if p.startswith("border") or p.startswith("outline") or p == "column-rule":
        return "border"
    if p == "box-shadow":
        return "shadow"
    if p == "text-shadow":
        return "textshadow"
    return None


def convert_decl(prop, value):
    role = role_of(prop)
    if role is None:
        return None
    important = ""
    if "!important" in value:
        value = value.replace("!important", "").strip()
        important = " !important"
    if role == "textshadow":
        return "text-shadow: none" + important
    if prop.lower() in ("border-radius", "border-collapse", "border-spacing", "border-width", "border-style",
                        "outline-offset", "outline-width", "outline-style", "background-position",
                        "background-repeat", "background-size", "background-clip", "background-attachment",
                        "background-origin"):
        return None
    if not COLOR_RE.search(re.sub(r"url\([^)]*\)", "", value)):
        return None
    if "url(" in value:
        # On ne réémet pas l'image (chemin relatif à la feuille d'origine) : seulement la couleur
        if not prop.lower().startswith("background"):
            return None
        rest = re.sub(r"url\([^)]*\)", "", value)
        if "gradient(" in rest:
            return None
        m = COLOR_RE.search(rest)
        return "background-color: " + map_color(m.group(0), "bg") + important
    return prop + ": " + COLOR_RE.sub(lambda m: map_color(m.group(0), role), value) + important


def split_top(s, sep):
    out, depth, cur = [], 0, ""
    for ch in s:
        if ch in "([":
            depth += 1
        elif ch in ")]":
            depth -= 1
        if ch == sep and depth == 0:
            out.append(cur)
            cur = ""
        else:
            cur += ch
    out.append(cur)
    return [x.strip() for x in out if x.strip()]


def prefix(selector):
    sels = []
    for s in split_top(selector, ","):
        if re.match(r"html\b", s):
            sels.append("html.pnr-dark" + s[4:])
        elif s.startswith(":root"):
            sels.append("html.pnr-dark" + s[5:])
        else:
            sels.append("html.pnr-dark " + s)
    return ",\n".join(sels)


def parse_blocks(css):
    """Renvoie [(prélude, contenu)] au premier niveau d'accolades."""
    out, i, n = [], 0, len(css)
    while i < n:
        j = css.find("{", i)
        if j < 0:
            break
        prelude = css[i:j].strip()
        depth, k = 1, j + 1
        while k < n and depth:
            if css[k] == "{":
                depth += 1
            elif css[k] == "}":
                depth -= 1
            k += 1
        out.append((prelude, css[j + 1:k - 1]))
        i = k
    return out


def convert(css, indent=""):
    res = []
    for prelude, body in parse_blocks(css):
        if prelude.startswith("@media"):
            if "print" in prelude:
                continue
            inner = convert(body, indent + "\t")
            if inner:
                res.append("%s%s {\n%s\n%s}" % (indent, prelude, inner, indent))
            continue
        if prelude.startswith("@"):
            continue
        decls = []
        for d in split_top(body, ";"):
            if ":" not in d:
                continue
            prop, value = d.split(":", 1)
            new = convert_decl(prop.strip(), value.strip())
            if new:
                decls.append(new)
        if decls:
            sel = prefix(prelude).replace("\n", "\n" + indent)
            res.append("%s%s {\n%s\t%s;\n%s}" % (indent, sel, indent, (";\n" + indent + "\t").join(decls), indent))
    return "\n".join(res)


def main():
    src = sys.argv[1].rstrip("/")
    print("/* Généré par tools/make_dark_css.py à partir du thème SMF par défaut — ne pas modifier à la main. */")
    for f in FILES:
        try:
            css = open("%s/%s" % (src, f), encoding="utf-8").read()
        except OSError:
            continue
        css = re.sub(r"/\*.*?\*/", "", css, flags=re.S)
        print("\n/* ---- %s ---- */" % f)
        print(convert(css))


if __name__ == "__main__":
    main()
