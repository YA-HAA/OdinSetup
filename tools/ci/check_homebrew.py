#!/usr/bin/env python3
"""Contrôle de Homebrew Hub (information seulement) : sous quelle adresse le fichier d'un jeu se télécharge-t-il vraiment ?"""
import json, sys, urllib.parse, urllib.request

API = "https://hh3.gbdev.io/api"
UA = {"User-Agent": "OdinSetup-CI"}

def get(url, timeout=25, limit=64):
    try:
        with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=timeout) as r:
            head = r.read(limit)
            return r.status, r.geturl(), r.headers.get("Content-Length"), r.headers.get("Content-Type"), head
    except urllib.error.HTTPError as e: return e.code, url, None, None, b""
    except Exception as e: return 0, url, None, None, str(e).encode()

def q(s): return urllib.parse.quote(s, safe="")

print("=== Homebrew Hub ===", flush=True)
for platform in ("GB", "GBA", "NES"):
    try:
        with urllib.request.urlopen(urllib.request.Request(f"{API}/search?platform={platform}&type=game&page=1&page_elements=10&order_by=title", headers=UA), timeout=25) as r:
            page = json.loads(r.read().decode("utf-8", "replace"))
    except Exception as e:
        print(f"  {platform} : liste illisible ({e})", flush=True); continue
    entries = page.get("entries") or page.get("results") or []
    print(f"  {platform} : {page.get('results') if isinstance(page.get('results'), int) else len(entries)} résultat(s), clés {sorted(page.keys())}", flush=True)
    shown = 0
    for e in entries:
        m = e.get("data", e) if isinstance(e, dict) else {}
        slug = m.get("slug"); files = m.get("files") or []
        names = [f.get("filename") for f in files if isinstance(f, dict) and f.get("filename")]
        print(f"    {slug} : fichiers {names} · basepath {m.get('basepath') or e.get('basepath')} · clés {sorted(m.keys())[:30]}", flush=True)
        roms = [n for n in names if n.lower().rsplit('.', 1)[-1] in ("gb", "gbc", "gba", "nes")]
        if not roms or shown >= 3: continue
        shown += 1
        name = roms[0]; base = m.get("basepath") or e.get("basepath") or ""
        forms = {
            "api/entry": f"{API}/entry/{q(slug)}/{q(name)}",
            "api/entry (chemin tel quel)": f"{API}/entry/{q(slug)}/{urllib.parse.quote(name)}",
            "static": f"https://hh3.gbdev.io/static/{base}/entries/{q(slug)}/{urllib.parse.quote(name)}",
            "static sans base": f"https://hh3.gbdev.io/static/entries/{q(slug)}/{urllib.parse.quote(name)}",
        }
        for label, url in forms.items():
            code, final, size, ctype, head = get(url)
            print(f"      {label:30s} {code} taille={size} type={ctype} début={head[:8].hex()} {'→ ' + final if final != url else ''}", flush=True)
