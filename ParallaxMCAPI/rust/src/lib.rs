use std::ffi::{CString, c_char, c_void};
#[cfg(unix)]
use std::ffi::c_int;
use std::path::Path;

pub const API_VERSION: u32 = 1;

#[repr(C)]
#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct Pose {
    pub x: f64,
    pub y: f64,
    pub z: f64,
    pub qx: f32,
    pub qy: f32,
    pub qz: f32,
    pub qw: f32,
}

#[repr(C)]
#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct Velocity {
    pub lx: f32,
    pub ly: f32,
    pub lz: f32,
    pub ax: f32,
    pub ay: f32,
    pub az: f32,
}

#[derive(Debug)]
pub enum Error {
    Load(String),
    Symbol(&'static str),
    Version(u32),
}

#[cfg(unix)]
unsafe extern "C" {
    fn dlopen(file: *const c_char, mode: c_int) -> *mut c_void;
    fn dlsym(handle: *mut c_void, name: *const c_char) -> *mut c_void;
    fn dlerror() -> *const c_char;
}

#[cfg(unix)]
const RTLD_NOW: c_int = 2;

#[cfg(windows)]
#[link(name = "kernel32")]
unsafe extern "system" {
    fn LoadLibraryW(file: *const u16) -> *mut c_void;
    fn GetProcAddress(module: *mut c_void, name: *const c_char) -> *mut c_void;
    fn GetLastError() -> u32;
}

#[cfg(unix)]
unsafe fn find(h: *mut c_void, name: *const c_char) -> *mut c_void {
    unsafe { dlsym(h, name) }
}

#[cfg(windows)]
unsafe fn find(h: *mut c_void, name: *const c_char) -> *mut c_void {
    unsafe { GetProcAddress(h, name) }
}

#[cfg(unix)]
fn load(path: &Path) -> Result<*mut c_void, Error> {
    let c = CString::new(path.to_string_lossy().as_bytes()).map_err(|e| Error::Load(e.to_string()))?;
    let h = unsafe { dlopen(c.as_ptr(), RTLD_NOW) };
    if h.is_null() {
        let msg = unsafe { dlerror() };
        let text = if msg.is_null() { String::from("dlopen failed") } else { unsafe { std::ffi::CStr::from_ptr(msg) }.to_string_lossy().into_owned() };
        return Err(Error::Load(text));
    }
    Ok(h)
}

#[cfg(windows)]
fn load(path: &Path) -> Result<*mut c_void, Error> {
    use std::os::windows::ffi::OsStrExt;
    let wide: Vec<u16> = path.as_os_str().encode_wide().chain(std::iter::once(0)).collect();
    let h = unsafe { LoadLibraryW(wide.as_ptr()) };
    if h.is_null() {
        return Err(Error::Load(format!("LoadLibraryW failed, error {}", unsafe { GetLastError() })));
    }
    Ok(h)
}

type Version = unsafe extern "C" fn() -> u32;
type Count = unsafe extern "C" fn(*const c_void) -> u32;
type Ids = unsafe extern "C" fn(*const c_void, *mut i32, u32) -> u32;
type GetPose = unsafe extern "C" fn(*const c_void, i32, *mut Pose) -> bool;
type GetVelocity = unsafe extern "C" fn(*const c_void, i32, *mut Velocity) -> bool;
type GetMass = unsafe extern "C" fn(*const c_void, i32) -> f32;
type Impulse = unsafe extern "C" fn(*mut c_void, i32, f32, f32, f32, f64, f64, f64) -> bool;
type Force = unsafe extern "C" fn(*mut c_void, i32, f32, f32, f32, f32, f32, f32) -> bool;
type Solid = unsafe extern "C" fn(*const c_void, f64, f64, f64) -> bool;

pub struct Library {
    count: Count,
    ids: Ids,
    pose: GetPose,
    velocity: GetVelocity,
    mass: GetMass,
    impulse: Impulse,
    force: Force,
    solid: Solid,
}

unsafe fn sym<T: Copy>(h: *mut c_void, name: &'static str) -> Result<T, Error> {
    let c = CString::new(name).expect("symbol name");
    let p = unsafe { find(h, c.as_ptr()) };
    if p.is_null() {
        return Err(Error::Symbol(name));
    }
    Ok(unsafe { std::mem::transmute_copy::<*mut c_void, T>(&p) })
}

impl Library {
    pub fn open(path: &Path) -> Result<Library, Error> {
        let h = load(path)?;
        unsafe {
            let version: Version = sym(h, "pmc_api_version")?;
            let v = version();
            if v != API_VERSION {
                return Err(Error::Version(v));
            }
            Ok(Library {
                count: sym(h, "pmc_body_count")?,
                ids: sym(h, "pmc_body_ids")?,
                pose: sym(h, "pmc_body_pose")?,
                velocity: sym(h, "pmc_body_velocity")?,
                mass: sym(h, "pmc_body_mass")?,
                impulse: sym(h, "pmc_body_apply_impulse")?,
                force: sym(h, "pmc_body_set_force")?,
                solid: sym(h, "pmc_terrain_solid")?,
            })
        }
    }

    pub unsafe fn world(&self, address: i64) -> World<'_> {
        World { lib: self, ptr: address as usize as *mut c_void }
    }
}

pub struct World<'a> {
    lib: &'a Library,
    ptr: *mut c_void,
}

impl World<'_> {
    pub fn body_count(&self) -> u32 {
        unsafe { (self.lib.count)(self.ptr) }
    }

    pub fn body_ids(&self) -> Vec<i32> {
        let n = self.body_count();
        let mut v = vec![0i32; n as usize];
        let got = unsafe { (self.lib.ids)(self.ptr, v.as_mut_ptr(), n) };
        v.truncate(got as usize);
        v
    }

    pub fn pose(&self, id: i32) -> Option<Pose> {
        let mut p = Pose::default();
        unsafe { (self.lib.pose)(self.ptr, id, &mut p) }.then_some(p)
    }

    pub fn velocity(&self, id: i32) -> Option<Velocity> {
        let mut v = Velocity::default();
        unsafe { (self.lib.velocity)(self.ptr, id, &mut v) }.then_some(v)
    }

    pub fn mass(&self, id: i32) -> f32 {
        unsafe { (self.lib.mass)(self.ptr, id) }
    }

    pub fn apply_impulse(&mut self, id: i32, impulse: [f32; 3], at: [f64; 3]) -> bool {
        unsafe { (self.lib.impulse)(self.ptr, id, impulse[0], impulse[1], impulse[2], at[0], at[1], at[2]) }
    }

    pub fn set_force(&mut self, id: i32, force: [f32; 3], torque: [f32; 3]) -> bool {
        unsafe { (self.lib.force)(self.ptr, id, force[0], force[1], force[2], torque[0], torque[1], torque[2]) }
    }

    pub fn terrain_solid(&self, x: f64, y: f64, z: f64) -> bool {
        unsafe { (self.lib.solid)(self.ptr, x, y, z) }
    }
}
