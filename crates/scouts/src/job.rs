//! The work of scouts, as a job of the swarm planner: gives everybody a stretch, keeps them away from strangers, and brings them
//! home while their elytra still lasts.

use crate::area::Area;
use crate::route::{Lanes, Leg, Scout};
use crate::world::{Sighting, World};
use std::collections::BTreeMap;
use std::sync::{Arc, Mutex, PoisonError};
use swarm_link::{Act, Vec3, ground::Spot};
use swarm_planner::{Bot, Job, Plan, Stage, Track, View};

pub type Shared = Arc<Mutex<World>>;

/// What somebody asks for. Everything but the area has an answer of its own.
#[derive(Clone, Debug, PartialEq)]
pub struct Order {
    pub area: Area,
    /// Look at all of it again, also at what is known.
    pub again: bool,
    /// Where new fireworks and elytra are. Whoever is worn goes there, and then on.
    pub chest: Option<Spot>,
}

/// Blocks a second, a little less than what they do.
const PACE: f64 = 28.;
/// What is left of the elytra when a scout has to be home, in points. The planner sends down whoever has 70, high up.
const SPARE: f64 = 95.;
/// The way home is never quite straight.
const DETOUR: f64 = 1.15;
/// Room to land and to look for a place.
const HOME: f64 = 250.;
/// Fireworks that are kept for the way home.
const ROCKETS: u32 = 8;
/// Strangers are given this much room, for this many ticks after they were last seen.
pub const KEEP: f64 = 208.;
const REMEMBER: i64 = 3600;
/// Chunks that a scout surely sees to each side, before the first has come.
const REACH: i32 = 7;
/// How far ahead on its lane a scout looks, in chunks.
const AHEAD: f64 = 12.;
/// With this much of its elytra left it still gets from where it came down to a chest close by.
const CHEST_WING: u32 = 75;
/// Somebody who comes back from a chest has at least this much.
const FRESH: u32 = 250;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Phase { /** Looking at the land. */ Out, /** On the way home, or down there. */ Home, /** Fetching new gear. */ Chest }

struct Me {
    scout: Scout,
    home: Vec3,
    phase: Phase,
    /// Ticks that a point of the elytra lasts, and what that goes by: when it began to count, and the points it had then.
    lasts: f64,
    count: Option<(i64, u32)>,
    /// It goes round strangers on this side.
    side: f64,
    /// Blocks a tick, and how many chunks came so far to its side while it flew straight on: ahead and behind they may be late.
    going: [f64; 2],
    beside: [u16; 34],
    /// It can take new gear out of a chest by itself.
    fetches: bool,
    why: &'static str,
}

struct Stranger { at: Vec3, t: i64 }

/// How it stands, for whoever draws it.
#[derive(Clone, Debug, Default)]
pub struct Report { pub done: f64, pub chunks: (usize, usize), pub legs: BTreeMap<String, [[f64; 2]; 2]>, pub phases: BTreeMap<String, &'static str>, pub turned: u32 }

pub struct Scouting {
    order: Order,
    world: Shared,
    dim: String,
    crew: Box<dyn Fn() -> Vec<String> + Send>,
    lanes: Option<Lanes>,
    /// How many of the chunks that came were looked at.
    upto: usize,
    since: Option<u64>,
    me: BTreeMap<String, Me>,
    strangers: BTreeMap<String, Stranger>,
    pub report: Arc<Mutex<Report>>,
    ended: Option<i64>,
}

pub fn now() -> u64 { std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_secs()) }

impl Scouting {
    /// `crew` says who works on it, whenever it is asked.
    pub fn new(order: Order, world: Shared, dim: &str, crew: impl Fn() -> Vec<String> + Send + 'static) -> Scouting {
        Scouting { order, world, dim: dim.into(), crew: Box::new(crew), lanes: None, upto: 0, since: None, me: BTreeMap::new(), strangers: BTreeMap::new(), report: Arc::default(), ended: None }
    }

    /// Blocks that this scout can still go before it has to be down.
    fn range(m: &Me, wing: u32) -> f64 { (wing as f64 - SPARE).max(0.) * m.lasts / 20. * PACE }

    fn lay(&mut self, reach: i32) {
        let w = self.world.lock().unwrap_or_else(PoisonError::into_inner);
        let since = if self.order.again { *self.since.get_or_insert_with(now) } else { 0 };
        let d = w.dim(&self.dim);
        self.lanes = Some(Lanes::new(self.order.area, reach, |c| d.is_some_and(|d| d.cells.get(&c).is_some_and(|x| x.when >= since))));
        self.upto = d.map_or(0, |d| d.came.len());
        for m in self.me.values_mut() { (m.scout.leg, m.scout.on) = (None, false); }
    }

    /// Takes in what came since the last time.
    fn look(&mut self, t: i64) {
        let w = self.world.lock().unwrap_or_else(PoisonError::into_inner);
        let Some(d) = w.dim(&self.dim) else { return };
        for c in &d.came[self.upto.min(d.came.len())..] {
            if let Some(l) = &mut self.lanes { l.saw(*c); }
            let Some(cell) = d.cells.get(c).filter(|x| (0..100).contains(&(t - x.t))) else { continue };
            let Some(m) = self.me.get_mut(w.bot(cell.by)) else { continue };
            let [x, z] = m.going.map(f64::abs);
            let i = if x > 1. && x > 5. * z { 1 } else if z > 1. && z > 5. * x { 0 } else { continue };
            let side = (c[i] - m.scout.at[i].floor() as i32).unsigned_abs() as usize;
            if let Some(n) = m.beside.get_mut(side) { *n = n.saturating_add(1); }
        }
        self.upto = d.came.len();
    }

    fn strangers(&mut self, v: &View) {
        for (n, t) in v.others { if let Some(f) = t.fix().filter(|_| t.age(v.now) <= 200) {
            self.strangers.insert(n.clone(), Stranger { at: f.at, t: f.t });
        } }
        self.strangers.retain(|_, s| (0..REMEMBER).contains(&(v.now - s.t)));
    }
    fn free(&self, p: [f64; 2]) -> bool { self.strangers.values().all(|s| (s.at[0] - p[0]).hypot(s.at[2] - p[1]) >= KEEP) }

    /// Where to look to get there without coming near anybody.
    fn round(&self, m: &mut Me, from: Vec3, to: [f64; 2]) -> [f64; 2] {
        let p = [from[0], from[2]];
        let d = [to[0] - p[0], to[1] - p[1]];
        let far = d[0].hypot(d[1]).max(1e-6);
        let way = [d[0] / far, d[1] / far];
        let near = |s: &&Stranger| { let q = [s.at[0] - p[0], s.at[2] - p[1]]; let along = (q[0] * way[0] + q[1] * way[1]).clamp(0., far); (q[0] - way[0] * along).hypot(q[1] - way[1] * along) < KEEP };
        let Some(s) = self.strangers.values().filter(near).min_by(|a, b| (a.at[0] - p[0]).hypot(a.at[2] - p[1]).total_cmp(&(b.at[0] - p[0]).hypot(b.at[2] - p[1]))) else { m.side = 0.; return to };
        let q = [s.at[0] - p[0], s.at[2] - p[1]];
        let r = q[0].hypot(q[1]).max(1e-6);
        let away = [-q[0] / r, -q[1] / r];
        // The side on which the way goes past already, and then that one all the way round.
        if m.side == 0. { m.side = if q[0] * way[1] - q[1] * way[0] >= 0. { 1. } else { -1. }; }
        let round = [away[1] * m.side, -away[0] * m.side];
        // Right away from there when it is close, and along the edge further off.
        let out = ((KEEP * 1.15 - r) / (KEEP * 0.3)).clamp(-0.6, 3.);
        [p[0] + (round[0] + away[0] * out) * 400., p[1] + (round[1] + away[1] * out) * 400.]
    }

    fn act(&mut self, name: &str, s: &swarm_link::State, now: i64) -> Option<Act> {
        let mut m = self.me.remove(name)?;
        let act = self.lead(&mut m, s, now);
        self.me.insert(name.into(), m);
        act
    }
    fn lead(&mut self, m: &mut Me, s: &swarm_link::State, _now: i64) -> Option<Act> {
        let p = s.p;
        // Somebody is where it wants to come down. So it does that on this side of them, while its elytra is still good for it.
        if s.gliding && m.phase != Phase::Out && let Some(them) = self.strangers.values().find(|o| (o.at[0] - m.home[0]).hypot(o.at[2] - m.home[2]) < KEEP) {
            let d = [p[0] - them.at[0], p[2] - them.at[2]];
            let r = d[0].hypot(d[1]).max(1e-6);
            m.home = [them.at[0] + d[0] / r * KEEP * 1.6, m.home[1], them.at[2] + d[1] / r * KEEP * 1.6];
        }
        let home = (m.home[0] - p[0]).hypot(m.home[2] - p[2]);
        let chest = self.order.chest.filter(|_| m.fetches);
        let clear = chest.is_some_and(|c| self.free([c[0] as f64, c[2] as f64]));
        if m.phase == Phase::Chest && s.gliding && !clear { (m.phase, m.why) = (Phase::Home, "worn"); }
        // They have gone, or there is room now.
        if m.phase == Phase::Home && !s.gliding && m.why == "worn" && clear && s.wing > CHEST_WING && self.lanes.as_ref().is_some_and(|l| !l.is_empty()) { m.phase = Phase::Chest; }
        match m.phase {
            Phase::Chest => {
                let at = self.order.chest?;
                let to = self.round(m, p, [at[0] as f64, at[2] as f64]);
                if m.side != 0. && s.gliding { return Some(Act::Scout { to: [to[0], 0., to[1]] }); }
                if s.wing >= FRESH && s.rockets >= 32 { (m.phase, m.count) = (Phase::Out, None); }
                return Some(Act::Refill { at, rockets: 128, wing: FRESH, dim: Some(self.dim.clone()) });
            }
            Phase::Home => {
                if !s.gliding && home < HOME * 2. {
                    // Somebody gave it a new elytra: on it goes.
                    if self.lanes.as_ref().is_some_and(|l| !l.is_empty()) && Self::range(m, s.wing) > 2500. && s.rockets > ROCKETS * 2 && m.why == "worn" { m.phase = Phase::Out; m.count = None; }
                    return None;
                }
                let to = self.round(m, p, [m.home[0], m.home[2]]);
                if home > HOME * 1.6 || m.side != 0. { return Some(Act::Scout { to: [to[0], 0., to[1]] }); }
                return Some(Act::Travel { to: [m.home[0], m.home[1] + 2., m.home[2]], land: true, dim: Some(self.dim.clone()) });
            }
            Phase::Out => {}
        }
        if home * DETOUR + HOME > Self::range(m, s.wing) || s.rockets < ROCKETS {
            m.scout.leg = None;
            m.why = "worn";
            m.phase = if clear { Phase::Chest } else { Phase::Home };
            return Some(Act::Scout { to: m.home });
        }
        let Some(leg) = m.scout.leg else {
            // Nothing for it now: others are on all that is left, or it is too far for this elytra.
            m.phase = Phase::Home;
            m.why = if self.lanes.as_ref().is_some_and(|l| l.is_empty() || l.given_up()) { "done" } else { "spare" };
            return Some(Act::Scout { to: m.home });
        };
        let l = self.lanes.as_mut()?;
        let (a, b) = l.ends(leg);
        let u = m.scout.at;
        let along = if l.along_x { u[0] } else { u[1] } - 0.5;
        let ahead = if b >= a { 1. } else { -1. };
        let start = l.block(leg.lane, a);
        if !m.scout.on && ((start[0] - p[0]).hypot(start[1] - p[2]) < 64. || l.off(leg.lane, u) < 2. && (along - a) * ahead >= 0. && (b - along) * ahead >= 0.) { m.scout.on = true; }
        if !l.open(leg) || m.scout.on && (b - along) * ahead < 2. {
            l.flown(leg);
            (m.scout.leg, m.scout.on) = (None, false);
            let to = l.block(leg.lane, along + ahead * AHEAD);
            return Some(Act::Scout { to: [to[0], 0., to[1]] });
        }
        let to = if m.scout.on { let t = along + ahead * AHEAD; l.block(leg.lane, if (b - t) * ahead < 0. { b + ahead * 4. } else { t }) } else { start };
        let end = l.block(leg.lane, b);
        // Its goal is where somebody is. The rest of that lane is for another time.
        if m.scout.on && !self.free(end) && (end[0] - p[0]).hypot(end[1] - p[2]) < KEEP * 2.5 || !m.scout.on && !self.free(start) && (start[0] - p[0]).hypot(start[1] - p[2]) < KEEP * 2. {
            if let Some(l) = &mut self.lanes { l.flown(leg); l.flown(leg); l.flown(leg); }
            (m.scout.leg, m.scout.on) = (None, false);
        }
        let to = self.round(m, p, to);
        Some(Act::Scout { to: [to[0], 0., to[1]] })
    }
}

impl Job for Scouting {
    fn size(&self) -> (usize, usize) { (1, (self.crew)().len()) }
    fn fits(&self, bot: &Bot, _: &BTreeMap<String, Track>, _: i64) -> Option<f64> { (bot.knows("scout") && (self.crew)().contains(&bot.id)).then_some(0.) }
    fn plan(&mut self, v: &View) -> Plan {
        let states: Vec<(String, swarm_link::State)> = v.crew.iter().filter_map(|b| Some((b.id.clone(), b.state.clone()?))).collect();
        if states.is_empty() { self.me.clear(); return Plan { stage: Stage::Waiting("no scout is here".into()), acts: BTreeMap::new(), net: vec![] }; }
        // One that is gone leaves its stretch to the others. It keeps its home for when it comes back.
        for (n, m) in &mut self.me { if !states.iter().any(|s| s.0 == *n) { (m.scout.leg, m.scout.on) = (None, false); } }
        for (n, s) in &states {
            let at = [s.p[0] / 16., s.p[2] / 16.];
            let m = self.me.entry(n.clone()).or_insert_with(|| Me { scout: Scout { name: n.clone(), at, leg: None, on: false }, home: s.p, phase: Phase::Out, lasts: 20., count: None, side: 0., going: [0.; 2], beside: [0; 34], fetches: false, why: "" });
            m.scout.at = at;
            m.going = [s.v[0], s.v[2]];
            m.fetches = v.crew.iter().any(|b| b.id == *n && b.knows("refill"));
            // How long a point really lasts. With Unbreaking that is up to four times as long.
            match m.count {
                Some((t, w)) if s.gliding && s.wing <= w && v.now > t => { let lost = w - s.wing; if lost >= 15 { m.lasts = ((v.now - t) as f64 / lost as f64).clamp(15., 90.); } }
                _ => m.count = s.gliding.then_some((v.now, s.wing)),
            }
        }
        self.look(v.now);
        self.strangers(v);
        let sees = self.me.values().filter_map(|m| m.beside.iter().rposition(|n| *n >= 6)).max().map(|r| r as i32).filter(|r| *r > 1);
        let reach = sees.unwrap_or(REACH);
        // The lanes are laid when the first land has come, and again when a scout turns out to see further or less far.
        if self.lanes.as_ref().is_none_or(|l| sees.is_some() && (l.reach < reach - 1)) && (sees.is_some() || self.lanes.is_none()) { self.lay(reach); }
        let out: Vec<String> = states.iter().map(|s| s.0.clone()).filter(|n| self.me[n].phase == Phase::Out).collect();
        if let Some(l) = &mut self.lanes {
            let mut scouts: Vec<Scout> = out.iter().map(|n| self.me[n].scout.clone()).collect();
            if scouts.iter().any(|s| s.leg.is_none()) {
                let me = &self.me;
                let wing = |n: &str| states.iter().find(|s| s.0 == n).map_or(0, |s| s.1.wing);
                l.share(&mut scouts, |s, a, _| { let m = &me[&s.name]; let there = (a[0] - s.at[0] * 16.).hypot(a[1] - s.at[1] * 16.); let back = (a[0] - m.home[0]).hypot(a[1] - m.home[2]); Self::range(m, wing(&s.name)) > there + back * DETOUR + HOME + 300. });
                for s in scouts { if let Some(m) = self.me.get_mut(&s.name) { m.scout = s; } }
            }
        }
        let mut acts = BTreeMap::new();
        for (n, s) in &states { if let Some(a) = self.act(n, s, v.now) { acts.insert(n.clone(), a); } }
        // Somebody new may have come home early, when others still had all that was left. What was given up by them is free again.
        let Some(l) = &self.lanes else { return Plan { stage: Stage::Waiting("no land yet".into()), acts, net: vec![] } };
        let over = l.is_empty() || l.given_up();
        for (n, _) in &states { if let Some(m) = self.me.get_mut(n) && m.phase == Phase::Home && m.why == "spare" && !over && states.iter().filter(|s| self_leg(&s.0, &out)).count() == 0 { m.phase = Phase::Out; } }
        let legs = self.me.iter().filter_map(|(n, m)| { let g = m.scout.leg?; Some((n.clone(), [l.block(g.lane, g.from as f64), l.block(g.lane, g.to as f64)])) }).collect();
        let phases = states.iter().map(|(n, s)| { let m = &self.me[n]; (n.clone(), match (m.phase, s.gliding, m.why) { (Phase::Out, _, _) if m.side != 0. => "going round somebody", (Phase::Out, ..) => "scouting", (Phase::Chest, ..) => "fetching new gear", (Phase::Home, true, _) => "on its way home", (Phase::Home, false, "worn") => "home, needs a new elytra", _ => "home" }) }).collect::<BTreeMap<_, _>>();
        let away = states.iter().filter(|(n, s)| s.gliding || self.me[n].phase != Phase::Home).count();
        let worn = states.len() - away;
        *self.report.lock().unwrap_or_else(PoisonError::into_inner) = Report { done: l.done(), chunks: l.left(), legs, phases, turned: 0 };
        let (left, all) = l.left();
        let much = format!("{:.0}% of {:.1} square kilometers seen", (l.done() * 100.).floor(), all as f64 * 256e-6);
        if away == 0 {
            // A moment on the ground, so that nobody is told to land who is still coming down.
            let since = *self.ended.get_or_insert(v.now);
            if over && v.now - since > 40 { return Plan { stage: Stage::Done(if left == 0 { much } else { format!("{much}, the rest never came") }), acts, net: vec![] }; }
            if !over { return Plan { stage: Stage::Waiting(format!("{much}. Everybody is home and needs fireworks or a new elytra")), acts, net: vec![] }; }
        } else { self.ended = None; }
        let stage = format!("{much}, {away} out{}", if worn > 0 { format!(", {worn} home") } else { String::new() });
        Plan { stage: Stage::Going(stage), acts, net: vec![] }
    }
    fn takes_worn(&self) -> bool { false }
}
fn self_leg(n: &str, out: &[String]) -> bool { out.iter().any(|o| o == n) }

/// A sighting for the file, out of what a bot says.
pub fn sighting(s: &swarm_link::Saw) -> Sighting { Sighting { other: s.other.clone(), at: s.p, t: s.t, when: now(), by: s.bot.clone(), gliding: s.gliding } }

/// For whoever only wants to know where a leg is.
pub fn leg_blocks(l: &Lanes, g: Leg) -> [[f64; 2]; 2] { [l.block(g.lane, g.from as f64), l.block(g.lane, g.to as f64)] }
