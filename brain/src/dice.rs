//! Random numbers that come out the same for the same seed, everywhere.

#[derive(Clone, Debug)]
pub struct Dice(u64);

pub fn mix(mut z: u64) -> u64 {
    z = z.wrapping_add(0x9e37_79b9_7f4a_7c15);
    z = (z ^ (z >> 30)).wrapping_mul(0xbf58_476d_1ce4_e5b9);
    z = (z ^ (z >> 27)).wrapping_mul(0x94d0_49bb_1331_11eb);
    z ^ (z >> 31)
}

/// Dice that belong to a place, so that a world is the same whichever way somebody walks through it
pub fn at(seed: u64, salt: u64, x: i64, z: i64) -> Dice {
    Dice(mix(mix(mix(seed ^ mix(salt)) ^ x as u64) ^ (z as u64).rotate_left(32)))
}

impl Dice {
    pub fn new(seed: u64) -> Dice {
        Dice(mix(seed))
    }

    pub fn next(&mut self) -> u64 {
        self.0 = self.0.wrapping_add(0x9e37_79b9_7f4a_7c15);
        mix(self.0)
    }

    /// From 0 up to 1, without 1
    pub fn f(&mut self) -> f64 {
        (self.next() >> 11) as f64 / (1u64 << 53) as f64
    }

    pub fn between(&mut self, low: f64, high: f64) -> f64 {
        low + (high - low) * self.f()
    }

    /// From `low` to `high`, both possible
    pub fn whole(&mut self, low: i64, high: i64) -> i64 {
        low + (self.next() % (high - low + 1) as u64) as i64
    }

    pub fn chance(&mut self, p: f64) -> bool {
        self.f() < p
    }

    /// Whether something that happens `rate` times a second happens within `dt` seconds
    pub fn within(&mut self, rate: f64, dt: f64) -> bool {
        rate > 0.0 && self.f() < 1.0 - (-rate * dt).exp()
    }
}
