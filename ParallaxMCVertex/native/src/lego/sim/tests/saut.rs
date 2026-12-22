use rapier3d::glamx::Quat;

use super::super::harness::{Driver, Link, Setup, Sim};
use super::super::mc::Input;
use super::super::scene::Scene;

#[test]
fn structure_qui_tremble_ne_fait_pas_sauter() {
    let mut worst = 0.0f64;
    let mut s = Scene { name: "toit", spawn: [4.7, 1.3, 4.3], walk: [0.0, 1.0], steps: 40, ..Default::default() };
    s.fill([0, 0, 0], [9, 0, 9], 0);
    s.fill([0, -3, 0], [0, -1, 9], 0);
    for tilt in [0.0f32, 0.02, 5.0] {
        for latency in [0, 1, 2, 3] {
            let mut setup = Setup::new(s.clone(), Quat::from_rotation_x(tilt.to_radians()));
            setup.link = Link::direct(latency);
            setup.motion = Some(Box::new(|t| {
                let s = if t % 2 == 0 { 0.02 } else { -0.02 };
                ([s, -s, s * 0.5], [s * 0.1, 0.0, -s * 0.1])
            }));
            let mut sim = Sim::new(setup);
            let still: Driver = Box::new(|_, _| (Input::default(), 0.0));
            sim.run(140, &still);
            let ys: Vec<f64> = sim.log[40..].iter().map(|a| a.world.y).collect();
            worst = worst.max(ys.iter().cloned().fold(f64::MIN, f64::max) - ys.iter().cloned().fold(f64::MAX, f64::min));
        }
    }
    assert!(worst < 0.02, "joueur immobile secoué de {worst:.3} bloc");
}
