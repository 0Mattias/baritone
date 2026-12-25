//! Fly with a player and keep attackers off them.
//!
//! The bots hold places around the player. Somebody who attacks is met before he arrives, by as many bots as can be spared, and
//! they come back as soon as he has turned away: a bot that is lured off guards nobody.
//!
//! Who attacks is the hard part, because a stranger who only passes by must not be hit. So a bot goes for somebody only when he
//! was named, or was seen to hurt the player or a bot. Somebody who only comes close gets a bot flying between.

use crate::{Bot, Job, Plan, Stage, Track, View, search::{Cloud, From}};
use std::collections::{BTreeMap, BTreeSet};
use std::f64::consts::TAU;
use swarm_link::{Act, Vec3};
use swarm_pilot::{Fix, geo::*, meeting};

#[derive(Clone, Debug)]
pub struct Settings {
    /// Whom to protect, by the exact name in `saw`.
    pub ward: String,
    /// Attackers that are known beforehand.
    pub foes: Vec<String>,
    /// Never to be hit, whatever they do.
    pub friends: Vec<String>,
    pub min: usize,
    pub max: usize,
    pub floor: f64,
    pub roof: f64,
    /// How far from the player the places are. For bots that know `guard` it is close enough to hit whoever hits the player.
    pub ring: f64,
    /// How near an attacker has to be to the player for them to leave their places.
    pub out: f64,
    /// How many of those go out to meet an attacker.
    pub chase: usize,
    /// A known attacker is met when he could be there within this many ticks.
    pub soon: f64,
    /// Nobody follows him further from the player than this.
    pub leash: f64,
    /// Go for somebody who comes straight at the player as well, before he has done anything.
    pub wary: bool,
    /// Ticks for the whole job, and how long to look for the player when nobody sees them.
    pub limit: i64,
    pub patience: i64,
    /// Of the players who get out of sight, the share that stays about there instead of going on. Below 0
    /// they are looked for like a runner, to compare with.
    pub about: f64,
}
impl Settings {
    pub fn new(ward: &str) -> Settings { Settings { ward: ward.into(), foes: vec![], friends: vec![], min: 1, max: 8, floor: 64., roof: 320., ring: 3.2, out: 15., chase: 0, soon: 90., leash: 90., wary: false, limit: 72_000, patience: 1200, about: 0.25 } }
}

/// The speed that is reckoned with for somebody who dives at the player.
const DIVE: f64 = 2.3;
/// Ticks after a blow from the player in which a blow back doesn't make an attacker.
const DEFENCE: i64 = 200;

pub struct Escort { pub set: Settings, marked: BTreeSet<String>, /** Whom the player hit, and when last. */ struck: BTreeMap<String, i64>, begun: Option<i64>, slots: BTreeMap<String, usize>, duty: BTreeMap<String, String>, /** For how long somebody has been coming straight at them. */ coming: BTreeMap<String, i64>, cloud: Option<Cloud>, own: BTreeMap<String, String> }

impl Escort {
    pub fn new(set: Settings) -> Escort { let marked = set.foes.iter().cloned().collect(); Escort { set, marked, struck: BTreeMap::new(), begun: None, slots: BTreeMap::new(), duty: BTreeMap::new(), coming: BTreeMap::new(), cloud: None, own: BTreeMap::new() } }
    /// Who counts as an attacker by now.
    pub fn marked(&self) -> impl Iterator<Item = &String> { self.marked.iter() }
}

/// How far under the lowest height they stay beside a player who goes down.
const DEEP: f64 = 40.;

/// Ticks until he can be there, if he dives at them.
fn arrival(foe: Fix, ward: Fix, now: i64) -> f64 { meeting(sub(ward.on(now), foe.on(now)), ward.vel, DIVE.max(len(foe.vel))).unwrap_or(1e4) }

impl Job for Escort {
    fn size(&self) -> (usize, usize) { (self.set.min, self.set.max) }

    fn fits(&self, bot: &Bot, others: &BTreeMap<String, Track>, now: i64) -> Option<f64> {
        if !bot.knows("meet") || !bot.knows("fly") || bot.id == self.set.ward { return None; }
        let me = bot.fix()?.on(now);
        Some(others.get(&self.set.ward).and_then(|t| t.fix()).map_or(0., |f| len(sub(f.on(now), me))))
    }

    fn hurt(&mut self, other: &str, by: &str, ours: bool, now: i64) {
        if by == self.set.ward { self.struck.insert(other.into(), now); return; }
        // Whoever the player went for may defend themselves, and so does armor with thorns.
        if other == self.set.ward && self.struck.get(by).is_some_and(|t| now - t < DEFENCE) { return; }
        // Somebody who hits back at a bot that hit them first is marked already.
        if (other == self.set.ward || ours) && by != self.set.ward && !self.set.friends.iter().any(|f| f == by) { self.marked.insert(by.into()); }
    }

    fn plan(&mut self, v: &View) -> Plan {
        let end = |stage| Plan { stage, acts: BTreeMap::new(), net: vec![] };
        let begun = *self.begun.get_or_insert(v.now);
        if v.now - begun > self.set.limit { return end(Stage::Done("time is up".into())); }
        let (floor, roof) = (self.set.floor + 6., (self.set.roof - 4.).max(self.set.floor + 6.));
        let y = |h: f64| h.clamp(floor, roof);
        let Some(track) = v.others.get(&self.set.ward).filter(|t| t.known() && t.age(v.now) <= 60) else {
            // Out of sight. Look where they should be by now.
            let last = v.others.get(&self.set.ward).and_then(|t| Some((t.fix()?, t.age(v.now))));
            let acts = match last {
                Some((_, age)) if age > self.set.patience => return end(Stage::Off(format!("lost {}", self.set.ward))),
                Some((f, _)) => {
                    let cloud = self.cloud.get_or_insert_with(|| Cloud::new(if self.set.about < 0. { From::Last(f) } else { From::Friend(f, self.set.about) }, v.now));
                    let eyes: Vec<Vec3> = v.crew.iter().filter_map(|b| Some(b.fix()?.on(v.now))).collect();
                    cloud.step(v.now, &eyes, v.far);
                    let h = y(f.at[1]);
                    cloud.acts(v, &v.crew, |_, _| h)
                }
                None => v.crew.iter().filter_map(|b| Some((b.id.clone(), Act::Fly { at: b.fix()?.at, vel: [0.; 3], from: v.now }))).collect(),
            };
            return Plan { stage: Stage::Waiting(format!("nobody sees {}", self.set.ward)), acts, net: vec![] };
        };
        self.cloud = None;
        let ward = track.fix().expect("known");
        let here = ward.on(v.now);
        let at = |b: &Bot| b.fix().map_or(here, |f| f.on(v.now));
        // Beside a player who flies lower or higher than that, they do too. From up there they could hit nobody. But nobody
        // follows them into the void.
        let y = |h: f64| h.clamp(floor.min((here[1] - 1.).max(floor - DEEP)), roof.max(here[1] + 1.));
        let falls = here[1] + 10. * ward.vel[1].min(0.) < floor - DEEP;
        let vel = if falls { [ward.vel[0], 0., ward.vel[2]] } else { ward.vel };

        // Who is about, and who of them is up to something.
        let mut foes: Vec<(f64, &String, Fix)> = vec![];
        let mut near: Vec<(f64, &String, Fix)> = vec![];
        self.coming.retain(|n, _| v.others.get(n).is_some_and(|t| t.age(v.now) <= 20));
        for (n, t) in v.others.iter().filter(|(n, t)| **n != self.set.ward && !self.set.friends.contains(n) && t.known() && t.age(v.now) <= 40) {
            let f = t.fix().expect("known");
            let (d, soon) = (sub(here, f.on(v.now)), arrival(f, ward, v.now));
            let w = sub(f.vel, ward.vel);
            // Without a turn he would come this close, this soon.
            let k = (dot(d, w) / dot(w, w).max(1e-6)).max(0.);
            let straight = k < 80. && len(sub(d, mul(w, k))) < 8. && dot(w, unit(d)) > 0.4;
            if straight { self.coming.entry(n.clone()).or_insert(v.now); } else if len(d) > 12. { self.coming.remove(n); }
            if self.set.wary && self.coming.get(n).is_some_and(|s| v.now - s >= 15) && len(d) < 60. { self.marked.insert(n.clone()); }
            if self.marked.contains(n) { foes.push((soon, n, f)); } else if len(d) < 80. { near.push((soon, n, f)); }
        }
        foes.sort_by(|a, b| a.0.total_cmp(&b.0));
        near.sort_by(|a, b| a.0.total_cmp(&b.0));

        // Whoever attacks has to come to within an arm's length of them, and the bots are there already. With `chase` some go
        // out to meet him as well.
        self.duty.retain(|b, f| v.crew.iter().any(|c| c.id == *b) && foes.iter().any(|x| x.1 == f));
        let near_him = |f: &Fix| len(sub(f.on(v.now), here));
        let met: Vec<&(f64, &String, Fix)> = foes.iter().filter(|(soon, n, f)| {
            let on = self.duty.values().any(|d| d == *n);
            let going = dot(sub(f.vel, ward.vel), unit(sub(f.on(v.now), here)));
            *soon < if on { 1.5 } else { 1. } * self.set.soon && near_him(f) < self.set.leash * if on { 1.3 } else { 1. } && !(going > 0.5 && near_him(f) > 30.)
        }).collect();
        let mut duty = BTreeMap::new();
        let mut free: Vec<&&Bot> = v.crew.iter().collect();
        // Those who can stay close stay close. The others can only go for him.
        let close = v.crew.iter().all(|b| b.knows_well("guard"));
        let out = if close { self.set.chase.min(free.len().saturating_sub(2)) } else { free.len() };
        'all: loop {
            if met.is_empty() { break; }
            for (_, n, f) in &met {
                if duty.len() >= out { break 'all; }
                let trip = |b: &Bot| { let d = len(sub(f.on(v.now), at(b))); if self.duty.get(&b.id).is_some_and(|x| x == *n) { d * 0.7 - 4. } else { d } };
                let i = (0..free.len()).min_by(|a, b| trip(free[*a]).total_cmp(&trip(free[*b]))).expect("not empty");
                duty.insert(free.remove(i).id.clone(), (*n).clone());
            }
        }
        self.duty = duty;

        let mut acts = BTreeMap::new();
        let mut net = vec![];
        for b in &v.crew { if let Some(n) = self.duty.get(&b.id) { let f = met.iter().find(|m| m.1 == n).expect("met").2; acts.insert(b.id.clone(), Act::Meet { other: n.clone(), at: f.at, vel: f.vel, from: f.t, alone: false }); } }
        if close {
            let names: Vec<String> = foes.iter().map(|f| f.1.clone()).collect();
            // Which way each of them will come from, the first one first.
            let mut from: Vec<Vec3> = foes.iter().filter(|(soon, _, f)| *soon < 1.6 * self.set.soon && near_him(f) < 1.5 * self.set.leash).map(|(_, _, f)| unit(sub(f.on(v.now + 4), ward.on(v.now + 4)))).collect();
            from.extend(near.iter().filter(|n| len(sub(n.2.on(v.now), here)) < 50.).map(|(_, _, f)| unit(sub(f.on(v.now), here))));
            let n = free.len();
            let places: Vec<Vec3> = (0..n).map(|i| {
                let a = ward.vel[2].atan2(ward.vel[0]) + (i as f64 + 0.5) * TAU / n.max(1) as f64;
                let round = [a.cos(), if i % 2 == 0 { 0.4 } else { -0.2 }, a.sin()];
                // Half of them on the way he comes, or all but one when it's nearly time. Never all of them.
                let turn = from.len().max(1);
                if from.is_empty() || i + 1 == n && n > 1 { return mul(unit(round), self.set.ring); }
                let u = from[i % turn];
                let across = unit(if u[1].abs() > 0.9 { [1., 0., 0.] } else { [-u[2], 0., u[0]] });
                let k = (i / turn) as f64;
                mul(unit(add(u, mul(across, if k as i64 % 2 == 0 { 0.35 } else { -0.35 } * k.ceil()))), self.set.ring)
            }).collect();
            // Everybody gets one of them for his own, so that not all go for the same one.
            let pressing: Vec<&String> = foes.iter().filter(|(_, _, f)| near_him(f) < 2.5 * self.set.out).map(|f| f.1).collect();
            // The shortest ways, so that nobody changes sides for nothing.
            let mut open: Vec<usize> = (0..n).collect();
            let mut mine: BTreeMap<String, String> = BTreeMap::new();
            while !free.is_empty() {
                let (i, k) = (0..free.len()).flat_map(|i| (0..open.len()).map(move |k| (i, k))).min_by(|a, b| { let c = |x: &(usize, usize)| len(sub(add(here, places[open[x.1]]), at(free[x.0]))); c(a).total_cmp(&c(b)) }).expect("as many places as bots");
                let (b, place) = (free.remove(i), add(here, places[open.remove(k)]));
                let place = [place[0], y(place[1]), place[2]];
                net.push(place);
                let mut names = names.clone();
                if !pressing.is_empty() {
                    // The nearest one whom the fewest others have.
                    let least = pressing.iter().map(|n| mine.values().filter(|m| m == n).count()).min().expect("not empty");
                    let own = pressing.iter().filter(|n| mine.values().filter(|m| m == *n).count() == least).min_by(|a, c| { let d = |n: &&&String| foes.iter().find(|f| f.1 == **n).map_or(1e9, |f| len(sub(f.2.on(v.now), at(b))) * if self.own.get(&b.id) == Some(**n) { 0.6 } else { 1. }); d(a).total_cmp(&d(c)) }).expect("not empty");
                    mine.insert(b.id.clone(), (*own).clone());
                    names.sort_by_key(|n| n != *own);
                }
                acts.insert(b.id.clone(), if falls || len(sub(place, at(b))) > 40. { b.go(place, vel, v.now) } else { Act::Guard { other: self.set.ward.clone(), off: sub(place, here), at: ward.at, vel: ward.vel, from: ward.t, foes: names, out: self.set.out } });
            }
            self.own = mine;
        }
        // One between them and each stranger who comes close.
        for (_, _, f) in near.iter().take(if close { 0 } else { free.len().saturating_sub(1) }) {
            let d = sub(f.on(v.now), here);
            let p = add(here, mul(unit(d), 9f64.min(len(d) / 2.)));
            let i = (0..free.len()).min_by(|a, b| len(sub(p, at(free[*a]))).total_cmp(&len(sub(p, at(free[*b]))))).expect("counted");
            let b = free.remove(i);
            net.push(p);
            acts.insert(b.id.clone(), self.place(b, at(b), p, vel, v.now, &y));
        }
        // The others all round, each where it was before.
        self.slots.retain(|b, _| v.crew.iter().any(|c| c.id == *b));
        for b in &v.crew { if !self.slots.contains_key(&b.id) { let i = (0..).find(|i| !self.slots.values().any(|s| s == i)).expect("endless"); self.slots.insert(b.id.clone(), i); } }
        let wide = self.set.ring.max(9.);
        let n = v.crew.len().max(1) as f64;
        let head = ward.vel[2].atan2(ward.vel[0]);
        for b in free {
            let a = head + (self.slots[&b.id] as f64 + 0.5) * TAU / n;
            let up = if self.slots[&b.id] % 2 == 0 { 0.5 } else { -0.2 };
            let p = add(here, mul([a.cos(), up, a.sin()], wide));
            net.push(p);
            acts.insert(b.id.clone(), self.place(b, at(b), p, vel, v.now, &y));
        }
        let what = if self.duty.is_empty() { format!("flying with {}", self.set.ward) } else { format!("keeping {} off {}", met.iter().map(|m| m.1.as_str()).collect::<Vec<_>>().join(" and "), self.set.ward) };
        Plan { stage: Stage::Going(what), acts, net }
    }
}

impl Escort {
    /// To a place that moves with the player. From far behind that takes more speed than fireworks give.
    fn place(&self, b: &Bot, me: Vec3, p: Vec3, vel: Vec3, now: i64, y: &dyn Fn(f64) -> f64) -> Act {
        let p = [p[0], y(p[1]), p[2]];
        if len(sub(p, me)) > 40. { b.go(p, vel, now) } else { Act::Fly { at: p, vel, from: now } }
    }
}
