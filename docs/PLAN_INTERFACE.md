# Nouvelle interface d'Odin Setup : plan validé

Maquette validée le 30/12/2026. Tout se construit sur la branche `feat/nouvelle-interface`, écran par écran, chaque lot testé en ligne.
Une seule fusion à la fin.

## Les cinq onglets

| Onglet | Rôle | Sous-menus |
|---|---|---|
| Accueil | Reprendre en un appui | reprendre, joués récemment, ta semaine, nouveautés, à régler |
| Jeux | Bibliothèque d'émulation | consoles, collections, fiche du jeu, changer de jeu, recherche |
| Ports | Jeux sans émulateur | recomp et décomp, Switch natif, jeux PC (DroidDeck, GameNative, Winlator) |
| Découvrir | Tout ce qui se télécharge | émulateurs, homebrew (catalogue permanent), mods et packs, thèmes, outils, listes GitHub, file de téléchargements |
| Atelier | Tout ce qui se règle | à régler, appareil et profils, optimisation, manette, sauvegardes, mises à jour, auto-test |

Boutons, partout : A valider, B retour, X options, Y favori, L1/R1 onglet, L2/R2 sous-menu ou console voisine, Start recherche,
Select réglages rapides.

L'appli ne télécharge jamais de jeux du commerce, de BIOS ni de clés.

## Lots

1. **Fait** : navigation à cinq onglets, écrans existants rangés en sous-menus, Accueil (reprendre, récents, semaine, consoles),
   temps de jeu compté au retour d'un jeu, Ports (ports installés, lanceurs PC), couvercle GameCube en quatre vues avec appui sur le bouton.
   Testé en ligne : scénario complet, 0 échec. Reste à regarder : le couvercle en quatre vues (passage court avec un jeu GameCube),
   le temps de jeu sur un vrai appareil, L1/R1 et L2/R2 à la manette.
2. **Fait** — Jeux : sous-menus Consoles / Collections / Recherche (L2/R2 ou pastilles), dix collections automatiques et collections
   de l'utilisateur, recherche partout (Start), fiche du jeu (X ou « Fiche du jeu ») avec résumé, année, genre, joueurs et note venus de
   ScreenScraper (réglage « Fiches des jeux »), temps de jeu, parties, état du fichier, émulateur, sauvegardes rapides RetroArch ;
   « Jouer » depuis la fiche passe par l'insertion ; « Encore ouverts » sur l'accueil pour changer de jeu ; L2/R2 = console voisine,
   L1/R1 = onglet. Reporté : réglages par jeu (lot 5, avec les profils), badges de mods et de traduction (lot 4), fluidité mesurée.
3. **Fait** — Ports : sous-menus Recomp et décomp / Switch natif / Jeux PC. Catalogue de 25 ports (`PortCatalog.kt`, sélection du pack
   Obtainium Recomp-Decomp), chacun installé depuis le dépôt de son auteur par le circuit habituel ; le fichier du jeu de l'utilisateur est
   reconnu dans sa bibliothèque et montré dans les étapes du port (le port prépare lui-même ses données à son premier lancement).
   Peanuts Native : état de l'appareil, jeux convertis, jeux compatibles. DroidDeck : carte graphique, mémoire, place, limite Android des
   processus enfants levée ou remise par Shizuku. Le catalogue de Recompa n'est pas repris (géré en privé, aucune autorisation de
   réutilisation) : Recompa s'installe et s'ouvre depuis la liste. `tools/ci/check_ports.py` vérifie les dépôts à chaque test en ligne.
   Reporté : liste des jeux de DroidDeck (non vérifiable), profil pour les jeux PC (lot 5).
4. **Fait** — Découvrir : sous-menus À la une / Émulateurs / Mes applis / Homebrew / Mods et packs / Thèmes / Listes GitHub.
   Homebrew : catalogue public de Homebrew Hub lu page par page (`HomebrewHub.kt`, API hh3.gbdev.io), jamais de « hackrom », le jeu est
   rangé dans le dossier de sa console. Patchs IPS / BPS / UPS (`RomPatch.kt`) posés dans `OdinSetup/Patchs`, appliqués sur une copie.
   Cinq thèmes de couleurs (`Skin`). Dépôts à connaître et dépôts suivis (GitHub, Codeberg), avec signalement des nouvelles versions.
   Historique des installations. Retour en arrière : l'APK installé est gardé dans `OdinSetup/Retour` avant chaque mise à jour, puis
   réinstallé par-dessus (`pm install -r -d`) ; la mise à jour quittée est mise de côté.
   Reporté : installation automatique des mods propres à chaque émulateur (écran large PS2, 60 i/s Switch, textures HD, codes) — à faire
   avec des essais sur l'appareil ; sous-menu Outils (déjà dans le catalogue des émulateurs) ; pause de la file de téléchargements.
5. **Fait** — Atelier : sous-menus À régler / Appareil et profils / Installation / Optimisation / Réglages. « À régler » liste chaque
   souci connu avec son bouton (Shizuku, consoles sans émulateur, étapes à la main, BIOS, fréquence de l'écran, mises à jour, fichiers
   abîmés) et l'état de l'installation. Diagnostic de lancement par-dessus l'écran (`LaunchDiag`) : fichier, BIOS, cœur, commande, et le
   bouton qui répare. Profils Éco / Équilibré / Max : résolution des consoles 3D (`UpscaleLevel.MAX` ajouté), réécrite par le circuit
   habituel. Mode Salon : affichage agrandi, automatique avec un écran ou une manette externe. Copie vers un autre appareil : `LanServer`
   sert le dossier Gaming et les réglages d'Odin Setup (`TransferBundle`) sur le réseau local, avec le protocole de Servir_Gaming.pyw.
   Non fait : réglages rapides par-dessus un jeu, profil par jeu, fréquence d'écran et ventilation dans les profils, copie des
   sauvegardes internes des émulateurs.

## Lot 6 — retours du premier essai sur téléphone (rapport 192)

Fait : menu de l'Atelier à la place de la rangée d'onglets, réglages rangés en neuf catégories, thème commun aux anciens écrans,
installateur avec rangée d'étapes, Optimisation et Mes applis refaits, mode liste refait (insertion au lancement, fiche par « i »),
logos des consoles sur l'accueil (ScreenScraper, ou `OdinSetup/Assets/Logos`), écran-titre du jeu sur l'écran de la console pendant
l'insertion, émulateur au choix pour un jeu précis, homebrew NES.
Garde-fous : installation silencieuse bornée dans le temps, bouton « Annuler » sur tous les écrans, plus de plein écran pendant une
installation, bouton de sortie sur l'écran d'attente, question avant de fermer un jeu resté ouvert.
Homebrew Hub : les fichiers se téléchargent sous `/static/<dossier>/entries/<jeu>/<fichier>` (la route de la documentation répond 404).

Non fait : réglages rapides par-dessus un jeu, sauvegardes listées dans la fiche, fluidité mesurée, « Préparer » automatique des
ports, liste des jeux DroidDeck, mods par émulateur, téléchargement de patchs, thèmes en mode console, fréquence d'écran et
ventilation dans les profils, sauvegardes internes des émulateurs dans la copie. Vues de console à fournir pour les consoles
autres que Game Boy et GameCube (chaque jeu de vues demande ses mesures).

## À vérifier avant de coder le lot concerné

- Homebrew Hub : API documentée dans gbdev/homebrewhub (API.md) ; chaque jeu garde sa licence, affichée sur sa ligne.
- Mods par émulateur : PCSX2/pcsx2_patches n'affiche pas de licence ; vérifier ce que NetherSX2 embarque déjà avant tout téléchargement.

## Vues de console (insertion réaliste)

Fichiers posés par l'utilisateur dans `OdinSetup/Assets/Consoles`, jamais dans le dépôt (png ou webp, fond transparent, cadrés serré).
Le nom de la console est ce qui précède le premier tiret bas. Quatre familles, selon la façon dont le jeu entre :

| Famille | Vues attendues | Consoles mesurées |
|---|---|---|
| Portable | `_face`, `_dos`, `_tranche` (même hauteur) | gb, gbc, gba, nds, n3ds, gamegear, psp, psvita, switch |
| Couvercle | `_fermee`, `_ouverte`, et en option `_entrouverte`, `_mi_ouverte` (même cadre) | gc, psx, saturn, dreamcast, segacd |
| Tiroir | `_fermee`, `_tiroir` (le tiroir sorti seul, même cadre), en option `_trou` (l'ouverture dans la façade) | ps2, xbox, xbox360 |
| Fente | `_vue`, ou `_fermee` + `_ouverte` quand un volet s'ouvre d'abord | snes, n64, megadrive, mastersystem, sega32x, pcengine, nes, wii, wiiu, ps3, arcade |

Les mesures (fente, plateau, écran, voyant) sont dans `ConsoleViewsInsert.kt`, en fractions de l'image : elles ont été prises sur les vues
de l'utilisateur. Une console sans vues garde la photo de ScreenScraper, puis le gros plan dessiné.
