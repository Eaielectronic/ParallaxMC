use super::*;

#[test]
fn kinematic_stops_at_ceiling() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    section(&mut w, [0, 0, 0], |_, y, _| y == 8);
    body(&mut w, 1, 1, 0, [4.0, 2.0, 4.0], [3, 1, 3], 0);
    w.u8(6);
    w.i32(1);
    for v in [0.0f32, 2.0, 0.0, 0.0, 0.0, 0.0] {
        w.f32(v);
    }
    e.step(&w.buf).unwrap();
    for _ in 0..80 {
        let mut w = Writer::default();
        players(&mut w, &[(7, [20.0, 0.0, 20.0], true)]);
        e.step(&w.buf).unwrap();
    }
    let p = com(&e, 1);
    assert!(p[1] < 7.5 + 0.06 && p[1] > 7.0, "{p:?}");
}

#[test]
fn kinematic_stops_at_fixed_body() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    body(&mut w, 2, 2, 0, [10.0, 0.0, 0.0], [1, 3, 5], 0);
    body(&mut w, 1, 1, 0, [0.0, 0.0, 0.0], [3, 1, 3], 0);
    w.u8(6);
    w.i32(1);
    for v in [3.0f32, 0.0, 0.0, 0.0, 0.0, 0.0] {
        w.f32(v);
    }
    e.step(&w.buf).unwrap();
    for _ in 0..80 {
        let mut w = Writer::default();
        players(&mut w, &[(7, [20.0, 0.0, 20.0], true)]);
        e.step(&w.buf).unwrap();
    }
    let p = com(&e, 1);
    assert!(p[0] < 8.5 + 0.06 && p[0] > 8.0, "{p:?}");
}

#[test]
fn dynamic_slides_on_ground_when_pushed() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    material(&mut w, 0, 700.0);
    body(&mut w, 1, 0, 0, [2.0, 0.0, 2.0], [3, 1, 10], 0);
    e.step(&w.buf).unwrap();
    let mut w = Writer::default();
    for sx in -1..=1 {
        for sz in -1..=2 {
            section(&mut w, [sx, -1, sz], |_, y, _| y < 15);
            section(&mut w, [sx, 0, sz], |_, _, _| false);
        }
    }
    e.step(&w.buf).unwrap();
    for _ in 0..40 {
        let mut w = Writer::default();
        players(&mut w, &[(7, [30.0, 0.0, 30.0], true)]);
        e.step(&w.buf).unwrap();
    }
    let start = com(&e, 1);
    let m = 30.0 * 700.0;
    for _ in 0..40 {
        let mut w = Writer::default();
        players(&mut w, &[(7, [30.0, 0.0, 30.0], true)]);
        w.u8(8);
        w.i32(1);
        for v in [0.0f32, 0.0, m * 27.0, -m * 8.0, 0.0, 0.0] {
            w.f32(v);
        }
        e.step(&w.buf).unwrap();
    }
    let end = com(&e, 1);
    assert!(end[2] - start[2] > 3.0 && end[1] > -0.6, "{start:?} -> {end:?}");
}

#[test]
fn body_spawned_inside_terrain_is_lifted_out() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    material(&mut w, 0, 700.0);
    body(&mut w, 1, 0, 0, [2.0, -1.5, 2.0], [3, 1, 10], 0);
    e.step(&w.buf).unwrap();
    let mut w = Writer::default();
    for sx in -1..=1 {
        for sz in -1..=2 {
            section(&mut w, [sx, -1, sz], |_, y, _| y < 15);
            section(&mut w, [sx, 0, sz], |_, _, _| false);
        }
    }
    e.step(&w.buf).unwrap();
    for _ in 0..60 {
        let mut w = Writer::default();
        players(&mut w, &[(7, [30.0, 0.0, 30.0], true)]);
        e.step(&w.buf).unwrap();
    }
    let p = com(&e, 1);
    assert!(p[1] > -0.6 && p[1] < -0.3, "{p:?}");
}

#[test]
fn rope_holds_body_under_world_anchor() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    body(&mut w, 1, 0, 0, [0.0, 0.0, 0.0], [1, 1, 1], 0);
    joint(&mut w, 1, 1, -1, JOINT_ROPE, [0.5, 1.0, 0.5], [0.5, 5.0, 0.5], [0.0, 1.0, 0.0], 3.0, (0.0, 0.0));
    for x in -1..=1 {
        for y in -1..=1 {
            for z in -1..=1 {
                section(&mut w, [x, y, z], |_, _, _| false);
            }
        }
    }
    e.step(&w.buf).unwrap();
    for _ in 0..120 {
        let mut w = Writer::default();
        players(&mut w, &[(7, [3.0, 0.0, 3.0], true)]);
        e.step(&w.buf).unwrap();
    }
    let p = com(&e, 1);
    assert!(p[1] > 1.3 && p[1] < 1.7, "{p:?}");
}

#[test]
fn hinge_motor_spins_wheel_on_world_axle() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    body(&mut w, 1, 0, 0, [0.0, 10.0, 0.0], [3, 3, 1], 0);
    joint(&mut w, 1, 1, -1, JOINT_HINGE, [1.5, 1.5, 0.5], [1.5, 11.5, 0.5], [0.0, 0.0, 1.0], 0.0, (3.0, 1.0e6));
    for x in -1..=1 {
        for y in -1..=1 {
            for z in -1..=1 {
                section(&mut w, [x, y, z], |_, _, _| false);
            }
        }
    }
    e.step(&w.buf).unwrap();
    for _ in 0..60 {
        let mut w = Writer::default();
        players(&mut w, &[(7, [3.0, 10.0, 3.0], true)]);
        e.step(&w.buf).unwrap();
    }
    let p = com(&e, 1);
    assert!((p[1] - 11.5).abs() < 0.1 && (p[0] - 1.5).abs() < 0.1, "{p:?}");
    let b = &e.bodies[&1];
    let av = e.lanes[b.lane].bodies[b.handle].angvel();
    assert!((av.z - 3.0).abs() < 0.3, "{av:?}");
}

#[test]
fn weld_keeps_two_bodies_together() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    body(&mut w, 1, 0, 0, [0.0, 10.0, 0.0], [2, 1, 2], 0);
    body(&mut w, 2, 0, 0, [2.0, 10.0, 0.0], [2, 1, 2], 0);
    joint(&mut w, 1, 1, -1, JOINT_FIXED, [0.0, 0.5, 0.0], [0.0, 10.5, 0.0], [0.0, 1.0, 0.0], 0.0, (0.0, 0.0));
    joint(&mut w, 2, 2, 1, JOINT_FIXED, [0.0, 0.5, 1.0], [2.0, 0.5, 1.0], [0.0, 1.0, 0.0], 0.0, (0.0, 0.0));
    for x in -1..=1 {
        for y in -1..=1 {
            for z in -1..=1 {
                section(&mut w, [x, y, z], |_, _, _| false);
            }
        }
    }
    e.step(&w.buf).unwrap();
    for _ in 0..60 {
        let mut w = Writer::default();
        players(&mut w, &[(7, [3.0, 10.0, 3.0], true)]);
        e.step(&w.buf).unwrap();
    }
    let p = com(&e, 2);
    assert!((p[0] - 3.0).abs() < 0.15 && (p[1] - 10.5).abs() < 0.15, "{p:?}");
}

fn body_flags(w: &mut Writer, id: i32, flags: u8, origin: [f64; 3], size: [i32; 3]) {
    w.u8(3);
    w.i32(id);
    w.u8(0);
    w.u8(flags);
    w.f64(origin[0]);
    w.f64(origin[1]);
    w.f64(origin[2]);
    w.f32(0.0);
    w.f32(0.0);
    w.f32(0.0);
    w.f32(1.0);
    w.u32((size[0] * size[1] * size[2]) as u32);
    for y in 0..size[1] {
        for z in 0..size[2] {
            for x in 0..size[0] {
                w.i16(x as i16);
                w.i16(y as i16);
                w.i16(z as i16);
                w.u16(0);
            }
        }
    }
}

#[test]
fn car_drives_forward() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    material(&mut w, 0, 2400.0);
    body_flags(&mut w, 1, 0, [0.0, 1.0, 0.0], [5, 1, 8]);
    let wheels = [(-1.0, 1.0), (-1.0, 6.0), (5.0, 1.0), (5.0, 6.0)];
    for (i, (x, z)) in wheels.iter().enumerate() {
        body_flags(&mut w, 10 + i as i32, 16, [*x, 0.0, z - 1.0], [1, 3, 3]);
        joint(&mut w, 10 + i as i32, 10 + i as i32, 1, JOINT_HINGE, [0.5, 1.5, 1.5], [x + 0.5, 0.5, z + 0.5], [1.0, 0.0, 0.0], 0.0, (0.0, 4.0e5));
    }
    for x in -1..=1 {
        for y in -1..=1 {
            for z in -1..=3 {
                section(&mut w, [x, y, z], |_, yy, _| y == -1 && yy == 15);
            }
        }
    }
    e.step(&w.buf).unwrap();
    let mut track = Vec::new();
    let mut zs = Vec::new();
    for t in 0..120 {
        let mut w = Writer::default();
        players(&mut w, &[(7, [3.0, 0.0, -12.0], true)]);
        if t >= 30 {
            for i in 0..4 {
                w.u8(22);
                w.i32(10 + i);
                w.f32(8.0);
                w.f32(4.0e5);
            }
        }
        e.step(&w.buf).unwrap();
        if t % 10 == 0 {
            let p = com(&e, 1);
            let b = &e.bodies[&10];
            let av = e.lanes[b.lane].bodies[b.handle].angvel();
            let cb = &e.bodies[&1];
            let cav = e.lanes[cb.lane].bodies[cb.handle].angvel();
            let nj = e.lanes[0].impulse_joints.iter().count() + e.lanes[1].impulse_joints.iter().count();
            track.push(format!("{:.2},{:.2},{:.2} w={:.2},{:.2},{:.2} cw={:.2} lanes {} {} joints {}", p[0], p[1], p[2], av.x, av.y, av.z, cav.x, cb.lane, b.lane, nj));
            zs.push(p[2]);
        }
    }
    let p = com(&e, 1);
    assert!(p[2] > 20.0 && zs[2] < 4.5 && zs.windows(2).skip(4).all(|w| w[1] > w[0]), "{:#?}", track);
}

#[test]
fn hinge_brake_holds_against_torque() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    material(&mut w, 0, 2400.0);
    body_flags(&mut w, 1, 16, [0.0, 10.0, 0.0], [1, 3, 3]);
    joint(&mut w, 1, 1, -1, JOINT_HINGE, [0.5, 1.5, 1.5], [0.5, 11.5, 1.5], [1.0, 0.0, 0.0], 0.0, (0.0, 4.0e5));
    for x in -1..=1 {
        for y in -1..=1 {
            for z in -1..=1 {
                section(&mut w, [x, y, z], |_, _, _| false);
            }
        }
    }
    e.step(&w.buf).unwrap();
    let mut out = Vec::new();
    for t in 0..60 {
        let mut w = Writer::default();
        players(&mut w, &[(7, [3.0, 10.0, -12.0], true)]);
        w.u8(8);
        w.i32(1);
        for v in [0.0f32, 0.0, 0.0, 50000.0, 0.0, 0.0] {
            w.f32(v);
        }
        e.step(&w.buf).unwrap();
        let b = &e.bodies[&1];
        let av = e.lanes[b.lane].bodies[b.handle].angvel();
        if t % 10 == 0 {
            out.push(format!("{:.3}", av.x));
        }
    }
    let b = &e.bodies[&1];
    let av = e.lanes[b.lane].bodies[b.handle].angvel();
    assert!(av.x.abs() < 0.2, "{out:?}");
}

#[test]
fn windmill_rotor_turns() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    material(&mut w, 0, 450.0);
    body(&mut w, 2, 2, 0, [0.0, 0.0, 0.0], [2, 9, 2], 0);
    w.u8(3);
    w.i32(1);
    w.u8(0);
    w.u8(0);
    w.f64(1.0);
    w.f64(7.0);
    w.f64(-1.0);
    for v in [0.0f32, 0.0, 0.0, 1.0] {
        w.f32(v);
    }
    let mut cells = vec![(0i16, 0i16)];
    for k in 1..=4i16 {
        cells.extend([(k, 0), (-k, 0), (0, k), (0, -k)]);
    }
    w.u32(cells.len() as u32);
    for (x, y) in cells.iter() {
        w.i16(*x);
        w.i16(*y);
        w.i16(0);
        w.u16(0);
    }
    joint(&mut w, 1, 1, -1, JOINT_HINGE, [0.5, 0.5, 0.5], [1.5, 7.5, -0.5], [0.0, 0.0, 1.0], 0.0, (0.8, 2.3e5));
    for x in -1..=1 {
        for y in -1..=1 {
            for z in -1..=1 {
                section(&mut w, [x, y, z], |_, yy, _| y == -1 && yy == 15);
            }
        }
    }
    e.step(&w.buf).unwrap();
    for _ in 0..60 {
        let mut w = Writer::default();
        players(&mut w, &[(7, [6.0, 0.0, 6.0], true)]);
        e.step(&w.buf).unwrap();
    }
    let b = &e.bodies[&1];
    let av = e.lanes[b.lane].bodies[b.handle].angvel();
    assert!((av.z - 0.8).abs() < 0.1, "{av:?} {:?}", com(&e, 1));
}

#[test]
fn car_turns_with_differential() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    material(&mut w, 0, 2400.0);
    body_flags(&mut w, 1, 0, [0.0, 1.0, 0.0], [5, 1, 8]);
    let wheels = [(-1.0, 1.0), (-1.0, 6.0), (5.0, 1.0), (5.0, 6.0)];
    for (i, (x, z)) in wheels.iter().enumerate() {
        body_flags(&mut w, 10 + i as i32, 16, [*x, 0.0, z - 1.0], [1, 3, 3]);
        joint(&mut w, 10 + i as i32, 10 + i as i32, 1, JOINT_HINGE, [0.5, 1.5, 1.5], [x + 0.5, 0.5, z + 0.5], [1.0, 0.0, 0.0], 0.0, (0.0, 4.0e5));
    }
    for x in -2..=2 {
        for y in -1..=1 {
            for z in -1..=3 {
                section(&mut w, [x, y, z], |_, yy, _| y == -1 && yy == 15);
            }
        }
    }
    e.step(&w.buf).unwrap();
    let mut track = Vec::new();
    for t in 0..120 {
        let mut w = Writer::default();
        players(&mut w, &[(7, [3.0, 0.0, -12.0], true)]);
        if t >= 10 {
            for i in 0..4 {
                let left = i < 2;
                let v = if t < 50 { 8.0 } else if left { 8.0 * 1.7 } else { 8.0 * 0.3 };
                w.u8(22);
                w.i32(10 + i);
                w.f32(v);
                w.f32(4.0e5);
            }
            if t >= 50 {
                let b = &e.bodies[&1];
                let yr = e.lanes[b.lane].bodies[b.handle].angvel().y;
                let inertia = 182000.0f32 * 8.0;
                w.u8(8);
                w.i32(1);
                for v in [0.0f32, 0.0, 0.0, 0.0, (1.3 - yr) * inertia * 3.0, 0.0] {
                    w.f32(v);
                }
            }
        }
        e.step(&w.buf).unwrap();
        if t % 10 == 0 {
            let b = &e.bodies[&1];
            let q = e.lanes[b.lane].bodies[b.handle].position().rotation;
            let f = q * rapier3d::glamx::Vec3::Z;
            let p = com(&e, 1);
            track.push(format!("t{t} x={:.2} z={:.2} fwd=({:.2},{:.2})", p[0], p[2], f.x, f.z));
        }
    }
    let b = &e.bodies[&1];
    let f = e.lanes[b.lane].bodies[b.handle].position().rotation * rapier3d::glamx::Vec3::Z;
    assert!(f.z < 0.5, "{:#?}", track);
}

#[test]
fn stairs_boxes_allow_step() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    w.u8(3);
    w.i32(1);
    w.u8(2);
    w.u8(0);
    w.f64(0.0);
    w.f64(10.0);
    w.f64(0.0);
    for v in [0.0f32, 0.0, 0.0, 1.0] {
        w.f32(v);
    }
    let mut vox = Vec::new();
    for z in 0..4i16 {
        for y in 0..z {
            vox.push((0i16, y, z, 0u16));
        }
        vox.push((0i16, z, z, 0x4000u16 | (2 << 12)));
    }
    w.u32(vox.len() as u32);
    for (x, y, z, m) in vox.iter() {
        w.i16(*x);
        w.i16(*y);
        w.i16(*z);
        w.u16(*m);
    }
    e.step(&w.buf).unwrap();
    let mut boxes = Vec::new();
    for _ in 0..3 {
        let mut w = Writer::default();
        players(&mut w, &[(7, [0.5, 10.0, 0.6], true)]);
        e.step(&w.buf).unwrap();
    }
    for s in e.layer.players[&7].boxes.sent() {
        boxes.push(format!("({:.2},{:.2},{:.2}) top={:.2} size={}", s.0.x, s.0.y, s.0.z, s.0.y + s.1 as f64, s.1));
    }
    let first = boxes.iter().filter(|s| s.contains("top=11.50")).count();
    assert!(first > 0, "{:#?}", boxes);
}

#[test]
fn flying_body_never_stops_for_new_terrain() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    material(&mut w, 1, 700.0);
    body(&mut w, 1, 0, 0, [0.0, 60.0, 0.0], [9, 7, 9], 1);
    let mut inbox = std::collections::VecDeque::from([Writer::default()]);
    let mut cmd = w;
    let mut stops = Vec::new();
    for t in 0..240 {
        let at = if t == 0 { [4.0, 60.0, 4.0] } else { com(&e, 1) };
        players(&mut cmd, &[(7, at, false)]);
        if t > 0 {
            let (lane, handle) = (e.bodies[&1].lane, e.bodies[&1].handle);
            e.lanes[lane].bodies[handle].set_linvel(rapier3d::glamx::Vec3::new(9.0, 0.5, -7.0), true);
        }
        e.step(&cmd.buf).unwrap();
        if t > 20 && e.bodies[&1].waiting {
            stops.push(t);
        }
        let mut reply = Writer::default();
        answer(&e, &mut reply, 0);
        inbox.push_back(reply);
        cmd = inbox.pop_front().unwrap();
    }
    assert!(stops.is_empty(), "figé en attendant le terrain aux ticks {stops:?}");
    assert!(com(&e, 1)[0] > 90.0, "{:?}", com(&e, 1));
}
