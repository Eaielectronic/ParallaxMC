use super::*;

impl World {
    pub(super) fn prof_add(&mut self, name: &'static str, since: Option<Instant>) {
        let Some(since) = since else { return };
        let ns = since.elapsed().as_nanos() as u64;
        match self.prof.iter_mut().find(|e| e.0 == name) {
            Some(e) => e.1 += ns,
            None => self.prof.push((name, ns)),
        }
    }

    pub(super) fn sampling(&self) -> bool {
        self.tick.is_multiple_of(PROF_SAMPLE)
    }

    pub fn lap(&mut self, next: &'static str) {
        if !self.sampling() {
            self.stage = next;
            self.prof_at = None;
            return;
        }
        let now = Instant::now();
        if let Some(t) = self.prof_at {
            let ns = now.duration_since(t).as_nanos() as u64;
            let prev = self.stage;
            match self.prof.iter_mut().find(|e| e.0 == prev) {
                Some(e) => e.1 += ns,
                None => self.prof.push((prev, ns)),
            }
        }
        self.prof_at = if next == "fin" { None } else { Some(now) };
        self.stage = next;
    }

    pub(super) fn diag_label(&self, lane: usize, other: ColliderHandle, rev: &HashMap<(usize, RigidBodyHandle), String>) -> String {
        match self.lanes[lane].colliders.get(other).and_then(|c| c.parent()) {
            None => "T".to_string(),
            Some(h) => rev.get(&(lane, h)).cloned().unwrap_or_else(|| "?".to_string()),
        }
    }

    pub fn diag_contacts(&self, id: i32, rev: &HashMap<(usize, RigidBodyHandle), String>) -> String {
        let b = &self.bodies[&id];
        let world = &self.lanes[b.lane];
        let mut agg: HashMap<String, (u32, f32)> = HashMap::new();
        for pair in world.narrow_phase.contact_pairs_with(b.collider) {
            let other = if pair.collider1 == b.collider { pair.collider2 } else { pair.collider1 };
            let label = self.diag_label(b.lane, other, rev);
            let e = agg.entry(label).or_insert((0, f32::MAX));
            for m in pair.manifolds() {
                for c in m.points.iter() {
                    e.0 += 1;
                    e.1 = e.1.min(c.dist);
                }
            }
        }
        let mut v: Vec<String> = agg.into_iter().filter(|(_, (n, _))| *n > 0).map(|(k, (n, d))| format!("{}:{}@{:.3}", k, n, d)).collect();
        v.sort();
        if v.is_empty() {
            "-".to_string()
        } else {
            v.join(",")
        }
    }

    pub(super) fn diag_bodies(&mut self, rev: &mut HashMap<(usize, RigidBodyHandle), String>) {
        for id in self.live.iter() {
            let b = &self.bodies[id];
            rev.insert((b.lane, b.handle), format!("B{}", id));
        }
        let ids: Vec<i32> = self.live.clone();
        for id in ids.iter() {
            let b = &self.bodies[id];
            let rb = &self.lanes[b.lane].bodies[b.handle];
            let (bp, _) = self.body_world_pose(b);
            let cur = (rb.is_sleeping(), b.tier, b.waiting, rb.is_enabled(), bp);
            let lv = rb.linvel();
            let prev = self.diag_prev.get(id).copied();
            if let Some(pv) = prev {
                if pv.0 != cur.0 || pv.1 != cur.1 || pv.2 != cur.2 || pv.3 != cur.3 {
                    crate::diag::line(format!(
                        "EVT {} id={} sleep {}->{} tier {}->{} waiting {}->{} enabled {}->{} pos=({:.4},{:.4},{:.4}) lv=({:.4},{:.4},{:.4}) contacts={}",
                        self.tick, id, pv.0 as u8, cur.0 as u8, pv.1, cur.1, pv.2 as u8, cur.2 as u8, pv.3 as u8, cur.3 as u8, bp.x, bp.y, bp.z, lv.x, lv.y, lv.z, self.diag_contacts(*id, rev)
                    ));
                }
                if cur.0 && pv.0 && (lv.length() > 1e-3 || pv.4.distance(bp) > 1e-4) {
                    crate::diag::line(format!(
                        "ANOM {} id={} dort mais bouge : lv=({:.4},{:.4},{:.4}) dpos=({:.5},{:.5},{:.5}) tier={} lane={} enabled={} contacts={}",
                        self.tick, id, lv.x, lv.y, lv.z, bp.x - pv.4.x, bp.y - pv.4.y, bp.z - pv.4.z, b.tier, b.lane, rb.is_enabled() as u8, self.diag_contacts(*id, rev)
                    ));
                }
            }
            self.diag_prev.insert(*id, cur);
        }
        self.diag_prev.retain(|k, _| self.bodies.contains_key(k));
    }
}
