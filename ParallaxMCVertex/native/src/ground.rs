use rapier3d::glamx::IVec3;

use crate::prelude::*;

const SIDE: f64 = 0.3;
const FLUSH: f64 = 1e-7;
const INSIDE: f64 = 1e-3;

fn filled(class: u8) -> Option<(f64, f64)> {
    match class {
        terrain::SOLID => Some((0.0, 1.0)),
        terrain::SLAB_LOW => Some((0.0, 0.5)),
        terrain::SLAB_HIGH => Some((0.5, 1.0)),
        _ => None,
    }
}

fn covers(cell: i32, at: f64, slack: f64) -> bool {
    at + SIDE - slack > cell as f64 && at - SIDE + slack < cell as f64 + 1.0
}

pub(crate) fn lift(world: &World, height: f64, known: DVec3, foot: DVec3, reach: f64) -> Option<DVec3> {
    let side = DVec3::new(SIDE - FLUSH, 0.0, SIDE - FLUSH);
    let lo = (foot - side).floor().as_ivec3();
    let hi = (foot + side + DVec3::Y * (height + reach)).floor().as_ivec3();
    let mut top = foot.y;
    for y in lo.y..=hi.y {
        for z in lo.z..=hi.z {
            for x in lo.x..=hi.x {
                let Some((low, high)) = filled(world.class_at(IVec3::new(x, y, z).as_dvec3() + 0.5)) else {
                    continue;
                };
                let (low, mut high) = (y as f64 + low, y as f64 + high);
                let proven = covers(x, known.x, INSIDE) && covers(z, known.z, INSIDE) && known.y + INSIDE < high && known.y + height - INSIDE > low;
                if proven {
                    high = known.y;
                }
                if high > low && high > top + FLUSH && low < top + height - FLUSH {
                    top = high;
                }
            }
        }
    }
    (top <= foot.y + reach).then_some(DVec3::new(foot.x, top, foot.z))
}
