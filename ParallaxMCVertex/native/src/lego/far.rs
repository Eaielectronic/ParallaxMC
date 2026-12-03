use rapier3d::glamx::{DQuat, DVec3, IVec3};
use std::sync::atomic::{AtomicBool, AtomicU32, Ordering};

use super::frame::Frame;
use super::pack::{Cube, View};
use super::probe::Probe;
use super::shape::{self, Table};
use super::shell::Shell;

pub const FAR: u8 = 6;
pub static ON: AtomicBool = AtomicBool::new(true);
pub static REACH: AtomicU32 = AtomicU32::new(15);
pub const MIN_REACH: f32 = 2.5;
pub static BUDGET: AtomicU32 = AtomicU32::new(48);
pub const DOWN: f64 = 16.0;
pub const UP: f64 = 5.0;
pub const SIZES: [i32; 4] = [8, 4, 2, 1];
pub const GAP: [f64; 4] = [8.0, 4.0, 1.5, 0.0];
pub const SPOTS_PER: [usize; 4] = [5, 5, 5, 4];
pub const CLEAR: f64 = 1.0;
pub const INSET: f64 = 0.5;
pub const FILL: f64 = 0.5;
pub const MAX_SIDE: i32 = 48;
pub const MAX_TALL: i32 = 72;
pub const MAX_FALL: f64 = 48.0;
pub const TRIES: usize = 4;
pub const EDGE: f64 = 0.3;
pub const LIFT: f64 = 0.5;
pub const RISE: f64 = 0.03;
pub const SHRINK: f64 = 0.85;
pub const QUANT: f64 = 4.0;
const KEY_Y: i32 = 2_000_000;

pub fn reach() -> f64 {
    REACH.load(Ordering::Relaxed) as f64
}

#[derive(Clone, Default)]
pub struct Far {
    lo: IVec3,
    n: IVec3,
    mark: Vec<u128>,
    surf: Vec<u128>,
    origin: DVec3,
    rot: DQuat,
    stamp: u64,
    fresh: bool,
    key: Option<(IVec3, IVec3, IVec3, IVec3)>,
    cubes: Vec<Cube>,
    pub filled: u32,
    pub fill_us: u32,
    pub pack_us: u32,
}

fn region(view: &View, slo: DVec3, shi: DVec3) -> Option<(IVec3, IVec3)> {
    let r = reach();
    let (a, b) = view.swept();
    let lo = DVec3::new(a.x - r, view.foot.y - DOWN - view.fall.min(MAX_FALL), a.z - r).max(slo - DVec3::ONE);
    let hi = DVec3::new(b.x + r, b.y + UP, b.z + r).min(shi + DVec3::ONE);
    if lo.x >= hi.x || lo.y >= hi.y || lo.z >= hi.z {
        return None;
    }
    let mut l = lo.floor().as_ivec3();
    let mut h = hi.ceil().as_ivec3();
    l.x = l.x.div_euclid(8) * 8;
    l.z = l.z.div_euclid(8) * 8;
    h.x = (h.x + 7).div_euclid(8) * 8;
    h.z = (h.z + 7).div_euclid(8) * 8;
    let f = view.foot.floor().as_ivec3();
    for ax in [0usize, 2] {
        while h[ax] - l[ax] > MAX_SIDE {
            if f[ax] - l[ax] > h[ax] - f[ax] {
                l[ax] += 8;
            } else {
                h[ax] -= 8;
            }
        }
    }
    while h.y - l.y > MAX_TALL {
        if view.fall < 1.0 && f.y - l.y > h.y - f.y {
            l.y += 1;
        } else {
            h.y -= 1;
        }
    }
    let n = h - l;
    (n.x > 0 && n.y > 0 && n.z > 0).then_some((l, n))
}

#[inline]
fn span(y0: i32, y1: i32) -> u128 {
    let a = y0.max(0) as u32;
    let b = y1.min(128) as u32;
    if b <= a {
        return 0;
    }
    let hi = if b >= 128 { u128::MAX } else { (1u128 << b) - 1 };
    hi & !((1u128 << a) - 1)
}

impl Far {
    #[inline]
    fn col(&self, x: i32, z: i32) -> usize {
        (z * self.n.x + x) as usize
    }

    fn same(&self, frame: &Frame, stamp: u64, lo: IVec3, n: IVec3) -> bool {
        !self.mark.is_empty() && self.stamp == stamp && self.lo == lo && self.n == n && self.origin.distance_squared(frame.origin) < 1e-14 && self.rot.dot(frame.rot).abs() > 1.0 - 1e-13
    }

    fn set(&mut self, c: IVec3) {
        if c.x < 0 || c.y < 0 || c.z < 0 || c.x >= self.n.x || c.y >= self.n.y || c.z >= self.n.z {
            return;
        }
        let i = self.col(c.x, c.z);
        let b = 1u128 << c.y;
        if self.mark[i] & b == 0 {
            self.filled += 1;
            self.mark[i] |= b;
        }
    }

    fn fill(&mut self, shell: &Shell, frame: &Frame, table: &Table, lo: IVec3, n: IVec3) {
        self.lo = lo;
        self.n = n;
        self.origin = frame.origin;
        self.rot = frame.rot;
        self.stamp = shell.stamp;
        self.fresh = true;
        let cols = (n.x * n.z) as usize;
        self.mark.clear();
        self.mark.resize(cols, 0);
        self.surf.clear();
        self.surf.resize(cols, 0);
        self.filled = 0;
        let w0 = lo.as_dvec3();
        let w1 = (lo + n).as_dvec3();
        let mut llo = DVec3::splat(f64::MAX);
        let mut lhi = DVec3::splat(f64::MIN);
        for i in 0..8 {
            let c = DVec3::new(if i & 1 == 0 { w0.x } else { w1.x }, if i & 2 == 0 { w0.y } else { w1.y }, if i & 4 == 0 { w0.z } else { w1.z });
            let l = frame.local(c);
            llo = llo.min(l);
            lhi = lhi.max(l);
        }
        let a = (llo.floor().as_ivec3() - IVec3::ONE).max(shell.min);
        let b = (lhi.ceil().as_ivec3() + IVec3::ONE).min(shell.min + shell.size - IVec3::ONE);
        if a.x > b.x || a.y > b.y || a.z > b.z {
            return;
        }
        let m = frame.to_world;
        let hw = DVec3::new(
            m.x_axis.x.abs() + m.y_axis.x.abs() + m.z_axis.x.abs(),
            m.x_axis.y.abs() + m.y_axis.y.abs() + m.z_axis.y.abs(),
            m.x_axis.z.abs() + m.y_axis.z.abs() + m.z_axis.z.abs(),
        ) * (0.5 * SHRINK);
        let full = |v: IVec3| shell.id(v) == shape::FULL;
        for y in a.y..=b.y {
            for z in a.z..=b.z {
                for x in a.x..=b.x {
                    let v = IVec3::new(x, y, z);
                    let id = shell.id(v);
                    if id == shape::EMPTY {
                        continue;
                    }
                    let base = v.as_dvec3();
                    if id == shape::FULL {
                        let c = frame.world(base + DVec3::splat(0.5)) - w0;
                        let inner = full(v + IVec3::X) && full(v - IVec3::X) && full(v + IVec3::Y) && full(v - IVec3::Y) && full(v + IVec3::Z) && full(v - IVec3::Z);
                        if inner {
                            self.set(c.floor().as_ivec3());
                            continue;
                        }
                        let p = (c - hw).floor().as_ivec3();
                        let q = (c + hw).floor().as_ivec3();
                        for cy in p.y..=q.y {
                            for cz in p.z..=q.z {
                                for cx in p.x..=q.x {
                                    self.set(IVec3::new(cx, cy, cz));
                                }
                            }
                        }
                        continue;
                    }
                    for i in 0..2 {
                        for j in 0..2 {
                            for k in 0..2 {
                                let p = base + DVec3::new(0.25 + 0.5 * i as f64, 0.25 + 0.5 * j as f64, 0.25 + 0.5 * k as f64);
                                if shell.inside(table, p.as_vec3(), false) {
                                    self.set((frame.world(p) - w0).floor().as_ivec3());
                                }
                            }
                        }
                    }
                }
            }
        }
        let all = span(0, n.y);
        let get = |s: &Far, x: i32, z: i32| if x < 0 || z < 0 || x >= n.x || z >= n.z { u128::MAX } else { s.mark[s.col(x, z)] };
        for z in 0..n.z {
            for x in 0..n.x {
                let mk = self.mark[self.col(x, z)];
                if mk == 0 {
                    continue;
                }
                let ext = mk | !all;
                let open = !(ext >> 1) | !((ext << 1) | 1) | !get(self, x + 1, z) | !get(self, x - 1, z) | !get(self, x, z + 1) | !get(self, x, z - 1);
                let i = self.col(x, z);
                self.surf[i] = mk & open & all;
            }
        }
    }

    pub fn build(&mut self, shell: &Shell, table: &Table, frame: &Frame, view: &View, core: Option<(DVec3, DVec3)>, out: &mut Vec<Cube>) -> u32 {
        if !ON.load(Ordering::Relaxed) {
            return 0;
        }
        let (slo, shi) = frame.world_bounds(shell.lo(), shell.hi());
        let Some((lo, n)) = region(view, slo, shi) else { return 0 };
        let t0 = std::time::Instant::now();
        if !self.same(frame, shell.stamp, lo, n) {
            self.fill(shell, frame, table, lo, n);
        }
        self.fill_us = t0.elapsed().as_micros() as u32;
        if self.filled == 0 {
            return 0;
        }
        let t1 = std::time::Instant::now();
        let (a, b) = view.swept();
        let core = core.map(|(l, h)| (l + DVec3::new(INSET, 0.25, INSET), h - DVec3::new(INSET, 0.25, INSET))).filter(|(l, h)| l.x < h.x && l.y < h.y && l.z < h.z);
        let q = |v: DVec3| (v * QUANT).round().as_ivec3();
        let ck = core.map_or((IVec3::MAX, IVec3::MAX), |(l, h)| (q(l), q(h)));
        let key = (q(a), q(b), ck.0, ck.1);
        if !self.fresh && self.key == Some(key) {
            out.extend_from_slice(&self.cubes);
            return self.cubes.len() as u32;
        }
        self.fresh = false;
        self.key = Some(key);
        self.cubes.clear();
        let hit = |lo: DVec3, hi: DVec3, p: DVec3, q: DVec3| lo.x < q.x && hi.x > p.x && lo.y < q.y && hi.y > p.y && lo.z < q.z && hi.z > p.z;
        let blocked = |lo: DVec3, hi: DVec3, g: f64| {
            let e = DVec3::splat(CLEAR + g);
            if hit(lo, hi, a - e, b + e) {
                return true;
            }
            core.is_some_and(|(cl, ch)| hit(lo, hi, cl - DVec3::splat(g), ch + DVec3::splat(g)))
        };
        let probe = Probe { shell, table, frame };
        let w0 = lo.as_dvec3();
        let mut done = vec![0u128; (n.x * n.z) as usize];
        let mut pending: Vec<(i32, i32, i32, usize, bool)> = Vec::new();
        for (si, &s) in SIZES.iter().enumerate() {
            let g = GAP[si];
            let sf = s as f64;
            for tz in 0..(n.z + s - 1) / s {
                for tx in 0..(n.x + s - 1) / s {
                    let x0 = tx * s;
                    let z0 = tz * s;
                    let x1 = (x0 + s).min(n.x);
                    let z1 = (z0 + s).min(n.z);
                    let mut cand = 0u128;
                    for z in z0..z1 {
                        for x in x0..x1 {
                            let i = self.col(x, z);
                            cand |= self.surf[i] & !done[i];
                        }
                    }
                    let mut tried = 0;
                    while cand != 0 && (s == 1 || tried < TRIES) {
                        let y = 127 - cand.leading_zeros() as i32;
                        cand &= !(1u128 << y);
                        let top_i = y + 1;
                        let y0 = top_i - s;
                        let cx = w0.x + x0 as f64;
                        let cz = w0.z + z0 as f64;
                        let mut top = w0.y + top_i as f64;
                        if blocked(DVec3::new(cx, top - sf - 1.0, cz), DVec3::new(cx + sf, top + LIFT, cz + sf), g) {
                            tried += 1;
                            continue;
                        }
                        if s > 1 {
                            let r = span(y0, top_i);
                            let mut cols = 0;
                            for z in z0..z1 {
                                for x in x0..x1 {
                                    if self.mark[self.col(x, z)] & r != 0 {
                                        cols += 1;
                                    }
                                }
                            }
                            if (cols as f64) < FILL * (s * s) as f64 {
                                tried += 1;
                                continue;
                            }
                        }
                        let _ = &mut top;
                        let mut open = false;
                        for z in z0..z1 {
                            for x in x0..x1 {
                                let c = self.mark[self.col(x, z)];
                                if c & (1u128 << y) != 0 && (top_i >= n.y || c & (1u128 << top_i) == 0) {
                                    open = true;
                                }
                            }
                        }
                        pending.push((x0, z0, top_i, si, open));
                        let r = span(y0, top_i);
                        for z in z0..z1 {
                            for x in x0..x1 {
                                done[self.col(x, z)] |= r;
                            }
                        }
                        cand &= !r;
                    }
                }
            }
        }
        let budget = BUDGET.load(Ordering::Relaxed) as usize;
        let boxed = |p: &(i32, i32, i32, usize, bool)| {
            let sf = SIZES[p.3] as f64;
            let lo3 = DVec3::new(w0.x + p.0 as f64, w0.y + p.2 as f64 - sf, w0.z + p.1 as f64);
            let hi3 = lo3 + DVec3::splat(sf);
            (a - hi3).max(lo3 - b).max(DVec3::ZERO).length_squared()
        };
        if pending.len() > budget {
            pending.sort_by(|x, y| boxed(x).total_cmp(&boxed(y)));
            pending.truncate(budget);
        }
        for &(x0, z0, top_i, si, open) in &pending {
            let sf = SIZES[si] as f64;
            let cx = w0.x + x0 as f64;
            let cz = w0.z + z0 as f64;
            let mut top = w0.y + top_i as f64;
            let start = top + LIFT;
            let k = SPOTS_PER[si];
            let mut best: Option<f64> = None;
            for i in 0..k {
                for j in 0..k {
                    let u = -EDGE + (sf + 2.0 * EDGE) * i as f64 / (k - 1) as f64;
                    let v = -EDGE + (sf + 2.0 * EDGE) * j as f64 / (k - 1) as f64;
                    if let Some(t) = probe.first(cx + u, cz + v, start, top - sf.min(2.0), true)
                        && t < start - 1e-6 {
                            best = Some(best.map_or(t, |q: f64| q.max(t)));
                        }
                }
            }
            if let Some(t) = best.filter(|_| open) {
                top = t + RISE;
            }
            self.cubes.push(Cube { min: DVec3::new(cx, top - sf, cz), size: sf, key: IVec3::new((lo.x + x0) * 8 + FAR as i32, KEY_Y + (lo.y + top_i) * 4 + si as i32, lo.z + z0), kind: FAR });
        }
        self.pack_us = t1.elapsed().as_micros() as u32;
        out.extend_from_slice(&self.cubes);
        self.cubes.len() as u32
    }
}
