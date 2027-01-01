#!/usr/bin/env bash
# Prépare l'émulateur Android (appli, vrai Shizuku démarré par adb) puis joue real_emulators.py. Usage : real-emulators.sh chemin/app-debug.apk
set -u
APK="${1:?apk}"; PKG=app.odinsetup
adb install -r "$APK" | tail -1
adb shell appops set --uid $PKG MANAGE_EXTERNAL_STORAGE allow
adb shell appops set --uid $PKG SYSTEM_ALERT_WINDOW allow
printf '<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map><boolean name="start_on_library" value="true" /><boolean name="front_end" value="true" /></map>\n' > /tmp/prefs.xml
adb push /tmp/prefs.xml /data/local/tmp/prefs.xml >/dev/null; adb shell chmod 644 /data/local/tmp/prefs.xml
adb shell "run-as $PKG sh -c 'mkdir -p shared_prefs; cp /data/local/tmp/prefs.xml shared_prefs/odinsetup.xml'" </dev/null
adb shell wm size 1920x1080; adb shell wm density 320; sleep 8
U=$(gh api repos/RikkaApps/Shizuku/releases/latest --jq '.assets[]|select(.name|endswith(".apk")).browser_download_url' | head -1); echo "Shizuku : $U"
curl -sSL -o /tmp/shizuku.apk "$U"; adb install -r -g /tmp/shizuku.apk | tail -1
L=$(adb shell pm path moe.shizuku.privileged.api | tr -d '\r' | sed 's/package://;s#/base.apk##'); adb shell "$L/lib/x86_64/libshizuku.so" | tail -2
python3 "$(dirname "$0")/real_emulators.py"
