pub struct Reader<'a> {
    b: &'a [u8],
    p: usize,
}

macro_rules! rd {
    ($name:ident, $t:ty, $n:expr) => {
        #[inline]
        pub fn $name(&mut self) -> Result<$t, String> {
            let a: [u8; $n] = self.take()?;
            Ok(<$t>::from_le_bytes(a))
        }
    };
}

impl<'a> Reader<'a> {
    pub fn new(b: &'a [u8]) -> Self {
        Self { b, p: 0 }
    }

    pub fn left(&self) -> usize {
        self.b.len() - self.p
    }

    #[inline]
    fn take<const N: usize>(&mut self) -> Result<[u8; N], String> {
        if self.p + N > self.b.len() {
            return Err(format!("commande tronquée à l'octet {}", self.p));
        }
        let mut a = [0u8; N];
        a.copy_from_slice(&self.b[self.p..self.p + N]);
        self.p += N;
        Ok(a)
    }

    pub fn bytes(&mut self, n: usize) -> Result<&'a [u8], String> {
        if self.p + n > self.b.len() {
            return Err(format!("bloc tronqué à l'octet {}", self.p));
        }
        let s = &self.b[self.p..self.p + n];
        self.p += n;
        Ok(s)
    }

    rd!(u8, u8, 1);
    rd!(u16, u16, 2);
    rd!(u32, u32, 4);
    rd!(i16, i16, 2);
    rd!(i32, i32, 4);
    rd!(f32, f32, 4);
    rd!(f64, f64, 8);
}

#[derive(Default)]
pub struct Writer {
    pub buf: Vec<u8>,
}

impl Writer {
    pub fn clear(&mut self) {
        self.buf.clear();
    }

    #[inline]
    pub fn begin(&mut self, kind: u8) -> usize {
        let s = self.buf.len();
        self.buf.push(kind);
        self.buf.extend_from_slice(&[0, 0]);
        s
    }

    #[inline]
    pub fn end(&mut self, start: usize) {
        let len = (self.buf.len() - start) as u16;
        self.buf[start + 1..start + 3].copy_from_slice(&len.to_le_bytes());
    }

    #[inline]
    pub fn u8(&mut self, v: u8) {
        self.buf.push(v);
    }
    #[inline]
    pub fn u16(&mut self, v: u16) {
        self.buf.extend_from_slice(&v.to_le_bytes());
    }
    #[inline]
    pub fn u32(&mut self, v: u32) {
        self.buf.extend_from_slice(&v.to_le_bytes());
    }
    #[inline]
    pub fn i16(&mut self, v: i16) {
        self.buf.extend_from_slice(&v.to_le_bytes());
    }
    #[inline]
    pub fn i32(&mut self, v: i32) {
        self.buf.extend_from_slice(&v.to_le_bytes());
    }
    #[inline]
    pub fn f32(&mut self, v: f32) {
        self.buf.extend_from_slice(&v.to_le_bytes());
    }
    #[inline]
    pub fn f64(&mut self, v: f64) {
        self.buf.extend_from_slice(&v.to_le_bytes());
    }
}
