use super::*;

const CORE: f32 = 0.35;
const YIELD: f32 = 0.15;
const SLACK: f64 = 1e-3;
const STRIDE: f64 = 0.25;
const HALVINGS: u32 = 7;

type Place = (DVec3, Quat);

pub struct Core {
    at: Vec3,
    reach: f64,
}

struct Watched {
    at: Vec3,
    reach: f64,
    level: f64,
}

pub fn cores(grid: &Grid, shape: &SharedShape, offset: &Pose, com: Vec3) -> Vec<Core> {
    let whole = crate::blocks::Blocks::of(&*shape.0).is_some();
    let mut out = Vec::new();
    for y in 0..grid.size.y {
        for z in 0..grid.size.z {
            for x in 0..grid.size.x {
                let cell = grid.min + IVec3::new(x, y, z);
                if grid.get(cell) & (SOLID | EXPOSED) != SOLID | EXPOSED {
                    continue;
                }
                let at = cell.as_vec3() + Vec3::splat(0.5);
                let reach = if whole {
                    CORE
                } else {
                    let p = offset.inverse() * at;
                    if !shape.contains_local_point(p) {
                        continue;
                    }
                    (shape.project_local_point(p, false).point.distance(p) - YIELD).min(CORE)
                };
                if reach > 0.0 {
                    out.push(Core { at: at - com, reach: reach as f64 });
                }
            }
        }
    }
    out
}

fn filled(class: u8) -> Option<(f64, f64)> {
    match class {
        terrain::SOLID => Some((0.0, 1.0)),
        terrain::SLAB_LOW => Some((0.0, 0.5)),
        terrain::SLAB_HIGH => Some((0.5, 1.0)),
        _ => None,
    }
}

fn placed((at, rot): Place, p: Vec3) -> DVec3 {
    at + (rot * p).as_dvec3()
}

fn between(a: Place, b: Place, t: f64) -> Place {
    (a.0.lerp(b.0, t), if a.1 == b.1 { a.1 } else { a.1.slerp(b.1, t as f32) })
}

impl World {
    fn terrain_in(&self, lo: DVec3, hi: DVec3) -> bool {
        let (lo, hi) = (lo.floor().as_ivec3(), hi.floor().as_ivec3());
        for sy in lo.y >> 4..=hi.y >> 4 {
            for sz in lo.z >> 4..=hi.z >> 4 {
                for sx in lo.x >> 4..=hi.x >> 4 {
                    let key = IVec3::new(sx, sy, sz);
                    let Some(s) = self.sections.get(&key) else { continue };
                    if s.classes.is_none() && filled(s.uniform).is_none() {
                        continue;
                    }
                    let (a, b) = ((lo - key * 16).max(IVec3::ZERO), (hi - key * 16).min(IVec3::splat(15)));
                    if (a.y..=b.y).any(|y| (a.z..=b.z).any(|z| (a.x..=b.x).any(|x| filled(s.class(x, y, z)).is_some()))) {
                        return true;
                    }
                }
            }
        }
        false
    }

    fn intrusion(&self, at: DVec3, reach: f64) -> f64 {
        let (lo, hi) = ((at - reach).floor().as_ivec3(), (at + reach).floor().as_ivec3());
        let mut deepest = 0.0f64;
        for y in lo.y..=hi.y {
            for z in lo.z..=hi.z {
                for x in lo.x..=hi.x {
                    let cell = IVec3::new(x, y, z).as_dvec3();
                    if let Some((low, high)) = filled(self.class_at(cell + 0.5)) {
                        let near = at.clamp(cell + DVec3::Y * low, cell + DVec3::new(1.0, high, 1.0));
                        deepest = deepest.max(reach - near.distance(at));
                    }
                }
            }
        }
        deepest
    }

    fn watched(&self, b: &Body, from: Place) -> Vec<Watched> {
        b.proto.cores.iter().filter_map(|c| {
            let level = self.intrusion(placed(from, c.at), c.reach);
            (level < c.reach).then_some(Watched { at: c.at, reach: c.reach, level: level.max(SLACK) })
        }).collect()
    }

    fn free_until(&self, cores: &[Watched], from: Place, to: Place) -> f64 {
        let fits = |t: f64| {
            let place = between(from, to, t);
            cores.iter().all(|c| self.intrusion(placed(place, c.at), c.reach) <= c.level)
        };
        let longest = cores.iter().map(|c| placed(from, c.at).distance(placed(to, c.at))).fold(0.0, f64::max);
        let steps = (longest / STRIDE).ceil().max(1.0);
        let mut good = 0.0;
        for k in 1..=steps as u32 {
            let mut bad = k as f64 / steps;
            if fits(bad) {
                good = bad;
                continue;
            }
            for _ in 0..HALVINGS {
                let mid = (good + bad) * 0.5;
                if fits(mid) {
                    good = mid;
                } else {
                    bad = mid;
                }
            }
            return good;
        }
        1.0
    }

    pub(super) fn open_way(&self, b: &Body, from: Place, step: DVec3) -> bool {
        self.free_until(&self.watched(b, from), from, (from.0 + step, from.1)) >= 1.0
    }

    fn stopped(&self, b: &Body, from: Place, to: Place) -> Option<(Place, [bool; 3], bool)> {
        let aabb = self.lanes[b.lane].colliders[b.collider].compute_aabb();
        let turn = 2.0 * (from.1.dot(to.1).abs().min(1.0) as f64).acos() * b.radius as f64;
        let (lo, hi) = (self.to_world(aabb.mins) + YIELD as f64 - turn, self.to_world(aabb.maxs) - YIELD as f64 + turn);
        let back = from.0 - to.0;
        if !self.terrain_in(lo.min(lo + back), hi.max(hi + back)) {
            return None;
        }
        let cores = self.watched(b, from);
        if self.free_until(&cores, from, to) >= 1.0 {
            return None;
        }
        let turned = self.free_until(&cores, from, (from.0, to.1)) >= 1.0;
        let mut at = (from.0, if turned { to.1 } else { from.1 });
        let mut blocked = [false; 3];
        for (k, axis) in [(1, DVec3::Y), (0, DVec3::X), (2, DVec3::Z)] {
            let next = (at.0 + axis * (to.0 - from.0)[k], at.1);
            let t = self.free_until(&cores, at, next);
            blocked[k] = t < 1.0;
            at = between(at, next, t);
        }
        Some((at, blocked, !turned))
    }

    pub(super) fn stop_at_terrain(&mut self, lane: usize) {
        for i in 0..self.live.len() {
            let b = &self.bodies[&self.live[i]];
            let rb = &self.lanes[b.lane].bodies[b.handle];
            if b.lane != lane || !rb.is_dynamic() || !rb.is_enabled() || rb.is_sleeping() {
                continue;
            }
            let Some((at, blocked, jammed)) = self.stopped(b, (b.prev_pos, b.prev_rot), self.body_world_pose(b)) else { continue };
            if crate::diag::on() {
                crate::diag::line(format!("STOP {} id={} vers=({:.3},{:.3},{:.3}) axes={:?} rotation={}", self.tick, b.id, at.0.x, at.0.y, at.0.z, blocked, jammed));
            }
            let (handle, pose) = (b.handle, Pose::from_parts(self.to_local(at.0), at.1));
            let rb = &mut self.lanes[lane].bodies[handle];
            let mut speed = rb.linvel();
            for k in 0..3 {
                if blocked[k] {
                    speed[k] = 0.0;
                }
            }
            rb.set_position(pose, true);
            rb.set_linvel(speed, true);
            if jammed {
                rb.set_angvel(Vec3::ZERO, true);
            }
        }
    }
}
