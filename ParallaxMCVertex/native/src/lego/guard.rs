use rapier3d::glamx::{DVec3, Vec3};

pub const KEEP: u32 = 60;
pub const FALL: f64 = -0.3;
pub const DEPTH: f64 = 8.0;
pub const BACK: f64 = 0.6;
pub const SINK: f64 = 1.0;
pub const ABOVE: f64 = 0.01;
pub const HOLD: u32 = 4;
pub const SELF: f64 = 0.35;
pub const SLACK: f64 = 0.75;
const STEP: f64 = 0.0625;
const HEAD: [f64; 3] = [0.1, 0.9, 1.7];
const SIDE: f64 = 0.25;
const BODY: [f64; 2] = [0.4, 1.2];
pub const WEDGE: u32 = 2;
pub const WEDGE_BACK: f64 = 0.6;
pub const WEDGE_PACE: f64 = 0.3;
const DEEP: f64 = 0.0;
const ROOM: f64 = 0.1;
pub const CROSS_FALL: f64 = 0.15;

#[derive(Clone, Copy, Debug)]
pub struct Guard {
    pub body: i32,
    pub safe: Vec3,
    pub d: DVec3,
    pub age: u32,
    pub hold: u32,
    pub count: u32,
    pub wedge: u32,
    pub last: Option<DVec3>,
    pub good: Option<(i32, DVec3)>,
}

impl Default for Guard {
    fn default() -> Self {
        Guard { body: -1, safe: Vec3::ZERO, d: DVec3::ZERO, age: KEEP, hold: 0, count: 0, wedge: 0, last: None, good: None }
    }
}

impl Guard {
    pub fn tick(&mut self) {
        self.age = self.age.saturating_add(1);
        self.hold = self.hold.saturating_sub(1);
    }

    pub fn standing(&mut self, body: i32, local: Vec3, d: DVec3) {
        self.body = body;
        self.safe = local;
        self.d = d;
        self.age = 0;
    }

    pub fn watching(&self) -> Option<i32> {
        (self.body != -1 && self.age < KEEP && self.hold == 0).then_some(self.body)
    }

    pub fn fired(&mut self, lag: usize) {
        self.hold = lag as u32 + HOLD;
        self.count += 1;
    }
}

fn clear(p: DVec3, solid: &impl Fn(DVec3) -> bool) -> bool {
    HEAD.iter().all(|h| [(0.0, 0.0), (SIDE, SIDE), (-SIDE, SIDE), (SIDE, -SIDE), (-SIDE, -SIDE)].iter().all(|(x, z)| !solid(p + DVec3::new(*x, *h, *z))))
}

pub fn wedged(foot: DVec3, solid: &impl Fn(DVec3) -> bool) -> bool {
    BODY.iter().any(|h| [(0.0, 0.0), (DEEP, 0.0), (-DEEP, 0.0), (0.0, DEEP), (0.0, -DEEP)].iter().all(|(x, z)| solid(foot + DVec3::new(*x, *h, *z))))
}

pub fn roomy(foot: DVec3, solid: &impl Fn(DVec3) -> bool) -> bool {
    BODY.iter().all(|h| [(0.0, 0.0), (ROOM, ROOM), (-ROOM, ROOM), (ROOM, -ROOM), (-ROOM, -ROOM)].iter().all(|(x, z)| !solid(foot + DVec3::new(*x, *h, *z))))
}

pub fn nearest_room(foot: DVec3, toward: Option<DVec3>, solid: &impl Fn(DVec3) -> bool) -> Option<DVec3> {
    if roomy(foot, solid) {
        return Some(foot);
    }
    let mut dirs = [(1.0, 0.0), (-1.0, 0.0), (0.0, 1.0), (0.0, -1.0), (0.707, 0.707), (-0.707, 0.707), (0.707, -0.707), (-0.707, -0.707)];
    if let Some(t) = toward {
        let w = DVec3::new(t.x - foot.x, 0.0, t.z - foot.z);
        if w.length_squared() > 1e-6 {
            dirs.sort_by(|a, b| (b.0 * w.x + b.1 * w.z).total_cmp(&(a.0 * w.x + a.1 * w.z)));
        }
    }
    for r in [0.1, 0.2, 0.3, 0.4, 0.5] {
        for (x, z) in dirs {
            let p = foot + DVec3::new(x * r, 0.0, z * r);
            if roomy(p, solid) {
                return Some(p);
            }
        }
    }
    None
}

pub fn top(foot: DVec3, solid: &impl Fn(DVec3) -> bool) -> Option<f64> {
    let n = (DEPTH / STEP) as usize;
    let mut was = solid(foot);
    for i in 1..=n {
        let p = foot + DVec3::new(0.0, i as f64 * STEP, 0.0);
        let now = solid(p);
        if was && !now {
            let (mut lo, mut hi) = (p.y - STEP, p.y);
            for _ in 0..8 {
                let mid = (lo + hi) * 0.5;
                if solid(DVec3::new(foot.x, mid, foot.z)) {
                    lo = mid;
                } else {
                    hi = mid;
                }
            }
            if clear(DVec3::new(foot.x, hi, foot.z), solid) {
                return Some(hi);
            }
        }
        was = now;
    }
    None
}

pub fn crossed(from: DVec3, to: DVec3, solid: &impl Fn(DVec3) -> bool) -> Option<f64> {
    let t = top(DVec3::new(to.x, to.y, to.z), solid)?;
    (t > to.y + STEP && t <= from.y + STEP && roomy(DVec3::new(to.x, t, to.z), solid)).then_some(t)
}

pub fn over(foot: DVec3, solid: &impl Fn(DVec3) -> bool) -> bool {
    let n = (DEPTH / 0.25) as usize;
    (0..=n).any(|i| solid(foot - DVec3::new(0.0, i as f64 * 0.25, 0.0)))
}

pub fn behind(local: Vec3, safe: Vec3, age: u32, over: bool) -> bool {
    let gap = ((local.x - safe.x).powi(2) + (local.z - safe.z).powi(2)).sqrt() as f64;
    !over && gap > SELF * age as f64 + SLACK
}

pub const REACH_STEP: f64 = 0.05;
const FRAME: [(f64, f64, f64); 9] = [(0.0, 0.2, 0.0), (0.0, 0.9, 0.0), (0.0, 1.6, 0.0), (0.29, 0.9, 0.29), (-0.29, 0.9, 0.29), (0.29, 0.9, -0.29), (-0.29, 0.9, -0.29), (0.29, 0.2, 0.0), (-0.29, 0.2, 0.0)];

pub fn blocked(foot: DVec3, solid: &impl Fn(DVec3) -> bool) -> bool {
    FRAME.iter().any(|&(x, y, z)| solid(foot + DVec3::new(x, y, z)))
}

pub fn reach(from: DVec3, to: DVec3, solid: &impl Fn(DVec3) -> bool) -> DVec3 {
    let d = to - from;
    let n = (d.length() / REACH_STEP).ceil().max(1.0) as usize;
    let mut last = from;
    for k in 1..=n {
        let p = from + d * (k as f64 / n as f64);
        if blocked(p, solid) {
            return last;
        }
        last = p;
    }
    to
}

pub const PASS_MAX: f64 = 3.0;
const CORE: [f64; 3] = [0.9, 1.25, 1.6];
const TORSO: [(f64, f64); 5] = [(0.0, 0.0), (0.29, 0.29), (-0.29, 0.29), (0.29, -0.29), (-0.29, -0.29)];

fn core(foot: DVec3, solid: &impl Fn(DVec3) -> bool) -> bool {
    CORE.iter().any(|&y| solid(foot + DVec3::new(0.0, y, 0.0)))
}

fn torso(foot: DVec3, solid: &impl Fn(DVec3) -> bool) -> bool {
    CORE.iter().any(|&y| TORSO.iter().any(|&(x, z)| solid(foot + DVec3::new(x, y, z))))
}

pub fn passed(from: DVec3, to: DVec3, solid: &impl Fn(DVec3) -> bool) -> Option<DVec3> {
    let d = to - from;
    let len = d.length();
    if len < 1e-6 || len > PASS_MAX || core(from, solid) {
        return None;
    }
    let n = (len / REACH_STEP).ceil() as usize;
    let at = |k: usize| from + d * (k as f64 / n as f64);
    let hit = (1..=n).find(|&k| core(at(k), solid))?;
    (0..hit).rev().map(at).find(|&p| !torso(p, solid))
}

const SHELL: [f64; 4] = [0.35, 0.9, 1.4, 1.7];
pub const GOOD_FAR: f64 = 8.0;

pub fn in_solid(foot: DVec3, solid: &impl Fn(DVec3) -> bool) -> bool {
    core(foot, solid)
}

pub fn clear_body(foot: DVec3, solid: &impl Fn(DVec3) -> bool) -> bool {
    !SHELL.iter().any(|&y| TORSO.iter().any(|&(x, z)| solid(foot + DVec3::new(x, y, z))))
}

pub fn rescue(foot: DVec3, vy: f64, safe_y: f64, solid: impl Fn(DVec3) -> bool) -> Option<f64> {
    let falling = vy <= FALL;
    let inside = solid(foot + DVec3::new(0.0, 0.3, 0.0)) || solid(foot + DVec3::new(0.0, 1.0, 0.0));
    if !inside && !falling {
        return None;
    }
    let t = top(foot, &solid)?;
    if !falling && t - foot.y > SINK {
        return None;
    }
    if safe_y < t - BACK {
        return None;
    }
    Some(t)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn deck(p: DVec3) -> bool {
        p.x.abs() < 3.0 && p.z.abs() < 3.0 && p.y >= 9.0 && p.y < 10.0
    }

    #[test]
    fn remonte_qui_traverse_le_pont() {
        let t = rescue(DVec3::new(0.0, 8.2, 0.0), -0.5, 10.0, deck).expect("remonté");
        assert!((t - 10.0).abs() < 0.01, "{t}");
        let t = rescue(DVec3::new(0.0, 9.6, 0.0), -0.1, 10.0, deck).expect("sorti du pont");
        assert!((t - 10.0).abs() < 0.01, "{t}");
    }

    #[test]
    fn rattrape_qui_reste_derriere() {
        let safe = Vec3::new(0.0, 10.0, 0.0);
        assert!(behind(Vec3::new(0.0, 9.0, 6.0), safe, 4, false));
        assert!(!behind(Vec3::new(0.0, 9.0, 1.5), safe, 4, false));
        assert!(!behind(Vec3::new(0.0, 9.0, 6.0), safe, 4, true));
        assert!(over(DVec3::new(0.0, 12.0, 0.0), &deck));
        assert!(!over(DVec3::new(4.0, 12.0, 0.0), &deck));
    }

    #[test]
    fn replace_qui_traverse_en_tombant() {
        let t = crossed(DVec3::new(0.0, 12.0, 0.0), DVec3::new(0.0, 8.5, 0.0), &deck).expect("traversé");
        assert!((t - 10.0).abs() < 0.01, "{t}");
        assert!(crossed(DVec3::new(0.0, 8.8, 0.0), DVec3::new(0.0, 8.2, 0.0), &deck).is_none());
        assert!(crossed(DVec3::new(4.0, 12.0, 0.0), DVec3::new(4.0, 8.5, 0.0), &deck).is_none());
    }

    fn room(p: DVec3) -> bool {
        deck(p) || p.x >= 1.0 && p.x < 2.0 && p.z.abs() < 3.0 && p.y >= 10.0 && p.y < 13.0
    }

    #[test]
    fn le_sauvetage_ne_traverse_pas_un_mur() {
        let to = reach(DVec3::new(-1.0, 10.0, 0.0), DVec3::new(3.0, 10.0, 0.0), &room);
        assert!(to.x <= 1.0 - 0.29 + 1e-9, "{to:?}");
        assert!(to.x > 0.5, "{to:?}");
        let free = reach(DVec3::new(-1.0, 10.0, 0.0), DVec3::new(-2.0, 10.0, 1.0), &room);
        assert_eq!(free, DVec3::new(-2.0, 10.0, 1.0));
    }

    #[test]
    fn rattrape_qui_passe_a_travers_un_mur() {
        let back = passed(DVec3::new(-0.5, 10.0, 0.0), DVec3::new(2.3, 10.0, 0.0), &room).expect("traversé");
        assert!(back.x < 1.0, "{back:?}");
        assert!(passed(DVec3::new(-1.0, 10.0, 0.0), DVec3::new(0.5, 10.0, 0.0), &room).is_none());
        assert!(passed(DVec3::new(-1.0, 10.0, 0.0), DVec3::new(-0.6, 10.5, 0.0), &room).is_none());
    }

    #[test]
    fn corps_libre_ou_dans_le_mur() {
        let slab = |p: DVec3| p.x < 1.0 && p.y >= 1.0 && p.y < 2.0;
        assert!(in_solid(DVec3::new(0.9, 0.0, 0.0), &slab));
        assert!(!clear_body(DVec3::new(1.2, 0.0, 0.0), &slab));
        assert!(clear_body(DVec3::new(1.35, 0.0, 0.0), &slab));
        assert!(passed(DVec3::new(0.9, 0.0, 0.0), DVec3::new(0.85, 0.0, 0.0), &slab).is_none());
    }

    #[test]
    fn laisse_tomber_hors_du_pont_ou_dessous() {
        assert!(rescue(DVec3::new(4.0, 8.0, 0.0), -0.5, 10.0, deck).is_none());
        assert!(rescue(DVec3::new(0.0, 7.0, 0.0), -0.5, 7.0, deck).is_none());
        assert!(rescue(DVec3::new(0.0, 10.0, 0.0), -0.5, 10.0, deck).is_none());
    }
}
