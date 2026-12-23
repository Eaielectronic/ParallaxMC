# Gameplay

This page is about building, riding and driving moving structures. The exact command syntax is in [commands.md](commands.md).

## Building a structure

1. Build with normal blocks. Functional blocks (see [below](#functional-blocks)) add thrust, lift, steering and seats. A plain build works too. It just has mass and collision.
2. Stand in front of the build, aim at one of its blocks, and run `/parallax assemble`. You can also run `/parallax assemble flying`, `wheel`, `fixed` or `kinematic`. Or use the Assemble entries in the menu.
3. The build turns into a structure. `/parallax disassemble` turns it back into blocks.

A few rules apply when you assemble:

- Blocks that touch by a face or an edge are part of the same structure. That's 18 neighbours. Corners don't connect.
- Assembly from the aimed block takes at most 8192 connected blocks. Bigger groups get refused, with a message.
- If the connected group is bigger than 8192 blocks, the flood fill tries again while ignoring the natural terrain below ground level. That lets you assemble a build that sits on the ground.
- A selection (`/parallax wand`, then `pos1` and `pos2`) assembles the whole box instead. Air, water, lava and bedrock get skipped. The box can be up to 200 000 blocks in volume, air included.
- A block you place against a structure only joins it while the structure has fewer than 8192 blocks.
- Super glue (see [Glue](#glue)) joins blocks that don't touch.

### Materials and mass

A block's mass comes from its material class, and the class is picked from the block's name. A block's mass is its volume (one cubic metre) times the density of its class.

| Class | Examples | Density (kg/m³) | Friction | Restitution |
|---|---|---|---|---|
| default | blocks not listed anywhere else | 1500 | 0.7 | 0.05 |
| wood | planks, logs, fences, doors, chests | 600 | 0.6 | 0.05 |
| stone | stone, bricks, concrete, terracotta, ores | 2400 | 0.8 | 0.02 |
| metal | iron, copper, cauldrons | 7800 | 0.5 | 0.05 |
| glass | glass and glass panes | 2500 | 0.4 | 0.05 |
| wool | wool, carpets, moss, hay | 250 | 0.9 | 0.0 |
| ice | ice, packed ice | 917 | 0.02 | 0.05 |
| light | sponge, scaffolding | 150 | 0.8 | 0.0 |
| dirt | dirt, sand, gravel, clay, snow, leaves | 1600 | 0.9 | 0.0 |
| heavy | gold block, netherite block, anvils, lodestone | 11000 | 0.6 | 0.02 |
| slime | slime and honey blocks | 1100 | 0.9 | 0.9 |

The class comes from the name, so a mixed block can land in a class you didn't expect. Use `/parallax info` to check a structure's mass.

## Functional blocks

These blocks are in the Blocks category of the menu, with the amounts listed there. The effects come from the in-game descriptions.

| Block (menu name) | Material | What it does |
|---|---|---|
| Balloon envelope | Any full wool | Closes a volume. With an open burner underneath, hot air fills it (about 9 seconds) and lifts it. Also adds air drag. |
| Burner | Lit campfire, under the opening | Up to 500 blocks of hot air. Right-click with an empty hand to set the power from 0 to 100%. As the pilot, use Space and Shift. |
| Strong burner | Soul campfire | 900 blocks of hot air. |
| Gentle heater | Magma block | Always on, 120 blocks of hot air. |
| Levitite | End stone bricks | Holds altitude, and brakes hard at low speed. Never lifts. |
| Raw levitite | End stone | Same effect as levitite. |
| Wing | Any slab | Lift when the craft moves forward. More wings lift sooner. |
| Control surface | Trapdoor | Open (vertical) at the back, it's a rudder, steered with A and D. Closed at the back, it's an elevator, with Space and Shift. Cuts down sideways drift. |
| Gyroscope | Lodestone | Keeps the craft level. |
| Propeller | Observer | Pushes towards its eye face, and spins with the thrust. |
| Hidden engine | Blast furnace | Pushes towards its front face, with no visible propeller. |
| Thruster | Dispenser | Pushes towards its face, which can point up. |
| Seat | Upright stairs (bottom half) | Right-click with an empty hand to sit. With a block in hand, the click places the block, so stairs used as a roof don't make you sit. The first seat of a vehicle is the pilot seat. |
| Wheel | Black concrete | Assemble it on its own in wheel mode, then link it to the chassis with a motor hinge. The suspension is automatic. |
| Slime glue | Slime block | Elastic, it bounces. Makes a spring link in a soft structure. |
| Honey glue | Honey block | Makes a damper link in a soft structure. It uses the same physical material as slime in the physics table. |
| Heavy ballast | Gold block | Lowers the centre of mass (about 11 t per block). |
| Light block | Sponge | About 150 kg per block. Floats well. |
| Skid | Packed ice | Almost no friction. |
| Glass | Glass | About 2.5 t per block. See-through. |

`/parallax parts` lists the functional parts in game too.

## Modes and links

### Assembly modes

Pick the mode when you assemble: `dynamic` (the default), `kinematic`, `fixed`, `flying`, `wheel` or `soft`. The catalogue offers the common ones. The details are in [commands.md](commands.md#assembly-modes).

### Links

A link joins two structures, or a structure and the world. Arm a link with the command, then use the link tool. The tool is a lead called `ParallaxMC Link`. The command gives you one if you don't already have it. Old `Liaison RustEngine` leads still work.

1. Right-click a structure to pick the first part.
2. Right-click a second structure, or a block of the world, within 24 blocks.

| Link | Command | Effect |
|---|---|---|
| Weld | `/parallax link weld` | Glues two parts together. |
| Hinge | `/parallax link hinge` | Turns freely around the hinge's axis. For doors and drawbridges. |
| Motor hinge | `/parallax link hinge motor` | A driven wheel. You steer it with W, S, A and D while piloting. |
| Spinning hinge | `/parallax link hinge <speed>` | Turns non-stop at the speed you give. For windmills. |
| Ball joint | `/parallax link ball` | A free joint, for trailers. |
| Rope | `/parallax link rope` | A flexible link. Its length is the distance between the two anchor points when you make it. It hangs a part, like a pendulum or a crane. |
| Spring | `/parallax link spring [Hz]` | An elastic link. The optional frequency is in hertz, default 2.2. |
| Soft | `/parallax link soft [Hz]` | A soft link, for foldable parts. The optional frequency is in hertz, default 1.5. |

Other link commands:

- `/parallax link list` lists the joints.
- `/parallax unlink [id]` removes the links of a structure.
- The menu's Remove links entry does the same for the structure you aim at.

## Seats and driving

### Sitting

- Right-click a seat (upright stairs) on a structure with an empty hand to sit on it.
- Right-click a vehicle to drive it. A vehicle with no pilot gives you the pilot seat. A structure with a drive joint can be driven too.
- `/parallax seat` puts you on a seat near you. `/parallax pilot` puts you in the pilot seat of the structure you're carried by, or of the nearest dynamic structure within 16 blocks.
- Shift gets you up, and driving stops when you stand.

A seat is free when nobody is sitting on it. If there's no free seat, `/parallax seat` says so.

### Controls

The in-game help gives these controls. The movement keys are the usual forward, back, left and right keys. The text names them W, S, A and D.

| Situation | Controls |
|---|---|
| Vehicle on the ground | W and S go forward and back, A and D turn, Shift gets you off |
| Flying vehicle (wings, or no gravity) | W and S go forward and back, A and D turn, Space and Shift climb and dive, Ctrl + Shift gets you off |
| Hot-air craft (burner) | Space and Shift change the burner power (hot air takes about 9 seconds to rise), A and D turn, Ctrl + Shift gets you off |
| Pushed structure (no drive) | W and S push in your direction, A and D turn, Space climbs, Shift gets you off |

The controls line printed for vehicles is hard-coded in the source with the AZERTY letters `Z/S` (forward and back) and `Q/D` (turn). It isn't translated. On a QWERTY layout, use W, S, A and D.

### Vehicles

A vehicle is a structure with propulsion parts (propellers, hidden engines, thrusters), steering (rudders), lift (wings, balloons), or drive joints (motor hinges). `/parallax info` reports how many engines, rudders and wings it has.

## How player collisions work

Minecraft clients can't collide with rotated blocks. So ParallaxMC gives each player their own set of invisible shulker boxes, which are axis-aligned cubes placed around them. The server rebuilds them every tick. No client mod needed.

The vanilla client ignores a box that already overlaps the player. So the boxes have to be in place before the player gets to them. For the same reason, a box the player stands on is never raised into their feet: when a resting structure wobbles a few millimetres, the box keeps its previous height as long as the new one would end at most 2 cm inside the feet. Raising it made the client ignore it, and the player fell through the floor.

When a block is added to or removed from a structure, its center of mass moves. The displayed blocks are then sent again in the same packet as the new position of the structure, so the structure doesn't visibly jump when you place blocks on it.

### The fine layer near the player

Close to the player, the structure gets sampled on a grid of 0.25-block cells. The cells are then packed into cubes:

- Floors and ceilings get adjusted to the real surface height.
- Walls get shifted to the real face of the wall.
- Big solid areas get merged into bigger cubes.

Open doors and open trapdoors have no collision, so you can walk through a doorway at any angle. Closed doors block you.

### Leaning walls

A wall of a tilted structure is a staircase of thin layers of cubes, each shifted a little from the one below. The vanilla client steps onto any ledge it can reach while walking into a wall, and takes the step as soon as it moves forward at all, even by a hundredth of a block. So without care, walking into a wall leaning by a few degrees climbs it one layer per tick.

To prevent this, a ledge narrower than a walkable slope gets filled. The limit is the same 50 degrees as steep slopes: a step whose run is shorter than its rise divided by tan 50° becomes part of the wall. Real stairs, slabs and gentle slopes keep their steps.

Filling only moves cubes toward the player while they are still out of the player's reach, so with the player's ping and speed, a cube never moves into the player. Once filled, a cube stays filled as long as its shape doesn't change. A wall never moves back away from a player who is pushing against it.

Walls are placed on the real face of the structure, with no slack. An earlier slack of a few centimetres let the player sink into a wall a little more on every update, until they went through.

### Distance rings

The boxes get coarser the further away they are:

| Distance | Box size | Purpose |
|---|---|---|
| About 0 to 2 blocks | 0.25 block, adjusted to the surface | Precise walking, doors, ceilings |
| About 2 to 5 blocks | 1 block | Safety net |
| About 5 to 15 blocks | 2, 4 or 8 blocks | Safety net for falls and fast movement |

The far boxes are a safety net. Being stopped for a moment by a coarse box is better than falling through, or getting teleported back. Their top sits at or just above the real surface. So a player who lands on one is never inside the fine boxes that replace it.

A coarse box is kept or removed based on its nearest edge, never its centre. A box never shows up on top of the player.

The rings stretch with the player's speed and ping. They reach forward along the movement, and down when the player is falling, by up to 48 extra blocks. In tests, falls of 20 and 40 blocks onto tilted structures with high ping no longer go through.

The far ring is limited to 48 boxes per structure. Its reach is `colliders.radius`, default 15. A value of 2.5 or less turns it off.

### Box budget

Each player gets `colliders.per-player` boxes, default 240, maximum 255. When there are more candidates than boxes, the boxes under the player's feet come first, then the closest ones.

### Arrival after a teleport

When a player gets teleported near a structure, the server sets their gravity to zero for about 6 ticks. That gets sent before the teleport itself, so the boxes arrive before the player can fall. Gravity comes back on its own.

### Corrections

If a player still ends up inside a structure, the server pushes them out, preferring the way they came from. It only puts them back on top as a last resort. If a player falls through the top of a block of a structure, even while that structure carries them, the server puts them back on that block at once.

A correction never puts the player inside a box their client has. The height it uses is raised above the top of the boxes under the target, not only above the real surface. Otherwise the feet could end up a few centimetres inside a box, the client would ignore that box, and the player would fall through.

### Known limits

- A wall rotated at an angle is a staircase of cubes. Sliding along it can feel a bit notched.
- On a structure tilted by about 25 degrees, the deck is a steep staircase. In the corner where it meets a wall, you can stand up to a step higher than the deck.
- Deck mode (next section) is the better option for very rough ships.

## Deck mode

A player standing on a moving structure can be carried in one of two ways:

- Collision boxes. The structure carries you through the collision boxes the server puts around you. You walk freely with your own client, and a slope is just a staircase of boxes.
- Deck mode, which is used automatically when a structure moves or turns as soon as it moves (the `move` default). You become a passenger of an invisible seat, and the server moves that seat across the real block shapes of the structure. Walking feels close to vanilla: acceleration, friction, jumping, 0.6 block steps. Slopes and steps are real collisions.

Modes:

- `off`: never use deck mode.
- `auto`: use deck mode only when the structure moves a lot. That's balloons, airships, fast boats, moving platforms. The structure counts as rough when it turns faster than `players.deck-spin` (0.3 rad/s) or moves faster than `players.deck-speed` (4 blocks/s). You leave the deck after `players.deck-calm-ticks` once the structure turns slower than 40% of the spin threshold and moves slower than 30% of the speed threshold. Slow boats and still structures keep the collision boxes. A tilted structure that doesn't move keeps the collision boxes too, which already handle slopes.
- `automid`: use deck mode as soon as the structure moves a little. The structure counts as rough when it turns faster than `players.deck-mid-spin` (0.06 rad/s) or moves faster than `players.deck-mid-speed` (0.6 blocks/s). You leave the deck after `players.deck-calm-ticks` once the structure turns slower than 40% of the mid spin threshold and moves slower than 30% of the mid speed threshold.
- `move`: zero tolerance, deck mode as soon as the structure moves at all. The structure counts as moving when it turns faster than `players.deck-move-spin` (0.005 rad/s) or moves faster than `players.deck-move-speed` (0.02 blocks/s). You leave the deck after `players.deck-calm-ticks` once it is back under both values. This is the server default.
- `always`: use deck mode on any moving structure.

Structures that are still, or that rest as solid blocks, keep the collision boxes. Those feel exactly like vanilla blocks.

A `fixed` structure, such as a house set on a slope, only gets deck mode with `always`. In `auto`, `automid` and `move`, it keeps the collision boxes.

Set your own mode with `/parallax deck <mode>`. An operator sets the server default with `/parallax deck global <mode>`.

On the deck, walking uses the real shapes of the structure's blocks, in the structure's own frame. Closed doors are thin, and open doors can be walked through. Slabs, stairs, fences and the low ceilings of tilted houses behave like vanilla. The walker also collides with the blocks of the world around it (a dock, a cliff, a wall), so you don't walk through terrain.

Ladders: on a structure that is upright and squared with the world grid (within 2 degrees), the server shows you a real ladder at the grid cell, and your client climbs it exactly like in vanilla. On a structure tilted or turned by more than 2 degrees, stepping into a ladder, a vine or any other climbable block puts you in deck mode, even when the structure doesn't move. The deck walker climbs like vanilla: up at 0.2 blocks per tick while you push against the ladder or hold jump, down at no more than 0.15 blocks per tick, and Shift holds you in place. You stay on the deck while you're on the ladder, and you leave it as usual once you're off it.

Boarding and leaving:

- You can board under a low ceiling, in a room two blocks high.
- You only board when you stand on the ground, not while jumping or falling, and never on a structure tilted by more than 45 degrees (one that lies on its side, for example). If you're already on the deck when the structure tilts, you stay in deck mode.
- You leave the deck by walking or jumping off the edge. As soon as no part of the structure is under you, you're released where you are, with the structure's speed. No teleport involved. Stepping onto world ground releases you too, with no hover.
- In `auto`, `automid` and `move` modes, you're released after `players.deck-calm-ticks` once the structure is calm. You only hover a moment when you're released standing on the structure itself, while the collision boxes arrive.
- In creative, or anywhere flight is allowed, a double jump on a deck starts you flying.
- Any teleport (a command, `/spawn`, `/home`, a portal) takes you off the deck first. So teleports always work.
- Other players see you standing and walking, not sitting.
- In third person (F5), you see yourself sitting, because your own client sees the invisible seat.
- Sneaking on any deck (automatic, or boarded by hand) makes you walk crouched. It never gets you off the deck. You leave a deck you boarded by hand by stepping off the edge or with `/parallax deck`.

## Beds on structures

A bed placed on a structure works with `/parallax sleep`. It puts you in the nearest bed head within 8 blocks. Sleeping is refused when a hostile mob is within 8 by 5 by 8 blocks. You move with the structure while you sleep.

## Living blocks in the Nether and the End

Blocks that do something (redstone, plants, fluids, containers, portals) keep working on a structure. A hidden copy of the structure runs in a construction yard. There is one yard per dimension type, so a structure in the Nether or the End follows the real rules of its dimension:

- In the Nether, lava flows fast and far, water from a bucket evaporates, ice vanishes instead of melting, and a wet sponge dries at once.
- A bed explodes in the Nether and the End. A straw bed breaks without exploding, and disappears when you get up.
- A respawn anchor sets your spawn in the Nether, and explodes anywhere else.
- A nether portal lights on an obsidian frame on a structure, but not in the End. An end portal frame opens with eyes of ender. Both portals, and end gateways, send players, mobs and items to the other dimension, even while the structure moves.
- A dragon egg teleports off the structure when you click or hit it.

Mobs born on a structure (golems, turtles, bees, spawn eggs) come out into the world at the right place. Walking mobs see the blocks of a structure like real ones. Aboard, they stroll, follow the food you hold, climb one-block steps, and respect doors and fences. They keep their place on a structure that moves or turns. On the ground, their pathfinding goes around a structure, even when it's tilted or moving, and a mob pushed against it slides along its walls instead of passing through. Bees go back to their hive on the structure. Cactus, magma, campfires, fire, lava and wither roses hurt you on a structure, and you can trample farmland and turtle eggs.

## Display models

Display models are decorative or working parts shown on a structure: propellers, wheels, rudders, a helm, a cannon, a lantern, a balloon, or any model you write.

- Built-in models: `propeller`, `rudder`, `rotor`, `wheel`, `helm`, `cannon`, `lantern`, `balloon`.
- To attach one, use the model tool from the menu (a stick named `Model tool: <name>`) and right-click a block of a structure. Or aim at a block and run `/parallax model attach <name>`. `/parallax model detach` removes it.
- Models are defined in `plugins/ParallaxMC/models/<name>.yml`. Run `/parallax model reload` after a change. `example.yml` shows the format.

A model file is a list of parts. Coordinates are in blocks.

```yaml
replace: true
facing: true
parts:
  - block: minecraft:oak_planks
    from: [0.0, 0.0, 0.0]
    to: [1.0, 0.2, 1.0]
    anim:
      type: spin
      axis: y
      source: thrust
      rate: 0.9
```

Model keys: `replace`, `facing`, `lift` (balloon lift), `mini`, and `palette` or `blocks` (for mini-block models made with `model make`). Part keys: `block` or `item`, `from`, `to`, `matrix` (16 numbers), `rotate` (`axis`, `angle`, `origin`), and `anim`. Inside `anim`: `type` (`spin`, `swing` or `balance`), `axis`, `pivot`, `source` (`always`, `thrust`, `speed` or `turn`), and `rate`.

## Glue

`/parallax glue` gives you super glue, which is a slime ball:

- Left-click one corner, then right-click the opposite one, to glue the blocks in between. The volume is capped at 32768 blocks. The glued blocks move together.
- Shift + right-click inside a glued area turns it into a physical structure.
- Shift + left-click inside a glued area removes the glue.

## Soft structures

Assembling in `soft` mode (also `flex`, `souple` or `pont`) makes a foldable structure. So does assembling a dynamic build that has chain, slime or honey blocks in it.

- Chain blocks become articulated links.
- Slime blocks become spring links.
- Honey blocks become damper links.
- In `soft` mode, the plain blocks also get cut into flexible sections, which fold like a footbridge.
- Parts that touch the scenery get anchored to it.

The assembly reports how many links, springs, dampers and sections it made.

## The menu

Open the catalogue with `/parallax menu`, or with the menu key. The menu key is set in `config.yml` (`menu.key`), and each player can change it in the menu. The values are `double-shift` (Shift twice within a third of a second, the default), `shift-jump` (Shift and Space), `f` (swap hands), `shift-f`, and `none`. Pressing the menu key entry cycles through them. `/parallax key <value>` sets one directly. The Shift keys don't open the menu while you're seated, in a vehicle, flying, or in another inventory. Opening it with a key needs the `parallaxmc.menu` permission.

The home page has these entries:

- Functional blocks: the functional blocks above, as items.
- Display models: built-in and custom models, and the model tools.
- Vehicles and demos: every `spawn` shape and the showcase vehicles. Click one to spawn it in front of you.
- Tools and actions: the guide, the selection wand, build mode (the pickaxe, which shows or hides the placement cursor and the markers), super glue, the assembly modes, disassembly, the link tools, remove links, sit or drive, structure info, make heavier (gravity ×1, ×2, ×4, ×8), and delete.
- Graphics: your graphics quality (see below).
- Guide: a short guide to building.
- Menu key: cycles the menu key.
- Language: cycles your language between automatic (your client's language), English and French.
- Server settings: administrators only. See below.

A menu page needs the permission `parallaxmc.menu.<page>`, which everyone has by default. Its actions then work without the command permission. Pages you can't use are hidden. See [the permissions](commands.md#permissions).

### Graphics quality

Each player picks a quality on the Graphics page. The choice is saved per player.

- Performance: for older computers. Distant parts of structures update less often and get hidden sooner.
- Balanced: the default. Smooth up close, lighter in the distance.
- Quality: for strong computers. Structures stay detailed further away.

The levels change the view range of the displays and the distance pacing thresholds. See [performance.md](performance.md#per-player-graphics-quality).

### Server settings

Administrators get a Server settings page. It changes the settings below and saves them to `config.yml`.

| Setting | Config key |
|---|---|
| Distance pacing | `render.lod.enabled` |
| Behind the camera | `render.lod.behind` |
| Resting structures as blocks | `render.solidify` |
| Gliding | `carry.slide` |
| Steep slopes | `carry.steep` |
| Wall guard | `carry.guard` |
| Anchoring | `carry.hold` |
| View distance (steps of 16 blocks, from 16 to 256) | `render.view-distance` |
| Pacing distances (near, mid, far, scaled by 1.25 or 0.8) | `render.lod.near`, `mid`, `far` |
| Prediction tolerance (scaled by 1.5 or 1/1.5, from 0.01 to 0.5) | `render.batch-error` |

## Player settings

These server-wide toggles affect every structure. The Server settings page saves them. The commands below don't save them.

| Command | Setting |
|---|---|
| `/parallax slide [on\|off]` | Gliding: a standing player slides along with a moving structure. Friction and drag go down while the player is still and away from walls. |
| `/parallax steep [on\|off]` | Steep slopes: faces steeper than 50 degrees can't be climbed. |
| `/parallax guard [on\|off]` | Wall guard: a player who crosses a floor or wall of a structure gets put back. |
| `/parallax hold [on\|off]` | Anchoring: a still player gets gently brought back to their spot on the structure. |

A slope's steepness is measured over the whole surface around the player, not over the little steps the blocks of a tilted structure make. So tilted platforms and decks feel like normal ground when you jump onto or land on them. Only really steep surfaces, past 50 degrees, can't be climbed.

## Breaking blocks in survival

In survival, breaking a block on a structure works like breaking one in the world. Hold the attack button on the block. The break takes the same time as in vanilla: it depends on the block's hardness, your tool and its enchantments, Haste and Mining Fatigue, and whether you're under water or in the air. Cracks appear on the block, and the hit sound plays. The block drops its normal loot only with the right tool. A stone block mined by hand drops nothing. The tool loses durability. Let go of the button, or look at another block, and the progress and the cracks go away.

On a structure that sits exactly on the block grid without being turned, the plugin shows you a copy of the block in its cell, for you only, and the real Minecraft cracks show on it. If your client still aims at the structure's collision boxes instead of that copy, which happens when a structure at rest sits a hair off the grid, the plugin switches within a few ticks to the invisible block described below, and you keep mining without letting go. On a structure that's moving, turned or tilted, a pixel crack in the Minecraft style, made of translucent dark pixels, grows in ten stages on the face you mine and follows the block as it moves. The progress also shows in the action bar, with the hit particles. Holding the button keeps mining, like on a world block: while you mine, the plugin places an invisible block for you only, just in front of the face you aim at, so your client keeps mining. Among the cells in front of the face, it takes the one that overlaps the structure most, so its outline stays mostly hidden. It goes away as soon as you let go.

In creative, a block on a structure breaks straight away.

Minecarts on the rails of a structure stay on it when you place or break blocks on that structure. Each change rebuilds the structure, and the minecarts follow the rebuilt structure instead of being dropped. In adventure mode it can't be broken. Breaking and placing need the `parallaxmc.build` permission.

## Interaction summary

- Left-click a structure block: breaks it. In survival, the item drops.
- Shift + left-click a dynamic structure: pushes it in the direction you're looking.
- Right-click a seat: sit down.
- Right-click a vehicle: drive it, or sit as a passenger if there's already a pilot.
- Right-click the burner with an empty hand: sets its power.
- Right-click with a block in hand: places the block on the structure. Use Shift to place it while aiming at a seat.
- In build mode, with a block in hand, aiming at a structure: `F` turns the block a quarter turn, Shift + `F` changes the axis of the turn, and the drop key (`Q` on QWERTY, `A` on AZERTY) puts the block back straight. See [Turning a block before placing it](#turning-a-block-before-placing-it).

### Turning a block before placing it

Shift + `F` cycles through four axes: the targeted face (the default), then X, Y and Z. X, Y and Z are the axes of the structure, with Y the one closest to straight up. Each press of `F` turns the block in your hand a quarter turn around the chosen axis. The block is first oriented the way vanilla would place it (facing you, along the face you click), then turned, so the turn always shows: a furnace or stairs turn around the vertical axis too, and a log can be laid on its side. The placement preview shows the axis for a second, in light blue for the targeted face, red for X, green for Y and blue for Z. While you aim at a structure in build mode with a block in hand, the drop key doesn't drop the item: it puts the block back straight. The rotation is kept until you change the item in your hand.

Blocks that need support, like redstone dust, torches and rails, stick to the face you click when you've rotated them with F, so you can put redstone on the wall of a moving structure. Without rotation they're placed the way vanilla places them. When you click the side of a structure without rotation and the structure can't hold the block, it goes on the ground next to the structure, like clicking the side of a normal block.

### Aiming at blocks on a structure

The server aims at the real outline of each block on a structure, like vanilla. Redstone dust, carpets, rails, torches, buttons, slabs and the other blocks that aren't full cubes can be aimed past. Before, every block counted as a full cube, so a click aimed at the floor just behind a redstone dust hit the dust instead, and the block went to the wrong cell. On rotated blocks, the outline is turned with the block.

Structures only keep their position across restarts after `/parallax save` or a normal shutdown (see [installation.md](installation.md#updating)).
