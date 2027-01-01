# Fonctions communes aux essais dans l'émulateur. À charger avec « . prepare-app.sh » une fois PKG défini.

# Commande dans le dossier privé de l'appli. Par root, que l'image de test autorise : l'APK essayée est celle qui est publiée, sans accès debug.
# Les fichiers posés reprennent le propriétaire et l'étiquette du dossier, sinon l'appli ne pourrait pas les réécrire.
in_app() {
  adb shell "su 0 sh -c 'cd /data/data/$PKG && mkdir -p files shared_prefs && $1; chown -R \$(stat -c %u:%g .) files shared_prefs; chcon -R \$(stat -c %C .) files shared_prefs'" </dev/null
}

# Installe l'appli, ouverte d'emblée sur la bibliothèque.
install_app() {
  # « Pixel Launcher ne répond pas » : sur une machine de test lente, cette fenêtre du système cachait l'appli. Les blocages et plantages
  # d'Odin Setup, eux, sont lus dans le journal d'Android.
  adb shell settings put global hide_error_dialogs 1
  adb install -r "$1" | tail -1
  adb shell appops set --uid $PKG MANAGE_EXTERNAL_STORAGE allow
  printf '<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map><boolean name="start_on_library" value="true" /><boolean name="front_end" value="true" /></map>\n' > /tmp/prefs.xml
  adb push /tmp/prefs.xml /data/local/tmp/prefs.xml >/dev/null
  in_app "cp /data/local/tmp/prefs.xml shared_prefs/odinsetup.xml"
}

# Écran de console portable : paysage 1920 × 1080, comme l'Odin 2 Portal.
wide_screen() { adb shell wm size 1920x1080; adb shell wm density 320; sleep 8; }
