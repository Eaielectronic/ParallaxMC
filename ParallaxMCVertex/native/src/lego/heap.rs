use rapier3d::glamx::{DVec3, IVec3};

use super::frame::Frame;
use super::pack::{Cube, LATTICE, View};
use super::shape::Table;
use super::shell::Shell;

pub const MIN_BODIES: usize = 12;
pub const SMALL: u32 = 8;
pub const KEY_BODY: i32 = i32::MIN + 7;
const CS: f64 = 0.25;
const MAX_CELLS: i32 = 48;
const GAP_SIDE: usize = 2;
const GAP_UP: usize = 4;
const PLAYER_HALF: f64 = 0.3;

pub struct Member<'a> {
    pub frame: Frame,
    pub shell: &'a Shell,
}

struct Grid {
    lo: IVec3,
    n: IVec3,
    occ: Vec<u8>,
}

const SOLID: u8 = 1;
const DONE: u8 = 2;

impl Grid {
    fn idx(&self, c: IVec3) -> Option<usize> {
        let l = c - self.lo;
        if l.x < 0 || l.y < 0 || l.z < 0 || l.x >= self.n.x || l.y >= self.n.y || l.z >= self.n.z {
            return None;
        }
        Some(((l.y * self.n.z + l.z) * self.n.x + l.x) as usize)
    }

    fn exposed(&self, c: IVec3) -> bool {
        [IVec3::X, IVec3::NEG_X, IVec3::Y, IVec3::NEG_Y, IVec3::Z, IVec3::NEG_Z].iter().any(|d| self.idx(c + *d).is_some_and(|i| self.occ[i] & SOLID == 0))
    }

    fn strides(&self) -> [usize; 3] {
        [1, (self.n.x * self.n.z) as usize, self.n.x as usize]
    }

    fn offsets(&self, span: i32) -> Vec<(IVec3, usize)> {
        let [_, up, side] = self.strides();
        let mut out = Vec::with_capacity((span * span * span) as usize);
        for y in 0..span {
            for z in 0..span {
                out.extend((0..span).map(|x| (IVec3::new(x, y, z), y as usize * up + z as usize * side + x as usize)));
            }
        }
        out
    }
}

pub fn build(members: &[Member], table: &Table, view: &View, out: &mut Vec<Cube>) {
    let (slo, shi) = view.swept();
    let wlo = DVec3::new(slo.x - view.radius, view.foot.y - view.down - CS, slo.z - view.radius);
    let whi = DVec3::new(shi.x + view.radius, shi.y + view.up + CS, shi.z + view.radius);
    let mut lo = (wlo / CS).floor().as_ivec3();
    let mut hi = (whi / CS).ceil().as_ivec3();
    let foot = (view.foot / CS).floor().as_ivec3();
    for ax in 0..3 {
        while hi[ax] - lo[ax] > MAX_CELLS {
            if foot[ax] - lo[ax] > hi[ax] - foot[ax] {
                lo[ax] += 1;
            } else {
                hi[ax] -= 1;
            }
        }
    }
    let n = hi - lo;
    if n.x <= 0 || n.y <= 0 || n.z <= 0 {
        return;
    }
    let mut g = Grid { lo, n, occ: vec![0; (n.x * n.y * n.z) as usize] };
    for m in members {
        let (blo, bhi) = m.frame.world_bounds(m.shell.lo(), m.shell.hi());
        let clo = (blo / CS).floor().as_ivec3().max(lo);
        let chi = (bhi / CS).ceil().as_ivec3().min(hi);
        for y in clo.y..chi.y {
            for z in clo.z..chi.z {
                for x in clo.x..chi.x {
                    let c = IVec3::new(x, y, z);
                    let p = (c.as_dvec3() + DVec3::splat(0.5)) * CS;
                    if m.shell.solid(table, m.frame.local(p).as_vec3())
                        && let Some(i) = g.idx(c) {
                            g.occ[i] |= SOLID;
                        }
                }
            }
        }
    }
    close(&mut g, view);
    pack(&mut g, out);
}

fn keep_free(c: IVec3, view: &View) -> bool {
    let lo = c.as_dvec3() * CS;
    let hi = lo + DVec3::splat(CS);
    let f = view.foot;
    let r = PLAYER_HALF + CS;
    lo.x < f.x + r && hi.x > f.x - r && lo.z < f.z + r && hi.z > f.z - r && lo.y < f.y + view.height && hi.y > f.y - CS
}

fn close(g: &mut Grid, view: &View) {
    let mut fill: Vec<usize> = Vec::new();
    let strides = g.strides();
    for (axis, gap) in [(0usize, GAP_SIDE), (2, GAP_SIDE), (1, GAP_UP)] {
        let (a, b) = match axis {
            0 => (1, 2),
            1 => (0, 2),
            _ => (0, 1),
        };
        for i in 0..g.n[a] {
            for j in 0..g.n[b] {
                let first = i as usize * strides[a] + j as usize * strides[b];
                let at = |k: usize| first + k * strides[axis];
                let cell = |k: usize| {
                    let mut c = g.lo;
                    c[a] += i;
                    c[b] += j;
                    c[axis] += k as i32;
                    c
                };
                let mut last: Option<usize> = None;
                for k in 0..g.n[axis] as usize {
                    if g.occ[at(k)] & SOLID == 0 {
                        continue;
                    }
                    if let Some(prev) = last {
                        let run = k - prev - 1;
                        if run > 0 && run <= gap && !(prev + 1..k).any(|t| keep_free(cell(t), view)) {
                            fill.extend((prev + 1..k).map(at));
                        }
                    }
                    last = Some(k);
                }
            }
        }
    }
    for i in fill {
        g.occ[i] |= SOLID;
    }
}

fn pack(g: &mut Grid, out: &mut Vec<Cube>) {
    for (span, code) in [(4, 2), (2, 1), (1, 0)] {
        let start = |v: i32| (v + span - 1).div_euclid(span) * span;
        let lo = IVec3::new(start(g.lo.x), start(g.lo.y), start(g.lo.z));
        let cells = g.offsets(span);
        let hi = g.lo + g.n - IVec3::splat(span - 1);
        let mut y = lo.y;
        while y < hi.y {
            let mut z = lo.z;
            while z < hi.z {
                let mut x = lo.x;
                while x < hi.x {
                    let c0 = IVec3::new(x, y, z);
                    if block(g, c0, &cells) {
                        out.push(Cube { min: c0.as_dvec3() * CS, size: span as f64 * CS, key: IVec3::new(x * 4 + code, y, z), kind: LATTICE });
                    }
                    x += span;
                }
                z += span;
            }
            y += span;
        }
    }
}

fn block(g: &mut Grid, c0: IVec3, cells: &[(IVec3, usize)]) -> bool {
    let Some(first) = g.idx(c0) else {
        return false;
    };
    if cells.iter().any(|(_, i)| g.occ[first + i] & SOLID == 0) || !cells.iter().any(|(d, i)| g.occ[first + i] & DONE == 0 && g.exposed(c0 + *d)) {
        return false;
    }
    for (_, i) in cells {
        g.occ[first + i] |= DONE;
    }
    true
}
