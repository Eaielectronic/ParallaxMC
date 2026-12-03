# Lissage des rampes (client vanilla)

Une structure penchée est affichée au client avec des boîtes de shulker de 0,25. Le client vanilla monte la rampe avec sa marche automatique : à chaque tick, il passe une marche ou aucune. C'est ce tick sans marche qui fait l'effet d'escalier.

## Ce que fait le client vanilla

- La marche automatique prend la plus basse marche qui le fait avancer. Si deux marches tombent dans le même tick, il s'arrête à la seconde et sa vitesse sur cet axe repart à 0. Ça donne une sensation de frein.
- En Java, la caméra ne se lisse pas sur une marche (bug MC-162943).
- Au premier tick d'une chute, le joueur ne descend que de 0,078 avec la gravité normale.
- La marche automatique ne tient pas compte des plafonds faits d'entités : une boîte au-dessus de la tête ne l'empêche pas de monter.

## Ce que j'ai fait dans RustEngine

Le code est dans `ParallaxMCVertex/native/src/lego/pack.rs` et `ParallaxMCVertex/native/src/boxes.rs`.

1. Repérer une rampe. Sur une structure immobile, si toutes les marches à moins d'un bloc du joueur font entre 0,02 et 0,2, c'est une rampe. Un escalier, avec des marches de 0,5, n'en est pas une.
2. Marcher au pas du joueur. Sur une rampe, les boîtes du sol sont reposées dans le sens de la pente, tous les 0,225 en marche ou tous les 0,29 en sprint (avec hystérésis). Le joueur avance de 0,216 par tick en marche, et de 0,28 en sprint. Il passe donc une marche par tick, jamais deux. Le dessus de chaque boîte est interpolé sur la surface de la rampe. Dans l'autre sens, la grille de 0,25 est gardée, ce qui évite deux marches dans le même tick quand on marche en biais.
3. Descendre. Sur une rampe, la gravité du joueur (attribut vanilla) passe à `vitesse × pente × 1,2`, plafonnée à 0,2. À chaque tick, le joueur tombe juste d'une marche et reste collé à la pente.
4. Plafond bas. Si une marche n'a pas la hauteur du joueur au-dessus d'elle, des boîtes sont empilées dessus. La marche dépasse alors 0,6 et ne se monte plus, comme sous un vrai plafond.

## Banc de test

- `cargo test --release --lib rampe_droite -- --nocapture` : affiche la hauteur à chaque tick sur une rampe droite (montée et descente, marche et sprint, pente droite et en biais).
- `plafond_bas_bloque_la_marche` : vérifie qu'on ne monte pas une marche sous un plafond trop bas.
