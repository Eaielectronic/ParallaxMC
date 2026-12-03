use rapier3d::glamx::{IVec3, Vec3};
use rapier3d::prelude::*;

pub const AIR: u8 = 0;
pub const SOLID: u8 = 1;
pub const WATER: u8 = 2;
pub const SLAB_LOW: u8 = 3;
pub const SLAB_HIGH: u8 = 4;
pub const LAVA: u8 = 5;

pub struct Section {
    pub uniform: u8,
    pub classes: Option<Box<[u8]>>,
    pub shapes: Vec<SharedShape>,
    pub colliders: [Vec<ColliderHandle>; 2],
    pub last_used: u32,
}

#[inline]
pub fn index(x: i32, y: i32, z: i32) -> usize {
    ((y * 16 + z) * 16 + x) as usize
}

impl Section {
    pub fn new(uniform: u8, classes: Option<Box<[u8]>>, tick: u32) -> Section {
        let mut s = Section { uniform, classes, shapes: Vec::new(), colliders: [Vec::new(), Vec::new()], last_used: tick };
        s.shapes = s.build_shapes();
        s
    }

    #[inline]
    pub fn class(&self, x: i32, y: i32, z: i32) -> u8 {
        match &self.classes {
            Some(c) => c[index(x, y, z)],
            None => self.uniform,
        }
    }

    fn build_shapes(&self) -> Vec<SharedShape> {
        let mut out = Vec::new();
        match &self.classes {
            None => {
                if self.uniform == SOLID {
                    out.push(SharedShape::cuboid(8.0, 8.0, 8.0));
                }
            }
            Some(c) => {
                let mut solids = Vec::new();
                let mut slabs: Vec<(Pose, SharedShape)> = Vec::new();
                for y in 0..16 {
                    for z in 0..16 {
                        for x in 0..16 {
                            match c[index(x, y, z)] {
                                SOLID => solids.push(IVec3::new(x, y, z)),
                                SLAB_LOW => slabs.push((Pose::from_translation(Vec3::new(x as f32 + 0.5, y as f32 + 0.25, z as f32 + 0.5)), SharedShape::cuboid(0.5, 0.25, 0.5))),
                                SLAB_HIGH => slabs.push((Pose::from_translation(Vec3::new(x as f32 + 0.5, y as f32 + 0.75, z as f32 + 0.5)), SharedShape::cuboid(0.5, 0.25, 0.5))),
                                _ => {}
                            }
                        }
                    }
                }
                if solids.len() == 4096 {
                    out.push(SharedShape::cuboid(8.0, 8.0, 8.0));
                } else if !solids.is_empty() {
                    out.push(SharedShape::voxels(Vec3::ONE, &solids));
                }
                if !slabs.is_empty() {
                    out.push(SharedShape::compound(slabs));
                }
            }
        }
        out
    }

    pub fn is_full_cuboid(shape: &SharedShape) -> bool {
        shape.as_cuboid().is_some()
    }
}
