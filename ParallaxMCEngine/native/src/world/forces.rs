use super::*;

const HEAVE_RATE: f32 = 8.0;
const CUBE_SPIN: f32 = 1.0 / 6.0;

impl World {
    pub(super) fn thermals(&mut self) {
        if self.wind.thermal <= 0.0 {
            return;
        }
        let tick = self.tick;
        let ids: Vec<i32> = self.bodies.iter().filter(|(id, b)| b.aero.is_some() && (tick + **id as u32).is_multiple_of(10)).map(|(id, _)| *id).collect();
        for id in ids {
            let b = &self.bodies[&id];
            let rb = &self.lanes[b.lane].bodies[b.handle];
            let c = rb.center_of_mass().as_dvec3() + self.origin;
            let mut heat = 0.0f32;
            let mut y = c.y - 1.0;
            let mut d = 0.0f32;
            while d < 48.0 {
                let k = self.class_at(DVec3::new(c.x, y, c.z));
                if k == terrain::LAVA {
                    heat = 1.0 - d / 48.0;
                    break;
                }
                if k != terrain::AIR {
                    break;
                }
                y -= 1.0;
                d += 1.0;
            }
            let strength = self.wind.thermal;
            if let Some(a) = self.bodies.get_mut(&id).and_then(|b| b.aero.as_mut()) {
                a.thermal = heat * strength;
                a.thermal_at = tick;
            }
        }
    }

    pub(super) fn aero(&mut self, lane: usize, dt: f32) {
        let g = -self.cfg.gravity;
        let origin = self.origin;
        for i in 0..self.order.len() {
            let id = self.order[i];
            let b = &self.bodies[&id];
            if b.lane != lane || b.waiting {
                continue;
            }
            let Some(ae) = b.aero.as_ref() else { continue };
            let handle = b.handle;
            let rb = &self.lanes[lane].bodies[handle];
            if !rb.is_dynamic() || !rb.is_enabled() {
                continue;
            }
            let mass = rb.mass().max(1.0);
            let pose = *rb.position();
            let world_y = |p: Vec3| (p.y as f64 + origin.y) as f32;
            if rb.is_sleeping() {
                let mut up = 0.0;
                for l in ae.lifts.iter() {
                    let wp = pose * l.pos;
                    up += l.units * AERO_UNIT * g * air_pressure(world_y(wp));
                }
                if up > mass * g * 1.001 {
                    self.lanes[lane].bodies[handle].wake_up(true);
                }
                continue;
            }
            let tick = self.tick;
            let wind = self.wind;
            let com_w = rb.center_of_mass();
            let thermal = ae.thermal;
            let air = |p: Vec3| -> Vec3 {
                let wp = p.as_dvec3() + origin;
                let mut w = wind.at(wp.x as f32, wp.y as f32, wp.z as f32, tick);
                w.y += thermal;
                w
            };
            let mut forces: Vec<(Vec3, Vec3)> = Vec::with_capacity(ae.els.len() + ae.lifts.len() + 1);
            for l in ae.lifts.iter() {
                if l.units <= 0.0 {
                    continue;
                }
                let wp = pose * l.pos;
                let p = air_pressure(world_y(wp));
                forces.push((Vec3::Y * (l.units * AERO_UNIT * g * p), wp));
            }
            let mut fric: Vec<(Vec3, Vec3)> = Vec::new();
            if ae.levi_units > 0.0 {
                let wp = pose * ae.levi_pos;
                let lift = (ae.levi_units * AERO_UNIT * g).min(mass * g);
                forces.push((Vec3::Y * lift, wp));
            }
            for e in ae.els.iter() {
                let wp = pose * e.pos;
                let v_ground = rb.velocity_at_point(wp);
                let v = if e.kind == AERO_LEVI { v_ground } else { v_ground - air(wp) };
                match e.kind {
                    AERO_SURFACE => {
                        let mut nl = e.n;
                        let defl = if (e.chan as usize) < 3 && e.chan > 0 { ae.ctrl[e.chan as usize - 1] } else { 0.0 };
                        if defl != 0.0 && e.axis != Vec3::ZERO {
                            nl = Quat::from_axis_angle(e.axis, defl * 0.45) * nl;
                        }
                        let n = pose.rotation * nl;
                        let p = air_pressure(world_y(wp));
                        let vn = n.dot(v);
                        let vt = (v - n * vn).length();
                        let f = (-n * (vn * e.b) - v * 0.0689 + n * (vt * e.a)) * (p * AERO_UNIT);
                        forces.push((f, wp));
                    }
                    AERO_LEVI => {
                        let speed2 = v.length_squared();
                        let slow = (-1.5 * speed2 / 9.0).exp();
                        let vy = v.y;
                        let vh = v - Vec3::Y * vy;
                        let cv = 2.0 * slow + 0.1;
                        let chz = 1.5 * slow + 0.05;
                        let f = -(Vec3::Y * (vy * cv) + vh * chz) * (e.a * 0.1 * AERO_UNIT * g);
                        fric.push((f, wp));
                    }
                    AERO_DRAG => {
                        let p = air_pressure(world_y(wp));
                        forces.push((-v * (e.a * p * AERO_UNIT), wp));
                    }
                    _ => {}
                }
            }
            if !fric.is_empty() {
                let total: Vec3 = fric.iter().map(|(f, _)| *f).sum();
                let lv = rb.linvel().length();
                let cap = mass * lv / dt * 0.8;
                let scale = if total.length() > cap && total.length() > 0.0 { cap / total.length() } else { 1.0 };
                for (f, p) in fric.iter() {
                    forces.push((*f * scale, *p));
                }
            }
            forces.push((-(rb.linvel() - air(com_w)) * (0.09 * mass), com_w));
            let mut torque = Vec3::ZERO;
            if ae.gyro > 0.0 {
                let up = pose.rotation * Vec3::Y;
                let err = up.cross(Vec3::Y);
                let w = rb.angvel();
                let wh = w - Vec3::Y * w.y;
                let f = (ae.gyro * AERO_UNIT / mass).min(1.0);
                let alpha = (err * 6.0 - wh * 3.0) * f;
                torque = rb.mass_properties().effective_angular_inertia() * alpha;
            }
            let rb = &mut self.lanes[lane].bodies[handle];
            for (f, p) in forces {
                if f.is_finite() && p.is_finite() {
                    rb.add_force_at_point(f, p, false);
                }
            }
            if torque != Vec3::ZERO && torque.is_finite() {
                rb.add_torque(torque, false);
            }
        }
    }

    pub(super) fn buoyancy(&mut self, lane: usize) {
        let buoy = self.cfg.buoyancy;
        let g = -self.cfg.gravity;
        let rho = self.cfg.water_density;
        let drag = self.cfg.water_drag;
        let mut forces: Vec<(Vec3, Vec3)> = Vec::new();
        for i in 0..self.order.len() {
            let id = self.order[i];
            let b = &self.bodies[&id];
            if b.lane != lane || b.tier == 2 || b.waiting {
                continue;
            }
            let do_buoy = buoy && b.proto.flags & FLAG_BUOYANCY != 0;
            let handle = b.handle;
            let rb = &self.lanes[lane].bodies[handle];
            if !rb.is_dynamic() || rb.is_sleeping() || !rb.is_enabled() {
                continue;
            }
            let pose = *rb.position();
            let com = b.proto.com;
            let weight = b.sample_weight;
            let heave = (HEAVE_RATE * rb.mass() / b.samples.len().max(1) as f32).max(drag * weight);
            let mut spin = Vec3::ZERO;
            forces.clear();
            let mut wet = 0usize;
            for (wid, f, p) in self.weights.iter() {
                if *wid == id {
                    forces.push((*f, *p));
                }
            }
            for s in b.samples.iter() {
                if !do_buoy {
                    break;
                }
                let wp = pose.transform_point(*s - com);
                let world = self.to_world(wp);
                let lo = world.y - 0.5;
                let hi = world.y + 0.5;
                let split = hi.floor();
                let below = self.class_at(DVec3::new(world.x, lo, world.z));
                let above = self.class_at(DVec3::new(world.x, hi, world.z));
                let wet_lo = below == terrain::WATER || below == terrain::LAVA;
                let wet_hi = above == terrain::WATER || above == terrain::LAVA;
                let frac = match (wet_lo, wet_hi) {
                    (true, true) => 1.0f32,
                    (true, false) => (split - lo).clamp(0.0, 1.0) as f32,
                    (false, true) => (hi - split).clamp(0.0, 1.0) as f32,
                    _ => 0.0,
                };
                if frac > 0.0 {
                    wet += 1;
                    let v = rb.velocity_at_point(wp);
                    let resist = Vec3::new(drag * weight, heave, drag * weight) * frac;
                    let f = Vec3::new(0.0, rho * g * frac * weight, 0.0) - v * resist;
                    forces.push((f, wp));
                    spin += Vec3::splat((resist.x + resist.y + resist.z) / 3.0 * CUBE_SPIN);
                }
            }
            let rb = &mut self.lanes[lane].bodies[handle];
            let base_f = b.force;
            let base_t = b.torque;
            rb.reset_forces(false);
            rb.reset_torques(false);
            if base_f != Vec3::ZERO {
                rb.add_force(base_f, false);
            }
            if base_t != Vec3::ZERO {
                rb.add_torque(base_t, false);
            }
            for (f, p) in forces.iter() {
                rb.add_force_at_point(*f, *p, false);
            }
            if spin != Vec3::ZERO {
                let w = rb.angvel();
                rb.add_torque(-w * spin, false);
            }
            if wet > 0 && do_buoy {
                let frac = (wet as f32 / b.samples.len().max(1) as f32 * 4.0).min(1.0);
                let q = rb.position().rotation;
                let mut up = Vec3::Y;
                let mut best = 0.0f32;
                for a in [Vec3::X, Vec3::Y, Vec3::Z] {
                    let w = q * a;
                    if w.y.abs() > best {
                        best = w.y.abs();
                        up = w * w.y.signum();
                    }
                }
                let err = up.cross(Vec3::Y);
                let w = rb.angvel();
                let wh = w - Vec3::Y * w.y;
                let alpha = (err * 9.0 - wh * 4.0) * frac;
                let tq = rb.mass_properties().effective_angular_inertia() * alpha;
                rb.add_torque(tq, false);
            }
        }
    }
}
