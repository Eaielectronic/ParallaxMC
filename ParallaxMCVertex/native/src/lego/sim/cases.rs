use rapier3d::glamx::{DVec3, Quat};

use super::harness::{Setup, Sim};
use super::mc::Input;
use super::scene::Scene;

#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Kind {
    Solid,
    Ghost,
    Effect,
}

pub struct Case {
    pub id: &'static str,
    pub kind: Kind,
    pub parts: Vec<[u8; 6]>,
    pub second: bool,
}

fn c(id: &'static str, parts: &[[u8; 6]]) -> Case {
    Case { id, kind: Kind::Solid, parts: parts.to_vec(), second: false }
}

fn pair(id: &'static str, parts: &[[u8; 6]]) -> Case {
    Case { id, kind: Kind::Solid, parts: parts.to_vec(), second: true }
}

fn ghost(id: &'static str) -> Case {
    Case { id, kind: Kind::Ghost, parts: Vec::new(), second: false }
}

fn effect(id: &'static str, parts: &[[u8; 6]]) -> Case {
    Case { id, kind: Kind::Effect, parts: parts.to_vec(), second: false }
}

const FULL: [u8; 6] = [0, 0, 0, 16, 16, 16];

pub fn all() -> Vec<Case> {
    vec![
        c("dalle_basse", &[[0, 0, 0, 16, 8, 16]]),
        c("dalle_haute", &[[0, 8, 0, 16, 16, 16]]),
        c("dalle_double", &[FULL]),
        c("escalier_droit", &[[0, 0, 0, 16, 8, 16], [0, 8, 8, 16, 16, 16]]),
        c("escalier_renverse", &[[0, 8, 0, 16, 16, 16], [0, 0, 8, 16, 8, 16]]),
        c("escalier_angle_interieur", &[[0, 0, 0, 16, 8, 16], [0, 8, 8, 16, 16, 16], [0, 8, 0, 8, 16, 8]]),
        c("escalier_angle_exterieur", &[[0, 0, 0, 16, 8, 16], [0, 8, 8, 8, 16, 16]]),
        pair("porte_bois_fermee", &[[0, 0, 0, 16, 16, 3]]),
        pair("porte_bois_ouverte", &[[0, 0, 0, 3, 16, 16]]),
        pair("porte_moitie_superieure", &[[0, 0, 0, 16, 16, 3]]),
        c("trappe_basse_fermee", &[[0, 0, 0, 16, 3, 16]]),
        c("trappe_haute_fermee", &[[0, 13, 0, 16, 16, 16]]),
        c("trappe_ouverte", &[[0, 0, 0, 16, 16, 3]]),
        c("portail_cloture_ferme", &[[0, 0, 6, 16, 24, 10]]),
        ghost("portail_cloture_ouvert"),
        c("cloture", &[[6, 0, 6, 10, 24, 10], [0, 0, 6, 16, 24, 10]]),
        c("muret", &[[4, 0, 4, 12, 24, 12], [0, 0, 5, 16, 24, 11]]),
        c("vitre_et_barreaux", &[[7, 0, 7, 9, 16, 9], [0, 0, 7, 16, 16, 9]]),
        pair("lit", &[[0, 0, 0, 16, 9, 16]]),
        c("tapis", &[[0, 0, 0, 16, 1, 16]]),
        c("couches_de_neige", &[[0, 0, 0, 16, 6, 16]]),
        c("sable_des_ames", &[[0, 0, 0, 16, 14, 16]]),
        c("boue", &[[0, 0, 0, 16, 14, 16]]),
        c("terre_labouree", &[[0, 0, 0, 16, 15, 16]]),
        c("chemin_de_terre", &[[0, 0, 0, 16, 15, 16]]),
        c("coffre", &[[1, 0, 1, 15, 14, 15]]),
        c("table_enchantement", &[[0, 0, 0, 16, 12, 16]]),
        c("enclume", &[[2, 0, 2, 14, 4, 14], [3, 4, 4, 13, 5, 12], [4, 5, 6, 12, 10, 10], [0, 10, 3, 16, 16, 13]]),
        c("chaudron", &[[0, 0, 0, 16, 4, 16], [0, 4, 0, 2, 16, 16], [14, 4, 0, 16, 16, 16], [2, 4, 0, 14, 16, 2], [2, 4, 14, 14, 16, 16]]),
        c("entonnoir", &[[0, 10, 0, 16, 11, 16], [0, 11, 0, 2, 16, 16], [14, 11, 0, 16, 16, 16], [2, 11, 0, 14, 16, 2], [2, 11, 14, 14, 16, 16], [4, 4, 4, 12, 10, 12], [6, 0, 6, 10, 4, 10]]),
        c("lutrin", &[[0, 0, 0, 16, 2, 16], [4, 2, 4, 12, 14, 12]]),
        c("tailleur_de_pierre", &[[0, 0, 0, 16, 9, 16]]),
        c("meule", &[[2, 0, 6, 4, 7, 10], [12, 0, 6, 14, 7, 10], [4, 4, 2, 12, 16, 14]]),
        c("support_alchimie", &[[0, 0, 0, 16, 2, 16], [7, 0, 7, 9, 14, 9]]),
        c("daylight_detector", &[[0, 0, 0, 16, 6, 16]]),
        ghost("plaque_de_pression"),
        ghost("bouton"),
        ghost("torche"),
        ghost("levier"),
        ghost("fil_redstone"),
        ghost("rails"),
        effect("echelle", &[[0, 0, 13, 16, 16, 16]]),
        ghost("lianes"),
        effect("echafaudage", &[[0, 14, 0, 16, 16, 16], [0, 0, 0, 2, 16, 2], [14, 0, 0, 16, 16, 2], [0, 0, 14, 2, 16, 16], [14, 0, 14, 16, 16, 16]]),
        effect("toile", &[]),
        effect("neige_poudreuse", &[]),
        effect("miel", &[[1, 0, 1, 15, 15, 15]]),
        effect("bloc_de_slime", &[FULL]),
        c("cactus", &[[1, 0, 1, 15, 16, 15]]),
        c("feu_de_camp", &[[0, 0, 0, 16, 7, 16]]),
        c("lanterne", &[[5, 0, 5, 11, 7, 11], [6, 7, 6, 10, 9, 10]]),
        c("chaine", &[[6, 0, 6, 10, 16, 10]]),
        c("tige_de_fin", &[[6, 0, 6, 10, 16, 10]]),
        c("paratonnerre", &[[6, 0, 6, 10, 16, 10]]),
        c("bougies", &[[6, 0, 6, 10, 6, 10]]),
        c("oursin", &[[6, 0, 6, 10, 6, 10]]),
        c("pot_de_fleurs", &[[5, 0, 5, 11, 6, 11]]),
        c("pot_decore", &[[1, 0, 1, 15, 16, 15]]),
        c("stalactite", &[[5, 0, 5, 11, 16, 11]]),
        c("bourgeon_amethyste", &[[3, 0, 3, 13, 7, 13]]),
        c("bambou", &[[6, 0, 6, 10, 16, 10]]),
        c("boite_shulker", &[FULL]),
        c("conduit", &[[5, 5, 5, 11, 11, 11]]),
        c("cloche", &[[4, 4, 4, 12, 13, 12], [5, 13, 5, 11, 14, 11], [0, 13, 7, 16, 15, 9]]),
        c("tete_squelette", &[[4, 0, 4, 12, 8, 12]]),
        c("tete_piston", &[[0, 0, 12, 16, 16, 16], [6, 6, 0, 10, 10, 12]]),
        effect("glace", &[FULL]),
        ghost("eau_et_lave"),
        c("barriere", &[FULL]),
        ghost("bloc_lumiere"),
        c("capteur_sculk", &[[0, 0, 0, 16, 8, 16]]),
        c("bibliotheque_ciselee", &[FULL]),
        c("grille_cuivre", &[FULL]),
        c("crafter", &[FULL]),
        c("noyau_lourd", &[[4, 0, 4, 12, 8, 12]]),
        c("coffre_voute", &[FULL]),
        c("spawner_epreuve", &[FULL]),
        c("gateau", &[[1, 0, 1, 15, 8, 15]]),
        c("cadre_portail_fin", &[[0, 0, 0, 16, 13, 16], [4, 13, 4, 12, 16, 12]]),
        c("nenuphar", &[[1, 0, 1, 15, 2, 15]]),
        c("oeuf_de_tortue", &[[3, 0, 3, 12, 7, 12]]),
        c("oeuf_du_dragon", &[[1, 0, 1, 15, 16, 15]]),
        effect("buisson_de_baies", &[]),
    ]
}

fn stage(case: &Case, spawn: [f64; 3], walk: [f64; 2]) -> Scene {
    let mut s = Scene { name: case.id, spawn, walk, steps: 30, ..Default::default() };
    for x in 0..9 {
        for z in 0..9 {
            s.voxels.push((rapier3d::glamx::IVec3::new(x, 0, z), 0));
        }
    }
    if !case.parts.is_empty() {
        s.shape(4, 1, 4, 100, &case.parts);
        if case.second {
            s.shape(4, 1, 5, 100, &case.parts);
        }
    }
    s
}

fn play(scene: Scene, rot: Quat, oracle: bool, ticks: u32, forward: bool) -> (DVec3, usize, f64) {
    let mut setup = Setup::new(scene.clone(), rot);
    setup.oracle = oracle;
    let mut sim = Sim::new(setup);
    let dir = scene.walk;
    let mut forced = 0;
    let mut pen = 0.0f64;
    for t in 0..ticks + 10 {
        let yaw = sim.yaw_for(dir);
        sim.client.yaw = yaw;
        let go = forward && t >= 10;
        let s = sim.step(Input { forward: if go { 1.0 } else { 0.0 }, ..Default::default() });
        if t >= 10 {
            forced += s.forced as usize;
            pen = pen.max(s.pen);
        }
    }
    (sim.local(), forced, pen)
}

pub struct Verdict {
    pub id: &'static str,
    pub ok: bool,
    pub detail: String,
}

fn over(parts: &[[u8; 6]], x0: f64, x1: f64, z0: f64, z1: f64, y_max: f64) -> f64 {
    let mut top = 0.0f64;
    for p in parts {
        let lo = [p[0] as f64 / 16.0, p[1] as f64 / 16.0, p[2] as f64 / 16.0];
        let hi = [p[3] as f64 / 16.0, p[4] as f64 / 16.0, p[5] as f64 / 16.0];
        if hi[0] > x0 && lo[0] < x1 && hi[2] > z0 && lo[2] < z1 && lo[1] < y_max {
            top = top.max(hi[1]);
        }
    }
    top
}

pub fn judge(case: &Case) -> Verdict {
    if case.kind == Kind::Ghost {
        return Verdict { id: case.id, ok: true, detail: "sans collision : aucune boîte, le joueur traverse".into() };
    }
    let rots = [("droit", Quat::IDENTITY), ("lacet 45", Quat::from_rotation_y(45f32.to_radians())), ("roulis 10", Quat::from_rotation_z(10f32.to_radians()))];
    let depth = if case.second { 2.0 } else { 1.0 };
    let mut level = 0.0f64;
    let mut blocks = false;
    let mut zs: f64 = -0.3;
    while zs < depth + 0.3 {
        let lo_z = zs.max(0.0) - 0.3;
        let hi_z = zs + 0.3;
        let mut step = level;
        for p in case.parts.iter() {
            let (x0, y0, z0, x1, y1, z1) = (p[0] as f64 / 16.0, p[1] as f64 / 16.0, p[2] as f64 / 16.0, p[3] as f64 / 16.0, p[4] as f64 / 16.0, p[5] as f64 / 16.0);
            if x1 <= 0.2 || x0 >= 0.8 || z1 <= lo_z || z0 >= hi_z {
                continue;
            }
            if y1 <= level + 1e-6 || y0 >= level + 1.8 {
                continue;
            }
            if y1 - level <= 0.6 + 1e-6 && y0 <= level + 0.6 {
                step = step.max(y1);
            } else {
                blocks = true;
            }
        }
        if blocks {
            break;
        }
        level = step;
        zs += 1.0 / 16.0;
    }
    let stop = 4.0 + zs - 1.0 / 16.0;
    let feet = over(&case.parts, 0.2, 0.8, 0.2, 0.8, 1.8);
    let mut notes = Vec::new();
    let mut ok = true;
    let tilt = |rn: &str| if rn == "roulis 10" { 0.25 } else { 0.15 };
    for (rn, rot) in rots {
        let walk = stage(case, [4.5, 1.0005, 1.5], [0.0, 1.0]);
        let (a, fa, pa) = play(walk, rot, false, 40, true);
        let end = 4.0 + if case.second { 2.0 } else { 1.0 };
        let expected = if case.parts.is_empty() { a.z > end + 0.5 } else if blocks { a.z < stop + 0.1 + tilt(rn) && a.z > stop - 0.3 - tilt(rn) } else { a.z > end + 0.3 };
        let (o, _, _) = play(stage(case, [4.5, 1.0005, 1.5], [0.0, 1.0]), rot, true, 40, true);
        let walk_ok = expected || (a - o).length() < 0.25;
        let (c2, fc, pc, stand_ok, want) = if feet > 0.0 {
            let stand = stage(case, [4.5, 1.0 + feet + 0.0005, 4.5], [0.0, 1.0]);
            let (c2, fc, pc) = play(stand, rot, false, 20, false);
            let want = 1.0 + feet;
            (c2, fc, pc, (c2.y - want).abs() < tilt(rn) + 0.02, want)
        } else {
            (DVec3::new(0.0, 1.0, 0.0), 0, 0.0, true, 1.0)
        };
        let good = walk_ok && stand_ok && fa + fc == 0 && pa.max(pc) < 0.1;
        ok &= good;
        notes.push(format!(
            "{rn}: {} (z {:.2}, exact {:.2}) · debout {:+.3}{}{}",
            if blocks { "arrête" } else { "passe" },
            a.z,
            o.z,
            c2.y - want,
            if fa + fc > 0 { " · accroupi forcé" } else { "" },
            if pa.max(pc) >= 0.1 { format!(" · pénètre {:.2}", pa.max(pc)) } else { String::new() }
        ));
    }
    let mut detail = notes.join(" | ");
    if case.kind == Kind::Effect {
        detail = format!("forme {} ; effet de mouvement (glisse, rebond, échelle, ralentissement) non reproductible par des boîtes de shulker", if ok { "fidèle" } else { "imparfaite" });
        ok = false;
    }
    Verdict { id: case.id, ok, detail }
}
