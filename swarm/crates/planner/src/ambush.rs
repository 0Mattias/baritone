//! What to do about somebody who logs out in the middle of a fight.
//!
//! The game puts a player back exactly where it left, without any speed, still gliding, with the same health, and nobody can hurt it
//! until its own game has loaded, at most 60 ticks. So the place is worth holding. First everybody circles over it, for the one who
//! is back at once. Meanwhile one bot builds a [`Cage`] around it, if there is ground to build it up from. When that stands, a few
//! stay on its posts, which costs them neither fireworks nor elytra, and the others are free.
//!
//! Only ever for the player that the fight was ordered against.
use crate::{Bot, Job, Plan, Stage, Track, View, cage::{AFTER, Cage, POSTS, falls}};
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;
use std::f64::consts::TAU;
use swarm_link::{Act, Gone, Vec3};
use swarm_pilot::geo::*;

#[derive(Clone, Debug)]
pub struct Settings {
    /// Whom to wait for, by the exact name.
    pub target: String,
    /// Players that are left alone, and don't count as strangers either.
    pub friends: Vec<String>,
    /// How many stay once the cage stands, and how many may come back to it in all.
    pub keep: usize,
    pub most: usize,
    /// The highest a cage is built over the ground.
    pub high: i32,
    /// Ticks to wait with a cage, and without one, where everybody has to stay in the air.
    pub limit: i64,
    pub patrol: i64,
    /// Whether to build at all.
    pub build: bool,
    /// So many strangers this close, and everybody is called back.
    pub strangers: (usize, f64),
}
impl Settings {
    pub fn new(target: &str) -> Settings { Settings { target: target.into(), friends: vec![], keep: 4, most: 8, high: 48, limit: 144_000, patrol: 6_000, build: true, strangers: (2, 96.) } }
}

/// All that has to be kept to go on after a restart of the server or of the planner. See [`Ambush::save`].
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct Spot { pub gone: Gone, pub cage: Option<Cage>, pub stands: bool }

/// What the bots do once it is back, from the crew and where it is, or was.
pub type OnReturn = Box<dyn FnMut(&View, Vec3) -> BTreeMap<String, Act> + Send>;

pub struct Ambush {
    pub set: Settings, pub spot: Spot,
    /// Goes for it with `meet`, unless somebody puts something better here.
    pub on_return: OnReturn,
    /// Nobody could build it, and why.
    no: Option<String>,
    builder: Option<String>, near: bool, posts: BTreeMap<String, usize>, back: Option<i64>, over: Option<Stage>, watching: bool,
    /// Since when the hole is being dug.
    opened: Option<i64>,
}

/// How far from the place it still counts as in the trap.
const CLEAR: f64 = 14.;
/// After this many ticks the server lets anybody be hurt, whatever its game says.
const LOADED: i64 = 60;
/// Obsidian, with the best pickaxe there is.
pub const DIGS: i64 = 43;
/// From the order until somebody is over the edge of its post.
pub const EDGE: i64 = 4;

impl Ambush {
    /// Whether somebody who is gone like this comes back to where it was seen last. One that stands still is only told of every ten ticks.
    pub fn suits(g: &Gone) -> bool { g.how == "left" && g.at - g.t <= 12 }

    pub fn new(set: Settings, gone: Gone) -> Ambush {
        // A place that is older than a few ticks isn't where it left, and a cage a block off is worth nothing.
        let cage = if set.build && Self::suits(&gone) && gone.ground.is_some_and(|g| gone.p[1] - g <= set.high as f64) { Cage::around(gone.p, gone.v, gone.gliding) } else { None };
        Self::again(set, Spot { gone, cage, stands: false })
    }
    /// Goes on with what [`Ambush::save`] wrote.
    pub fn again(set: Settings, spot: Spot) -> Ambush {
        Ambush { watching: spot.stands, set, spot, on_return: Box::new(meet), no: None, builder: None, near: false, posts: BTreeMap::new(), back: None, over: None, opened: None }
    }
    pub fn save(&self) -> String { serde_json::to_string(&self.spot).expect("plain data") }
    pub fn load(set: Settings, line: &str) -> Result<Ambush, String> { Ok(Self::again(set, serde_json::from_str(line).map_err(|e| e.to_string())?)) }

    fn stop(&self, s: Stage) -> Plan { Plan { stage: s, acts: BTreeMap::new(), net: vec![] } }

    /// Where a bot waits in the air: round the place and above it, one higher than the other.
    fn perch(&self, i: usize, n: usize, now: i64) -> Act {
        let (a, p) = (i as f64 * TAU / n.max(1) as f64, self.spot.gone.p);
        Act::Fly { at: [p[0] + 28. * a.cos(), p[1] + 30. + 7. * i as f64, p[2] + 28. * a.sin()], vel: [0.; 3], from: now }
    }
    /// The one who carries what it takes.
    fn builder(&self, crew: &[&Bot]) -> Option<String> {
        let need = self.spot.cage?.need();
        crew.iter().find(|b| b.knows("build") && b.knows("go") && need.iter().all(|(k, n)| b.bag.get(*k).copied().unwrap_or(0) >= *n)).map(|b| b.id.clone())
    }
    fn strangers(&self, v: &View) -> usize {
        let (_, far) = self.set.strangers;
        v.others.iter().filter(|(n, t)| **n != self.set.target && !self.set.friends.contains(n) && t.age(v.now) < 40 && t.fix().is_some_and(|f| len(sub(f.at, self.spot.gone.p)) < far)).count()
    }
}

/// Straight for it, as in any other chase.
fn meet(v: &View, at: Vec3) -> BTreeMap<String, Act> {
    let Some(name) = v.target else { return BTreeMap::new() };
    let f = v.others.get(name).filter(|t| t.age(v.now) < 40).and_then(|t| t.fix());
    let (at, vel, from) = f.map_or((at, [0.; 3], v.now), |f| (f.at, f.vel, f.t));
    v.crew.iter().map(|b| (b.id.clone(), Act::Meet { other: name.into(), at, vel, from, alone: false })).collect()
}

impl Job for Ambush {
    fn size(&self) -> (usize, usize) { (1, if self.watching && self.back.is_none() { self.set.keep } else { self.set.most }) }

    fn fits(&self, bot: &Bot, _: &BTreeMap<String, Track>, now: i64) -> Option<f64> {
        if !bot.knows("fly") { return None; }
        Some(len(sub(bot.fix()?.on(now), self.spot.gone.p)))
    }
    fn frees(&self, bot: &str) -> bool { self.watching && self.back.is_none() && self.posts.len() >= self.set.keep && !self.posts.contains_key(bot) }

    fn gone(&mut self, g: &Gone, _: i64) {
        if g.other != self.set.target { return; }
        match g.how.as_str() {
            "died" => self.over = Some(Stage::Done(format!("{} is dead", g.other))),
            // It left again. What stands still stands, if it is still in it.
            "left" if self.back.take().is_some() => {
                let held = self.spot.cage.filter(|c| self.spot.stands && c.holds(g.p));
                *self = Ambush { on_return: std::mem::replace(&mut self.on_return, Box::new(meet)), posts: std::mem::take(&mut self.posts), ..if held.is_some() { Ambush::again(self.set.clone(), Spot { gone: g.clone(), cage: held, stands: true }) } else { Ambush::new(self.set.clone(), g.clone()) } };
            }
            _ => {}
        }
    }
    fn back(&mut self, other: &str, now: i64) { if other == self.set.target { self.back = Some(now); } }

    fn plan(&mut self, v: &View) -> Plan {
        if let Some(s) = self.over.take() { return self.stop(s); }
        let (who, spot) = (self.set.target.clone(), self.spot.gone.p);
        let seen = v.others.get(&who).filter(|t| t.age(v.now) < 40).and_then(|t| t.fix()).filter(|f| f.t > self.spot.gone.at + 20);
        if self.back.is_none() && seen.is_some() { self.back = Some(v.now); }
        if let Some(b) = self.back {
            if seen.is_some_and(|f| len(sub(f.at, spot)) > CLEAR) { return self.stop(Stage::Done(format!("{who} is back, and out of the trap"))); }
            if seen.is_none() && v.now - b > 400 { return self.stop(Stage::Off(format!("{who} is back, but somewhere else"))); }
            // Who is on the wall opens the lid, as soon as the player moves: its game has loaded then.
            let moves = seen.is_some_and(|f| len(sub(f.at, spot)) > 0.02 && (len(f.vel) > 1e-3 || f.t > b));
            let digs = self.spot.cage.filter(|c| self.spot.stands && seen.is_some_and(|f| c.holds(f.at))).zip(self.posts.iter().find(|(b, i)| **i == 3 && v.crew.iter().any(|c| c.id == **b)).map(|(b, _)| b.clone()));
            let (hole, digger) = digs.map_or((None, None), |(c, b)| (Some(c), Some(b)));
            if hole.is_some() && self.opened.is_none() && (moves || v.now - b >= LOADED) { self.opened = Some(v.now); }
            // Everybody else waits until its fall ends right after the hole is there: the lowest first, and then the harder ones.
            let goes = |b: &Bot| hole.is_none() || self.opened.is_some_and(|o| v.now >= o + DIGS + match self.posts.get(&b.id) { Some(i) if *i < 3 => AFTER[*i] - falls(POSTS[*i]) - EDGE, _ => 0 });
            let (go, stay): (Vec<&Bot>, Vec<&Bot>) = v.crew.iter().copied().filter(|b| Some(&b.id) != digger.as_ref()).partition(|b| goes(b));
            let mut acts: BTreeMap<String, Act> = stay.iter().enumerate().map(|(i, b)| (b.id.clone(), match (self.posts.get(&b.id), hole) { (Some(p), Some(c)) => Act::Go { to: c.post(*p), near: 0, high: Some(0) }, _ => self.perch(i, stay.len(), v.now) })).collect();
            if !go.is_empty() { acts.extend((self.on_return)(&View { now: v.now, crew: go, others: v.others, target: Some(&who) }, spot)); }
            if let (Some(c), Some(d)) = (hole, digger) {
                let at = c.hole();
                acts.insert(d, if self.opened.is_some() { Act::Build { file: c.file(true), corner: c.area()[0], area: [at, at], off: vec![], sum: Some(c.sum(true)) } } else { Act::Go { to: c.post(3), near: 0, high: Some(0) } });
            }
            return Plan { stage: Stage::Going(format!("{who} is back")), acts, net: vec![] };
        }
        let waited = v.now - self.spot.gone.at;
        if waited > if self.spot.stands { self.set.limit } else { self.set.patrol } { return self.stop(Stage::Off(format!("{who} hasn't come back"))); }
        let crew: Vec<&Bot> = v.crew.clone();
        self.posts.retain(|b, _| crew.iter().any(|c| c.id == *b));
        // What the builder says of its work. It carries on with the same piece until another one is ordered.
        let mut acts = BTreeMap::new();
        if let (Some(cage), false, None) = (self.spot.cage, self.spot.stands, &self.no) {
            if self.builder.as_ref().is_none_or(|b| !crew.iter().any(|c| c.id == *b)) { (self.builder, self.near) = (self.builder(&crew), false); }
            match self.builder.as_ref().and_then(|b| crew.iter().find(|c| c.id == *b)).copied() {
                None => {}
                Some(b) => {
                    let area = cage.area();
                    let go = Act::Go { to: [area[0][0] - 1, cage.at[1], cage.at[2]], near: 2, high: Some(2) };
                    let build = Act::Build { file: cage.file(false), corner: area[0], area, off: vec![], sum: Some(cage.sum(false)) };
                    let said = |a: &Act| b.work.as_ref().filter(|(j, _)| a.piece().is_some_and(|p| j.ends_with(&p))).map(|(_, h)| (h.is.as_str(), h.why.clone()));
                    if !self.near { match said(&go) { Some(("done", _)) => self.near = true, Some(("stuck", why)) => self.no = Some(format!("no way there: {why}")), _ => {} } }
                    else { match said(&build) { Some(("done", _)) => { self.spot.stands = true; self.watching = true; self.builder = None; } Some(("stuck", why)) => self.no = Some(why), _ => {} } }
                    if !self.spot.stands && self.no.is_none() { acts.insert(b.id.clone(), if self.near { build } else { go }); }
                }
            }
        }
        let strangers = self.strangers(v);
        // With strangers around everybody is wanted, and nobody stands on a post like on a plate.
        self.watching = self.spot.stands && strangers < self.set.strangers.0;
        if self.watching {
            for b in &crew { if self.posts.len() < self.set.keep.min(4) && !self.posts.contains_key(&b.id) && b.knows("go") { let i = [3, 0, 1, 2].into_iter().find(|i| !self.posts.values().any(|p| p == i)).expect("one is free"); self.posts.insert(b.id.clone(), i); } }
            let cage = self.spot.cage.expect("it stands");
            for (b, i) in &self.posts { acts.insert(b.clone(), Act::Go { to: cage.post(*i), near: 0, high: Some(0) }); }
        } else { self.posts.clear(); }
        let n = crew.len();
        for (i, b) in crew.iter().enumerate() { acts.entry(b.id.clone()).or_insert_with(|| self.perch(i, n, v.now)); }
        let what = if self.watching { "waiting at the trap".into() } else if strangers >= self.set.strangers.0 { format!("{strangers} strangers at the trap") } else if self.spot.stands { "holding the trap".into() } else if self.builder.is_some() && self.no.is_none() { "building the trap".into() } else { match (&self.no, self.spot.cage) { (Some(w), _) => format!("circling, no trap: {w}"), (None, Some(_)) => "circling, no trap: nobody has the blocks".into(), _ => "circling, no trap: not a place for one".into() } };
        Plan { stage: Stage::Going(format!("{who} logged out, {what}")), acts, net: vec![] }
    }
}
