#!/usr/bin/env python3
"""
Rend la maquette SMF (tools/mock) avec l'habillage de l'appli, en jour et en nuit,
pour vérifier le CSS sans téléphone.

Usage : render_mock.py DOSSIER_THEME_SMF DOSSIER_SORTIE
  DOSSIER_THEME_SMF contient css/ et images/ du thème par défaut de SMF 2.1.
"""
import json
import os
import shutil
import sys
import tempfile

from playwright.sync_api import sync_playwright

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, "app/src/main/assets")

MEMBER_HTML = """<ul class="floatleft" id="top_info">
 <li><a href="#" id="profile_menu_top"><span class="textmenu">Kian</span></a></li>
 <li><a href="#" id="pm_menu_top"><span class="textmenu">Messagerie</span> <span class="amt">2</span></a></li>
 <li><a href="#" id="alerts_menu_top"><span class="textmenu">Alertes</span> <span class="amt">3</span></a></li>
</ul>"""
GUEST_HTML = """<ul class="floatleft" id="top_info">
 <li class="welcome">Bienvenue, <strong>Invité</strong>. Merci de <a href="#">vous connecter</a> ou de <a href="#">vous inscrire</a>.</li>
 <li class="button_login"><a href="#" class="open"><span class="main_icons login"></span> <span class="textmenu">Connexion</span></a></li>
</ul>"""


def css(dark):
    out = open(os.path.join(ASSETS, "pnr.css"), encoding="utf-8").read()
    if dark:
        for f in ("pnr-dark.css", "pnr-dark-extra.css"):
            out += "\n" + open(os.path.join(ASSETS, f), encoding="utf-8").read()
    return out


def main():
    theme, outdir = sys.argv[1], sys.argv[2]
    os.makedirs(outdir, exist_ok=True)
    work = tempfile.mkdtemp()
    os.makedirs(os.path.join(work, "Themes"))
    os.symlink(os.path.abspath(theme), os.path.join(work, "Themes/default"))
    html = open(os.path.join(ROOT, "tools/mock/index.html"), encoding="utf-8").read()
    for name, block in (("member", MEMBER_HTML), ("guest", GUEST_HTML)):
        open(os.path.join(work, name + ".html"), "w", encoding="utf-8").write(html.replace("<!--MEMBER-->", block))
    inject = open(os.path.join(ASSETS, "inject.js"), encoding="utf-8").read()

    chrome = shutil.which("google-chrome") or shutil.which("chromium")
    with sync_playwright() as p:
        b = p.chromium.launch(executable_path=chrome, args=["--no-sandbox", "--allow-file-access-from-files"])
        for who in ("member", "guest"):
            for dark in (False, True):
                ctx = b.new_context(viewport={"width": 412, "height": 800}, device_scale_factor=1,
                                    is_mobile=True, has_touch=True)
                ctx.add_init_script("%s(%s,%s,%s)" % (inject, json.dumps(dark), json.dumps(who == "member"),
                                                      json.dumps(css(dark))))
                page = ctx.new_page()
                page.goto("file://%s/%s.html" % (work, who))
                page.wait_for_timeout(300)
                page.screenshot(path=os.path.join(outdir, "%s-%s.png" % (who, "nuit" if dark else "jour")),
                                full_page=True)
                ctx.close()
        b.close()
    shutil.rmtree(work, ignore_errors=True)


if __name__ == "__main__":
    main()
