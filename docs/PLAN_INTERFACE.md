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
4. Découvrir : homebrew (Homebrew Hub), mods et packs (patchs PCSX2, NXGraphicsPatches, traductions par patch), thèmes, listes GitHub
   avec dépôts à suivre, file de téléchargements, retour en arrière après une mise à jour.
5. Atelier : à régler (chaque souci avec son bouton), diagnostic de lancement, appareil et profils (Éco, Équilibré, Max), mode Salon,
   copie de l'installation vers un autre appareil.

## À vérifier avant de coder le lot concerné

- Lot 4, déjà relevé : Homebrew Hub (gbdev/database) est en GPLv3 pour le projet, mais chaque jeu garde sa propre licence : ne proposer
  que les entrées dont la licence autorise la redistribution, et lire le schéma (`schemas/`) pour le champ exact. Game Boy et Game Boy Color
  seulement dans ce dépôt (GBA et NES ont leurs propres bases). PCSX2/pcsx2_patches : aucune licence affichée, patchs faits pour être
  livrés avec PCSX2 ; vérifier d'abord ce que NetherSX2 embarque déjà avant d'en télécharger.
- Lot 4, reste à vérifier : NXGraphicsPatches (licence), GameBanana (conditions de l'API), sources de thèmes.

## Vues de console (insertion réaliste)

Fichiers posés par l'utilisateur dans `OdinSetup/Assets/Consoles`, jamais dans le dépôt : `gb_face`, `gb_dos`, `gb_tranche`,
`gc_fermee`, `gc_entrouverte`, `gc_mi_ouverte`, `gc_ouverte`. Le nom de la console est ce qui précède le premier tiret bas.
