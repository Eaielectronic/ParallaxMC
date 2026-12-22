use crate::contact::{self, Pill, Solid};
use crate::prelude::*;

const NEAR: f64 = 3.0;
const FAR: f64 = 8.0;
const INSET: f64 = 0.2;
const LOW: f64 = 0.2;
const SIDE_MOVING: f64 = 0.1;
const LOW_MOVING: f64 = 0.4;
const SKIN: f64 = 1e-3;
const OUT: f64 = 2.5;

#[derive(Clone, Debug, Default)]
pub struct Keeper {
    spots: Vec<(i32, DVec3)>,
    pub waiting: Option<(i32, DVec3)>,
    pub setback: Option<DVec3>,
}

fn free_path(near: &[Solid], body: Pill, from: DVec3, to: DVec3) -> bool {
    let d = to - from;
    if contact::first(near, body, from, d).is_none() {
        return true;
    }
    let up = DVec3::new(0.0, d.y.max(0.0), 0.0);
    let flat = DVec3::new(d.x, 0.0, d.z);
    let down = DVec3::new(0.0, d.y.min(0.0), 0.0);
    contact::first(near, body, from, up).is_none() && contact::first(near, body, from + up, flat).is_none() && contact::first(near, body, from + up + flat, down).is_none()
}

fn nearest_clear(near: &[Solid], body: Pill, foot: DVec3, terrain: &impl Fn(DVec3) -> bool) -> Option<DVec3> {
    [DVec3::Y, DVec3::X, DVec3::NEG_X, DVec3::Z, DVec3::NEG_Z]
        .into_iter()
        .filter_map(|dir| contact::clear_along(near, body, foot, dir, OUT))
        .filter(|p| !terrain(*p))
        .min_by(|a, b| a.distance(foot).total_cmp(&b.distance(foot)))
}

impl Vertex {
    fn solid_of<'a>(&'a self, b: &Body, pose: (DVec3, Quat)) -> Solid<'a> {
        Solid { shell: &self.shells[&b.id], table: &self.shapes, frame: crate::lego::Frame::new(pose.0, pose.1, b.proto.com) }
    }

    pub(crate) fn course(&self, world: &World, foot: DVec3, height: f64, path: DVec3) -> DVec3 {
        let near: Vec<Solid> = world
            .order
            .iter()
            .map(|id| &world.bodies[id])
            .filter(|b| b.tier == 0 && self.shells.contains_key(&b.id))
            .map(|b| (b, self.poses.now(world, b)))
            .filter(|(b, pose)| foot.distance(pose.0) < b.radius as f64 + path.length() + NEAR)
            .map(|(b, pose)| self.solid_of(b, pose))
            .collect();
        let end = contact::slide(&near, Pill::player(height, INSET, crate::lego::player::STEP), foot, path).0 - foot;
        DVec3::new(end.x, 0.0, end.z)
    }

    pub(crate) fn keep_players(&mut self, world: &mut World) {
        let pids: Vec<i32> = self.players.keys().copied().collect();
        for pid in pids {
            let (spots, setback) = {
                let p = &self.players[&pid];
                if p.keeper.waiting.is_some() {
                    continue;
                }
                if p.flags & (PF_SEATED | PF_GHOST) != 0 || p.arrive > 0 || !self.cfg.guard {
                    (Vec::new(), None)
                } else {
                    self.keep(world, p)
                }
            };
            let p = self.players.get_mut(&pid).unwrap();
            if let Some(at) = setback {
                let body = if p.carrier != -1 { p.carrier } else { spots.first().map_or(-1, |s: &(i32, DVec3)| s.0) };
                p.keeper.waiting = Some((body, spots.iter().find(|s| s.0 == body).map_or(at, |s| s.1)));
                if parallaxmc_engine::diag::on() {
                    parallaxmc_engine::diag::line(format!("REMIS {} p={} de=({:.3},{:.3},{:.3}) vers=({:.3},{:.3},{:.3}) structure={} lag={}", world.tick, pid, p.pos.x, p.pos.y, p.pos.z, at.x, at.y, at.z, body, p.lag));
                }
            }
            p.keeper.setback = setback;
            p.keeper.spots = spots;
        }
    }

    fn keep(&self, world: &World, p: &Player) -> (Vec<(i32, DVec3)>, Option<DVec3>) {
        let pos = p.pos + p.ahead(false);
        let height = if p.flags & PF_SNEAK != 0 { 1.5 } else { 1.8 };
        let mut ids: Vec<i32> = Vec::new();
        let mut near: Vec<Solid> = Vec::new();
        let mut speed = 0.0f64;
        for id in world.order.iter() {
            let b = &world.bodies[id];
            let pose = self.poses.now(world, b);
            if b.tier != 0 || pos.distance(pose.0) > b.radius as f64 + NEAR {
                continue;
            }
            speed = speed.max(world.lanes[b.lane].bodies[b.handle].velocity_at_point(world.to_local(pos)).length() as f64 * 0.05);
            ids.push(*id);
            near.push(self.solid_of(b, pose));
        }
        let spots_at = |w: DVec3| ids.iter().zip(&near).map(|(id, s)| (*id, s.frame.local(w))).collect::<Vec<_>>();
        let late = speed * (p.lag + 2) as f64;
        let core = Pill::player(height, INSET + late.min(SIDE_MOVING), LOW + late.min(LOW_MOVING));
        let starts: Vec<Option<DVec3>> = ids.iter().zip(&near).map(|(id, s)| p.keeper.spots.iter().find(|v| v.0 == *id).map(|v| s.frame.world(v.1)).filter(|w| w.distance(pos) < FAR)).collect();
        let crossed = starts.iter().zip(&near).position(|(from, s)| from.is_some_and(|f| !free_path(std::slice::from_ref(s), core, f, pos)));
        if crossed.is_none() && !contact::overlaps(&near, core, pos) {
            return (spots_at(pos), None);
        }
        let terrain = |f: DVec3| [0.3, 1.0, height - 0.1].iter().any(|h| world.class_at(f + DVec3::new(0.0, *h, 0.0)) == terrain::SOLID);
        let full = Pill::player(height, -SKIN, -SKIN);
        let own = ids.iter().position(|id| *id == p.carrier);
        let start = crossed.or(own).and_then(|k| starts[k]).or_else(|| starts.iter().flatten().next().copied());
        let target = match start {
            Some(from) if !contact::overlaps(&near, core, from) => {
                let (end, walls) = contact::slide(&near, core, from, pos - from);
                if !contact::overlaps(&near, full, end) {
                    Some(end)
                } else {
                    walls.into_iter().filter_map(|n| contact::clear_along(&near, full, end, n, 1.0)).min_by(|a, b| a.distance(end).total_cmp(&b.distance(end))).or(Some(from))
                }
                .filter(|t| !terrain(*t))
                .or(Some(from))
            }
            Some(from) => nearest_clear(&near, full, from, &terrain),
            None => nearest_clear(&near, full, pos, &terrain),
        };
        match target {
            Some(t) => (spots_at(t), Some(t)),
            None => (Vec::new(), None),
        }
    }
}
