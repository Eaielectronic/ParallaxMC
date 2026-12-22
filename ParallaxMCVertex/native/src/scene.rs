use crate::contact::{self, Pill, Solid};
use crate::prelude::*;

const POINT: f64 = 1e-4;
const HEAD_ROOM: f64 = 0.9;
const FEET_SIDE: f64 = 0.03;
const FEET_UP: f64 = 0.15;
const FEET_DOWN: f64 = 0.36;
const CORE_SIDE: f64 = 0.25;
const CORE_LOW: f64 = 0.6;
const CORE_HIGH: f64 = 1.2;

impl Vertex {
    pub(crate) fn solid_of<'a>(&'a self, world: &World, b: &Body) -> Solid<'a> {
        let (at, rot) = self.poses.now(world, b);
        Solid { shell: &self.shells[&b.id], table: &self.shapes, frame: crate::lego::Frame::new(at, rot, b.proto.com) }
    }

    pub(crate) fn nearby<'a>(&'a self, world: &'a World, at: DVec3, reach: f64) -> (Vec<&'a Body>, Vec<Solid<'a>>) {
        world
            .order
            .iter()
            .map(|id| &world.bodies[id])
            .filter(|b| b.tier == 0 && self.shells.contains_key(&b.id) && at.distance(self.poses.now(world, b).0) < b.radius as f64 + reach)
            .map(|b| (b, self.solid_of(world, b)))
            .unzip()
    }

    pub(crate) fn in_ground(&self, world: &World, foot: DVec3, height: f64) -> bool {
        [0.12, height * 0.5, height - 0.05].iter().any(|dy| {
            [(-0.2, -0.2), (0.2, -0.2), (-0.2, 0.2), (0.2, 0.2), (0.0, 0.0)].iter().any(|(dx, dz)| world.class_at(foot + DVec3::new(*dx, *dy, *dz)) == terrain::SOLID)
        })
    }

    pub(crate) fn speed_at(&self, world: &World, b: &Body, at: DVec3) -> Vec3 {
        world.lanes[b.lane].bodies[b.handle].velocity_at_point(world.to_local(at))
    }
}

pub(crate) fn face_below(solid: &Solid, from: DVec3, depth: f64) -> Option<(Vec3, f64)> {
    let point = Pill { side: POINT, low: 0.0, high: POINT };
    if solid.overlaps(point, from) {
        return None;
    }
    contact::first(std::slice::from_ref(solid), point, from, DVec3::NEG_Y * depth).map(|h| (h.normal.as_vec3(), from.y - h.enter * depth))
}

pub(crate) fn feet_on(solid: &Solid, foot: DVec3, slack: f64, held: bool) -> Option<f64> {
    let core = Pill { side: 0.3 - CORE_SIDE, low: CORE_LOW, high: CORE_HIGH };
    if !held && solid.overlaps(core, foot) {
        return None;
    }
    let up = FEET_UP + slack;
    let feet = Pill { side: 0.3 - FEET_SIDE, low: 0.0, high: HEAD_ROOM - up };
    let depth = up + slack + FEET_DOWN;
    contact::first(std::slice::from_ref(solid), feet, foot + DVec3::Y * up, DVec3::NEG_Y * depth).map(|h| (up - h.enter * depth).abs())
}
