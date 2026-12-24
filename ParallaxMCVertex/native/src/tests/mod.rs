use parallaxmc_engine::proto::{Reader, Writer};
use parallaxmc_engine::terrain;
use crate::*;
use parallaxmc_engine::world::*;

mod players;
mod bodies;
mod vehicles;
mod aero;
mod rigging;

type Engine = parallaxmc_engine::Engine<crate::Vertex>;

struct Rec {
    kind: u8,
    data: Vec<u8>,
}

fn records(buf: &[u8]) -> Vec<Rec> {
    let mut out = Vec::new();
    let mut p = 0;
    while p + 3 <= buf.len() {
        let kind = buf[p];
        let len = u16::from_le_bytes([buf[p + 1], buf[p + 2]]) as usize;
        out.push(Rec { kind, data: buf[p + 3..p + len].to_vec() });
        p += len;
    }
    out
}

fn material(w: &mut Writer, id: u16, density: f32) {
    w.u8(2);
    w.u16(id);
    w.f32(density);
    w.f32(0.7);
    w.f32(0.0);
}

fn body(w: &mut Writer, id: i32, kind: u8, flags: u8, origin: [f64; 3], size: [i32; 3], mat: u16) {
    w.u8(3);
    w.i32(id);
    w.u8(kind);
    w.u8(flags);
    w.f64(origin[0]);
    w.f64(origin[1]);
    w.f64(origin[2]);
    w.f32(0.0);
    w.f32(0.0);
    w.f32(0.0);
    w.f32(1.0);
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

fn players(w: &mut Writer, list: &[(i32, [f64; 3], bool)]) {
    w.u8(11);
    w.u16(list.len() as u16);
    for (pid, p, g) in list {
        w.i32(*pid);
        w.f64(p[0]);
        w.f64(p[1]);
        w.f64(p[2]);
        w.u8(*g as u8);
        w.u8(0);
    }
}

fn answer(e: &Engine, w: &mut Writer, water_top: i32) {
    for r in records(&e.out.buf) {
        if r.kind == OUT_SECTION_REQ {
            let mut rd = Reader::new(&r.data);
            let (x, y, z) = (rd.i32().unwrap(), rd.i32().unwrap(), rd.i32().unwrap());
            w.u8(9);
            w.i32(x);
            w.i32(y);
            w.i32(z);
            w.u8(0);
            let c = if y < 0 {
                terrain::SOLID
            } else if y * 16 < water_top {
                terrain::WATER
            } else {
                terrain::AIR
            };
            w.u8(c);
        }
    }
}

fn pose(e: &Engine, id: i32) -> Option<([f64; 3], u8)> {
    let mut res = None;
    for r in records(&e.out.buf) {
        if r.kind == OUT_BODY_POSE {
            let mut rd = Reader::new(&r.data);
            if rd.i32().unwrap() == id {
                let p = [rd.f64().unwrap(), rd.f64().unwrap(), rd.f64().unwrap()];
                for _ in 0..10 {
                    rd.f32().unwrap();
                }
                res = Some((p, rd.u8().unwrap()));
            }
        }
    }
    res
}

fn carry(e: &Engine, pid: i32) -> Option<(i32, [f64; 3], f32, u8)> {
    for r in records(&e.out.buf) {
        if r.kind == OUT_CARRY {
            let mut rd = Reader::new(&r.data);
            if rd.i32().unwrap() == pid {
                let b = rd.i32().unwrap();
                let d = [rd.f64().unwrap(), rd.f64().unwrap(), rd.f64().unwrap()];
                return Some((b, d, rd.f32().unwrap(), rd.u8().unwrap()));
            }
        }
    }
    None
}

fn run(e: &mut Engine, ticks: usize, first: Writer, water_top: i32, player: Option<[f64; 3]>) -> [f64; 3] {
    let mut cmd = first;
    let mut last = [0.0; 3];
    for _ in 0..ticks {
        if let Some(p) = player {
            players(&mut cmd, &[(7, p, true)]);
        }
        e.step(&cmd.buf).unwrap();
        cmd = Writer::default();
        answer(e, &mut cmd, water_top);
        if let Some((p, _)) = pose(e, 1) {
            last = p;
        }
    }
    last
}

fn body_cells(w: &mut Writer, id: i32, flags: u8, origin: [f64; 3], cells: &[[i16; 3]]) {
    body_cells_of(w, id, 0, flags, origin, cells);
}

fn body_cells_of(w: &mut Writer, id: i32, kind: u8, flags: u8, origin: [f64; 3], cells: &[[i16; 3]]) {
    w.u8(3);
    w.i32(id);
    w.u8(kind);
    w.u8(flags);
    w.f64(origin[0]);
    w.f64(origin[1]);
    w.f64(origin[2]);
    w.f32(0.0);
    w.f32(0.0);
    w.f32(0.0);
    w.f32(1.0);
    w.u32(cells.len() as u32);
    for c in cells {
        w.i16(c[0]);
        w.i16(c[1]);
        w.i16(c[2]);
        w.u16(0);
    }
}

fn com(e: &Engine, id: i32) -> [f64; 3] {
    let b = &e.bodies[&id];
    let t = e.lanes[b.lane].bodies[b.handle].position().translation.as_dvec3() + e.origin;
    [t.x, t.y, t.z]
}

fn section(w: &mut Writer, key: [i32; 3], solid: impl Fn(i32, i32, i32) -> bool) {
    w.u8(9);
    w.i32(key[0]);
    w.i32(key[1]);
    w.i32(key[2]);
    w.u8(1);
    let mut cls = vec![0u8; 4096];
    for y in 0..16 {
        for z in 0..16 {
            for x in 0..16 {
                if solid(x, y, z) {
                    cls[parallaxmc_engine::terrain::index(x, y, z)] = parallaxmc_engine::terrain::SOLID;
                }
            }
        }
    }
    w.buf.extend_from_slice(&cls);
}

fn joint(w: &mut Writer, jid: i32, a: i32, b: i32, kind: u8, ga: [f64; 3], gb: [f64; 3], ax: [f32; 3], len: f32, motor: (f32, f32)) {
    w.u8(20);
    w.i32(jid);
    w.i32(a);
    w.i32(b);
    w.u8(kind);
    for v in ga.iter().chain(gb.iter()) {
        w.f64(*v);
    }
    for v in ax.iter().chain(ax.iter()) {
        w.f32(*v);
    }
    for v in [0.0f32, 0.0, 0.0, 1.0] {
        w.f32(v);
    }
    w.f32(len);
    w.f32(motor.0);
    w.f32(motor.1);
}

fn wall(e: &mut Engine, x: f64, vx: f32) {
    let mut w = Writer::default();
    body(&mut w, 1, 1, 0, [x, 0.0, -2.0], [1, 3, 5], 0);
    w.u8(6);
    w.i32(1);
    for v in [vx, 0.0, 0.0, 0.0, 0.0, 0.0] {
        w.f32(v);
    }
    e.step(&w.buf).unwrap();
}
