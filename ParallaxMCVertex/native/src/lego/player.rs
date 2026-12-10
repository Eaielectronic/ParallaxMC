use rapier3d::glamx::{DVec3, IVec3};

use super::pack::{Cube, View};

pub const STEP: f64 = 0.6;
pub static HEAD_CLEAR: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(true);
pub const AIR_KEEP: f64 = 0.25;
pub const SUPPORT_XZ: f64 = 0.35;
pub const SUPPORT_DOWN: f64 = 1.25;
pub static SUPPORT_FIRST: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(true);
const SIDE: f64 = 0.298;
const SKIN: f64 = 0.002;
const QUANT: f64 = 4096.0;
const KEEP_TOP: f64 = 0.003;
const KEEP_XZ: f64 = 0.003;

const UNDER: f64 = 0.1;
const MOVE: f64 = 0.15;
const CARRY: f64 = 0.002;

pub type Key = (i32, IVec3);

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Support {
    pub top: f64,
    pub rise: Option<f64>,
    pub under: Option<f64>,
}
pub type Placed = (DVec3, f32);

#[derive(Clone, Copy, Debug)]
pub struct Cand {
    pub rank: f64,
    pub key: Key,
    pub pos: DVec3,
    pub size: f32,
}

#[derive(Clone, Copy, Debug)]
pub struct Body {
    pub foot: DVec3,
    pub height: f64,
    pub airborne: bool,
}

impl Body {
    fn over(&self, lo: DVec3, hi: DVec3) -> bool {
        let f = self.foot;
        lo.x < f.x + SIDE && hi.x > f.x - SIDE && lo.z < f.z + SIDE && hi.z > f.z - SIDE && lo.y < f.y + self.height - SKIN && hi.y > f.y + SKIN
    }
}

const SQUEEZE_CORE: f64 = 0.06;
const SQUEEZE_UP: f64 = 1.0;

fn open_above(cubes: &[Cube], me: &Body) -> bool {
    let f = me.foot;
    let head = f.y + me.height;
    !cubes.iter().any(|c| {
        let (lo, hi) = (c.min, c.max());
        lo.x < f.x + SQUEEZE_CORE && hi.x > f.x - SQUEEZE_CORE && lo.z < f.z + SQUEEZE_CORE && hi.z > f.z - SQUEEZE_CORE && hi.y > f.y + STEP && lo.y < head + SQUEEZE_UP
    })
}

fn shoulder(me: &Body, lo: DVec3, hi: DVec3) -> bool {
    let f = me.foot;
    lo.y > f.y + STEP && lo.y >= f.y + me.height - STEP && lo.x < f.x + SIDE && hi.x > f.x - SIDE && lo.z < f.z + SIDE && hi.z > f.z - SIDE
}

pub fn offer(cubes: &[Cube], view: &View, me: &Body, body: i32, lean: bool, held: &impl Fn(&Key) -> bool, out: &mut Vec<Cand>) {
    let squeeze = lean && open_above(cubes, me);
    let mut tall: Vec<(DVec3, DVec3)> = Vec::new();
    for c in cubes {
        let (lo, hi) = (c.min, c.max());
        if me.over(lo, hi) && hi.y - me.foot.y > STEP {
            tall.push((lo, hi));
        }
    }
    for c in cubes {
        let (lo, hi) = (c.min, c.max());
        if squeeze && shoulder(me, lo, hi) {
            continue;
        }
        if me.over(lo, hi) && lo.y > me.foot.y + STEP && HEAD_CLEAR.load(std::sync::atomic::Ordering::Relaxed) {
            continue;
        }
        if me.over(lo, hi) && !held(&(body, c.key)) {
            let above = hi.y - me.foot.y;
            if above > STEP || (me.airborne && above > AIR_KEEP) {
                continue;
            }
            if tall.iter().any(|(tl, th)| tl.x < hi.x - 1e-4 && th.x > lo.x + 1e-4 && tl.z < hi.z - 1e-4 && th.z > lo.z + 1e-4 && tl.y >= hi.y - 1e-4) {
                continue;
            }
        }
        let f = me.foot;
        let under = lo.x < f.x + SIDE + SUPPORT_XZ && hi.x > f.x - SIDE - SUPPORT_XZ && lo.z < f.z + SIDE + SUPPORT_XZ && hi.z > f.z - SIDE - SUPPORT_XZ && hi.y <= f.y + STEP && hi.y >= f.y - SUPPORT_DOWN;
        let rank = if c.key.y <= -1000 && c.key.y > -1010 {
            -1.0
        } else if under && SUPPORT_FIRST.load(std::sync::atomic::Ordering::Relaxed) {
            -0.5 + (f.y - hi.y).abs() * 1e-2 + c.size * 1e-4
        } else {
            view.rank(lo, hi) + c.size * 1e-3
        };
        out.push(Cand { rank, key: (body, c.key), pos: DVec3::new((lo.x + hi.x) * 0.5, lo.y, (lo.z + hi.z) * 0.5), size: c.size as f32 });
    }
}

const PEN: f64 = 0.02;

fn under_foot(f: DVec3, x: f64, z: f64, top: f64, size: f64, was: Option<f64>) -> f64 {
    let h = size * 0.5;
    let over = (x - f.x).abs() < h + SIDE && (z - f.z).abs() < h + SIDE;
    match was {
        Some(w) if over && top > w && top > f.y && top - f.y <= PEN && top - size < f.y => w,
        _ => top,
    }
}

#[derive(Clone, Debug, Default)]
pub struct Slots {
    pub lag: bool,
    pub foot: Option<DVec3>,
    keys: Vec<Option<Key>>,
    sent: Vec<Option<Placed>>,
    want: Vec<Option<Placed>>,
    shown: Vec<Option<(Key, Placed)>>,
    pub stats: [u32; 6],
    earlier: parallaxmc_engine::fast::FastMap<Key, Placed>,
}

impl Slots {
    pub fn new(n: usize) -> Slots {
        Slots { lag: true, foot: None, keys: vec![None; n], sent: vec![None; n], want: vec![None; n], shown: vec![None; n], stats: [0; 6], earlier: parallaxmc_engine::fast::FastMap::default() }
    }

    pub fn len(&self) -> usize {
        self.keys.len()
    }

    pub fn resize(&mut self, n: usize) {
        self.keys.resize(n, None);
        self.sent.resize(n, None);
        self.want.resize(n, None);
        self.shown.resize(n, None);
    }

    pub fn holds(&self, k: &Key) -> bool {
        self.keys.iter().any(|s| s.as_ref() == Some(k))
    }

    pub fn sent(&self) -> impl Iterator<Item = &Placed> {
        self.sent.iter().flatten()
    }

    pub fn support(&self, body: i32, foot: DVec3, below: f64) -> Option<Support> {
        let seen = || self.shown.iter().flatten().map(|(k, b)| (k.0, b));
        let top = surface(seen(), body, foot, below, SIDE)?;
        let mut rise: Option<f64> = None;
        let held = surface(self.earlier.iter().map(|(k, b)| (k.0, b)), body, foot, below + MOVE, SIDE);
        for (k, now) in self.shown.iter().flatten() {
            let Some(was) = self.earlier.get(k) else { continue };
            if !held.is_some_and(|h| (was.0.y + was.1 as f64 - h).abs() < CARRY) {
                continue;
            }
            if surface(std::iter::once((k.0, now)), body, foot, below, SIDE).is_some_and(|t| (t - top).abs() < CARRY) {
                let r = (now.0.y + now.1 as f64) - (was.0.y + was.1 as f64);
                if r.abs() <= MOVE {
                    rise = Some(rise.map_or(r, |x| x.max(r)));
                }
            }
        }
        let under = surface(seen(), body, foot, below, SIDE - UNDER);
        Some(Support { top, rise, under })
    }

    pub fn top_under(&self, foot: DVec3, up: f64, down: f64) -> Option<f64> {
        self.shown.iter().flatten().filter_map(|(_, (p, z))| {
            let h = *z as f64 * 0.5 + SIDE;
            let top = p.y + *z as f64;
            ((p.x - foot.x).abs() < h && (p.z - foot.z).abs() < h && top <= foot.y + up && top >= foot.y - down).then_some(top)
        }).reduce(f64::max)
    }

    pub fn resend(&mut self) {
        self.sent.iter_mut().for_each(|s| *s = None);
    }

    pub fn forget(&mut self, body: i32) {
        for k in self.keys.iter_mut() {
            if matches!(k, Some((b, _)) if *b == body) {
                *k = None;
            }
        }
    }

    pub fn clear(&mut self, changes: &mut Vec<(usize, Option<Placed>)>) {
        self.keys.iter_mut().for_each(|k| *k = None);
        self.want.iter_mut().for_each(|w| *w = None);
        self.flush(changes);
    }

    pub fn assign(&mut self, cands: &mut Vec<Cand>, changes: &mut Vec<(usize, Option<Placed>)>) {
        let n = self.keys.len();
        let before: Vec<Option<(Key, Option<Placed>)>> = (0..n).map(|s| self.keys[s].map(|k| (k, self.sent[s]))).collect();
        cands.sort_unstable_by(|a, b| a.rank.total_cmp(&b.rank));
        cands.truncate(n);
        let mut by_key: parallaxmc_engine::fast::FastMap<Key, usize> = parallaxmc_engine::fast::FastMap::with_capacity_and_hasher(cands.len(), Default::default());
        for (i, c) in cands.iter().enumerate() {
            by_key.insert(c.key, i);
        }
        let mut taken = vec![false; cands.len()];
        for s in 0..n {
            self.want[s] = None;
            if let Some(k) = self.keys[s] {
                match by_key.get(&k) {
                    Some(&i) => {
                        taken[i] = true;
                        self.want[s] = Some((cands[i].pos, cands[i].size));
                    }
                    None => self.keys[s] = None,
                }
            }
        }
        let spot = |p: DVec3, z: f32| ((p.x * QUANT).round() as i64, (p.z * QUANT).round() as i64, ((p.y + z as f64) * 64.0).round() as i64, (z * 64.0) as i64);
        let mut by_spot: parallaxmc_engine::fast::FastMap<(i64, i64, i64, i64), usize> = parallaxmc_engine::fast::FastMap::default();
        for (i, c) in cands.iter().enumerate() {
            if !taken[i] {
                by_spot.entry(spot(c.pos, c.size)).or_insert(i);
            }
        }
        for s in 0..n {
            if self.keys[s].is_some() {
                continue;
            }
            let Some((p, z)) = self.sent[s] else { continue };
            if let Some(i) = by_spot.remove(&spot(p, z))
                && !taken[i] {
                    taken[i] = true;
                    self.keys[s] = Some(cands[i].key);
                    self.want[s] = Some((cands[i].pos, cands[i].size));
                }
        }
        let mut free: Vec<usize> = (0..n).filter(|&s| self.keys[s].is_none() && self.sent[s].is_some()).collect();
        free.extend((0..n).rev().filter(|&s| self.keys[s].is_none() && self.sent[s].is_none()));
        for (i, c) in cands.iter().enumerate() {
            if taken[i] {
                continue;
            }
            let Some(s) = free.pop() else { break };
            self.keys[s] = Some(c.key);
            self.want[s] = Some((c.pos, c.size));
        }
        for s in 0..n {
            if let Some((pos, size)) = self.want[s] {
                let top = pos.y + size as f64;
                let q = match self.sent[s] {
                    Some((p, z)) if (top - (p.y + z as f64)).abs() < KEEP_TOP => p.y + z as f64,
                    _ => (top * QUANT).round() / QUANT,
                };
                let (qx, qz) = match self.sent[s] {
                    Some((p, z)) if z == size && (pos.x - p.x).abs() < KEEP_XZ && (pos.z - p.z).abs() < KEEP_XZ => (p.x, p.z),
                    _ => (pos.x, pos.z),
                };
                let was = self.sent[s].filter(|(_, z)| *z == size).map(|(p, z)| p.y + z as f64);
                let q = self.foot.map_or(q, |f| under_foot(f, qx, qz, q, size as f64, was));
                self.want[s] = Some((DVec3::new(qx, q - size as f64, qz), size));
            }
        }
        if parallaxmc_engine::diag::on() {
            let mut st = [0u32; 6];
            for s in 0..n {
                match (&before[s], self.keys[s]) {
                    (None, None) => {}
                    (None, Some(_)) => st[0] += 1,
                    (Some(_), None) => st[1] += 1,
                    (Some((a, _)), Some(b)) if *a != b => st[2] += 1,
                    (Some((_, sent)), Some(_)) => match (sent, self.want[s]) {
                        (Some(a), Some(b)) if a.0.distance_squared(b.0) > 1e-8 || a.1 != b.1 => st[3] += 1,
                        _ => st[4] += 1,
                    },
                }
            }
            st[5] = self.keys.iter().flatten().filter(|k| k.1.x.rem_euclid(8) < 4 && k.1.x.rem_euclid(8) > 0).count() as u32;
            self.stats = st;
        }
        self.flush(changes);
    }

    pub fn near(&self, foot: DVec3, r: f64, changed: &[(usize, Option<Placed>)]) -> String {
        let mut v: Vec<(f64, String)> = Vec::new();
        for (s, e) in self.shown.iter().enumerate() {
            let Some((k, (p, z))) = e else { continue };
            let (cx, cz) = (p.x, p.z);
            let h = *z as f64 * 0.5;
            let dx = ((foot.x - cx).abs() - h).max(0.0);
            let dz = ((foot.z - cz).abs() - h).max(0.0);
            let top = p.y + *z as f64;
            let dy = if foot.y > top { foot.y - top } else if foot.y + 1.8 < p.y { p.y - foot.y - 1.8 } else { 0.0 };
            let d = (dx * dx + dz * dz + dy * dy).sqrt();
            if d > r {
                continue;
            }
            let over = dx < SIDE && dz < SIDE && p.y < foot.y + 1.8 - SKIN && top > foot.y + SKIN;
            let ch = changed.iter().any(|(i, _)| *i == s);
            v.push((d, format!("s{}:b{}/c{}l{}({},{},{})@({:.3},{:.3},{:.3})z{:.3}{}{}", s, k.0, k.1.x.rem_euclid(8), k.1.x.div_euclid(8), k.1.x.div_euclid(8), k.1.y, k.1.z, p.x, p.y, p.z, z, if over { " OVER" } else { "" }, if ch { " CH" } else { "" })));
        }
        v.sort_by(|a, b| a.0.total_cmp(&b.0));
        v.truncate(14);
        v.into_iter().map(|x| x.1).collect::<Vec<_>>().join(" | ")
    }

    fn flush(&mut self, changes: &mut Vec<(usize, Option<Placed>)>) {
        self.earlier.clear();
        self.earlier.extend(self.shown.iter().flatten().copied());
        for s in 0..self.keys.len() {
            let changed = match (self.sent[s], self.want[s]) {
                (None, None) => false,
                (Some(a), Some(b)) => a.0.distance_squared(b.0) > 1e-8 || a.1 != b.1,
                _ => true,
            };
            let lagged = match (self.sent[s], self.want[s]) {
                (Some(a), Some(b)) if changed && self.lag => Some((a.0, b.1)),
                (_, w) => w,
            };
            self.shown[s] = self.keys[s].zip(lagged);
            if changed {
                self.sent[s] = self.want[s];
                changes.push((s, self.want[s]));
            }
        }
    }
}

fn surface<'a>(boxes: impl Iterator<Item = (i32, &'a Placed)>, body: i32, foot: DVec3, below: f64, side: f64) -> Option<f64> {
    let mut best: Option<f64> = None;
    for (id, (p, z)) in boxes {
        if id != body {
            continue;
        }
        let h = *z as f64 * 0.5 + side;
        let top = p.y + *z as f64;
        if (p.x - foot.x).abs() < h && (p.z - foot.z).abs() < h && top <= foot.y + STEP && top >= foot.y - below {
            best = Some(best.map_or(top, |t: f64| t.max(top)));
        }
    }
    best
}
