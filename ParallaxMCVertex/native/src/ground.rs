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

fn solids(world: &World, height: f64, known: DVec3, lo: DVec3, hi: DVec3) -> Vec<(DVec3, DVec3)> {
    let (lo, hi) = (lo.floor().as_ivec3(), hi.floor().as_ivec3());
    let mut out = Vec::new();
    for y in lo.y..=hi.y {
        for z in lo.z..=hi.z {
            for x in lo.x..=hi.x {
                let cell = IVec3::new(x, y, z).as_dvec3();
                let Some((low, high)) = filled(world.class_at(cell + 0.5)) else {
                    continue;
                };
                let (low, mut high) = (cell.y + low, cell.y + high);
                let proven = covers(x, known.x, INSIDE) && covers(z, known.z, INSIDE) && known.y + INSIDE < high && known.y + height - INSIDE > low;
                if proven {
                    high = known.y;
                }
                if high > low {
                    out.push((DVec3::new(cell.x, low, cell.z), DVec3::new(cell.x + 1.0, high, cell.z + 1.0)));
                }
            }
        }
    }
    out
}

pub(crate) fn lift(world: &World, height: f64, known: DVec3, foot: DVec3, reach: f64) -> Option<DVec3> {
    let side = DVec3::new(SIDE - FLUSH, 0.0, SIDE - FLUSH);
    let mut top = foot.y;
    for (lo, hi) in solids(world, height, known, foot - side, foot + side + DVec3::Y * (height + reach)) {
        if hi.y > top + FLUSH && lo.y < top + height - FLUSH {
            top = hi.y;
        }
    }
    (top <= foot.y + reach).then_some(DVec3::new(foot.x, top, foot.z))
}

fn crosses((lo, hi): (DVec3, DVec3), height: f64, from: DVec3, to: DVec3) -> bool {
    let lo = lo - DVec3::new(SIDE, height, SIDE) + INSIDE;
    let hi = hi + DVec3::new(SIDE, 0.0, SIDE) - INSIDE;
    let travel = to - from;
    let (mut enter, mut exit) = (0.0f64, 1.0f64);
    for k in 0..3 {
        if travel[k].abs() < FLUSH {
            if from[k] <= lo[k] || from[k] >= hi[k] {
                return false;
            }
            continue;
        }
        let (a, b) = ((lo[k] - from[k]) / travel[k], (hi[k] - from[k]) / travel[k]);
        enter = enter.max(a.min(b));
        exit = exit.min(a.max(b));
    }
    enter < exit
}

pub(crate) fn reachable(world: &World, height: f64, known: DVec3, to: DVec3) -> bool {
    let side = DVec3::new(SIDE, 0.0, SIDE);
    let walls = solids(world, height, known, known.min(to) - side, known.max(to) + side + DVec3::Y * height);
    let clear = |a: DVec3, b: DVec3| !walls.iter().any(|w| crosses(*w, height, a, b));
    let over = known.y.max(to.y);
    let (up, across) = (DVec3::new(known.x, over, known.z), DVec3::new(to.x, over, to.z));
    clear(known, to) || (clear(known, up) && clear(up, across) && clear(across, to))
}
