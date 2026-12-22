# Configuration

The settings live in `plugins/ParallaxMC/config.yml`. The file gets created from the default one in the jar on the first start. Edit it while the server is stopped, or restart after you edit it. The values are read at startup only.

A few things to know:

- A key missing from your file takes the default from the jar. The file doesn't get rewritten to add it.
- `/parallax tune` changes a value until the next restart, and doesn't write it to the file.
- The graphics and server pages of the menu, `/parallax deck global` and the deck mode default all write to the file.
- The defaults below are the ones in `ParallaxMCEngine/resources/config.yml`. The type column says how the value is read.

## General

| Key | Type | Default | What it does |
|---|---|---|---|
| `language` | string | `en` | Language of the console, and of players whose client language isn't available. Either `en` or `fr`, or any locale that has a file in `plugins/ParallaxMC/lang/`. |
| `language-per-player` | bool | `true` | Each player sees ParallaxMC in their client's language, if it's available. Otherwise English. A player can force a language with `/parallax lang` or the Language button in the menu. When `false`, everyone uses `language`. |
| `nopush` | bool | `true` | When `true`, players go in a team whose collision rule is `NEVER`, so they stop pushing each other. Applied on join and every 600 ticks. Changed at runtime with `/parallax nopush`. |
| `menu.key` | string | `double-shift` | The menu key for players who haven't picked one: `double-shift` (Shift twice, quickly), `shift-jump` (Shift and Space), `f` (swap hands), `shift-f`, or `none`. Each player can change it in the menu. |
| `trace.auto` | bool | `false` | Starts a per-tick trace for all players when the server starts. |

## Rendering (`render.*`)

| Key | Type | Default | What it does |
|---|---|---|---|
| `render.interpolation` | int | `1` | How many ticks the clients use to interpolate display transforms. Range 0 to 10 with `tune`. |
| `render.aboard-interpolation` | int | `3` | The same setting, for the structure a player is standing on in deck mode. A higher value hides late packets, so walking aboard stays smooth, and shows the structure slightly later (about 50 ms per tick). `1` turns the margin off. Range 0 to 10 with `tune`. |
| `render.view-distance` | number | `64` | In blocks. A player gets a structure shown when they're closer than this, and it's removed again once they're more than this plus 8 blocks away. |
| `render.solidify` | bool | `true` | A structure that has been asleep for more than 30 ticks, has no display model parts, and sits on the block grid gets sent as real blocks. |
| `render.batch-error` | float | `0.05` | How much orientation error is tolerated when batching predicted rotations. A higher value sends fewer rotation packets, with slightly less exact motion. The menu clamps it between 0.01 and 0.5. |
| `render.stagger` | bool | `false` | Spreads the rotation updates of distant structures across different ticks. It's off by default because it causes visible tearing under network jitter. See [performance.md](performance.md). |
| `render.lod.enabled` | bool | `true` | Turns on distance pacing for rotation updates. |
| `render.lod.min-displays` | int | `48` | Pacing only applies to structures with at least this many display entities. |
| `render.lod.near` | number | `16` | In blocks. Inside this distance, rotation goes out at the normal rate (pacing factor 1). |
| `render.lod.mid` | number | `40` | In blocks. Between `near` and this, the update interval is multiplied by 2. |
| `render.lod.far` | number | `80` | In blocks. Between `mid` and this, the interval is multiplied by 4. Beyond it, by 8. |
| `render.lod.behind` | bool | `true` | Structures more than 6 blocks away, and outside a 110 degree cone in front of the player, update half as often. The interval doubles, up to 8. |
| `render.lod.max-ticks` | int | `32` | The longest gap, in ticks, between rotation updates of a distant structure. |
| `render.lod.sag` | float | `0.004` | How much visible drift is allowed per block of distance. A higher value allows longer gaps. |

The `near`, `mid` and `far` distances get multiplied by the graphics quality of each player (see [performance.md](performance.md)).

## Carrying players (`carry.*`)

| Key | Type | Default | What it does |
|---|---|---|---|
| `carry.mode` | string | `velocity` | `velocity` carries players who stand on moving structures. `off` turns it off. |
| `carry.rotate-view` | bool | `false` | Turns the player's view with the heading of the structure they stand on. |
| `carry.slide` | bool | `true` | Gliding. A player standing still slides along with a moving structure. Friction and drag go down while they're still and away from walls. Also `/parallax slide`. |
| `carry.hold` | bool | `true` | Anchoring. A still player gets gently brought back to their spot on a moving structure. Also `/parallax hold`. |
| `carry.steep` | bool | `true` | Faces steeper than 50 degrees can't be climbed. Also `/parallax steep`. |
| `carry.guard` | bool | `true` | Wall guard. A player stuck inside a floor or wall of a structure gets put back. Also `/parallax guard`. |

## Collision boxes (`colliders.*`)

| Key | Type | Default | What it does |
|---|---|---|---|
| `colliders.per-player` | int | `240` | How many collision slots each player gets. A slot is a pair of entities, a display and a shulker. `tune` accepts 0 to 255. |
| `colliders.radius` | float | `15.0` | How far the coarse safety-net boxes reach around each player (see [gameplay.md](gameplay.md#how-player-collisions-work)). 2.5 or less turns them off. |

## Physics (`physics.*`, `lod.*`, `terrain.*`)

| Key | Type | Default | What it does |
|---|---|---|---|
| `physics.gravity` | float | `-19.62` | Vertical acceleration, in m/s². |
| `physics.substeps` | int | `1` | Physics substeps per tick. `tune` accepts 1 to 8. |
| `physics.solver-iterations` | int | `8` | Constraint solver iterations. `tune` accepts 1 to 16. |
| `physics.buoyancy` | bool | `true` | Buoyancy for bodies in water. |
| `physics.player-weight` | bool | `true` | Players standing on a structure add their weight to it. |
| `physics.player-mass` | float | `80` | A player's mass in kilograms, used for that weight. |
| `physics.water-drag` | float | `900` | Drag applied to bodies in water, per block under water. Vertical bobbing and spinning are also damped in proportion to the body's own mass, so floating objects settle whatever their size. |
| `lod.fast-radius` | float | `48` | In blocks from the nearest player. Beyond it, a structure runs in the slow tier, which is integrated every 4 ticks. |
| `lod.sim-radius` | float | `128` | In blocks from the nearest player. Beyond it, plus an 8 block margin, a structure is frozen. It isn't simulated and sends nothing until a player comes closer. |
| `terrain.sections-per-tick` | int | `24` | Chunk sections read per tick to build the collision terrain around structures. |

## Interaction (`interaction.*`)

| Key | Type | Default | What it does |
|---|---|---|---|
| `interaction.punch` | float | `2.5` | Strength of a Shift and left click push. The impulse is the structure's mass (capped at 20000) times this value. |
| `interaction.thrust` | float | `5.0` | Thrust for the pilot controls, multiplied by the structure's mass. |

## Deck mode (`players.*`)

Deck mode lets a player walk on a moving structure with real block collisions, instead of collision boxes. See [gameplay.md](gameplay.md#deck-mode).

| Key | Type | Default | What it does |
|---|---|---|---|
| `players.deck` | string | `move` | The server default: `off`, `auto` (only when a structure moves a lot), `automid` (as soon as it moves a little), `move` (as soon as it moves at all, zero tolerance), or `always` (on any moving structure). |
| `players.deck-spin` | float | `0.3` | Angular speed, in rad/s, above which a structure is rough in `auto`. |
| `players.deck-speed` | float | `4.0` | Linear speed, in blocks/s, above which a structure is rough in `auto`. |
| `players.deck-mid-spin` | number | `0.06` | Angular speed, in rad/s, above which a structure is rough in `automid`. |
| `players.deck-mid-speed` | number | `0.6` | Linear speed, in blocks/s, above which a structure is rough in `automid`. |
| `players.deck-move-spin` | number | `0.005` | Angular speed, in rad/s, above which a structure counts as moving in `move`. |
| `players.deck-move-speed` | number | `0.02` | Linear speed, in blocks/s, above which a structure counts as moving in `move`. |
| `players.deck-calm-ticks` | int | `30` | Ticks of calm before a player leaves the deck in `auto`, `automid` and `move` modes. |
| `players.deck-turn-view` | bool | `true` | The player's view follows the heading changes of the deck. |

## Wind (`wind.*`) and aerodynamics (`aero.*`)

| Key | Type | Default | What it does |
|---|---|---|---|
| `wind.speed` | float | `4.0` | Wind speed in m/s. It gets scaled by altitude, relative to y=64. |
| `wind.direction` | float | `45` | Direction in degrees. `0` blows towards +X (east), `90` towards +Z (south). |
| `wind.gusts` | float | `0.35` | How strong the gusts are, from 0 (steady) to 1. |
| `wind.thermals` | float | `6.0` | How strong the thermal updraft is above lava, for aerial structures with lava within 48 blocks below them. |
| `aero.wing-lift` | float | `6.0` | Lift factor of wing blocks. |

## Visual effects (`effects.*`)

| Key | Type | Default | What it does |
|---|---|---|---|
| `effects.enabled` | bool | `true` | Master switch for the render effects. |
| `effects.fragile-glass` | bool | `true` | Glass blocks in structures break on hard impacts. |
| `effects.lava-burning` | bool | `true` | Burning effects on structures that pass over lava. |
| `effects.explosions` | bool | `true` | Explosions push structures. |
| `effects.debris-ticks` | int | `0` | How long, in ticks, the debris from a broken structure lasts. `0` keeps it until it's removed. |
| `effects.debris-max` | int | `16` | The most debris bodies created per event. |
| `effects.water-currents` | bool | `true` | Water currents push structures. |
| `effects.current-speed` | float | `2.5` | Speed used for water currents. |

## Keys read but missing from the default file

The code reads these keys with a fallback. They aren't in the default file, so the default shown here applies until you add them.

| Key | Type | Default used | What it does |
|---|---|---|---|
| `render.mode` | string | `passengers` | `individual` switches structure displays to one entity per display part. Any other value keeps the passenger mode. |

The key `piston.speed` is in the default file for the optional Create extension, which isn't part of the distributed jars. Without that extension it does nothing.

## Legacy key names

Older builds used French key names. At startup, each old key is renamed to its new name, if the new key isn't set or is still at its default. Then the old key is removed and the file is saved. The value `aucune` becomes `none`. Empty legacy sections get removed.

| Legacy key | New key |
|---|---|
| `joueurs.pont` | `players.deck` |
| `joueurs.pont-rotation` | `players.deck-spin` |
| `joueurs.pont-vitesse` | `players.deck-speed` |
| `joueurs.pont-calme-ticks` | `players.deck-calm-ticks` |
| `joueurs.pont-tourner-vue` | `players.deck-turn-view` |
| `vent.vitesse` | `wind.speed` |
| `vent.direction` | `wind.direction` |
| `vent.rafales` | `wind.gusts` |
| `vent.thermiques` | `wind.thermals` |
| `aero.portance-ailes` | `aero.wing-lift` |
| `effets.actifs` | `effects.enabled` |
| `effets.verre-fragile` | `effects.fragile-glass` |
| `effets.combustion-lave` | `effects.lava-burning` |
| `effets.explosions` | `effects.explosions` |
| `effets.debris-duree-ticks` | `effects.debris-ticks` |
| `effets.debris-max` | `effects.debris-max` |
| `effets.courants-eau` | `effects.water-currents` |
| `effets.vitesse-courant` | `effects.current-speed` |
| `menu.touche` | `menu.key` |
| `piston.vitesse` | `piston.speed` |

See also [installation.md](installation.md#migrating-from-rustengine).
