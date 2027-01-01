#!/usr/bin/env python3
"""Outils de test d'interface : lit l'arbre d'accessibilité de l'émulateur (uiautomator) et appuie sur ce qui est affiché."""
import re, subprocess, sys, time, xml.etree.ElementTree as ET

def adb(*a, check=False):
    try: return subprocess.run(["adb", *a], capture_output=True, text=True, errors="replace", check=check, stdin=subprocess.DEVNULL, timeout=40).stdout
    except subprocess.TimeoutExpired: return ""

def in_app(cmd, pkg="app.odinsetup"):
    """Commande dans le dossier privé de l'appli, par root (image de test) : marche aussi avec l'APK publiée, qui n'a pas d'accès debug."""
    return adb("shell", f"su 0 sh -c 'cd /data/data/{pkg} && {cmd}'")

def dump():
    for _ in range(3):
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
        x = adb("exec-out", "cat", "/sdcard/ui.xml")
        if x.strip().startswith("<?xml"):
            try: return ET.fromstring(x)
            except ET.ParseError: pass
        time.sleep(1)
    return None

def nodes(root):
    out = []
    if root is None: return out
    for n in root.iter("node"):
        t = (n.get("text") or "").strip(); d = (n.get("content-desc") or "").strip()
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds") or "")
        if not m or not (t or d): continue
        x1, y1, x2, y2 = map(int, m.groups())
        out.append({"text": t or d, "cx": (x1 + x2) // 2, "cy": (y1 + y2) // 2, "w": x2 - x1, "h": y2 - y1,
                    "focused": n.get("focused") == "true", "selected": n.get("selected") == "true", "pkg": n.get("package")})
    return out

def texts(): return [n["text"] for n in nodes(dump())]

def show(title=""):
    ns = nodes(dump())
    print(f"--- écran {title}: {len(ns)} éléments", flush=True)
    for n in ns: print("   ", repr(n["text"][:90]), ("[focus]" if n["focused"] else ""), ("[sel]" if n["selected"] else ""))
    return ns

def find(pat, ns=None):
    ns = ns if ns is not None else nodes(dump())
    r = re.compile(pat, re.I)
    return [n for n in ns if r.search(n["text"])]

def wait(pat, secs=20):
    end = time.time() + secs
    while time.time() < end:
        ns = nodes(dump())
        # Fenêtre système « … isn't responding » d'une autre appli (accueil Android lent dans l'émulateur) : on attend, elle n'est pas à nous.
        sysdlg = [n for n in ns if "isn't responding" in n["text"] and "Odin" not in n["text"]]
        if sysdlg:
            b = [n for n in ns if n["text"] == "Wait"]
            if b: adb("shell", "input", "tap", str(b[0]["cx"]), str(b[0]["cy"])); time.sleep(2); continue
        f = find(pat, ns)
        if f: return f
        time.sleep(1.2)
    return []

def tap(pat, secs=10):
    f = wait(pat, secs)
    if not f: return False
    adb("shell", "input", "tap", str(f[0]["cx"]), str(f[0]["cy"]))
    return True

if __name__ == "__main__":
    c = sys.argv[1]
    if c == "show": show(" ".join(sys.argv[2:]))
    elif c == "tap": sys.exit(0 if tap(sys.argv[2], int(sys.argv[3]) if len(sys.argv) > 3 else 10) else 1)
    elif c == "wait": sys.exit(0 if wait(sys.argv[2], int(sys.argv[3]) if len(sys.argv) > 3 else 20) else 1)
    elif c == "has": sys.exit(0 if find(sys.argv[2]) else 1)
    elif c == "count": print(len(find(sys.argv[2])))
