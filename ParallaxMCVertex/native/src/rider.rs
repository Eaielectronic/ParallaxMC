use std::collections::HashMap;

use rapier3d::glamx::{DVec3, Quat, Vec3};
use rapier3d::prelude::*;

pub const PF_NO_CARRY: u8 = 1;
pub const PF_SNEAK: u8 = 2;
pub const PF_RESET: u8 = 4;
pub const PF_SEATED: u8 = 8;
pub const PF_ARRIVE: u8 = 16;
pub const KEY_FORWARD: u8 = 1;
pub const KEY_BACK: u8 = 2;
pub const KEY_LEFT: u8 = 4;
pub const KEY_RIGHT: u8 = 8;
pub const KEY_SPRINT: u8 = 16;
pub const KEY_SNEAK: u8 = 32;
pub const KEY_JUMP: u8 = 64;
pub(crate) const RAMP_GRAVITY: f64 = 1.2;
pub(crate) const MAX_RAMP_GRAVITY: f64 = 0.2;
pub(crate) const GRAVITY_STEP: f64 = 0.005;
pub(crate) const BRACE_LOW: f32 = 0.65;
pub(crate) const BRACE_GAP: f64 = 0.1;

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
    pub lift: f32,
    pub landed: bool,
    pub boxes: crate::lego::player::Slots,
    pub box_ack: bool,
    pub proxy: Option<(RigidBodyHandle, ColliderHandle)>,
    pub d: DVec3,
    pub supported: bool,
    pub vel: DVec3,
    pub box_cache: Option<(DVec3, u8)>,
    pub vel_s: DVec3,
    pub last_rise: (f64, u32),
    pub lego: HashMap<i32, crate::lego::Lego>,
    pub ride: crate::lego::ride::Ride,
    pub carry_now: Option<crate::lego::ride::Carried>,
    pub push_now: Option<(DVec3, bool)>,
    pub lift_now: Option<crate::lego::player::Support>,
    pub ramp: f64,
    pub lag: usize,
    pub trail: std::collections::VecDeque<DVec3>,
    pub guard: crate::lego::guard::Guard,
    pub rescue_now: Option<(f64, DVec3)>,
    pub push_last: Option<(DVec3, DVec3, u32)>,
    pub push_mute: u32,
    pub push_sent: std::collections::VecDeque<(u32, DVec3)>,
    pub yaw: f32,
    pub keys: u8,
    pub steep_sent: std::collections::VecDeque<DVec3>,
    pub brace_now: DVec3,
    pub steep_now: DVec3,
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
    pub hold_v: DVec3,
}

pub(crate) const REACH: f64 = 2.7;

pub(crate) const PUSH_DEEP: f64 = 0.45;
pub(crate) const PUSH_SHALLOW: f64 = 0.12;
pub(crate) const PUSH_LAG_MAX: f64 = 0.3;
pub(crate) const PUSH_GRACE: u32 = 4;
pub(crate) const PUSH_RIDE: f64 = 0.04;
pub(crate) const FALL_FAST: f64 = -0.2;
pub(crate) const SLIDE_LEVEL: f32 = 0.9986;
pub(crate) const HOLD_GAIN: f64 = 0.1;
pub(crate) const STEEP_COS: f32 = 0.643;
pub(crate) const STEEP_WALL: f32 = 0.05;
pub(crate) const STEEP_PUSH: f64 = 0.3;
pub(crate) const SLIDE_GRAVITY: f64 = 0.05;
pub(crate) const SLIDE_REST: f64 = 0.1;
pub(crate) const STEEP_SINK: f64 = 0.9;
pub(crate) const STEEP_ABOVE: f64 = 1.0;
pub(crate) const STEEP_BELOW: f64 = 0.9;
pub(crate) const STEEP_STEP: f64 = 1.0 / 32.0;
pub(crate) const STEEP_NEAR: f64 = 0.35;
pub(crate) const STEEP_SIDE: f64 = 0.28;
pub(crate) const STEEP_LEAD: f64 = 2.0;
pub(crate) const STEEP_STEP_UP: f64 = 0.6;
pub(crate) const PUSH_FLY_STILL: f32 = 0.5;
pub(crate) const STEEP_OVER: f64 = 0.05;
pub(crate) const STEEP_TERRAIN: i32 = 3;
pub(crate) const STEEP_RECENT: u32 = 2;
pub(crate) const STEEP_SPAN: f64 = 0.35;
pub(crate) const HOLD_MAX: f64 = 0.05;
pub(crate) const HOLD_RESET: f64 = 0.8;
pub(crate) const HOLD_MOVING: f64 = 0.01;
pub(crate) const FALL_SPARE: usize = 4;
pub(crate) const PUSH_RIDE_MAX: f64 = 0.6;
pub(crate) const RIDE_EDGE: f64 = 0.28;
pub(crate) const CALM_TICKS: u32 = 8;
pub(crate) const CLEAR_GAP: f64 = 0.15;
pub(crate) const CLEAR_MISS: u32 = 3;
pub(crate) const STALE_MAX: usize = 3;
pub(crate) const DRIFT_TICKS: usize = 10;
pub(crate) const DRIFT_MAX: f64 = 0.06;
pub(crate) const DROP_MAX: f64 = 0.1;
pub(crate) const KEYS_MOVE: u8 = KEY_FORWARD | KEY_BACK | KEY_LEFT | KEY_RIGHT;
pub(crate) const ARRIVE_SPARE: usize = 6;
pub(crate) const TELEPORT_JUMP: f64 = 6.0;
pub(crate) const UNHEARD_MAX: u32 = 4;
pub(crate) const PUSH_AHEAD: f64 = 0.6;
pub(crate) const PAD_FALL: f64 = -0.25;
pub(crate) const ARRIVE_MAX: u32 = 20;
pub static ARRIVE_HOLD: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(true);

#[inline]
pub(crate) fn push_len(v: DVec3) -> f64 {
    v.length()
}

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

    pub fn walk(&self) -> DVec3 {
        let n = self.trail.len();
        if n == 0 || self.carrier == -1 {
            return DVec3::ZERO;
        }
        let then = self.trail[n.saturating_sub(self.lag.max(1))];
        DVec3::new(self.vel.x - then.x, 0.0, self.vel.z - then.z)
    }

    pub fn ahead(&self, skip_last: bool) -> DVec3 {
        let n = self.trail.len();
        let end = if skip_last { n.saturating_sub(1) } else { n };
        let start = end.saturating_sub(self.lag.saturating_sub(1) + self.stale);
        self.trail.iter().skip(start).take(end - start).copied().sum()
    }
}
