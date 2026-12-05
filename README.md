# Odin Setup

Appli Android (Kotlin + Jetpack Compose, thème noir OLED) pour configurer une console AYN Odin 2 Portal ou un smartphone Android dédié à l'émulation : catalogue d'émulateurs (Obtainium Emulation Pack), Booster système via Shizuku, Autopilot 1-clic, détection de l'appareil et des manettes.

## Télécharger l'APK

Chaque build de `main` publie une release : https://github.com/YA-HAA/OdinSetup/releases/latest (fichier `OdinSetup.apk`). Dépôt privé : il faut être connecté à GitHub.

## Compiler avec GitHub Actions

1. Crée un dépôt GitHub vide, puis pousse le contenu de ce dossier sur la branche `main` :
   ```
   git init -b main
   git add .
   git commit -m "Premier import"
   git remote add origin https://github.com/<toi>/<depot>.git
   git push -u origin main
   ```
2. Onglet **Actions** du dépôt : le workflow « Build APK » se lance tout seul (ou via « Run workflow »).
3. À la fin, télécharge l'artefact **OdinSetup-debug-apk** (zip contenant `app-debug.apk`).
4. Si ça échoue, l'artefact **test-reports** contient le détail des tests ; le log de l'étape « Tests unitaires + APK debug » contient les erreurs de compilation.

`app/debug.keystore` est commité exprès : sans lui, chaque build signerait l'APK avec une clé différente et Android refuserait la mise à jour par-dessus la précédente. Ce n'est pas une clé de publication.

## Structure

- `:catalog` : catalogue, résolution des releases, téléchargement, installation, Booster, moteur d'auto-setup (configs, cœurs RetroArch, Turnip, tri des ROMs).
- `:app` : écrans (Accueil, Émulateurs, Optimisation, Réglages), profils d'appareil, détection des manettes, aperçus visuels.
- `app/src/main/assets/device_profiles.json` : les 3 profils. Les photos vont dans `app/src/main/assets/devices/` (`odin2_portal.png`, `phone_gamepad.png`, `phone_touch.png`) ; sans photo, une illustration dessinée est affichée.

## Navigation

L1 / R1 changent d'onglet ; le D-pad et A naviguent dans les écrans ; tout fonctionne aussi au tactile.

## Avant le premier Auto-Setup

1. Installe et démarre Shizuku (onglet Réglages : assistant débogage sans fil).
2. Autorise Odin Setup dans Shizuku.
3. Lance d'abord l'Auto-Setup avec **Mode test** activé et lis le journal.

## Ce qui est vérifié, et ce qui ne l'est pas

Rien n'a été compilé ni lancé sur une console pendant l'écriture : le premier build GitHub Actions est le premier vrai test.

Clés de config : celles marquées `verified = false` dans `ConfigEngine.kt` et `SetupChoices.kt` n'ont pas été confirmées par une documentation. Elles sont écrites par défaut (réglage « Écrire aussi les clés non recoupées »), après une copie `.bak` du fichier d'origine. L'onglet Optimisation propose « Restaurer les configs d'émulateurs (.bak) ».

Mapping manette : non écrit. Le dépôt RobZombie9043/odin-external-controller-setup fournit des profils propres à des manettes précises (DualSense, Xbox) et des projets Tasker, pas un format générique. Seul `input_overlay_enable` de RetroArch est réglé selon la détection de manette.

Cœurs RetroArch dans le stockage partagé : la copie vers `/storage/emulated/0/RetroArch/cores/` fonctionne, mais Android interdit en général d'exécuter du code depuis ce stockage. Le réglage « dossier partagé (expérimental) » est donc désactivé par défaut. Test en 2 minutes :
1. Active-le, lance l'Auto-Setup.
2. Dans RetroArch : Charger un cœur. Si les cœurs apparaissent et qu'un jeu SNES démarre, c'est bon.
3. Sinon : désactive le réglage, puis Optimisation → Restaurer les configs (.bak). Tu peux aussi télécharger les cœurs depuis RetroArch (Online Updater).

Pilotes Turnip : la page de K11MCH1/AdrenoToolsDrivers ne montrait pas de releases lors de l'écriture. L'appli cherche les `.zip` dans les releases, puis à la racine du dépôt ; si rien n'est trouvé elle le dit. Le dépôt et un filtre sur le nom sont réglables.

Shaders : les chemins de presets (`crt/crt-geom.slangp`, etc.) ne sont pas vérifiés ; l'installation des shaders demande `unzip` sur la console.

## Sécurité

HTTPS uniquement ; nom de paquet de l'APK vérifié avant installation ; SHA-256 vérifié quand GitHub le fournit ; commandes shell construites par l'appli avec chemins et paquets validés ; debloat limité à 5 paquets, jamais `com.ayn.*` ni `com.qualcomm.*` ; sauvegarde des réglages système écrite une seule fois ; tri des ROMs sans écrasement ni suppression, après confirmation, annulable.
