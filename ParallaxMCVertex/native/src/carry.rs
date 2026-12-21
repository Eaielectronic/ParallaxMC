use crate::prelude::*;

impl Vertex {
    pub(crate) fn emit_carry(&mut self, world: &mut World) {
        let mut carried: Vec<(i32, DVec3, bool, i32, bool)> = Vec::new();
        for p in self.players.values_mut() {
            p.d = DVec3::ZERO;
            p.supported = false;
            p.carry_now = None;
            p.push_now = None;
            p.lift_now = None;
        }
        for (pid, p) in self.players.iter() {
            if p.carrier == -1 {
                continue;
            }
            let Some(b) = world.bodies.get(&p.carrier) else { continue };
            let (np, nq) = world.body_world_pose(b);
            let nw = np + (nq * (p.local - b.proto.com)).as_dvec3();
            let ow = b.prev_pos + (b.prev_rot * (p.local - b.proto.com)).as_dvec3();
            let mut d = nw - ow;
            if p.lift > 0.0 {
                d += (nq * Vec3::Y).as_dvec3() * p.lift as f64;
            }
            let dyaw = yaw_delta_degrees(nq * b.prev_rot.inverse());
            let mut flags = 0u8;
            if p.airborne {
                flags |= 1;
            }
            if p.lift > 0.0 {
                flags |= 2;
            }
            if p.landed {
                flags |= 4;
            }
            carried.push((*pid, d, !p.airborne, p.carrier, p.airborne));
            let s = world.out.begin(OUT_CARRY);
            world.out.i32(*pid);
            world.out.i32(p.carrier);
            world.out.f64(d.x);
            world.out.f64(d.y);
            world.out.f64(d.z);
            world.out.f32(dyaw);
            world.out.u8(flags);
            world.out.end(s);
        }
        for (pid, d, sup, body, airborne) in carried {
            if let Some(p) = self.players.get_mut(&pid) {
                p.d = d;
                p.supported = sup;
                p.carry_now = Some(crate::lego::ride::Carried { body, d, airborne });
                p.trail.push_back(d);
                while p.trail.len() > 32 {
                    p.trail.pop_front();
                }
            }
        }
    }

    pub(crate) fn drive_proxies(&mut self, world: &mut World, ignore: &mut HashSet<(ColliderHandle, RigidBodyHandle)>) {
        let pids: Vec<i32> = self.players.keys().copied().collect();
        let mass = world.cfg.player_mass;
        for pid in pids {
            let (center, carrier, proxy, seated) = {
                let p = &self.players[&pid];
                (p.pos + DVec3::new(0.0, 0.9, 0.0), p.carrier, p.proxy, p.flags & PF_SEATED != 0)
            };
            let mut near = false;
            for id in world.order.iter() {
                if seated {
                    break;
                }
                let b = &world.bodies[id];
                if b.tier != 0 {
                    continue;
                }
                if center.distance(world.body_world_pose(b).0) < (b.radius + 6.0) as f64 {
                    near = true;
                    break;
                }
            }
            let target = world.to_local(center);
            match (near, proxy) {
                (true, None) => {
                    let rb = RigidBodyBuilder::dynamic().translation(target).lock_rotations().gravity_scale(0.0).ccd_enabled(true).build();
                    let h = world.lanes[0].insert_body(rb);
                    let c = ColliderBuilder::cuboid(0.3, 0.9, 0.3)
                        .mass(mass)
                        .friction(0.4)
                        .collision_groups(proxy_groups())
                        .active_hooks(ActiveHooks::FILTER_CONTACT_PAIRS)
                        .build();
                    let ch = world.lanes[0].insert_collider(c, Some(h));
                    self.players.get_mut(&pid).unwrap().proxy = Some((h, ch));
                }
                (false, Some((h, _))) => {
                    world.lanes[0].remove_body_with_colliders(h, true);
                    self.players.get_mut(&pid).unwrap().proxy = None;
                }
                (true, Some((h, ch))) => {
                    let rb = &mut world.lanes[0].bodies[h];
                    let delta = target - rb.translation();
                    if delta.length() > 1.5 {
                        rb.set_translation(target, true);
                        rb.set_linvel(Vec3::ZERO, true);
                    } else if delta.length() < 0.003 {
                        if rb.linvel().length_squared() > 0.0 {
                            rb.set_linvel(Vec3::ZERO, false);
                        }
                    } else {
                        let mut v = delta / 0.05;
                        if v.length() > 30.0 {
                            v = v.normalize() * 30.0;
                        }
                        rb.set_linvel(v, true);
                    }
                    if carrier != -1
                        && let Some(b) = world.bodies.get(&carrier)
                            && b.lane == 0 {
                                ignore.insert((ch, b.handle));
                            }
                    let foot = center - DVec3::new(0.0, 0.9, 0.0);
                    for id in world.order.iter() {
                        let b = &world.bodies[id];
                        if b.lane != 0 || b.tier != 0 {
                            continue;
                        }
                        let (bp, bq) = world.body_world_pose(b);
                        if bp.distance(center) > b.radius as f64 + 1.5 {
                            continue;
                        }
                        let inv = bq.inverse();
                        let inside = [0.15f64, 0.9, 1.6].iter().any(|h| self.shells[&b.id].solid(&self.shapes, inv * (foot + DVec3::new(0.0, *h, 0.0) - bp).as_vec3() + b.proto.com));
                        if inside {
                            ignore.insert((ch, b.handle));
                        }
                    }
                }
                _ => {}
            }
        }
    }

    pub(crate) fn box_blocked(&self, world: &World, foot: DVec3, bodies: bool, skip: i32) -> bool {
        for dy in [0.12f64, 0.9, 1.75] {
            for dx in [-0.2f64, 0.0, 0.2] {
                for dz in [-0.2f64, 0.0, 0.2] {
                    let p = foot + DVec3::new(dx, dy, dz);
                    if world.class_at(p) == terrain::SOLID {
                        return true;
                    }
                    if bodies {
                        for id in world.order.iter() {
                            let b = &world.bodies[id];
                            if b.tier != 0 || *id == skip {
                                continue;
                            }
                            let (bp, bq) = world.collide_pose(b);
                            if p.distance(bp) > (b.radius + 1.0) as f64 {
                                continue;
                            }
                            let l = bq.inverse() * (p - bp).as_vec3() + b.proto.com;
                            if self.shells[&b.id].solid(&self.shapes, l) {
                                return true;
                            }
                        }
                    }
                }
            }
        }
        false
    }

    pub(crate) fn penetration(&self, world: &World, b: &Body, foot: DVec3, carrier: bool, flat: bool, lat: Option<&crate::lego::lattice::Lattice>, came: DVec3) -> Option<(DVec3, DVec3, f64)> {
        let (bp, bq) = world.collide_pose(b);
        if foot.distance(bp) > (b.radius + 2.2) as f64 {
            return None;
        }
        let inv = bq.inverse();
        let heights: &[f64] = if carrier { &[0.35, 0.9, 1.6] } else { &[0.08, 0.5, 0.9, 1.3, 1.7] };
        let edge = if flat { RIDE_EDGE } else { 0.2 };
        let mut pts: Vec<Vec3> = Vec::with_capacity(45);
        for &dy in heights {
            for dx in [-edge, 0.0, edge] {
                for dz in [-edge, 0.0, edge] {
                    let w = foot + DVec3::new(dx, dy, dz);
                    pts.push(inv * (w - bp).as_vec3() + b.proto.com);
                }
            }
        }
        let mut inside: Option<Vec3> = None;
        for (i, p) in pts.iter().enumerate() {
            if self.shells[&b.id].solid(&self.shapes, *p) && lat.is_none_or(|l| {
                let dy = heights[i / 9];
                let dx = [-edge, 0.0, edge][(i % 9) / 3];
                let dz = [-edge, 0.0, edge][i % 3];
                l.solid_world(foot + DVec3::new(dx, dy, dz)).unwrap_or(true)
            }) {
                inside = Some(*p);
                break;
            }
        }
        let hit = inside?;
        let mut wide: Vec<DVec3> = Vec::new();
        if lat.is_some() {
            for &dy in heights {
                for dx in [-0.29f64, -0.145, 0.0, 0.145, 0.29] {
                    for dz in [-0.29f64, -0.145, 0.0, 0.145, 0.29] {
                        wide.push(foot + DVec3::new(dx, dy, dz));
                    }
                }
            }
        }
        let all = [
            inv * Vec3::Y,
            Vec3::X,
            Vec3::NEG_X,
            Vec3::Z,
            Vec3::NEG_Z,
            Vec3::Y,
            Vec3::NEG_Y,
        ];
        let dirs: &[Vec3] = if flat { &all[1..5] } else { &all[..] };
        let mut best: Option<(f32, Vec3)> = None;
        let mut best_cost = f32::MAX;
        let mut exact = f32::MAX;
        let ahead = DVec3::new(came.x, 0.0, came.z);
        let ahead = if ahead.length_squared() > 1e-8 { ahead.normalize() } else { DVec3::ZERO };
        for dir in dirs.iter() {
            let wd = (bq * *dir).as_dvec3();
            let pen = (PUSH_AHEAD * wd.dot(ahead).max(0.0)) as f32;
            let mut s = 0.05f32;
            while s <= 3.0 {
                if s + pen >= best_cost {
                    break;
                }
                let shift = (bq * (*dir * s)).as_dvec3();
                let free = pts.iter().all(|p| !self.shells[&b.id].solid(&self.shapes, *p + *dir * s));
                if free && s < exact {
                    exact = s;
                }
                if free && lat.is_none_or(|l| wide.iter().all(|w| l.solid_world(*w + shift) != Some(true))) {
                    best = Some((s + 0.02, *dir));
                    best_cost = s + pen;
                    break;
                }
                s += 0.05;
            }
        }
        let (s, dir) = best?;
        let push = (bq * (dir * s)).as_dvec3();
        let hw = bp + (bq * (hit - b.proto.com)).as_dvec3();
        Some((push, hw, if exact < f32::MAX { exact as f64 } else { s as f64 }))
    }

    pub(crate) fn emit_push(&mut self, world: &mut World) {
        let pids: Vec<i32> = self.players.keys().copied().collect();
        for pid in pids {
            let muted = {
                let p = self.players.get_mut(&pid).unwrap();
                if p.push_mute > 0 {
                    p.push_mute -= 1;
                    true
                } else {
                    false
                }
            };
            if muted {
                continue;
            }
            let tick_now = world.tick;
            let came = {
                let p = &self.players[&pid];
                let safe_w = (p.guard.body != -1 && p.guard.age < crate::lego::guard::KEEP).then(|| world.bodies.get(&p.guard.body).map(|b| {
                    let (bp, bq) = world.body_world_pose(b);
                    bp + (bq * (p.guard.safe - b.proto.com)).as_dvec3()
                })).flatten();
                match safe_w {
                    Some(w) if DVec3::new(p.pos.x - w.x, 0.0, p.pos.z - w.z).length() > 0.05 => p.pos - w,
                    _ => p.vel,
                }
            };
            let (foot0, d, carrier, pending) = {
                let p = self.players.get_mut(&pid).unwrap();
                let keep = p.lag as u32 + 2;
                while p.push_sent.front().is_some_and(|(t, _)| tick_now.wrapping_sub(*t) > keep) {
                    p.push_sent.pop_front();
                }
                let pending: DVec3 = p.push_sent.iter().map(|(_, v)| *v).sum();
                (p.pos + p.ahead(true), p.d, p.carrier, pending)
            };
            let base = foot0 + d + pending;
            let mut pos = base;
            let mut kv = Vec3::ZERO;
            let mut hit = false;
            let mut iters = 0u32;
            let mut hits_ids: Vec<i32> = Vec::new();
            let mut exact_depth = 0.0f64;
            for _ in 0..3 {
                iters += 1;
                let mut moved = false;
                for id in world.order.iter() {
                    let b = &world.bodies[id];
                    if b.tier != 0 {
                        continue;
                    }
                    let lat = self.players.get(&pid).and_then(|p| p.lego.get(id)).filter(|l| l.anchor().is_some()).map(|l| l.lattice());
                    if let Some((push, at, exact)) = self.penetration(world, b, pos, *id == carrier, carrier != -1 && d.length_squared() > 1e-6, lat, came - d) {
                        exact_depth = exact_depth.max(exact);
                        pos += push;
                        moved = true;
                        hit = true;
                        hits_ids.push(*id);
                        kv = world.lanes[b.lane].bodies[b.handle].velocity_at_point(world.to_local(at));
                    }
                }
                if !moved {
                    break;
                }
            }
            if !hit {
                self.players.get_mut(&pid).unwrap().push_last = None;
                continue;
            }
            if self.players[&pid].flags & PF_NO_CARRY != 0 && kv.length() < PUSH_FLY_STILL {
                self.players.get_mut(&pid).unwrap().push_last = None;
                if parallaxmc_engine::diag::on() {
                    parallaxmc_engine::diag::line(format!("PUSHSKIP {} p={} depth={:.3} joueur en vol dans une structure immobile", world.tick, pid, exact_depth));
                }
                continue;
            }
            let mut push = pos - base;
            let rescuing = {
                let p = &self.players[&pid];
                p.guard.hold > 0 && hits_ids.contains(&p.guard.body)
            };
            let sinking = carrier != -1 && hits_ids.iter().all(|id| *id == carrier) && push.y < -0.05 && push.y.abs() > DVec3::new(push.x, 0.0, push.z).length();
            if rescuing || sinking {
                self.players.get_mut(&pid).unwrap().push_last = None;
                if parallaxmc_engine::diag::on() {
                    parallaxmc_engine::diag::line(format!("PUSHSKIP {} p={} depth={:.3} push=({:.3},{:.3},{:.3}) {}", world.tick, pid, exact_depth, push.x, push.y, push.z, if rescuing { "sauvetage en cours" } else { "jamais vers le bas à travers le porteur" }));
                }
                continue;
            }
            let mut crush = 0u8;
            let first_push = push;
            let lag_now = self.players[&pid].lag as u32;
            let tol = if carrier != -1 && d.length_squared() > 1e-6 { PUSH_RIDE } else { hits_ids.iter().map(|id| self.push_tolerance(world, *id, carrier, lag_now)).fold(f64::MAX, f64::min) };
            let only_carrier = carrier != -1 && d.length_squared() > 1e-6 && hits_ids.iter().all(|id| *id == carrier);
            if !only_carrier && exact_depth > tol && push_len(pos - base) > 0.05 && kv.length() > 0.5 && self.box_blocked(world, pos, true, carrier) {
                crush = 1;
                let mut up = 0.25f64;
                push = DVec3::ZERO;
                while up <= 8.0 {
                    let cand = base + DVec3::new(0.0, up, 0.0);
                    if !self.box_blocked(world, cand, true, carrier) {
                        push = cand - base;
                        break;
                    }
                    up += 0.25;
                }
            }
            let depth = exact_depth;
            let flat_d = DVec3::new(d.x, 0.0, d.z);
            if crush == 0 && only_carrier && flat_d.length_squared() > 1e-6 && DVec3::new(push.x, 0.0, push.z).dot(flat_d) < 0.0 {
                self.players.get_mut(&pid).unwrap().push_last = None;
                if parallaxmc_engine::diag::on() {
                    parallaxmc_engine::diag::line(format!("PUSHSKIP {} p={} depth={:.3} mur porteur qui s'éloigne push=({:.3},{:.3},{:.3}) d=({:.3},{:.3},{:.3})", world.tick, pid, depth, push.x, push.y, push.z, d.x, d.y, d.z));
                }
                continue;
            }
            if crush == 0 && carrier != -1 && d.length_squared() > 1e-6 && depth > PUSH_RIDE_MAX {
                self.players.get_mut(&pid).unwrap().push_last = None;
                if parallaxmc_engine::diag::on() {
                    parallaxmc_engine::diag::line(format!("PUSHSKIP {} p={} depth={:.3} trop profond pour un joueur porté (prédiction)", world.tick, pid, depth));
                }
                continue;
            }
            if crush == 0 && depth <= tol {
                self.players.get_mut(&pid).unwrap().push_last = None;
                if parallaxmc_engine::diag::on() {
                    parallaxmc_engine::diag::line(format!("PUSHSKIP {} p={} depth={:.3} brut={:.3} tolerance={:.3} pushers={:?} lag={} attente=({:.3},{:.3},{:.3})", world.tick, pid, depth, push_len(first_push), tol, hits_ids, lag_now, pending.x, pending.y, pending.z));
                }
                continue;
            }
            let (grounded, last) = {
                let p = &self.players[&pid];
                (p.on_ground, p.push_last)
            };
            if crush == 0 && grounded && push.y < 0.0 {
                push.y = 0.0;
            }
            let streak = match last {
                Some((b0, p0, n)) if b0.distance(base) < 0.02 && (p0 - push).length() < 0.02 => n + 1,
                _ => 1,
            };
            if streak > 4 {
                let p = self.players.get_mut(&pid).unwrap();
                p.push_mute = 20;
                p.push_last = None;
                if parallaxmc_engine::diag::on() {
                    parallaxmc_engine::diag::line(format!("PUSHSTOP {} p={} base=({:.3},{:.3},{:.3}) push=({:.3},{:.3},{:.3}) pushers={:?} même poussée {} fois sans effet : coupée 20 ticks", world.tick, pid, base.x, base.y, base.z, push.x, push.y, push.z, hits_ids, streak));
                }
                continue;
            }
            self.players.get_mut(&pid).unwrap().push_last = Some((base, push, streak));
            if push.length_squared() > 1e-8 {
                self.players.get_mut(&pid).unwrap().push_sent.push_back((tick_now, push));
            }
            if parallaxmc_engine::diag::on() {
                let near: Vec<String> = world.order.iter().filter_map(|id| {
                    let b = &world.bodies[id];
                    if b.tier != 0 {
                        return None;
                    }
                    let (bp, _) = world.body_world_pose(b);
                    let dist = base.distance(bp) - b.radius as f64;
                    if dist > 2.2 {
                        return None;
                    }
                    let rb = &world.lanes[b.lane].bodies[b.handle];
                    Some(format!("{}[d={:.2} v={:.2} w={:.2} sl={} r={:.1}]", id, dist, rb.linvel().length(), rb.angvel().length(), rb.is_sleeping() as u8, b.radius))
                }).collect();
                parallaxmc_engine::diag::line(format!("PUSH {} p={} base=({:.3},{:.3},{:.3}) car={} d=({:.3},{:.3},{:.3}) raw=({:.3},{:.3},{:.3}) kv={:.2} crush={} out=({:.3},{:.3},{:.3}) iters={} pushers={:?} exact={:.3} attente=({:.3},{:.3},{:.3}) seen={} lag={} onground={} bodies={}", world.tick, pid, base.x, base.y, base.z, carrier, d.x, d.y, d.z, first_push.x, first_push.y, first_push.z, kv.length(), crush, push.x, push.y, push.z, iters, hits_ids, exact_depth, pending.x, pending.y, pending.z, self.players[&pid].seen, self.players[&pid].lag, self.players[&pid].on_ground as u8, near.join(" ")));
            }
            if let Some(p) = self.players.get_mut(&pid) {
                p.push_now = Some((push, crush != 0));
            }
            let s = world.out.begin(OUT_PUSH);
            world.out.i32(pid);
            world.out.f64(push.x);
            world.out.f64(push.y);
            world.out.f64(push.z);
            world.out.f32(kv.x);
            world.out.f32(kv.y);
            world.out.f32(kv.z);
            world.out.u8(crush);
            world.out.end(s);
        }
    }

    pub(crate) fn guard_players(&mut self, world: &mut World) {
        let pids: Vec<i32> = self.players.keys().copied().collect();
        for pid in pids {
            let p = &self.players[&pid];
            let (pos, vel, on_ground, carrier, d, lag, seated, stale) = (p.pos + p.ahead(false), p.vel, p.on_ground || p.ride.lifting(), p.carrier, p.d, p.lag, p.flags & PF_SEATED != 0, p.stale);
            let watch = p.guard.watching();
            let safe = p.guard.safe;
            let gd = p.guard.d;
            let age = p.guard.age;
            let solid_of = |id: i32| -> Option<(DVec3, Quat, Vec3)> {
                let b = world.bodies.get(&id)?;
                let (bp, bq) = world.body_world_pose(b);
                Some((bp, bq, b.proto.com))
            };
            let inside = |id: i32, w: DVec3| -> bool {
                let Some(b) = world.bodies.get(&id) else { return false };
                let Some((bp, bq, com)) = solid_of(id) else { return false };
                self.shells[&b.id].solid(&self.shapes, bq.inverse() * (w - bp).as_vec3() + com)
            };
            let mut standing: Option<(i32, Vec3)> = None;
            let mut rescue: Option<(f64, DVec3)> = None;
            let wb = if carrier != -1 { carrier } else { p.guard.body };
            let toward = (p.guard.body == carrier && carrier != -1 && p.guard.age < crate::lego::guard::KEEP).then(|| solid_of(carrier).map(|(bp, bq, com)| bp + (bq * (safe - com)).as_dvec3())).flatten();
            let wedged = wb != -1 && crate::lego::guard::wedged(pos, &|w| inside(wb, w));
            let wedge = if wedged { p.guard.wedge + 1 } else { 0 };
            if parallaxmc_engine::diag::on() && wedge > 0 {
                let back = solid_of(p.guard.body).map(|(bp, bq, com)| (bp + (bq * (safe - com)).as_dvec3() + gd * (lag as f64 * 0.5 + 1.0) - pos) * DVec3::new(1.0, 0.0, 1.0)).map_or(-1.0, |v| v.length());
                parallaxmc_engine::diag::line(format!("WEDGE {} p={} n={} watch={:?} back={:.3} sol={} lag={}", world.tick, pid, wedge, watch, back, on_ground as u8, lag));
            }
            if seated || !self.cfg.guard {
            } else if carrier != -1 && on_ground && !wedged && crate::lego::guard::nearest_room(pos, toward, &|w| inside(carrier, w)).is_some() {
                let spot = crate::lego::guard::nearest_room(pos, toward, &|w| inside(carrier, w)).unwrap_or(pos);
                if let Some((bp, bq, com)) = solid_of(carrier) {
                    standing = Some((carrier, bq.inverse() * (spot - bp).as_vec3() + com));
                }
            } else if let Some(id) = watch
                && let Some((bp, bq, com)) = solid_of(id) {
                    let ahead = gd * (lag as f64 * 0.5 + 1.0);
                    let safe_w = bp + (bq * (safe - com)).as_dvec3();
                    let solid = |w: DVec3| inside(id, w);
                    let local = bq.inverse() * (pos - bp).as_vec3() + com;
                    let tol = if carrier != -1 { d.y.max(0.0) * (lag + stale + 1) as f64 } else { 0.0 };
                    if let Some(t) = crate::lego::guard::rescue(pos + DVec3::new(0.0, tol, 0.0), vel.y, safe_w.y, solid) {
                        rescue = Some((t + crate::lego::guard::ABOVE + ahead.y.max(0.0), DVec3::ZERO));
                    } else if !on_ground && crate::lego::guard::behind(local, safe, age, crate::lego::guard::over(pos, &solid)) {
                        let target = crate::lego::guard::reach(safe_w, safe_w + ahead, &solid);
                        let y = crate::lego::guard::top(target - DVec3::new(0.0, 0.6, 0.0), &solid).filter(|t| (t - target.y).abs() < 0.7).unwrap_or(target.y);
                        let est = pos;
                        rescue = Some((y + crate::lego::guard::ABOVE, target - est));
                    } else if id == wb && wedge >= crate::lego::guard::WEDGE && DVec3::new(safe_w.x + ahead.x - pos.x, 0.0, safe_w.z + ahead.z - pos.z).length() < crate::lego::guard::WEDGE_BACK + crate::lego::guard::WEDGE_PACE * lag as f64 {
                        let target = crate::lego::guard::reach(safe_w, safe_w + ahead, &solid);
                        let y = crate::lego::guard::top(target - DVec3::new(0.0, 0.6, 0.0), &solid).filter(|t| (t - target.y).abs() < 0.7).unwrap_or(target.y);
                        rescue = Some((y + crate::lego::guard::ABOVE, target - pos));
                    }
                }
            let prev = p.guard.last;
            if rescue.is_none() && !seated && self.cfg.guard && p.guard.hold == 0
                && let Some(q) = prev.filter(|q| q.y - pos.y > crate::lego::guard::CROSS_FALL) {
                    for id in world.order.iter() {
                        let b = &world.bodies[id];
                        if b.tier != 0 || pos.distance(world.body_world_pose(b).0) > b.radius as f64 + q.y - pos.y + 2.0 {
                            continue;
                        }
                        let from = if *id == carrier { q + d } else { q };
                        if let Some(t) = crate::lego::guard::crossed(from, pos, &|w| inside(*id, w))
                            && rescue.is_none_or(|(ry, _)| t + crate::lego::guard::ABOVE > ry) {
                                rescue = Some((t + crate::lego::guard::ABOVE, DVec3::ZERO));
                            }
                    }
                }
            if rescue.is_none() && !seated && self.cfg.guard && p.guard.hold == 0 && p.arrive == 0
                && let Some(q) = prev {
                    for id in world.order.iter() {
                        let b = &world.bodies[id];
                        if b.tier != 0 || pos.distance(world.body_world_pose(b).0) > b.radius as f64 + crate::lego::guard::PASS_MAX {
                            continue;
                        }
                        let from = if *id == carrier { q + d } else { q };
                        if let Some(back) = crate::lego::guard::passed(from, pos, &|w| inside(*id, w)) {
                            rescue = Some((back.y + crate::lego::guard::ABOVE, back - pos));
                            break;
                        }
                    }
                }
            let near: Vec<i32> = world.order.iter().copied().filter(|id| {
                let b = &world.bodies[id];
                b.tier == 0 && pos.distance(world.body_world_pose(b).0) <= b.radius as f64 + crate::lego::guard::PASS_MAX
            }).collect();
            let solid_any = |w: DVec3| near.iter().any(|id| inside(*id, w));
            let good_world = p.guard.good.and_then(|(id, at)| if id == -1 { Some(at) } else { solid_of(id).map(|(bp, bq, com)| bp + (bq * (at.as_vec3() - com)).as_dvec3()) })
                .filter(|g| g.distance(pos) <= crate::lego::guard::GOOD_FAR);
            if rescue.is_none() && !seated && self.cfg.guard && p.guard.hold == 0 && p.arrive == 0
                && crate::lego::guard::in_solid(pos, &solid_any)
                && let Some(g) = good_world {
                    rescue = Some((g.y + crate::lego::guard::ABOVE, g - pos));
                }
            let clean = crate::lego::guard::clear_body(pos, &solid_any);
            let good = clean.then(|| match solid_of(carrier) {
                Some((bp, bq, com)) => (carrier, (bq.inverse() * (pos - bp).as_vec3() + com).as_dvec3()),
                None => (-1, pos),
            });
            let p = self.players.get_mut(&pid).unwrap();
            if seated {
                p.guard = crate::lego::guard::Guard::default();
            }
            p.guard.tick();
            p.guard.wedge = wedge;
            p.guard.last = Some(pos);
            if seated {
                p.guard.good = None;
            } else if good.is_some() && rescue.is_none() {
                p.guard.good = good;
            }
            if let Some((id, local)) = standing {
                p.guard.standing(id, local, d);
            }
            if let Some((ry, rd)) = rescue {
                if parallaxmc_engine::diag::on() {
                    parallaxmc_engine::diag::line(format!("RESC {} p={} coince={} y={:.3} dxz=({:.3},{:.3}) pos=({:.3},{:.3},{:.3}) vel=({:.3},{:.3},{:.3}) g={} body={} age={} safe=({:.2},{:.2},{:.2}) lag={}", world.tick, pid, wedge, ry, rd.x, rd.z, pos.x, pos.y, pos.z, vel.x, vel.y, vel.z, on_ground as u8, p.guard.body, p.guard.age, p.guard.safe.x, p.guard.safe.y, p.guard.safe.z, lag));
                }
                p.guard.fired(lag);
            }
            p.rescue_now = rescue.map(|(ry, rd)| {
                let at = DVec3::new(pos.x + rd.x, ry, pos.z + rd.z);
                match p.boxes.top_under(at, crate::lego::player::STEP, crate::lego::guard::ABOVE) {
                    Some(t) if t + crate::lego::guard::ABOVE > ry => (t + crate::lego::guard::ABOVE, rd),
                    _ => (ry, rd),
                }
            });
        }
    }

    pub(crate) fn emit_ride(&mut self, world: &mut World) {
        let tick = world.tick;
        for (pid, p) in self.players.iter_mut() {
            let holding = p.arrive > 0 && p.lego.values().any(|l| l.used + 2 >= tick) && ARRIVE_HOLD.load(std::sync::atomic::Ordering::Relaxed);
            p.arrive = p.arrive.saturating_sub(1);
            if p.flags & PF_SEATED != 0 {
                p.ride = crate::lego::ride::Ride::default();
                continue;
            }
            if p.carry_now.is_none() {
                p.trail.clear();
            }
            let seen = crate::lego::ride::Seen { y: p.pos.y + p.d.y * p.stale as f64, on_ground: p.on_ground, vy: p.vel.y };
            p.ride.calm(p.clear);
            p.ride.jumping(p.keys & KEY_JUMP != 0);
            let carry = p.carry_now.map(|mut c| {
                c.d += p.hold_v;
                c
            });
            let mut o = p.ride.step(seen, carry, p.push_now, p.lift_now, p.lag);
            if p.carry_now.is_some() {
                o.push += p.brace_now;
            }
            o.push += p.steep_now;
            if p.ramp > 0.0 && p.carry_now.is_some() {
                let pace = DVec3::new(p.vel_s.x, 0.0, p.vel_s.z).length();
                o.gravity = o.gravity.max(((pace * p.ramp * RAMP_GRAVITY / GRAVITY_STEP).ceil() * GRAVITY_STEP).min(MAX_RAMP_GRAVITY));
            }
            if let Some((y, dxz)) = p.rescue_now.take() {
                o.place = Some(y);
                let rise = p.carry_now.map_or(0.0, |c| c.d.y);
                let (vy, g) = p.ride.rescued(rise);
                o.place_vy = vy;
                o.gravity = g;
                o.push.y = 0.0;
                o.shift = DVec3::new(dxz.x, 0.0, dxz.z);
                o.slide = false;
            }
            if parallaxmc_engine::diag::on() {
                let sup = p.lift_now.map_or("-".to_string(), |u| format!("top={:.3} rise={:?} under={:?}", u.top, u.rise, u.under));
                let car = p.carry_now.map_or("-".to_string(), |c| format!("{:?}", c));
                let pu = p.push_now.map_or("-".to_string(), |(v, c)| format!("({:.3},{:.3},{:.3})c{}", v.x, v.y, v.z, c as u8));
                parallaxmc_engine::diag::line(format!("P {} p={} pos=({:.4},{:.4},{:.4}) vel=({:.4},{:.4},{:.4}) g={} air={} car={} d=({:.4},{:.4},{:.4}) lag={} fl={} push={} sup={} carry={} guard=[b{} age{} hold{} n{}] out=[place={:?} shift=({:.3},{:.3},{:.3}) push=({:.3},{:.3},{:.3}) grav={:.3} glisse={} calme={} libre={} derive={:.3}]", world.tick, pid, p.pos.x, p.pos.y, p.pos.z, p.vel.x, p.vel.y, p.vel.z, p.on_ground as u8, p.airborne as u8, p.carrier, p.d.x, p.d.y, p.d.z, p.lag, p.flags, pu, sup, car, p.guard.body, p.guard.age, p.guard.hold, p.guard.count, o.place, o.shift.x, o.shift.y, o.shift.z, o.push.x, o.push.y, o.push.z, o.gravity, o.slide as u8, p.calm_ticks, p.clear as u8, p.drift));
            }
            if holding && o.place.is_none() {
                o.gravity = 0.0;
            }
            if o.idle() && !holding {
                continue;
            }
            let s = world.out.begin(OUT_RIDE);
            world.out.i32(*pid);
            world.out.u8(o.place.is_some() as u8);
            world.out.f64(o.place.unwrap_or(0.0));
            world.out.f64(o.place_vy);
            world.out.f64(o.shift.x);
            world.out.f64(o.shift.y);
            world.out.f64(o.shift.z);
            world.out.f64(o.push.x);
            world.out.f64(o.push.y);
            world.out.f64(o.push.z);
            world.out.f64(o.gravity);
            world.out.u8(o.slide as u8);
            world.out.end(s);
        }
    }
}
