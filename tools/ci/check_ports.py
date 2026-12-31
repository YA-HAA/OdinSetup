#!/usr/bin/env python3
"""Contrôle des sources des ports (information seulement, ne fait jamais échouer le test) : chaque dépôt a-t-il une version avec un APK ?
Lit la liste dans PortCatalog.kt (une ligne « port(...) » par port)."""
import os, re, sys, urllib.request

ROOT = os.path.join(os.path.dirname(__file__), "..", "..")
SRC = os.path.join(ROOT, "catalog/src/main/kotlin/app/odinsetup/catalog/PortCatalog.kt")
UA = {"User-Agent": "OdinSetup-CI"}

def get(url, timeout=25):
    try:
        with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=timeout) as r:
            return r.status, r.geturl(), r.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e: return e.code, url, ""
    except Exception as e: return 0, url, str(e)

def check(repo):
    code, final, body = get(f"https://github.com/{repo}/releases/latest")
    tag = None
    m = re.search(r"/releases/tag/([^/?#]+)$", final)
    if code == 200 and m: tag = m.group(1)
    else:
        code2, _, page = get(f"https://github.com/{repo}/releases")
        if code2 == 404: return "DÉPÔT INTROUVABLE"
        m = re.search(r'/releases/tag/([^"?#]+)"', page)
        if not m: return "AUCUNE VERSION PUBLIÉE"
        tag = m.group(1) + " (pré-version)"
    t = tag.split(" ")[0]
    _, _, assets = get(f"https://github.com/{repo}/releases/expanded_assets/{t}")
    apks = sorted(set(re.findall(r'/releases/download/[^"]+/([^"/]+\.apk)"', assets)))
    others = sorted(set(re.findall(r'/releases/download/[^"]+/([^"/]+)"', assets)) - set(apks))
    return (f"OK {tag} : " + ", ".join(apks)) if apks else (f"SANS APK ({tag}) : " + ", ".join(others[:6]))

print("=== Sources des ports ===", flush=True)
ports = re.findall(r'port\("([^"]+)",\s*"([^"]+)",\s*"([^"]+)",\s*"([^"]*)",\s*"([^"]+)"', open(SRC, encoding="utf-8").read())
for pid, name, game, system, repo in ports:
    print(f"  {pid:24s} {repo:44s} {check(repo)}", flush=True)
for repo in sys.argv[1:]:
    print(f"  (variante)               {repo:44s} {check(repo)}", flush=True)
