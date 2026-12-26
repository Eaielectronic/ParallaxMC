use crate::proto::{Reader, Writer};
use crate::terrain;
use crate::world::*;

pub(crate) type Engine = crate::Engine<crate::Plain>;

pub(crate) fn records(buf: &[u8]) -> Vec<(u8, Vec<u8>)> {
    let mut out = Vec::new();
    let mut p = 0;
    while p + 3 <= buf.len() {
        let kind = buf[p];
        let len = u16::from_le_bytes([buf[p + 1], buf[p + 2]]) as usize;
        out.push((kind, buf[p + 3..p + len].to_vec()));
        p += len;
    }
    out
}

pub(crate) fn material(w: &mut Writer, id: u16, density: f32) {
    w.u8(2);
    w.u16(id);
    w.f32(density);
    w.f32(0.7);
    w.f32(0.0);
}

fn cube(w: &mut Writer, id: i32, origin: [f64; 3], size: i32, mat: u16) {
    w.u8(3);
    w.i32(id);
    w.u8(0);
    w.u8(0);
    w.f64(origin[0]);
    w.f64(origin[1]);
    w.f64(origin[2]);
    w.f32(0.0);
    w.f32(0.0);
    w.f32(0.0);
    w.f32(1.0);
    w.u32((size * size * size) as u32);
    for y in 0..size {
        for z in 0..size {
            for x in 0..size {
                w.i16(x as i16);
                w.i16(y as i16);
                w.i16(z as i16);
                w.u16(mat);
            }
        }
    }
}

fn player(w: &mut Writer, pid: i32, at: [f64; 3]) {
    w.u8(11);
    w.u16(1);
    w.i32(pid);
    w.f64(at[0]);
    w.f64(at[1]);
    w.f64(at[2]);
    w.u8(1);
    w.u8(0);
}

fn vertex_commands(w: &mut Writer) {
    w.u8(40);
    w.u16(3);
    w.u8(1);
    for v in [0u8, 0, 0, 16, 8, 16] {
        w.u8(v);
    }
    w.u8(41);
    w.i32(1);
    w.u32(1);
    w.i16(0);
    w.i16(0);
    w.i16(0);
    w.u16(3);
    w.u8(42);
    w.i32(7);
    w.u8(4);
    w.u8(255);
    w.f32(f32::NAN);
    w.u8(43);
    w.i32(7);
    w.f32(90.0);
    w.u8(1);
    for op in 44..=47u8 {
        w.u8(op);
        w.u8(1);
    }
    w.u8(48);
    w.i32(7);
    w.i32(1);
    for _ in 0..3 {
        w.f64(0.5);
    }
}

pub(crate) fn answer(e: &Engine, w: &mut Writer) {
    for (kind, data) in records(&e.out.buf) {
        if kind == OUT_SECTION_REQ {
            let mut rd = Reader::new(&data);
            let (x, y, z) = (rd.i32().unwrap(), rd.i32().unwrap(), rd.i32().unwrap());
            w.u8(9);
            w.i32(x);
            w.i32(y);
            w.i32(z);
            w.u8(0);
            w.u8(if y < 0 { terrain::SOLID } else { terrain::AIR });
        }
    }
}

pub(crate) fn height(e: &Engine, id: i32) -> Option<f64> {
    for (kind, data) in records(&e.out.buf) {
        if kind == OUT_BODY_POSE {
            let mut rd = Reader::new(&data);
            if rd.i32().unwrap() == id {
                rd.f64().unwrap();
                return Some(rd.f64().unwrap());
            }
        }
    }
    None
}

#[test]
fn engine_alone_drops_a_block_on_the_ground() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    material(&mut w, 1, 2400.0);
    cube(&mut w, 1, [0.0, 6.0, 0.0], 2, 1);
    vertex_commands(&mut w);
    let mut y = f64::NAN;
    let mut kinds = std::collections::BTreeSet::new();
    for _ in 0..120 {
        player(&mut w, 7, [1.0, 0.0, 1.0]);
        e.step(&w.buf).unwrap();
        for (kind, _) in records(&e.out.buf) {
            kinds.insert(kind);
        }
        if let Some(h) = height(&e, 1) {
            y = h;
        }
        w = Writer::default();
        answer(&e, &mut w);
    }
    assert!((y - 1.0).abs() < 0.06, "y={y}");
    assert_eq!(e.players.len(), 1);
    assert!(kinds.iter().all(|k| [OUT_HEADER, OUT_BODY_INFO, OUT_BODY_POSE, OUT_SECTION_REQ, OUT_SECTION_EVICT, OUT_CONTACTS, OUT_PROF].contains(k)), "{kinds:?}");
}

#[test]
fn engine_alone_forgets_players_who_leave() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    player(&mut w, 7, [0.0, 0.0, 0.0]);
    player(&mut w, 8, [4.0, 0.0, 0.0]);
    e.step(&w.buf).unwrap();
    assert_eq!(e.players.len(), 2);
    let mut w = Writer::default();
    player(&mut w, 8, [4.0, 0.0, 0.0]);
    e.step(&w.buf).unwrap();
    assert_eq!(e.players.len(), 1);
    assert!(e.players.contains_key(&8));
}

#[test]
fn engine_alone_rejects_unknown_commands() {
    let mut e = Engine::new();
    assert!(e.step(&[200]).is_err());
}
