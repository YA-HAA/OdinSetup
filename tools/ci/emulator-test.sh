#!/usr/bin/env bash
# Test de bout en bout dans l'émulateur : installe l'APK, active le mode test (shell local à la place de Shizuku), puis joue le scénario.
# Usage : [PASSAGE=court] emulator-test.sh chemin/app.apk
set -u
APK="${1:?apk}"; PKG=app.odinsetup; HERE="$(dirname "$0")"
. "$HERE/prepare-app.sh"
adb logcat -c
install_app "$APK"
adb shell appops set $PKG MANAGE_EXTERNAL_STORAGE allow
in_app "touch files/test_mode"
wide_screen
# Journal Android tenu en continu : si l'émulateur tombe, ses derniers messages restent lisibles.
(adb logcat -v time > /tmp/logcat.txt 2>/dev/null &)
# Sources des ports et des homebrews (information seulement).
python3 "$HERE/check_ports.py" || true
python3 "$HERE/check_homebrew.py" || true
python3 "$HERE/scenario.py"
