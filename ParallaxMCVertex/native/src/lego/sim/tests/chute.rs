use rapier3d::glamx::{DVec3, EulerRot, Quat};

use super::super::harness::{Driver, Link, Setup, Sim};
use super::super::mc::Input;
use super::super::scene::Scene;

fn estrade() -> Scene {
    let mut s = Scene { name: "estrade penchée", spawn: [4.5, 4.0, 8.5], walk: [0.0, -1.0], steps: 60, ..Default::default() };
    s.fill([-2, 0, -4], [11, 0, 12], 0);
    s.fill([-2, 1, 6], [11, 3, 12], 0);
    s
}

fn dedans(sim: &Sim) -> usize {
    let bb = sim.client.aabb();
    let c = (bb.min + bb.max) * 0.5;
    [0.4, 0.9, 1.2].iter().filter(|&&h| sim.shell_inside(sim.local_of(DVec3::new(c.x, bb.min.y + h, c.z)).as_vec3())).count()
}

fn chute(rot: Quat, latency: usize, dir: f64) -> (usize, f64) {
    let mut setup = Setup::new(estrade(), rot);
    setup.link = Link::direct(latency);
    let mut sim = Sim::new(setup);
    sim.e.world.cfg.slot_count = 160;
    let still: Driver = Box::new(|_, _| (Input::default(), 0.0));
    sim.run(20, &still);
    let go: Driver = Box::new(move |_, s: &Sim| (Input { forward: 1.0, ..Default::default() }, s.yaw_for([0.0, dir])));
    let mut worst = 0;
    let mut low = f64::MAX;
    for _ in 0..60 {
        sim.run(1, &go);
        worst = worst.max(dedans(&sim));
        low = low.min(sim.log.last().unwrap().local.y);
    }
    (worst, low)
}

#[test]
fn chute_le_long_d_une_estrade_penchee() {
    let mut bad = Vec::new();
    for (name, rot) in [("droit", Quat::IDENTITY), ("12°", Quat::from_rotation_x(12f32.to_radians())), ("-12°", Quat::from_rotation_x(-12f32.to_radians())), ("partie", Quat::from_euler(EulerRot::YXZ, 0.3, -0.21, 0.1))] {
        for latency in [0, 1, 2, 3] {
            let (inside, low) = chute(rot, latency, -1.0);
            println!("{name} latence {latency} : points du corps dans la structure {inside}, plus bas {low:.3}");
            if inside > 0 {
                bad.push((name, latency, inside));
            }
        }
    }
    assert!(bad.is_empty(), "joueur posé dans la structure après une chute : {bad:?}");
}

fn auvent() -> Scene {
    let mut s = Scene { name: "dessous soulevé", spawn: [10.5, 1.0, 6.5], walk: [-1.0, 0.0], steps: 60, ..Default::default() };
    s.fill([-2, 0, -2], [14, 0, 14], 0);
    s.fill([0, 2, 3], [7, 4, 10], 0);
    s
}

fn sous(rot: Quat, latency: usize) -> (usize, f64) {
    let mut setup = Setup::new(auvent(), rot);
    setup.link = Link::direct(latency);
    let mut sim = Sim::new(setup);
    sim.e.world.cfg.slot_count = 160;
    let still: Driver = Box::new(|_, _| (Input::default(), 0.0));
    sim.run(20, &still);
    let go: Driver = Box::new(move |t, s: &Sim| (Input { forward: 1.0, jump: t % 9 == 0, ..Default::default() }, s.yaw_for([-1.0, 0.0])));
    let mut run = 0;
    let mut longest = 0;
    for _ in 0..80 {
        sim.run(1, &go);
        if dedans(&sim) > 0 {
            run += 1;
            longest = longest.max(run);
        } else {
            run = 0;
        }
    }
    (longest, sim.log.last().unwrap().local.x)
}

#[test]
fn ne_passe_pas_sous_un_bord_souleve() {
    let mut bad = Vec::new();
    for (name, rot) in [("droit", Quat::IDENTITY), ("maison", Quat::from_xyzw(-0.1065, 0.0100, 0.0519, 0.9929).normalize()), ("autre sens", Quat::from_rotation_z(-8f32.to_radians()))] {
        for latency in [0, 1, 2, 3] {
            let (longest, x) = sous(rot, latency);
            println!("{name} latence {latency} : dans la structure {longest} images de suite, x final {x:.2}");
            if x < 5.0 {
                bad.push((name, latency, longest, x));
            }
        }
    }
    assert!(bad.is_empty(), "joueur passé sous la structure : {bad:?}");
}

fn maison() -> Scene {
    let mut s = Scene { name: "maison 196", spawn: [2.35, 1.0, 1.6], walk: [0.0, -1.0], steps: 60, ..Default::default() };
    for l in include_str!("maison_voxels.txt").lines() {
        let v: Vec<i32> = l.split(' ').map(|x| x.parse().unwrap()).collect();
        s.put(v[0], v[1], v[2], 0);
    }
    s
}

#[test]
fn ne_traverse_pas_le_mur_de_la_maison() {
    let rot = Quat::from_xyzw(0.0000028, -0.0033513, 0.0000092, 0.9999945).normalize();
    let mut bad = Vec::new();
    for latency in [0, 1, 2, 3] {
        let mut setup = Setup::new(maison(), rot);
        setup.link = Link::direct(latency);
        let mut sim = Sim::new(setup);
        sim.e.world.cfg.slot_count = 160;
        let still: Driver = Box::new(|_, _| (Input::default(), 0.0));
        sim.run(20, &still);
        let go: Driver = Box::new(move |_, s: &Sim| (Input { forward: 1.0, ..Default::default() }, s.yaw_for([0.44, -0.9])));
        let mut worst = 0;
        let mut minz = f64::MAX;
        for _ in 0..60 {
            sim.run(1, &go);
            worst = worst.max(dedans(&sim));
            minz = minz.min(sim.log.last().unwrap().local.z);
        }
        println!("maison latence {latency} : points dans le mur {worst}, z minimal {minz:.3}");
        if minz < 1.25 {
            bad.push((latency, minz));
        }
    }
    assert!(bad.is_empty(), "mur de la maison traversé : {bad:?}");
}
