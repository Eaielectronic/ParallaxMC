#![cfg(unix)]
use std::ffi::{CString, c_char, c_int, c_void};
use std::path::PathBuf;

unsafe extern "C" {
    fn dlopen(file: *const c_char, mode: c_int) -> *mut c_void;
    fn dlsym(handle: *mut c_void, name: *const c_char) -> *mut c_void;
}

#[test]
fn opens_engine_and_reads_empty_world() {
    let path = PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("../../target/release/librphys.so");
    if !path.exists() {
        return;
    }
    let lib = parallaxmc::Library::open(&path).expect("open");
    let c = CString::new(path.to_string_lossy().as_bytes()).unwrap();
    let h = unsafe { dlopen(c.as_ptr(), 2) };
    let name = CString::new("rp_world_new").unwrap();
    let f = unsafe { dlsym(h, name.as_ptr()) };
    let new: unsafe extern "C" fn() -> *mut c_void = unsafe { std::mem::transmute(f) };
    let w = unsafe { new() };
    let mut world = unsafe { lib.world(w as i64) };
    assert_eq!(world.body_count(), 0);
    assert!(world.body_ids().is_empty());
    assert!(world.pose(42).is_none());
    assert!(!world.apply_impulse(42, [0.0, 1.0, 0.0], [0.0, 0.0, 0.0]));
    assert!(!world.terrain_solid(0.0, 0.0, 0.0));
}
