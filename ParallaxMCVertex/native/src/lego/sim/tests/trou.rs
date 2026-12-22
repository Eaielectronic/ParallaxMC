use rapier3d::glamx::{DVec3, EulerRot, IVec3, Quat, Vec3};

use super::super::harness::{Driver, Link, Setup, Sim};
use super::super::mc::Input;
use super::super::scene::Scene;
use crate::contact::{Pill, Solid};
use crate::lego::{Frame, Lego, Shell, Table, View};

const HOLES: [[i32; 2]; 3] = [[1, 1], [1, 2], [2, 2]];
const YAWS: [f32; 5] = [0.0, 10.0, 21.0, 33.0, 45.0];
const TILTS: [f32; 4] = [0.0, 1.0, 3.4, 10.0];
const DEPTHS: [f64; 5] = [0.1, 0.3, 0.57, 0.8, 1.2];
const WAYS: usize = 16;
const AIMS: [f64; 5] = [-0.3, -0.15, 0.0, 0.15, 0.3];
const LANDED: Quat = Quat::from_xyzw(0.0147533, -0.8241301, -0.0261751, -0.565603);
const DROP: f64 = 0.3;
const HEIGHT: f64 = 1.8;
const MARGINS: [f64; 4] = [0.0, 0.03, 0.06, 0.1];

#[derive(Default)]
struct Count {
    free: usize,
    blocked: [usize; 4],
    held: [usize; 4],
    deep: usize,
    open: usize,
}

impl Count {
    fn add(&mut self, o: Count) {
        self.free += o.free;
        self.deep += o.deep;
        self.open += o.open;
        for (a, b) in self.blocked.iter_mut().zip(o.blocked).chain(self.held.iter_mut().zip(o.held)) {
            *a += b;
        }
    }

    fn line(&self) -> String {
        format!("libre {}, heurte à tort {:?}, retenu à tort {:?}, dans le bloc {} dont sans boîte {}", self.free, self.blocked, self.held, self.deep, self.open)
    }
}

fn count(hole: [i32; 2], yaw: f32, tilt: f32) -> Count {
    let mut sc = Scene::default();
    sc.fill([0, 0, 0], [15, 0, 15], 0);
    for x in 7..7 + hole[0] {
        for z in 7..7 + hole[1] {
            sc.cut(x, 0, z);
        }
    }
    let coords: Vec<IVec3> = sc.voxels.iter().map(|v| v.0).collect();
    let shell = Shell::from_grid(&parallaxmc_engine::body::Grid::build(&coords));
    let table = Table::new();
    let rot = Quat::from_euler(EulerRot::YXZ, yaw.to_radians(), tilt.to_radians(), 0.0);
    let frame = Frame::new(DVec3::new(100.0, 40.0, 100.0), rot, Vec3::new(8.0, 0.5, 8.0));
    let solid = Solid { shell: &shell, table: &table, frame };
    let (exact, shrunk) = (Pill::player(HEIGHT, 0.0, 0.0), Pill::player(HEIGHT, 0.12, 0.12));
    let mut c = Count::default();
    for a in 0..12 {
        for b in 0..12 {
            let at = frame.world(DVec3::new(7.0 + hole[0] as f64 * (a as f64 + 0.5) / 12.0, 1.0, 7.0 + hole[1] as f64 * (b as f64 + 0.5) / 12.0));
            let mut lego = Lego::default();
            for step in 0..5 {
                let far = DVec3::new((a % 3) as f64 - 1.0, 0.0, (b % 3) as f64 - 1.0) * (4 - step) as f64 * 0.7;
                lego.build(&shell, &table, &frame, &View::new(at + far, HEIGHT, DVec3::ZERO, 0.0), &mut Vec::new());
            }
            for depth in DEPTHS {
                let foot = at - DVec3::Y * depth;
                let mut out = Vec::new();
                lego.build(&shell, &table, &frame, &View::new(foot, HEIGHT, DVec3::ZERO, 0.0), &mut out);
                let hit = |m: f64| {
                    let (lo, hi) = (foot + DVec3::new(m - 0.3, 0.0, m - 0.3), foot + DVec3::new(0.3 - m, HEIGHT, 0.3 - m));
                    out.iter().any(|q| q.min.cmplt(hi).all() && q.max().cmpgt(lo).all())
                };
                if !solid.overlaps(exact, foot) {
                    c.free += 1;
                    for (n, m) in c.blocked.iter_mut().zip(MARGINS) {
                        *n += hit(m) as usize;
                    }
                    if !solid.overlaps(exact, foot - DVec3::Y * DROP) {
                        let held = |m: f64| {
                            let (lo, hi) = (foot + DVec3::new(m - 0.3, -DROP, m - 0.3), foot + DVec3::new(0.3 - m, 0.0, 0.3 - m));
                            out.iter().any(|q| q.min.cmplt(hi).all() && q.max().cmpgt(lo).all())
                        };
                        for (n, m) in c.held.iter_mut().zip(MARGINS) {
                            *n += held(m) as usize;
                        }
                    }
                } else if solid.overlaps(shrunk, foot) {
                    c.deep += 1;
                    c.open += !hit(0.0) as usize;
                }
            }
        }
    }
    c
}

#[test]
fn un_trou_laisse_passer_le_joueur() {
    let rows: Vec<(f32, f32, Count)> = std::thread::scope(|s| {
        let parts: Vec<_> = YAWS.iter().flat_map(|yaw| TILTS.iter().map(move |tilt| (*yaw, *tilt))).map(|(yaw, tilt)| s.spawn(move || {
            let mut all = Count::default();
            for hole in HOLES {
                all.add(count(hole, yaw, tilt));
            }
            (yaw, tilt, all)
        })).collect();
        parts.into_iter().map(|p| p.join().unwrap()).collect()
    });
    let mut all = Count::default();
    for (yaw, tilt, c) in rows {
        println!("lacet {yaw:>4} penché {tilt:>4} : {}", c.line());
        all.add(c);
    }
    println!("total : {}", all.line());
    assert!(all.held[2] * 1000 <= all.free, "des boîtes dépassent dans le trou : {}", all.line());
    assert!(all.open * 1000 <= all.deep, "le bord du trou n'est plus couvert : {}", all.line());
}

fn falls(rot: Quat, from: usize, off: f64) -> (bool, DVec3) {
    let mut sc = Scene::default();
    sc.fill([0, 0, 0], [15, 0, 15], 0);
    sc.cut(7, 0, 7);
    sc.cut(8, 0, 7);
    let (s, c) = (from as f64 * std::f64::consts::TAU / WAYS as f64 + 0.2).sin_cos();
    let goal = DVec3::new(8.0 + off, 1.0, 7.5);
    sc.spawn = [goal.x + s * 2.2, 1.0, goal.z + c * 2.2];
    let mut setup = Setup::new(sc, rot);
    setup.link = Link::server(2);
    let mut sim = Sim::new(setup);
    let still: Driver = Box::new(|_, _| (Input::default(), 0.0));
    sim.run(20, &still);
    let go: Driver = Box::new(move |_, m: &Sim| {
        let d = goal - m.local();
        let far = d.x.hypot(d.z);
        (Input { forward: if far > 0.03 { (far * 2.0).clamp(0.1, 1.0) } else { 0.0 }, ..Default::default() }, m.yaw_for([d.x, d.z]))
    });
    for _ in 0..90 {
        sim.run(1, &go);
        if sim.local().y < -0.2 {
            return (true, sim.local());
        }
    }
    (false, sim.local())
}

#[test]
fn le_joueur_tombe_dans_le_trou() {
    let mut rots = vec![("maison posée".to_string(), LANDED)];
    for yaw in [10f32, 21.0, 27.0, 33.0, 45.0] {
        for tilt in [0f32, 3.4] {
            rots.push((format!("lacet {yaw} penché {tilt}"), Quat::from_euler(EulerRot::YXZ, yaw.to_radians(), tilt.to_radians(), 0.0)));
        }
    }
    let total = rots.len() * WAYS * AIMS.len();
    let stuck: usize = std::thread::scope(|s| {
        let parts: Vec<_> = rots.into_iter().map(|(name, rot)| s.spawn(move || {
            let mut stuck = 0;
            for from in 0..WAYS {
                for off in AIMS {
                    let (ok, at) = falls(rot, from, off);
                    if !ok {
                        stuck += 1;
                        println!("coincé {name} départ {from} visée {off} : {at:.3}");
                    }
                }
            }
            stuck
        })).collect();
        parts.into_iter().map(|p| p.join().unwrap()).sum()
    });
    println!("coincés {stuck} sur {total}");
    assert!(stuck * 100 <= total, "le joueur reste coincé dans un trou où il passe : {stuck} sur {total}");
}
