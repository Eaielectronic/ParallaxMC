use crate::contact::{self, Pill, Solid};
use crate::prelude::*;

const LOW: f64 = 0.65;
const HIGH: f64 = 1.75;
const GAP: f64 = 0.1;
const GAP_STEP: f64 = 0.01;
const GAP_STEPS: i32 = 30;

pub(crate) fn chest(gap: f64) -> Pill {
    Pill { side: 0.3 + gap, low: LOW, high: HIGH }
}

impl Vertex {
    pub(crate) fn emit_brace(&mut self, world: &mut World) {
        let pids: Vec<i32> = self.players.keys().copied().collect();
        for pid in pids {
            let p = &self.players[&pid];
            let carrier = p.carrier;
            let moving = (p.now.along() * DVec3::new(1.0, 0.0, 1.0)).length_squared() > 1e-6;
            if carrier == -1 || p.airborne || p.flags & PF_SEATED != 0 {
                let p = self.players.get_mut(&pid).unwrap();
                p.now.brace = DVec3::ZERO;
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
            let foot = p.foot() + rel;
            let Some(b) = world.bodies.get(&carrier) else { continue };
            let solid = Solid { frame: self.shown(world, b), ..self.solid_of(world, b) };
            let ok = match (0..=GAP_STEPS).map(|k| chest(GAP - GAP_STEP * k as f64)).find(|c| !solid.overlaps(*c, foot)) {
                Some(body) => (contact::slide(&[solid], body, foot, free).0 - foot) * DVec3::new(1.0, 0.0, 1.0),
                None => free,
            };
            let mut push = ok - free;
            if push.length_squared() < 1e-8 || !moving {
                push = DVec3::ZERO;
            }
            if parallaxmc_engine::diag::on() && push != DVec3::ZERO {
                parallaxmc_engine::diag::line(format!("BRACE2 {} p={} foot=({:.3},{:.3},{:.3}) a=({:.3},{:.3}) free=({:.3},{:.3}) ok=({:.3},{:.3}) push=({:.3},{:.3})", world.tick, pid, foot.x, foot.y, foot.z, a.x, a.z, free.x, free.z, ok.x, ok.z, push.x, push.z));
            }
            let p = self.players.get_mut(&pid).unwrap();
            p.now.brace = push;
            p.u_model = ok;
            p.u_hist.push_back(ok);
            while p.u_hist.len() > 32 {
                p.u_hist.pop_front();
            }
        }
    }
}
