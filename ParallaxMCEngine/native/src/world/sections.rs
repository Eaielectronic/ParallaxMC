use super::*;

impl World {
    pub(super) fn terrain_needs(&mut self) {
        let mut settle: Vec<i32> = Vec::new();
        let mut budget = self.cfg.max_requests;
        let tick = self.tick;
        let mut need: Vec<IVec3> = Vec::new();
        for i in 0..self.order.len() {
            let id = self.order[i];
            let b = &self.bodies[&id];
            let enabled_tier = b.tier != 2;
            let rb = &self.lanes[b.lane].bodies[b.handle];
            let dynamic = rb.is_dynamic();
            let resting = rb.is_sleeping() && rb.linvel().length_squared() < 1e-6;
            let mut waiting = false;
            let kin_moving = rb.is_kinematic() && b.want_vel.is_some_and(|(l, a)| l.length_squared() + a.length_squared() > 1e-12);
            if enabled_tier && ((dynamic && !(resting && !b.waiting)) || kin_moving) {
                let aabb = self.lanes[b.lane].colliders[b.collider].compute_aabb();
                let dt = if b.lane == 0 { 0.05 } else { 0.05 * self.cfg.slow_period as f32 };
                let margin = 1.5 + rb.linvel().length() * dt * 3.0;
                let mins = self.to_world(aabb.mins - Vec3::splat(margin));
                let maxs = self.to_world(aabb.maxs + Vec3::splat(margin));
                let smin = (mins / 16.0).floor().as_ivec3();
                let smax = (maxs / 16.0).floor().as_ivec3();
                need.clear();
                for sy in smin.y..=smax.y {
                    for sz in smin.z..=smax.z {
                        for sx in smin.x..=smax.x {
                            need.push(IVec3::new(sx, sy, sz));
                        }
                    }
                }
                for key in need.iter() {
                    if let Some(s) = self.sections.get_mut(key) {
                        s.last_used = tick;
                    } else {
                        waiting = true;
                        let due = match self.requested.get(key) {
                            Some(t) => tick.wrapping_sub(*t) > 40,
                            None => true,
                        };
                        if due && budget > 0 {
                            budget -= 1;
                            self.requested.insert(*key, tick);
                            let s = self.out.begin(OUT_SECTION_REQ);
                            self.out.i32(key.x);
                            self.out.i32(key.y);
                            self.out.i32(key.z);
                            self.out.end(s);
                        }
                    }
                }
            } else if enabled_tier && dynamic && tick.is_multiple_of(20) {
                let aabb = self.lanes[b.lane].colliders[b.collider].compute_aabb();
                let mins = self.to_world(aabb.mins - Vec3::splat(1.5));
                let maxs = self.to_world(aabb.maxs + Vec3::splat(1.5));
                let smin = (mins / 16.0).floor().as_ivec3();
                let smax = (maxs / 16.0).floor().as_ivec3();
                for sy in smin.y..=smax.y {
                    for sz in smin.z..=smax.z {
                        for sx in smin.x..=smax.x {
                            if let Some(s) = self.sections.get_mut(&IVec3::new(sx, sy, sz)) {
                                s.last_used = tick;
                            }
                        }
                    }
                }
            }
            let b = self.bodies.get_mut(&id).unwrap();
            let waiting = waiting && dynamic;
            b.waiting = waiting;
            if dynamic && !waiting && !b.settled && enabled_tier {
                b.settled = true;
                settle.push(id);
            }
            let rb = &mut self.lanes[b.lane].bodies[b.handle];
            let enabled = b.tier != 2 && !waiting;
            if rb.is_enabled() != enabled {
                rb.set_enabled(enabled);
                if enabled && b.frozen_sleeping {
                    rb.sleep();
                }
            }
            if b.tier != 2 && !rb.is_sleeping() {
                b.frozen_sleeping = false;
            }
        }
        for id in settle {
            if self.joints.values().any(|j| j.a == id || j.b == id) {
                continue;
            }
            let (pos, rot) = self.body_world_pose(&self.bodies[&id]);
            if let Some(at) = self.free_spot(id, pos, rot) {
                self.rebuild_at(id, at, rot);
            }
        }
    }

    pub(super) fn insert_section(&mut self, key: IVec3, mut sec: Section) {
        self.requested.remove(&key);
        let tick = self.tick;
        if let Some(old) = self.sections.get_mut(&key) {
            if old.uniform == sec.uniform && old.classes == sec.classes {
                old.last_used = tick;
                return;
            }
        }
        self.drop_section(key);
        let base = self.to_local(key.as_dvec3() * 16.0);
        for lane in 0..2 {
            for shape in sec.shapes.iter() {
                let off = if Section::is_full_cuboid(shape) { Vec3::splat(8.0) } else { Vec3::ZERO };
                let c = ColliderBuilder::new(shape.clone()).translation(base + off).friction(0.8).collision_groups(terrain_groups()).build();
                let h = self.lanes[lane].insert_collider(c, None);
                sec.colliders[lane].push(h);
            }
        }
        self.sections.insert(key, sec);
        let lo = key.as_dvec3() * 16.0 - DVec3::splat(1.0);
        let hi = lo + DVec3::splat(18.0);
        let ids: Vec<i32> = self.bodies.keys().copied().collect();
        let mut woken: Vec<i32> = Vec::new();
        for id in ids {
            let b = &self.bodies[&id];
            let aabb = self.lanes[b.lane].colliders[b.collider].compute_aabb();
            let mn = self.to_world(aabb.mins);
            let mx = self.to_world(aabb.maxs);
            let near = mx.x >= lo.x && mn.x <= hi.x && mx.y >= lo.y && mn.y <= hi.y && mx.z >= lo.z && mn.z <= hi.z;
            if b.waiting || near {
                let (lane, handle) = (b.lane, b.handle);
                if self.lanes[lane].bodies[handle].is_sleeping() {
                    woken.push(id);
                }
                self.lanes[lane].bodies[handle].wake_up(true);
            }
        }
        self.unsettle_near(lo, hi, "terrain");
        if crate::diag::on() {
            crate::diag::line(format!("SEC+ {} key=({},{},{}) reveille={:?}", self.tick, key.x, key.y, key.z, woken));
        }
    }

    pub(super) fn drop_section(&mut self, key: IVec3) {
        if crate::diag::on() && self.sections.contains_key(&key) {
            crate::diag::line(format!("SEC- {} key=({},{},{}) drop", self.tick, key.x, key.y, key.z));
        }
        if let Some(sec) = self.sections.remove(&key) {
            for lane in 0..2 {
                for h in sec.colliders[lane].iter() {
                    self.lanes[lane].remove_collider(*h);
                }
            }
            let lo = key.as_dvec3() * 16.0 - DVec3::splat(1.0);
            let hi = lo + DVec3::splat(18.0);
            for b in self.bodies.values() {
                let rb = &self.lanes[b.lane].bodies[b.handle];
                if !rb.is_dynamic() || b.tier == 2 {
                    continue;
                }
                let aabb = self.lanes[b.lane].colliders[b.collider].compute_aabb();
                let mn = self.to_world(aabb.mins);
                let mx = self.to_world(aabb.maxs);
                if mx.x < lo.x || mn.x > hi.x || mx.y < lo.y || mn.y > hi.y || mx.z < lo.z || mn.z > hi.z {
                    continue;
                }
                self.lanes[b.lane].bodies[b.handle].wake_up(true);
            }
        }
    }

    pub(super) fn evict_sections(&mut self) {
        if !self.tick.is_multiple_of(20) {
            return;
        }
        let ttl = self.cfg.section_ttl;
        let tick = self.tick;
        let old: Vec<IVec3> = self.sections.iter().filter(|(_, s)| tick.wrapping_sub(s.last_used) > ttl).map(|(k, _)| *k).collect();
        for k in old {
            if crate::diag::on() {
                let age = tick.wrapping_sub(self.sections[&k].last_used);
                crate::diag::line(format!("SEC- {} key=({},{},{}) evict age={}", self.tick, k.x, k.y, k.z, age));
            }
            let s = self.out.begin(OUT_SECTION_EVICT);
            self.out.i32(k.x);
            self.out.i32(k.y);
            self.out.i32(k.z);
            self.out.end(s);
            if let Some(sec) = self.sections.remove(&k) {
                for lane in 0..2 {
                    for h in sec.colliders[lane].iter() {
                        self.lanes[lane].remove_collider(*h);
                    }
                }
            }
        }
        self.requested.retain(|_, t| tick.wrapping_sub(*t) < 200);
    }

    #[inline]
    pub fn class_at(&self, w: DVec3) -> u8 {
        let b = w.floor().as_ivec3();
        let key = IVec3::new(b.x >> 4, b.y >> 4, b.z >> 4);
        match self.sections.get(&key) {
            Some(s) => s.class(b.x & 15, b.y & 15, b.z & 15),
            None => terrain::AIR,
        }
    }
}
