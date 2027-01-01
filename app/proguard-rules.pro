# L'appli publiée est optimisée (code inutile retiré, code utile accéléré) mais pas renommée : les rapports d'erreur restent lisibles.
-dontobfuscate

# Service créé par Shizuku dans un autre processus, d'après son nom : rien dans le code ne l'appelle, l'optimiseur le croirait inutile.
-keep class app.odinsetup.booster.ShellUserService { *; }
-keep class app.odinsetup.booster.IShellService** { *; }
