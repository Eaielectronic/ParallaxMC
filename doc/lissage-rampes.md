# Lissage des rampes (client vanilla)

Une structure penchée est affichée au client avec des boîtes de shulker de 0,25. Le client vanilla monte la rampe avec sa marche automatique : à chaque tick, il passe une marche ou aucune. C'est ce tick sans marche qui fait l'effet d'escalier.

## Ce que fait le client vanilla

- La marche automatique prend la plus basse marche qui le fait avancer. Si deux marches tombent dans le même tick, il s'arrête à la seconde et sa vitesse sur cet axe repart à 0. Ça donne une sensation de frein.
- En Java, la caméra ne se lisse pas sur une marche (bug MC-162943).
- Au premier tick d'une chute, le joueur ne descend que de 0,078 avec la gravité normale.
- La marche automatique ne tient pas compte des plafonds faits d'entités : une boîte au-dessus de la tête ne l'empêche pas de monter.

## Ce que j'ai fait dans RustEngine

Le code est dans `ParallaxMCVertex/native/src/lego/ramp.rs` et `ParallaxMCVertex/native/src/lego/pack.rs`.

1. Des paliers réguliers. La hauteur du sol penché est arrondie à des paliers perpendiculaires à la pente. Un palier fait 0,5 bloc de long tant que la marche reste sous 0,075 de haut, et jamais moins de 0,2 bloc. Au-delà de 35°, la grille normale est gardée. Deux marches ne tombent presque plus dans le même tick.
2. La structure seule compte. Les paliers partent de l'origine de la structure, jamais de la position du joueur : une boîte de sol ne change pas de hauteur quand on marche dessus. Un sol presque plat (moins de 0,3°) suit la même règle ; seul le lacet est encore redressé pour garder les murs bien plats.
3. Descendre. Sur une rampe, la gravité du joueur (attribut vanilla) suit sa vitesse et la pente, et il reste collé au sol.
4. Plafond bas. Si une marche n'a pas la hauteur du joueur au-dessus d'elle, des boîtes sont empilées dessus. La marche dépasse alors 0,6 et ne se monte plus, comme sous un vrai plafond.

## Banc de test

- `cargo test --release --lib rampe_droite -- --nocapture` : affiche la hauteur à chaque tick sur une rampe droite (montée et descente, marche et sprint, pente droite et en biais).
- `plafond_bas_bloque_la_marche` : vérifie qu'on ne monte pas une marche sous un plafond trop bas.
- `un_sol_penche_ne_freine_pas` : part des ticks freinés de 0 à 30°. Au-dessus de 12° il en reste (10 à 30 %), car les marches deviennent hautes pour des boîtes de 0,25.
- `le_joueur_tombe_dans_le_trou` et `un_trou_laisse_passer_le_joueur` : au bord d'un trou dans un plancher tourné, les boîtes de coin sont ramenées à la vraie face du bloc.
