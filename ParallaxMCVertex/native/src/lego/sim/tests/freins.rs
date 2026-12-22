use rapier3d::glamx::{EulerRot, Quat};

use super::super::harness::{Driver, Link, Setup, Sim};
use super::super::mc::Input;
use super::super::scene;

const TILTS: [f32; 12] = [0.0, 0.02, 0.1, 0.3, 1.0, 2.0, 3.4, 5.0, 8.0, 12.0, 20.0, 30.0];
const YAWS: [f32; 3] = [0.0, 21.0, 45.0];
const WAYS: usize = 8;
const SETTLE: usize = 9;
const WALKABLE: f32 = 12.0;

fn marche(tilt: f32, yaw: f32, way: usize, sprint: bool) -> (usize, usize) {
    let mut setup = Setup::new(scene::deck(), Quat::from_euler(EulerRot::YXZ, yaw.to_radians(), tilt.to_radians(), 0.0));
    setup.scene.spawn = [7.5, 1.0, 7.5];
    setup.link = Link::server(2);
    let mut sim = Sim::new(setup);
    let still: Driver = Box::new(|_, _| (Input::default(), 0.0));
    sim.run(20, &still);
    let (s, c) = (way as f64 * std::f64::consts::TAU / WAYS as f64 + 0.1).sin_cos();
    let go: Driver = Box::new(move |_, m: &Sim| (Input { forward: 1.0, sprint, ..Default::default() }, m.yaw_for([s, c])));
    let (mut hits, mut ticks) = (0, 0);
    for t in 0..if sprint { 24 } else { 30 } {
        let was = sim.client.pos;
        sim.run(1, &go);
        let d = sim.client.pos - was;
        if t >= SETTLE {
            ticks += 1;
            hits += (d.x.hypot(d.z) < if sprint { 0.22 } else { 0.17 }) as usize;
        }
    }
    assert!(sim.local().y > 0.8, "passé à travers le sol : penché {tilt} lacet {yaw} sens {way} sprint {sprint}");
    (hits, ticks)
}

#[test]
fn un_sol_penche_ne_freine_pas() {
    let rows: Vec<(f32, bool, usize, usize)> = std::thread::scope(|s| {
        let parts: Vec<_> = TILTS.iter().map(|&tilt| s.spawn(move || {
            [false, true].map(|sprint| {
                let all = YAWS.iter().flat_map(|&yaw| (0..WAYS).map(move |w| marche(tilt, yaw, w, sprint)));
                let (h, t) = all.fold((0, 0), |a, b| (a.0 + b.0, a.1 + b.1));
                (tilt, sprint, h, t)
            })
        })).collect();
        parts.into_iter().flat_map(|p| p.join().unwrap()).collect()
    });
    for (tilt, sprint, h, t) in rows.iter() {
        println!("penche {tilt:>4} {} : {h} ticks freinés sur {t} ({:.1} %)", if *sprint { "sprint" } else { "marche" }, *h as f64 * 100.0 / *t as f64);
    }
    assert!(rows.iter().filter(|r| r.0 <= WALKABLE).all(|(_, _, h, t)| *h * 20 <= *t), "le sol penché freine le joueur");
}
