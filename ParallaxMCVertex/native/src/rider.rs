use std::collections::HashMap;

use rapier3d::glamx::{DVec3, Quat, Vec3};
use rapier3d::prelude::*;

pub const PF_NO_CARRY: u8 = 1;
pub const PF_SNEAK: u8 = 2;
pub const PF_RESET: u8 = 4;
pub const PF_SEATED: u8 = 8;
pub const PF_ARRIVE: u8 = 16;
pub const PF_WAIT: u8 = 32;
pub const PF_GHOST: u8 = 64;
pub const PF_LANDING: u8 = 128;
pub const KEY_FORWARD: u8 = 1;
pub const KEY_BACK: u8 = 2;
pub const KEY_LEFT: u8 = 4;
pub const KEY_RIGHT: u8 = 8;
pub const KEY_SPRINT: u8 = 16;
pub const KEY_SNEAK: u8 = 32;
pub const KEY_JUMP: u8 = 64;

pub struct Player {
    pub pos: DVec3,
    pub on_ground: bool,
    pub flags: u8,
    pub seen: u32,
    pub carrier: i32,
    pub air_ticks: u32,
    pub local: Vec3,
    pub airborne: bool,
    pub arrive: u32,
    pub landed: bool,
    pub boxes: crate::lego::player::Slots,
    pub box_ack: bool,
    pub proxy: Option<(RigidBodyHandle, ColliderHandle)>,
    pub vel: DVec3,
    pub box_cache: Option<(DVec3, u8)>,
    pub vel_s: DVec3,
    pub lego: HashMap<i32, crate::lego::Lego>,
    pub ride: crate::lego::ride::Ride,
    pub now: crate::motion::Motion,
    pub ground: f64,
    pub lag: usize,
    pub trail: std::collections::VecDeque<DVec3>,
    pub keeper: crate::keeper::Keeper,
    pub push_sent: std::collections::VecDeque<(u32, DVec3)>,
    pub yaw: f32,
    pub keys: u8,
    pub steep_sent: std::collections::VecDeque<DVec3>,
    pub u_model: DVec3,
    pub u_hist: std::collections::VecDeque<DVec3>,
    pub calm_ticks: u32,
    pub clear: bool,
    pub blocked: u32,
    pub stale: usize,
    pub vel_hist: std::collections::VecDeque<DVec3>,
    pub unheard: u32,
    pub drift: f64,
    pub hold: Option<(i32, Vec3)>,
    pub confirmed: bool,
    pub beats: Option<u8>,
    pub clock: crate::clock::Clock,
    pub owed: i64,
    pub climb: Option<f64>,
}

pub(crate) const REACH: f64 = 2.7;

pub(crate) const SLIDE_LEVEL: f32 = 0.9986;

#[inline]
pub(crate) fn yaw_delta_degrees(q: Quat) -> f32 {
    let len = (q.y * q.y + q.w * q.w).sqrt();
    if len < 1e-6 {
        return 0.0;
    }
    let mut a = 2.0 * (q.y / len).atan2(q.w / len);
    if a > std::f32::consts::PI {
        a -= std::f32::consts::TAU;
    } else if a < -std::f32::consts::PI {
        a += std::f32::consts::TAU;
    }
    -a.to_degrees()
}

impl Player {
    pub fn height(&self) -> f64 {
        if self.flags & PF_SNEAK != 0 { 1.5 } else { 1.8 }
    }

    pub fn set_down(&mut self, shown: DVec3, body: i32, d: DVec3) {
        self.pos = shown - self.now.along();
        self.vel = DVec3::ZERO;
        self.vel_s = DVec3::ZERO;
        self.push_sent.clear();
        self.trail.clear();
        self.ride = crate::lego::ride::Ride::placed(shown.y, body, d, self.on_ground);
    }

    pub fn foot(&self) -> DVec3 {
        self.pos + self.ahead(true) + self.now.along() + self.pushed()
    }

    pub fn pushed(&self) -> DVec3 {
        self.push_sent.iter().map(|(_, v)| *v).sum()
    }

    pub fn wish(&self, ground: bool) -> DVec3 {
        let k = self.keys;
        let mut f = ((k & KEY_FORWARD != 0) as i32 - (k & KEY_BACK != 0) as i32) as f64 * 0.98;
        let mut s = ((k & KEY_LEFT != 0) as i32 - (k & KEY_RIGHT != 0) as i32) as f64 * 0.98;
        if k & KEY_SNEAK != 0 {
            f *= 0.3;
            s *= 0.3;
        }
        let len = (f * f + s * s).sqrt();
        if len < 1e-6 {
            return DVec3::ZERO;
        }
        if len > 1.0 {
            f /= len;
            s /= len;
        }
        let sprint = if k & KEY_SPRINT != 0 && f > 0.0 { 1.3 } else { 1.0 };
        let speed = if ground { 0.1 } else { 0.02 } * sprint;
        let y = (self.yaw as f64).to_radians();
        let (sn, cs) = y.sin_cos();
        DVec3::new(s * cs - f * sn, 0.0, f * cs + s * sn) * speed
    }

    pub fn pace(&self, moved: DVec3) -> DVec3 {
        match self.beats {
            Some(0) if moved.length_squared() < 1e-12 => self.vel,
            Some(n) => moved / n.max(1) as f64,
            None => moved,
        }
    }

    pub fn walk(&self) -> DVec3 {
        let n = self.trail.len();
        if n == 0 || self.carrier == -1 {
            return DVec3::ZERO;
        }
        let then = self.trail[n.saturating_sub(self.lag.max(1))];
        DVec3::new(self.vel.x - then.x, 0.0, self.vel.z - then.z)
    }

    pub fn ahead(&self, skip_last: bool) -> DVec3 {
        if self.keeper.waiting.is_some() {
            return DVec3::ZERO;
        }
        let n = self.trail.len();
        let end = if skip_last { n.saturating_sub(1) } else { n };
        let start = end.saturating_sub(self.lag.saturating_sub(1) + self.stale);
        self.trail.iter().skip(start).take(end - start).copied().sum()
    }
}
