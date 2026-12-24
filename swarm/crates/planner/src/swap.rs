//! Swapping bots out before they run dry, so that a job lasts longer than one bot's fireworks and elytra.
//!
//! Some bots are on duty and the others wait at the supplies, full. When one of those on duty has just enough left for the way
//! back, a full one has already taken its place. All of them start full, so all would run low together. That's why the first ones
//! go long before they have to.

use crate::{Bot, Rules};
use std::collections::{BTreeMap, BTreeSet};
use swarm_link::{State, Vec3};
use swarm_pilot::{Fix, geo::*};

#[derive(Clone, Debug, PartialEq)]
pub struct Swap {
    /// Where the supplies are.
    pub at: Vec3,
    /// The dimension that they are in. A bot in another one refuses. Without it nobody asks.
    pub dim: Option<String>,
    /// How many bots a job gets. The others wait.
    pub duty: usize,
    /// What a full bot has.
    pub rockets: u32,
    pub wing: u32,
    /// Ticks to come down at the supplies, take things and take off again.
    pub stop: i64,
    /// Ticks kept back, for a detour or a fight on the way.
    pub spare: i64,
    /// Send somebody out before it is needed. Without it each goes home when it has to and somebody full sets out then, to
    /// compare with.
    pub ahead: bool,
}
impl Swap { pub fn new(at: Vec3, duty: usize) -> Swap { Swap { at, dim: None, duty, rockets: 640, wing: 400, stop: 400, spare: 600, ahead: true } } }

/// Blocks per tick over the ground on the way there or back, with some allowance for walls and turns.
const TRIP: f64 = 1.45;
/// Nobody sets out with less health than this.
const WELL: f32 = 14.;

/// How fast one bot has been using things up.
#[derive(Clone, Copy, Debug, Default)]
pub(crate) struct Wear { last: Option<(i64, u32, u32)>, ticks: f64, said: f64, rockets: f64, wing: f64 }
impl Wear {
    pub fn see(&mut self, t: i64, rockets: u32, wing: u32, gliding: bool) {
        if let Some((o, r, w)) = self.last {
            if gliding && t > o && rockets <= r && wing <= w { self.ticks += (t - o) as f64; self.said += 2.; self.rockets += (r - rockets) as f64; self.wing += (w - wing) as f64; }
            // What it did minutes ago counts less and less.
            if self.ticks > 2400. { for x in [&mut self.ticks, &mut self.said, &mut self.rockets, &mut self.wing] { *x *= 0.75; } }
        }
        self.last = Some((t, rockets, wing));
    }
    /// How much of the time its game keeps up with the server. It says how it is on every other tick of its own, and one that shows a
    /// picture a second makes only half of them. The server wears the elytra off all the same.
    pub fn awake(&self) -> f64 { ((self.said + 600.) / (self.ticks + 600.)).clamp(0.25, 1.) }
    /// Ticks that this much lasts. Until it is known, a firework for every 26 ticks and a point of an elytra for every 20.
    pub fn lasts(&self, rockets: u32, wing: u32) -> f64 {
        let rate = |used: f64, usual: f64| (used + usual * 600.) / (self.ticks + 600.);
        (rockets as f64 / rate(self.rockets, 1. / 26.)).min(wing as f64 / rate(self.wing, 1. / 20.))
    }
}

#[derive(Clone, Debug, PartialEq)]
pub(crate) enum Doing { /** On its way to take over from that one. */ Relief(String), /** Back to the supplies, or taking things there. */ Home }

#[derive(Default)]
pub(crate) struct Swaps { pub wear: BTreeMap<String, Wear>, pub doing: BTreeMap<String, Doing>, /** Full, and waiting to heal. */ pub hurt: BTreeSet<String> }

impl Swaps {
    fn trip(s: &Swap, from: Vec3) -> f64 { len(sub(s.at, from)) / TRIP + 60. }
    /// Ticks until this one has to go home: while the way there still lasts, and before the planner sends it down for running low.
    fn left(&self, s: &Swap, rules: &Rules, b: &Bot, now: i64) -> f64 {
        let (Some(x), Some(f)) = (&b.state, b.fix()) else { return 0. };
        let wear = self.wear.get(&b.id).copied().unwrap_or_default();
        let at = f.on(now);
        let way = wear.lasts(x.rockets, x.wing.saturating_sub(5)) - Self::trip(s, at) * 1.15 / wear.awake() - s.spare as f64;
        way.min(wear.lasts(x.rockets.saturating_sub(rules.rockets), x.wing.saturating_sub(rules.wing_at(at[1]))))
    }
    fn stocked(s: &Swap, x: &State) -> bool { x.rockets * 10 >= s.rockets * 8 && x.wing * 10 >= s.wing * 8 }
    pub fn full(s: &Swap, b: &Bot) -> bool { b.state.as_ref().is_some_and(|x| Self::stocked(s, x) && x.hp >= WELL) }
    pub fn hurt(s: &Swap, b: &Bot) -> bool { b.state.as_ref().is_some_and(|x| Self::stocked(s, x) && x.hp < WELL) }

    /// Whom to send home, and which of the waiting ones to send out for whom. `duty` are those with a job, `ready` the full ones without.
    pub fn plan(&mut self, s: &Swap, rules: &Rules, duty: &[&Bot], ready: &[&Bot], bots: usize, now: i64) -> (Vec<String>, Vec<(String, String)>) {
        self.doing.retain(|_, d| if let Doing::Relief(o) = d { duty.iter().any(|b| b.id == *o) } else { true });
        let place = |b: &Bot| b.fix().map(|f: Fix| f.on(now));
        let relief: Vec<(String, String)> = self.doing.iter().filter_map(|(b, d)| if let Doing::Relief(o) = d { Some((b.clone(), o.clone())) } else { None }).collect();
        let mut home: Vec<String> = vec![];
        for b in duty.iter().filter(|b| !relief.iter().any(|(r, _)| *r == b.id)) {
            let here = relief.iter().filter(|(_, o)| *o == b.id).any(|(r, _)| duty.iter().find(|d| d.id == *r).and_then(|d| Some(len(sub(place(d)?, place(b)?)) < 60.)).unwrap_or(false));
            if here || self.left(s, rules, b, now) <= 0. { home.push(b.id.clone()); }
        }
        // Those who still need somebody, the one that has to go first in front.
        let mut need: Vec<(f64, &Bot)> = duty.iter().filter(|b| !home.contains(&b.id) && !relief.iter().any(|(r, o)| *r == b.id || *o == b.id)).map(|b| (self.left(s, rules, b, now), *b)).collect();
        need.sort_by(|a, b| a.0.total_cmp(&b.0));
        let waiting = bots.saturating_sub(s.duty).max(1);
        let mut out = vec![];
        let mut ready: Vec<&Bot> = ready.to_vec();
        for k in 0..if s.ahead { need.len().min(ready.len()) } else { 0 } {
            let far = need[k].1.fix().map_or(0., |f| Self::trip(s, f.on(now)));
            // One spare bot can take over once in this time: out, back, and filling up.
            let round = 2. * far + s.stop as f64;
            let last = (k..need.len()).map(|j| need[j].0 - ((j - k) / waiting) as f64 * round).fold(f64::INFINITY, f64::min);
            if last > far * 1.1 + 100. { break; }
            let r = ready.remove(0);
            out.push((r.id.clone(), need[k].1.id.clone()));
        }
        for h in &home { self.doing.insert(h.clone(), Doing::Home); }
        for (r, o) in &out { self.doing.insert(r.clone(), Doing::Relief(o.clone())); }
        (home, out)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_game_that_makes_half_its_ticks_needs_twice_as_long() {
        let (mut quick, mut slow) = (Wear::default(), Wear::default());
        for t in 0..2000 {
            let left = 432 - (t / 20) as u32;
            if t % 2 == 0 { quick.see(t, 600, left, true); }
            if t % 20 < 10 && t % 2 == 0 { slow.see(t, 600, left, true); }
        }
        assert!(quick.awake() == 1., "{}", quick.awake());
        assert!((0.55..0.7).contains(&slow.awake()), "{}", slow.awake());
        assert!((quick.lasts(600, 300) - slow.lasts(600, 300)).abs() < 100.);
    }
}
