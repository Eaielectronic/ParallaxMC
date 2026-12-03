# Java API

The Java API lets other plugins read and drive structures. They can also add sub-commands and menu entries, and react to assembly and tick events. The API lives in `ParallaxMCAPI`, and ships as `dist/parallaxmc-api.jar`. The implementation is in the core plugin. So the API classes only exist at runtime when ParallaxMC is installed.

## Setup

Compile against the API jar and your server's Paper API. Don't shade the API jar into your plugin.

```
javac -cp dist/parallaxmc-api.jar:<paper-api>.jar -d out src/...
```

In your `plugin.yml`, depend on ParallaxMC, so it loads first:

```yaml
name: MyExtension
main: com.example.MyExtension
version: '1.0.0'
api-version: '1.21'
depend: [ParallaxMC]
```

Get the API object in `onEnable`:

```java
ParallaxAPI api = ParallaxMC.api();
```

- `ParallaxMC.api()`: returns the API. Throws `IllegalStateException` if ParallaxMC isn't enabled.
- `ParallaxMC.available()`: `true` when the API is there.
- `ParallaxMC.API_VERSION`: the constant `1`.
- `ParallaxMC.provide(...)`: used by the core plugin itself. Don't call it.

## Threading

- Call every API method from the main server thread. That includes listeners and `StructureBehavior.tick`.
- `TickListener` callbacks run on the main thread, at the phases listed below. `StructureBehavior.tick` runs on the main thread after `AFTER_PHYSICS`.
- The physics step runs on a separate thread between ticks. Don't read native state outside the `BEFORE_PHYSICS` and `AFTER_PHYSICS` listeners (see [api-native.md](api-native.md)).
- If a `TickListener` throws, the exception gets logged. The other listeners keep running.
- A `PhysicsStructure` is a handle. It follows the structure when the structure gets rebuilt, for example after a block is broken or added. So `id()` can change after a split. Keep the handle, not the id. Once the structure is removed, `exists()` returns `false`, and you shouldn't rely on the other methods.

## Types

- `ParallaxAPI` (interface): the entry point, from `ParallaxMC.api()`.
- `PhysicsStructure` (interface): a structure, its state, motion, blocks, forces and data.
- `BodyType` (enum): `DYNAMIC`, `KINEMATIC`, `FIXED`.
- `BodyState` (enum): `ACTIVE`, `SLEEPING`, `FROZEN`, `SLOW`, `WAITING`.
- `TickPhase` (enum): `BEFORE_PHYSICS`, `AFTER_PHYSICS`, `AFTER_RENDER`.
- `TickListener` (interface): `void tick(World world, int tick)`.
- `Subscription` (interface): `void cancel()`, which removes a tick listener.
- `StructureBehavior` (interface): `void tick(PhysicsStructure, int)`, and an optional `describe()`.
- `SubCommand` (interface): `boolean run(CommandSender, Player, String[] args)`, and an optional `complete(...)`.
- `RayHit` (record): `structure()`, `blockIndex()`, `position()` (the world `Location` of the hit point), `normal()` (the face normal in world space), `distance()`.
- `event.StructureAssembledEvent`: a structure was created by assembly.
- `event.StructureRemovedEvent`: a structure was removed.
- `event.AssembleRequestEvent` (cancellable): a player asked to assemble blocks.

## ParallaxAPI

- `apiVersion()` returns `int`: the API version, `1`.
- `version()` returns `String`: the version of the ParallaxMC plugin.
- `rendering()` returns `boolean`: `true` when a render module is active.
- `collisions()` returns `boolean`: `true` when a collision module is active.
- `structures()` returns `Collection<PhysicsStructure>`: all structures, in all worlds.
- `structures(World)` returns `Collection<PhysicsStructure>`: the structures of one world. Empty if there are none.
- `structure(int id)` returns `Optional<PhysicsStructure>`: the structure with that number.
- `nearest(Location, double maxDistance)` returns `Optional<PhysicsStructure>`: the structure nearest the location. The distance is measured from its centre minus its radius. The structure has to be within the distance and in the same world.
- `standingOn(Player)` returns `Optional<PhysicsStructure>`: the structure the player is standing on, if any.
- `raycast(Location origin, Vector direction, double maxDistance)` returns `Optional<RayHit>`: the first structure block the ray hits, in the origin's world. Structures that aren't `ready()` get skipped.
- `look(Player, double maxDistance)` returns `Optional<RayHit>`: a `raycast` from the player's eyes, along their view.
- `assemble(List<Block>, BodyType)` returns `PhysicsStructure`: turns the blocks into a structure, the way `/parallax assemble` does. Throws `IllegalArgumentException` when the list is empty or the blocks can't be assembled. No `AssembleRequestEvent` is fired, and the structure event has a `null` player.
- `command(SubCommand, String helpLine, String name, String... aliases)` returns `void`: adds a sub-command to `/parallax`. `args[0]` is the sub-command name as typed, so the arguments start at index 1. The sender needs `parallaxmc.admin`, which the main command checks first. The help line shows up when `/parallax` runs with no arguments.
- `menuCategory(String id, String label, Material icon)` returns `void`: adds a category to the catalogue home page. Use your own id.
- `menuEntry(String category, Supplier<ItemStack>, Consumer<Player>)` returns `void`: adds an entry to a category. The click action gets the player.
- `onTick(TickPhase, TickListener)` returns `Subscription`: registers a tick listener for a phase.
- `nativeWorld(World)` returns `long`: the address of the native world for that Bukkit world, or `0`.
- `nativeLibrary()` returns `Path`: the path of the extracted native library file.
- `nativeApiVersion()` returns `int`: the C ABI version, `1`.

## PhysicsStructure

- `id()` returns `int`: the structure number, as in `/parallax list`.
- `name()` returns `String`: the shape name, or `assembled`.
- `world()` returns `World`: the structure's world.
- `type()` returns `BodyType`: `DYNAMIC`, `KINEMATIC` or `FIXED`.
- `state()` returns `BodyState`: the simulation state.
- `exists()` returns `boolean`: `false` once the structure is removed.
- `ready()` returns `boolean`: `true` once the physics engine has reported the pose. A structure created or rebuilt this tick isn't ready until the next tick. Raycasts and `disassemble` need a ready structure.
- `position()` returns `Vector`: the world position of the centre of mass.
- `rotation()` returns `Quaternionf`: the orientation, as a copy.
- `velocity()` returns `Vector`: the linear velocity, in blocks per second.
- `angularVelocity()` returns `Vector`: the angular velocity, in radians per second.
- `mass()` returns `double`: the mass, in kilograms.
- `radius()` returns `double`: the bounding radius, in blocks.
- `blockCount()` returns `int`: the number of blocks in the structure.
- `block(int index)` returns `BlockData`: the block of one voxel.
- `localPosition(int index)` returns `Vector`: the grid position of one voxel, in the structure's own coordinates.
- `toWorld(Vector local)` returns `Location`: converts a point in grid coordinates to a world location.
- `setVelocity(Vector linear, Vector angular)` returns `void`: sets the velocity. Applied on the next step.
- `applyImpulse(Vector impulse, Location at)` returns `void`: applies an impulse at a world point. Applied on the next step.
- `applyForce(Vector force, Vector torque)` returns `void`: sets a force and a torque. They're stored on the body and applied at every step until you set them again. Set both to zero to stop.
- `teleport(Location centre, Quaternionf rotation)` returns `void`: moves the structure. The rotation gets normalised.
- `setBehavior(StructureBehavior)` returns `void`: replaces the behaviour, or removes it when you pass `null`. The behaviour's `tick` runs every simulation tick.
- `behavior()` returns `String`: the `describe()` text of the current behaviour, or `null`.
- `data()` returns `Map<String, String>`: a mutable map that gets saved with the structure in `structures.yml`. It's kept when blocks are broken or added.
- `isSeat(int index)` returns `boolean`: `true` when that block is a seat (stairs, slabs and other seat blocks).
- `seatCount()` returns `int`: the number of seat blocks.
- `seat(Player, boolean pilot)` returns `boolean`: seats the player on the nearest free seat, or on the deck if there isn't one, as pilot or passenger. Returns `false` when no collision module is installed, or the player is already seated.
- `breakBlock(int index, boolean drops)` returns `List<PhysicsStructure>`: breaks one block, with sound and particles. Drops the item when `drops` is `true`. The structure gets rebuilt and may split. The list holds the pieces that came out. This handle stays valid for the largest piece. The list is empty when nothing is left.
- `disassemble(boolean force)` returns `int`: puts the structure back as real blocks, snapped to the nearest quarter turn, and removes it. Without `force`, a structure tilted more than 12° is refused. Returns the number of blocks placed, or `-1` when it's refused or not ready.
- `remove()` returns `void`: removes the structure and fires `StructureRemovedEvent`.

Behaviours aren't saved. Only the built-in shuttle and spin behaviours come back after a restart. A custom behaviour has to be set again after a restart, for example from a listener. Use `data()` to remember that it should be set, the way the hover example does.

## Events

- `AssembleRequestEvent`: fired before a player's assembly creates a structure. Cancel it to refuse the assembly. It isn't fired for API assembly. Methods: `player()`, `blocks()`, `isCancelled()`, `setCancelled(boolean)`.
- `StructureAssembledEvent`: fired after each structure piece is created. One assembly can create several pieces. The player is `null` for API assembly. Methods: `structure()`, `player()`.
- `StructureRemovedEvent`: fired when a structure is removed, by any path: `/parallax remove`, `clear`, `disassemble`, or `remove()`. Method: `structure()`.

## Versioning

`ParallaxMC.API_VERSION` and `apiVersion()` are both `1`. Within 1.x, the project doesn't make breaking changes to these types. Methods don't get removed, and their meaning doesn't change, but new methods can show up. The plugin version (`version()`) changes on its own.

## Example: the hover extension

`extensions/hover` is a complete extension that only uses the public API. It adds `/parallax hover [id]`, which makes a structure hover at its current height. It adds `/parallax apitest`, a self-test that assembles a small platform, raycasts onto it, breaks a block and disassembles it. It also adds a menu category with an entry for the hover command. And it counts assemblies.

The `plugin.yml`:

```yaml
name: ParallaxMC-Hover-Example
main: com.example.hover.HoverPlugin
version: '1.0.0'
api-version: '1.21'
description: Minimal ParallaxMC extension built only on parallaxmc-api
depend: [ParallaxMC]
```

The source is in `extensions/hover/src/com/example/hover/HoverPlugin.java`:

```java
package com.example.hover;

import com.parallaxmc.api.BodyType;
import com.parallaxmc.api.ParallaxAPI;
import com.parallaxmc.api.ParallaxMC;
import com.parallaxmc.api.PhysicsStructure;
import com.parallaxmc.api.RayHit;
import com.parallaxmc.api.StructureBehavior;
import com.parallaxmc.api.TickPhase;
import com.parallaxmc.api.event.StructureAssembledEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

public final class HoverPlugin extends JavaPlugin implements Listener {
    private long assembled;

    @Override
    public void onEnable() {
        ParallaxAPI api = ParallaxMC.api();
        api.command((sender, player, args) -> {
            Optional<PhysicsStructure> target = args.length > 1
                ? api.structure(Integer.parseInt(args[1]))
                : player == null ? Optional.empty() : api.nearest(player.getLocation(), 16);
            if (target.isEmpty()) {
                sender.sendMessage("No structure found.");
                return true;
            }
            PhysicsStructure s = target.get();
            double height = s.position().getY();
            s.setBehavior(new Hover(height));
            s.data().put("hover", Double.toString(height));
            sender.sendMessage("Structure #" + s.id() + " now hovers.");
            return true;
        }, "&e/parallax hover [id] &7- example extension: make a structure hover", "hover");
        api.command((sender, player, args) -> {
            selfTest(api, sender);
            return true;
        }, "&e/parallax apitest &7- example extension: run the API self-test", "apitest");
        api.menuCategory("hover", "Hover example", Material.FEATHER);
        api.menuEntry("hover", () -> new ItemStack(Material.FEATHER), p -> p.performCommand("parallax hover"));
        api.onTick(TickPhase.AFTER_PHYSICS, (world, tick) -> {
            if (tick % 200 == 0) {
                for (PhysicsStructure s : api.structures(world)) {
                    String height = s.data().get("hover");
                    if (height != null && s.exists() && !"hover".equals(s.behavior())) {
                        s.setBehavior(new Hover(Double.parseDouble(height)));
                    }
                }
            }
        });
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("Hover example ready, ParallaxMC API " + api.apiVersion() + " (" + api.version() + ")");
    }

    private void selfTest(ParallaxAPI api, org.bukkit.command.CommandSender sender) {
        World w = getServer().getWorlds().get(0);
        Location base = w.getSpawnLocation().clone().add(0, 60, 0);
        int x0 = base.getBlockX();
        int y0 = base.getBlockY();
        int z0 = base.getBlockZ();
        List<Block> blocks = new ArrayList<>();
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                Block b = w.getBlockAt(x0 + x, y0, z0 + z);
                b.setType(Material.STONE, false);
                blocks.add(b);
            }
        }
        PhysicsStructure s = api.assemble(blocks, BodyType.KINEMATIC);
        StringBuilder out = new StringBuilder("API self-test: assembled #" + s.id() + " (" + s.blockCount() + " blocks)");
        s.data().put("selftest", "yes");
        getServer().getScheduler().runTaskLater(this, () -> sender.sendMessage(probe(api, s, w, x0, y0, z0, blocks, out)), 5L);
    }

    private String probe(ParallaxAPI api, PhysicsStructure s, World w, int x0, int y0, int z0, List<Block> blocks, StringBuilder out) {
        Location eye = new Location(w, x0 + 1.5, y0 + 6, z0 + 1.5);
        Optional<RayHit> hit = api.raycast(eye, new Vector(0, -1, 0), 20);
        if (hit.isEmpty() || !hit.get().structure().equals(s)) {
            s.remove();
            return out.append(", raycast FAILED").toString();
        }
        RayHit h = hit.get();
        out.append(String.format(", ray hit block %d at %.2f normal (%.0f %.0f %.0f)", h.blockIndex(), h.distance(), h.normal().getX(), h.normal().getY(), h.normal().getZ()));
        List<PhysicsStructure> pieces = s.breakBlock(h.blockIndex(), false);
        out.append(", break -> " + pieces.size() + " piece(s), " + (s.exists() ? s.blockCount() : 0) + " blocks, data kept " + "yes".equals(s.data().get("selftest")));
        out.append(", seats " + s.seatCount() + ", ready " + s.ready());
        getServer().getScheduler().runTaskLater(this, () -> {
            int placed = s.disassemble(true);
            out.append(", disassembled " + placed + " blocks, exists " + s.exists());
            for (Block b : blocks) {
                b.setType(Material.AIR, false);
            }
            getLogger().info(out.toString());
        }, 5L);
        return "API self-test running";
    }

    @EventHandler
    public void onAssembled(StructureAssembledEvent e) {
        assembled++;
        if (e.player() != null) {
            e.player().sendMessage("Hover example: structure #" + e.structure().id() + " assembled (" + e.structure().blockCount() + " blocks, " + assembled + " this session).");
        }
    }

    private static final class Hover implements StructureBehavior {
        private final double height;

        Hover(double height) {
            this.height = height;
        }

        @Override
        public void tick(PhysicsStructure s, int tick) {
            double target = height + Math.sin(tick * 0.05) * 0.5;
            double dy = target - s.position().getY();
            Vector v = s.velocity();
            double lift = s.mass() * (9.81 * 2 + dy * 8 - v.getY() * 4);
            s.applyForce(new Vector(-v.getX() * s.mass(), lift, -v.getZ() * s.mass()), new Vector(0, 0, 0));
        }

        @Override
        public String describe() {
            return "hover";
        }
    }
}
```

Step by step, here's what it does:

1. Entry point. `ParallaxMC.api()` gets the API. The example doesn't need any core classes.
2. Command. `api.command(...)` registers `hover` with its help line. The handler gets `args[0] == "hover"`. With an id, it uses `structure(id)`. Otherwise a player gets the nearest structure within 16 blocks, and the console gets nothing. Then it sets a `Hover` behaviour and writes the target height into the structure's data (`hover=<height>`), which goes into `structures.yml`.
3. Menu. `menuCategory` adds a "Hover example" category to the catalogue home page. `menuEntry` adds a feather that runs `/parallax hover` as the player. The menu action needs the admin permission, same as the command.
4. Re-attaching after a restart. Behaviours aren't saved. So a tick listener runs after the `AFTER_PHYSICS` phase every 200 ticks. For each structure whose data holds a `hover` height, and whose `behavior()` isn't already `hover`, it sets a new `Hover` behaviour at the saved height. After a restart, hovering structures start hovering again within 200 ticks, at their old height.
5. Self-test. `apitest` assembles a 3×3 stone platform 60 blocks above spawn, as a kinematic body. It waits a few ticks until the structure is `ready()`, raycasts straight down onto it, and breaks the block it hit. Then it checks that `data()` survived the rebuild, disassembles the structure, and clears the blocks. The result goes to the server log.
6. Assembly count. `StructureAssembledEvent` adds one to a counter, and if a player made the assembly, it tells them. Because the example checks `e.player() != null`, structures made through the API stay quiet.
7. Hover behaviour. On every simulation tick, `tick` works out a target height that wobbles by half a block around the height the structure was made at. Then it applies a lift force from a simple proportional-derivative rule. The lift is `mass * (2 g + 8 * height error - 4 * vertical velocity)`, with `g` = 9.81. Horizontal velocity gets damped with a force of `-v * mass`. `applyForce` stores the force, and it's applied at every step.

Build and install:

```
javac -cp dist/parallaxmc-api.jar:<paper-api>.jar -d build/hover src/com/example/hover/HoverPlugin.java
```

Package the classes and `plugin.yml` into a jar, and put it in `plugins/` next to ParallaxMC. The build script makes the same jar as `dist/extensions/ParallaxMC-Hover-Example.jar` (see [building.md](building.md)).

The help line you pass to `command` gets looked up as a language key first. If it isn't a key, it's printed as it is, with `&` colour codes translated.
