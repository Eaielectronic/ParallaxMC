use std::collections::{HashMap, VecDeque};
use std::f32::consts::PI;

use crate::vec::IVec3;

use crate::Writer;

pub const K_SHAFT: u8 = 1;
pub const K_COG: u8 = 2;
pub const K_LARGE_COG: u8 = 3;
pub const K_GEARBOX: u8 = 4;
pub const K_MOTOR: u8 = 5;
pub const K_CRANK: u8 = 6;
pub const K_WATER_WHEEL: u8 = 7;
pub const K_ENGINE: u8 = 8;
pub const K_BEARING: u8 = 9;
pub const K_FAN: u8 = 10;
pub const K_DEPLOYER: u8 = 11;
pub const K_DRILL: u8 = 12;

pub const KS_OK: u8 = 0;
pub const KS_OVERSTRESSED: u8 = 1;
pub const KS_JAMMED: u8 = 2;

pub const OUT_KNODE: u8 = 11;
pub const OUT_KNET: u8 = 12;

pub const MAX_RPM: f32 = 256.0;

#[derive(Clone)]
pub struct KNode {
    pub id: i32,
    pub kind: u8,
    pub pos: IVec3,
    pub axis: u8,
    pub facing: u8,
    pub source: f32,
    pub cap: f32,
    pub impact: f32,
    pub speed: f32,
    pub net: i32,
    pub state: u8,
    pub factor: f32,
    pub phase: f32,
    sent: Option<(f32, i32, u8, f32, f32)>,
}

#[derive(Clone, Copy, PartialEq)]
pub struct KNet {
    pub stress: f32,
    pub cap: f32,
    pub state: u8,
    pub count: u16,
}

#[derive(Default)]
pub struct Kinetics {
    pub nodes: HashMap<i32, KNode>,
    at: HashMap<IVec3, i32>,
    dirty: bool,
    edges: HashMap<i32, Vec<(i32, f32, f32)>>,
    nets: HashMap<i32, KNet>,
    sent_nets: HashMap<i32, KNet>,
}

pub fn face_dir(f: u8) -> IVec3 {
    match f {
        0 => IVec3::NEG_X,
        1 => IVec3::X,
        2 => IVec3::NEG_Y,
        3 => IVec3::Y,
        4 => IVec3::NEG_Z,
        _ => IVec3::Z,
    }
}

fn axis_unit(a: u8) -> IVec3 {
    match a {
        0 => IVec3::X,
        1 => IVec3::Y,
        _ => IVec3::Z,
    }
}

fn model_angle(axis: u8, u: [f64; 3]) -> f64 {
    let m = match axis {
        0 => [-u[1], u[0], u[2]],
        2 => [u[0], u[2], -u[1]],
        _ => u,
    };
    m[2].atan2(m[0])
}

fn cross(a: [f64; 3], b: [f64; 3]) -> [f64; 3] {
    [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]]
}

fn dot(a: [f64; 3], b: [f64; 3]) -> f64 {
    a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
}

fn unit(axis: u8) -> [f64; 3] {
    let mut v = [0.0; 3];
    v[axis.min(2) as usize] = 1.0;
    v
}

fn bevel(axis_a: u8, axis_b: u8, sa: i32, sb: i32) -> Option<(f32, f32)> {
    let a = unit(axis_a);
    let b = unit(axis_b);
    let d = [a[0] * sa as f64 + b[0] * sb as f64, a[1] * sa as f64 + b[1] * sb as f64, a[2] * sa as f64 + b[2] * sb as f64];
    let ra = [b[0] * sb as f64, b[1] * sb as f64, b[2] * sb as f64];
    let rb = [ra[0] - d[0], ra[1] - d[1], ra[2] - d[2]];
    let va = cross(a, ra);
    let vb = cross(b, rb);
    let n = dot(vb, vb);
    if n < 1e-9 {
        return None;
    }
    let r = dot(va, vb) / n;
    let alpha_a = model_angle(axis_a, ra);
    let alpha_b = model_angle(axis_b, rb);
    let step = std::f64::consts::PI / 8.0;
    let phi = (-alpha_b - r * (std::f64::consts::PI / 16.0 - alpha_a)).rem_euclid(step);
    Some((r as f32, phi as f32))
}

fn opposite(f: u8) -> u8 {
    f ^ 1
}

impl Kinetics {
    pub fn set(&mut self, n: KNode) {
        if let Some(old) = self.nodes.get(&n.id) {
            self.at.remove(&old.pos);
        }
        self.at.insert(n.pos, n.id);
        self.nodes.insert(n.id, n);
        self.dirty = true;
    }

    pub fn node(id: i32, kind: u8, pos: IVec3, axis: u8, facing: u8, source: f32, cap: f32, impact: f32) -> KNode {
        KNode { id, kind, pos, axis: axis.min(2), facing: facing.min(5), source, cap, impact, speed: 0.0, net: id, state: KS_OK, factor: 1.0, phase: 0.0, sent: None }
    }

    pub fn remove(&mut self, id: i32) {
        if let Some(n) = self.nodes.remove(&id) {
            if self.at.get(&n.pos) == Some(&id) {
                self.at.remove(&n.pos);
            }
            self.dirty = true;
        }
    }

    pub fn set_gen(&mut self, id: i32, source: f32, cap: f32) {
        if let Some(n) = self.nodes.get_mut(&id) {
            if n.source != source || n.cap != cap {
                n.source = source;
                n.cap = cap;
                self.dirty = true;
            }
        }
    }

    pub fn set_impact(&mut self, id: i32, impact: f32) {
        if let Some(n) = self.nodes.get_mut(&id) {
            if n.impact != impact {
                n.impact = impact;
                self.dirty = true;
            }
        }
    }

    fn ports(n: &KNode) -> Vec<(u8, f32)> {
        match n.kind {
            K_SHAFT | K_COG | K_LARGE_COG | K_WATER_WHEEL | K_CRANK => vec![(n.axis * 2, 1.0), (n.axis * 2 + 1, 1.0)],
            K_GEARBOX => {
                let others: Vec<u8> = (0..3u8).filter(|a| *a != n.axis).collect();
                vec![(others[0] * 2, 1.0), (others[0] * 2 + 1, 1.0), (others[1] * 2, -1.0), (others[1] * 2 + 1, -1.0)]
            }
            K_MOTOR | K_ENGINE => vec![(n.facing, 1.0)],
            K_BEARING | K_FAN | K_DEPLOYER | K_DRILL => vec![(opposite(n.facing), 1.0)],
            _ => Vec::new(),
        }
    }

    fn rebuild_edges(&mut self) {
        self.edges.clear();
        let ids: Vec<i32> = self.nodes.keys().copied().collect();
        let add = |edges: &mut HashMap<i32, Vec<(i32, f32, f32)>>, a: i32, b: i32, r: f32, phi: f32| {
            edges.entry(a).or_default().push((b, r, phi));
            edges.entry(b).or_default().push((a, 1.0 / r, -phi / r));
        };
        for id in ids.iter() {
            let n = &self.nodes[id];
            for (f, ra) in Self::ports(n) {
                let q = n.pos + face_dir(f);
                let Some(&oid) = self.at.get(&q) else { continue };
                if oid <= *id {
                    continue;
                }
                let o = &self.nodes[&oid];
                if let Some((_, rb)) = Self::ports(o).into_iter().find(|(g, _)| *g == opposite(f)) {
                    add(&mut self.edges, *id, oid, ra / rb, 0.0);
                }
            }
            let gear = n.kind == K_COG || n.kind == K_LARGE_COG;
            if !gear {
                continue;
            }
            let plane: Vec<IVec3> = (0..3u8).filter(|a| *a != n.axis).map(axis_unit).collect();
            let (u, v) = (plane[0], plane[1]);
            if n.kind == K_COG {
                for d in [u, v] {
                    if let Some(&oid) = self.at.get(&(n.pos + d)) {
                        let o = &self.nodes[&oid];
                        if o.kind == K_COG && o.axis == n.axis {
                            add(&mut self.edges, *id, oid, -1.0, PI / 8.0);
                        }
                    }
                }
                for (su, sv) in [(1, 1), (1, -1), (-1, 1), (-1, -1)] {
                    if let Some(&oid) = self.at.get(&(n.pos + u * su + v * sv)) {
                        let o = &self.nodes[&oid];
                        if o.kind == K_LARGE_COG && o.axis == n.axis {
                            add(&mut self.edges, *id, oid, -0.5, PI / 16.0);
                        }
                    }
                }
            } else {
                let a = axis_unit(n.axis);
                for b_axis in (0..3u8).filter(|x| *x != n.axis) {
                    let b = axis_unit(b_axis);
                    for (sa, sb) in [(1, 1), (1, -1), (-1, 1), (-1, -1)] {
                        let Some(&oid) = self.at.get(&(n.pos + a * sa + b * sb)) else { continue };
                        if oid <= *id {
                            continue;
                        }
                        let o = &self.nodes[&oid];
                        if o.kind != K_LARGE_COG || o.axis != b_axis {
                            continue;
                        }
                        if let Some((r, phi)) = bevel(n.axis, b_axis, sa, sb) {
                            add(&mut self.edges, *id, oid, r, phi);
                        }
                    }
                }
                for d in [u * 2, v * 2] {
                    if let Some(&oid) = self.at.get(&(n.pos + d)) {
                        let o = &self.nodes[&oid];
                        if o.kind == K_LARGE_COG && o.axis == n.axis {
                            add(&mut self.edges, *id, oid, -1.0, PI / 16.0);
                        }
                    }
                }
            }
        }
    }

    pub fn solve(&mut self) {
        if !self.dirty {
            return;
        }
        self.dirty = false;
        self.rebuild_edges();
        let mut ids: Vec<i32> = self.nodes.keys().copied().collect();
        ids.sort_unstable();
        let mut factor: HashMap<i32, f64> = HashMap::new();
        let mut phase: HashMap<i32, f64> = HashMap::new();
        self.nets.clear();
        for start in ids.iter() {
            if factor.contains_key(start) {
                continue;
            }
            let mut comp: Vec<i32> = Vec::new();
            let mut jammed = false;
            let mut q = VecDeque::new();
            factor.insert(*start, 1.0);
            phase.insert(*start, 0.0);
            q.push_back(*start);
            while let Some(a) = q.pop_front() {
                comp.push(a);
                let fa = factor[&a];
                let pa = phase[&a];
                if let Some(list) = self.edges.get(&a) {
                    for (b, r, phi) in list.iter() {
                        let want = fa * *r as f64;
                        match factor.get(b) {
                            Some(fb) => {
                                if (fb - want).abs() > 1e-3 * want.abs().max(1e-6) {
                                    jammed = true;
                                }
                            }
                            None => {
                                factor.insert(*b, want);
                                phase.insert(*b, (pa * *r as f64 + *phi as f64).rem_euclid(2.0 * std::f64::consts::PI));
                                q.push_back(*b);
                            }
                        }
                    }
                }
            }
            let net = *comp.iter().min().unwrap();
            let mut reference: Option<f64> = None;
            let mut conflict = false;
            let mut cap = 0.0f32;
            for id in comp.iter() {
                let n = &self.nodes[id];
                if n.source.abs() < 1e-4 {
                    continue;
                }
                cap += n.cap;
                let r = n.source as f64 / factor[id];
                reference = match reference {
                    None => Some(r),
                    Some(old) => {
                        if old.signum() != r.signum() {
                            conflict = true;
                        }
                        Some(if r.abs() > old.abs() { r } else { old })
                    }
                };
            }
            let mut s_ref = reference.unwrap_or(0.0);
            let max_factor = comp.iter().map(|id| factor[id].abs()).fold(0.0f64, f64::max);
            if s_ref.abs() * max_factor > MAX_RPM as f64 {
                s_ref = s_ref.signum() * MAX_RPM as f64 / max_factor;
            }
            let mut stress = 0.0f32;
            for id in comp.iter() {
                let n = &self.nodes[id];
                stress += n.impact * (factor[id] * s_ref).abs() as f32;
            }
            let state = if jammed || conflict {
                KS_JAMMED
            } else if stress > cap + 1e-3 && s_ref != 0.0 {
                KS_OVERSTRESSED
            } else {
                KS_OK
            };
            for id in comp.iter() {
                let f = factor[id];
                let n = self.nodes.get_mut(id).unwrap();
                n.speed = if state == KS_OK { (f * s_ref) as f32 } else { 0.0 };
                n.net = net;
                n.state = state;
                n.factor = f as f32;
                n.phase = phase[id] as f32;
            }
            self.nets.insert(net, KNet { stress, cap, state, count: comp.len().min(u16::MAX as usize) as u16 });
        }
    }

    pub fn emit(&mut self, out: &mut Writer) {
        for n in self.nodes.values_mut() {
            let now = (n.speed, n.net, n.state, n.factor, n.phase);
            if n.sent != Some(now) {
                let st = out.begin(OUT_KNODE);
                out.i32(n.id);
                out.f32(n.speed);
                out.i32(n.net);
                out.u8(n.state);
                out.f32(n.factor);
                out.f32(n.phase);
                out.end(st);
                n.sent = Some(now);
            }
        }
        for (id, net) in self.nets.iter() {
            if self.sent_nets.get(id) != Some(net) {
                let st = out.begin(OUT_KNET);
                out.i32(*id);
                out.f32(net.stress);
                out.f32(net.cap);
                out.u8(net.state);
                out.u16(net.count);
                out.end(st);
            }
        }
        self.sent_nets = self.nets.clone();
    }

    pub fn speed(&self, id: i32) -> f32 {
        self.nodes.get(&id).map_or(0.0, |n| n.speed)
    }

    pub fn state(&self, id: i32) -> u8 {
        self.nodes.get(&id).map_or(KS_OK, |n| n.state)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn n(id: i32, kind: u8, p: [i32; 3], axis: u8, facing: u8, source: f32, cap: f32, impact: f32) -> KNode {
        Kinetics::node(id, kind, IVec3::new(p[0], p[1], p[2]), axis, facing, source, cap, impact)
    }

    #[test]
    fn gears_propagate_with_ratios() {
        let mut k = Kinetics::default();
        k.set(n(1, K_MOTOR, [0, 0, 0], 0, 1, 32.0, 4096.0, 0.0));
        k.set(n(2, K_SHAFT, [1, 0, 0], 0, 0, 0.0, 0.0, 0.0));
        k.set(n(3, K_COG, [2, 0, 0], 0, 0, 0.0, 0.0, 0.0));
        k.set(n(4, K_COG, [2, 1, 0], 0, 0, 0.0, 0.0, 0.0));
        k.set(n(5, K_LARGE_COG, [2, -1, 1], 0, 0, 0.0, 0.0, 0.0));
        k.set(n(6, K_SHAFT, [5, 5, 5], 1, 0, 0.0, 0.0, 0.0));
        k.solve();
        assert!((k.speed(2) - 32.0).abs() < 1e-3);
        assert!((k.speed(3) - 32.0).abs() < 1e-3);
        assert!((k.speed(4) + 32.0).abs() < 1e-3, "{}", k.speed(4));
        assert!((k.speed(5) + 16.0).abs() < 1e-3, "{}", k.speed(5));
        assert_eq!(k.speed(6), 0.0);
    }

    #[test]
    fn gearbox_turns_the_corner() {
        let mut k = Kinetics::default();
        k.set(n(1, K_MOTOR, [0, 0, 0], 0, 1, 32.0, 4096.0, 0.0));
        k.set(n(2, K_GEARBOX, [1, 0, 0], 1, 0, 0.0, 0.0, 0.0));
        k.set(n(3, K_SHAFT, [1, 0, 1], 2, 0, 0.0, 0.0, 0.0));
        k.set(n(4, K_SHAFT, [2, 0, 0], 0, 0, 0.0, 0.0, 0.0));
        k.solve();
        assert!((k.speed(4) - 32.0).abs() < 1e-3);
        assert!((k.speed(3) + 32.0).abs() < 1e-3, "{}", k.speed(3));
    }

    #[test]
    fn overstress_and_conflict_stop_the_network() {
        let mut k = Kinetics::default();
        k.set(n(1, K_MOTOR, [0, 0, 0], 0, 1, 32.0, 1000.0, 0.0));
        k.set(n(2, K_SHAFT, [1, 0, 0], 0, 0, 0.0, 0.0, 0.0));
        k.set(n(3, K_FAN, [2, 0, 0], 0, 1, 0.0, 0.0, 40.0));
        k.solve();
        assert_eq!(k.state(2), KS_OVERSTRESSED);
        assert_eq!(k.speed(3), 0.0);
        k.set_impact(3, 20.0);
        k.solve();
        assert_eq!(k.state(2), KS_OK);
        assert!((k.speed(3) - 32.0).abs() < 1e-3);
        k.set(n(4, K_MOTOR, [3, 0, 0], 0, 0, -32.0, 1000.0, 0.0));
        k.remove(3);
        k.set(n(5, K_SHAFT, [2, 0, 0], 0, 0, 0.0, 0.0, 0.0));
        k.solve();
        assert_eq!(k.state(2), KS_JAMMED, "deux moteurs face à face tournent en sens opposés");
    }

    #[test]
    fn gear_loop_with_odd_cogs_jams() {
        let mut k = Kinetics::default();
        k.set(n(1, K_MOTOR, [0, 0, -1], 2, 5, 16.0, 4096.0, 0.0));
        k.set(n(2, K_COG, [0, 0, 0], 2, 0, 0.0, 0.0, 0.0));
        k.set(n(3, K_COG, [1, 0, 0], 2, 0, 0.0, 0.0, 0.0));
        k.set(n(4, K_COG, [1, 1, 0], 2, 0, 0.0, 0.0, 0.0));
        k.set(n(5, K_COG, [0, 1, 0], 2, 0, 0.0, 0.0, 0.0));
        k.solve();
        assert_eq!(k.state(2), KS_OK, "quatre roues en carré tournent");
        assert!((k.speed(4) - 16.0).abs() < 1e-3);
    }
}
