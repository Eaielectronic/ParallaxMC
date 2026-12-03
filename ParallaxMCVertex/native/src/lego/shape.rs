use rapier3d::glamx::Vec3;

pub const EMPTY: u16 = 0;
pub const FULL: u16 = 1;
pub const HALF: u16 = 2;
pub const STAIR: u16 = 3;
pub const THIN: u16 = 7;
pub const CUSTOM: u16 = 16;
pub const FAT: f32 = 0.3;

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Part {
    pub lo: Vec3,
    pub hi: Vec3,
}

impl Part {
    pub const fn new(lo: [f32; 3], hi: [f32; 3]) -> Part {
        Part { lo: Vec3::new(lo[0], lo[1], lo[2]), hi: Vec3::new(hi[0], hi[1], hi[2]) }
    }

    pub fn sixteenths(b: [u8; 6]) -> Part {
        let f = |v: u8| v as f32 / 16.0;
        Part::new([f(b[0]), f(b[1]), f(b[2])], [f(b[3]), f(b[4]), f(b[5])])
    }

    #[inline(always)]
    pub fn holds(&self, p: Vec3) -> bool {
        p.x >= self.lo.x && p.x < self.hi.x && p.y >= self.lo.y && p.y < self.hi.y && p.z >= self.lo.z && p.z < self.hi.z
    }

    fn fattened(&self) -> Part {
        let mut lo = self.lo;
        let mut hi = self.hi;
        for a in 0..3 {
            if hi[a] - lo[a] >= FAT {
                continue;
            }
            let top = if a == 1 { 1.0f32.max(hi[a]) } else { 1.0 };
            let c = (lo[a] + hi[a]) * 0.5;
            let l = (c - FAT * 0.5).clamp(0.0, top - FAT);
            lo[a] = l;
            hi[a] = l + FAT;
        }
        Part { lo, hi }
    }
}

pub const RES: usize = 16;
pub const ROWS: usize = 32;
const WORDS: usize = RES * ROWS * RES / 64;

#[derive(Clone, Debug)]
pub struct Shape {
    pub parts: Vec<Part>,
    pub fat: Vec<Part>,
    pub tall: bool,
    mask: Box<[u64; WORDS]>,
    fat_mask: Box<[u64; WORDS]>,
}

impl Default for Shape {
    fn default() -> Self {
        Shape::of(Vec::new())
    }
}

fn raster(parts: &[Part]) -> Box<[u64; WORDS]> {
    let mut m = Box::new([0u64; WORDS]);
    for iy in 0..ROWS {
        for iz in 0..RES {
            for ix in 0..RES {
                let c = Vec3::new((ix as f32 + 0.5) / RES as f32, (iy as f32 + 0.5) / RES as f32, (iz as f32 + 0.5) / RES as f32);
                if parts.iter().any(|p| p.holds(c)) {
                    let b = (iy * RES + iz) * RES + ix;
                    m[b >> 6] |= 1 << (b & 63);
                }
            }
        }
    }
    m
}

impl Shape {
    pub fn of(parts: Vec<Part>) -> Shape {
        let fat: Vec<Part> = parts.iter().map(|p| p.fattened()).collect();
        let tall = parts.iter().any(|p| p.hi.y > 1.0 + 1e-4);
        let mask = raster(&parts);
        let fat_mask = raster(&fat);
        Shape { parts, fat, tall, mask, fat_mask }
    }

    #[inline(always)]
    pub fn holds(&self, p: Vec3, fat: bool) -> bool {
        if p.x < 0.0 || p.y < 0.0 || p.z < 0.0 || p.x >= 1.0 || p.z >= 1.0 || p.y >= 2.0 {
            return false;
        }
        let ix = ((p.x * RES as f32) as usize).min(RES - 1);
        let iy = ((p.y * RES as f32) as usize).min(ROWS - 1);
        let iz = ((p.z * RES as f32) as usize).min(RES - 1);
        let b = (iy * RES + iz) * RES + ix;
        let m = if fat { &self.fat_mask } else { &self.mask };
        (m[b >> 6] >> (b & 63)) & 1 != 0
    }
}

pub struct Table {
    shapes: Vec<Shape>,
}

impl Default for Table {
    fn default() -> Self {
        Table::new()
    }
}

impl Table {
    pub fn new() -> Table {
        let mut shapes = vec![Shape::default(); CUSTOM as usize];
        shapes[FULL as usize] = Shape::of(vec![Part::new([0.0; 3], [1.0; 3])]);
        shapes[HALF as usize] = Shape::of(vec![Part::new([0.0; 3], [1.0, 0.5, 1.0])]);
        let base = Part::new([0.0; 3], [1.0, 0.5, 1.0]);
        let backs = [
            Part::new([0.0, 0.5, 0.0], [1.0, 1.0, 0.5]),
            Part::new([0.5, 0.5, 0.0], [1.0, 1.0, 1.0]),
            Part::new([0.0, 0.5, 0.5], [1.0, 1.0, 1.0]),
            Part::new([0.0, 0.5, 0.0], [0.5, 1.0, 1.0]),
        ];
        let d = parallaxmc_engine::body::THIN_DEPTH;
        let panels = [
            Part::new([0.0, 0.0, 0.0], [1.0, 1.0, d]),
            Part::new([1.0 - d, 0.0, 0.0], [1.0, 1.0, 1.0]),
            Part::new([0.0, 0.0, 1.0 - d], [1.0, 1.0, 1.0]),
            Part::new([0.0, 0.0, 0.0], [d, 1.0, 1.0]),
        ];
        for i in 0..4 {
            shapes[(STAIR + i as u16) as usize] = Shape::of(vec![base, backs[i]]);
            shapes[(THIN + i as u16) as usize] = Shape::of(vec![panels[i]]);
        }
        Table { shapes }
    }

    pub fn define(&mut self, id: u16, parts: Vec<Part>) {
        if id < CUSTOM {
            return;
        }
        if self.shapes.len() <= id as usize {
            self.shapes.resize(id as usize + 1, Shape::default());
        }
        self.shapes[id as usize] = Shape::of(parts);
    }

    #[inline(always)]
    pub fn get(&self, id: u16) -> &Shape {
        match self.shapes.get(id as usize) {
            Some(s) if id == FULL || !s.parts.is_empty() || id < CUSTOM => s,
            _ => &self.shapes[FULL as usize],
        }
    }

    pub fn len(&self) -> usize {
        self.shapes.len()
    }

    pub fn is_empty(&self) -> bool {
        self.shapes.is_empty()
    }
}
