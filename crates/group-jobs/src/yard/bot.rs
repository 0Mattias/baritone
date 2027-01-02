//! A made-up bot. It builds and farms by the rules read in Baritone's `BuilderProcess` and `FarmProcess`, with their numbers. What
//! Baritone can't do yet (chests, fishing, parts of others, halting when an order runs out) it does the way it is meant to.

use super::rules::*;
use super::way::{self, Grid, Leave, Step};
use super::world::{Block, CHEST, World, slots, space};
use crate::plan::words::*;
use crate::{Area, Pos};
use std::collections::{HashMap, HashSet, VecDeque};
use std::rc::Rc;

/// Places that a search looks at before it gives up. Baritone's own limit is a time, which is more than this.
const MOST: usize = 40_000;

/// What everybody else needs to know about a bot, or about a player who isn't one.
#[derive(Clone, Debug)]
pub struct Body { pub id: String, pub at: Pos, pub to: Pos }
impl Body {
    /// Whether any of it is in this block.
    pub fn in_block(&self, p: Pos) -> bool { [self.at, self.at.up(1), self.to, self.to.up(1)].contains(&p) }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Did { Place, Dig, Reap, Plant, Take, Put, Cast, Catch, Step, /** Shoved by somebody else. */ Pushed }

/// Where the eyes are of somebody who stands here, sneaking or not.
fn eye(at: Pos, low: bool) -> [f64; 3] { [f64::from(at.x) + 0.5, f64::from(at.y) + if low { 1.27 } else { 1.62 }, f64::from(at.z) + 0.5] }
/// Whether somebody who stands at `at` sees this block and reaches it.
fn can_dig(w: &World, at: Pos, p: Pos) -> bool {
    let c = [f64::from(p.x) + 0.5, f64::from(p.y) + 0.5, f64::from(p.z) + 0.5];
    [[0., 0., 0.], [0.4, 0., 0.], [-0.4, 0., 0.], [0., 0.4, 0.], [0., -0.4, 0.], [0., 0., 0.4], [0., 0., -0.4]].iter().any(|d| w.ray(eye(at, false), [c[0] + d[0], c[1] + d[1], c[2] + d[2]], REACH).is_some_and(|h| h.0 == p))
}

/// One thing that a bot did to the world.
#[derive(Clone, Copy, Debug)]
pub struct Deed { pub t: i64, pub bot: usize, pub did: Did, pub at: Pos }

#[derive(Clone, Copy, Debug, Default)]
pub struct Time { pub walk: i64, pub work: i64, pub chest: i64, pub wait: i64 }

#[derive(Clone, Copy, Debug, PartialEq)]
enum Line { In, Out { bite: i64, hooked: bool } }

pub struct Bot {
    pub id: String,
    pub k: usize,
    pub at: Pos,
    pub to: Pos,
    pub spawn: Pos,
    pub hp: f32,
    pub bag: Goods,
    /// Catches left in the rod that is in use.
    pub rod: u32,
    /// In the game. The link is another matter.
    pub online: bool,
    pub frozen_until: i64,
    pub order: Option<Order>,
    pub n: u64,
    pub report: Report,
    pub time: Time,
    sites: Vec<(std::sync::Arc<Site>, Rc<Grid>)>,
    busy: i64,
    /// Parts of ticks that steps took and that aren't used up yet.
    owed: f64,
    step: Option<Step>,
    way: VecDeque<Step>,
    placing: bool,
    /// No placing before this tick.
    hold: i64,
    /// Places where it stood and couldn't do what it came for, and until when it won't go there for that again.
    vain: HashMap<Pos, i64>,
    blocked: Option<(String, Pos, i64)>,
    /// The least that was ever left of this part, and when that was.
    best: (u32, i64),
    chest: Option<(i64, Vec<(Item, u32)>)>,
    line: Line,
    dice: super::dice::Dice,
    /// The earth that it has put somewhere to climb on. To everybody else that is ground, as in Baritone.
    steps: HashSet<Pos>,
    pub said: Vec<Up>,
}

impl Bot {
    pub fn new(id: &str, k: usize, at: Pos, seed: u64) -> Bot {
        Bot { id: id.into(), k, at, to: at, spawn: at, hp: 20., bag: Goods::new(), rod: 0, online: true, frozen_until: 0, order: None, n: 0, report: Report::default(), time: Time::default(), sites: vec![], busy: 0, owed: 0., step: None, way: VecDeque::new(), placing: false, hold: 0, vain: HashMap::new(), blocked: None, best: (u32::MAX, 0), chest: None, line: Line::In, dice: super::dice::Dice::new(seed), steps: HashSet::new(), said: vec![] }
    }
    pub fn body(&self) -> Body { Body { id: self.id.clone(), at: self.at, to: self.to } }
    pub fn room(&self) -> u32 { SLOTS.saturating_sub(slots(&self.bag)) }
    /// Its part of the work, as long as it may work on it.
    pub fn part(&self, now: i64) -> Option<Area> {
        let o = self.order.as_ref().filter(|o| self.online && self.hp > 0. && now <= o.until && self.report.how == How::Going)?;
        match &o.act { Act::Build { area, .. } | Act::Farm { area, .. } => Some(*area), Act::Fish { water, .. } => Some(Area { min: *water, max: *water }), _ => None }
    }
    pub fn fishing(&self) -> Option<Pos> { match (&self.order, self.line) { (Some(Order { act: Act::Fish { water, .. }, .. }), Line::Out { .. }) => Some(*water), _ => None } }
    pub fn doing(&self) -> &'static str {
        if self.hp <= 0. { return "died"; }
        if !self.online { return "disconnected"; }
        match self.order.as_ref().map(|o| &o.act) { None | Some(Act::Halt) => "waiting", Some(Act::Go { .. }) => "making room", Some(Act::Build { .. }) => "building", Some(Act::Farm { .. }) => "farming", Some(Act::Fish { .. }) => "fishing", Some(Act::Take { .. }) => "fetching", Some(Act::Put { .. }) => "storing" }
    }

    pub fn hear(&mut self, o: Order) {
        if o.n <= self.n { return; }
        self.n = o.n;
        // Whoever is done with a task stays done with it, also if the last order for it has run out.
        if self.report.task == o.task && (self.report.how != How::Going || self.order.as_ref().is_some_and(|c| c.task == o.task)) { self.order = Some(o); return; }
        if let Act::Build { site, .. } = &o.act && !self.sites.iter().any(|(s, _)| std::sync::Arc::ptr_eq(s, site)) { self.sites.push((site.clone(), Rc::new(Grid::new(site)))); }
        if let Act::Build { steps, .. } = &o.act { self.steps.extend(steps.iter().copied()); }
        self.report = Report { task: o.task, ..Report::default() };
        self.order = Some(o);
        self.let_go();
    }
    /// Drops what it was about to do. A step that has begun is still finished.
    fn let_go(&mut self) { self.way.clear(); self.placing = false; self.vain.clear(); self.blocked = None; self.best = (u32::MAX, 0); self.chest = None; self.line = Line::In; }

    pub fn die(&mut self, w: &mut World, now: i64) {
        for (k, n) in std::mem::take(&mut self.bag) { w.drop(self.at, &k, n, now); }
        self.hp = 0.;
        self.rod = 0;
        self.forget();
    }
    pub fn forget(&mut self) { self.order = None; self.report = Report::default(); self.step = None; self.busy = 0; self.to = self.at; self.let_go(); }
    pub fn stand_up(&mut self) { self.hp = 20.; self.at = self.spawn; self.to = self.spawn; }

    fn did(&self, deeds: &mut Vec<Deed>, t: i64, did: Did, at: Pos) { deeds.push(Deed { t, bot: self.k, did, at }); }
    fn take(&mut self, item: &str, n: u32) { if let Some(h) = self.bag.get_mut(item) { *h -= n.min(*h); if *h == 0 { self.bag.remove(item); } } }

    pub fn tick(&mut self, w: &mut World, others: &[Body], now: i64, deeds: &mut Vec<Deed>) {
        if !self.online || self.hp <= 0. || now < self.frozen_until { return; }
        self.pick_up(w, now);
        if self.busy > 0 {
            self.busy -= 1;
            if self.busy > 0 { return; }
            if self.step.is_some() { self.arrive(w, others, now, deeds); if self.busy > 0 { return; } }
        }
        // Somebody dug away the ground.
        if !w.solid(self.at.down(1)) && w.free(self.at.down(1)) { let d = (1..64).find(|k| w.solid(self.at.down(k + 1))).unwrap_or(0); if d > FALL { self.hp -= (d - FALL) as f32; } self.at = self.at.down(d); self.to = self.at; self.busy = 6 + i64::from(d); self.way.clear(); if self.hp <= 0. { self.die(w, now); } return; }
        // Two in one place push each other apart, whichever way that goes.
        if others.iter().any(|b| b.at == self.at && b.to == self.at) && self.dice.chance(1. / NUDGE as f64) {
            let sides: Vec<Pos> = self.at.sides().into_iter().filter(|q| w.stand(*q)).collect();
            if !sides.is_empty() { let q = *self.dice.one(&sides); self.to = q; self.busy = NUDGE; self.step = Some(Step { to: q, cost: 0., dear: 0., put: None, dig: [None; 2], flat: true }); self.way.clear(); return; }
        }
        let Some(o) = self.order.clone() else { return };
        if now > o.until {
            // Nobody tells it any more, so it stops by itself.
            self.order = None;
            if self.report.how == How::Going { self.report = Report::default(); }
            self.let_go();
            return;
        }
        if self.report.how != How::Going { return; }
        match o.act {
            Act::Halt => self.report.how = How::Done,
            Act::Go { to, near, .. } => {
                if self.at.flat(to) <= f64::from(near) + 0.5 && (self.at.y - to.y).abs() <= 3 { self.report.how = How::Done; return; }
                let goals = Area::new(to, to).grow(near, 3, 3).all().filter(|p| w.stand(*p)).map(|p| (p, 0.)).collect();
                if !self.walk(w, others, now, goals, None, &[]) { self.report.how = How::Stuck(Why::NoWay); }
            }
            Act::Build { site, area, off, leave, .. } => {
                self.build(w, others, now, &site, area, &off, deeds);
                if leave && self.report.how == How::Going && self.report.need.is_empty() && self.report.extra > 0 { self.report.how = How::Stuck(Why::NoWay); self.let_go(); }
            }
            Act::Farm { area, .. } => self.farm(w, others, now, area, deeds),
            Act::Fish { stand, water } => self.fish(w, others, now, stand, water, deeds),
            Act::Take { chest, goods } => self.chest(w, others, now, chest, Some(&goods), None, deeds),
            Act::Put { chest, keep } => self.chest(w, others, now, chest, None, Some(&keep), deeds),
        }
    }

    fn pick_up(&mut self, w: &mut World, now: i64) {
        let mut i = 0;
        while i < w.drops.len() {
            let d = &w.drops[i];
            if now - d.t < PICK_UP || (d.at.x - self.at.x).abs() > 1 || (d.at.z - self.at.z).abs() > 1 || (d.at.y - self.at.y).abs() > 1 { i += 1; continue; }
            // As much as fits.
            let n = d.n.min(space(&self.bag, &d.item, SLOTS));
            if n == 0 { i += 1; continue; }
            let d = &mut w.drops[i];
            *self.bag.entry(d.item.clone()).or_default() += n;
            d.n -= n;
            if d.n == 0 { w.drops.swap_remove(i); } else { i += 1; }
        }
    }

    // ---- walking ----------------------------------------------------------------------------------

    /// One step towards the nearest goal. False if there is no way.
    fn walk(&mut self, w: &World, others: &[Body], now: i64, goals: HashMap<Pos, f64>, mine: Option<Area>, off: &[Area]) -> bool {
        self.placing = false;
        let has = |b: Block| have(&self.bag, &b.name()) > 0;
        let grids: Vec<Rc<Grid>> = self.sites.iter().map(|s| s.1.clone()).collect();
        // Whoever stands where it wanted to put something is still there: look for a way without that.
        let taken = self.blocked.as_ref().map(|b| b.1).filter(|p| others.iter().any(|o| o.in_block(*p)));
        let mut l = Leave { world: w, sites: &grids, mine, off, scaffold: have(&self.bag, "dirt") > 0, taken, has: &has, force: false };
        if self.way.back().is_none_or(|s| !goals.contains_key(&s.to)) {
            let mut way = way::find(&l, self.at, &goals, MOST);
            if way.is_none() { l.force = true; way = way::find(&l, self.at, &goals, MOST); }
            let Some(way) = way else { self.way.clear(); return false };
            self.way = way.into();
            self.busy = THINK;
            self.time.walk += THINK;
            return true;
        }
        l.force = true;
        let next = self.way.pop_front().expect("not empty");
        let mut steps = vec![];
        l.steps(self.at, &mut steps);
        // The world has changed since: look for another way.
        let Some(s) = steps.into_iter().find(|s| s.to == next.to && s.put == next.put && s.dig == next.dig) else { self.way.clear(); return true };
        // Nobody can put a block where somebody stands. Another way may do, and if not, somebody has to give way.
        if let Some((p, _)) = s.put && let Some(b) = others.iter().find(|b| b.in_block(p)) {
            let since = match &self.blocked { Some((o, _, t)) if *o == b.id => *t, _ => { self.blocked = Some((b.id.clone(), p, now)); now } };
            if now - since > 40 { self.report.how = How::Stuck(Why::InTheWay { who: b.id.clone(), at: p }); }
            self.way.clear();
            // Never the same time for both, or they would do this for ever.
            self.busy = NUDGE + self.dice.between(0, 30);
            self.time.wait += self.busy;
            return true;
        }
        // A straight way ahead is sprinted.
        let sprint = s.flat && self.way.len() >= 3 && self.way.iter().take(3).all(|n| n.flat);
        let mut cost = if sprint { s.cost / WALK * SPRINT } else { s.cost };
        if others.iter().any(|b| b.at == s.to || b.to == s.to) { cost *= CROWD; }
        self.owed += cost;
        self.busy = (self.owed.floor() as i64).max(1);
        self.owed -= self.busy as f64;
        self.time.walk += self.busy;
        self.to = s.to;
        self.step = Some(s);
        if s.put.is_some() { self.blocked = None; }
        true
    }
    /// The end of a step, with what was put or dug on the way.
    fn arrive(&mut self, w: &mut World, others: &[Body], now: i64, deeds: &mut Vec<Deed>) {
        let s = self.step.take().expect("a step");
        let back = |b: &mut Bot| { b.to = b.at; b.way.clear(); };
        // Told to stop, or not told anything any more: a jump still ends somewhere, but nothing is put or dug.
        let may = self.order.as_ref().is_some_and(|o| now <= o.until && o.act != Act::Halt);
        if !may && (s.put.is_some() || s.dig.iter().any(Option::is_some)) { return back(self); }
        for p in s.dig.into_iter().flatten() { if w.solid(p) { self.dig_away(w, p, now, deeds); } }
        if let Some((p, b)) = s.put {
            let name = b.name();
            // Somebody was faster, or stands there.
            if !w.free(p) || have(&self.bag, &name) == 0 || others.iter().any(|o| o.in_block(p)) { return back(self); }
            w.set(p, b);
            if b == Block::Dirt { self.steps.insert(p); }
            self.take(&name, 1);
            self.did(deeds, now, Did::Place, p);
        }
        if !w.free(s.to) || !w.free(s.to.up(1)) { return back(self); }
        self.at = s.to;
        self.did(deeds, now, if s.cost == 0. { Did::Pushed } else { Did::Step }, s.to);
    }
    fn dig_away(&mut self, w: &mut World, p: Pos, now: i64, deeds: &mut Vec<Deed>) {
        let b = w.get(p);
        w.set(p, Block::Air);
        self.did(deeds, now, Did::Dig, p);
        // Glass breaks for good.
        if b == Block::made("glass") { *w.gone.entry("glass".into()).or_default() += 1; } else { w.drop(p, &b.name(), 1, now); }
        self.hold = now + AFTER_DIG;
    }

    // ---- building ---------------------------------------------------------------------------------

    fn eye(&self, low: bool) -> [f64; 3] { eye(self.at, low) }

    /// The nearest face to put a block against, if one can be seen from here.
    fn can_place(&self, w: &World, p: Pos) -> bool {
        let eye = self.eye(true);
        let c = [f64::from(p.x), f64::from(p.y), f64::from(p.z)];
        p.six().into_iter().filter(|n| w.solid(*n)).any(|n| {
            let d = [n.x - p.x, n.y - p.y, n.z - p.z];
            // The points that Baritone tries: five on top of a block, two on a side.
            let spots: &[[f64; 3]] = if d[1] == -1 { &[[0.5, 0., 0.5], [0.1, 0., 0.5], [0.9, 0., 0.5], [0.5, 0., 0.1], [0.5, 0., 0.9]] } else if d[1] == 1 { &[[0.5, 1., 0.5], [0.1, 1., 0.5], [0.9, 1., 0.5], [0.5, 1., 0.1], [0.5, 1., 0.9]] } else { &[[0.5, 0.25, 0.5], [0.5, 0.75, 0.5]] };
            spots.iter().any(|s| {
                let mut t = [c[0] + s[0], c[1] + s[1], c[2] + s[2]];
                if d[0] != 0 { t[0] = c[0] + f64::from(d[0].max(0)); }
                if d[2] != 0 { t[2] = c[2] + f64::from(d[2].max(0)); }
                // A hair into the block, so that the ray meets it.
                for i in 0..3 { t[i] += f64::from(d[i]) * 0.001; }
                w.ray(eye, t, REACH) == Some((n, p))
            })
        })
    }
    fn can_dig(&self, w: &World, p: Pos) -> bool { can_dig(w, self.at, p) }

    /// Compares a part with the plan: what is to be placed, and what has to go.
    pub fn compare(w: &World, g: &Grid, area: Area) -> (Vec<(Pos, Block)>, Vec<Pos>) {
        let (mut need, mut extra) = (vec![], vec![]);
        for p in area.all() {
            let Some(want) = g.want(p) else { continue };
            let is = w.get(p);
            if is == want || !want.solid() && is.free() { continue; }
            // Earth, stone or a chest where a block belongs is as wrong as another block. Where air belongs it may stay.
            if is.free() || is == Block::Water && want.solid() { need.push((p, want)); } else if want.solid() || matches!(is, Block::Dirt | Block::Made(_)) { extra.push(p); }
        }
        (need, extra)
    }

    fn sees(&self, w: &World, g: &Grid, area: Area) -> (Vec<(Pos, Block)>, Vec<Pos>) {
        let (need, mut extra) = Bot::compare(w, g, area);
        extra.retain(|p| w.get(*p) != Block::Dirt || self.steps.contains(p) || g.want(*p).is_some_and(|b| b.solid()));
        (need, extra)
    }
    #[allow(clippy::too_many_arguments)]
    fn build(&mut self, w: &mut World, others: &[Body], now: i64, site: &std::sync::Arc<Site>, area: Area, off: &[Area], deeds: &mut Vec<Deed>) {
        let grid = self.sites.iter().find(|(s, _)| std::sync::Arc::ptr_eq(s, site)).expect("heard with the order").1.clone();
        let (need, extra) = self.sees(w, &grid, area);
        self.report.need = Goods::new();
        for (_, b) in &need { *self.report.need.entry(b.name().into()).or_default() += 1; }
        // What is wrong but still has to be replaced is needed too.
        for p in &extra { if let Some(b) = grid.want(*p).filter(|b| b.solid()) { *self.report.need.entry(b.name().into()).or_default() += 1; } }
        self.report.extra = extra.len() as u32;
        if need.is_empty() && extra.is_empty() { self.report.how = How::Done; return; }
        // Nobody digs away a chest.
        let extra: Vec<Pos> = extra.into_iter().filter(|p| w.get(*p) != Block::Chest).collect();
        if need.is_empty() && extra.is_empty() { self.report.how = How::Stuck(Why::NoWay); return; }
        // It can go round in circles: dig something away to get at something else, and so on. Then it says so.
        let left = (need.len() + extra.len()) as u32;
        if left < self.best.0 { self.best = (left, now); }
        if now - self.best.1 > GIVE_UP { self.report.how = How::Stuck(Why::NoWay); return; }

        // Something wrong in reach: from one below the feet up (Baritone's breakFromAbove), never what it stands on.
        if let Some(p) = extra.iter().copied().filter(|p| *p != self.at.down(1) && (-1..=5).contains(&(p.y - self.at.y)) && p.far(self.at) < 7. && !off.iter().any(|a| a.has(*p))).find(|p| self.can_dig(w, *p)) {
            self.dig_away(w, p, now, deeds);
            self.busy = DIG as i64;
            self.time.work += self.busy;
            self.placing = false;
            return;
        }
        // Something to place in reach: at the feet or lower, or one higher under something that is there.
        let mut way: Option<(String, Pos)> = None;
        let can: Vec<&(Pos, Block)> = need.iter().filter(|(_, b)| have(&self.bag, &b.name()) > 0).collect();
        if now >= self.hold {
            let mut near: Vec<&(Pos, Block)> = can.iter().copied().filter(|(p, _)| { let d = p.y - self.at.y; (-5..=1).contains(&d) && (d < 1 || w.solid(p.up(1))) && (p.x - self.at.x).abs() <= 5 && (p.z - self.at.z).abs() <= 5 }).collect();
            near.sort_by_key(|(p, _)| (p.x, p.y, p.z));
            for (p, b) in near {
                if *p == self.at || *p == self.at.up(1) || !self.can_place(w, *p) { continue; }
                if let Some(o) = others.iter().find(|o| o.in_block(*p)) { way = Some((o.id.clone(), *p)); continue; }
                w.set(*p, *b);
                self.take(&b.name(), 1);
                self.did(deeds, now, Did::Place, *p);
                self.busy = PLACE + if self.placing { 0 } else { AIM };
                self.time.work += self.busy;
                self.placing = true;
                self.blocked = None;
                return;
            }
        } else if can.iter().any(|(p, _)| p.far(self.at) < 4.) { self.time.work += 1; return; }

        // Walk to where one of the two is possible. Low blocks first.
        self.vain.retain(|_, t| *t > now);
        let open: HashSet<Pos> = can.iter().map(|(p, _)| *p).collect();
        let mut goals: HashMap<Pos, f64> = HashMap::new();
        let mut goal = |p: Pos, y: i32| { let c = 20. * f64::from(y - area.min.y); let e = goals.entry(p).or_insert(c); *e = e.min(c); };
        for (p, _) in &can {
            if open.contains(&p.down(1)) || open.contains(&p.down(2)) || !p.six().iter().any(|n| w.solid(*n)) { continue; }
            let low = w.solid(p.up(1));
            for q in p.sides().into_iter().chain([p.up(1)]).chain(p.sides().into_iter().filter(|_| low).map(|q| q.down(1))) { if w.free(q) && w.free(q.up(1)) { goal(q, p.y); } }
        }
        for p in &extra { for q in p.sides().into_iter().flat_map(|q| [q, q.down(1), q.up(1)]).chain([p.down(2)]) { if w.free(q) && w.free(q.up(1)) && can_dig(w, q, *p) { goal(q, p.y); } } }
        // All that's left is walled in: get at it through what is right, and mend that afterwards.
        if goals.is_empty() { for (p, _) in &can { if p.six().iter().any(|n| w.solid(*n)) { for q in p.sides() { goals.insert(q, 0.); } } } }
        // It stands where it wanted to be and can't do it from here.
        if goals.contains_key(&self.at) { self.vain.insert(self.at, now + 400); }
        for p in self.vain.keys() { goals.remove(p); }
        if can.is_empty() && extra.is_empty() { self.report.how = How::Stuck(Why::Out); return; }
        if !goals.is_empty() && self.walk(w, others, now, goals, Some(area), off) { return; }
        // Nowhere to go. If somebody is in the way, wait a little.
        if let Some((who, p)) = way {
            let since = match &self.blocked { Some((o, q, t)) if *o == who && *q == p => *t, _ => { self.blocked = Some((who.clone(), p, now)); now } };
            if now - since > 40 { self.report.how = How::Stuck(Why::InTheWay { who, at: p }); } else { self.busy = 5; self.time.wait += 5; }
            return;
        }
        let since = self.blocked.get_or_insert((String::new(), self.at, now)).2;
        if now - since > 100 { self.report.how = How::Stuck(if can.is_empty() && !need.is_empty() { Why::Out } else { Why::NoWay }); }
        else { self.busy = self.busy.max(5); self.time.wait += 5; }
    }

    // ---- farming ----------------------------------------------------------------------------------

    fn farm(&mut self, w: &mut World, others: &[Body], now: i64, area: Area, deeds: &mut Vec<Deed>) {
        let soil = |p: &Pos| w.get(p.down(1)) == Block::Farmland;
        let crops = Area { min: Pos { y: area.max.y, ..area.min }, max: area.max };
        let ripe: Vec<Pos> = crops.all().filter(|p| w.get(*p) == Block::Wheat(7)).collect();
        let seeds = have(&self.bag, "wheat_seeds") > 0;
        let bare: Vec<Pos> = if seeds { crops.all().filter(|p| w.get(*p) == Block::Air && soil(p)).collect() } else { vec![] };
        let eye = self.eye(false);
        let near = |p: &Pos, up: f64| { let d = [f64::from(p.x) + 0.5 - eye[0], f64::from(p.y) + up - eye[1], f64::from(p.z) + 0.5 - eye[2]]; (d[0] * d[0] + d[1] * d[1] + d[2] * d[2]).sqrt() <= REACH };
        if let Some(p) = ripe.iter().copied().find(|p| near(p, 0.4)) {
            w.reap(p, now);
            self.did(deeds, now, Did::Reap, p);
            self.busy = REAP;
            self.time.work += REAP;
            return;
        }
        if let Some(p) = bare.iter().copied().find(|p| near(p, 0.)) {
            w.plant(p, now);
            self.take("wheat_seeds", 1);
            self.did(deeds, now, Did::Plant, p);
            self.busy = PLANT;
            self.time.work += PLANT;
            return;
        }
        let mut goals: HashMap<Pos, f64> = ripe.iter().chain(&bare).filter(|p| w.stand(**p)).map(|p| (*p, 0.)).collect();
        let reach = crops.grow(1, 0, 0);
        let fits = |i: &Item| self.room() > 0 || have(&self.bag, i) % 64 != 0;
        let things: Vec<Pos> = w.drops.iter().filter(|d| reach.has(d.at) && matches!(&*d.item, "wheat" | "wheat_seeds") && fits(&d.item)).map(|d| d.at).collect();
        for p in &things { if w.stand(*p) { goals.insert(*p, 0.); } else { for q in p.sides() { if w.stand(q) { goals.insert(q, 0.); } } } }
        if goals.is_empty() {
            let full = self.room() == 0 && w.drops.iter().any(|d| reach.has(d.at));
            self.report.how = if full { How::Stuck(Why::Full) } else { How::Done };
            return;
        }
        // On top of it already, and only waiting for it to be picked up.
        if goals.contains_key(&self.at) { self.busy = 2; self.time.wait += 2; return; }
        if !self.walk(w, others, now, goals, None, &[]) { self.report.how = How::Stuck(Why::NoWay); }
    }

    // ---- fishing ----------------------------------------------------------------------------------

    #[allow(clippy::too_many_arguments)]
    fn fish(&mut self, w: &mut World, others: &[Body], now: i64, stand: Pos, water: Pos, deeds: &mut Vec<Deed>) {
        if self.at != stand {
            if !self.walk(w, others, now, HashMap::from([(stand, 0.)]), None, &[]) { self.report.how = How::Stuck(Why::NoWay); }
            return;
        }
        if self.rod == 0 { if have(&self.bag, "fishing_rod") == 0 { self.report.how = How::Stuck(Why::Out); return; } self.rod = ROD; }
        if self.room() == 0 { self.report.how = How::Stuck(Why::Full); return; }
        self.time.work += 1;
        match self.line {
            Line::In => {
                // Somebody in the line gets the hook.
                let line = |b: &Body| (1..16).any(|k| { let k = f64::from(k) / 16.; let (x, z) = (f64::from(stand.x) + f64::from(water.x - stand.x) * k, f64::from(stand.z) + f64::from(water.z - stand.z) * k); (x - f64::from(b.at.x)).hypot(z - f64::from(b.at.z)) < 0.8 });
                let hooked = others.iter().any(line);
                self.did(deeds, now, Did::Cast, water);
                self.line = Line::Out { bite: now + CAST + if hooked { 0 } else { w.dice.between(BITE_LEAST, BITE_MOST) + w.dice.between(COME_LEAST, COME_MOST) }, hooked };
            }
            Line::Out { bite, hooked } => {
                if now < bite + REACT { return; }
                self.line = Line::In;
                self.busy = LAND;
                if hooked { return; }
                let open = (-2..=2).all(|x| (-2..=2).all(|z| w.get(water.add(x, 0, z)) == Block::Water));
                let r = w.dice.part();
                let what = if r < FISH { if w.dice.chance(0.6) { "cod" } else { "salmon" } } else if open && r > 1. - TREASURE { "treasure" } else { "junk" };
                *self.bag.entry(what.into()).or_default() += 1;
                self.did(deeds, now, Did::Catch, water);
                self.rod -= 1;
                if self.rod == 0 { self.take("fishing_rod", 1); *w.gone.entry("fishing_rod".into()).or_default() += 1; }
            }
        }
    }

    // ---- chests -----------------------------------------------------------------------------------

    #[allow(clippy::too_many_arguments)]
    fn chest(&mut self, w: &mut World, others: &[Body], now: i64, chest: Pos, take: Option<&Goods>, keep: Option<&Goods>, deeds: &mut Vec<Deed>) {
        let c = [f64::from(chest.x) + 0.5, f64::from(chest.y) + 0.5, f64::from(chest.z) + 0.5];
        let sees = |p: Pos| w.ray([f64::from(p.x) + 0.5, f64::from(p.y) + 1.62, f64::from(p.z) + 0.5], c, REACH).is_some_and(|h| h.0 == chest);
        if self.chest.is_none() {
            if !sees(self.at) {
                let goals: HashMap<Pos, f64> = Area::new(chest, chest).grow(3, 1, 2).all().filter(|p| *p != chest.up(1) && w.stand(*p) && sees(*p)).map(|p| (p, if others.iter().any(|b| b.at == p || b.to == p) { 8. } else { 0. })).collect();
                if goals.is_empty() || !self.walk(w, others, now, goals, None, &[]) { self.report.how = How::Stuck(Why::NoWay); }
                return;
            }
            self.busy = OPEN_CHEST;
            self.time.chest += OPEN_CHEST;
            // What to move is settled once it's open.
            self.chest = Some((now + OPEN_CHEST, vec![]));
            return;
        }
        let holds = w.chests.entry(chest).or_default();
        // One stack at a time, so that a halt never has to wait for the rest.
        let next = if let Some(goods) = take {
            let left = self.chest.as_mut().expect("open");
            if left.0 >= 0 { left.0 = -1; left.1 = goods.iter().flat_map(|(k, n)| { let n = (*n).min(have(holds, k)); let s = if &**k == "fishing_rod" { 1 } else { 64 }; (0..n.div_ceil(s)).map(move |i| (k.clone(), s.min(n - i * s))) }).collect(); left.1.reverse(); }
            left.1.pop()
        } else {
            let keep = keep.expect("one of the two");
            let put = without(&self.bag, keep);
            put.into_iter().next().map(|(k, n)| { let n = n.min(if &*k == "fishing_rod" { 1 } else { 64 }); (k, n) })
        };
        let mut full = false;
        if let Some((k, n)) = next {
            if take.is_some() {
                let n = n.min(have(holds, &k)).min(space(&self.bag, &k, SLOTS));
                if n > 0 { let h = holds.get_mut(&k).expect("has some"); *h -= n; if *h == 0 { holds.remove(&k); } *self.bag.entry(k).or_default() += n; self.did(deeds, now, Did::Take, chest); }
                self.busy = MOVE_STACK; self.time.chest += MOVE_STACK;
                return;
            }
            let n = n.min(space(holds, &k, CHEST));
            if n > 0 { *holds.entry(k.clone()).or_default() += n; self.take(&k, n); if &*k == "fishing_rod" && have(&self.bag, &k) == 0 { self.rod = 0; } self.did(deeds, now, Did::Put, chest); self.busy = MOVE_STACK; self.time.chest += MOVE_STACK; return; }
            full = true;
        }
        let holds = w.chests[&chest].clone();
        let room = CHEST.saturating_sub(slots(&holds));
        self.said.push(Up::Chest { bot: self.id.clone(), t: now, at: chest, holds, room });
        self.chest = None;
        self.report.how = if full { How::Stuck(Why::Full) } else { How::Done };
    }

    // ---- what it says -----------------------------------------------------------------------------

    pub fn state(&self, now: i64) -> Up {
        Up::State(State { bot: self.id.clone(), t: now, at: self.at, hp: self.hp, n: self.n, report: self.report.clone(), bag: self.bag.clone(), room: self.room(), rod: self.rod })
    }
    pub fn glance(&mut self, w: &World, what: &Glance) -> Seen {
        match what {
            Glance::Build { site, area } => {
                let grid = match self.sites.iter().find(|(s, _)| std::sync::Arc::ptr_eq(s, site)) { Some((_, g)) => g.clone(), None => { let g = Rc::new(Grid::new(site)); self.sites.push((site.clone(), g.clone())); g } };
                let (n, extra) = self.sees(w, &grid, *area);
                let mut need = Goods::new();
                for (_, b) in n { *need.entry(b.name().into()).or_default() += 1; }
                for p in &extra { if let Some(b) = grid.want(*p).filter(|b| b.solid()) { *need.entry(b.name().into()).or_default() += 1; } }
                Seen::Build { need, extra: extra.len() as u32, lying: 0, steps: extra }
            }
            Glance::Crops { area } => {
                let (mut ripe, mut growing, mut bare) = (0, 0, 0);
                for p in area.all().filter(|p| p.y == area.max.y) { match w.get(p) { Block::Wheat(7) => ripe += 1, Block::Wheat(_) => growing += 1, Block::Air if w.get(p.down(1)) == Block::Farmland => bare += 1, _ => {} } }
                Seen::Crops { ripe, growing, bare, most: (ripe + growing > 0).then(|| "wheat".into()) }
            }
            Glance::Water { area } => {
                let water: Vec<Pos> = area.all().filter(|p| w.get(*p) == Block::Water && w.get(p.up(1)) == Block::Air && w.get(p.up(2)) == Block::Air).collect();
                let wet: HashSet<Pos> = water.iter().copied().collect();
                let mut stands: Vec<Pos> = water.iter().flat_map(|p| p.sides()).filter(|p| !wet.contains(p)).map(|p| p.up(1)).filter(|p| w.stand(*p)).collect();
                stands.sort();
                stands.dedup();
                Seen::Water { water, stands }
            }
        }
    }
}
