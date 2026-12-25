use rapier3d::glamx::{DVec3, IVec3, Mat3, Quat, Vec3};
use rapier3d::prelude::*;

pub const SOLID: u8 = 1;
pub const EXPOSED: u8 = 2;
pub const HALF: u8 = 4;
pub const STAIR: u8 = 8;
pub const THIN: u8 = 0x40;
pub const THIN_BIT: u16 = 0x0400;
pub const HALF_BIT: u16 = 0x8000;
pub const STAIR_BIT: u16 = 0x4000;
pub const SHAPE_MASK: u16 = 0xFC00;
pub const GHOST_BIT: u16 = 0x0800;

#[derive(Clone, Copy)]
pub struct Material {
    pub density: f32,
    pub friction: f32,
    pub restitution: f32,
}

impl Default for Material {
    fn default() -> Self {
        Self { density: 1000.0, friction: 0.7, restitution: 0.05 }
    }
}

#[inline]
pub fn stair_back(c: u8, fx: f32, fz: f32) -> bool {
    match (c >> 4) & 3 {
        0 => fz < 0.5,
        1 => fx > 0.5,
        2 => fz > 0.5,
        _ => fx < 0.5,
    }
}

pub const THIN_DEPTH: f32 = 0.1875;

#[inline]
pub fn thin_in(c: u8, fx: f32, fz: f32) -> bool {
    match (c >> 4) & 3 {
        0 => fz < THIN_DEPTH,
        1 => fx > 1.0 - THIN_DEPTH,
        2 => fz > 1.0 - THIN_DEPTH,
        _ => fx < THIN_DEPTH,
    }
}

#[inline]
pub fn thin_dir(c: u8) -> Vec3 {
    stair_dir(c)
}

#[inline]
pub fn stair_dir(c: u8) -> Vec3 {
    match (c >> 4) & 3 {
        0 => Vec3::NEG_Z,
        1 => Vec3::X,
        2 => Vec3::Z,
        _ => Vec3::NEG_X,
    }
}

#[inline(always)]
pub fn ffloor(v: f32) -> i32 {
    let i = v as i32;
    i - ((v < i as f32) as i32)
}

#[derive(Clone)]
pub struct Grid {
    pub min: IVec3,
    pub size: IVec3,
    pub cells: Vec<u8>,
}

impl Grid {
    pub fn build(voxels: &[IVec3]) -> Grid {
        let mut min = IVec3::splat(i32::MAX);
        let mut max = IVec3::splat(i32::MIN);
        for v in voxels {
            min = min.min(*v);
            max = max.max(*v);
        }
        let size = max - min + IVec3::ONE;
        let mut g = Grid { min, size, cells: vec![0; (size.x * size.y * size.z) as usize] };
        for v in voxels {
            let i = g.idx(*v).unwrap();
            g.cells[i] = SOLID;
        }
        for v in voxels {
            let mut exposed = false;
            for d in [IVec3::X, IVec3::NEG_X, IVec3::Y, IVec3::NEG_Y, IVec3::Z, IVec3::NEG_Z] {
                if g.get(*v + d) & SOLID == 0 {
                    exposed = true;
                    break;
                }
            }
            if exposed {
                let i = g.idx(*v).unwrap();
                g.cells[i] |= EXPOSED;
            }
        }
        g
    }

    #[inline]
    pub fn idx(&self, v: IVec3) -> Option<usize> {
        let l = v - self.min;
        if l.x < 0 || l.y < 0 || l.z < 0 || l.x >= self.size.x || l.y >= self.size.y || l.z >= self.size.z {
            return None;
        }
        Some(((l.y * self.size.z + l.z) * self.size.x + l.x) as usize)
    }

    #[inline]
    pub fn get(&self, v: IVec3) -> u8 {
        match self.idx(v) {
            Some(i) => self.cells[i],
            None => 0,
        }
    }

    #[inline]
    pub fn solid_at(&self, p: Vec3) -> bool {
        let fx = ffloor(p.x);
        let fy = ffloor(p.y);
        let fz = ffloor(p.z);
        let c = self.get(IVec3::new(fx, fy, fz));
        if c & SOLID == 0 {
            return false;
        }
        if c & THIN != 0 {
            return thin_in(c, p.x - fx as f32, p.z - fz as f32);
        }
        if c & (HALF | STAIR) == 0 || p.y - (fy as f32) < 0.5 {
            return true;
        }
        if c & HALF != 0 {
            return false;
        }
        stair_back(c, p.x - fx as f32, p.z - fz as f32)
    }

    #[inline]
    pub fn top_at(&self, p: Vec3) -> f32 {
        let v = IVec3::new(ffloor(p.x), ffloor(p.y), ffloor(p.z));
        let c = self.get(v);
        if c & HALF != 0 {
            0.5
        } else if c & STAIR != 0 {
            if stair_back(c, p.x - v.x as f32, p.z - v.z as f32) { 1.0 } else { 0.5 }
        } else {
            1.0
        }
    }

    pub fn any_solid(&self, lo: Vec3, hi: Vec3) -> bool {
        let a = IVec3::new(ffloor(lo.x), ffloor(lo.y), ffloor(lo.z)).max(self.min);
        let b = IVec3::new(ffloor(hi.x), ffloor(hi.y), ffloor(hi.z)).min(self.min + self.size - IVec3::ONE);
        for y in a.y..=b.y {
            for z in a.z..=b.z {
                for x in a.x..=b.x {
                    if self.cells[self.idx(IVec3::new(x, y, z)).unwrap()] & SOLID != 0 {
                        return true;
                    }
                }
            }
        }
        false
    }

    pub fn max_corner(&self) -> IVec3 {
        self.min + self.size
    }
}

pub struct Proto {
    pub shape: SharedShape,
    pub mass: MassProperties,
    pub com: Vec3,
    pub kind: u8,
    pub flags: u8,
    pub friction: f32,
    pub restitution: f32,
    pub offset: Pose,
    pub cores: Vec<crate::world::Core>,
}

pub const SOFT_CCD: f32 = 4.0;
pub const FLAG_BUOYANCY: u8 = 1;
pub const FLAG_CCD: u8 = 2;
pub const FLAG_LOCK_ROT: u8 = 4;
pub const FLAG_NO_CARRY: u8 = 8;
pub const FLAG_ROUND: u8 = 16;
pub const FLAG_THIN: u8 = 32;

pub const KIND_DYNAMIC: u8 = 0;
pub const KIND_KINEMATIC: u8 = 1;
pub const KIND_FIXED: u8 = 2;

pub struct AeroEl {
    pub kind: u8,
    pub chan: u8,
    pub pos: Vec3,
    pub n: Vec3,
    pub axis: Vec3,
    pub a: f32,
    pub b: f32,
}

pub struct LiftPoint {
    pub pos: Vec3,
    pub units: f32,
}

#[derive(Default)]
pub struct Aero {
    pub els: Vec<AeroEl>,
    pub lifts: Vec<LiftPoint>,
    pub gyro: f32,
    pub ctrl: [f32; 3],
    pub levi_units: f32,
    pub levi_pos: Vec3,
    pub thermal: f32,
    pub thermal_at: u32,
}

pub struct Body {
    pub id: i32,
    pub proto: Proto,
    pub grid: Grid,
    pub samples: Vec<Vec3>,
    pub sample_weight: f32,
    pub voxel_count: u32,
    pub lane: usize,
    pub handle: RigidBodyHandle,
    pub collider: ColliderHandle,
    pub tier: u8,
    pub waiting: bool,
    pub force: Vec3,
    pub torque: Vec3,
    pub linear_damping: f32,
    pub angular_damping: f32,
    pub gravity_scale: f32,
    pub sent_pos: DVec3,
    pub sent_rot: Quat,
    pub sent_state: u8,
    pub info_sent: bool,
    pub prev_pos: DVec3,
    pub prev_rot: Quat,
    pub radius: f32,
    pub frozen_sleeping: bool,
    pub want_vel: Option<(Vec3, Vec3)>,
    pub probes: Vec<Vec3>,
    pub settled: bool,
    pub calm: u16,
    pub heaped: bool,
    pub rest: u16,
    pub rest_pos: DVec3,
    pub rest_rot: Quat,
    pub born: u32,
    pub extra_mass: (f32, Option<RigidBodyHandle>),
    pub aero: Option<Box<Aero>>,
    pub hull: Option<Hull>,
}

#[derive(Clone, Copy)]
pub struct Hull {
    pub lane: usize,
    pub at: Pose,
    pub mins: Vec3,
    pub maxs: Vec3,
}


fn extent(coords: &[IVec3]) -> (Vec3, Vec3) {
    let mut lo = coords[0];
    let mut hi = coords[0];
    for c in coords.iter() {
        lo = lo.min(*c);
        hi = hi.max(*c);
    }
    let ext = (hi - lo + IVec3::ONE).as_vec3();
    (ext, lo.as_vec3() + ext * 0.5)
}

pub fn bake(voxels: &[(IVec3, u16)], materials: &[Material], kind: u8, flags: u8) -> (Proto, Grid, Vec<Vec3>, f32) {
    let solid: Vec<(IVec3, u16)> = voxels.iter().filter(|(_, m)| m & GHOST_BIT == 0).copied().collect();
    let voxels: &[(IVec3, u16)] = if solid.is_empty() { voxels } else { &solid[..] };
    let coords: Vec<IVec3> = voxels.iter().map(|v| v.0).collect();
    let mut grid = Grid::build(&coords);
    for (v, m) in voxels {
        if let Some(i) = grid.idx(*v) {
            if m & HALF_BIT != 0 {
                grid.cells[i] |= HALF;
            } else if m & STAIR_BIT != 0 {
                grid.cells[i] |= STAIR | ((((m >> 12) & 3) as u8) << 4);
            } else if m & THIN_BIT != 0 {
                grid.cells[i] |= THIN | ((((m >> 12) & 3) as u8) << 4);
            }
        }
    }
    let voxels: Vec<(IVec3, u16)> = voxels.iter().map(|(v, m)| (*v, m & !SHAPE_MASK)).collect();
    let voxels = &voxels[..];
    let mut mass = 0.0f64;
    let mut moment = DVec3::ZERO;
    let mut friction = 0.0f64;
    let mut restitution = 0.0f64;
    for (v, m) in voxels {
        let mat = materials.get(*m as usize).copied().unwrap_or_default();
        let c = v.as_dvec3() + DVec3::splat(0.5);
        mass += mat.density as f64;
        moment += c * mat.density as f64;
        friction += mat.friction as f64;
        restitution += mat.restitution as f64;
    }
    let n = voxels.len().max(1) as f64;
    let mass = mass.max(1.0);
    let com = (moment / mass).as_vec3();
    let mut ixx = 0.0f64;
    let mut iyy = 0.0f64;
    let mut izz = 0.0f64;
    let mut ixy = 0.0f64;
    let mut ixz = 0.0f64;
    let mut iyz = 0.0f64;
    for (v, m) in voxels {
        let d = materials.get(*m as usize).copied().unwrap_or_default().density as f64;
        let r = v.as_dvec3() + DVec3::splat(0.5) - com.as_dvec3();
        let own = d / 6.0;
        ixx += d * (r.y * r.y + r.z * r.z) + own;
        iyy += d * (r.x * r.x + r.z * r.z) + own;
        izz += d * (r.x * r.x + r.y * r.y) + own;
        ixy -= d * r.x * r.y;
        ixz -= d * r.x * r.z;
        iyz -= d * r.y * r.z;
    }
    let inertia = Mat3::from_cols(
        Vec3::new(ixx as f32, ixy as f32, ixz as f32),
        Vec3::new(ixy as f32, iyy as f32, iyz as f32),
        Vec3::new(ixz as f32, iyz as f32, izz as f32),
    );
    let mp = MassProperties::with_inertia_matrix(com, mass as f32, inertia);
    let (shape, offset) = if flags & FLAG_ROUND != 0 {
        let (ext, center) = extent(&coords);
        let thin = if ext.x <= ext.y && ext.x <= ext.z { 0 } else if ext.y <= ext.z { 1 } else { 2 };
        let big = ext.max_element();
        if ext[thin] < big - 0.01 {
            let rot = match thin {
                0 => Quat::from_rotation_z(std::f32::consts::FRAC_PI_2),
                2 => Quat::from_rotation_x(std::f32::consts::FRAC_PI_2),
                _ => Quat::IDENTITY,
            };
            (SharedShape::cylinder(ext[thin] * 0.5, big * 0.5), Pose::from_parts(center, rot))
        } else {
            (SharedShape::ball(big * 0.5), Pose::from_translation(center))
        }
    } else if flags & FLAG_THIN != 0 {
        let (ext, center) = extent(&coords);
        (SharedShape::cuboid(ext.x * 0.5 - 0.12, ext.y * 0.5 - 0.12, ext.z * 0.5 - 0.12), Pose::from_translation(center))
    } else {
        (crate::blocks::Blocks::shared(&coords), Pose::IDENTITY)
    };
    let cores = crate::world::cores(&grid, &shape, &offset, com);
    let step = (voxels.len() / 512).max(1);
    let samples: Vec<Vec3> = voxels.iter().step_by(step).map(|v| v.0.as_vec3() + Vec3::splat(0.5)).collect();
    let weight = voxels.len() as f32 / samples.len().max(1) as f32;
    (
        Proto {
            shape,
            mass: mp,
            com,
            kind,
            flags,
            friction: (friction / n) as f32,
            restitution: (restitution / n) as f32,
            offset,
            cores,
        },
        grid,
        samples,
        weight,
    )
}

pub fn rigid_builder(proto: &Proto, pos: Vec3, rot: Quat) -> RigidBodyBuilder {
    let b = match proto.kind {
        KIND_KINEMATIC => RigidBodyBuilder::kinematic_velocity_based(),
        KIND_FIXED => RigidBodyBuilder::fixed(),
        _ => RigidBodyBuilder::dynamic(),
    };
    let mut b = b.pose(Pose::from_parts(pos, rot)).ccd_enabled(proto.flags & FLAG_CCD != 0);
    if proto.kind == KIND_DYNAMIC {
        b = b.soft_ccd_prediction(SOFT_CCD);
    }
    if proto.flags & FLAG_LOCK_ROT != 0 {
        b = b.lock_rotations();
    }
    b
}

pub const G_TERRAIN: Group = Group::GROUP_1;
pub const G_BODY: Group = Group::GROUP_2;
pub const G_PROXY: Group = Group::GROUP_3;

pub fn body_groups() -> InteractionGroups {
    InteractionGroups::new(G_BODY, G_TERRAIN.union(G_BODY).union(G_PROXY), InteractionTestMode::And)
}

pub fn terrain_groups() -> InteractionGroups {
    InteractionGroups::new(G_TERRAIN, G_BODY, InteractionTestMode::And)
}

pub fn proxy_groups() -> InteractionGroups {
    InteractionGroups::new(G_PROXY, G_BODY, InteractionTestMode::And)
}

pub fn collider_builder(proto: &Proto) -> ColliderBuilder {
    ColliderBuilder::new(proto.shape.clone())
        .collision_groups(body_groups())
        .position(Pose::from_translation(-proto.com) * proto.offset)
        .mass_properties(proto.mass.transform_by(&proto.offset.inverse()))
        .friction(proto.friction)
        .restitution(proto.restitution)
}
