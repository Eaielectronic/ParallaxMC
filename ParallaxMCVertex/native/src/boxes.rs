use crate::lego::wall::JUMP;
use crate::prelude::*;

impl Vertex {
    pub(crate) fn emit_boxes(&mut self, world: &mut World) {
        let t_boxes = std::time::Instant::now();
        self.lego_us = 0;
        let k = world.cfg.slot_count.max(1);
        let tick = world.tick;
        let pids: Vec<i32> = self.players.keys().copied().collect();
        let mut cands: Vec<crate::lego::player::Cand> = Vec::new();
        let mut cubes: Vec<crate::lego::Cube> = Vec::new();
        let mut changes: Vec<(usize, Option<crate::lego::player::Placed>)> = Vec::new();
        for pid in pids {
            changes.clear();
            let p = &self.players[&pid];
            let flags = p.flags;
            let pending_boxes: DVec3 = p.push_sent.iter().filter(|(t, _)| *t != tick).map(|(_, v)| *v).sum();
            let foot = p.pos + p.ahead(true) + p.d + pending_boxes + p.push_now.map_or(DVec3::ZERO, |(v, _)| v);
            let (carrier, airborne, pvel, d) = (p.carrier, p.airborne, p.vel_s, p.d);
            let height = if flags & PF_SNEAK != 0 { 1.5 } else { 1.8 };
            let ack = p.box_ack;
            let ground = if p.on_ground && p.steep_now == DVec3::ZERO { foot.y } else { (p.ground + p.d.y).clamp(foot.y - JUMP, foot.y) };
            self.players.get_mut(&pid).unwrap().ground = ground;
            let p = &self.players[&pid];
            if flags & PF_SEATED != 0 {
                if parallaxmc_engine::diag::on() {
                    parallaxmc_engine::diag::line(format!("BOXCLEAR {} p={} raison=assis", tick, pid));
                }
                let p = self.players.get_mut(&pid).unwrap();
                p.box_cache = None;
                p.boxes.resize(k);
                p.boxes.clear(&mut changes);
                self.write_boxes(world, pid, &changes, ack);
                continue;
            }
            let horizon = p.lag + 2;
            let own = if carrier != -1 { pvel - d } else { pvel };
            let (_, rise) = crate::lego::pack::reach(own.y, horizon);
            let (fall, _) = crate::lego::pack::reach(own.y, if own.y < FALL_FAST { horizon * 2 + FALL_SPARE } else { horizon });
            let quiet = pvel.length_squared() < 1e-8 && d.length_squared() < 1e-10 && !world.order.iter().any(|id| {
                let b = &world.bodies[id];
                let rb = &world.lanes[b.lane].bodies[b.handle];
                b.tier == 0 && !rb.is_sleeping() && !rb.is_fixed() && (rb.linvel().length_squared() > 0.0 || rb.angvel().length_squared() > 0.0) && foot.distance(self.poses.now(world, b).0) < b.radius as f64 + 6.0
            });
            if quiet && !ack && p.box_cache.is_some_and(|(f, fl)| f.distance_squared(foot) < 1e-8 && fl == flags) {
                continue;
            }
            let lead = horizon.max(6) as f64;
            let path = self.course(world, foot, height, DVec3::new(own.x * lead, 0.0, own.z * lead));
            let me = crate::lego::player::Body { foot, height, airborne };
            let far_reach = if crate::lego::far::ON.load(std::sync::atomic::Ordering::Relaxed) { REACH.max(crate::lego::far::reach().max(crate::lego::far::DOWN)) } else { REACH };
            cands.clear();
            let mut ramp = 0.0;
            let reach_of = |b: &parallaxmc_engine::body::Body| b.radius as f64 + far_reach + path.length() + fall + rise;
            let jointed: std::collections::HashSet<i32> = world.joints.values().flat_map(|j| [j.a, j.b]).collect();
            let loose = |b: &parallaxmc_engine::body::Body| b.voxel_count <= crate::lego::heap::SMALL && !jointed.contains(&b.id);
            let heap: Vec<i32> = world.order.iter().copied().filter(|id| {
                let b = &world.bodies[id];
                b.tier == 0 && loose(b) && self.shells.contains_key(&b.id) && foot.distance(self.poses.now(world, b).0) <= reach_of(b)
            }).collect();
            let heaped = heap.len() >= crate::lego::heap::MIN_BODIES;
            for id in world.order.iter() {
                let b = &world.bodies[id];
                if b.tier != 0 || heaped && loose(b) {
                    continue;
                }
                let (bp, bq) = self.poses.now(world, b);
                if foot.distance(bp) > reach_of(b) {
                    continue;
                }
                let frame = crate::lego::Frame::new(bp, bq, b.proto.com);
                let mut view = crate::lego::View::new(foot, height, path, fall);
                view.pad = own.y < PAD_FALL || self.players[&pid].arrive > 0;
                view.up += rise;
                view.ground = ground;
                view.down += foot.y - ground;
                view.pace = DVec3::new(own.x, 0.0, own.z).length();
                cubes.clear();
                let lg = self.players.get_mut(&pid).unwrap().lego.entry(*id).or_default();
                lg.used = tick;
                let st = lg.build(&self.shells[&b.id], &self.shapes, &frame, &view, &mut cubes);
                self.lego_us += st.micros;
                if *id == carrier {
                    ramp = st.packed.ramp;
                }
                let slots = &self.players[&pid].boxes;
                crate::lego::player::offer(&cubes, &view, &me, *id, !frame.on_grid(), &|k| slots.holds(k), &mut cands);
            }
            if heaped {
                let members: Vec<crate::lego::heap::Member> = heap.iter().map(|id| {
                    let b = &world.bodies[id];
                    let (bp, bq) = self.poses.now(world, b);
                    crate::lego::heap::Member { frame: crate::lego::Frame::new(bp, bq, b.proto.com), shell: &self.shells[&b.id] }
                }).collect();
                let mut view = crate::lego::View::new(foot, height, path, fall);
                view.up += rise;
                cubes.clear();
                let t_heap = std::time::Instant::now();
                crate::lego::heap::build(&members, &self.shapes, &view, &mut cubes);
                if parallaxmc_engine::diag::on() {
                    parallaxmc_engine::diag::line(format!("HEAP {} p={} membres={} cubes={} us={}", tick, pid, members.len(), cubes.len(), t_heap.elapsed().as_micros()));
                }
                let slots = &self.players[&pid].boxes;
                crate::lego::player::offer(&cubes, &view, &me, crate::lego::heap::KEY_BODY, false, &|k| slots.holds(k), &mut cands);
            }
            let p = self.players.get_mut(&pid).unwrap();
            p.box_cache = if quiet { Some((foot, flags)) } else { None };
            p.ramp = ramp;
            p.boxes.resize(k);
            p.boxes.lag = self.cfg.box_lag;
            p.boxes.foot = Some(foot);
            let total = cands.len();
            p.boxes.assign(&mut cands, &mut changes);
            if parallaxmc_engine::diag::on() && (total > k || !changes.is_empty()) {
                let worst = cands.last().map_or(0.0, |c| c.rank);
                let st = p.boxes.stats;
                let near = p.boxes.near(foot, 1.6, &changes);
                parallaxmc_engine::diag::line(format!("BOX {} p={} cands={} slots={} kept={} changes={} worst_rank={:.3} foot=({:.3},{:.3},{:.3}) fall={:.2} rise={:.2} new={} gone={} rekey={} moved={} same={} lattice={} lag={}", tick, pid, total, k, cands.len(), changes.len(), worst, foot.x, foot.y, foot.z, fall, rise, st[0], st[1], st[2], st[3], st[4], st[5], p.boxes.lag as u8));
                parallaxmc_engine::diag::line(format!("NEAR {} p={} {}", tick, pid, near));
            }
            p.lift_now = if carrier != -1 { p.boxes.support(carrier, foot, fall + crate::lego::ride::NEAR) } else { None };
            self.write_boxes(world, pid, &changes, ack);
        }
        self.boxes_us = t_boxes.elapsed().as_micros() as u32;
    }

    pub(crate) fn write_boxes(&mut self, world: &mut World, pid: i32, changes: &[(usize, Option<crate::lego::player::Placed>)], ack: bool) {
        for (i, b) in changes {
            let st = world.out.begin(OUT_BOX);
            world.out.i32(pid);
            world.out.u16(*i as u16);
            let (on, pos, size) = match b {
                Some((pos, size)) => (1, *pos, *size),
                None => (0, DVec3::ZERO, 0.0),
            };
            world.out.u8(on);
            world.out.f64(pos.x);
            world.out.f64(pos.y);
            world.out.f64(pos.z);
            world.out.f32(size);
            world.out.end(st);
        }
        if ack {
            if parallaxmc_engine::diag::on() {
                parallaxmc_engine::diag::line(format!("BOXSYNC {} p={} changes={}", world.tick, pid, changes.len()));
            }
            let st = world.out.begin(OUT_BOX_SYNC);
            world.out.i32(pid);
            world.out.end(st);
            if let Some(p) = self.players.get_mut(&pid) {
                p.box_ack = false;
            }
        }
    }
}
