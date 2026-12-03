use super::*;

fn bus_cells() -> Vec<[i16; 3]> {
    let mut v = Vec::new();
    for x in 0..5 {
        for z in 0..15 {
            v.push([x, 0, z]);
            v.push([x, 4, z]);
        }
    }
    for z in 0..15 {
        for y in 1..=3 {
            v.push([0, y, z]);
            v.push([4, y, z]);
        }
    }
    for x in 1..4 {
        for y in 1..=3 {
            v.push([x, y, 14]);
            v.push([x, y, 0]);
        }
    }
    v
}

struct Rig {
    name: &'static str,
    chassis: Vec<[i16; 3]>,
    oy: f64,
    wheels: Vec<(f64, f64)>,
    size: i16,
    axle: f64,
    speed: f32,
}

fn rigs() -> Vec<Rig> {
    let slab = |w: i16, l: i16| -> Vec<[i16; 3]> { (0..w).flat_map(|x| (0..l).map(move |z| [x, 0, z])).collect() };
    let mut tank = Vec::new();
    for x in 0..5 {
        for z in 0..9 {
            for y in 0..2 {
                if y == 0 || x == 0 || x == 4 || z == 0 || z == 8 {
                    tank.push([x, y, z]);
                }
            }
        }
    }
    let mut truck = slab(5, 13);
    for x in 0..5 {
        for z in 9..13 {
            for y in 1..=3 {
                if x == 0 || x == 4 || z == 9 || z == 12 || y == 3 {
                    truck.push([x, y, z]);
                }
            }
        }
    }
    vec![
        Rig { name: "truck", chassis: truck, oy: 1.0, wheels: vec![(-1.0, 1.0), (-1.0, 5.0), (-1.0, 10.0), (5.0, 1.0), (5.0, 5.0), (5.0, 10.0)], size: 3, axle: 0.5, speed: 7.0 },
        Rig { name: "car", chassis: slab(5, 8), oy: 1.0, wheels: vec![(-1.0, 1.0), (-1.0, 6.0), (5.0, 1.0), (5.0, 6.0)], size: 3, axle: 0.5, speed: 8.0 },
        Rig { name: "kart", chassis: slab(3, 5), oy: 0.3, wheels: vec![(-1.0, 0.0), (-1.0, 4.0), (3.0, 0.0), (3.0, 4.0)], size: 1, axle: 0.2, speed: 26.0 },
        Rig { name: "monster", chassis: slab(5, 9), oy: 3.0, wheels: vec![(-1.0, 1.0), (-1.0, 7.0), (5.0, 1.0), (5.0, 7.0)], size: 5, axle: 0.5, speed: 6.0 },
        Rig { name: "tank", chassis: tank, oy: 1.0, wheels: vec![(-1.0, 1.0), (-1.0, 4.0), (-1.0, 7.0), (5.0, 1.0), (5.0, 4.0), (5.0, 7.0)], size: 3, axle: 0.5, speed: 6.0 },
        Rig { name: "bus", chassis: bus_cells(), oy: 1.0, wheels: vec![(-1.0, 2.0), (-1.0, 7.0), (-1.0, 12.0), (5.0, 2.0), (5.0, 7.0), (5.0, 12.0)], size: 3, axle: 0.5, speed: 7.0 },
    ]
}

fn rig_run(rig: &Rig, step: bool, turn: f32, drop: f64) -> (String, f32, f32, f32) {
    rig_sim(rig, step, turn, drop, true)
}

fn rig_sim(rig: &Rig, step: bool, turn: f32, drop: f64, drive: bool) -> (String, f32, f32, f32) {
    let mut e = Engine::new();
    let mut w = Writer::default();
    material(&mut w, 0, 2400.0);
    body_cells(&mut w, 1, 0, [0.0, rig.oy + drop, 0.0], &rig.chassis);
    let r = rig.size as f64 / 2.0;
    let mut ids = Vec::new();
    for (i, (x, z)) in rig.wheels.iter().enumerate() {
        let id = 10 + i as i32;
        let cells: Vec<[i16; 3]> = (0..rig.size).flat_map(|y| (0..rig.size).map(move |z| [0i16, y, z])).collect();
        let wy = rig.oy + drop + rig.axle - r;
        body_cells(&mut w, id, 16, [*x, wy, z - (rig.size as f64 - 1.0) / 2.0], &cells);
        joint(&mut w, id, id, 1, JOINT_HINGE, [0.5, r, r], [x + 0.5, rig.axle, z + 0.5], [1.0, 0.0, 0.0], 0.0, (0.0, 4.0e5));
        ids.push(id);
    }
    for x in -2..=2 {
        for y in -1..=1 {
            for z in -1..=4 {
                section(&mut w, [x, y, z], move |_, yy, zz| (y == -1 && yy == 15) || (step && y == 0 && yy == 0 && z == 1 && (zz == 14 || zz == 15)));
            }
        }
    }
    e.step(&w.buf).unwrap();
    let n = rig.chassis.len() as f32 + rig.wheels.len() as f32 * (rig.size * rig.size) as f32;
    let tq = n * 4000.0;
    let (mut max_vy, mut max_w, mut min_up) = (0.0f32, 0.0f32, 1.0f32);
    let mut trace = Vec::new();
    for t in 0..220 {
        let mut w = Writer::default();
        players(&mut w, &[(7, [2.0, 1.0, -6.0], true)]);
        if drive && (40..180).contains(&t) {
            for (k, id) in ids.iter().enumerate() {
                let side = if rig.wheels[k].0 < 0.0 { -1.0 } else { 1.0 };
                w.u8(22);
                w.i32(*id);
                w.f32(rig.speed * (1.0 - turn * side * 0.7));
                w.f32(tq);
            }
        } else if drive && t >= 180 {
            for id in ids.iter() {
                w.u8(22);
                w.i32(*id);
                w.f32(0.0);
                w.f32(tq * 0.3);
            }
        }
        e.step(&w.buf).unwrap();
        let b = &e.bodies[&1];
        let rb = &e.lanes[b.lane].bodies[b.handle];
        let v = rb.linvel();
        let a = rb.angvel();
        let up = (rb.position().rotation * rapier3d::glamx::Vec3::Y).y;
        if t > 8 {
            max_vy = max_vy.max(v.y.abs());
            max_w = max_w.max(a.length());
            min_up = min_up.min(up);
        }
        if t % 20 == 0 {
            let p = com(&e, 1);
            trace.push(format!("{t}:{:.1}/{:.2}/{:.1} v{:.1}", p[0], p[1], p[2], v.length()));
        }
    }
    let p = com(&e, 1);
    (format!("{:8} step {} turn {} drop {}: max_vy {:.2} max_w {:.2} min_up {:.2} end {:.1},{:.2},{:.1}\n   {}", rig.name, step, turn, drop, max_vy, max_w, min_up, p[0], p[1], p[2], trace.join(" ")), max_vy, max_w, min_up)
}

#[test]
fn vehicles_stay_upright_and_calm() {
    let mut bad = Vec::new();
    for rig in rigs() {
        for (step, turn, drop) in [(false, 0.0, 0.0), (false, 0.0, 1.0), (true, 0.0, 0.0), (false, 1.0, 0.0)] {
            let (report, max_vy, max_w, min_up) = rig_run(&rig, step, turn, drop);
            let calm_limit = if step || drop > 0.0 { 7.0 } else { 3.0 };
            if min_up < 0.85 || max_w > 3.0 || max_vy > calm_limit {
                bad.push(report);
            }
        }
    }
    assert!(bad.is_empty(), "{}", bad.join("\n"));
}

#[test]
fn parked_vehicles_do_not_creep() {
    let mut bad = Vec::new();
    for rig in rigs() {
        let (report, _, _, _) = rig_sim(&rig, false, 0.0, 0.0, false);
        let start = report.split_whitespace().find(|w| w.starts_with("20:")).map(|w| w.to_string()).unwrap_or_default();
        let end = report.split("end ").nth(1).and_then(|r| r.split_whitespace().next()).unwrap_or("").to_string();
        let a: Vec<f64> = start.trim_start_matches("20:").split('/').map(|v| v.parse().unwrap_or(0.0)).collect();
        let b: Vec<f64> = end.split(',').map(|v| v.parse().unwrap_or(0.0)).collect();
        if a.len() == 3 && b.len() == 3 && ((a[0] - b[0]).abs() > 0.15 || (a[2] - b[2]).abs() > 0.15) {
            bad.push(report);
        }
    }
    assert!(bad.is_empty(), "{}", bad.join("\n"));
}
