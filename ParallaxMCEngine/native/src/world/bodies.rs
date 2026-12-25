use super::*;

impl World {
    pub(crate) fn load(&mut self, r: &mut Reader) -> Result<(), String> {
        let id = r.i32()?;
        let f = Vec3::new(r.f32()?, r.f32()?, r.f32()?);
        let pt = self.to_local(DVec3::new(r.f64()?, r.f64()?, r.f64()?));
        let wake = r.u8()? != 0;
        if let Some(b) = self.bodies.get(&id) {
            let rb = &mut self.lanes[b.lane].bodies[b.handle];
            if rb.is_dynamic() {
                if wake {
                    rb.wake_up(true);
                }
                self.loads.push((id, f, pt));
            }
        }
        Ok(())
    }

    #[inline]
    pub fn to_local(&self, p: DVec3) -> Vec3 {
        (p - self.origin).as_vec3()
    }

    #[inline]
    pub fn to_world(&self, p: Vec3) -> DVec3 {
        p.as_dvec3() + self.origin
    }

    pub fn body_world_pose(&self, b: &Body) -> (DVec3, Quat) {
        let rb = &self.lanes[b.lane].bodies[b.handle];
        let p = rb.position();
        (self.to_world(p.translation), p.rotation)
    }

    pub fn create_body(&mut self, id: i32, kind: u8, flags: u8, grid_origin: DVec3, rot: Quat, voxels: &[(IVec3, u16)]) {
        let resting = self.bodies.get(&id).filter(|b| self.lanes[b.lane].bodies[b.handle].is_sleeping() || b.frozen_sleeping).map(|b| (b.grid.clone(), b.settled, b.calm, b.rest, b.frozen_sleeping));
        if !self.origin_set {
            self.origin = (grid_origin / 16.0).floor() * 16.0;
            self.origin_set = true;
        }
        let (proto, grid, samples, weight) = bake(voxels, &self.materials, kind, flags);
        let com_world = grid_origin + (rot * proto.com).as_dvec3();
        let lp = self.to_local(com_world);
        let grown = resting.as_ref().is_some_and(|r| grew(&r.0, &grid));
        if self.reshape(id, &proto, lp, rot, grown) {
            let mut radius = 0.0f32;
            for (v, _) in voxels {
                radius = radius.max((v.as_vec3() + Vec3::splat(0.5) - proto.com).length() + 0.87);
            }
            let b = self.bodies.get_mut(&id).unwrap();
            b.proto = proto;
            b.grid = grid;
            b.samples = samples;
            b.probes.clear();
            b.sample_weight = weight;
            b.voxel_count = voxels.len() as u32;
            b.radius = radius;
            b.prev_pos = com_world;
            b.prev_rot = rot;
            b.rest_pos = com_world;
            b.rest_rot = rot;
            b.heaped = false;
            b.info_sent = false;
            b.sent_state = u8::MAX;
            b.sent_pos = DVec3::splat(f64::NAN);
            if !grown {
                b.settled = false;
            }
            return;
        }
        self.remove_body(id);
        let lane = 0;
        let mut rb = rigid_builder(&proto, lp, rot).build();
        if grown {
            rb.sleep();
        }
        let handle = self.lanes[lane].insert_body(rb);
        let collider = self.lanes[lane].insert_collider(collider_builder(&proto), Some(handle));
        let mut radius = 0.0f32;
        for (v, _) in voxels {
            let c = v.as_vec3() + Vec3::splat(0.5) - proto.com;
            radius = radius.max(c.length() + 0.87);
        }
        let body = Body {
            id,
            proto,
            grid,
            samples,
            sample_weight: weight,
            voxel_count: voxels.len() as u32,
            lane,
            handle,
            collider,
            tier: 0,
            waiting: false,
            force: Vec3::ZERO,
            torque: Vec3::ZERO,
            linear_damping: 0.0,
            angular_damping: 0.0,
            gravity_scale: 1.0,
            sent_pos: DVec3::splat(f64::NAN),
            sent_rot: Quat::IDENTITY,
            sent_state: 255,
            info_sent: false,
            prev_pos: com_world,
            prev_rot: rot,
            radius,
            frozen_sleeping: false,
            want_vel: None,
            probes: Vec::new(),
            settled: false,
            calm: 0,
            heaped: false,
            rest: 0,
            rest_pos: com_world,
            rest_rot: rot,
            born: self.tick,
            extra_mass: (0.0, None),
            aero: None,
            hull: None,
        };
        let mut body = body;
        if let (true, Some((_, settled, calm, rest, frozen))) = (grown, resting) {
            body.settled = settled;
            body.calm = calm;
            body.rest = rest;
            body.frozen_sleeping = frozen;
        }
        self.bodies.insert(id, body);
        self.members_changed = true;
    }

    pub(super) fn balance_masses(&mut self) {
        let ratio = MASS_RATIO;
        let mut need: HashMap<i32, f32> = HashMap::new();
        for (jid, j) in self.joints.iter() {
            if j.b < 0 || self.wheels.contains_key(jid) {
                continue;
            }
            let (Some(a), Some(b)) = (self.bodies.get(&j.a), self.bodies.get(&j.b)) else { continue };
            if a.proto.kind != KIND_DYNAMIC || b.proto.kind != KIND_DYNAMIC {
                continue;
            }
            let ma = a.proto.mass.mass();
            let mb = b.proto.mass.mass();
            let (light, lm, hm) = if ma < mb { (j.a, ma, mb) } else { (j.b, mb, ma) };
            let want = (hm / ratio - lm).max(0.0);
            let e = need.entry(light).or_insert(0.0);
            if want > *e {
                *e = want;
            }
        }
        for (id, b) in self.bodies.iter_mut() {
            let want = need.get(id).copied().unwrap_or(0.0);
            if b.extra_mass.0 == want && (want == 0.0 || b.extra_mass.1 == Some(b.handle)) {
                continue;
            }
            if let Some(rb) = self.lanes[b.lane].bodies.get_mut(b.handle) {
                rb.set_additional_mass(want, true);
            }
            b.extra_mass = (want, Some(b.handle));
        }
    }

    fn reshape(&mut self, id: i32, proto: &Proto, lp: Vec3, rot: Quat, grown: bool) -> bool {
        let Some(b) = self.bodies.get(&id) else { return false };
        if b.proto.kind != proto.kind || b.proto.flags != proto.flags {
            return false;
        }
        let (lane, handle, collider) = (b.lane, b.handle, b.collider);
        self.bodies.get_mut(&id).unwrap().hull = None;
        let b = &self.bodies[&id];
        if !grown {
            let (lo, hi) = self.world_aabb(b, 0.6);
            self.unsettle_near(lo, hi, "voisin-retire");
        }
        let gone: Vec<i32> = self.joints.iter().filter(|(_, j)| j.a == id || j.b == id).map(|(k, _)| *k).collect();
        for jid in gone {
            self.remove_joint(jid);
        }
        let w = &mut self.lanes[lane];
        let co = &mut w.colliders[collider];
        co.set_shape(proto.shape.clone());
        co.set_position_wrt_parent(Pose::from_translation(-proto.com) * proto.offset);
        co.set_mass_properties(proto.mass.transform_by(&proto.offset.inverse()));
        co.set_friction(proto.friction);
        co.set_restitution(proto.restitution);
        let rb = &mut w.bodies[handle];
        let sleeping = rb.is_sleeping();
        rb.set_position(Pose::from_parts(lp, rot), !grown);
        rb.recompute_mass_properties_from_colliders(&w.colliders);
        if grown && sleeping {
            rb.sleep();
        }
        true
    }

    pub fn remove_body(&mut self, id: i32) {
        let gone: Vec<i32> = self.joints.iter().filter(|(_, j)| j.a == id || j.b == id).map(|(k, _)| *k).collect();
        for jid in gone {
            self.remove_joint(jid);
        }
        if let Some(b) = self.bodies.get(&id) {
            let (lo, hi) = self.world_aabb(b, 0.6);
            self.unsettle_near(lo, hi, "voisin-retire");
        }
        if let Some(b) = self.bodies.remove(&id) {
            self.members_changed = true;
            self.lanes[b.lane].remove_body_with_colliders(b.handle, true);
            self.removed.push(id);
        }
    }

    pub(super) fn teleport_body(&mut self, id: i32, grid_origin: DVec3, rot: Quat) {
        self.unsettle(id);
        let Some(b) = self.bodies.get(&id) else { return };
        let com_world = grid_origin + (rot * b.proto.com).as_dvec3();
        let lp = self.to_local(com_world);
        let rb = &mut self.lanes[b.lane].bodies[b.handle];
        rb.set_position(Pose::from_parts(lp, rot), true);
        rb.set_linvel(Vec3::ZERO, true);
        rb.set_angvel(Vec3::ZERO, true);
    }

    pub(super) fn rebuild_at(&mut self, id: i32, at: DVec3, rot: Quat) {
        let lp = self.to_local(at);
        let Some(b) = self.bodies.get_mut(&id) else { return };
        self.lanes[b.lane].remove_body_with_colliders(b.handle, true);
        let rb = rigid_builder(&b.proto, lp, rot)
            .linear_damping(b.linear_damping)
            .angular_damping(b.angular_damping)
            .gravity_scale(b.gravity_scale)
            .build();
        let handle = self.lanes[b.lane].insert_body(rb);
        let collider = self.lanes[b.lane].insert_collider(collider_builder(&b.proto), Some(handle));
        b.handle = handle;
        b.collider = collider;
        b.heaped = false;
        b.prev_pos = at;
        b.prev_rot = rot;
    }

    pub(super) fn migrate(&mut self, id: i32, lane: usize) {
        let Some(b) = self.bodies.get_mut(&id) else { return };
        if b.lane == lane {
            return;
        }
        let old = &self.lanes[b.lane].bodies[b.handle];
        let pose = *old.position();
        let lin = old.linvel();
        let ang = old.angvel();
        let sleeping = old.is_sleeping();
        self.lanes[b.lane].remove_body_with_colliders(b.handle, true);
        let mut rb = rigid_builder(&b.proto, pose.translation, pose.rotation)
            .linvel(lin)
            .angvel(ang)
            .linear_damping(b.linear_damping)
            .angular_damping(b.angular_damping)
            .gravity_scale(b.gravity_scale)
            .build();
        if sleeping {
            rb.sleep();
        }
        let handle = self.lanes[lane].insert_body(rb);
        let collider = self.lanes[lane].insert_collider(collider_builder(&b.proto), Some(handle));
        b.lane = lane;
        b.handle = handle;
        b.collider = collider;
        b.heaped = false;
    }

    pub(super) fn world_aabb(&self, b: &Body, margin: f64) -> (DVec3, DVec3) {
        let aabb = self.lanes[b.lane].colliders[b.collider].compute_aabb();
        let v = self.lanes[b.lane].bodies[b.handle].linvel().length() as f64 * 0.2;
        let m = DVec3::splat(margin + v);
        (self.to_world(aabb.mins) - m, self.to_world(aabb.maxs) + m)
    }
}

fn grew(old: &crate::body::Grid, new: &crate::body::Grid) -> bool {
    for y in 0..old.size.y {
        for z in 0..old.size.z {
            for x in 0..old.size.x {
                let v = old.min + IVec3::new(x, y, z);
                if old.get(v) & crate::body::SOLID != 0 && new.get(v) & crate::body::SOLID == 0 {
                    return false;
                }
            }
        }
    }
    true
}
