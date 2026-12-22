use rapier3d::glamx::{DVec3, IVec3};

use crate::lego::{Frame, Shell, Table};

const TOUCH: f64 = 1e-9;
const FLAT: f64 = 1e-12;

#[derive(Clone, Copy, Debug)]
pub struct Pill {
    pub side: f64,
    pub low: f64,
    pub high: f64,
}

impl Pill {
    pub fn player(height: f64, inset: f64, low: f64) -> Pill {
        Pill { side: 0.3 - inset, low, high: height - inset }
    }

    fn half(&self) -> DVec3 {
        DVec3::new(self.side, (self.high - self.low) * 0.5, self.side)
    }

    fn mid(&self, foot: DVec3) -> DVec3 {
        foot + DVec3::new(0.0, (self.high + self.low) * 0.5, 0.0)
    }
}

#[derive(Clone, Copy, Debug)]
pub struct Hit {
    pub enter: f64,
    pub exit: f64,
    pub normal: DVec3,
}

#[derive(Clone, Copy)]
pub struct Solid<'a> {
    pub shell: &'a Shell,
    pub table: &'a Table,
    pub frame: Frame,
}

impl Solid<'_> {
    fn each(&self, lo: DVec3, hi: DVec3, mut f: impl FnMut(DVec3, DVec3)) {
        let floor = self.shell.min;
        let ceil = self.shell.min + self.shell.size - IVec3::ONE;
        let a = (lo.floor().as_ivec3() - IVec3::new(0, self.shell.tall as i32, 0)).max(floor);
        let b = hi.floor().as_ivec3().min(ceil);
        for y in a.y..=b.y {
            for z in a.z..=b.z {
                for x in a.x..=b.x {
                    let c = IVec3::new(x, y, z);
                    let id = self.shell.id(c);
                    if id == crate::lego::shape::EMPTY {
                        continue;
                    }
                    for p in self.table.get(id).parts.iter() {
                        let (pl, ph) = (c.as_dvec3() + p.lo.as_dvec3(), c.as_dvec3() + p.hi.as_dvec3());
                        if pl.cmplt(hi).all() && ph.cmpgt(lo).all() {
                            f((pl + ph) * 0.5, (ph - pl) * 0.5);
                        }
                    }
                }
            }
        }
    }

    pub fn scan(&self, body: Pill, foot: DVec3, travel: DVec3, mut f: impl FnMut(Hit)) {
        let half = body.half();
        let c = self.frame.local(body.mid(foot));
        let v = self.frame.local_dir(travel);
        let r = self.frame.local_half(half);
        let m = self.frame.to_local;
        let arms = [m.x_axis * half.x, m.y_axis * half.y, m.z_axis * half.z];
        let mut axes: Vec<DVec3> = vec![DVec3::X, DVec3::Y, DVec3::Z, m.x_axis, m.y_axis, m.z_axis];
        for a in [DVec3::X, DVec3::Y, DVec3::Z] {
            for b in [m.x_axis, m.y_axis, m.z_axis] {
                let n = a.cross(b);
                if n.length_squared() > 1e-6 {
                    axes.push(n.normalize());
                }
            }
        }
        let spans: Vec<(DVec3, f64, f64)> = axes.into_iter().map(|n| (n, arms.iter().map(|a| a.dot(n).abs()).sum(), v.dot(n))).collect();
        self.each(c.min(c + v) - r, c.max(c + v) + r, |pc, ph| {
            let gap = pc - c;
            let mut enter = f64::MIN;
            let mut exit = f64::MAX;
            let mut normal = DVec3::ZERO;
            for (n, own, speed) in spans.iter() {
                let reach = own + n.abs().dot(ph) - TOUCH;
                let d = gap.dot(*n);
                if speed.abs() < FLAT {
                    if d.abs() >= reach {
                        return;
                    }
                    continue;
                }
                let (a, b) = ((d - reach * speed.signum()) / speed, (d + reach * speed.signum()) / speed);
                if a > enter {
                    enter = a;
                    normal = *n * -speed.signum();
                }
                exit = exit.min(b);
                if enter >= exit {
                    return;
                }
            }
            if enter < 1.0 && exit > 0.0 {
                f(Hit { enter, exit, normal: self.frame.to_world * normal });
            }
        });
    }

    pub fn overlaps(&self, body: Pill, foot: DVec3) -> bool {
        let mut any = false;
        self.scan(body, foot, DVec3::ZERO, |_| any = true);
        any
    }
}

pub fn overlaps(world: &[Solid], body: Pill, foot: DVec3) -> bool {
    world.iter().any(|s| s.overlaps(body, foot))
}

pub fn first(world: &[Solid], body: Pill, foot: DVec3, travel: DVec3) -> Option<Hit> {
    let mut best: Option<Hit> = None;
    for s in world {
        s.scan(body, foot, travel, |h| {
            if h.enter >= 0.0 && best.is_none_or(|b| h.enter < b.enter) {
                best = Some(h);
            }
        });
    }
    best
}

pub fn slide(world: &[Solid], body: Pill, foot: DVec3, travel: DVec3) -> (DVec3, Vec<DVec3>) {
    let mut walls = Vec::new();
    let mut at = foot;
    let mut left = travel;
    for _ in 0..4 {
        if left.length_squared() < 1e-12 {
            break;
        }
        let Some(h) = first(world, body, at, left) else {
            at += left;
            break;
        };
        let step = (h.enter - 1e-4 / left.length()).max(0.0);
        at += left * step;
        left *= 1.0 - step;
        left -= h.normal * left.dot(h.normal).min(0.0);
        walls.push(h.normal);
    }
    (at, walls)
}

pub fn clear_along(world: &[Solid], body: Pill, foot: DVec3, dir: DVec3, reach: f64) -> Option<DVec3> {
    let travel = dir * reach;
    let mut spans: Vec<(f64, f64)> = Vec::new();
    for s in world {
        s.scan(body, foot, travel, |h| spans.push((h.enter, h.exit)));
    }
    spans.sort_by(|a, b| a.0.total_cmp(&b.0));
    let mut t = 0.0f64;
    for (enter, exit) in spans {
        if enter > t {
            break;
        }
        t = t.max(exit + 1e-6);
    }
    (t < 1.0).then(|| foot + travel * t)
}

#[cfg(test)]
mod tests {
    use super::*;
    use rapier3d::glamx::Quat;

    fn wall(rot: Quat) -> (Shell, Table, Frame) {
        let size = IVec3::new(1, 4, 5);
        let mut shell = Shell { min: IVec3::ZERO, size, cells: vec![crate::lego::shape::FULL; 20], tall: false, stamp: 1 };
        shell.cells[0] = crate::lego::shape::FULL;
        (shell, Table::new(), Frame::new(DVec3::ZERO, rot, rapier3d::glamx::Vec3::ZERO))
    }

    fn body() -> Pill {
        Pill::player(1.8, 0.0, 0.0)
    }

    #[test]
    fn contact_au_bon_endroit() {
        let (shell, table, frame) = wall(Quat::IDENTITY);
        let w = [Solid { shell: &shell, table: &table, frame }];
        let h = first(&w, body(), DVec3::new(-2.0, 1.0, 2.5), DVec3::new(5.0, 0.0, 0.0)).expect("contact");
        assert!((h.enter - 1.7 / 5.0).abs() < 1e-6 && h.normal.distance(DVec3::NEG_X) < 1e-9, "{h:?}");
        assert!(!overlaps(&w, body(), DVec3::new(-0.3, 1.0, 2.5)));
        assert!(overlaps(&w, body(), DVec3::new(-0.299, 1.0, 2.5)));
    }

    #[test]
    fn jamais_de_traversee_meme_tourne() {
        for deg in [0.0f32, 7.0, 30.0, 45.0, 61.0] {
            for tilt in [0.0f32, 10.0, -20.0] {
                let rot = Quat::from_rotation_y(deg.to_radians()) * Quat::from_rotation_x(tilt.to_radians());
                let (shell, table, frame) = wall(rot);
                let w = [Solid { shell: &shell, table: &table, frame }];
                let from = frame.world(DVec3::new(-1.5, 2.0, 2.5)) - DVec3::new(0.0, 0.9, 0.0);
                let to = frame.world(DVec3::new(2.5, 2.0, 2.5)) - DVec3::new(0.0, 0.9, 0.0);
                let (end, _) = slide(&w, body(), from, to - from);
                assert!(!overlaps(&w, body(), end), "{deg} {tilt} {end:?}");
                assert!(frame.local(end + DVec3::new(0.0, 0.9, 0.0)).x < 0.0, "{deg} {tilt}");
            }
        }
    }

    #[test]
    fn sort_du_sol_par_le_haut() {
        let (shell, table, frame) = wall(Quat::IDENTITY);
        let w = [Solid { shell: &shell, table: &table, frame }];
        let out = clear_along(&w, body(), DVec3::new(0.5, 3.4, 2.5), DVec3::Y, 2.0).expect("sortie");
        assert!((out.y - 4.0).abs() < 1e-4, "{out:?}");
    }
}
