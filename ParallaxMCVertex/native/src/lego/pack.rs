use rapier3d::glamx::{DVec3, IVec3};

use super::frame::Frame;
use super::lattice::{EXPOSED, Lattice, RESERVED, SOLID};
use super::shape::Table;
use super::shell::Shell;
use super::probe::Probe;
use super::ramp::{Ramp, slope};

pub const LATTICE: u8 = 0;
pub const ROUGH: u8 = 1;
pub const FLOOR: u8 = 2;
pub const WIDE_FLOOR: u8 = 3;
pub const CEILING: u8 = 4;
pub const WALL: u8 = 5;
pub static WALL_OUT: std::sync::atomic::AtomicU32 = std::sync::atomic::AtomicU32::new(50);
pub static FLOOR_K: std::sync::atomic::AtomicU32 = std::sync::atomic::AtomicU32::new(50);
pub const HEAD_FROM: f64 = 1.45;
pub static HEAD_GIVE: std::sync::atomic::AtomicU32 = std::sync::atomic::AtomicU32::new(0);
pub static WALL_SLACK: std::sync::atomic::AtomicU32 = std::sync::atomic::AtomicU32::new(0);
pub static SIDE_MID: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(true);
pub static SIDE_BIAS: std::sync::atomic::AtomicU32 = std::sync::atomic::AtomicU32::new(0);
pub static FLOOR_MID: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);
pub static CEIL_SLACK: std::sync::atomic::AtomicU32 = std::sync::atomic::AtomicU32::new(100);
pub static WALLS: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(true);
pub const PLATE_STEP: f64 = 0.26;
pub const SIDE_DOWN: f64 = 0.35;
pub static SIDE_CUT: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(true);
pub const STEEP: f64 = 0.25;
pub const RAISE: f64 = 1.6;
const STEEP_TAG: f32 = 64.0;
pub const PLATE_MARGIN: f64 = 0.12;

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Cube {
    pub min: DVec3,
    pub size: f64,
    pub key: IVec3,
    pub kind: u8,
}

impl Cube {
    pub fn max(&self) -> DVec3 {
        self.min + DVec3::splat(self.size)
    }

    pub fn bottom_center(&self) -> DVec3 {
        DVec3::new(self.min.x + self.size * 0.5, self.min.y, self.min.z + self.size * 0.5)
    }
}

pub const DROP: f64 = 0.3;

#[derive(Clone, Copy, Debug)]
pub struct View {
    pub foot: DVec3,
    pub height: f64,
    pub path: DVec3,
    pub down: f64,
    pub up: f64,
    pub radius: f64,
    pub fine: f64,
    pub floors: f64,
    pub lod: [f64; 4],
    pub sweep: f64,
    pub still: bool,
    pub pace: f64,
    pub pad: bool,
    pub fall: f64,
    pub drift: DVec3,
}

pub fn reach(vy: f64, ticks: usize) -> (f64, f64) {
    let (mut v, mut y, mut lo, mut hi) = (vy, 0.0f64, 0.0f64, 0.0f64);
    for _ in 0..ticks {
        y += v;
        lo = lo.min(y);
        hi = hi.max(y);
        v = (v - 0.08) * 0.98;
    }
    (-lo, hi)
}

impl View {
    pub fn new(foot: DVec3, height: f64, path: DVec3, fall: f64) -> View {
        View {
            foot,
            height,
            path: DVec3::new(path.x, 0.0, path.z),
            down: (1.25 + fall).min(9.0),
            up: 0.75,
            radius: 2.25,
            fine: 1.0,
            floors: 1.9,
            lod: [0.0, 0.7, 1.4, 2.8],
            sweep: 0.0,
            still: false,
            pace: 0.0,
            pad: false,
            fall,
            drift: DVec3::ZERO,
        }
    }

    pub fn swept(&self) -> (DVec3, DVec3) {
        let e = self.foot + self.path;
        (
            DVec3::new(self.foot.x.min(e.x) - 0.3, self.foot.y, self.foot.z.min(e.z) - 0.3),
            DVec3::new(self.foot.x.max(e.x) + 0.3, self.foot.y + self.height, self.foot.z.max(e.z) + 0.3),
        )
    }

    #[inline]
    pub fn hdist(&self, x: f64, z: f64) -> f64 {
        let rx = x - self.foot.x;
        let rz = z - self.foot.z;
        let l2 = self.path.x * self.path.x + self.path.z * self.path.z;
        let t = if l2 > 1e-9 { ((rx * self.path.x + rz * self.path.z) / l2).clamp(0.0, 1.0) } else { 0.0 };
        let dx = rx - self.path.x * t;
        let dz = rz - self.path.z * t;
        (dx * dx + dz * dz).sqrt()
    }

    #[inline]
    pub fn box_dist(&self, lo: DVec3, hi: DVec3) -> f64 {
        let (a, b) = self.swept();
        let d = (a - hi).max(lo - b).max(DVec3::ZERO);
        d.length()
    }

    pub fn rank(&self, lo: DVec3, hi: DVec3) -> f64 {
        let (a, b) = self.swept();
        let mut d = (a - hi).max(lo - b).max(DVec3::ZERO);
        if hi.y < a.y {
            d.y *= DROP;
        }
        d.length_squared()
    }
}

#[derive(Clone, Copy, Default, Debug)]
pub struct Packed {
    pub lattice: u32,
    pub rough: u32,
    pub floors: u32,
    pub wide: u32,
    pub ceilings: u32,
    pub walls: u32,
    pub under: f64,
    pub ramp: f64,
}

#[derive(Clone, Copy)]
pub(super) struct Top {
    pub(super) j: i32,
    pub(super) t: f64,
    pub(super) refined: bool,
    pub(super) steep: bool,
    pub(super) base: f64,
}

#[derive(Clone, Default)]
pub struct Scratch {
    tops: Vec<Option<Top>>,
    raw: Vec<Option<Top>>,
    seen: Vec<bool>,
    done: Vec<bool>,
    reach: Vec<u8>,
    levels: [Vec<Node>; 4],
    pub rough: parallaxmc_engine::fast::FastMap<IVec3, bool>,
    origin: [IVec3; 4],
    dims: [IVec3; 4],
    pitch: f64,
}

#[derive(Clone, Copy, Default)]
struct Node {
    full: bool,
    rel: bool,
    res: bool,
    cnt: u16,
}

const IN_RADIUS: u8 = 1;
const IN_FLOORS: u8 = 2;
pub(super) const IN_FINE: u8 = 4;

pub fn pack(lat: &mut Lattice, shell: &Shell, table: &Table, frame: &Frame, view: &View, sc: &mut Scratch, out: &mut Vec<Cube>) -> Packed {
    let mut st = Packed { under: f64::MIN, ..Default::default() };
    let probe = Probe { shell, table, frame };
    let cs = lat.cs;
    let n = lat.n;
    let nx = n.x as usize;
    let nxz = (n.x * n.z) as usize;
    let foot = view.foot;
    let floor_lo = foot.y - view.down;
    let floor_hi = foot.y + 0.85;
    let cols = nxz;
    sc.tops.clear();
    sc.tops.resize(cols, None);
    sc.done.clear();
    sc.done.resize(cols, false);
    sc.reach.clear();
    sc.reach.resize(cols, 0);
    let col = |i: i32, k: i32| (k * n.x + i) as usize;
    let y_org = lat.cell_min(lat.lo).y;
    for k in 0..n.z {
        for i in 0..n.x {
            let m = lat.cell_min(lat.lo + IVec3::new(i, 0, k));
            let d = view.hdist(m.x + cs * 0.5, m.z + cs * 0.5);
            let mut r = 0;
            if d <= view.radius + cs {
                r |= IN_RADIUS;
            }
            if d <= view.floors + cs {
                r |= IN_FLOORS;
            }
            if d <= view.fine + cs {
                r |= IN_FINE;
            }
            sc.reach[col(i, k)] = r;
        }
    }
    for k in 0..n.z {
        for i in 0..n.x {
            let g = col(i, k);
            if sc.reach[g] & IN_FLOORS == 0 {
                continue;
            }
            let m = lat.cell_min(lat.lo + IVec3::new(i, 0, k));
            for j in (0..n.y - 1).rev() {
                let x = j as usize * nxz + g;
                if lat.occ[x] & SOLID == 0 || lat.occ[x + nxz] & SOLID != 0 {
                    continue;
                }
                let y0 = y_org + j as f64 * cs;
                let top = y0 + cs;
                if top > floor_hi + cs {
                    continue;
                }
                if top < floor_lo {
                    break;
                }
                let cached = lat.tops[x];
                let probed = if cached.is_nan() {
                    let r = probe.top(m.x, m.z, cs, y0, cs).map(|(hi, lo)| (if FLOOR_MID.load(std::sync::atomic::Ordering::Relaxed) { lo + (hi - lo) * FLOOR_K.load(std::sync::atomic::Ordering::Relaxed) as f64 / 100.0 } else { hi }, hi - lo > STEEP));
                    lat.tops[x] = r.map_or(super::lattice::NONE, |(t, steep)| (t - y0) as f32 + if steep { STEEP_TAG } else { 0.0 });
                    r
                } else if cached.is_finite() {
                    let steep = cached > STEEP_TAG * 0.5;
                    Some((y0 + (cached - if steep { STEEP_TAG } else { 0.0 }) as f64, steep))
                } else {
                    None
                };
                let found = match probed {
                    Some((t, steep)) if (t - top).abs() > 0.004 && t <= floor_hi + cs => Top { j, t, refined: true, steep, base: t },
                    Some((_, steep)) => Top { j, t: top, refined: false, steep, base: top },
                    _ => Top { j, t: top, refined: false, steep: false, base: top },
                };
                sc.tops[g] = Some(found);
                break;
            }
        }
    }
    let footprint = |lo: DVec3, s: f64| lo.x < foot.x + 0.3 && lo.x + s > foot.x - 0.3 && lo.z < foot.z + 0.3 && lo.z + s > foot.z - 0.3;
    sc.raw.clear();
    sc.raw.extend_from_slice(&sc.tops);
    sc.seen.clear();
    sc.seen.resize(cols, false);
    let mut stack: Vec<usize> = Vec::new();
    let mut comp: Vec<usize> = Vec::new();
    for start in 0..cols {
        if sc.seen[start] || !sc.raw[start].is_some_and(|t| t.steep) {
            continue;
        }
        comp.clear();
        stack.clear();
        stack.push(start);
        sc.seen[start] = true;
        let base = sc.raw[start].unwrap().t;
        let mut peak = base;
        let mut floor = base;
        while let Some(g) = stack.pop() {
            comp.push(g);
            let t = sc.raw[g].unwrap().t;
            floor = floor.min(t);
            peak = peak.max(t);
            let (i, k) = ((g % nx) as i32, (g / nx) as i32);
            for (dx, dz) in [(1i32, 0i32), (-1, 0), (0, 1), (0, -1)] {
                let (a, b) = (i + dx, k + dz);
                if a < 0 || b < 0 || a >= n.x || b >= n.z {
                    continue;
                }
                let h = col(a, b);
                let Some(o) = sc.raw[h] else { continue };
                if o.steep {
                    if !sc.seen[h] {
                        sc.seen[h] = true;
                        stack.push(h);
                    }
                } else if o.t > t && o.t - t < RAISE {
                    peak = peak.max(o.t);
                }
            }
        }
        if peak - floor >= RAISE {
            continue;
        }
        for g in comp.iter() {
            let t = sc.raw[*g].unwrap();
            let m = lat.cell_min(lat.lo + IVec3::new((*g % nx) as i32, 0, (*g / nx) as i32));
            if peak > t.t + 0.004 && !footprint(DVec3::new(m.x, 0.0, m.z), cs) {
                sc.tops[*g] = Some(Top { j: t.j, t: peak, refined: true, steep: true, base: t.t });
            }
        }
    }
    let mut contact = f64::MIN;
    for k in 0..n.z {
        for i in 0..n.x {
            if let Some(t) = sc.tops[col(i, k)] {
                let m = lat.cell_min(lat.lo + IVec3::new(i, 0, k));
                if !t.steep && footprint(DVec3::new(m.x, 0.0, m.z), cs) && t.t <= foot.y + PLATE_STEP {
                    contact = contact.max(t.t);
                }
            }
        }
    }
    let c0 = lat.cell_min(lat.lo);
    let near = move |i: i32, k: i32| {
        let m = DVec3::new(c0.x + i as f64 * cs, 0.0, c0.z + k as f64 * cs);
        let dx = (foot.x - (m.x + cs * 0.5)).abs() - cs * 0.5;
        let dz = (foot.z - (m.z + cs * 0.5)).abs() - cs * 0.5;
        dx.max(dz)
    };
    let ramp = slope(&sc.tops, &sc.reach, col, n, &near, cs);
    if ramp.is_none() && contact > f64::MIN && contact > foot.y - PLATE_STEP {
        let reach = if view.still { 0.3 } else { 0.3 + view.sweep + PLATE_MARGIN };
        for k in 0..n.z {
            for i in 0..n.x {
                let g = col(i, k);
                let Some(t) = sc.tops[g] else { continue };
                if t.steep || near(i, k) > reach || (t.t - contact).abs() >= PLATE_STEP || (t.t - contact).abs() < 1e-6 || (view.still && t.t > contact) {
                    continue;
                }
                sc.tops[g] = Some(Top { j: t.j, t: contact, refined: true, steep: false, base: t.base });
            }
        }
    }
    if let Some(Ramp { ux, uz, along_x, tan }) = ramp {
        st.ramp = tan;
        let pitch = if view.pace > SPRINT_PACE + PACE_HYST { SPRINT_PITCH } else if view.pace < SPRINT_PACE - PACE_HYST { WALK_PITCH } else if sc.pitch > 0.0 { sc.pitch } else { WALK_PITCH };
        sc.pitch = pitch;
        let mut field: Vec<Option<f64>> = vec![None; cols];
        let (mut lo_x, mut lo_z, mut hi_x, mut hi_z) = (f64::MAX, f64::MAX, f64::MIN, f64::MIN);
        for k in 0..n.z {
            for i in 0..n.x {
                let g = col(i, k);
                if sc.reach[g] & IN_FINE == 0 {
                    continue;
                }
                let Some(t) = sc.tops[g].filter(|t| !t.steep) else { continue };
                field[g] = Some(t.t);
                sc.done[g] = true;
                lat.occ[t.j as usize * nxz + g] |= RESERVED;
                let m = lat.cell_min(lat.lo + IVec3::new(i, 0, k));
                if footprint(DVec3::new(m.x, 0.0, m.z), cs) {
                    st.under = st.under.max(t.t);
                }
                lo_x = lo_x.min(m.x);
                lo_z = lo_z.min(m.z);
                hi_x = hi_x.max(m.x + cs);
                hi_z = hi_z.max(m.z + cs);
            }
        }
        let (ox, oz) = (if ux { cs } else { 0.0 }, if uz { cs } else { 0.0 });
        let sample = |i: i32, k: i32| if i < 0 || k < 0 || i >= n.x || k >= n.z { None } else { field[col(i, k)] };
        let height = |x: f64, z: f64| -> Option<f64> {
            let fi = (x - c0.x - ox) / cs;
            let fk = (z - c0.z - oz) / cs;
            let (i, k) = (fi.floor() as i32, fk.floor() as i32);
            let (u, w) = (fi - i as f64, fk - k as f64);
            let mut sum = 0.0;
            let mut wt = 0.0;
            for (di, dk, f) in [(0, 0, (1.0 - u) * (1.0 - w)), (1, 0, u * (1.0 - w)), (0, 1, (1.0 - u) * w), (1, 1, u * w)] {
                if let Some(v) = sample(i + di, k + dk) {
                    sum += v * f;
                    wt += f;
                }
            }
            if wt > 1e-6 { Some(sum / wt) } else { None }
        };
        let owner = |x: f64, z: f64| {
            let i = ((x - c0.x) / cs).floor() as i32;
            let k = ((z - c0.z) / cs).floor() as i32;
            sample(i, k).is_some()
        };
        if lo_x < hi_x {
            let (px, pz) = if along_x { (pitch, cs) } else { (cs, pitch) };
            let (bx, bz) = if along_x { (0.0, c0.z) } else { (c0.x, 0.0) };
            for a in ((lo_x - bx) / px).floor() as i32..=((hi_x - cs - bx) / px).ceil() as i32 {
                for b in ((lo_z - bz) / pz).floor() as i32..=((hi_z - cs - bz) / pz).ceil() as i32 {
                    let (x, z) = (bx + a as f64 * px, bz + b as f64 * pz);
                    if !owner(x + cs * 0.5, z + cs * 0.5) {
                        continue;
                    }
                    let Some(top) = height(x + ox, z + oz) else { continue };
                    out.push(Cube { min: DVec3::new(x, top - cs, z), size: cs, key: IVec3::new(a * 8 + 4, if along_x { 2 } else { 3 }, b), kind: FLOOR });
                    st.floors += 1;
                }
            }
        }
    }
    let even = |v: i32| v.rem_euclid(2) == 0;
    let i0 = if even(lat.lo.x) { 0 } else { 1 };
    let k0 = if even(lat.lo.z) { 0 } else { 1 };
    for k in (k0..n.z - 1).step_by(2) {
        for i in (i0..n.x - 1).step_by(2) {
            let group = [col(i, k), col(i + 1, k), col(i, k + 1), col(i + 1, k + 1)];
            if group.iter().any(|g| sc.reach[*g] & IN_FINE != 0) {
                continue;
            }
            let mut hi = f64::MIN;
            let mut lo = f64::MAX;
            let mut ok = true;
            let mut refined = false;
            for g in group.iter() {
                match sc.tops[*g] {
                    Some(t) => {
                        hi = hi.max(t.t);
                        lo = lo.min(t.t);
                        refined |= t.refined;
                    }
                    None => ok = false,
                }
            }
            if !ok || !refined || hi - lo > 0.3 {
                continue;
            }
            let s = cs * 2.0;
            for (gi, g) in group.iter().enumerate() {
                sc.done[*g] = true;
                let ci = i + (gi as i32 & 1);
                let ck = k + (gi as i32 >> 1);
                let gc = col(ci, ck);
                for j in 0..n.y {
                    let y0 = y_org + j as f64 * cs;
                    if y0 < hi && y0 + cs > hi - s {
                        let x = j as usize * nxz + gc;
                        if lat.occ[x] & SOLID != 0 {
                            lat.occ[x] |= RESERVED;
                        }
                    }
                }
            }
            let m = lat.cell_min(lat.lo + IVec3::new(i, 0, k));
            let min = DVec3::new(m.x, hi - s, m.z);
            if footprint(min, s) {
                st.under = st.under.max(hi);
            }
            out.push(Cube { min, size: s, key: IVec3::new((lat.lo.x + i) * 8 + 6, 0, lat.lo.z + k), kind: WIDE_FLOOR });
            st.wide += 1;
        }
    }
    for k in 0..n.z {
        for i in 0..n.x {
            let g = col(i, k);
            if sc.done[g] {
                continue;
            }
            let Some(top) = sc.tops[g] else { continue };
            let m = lat.cell_min(lat.lo + IVec3::new(i, top.j, k));
            if !top.steep && footprint(DVec3::new(m.x, 0.0, m.z), cs) {
                st.under = st.under.max(top.t);
            }
            if sc.reach[g] & IN_FINE != 0 && !top.steep && !footprint(DVec3::new(m.x, 0.0, m.z), cs) && top.t > foot.y + 0.01 && top.t < foot.y + super::player::STEP {
                let mut room = f64::MAX;
                for j in top.j + 1..n.y {
                    let y0 = y_org + j as f64 * cs;
                    if y0 >= top.t + view.height {
                        break;
                    }
                    let x = j as usize * nxz + g;
                    if lat.occ[x] & SOLID != 0 {
                        let b = lat.bottoms[x];
                        room = if b.is_finite() { y0 + b as f64 } else { y0 } - top.t;
                        break;
                    }
                }
                if room < view.height - 0.01 {
                    let layers = ((room / cs).ceil() as i32).clamp(1, BLOCK_LAYERS);
                    for l in 0..layers {
                        out.push(Cube { min: DVec3::new(m.x, top.t + l as f64 * cs, m.z), size: cs, key: IVec3::new((lat.lo.x + i) * 8 + 5, 20 + l, lat.lo.z + k), kind: FLOOR });
                    }
                }
            }
            if !top.refined {
                continue;
            }
            lat.occ[top.j as usize * nxz + g] |= RESERVED;
            out.push(Cube { min: DVec3::new(m.x, top.t - cs, m.z), size: cs, key: IVec3::new((lat.lo.x + i) * 8 + 5, 0, lat.lo.z + k), kind: FLOOR });
            let mut below = top.t - cs;
            let mut layer = 1;
            while below > top.base + 0.01 && layer < 8 {
                let bottom = (below - cs).max(top.base - cs);
                out.push(Cube { min: DVec3::new(m.x, bottom, m.z), size: cs, key: IVec3::new((lat.lo.x + i) * 8 + 5, layer, lat.lo.z + k), kind: FLOOR });
                st.floors += 1;
                below = bottom;
                layer += 1;
            }
            st.floors += 1;
        }
    }
    let slack = if frame.local_dir(DVec3::Y).y < 0.9998 { CEIL_SLACK.load(std::sync::atomic::Ordering::Relaxed) as f64 / 1000.0 } else { 0.0 };
    let ceil_lo = foot.y + 1.0;
    let ceil_hi = foot.y + view.height + 1.0;
    for k in 0..n.z {
        for i in 0..n.x {
            let g = col(i, k);
            if sc.reach[g] & IN_FINE == 0 {
                continue;
            }
            let m = lat.cell_min(lat.lo + IVec3::new(i, 0, k));
            for j in 1..n.y {
                let x = j as usize * nxz + g;
                let fl = lat.occ[x];
                if fl & SOLID == 0 || fl & RESERVED != 0 || lat.occ[x - nxz] & SOLID != 0 {
                    continue;
                }
                let y0 = y_org + j as f64 * cs;
                if y0 < ceil_lo {
                    continue;
                }
                if y0 > ceil_hi {
                    break;
                }
                let cached = lat.bottoms[x];
                let b = if cached.is_nan() {
                    let b = probe.bottom(m.x, m.z, cs, y0, cs);
                    lat.bottoms[x] = b.map_or(super::lattice::NONE, |b| (b - y0) as f32);
                    b
                } else if cached.is_finite() {
                    Some(y0 + cached as f64)
                } else {
                    None
                };
                if let Some(b) = b
                    && ((b - y0).abs() > 0.004 || slack > 0.0) && b >= ceil_lo - cs {
                        lat.occ[x] |= RESERVED;
                        out.push(Cube { min: DVec3::new(m.x, b + slack, m.z), size: cs, key: IVec3::new((lat.lo.x + i) * 8 + 7, lat.lo.y + j, lat.lo.z + k), kind: CEILING });
                        st.ceilings += 1;
                    }
                break;
            }
        }
    }
    if WALLS.load(std::sync::atomic::Ordering::Relaxed) {
        let tl = frame.to_local;
        let skew = [tl.x_axis, tl.y_axis, tl.z_axis].iter().any(|c| [c.x, c.y, c.z].iter().any(|v| v.abs() > 1e-4 && (v.abs() - 1.0).abs() > 1e-4));
        let give = if skew { WALL_SLACK.load(std::sync::atomic::Ordering::Relaxed) as f64 / 1000.0 } else { 0.0 };
        let wall_lo = foot.y + 0.02;
        let wall_hi = foot.y + view.height;
        for k in 0..n.z {
            for i in 0..n.x {
                let g = col(i, k);
                if sc.reach[g] & IN_FINE == 0 {
                    continue;
                }
                let m0 = lat.cell_min(lat.lo + IVec3::new(i, 0, k));
                let dx = foot.x - (m0.x + cs * 0.5);
                let dz = foot.z - (m0.z + cs * 0.5);
                for j in 0..n.y {
                    let y0 = y_org + j as f64 * cs;
                    if y0 + cs <= wall_lo {
                        continue;
                    }
                    if y0 >= wall_hi {
                        break;
                    }
                    let x = j as usize * nxz + g;
                    let fl = lat.occ[x];
                    if fl & SOLID == 0 || fl & RESERVED != 0 {
                        continue;
                    }
                    let air = |y: usize| lat.occ[y] & SOLID == 0;
                    let sx = if dx > cs * 0.5 && (i + 1) < n.x && air(x + 1) { 1.0 } else if dx < -cs * 0.5 && i > 0 && air(x - 1) { -1.0 } else { 0.0 };
                    let sz = if dz > cs * 0.5 && (k + 1) < n.z && air(x + nx) { 1.0 } else if dz < -cs * 0.5 && k > 0 && air(x - nx) { -1.0 } else { 0.0 };
                    if sx == 0.0 && sz == 0.0 {
                        continue;
                    }
                    let give = if slack > 0.0 && y0 >= foot.y + HEAD_FROM { give + HEAD_GIVE.load(std::sync::atomic::Ordering::Relaxed) as f64 / 1000.0 } else { give };
                    let mut shift = DVec3::ZERO;
                    let mut ok = true;
                    let mut deep_x = 0;
                    let mut deep_z = 0;
                    if sx != 0.0 {
                        let face = if sx > 0.0 { m0.x + cs } else { m0.x };
                        match probe.side(0, sx, face, m0.z, m0.z + cs, y0, y0 + cs, cs * WALL_OUT.load(std::sync::atomic::Ordering::Relaxed) as f64 / 100.0, cs * 1.5) {
                            Some(f) => {
                                shift.x = f - sx * give - face;
                                if -shift.x * sx > cs * 0.5 {
                                    deep_x = -(sx as i32);
                                }
                            }
                            None => ok = false,
                        }
                    }
                    if ok && sz != 0.0 {
                        let face = if sz > 0.0 { m0.z + cs } else { m0.z };
                        match probe.side(2, sz, face, m0.x + shift.x, m0.x + shift.x + cs, y0, y0 + cs, cs * WALL_OUT.load(std::sync::atomic::Ordering::Relaxed) as f64 / 100.0, cs * 1.5) {
                            Some(f) => {
                                shift.z = f - sz * give - face;
                                if -shift.z * sz > cs * 0.5 {
                                    deep_z = -(sz as i32);
                                }
                            }
                            None => ok = false,
                        }
                    }
                    if !ok || (shift.x.abs() < 0.004 && shift.z.abs() < 0.004) {
                        continue;
                    }
                    lat.occ[x] |= RESERVED | super::lattice::SOFT;
                    if deep_x != 0 {
                        let b = i + deep_x;
                        if b >= 0 && b < n.x {
                            let y = (x as i64 + deep_x as i64) as usize;
                            if lat.occ[y] & SOLID != 0 && shift.x.abs() > cs {
                                lat.occ[y] |= RESERVED;
                            }
                        }
                    }
                    if deep_z != 0 {
                        let b = k + deep_z;
                        if b >= 0 && b < n.z {
                            let y = (x as i64 + deep_z as i64 * nx as i64) as usize;
                            if lat.occ[y] & SOLID != 0 && shift.z.abs() > cs {
                                lat.occ[y] |= RESERVED;
                            }
                        }
                    }
                    out.push(Cube { min: DVec3::new(m0.x, y0, m0.z) + shift, size: cs, key: IVec3::new((lat.lo.x + i) * 8 + 5, 1000 + lat.lo.y + j, lat.lo.z + k), kind: WALL });
                    st.walls += 1;
                }
            }
        }
    }
    let side_lo = if SIDE_CUT.load(std::sync::atomic::Ordering::Relaxed) { foot.y - SIDE_DOWN - view.fall.max(0.0) } else { foot.y - view.down };
    let side_hi = foot.y + view.height + 0.3;
    let up_hi = foot.y + view.height + view.up;
    let down_lo = foot.y + 0.3;
    let down_hi = foot.y + view.height + 1.0;
    let ny = n.y as usize;
    let nz = n.z as usize;
    for j in 0..ny {
        let y0 = y_org + j as f64 * cs;
        let y1 = y0 + cs;
        let lateral = y1 > side_lo && y0 < side_hi;
        let upward = y1 >= side_lo && y1 <= up_hi;
        let downward = y0 >= down_lo && y0 <= down_hi;
        if !lateral && !upward && !downward {
            continue;
        }
        for k in 0..nz {
            for i in 0..nx {
                let g = k * nx + i;
                if sc.reach[g] & IN_RADIUS == 0 {
                    continue;
                }
                let x = j * nxz + g;
                let fl = lat.occ[x];
                if fl & SOLID == 0 || fl & RESERVED != 0 {
                    continue;
                }
                let air = |y: usize| lat.occ[y] & SOLID == 0;
                let mut rel = false;
                if lateral {
                    rel = (i + 1 < nx && air(x + 1)) || (i > 0 && air(x - 1)) || (k + 1 < nz && air(x + nx)) || (k > 0 && air(x - nx));
                }
                if !rel && upward && j + 1 < ny && air(x + nxz) {
                    rel = true;
                }
                if !rel && downward && j > 0 && air(x - nxz) {
                    rel = true;
                }
                if rel {
                    lat.occ[x] |= EXPOSED;
                }
            }
        }
    }
    for l in 0..4 {
        let o = IVec3::new(lat.lo.x.div_euclid(1 << l), lat.lo.y.div_euclid(1 << l), lat.lo.z.div_euclid(1 << l));
        let e = lat.lo + n;
        let h = IVec3::new((e.x + (1 << l) - 1).div_euclid(1 << l), (e.y + (1 << l) - 1).div_euclid(1 << l), (e.z + (1 << l) - 1).div_euclid(1 << l));
        sc.origin[l] = o;
        sc.dims[l] = h - o;
        let d = h - o;
        sc.levels[l].clear();
        sc.levels[l].resize((d.x * d.y * d.z) as usize, Node::default());
    }
    {
        let lv = &mut sc.levels[0];
        for (x, fl) in lat.occ.iter().enumerate() {
            let full = fl & SOLID != 0 && fl & RESERVED == 0;
            lv[x] = Node { full, rel: fl & EXPOSED != 0, res: fl & RESERVED != 0, cnt: full as u16 };
        }
    }
    for l in 1..4 {
        let d = sc.dims[l];
        let dc = sc.dims[l - 1];
        let oc = sc.origin[l - 1];
        let o = sc.origin[l];
        let (lower, upper) = sc.levels.split_at_mut(l);
        let child = &lower[l - 1];
        let node = &mut upper[0];
        for y in 0..d.y {
            for z in 0..d.z {
                for x in 0..d.x {
                    let mut a = Node { full: true, ..Default::default() };
                    for q in 0..8 {
                        let c = (o + IVec3::new(x, y, z)) * 2 + IVec3::new(q & 1, (q >> 1) & 1, q >> 2) - oc;
                        if c.x < 0 || c.y < 0 || c.z < 0 || c.x >= dc.x || c.y >= dc.y || c.z >= dc.z {
                            a.full = false;
                            continue;
                        }
                        let ch = child[((c.y * dc.z + c.z) * dc.x + c.x) as usize];
                        a.full &= ch.full;
                        a.rel |= ch.rel;
                        a.res |= ch.res;
                        a.cnt += ch.cnt;
                    }
                    node[((y * d.z + z) * d.x + x) as usize] = a;
                }
            }
        }
    }
    let d3 = sc.dims[3];
    let prev = std::mem::take(&mut sc.rough);
    let mut next: parallaxmc_engine::fast::FastMap<IVec3, bool> = parallaxmc_engine::fast::FastMap::with_capacity_and_hasher(prev.len(), Default::default());
    for y in 0..d3.y {
        for z in 0..d3.z {
            for x in 0..d3.x {
                visit(lat, view, sc, 3, sc.origin[3] + IVec3::new(x, y, z), out, &mut st, &prev, &mut next);
            }
        }
    }
    sc.rough = next;
    st
}

const LOD_HYST: f64 = 0.3;
const BLOCK_LAYERS: i32 = 3;
const WALK_PITCH: f64 = 0.225;
const SPRINT_PITCH: f64 = 0.29;
const SPRINT_PACE: f64 = 0.248;
const PACE_HYST: f64 = 0.012;

fn visit(lat: &Lattice, view: &View, sc: &Scratch, l: usize, p: IVec3, out: &mut Vec<Cube>, st: &mut Packed, prev: &parallaxmc_engine::fast::FastMap<IVec3, bool>, next: &mut parallaxmc_engine::fast::FastMap<IVec3, bool>) {
    let d = sc.dims[l];
    let q = p - sc.origin[l];
    if q.x < 0 || q.y < 0 || q.z < 0 || q.x >= d.x || q.y >= d.y || q.z >= d.z {
        return;
    }
    let node = sc.levels[l][((q.y * d.z + q.z) * d.x + q.x) as usize];
    if !node.rel {
        return;
    }
    let s = 1i32 << l;
    let c0 = p * s;
    let size = lat.cs * s as f64;
    let min = lat.cell_min(c0);
    let key = IVec3::new(c0.x * 8 + l as i32, c0.y, c0.z);
    if node.full {
        out.push(Cube { min, size, key, kind: LATTICE });
        st.lattice += 1;
        return;
    }
    if l > 0 && !node.res && node.cnt as i32 * 2 >= s * s * s {
        let dist = view.box_dist(min, min + DVec3::splat(size));
        let rough = match prev.get(&key) {
            Some(true) => dist > view.lod[l] - LOD_HYST,
            Some(false) => dist > view.lod[l] + LOD_HYST,
            None => dist > view.lod[l],
        };
        next.insert(key, rough);
        if rough {
            out.push(Cube { min, size, key, kind: ROUGH });
            st.rough += 1;
            return;
        }
    }
    if l == 0 {
        return;
    }
    for o in 0..8 {
        let c = p * 2 + IVec3::new(o & 1, (o >> 1) & 1, o >> 2);
        visit(lat, view, sc, l - 1, c, out, st, prev, next);
    }
}
