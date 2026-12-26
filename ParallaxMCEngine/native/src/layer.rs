use std::collections::{HashMap, HashSet};

use rapier3d::glamx::DVec3;
use rapier3d::prelude::{ColliderHandle, RigidBodyHandle};

use crate::proto::Reader;
use crate::world::World;

pub trait Layer: Default {
    fn configured(&mut self, _w: &mut World) {}

    fn command(&mut self, _w: &mut World, op: u8, r: &mut Reader) -> Result<bool, String> {
        skip(op, r)
    }

    fn player(&mut self, _w: &mut World, _pid: i32, _pos: DVec3, _on_ground: bool, _flags: u8) {}

    fn left(&mut self, _w: &mut World, _pid: i32) {}

    fn body_added(&mut self, _w: &mut World, _id: i32) {}

    fn body_removed(&mut self, _w: &mut World, _id: i32) {}

    fn body_replaced(&mut self, w: &mut World, id: i32) {
        self.body_removed(w, id);
        self.body_added(w, id);
    }

    fn support(&mut self, _w: &mut World) {}

    fn loads(&mut self, _w: &mut World) {}

    fn proxies(&mut self, _w: &mut World, _ignore: &mut HashSet<(ColliderHandle, RigidBodyHandle)>) {}

    fn holds(&self, _w: &World, _carried: &mut HashSet<i32>, _proxies: &mut HashSet<RigidBodyHandle>) {}

    fn react(&mut self, _w: &mut World) {}

    fn labels(&self, _w: &World, _names: &mut HashMap<(usize, RigidBodyHandle), String>) {}

    fn diag(&self, _w: &World, _names: &HashMap<(usize, RigidBodyHandle), String>) {}

    fn settle(&mut self, _w: &mut World) {}

    fn timing(&self) -> String {
        String::new()
    }
}

#[derive(Default)]
pub struct Plain;

impl Layer for Plain {}

pub fn skip(op: u8, r: &mut Reader) -> Result<bool, String> {
    match op {
        40 => {
            r.u16()?;
            let n = r.u8()? as usize;
            r.bytes(n * 6)?;
        }
        41 => {
            r.i32()?;
            let n = r.u32()? as usize;
            r.bytes(n * 8)?;
        }
        42 => {
            r.i32()?;
            r.bytes(6)?;
        }
        43 => {
            r.i32()?;
            r.f32()?;
            r.u8()?;
        }
        44..=47 => {
            r.u8()?;
        }
        48 => {
            r.bytes(32)?;
        }
        _ => return Ok(false),
    }
    Ok(true)
}
