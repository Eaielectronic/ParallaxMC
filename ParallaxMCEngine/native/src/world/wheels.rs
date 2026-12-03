use super::*;

impl World {
    pub(super) fn wheel_pick(&self, jid: i32) -> Option<(i32, i32)> {
        let j = &self.joints[&jid];
        if j.kind != JOINT_HINGE || j.b < 0 {
            return None;
        }
        let a = self.bodies.get(&j.a)?;
        let b = self.bodies.get(&j.b)?;
        if a.proto.kind != KIND_DYNAMIC || b.proto.kind != KIND_DYNAMIC || a.lane != b.lane {
            return None;
        }
        let ra = a.proto.flags & FLAG_ROUND != 0;
        let rb = b.proto.flags & FLAG_ROUND != 0;
        match (ra, rb) {
            (true, false) => Some((j.a, j.b)),
            (false, true) => Some((j.b, j.a)),
            (true, true) => {
                if a.proto.mass.mass() <= b.proto.mass.mass() {
                    Some((j.a, j.b))
                } else {
                    Some((j.b, j.a))
                }
            }
            _ => None,
        }
    }

    pub(super) fn wheel_joint(&mut self, jid: i32) -> bool {
        let Some((w, c)) = self.wheel_pick(jid) else {
            if let Some(ws) = self.wheels.remove(&jid) {
                self.release_wheel(&ws);
            }
            return false;
        };
        let wh = self.bodies[&w].handle;
        let ch = self.bodies[&c].handle;
        if let Some(ws) = self.wheels.get(&jid)
            && ws.wh == wh && ws.ch == ch && ws.wheel == w && ws.chassis == c {
                return true;
            }
        if let Some(ws) = self.wheels.remove(&jid) {
            self.release_wheel(&ws);
        }
        if let Some((l, h, _, _)) = self.joints[&jid].handle
            && self.lanes[l].impulse_joints.get(h).is_some() {
                self.lanes[l].remove_impulse_joint(h);
            }
        self.joints.get_mut(&jid).unwrap().handle = None;
        let j = &self.joints[&jid];
        let (gw, gc, axw) = if j.a == w { (j.ga, j.gb, j.axa) } else { (j.gb, j.ga, j.axb) };
        let bw = &self.bodies[&w];
        let bc = &self.bodies[&c];
        let lane = bw.lane;
        let off = gw.as_vec3() - bw.proto.com;
        let anchor = gc.as_vec3() - bc.proto.com;
        let (radius, shape, rc) = if let Some(cy) = bw.proto.shape.as_cylinder() {
            (cy.radius, SharedShape::cylinder(cy.half_height * 0.8, cy.radius * 0.97), cy.radius * 0.97)
        } else if let Some(ba) = bw.proto.shape.as_ball() {
            (ba.radius, SharedShape::ball(ba.radius * 0.97), ba.radius * 0.97)
        } else {
            (0.5, SharedShape::ball(0.48), 0.48)
        };
        let srot = bw.proto.offset.rotation;
        let qc = self.lanes[lane].bodies[ch].position().rotation;
        let qw = self.lanes[lane].bodies[wh].position().rotation;
        let rel = qc.inverse() * qw;
        {
            let rbw = &mut self.lanes[lane].bodies[wh];
            rbw.set_body_type(RigidBodyType::KinematicPositionBased, true);
        }
        let col = self.bodies[&w].collider;
        if let Some(cl) = self.lanes[lane].colliders.get_mut(col) {
            cl.set_collision_groups(InteractionGroups::none());
            cl.set_solver_groups(InteractionGroups::none());
        }
        self.lanes[lane].bodies[ch].wake_up(true);
        self.wheels.insert(jid, WheelSus { wheel: w, chassis: c, wh, ch, anchor, off, rel, axa: axw.normalize_or_zero(), radius, shape, rc, srot, angle: 0.0, x: 0.0, rate: 0.0, dir: if self.joints[&jid].a == w { 1.0 } else { -1.0 }, contact: false, ground: Vec3::ZERO, load: Vec3::ZERO });
        true
    }

    pub(super) fn release_wheel(&mut self, ws: &WheelSus) {
        let Some(b) = self.bodies.get(&ws.wheel) else { return };
        if b.handle != ws.wh {
            return;
        }
        let lane = b.lane;
        let col = b.collider;
        if let Some(rb) = self.lanes[lane].bodies.get_mut(ws.wh) {
            rb.set_body_type(RigidBodyType::Dynamic, true);
        }
        if let Some(cl) = self.lanes[lane].colliders.get_mut(col) {
            cl.set_collision_groups(body_groups());
            cl.set_solver_groups(InteractionGroups::all());
        }
    }

    pub(super) fn suspension(&mut self, dt: f32) {
        if self.wheels.is_empty() {
            return;
        }
        let g = -self.cfg.gravity;
        let mut count: HashMap<i32, u32> = HashMap::new();
        for ws in self.wheels.values() {
            *count.entry(ws.chassis).or_insert(0) += 1;
        }
        let jids: Vec<i32> = self.wheels.keys().copied().collect();
        for jid in jids {
            let (mut motor_vel, motor_force) = match self.joints.get(&jid) {
                Some(j) => (j.motor_vel, j.motor_force),
                None => continue,
            };
            motor_vel *= self.wheels[&jid].dir;
            let ws = &self.wheels[&jid];
            let (wh, ch, anchor, off, rel, axa, r, chassis, srot, rc) = (ws.wh, ws.ch, ws.anchor, ws.off, ws.rel, ws.axa, ws.radius, ws.chassis, ws.srot, ws.rc);
            let shape = ws.shape.clone();
            let Some(cb) = self.bodies.get(&chassis) else { continue };
            let lane = cb.lane;
            let n_wheels = count[&chassis].max(1) as f32;
            let world = &self.lanes[lane];
            let Some(rbc) = world.bodies.get(ch) else { continue };
            if world.bodies.get(wh).is_none() {
                continue;
            }
            let pose = *rbc.position();
            let up = pose.rotation * Vec3::Y;
            let hard = pose * anchor;
            let travel = (r * 0.4).clamp(0.15, 0.45);
            let droop = (r * 0.3).clamp(0.1, 0.35);
            let mut sleeping = rbc.is_sleeping() || !rbc.is_dynamic();
            if sleeping && rbc.is_dynamic() && motor_force > 0.0 && motor_vel.abs() > 1e-4 {
                self.lanes[lane].bodies[ch].wake_up(true);
                sleeping = false;
            }
            if sleeping {
                if let Some(rbw) = self.lanes[lane].bodies.get_mut(wh)
                    && !rbw.is_sleeping() {
                        rbw.sleep();
                    }
                continue;
            }
            let world = &self.lanes[lane];
            let rbc = &world.bodies[ch];
            let filter = QueryFilter::default()
                .groups(InteractionGroups::new(Group::ALL, G_TERRAIN.union(G_BODY), InteractionTestMode::And))
                .exclude_rigid_body(ch);
            let start = Pose::from_parts(hard + up * travel, pose.rotation * rel * srot);
            let opts = rapier3d::parry::query::ShapeCastOptions { max_time_of_impact: travel + droop, target_distance: 0.0, stop_at_penetration: true, compute_impact_geometry_on_penetration: false };
            let qp = world.query_pipeline_with_filter(filter);
            let shape_x = qp.cast_shape(&start, -up, shape.as_ref(), opts).map(|(_, h)| (travel - h.time_of_impact + (r - rc), h.normal2));
            let ray = Ray::new(hard + up * travel, -up);
            let ray_x = qp.cast_ray_and_get_normal(&ray, travel + r + droop, true).map(|(_, h)| (travel + r - h.time_of_impact, h.normal));
            let best = match (shape_x, ray_x) {
                (Some(a), Some(b)) => Some(if a.0 >= b.0 { a } else { b }),
                (a, b) => a.or(b),
            };
            let (x, n, contact) = match best {
                Some((x, nn)) => {
                    let nn = nn.normalize_or_zero();
                    (x, if nn.y > 0.6 { nn } else { Vec3::Y }, true)
                }
                None => (-droop, Vec3::Y, false),
            };
            let mass = rbc.mass().max(1.0);
            let share = mass / n_wheels;
            let v = rbc.velocity_at_point(hard);
            let x_dot = if contact { -v.dot(n) } else { 0.0 };
            let axle_ws = (pose.rotation * (rel * axa)).normalize_or_zero();
            let mut spin = 0.0f32;
            let mut load = Vec3::ZERO;
            if contact {
                let mp = rbc.mass_properties();
                let rxn = (hard - mp.world_com).cross(n);
                let inv = 1.0 / mass + rxn.dot(mp.effective_world_inv_inertia * rxn);
                let m_eff = (1.0 / inv.max(1e-9)).min(share) / (n_wheels * 0.5).max(1.0);
                let k = (share * g / 0.1).min(0.35 * m_eff / (dt * dt));
                let zeta = if x_dot > 0.0 { 1.0 } else { 1.4 };
                let c = (2.0 * zeta * (k * share).sqrt()).min(0.8 * m_eff / dt);
                let mut f = share * g + k * (x - 0.05) + c * x_dot;
                if x > travel {
                    f += (k * (x - travel) * 2.0).min(m_eff * (x - travel) / (dt * dt) * 0.3);
                }
                f = f.clamp(0.0, share * g * 8.0);
                let side = (axle_ws - n * axle_ws.dot(n)).normalize_or_zero();
                let fwd = side.cross(n).normalize_or_zero();
                let vf = v.dot(fwd);
                let vs = v.dot(side);
                let mu = 1.1 * f;
                let f_long = if motor_force > 0.0 {
                    let target = (axle_ws * motor_vel).cross(n).dot(fwd) * r;
                    let cap = mu.min(motor_force / r.max(0.2));
                    (share * (target - vf) / dt * 0.25).clamp(-cap, cap)
                } else {
                    -vf.signum() * (0.03 * f).min(share * vf.abs() / dt * 0.25)
                };
                let f_lat = (-share * vs / dt * 0.35).clamp(-mu, mu);
                let force = n * f + fwd * f_long + side * f_lat;
                let rbc = &mut self.lanes[lane].bodies[ch];
                rbc.add_force_at_point(force, hard, true);
                load = force;
                spin = n.cross(v).dot(axle_ws) / r.max(0.1);
            } else if !contact {
                spin = self.wheels[&jid].rate * 0.98;
                if motor_force > 0.0 {
                    spin = -motor_vel;
                }
            }
            let ws = self.wheels.get_mut(&jid).unwrap();
            ws.x = x;
            ws.contact = contact;
            ws.load = load;
            ws.ground = hard + up * x.clamp(-droop, travel) - n * r;
            ws.rate = spin;
            ws.angle = (ws.angle + spin * dt) % std::f32::consts::TAU;
            let shown = x.clamp(-droop, travel);
            let center = hard + up * shown;
            let rot = pose.rotation * rel * Quat::from_axis_angle(axa, ws.angle);
            let pos = center - rot * off;
            if let Some(rbw) = self.lanes[lane].bodies.get_mut(wh) {
                rbw.set_next_kinematic_position(Pose::from_parts(pos, rot));
            }
        }
    }
}
