use rapier3d::glamx::{DMat3, DQuat, DVec3, Quat, Vec3};

const GRID_EPS: f64 = 1e-3;

#[derive(Clone, Copy, Debug)]
pub struct Frame {
    pub origin: DVec3,
    pub rot: DQuat,
    pub to_world: DMat3,
    pub to_local: DMat3,
}

impl Frame {
    pub fn new(pos: DVec3, rot: Quat, com: Vec3) -> Frame {
        let r = DQuat::from_xyzw(rot.x as f64, rot.y as f64, rot.z as f64, rot.w as f64).normalize();
        let to_world = DMat3::from_quat(r);
        let origin = pos - to_world * com.as_dvec3();
        Frame { origin, rot: r, to_world, to_local: to_world.transpose() }
    }

    pub fn on_grid(&self) -> bool {
        let m = self.to_world;
        [m.x_axis, m.y_axis, m.z_axis].iter().all(|c| [c.x, c.y, c.z].iter().all(|v| v.abs() < GRID_EPS || (v.abs() - 1.0).abs() < GRID_EPS))
    }

    #[inline(always)]
    pub fn world(&self, l: DVec3) -> DVec3 {
        self.origin + self.to_world * l
    }

    #[inline(always)]
    pub fn local(&self, w: DVec3) -> DVec3 {
        self.to_local * (w - self.origin)
    }

    #[inline(always)]
    pub fn local_dir(&self, d: DVec3) -> DVec3 {
        self.to_local * d
    }

    pub fn local_half(&self, h: DVec3) -> DVec3 {
        let m = self.to_local;
        DVec3::new(
            m.x_axis.x.abs() * h.x + m.y_axis.x.abs() * h.y + m.z_axis.x.abs() * h.z,
            m.x_axis.y.abs() * h.x + m.y_axis.y.abs() * h.y + m.z_axis.y.abs() * h.z,
            m.x_axis.z.abs() * h.x + m.y_axis.z.abs() * h.y + m.z_axis.z.abs() * h.z,
        )
    }

    pub fn world_bounds(&self, lo: Vec3, hi: Vec3) -> (DVec3, DVec3) {
        let mut mn = DVec3::splat(f64::MAX);
        let mut mx = DVec3::splat(f64::MIN);
        for i in 0..8 {
            let c = DVec3::new(
                if i & 1 == 0 { lo.x } else { hi.x } as f64,
                if i & 2 == 0 { lo.y } else { hi.y } as f64,
                if i & 4 == 0 { lo.z } else { hi.z } as f64,
            );
            let w = self.world(c);
            mn = mn.min(w);
            mx = mx.max(w);
        }
        (mn, mx)
    }

    pub fn up(&self) -> DVec3 {
        self.to_world * DVec3::Y
    }
}
