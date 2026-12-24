//! Take somebody out in the air. This is what the bots know together: who hits when, who stays out, and what to try next.
//!
//! A single bot decides how it flies, see `swarm_pilot::strike`. It says when it will hit and how hard, and this puts those
//! hits in an order that hurts most. Somebody who was hit is safe for half a second, but not from a bigger blow. So either the
//! next one comes half a second later, or it is bigger and comes at once: that also gets past a totem, before the next one is in hand.
use crate::{Bot, Job, Plan, Stage, Track, View};
use std::collections::BTreeMap;
use swarm_link::{Act, Vec3};
use swarm_pilot::{Fix, geo::*, rules::{self, FLYING}};

/// How the bots share out the work.
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord)]
pub struct Play {
    /// How many come down together, the smaller blows first and the bigger ones right after. With 1 everybody comes as soon as he can,
    /// but not while the target is safe.
    pub group: u8,
    /// Of ten bots, how many stay at its side with a sword and slow it down.
    pub hold: u8,
}
pub const PLAYS: [Play; 5] = [Play { group: 1, hold: 3 }, Play { group: 1, hold: 0 }, Play { group: 2, hold: 3 }, Play { group: 3, hold: 5 }, Play { group: 1, hold: 6 }];

#[derive(Clone, Debug)]
pub struct Settings {
    /// The players to take out, by their exact names, in this order. Nobody else is ever hit.
    pub targets: Vec<String>,
    /// Never these, whatever `targets` says.
    pub friends: Vec<String>,
    pub min: usize, pub max: usize,
    pub limit: i64,
    /// For how long after it was last seen they still go where it should be.
    pub trust: i64,
    /// A bot below this much health, with what an apple adds, stays out until it has `well` again.
    pub hurt: f64, pub well: f64,
    pub shoot: bool,
    /// Which plays it may choose from.
    pub plays: Vec<Play>,
    /// Ticks after which a play that did less than the others may be left.
    pub learn: i64,
    /// Between two blows of a group.
    pub beat: i64,
}
impl Settings { pub fn new(targets: &[&str]) -> Self { Settings { targets: targets.iter().map(|t| t.to_string()).collect(), friends: vec![], min: 1, max: 8, limit: 6000, trust: 350, hurt: 10., well: 18., shoot: true, plays: PLAYS.to_vec(), learn: 160, beat: 2 } } }

/// What is known of a target beyond its place.
#[derive(Clone, Debug, Default)]
pub struct Foe { pub hurt: Option<i64>, pub blow: f64, pub pops: u32, pub over: Option<String>, pub hp: Option<f64> }

#[derive(Clone, Copy, Debug, Default)]
struct Score { ticks: f64, gain: f64 }

pub struct Fight { pub set: Settings, begun: Option<i64>, foes: BTreeMap<String, Foe>, resting: Vec<String>, holding: Vec<String>, waits: BTreeMap<String, Vec3>, play: usize, since: i64, last: i64, scores: Vec<Score>, pub log: Vec<(i64, Play)> }

impl Fight {
    pub fn new(set: Settings) -> Self { let n = set.plays.len(); Fight { set, begun: None, foes: BTreeMap::new(), resting: vec![], holding: vec![], waits: BTreeMap::new(), play: 0, since: 0, last: 0, scores: vec![Score::default(); n], log: vec![] } }
    fn end(stage: Stage) -> Plan { Plan { stage, acts: BTreeMap::new(), net: vec![] } }
    pub fn play(&self) -> Play { self.set.plays[self.play] }
    /// What came of the play so far: a totem or a kill counts most, a hit a little, a lost bot against it.
    pub fn gain(&mut self, by: f64) { self.scores[self.play].gain += by; }

    /// Stays with what works, and looks at the others when it doesn't.
    fn choose(&mut self, now: i64) {
        let dt = (now - self.last).clamp(0, 20) as f64;
        self.last = now;
        self.scores[self.play].ticks += dt;
        if self.set.plays.len() < 2 || now - self.since < self.set.learn { return; }
        // Half forgotten after 20 seconds, because the target learns as well.
        for s in &mut self.scores { let k = 0.5f64.powf((now - self.since) as f64 / 400.); s.gain *= k; s.ticks *= k; }
        let all: f64 = self.scores.iter().map(|s| s.ticks).sum::<f64>().max(1.);
        let worth = |s: &Score| (s.gain + 0.6) / (s.ticks + 120.) + 0.002 * (all.ln().max(1.) / (s.ticks + 20.) * 100.).sqrt();
        let best = (0..self.scores.len()).max_by(|a, b| worth(&self.scores[*a]).total_cmp(&worth(&self.scores[*b]))).unwrap_or(0);
        if best != self.play { self.play = best; self.log.push((now, self.set.plays[best])); }
        self.since = now;
    }

    fn wait(&mut self, v: &View, why: String) -> Plan {
        let mut acts = BTreeMap::new();
        for b in &v.crew { let Some(f) = b.fix() else { continue }; acts.insert(b.id.clone(), Act::Fly { at: *self.waits.entry(b.id.clone()).or_insert(f.at), vel: [0.; 3], from: v.now }); }
        Plan { stage: Stage::Waiting(why), acts, net: vec![] }
    }
}

impl Job for Fight {
    fn size(&self) -> (usize, usize) { (self.set.min, self.set.max) }
    fn fits(&self, bot: &Bot, others: &BTreeMap<String, Track>, now: i64) -> Option<f64> {
        if !bot.can.iter().any(|c| c == "strike") { return None; }
        let me = bot.fix()?.on(now);
        Some(self.set.targets.iter().filter_map(|t| others.get(t)?.fix()).map(|f| len(sub(f.on(now), me))).fold(1e5, f64::min))
    }
    fn touched(&mut self, bot: &str, other: &str, now: i64) {
        let f = self.foes.entry(other.into()).or_default();
        f.hurt = Some(now);
        let _ = bot;
        self.gain(0.25);
    }
    fn told(&mut self, foe: &swarm_link::Foe, now: i64) {
        let f = self.foes.entry(foe.other.clone()).or_default();
        let new = foe.pops.saturating_sub(f.pops);
        f.pops = f.pops.max(foe.pops);
        f.hp = foe.hp.map(|h| h as f64);
        if let Some(t) = foe.hurt && f.hurt.is_none_or(|h| t > h) { f.hurt = Some(t); }
        if foe.blow > 0. { f.blow = foe.blow as f64; }
        if new > 0 { self.gain(new as f64); }
        let _ = now;
    }
    fn gone(&mut self, g: &swarm_link::Gone, _now: i64) { if self.set.targets.contains(&g.other) && (g.how == "died" || g.how == "left") { self.foes.entry(g.other.clone()).or_default().over = Some(g.how.clone()); if g.how == "died" { self.gain(2.); } } }
    fn back(&mut self, other: &str, _now: i64) { if let Some(f) = self.foes.get_mut(other) { *f = Foe::default(); } }

    fn plan(&mut self, v: &View) -> Plan {
        let begun = *self.begun.get_or_insert(v.now);
        let left: Vec<String> = self.set.targets.iter().filter(|t| !self.set.friends.contains(t) && !v.others.is_empty() && self.foes.get(*t).is_none_or(|f| f.over.is_none())).cloned().collect();
        if left.is_empty() && !v.others.is_empty() { let how = self.set.targets.iter().filter_map(|t| self.foes.get(t)?.over.clone()).next().unwrap_or_default(); return Self::end(Stage::Done(if how == "left" { "it left the server".into() } else { "taken out".into() })); }
        if v.now - begun > self.set.limit { return Self::end(Stage::Off("took too long".into())); }
        if v.crew.len() < self.set.min { return self.wait(v, format!("{} bots, needs {}", v.crew.len(), self.set.min)); }
        // All on one: whoever is nearest to most of them.
        let near = |f: &Fix| v.crew.iter().filter_map(|b| b.fix()).map(|b| len(sub(b.on(v.now), f.on(v.now))).min(400.)).sum::<f64>() / v.crew.len() as f64;
        let known: Vec<(String, Fix, f64)> = left.iter().filter_map(|t| { let k = v.others.get(t).filter(|t| t.known() && t.age(v.now) <= self.set.trust)?; let f = swarm_pilot::soar::lost(k.fix()?, v.now); let c = near(&f) + self.foes.get(t).map_or(0., |x| -30. * x.pops as f64); Some((t.clone(), f, c)) }).collect();
        let Some((target, fix, _)) = known.iter().min_by(|a, b| a.2.total_cmp(&b.2)).cloned() else { return self.wait(v, "nobody sees it".into()) };
        self.waits.clear();
        self.choose(v.now);

        let foe = self.foes.get(&target).cloned().unwrap_or_default();
        // What takes it out, or a totem from it, with some to spare.
        let need = rules::blow_for(foe.hp.unwrap_or(30.).max(9.) + 3., FLYING, true).clamp(30., 75.);

        // Who is fit.
        for b in &v.crew {
            let Some(s) = &b.state else { continue };
            let (hp, fit) = (s.hp as f64 + s.fit.as_ref().map_or(0., |f| f.extra as f64), s.fit.clone().unwrap_or_default());
            let out = self.resting.contains(&b.id);
            let bare = fit.totems == 0;
            if !out && hp < if bare { self.set.hurt + 6. } else { self.set.hurt } && fit.apples > 0 { self.resting.push(b.id.clone()); }
            if out && (hp >= self.set.well || fit.apples == 0) { self.resting.retain(|x| *x != b.id); }
        }
        // Never all at the same time out of it.
        while !self.resting.is_empty() && self.resting.len() * 2 > v.crew.len() { self.resting.remove(0); }

        // Who stays at its side: whoever is nearest and not high above it. Once there, he keeps at it.
        let fit: Vec<&Bot> = v.crew.iter().filter(|b| !self.resting.contains(&b.id)).copied().collect();
        let want = if fit.len() < 2 { 0 } else { ((fit.len() * self.play().hold as usize) as f64 / 10.).round().min(fit.len() as f64 - 1.) as usize };
        let here = fix.on(v.now);
        let mut cost: Vec<(f64, String)> = fit.iter().filter_map(|b| { let d = sub(b.fix()?.on(v.now), here); Some((len(d) + 0.7 * d[1].max(0.) - if self.holding.contains(&b.id) { 12. } else { 0. }, b.id.clone())) }).collect();
        cost.sort_by(|a, b| a.0.total_cmp(&b.0));
        self.holding = cost.into_iter().take(want).map(|c| c.1).collect();

        // When everybody would hit.
        let mut ready: Vec<(i64, f64, &Bot)> = v.crew.iter().filter(|b| !self.resting.contains(&b.id) && !self.holding.contains(&b.id)).filter_map(|b| { let f = b.state.as_ref()?.fit.as_ref()?; Some((f.eta?, f.blow as f64, *b)) }).filter(|r| r.0 >= v.now - 2).collect();
        ready.sort_by_key(|r| r.0);
        let mut due: BTreeMap<String, i64> = BTreeMap::new();
        let free = foe.hurt.map_or(i64::MIN / 2, |h| h + rules::SAFE);
        let group = self.play().group as usize;
        let mut from = free;
        let mut k = 0;
        while k < ready.len() {
            // Those that come within a second or so of the first go together.
            let first = ready[k].0;
            let mut g: Vec<(i64, f64, &Bot)> = ready[k..].iter().take(group).take_while(|r| r.0 - first < 26).cloned().collect();
            k += g.len();
            let last = g.iter().map(|r| r.0).max().unwrap_or(first).max(from);
            g.sort_by(|a, b| a.1.total_cmp(&b.1));
            for (i, r) in g.iter().enumerate() { due.insert(r.2.id.clone(), last + i as i64 * self.set.beat); }
            from = last + (g.len() as i64 - 1) * self.set.beat + rules::SAFE;
        }
        let acts = v.crew.iter().map(|b| {
            let role = if self.resting.contains(&b.id) { "rest" } else if self.holding.contains(&b.id) { "hold" } else { "strike" };
            (b.id.clone(), Act::Strike { other: target.clone(), at: fix.at, vel: fix.vel, from: fix.t, role: role.into(), due: due.get(&b.id).copied().unwrap_or(free.max(0)), need: need as f32, shoot: self.set.shoot })
        }).collect();
        Plan { stage: Stage::Going(format!("fighting {target}")), acts, net: vec![] }
    }
}
