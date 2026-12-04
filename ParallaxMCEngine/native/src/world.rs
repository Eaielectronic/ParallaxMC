use std::collections::{HashMap, HashSet};
use std::time::Instant;

use rapier3d::glamx::{DVec3, IVec3, Quat, Vec3};
use rapier3d::prelude::*;

use crate::body::*;
use crate::layer::{Layer, Plain};
use crate::proto::{Reader, Writer};
use crate::terrain::{self, Section};

pub const ABI: u32 = 1;

pub const OUT_HEADER: u8 = 1;
pub const OUT_BODY_INFO: u8 = 2;
pub const OUT_BODY_POSE: u8 = 3;
pub const OUT_SECTION_REQ: u8 = 4;
pub const OUT_SECTION_EVICT: u8 = 9;
pub const OUT_CONTACTS: u8 = 10;
pub const OUT_PROF: u8 = 15;
const PROF_EVERY: u32 = 102;
const PROF_SAMPLE: u32 = 17;
const TIER_EVERY: u32 = 5;
const TIER_MOVE: f64 = 2.0;
const TIER_LEAD: f64 = 0.35;

pub const STATE_AWAKE: u8 = 0;
pub const STATE_SLEEPING: u8 = 1;
pub const STATE_FROZEN: u8 = 2;
pub const STATE_SLOW: u8 = 3;
pub const STATE_WAITING: u8 = 4;

pub struct Config {
    pub gravity: f32,
    pub substeps: u32,
    pub solver_iters: usize,
    pub fast_radius: f32,
    pub sim_radius: f32,
    pub slot_count: usize,
    pub box_reach: f32,
    pub player_mass: f32,
    pub buoyancy: bool,
    pub weight: bool,
    pub slow_period: u32,
    pub max_requests: usize,
    pub section_ttl: u32,
    pub water_density: f32,
    pub water_drag: f32,
}

impl Default for Config {
    fn default() -> Self {
        Self {
            gravity: -9.81 * 2.0,
            substeps: 1,
            solver_iters: 8,
            fast_radius: 48.0,
            sim_radius: 128.0,
            slot_count: 240,
            box_reach: 15.0,
            player_mass: 80.0,
            buoyancy: true,
            weight: true,
            slow_period: 4,
            max_requests: 48,
            section_ttl: 400,
            water_density: 1000.0,
            water_drag: 900.0,
        }
    }
}

pub struct Presence {
    pub pos: DVec3,
    pub seen: u32,
}

struct PairFilter {
    pairs: HashSet<(ColliderHandle, RigidBodyHandle)>,
}

impl PhysicsHooks for PairFilter {
    fn filter_contact_pair(&self, c: &PairFilterContext) -> Option<SolverFlags> {
        if let Some(b) = c.rigid_body2
            && self.pairs.contains(&(c.collider1, b)) {
                return None;
            }
        if let Some(b) = c.rigid_body1
            && self.pairs.contains(&(c.collider2, b)) {
                return None;
            }
        Some(SolverFlags::COMPUTE_RIGID_IMPULSES)
    }
}

pub struct World {
    pub cfg: Config,
    pub tick: u32,
    pub origin: DVec3,
    pub origin_set: bool,
    pub lanes: [PhysicsWorld; 2],
    pub bodies: crate::fast::FastMap<i32, Body>,
    pub sections: crate::fast::FastMap<IVec3, Section>,
    pub requested: crate::fast::FastMap<IVec3, u32>,
    pub materials: Vec<Material>,
    pub players: crate::fast::FastMap<i32, Presence>,
    pub out: Writer,
    pub last_step_us: u32,
    pub order: Vec<i32>,
    pub weights: Vec<(i32, Vec3, Vec3)>,
    pub loads: Vec<(i32, Vec3, Vec3)>,
    pub joints: HashMap<i32, JointDef>,
    pub wheels: HashMap<i32, WheelSus>,
    pub wind: Wind,
    pub watch: Vec<i32>,
    diag_prev: HashMap<i32, (bool, u8, bool, bool, DVec3)>,
    ground: [Option<RigidBodyHandle>; 2],
    pub stage: &'static str,
    pub prof: Vec<(&'static str, u64)>,
    pub prof_at: Option<Instant>,
    pub prof_ticks: u32,
    pub tier_aabb: HashMap<i32, (usize, Vec3, Quat, Vec3, Vec3)>,
    pub tier_seen: HashMap<i32, DVec3>,
    pub tier_count: usize,
    pub tier_tick: u32,
    pub tier_force: bool,
    pub removed: Vec<i32>,
}

fn lane_world(gravity: f32, iters: usize) -> PhysicsWorld {
    let mut w = PhysicsWorld::new();
    w.gravity = Vec3::new(0.0, gravity, 0.0);
    w.integration_parameters.num_solver_iterations = iters.max(1);
    w
}


pub const JOINT_FIXED: u8 = 0;
pub const JOINT_HINGE: u8 = 1;
pub const JOINT_BALL: u8 = 2;
pub const JOINT_ROPE: u8 = 3;
pub const JOINT_ELASTIC: u8 = 4;
pub const JOINT_FLEX: u8 = 5;

impl JointDef {
    fn drive_active(&self) -> bool {
        self.kind == JOINT_HINGE && self.motor_force > 0.0 && self.motor_vel.abs() > 1e-4
    }
}

#[derive(Clone, Copy)]
pub struct Wind {
    pub speed: f32,
    pub dir: f32,
    pub gust: f32,
    pub thermal: f32,
}

impl Default for Wind {
    fn default() -> Self {
        Self { speed: 0.0, dir: 0.0, gust: 0.35, thermal: 6.0 }
    }
}

impl Wind {
    pub fn at(&self, x: f32, y: f32, z: f32, tick: u32) -> Vec3 {
        if self.speed <= 0.0 {
            return Vec3::ZERO;
        }
        let t = tick as f32 / 20.0;
        let th = self.dir + 0.5 * (t * std::f32::consts::TAU / 600.0).sin();
        let g = 1.0 + self.gust * ((x * 0.031 + t * 0.21).sin() * (z * 0.027 - t * 0.17).sin() + 0.5 * ((x + z) * 0.013 + t * 0.37).sin());
        let alt = (1.0 + ((y - 64.0) / 80.0).max(-0.6)).clamp(0.4, 3.0);
        let s = self.speed * alt * g.max(0.0);
        Vec3::new(th.cos() * s, 0.0, th.sin() * s)
    }
}

pub struct WheelSus {
    pub wheel: i32,
    pub chassis: i32,
    pub wh: RigidBodyHandle,
    pub ch: RigidBodyHandle,
    pub anchor: Vec3,
    pub off: Vec3,
    pub rel: Quat,
    pub axa: Vec3,
    pub radius: f32,
    pub shape: SharedShape,
    pub rc: f32,
    pub srot: Quat,
    pub angle: f32,
    pub x: f32,
    pub rate: f32,
    pub dir: f32,
    pub contact: bool,
    pub ground: Vec3,
    pub load: Vec3,
}

pub struct JointDef {
    pub a: i32,
    pub b: i32,
    pub kind: u8,
    pub ga: DVec3,
    pub gb: DVec3,
    pub axa: Vec3,
    pub axb: Vec3,
    pub rel: Quat,
    pub len: f32,
    pub motor_vel: f32,
    pub motor_force: f32,
    pub handle: Option<(usize, ImpulseJointHandle, RigidBodyHandle, RigidBodyHandle)>,
}

const MASS_RATIO: f32 = 3.0;
pub const AERO_SURFACE: u8 = 1;
pub const AERO_LEVI: u8 = 2;
pub const AERO_DRAG: u8 = 3;
const AERO_UNIT: f32 = 1000.0;
const PRESSURE: [(f32, f32, f32); 5] = [
    (-38.366277, 1.5, -0.006),
    (63.0, 1.0, -0.004),
    (263.0, 0.449329, -0.001797),
    (280.0, 0.419786, -0.001679),
    (320.0, 0.0, -0.020989),
];

pub fn air_pressure(y: f32) -> f32 {
    if y <= PRESSURE[0].0 {
        return PRESSURE[0].1;
    }
    for w in PRESSURE.windows(2) {
        let (x0, v0, s0) = w[0];
        let (x1, v1, s1) = w[1];
        if y <= x1 {
            let h = x1 - x0;
            let t = (y - x0) / h;
            let t2 = t * t;
            let t3 = t2 * t;
            let v = (2.0 * t3 - 3.0 * t2 + 1.0) * v0 + (t3 - 2.0 * t2 + t) * h * s0 + (-2.0 * t3 + 3.0 * t2) * v1 + (t3 - t2) * h * s1;
            return v.clamp(0.0, 1.5);
        }
    }
    0.0
}
pub const REST_TICKS: u16 = 10;
const REST_MOVE: f64 = 0.002;
const PIN_SKIN: f64 = 0.02;
const REST_BAND: f64 = 0.06;

mod bodies;
mod contacts;
mod debug;
mod forces;
mod joints;
mod output;
mod sections;
mod solve;
mod wheels;

impl World {
    pub fn new() -> Self {
        let cfg = Config::default();
        let lanes = [lane_world(cfg.gravity, cfg.solver_iters), lane_world(cfg.gravity, cfg.solver_iters)];
        Self {
            cfg,
            tick: 0,
            origin: DVec3::ZERO,
            origin_set: false,
            lanes,
            bodies: Default::default(),
            sections: Default::default(),
            requested: Default::default(),
            materials: vec![Material::default()],
            players: Default::default(),
            out: Writer::default(),
            last_step_us: 0,
            diag_prev: HashMap::new(),
            order: Vec::new(),
            weights: Vec::new(),
            loads: Vec::new(),
            joints: HashMap::new(),
            wheels: HashMap::new(),
            wind: Wind::default(),
            watch: Vec::new(),
            ground: [None, None],
            stage: "",
            prof: Vec::new(),
            prof_at: None,
            prof_ticks: 0,
            tier_aabb: HashMap::new(),
            tier_seen: HashMap::new(),
            tier_count: 0,
            tier_tick: 0,
            tier_force: true,
            removed: Vec::new(),
        }
    }
}

impl Default for World {
    fn default() -> Self {
        Self::new()
    }
}

#[repr(C)]
pub struct Engine<L: Layer = Plain> {
    pub world: World,
    pub layer: L,
}

impl<L: Layer> std::ops::Deref for Engine<L> {
    type Target = World;

    fn deref(&self) -> &World {
        &self.world
    }
}

impl<L: Layer> std::ops::DerefMut for Engine<L> {
    fn deref_mut(&mut self) -> &mut World {
        &mut self.world
    }
}

impl<L: Layer> Default for Engine<L> {
    fn default() -> Self {
        Self::new()
    }
}

impl<L: Layer> Engine<L> {
    pub fn new() -> Self {
        Self { world: World::new(), layer: L::default() }
    }

    pub fn step(&mut self, cmds: &[u8]) -> Result<(), String> {
        let t0 = Instant::now();
        let w = &mut self.world;
        let layer = &mut self.layer;
        w.out.clear();
        w.tick = w.tick.wrapping_add(1);
        w.lap("apply");
        Self::apply(w, layer, cmds)?;
        let tick = w.tick;
        let gone: Vec<i32> = w.players.iter().filter(|(_, p)| p.seen != tick).map(|(k, _)| *k).collect();
        for pid in gone {
            w.players.remove(&pid);
            layer.left(w, pid);
        }
        w.order.clear();
        let ids: Vec<i32> = w.bodies.keys().copied().collect();
        w.order.extend(ids);
        w.order.sort_unstable();
        w.lap("update_tiers");
        if w.tiers_due() {
            w.update_tiers();
        }
        w.lap("sync_joints");
        w.sync_joints();
        w.lap("balance_masses");
        w.balance_masses();
        w.lap("separate");
        w.separate();
        w.lap("terrain_needs");
        w.terrain_needs();
        w.lap("evict_sections");
        w.evict_sections();
        w.lap("snapshot_prev");
        w.snapshot_prev();
        w.lap("detect_support");
        layer.support(w);
        w.lap("apply_forces");
        w.weights.clear();
        let loads = std::mem::take(&mut w.loads);
        w.weights.extend(loads);
        layer.loads(w);
        w.lap("block_kinematics");
        w.block_kinematics();
        let sub = w.cfg.substeps.max(1);
        w.lanes[0].integration_parameters.dt = 0.05 / sub as f32;
        w.lap("thermals");
        w.thermals();
        w.lap("gate_joints");
        w.gate_joints();
        w.lap("drive_proxies");
        let mut hooks = PairFilter { pairs: HashSet::new() };
        layer.proxies(w, &mut hooks.pairs);
        for _ in 0..sub {
            w.lap("buoyancy");
            w.buoyancy(0);
            w.lap("aero");
            w.aero(0, 0.05 / sub as f32);
            w.lap("suspension");
            w.suspension(0.05 / sub as f32);
            w.lap("rapier0");
            w.lanes[0].step_with_events(&hooks, &());
        }
        let slow_now = w.tick.is_multiple_of(w.cfg.slow_period.max(1));
        if slow_now {
            w.lanes[1].integration_parameters.dt = 0.05 * w.cfg.slow_period.max(1) as f32 / sub as f32;
            for _ in 0..sub {
                w.buoyancy(1);
                w.aero(1, 0.05 * w.cfg.slow_period.max(1) as f32 / sub as f32);
                w.lap("rapier1");
                w.lanes[1].step();
            }
        }
        crate::diag::poll(w.tick);
        w.lap("calm_and_rescue");
        let mut carried = HashSet::new();
        let mut proxies = HashSet::new();
        layer.holds(w, &mut carried, &mut proxies);
        w.calm_and_rescue(&carried, &proxies);
        w.lap("update_rest");
        w.update_rest();
        layer.react(w);
        if crate::diag::on() {
            let mut rev: HashMap<(usize, RigidBodyHandle), String> = HashMap::new();
            layer.labels(w, &mut rev);
            w.diag_bodies(&mut rev);
            layer.diag(w, &rev);
        }
        layer.settle(w);
        w.lap("emit_bodies");
        w.emit_bodies(slow_now);
        w.lap("emit_contacts");
        w.emit_contacts();
        w.lap("fin");
        let us = t0.elapsed().as_micros().min(u32::MAX as u128) as u32;
        w.last_step_us = us;
        if crate::diag::on() {
            crate::diag::line(format!("T {} us={}{} players={}", w.tick, us, layer.timing(), w.players.len()));
            crate::diag::flush();
        }
        let (mut active, mut sleeping, mut frozen) = (0u16, 0u16, 0u16);
        for b in w.bodies.values() {
            match b.sent_state {
                STATE_SLEEPING => sleeping += 1,
                STATE_FROZEN | STATE_WAITING => frozen += 1,
                _ => active += 1,
            }
        }
        let s = w.out.begin(OUT_HEADER);
        w.out.u32(w.tick);
        w.out.u32(us);
        w.out.u16(active);
        w.out.u16(sleeping);
        w.out.u16(frozen);
        w.out.u32(w.sections.len() as u32);
        w.out.u16(w.players.len() as u16);
        w.out.end(s);
        w.prof_ticks += 1;
        if w.prof_ticks >= PROF_EVERY {
            let s = w.out.begin(OUT_PROF);
            w.out.u32(w.prof_ticks);
            w.out.u8(w.prof.len().min(255) as u8);
            for (name, ns) in w.prof.iter().take(255) {
                w.out.u8(name.len() as u8);
                for c in name.bytes() {
                    w.out.u8(c);
                }
                w.out.f64(*ns as f64 / 1000.0 / (w.prof_ticks / PROF_SAMPLE).max(1) as f64);
            }
            w.out.end(s);
            for e in w.prof.iter_mut() {
                e.1 = 0;
            }
            w.prof_ticks = 0;
        }
        Ok(())
    }

    fn removals(w: &mut World, layer: &mut L) {
        while !w.removed.is_empty() {
            let gone = std::mem::take(&mut w.removed);
            for id in gone {
                layer.body_removed(w, id);
            }
        }
    }

    fn apply(w: &mut World, layer: &mut L, cmds: &[u8]) -> Result<(), String> {
        let mut r = Reader::new(cmds);
        while r.left() > 0 {
            let op = r.u8()?;
            match op {
                1 => {
                    let c = &mut w.cfg;
                    c.gravity = r.f32()?;
                    c.substeps = r.u8()? as u32;
                    c.solver_iters = r.u8()? as usize;
                    c.fast_radius = r.f32()?;
                    c.sim_radius = r.f32()?;
                    c.slot_count = r.u8()? as usize;
                    c.box_reach = r.f32()?;
                    c.player_mass = r.f32()?;
                    c.buoyancy = r.u8()? != 0;
                    c.weight = r.u8()? != 0;
                    c.slow_period = r.u8()?.max(1) as u32;
                    c.max_requests = r.u8()? as usize;
                    c.section_ttl = r.u16()? as u32;
                    c.water_density = r.f32()?;
                    c.water_drag = r.f32()?;
                    for l in w.lanes.iter_mut() {
                        l.gravity = Vec3::new(0.0, c.gravity, 0.0);
                        l.integration_parameters.num_solver_iterations = c.solver_iters.max(1);
                    }
                    layer.configured(w);
                }
                2 => {
                    let id = r.u16()? as usize;
                    let m = Material { density: r.f32()?, friction: r.f32()?, restitution: r.f32()? };
                    if w.materials.len() <= id {
                        w.materials.resize(id + 1, Material::default());
                    }
                    w.materials[id] = m;
                }
                3 => {
                    let id = r.i32()?;
                    let kind = r.u8()?;
                    let flags = r.u8()?;
                    let pos = DVec3::new(r.f64()?, r.f64()?, r.f64()?);
                    let rot = Quat::from_xyzw(r.f32()?, r.f32()?, r.f32()?, r.f32()?).normalize();
                    let n = r.u32()? as usize;
                    let mut voxels = Vec::with_capacity(n);
                    for _ in 0..n {
                        let x = r.i16()? as i32;
                        let y = r.i16()? as i32;
                        let z = r.i16()? as i32;
                        let m = r.u16()?;
                        voxels.push((IVec3::new(x, y, z), m));
                    }
                    if n > 0 {
                        let replaced = w.bodies.contains_key(&id);
                        w.create_body(id, kind, flags, pos, rot, &voxels);
                        if replaced {
                            w.removed.retain(|r| *r != id);
                            Self::removals(w, layer);
                            layer.body_replaced(w, id);
                        } else {
                            Self::removals(w, layer);
                            layer.body_added(w, id);
                        }
                    }
                }
                4 => {
                    let id = r.i32()?;
                    w.remove_body(id);
                    Self::removals(w, layer);
                }
                5 => {
                    let id = r.i32()?;
                    let pos = DVec3::new(r.f64()?, r.f64()?, r.f64()?);
                    let rot = Quat::from_xyzw(r.f32()?, r.f32()?, r.f32()?, r.f32()?).normalize();
                    w.teleport_body(id, pos, rot);
                    if let Some(b) = w.bodies.get_mut(&id) {
                        b.rest = 0;
                        b.sent_state = u8::MAX;
                    }
                    w.tier_force = true;
                }
                6 => {
                    let id = r.i32()?;
                    let lin = Vec3::new(r.f32()?, r.f32()?, r.f32()?);
                    let ang = Vec3::new(r.f32()?, r.f32()?, r.f32()?);
                    if let Some(b) = w.bodies.get_mut(&id) {
                        let rb = &mut w.lanes[b.lane].bodies[b.handle];
                        if rb.is_kinematic() {
                            b.want_vel = Some((lin, ang));
                        }
                        rb.set_linvel(lin, true);
                        rb.set_angvel(ang, true);
                        b.rest = 0;
                        if b.tier != 0 {
                            w.tier_force = true;
                        }
                    }
                }
                7 => {
                    let id = r.i32()?;
                    let imp = Vec3::new(r.f32()?, r.f32()?, r.f32()?);
                    let pt = DVec3::new(r.f64()?, r.f64()?, r.f64()?);
                    let lp = w.to_local(pt);
                    if let Some(b) = w.bodies.get(&id) {
                        w.lanes[b.lane].bodies[b.handle].apply_impulse_at_point(imp, lp, true);
                    }
                }
                8 => {
                    let id = r.i32()?;
                    let f = Vec3::new(r.f32()?, r.f32()?, r.f32()?);
                    let t = Vec3::new(r.f32()?, r.f32()?, r.f32()?);
                    if let Some(b) = w.bodies.get_mut(&id) {
                        b.force = f;
                        b.torque = t;
                        if f != Vec3::ZERO || t != Vec3::ZERO {
                            w.lanes[b.lane].bodies[b.handle].wake_up(true);
                        }
                    }
                }
                9 => {
                    let key = IVec3::new(r.i32()?, r.i32()?, r.i32()?);
                    let mode = r.u8()?;
                    let sec = if mode == 0 {
                        Section::new(r.u8()?, None, w.tick)
                    } else {
                        let data = r.bytes(4096)?;
                        Section::new(0, Some(data.to_vec().into_boxed_slice()), w.tick)
                    };
                    w.insert_section(key, sec);
                }
                10 => {
                    let key = IVec3::new(r.i32()?, r.i32()?, r.i32()?);
                    w.drop_section(key);
                    w.requested.remove(&key);
                }
                11 => {
                    let n = r.u16()? as usize;
                    for _ in 0..n {
                        let pid = r.i32()?;
                        let pos = DVec3::new(r.f64()?, r.f64()?, r.f64()?);
                        let on_ground = r.u8()? != 0;
                        let flags = r.u8()?;
                        let tick = w.tick;
                        let p = w.players.entry(pid).or_insert(Presence { pos, seen: tick });
                        p.pos = pos;
                        p.seen = tick;
                        layer.player(w, pid, pos, on_ground, flags);
                    }
                }
                12 => {
                    let id = r.i32()?;
                    let lin = r.f32()?;
                    let ang = r.f32()?;
                    if let Some(b) = w.bodies.get_mut(&id) {
                        b.linear_damping = lin;
                        b.angular_damping = ang;
                        let rb = &mut w.lanes[b.lane].bodies[b.handle];
                        rb.set_linear_damping(lin);
                        rb.set_angular_damping(ang);
                    }
                }
                13 => {
                    let id = r.i32()?;
                    let g = r.f32()?;
                    if let Some(b) = w.bodies.get_mut(&id) {
                        b.gravity_scale = g;
                        w.lanes[b.lane].bodies[b.handle].set_gravity_scale(g, true);
                    }
                }
                14 => {
                    let id = r.i32()?;
                    if let Some(b) = w.bodies.get(&id) {
                        w.lanes[b.lane].bodies[b.handle].wake_up(true);
                    }
                }
                15 => {
                    let id = r.i32()?;
                    let kind = r.u8()?;
                    if let Some(b) = w.bodies.get_mut(&id) {
                        b.proto.kind = kind;
                        let t = match kind {
                            KIND_KINEMATIC => RigidBodyType::KinematicVelocityBased,
                            KIND_FIXED => RigidBodyType::Fixed,
                            _ => RigidBodyType::Dynamic,
                        };
                        w.lanes[b.lane].bodies[b.handle].set_body_type(t, true);
                    }
                }
                20 => {
                    let jid = r.i32()?;
                    let a = r.i32()?;
                    let b = r.i32()?;
                    let kind = r.u8()?;
                    let ga = DVec3::new(r.f64()?, r.f64()?, r.f64()?);
                    let gb = DVec3::new(r.f64()?, r.f64()?, r.f64()?);
                    let axa = Vec3::new(r.f32()?, r.f32()?, r.f32()?);
                    let axb = Vec3::new(r.f32()?, r.f32()?, r.f32()?);
                    let rel = Quat::from_xyzw(r.f32()?, r.f32()?, r.f32()?, r.f32()?);
                    let len = r.f32()?;
                    let motor_vel = r.f32()?;
                    let motor_force = r.f32()?;
                    w.remove_joint(jid);
                    w.joints.insert(jid, JointDef { a, b, kind, ga, gb, axa, axb, rel, len, motor_vel, motor_force, handle: None });
                }
                21 => {
                    let jid = r.i32()?;
                    w.remove_joint(jid);
                }
                23 => {
                    let id = r.i32()?;
                    let n = r.u16()? as usize;
                    let mut els = Vec::with_capacity(n);
                    for _ in 0..n {
                        let kind = r.u8()?;
                        let chan = r.u8()?;
                        let pos = Vec3::new(r.f32()?, r.f32()?, r.f32()?);
                        let nn = Vec3::new(r.f32()?, r.f32()?, r.f32()?);
                        let axis = Vec3::new(r.f32()?, r.f32()?, r.f32()?);
                        let a = r.f32()?;
                        let b = r.f32()?;
                        els.push(AeroEl { kind, chan, pos, n: nn, axis, a, b });
                    }
                    let m = r.u16()? as usize;
                    let mut lifts = Vec::with_capacity(m);
                    for _ in 0..m {
                        let pos = Vec3::new(r.f32()?, r.f32()?, r.f32()?);
                        let units = r.f32()?;
                        lifts.push(LiftPoint { pos, units });
                    }
                    let gyro = r.f32()?;
                    if let Some(b) = w.bodies.get_mut(&id) {
                        let com = b.proto.com;
                        let mut levi_units = 0.0;
                        let mut levi_pos = Vec3::ZERO;
                        for e in els.iter_mut() {
                            e.pos -= com;
                            if e.kind == AERO_LEVI {
                                levi_units += e.a;
                                levi_pos += e.pos * e.a;
                            }
                        }
                        if levi_units > 0.0 {
                            levi_pos /= levi_units;
                        }
                        for l in lifts.iter_mut() {
                            l.pos -= com;
                        }
                        b.aero = if els.is_empty() && lifts.is_empty() && gyro <= 0.0 {
                            None
                        } else {
                            Some(Box::new(Aero { els, lifts, gyro, ctrl: [0.0; 3], levi_units, levi_pos, thermal: 0.0, thermal_at: 0 }))
                        };
                        w.lanes[b.lane].bodies[b.handle].wake_up(true);
                    }
                }
                24 => {
                    let id = r.i32()?;
                    let idx = r.u16()? as usize;
                    let units = r.f32()?;
                    if let Some(b) = w.bodies.get_mut(&id) {
                        if let Some(a) = b.aero.as_mut()
                            && let Some(l) = a.lifts.get_mut(idx) {
                                l.units = units;
                            }
                        w.lanes[b.lane].bodies[b.handle].wake_up(true);
                    }
                }
                25 => {
                    let id = r.i32()?;
                    let c = [r.f32()?, r.f32()?, r.f32()?];
                    if let Some(b) = w.bodies.get_mut(&id)
                        && let Some(a) = b.aero.as_mut() {
                            a.ctrl = c;
                        }
                }
                27 => {
                    let n = r.u16()? as usize;
                    w.watch.clear();
                    for _ in 0..n {
                        w.watch.push(r.i32()?);
                    }
                }
                26 => {
                    w.wind = Wind { speed: r.f32()?, dir: r.f32()?, gust: r.f32()?, thermal: r.f32()? };
                    for b in w.bodies.values() {
                        if b.aero.is_some() {
                            w.lanes[b.lane].bodies[b.handle].wake_up(true);
                        }
                    }
                }
                22 => {
                    let jid = r.i32()?;
                    let vel = r.f32()?;
                    let force = r.f32()?;
                    if let Some(j) = w.joints.get_mut(&jid) {
                        j.motor_vel = vel;
                        j.motor_force = force;
                        if let Some((lane, h, _, _)) = j.handle
                            && let Some(ij) = w.lanes[lane].impulse_joints.get_mut(h, true)
                                && j.kind == JOINT_HINGE {
                                    ij.data.set_motor_velocity(JointAxis::AngX, -vel, 1000.0);
                                    ij.data.set_motor_max_force(JointAxis::AngX, force);
                                }
                    }
                }
                28 => w.load(&mut r)?,
                _ => {
                    if !layer.command(w, op, &mut r)? {
                        return Err(format!("opcode inconnu {op}"));
                    }
                }
            }
        }
        Ok(())
    }
}
