use rapier3d::glamx::{EulerRot, Quat};
use rapier3d::glamx::DVec3;

use super::harness::{Driver, Link, Motion, Setup, Sim};
use super::mc::Input;
use super::report::{Summary, cubes, slice, summarize};
use super::scene::{self, Scene};

mod bac;

mod ecart;
mod freins;
mod longe;
mod mur;
mod pose;
mod saut;
mod trou;

fn deg(d: f32) -> f32 {
    d.to_radians()
}

pub fn rotations() -> Vec<(&'static str, Quat)> {
    vec![
        ("droit", Quat::IDENTITY),
        ("lacet 45", Quat::from_rotation_y(deg(45.0))),
        ("lacet 30", Quat::from_rotation_y(deg(30.0))),
        ("tangage 10", Quat::from_rotation_x(deg(10.0))),
        ("roulis 20", Quat::from_rotation_z(deg(20.0))),
        ("penché 30", Quat::from_rotation_x(deg(30.0))),
        ("mixte", Quat::from_euler(EulerRot::YXZ, deg(30.0), deg(12.0), deg(8.0))),
    ]
}

fn idle() -> Driver {
    Box::new(|_, _| (Input::default(), 0.0))
}

fn walk(dir: [f64; 2], jump: bool) -> Driver {
    Box::new(move |t, s: &Sim| {
        let yaw = s.yaw_for(dir);
        (Input { forward: 1.0, jump: jump && t % 12 == 0, ..Default::default() }, yaw)
    })
}

pub fn run(scene: Scene, rot: Quat, motion: Option<Motion>, driver: Driver, ticks: u32, settle: u32, latency: usize) -> (Summary, Sim) {
    run_with(scene, rot, motion, driver, ticks, settle, latency, false)
}

#[allow(clippy::too_many_arguments)]
pub fn run_with(scene: Scene, rot: Quat, motion: Option<Motion>, driver: Driver, ticks: u32, settle: u32, latency: usize, oracle: bool) -> (Summary, Sim) {
    let walkdir = scene.walk;
    let mut setup = Setup::new(scene, rot);
    setup.oracle = oracle;
    setup.motion = motion;
    setup.link = Link::direct(latency);
    let mut sim = Sim::new(setup);
    let still = idle();
    sim.run(settle, &still);
    sim.log.clear();
    let is_idle = ticks > 0 && driver(0, &sim).0.forward == 0.0;
    sim.run(ticks, &driver);
    let s = summarize(&sim.log, Some(walkdir), is_idle);
    (s, sim)
}

fn dump(sim: &Sim) {
    if std::env::var_os("LEGO_DUMP").is_some() {
        println!("{}", slice(sim, -0.05, 1.5, 0.125));
        println!("{}", slice(sim, 0.3, 1.5, 0.125));
        println!("{}", slice(sim, 1.2, 1.5, 0.125));
        println!("{}", cubes(sim, 1.0));
    }
}

fn car_motion() -> Motion {
    Box::new(|t| {
        let h = t as f32 * 0.015;
        ([h.sin() * 8.0, 0.0, h.cos() * 8.0], [0.0, 0.3, 0.0])
    })
}

fn flyer_motion() -> Motion {
    Box::new(|t| {
        let t = t as f32;
        ([0.0, (t * 0.03).sin() * 2.5, 6.0], [0.0, 0.1, (t * 0.05).cos() * 0.25])
    })
}

fn boat_motion() -> Motion {
    Box::new(|t| {
        let w = std::f32::consts::TAU / 80.0;
        let roll = deg(8.0) * w * 20.0 * (w * t as f32).cos();
        let pitch = deg(3.0) * w * 1.3 * 20.0 * (w * 1.3 * t as f32).cos();
        ([0.0, 0.0, 3.0], [pitch, 0.0, roll])
    })
}

#[test]
fn matrice() {
    let filter = std::env::var("LEGO_ONLY").unwrap_or_default();
    let scenes: Vec<fn() -> Scene> = vec![scene::deck, || scene::house(None), || scene::house(Some(false)), scene::corridor, scene::stairs, scene::slabs, scene::boat, scene::fences];
    for mk in scenes.iter() {
        let name = mk().name;
        for (rn, rot) in rotations() {
            let tag = format!("{name} · {rn}");
            if !filter.is_empty() && !tag.contains(&filter) {
                continue;
            }
            let (a, sa) = run(mk(), rot, None, idle(), 60, 20, 0);
            println!("{tag:<28} immobile {}", a.line());
            dump(&sa);
            let w = mk().walk;
            let n = mk().steps;
            let (b, sb) = run(mk(), rot, None, walk(w, false), n, 20, 0);
            println!("{tag:<28} marche   {}", b.line());
            if std::env::var_os("LEGO_ORACLE").is_some() {
                let (o, _) = run_with(mk(), rot, None, walk(w, false), n, 20, 0, true);
                println!("{tag:<28} oracle   {}", o.line());
            }
            dump(&sb);
            let (c, sc) = run(mk(), rot, None, walk(w, true), n, 20, 0);
            println!("{tag:<28} saute    {}", c.line());
            dump(&sc);
        }
    }
}

#[test]
fn mouvements() {
    let filter = std::env::var("LEGO_ONLY").unwrap_or_default();
    let motions: Vec<(&str, fn() -> Motion)> = vec![
        ("avance", || Box::new(|_| ([0.0, 0.0, 4.0], [0.0; 3]))),
        ("monte", || Box::new(|t| ([0.0, if (t / 40) % 2 == 0 { 1.5 } else { -1.5 }, 0.0], [0.0; 3]))),
        ("tourne", || Box::new(|_| ([0.0; 3], [0.0, 0.3, 0.0]))),
        ("bateau", boat_motion),
        ("roule", || Box::new(|t| ([0.0; 3], [0.0, 0.0, if (t / 60) % 2 == 0 { 0.25 } else { -0.25 }]))),
    ];
    let scenes: Vec<fn() -> Scene> = vec![scene::deck, scene::boat];
    for mk in scenes.iter() {
        for (mn, m) in motions.iter() {
            for (rn, rot) in [("droit", Quat::IDENTITY), ("lacet 30", Quat::from_rotation_y(deg(30.0)))] {
                let tag = format!("{} · {mn} · {rn}", mk().name);
                if !filter.is_empty() && !tag.contains(&filter) {
                    continue;
                }
                let lat: usize = std::env::var("LEGO_PING").ok().and_then(|v| v.parse().ok()).unwrap_or(0);
                let (a, sa) = run(mk(), rot, Some(m()), idle(), 120, 10, lat);
                println!("{tag:<28} immobile {}", a.line());
                dump(&sa);
                let w = mk().walk;
                let (b, sb) = run(mk(), rot, Some(m()), walk(w, false), mk().steps, 10, lat);
                println!("{tag:<28} marche   {}", b.line());
                dump(&sb);
            }
        }
    }
}

#[test]
fn profil() {
    use crate::lego::{Frame, Lego, Shell, Table, View};
    use rapier3d::glamx::{DVec3, IVec3, Vec3};
    let sc = scene::house(None);
    let coords: Vec<IVec3> = sc.voxels.iter().map(|v| v.0).collect();
    let mut g = parallaxmc_engine::body::Grid::build(&coords);
    let _ = &mut g;
    let shell = Shell::from_grid(&g);
    let table = Table::new();
    for (rn, rot) in rotations() {
        let frame = Frame::new(DVec3::new(100.0, 40.0, 100.0), rot, Vec3::new(3.5, 1.0, 3.0));
        let foot = frame.world(DVec3::new(3.5, 1.02, 3.5));
        let mut lg = Lego::default();
        let mut out = Vec::new();
        let mut tot = [0u64; 4];
        let n = 50;
        for k in 0..n {
            out.clear();
            let f = foot + DVec3::new(0.0, 0.0, k as f64 * 0.01);
            let view = View::new(f, 1.8, DVec3::new(0.0, 0.0, 1.2), 0.0);
            let t = std::time::Instant::now();
            let st = lg.build(&shell, &table, &frame, &view, &mut out);
            tot[0] += t.elapsed().as_micros() as u64;
            tot[1] += st.sampled.probes as u64;
            tot[2] += st.cells as u64;
            if k == n - 1 {
                println!("{rn:<12} {:>5} µs sondes {:>6}  cellules {:>6} échantillonnées {:>5} blocs vides {:>4}  cubes {} ({:?})", tot[0] / n as u64, tot[1] / n as u64, tot[2] / n as u64, st.sampled.cells, st.sampled.skipped, out.len(), st.packed);
            }
        }
    }
}

#[test]
fn profil_sonde() {
    use crate::lego::{Shell, Table};
    use rapier3d::glamx::{IVec3, Vec3};
    let sc = scene::house(None);
    let coords: Vec<IVec3> = sc.voxels.iter().map(|v| v.0).collect();
    let g = parallaxmc_engine::body::Grid::build(&coords);
    let shell = Shell::from_grid(&g);
    let table = Table::new();
    let pts: Vec<Vec3> = (0..1_000_000u32).map(|i| Vec3::new((i % 97) as f32 * 0.1 - 1.0, ((i / 97) % 53) as f32 * 0.1 - 0.5, ((i / 5141) % 89) as f32 * 0.1 - 1.0)).collect();
    let t = std::time::Instant::now();
    let mut n = 0u32;
    for p in pts.iter() {
        n += shell.inside(&table, *p, true) as u32;
    }
    println!("sonde {:.1} ns ({n})", t.elapsed().as_nanos() as f64 / 1e6);
}

#[test]
fn trace_cloture() {
    let (_, sim) = run(scene::fences(), Quat::IDENTITY, None, walk([0.0, 1.0], false), 12, 20, 0);
    for s in sim.log.iter() {
        println!("t{:>3} local ({:.3},{:.3},{:.3}) sol {} heurt {} boîtes {}", s.tick, s.local.x, s.local.y, s.local.z, s.on_ground, s.hit, s.boxes);
    }
    println!("vel {:?} pos {:?}", sim.client.vel, sim.client.pos);
    for b in sim.boxes.iter() {
        let l = sim.local_of(b.min);
        if (l.z - 2.0).abs() < 1.0 && (l.x - 2.5).abs() < 1.0 {
            println!("boîte local min ({:.3},{:.3},{:.3}) taille {:.3}", l.x, l.y, l.z, b.max.x - b.min.x);
        }
    }
}

#[test]
fn trace_mouvement() {
    let which = std::env::var("LEGO_TRACE").unwrap_or_else(|_| "monte".into());
    let m: Motion = match which.as_str() {
        "monte" => Box::new(|t| ([0.0, if (t / 40) % 2 == 0 { 1.5 } else { -1.5 }, 0.0], [0.0; 3])),
        "avance" => Box::new(|_| ([0.0, 0.0, 4.0], [0.0; 3])),
        "roule" => Box::new(|t| ([0.0; 3], [0.0, 0.0, if (t / 60) % 2 == 0 { 0.25 } else { -0.25 }])),
        _ => boat_motion(),
    };
    let lat: usize = std::env::var("LEGO_PING").ok().and_then(|v| v.parse().ok()).unwrap_or(0);
    let sc = if std::env::var("LEGO_SCENE").as_deref() == Ok("bateau") { scene::boat() } else { scene::deck() };
    let (_, sim) = run(sc, Quat::IDENTITY, Some(m), idle(), std::env::var("LEGO_TICKS").ok().and_then(|v| v.parse().ok()).unwrap_or(60), std::env::var("LEGO_SETTLE").ok().and_then(|v| v.parse().ok()).unwrap_or(10), lat);
    for s in sim.log.iter() {
        println!("t{:>3} local ({:+.3},{:+.3},{:+.3}) monde y {:.4} sol {} sous-pieds {:+.3} vy {:+.3} forcé {} dansB {:.3} | {}", s.tick, s.local.x, s.local.y, s.local.z, s.world.y, s.on_ground as u8, s.floor, s.vel.y, s.forced as u8, s.overlap, s.acts);
    }
}

#[test]
fn trace_derive() {
    let (_, sim) = run(scene::deck(), Quat::IDENTITY, Some(boat_motion()), idle(), 60, 10, 0);
    let mut prev = sim.log[0].clone();
    for s in sim.log.iter().skip(1) {
        let dl = s.local - prev.local;
        println!("t{:>3} dlocal ({:+.4},{:+.4},{:+.4}) heurt {} sol {} | {}", s.tick, dl.x, dl.y, dl.z, s.hit as u8, s.on_ground as u8, s.acts);
        prev = s.clone();
    }
}

#[test]
fn trace_heurt() {
    let mut setup = Setup::new(scene::deck(), Quat::IDENTITY);
    setup.motion = Some(boat_motion());
    let mut sim = Sim::new(setup);
    let still = idle();
    sim.run(13, &still);
    let c = sim.client.pos;
    println!("avant t13 client {:?} vel {:?}", c, sim.client.vel);
    for b in sim.boxes.iter() {
        if b.max.z > c.z + 0.25 && b.min.z < c.z + 0.6 && b.min.x < c.x + 0.3 && b.max.x > c.x - 0.3 && b.max.y > c.y - 0.1 && b.min.y < c.y + 1.8 {
            println!("  devant: min ({:.3},{:.4},{:.3}) max ({:.3},{:.4},{:.3})", b.min.x - c.x, b.min.y - c.y, b.min.z - c.z, b.max.x - c.x, b.max.y - c.y, b.max.z - c.z);
        }
    }
    sim.run(1, &still);
    let c2 = sim.client.pos;
    println!("après client {:?} vel {:?} acts {}", c2, sim.client.vel, sim.log.last().unwrap().acts);
    for b in sim.boxes.iter() {
        if b.max.z > c2.z + 0.2 && b.min.z < c2.z + 0.6 && b.min.x < c2.x + 0.3 && b.max.x > c2.x - 0.3 && b.max.y > c2.y - 0.1 && b.min.y < c2.y + 1.8 {
            println!("  devant: min ({:.3},{:.4},{:.3}) max ({:.3},{:.4},{:.3})", b.min.x - c2.x, b.min.y - c2.y, b.min.z - c2.z, b.max.x - c2.x, b.max.y - c2.y, b.max.z - c2.z);
        }
    }
}

#[test]
fn trace_cloture_penchee() {
    let (_, sim) = run(scene::fences(), Quat::from_rotation_x(deg(30.0)), None, walk([0.0, 1.0], false), 30, 20, 0);
    for s in sim.log.iter().step_by(2) {
        println!("t{:>3} local ({:.3},{:.3},{:.3}) sol {} heurt {} pén {:.2}", s.tick, s.local.x, s.local.y, s.local.z, s.on_ground as u8, s.hit as u8, s.pen);
    }
}

#[test]
fn ride_seul() {
    use super::mc::{Aabb, Client};
    use crate::lego::ride::{Carried, Ride, Seen};
    use rapier3d::glamx::DVec3;
    let only: Option<usize> = std::env::var("LEGO_L").ok().and_then(|v| v.parse().ok());
    for l in [0usize, 1, 2, 4].into_iter().filter(|l| only.is_none_or(|o| o == *l)) {
        let mut ride = Ride::default();
        let mut c = Client::new(DVec3::new(0.0, 10.0 + std::env::var("LEGO_OFF").ok().and_then(|v| v.parse::<f64>().ok()).unwrap_or(0.0), 0.0));
        c.on_ground = true;
        let mut up: std::collections::VecDeque<(f64, bool)> = std::collections::VecDeque::new();
        let mut down: std::collections::VecDeque<(f64, crate::lego::ride::Order)> = std::collections::VecDeque::new();
        let mut last_y = c.pos.y;
        let mut h = 10.0f64;
        let mut worst = 0.0f64;
        let mut air = 0;
        for t in 0..160u32 {
            let v = if (t / 40) % 2 == 0 { 0.075 } else { -0.075 };
            h += v;
            up.push_back((c.pos.y, c.on_ground));
            let seen = if up.len() > l { up.pop_front().unwrap() } else { *up.front().unwrap() };
            let before = std::mem::replace(&mut last_y, seen.0);
            let o = ride.step(Seen { y: seen.0, on_ground: seen.1, vy: seen.0 - before, fresh: true, placing: false, paced: false, owed: 0 }, Some(Carried { body: 1, d: DVec3::new(0.0, v, 0.0), airborne: false }), None, Some(crate::lego::player::Support { top: h, under: Some(h) }), 2 * l + 1);
            down.push_back((h, o));
            if down.len() > l {
                let (hh, o) = down.pop_front().unwrap();
                c.pos += o.shift;
                c.vel += o.push;
                let floor = [Aabb { min: DVec3::new(-5.0, hh - 1.0, -5.0), max: DVec3::new(5.0, hh, 5.0) }];
                c.tick(&Default::default(), &floor);
                let e = c.pos.y - hh;
                if std::env::var_os("LEGO_RS").is_some() && l == 1 && t < 16 {
                    println!("  t{t} sol {hh:.4} client {:.4} vy {:+.4} au sol {} ordre {:?}", c.pos.y, c.vel.y, c.on_ground, o);
                }
                if t > 20 {
                    worst = worst.max(e.abs());
                    air += (!c.on_ground) as usize;
                }
            }
        }
        println!("latence {l}: écart max {worst:.4} ticks en l'air {air}");
    }
}

#[test]
fn cas_speciaux() {
    let cases = super::cases::all();
    let mut out = String::from("{\n");
    let mut good = 0;
    for (i, case) in cases.iter().enumerate() {
        let v = super::cases::judge(case);
        good += v.ok as usize;
        println!("{:<28} {} {}", v.id, if v.ok { "OK " } else { "-- " }, v.detail);
        let esc = v.detail.replace('\\', "\\\\").replace('"', "\\\"");
        out.push_str(&format!("  \"{}\": {{\"ok\": {}, \"detail\": \"{}\"}}{}\n", v.id, v.ok, esc, if i + 1 < cases.len() { "," } else { "" }));
    }
    out.push_str("}\n");
    std::fs::write("../../doc/collisions-resultats.json", out).unwrap();
    println!("{good}/{} cas fidèles", cases.len());
}

#[test]
fn trace_cas() {
    let id = std::env::var("LEGO_CAS").unwrap_or_else(|_| "dalle_double".into());
    let case = super::cases::all().into_iter().find(|c| c.id == id).unwrap();
    let mut s = Scene { name: case.id, spawn: [4.5, 1.0005, 1.5], walk: [0.0, 1.0], steps: 30, ..Default::default() };
    for x in 0..9 {
        for z in 0..9 {
            s.voxels.push((rapier3d::glamx::IVec3::new(x, 0, z), 0));
        }
    }
    s.shape(4, 1, 4, 100, &case.parts);
    let rot = if std::env::var_os("LEGO_DROIT").is_some() { Quat::IDENTITY } else if std::env::var_os("LEGO_LACET").is_some() { Quat::from_rotation_y(deg(45.0)) } else { Quat::from_rotation_x(deg(20.0)) };
    let mut setup = Setup::new(s, rot);
    setup.oracle = std::env::var_os("LEGO_ORACLE").is_some();
    let mut sim = Sim::new(setup);
    for t in 0..50 {
        sim.client.yaw = sim.yaw_for([0.0, 1.0]);
        let st = sim.step(Input { forward: if t >= 10 { 1.0 } else { 0.0 }, ..Default::default() });
        if t >= 10 {
            println!("t{t} local ({:.3},{:.3},{:.3}) sol {} heurt {} pén {:.2} | {}", st.local.x, st.local.y, st.local.z, st.on_ground as u8, st.hit as u8, st.pen, st.acts);
            if std::env::var_os("LEGO_LAT").is_some() {
                let l = sim.e.layer.players[&super::harness::PID].lego[&super::harness::BODY].lattice();
                let f = sim.client.pos;
                let mut row = Vec::new();
                for z in l.lo.z..l.lo.z + l.n.z {
                    for x in l.lo.x..l.lo.x + l.n.x {
                        let c = rapier3d::glamx::IVec3::new(x, ((f.y + 0.375 - l.org.y) / l.cs).floor() as i32, z);
                        let m = l.cell_min(c);
                        if l.solid(c) && (m.x - f.x).abs() < 1.5 && (m.z - f.z).abs() < 1.5 && m.y > f.y - 0.5 {
                            row.push(format!("({:+.3},{:+.3})", m.x - f.x, m.z - f.z));
                        }
                    }
                }
                println!("    treillis org {:.3?} y+0.375: {}", l.org, row.join(" "));
            }
        }
        if t == std::env::var("LEGO_AT").ok().and_then(|v| v.parse().ok()).unwrap_or(999) {
            println!("{}", super::report::side(&sim, 0.5, 1.5, 0.5, 1.5, 0.0625));
            println!("{}", super::report::slice(&sim, 0.5, 1.0, 0.0625));
        }
    }
}

#[test]
fn trace_force() {
    let name = std::env::var("LEGO_ROT").unwrap_or_else(|_| "lacet 30".into());
    let rot = rotations().into_iter().find(|(n, _)| *n == name).map(|r| r.1).unwrap_or(Quat::IDENTITY);
    let sc = match std::env::var("LEGO_SCENE").as_deref() {
        Ok("escalier") => scene::stairs(),
        Ok("couloir") => scene::corridor(),
        _ => scene::fences(),
    };
    let (_, sim) = run(sc, rot, None, walk([0.0, 1.0], false), 60, 20, 0);
    for s in sim.log.iter() {
        println!("t{:>3} local ({:.3},{:.3},{:.3}) sol {} forcé {} heurt {} pén {:.2} dans {:.3} boîtes {} pas {}", s.tick, s.local.x, s.local.y, s.local.z, s.on_ground as u8, s.forced as u8, s.hit as u8, s.pen, s.overlap, s.boxes, s.acts);
    }
    if std::env::var_os("LEGO_DUMP").is_some() {
        println!("{}", slice(&sim, 0.5, 1.5, 0.0625));
    }
}

fn wander(lo: [f64; 2], hi: [f64; 2], seed: u32) -> Driver {
    Box::new(move |t, s: &Sim| {
        let l = s.local();
        let leg = t / 37 + seed;
        let h = leg.wrapping_mul(2654435761).rotate_left(7);
        let mut dir = [((h & 0xFF) as f64 / 127.5) - 1.0, (((h >> 8) & 0xFF) as f64 / 127.5) - 1.0];
        let c = [(lo[0] + hi[0]) * 0.5, (lo[1] + hi[1]) * 0.5];
        if l.x < lo[0] || l.x > hi[0] || l.z < lo[1] || l.z > hi[1] {
            dir = [c[0] - l.x, c[1] - l.z];
        }
        let stop = (h >> 16).is_multiple_of(5);
        let sprint = (h >> 20).is_multiple_of(3);
        let jump = (h >> 24).is_multiple_of(4) && t % 11 == 0;
        (Input { forward: if stop { 0.0 } else { 1.0 }, sprint, jump, ..Default::default() }, s.yaw_for(dir))
    })
}

#[derive(Clone, Copy, Default)]
struct Tally {
    ticks: usize,
    pen: usize,
    jumps: usize,
    through: usize,
    off: usize,
    runs: usize,
}

const START: u32 = 40;

fn stroll(mk: fn() -> Scene, area: ([f64; 2], [f64; 2], f64), motion: Option<Motion>, lat: usize, seed: u32) -> Tally {
    let (lo, hi, top) = area;
    let mut setup = Setup::new(mk(), Quat::IDENTITY);
    let ends = setup.scene.voxels.iter().fold([0i32; 2], |m, (v, _)| [m[0].max(v.x + 1), m[1].max(v.z + 1)]);
    setup.motion = motion.map(|m| -> Motion {
        Box::new(move |t| {
            let (lin, ang) = m(t);
            let k = (t as f32 / START as f32).min(1.0);
            (lin.map(|v| v * k), ang.map(|v| v * k))
        })
    });
    setup.link = Link::server(lat);
    setup.link.lag_error = (seed % 3) as i32 - 1;
    let mut sim = Sim::new(setup);
    sim.run(20, &idle());
    sim.log.clear();
    let drv = wander(lo, hi, seed * 1009 + lat as u32 * 7);
    let mut t = Tally { runs: 1, ..Default::default() };
    for _ in 0..20 {
        sim.run(20, &drv);
        if sim.log.last().unwrap().local.y < top - 0.7 {
            let k = sim.log.iter().position(|s| s.local.y < top - 0.25).unwrap();
            let at = sim.log[k].local;
            let inside = at.x > 0.0 && at.x < ends[0] as f64 && at.z > 0.0 && at.z < ends[1] as f64;
            t.through = inside as usize;
            t.off = !inside as usize;
            if std::env::var("CHUTES").is_ok() {
                let path: Vec<String> = sim.log[k.saturating_sub(4)..(k + 3).min(sim.log.len())].iter().map(|s| format!("({:.2} {:.2} {:.2})", s.local.x, s.local.y, s.local.z)).collect();
                println!("CHUTE {} {} ping {} graine {seed} tick {k} {}", if inside { "travers" } else { "bord" }, mk().name, lat, path.join(" "));
            }
            break;
        }
    }
    let on = sim.log.iter().take_while(|s| s.local.y >= top - 0.7);
    for s in on {
        t.ticks += 1;
        t.pen += (s.pen >= 0.1) as usize;
        t.jumps += (s.jump > 0.2) as usize;
    }
    t
}

#[test]
fn connecte() {
    const SEEDS: u32 = 12;
    const THREADS: usize = 6;
    type Place = (fn() -> Scene, ([f64; 2], [f64; 2], f64));
    let scenes: [Place; 3] = [(scene::deck, ([1.5, 1.5], [13.5, 13.5], 1.0)), (scene::boat, ([1.45, 0.8], [3.55, 10.2], 2.0)), (scene::fences, ([0.8, 0.8], [8.2, 8.2], 1.0))];
    let motions: [(&str, fn() -> Option<Motion>); 6] = [
        ("fixe", || None),
        ("bateau", || Some(boat_motion())),
        ("tourne", || Some(Box::new(|_| ([0.0; 3], [0.0, 0.2, 0.0])))),
        ("avance", || Some(Box::new(|t| ([(t as f32 * 0.01).sin() * 3.0, 0.0, 3.0], [0.0, 0.05, 0.0])))),
        ("voiture", || Some(car_motion())),
        ("volant", || Some(flyer_motion())),
    ];
    let mut jobs = Vec::new();
    for m in 0..motions.len() {
        for s in 0..scenes.len() {
            for lat in [1usize, 3] {
                jobs.extend((0..SEEDS).map(|seed| (m, s, lat, seed)));
            }
        }
    }
    let next = std::sync::atomic::AtomicUsize::new(0);
    let sums = std::sync::Mutex::new(std::collections::BTreeMap::<(usize, usize, usize), Tally>::new());
    std::thread::scope(|sc| {
        for _ in 0..THREADS {
            sc.spawn(|| {
                while let Some(&(m, s, lat, seed)) = jobs.get(next.fetch_add(1, std::sync::atomic::Ordering::Relaxed)) {
                    let t = stroll(scenes[s].0, scenes[s].1, motions[m].1(), lat, seed);
                    let mut all = sums.lock().unwrap();
                    let sum = all.entry((m, s, lat)).or_default();
                    sum.ticks += t.ticks;
                    sum.pen += t.pen;
                    sum.jumps += t.jumps;
                    sum.through += t.through;
                    sum.off += t.off;
                    sum.runs += t.runs;
                }
            });
        }
    });
    let mut total = Tally::default();
    let mut still = 0;
    for ((m, s, lat), t) in sums.into_inner().unwrap() {
        println!("{:<8} {:<8} ping {:>3} | dans un mur {:>5.2} % | corrections {:>3} | à travers le sol {:>2} | par le bord {:>2} | sur {}", motions[m].0, (scenes[s].0)().name, lat * 100, 100.0 * t.pen as f64 / t.ticks.max(1) as f64, t.jumps, t.through, t.off, t.runs);
        total.ticks += t.ticks;
        total.pen += t.pen;
        total.jumps += t.jumps;
        total.through += t.through;
        still += if motions[m].0 == "fixe" { t.through } else { 0 };
        total.off += t.off;
        total.runs += t.runs;
    }
    let share = 100.0 * total.pen as f64 / total.ticks as f64;
    println!("TOTAL dans un mur {share:.2} % · corrections {} · à travers le sol {} · par le bord {} · sur {}", total.jumps, total.through, total.off, total.runs);
    assert!(still == 0, "sol traversé sur une structure immobile : {still}");
    assert!(share < 1.6 && total.through <= 55, "dans un mur {share:.2} %, sol traversé {}", total.through);
}

#[test]
fn trace_connecte() {
    let lat: usize = std::env::var("LEGO_PING").ok().and_then(|v| v.parse().ok()).unwrap_or(3);
    let (mk, lo, hi): (fn() -> Scene, [f64; 2], [f64; 2]) = match std::env::var("LEGO_SCENE").as_deref() {
        Ok("bateau") => (scene::boat, [1.45, 0.8], [3.55, 10.2]),
        Ok("clôture") => (scene::fences, [0.8, 0.8], [8.2, 8.2]),
        _ => (scene::deck, [1.5, 1.5], [13.5, 13.5]),
    };
    let mut setup = Setup::new(mk(), Quat::IDENTITY);
    setup.motion = match std::env::var("LEGO_MOTION").as_deref() {
        Ok("bateau") => Some(boat_motion()),
        Ok("tourne") => Some(Box::new(|_| ([0.0; 3], [0.0, 0.2, 0.0]))),
        Ok("avance") => Some(Box::new(|t| ([(t as f32 * 0.01).sin() * 3.0, 0.0, 3.0], [0.0, 0.05, 0.0]))),
        Ok("voiture") => Some(car_motion()),
        Ok("volant") => Some(flyer_motion()),
        _ => None,
    };
    setup.link = Link::server(lat);
    setup.link.lag_error = std::env::var("LEGO_ECART").ok().and_then(|v| v.parse().ok()).unwrap_or(0);
    let mut sim = Sim::new(setup);
    sim.run(20, &idle());
    let drv = wander(lo, hi, lat as u32 * 7 + std::env::var("LEGO_SEED").ok().and_then(|v| v.parse().ok()).unwrap_or(1));
    let from: u32 = std::env::var("LEGO_AT").ok().and_then(|v| v.parse().ok()).unwrap_or(0);
    let n: u32 = std::env::var("LEGO_TICKS").ok().and_then(|v| v.parse().ok()).unwrap_or(300);
    for t in 0..from + n {
        sim.run(1, &drv);
        if t >= from && std::env::var_os("LEGO_ETAT").is_some() {
            println!("t{} {}", sim.log.last().unwrap().tick, sim.state());
        }
    }
    for s in sim.log.iter().filter(|s| s.tick >= from) {
        println!("t{:>4} local ({:.3},{:.3},{:.3}) v ({:+.3},{:+.3},{:+.3}) sol {} forcé {} pén {:.2} saut {:.3} boîtes {} ch {} g {} | {}", s.tick, s.local.x, s.local.y, s.local.z, s.vel.x, s.vel.y, s.vel.z, s.on_ground as u8, s.forced as u8, s.pen, s.jump, s.boxes, s.churn, s.ghosts, s.acts);
    }
}

#[test]
fn connecte_penche() {
    let ticks: u32 = std::env::var("LEGO_DUREE").ok().and_then(|v| v.parse().ok()).unwrap_or(1800);
    for (rn, rot) in rotations().into_iter().filter(|r| r.0 != "droit") {
        for lat in [1usize, 3] {
            for err in [0i32, -1, 1] {
                let mut setup = Setup::new(scene::deck(), rot);
                setup.motion = None;
                setup.link = Link::server(lat);
                setup.link.lag_error = err;
                let mut sim = Sim::new(setup);
                sim.run(20, &idle());
                sim.log.clear();
                let drv = wander([1.5, 1.5], [13.5, 13.5], lat as u32 * 7 + (err + 1) as u32);
                sim.run(ticks, &drv);
                let shifts = sim.log.iter().filter(|s| s.acts.contains("Shift")).count();
                let jumps = sim.log.iter().filter(|s| s.jump > 0.2).count();
                let pen = sim.log.iter().filter(|s| s.pen >= 0.1).count();
                let forced = sim.log.iter().filter(|s| s.forced).count();
                let mut flips = 0;
                for w in sim.log.windows(2) {
                    if w[0].on_ground && !w[1].on_ground && w[1].vel.y <= 0.0 {
                        flips += 1;
                    }
                }
                let mut zig = 0;
                for w in sim.log.windows(3) {
                    let (a, b) = (w[1].local.y - w[0].local.y, w[2].local.y - w[1].local.y);
                    if a * b < 0.0 && a.abs() > 0.02 && b.abs() > 0.02 {
                        zig += 1;
                    }
                }
                let mut rough = 0.0;
                let mut steps = 0;
                for w in sim.log.windows(3) {
                    let (a, b) = (w[1].local.y - w[0].local.y, w[2].local.y - w[1].local.y);
                    if w.iter().all(|s| s.vel.x.hypot(s.vel.z) > 0.05) && a.abs() < 0.7 && b.abs() < 0.7 {
                        rough += (b - a).abs();
                        if (b - a).abs() > 0.05 {
                            steps += 1;
                        }
                    }
                }
                println!("{rn:<10} ping {} écart {:+} | shift {shifts} saut {jumps} pén {pen} forcé {forced} envols {flips} zigzag {zig} rugo {rough:.1} marches {steps}", lat * 100, err);
            }
        }
    }
}

#[test]
fn trace_penche() {
    let rot = rotations().into_iter().find(|r| r.0 == std::env::var("LEGO_ROT").unwrap_or("penché 30".into())).unwrap().1;
    let lat: usize = std::env::var("LEGO_PING").ok().and_then(|v| v.parse().ok()).unwrap_or(1);
    let mut setup = Setup::new(scene::deck(), rot);
    setup.motion = None;
    setup.link = Link::server(lat);
    let mut sim = Sim::new(setup);
    sim.run(20, &idle());
    sim.log.clear();
    let drv = wander([1.5, 1.5], [13.5, 13.5], lat as u32 * 7 + 1);
    sim.run(1800, &drv);
    let from: u32 = std::env::var("LEGO_AT").ok().and_then(|v| v.parse().ok()).unwrap_or(0);
    let n: u32 = std::env::var("LEGO_TICKS").ok().and_then(|v| v.parse().ok()).unwrap_or(60);
    let first = sim.log.iter().position(|s| s.acts.contains("Shift") && s.tick >= from).unwrap_or(0);
    for s in sim.log.iter().skip(first.saturating_sub(4)).take(n as usize) {
        println!("t{:>4} local ({:.3},{:.3},{:.3}) v ({:+.3},{:+.3},{:+.3}) sol {} forcé {} pén {:.2} saut {:.3} boîtes {} | {}", s.tick, s.local.x, s.local.y, s.local.z, s.vel.x, s.vel.y, s.vel.z, s.on_ground as u8, s.forced as u8, s.pen, s.jump, s.boxes, s.acts);
    }
}

#[test]
fn ride_ignore_pic_de_surface() {
    use crate::lego::player::Support;
    use crate::lego::ride::{Carried, Ride, Seen};
    use rapier3d::glamx::DVec3;
    let seen = Seen { y: 10.0, on_ground: true, vy: 0.0, fresh: true, placing: false, paced: false, owed: 0 };
    let carry = Some(Carried { body: 1, d: DVec3::new(0.05, 0.0, 0.0), airborne: false });
    let floor = |top: f64| Some(Support { top, under: Some(top) });
    let mut ride = Ride::default();
    for _ in 0..4 {
        let o = ride.step(seen, carry, None, floor(10.0), 1);
        assert!(o.shift.y.abs() < 1e-9 && o.push.y.abs() < 1e-9);
    }
    let o = ride.step(seen, carry, None, floor(10.25), 1);
    assert!(o.push.y.abs() < 1e-9, "un pic d'un tick ne doit pas soulever");
    let o = ride.step(seen, carry, None, floor(10.0), 1);
    assert!(o.push.y.abs() < 0.1);
    let mut ride = Ride::default();
    for _ in 0..3 {
        ride.step(seen, carry, None, floor(10.0), 1);
    }
    ride.step(seen, carry, None, floor(10.1), 1);
    let o = ride.step(seen, carry, None, floor(10.1), 1);
    assert!(o.push.y > 0.05, "une marche stable doit soulever");
}

#[test]
fn rampe_droite() {
    for (rn, rot) in rotations().into_iter().filter(|r| r.0 == "tangage 10" || r.0 == "mixte" || r.0 == "roulis 20") {
        for sprint in [false, true] {
            let across = rn == "roulis 20";
            for (dn, dir, from) in [("monte", [0.0, 1.0], 2.0), ("descend", [0.0, -1.0], 12.5)] {
                let dir = if across { [dir[1], 0.0] } else { dir };
                let mut sc = scene::deck();
                sc.spawn = if across { [from, 1.0, 7.5] } else { [7.5, 1.0, from] };
                let mut setup = Setup::new(sc, rot);
                setup.motion = None;
                setup.link = Link::server(2);
                let mut sim = Sim::new(setup);
                sim.run(20, &idle());
                let mut ys = Vec::new();
                let hits = 0;
                for _ in 0..40 {
                    sim.client.yaw = sim.yaw_for(dir);
                    sim.step(Input { forward: 1.0, sprint, ..Default::default() });
                    ys.push(sim.client.pos.y);
                }
                let d: Vec<f64> = ys.windows(2).skip(8).take(24).map(|w| w[1] - w[0]).collect();
                let mean = d.iter().sum::<f64>() / d.len() as f64;
                let dev = (d.iter().map(|x| (x - mean).powi(2)).sum::<f64>() / d.len() as f64).sqrt();
                let flat = d.iter().filter(|x| x.abs() < 0.005).count();
                let line: Vec<String> = d.iter().map(|x| format!("{:+.3}", x)).collect();
                println!("{rn:<10} {} {dn:<7} moy {mean:+.4} écart {dev:.4} nuls {flat} heurts {hits} | {}", if sprint { "sprint" } else { "marche" }, line.join(" "));
            }
        }
    }
}

#[test]
fn plafond_bas_bloque_la_marche() {
    let mut s = scene::deck();
    s.spawn = [7.5, 1.0, 3.5];
    s.shape(7, 1, 6, 101, &[[0, 0, 0, 16, 8, 16]]);
    s.fill([5, 3, 5], [9, 3, 8], 0);
    let mut setup = Setup::new(s, Quat::IDENTITY);
    setup.motion = None;
    setup.link = Link::server(2);
    let mut sim = Sim::new(setup);
    sim.run(20, &idle());
    let mut top = f64::MIN;
    let mut push = 0.0f64;
    for _ in 0..60 {
        sim.client.yaw = sim.yaw_for([0.0, 1.0]);
        let st = sim.step(Input { forward: 1.0, ..Default::default() });
        if std::env::var_os("LEGO_TRACE").is_some() {
            let l = sim.local();
            println!("t local ({:.3},{:.3},{:.3}) v {:.3} sol {} | {}", l.x, l.y, l.z, st.vel.y, st.on_ground as u8, st.acts);
        }
        top = top.max(sim.local().y);
        push = push.max(st.jump);
    }
    let l = sim.local();
    println!("plafond bas : y max {top:.3} fin ({:.3},{:.3},{:.3}) poussée max {push:.3}", l.x, l.y, l.z);
    assert!(top < 1.3, "le joueur ne doit pas monter la marche sous un plafond trop bas");
    assert!(push < 0.2, "aucune expulsion");
}
