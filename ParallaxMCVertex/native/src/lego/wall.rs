use rapier3d::glamx::{DVec3, IVec3};

use super::lattice::{FILL, Lattice, RESERVED, SOFT, SOLID};
use super::pack::{Cube, View, WALL, top_of, STEEP_TAG as TAG};
use super::probe::Probe;

const OUT: f64 = 0.5;
const DEEP: f64 = 1.5;
const LEVEL: f64 = 0.02;
pub const JUMP: f64 = 1.3;
const FLUSH: f64 = 0.004;
const HALF: f64 = 0.3;
const SLAB: usize = 6;
const DEEP_IN: f64 = 0.25;

fn over_floor(lat: &mut Lattice, probe: &Probe, foot: DVec3) -> bool {
    let layer = (lat.n.x * lat.n.z) as usize;
    let cell = |p: DVec3| ((p - lat.org) / lat.cs).floor().as_ivec3() - lat.lo;
    let (a, b) = (cell(foot - DVec3::new(HALF, 0.0, HALF)), cell(foot + DVec3::new(HALF, 0.0, HALF)));
    for k in a.z.max(0)..=b.z.min(lat.n.z - 1) {
        for i in a.x.max(0)..=b.x.min(lat.n.x - 1) {
            let surface = (0..=a.y.min(lat.n.y - 2)).rev().map(|j| (j, j as usize * layer + (k * lat.n.x + i) as usize)).find(|(_, x)| lat.occ[*x] & SOLID != 0 && lat.occ[*x + layer] & SOLID == 0);
            let Some((j, x)) = surface else { continue };
            let at = lat.cell_min(lat.lo + IVec3::new(i, j, k));
            if top_of(lat, probe, x, at.x, at.y, at.z).is_some_and(|(_, steep)| !steep) {
                return true;
            }
        }
    }
    false
}

pub(super) fn raise(lat: &mut Lattice, probe: &Probe, view: &View) {
    let n = lat.n;
    let foot = view.foot;
    let layer = (n.x * n.z) as usize;
    let open = usize::MAX;
    let floor = over_floor(lat, probe, foot);
    let mut crest = vec![open; lat.occ.len()];
    let mut fills: Vec<(usize, usize)> = Vec::new();
    for j in (0..n.y - 1).rev() {
        for k in 0..n.z {
            for i in 0..n.x {
                let x = j as usize * layer + (k * n.x + i) as usize;
                if lat.occ[x] & SOLID == 0 {
                    continue;
                }
                if lat.occ[x + layer] & SOLID != 0 {
                    crest[x] = crest[x + layer];
                    continue;
                }
                crest[x] = x;
                let at = lat.cell_min(lat.lo + IVec3::new(i, j, k));
                let Some((top, true)) = top_of(lat, probe, x, at.x, at.y, at.z) else { continue };
                for (a, b) in [(i + 1, k), (i - 1, k), (i, k + 1), (i, k - 1)] {
                    if a < 0 || b < 0 || a >= n.x || b >= n.z {
                        continue;
                    }
                    let y = (j + 1) as usize * layer + (b * n.x + a) as usize;
                    if lat.occ[y] & SOLID != 0 {
                        crest[x] = if crest[y] / layer > crest[x] / layer { crest[y] } else { crest[x] };
                    }
                }
                let to = crest[x];
                let peak = if to == open { f64::INFINITY } else { at.y + (to / layer) as f64 * lat.cs - j as f64 * lat.cs + Some(lat.tops[to] as f64).filter(|t| t.is_finite() && *t < TAG as f64).unwrap_or(lat.cs) };
                let inside = (at.x + lat.cs * 0.5 - foot.x).abs() < DEEP_IN && (at.z + lat.cs * 0.5 - foot.z).abs() < DEEP_IN;
                if to != x && peak > view.ground + LEVEL && (floor || top > foot.y + LEVEL) && !inside {
                    fills.push((x, to));
                }
            }
        }
    }
    for (from, to) in fills {
        let mut x = from + layer;
        while x < lat.occ.len() && x / layer <= to / layer && lat.occ[x] & SOLID == 0 {
            lat.occ[x] = SOLID | FILL;
            x += layer;
        }
        if to != open && (x - layer) / layer == to / layer {
            lat.tops[x - layer] = lat.tops[to];
        }
    }
}

fn face_rows(lat: &Lattice, column: usize, beside: usize, row: i32) -> (i32, i32) {
    let layer = (lat.n.x * lat.n.z) as usize;
    let solid = |j: i32, g: usize| j < lat.n.y && lat.occ[j as usize * layer + g] & SOLID != 0;
    let mut bottom = row;
    while bottom > 0 && solid(bottom - 1, column) && !solid(bottom, beside) {
        bottom -= 1;
    }
    (bottom, if solid(row, beside) && solid(row + 1, column) { row + 2 } else { row + 1 })
}

struct Side {
    axis: usize,
    sign: f64,
    face: f64,
    across: f64,
    beside: usize,
    corner: bool,
}

fn front(lat: &Lattice, probe: &Probe, side: &Side, column: usize, row: i32) -> Option<f64> {
    let layer = (lat.n.x * lat.n.z) as usize;
    let y = lat.cell_min(lat.lo).y;
    let solid = |j: i32, g: usize| j < lat.n.y && lat.occ[j as usize * layer + g] & SOLID != 0;
    let (bottom, top) = face_rows(lat, column, side.beside, row);
    (bottom..top)
        .filter(|j| lat.occ[*j as usize * layer + column] & (SOLID | FILL) == SOLID)
        .filter_map(|j| {
            let (y0, y1) = (y + j as f64 * lat.cs, y + (j + 1) as f64 * lat.cs);
            let floor = if !solid(j, side.beside) {
                y0
            } else if solid(j + 1, side.beside) {
                return None;
            } else {
                y0 + Some(lat.tops[j as usize * layer + side.beside] as f64).filter(|t| t.is_finite()).unwrap_or(lat.cs)
            };
            (y1 - floor > LEVEL).then(|| probe.side(side.axis, side.sign, side.face, side.across, side.across + lat.cs, floor, y1, lat.cs * OUT, lat.cs * DEEP, side.corner)).flatten()
        })
        .max_by(|a, b| (a * side.sign).total_cmp(&(b * side.sign)))
}

fn thickness(lat: &Lattice, x: usize) -> usize {
    let layer = (lat.n.x * lat.n.z) as usize;
    let solid = |y: &usize| lat.occ[*y] & SOLID != 0;
    let above = (x..lat.occ.len()).step_by(layer).take(SLAB + 1).take_while(solid).count();
    let below = (0..x / layer).rev().map(|j| j * layer + x % layer).take(SLAB + 1).take_while(solid).count();
    above + below
}

pub(super) struct Inset {
    pub shift: DVec3,
    sx: f64,
    sz: f64,
}

pub(super) fn inset(lat: &Lattice, probe: &Probe, foot: DVec3, i: i32, j: i32, k: i32) -> Option<Inset> {
    let (n, cs) = (lat.n, lat.cs);
    let nx = n.x as usize;
    let nxz = (n.x * n.z) as usize;
    let g = (k * n.x + i) as usize;
    let x = j as usize * nxz + g;
    let m0 = lat.cell_min(lat.lo + IVec3::new(i, 0, k));
    let dx = foot.x - (m0.x + cs * 0.5);
    let dz = foot.z - (m0.z + cs * 0.5);
    let air = |y: usize| lat.occ[y] & SOLID == 0 || (lat.occ[y] & (RESERVED | SOFT) == RESERVED && lat.occ.get(y + nxz).is_some_and(|o| o & SOLID == 0));
    let sx = if dx > cs * 0.5 && (i + 1) < n.x && air(x + 1) { 1.0 } else if dx < -cs * 0.5 && i > 0 && air(x - 1) { -1.0 } else { 0.0 };
    let sz = if dz > cs * 0.5 && (k + 1) < n.z && air(x + nx) { 1.0 } else if dz < -cs * 0.5 && k > 0 && air(x - nx) { -1.0 } else { 0.0 };
    if sx == 0.0 && sz == 0.0 {
        return None;
    }
    let corner = sx != 0.0 && sz != 0.0 && thickness(lat, x) <= SLAB;
    let mut shift = DVec3::ZERO;
    if sx != 0.0 {
        let face = if sx > 0.0 { m0.x + cs } else { m0.x };
        let side = Side { axis: 0, sign: sx, face, across: m0.z, beside: (g as i64 + sx as i64) as usize, corner };
        shift.x = front(lat, probe, &side, g, j).map_or(0.0, |f| f - face);
    }
    if sz != 0.0 {
        let face = if sz > 0.0 { m0.z + cs } else { m0.z };
        let side = Side { axis: 2, sign: sz, face, across: m0.x + shift.x, beside: (g as i64 + sz as i64 * nx as i64) as usize, corner };
        shift.z = front(lat, probe, &side, g, j).map_or(0.0, |f| f - face);
    }
    (shift.x.abs() >= FLUSH || shift.z.abs() >= FLUSH).then_some(Inset { shift, sx, sz })
}

pub(super) fn emit(lat: &mut Lattice, probe: &Probe, view: &View, wanted: impl Fn(usize) -> bool, out: &mut Vec<Cube>) {
    let (n, cs, foot) = (lat.n, lat.cs, view.foot);
    let nx = n.x as usize;
    let nxz = (n.x * n.z) as usize;
    let y_org = lat.cell_min(lat.lo).y;
    for k in 0..n.z {
        for i in 0..n.x {
            let g = (k * n.x + i) as usize;
            if !wanted(g) {
                continue;
            }
            let m0 = lat.cell_min(lat.lo + IVec3::new(i, 0, k));
            for j in 0..n.y {
                let y0 = y_org + j as f64 * cs;
                let x = j as usize * nxz + g;
                let fl = lat.occ[x];
                if fl & SOLID == 0 || fl & RESERVED != 0 {
                    continue;
                }
                let Some(Inset { shift, sx, sz }) = inset(lat, probe, foot, i, j, k) else { continue };
                lat.occ[x] |= RESERVED | SOFT;
                for (back, sign, step, room) in [(shift.x, sx, 1i64, if sx > 0.0 { i > 0 } else { i + 1 < n.x }), (shift.z, sz, nx as i64, if sz > 0.0 { k > 0 } else { k + 1 < n.z })] {
                    if sign == 0.0 || -back * sign <= cs || !room {
                        continue;
                    }
                    let y = (x as i64 - sign as i64 * step) as usize;
                    if lat.occ[y] & SOLID != 0 {
                        lat.occ[y] |= RESERVED | SOFT;
                    }
                }
                out.push(Cube { min: DVec3::new(m0.x, y0, m0.z) + shift, size: cs, key: IVec3::new((lat.lo.x + i) * 8 + 5, 1000 + lat.lo.y + j, lat.lo.z + k), kind: WALL });
            }
        }
    }
}
