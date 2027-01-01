#!/usr/bin/env python3
"""Scénario de test complet dans l'émulateur : vrais appuis (tactile, touches de manette), contrôle de ce qui est affiché et des plantages."""
import os, re, subprocess, sys, time, zipfile
sys.path.insert(0, os.path.dirname(__file__))
import ui

PKG = "app.odinsetup"; ACT = f"{PKG}/{PKG}.app.MainActivity"; ROMS = "/sdcard/Gaming/Roms"
fails = []; step_n = 0; T0 = time.time()

def sh(cmd, timeout=60):
    try: return subprocess.run(["adb", "shell", cmd], capture_output=True, text=True, errors="replace", stdin=subprocess.DEVNULL, timeout=timeout).stdout
    except subprocess.TimeoutExpired: return ""
def step(t):
    global step_n; step_n += 1
    print(f"\n=== Étape {step_n} (+{int(time.time()-T0)} s) : {t}", flush=True)
def ok(m): print("  OK   ", m, flush=True)
def ko(m):
    print("  ÉCHEC", m, flush=True); fails.append(f"étape {step_n} : {m}")
def info(m): print("  ·", m, flush=True)
def key(*ks, pause=0.7):
    for k in ks: sh(f"input keyevent KEYCODE_{k}"); time.sleep(pause)
def scr(title=None):
    ns = ui.nodes(ui.dump())
    # Fenêtre système « l'accueil Android ne répond pas » (émulateur lent) : on la ferme, elle n'a rien à voir avec l'appli.
    for _ in range(3):
        w = [n for n in ns if "isn't responding" in n["text"] and PKG not in n["text"] and "Odin" not in n["text"]]
        if not w: break
        b = [n for n in ns if n["text"] in ("Wait", "Close app")]
        if b: tapn(b[0]); print("  · fenêtre système fermée :", w[0]["text"], flush=True)
        time.sleep(2); ns = ui.nodes(ui.dump())
    if title is not None:
        print(f"  --- écran {title} ({len(ns)} éléments) : " + " | ".join(n["text"][:60].replace("\n", " ⏎ ") for n in ns), flush=True)
    return ns
def has(ns, pat): return [n for n in ns if re.search(pat, n["text"], re.I)]
def tapn(n): sh(f"input tap {n['cx']} {n['cy']}")
def tap(pat, secs=8, ns=None):
    f = has(ns, pat) if ns is not None else ui.wait(pat, secs)
    if not f: return False
    tapn(f[0]); time.sleep(1.5); return True
def expect(pat, secs=12, what=None):
    f = ui.wait(pat, secs)
    if f: ok(f"affiché : {what or pat}")
    else: ko(f"pas affiché : {what or pat}"); scr("(au moment de l'échec)")
    return f
def nocrash(what):
    c = subprocess.run(["adb", "logcat", "-d", "-b", "crash"], capture_output=True, text=True, errors="replace").stdout
    # Seuls les plantages de l'appli comptent : l'outil de lecture d'écran (uiautomator) plante parfois tout seul quand l'écran change pendant qu'il le lit.
    if "FATAL EXCEPTION" in c and f"Process: {PKG}" in c:
        ko(f"plantage ({what})"); print("\n".join(c.splitlines()[:45])); subprocess.run(["adb", "logcat", "-c", "-b", "crash"]); return False
    if f"ANR in {PKG}" in subprocess.run(["adb", "logcat", "-d", "-s", "ActivityManager:E"], capture_output=True, text=True, errors="replace").stdout:
        ko(f"appli bloquée, ANR ({what})"); subprocess.run(["adb", "logcat", "-c"]); return False
    if not sh(f"pidof {PKG}").strip(): ko(f"l'appli ne tourne plus ({what})"); return False
    ok(f"pas de plantage ({what})"); return True
def shot_ci(label):
    """Capture d'écran réduite, écrite dans le journal en base64 (ligne @@IMG) : c'est le seul moyen de voir l'écran depuis le CI."""
    try:
        import base64, io
        from PIL import Image
        r = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=30)
        png = r.stdout
        if not png.startswith(b"\x89PNG"):
            global shot_fails
            shot_fails = globals().get("shot_fails", 0) + 1
            print(f"  · capture impossible ({len(png)} octets) : {png[:120]!r} {r.stderr[:200]!r}", flush=True)
            if shot_fails == 2:
                # L'émulateur ne répond plus : on montre ses derniers messages (journal Android tenu en continu) et ceux de la machine.
                try:
                    tail = open("/tmp/logcat.txt", errors="replace").read().splitlines()[-400:]
                    keep = [l for l in tail if re.search(r"Fatal|FATAL|signal|SIG|died|crash|OutOfMemory|lowmemory|lmkd|Abort|abort|E/|swiftshader|EGL|gralloc|" + PKG, l)]
                    print("  --- derniers messages Android :\n" + "\n".join(l[:260] for l in keep[-70:]), flush=True)
                    print("  --- toute fin du journal :\n" + "\n".join(l[:260] for l in tail[-25:]), flush=True)
                except Exception as e: print("  · journal Android illisible :", e)
                try: print("  --- machine :\n" + subprocess.run("sudo dmesg | tail -n 25; free -m | head -3", shell=True, capture_output=True, text=True, timeout=20).stdout[-3000:], flush=True)
                except Exception as e: print("  · dmesg illisible :", e)
            if shot_fails >= 3: print("=========== RÉSULTAT : arrêt, l'écran ne répond plus ==========="); sys.exit(1)
            return
        im = Image.open(io.BytesIO(png)).convert("RGB"); im.thumbnail((760, 760))
        b = io.BytesIO(); im.save(b, "JPEG", quality=55)
        print(f"@@IMG {label}|" + base64.b64encode(b.getvalue()).decode(), flush=True)
    except Exception as e:
        print("  · capture impossible :", e, flush=True)
def brightness(n):
    """Luminosité moyenne (0 à 255) autour du centre d'un élément, lue sur une capture d'écran ; None si la capture échoue."""
    try:
        import io
        from PIL import Image
        png = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=30).stdout
        im = Image.open(io.BytesIO(png)).convert("L")
        x, y = n["cx"], n["cy"]; box = im.crop((max(0, x - n["w"] // 2 + 4), max(0, y - n["h"] // 2 + 2), x + n["w"] // 2 - 4, y + n["h"] // 2 - 2))
        px = list(box.getdata())
        return int(sum(px) / max(1, len(px)))
    except Exception as e:
        print("  · capture impossible :", e, flush=True); return None
def close_diag(wait=8):
    """Ferme le diagnostic de lancement s'il s'affiche dans les secondes qui viennent ; renvoie l'écran lu avec lui, ou None."""
    t = time.time()
    while time.time() - t < wait:
        cur = scr()
        if has(cur, "^LE JEU NE S'EST PAS LANCÉ$"):
            tap("^Fermer$", 3, ns=cur); time.sleep(1); return cur
        time.sleep(1)
    return None
def swipe_up(): sh("input swipe 960 820 960 430 300"); time.sleep(1.2)
def swipe_down(): sh("input swipe 960 430 960 820 300"); time.sleep(1.2)
def find_scroll(pat, tries=6):
    """Cherche un texte en descendant dans la page ; renvoie (éléments trouvés, écran lu)."""
    for _ in range(tries):
        cur = scr(); f = has(cur, pat)
        if f: return f, cur
        swipe_up()
    return [], scr()
def outil_liste(pat, secs=6):
    """Mode liste : les outils (Actualiser, Analyser les ROMs…) sont rangés dans le menu rond à droite des consoles."""
    if not tap("^Outils de la liste$", secs): return False
    time.sleep(0.8)
    if tap(pat, 5): return True
    key("BACK"); time.sleep(0.8); return False
def hide_ime():
    # Clavier à l'écran ouvert : Retour le ferme (sans clavier, Retour quitterait les outils : on ne l'envoie donc que s'il est là).
    if "mInputShown=true" in sh("dumpsys input_method"): key("BACK"); time.sleep(1)
def front(): sh(f"am start -n {ACT}"); time.sleep(2)
def title(ns):
    for i, n in enumerate(ns):
        if n["text"] == "Retour aux consoles" and i + 1 < len(ns): return ns[i + 1]["text"]
    return None
def pos(ns):
    for n in ns:
        m = re.match(r"(\d+) sur (\d+)", n["text"])
        if m: return int(m.group(1)), int(m.group(2))
    return None
# Le premier écran du mode console : le bouton de la console du milieu (« Voir les 8 jeux »).
HUB = r"^Voir (les \d+ jeux|le jeu)$"
def affichage(choix):
    """Mode console : la présentation des jeux (Carrousel, Grille, Liste) et le style se choisissent dans la fenêtre « Affichage »."""
    if not tap("^Affichage$", 6): return False
    time.sleep(0.8); r = tap(f"^{choix}$", 5); tap("^Fermer$", 5); time.sleep(0.8); return r
def mk(d, name, size=65536):
    os.makedirs(f"/tmp/roms/{d}", exist_ok=True); open(f"/tmp/roms/{d}/{name}", "wb").write(os.urandom(size))
def push(src, dst): subprocess.run(["adb", "push", src, dst], capture_output=True, stdin=subprocess.DEVNULL)

# ---------------------------------------------------------------------------------------------------------------------------------------
def etape_liste():
    # Mode liste : chaque jeu a son rond « i » (fiche), et un appui sur le jeu joue l'insertion avant de le lancer.
    i_btn = has(scr(), "^i$")
    if i_btn:
        tapn(i_btn[0]); time.sleep(2); cur = scr("(liste : fiche ouverte par « i »)"); shot_ci("liste-fiche")
        if has(cur, "^Jouer$") and has(cur, "Ranger dans une collection"): ok("en mode liste, le rond « i » ouvre la fiche du jeu")
        else: ko("en mode liste, « i » n'ouvre pas la fiche")
        key("BACK"); time.sleep(1.5)
    else: ko("en mode liste, aucun bouton de fiche sur les jeux")
    g = has(scr(), r"^(zzessai|Jeu Test GBA \d|Pokemon Rouge|Super Test \d|Test 64|Sonic Test|Disque Test)$")
    if g:
        # L'insertion couvre tout l'écran d'un voile presque noir : l'onglet « Jeux », orange vif d'habitude, s'éteint.
        # (Lire l'écran prend plus longtemps que l'animation : on regarde donc une capture, prise tout de suite.)
        hide_ime(); cur = scr(); g = has(cur, r"^(zzessai|Jeu Test GBA \d|Pokemon Rouge|Super Test \d|Test 64|Sonic Test|Disque Test)$") or g
        if "mInputShown=true" in sh("dumpsys input_method"): ko("le clavier reste ouvert par-dessus la liste après la fiche")
        tab = has(cur, "^Jeux$")
        before = brightness(tab[0]) if tab else None
        tapn(g[0]); time.sleep(0.9)
        during = brightness(tab[0]) if tab else None
        shot_ci("liste-insertion")
        info(f"onglet Jeux : luminosité {before} avant l'appui, {during} pendant")
        if before is not None and during is not None and before > 90 and during < before * 0.35: ok("en mode liste, un appui sur le jeu joue l'insertion")
        else: ko("en mode liste, pas d'insertion avant le lancement"); scr("(liste, après appui sur un jeu)")
        time.sleep(5); d = close_diag(12)
        if d: ok("après l'insertion le jeu est lancé (ici sans émulateur : le diagnostic s'affiche)")
        else: info("pas de diagnostic après l'insertion"); front()
        nocrash("insertion depuis la liste")
    else: ko("aucun jeu connu à toucher dans la liste")


def etape_tri():
    """Liste : appui long = sélection ; mettre de côté puis remettre ; corbeille puis retour ; onglet « À vérifier »."""
    n0 = has(scr(), r"^Tout \(\d+\)$"); total = int(re.findall(r"\d+", n0[0]["text"])[0]) if n0 else 0
    c = has(scr(), r"^À vérifier \(\d+\)$")
    if c:
        tapn(c[0]); time.sleep(1.5); cur = scr("(à vérifier)"); shot_ci("liste-a-verifier")
        r = has(cur, r"^Archive Test\.rar$")
        if r: ok("« À vérifier » montre le fichier que l'appli ne peut pas lire, avec sa raison")
        else: ko("« À vérifier » ne montre pas l'archive posée dans le dossier PS2")
        if r:
            tapn(r[0]); time.sleep(1.2); cur = scr("(fichier non lu)")
            if has(cur, "^Fichier non lu$"): ok("un appui explique le problème du fichier")
            else: ko("pas d'explication pour le fichier non lu")
            tap("^Fermer$", 3) or key("BACK"); time.sleep(1)
        tap(r"^Tout \(\d+\)$", 5); time.sleep(1)
    else: ko("pas de pastille « À vérifier » alors qu'un fichier .rar n'est pas lisible")
    def jeu(): return has(scr(), r"^(Jeu Test GBA \d|Super Test \d)$")
    g = jeu()
    if len(g) < 2:  # Le tri n'est pas jugé sur la hauteur des bandeaux : on descend un peu (la densité a son propre contrôle).
        info("peu de jeux visibles en haut de liste, on descend"); sh("input swipe 900 800 900 500 400"); time.sleep(1.2); g = jeu()
    if len(g) < 2: ko("pas assez de jeux visibles pour essayer le tri"); return
    name = g[0]["text"]
    sh(f"input swipe {g[0]['cx']} {g[0]['cy']} {g[0]['cx']} {g[0]['cy']} 900"); time.sleep(1.2); cur = scr("(sélection)"); shot_ci("liste-selection")
    if has(cur, "^Mettre de côté$") and has(cur, "^Supprimer$") and has(cur, "^1$"): ok("un appui long coche le jeu et propose quoi en faire")
    else: ko("l'appui long ne passe pas en mode sélection"); return
    tap("^Mettre de côté$", 4, ns=cur); time.sleep(2); cur = scr("(après « Mettre de côté »)")
    if has(cur, rf"^Tout \({total - 1}\)$") and not has(cur, f"^{re.escape(name)}$"): ok(f"« {name} » quitte la liste")
    else: ko("le jeu mis de côté est encore dans la liste")
    f = has(cur, r"^Mis de côté \(1\)$")
    if not f:
        row = has(cur, r"^Tout \(\d+\)$"); y = row[0]["cy"] if row else 200
        for _ in range(5):
            sh(f"input swipe 1500 {y} 500 {y} 300"); time.sleep(0.8); f = has(scr(), r"^Mis de côté \(1\)$")
            if f: break
    if f:
        tapn(f[0]); time.sleep(1.5); cur = scr("(mis de côté)"); g = has(cur, f"^{re.escape(name)}$")
        if g:
            sh(f"input swipe {g[0]['cx']} {g[0]['cy']} {g[0]['cx']} {g[0]['cy']} 900"); time.sleep(1.2)
            if tap("^Remettre$", 4): time.sleep(2); ok("le jeu mis de côté se remet")
            else: ko("bouton « Remettre » introuvable")
        else: ko("le jeu n'est pas dans « Mis de côté »")
    else: ko("pastille « Mis de côté (1) » introuvable")
    for _ in range(5):
        if has(scr(), r"^Tout \(\d+\)$"): break
        row = has(scr(), r"\(\d+\)$"); y = row[0]["cy"] if row else 200
        sh(f"input swipe 500 {y} 1500 {y} 300"); time.sleep(0.8)
    tap(r"^Tout \(\d+\)$", 5); time.sleep(1.2)
    if has(scr(), rf"^Tout \({total}\)$"): ok("la liste est de nouveau complète")
    else: ko("le compte de jeux n'est pas revenu après « Remettre »")
    # Corbeille : le fichier quitte le dossier de la console, puis revient à sa place.
    g = jeu()
    if not g: ko("plus de jeu visible pour essayer la corbeille"); return
    name = g[0]["text"]; d = "gba" if "GBA" in name else "snes"
    before = sh(f"ls {ROMS}/{d}").split("\n")
    sh(f"input swipe {g[0]['cx']} {g[0]['cy']} {g[0]['cx']} {g[0]['cy']} 900"); time.sleep(1.2); tap("^Supprimer$", 4); time.sleep(2); shot_ci("liste-supprimer")
    if tap("^Mettre à la corbeille$", 4):
        for _ in range(8):
            time.sleep(1.2)
            if has(scr(), rf"^Tout \({total - 1}\)$"): break
        after = sh(f"ls {ROMS}/{d}").split("\n")
        if len(after) == len(before) - 1: ok("le fichier quitte son dossier")
        else: ko(f"corbeille : {len(before)} fichier(s) avant, {len(after)} après")
        if outil_liste("^Corbeille"):
            time.sleep(1.5); cur = scr("(corbeille)"); shot_ci("corbeille")
            if tap("^Tout remettre$|^Remettre$", 4):
                for _ in range(8):
                    time.sleep(1.2)
                    if has(scr(), rf"^Tout \({total}\)$"): break
                tap("^Fermer$", 3)
                if sh(f"ls {ROMS}/{d}").split("\n") == before: ok("la corbeille remet le jeu exactement à sa place")
                else: ko("le jeu n'est pas revenu dans son dossier")
            else: ko("la corbeille ne propose pas de remettre le jeu")
        else: ko("« Corbeille » introuvable dans les outils de la liste")
    else: ko("« Mettre à la corbeille » introuvable"); key("BACK")
    nocrash("tri de la liste")


def etape_accueil():
    """Accueil : toucher un jour de la semaine ouvre son détail ; le temps de jeu vient du journal d'Android."""
    print("  --- journal d'utilisation (format attendu par PlayClock) :\n" + "\n".join("      " + l.strip()[:170] for l in sh(f"dumpsys usagestats 2>/dev/null | grep -F 'package={PKG} ' | grep -E 'type=(ACTIVITY_|MOVE_TO_)' | tail -n 3").splitlines()), flush=True)
    if not tap("^Accueil$", 6): ko("onglet Accueil introuvable"); return
    time.sleep(1.5); ns = scr("(accueil)"); shot_ci("accueil")
    if not has(ns, "^Tes consoles$"): ko("« Tes consoles » n'est pas visible sans défiler sur l'accueil")
    d = has(ns, "^(lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche) .* : ")
    if len(d) == 7: ok("les sept jours de la semaine se touchent")
    else: info(f"jours lus sans défiler : {len(d)}"); f, ns = find_scroll("^(lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche) .* : ", 4); d = f
    if d:
        tapn(d[-1]); time.sleep(1.2); cur = scr("(détail d'un jour)"); shot_ci("accueil-jour")
        if has(cur, "^Fermer$") and has(cur, "de jeu|Pas de partie"): ok("toucher un jour ouvre son détail")
        else: ko("toucher un jour n'ouvre rien")
        tap("^Fermer$", 4)
    else: ko("aucun jour à toucher dans « Ta semaine »")
    for _ in range(3): swipe_down()
    nocrash("accueil")


def etape_emulateurs():
    """Découvrir › Émulateurs : catalogue par console, détail d'une appli, pack, actualisation."""
    tap("^Découvrir$", 6)
    if not tap("^Émulateurs$", 6): ko("sous-menu Émulateurs introuvable"); return
    time.sleep(2); ns = scr("(émulateurs)"); shot_ci("emulateurs")
    if has(ns, "^Pour tes consoles$") and has(ns, "^Installer ") and has(ns, r"installée?s? sur \d+$"): ok("les émulateurs de tes consoles sont proposés, chacun avec son bouton")
    else: ko("écran Émulateurs incomplet")
    r = has(ns, "^(ARMSX1|mGBA|RetroArch|NetherSX2|ARMSX2)$")
    if r:
        tapn(r[0]); time.sleep(1.5); cur = scr("(détail d'un émulateur)"); shot_ci("emulateur-detail")
        if has(cur, "^Installer$") and has(cur, "^Page de l'auteur$") and has(cur, "pas installé"): ok("toucher un émulateur montre à quoi il sert et ses actions")
        else: ko("détail d'un émulateur incomplet")
        tap("^Fermer$", 4); time.sleep(1)
    else: ko("aucun émulateur connu à l'écran")
    if tap("^Tout$", 5):
        time.sleep(1.2); cur = scr("(catalogue entier)")
        if tap("^Rétro seul$", 4, ns=cur):
            time.sleep(1.2); cur = scr("(pack)"); shot_ci("emulateurs-pack")
            if has(cur, r"^Installer \(\d+\)$") and has(cur, "^à installer$"): ok("un pack montre ce qu'il va installer avant de le faire")
            else: ko("fenêtre du pack incomplète")
            tap("^Annuler$", 4) or key("BACK"); time.sleep(1)
        else: ko("les packs ne sont pas proposés dans « Tout »")
    if tap("^Actualiser$", 5):
        for _ in range(15):
            time.sleep(2); cur = scr(); m = has(cur, "^Catalogue à jour|^Pas de réponse|n'a pas répondu")
            if m: break
        if m: info("actualisation : " + m[0]["text"][:120])
        else: ko("l'actualisation du catalogue ne rend pas de réponse")
    nocrash("émulateurs")


def etape_reglages():
    seen = {}
    allt = []
    m = re.search(r"cur=(\d+)x(\d+)", sh("dumpsys window displays")); W, H = (int(m.group(1)), int(m.group(2))) if m else (1080, 2340)
    info(f"écran : {W} × {H}")
    CATS = ("Démarrage et Shizuku", "Bibliothèque", "Images et fiches des jeux", "Comptes et clés", "Émulateurs et configs", "Apparence", "Mon PC et autre appareil", "Test, diagnostic et mise à jour", "Crédits et licence")
    ns = scr("(Réglages, menu)"); shot_ci("reglages-menu")
    if all(has(ns, f"^{re.escape(c)}$") for c in CATS[:4]): ok("les réglages s'ouvrent sur leur menu de catégories")
    else: ko("menu des réglages incomplet")
    for cat in CATS:
        f, _cur = find_scroll(f"^{re.escape(cat)}$", 4)
        if not f: ko(f"catégorie « {cat} » introuvable dans les réglages"); scr("(catégorie introuvable)"); continue
        tapn(f[0]); time.sleep(2); stale = 0
        if not has(scr(), "^‹ Réglages$"): ko(f"« {cat} » ne s'ouvre pas"); continue
        for i in range(25):
            ns = scr(); new = [n["text"] for n in ns if n["text"] not in allt]; allt += new
            f = has(ns, "Mot de passe développeur")
            if f and "secret" not in seen:
                tapn(f[0]); time.sleep(1); sh("input text Zz9secretZz"); time.sleep(1.5); ns2 = scr()
                if has(ns2, "Zz9secretZz"): ko("le mot de passe tapé est affiché en clair")
                else: ok("le mot de passe tapé est masqué")
                if has(ns2, "^Voir$"): ok("bouton « Voir » présent")
                key(*["DEL"] * 12, pause=0.12); hide_ime(); seen["secret"] = 1
            b = has(ns, "^Récupérer ce qui manque$")
            if b and "dl" not in seen:
                tapn(b[0]); time.sleep(3); scr("(après « Récupérer ce qui manque » sans compte)"); nocrash("téléchargement sans compte"); seen["dl"] = 1
                s = has(scr(), "^Arrêter"); 
                if s: tapn(s[0]); time.sleep(1)
            b = has(ns, "^Lancer l'auto-test$")
            if b and "autotest" not in seen:
                seen["autotest"] = 1
                c = has(ns, "^Joindre des captures")
                if c: sh(f"input tap {c[0]['cx'] - c[0]['w'] // 2 - 40} {c[0]['cy']}"); time.sleep(0.8); info("case « captures » cochée")
                else: ko("case « Joindre des captures » introuvable")
                tapn(b[0]); info("auto-test lancé")
                # Pendant la phase « captures », l'appli montre le ruban, les vues et l'insertion au ralenti : on photographie l'écran toutes les 2 s.
                seen_demo = False
                for k in range(45):
                    shot_ci(f"demo-{k:02d}")
                    if k % 3 == 2:
                        cur = scr()
                        if has(cur, "Test de la manette"): break
                        if has(cur, "Insertion"): seen_demo = True
                    time.sleep(1.2)
                if seen_demo: ok("la démonstration d'insertion s'est jouée pendant les captures")
                else: info("écran « Insertion » non vu pendant les captures (entre deux relevés ?)")
                if ui.wait("Test de la manette", 120): ok("l'auto-test arrive au test de manette")
                else: ko("l'auto-test n'arrive pas au test de manette"); scr("(auto-test bloqué)")
                key("BUTTON_A", "BUTTON_B", "BUTTON_X", "BUTTON_Y", "BUTTON_L1", "BUTTON_R1", "DPAD_UP", "DPAD_DOWN", "DPAD_LEFT", "DPAD_RIGHT", pause=0.1)
                if ui.wait("Question 1", 15): ok("tous les boutons reçus : passage aux questions")
                else: ko("le test de manette ne se termine pas après tous les boutons"); scr("(test de manette)")
                sh("input tap 960 400"); sh("input tap 960 400")   # appuis parasites juste après le changement d'écran : ne doivent répondre à rien
                if has(scr(), "^Question 1 / 4$"): ok("un double appui ne saute pas de question")
                else: ko("la première question a été sautée")
                for a in ("^Oui", "^Oui", "^Non", "^Je ne sais pas"): tap(a, 8)
                if ui.wait("^Auto-test terminé$", 15): ok("l'auto-test affiche son résultat en plein écran")
                else: ko("pas de résultat d'auto-test")
                scr("(fin d'auto-test)"); key("BUTTON_B"); time.sleep(1.5)
                if has(scr(), "^Auto-test terminé$"): ko("B ne ferme pas le résultat")
                else: ok("B ferme le résultat")
                rep = sh(f"run-as {PKG} sh -c 'cat files/last_selftest.log'"); print("  --- rapport d'auto-test :\n" + "\n".join("      " + l for l in rep.splitlines()), flush=True)
                for w in ("✓ Shizuku", "✓ Bibliothèque : 17 jeu", "✓ Lecture par Shizuku : 17", "✓ Lecture directe : 17", "✗ Émulateurs : aucun émulateur installé", "✓ Musique : 2 piste", "✓ Boutons de la manette : tous reçus", "✗ Ton avis", "✓ Ton avis", "Je ne sais pas"):
                    if w in rep: ok(f"rapport : {w}")
                    else: ko(f"rapport sans « {w} »")
                nocrash("auto-test"); new = ["suite"]
            # Fin de page : trois relevés de suite sans rien de nouveau (un seul ne suffit pas, la page peut être revenue en haut après l'auto-test).
            stale = 0 if new else stale + 1
            if stale >= 3: break
            sh(f"input swipe {W//2} {int(H*0.78)} {W//2} {int(H*0.30)} 400"); time.sleep(1)
        nocrash(f"réglages : {cat}")
        # Le retour « ‹ Réglages » reste en haut de l'écran, où qu'on soit dans la page.
        if not tap("^‹ Réglages$", 4): ko(f"pas de retour « ‹ Réglages » dans « {cat} »"); key("BACK"); time.sleep(1.2)
        if not has(scr(), "^‹ Atelier$"): ko(f"« ‹ Réglages » ne ramène pas au menu des réglages depuis « {cat} »"); scr("(après ‹ Réglages)")
    print("  --- tout Réglages : " + " | ".join(t[:70].replace("\n", " ⏎ ") for t in allt), flush=True)
    for w, pat in (("lecture directe des fichiers", "Lecture directe des fichiers"), ("musique d'ambiance", "Musique d'ambiance"), ("vidéos d'aperçu", "Vidéos d'aperçu des jeux"), ("crédits", "Crédits")):
        if any(re.search(pat, t) for t in allt): ok(f"section présente : {w}")
        else: ko(f"section absente : {w}")
    d = [t for t in allt if "Lecture directe" in t or re.search(r"\bactive\b|inactive", t)]
    info(f"état de la lecture directe : {d}")
    nocrash("réglages")



def etape_telephone():
    sh("wm size 1080x2400"); sh("wm density 440"); time.sleep(7); front(); time.sleep(3)
    PW, PH = 1080, 2400
    def p_up(): sh(f"input swipe {PW//2} {int(PH*0.72)} {PW//2} {int(PH*0.34)} 300"); time.sleep(1.2)
    def inside(n): return n["cx"] - n["w"] // 2 >= 0 and n["cx"] + n["w"] // 2 <= PW and n["w"] > 60
    try:
        # Mode console (plein écran, sans onglets) : on revient d'abord à la liste.
        cur = scr("(téléphone : à l'arrivée)")
        if not has(cur, "^Accueil$"):
            if has(cur, "jeux trouvés"): key("BUTTON_B"); time.sleep(1)
            if not tap("^Mode liste$", 4): key("BUTTON_B"); time.sleep(1); tap("^Mode liste$", 4)
        if tap("^Accueil$", 8):
            time.sleep(2); ns = scr("(téléphone : accueil)"); shot_ci("tel-accueil")
            r = has(ns, "^Reprendre la partie$"); a = has(ns, "^Tous mes jeux$")
            if r and a and inside(r[0]) and inside(a[0]) and r[0]["w"] > PW * 0.6 and a[0]["cy"] > r[0]["cy"]:
                ok(f"téléphone : « Reprendre la partie » et « Tous mes jeux » sont entiers, l'un sous l'autre ({r[0]['w']} px de large sur {PW})")
            elif r and a: ko(f"téléphone : boutons de reprise mal placés ({r[0]} / {a[0]})")
            else: info("téléphone : pas de jeu récent, la carte de reprise n'est pas affichée")
            p_up(); p_up(); shot_ci("tel-accueil-bas")
        else: ko("téléphone : onglet Accueil introuvable")
        if tap("^Jeux$", 6):
            time.sleep(2); ns = scr()
            if not has(ns, "^Mode console$"): tap("^Mode liste$", 5); time.sleep(1.5)
            ns = scr("(téléphone : jeux, liste)"); shot_ci("tel-jeux-liste")
            if has(ns, "^i$") and has(ns, "^Mode console$"): ok("téléphone : la liste des jeux montre ses boutons de fiche")
            else: ko("téléphone : liste des jeux incomplète")
            i_btn = has(ns, "^i$")
            if i_btn:
                tapn(i_btn[0]); time.sleep(2); cur = scr("(téléphone : fiche)"); shot_ci("tel-fiche")
                j = has(cur, "^Jouer$")
                if j and inside(j[0]): ok("téléphone : la fiche s'ouvre, « Jouer » est entier")
                else: ko("téléphone : fiche du jeu incomplète")
                key("BACK"); time.sleep(1.5)
            if tap("^Mode console$", 5):
                time.sleep(2.5)
                if has(scr(), "jeux trouvés"): key("BUTTON_B"); time.sleep(1)
                hub = scr("(téléphone : les consoles)"); shot_ci("tel-console-ruban")
                v = has(hub, HUB)
                if v and inside(v[0]) and v[0]["w"] > PW * 0.6: ok("téléphone : la console du milieu a son bouton sur toute la largeur")
                else: ko("téléphone : bouton « Voir les jeux » absent ou coupé")
                # Le doigt change de console ; une vignette du bas y saute directement.
                sh(f"input swipe {int(PW*0.8)} {int(PH*0.3)} {int(PW*0.2)} {int(PH*0.3)} 250"); time.sleep(1.5); shot_ci("tel-console-ruban2")
                if tap("^Game Boy Advance$", 4): time.sleep(1.5); shot_ci("tel-console-gba")
                if v: tap(HUB, 5)
                time.sleep(2.5); cur = scr("(téléphone : une console)"); shot_ci("tel-console")
                j = has(cur, "^Jouer$")
                if has(cur, "^Fiche du jeu$") and j and inside(j[0]): ok("téléphone : en mode console, « Jouer » et « Fiche du jeu » sont là")
                else: ko("téléphone : pas de bouton « Jouer » ou « Fiche du jeu » en mode console")
                if tap("^Affichage$", 5): time.sleep(1); shot_ci("tel-affichage"); tap("^Grille$", 4); tap("^Fermer$", 4); time.sleep(1.5); shot_ci("tel-grille"); affichage("Carrousel")
                tap("^Retour aux consoles$", 5); time.sleep(1); tap("^Mode liste$", 5)
        else: ko("téléphone : onglet Jeux introuvable")
        for m, subs in (("Ports", ("Recomp et décomp", "Jeux PC")), ("Découvrir", ("À la une", "Émulateurs", "Mes applis", "Homebrew", "Mods et packs", "Thèmes", "Listes GitHub")), ("Atelier", ("À régler", "Appareil et profils", "Installation", "Optimisation", "Réglages"))):
            if not tap(f"^{m}$", 6): ko(f"téléphone : onglet {m} introuvable"); continue
            if m == "Atelier": time.sleep(1.5); shot_ci("tel-atelier-menu")
            for t in subs:
                if m == "Atelier": tap("^Atelier$", 5)
                f, y = [], None
                for _ in range(4):
                    cur = scr(); f = has(cur, f"^{re.escape(t)}$")
                    if f: break
                    # Le sous-menu peut être plus loin dans la rangée : on la fait glisser (à la hauteur de n'importe lequel de ses boutons).
                    bar = has(cur, "^(À la une|Émulateurs|Mes applis|Homebrew|Mods et packs|Listes GitHub|Recomp et décomp|Jeux PC)$")
                    if bar: y = bar[0]["cy"]
                    sh(f"input swipe {int(PW*0.85)} {y or 400} {int(PW*0.3)} {y or 400} 400"); time.sleep(1)
                if not f: ko(f"téléphone : « {t} » introuvable dans {m}"); continue
                tapn(f[0]); time.sleep(2.5); scr(f"(téléphone : {m} › {t})"); shot_ci(f"tel-{m}-{t}".lower().replace(" ", "-")); nocrash(f"téléphone : {m} › {t}")
                if t == "Thèmes":
                    # Un autre thème : le fond doit changer partout, pas seulement l'accent. On remet ensuite celui d'origine.
                    b = has(scr(), "^Appliquer$")
                    if len(b) >= 3:
                        tapn(b[2]); time.sleep(2); shot_ci("tel-theme-autre")
                        if tap("^Accueil$", 5): time.sleep(2); shot_ci("tel-theme-autre-accueil"); tap("^Découvrir$", 5); time.sleep(1.5)
                        if not has(scr(), "^Appliquer$"): tap("^Thèmes$", 5); time.sleep(1.5)
                        b = has(scr(), "^Appliquer$")
                        if b: tapn(b[0]); time.sleep(1.5); ok("téléphone : changement de thème puis retour au thème d'origine")
                    else: ko("téléphone : moins de trois thèmes proposés")
                if t == "Mods et packs": p_up(); p_up(); shot_ci("tel-mods-bas")
                if t == "Émulateurs":
                    p_up(); shot_ci("tel-emulateurs-bas")
                if t == "Installation":
                    for k in range(1, 7):
                        if not tap("^Suivant", 4): break
                        time.sleep(1.5); shot_ci(f"tel-installation-{k}")
                if t == "Réglages":
                    if tap("^Images et fiches des jeux$", 5): time.sleep(2); shot_ci("tel-reglages-images"); key("BACK"); time.sleep(1)
                    if tap("^Comptes et clés$", 5): time.sleep(2); shot_ci("tel-reglages-comptes"); key("BACK"); time.sleep(1)
    finally:
        sh("wm size 1920x1080"); sh("wm density 320"); time.sleep(6); front(); time.sleep(2)
    nocrash("format téléphone")



step("Démarrage sans aucun jeu")
scr()
# Ouverture comme par l'icône ; les retours suivants passent par « am start -n » : l'appli ne doit jamais ouvrir un deuxième écran par-dessus le premier.
sh(f"monkey -p {PKG} -c android.intent.category.LAUNCHER 1"); time.sleep(5)
ns = scr("(premier écran)")
if has(ns, "^Accueil$") and has(ns, "^Jeux$") and has(ns, "^Ports$") and has(ns, "^Découvrir$") and has(ns, "^Atelier$"): ok("les cinq onglets sont là au démarrage")
else: ko("les cinq onglets ne sont pas tous affichés au démarrage")
tap("^Jeux$", 6); ns = scr("(onglet Jeux)")
if has(ns, "^Passer$"): tap("^Passer$", ns=ns); info("écran de bienvenue passé"); ns = scr("(après bienvenue)")
if not has(ns, "^Tes consoles$"): ko("le mode console ne s'affiche pas au démarrage")
nocrash("démarrage à vide")

step("Ajout de 17 jeux factices et de musiques, puis « Actualiser »")
for i in range(1, 9): mk("gba", f"Jeu Test GBA {i} (Europe).gba")
for i in range(1, 5): mk("snes", f"Super Test {i} (USA).sfc")
mk("ps2", "Archive Test.rar", 2048)
mk("gb", "Pokemon Rouge (France).gb"); mk("n64", "Test 64 (Europe).z64"); mk("megadrive", "Sonic Test (Europe).md"); mk("psx", "Disque Test.cue", 200)
QUICK = os.environ.get("QUICK") == "1" or os.path.exists(os.path.join(os.path.dirname(__file__), "quick"))
if QUICK:
    mk("gc", "Jeu Cube.iso")   # passage court : un jeu GameCube en plus, pour voir l'insertion sur une photo de console à couvercle
    # … et un jeu par façon d'entrer dans une console qu'on veut voir sur les vues détourées : volet, tiroir, fente à disque, deux écrans.
    mk("nes", "Trappe Test (Europe).nes"); mk("ps2", "Tiroir Test.iso"); mk("wii", "Fente Test.iso"); mk("nds", "Deux Ecrans (Europe).nds"); mk("switch", "Carte Test.nsp")
os.makedirs("/tmp/roms/arcade", exist_ok=True)
with zipfile.ZipFile("/tmp/roms/arcade/zzessai.zip", "w") as z: z.writestr("zzessai.rom", os.urandom(4096))
sh(f"mkdir -p {ROMS} /sdcard/OdinSetup/Musique"); push("/tmp/roms/.", ROMS + "/")
import math, struct, wave
with wave.open("/tmp/menu.wav", "wb") as w:
    w.setnchannels(1); w.setsampwidth(2); w.setframerate(22050)
    w.writeframes(b"".join(struct.pack("<h", int(6000 * math.sin(i * 440 * 2 * math.pi / 22050))) for i in range(22050 * 40)))
push("/tmp/menu.wav", "/sdcard/OdinSetup/Musique/menu.wav"); push("/tmp/menu.wav", "/sdcard/OdinSetup/Musique/gba.wav"); music = True
# Images factices (aucune vraie jaquette dans le CI) : une jaquette de secours pour tous les jeux, et un disque scanné pour le jeu PlayStation.
try:
    from PIL import Image, ImageDraw
    im = Image.new("RGB", (600, 840), (28, 60, 120)); d = ImageDraw.Draw(im)
    for i in range(0, 840, 60): d.rectangle([0, i, 600, i + 30], fill=(36 + i // 8, 80, 150))
    d.ellipse([150, 250, 450, 550], fill=(240, 190, 60)); d.rectangle([40, 40, 560, 140], fill=(200, 40, 50)); d.rectangle([40, 700, 560, 800], fill=(250, 250, 250))
    im.save("/tmp/jaquette_defaut.png")
    disc = Image.new("RGBA", (600, 600), (0, 0, 0, 0)); d = ImageDraw.Draw(disc)
    d.ellipse([4, 4, 596, 596], fill=(70, 30, 120, 255)); d.pieslice([4, 4, 596, 596], 200, 290, fill=(230, 120, 40, 255)); d.rectangle([330, 250, 560, 300], fill=(255, 255, 255, 255))
    d.ellipse([225, 225, 375, 375], fill=(200, 200, 210, 255)); d.ellipse([262, 262, 338, 338], fill=(0, 0, 0, 0))
    disc.save("/tmp/disque.png")
    # Fausses photos de consoles, aux mêmes proportions que les vraies (couvercle rond de la GameCube, Game Boy Advance penchée), posées
    # là où l'appli range celles de ScreenScraper : elles servent à contrôler l'insertion « sur la vraie console ».
    gc = Image.new("RGBA", (700, 700), (0, 0, 0, 0)); d = ImageDraw.Draw(gc)
    d.polygon([(100, 200), (340, 80), (600, 190), (600, 520), (360, 640), (100, 520)], fill=(98, 80, 170, 255))
    d.polygon([(100, 200), (340, 80), (600, 190), (360, 320)], fill=(120, 100, 196, 255))
    d.ellipse([357 - 105, 209 - 66, 357 + 105, 209 + 66], fill=(84, 68, 150, 255)); d.ellipse([357 - 86, 209 - 52, 357 + 86, 209 + 52], fill=(12, 12, 14, 255))
    d.rectangle([150, 380, 330, 470], fill=(230, 230, 235, 255))
    gc.save("/tmp/console_gc.png")
    body = Image.new("RGBA", (760, 480), (0, 0, 0, 0)); d = ImageDraw.Draw(body)
    d.rounded_rectangle([60, 90, 700, 420], 70, fill=(40, 40, 46, 255)); d.rounded_rectangle([230, 130, 540, 360], 12, fill=(200, 205, 210, 255))
    d.ellipse([600, 220, 650, 270], fill=(210, 210, 215, 255)); d.rectangle([110, 215, 180, 235], fill=(210, 210, 215, 255)); d.rectangle([135, 190, 155, 260], fill=(210, 210, 215, 255))
    body.rotate(-6.5, resample=Image.BICUBIC).save("/tmp/console_gba.png")
    md = Image.new("RGBA", (700, 460), (0, 0, 0, 0)); d = ImageDraw.Draw(md)
    d.polygon([(40, 150), (420, 40), (660, 150), (660, 330), (300, 430), (40, 320)], fill=(34, 34, 38, 255))
    d.ellipse([230, 60, 560, 250], fill=(52, 52, 58, 255)); d.rectangle([290, 118, 500, 136], fill=(8, 8, 10, 255))
    md.save("/tmp/console_megadrive.png")
    # Vues détourées factices (face, dos, tranche d'une portable ; fermée et ouverte d'une console à couvercle), là où l'utilisateur pose les siennes.
    def view(name, size, draw):
        im = Image.new("RGBA", size, (0, 0, 0, 0)); draw(ImageDraw.Draw(im)); im.save(f"/tmp/{name}.png"); push(f"/tmp/{name}.png", f"/sdcard/OdinSetup/Assets/Consoles/{name}.png")
    sh("mkdir -p /sdcard/OdinSetup/Assets/Consoles")
    def gb_face(d): d.rounded_rectangle([0, 0, 609, 999], 40, fill=(205, 203, 195, 255)); d.rectangle([139, 137, 473, 425], fill=(110, 120, 60, 255)); d.ellipse([400, 600, 480, 680], fill=(160, 40, 90, 255))
    def gb_dos(d): d.rounded_rectangle([0, 0, 609, 999], 40, fill=(190, 188, 180, 255)); d.rectangle([110, 0, 500, 232], fill=(150, 148, 142, 255)); d.rectangle([120, 160, 490, 225], fill=(40, 40, 44, 255)); d.rectangle([80, 540, 530, 950], fill=(170, 168, 160, 255))
    def gb_tr(d): d.rounded_rectangle([0, 0, 204, 999], 30, fill=(180, 178, 170, 255)); d.rectangle([110, 180, 150, 300], fill=(30, 30, 32, 255))
    def gc_f(d): d.polygon([(0, 300), (450, 60), (900, 250), (900, 800), (450, 999), (0, 820)], fill=(92, 74, 170, 255)); d.ellipse([261, 281, 621, 471], fill=(20, 20, 24, 255))
    def gc_o(d): gc_f(d); d.ellipse([230, 262, 652, 490], fill=(8, 8, 10, 255)); d.ellipse([421, 361, 461, 391], fill=(170, 170, 180, 255)); d.pieslice([200, 20, 700, 420], 180, 360, fill=(120, 100, 200, 255))
    view("gb_face", (610, 1000), gb_face); view("gb_dos", (610, 1000), gb_dos); view("gb_tranche", (205, 1000), gb_tr)
    def gc_e(d): gc_f(d); d.ellipse([240, 268, 642, 484], fill=(8, 8, 10, 255)); d.pieslice([230, 200, 660, 470], 180, 360, fill=(120, 100, 200, 255))
    def gc_m(d): gc_f(d); d.ellipse([232, 264, 650, 488], fill=(8, 8, 10, 255)); d.pieslice([210, 110, 690, 450], 180, 360, fill=(120, 100, 200, 255))
    view("gc_fermee", (901, 1000), gc_f); view("gc_entrouverte", (901, 1000), gc_e); view("gc_mi_ouverte", (901, 1000), gc_m); view("gc_ouverte", (901, 1000), gc_o)
    # Une console factice par façon d'entrer : les repères (fente, tiroir, écran) sont dessinés là où l'appli les attend pour cette console.
    import math
    def body(d, W, H, col): d.polygon([(0, H * .45), (W * .4, H * .04), (W, H * .3), (W, H * .8), (W * .55, H), (0, H * .85)], fill=col)
    def bar(d, W, H, cx, cy, half, slant, col, t=9):
        a = math.radians(slant); ux, uy = math.cos(a), math.sin(a); x, y = cx * W, cy * H
        d.line([(x - ux * half * W, y - uy * half * W), (x + ux * half * W, y + uy * half * W)], fill=col, width=t)
    def snes(d): body(d, 1023, 702, (176, 176, 182, 255)); bar(d, 1023, 702, .538, .325, .2, 14.7, (60, 60, 66, 255), 22)
    def nes_f(d): body(d, 1100, 699, (200, 198, 190, 255)); d.polygon([(187, 269), (621, 346), (616, 451), (181, 381)], fill=(170, 168, 160, 255))
    def nes_o(d): body(d, 1100, 699, (200, 198, 190, 255)); d.polygon([(187, 269), (621, 346), (616, 451), (181, 381)], fill=(14, 14, 16, 255)); d.polygon([(126, 154), (649, 231), (621, 346), (187, 269)], fill=(214, 212, 204, 255))
    def ps2_f(d): d.polygon([(0, 240), (270, 20), (1114, 190), (1114, 420), (900, 600), (60, 420)], fill=(40, 40, 46, 255)); bar(d, 1114, 665, .525, .64, .17, 7.1, (70, 70, 78, 255), 16)
    def ps2_t(d): d.polygon([(384, 396), (785, 449), (680, 660), (250, 560)], fill=(58, 58, 66, 255)); d.ellipse([518 - 150, 482 - 84, 518 + 150, 482 + 84], fill=(30, 30, 34, 255))
    def ps2_h(d): d.polygon([(368, 352), (802, 410), (802, 444), (368, 389)], fill=(6, 6, 8, 255))
    def wii(d): d.polygon([(40, 80), (200, 20), (460, 40), (460, 560), (300, 695), (60, 640)], fill=(236, 236, 240, 255)); bar(d, 480, 695, .265, .465, .4, 93.5, (30, 30, 34, 255), 12)
    def arcade(d): d.rectangle([40, 0, 400, 733], fill=(34, 30, 28, 255)); d.rectangle([108, 157, 287, 302], fill=(150, 156, 150, 255)); d.rectangle([118, 462, 144, 484], fill=(220, 120, 30, 255))
    def lid(k):
        def f(d):
            d.polygon([(0, 440), (220, 110), (1093, 250), (1093, 560), (700, 743), (30, 600)], fill=(170, 170, 176, 255))
            d.ellipse([563 - 257, 369 - 141, 563 + 257, 369 + 141], fill=(150, 150, 156, 255) if k == 0 else (60, 60, 66, 255))
            if k: d.pieslice([563 - 257, 369 - 141 - 90 * k, 563 + 257, 369 + 141 - 40 * k], 180, 360, fill=(188, 188, 194, 255))
            d.ellipse([847 - 63, 524 - 36, 847 + 63, 524 + 36], fill=(120, 130, 190, 255))
        return f
    def nds_f(d):
        d.rounded_rectangle([0, 0, 961, 520], 30, fill=(196, 198, 204, 255)); d.rounded_rectangle([0, 530, 961, 1063], 30, fill=(186, 188, 194, 255))
        d.rectangle([272, 106, 695, 444], fill=(40, 42, 46, 255)); d.rectangle([274, 596, 693, 904], fill=(40, 42, 46, 255))
    def nds_d(d): d.rounded_rectangle([0, 0, 959, 520], 30, fill=(180, 182, 188, 255)); d.rounded_rectangle([0, 548, 959, 1061], 30, fill=(170, 172, 178, 255)); d.rectangle([340, 520, 620, 552], fill=(30, 30, 34, 255))
    def nds_t(d): d.rounded_rectangle([0, 0, 170, 1063], 20, fill=(160, 162, 168, 255))
    view("snes_vue", (1023, 702), snes); view("nes_fermee", (1100, 699), nes_f); view("nes_ouverte", (1100, 699), nes_o)
    view("ps2_fermee", (1114, 665), ps2_f); view("ps2_tiroir", (1114, 665), ps2_t); view("ps2_trou", (1114, 665), ps2_h)
    view("wii_vue", (480, 695), wii); view("arcade_vue", (402, 733), arcade)
    for k, n in enumerate(("fermee", "entrouverte", "mi_ouverte", "ouverte")): view("psx_" + n, (1093, 743), lid(k))
    view("nds_face", (962, 1064), nds_f); view("nds_dos", (960, 1062), nds_d); view("nds_tranche", (171, 1064), nds_t)
    for n in ("gc", "gba", "megadrive"):
        push(f"/tmp/console_{n}.png", f"/data/local/tmp/console_{n}.png"); sh(f"chmod 644 /data/local/tmp/console_{n}.png")
        sh(f"run-as {PKG} sh -c 'mkdir -p files/supports_ss; cp /data/local/tmp/console_{n}.png files/supports_ss/console_{n}.png'")
    sh("mkdir -p /sdcard/OdinSetup/Assets /sdcard/OdinSetup/Supports/support")
    push("/tmp/jaquette_defaut.png", "/sdcard/OdinSetup/Assets/jaquette_defaut.png")
    if os.environ.get("SCAN") == "1" or os.path.exists(os.path.join(os.path.dirname(__file__), "scan")): push("/tmp/disque.png", "/sdcard/OdinSetup/Supports/support/Disque Test.png")
    # Cartouche « scannée » large, avec de grandes marges transparentes : à l'insertion elle doit quand même avoir la largeur de la fente
    # et son bord bas doit arriver sur la fente (l'image est recadrée sur sa partie visible).
    cart = Image.new("RGBA", (800, 800), (0, 0, 0, 0)); d = ImageDraw.Draw(cart)
    d.rounded_rectangle([150, 280, 650, 580], 18, fill=(90, 96, 110, 255)); d.rectangle([200, 320, 600, 500], fill=(230, 60, 60, 255)); d.rectangle([190, 545, 610, 580], fill=(235, 200, 70, 255))
    cart.save("/tmp/cartouche.png")
    if QUICK:
        for n in ("Super Test 1 (USA)", "Trappe Test (Europe)"): push("/tmp/cartouche.png", f"/sdcard/OdinSetup/Supports/support/{n}.png")
    # Passage court : une Switch factice aussi, pour voir le gros plan sur la fente quand la carte est minuscule.
    def sw_f(d): d.rounded_rectangle([0, 50, 1043, 500], 40, fill=(44, 46, 52, 255)); d.rectangle([219, 109, 825, 438], fill=(16, 16, 20, 255)); d.rectangle([0, 50, 120, 500], fill=(0, 170, 220, 255)); d.rectangle([924, 50, 1043, 500], fill=(240, 70, 60, 255))
    def sw_d(d): d.rounded_rectangle([0, 50, 1044, 500], 40, fill=(52, 54, 60, 255)); d.rectangle([731, 0, 836, 53], fill=(30, 30, 34, 255)); d.rectangle([0, 50, 120, 500], fill=(240, 70, 60, 255)); d.rectangle([925, 50, 1044, 500], fill=(0, 170, 220, 255))
    def sw_t(d): d.rounded_rectangle([0, 50, 122, 500], 30, fill=(0, 150, 200, 255))
    if QUICK: view("switch_face", (1044, 501), sw_f); view("switch_dos", (1045, 501), sw_d); view("switch_tranche", (123, 501), sw_t)
except Exception as e:
    info(f"images factices non créées : {e}")
if not tap("^Actualiser$"): ko("bouton Actualiser introuvable")
expect(r"23 jeux trouvés" if QUICK else r"17 jeux trouvés", 40, "l'écran de bienvenue avec tous les jeux")
nocrash("première lecture du dossier de jeux")

step("Écran de bienvenue à la manette")
key("DPAD_RIGHT", "BUTTON_R1", "DPAD_RIGHT"); ns = scr("(bienvenue après ▶ R1 ▶)")
if has(ns, "jeux trouvés"): ok("la croix et R1 ne font rien derrière l'écran de bienvenue")
else: ko("la manette agit derrière l'écran de bienvenue")
log = sh(f"run-as {PKG} sh -c 'cat files/frontend.log 2>/dev/null'")
if "ouvre la console" in log: ko("une console s'est ouverte derrière l'écran de bienvenue")
key("BUTTON_B"); time.sleep(1.5); ns = scr("(ruban des consoles)"); shot_ci("ruban")
if has(ns, "jeux trouvés"): ko("B ne ferme pas l'écran de bienvenue")
elif has(ns, HUB): ok("B passe l'écran de bienvenue, les consoles s'affichent")
else: ko("après B : ni bienvenue ni ruban")
nocrash("écran de bienvenue")

if os.path.exists(os.path.join(os.path.dirname(__file__), "focus")):
    step("Passage ciblé : liste, réglages, format téléphone")
    tap("^Mode liste$", 8); time.sleep(3); etape_liste(); etape_tri(); etape_accueil()
    tap("^Atelier$", 8); tap("^Réglages$", 8); time.sleep(2); etape_reglages()
    etape_telephone()
    print(f"\n=========== RÉSULTAT : {len(fails)} échec(s) en {int(time.time()-T0)} s ===========")
    for f in fails: print("  -", f)
    sys.exit(1 if fails else 0)
if QUICK:
    # Passage court : seulement la démonstration visuelle de l'auto-test (ruban, vues, insertion), photographiée toutes les 1,5 s.
    step("Passage court : démonstration visuelle")
    tap("^Mode liste$"); tap("^Atelier$", 8); tap("^Réglages$", 8); time.sleep(1.5)
    # La catégorie est en bas du menu : on descend jusqu'à elle au lieu de supposer qu'elle tient à l'écran.
    f, _ = find_scroll(r"^Test, diagnostic et mise à jour$", 5)
    if f: tapn(f[0])
    else: ko("catégorie « Test, diagnostic et mise à jour » introuvable")
    time.sleep(2)
    m = re.search(r"cur=(\d+)x(\d+)", sh("dumpsys window displays")); W, H = (int(m.group(1)), int(m.group(2))) if m else (1920, 1080)
    for i in range(25):
        ns = scr(); b = has(ns, "^Lancer l'auto-test$"); c = has(ns, "^Joindre des captures")
        if b and c:
            sh(f"input tap {c[0]['cx'] - c[0]['w'] // 2 - 40} {c[0]['cy']}"); time.sleep(0.8); tapn(b[0]); break
        sh(f"input swipe {W//2} {int(H*0.78)} {W//2} {int(H*0.30)} 400"); time.sleep(1)
    else: ko("bouton d'auto-test introuvable")
    for k in range(380):
        shot_ci(f"demo-{k:02d}")
        if k % 5 == 4 and has(scr(), "Test de la manette"): break
        time.sleep(0.4)
    nocrash("démonstration visuelle")
    print(f"\n=========== RÉSULTAT : {len(fails)} échec(s) en {int(time.time()-T0)} s ===========")
    sys.exit(1 if fails else 0)

step("Ruban à la manette : ◀ ▶ puis A ouvre, B revient")
seen = set(n["text"] for n in ns)
for _ in range(6):
    key("DPAD_RIGHT"); seen |= set(n["text"] for n in scr())
labels = [s for s in seen if re.search("Game Boy|Super N|Mega Drive|Nintendo 64|PlayStation|Arcade", s)]
info(f"consoles vues en parcourant le ruban : {sorted(labels)}")
if len(labels) < 6: ko(f"seulement {len(labels)} consoles vues sur 7 attendues")
else: ok(f"{len(labels)} consoles dans le ruban")
key("DPAD_LEFT", "DPAD_LEFT", "DPAD_LEFT")
# ▼ descend dans les jeux de la console, ▲ remonte : A doit alors ouvrir la console, pas lancer un jeu.
key("DPAD_DOWN", "DPAD_RIGHT", "DPAD_UP"); shot_ci("consoles"); key("BUTTON_A"); time.sleep(2)
ns = scr("(console ouverte par A)"); shot_ci("console-carrousel")
t1 = title(ns)
if t1: ok(f"A a ouvert « {t1} »")
else: ko("A n'a pas ouvert de console")
nocrash("ouverture d'une console")

step("Dans une console : croix, L2 / R2 pour la console voisine, L1 / R1 pour l'onglet")
p0 = pos(ns); key("DPAD_RIGHT"); ns = scr(); p1 = pos(ns)
if p0 and p1 and (p1[0] != p0[0] or p0[1] == 1): ok(f"▶ change de jeu ({p0} → {p1})")
else: ko(f"▶ ne change pas de jeu ({p0} → {p1})"); scr("(carrousel)")
key("BUTTON_R2"); time.sleep(1); ns = scr(); t2 = title(ns)
if t2 and t2 != t1: ok(f"R2 : « {t1} » → « {t2} », toujours dans la bibliothèque")
else: ko(f"R2 n'a pas changé de console (titre {t2})"); scr("(après R2)")
key("BUTTON_L2"); time.sleep(1); ns = scr(); t3 = title(ns)
if t3 == t1: ok("L2 revient à la console d'avant")
else: ko(f"L2 : attendu « {t1} », obtenu « {t3} »")
key("BUTTON_R1"); time.sleep(1.5); ns = scr("(après R1)")
if has(ns, "^Tes ports installés$|^Jeux PC$") and not title(ns): ok("R1 passe à l'onglet suivant (Ports)")
else: ko("R1 n'a pas changé d'onglet")
key("BUTTON_L1"); time.sleep(2); ns = scr("(après L1)"); t4 = title(ns)
if t4 == t1: ok(f"L1 revient à l'onglet Jeux, « {t1} » toujours ouverte")
else: ko(f"L1 : attendu la console « {t1} », obtenu « {t4} »")
nocrash("gâchettes")

step("Fiche du jeu : X l'ouvre, la croix et A y marchent, B la ferme")
key("BUTTON_X"); time.sleep(1.5); ns = scr("(fiche)"); shot_ci("fiche")
if has(ns, "^Marquer terminé$") and has(ns, "^Temps de jeu$") and has(ns, "^Jouer$"): ok("X ouvre la fiche du jeu")
else: ko("X n'a pas ouvert la fiche du jeu")
if has(ns, "^Retour aux consoles$"): info("l'écran du dessous reste lisible par l'outil de test sous la fiche")
key("DPAD_RIGHT", "DPAD_RIGHT", "BUTTON_A"); time.sleep(1); ns = scr()
if has(ns, "^Terminé : oui$"): ok("la croix passe de bouton en bouton et A valide (jeu marqué terminé)")
else: ko("croix puis A dans la fiche : le jeu n'est pas marqué terminé"); scr("(fiche après ▶ ▶ A)")
key("BUTTON_A"); time.sleep(1)
key("BUTTON_B"); time.sleep(1.5); ns = scr("(après B)")
if has(ns, "^Temps de jeu$"): ko("B ne ferme pas la fiche")
elif title(ns) == t1: ok("B ferme la fiche, la console est toujours ouverte")
else: ko(f"après B : titre « {title(ns)} » au lieu de « {t1} »")
p0 = pos(ns); key("DPAD_RIGHT"); p1 = pos(scr())
if p0 and p1 and p1[0] != p0[0]: ok(f"la manette pilote de nouveau l'étagère ({p0} → {p1})")
elif p0 and p0[1] == 1:
    # Un seul jeu dans cette console : la croix ne peut rien montrer, on vérifie avec Y (favori), puis on le retire.
    key("BUTTON_Y"); time.sleep(1); fav = has(scr(), "^Retirer des favoris$"); key("BUTTON_Y"); time.sleep(1)
    if fav: ok("la manette pilote de nouveau l'étagère (Y met le jeu en favori)")
    else: ko("après la fiche, l'étagère ne reçoit plus la manette (Y sans effet)")
else: ko(f"après la fiche, la croix ne change plus de jeu ({p0} → {p1})")
if tap(r"^Fiche du jeu$", 4):
    ns = scr()
    if has(ns, "^Temps de jeu$"): ok("le bouton « Fiche du jeu » l'ouvre aussi au toucher")
    else: ko("le bouton « Fiche du jeu » n'ouvre rien")
    key("BUTTON_A"); time.sleep(1.3); shot_ci("fiche-insertion"); time.sleep(7); front()
    ns = scr("(après « Jouer » depuis la fiche, sans émulateur)")
    if has(ns, "^Temps de jeu$"): ko("« Jouer » n'a pas fermé la fiche")
    elif has(ns, "Impossible d'ouvrir|pas installé|Installe|Shizuku|introuvable|Aucun"): ok("« Jouer » depuis la fiche : insertion puis message de lancement")
    else: ko("« Jouer » depuis la fiche : aucun message de lancement")
    # Le diagnostic de lancement : ce qui a été vérifié, pourquoi, et le bouton qui répare.
    shot_ci("diagnostic")
    if has(ns, "^LE JEU NE S'EST PAS LANCÉ$") and has(ns, "^Aucun émulateur installé pour ") and has(ns, "^Fichier du jeu$") and has(ns, "^trouvé") and has(ns, "^Installer un émulateur$"):
        ok("le diagnostic de lancement explique la panne, montre ses vérifications et propose la réparation")
    else: ko("diagnostic de lancement absent ou incomplet")
    key("BUTTON_B"); time.sleep(1.5); ns = scr("(après B sur le diagnostic)")
    if has(ns, "^LE JEU NE S'EST PAS LANCÉ$"): ko("B ne ferme pas le diagnostic"); tap("^Fermer$", 3, ns=ns)
    elif title(ns) == t1: ok("B ferme le diagnostic, la console est toujours là")
    else: ko(f"après le diagnostic : titre « {title(ns)} » au lieu de « {t1} »")
else: ko("bouton « Fiche du jeu » introuvable sous le jeu")
nocrash("fiche du jeu")

step("Favori avec Y, vues Grille et Liste, lancement sans émulateur")
key("BUTTON_Y"); time.sleep(1); ns = scr()
if has(ns, "^Retirer des favoris$"): ok("Y met le jeu en favori")
else: ko("Y n'a pas mis le jeu en favori"); scr("(après Y)")
if affichage("Grille"):
    ns = scr("(grille)"); shot_ci("vue-grille")
    key("DPAD_RIGHT", "DPAD_DOWN", "DPAD_LEFT", "DPAD_UP", "DPAD_RIGHT"); nocrash("croix dans la grille")
    g = [n for n in scr() if re.match(r"Jeu Test GBA [3-8]$|Super Test [2-4]$", n["text"])]
    if g:
        sh(f"input swipe {g[0]['cx']} {g[0]['cy']} {g[0]['cx']} {g[0]['cy']} 900"); time.sleep(1.5); cur = scr()
        if has(cur, "^Temps de jeu$"): ok("dans la grille, un appui long ouvre la fiche du jeu"); key("BUTTON_B"); time.sleep(1.5)
        else: ko("dans la grille, un appui long n'ouvre pas la fiche")
        nocrash("appui long en grille")
    key("BUTTON_A"); time.sleep(4); front()
    ns = scr("(après lancement d'un jeu sans émulateur)")
    for _ in range(8):   # l'insertion se joue d'abord : le diagnostic arrive quelques secondes après
        if has(ns, "^LE JEU NE S'EST PAS LANCÉ$"): break
        time.sleep(1.5); ns = scr()
    if has(ns, "Impossible d'ouvrir|pas installé|Installe|Shizuku|introuvable|Aucun"): ok("un message explique que le jeu ne peut pas s'ouvrir")
    else: ko("aucun message après un lancement impossible")
    # Le bouton de réparation mène à l'installation ; on revient ensuite à la console, restée ouverte.
    if tap("^Installer un émulateur$", 4, ns=ns):
        time.sleep(1.5); cur = scr("(après « Installer un émulateur »)")
        if has(cur, "^Installation$") and has(cur, "^‹ Atelier$") and not has(cur, "^LE JEU NE S'EST PAS LANCÉ$"): ok("« Installer un émulateur » ouvre Atelier › Installation")
        else: ko("le bouton de réparation n'ouvre pas l'installation")
        tap("^Jeux$", 6); time.sleep(2)
    else: ko("bouton « Installer un émulateur » absent du diagnostic"); close_diag(2)
    nocrash("lancement d'un jeu sans émulateur")
    if affichage("Liste"):
        ns = scr("(vue liste)"); shot_ci("vue-liste"); key("DPAD_DOWN", "DPAD_DOWN", "DPAD_UP"); nocrash("croix dans la vue liste")
        key("BUTTON_Y"); time.sleep(1); key("BUTTON_Y"); time.sleep(1); nocrash("Y deux fois dans la vue liste")
        affichage("Carrousel")
else: ko("« Affichage » ne propose pas la grille")
if tap("^Un jeu au hasard$"): time.sleep(3); front(); nocrash("jeu au hasard"); close_diag(10)
else: ko("bouton « Un jeu au hasard » introuvable")
if affichage("Verre"): shot_ci("style-verre"); affichage("Boîtes et supports"); nocrash("changement de style")
else: ko("« Affichage » ne propose pas le style Verre")

step("Retour au ruban : Favoris et Récents en tête")
key("BUTTON_B"); time.sleep(1.5); ns = scr("(ruban)")
if title(ns): ko("B n'a pas ramené au ruban")
key("DPAD_LEFT", "DPAD_LEFT", "DPAD_LEFT", "DPAD_LEFT", "DPAD_LEFT", "DPAD_LEFT", "DPAD_LEFT", pause=0.4); ns = scr("(début du ruban)")
for w in ("Favoris", "Récents"):
    if has(ns, w): ok(f"« {w} » est dans le ruban")
    else: ko(f"« {w} » absent du ruban")
if tap("^Favoris$", ns=ns):
    time.sleep(1.5); tap(HUB, 5); ns = scr("(Favoris ouvert au toucher)")
    if title(ns) and "avoris" in title(ns): ok("toucher « Favoris » l'ouvre")
    else: ko(f"toucher « Favoris » n'a pas ouvert les favoris (titre {title(ns)})")
    for _ in range(4):
        if not title(scr()): break
        key("BUTTON_Y"); time.sleep(1)
    ns = scr("(après retrait de tous les favoris)")
    if title(ns): ko("la console Favoris reste ouverte une fois vide")
    else: ok("Favoris vidé : retour au ruban tout seul")
nocrash("favoris")

step("Rotation de l'écran, mise en arrière-plan, retour")
key("DPAD_RIGHT", "BUTTON_A"); time.sleep(1.5); ta = title(scr())
sh("wm size 1080x1920"); time.sleep(3); nocrash("passage en portrait")
tb = title(scr("(portrait)")); shot_ci("portrait-carrousel")
sh("wm size 1920x1080"); time.sleep(3)
if ta and ta == tb: ok("la console ouverte est gardée après rotation")
else: ko(f"rotation : « {ta} » → « {tb} »")
key("HOME"); time.sleep(2); front(); tc = title(scr())
n_act = sh("dumpsys activity activities").count("Hist ") if False else len(re.findall(r"\* Hist\s+#\d+: ActivityRecord\{[^}]*" + PKG, sh("dumpsys activity activities")))
if n_act <= 1: ok(f"un seul écran de l'appli ouvert ({n_act})")
else: ko(f"{n_act} écrans de l'appli empilés")
if tc == ta: ok("retour dans l'appli : même écran")
else: ko(f"après retour : « {ta} » → « {tc} »")
nocrash("arrière-plan puis retour")

if music:
    step("Musique d'ambiance")
    def playing():
        pid = sh(f"pidof {PKG}").strip()
        return [l.strip()[:120] for l in sh("dumpsys audio").splitlines() if "AudioPlaybackConfiguration" in l and l.rstrip().find(f"/{pid} ") >= 0 and "state:started" in l]
    def medialog(): return subprocess.run(["adb", "logcat", "-d", "-s", "OdinMedia"], capture_output=True, text=True, errors="replace").stdout
    time.sleep(2)
    if playing(): ok("la musique du menu joue (console sans musique à elle)")
    else: ko("aucune musique en lecture alors que menu.wav est fourni"); print(medialog()[-1200:])
    if tap("^Game Boy Advance$"):
        time.sleep(3); ns = scr()
        if title(ns) == "Game Boy Advance": ok("toucher la vignette « Game Boy Advance » change de console")
        else: ko(f"vignette GBA : titre « {title(ns)} »")
        if "gba.wav" in medialog() and playing(): ok("la musique de la console (gba.wav) prend le relais")
        else: ko("gba.wav ne joue pas dans la console GBA"); print(medialog()[-1200:])
    else: ko("vignette « Game Boy Advance » introuvable")
    key("HOME"); time.sleep(3)
    if playing(): ko("la musique continue quand l'appli n'est plus à l'écran")
    else: ok("la musique se coupe quand on quitte l'appli")
    front(); time.sleep(2)
    if playing(): ok("la musique reprend au retour dans l'appli")
    else: ko("la musique ne reprend pas au retour dans l'appli")

step("Android recrée l'écran (changement de taille de police) : on reste dans la même console")
if not title(scr()): key("DPAD_RIGHT", "BUTTON_A"); time.sleep(1.5)
t0 = title(scr()); sh("settings put system font_scale 1.15"); time.sleep(4); t1b = title(scr("(après recréation)")); sh("settings put system font_scale 1.0"); time.sleep(4)
if t0 and t0 == t1b: ok(f"« {t0} » toujours ouverte après recréation de l'écran")
else: ko(f"recréation de l'écran : « {t0} » → « {t1b} »")
nocrash("recréation de l'écran")

step("Fermeture complète puis réouverture : bibliothèque instantanée")
snap = sh(f"run-as {PKG} sh -c 'cat files/library_snapshot.json'")
info(f"instantané : {len(snap)} octets, {snap.count(chr(34) + 'p' + chr(34))} jeux")
if snap.count('"p"') != 17: ko("l'instantané ne contient pas les 17 jeux")
sh(f"am force-stop {PKG}"); time.sleep(1)
sh(f"mv {ROMS} {ROMS}.cache")   # dossier de jeux absent : seul l'instantané peut afficher les jeux
sh(f"am start -W -n {ACT}"); time.sleep(2.5)
ns = scr("(accueil juste après réouverture)")
if has(ns, "Reprendre la partie|Tes consoles"): ok("l'accueil affiche déjà les jeux, sans passer par l'onglet Jeux")
else: ko("accueil vide à la réouverture : la bibliothèque n'est pas chargée au démarrage")
shot_ci("accueil-reouverture")
tap("^Jeux$", 6)
ns = scr("(juste après réouverture, dossier de jeux absent)")
if has(ns, HUB + "|^Retour aux consoles$"): ok("les jeux s'affichent depuis l'instantané")
else: ko("rien d'affiché à la réouverture avant la lecture du dossier")
time.sleep(6); ns = scr("(quelques secondes plus tard, dossier toujours absent)"); nocrash("dossier de jeux absent")
if has(ns, HUB) and has(ns, "introuvable"): ok("dossier absent : la dernière liste reste affichée avec un message")
else: ko("dossier absent : la liste a disparu ou aucun message")
sh(f"mv {ROMS}.cache {ROMS}"); tap("^Actualiser$"); time.sleep(4); ns = scr("(dossier revenu)")
if has(ns, HUB) and not has(ns, "introuvable"): ok("dossier revenu : liste normale")
else: ko("dossier revenu : le message reste ou la liste manque")

step("Mode liste : recherche, filtres, analyse des ROMs, renommage")
if not tap("^Mode liste$"): ko("bouton « Mode liste » introuvable")
f = expect(r"^Tout \(\d+\)$", 15)
if f and f[0]["text"] != "Tout (17)": ko(f"nombre de jeux : {f[0]['text']} au lieu de Tout (17)")
ns = scr("(liste)")
if has(ns, "^Chercher un jeu$"): ko("le champ de recherche encombre encore le haut de la liste")
if has(ns, "à extraire"): ok("le bandeau des fichiers compressés est affiché")
else: ko("pas de bandeau pour l'archive .rar posée dans le dossier PS2")
if tap("^Voir$", ns=ns):
    cur = scr("(fichiers compressés)"); shot_ci("archives")
    if has(cur, r"PlayStation 2 : 1 \.rar") and has(cur, "Lus directement"): ok("la fenêtre dit quoi extraire et quelles consoles lisent les zip")
    else: ko("la fenêtre des fichiers compressés est incomplète")
    tap("^Fermer$", 5); time.sleep(1)
    if has(scr("(liste, annonce lue)"), "à extraire"): ko("le bandeau reste affiché après lecture")
    else: ok("une fois lue, l'annonce se retire et laisse la place aux jeux")
    if outil_liste("^Fichiers compressés"):
        if has(scr(), r"PlayStation 2 : 1 \.rar"): ok("l'annonce reste disponible dans les outils de la liste")
        else: ko("« Fichiers compressés » des outils n'ouvre pas la fenêtre")
        tap("^Fermer$", 5); time.sleep(1)
    else: ko("« Fichiers compressés » introuvable dans les outils de la liste")
# Densité : une console de huit jeux, sans titre de console entre eux. Sur cet écran d'essai couché (428 dp de haut), au moins six jeux d'un coup.
if tap(r"^Game Boy Advance \(8\)$", 6):
    time.sleep(1.2); ns = scr("(liste, Game Boy Advance seule)"); shot_ci("liste-dense")
    rows = [n for n in ns if re.search(r"^Jeu Test GBA \d$", n["text"])]
    info(f"lignes de jeux visibles sans défiler : {len(rows)}")
    if len(rows) >= 6: ok(f"la liste montre {len(rows)} jeux d'un coup")
    else: ko(f"seulement {len(rows)} jeux visibles dans la liste")
    tap(r"^Tout \(17\)$", 6); time.sleep(1)
else: ko("bouton « Game Boy Advance (8) » introuvable dans la rangée des consoles")
if tap("^Rechercher$", 6):
    time.sleep(1.5); sh("input text Pokemon"); time.sleep(2); cur = scr("(loupe : Pokemon)"); shot_ci("loupe")
    if has(cur, "^Pokemon Rouge$") and has(cur, "^JEUX ET PORTS$"): ok("la loupe trouve un jeu")
    else: ko("la loupe ne trouve pas « Pokemon Rouge »")
    key(*["DEL"] * 8, pause=0.15); sh("input text diagnostic"); time.sleep(2); hide_ime(); _f, cur = find_scroll("^Test, diagnostic et mise à jour$", 3)
    if _f and has(cur, "^RÉGLAGES$"): ok("la loupe trouve aussi une catégorie des réglages")
    else: ko("la loupe ne trouve pas les réglages pour « diagnostic »")
    key(*["DEL"] * 11, pause=0.12); hide_ime(); tap("^Consoles$", 6); time.sleep(1.5)
else: ko("loupe de recherche introuvable dans la barre du haut")
chip = has(scr(), r"^Game Boy \(1\)$")
if chip:
    info(f"pastille : {chip[0]}"); tapn(chip[0]); time.sleep(2)
    ns = scr("(filtre Game Boy)")
    if has(ns, "^zzessai$"):
        info("premier appui sans effet, deuxième essai"); c2 = has(ns, r"^Game Boy \(1\)$"); info(f"pastille : {c2[0] if c2 else None}")
        if c2: tapn(c2[0]); time.sleep(2); ns = scr("(filtre Game Boy, 2e appui)")
    if has(ns, "^Pokemon Rouge$") and not has(ns, "^zzessai$"): ok("le filtre par console ne garde que cette console")
    else: ko("le filtre « Game Boy (1) » ne filtre pas")
    tap(r"^Game Boy \(1\)$", ns=ns)
else: ko("filtre « Game Boy (1) » introuvable")
if ui.wait("Recherche des jaquettes|Reconnaissance", 2): info("reconnaissance en cours, attente…"); 
for _ in range(40):
    if not has(scr(), "Recherche des jaquettes|Reconnaissance des jeux"): break
    time.sleep(5)
else: ko("la reconnaissance des jeux ne se termine pas (plus de 4 minutes pour 17 jeux)")
ns = scr("(liste, reconnaissance finie)")
etape_liste()
etape_tri()
etape_accueil()
tap("^Jeux$", 6); tap("^Consoles$", 3); time.sleep(1.5)
if not has(scr(), "^Mode console$"): tap("^Mode liste$", 5); time.sleep(1.5)
if outil_liste("^Analyser les ROMs$"):
    ns = scr("(analyse des ROMs)")
    if has(ns, "abîm|corromp|sain|ROM"): ok("le rapport d'analyse s'affiche")
    if not (tap("^Fermer$|^OK$|^Plus tard$|^Annuler$|^Laisser", ns=ns)): key("ESCAPE")
    nocrash("analyse des ROMs")
else: ko("« Analyser les ROMs » introuvable ou grisé")
ns = scr()
if outil_liste("^Renommer d'après les jaquettes$"):
    ns = scr("(renommage)")
    if not tap("^Annuler$", ns=ns): info("pas de fenêtre de renommage (rien à renommer)")
    nocrash("renommage")

step("Collections : automatiques, création, rangement d'un jeu depuis sa fiche")
if tap("^Collections$", 6):
    ns = scr("(collections)"); shot_ci("collections")
    if has(ns, "^Collections automatiques$") and has(ns, "^Favoris$"): ok("le sous-menu Collections s'ouvre")
    else: ko("le sous-menu Collections ne montre pas les collections automatiques")
    # La page est plus haute que l'écran : on la parcourt en notant chaque nom et le nombre affiché juste après.
    after = {}
    for _ in range(5):
        cur = scr()
        for k, n in enumerate(cur[:-1]): after.setdefault(n["text"], cur[k + 1]["text"])
        swipe_up()
    miss = [w for w in ("Favoris", "Joués récemment", "Les plus joués", "À finir", "Session courte", "Jamais lancés", "Coop local", "Les mieux notés", "En français", "Terminés", "Tes collections", "Nouvelle collection") if w not in after]
    if miss: ko(f"absent de la page Collections : {miss}")
    else: ok("dix collections automatiques, « Tes collections » et « Nouvelle collection »")
    if after.get("En français") == "1": ok("« En français » compte le jeu marqué (France)")
    else: ko(f"« En français » : {after.get('En français')} au lieu de 1")
    info(f"compteurs : " + ", ".join(f"{k} {after.get(k)}" for k in ("Favoris", "Jamais lancés", "À finir", "Terminés", "Coop local")))
    f, cur = find_scroll("^Nouvelle collection$")
    if f:
        tapn(f[0]); time.sleep(1.5); tap("^Nom de la collection$", 4); sh("input text Essai"); time.sleep(1); hide_ime()
        if not tap("^Créer$", 5): ko("bouton « Créer » introuvable"); scr("(fenêtre de création)")
        f, cur = find_scroll("^Essai$")
        if f: ok("la collection créée apparaît")
        else: ko("la collection « Essai » n'apparaît pas")
    else: ko("« Nouvelle collection » introuvable")
    for _ in range(5): swipe_down()
    f, cur = find_scroll("^Jamais lancés$")
    if f:
        tapn(f[0]); time.sleep(1.5); ns = scr("(Jamais lancés)")
        g = [n for n in ns if re.match(r"(Jeu Test GBA \d|Super Test \d|Test 64|Pokemon Rouge)$", n["text"])]
        if not has(ns, r"^Jamais lancés \(\d+\)$") or not g: ko("« Jamais lancés » ne montre pas ses jeux")
        else:
            info(f"jeu choisi : {g[0]['text']}"); tapn(g[0]); time.sleep(1.5); ns = scr("(fiche depuis une collection)"); shot_ci("fiche-collection")
            if has(ns, "^Marquer terminé$|^Terminé : oui$"): ok("un appui sur un jeu ouvre sa fiche")
            else: ko("la fiche ne s'ouvre pas depuis une collection")
            if tap("^Ranger dans une collection$", 5):
                if tap("^Essai$", 5): tap("^Fermer$", 5)
                else: ko("la collection « Essai » n'est pas proposée dans la fiche")
                f2, cur = find_scroll("^Essai$", 3)
                if f2: ok("la fiche indique la collection du jeu")
                else: ko("la fiche n'indique pas la collection choisie")
            else: ko("bouton « Ranger dans une collection » introuvable")
            for _ in range(3): swipe_down()
            if not tap("^◀ Retour$", 5): key("BACK")
        tap("^◀ Collections$", 5)
    else: ko("« Jamais lancés » introuvable")
    f, cur = find_scroll("^Essai$")
    i = next((k for k, n in enumerate(cur) if n["text"] == "Essai"), -1)
    if i >= 0 and i + 1 < len(cur) and cur[i + 1]["text"] == "1": ok("« Essai » compte 1 jeu")
    else: ko("« Essai » ne compte pas 1 jeu"); scr("(collections, après rangement)")
    if f:
        tapn(f[0]); time.sleep(1.5)
        if ui.wait(r"^Essai \(1\)$", 5):
            tap("^Supprimer$", 5); f, cur = find_scroll("^Essai$", 5)
            if f: ko("la collection supprimée est toujours là")
            else: ok("la collection se supprime")
        else: ko("la collection « Essai » ne s'ouvre pas"); scr("(après appui sur Essai)")
    nocrash("collections")
else: ko("sous-menu Collections introuvable")

step("Recherche partout")
if tap("^Recherche$", 6):
    time.sleep(1.5); sh("input text sonic"); time.sleep(1.5); hide_ime(); ns = scr("(recherche : sonic)"); shot_ci("recherche")
    if has(ns, "^Sonic Test$") and has(ns, "^JEUX ET PORTS$"): ok("la recherche trouve le jeu")
    else: ko("la recherche « sonic » ne trouve pas « Sonic Test »")
    key(*["DEL"] * 6, pause=0.15); sh("input text reglage"); time.sleep(1.5); hide_ime(); ns = scr("(recherche : reglage)")
    if has(ns, "^DANS L'APPLI$") and has(ns, "^Réglages$"): ok("elle trouve aussi les écrans de l'appli, sans tenir compte des accents")
    else: ko("la recherche « reglage » ne trouve pas l'écran Réglages")
    hide_ime()
    res = [n for n in scr() if n["text"] == "Réglages"]
    if res:
        tapn(res[0]); time.sleep(1.5)
        ns = scr("(après appui sur le résultat Réglages)")
        if has(ns, "^‹ Atelier$") and has(ns, "^Comptes et clés$"): ok("un appui sur le résultat ouvre Atelier › Réglages")
        else: ko("le résultat « Réglages » n'ouvre pas l'Atelier")
    tap("^Accueil$", 6); time.sleep(1); key("BUTTON_START"); time.sleep(1.5)
    if has(scr("(après Start)"), "Rechercher un jeu, une console"): ok("Start ouvre la recherche depuis un autre onglet")
    else: ko("Start n'ouvre pas la recherche")
    hide_ime(); nocrash("recherche")
else: ko("sous-menu Recherche introuvable")

step("Les autres onglets")
for m in ("Accueil", "Ports"):
    if tap(f"^{m}$", 6): time.sleep(2); scr(f"({m})"); shot_ci(f"onglet-{m}"); nocrash(f"onglet {m}")
    else: ko(f"onglet {m} introuvable")
ns = scr()
if has(ns, "^Recomp et décomp$") and has(ns, "^Switch natif$") and has(ns, "^Jeux PC$"): ok("Ports a ses trois sous-menus")
else: ko("sous-menus de Ports absents")
# Le jeu factice « Pokemon Rouge (France).gb » est le fichier d'origine d'un port : il doit être reconnu, et ce port passer en tête.
if has(ns, "^Pokémon Gen 1 Recomp$") and has(ns, "ton fichier du jeu est déjà là"): ok("le fichier du jeu déjà présent est reconnu pour son port")
else: ko("le port dont le fichier du jeu est présent n'est pas signalé")
if has(ns, "^Installer$") and tap("^Détails$", 4, ns=ns):
    ns = scr("(détails d'un port)")
    if has(ns, "Trouvé : Pokemon Rouge") and has(ns, "Premier lancement"): ok("les étapes du port indiquent le fichier trouvé")
    else: ko("la fenêtre du port n'indique pas le fichier trouvé")
    tap("^Fermer$", 4)
else: ko("boutons « Installer » et « Détails » absents de la liste des ports")
if tap("^Switch natif$", 5):
    ns = scr("(Switch natif)")
    if has(ns, "^Peanuts Native$") and has(ns, "sans émulateur"): ok("Switch natif présente Peanuts Native")
    else: ko("Peanuts Native absent du sous-menu Switch natif")
else: ko("sous-menu Switch natif introuvable")
if tap("^Jeux PC$", 5):
    time.sleep(2); ns = scr("(Jeux PC)"); shot_ci("ports-pc")
    if has(ns, "^DroidDeck$") and has(ns, "^Mémoire$") and has(ns, "^Carte graphique$"): ok("Jeux PC : DroidDeck et la vérification de l'appareil")
    else: ko("Jeux PC : DroidDeck ou la vérification de l'appareil manque")
    if has(ns, "Revérifier mon appareil"): tap("Revérifier mon appareil", 4, ns=ns); time.sleep(2)
    nocrash("jeux PC")
else: ko("sous-menu Jeux PC introuvable")
tap("^Recomp et décomp$", 5)
# Garde-fous : une installation montre sa barre en bas de tous les écrans, et « Annuler » l'arrête pour de bon.
b = has(scr(), "^Installer$")
if b:
    tapn(b[0]); bar = ui.wait("^Annuler$", 12)
    if bar:
        ok("une installation affiche la barre du bas avec « Annuler »"); shot_ci("installation-barre")
        tap("^Accueil$", 4); time.sleep(1)
        if has(scr(), "^Annuler$"): ok("la barre d'installation reste visible en changeant d'onglet")
        else: info("barre déjà partie en changeant d'onglet (installation terminée ou refusée)")
        tap("^Annuler$", 3); gone = False
        for _ in range(12):
            time.sleep(1.5)
            if not has(scr(), "^Annuler$"): gone = True; break
        if gone: ok("« Annuler » arrête l'installation et libère l'écran")
        else: ko("« Annuler » n'arrête pas l'installation"); scr("(installation non arrêtée)")
        tap("^Ports$", 4)
    else: info("installation trop brève pour voir la barre (source injoignable ou refus immédiat)"); scr("(après « Installer »)")
    nocrash("installation annulée")
else: info("aucun port à installer à l'écran : annulation non testée")
# ---- Atelier : à régler, appareil et profils, mode Salon, copie vers un autre appareil
if tap("^Atelier$", 6):
    # L'onglet s'ouvre sur son menu : chaque rayon y dit où il en est.
    time.sleep(2); ns = scr("(Atelier, menu)"); shot_ci("atelier-menu")
    if all(has(ns, f"^{t}$") for t in ("À régler", "Appareil et profils", "Installation", "Optimisation", "Réglages")) and has(ns, "^Profil "): ok("l'Atelier s'ouvre sur son menu, avec l'état de chaque rayon")
    else: ko("menu de l'Atelier incomplet")
    tap("^À régler$", 5); time.sleep(3); ns = scr("(Atelier, à régler)"); shot_ci("a-regler")
    if has(ns, "^‹ Atelier$"): ok("un rayon ouvert montre le retour « ‹ Atelier »")
    else: ko("pas de bouton de retour dans un rayon de l'Atelier")
    if has(ns, "^Tout est prêt") and has(ns, "^Lancer l'auto-test complet$"): ok("l'Atelier s'ouvre sur « À régler »")
    else: ko("« À régler » incomplet")
    f, cur = find_scroll("^Aucun émulateur pour : ", 4)
    if f: ok(f"les consoles sans émulateur sont signalées ({f[0]['text'][:70]})")
    else: ko("les consoles sans émulateur ne sont pas signalées")
    f, cur = find_scroll("^État de l'installation$", 6)
    if f: ok("l'état de l'installation est affiché")
    else: ko("« État de l'installation » introuvable")
    t = [n["text"] for n in cur]
    if "Mode Salon" in t: info("mode Salon au démarrage : " + " · ".join(t[t.index("Mode Salon") + 1:t.index("Mode Salon") + 3]))
    for _ in range(3): swipe_down()
    key("BACK"); time.sleep(1.5)
    if has(scr(), "^Tout ce qui prépare et entretient ta console\\.$"): ok("Retour ramène au menu de l'Atelier")
    else: ko("Retour ne ramène pas au menu de l'Atelier"); tap("^Atelier$", 5)
    if tap("^Appareil et profils$", 5):
        time.sleep(3); ns = scr("(appareil et profils)"); shot_ci("appareil")
        if has(ns, "^Ton appareil$") and has(ns, "^Mémoire$") and has(ns, "^Un profil règle tout d'un coup$"): ok("l'appareil est décrit et les profils sont proposés")
        else: ko("« Appareil et profils » incomplet")
        f, cur = find_scroll("^Appliquer Éco$", 4)
        if f:
            tapn(f[0]); time.sleep(3)
            for _ in range(12):
                cur = scr()
                if has(cur, "^Appliquer Équilibré$"): break
                time.sleep(1.5)
            front(); f2, cur = find_scroll("^Appliquer Équilibré$", 3)
            if f2: ok("un appui applique un profil de puissance (Éco actif, Équilibré de nouveau proposé)"); tapn(f2[0]); time.sleep(6); front()
            else: ko("le profil Éco n'a pas été appliqué"); scr("(profils après Éco)")
        else: ko("profils de puissance introuvables")
        nocrash("profils de puissance")
        f, cur = find_scroll("^Toujours$", 6)
        if f:
            tapn(f[0]); time.sleep(1.5); shot_ci("mode-salon"); f2, cur = find_scroll("^Actif en ce moment\\.$", 3)
            if f2: ok("le mode Salon s'active")
            else: ko("le mode Salon ne s'active pas")
            # « Jamais » pour la suite du test : l'affichage reste le même quel que soit le matériel que la machine de test annonce.
            f3, cur = find_scroll("^Jamais$", 4)
            if f3: tapn(f3[0]); time.sleep(1.5)
        else: ko("réglage du mode Salon introuvable")
        # Partage : le serveur doit répondre à un autre appareil du réseau avec le bon code, refuser un mauvais, et ne pas lister les jeux.
        f, cur = find_scroll("^Partager sans les jeux$", 6)
        if f:
            tapn(f[0]); time.sleep(4); f2, cur = find_scroll("^PARTAGE OUVERT$", 3); shot_ci("partage")
            # L'adresse et le code peuvent être sous le bas de l'écran : on descend un peu tant qu'ils ne sont pas lus tous les deux.
            addr = code = ""
            for _ in range(3):
                names = [n["text"] for n in cur]
                addr = next((t for t in names if re.fullmatch(r"\d+\.\d+\.\d+\.\d+:\d+", t)), "")
                code = next((t for t in names if re.fullmatch(r"\d{6}", t)), "")
                if addr and code: break
                sh("input swipe 960 800 960 620 300"); time.sleep(1.2); cur = scr()
            if f2 and re.fullmatch(r"\d+\.\d+\.\d+\.\d+:\d+", addr) and re.fullmatch(r"\d{6}", code):
                ok("le partage s'ouvre avec une adresse locale et un code à 6 chiffres")
                host, port = addr.split(":")
                good = sh(f"printf 'GET /manifest?code={code} HTTP/1.0\\r\\n\\r\\n' | nc -w 5 {host} {port}")
                bad = sh(f"printf 'GET /manifest?code=000000 HTTP/1.0\\r\\n\\r\\n' | nc -w 5 {host} {port}")
                if "200 OK" in good and "reglages-odinsetup.json" in good and '"p":"Roms/' not in good: ok("avec le bon code : la liste arrive, réglages compris, sans les jeux")
                else: ko(f"réponse inattendue au bon code : {good[:200]!r}")
                if "403" in bad and "reglages" not in bad: ok("avec un mauvais code : refus")
                else: ko(f"un mauvais code n'est pas refusé : {bad[:120]!r}")
            else: ko(f"partage non ouvert (adresse « {addr} », code « {code} »)"); scr("(partage)")
            f3, cur = find_scroll("^Arrêter le partage$", 4)
            if f3:
                tapn(f3[0]); time.sleep(2); f4, cur = find_scroll("^Partage arrêté", 3)
                if f4: ok("le partage s'arrête")
                else: ko("le partage ne s'arrête pas")
            else: ko("bouton « Arrêter le partage » introuvable")
            f, cur = find_scroll("^Reprendre des réglages reçus$", 4)
            if f:
                tapn(f[0]); time.sleep(3); f2, cur = find_scroll("^Réglages repris : ", 3)
                if f2: ok(f"les réglages copiés se reprennent ({f2[0]['text'][:80]})")
                else: ko("les réglages copiés ne se reprennent pas"); scr("(reprise des réglages)")
            else: ko("bouton « Reprendre des réglages reçus » introuvable")
        else: ko("bouton de partage introuvable")
        nocrash("appareil et profils")
        for _ in range(6): swipe_down()
    else: ko("sous-menu « Appareil et profils » introuvable")
else: ko("onglet Atelier introuvable")

# ---- Découvrir : à la une, thèmes, listes GitHub, patchs, homebrew
if tap("^Découvrir$", 6):
    time.sleep(1.5); ns = scr("(Découvrir, à la une)"); shot_ci("decouvrir")
    if has(ns, "^Nouveau pour toi$") and has(ns, "^Téléchargements$") and has(ns, "^Homebrew$"): ok("Découvrir s'ouvre sur « À la une »")
    else: ko("« À la une » incomplet dans Découvrir")
    if tap("^Thèmes$", 5):
        ns = scr("(thèmes)")
        if has(ns, "^Thème actuel$") and len(has(ns, "^Appliquer$")) >= 3: ok("les thèmes sont proposés, l'actuel est indiqué")
        else: ko("écran Thèmes incomplet")
        # Le premier « Appliquer » est celui du deuxième thème (le premier est l'actuel) ; on l'applique, on regarde, puis on remet celui d'origine.
        if tap("^Appliquer$", 4, ns=ns):
            time.sleep(1); shot_ci("theme-change"); ns = scr("(thème changé)")
            names = [n["text"] for n in ns]
            if "Thème actuel" in names and names.index("Thème actuel") > names.index("Appliquer"): ok("un appui change de thème")
            else: ko("le thème n'a pas changé")
            tap("^Appliquer$", 4, ns=ns); time.sleep(1)
        nocrash("thèmes")
    else: ko("sous-menu Thèmes introuvable")
    if tap("^Listes GitHub$", 5):
        ns = scr("(listes GitHub)"); shot_ci("listes-github")
        if has(ns, "^kalasyan/recompa$") and has(ns, "^Ajouter un dépôt$") and has(ns, "^Suivre$"): ok("les projets à connaître sont listés, avec « Suivre »")
        else: ko("écran Listes GitHub incomplet")
        if tap("^Ajouter un dépôt$", 4, ns=ns):
            tap("^auteur/depot ou adresse$", 4); sh("input text abc"); time.sleep(1); hide_ime()
            tap("^Suivre$", 5); time.sleep(1)
            if has(scr("(dépôt refusé)"), "Dépôt non reconnu"): ok("un dépôt mal écrit est refusé avec une explication")
            else: ko("aucun message pour un dépôt mal écrit")
        # Un vrai dépôt ajouté par l'utilisateur : il se relie à une appli installée (GitHub peut refuser de répondre depuis le serveur d'essai).
        if tap("^Ajouter un dépôt$", 4):
            tap("^auteur/depot ou adresse$", 4); sh("input text YA-HAA/OdinSetup"); time.sleep(1); hide_ime()
            tap("^Suivre$", 5)
            f = ui.wait("^Relier une appli installée$|limite de demandes|pas de réponse|réponse \\d+|ne publie pas", 20)
            cur = scr("(dépôt ajouté)"); shot_ci("depot-ajoute")
            if has(cur, "^Relier une appli installée$"):
                if has(cur, "^Installer l'appli$") and has(cur, "aucune appli reliée"): ok("un dépôt ajouté propose d'installer son appli ou de le relier à une appli installée")
                else: ko("ligne du dépôt ajouté incomplète")
                tap("^Relier une appli installée$", 4, ns=cur); time.sleep(2); cur = scr("(choix de l'appli à relier)"); shot_ci("depot-relier")
                if has(cur, "^Relier YA-HAA/OdinSetup à une appli$"): ok("la fenêtre de choix de l'appli s'ouvre")
                else: ko("pas de fenêtre pour choisir l'appli à relier")
                pk = [n for n in cur if re.match(r"^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$", n["text"])]
                if pk:
                    tapn(pk[0]); time.sleep(2.5); cur = scr("(dépôt relié)")
                    if has(cur, "est relié à") and has(cur, "Appli reliée : "): ok(f"le dépôt est relié à {pk[0]['text']}, sa version installée s'affiche")
                    else: ko("le lien entre le dépôt et l'appli ne s'affiche pas")
                else:
                    info("aucune appli installée par l'utilisateur sur le téléphone d'essai : rien à relier"); tap("^Fermer$", 4)
                if tap("^Ne plus suivre$", 5): time.sleep(1.5)
                if has(scr(), "^Relier une appli installée$|^Changer l'appli reliée$"): ko("le dépôt retiré est encore affiché")
            else: info("GitHub n'a pas répondu depuis le serveur d'essai : ajout d'un vrai dépôt non vérifié")
        nocrash("listes GitHub")
    else: ko("sous-menu Listes GitHub introuvable")
    # Patch : un vrai fichier IPS posé dans OdinSetup/Patchs, appliqué sur une copie du jeu factice, puis la copie retirée.
    sh("mkdir -p /sdcard/OdinSetup/Patchs && printf 'PATCH\\000\\000\\000\\000\\002ZZEOF' > '/sdcard/OdinSetup/Patchs/Sonic Test FR.ips'")
    if tap("^Mods et packs$", 5):
        time.sleep(2); ns = scr("(mods et packs)"); shot_ci("mods")
        if has(ns, r"^Sonic Test FR\.ips$") and has(ns, "^Pour Sonic Test"): ok("le patch posé dans le dossier est trouvé et rattaché à son jeu")
        else: ko("le patch posé dans OdinSetup/Patchs n'est pas reconnu")
        if tap("^Appliquer$", 4, ns=ns):
            time.sleep(4); ns = scr("(après le patch)")
            made = sh("ls /sdcard/Gaming/Roms/megadrive/").strip().splitlines()
            copy = [f for f in made if "[Sonic Test FR]" in f]
            head = sh(f"head -c 2 '/sdcard/Gaming/Roms/megadrive/{copy[0]}'") if copy else ""
            orig = sh("head -c 2 '/sdcard/Gaming/Roms/megadrive/Sonic Test (Europe).md'")
            if has(ns, "^Fait : ") and copy and head == "ZZ" and orig != "ZZ": ok(f"patch appliqué sur une copie ({copy[0]}), original intact")
            else: ko(f"patch : message ou fichiers inattendus (copies {copy}, début de la copie {head!r}, de l'original {orig!r})")
            f, cur = find_scroll("^Retirer la copie$", 4)
            if f:
                tapn(f[0]); time.sleep(4)
                left = [x for x in sh("ls /sdcard/Gaming/Roms/megadrive/").splitlines() if "[Sonic Test FR]" in x]
                if not left: ok("la copie patchée se retire, l'original reste")
                else: ko("la copie patchée n'a pas été retirée")
            else: ko("bouton « Retirer » de la copie patchée introuvable")
            for _ in range(3): swipe_down()
        f, cur = find_scroll("^T.R.A.F.$", 6)
        if f: ok("les bonnes adresses sont listées")
        else: ko("les bonnes adresses manquent dans Mods et packs")
        for _ in range(6): swipe_down()
        if tap("^Mes triches$", 5):
            time.sleep(1); cur = scr("(codes de triche)")
            if has(cur, "^Codes de triche$") and has(cur, "RetroArch"): ok("le rayon des codes de triche explique ce qu'il lui faut")
            else: ko("rayon « Mes triches » incomplet")
        else: ko("rayon « Mes triches » introuvable")
        if tap("^Textures HD$", 5):
            time.sleep(1); cur = scr("(textures)")
            if has(cur, "^Dolphin : textures HD$") and not has(cur, "^T.R.A.F.$"): ok("les rayons filtrent les adresses")
            else: ko("le rayon « Textures HD » ne filtre pas")
        nocrash("mods et packs")
    else: ko("sous-menu Mods et packs introuvable")
    sh("rm -rf /sdcard/OdinSetup/Patchs")
    if tap("^Homebrew$", 5):
        time.sleep(6); ns = scr("(homebrew)"); shot_ci("homebrew")
        if has(ns, "^Des jeux gratuits, proposés par leurs auteurs$") and has(ns, "^Game Boy Advance$") and has(ns, "^Chercher$"): ok("l'écran Homebrew est là")
        else: ko("écran Homebrew incomplet")
        got = has(ns, "^Installer$"); err = has(ns, "Catalogue injoignable")
        info(f"catalogue en ligne : {len(got)} jeu(x) proposés à l'écran" + (f", message : {err[0]['text'][:120]}" if err else "") + "".join(f" | {n['text'][:60]}" for n in ns if "résultat" in n["text"]))
        if has(ns, "^NES$"): ok("le rayon NES est proposé")
        else: ko("pas de rayon NES dans Homebrew")
        if got:
            before = set(sh("ls /sdcard/Gaming/Roms/gb/ 2>/dev/null").splitlines())
            tapn(got[0]); done = []
            for _ in range(20):
                time.sleep(2); cur = scr(); done = has(cur, "^Installé dans "); bad = has(cur, " : .*(impossible|refus|réponse|coupé|trop gros)")
                if done or bad: break
            new = sorted(set(sh("ls /sdcard/Gaming/Roms/gb/ 2>/dev/null").splitlines()) - before)
            if done and new:
                size = sh(f"stat -c %s '/sdcard/Gaming/Roms/gb/{new[0]}'").strip()
                ok(f"un homebrew se télécharge et se range dans sa console ({new[0]}, {size} octets)")
                shot_ci("homebrew-installe")
                if tap("^Retirer$", 5):
                    time.sleep(2.5)
                    if not (set(sh("ls /sdcard/Gaming/Roms/gb/ 2>/dev/null").splitlines()) - before): ok("« Retirer » enlève le fichier du homebrew")
                    else: ko("« Retirer » laisse le fichier du homebrew")
                else: ko("bouton « Retirer » absent après l'installation")
            else: ko("l'installation d'un homebrew échoue : " + " | ".join(n["text"][:140] for n in (bad or [])) + f" (fichiers nouveaux : {new})"); scr("(homebrew, échec)")
        else: info("aucun homebrew proposé (site injoignable ?) : installation non testée")
        nocrash("homebrew")
    else: ko("sous-menu Homebrew introuvable")
else: ko("onglet Découvrir introuvable")
etape_emulateurs()
for m, t in (("Découvrir", "Mes applis"), ("Atelier", "Optimisation"), ("Atelier", "Réglages")):
    tap(f"^{m}$", 6)
    if tap(f"^{t}$", 6): time.sleep(2); scr(f"({m} : {t})"); nocrash(f"sous-menu {t}")
    else: ko(f"sous-menu {t} introuvable dans {m}")

step("Réglages : tout le contenu, mots de passe masqués, téléchargement sans compte")
etape_reglages()

step("Installateur puis retour aux outils")
if tap("^Atelier$", 6) and tap("^Installation$", 6):
    ns = scr("(installateur)"); nocrash("installateur")
else: ko("installateur introuvable dans l'Atelier")
front()

step("Grosse bibliothèque : 600 jeux de plus")
import random
for d, ext in (("gba", "gba"), ("snes", "sfc"), ("nes", "nes"), ("megadrive", "md"), ("gb", "gb"), ("gbc", "gbc")):
    for i in range(100): mk(d, f"Gros Lot {d} {i:03d} (Europe).{ext}", 2048)
push("/tmp/roms/.", ROMS + "/")
ns = scr()
if not has(ns, "^Jeux$"): info("onglets non visibles")
tap("^Jeux$", 5); tap("^Consoles$", 3)
if not has(scr(), "^Mode console$"): tap("^Mode liste$", 5)
t = time.time()
if not outil_liste("^Actualiser$", 8): ko("Actualiser introuvable")
f = []
for _ in range(12):
    ns = scr(); f = has(ns, r"^Tout \((\d+)\)$")
    if f and f[0]["text"] == "Tout (617)": break
    time.sleep(2)
if f and f[0]["text"] == "Tout (617)": ok(f"617 jeux listés en {int(time.time()-t)} s")
else: ko(f"attendu Tout (617), obtenu {f[0]['text'] if f else 'rien'}"); scr("(grosse bibliothèque)")
nocrash("grosse bibliothèque")
if tap("^Mode console$"):
    time.sleep(2)
    if has(scr(), "jeux trouvés"): key("BUTTON_B")
    key("DPAD_RIGHT", "DPAD_RIGHT", "BUTTON_A"); time.sleep(2); ns = scr("(console avec 100 jeux et plus)")
    key(*["DPAD_RIGHT"] * 12, pause=0.25); info(f"position après 12 × ▶ : {pos(scr())}"); nocrash("défilement rapide")
    affichage("Grille"); key(*["DPAD_DOWN"] * 10, pause=0.25); nocrash("grille de 100 jeux"); affichage("Carrousel")
    # Les boutons ronds du haut mènent au reste de l'appli ; depuis l'accueil, une console de « Tes consoles » s'ouvre directement.
    key("BUTTON_B"); time.sleep(1.5); ns = scr("(consoles, boutons du haut)")
    if has(ns, "^Rechercher$") and has(ns, "^Mode liste$") and tap("^Accueil$", ns=ns):
        time.sleep(1.5); sh("input swipe 960 850 960 250 300"); time.sleep(1.5); ns = scr("(accueil, bas de page)"); shot_ci("accueil-consoles")
        c = [n for i, n in enumerate(ns[:-1]) if re.fullmatch(r"\d+ jeux?", ns[i + 1]["text"]) and re.search("Game Boy|Super N|Mega Drive|NES|Nintendo", n["text"])]
        if c:
            tapn(c[0]); time.sleep(3); ns = scr("(après appui sur une console de l'accueil)")
            if title(ns) == c[0]["text"]: ok(f"l'accueil ouvre directement « {c[0]['text']} » dans Jeux")
            else: ko(f"console « {c[0]['text']} » demandée depuis l'accueil, titre affiché : « {title(ns)} »")
        else: ko("« Tes consoles » introuvable en bas de l'accueil")
        nocrash("console ouverte depuis l'accueil")
    else: ko("boutons Accueil / Rechercher / Mode liste absents du mode console")
else: ko("« Mode console » introuvable")

step("Fermeture d'une appli en arrière-plan, comme en la balayant des applis récentes")
sh("am start -n com.android.settings/.Settings"); time.sleep(3); front(); time.sleep(1.5)
before = sh("am stack list")
info("avant : " + str(re.findall(r"taskId=\d+: com.android.settings/[^ ]*", before)))
sh("for t in $(am stack list 2>/dev/null | grep -E 'taskId=[0-9]+: com.android.settings/' | sed -E 's/.*taskId=([0-9]+).*/\\1/'); do am stack remove $t; done; am force-stop com.android.settings")
time.sleep(1.5); after = sh("am stack list")
if re.search(r"taskId=\d+: com.android.settings/", before) and not re.search(r"taskId=\d+: com.android.settings/", after) and not sh("pidof com.android.settings").strip(): ok("l'appli est retirée des tâches et arrêtée")
else: ko("l'appli n'a pas été retirée des tâches"); print(before[:600]); print(after[:600])
nocrash("fermeture d'une autre appli")

step("Format téléphone tenu debout : chaque écran tient dans la largeur")
etape_telephone()

step("Journaux")
print(sh(f"run-as {PKG} sh -c 'tail -25 files/frontend.log 2>/dev/null'"))
pid = sh(f"pidof {PKG}").strip()
errs = [l for l in subprocess.run(["adb", "logcat", "-d", "*:E"], capture_output=True, text=True, errors="replace").stdout.splitlines() if pid and f" {pid} " in l]
print(f"  erreurs Android de l'appli ({len(errs)}) :"); print("\n".join(l[:230] for l in errs[-40:]))
nocrash("fin du scénario")

print(f"\n=========== RÉSULTAT : {len(fails)} échec(s) en {int(time.time()-T0)} s ===========")
for f in fails: print("  -", f)
sys.exit(1 if fails else 0)
