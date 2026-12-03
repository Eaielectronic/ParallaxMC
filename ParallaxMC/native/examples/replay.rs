use std::collections::HashMap;

use rapier3d::glamx::{DVec3, Vec3};
use rphys::engine::proto::{Reader, Writer};
use rphys::engine::terrain;
use rphys::engine::world::*;
use rphys::vertex::PF_NO_CARRY;

type Engine = rphys::engine::Engine<rphys::vertex::Vertex>;

struct Item {
    id: i32,
    kind: u8,
    name: String,
    origin: [f64; 3],
    rot: [f32; 4],
    vox: Vec<(i16, i16, i16, u16)>,
}

fn load(path: &str) -> Vec<Item> {
    let text = std::fs::read_to_string(path).unwrap();
    let mut out = Vec::new();
    for line in text.lines() {
        let p: Vec<&str> = line.split(' ').collect();
        if p.len() < 11 {
            continue;
        }
        let f = |i: usize| p[i].parse::<f64>().unwrap();
        let mut vox = Vec::new();
        for v in p[10].split(';') {
            let t: Vec<&str> = v.split(',').collect();
            let m = if t[3] == "250" { 2 } else { 1 };
            vox.push((t[0].parse().unwrap(), t[1].parse().unwrap(), t[2].parse().unwrap(), m));
        }
        out.push(Item {
            id: p[0].parse().unwrap(),
            kind: p[1].parse().unwrap(),
            name: p[2].to_string(),
            origin: [f(3), f(4), f(5)],
            rot: [f(6) as f32, f(7) as f32, f(8) as f32, f(9) as f32],
            vox,
        });
    }
    out
}

fn records(buf: &[u8]) -> Vec<(u8, Vec<u8>)> {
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

fn answer(e: &Engine, w: &mut Writer, ground: i32) {
    for (k, d) in records(&e.out.buf) {
        if k == OUT_SECTION_REQ {
            let mut rd = Reader::new(&d);
            let (x, y, z) = (rd.i32().unwrap(), rd.i32().unwrap(), rd.i32().unwrap());
            w.u8(9);
            w.i32(x);
            w.i32(y);
            w.i32(z);
            let lo = y * 16;
            if lo + 16 <= ground {
                w.u8(0);
                w.u8(terrain::SOLID);
            } else if lo >= ground {
                w.u8(0);
                w.u8(terrain::AIR);
            } else {
                w.u8(1);
                let mut data = vec![0u8; 4096];
                for yy in 0..16 {
                    if lo + yy < ground {
                        for zz in 0..16 {
                            for xx in 0..16 {
                                data[terrain::index(xx, yy, zz)] = terrain::SOLID;
                            }
                        }
                    }
                }
                for b in data {
                    w.u8(b);
                }
            }
        }
    }
}

fn overlaps(e: &Engine) -> Vec<(i32, i32, usize)> {
    let mut poses = HashMap::new();
    for (id, b) in e.bodies.iter() {
        let rb = &e.lanes[b.lane].bodies[b.handle];
        let p = rb.position();
        poses.insert(*id, (p.translation.as_dvec3() + e.origin, p.rotation));
    }
    let mut out = Vec::new();
    let ids: Vec<i32> = {
        let mut v: Vec<i32> = e.bodies.keys().copied().collect();
        v.sort();
        v
    };
    for &a in ids.iter() {
        let ba = &e.bodies[&a];
        let (pa, qa) = poses[&a];
        for &b in ids.iter() {
            if a >= b {
                continue;
            }
            let bb = &e.bodies[&b];
            let (pb, qb) = poses[&b];
            if pa.distance(pb) > (ba.radius + bb.radius) as f64 {
                continue;
            }
            let inv = qb.inverse();
            let mut deep = 0;
            for y in 0..ba.grid.size.y {
                for z in 0..ba.grid.size.z {
                    for x in 0..ba.grid.size.x {
                        let c = ba.grid.min + rapier3d::glamx::IVec3::new(x, y, z);
                        if ba.grid.get(c) & rphys::engine::body::SOLID == 0 {
                            continue;
                        }
                        let lc = c.as_vec3() + Vec3::splat(0.5) - ba.proto.com;
                        let w = pa + (qa * lc).as_dvec3();
                        let lb = inv * (w - pb).as_vec3() + bb.proto.com;
                        let mut inside = 0;
                        for d in [Vec3::ZERO, Vec3::X * 0.3, Vec3::NEG_X * 0.3, Vec3::Y * 0.3, Vec3::NEG_Y * 0.3, Vec3::Z * 0.3, Vec3::NEG_Z * 0.3] {
                            if bb.grid.solid_at(lb + inv * (qa * d)) {
                                inside += 1;
                            }
                        }
                        if inside >= 1 && bb.grid.solid_at(lb) {
                            deep += 1;
                        }
                    }
                }
            }
            if deep > 0 {
                out.push((a, b, deep));
            }
        }
    }
    out
}

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let items = load(&args[1]);
    let ticks: u32 = args.get(2).map(|s| s.parse().unwrap()).unwrap_or(200);
    let fresh = args.get(3).map(|s| s == "fresh").unwrap_or(false);
    let ground = -60;
    let mut e = Engine::new();
    if let Ok(v) = std::env::var("SUB") { e.cfg.substeps = v.parse().unwrap(); }
    if let Ok(v) = std::env::var("IT") { e.cfg.solver_iters = v.parse().unwrap(); for l in e.world.lanes.iter_mut() { l.integration_parameters.num_solver_iterations = e.world.cfg.solver_iters; } }
    let mut w = Writer::default();
    for (id, d) in [(1u16, 2400f32), (2, 250.0)] {
        w.u8(2);
        w.u16(id);
        w.f32(d);
        w.f32(0.7);
        w.f32(0.05);
    }
    let mut names = HashMap::new();
    for it in items.iter() {
        if it.kind != 0 {
            continue;
        }
        names.insert(it.id, it.name.clone());
        w.u8(3);
        w.i32(it.id);
        w.u8(0);
        w.u8(0);
        for v in it.origin {
            w.f64(v);
        }
        for v in it.rot {
            w.f32(v);
        }
        w.u32(it.vox.len() as u32);
        for v in it.vox.iter() {
            w.i16(v.0);
            w.i16(v.1);
            w.i16(v.2);
            w.u16(v.3);
        }
    }
    let _ = fresh;
    let pz: f64 = std::env::var("PZ").ok().map(|s| s.parse().unwrap()).unwrap_or(10.0);
    let py: f64 = std::env::var("PY").ok().map(|s| s.parse().unwrap()).unwrap_or(-60.0);
    let player = DVec3::new(40.0, py, pz);
    let mut cmds = w.buf.clone();
    let mut worst = 0usize;
    let mut tot_us = 0u64;
    let mut late_us = 0u64;
    for t in 0..ticks {
        let mut w = Writer::default();
        w.buf.extend_from_slice(&cmds);
        w.u8(11);
        w.u16(1);
        w.i32(1);
        w.f64(player.x);
        w.f64(player.y);
        w.f64(player.z);
        w.u8(1);
        w.u8(PF_NO_CARRY);
        e.step(&w.buf).unwrap();
        tot_us += e.last_step_us as u64;
        if t >= ticks / 2 { late_us += e.last_step_us as u64; }
        let mut a = Writer::default();
        answer(&e, &mut a, ground);
        cmds = a.buf;
        let mut active = 0;
        let mut sleeping = 0;
        for (k, d) in records(&e.out.buf) {
            if k == OUT_HEADER {
                let mut rd = Reader::new(&d);
                rd.u32().unwrap();
                rd.u32().unwrap();
                active = rd.u16().unwrap();
                sleeping = rd.u16().unwrap();
            }
        }
        if t % 20 == 0 || t + 1 == ticks {
            let ov = overlaps(&e);
            let total: usize = ov.iter().map(|o| o.2).sum();
            worst = worst.max(total);
            let mut fastest = (0, 0.0f32);
            for (id, b) in e.bodies.iter() {
                let rb = &e.lanes[b.lane].bodies[b.handle];
                let v = rb.linvel().length() + rb.angvel().length();
                if v > fastest.1 {
                    fastest = (*id, v);
                }
            }
            println!("t={t} actifs={active} endormis={sleeping} chevauchements={} voxels_dedans={total} pas={}us plus_rapide=#{} {:.3}", ov.len(), e.last_step_us, fastest.0, fastest.1);
            if t + 1 == ticks || t == 0 {
                for o in ov.iter().take(12) {
                    println!("   #{}({}) dans #{}({}) : {} voxels", o.0, names.get(&o.0).cloned().unwrap_or_default(), o.1, names.get(&o.1).cloned().unwrap_or_default(), o.2);
                }
            }
        }
    }
    let mut ids: Vec<i32> = e.bodies.keys().copied().collect();
    ids.sort();
    for id in ids {
        let b = &e.bodies[&id];
        let rb = &e.lanes[b.lane].bodies[b.handle];
        if !rb.is_sleeping() {
            let a = rb.activation();
            println!("  #{id} {} lane={} tier={} lin={:.5} ang={:.5} t_sleep={:.3} enabled={} waiting={} y={:.3}", names.get(&id).cloned().unwrap_or_default(), b.lane, b.tier, rb.linvel().length(), rb.angvel().length(), a.time_since_can_sleep, rb.is_enabled(), b.waiting, rb.position().translation.y);
        }
    }
    for (pid, p) in e.layer.players.iter() {
        if let Some((h, _)) = p.proxy {
            let rb = &e.lanes[0].bodies[h];
            println!("proxy {pid} sleeping={} lin={:.5} t={:.3} pos={:?}", rb.is_sleeping(), rb.linvel().length(), rb.activation().time_since_can_sleep, rb.translation());
        }
    }
    println!("pire={worst} moyenne={}us seconde_moitie={}us", tot_us / ticks as u64, late_us / (ticks - ticks / 2) as u64);
}
