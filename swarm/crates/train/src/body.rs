//! One player in the air: the game's glide, fireworks that burn as long as the game's do, walls, falls and health.
use crate::world::World;
use swarm_link::Vec3;
use swarm_pilot::{air::{Rng, boost, glide}, geo::*};

#[derive(Clone, Debug)]
pub struct Body {
    pub p: Vec3, pub v: Vec3, pub look: Vec3, pub hp: f64, pub up: bool,
    /// Ticks that the firework still burns, and until the next one can be lit.
    pub burn: i32, pub wait: i32, pub lag: i32,
    pub rockets: i32, pub fallen: f64, slow: i32, pub walls: u32, pub why: &'static str,
}
impl Body {
    pub fn new(p: Vec3, v: Vec3, g: &mut Rng) -> Body { Body { p, v, look: unit(v), hp: 20., up: true, burn: g.below(20) as i32, wait: 0, lag: 0, rockets: 256, fallen: 0., slow: 0, walls: 0, why: "" } }

    /// `ping` is how many ticks a firework takes to begin, there and back.
    pub fn tick(&mut self, w: &World, look: Vec3, fire: bool, ping: i32, g: &mut Rng) {
        if !self.up { return; }
        self.look = unit(look);
        if self.lag > 0 { self.lag -= 1; if self.lag == 0 { self.burn = 20 + g.below(6) as i32 + g.below(7) as i32; } }
        if fire && self.burn <= 0 && self.lag == 0 && self.wait <= 0 && self.rockets > 0 { self.rockets -= 1; self.wait = 10; self.lag = 1 + ping; }
        self.wait -= 1;
        self.v = glide(self.v, self.look);
        if self.burn > 0 { self.burn -= 1; self.v = boost(self.v, self.look, 1.); }
        let before = self.v;
        let (p, left) = w.slide(self.p, before);
        // The game counts how far a glide falls while it sinks faster than half a block a tick.
        let down = left[1] == 0. && before[1] < 0.;
        if down { let hurt = (self.fallen - 3.).ceil(); if hurt > 0. { self.hurt(hurt, "fell"); } self.fallen = 0.; }
        else if before[1] > -0.5 { self.fallen = self.fallen.min(1.); } else { self.fallen -= before[1]; }
        let lost = before[0].hypot(before[2]) - left[0].hypot(left[2]);
        if lost > 1e-9 { self.walls += 1; self.hurt((lost * 10. - 3.).max(0.), "hit a wall"); }
        (self.p, self.v) = (p, left);
        self.slow = if -before[1] < 0.4 { self.slow + 1 } else { 0 };
        if w.hot(self.p) { self.hurt(20., "burnt"); }
        // On the ground it takes off again, at the cost of all its speed.
        if down { self.v = [self.v[0] * 0.3, 0.6, self.v[2] * 0.3]; }
    }
    pub fn hurt(&mut self, by: f64, why: &'static str) { self.hp -= by; if self.hp <= 0. && self.up { self.up = false; self.why = why; } }
}

const AHEAD: usize = 10;

/// Baritone's way round walls (SwarmAir): the wanted look if it stays clear for ten ticks, else the nearest one that does.
pub fn avoid(w: &World, p: Vec3, v: Vec3, want: Vec3, boosted: bool, near: f64) -> Vec3 {
    let clear = |look: Vec3, longest: usize| {
        let stuck = w.touches(p, [0.; 3], near);
        let (mut q, mut m, mut n) = (p, v, 0);
        for i in 0..AHEAD {
            if n + AHEAD - i <= longest && longest > 0 { return n; }
            m = glide(m, look); if boosted { m = boost(m, look, 1.); }
            if !w.touches(q, m, near) { n += 1; } else if !stuck { return n; }
            q = add(q, m);
        }
        n
    };
    let mut longest = clear(want, 0);
    if longest == AHEAD { return want; }
    let mut best = want;
    let side = unit(if want[1].abs() > 0.999 { [1., 0., 0.] } else { [-want[2], 0., want[0]] });
    let up = [side[1] * want[2] - side[2] * want[1], side[2] * want[0] - side[0] * want[2], side[0] * want[1] - side[1] * want[0]];
    for ring in 1..=17 {
        let off = (ring as f64 * 10f64).to_radians();
        for i in 0..12 {
            let a = i as f64 * std::f64::consts::TAU / 12.;
            let look = add(mul(want, off.cos()), add(mul(side, off.sin() * a.cos()), mul(up, off.sin() * a.sin())));
            let n = clear(look, longest);
            if n > longest { (longest, best) = (n, look); }
        }
        if longest == AHEAD { break; }
    }
    best
}

/// Baritone levels off for a moment when it has fallen more than 8 blocks and ground is near.
pub fn level(w: &World, b: &Body, want: Vec3, boosted: bool) -> Vec3 {
    if b.fallen <= 8. { return want; }
    let ahead = [b.p[0] + b.v[0] * 10., 0., b.p[2] + b.v[2] * 10.];
    if b.p[1] - 16. > w.top(b.p[0], b.p[2]) && b.p[1] - 16. > w.top(ahead[0], ahead[2]) { return want; }
    let way = unit(if want[1].abs() > 0.99 { [b.v[0], 0., b.v[2]] } else { [want[0], 0., want[2]] });
    let (mut look, mut y) = (want, want[1].max(-0.9));
    while y < 0.7 {
        let mut m = glide(b.v, look); if boosted { m = boost(m, look, 1.); }
        if m[1] >= -0.4 { break; }
        look = unit([way[0] * (1. - y * y).sqrt(), y, way[2] * (1. - y * y).sqrt()]);
        y += 0.05;
    }
    look
}
