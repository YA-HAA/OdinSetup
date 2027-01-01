#!/usr/bin/env python3
"""Contrôle des émulateurs du catalogue (information seulement) : télécharge la dernière version de chacun, lit son manifeste Android et dit
si l'écran que GameLauncher.kt ouvre existe encore et accepte d'être ouvert de l'extérieur. Les APK sont seulement lus (aapt2), jamais exécutés.
Usage : check_emulators.py [--json fichier] [identifiant…]"""
import glob, json, os, re, subprocess, sys, tempfile, urllib.parse, urllib.request, zipfile

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..")
SNAP = os.path.join(ROOT, "catalog/src/main/assets/emulators_catalog_snapshot.json")
LAUNCH = os.path.join(ROOT, "catalog/src/main/kotlin/app/odinsetup/library/Library.kt")
UA = {"User-Agent": "OdinSetup-CI"}
TOKEN = os.environ.get("GITHUB_TOKEN", "")
# Applis du catalogue qui lancent des jeux de console (les lanceurs, outils et jeux PC n'ont rien à vérifier ici).
IDS = """aenu.aps3e org.azahar_emu.azahar org.citra.emu org.dolphinemu.dolphinemu com.github.stenzek.duckstation dev.eden.eden_emulator com.flycast.emulator
me.magnum.melonds me.magnum.melonds.nightly me.magnum.melondualds com.virtualapplications.play org.ppsspp.ppsspp 487343354 net.rpcsx xyz.aethersx2.android
xyz.aethersx2.tturnip com.armsx2 com.nanodata.armsx com.armsx3 info.cemu.cemu org.vita3k.emulator com.izzy2lost.x1box com.rfandango.haku_x xendroid.compose
emu.x360mobile.com org.citron.citron_emu dev.lemon.lemon_emulator dev.igawa6.edenduo io.github.gopher64.gopher64 com.joeysretro.joey64""".split()
# Noms d'extras cherchés dans le code : ils disent comment l'appli reçoit un jeu.
EXTRAS = ["AutoStartFile", "bootPath", "iso_uri", "game_uri", "game_dir", "GamePath", "gamePath", "game_path", "isoPath", "iso_path", "romPath", "rom_path", "launch_path", "AppStartParameters",
          "resumeState", "dvd_uri", "dvdUri", "dvdPath", "extra_path", "EXTRA_PATH", "launchGame", "LAUNCH_GAME", "LAUNCH_ROM", "aenu.intent.action.APS3E", "aenu.intent.action.AX360E", "game_source", "GAME_PATH", "EXTRA_GAME"]


LAST, SEEN = [""], []


def req(url, headers=None, timeout=60):
    LAST[0] = url
    h = dict(UA); h.update(headers or {})
    if "api.github.com" in url and TOKEN: h["Authorization"] = "Bearer " + TOKEN
    return urllib.request.urlopen(urllib.request.Request(url, headers=h), timeout=timeout)


def text(url, headers=None): return req(url, headers).read().decode("utf-8", "replace")


def links(url, headers=None):
    body = text(url, headers)
    found = re.findall(r'href="([^"]+)"', body) + re.findall(r'https?://[^\s"\'<>\\]+', body)
    out = [urllib.parse.urljoin(url, u.replace("&amp;", "&")) for u in found]
    SEEN[:] = out
    return out


def best(urls):
    """L'APK 64 bits ARM s'il y en a plusieurs, sinon l'universel, sinon le premier."""
    urls = [u for u in urls if u.lower().split("?")[0].endswith(".apk")]
    for pat in (r"arm64|aarch64|v8a", r"universal"):
        m = [u for u in urls if re.search(pat, u, re.I)]
        if m: return m[0]
    m = [u for u in urls if not re.search(r"x86|armeabi-v7a|armv7", u, re.I)]
    return (m or urls or [None])[0]


def natural(s): return [int(x) if x.isdigit() else x for x in re.split(r"(\d+)", s)]


def resolve(app, settings):
    url = app["url"]
    flt = settings.get("apkFilterRegEx") or ""
    if url.startswith("https://github.com/"):
        repo = "/".join(url.split("/")[3:5])
        for r in json.loads(text(f"https://api.github.com/repos/{repo}/releases?per_page=12")):
            if r["draft"] or (r["prerelease"] and not settings.get("includePrereleases")): continue
            apks = [a["browser_download_url"] for a in r["assets"] if a["name"].endswith(".apk") and (not flt or re.search(flt, a["name"]))]
            if apks: return r["tag_name"], best(apks)
        for r in json.loads(text(f"https://api.github.com/repos/{repo}/releases?per_page=12")):
            apks = [a["browser_download_url"] for a in r["assets"] if a["name"].endswith(".apk") and (not flt or re.search(flt, a["name"]))]
            if apks: return r["tag_name"] + " (pré-version)", best(apks)
        return None, None
    if url.startswith("https://gitlab.com/"):
        proj = urllib.parse.quote(urllib.parse.urlparse(url).path.strip("/"), safe="")
        for r in json.loads(text(f"https://gitlab.com/api/v4/projects/{proj}/releases?per_page=12")):
            found = [l.get("direct_asset_url") or l["url"] for l in r.get("assets", {}).get("links", [])] + re.findall(r"\((/?[^)\s]+\.apk)\)", r.get("description") or "")
            found = [u if u.startswith("http") else url.rstrip("/") + "/" + u.lstrip("/") for u in found]
            if best(found): return r["tag_name"], best(found)
        return None, None
    if app.get("overrideSource") == "Codeberg":
        host = "/".join(url.split("/")[:3]); repo = "/".join(url.split("/")[3:5])
        for r in json.loads(text(f"{host}/api/v1/repos/{repo}/releases?limit=10")):
            apks = [a["browser_download_url"] for a in r["assets"] if a["name"].endswith(".apk") and (not flt or re.search(flt, a["name"]))]
            if apks: return r["tag_name"], best(apks)
        return None, None
    hdr = {}
    for h in settings.get("requestHeader") or []:
        k, _, v = h["requestHeader"].partition(":")
        hdr[k.strip()] = v.strip()
    page = url
    for step in settings.get("intermediateLink") or []:
        c = sorted({u for u in links(page, hdr) if re.search(step["customLinkFilterRegex"], u)}, key=natural)
        if not c: return None, None
        page = c[-1]
    want = settings.get("customLinkFilterRegex") or r"\.apk$"
    c = sorted({u for u in links(page, hdr) if re.search(want, u)}, key=natural)
    if not c: return None, None
    return "page web", c[-1]


def manifest(aapt, apk):
    """Écrans du manifeste : nom → (exporté, actions, types de données)."""
    out = subprocess.run([aapt, "dump", "xmltree", "--file", "AndroidManifest.xml", apk], capture_output=True, text=True).stdout
    pkg = re.search(r'A: package="([^"]+)"', out); ver = re.search(r'versionName\([^)]*\)="([^"]*)"', out)
    acts, cur, stack = {}, None, []
    for line in out.splitlines():
        m = re.match(r"(\s*)E: (\S+)", line)
        if m:
            ind, tag = len(m.group(1)), m.group(2)
            while stack and stack[-1][0] >= ind: stack.pop()
            stack.append((ind, tag))
            tags = [t for _, t in stack]
            if tag in ("activity", "activity-alias"): cur = {"name": None, "exported": None, "actions": [], "data": []}
            elif not any(t in ("activity", "activity-alias") for t in tags): cur = None
            continue
        if cur is None or not stack: continue
        tag = stack[-1][1]
        a = re.match(r'\s*A: (?:http://schemas\.android\.com/apk/res/android:)?([A-Za-z]+)(?:\([^)]*\))?=(.*)$', line)
        if not a: continue
        k, v = a.group(1), a.group(2).split(" (Raw")[0].strip().strip('"')
        if tag in ("activity", "activity-alias"):
            if k == "name": cur["name"] = v; acts[v] = cur
            if k == "exported": cur["exported"] = v.lower() in ("true", "0xffffffff", "-1")
        elif tag == "action" and k == "name": cur["actions"].append(v)
        elif tag == "data": cur["data"].append(f"{k}={v}")
    return (pkg.group(1) if pkg else "?"), (ver.group(1) if ver else "?"), acts


def main():
    args = sys.argv[1:]
    out_json = args[args.index("--json") + 1] if "--json" in args else None
    only = [a for a in args if a != "--json" and a != out_json]
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or ""
    aapt = sorted(glob.glob(sdk + "/build-tools/*/aapt2"), key=natural)[-1]
    apps = {a["id"]: a for a in json.load(open(SNAP, encoding="utf-8"))["apps"]}
    src = open(LAUNCH, encoding="utf-8").read()
    res, bad = {}, 0
    print("=== Émulateurs du catalogue ===", flush=True)
    for i in only or IDS:
        app = apps.get(i)
        if not app: print(f"  {i} : absent du catalogue", flush=True); continue
        s = app.get("additionalSettings"); s = json.loads(s) if isinstance(s, str) else (s or {})
        try:
            tag, url = resolve(app, s)
            if not url: print(f"  ?? {app['name']} ({i}) : aucun APK trouvé", flush=True); continue
            with tempfile.TemporaryDirectory() as d:
                f = os.path.join(d, "a.apk")
                with req(url, {"User-Agent": "Obtainium/1.0"} if "github" not in url else None, 300) as r, open(f, "wb") as o:
                    while True:
                        b = r.read(1 << 20)
                        if not b: break
                        o.write(b)
                size = os.path.getsize(f)
                pkg, ver, acts = manifest(aapt, f)
                strings = set()
                with zipfile.ZipFile(f) as z:
                    for n in z.namelist():
                        if re.fullmatch(r"classes\d*\.dex", n):
                            blob = z.read(n)
                            strings |= {e for e in EXTRAS if re.search(rb"(?<![A-Za-z0-9_.])" + re.escape(e.encode()) + rb"\x00", blob)}
        except Exception as e:
            print(f"  ?? {app['name']} ({i}) : {type(e).__name__} {str(e)[:120]} · {getattr(e, 'url', '') or LAST[0]}", flush=True)
            if only: print("       liens de la page : " + " | ".join(sorted({u for u in SEEN if re.search(r"apk|download|release", u, re.I)})[:25]), flush=True)
            continue
        known = f'"{pkg}' in src
        print(f"  == {app['name']} · {pkg} {ver} · {tag} · {size // 1048576} Mo · {'connu du lanceur' if known else 'PAS DANS LE LANCEUR'}", flush=True)
        for n, a in sorted(acts.items()):
            game = [x for x in a["actions"] if not x.startswith("android.hardware")]
            if not a["exported"] and not game: continue
            if re.search(r"leakcanary|androidx\.|google\.android|documentfile", n): continue
            print(f"       {'ouvert ' if a['exported'] else 'fermé  '} {n}  {' '.join(game)}  {' '.join(sorted(set(a['data'])))[:300]}", flush=True)
        print(f"       extras vus dans le code : {', '.join(sorted(strings)) or 'aucun'}", flush=True)
        res[i] = {"package": pkg, "version": ver, "activities": acts, "extras": sorted(strings)}
        # Écrans que le lanceur ouvre chez cet émulateur : existent-ils, et sont-ils ouverts aux autres applis ?
        for act in sorted(set(re.findall(r'"([A-Za-z0-9_.]*Activity|[A-Za-z0-9_.]*Emulator|com\.armsx2\.Main)"', src))):
            full = pkg + act if act.startswith(".") else act
            if full in acts and not acts[full]["exported"]: print(f"       ATTENTION : {full} n'est pas ouvert aux autres applis", flush=True); bad += 1
    if out_json: json.dump(res, open(out_json, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    print(f"=== {len(res)} APK lus sur {len(only or IDS)} ===", flush=True)


if __name__ == "__main__": main()
