use crate::prelude::*;

impl Vertex {
    pub(crate) fn support_on(&self, b: &Body, pos: DVec3, rot: Quat, foot: DVec3, held: bool) -> (bool, Vec3, f32) {
        let inv = rot.inverse();
        let local = inv * (foot - pos).as_vec3() + b.proto.com;
        let down = inv * Vec3::NEG_Y;
        let ax = inv * Vec3::new(0.27, 0.0, 0.0);
        let az = inv * Vec3::new(0.0, 0.0, 0.27);
        let pts = [local, local + ax + az, local + ax - az, local - ax + az, local - ax - az];
        let mut supported = false;
        if !held && (self.shells[&b.id].solid(&self.shapes, local - down * 0.6) || self.shells[&b.id].solid(&self.shapes, local - down * 1.2)) {
            return (false, local, 0.0);
        }
        for p in pts.iter() {
            if self.shells[&b.id].solid(&self.shapes, *p - down * 0.3) || self.shells[&b.id].solid(&self.shapes, *p - down * 0.9) {
                continue;
            }
            let mut t = -0.15f32;
            while t <= 0.36 {
                if self.shells[&b.id].solid(&self.shapes, *p + down * t) {
                    supported = true;
                    break;
                }
                t += 0.1;
            }
            if supported {
                break;
            }
        }
        (supported, local, 0.0)
    }

    pub(crate) fn detect_support(&mut self, world: &mut World) {
        let pids: Vec<i32> = self.players.keys().copied().collect();
        for pid in pids {
            let p = &self.players[&pid];
            let foot = p.pos + p.ahead(false);
            let flags = p.flags;
            let prev_carrier = p.carrier;
            let on_ground = p.on_ground;
            let air_ticks = p.air_ticks;
            let last_rise = p.last_rise;
            let mut carrier = -1;
            let mut local = Vec3::ZERO;
            let mut lift = 0.0;
            let mut airborne = false;
            if flags & PF_NO_CARRY == 0 {
                let mut best = f64::MAX;
                for id in world.order.iter() {
                    let b = &world.bodies[id];
                    if b.tier != 0 || b.proto.flags & FLAG_NO_CARRY != 0 {
                        continue;
                    }
                    let d = foot.distance(b.prev_pos);
                    if d > b.radius as f64 + 2.5 {
                        continue;
                    }
                    let (mut ok, mut l, lf) = self.support_on(b, b.prev_pos, b.prev_rot, foot, false);
                    if !ok && *id == prev_carrier {
                        let r = self.support_on(b, b.prev_pos, b.prev_rot, foot, true);
                        if r.0 && world.lanes[b.lane].bodies[b.handle].linvel().length() + world.lanes[b.lane].bodies[b.handle].angvel().length() * b.radius > 0.05 {
                            ok = true;
                            l = r.1;
                        }
                    }
                    if !ok && *id == prev_carrier {
                        let now = world.lanes[b.lane].bodies[b.handle].velocity_at_point(world.to_local(foot)).y as f64 * 0.05;
                        let rise = if now.abs() > 0.002 { now } else if last_rise.1 < 6 { last_rise.0 } else { 0.0 };
                        if rise.abs() > 0.002 {
                            'probe: for k in 1..=6 {
                                for sgn in [1.0f64, -1.0] {
                                    let lifted = foot + DVec3::new(0.0, (rise.abs() * sgn * k as f64).clamp(-0.7, 0.7), 0.0);
                                    let r = self.support_on(b, b.prev_pos, b.prev_rot, lifted, false);
                                    if r.0 {
                                        ok = true;
                                        l = r.1;
                                        break 'probe;
                                    }
                                }
                            }
                        }
                    }
                    if ok && d < best {
                        best = d;
                        carrier = *id;
                        local = l;
                        lift = lf;
                    }
                }
                if carrier == -1 && prev_carrier != -1 && !on_ground && air_ticks < 80
                    && let Some(b) = world.bodies.get(&prev_carrier)
                        && b.tier == 0 {
                            let inv = b.prev_rot.inverse();
                            let l = inv * (foot - b.prev_pos).as_vec3() + b.proto.com;
                            let mn = b.grid.min.as_vec3();
                            let mx = b.grid.max_corner().as_vec3();
                            if l.x > mn.x - 0.8 && l.x < mx.x + 0.8 && l.z > mn.z - 0.8 && l.z < mx.z + 0.8 && l.y > mn.y - 2.0 && l.y < mx.y + 8.0 {
                                carrier = prev_carrier;
                                local = l;
                                airborne = true;
                            }
                        }
            }
            let rise_now = if carrier != -1 && !airborne {
                let b = &world.bodies[&carrier];
                world.lanes[b.lane].bodies[b.handle].velocity_at_point(world.to_local(foot)).y as f64 * 0.05
            } else {
                0.0
            };
            let p = self.players.get_mut(&pid).unwrap();
            if rise_now.abs() > 0.002 {
                p.last_rise = (rise_now, 0);
            } else if carrier == prev_carrier && carrier != -1 {
                p.last_rise.1 = p.last_rise.1.saturating_add(1);
            } else {
                p.last_rise = (0.0, 99);
            }
            p.landed = carrier != -1 && carrier != prev_carrier;
            p.carrier = carrier;
            p.local = local;
            p.lift = lift;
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

    pub(crate) fn push_tolerance(&self, world: &World, id: i32, carrier: i32, lag: u32) -> f64 {
        let b = &world.bodies[&id];
        let rb = &world.lanes[b.lane].bodies[b.handle];
        let still = b.rest >= REST_TICKS || rb.is_sleeping() || rb.is_fixed();
        let speed = rb.linvel().length() as f64 + rb.angvel().length() as f64 * b.radius as f64;
        if id == carrier {
            return if still { PUSH_DEEP } else { (speed * 0.05 * (lag + 2) as f64).min(PUSH_LAG_MAX) };
        }
        let grace = world.tick.wrapping_sub(b.left_rest) <= lag + PUSH_GRACE;
        if still || grace {
            return PUSH_DEEP;
        }
        PUSH_SHALLOW + (speed * 0.05 * (lag + 1) as f64).min(PUSH_LAG_MAX)
    }
}
