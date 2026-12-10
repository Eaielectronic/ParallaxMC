# Installation

This page is about the jars and how to combine them. Settings are in [configuration.md](configuration.md).

## What you need

- Paper or Purpur for Minecraft 26.1, 26.2 or 26.3. Each release has one set of jars per Minecraft version: take the one whose name ends with your server version, for example `ParallaxMC-1.0.3-mc26.2.jar` for a 26.2 server. A jar built for another version doesn't work.
- Java 25. The plugin is compiled with `--release 25` and uses the Java FFM API.
- Linux (x86_64 and ARM64, glibc 2.17 or newer), Windows (x86_64), or macOS (Apple Silicon and Intel). The jars with a native library (`ParallaxMC.jar`, `ParallaxMC-Engine.jar` and `ParallaxMC-Vertex.jar`) carry one per platform: `natives/linux-x86_64/librphys.so`, `natives/linux-aarch64/librphys.so`, `natives/windows-x86_64/rphys.dll`, `natives/macos-aarch64/librphys.dylib` and `natives/macos-x86_64/librphys.dylib`. The plugin extracts the one that matches your server. `ParallaxMC-Render.jar` has no native library.
- A `plugins/` folder the server can write to. The native library is extracted to `plugins/ParallaxMC/natives/` on startup.
- In `config/paper-global.yml`, the three keys `block-updates.disable-tripwire-updates`, `block-updates.disable-noteblock-updates` and `block-updates.disable-chorus-plant-updates` must all be `false`. If one of them is `true`, those blocks stop updating everywhere. Tripwire strings stop connecting to hooks, and traps stop working, both in the world and on structures. ParallaxMC logs a warning at startup that names the key. Set it back to `false` and restart.

The test server starts with this JVM option. Add your own memory flags (`-Xms`, `-Xmx`) as usual:

```
java --enable-native-access=ALL-UNNAMED -jar server.jar nogui
```

## Installing the all-in-one jar

1. Stop the server.
2. Copy `ParallaxMC.jar` into `plugins/`. In a release, its file name carries the plugin version and the Minecraft version, for example `ParallaxMC-1.0.3-mc26.3.jar`. Take the one for your server version. The same goes for the other jars below.
3. Start the server.

If it worked, the console shows this:

```
[ParallaxMC] native engine loaded: librphys-<hash>.so (ABI 1)
```

On Windows the file is `rphys-<hash>.dll`, and on macOS it is `librphys-<hash>.dylib`.

## Installing the separate jars

The plugin can also be split into up to three jars. `ParallaxMC-Engine.jar` is the engine, and it is always needed. The other two are optional:

- `ParallaxMC-Render.jar`: draws the structures.
- `ParallaxMC-Vertex.jar`: player collisions on structures. Without it, players don't collide with structures.

The combinations are: Engine alone, Engine with Render, Engine with Vertex, or all three. All three together work like `ParallaxMC.jar`.

1. Stop the server.
2. Copy `ParallaxMC-Engine.jar` into `plugins/`, and copy the other jars you want next to it.
3. Start the server.

With `ParallaxMC-Vertex.jar` installed, the console shows this, before the usual line:

```
[ParallaxMC] native engine taken from ParallaxMC-Vertex, with player collisions
[ParallaxMC] native engine loaded: librphys-<hash>.so (ABI 1)
```

Don't put `ParallaxMC.jar` in `plugins/` together with the separate jars. The engine jar has the same plugin name, `ParallaxMC`, so Paper refuses the duplicate. Render and Vertex also turn themselves off, with a message, when they see that `ParallaxMC.jar` already provides their part.

## Data folder

Everything lives in `plugins/ParallaxMC/`.

- `config.yml`: the settings, see [configuration.md](configuration.md). It is created from the jar on the first start.
- `structures.yml`: the saved structures. `/parallax save` writes it, and so does disabling the plugin. It is read at startup.
- `structures.yml.bak`: the previous `structures.yml`, kept at every save. To roll back, stop the server and rename it to `structures.yml`.
- `glue.yml`: super glue regions.
- `models/`: display model definitions. The `*.yml` files load at startup and with `/parallax model reload`. The `*.txt` files are raw `/summon` exports, used by `/parallax model import`. `example.yml` is written on the first start.
- `lang/`: optional language overrides, see [Language](#language).
- `natives/`: the extracted native library for your platform. Old copies are deleted on their own. On Windows, a copy that is still in use is deleted on a later start.
- `traces/`: per-player CSV traces, the flag log, and the diagnostic logs.
- `construction.txt`: the players who have build mode on (`/parallax build`).
- `diag.on`: a flag file. While it exists, diagnostic logging is on.
- `.migrated`: a marker written by the migration described below.

The engine also keeps some machine state here (relay and shadow files). The plugin manages those itself.

## Worlds and world managers

ParallaxMC works with plugins that load and unload worlds, such as Multiverse or minigame plugins.

- A structure keeps its world. If that world isn't loaded when the server starts, for example because a world manager loads it later, the structure is kept aside. It comes back as soon as the world loads, with the blocks and containers it had. It also stays in `structures.yml` in the meantime, so saves don't lose it.
- When a world unloads, its structures are saved, then removed from the engine, and the native physics world is freed. They come back when the world loads again.
- Blocks the plugin placed in a world that wasn't loaded at startup (shadows, lights, relays) get cleaned up when that world loads.

### Yard worlds

Living blocks run in hidden yard worlds (see [gameplay.md](gameplay.md#living-blocks-in-the-nether-and-the-end)): `rustengine_chantier`, plus `rustengine_chantier_nether` and `rustengine_chantier_end` for structures in the Nether and the End. The Nether and End yards are only created or loaded when a structure needs them.

- They use an empty generator, with no mob spawning, no weather and no daylight cycle.
- Don't add them to a world manager. If a world manager loads one of them without the ParallaxMC generator, the plugin logs a warning. If you must declare one, give it the generator `ParallaxMC`.
- Unloading the main yard, or a Nether or End yard that still holds structures, is refused while the plugin runs.
- Map renderers (Dynmap, BlueMap, squaremap and the like) have nothing useful to show there. Exclude these worlds from them to save CPU.

## Migrating from RustEngine

Older builds were called RustEngine and used `plugins/RustEngine/`. On startup, ParallaxMC copies that folder into `plugins/ParallaxMC/`, but only if all three of these are true:

- `plugins/ParallaxMC/structures.yml` doesn't exist,
- `plugins/ParallaxMC/.migrated` doesn't exist,
- `plugins/RustEngine/` exists.

The copy never overwrites a file that is already there, and it skips `natives/` and `traces/`. The `.migrated` marker keeps the copy from running twice. The old folder stays where it is. Delete it once you've checked that everything came over.

Config keys with French names are renamed on startup (see [configuration.md](configuration.md#legacy-key-names)). The old `/re`, `/pmc` and `/rustengine` commands still work. They are aliases of `/parallax`.

Remove the old RustEngine jar from `plugins/`. ParallaxMC doesn't read it.

## Language

- Each player sees ParallaxMC in the language of their Minecraft client. English and French are bundled. Any other language falls back to English. A player can pick another one with `/parallax lang <auto|en|fr>`, or with the Language button in the menu. `auto` goes back to the client's language. The choice is saved on the player.
- The `language` key in `config.yml` sets the language of the console. It's also the language for everyone when `language-per-player` is `false`. The default is `en`.
- A key that is missing from a language file falls back to English.
- To change texts or add a language, create `plugins/ParallaxMC/lang/<locale>.yml`, for example `fr.yml` or `de.yml`. It's a flat list of `key: "text"` lines. The keys are the ones in the English files inside the jar (`lang/<module>/en.yml`), like `menu.title`. Only string values are read. `&` colour codes work, and placeholders like `{0}` and `{1}` must stay as they are. A new file adds its language to the choices of `/parallax lang`.

```yaml
# plugins/ParallaxMC/lang/fr.yml
menu.title: "Catalogue"
```

Language files are read at startup, so restart after you edit them. If a file can't be read, you get a `Language file ... unreadable` warning, and the other texts still load.

## Updating

1. Stop the server.
2. Replace `ParallaxMC.jar` with the new version. With the separate jars, replace each one you installed. Use one version for all of them.
3. Start the server. Leave `plugins/ParallaxMC/` where it is.

Structures come back from `structures.yml`. The plugin also saves them when it is disabled, and `/parallax save` saves them whenever you ask.

An update doesn't rewrite your config file. New keys are read from the defaults in the new jar, but they don't get written into your `config.yml`. After an update, compare your file with [configuration.md](configuration.md) if you want to see the new keys.

## Uninstalling

1. Stop the server.
2. Remove the ParallaxMC jars from `plugins/`: `ParallaxMC.jar`, or any of `ParallaxMC-Engine.jar`, `ParallaxMC-Render.jar` and `ParallaxMC-Vertex.jar`.
3. If you want, delete `plugins/ParallaxMC/`. That also deletes the saved structures, models and traces.

ParallaxMC only writes inside its own data folder.

## Troubleshooting

| Symptom | Cause | What to do |
|---|---|---|
| `native engine loading failed, plugin disabled`, with an I/O error while extracting | `plugins/ParallaxMC/natives/` can't be created or written to. That's usually file permissions or a full disk. The library is written there when the file is missing or has a different size. Its name holds a hash of its content. | Check that the server user can write to `plugins/ParallaxMC/`, and that the disk has room. |
| `native engine loading failed, plugin disabled`, with `native library missing from jar: natives/<os>-<arch>/...` | The jar has no native library for this OS and processor, or the jar is damaged. Supported: Linux (x86_64 and ARM64, glibc 2.17 or newer), Windows (x86_64), macOS (Apple Silicon and Intel). | Use a supported platform, and download the jar again. |
| `native engine loading failed, plugin disabled`, with `native ABI N, expected 1` | The native library in the jar reports a different ABI version than this plugin expects. This happens when the native library and the Java classes come from different builds. | Use one consistent set of jars. |
| `native engine stopped for <world>: <error>` in the log, and a message to the operators | The native step failed for that world, so the world stops being simulated. | There's no automatic recovery in this version. Restart the server and report the error, which includes the native stage. |
| Java warnings about native access in the log | `--enable-native-access` isn't set. | Add `--enable-native-access=ALL-UNNAMED` to the JVM options. |
| Structures don't show up for a player | The structure is beyond `render.view-distance`, or no render module is installed. | Check the installed modules, run `/parallax list` to confirm the structure exists, and see [performance.md](performance.md). |

For strange behaviour, run `/parallax stats` to see what the simulation costs. As a player, `/parallax selftest` drops a test cube and tells you whether the native library answers.
