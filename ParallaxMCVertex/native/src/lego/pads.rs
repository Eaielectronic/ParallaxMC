use rapier3d::glamx::{DVec3, IVec3};

use super::frame::Frame;
use super::pack::{Cube, View, WIDE_FLOOR};
use super::probe::Probe;
use super::shape::Table;
use super::shell::Shell;

pub const PAD_SIZES: [f64; 3] = [4.0, 2.0, 1.0];
pub const PAD_FLAT: f64 = 0.3;
pub const PAD_DEPTH: f64 = 24.0;
pub static PADS: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(true);

pub fn pads(shell: &Shell, table: &Table, frame: &Frame, view: &View, out: &mut Vec<Cube>) -> u32 {
    if !PADS.load(std::sync::atomic::Ordering::Relaxed) {
        return 0;
    }
    let probe = Probe { shell, table, frame };
    let c = view.foot + view.path;
    let top_at = |x: f64, z: f64| probe.first(x, z, view.foot.y + 0.3, view.foot.y - PAD_DEPTH, true);
    let mut n = 0;
    for (k, s) in PAD_SIZES.iter().enumerate() {
        let h = s * 0.5;
        let mut lo = f64::MAX;
        let mut hi = f64::MIN;
        let mut ok = true;
        for i in 0..5 {
            for j in 0..5 {
                let x = c.x - h + 0.05 + (s - 0.1) * i as f64 / 4.0;
                let z = c.z - h + 0.05 + (s - 0.1) * j as f64 / 4.0;
                match top_at(x, z) {
                    Some(t) => {
                        lo = lo.min(t);
                        hi = hi.max(t);
                    }
                    None => ok = false,
                }
                if !ok {
                    break;
                }
            }
            if !ok {
                break;
            }
        }
        if !ok || hi - lo > PAD_FLAT {
            continue;
        }
        out.push(Cube { min: DVec3::new(c.x - h, lo - s, c.z - h), size: *s, key: IVec3::new(6, -1000 - k as i32, 0), kind: WIDE_FLOOR });
        n += 1;
        break;
    }
    n
}
