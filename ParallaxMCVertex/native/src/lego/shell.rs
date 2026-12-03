use rapier3d::glamx::{IVec3, Vec3};

use super::shape::{self, Table};
use parallaxmc_engine::body::{self, Grid, ffloor};

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Class {
    Empty,
    Full,
    Mixed,
    Partial,
}

#[derive(Clone, Default)]
pub struct Shell {
    pub min: IVec3,
    pub size: IVec3,
    pub cells: Vec<u16>,
    pub tall: bool,
    pub stamp: u64,
}

impl Shell {
    pub fn from_grid(g: &Grid) -> Shell {
        let size = g.size + IVec3::Y;
        let mut s = Shell { min: g.min, size, cells: vec![shape::EMPTY; (size.x * size.y * size.z) as usize], tall: false, stamp: super::lattice::stamp() };
        for y in 0..g.size.y {
            for z in 0..g.size.z {
                for x in 0..g.size.x {
                    let v = g.min + IVec3::new(x, y, z);
                    let c = g.get(v);
                    if c & body::SOLID == 0 {
                        continue;
                    }
                    let id = if c & body::THIN != 0 {
                        shape::THIN + ((c >> 4) & 3) as u16
                    } else if c & body::STAIR != 0 {
                        shape::STAIR + ((c >> 4) & 3) as u16
                    } else if c & body::HALF != 0 {
                        shape::HALF
                    } else {
                        shape::FULL
                    };
                    let i = s.idx(v).unwrap();
                    s.cells[i] = id;
                }
            }
        }
        s
    }

    pub fn set(&mut self, table: &Table, v: IVec3, id: u16) {
        if let Some(i) = self.idx(v) {
            self.cells[i] = id;
            self.stamp = super::lattice::stamp();
            if table.get(id).tall {
                self.tall = true;
            }
        }
    }

    #[inline(always)]
    pub fn idx(&self, v: IVec3) -> Option<usize> {
        let l = v - self.min;
        if l.x < 0 || l.y < 0 || l.z < 0 || l.x >= self.size.x || l.y >= self.size.y || l.z >= self.size.z {
            return None;
        }
        Some(((l.y * self.size.z + l.z) * self.size.x + l.x) as usize)
    }

    #[inline(always)]
    pub fn id(&self, v: IVec3) -> u16 {
        match self.idx(v) {
            Some(i) => self.cells[i],
            None => shape::EMPTY,
        }
    }

    pub fn lo(&self) -> Vec3 {
        self.min.as_vec3()
    }

    pub fn hi(&self) -> Vec3 {
        (self.min + self.size).as_vec3()
    }

    #[inline]
    pub fn solid(&self, t: &Table, p: Vec3) -> bool {
        self.inside(t, p, false)
    }

    #[inline]
    pub fn inside(&self, t: &Table, p: Vec3, fat: bool) -> bool {
        let c = IVec3::new(ffloor(p.x), ffloor(p.y), ffloor(p.z));
        let id = self.id(c);
        if id == shape::FULL {
            return true;
        }
        let f = p - c.as_vec3();
        if id != shape::EMPTY && t.get(id).holds(f, fat) {
            return true;
        }
        if self.tall && f.y < 0.5 {
            let below = self.id(c - IVec3::Y);
            if below >= shape::CUSTOM {
                let s = t.get(below);
                if s.tall && s.holds(f + Vec3::Y, fat) {
                    return true;
                }
            }
        }
        false
    }

    pub fn classify(&self, lo: Vec3, hi: Vec3) -> Class {
        let low = ffloor(lo.y);
        let a = IVec3::new(ffloor(lo.x), low - self.tall as i32, ffloor(lo.z));
        let b = IVec3::new(ffloor(hi.x), ffloor(hi.y), ffloor(hi.z));
        let mut full = IVec3::new(a.x, low, a.z).cmpge(self.min).all() && b.cmplt(self.min + self.size).all();
        let a = a.max(self.min);
        let b = b.min(self.min + self.size - IVec3::ONE);
        if a.x > b.x || a.y > b.y || a.z > b.z {
            return Class::Empty;
        }
        let mut any = false;
        let mut partial = false;
        for y in a.y..=b.y {
            for z in a.z..=b.z {
                let row = ((y - self.min.y) * self.size.z + (z - self.min.z)) * self.size.x - self.min.x;
                for x in a.x..=b.x {
                    let id = self.cells[(row + x) as usize];
                    any |= id != shape::EMPTY;
                    partial |= id >= shape::HALF;
                    if y >= low && id != shape::FULL {
                        full = false;
                    }
                }
            }
        }
        if full {
            Class::Full
        } else if partial {
            Class::Partial
        } else if any {
            Class::Mixed
        } else {
            Class::Empty
        }
    }
}
