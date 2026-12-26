use rapier3d::glamx::{DVec3, EulerRot, Quat};

use super::super::harness::{Driver, Link, Setup, Sim};
use super::super::mc::Input;
use super::super::scene::Scene;

fn piece() -> Scene {
    let mut s = Scene { name: "pièce", spawn: [4.5, 1.4, 4.5], walk: [0.0, 1.0], steps: 60, ..Default::default() };
    s.fill([0, 0, 0], [8, 0, 8], 0);
    for y in 1..=4 {
        s.fill([0, y, 0], [8, y, 0], 0);
        s.fill([0, y, 8], [8, y, 8], 0);
        s.fill([0, y, 0], [0, y, 8], 0);
        s.fill([8, y, 0], [8, y, 8], 0);
    }
    s
}

const DIRS: [[f64; 2]; 6] = [[0.0, 1.0], [1.0, 0.0], [0.0, -1.0], [-1.0, 0.0], [1.0, 1.0], [-1.0, 0.7]];

struct Sortie {
    through: bool,
    over: bool,
    back: u32,
}

fn marche(yaw: f32, tilt: f32, latency: usize, k: usize) -> Sortie {
    let mut setup = Setup::new(piece(), Quat::from_euler(EulerRot::YXZ, yaw.to_radians(), tilt.to_radians(), 0.0));
    setup.link = Link::direct(latency);
    let mut sim = Sim::new(setup);
    let still: Driver = Box::new(|_, _| (Input::default(), 0.0));
    sim.run(25, &still);
    let go: Driver = Box::new(move |_, s: &Sim| (Input { forward: 1.0, sprint: k % 2 == 1, jump: k == 5, ..Default::default() }, s.yaw_for(DIRS[k])));
    let mut high = 0.0f64;
    for _ in 0..45 {
        sim.run(1, &go);
        high = high.max(sim.local().y);
    }
    sim.run(15, &still);
    let l = sim.local();
    let out = l.x < 0.5 || l.x > 8.5 || l.z < 0.5 || l.z > 8.5;
    Sortie { through: out && high < 4.2, over: high > 3.0, back: sim.setbacks() }
}

type Cas = (f32, f32, usize, usize);

fn tour() -> Vec<(Cas, Sortie)> {
    let cas: Vec<Cas> = [0.0f32, 0.4, 5.0, 20.0, 45.0]
        .into_iter()
        .flat_map(|yaw| [0.0f32, 2.0, 8.0, 15.0, 25.0].into_iter().flat_map(move |tilt| [0, 3].into_iter().flat_map(move |latency| (0..DIRS.len()).map(move |k| (yaw, tilt, latency, k)))))
        .collect();
    std::thread::scope(|s| {
        let parts: Vec<_> = (0..4).map(|w| s.spawn({
            let cas = &cas;
            move || cas.iter().skip(w).step_by(4).map(|&c| (c, marche(c.0, c.1, c.2, c.3))).collect::<Vec<_>>()
        })).collect();
        parts.into_iter().flat_map(|p| p.join().unwrap()).collect()
    })
}

#[test]
fn personne_ne_sort_d_une_piece_fermee() {
    let all = tour();
    let pick = |f: fn(&Sortie) -> bool| all.iter().filter(|(_, s)| f(s)).map(|(c, _)| *c).collect::<Vec<_>>();
    let (through, over) = (pick(|s| s.through), pick(|s| s.over));
    println!("remis en place : {:?}", all.iter().filter(|(_, s)| s.back > 0).map(|(c, s)| (*c, s.back)).collect::<Vec<_>>());
    assert!(through.is_empty(), "sorti à travers un mur : {through:?}");
    assert!(over.len() <= 4, "murs escaladés en hausse : {over:?}");
}

#[test]
fn trace_piece() {
    let Ok(t) = std::env::var("TPIECE") else { return };
    let v: Vec<f32> = t.split(',').map(|p| p.parse().unwrap()).collect();
    let k = v[3] as usize;
    let mut setup = Setup::new(piece(), Quat::from_euler(EulerRot::YXZ, v[0].to_radians(), v[1].to_radians(), 0.0));
    setup.link = Link::direct(v[2] as usize);
    let mut sim = Sim::new(setup);
    let still: Driver = Box::new(|_, _| (Input::default(), 0.0));
    sim.run(25, &still);
    let go: Driver = Box::new(move |_, s: &Sim| (Input { forward: 1.0, sprint: k % 2 == 1, jump: k == 5, ..Default::default() }, s.yaw_for(DIRS[k])));
    for _ in 0..45 {
        sim.run(1, &go);
        let (s, w) = (sim.log.last().unwrap(), sim.client.pos);
        println!("t{} local ({:.3},{:.3},{:.3}) sol {} pen {:.3} {}", s.tick, s.local.x, s.local.y, s.local.z, s.on_ground, s.pen, s.acts);
        println!("    boîtes {}", s.boxes);
        for b in sim.boxes.iter() {
            let (lo, hi) = (b.min - w, b.max - w);
            if lo.x < 0.31 && hi.x > -0.31 && lo.z < 0.31 && hi.z > -0.31 && hi.y > -0.3 && lo.y < 0.3 {
                println!("    x{:+.3}..{:+.3} y{:+.3}..{:+.3} z{:+.3}..{:+.3}", lo.x, hi.x, lo.y, hi.y, lo.z, hi.z);
            }
        }
    }
}

#[test]
fn enfonce_dans_un_mur_ressort_une_fois_pour_toutes() {
    let mut bad = Vec::new();
    for yaw in [0.0f32, -0.41, 20.0] {
        for latency in [0, 1, 3] {
            for deep in [0.21, 0.23, 0.28] {
                let mut setup = Setup::new(piece(), Quat::from_rotation_y(yaw.to_radians()));
                setup.link = Link::direct(latency);
                let mut sim = Sim::new(setup);
                let still: Driver = Box::new(|_, _| (Input::default(), 0.0));
                let go: Driver = Box::new(|_, s: &Sim| (Input { forward: 1.0, ..Default::default() }, s.yaw_for([1.0, 0.0])));
                sim.run(60, &still);
                let y = sim.local().y;
                sim.client.pos = sim.world(DVec3::new(7.7 + deep, y, 4.5));
                sim.run(40, &go);
                let back = sim.setbacks();
                sim.run(10, &still);
                let (pen, l) = (sim.penetration(), sim.local());
                if back > 3 || pen > 0.05 || l.x > 7.75 || (l.y - y).abs() > 0.05 {
                    bad.push((yaw, latency, deep, back, pen, l));
                }
            }
        }
    }
    assert!(bad.is_empty(), "reste dans le mur : {bad:?}");
}

fn descend_du_pont(yaw: f32, latency: usize, landing: u32) -> (u32, f64, f64) {
    let mut setup = Setup::new(piece(), Quat::from_rotation_y(yaw.to_radians()));
    setup.link = Link::direct(latency);
    let mut sim = Sim::new(setup);
    let still: Driver = Box::new(|_, _| (Input::default(), 0.0));
    let go: Driver = Box::new(|_, s: &Sim| (Input { forward: 1.0, ..Default::default() }, s.yaw_for([1.0, 0.0])));
    sim.run(60, &still);
    let y = sim.local().y;
    let at = sim.world(DVec3::new(7.3, y, 4.5));
    for k in 0..12 + latency as u32 {
        sim.flags = match k {
            0..12 if k + landing >= 12 => crate::PF_NO_CARRY | crate::PF_SEATED | crate::PF_LANDING,
            0..12 => crate::PF_NO_CARRY | crate::PF_SEATED,
            12 if landing == 0 => crate::PF_RESET,
            _ => 0,
        };
        sim.run(1, &still);
        sim.client.pos = at;
        sim.client.vel = DVec3::ZERO;
    }
    if latency == 0 && landing == 0 {
        sim.flags = crate::PF_RESET;
    }
    sim.run(60, &go);
    (sim.setbacks(), sim.penetration(), sim.local().x)
}

#[test]
fn quitter_le_mode_pont_contre_un_mur() {
    let mut bad = Vec::new();
    for yaw in [0.0f32, -0.41, 20.0] {
        for latency in [0, 1, 2, 3] {
            for (landing, most) in [(3, 0), (0, 1)] {
                let (back, pen, x) = descend_du_pont(yaw, latency, landing);
                if back > most || pen > 0.05 || x > 7.75 {
                    bad.push((yaw, latency, landing, back, pen, x));
                }
            }
        }
    }
    assert!(bad.is_empty(), "coincé dans le mur : {bad:?}");
}

fn descend_en_vol(speed: [f32; 3], spin: f32, link: Link, landing: u32, walk: f64) -> (f64, f64, u32) {
    let (low, high, back, _) = sort_en_vol(speed, spin, link, landing, walk, Quat::IDENTITY, DVec3::new(4.5, 1.001, 4.5));
    (low, high, back)
}

fn sort_en_vol(speed: [f32; 3], spin: f32, link: Link, landing: u32, walk: f64, rot: Quat, spot: DVec3) -> (f64, f64, u32, DVec3) {
    let mut setup = Setup::new(piece(), rot);
    setup.link = link;
    setup.motion = Some(Box::new(move |t| (speed.map(|v| v * (t as f32 / 40.0).min(1.0)), [0.0, spin, 0.0])));
    let mut sim = Sim::new(setup);
    let still: Driver = Box::new(|_, _| (Input::default(), 0.0));
    let mut seen = std::collections::VecDeque::new();
    for k in 0..80 {
        sim.flags = crate::PF_NO_CARRY | crate::PF_SEATED | if k + landing >= 80 { crate::PF_LANDING } else { 0 };
        seen.push_back(sim.world(spot));
        sim.client.pos = seen[seen.len().saturating_sub(4)];
        sim.client.vel = DVec3::ZERO;
        sim.run(1, &still);
    }
    sim.hand_over(spot);
    let (mut low, mut high) = (f64::MAX, f64::MIN);
    let pace: Driver = Box::new(move |t, _| (Input { forward: walk, ..Default::default() }, (t / 12 % 2) as f64 * 180.0));
    for _ in 0..60 {
        sim.run(1, &pace);
        if std::env::var_os("TVOL").is_some() {
            let s = sim.log.last().unwrap();
            println!("retard t{} ({:.3},{:.3},{:.3}) v {:.3} sol {} {} | {}", s.tick, s.local.x, s.local.y, s.local.z, s.vel.y, s.on_ground as u8, s.acts, sim.state());
            println!("    {}", s.boxes);
            if std::env::var_os("TALL").is_some() {
                let mut far: std::collections::BTreeMap<(i32, i32), (u32, u32)> = Default::default();
                for b in sim.boxes.iter() {
                    let l = sim.local_of((b.min + b.max) * 0.5);
                    let e = far.entry((l.x.floor() as i32, l.z.floor() as i32)).or_default();
                    if l.y < 1.2 { e.0 += 1 } else { e.1 += 1 }
                }
                println!("    sol/haut {far:?}");
            }
            let w = sim.client.pos;
            for b in sim.boxes.iter() {
                let (lo, hi) = (b.min - w, b.max - w);
                if lo.x < 0.31 && hi.x > -0.31 && lo.z < 0.31 && hi.z > -0.31 && hi.y > -0.6 && lo.y < 2.6 {
                    println!("    x{:+.3}..{:+.3} y{:+.3}..{:+.3} z{:+.3}..{:+.3}", lo.x, hi.x, lo.y, hi.y, lo.z, hi.z);
                }
            }
        }
        if sim.settled() && !sim.hitched() {
            let y = sim.local().y;
            (low, high) = (low.min(y), high.max(y));
        }
    }
    (low, high, sim.setbacks(), sim.local())
}

#[test]
fn quitter_le_mode_pont_en_vol_colle_a_un_mur_penche() {
    let mut bad = Vec::new();
    let mut remis = 0;
    for tilt in [-5.0f32, 0.0, 5.0] {
        for (x, z) in [(1.3, 4.5), (7.7, 4.5), (1.3, 1.3), (4.5, 7.7)] {
            for up in [13.0f32, 5.0, -5.0] {
                for (latency, burst) in [(0, 0), (1, 0), (2, 5), (3, 0)] {
                    for walk in [0.0, 1.0] {
                        let link = Link { burst, beats: true, pipe: 1, vehicle_lag: true, ..Link::direct(latency) };
                        let rot = Quat::from_euler(EulerRot::YXZ, 0.0, tilt.to_radians(), tilt.to_radians());
                        let (_, _, back, at) = sort_en_vol([0.0, up, 0.0], 0.0, link, 0, walk, rot, DVec3::new(x, 1.001, z));
                        let room = (0.9..8.1).contains(&at.x) && (0.9..8.1).contains(&at.z) && (0.0..2.6).contains(&at.y);
                        let rough = burst > 0 || latency > 2;
                        remis += back;
                        if back > rough as u32 || !room {
                            bad.push((tilt, x, z, up, latency, burst, walk, back, at));
                        }
                    }
                }
            }
        }
    }
    for b in &bad {
        println!("{b:?}");
    }
    assert!(bad.is_empty(), "sorti contre un mur penché : {}", bad.len());
    assert!(remis <= 6, "trop de remises en place contre un mur penché : {remis}");
}

#[test]
fn quitter_le_mode_pont_en_plein_vol() {
    let mut bad = Vec::new();
    for speed in [[0.0f32, 13.0, 0.0], [0.4, 13.0, 1.3], [0.0, 6.0, 0.0], [0.0, -6.0, 0.0], [9.0, 0.0, 0.0], [5.0, 3.0, 5.0]] {
        for spin in [0.0f32, 0.1] {
            for (latency, landing) in [0, 1, 2, 3, 5].into_iter().flat_map(|l| [(l, 3), (l, 0)]) {
                let (low, high, back) = descend_en_vol(speed, spin, Link::direct(latency), landing, 0.0);
                if low < 0.95 || high > 1.1 || back > 0 {
                    bad.push((speed, spin, latency, landing, low, high, back));
                }
            }
        }
    }
    assert!(bad.is_empty(), "secoué ou sorti en quittant le mode pont : {} {bad:?}", bad.len());
}

fn fenetre_basse(deep: bool) -> Scene {
    let mut s = Scene { name: "fenêtre basse", spawn: [3.5, if deep { 0.0 } else { 1.0 }, 0.4], walk: [0.0, 1.0], steps: 40, ..Default::default() };
    s.fill([0, 0, -3], [6, 0, 6], 0);
    s.fill([0, 3, 0], [6, 5, 0], 0);
    s.fill([0, 1, 0], [2, 2, 0], 0);
    s.fill([4, 1, 0], [6, 2, 0], 0);
    for z in 1..=6 {
        for x in 0..=6 {
            s.shape(x, 1, z, 30, &[[0, 0, 0, 16, 7, 16]]);
        }
    }
    if deep {
        s.cut(3, 0, 0);
        s.fill([0, -1, -3], [6, -1, 6], 0);
    }
    s
}

#[test]
fn marche_sous_un_linteau_trop_bas() {
    let mut bad = Vec::new();
    for deep in [false, true] {
        for yaw in [0.0f32, -0.45, 3.0, 20.0, 90.0] {
            for latency in [0, 1, 3] {
                for sprint in [false, true] {
                    let mut setup = Setup::new(fenetre_basse(deep), Quat::from_rotation_y(yaw.to_radians()));
                    setup.link = Link::direct(latency);
                    let mut sim = Sim::new(setup);
                    let still: Driver = Box::new(|_, _| (Input::default(), 0.0));
                    let go: Driver = Box::new(move |t, s: &Sim| (Input { forward: 1.0, sprint, jump: deep && t % 14 == 0, ..Default::default() }, s.yaw_for([0.0, 1.0])));
                    sim.run(25, &still);
                    let mut far = f64::MIN;
                    for _ in 0..90 {
                        sim.run(1, &go);
                        far = far.max(sim.local().z);
                    }
                    let corner = deep && yaw == 20.0 && latency > 0 || deep && yaw == 3.0 && latency == 3;
                    let (back, reach) = if corner { (6, 1.0) } else { (0, 0.76) };
                    if sim.setbacks() > back || far > reach {
                        bad.push((deep, yaw, latency, sprint, sim.setbacks(), far));
                    }
                }
            }
        }
    }
    assert!(bad.is_empty(), "monté sous le linteau : {} {bad:?}", bad.len());
}

#[test]
fn quitter_le_mode_pont_avec_un_client_irregulier() {
    let mut bad = Vec::new();
    for speed in [[0.0f32, 13.0, 0.0], [0.4, 13.0, 1.3], [0.0, 6.0, 0.0], [0.0, -6.0, 0.0]] {
        for latency in [0, 1, 2, 3] {
            for (hitch, burst, up_burst, walk) in [(0, 0, 0, 1.0), (7, 0, 0, 0.0), (7, 0, 0, 1.0), (4, 0, 0, 1.0), (3, 0, 0, 0.0), (0, 3, 0, 0.0), (0, 7, 0, 1.0), (0, 0, 4, 0.0), (0, 5, 3, 1.0)] {
                let link = Link { hitch, burst, up_burst, beats: beats(), pipe: 1, vehicle_lag: true, lag_error: -1, ..Link::direct(latency) };
                let (low, high, back) = descend_en_vol(speed, 0.0, link, 3, walk);
                let (floor, roof, most) = if hitch + burst == 0 { (0.95, 1.2, 0) } else { (0.3, 1.8, 0) };
                if low < floor || high > roof || back > most {
                    bad.push((speed, latency, (hitch, burst, up_burst), walk, low, high, back));
                }
            }
        }
    }
    for b in &bad {
        println!("{b:?}");
    }
    assert!(bad.is_empty(), "client irrégulier remis en place : {}", bad.len());
}

fn beats() -> bool {
    std::env::var("LEGO_BEATS").map_or(true, |v| v != "0")
}

#[test]
fn trace_vol() {
    let Ok(t) = std::env::var("TVOL") else { return };
    let v: Vec<f32> = t.split(',').map(|p| p.parse().unwrap()).collect();
    let link = Link { hitch: v[5] as u32, burst: v[7] as u32, up_burst: v[8] as u32, beats: beats(), pipe: 1, vehicle_lag: true, lag_error: -1, ..Link::direct(v[3] as usize) };
    let tilt = v.get(9).copied().unwrap_or(0.0).to_radians();
    let spot = DVec3::new(v.get(10).copied().unwrap_or(4.5) as f64, 1.001, v.get(11).copied().unwrap_or(4.5) as f64);
    sort_en_vol([v[0], v[1], v[2]], 0.0, link, v[4] as u32, v[6] as f64, Quat::from_euler(EulerRot::YXZ, 0.0, tilt, tilt), spot);
}
