use std::cell::RefCell;
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::sync::Once;

use crate::layer::Layer;
use crate::world::{ABI, Engine};

thread_local! {
    static WHERE: RefCell<String> = const { RefCell::new(String::new()) };
}

static HOOK: Once = Once::new();

fn install_hook() {
    HOOK.call_once(|| {
        let prev = std::panic::take_hook();
        std::panic::set_hook(Box::new(move |info| {
            let at = info.location().map(|l| format!("{}:{}", l.file(), l.line())).unwrap_or_default();
            WHERE.with(|w| *w.borrow_mut() = at);
            if std::env::var_os("RPHYS_PANIC_PRINT").is_some() {
                prev(info);
            }
        }));
    });
}

pub fn abi() -> u32 {
    ABI
}

pub fn world_new<L: Layer>() -> *mut Engine<L> {
    install_hook();
    Box::into_raw(Box::new(Engine::<L>::new()))
}

pub unsafe fn world_free<L: Layer>(e: *mut Engine<L>) {
    if !e.is_null() {
        drop(unsafe { Box::from_raw(e) });
    }
}

pub unsafe fn step<L: Layer>(e: *mut Engine<L>, cmd: *const u8, len: usize) -> i64 {
    if e.is_null() {
        return -1;
    }
    let e = unsafe { &mut *e };
    let cmds: &[u8] = if len == 0 || cmd.is_null() { &[] } else { unsafe { std::slice::from_raw_parts(cmd, len) } };
    let result = catch_unwind(AssertUnwindSafe(|| e.step(cmds)));
    let msg = match result {
        Ok(Ok(())) => return e.out.buf.len() as i64,
        Ok(Err(m)) => m,
        Err(p) => {
            let at = WHERE.with(|w| std::mem::take(&mut *w.borrow_mut()));
            let text = if let Some(s) = p.downcast_ref::<&str>() {
                s.to_string()
            } else if let Some(s) = p.downcast_ref::<String>() {
                s.clone()
            } else {
                String::new()
            };
            format!("panic: {text} ({at}) étape {}{}", e.stage, e.joint_diag())
        }
    };
    e.out.buf.clear();
    e.out.buf.extend_from_slice(msg.as_bytes());
    -(e.out.buf.len() as i64) - 1
}

pub unsafe fn out<L: Layer>(e: *const Engine<L>) -> *const u8 {
    if e.is_null() {
        return std::ptr::null();
    }
    unsafe { (*e).world.out.buf.as_ptr() }
}

#[macro_export]
macro_rules! export {
    ($layer:ty) => {
        #[unsafe(no_mangle)]
        pub extern "C" fn rp_abi() -> u32 {
            $crate::ffi::abi()
        }

        #[unsafe(no_mangle)]
        pub extern "C" fn rp_world_new() -> *mut $crate::Engine<$layer> {
            $crate::ffi::world_new::<$layer>()
        }

        #[unsafe(no_mangle)]
        pub unsafe extern "C" fn rp_world_free(e: *mut $crate::Engine<$layer>) {
            unsafe { $crate::ffi::world_free(e) }
        }

        #[unsafe(no_mangle)]
        pub unsafe extern "C" fn rp_step(e: *mut $crate::Engine<$layer>, cmd: *const u8, len: usize) -> i64 {
            unsafe { $crate::ffi::step(e, cmd, len) }
        }

        #[unsafe(no_mangle)]
        pub unsafe extern "C" fn rp_out(e: *const $crate::Engine<$layer>) -> *const u8 {
            unsafe { $crate::ffi::out(e) }
        }
    };
}
