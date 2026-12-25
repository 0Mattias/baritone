//! Where somebody may be whom nobody sees, and how to look there.
//!
//! The planner keeps a few hundred guesses: places where the player could be, each with a way it could be moving. A guess that
//! a bot would have to see, and doesn't, was wrong and goes. Every bot flies where it gets to see the most of the others
//! soonest, and one bot's guesses don't count for the next, so they spread out by themselves.

use crate::{Bot, Job, Plan, Stage, Track, View};
use std::collections::BTreeMap;
use std::f64::consts::TAU;
use swarm_link::{Act, Vec3};
use swarm_pilot::{CRUISE, Fix, air::Rng, geo::*};

/// Where to begin.
#[derive(Clone, Copy, Debug, PartialEq)]
pub enum From {
    /// Anywhere in a square around this place, this far to each side.
    Area { x: f64, z: f64, half: f64 },
    /// It was here, and moved like this.
    Last(Fix),
    /// The same for somebody who isn't trying to get away. This share of them has something to do there, and stays about.
    Friend(Fix, f64),
}

const GUESSES: usize = 500;
/// How often one who stays about turns off, in a tick, and how long it goes on before he does.
const ABOUT: f64 = 0.02;
const STRAIGHT: f64 = 300.;
/// One bot looks this far past the last place first, the way he was going. Most who aren't getting away are still along there.
const AFTER: f64 = 600.;
/// Nobody looks for a friend further off than he gets in this many ticks. By then it's likelier that he was missed.
const FRIEND: f64 = 1500.;
/// Blocks per tick that a bot makes over the ground when it climbs and dives.
const FAST: f64 = 2.;
/// A look this many ticks from now is worth a third of one now.
const SOON: f64 = 260.;
/// Ticks until a bot may think again about where it goes.
const HOLD: i64 = 30;
/// Ways that a bot chooses from.
const WAYS: usize = 32;

#[derive(Clone, Copy, Debug)]
struct Guess { p: [f64; 2], v: [f64; 2], /** How often he turns off, in a tick. */ turns: f64 }

/// All that isn't ruled out yet.
#[derive(Clone, Debug)]
pub struct Cloud { pub from: From, began: i64, t: i64, all: Vec<Guess>, dice: Rng, ways: BTreeMap<String, (i64, [f64; 2])>, /** Goes after a friend the way he went, until it has been there. */ scout: Option<String>, been: bool, /** How often every guess was wrong. */ pub empty: u32 }

impl Cloud {
    pub fn new(from: From, now: i64) -> Cloud {
        let mut c = Cloud { from, began: now, t: if let From::Last(f) | From::Friend(f, _) = from { f.t } else { now }, all: vec![], dice: Rng::new(now as u64 ^ 0xC10D), ways: BTreeMap::new(), scout: None, been: false, empty: 0 };
        for _ in 0..GUESSES { let g = c.guess(0.); c.all.push(g); }
        c
    }

    /// A new one, `gone` ticks after the beginning.
    fn guess(&mut self, gone: f64) -> Guess {
        let g = &mut self.dice;
        let mut a = g.range(0., TAU);
        if let From::Friend(f, about) = self.from && g.unit() < about {
            // He went on for a while, and turns round and round there.
            let head = f.vel[2].atan2(f.vel[0]) + (g.unit() + g.unit() - 1.) * 0.6;
            let (far, off) = (g.range(0., STRAIGHT).min(1.7 * gone), (gone / ABOUT).sqrt().min(150.));
            let s = if g.unit() < 0.25 { 0. } else { g.range(1.2, 1.8) };
            return Guess { p: [f.at[0] + far * head.cos() + g.range(-off, off), f.at[2] + far * head.sin() + g.range(-off, off)], v: [s * a.cos(), s * a.sin()], turns: ABOUT };
        }
        let turns = 0.0015;
        match self.from {
            From::Area { x, z, half } => {
                // Some wait somewhere, most are on their way.
                let s = if g.unit() < 0.35 { 0. } else { g.range(0.6, 1.8) };
                // Whoever was on his way is that much further by now.
                Guess { p: [x + g.range(-half, half) + s * a.cos() * gone, z + g.range(-half, half) + s * a.sin() * gone], v: [s * a.cos(), s * a.sin()], turns }
            }
            From::Last(f) | From::Friend(f, _) => {
                let head = f.vel[2].atan2(f.vel[0]);
                let kind = g.unit();
                // On as before, somewhere else, or down on the ground close by.
                if kind < 0.45 { a = head + (g.unit() + g.unit() - 1.) * 0.6; }
                let s = if kind > 0.9 { 0.15 } else { g.range(1.4, 2.2) };
                Guess { p: [f.at[0] + s * a.cos() * gone, f.at[2] + s * a.sin() * gone], v: [s * a.cos(), s * a.sin()], turns }
            }
        }
    }

    /// `eyes` are the bots, and they would see anybody this `far` off, over the ground.
    pub fn step(&mut self, now: i64, eyes: &[Vec3], far: f64) {
        let dt = (now - self.t).max(0) as f64;
        self.t = now;
        for x in &mut self.all {
            // Now and then somebody turns off.
            if self.dice.unit() < dt * x.turns { let (s, c) = self.dice.range(-1.6, 1.6).sin_cos(); x.v = [x.v[0] * c - x.v[1] * s, x.v[0] * s + x.v[1] * c]; }
            x.p = [x.p[0] + x.v[0] * dt, x.p[1] + x.v[1] * dt];
        }
        let hidden = |p: [f64; 2]| eyes.iter().all(|e| (p[0] - e[0]).hypot(p[1] - e[2]) > far);
        self.all.retain(|x| hidden(x.p));
        if let From::Friend(f, _) = self.from { self.all.retain(|x| (x.p[0] - f.at[0]).hypot(x.p[1] - f.at[2]) < 1.7 * FRIEND); }
        if self.all.len() < GUESSES / 12 {
            self.empty += 1;
            let mut gone = (now - self.began).max(0) as f64;
            if let From::Friend(..) = self.from { gone = gone.min(FRIEND); }
            for _ in 0..GUESSES { let x = self.guess(gone); if hidden(x.p) { self.all.push(x); } }
        }
        let left = self.all.len();
        while left > 0 && self.all.len() < GUESSES / 2 {
            let mut x = self.all[self.dice.below(left as u64) as usize];
            for k in 0..2 { x.p[k] += self.dice.range(-12., 12.); x.v[k] += self.dice.range(-0.15, 0.15); }
            self.all.push(x);
        }
    }

    /// The way for each bot, over the ground. `bots` are who, where, and how fast.
    pub fn ways(&mut self, now: i64, bots: &[(String, Vec3, f64)], far: f64) -> BTreeMap<String, [f64; 2]> {
        self.ways.retain(|n, _| bots.iter().any(|b| b.0 == *n));
        let mut worth = vec![1f64; self.all.len()];
        let see = |b: &(String, Vec3, f64), way: [f64; 2], x: &Guess| first_seen([x.p[0] - b.1[0], x.p[1] - b.1[2]], [x.v[0] - way[0] * b.2, x.v[1] - way[1] * b.2], far);
        let mut out = BTreeMap::new();
        let first = self.after(bots);
        // That one's way is settled, and the others look elsewhere.
        for b in bots.iter().filter(|b| first.as_ref().is_some_and(|f| f.0 == b.0)).chain(bots.iter().filter(|b| first.as_ref().is_none_or(|f| f.0 != b.0))) {
            let old = self.ways.get(&b.0).copied();
            let gain = |way: [f64; 2]| self.all.iter().zip(&worth).filter_map(|(x, k)| Some(k * (-see(b, way, x)? / SOON).exp())).sum::<f64>();
            let way = match old {
                _ if let Some((_, w)) = first.as_ref().filter(|f| f.0 == b.0) => { self.ways.insert(b.0.clone(), (now, *w)); *w }
                Some((t, w)) if now - t < HOLD => w,
                _ => {
                    // Turning round costs time, so a new way has to be clearly better.
                    let mut best = old.map_or((-1., [1., 0.]), |(_, w)| (gain(w) * 1.12, w));
                    for i in 0..WAYS { let a = i as f64 * TAU / WAYS as f64; let w = [a.cos(), a.sin()]; let g = gain(w); if g > best.0 { best = (g, w); } }
                    self.ways.insert(b.0.clone(), (now, best.1));
                    best.1
                }
            };
            for (x, k) in self.all.iter().zip(&mut worth) { if let Some(t) = see(b, way, x) { *k *= 1. - 0.9 * (-t / (3. * SOON)).exp(); } }
            out.insert(b.0.clone(), way);
        }
        out
    }

    /// Who goes after a friend, and which way, as long as nobody has.
    fn after(&mut self, bots: &[(String, Vec3, f64)]) -> Option<(String, [f64; 2])> {
        let From::Friend(f, _) = self.from else { return None };
        if self.been || f.vel[0].hypot(f.vel[2]) < 0.3 { return None; }
        let u = unit([f.vel[0], 0., f.vel[2]]);
        let to = [f.at[0] + AFTER * u[0], f.at[2] + AFTER * u[2]];
        let off = |b: &&(String, Vec3, f64)| (to[0] - b.1[0]).hypot(to[1] - b.1[2]);
        let b = bots.iter().find(|b| self.scout.as_ref() == Some(&b.0)).or_else(|| bots.iter().min_by(|a, b| off(a).total_cmp(&off(b))))?;
        self.scout = Some(b.0.clone());
        let d = off(&b);
        self.been = d < 60.;
        (!self.been).then(|| (b.0.clone(), [(to[0] - b.1[0]) / d, (to[1] - b.1[2]) / d]))
    }

    /// The middle of what is left.
    pub fn middle(&self) -> [f64; 2] {
        let n = self.all.len().max(1) as f64;
        let s = self.all.iter().fold([0.; 2], |s, x| [s[0] + x.p[0], s[1] + x.p[1]]);
        [s[0] / n, s[1] / n]
    }
    /// For showing.
    pub fn places(&self) -> impl Iterator<Item = [f64; 2]> { self.all.iter().map(|x| x.p) }

    /// An order for each bot.
    pub fn acts(&mut self, v: &View, crew: &[&Bot], height: impl Fn(&Bot, Vec3) -> f64) -> BTreeMap<String, Act> {
        let bots: Vec<(String, Vec3, f64)> = crew.iter().filter_map(|b| Some((b.id.clone(), b.fix()?.on(v.now), if b.sweeps() { FAST } else { CRUISE }))).collect();
        let ways = self.ways(v.now, &bots, v.far);
        crew.iter().filter_map(|b| {
            let (w, p) = (ways.get(&b.id)?, bots.iter().find(|x| x.0 == b.id)?.1);
            // Far ahead and moving on, so that it never arrives and starts to wait.
            let (at, vel) = ([p[0] + w[0] * 400., height(b, p), p[2] + w[1] * 400.], [w[0] * CRUISE, 0., w[1] * CRUISE]);
            Some((b.id.clone(), b.go(at, vel, v.now)))
        }).collect()
    }
}

/// Ticks until something at `r`, moving by `u`, comes this near to the origin. 0 when it is there.
fn first_seen(r: [f64; 2], u: [f64; 2], far: f64) -> Option<f64> {
    let (a, b, c) = (u[0] * u[0] + u[1] * u[1], r[0] * u[0] + r[1] * u[1], r[0] * r[0] + r[1] * r[1] - far * far);
    if c <= 0. { return Some(0.); }
    let q = b * b - a * c;
    if b >= 0. || q < 0. { return None; }
    Some(c / (-b + q.sqrt()))
}

#[derive(Clone, Debug)]
pub struct Settings {
    /// Whom to look for. With nobody named, anybody who is neither a bot nor in `friends`.
    pub target: Option<String>,
    pub friends: Vec<String>,
    pub from: From,
    pub min: usize,
    pub max: usize,
    /// How low and how high the bots may fly.
    pub floor: f64,
    pub roof: f64,
    /// Ticks for the whole job.
    pub limit: i64,
}

/// Ends as soon as one bot sees somebody. Whoever starts it adds the next job then.
pub struct Search { pub set: Settings, cloud: Option<Cloud>, began: Option<i64>, pub found: Option<String> }
impl Search {
    pub fn new(set: Settings) -> Search { Search { set, cloud: None, began: None, found: None } }
}

/// The height to search at. Seeing goes by the way over the ground, so it may as well be over the hills.
pub fn height(floor: f64, roof: f64) -> f64 { (roof - 20.).min(floor + 230.).max((floor + roof) / 2.) }

impl Job for Search {
    fn size(&self) -> (usize, usize) { (self.set.min, self.set.max) }
    fn fits(&self, bot: &Bot, _: &BTreeMap<String, Track>, now: i64) -> Option<f64> {
        if !bot.knows("fly") { return None; }
        let me = bot.fix()?.on(now);
        let to = match self.set.from { From::Area { x, z, .. } => [x, me[1], z], From::Last(f) | From::Friend(f, _) => f.at };
        Some(len(sub(to, me)))
    }
    fn plan(&mut self, v: &View) -> Plan {
        let end = |stage| Plan { stage, acts: BTreeMap::new(), net: vec![] };
        let wanted = |n: &String| self.set.target.as_ref().map_or(!self.set.friends.contains(n) && !v.ours.contains(n), |t| t == n);
        if let Some((n, _)) = v.others.iter().filter(|(n, t)| wanted(n) && t.age(v.now) <= 10 && t.known()).min_by_key(|(_, t)| t.age(v.now)) {
            self.found = Some(n.clone());
            return end(Stage::Done(format!("found {n}")));
        }
        let began = *self.began.get_or_insert(v.now);
        if v.now - began > self.set.limit { return end(Stage::Off("found nobody".into())); }
        let cloud = self.cloud.get_or_insert_with(|| Cloud::new(self.set.from, v.now));
        let eyes: Vec<Vec3> = v.crew.iter().filter_map(|b| Some(b.fix()?.on(v.now))).collect();
        cloud.step(v.now, &eyes, v.far);
        let y = height(self.set.floor, self.set.roof);
        let acts = cloud.acts(v, &v.crew, |_, _| y);
        Plan { stage: Stage::Going("searching".into()), acts, net: vec![] }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn knows_when_something_comes_into_sight() {
        assert_eq!(first_seen([300., 0.], [-2., 0.], 100.), Some(100.));
        assert_eq!(first_seen([50., 0.], [2., 0.], 100.), Some(0.));
        assert_eq!(first_seen([300., 0.], [2., 0.], 100.), None);
        assert_eq!(first_seen([300., 150.], [-2., 0.], 100.), None);
    }

    #[test]
    fn a_guess_in_plain_sight_is_dropped_and_the_bots_spread_out() {
        let mut c = Cloud::new(From::Area { x: 0., z: 0., half: 1000. }, 0);
        let bots: Vec<(String, Vec3, f64)> = (0..4).map(|i| (format!("b{i}"), [i as f64, 200., 0.], 2.)).collect();
        c.step(5, &bots.iter().map(|b| b.1).collect::<Vec<_>>(), 200.);
        assert!(c.places().all(|p| p[0].hypot(p[1]) > 199.));
        let ways: Vec<[f64; 2]> = c.ways(5, &bots, 200.).into_values().collect();
        for i in 0..4 { for j in 0..i { assert!(ways[i][0] * ways[j][0] + ways[i][1] * ways[j][1] < 0.8, "{ways:?}"); } }
    }

    #[test]
    fn goes_after_somebody_the_way_it_went() {
        let mut c = Cloud::new(From::Last(Fix { at: [0., 100., 0.], vel: [1.7, 0., 0.], t: 0 }), 40);
        let bots = [("a".to_string(), [-200., 200., 0.], 2.)];
        c.step(40, &[bots[0].1], 160.);
        assert!(c.ways(40, &bots, 160.)["a"][0] > 0.8);
        assert!(c.middle()[0] > 20.);
    }
}
