//! The land that a fight happens over: how high the ground is in every column, how low the roof, and where lava stands. It
//! repeats every 2048 blocks. A player moves through it the way the game moves one: up or down first, then along the longer
//! of x and z, then along the other.
use swarm_link::Vec3;
use swarm_pilot::air::Rng;

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum Land {
    /// Flat, with open sky.
    Flat,
    /// Flat, under a roof 88 blocks up. The world of the first real test.
    Roof,
    /// Hills and ridges up to 200 blocks over the valleys.
    Peaks,
    /// A high plain with narrow winding ravines, 80 blocks deep.
    Ravines,
    /// Lava, pillars, and a rough roof.
    Nether,
    /// Islands over nothing.
    Islands,
}
impl Land {
    pub const ALL: [Land; 6] = [Land::Flat, Land::Roof, Land::Peaks, Land::Ravines, Land::Nether, Land::Islands];
    pub fn name(self) -> &'static str { match self { Land::Flat => "flat", Land::Roof => "roof", Land::Peaks => "peaks", Land::Ravines => "ravines", Land::Nether => "nether", Land::Islands => "islands" } }
}

const N: usize = 2048;
/// Nothing above it.
pub const SKY: i16 = 4000;
/// Nothing below it.
const VOID: i16 = -60;

pub struct World { pub land: Land, ground: Vec<i16>, roof: Vec<i16>, pub lava: f64, pub low: f64, pub high: f64 }

/// Smooth noise from -1 to 1 that repeats after `N` blocks, with hills about `size` blocks wide.
fn noise(g: &mut Rng, size: usize) -> Vec<f32> {
    let n = N / size;
    let dots: Vec<f32> = (0..n * n).map(|_| g.range(-1., 1.) as f32).collect();
    let ease = |t: f32| t * t * (3. - 2. * t);
    let mut out = vec![0f32; N * N];
    for z in 0..N { for x in 0..N {
        let (cx, cz, fx, fz) = (x / size, z / size, ease((x % size) as f32 / size as f32), ease((z % size) as f32 / size as f32));
        let d = |a: usize, b: usize| dots[(b % n) * n + a % n];
        let (a, b) = (d(cx, cz) + (d(cx + 1, cz) - d(cx, cz)) * fx, d(cx, cz + 1) + (d(cx + 1, cz + 1) - d(cx, cz + 1)) * fx);
        out[z * N + x] = a + (b - a) * fz;
    } }
    out
}

impl World {
    pub fn new(land: Land, seed: u64) -> World {
        let g = &mut Rng::new(seed * 7 + 3);
        let flat = |h: i16| vec![h; N * N];
        let mix = |g: &mut Rng, parts: &[(usize, f32)]| { let mut s = vec![0f32; N * N]; for (size, k) in parts { for (o, v) in s.iter_mut().zip(noise(g, *size)) { *o += v * k; } } s };
        let (mut ground, mut roof, mut lava) = (flat(64), flat(SKY), -1e9);
        match land {
            Land::Flat => {}
            Land::Roof => { ground = flat(32); roof = flat(120); }
            Land::Peaks => {
                let (big, rough) = (mix(g, &[(256, 1.), (128, 0.5)]), mix(g, &[(32, 9.), (8, 3.)]));
                for i in 0..N * N { let ridge = 1. - (big[i] * 1.3).abs().min(1.); ground[i] = (64. + 200. * ridge * ridge + rough[i]).max(62.) as i16; }
            }
            Land::Ravines => {
                let (wind, rough) = (mix(g, &[(256, 1.), (64, 0.35)]), mix(g, &[(16, 4.)]));
                for i in 0..N * N { let k = ((wind[i].abs() - 0.055) / 0.03).clamp(0., 1.); ground[i] = (70. + 80. * k + rough[i]) as i16; }
            }
            Land::Nether => {
                let (floor, top, pillar) = (mix(g, &[(128, 34.), (32, 10.)]), mix(g, &[(64, 12.), (16, 5.)]), mix(g, &[(32, 1.)]));
                for i in 0..N * N { ground[i] = (30. + floor[i]).max(20.) as i16; roof[i] = (106. + top[i]) as i16; if pillar[i] > 0.62 { ground[i] = roof[i]; } }
                lava = 32.;
            }
            Land::Islands => {
                let (big, rough) = (mix(g, &[(256, 1.), (64, 0.4)]), mix(g, &[(16, 5.)]));
                for i in 0..N * N { ground[i] = if big[i] > 0.25 { (60. + 40. * (big[i] - 0.25) + rough[i]) as i16 } else { VOID }; }
            }
        }
        let (low, high) = match land { Land::Flat => (64., 64.), Land::Roof => (32., 32.), Land::Peaks => (62., 270.), Land::Ravines => (66., 155.), Land::Nether => (32., 74.), Land::Islands => (56., 105.) };
        World { land, ground, roof, lava, low, high }
    }

    /// Where the lowest and the highest places for a bot may be, as somebody would type them in for this land.
    pub fn span(&self) -> (f64, f64) {
        match self.land { Land::Flat => (72., 320.), Land::Roof => (32., 120.), Land::Peaks => (77., 310.), Land::Ravines => (81., 310.), Land::Nether => (36., 100.), Land::Islands => (70., 310.) }
    }
    pub fn open(&self) -> bool { !matches!(self.land, Land::Roof | Land::Nether) }

    fn at(x: i32, z: i32) -> usize { (z.rem_euclid(N as i32) as usize) * N + x.rem_euclid(N as i32) as usize }
    /// The top of the highest block in a column, or of the lava that stands on it.
    pub fn top(&self, x: f64, z: f64) -> f64 { (self.ground[Self::at(x.floor() as i32, z.floor() as i32)] as f64).max(self.lava) }
    pub fn under(&self, x: f64, z: f64) -> f64 { self.roof[Self::at(x.floor() as i32, z.floor() as i32)] as f64 }
    pub fn hot(&self, p: Vec3) -> bool { p[1] < self.lava || p[1] < VOID as f64 + 5. }

    /// Whether a gliding player with its feet here is in a block, or this close to one.
    fn solid(&self, p: Vec3, near: f64, liquid: bool) -> bool {
        let s = 0.3 + near;
        let (y0, y1) = (p[1] - near, p[1] + 0.6 + near);
        if liquid && y0 < self.lava { return true; }
        if y0 >= self.high + 20. && self.open() { return false; }
        for x in (p[0] - s).floor() as i32..=(p[0] + s).floor() as i32 { for z in (p[2] - s).floor() as i32..=(p[2] + s).floor() as i32 {
            let i = Self::at(x, z);
            if y0 < self.ground[i] as f64 - 1e-6 || y1 > self.roof[i] as f64 + 1e-6 { return true; }
        } }
        false
    }
    /// Along one axis, looked at every half block.
    fn swept(&self, p: Vec3, axis: usize, by: f64, near: f64, liquid: bool) -> bool {
        let n = (by.abs() / 0.5).ceil() as i32;
        (0..=n).any(|i| { let mut q = p; q[axis] += by * if n == 0 { 0. } else { i as f64 / n as f64 }; self.solid(q, near, liquid) })
    }
    /// Whether the movement of one tick touches something, or comes this close to it.
    pub fn touches(&self, p: Vec3, by: Vec3, near: f64) -> bool {
        if self.open() && p[1].min(p[1] + by[1]) > self.high + 24. { return false; }
        let (a, b) = if by[0].abs() < by[2].abs() { (2, 0) } else { (0, 2) };
        let mut q = p;
        for axis in [1, a, b] { if self.swept(q, axis, by[axis], near, true) { return true; } q[axis] += by[axis]; }
        false
    }
    /// Where a movement ends, and what is left of it.
    pub fn slide(&self, p: Vec3, by: Vec3) -> (Vec3, Vec3) {
        if !self.touches(p, by, 0.01) { return ([p[0] + by[0], p[1] + by[1], p[2] + by[2]], by); }
        let (a, b) = if by[0].abs() < by[2].abs() { (2, 0) } else { (0, 2) };
        let (mut q, mut left) = (p, by);
        for axis in [1, a, b] { if self.swept(q, axis, by[axis], 0., false) { left[axis] = 0.; } else { q[axis] += by[axis]; } }
        (q, left)
    }
}
