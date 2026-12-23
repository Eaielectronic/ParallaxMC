# Performance

A moving structure costs something in three places. The physics step runs natively on a worker thread. The server's main thread handles packets and entity bookkeeping. And the client has to draw and update the display entities. This page explains how the plugin keeps each of those small, and which settings to change.

## Display entities

A structure is drawn with display entities. Two rules keep how many you need down.

First, interior blocks aren't displayed. A block only gets drawn if at least one of its six neighbours isn't a block of the same structure. Blocks that are closed in on every side never go to the clients.

Second, identical plain blocks get merged. Blocks with the same state that aren't rotated get merged into boxes of up to 8 by 8 by 8 blocks, so one display entity can stand for lots of blocks. This only applies to plain block types: concrete and concrete powder, terracotta (not glazed), snow block, quartz block, smooth quartz, smooth sandstone, smooth red sandstone, clay and packed mud. Other blocks keep one display each, and so do rotated blocks.

## Resting structures become real blocks

A structure that has been at rest for more than 30 ticks, has no display model parts, and sits on the block grid (upright, turned by a multiple of 90 degrees, and aligned) gets sent as normal blocks instead of display entities. Clients handle real blocks much more cheaply. When the structure moves again, it goes back to display entities.

`render.solidify` controls this. See [configuration.md](configuration.md#rendering-render).

## Rotation updates

A moving display needs its orientation updated on the client. Instead of one packet per tick, the plugin sends orientation updates ahead of time, with a prediction for the next ticks.

- Trajectories. Near players, the plugin sends a small piece of trajectory, up to 16 ticks long, and the client plays it back. A new piece is sent when the current one is about to end, or as soon as it would drift more than 2 cm from the real pose. The steadier the motion, the fewer packets. In steady flight, a house drawn with 872 displays needs about 2,000 display packets per second, where one update per tick took more than 14,000. A packet that arrives late no longer causes a jerk, since the client already knows the rest of the path.
- Batching. The plugin sends a rotation packet every few ticks, and the client extrapolates in between. The gap is the longest one, up to 8 ticks, that keeps the predicted orientation error within `render.batch-error` (default 0.05). A higher value sends fewer packets, with slightly less exact motion. The prediction tolerance setting in the menu changes it. A longer gap is only used once the motion has been steady for 10 ticks, while a shorter one applies at once. A tumbling object used to change its gap all the time, and each change cost one packet per displayed block.
- Exact motion near players. Batching is turned off for a structure that moves in a straight line while a player is within its radius plus 6 blocks. So nearby players see exact motion.

## Distance pacing (`render.lod.*`)

Pacing sends the rotation updates of distant structures less often. It applies when `render.lod.enabled` is `true`, and the structure has at least `render.lod.min-displays` display entities.

For a player at distance `d` from a structure, the update interval gets multiplied by a factor:

| Distance | Factor | Setting |
|---|---|---|
| below `near` | 1 | `render.lod.near` (16) |
| `near` to `mid` | 2 | `render.lod.mid` (40) |
| `mid` to `far` | 4 | `render.lod.far` (80) |
| beyond `far` | 8 | |

The three distances get multiplied by the player's quality scale (see [Per-player graphics quality](#per-player-graphics-quality)). A 3 block hysteresis keeps the factor from flickering at the borders.

Two more rules:

- Behind the camera. With `render.lod.behind` (default `true`), a structure more than 6 blocks away, whose direction is more than 110 degrees off from where the player looks, has its factor doubled, up to 8. It gets updated half as often.
- Sag limit. The gap is capped by `render.lod.max-ticks` (32), and by a visible drift limit. `render.lod.sag` sets how much drift per block of distance is accepted. A bigger value allows longer gaps for distant structures.

For distant structures the gap gets rounded down to a power of two. That keeps the update timing regular.

### Why staggering is off

`render.stagger` (default `false`) spreads the updates of one structure's displays over different ticks, so the cost is spread out too. But then the displays turn at different moments. Under network jitter, that shows up as visible tearing. So by default, all the displays of a structure update on the same tick.

## Simulation tiers (`lod.*`)

The native physics engine decides how much work each structure needs, based on how far it is from the nearest player.

| Tier | Distance from the nearest player | What happens |
|---|---|---|
| Full | Within `lod.fast-radius` (48) | Simulated every tick. |
| Slow | Beyond `lod.fast-radius` | Simulated in a second group, integrated every 4 ticks. Sent with the `slow` state. |
| Frozen | Beyond `lod.sim-radius` (128) | Not simulated. Sent once with the `frozen` state, and nothing else until a player comes closer. |

Both thresholds have an 8 block margin. That way a structure doesn't flip between tiers at a border. Structures at rest sleep inside the physics engine and cost very little.

A frozen structure is left out of every per-tick loop of the native engine, so a world can hold a lot of them. With 1,120 frozen structures and one flying, the native step takes about 1 ms.

The terrain in front of a moving structure is requested about 0.75 seconds ahead. Before, it was requested on arrival, and the structure stopped for one tick each time it entered a new chunk section, which felt like a small brake for the people aboard.

The hidden world that runs the machines of the structures loads its chunks in the background when a player gets close, so flying past a distant structure no longer freezes the server.

Structures beyond `render.view-distance` aren't sent to a player at all. They get removed from that player's view once they're more than 8 blocks past the view distance.

## Many objects at rest

Lots of small objects, for example `/parallax spawn block chest 1000`, cost very little once they rest:

- A terrain section is only sent again to the physics engine when its collision content really changed. Before, every block update near a pile of objects re-sent identical sections, and each one woke up every object around it, so piles kept waking up in waves.
- When a section does change, only the objects that touch it wake up.
- Entities carried by structures are listed and sorted once per tick, and blocks cut out of the world by an assembly are looked up through a coarse spatial grid, instead of one search per structure.
- The watertight check skips structures that are nowhere near water.

With 1000 resting chests next to a player, the physics step takes about 5 ms and the plugin's share of the main thread about 3.5 ms per tick.

## Many objects moving at once

When hundreds of objects tumble together, almost all of the time goes into finding where they touch. The engine has its own contact search for block shapes. It gives exactly the same contacts as the physics library it replaces, down to the last bit, and an automatic test compares the two. It is faster for three reasons:

- The outside blocks of a shape are listed once, when the shape is created, instead of being searched for at every step.
- Only the blocks inside the zone shared by the two objects are looked at.
- The memory used by the search is kept from one step to the next.

With 200 objects of 1 to 216 blocks thrown around in a pit by explosions, the native step went from about 31 ms to about 12 ms per tick.

## Heaps of objects

Objects piled against each other, for example 400 chests dropped into a tank, are handled in three ways:

- A group of objects in contact falls asleep only as a whole, once every member has been calm for 30 ticks. Putting one object to sleep while its neighbors still moved made it sink a little into the ground, wake up, and wake the others, so a heap never rested.
- Small objects (8 blocks or fewer, without joints) at rest in a heap are frozen in place. A frozen object costs almost nothing and no longer drags the whole heap awake when one neighbor moves. It wakes up again when something hits it at more than 1 block per second, when a player walks into it from the side, when a moving platform reaches it, when a neighbor is removed, when the terrain of its section changes, and when it gets a push, a velocity or an impulse. A player standing on a frozen object doesn't wake it.
- When 12 or more small objects are near a player, their collision boxes are built as one shared mask instead of one set of boxes per object. Gaps of half a block or less between objects, and spaces of one block or less under an object, are filled, since a player can't pass there anyway. Only the surface is covered, with the largest cubes that fit. A gap the player is already in is never filled, so a player is never trapped. Structures and objects bigger than 8 blocks keep the usual boxes.

With 400 chests in a tank and a player walking on top, the server stays at 20 TPS, with about 11 ms per tick, and the player no longer falls through the heap.

### Falling and squeezed objects

- Moving objects look ahead along their path, up to 4 blocks per tick, so a fast fall doesn't skip a thin floor. A chest dropped from 40 blocks stays on a one-block floor. An object at rest pays nothing for this.
- A velocity forced on an object, for example by the staff or the remote, is cut on the axes where it would push another object into the ground, a wall or a still structure. A large box dragged onto chests stops on them or slides over them, instead of pushing them through the floor. Kinematic structures already worked that way.
- Objects floating in water settle and fall asleep within about 2 seconds. Water damps their bobbing in proportion to their mass, like the water friction on vanilla entities, and slows their spinning across their whole volume. Before, a lone floating block kept bobbing forever. With 1000 floating blocks, the physics took 150 ms per tick and the server dropped to about 5 ticks per second. Now they cost nothing once asleep.
- Player collision boxes cover a fall correctly even when the client's moves arrive in bursts. A tick with no move from the client no longer counts as the player stopping in mid-air. Before, the boxes under a falling player were sent and removed every other tick, and a fall onto a floating block could go through it.
- A teleport clears the fall guard's last support. Before, the guard could take a player teleported above a structure for someone who had fallen off their previous support, and moved them back there.
- Blocks changed without an event, by `/fill`, `/setblock`, WorldEdit or another plugin, reach the physics within about 2 seconds. Sections near moving structures are checked every tick, so a floor built just under a falling object still catches it. Before, these changes were only seen when the section was reloaded.

## Per-player graphics quality

Each player picks one of three levels on the Graphics page of the menu. The choice is saved per player, and it only changes that player's view.

| Level | Display view range (multiplier) | Pacing distances (multiplier) | Effect |
|---|---|---|---|
| Performance | 0.6 | 0.5 | Distant parts update less often and get hidden sooner. |
| Balanced (default) | 1.0 | 1.0 | Smooth up close, lighter in the distance. |
| Quality | 1.4 | 1.6 | Structures stay detailed further away. |

The view range multiplier goes into each display's view range, which is how far the client draws it. The pacing multiplier scales the `near`, `mid` and `far` thresholds for that player.

## Client settings for weak GPUs

These are vanilla client options, not plugin settings. On a weak computer, changing them usually helps more than any server setting:

- Turn VSync off.
- Set Graphics to Fast.
- Lower the Entity Distance slider. It limits how far display entities get drawn.

## Server-side settings

| Setting | Effect on cost |
|---|---|
| `render.view-distance` | Lower values send fewer structures to each player. |
| `render.lod.*` | Pacing of rotation updates. Lower `far` and `near` for more savings. |
| `render.batch-error` | Higher values send fewer rotation packets. |
| `lod.fast-radius` and `lod.sim-radius` | Lower values make distant structures slow or frozen sooner. |
| `colliders.per-player` | Reserved collision slots per player. Lower values use fewer entities. |
| `terrain.sections-per-tick` | Chunk sections read per tick for the collision terrain. Lower values spread the work over more ticks. |
| `physics.substeps`, `physics.solver-iterations` | Higher values give more accurate physics, and cost more physics time. |

Changes made with `/parallax tune` take effect straight away, but they're lost on restart. Use the file for anything you want to keep.

## Measuring with `/parallax stats`

`/parallax stats` prints the current counters, then resets the averages. It shows:

- The main thread: average and maximum time per tick, and packets sent per tick.
- The time per tick in each phase: waiting for the native step, behaviours, frame, entries and launch.
- The most expensive sections of the plugin, with their average and their worst tick.
- For each world: the number of bodies (total, active, sleeping, frozen), the loaded terrain sections, the average, last and maximum native step time, and the most expensive native profile entries.
- Cleanup runs of retired entity ids and ghost slots.
- JVM heap usage and maximum heap, server TPS and average tick time.

When a tick takes more than 40 ms, the console gets one line, at most once a minute, that names the slowest sections in brackets. If the sections change every time, the pause usually comes from Java's memory cleanup and not from the plugin.

A structure that costs more than you'd expect usually shows up as a high native step time (too many active bodies, or too many contacts), or as high packet counts (too many visible displays).
