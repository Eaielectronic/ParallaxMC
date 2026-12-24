use crate::proto::Writer;
use crate::tests::{answer, height, material, Engine};

const WOOD: u16 = 1;
const STONE: u16 = 2;

fn block(w: &mut Writer, id: i32, kind: u8, origin: [f64; 3], size: [i32; 3], mat: u16) {
    w.u8(3);
    w.i32(id);
    w.u8(kind);
    w.u8(0);
    for v in origin {
        w.f64(v);
    }
    for v in [0.0f32, 0.0, 0.0, 1.0] {
        w.f32(v);
    }
    w.u32((size[0] * size[1] * size[2]) as u32);
    for y in 0..size[1] {
        for z in 0..size[2] {
            for x in 0..size[0] {
                w.i16(x as i16);
                w.i16(y as i16);
                w.i16(z as i16);
                w.u16(mat);
            }
        }
    }
}

fn velocity(w: &mut Writer, id: i32, v: [f32; 3]) {
    w.u8(6);
    w.i32(id);
    for x in v {
        w.f32(x);
    }
    for _ in 0..3 {
        w.f32(0.0);
    }
}

fn presence(w: &mut Writer, at: [f64; 3]) {
    w.u8(11);
    w.u16(1);
    w.i32(7);
    for v in at {
        w.f64(v);
    }
    w.u8(1);
    w.u8(0);
}

struct Run {
    e: Engine,
    next: Writer,
    slab: Option<i32>,
    low: std::collections::HashMap<i32, f64>,
    last: std::collections::HashMap<i32, f64>,
}

impl Run {
    fn new() -> Run {
        let mut next = Writer::default();
        material(&mut next, WOOD, 600.0);
        material(&mut next, STONE, 2400.0);
        Run { e: Engine::new(), next, slab: None, low: Default::default(), last: Default::default() }
    }

    fn tick(&mut self, extra: impl FnOnce(&mut Writer), ids: &[i32]) {
        presence(&mut self.next, [8.0, 0.0, 8.0]);
        extra(&mut self.next);
        self.e.step(&self.next.buf).unwrap();
        self.next = Writer::default();
        match self.slab {
            Some(y) => slab(&self.e, &mut self.next, y),
            None => answer(&self.e, &mut self.next),
        }
        for &id in ids {
            if let Some(y) = height(&self.e, id) {
                let l = self.low.entry(id).or_insert(y);
                *l = l.min(y);
                self.last.insert(id, y);
            }
        }
    }
}

fn slab(e: &Engine, w: &mut Writer, at: i32) {
    for (kind, data) in crate::tests::records(&e.out.buf) {
        if kind == crate::world::OUT_SECTION_REQ {
            let mut rd = crate::proto::Reader::new(&data);
            let (x, y, z) = (rd.i32().unwrap(), rd.i32().unwrap(), rd.i32().unwrap());
            w.u8(9);
            w.i32(x);
            w.i32(y);
            w.i32(z);
            if y == at.div_euclid(16) {
                w.u8(1);
                for ly in 0..16 {
                    for _ in 0..256 {
                        w.u8(if ly == at.rem_euclid(16) { crate::terrain::SOLID } else { crate::terrain::AIR });
                    }
                }
            } else {
                w.u8(0);
                w.u8(crate::terrain::AIR);
            }
        }
    }
}

fn crush(floor: bool, speed: f32, size: [i32; 3], kind: u8, down: f32) -> (Vec<(i32, f64)>, Vec<(i32, f64)>) {
    let mut r = Run::new();
    let base = if floor { 4.0 } else { 0.0 };
    if floor {
        let mut w = Writer::default();
        block(&mut w, 2, 2, [-30.0, 3.0, -20.0], [60, 1, 48], STONE);
        let buf = w.buf;
        r.tick(|n| n.buf.extend_from_slice(&buf), &[]);
    }
    let mut ids = Vec::new();
    let mut w = Writer::default();
    for x in 0..4 {
        for z in 0..4 {
            let id = 100 + x * 4 + z;
            block(&mut w, id, 0, [x as f64 * 1.5 + 2.0, base, z as f64 * 1.5 + 2.0], [1, 1, 1], WOOD);
            ids.push(id);
        }
    }
    let buf = w.buf;
    r.tick(|n| n.buf.extend_from_slice(&buf), &ids);
    for _ in 0..200 {
        r.tick(|_| {}, &ids);
    }
    let mut w = Writer::default();
    block(&mut w, 1, kind, [0.0, base + 1.05, 0.0], size, STONE);
    if down != 0.0 {
        w.u8(13);
        w.i32(1);
        w.f32(0.0);
    }
    let buf = w.buf;
    r.tick(|n| n.buf.extend_from_slice(&buf), &ids);
    for _ in 0..60 {
        r.tick(|_| {}, &ids);
    }
    r.low = r.last.clone();
    for t in 0..240 {
        let v = if t < 200 { [speed, -down, speed * 0.3] } else { [0.0, 0.0, 0.0] };
        r.tick(|n| velocity(n, 1, v), &ids);
    }
    for _ in 0..100 {
        r.tick(|_| {}, &ids);
    }
    let low = ids.iter().map(|id| (*id, r.low[id] - base)).collect();
    let fin = ids.iter().map(|id| (*id, r.last[id] - base)).collect();
    (low, fin)
}

#[test]
fn coffres_ecrases_par_une_grosse_boite_restent_sur_le_sol() {
    let mut bad = Vec::new();
    for floor in [false, true] {
        for (kind, down, speed) in [(0u8, 0.0f32, 0.5f32), (0, 0.0, 6.0), (0, 0.0, 0.3), (0, 0.0, 0.7), (0, 0.0, 0.85), (0, 0.0, 1.1), (0, 0.0, 1.6), (0, 8.0, 2.0), (0, 25.0, 6.0), (1, 0.0, 2.0), (1, 3.0, 2.0)] {
            for size in [[10, 3, 10], [16, 6, 16]] {
                let (low, fin) = crush(floor, speed, size, kind, down);
                let worst = low.iter().map(|l| l.1).fold(f64::MAX, f64::min);
                let sunk = fin.iter().filter(|f| f.1 < 0.3).count();
                eprintln!("plancher={floor} genre={kind} descente={down} vitesse={speed} boite={size:?} plus_bas={worst:.3} enfonces={sunk}");
                if worst < -0.45 || sunk > 0 || down == 0.0 && worst < 0.3 {
                    bad.push((floor, kind, down, speed, size, worst, sunk));
                }
            }
        }
    }
    assert!(bad.is_empty(), "{bad:?}");
}

#[test]
fn coffres_laches_de_haut_ne_traversent_pas() {
    let mut r = Run::new();
    let mut w = Writer::default();
    block(&mut w, 1, 2, [-20.0, 3.0, -20.0], [48, 1, 48], STONE);
    let mut ids = Vec::new();
    for k in 0..8 {
        let id = 200 + k;
        block(&mut w, id, 0, [k as f64 * 1.5, 40.0 + k as f64 * 6.0, 4.0], [1, 1, 1], WOOD);
        ids.push(id);
    }
    let buf = w.buf;
    r.tick(|n| n.buf.extend_from_slice(&buf), &ids);
    for _ in 0..300 {
        r.tick(|_| {}, &ids);
    }
    let fin: Vec<(i32, f64)> = ids.iter().map(|id| (*id, r.last[id])).collect();
    eprintln!("final {fin:?}");
    assert!(fin.iter().all(|(_, y)| *y > 4.2), "{fin:?}");
}

#[test]
fn blocs_laches_sur_le_sol_n_y_entrent_pas() {
    let mut r = Run::new();
    let mut w = Writer::default();
    let mut ids = Vec::new();
    for k in 0..8 {
        let id = 300 + k;
        block(&mut w, id, 0, [k as f64 * 2.0, 30.0 + k as f64 * 8.0, 4.0], [1, 1, 1], if k % 2 == 0 { WOOD } else { STONE });
        ids.push(id);
    }
    let buf = w.buf;
    r.tick(|n| n.buf.extend_from_slice(&buf), &ids);
    for _ in 0..300 {
        r.tick(|_| {}, &ids);
    }
    let low: Vec<(i32, f64)> = ids.iter().map(|id| (*id, r.low[id])).collect();
    let fin: Vec<(i32, f64)> = ids.iter().map(|id| (*id, r.last[id])).collect();
    eprintln!("plus bas {low:?}\nfinal {fin:?}");
    assert!(fin.iter().all(|(_, y)| *y > 0.4), "{fin:?}");
    assert!(low.iter().all(|(_, y)| *y > 0.0), "{low:?}");
}

#[test]
fn coffres_laches_sur_un_plancher_de_terrain_restent_dessus() {
    let mut r = Run::new();
    r.slab = Some(3);
    let mut w = Writer::default();
    let mut ids = Vec::new();
    for k in 0..12 {
        let id = 400 + k;
        block(&mut w, id, 0, [(k % 4) as f64 * 2.0, 40.0 + (k / 4) as f64 * 2.0, (k / 4) as f64 * 2.0], [1, 1, 1], WOOD);
        ids.push(id);
    }
    let buf = w.buf;
    r.tick(|n| n.buf.extend_from_slice(&buf), &ids);
    for _ in 0..200 {
        r.tick(|_| {}, &ids);
    }
    let fin: Vec<(i32, f64)> = ids.iter().map(|id| (*id, r.last[id])).collect();
    eprintln!("final {fin:?}");
    assert!(fin.iter().all(|(_, y)| *y > 4.2), "{fin:?}");
}

#[test]
fn vitesse_imposee_apres_une_suppression_dans_le_meme_tick() {
    let mut r = Run::new();
    let mut w = Writer::default();
    block(&mut w, 1, 0, [0.0, 2.0, 0.0], [1, 1, 1], WOOD);
    block(&mut w, 2, 0, [1.5, 2.0, 0.0], [1, 1, 1], WOOD);
    let buf = w.buf;
    r.tick(|n| n.buf.extend_from_slice(&buf), &[1, 2]);
    for _ in 0..5 {
        r.tick(|_| {}, &[1, 2]);
    }
    r.tick(|n| {
        n.u8(4);
        n.i32(1);
        velocity(n, 2, [3.0, 0.0, 0.0]);
    }, &[2]);
    r.tick(|_| {}, &[2]);
    assert!(r.last.contains_key(&2));
}

fn rest_state(e: &Engine, id: i32) -> (rapier3d::glamx::DVec3, bool) {
    let b = &e.bodies[&id];
    let (p, _) = e.body_world_pose(b);
    (p, e.lanes[b.lane].bodies[b.handle].is_sleeping() || b.frozen_sleeping)
}

fn cubes(w: &mut Writer, id: i32, origin: [f64; 3], cells: &[[i16; 3]]) {
    w.u8(3);
    w.i32(id);
    w.u8(0);
    w.u8(0);
    for v in origin {
        w.f64(v);
    }
    for v in [0.0f32, 0.0, 0.0, 1.0] {
        w.f32(v);
    }
    w.u32(cells.len() as u32);
    for c in cells {
        w.i16(c[0]);
        w.i16(c[1]);
        w.i16(c[2]);
        w.u16(STONE);
    }
}

#[test]
fn bloc_ajoute_a_une_structure_au_repos_ne_la_secoue_pas() {
    let mut r = Run::new();
    let base: Vec<[i16; 3]> = (0..3).flat_map(|x| (0..3).map(move |z| [x, 0, z])).collect();
    let b2 = base.clone();
    r.tick(|n| cubes(n, 1, [7.0, 0.0, 7.0], &b2), &[]);
    let mut slept = false;
    for _ in 0..400 {
        r.tick(|_| {}, &[]);
        if rest_state(&r.e, 1).1 {
            slept = true;
            break;
        }
    }
    assert!(slept, "la structure ne s'endort pas");
    let (before, _) = rest_state(&r.e, 1);
    let b = &r.e.bodies[&1];
    let (gp, _) = r.e.body_world_pose(b);
    let origin = gp - (b.proto.com.as_dvec3());
    let mut grown = base.clone();
    grown.push([1, 1, 1]);
    let lift = 0.1;
    r.tick(|n| cubes(n, 1, [origin.x, origin.y, origin.z], &grown), &[]);
    let mut worst = 0.0f64;
    let mut woke = false;
    for _ in 0..40 {
        r.tick(|_| {}, &[]);
        let (p, asleep) = rest_state(&r.e, 1);
        woke |= !asleep;
        worst = worst.max((p.y - before.y - lift).abs());
    }
    let (_, asleep) = rest_state(&r.e, 1);
    println!("réveillée {woke}, endormie à la fin {asleep}, mouvement {:.5}", worst);
    assert!(worst < 0.001 && asleep, "la structure bouge quand on ajoute un bloc : {worst:.4}");
}

#[test]
fn hauteur_de_repos_d_une_forme_a_deux_etages() {
    let mut r = Run::new();
    let mut cells: Vec<[i16; 3]> = (0..3).flat_map(|x| (0..3).map(move |z| [x, 0, z])).collect();
    cells.push([1, 1, 1]);
    let c2 = cells.clone();
    r.tick(|n| cubes(n, 1, [7.0, 0.0, 7.0], &c2), &[]);
    for _ in 0..200 {
        r.tick(|_| {}, &[]);
    }
    let (p, asleep) = rest_state(&r.e, 1);
    assert!((p.y - 0.6).abs() < 0.01 && asleep, "forme neuve : centre y {:.5}, endormie {asleep}", p.y);
}
