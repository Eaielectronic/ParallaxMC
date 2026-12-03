use std::sync::atomic::{AtomicU64, Ordering};

use rapier3d::glamx::{DQuat, DVec3, IVec3};

use super::frame::Frame;
use super::shape::Table;
use super::shell::{Class, Shell};

pub const SOLID: u8 = 1;
pub const RESERVED: u8 = 2;
pub const EXPOSED: u8 = 4;
pub const SOFT: u8 = 8;
pub const BLOCK: i32 = 4;
pub const ALIGN: i32 = 4;
pub const MARGIN_NEW: f64 = 0.02;
pub const MARGIN: f64 = 0.03;
pub const EDGE: f64 = 0.42;
pub const MARGIN_KEEP: f64 = 0.045;
pub static MIXED_CENTER: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(true);

static STAMP: AtomicU64 = AtomicU64::new(1);

pub fn stamp() -> u64 {
    STAMP.fetch_add(1, Ordering::Relaxed)
}

pub const UNKNOWN: f32 = f32::NAN;
pub const NONE: f32 = f32::INFINITY;

#[derive(Clone, Default)]
pub struct Lattice {
    pub org: DVec3,
    pub cs: f64,
    pub lo: IVec3,
    pub n: IVec3,
    pub occ: Vec<u8>,
    pub tops: Vec<f32>,
    pub bottoms: Vec<f32>,
}

#[derive(Clone, Default)]
pub struct Memory {
    pub lo: IVec3,
    pub n: IVec3,
    pub solid: Vec<u8>,
    pub tops: Vec<f32>,
    pub bottoms: Vec<f32>,
    pub rot: DQuat,
    pub stamp: u64,
}

impl Memory {
    #[inline]
    fn index(&self, c: IVec3) -> Option<usize> {
        let l = c - self.lo;
        if l.x < 0 || l.y < 0 || l.z < 0 || l.x >= self.n.x || l.y >= self.n.y || l.z >= self.n.z {
            return None;
        }
        Some(((l.y * self.n.z + l.z) * self.n.x + l.x) as usize)
    }

    #[inline]
    pub fn get(&self, c: IVec3) -> Option<bool> {
        self.index(c).map(|i| self.solid[i] != 0)
    }

    pub fn same(&self, frame: &Frame, stamp: u64) -> bool {
        self.stamp == stamp && !self.solid.is_empty() && frame.rot.dot(self.rot).abs() > 1.0 - 1e-13
    }

    fn covers(&self, c0: IVec3, w: i32) -> bool {
        let a = c0 - self.lo;
        let b = a + IVec3::splat(w);
        a.cmpge(IVec3::ZERO).all() && b.cmple(self.n).all()
    }

    pub fn keep(&mut self, lat: &Lattice, frame: &Frame, stamp: u64) {
        self.lo = lat.lo;
        self.n = lat.n;
        self.solid.clear();
        self.solid.extend(lat.occ.iter().map(|o| o & SOLID));
        self.tops.clear();
        self.tops.extend_from_slice(&lat.tops);
        self.bottoms.clear();
        self.bottoms.extend_from_slice(&lat.bottoms);
        self.rot = frame.rot;
        self.stamp = stamp;
    }
}

#[derive(Clone, Copy, Default, Debug)]
pub struct Sampled {
    pub cells: u32,
    pub probes: u32,
    pub skipped: u32,
    pub reused: u32,
}

impl Lattice {
    pub fn reset(&mut self, org: DVec3, cs: f64, lo: IVec3, n: IVec3) {
        self.org = org;
        self.cs = cs;
        self.lo = lo;
        self.n = n;
        let len = (n.x * n.y * n.z) as usize;
        self.occ.clear();
        self.occ.resize(len, 0);
        self.tops.clear();
        self.tops.resize(len, UNKNOWN);
        self.bottoms.clear();
        self.bottoms.resize(len, UNKNOWN);
    }

    #[inline(always)]
    pub fn at(&self, c: IVec3) -> Option<usize> {
        let l = c - self.lo;
        if l.x < 0 || l.y < 0 || l.z < 0 || l.x >= self.n.x || l.y >= self.n.y || l.z >= self.n.z {
            return None;
        }
        Some(((l.y * self.n.z + l.z) * self.n.x + l.x) as usize)
    }

    #[inline(always)]
    pub fn flags(&self, c: IVec3) -> u8 {
        match self.at(c) {
            Some(i) => self.occ[i],
            None => SOLID,
        }
    }

    #[inline(always)]
    pub fn solid(&self, c: IVec3) -> bool {
        self.flags(c) & SOLID != 0
    }

    pub fn solid_world(&self, p: DVec3) -> Option<bool> {
        if self.cs <= 0.0 {
            return None;
        }
        let c = ((p - self.org) / self.cs).floor().as_ivec3();
        self.at(c).map(|i| self.occ[i] & (SOLID | SOFT) == SOLID)
    }

    #[inline(always)]
    pub fn cell_min(&self, c: IVec3) -> DVec3 {
        self.org + c.as_dvec3() * self.cs
    }

    pub fn sample(&mut self, shell: &Shell, table: &Table, frame: &Frame, prev: Option<&Memory>, reuse: bool, wall_from: f64) -> Sampled {
        let mut st = Sampled::default();
        let cs = self.cs;
        let q = cs * 0.25;
        let ex = frame.local_dir(DVec3::new(cs, 0.0, 0.0));
        let ey = frame.local_dir(DVec3::new(0.0, cs, 0.0));
        let ez = frame.local_dir(DVec3::new(0.0, 0.0, cs));
        let mut offs = [DVec3::ZERO; 20];
        let e = cs * EDGE;
        for i in 0..8 {
            let s = DVec3::new(if i & 1 == 0 { -q } else { q }, if i & 2 == 0 { -q } else { q }, if i & 4 == 0 { -q } else { q });
            offs[i] = frame.local_dir(s);
            let s = DVec3::new(if i & 1 == 0 { -e } else { e }, if i & 2 == 0 { -q } else { q }, if i & 4 == 0 { -e } else { e });
            offs[8 + i] = frame.local_dir(s);
        }
        for (k, (x, z)) in [(e, 0.0), (-e, 0.0), (0.0, e), (0.0, -e)].into_iter().enumerate() {
            offs[16 + k] = frame.local_dir(DVec3::new(x, 0.0, z));
        }
        let hulls = [frame.local_half(DVec3::splat(cs * 0.5 - MARGIN_NEW)), frame.local_half(DVec3::splat(cs - MARGIN_NEW)), frame.local_half(DVec3::splat(BLOCK as f64 * cs * 0.5 - MARGIN_NEW))];
        let strict = [frame.local_half(DVec3::splat(cs * 0.5 - MARGIN)), frame.local_half(DVec3::splat(cs * 0.5 - MARGIN_KEEP))];
        let (slo, shi) = (shell.lo().as_dvec3() - DVec3::new(0.0, 1.0, 0.0), shell.hi().as_dvec3());
        let base = frame.local(self.cell_min(self.lo) + DVec3::splat(cs * 0.5));
        let center = |c: IVec3, w: i32| {
            let l = c - self.lo;
            base + ex * (l.x as f64 + (w as f64 - 1.0) * 0.5) + ey * (l.y as f64 + (w as f64 - 1.0) * 0.5) + ez * (l.z as f64 + (w as f64 - 1.0) * 0.5)
        };
        let classify = |lc: DVec3, h: DVec3| -> Class {
            let lo = lc - h;
            let hi = lc + h;
            if hi.x < slo.x || hi.y < slo.y || hi.z < slo.z || lo.x >= shi.x || lo.y >= shi.y || lo.z >= shi.z {
                return Class::Empty;
            }
            shell.classify(lo.as_vec3(), hi.as_vec3())
        };
        let m = frame.to_local;
        let aligned = [m.x_axis, m.y_axis, m.z_axis].iter().all(|c| [c.x, c.y, c.z].iter().all(|v| v.abs() < 1e-5 || (v.abs() - 1.0).abs() < 1e-5));
        let fat = !aligned;
        let mut fill: Vec<(IVec3, i32, bool)> = Vec::new();
        for by in (0..self.n.y).step_by(BLOCK as usize) {
            for bz in (0..self.n.z).step_by(BLOCK as usize) {
                for bx in (0..self.n.x).step_by(BLOCK as usize) {
                    let c0 = self.lo + IVec3::new(bx, by, bz);
                    if reuse
                        && let Some(m) = prev
                            && m.covers(c0, BLOCK) {
                                st.reused += 1;
                                for j in 0..BLOCK {
                                    for k in 0..BLOCK {
                                        let src = m.index(c0 + IVec3::new(0, j, k)).unwrap();
                                        let dst = self.at(c0 + IVec3::new(0, j, k)).unwrap();
                                        let w = BLOCK as usize;
                                        self.occ[dst..dst + w].copy_from_slice(&m.solid[src..src + w]);
                                        self.tops[dst..dst + w].copy_from_slice(&m.tops[src..src + w]);
                                        self.bottoms[dst..dst + w].copy_from_slice(&m.bottoms[src..src + w]);
                                    }
                                }
                                continue;
                            }
                    match classify(center(c0, BLOCK), hulls[2]) {
                        Class::Empty => {
                            st.skipped += 1;
                            continue;
                        }
                        Class::Full => {
                            fill.push((c0, BLOCK, true));
                            continue;
                        }
                        Class::Mixed | Class::Partial => {}
                    }
                    for o in 0..8 {
                        let c1 = c0 + IVec3::new(o & 1, (o >> 1) & 1, o >> 2) * 2;
                        match classify(center(c1, 2), hulls[1]) {
                            Class::Empty => continue,
                            Class::Full => {
                                fill.push((c1, 2, true));
                                continue;
                            }
                            Class::Mixed | Class::Partial => {}
                        }
                        for o2 in 0..8 {
                            let c = c1 + IVec3::new(o2 & 1, (o2 >> 1) & 1, o2 >> 2);
                            let p = center(c, 1);
                            let was = prev.and_then(|m| m.get(c));
                            let hull = match was {
                                Some(true) => strict[1],
                                Some(false) => hulls[0],
                                None => strict[0],
                            };
                            let mixed = match classify(p, hull) {
                                Class::Full => {
                                    fill.push((c, 1, true));
                                    continue;
                                }
                                Class::Empty => continue,
                                Class::Mixed => true,
                                Class::Partial => false,
                            };
                            st.cells += 1;
                            let need = match was {
                                Some(true) => 1,
                                Some(false) => 3,
                                None => 2,
                            };
                            if mixed {
                                if MIXED_CENTER.load(Ordering::Relaxed) && self.cell_min(c).y >= wall_from && shell.inside(table, p.as_vec3(), false) {
                                    fill.push((c, 1, true));
                                }
                                continue;
                            }
                            let mut hits = 0;
                            let mut miss = 0;
                            for off in offs.iter() {
                                st.probes += 1;
                                if shell.inside(table, (p + *off).as_vec3(), fat) {
                                    hits += 1;
                                    if hits >= need {
                                        break;
                                    }
                                } else {
                                    miss += 1;
                                    if miss > offs.len() - need {
                                        break;
                                    }
                                }
                            }
                            if hits >= need || (was != Some(false) && shell.inside(table, p.as_vec3(), false)) {
                                fill.push((c, 1, true));
                            }
                        }
                    }
                }
            }
        }
        for (c, w, _) in fill {
            for j in 0..w {
                for k in 0..w {
                    let row = self.at(c + IVec3::new(0, j, k)).unwrap();
                    for v in &mut self.occ[row..row + w as usize] {
                        *v = SOLID;
                    }
                }
            }
        }
        st
    }
}
