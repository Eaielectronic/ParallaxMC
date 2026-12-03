# Blocs vivants sur les structures

Ici, c'est la liste des blocs de Minecraft 26.3 qu'il faut faire marcher sur les structures posées (le chantier) et relier au vrai monde. Dans le tableau, « Chantier » veut dire que le bloc marche sur une structure, donc sa copie vit dans le monde caché `rustengine_chantier`. « Relié » veut dire que son effet arrive jusqu'au vrai monde : sons, redstone, objets, entités, fluides et joueurs.

Les blocs purement décoratifs et inertes ne sont pas dans la liste. Les familles de couleurs et de bois sont sur une seule ligne, et les autres variantes sont mises entre parenthèses.

Une ligne passe à « oui » seulement quand un banc l'a vérifié : bots mineflayer dans test/bots (nether.js, end.js, bords.js, contacts.js, vivants.js, reste.js, reste2.js, reste3.js, reste4.js, reste5.js, lumiere.js, divers2.js, wagons.js, et les scénarios visuel et wagon de vrai.py) et vrai client piloté (test/bots/vrai.py).

## Dimensions

Le chantier existe en trois exemplaires : `rustengine_chantier`, `rustengine_chantier_nether` et `rustengine_chantier_end`. Une structure vit dans celui qui correspond à la dimension de son monde réel. Le vanilla y applique donc les vraies règles : lave rapide et qui coule loin dans le Nether, eau qui s'évapore, glace qui disparaît au lieu de fondre, éponge mouillée qui sèche, feu éternel sur la netherrack, portail du Nether impossible à allumer dans l'End, lumière du ciel absente dans le Nether.

La lumière des blocs d'une structure arrive dans le vrai monde : des blocs de lumière invisibles suivent chaque source (torche, lanterne, barre de l'End, améthyste, bloc de lumière). Ils sont retirés quand la structure bouge ou disparaît.

Les motifs des bannières et les objets posés sur les étagères sont dessinés sur la structure par des affichages d'objets, lus dans le chantier. Une structure qui en porte ne se fige pas en blocs réels. Les blocs de commande d'une structure s'exécutent à leur vraie place dans le vrai monde, donc `@p` et `~ ~ ~` visent le bon endroit.

Échelles, lianes, échafaudages, toiles et neige poudreuse d'une structure droite sont envoyés en faux blocs au seul joueur qui s'en approche. Son client grimpe, ralentit ou s'enfonce alors exactement comme en vanilla. Sur une structure penchée, une aide côté serveur prend le relais.

Un wagonnet posé sur les rails d'une structure a un jumeau qui roule dans le chantier avec les règles vanilla : rails propulsés, rails détecteurs, rails activateurs, pentes et virages. Le vrai wagonnet suit ce jumeau à chaque tick, tourne avec la structure et garde son joueur assis. Il glisse vers le bas quand la structure penche, il est poussé par l'inertie quand elle accélère ou tourne, et il tombe dans le vrai monde quand elle penche de plus de 55 degrés ou quand il sort de ses rails. Un wagonnet posé sans rails sur le pont d'une structure est porté de la même façon. Un wagonnet, porté ou libre, s'arrête contre les autres structures et contre le terrain, et il est poussé quand elles bougent. Le coffre et l'entonnoir du wagonnet partagent leur contenu avec le jumeau, le wagonnet four prend le charbon du joueur, et le wagonnet TNT amorcé explose à sa vraie place. Sur le vrai client, le wagonnet suit la pente le long des rails, mais il ne peut pas pencher sur le côté.

Un conduit actif dans le chantier donne la force du conduit aux vrais joueurs mouillés à sa portée, y compris dans l'eau de la structure. Une créature qui meurt près d'un catalyseur de sculk de la structure lui donne son expérience, et le sculk se propage dans le chantier.

Ce que le chantier ne peut pas faire seul est relu dans le monde réel, avec les attributs d'environnement de 26.3 : règle des lits (exploser, poser le point de réapparition, dormir), ancre de réapparition, seau d'eau, lave et eau qui débordent dans le monde. Les portails du Nether et de l'End et la passerelle posés sur une structure téléportent les joueurs, les créatures et les objets qui les touchent, même quand la structure bouge. Une structure du Nether ou de l'End sauvegardée avant ce découpage est déplacée vers le bon chantier au démarrage.

## Portes et ouvertures

| Bloc | Ce qu'il fait | Variantes | Chantier | Relié |
|---|---|---|---|---|
| `oak_door` | Clic droit pour ouvrir et fermer, double porte à deux demi-blocs, son relayé | spruce, birch, jungle, acacia, cherry, dark_oak, pale_oak, mangrove, poplar, bamboo, crimson, warped | oui | oui |
| `iron_door` | Ne s'ouvre que par redstone, même forme que la porte en bois | | oui | oui |
| `copper_door` | Comme les portes en bois, avec l'oxydation | exposed, weathered, oxidized et versions cirées | oui | oui |
| `oak_trapdoor` | Clic droit, ouverture possible par redstone, son relayé | spruce, birch, jungle, acacia, cherry, dark_oak, pale_oak, mangrove, poplar, bamboo, crimson, warped | oui | oui |
| `iron_trapdoor` | Ouverte seulement par redstone, pas de clic | | oui | oui |
| `copper_trapdoor` | Comme les trappes en bois, avec l'oxydation | exposed, weathered, oxidized et versions cirées | oui | oui |
| `oak_fence_gate` | S'ouvre au clic ou par redstone, se raccorde aux murets voisins | spruce, birch, jungle, acacia, cherry, dark_oak, pale_oak, mangrove, poplar, bamboo, crimson, warped | oui | oui |

## Redstone : sources

| Bloc | Ce qu'il fait | Variantes | Chantier | Relié |
|---|---|---|---|---|
| `lever` | Bascule au clic, alimente la redstone voisine, son de clic | | oui | oui |
| `stone_button` | Impulsion temporaire au clic, puis retour tout seul | bois (oak, spruce, birch, jungle, acacia, cherry, dark_oak, pale_oak, mangrove, poplar, bamboo, crimson, warped), polished_blackstone | oui | oui |
| `stone_pressure_plate` | Alimentée tant qu'une entité ou un objet est dessus | bois (oak, spruce, birch, jungle, acacia, cherry, dark_oak, pale_oak, mangrove, poplar, bamboo, crimson, warped), polished_blackstone | oui | oui |
| `light_weighted_pressure_plate` | Puissance proportionnelle au nombre d'entités ou d'objets posés | heavy_weighted_pressure_plate (version lourde) | oui | oui |
| `redstone_torch` | Source qui s'inverse selon son support | redstone_wall_torch (version murale) | oui | oui |
| `redstone_block` | Source permanente au signal maximal | | oui | oui |
| `redstone_ore` | Au contact, devient source temporaire et émet des particules | deepslate_redstone_ore | oui | oui |
| `daylight_detector` | Signal selon la lumière du ciel et l'heure, mode inversé possible | | oui | oui |
| `target` | Signal maximal pendant quelques ticks après l'impact d'un projectile | | oui | oui |
| `lightning_rod` | Émet un signal quand la foudre tombe | exposed, weathered, oxidized et versions cirées | oui | oui |
| `sculk_sensor` | Signal selon les vibrations, avec un délai proportionnel à la distance | calibrated_sculk_sensor | oui | oui |

## Redstone : composants

| Bloc | Ce qu'il fait | Variantes | Chantier | Relié |
|---|---|---|---|---|
| `redstone_wire` | Propage le signal, se connecte aux voisins, monte et descend les pentes | | oui | oui |
| `repeater` | Amplifie et retarde le signal, peut être verrouillé par un autre répéteur ou un comparateur | | oui | oui |
| `comparator` | Mode comparaison ou soustraction, lit le niveau des conteneurs et des blocs à signal analogique | | oui | oui |
| `observer` | Émet une impulsion quand le bloc qui lui fait face change | | oui | oui |
| `powered_rail` | Accélère ou freine les wagonnets selon la redstone | activator_rail (rail activateur) | oui | oui |
| `detector_rail` | Émet un signal quand un wagonnet le traverse | | oui | oui |
| `rail` | Rail simple, pentes et virages, sans signal | | oui | oui |
| `tripwire_hook` | Fixe le fil de déclenchement et émet un signal | tripwire (le fil lui-même, déclenché par les entités) | oui | oui |
| `redstone_lamp` | Allumée tant qu'elle reçoit un signal | | oui | oui |

## Redstone : actionneurs

| Bloc | Ce qu'il fait | Variantes | Chantier | Relié |
|---|---|---|---|---|
| `piston` | Pousse les blocs selon leur réaction de poussée, la tête et le bloc en mouvement sont suivis | sticky_piston (colle et tire), piston_head, moving_piston | oui | oui |
| `dispenser` | Éjecte ou utilise l'objet dans la direction de sa face | | oui | oui |
| `dropper` | Lâche l'objet devant lui sans l'utiliser | | oui | oui |
| `crafter` | Crafting automatique piloté par redstone sur ses emplacements | | oui | oui |
| `tnt` | Explose après allumage par le feu ou la redstone, crée une entité TNT avec mèche | | oui | oui |
| `command_block` | Exécute une commande à chaque signal | repeating_command_block, chain_command_block | oui | oui |

## Conteneurs

| Bloc | Ce qu'il fait | Variantes | Chantier | Relié |
|---|---|---|---|---|
| `chest` | Ouverture au clic avec animation du couvercle, contenu gardé au démontage | trapped_chest (émet un signal) | oui | oui |
| `ender_chest` | Coffre personnel par joueur, son et animation | | oui | oui |
| `barrel` | Conteneur avec couvercle animé | | oui | oui |
| `shulker_box` | Conteneur avec animation d'ouverture | toutes les couleurs (white_shulker_box, orange_shulker_box, etc.) | oui | oui |
| `hopper` | Aspire et déplace les objets entre conteneurs, dans sa direction de sortie | | oui | oui |
| `copper_chest` | Comme un coffre, avec l'oxydation | exposed, weathered, oxidized et versions cirées | oui | oui |
| `vault` | Ouverture avec une clé d'épreuve, interface propre | | oui | oui |
| `decorated_pot` | Conteneur d'un seul objet, cassé, il lâche son contenu | | oui | oui |
| `chiseled_bookshelf` | Six emplacements à livres, signal de redstone selon les emplacements occupés | | oui | oui |
| `oak_shelf` | Emplacements d'objets sur la face avant | acacia, bamboo, birch, cherry, crimson, dark_oak, jungle, mangrove, pale_oak, poplar, spruce, warped | oui | oui |

## Blocs de travail

| Bloc | Ce qu'il fait | Variantes | Chantier | Relié |
|---|---|---|---|---|
| `crafting_table` | Ouvre l'interface de fabrication 3x3 | | oui | oui |
| `enchanting_table` | Ouvre l'interface d'enchantement, livre animé, ambiance sonore | | oui | oui |
| `anvil` | Ouvre l'interface de réparation et de renommage, tombe par gravité et s'use | chipped_anvil, damaged_anvil | oui | oui |
| `smithing_table` | Ouvre l'interface de forge | | oui | oui |
| `cartography_table` | Ouvre l'interface de cartographie | | oui | oui |
| `loom` | Ouvre l'interface des motifs de bannière | | oui | oui |
| `grindstone` | Ouvre l'interface de réparation et de désenchantement | | oui | oui |
| `stonecutter` | Ouvre l'interface de taille | | oui | oui |
| `lectern` | Reçoit un livre, tourne les pages au clic et émet un signal selon la page | | oui | oui |

## Cuisson et brassage

| Bloc | Ce qu'il fait | Variantes | Chantier | Relié |
|---|---|---|---|---|
| `furnace` | Cuisson avec combustible, état allumé, particules et lumière | blast_furnace, smoker | oui | oui |
| `blast_furnace` | Cuisson rapide des minerais et des outils, même logique que le four | | oui | oui |
| `smoker` | Cuisson rapide des aliments, même logique que le four | | oui | oui |
| `brewing_stand` | Brassage des potions avec poudre de blaze, trois emplacements, animation | | oui | oui |

## Repos et réapparition

| Bloc | Ce qu'il fait | Variantes | Chantier | Relié |
|---|---|---|---|---|
| `white_bed` | Clic de nuit pour dormir et passer la nuit, définit le point de réapparition, explose dans le Nether et l'End | toutes les couleurs, straw_bed (lit de paille : pas de point de réapparition, se casse sans exploser, disparaît quand on se lève) | oui | oui |
| `respawn_anchor` | Se charge avec de la pierre lumineuse, définit le point de réapparition, explose hors du Nether | | oui | oui |

## Musique et sons

| Bloc | Ce qu'il fait | Variantes | Chantier | Relié |
|---|---|---|---|---|
| `note_block` | Le clic change la note, le signal joue l'instrument selon le bloc dessous | | oui | oui |
| `jukebox` | Joue le disque inséré, l'éjecte au clic, sortie en comparateur | | oui | oui |
| `bell` | Sonne au clic ou à l'impact, ébranlement et son relayés | | oui | oui |
| `sculk_shrieker` | Émet un cri après une vibration, déclenche le warden | | oui | oui |

## Plantes et pousse

| Bloc | Ce qu'il fait | Variantes | Chantier | Relié |
|---|---|---|---|---|
| `oak_sapling` | Croissance aléatoire, devient un arbre, accepte l'engrais | spruce, birch, jungle, acacia, cherry, dark_oak, pale_oak, poplar | oui | oui |
| `mangrove_propagule` | Pousse en arbre, tient sur la terre ou dans l'eau. Au bord du vide, les racines ne trouvent pas de sol et l'arbre ne pousse pas, comme en vanilla | | oui | oui |
| `wheat` | Croissance à chaque tick selon l'humidité et la lumière, engrais, récolte | carrots, potatoes, beetroots, nether_wart, torchflower_crop, pitcher_crop | oui | oui |
| `pumpkin_stem` | Pousse et produit une citrouille sur un bloc voisin, puis reste attachée | melon_stem, attached_pumpkin_stem, attached_melon_stem | oui | oui |
| `sugar_cane` | Pousse sur le sable ou la terre à côté d'eau, jusqu'à trois blocs | | oui | oui |
| `cactus` | Pousse sur le sable, se brise si un bloc voisin le touche | cactus_flower (la fleur) | oui | oui |
| `bamboo` | Pousse vers le haut, feuillage et tiges, croissance aléatoire | bamboo_sapling | oui | oui |
| `kelp` | Pousse dans l'eau, se raccourcit si la tête est coupée | kelp_plant | oui | oui |
| `sweet_berry_bush` | Pousse, blesse au contact, récolte au clic | | oui | oui |
| `cocoa` | Pousse sur un tronc de jungle, récolte au clic | | oui | oui |
| `vine` | S'étend sur les faces voisines, croissance aléatoire | | oui | oui |
| `glow_lichen` | Se propage sur les faces voisines | resin_clump (la résine) | oui | oui |
| `moss_block` | Propage la mousse aux blocs voisins, accepte l'engrais | moss_carpet, pale_moss_block, pale_moss_carpet, pale_hanging_moss | oui | oui |
| `azalea` | Pousse en arbre, feuillage et variante fleurie | flowering_azalea, azalea_leaves, flowering_azalea_leaves | oui | oui |
| `oak_leaves` | Se désagrègent sans bois à proximité, lâchent pousses et bâtonnets | spruce, birch, jungle, acacia, cherry, dark_oak, pale_oak, mangrove, red_poplar, orange_poplar, yellow_poplar | oui | oui |
| `big_dripleaf` | S'incline sous le poids, tige reliée | big_dripleaf_stem, small_dripleaf | oui | oui |
| `cave_vines` | Pousse vers le bas, baies lumineuses récoltables | cave_vines_plant | oui | oui |
| `spore_blossom` | Émet des particules d'ambiance | | oui | oui |
| `hanging_roots` | Posées sous un bloc de terre à racines | | oui | oui |
| `rooted_dirt` | Fait pousser des racines suspendues sous elle | | oui | oui |
| `grass_block` | Propage l'herbe sur la terre voisine, se recouvre de neige | podzol, mycelium | oui | oui |
| `farmland` | Se dessèche sans eau à proximité, redevient terre si on marche dessus | | oui | oui |
| `dirt_path` | Redevient terre si un bloc solide est posé dessus | | oui | oui |
| `crimson_nylium` | Propage ou se dégrade selon les blocs voisins | warped_nylium | oui | oui |
| `crimson_fungus` | Pousse avec engrais, pousse sur le nylium | warped_fungus | oui | oui |
| `crimson_roots` | Pousse sur le nylium, croissance à l'engrais | warped_roots, nether_sprouts | oui | oui |
| `weeping_vines` | Pousse vers le bas, croissance aléatoire | weeping_vines_plant, twisting_vines, twisting_vines_plant | oui | oui |
| `chorus_plant` | Pousse et se fane selon les blocs de l'End, fleurs chorus | chorus_flower | oui | oui |
| `brown_mushroom` | Se propage dans l'obscurité, accepte l'engrais | red_mushroom | oui | oui |
| `sunflower` | Plantes doubles : casser une moitié casse les deux, placées en paire | lilac, rose_bush, peony, tall_grass, large_fern, pitcher_plant | oui | oui |
| `wither_rose` | Inflige des dégâts au contact | | oui | oui |
| `open_eyeblossom` | S'ouvre et se referme selon la lumière | closed_eyeblossom | oui | oui |
| `firefly_bush` | Émet des particules, réagit à l'engrais | | oui | oui |

## Fluides

| Bloc | Ce qu'il fait | Variantes | Chantier | Relié |
|---|---|---|---|---|
| `water` | Sources et écoulement, mélange des sources, pousse les entités | | oui | oui |
| `sponge` | Absorbe l'eau dans un rayon et la libère en séchant | wet_sponge (éponge mouillée) | oui | oui |
| `bubble_column` | Monte ou descend selon le bloc du dessous | créée par soul_sand ou magma_block | oui | oui |
| `soul_sand` | Crée une colonne de bulles quand de l'eau le surmonte | | oui | oui |
| `cauldron` | Se remplit ou se vide avec les seaux, niveau visible | water_cauldron, lava_cauldron, powder_snow_cauldron | oui | oui |
| `lily_pad` | Flotte sur l'eau, porte les entités | | oui | non |
| `frogspawn` | Éclot dans l'eau | | oui | oui |
| `sea_pickle` | Émet de la lumière dans l'eau, croît sur les blocs | | oui | oui |
| `tube_coral_block` | Meurt sans eau à proximité | brain, bubble, fire, horn, et versions mortes (dead_*) | oui | oui |
| `tube_coral` | Meurt sans eau | brain, bubble, fire, horn, et versions mortes (dead_*) | oui | oui |
| `tube_coral_fan` | Éventails de corail, meurent sans eau | brain, bubble, fire, horn, et versions murales et mortes | oui | oui |
| `seagrass` | Pousse dans l'eau, double hauteur | tall_seagrass | oui | oui |
| `pointed_dripstone` | Gouttes d'eau ou de lave, chute d'une pointe, réaction au piétinement | sulfur_spike (pointes de soufre) | oui | non |
| `potent_sulfur` | Geyser sous l'eau : en éruption, il pousse vers le haut les entités de sa colonne | | oui | oui |
| `dried_ghast` | Tick aléatoire et tick programmé, réhydratation dans l'eau. Classe DriedGhastBlock, à confirmer | | oui | oui |

## Feu et chaleur

| Bloc | Ce qu'il fait | Variantes | Chantier | Relié |
|---|---|---|---|---|
| `fire` | Se propage aux blocs inflammables, consume les blocs, son et particules | soul_fire (feu d'âme) | oui | oui |
| `lava` | Écoulement lent (rapide et plus long dans le Nether), enflamme les blocs proches, se fige en obsidienne au contact de l'eau | | oui | oui |
| `magma_block` | Inflige des dégâts aux entités qui le touchent, crée une colonne de bulles | | oui | oui |
| `campfire` | Cuisson, fumée, particules, dégâts aux entités | soul_campfire (feu d'âme) | oui | oui |
| `ice` | Fond en eau sous la lumière, le givre se propage | frosted_ice | oui | oui |
| `snow` | Fond sous la lumière, s'empile, neige poudreuse qui enfonce les entités | powder_snow | oui | oui |

## Gravité

| Bloc | Ce qu'il fait | Variantes | Chantier | Relié |
|---|---|---|---|---|
| `sand` | Tombe sans soutien | red_sand | oui | oui |
| `gravel` | Tombe sans soutien | | oui | oui |
| `white_concrete_powder` | Tombe sans soutien, durcit en béton au contact de l'eau | toutes les couleurs | oui | oui |

## Lumière et balises

| Bloc | Ce qu'il fait | Variantes | Chantier | Relié |
|---|---|---|---|---|
| `torch` | Émet de la lumière | wall_torch, soul_torch, soul_wall_torch, copper_torch, copper_wall_torch | oui | oui |
| `candle` | Allumée au clic, soufflée, la lumière dépend du nombre de bougies | toutes les couleurs | oui | oui |
| `candle_cake` | Bougie allumée sur le gâteau, on le mange en parts | toutes les couleurs | oui | oui |
| `lantern` | Émet de la lumière, suspendue ou posée | soul_lantern, copper_lantern | oui | oui |
| `beacon` | Pyramide de fer, effets et faisceau coloré selon le verre au-dessus | | oui | oui |
| `light` | Émetteur invisible de lumière de niveau variable | | oui | oui |
| `end_rod` | Émet de la lumière, orientation selon la face cliquée | | oui | oui |
| `copper_bulb` | S'allume et s'éteint à chaque signal de redstone | exposed, weathered, oxidized et versions cirées | oui | oui |

## Cuivre et oxydation

| Bloc | Ce qu'il fait | Variantes | Chantier | Relié |
|---|---|---|---|---|
| `copper_block` | S'oxyde avec le temps, se cire avec l'honeycomb | cut_copper, chiseled_copper, cut_copper_stairs, cut_copper_slab, copper_grate, et versions exposed, weathered, oxidized, cirées | oui | oui |

## Sculk

| Bloc | Ce qu'il fait | Variantes | Chantier | Relié |
|---|---|---|---|---|
| `sculk` | Se propage sur les blocs proches lors des morts et des vibrations | | oui | oui |
| `sculk_catalyst` | Fait naître du sculk autour de lui quand une entité meurt à proximité | | oui | oui |
| `sculk_vein` | Se propage sur les faces voisines, pousse avec le sculk | | oui | oui |

## Enseignes et têtes

| Bloc | Ce qu'il fait | Variantes | Chantier | Relié |
|---|---|---|---|---|
| `oak_sign` | Texte modifiable au clic, couleur et brillance | spruce, birch, acacia, cherry, jungle, dark_oak, pale_oak, mangrove, poplar, bamboo, crimson, warped | oui | oui |
| `oak_wall_sign` | Texte modifiable au clic | spruce, birch, acacia, cherry, jungle, dark_oak, pale_oak, mangrove, poplar, bamboo, crimson, warped | oui | oui |
| `oak_hanging_sign` | Texte modifiable, avec des chaînes ou posée au plafond | spruce, birch, acacia, cherry, jungle, dark_oak, pale_oak, mangrove, poplar, bamboo, crimson, warped | oui | oui |
| `oak_wall_hanging_sign` | Texte modifiable, fixée au mur | spruce, birch, acacia, cherry, jungle, dark_oak, pale_oak, mangrove, poplar, bamboo, crimson, warped | oui | oui |
| `skeleton_skull` | Orientation et équipement, son de tête | wither_skeleton_skull, zombie_head, creeper_head, dragon_head, piglin_head, player_head, et versions murales | oui | oui |
| `white_banner` | Orientation et motif, toutes les couleurs | versions murales, bannières de motifs du métier à tisser | oui | oui |

## Divers

| Bloc | Ce qu'il fait | Variantes | Chantier | Relié |
|---|---|---|---|---|
| `ladder` | Permet de monter et de descendre, s'arrête sans support | | oui | oui |
| `scaffolding` | Soutient les joueurs, s'enchaîne aux blocs voisins | | oui | oui |
| `slime_block` | Fait rebondir les entités, poussé et tiré par les pistons | honey_block (ralentit et colle les pistons) | oui | oui |
| `cobweb` | Ralentit les entités qui la traversent | | oui | oui |
| `barrier` | Collision invisible, bloque les entités | | oui | oui |
| `structure_void` | Remplace le bloc à la pose de structure, sans collision | | oui | oui |
| `structure_block` | Enregistre et pose des structures | jigsaw (bloc d'assemblage) | non | non |
| `test_block` | Déclenche des tests de structure | test_instance_block | non | non |
| `spawner` | Fait apparaître des monstres à intervalle | trial_spawner (générateur d'épreuve) | oui | oui |
| `beehive` | Abeilles, miel, récolte au clic | bee_nest (le nid) | oui | oui |
| `conduit` | Effets sous l'eau, cadre de blocs, particules | | oui | oui |
| `composter` | Accepte les déchets végétaux, produit de l'engrais, niveau visible | | oui | oui |
| `flower_pot` | Pose une plante ou un champignon | potted_oak_sapling, potted_torchflower, potted_fern, potted_azalea, potted_bamboo, potted_cactus, potted_open_eyeblossom, et autres plantes en pot | oui | oui |
| `cake` | On le mange en parts : chaque clic retire une part | | oui | oui |
| `lodestone` | Fait pointer les boussoles vers lui | | oui | oui |
| `end_portal_frame` | Reçoit les yeux d'Ender, s'active sur le portail | | oui | oui |
| `end_portal` | Téléporte les entités vers l'End | end_gateway (la passerelle) | oui | oui |
| `nether_portal` | Téléporte les entités, son et particules | | oui | oui |
| `dragon_egg` | Se téléporte au clic ou à la casse | | oui | oui |
| `amethyst_cluster` | Émet une lumière légère | large_amethyst_bud, medium_amethyst_bud, small_amethyst_bud | oui | oui |
| `budding_amethyst` | Fait pousser des bourgeons d'améthyste par tick aléatoire | | oui | oui |
| `heavy_core` | Comportement de l'épreuve. Seule la mise à jour de forme est reproduite | | oui | oui |
| `creaking_heart` | Signal lié à la créature craquante, particules et tick | | non | non |
| `turtle_egg` | Éclot par tick aléatoire, piétiné par les entités | sniffer_egg (œufs de renifleur) | oui | oui |
| `copper_golem_statue` | Interagit au clic, oxydation | versions oxydées et cirées | oui | oui |

## Limites

Trois blocs ne marchent pas encore sur une structure :

- `structure_block` et `test_block` : leur écran s'ouvre chez le client à la position du bloc, et le client ne connaît pas le bloc du chantier.
- `creaking_heart` : la créature est liée à la position de son cœur, qui reste dans le chantier.

Sur un nénuphar de structure, on se tient un peu plus haut qu'en vanilla, comme sur une demi-dalle. Une pointe de stalactite dont on casse le support se détache en petite structure à part, au lieu de tomber comme un bloc.
