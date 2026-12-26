use rapier3d::glamx::DVec3;

pub const WIDTH: f64 = 0.6;
pub const STAND: f64 = 1.8;
pub const CROUCH: f64 = 1.5;
pub const CRAWL: f64 = 0.6;
pub const STEP: f64 = 0.6;
pub const GRAVITY: f64 = 0.08;

fn modified(base: f64, m: f64) -> f64 {
    (1.0 - (1.0 - base) * m).clamp(0.0, 1.0)
}
const EPS: f64 = 1e-7;

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Aabb {
    pub min: DVec3,
    pub max: DVec3,
}

impl Aabb {
    pub fn cube(bottom_center: DVec3, size: f64) -> Aabb {
        let h = size * 0.5;
        Aabb { min: DVec3::new(bottom_center.x - h, bottom_center.y, bottom_center.z - h), max: DVec3::new(bottom_center.x + h, bottom_center.y + size, bottom_center.z + h) }
    }

    pub fn player(foot: DVec3, height: f64) -> Aabb {
        let h = WIDTH * 0.5;
        Aabb { min: DVec3::new(foot.x - h, foot.y, foot.z - h), max: DVec3::new(foot.x + h, foot.y + height, foot.z + h) }
    }

    pub fn moved(&self, d: DVec3) -> Aabb {
        Aabb { min: self.min + d, max: self.max + d }
    }

    pub fn deflate(&self, e: f64) -> Aabb {
        Aabb { min: self.min + DVec3::splat(e), max: self.max - DVec3::splat(e) }
    }

    pub fn intersects(&self, o: &Aabb) -> bool {
        self.min.x < o.max.x && self.max.x > o.min.x && self.min.y < o.max.y && self.max.y > o.min.y && self.min.z < o.max.z && self.max.z > o.min.z
    }

    pub fn overlap(&self, o: &Aabb) -> DVec3 {
        (self.max.min(o.max) - self.min.max(o.min)).max(DVec3::ZERO)
    }

    pub fn expand_towards(&self, d: DVec3) -> Aabb {
        let mut a = *self;
        for i in 0..3 {
            if d[i] < 0.0 {
                a.min[i] += d[i];
            } else {
                a.max[i] += d[i];
            }
        }
        a
    }
}

fn collide_axis(axis: usize, bb: &Aabb, shapes: &[Aabb], mut d: f64) -> f64 {
    if d.abs() < EPS {
        return 0.0;
    }
    let (u, v) = match axis {
        0 => (1, 2),
        1 => (0, 2),
        _ => (0, 1),
    };
    for s in shapes {
        if s.max[u] <= bb.min[u] + EPS || s.min[u] >= bb.max[u] - EPS || s.max[v] <= bb.min[v] + EPS || s.min[v] >= bb.max[v] - EPS {
            continue;
        }
        if d > 0.0 {
            if s.min[axis] >= bb.max[axis] - EPS {
                d = d.min(s.min[axis] - bb.max[axis]);
            }
        } else if s.max[axis] <= bb.min[axis] + EPS {
            d = d.max(s.max[axis] - bb.min[axis]);
        }
        if d.abs() < EPS {
            return 0.0;
        }
    }
    d
}

fn collide_with(m: DVec3, bb: Aabb, shapes: &[Aabb]) -> DVec3 {
    let mut bb = bb;
    let mut y = m.y;
    if y != 0.0 {
        y = collide_axis(1, &bb, shapes, y);
        if y != 0.0 {
            bb = bb.moved(DVec3::new(0.0, y, 0.0));
        }
    }
    let z_first = m.x.abs() < m.z.abs();
    let mut z = m.z;
    if z_first && z != 0.0 {
        z = collide_axis(2, &bb, shapes, z);
        if z != 0.0 {
            bb = bb.moved(DVec3::new(0.0, 0.0, z));
        }
    }
    let mut x = m.x;
    if x != 0.0 {
        x = collide_axis(0, &bb, shapes, x);
        if !z_first && x != 0.0 {
            bb = bb.moved(DVec3::new(x, 0.0, 0.0));
        }
    }
    if !z_first && z != 0.0 {
        z = collide_axis(2, &bb, shapes, z);
    }
    DVec3::new(x, y, z)
}

fn step_heights(base: &Aabb, shapes: &[Aabb], from: f64) -> Vec<f64> {
    let mut hs: Vec<f64> = Vec::new();
    for s in shapes {
        for y in [s.min.y, s.max.y] {
            let h = (y - base.min.y) as f32 as f64;
            if h < 0.0 || h == from as f32 as f64 || h > STEP {
                continue;
            }
            hs.push(h);
        }
    }
    hs.sort_by(|a, b| a.partial_cmp(b).unwrap());
    hs.dedup();
    hs
}

#[derive(Clone, Copy, Debug, Default)]
pub struct Input {
    pub forward: f64,
    pub strafe: f64,
    pub jump: bool,
    pub sprint: bool,
}

#[derive(Clone, Copy, Debug, Default)]
pub struct Moved {
    pub forced_pose: bool,
    pub horizontal_hit: bool,
    pub vertical_hit: bool,
    pub stepped: f64,
}

#[derive(Clone, Debug)]
pub struct Client {
    pub pos: DVec3,
    pub vel: DVec3,
    pub on_ground: bool,
    pub yaw: f64,
    pub gravity: f64,
    pub friction_mod: f64,
    pub air_mod: f64,
    pub height: f64,
    pub jump_delay: u32,
    pub ground: Option<f64>,
}

impl Client {
    pub fn new(pos: DVec3) -> Client {
        Client { pos, vel: DVec3::ZERO, on_ground: false, yaw: 0.0, gravity: GRAVITY, friction_mod: 1.0, air_mod: 1.0, height: STAND, jump_delay: 0, ground: None }
    }

    pub fn aabb(&self) -> Aabb {
        Aabb::player(self.pos, self.height)
    }

    fn world(&self, shapes: &[Aabb], area: &Aabb) -> Vec<Aabb> {
        let mut out: Vec<Aabb> = shapes.iter().filter(|s| s.intersects(area)).copied().collect();
        if let Some(g) = self.ground {
            out.push(Aabb { min: DVec3::new(area.min.x - 1.0, g - 1.0, area.min.z - 1.0), max: DVec3::new(area.max.x + 1.0, g, area.max.z + 1.0) });
        }
        out
    }

    fn collide(&self, m: DVec3, shapes: &[Aabb]) -> (DVec3, f64) {
        let bb = self.aabb();
        let area = bb.expand_towards(m).expand_towards(DVec3::new(0.0, STEP, 0.0)).expand_towards(DVec3::new(0.0, -STEP, 0.0));
        let reach = bb.expand_towards(m);
        let ents: Vec<Aabb> = shapes.iter().filter(|s| s.intersects(&reach)).copied().collect();
        let list = self.world(&ents, &Aabb { min: area.min - DVec3::splat(0.5), max: area.max + DVec3::splat(0.5) });
        let v = if m.length_squared() == 0.0 { m } else { collide_with(m, bb, &list) };
        let xc = m.x != v.x;
        let yc = m.y != v.y;
        let zc = m.z != v.z;
        let ground_after = yc && m.y < 0.0;
        if (ground_after || self.on_ground) && (xc || zc) {
            let base = if ground_after { bb.moved(DVec3::new(0.0, v.y, 0.0)) } else { bb };
            let mut sb = base.expand_towards(DVec3::new(m.x, STEP, m.z));
            if !ground_after {
                sb = sb.expand_towards(DVec3::new(0.0, -1e-5, 0.0));
            }
            let near: Vec<Aabb> = list.iter().filter(|s| s.intersects(&sb)).copied().collect();
            if std::env::var_os("LEGO_MC").is_some() {
                println!("    heurt m {:?} v {:?} sol {} hauteurs {:?}", m, v, self.on_ground, step_heights(&base, &near, v.y));
                for b in near.iter() {
                    println!("      boîte y {:.4}..{:.4} x {:.3}..{:.3} z {:.3}..{:.3}", b.min.y - bb.min.y, b.max.y - bb.min.y, b.min.x - bb.min.x, b.max.x - bb.min.x, b.min.z - bb.min.z, b.max.z - bb.min.z);
                }
            }
            for h in step_heights(&base, &near, v.y) {
                let c = collide_with(DVec3::new(m.x, h, m.z), base, &near);
                if c.x * c.x + c.z * c.z > v.x * v.x + v.z * v.z {
                    let d = bb.min.y - base.min.y;
                    return (c - DVec3::new(0.0, d, 0.0), h);
                }
            }
        }
        (v, 0.0)
    }

    pub fn fits(&self, shapes: &[Aabb], height: f64) -> bool {
        let bb = Aabb::player(self.pos, height).deflate(1e-7);
        !shapes.iter().any(|s| s.intersects(&bb))
    }

    pub fn tick(&mut self, input: &Input, shapes: &[Aabb]) -> Moved {
        let mut info = Moved::default();
        if self.jump_delay > 0 {
            self.jump_delay -= 1;
        }
        if self.vel.x * self.vel.x + self.vel.z * self.vel.z < 9.0e-6 {
            self.vel.x = 0.0;
            self.vel.z = 0.0;
        }
        if self.vel.y.abs() < 0.003 {
            self.vel.y = 0.0;
        }
        if input.jump && self.on_ground && self.jump_delay == 0 {
            self.vel.y = self.vel.y.max(0.42);
            if input.sprint {
                let r = self.yaw.to_radians();
                self.vel.x -= r.sin() * 0.2;
                self.vel.z += r.cos() * 0.2;
            }
            self.jump_delay = 10;
        }
        let fwd = input.forward * 0.98;
        let side = input.strafe * 0.98;
        let friction = if self.on_ground { modified(0.6, self.friction_mod) } else { 1.0 };
        let base = if input.sprint { 0.13 } else { 0.1 };
        let speed = if !self.on_ground { 0.02 } else if friction > 0.6 { base * (0.216_000_02 / (friction * friction * friction)) } else { base };
        let len2 = fwd * fwd + side * side;
        if len2 >= 1e-7 {
            let mut x = side;
            let mut z = fwd;
            let l = len2.sqrt();
            if l > 1.0 {
                x /= l;
                z /= l;
            }
            x *= speed;
            z *= speed;
            let r = self.yaw.to_radians();
            let (s, c) = (r.sin(), r.cos());
            self.vel.x += x * c - z * s;
            self.vel.z += z * c + x * s;
        }
        let m = self.vel;
        let (v, stepped) = self.collide(m, shapes);
        info.stepped = stepped;
        self.pos += v;
        let xc = (m.x - v.x).abs() > 1e-5;
        let zc = (m.z - v.z).abs() > 1e-5;
        let yc = m.y != v.y;
        info.horizontal_hit = xc || zc;
        info.vertical_hit = yc;
        self.on_ground = yc && m.y < 0.0;
        if xc {
            self.vel.x = 0.0;
        }
        if zc {
            self.vel.z = 0.0;
        }
        if yc {
            self.vel.y = 0.0;
        }
        let f = friction * modified(0.91, self.air_mod);
        self.vel.y = (self.vel.y - self.gravity) * modified(0.98, self.air_mod);
        self.vel.x *= f;
        self.vel.z *= f;
        if self.fits(shapes, STAND) {
            self.height = STAND;
        } else if self.fits(shapes, CRAWL) {
            info.forced_pose = true;
            self.height = if self.fits(shapes, CROUCH) { CROUCH } else { CRAWL };
        }
        info
    }
}
