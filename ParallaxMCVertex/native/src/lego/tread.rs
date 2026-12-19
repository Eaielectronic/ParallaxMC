use parallaxmc_engine::fast::FastMap;
use rapier3d::glamx::{DVec3, IVec3};

use super::CELL;
use super::pack::{Cube, LATTICE, ROUGH, View, WALL};
use super::player::STEP;

const REACH: f64 = 1.5;
const ABOVE_FOOT: f64 = 0.1;
const HEAD_MARGIN: f64 = 0.25;
const HALF_WIDTH: f64 = 0.3;
const EPS: f64 = 1e-6;
const MARGIN: f64 = 0.15;
const GROUNDED: f64 = 0.01;
const TOP_LEVEL: i32 = 3;
const WALL_CODE: i32 = 5;
const WALL_KEY: i32 = 1000;

#[derive(Clone, Copy, Debug)]
pub struct Seen {
    orig: f64,
    amount: f64,
}

pub type Sticky = FastMap<(IVec3, u8), Seen>;

pub fn max_climb() -> f64 {
    let c = crate::rider::STEEP_COS as f64;
    c / (1.0 - c * c).sqrt()
}

pub fn flatten(cubes: &mut [Cube], view: &View, sticky: &mut Sticky) {
    let run = max_climb();
    let y0 = ground(cubes, view).unwrap_or(view.foot.y + view.drift.y.max(0.0)) + ABOVE_FOOT;
    let mut next = Sticky::default();
    for (d, (axis, sign)) in [(0usize, 1.0f64), (0, -1.0), (2, 1.0), (2, -1.0)].into_iter().enumerate() {
        fill(cubes, view, y0, axis, sign, run, d as u8, sticky, &mut next);
    }
    *sticky = next;
}

fn ground(cubes: &[Cube], view: &View) -> Option<f64> {
    let f = view.foot;
    let under = |c: &&Cube| c.min.x < f.x + HALF_WIDTH && c.max().x > f.x - HALF_WIDTH && c.min.z < f.z + HALF_WIDTH && c.max().z > f.z - HALF_WIDTH;
    let top = cubes.iter().filter(under).map(|c| c.max().y).filter(|&t| t <= f.y + GROUNDED && t >= f.y - view.down).reduce(f64::max)?;
    (top < f.y - GROUNDED).then_some(top)
}

fn near(c: &Cube, axis: usize, sign: f64) -> f64 {
    if sign > 0.0 { c.min[axis] } else { -c.max()[axis] }
}

#[allow(clippy::too_many_arguments)]
fn fill(cubes: &mut [Cube], view: &View, y0: f64, axis: usize, sign: f64, run: f64, dir: u8, sticky: &Sticky, next: &mut Sticky) {
    let lat = 2 - axis;
    let (lo, hi) = view.swept();
    let f = view.foot;
    let front = sign * f[axis] + HALF_WIDTH;
    let y1 = f.y + STEP + view.height + HEAD_MARGIN;
    let me_lo = DVec3::new(f.x - HALF_WIDTH, f.y, f.z - HALF_WIDTH);
    let me_hi = DVec3::new(f.x + HALF_WIDTH, f.y + view.height, f.z + HALF_WIDTH);
    let reach = front + (view.drift[axis] * sign).max(0.0) + MARGIN;
    let horizon = reach + REACH;
    let orig: Vec<f64> = cubes.iter().map(|c| near(c, axis, sign)).collect();
    let mut amount: Vec<f64> = cubes.iter().zip(&orig).map(|(c, &o)| sticky.get(&(c.key, dir)).filter(|s| (s.orig - o).abs() < EPS).map_or_else(|| inherited(c, o, dir, sticky), |s| s.amount)).collect();
    let mut wall: Vec<usize> = Vec::new();
    for (i, c) in cubes.iter().enumerate() {
        let (a, b) = (c.min, c.max());
        let inside = a.x < me_hi.x && b.x > me_lo.x && a.y < me_hi.y && b.y > me_lo.y && a.z < me_hi.z && b.z > me_lo.z;
        if !inside && a[lat] < hi[lat] && b[lat] > lo[lat] && b.y > y0 && a.y < y1 && orig[i] >= front - EPS && orig[i] <= horizon {
            wall.push(i);
        }
    }
    if wall.len() >= 2 {
        let spans: Vec<(f64, f64, f64)> = wall.iter().map(|&i| (cubes[i].min.y, cubes[i].max().y, orig[i])).collect();
        let pulls = profile(&spans, y0, y1, front, run);
        for (k, target) in pulls {
            let i = wall[k];
            amount[i] = amount[i].max((orig[i] - target).min(orig[i] - reach));
        }
    }
    for (i, c) in cubes.iter_mut().enumerate() {
        if amount[i] > EPS {
            c.min[axis] -= sign * amount[i];
            next.insert((c.key, dir), Seen { orig: orig[i], amount: amount[i] });
        }
    }
}

fn cell(c: &Cube) -> Option<(IVec3, i32)> {
    let code = c.key.x.rem_euclid(8);
    let x = c.key.x.div_euclid(8);
    match c.kind {
        LATTICE | ROUGH if code <= TOP_LEVEL => Some((IVec3::new(x, c.key.y, c.key.z), code)),
        WALL => Some((IVec3::new(x, c.key.y - WALL_KEY, c.key.z), 0)),
        _ => None,
    }
}

fn inherited(c: &Cube, o: f64, dir: u8, sticky: &Sticky) -> f64 {
    let Some((at, level)) = cell(c) else { return 0.0 };
    let wall = (level == 0 && c.kind != WALL).then(|| IVec3::new(at.x * 8 + WALL_CODE, at.y + WALL_KEY, at.z));
    let lattice = (level.max(if c.kind == WALL { 0 } else { level + 1 })..=TOP_LEVEL).map(|l| {
        let s = 1 << l;
        (IVec3::new(at.x.div_euclid(s) * s * 8 + l, at.y.div_euclid(s) * s, at.z.div_euclid(s) * s), (s as f64) * CELL)
    });
    wall.map(|k| (k, CELL)).into_iter().chain(lattice).find_map(|(k, size)| {
        let seen = sticky.get(&(k, dir))?;
        (o >= seen.orig - EPS && o <= seen.orig + size + EPS).then(|| (o - (seen.orig - seen.amount)).max(0.0))
    }).unwrap_or(0.0)
}

pub fn profile(spans: &[(f64, f64, f64)], y0: f64, y1: f64, front: f64, run: f64) -> Vec<(usize, f64)> {
    let mut ys: Vec<f64> = Vec::with_capacity(spans.len() * 2 + 2);
    ys.push(y0);
    ys.push(y1);
    for &(a, b, _) in spans {
        for y in [a, b] {
            if y > y0 && y < y1 {
                ys.push(y);
            }
        }
    }
    ys.sort_by(|a, b| a.total_cmp(b));
    ys.dedup_by(|a, b| (*a - *b).abs() < EPS);
    let mut pull: Vec<Option<f64>> = vec![None; spans.len()];
    let mut held: Option<(f64, f64)> = None;
    for w in ys.windows(2) {
        let mid = (w[0] + w[1]) * 0.5;
        let covering = || spans.iter().enumerate().filter(move |(_, s)| s.0 <= mid && s.1 > mid);
        let Some(p) = covering().map(|(_, s)| s.2).reduce(f64::min) else {
            continue;
        };
        match held {
            Some((r, start)) if p > r + EPS && p - r < (w[0] - start) * run => {
                if r >= front - EPS {
                    for (k, s) in covering() {
                        if s.2 > r + EPS {
                            pull[k] = Some(pull[k].map_or(r, |t: f64| t.min(r)));
                        }
                    }
                }
            }
            _ => {
                let start = covering().filter(|(_, s)| s.2 <= p + EPS).map(|(_, s)| s.0).reduce(f64::min).unwrap_or(w[0]);
                held = Some((p, start));
            }
        }
    }
    pull.into_iter().enumerate().filter_map(|(k, t)| t.map(|t| (k, t))).collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn stack(faces: &[f64], rise: f64) -> Vec<(f64, f64, f64)> {
        faces.iter().enumerate().map(|(i, &f)| (i as f64 * rise, (i + 1) as f64 * rise, f)).collect()
    }

    fn after(spans: &[(f64, f64, f64)], front: f64) -> Vec<f64> {
        let moved = profile(spans, 0.01, 3.0, front, max_climb());
        spans.iter().enumerate().map(|(k, s)| moved.iter().find(|m| m.0 == k).map_or(s.2, |m| m.1)).collect()
    }

    #[test]
    fn mur_penche_devient_droit() {
        let faces: Vec<f64> = (0..10).map(|i| 0.5 + i as f64 * 0.25 * 4f64.to_radians().tan()).collect();
        let out = after(&stack(&faces, 0.25), 0.0);
        assert!(out.iter().all(|&f| (f - 0.5).abs() < 1e-9), "{out:?}");
    }

    #[test]
    fn escalier_garde_ses_marches() {
        let spans = vec![(0.0, 0.5, 0.5), (0.5, 1.0, 1.0), (1.0, 1.5, 1.5), (1.5, 3.0, 2.0)];
        let out = after(&spans, 0.0);
        assert_eq!(out, vec![0.5, 1.0, 1.5, 2.0]);
    }

    #[test]
    fn pente_douce_reste_marchable() {
        let faces: Vec<f64> = (0..8).map(|i| 0.4 + i as f64 * 0.25 / 40f64.to_radians().tan()).collect();
        let out = after(&stack(&faces, 0.25), 0.0);
        assert_eq!(out, faces);
    }

    #[test]
    fn pente_raide_devient_mur() {
        let faces: Vec<f64> = (0..8).map(|i| 0.4 + i as f64 * 0.25 / 60f64.to_radians().tan()).collect();
        let out = after(&stack(&faces, 0.25), 0.0);
        assert!(out.iter().all(|&f| (f - 0.4).abs() < 1e-9), "{out:?}");
    }

    #[test]
    fn rien_ne_suit_le_joueur() {
        let faces: Vec<f64> = (0..8).map(|i| 0.1 + i as f64 * 0.02).collect();
        assert_eq!(after(&stack(&faces, 0.25), 0.15), faces);
        let pressed = after(&stack(&faces, 0.25), 0.1);
        assert!(pressed.iter().all(|&f| (f - 0.1).abs() < 1e-9), "{pressed:?}");
    }

    #[test]
    fn surplomb_inchange() {
        let faces: Vec<f64> = (0..8).map(|i| 0.8 - i as f64 * 0.03).collect();
        let out = after(&stack(&faces, 0.25), 0.0);
        assert_eq!(out, faces);
    }
}
