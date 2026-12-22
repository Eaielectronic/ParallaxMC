use rapier3d::glamx::Quat;

use super::super::harness::{Driver, Link, Setup, Sim};
use super::super::mc::{Input, STEP};
use super::super::scene::Scene;
use super::{run, walk};

fn mur() -> Scene {
    let mut s = Scene { name: "mur penché", spawn: [4.5, 1.0, 3.5], walk: [0.0, 1.0], steps: 80, ..Default::default() };
    s.fill([-2, 0, -2], [11, 0, 9], 0);
    s.fill([-2, 1, 6], [11, 4, 6], 0);
    s
}

struct Outcome {
    rise: f64,
    deep: f64,
    sink: f64,
}

fn walk_into(tilt: f32, latency: usize) -> Outcome {
    let (_, sim) = run(mur(), Quat::from_rotation_x(tilt.to_radians()), None, walk([0.0, 1.0], false), 80, 20, latency);
    let mut o = Outcome { rise: 0.0, deep: 0.0, sink: 0.0 };
    for s in sim.log.iter() {
        o.rise = o.rise.max(s.local.y - 1.0);
        if s.local.z < 5.7 {
            o.sink = o.sink.max(1.0 - s.local.y);
        }
        if s.local.y < 4.9 {
            o.deep = o.deep.max(s.local.z + 0.3 - 6.0);
        }
    }
    o
}

#[test]
fn mur_penche_ne_se_grimpe_pas() {
    let mut bad = Vec::new();
    for tilt in [-25.0f32, -15.0, -8.0, -4.0, -2.0, 2.0, 4.0, 8.0, 15.0, 25.0] {
        for latency in [0, 1, 2, 3] {
            let o = walk_into(tilt, latency);
            let lean = tilt.abs().to_radians().tan() as f64 * 1.8;
            println!("mur penché {tilt:+}° latence {latency} : montée {:.3} profondeur {:.3} enfoncement {:.3}", o.rise, o.deep, o.sink);
            if tilt.abs() <= 15.0 && (o.rise > STEP || o.deep > 0.15 + lean || o.sink > 0.15) {
                bad.push((tilt, latency));
            }
        }
    }
    assert!(bad.is_empty(), "mur penché mal tenu : {bad:?}");
}

#[test]
fn trace_mur() {
    let Ok(t) = std::env::var("TMUR") else { return };
    let mut it = t.split(',');
    let tilt: f32 = it.next().unwrap().parse().unwrap();
    let latency: usize = it.next().map_or(0, |v| v.parse().unwrap());
    let from: u32 = it.next().map_or(0, |v| v.parse().unwrap());
    let to: u32 = it.next().map_or(80, |v| v.parse().unwrap());
    let mut setup = Setup::new(mur(), Quat::from_rotation_x(tilt.to_radians()));
    setup.link = Link::direct(latency);
    let mut sim = Sim::new(setup);
    let still: Driver = Box::new(|_, _| (Input::default(), 0.0));
    sim.run(20, &still);
    let go = walk([0.0, 1.0], std::env::var_os("TSAUT").is_some());
    for k in 0..to {
        sim.run(1, &go);
        let s = sim.log.last().unwrap();
        println!("t{} local ({:.3},{:.3},{:.3}) sol {} pen {:.3} acts {}", s.tick, s.local.x, s.local.y, s.local.z, s.on_ground, s.pen, s.acts);
        if k < from {
            continue;
        }
        let bb = sim.client.aabb();
        let mut rows: Vec<String> = Vec::new();
        for b in sim.boxes.iter() {
            if b.max.x > bb.min.x && b.min.x < bb.max.x && b.max.y > bb.min.y - 0.3 && b.min.y < bb.max.y + 0.7 && b.max.z > bb.max.z - 0.6 && b.min.z < bb.max.z + 0.4 {
                let over = b.min.z < bb.max.z && b.max.z > bb.min.z && b.min.y < bb.max.y && b.max.y > bb.min.y;
                rows.push(format!("y{:.2}..{:.2} z{:+.3}..{:+.3} t{:.2}{}", b.min.y - bb.min.y, b.max.y - bb.min.y, b.min.z - bb.max.z, b.max.z - bb.max.z, b.max.x - b.min.x, if over { " DANS" } else { "" }));
            }
        }
        rows.sort();
        rows.dedup();
        for r in rows {
            println!("    {r}");
        }
        if std::env::var_os("TCLE").is_some() {
            println!("    {}", sim.keys().replace(" | ", "\n    "));
        }
    }
}

fn jump_into(tilt: f32, latency: usize) -> f64 {
    let go: Driver = Box::new(move |_, s: &Sim| (Input { forward: 1.0, jump: true, ..Default::default() }, s.yaw_for([0.0, 1.0])));
    let (_, sim) = run(mur(), Quat::from_rotation_x(tilt.to_radians()), None, go, 120, 20, latency);
    sim.log.iter().filter(|s| s.on_ground).map(|s| s.local.y - 1.0).fold(0.0, f64::max)
}

#[test]
fn mur_penche_ne_se_grimpe_pas_en_sautant() {
    let mut bad = Vec::new();
    let cases = [4.0f32, 8.0, 15.0].iter().flat_map(|&t| (0..4).map(move |l| (t, l))).chain([(-4.0, 0), (-8.0, 0), (-15.0, 0)]);
    for (tilt, latency) in cases {
        {
            let rise = jump_into(tilt, latency);
            println!("mur penché {tilt:+}° latence {latency} en sautant : posé à {rise:.3} au-dessus du plancher");
            if rise > 0.3 {
                bad.push((tilt, latency, rise));
            }
        }
    }
    assert!(bad.is_empty(), "mur penché grimpé en sautant : {bad:?}");
}
