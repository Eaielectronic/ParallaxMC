use rapier3d::glamx::{DVec3, EulerRot, Quat};

use super::harness::{Driver, Link, Motion, Setup, Sim};
use super::mc::{Aabb, Input};
use super::scene::{self, Scene};

fn deg(d: f32) -> f32 {
    d.to_radians()
}

pub fn angles() -> Vec<(&'static str, Quat)> {
    vec![
        ("droit", Quat::IDENTITY),
        ("lacet 30", Quat::from_rotation_y(deg(30.0))),
        ("lacet 45", Quat::from_rotation_y(deg(45.0))),
        ("roulis 10", Quat::from_rotation_z(deg(10.0))),
        ("roulis 20", Quat::from_rotation_z(deg(20.0))),
        ("tangage 10", Quat::from_rotation_x(deg(10.0))),
        ("tangage 20", Quat::from_rotation_x(deg(20.0))),
        ("tangage -15", Quat::from_rotation_x(deg(-15.0))),
        ("mixte", Quat::from_euler(EulerRot::YXZ, deg(30.0), deg(12.0), deg(8.0))),
        ("fort", Quat::from_euler(EulerRot::YXZ, deg(55.0), deg(18.0), deg(-14.0))),
    ]
}

fn hits(sim: &Sim, bb: &Aabb, above: f64) -> bool {
    let lo = bb.min + DVec3::splat(1e-3);
    let hi = bb.max - DVec3::splat(1e-3);
    for iy in 0..=10 {
        for iz in 0..=6 {
            for ix in 0..=6 {
                let p = DVec3::new(lo.x + (hi.x - lo.x) * ix as f64 / 6.0, lo.y + (hi.y - lo.y) * iy as f64 / 10.0, lo.z + (hi.z - lo.z) * iz as f64 / 6.0);
                let l = sim.local_of(p);
                if l.y > above && sim.shell_inside(l.as_vec3()) {
                    return true;
                }
            }
        }
    }
    false
}

pub fn gap(sim: &Sim, dir: DVec3, above: f64) -> f64 {
    let bb = sim.client.aabb();
    let s = 0.005;
    if hits(sim, &bb, above) {
        for k in 1..=100 {
            if !hits(sim, &bb.moved(-dir * (s * k as f64)), above) {
                return -s * k as f64;
            }
        }
        return -0.5;
    }
    for k in 1..=100 {
        if hits(sim, &bb.moved(dir * (s * k as f64)), above) {
            return s * (k - 1) as f64;
        }
    }
    0.5
}

pub fn floor_gap(sim: &Sim) -> f64 {
    let bb = sim.client.aabb();
    let foot = sim.client.pos;
    let mut best = f64::MIN;
    for (dx, dz) in [(-0.299, -0.299), (0.299, -0.299), (-0.299, 0.299), (0.299, 0.299), (0.0, 0.0), (0.299, 0.0), (-0.299, 0.0), (0.0, 0.299), (0.0, -0.299)] {
        let mut y = foot.y + 0.6;
        while y > foot.y - 1.0 {
            let p = DVec3::new(bb.min.x.max(foot.x + dx), y, foot.z + dz);
            if sim.shell_inside(sim.local_of(p).as_vec3()) {
                best = best.max(y);
                break;
            }
            y -= 0.005;
        }
    }
    if best == f64::MIN { 9.0 } else { foot.y - best }
}

pub fn make(scene: Scene, rot: Quat, motion: Option<Motion>, latency: usize) -> Sim {
    let mut setup = Setup::new(scene, rot);
    setup.motion = motion;
    setup.link = Link::direct(latency);
    Sim::new(setup)
}

fn idle() -> Driver {
    Box::new(|_, _| (Input::default(), 0.0))
}

pub fn heading(dir: [f64; 2], sprint: bool) -> Driver {
    Box::new(move |_, s: &Sim| (Input { forward: 1.0, sprint, ..Default::default() }, s.yaw_for(dir)))
}

fn wall() -> Scene {
    let mut s = Scene { name: "mur", spawn: [4.5, 1.0, 3.5], walk: [0.0, 1.0], steps: 40, ..Default::default() };
    s.fill([-2, 0, -2], [11, 0, 9], 0);
    s.fill([-2, 1, 6], [11, 3, 6], 0);
    s
}

fn cabin() -> Scene {
    let mut s = Scene { name: "cabane", spawn: [1.6, 1.15, 3.5], walk: [1.0, 0.0], steps: 50, ..Default::default() };
    s.fill([-1, 0, -1], [9, 0, 8], 0);
    s.fill([0, 1, 0], [8, 2, 0], 0);
    s.fill([0, 1, 7], [8, 2, 7], 0);
    s.fill([0, 1, 0], [0, 2, 7], 0);
    s.fill([8, 1, 0], [8, 2, 7], 0);
    s.fill([0, 3, 0], [8, 3, 7], 0);
    s
}

fn local_dir(sim: &Sim, d: [f64; 2]) -> DVec3 {
    let f = sim.frame();
    let w = f.to_world * DVec3::new(d[0], 0.0, d[1]);
    DVec3::new(w.x, 0.0, w.z).normalize()
}

fn walls() {
    println!("== mur : contact face (écart >0 = arrêté avant le mur, <0 = dans le mur), longer à 35°");
    for (rn, rot) in angles() {
        let mut sim = make(wall(), rot, None, 0);
        sim.run(20, &idle());
        sim.run(45, &heading([0.0, 1.0], false));
        let d = local_dir(&sim, [0.0, 1.0]);
        let g = gap(&sim, d, 1.03);
        if std::env::var("DBG").is_ok_and(|v| rn.contains(&v)) {
            let bb = sim.client.aabb();
            println!("  joueur {:.3?}..{:.3?} local {:.3?} dir {:.3?}", bb.min, bb.max, sim.local(), d);
            for b in sim.boxes.iter() {
                let e = Aabb { min: bb.min - DVec3::splat(0.35), max: bb.max + DVec3::splat(0.35) };
                if b.intersects(&e) && b.max.y > bb.min.y + 0.05 {
                    let c = (b.min + b.max) * 0.5;
                    println!("    boîte {:+.3} {:+.3} {:+.3} t {:.3} in {}", b.min.x - bb.min.x, b.min.y - bb.min.y, b.min.z - bb.min.z, b.max.x - b.min.x, sim.shell_inside(sim.local_of(c).as_vec3()));
                }
            }
        }
        let mut sim2 = make(wall(), rot, None, 0);
        sim2.run(20, &idle());
        let a = 35f64.to_radians();
        sim2.run(40, &heading([a.sin(), a.cos()], false));
        let x0 = sim2.local().x;
        let mut stuck = 0;
        let mut prev = x0;
        for _ in 0..40 {
            sim2.run(1, &heading([a.sin(), a.cos()], false));
            let x = sim2.local().x;
            if x - prev < 0.02 {
                stuck += 1;
            }
            prev = x;
        }
        let slide = sim2.local().x - x0;
        let g2 = gap(&sim2, local_dir(&sim2, [0.0, 1.0]), 1.03);
        println!("{rn:<12} face {:>+6.3}  longe {:>5.2} b/40t (bloqué {:>2}) écart {:>+6.3}", g, slide, stuck, g2);
    }
}

fn floors() {
    println!("== sol : écart pieds/sol réel en marchant (moy |e|, max >0 flotte, min <0 enfoncé), en l'air");
    for (rn, rot) in angles() {
        for sc in [scene::deck as fn() -> Scene, scene::slabs] {
            let mut sim = make(sc(), rot, None, 0);
            sim.run(20, &idle());
            let w = sim.client.pos;
            let _ = w;
            let dir = sc().walk;
            let mut sum = 0.0;
            let mut n = 0;
            let mut hi = f64::MIN;
            let mut lo = f64::MAX;
            let mut air = 0;
            for _ in 0..sc().steps {
                sim.run(1, &heading(dir, false));
                let e = floor_gap(&sim);
                if e > 5.0 {
                    continue;
                }
                if !sim.client.on_ground {
                    air += 1;
                    continue;
                }
                sum += e.abs();
                n += 1;
                hi = hi.max(e);
                lo = lo.min(e);
            }
            println!("{rn:<12} {:<8} moy {:.3} max {:>+6.3} min {:>+6.3} air {:>2}/{}", sc().name, sum / n.max(1) as f64, hi, lo, air, sc().steps);
        }
    }
}

fn doors() {
    println!("== porte ouverte : passe ? (avancée, z final local)");
    for (rn, rot) in angles() {
        let mut sim = make(scene::house(Some(true)), rot, None, 0);
        sim.run(20, &idle());
        sim.run(60, &heading([0.0, -1.0], false));
        let z = sim.local().z;
        if std::env::var("DBG").is_ok_and(|v| rn == v) {
            let bb = sim.client.aabb();
            println!("  joueur {:.3?}..{:.3?} local {:.3?}", bb.min, bb.max, sim.local());
            for b in sim.boxes.iter() {
                let e = Aabb { min: bb.min - DVec3::new(0.05, 0.0, 0.3), max: bb.max + DVec3::new(0.05, 0.3, 0.05) };
                if b.intersects(&e) && b.max.y > bb.min.y + 0.05 {
                    let c = (b.min + b.max) * 0.5;
                    println!("    boîte {:+.3} {:+.3} {:+.3} t {:.3} in {} loc {:.2?}", b.min.x - bb.min.x, b.min.y - bb.min.y, b.min.z - bb.min.z, b.max.x - b.min.x, sim.shell_inside(sim.local_of(c).as_vec3()), sim.local_of(c));
                }
            }
        }
        let mut sim2 = make(scene::house(Some(false)), rot, None, 0);
        sim2.run(20, &idle());
        sim2.run(60, &heading([0.0, -1.0], false));
        let z2 = sim2.local().z;
        println!("{rn:<12} ouverte z {:>+6.2} {}   fermée z {:>+6.2} {}", z, if z < -0.5 { "PASSE" } else { "BLOQUÉ" }, z2, if z2 > 0.0 { "tient" } else { "TRAVERSE" });
    }
}

fn ceilings() {
    println!("== cabane 2 de haut : traversée, sauts sous plafond");
    for (rn, rot) in angles() {
        let mut sim = make(cabin(), rot, None, 0);
        sim.run(20, &idle());
        let x0 = sim.local().x;
        let mut stuck = 0;
        let mut prev = x0;
        for t in 0..60u32 {
            let d: Driver = Box::new(move |_, s: &Sim| (Input { forward: 1.0, jump: t % 15 == 0, ..Default::default() }, s.yaw_for([1.0, 0.0])));
            sim.run(1, &d);
            if std::env::var("DBG").is_ok_and(|v| rn == v) {
                let l = sim.log.last().unwrap();
                println!("  t{t} local {:.3?} sol {} pén {:.2} forcé {} acts {}", sim.local(), sim.client.on_ground, l.pen, l.forced, l.acts);
            }
            let x = sim.local().x;
            if x - prev < 0.02 {
                stuck += 1;
            }
            prev = x;
        }
        println!("{rn:<12} avancée {:>5.2} bloqué {:>2} y local {:+.2}", sim.local().x - x0, stuck, sim.local().y);
    }
}

fn corridors() {
    println!("== passages étroits : avancée couloir 1 large, maison (porte vide)");
    for (rn, rot) in angles() {
        let mut out = String::new();
        for (mk, dir) in [(scene::corridor as fn() -> Scene, [0.0, 1.0]), (|| scene::house(None), [0.0, -1.0]), (scene::boat, [0.0, 1.0])] {
            let mut sc = mk();
            sc.spawn[1] += 0.2;
            let mut sim = make(sc, rot, None, 0);
            sim.run(20, &idle());
            let p0 = sim.local();
            let mut forced = 0;
            for _ in 0..40 {
                sim.run(1, &heading(dir, false));
                forced += sim.log.last().unwrap().forced as usize;
            }
            let d = sim.local() - p0;
            out += &format!("{} {:>5.2} f{:<3} ", mk().name, d.x * dir[0] + d.z * dir[1], forced);
        }
        println!("{rn:<12} {out}");
    }
}

fn lift(sc: &mut Scene, rot: Quat, h: f64) {
    let d = rot.inverse() * rapier3d::glamx::Vec3::new(0.0, h as f32, 0.0);
    sc.spawn[0] += d.x as f64;
    sc.spawn[1] += d.y as f64;
    sc.spawn[2] += d.z as f64;
}

fn falls() {
    println!("== chute de haut : traverse ? (y local final, ticks en l'air)");
    for (rn, rot) in angles() {
        let mut out = String::new();
        for (h, lat) in [(8.0, 0usize), (20.0, 0), (8.0, 3), (20.0, 3), (40.0, 3), (20.0, 6), (40.0, 6)] {
            for mk in [scene::deck as fn() -> Scene, scene::boat] {
                let mut sc = mk();
                lift(&mut sc, rot, h);
                let mut sim = make(sc, rot, None, lat);
                sim.run(110, &idle());
                let y = sim.local().y;
                let base = mk().spawn[1];
                out += &format!("{}{} ", if y < base - 0.6 { "TRAVERSE" } else if (y - base).abs() < 0.3 { "ok" } else { "??" }, if y < base - 0.6 || (y - base).abs() >= 0.3 { format!("({y:.1})") } else { String::new() });
            }
        }
        println!("{rn:<12} h8 h20 h8p3 h20p3 h40p3 h20p6 h40p6 (pont,bateau): {out}");
    }
}

pub fn knobs() {
    crate::lego::pack::SIDE_CUT.store(std::env::var_os("NOSIDECUT").is_none(), std::sync::atomic::Ordering::Relaxed);
    crate::lego::player::SUPPORT_FIRST.store(std::env::var_os("NOSUPPORT").is_none(), std::sync::atomic::Ordering::Relaxed);
    crate::lego::far::ON.store(std::env::var_os("NOFAR").is_none(), std::sync::atomic::Ordering::Relaxed);
    crate::lego::pads::PADS.store(std::env::var_os("NOPADS").is_none(), std::sync::atomic::Ordering::Relaxed);
    crate::lego::player::HEAD_CLEAR.store(std::env::var_os("NOCLEAR").is_none(), std::sync::atomic::Ordering::Relaxed);
    if let Some(v) = std::env::var("WFROM").ok().and_then(|v| v.parse().ok()) {
        crate::lego::WALL_FROM.store(v, std::sync::atomic::Ordering::Relaxed);
    }
    if let Some(v) = std::env::var("OUT").ok().and_then(|v| v.parse().ok()) {
        crate::lego::pack::WALL_OUT.store(v, std::sync::atomic::Ordering::Relaxed);
    }
    crate::lego::lattice::MIXED_CENTER.store(std::env::var_os("SKIP").is_none(), std::sync::atomic::Ordering::Relaxed);
    if let Some(v) = std::env::var("FK").ok().and_then(|v| v.parse().ok()) {
        crate::lego::pack::FLOOR_K.store(v, std::sync::atomic::Ordering::Relaxed);
    }
    if let Some(v) = std::env::var("SLACK").ok().and_then(|v| v.parse().ok()) {
        crate::lego::pack::CEIL_SLACK.store(v, std::sync::atomic::Ordering::Relaxed);
    }
    crate::lego::pack::FLOOR_MID.store(std::env::var_os("MID").is_some(), std::sync::atomic::Ordering::Relaxed);
    if let Some(v) = std::env::var("BIAS").ok().and_then(|v| v.parse().ok()) {
        crate::lego::pack::SIDE_BIAS.store(v, std::sync::atomic::Ordering::Relaxed);
    }
    if let Some(v) = std::env::var("GIVE").ok().and_then(|v| v.parse().ok()) {
        crate::lego::pack::WALL_SLACK.store(v, std::sync::atomic::Ordering::Relaxed);
    }
    if let Some(v) = std::env::var("HEAD").ok().and_then(|v| v.parse().ok()) {
        crate::lego::pack::HEAD_GIVE.store(v, std::sync::atomic::Ordering::Relaxed);
    }
    crate::lego::pack::WALLS.store(std::env::var_os("NOWALLS").is_none(), std::sync::atomic::Ordering::Relaxed);
}

#[test]
fn ressenti() {
    let only = std::env::var("FEEL").unwrap_or_default();
    knobs();
    if only.is_empty() || only.contains("mur") {
        walls();
    }
    if only.is_empty() || only.contains("sol") {
        floors();
    }
    if only.is_empty() || only.contains("porte") {
        doors();
    }
    if only.is_empty() || only.contains("plafond") {
        ceilings();
    }
    if only.is_empty() || only.contains("chute") {
        falls();
    }
    if only.is_empty() || only.contains("couloir") {
        corridors();
    }
}

#[test]
fn trace_pousse() {
    knobs();
    let Ok(which) = std::env::var("TRACE") else { return };
    let (sc, rot, dir): (Scene, Quat, [f64; 2]) = match which.as_str() {
        "porte30" => (scene::house(Some(false)), Quat::from_rotation_x(deg(30.0)), [0.0, -1.0]),
        "porte20" => (scene::house(Some(false)), Quat::from_rotation_z(deg(20.0)), [0.0, -1.0]),
        _ => (scene::corridor(), Quat::from_euler(EulerRot::YXZ, deg(30.0), deg(12.0), deg(8.0)), [0.0, 1.0]),
    };
    let mut sim = make(sc, rot, None, 0);
    sim.run(20, &idle());
    for t in 0..40 {
        sim.run(1, &heading(dir, false));
        let l = sim.log.last().unwrap();
        if l.forced || l.pen > 0.0 {
            println!("t{t} local {:.3?} sol {} pén {:.2} forcé {} acts {}", sim.local(), sim.client.on_ground, l.pen, l.forced, l.acts);
            if t == 12 {
                let bb = Aabb::player(sim.client.pos, 1.8).deflate(1e-7);
                for b in sim.boxes.iter().filter(|b| b.intersects(&bb)) {
                    let c = (b.min + b.max) * 0.5;
                    println!("   chevauche {:+.3} {:+.3} {:+.3} t {:.3} loc {:.2?} in {}", b.min.x - bb.min.x, b.min.y - bb.min.y, b.min.z - bb.min.z, b.max.x - b.min.x, sim.local_of(c), sim.shell_inside(sim.local_of(c).as_vec3()));
                }
            }
        }
    }
}

#[test]
fn trace_chute() {
    let Ok(want) = std::env::var("TFALL") else { return };
    knobs();
    let h: f64 = std::env::var("TH").ok().and_then(|v| v.parse().ok()).unwrap_or(20.0);
    let lat: usize = std::env::var("TLAT").ok().and_then(|v| v.parse().ok()).unwrap_or(3);
    let rot = angles().into_iter().find(|(n, _)| *n == want).map(|x| x.1).unwrap();
    let mut sc = if std::env::var_os("TBOAT").is_some() { scene::boat() } else { scene::deck() };
    lift(&mut sc, rot, h);
    let mut sim = make(sc, rot, None, lat);
    for _ in 0..70 {
        let s = sim.step(Input::default());
        let bb = sim.client.aabb();
        let under: Vec<&Aabb> = sim.boxes.iter().filter(|b| b.min.x < bb.max.x && b.max.x > bb.min.x && b.min.z < bb.max.z && b.max.z > bb.min.z).collect();
        let below = under.iter().filter(|b| b.max.y <= bb.min.y + 0.01).map(|b| b.max.y).fold(f64::MIN, f64::max);
        let inside = under.iter().filter(|b| b.max.y > bb.min.y + 0.01 && b.min.y < bb.max.y).count();
        let big = sim.boxes.iter().filter(|b| b.max.x - b.min.x > 1.5).count();
        if below < -1e9 && s.boxes == 0 { continue; }
        if std::env::var_os("TDUMP").is_some() && s.tick >= 31 && s.tick <= 36 {
            let f = bb.min;
            let mut v: Vec<String> = sim.boxes.iter().map(|b| format!("[{:.2},{:.2},{:.2} s{:.2}]", b.min.x - f.x, b.min.y - f.y, b.min.z - f.z, b.max.x - b.min.x)).collect();
            v.sort();
            println!("{}", v.join(" "));
        }
        println!("t{:3} y={:8.3} loc={:7.3} vy={:6.3} g={} boxes={} big={} sous={:.3} dedans={} pen={:.3} {}", s.tick, s.world.y, s.local.y, s.vel.y, s.on_ground as u8, s.boxes, big, below, inside, s.pen, s.acts);
    }
}

#[test]
fn profil_far() {
    use crate::lego::{Frame, Lego, Shell, Table, View};
    use rapier3d::glamx::{IVec3, Vec3};
    let mut coords: Vec<IVec3> = Vec::new();
    for x in 0..40 {
        for z in 0..24 {
            coords.push(IVec3::new(x, 0, z));
            if x == 0 || x == 39 || z == 0 || z == 23 {
                for y in 1..4 {
                    coords.push(IVec3::new(x, y, z));
                }
            }
            if (10..18).contains(&x) && (6..14).contains(&z) && (x == 10 || x == 17 || z == 6 || z == 13 || true) {
                for y in 1..4 {
                    if x == 10 || x == 17 || z == 6 || z == 13 || y == 3 {
                        coords.push(IVec3::new(x, y, z));
                    }
                }
            }
            coords.push(IVec3::new(x, -4, z));
        }
    }
    let g = parallaxmc_engine::body::Grid::build(&coords);
    let shell = Shell::from_grid(&g);
    let table = Table::new();
    for far in [false, true] {
        crate::lego::far::ON.store(far, std::sync::atomic::Ordering::Relaxed);
        for (rn, rot) in [("droit", Quat::IDENTITY), ("mixte", Quat::from_euler(EulerRot::YXZ, deg(30.0), deg(12.0), deg(8.0)))] {
            for moving in [false, true] {
                let mut lg = Lego::default();
                let mut out = Vec::new();
                let n = 60;
                let mut tot = 0u64;
                let mut cubes = 0;
                let mut farn = 0;
                let mut fu = 0u64;
                let mut pu = 0u64;
                for k in 0..n {
                    let r = if moving { rot * Quat::from_rotation_y(k as f32 * 0.002) } else { rot };
                    let frame = Frame::new(DVec3::new(100.0, 40.0, 100.0), r, Vec3::new(20.0, 1.0, 12.0));
                    let foot = frame.world(DVec3::new(25.5, 1.02, 18.5 + k as f64 * 0.02));
                    out.clear();
                    let view = View::new(foot, 1.8, DVec3::new(0.0, 0.0, 1.2), 0.0);
                    let t = std::time::Instant::now();
                    let st = lg.build(&shell, &table, &frame, &view, &mut out);
                    tot += t.elapsed().as_micros() as u64;
                    cubes = out.len();
                    farn = st.far;
                    fu += lg.far.fill_us as u64;
                    pu += lg.far.pack_us as u64;
                }
                println!("far={} {rn:<6} bouge={} {:>5} µs cubes {} dont loin {} remplir {} paquet {}", far as u8, moving as u8, tot / n as u64, cubes, farn, fu / n as u64, pu / n as u64);
            }
        }
    }
}

fn long_wall() -> Scene {
    let mut s = Scene { name: "long mur", spawn: [4.5, 1.0, 3.5], walk: [0.0, 1.0], steps: 40, ..Default::default() };
    s.fill([-4, 0, -2], [13, 0, 30], 0);
    s.fill([-4, 1, 20], [13, 3, 20], 0);
    s
}

fn rush() {
    println!("== foncer dans un mur à 16 blocs (z local final ; >21 = traversé ; recal = corrections serveur)");
    for (rn, rot) in angles() {
        let mut out = String::new();
        for launch in [0.0f64, 1.2, 2.5] {
            for lat in [0usize, 3, 6] {
                let mut sim = make(long_wall(), rot, None, lat);
                sim.run(20, &idle());
                let mut fixes = 0;
                let mut maxz = f64::MIN;
                for t in 0..90u32 {
                    if launch > 0.0 && t == 5 {
                        let d = local_dir(&sim, [0.0, 1.0]);
                        sim.client.vel = d * launch + DVec3::new(0.0, 0.35, 0.0);
                    }
                    let yaw = sim.yaw_for([0.0, 1.0]);
                    sim.client.yaw = yaw;
                    let s = sim.step(Input { forward: 1.0, sprint: true, jump: launch == 0.0, ..Default::default() });
                    if s.acts.contains("Place") || s.acts.contains("Teleport") || s.acts.contains("Tp") {
                        fixes += 1;
                    }
                    maxz = maxz.max(s.local.z);
                }
                let z = sim.local().z;
                let tag = if z > 21.0 || maxz > 21.3 { "TRAVERSE" } else if fixes > 0 { "recal" } else { "ok" };
                out += &format!("{tag}({z:.1}{}) ", if fixes > 0 { format!(",{fixes}") } else { String::new() });
            }
        }
        println!("{rn:<12} [saut p0 p3 p6 | lancé1.2 p0 p3 p6 | lancé2.5 p0 p3 p6] {out}");
    }
}

#[test]
fn foncer() {
    if std::env::var_os("RUSH").is_none() {
        return;
    }
    knobs();
    rush();
}

#[test]
fn trace_foncer() {
    let Ok(want) = std::env::var("TRUSH") else { return };
    knobs();
    let lat: usize = std::env::var("TLAT").ok().and_then(|v| v.parse().ok()).unwrap_or(0);
    let launch: f64 = std::env::var("TLAUNCH").ok().and_then(|v| v.parse().ok()).unwrap_or(0.0);
    let rot = angles().into_iter().find(|(n, _)| *n == want).map(|x| x.1).unwrap();
    let mut sim = make(long_wall(), rot, None, lat);
    sim.run(20, &idle());
    for t in 0..90u32 {
        if launch > 0.0 && t == 5 {
            let d = local_dir(&sim, [0.0, 1.0]);
            sim.client.vel = d * launch + DVec3::new(0.0, 0.35, 0.0);
        }
        sim.client.yaw = sim.yaw_for([0.0, 1.0]);
        let s = sim.step(Input { forward: 1.0, sprint: true, jump: launch == 0.0, ..Default::default() });
        let wall = sim.boxes.iter().filter(|b| {
            let c = sim.local_of((b.min + b.max) * 0.5);
            c.z > 18.5 && c.z < 21.5 && c.y > 1.0
        }).count();
        let bb = sim.client.aabb();
        let sup: Vec<String> = sim.boxes.iter().filter(|b| b.min.x < bb.max.x && b.max.x > bb.min.x && b.min.z < bb.max.z && b.max.z > bb.min.z && (b.max.y - bb.min.y).abs() < 0.02).map(|b| { let c = sim.local_of(DVec3::new((b.min.x+b.max.x)*0.5, b.max.y, (b.min.z+b.max.z)*0.5)); format!("[s{:.2} top local ({:.2},{:.2},{:.2}) in={}]", b.max.x-b.min.x, c.x, c.y, c.z, sim.shell_inside((c - DVec3::new(0.0,0.05,0.0)).as_vec3())) }).collect();
        if s.local.z > 14.0 && s.local.z < 26.0 {
            if s.on_ground { println!("   sous: {}", sup.join(" ")); }
            println!("t{:3} loc=({:6.2},{:6.2},{:6.2}) v=({:5.2},{:5.2},{:5.2}) g={} boxes={} mur={} pen={:.2} {}", t, s.local.x, s.local.y, s.local.z, s.vel.x, s.vel.y, s.vel.z, s.on_ground as u8, s.boxes, wall, s.pen, s.acts);
        }
    }
}

fn hut(open: bool) -> Scene {
    let mut s = Scene { name: "cabane réelle", spawn: [4.5, 1.0, 4.5], walk: [0.0, -1.0], steps: 70, ..Default::default() };
    s.fill([0, 0, 0], [8, 0, 8], 0);
    s.fill([0, 3, 0], [8, 3, 8], 0);
    s.fill([0, 1, 0], [8, 2, 0], 0);
    s.fill([0, 1, 8], [8, 2, 8], 0);
    s.fill([0, 1, 0], [0, 2, 8], 0);
    s.fill([8, 1, 0], [8, 2, 8], 0);
    s.cut(4, 1, 0);
    s.cut(4, 2, 0);
    if !open {
        s.put(4, 1, 0, scene::THIN);
        s.put(4, 2, 0, scene::THIN);
    }
    s.shape(2, 1, 4, 22, &[[1, 0, 1, 15, 1, 15]]);
    s.shape(6, 1, 6, 20, &[[6, 0, 6, 10, 24, 10]]);
    s
}

#[test]
fn cabane_reelle() {
    if std::env::var_os("HUT").is_none() {
        return;
    }
    knobs();
    let oris: Vec<(&str, Quat)> = vec![
        ("lacet30", Quat::from_rotation_y(deg(30.0))),
        ("lacet45", Quat::from_rotation_y(deg(45.0))),
        ("tangage10", Quat::from_rotation_x(deg(10.0))),
        ("roulis10", Quat::from_rotation_z(deg(10.0))),
        ("mixte", Quat::from_euler(EulerRot::YXZ, deg(30.0), deg(12.0), deg(8.0))),
        ("roulis20", Quat::from_rotation_z(deg(20.0))),
    ];
    let mut falls = 0;
    for (rn, rot) in oris {
        for open in [true, false] {
            for lat in [1usize, 3] {
                let mut sim = make(hut(open), rot, None, lat);
                sim.run(30, &idle());
                let mut miny = f64::MAX;
                let mut full = 0;
                for _ in 0..70 {
                    sim.client.yaw = sim.yaw_for([0.0, -1.0]);
                    let s = sim.step(Input { forward: 1.0, ..Default::default() });
                    miny = miny.min(s.local.y);
                    if s.boxes >= 160 {
                        full += 1;
                    }
                }
                let z = sim.local().z;
                let fell = miny < 0.4;
                falls += fell as u32;
                println!("{rn:<10} {} p{lat} z={z:5.2} ymin={miny:5.2} plein={full} {}", if open { "ouverte" } else { "fermée " }, if fell { "CHUTE" } else { "" });
            }
        }
    }
    println!("chutes {falls}");
}

#[test]
fn trace_cabane() {
    let Ok(want) = std::env::var("THUT") else { return };
    knobs();
    let lat: usize = std::env::var("TLAT").ok().and_then(|v| v.parse().ok()).unwrap_or(1);
    let rot = match want.as_str() {
        "tangage10" => Quat::from_rotation_x(deg(10.0)),
        "roulis10" => Quat::from_rotation_z(deg(10.0)),
        "mixte" => Quat::from_euler(EulerRot::YXZ, deg(30.0), deg(12.0), deg(8.0)),
        _ => Quat::from_rotation_y(deg(30.0)),
    };
    let mut sim = make(hut(false), rot, None, lat);
    sim.run(30, &idle());
    for t in 0..70u32 {
        sim.client.yaw = sim.yaw_for([0.0, -1.0]);
        let s = sim.step(Input { forward: 1.0, ..Default::default() });
        let bb = sim.client.aabb();
        let sup: Vec<String> = sim.boxes.iter().filter(|b| b.min.x < bb.max.x && b.max.x > bb.min.x && b.min.z < bb.max.z && b.max.z > bb.min.z && b.max.y <= bb.min.y + 0.6 && b.max.y > bb.min.y - 1.3).map(|b| format!("{:.2}", b.max.y - bb.min.y)).collect();
        let inside = sim.boxes.iter().filter(|b| b.min.x < bb.max.x && b.max.x > bb.min.x && b.min.z < bb.max.z && b.max.z > bb.min.z && b.max.y > bb.min.y + 0.01 && b.min.y < bb.max.y).count();
        println!("t{:3} loc=({:5.2},{:5.2},{:5.2}) vy={:5.2} g={} boxes={} dedans={} sous=[{}] pen={:.2} {}", t, s.local.x, s.local.y, s.local.z, s.vel.y, s.on_ground as u8, s.boxes, inside, sup.join(","), s.pen, s.acts);
    }
}

#[test]
fn budget_cabane() {
    if std::env::var_os("BUDGET").is_none() {
        return;
    }
    use crate::lego::{Frame, Lego, Shell, Table, View};
    use rapier3d::glamx::{IVec3, Vec3};
    let sc = hut(false);
    let coords: Vec<IVec3> = sc.voxels.iter().map(|v| v.0).collect();
    let g = parallaxmc_engine::body::Grid::build(&coords);
    let shell = Shell::from_grid(&g);
    let table = Table::new();
    for (rn, rot) in [("droit", Quat::IDENTITY), ("roulis10", Quat::from_rotation_z(deg(10.0))), ("lacet30", Quat::from_rotation_y(deg(30.0))), ("mixte", Quat::from_euler(EulerRot::YXZ, deg(30.0), deg(12.0), deg(8.0)))] {
        let frame = Frame::new(DVec3::new(100.0, 40.0, 100.0), rot, Vec3::new(4.5, 1.0, 4.5));
        let foot = frame.world(DVec3::new(4.5, 1.0, 1.5));
        let mut lg = Lego::default();
        let mut out = Vec::new();
        let view = View::new(foot, 1.8, frame.to_world * DVec3::new(0.0, 0.0, -1.2), 0.0);
        let st = lg.build(&shell, &table, &frame, &view, &mut out);
        let mut by: std::collections::BTreeMap<(u8, i64), u32> = Default::default();
        for c in &out {
            *by.entry((c.kind, (c.size * 100.0) as i64)).or_default() += 1;
        }
        let mut ranks: Vec<f64> = out.iter().map(|c| view.rank(c.min, c.max())).collect();
        ranks.sort_by(|a, b| a.total_cmp(b));
        let r160 = ranks.get(159).copied().unwrap_or(-1.0);
        println!("{rn:<9} cubes {} rang160 {:.3} {:?} par (genre,taille) {:?}", out.len(), r160, st.packed, by);
    }
}
