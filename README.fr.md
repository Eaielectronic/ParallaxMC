[English](README.md) | Français

# ParallaxMC

ParallaxMC est un plugin pour Paper et Purpur. Il fait bouger des structures faites de blocs : bateaux, plateformes, véhicules, ascenseurs, manèges. La physique tourne côté serveur, dans Rapier (écrit en Rust). Le client reste vanilla, donc personne n'a besoin d'installer de mod.

Pour démarrer : mettre `ParallaxMC.jar` dans `plugins/` (ou les trois jars séparés `ParallaxMC-Engine.jar`, `ParallaxMC-Render.jar` et `ParallaxMC-Vertex.jar`), redémarrer le serveur, puis lancer `/parallax spawn boat` et `/parallax pilot`. Le détail de l'installation, de la configuration et des commandes est dans [docs/](docs/). Pour compiler, c'est `./build.sh` (voir `docs/building.md`).

Le site du projet : [parallaxmc.appel.ovh](https://parallaxmc.appel.ovh). Le wiki, avec les guides et la liste des commandes : [parallaxmc.appel.ovh/wiki](https://parallaxmc.appel.ovh/wiki).

## Historique du dépôt

L'historique git a été réinitialisé à la version 1.0.0. Les anciens commits sont archivés hors du dépôt.
