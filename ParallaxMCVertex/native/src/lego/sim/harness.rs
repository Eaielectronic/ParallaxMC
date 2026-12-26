use std::collections::VecDeque;

use rapier3d::glamx::{DVec3, IVec3, Quat, Vec3};

use super::mc::{Aabb, Client, Input};
use super::scene::Scene;
use crate::lego::Frame;
use parallaxmc_engine::proto::{Reader, Writer};
use crate::{OUT_BOX, OUT_BOX_SYNC, OUT_RIDE, OUT_SETBACK};
use parallaxmc_engine::world::OUT_SECTION_REQ;

type Engine = parallaxmc_engine::Engine<crate::Vertex>;

pub const PID: i32 = 7;
pub const BODY: i32 = 1;
pub const BASE: [f64; 3] = [100.0, 40.0, 100.0];
pub const RESET: u8 = 4;

pub type Motion = Box<dyn Fn(u32) -> ([f32; 3], [f32; 3])>;
pub type Driver = Box<dyn Fn(u32, &Sim) -> (Input, f64)>;
type Change = (usize, Option<(DVec3, f32)>);
type Spot = (i64, i64, i64, i64);
type Batch = (Vec<Change>, Vec<Act>, Vec<Spot>, u32);

#[derive(Clone, Copy)]
struct Heard {
    pos: DVec3,
    ground: bool,
    confirmed: u32,
    ack: Option<u32>,
    ticked: u32,
    climb: f64,
}

fn spot(p: &DVec3, z: f32) -> Spot {
    ((p.x * 1e4).round() as i64, (p.y * 1e4).round() as i64, (p.z * 1e4).round() as i64, (z * 64.0) as i64)
}

#[derive(Clone, Copy, Debug)]
enum Act {
    Shift(DVec3),
    Setback(DVec3, DVec3),
    Push(DVec3),
    Gravity(f64),
    Slide(bool),
}

#[derive(Clone, Copy, Debug)]
pub struct Link {
    pub latency: usize,
    pub pipe: usize,
    pub vehicle_lag: bool,
    pub janitor: u32,
    pub lag_error: i32,
    pub burst: u32,
    pub up_burst: u32,
    pub hitch: u32,
    pub beats: bool,
}

impl Link {
    pub fn direct(latency: usize) -> Link {
        Link { latency, pipe: 0, vehicle_lag: false, janitor: 0, lag_error: 0, burst: 0, up_burst: 0, hitch: 0, beats: false }
    }

    pub fn server(latency: usize) -> Link {
        Link { latency, pipe: std::env::var("LEGO_PIPE").ok().and_then(|v| v.parse().ok()).unwrap_or(1), vehicle_lag: std::env::var("LEGO_VLAG").map_or(true, |v| v != "0"), janitor: 600, lag_error: 0, burst: 0, up_burst: 0, hitch: 0, beats: false }
    }

    fn lag(&self) -> usize {
        ((self.latency * 2 + 1 + self.pipe) as i32 + self.lag_error).max(1) as usize
    }
}

#[derive(Clone, Copy, Debug, Default)]
struct Shulker {
    vehicle: DVec3,
    at: DVec3,
    size: f32,
}

#[derive(Default)]
struct Java {
    gravity_sent: f64,
    slide_sent: bool,
    alive: Vec<bool>,
    reset_due: bool,
    sweeps: u32,
    parked: u32,
}

impl Java {
    fn sweep(&mut self, batch: &mut Vec<Change>, synced: bool) {
        for (i, c) in batch.iter() {
            if self.alive.len() <= *i {
                self.alive.resize(*i + 1, false);
            }
            self.alive[*i] = c.is_some();
        }
        if !synced {
            return;
        }
        self.sweeps += 1;
        let touched: std::collections::HashSet<usize> = batch.iter().map(|c| c.0).collect();
        for i in 0..self.alive.len() {
            if self.alive[i] && !touched.contains(&i) {
                self.alive[i] = false;
                self.parked += 1;
                batch.push((i, None));
            }
        }
    }
}

pub struct Setup {
    pub scene: Scene,
    pub rot: Quat,
    pub motion: Option<Motion>,
    pub link: Link,
    pub oracle: bool,
}

impl Setup {
    pub fn new(scene: Scene, rot: Quat) -> Setup {
        Setup { scene, rot, motion: None, link: Link::direct(0), oracle: false }
    }
}

#[derive(Clone, Debug, Default)]
pub struct Sample {
    pub tick: u32,
    pub local: DVec3,
    pub world: DVec3,
    pub on_ground: bool,
    pub forced: bool,
    pub pen: f64,
    pub boxes: usize,
    pub churn: usize,
    pub overlap: f64,
    pub micros: u32,
    pub lego_us: u32,
    pub boxes_us: u32,
    pub hit: bool,
    pub acts: String,
    pub vel: DVec3,
    pub floor: f64,
    pub jump: f64,
    pub ghosts: usize,
}

pub struct Sim {
    pub e: Engine,
    pub client: Client,
    pub tick: u32,
    pub log: Vec<Sample>,
    pub boxes: Vec<Aabb>,
    pub link: Link,
    pub flags: u8,
    motion: Option<Motion>,
    java: Java,
    shulkers: Vec<Option<Shulker>>,
    up: VecDeque<Heard>,
    up_last: Option<Heard>,
    ack: Option<u32>,
    ticked: u32,
    climb: f64,
    told: u32,
    setbacks: u32,
    handed: u32,
    confirmed: u32,
    placed: DVec3,
    keys_up: VecDeque<(f32, u8)>,
    native: VecDeque<(Vec<Change>, Vec<Act>, bool, Vec<Spot>)>,
    down: VecDeque<Batch>,
    pub ghosts: usize,
    pending: Writer,
    oracle: bool,
    lag: usize,
    frozen: u32,
    frames: VecDeque<Frame>,
    started: u32,
    inside: std::collections::HashSet<usize>,
}

fn triple(rd: &mut Reader) -> DVec3 {
    DVec3::new(rd.f64().unwrap(), rd.f64().unwrap(), rd.f64().unwrap())
}

fn records(buf: &[u8]) -> Vec<(u8, Vec<u8>)> {
    let mut out = Vec::new();
    let mut p = 0;
    while p + 3 <= buf.len() {
        let kind = buf[p];
        let len = u16::from_le_bytes([buf[p + 1], buf[p + 2]]) as usize;
        if len < 3 {
            break;
        }
        out.push((kind, buf[p + 3..p + len].to_vec()));
        p += len;
    }
    out
}

fn create(scene: &Scene, rot: Quat, moving: bool) -> Writer {
    let mut w = Writer::default();
    w.u8(3);
    w.i32(BODY);
    w.u8(if moving { 1 } else { 2 });
    w.u8(0);
    for v in BASE {
        w.f64(v);
    }
    for v in [rot.x, rot.y, rot.z, rot.w] {
        w.f32(v);
    }
    w.u32(scene.voxels.len() as u32);
    for (v, bits) in scene.voxels.iter() {
        w.i16(v.x as i16);
        w.i16(v.y as i16);
        w.i16(v.z as i16);
        w.u16(*bits);
    }
    for (id, parts) in scene.custom.iter() {
        w.u8(40);
        w.u16(*id);
        w.u8(parts.len() as u8);
        for p in parts {
            for b in p {
                w.u8(*b);
            }
        }
    }
    if !scene.shaped.is_empty() {
        w.u8(41);
        w.i32(BODY);
        w.u32(scene.shaped.len() as u32);
        for (v, id) in scene.shaped.iter() {
            w.i16(v.x as i16);
            w.i16(v.y as i16);
            w.i16(v.z as i16);
            w.u16(*id);
        }
    }
    w
}

impl Sim {
    pub fn rebuild(&mut self, scene: &Scene, rot: Quat) {
        self.pending.buf.extend_from_slice(&create(scene, rot, self.motion.is_some()).buf);
    }

    pub fn new(setup: Setup) -> Sim {
        let mut e = Engine::new();
        let w = create(&setup.scene, setup.rot, setup.motion.is_some());
        e.layer.cfg.box_lag = setup.link.vehicle_lag;
        e.step(&w.buf).unwrap();
        let link = setup.link;
        let lag_ticks = std::env::var("LEGO_LAG").ok().and_then(|v| v.parse().ok()).unwrap_or(link.lag());
        let mut sim = Sim {
            e,
            client: Client::new(DVec3::ZERO),
            tick: 0,
            log: Vec::new(),
            boxes: Vec::new(),
            link,
            flags: 0,
            motion: setup.motion,
            java: Java { gravity_sent: 0.08, ..Default::default() },
            shulkers: Vec::new(),
            up: VecDeque::new(),
            up_last: None,
            ack: None,
            ticked: 0,
            climb: 0.0,
            told: 0,
            setbacks: 0,
            handed: 0,
            confirmed: 0,
            placed: DVec3::ZERO,
            keys_up: VecDeque::new(),
            native: VecDeque::new(),
            ghosts: 0,
            down: VecDeque::new(),
            pending: Writer::default(),
            oracle: setup.oracle,
            lag: lag_ticks,
            frozen: (link.latency * 2 + link.pipe + 3) as u32,
            frames: VecDeque::new(),
            started: 0,
            inside: std::collections::HashSet::new(),
        };
        let spawn = DVec3::new(setup.scene.spawn[0], setup.scene.spawn[1], setup.scene.spawn[2]);
        sim.client.pos = sim.world(spawn + DVec3::new(0.0, 0.0005, 0.0));
        sim.client.on_ground = true;
        sim.client.ground = Some(0.0);
        sim.answer();
        sim
    }

    pub fn now(&self) -> Frame {
        let b = &self.e.bodies[&BODY];
        let (p, q) = self.e.body_world_pose(b);
        Frame::new(p, q, b.proto.com)
    }

    pub fn frame(&self) -> Frame {
        let delay = self.link.latency + self.link.pipe + self.link.vehicle_lag as usize;
        if delay == 0 || self.frames.is_empty() {
            return self.now();
        }
        let i = self.frames.len().saturating_sub(delay + 1);
        self.frames[i]
    }

    pub fn world(&self, local: DVec3) -> DVec3 {
        self.frame().world(local)
    }

    pub fn local(&self) -> DVec3 {
        self.frame().local(self.client.pos)
    }

    pub fn yaw_for(&self, dir_local: [f64; 2]) -> f64 {
        let f = self.frame();
        let d = f.to_world * DVec3::new(dir_local[0], 0.0, dir_local[1]);
        (-d.x).atan2(d.z).to_degrees()
    }

    fn answer(&mut self) {
        for (kind, data) in records(&self.e.out.buf) {
            if kind == OUT_SECTION_REQ {
                let mut rd = Reader::new(&data);
                let (x, y, z) = (rd.i32().unwrap(), rd.i32().unwrap(), rd.i32().unwrap());
                self.pending.u8(9);
                self.pending.i32(x);
                self.pending.i32(y);
                self.pending.i32(z);
                self.pending.u8(0);
                self.pending.u8(if y < 0 { parallaxmc_engine::terrain::SOLID } else { parallaxmc_engine::terrain::AIR });
            }
        }
    }

    pub fn penetration(&self) -> f64 {
        let f = self.frame();
        let b = &self.e.bodies[&BODY];
        let bb = self.client.aabb();
        let mut best = 0.0f64;
        for m in [0.01, 0.04, 0.08, 0.15, 0.25] {
            let lo = bb.min + DVec3::splat(m);
            let hi = bb.max - DVec3::splat(m);
            let mut hit = false;
            'scan: for iy in 0..=8 {
                for iz in 0..=3 {
                    for ix in 0..=3 {
                        let p = DVec3::new(lo.x + (hi.x - lo.x) * ix as f64 / 3.0, lo.y + (hi.y - lo.y) * iy as f64 / 8.0, lo.z + (hi.z - lo.z) * iz as f64 / 3.0);
                        if self.e.layer.shells[&b.id].inside(&self.e.layer.shapes, f.local(p).as_vec3(), false) {
                            hit = true;
                            break 'scan;
                        }
                    }
                }
            }
            if !hit {
                break;
            }
            best = m;
        }
        best
    }

    pub fn step(&mut self, input: Input) -> Sample {
        let mut w = std::mem::take(&mut self.pending);
        let warm = self.frozen > 0;
        if let Some(m) = &self.motion {
            let (lin, ang) = if warm { ([0.0; 3], [0.0; 3]) } else { m(self.tick - self.started) };
            w.u8(6);
            w.i32(BODY);
            for v in lin.iter().chain(ang.iter()) {
                w.f32(*v);
            }
        }
        if self.link.janitor > 0 && self.tick > 0 && self.tick.is_multiple_of(self.link.janitor) {
            self.java.reset_due = true;
        }
        let last = Heard { pos: self.client.pos, ground: self.client.on_ground, confirmed: self.confirmed, ack: self.ack, ticked: self.ticked, climb: self.climb };
        self.up.push_back(last);
        let held = self.link.up_burst > 0 && self.tick % self.link.up_burst == 1;
        if !held {
            while self.up.len() > self.link.latency {
                self.up_last = self.up.pop_front();
            }
            if self.up_last.is_none() {
                self.up_last = self.up.front().copied();
            }
        }
        let Heard { pos: mut seen, mut ground, confirmed, ack, ticked, climb } = self.up_last.unwrap_or(last);
        let mut flags = std::mem::take(&mut self.flags);
        if confirmed < self.setbacks {
            seen = self.placed;
            ground = false;
            flags |= crate::PF_WAIT;
        }
        if std::mem::take(&mut self.java.reset_due) {
            flags |= RESET;
        }
        let (lag, beats) = match ack.filter(|_| self.link.beats) {
            Some(a) => ((self.tick - a) as u8, (ticked - self.told) as u8),
            None => (self.lag as u8, crate::BEATS_UNKNOWN),
        };
        self.told = ticked;
        w.u8(42);
        w.i32(PID);
        w.buf.extend([lag, beats]);
        w.f32(climb as f32);
        w.u8(11);
        w.u16(1);
        w.i32(PID);
        for v in seen.to_array() {
            w.f64(v);
        }
        w.u8(ground as u8);
        w.u8(flags);
        let mut keys = 0u8;
        for (held, key) in [(input.forward > 0.0, crate::KEY_FORWARD), (input.forward < 0.0, crate::KEY_BACK), (input.strafe > 0.0, crate::KEY_LEFT), (input.strafe < 0.0, crate::KEY_RIGHT), (input.sprint, crate::KEY_SPRINT), (input.jump, crate::KEY_JUMP)] {
            keys |= if held { key } else { 0 };
        }
        self.keys_up.push_back((self.client.yaw as f32, keys));
        let (yaw, k) = if self.keys_up.len() > self.link.latency { self.keys_up.pop_front().unwrap() } else { *self.keys_up.front().unwrap() };
        w.u8(43);
        w.i32(PID);
        w.f32(yaw);
        w.u8(k);
        let t0 = std::time::Instant::now();
        self.e.step(&w.buf).unwrap();
        let f = self.now();
        self.frames.push_back(f);
        while self.frames.len() > 64 {
            self.frames.pop_front();
        }
        let micros = t0.elapsed().as_micros() as u32;
        let (changes, acts, synced) = self.read_out();
        self.answer();
        let truth: Vec<Spot> = self.e.layer.players.get(&PID).map(|p| p.boxes.sent().map(|(p, z)| spot(p, *z)).collect()).unwrap_or_default();
        self.native.push_back((changes, acts, synced, truth));
        while self.native.len() > self.link.pipe {
            let (mut ch, acts, synced, truth) = self.native.pop_front().unwrap();
            self.java.sweep(&mut ch, synced);
            self.down.push_back((ch, acts, truth, self.tick - self.link.pipe as u32));
        }
        let mut churn = 0;
        let mut applied = String::new();
        let mut jump = 0.0f64;
        let mut moved_slots: Vec<usize> = Vec::new();
        let mut truth: Option<Vec<Spot>> = None;
        let before = self.shulkers.clone();
        let pos0 = self.client.pos;
        let turns = if warm || self.link.hitch == 0 { 1 } else { [1, 0, 2].get((self.tick % self.link.hitch) as usize).copied().unwrap_or(1) };
        let hold = turns == 0 || self.link.burst > 0 && self.tick.is_multiple_of(self.link.burst);
        while !hold && self.down.len() > self.link.latency {
            let (ch, acts, t, step) = self.down.pop_front().unwrap();
            self.ack = Some(step);
            truth = Some(t);
            for a in acts.iter() {
                applied.push_str(&format!("{:?} ", a));
            }
            churn += ch.len();
            for (slot, v) in ch {
                if self.shulkers.len() <= slot {
                    self.shulkers.resize(slot + 1, None);
                }
                self.shulkers[slot] = match (self.shulkers[slot], v) {
                    (_, None) => None,
                    (None, Some((p, z))) => Some(Shulker { vehicle: p, at: p, size: z }),
                    (Some(old), Some((p, z))) => {
                        let at = if self.link.vehicle_lag && old.vehicle.distance_squared(p) > 1e-12 {
                            moved_slots.push(slot);
                            old.at
                        } else {
                            p
                        };
                        Some(Shulker { vehicle: p, at, size: z })
                    }
                };
            }
            for a in acts {
                if warm && !matches!(a, Act::Setback(..)) {
                    continue;
                }
                match a {
                    Act::Shift(d) => {
                        self.client.pos += d;
                        jump = jump.max(d.length());
                    }
                    Act::Setback(at, speed) => {
                        self.client.pos = at;
                        self.client.vel = speed;
                        self.confirmed += 1;
                    }
                    Act::Push(v) => self.client.vel += v,
                    Act::Gravity(g) => self.client.gravity = g,
                    Act::Slide(on) => {
                        self.client.friction_mod = if on { 0.0 } else { 1.0 };
                        self.client.air_mod = if on { crate::lego::ride::AIR_SLIDE } else { 1.0 };
                    }
                }
            }
        }
        if let Some(t) = truth {
            let live: std::collections::HashSet<Spot> = t.into_iter().collect();
            let shown: std::collections::HashSet<Spot> = self.shulkers.iter().flatten().map(|s| spot(&s.vehicle, s.size)).collect();
            self.ghosts = live.symmetric_difference(&shown).count();
        }
        self.boxes = if self.oracle { self.exact() } else { self.shulker_boxes() };
        if std::env::var_os("LEGO_BOXES").is_some() {
            let c = self.client.pos;
            let mut under: Vec<String> = self.boxes.iter().filter(|b| b.min.x < c.x + 0.3 && b.max.x > c.x - 0.3 && b.min.z < c.z + 0.3 && b.max.z > c.z - 0.3 && b.max.y < c.y + 0.7 && b.max.y > c.y - 1.5).map(|b| format!("{:+.3}/{:.2}@({:+.2},{:+.2})", b.max.y - c.y, b.max.x - b.min.x, (b.min.x + b.max.x) * 0.5 - c.x, (b.min.z + b.max.z) * 0.5 - c.z)).collect();
            under.sort();
            under.dedup();
            println!("    t{} client ({:.3},{:.4},{:.3}) serveur {:.4} sous: {}", self.tick, c.x, c.y, c.z, seen.y, under.join(" "));
        }
        if let Ok(v) = std::env::var("LEGO_NEAR") {
            let lim: f64 = v.parse().unwrap_or(0.25);
            let c = self.client.pos;
            let near = self.client.aabb();
            for b in self.boxes.iter() {
                let gap = (b.min - near.max).max(near.min - b.max).max(DVec3::ZERO);
                if gap.length() < lim && b.max.y > c.y + 0.05 {
                    println!("    t{} proche x {:+.3}..{:+.3} y {:+.3}..{:+.3} z {:+.3}..{:+.3} taille {:.3} écart {:.3}", self.tick, b.min.x - c.x, b.max.x - c.x, b.min.y - c.y, b.max.y - c.y, b.min.z - c.z, b.max.z - c.z, b.max.x - b.min.x, gap.length());
                }
            }
        }
        let pb = self.client.aabb();
        let mut floor = f64::MIN;
        for b in self.boxes.iter() {
            if b.min.x < pb.max.x && b.max.x > pb.min.x && b.min.z < pb.max.z && b.max.z > pb.min.z && b.max.y <= pb.min.y + 0.6 {
                floor = floor.max(b.max.y);
            }
        }
        if std::env::var_os("LEGO_WHY").is_some() {
            let me = self.client.aabb().deflate(1e-3);
            let mut now = std::collections::HashSet::new();
            for (i, sh) in self.shulkers.iter().enumerate() {
                let Some(sh) = sh else { continue };
                let b = Aabb::cube(sh.at, sh.size as f64);
                if !b.intersects(&me) {
                    continue;
                }
                now.insert(i);
                if self.inside.contains(&i) {
                    continue;
                }
                let why = match before.get(i).copied().flatten() {
                    _ if sh.at.distance(sh.vehicle) > 1e-9 => format!("en retard, véhicule à {:+.3}", sh.vehicle.y + sh.size as f64 - self.client.pos.y),
                    None => "apparue".to_string(),
                    Some(old) if old.size != sh.size || old.vehicle.distance(sh.vehicle) > 0.6 => format!("réaffectée depuis ({:+.2},{:+.3},{:+.2}) taille {:.2}", old.vehicle.x - pos0.x, old.vehicle.y + old.size as f64 - pos0.y, old.vehicle.z - pos0.z, old.size),
                    Some(old) => format!("déplacée de ({:+.3},{:+.3},{:+.3})", sh.vehicle.x - old.vehicle.x, sh.vehicle.y - old.vehicle.y, sh.vehicle.z - old.vehicle.z),
                };
                let c = self.client.pos;
                println!("    dans t{} emplacement {} taille {:.2} dessus {:+.3} centre ({:+.2},{:+.2}) | joueur y {:.3} -> {:.3} sol {} | {}", self.tick, i, sh.size, sh.at.y + sh.size as f64 - c.y, sh.at.x - c.x, sh.at.z - c.z, pos0.y, c.y, self.client.on_ground as u8, why);
            }
            self.inside = now;
        }
        let moved = if self.frozen > 0 {
            self.frozen -= 1;
            self.started = self.tick + 1;
            self.client.vel = DVec3::ZERO;
            super::mc::Moved::default()
        } else {
            if std::env::var_os("LEGO_MC").is_some() {
                println!("  tick {} pos {:.4?} vel {:.4?}", self.tick, self.client.pos, self.client.vel);
            }
            self.ticked += turns;
            (0..turns).fold(super::mc::Moved::default(), |_, turn| {
                if turn > 0 && !self.oracle {
                    self.settle_boxes(&moved_slots);
                    self.boxes = self.shulker_boxes();
                }
                let from = self.client.pos.y;
                let moved = self.client.tick(&input, &self.boxes);
                self.climb = self.client.pos.y - from;
                moved
            })
        };
        self.settle_boxes(&moved_slots);
        if self.link.vehicle_lag && !self.oracle {
            self.boxes = self.shulker_boxes();
        }
        let after = self.client.aabb().deflate(1e-7);
        let mut overlap = 0.0f64;
        for b in self.boxes.iter() {
            if b.intersects(&after) {
                let o = b.overlap(&after);
                overlap = overlap.max(o.x.min(o.y).min(o.z));
                if std::env::var_os("LEGO_IN").is_some() {
                    let c = self.client.pos;
                    println!("    t{} dans boîte x {:+.3}..{:+.3} y {:+.3}..{:+.3} z {:+.3}..{:+.3} taille {:.3}", self.tick, b.min.x - c.x, b.max.x - c.x, b.min.y - c.y, b.max.y - c.y, b.min.z - c.z, b.max.z - c.z, b.max.x - b.min.x);
                }
            }
        }
        let s = Sample {
            tick: self.tick,
            local: self.local(),
            world: self.client.pos,
            on_ground: self.client.on_ground,
            forced: moved.forced_pose,
            pen: self.penetration(),
            boxes: self.boxes.len(),
            churn,
            overlap,
            micros,
            lego_us: self.e.layer.lego_us,
            boxes_us: self.e.layer.boxes_us,
            hit: moved.horizontal_hit,
            acts: applied,
            vel: self.client.vel,
            floor: floor - self.client.pos.y,
            jump,
            ghosts: self.ghosts,
        };
        self.log.push(s.clone());
        self.tick += 1;
        s
    }

    fn settle_boxes(&mut self, moved: &[usize]) {
        for slot in moved {
            if let Some(sh) = self.shulkers[*slot].as_mut() {
                sh.at = sh.vehicle;
            }
        }
    }

    fn shulker_boxes(&self) -> Vec<Aabb> {
        self.shulkers.iter().flatten().map(|s| Aabb::cube(s.at, s.size as f64)).collect()
    }

    fn read_out(&mut self) -> (Vec<Change>, Vec<Act>, bool) {
        let mut changes = Vec::new();
        let mut ride: Vec<Act> = Vec::new();
        let mut synced = false;
        for (kind, data) in records(&self.e.out.buf) {
            let mut rd = Reader::new(&data);
            match kind {
                OUT_BOX => {
                    if rd.i32().unwrap() != PID {
                        continue;
                    }
                    let (slot, on) = (rd.u16().unwrap() as usize, rd.u8().unwrap());
                    let p = triple(&mut rd);
                    let s = rd.f32().unwrap();
                    changes.push((slot, if on == 1 { Some((p, s)) } else { None }));
                }
                OUT_BOX_SYNC => synced |= rd.i32().unwrap() == PID,
                OUT_RIDE => {
                    if rd.i32().unwrap() != PID {
                        continue;
                    }
                    let sh = triple(&mut rd);
                    let pu = triple(&mut rd);
                    let g = rd.f64().unwrap();
                    let slide = rd.u8().unwrap() != 0;
                    if self.java.slide_sent != slide {
                        self.java.slide_sent = slide;
                        ride.push(Act::Slide(slide));
                    }
                    if (self.java.gravity_sent - g).abs() > 1e-9 {
                        self.java.gravity_sent = g;
                        ride.push(Act::Gravity(g));
                    }
                    if sh.length_squared() > 1e-12 {
                        ride.push(Act::Shift(sh));
                    }
                    if pu.length_squared() > 1e-12 {
                        ride.push(Act::Push(pu));
                    }
                }
                OUT_SETBACK => {
                    if rd.i32().unwrap() != PID {
                        continue;
                    }
                    let at = triple(&mut rd);
                    rd.i32().unwrap();
                    triple(&mut rd);
                    let speed = triple(&mut rd);
                    self.placed = at;
                    self.setbacks += 1;
                    ride.push(Act::Setback(at, speed));
                }
                _ => {}
            }
        }
        let quiet = ride.is_empty();
        if quiet && std::mem::take(&mut self.java.slide_sent) {
            ride.push(Act::Slide(false));
        }
        if quiet && (self.java.gravity_sent - 0.08).abs() > 1e-9 {
            self.java.gravity_sent = 0.08;
            ride.push(Act::Gravity(0.08));
        }
        (changes, ride, synced)
    }

    pub fn keys(&self) -> String {
        self.e.layer.players[&PID].boxes.near(self.client.pos, 0.6, &[])
    }

    pub fn state(&self) -> String {
        let p = &self.e.layer.players[&PID];
        let v = |a: DVec3| format!("({:+.3} {:+.3} {:+.3})", a.x, a.y, a.z);
        format!("porteur {} air {} lag {} porté {} avance {} poussé {} appui {:?} attend {} tenue {} pente {} mur {}", p.carrier, p.airborne as u8, p.lag, v(p.now.along()), v(p.ahead(true)), v(p.pushed()), p.now.support.map(|s| s.top), p.keeper.waiting.is_some() as u8, v(p.now.hold), v(p.now.steep), v(p.now.brace))
    }

    pub fn setbacks(&self) -> u32 {
        self.setbacks.saturating_sub(self.handed)
    }

    pub fn hitched(&self) -> bool {
        self.link.hitch > 0 && (1..3).contains(&(self.log.last().map_or(0, |s| s.tick) % self.link.hitch))
    }

    pub fn settled(&self) -> bool {
        self.setbacks >= self.handed && self.confirmed == self.setbacks
    }

    pub fn hand_over(&mut self, spot: DVec3) {
        self.pending.u8(crate::HAND_OVER);
        self.pending.i32(PID);
        self.pending.i32(BODY);
        for v in spot.to_array() {
            self.pending.f64(v);
        }
        self.handed += 1;
    }

    pub fn run(&mut self, ticks: u32, driver: &Driver) {
        for _ in 0..ticks {
            let (i, yaw) = driver(self.tick, self);
            self.client.yaw = yaw;
            self.step(i);
        }
    }

    pub fn exact(&self) -> Vec<Aabb> {
        let f = self.frame();
        let b = &self.e.bodies[&BODY];
        let r = 1.0 / 16.0;
        let c = self.client.pos;
        let lo = ((c - DVec3::new(1.3, 0.9, 1.3)) / r).floor().as_ivec3();
        let hi = ((c + DVec3::new(1.3, 2.6, 1.3)) / r).ceil().as_ivec3();
        let n = hi - lo;
        let mut solid = vec![false; (n.x * n.y * n.z) as usize];
        let at = |x: i32, y: i32, z: i32| ((y * n.z + z) * n.x + x) as usize;
        for y in 0..n.y {
            for z in 0..n.z {
                for x in 0..n.x {
                    let p = (lo + IVec3::new(x, y, z)).as_dvec3() * r + DVec3::splat(r * 0.5);
                    solid[at(x, y, z)] = self.e.layer.shells[&b.id].inside(&self.e.layer.shapes, f.local(p).as_vec3(), false);
                }
            }
        }
        let mut out = Vec::new();
        for y in 0..n.y {
            for z in 0..n.z {
                for x in 0..n.x {
                    if !solid[at(x, y, z)] {
                        continue;
                    }
                    let open = |dx: i32, dy: i32, dz: i32| {
                        let (a, b, c) = (x + dx, y + dy, z + dz);
                        a < 0 || b < 0 || c < 0 || a >= n.x || b >= n.y || c >= n.z || !solid[at(a, b, c)]
                    };
                    if open(1, 0, 0) || open(-1, 0, 0) || open(0, 1, 0) || open(0, -1, 0) || open(0, 0, 1) || open(0, 0, -1) {
                        let m = (lo + IVec3::new(x, y, z)).as_dvec3() * r;
                        out.push(Aabb { min: m, max: m + DVec3::splat(r) });
                    }
                }
            }
        }
        out
    }

    pub fn local_of(&self, p: DVec3) -> DVec3 {
        self.frame().local(p)
    }

    pub fn shell_inside(&self, local: Vec3) -> bool {
        self.e.layer.shells[&BODY].inside(&self.e.layer.shapes, local, false)
    }
}
