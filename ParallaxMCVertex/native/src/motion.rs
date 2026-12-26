use crate::lego::player::Support;
use crate::lego::ride::{Carried, Order, Ride, Seen};
use crate::prelude::*;

const RAMP_GRAVITY: f64 = 1.2;
const MAX_RAMP_GRAVITY: f64 = 0.2;
const GRAVITY_STEP: f64 = 0.005;

#[derive(Clone, Copy, Debug, Default)]
pub struct Motion {
    pub carry: Option<Carried>,
    pub shove: Option<(DVec3, bool)>,
    pub support: Option<Support>,
    pub brace: DVec3,
    pub steep: DVec3,
    pub hold: DVec3,
    pub ramp: f64,
}

impl Motion {
    pub fn along(&self) -> DVec3 {
        self.carry.map_or(DVec3::ZERO, |c| c.d)
    }
}

fn write_ride(world: &mut World, pid: i32, o: &Order) {
    let s = world.out.begin(OUT_RIDE);
    world.out.i32(pid);
    for v in o.shift.to_array().into_iter().chain(o.push.to_array()) {
        world.out.f64(v);
    }
    world.out.f64(o.gravity);
    world.out.u8(o.slide as u8);
    world.out.end(s);
}

impl Vertex {
    pub(crate) fn emit_ride(&mut self, world: &mut World) {
        let tick = world.tick;
        for (pid, p) in self.players.iter_mut() {
            let holding = p.arrive > 0 && p.lego.values().any(|l| l.used + 2 >= tick);
            p.arrive = p.arrive.saturating_sub(1);
            if p.flags & PF_SEATED != 0 {
                p.ride = Ride::default();
                continue;
            }
            if let Some(crate::keeper::Setback { from: at, speed }) = p.keeper.setback.take() {
                let s = world.out.begin(OUT_SETBACK);
                world.out.i32(*pid);
                world.out.f64(at.x);
                world.out.f64(at.y);
                world.out.f64(at.z);
                let (body, spot) = p.keeper.waiting.unwrap_or((-1, at));
                world.out.i32(body);
                world.out.f64(spot.x);
                world.out.f64(spot.y);
                world.out.f64(spot.z);
                world.out.f64(speed.x);
                world.out.f64(speed.y);
                world.out.f64(speed.z);
                world.out.end(s);
                write_ride(world, *pid, &Order { gravity: p.ride.weight(), ..Order::default() });
                continue;
            }
            if p.now.carry.is_none() {
                p.trail.clear();
            }
            let seen = Seen { y: p.pos.y, on_ground: p.on_ground, vy: p.climb.unwrap_or(p.vel.y), fresh: p.beats.map_or(p.stale == 0, |n| n > 0), paced: p.beats.is_some(), owed: p.owed, placing: p.confirmed || p.keeper.waiting.is_some() };
            p.ride.calm(p.clear);
            p.ride.jumping(p.keys & KEY_JUMP != 0);
            let carry = p.now.carry.map(|mut c| {
                c.d += p.now.hold;
                c
            });
            let mut o = p.ride.step(seen, carry, p.now.shove, p.now.support, p.lag);
            if p.now.carry.is_some() {
                o.push += p.now.brace;
            }
            o.push += p.now.steep;
            if p.now.ramp > 0.0 && p.now.carry.is_some() {
                let pace = DVec3::new(p.vel_s.x, 0.0, p.vel_s.z).length();
                o.gravity = o.gravity.max(((pace * p.now.ramp * RAMP_GRAVITY / GRAVITY_STEP).ceil() * GRAVITY_STEP).min(MAX_RAMP_GRAVITY));
            }
            if parallaxmc_engine::diag::on() {
                let sup = p.now.support.map_or("-".to_string(), |u| format!("top={:.3} under={:?}", u.top, u.under));
                let car = p.now.carry.map_or("-".to_string(), |c| format!("{:?}", c));
                let pu = p.now.shove.map_or("-".to_string(), |(v, c)| format!("({:.3},{:.3},{:.3})c{}", v.x, v.y, v.z, c as u8));
                parallaxmc_engine::diag::line(format!("P {} p={} pos=({:.4},{:.4},{:.4}) vel=({:.4},{:.4},{:.4}) g={} air={} car={} d=({:.4},{:.4},{:.4}) lag={} fl={} push={} sup={} carry={} attend={} coups={:?} out=[shift=({:.3},{:.3},{:.3}) push=({:.3},{:.3},{:.3}) grav={:.3} glisse={} calme={} libre={} derive={:.3}]", world.tick, pid, p.pos.x, p.pos.y, p.pos.z, p.vel.x, p.vel.y, p.vel.z, p.on_ground as u8, p.airborne as u8, p.carrier, p.now.along().x, p.now.along().y, p.now.along().z, p.lag, p.flags, pu, sup, car, p.keeper.waiting.is_some() as u8, p.beats, o.shift.x, o.shift.y, o.shift.z, o.push.x, o.push.y, o.push.z, o.gravity, o.slide as u8, p.calm_ticks, p.clear as u8, p.drift));
            }
            if holding {
                o.gravity = 0.0;
            }
            p.ride.confirm(&o);
            if o.idle() && !holding {
                continue;
            }
            write_ride(world, *pid, &o);
        }
    }
}
