pub mod far;
pub mod frame;
pub mod guard;
pub mod heap;
pub mod lattice;
pub mod pack;
pub mod player;
pub mod pads;
mod probe;
mod ramp;
pub mod ride;
pub mod shape;
pub mod shell;
pub mod tread;

#[cfg(test)]
mod sim;

use rapier3d::glamx::{DVec3, IVec3};

pub use frame::Frame;
pub use lattice::{Lattice, Memory, Sampled};
pub use pack::{Cube, Packed, Scratch, View};
pub use shape::{Part, Table};
pub use shell::Shell;

pub const CELL: f64 = 0.25;
pub const REANCHOR: f64 = 3.0;
pub const MAX_CELLS: i32 = 48;
pub const SNAP: f64 = 8.0;
pub const HOLD: f64 = 0.003;
pub const PIVOT: f64 = 0.5;
pub static WALL_FROM: std::sync::atomic::AtomicI32 = std::sync::atomic::AtomicI32::new(60);

#[derive(Clone, Copy, Default, Debug)]
pub struct Stats {
    pub sampled: Sampled,
    pub packed: Packed,
    pub cells: u32,
    pub micros: u32,
    pub sample_us: u32,
    pub far: u32,
}

#[derive(Clone, Default)]
pub struct Lego {
    anchor: Option<DVec3>,
    shown: Option<DVec3>,
    pivot: Option<DVec3>,
    memory: Memory,
    lattice: Lattice,
    scratch: Scratch,
    base: IVec3,
    pub far: far::Far,
    pub used: u32,
    sticky: tread::Sticky,
}

impl Lego {
    pub fn anchor(&self) -> Option<DVec3> {
        self.anchor
    }

    pub fn lattice(&self) -> &Lattice {
        &self.lattice
    }

    pub fn forget(&mut self) {
        self.anchor = None;
        self.shown = None;
        self.pivot = None;
        self.memory = Memory::default();
        self.sticky.clear();
    }

    pub fn build(&mut self, shell: &Shell, table: &Table, frame: &Frame, view: &View, out: &mut Vec<Cube>) -> Stats {
        let t0 = parallaxmc_engine::diag::on().then(std::time::Instant::now);
        let mut st = Stats::default();
        let pivot = match self.pivot {
            Some(p) if p.distance(view.foot) <= PIVOT => p,
            _ => view.foot,
        };
        self.pivot = Some(pivot);
        let square = frame.squared(pivot);
        let frame = &square;
        let lf = frame.local(view.foot);
        let fresh = match self.anchor {
            Some(a) => a.distance(lf) > REANCHOR,
            None => true,
        };
        if fresh {
            match self.anchor {
                Some(a) => {
                    let old = frame.world(a);
                    let k = ((frame.world(lf.round()) - old) / (CELL * SNAP)).round() * SNAP;
                    self.anchor = Some(frame.local(old + k * CELL));
                    if let Some(s) = self.shown.as_mut() {
                        *s += k * CELL;
                    }
                    self.memory.lo -= k.as_ivec3();
                    self.base += k.as_ivec3();
                }
                None => {
                    self.anchor = Some(lf.round());
                    self.shown = None;
                    self.memory = Memory::default();
                    self.base = IVec3::ZERO;
                }
            }
        }
        let reuse = self.memory.same(frame, shell.stamp);
        let exact = frame.world(self.anchor.unwrap());
        let org = match self.shown {
            Some(s) if (exact - s).abs().max_element() < HOLD => s,
            _ => exact,
        };
        self.shown = Some(org);
        let (slo, shi) = frame.world_bounds(shell.lo(), shell.hi());
        let (vlo, vhi) = view.swept();
        let lo = DVec3::new(vlo.x - view.radius, view.foot.y - view.down - CELL, vlo.z - view.radius).max(slo - DVec3::splat(CELL));
        let hi = DVec3::new(vhi.x + view.radius, vhi.y + view.up + CELL, vhi.z + view.radius).min(shi + DVec3::splat(CELL));
        if lo.x >= hi.x || lo.y >= hi.y || lo.z >= hi.z {
            self.lattice.reset(org, CELL, IVec3::ZERO, IVec3::ZERO);
            st.far = self.far.build(shell, table, frame, view, None, out);
            st.micros = t0.map_or(0, |t| t.elapsed().as_micros() as u32);
            return st;
        }
        let a = lattice::ALIGN;
        let down = |v: f64| (((v / CELL).floor() as i32).div_euclid(a)) * a;
        let up = |v: f64| ((((v / CELL).ceil() as i32) + a - 1).div_euclid(a)) * a;
        let mut clo = IVec3::new(down(lo.x - org.x), down(lo.y - org.y), down(lo.z - org.z));
        let mut chi = IVec3::new(up(hi.x - org.x), up(hi.y - org.y), up(hi.z - org.z));
        let foot_c = ((view.foot - org) / CELL).floor().as_ivec3();
        for ax in 0..3 {
            while chi[ax] - clo[ax] > MAX_CELLS {
                if foot_c[ax] - clo[ax] > chi[ax] - foot_c[ax] {
                    clo[ax] += a;
                } else {
                    chi[ax] -= a;
                }
            }
        }
        let n = chi - clo;
        self.lattice.reset(org, CELL, clo, n);
        st.cells = (n.x * n.y * n.z) as u32;
        let prev = if self.memory.solid.is_empty() || self.memory.stamp != shell.stamp { None } else { Some(&self.memory) };
        let ts = parallaxmc_engine::diag::on().then(std::time::Instant::now);
        st.sampled = self.lattice.sample(shell, table, frame, prev, reuse, view.foot.y + WALL_FROM.load(std::sync::atomic::Ordering::Relaxed) as f64 / 100.0);
        st.sample_us = ts.map_or(0, |t| t.elapsed().as_micros() as u32);
        let first = out.len();
        st.packed = pack::pack(&mut self.lattice, shell, table, frame, view, &mut self.scratch, out);
        let b = self.base;
        for c in out[first..].iter_mut() {
            c.key += IVec3::new(b.x * 8, b.y, b.z);
        }
        tread::flatten(&mut out[first..], view, &mut self.sticky);
        if view.pad {
            let first = out.len();
            pads::pads(shell, table, frame, view, out);
            for c in out[first..].iter_mut() {
                c.key += IVec3::new(b.x * 8, b.y, b.z);
            }
        }
        let core = (org + clo.as_dvec3() * CELL, org + chi.as_dvec3() * CELL);
        st.far = self.far.build(shell, table, frame, view, Some(core), out);
        self.memory.keep(&self.lattice, frame, shell.stamp);
        st.micros = t0.map_or(0, |t| t.elapsed().as_micros() as u32);
        st
    }
}
