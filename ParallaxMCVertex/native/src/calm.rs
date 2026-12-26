use crate::prelude::*;

const CALM_TICKS: u32 = 8;
const CLEAR_GAP: f64 = 0.25;
const CLEAR_MISS: u32 = 3;
const DRIFT_TICKS: usize = 10;
const DRIFT_MAX: f64 = 0.06;
const DROP_MAX: f64 = 0.1;
const KEYS_MOVE: u8 = KEY_FORWARD | KEY_BACK | KEY_LEFT | KEY_RIGHT;
const HOLD_GAIN: f64 = 0.1;
const HOLD_MAX: f64 = 0.05;
const HOLD_RESET: f64 = 0.8;
const HOLD_MOVING: f64 = 0.01;

impl Player {
    fn slip(&self) -> f64 {
        let (n, m, lag) = (self.trail.len(), self.vel_hist.len(), self.lag.max(1));
        if self.carrier == -1 || m < DRIFT_TICKS || n < lag + DRIFT_TICKS {
            return 0.0;
        }
        let slip = |i: usize| (self.vel_hist[m - 1 - i] - self.trail[n - 1 - lag - i]) * DVec3::new(1.0, 0.0, 1.0);
        let mean = (0..DRIFT_TICKS).map(slip).sum::<DVec3>().length() / DRIFT_TICKS as f64;
        let (a, b) = (slip(0), slip(1));
        let dropped = a.length() > DROP_MAX && b.length() > DROP_MAX && a.dot(b) > 0.0;
        if dropped { mean.max(DRIFT_MAX * 2.0) } else { mean }
    }
}

impl Vertex {
    pub(crate) fn emit_calm(&mut self, world: &mut World) {
        let pids: Vec<i32> = self.players.keys().copied().collect();
        for pid in pids {
            let p = &self.players[&pid];
            let calm = if p.keys & KEYS_MOVE == 0 { p.calm_ticks.saturating_add(1) } else { 0 };
            let mut clear = false;
            let mut tested = false;
            if self.cfg.slide && p.carrier != -1 && p.flags & PF_SEATED == 0 && calm >= CALM_TICKS
                && let Some(b) = world.bodies.get(&p.carrier) {
                    let foot = self.arrival(p);
                    let gap = CLEAR_GAP + 2.0 * DVec3::new(p.now.along().x, 0.0, p.now.along().z).length();
                    let q = self.poses.now(world, b).1;
                    let level = [Vec3::X, Vec3::Y, Vec3::Z].iter().any(|a| (q * *a).y.abs() >= SLIDE_LEVEL);
                    tested = true;
                    clear = level && !self.solid_of(world, b).overlaps(crate::brace::chest(gap), foot);
                }
            let drift = p.slip();
            if drift > DRIFT_MAX {
                clear = false;
            }
            let grounded = p.now.carry.is_some_and(|c| !c.airborne);
            let (hold, hold_v) = match world.bodies.get(&p.carrier) {
                Some(b) if self.cfg.hold && p.now.steep == DVec3::ZERO && calm >= CALM_TICKS && grounded && p.flags & PF_SEATED == 0 && p.now.along().length() > HOLD_MOVING => {
                    let (bp, bq) = self.poses.now(world, b);
                    let foot = self.arrival(p);
                    let local = bq.inverse() * (foot - bp).as_vec3();
                    match p.hold {
                        Some((id, a)) if id == p.carrier => {
                            let err = bp + (bq * a).as_dvec3() - foot;
                            let err = DVec3::new(err.x, 0.0, err.z);
                            if err.length() > HOLD_RESET {
                                (Some((p.carrier, local)), DVec3::ZERO)
                            } else {
                                let v = err * HOLD_GAIN;
                                (Some((id, a)), if v.length() > HOLD_MAX { v.normalize() * HOLD_MAX } else { v })
                            }
                        }
                        _ => (Some((p.carrier, local)), DVec3::ZERO),
                    }
                }
                _ => (None, DVec3::ZERO),
            };
            let p = self.players.get_mut(&pid).unwrap();
            p.hold = hold;
            p.now.hold = hold_v;
            p.drift = drift;
            p.calm_ticks = calm;
            p.blocked = if clear || !tested { 0 } else { p.blocked + 1 };
            p.clear = clear || (tested && p.clear && p.blocked < CLEAR_MISS && drift <= DRIFT_MAX);
        }
    }
}
