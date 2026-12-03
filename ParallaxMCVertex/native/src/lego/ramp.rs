use rapier3d::glamx::IVec3;

use super::pack::{IN_FINE, Top};

const RAMP_REACH: f64 = 1.0;
const RAMP_RISER: f64 = 0.2;
const RAMP_MIN: f64 = 0.02;

#[derive(Clone, Copy)]
pub(super) struct Ramp {
    pub(super) ux: bool,
    pub(super) uz: bool,
    pub(super) along_x: bool,
    pub(super) tan: f64,
}

pub(super) fn slope(tops: &[Option<Top>], reach: &[u8], col: impl Fn(i32, i32) -> usize, n: IVec3, near: &impl Fn(i32, i32) -> f64, cs: f64) -> Option<Ramp> {
    let (mut gx, mut gz, mut tilt) = (0.0f64, 0.0f64, 0.0f64);
    let (mut cx, mut cz) = (0u32, 0u32);
    for k in 0..n.z {
        for i in 0..n.x {
            if near(i, k) > RAMP_REACH || reach[col(i, k)] & IN_FINE == 0 {
                continue;
            }
            let Some(t) = tops[col(i, k)].filter(|t| !t.steep) else { continue };
            for (a, b, x) in [(i + 1, k, true), (i, k + 1, false)] {
                if a >= n.x || b >= n.z || near(a, b) > RAMP_REACH {
                    continue;
                }
                let Some(o) = tops[col(a, b)].filter(|o| !o.steep) else { continue };
                let r = o.t - t.t;
                if r.abs() > RAMP_RISER {
                    return None;
                }
                tilt = tilt.max(r.abs());
                if x {
                    gx += r;
                    cx += 1;
                } else {
                    gz += r;
                    cz += 1;
                }
            }
        }
    }
    if tilt <= RAMP_MIN {
        return None;
    }
    let ax = if cx > 0 { gx / cx as f64 } else { 0.0 };
    let az = if cz > 0 { gz / cz as f64 } else { 0.0 };
    Some(Ramp { ux: ax >= 0.0, uz: az >= 0.0, along_x: ax.abs() >= az.abs(), tan: ax.hypot(az) / cs })
}
