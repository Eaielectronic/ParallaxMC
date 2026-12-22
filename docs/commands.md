# Commands

## The main command

`/parallax` is the only root command. These aliases are declared in `plugin.yml`:

- `/re`
- `/pmc`
- `/rustengine` (kept from the RustEngine build)

## Permissions

ParallaxMC declares its permissions in `plugin.yml`. That means permission plugins like LuckPerms show them and let you change them. Players can build and ride without being operators. The commands stay with the admins, apart from the basic ones.

| Permission | Default | What it grants |
|---|---|---|
| `parallaxmc.*` | op | Everything below. |
| `parallaxmc.admin` | op | Every `/parallax` sub-command, the server settings page of the menu, `deck global`, and the messages about engine failures. |
| `parallaxmc.player` | everyone | Groups `parallaxmc.use`, `parallaxmc.menu`, the four `parallaxmc.menu.<page>` nodes, `parallaxmc.tools` and `parallaxmc.build`. Remove it from a group to take all of that away at once. |
| `parallaxmc.use` | everyone | The basic commands: `menu` (and `gui`), `lang`, `key`, `guide`, `parts`. |
| `parallaxmc.menu` | everyone | Opening the menu, with `/parallax menu` or the menu key. |
| `parallaxmc.menu.blocks` | everyone | Taking functional blocks from the menu. |
| `parallaxmc.menu.models` | everyone | Taking display models from the menu. |
| `parallaxmc.menu.vehicles` | everyone | Spawning vehicles and demos from the menu. |
| `parallaxmc.menu.tools` | everyone | The Tools and actions page: wand, glue, build mode, assembly, links, sit and drive, info, remove. |
| `parallaxmc.tools` | everyone | Using the wand, the link lead, the super glue and the model tools. |
| `parallaxmc.build` | everyone | Breaking and placing blocks on structures: mining in survival, instant breaking in creative, placing against a structure. |
| `parallaxmc.command.<sub-command>` | op | One sub-command for a player who isn't an admin. For example `parallaxmc.command.spawn` or `parallaxmc.command.pilot`. |

A menu entry runs its action even when the player doesn't have the matching command permission, as long as they have the permission for that menu page. Pages added by extensions use `parallaxmc.menu.<category>` too. Those pages are for operators only, unless you grant the node.

LuckPerms examples:

```
/lp group default permission set parallaxmc.menu.vehicles false
/lp group builders permission set parallaxmc.command.spawn true
/lp user Steve permission set parallaxmc.admin true
```

Tool items carry a hidden `parallaxmc:tool` tag. That means renaming them or changing the language doesn't break them. The selection wand is a blaze rod (`ParallaxMC Wand`). The link tool is a lead (`ParallaxMC Link`). Model tools are sticks (`Model tool: <name>`). Items from the older RustEngine build (`Baguette RustEngine`, `Liaison RustEngine`) still get recognised.

Most sub-commands and arguments also accept the French names from the older build, like `pont` for `deck` or `vent` for `wind`. The tables here only show the English names.

How to read the tables:

- "player" means the command needs a player. From the console it does nothing useful.
- `[id]` is the structure number shown by `/parallax list`. If you leave it out, the command uses the structure you carry or aim at, or else the nearest one.
- Anything in `[brackets]` is optional.

## Structures

| Sub-command | Who | Arguments | What it does |
|---|---|---|---|
| `spawn` | player | `<shape> [size]` or `block <block> [count]` | Creates a ready-made shape in front of you. The shapes and their size ranges are below. |
| `assemble` | player | `[mode]` | Turns a build into a structure. With no selection, it uses the block you aim at and everything connected to it. With `pos1` and `pos2` set in the same world, it assembles the box between them (up to 200 000 blocks). The modes are below. |
| `disassemble` | player | `[id] [force]` | Puts a structure back as real blocks, rounded to the nearest quarter turn. It's refused when the structure is tilted more than 12 degrees, unless you add `force`. Target cells holding a block other than air or water get skipped, and the blocks in those cells are lost. |
| `remove` | player or console | `[id]` | Deletes a structure. |
| `clear` | player or console | | Deletes every structure in every world. No confirmation. |
| `list` | player or console | | Lists the structures with their id, name, world, block count, mass and state. |
| `info` | player | `[id]` | Shows the position, velocity, mass, radius, state, viewers and number of parts of a structure. |
| `heavy` (`lourd`, `gravite`) | player | `[factor] [id]` | Changes the gravity of the structure you look at. Without a factor it goes ×1, ×2, ×4, ×8 and back to ×1. A factor from 0 to 16 sets it directly. A heavier structure settles faster and is saved with it. |
| `push` | player | `[force]` | Pushes the nearest structure within 32 blocks in the direction you look. The default force is 6, multiplied by the mass. |
| `rotation` | player or console | see below | Rotates a structure. |
| `anim` | player | see below | Starts or stops a continuous spin, makes a structure rock like a balloon (`swell`), or tilts a structure once. |
| `unlink` | player | `[id]` | Removes the links of a structure. |
| `pos1` and `pos2` | player | `[x y z]` | Sets the selection corners. The wand does the same. Without coordinates, it uses the block you're standing on. |
| `wand` | player | | Gives you the selection wand (a blaze rod). Left click sets corner 1, right click sets corner 2, and Shift + right click previews the connected blocks at the target block. |
| `save` | player or console | | Writes all the structures to `structures.yml`. |

### Assembly modes

- `dynamic` (default): a moving body, affected by gravity and buoyancy.
- `kinematic`: only moved by a script, a remote, or `rotation` and `anim`.
- `fixed`: doesn't move.
- `flying`: no gravity, no buoyancy, with damping. For airships and helicopters.
- `wheel`: round collision, so it rolls.
- `soft` or `flex`: a foldable structure. See [gameplay.md](gameplay.md#soft-structures).
- `connected` or `auto`: always uses the connected-block assembly from the aimed block, even if a selection is set.

### Shapes for `spawn`

A size of `0`, or no size, gives the default. Shapes with a size range clamp the value to that range.

| Shape | Size range (default) | Shape | Size range (default) |
|---|---|---|---|
| `cube` | 1-12 (3) | `ramp` | 5-60 (20) |
| `ball` | 1-8 (3) | `wall` | 5-90 (30) |
| `raft` | 3-16 (5) | `steps` | 5-90 (30) |
| `boat` | 7-25 (9) | `house` | 0-90 (20) |
| `ship` | 11-41 (17) | `bridge` | 0-90 (15) |
| `airship` | 11-41 (17) | `stairs` | 0-90 (25) |
| `balloon` | 3-7 (4) | `speedboat` | 7-25 (9) |
| `skiff` | 7-21 (11) | `barge` | 5-21 (9) |
| `platform` | 3-16 (5) | `tower` | 4-30 (10) |
| `elevator` | 2-12 (3) | `dominos` | 2-20 (8) |
| `carousel` | 2-15 (6) | | |

Shapes with no size range (`plane`, `glider`, `helico`, `drone`, `rocket`, `sub`) have a fixed design. `spawn` also takes the showcase vehicles: `car`, `truck`, `kart`, `bus`, `tank`, `monster`, `windmill`, `pendulum`, `door`, `ferris`, `chainbridge`, `seesaw`, `bowling`, `jenga`, `stress` and `rain`.

`spawn block <block> [count]` creates that many separate one-block physical objects of any block, in a grid in front of you. They float or sink in water according to their material, like assembled structures. For example `spawn block chest 100` creates 100 chests. Tab completion lists the block names. The count goes up to 1000.

`skyhouse` (33-61, default 41) is a two-floor house under a hot air balloon. It stays on the ground until a player walks in, then climbs 25 blocks and flies in a circle by itself. Sit on the seat behind the front door to fly it yourself; press sneak and sprint together to get up. It then circles from where you left it, or stays parked if you landed. Right-click a campfire with an empty hand to change the burner; when it is off, the house comes down and stays there until you light it again.

A few shapes move on their own. `platform` goes back and forth along X, `elevator` goes up and down along Y, and `carousel` turns slowly.

### Rotation

| Form | What it does |
|---|---|
| `rotation <x\|y\|z> <degrees> [deg/s] [id]` | Turns by the angle you give. Default speed 30 deg/s. |
| `rotation loop <x\|y\|z> [deg/s] [id]` | Turns non-stop. Default 20 deg/s. Also `continue`, `continu`, `boucle`. |
| `rotation stop [id]` | Stops a turn. Also `arret`, `arrêt`. |
| `rotation reset [id]` | Puts the structure back flat and stops it. Also `remise`, `plat`. |

A structure that's turning counts as kinematic while it turns.

### Animation

| Form | What it does |
|---|---|
| `anim spin <id> [rad/s]` | Spins non-stop around the vertical axis. Default 0.5 rad/s. Also `tourner`. |
| `anim tilt <id> [degrees]` | Tilts the structure once around X. Default 90 degrees. Also `incliner`. |
| `anim swell <id> [degrees] [blocks/s] [rad/s]` | Makes the structure kinematic and rocks it like a balloon in the wind. It rolls and pitches with the amplitude you give (default 8 degrees), bobs slowly by about 0.6 block, drifts along X at the speed you give (default 1 block/s), and turns slowly at the rate you give (default 0.15 rad/s). Handy for testing the deck, or showing off ships. Also `houle`. |
| `anim stop <id>` | Stops any animation. |

## Rendering

These sub-commands come from the render module, which is part of `ParallaxMC.jar` or `ParallaxMC-Render.jar`.

| Sub-command | Who | Arguments | What it does |
|---|---|---|---|
| `build` | player | `[on\|off]` | Build mode. When it's on, you see the markers for placing and breaking on structures. The info overlays (role highlights, centre of mass, weight and lift arrows, the label and summary in the action bar) only show to a player wearing the physics goggles. Without them you only see the structure and the placement preview. `on` turns it on, any other word turns it off, and no argument toggles it. The setting is kept per player in `construction.txt`. While it's on and you hold a block you can place, `F` turns the block a quarter turn, by default around the face you target. Shift + `F` changes the axis: targeted face, X, Y or Z. The drop key (`Q` on QWERTY, `A` on AZERTY) resets it. |
| `goggles` | player | `[forces\|contacts\|light]` | With no argument, gives you the physics goggles (a golden helmet). Worn on the head, they show info about the structures near you, and nobody else sees it. With an argument, sets the mode. Shift + scroll while wearing them also cycles the mode. `forces` shows the weight and force arrows, with a summary above each structure. `contacts` shows the points where each structure rests, with the load on each. `light` shows no markers, just a one-line summary in the action bar. |

## Joints, glue and models

| Sub-command | Who | Arguments | What it does |
|---|---|---|---|
| `link` | player | `<kind> [motor\|drive\|speed\|Hz]` | Gives you the link tool and arms a link of that kind. The third argument depends on the kind. `motor` (or `drive`) makes a hinge into a driven wheel the pilot controls. A number is a steady speed for a hinge, or a frequency in Hz for a spring. See [gameplay.md](gameplay.md#links). |
| `link list` | player | | Lists all the joints. |
| `glue` | player | `[x0 y0 z0 x1 y1 z1]` | Gives you the super glue item. With six coordinates, it creates a glued region straight away. |
| `model` | player | see below | Display models. |
| `yard` | player or console | `[debug]` | Shows the status of the construction yard subsystem. `debug` toggles its verbose log. |

Link kinds, and the names that select them:

- weld: `weld`
- hinge: `hinge`
- ball: `ball`
- rope: `rope`
- spring: `spring`, `slime`
- soft: `soft`, `flex`, `flexible`

`model` sub-commands:

| Form | What it does |
|---|---|
| `model list` | Lists the loaded models. |
| `model reload` | Reloads `models/` and restyles the structures. |
| `model attach <name>` | Attaches a model to the structure block you aim at. |
| `model detach` | Removes the model attached to the block you aim at. |
| `model make <name> [scale]` | Makes a mini-block model out of the selection (`pos1` and `pos2`). Scale goes from 2 to 16, default 4. |
| `model spawn <name>` | Spawns the model as a physical object. |
| `model import <name> [scale]` | Imports `models/<name>.txt`, which is a pasted `/summon` export of display entities. |

## Tools and information

| Sub-command | Who | Arguments | What it does |
|---|---|---|---|
| `menu` (alias `gui`) | player | | Opens the catalogue. See [gameplay.md](gameplay.md#the-menu). |
| `lang` | player | `<auto\|en\|fr>` | Sets your language. `auto` is the default, and follows your Minecraft client. |
| `key` | player | `<double-shift\|shift-jump\|f\|shift-f\|none>` | Sets your menu key: Shift twice, Shift and Space, F, Shift and F, or no key. |
| `guide` | player | | Prints a short guide to building vehicles. |
| `parts` | any | | Lists the functional blocks and the display models. |
| `lab` | player | `[size]` | Builds a test site next to you, 3 blocks east: a water basin and a test slab. Size goes from 12 to 64, default 28. |
| `selftest` | player | | Prints the native library file and its ABI. Then it drops a 3 by 3 by 3 test cube, and after 5 seconds it reports whether the cube fell and where it stopped. |
| `wind` | any | `[speed] [direction] [gusts] [thermals]` | Sets the wind: speed in m/s, direction in degrees, gust factor from 0 to 1, thermals in m/s. With no arguments, it shows the current wind. |
| `flag` | player | `[note]` | Writes a marker line to the server log and to `traces/flags.log`. |
| `stats` | any | | Shows timings for the main thread and the native step, counts of packets and bodies, and JVM memory. Each call resets the averages. |
| `tune` | any | `[key value]` | Changes a setting at runtime (see below). With no arguments, it shows the current values. |

### Tune keys

`tune` only changes the value in memory. It doesn't save to `config.yml`.

| Key | Value | Range or values | Matches config key |
|---|---|---|---|
| `carry` | string | `velocity`, `off` | `carry.mode` |
| `interp` | int | 0 to 10 | `render.interpolation` |
| `aboard` | int | 0 to 10 | `render.aboard-interpolation` |
| `rotateview` | bool | | `carry.rotate-view` |
| `slots` | int | 0 to 255 | `colliders.per-player` |
| `slotradius` | number | | `colliders.radius` |
| `view` | number | | `render.view-distance` |
| `lod` | bool | | `render.lod.enabled` |
| `lodmin` | int | 0 or more | `render.lod.min-displays` |
| `lodnear` | number | | `render.lod.near` |
| `lodmid` | number | | `render.lod.mid` |
| `lodfar` | number | | `render.lod.far` |
| `lodbehind` | bool | | `render.lod.behind` |
| `lodmax` | int | 1 to 64 | `render.lod.max-ticks` |
| `lodsag` | number | | `render.lod.sag` |
| `stagger` | bool | | `render.stagger` |
| `batcherror` | number | | `render.batch-error` |
| `gravity` | number | | `physics.gravity` |
| `substeps` | int | 1 to 8 | `physics.substeps` |
| `solver` | int | 1 to 16 | `physics.solver-iterations` |
| `buoyancy` | bool | | `physics.buoyancy` |
| `weight` | bool | | `physics.player-weight` |
| `playermass` | number | | `physics.player-mass` |
| `drag` | number | | `physics.water-drag` |
| `fast` | number | | `lod.fast-radius` |
| `sim` | number | | `lod.sim-radius` |
| `punch` | number | | `interaction.punch` |
| `thrust` | number | | `interaction.thrust` |
| `solidify` | bool | | `render.solidify` |

Booleans are read with `Boolean.parseBoolean`. So `true` turns a setting on, and any other word turns it off.

## Players on structures

| Sub-command | Who | Arguments | What it does |
|---|---|---|---|
| `pilot` | player | | Seats you as the pilot of the structure you're on, or of the nearest dynamic structure within 16 blocks. Run it again to stop driving. Only dynamic structures can be driven. |
| `seat` (alias `sit`) | player | | Seats you on a free upright stair (a seat) of the structure you're carried by, or of the nearest structure within 8 blocks. Run it again to stand up. |
| `deck` | player | see below | Deck mode, for you or for the server. |
| `sleep` | player | | Lays you down in the nearest bed of a structure within 8 blocks. Refused when a hostile mob is within 8 by 5 by 8 blocks. |
| `guard` | any | `[on\|off]` | Wall guard. See [gameplay.md](gameplay.md#player-settings). Runtime only. |
| `hold` | any | `[on\|off]` | Anchoring of still players. Runtime only. |
| `slide` | any | `[on\|off]` | Gliding of standing players. Runtime only. |
| `steep` | any | `[on\|off]` | Climbing of steep faces. Runtime only. |
| `nopush` | any | `[off]` | Turns off the push between players. `nopush off` turns it back on. Runtime only. The default comes from `nopush` in the config. |
| `trace` | any | `[on\|all\|off]` | Writes a per-tick CSV for each traced player to `traces/`. `on` traces you, `all` traces everyone, `off` stops. |
| `robot` | any | `<player> <script\|stop\|take [speed] [swing]\|release\|trace on\|off>` | Drives a player's structure remotely, or runs a script on that player's client. It needs the optional diagnostic client mod (see below). |

`deck` (deck mode):

| Form | What it does |
|---|---|
| `deck` | Toggles deck mode for you. You walk on the structure you're standing on, or the nearest one, or you get off. |
| `deck off\|auto\|automid\|move\|always` | Sets your deck mode. `off` is never, `auto` is only when the structure moves a lot, `automid` is as soon as it moves a little, `move` is as soon as it moves at all (zero tolerance, the default), `always` is always. |
| `deck default` | Goes back to the server setting. |
| `deck global <mode>` | Sets the server default and saves it to `config.yml`. Needs `parallaxmc.admin`. |
| `deck info` | Shows the server mode, your mode, and how many boardings and exits were counted. |

About the `robot` script: the help text gives the example `F40 -20 BJ5 F/u30 y90 p0 !note`. The player keys are `F B L R J S X`. The part after `/` uses the structure keys `f b l r u d q e`. What each key does is up to the client side, and the help text doesn't go further. The script goes to the client over the `rustengine:pilot` plugin channel. It gets refused if the client doesn't listen on that channel.

The `robot` features, and the manual `remote` keys, need a client that handles the `rustengine:pilot` and `rustengine:remote` channels. The diagnostic mod in the project's `client-mod/` folder is one of those. It isn't one of the four distributed jars. These features work with a plain vanilla client:

- `/parallax remote swing [speed]` moves a structure back and forth in front of you.
- `/parallax remote speed <speed>` and `remote stop` work without the mod. Manual control (`remote [speed]`) only moves the structure while a client sends key input, and that needs the mod.

## Remote control

| Form | Who | What it does |
|---|---|---|
| `remote [speed]` (alias `rc`) | player | Takes the structure you aim at (or the nearest one) and makes it kinematic. Speed in blocks per second, default 2. The structure stays still. It only moves with the steering keys a client mod sends on the `rustengine:remote` channel (a vanilla client sends none), or with `remote swing`. |
| `remote swing [speed]` (alias `auto`) | player | Takes the structure and moves it back and forth in front of you, with a 6 second period. |
| `remote speed <speed>` | player | Changes the speed. |
| `remote stop` (alias `release`) | player | Releases the structure, which goes back to its original kind. |

## Console helper

| Form | What it does |
|---|---|
| `en <player> <sub-command> [args]` | Runs a sub-command as an online player. You use it from the console, and the player has to be online. |

## Diagnostics and traces

Trace and diagnostic output goes under `plugins/ParallaxMC/traces/`:

- `<player>-<yyyyMMdd-HHmmss>.csv`: one row per tick, for each traced player (`trace`).
- `diag-java.log` and `diag-client.log`: written while `diag.on` exists. `trace` creates them, and `trace off` removes them.
- `flags.log`: lines from `flag` and from the diagnostic client.

## Help

`/parallax` with no argument prints a summary of the sub-commands, then the help lines that the render and vertex modules register.
