# Odin Setup

Appli Android (Kotlin, Jetpack Compose) pour une console AYN Odin 2 Portal ou un téléphone dédié à l'émulation. Elle installe et règle les émulateurs par Shizuku, et présente tes jeux dans « Ma Bibliothèque ». Gratuite, sans publicité.

**Elle ne fournit ni jeu, ni BIOS, ni clé, ni image de jeu.**

## Installer

Dernière version : https://github.com/YA-HAA/OdinSetup/releases/latest (fichier `OdinSetup.apk`). Ensuite l'appli se met à jour seule : Atelier › Réglages.

Il faut [Shizuku](https://github.com/RikkaApps/Shizuku), que l'appli sait installer : Atelier › À régler.

## Ce qu'elle fait

| Onglet | Rôle |
|---|---|
| Accueil | Reprendre une partie, tes consoles, ta semaine de jeu |
| Jeux | La bibliothèque, en liste ou en mode console ; tri, corbeille, fichiers à vérifier |
| Ports | Jeux refaits pour tourner sans émulateur, jeux Switch natifs, jeux PC |
| Découvrir | Émulateurs, mises à jour, homebrew, mods et codes de triche, thèmes, dépôts GitHub |
| Atelier | Installation guidée, à régler, optimisation, réglages, auto-test et diagnostic |

- Les jeux sont reconnus par leur contenu : empreinte (listes No-Intro) pour les cartouches, numéro de série (listes Redump) pour les disques.
- Images et vidéos viennent de ScreenScraper avec tes propres identifiants, une fois par jeu, puis restent sur l'appareil.
- Un jeu s'ouvre même si son dossier n'a jamais été choisi dans l'émulateur : l'appli lui prête ce fichier, et lui seul, en lecture seule.
- Musique d'ambiance : tes fichiers dans `OdinSetup/Musique`, nommés d'après la console (`gba.mp3`, `snes.ogg`…).

## Organisation du code

- `:catalog` : tout ce qui n'a pas d'écran. Catalogue et téléchargements (`catalog`), configuration des émulateurs (`autosetup`), réglages système par Shizuku (`booster`), lecture et reconnaissance des jeux (`library`). Testé en JUnit.
- `:app` : les écrans, et leur logique dans `app.odinsetup.app.logic` :
  - `AppState.kt` : tout ce qui s'affiche, dans une seule classe (`AppUi`) ;
  - `AppCore.kt` : ce que tous les domaines partagent (état, réglages gardés, réseau, Shizuku) ;
  - un fichier `…Feature.kt` par domaine (bibliothèque, lancement, triches, applis…) ;
  - `AppViewModel.kt` : relie le tout et démarre ce qui doit l'être.
- Listes de ports et de mods : `catalog/src/main/resources/lists`. L'appli les relit ici chaque jour : une ligne ajoutée arrive sans nouvelle version.

Dans du code qui peut être arrêté, utiliser `attempt { }` et non `runCatching { }`, qui avale l'annulation.

## Vérifications

| Workflow | Quand | Quoi |
|---|---|---|
| Build APK | chaque pull request, chaque fusion | tests unitaires, lint, APK ; publie une version après une fusion sur `main` |
| Test émulateur | à la demande | `complet` : tout le scénario ; `court` : liste et format téléphone ; `reel` : vrais émulateurs avec le vrai Shizuku |
| Vérif émulateurs | à la demande | les commandes de lancement correspondent-elles encore aux dernières versions ? |

Les essais se font sur l'APK publiée, pas sur une version de développement.

`app/debug.keystore` est dans le dépôt exprès : avec une autre clé, Android refuserait la mise à jour par-dessus la version installée. Cette clé est donc publique : n'installe Odin Setup que depuis les versions de ce dépôt.

## Sécurité

- HTTPS pour tout ce qui vient d'Internet ; paquet de chaque APK vérifié avant installation, empreinte SHA-256 quand GitHub la fournit.
- Chemins et paquets validés avant chaque commande.
- Le partage vers un autre appareil reste sur le réseau local, demande un code et s'arrête au bout de trente minutes.
- Les diagnostics envoyés ne contiennent aucun nom de jeu.

Licence : voir `LICENSE`.
