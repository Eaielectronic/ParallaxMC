use std::ops::{Add, Mul};

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Hash)]
pub struct IVec3 {
    pub x: i32,
    pub y: i32,
    pub z: i32,
}

impl IVec3 {
    pub const X: IVec3 = IVec3 { x: 1, y: 0, z: 0 };
    pub const Y: IVec3 = IVec3 { x: 0, y: 1, z: 0 };
    pub const Z: IVec3 = IVec3 { x: 0, y: 0, z: 1 };
    pub const NEG_X: IVec3 = IVec3 { x: -1, y: 0, z: 0 };
    pub const NEG_Y: IVec3 = IVec3 { x: 0, y: -1, z: 0 };
    pub const NEG_Z: IVec3 = IVec3 { x: 0, y: 0, z: -1 };

    pub const fn new(x: i32, y: i32, z: i32) -> Self {
        IVec3 { x, y, z }
    }
}

impl Add for IVec3 {
    type Output = IVec3;
    fn add(self, o: IVec3) -> IVec3 {
        IVec3::new(self.x + o.x, self.y + o.y, self.z + o.z)
    }
}

impl Mul<i32> for IVec3 {
    type Output = IVec3;
    fn mul(self, k: i32) -> IVec3 {
        IVec3::new(self.x * k, self.y * k, self.z * k)
    }
}
