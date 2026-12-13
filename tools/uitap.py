#!/usr/bin/env python3
"""Touche, dans l'émulateur, le premier élément dont le texte correspond à l'un des libellés donnés."""
import html
import re
import subprocess
import sys
import time


def nodes():
    run = subprocess.run(["adb", "exec-out", "uiautomator", "dump", "/dev/tty"],
                         capture_output=True, text=True, timeout=60)
    out = run.stdout
    if "<node" not in out:
        # Secours : passer par un fichier, et dire pourquoi la lecture de l'écran a échoué
        print("uiautomator :", (out + run.stderr).strip()[:200], file=sys.stderr)
        subprocess.run(["adb", "shell", "uiautomator", "dump", "/sdcard/ui.xml"],
                       capture_output=True, text=True, timeout=60)
        out = subprocess.run(["adb", "exec-out", "cat", "/sdcard/ui.xml"],
                             capture_output=True, text=True, timeout=60).stdout
    for m in re.finditer(r"<node [^>]*>", out):
        node = m.group(0)
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
        if not b:
            continue
        texts = [html.unescape(x.group(1)) for x in
                 (re.search(r' text="([^"]*)"', node), re.search(r' content-desc="([^"]*)"', node)) if x]
        x1, y1, x2, y2 = map(int, b.groups())
        yield [t for t in texts if t], ((x1 + x2) // 2, (y1 + y2) // 2)


def main():
    labels = [a.lower() for a in sys.argv[1:]]
    for _ in range(4):
        found = list(nodes())
        for exact in (True, False):
            for texts, center in found:
                for t in texts:
                    tl = t.lower()
                    if any(tl == l if exact else l in tl for l in labels):
                        subprocess.run(["adb", "shell", "input", "tap", str(center[0]), str(center[1])], timeout=30)
                        print("tap", repr(t), center)
                        return 0
        time.sleep(2)
    return 1


if __name__ == "__main__":
    sys.exit(main())
