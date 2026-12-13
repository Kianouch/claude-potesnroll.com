#!/usr/bin/env python3
"""
Captures du vrai forum (pages visibles sans connexion) avec l'habillage de l'appli,
en jour et en nuit. Lancé par le job « captures-forum » de GitHub Actions.

Usage : web_shots.py DOSSIER_SORTIE
"""
import json
import os
import sys

from playwright.sync_api import sync_playwright

from render_mock import ASSETS, css

def config(key):
    for line in open(os.path.join(os.path.dirname(ASSETS), "../../../forum.properties"), encoding="utf-8"):
        if line.startswith(key + "="):
            return line.split("=", 1)[1].strip()
    return ""


BASE = config("forum_url").rstrip("/") + "/"
PAGES = [("accueil", "index.php"), ("connexion", "index.php?action=login"),
         ("recherche", "index.php?action=search"), ("aide", "index.php?action=help")]
UA = ("Mozilla/5.0 (Linux; Android 14; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) "
      "Chrome/131.0.0.0 Mobile Safari/537.36 SMFApp/ci")


def main():
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    inject = open(os.path.join(ASSETS, "inject.js"), encoding="utf-8").read()
    with sync_playwright() as p:
        b = p.chromium.launch()
        for dark in (False, True):
            mode = "nuit" if dark else "jour"
            ctx = b.new_context(viewport={"width": 412, "height": 1700}, device_scale_factor=1.5,
                                is_mobile=True, has_touch=True, user_agent=UA, locale="fr-FR")
            ctx.add_init_script("%s(%s,false,%s)" % (inject, json.dumps(dark), json.dumps(css(dark))))
            page = ctx.new_page()
            extra = []
            for name, path in PAGES + extra:
                try:
                    page.goto(path if path.startswith("http") else BASE + path, timeout=45000)
                    page.wait_for_timeout(800)
                    page.screenshot(path=os.path.join(out, "%s-%s.png" % (name, mode)))
                    if name == "accueil":
                        board = page.query_selector("a.subject")
                        if board:
                            extra.append(("section", board.get_attribute("href")))
                    if name == "section":
                        topic = page.query_selector("#topic_container .message_index_title a[href*='topic=']")
                        if topic:
                            extra.append(("sujet", topic.get_attribute("href")))
                except Exception as e:  # une page en échec n'empêche pas les autres
                    print("échec", name, mode, e)
            # les pages découvertes en route (section, sujet)
            for name, path in extra:
                try:
                    page.goto(path, timeout=45000)
                    page.wait_for_timeout(800)
                    page.screenshot(path=os.path.join(out, "%s-%s.png" % (name, mode)))
                    if name == "section":
                        topic = page.query_selector("#topic_container .message_index_title a[href*='topic=']")
                        if topic and not any(n == "sujet" for n, _ in extra):
                            extra.append(("sujet", topic.get_attribute("href")))
                except Exception as e:
                    print("échec", name, mode, e)
            ctx.close()
        b.close()


if __name__ == "__main__":
    main()
