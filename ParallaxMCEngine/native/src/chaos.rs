use std::collections::{BTreeMap, HashSet};
use std::time::Instant;

use rapier3d::glamx::{DVec3, IVec3, Vec3};
use rapier3d::parry::bounding_volume::BoundingVolume;
use rapier3d::parry::query::{ContactManifold, DefaultQueryDispatcher, PersistentQueryDispatcher};
use rapier3d::prelude::Pose;

use crate::body::{KIND_DYNAMIC, KIND_FIXED, KIND_KINEMATIC};
use crate::proto::{Reader, Writer};
use crate::terrain::{index, AIR, SLAB_LOW, SOLID};
use crate::tests::{material, records, Engine};
use crate::blocks::{plain, Blocks};
use crate::touch::Touch;
use crate::world::{OUT_BODY_POSE, OUT_SECTION_REQ};

const HALF: i32 = 24;
const WALL: i32 = 8;
const DECK: i32 = 5;

const SEED: u64 = 0x9E37_79B9_7F4A_7C15;

struct Dice(u64);

impl Dice {
    fn next(&mut self, n: u64) -> u64 {
        self.0 ^= self.0 << 13;
        self.0 ^= self.0 >> 7;
        self.0 ^= self.0 << 17;
        self.0 % n
    }
}

fn arena(e: &Engine, w: &mut Writer, floor: u8) {
    for (kind, data) in records(&e.out.buf) {
        if kind != OUT_SECTION_REQ {
            continue;
        }
        let mut rd = Reader::new(&data);
        let (sx, sy, sz) = (rd.i32().unwrap(), rd.i32().unwrap(), rd.i32().unwrap());
        w.u8(9);
        w.i32(sx);
        w.i32(sy);
        w.i32(sz);
        w.u8(1);
        let mut cells = vec![AIR; 4096];
        for y in 0..16 {
            for z in 0..16 {
                for x in 0..16 {
                    let (bx, by, bz) = (sx * 16 + x, sy * 16 + y, sz * 16 + z);
                    let edge = bx.abs().max(bz.abs());
                    if edge == HALF && (-1..WALL).contains(&by) {
                        cells[index(x, y, z)] = SOLID;
                    } else if edge < HALF && by == -1 {
                        cells[index(x, y, z)] = floor;
                    }
                }
            }
        }
        w.buf.extend_from_slice(&cells);
    }
}

fn void(e: &Engine, w: &mut Writer) {
    for (_, data) in records(&e.out.buf).into_iter().filter(|(kind, _)| *kind == OUT_SECTION_REQ) {
        w.u8(9);
        w.buf.extend_from_slice(&data[..12]);
        w.u8(0);
        w.u8(AIR);
    }
}

fn body(w: &mut Writer, id: i32, at: [f64; 3], cells: &[[i16; 3]], mat: u16) {
    typed(w, id, KIND_DYNAMIC, at, cells, mat);
}

fn typed(w: &mut Writer, id: i32, kind: u8, at: [f64; 3], cells: &[[i16; 3]], mat: u16) {
    w.u8(3);
    w.i32(id);
    w.u8(kind);
    w.u8(0);
    for v in at {
        w.f64(v);
    }
    for v in [0.0f32, 0.0, 0.0, 1.0] {
        w.f32(v);
    }
    w.u32(cells.len() as u32);
    for c in cells {
        for v in c {
            w.i16(*v);
        }
        w.u16(mat);
    }
}

fn cuboid(x: i16, y: i16, z: i16) -> Vec<[i16; 3]> {
    (0..y).flat_map(|b| (0..z).flat_map(move |c| (0..x).map(move |a| [a, b, c]))).collect()
}

#[derive(Clone, Copy, PartialEq, Debug)]
enum Floor {
    Ground,
    Fixed,
    Carried,
    Flying,
}

fn basin() -> Vec<[i16; 3]> {
    let (h, top) = (HALF as i16, WALL as i16);
    (-1..top).flat_map(|y| (-h..=h).flat_map(move |z| (-h..=h).map(move |x| [x, y, z]))).filter(|c| c[1] == -1 || c[0].abs().max(c[2].abs()) == h).collect()
}

fn launch(w: &mut Writer, floor: Floor) {
    let kind = match floor {
        Floor::Ground => return,
        Floor::Fixed => KIND_FIXED,
        Floor::Carried => KIND_KINEMATIC,
        Floor::Flying => KIND_DYNAMIC,
    };
    typed(w, DECK, kind, [0.0, 0.0, 0.0], &basin(), 3);
    if floor == Floor::Flying {
        w.u8(13);
        w.i32(DECK);
        w.f32(0.0);
    }
}

fn steer(w: &mut Writer, floor: Floor, t: u32) {
    if matches!(floor, Floor::Ground | Floor::Fixed) || t < 60 || floor == Floor::Flying && t % 40 != 20 {
        return;
    }
    let turn = t as f32 / 40.0;
    w.u8(6);
    w.i32(DECK);
    for v in [3.0 * turn.cos(), 2.5 * (turn * 0.7).sin(), 3.0 * turn.sin(), 0.02 * turn.sin(), 0.08, 0.02 * turn.cos()] {
        w.f32(v);
    }
}

fn aboard(e: &Engine, at: DVec3) -> DVec3 {
    e.world.bodies.get(&DECK).map_or(at, |b| {
        let (pos, rot) = e.world.body_world_pose(b);
        (rot.inverse() * (at - pos).as_vec3() + b.proto.com).as_dvec3()
    })
}

fn shapes() -> Vec<Vec<[i16; 3]>> {
    vec![
        cuboid(2, 2, 2),
        cuboid(1, 5, 1),
        cuboid(4, 1, 1),
        vec![[0, 0, 0], [1, 0, 0], [0, 1, 0], [0, 0, 1]],
        cuboid(1, 1, 1),
        cuboid(3, 3, 3),
        cuboid(1, 1, 1),
        cuboid(6, 2, 4),
        cuboid(1, 1, 1),
        cuboid(6, 6, 6),
    ]
}

pub(crate) fn storm(count: i32, ticks: u32, blasts: bool) -> (f64, u64, usize) {
    tempest(count, ticks, if blasts { 1.0 } else { 0.0 }, SEED, Floor::Ground)
}

fn tempest(count: i32, ticks: u32, power: f32, seed: u64, floor: Floor) -> (f64, u64, usize) {
    let mut e = Engine::new();
    let mut w = Writer::default();
    let mut dice = Dice(seed);
    material(&mut w, 1, 600.0);
    material(&mut w, 2, 2400.0);
    material(&mut w, 3, 7800.0);
    let kinds = shapes();
    launch(&mut w, floor);
    for i in 0..count {
        let at = [-20.0 + (i % 6) as f64 * 7.0, 1.0 + (i / 36) as f64 * 7.0, -20.0 + (i / 6 % 6) as f64 * 7.0];
        body(&mut w, 10 + i, at, &kinds[dice.next(kinds.len() as u64) as usize], 1 + (i % 2) as u16);
    }
    let mut poses: BTreeMap<i32, Vec<u8>> = BTreeMap::new();
    let mut spent = 0.0;
    let (mut outside, mut through) = (HashSet::new(), 0);
    for t in 0..ticks {
        w.u8(11);
        w.u16(1);
        w.i32(7);
        for v in [0.0f64, 0.0, 0.0] {
            w.f64(v);
        }
        w.u8(1);
        w.u8(0);
        steer(&mut w, floor, t);
        if power > 0.0 && t > 60 && t % 40 == 0 {
            for _ in 0..count / 3 {
                w.u8(6);
                w.i32(10 + dice.next(count as u64) as i32);
                for v in [dice.next(17) as f32 - 8.0, 4.0 + dice.next(8) as f32, dice.next(17) as f32 - 8.0] {
                    w.f32(v * power);
                }
                for _ in 0..3 {
                    w.f32((dice.next(9) as f32 - 4.0) * power);
                }
            }
        }
        let at = Instant::now();
        e.step(&w.buf).unwrap();
        if t >= 40 {
            spent += at.elapsed().as_secs_f64();
        }
        w = Writer::default();
        for (id, b) in e.world.bodies.iter().filter(|(id, _)| **id != DECK) {
            let at = aboard(&e, e.world.body_world_pose(b).0);
            let left = at.y < 0.0 || at.x.abs().max(at.z.abs()) > HALF as f64;
            if left && outside.insert(*id) && at.y < WALL as f64 {
                through += 1;
            }
        }
        for (kind, data) in records(&e.out.buf) {
            if kind == OUT_BODY_POSE {
                poses.insert(i32::from_le_bytes(data[..4].try_into().unwrap()), data);
            }
        }
        if floor == Floor::Ground {
            arena(&e, &mut w, SOLID);
        } else {
            void(&e, &mut w);
        }
    }
    if std::env::var("COUTS").is_ok() {
        let total: f64 = e.world.prof.iter().map(|p| p.1 as f64).sum();
        for (name, ns) in e.world.prof.iter().filter(|p| p.1 as f64 > total * 0.02) {
            eprintln!("  {name} {:.1} %", *ns as f64 * 100.0 / total);
        }
    }
    let mut hash = 0xcbf2_9ce4_8422_2325u64;
    for b in poses.values().flatten() {
        hash = (hash ^ *b as u64).wrapping_mul(0x0100_0000_01b3);
    }
    (spent * 1000.0 / (ticks - 40) as f64, hash, through)
}

fn grid(cells: &[[i16; 3]]) -> Vec<IVec3> {
    cells.iter().map(|c| IVec3::new(c[0] as i32, c[1] as i32, c[2] as i32)).collect()
}

fn traces(manifolds: &[ContactManifold<(), ()>]) -> Vec<(u32, u32, [u32; 3], Vec<[u32; 7]>)> {
    let bits = |v: Vec3| v.to_array().map(f32::to_bits);
    manifolds
        .iter()
        .map(|m| {
            let points = m.points.iter().map(|p| {
                let ([a, b, c], [d, e, f]) = (bits(p.local_p1), bits(p.local_p2));
                [a, b, c, d, e, f, p.dist.to_bits()]
            });
            (m.subshape1, m.subshape2, bits(m.local_n1), points.collect())
        })
        .collect()
}

#[test]
fn la_boite_entoure_juste_les_blocs() {
    for cells in shapes() {
        let cells = grid(&cells);
        let bounds = Blocks::shared(&cells).compute_local_aabb();
        assert_eq!(bounds.mins, cells.iter().copied().reduce(IVec3::min).unwrap().as_vec3());
        assert_eq!(bounds.maxs, cells.iter().copied().reduce(IVec3::max).unwrap().as_vec3() + 1.0);
    }
}

#[test]
fn les_contacts_sont_ceux_du_calcul_de_reference() {
    let mut dice = Dice(0x51_7C_C1_B7_27_22_0A_95);
    let kinds: Vec<_> = shapes().iter().map(|s| Blocks::shared(&grid(s))).collect();
    let mut touched = 0;
    for _ in 0..400 {
        let (a, b) = (&kinds[dice.next(kinds.len() as u64) as usize], &kinds[dice.next(kinds.len() as u64) as usize]);
        let mut real = |span: f32| (dice.next(2001) as f32 / 1000.0 - 1.0) * span;
        let (mut at, mut turn) = (Vec3::new(real(4.0), real(4.0), real(4.0)), Vec3::new(real(3.0), real(3.0), real(3.0)));
        let (slide, spin) = (Vec3::new(real(0.05), real(0.05), real(0.05)), Vec3::new(real(0.02), real(0.02), real(0.02)));
        let (mut ours, mut theirs) = (Vec::new(), Vec::new());
        let (mut mine, mut reference) = (None, None);
        for _ in 0..12 {
            let pose = Pose::new(at, turn);
            Touch.contact_manifolds(&pose, &*a.0, &*b.0, 0.05, &mut ours, &mut mine).unwrap();
            DefaultQueryDispatcher.contact_manifolds(&pose, plain(&*a.0), plain(&*b.0), 0.05, &mut theirs, &mut reference).unwrap();
            assert_eq!(traces(&ours), traces(&theirs));
            let apart = !a.compute_local_aabb().loosened(0.05).intersects(&b.compute_aabb(&pose));
            let near = ours.iter().flat_map(|m| m.points.iter()).map(|p| p.dist).fold(f32::MAX, f32::min);
            assert!(!apart || near >= 0.05, "contact à {near} hors des boîtes");
            touched += ours.iter().filter(|m| !m.points.is_empty()).count();
            at += slide;
            turn += spin;
        }
    }
    assert!(touched > 1000, "{touched}");
}

#[test]
fn le_chaos_ne_traverse_ni_le_sol_ni_les_murs() {
    assert_eq!(storm(60, 400, true).2, 0);
}

#[test]
fn une_explosion_de_deux_cents_objets_ne_perce_pas_le_sol() {
    for seed in 1..4u64 {
        assert_eq!(tempest(200, 130, 3.0, seed.wrapping_mul(SEED) | 1, Floor::Ground).2, 0, "tirage {seed}");
    }
}

#[test]
fn une_explosion_ne_perce_pas_le_plancher_dune_structure() {
    for floor in [Floor::Fixed, Floor::Carried, Floor::Flying] {
        for seed in 1..3u64 {
            assert_eq!(tempest(200, 130, 3.0, seed.wrapping_mul(SEED) | 1, floor).2, 0, "{floor:?}, tirage {seed}");
        }
    }
}

#[test]
fn un_bloc_ecrase_par_cinq_cents_tonnes_reste_sur_le_sol() {
    for (floor, class, top) in [(Floor::Ground, SOLID, 0.0), (Floor::Ground, SLAB_LOW, -0.5), (Floor::Fixed, AIR, 0.0), (Floor::Flying, AIR, 0.0)] {
        for speed in [-5.0f32, -30.0, -80.0] {
            let mut e = Engine::new();
            let mut w = Writer::default();
            material(&mut w, 1, 600.0);
            material(&mut w, 2, 2400.0);
            material(&mut w, 3, 7800.0);
            launch(&mut w, floor);
            body(&mut w, 1, [0.0, 0.5, 0.0], &cuboid(1, 1, 1), 1);
            body(&mut w, 2, [-2.6, 9.0, -2.3], &cuboid(6, 6, 6), 2);
            for t in 0..160 {
                w.u8(11);
                w.u16(1);
                w.i32(7);
                for v in [0.0f64, 0.0, 0.0] {
                    w.f64(v);
                }
                w.u8(1);
                w.u8(0);
                if t == 25 {
                    w.u8(5);
                    w.i32(2);
                    for v in [-2.6f64, 9.0, -2.3] {
                        w.f64(v);
                    }
                    for v in [0.0f32, 0.0, 0.0, 1.0] {
                        w.f32(v);
                    }
                    w.u8(6);
                    w.i32(2);
                    for v in [0.0, speed, 0.0, 0.0, 0.0, 0.0] {
                        w.f32(v);
                    }
                }
                e.step(&w.buf).unwrap();
                w = Writer::default();
                if floor == Floor::Ground {
                    arena(&e, &mut w, class);
                } else {
                    void(&e, &mut w);
                }
                let low = aboard(&e, e.world.body_world_pose(&e.world.bodies[&1]).0).y - top;
                assert!(low > 0.3, "{floor:?}, vitesse {speed}, tick {t} : le bloc est à {low} du sol");
            }
        }
    }
}

#[test]
#[ignore]
fn mesure_du_chaos() {
    let n = std::env::var("CHAOS").ok().and_then(|v| v.parse().ok()).unwrap_or(300);
    let power = std::env::var("FORCE").ok().and_then(|v| v.parse().ok()).unwrap_or(1.0);
    let seed = std::env::var("GRAINE").ok().and_then(|v| v.parse::<u64>().ok()).map_or(SEED, |g| g.wrapping_mul(SEED) | 1);
    let floor = match std::env::var("SOL").as_deref() {
        Ok("fixe") => Floor::Fixed,
        Ok("porte") => Floor::Carried,
        Ok("vole") => Floor::Flying,
        _ => Floor::Ground,
    };
    let (ms, hash, through) = tempest(n, 400, power, seed, floor);
    eprintln!("chaos {n} corps : {ms:.2} ms/tick, empreinte {hash:016x}, traversées {through}");
}
