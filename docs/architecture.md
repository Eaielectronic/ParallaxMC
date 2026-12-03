# Architecture

This page is for whoever reads or changes the plugin code. For how it plays, see [gameplay.md](gameplay.md).

## Modules

The plugin is split into five parts, one folder each. A part keeps its Java sources in `src/`. If it needs them, it also has its language files in `resources/` and its Rust code in `native/`. The packages under `com.parallaxmc` keep the parts apart, as described below.

| Folder | Contents |
|---|---|
| `ParallaxMCAPI/` | `src/` (the API package), `include/` (the C header), `rust/` (the Rust API crate) |
| `ParallaxMCEngine/` | `src/`, `resources/`, `native/` (crate `parallaxmc-engine`), `native/standalone/` (crate `rphys-engine`) |
| `ParallaxMCRender/` | `src/`, `resources/`, `plugin.yml` |
| `ParallaxMCVertex/` | `src/`, `resources/`, `native/` (crate `parallaxmc-vertex`), `plugin.yml` |
| `ParallaxMC/` | `src/` (the plugin class), `native/` (crate `rphys`), `plugin.yml` |

The jars are described in [building.md](building.md#outputs). `ParallaxMC-Engine.jar` uses `EnginePlugin` as its plugin class. `ParallaxMC.jar` uses the `ParallaxMC` class, which adds the render and vertex modules.

| Package | What it does | Depends on |
|---|---|---|
| `com.parallaxmc.api` | The public Java API and the event classes. Built on its own into `parallaxmc-api.jar`. It also holds the C header and the Rust crate, in `ParallaxMCAPI/`. | Bukkit and joml types only |
| `com.parallaxmc.engine` | The core: the native bridge, structures, the physics bridge, commands, the catalogue menu, saving, language, and the API implementation. | `api`, Bukkit, NMS |
| `com.parallaxmc.render` | Drawing the structures: display entities, pacing, effects, build mode. | `engine` |
| `com.parallaxmc.vertex` | Player collisions on structures: collision boxes, seats, beds, deck mode, and the remote and robot commands. | `engine` |
| `com.parallaxmc` (`ParallaxMC/src/com/parallaxmc/ParallaxMC.java`) | The plugin class of `ParallaxMC.jar`. It extends `EnginePlugin` and starts the render and vertex modules. | `engine`, `render`, `vertex` |

Extensions live next to the source, one folder each, in `extensions/`. Each folder holds its own `plugin.yml`, its Java sources, and its native code if it has any. `extensions/hover` is a public example built against the API jar. `extensions/create` is private and is built against the whole plugin.

The rule is simple. `render` and `vertex` only depend on `engine`, and neither one imports the public API directly. `engine` never refers to `render` or `vertex`. It talks to them through two hook interfaces, `RenderHooks` and `VertexHooks`. Their default versions do nothing (`NONE`), and a module swaps its hook in when it starts.

`build.sh` compiles the `src/` folder of each part, packs the four plugin jars, and packs `parallaxmc-api.jar`.

## Startup

`EnginePlugin` is the core plugin class. The bundle extends it. In `onEnable` it does this, in order:

1. Starts the diagnostic log and the language. Migrates the RustEngine data folder, then loads the config and renames the old keys.
2. Loads the native library (`NativeLib.load`). If that fails, the plugin disables itself.
3. Loads the display models, creates the `Engine`, and installs the API (`Api.install`).
4. Registers the `/parallax` executor and the listeners: the menu (`MenuKit`), the catalogue (`Catalog`), interaction (`Interact`), forces, and glue.
5. Calls `modules()`. The `ParallaxMC` class overrides it to start the render and vertex modules (`RenderModule.start`, `VertexModule.start`).
6. On the next server tick, it sets up the shadows, the support, and the construction yard, then loads the saved structures (`Store.load`). Last, it runs the `loaded` callbacks in the registry.

## The tick

`EnginePlugin.onTick` runs on `ServerTickEndEvent`. In order:

1. `Engine.tick()`:
   - For each world, `SimWorld.join()` waits for the native step that was launched at the end of the previous tick, then reads its output. A world whose step failed gets skipped.
   - The `TickPhase.AFTER_PHYSICS` listeners run.
   - `behaviors(sw)` runs the structure behaviours, the aero control, the pilot input, and the driving forces. Each structure's behaviour and aero hooks run here.
   - `frame(sw)` runs only if the join worked:
     - `vertex.prepare(sw)` and `render.prepare(sw)` run once for the world.
     - For each player in the world, `render.player(sw, session, player)` runs, then `vertex.player(sw, session, player)`. Both write into the player's session buffer.
     - The buffer goes out to the player as one bundled packet list (`Net.send`).
   - The `TickPhase.AFTER_RENDER` listeners run.
   - `terrain(sw)` encodes the changed chunk sections into the command buffer, within the `terrain.sections-per-tick` budget.
   - `joints.tick`, `forces.tick` (explosions, currents and debris), `vertex.housekeeping` and `render.housekeeping` run.
   - `players(sw)` writes player positions, flags, ping and inputs into the command buffer.
   - The `TickPhase.BEFORE_PHYSICS` listeners run.
   - `sw.launch(exec)` hands the command buffer to the native step, on the simulation thread.
2. The construction yard, the support machines and the shadow machines tick on the main thread.
3. The registered tick callbacks run (`registry.ticks`), then `render.tick`, `vertex.tick` and the remote control tick.

The step is launched at the end of tick N and joined at the start of tick N+1. So the native work runs during the gap between two ticks. The main thread only waits when the native step takes longer than a tick.

Each `SimWorld` has two command buffers (`Cmd`). One is filled during the tick while the other is being read by the native step. Then they swap.

## Per-player state

Each online player has one `engine.player.Session`. `Sessions.of(player)` creates it the first time it's needed. A session holds:

- `out`: the packet list for the current tick. It's cleared at the start of each player's frame.
- `spawned`: the structures this player currently sees.
- `moves`: a counter of move events, for diagnostics.
- `render` and `vertex`: two parts, each one implementing `Session.Part`, owned by the modules.

The render module's part is `Watch`. It holds the level-of-detail state of each structure (`Watch.Lod`) and the graphics quality (0 to 2). The quality is saved in the player's persistent data under `parallaxmc:graphics`.

The vertex module's part is `Rider`. It holds the player's collision slots (a display and a shulker per slot), the structure the player rides, and the flags for gravity, sliding, pockets and deck state. `Rider.peek` returns the part without creating it.

`Session.forget()` clears the structures a session has spawned, and calls `forget()` on both parts. `EnginePlugin` calls it on quit, on world change and on respawn. `clientCleared` tells the modules whether the client already dropped the entities.

## Registry

`engine.Registry` is how the modules and the public API extend the plugin. It holds:

| Element | What it's for |
|---|---|
| `command(run, helpLine, names...)` | Adds sub-commands to `/parallax`. The first name is the main one. Lookups happen before the built-in switch, so a registered name wins over a built-in name with the same spelling. The help line shows up when `/parallax` runs with no arguments. |
| `category`, `entry`, `menu` | Adds categories and entries to the catalogue. `menu` is a callback that adds entries on the fly. |
| `assembly` | `Assembly` hooks, called when a structure is assembled or disassembled. |
| `partAngle` | A function that gives the angle of a display part, used by the renderer. The default returns NaN. |
| `ticks` | Per-tick callbacks. |
| `shutdown` | Callbacks run when the plugin is disabled, before the structures are saved. |
| `loaded` | Callbacks run after the saved structures have loaded. |

## Hooks

`RenderHooks` and `VertexHooks` are interfaces where every method has an empty body. Each one has a `NONE` instance. The engine calls them at fixed points.

- `RenderHooks`: world creation, `prepare`, `player`, `housekeeping`, the structure life cycle (`removed`, `landed`, `voxelChanged`, `lid`, `rebuilt`, `restyled`), chunk loading, targets, quality, turning, build mode and previews, flashes, `forget`, `quit`, `tick`, `shutdown`.
- `VertexHooks`: world creation, config changes, `prepare`, `player`, `housekeeping`, `flags` (the player flags sent to the native step), carrier and seat queries, sitting and boarding, bed sleeping, `yaw`, `settle`, the structure life cycle, `join`, `forget`, `quit`, `tick`, `shutdown`.

`Api.rendering()` and `Api.collisions()` tell you whether the matching hook is something other than `NONE`.

## Rust crates

The Rust code is one Cargo workspace, with `Cargo.toml` and `Cargo.lock` at the root. All its crates write to the `target/` folder at the root.

| Crate | Folder | What it is |
|---|---|---|
| `parallaxmc-engine` | `ParallaxMCEngine/native/` | The physics engine: bodies, joints, terrain, the simulation, the command protocol, and the `pmc_*` functions in `src/api.rs`. It knows nothing about player collisions. At fixed points of each tick, it calls a `Layer` (`src/layer.rs`). Without a layer (`Plain`), it only tracks player positions, to wake nearby structures, and it ignores the commands from Vertex. |
| `rphys-engine` | `ParallaxMCEngine/native/standalone/` | The engine alone, without player collisions. Builds `librphys_engine.so`. |
| `parallaxmc-vertex` | `ParallaxMCVertex/native/` | The player collisions: boxes (`src/lego/`), transport by structures, pushing, the guard, and `src/carry.rs`, `src/support.rs`, `src/boxes.rs` and `src/rider.rs`. It implements the engine's `Layer`. Its tests are in `src/tests.rs`, and its simulation bench is in `src/lego/sim/`. |
| `rphys` | `ParallaxMC/native/` | The engine and the player collisions in one library, with a single copy of Rapier. Builds `librphys.so`. Its example is `examples/replay.rs`. |
| `parallaxmc` | `ParallaxMCAPI/rust/` | The Rust API crate for extensions. Its smoke test opens `target/release/librphys.so`. |

## Native library and threads

- There are two native libraries. `rphys` builds the full library, `librphys.so`, with the engine and the player collisions. `rphys-engine` builds `librphys_engine.so`, the engine alone. On Windows the files are `rphys.dll` and `rphys_engine.dll`. On macOS they are `librphys.dylib` and `librphys_engine.dylib`.
- The full library goes into `ParallaxMC.jar` and `ParallaxMC-Vertex.jar`. The engine-only library goes into `ParallaxMC-Engine.jar`, renamed `librphys`. The jars carry them as `natives/<os>-<arch>/<file>`, with the folders `linux-x86_64`, `linux-aarch64`, `windows-x86_64`, `macos-aarch64` and `macos-x86_64`.
- If `ParallaxMC-Vertex.jar` is installed, the engine loads the full library from that jar instead of its own. The log then says `native engine taken from ParallaxMC-Vertex, with player collisions`. Only one library is loaded in either case.
- At runtime the library is extracted to `plugins/ParallaxMC/natives/librphys-<hash>.so`. The hash is the first 12 hex digits of the SHA-256. Then it's loaded through the Java FFM API.
- `NativeLib.ABI` is 1. The loader calls `rp_abi()` and refuses any library that reports another value.
- The downcalls are `rp_world_new`, `rp_world_free`, `rp_step` and `rp_out`. Each world is one native `Engine` object. The exported `pmc_*` functions are the public C ABI, described in [api-native.md](api-native.md).
- Steps run on one daemon thread called `rphys-sim`. The main thread never calls native code during a step.
- Native code catches panics. A panic comes back as an error message. The world is marked failed and stops being simulated until the server restarts. The error goes to the log, and the operators are told which world stopped.

## Packets and NMS isolation

Code that depends on one Minecraft version lives in `nms` packages. That way an upgrade only starts in one place.

| Package | Contents |
|---|---|
| `engine.nms.Net` | Entity data accessors for displays, shulkers, item frames, interactions and text displays, read by reflection from the field names. Packet builders for spawning, moving, updating data, and removing. Reads the connection's "above ground" counter through a `VarHandle`. |
| `engine.nms.Frame`, `engine.nms.Meta` | Holders for the packet list and the entity data values. No version-specific code. |
| `engine.nms.Terrain` | Reads the chunk section palettes (the `data` field of `PalettedContainer`, and its `storage` and `palette` methods) to build the collision terrain. |
| `engine.nms.Ears` | Packet listener proxies, used by the construction yard. Reads the `position` and `blockPosition` fields of `Entity`, the connection fields of `ServerGamePacketListenerImpl`, and the `players` fields of `PlayerList` and `ServerLevel`. |
| `vertex.nms.Bunk` | Sleeping poses for players in beds: `Entity.DATA_POSE` and `LivingEntity.SLEEPING_POS_ID`. |
| `vertex.nms.NoPush` | Team packets that turn off player collisions. |
| `vertex.nms.ShipSpace` | Block collision queries for deck mode. |
| `vertex.nms.View` | Turns a player's view by sending a rotation packet. |

Stable data types like `BlockState`, `BlockPos` and `Direction` get used directly all over the code. Some files outside the `nms` packages also use server classes directly. `Engine` refers to `ServerPlayer`, and `Structure` uses `BlockState`, for example. When one of those breaks in an upgrade, fix it together with the `nms` code.

## Upgrading to a new Minecraft version

1. Put the new Paper or Purpur server jar at `test/server/server.jar`, or point `SERVER` at another bundle. Check that `META-INF/versions.list` shows the new version.
2. Build with `./build.sh`. The native library doesn't depend on Minecraft, so `SKIP_NATIVE=1` is enough if only Java code changed.
3. Fix the compile errors in the `nms` packages first, then in the files that use server classes directly.
4. Check the reflection targets in the table above. In `Net`, a missing accessor throws an `IllegalStateException` that names it, when the class is initialised. In `Terrain` and `Ears`, a missing field isn't reported at startup, so check those by hand. Verify each name against the new server code:
   - `Net`: the `DATA_*` fields of `Entity`, `Display`, `Display.BlockDisplay`, `Display.ItemDisplay`, `Shulker`, `ItemFrame`, `Interaction` and `Display.TextDisplay`, and the `aboveGroundTickCount` field of `ServerGamePacketListenerImpl`.
   - `Terrain`: `PalettedContainer.data`, and the `storage` and `palette` methods of its data class. A missing field makes the lookup return null.
   - `Bunk`: `DATA_POSE` and `SLEEPING_POS_ID`.
   - `Ears`: `Entity.position`, `Entity.blockPosition`, the non-static fields of `ServerGamePacketListenerImpl`, `PlayerList.players` and `ServerLevel.players`.
5. Check the packet builders in `Net` and `Frame` against the new protocol: spawn, teleport, data and remove packets, and the rotation packet `View` uses.
6. Start a test server, look for the `native engine loaded` line, then run `/parallax selftest`, `/parallax stats`, and the scripts in `test/bots/`, for example `bench.js`.
7. Check the deck and the beds by hand. They depend on player movement and sleeping packets.
