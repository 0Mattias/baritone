//! One fight: bots against one flyer, in open air between a floor and a roof.
//!
//! The elytra step, the flyer's escape and the hit are the design's simulator (../sim) taken over line by line, down to the
//! order in which random numbers are drawn. So with the design's own steering this has to give the design's numbers.
//! What is new is who tells the bots where to go: see `pilots.rs`.

use crate::pilots::{Eyes, Pilots};
use crate::record::Recorder;
use std::f64::consts::PI;
use swarm_link::Vec3;
use swarm_pilot::{CRUISE, Fix, flee::escape, geo::*, sight::Sight};

pub struct Rng(u64);
impl Rng {
    pub fn new(seed: u64) -> Self { let mut g = Rng(seed.wrapping_mul(0x9E3779B97F4A7C15) | 1); for _ in 0..5 { g.next(); } g }
    fn next(&mut self) -> u64 { let mut x = self.0; x ^= x << 13; x ^= x >> 7; x ^= x << 17; self.0 = x; x.wrapping_mul(0x2545F4914F6CDD1D) }
    pub fn unit(&mut self) -> f64 { (self.next() >> 11) as f64 / (1u64 << 53) as f64 }
    pub fn range(&mut self, a: f64, b: f64) -> f64 { a + (b - a) * self.unit() }
    pub fn below(&mut self, n: u64) -> u64 { self.next() % n }
}

/// One tick of gliding, looking along `l`.
fn glide(m: Vec3, l: Vec3) -> Vec3 {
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

#[derive(Clone)]
pub struct Flyer { pub p: Vec3, pub v: Vec3, pub fuel: i32, pub gap: i32, pub rockets: u32, pub top: f64 }
impl Flyer {
    fn new(p: Vec3, v: Vec3, fuel: i32, top: f64) -> Self { Flyer { p, v, fuel, gap: 0, rockets: 0, top } }
    pub fn tick(&mut self, look: Vec3, g: &mut Rng) {
        if self.fuel <= 0 {
            if self.gap > 0 { self.gap -= 1; } else { self.fuel = 40 + g.below(6) as i32 + g.below(7) as i32; self.rockets += 1; self.gap = g.below(4) as i32; }
        }
        self.v = glide(self.v, look);
        if self.fuel > 0 { self.fuel -= 1; for i in 0..3 { self.v[i] += look[i] * 0.1 * self.top + (look[i] * 1.5 * self.top - self.v[i]) * 0.5; } }
        self.p = add(self.p, self.v);
    }
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Start { Behind, Ring, Shell, Ahead,
    /// All together beside the flyer's route: this far ahead and this far to the side. The design never modelled this.
    Camp { ahead: f64, side: f64 } }
#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Runner { Straight, Flee }

#[derive(Clone, Copy, Debug)]
pub struct Setup {
    pub n: usize,
    pub start: Start,
    pub runner: Runner,
    /// Distance of the bots at the start.
    pub r: f64,
    /// How old what a bot sees is, in ticks. One more on every second tick.
    pub delay: usize,
    /// The flyer's speed against the bots'.
    pub top: f64,
    pub floor: f64,
    pub roof: f64,
    /// Ticks before the flyer reacts, and how far it sees.
    pub react: usize,
    pub sight: f64,
    /// How far, in degrees, the flyer strays from its route every 2 to 5 seconds before it has seen anyone.
    pub wander: f64,
    /// Chance on each tick that a fleeing flyer picks a way at random for half a second.
    pub jink: f64,
    /// The most a bot turns in a tick, in degrees.
    pub turns: f64,
    /// How far a bot sees the flyer. The client is only sent players within the server's view distance.
    pub range: f64,
    /// The first bot's bearing from the flyer's course in degrees, for a ring or a shell. None draws one by lot.
    pub turn: Option<f64>,
    /// How unevenly sightings come: the chance that one is a tick late, and that a bot's clock is off by one for a second.
    pub uneven: f64,
    /// Tick on which one bot disappears.
    pub drop: Option<i64>,
    pub ticks: i64,
}
/// The design's defaults: open sky, a net 80 blocks out, the flyer's place 0.15 to 0.2 seconds old.
pub const OPEN: Setup = Setup { n: 4, start: Start::Shell, runner: Runner::Flee, r: 80., delay: 3, top: 1., floor: 64., roof: 1e4, react: 5, sight: 128., wander: 0., jink: 0., turns: 180., range: 1e9, turn: None, uneven: 0., drop: None, ticks: 1200 };
/// The first real test: three bots under a roof 88 blocks up.
pub const LAYER: Setup = Setup { n: 3, start: Start::Ring, floor: 32., roof: 120., ..OPEN };

#[derive(Clone, Debug, Default, PartialEq)]
pub struct Outcome { pub first: Option<i64>, pub third: Option<i64>, pub down: Option<i64>, pub rockets: f64, pub ended: i64 }

/// What one bot's client shows of the flyer when that comes unevenly.
#[derive(Default)]
struct View { late: bool, clock: i64, sight: Sight }
impl View {
    fn look(&mut self, trail: &[Vec3], t: i64, s: &Setup, g: &mut Rng) -> (Vec3, Fix) {
        if t % 2 == 0 { self.late = g.unit() < s.uneven; }
        if t % 20 == 0 && g.unit() < s.uneven { self.clock = g.below(3) as i64 - 1; }
        let at = trail[trail.len() - 1 - s.delay - t as usize % 2 - if self.late && t % 2 == 0 { 2 } else { 0 }];
        self.sight.see(at, t + self.clock - s.delay as i64);
        // Told by its own clock, but that is off by a tick at most.
        (at, self.sight.fix().expect("just seen"))
    }
}

const GONE: Vec3 = [1e7, 200., 1e7];

/// Baritone's part in the game: stay off the floor and the roof.
fn clear(p: Vec3, mut l: Vec3, s: &Setup) -> Vec3 {
    if p[1] > s.roof - 8. && l[1] > 0. { l[1] = if p[1] > s.roof - 2. { -0.2 } else { 0.05 }; }
    if p[1] < s.floor + 8. && l[1] < 0.1 { l[1] = if p[1] < s.floor + 2. { 0.4 } else { 0.12 }; }
    unit(l)
}

/// From `a` towards `b`, by at most `most` degrees.
fn turned(a: Vec3, b: Vec3, most: f64) -> Vec3 {
    let (angle, most) = (dot(a, b).clamp(-1., 1.).acos(), most.to_radians());
    if angle <= most { return b; }
    let side = sub(b, mul(a, dot(a, b)));
    let side = if len(side) < 1e-6 { [-a[2], 0., a[0]] } else { side };
    unit(add(mul(a, most.cos()), mul(unit(side), most.sin())))
}

fn place(s: &Setup, i: usize, phase: f64) -> Vec3 {
    let (f, n, r) = (i as f64, s.n as f64, s.r);
    let ring = |a: f64| [r * a.cos(), 0., r * a.sin()];
    match s.start {
        Start::Behind => [-r, 0., (f - (n - 1.) / 2.) * 10.],
        Start::Shell if s.n >= 4 => { let y = 1. - 2. * (f + 0.5) / n; let q = (1. - y * y).sqrt(); let a = phase + f * 2.399963; [r * q * a.cos(), r * y, r * q * a.sin()] }
        Start::Ring | Start::Shell => ring(phase + f * 2. * PI / n),
        Start::Ahead => ring(if s.n == 1 { 0. } else { (f / (n - 1.) - 0.5) * PI / 2. }),
        Start::Camp { ahead, side } => [ahead + 12. * (f - (n - 1.) / 2.), 0., side],
    }
}

pub fn fight(s: &Setup, seed: u64, ways: &[Vec3], pilots: &mut dyn Pilots, mut rec: Option<&mut Recorder>) -> Outcome {
    let mut g = Rng::new(seed);
    let y0 = (s.floor + s.roof.min(s.floor + 200.)) / 2.;
    let mut e = Flyer::new([0., y0, 0.], [CRUISE * s.top, 0., 0.], 20 + g.below(20) as i32, s.top);
    let lot = g.range(0., 2. * PI);
    let phase = s.turn.map_or(lot, f64::to_radians);
    let mut b: Vec<Flyer> = (0..s.n).map(|i| {
        let d = place(s, i, phase);
        let j = [g.range(-6., 6.), g.range(-6., 6.), g.range(-6., 6.)];
        let mut p = add(add(e.p, d), j);
        p[1] = p[1].clamp(s.floor + 4., s.roof - 4.);
        Flyer::new(p, mul(unit(sub(e.p, p)), CRUISE), 20 + g.below(20) as i32, 1.)
    }).collect();
    let mut trail: Vec<Vec3> = (0..60).rev().map(|k| sub(e.p, mul(e.v, k as f64))).collect();
    let mut past: Vec<Vec<Vec3>> = b.iter().map(|x| vec![x.p; 60]).collect();
    let (mut wait, mut safe, mut hits, mut hp) = (vec![0i32; s.n], 0i32, 0u32, 20f64);
    let mut out = Outcome::default();
    let mut pushes: Vec<(i64, Vec3)> = vec![];
    let (mut head, mut next, mut odd) = (0f64, 0i64, (0i64, [0f64; 3]));
    let mut facing: Vec<Vec3> = b.iter().map(|x| unit(x.v)).collect();
    let over = pilots.watches();
    let seen = |trail: &[Vec3], t: i64| {
        let (h, age) = (trail.len(), s.delay + t as usize % 2);
        let at = trail[h - 1 - age];
        Fix { at, vel: mul(sub(at, trail[h - 1 - age - over]), 1. / over as f64), t: t - age as i64 }
    };
    // Drawn apart, so that an even sky keeps the design's random numbers.
    let mut luck = Rng::new(seed ^ 0x5eed);
    let mut views: Vec<View> = b.iter().map(|_| View::default()).collect();
    // They were up there before the clock starts, so everybody already knows how the flyer moves.
    for t in -12..0 { let k = (-t) as usize; pilots.before(t, &b, trail[trail.len() - k - s.delay], s.range); }

    for t in 0..s.ticks {
        out.ended = t;
        // The flyer.
        let mut look = [head.cos(), 0.03, head.sin()];
        if s.runner == Runner::Flee {
            let then: Vec<Vec3> = past.iter().map(|x| x[x.len() - 1 - s.react]).collect();
            if let Some(u) = escape(e.p, trail[trail.len() - 1], e.v, &then, ways, s.sight, s.floor, s.roof) {
                look = u;
                if s.jink > 0. { if t >= odd.0 && g.unit() < s.jink { odd = (t + 10, ways[g.below(ways.len() as u64) as usize]); } if t < odd.0 { look = odd.1; } }
                head = u[2].atan2(u[0]); next = i64::MAX;
            }
            else if s.wander > 0. && t >= next { head = g.range(-1., 1.) * s.wander * PI / 180.; next = t + 40 + g.below(60) as i64; look = [head.cos(), 0.03, head.sin()]; }
        }
        let look = clear(e.p, unit(look), s);
        pushes.retain(|(at, w)| { if *at <= t { e.v[0] = e.v[0] / 2. + w[0] * 0.4; e.v[2] = e.v[2] / 2. + w[2] * 0.4; } *at > t });
        e.tick(look, &mut g);
        trail.push(e.p);
        if s.drop == Some(t) { b[0].p = GONE; past[0].iter_mut().for_each(|x| *x = GONE); }
        let gone = |i: usize| i == 0 && s.drop.is_some_and(|d| t >= d);

        // The bots.
        let fix = seen(&trail, t);
        let views: Vec<Option<(Vec3, Fix)>> = views.iter_mut().map(|w| (s.uneven > 0.).then(|| w.look(&trail, t, s, &mut luck))).collect();
        let shown = |i: usize| views[i].map_or(fix.at, |w| w.0);
        let eyes: Vec<Eyes> = (0..s.n).map(|i| Eyes { me: b[i].p, v: b[i].v, rockets: b[i].rockets, gone: gone(i), sees: len(sub(shown(i), b[i].p)) <= s.range, flyer: views[i].map(|w| w.1) }).collect();
        let aims = pilots.aim(t, &eyes, fix);
        if aims.iter().enumerate().all(|(i, a)| gone(i) || a.look.is_none()) && s.n > 0 { break; }
        if let Some(r) = rec.as_deref_mut() { r.tick(t, &e, look, hp, &b, &aims); }
        for i in 0..s.n {
            if gone(i) { past[i].push(GONE); continue; }
            let a = aims[i].look.unwrap_or([e.v[0], 0.1, e.v[2]]);
            let a = turned(facing[i], clear(b[i].p, a, s), s.turns);
            facing[i] = a;
            b[i].tick(a, &mut g);
            wait[i] = (wait[i] - 1).max(0);
            let m = b[i].p;
            past[i].push(m);
            if aims[i].hits && wait[i] == 0 && safe <= 0 && len(sub(shown(i), m)) <= 3.3 && len(sub(e.p, m)) <= 6.3 {
                wait[i] = 13; safe = 10; hits += 1; hp -= 3.5;
                pushes.push((t + 2, unit([e.p[0] - m[0], 0., e.p[2] - m[2]])));
                pilots.hit(t, i);
                out.first = out.first.or(Some(t));
                if hits == 3 { out.third = Some(t); }
                if hp <= 0. { out.down = Some(t); }
            }
        }
        safe -= 1;
        if out.down.is_some() { break; }
        if t % 20 == 0 && !matches!(s.start, Start::Camp { .. }) && b.iter().map(|x| len(sub(x.p, e.p))).fold(1e9, f64::min) > 400. { break; }
    }
    if let Some(r) = rec { r.close(&out); }
    out.rockets = b.iter().map(|x| x.rockets as f64).sum::<f64>() / s.n as f64;
    out
}
