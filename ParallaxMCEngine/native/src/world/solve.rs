use super::*;

pub(super) const CALM_TICKS: u16 = 30;

pub struct Row {
    lo: DVec3,
    hi: DVec3,
    index: usize,
}

fn runs_into((lo, hi): (DVec3, DVec3), step: DVec3, (olo, ohi): (DVec3, DVec3)) -> bool {
    let gap = (olo - hi).max(lo - ohi);
    let facing = (0..3).fold(0, |best, k| if gap[k] > gap[best] { k } else { best });
    let (end_lo, end_hi) = (lo + step, hi + step);
    let (swept_lo, swept_hi) = (lo.min(end_lo), hi.max(end_hi));
    (0..3).all(|k| {
        let (a, b, skin) = if k == facing { (end_lo[k], end_hi[k], PIN_SKIN) } else { (swept_lo[k], swept_hi[k], PIN_EDGE) };
        a < ohi[k] - skin && b > olo[k] + skin
    })
}

impl World {
    pub(super) fn tiers_due(&mut self) -> bool {
        let n = self.order.len();
        let moved = self.players.len() != self.tier_seen.len() || self.players.iter().any(|(id, p)| self.tier_seen.get(id).is_none_or(|q| q.distance(p.pos) > TIER_MOVE));
        let due = moved || n != self.tier_count || self.tick.wrapping_sub(self.tier_tick) >= TIER_EVERY || self.tier_force;
        if due {
            self.tier_seen = self.players.iter().map(|(id, p)| (*id, p.pos)).collect();
            self.tier_count = n;
            self.tier_tick = self.tick;
            self.tier_force = false;
        }
        due
    }

    pub(super) fn list_members(&mut self) {
        if !self.members_changed {
            return;
        }
        self.members_changed = false;
        self.order.clear();
        self.order.extend(self.bodies.keys());
        self.order.sort_unstable();
    }

    pub(super) fn list_live(&mut self) {
        let mut live = std::mem::take(&mut self.live);
        live.clear();
        live.extend(self.order.iter().filter(|id| !self.dormant(&self.bodies[*id])));
        self.live = live;
    }

    fn dormant(&self, b: &Body) -> bool {
        b.tier == 2 && b.rest >= REST_TICKS && b.info_sent && b.sent_state == STATE_FROZEN && !b.waiting && !self.lanes[b.lane].bodies[b.handle].is_enabled()
    }

    fn wanted_tier(b: &Body, d: f32, fast: f32, sim: f32) -> u8 {
        let hyst = 8.0;
        match b.tier {
            0 if d <= fast + hyst => 0,
            0 if d > sim + hyst => 2,
            0 => 1,
            1 if d < fast => 0,
            1 if d > sim + hyst => 2,
            1 => 1,
            _ if d < fast => 0,
            _ if d < sim => 1,
            _ => 2,
        }
    }

    fn swept_box(&mut self, id: i32) -> (DVec3, DVec3) {
        let b = &self.bodies[&id];
        let rb = &self.lanes[b.lane].bodies[b.handle];
        let at = *rb.position();
        let m = DVec3::splat(0.5 + rb.linvel().length() as f64 * TIER_LEAD);
        let (mins, maxs) = match b.hull {
            Some(h) if h.lane == b.lane && h.at == at => (h.mins, h.maxs),
            _ => {
                let a = self.lanes[b.lane].colliders[b.collider].compute_aabb();
                let hull = Hull { lane: b.lane, at, mins: a.mins, maxs: a.maxs };
                self.bodies.get_mut(&id).unwrap().hull = Some(hull);
                (a.mins, a.maxs)
            }
        };
        (self.to_world(mins) - m, self.to_world(maxs) + m)
    }

    fn spread_tiers(rows: &mut [Row], tiers: &mut [u8]) {
        rows.sort_unstable_by(|a, b| a.lo.x.partial_cmp(&b.lo.x).unwrap_or(std::cmp::Ordering::Equal));
        let widest = rows.iter().map(|r| r.hi.x - r.lo.x).fold(0.0, f64::max);
        for level in 0..2u8 {
            let mut open: Vec<usize> = (0..rows.len()).filter(|k| tiers[rows[*k].index] == level).collect();
            while let Some(k) = open.pop() {
                let (lo, hi) = (rows[k].lo, rows[k].hi);
                let from = rows.partition_point(|r| r.lo.x < lo.x - widest);
                for (j, r) in rows.iter().enumerate().skip(from) {
                    if r.lo.x > hi.x {
                        break;
                    }
                    if tiers[r.index] <= level || r.hi.x < lo.x || r.lo.y > hi.y || r.hi.y < lo.y || r.lo.z > hi.z || r.hi.z < lo.z {
                        continue;
                    }
                    tiers[r.index] = level;
                    open.push(j);
                }
            }
        }
    }

    pub(super) fn update_tiers(&mut self) {
        let fast = self.cfg.fast_radius;
        let sim = self.cfg.sim_radius;
        let n = self.order.len();
        let q0 = self.sampling().then(Instant::now);
        let mut tiers: Vec<u8> = Vec::with_capacity(n);
        for id in self.order.iter() {
            let b = &self.bodies[id];
            let pos = self.body_world_pose(b).0;
            let best = self.players.values().map(|p| p.pos.distance(pos)).fold(f64::MAX, f64::min);
            let d = (best - b.radius as f64).max(0.0) as f32;
            tiers.push(Self::wanted_tier(b, d, fast, sim));
        }
        self.prof_add("tiers.distance", q0);
        let q0 = self.sampling().then(Instant::now);
        if n > 1 && tiers.iter().any(|t| *t != tiers[0]) {
            let mut rows = std::mem::take(&mut self.tier_rows);
            rows.clear();
            for index in 0..n {
                let (lo, hi) = self.swept_box(self.order[index]);
                rows.push(Row { lo, hi, index });
            }
            Self::spread_tiers(&mut rows, &mut tiers);
            self.tier_rows = rows;
        }
        self.prof_add("tiers.balayage", q0);
        let q0 = self.sampling().then(Instant::now);
        if !self.joints.is_empty() {
            let index: HashMap<i32, usize> = (0..n).map(|i| (self.order[i], i)).collect();
            for j in self.joints.values() {
                for id in [j.a, j.b] {
                    if let Some(&i) = index.get(&id)
                        && tiers[i] == 1 {
                            tiers[i] = 0;
                        }
                }
            }
            for _ in 0..8 {
                let mut changed = false;
                for j in self.joints.values() {
                    let (Some(&ia), Some(&ib)) = (index.get(&j.a), index.get(&j.b)) else { continue };
                    let t = tiers[ia].min(tiers[ib]);
                    if tiers[ia] != t || tiers[ib] != t {
                        tiers[ia] = t;
                        tiers[ib] = t;
                        changed = true;
                    }
                }
                if !changed {
                    break;
                }
            }
        }
        self.prof_add("tiers.liaisons", q0);
        let q0 = self.sampling().then(Instant::now);
        for i in 0..n {
            let id = self.order[i];
            let new_tier = tiers[i];
            let (tier, lane) = {
                let b = &self.bodies[&id];
                (b.tier, b.lane)
            };
            if new_tier == 2 && tier != 2 {
                let b = self.bodies.get_mut(&id).unwrap();
                b.frozen_sleeping = self.lanes[b.lane].bodies[b.handle].is_sleeping() || b.sent_state == STATE_SLEEPING;
            }
            let new_lane = if new_tier == 0 { 0 } else { 1 };
            if new_lane != lane {
                self.migrate(id, new_lane);
            }
            let b = self.bodies.get_mut(&id).unwrap();
            if new_tier != tier {
                b.tier = new_tier;
                let rb = &mut self.lanes[b.lane].bodies[b.handle];
                if tier == 2 && b.frozen_sleeping {
                    rb.sleep();
                }
            }
        }
        self.prof_add("tiers.application", q0);
    }

    pub(super) fn kinematic_probes(b: &Body) -> Vec<Vec3> {
        let mut out = Vec::new();
        let dirs = [IVec3::X, IVec3::NEG_X, IVec3::Y, IVec3::NEG_Y, IVec3::Z, IVec3::NEG_Z];
        for y in 0..b.grid.size.y {
            for z in 0..b.grid.size.z {
                for x in 0..b.grid.size.x {
                    let c = b.grid.min + IVec3::new(x, y, z);
                    let cell = b.grid.get(c);
                    if cell & SOLID == 0 || cell & EXPOSED == 0 {
                        continue;
                    }
                    for d in dirs.iter() {
                        if b.grid.get(c + *d) & SOLID == 0 {
                            out.push(c.as_vec3() + Vec3::splat(0.5) + d.as_vec3() * 0.45 - b.proto.com);
                        }
                    }
                }
            }
        }
        out
    }

    pub(super) fn blocked_points(&self, id: i32, pos: DVec3, rot: Quat, others: &[(i32, DVec3, Quat)]) -> usize {
        let b = &self.bodies[&id];
        let mut n = 0;
        for lp in b.probes.iter() {
            let w = pos + (rot * *lp).as_dvec3();
            if self.class_at(w) == terrain::SOLID {
                n += 1;
                continue;
            }
            for (oid, op, oq) in others.iter() {
                let o = &self.bodies[oid];
                if w.distance(*op) > o.radius as f64 + 0.5 {
                    continue;
                }
                if o.grid.solid_at(oq.inverse() * (w - *op).as_vec3() + o.proto.com) {
                    n += 1;
                    break;
                }
            }
        }
        n
    }

    pub(super) fn block_kinematics(&mut self) {
        let ids: Vec<i32> = self.live.iter().copied().filter(|id| self.bodies[id].want_vel.is_some()).collect();
        if ids.is_empty() {
            return;
        }
        for id in ids.iter() {
            if self.bodies[id].probes.is_empty() {
                let pr = Self::kinematic_probes(&self.bodies[id]);
                self.bodies.get_mut(id).unwrap().probes = pr;
            }
        }
        let dt = 0.05f32;
        for id in ids {
            let (lin, ang) = self.bodies[&id].want_vel.unwrap();
            let (lane, handle) = (self.bodies[&id].lane, self.bodies[&id].handle);
            if lin.length_squared() < 1e-12 && ang.length_squared() < 1e-12 {
                continue;
            }
            let (pos, rot) = self.body_world_pose(&self.bodies[&id]);
            let radius = self.bodies[&id].radius as f64;
            let reach = (lin.length() * dt) as f64 + 1.0;
            let mut others: Vec<(i32, DVec3, Quat)> = Vec::new();
            for oid in self.order.iter() {
                if *oid == id {
                    continue;
                }
                let o = &self.bodies[oid];
                let orb = &self.lanes[o.lane].bodies[o.handle];
                if orb.is_dynamic() {
                    continue;
                }
                let (op, oq) = self.body_world_pose(o);
                if op.distance(pos) > radius + o.radius as f64 + reach {
                    continue;
                }
                others.push((*oid, op, oq));
            }
            let npos = pos + (lin * dt).as_dvec3();
            let nrot = (Quat::from_scaled_axis(ang * dt) * rot).normalize();
            let now = self.blocked_points(id, pos, rot, &others);
            let next = self.blocked_points(id, npos, nrot, &others);
            let (lo, hi) = self.world_aabb(&self.bodies[&id], reach);
            let near: Vec<(usize, RigidBodyHandle)> = self.order.iter().filter(|o| **o != id).map(|o| &self.bodies[o]).filter(|o| {
                let rb = &self.lanes[o.lane].bodies[o.handle];
                rb.is_dynamic() && rb.is_sleeping() && {
                    let (a, b) = self.world_aabb(o, 0.0);
                    a.x <= hi.x && b.x >= lo.x && a.y <= hi.y && b.y >= lo.y && a.z <= hi.z && b.z >= lo.z
                }
            }).map(|o| (o.lane, o.handle)).collect();
            for (l, h) in near {
                self.lanes[l].bodies[h].wake_up(true);
            }
            let step = (lin * dt).as_dvec3();
            let pinned = self.pins_dynamic(id, pos, step, reach);
            if pinned && crate::diag::on() {
                crate::diag::line(format!("KINPIN {} body={} poussée refusée : une structure devant est coincée", self.tick, id));
            }
            let rb = &mut self.lanes[lane].bodies[handle];
            if next > now || pinned {
                rb.set_linvel(Vec3::ZERO, false);
                rb.set_angvel(Vec3::ZERO, false);
                if crate::diag::on() {
                    let first = self.bodies[&id].probes.iter().map(|lp| npos + (nrot * *lp).as_dvec3()).find(|w| self.class_at(*w) == terrain::SOLID);
                    crate::diag::line(format!("KINBLOCK {} body={} dedans={} apres={} lin=({:.2},{:.2},{:.2}) ang=({:.2},{:.2},{:.2}) terrain={:?}", self.tick, id, now, next, lin.x, lin.y, lin.z, ang.x, ang.y, ang.z, first.map(|w| (w.x.floor(), w.y.floor(), w.z.floor()))));
                }
            } else {
                rb.set_linvel(lin, true);
                rb.set_angvel(ang, true);
            }
        }
    }

    pub(super) fn pins_dynamic(&self, id: i32, pos: DVec3, step: DVec3, reach: f64) -> bool {
        let k = &self.bodies[&id];
        for (oid, o) in self.bodies.iter() {
            if *oid == id {
                continue;
            }
            if !self.lanes[o.lane].bodies[o.handle].is_dynamic() {
                continue;
            }
            let (po, qo) = self.body_world_pose(o);
            if po.distance(pos) > (k.radius + o.radius) as f64 + reach {
                continue;
            }
            let exact = |b: &Body| {
                let a = self.lanes[b.lane].colliders[b.collider].compute_aabb();
                (self.to_world(a.mins), self.to_world(a.maxs))
            };
            let (klo, khi) = exact(k);
            let (olo, ohi) = exact(o);
            if !runs_into((klo, khi), step, (olo, ohi)) || step.dot(po - pos) <= 0.0 {
                continue;
            }
            let probes = Self::kinematic_probes(o);
            let walls: Vec<(&Body, DVec3, Quat)> = self.bodies.iter().filter(|(w, _)| **w != id && **w != *oid).map(|(_, w)| w).filter(|w| !self.lanes[w.lane].bodies[w.handle].is_dynamic()).map(|w| {
                let (p, q) = self.body_world_pose(w);
                (w, p, q)
            }).filter(|(w, p, _)| p.distance(po) < (w.radius + o.radius) as f64 + reach).collect();
            let stuck = |at: DVec3| probes.iter().filter(|lp| {
                let p = at + (qo * **lp).as_dvec3();
                self.class_at(p) == terrain::SOLID || walls.iter().any(|(w, wp, wq)| p.distance(*wp) <= w.radius as f64 + 0.5 && w.grid.solid_at(wq.inverse() * (p - *wp).as_vec3() + w.proto.com))
            }).count();
            if stuck(po + step) > stuck(po) {
                return true;
            }
        }
        false
    }

    pub(super) fn unpinned(&self, id: i32, lin: Vec3) -> Vec3 {
        let Some(b) = self.bodies.get(&id) else { return lin };
        if !self.lanes[b.lane].bodies[b.handle].is_dynamic() || lin.length_squared() < 1e-8 {
            return lin;
        }
        let (pos, _) = self.body_world_pose(b);
        let dt = 0.05f32;
        let pinned = |v: Vec3| self.pins_dynamic(id, pos, (v * dt).as_dvec3(), (v.length() * dt) as f64 + 1.0);
        if !pinned(lin) {
            return lin;
        }
        for keep in [Vec3::new(1.0, 0.0, 1.0), Vec3::new(0.0, 1.0, 1.0), Vec3::new(1.0, 1.0, 0.0), Vec3::new(1.0, 0.0, 0.0), Vec3::new(0.0, 0.0, 1.0), Vec3::new(0.0, 1.0, 0.0)] {
            let v = lin * keep;
            if v.length_squared() > 1e-8 && !pinned(v) {
                return v;
            }
        }
        Vec3::ZERO
    }

    fn shared_cells(a: &Body, pa: DVec3, qa: Quat, b: &Body, pb: DVec3, qb: Quat) -> (IVec3, IVec3) {
        let half = b.grid.size.as_vec3() * 0.5;
        let turn = qa.inverse() * qb;
        let center = qa.inverse() * (pb - pa).as_vec3() + turn * (b.grid.min.as_vec3() + half - b.proto.com) + a.proto.com;
        let reach = (turn * Vec3::X).abs() * half.x + (turn * Vec3::Y).abs() * half.y + (turn * Vec3::Z).abs() * half.z + Vec3::splat(0.6);
        ((center - reach).floor().as_ivec3().max(a.grid.min), (center + reach).ceil().as_ivec3().min(a.grid.min + a.grid.size))
    }

    pub(super) fn deep_overlap(a: &Body, pa: DVec3, qa: Quat, b: &Body, pb: DVec3, qb: Quat, limit: usize) -> usize {
        let inv = qb.inverse();
        let mut count = 0;
        let (from, to) = Self::shared_cells(a, pa, qa, b, pb, qb);
        for y in from.y..to.y {
            for z in from.z..to.z {
                for x in from.x..to.x {
                    let c = IVec3::new(x, y, z);
                    if a.grid.get(c) & SOLID == 0 {
                        continue;
                    }
                    let w = pa + (qa * (c.as_vec3() + Vec3::splat(0.5) - a.proto.com)).as_dvec3();
                    if b.grid.solid_at(inv * (w - pb).as_vec3() + b.proto.com) {
                        count += 1;
                        if count >= limit {
                            return count;
                        }
                    }
                }
            }
        }
        count
    }

    pub(super) fn free_spot(&self, id: i32, pos: DVec3, rot: Quat) -> Option<DVec3> {
        self.free_spot_with(id, pos, rot, true)
    }

    pub(super) fn free_spot_with(&self, id: i32, pos: DVec3, rot: Quat, bodies: bool) -> Option<DVec3> {
        let b = &self.bodies[&id];
        let linked: HashSet<i32> = self.joints.values().filter(|j| j.a == id || j.b == id).map(|j| if j.a == id { j.b } else { j.a }).collect();
        let tick = self.tick;
        let fresh = !bodies;
        let others: Vec<(&Body, DVec3, Quat)> = self.bodies.values().filter(|o| o.id != id && !linked.contains(&o.id) && !(fresh && o.born == tick)).map(|o| {
            let (p, q) = self.body_world_pose(o);
            (o, p, q)
        }).filter(|(o, p, _)| p.distance(pos) < (o.radius + b.radius) as f64 + 2.0).collect();
        let probes = Self::kinematic_probes(b);
        let in_terrain = |at: DVec3| probes.iter().any(|lp| self.class_at(at + (rot * *lp).as_dvec3()) == terrain::SOLID);
        let clear = |at: DVec3| !in_terrain(at) && others.iter().all(|(o, p, q)| at.distance(*p) >= (o.radius + b.radius) as f64 || Self::deep_overlap(b, at, rot, o, *p, *q, 1) == 0);
        if clear(pos) {
            return None;
        }
        let up = (rot * Vec3::Y).as_dvec3() * 0.0 + DVec3::Y;
        for i in 1..=192 {
            let at = pos + up * (i as f64 * 0.25);
            if clear(at) {
                return Some(at + up * 0.05);
            }
        }
        None
    }

    pub(super) fn separate(&mut self) {
        if !self.tick.is_multiple_of(10) {
            return;
        }
        let mut boxes: Vec<(DVec3, DVec3, i32)> = Vec::with_capacity(self.live.len());
        for id in self.live.iter() {
            let b = &self.bodies[id];
            if b.tier == 2 {
                continue;
            }
            let (a, c) = self.world_aabb(b, 0.0);
            boxes.push((a, c, *id));
        }
        boxes.sort_unstable_by(|a, b| a.0.x.partial_cmp(&b.0.x).unwrap_or(std::cmp::Ordering::Equal));
        let mut moves: Vec<(i32, DVec3)> = Vec::new();
        let linked: HashSet<(i32, i32)> = self.joints.values().flat_map(|j| [(j.a, j.b), (j.b, j.a)]).collect();
        for i in 0..boxes.len() {
            let (amin, amax, a) = boxes[i];
            for j in i + 1..boxes.len() {
                let (bmin, bmax, c) = boxes[j];
                if bmin.x > amax.x {
                    break;
                }
                if bmin.y > amax.y || bmax.y < amin.y || bmin.z > amax.z || bmax.z < amin.z || linked.contains(&(a, c)) {
                    continue;
                }
                let ba = &self.bodies[&a];
                let bc = &self.bodies[&c];
                let ra = &self.lanes[ba.lane].bodies[ba.handle];
                let rc = &self.lanes[bc.lane].bodies[bc.handle];
                if (ra.is_sleeping() || !ra.is_dynamic()) && (rc.is_sleeping() || !rc.is_dynamic()) {
                    continue;
                }
                let (mover, other) = match (ra.is_dynamic(), rc.is_dynamic()) {
                    (false, false) => continue,
                    (true, false) => (ba, bc),
                    (false, true) => (bc, ba),
                    _ => if ra.mass() <= rc.mass() { (ba, bc) } else { (bc, ba) },
                };
                if moves.iter().any(|m| m.0 == mover.id) {
                    continue;
                }
                let (pm, qm) = self.body_world_pose(mover);
                let (po, qo) = self.body_world_pose(other);
                if Self::deep_overlap(mover, pm, qm, other, po, qo, 1) == 0 {
                    continue;
                }
                let mut best: Option<DVec3> = None;
                let mut s = 0.25;
                while s <= 6.0 && best.is_none() {
                    for dir in [DVec3::Y, DVec3::X, DVec3::NEG_X, DVec3::Z, DVec3::NEG_Z] {
                        if Self::deep_overlap(mover, pm + dir * s, qm, other, po, qo, 1) == 0 && self.open_way(mover, (pm, qm), dir * (s + 0.05)) {
                            best = Some(dir * (s + 0.05));
                            break;
                        }
                    }
                    s += 0.25;
                }
                if let Some(m) = best {
                    moves.push((mover.id, m));
                }
            }
        }
        for (id, m) in moves {
            let b = &self.bodies[&id];
            let rb = &mut self.lanes[b.lane].bodies[b.handle];
            let t = rb.translation() + m.as_vec3();
            rb.set_translation(t, true);
            rb.set_linvel(Vec3::ZERO, true);
            rb.set_angvel(rb.angvel() * 0.5, true);
        }
    }

    fn calm_groups(&self, ready: &[i32]) -> Vec<Vec<i32>> {
        if ready.is_empty() {
            return Vec::new();
        }
        let calm: HashSet<i32> = ready.iter().copied().collect();
        let index: HashMap<(usize, RigidBodyHandle), i32> = self.live.iter().map(|id| {
            let b = &self.bodies[id];
            ((b.lane, b.handle), *id)
        }).collect();
        let mut linked: HashMap<i32, Vec<i32>> = HashMap::new();
        for j in self.joints.values() {
            linked.entry(j.a).or_default().push(j.b);
            linked.entry(j.b).or_default().push(j.a);
        }
        let mut seen: HashSet<i32> = HashSet::new();
        let mut out = Vec::new();
        let mut stack = Vec::new();
        for &start in ready {
            if !seen.insert(start) {
                continue;
            }
            let mut group = Vec::new();
            stack.push(start);
            let mut whole = true;
            while let Some(id) = stack.pop() {
                group.push(id);
                let b = &self.bodies[&id];
                let w = &self.lanes[b.lane];
                for o in linked.get(&id).into_iter().flatten() {
                    if calm.contains(o) {
                        if seen.insert(*o) {
                            stack.push(*o);
                        }
                    } else if self.bodies.get(o).is_some_and(|o| {
                        let rb = &self.lanes[o.lane].bodies[o.handle];
                        rb.is_dynamic() && !rb.is_sleeping()
                    }) {
                        whole = false;
                    }
                }
                for pair in w.narrow_phase.contact_pairs_with(b.collider) {
                    if !pair.has_any_active_contact() {
                        continue;
                    }
                    let other = if pair.collider1 == b.collider { pair.collider2 } else { pair.collider1 };
                    let Some(h) = w.colliders.get(other).and_then(|c| c.parent()) else {
                        continue;
                    };
                    let orb = &w.bodies[h];
                    if !orb.is_dynamic() || orb.is_sleeping() {
                        continue;
                    }
                    match index.get(&(b.lane, h)) {
                        Some(o) if calm.contains(o) => {
                            if seen.insert(*o) {
                                stack.push(*o);
                            }
                        }
                        _ => whole = false,
                    }
                }
            }
            if whole {
                out.push(group);
            }
        }
        out
    }

    pub(super) fn wake_whole_groups(&mut self) {
        for group in std::mem::take(&mut self.dozing) {
            let asleep = |id: &i32| self.bodies.get(id).is_some_and(|b| self.lanes[b.lane].bodies[b.handle].is_sleeping());
            if group.iter().all(asleep) {
                self.dozing.push(group);
                continue;
            }
            for id in group {
                if let Some(b) = self.bodies.get(&id).filter(|b| !b.heaped) {
                    self.lanes[b.lane].bodies[b.handle].wake_up(true);
                }
            }
        }
    }

    fn touched_by(&self, proxies: &HashSet<RigidBodyHandle>) -> HashSet<ColliderHandle> {
        let near = &self.lanes[0];
        let colliders = proxies.iter().filter_map(|h| near.bodies.get(*h)).flat_map(|rb| rb.colliders());
        colliders.flat_map(|c| near.narrow_phase.contact_pairs_with(*c).filter(|p| p.has_any_active_contact()).map(move |p| if p.collider1 == *c { p.collider2 } else { p.collider1 })).collect()
    }

    pub(super) fn calm_and_rescue(&mut self, carried: &HashSet<i32>, proxies: &HashSet<RigidBodyHandle>) {
        self.wake_whole_groups();
        let motor: HashSet<i32> = self.joints.values().filter(|j| j.motor_vel.abs() > 1e-4 || j.drive_active()).flat_map(|j| [j.a, j.b]).collect();
        let pressed = self.touched_by(proxies);
        let mut rescue: Vec<i32> = Vec::new();
        let mut wake: Vec<i32> = Vec::new();
        let mut ready: Vec<i32> = Vec::new();
        for i in 0..self.live.len() {
            let id = self.live[i];
            let b = &self.bodies[&id];
            if b.tier != 0 || b.waiting {
                continue;
            }
            let rb = &self.lanes[b.lane].bodies[b.handle];
            if rb.is_dynamic() && rb.is_sleeping() && rb.linvel().length() > 0.05 {
                wake.push(id);
            }
            if !rb.is_dynamic() || rb.is_sleeping() {
                self.bodies.get_mut(&id).unwrap().calm = 0;
                continue;
            }
            let lin = rb.linvel().length();
            let ang = rb.angvel().length() * b.radius.max(1.0);
            let pushed = b.force != Vec3::ZERO || b.torque != Vec3::ZERO;
            let quiet = lin < 0.12 && ang < 0.12 && !pushed && !motor.contains(&id) && !carried.contains(&id) && !pressed.contains(&b.collider);
            let calm = if quiet { b.calm.saturating_add(1) } else { 0 };
            if (self.tick + id as u32).is_multiple_of(40) && b.voxel_count < 4096 {
                let (pos, rot) = self.body_world_pose(b);
                let probes = Self::kinematic_probes(b);
                if !probes.is_empty() {
                    let inside = probes.iter().filter(|lp| self.class_at(pos + (rot * **lp).as_dvec3()) == terrain::SOLID).count();
                    if inside * 3 > probes.len() {
                        rescue.push(id);
                    }
                }
            }
            let b = self.bodies.get_mut(&id).unwrap();
            b.calm = calm.min(CALM_TICKS);
            if b.calm >= CALM_TICKS {
                ready.push(id);
            }
        }
        self.dozing = self.calm_groups(&ready);
        for id in self.dozing.iter().flatten().copied() {
            let b = self.bodies.get_mut(&id).unwrap();
            b.calm = 0;
            if crate::diag::on() {
                let rb = &self.lanes[b.lane].bodies[b.handle];
                let t = rb.translation();
                crate::diag::line(format!("SLEEP {} id={} calm={} pos=({:.4},{:.4},{:.4}) lv=({:.5},{:.5},{:.5}) lane={}", self.tick, id, CALM_TICKS, t.x, t.y, t.z, rb.linvel().x, rb.linvel().y, rb.linvel().z, b.lane));
            }
            self.lanes[b.lane].bodies[b.handle].sleep();
        }
        for id in wake {
            let b = &self.bodies[&id];
            if crate::diag::on() {
                let rb = &self.lanes[b.lane].bodies[b.handle];
                crate::diag::line(format!("WAKEFIX {} id={} dort mais accélère : lv=({:.3},{:.3},{:.3})", self.tick, id, rb.linvel().x, rb.linvel().y, rb.linvel().z));
            }
            self.lanes[b.lane].bodies[b.handle].wake_up(true);
        }
        for id in rescue {
            let (pos, rot) = self.body_world_pose(&self.bodies[&id]);
            if let Some(at) = self.free_spot(id, pos, rot) {
                if crate::diag::on() {
                    crate::diag::line(format!("RESCUEBODY {} id={} de=({:.3},{:.3},{:.3}) vers=({:.3},{:.3},{:.3})", self.tick, id, pos.x, pos.y, pos.z, at.x, at.y, at.z));
                }
                self.rebuild_at(id, at, rot);
            }
        }
    }

    pub(super) fn update_rest(&mut self) {
        for i in 0..self.live.len() {
            let id = self.live[i];
            let b = &self.bodies[&id];
            if b.tier == 2 && b.rest >= REST_TICKS {
                continue;
            }
            let (pos, rot) = self.body_world_pose(b);
            let b = self.bodies.get_mut(&id).unwrap();
            let radius = b.radius as f64;
            let angle = |a: Quat, c: Quat| 2.0 * (a.dot(c).abs().min(1.0) as f64).acos() * radius;
            if b.rest >= REST_TICKS {
                if pos.distance(b.rest_pos) > REST_BAND || angle(rot, b.rest_rot) > REST_BAND {
                    b.rest = 0;
                    b.rest_pos = pos;
                    b.rest_rot = rot;
                } else {
                    b.rest = b.rest.saturating_add(1);
                }
            } else if pos.distance(b.prev_pos) > REST_MOVE || angle(rot, b.prev_rot) > REST_MOVE {
                b.rest = 0;
                b.rest_pos = pos;
                b.rest_rot = rot;
            } else {
                b.rest += 1;
                if b.rest == REST_TICKS {
                    b.rest_pos = pos;
                    b.rest_rot = rot;
                }
            }
        }
    }

    pub fn collide_pose(&self, b: &Body) -> (DVec3, Quat) {
        if b.rest >= REST_TICKS {
            (b.rest_pos, b.rest_rot)
        } else {
            self.body_world_pose(b)
        }
    }

    pub(super) fn snapshot_prev(&mut self) {
        for i in 0..self.live.len() {
            let id = self.live[i];
            let b = &self.bodies[&id];
            if b.tier == 2 && b.rest >= REST_TICKS {
                continue;
            }
            let (p, q) = self.body_world_pose(b);
            let b = self.bodies.get_mut(&id).unwrap();
            b.prev_pos = p;
            b.prev_rot = q;
        }
    }
}
