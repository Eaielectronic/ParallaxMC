use crate::prelude::*;

impl Vertex {
    pub(crate) fn brace_free(&self, world: &World, b: &Body, foot: DVec3) -> bool {
        let (bp, bq) = self.poses.now(world, b);
        let inv = bq.inverse();
        for dy in [BRACE_LOW, 1.2, 1.75] {
            for dx in [-0.3f64, 0.0, 0.3] {
                for dz in [-0.3f64, 0.0, 0.3] {
                    let w = foot + DVec3::new(dx + dx.signum() * BRACE_GAP, dy as f64, dz + dz.signum() * BRACE_GAP);
                    if self.shells[&b.id].solid(&self.shapes, inv * (w - bp).as_vec3() + b.proto.com) {
                        return false;
                    }
                }
            }
        }
        true
    }

    pub(crate) fn brace_move(&self, world: &World, b: &Body, from: DVec3, m: DVec3) -> DVec3 {
        let mut at = from;
        let mut out = DVec3::ZERO;
        let order = if m.x.abs() >= m.z.abs() { [0usize, 2] } else { [2usize, 0] };
        for axis in order {
            let step = if axis == 0 { DVec3::new(m.x, 0.0, 0.0) } else { DVec3::new(0.0, 0.0, m.z) };
            if step.length_squared() < 1e-12 {
                continue;
            }
            if self.brace_free(world, b, at + step) {
                at += step;
                out += step;
                continue;
            }
            let (mut lo, mut hi) = (0.0f64, 1.0f64);
            for _ in 0..10 {
                let mid = (lo + hi) * 0.5;
                if self.brace_free(world, b, at + step * mid) {
                    lo = mid;
                } else {
                    hi = mid;
                }
            }
            at += step * lo;
            out += step * lo;
        }
        out
    }

    pub(crate) fn emit_brace(&mut self, world: &mut World) {
        let pids: Vec<i32> = self.players.keys().copied().collect();
        for pid in pids {
            let p = &self.players[&pid];
            let carrier = p.carrier;
            let moving = p.d.length_squared() > 1e-6;
            if carrier == -1 || p.airborne || p.flags & PF_SEATED != 0 {
                let p = self.players.get_mut(&pid).unwrap();
                p.brace_now = DVec3::ZERO;
                p.u_model = DVec3::ZERO;
                p.u_hist.clear();
                continue;
            }
            let ground = !p.ride.lifting();
            let f = if p.ride.sliding() { crate::lego::ride::KEEP } else if ground { crate::lego::ride::GROUND } else { crate::lego::ride::AIR };
            let a = p.wish(ground) * if ground && p.ride.sliding() { crate::lego::ride::SLIDE_PACE } else { 1.0 };
            let free = p.u_model * f + a;
            let lag = p.lag.max(1);
            let rel: DVec3 = p.u_hist.iter().rev().take(lag.saturating_sub(1)).copied().sum();
            let foot = p.pos + p.ahead(true) + rel + p.d;
            let Some(b) = world.bodies.get(&carrier) else { continue };
            let mut ok = free;
            if self.brace_free(world, b, foot) {
                ok = self.brace_move(world, b, foot, free);
            } else {
                for axis in [0usize, 2] {
                    let unit = if axis == 0 { DVec3::X } else { DVec3::Z };
                    for sgn in [1.0f64, -1.0] {
                        let dir = unit * sgn;
                        if ok.dot(dir) > 0.0 && !self.brace_free(world, b, foot + dir * 0.05) {
                            ok -= dir * ok.dot(dir);
                        }
                    }
                }
            }
            let mut push = ok - free;
            if push.length_squared() < 1e-8 || !moving {
                push = DVec3::ZERO;
            }
            if parallaxmc_engine::diag::on() && push != DVec3::ZERO {
                parallaxmc_engine::diag::line(format!("BRACE2 {} p={} foot=({:.3},{:.3},{:.3}) a=({:.3},{:.3}) free=({:.3},{:.3}) ok=({:.3},{:.3}) push=({:.3},{:.3})", world.tick, pid, foot.x, foot.y, foot.z, a.x, a.z, free.x, free.z, ok.x, ok.z, push.x, push.z));
            }
            let p = self.players.get_mut(&pid).unwrap();
            p.brace_now = push;
            p.u_model = ok;
            p.u_hist.push_back(ok);
            while p.u_hist.len() > 32 {
                p.u_hist.pop_front();
            }
        }
    }
}
