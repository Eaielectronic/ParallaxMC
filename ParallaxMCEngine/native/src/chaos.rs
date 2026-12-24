use std::collections::{BTreeMap, HashSet};
use std::time::Instant;

use rapier3d::glamx::{IVec3, Vec3};
use rapier3d::parry::bounding_volume::BoundingVolume;
use rapier3d::parry::query::{ContactManifold, DefaultQueryDispatcher, PersistentQueryDispatcher};
use rapier3d::prelude::Pose;

use crate::proto::{Reader, Writer};
use crate::terrain::{index, AIR, SOLID};
use crate::tests::{material, records, Engine};
use crate::blocks::{plain, Blocks};
use crate::touch::Touch;
use crate::world::{OUT_BODY_POSE, OUT_SECTION_REQ};

const HALF: i32 = 24;
const WALL: i32 = 8;

struct Dice(u64);

impl Dice {
    fn next(&mut self, n: u64) -> u64 {
        self.0 ^= self.0 << 13;
        self.0 ^= self.0 >> 7;
        self.0 ^= self.0 << 17;
        self.0 % n
    }
}

fn arena(e: &Engine, w: &mut Writer) {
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
                    if edge <= HALF && by == -1 || edge == HALF && (0..WALL).contains(&by) {
                        cells[index(x, y, z)] = SOLID;
                    }
                }
            }
        }
        w.buf.extend_from_slice(&cells);
    }
}

fn body(w: &mut Writer, id: i32, at: [f64; 3], cells: &[[i16; 3]], mat: u16) {
    w.u8(3);
    w.i32(id);
    w.u8(0);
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
    let mut e = Engine::new();
    let mut w = Writer::default();
    let mut dice = Dice(0x9E37_79B9_7F4A_7C15);
    material(&mut w, 1, 600.0);
    material(&mut w, 2, 2400.0);
    let kinds = shapes();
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
        if blasts && t > 60 && t % 40 == 0 {
            for _ in 0..count / 3 {
                w.u8(6);
                w.i32(10 + dice.next(count as u64) as i32);
                for v in [dice.next(17) as f32 - 8.0, 4.0 + dice.next(8) as f32, dice.next(17) as f32 - 8.0] {
                    w.f32(v);
                }
                for _ in 0..3 {
                    w.f32(dice.next(9) as f32 - 4.0);
                }
            }
        }
        let at = Instant::now();
        e.step(&w.buf).unwrap();
        if t >= 40 {
            spent += at.elapsed().as_secs_f64();
        }
        w = Writer::default();
        for (id, b) in e.world.bodies.iter() {
            let at = e.world.body_world_pose(b).0;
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
        arena(&e, &mut w);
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
#[ignore]
fn mesure_du_chaos() {
    let n = std::env::var("CHAOS").ok().and_then(|v| v.parse().ok()).unwrap_or(300);
    let (ms, hash, through) = storm(n, 400, true);
    eprintln!("chaos {n} corps : {ms:.2} ms/tick, empreinte {hash:016x}, traversées {through}");
}
