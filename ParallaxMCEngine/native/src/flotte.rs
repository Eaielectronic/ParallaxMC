use crate::proto::Writer;
use crate::tests::{material, Engine};

fn water(e: &Engine, w: &mut Writer) {
    for (kind, data) in crate::tests::records(&e.out.buf) {
        if kind == crate::world::OUT_SECTION_REQ {
            let mut rd = crate::proto::Reader::new(&data);
            let (x, y, z) = (rd.i32().unwrap(), rd.i32().unwrap(), rd.i32().unwrap());
            w.u8(9);
            w.i32(x);
            w.i32(y);
            w.i32(z);
            w.u8(0);
            w.u8(if y < 0 { crate::terrain::WATER } else { crate::terrain::AIR });
        }
    }
}

fn pose(e: &Engine, id: i32) -> Option<(f64, f64, f64)> {
    for (kind, data) in crate::tests::records(&e.out.buf) {
        if kind == crate::world::OUT_BODY_POSE {
            let mut rd = crate::proto::Reader::new(&data);
            if rd.i32().unwrap() == id {
                return Some((rd.f64().unwrap(), rd.f64().unwrap(), rd.f64().unwrap()));
            }
        }
    }
    None
}

fn drop_blocks(n: i32) -> Vec<Vec<f64>> {
    let mut e = Engine::new();
    let mut w = Writer::default();
    material(&mut w, 1, 600.0);
    for i in 0..n {
        w.u8(3);
        w.i32(100 + i);
        w.u8(0);
        w.u8(1);
        for v in [2.0 + (i % 10) as f64 * 1.3, 1.0 + (i / 10) as f64 * 0.7, 2.0 + (i / 3) as f64 * 0.4] {
            w.f64(v);
        }
        for v in [0.0f32, 0.0, 0.0, 1.0] {
            w.f32(v);
        }
        w.u32(1);
        for _ in 0..3 {
            w.i16(0);
        }
        w.u16(1);
    }
    let mut ys = vec![Vec::new(); n as usize];
    for _ in 0..600 {
        w.u8(11);
        w.u16(1);
        w.i32(7);
        for v in [8.0f64, 5.0, 8.0] {
            w.f64(v);
        }
        w.u8(1);
        w.u8(0);
        e.step(&w.buf).unwrap();
        w = Writer::default();
        water(&e, &mut w);
        for i in 0..n {
            if let Some(p) = pose(&e, 100 + i) {
                ys[i as usize].push(p.1);
            }
        }
    }
    ys
}

#[test]
fn bois_sur_l_eau_se_calme() {
    let ys = drop_blocks(1);
    let y = &ys[0];
    assert!(y.len() < 200, "le bloc ne s'endort pas : {} poses", y.len());
    let fin = *y.last().unwrap();
    eprintln!("poses {} hauteur finale {:.4}", y.len(), fin);
    assert!((fin + 0.1).abs() < 0.03);
}

#[test]
fn soixante_blocs_de_bois_s_endorment() {
    let ys = drop_blocks(60);
    let awake = ys.iter().filter(|y| y.len() > 300).count();
    eprintln!("éveillés après 300 ticks : {}", awake);
    assert_eq!(awake, 0);
}
