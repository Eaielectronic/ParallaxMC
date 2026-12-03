use std::fs::{File, OpenOptions};
use std::io::{BufWriter, Write};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Mutex;

static ON: AtomicBool = AtomicBool::new(false);
static OUT: Mutex<Option<BufWriter<File>>> = Mutex::new(None);

const FLAG: &str = "plugins/ParallaxMC/diag.on";
const FILE: &str = "plugins/ParallaxMC/traces/diag-native.log";

pub fn on() -> bool {
    ON.load(Ordering::Relaxed)
}

pub fn poll(tick: u32) {
    if !tick.is_multiple_of(20) {
        return;
    }
    let want = std::path::Path::new(FLAG).exists();
    let mut out = OUT.lock().unwrap();
    if want && out.is_none() {
        let _ = std::fs::create_dir_all("plugins/ParallaxMC/traces");
        if let Ok(f) = OpenOptions::new().create(true).append(true).open(FILE) {
            *out = Some(BufWriter::with_capacity(1 << 16, f));
        }
    }
    if !want
        && let Some(mut w) = out.take() {
            let _ = w.flush();
        }
    ON.store(out.is_some(), Ordering::Relaxed);
}

pub fn line(s: String) {
    if let Some(w) = OUT.lock().unwrap().as_mut() {
        let _ = w.write_all(s.as_bytes());
        let _ = w.write_all(b"\n");
    }
}

pub fn flush() {
    if let Some(w) = OUT.lock().unwrap().as_mut() {
        let _ = w.flush();
    }
}
