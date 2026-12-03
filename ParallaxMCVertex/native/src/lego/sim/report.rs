use rapier3d::glamx::DVec3;

use super::harness::{Sample, Sim};

#[derive(Clone, Debug, Default)]
pub struct Summary {
    pub forced: usize,
    pub pen_ticks: usize,
    pub pen_max: f64,
    pub inside_box: f64,
    pub jitter: usize,
    pub drift_h: f64,
    pub drift_v: f64,
    pub air: usize,
    pub boxes: f64,
    pub churn: usize,
    pub us_avg: f64,
    pub us_max: u32,
    pub progress: f64,
    pub fell: bool,
    pub bumps: usize,
    pub lego_us: f64,
    pub boxes_us: f64,
}

pub fn summarize(log: &[Sample], walk: Option<[f64; 2]>, idle: bool) -> Summary {
    let mut s = Summary::default();
    if log.is_empty() {
        return s;
    }
    let first = log[0].local;
    let mut us = 0u64;
    for (i, x) in log.iter().enumerate() {
        s.forced += x.forced as usize;
        if x.pen >= 0.04 {
            s.pen_ticks += 1;
        }
        s.pen_max = s.pen_max.max(x.pen);
        s.inside_box = s.inside_box.max(x.overlap);
        s.air += (!x.on_ground) as usize;
        s.boxes += x.boxes as f64;
        s.churn += x.churn;
        us += x.micros as u64;
        s.lego_us += x.lego_us as f64 / log.len() as f64;
        s.boxes_us += x.boxes_us as f64 / log.len() as f64;
        s.us_max = s.us_max.max(x.micros);
        if i > 0 {
            let d = x.local - log[i - 1].local;
            if idle && (d.y.abs() > 0.004 || (d.x * d.x + d.z * d.z).sqrt() > 0.004) {
                s.jitter += 1;
            }
            if !idle && d.y.abs() > 0.06 && x.on_ground && log[i - 1].on_ground {
                s.bumps += 1;
            }
        }
        let r = x.local - first;
        if idle {
            s.drift_h = s.drift_h.max((r.x * r.x + r.z * r.z).sqrt());
            s.drift_v = s.drift_v.max(r.y.abs());
        }
        if x.local.y < -2.0 {
            s.fell = true;
        }
    }
    s.boxes /= log.len() as f64;
    s.us_avg = us as f64 / log.len() as f64;
    if let Some(w) = walk {
        let d = log.last().unwrap().local - first;
        s.progress = d.x * w[0] + d.z * w[1];
    }
    s
}

impl Summary {
    pub fn line(&self) -> String {
        format!(
            "forcé{:>3} pén{:>3}/{:.2} dansB {:.3} trem{:>3} dér {:.3}/{:.3} air{:>3} sauts{:>2} av{:>5.2} n{:>5.1} ch{:>4} {:>4.0}µs/{:<5} lego{:>4.0} boîtes{:>4.0}{}",
            self.forced,
            self.pen_ticks,
            self.pen_max,
            self.inside_box,
            self.jitter,
            self.drift_h,
            self.drift_v,
            self.air,
            self.bumps,
            self.progress,
            self.boxes,
            self.churn,
            self.us_avg,
            self.us_max,
            self.lego_us,
            self.boxes_us,
            if self.fell { " TOMBÉ" } else { "" }
        )
    }
}

pub fn slice(sim: &Sim, dy: f64, half: f64, res: f64) -> String {
    let foot = sim.client.pos;
    let y = foot.y + dy;
    let f = sim.frame();
    let pb = sim.client.aabb();
    let n = (half * 2.0 / res).round() as i32;
    let mut out = format!("tranche y = pieds {:+.2} (monde {:.2}) · # boîte+matière  B boîte seule  o matière seule (trou)  @ joueur\n", dy, y);
    for iz in (0..n).rev() {
        let z = foot.z - half + (iz as f64 + 0.5) * res;
        let mut row = String::with_capacity(n as usize);
        for ix in 0..n {
            let x = foot.x - half + (ix as f64 + 0.5) * res;
            let p = DVec3::new(x, y, z);
            let in_box = sim.boxes.iter().any(|b| p.x >= b.min.x && p.x < b.max.x && p.y >= b.min.y && p.y < b.max.y && p.z >= b.min.z && p.z < b.max.z);
            let solid = sim.shell_inside(f.local(p).as_vec3());
            let me = p.x >= pb.min.x && p.x < pb.max.x && p.z >= pb.min.z && p.z < pb.max.z && p.y >= pb.min.y && p.y < pb.max.y;
            row.push(match (me, in_box, solid) {
                (true, true, _) => 'X',
                (true, false, true) => '!',
                (true, false, false) => '@',
                (false, true, true) => '#',
                (false, true, false) => 'B',
                (false, false, true) => 'o',
                _ => '.',
            });
        }
        out.push_str(&row);
        out.push('\n');
    }
    out
}

pub fn cubes(sim: &Sim, near: f64) -> String {
    let foot = sim.client.pos;
    let mut list: Vec<_> = sim.boxes.iter().filter(|b| (b.min.x + b.max.x) * 0.5 - foot.x < near && (b.min.z + b.max.z) * 0.5 - foot.z < near).collect();
    list.sort_by(|a, b| {
        let da = ((a.min + a.max) * 0.5 - foot).length();
        let db = ((b.min + b.max) * 0.5 - foot).length();
        da.partial_cmp(&db).unwrap()
    });
    let mut out = String::new();
    for b in list.iter().take(24) {
        let c = (b.min + b.max) * 0.5 - foot;
        out.push_str(&format!("  cube {:.3} centre rel ({:+.2},{:+.2},{:+.2}) bas {:+.3} haut {:+.3}\n", b.max.x - b.min.x, c.x, c.y, c.z, b.min.y - foot.y, b.max.y - foot.y));
    }
    out
}

pub fn side(sim: &Sim, back: f64, ahead: f64, below: f64, above: f64, res: f64) -> String {
    let foot = sim.client.pos;
    let f = sim.frame();
    let pb = sim.client.aabb();
    let nz = ((back + ahead) / res).round() as i32;
    let ny = ((below + above) / res).round() as i32;
    let mut out = String::from("vue de côté (z vers la droite, y vers le haut) · # boîte+matière  B boîte seule  o matière seule  @ joueur\n");
    for iy in (0..ny).rev() {
        let y = foot.y - below + (iy as f64 + 0.5) * res;
        let mut row = String::new();
        for iz in 0..nz {
            let z = foot.z - back + (iz as f64 + 0.5) * res;
            let p = DVec3::new(foot.x, y, z);
            let in_box = sim.boxes.iter().any(|b| p.x >= b.min.x && p.x < b.max.x && p.y >= b.min.y && p.y < b.max.y && p.z >= b.min.z && p.z < b.max.z);
            let solid = sim.shell_inside(f.local(p).as_vec3());
            let me = p.x >= pb.min.x && p.x < pb.max.x && p.z >= pb.min.z && p.z < pb.max.z && p.y >= pb.min.y && p.y < pb.max.y;
            row.push(match (me, in_box, solid) {
                (true, true, _) => 'X',
                (true, false, true) => '!',
                (true, false, false) => '@',
                (false, true, true) => '#',
                (false, true, false) => 'B',
                (false, false, true) => 'o',
                _ => '.',
            });
        }
        out.push_str(&row);
        out.push('\n');
    }
    out
}
