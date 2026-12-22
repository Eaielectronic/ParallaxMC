use crate::contact::{self, Pill, Solid};
use crate::prelude::*;

const NEAR: f64 = 2.0;
const TOUCH: f64 = 0.12;
const LATE: f64 = 0.13;
const LOW: f64 = 0.4;
const SKIN: f64 = 1e-3;
const OUT: f64 = 1.0;
const AGAINST: f64 = -0.2;
const UP_COST: f64 = 1.5;
const CRUSH_UP: f64 = 8.0;
const CRUSH_STEP: f64 = 0.25;

struct Shove {
    move_by: DVec3,
    speed: Vec3,
    crush: bool,
}

impl Vertex {
    fn in_ground(&self, world: &World, foot: DVec3, height: f64) -> bool {
        [0.12, height * 0.5, height - 0.05].iter().any(|dy| {
            [(-0.2, -0.2), (0.2, -0.2), (-0.2, 0.2), (0.2, 0.2), (0.0, 0.0)].iter().any(|(dx, dz)| world.class_at(foot + DVec3::new(*dx, *dy, *dz)) == terrain::SOLID)
        })
    }

    fn shove(&self, world: &World, p: &Player, base: DVec3) -> Option<Shove> {
        let height = p.height();
        let around: Vec<(&Body, Solid)> = world
            .order
            .iter()
            .map(|id| &world.bodies[id])
            .filter(|b| b.tier == 0)
            .map(|b| (b, self.poses.now(world, b)))
            .filter(|(b, pose)| base.distance(pose.0) < b.radius as f64 + NEAR + OUT)
            .map(|(b, pose)| (b, self.solid_of(b, pose)))
            .collect();
        let near: Vec<Solid> = around.iter().map(|(_, s)| *s).collect();
        let (movers, still): (Vec<_>, Vec<_>) = around.iter().partition(|(b, _)| b.id != p.carrier && self.poses.moving(b));
        let still: Vec<Solid> = still.into_iter().map(|(_, s)| s).collect();
        let speed_of = |b: &Body| world.lanes[b.lane].bodies[b.handle].velocity_at_point(world.to_local(base + DVec3::Y * height * 0.5));
        let hit = movers.iter().find(|(b, s)| {
            let late = speed_of(b).length() as f64 * 0.05 * (p.lag + 1) as f64;
            s.overlaps(Pill::player(height, TOUCH + late.min(LATE), LOW), base)
        });
        let (b, mover) = hit?;
        let speed = speed_of(b);
        let full = Pill::player(height, -SKIN, -SKIN);
        let core = Pill::player(height, TOUCH + LATE, LOW);
        let m = mover.frame.to_world;
        let flat = |v: DVec3| DVec3::new(v.x, 0.0, v.z).normalize_or_zero();
        let mut dirs = vec![DVec3::Y, DVec3::X, DVec3::NEG_X, DVec3::Z, DVec3::NEG_Z];
        for a in [m.x_axis, m.y_axis, m.z_axis] {
            dirs.extend([flat(a), -flat(a)].into_iter().filter(|d| d.length_squared() > 0.5));
        }
        let along = speed.as_dvec3().normalize_or_zero();
        let reach = OUT + speed.length() as f64 * 0.05;
        dirs.retain(|dir| dir.dot(along) > AGAINST);
        let cost = |v: DVec3| v.length() * if v.y > 0.0 { UP_COST } else { 1.0 };
        let out = dirs
            .into_iter()
            .filter_map(|dir| contact::clear_along(&near, full, base, dir, reach))
            .map(|at| at - base)
            .filter(|v| contact::first(&still, core, base, *v).is_none() && !self.in_ground(world, base + *v, height) && !self.in_ground(world, base + *v * 0.5, height))
            .min_by(|a, b| cost(*a).total_cmp(&cost(*b)));
        if let Some(move_by) = out {
            return Some(Shove { move_by, speed, crush: false });
        }
        let free = |v: &DVec3| !contact::overlaps(&near, core, base + *v) && !self.in_ground(world, base + *v, height);
        let move_by = (1..=(CRUSH_UP / CRUSH_STEP) as i32).map(|k| DVec3::Y * CRUSH_STEP * k as f64).find(free).unwrap_or(DVec3::ZERO);
        Some(Shove { move_by, speed, crush: true })
    }

    pub(crate) fn emit_push(&mut self, world: &mut World) {
        let tick = world.tick;
        let pids: Vec<i32> = self.players.keys().copied().collect();
        for pid in pids {
            let p = self.players.get_mut(&pid).unwrap();
            let keep = p.lag as u32 + 2;
            while p.push_sent.front().is_some_and(|(t, _)| tick.wrapping_sub(*t) > keep) {
                p.push_sent.pop_front();
            }
            if p.flags & (PF_SEATED | PF_GHOST) != 0 || p.keeper.waiting.is_some() {
                continue;
            }
            let p = &self.players[&pid];
            let base = p.pos + p.ahead(true) + p.d + p.pushed();
            let Some(s) = self.shove(world, p, base) else { continue };
            if parallaxmc_engine::diag::on() {
                parallaxmc_engine::diag::line(format!("PUSH {} p={} base=({:.3},{:.3},{:.3}) out=({:.3},{:.3},{:.3}) kv={:.2} crush={} car={} lag={}", tick, pid, base.x, base.y, base.z, s.move_by.x, s.move_by.y, s.move_by.z, s.speed.length(), s.crush as u8, p.carrier, p.lag));
            }
            let p = self.players.get_mut(&pid).unwrap();
            p.push_now = Some((s.move_by, s.crush));
            p.push_sent.push_back((tick, s.move_by));
            let st = world.out.begin(OUT_PUSH);
            world.out.i32(pid);
            world.out.f64(s.move_by.x);
            world.out.f64(s.move_by.y);
            world.out.f64(s.move_by.z);
            world.out.f32(s.speed.x);
            world.out.f32(s.speed.y);
            world.out.f32(s.speed.z);
            world.out.u8(s.crush as u8);
            world.out.end(st);
        }
    }
}
