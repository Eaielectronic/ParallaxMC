use super::*;

impl World {
    pub(super) fn emit_bodies(&mut self, slow_now: bool) {
        for i in 0..self.order.len() {
            let id = self.order[i];
            let b = &self.bodies[&id];
            if b.tier == 2 && b.sent_state == STATE_FROZEN && b.info_sent {
                continue;
            }
            let rb = &self.lanes[b.lane].bodies[b.handle];
            let state = if b.tier == 2 {
                STATE_FROZEN
            } else if b.waiting {
                STATE_WAITING
            } else if rb.is_sleeping() {
                STATE_SLEEPING
            } else if b.tier == 1 {
                STATE_SLOW
            } else {
                STATE_AWAKE
            };
            let pose = *rb.position();
            let lin = rb.linvel();
            let ang = rb.angvel();
            let wp = self.to_world(pose.translation);
            let q = pose.rotation;
            let info = !b.info_sent;
            let moved = b.sent_pos.is_nan() || b.sent_pos.distance_squared(wp) > 1e-9 || b.sent_rot.dot(q).abs() < 1.0 - 1e-9;
            let due = state != b.sent_state || (moved && (b.tier == 0 || slow_now));
            if info {
                let s = self.out.begin(OUT_BODY_INFO);
                self.out.i32(id);
                self.out.f32(b.proto.com.x);
                self.out.f32(b.proto.com.y);
                self.out.f32(b.proto.com.z);
                self.out.f32(b.proto.mass.mass());
                self.out.u32(b.voxel_count);
                self.out.f32(b.radius);
                self.out.end(s);
            }
            if due || info {
                let s = self.out.begin(OUT_BODY_POSE);
                self.out.i32(id);
                self.out.f64(wp.x);
                self.out.f64(wp.y);
                self.out.f64(wp.z);
                self.out.f32(q.x);
                self.out.f32(q.y);
                self.out.f32(q.z);
                self.out.f32(q.w);
                self.out.f32(lin.x);
                self.out.f32(lin.y);
                self.out.f32(lin.z);
                self.out.f32(ang.x);
                self.out.f32(ang.y);
                self.out.f32(ang.z);
                self.out.u8(state);
                self.out.end(s);
            }
            let b = self.bodies.get_mut(&id).unwrap();
            b.info_sent = true;
            if due || info {
                b.sent_pos = wp;
                b.sent_rot = q;
                b.sent_state = state;
            }
        }
    }
}
