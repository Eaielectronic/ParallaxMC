use super::*;

#[test]
fn falls_and_rests_on_floor() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    material(&mut w, 1, 2400.0);
    body(&mut w, 1, 0, 0, [0.0, 6.0, 0.0], [2, 2, 2], 1);
    let p = run(&mut e, 120, w, 0, Some([40.0, 0.0, 0.0]));
    assert!((p[1] - 1.0).abs() < 0.06, "y={}", p[1]);
}

#[test]
fn wood_floats_stone_sinks() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    material(&mut w, 1, 600.0);
    body(&mut w, 1, 0, 1, [0.0, 18.0, 0.0], [3, 1, 3], 1);
    let p = run(&mut e, 400, w, 16, Some([30.0, 16.0, 0.0]));
    assert!(p[1] > 15.4 && p[1] < 16.4, "bois y={}", p[1]);
    let mut e = Engine::new();
    let mut w = Writer::default();
    material(&mut w, 1, 2400.0);
    body(&mut w, 1, 0, 1, [0.0, 18.0, 0.0], [2, 2, 2], 1);
    let p = run(&mut e, 400, w, 16, Some([30.0, 16.0, 0.0]));
    assert!(p[1] < 1.2, "pierre y={}", p[1]);
}

fn floor_under(e: &Engine, pid: i32, x: f64, z: f64, near: f64) -> Option<f64> {
    let mut best: Option<f64> = None;
    for (pos, size) in e.layer.players[&pid].boxes.sent() {
        let h = *size as f64 * 0.5;
        if (pos.x - x).abs() < h + 0.3 && (pos.z - z).abs() < h + 0.3 {
            let top = pos.y + *size as f64;
            if top <= near + 0.6 && best.is_none_or(|b| top > b) {
                best = Some(top);
            }
        }
    }
    best
}

fn ride_y(e: &Engine, pid: i32) -> (f64, f64) {
    for r in records(&e.out.buf) {
        if r.kind == OUT_RIDE {
            let mut rd = Reader::new(&r.data);
            if rd.i32().unwrap() == pid {
                rd.f64().unwrap();
                let sy = rd.f64().unwrap();
                rd.f64().unwrap();
                rd.f64().unwrap();
                let py = rd.f64().unwrap();
                return (sy, py);
            }
        }
    }
    (0.0, 0.0)
}

fn kinematic_platform(e: &mut Engine, lin: [f32; 3], ang: [f32; 3]) {
    let mut w = Writer::default();
    body(&mut w, 1, 1, 0, [-2.0, 10.0, -2.0], [5, 1, 5], 0);
    w.u8(6);
    w.i32(1);
    for v in lin.iter().chain(ang.iter()) {
        w.f32(*v);
    }
    players(&mut w, &[(7, [0.5, 11.0, 0.5], true)]);
    e.step(&w.buf).unwrap();
}

#[test]
fn carries_translation() {
    let mut e = Engine::new();
    kinematic_platform(&mut e, [2.0, 0.0, 0.0], [0.0; 3]);
    let mut w = Writer::default();
    players(&mut w, &[(7, [0.6, 11.0, 0.5], true)]);
    e.step(&w.buf).unwrap();
    let (b, d, dyaw, _) = carry(&e, 7).expect("porté");
    assert_eq!(b, 1);
    assert!((d[0] - 0.1).abs() < 1e-3 && d[1].abs() < 1e-3 && d[2].abs() < 1e-3, "{d:?}");
    assert!(dyaw.abs() < 1e-3);
}

#[test]
fn carries_rotation_and_jump() {
    let mut e = Engine::new();
    kinematic_platform(&mut e, [0.0; 3], [0.0, 1.0, 0.0]);
    let mut w = Writer::default();
    players(&mut w, &[(7, [2.0, 11.0, 0.5], true)]);
    e.step(&w.buf).unwrap();
    let (_, d, dyaw, _) = carry(&e, 7).expect("porté");
    let r = ((2.0f64 - 0.5).powi(2)).sqrt();
    let len = (d[0] * d[0] + d[2] * d[2]).sqrt();
    assert!((len - r * 0.05).abs() < 5e-3, "len={len}");
    assert!((dyaw + 2.8648).abs() < 0.05, "dyaw={dyaw}");
    let mut w = Writer::default();
    w.u8(11);
    w.u16(1);
    w.i32(7);
    w.f64(2.0);
    w.f64(12.2);
    w.f64(0.5);
    w.u8(0);
    w.u8(0);
    e.step(&w.buf).unwrap();
    let (_, _, _, flags) = carry(&e, 7).expect("porté en saut");
    assert!(flags & 1 != 0);
}

#[test]
fn slots_near_player() {
    let mut e = Engine::new();
    kinematic_platform(&mut e, [0.0; 3], [0.0; 3]);
    let mut tops = Vec::new();
    for i in 0..12 {
        let foot = 11.0 - 0.003 * (i % 4) as f64;
        let x = 0.5 + 0.07 * i as f64;
        let mut w = Writer::default();
        players(&mut w, &[(7, [x, foot, 0.5], true)]);
        e.step(&w.buf).unwrap();
        let top = floor_under(&e, 7, x, 0.5, foot).expect("sol sous le joueur");
        assert!((top - 11.0).abs() < 2e-3, "haut {top} pied {foot}");
        tops.push(top);
    }
    let lo = tops.iter().cloned().fold(f64::MAX, f64::min);
    let hi = tops.iter().cloned().fold(f64::MIN, f64::max);
    assert!(hi - lo < 0.0125, "haut instable {lo}..{hi}");
}

#[test]
fn bench_twenty_hulls() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    material(&mut w, 1, 700.0);
    for i in 0..20 {
        body(&mut w, 100 + i, 0, 1, [(i % 5) as f64 * 12.0, 20.0 + (i / 5) as f64 * 6.0, (i / 5) as f64 * 12.0], [8, 3, 8], 1);
    }
    let mut cmd = w;
    let mut total = 0u64;
    let mut worst = 0u32;
    for t in 0..400 {
        players(&mut cmd, &[(7, [24.0, 16.0, 18.0], false)]);
        e.step(&cmd.buf).unwrap();
        cmd = Writer::default();
        answer(&e, &mut cmd, 16);
        if t >= 20 {
            total += e.last_step_us as u64;
            worst = worst.max(e.last_step_us);
        }
    }
    eprintln!("BENCH 20 coques 8x3x8 sur l'eau : moyenne {} us, pire {} us", total / 380, worst);
}


fn push_of(e: &Engine, pid: i32) -> Option<([f64; 3], u8)> {
    for r in records(&e.out.buf) {
        if r.kind == OUT_PUSH {
            let mut rd = Reader::new(&r.data);
            if rd.i32().unwrap() == pid {
                let p = [rd.f64().unwrap(), rd.f64().unwrap(), rd.f64().unwrap()];
                for _ in 0..3 {
                    rd.f32().unwrap();
                }
                return Some((p, rd.u8().unwrap()));
            }
        }
    }
    None
}

#[test]
fn wall_pushes_player() {
    let mut e = Engine::new();
    wall(&mut e, 0.0, 4.0);
    let mut got = None;
    for _ in 0..30 {
        let mut w = Writer::default();
        players(&mut w, &[(7, [3.0, 0.0, 0.5], true)]);
        e.step(&w.buf).unwrap();
        if let Some(p) = push_of(&e, 7) {
            got = Some(p);
            break;
        }
    }
    let (p, crush) = got.expect("poussé");
    assert!(p[0] > 0.04 && crush == 0, "{p:?} crush={crush}");
}

fn rest_then_player_at(x: f64, ticks: usize) -> (usize, Vec<[f64; 3]>) {
    let mut e = Engine::new();
    wall(&mut e, 0.0, 0.0);
    for _ in 0..20 {
        let mut w = Writer::default();
        players(&mut w, &[(7, [8.0, 0.0, 0.5], true)]);
        e.step(&w.buf).unwrap();
    }
    let mut pushes = 0;
    let mut placed: Vec<[f64; 3]> = Vec::new();
    for _ in 0..ticks {
        let mut w = Writer::default();
        players(&mut w, &[(7, placed.last().copied().unwrap_or([x, 0.0, 0.5]), true)]);
        e.step(&w.buf).unwrap();
        pushes += push_of(&e, 7).is_some() as usize;
        for r in records(&e.out.buf).iter().filter(|r| r.kind == OUT_SETBACK) {
            let mut rd = Reader::new(&r.data);
            assert_eq!(rd.i32().unwrap(), 7);
            placed.push([rd.f64().unwrap(), rd.f64().unwrap(), rd.f64().unwrap()]);
        }
    }
    (pushes, placed)
}

#[test]
fn mur_au_repos_laisse_le_joueur_au_contact() {
    let (pushes, placed) = rest_then_player_at(1.25, 30);
    assert!(pushes == 0 && placed.is_empty(), "{pushes} {placed:?}");
}

#[test]
fn mur_au_repos_sort_une_seule_fois_le_joueur_enfonce() {
    let (pushes, placed) = rest_then_player_at(0.6, 30);
    assert_eq!(pushes, 0, "une structure immobile ne pousse pas");
    assert_eq!(placed.len(), 1, "remis en place une seule fois : {placed:?}");
    assert!(placed[0][0] >= 1.3 || placed[0][0] <= -0.3 || placed[0][1] >= 3.9, "toujours dans le mur : {placed:?}");
}

fn floor(w: &mut Writer, class: u8, under: u8) {
    for (x, z) in [(-1, -1), (-1, 0), (0, -1), (0, 0)] {
        w.u8(9);
        w.i32(x);
        w.i32(-1);
        w.i32(z);
        w.u8(1);
        let mut cls = vec![under; 4096];
        for i in 0..256 {
            cls[parallaxmc_engine::terrain::index(i % 16, 15, i / 16)] = class;
        }
        w.buf.extend_from_slice(&cls);
    }
}

fn dropped_on_player(class: u8, under: u8, top: f64) {
    let mut placed = 0;
    for k in 0..200 {
        let turn = |n: i32| ((k * n + n) % 101) as f32 / 50.0 - 1.0;
        let mut e = Engine::new();
        let mut w = Writer::default();
        floor(&mut w, class, under);
        material(&mut w, 1, 1000.0);
        e.step(&w.buf).unwrap();
        let mut at = [0.5, top, 0.5];
        for tick in 0..50 {
            let mut w = Writer::default();
            players(&mut w, &[(7, at, true)]);
            if tick == 22 {
                body(&mut w, 1, 1, 0, [-1.0 + turn(37) as f64, top + 2.2, -1.0 + turn(43) as f64], [3, 3, 3], 1);
                w.u8(6);
                w.i32(1);
                for v in [20.0 * turn(3), -14.0 + 10.0 * turn(11), 20.0 * turn(13), 12.0 * turn(17), 12.0 * turn(29), 12.0 * turn(31)] {
                    w.f32(v);
                }
            }
            e.step(&w.buf).unwrap();
            for r in records(&e.out.buf).iter().filter(|r| r.kind == OUT_SETBACK) {
                let mut rd = Reader::new(&r.data);
                rd.i32().unwrap();
                at = [rd.f64().unwrap(), rd.f64().unwrap(), rd.f64().unwrap()];
                placed += 1;
                assert!(at[1] >= top - 1e-7, "enfoncé dans le sol : essai {k} tick {tick} {at:?}");
            }
        }
    }
    assert!(placed > 0, "aucune remise en place, le test ne prouve rien");
}

#[test]
fn remise_en_place_jamais_dans_le_sol() {
    dropped_on_player(parallaxmc_engine::terrain::SOLID, parallaxmc_engine::terrain::SOLID, 0.0);
}

#[test]
fn remise_en_place_jamais_dans_une_dalle() {
    dropped_on_player(parallaxmc_engine::terrain::SLAB_LOW, parallaxmc_engine::terrain::SOLID, -0.5);
}

#[test]
fn remise_en_place_jamais_de_l_autre_cote_d_un_sol_mince() {
    let mut placed = 0;
    for k in 0..800 {
        let turn = |n: i32| ((k * n + n) % 101) as f64 / 50.0 - 1.0;
        let mut e = Engine::new();
        let mut w = Writer::default();
        floor(&mut w, parallaxmc_engine::terrain::SOLID, parallaxmc_engine::terrain::AIR);
        material(&mut w, 1, 1000.0);
        body(&mut w, 1, 0, 0, [1.0, 0.0, -1.0], [3, 5, 3], 1);
        e.step(&w.buf).unwrap();
        for tick in 0..28 {
            let mut w = Writer::default();
            players(&mut w, &[(7, [0.5, 0.0, 0.5], true)]);
            if tick == 24 {
                w.u8(5);
                w.i32(1);
                for v in [0.5 + 4.0 * turn(37), 1.0 + 5.0 * turn(41), 0.5 + 4.0 * turn(43)] {
                    w.f64(v);
                }
                for v in [turn(17), turn(29), turn(31), turn(47) + 0.01] {
                    w.f32(v as f32);
                }
            }
            e.step(&w.buf).unwrap();
            for r in records(&e.out.buf).iter().filter(|r| r.kind == OUT_SETBACK) {
                let mut rd = Reader::new(&r.data);
                rd.i32().unwrap();
                let at = [rd.f64().unwrap(), rd.f64().unwrap(), rd.f64().unwrap()];
                placed += 1;
                assert!(at[1] >= -1e-7, "passé sous le sol : essai {k} tick {tick} {at:?}");
            }
        }
    }
    assert!(placed > 0, "aucune remise en place, le test ne prouve rien");
}

#[test]
fn fin_du_mode_pont_le_plancher_qui_monte_ne_pousse_pas_dans_le_trou() {
    let mut cells = Vec::new();
    for x in 0..5i16 {
        for z in 0..5i16 {
            for y in 0..2i16 {
                if (x, z) != (1, 2) {
                    cells.push([x, y, z]);
                }
            }
        }
    }
    let mut e = Engine::new();
    let mut w = Writer::default();
    body_cells_of(&mut w, 1, 1, 0, [0.0, 10.0, 0.0], &cells);
    w.u8(6);
    w.i32(1);
    for v in [0.0, 13.0, 0.0, 0.0, 0.0, 0.0] {
        w.f32(v);
    }
    players(&mut w, &[(7, [2.35, 12.0, 2.5], true)]);
    e.step(&w.buf).unwrap();
    let mut foot = 12.0;
    for seated in (0..30).map(|k| k < 29) {
        let mut w = Writer::default();
        if seated {
            foot = com(&e, 1)[1] + 1.0;
        }
        players(&mut w, &[(7, [2.35, foot, 2.5], seated)]);
        if seated {
            *w.buf.last_mut().unwrap() = crate::PF_SEATED | crate::PF_NO_CARRY;
        }
        w.u8(6);
        w.i32(1);
        for v in [0.0, 13.0, 0.0, 0.0, 0.0, 0.0] {
            w.f32(v);
        }
        e.step(&w.buf).unwrap();
    }
    let side = push_of(&e, 7).map_or(0.0, |(by, crush)| by[0].abs() + by[2].abs() + crush as f64);
    assert!(side < 0.05, "poussé de côté ou écrasé : {side}");
    let (body, d, _, flags) = carry(&e, 7).expect("porté par le plancher");
    assert!(body == 1 && flags & 1 == 0 && d[1] > 0.5, "lâché par le plancher : {body} {d:?} {flags}");
}

fn crushed_out(roof: bool) -> [f64; 3] {
    let mut e = Engine::new();
    wall(&mut e, 0.0, 4.0);
    let mut w = Writer::default();
    w.u8(9);
    w.i32(0);
    w.i32(0);
    w.i32(0);
    w.u8(1);
    let mut cls = vec![0u8; 4096];
    for z in 0..16 {
        for y in 0..3 {
            cls[parallaxmc_engine::terrain::index(3, y, z)] = parallaxmc_engine::terrain::SOLID;
        }
        for x in (0..16).filter(|_| roof) {
            cls[parallaxmc_engine::terrain::index(x, 4, z)] = parallaxmc_engine::terrain::SOLID;
        }
    }
    w.buf.extend_from_slice(&cls);
    e.step(&w.buf).unwrap();
    for _ in 0..40 {
        let mut w = Writer::default();
        players(&mut w, &[(7, [2.6, 0.0, 0.5], true)]);
        e.step(&w.buf).unwrap();
        if let Some((p, 1)) = push_of(&e, 7) {
            return p;
        }
    }
    panic!("jamais écrasé");
}

#[test]
fn crushed_against_terrain() {
    let p = crushed_out(false);
    assert!(p[1] > 0.5, "éjection vers le haut {p:?}");
}

#[test]
fn ecrase_jamais_pousse_a_travers_le_plafond() {
    let p = crushed_out(true);
    assert!(p[1] <= 4.0 - 1.8 + 1e-3, "poussé à travers le plafond {p:?}");
}

#[test]
fn support_box_below_feet_when_rising() {
    let mut e = Engine::new();
    kinematic_platform(&mut e, [0.0, 2.0, 0.0], [0.0; 3]);
    let mut foot = 11.0f64;
    let mut vy = -0.0784f64;
    for i in 0..10 {
        let mut w = Writer::default();
        players(&mut w, &[(7, [0.5, foot, 0.5], i == 0 || vy <= 0.0)]);
        e.step(&w.buf).unwrap();
        let (sy, py) = ride_y(&e, 7);
        foot += sy;
        vy += py;
        let top = floor_under(&e, 7, 0.5, 0.5, foot + vy).expect("sol sous le joueur");
        foot += vy;
        if foot < top {
            foot = top;
            vy = 0.0;
        }
        vy = (vy - 0.08) * 0.98;
        if i > 2 {
            assert!(foot >= top - 0.003 && foot < top + 0.2, "haut {top} pied {foot}");
        }
    }
}

#[test]
fn frozen_body_stays_asleep_when_player_returns() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    material(&mut w, 1, 2400.0);
    body(&mut w, 1, 0, 0, [0.0, 3.0, 0.0], [2, 2, 2], 1);
    let rest = run(&mut e, 200, w, 0, Some([10.0, 0.0, 0.0]));
    let b = &e.bodies[&1];
    assert!(e.lanes[b.lane].bodies[b.handle].is_sleeping(), "doit dormir");
    let mut cmd = Writer::default();
    for _ in 0..600 {
        players(&mut cmd, &[(7, [500.0, 0.0, 0.0], true)]);
        e.step(&cmd.buf).unwrap();
        cmd = Writer::default();
        answer(&e, &mut cmd, 0);
    }
    let mut moved = false;
    for _ in 0..60 {
        players(&mut cmd, &[(7, [10.0, 0.0, 0.0], true)]);
        e.step(&cmd.buf).unwrap();
        cmd = Writer::default();
        answer(&e, &mut cmd, 0);
        if let Some((p, st)) = pose(&e, 1)
            && ((p[1] - rest[1]).abs() > 1e-3 || st == STATE_AWAKE) {
                moved = true;
            }
    }
    assert!(!moved, "le cube s'est réveillé ou a bougé au retour du joueur");
}

#[test]
fn sleeping_body_keeps_its_terrain() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    material(&mut w, 1, 2400.0);
    body(&mut w, 1, 0, 0, [0.0, 3.0, 0.0], [2, 2, 2], 1);
    let rest = run(&mut e, 200, w, 0, Some([1.0, 2.0, 1.0]));
    let b = &e.bodies[&1];
    assert!(e.lanes[b.lane].bodies[b.handle].is_sleeping(), "doit dormir");
    let mut cmd = Writer::default();
    let mut bad = Vec::new();
    for t in 0..1500 {
        players(&mut cmd, &[(7, [1.0, 2.0, 1.0], true)]);
        e.step(&cmd.buf).unwrap();
        cmd = Writer::default();
        answer(&e, &mut cmd, 0);
        if let Some((p, st)) = pose(&e, 1)
            && ((p[1] - rest[1]).abs() > 1e-3 || st == STATE_AWAKE || st == STATE_WAITING) {
                bad.push(format!("t{} y{:.4} état{}", t, p[1], st));
            }
    }
    assert!(bad.is_empty(), "le corps endormi a perdu son terrain : {:?}", &bad[..bad.len().min(6)]);
}

#[test]
fn ramp_boxes_unique() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    w.u8(3);
    w.i32(1);
    w.u8(2);
    w.u8(0);
    w.f64(0.0);
    w.f64(0.0);
    w.f64(0.0);
    let q = rapier3d::glamx::Quat::from_rotation_x(-0.5236);
    w.f32(q.x);
    w.f32(q.y);
    w.f32(q.z);
    w.f32(q.w);
    w.u32(48);
    for z in 0..12 {
        for x in 0..4 {
            w.i16(x);
            w.i16(0);
            w.i16(z);
            w.u16(0);
        }
    }
    e.step(&w.buf).unwrap();
    let mut seen = std::collections::HashMap::new();
    for _ in 0..3 {
        let mut w = Writer::default();
        players(&mut w, &[(7, [2.0, 3.5, 5.5], true)]);
        e.step(&w.buf).unwrap();
        for r in records(&e.out.buf) {
            if r.kind == OUT_BOX {
                let mut rd = Reader::new(&r.data);
                rd.i32().unwrap();
                let slot = rd.u16().unwrap();
                let on = rd.u8().unwrap();
                let p = (rd.f64().unwrap(), rd.f64().unwrap(), rd.f64().unwrap());
                if on == 1 {
                    seen.insert(slot, ((p.0 * 1000.0) as i64, (p.1 * 1000.0) as i64, (p.2 * 1000.0) as i64));
                } else {
                    seen.remove(&slot);
                }
            }
        }
    }
    let mut pos: Vec<_> = seen.values().cloned().collect();
    let n = pos.len();
    pos.sort();
    pos.dedup();
    assert!(n > 5, "{n}");
    assert_eq!(pos.len(), n, "doublons");
}

#[test]
fn support_box_on_kinematic_platform() {
    let mut e = Engine::new();
    let mut w = Writer::default();
    body(&mut w, 1, 1, 0, [0.0, 0.0, 0.0], [5, 1, 5], 0);
    w.u8(6);
    w.i32(1);
    for v in [2.0f32, 0.0, 0.0, 0.0, 0.0, 0.0] {
        w.f32(v);
    }
    e.step(&w.buf).unwrap();
    let mut found = None;
    for i in 0..4 {
        let x = 2.5 + 0.1 * i as f64;
        let mut w = Writer::default();
        players(&mut w, &[(7, [x, 1.1, 2.5], false)]);
        e.step(&w.buf).unwrap();
        found = floor_under(&e, 7, x, 2.5, 1.1).or(found);
    }
    let top = found.expect("sol sous le joueur");
    assert!((top - 1.0).abs() < 0.01, "{top}");
}
