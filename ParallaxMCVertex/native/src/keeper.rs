use crate::contact::{self, Pill, Solid};
use crate::ground;
use crate::prelude::*;

const NEAR: f64 = 3.0;
const FAR: f64 = 8.0;
const INSET: f64 = 0.2;
const LOW: f64 = 0.2;
const SIDE_MOVING: f64 = 0.1;
const LOW_MOVING: f64 = 0.4;
const SKIN: f64 = 1e-3;
const OUT: f64 = 2.5;
const NUDGE: f64 = 1.0;
const SOLE: f64 = 0.02;

#[derive(Clone, Debug, Default)]
pub struct Keeper {
    spots: Vec<(i32, DVec3)>,
    pub waiting: Option<(i32, DVec3)>,
    pub setback: Option<DVec3>,
}

pub(crate) fn free_path(near: &[Solid], body: Pill, from: DVec3, to: DVec3) -> bool {
    let d = to - from;
    if contact::first(near, body, from, d).is_none() {
        return true;
    }
    let up = DVec3::new(0.0, d.y.max(0.0), 0.0);
    let flat = DVec3::new(d.x, 0.0, d.z);
    let down = DVec3::new(0.0, d.y.min(0.0), 0.0);
    contact::first(near, body, from, up).is_none() && contact::first(near, body, from + up, flat).is_none() && contact::first(near, body, from + up + flat, down).is_none()
}

fn stand(near: &[Solid], height: f64, foot: DVec3) -> Option<DVec3> {
    contact::clear_along(near, Pill::player(height, -SKIN, -SKIN), foot, DVec3::Y, 2.0 * SOLE)
}

fn clear_side(near: &[Solid], height: f64, foot: DVec3, dir: DVec3, reach: f64) -> Option<DVec3> {
    let low = if dir == DVec3::Y { -SKIN } else { SOLE };
    contact::clear_along(near, Pill::player(height, -SKIN, low), foot, dir, reach).and_then(|p| stand(near, height, p))
}

fn nearest_clear(near: &[Solid], height: f64, foot: DVec3, reach: f64, settle: &impl Fn(DVec3) -> Option<DVec3>) -> Option<DVec3> {
    [DVec3::Y, DVec3::X, DVec3::NEG_X, DVec3::Z, DVec3::NEG_Z]
        .into_iter()
        .filter_map(|dir| clear_side(near, height, foot, dir, reach))
        .filter_map(settle)
        .min_by(|a, b| a.distance(foot).total_cmp(&b.distance(foot)))
}

impl Vertex {
    pub(crate) fn course(&self, world: &World, foot: DVec3, height: f64, path: DVec3) -> DVec3 {
        let (_, near) = self.nearby(world, foot, path.length() + NEAR);
        let end = contact::slide(&near, Pill::player(height, INSET, crate::lego::player::STEP), foot, path).0 - foot;
        DVec3::new(end.x, 0.0, end.z)
    }

    pub(crate) fn side_kept(&self, p: &Player, id: i32, solid: &Solid, at: DVec3, reach: f64) -> Option<DVec3> {
        let core = Pill::player(p.height(), INSET, LOW);
        let spot = p.keeper.spots.iter().find(|v| v.0 == id)?.1;
        Some(solid.frame.world(spot)).filter(|w| w.distance(at) < reach && !solid.overlaps(core, *w))
    }

    pub(crate) fn note_seat(&mut self, world: &World, pid: i32) {
        let Some(p) = self.players.get(&pid).filter(|p| p.flags & PF_SEATED != 0) else { return };
        let spots = if p.flags & PF_GHOST == 0 { self.spots(world, p.pos) } else { Vec::new() };
        self.players.get_mut(&pid).unwrap().keeper = Keeper { spots, ..Keeper::default() };
    }

    fn spots(&self, world: &World, at: DVec3) -> Vec<(i32, DVec3)> {
        let (bodies, near) = self.nearby(world, at, NEAR);
        bodies.iter().zip(&near).map(|(b, s)| (b.id, s.frame.local(at))).collect()
    }

    pub(crate) fn keep_players(&mut self, world: &mut World) {
        let pids: Vec<i32> = self.players.keys().copied().collect();
        for pid in pids {
            let (spots, setback) = {
                let p = &self.players[&pid];
                if p.keeper.waiting.is_some() || p.flags & PF_SEATED != 0 {
                    continue;
                }
                if p.flags & PF_GHOST != 0 || p.arrive > 0 || !self.cfg.guard {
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
            if let Some(at) = setback {
                p.set_down(at);
            }
            p.keeper.setback = setback;
            p.keeper.spots = spots;
        }
    }

    fn keep(&self, world: &World, p: &Player) -> (Vec<(i32, DVec3)>, Option<DVec3>) {
        let pos = p.pos + p.ahead(false) + p.pushed();
        let height = p.height();
        let (bodies, near) = self.nearby(world, pos, NEAR);
        let ids: Vec<i32> = bodies.iter().map(|b| b.id).collect();
        let speed = bodies.iter().map(|b| self.speed_at(world, b, pos).length() as f64 * 0.05).fold(0.0, f64::max);
        let spots_at = |w: DVec3| ids.iter().zip(&near).map(|(id, s)| (*id, s.frame.local(w))).collect::<Vec<_>>();
        let late = speed * (p.lag + 2) as f64;
        let core = Pill::player(height, INSET + late.min(SIDE_MOVING), LOW + late.min(LOW_MOVING));
        let starts: Vec<Option<DVec3>> = ids.iter().zip(&near).map(|(id, s)| p.keeper.spots.iter().find(|v| v.0 == *id).map(|v| s.frame.world(v.1)).filter(|w| w.distance(pos) < FAR)).collect();
        let crossed = starts.iter().zip(&near).position(|(from, s)| from.is_some_and(|f| !free_path(std::slice::from_ref(s), core, f, pos)));
        if crossed.is_none() && !contact::overlaps(&near, core, pos) {
            return (spots_at(pos), None);
        }
        let settle = |t: DVec3| {
            ground::lift(world, height, p.pos, t, crate::lego::player::STEP)
                .filter(|up| *up == t || !contact::overlaps(&near, Pill::player(height, SKIN, SKIN), *up))
                .filter(|up| ground::reachable(world, height, p.pos, *up))
        };
        let own = ids.iter().position(|id| *id == p.carrier);
        let start = crossed.or(own).and_then(|k| starts[k]).or_else(|| starts.iter().flatten().next().copied());
        let beside = |from: DVec3| {
            if contact::overlaps(&near, core, from) {
                return nearest_clear(&near, height, from, OUT, &settle);
            }
            let (end, walls) = contact::slide(&near, core, from, pos - from);
            stand(&near, height, end)
                .or_else(|| walls.into_iter().filter_map(|n| clear_side(&near, height, end, n, NUDGE)).min_by(|a, b| a.distance(end).total_cmp(&b.distance(end))))
                .and_then(settle)
                .or_else(|| nearest_clear(&near, height, from, NUDGE, &settle))
                .or_else(|| settle(from))
        };
        let target = start.and_then(beside).or_else(|| nearest_clear(&near, height, pos, OUT, &settle));
        match target {
            Some(t) => (spots_at(t), Some(t)),
            None => (Vec::new(), None),
        }
    }
}
