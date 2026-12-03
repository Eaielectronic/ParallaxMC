# Collisions joueur / structures : pistes

Notes de travail du 2026-11-28. La section « Fait le 2026-11-28 » dit ce qui est déjà codé.

## Le problème

- Les boîtes (shulkers invisibles) ne couvrent qu'une petite zone autour de la position que le serveur connaît. La zone fine va jusqu'à 1 bloc, la zone grossière jusqu'à environ 2,25 blocs. Avec du ping ou une chute rapide, le client sort de la zone avant que les boîtes suivantes arrivent.
- Une boîte qui arrive alors que le joueur la chevauche déjà est ignorée par le client vanilla. Le joueur passe à travers.
- Le serveur rattrape ensuite le joueur à partir d'une position déjà vieille. C'est ce rattrapage qui produit les éjections et les téléportations.
- Mesuré avec le vrai client : une téléportation sur une maison inclinée fait traverser le plancher dans 3 cas sur 6, y compris avec l'ancien moteur.
- Mesuré en simulation : une chute de 20 blocs avec un ping de 3 ticks traverse les structures inclinées. Le plateau d'atterrissage codé ne se déclenche pas encore.

## Pistes retenues

### 1. Anneaux de détail

| Distance | Boîtes | Contenu |
|---|---|---|
| 0 à 2 blocs | 0,25, faces recalées sur la vraie surface | sols, murs, portes, plafonds |
| 2 à 5 blocs | 1 bloc | sols et murs |
| 5 à 15 blocs | 2 à 8 blocs | sols et murs, filet de sécurité |

- Les murs en grossier sont voulus. Être bloqué un instant vaut mieux que traverser puis être téléporté. L'anneau fin rouvre les passages quand on s'approche.
- Une grosse boîte ne doit jamais apparaître sur le joueur, sinon le client l'ignore. On la découpe donc autour de lui.
- Le dessus d'une grosse boîte de sol est au niveau du plancher, ou très légèrement dessous, jamais au-dessus.

### 2. Anneaux étirés vers l'avant

- Idée reprise des contacts « spéculatifs » des moteurs physiques : on prépare à l'avance tout ce qui peut être touché au pas suivant, dans une zone agrandie selon la vitesse.
- La zone s'étire de la vitesse multipliée par le ping, dans le sens du mouvement, et surtout vers le bas quand on tombe.

### 3. Ordre des échanges

- Les boîtes fines arrivent en premier. La grossière n'est retirée qu'une fois que le client a reçu les fines.
- On garde ou on retire une grosse boîte selon la distance de son bord le plus proche, jamais selon son centre. C'est un piège connu sur Roblox.
- Retirer une boîte n'éjecte jamais. Seul le rattrapage éjecte.

### 4. Boîtes prioritaires sur le joueur

- Dans un même tick, on envoie les paquets de boîtes avant tout paquet de déplacement ou de téléportation.
- À une téléportation près d'une structure, on envoie d'abord les boîtes de la destination. C'est ce que font les jeux Roblox à téléportations, qui chargent l'arrivée avant de déplacer le joueur.

### 5. Figer à l'arrivée

- C'est l'équivalent du chunk non chargé de Minecraft, où le client ne simule pas le joueur. Après une téléportation près d'une structure, la gravité passe à 0 via l'attribut vanilla `gravity`, pendant `2 × ping + 8` ticks au plus (20 max), ou jusqu'à la réception des boîtes.
- Codé dans le moteur natif, pas testé, pas déployé. À valider.

### 6. Pousser plutôt que téléporter

- Quand le joueur est quand même dans une structure, on le pousse doucement vers la sortie la plus proche. C'est ce que fait un plugin de portes mobiles, qui soulève l'entité au lieu de la laisser coincée.
- La téléportation reste le dernier recours, pour un enfoncement profond.

## Pentes douces et autres astuces vanilla

### Attribut `step_height` (depuis 1.20.5)

- Le serveur peut régler la hauteur de marche automatique du joueur (0,6 par défaut).
- Sur une pente douce, la grille de 0,25 forme un escalier de petites marches. Un `step_height` un peu relevé, par exemple 0,7 à 1,0, près d'une structure inclinée fait monter ces marches sans à-coups.
- Bugs connus aux valeurs élevées : marches mal gérées vers les colonnes hautes, chute au bord quand on est accroupi, montée dans des trous où l'on tient. À limiter aux structures inclinées et à des valeurs modestes.

### Attribut `gravity`

- Déjà utilisé par le moteur sur les rampes. Sert aussi pour le gel à l'arrivée (piste 5).

### Hauteur ouverte des shulkers (`peek`)

- Un shulker indépendant agrandit sa boîte vers le haut quand il s'ouvre, et en s'ouvrant il pousse les entités posées dessus.
- Idée : pour une pente, un shulker légèrement ouvert donne une boîte de hauteur intermédiaire. L'ouverture progressive soulève le joueur en douceur côté client, sans téléportation.
- À vérifier :
  - Un shulker monté sur une autre entité n'agrandissait pas sa boîte dans d'anciennes versions.
  - La poussée a eu des bugs : trop haut, ou 0,11 bloc par tick.

### Taille des shulkers (`scale`)

- De 0,0625 à 16 blocs. Ça permet les grosses boîtes de l'anneau lointain avec très peu d'entités.

### Rafraîchir les porteurs à l'arrêt

- Un plugin de navires a corrigé un tremblement du pont dû à un décalage de position côté client. Il masquait puis réaffichait les entités porteuses à l'arrêt du navire. À essayer si le pont tremble à l'arrêt.

### Happy ghast : analysé, pas mieux qu'un shulker

- Le joueur se tient dessus debout, sans être assis, comme sur un bloc. Sa boîte fait 4 × 4 blocs (adulte).
- Mais le jeu fige exprès le ghast tant qu'un joueur est à moins de 2 blocs au-dessus (champ `still_timeout`, remis à 10 à chaque tick). Dès que plus personne n'est dessus, il perd sa collision et éjecte ce qui reste.
- Le jeu le fige parce que le client vanilla ne sait pas emporter un joueur debout sur une entité qui bouge. C'est exactement notre limite avec les shulkers.
- Le forcer à bouger côté serveur donnerait une plateforme de 4 × 4 en une seule entité. Mais le joueur glisserait dessus comme sur nos boîtes, sans être emporté. Un shulker agrandi à 16 blocs fait déjà mieux.
- Ce que ça confirme : aucune entité vanilla n'emporte un joueur debout. Seul l'envoi de vitesse, ce que fait le moteur, ou le siège (mode pont), peuvent le faire.

### BigDoorsPhysics (cloné dans `ref/bigdoorsphysics`)

- Principe : un shulker invisible de 1 bloc, posé sur un porte-armure, pour chaque bloc de porte en mouvement. À chaque tick, le porte-armure est téléporté avec son passager.
- Joueur emporté : si la boîte d'un joueur chevauche un shulker, le plugin donne au joueur la vitesse de la porte × 1,5. Si le joueur est déjà au-dessus du milieu de la boîte, il est téléporté de 0,5 vers le haut, une seule fois. Les compteurs de vol du joueur sont remis à zéro, pour éviter le renvoi pour vol.
- Fin du mouvement : un joueur resté enfoncé dans une boîte est remonté au-dessus du centre, avec une marge, puis les shulkers sont supprimés.
- Masquage par joueur (ProtocolLib) : les shulkers apparaissent pour tout le monde à 10 000 blocs de hauteur. Les paquets de déplacement sont réécrits par joueur : un joueur proche les reçoit à la vraie position, un joueur loin à +10 000. Le shulker existe donc déjà côté client, et un seul paquet de téléportation suffit à l'amener sous le joueur.
- Ce qu'on en retient :
  - Leur méthode est plus simple et plus grossière que la nôtre. Ils n'ont rien pour le ping ni pour les chutes. Vitesse × 1,5 et téléportation de 0,5, c'est justement ce qu'on veut éviter.
  - Piste utile, la réserve garée : garder un stock de boîtes déjà créées chez le client, garées hors de vue, puis les amener d'un seul paquet de téléportation. C'est plus rapide qu'une création (apparition, taille, passager, invisibilité), donc utile pour l'anneau lointain et le gel à l'arrivée. Vérifié : aujourd'hui `Colliders.park` supprime le porteur et le shulker chez le client, donc chaque réutilisation recrée tout. Une vraie réserve garée enverrait un seul paquet de téléportation à la place.
  - Piste utile, les compteurs de vol : les remettre à zéro quand on emporte un joueur, pour éviter un renvoi pour vol sur les longs trajets en navire.

## Autres plugins de navires (clonés dans `ref/`)

| Plugin | Joueur debout sur un navire qui bouge | Technique |
|---|---|---|
| [Movecraft](https://github.com/APDevTeam/Movecraft) | Téléporté avec le navire | Les vrais blocs avancent d'un bloc à la fois. Les joueurs sont téléportés de la même distance, avec les drapeaux « vitesse et rotation relatives » : le client garde son élan et sa caméra. Saccadé par nature. Des chutes à travers sous forte charge sont signalées. |
| [BlockShips](https://github.com/def9a2a4/BlockShips) | Possible, « encore bogué » d'après son auteur | Modèle en display entities, collisions par shulkers sur porte-armures ou entités d'interaction. Pas de transport du joueur debout : les réglages « deck-physics » existent mais ne servent plus. Les passagers s'assoient sur des sièges (shulkers montés). |
| [SimpleShips](https://github.com/jemcdevitt/SimpleShips) | Non : les joueurs debout tombent à travers | Display entities sans collision. Les passagers doivent être assis. |
| [BigDoorsPhysics](https://github.com/bonn2/BigDoorsPhysics) | Poussé par la vitesse × 1,5 | Voir plus haut. |

Ce qu'on en retient :

- Aucun plugin connu ne fait mieux que nous pour un joueur qui marche sur une structure mobile. Tous l'assoient, le téléportent par pas, ou le laissent tomber.
- Astuce BlockShips à reprendre : quand le pont tremble, le client a une position des porteurs qui a dérivé de celle du serveur. Un simple `hideEntity` puis `showEntity` pour le joueur concerné force le client à repartir de la vérité serveur. Ils ont d'abord essayé la synchronisation par paquets et plusieurs approches compliquées. Au final, ce sont six lignes. À essayer à l'arrêt d'un navire, ou après une forte correction.
- Astuce Movecraft : les drapeaux de téléportation relative (`TeleportFlag.Relative.VELOCITY_*`, `VELOCITY_ROTATION`) déplacent le joueur sans casser son élan ni sa caméra. C'est utile pour nos rattrapages de dernier recours : une correction de position qui ne remet pas la vitesse à zéro se voit beaucoup moins.
- Plusieurs projets placent une entité d'interaction de même taille sur le collisionneur, pour que les clics ne passent pas à travers. À vérifier : clic droit et cassage de blocs sur nos structures quand un shulker est devant.

## Fait le 2026-11-28 (non commité)

- Anneau lointain dans `ParallaxMCVertex/native/src/lego/far.rs` : grille d'occupation d'1 bloc alignée sur le monde, cubes de 8, 4, 2 puis 1 bloc selon la distance au cœur fin, dessus recalé sur la vraie surface (emprise élargie de 0,3), 48 cubes au plus par structure, zone étirée vers le bas selon la chute prévue (48 blocs max). Portée = `colliders.radius` (15 par défaut, 2,5 ou moins coupe l'anneau).
- Détection de téléportation relevée de 1,2 à 6 blocs : un joueur lancé gardait une vitesse nulle, donc aucune boîte vers l'avant.
- Gel à l'arrivée envoyé par Java dans l'événement de téléportation, avant le paquet de téléportation, 6 ticks (+ ping/100).
- Les boîtes qui portent le joueur sont prioritaires dans le budget.
- Budget porté à 240 boîtes (protocole : 255 max).
- Flancs exposés sous les pieds coupés à 0,35 bloc (+ chute) : moins de boîtes inutiles sur les planchers inclinés.
- Dépénétration : la sortie est pénalisée vers l'avant (direction depuis la dernière position sûre), et la position sûre est cherchée du côté de l'ancienne.
- Section « How player collisions work » ajoutée dans `docs/gameplay.md`.

### Mesures

| Banc | Avant | Après |
|---|---|---|
| Chutes simulées (8, 20, 40 blocs, ping 0/3/6, 10 orientations, pont et barque) | 98/140 | 140/140 |
| Suite complète du banc : forçages / dérive h / dérive v / chutes | 371 / 47 / 141 / 4 | 352 / 37 / 98 / 3 |
| Vrai client, maison inclinée, porte fermée qui bloque | 0 à 1 sur 6 | 6 sur 6 |
| Vrai client, chutes de 0, 20, 40 blocs sur plateau incliné | non mesuré | 15/15 sans traversée |

- Piège trouvé : la batterie maison réassemblait au même endroit sans retirer l'ancienne structure, jusqu'à 8 maisons superposées. Les mesures réelles antérieures sont donc à jeter. Les scripts retirent maintenant la structure après chaque essai.

### Reste ouvert

- Escalade des murs fortement penchés (≥ 20°) : l'escalier de cubes offre des rebords. Essai de « chapeaux » sur les rebords abandonné, pas mieux.
- Porte ouverte en orientation mixte (30/12/8) et roulis 20 : bloquée avec le vrai client.
- Pentes douces : `step_height` pas nécessaire, les marches de 0,25 sont déjà sous 0,6.
- Réserve de boîtes garées : abandonnée. Un shulker apparu collisionne dès son arrivée, et aucun gain mesurable n'est attendu.

## Déjà fait dans cette série (non commité)

- Faces de mur recalées sur la vraie surface près du joueur, avec un léger retrait sur les structures tournées.
- Portes et trappes ouvertes sans collision.
- Plafonds remontés de 0,1 sur les structures inclinées.
- Tête « arrondie » au-dessus de 1,45 sur les structures inclinées.
- Les boîtes au niveau de la tête qui chevauchent le joueur ne sont plus envoyées, ce qui évite l'accroupissement forcé.
- Mode pont désactivé par défaut.
- Banc de mesure `ParallaxMCVertex/native/src/lego/sim/feel.rs` : murs, sol, portes, plafond, couloirs, chutes.

## Sources

- [Forum Roblox : chargement lent et chutes](https://devforum.roblox.com/t/help-with-slow-map-loading/2705006)
- [Forum Roblox : avions et streaming](https://devforum.roblox.com/t/streaming-enabled-w-aircrafts/321769)
- [Forum Roblox : pièces retirées selon leur centre](https://devforum.roblox.com/t/streaming-enabled-despawns-parts-right-in-front-of-player/63641)
- [Unity : CCD spéculative](https://docs.unity3d.com/Manual/speculative-ccd.html)
- [bepuphysics2 : détection continue](https://github.com/bepu/bepuphysics2/blob/master/Documentation/ContinuousCollisionDetection.md)
- [Gaffer On Games : Networked Physics](https://gafferongames.com/post/networked_physics_2004)
- [Wiki Minecraft : step_height](https://minecraft.wiki/w/Sneak)
- [MC-268917 : step_height et accroupi](https://bugs-legacy.mojang.com/browse/MC-268917)
- [MC-272808 : step_height et trous](https://bugs-legacy.mojang.com/browse/MC-272808)
- [AutoStep](https://modrinth.com/project/autostep)
- [MC-102479 : peek et boîte du shulker](https://bugs-legacy.mojang.com/browse/MC-102479)
- [MC-269178 : poussée du shulker](https://bugs.mojang.com/browse/MC-269178)
- [Add-on collisions de portes mobiles](https://modrinth.com/project/LhMAekCR)
- [BlockShips](https://crashdex.ru/plugin/blockships/version/68bg9zEu)
- [Happy Ghast](https://wiki.ronlab.site/content/minecraftwiki_en_all_maxi_2025-11/Happy_Ghast)
