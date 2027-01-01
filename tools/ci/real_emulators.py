#!/usr/bin/env python3
"""Essai réel : installe de vrais émulateurs dans l'émulateur Android, pose un faux fichier de jeu par console, puis lance l'auto-test de l'appli
avec le vrai Shizuku. Le rapport dit quel émulateur s'ouvre sur son jeu ; « OdinJeux » dit lequel a réellement lu le fichier prêté.
Limites : processeur x86 (certains émulateurs ARM s'arrêtent, signal SIGILL) et faux jeux (aucune image à attendre)."""
import json, os, subprocess, sys, time
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import check_emulators as ce
import ui

PKG = "app.odinsetup"; ROMS = "/sdcard/Gaming/Roms"
IDS = """org.ppsspp.ppsspp org.dolphinemu.dolphinemu me.magnum.melonds com.seedlessds.app org.azahar_emu.azahar com.nanodata.armsx com.armsx2
xyz.aethersx2.android com.flycast.emulator info.cemu.cemu.watermelonu com.armsx3 com.rfandango.haku_x com.joeysretro.joey64 aenu.aps3e""".split()
GAMES = {"psp": "P.iso", "gc": "G.iso", "wii": "W.iso", "nds": "N (Europe).nds", "n3ds": "T.3ds", "psx": "S.chd", "ps2": "D.iso", "dreamcast": "C.chd", "wiiu": "U.wua", "ps3": "Q.iso", "xbox": "X.iso", "n64": "Z (Europe).z64"}


def sh(c, t=60): return subprocess.run(["adb", "shell", c], capture_output=True, text=True, errors="replace", stdin=subprocess.DEVNULL, timeout=t).stdout
def key(*ks):
    for k in ks: sh(f"input keyevent KEYCODE_{k}"); time.sleep(0.2)
def tap(pat, secs=8): r = ui.tap(pat, secs); time.sleep(1.5); return r


def install():
    apps = {a["id"]: a for a in json.load(open(ce.SNAP, encoding="utf-8"))["apps"]}
    for i in IDS:
        try:
            tag, url = ce.resolve(apps[i], json.loads(apps[i]["additionalSettings"]))
            with ce.req(url, {"User-Agent": "Obtainium/1.0"} if "github" not in url else None, 300) as r, open("/tmp/e.apk", "wb") as f: f.write(r.read())
            o = subprocess.run(["adb", "install", "-r", "-g", "/tmp/e.apk"], capture_output=True, text=True, stdin=subprocess.DEVNULL)
            print("installé    " if "Success" in o.stdout else "non installé", i, tag, "" if "Success" in o.stdout else (o.stdout + o.stderr)[-160:], flush=True)
        except Exception as e: print("non installé", i, e, flush=True)


def main():
    install()
    for d, f in GAMES.items(): sh(f"mkdir -p {ROMS}/{d}; head -c 3000000 /dev/urandom > '{ROMS}/{d}/Essai {f}'")
    sh(f"am start -n {PKG}/{PKG}.app.MainActivity"); time.sleep(8)
    tap("^Atelier$"); tap("^À régler$"); time.sleep(3)
    if tap("^Autoriser$", 5): time.sleep(2); tap("^Allow all the time$", 8)
    time.sleep(3); tap("^Jeux$"); time.sleep(4)
    if ui.find("jeux trouvés"): key("BUTTON_B"); time.sleep(1)
    tap("^Actualiser$", 5); time.sleep(6)
    if ui.find("jeux trouvés"): key("BUTTON_B"); time.sleep(1)
    subprocess.Popen("adb logcat -v time -s OdinJeux > /tmp/jeux.txt", shell=True)
    tap("^Mode liste$", 5); tap("^Atelier$"); tap("^À régler$"); time.sleep(3)
    if not tap("^Lancer l'auto-test complet$"): print("auto-test introuvable"); ui.show("(au moment de l'échec)"); return 1
    t = time.time()
    while time.time() - t < 1800 and not ui.find("Test de la manette|Question 1"): time.sleep(15)
    key("BUTTON_A", "BUTTON_B", "BUTTON_X", "BUTTON_Y", "BUTTON_L1", "BUTTON_R1", "DPAD_UP", "DPAD_DOWN", "DPAD_LEFT", "DPAD_RIGHT"); time.sleep(4)
    for _ in range(4): tap("^Je ne sais pas", 6)
    time.sleep(5)
    rep = ui.in_app("cat files/last_selftest.log")
    print(rep); print("=== Émulateurs qui ont lu le jeu prêté par l'appli ===")
    print("\n".join(sorted({l.split("jeu ouvert par ")[1].strip() for l in open("/tmp/jeux.txt", errors="replace") if "jeu ouvert par " in l})) or "aucun")
    crash = subprocess.run(["adb", "logcat", "-d", "-b", "crash"], capture_output=True, text=True, errors="replace").stdout
    if f"Process: {PKG}" in crash: print("Odin Setup a planté :\n" + crash[:3000]); return 1
    if f"ANR in {PKG}" in subprocess.run(["adb", "logcat", "-d"], capture_output=True, text=True, errors="replace").stdout: print("Odin Setup s'est bloqué (ANR)"); return 1
    return 0 if "l'émulateur s'ouvre sur le jeu pour" in rep else 1


if __name__ == "__main__": sys.exit(main())
