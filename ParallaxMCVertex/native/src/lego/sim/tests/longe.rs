use rapier3d::glamx::Quat;

use super::super::scene::Scene;

fn faces(rot: Quat, jitter: f64) -> Vec<Vec<f64>> {
    use crate::lego::{Frame, Lego, Shell, Table, View};
    use rapier3d::glamx::{DVec3, IVec3, Vec3};
    let mut sc = Scene::default();
    sc.fill([-2, 0, 6], [14, 4, 6], 0);
    let coords: Vec<IVec3> = sc.voxels.iter().map(|v| v.0).collect();
    let g = parallaxmc_engine::body::Grid::build(&coords);
    let shell = Shell::from_grid(&g);
    let table = Table::new();
    let mut lg = Lego::default();
    let mut all = Vec::new();
    for k in 0..30 {
        let s = if k % 2 == 0 { 1.0 } else { -1.0 } * jitter;
        let r = Quat::from_rotation_y(s as f32) * rot;
        let frame = Frame::new(DVec3::new(100.0 + s * 0.5, 40.0, 100.0), r, Vec3::new(6.0, 2.0, 6.0));
        let foot = Frame::new(DVec3::new(100.0, 40.0, 100.0), rot, Vec3::new(6.0, 2.0, 6.0)).world(DVec3::new(4.0 + k as f64 * 0.1, 1.0, 5.69));
        let view = View::new(foot, 1.8, DVec3::new(0.25, 0.0, 0.0), 0.0);
        let mut out = Vec::new();
        lg.build(&shell, &table, &frame, &view, &mut out);
        let front: Vec<f64> = out.iter().filter(|c| c.min.z > foot.z && c.min.z < foot.z + 1.0 && c.max().y > foot.y + 0.1 && c.min.y < foot.y + 1.8 && (c.min.x + c.size * 0.5 - foot.x).abs() < 1.2).map(|c| c.min.z).collect();
        let near = front.iter().cloned().fold(f64::MAX, f64::min);
        all.push(front.into_iter().filter(|z| *z < near + 0.1).collect());
    }
    all
}

#[test]
fn face_de_mur_plane() {
    let mut bad = Vec::new();
    for (name, rot) in [("droit", Quat::IDENTITY), ("roulis 8", Quat::from_rotation_z(8f32.to_radians())), ("roulis 8 lacet 0.2", Quat::from_rotation_y(0.2f32.to_radians()) * Quat::from_rotation_z(8f32.to_radians()))] {
        for jitter in [0.0, 0.0002] {
            let builds = faces(rot, jitter);
            let mut worst = 0.0f64;
            let mut moved = 0.0f64;
            let mut last: Option<f64> = None;
            for f in builds.iter() {
                let lo = f.iter().cloned().fold(f64::MAX, f64::min);
                let hi = f.iter().cloned().fold(f64::MIN, f64::max);
                worst = worst.max(hi - lo);
                if let Some(l) = last {
                    moved = moved.max((lo - l).abs());
                }
                last = Some(lo);
            }
            println!("{name:<20} tremble {jitter} : écart dans la face {worst:.5}, saut d'une image à l'autre {moved:.5}, boîtes {}", builds[0].len());
            if worst > 1e-6 {
                bad.push((name, jitter, worst));
            }
        }
    }
    assert!(bad.is_empty(), "faces de mur en escalier : {bad:?}");
}

#[test]
fn le_serveur_ramene_qui_traverse_un_mur() {
    use super::super::harness::{Driver, Link, Setup, Sim};
    use super::super::mc::Input;
    use rapier3d::glamx::DVec3;
    let mut sc = Scene { name: "mur antitriche", spawn: [4.5, 1.0, 5.2], walk: [0.0, 1.0], steps: 40, ..Default::default() };
    sc.fill([-2, 0, -2], [11, 0, 11], 0);
    sc.fill([-2, 1, 6], [11, 3, 6], 0);
    let mut bad = Vec::new();
    for latency in [0, 2] {
        let mut setup = Setup::new(sc.clone(), Quat::IDENTITY);
        setup.link = Link::direct(latency);
        let mut sim = Sim::new(setup);
        let still: Driver = Box::new(|_, _| (Input::default(), 0.0));
        sim.run(30, &still);
        let f = sim.frame();
        sim.client.pos = f.world(DVec3::new(4.5, 1.0, 7.6));
        sim.run(30, &still);
        let z = sim.local().z;
        println!("latence {latency} : z local après triche {z:.3}");
        if z > 5.75 {
            bad.push((latency, z));
        }
    }
    assert!(bad.is_empty(), "le joueur reste de l'autre côté du mur : {bad:?}");
}
