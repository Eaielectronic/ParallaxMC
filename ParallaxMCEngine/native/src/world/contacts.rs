use super::*;

impl World {
    pub(super) fn emit_contacts(&mut self) {
        if self.watch.is_empty() {
            return;
        }
        let ids = std::mem::take(&mut self.watch);
        let dt = self.lanes[0].integration_parameters.dt.max(1e-3);
        for id in ids.iter() {
            let Some(b) = self.bodies.get(id) else { continue };
            let world = &self.lanes[b.lane];
            let col = b.collider;
            let mut pts: Vec<(DVec3, Vec3, f32, u8)> = Vec::new();
            for pair in world.narrow_phase.contact_pairs_with(col) {
                if !pair.has_any_active_contact() {
                    continue;
                }
                let first = pair.collider1 == col;
                let other = if first { pair.collider2 } else { pair.collider1 };
                let other_body = world.colliders.get(other).and_then(|c| c.parent()).is_some_and(|h| world.bodies.get(h).is_some_and(|rb| !rb.is_fixed()));
                let Some(me) = world.colliders.get(col) else { continue };
                let Some(them) = world.colliders.get(other) else { continue };
                for m in pair.manifolds() {
                    let n = if first { m.data.normal } else { -m.data.normal };
                    for c in m.points.iter() {
                        if c.dist > 0.05 {
                            continue;
                        }
                        let wp = if first { me.position() * c.local_p1 } else { them.position() * c.local_p1 };
                        pts.push((self.origin + wp.as_dvec3(), -n, c.data.impulse.abs() / dt, if other_body { 1 } else { 0 }));
                    }
                }
            }
            for ws in self.wheels.values() {
                if (ws.wheel == *id || ws.chassis == *id) && ws.contact {
                    let f = ws.load.length();
                    pts.push((self.origin + ws.ground.as_dvec3(), ws.load / f.max(1e-6), f, 0));
                }
            }
            if let Some(rb) = world.bodies.get(b.handle)
                && rb.is_sleeping() && rb.is_dynamic() && pts.iter().all(|p| p.2 <= 0.0) {
                    let up: usize = pts.iter().filter(|p| p.1.y > 0.5).count();
                    if up > 0 {
                        let share = rb.mass() * world.gravity.y.abs() / up as f32;
                        for p in pts.iter_mut() {
                            p.2 = if p.1.y > 0.5 { share * p.1.y } else { 0.0 };
                        }
                    }
                }
            pts.sort_by(|a, b| b.2.partial_cmp(&a.2).unwrap_or(std::cmp::Ordering::Equal));
            pts.truncate(24);
            let st = self.out.begin(OUT_CONTACTS);
            self.out.i32(*id);
            self.out.u16(pts.len() as u16);
            for (p, n, f, k) in pts.iter() {
                self.out.f64(p.x);
                self.out.f64(p.y);
                self.out.f64(p.z);
                self.out.f32(n.x);
                self.out.f32(n.y);
                self.out.f32(n.z);
                self.out.f32(*f);
                self.out.u8(*k);
            }
            self.out.end(st);
        }
    }

    pub(super) fn ground(&mut self, lane: usize) -> RigidBodyHandle {
        if let Some(h) = self.ground[lane] {
            return h;
        }
        let h = self.lanes[lane].insert_body(RigidBodyBuilder::fixed().build());
        self.ground[lane] = Some(h);
        h
    }
}
