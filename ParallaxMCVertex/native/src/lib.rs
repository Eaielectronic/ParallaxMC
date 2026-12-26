pub mod lego;

mod boxes;
mod brace;
mod calm;
mod carry;
mod clock;
mod contact;
mod ground;
mod keeper;
mod motion;
mod pose;
mod push;
mod rider;
mod scene;
mod slope;
mod support;
#[cfg(test)]
mod tests;

use std::collections::{HashMap, HashSet};

use parallaxmc_engine::fast::FastMap;
use parallaxmc_engine::layer::Layer;
use parallaxmc_engine::proto::Reader;
use parallaxmc_engine::world::World;
use rapier3d::glamx::{DVec3, IVec3};
use rapier3d::prelude::{ColliderHandle, RigidBodyHandle};

pub use rider::*;

pub const OUT_CARRY: u8 = 5;
pub const OUT_BOX: u8 = 6;
pub const OUT_PUSH: u8 = 7;
pub const OUT_RIDE: u8 = 13;
pub const OUT_BOX_SYNC: u8 = 14;
pub const OUT_SETBACK: u8 = 16;
pub const HAND_OVER: u8 = 48;

const BEATS_UNKNOWN: u8 = 255;
const STALE_MAX: usize = 3;
const ARRIVE_SPARE: usize = 6;
const TELEPORT_JUMP: f64 = 6.0;
const UNHEARD_MAX: u32 = 4;
const ARRIVE_MAX: u32 = 20;

pub(crate) mod prelude {
    pub use std::collections::HashSet;

    pub use parallaxmc_engine::body::*;
    pub use parallaxmc_engine::terrain;
    pub use parallaxmc_engine::world::World;
    pub use rapier3d::glamx::{DVec3, Quat, Vec3};
    pub use rapier3d::prelude::*;

    pub use crate::rider::*;
    pub use crate::{OUT_BOX, OUT_BOX_SYNC, OUT_CARRY, OUT_PUSH, OUT_RIDE, OUT_SETBACK, Vertex};
}

pub struct Settings {
    pub box_lag: bool,
    pub slide: bool,
    pub guard: bool,
    pub hold: bool,
    pub steep: bool,
}

impl Default for Settings {
    fn default() -> Self {
        Self { box_lag: true, slide: true, guard: true, hold: true, steep: true }
    }
}

pub struct Vertex {
    pub cfg: Settings,
    pub players: FastMap<i32, Player>,
    pub(crate) poses: pose::Poses,
    pub shapes: lego::Table,
    pub shells: FastMap<i32, lego::Shell>,
    pub lego_us: u32,
    pub boxes_us: u32,
}

impl Default for Vertex {
    fn default() -> Self {
        Self { cfg: Settings::default(), players: Default::default(), poses: Default::default(), shapes: lego::Table::new(), shells: Default::default(), lego_us: 0, boxes_us: 0 }
    }
}

impl Vertex {
    fn update(&mut self, world: &mut World, pid: i32, pos: DVec3, on_ground: bool, flags: u8) {
        let tick = world.tick;
        let slots = world.cfg.slot_count;
        let p = self.players.entry(pid).or_insert_with(|| Player {
            pos,
            on_ground,
            flags,
            seen: tick,
            carrier: -1,
            air_ticks: 0,
            local: rapier3d::glamx::Vec3::ZERO,
            airborne: false,
            arrive: ARRIVE_MAX,
            landed: false,
            boxes: lego::player::Slots::new(slots),
            box_ack: false,
            proxy: None,
            vel: DVec3::ZERO,
            box_cache: None,
            vel_s: DVec3::ZERO,
            lego: HashMap::new(),
            ride: lego::ride::Ride::default(),
            now: motion::Motion::default(),
            ground: f64::NEG_INFINITY,
            lag: 1,
            trail: std::collections::VecDeque::new(),
            keeper: crate::keeper::Keeper::default(),
            push_sent: std::collections::VecDeque::new(),
            yaw: 0.0,
            keys: 0,
            steep_sent: std::collections::VecDeque::new(),
            u_model: DVec3::ZERO,
            u_hist: std::collections::VecDeque::new(),
            calm_ticks: 0,
            clear: false,
            blocked: 0,
            stale: 0,
            vel_hist: std::collections::VecDeque::new(),
            unheard: 0,
            drift: 0.0,
            hold: None,
            confirmed: false,
            beats: None,
            clock: Default::default(),
            owed: 0,
            climb: None,
        });
        let waiting = flags & PF_WAIT != 0 || p.keeper.setback.is_some();
        p.confirmed = p.keeper.waiting.is_some() && !waiting;
        let pos = match p.keeper.waiting {
            Some((body, at)) if waiting => world.bodies.get(&body).map_or(at, |b| self.poses.shown(world, b, self.cfg.box_lag).world(at)),
            _ => {
                p.keeper.waiting = None;
                pos
            }
        };
        let arriving = flags & PF_ARRIVE != 0;
        let v = if p.confirmed && !arriving { p.trail.back().copied().unwrap_or_default() } else { p.pace(pos - p.pos) };
        let teleported = arriving || DVec3::new(v.x, 0.0, v.z).length() > TELEPORT_JUMP || v.y.abs() > TELEPORT_JUMP;
        p.vel = if teleported { DVec3::ZERO } else { v };
        if teleported {
            p.keeper = crate::keeper::Keeper::default();
            p.arrive = ((ARRIVE_SPARE + p.lag / 2) as u32).min(ARRIVE_MAX);
        }
        let platform_moving = p.carrier != -1 && p.trail.back().is_some_and(|d| d.length_squared() > 1e-6);
        p.vel_hist.push_back(p.vel);
        while p.vel_hist.len() > 16 {
            p.vel_hist.pop_front();
        }
        p.stale = if p.beats.is_none() && platform_moving && v.length_squared() < 1e-12 { (p.stale + 1).min(STALE_MAX) } else { 0 };
        let h = DVec3::new(p.vel.x, 0.0, p.vel.z);
        let hs = DVec3::new(p.vel_s.x, 0.0, p.vel_s.z);
        let mut blend = if teleported { DVec3::ZERO } else if h.length_squared() < 1e-10 { hs * 0.6 } else { hs * 0.5 + h * 0.5 };
        if blend.length() > 0.7 {
            blend = blend.normalize() * 0.7;
        }
        if blend.length_squared() < 1e-8 {
            blend = DVec3::ZERO;
        }
        let heard = teleported || p.beats.is_some() || on_ground || v.length_squared() > 0.0;
        let vy = if heard { v.y / (p.unheard + 1) as f64 } else { p.vel_s.y };
        p.unheard = if heard { 0 } else { (p.unheard + 1).min(UNHEARD_MAX) };
        p.vel_s = DVec3::new(blend.x, if teleported { 0.0 } else { vy }, blend.z);
        p.pos = pos;
        p.on_ground = on_ground;
        p.flags = flags & !(PF_RESET | PF_ARRIVE | PF_WAIT);
        if flags & PF_RESET != 0 {
            p.boxes.resend();
            p.box_cache = None;
            p.box_ack = true;
        }
        p.seen = tick;
    }

    fn diag_players(&self, world: &World, rev: &HashMap<(usize, RigidBodyHandle), String>) {
        let ids: Vec<i32> = world.live.clone();
        for (pid, p) in self.players.iter() {
            let foot = p.pos;
            let proxy = p.proxy.map(|(h, _)| {
                let rb = &world.lanes[0].bodies[h];
                let t = world.to_world(rb.translation());
                let v = rb.linvel();
                format!("({:.3},{:.3},{:.3}) v=({:.3},{:.3},{:.3}) err={:.3}", t.x, t.y, t.z, v.x, v.y, v.z, t.distance(foot + DVec3::new(0.0, 0.9, 0.0)))
            });
            parallaxmc_engine::diag::line(format!("PROXY {} p={} {}", world.tick, pid, proxy.unwrap_or_else(|| "-".to_string())));
            for id in ids.iter() {
                let b = &world.bodies[id];
                if b.tier != 0 {
                    continue;
                }
                let (bp, bq) = world.body_world_pose(b);
                let dist = foot.distance(bp) - b.radius as f64;
                if dist > 6.0 {
                    continue;
                }
                let rb = &world.lanes[b.lane].bodies[b.handle];
                let (lv, av) = (rb.linvel(), rb.angvel());
                parallaxmc_engine::diag::line(format!(
                    "BODY {} p={} id={} dist={:.2} pos=({:.6},{:.6},{:.6}) q=({:.7},{:.7},{:.7},{:.7}) lv=({:.5},{:.5},{:.5}) av=({:.5},{:.5},{:.5}) sleep={} fixed={} state={} calm={} tier={} lane={} waiting={} enabled={} mass={:.1} voxels={} contacts={}",
                    world.tick, pid, id, dist, bp.x, bp.y, bp.z, bq.x, bq.y, bq.z, bq.w, lv.x, lv.y, lv.z, av.x, av.y, av.z, rb.is_sleeping() as u8, rb.is_fixed() as u8, b.sent_state, b.calm, b.tier, b.lane, b.waiting as u8, rb.is_enabled() as u8, rb.mass(), b.voxel_count, world.diag_contacts(*id, rev)
                ));
            }
        }
    }
}

impl Layer for Vertex {
    fn configured(&mut self, world: &mut World) {
        let reach = world.cfg.box_reach;
        lego::far::ON.store(reach > lego::far::MIN_REACH, std::sync::atomic::Ordering::Relaxed);
        lego::far::REACH.store(reach.clamp(0.0, 24.0) as u32, std::sync::atomic::Ordering::Relaxed);
        for p in self.players.values_mut() {
            p.boxes.resize(world.cfg.slot_count);
        }
    }

    fn command(&mut self, world: &mut World, op: u8, r: &mut Reader) -> Result<bool, String> {
        match op {
            40 => {
                let sid = r.u16()?;
                let n = r.u8()? as usize;
                let mut parts = Vec::with_capacity(n);
                for _ in 0..n {
                    let mut b = [0u8; 6];
                    for v in b.iter_mut() {
                        *v = r.u8()?;
                    }
                    parts.push(lego::Part::sixteenths(b));
                }
                self.shapes.define(sid, parts);
            }
            41 => {
                let id = r.i32()?;
                let n = r.u32()? as usize;
                let mut list = Vec::with_capacity(n);
                for _ in 0..n {
                    let v = IVec3::new(r.i16()? as i32, r.i16()? as i32, r.i16()? as i32);
                    list.push((v, r.u16()?));
                }
                if world.bodies.contains_key(&id) {
                    if let Some(shell) = self.shells.get_mut(&id) {
                        for (v, sid) in list {
                            shell.set(&self.shapes, v, sid);
                        }
                    }
                    for p in self.players.values_mut() {
                        p.box_cache = None;
                    }
                }
            }
            42 => {
                let pid = r.i32()?;
                let lag = r.u8()? as usize;
                let beats = r.u8()?;
                let climb = r.f32()? as f64;
                if let Some(p) = self.players.get_mut(&pid) {
                    p.beats = (beats != BEATS_UNKNOWN).then_some(beats);
                    let lag = lag.clamp(1, 24);
                    p.climb = p.beats.and(climb.is_finite().then_some(climb));
                    p.owed = p.clock.owed(world.tick, lag, p.beats);
                    p.lag = (lag as i64 + p.owed) as usize;
                }
            }
            43 => {
                let pid = r.i32()?;
                let yaw = r.f32()?;
                let keys = r.u8()?;
                if let Some(p) = self.players.get_mut(&pid) {
                    p.yaw = yaw;
                    p.keys = keys;
                }
            }
            44 => self.cfg.slide = r.u8()? != 0,
            45 => self.cfg.guard = r.u8()? != 0,
            46 => self.cfg.hold = r.u8()? != 0,
            47 => self.cfg.steep = r.u8()? != 0,
            HAND_OVER => {
                let pid = r.i32()?;
                let body = r.i32()?;
                let spot = DVec3::new(r.f64()?, r.f64()?, r.f64()?);
                self.hand_over(world, pid, body, spot);
            }
            _ => return Ok(false),
        }
        Ok(true)
    }

    fn player(&mut self, world: &mut World, pid: i32, pos: DVec3, on_ground: bool, flags: u8) {
        self.update(world, pid, pos, on_ground, flags);
        self.note_seat(world, pid);
    }

    fn left(&mut self, world: &mut World, pid: i32) {
        if let Some(p) = self.players.remove(&pid)
            && let Some((h, _)) = p.proxy {
                world.lanes[0].remove_body_with_colliders(h, true);
            }
    }

    fn body_added(&mut self, world: &mut World, id: i32) {
        if let Some(b) = world.bodies.get(&id) {
            self.shells.insert(id, lego::Shell::from_grid(&b.grid));
        }
    }

    fn body_replaced(&mut self, world: &mut World, id: i32) {
        if let Some(b) = world.bodies.get(&id) {
            self.shells.insert(id, lego::Shell::from_grid(&b.grid));
        }
        for p in self.players.values_mut() {
            p.box_cache = None;
        }
    }

    fn body_removed(&mut self, _world: &mut World, id: i32) {
        self.shells.remove(&id);
        for p in self.players.values_mut() {
            p.box_cache = None;
            if p.carrier == id {
                p.carrier = -1;
            }
            p.boxes.forget(id);
            p.lego.remove(&id);
        }
    }

    fn support(&mut self, world: &mut World) {
        self.detect_support(world);
    }

    fn loads(&mut self, world: &mut World) {
        self.apply_forces(world);
    }

    fn proxies(&mut self, world: &mut World, ignore: &mut HashSet<(ColliderHandle, RigidBodyHandle)>) {
        self.drive_proxies(world, ignore);
    }

    fn holds(&self, _world: &World, carried: &mut HashSet<i32>, proxies: &mut HashSet<RigidBodyHandle>) {
        carried.extend(self.players.values().filter(|p| p.carrier != -1).map(|p| p.carrier));
        proxies.extend(self.players.values().filter_map(|p| p.proxy.map(|(h, _)| h)));
    }

    fn react(&mut self, world: &mut World) {
        self.poses.advance(world);
        world.lap("emit_carry");
        self.emit_carry(world);
        world.lap("emit_push");
        self.emit_push(world);
        world.lap("emit_brace");
        self.emit_brace(world);
        world.lap("emit_steep");
        self.emit_steep(world);
        world.lap("emit_calm");
        self.emit_calm(world);
        world.lap("keep_players");
        self.keep_players(world);
        world.lap("emit_boxes");
        self.emit_boxes(world);
    }

    fn labels(&self, _world: &World, names: &mut HashMap<(usize, RigidBodyHandle), String>) {
        for (pid, p) in self.players.iter() {
            if let Some((h, _)) = p.proxy {
                names.insert((0, h), format!("P{}", pid));
            }
        }
    }

    fn diag(&self, world: &World, rev: &HashMap<(usize, RigidBodyHandle), String>) {
        self.diag_players(world, rev);
    }

    fn settle(&mut self, world: &mut World) {
        world.lap("emit_ride");
        self.emit_ride(world);
    }

    fn timing(&self) -> String {
        format!(" boxes_us={} lego_us={}", self.boxes_us, self.lego_us)
    }
}
