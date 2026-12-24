//! One run: a brain, a world, and what came of it.

use crate::brain::{Brain, Policy};
use crate::order::{Order, Status};
use crate::sight::{Dim, Spot, Why};
use crate::things::Item;
use crate::world::{DT, Death, Rules, World};
use std::collections::BTreeMap;

/// The way there, for counting how far a run got
#[derive(Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Debug)]
pub enum Mark {
    Wood,
    StonePick,
    Food,
    Iron,
    Armour,
    Diamond,
    Obsidian,
    Nether,
    Rod,
    Pearl,
    Eyes,
    Stronghold,
    End,
    OuterIslands,
    Ship,
    Elytra,
}

impl Mark {
    pub const ALL: [Mark; 16] = [
        Mark::Wood,
        Mark::StonePick,
        Mark::Food,
        Mark::Iron,
        Mark::Armour,
        Mark::Diamond,
        Mark::Obsidian,
        Mark::Nether,
        Mark::Rod,
        Mark::Pearl,
        Mark::Eyes,
        Mark::Stronghold,
        Mark::End,
        Mark::OuterIslands,
        Mark::Ship,
        Mark::Elytra,
    ];

    pub fn words(self) -> &'static str {
        match self {
            Mark::Wood => "wood",
            Mark::StonePick => "stone pickaxe",
            Mark::Food => "cooked food",
            Mark::Iron => "iron",
            Mark::Armour => "iron armour",
            Mark::Diamond => "diamonds",
            Mark::Obsidian => "obsidian",
            Mark::Nether => "Nether",
            Mark::Rod => "blaze rods",
            Mark::Pearl => "ender pearls",
            Mark::Eyes => "12 eyes",
            Mark::Stronghold => "stronghold",
            Mark::End => "the End",
            Mark::OuterIslands => "outer islands",
            Mark::Ship => "End ship",
            Mark::Elytra => "elytra",
        }
    }

    pub(crate) fn reached(self, w: &World, b: &Brain) -> bool {
        let has = |i: Item| w.bag.has(i);
        match self {
            Mark::Wood => has(Item::Log),
            Mark::StonePick => has(Item::StonePick),
            Mark::Food => has(Item::Meat) || has(Item::Bread),
            Mark::Iron => has(Item::Iron),
            Mark::Armour => w.worn.iter().flatten().filter_map(|t| t.item.armour()).map(|a| a.0).sum::<f64>() >= 13.0,
            Mark::Diamond => has(Item::Diamond),
            Mark::Obsidian => has(Item::Obsidian),
            Mark::Nether => w.dim == Dim::Nether,
            Mark::Rod => has(Item::BlazeRod),
            Mark::Pearl => has(Item::Pearl),
            Mark::Eyes => w.bag.count(Item::Eye) >= 11,
            Mark::Stronghold => b.mem.missing_eyes.is_some(),
            Mark::End => w.dim == Dim::End,
            Mark::OuterIslands => w.dim == Dim::End && w.x.hypot(w.z) > 1000.0,
            Mark::Ship => w.dim == Dim::End && b.mem.any(Dim::End, Spot::Ship),
            Mark::Elytra => has(Item::Elytra),
        }
    }
}

/// How one run went
#[derive(Clone, Debug)]
pub struct Tale {
    pub seed: u64,
    /// When each thing was there for the first time, in seconds
    pub marks: BTreeMap<Mark, f64>,
    pub deaths: Vec<Death>,
    pub t: f64,
    pub orders: BTreeMap<&'static str, (u32, f64, Status)>,
    pub guarded: u32,
    pub hung: u32,
    pub stuck: u32,
    pub kills: u32,
    pub walked: f64,
    /// What it was at when the time was up
    pub last: String,
    pub bag: Vec<(Item, u32)>,
    pub troubles: BTreeMap<(&'static str, Why), u32>,
}

impl Tale {
    pub fn new(seed: u64) -> Tale {
        Tale {
            seed,
            marks: BTreeMap::new(),
            deaths: Vec::new(),
            t: 0.0,
            orders: BTreeMap::new(),
            guarded: 0,
            hung: 0,
            stuck: 0,
            kills: 0,
            walked: 0.0,
            last: String::new(),
            bag: Vec::new(),
            troubles: BTreeMap::new(),
        }
    }

    pub fn won(&self) -> Option<f64> {
        self.marks.get(&Mark::Elytra).copied()
    }

    pub fn furthest(&self) -> Option<Mark> {
        self.marks.keys().max().copied()
    }
}

/// Something that watches a run, for tests and films
pub trait Watch {
    fn step(&mut self, _w: &World, _b: &Brain, _order: &Order) {}
}

impl Watch for () {}

pub fn play(seed: u64, rules: Rules, policy: Policy, hours: f64, watch: &mut impl Watch) -> Tale {
    let mut w = World::new(seed, rules);
    let mut b = Brain::new(policy);
    let mut tale = Tale::new(seed);
    w.look_first();
    let mut last = Order::Wait;
    while w.t < hours * 3600.0 {
        let sight = w.sight();
        let order = b.think(&sight);
        let n = tale.orders.entry(order.kind()).or_insert((0, 0.0, order.status()));
        if order != last {
            n.0 += 1;
            tale.guarded += b.by_guard as u32;
        }
        n.1 += DT;
        w.step(&order);
        watch.step(&w, &b, &order);
        for m in Mark::ALL {
            if !tale.marks.contains_key(&m) && m.reached(&w, &b) {
                tale.marks.insert(m, w.t);
            }
        }
        last = order;
        if tale.marks.contains_key(&Mark::Elytra) {
            break;
        }
    }
    tale.t = w.t;
    tale.deaths = w.deaths;
    tale.hung = b.hung;
    tale.stuck = b.stuck;
    tale.kills = w.kills;
    tale.walked = w.walked;
    tale.last = b.why;
    tale.troubles = b.troubles;
    tale.bag = w.bag.list();
    tale
}

/// Many runs at once, on all cores
pub fn many(seeds: std::ops::Range<u64>, rules: Rules, policy: Policy, hours: f64) -> Vec<Tale> {
    on_all_cores(seeds, |seed| play(seed, rules, policy, hours, &mut ()))
}

pub fn on_all_cores(seeds: std::ops::Range<u64>, one: impl Fn(u64) -> Tale + Sync) -> Vec<Tale> {
    let next = std::sync::atomic::AtomicU64::new(seeds.start);
    let cores = std::thread::available_parallelism().map_or(4, |n| n.get());
    let mut all: Vec<Tale> = std::thread::scope(|s| {
        let go = || {
            let mut mine = Vec::new();
            loop {
                let seed = next.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
                if seed >= seeds.end {
                    return mine;
                }
                mine.push(one(seed));
            }
        };
        let threads: Vec<_> = (0..cores).map(|_| s.spawn(go)).collect();
        threads.into_iter().flat_map(|t| t.join().unwrap()).collect()
    });
    all.sort_by_key(|t| t.seed);
    all
}

/// Writes down a run for the film: every few seconds where it is, how it is and why it does what it does, and each chunk once when it
/// comes into view
pub struct Film {
    pub out: String,
    next: f64,
    seen: std::collections::HashSet<(Dim, i32, i32)>,
    deaths: usize,
}

impl Film {
    pub fn new() -> Film {
        Film { out: String::new(), next: 0.0, seen: Default::default(), deaths: 0 }
    }
}

impl Default for Film {
    fn default() -> Film {
        Film::new()
    }
}

impl Watch for Film {
    fn step(&mut self, w: &World, b: &Brain, order: &Order) {
        use std::fmt::Write;
        let died = w.deaths.len() > self.deaths;
        self.deaths = w.deaths.len();
        if w.t < self.next && !died && !w.bag.has(Item::Elytra) {
            return;
        }
        self.next = w.t + 2.0;
        let v = crate::world::VIEW;
        let (cx, cz) = (crate::world::chunk(w.x), crate::world::chunk(w.z));
        for x in cx - v..=cx + v {
            for z in cz - v..=cz + v {
                if self.seen.insert((w.dim, x, z)) {
                    let c = w.map.look(w.dim, x, z);
                    let _ = writeln!(self.out, "c\t{:?}\t{x}\t{z}\t{:?}\t{}\t{}\t{}", w.dim, c.land, c.water as u8, (c.lava > 0) as u8, (c.city as u8) + 2 * (c.ship as u8));
                }
            }
        }
        let marks: u32 = Mark::ALL.iter().enumerate().map(|(i, m)| (m.reached(w, b) as u32) << i).sum();
        let armour: f64 = w.worn.iter().flatten().filter_map(|t| t.item.armour()).map(|a| a.0).sum();
        let _ = writeln!(
            self.out,
            "s\t{:.1}\t{:?}\t{:.1}\t{:.1}\t{:.0}\t{:.1}\t{:.1}\t{armour}\t{}\t{}\t{marks}\t{}\t{}\t{}\t{}",
            w.t, w.dim, w.x, w.z, w.deep, w.hp, w.food, order.kind(), b.why, b.by_guard as u8, w.dark() as u8,
            if died { w.deaths.last().unwrap().cause.words() } else { String::new() }, w.beasts.iter().filter(|m| m.angry).count()
        );
    }
}
