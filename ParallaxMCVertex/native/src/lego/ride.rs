use std::collections::VecDeque;

use rapier3d::glamx::DVec3;

use super::player::Support;

pub const GRAVITY: f64 = 0.08;
pub const DRAG: f64 = 0.98;
pub const GROUND: f64 = 0.6 * 0.91;
pub const AIR: f64 = 0.91;
pub const KEEP: f64 = 0.98;
pub const AIR_SLIDE: f64 = (1.0 - KEEP) / (1.0 - AIR);
pub const DRAG_SLIDE: f64 = 1.0 - (1.0 - DRAG) * AIR_SLIDE;
pub const SLIDE_PACE: f64 = 0.216;
pub const NEAR: f64 = 1.5;
const SLIDE_REST: u32 = 10;
const POP: f64 = 0.25;
const STEP: f64 = 0.6;
const SLOW: f64 = 0.0035;
const MOVING: f64 = 0.002;
const RISING: f64 = 0.001;
const LIFT: f64 = 0.3;
const LIFT_GRAVITY: f64 = 0.02;
const LOWER: f64 = 0.1;
const LEAP: f64 = 0.15;
const SUNK: f64 = 0.02;
const SET: f64 = 0.05;
const STEADY: f64 = 0.24;
const SKIN: f64 = 0.002;
const REST: f64 = 0.003;
const HISTORY: usize = 40;

#[derive(Clone, Copy, Debug, Default)]
pub struct Carried {
    pub body: i32,
    pub d: DVec3,
    pub airborne: bool,
}

#[derive(Clone, Copy, Debug, Default)]
pub struct Seen {
    pub y: f64,
    pub on_ground: bool,
    pub vy: f64,
    pub fresh: bool,
    pub placing: bool,
    pub paced: bool,
    pub owed: i64,
}

#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct Order {
    pub shift: DVec3,
    pub push: DVec3,
    pub gravity: f64,
    pub slide: bool,
}

impl Order {
    pub fn idle(&self) -> bool {
        !self.slide && self.shift.length_squared() < 1e-12 && self.push.length_squared() < 1e-12
    }
}

#[derive(Clone, Copy, Debug)]
struct Sent {
    push: f64,
    shift: f64,
    gravity: f64,
    drag: f64,
    lift: f64,
    top: Option<f64>,
}

#[derive(Clone, Copy, Debug)]
struct Level {
    read: f64,
    kept: f64,
}

#[derive(Clone, Copy, Debug)]
struct Feet {
    y: f64,
    vy: f64,
    ground: bool,
    before: bool,
}

impl Feet {
    fn play(&mut self, s: &Sent, floor: Option<f64>) {
        self.before = self.ground;
        self.y += s.shift;
        let mut v = self.vy + s.push;
        if v.abs() < REST {
            v = 0.0;
        }
        let floor = floor.or(self.ground.then_some(self.y));
        self.ground = floor.is_some_and(|f| v < 0.0 && self.y >= f - SKIN && self.y + v <= f);
        if self.ground {
            self.y = floor.unwrap();
            v = 0.0;
        }
        self.y += v;
        self.vy = (v - s.gravity) * s.drag;
    }
}

pub fn glide(d: DVec3) -> DVec3 {
    let own = DVec3::new(d.x, 0.0, d.z);
    if own.length_squared() < SLOW * SLOW { DVec3::ZERO } else { own }
}

#[derive(Clone, Debug)]
pub struct Ride {
    body: i32,
    carried: DVec3,
    known: Option<(u32, Feet)>,
    owed: i64,
    silent: u32,
    sent: VecDeque<Sent>,
    count: u32,
    top: Option<Level>,
    under: Option<f64>,
    lifting: bool,
    lift: f64,
    slide: bool,
    calm: bool,
    rest: u32,
    jump: bool,
}

impl Default for Ride {
    fn default() -> Self {
        Ride { body: -1, carried: DVec3::ZERO, known: None, owed: 0, silent: 0, sent: VecDeque::new(), count: 0, top: None, under: None, lifting: false, lift: 0.0, slide: false, calm: false, rest: 0, jump: false }
    }
}

impl Ride {
    pub fn placed(y: f64, body: i32, d: DVec3, ground: bool) -> Ride {
        let lifting = d.y > RISING;
        let gravity = if lifting { LIFT_GRAVITY } else { GRAVITY };
        let feet = Feet { y, vy: (d.y - gravity) * DRAG, ground: false, before: ground };
        let first = Sent { push: d.y, shift: 0.0, gravity, drag: DRAG, lift: d.y, top: None };
        Ride { body, carried: glide(d), known: Some((0, feet)), sent: VecDeque::from([first]), count: 1, top: Some(Level { read: y, kept: y }), lifting, ..Ride::default() }
    }

    pub fn weight(&self) -> f64 {
        self.sent.back().map_or(GRAVITY, |s| s.gravity)
    }

    pub fn calm(&mut self, calm: bool) {
        self.calm = calm;
    }

    pub fn jumping(&mut self, jump: bool) {
        self.jump = jump;
    }

    pub fn sliding(&self) -> bool {
        self.slide
    }

    pub fn lifting(&self) -> bool {
        self.lifting
    }

    fn sent_at(&self, k: u32) -> Option<&Sent> {
        let first = self.count - self.sent.len() as u32;
        k.checked_sub(first).and_then(|i| self.sent.get(i as usize))
    }

    fn feet(&mut self, seen: Seen, lag: usize) -> Feet {
        if seen.fresh && !seen.placing || self.known.is_none() {
            let at = self.count.saturating_sub((lag as i64 - seen.owed).max(1) as u32);
            self.owed = seen.owed;
            let (gravity, drag) = self.sent_at(at).map_or((GRAVITY, DRAG), |s| (s.gravity, s.drag));
            let moved = if seen.on_ground { 0.0 } else { seen.vy / (self.silent + 1) as f64 };
            let before = self.known.is_none_or(|(_, f)| f.ground);
            self.known = Some((at, Feet { y: seen.y, vy: (moved - gravity) * drag, ground: seen.on_ground, before }));
            self.silent = 0;
        } else if !seen.placing && !seen.paced {
            self.silent += 1;
        }
        let (at, mut feet) = self.known.unwrap();
        let floor = |k: u32| self.sent_at(k).and_then(|s| s.top);
        if self.owed > 0 && let Some(s) = self.sent_at(at) {
            feet.play(&Sent { push: 0.0, shift: 0.0, ..*s }, floor(at));
        }
        let mut late: Option<Sent> = None;
        for k in at + 1..self.count {
            let Some(s) = self.sent_at(k) else { continue };
            let held = late.take().map_or(*s, |l| Sent { push: s.push + l.push, shift: s.shift + l.shift, ..*s });
            if self.owed < 0 && k == at + 1 && k + 1 < self.count {
                late = Some(held);
                continue;
            }
            feet.play(&held, floor(k - 1));
        }
        feet
    }

    fn follow(&mut self, o: &mut Order, feet: Feet, d: DVec3, floor: Option<Support>) -> Option<f64> {
        let was = self.top.take();
        let under_was = std::mem::replace(&mut self.under, floor.and_then(|f| f.under));
        let lifting = std::mem::take(&mut self.lifting);
        let floor = floor?;
        let follows = |w: f64| (floor.top - w - d.y).abs() < STEADY;
        let top = was.filter(|w| !follows(w.read) && !follows(w.kept)).map_or(floor.top, |w| w.kept + d.y);
        self.top = Some(Level { read: floor.top, kept: top });
        let gap = top - feet.y;
        let rising = d.y > RISING;
        let given = if lifting { self.sent.back().map_or(0.0, |s| s.lift) } else { 0.0 };
        let leaping = !feet.ground && feet.vy > d.y.max(given).max(0.0) + LEAP || self.jump && feet.ground && rising;
        if leaping || !(d.y.min(0.0) - NEAR..d.y.max(0.0) * if lifting { 2.0 } else { 1.0 } + STEP).contains(&gap) {
            return Some(top);
        }
        let landing = feet.y + feet.vy < top;
        let sunk = d.length_squared() > MOVING * MOVING && (feet.ground || lifting) && floor.under.zip(under_was).is_some_and(|(u, w)| (u - w).abs() < STEADY && (SUNK..LIFT).contains(&(u - feet.y)));
        if rising && (feet.ground || lifting || landing) || sunk {
            let v = (gap + SKIN).clamp(d.y - LOWER, d.y.max(0.0) + LIFT);
            o.push.y = v - feet.vy;
            o.gravity = if rising { LIFT_GRAVITY } else { GRAVITY };
            self.lifting = true;
            self.lift = v;
        } else if feet.ground {
            o.push.y = d.y;
        } else if lifting {
            o.push.y = gap.min(0.0) - GRAVITY * DRAG - feet.vy;
        }
        Some(top)
    }

    pub fn step(&mut self, seen: Seen, carry: Option<Carried>, push: Option<(DVec3, bool)>, floor: Option<Support>, lag: usize) -> Order {
        if self.count == 1 && !self.lifting && let (Some((_, f)), Some(c), Some(under)) = (&mut self.known, carry, floor) {
            f.ground = (under.top - c.d.y - f.y).abs() < SET;
        }
        let feet = self.feet(seen, lag);
        let decay = if self.slide { KEEP } else if feet.before { GROUND } else { AIR };
        let mut o = Order { gravity: GRAVITY, ..Default::default() };
        let moving = carry.is_some_and(|c| c.d.length_squared() > MOVING * MOVING);
        let level = carry.is_some_and(|c| c.d.y.abs() <= RISING);
        let slide = self.calm && moving && level && push.is_none() && (self.slide || (carry.is_some_and(|c| !c.airborne) && floor.is_some() && self.rest == 0));
        self.rest = if self.slide && !slide { SLIDE_REST } else { self.rest.saturating_sub(1) };
        self.slide = slide;
        o.slide = slide;
        let d = carry.map_or(DVec3::ZERO, |c| c.d);
        let body = carry.map_or(-1, |c| c.body);
        if carry.is_some() && self.body != body {
            self.carried = DVec3::ZERO;
        }
        let along = glide(d);
        o.push = along - self.carried * decay;
        o.shift = DVec3::new(d.x, 0.0, d.z) - along;
        self.carried = along;
        self.body = body;
        let top = match carry {
            Some(_) => self.follow(&mut o, feet, d, floor),
            None => {
                self.lifting = false;
                self.top = None;
                self.under = None;
                floor.map(|f| f.top)
            }
        };
        if let Some((p, crush)) = push {
            if crush {
                o.shift += p;
                o.push.y = POP - feet.vy;
            } else if carry.is_some() && moving {
                o.push += DVec3::new(p.x, 0.0, p.z) * (1.0 - decay);
            } else {
                o.shift += p;
            }
        }
        self.sent.push_back(Sent { push: 0.0, shift: 0.0, gravity: GRAVITY, drag: DRAG, lift: self.lift, top });
        self.count += 1;
        if self.sent.len() > HISTORY {
            self.sent.pop_front();
        }
        self.confirm(&o);
        o
    }

    pub fn confirm(&mut self, o: &Order) {
        if let Some(s) = self.sent.back_mut() {
            s.push = o.push.y;
            s.shift = o.shift.y;
            s.gravity = o.gravity;
            s.drag = if o.slide { DRAG_SLIDE } else { DRAG };
        }
    }
}
