//! The kinds of work. Each is a `Job` of the swarm planner, which numbers the orders, notices who fell silent and sends down
//! who is worn out. The intercept is the planner's own and is only wrapped here.

use crate::goal::Shape;
use crate::place::Place;
use std::collections::{BTreeMap, BTreeSet};
use std::f64::consts::{PI, TAU};
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};
use swarm_link::{Act, Vec3};
use swarm_pilot::{Fix, geo::*};
use swarm_planner::{Bot, Job, Plan, Stage, Track, View};

/// How high the ground is somewhere, when that is known. Real bots don't say yet, the made-up sky does.
pub type Ground = Arc<dyn Fn(f64, f64) -> f64 + Send + Sync>;

/// Height for a flight when nothing is known about the ground.
pub const HIGH: f64 = 200.;
/// Room under a bot that circles, and over anything in the way.
const ROOM: f64 = 45.;

/// Who works on a job, and where it means them to be. The fleet changes the crew, the job reads it, and the other way round
/// for the places.
#[derive(Clone, Default)]
pub struct Shared(Arc<Mutex<Inner>>);
#[derive(Default)]
pub struct Inner {
    pub crew: BTreeSet<String>,
    /// Where each bot is meant to end up.
    pub places: BTreeMap<String, Vec3>,
    /// How it went, once the work itself is over. The bots then circle until they get something else to do.
    pub over: Option<Stage>,
}
impl Shared {
    pub fn new(crew: impl IntoIterator<Item = String>) -> Shared { Shared(Arc::new(Mutex::new(Inner { crew: crew.into_iter().collect(), ..Inner::default() }))) }
    pub fn lock(&self) -> MutexGuard<'_, Inner> { self.0.lock().unwrap_or_else(PoisonError::into_inner) }
}

/// The highest ground within a few blocks of the way from `a` to `b`.
pub fn highest(ground: &Ground, a: Vec3, b: Vec3) -> f64 {
    let far = (b[0] - a[0]).hypot(b[2] - a[2]);
    let n = (far / 12.).ceil().max(1.) as usize;
    let side = if far > 1. { [-(b[2] - a[2]) / far * 14., (b[0] - a[0]) / far * 14.] } else { [14., 0.] };
    (0..=n).flat_map(|i| {
        let k = i as f64 / n as f64;
        let (x, z) = (a[0] + (b[0] - a[0]) * k, a[2] + (b[2] - a[2]) * k);
        [-1., 0., 1.].map(|s| ground(x + side[0] * s, z + side[1] * s))
    }).fold(f64::MIN, f64::max)
}

/// Whether its Baritone can be sent further than it can see. Older ones say what they know, and this isn't among it.
pub(crate) fn travels(b: &Bot) -> bool { b.can.iter().any(|c| c == "travel") }

/// Circle at a point.
pub(crate) fn wait_at(at: Vec3, now: i64) -> Act { Act::Fly { at, vel: [0.; 3], from: now } }

/// A place to circle at or near `at` that none of these have. Bots go round theirs 12 blocks out, so two that would meet there
/// wait one above the other.
fn own_place<'a>(at: Vec3, taken: impl Iterator<Item = &'a Vec3> + Clone) -> Vec3 {
    let mut at = at;
    while taken.clone().any(|t| (t[0] - at[0]).hypot(t[2] - at[2]) < 24. && (t[1] - at[1]).abs() < 10.) { at[1] += 10.; }
    at
}

/// Where bots circle that are to stay where they are: each at its own place, off the ground.
#[derive(Default)]
struct Rest { places: BTreeMap<String, Vec3> }
impl Rest {
    /// Who stands on the ground stays there and gets no act.
    /// `crew` are all that work on it. `v.crew` leaves out who is silent just now, and that one keeps its place.
    fn acts(&mut self, v: &View, crew: &BTreeSet<String>, ground: Option<&Ground>) -> BTreeMap<String, Act> {
        self.places.retain(|id, _| crew.contains(id));
        for b in &v.crew {
            let Some(s) = b.state.as_ref().filter(|s| s.gliding) else { continue };
            if self.places.contains_key(&b.id) { continue; }
            let floor = ground.map_or(f64::MIN, |g| highest(g, s.p, add(s.p, mul(s.v, 20.))) + ROOM);
            let at = own_place([s.p[0], s.p[1].max(floor), s.p[2]], self.places.values());
            self.places.insert(b.id.clone(), at);
        }
        self.places.iter().map(|(id, p)| (id.clone(), wait_at(*p, v.now))).collect()
    }
}

// ---- go to -----------------------------------------------------------------------------------------

/// To a place, each bot to its own circle round it, and stay there.
///
/// Who can travel gets the place itself and finds the way there with Baritone's own pathfinder. Others are led over what lies
/// ahead, as far as the ground is known.
pub struct Goto { pub shared: Shared, to: Vec3, ground: Option<Ground>, given: Option<f64>, slots: BTreeMap<String, Vec3>, place: Option<Place>, /** Since when nobody has heard of one. */ quiet: BTreeMap<String, i64> }
impl Goto {
    /// `place` is where everybody of the crew is, if they say.
    pub fn new(shared: Shared, x: f64, z: f64, height: Option<f64>, ground: Option<Ground>, place: Option<Place>) -> Goto {
        if place.as_ref().is_some_and(|p| p.roof) {
            // Somewhere between the floor and the roof. The pathfinder looks for a place to land from there.
            return Goto { shared, to: [x, height.unwrap_or(64.).clamp(8., 118.), z], ground: None, given: height, slots: BTreeMap::new(), place, quiet: BTreeMap::new() };
        }
        let y = height.unwrap_or_else(|| ground.as_ref().map_or(HIGH, |g| highest(g, [x - 40., 0., z], [x + 40., 0., z]) + ROOM));
        Goto { shared, to: [x, y, z], ground, given: height, slots: BTreeMap::new(), place, quiet: BTreeMap::new() }
    }
}
/// Bots circle 12 blocks round their point. This far apart, their circles don't touch.
const APART: f64 = 38.;

/// Ticks that the others wait for one that is silent, before they are there without it.
const PATIENCE: i64 = 400;

/// Shares out places so that the ones furthest from everybody are taken first by whoever is nearest.
fn deal(bots: &[(String, Vec3)], places: &[Vec3]) -> BTreeMap<String, Vec3> {
    let mut left: Vec<&(String, Vec3)> = bots.iter().collect();
    let mut out = BTreeMap::new();
    let mut order: Vec<&Vec3> = places.iter().collect();
    let middle = mul(bots.iter().fold([0.; 3], |a, b| add(a, b.1)), 1. / bots.len().max(1) as f64);
    order.sort_by(|a, b| len(sub(**b, middle)).total_cmp(&len(sub(**a, middle))));
    for p in order {
        let Some(i) = (0..left.len()).min_by(|a, b| len(sub(left[*a].1, *p)).total_cmp(&len(sub(left[*b].1, *p)))) else { break };
        out.insert(left.remove(i).0.clone(), *p);
    }
    out
}

impl Job for Goto {
    fn size(&self) -> (usize, usize) { (1, self.shared.lock().crew.len()) }
    fn fits(&self, bot: &Bot, _: &BTreeMap<String, Track>, _: i64) -> Option<f64> { (self.shared.lock().crew.contains(&bot.id) && bot.knows("fly")).then_some(0.) }
    fn plan(&mut self, v: &View) -> Plan {
        let here: Vec<(String, Vec3)> = v.crew.iter().filter_map(|b| Some((b.id.clone(), b.fix()?.at))).collect();
        if here.is_empty() { return Plan { stage: Stage::Waiting("nobody is there to go".into()), acts: BTreeMap::new(), net: vec![] }; }
        // The places stay the same while the same bots are on it, or everybody would turn round and look for a way from the
        // start each time. One that is only silent is still on it.
        let crew = self.shared.lock().crew.clone();
        if self.slots.keys().any(|id| !crew.contains(id)) || here.iter().any(|(id, _)| !self.slots.contains_key(id)) {
            let n = here.len();
            let out = if n == 1 { 0. } else { APART / 2. / (PI / n as f64).sin() };
            let turn = here.iter().map(|(_, p)| sub(*p, self.to)).fold([0.; 3], add);
            let turn = turn[2].atan2(turn[0]);
            let places: Vec<Vec3> = (0..n).map(|i| { let a = turn + i as f64 * TAU / n as f64; let (x, z) = (self.to[0] + out * a.cos(), self.to[2] + out * a.sin()); [x, self.level(x, z), z] }).collect();
            self.slots = deal(&here, &places);
        }
        let mut acts = BTreeMap::new();
        let mut there = 0;
        let roof = self.place.as_ref().is_some_and(|p| p.roof);
        for (id, p) in &here {
            if let Some(b) = v.crew.iter().find(|b| b.id == *id && travels(b)) {
                let to = self.slots[id];
                let s = b.state.as_ref();
                let near = (to[0] - p[0]).hypot(to[2] - p[2]) < if roof { 150. } else { 45. };
                // Under a roof it lands within sight of the place. On open land it circles there.
                if near && (!roof || s.is_some_and(|s| !s.gliding && s.trip.as_deref() == Some("down"))) { there += 1; }
                acts.insert(id.clone(), Act::Travel { to, land: roof, dim: self.place.as_ref().map(|p| p.dim.clone()) });
                continue;
            }
            let slot = self.slots[id];
            let flat = [slot[0] - p[0], 0., slot[2] - p[2]];
            let far = len(flat);
            if far < 45. { there += 1; }
            // Over what lies ahead first, and down to the place at the end.
            let at = if far > 160. {
                let next = add(*p, mul(unit(flat), 150.));
                let over = self.ground.as_ref().map_or(slot[1], |g| highest(g, *p, add(*p, mul(unit(flat), far.min(420.)))) + ROOM);
                [next[0], over.max(slot[1]), next[2]]
            } else { slot };
            acts.insert(id.clone(), wait_at(at, v.now));
        }
        self.shared.lock().places = self.slots.clone();
        // Nobody knows about one that is silent. It is waited for, but not for ever.
        self.quiet.retain(|id, _| crew.contains(id) && !here.iter().any(|(b, _)| b == id));
        for id in crew.iter().filter(|id| !here.iter().any(|(b, _)| b == *id)) { self.quiet.entry(id.clone()).or_insert(v.now); }
        let lost: Vec<&str> = self.quiet.iter().filter(|(_, since)| v.now - **since > PATIENCE).map(|(id, _)| id.as_str()).collect();
        let without = if lost.is_empty() { String::new() } else { format!(", without {}", lost.join(" and ")) };
        let all = here.len() + self.quiet.len() - lost.len();
        if roof && there == all { return Plan { stage: Stage::Done(format!("there, on the ground{without}")), acts, net: vec![] }; }
        let stage = if there == all { format!("there, circling{without}") } else if all == 1 { "on the way".into() } else { format!("{there} of {all} there") };
        Plan { stage: Stage::Going(stage), acts, net: vec![] }
    }
}
impl Goto {
    fn level(&self, x: f64, z: f64) -> f64 {
        // A height somebody asked for is kept, whatever is there.
        if self.given.is_some() { return self.to[1]; }
        self.ground.as_ref().map_or(self.to[1], |g| self.to[1].max(highest(g, [x - 20., 0., z], [x + 20., 0., z]) + ROOM))
    }
}

// ---- follow ----------------------------------------------------------------------------------------

/// Stay with another player, or with one of the bots.
pub struct Follow { pub shared: Shared, whom: String, shape: Shape, ground: Option<Ground>, lead: Lead, order: Vec<String>, heading: Option<Vec3>, last: Option<Fix>, rest: Rest }
/// Where a leader that is one of the bots is. The planner shows a job only its own crew and strangers.
pub type Lead = Arc<Mutex<BTreeMap<String, Fix>>>;

impl Follow {
    pub fn new(shared: Shared, whom: &str, shape: Shape, ground: Option<Ground>, lead: Lead) -> Follow { Follow { shared, whom: whom.into(), shape, ground, lead, order: vec![], heading: None, last: None, rest: Rest::default() } }
}

/// The place of number `i` of `n`, seen from the leader: forward, up and to the right.
pub fn slot(shape: Shape, i: usize, n: usize) -> [f64; 3] {
    let k = (i / 2 + 1) as f64;
    let side = if i.is_multiple_of(2) { 1. } else { -1. };
    match shape {
        Shape::Wedge => [-11. * k, 2. * k, side * 11. * k],
        Shape::Line => [-3., 2., side * 13. * k],
        Shape::Trail => [-13. * (i + 1) as f64, 1.5 * (i + 1) as f64, 0.],
        Shape::Ring => { let a = i as f64 * TAU / n as f64 + PI; [22. * a.cos(), 4., 22. * a.sin()] }
    }
}

impl Job for Follow {
    fn size(&self) -> (usize, usize) { (1, self.shared.lock().crew.len()) }
    fn fits(&self, bot: &Bot, _: &BTreeMap<String, Track>, _: i64) -> Option<f64> { (self.shared.lock().crew.contains(&bot.id) && bot.knows("fly")).then_some(0.) }
    fn plan(&mut self, v: &View) -> Plan {
        let crew = self.shared.lock().crew.clone();
        let seen = v.others.get(&self.whom).filter(|t| t.age(v.now) <= 40).and_then(Track::fix);
        let own = self.lead.lock().unwrap_or_else(PoisonError::into_inner).get(&self.whom).copied().filter(|f| v.now - f.t <= 40);
        let Some(f) = seen.or(own) else {
            // The last place is still the best guess, so look there, for whoever is out of sight and not only just gone.
            let mut acts = self.rest.acts(v, &crew, self.ground.as_ref());
            if let Some(l) = self.last {
                for (i, b) in v.crew.iter().enumerate() {
                    let a = i as f64 * TAU / v.crew.len() as f64;
                    let p = add(l.on(l.t + 40), [60. * a.cos(), 25., 60. * a.sin()]);
                    let floor = self.ground.as_ref().map_or(f64::MIN, |g| highest(g, add(p, [-20., 0., 0.]), add(p, [20., 0., 0.])) + ROOM);
                    acts.insert(b.id.clone(), wait_at([p[0], p[1].max(floor), p[2]], v.now));
                }
            }
            let why = match self.last { Some(l) => format!("lost sight of {} {} s ago, looking", self.whom, (v.now - l.t) / 20), None => format!("nobody sees {}", self.whom) };
            self.shared.lock().places.clear();
            return Plan { stage: Stage::Waiting(why), acts, net: vec![] };
        };
        self.last = Some(f);
        self.rest = Rest::default();
        // Numbers are kept, so that nobody swaps places when somebody leaves; the ones behind move up.
        self.order.retain(|id| v.crew.iter().any(|b| b.id == *id));
        for b in &v.crew { if !self.order.contains(&b.id) { self.order.push(b.id.clone()); } }
        let n = self.order.len();
        let fast = f.vel[0].hypot(f.vel[2]);
        let (mut acts, mut places, mut near) = (BTreeMap::new(), BTreeMap::new(), 0);
        let here = f.on(v.now);
        // The formation turns gently. A leader that circles would otherwise whip the last one round.
        if fast > 0.3 { let to = unit([f.vel[0], 0., f.vel[2]]); self.heading = Some(self.heading.map_or(to, |h| unit(add(mul(h, 0.6), mul(to, 0.4))))); }
        for (i, id) in self.order.iter().enumerate() {
            let slow = fast <= 0.3;
            let at = if slow {
                let a = i as f64 * TAU / n as f64;
                let out = if n == 1 { 0. } else { APART / 2. / (PI / n as f64).sin() };
                add(here, [out * a.cos(), 28., out * a.sin()])
            } else {
                let (h, s) = (self.heading.unwrap_or([1., 0., 0.]), slot(self.shape, i, n));
                add(here, [h[0] * s[0] - h[2] * s[2], s[1], h[2] * s[0] + h[0] * s[2]])
            };
            let me = v.crew.iter().find(|b| b.id == *id).and_then(|b| b.fix()).map(|b| b.on(v.now));
            if me.is_some_and(|m| len(sub(m, at)) < if slow { 45. } else { 25. }) { near += 1; }
            places.insert(id.clone(), at);
            acts.insert(id.clone(), if slow { wait_at(at, v.now) } else { Act::Fly { at, vel: f.vel, from: v.now } });
        }
        self.shared.lock().places = places;
        let stage = if near == n { format!("with {}", self.whom) } else if near == 0 { format!("catching up with {}", self.whom) } else { format!("{near} of {n} with {}", self.whom) };
        Plan { stage: Stage::Going(stage), acts, net: vec![] }
    }
}

// ---- hold and land ---------------------------------------------------------------------------------

/// Circle on the spot.
pub struct Hold { pub shared: Shared, pub ground: Option<Ground>, rest: Rest }
impl Hold { pub fn new(shared: Shared, ground: Option<Ground>) -> Hold { Hold { shared, ground, rest: Rest::default() } } }
impl Job for Hold {
    fn size(&self) -> (usize, usize) { (1, self.shared.lock().crew.len()) }
    fn fits(&self, bot: &Bot, _: &BTreeMap<String, Track>, _: i64) -> Option<f64> { self.shared.lock().crew.contains(&bot.id).then_some(0.) }
    fn plan(&mut self, v: &View) -> Plan { Plan { stage: Stage::Going("circling".into()), acts: self.rest.acts(v, &self.shared.lock().crew, self.ground.as_ref()), net: vec![] } }
}

/// Come down. The planner tells every bot without an act to land, again with each plan, so nothing gets lost.
pub struct Land { pub shared: Shared, /** Also for everybody who comes later. */ pub all: bool, primed: BTreeMap<String, u8>, roofs: Roofs }
/// Who is under a roof.
pub type Roofs = Arc<Mutex<BTreeSet<String>>>;
impl Land { pub fn new(shared: Shared, all: bool, roofs: Roofs) -> Land { Land { shared, all, primed: BTreeMap::new(), roofs } } }
/// Something for a bot in the air to drop, when it has no order that it could stop following.
pub(crate) fn to_drop(at: Vec3, now: i64, roof: bool) -> Act { if roof { Act::Travel { to: at, land: true, dim: None } } else { wait_at(at, now) } }
impl Job for Land {
    fn size(&self) -> (usize, usize) { (1, 1000) }
    fn fits(&self, bot: &Bot, _: &BTreeMap<String, Track>, _: i64) -> Option<f64> { (self.all || self.shared.lock().crew.contains(&bot.id)).then_some(0.) }
    fn plan(&mut self, v: &View) -> Plan {
        let up: Vec<&&Bot> = v.crew.iter().filter(|b| b.state.as_ref().is_some_and(|s| s.gliding)).collect();
        // Baritone ignores `land` while it has no order at all. One that is already gliding when it joins gets one to drop.
        // If it doesn't say that it took that, it is told to land all the same.
        let acts = up.iter().filter_map(|b| {
            let s = b.state.as_ref().filter(|s| s.order == 0)?;
            let n = self.primed.entry(b.id.clone()).or_default();
            *n += 1;
            (*n <= 3).then(|| (b.id.clone(), to_drop(s.p, v.now, travels(b) && self.roofs.lock().unwrap_or_else(PoisonError::into_inner).contains(&b.id))))
        }).collect();
        let stage = if !up.is_empty() { Stage::Going(format!("{} still coming down", up.len())) } else { Stage::Going(if self.all { "everybody is down" } else { "waiting to hear that they are down" }.into()) };
        Plan { stage, acts, net: vec![] }
    }
}

// ---- intercept -------------------------------------------------------------------------------------

/// The planner's intercept with a crew of its own. When it is over the bots circle, instead of landing on whatever is below.
pub struct Catch { pub shared: Shared, pub inner: swarm_planner::intercept::Intercept, ground: Option<Ground>, rest: Rest, waits: BTreeMap<String, Vec3> }
impl Catch { pub fn new(shared: Shared, inner: swarm_planner::intercept::Intercept, ground: Option<Ground>) -> Catch { Catch { shared, inner, ground, rest: Rest::default(), waits: BTreeMap::new() } } }
impl Job for Catch {
    fn size(&self) -> (usize, usize) { let (a, b) = self.inner.size(); (a, b.max(1)) }
    fn fits(&self, bot: &Bot, others: &BTreeMap<String, Track>, now: i64) -> Option<f64> {
        let s = self.shared.lock();
        if !s.crew.contains(&bot.id) { return None; }
        if s.over.is_some() { Some(0.) } else { self.inner.fits(bot, others, now) }
    }
    fn plan(&mut self, v: &View) -> Plan {
        if self.shared.lock().over.is_none() {
            let mut p = self.inner.plan(v);
            // While nobody sees the target each of them waits where it happens to be.
            if matches!(p.stage, Stage::Waiting(_)) {
                for (id, act) in &mut p.acts {
                    let Act::Fly { at, .. } = act else { continue };
                    if !self.waits.contains_key(id) { let own = own_place(*at, self.waits.values()); self.waits.insert(id.clone(), own); }
                    *at = self.waits[id];
                }
            } else { self.waits.clear(); }
            if !p.stage.over() { return p; }
            self.shared.lock().over = Some(p.stage);
        }
        let s = self.shared.lock();
        let said = s.over.as_ref().map_or(String::new(), |s| s.text().to_string());
        Plan { stage: Stage::Going(said), acts: self.rest.acts(v, &s.crew, self.ground.as_ref()), net: vec![] }
    }
    fn touched(&mut self, bot: &str, other: &str, now: i64) { self.inner.touched(bot, other, now); }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn places_in_a_formation_keep_their_distance() {
        for shape in Shape::ALL { for n in 1..=12 {
            let at: Vec<Vec3> = (0..n).map(|i| slot(shape, i, n)).collect();
            for (i, a) in at.iter().enumerate() { assert!(len(*a) > 10., "{shape:?} {n}: {i} is on top of the leader"); for b in &at[..i] { assert!(len(sub(*a, *b)) > 10., "{shape:?} {n}: {a:?} {b:?}"); } }
        } }
    }
    #[test]
    fn nobody_waits_where_somebody_else_does() {
        let at = [[0., 100., 0.], [2., 101., 1.], [-3., 99., 0.], [0., 100., 0.], [60., 100., 0.]];
        let mut places: Vec<Vec3> = vec![];
        for a in at { let p = own_place(a, places.iter()); places.push(p); }
        assert_eq!((places[0], places[4]), (at[0], at[4]), "nobody is in their way");
        for (i, a) in places.iter().enumerate() { for b in &places[..i] { assert!((a[0] - b[0]).hypot(a[2] - b[2]) >= 24. || (a[1] - b[1]).abs() >= 10., "{a:?} {b:?}"); } }
    }
    #[test]
    fn everybody_gets_one_place() {
        let bots: Vec<(String, Vec3)> = (0..7).map(|i| (format!("b{i}"), [i as f64 * 3., 80., 0.])).collect();
        let places: Vec<Vec3> = (0..7).map(|i| [500., 100., i as f64 * 40.]).collect();
        let d = deal(&bots, &places);
        assert_eq!(d.len(), 7);
        for p in places { assert_eq!(d.values().filter(|q| **q == p).count(), 1); }
    }
}
