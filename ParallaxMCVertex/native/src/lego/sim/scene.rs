use rapier3d::glamx::IVec3;

pub const HALF: u16 = 0x8000;
pub const STAIR: u16 = 0x4000;
pub const THIN: u16 = 0x0400;

#[derive(Clone, Default)]
pub struct Scene {
    pub name: &'static str,
    pub voxels: Vec<(IVec3, u16)>,
    pub custom: Vec<(u16, Vec<[u8; 6]>)>,
    pub shaped: Vec<(IVec3, u16)>,
    pub spawn: [f64; 3],
    pub walk: [f64; 2],
    pub steps: u32,
}

impl Scene {
    pub fn put(&mut self, x: i32, y: i32, z: i32, bits: u16) {
        let v = IVec3::new(x, y, z);
        if let Some(e) = self.voxels.iter_mut().find(|e| e.0 == v) {
            e.1 = bits;
        } else {
            self.voxels.push((v, bits));
        }
    }

    pub fn cut(&mut self, x: i32, y: i32, z: i32) {
        let v = IVec3::new(x, y, z);
        self.voxels.retain(|e| e.0 != v);
    }

    pub fn fill(&mut self, a: [i32; 3], b: [i32; 3], bits: u16) {
        for y in a[1]..=b[1] {
            for z in a[2]..=b[2] {
                for x in a[0]..=b[0] {
                    self.put(x, y, z, bits);
                }
            }
        }
    }

    pub fn shape(&mut self, x: i32, y: i32, z: i32, id: u16, parts: &[[u8; 6]]) {
        if !self.custom.iter().any(|c| c.0 == id) {
            self.custom.push((id, parts.to_vec()));
        }
        self.put(x, y, z, 0);
        self.shaped.push((IVec3::new(x, y, z), id));
    }
}

pub fn deck() -> Scene {
    let mut s = Scene { name: "pont", spawn: [7.5, 1.0, 2.5], walk: [0.0, 1.0], steps: 40, ..Default::default() };
    s.fill([0, 0, 0], [14, 0, 14], 0);
    s
}

pub fn tub() -> Scene {
    let mut s = Scene { name: "bac", spawn: [2.5, 1.0, 3.0], walk: [0.0, 1.0], steps: 40, ..Default::default() };
    s.fill([0, 0, 0], [4, 0, 5], 0);
    s.fill([0, 1, 0], [4, 1, 0], 0);
    s.fill([0, 1, 5], [4, 1, 5], 0);
    s.fill([0, 1, 0], [0, 1, 5], 0);
    s.fill([4, 1, 0], [4, 1, 5], 0);
    s
}

pub fn house(door: Option<bool>) -> Scene {
    let name = match door {
        None => "maison",
        Some(false) => "maison fermée",
        Some(true) => "maison ouverte",
    };
    let mut s = Scene { name, spawn: [3.5, 1.0, 3.5], walk: [0.0, -1.0], steps: 30, ..Default::default() };
    s.fill([-3, 0, -4], [9, 0, 6], 0);
    s.fill([0, 1, 0], [6, 3, 0], 0);
    s.fill([0, 1, 6], [6, 3, 6], 0);
    s.fill([0, 1, 0], [0, 3, 6], 0);
    s.fill([6, 1, 0], [6, 3, 6], 0);
    s.fill([0, 4, 0], [6, 4, 6], 0);
    s.cut(3, 1, 0);
    s.cut(3, 2, 0);
    match door {
        Some(false) => {
            s.put(3, 1, 0, THIN);
            s.put(3, 2, 0, THIN);
        }
        Some(true) => {}
        None => {}
    }
    s
}

pub fn corridor() -> Scene {
    let mut s = Scene { name: "couloir", spawn: [1.5, 1.0, 0.5], walk: [0.0, 1.0], steps: 40, ..Default::default() };
    s.fill([0, 0, -1], [2, 0, 10], 0);
    s.fill([0, 1, 0], [0, 2, 10], 0);
    s.fill([2, 1, 0], [2, 2, 10], 0);
    s
}

pub fn stairs() -> Scene {
    let mut s = Scene { name: "escalier", spawn: [1.5, 1.0, -1.5], walk: [0.0, 1.0], steps: 40, ..Default::default() };
    s.fill([0, 0, -3], [2, 0, 8], 0);
    for z in 0..4 {
        for y in 1..=z {
            s.fill([0, y, z], [2, y, z], 0);
        }
        s.fill([0, z + 1, z], [2, z + 1, z], STAIR | (2 << 12));
    }
    s.fill([0, 1, 4], [2, 4, 8], 0);
    s
}

pub fn slabs() -> Scene {
    let mut s = Scene { name: "dalles", spawn: [1.5, 1.0, -1.5], walk: [0.0, 1.0], steps: 40, ..Default::default() };
    s.fill([0, 0, -3], [2, 0, 8], 0);
    s.fill([0, 1, 0], [2, 1, 0], HALF);
    s.fill([0, 1, 1], [2, 1, 8], 0);
    s.fill([0, 2, 2], [2, 2, 2], HALF);
    s.fill([0, 2, 3], [2, 2, 8], 0);
    s
}

pub fn boat() -> Scene {
    let mut s = Scene { name: "bateau", spawn: [2.5, 2.0, 2.5], walk: [0.0, 1.0], steps: 30, ..Default::default() };
    s.fill([0, 0, 0], [4, 0, 11], 0);
    s.fill([0, 1, 0], [4, 1, 11], 0);
    s.fill([0, 2, 0], [0, 2, 11], 0);
    s.fill([4, 2, 0], [4, 2, 11], 0);
    s.fill([0, 2, 11], [4, 2, 11], 0);
    s.fill([1, 2, 8], [3, 4, 8], 0);
    s.cut(2, 2, 8);
    s.cut(2, 3, 8);
    s
}

pub fn fences() -> Scene {
    let mut s = Scene { name: "clôture", spawn: [2.5, 1.0, 1.5], walk: [0.0, 1.0], steps: 30, ..Default::default() };
    s.fill([0, 0, 0], [8, 0, 8], 0);
    let post = [6, 0, 6, 10, 24, 10];
    for x in 0..9 {
        if x == 4 {
            continue;
        }
        s.shape(x, 1, 5, 20, &[post, [0, 0, 6, 16, 24, 10]]);
    }
    s.shape(4, 1, 3, 21, &[[0, 0, 0, 16, 9, 16]]);
    s.shape(4, 1, 2, 21, &[[0, 0, 0, 16, 9, 16]]);
    s.shape(2, 1, 2, 22, &[[0, 0, 0, 16, 1, 16]]);
    s
}
