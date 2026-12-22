# Building

`build.sh`, at the root of the repo, builds everything. It compiles the native libraries with Cargo, compiles the Java modules with `javac`, and packs the jars into `dist/`.

## What you need

- JDK 25 (`javac` and `jar`). The Java modules are compiled with `--release 25`.
- A Rust toolchain with `cargo`. It builds the native libraries (crates `rphys` and `rphys-engine`) and the Rust API crate. The crates use edition 2024.
- `unzip`, `awk` and `bash`. The script reads the classpath from the server bundle with them.
- A Paper or Purpur server bundle, for the classpath.

By default the script reads the server bundle from `test/server`. You can point it somewhere else with the `SERVER` variable. The folder needs a `server.jar`, and it must have been started at least once, because the script uses the `versions/` and `libraries/` folders that the bundle extracts on the first start. The project's `test/server` is set up that way, with Purpur 26.3.

## Repo layout for the build

The Rust crates form one Cargo workspace, with `Cargo.toml` and `Cargo.lock` at the root. They all write to the same `target/` folder, at the root. The Java code is split into five folders: `ParallaxMCAPI/`, `ParallaxMCEngine/`, `ParallaxMCRender/`, `ParallaxMCVertex/` and `ParallaxMC/`. See [architecture.md](architecture.md#rust-crates) for what each crate does.

## Build

From the repo root:

```
./build.sh
```

Here's what the script does, in order:

1. Builds both native libraries with `cargo build --release -p rphys -p rphys-engine` at the root. The results are `target/release/librphys.so` (crate `rphys`, from `ParallaxMC/native/`) and `target/release/librphys_engine.so` (crate `rphys-engine`, from `ParallaxMCEngine/native/standalone/`). `SKIP_NATIVE=1` skips this step.
2. Deletes `build/out`, then compiles each part in order with `javac --release 25`: `ParallaxMCAPI`, then `ParallaxMCEngine`, then `ParallaxMCRender` and `ParallaxMCVertex`, then the `ParallaxMC` folder with the plugin class.
3. Packs the four plugin jars into `dist/`. Each jar gets the `resources/` folders of its parts (language files, and `config.yml` from `ParallaxMCEngine/resources/`).
   - `ParallaxMC.jar`: every part, and the full library `librphys`. Its `plugin.yml` is made from `ParallaxMC/plugin.yml`.
   - `ParallaxMC-Engine.jar`: the engine only, with no player collisions. It holds `librphys_engine`, renamed to `librphys` inside `natives/`. Its plugin name is `ParallaxMC`, and its main class is `com.parallaxmc.engine.EnginePlugin`. Its `plugin.yml` is generated from `ParallaxMC/plugin.yml`, and only the `main` and `description` lines change.
   - `ParallaxMC-Render.jar`: the render part, with `ParallaxMCRender/plugin.yml`. No native library.
   - `ParallaxMC-Vertex.jar`: the player collisions part, with `ParallaxMCVertex/plugin.yml`. It holds the full library `librphys`.
4. Packs the API jar, `dist/parallaxmc-api.jar`, from the `com.parallaxmc.api` classes only.
5. For each folder in `extensions/`, compiles its sources and packs its jar. Each folder with a `plugin.yml` is an extension. If the folder has a `native/` crate, that crate is built too, and its library goes into the jar. An empty file named `private` in the folder marks a private extension: it is built against the whole plugin and goes to `dist/private/`. Public extensions are built against the API jar and go to `dist/extensions/`.
6. Deletes `build/out`, and prints the size of each jar.

### Outputs

- `dist/ParallaxMC.jar`: the plugin, all in one. Engine, rendering, player collisions. Install it alone.
- `dist/ParallaxMC-Engine.jar`: the engine alone, without player collisions.
- `dist/ParallaxMC-Render.jar`: the rendering part. Needs `ParallaxMC-Engine.jar` or `ParallaxMC.jar`.
- `dist/ParallaxMC-Vertex.jar`: the player collisions part. It carries the full library, and needs `ParallaxMC-Engine.jar` or `ParallaxMC.jar`.
- `dist/parallaxmc-api.jar`: the compile-time API for extensions.
- `dist/extensions/*.jar`: the public extensions, for example `ParallaxMC-Hover-Example.jar`.
- `dist/private/`: anything that isn't part of the distribution. Don't publish it.

Git ignores `dist/`.

### Version and channel

The version lives in `release.properties`, at the root of the repo:

```
version=1.0.0
channel=release
build=1
minecraft=26.3
minecraft-compat=26.1.2,26.2
```

`channel` is `alpha`, `beta`, `rc` or `release`. For a release, the full version in `plugin.yml` is just `version`. For any other channel it's `version-channel.build`, for example `1.1.0-beta.2`. `minecraft` is the main Purpur version, and `minecraft-compat` lists the older ones the plugin also supports. The release workflow builds one set of jars per version. `tools/version.sh` prints the full version. `tools/version.sh channel`, `tools/version.sh minecraft` and `tools/version.sh targets` (all the Minecraft versions) print the other fields.

### Several Minecraft versions

The plugin uses server internals, and their exact method signatures change between Minecraft versions. So each Minecraft version gets its own jars, compiled against that version's server: the same source, a different classpath. The few places where the internals really differ live in `ParallaxMCEngine/src/com/parallaxmc/engine/nms/compat/`. The `*Modern.java` classes there use the 26.3 internals. `build.sh` checks the server bundle, and leaves those classes out when the server doesn't have them (26.1 and 26.2). The other classes in `compat/` pick the right way at startup, so the rest of the code doesn't depend on the version. To build for another version, point `SERVER` at a bundle of that version. Before a release, run `tools/compat.sh` (after `build.sh`): it compiles the current tree against every version of `minecraft-compat`, in the ignored `ci/` folder.

### Options

- `SKIP_NATIVE=1`: skips the `cargo build` step. Use it when only Java code changed. The script still packs the native libraries, so `target/release/librphys.so` and `target/release/librphys_engine.so` (or their Windows and macOS names) must already exist, or the script stops with an error.
- `SERVER=<dir>`: uses another server bundle for the classpath. The default is `test/server`.
- `SKIP_CREATE=1`: skips the private extension: its native library, its classes and its jar.
- `NATIVES_DIR=<dir>`: packs the native libraries found in `<dir>/<os>-<arch>/` instead of the local Linux build. Each folder must hold both libraries: the full one (`librphys.so`, `rphys.dll` or `librphys.dylib`) and the engine-only one (`librphys_engine.so`, `rphys_engine.dll` or `librphys_engine.dylib`). The full one goes into `ParallaxMC.jar` and `ParallaxMC-Vertex.jar`, and the engine-only one goes into `ParallaxMC-Engine.jar`. Folder names: `linux-x86_64`, `linux-aarch64`, `windows-x86_64`, `macos-aarch64`, `macos-x86_64`.

To build only the Java side, against another bundle:

```
SKIP_NATIVE=1 SERVER=/opt/purpur ./build.sh
```

## Releases on GitHub

The workflow `.github/workflows/release.yml` publishes a release every time `release.properties` changes on `main`. You can also start it by hand from the Actions tab. To publish a new version, edit `release.properties` (for example `version=1.1.0`, `channel=beta`, `build=1`), then commit and push.

The workflow does this:

1. Reads the full version. If the tag `v<version>` already exists, it stops. A version is published once.
2. Builds both native libraries for five targets. Linux x86_64 and ARM64 are built for glibc 2.17 and newer. macOS Apple Silicon and macOS Intel. All of those are cross-compiled on Linux with `cargo zigbuild`. Windows x86_64 (MSVC) is built on a Windows runner. On Linux x86_64, the workflow runs `cargo test --release --locked` at the root. The Rust API crate is built on Linux and Windows.
3. For each version in `tools/version.sh targets`, downloads Purpur, extracts its classes, and runs `./build.sh` with `NATIVES_DIR` (both libraries for all five targets) and `SKIP_CREATE=1`.
4. For each version, checks that `ParallaxMC.jar`, `ParallaxMC-Engine.jar` and `ParallaxMC-Vertex.jar` each hold the five platforms. Checks that the engine-only library in `ParallaxMC-Engine.jar` differs from the full one in `ParallaxMC.jar`, and that the library in `ParallaxMC-Vertex.jar` is identical to the one in `ParallaxMC.jar`. Checks that the four `plugin.yml` files have the right version, and that no private jar got built.
5. Creates the GitHub release `v<version>`. It attaches `ParallaxMC.jar`, `ParallaxMC-Engine.jar`, `ParallaxMC-Render.jar` and `ParallaxMC-Vertex.jar` for each Minecraft version, renamed with the plugin version and the Minecraft version, for example `ParallaxMC-1.0.3-mc26.2.jar`, plus `parallaxmc-api-<version>.jar`. The release notes list the commits since the previous tag. Alpha, beta and rc versions are marked as pre-releases.

## Native tests

The two native crates with tests are the engine (`ParallaxMCEngine/native/src/tests.rs`) and the player collisions (`ParallaxMCVertex/native/src/tests.rs`). Run them from the repo root:

```
cargo test --release                          # everything
cargo test --release -p parallaxmc-engine     # the engine only
cargo test --release -p parallaxmc-vertex     # the player collisions only
```

One test writes a file. This one runs the collision cases and writes `doc/collisions-resultats.json`, which `tools/collisions_check.py` reads:

```
cargo test --release -p parallaxmc-vertex --lib lego::sim::tests::cas_speciaux -- --nocapture
```

The Rust API crate has a smoke test in `ParallaxMCAPI/rust/tests/smoke.rs`. It runs on Linux and macOS only. It opens `target/release/librphys.so` at the root of the repo, so build the native library first. If that file is missing, the test returns without checking anything.

```
cd ParallaxMCAPI/rust
cargo test
```

The Java side has no unit tests. Check it on the test server: start it, look for the `native engine loaded` line in the log, then run `/parallax selftest` and the scripts in `test/bots/` (see [architecture.md](architecture.md#upgrading-to-a-new-minecraft-version)).

## Running the test server

`test/start-server.sh` starts the server in `test/server` with `--enable-native-access=ALL-UNNAMED`. Copy the built jars into `test/server/plugins/` before you start it.

To send the jars to the Pterodactyl test server, run `python3 tools/ptero_test.py push` from the repo root. The default `bundle` mode sends `ParallaxMC.jar`. `push split` sends the three separate jars, and `push engine` sends `ParallaxMC-Engine.jar` alone. Each mode removes the other ParallaxMC jars from the server.

## Build outputs and Git

`target/` at the root, `ParallaxMCAPI/rust/target/`, `dist/`, `build/out/` and `test/server/` are ignored by Git. Don't commit them.
