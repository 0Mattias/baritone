//! What the planner knows about its own bots and about everybody else.
use crate::{JobId, Rules};
use std::collections::VecDeque;
use swarm_link::{Act, State, Vec3};
use swarm_pilot::{Fix, geo::*};

#[derive(Clone, Debug)]
pub struct Bot {
    pub id: String,
    pub name: String,
    /// The orders it understands. Empty means all of version 1.
    pub can: Vec<String>,
    pub state: Option<State>,
    pub heard: i64,
    pub job: Option<JobId>,
    /// Can't fly for now: hurt, out of rockets or wings, or it said so. See [`crate::Planner::rest`]. A new `hello` clears it.
    pub spent: bool,
    pub(crate) n: u64,
    pub(crate) doing: &'static str,
    pub(crate) target: Option<String>,
}
impl Bot {
    pub(crate) fn new(id: String, name: String, can: Vec<String>, now: i64) -> Self {
        Bot { id, name, can, state: None, heard: now, job: None, spent: false, n: 0, doing: "", target: None }
    }
    pub(crate) fn update(&mut self, s: State, now: i64) {
        self.heard = now;
        if self.state.as_ref().is_none_or(|o| s.t > o.t) { self.state = Some(s); }
    }
    pub fn knows(&self, act: &str) -> bool { self.can.is_empty() || self.can.iter().any(|c| c == act) }
    /// Climbs on fireworks and dives without them on its way to somebody. See `swarm_pilot::soar`.
    pub fn soars(&self) -> bool { self.can.iter().any(|c| c == "soar") }
    /// For orders that came after version 1: only when it says so.
    pub fn knows_well(&self, act: &str) -> bool { self.can.iter().any(|c| c == act) }
    /// Knows `Act::Sweep`.
    pub fn sweeps(&self) -> bool { self.can.iter().any(|c| c == "sweep") }
    /// Quickly to a place that moves, as this bot knows best.
    pub fn go(&self, at: Vec3, vel: Vec3, from: i64) -> Act { if self.sweeps() { Act::Sweep { at, vel, from } } else { Act::Fly { at, vel, from } } }
    pub fn fix(&self) -> Option<Fix> { self.state.as_ref().map(|s| Fix { at: s.p, vel: s.v, t: s.t }) }
    /// Why it can't fly any more, if it can't.
    pub fn tired(&self, r: &Rules) -> Option<&'static str> { self.state.as_ref().and_then(|s| r.tired(s)) }
}

/// Another player, put together from what all bots see.
#[derive(Clone, Debug, Default)]
pub struct Track { seen: VecDeque<(i64, Vec3)>, pub gliding: bool, /** How far off, over the ground, the bot was that saw it last. */ pub off: Option<f64> }
impl Track {
    /// True when it came into sight, or was seen long enough to know how it moves.
    pub fn see(&mut self, t: i64, p: Vec3, gliding: bool) -> bool {
        if self.seen.back().is_some_and(|(o, _)| *o >= t) { return false; }
        // Out of sight for more than a second: what came before says nothing about how it moves now.
        if self.seen.back().is_some_and(|(o, _)| t - o > 20) { self.seen.clear(); }
        self.gliding = gliding;
        self.seen.push_back((t, p));
        while self.seen.len() > 24 { self.seen.pop_front(); }
        self.seen.len() == 1 || self.span() >= 6 && self.seen.iter().rev().nth(1).is_some_and(|(o, _)| *o - self.seen[0].0 < 6)
    }
    pub(crate) fn seen_at(&self, t: i64) -> bool { self.seen.back().is_some_and(|s| s.0 == t) }
    fn span(&self) -> i64 { self.seen.back().map_or(0, |(t, _)| t - self.seen[0].0) }
    /// Moving is only judged after 6 ticks of watching.
    pub fn known(&self) -> bool { self.span() >= 6 }
    /// Where it was last seen and how it moved over about 6 ticks before.
    pub fn fix(&self) -> Option<Fix> {
        let (t, p) = *self.seen.back()?;
        let vel = self.seen.iter().rev().find(|(o, _)| t - o >= 6).or(self.seen.front()).filter(|(o, _)| t > *o).map_or([0.; 3], |(o, q)| mul(sub(p, *q), 1. / (t - o) as f64));
        Some(Fix { at: p, vel, t })
    }
    pub fn age(&self, now: i64) -> i64 { self.seen.back().map_or(i64::MAX, |(t, _)| now - t) }
}
