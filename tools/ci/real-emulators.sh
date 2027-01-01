#!/usr/bin/env bash
# Prépare l'émulateur Android (appli, vrai Shizuku démarré par adb) puis joue real_emulators.py. Usage : real-emulators.sh chemin/app.apk
set -u
APK="${1:?apk}"; PKG=app.odinsetup; HERE="$(dirname "$0")"
. "$HERE/prepare-app.sh"
install_app "$APK"
adb shell appops set --uid $PKG SYSTEM_ALERT_WINDOW allow
wide_screen
U=$(gh api repos/RikkaApps/Shizuku/releases/latest --jq '.assets[]|select(.name|endswith(".apk")).browser_download_url' | head -1); echo "Shizuku : $U"
curl -sSL -o /tmp/shizuku.apk "$U"; adb install -r -g /tmp/shizuku.apk | tail -1
L=$(adb shell pm path moe.shizuku.privileged.api | tr -d '\r' | sed 's/package://;s#/base.apk##'); adb shell "$L/lib/x86_64/libshizuku.so" | tail -2
python3 "$HERE/real_emulators.py"
