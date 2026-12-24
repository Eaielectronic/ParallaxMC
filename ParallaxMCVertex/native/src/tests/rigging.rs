use super::*;

fn open_space(w: &mut Writer) {
    for x in -1..=1 {
        for y in -1..=2 {
            for z in -1..=1 {
                section(w, [x, y, z], |_, _, _| false);
            }
        }
    }
}

fn settle(e: &mut Engine, ticks: usize, at: [f64; 3]) {
    for _ in 0..ticks {
        let mut w = Writer::default();
        players(&mut w, &[(7, at, true)]);
        e.step(&w.buf).unwrap();
    }
}

#[test]
fn chain_hangs_and_carries_platform() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    material(&mut w, 3, 7800.0);
    for k in 0..6 {
        body(&mut w, 1 + k, 0, 32, [0.0, 19.0 - k as f64, 0.0], [1, 1, 1], 3);
    }
    body(&mut w, 10, 0, 0, [-1.0, 13.0, -1.0], [3, 1, 3], 0);
    joint(&mut w, 1, 1, -1, JOINT_BALL, [0.5, 1.0, 0.5], [0.5, 20.0, 0.5], [0.0, 1.0, 0.0], 0.0, (0.0, 0.0));
    for k in 0..5 {
        joint(&mut w, 2 + k, 2 + k, 1 + k, JOINT_BALL, [0.5, 1.0, 0.5], [0.5, 0.0, 0.5], [0.0, 1.0, 0.0], 0.0, (0.0, 0.0));
    }
    joint(&mut w, 9, 10, 6, JOINT_BALL, [1.5, 1.0, 1.5], [0.5, 0.0, 0.5], [0.0, 1.0, 0.0], 0.0, (0.0, 0.0));
    open_space(&mut w);
    e.step(&w.buf).unwrap();
    settle(&mut e, 200, [3.0, 16.0, 3.0]);
    let rest = com(&e, 10);
    assert!((rest[0] - 0.5).abs() < 0.05 && (rest[2] - 0.5).abs() < 0.05 && (rest[1] - 13.5).abs() < 0.15, "au repos {rest:?}");
    {
        let b = &e.bodies[&10];
        let lane = b.lane;
        let h = b.handle;
        e.lanes[lane].bodies[h].set_linvel(rapier3d::glamx::Vec3::new(4.0, 0.0, 0.0), true);
    }
    settle(&mut e, 40, [3.0, 16.0, 3.0]);
    let swing = com(&e, 10);
    assert!((swing[0] - 0.5).abs() > 0.3, "la plateforme doit se balancer {swing:?}");
    settle(&mut e, 600, [3.0, 16.0, 3.0]);
    let p = com(&e, 10);
    assert!((p[1] - 13.5).abs() < 0.6 && (p[0] - 0.5).abs() < 2.0, "{p:?}");
    for k in 1..6 {
        let a = com(&e, k);
        let b = com(&e, k + 1);
        let d = ((a[0] - b[0]).powi(2) + (a[1] - b[1]).powi(2) + (a[2] - b[2]).powi(2)).sqrt();
        assert!((d - 1.0).abs() < 0.1, "maillons {k} {d}");
    }
}

#[test]
fn elastic_mount_bounces_then_settles() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    body(&mut w, 1, 0, 0, [0.0, 10.0, 0.0], [1, 1, 1], 0);
    joint(&mut w, 1, 1, -1, JOINT_ELASTIC, [0.5, 1.0, 0.5], [0.5, 11.0, 0.5], [0.0, 1.0, 0.0], 0.0, (2.0, 0.1));
    open_space(&mut w);
    e.step(&w.buf).unwrap();
    let mut low = f64::MAX;
    for _ in 0..40 {
        settle(&mut e, 1, [3.0, 10.0, 3.0]);
        low = low.min(com(&e, 1)[1]);
    }
    settle(&mut e, 400, [3.0, 10.0, 3.0]);
    let p = com(&e, 1);
    let sag = 10.5 - p[1];
    assert!(sag > 0.03 && sag < 0.6, "affaissement {sag}");
    assert!(p[1] - low > 0.03, "doit rebondir : bas {low} repos {}", p[1]);
    let b = &e.bodies[&1];
    assert!(e.lanes[b.lane].bodies[b.handle].linvel().length() < 0.05);
}

#[test]
fn flexible_bridge_sags_but_holds() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    let n = 8;
    for k in 0..n {
        body(&mut w, 1 + k, 0, 0, [k as f64, 10.0, 0.0], [1, 1, 3], 0);
    }
    joint(&mut w, 1, 1, -1, JOINT_BALL, [0.0, 0.5, 1.5], [0.0, 10.5, 1.5], [0.0, 0.0, 1.0], 0.0, (0.0, 0.0));
    joint(&mut w, 2, n, -1, JOINT_BALL, [1.0, 0.5, 1.5], [n as f64, 10.5, 1.5], [0.0, 0.0, 1.0], 0.0, (0.0, 0.0));
    for k in 1..n {
        joint(&mut w, 10 + k, 1 + k, k, JOINT_FLEX, [0.0, 0.5, 1.5], [1.0, 0.5, 1.5], [0.0, 0.0, 1.0], 0.0, (1.5, 0.5));
    }
    open_space(&mut w);
    e.step(&w.buf).unwrap();
    settle(&mut e, 300, [3.0, 13.0, 8.0]);
    let mid = com(&e, n / 2);
    let sag = 10.5 - mid[1];
    assert!(sag > 0.05 && sag < 2.5, "affaissement {sag} {mid:?}");
    let b = &e.bodies[&(n / 2)];
    let v = e.lanes[b.lane].bodies[b.handle].linvel().length();
    assert!(v < 0.25, "vitesse {v} {mid:?}");
    println!("pont : affaissement {sag:.2}");
}

#[test]
fn contacts_report_weight_on_floor() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    material(&mut w, 1, 2400.0);
    body(&mut w, 1, 0, 0, [0.0, 6.0, 0.0], [2, 2, 2], 1);
    run(&mut e, 120, w, 0, Some([40.0, 0.0, 0.0]));
    let mut w = Writer::default();
    w.u8(27);
    w.u16(1);
    w.i32(1);
    run(&mut e, 1, w, 0, Some([40.0, 0.0, 0.0]));
    let mut total = 0.0f32;
    let mut n = 0;
    for r in records(&e.out.buf) {
        if r.kind == OUT_CONTACTS {
            let mut rd = Reader::new(&r.data);
            assert_eq!(rd.i32().unwrap(), 1);
            n = rd.u16().unwrap();
            for _ in 0..n {
                let y = rd.f64().unwrap();
                let _ = (rd.f64().unwrap(), rd.f64().unwrap());
                let ny = { rd.f32().unwrap(); let v = rd.f32().unwrap(); rd.f32().unwrap(); v };
                let f = rd.f32().unwrap();
                rd.u8().unwrap();
                let _ = y;
                total += f * ny.max(0.0);
            }
        }
    }
    let b = &e.bodies[&1];
    let weight = e.lanes[b.lane].bodies[b.handle].mass() * e.lanes[0].gravity.y.abs();
    assert!(n >= 3, "points {n}");
    assert!((total - weight).abs() < weight * 0.35, "appui {total} poids {weight}");
}

#[test]
fn kinematic_turns_on_ground() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    section(&mut w, [0, 0, 0], |_, y, _| y <= 1);
    body(&mut w, 1, 1, 0, [4.0, 2.0, 4.0], [5, 1, 5], 0);
    w.u8(6);
    w.i32(1);
    for v in [0.0f32, 0.0, 0.0, 0.0, 1.0, 0.0] {
        w.f32(v);
    }
    e.step(&w.buf).unwrap();
    for _ in 0..20 {
        let mut w = Writer::default();
        players(&mut w, &[(7, [30.0, 3.0, 30.0], true)]);
        e.step(&w.buf).unwrap();
    }
    let b = &e.bodies[&1];
    let q = e.lanes[b.lane].bodies[b.handle].position().rotation;
    assert!(q.y.abs() > 0.3, "{q:?}");
}

fn piston_push(snap: bool) -> ([f64; 3], f32) {
    piston_push_wall(snap, false)
}

fn piston_push_wall(snap: bool, wall: bool) -> ([f64; 3], f32) {
    let mut e = Engine::new();
    let mut w = Writer::default();
    material(&mut w, 1, 600.0);
    for sx in -1..=1 {
        for sy in -1..=0 {
            for sz in -1..=0 {
                section(&mut w, [sx, sy, sz], |x, y, _| sy == 0 && sx >= 0 && (y == 0 || (sx == 0 && wall && x == 6 && y <= 3)));
            }
        }
    }
    body(&mut w, 2, 0, 0, [4.0, 1.0, 4.0], [2, 2, 2], 1);
    body(&mut w, 1, 1, 0, [1.0, 1.0, 4.0], [1, 2, 2], 0);
    e.step(&w.buf).unwrap();
    for _ in 0..40 {
        let mut w = Writer::default();
        players(&mut w, &[(7, [5.0, 1.0, 9.0], true)]);
        e.step(&w.buf).unwrap();
    }
    let start = com(&e, 2);
    for k in 0..30 {
        let mut w = Writer::default();
        w.u8(6);
        w.i32(1);
        let v = if k < 20 { 4.0f32 } else { 0.0 };
        for x in [v, 0.0, 0.0, 0.0, 0.0, 0.0] {
            w.f32(x);
        }
        if snap && k == 20 {
            let p = com(&e, 1);
            w.u8(5);
            w.i32(1);
            w.f64(p[0] - 0.5 + 0.3);
            w.f64(p[1] - 1.0);
            w.f64(p[2] - 1.0);
            for q in [0.0f32, 0.0, 0.0, 1.0] {
                w.f32(q);
            }
        }
        players(&mut w, &[(7, [5.0, 1.0, 9.0], true)]);
        e.step(&w.buf).unwrap();
    }
    let mut vmax = 0.0f32;
    for _ in 0..60 {
        let mut w = Writer::default();
        players(&mut w, &[(7, [5.0, 1.0, 9.0], true)]);
        e.step(&w.buf).unwrap();
        let b = &e.bodies[&2];
        vmax = vmax.max(e.lanes[b.lane].bodies[b.handle].linvel().length());
    }
    let end = com(&e, 2);
    ([end[0] - start[0], end[1] - start[1], end[2] - start[2]], vmax)
}

#[test]
fn piston_pousse_sans_ejecter() {
    let (d, _) = piston_push(false);
    assert!((d[0] - 2.5).abs() < 0.2 && d[1].abs() < 0.1 && d[2].abs() < 0.1, "poussée libre {d:?}");
    let (d2, _) = piston_push(true);
    assert!((d2[0] - 2.5).abs() < 0.2 && d2[1].abs() < 0.1, "poussée recalée {d2:?}");
    let (d3, v3) = piston_push_wall(false, true);
    assert!(d3[0].abs() < 0.1 && d3[1].abs() < 0.1 && v3 < 0.5, "caisse coincée {d3:?} {v3}");
}

fn tilted_face(deg: f32) -> (rapier3d::glamx::Vec3, rapier3d::glamx::Vec3) {
    use rapier3d::glamx::{DVec3, Quat, Vec3};
    let mut e = Engine::new();
    let mut w = Writer::default();
    body(&mut w, 3, 1, 0, [0.0, 20.0, 0.0], [6, 1, 6], 0);
    e.step(&w.buf).unwrap();
    let q = Quat::from_rotation_x(deg.to_radians());
    let c = com(&e, 3);
    let mut w = Writer::default();
    w.u8(5);
    w.i32(3);
    w.f64(c[0]);
    w.f64(c[1]);
    w.f64(c[2]);
    for v in [q.x, q.y, q.z, q.w] {
        w.f32(v);
    }
    e.step(&w.buf).unwrap();
    let b = &e.bodies[&3];
    let (bp, bq) = e.body_world_pose(b);
    let foot = bp + (bq * Vec3::new(0.0, 0.5, 0.0)).as_dvec3() + DVec3::new(0.0, 0.05, 0.0);
    let (n, _) = e.layer.face_under(&e.world, b, foot).expect("surface");
    (n, bq * Vec3::Y)
}

#[test]
fn pente_raide_reconnue() {
    let (n, up) = tilted_face(60.0);
    assert!(n.dot(up) > 0.99 && n.y < 0.6, "{n:?} {up:?}");
    let (n, up) = tilted_face(30.0);
    assert!(n.dot(up) > 0.99 && n.y > 0.8, "{n:?} {up:?}");
    let (n, _) = tilted_face(0.0);
    assert!(n.y > 0.99, "{n:?}");
}

#[test]
fn marches_inclinees_restent_praticables() {
    use rapier3d::glamx::{DVec3, Quat, Vec3};
    let mut e = Engine::new();
    let mut w = Writer::default();
    let mut cells = Vec::new();
    for z in 0..10i16 {
        for y in 0..=z / 2 {
            for x in 0..4i16 {
                cells.push([x, y, z]);
            }
        }
    }
    body_cells(&mut w, 4, 1, [0.0, 20.0, 0.0], &cells);
    e.step(&w.buf).unwrap();
    let c = com(&e, 4);
    let q = Quat::from_rotation_x(-20f32.to_radians());
    let mut w = Writer::default();
    w.u8(5);
    w.i32(4);
    w.f64(c[0]);
    w.f64(c[1]);
    w.f64(c[2]);
    for v in [q.x, q.y, q.z, q.w] {
        w.f32(v);
    }
    e.step(&w.buf).unwrap();
    let b = &e.bodies[&4];
    let (bp, bq) = e.body_world_pose(b);
    let com_l = b.proto.com;
    let mut risers = 0;
    let mut steep = Vec::new();
    for i in 2..36 {
        let lz = 1.0 + i as f32 * 0.22;
        let top = (lz.floor() as i32 / 2 + 1) as f32;
        let local = Vec3::new(2.0, top + 0.02, lz);
        let foot = bp + (bq * (local - com_l)).as_dvec3() + DVec3::new(0.0, 0.05, 0.0);
        if let Some((n, _)) = e.layer.face_under(&e.world, b, foot)
            && n.y < 0.643 {
                risers += 1;
            }
        if let Some((n, _)) = e.layer.slope_under(&e.world, b, foot)
            && n.y < 0.643 {
                steep.push(format!("z{lz:.2} n=({:.2},{:.2},{:.2})", n.x, n.y, n.z));
            }
    }
    assert!(steep.is_empty(), "marches prises pour une pente raide (contremarches vues {risers}) : {steep:?}");
}

#[test]
fn plaque_raide_reste_raide() {
    use rapier3d::glamx::{DVec3, Vec3};
    let (_, up) = tilted_face(60.0);
    let mut e = Engine::new();
    let mut w = Writer::default();
    body(&mut w, 3, 1, 0, [0.0, 20.0, 0.0], [6, 1, 6], 0);
    e.step(&w.buf).unwrap();
    let q = rapier3d::glamx::Quat::from_rotation_x(60f32.to_radians());
    let c = com(&e, 3);
    let mut w = Writer::default();
    w.u8(5);
    w.i32(3);
    w.f64(c[0]);
    w.f64(c[1]);
    w.f64(c[2]);
    for v in [q.x, q.y, q.z, q.w] {
        w.f32(v);
    }
    e.step(&w.buf).unwrap();
    let b = &e.bodies[&3];
    let (bp, bq) = e.body_world_pose(b);
    let foot = bp + (bq * Vec3::new(0.0, 0.5, 0.0)).as_dvec3() + DVec3::new(0.0, 0.05, 0.0);
    let (n, _) = e.layer.slope_under(&e.world, b, foot).expect("surface");
    assert!(n.y < 0.6 && n.dot(up) > 0.95, "{n:?} {up:?}");
}
