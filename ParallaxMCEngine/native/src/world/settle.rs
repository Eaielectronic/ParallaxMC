use super::*;

const SETTLE_VOXELS: u32 = 8;
const SETTLE_EVERY: u32 = 10;
const BUMP_SPEED: f32 = 1.0;
const PUSH_SPEED: f32 = 0.6;
const PUSH_NORMAL: f32 = 0.6;
const SPIN_EPS: f32 = 1e-3;
const NEIGHBOUR_LIN: f32 = 0.5;
const NEIGHBOUR_ANG: f32 = 1.0;

impl World {
    pub fn unsettle(&mut self, id: i32) {
        self.unsettle_for(id, "appel");
    }

    fn unsettle_for(&mut self, id: i32, why: &str) {
        let Some(b) = self.bodies.get_mut(&id) else { return };
        if !b.heaped {
            return;
        }
        b.heaped = false;
        b.calm = 0;
        let rb = &mut self.lanes[b.lane].bodies[b.handle];
        rb.set_body_type(RigidBodyType::Dynamic, true);
        rb.wake_up(true);
        if crate::diag::on() {
            crate::diag::line(format!("UNSETTLE {} id={} raison={}", self.tick, id, why));
        }
    }

    pub(super) fn keep_heaps_asleep(&mut self) {
        for id in self.live.iter() {
            let b = &self.bodies[id];
            if b.heaped {
                let rb = &mut self.lanes[b.lane].bodies[b.handle];
                if !rb.is_sleeping() {
                    rb.sleep();
                }
            }
        }
    }

    pub(super) fn unsettle_near(&mut self, lo: DVec3, hi: DVec3, why: &str) {
        let hit: Vec<i32> = self.bodies.iter().filter(|(_, b)| {
            if !b.heaped {
                return false;
            }
            let (blo, bhi) = self.world_aabb(b, 0.0);
            blo.x <= hi.x && bhi.x >= lo.x && blo.y <= hi.y && bhi.y >= lo.y && blo.z <= hi.z && bhi.z >= lo.z
        }).map(|(id, _)| *id).collect();
        for id in hit {
            self.unsettle_for(id, why);
        }
    }

    pub(super) fn settle_heaps(&mut self, proxies: &HashSet<RigidBodyHandle>) {
        let mut bumped = self.bumped(proxies);
        bumped.extend(self.swept_by_kinematics().into_iter().map(|id| (id, "plateforme")));
        for (id, why) in bumped {
            self.unsettle_for(id, why);
        }
        let jointed: HashSet<i32> = self.joints.values().flat_map(|j| [j.a, j.b]).collect();
        let mut still: Vec<i32> = Vec::new();
        for &id in &self.live {
            let b = &self.bodies[&id];
            if b.heaped || b.tier == 2 || b.waiting || !(self.tick + id as u32).is_multiple_of(SETTLE_EVERY) || b.voxel_count > SETTLE_VOXELS || jointed.contains(&id) || b.aero.is_some() {
                continue;
            }
            let rb = &self.lanes[b.lane].bodies[b.handle];
            if rb.is_dynamic() && (rb.is_sleeping() || b.calm >= super::solve::CALM_TICKS) {
                still.push(id);
            }
        }
        if still.is_empty() {
            return;
        }
        let index = self.handle_index();
        let ready: Vec<i32> = still.into_iter().filter(|id| {
            let b = &self.bodies[id];
            Self::in_heap(&self.lanes[b.lane], b.collider, b.lane, &index, &self.bodies)
        }).collect();
        for id in ready {
            let b = self.bodies.get_mut(&id).unwrap();
            b.heaped = true;
            let rb = &mut self.lanes[b.lane].bodies[b.handle];
            rb.set_body_type(RigidBodyType::Fixed, false);
            rb.sleep();
            if crate::diag::on() {
                crate::diag::line(format!("SETTLE {} id={}", self.tick, id));
            }
        }
    }

    fn handle_index(&self) -> HashMap<(usize, RigidBodyHandle), i32> {
        self.live.iter().map(|id| {
            let b = &self.bodies[id];
            ((b.lane, b.handle), *id)
        }).collect()
    }

    fn bumped(&self, proxies: &HashSet<RigidBodyHandle>) -> Vec<(i32, &'static str)> {
        let mut hits: Vec<(usize, ColliderHandle, &'static str)> = Vec::new();
        for &id in &self.live {
            let b = &self.bodies[&id];
            if b.heaped {
                continue;
            }
            let rb = &self.lanes[b.lane].bodies[b.handle];
            if rb.is_dynamic() && !rb.is_sleeping() && rb.linvel().length() + rb.angvel().length() * b.radius.max(0.5) > BUMP_SPEED {
                hits.push((b.lane, b.collider, "choc"));
                if crate::diag::on() {
                    crate::diag::line(format!("BUMP {} id={} lv={:.3} av={:.3} vox={}", self.tick, id, rb.linvel().length(), rb.angvel().length(), b.voxel_count));
                }
            }
        }
        for &h in proxies {
            let Some(rb) = self.lanes[0].bodies.get(h) else { continue };
            let v = rb.linvel();
            if Vec3::new(v.x, 0.0, v.z).length() > PUSH_SPEED {
                for &c in rb.colliders() {
                    hits.push((0, c, "joueur"));
                }
            }
        }
        if hits.is_empty() {
            return Vec::new();
        }
        let index = self.handle_index();
        let mut out = Vec::new();
        for (lane, collider, why) in hits {
            let w = &self.lanes[lane];
            for pair in w.narrow_phase.contact_pairs_with(collider) {
                if !pair.has_any_active_contact() {
                    continue;
                }
                if why == "joueur" && !pair.manifolds().iter().any(|m| m.data.normal.y.abs() < PUSH_NORMAL && !m.points.is_empty()) {
                    continue;
                }
                let other = if pair.collider1 == collider { pair.collider2 } else { pair.collider1 };
                let Some(h) = w.colliders.get(other).and_then(|c| c.parent()) else {
                    continue;
                };
                if let Some(oid) = index.get(&(lane, h))
                    && self.bodies[oid].heaped {
                        out.push((*oid, why));
                    }
            }
        }
        out
    }

    fn swept_by_kinematics(&self) -> Vec<i32> {
        let movers: Vec<(DVec3, DVec3)> = self.live.iter().filter_map(|id| {
            let b = &self.bodies[id];
            let rb = &self.lanes[b.lane].bodies[b.handle];
            (rb.is_kinematic() && (rb.linvel().length() > SPIN_EPS || rb.angvel().length() > SPIN_EPS)).then(|| self.world_aabb(b, 0.1))
        }).collect();
        if movers.is_empty() {
            return Vec::new();
        }
        self.live.iter().copied().filter(|id| {
            let b = &self.bodies[id];
            if !b.heaped {
                return false;
            }
            let (lo, hi) = self.world_aabb(b, 0.0);
            movers.iter().any(|(mlo, mhi)| lo.x <= mhi.x && hi.x >= mlo.x && lo.y <= mhi.y && hi.y >= mlo.y && lo.z <= mhi.z && hi.z >= mlo.z)
        }).collect()
    }

    fn in_heap(w: &PhysicsWorld, collider: ColliderHandle, lane: usize, index: &HashMap<(usize, RigidBodyHandle), i32>, bodies: &HashMap<i32, Body, impl std::hash::BuildHasher>) -> bool {
        let mut neighbours = 0;
        for pair in w.narrow_phase.contact_pairs_with(collider) {
            if !pair.has_any_active_contact() {
                continue;
            }
            let other = if pair.collider1 == collider { pair.collider2 } else { pair.collider1 };
            let Some(h) = w.colliders.get(other).and_then(|c| c.parent()) else {
                continue;
            };
            let Some(oid) = index.get(&(lane, h)) else {
                if w.bodies[h].is_fixed() {
                    continue;
                }
                return false;
            };
            let ob = &bodies[oid];
            let orb = &w.bodies[h];
            if ob.heaped {
                neighbours += 1;
                continue;
            }
            if !orb.is_dynamic() || ob.voxel_count > SETTLE_VOXELS || !(orb.is_sleeping() || orb.linvel().length() < NEIGHBOUR_LIN && orb.angvel().length() < NEIGHBOUR_ANG) {
                return false;
            }
            neighbours += 1;
        }
        neighbours > 0
    }
}
