use crate::prelude::*;

impl Vertex {
    pub(crate) fn emit_carry(&mut self, world: &mut World) {
        let mut carried: Vec<(i32, DVec3, i32, bool)> = Vec::new();
        for p in self.players.values_mut() {
            p.d = DVec3::ZERO;
            p.carry_now = None;
            p.push_now = None;
            p.lift_now = None;
        }
        for (pid, p) in self.players.iter() {
            if p.carrier == -1 {
                continue;
            }
            let Some(b) = world.bodies.get(&p.carrier) else { continue };
            let (np, nq) = self.poses.now(world, b);
            let (wp, wq) = self.poses.was(world, b);
            let nw = np + (nq * (p.local - b.proto.com)).as_dvec3();
            let ow = wp + (wq * (p.local - b.proto.com)).as_dvec3();
            let d = nw - ow;
            let dyaw = yaw_delta_degrees(nq * wq.inverse());
            let mut flags = 0u8;
            if p.airborne {
                flags |= 1;
            }
            if p.landed {
                flags |= 4;
            }
            carried.push((*pid, d, p.carrier, p.airborne));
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
        for (pid, d, body, airborne) in carried {
            if let Some(p) = self.players.get_mut(&pid) {
                p.d = d;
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

    pub(crate) fn emit_ride(&mut self, world: &mut World) {
        let tick = world.tick;
        for (pid, p) in self.players.iter_mut() {
            let holding = p.arrive > 0 && p.lego.values().any(|l| l.used + 2 >= tick);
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
            if let Some(at) = p.keeper.setback.take() {
                p.ride = crate::lego::ride::Ride::default();
                let s = world.out.begin(OUT_SETBACK);
                world.out.i32(*pid);
                world.out.f64(at.x);
                world.out.f64(at.y);
                world.out.f64(at.z);
                world.out.end(s);
                continue;
            }
            if parallaxmc_engine::diag::on() {
                let sup = p.lift_now.map_or("-".to_string(), |u| format!("top={:.3} rise={:?} under={:?}", u.top, u.rise, u.under));
                let car = p.carry_now.map_or("-".to_string(), |c| format!("{:?}", c));
                let pu = p.push_now.map_or("-".to_string(), |(v, c)| format!("({:.3},{:.3},{:.3})c{}", v.x, v.y, v.z, c as u8));
                parallaxmc_engine::diag::line(format!("P {} p={} pos=({:.4},{:.4},{:.4}) vel=({:.4},{:.4},{:.4}) g={} air={} car={} d=({:.4},{:.4},{:.4}) lag={} fl={} push={} sup={} carry={} attend={} out=[place={:?} shift=({:.3},{:.3},{:.3}) push=({:.3},{:.3},{:.3}) grav={:.3} glisse={} calme={} libre={} derive={:.3}]", world.tick, pid, p.pos.x, p.pos.y, p.pos.z, p.vel.x, p.vel.y, p.vel.z, p.on_ground as u8, p.airborne as u8, p.carrier, p.d.x, p.d.y, p.d.z, p.lag, p.flags, pu, sup, car, p.keeper.waiting.is_some() as u8, o.place, o.shift.x, o.shift.y, o.shift.z, o.push.x, o.push.y, o.push.z, o.gravity, o.slide as u8, p.calm_ticks, p.clear as u8, p.drift));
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
