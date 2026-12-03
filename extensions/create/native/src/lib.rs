pub mod kinetic;
pub mod vec;

use std::panic::{AssertUnwindSafe, catch_unwind};

pub const ABI: u32 = 1;

pub struct Writer {
    pub buf: Vec<u8>,
}

impl Writer {
    pub fn begin(&mut self, kind: u8) -> usize {
        let s = self.buf.len();
        self.buf.push(kind);
        self.buf.extend_from_slice(&[0, 0]);
        s
    }

    pub fn end(&mut self, start: usize) {
        let len = (self.buf.len() - start) as u16;
        self.buf[start + 1..start + 3].copy_from_slice(&len.to_le_bytes());
    }

    pub fn u8(&mut self, v: u8) {
        self.buf.push(v);
    }

    pub fn u16(&mut self, v: u16) {
        self.buf.extend_from_slice(&v.to_le_bytes());
    }

    pub fn i32(&mut self, v: i32) {
        self.buf.extend_from_slice(&v.to_le_bytes());
    }

    pub fn f32(&mut self, v: f32) {
        self.buf.extend_from_slice(&v.to_le_bytes());
    }
}

struct Reader<'a> {
    b: &'a [u8],
    p: usize,
}

impl<'a> Reader<'a> {
    fn take<const N: usize>(&mut self) -> Result<[u8; N], String> {
        if self.p + N > self.b.len() {
            return Err("commande tronquée".into());
        }
        let mut a = [0u8; N];
        a.copy_from_slice(&self.b[self.p..self.p + N]);
        self.p += N;
        Ok(a)
    }

    fn u8(&mut self) -> Result<u8, String> {
        Ok(self.take::<1>()?[0])
    }

    fn i32(&mut self) -> Result<i32, String> {
        Ok(i32::from_le_bytes(self.take::<4>()?))
    }

    fn f32(&mut self) -> Result<f32, String> {
        Ok(f32::from_le_bytes(self.take::<4>()?))
    }
}

pub struct State {
    pub kinetics: kinetic::Kinetics,
    pub out: Writer,
}

impl State {
    fn apply(&mut self, cmds: &[u8]) -> Result<(), String> {
        let mut r = Reader { b: cmds, p: 0 };
        while r.p < cmds.len() {
            match r.u8()? {
                30 => {
                    let id = r.i32()?;
                    let kind = r.u8()?;
                    let pos = vec::IVec3::new(r.i32()?, r.i32()?, r.i32()?);
                    let axis = r.u8()?;
                    let facing = r.u8()?;
                    let source = r.f32()?;
                    let cap = r.f32()?;
                    let impact = r.f32()?;
                    self.kinetics.set(kinetic::Kinetics::node(id, kind, pos, axis, facing, source, cap, impact));
                }
                31 => {
                    let id = r.i32()?;
                    self.kinetics.remove(id);
                }
                32 => {
                    let id = r.i32()?;
                    let source = r.f32()?;
                    let cap = r.f32()?;
                    self.kinetics.set_gen(id, source, cap);
                }
                33 => {
                    let id = r.i32()?;
                    let impact = r.f32()?;
                    self.kinetics.set_impact(id, impact);
                }
                k => return Err(format!("commande inconnue {k}")),
            }
        }
        Ok(())
    }

    fn step(&mut self, cmds: &[u8]) -> Result<(), String> {
        self.out.buf.clear();
        self.apply(cmds)?;
        self.kinetics.solve();
        self.kinetics.emit(&mut self.out);
        Ok(())
    }
}

#[unsafe(no_mangle)]
pub extern "C" fn pmc_create_abi() -> u32 {
    ABI
}

#[unsafe(no_mangle)]
pub extern "C" fn pmc_create_new() -> *mut State {
    Box::into_raw(Box::new(State { kinetics: kinetic::Kinetics::default(), out: Writer { buf: Vec::with_capacity(4096) } }))
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn pmc_create_free(s: *mut State) {
    if !s.is_null() {
        drop(unsafe { Box::from_raw(s) });
    }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn pmc_create_step(s: *mut State, cmd: *const u8, len: usize) -> i64 {
    if s.is_null() {
        return -1;
    }
    let s = unsafe { &mut *s };
    let cmds: &[u8] = if len == 0 || cmd.is_null() { &[] } else { unsafe { std::slice::from_raw_parts(cmd, len) } };
    match catch_unwind(AssertUnwindSafe(|| s.step(cmds))) {
        Ok(Ok(())) => s.out.buf.len() as i64,
        Ok(Err(m)) => {
            s.out.buf.clear();
            s.out.buf.extend_from_slice(m.as_bytes());
            -(s.out.buf.len() as i64) - 1
        }
        Err(_) => {
            s.out.buf.clear();
            s.out.buf.extend_from_slice(b"panic");
            -6
        }
    }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn pmc_create_out(s: *const State) -> *const u8 {
    if s.is_null() {
        return std::ptr::null();
    }
    unsafe { (*s).out.buf.as_ptr() }
}
