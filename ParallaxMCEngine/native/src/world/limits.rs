use super::*;

const CORE: f32 = 0.35;
const YIELD: f32 = 0.15;
const SINK: f64 = 0.15;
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

struct Halt {
    place: Place,
    blocked: [bool; 3],
    jammed: bool,
}

struct Bulk {
    id: i32,
    lo: DVec3,
    hi: DVec3,
    mass: f32,
}

impl Bulk {
    fn meets(&self, o: &Bulk) -> bool {
        (self.lo + SINK).cmplt(o.hi).all() && (o.lo + SINK).cmplt(self.hi).all()
    }

    fn stretch(&mut self, by: DVec3) {
        self.lo = self.lo.min(self.lo + by);
        self.hi = self.hi.max(self.hi + by);
    }
}

struct Course {
    place: Place,
    lin: Vec3,
    ang: Vec3,
    against: Vec<i32>,
}

impl Course {
    fn stop(&mut self, by: i32, place: Place, halt: &Halt, axes: Quat, carried: Vec3, spin: Vec3) {
        let mut slip = axes.inverse() * (self.lin - carried);
        for k in 0..3 {
            if halt.blocked[k] {
                slip[k] = 0.0;
            }
        }
        self.lin = axes * slip + carried;
        if halt.jammed {
            self.ang = spin;
        }
        self.place = place;
        self.against.push(by);
    }
}

struct Wall<'a> {
    body: &'a Body,
    from: Place,
    to: Place,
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

fn seen_from(base: Place, p: Place) -> Place {
    let back = base.1.inverse();
    ((back.as_dquat() * (p.0 - base.0)), (back * p.1).normalize())
}

fn turned(a: Quat, b: Quat, radius: f32) -> f64 {
    2.0 * (a.dot(b).abs().min(1.0) as f64).acos() * radius as f64
}

fn sunk(at: DVec3, reach: f64, cell: DVec3, (low, high): (f64, f64)) -> f64 {
    reach - at.clamp(cell + DVec3::Y * low, cell + DVec3::new(1.0, high, 1.0)).distance(at)
}

fn cells(at: DVec3, reach: f64) -> impl Iterator<Item = IVec3> {
    let (lo, hi) = ((at - reach).floor().as_ivec3(), (at + reach).floor().as_ivec3());
    (lo.y..=hi.y).flat_map(move |y| (lo.z..=hi.z).flat_map(move |z| (lo.x..=hi.x).map(move |x| IVec3::new(x, y, z))))
}

fn free_until(depth: &impl Fn(DVec3, f64) -> f64, cores: &[Watched], from: Place, to: Place) -> f64 {
    let fits = |t: f64| {
        let place = between(from, to, t);
        cores.iter().all(|c| depth(placed(place, c.at), c.reach) <= c.level)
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

fn halted<'a>(depth: &impl Fn(DVec3, f64) -> f64, cores: impl Iterator<Item = &'a Core>, from: Place, to: Place) -> Option<Halt> {
    let cores: Vec<&Core> = cores.collect();
    let calm = |c: &&Core| {
        let end = placed(to, c.at);
        placed(from, c.at).distance_squared(end) <= STRIDE * STRIDE && depth(end, c.reach) <= SLACK
    };
    if cores.iter().all(calm) {
        return None;
    }
    let cores: Vec<Watched> = cores.into_iter().filter_map(|c| {
        let level = depth(placed(from, c.at), c.reach);
        (level < c.reach).then_some(Watched { at: c.at, reach: c.reach, level: level.max(SLACK) })
    }).collect();
    if free_until(depth, &cores, from, to) >= 1.0 {
        return None;
    }
    let turns = free_until(depth, &cores, from, (from.0, to.1)) >= 1.0;
    let mut place = (from.0, if turns { to.1 } else { from.1 });
    let mut blocked = [false; 3];
    for (k, axis) in [(1, DVec3::Y), (0, DVec3::X), (2, DVec3::Z)] {
        let next = (place.0 + axis * (to.0 - from.0)[k], place.1);
        let t = free_until(depth, &cores, place, next);
        blocked[k] = t < 1.0;
        place = between(place, next, t);
    }
    Some(Halt { place, blocked, jammed: !turns })
}

impl Wall<'_> {
    fn depth(&self, at: DVec3, reach: f64) -> f64 {
        let at = at + self.body.proto.com.as_dvec3();
        cells(at, reach).filter(|c| self.body.grid.get(*c) & SOLID != 0).map(|c| sunk(at, reach, c.as_dvec3(), (0.0, 1.0))).fold(0.0, f64::max)
    }

    fn still(&self) -> bool {
        self.from == self.to
    }

    fn halts(&self, b: &Body, from: Place, to: Place) -> Option<Halt> {
        let (from, to) = (seen_from(self.from, from), seen_from(self.to, to));
        let com = self.body.proto.com;
        let (lo, hi) = ((self.body.grid.min.as_vec3() - com).as_dvec3(), (self.body.grid.max_corner().as_vec3() - com).as_dvec3());
        let near = b.proto.cores.iter().filter(|c| {
            let (p, q) = (placed(from, c.at), placed(to, c.at));
            p.min(q).cmplt(hi + c.reach).all() && p.max(q).cmpgt(lo - c.reach).all()
        });
        halted(&|at, reach| self.depth(at, reach), near, from, to)
    }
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

    fn terrain_depth(&self, at: DVec3, reach: f64) -> f64 {
        let mut held: Option<(IVec3, Option<&Section>)> = None;
        let mut deepest = 0.0f64;
        for c in cells(at, reach) {
            let key = c >> 4;
            let section = match held {
                Some((k, s)) if k == key => s,
                _ => held.insert((key, self.sections.get(&key))).1,
            };
            if let Some(part) = section.and_then(|s| filled(s.class(c.x & 15, c.y & 15, c.z & 15))) {
                deepest = deepest.max(sunk(at, reach, c.as_dvec3(), part));
            }
        }
        deepest
    }

    fn ground_halts(&self, b: &Body, walls: &[Wall], from: Place, to: Place) -> Option<Halt> {
        let depth = |at: DVec3, reach: f64| {
            walls.iter().map(|w| w.depth(seen_from(w.to, (at, Quat::IDENTITY)).0, reach)).fold(self.terrain_depth(at, reach), f64::max)
        };
        halted(&depth, b.proto.cores.iter(), from, to)
    }

    fn bulk(&self, b: &Body) -> Bulk {
        let aabb = self.lanes[b.lane].colliders[b.collider].compute_aabb();
        let rb = &self.lanes[b.lane].bodies[b.handle];
        let now = self.body_world_pose(b);
        let turn = turned(b.prev_rot, now.1, b.radius);
        let mass = if rb.is_dynamic() { rb.mass() } else { f32::MAX };
        let mut bulk = Bulk { id: b.id, lo: self.to_world(aabb.mins) - turn, hi: self.to_world(aabb.maxs) + turn, mass };
        bulk.stretch(b.prev_pos - now.0);
        bulk
    }

    pub(super) fn linked(&self) -> HashSet<(i32, i32)> {
        self.joints.values().flat_map(|j| [(j.a, j.b), (j.b, j.a)]).collect()
    }

    fn passable(&self) -> HashSet<(i32, i32)> {
        self.joints.values().filter(|j| j.kind != JOINT_ROPE).flat_map(|j| [(j.a, j.b), (j.b, j.a)]).collect()
    }

    fn solid(&self, b: &Body) -> bool {
        self.lanes[b.lane].bodies[b.handle].is_enabled() && crate::blocks::Blocks::of(&*b.proto.shape.0).is_some()
    }

    pub(super) fn open_way(&self, b: &Body, leaving: &Body, linked: &HashSet<(i32, i32)>, step: DVec3) -> bool {
        let from = self.body_world_pose(b);
        let to = (from.0 + step, from.1);
        let mass = self.lanes[b.lane].bodies[b.handle].mass();
        let (lo, hi) = self.world_aabb(b, 0.0);
        let (lo, hi) = (lo.min(lo + step), hi.max(hi + step));
        let walls: Vec<Wall> = self.live.iter().map(|id| &self.bodies[id]).filter(|o| o.id != b.id && o.id != leaving.id && o.lane == b.lane && self.solid(o)).filter(|o| {
            let rb = &self.lanes[o.lane].bodies[o.handle];
            let (a, c) = self.world_aabb(o, 0.0);
            (!rb.is_dynamic() || rb.mass() > mass) && a.cmplt(hi).all() && c.cmpgt(lo).all() && !linked.contains(&(b.id, o.id))
        }).map(|body| {
            let at = self.body_world_pose(body);
            Wall { body, from: at, to: at }
        }).collect();
        self.ground_halts(b, &walls, from, to).is_none()
    }

    pub(super) fn stop_at_solids(&mut self, lane: usize) {
        let here = self.live.iter().map(|id| &self.bodies[id]).filter(|b| b.lane == lane && self.lanes[lane].bodies[b.handle].is_enabled());
        let mut bulks: Vec<Bulk> = here.map(|b| self.bulk(b)).collect();
        bulks.sort_unstable_by(|a, b| b.mass.total_cmp(&a.mass).then(a.id.cmp(&b.id)));
        let passable = self.passable();
        for k in 0..bulks.len() {
            let (heavier, rest) = bulks.split_at_mut(k);
            let b = &self.bodies[&rest[0].id];
            let rb = &self.lanes[lane].bodies[b.handle];
            if !rb.is_dynamic() || rb.is_sleeping() {
                continue;
            }
            let Some(end) = self.course(b, &mut rest[0], heavier, &passable) else { continue };
            if crate::diag::on() {
                crate::diag::line(format!("STOP {} id={} vers=({:.3},{:.3},{:.3}) contre={:?}", self.tick, b.id, end.place.0.x, end.place.0.y, end.place.0.z, end.against));
            }
            let (handle, pose) = (b.handle, Pose::from_parts(self.to_local(end.place.0), end.place.1));
            let rb = &mut self.lanes[lane].bodies[handle];
            rb.set_position(pose, true);
            rb.set_linvel(end.lin, true);
            rb.set_angvel(end.ang, true);
        }
    }

    fn course(&self, b: &Body, bulk: &mut Bulk, heavier: &[Bulk], passable: &HashSet<(i32, i32)>) -> Option<Course> {
        let rb = &self.lanes[b.lane].bodies[b.handle];
        let (from, now) = ((b.prev_pos, b.prev_rot), self.body_world_pose(b));
        let mut end = Course { place: now, lin: rb.linvel(), ang: rb.angvel(), against: Vec::new() };
        let mut walls = self.walls(b, bulk, heavier, passable);
        for w in walls.iter().rev().filter(|w| !w.still()) {
            self.yield_to(b, w, from, &mut end);
        }
        if !end.against.is_empty() {
            bulk.stretch(end.place.0 - now.0);
            bulk.stretch(DVec3::splat(turned(now.1, end.place.1, b.radius)));
            bulk.stretch(DVec3::splat(-turned(now.1, end.place.1, b.radius)));
            walls = self.walls(b, bulk, heavier, passable);
        }
        walls.retain(Wall::still);
        for w in &walls {
            self.yield_to(b, w, from, &mut end);
        }
        let rooted = self.terrain_in(bulk.lo + SINK, bulk.hi - SINK);
        let clear = end.against.is_empty() && (!rooted || self.ground_halts(b, &[], from, end.place).is_none());
        if !clear && let Some(halt) = self.ground_halts(b, &walls, from, end.place) {
            end.stop(-1, halt.place, &halt, Quat::IDENTITY, Vec3::ZERO, Vec3::ZERO);
        }
        (!end.against.is_empty()).then_some(end)
    }

    fn walls(&self, b: &Body, bulk: &Bulk, heavier: &[Bulk], passable: &HashSet<(i32, i32)>) -> Vec<Wall<'_>> {
        let met = heavier.iter().filter(|o| bulk.meets(o)).map(|o| &self.bodies[&o.id]);
        met.filter(|o| self.solid(o) && !passable.contains(&(b.id, o.id))).map(|body| Wall { body, from: (body.prev_pos, body.prev_rot), to: self.body_world_pose(body) }).collect()
    }

    fn yield_to(&self, b: &Body, w: &Wall, from: Place, end: &mut Course) {
        let Some(halt) = w.halts(b, from, end.place) else { return };
        let hull = &self.lanes[w.body.lane].bodies[w.body.handle];
        let place = (w.to.0 + w.to.1.as_dquat() * halt.place.0, (w.to.1 * halt.place.1).normalize());
        let carried = hull.linvel() + hull.angvel().cross((place.0 - w.to.0).as_vec3());
        end.stop(w.body.id, place, &halt, w.to.1, carried, hull.angvel());
    }
}
