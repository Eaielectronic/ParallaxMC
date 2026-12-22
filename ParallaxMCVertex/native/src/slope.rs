use crate::prelude::*;

impl Vertex {
    pub fn face_under(&self, world: &World, b: &Body, foot: DVec3) -> Option<(Vec3, f64)> {
        let (bp, bq) = self.poses.now(world, b);
        let inv = bq.inverse();
        let com = b.proto.com;
        let local = |w: DVec3| inv * (w - bp).as_vec3() + com;
        let solid = |l: Vec3| self.shells[&b.id].solid(&self.shapes, l);
        let top = foot + DVec3::new(0.0, STEEP_ABOVE, 0.0);
        if solid(local(top)) {
            return None;
        }
        let n = ((STEEP_ABOVE + STEEP_BELOW) / STEEP_STEP) as usize;
        let mut prev = local(top);
        for i in 1..=n {
            let w = top - DVec3::new(0.0, i as f64 * STEEP_STEP, 0.0);
            let l = local(w);
            if solid(l) {
                let d = l - prev;
                let mut best: Option<(usize, f32)> = None;
                for a in 0..3 {
                    let mut q = prev;
                    q[a] = l[a];
                    if solid(q) && best.is_none_or(|(_, m)| d[a].abs() > m) {
                        best = Some((a, d[a].abs()));
                    }
                }
                let a = best.map_or_else(|| (0..3).max_by(|x, y| d[*x].abs().total_cmp(&d[*y].abs())).unwrap(), |(a, _)| a);
                let mut e = Vec3::ZERO;
                e[a] = -d[a].signum();
                return Some((bq * e, w.y + STEEP_STEP * 0.5));
            }
            prev = l;
        }
        None
    }

    pub fn slope_under(&self, world: &World, b: &Body, foot: DVec3) -> Option<(Vec3, f64)> {
        let (face, y0) = self.face_under(world, b, foot)?;
        let height = |dx: f64, dz: f64| self.face_under(world, b, foot + DVec3::new(dx, 0.0, dz)).map(|(_, y)| y);
        let grad = |plus: Option<f64>, minus: Option<f64>| -> Option<f64> {
            let a = plus.map(|y| (y - y0) / STEEP_SPAN);
            let c = minus.map(|y| (y0 - y) / STEEP_SPAN);
            match (a, c) {
                (Some(a), Some(c)) if a <= 0.0 && c >= 0.0 => Some(if a.abs() > c.abs() { a } else { c }),
                (Some(a), Some(c)) if a * c <= 0.0 => Some(0.0),
                (Some(a), Some(c)) => Some(if a.abs() < c.abs() { a } else { c }),
                (None, None) => None,
                _ => Some(0.0),
            }
        };
        let gx = grad(height(STEEP_SPAN, 0.0), height(-STEEP_SPAN, 0.0));
        let gz = grad(height(0.0, STEEP_SPAN), height(0.0, -STEEP_SPAN));
        if gx.is_none() && gz.is_none() {
            return Some((face, y0));
        }
        let of_face = |c: f32| if face.y > STEEP_WALL { -(c / face.y) as f64 } else { 0.0 };
        let n = DVec3::new(-gx.unwrap_or_else(|| of_face(face.x)), 1.0, -gz.unwrap_or_else(|| of_face(face.z))).normalize().as_vec3();
        let along = face.x * n.x + face.z * n.z;
        if face.y < n.y && face.y > 0.0 && along > 0.0 {
            return Some((face, y0));
        }
        Some((n, y0))
    }

    pub(crate) fn emit_steep(&mut self, world: &mut World) {
        let tick = world.tick;
        let pids: Vec<i32> = self.players.keys().copied().collect();
        let rays = [(0.0, 0.0), (STEEP_SIDE, STEEP_SIDE), (-STEEP_SIDE, STEEP_SIDE), (STEEP_SIDE, -STEEP_SIDE), (-STEEP_SIDE, -STEEP_SIDE)];
        for pid in pids {
            let p = &self.players[&pid];
            let mut push = DVec3::ZERO;
            if self.cfg.steep && p.flags & (PF_SEATED | PF_NO_CARRY) == 0 {
                let mut ids: Vec<i32> = p.lego.iter().filter(|(_, l)| l.used + STEEP_RECENT >= tick).map(|(k, _)| *k).collect();
                if p.carrier != -1 && !ids.contains(&p.carrier) {
                    ids.push(p.carrier);
                }
                ids.retain(|id| world.bodies.get(id).is_some_and(|b| {
                    let q = self.poses.now(world, b).1;
                    ![Vec3::X, Vec3::Y, Vec3::Z].iter().any(|a| (q * *a).y.abs() >= SLIDE_LEVEL)
                }));
                let foot = p.pos + p.ahead(true) + p.d;
                let walk = DVec3::new(p.vel_s.x, 0.0, p.vel_s.z);
                let grounded = p.on_ground || p.carry_now.is_some_and(|c| !c.airborne);
                let terrain = rays.iter().any(|(dx, dz)| (0..=STEEP_TERRAIN).any(|k| world.class_at(foot + DVec3::new(*dx, -(k as f64) * 0.1 - 0.02, *dz)) == terrain::SOLID));
                let mut under: Vec<(Vec3, f64)> = Vec::new();
                let mut front: Vec<(Vec3, f64)> = Vec::new();
                let look = walk * (p.lag.max(1) as f64 + STEEP_LEAD);
                for id in &ids {
                    let Some(b) = world.bodies.get(id) else { continue };
                    for (dx, dz) in rays {
                        let off = DVec3::new(dx, 0.0, dz);
                        if let Some((nrm, y)) = self.slope_under(world, b, foot + off)
                            && y - foot.y <= STEEP_SINK && foot.y - y < STEEP_NEAR {
                                under.push((nrm, y));
                            }
                        if grounded && look.length_squared() > 1e-6
                            && let Some((nrm, y)) = self.slope_under(world, b, foot + look + off)
                                && y > foot.y + STEEP_OVER && y - foot.y <= STEEP_STEP_UP {
                                    front.push((nrm, y));
                                }
                    }
                }
                let steep = |n: &Vec3| n.y < STEEP_COS && n.y > STEEP_WALL && (n.x * n.x + n.z * n.z) > 1e-6;
                let walkable = |n: &Vec3| n.y >= STEEP_COS;
                let mut why = "";
                let mut face = Vec3::ZERO;
                let resting = grounded || under.iter().any(|(_, y)| foot.y - y <= SLIDE_REST);
                if !under.is_empty() {
                    if resting && !terrain && !under.iter().any(|(n, _)| walkable(n))
                        && let Some((n, _)) = under.iter().filter(|(n, _)| steep(n)).max_by(|a, b| a.1.total_cmp(&b.1)) {
                            let along = ((n.x * n.x + n.z * n.z) as f64).sqrt();
                            let h = DVec3::new(n.x as f64, 0.0, n.z as f64) / along;
                            let pending: f64 = p.steep_sent.iter().map(|v| v.dot(h)).sum();
                            push = h * (SLIDE_GRAVITY * along).min((STEEP_PUSH - walk.dot(h) - pending).max(0.0));
                            face = *n;
                            why = "dessous";
                        }
                } else if !front.is_empty() && !front.iter().any(|(n, _)| walkable(n))
                    && let Some((n, _)) = front.iter().filter(|(n, _)| steep(n)).min_by(|a, b| a.1.total_cmp(&b.1)) {
                        let h = DVec3::new(n.x as f64, 0.0, n.z as f64).normalize();
                        let into = -walk.dot(h);
                        if into > 0.0 {
                            push = h * into.min(STEEP_PUSH);
                            face = *n;
                            why = "devant";
                        }
                    }
                if parallaxmc_engine::diag::on() && push != DVec3::ZERO {
                    parallaxmc_engine::diag::line(format!("STEEP {} p={} foot=({:.3},{:.3},{:.3}) n=({:.3},{:.3},{:.3}) cas={} push=({:.3},{:.3}) sol={}", world.tick, pid, foot.x, foot.y, foot.z, face.x, face.y, face.z, why, push.x, push.z, grounded as u8));
                }
            }
            let p = self.players.get_mut(&pid).unwrap();
            p.steep_now = push;
            p.steep_sent.push_back(push);
            while p.steep_sent.len() > p.lag.max(1) {
                p.steep_sent.pop_front();
            }
        }
    }

    pub(crate) fn emit_calm(&mut self, world: &mut World) {
        let pids: Vec<i32> = self.players.keys().copied().collect();
        for pid in pids {
            let p = &self.players[&pid];
            let calm = if p.keys & KEYS_MOVE == 0 { p.calm_ticks.saturating_add(1) } else { 0 };
            let mut clear = false;
            let mut tested = false;
            if self.cfg.slide && p.carrier != -1 && p.flags & PF_SEATED == 0 && calm >= CALM_TICKS
                && let Some(b) = world.bodies.get(&p.carrier) {
                    let foot = p.pos + p.ahead(true) + p.d;
                    let gap = CLEAR_GAP + 2.0 * DVec3::new(p.d.x, 0.0, p.d.z).length();
                    let q = self.poses.now(world, b).1;
                    let level = [Vec3::X, Vec3::Y, Vec3::Z].iter().any(|a| (q * *a).y.abs() >= SLIDE_LEVEL);
                    tested = true;
                    clear = level && self.brace_free(world, b, foot) && [DVec3::X, DVec3::NEG_X, DVec3::Z, DVec3::NEG_Z].iter().all(|u| self.brace_free(world, b, foot + *u * gap));
                }
            let drift = {
                let n = p.trail.len();
                let m = p.vel_hist.len();
                let lag = p.lag.max(1);
                if p.carrier != -1 && m >= DRIFT_TICKS && n >= lag + DRIFT_TICKS {
                    let walked: DVec3 = p.vel_hist.iter().skip(m - DRIFT_TICKS).copied().sum();
                    let carried: DVec3 = p.trail.iter().skip(n - lag - DRIFT_TICKS).take(DRIFT_TICKS).copied().sum();
                    DVec3::new(walked.x - carried.x, 0.0, walked.z - carried.z).length() / DRIFT_TICKS as f64
                } else {
                    0.0
                }
            };
            let dropped = {
                let n = p.trail.len();
                let m = p.vel_hist.len();
                let lag = p.lag.max(1);
                if p.carrier != -1 && m >= 2 && n >= lag + 2 {
                    let dev = |i: usize| {
                        let v = p.vel_hist[m - 1 - i] - p.trail[n - 1 - lag - i];
                        DVec3::new(v.x, 0.0, v.z)
                    };
                    let (a, b) = (dev(0), dev(1));
                    a.length() > DROP_MAX && b.length() > DROP_MAX && a.dot(b) > 0.0
                } else {
                    false
                }
            };
            let drift = if dropped { drift.max(DRIFT_MAX * 2.0) } else { drift };
            if drift > DRIFT_MAX {
                clear = false;
            }
            let grounded = p.carry_now.is_some_and(|c| !c.airborne);
            let (hold, hold_v) = match world.bodies.get(&p.carrier) {
                Some(b) if self.cfg.hold && p.steep_now == DVec3::ZERO && calm >= CALM_TICKS && grounded && p.flags & PF_SEATED == 0 && p.d.length() > HOLD_MOVING => {
                    let (bp, bq) = self.poses.now(world, b);
                    let foot = p.pos + p.ahead(true) + p.d;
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
            p.hold_v = hold_v;
            p.drift = drift;
            p.calm_ticks = calm;
            p.blocked = if clear || !tested { 0 } else { p.blocked + 1 };
            p.clear = clear || (tested && p.clear && p.blocked < CLEAR_MISS && drift <= DRIFT_MAX);
        }
    }
}
