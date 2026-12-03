use super::*;

fn aero_set(w: &mut Writer, id: i32, els: &[(u8, u8, [f32; 3], [f32; 3], [f32; 3], f32, f32)], lifts: &[([f32; 3], f32)], gyro: f32) {
    w.u8(23);
    w.i32(id);
    w.u16(els.len() as u16);
    for (k, c, p, n, ax, a, b) in els {
        w.u8(*k);
        w.u8(*c);
        for v in p.iter().chain(n.iter()).chain(ax.iter()) {
            w.f32(*v);
        }
        w.f32(*a);
        w.f32(*b);
    }
    w.u16(lifts.len() as u16);
    for (p, u) in lifts {
        for v in p {
            w.f32(*v);
        }
        w.f32(*u);
    }
    w.f32(gyro);
}

fn open_sky(w: &mut Writer, ys: std::ops::RangeInclusive<i32>) {
    for x in -1..=1 {
        for y in ys.clone() {
            for z in -1..=1 {
                section(w, [x, y, z], |_, _, _| false);
            }
        }
    }
}

fn air_run(start_y: f64, units: f32, ticks: usize, levi: bool) -> Vec<f64> {
    let mut e = Engine::new();
    let mut w = Writer::default();
    material(&mut w, 0, 2400.0);
    body(&mut w, 1, 0, 0, [0.0, start_y, 0.0], [1, 1, 1], 0);
    if levi {
        aero_set(&mut w, 1, &[(AERO_LEVI, 0, [0.5, 0.5, 0.5], [0.0, 1.0, 0.0], [0.0; 3], 10.0, 0.0)], &[], 0.0);
    } else {
        aero_set(&mut w, 1, &[(AERO_DRAG, 0, [0.5, 0.5, 0.5], [0.0; 3], [0.0; 3], 2.0, 0.0)], &[([0.5, 0.5, 0.5], units)], 0.0);
    }
    open_sky(&mut w, -3..=20);
    e.step(&w.buf).unwrap();
    let mut ys = Vec::new();
    for _ in 0..ticks {
        let mut w = Writer::default();
        let p = com(&e, 1);
        players(&mut w, &[(7, [p[0] + 3.0, p[1], p[2]], true)]);
        e.step(&w.buf).unwrap();
        ys.push(com(&e, 1)[1]);
    }
    ys
}

#[test]
fn pressure_curve_matches_reference() {
    assert!((air_pressure(63.0) - 1.0).abs() < 1e-4);
    assert!((air_pressure(263.0) - 0.449329).abs() < 1e-3);
    assert!(air_pressure(-100.0) == 1.5);
    assert!(air_pressure(400.0) == 0.0);
    assert!(air_pressure(150.0) < air_pressure(100.0));
}

#[test]
fn balloon_rises_to_pressure_equilibrium() {
    let heavy = air_run(63.0, 2.0, 60, false);
    assert!(heavy.last().unwrap() < &60.0, "{:?}", &heavy[..10]);
    let light = air_run(63.0, 3.0, 2400, false);
    let top = *light.last().unwrap();
    let eq = {
        let mut y = 63.0f32;
        while air_pressure(y) * 3.0 > 2.4 {
            y += 0.5;
        }
        y as f64
    };
    assert!(top > 80.0 && (top - eq).abs() < 25.0, "top {top} eq {eq}");
}

#[test]
fn levitite_hovers_without_climbing() {
    let ys = air_run(100.0, 0.0, 200, true);
    let last = *ys.last().unwrap();
    assert!((last - 100.5).abs() < 1.0, "{:?}", &ys[ys.len() - 5..]);
}

#[test]
fn wing_lifts_when_moving_forward() {
    let mut out = Vec::new();
    for wings in [false, true] {
        let mut e = Engine::new();
        let mut w = Writer::default();
        material(&mut w, 0, 600.0);
        body(&mut w, 1, 0, 0, [0.0, 100.0, 0.0], [3, 1, 3], 0);
        if wings {
            let mut els = Vec::new();
            for x in 0..3 {
                for z in 0..3 {
                    els.push((AERO_SURFACE, 0u8, [x as f32 + 0.5, 0.5, z as f32 + 0.5], [0.0, 1.0, 0.0], [0.0; 3], 0.475, 0.75));
                }
            }
            aero_set(&mut w, 1, &els, &[], 0.0);
        }
        open_sky(&mut w, 4..=8);
        e.step(&w.buf).unwrap();
        for _ in 0..20 {
            let mut w = Writer::default();
            let p = com(&e, 1);
            players(&mut w, &[(7, [p[0] + 3.0, p[1], p[2]], true)]);
            let b = &e.bodies[&1];
            let rb = &e.lanes[b.lane].bodies[b.handle];
            let vy = rb.linvel().y;
            w.u8(6);
            w.i32(1);
            for v in [0.0f32, vy, 20.0, 0.0, 0.0, 0.0] {
                w.f32(v);
            }
            e.step(&w.buf).unwrap();
        }
        out.push(com(&e, 1)[1]);
    }
    assert!(out[1] > out[0] + 1.0, "{out:?}");
}

#[test]
fn envelope_drifts_with_wind() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    material(&mut w, 0, 250.0);
    body(&mut w, 1, 0, 0, [0.0, 100.0, 0.0], [2, 2, 2], 0);
    let mut els = Vec::new();
    for x in 0..2 {
        for y in 0..2 {
            for z in 0..2 {
                els.push((AERO_DRAG, 0u8, [x as f32 + 0.5, y as f32 + 0.5, z as f32 + 0.5], [0.0; 3], [0.0; 3], 0.6, 0.0));
            }
        }
    }
    aero_set(&mut w, 1, &els, &[([1.0, 1.0, 1.0], 2.0 * 0.95 * 8.0 * 0.25 * 0.82)], 0.0);
    w.u8(26);
    for v in [6.0f32, 0.0, 0.0, 0.0] {
        w.f32(v);
    }
    open_sky(&mut w, 4..=8);
    e.step(&w.buf).unwrap();
    for _ in 0..200 {
        let mut w = Writer::default();
        let p = com(&e, 1);
        players(&mut w, &[(7, [p[0] + 3.0, p[1], p[2]], true)]);
        e.step(&w.buf).unwrap();
    }
    let b = &e.bodies[&1];
    let v = e.lanes[b.lane].bodies[b.handle].linvel();
    assert!(v.x > 3.0 && v.z.abs() < 1.5, "{v:?}");
}
