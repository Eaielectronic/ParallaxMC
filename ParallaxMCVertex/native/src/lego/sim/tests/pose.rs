use rapier3d::glamx::{EulerRot, Quat};

use super::super::harness::{Driver, Link, Setup, Sim};
use super::super::mc::Input;
use super::super::scene::Scene;

fn toit(extra: i32) -> Scene {
    let mut s = Scene { name: "toit", spawn: [4.7, 1.3, 4.3], walk: [0.0, 1.0], steps: 40, ..Default::default() };
    s.fill([0, 0, 0], [9, 0, 9], 0);
    s.fill([0, -3, 0], [0, -1, 9], 0);
    for k in 0..extra {
        s.put(9 - k, 1, 0, 0);
    }
    s
}

#[test]
fn poser_un_bloc_ne_fait_pas_tomber() {
    let mut bad = Vec::new();
    let mut n = 0;
    let mut deep: Vec<f64> = Vec::new();
    for yaw in [0.0f32, 0.41, 7.0, 30.0] {
        for tilt in [0.0f32, 0.001, -0.001, 0.02, -0.02, 0.3, 4.0, -4.0] {
            for latency in [0, 2, 3] {
                n += 1;
                let rot = Quat::from_euler(EulerRot::YXZ, yaw.to_radians(), tilt.to_radians(), 0.0);
                let mut setup = Setup::new(toit(0), rot);
                setup.link = Link::direct(latency);
                let mut sim = Sim::new(setup);
                let still: Driver = Box::new(|_, _| (Input::default(), 0.0));
                sim.run(40, &still);
                let before = sim.local().y;
                let bb = sim.client.aabb();
                let sunk = sim.boxes.iter().filter(|b| b.max.x > bb.min.x && b.min.x < bb.max.x && b.max.z > bb.min.z && b.min.z < bb.max.z && b.max.y > bb.min.y && b.min.y < bb.min.y + 0.5).map(|b| b.max.y - bb.min.y).fold(0.0, f64::max);
                deep.push(sunk);
                let mut low = before;
                for k in 1..=5 {
                    sim.rebuild(&toit(k), rot);
                    for _ in 0..12 {
                        sim.run(1, &still);
                        low = low.min(sim.local().y);
                    }
                }
                if before - low > 0.05 {
                    bad.push((yaw, tilt, latency, before - low));
                }
            }
        }
    }
    println!("chutes : {} sur {n}, déjà enfoncés avant : {} (max {:.3})", bad.len(), deep.iter().filter(|v| **v > 0.001).count(), deep.iter().fold(0.0f64, |a, b| a.max(*b)));
    assert!(bad.is_empty(), "poser un bloc fait tomber : {bad:?}");
}

fn renvois(rot: Quat, jitter: f32, edits: i32) -> (usize, usize) {
    let mut setup = Setup::new(toit(0), rot);
    setup.link = Link::direct(2);
    if jitter > 0.0 {
        setup.motion = Some(Box::new(move |t| {
            let s = if t % 2 == 0 { jitter } else { -jitter };
            ([s, -s, s * 0.5], [s * 0.1, 0.0, -s * 0.1])
        }));
    }
    let mut sim = Sim::new(setup);
    let still: Driver = Box::new(|_, _| (Input::default(), 0.0));
    sim.run(60, &still);
    let first = sim.log.len();
    for k in 1..=edits {
        sim.rebuild(&toit(k), rot);
        sim.run(10, &still);
    }
    sim.run(40, &still);
    let c: Vec<usize> = sim.log[first..].iter().map(|s| s.churn).collect();
    (c.iter().sum(), c.iter().copied().max().unwrap_or(0))
}

#[test]
fn boites_immobiles_si_rien_ne_bouge_vraiment() {
    let mut worst = 0;
    for yaw in [0.0f32, 0.41, 20.0] {
        for tilt in [0.0f32, 0.02, 5.0] {
            let rot = Quat::from_euler(EulerRot::YXZ, yaw.to_radians(), tilt.to_radians(), 0.0);
            let (tremble, peak) = renvois(rot, 0.02, 0);
            let (pose, top) = renvois(rot, 0.0, 5);
            println!("lacet {yaw} penché {tilt} : tremblement {tremble} (max {peak}/tick), 5 poses {pose} (max {top}/tick)");
            worst = worst.max(tremble).max(pose);
        }
    }
    println!("pire {worst}");
    assert!(worst <= 40, "boîtes renvoyées pour rien : {worst}");
}
