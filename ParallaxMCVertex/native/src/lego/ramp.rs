use rapier3d::glamx::DVec3;

use super::frame::Frame;

const FLAT: f64 = 1e-9;
const TREAD: f64 = 0.5;
const RISER: f64 = 0.075;
const LEAST: f64 = 0.2;
const STEEPEST: f64 = 0.7;

pub(super) struct Terrace {
    origin: DVec3,
    up: DVec3,
    tread: f64,
    pub(super) tan: f64,
}

impl Terrace {
    pub(super) fn new(frame: &Frame) -> Option<Terrace> {
        let n = [DVec3::X, DVec3::Y, DVec3::Z].map(|a| frame.to_world * a).into_iter().max_by(|a, b| a.y.abs().total_cmp(&b.y.abs()))?;
        let rise = DVec3::new(-n.x / n.y, 0.0, -n.z / n.y);
        let tan = rise.length();
        (tan > FLAT && tan < STEEPEST).then(|| Terrace { origin: frame.world(DVec3::ZERO), up: rise / tan, tread: TREAD.min(RISER / tan).max(LEAST), tan })
    }

    pub(super) fn level(&self, at: DVec3, cs: f64) -> f64 {
        let high = DVec3::new(if self.up.x > 0.0 { cs } else { 0.0 }, 0.0, if self.up.z > 0.0 { cs } else { 0.0 });
        let s = (at + high - self.origin).dot(self.up);
        ((s / self.tread).round() * self.tread - s) * self.tan
    }
}
