use super::*;

fn bac_motion(name: &str) -> Motion {
    let f: fn(u32) -> ([f32; 3], [f32; 3]) = match name {
        "monte" | "monte_marche" | "saute_monte" => |t| ([0.0, if t < 40 { 4.0 } else { 0.0 }, 0.0], [0.0; 3]),
        "descend" => |t| ([0.0, if t < 40 { -4.0 } else { 0.0 }, 0.0], [0.0; 3]),
        "tourne" | "tourne_marche" | "saute_tourne" => |t| ([0.0; 3], [0.0, if t < 60 { 1.2 } else { 0.0 }, 0.0]),
        "immobile" => |t| ([0.0, 0.0, if t < 60 { 4.0 } else if t < 120 { -4.0 } else { 0.0 }], [0.0; 3]),
        "monde_sprint" => |t| ([0.0, 0.0, if t < 60 { -4.0 } else { 0.0 }], [0.0; 3]),
        _ => |t| ([0.0, 0.0, if t < 60 { 4.0 } else { 0.0 }], [0.0; 3]),
    };
    Box::new(move |t| if t < BAC_START { ([0.0; 3], [0.0; 3]) } else { f(t - BAC_START) })
}

const BAC_START: u32 = 24;

fn bac_walk(name: &str) -> Option<[f64; 2]> {
    match name {
        "mur_arriere" | "monde_arriere" => Some([0.0, -1.0]),
        "monde_avant" | "monde_sprint" => Some([0.0, 1.0]),
        "monde_cote" => Some([1.0, 0.0]),
        "mur_avant" | "monte_marche" | "tourne_marche" => Some([0.0, 1.0]),
        "mur_cote" => Some([-1.0, 0.0]),
        _ => None,
    }
}

pub fn bac_case(name: &str, rot: Quat, lat: usize, burst: u32) -> (String, usize) {
    let mut setup = Setup::new(scene::tub(), rot);
    setup.motion = Some(bac_motion(name));
    setup.link = Link::server(lat);
    setup.link.burst = burst;
    setup.link.up_burst = burst;
    let mut sim = Sim::new(setup);
    sim.e.layer.cfg.slide = std::env::var("LEGO_SLIDE").map_or(true, |v| v != "0");
    sim.e.layer.cfg.hold = std::env::var("LEGO_HOLD").map_or(true, |v| v != "0");
    sim.run(30, &idle());
    sim.log.clear();
    let dir = bac_walk(name);
    let mut drift = 0.0f64;
    let mut jerk = 0.0f64;
    let mut last: Option<DVec3> = None;
    let mut step: Option<DVec3> = None;
    let mut slid = 0;
    let mut fell = 0;
    let mut out = 0;
    let mut tp = 0;
    let mut pen = 0;
    let mut inside = 0;
    let mut vmax = 0.0f64;
    let mut prev: Option<f64> = None;
    let mut rough = 0.0f64;
    for k in 0..160u32 {
        let world = name.starts_with("monde_");
        let input = match dir {
            Some(d) if k > 2 && k < 62 && world => {
                sim.client.yaw = 0.0;
                Input { forward: d[1], strafe: d[0], sprint: name == "monde_sprint", ..Default::default() }
            }
            Some(d) if k > 2 && k < 62 => {
                sim.client.yaw = sim.yaw_for(d);
                Input { forward: 1.0, ..Default::default() }
            }
            _ => Input { jump: if name == "saute_monte" { (5..45).contains(&k) } else { name.starts_with("saute") && (k == 20 || k == 45) }, ..Default::default() },
        };
        let st = sim.step(input);
        let l = st.local;
        if sim.client.friction_mod < 0.5 {
            slid += 1;
        }
        if let Some(a) = last {
            let m = DVec3::new(l.x - a.x, 0.0, l.z - a.z);
            if dir.is_none() || k > 70 {
                drift += m.length();
            }
            if let Some(b) = step {
                jerk = jerk.max((m - b).length());
            }
            step = Some(m);
        }
        last = Some(l);
        if std::env::var_os("LEGO_TRACE").is_some() {
            println!("t{:>3} local ({:.3},{:.3},{:.3}) v ({:+.3},{:+.3},{:+.3}) sol {} pén {:.2} dans {:.3} saut {:.3} | {}", k, l.x, l.y, l.z, st.vel.x, st.vel.y, st.vel.z, st.on_ground as u8, st.pen, st.overlap, st.jump, st.acts);
        }
        if l.y < 0.7 {
            fell += 1;
        }
        if l.x < -0.1 || l.x > 5.1 || l.z < -0.1 || l.z > 6.1 || l.y > 2.5 {
            out += 1;
        }
        if st.jump > 0.2 {
            tp += 1;
        }
        if st.pen >= 0.1 {
            pen += 1;
        }
        if st.overlap > 0.05 {
            inside += 1;
        }
        if let Some(p) = prev {
            let dy = l.y - p;
            rough += dy.abs();
            vmax = vmax.max(dy.abs());
        }
        prev = Some(l.y);
    }
    let bad = fell + out + tp + pen;
    (format!("chute {fell} dehors {out} téléport {tp} pénétration {pen} dans-boîte {inside} | y: saut max {:.3} cumul {:.2} | glisse {:.3} à-coup {:.3} glisse-on {slid}", vmax, rough, drift, jerk), bad)
}

#[test]
fn robot_bac() {
    let only = std::env::var("LEGO_ONLY").unwrap_or_default();
    let names = ["immobile", "monte", "descend", "mur_arriere", "mur_avant", "mur_cote", "monte_marche", "tourne", "tourne_marche", "monde_arriere", "monde_avant", "monde_cote", "monde_sprint", "saute", "saute_tourne", "saute_monte"];
    let mut total = 0;
    for (rn, rot) in [("droit", Quat::IDENTITY), ("lacet 23", Quat::from_rotation_y(deg(22.7))), ("lacet 40", Quat::from_rotation_y(deg(-40.3))), ("lacet 55", Quat::from_xyzw(0.0, -0.4632441, 0.0, 0.8862308))] {
        for lat in [1usize, 2] {
            for burst in [0u32, 5] {
                for n in names {
                    let tag = format!("{n} · {rn} · ping {} · groupés {}", lat * 100, if burst > 0 { "oui" } else { "non" });
                    if !only.is_empty() && !tag.contains(&only) {
                        continue;
                    }
                    let (line, bad) = bac_case(n, rot, lat, burst);
                    total += bad;
                    println!("{tag:<44} {line}");
                }
            }
        }
    }
    println!("total des défauts : {total}");
}

#[test]
fn robot_bac_penche() {
    let only = std::env::var("LEGO_ONLY").unwrap_or_default();
    let mut total = 0;
    for (rn, rot) in [("penche 15", Quat::from_rotation_x(deg(15.0))), ("penche 32", Quat::from_rotation_z(deg(32.0))), ("penche 32 lacet 40", Quat::from_rotation_y(deg(40.0)) * Quat::from_rotation_x(deg(32.0)))] {
        for lat in [1usize, 2] {
            for n in ["immobile", "tourne", "tourne_marche", "mur_avant", "monte"] {
                let tag = format!("{n} · {rn} · ping {}", lat * 100);
                if !only.is_empty() && !tag.contains(&only) {
                    continue;
                }
                let (line, bad) = bac_case(n, rot, lat, 5);
                total += bad;
                println!("{tag:<40} {line}");
            }
        }
    }
    println!("total penché : {total}");
}
