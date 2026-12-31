//! A made-up world with made-up bots, a made-up connection between them and the planner, and trouble on purpose.
//!
//! **Nothing here is Minecraft.** Blocks are whole, bots stand in the middle of blocks, nobody is hungry, no monsters come, and
//! chunks are always there. [`rules`] says which numbers are known and which are guesses.

pub mod bot;
pub mod designs;
pub mod dice;
pub mod plays;
pub mod rules;
pub mod scene;
pub mod way;
pub mod world;

use crate::plan::{Boss, Note, Rules, stores::Stores, words::*};
use crate::{Area, Pos};
use bot::{Body, Bot, Deed, Did};
use std::collections::{BTreeMap, VecDeque};
use world::World;

#[derive(Clone, Debug, PartialEq)]
pub enum Trouble {
    /// It dies and drops everything. With a number it stands at the spawn again after that many ticks.
    Die { bot: usize, back: Option<i64> },
    /// Its game closes. With a number it comes back after that many ticks.
    Quit { bot: usize, back: Option<i64> },
    /// The game goes on, but the planner and the bot can't hear each other for so many ticks.
    Cut { bot: usize, ticks: i64 },
    /// Its game stands still for so many ticks.
    Freeze { bot: usize, ticks: i64 },
    /// Somebody takes blocks out of what is built.
    Break { blocks: usize },
    /// Somebody takes things out of a chest.
    Rob { chest: Pos, item: &'static str, left: u32 },
    /// Somebody puts things into a chest.
    Fill { chest: Pos, item: &'static str, n: u32 },
    /// A player who isn't one of the bots stands somewhere for so many ticks.
    Stand { at: Pos, ticks: i64 },
    /// The controller is closed and started again. What it had in mind is gone.
    Restart,
}

/// What a planner says and hears takes this long, there and back.
#[derive(Clone, Copy, Debug)]
pub struct Wire { pub ticks: i64, pub late: i64 }
impl Default for Wire { fn default() -> Self { Wire { ticks: 2, late: 1 } } }

pub struct Yard {
    pub world: World,
    pub bots: Vec<Bot>,
    pub boss: Boss,
    pub now: i64,
    pub deeds: Vec<Deed>,
    pub notes: Vec<(i64, Note)>,
    pub trouble: Vec<(i64, Trouble)>,
    /// Gives the jobs again after the controller was restarted.
    pub jobs: Option<Box<dyn Fn(&mut Boss)>>,
    /// Two bots on the same part at the same time. Has to stay empty.
    pub clashes: Vec<(i64, String, String, Area)>,
    /// Whether to look for those. Not while everybody is meant to work on everything.
    pub watch: bool,
    wire: Wire,
    up: Vec<VecDeque<(i64, Up)>>,
    down: Vec<VecDeque<(i64, Down)>>,
    cut: Vec<i64>,
    back: Vec<Option<i64>>,
    strangers: Vec<(Body, i64)>,
    chests: Vec<Pos>,
}

pub const NAMES: [&str; 12] = ["Alpha", "Bravo", "Charlie", "Delta", "Echo", "Foxtrot", "Golf", "Hotel", "India", "Juliett", "Kilo", "Lima"];

impl Yard {
    /// Bots stand in a row at `spawn`.
    pub fn new(world: World, bots: usize, spawn: Pos, wire: Wire) -> Yard {
        let chests: Vec<Pos> = world.chests.keys().copied().collect();
        let mut world = world;
        let bots: Vec<Bot> = (0..bots).map(|k| Bot::new(NAMES[k], k, spawn.add(k as i32 * 2, 0, 0), world.dice.next())).collect();
        let n = bots.len();
        Yard { boss: Boss::new(Rules::default(), Stores::new(chests.iter().copied())), world, bots, now: 0, deeds: vec![], notes: vec![], trouble: vec![], jobs: None, clashes: vec![], watch: true, wire, up: vec![VecDeque::new(); n], down: vec![VecDeque::new(); n], cut: vec![0; n], back: vec![None; n], strangers: vec![], chests }
    }
    pub fn bodies(&self) -> Vec<Body> { self.bots.iter().filter(|b| b.online && b.hp > 0.).map(Bot::body).chain(self.strangers.iter().map(|s| s.0.clone())).collect() }
    pub fn strangers(&self) -> impl Iterator<Item = &Body> { self.strangers.iter().map(|s| &s.0) }

    fn happen(&mut self, t: Trouble) {
        let now = self.now;
        match t {
            Trouble::Die { bot, back } => if self.bots[bot].online && self.bots[bot].hp > 0. { self.bots[bot].die(&mut self.world, now); self.back[bot] = back.map(|t| now + t); },
            Trouble::Quit { bot, back } => {
                self.bots[bot].forget();
                self.bots[bot].online = false;
                // After it comes back the bot counts orders from the start, as Baritone does with a new connection.
                self.bots[bot].n = 0;
                self.back[bot] = back.map(|t| now + t);
                self.up[bot].clear();
                self.down[bot].clear();
                let id = self.bots[bot].id.clone();
                // Cut off it can't say goodbye either.
                if self.cut[bot] <= now { self.up[bot].push_back((now + self.wire.ticks, Up::Bye { bot: id, why: "disconnected".into() })); }
            }
            Trouble::Cut { bot, ticks } => { self.cut[bot] = now + ticks; self.up[bot].clear(); self.down[bot].clear(); }
            Trouble::Freeze { bot, ticks } => self.bots[bot].frozen_until = now + ticks,
            Trouble::Break { blocks } => {
                let made: Vec<Pos> = self.world.all().all().filter(|p| matches!(self.world.get(*p), world::Block::Made(_))).collect();
                if !made.is_empty() { for _ in 0..blocks { let p = *self.world.dice.one(&made); let b = self.world.get(p); if b.solid() { self.world.set(p, world::Block::Air); *self.world.gone.entry(b.name().into()).or_default() += 1; } } }
            }
            Trouble::Rob { chest, item, left } => { let c = self.world.chests.entry(chest).or_default(); if let Some(n) = c.get_mut(item) && *n > left { *self.world.gone.entry(item.into()).or_default() += *n - left; *n = left; if left == 0 { c.remove(item); } } }
            Trouble::Fill { chest, item, n } => *self.world.chests.entry(chest).or_default().entry(item.into()).or_default() += n,
            Trouble::Stand { at, ticks } => self.strangers.push((Body { id: "Stranger".into(), at, to: at }, now + ticks)),
            Trouble::Restart => {
                let stopped = self.boss.stopped();
                self.boss = Boss::new(Rules::default(), Stores::new(self.chests.iter().copied()));
                if stopped { self.boss.stop(); }
                if let Some(j) = self.jobs.take() { if !stopped { j(&mut self.boss); } self.jobs = Some(j); }
            }
        }
    }

    pub fn tick(&mut self) {
        self.now += 1;
        let now = self.now;
        let mut due = vec![];
        self.trouble.retain(|(t, x)| { if *t <= now { due.push(x.clone()); } *t > now });
        for t in due { self.happen(t); }
        self.strangers.retain(|s| s.1 > now);
        for k in 0..self.bots.len() {
            if self.back[k].is_some_and(|t| t <= now) {
                self.back[k] = None;
                let b = &mut self.bots[k];
                if b.hp <= 0. { b.stand_up(); }
                if !b.online { b.online = true; let id = b.id.clone(); if self.cut[k] <= now { self.up[k].push_back((now + self.wire.ticks, Up::Hello { bot: id })); } }
            }
            let alive = self.bots[k].online && now >= self.bots[k].frozen_until;
            while alive && self.down[k].front().is_some_and(|(t, _)| *t <= now) {
                match self.down[k].pop_front().expect("just seen").1 {
                    Down::Order(o) => if self.bots[k].hp > 0. { self.bots[k].hear(o) } else { self.bots[k].n = self.bots[k].n.max(o.n) },
                    Down::Look { bot, id, what } => { let seen = self.bots[k].glance(&self.world, &what); self.bots[k].said.push(Up::Seen { bot, t: now, id, what: seen }); }
                }
            }
        }
        // Not always the same one first.
        for i in 0..self.bots.len() {
            let k = (i + now as usize) % self.bots.len();
            let id = &self.bots[k].id;
            let others: Vec<Body> = self.bodies().into_iter().filter(|b| b.id != *id).collect();
            let alive = self.bots[k].hp > 0.;
            self.bots[k].tick(&mut self.world, &others, now, &mut self.deeds);
            // It fell to death.
            if alive && self.bots[k].hp <= 0. { self.back[k] = Some(now + rules::RESPAWN); }
        }
        self.world.tick(now);
        if self.watch { self.look_for_clashes(); }
        for k in 0..self.bots.len() {
            if !self.bots[k].online || now < self.bots[k].frozen_until { continue; }
            let mut say = std::mem::take(&mut self.bots[k].said);
            if (now + k as i64) % rules::SAY == 0 { say.push(self.bots[k].state(now)); }
            if self.cut[k] > now { continue; }
            for u in say { let t = self.arrives(self.up[k].back().map(|m| m.0)); self.up[k].push_back((t, u)); }
        }
        for k in 0..self.bots.len() { while self.up[k].front().is_some_and(|(t, _)| *t <= now) { let u = self.up[k].pop_front().expect("just seen").1; self.boss.hear(u, now); } }
        let (down, notes) = self.boss.tick(now);
        self.notes.extend(notes.into_iter().map(|n| (now, n)));
        for d in down {
            let Some(k) = self.bots.iter().position(|b| b.id == d.bot()) else { continue };
            if !self.bots[k].online || self.cut[k] > now { continue; }
            let t = self.arrives(self.down[k].back().map(|m| m.0));
            self.down[k].push_back((t, d));
        }
    }
    /// Never before what was sent earlier.
    fn arrives(&mut self, last: Option<i64>) -> i64 { (self.now + self.wire.ticks + self.world.dice.between(0, self.wire.late)).max(last.unwrap_or(0)) }
    fn look_for_clashes(&mut self) {
        // Whoever takes away its own steps may do that everywhere.
        let all = |b: &Bot| matches!(&b.order, Some(Order { act: Act::Build { site, area, .. }, .. }) if *area == site.area);
        let parts: Vec<(usize, Area)> = self.bots.iter().enumerate().filter(|(_, b)| !all(b)).filter_map(|(k, b)| Some((k, b.part(self.now)?))).collect();
        for (i, (a, x)) in parts.iter().enumerate() { for (b, y) in &parts[..i] { if x.meets(y) { self.clashes.push((self.now, self.bots[*a].id.clone(), self.bots[*b].id.clone(), *x)); } } }
    }

    /// Runs until `done` says so, or until `most` ticks have gone by. Says how many ticks it took.
    pub fn run(&mut self, most: i64, mut done: impl FnMut(&Yard) -> bool) -> Option<i64> {
        let from = self.now;
        while self.now - from < most { self.tick(); if done(self) { return Some(self.now - from); } }
        None
    }
    /// Everybody says hello, and the planner is ready.
    pub fn warm_up(&mut self) { self.run(110, |_| false); }

    /// Everything there is of each thing, wherever it is. Building and carrying change nothing about it.
    pub fn count(&self) -> BTreeMap<String, u32> {
        let mut g: BTreeMap<String, u32> = BTreeMap::new();
        let mut add = |k: &str, n: u32| *g.entry(k.into()).or_default() += n;
        for b in &self.bots { for (k, n) in &b.bag { add(k, *n); } }
        for c in self.world.chests.values() { for (k, n) in c { add(k, *n); } }
        for d in &self.world.drops { add(&d.item, d.n); }
        for (k, n) in &self.world.gone { add(k, *n); }
        for p in self.world.all().all() { match self.world.get(p) { b @ world::Block::Made(_) => add(&b.name(), 1), world::Block::Dirt if p.y >= 3 => add("dirt", 1), _ => {} } }
        g
    }
    pub fn done(&self, did: Did) -> usize { self.deeds.iter().filter(|d| d.did == did).count() }
}
