use std::fs::{File, OpenOptions};
use std::io::{BufWriter, Write};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{channel, Receiver, Sender};
use std::sync::Mutex;

static ON: AtomicBool = AtomicBool::new(false);
static OUT: Mutex<Option<Sender<String>>> = Mutex::new(None);

const FLAG: &str = "plugins/ParallaxMC/diag.on";
const FILE: &str = "plugins/ParallaxMC/traces/diag-native.log";

pub fn on() -> bool {
    ON.load(Ordering::Relaxed)
}

fn open() -> Option<Sender<String>> {
    std::fs::create_dir_all("plugins/ParallaxMC/traces").ok()?;
    let file = OpenOptions::new().create(true).append(true).open(FILE).ok()?;
    let (tx, rx) = channel();
    std::thread::Builder::new().name("rphys-diag".into()).spawn(move || write(file, rx)).ok()?;
    Some(tx)
}

fn write(file: File, lines: Receiver<String>) {
    let mut out = BufWriter::with_capacity(1 << 16, file);
    while let Ok(first) = lines.recv() {
        for l in std::iter::once(first).chain(lines.try_iter()) {
            if out.write_all(l.as_bytes()).and_then(|_| out.write_all(b"\n")).is_err() {
                return;
            }
        }
        if out.flush().is_err() {
            return;
        }
    }
}

pub fn poll(tick: u32) {
    if !tick.is_multiple_of(20) {
        return;
    }
    let want = std::path::Path::new(FLAG).exists();
    let mut out = OUT.lock().unwrap();
    if !want {
        *out = None;
    } else if out.is_none() {
        *out = open();
    }
    ON.store(out.is_some(), Ordering::Relaxed);
}

pub fn line(s: String) {
    let mut out = OUT.lock().unwrap();
    if out.as_ref().is_some_and(|tx| tx.send(s).is_err()) {
        *out = None;
    }
}
