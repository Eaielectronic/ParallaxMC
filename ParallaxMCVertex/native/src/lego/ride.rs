use rapier3d::glamx::DVec3;

use super::player::Support;

pub const GRAVITY: f64 = 0.08;
pub const DRAG: f64 = 0.98;
pub const GROUND: f64 = 0.6 * 0.91;
pub const AIR: f64 = 0.91;
pub const POP: f64 = 0.25;
pub const HOLD: f64 = 0.02;
pub const RISE: f64 = 0.03;
pub const STEP: f64 = 0.6;
pub const SLOW: f64 = 0.0035;
pub const MOVING: f64 = 0.002;
pub const LIFT: f64 = 0.3;
pub const NEAR: f64 = 1.5;
pub const MARGIN: f64 = 0.004;
pub const STABLE: f64 = 0.24;
pub const LIFTING: f64 = 0.001;
pub const SKIN: f64 = 0.002;
pub const SINK_FIX: f64 = 0.02;
pub const KEEP: f64 = 0.98;
pub const FRICTION_SLIDE: f64 = 0.0;
pub const AIR_SLIDE: f64 = (1.0 - KEEP) / (1.0 - AIR);
pub const DRAG_SLIDE: f64 = 1.0 - (1.0 - DRAG) * AIR_SLIDE;
pub const SLIDE_REST: u32 = 10;
pub const SLIDE_PACE: f64 = 0.216;
pub const HIGH_FIX: f64 = 0.1;
pub const LIFT_GRAVITY: f64 = 0.02;
pub const SINK_FIX_LIFT: f64 = 0.12;
pub const BUMP: f64 = 1e-5;
pub const CATCH_MARGIN: f64 = 0.03;
pub const HIGH_STEP: f64 = 0.04;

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
}

#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct Order {
    pub place: Option<f64>,
    pub place_vy: f64,
    pub shift: DVec3,
    pub push: DVec3,
    pub gravity: f64,
    pub slide: bool,
}

impl Order {
    pub fn idle(&self) -> bool {
        !self.slide && self.place.is_none() && self.shift.length_squared() < 1e-12 && self.push.length_squared() < 1e-12
    }
}

#[derive(Clone, Copy, Debug)]
struct Sent {
    end: f64,
    fix: f64,
    ground: bool,
}

#[derive(Clone, Debug)]
pub struct Ride {
    body: i32,
    carried: DVec3,
    ground_before: bool,
    v_start: f64,
    under: Option<f64>,
    sent: std::collections::VecDeque<Sent>,
    vy: f64,
    lifting: bool,
    slide: bool,
    calm: bool,
    rest: u32,
    jump: bool,
}

impl Default for Ride {
    fn default() -> Self {
        Ride { body: -1, carried: DVec3::ZERO, ground_before: true, v_start: 0.0, under: None, sent: std::collections::VecDeque::new(), vy: -GRAVITY * DRAG, lifting: false, slide: false, calm: false, rest: 0, jump: false }
    }
}

impl Ride {
    pub fn rescued(&mut self, rise: f64) -> (f64, f64) {
        self.sent.clear();
        self.v_start = 0.0;
        self.under = None;
        self.ground_before = true;
        self.slide = false;
        if rise > LIFTING {
            let g = if self.jump { GRAVITY } else { LIFT_GRAVITY };
            self.vy = (rise - g) * DRAG;
            self.lifting = true;
            (rise, g)
        } else {
            self.vy = -GRAVITY * DRAG;
            self.lifting = false;
            (0.0, GRAVITY)
        }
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

    pub fn riding(&self) -> bool {
        self.body != -1
    }

    pub fn step(&mut self, seen: Seen, carry: Option<Carried>, push: Option<(DVec3, bool)>, floor: Option<Support>, lag: usize) -> Order {
        let n = self.sent.len();
        let aloft = !seen.on_ground && self.height_error(seen, lag) > 0.01;
        let grounded = !aloft && if n > 0 { self.sent[n - 1].ground } else { seen.on_ground };
        let before = !aloft && if n > 1 { self.sent[n - 2].ground } else { self.ground_before };
        let drag_before = if self.slide { DRAG_SLIDE } else { DRAG };
        let v_end = if grounded { -GRAVITY * drag_before } else { (self.v_start - GRAVITY) * drag_before };
        let decay = if self.slide { KEEP } else if before && !self.lifting { GROUND } else { AIR };
        self.ground_before = seen.on_ground;
        let mut o = Order { gravity: GRAVITY, ..Default::default() };
        let mut v_start = v_end;
        let moving_now = carry.is_some_and(|c| c.d.length_squared() > MOVING * MOVING);
        let level = carry.is_some_and(|c| c.d.y.abs() <= LIFTING);
        let slide = self.calm && moving_now && level && push.is_none() && (self.slide || (carry.is_some_and(|c| !c.airborne) && floor.is_some() && self.rest == 0));
        if self.slide && !slide {
            self.rest = SLIDE_REST;
        } else if !slide {
            self.rest = self.rest.saturating_sub(1);
        }
        let drag = if slide { DRAG_SLIDE } else { DRAG };
        o.slide = slide;
        match carry {
            Some(c) => {
                if self.body != c.body {
                    self.carried = DVec3::ZERO;
                }
                self.body = c.body;
                let d = c.d;
                if d.x * d.x + d.z * d.z < SLOW * SLOW {
                    o.push.x = -decay * self.carried.x;
                    o.push.z = -decay * self.carried.z;
                    o.shift.x = d.x;
                    o.shift.z = d.z;
                    self.carried = DVec3::ZERO;
                } else {
                    o.push.x = d.x - decay * self.carried.x;
                    o.push.z = d.z - decay * self.carried.z;
                    self.carried = DVec3::new(d.x, 0.0, d.z);
                }
                let start = self.predict(seen, lag, d.y > LIFTING && self.lifting && !self.jump);
                let flying = !seen.on_ground && !self.lifting && aloft;
                match floor {
                    Some(Support { top: target, under, rise }) if !c.airborne && !flying && !(self.jump && d.y > LIFTING && !self.lifting) && target - start < STEP && target - start > -NEAR => {
                        let gap = target - start;
                        let fix = self.sent.back().map_or(0.0, |b| gap - (target - b.end));
                        let moving = d.length_squared() > MOVING * MOVING;
                        let steady = under.zip(self.under).is_some_and(|(a, b)| (a - b).abs() < STABLE);
                        let base = if moving { start } else { start.max(seen.y) };
                        let fix_min = if d.y > LIFTING && self.lifting { SINK_FIX_LIFT } else { SINK_FIX };
                        let sunk = under.filter(|_| steady).map(|u| u - base).filter(|g| *g > fix_min && *g < LIFT).unwrap_or(0.0);
                        let high = if d.y > LIFTING { under.filter(|_| steady).map(|u| seen.y + d.y * lag as f64 - u).filter(|g| *g > HIGH_FIX && *g < LIFT * 2.0).map_or(0.0, |g| ((g - HIGH_FIX) * 0.5).min(HIGH_STEP)) } else { 0.0 };
                        self.under = under;
                        let bump = rise.filter(|r| *r > BUMP && *r < LIFT).unwrap_or(0.0);
                        if d.y > LIFTING || sunk > 0.0 || bump > 0.0 {
                            let v = d.y.max(0.0).max(bump) + sunk - high + if self.lifting { 0.0 } else { SKIN };
                            let g = if d.y <= LIFTING || (self.jump && !self.lifting) { GRAVITY } else { LIFT_GRAVITY };
                            o.gravity = g;
                            o.push.y = v - self.vy;
                            self.vy = (v - g) * drag;
                            self.lifting = true;
                            self.record(start + v, fix, false);
                        } else {
                            let v = d.y - GRAVITY * DRAG;
                            o.push.y = v - self.vy;
                            self.vy = -GRAVITY * drag;
                            self.lifting = false;
                            self.record(target.max(start + v), fix, true);
                        }
                    }
                    Some(Support { top: target, .. }) if d.y > LIFTING && seen.y - (target - d.y * lag as f64) < NEAR * 2.0 && seen.y - (target - d.y * lag as f64) > -LIFT => {
                        let (mut y, next) = if self.lifting && !self.sent.is_empty() {
                            (self.sent.back().map_or(seen.y, |b| b.end), self.vy)
                        } else {
                            let (mut y, mut vy) = (seen.y, seen.vy);
                            for _ in 0..lag {
                                vy = (vy - GRAVITY) * DRAG;
                                y += vy;
                            }
                            (y, (vy - GRAVITY) * DRAG)
                        };
                        let land = target + d.y + SKIN;
                        y -= if self.lifting { 0.0 } else { CATCH_MARGIN };
                        if y + next < land && y > target - LIFT {
                            let v = land - y;
                            o.push.y = v - next;
                            self.vy = (v - GRAVITY) * drag;
                            self.lifting = true;
                            self.record(land, 0.0, false);
                        } else {
                            self.sent.clear();
                            self.lifting = false;
                            self.vy = -GRAVITY * DRAG;
                        }
                        self.under = None;
                    }
                    _ => {
                        self.sent.clear();
                        self.under = None;
                        self.vy = -GRAVITY * DRAG;
                        self.lifting = false;
                    }
                }
            }
            None => {
                self.sent.clear();
                self.under = None;
                self.vy = -GRAVITY * DRAG;
                self.lifting = false;
                if self.body != -1 {
                    o.push.x = -decay * self.carried.x;
                    o.push.z = -decay * self.carried.z;
                }
                self.body = -1;
                self.carried = DVec3::ZERO;
            }
        }
        if let Some((p, crush)) = push {
            if crush {
                o.shift += p;
                o.push.y = POP - v_end;
                v_start = POP;
            } else if self.body != -1 && moving_now {
                o.push.x += p.x * (1.0 - decay);
                o.push.z += p.z * (1.0 - decay);
            } else {
                o.shift += p;
            }
        }
        self.v_start = v_start;
        self.slide = slide;
        o
    }

    fn predict(&self, seen: Seen, lag: usize, trust_up: bool) -> f64 {
        let n = self.sent.len();
        if n == 0 || lag == 0 {
            return seen.y;
        }
        if lag > n {
            return self.sent[n - 1].end;
        }
        let m = n - lag;
        let mut error = seen.y - self.sent[m].end;
        if !seen.on_ground && !trust_up {
            error = error.min(0.0);
        }
        let fixed: f64 = self.sent.iter().skip(m + 1).map(|x| x.fix).sum();
        self.sent[n - 1].end + (error + fixed)
    }

    fn height_error(&self, seen: Seen, lag: usize) -> f64 {
        let n = self.sent.len();
        if n == 0 || lag == 0 || lag > n {
            return 0.0;
        }
        seen.y - self.sent[n - lag].end
    }

    fn record(&mut self, end: f64, fix: f64, ground: bool) {
        self.sent.push_back(Sent { end, fix, ground });
        while self.sent.len() > 32 {
            self.sent.pop_front();
        }
    }
}
