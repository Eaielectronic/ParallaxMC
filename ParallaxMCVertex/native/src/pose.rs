use parallaxmc_engine::fast::FastMap;

use crate::prelude::*;

pub const DRIFT: f64 = 0.01;
const STILL: f64 = 5e-4;
const CALM: u32 = 10;

#[derive(Clone, Copy, Debug)]
struct Held {
    origin: DVec3,
    rot: Quat,
    was: (DVec3, Quat),
    last: (DVec3, Quat),
    moving: bool,
    calm: u32,
}

#[derive(Default)]
pub struct Poses {
    held: FastMap<i32, Held>,
}

fn gap(a: (DVec3, Quat), b: (DVec3, Quat), com: Vec3, radius: f32) -> f64 {
    let shift = (a.0 + (a.1 * com).as_dvec3() - b.0 - (b.1 * com).as_dvec3()).length();
    let turn = (a.1 * b.1.inverse()).normalize();
    shift + 2.0 * turn.xyz().length() as f64 * (radius as f64)
}

impl Poses {
    pub fn advance(&mut self, world: &World) {
        self.held.retain(|id, _| world.bodies.contains_key(id));
        for id in world.live.iter() {
            let b = &world.bodies[id];
            if b.tier != 0 {
                self.held.remove(id);
                continue;
            }
            let (p, rot) = world.body_world_pose(b);
            let real = (p - (rot * b.proto.com).as_dvec3(), rot);
            let h = self.held.entry(*id).or_insert(Held { origin: real.0, rot, was: real, last: real, moving: false, calm: 0 });
            h.was = (h.origin, h.rot);
            h.calm = if gap(real, h.last, b.proto.com, b.radius) < STILL { h.calm + 1 } else { 0 };
            h.last = real;
            if h.moving && h.calm >= CALM {
                h.moving = false;
            }
            if !h.moving && gap(real, h.was, b.proto.com, b.radius) > DRIFT {
                h.moving = h.calm < CALM;
                (h.origin, h.rot) = real;
            } else if h.moving {
                (h.origin, h.rot) = real;
            }
        }
    }

    fn of(&self, world: &World, b: &Body, pick: impl Fn(&Held) -> (DVec3, Quat)) -> (DVec3, Quat) {
        match self.held.get(&b.id) {
            Some(h) => {
                let (origin, rot) = pick(h);
                (origin + (rot * b.proto.com).as_dvec3(), rot)
            }
            None => world.body_world_pose(b),
        }
    }

    pub fn now(&self, world: &World, b: &Body) -> (DVec3, Quat) {
        self.of(world, b, |h| (h.origin, h.rot))
    }

    pub fn was(&self, world: &World, b: &Body) -> (DVec3, Quat) {
        self.of(world, b, |h| h.was)
    }

    pub fn frame(&self, world: &World, id: i32) -> Option<crate::lego::Frame> {
        let b = world.bodies.get(&id)?;
        let (p, q) = self.now(world, b);
        Some(crate::lego::Frame::new(p, q, b.proto.com))
    }

    pub fn shown(&self, world: &World, b: &Body, late: bool) -> crate::lego::Frame {
        let (p, q) = if late { self.was(world, b) } else { self.now(world, b) };
        crate::lego::Frame::new(p, q, b.proto.com)
    }

    pub fn moving(&self, b: &Body) -> bool {
        self.held.get(&b.id).is_none_or(|h| h.was != (h.origin, h.rot))
    }
}
