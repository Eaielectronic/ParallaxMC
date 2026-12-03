# Native API

The native API gives an extension direct access to the physics world. You can read and set body poses, velocities, masses, impulses and forces, and check whether terrain is solid. It's a C ABI exported by the native library `librphys.so`, with a Rust crate on top. Use it when the Java API is too slow or doesn't expose what you need.

Try the Java API first (see [api-java.md](api-java.md)). The native API skips the checks and copies the Java side does, and it's easy to misuse.

## Files

- `ParallaxMCAPI/include/parallaxmc.h`: the C header, with the types and the function declarations.
- `ParallaxMCEngine/native/src/api.rs`: the `pmc_*` functions, in the native crate.
- `ParallaxMCAPI/rust/`: the Rust crate `parallaxmc`. No dependencies. It opens the library with `dlopen` and finds the functions with `dlsym`.

## Getting the world and the library

The Java API gives you plain values to pass to your own code:

- `ParallaxAPI.nativeWorld(World)` returns a `long`: the address of the native world for that Bukkit world. It's `0` if the world has no simulation.
- `ParallaxAPI.nativeLibrary()` returns a `Path`: where the extracted native library is. That's `librphys-<hash>.so` on Linux, `rphys-<hash>.dll` on Windows, `librphys-<hash>.dylib` on macOS. Open this file.
- `ParallaxAPI.nativeApiVersion()` returns an `int`: the C ABI version, `1`.

Ask for the address again each time you need it, instead of keeping it around. Never use the address of a world that's been removed.

## The C ABI

The header is `ParallaxMCAPI/include/parallaxmc.h`. `PMC_API_VERSION` is `1`.

```c
typedef struct PmcWorld PmcWorld;

typedef struct { double x, y, z; float qx, qy, qz, qw; } PmcPose;
typedef struct { float lx, ly, lz; float ax, ay, az; } PmcVelocity;

uint32_t pmc_api_version(void);
uint32_t pmc_body_count(const PmcWorld *world);
uint32_t pmc_body_ids(const PmcWorld *world, int32_t *out, uint32_t capacity);
bool pmc_body_pose(const PmcWorld *world, int32_t id, PmcPose *out);
bool pmc_body_velocity(const PmcWorld *world, int32_t id, PmcVelocity *out);
float pmc_body_mass(const PmcWorld *world, int32_t id);
bool pmc_body_apply_impulse(PmcWorld *world, int32_t id, float ix, float iy, float iz, double px, double py, double pz);
bool pmc_body_set_force(PmcWorld *world, int32_t id, float fx, float fy, float fz, float tx, float ty, float tz);
bool pmc_terrain_solid(const PmcWorld *world, double x, double y, double z);
```

- `pmc_api_version`: returns the ABI version, `1`.
- `pmc_body_count`: the number of bodies in the world. Returns `0` for a null world.
- `pmc_body_ids`: writes up to `capacity` body ids into `out`, and returns how many it wrote. If `out` is null, it returns the number of bodies.
- `pmc_body_pose`: writes the world position (of the centre of mass) and the orientation of a body. Returns `false` for an unknown id or a null `out`.
- `pmc_body_velocity`: writes the linear velocity (blocks per second) and the angular velocity (radians per second). Returns `false` for an unknown id or a null `out`.
- `pmc_body_mass`: the mass of the body in kilograms, or `0` for an unknown id.
- `pmc_body_apply_impulse`: applies an impulse at a world point. Returns `false` if the body is unknown or not dynamic. The effect is immediate.
- `pmc_body_set_force`: sets a force and a torque on a body, and wakes it. The force stays until you set it again, like `PhysicsStructure.applyForce`. Returns `false` for an unknown id.
- `pmc_terrain_solid`: returns `true` if the terrain cache says the world point is solid.

Coordinates are world coordinates. The engine converts them to its own frame.

The native state only stays consistent between steps. The rule below applies to every call.

## Safety rule

Only call native functions from a `TickPhase.BEFORE_PHYSICS` or `TickPhase.AFTER_PHYSICS` listener, and only on the main server thread.

The physics step runs on its own thread (`rphys-sim`), between ticks:

- The step starts at the end of a tick, after the `BEFORE_PHYSICS` listeners have run.
- The main thread waits for it at the start of the next tick, before the `AFTER_PHYSICS` listeners run.

So during those two listener phases, no step is running, and the world is stable. Any other time, a call can race with the step. That can corrupt data or crash the server. `pmc_body_apply_impulse` and `pmc_body_set_force` also act on the world directly, not through the command buffer of the next step. So the phase matters for them too.

The engine doesn't check that you follow this rule.

## Rust crate

The crate `parallaxmc` (`ParallaxMCAPI/rust`) wraps the functions:

- `Library::open(path) -> Result<Library, Error>`: opens the library and checks `pmc_api_version`. Returns `Error::Version` if the version doesn't match.
- `unsafe fn Library::world(&self, address: i64) -> World<'_>`: wraps a world address. It's unsafe, because the address has to belong to a live world.
- `World::body_count()` and `body_ids()`: counts and ids.
- `World::pose(id) -> Option<Pose>` and `velocity(id) -> Option<Velocity>`: read a body.
- `World::mass(id) -> f32`: the mass.
- `World::apply_impulse(&mut self, id, impulse, at) -> bool`: an impulse at a point.
- `World::set_force(&mut self, id, force, torque) -> bool`: a force and a torque.
- `World::terrain_solid(x, y, z) -> bool`: a terrain query.
- `Pose` and `Velocity`: `#[repr(C)]` structs with the fields of `PmcPose` and `PmcVelocity`.

Example, `lift_low_bodies`. In a `BEFORE_PHYSICS` or `AFTER_PHYSICS` listener, it pushes up every body whose centre is below `y = 0`. The example was compiled with `rustc --edition 2024` against the crate, and run against `librphys.so`.

```rust
use parallaxmc::{Error, Library};
use std::path::Path;

pub fn lift_low_bodies(library: &Path, world_address: i64) -> Result<usize, Error> {
    let lib = Library::open(library)?;
    let mut world = unsafe { lib.world(world_address) };
    let mut lifted = 0;
    for id in world.body_ids() {
        let Some(pose) = world.pose(id) else { continue };
        if pose.y < 0.0 {
            let m = world.mass(id);
            world.apply_impulse(id, [0.0, 10.0 * m, 0.0], [pose.x, pose.y, pose.z]);
            lifted += 1;
        }
    }
    Ok(lifted)
}
```

Your Java extension passes `library` (from `nativeLibrary()`) and `world_address` (from `nativeWorld(world)`) into this function through its own native bridge. For example, you can build a shared library with the crate, and call it through the Java FFM API, the same way the core plugin's `NativeLib` class does. The core plugin won't load your library for you.

## C example

Call the functions through `dlopen` and `dlsym` (`LoadLibraryW` and `GetProcAddress` on Windows), the same way the Rust crate does. That way you don't have to link against the exact file name, which has a hash in it. The example prints the position of every body in a world. It was compiled with `gcc -std=c11 -Wall -Wextra -Werror` and run against `librphys.so`.

```c
#include <dlfcn.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include "parallaxmc.h"

typedef uint32_t (*body_count_fn)(const PmcWorld *);
typedef uint32_t (*body_ids_fn)(const PmcWorld *, int32_t *, uint32_t);
typedef bool (*body_pose_fn)(const PmcWorld *, int32_t, PmcPose *);

int print_bodies(const char *library_path, int64_t world_address)
{
    void *lib = dlopen(library_path, RTLD_NOW);
    if (lib == NULL) {
        fprintf(stderr, "dlopen: %s\n", dlerror());
        return 1;
    }
    body_count_fn count = (body_count_fn)dlsym(lib, "pmc_body_count");
    body_ids_fn ids = (body_ids_fn)dlsym(lib, "pmc_body_ids");
    body_pose_fn pose = (body_pose_fn)dlsym(lib, "pmc_body_pose");
    if (count == NULL || ids == NULL || pose == NULL) {
        fprintf(stderr, "missing symbol\n");
        return 1;
    }
    PmcWorld *world = (PmcWorld *)(intptr_t)world_address;
    uint32_t n = count(world);
    int32_t *list = malloc(sizeof(int32_t) * (n ? n : 1));
    uint32_t got = ids(world, list, n);
    for (uint32_t i = 0; i < got; i++) {
        PmcPose p;
        if (pose(world, list[i], &p)) {
            printf("body %d at %.2f %.2f %.2f\n", list[i], p.x, p.y, p.z);
        }
    }
    free(list);
    return 0;
}
```

Build it as a shared object, or as an executable that gets the two values:

```
gcc -std=c11 -fPIC -Wall -Wextra -I ParallaxMCAPI/include -c print_bodies.c
gcc -shared -o libprint_bodies.so print_bodies.o -ldl
```

Call `print_bodies` from your extension during a `BEFORE_PHYSICS` or `AFTER_PHYSICS` listener. Pass it the path from `nativeLibrary()` and the address from `nativeWorld(world)`.

## Versioning and compatibility

`pmc_api_version()` returns `1`, same as `ParallaxAPI.nativeApiVersion()` and the header. The crate refuses any other value. Within version 1, functions aren't removed, and their meaning doesn't change. The native library is built together with the plugin. The core plugin checks its own ABI (`rp_abi`) separately. So keep the library and the plugin from the same build.
