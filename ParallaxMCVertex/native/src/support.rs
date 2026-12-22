use crate::prelude::*;

const NEAR: f64 = 2.5;
const RISE_TICKS: usize = 6;
const SLACK: f64 = 6.0;
const SLACK_MAX: f64 = 0.7;
const KEEP_OWN: f64 = 0.1;

impl Vertex {
    pub(crate) fn detect_support(&mut self, world: &mut World) {
        let pids: Vec<i32> = self.players.keys().copied().collect();
        for pid in pids {
            let p = &self.players[&pid];
            let foot = p.pos + p.ahead(false);
            let flags = p.flags;
            let prev_carrier = p.carrier;
            let on_ground = p.on_ground;
            let air_ticks = p.air_ticks;
            let rise = p.trail.iter().rev().take(RISE_TICKS).map(|d| d.y.abs()).fold(0.0, f64::max);
            let mut carrier = -1;
            let mut local = Vec3::ZERO;
            let mut airborne = false;
            if flags & PF_NO_CARRY == 0 {
                let (bodies, near) = self.nearby(world, foot, NEAR);
                let mut best = f64::MAX;
                for (b, solid) in bodies.iter().zip(&near) {
                    if b.proto.flags & FLAG_NO_CARRY != 0 {
                        continue;
                    }
                    let own = b.id == prev_carrier;
                    let slack = if own { (rise * SLACK).min(SLACK_MAX) } else { 0.0 };
                    let held = own && self.poses.moving(b);
                    let Some(gap) = crate::scene::feet_on(solid, foot, slack, held) else { continue };
                    let gap = if own { gap - KEEP_OWN } else { gap };
                    if gap < best {
                        best = gap;
                        carrier = b.id;
                        local = solid.frame.local(foot).as_vec3();
                    }
                }
                if carrier == -1 && prev_carrier != -1 && !on_ground && air_ticks < 80
                    && let Some(b) = world.bodies.get(&prev_carrier)
                        && b.tier == 0 {
                            let (seen_pos, seen_rot) = self.poses.now(world, b);
                            let inv = seen_rot.inverse();
                            let l = inv * (foot - seen_pos).as_vec3() + b.proto.com;
                            let mn = b.grid.min.as_vec3();
                            let mx = b.grid.max_corner().as_vec3();
                            if l.x > mn.x - 0.8 && l.x < mx.x + 0.8 && l.z > mn.z - 0.8 && l.z < mx.z + 0.8 && l.y > mn.y - 2.0 && l.y < mx.y + 8.0 {
                                carrier = prev_carrier;
                                local = l;
                                airborne = true;
                            }
                        }
            }
            let p = self.players.get_mut(&pid).unwrap();
            p.landed = carrier != -1 && carrier != prev_carrier;
            p.carrier = carrier;
            p.local = local;
            p.airborne = airborne;
            if carrier != -1 && airborne {
                p.air_ticks += 1;
            } else {
                p.air_ticks = 0;
            }
        }
    }

    pub(crate) fn apply_forces(&mut self, world: &mut World) {
        if !world.cfg.weight {
            return;
        }
        let g = -world.cfg.gravity;
        let mass = world.cfg.player_mass;
        for p in self.players.values() {
            if p.carrier == -1 || p.airborne {
                continue;
            }
            let Some(b) = world.bodies.get(&p.carrier) else { continue };
            let rb = &mut world.lanes[b.lane].bodies[b.handle];
            if !rb.is_dynamic() {
                continue;
            }
            if p.landed {
                rb.wake_up(true);
            }
            let pt = (p.pos - world.origin).as_vec3();
            world.weights.push((p.carrier, Vec3::new(0.0, -mass * g, 0.0), pt));
        }
    }
}
