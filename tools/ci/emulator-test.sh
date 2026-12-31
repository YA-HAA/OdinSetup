#!/usr/bin/env bash
# Test de bout en bout dans l'émulateur : installe l'APK, active le mode test (shell local à la place de Shizuku), puis joue le scénario.
# Usage : emulator-test.sh chemin/app-debug.apk
set -u
APK="${1:?apk}"; PKG=app.odinsetup
adb logcat -c
adb install -r "$APK" | tail -1
adb shell appops set --uid $PKG MANAGE_EXTERNAL_STORAGE allow
adb shell appops set $PKG MANAGE_EXTERNAL_STORAGE allow
adb shell "run-as $PKG sh -c 'mkdir -p files shared_prefs; touch files/test_mode; ls files'" </dev/null
printf '<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map><boolean name="start_on_library" value="true" /><boolean name="front_end" value="true" /></map>\n' > /tmp/prefs.xml
adb push /tmp/prefs.xml /data/local/tmp/prefs.xml >/dev/null
adb shell chmod 644 /data/local/tmp/prefs.xml
adb shell "run-as $PKG sh -c 'cp /data/local/tmp/prefs.xml shared_prefs/odinsetup.xml'" </dev/null
# Écran de console portable : paysage 1920 × 1080, comme l'Odin 2 Portal.
adb shell wm size 1920x1080
adb shell wm density 320
sleep 8
adb shell dumpsys window displays | grep -o "cur=[0-9x]*" | head -1
# Journal Android tenu en continu : si l'émulateur tombe, ses derniers messages restent lisibles.
(adb logcat -v time > /tmp/logcat.txt 2>/dev/null &)
# Sources des ports (information seulement) : chaque dépôt a-t-il encore une version avec un APK ?
python3 "$(dirname "$0")/check_ports.py" || true
python3 "$(dirname "$0")/check_homebrew.py" || true
python3 "$(dirname "$0")/scenario.py"
