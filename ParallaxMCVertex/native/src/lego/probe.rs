use rapier3d::glamx::{DVec3, IVec3};

use super::frame::Frame;
use super::pack::*;
use super::shape::Table;
use super::shell::Shell;

pub(super) struct Probe<'a> {
    pub(super) shell: &'a Shell,
    pub(super) table: &'a Table,
    pub(super) frame: &'a Frame,
}

impl Probe<'_> {
    #[inline]
    pub(super) fn inside(&self, x: f64, y: f64, z: f64) -> bool {
        self.shell.inside(self.table, self.frame.local(DVec3::new(x, y, z)).as_vec3(), false)
    }

    pub(super) fn first(&self, x: f64, z: f64, s0: f64, s1: f64, want: bool) -> Option<f64> {
        let sign = if s1 >= s0 { 1.0 } else { -1.0 };
        let span = (s1 - s0).abs();
        let p0 = self.frame.local(DVec3::new(x, s0, z));
        let d = self.frame.local_dir(DVec3::new(0.0, sign, 0.0));
        let mut v = p0.floor().as_ivec3();
        let mut step = IVec3::ZERO;
        let mut tmax = DVec3::splat(f64::INFINITY);
        let mut tdelta = DVec3::splat(f64::INFINITY);
        for a in 0..3 {
            if d[a] > 1e-12 {
                step[a] = 1;
                tmax[a] = (v[a] as f64 + 1.0 - p0[a]) / d[a];
                tdelta[a] = 1.0 / d[a];
            } else if d[a] < -1e-12 {
                step[a] = -1;
                tmax[a] = (v[a] as f64 - p0[a]) / d[a];
                tdelta[a] = -1.0 / d[a];
            }
        }
        let mut t = 0.0f64;
        let tall = self.shell.tall;
        for _ in 0..64 {
            if t > span {
                return None;
            }
            let next = tmax.x.min(tmax.y).min(tmax.z).min(span);
            let id = self.shell.id(v);
            let partial = id >= super::shape::HALF || (tall && id == super::shape::EMPTY && self.shell.id(v - IVec3::Y) >= super::shape::CUSTOM);
            if !partial {
                if (id == super::shape::FULL) == want {
                    return Some(s0 + sign * t);
                }
            } else {
                let n = (((next - t) * 32.0).ceil() as i32).max(1);
                let mut prev = t;
                for k in 1..=n {
                    let tk = if k == n { next } else { t + (next - t) * k as f64 / n as f64 };
                    let mid = (prev + tk) * 0.5;
                    let probe = |tt: f64| self.shell.inside(self.table, (p0 + d * tt).as_vec3(), false) == want;
                    if probe(prev.max(t) + 1e-9) && k == 1 {
                        return Some(s0 + sign * t);
                    }
                    if probe(mid) || probe(tk - 1e-9) {
                        let (mut a, mut b) = (prev, tk);
                        for _ in 0..12 {
                            let m = (a + b) * 0.5;
                            if probe(m) {
                                b = m;
                            } else {
                                a = m;
                            }
                        }
                        return Some(s0 + sign * (a + b) * 0.5);
                    }
                    prev = tk;
                }
            }
            if next >= span {
                return None;
            }
            t = next;
            if tmax.x <= tmax.y && tmax.x <= tmax.z {
                v.x += step.x;
                tmax.x += tdelta.x;
            } else if tmax.y <= tmax.z {
                v.y += step.y;
                tmax.y += tdelta.y;
            } else {
                v.z += step.z;
                tmax.z += tdelta.z;
            }
        }
        None
    }

    pub(super) fn top(&self, x0: f64, z0: f64, s: f64, y0: f64, cs: f64) -> Option<(f64, f64)> {
        let mut best: Option<(f64, f64)> = None;
        let pts = [(0.5, 0.5), (0.1, 0.1), (0.9, 0.1), (0.1, 0.9), (0.9, 0.9)];
        for (u, v) in pts {
            let x = x0 + s * u;
            let z = z0 + s * v;
            let Some(b) = [y0 + 0.02, y0 + cs * 0.5, y0 - cs * 0.5].into_iter().find(|y| self.inside(x, *y, z)) else { continue };
            if let Some(t) = self.first(x, z, b, y0 + cs * 2.0, false) {
                best = Some(best.map_or((t, t), |(hi, lo): (f64, f64)| (hi.max(t), lo.min(t))));
            }
        }
        best
    }

    pub(super) fn bottom(&self, x0: f64, z0: f64, s: f64, y0: f64, cs: f64) -> Option<f64> {
        let mut best: Option<f64> = None;
        let pts = [(0.5, 0.5), (0.1, 0.1), (0.9, 0.1), (0.1, 0.9), (0.9, 0.9)];
        for (u, v) in pts {
            let x = x0 + s * u;
            let z = z0 + s * v;
            let Some(a) = [y0 + cs - 0.02, y0 + cs * 0.5, y0 + cs * 1.5].into_iter().find(|y| self.inside(x, *y, z)) else { continue };
            if let Some(t) = self.first(x, z, a, y0 - cs, false) {
                best = Some(best.map_or(t, |o: f64| o.min(t)));
            }
        }
        best
    }

    pub(super) fn side(&self, ax: usize, sx: f64, face: f64, a0: f64, a1: f64, y0: f64, y1: f64, out: f64, deep: f64) -> Option<f64> {
        let mut best: Option<f64> = None;
        let mut sum = 0.0;
        let mut cnt = 0;
        let step = 1.0 / 32.0;
        let n = ((out + deep) / step).ceil() as i32;
        let at = |s: f64, a: f64, y: f64| if ax == 0 { self.inside(s, y, a) } else { self.inside(a, y, s) };
        for u in [0.1, 0.5, 0.9] {
            for v in [0.1, 0.5, 0.9] {
                let a = a0 + (a1 - a0) * u;
                let y = y0 + (y1 - y0) * v;
                let start = face + sx * out;
                if at(start, a, y) {
                    best = Some(best.map_or(start, |b: f64| if sx > 0.0 { b.max(start) } else { b.min(start) }));
                    sum += start;
                    cnt += 1;
                    continue;
                }
                let mut prev = start;
                for k in 1..=n {
                    let s = start - sx * step * k as f64;
                    if at(s, a, y) {
                        let (mut lo, mut hi) = (prev, s);
                        for _ in 0..6 {
                            let m = (lo + hi) * 0.5;
                            if at(m, a, y) { hi = m; } else { lo = m; }
                        }
                        let f = (lo + hi) * 0.5;
                        best = Some(best.map_or(f, |b: f64| if sx > 0.0 { b.max(f) } else { b.min(f) }));
                        sum += f;
                        cnt += 1;
                        break;
                    }
                    prev = s;
                }
            }
        }
        if cnt > 0 && SIDE_MID.load(std::sync::atomic::Ordering::Relaxed) {
            let k = SIDE_BIAS.load(std::sync::atomic::Ordering::Relaxed) as f64 / 100.0;
            let mean = sum / cnt as f64;
            return best.map(|b| mean + (b - mean) * k);
        }
        best
    }
}
