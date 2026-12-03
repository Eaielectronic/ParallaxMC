use super::*;

impl World {
    pub(super) fn cluster_mass(&self, start: i32) -> f32 {
        let mut seen: HashSet<i32> = HashSet::new();
        let mut todo = vec![start];
        let mut total = 0.0;
        while let Some(id) = todo.pop() {
            if !seen.insert(id) {
                continue;
            }
            if let Some(b) = self.bodies.get(&id)
                && let Some(rb) = self.lanes[b.lane].bodies.get(b.handle)
                    && rb.is_dynamic() {
                        total += rb.mass();
                    }
            for j in self.joints.values() {
                if j.a == id && j.b >= 0 {
                    todo.push(j.b);
                } else if j.b == id {
                    todo.push(j.a);
                }
            }
        }
        total
    }

    pub(super) fn gate_joints(&mut self) {
        for lane in self.lanes.iter_mut() {
            let flip: Vec<(ImpulseJointHandle, bool)> = lane
                .impulse_joints
                .iter()
                .filter_map(|(h, j)| {
                    let on = |bh: RigidBodyHandle| lane.bodies.get(bh).is_some_and(|rb| rb.is_enabled());
                    let want = on(j.body1()) && on(j.body2());
                    (want != j.data.is_enabled()).then_some((h, want))
                })
                .collect();
            for (h, want) in flip {
                if let Some(j) = lane.impulse_joints.get_mut(h, want) {
                    j.data.set_enabled(want);
                }
            }
        }
    }

    pub fn joint_diag(&self) -> String {
        let mut out = String::new();
        for (l, lane) in self.lanes.iter().enumerate() {
            for (_, j) in lane.impulse_joints.iter() {
                let d = |h: RigidBodyHandle| match lane.bodies.get(h) {
                    Some(rb) => format!("{:?}{}{}", rb.body_type(), if rb.is_sleeping() { "z" } else { "" }, if rb.is_enabled() { "" } else { "x" }),
                    None => "?".to_string(),
                };
                let (a, b) = (d(j.body1()), d(j.body2()));
                let live = |h: RigidBodyHandle| lane.bodies.get(h).is_some_and(|rb| rb.is_dynamic() && !rb.is_sleeping() && rb.is_enabled());
                if !live(j.body1()) || !live(j.body2()) {
                    out.push_str(&format!(" [{l} {a}/{b} {}]", j.data.is_enabled()));
                }
            }
        }
        out
    }

    pub(super) fn remove_joint(&mut self, jid: i32) {
        if let Some(ws) = self.wheels.remove(&jid) {
            self.release_wheel(&ws);
        }
        if let Some(j) = self.joints.remove(&jid)
            && let Some((lane, h, _, _)) = j.handle
                && self.lanes[lane].impulse_joints.get(h).is_some() {
                    self.lanes[lane].remove_impulse_joint(h);
                }
    }

    pub(super) fn sync_joints(&mut self) {
        let ids: Vec<i32> = self.joints.keys().copied().collect();
        for jid in ids {
            let (a, b) = {
                let j = &self.joints[&jid];
                (j.a, j.b)
            };
            let Some(ba) = self.bodies.get(&a) else {
                self.remove_joint(jid);
                continue;
            };
            let lane = ba.lane;
            let ha = ba.handle;
            let com_a = ba.proto.com;
            let (hb, com_b, lane_b) = if b < 0 {
                (None, Vec3::ZERO, lane)
            } else {
                match self.bodies.get(&b) {
                    Some(bb) => (Some(bb.handle), bb.proto.com, bb.lane),
                    None => {
                        self.remove_joint(jid);
                        continue;
                    }
                }
            };
            if lane_b != lane {
                continue;
            }
            let hb = match hb {
                Some(h) => h,
                None => self.ground(lane),
            };
            if self.wheel_joint(jid) {
                continue;
            }
            let ok = match self.joints[&jid].handle {
                Some((l, h, x, y)) => l == lane && x == ha && y == hb && self.lanes[l].impulse_joints.get(h).is_some(),
                None => false,
            };
            if self.joints[&jid].motor_vel.abs() > 1e-4 && self.joints[&jid].kind == JOINT_HINGE && self.lanes[lane].bodies[ha].is_sleeping() {
                self.lanes[lane].bodies[ha].wake_up(true);
            }
            if ok {
                continue;
            }
            if let Some((l, h, _, _)) = self.joints[&jid].handle
                && self.lanes[l].impulse_joints.get(h).is_some() {
                    self.lanes[l].remove_impulse_joint(h);
                }
            let origin = self.origin;
            let j = &self.joints[&jid];
            let la = (j.ga.as_vec3()) - com_a;
            let lb = if b < 0 { (j.gb - origin).as_vec3() } else { j.gb.as_vec3() - com_b };
            let data: GenericJoint = match j.kind {
                JOINT_FIXED => {
                    let mut f = FixedJointBuilder::new().local_anchor1(la).local_anchor2(lb).contacts_enabled(false).build();
                    f.set_local_frame2(Pose::from_parts(lb, j.rel));
                    f.set_local_frame1(Pose::from_parts(la, Quat::IDENTITY));
                    f.into()
                }
                JOINT_HINGE => {
                    let mut g: GenericJoint = RevoluteJointBuilder::new(j.axa).local_anchor1(la).local_anchor2(lb).contacts_enabled(false).build().into();
                    g.set_local_axis1(j.axa);
                    g.set_local_axis2(j.axb);
                    if j.motor_force > 0.0 {
                        g.set_motor_velocity(JointAxis::AngX, -j.motor_vel, 1000.0);
                        g.set_motor_max_force(JointAxis::AngX, j.motor_force);
                    }
                    g
                }
                JOINT_BALL => SphericalJointBuilder::new().local_anchor1(la).local_anchor2(lb).contacts_enabled(false).build().into(),
                JOINT_ELASTIC | JOINT_FLEX => {
                    let mut g = GenericJoint::new(JointAxesMask::empty());
                    g.set_local_frame1(Pose::from_parts(la, Quat::IDENTITY));
                    g.set_local_frame2(Pose::from_parts(lb, j.rel));
                    g.set_contacts_enabled(false);
                    let f = j.motor_vel.clamp(0.05, 20.0);
                    let zeta = j.motor_force.clamp(0.0, 4.0);
                    let lin = if j.kind == JOINT_FLEX { f * 8.0 } else { f };
                    let mass_of = |h: RigidBodyHandle| {
                        let rb = &self.lanes[lane].bodies[h];
                        if rb.is_dynamic() { rb.mass() } else { 0.0 }
                    };
                    let m = if b < 0 { self.cluster_mass(a) } else { mass_of(ha) + mass_of(hb) }.max(1.0);
                    for (ax, freq, inertia) in [(JointAxis::LinX, lin, 1.0), (JointAxis::LinY, lin, 1.0), (JointAxis::LinZ, lin, 1.0), (JointAxis::AngX, f, 1.5), (JointAxis::AngY, f, 1.5), (JointAxis::AngZ, f, 1.5)] {
                        let w = std::f32::consts::TAU * freq;
                        g.set_motor_model(ax, MotorModel::ForceBased);
                        g.set_motor_position(ax, 0.0, m * inertia * w * w, 2.0 * zeta * m * inertia * w);
                    }
                    g
                }
                _ => RopeJointBuilder::new(j.len.max(0.1)).local_anchor1(la).local_anchor2(lb).build().into(),
            };
            let h = self.lanes[lane].insert_impulse_joint(ha, hb, data);
            self.lanes[lane].bodies[ha].wake_up(true);
            self.joints.get_mut(&jid).unwrap().handle = Some((lane, h, ha, hb));
        }
    }
}
