pub struct Config {
    pub gravity: f32,
    pub substeps: u32,
    pub solver_iters: usize,
    pub fast_radius: f32,
    pub sim_radius: f32,
    pub slot_count: usize,
    pub box_reach: f32,
    pub player_mass: f32,
    pub buoyancy: bool,
    pub weight: bool,
    pub slow_period: u32,
    pub max_requests: usize,
    pub section_ttl: u32,
    pub water_density: f32,
    pub water_drag: f32,
}

impl Default for Config {
    fn default() -> Self {
        Self {
            gravity: -9.81 * 2.0,
            substeps: 1,
            solver_iters: 8,
            fast_radius: 48.0,
            sim_radius: 128.0,
            slot_count: 240,
            box_reach: 15.0,
            player_mass: 80.0,
            buoyancy: true,
            weight: true,
            slow_period: 4,
            max_requests: 48,
            section_ttl: 400,
            water_density: 1000.0,
            water_drag: 900.0,
        }
    }
}
