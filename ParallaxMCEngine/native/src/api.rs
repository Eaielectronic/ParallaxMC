use rapier3d::glamx::{DVec3, Vec3};

use crate::world::World;

pub const API_VERSION: u32 = 1;

#[repr(C)]
#[derive(Clone, Copy, Default)]
pub struct PmcPose {
    pub x: f64,
    pub y: f64,
    pub z: f64,
    pub qx: f32,
    pub qy: f32,
    pub qz: f32,
    pub qw: f32,
}

#[repr(C)]
#[derive(Clone, Copy, Default)]
pub struct PmcVelocity {
    pub lx: f32,
    pub ly: f32,
    pub lz: f32,
    pub ax: f32,
    pub ay: f32,
    pub az: f32,
}

#[unsafe(no_mangle)]
pub extern "C" fn pmc_api_version() -> u32 {
    API_VERSION
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn pmc_body_count(e: *const World) -> u32 {
    match unsafe { e.as_ref() } {
        Some(e) => e.bodies.len() as u32,
        None => 0,
    }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn pmc_body_ids(e: *const World, out: *mut i32, cap: u32) -> u32 {
    let Some(e) = (unsafe { e.as_ref() }) else { return 0 };
    if out.is_null() {
        return e.bodies.len() as u32;
    }
    let mut n = 0u32;
    for id in e.bodies.keys() {
        if n >= cap {
            break;
        }
        unsafe { *out.add(n as usize) = *id };
        n += 1;
    }
    n
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn pmc_body_pose(e: *const World, id: i32, out: *mut PmcPose) -> bool {
    let Some(e) = (unsafe { e.as_ref() }) else { return false };
    let Some(b) = e.bodies.get(&id) else { return false };
    if out.is_null() {
        return false;
    }
    let (p, q) = e.body_world_pose(b);
    unsafe { *out = PmcPose { x: p.x, y: p.y, z: p.z, qx: q.x, qy: q.y, qz: q.z, qw: q.w } };
    true
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn pmc_body_velocity(e: *const World, id: i32, out: *mut PmcVelocity) -> bool {
    let Some(e) = (unsafe { e.as_ref() }) else { return false };
    let Some(b) = e.bodies.get(&id) else { return false };
    if out.is_null() {
        return false;
    }
    let rb = &e.lanes[b.lane].bodies[b.handle];
    let l = rb.linvel();
    let a = rb.angvel();
    unsafe { *out = PmcVelocity { lx: l.x, ly: l.y, lz: l.z, ax: a.x, ay: a.y, az: a.z } };
    true
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn pmc_body_mass(e: *const World, id: i32) -> f32 {
    let Some(e) = (unsafe { e.as_ref() }) else { return 0.0 };
    match e.bodies.get(&id) {
        Some(b) => e.lanes[b.lane].bodies[b.handle].mass(),
        None => 0.0,
    }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn pmc_body_apply_impulse(e: *mut World, id: i32, ix: f32, iy: f32, iz: f32, px: f64, py: f64, pz: f64) -> bool {
    let Some(e) = (unsafe { e.as_mut() }) else { return false };
    e.unsettle(id);
    let Some(b) = e.bodies.get(&id) else { return false };
    let (lane, handle) = (b.lane, b.handle);
    let local = (DVec3::new(px, py, pz) - e.origin).as_vec3();
    let rb = &mut e.lanes[lane].bodies[handle];
    if !rb.is_dynamic() {
        return false;
    }
    rb.apply_impulse_at_point(Vec3::new(ix, iy, iz), local, true);
    true
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn pmc_body_set_force(e: *mut World, id: i32, fx: f32, fy: f32, fz: f32, tx: f32, ty: f32, tz: f32) -> bool {
    let Some(e) = (unsafe { e.as_mut() }) else { return false };
    let Some(b) = e.bodies.get_mut(&id) else { return false };
    b.force = Vec3::new(fx, fy, fz);
    b.torque = Vec3::new(tx, ty, tz);
    let (lane, handle) = (b.lane, b.handle);
    e.lanes[lane].bodies[handle].wake_up(true);
    true
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn pmc_terrain_solid(e: *const World, x: f64, y: f64, z: f64) -> bool {
    let Some(e) = (unsafe { e.as_ref() }) else { return false };
    e.class_at(DVec3::new(x, y, z)) == crate::terrain::SOLID
}
