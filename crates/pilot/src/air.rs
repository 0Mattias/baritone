//! The elytra step and the random numbers, as the design's simulator had them.
use swarm_link::Vec3;

#[derive(Clone, Debug)]
pub struct Rng(u64);
impl Rng {
    pub fn new(seed: u64) -> Self { let mut g = Rng(seed.wrapping_mul(0x9E3779B97F4A7C15) | 1); for _ in 0..5 { g.next(); } g }
    fn next(&mut self) -> u64 { let mut x = self.0; x ^= x << 13; x ^= x >> 7; x ^= x << 17; self.0 = x; x.wrapping_mul(0x2545F4914F6CDD1D) }
    pub fn unit(&mut self) -> f64 { (self.next() >> 11) as f64 / (1u64 << 53) as f64 }
    pub fn range(&mut self, a: f64, b: f64) -> f64 { a + (b - a) * self.unit() }
    pub fn below(&mut self, n: u64) -> u64 { self.next() % n }
}

/// One tick of gliding, looking along `l`.
pub fn glide(m: Vec3, l: Vec3) -> Vec3 {
    let [mut x, mut y, mut z] = m;
    let hl = Some((l[0] * l[0] + l[2] * l[2]).sqrt()).filter(|h| *h >= 1e-6).unwrap_or(0.);
    let flat = (x * x + z * z).sqrt();
    let c2 = 1. - l[1] * l[1];
    y += -0.08 + c2 * 0.06;
    if y < 0. && hl > 0. { let s = y * -0.1 * c2; y += s; x += l[0] * s / hl; z += l[2] * s / hl; }
    if l[1] > 0. && hl > 0. { let s = flat * l[1] * 0.04; y += s * 3.2; x -= l[0] * s / hl; z -= l[2] * s / hl; }
    if hl > 0. { x += (l[0] / hl * flat - x) * 0.1; z += (l[2] / hl * flat - z) * 0.1; }
    [x * 0.99, y * 0.98, z * 0.99]
}

/// What a firework does on top of `glide`, for a player that is `top` times as fast as others.
pub fn boost(v: Vec3, look: Vec3, top: f64) -> Vec3 { std::array::from_fn(|i| v[i] + (look[i] * 0.1 * top + (look[i] * 1.5 * top - v[i]) * 0.5)) }
