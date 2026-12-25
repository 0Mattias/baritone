//! Several bots in one world with one goal. Each has a [`Brain`] of its own. What one of them sees or finds out all of them know, and this
//! says who does what.

use crate::brain::team::{Job, Mate, Team};
use crate::brain::{Brain, Policy};
use crate::order::{Find, Order};
use crate::play::{Mark, Tale};
use crate::sight::{Dim, Sight, Spot};
use crate::things::{Bag, Item};
use crate::world::{Common, DT, Rules, World};
use std::collections::BTreeMap;

pub struct Crew {
    pub brains: Vec<Brain>,
    pub mates: Vec<Mate>,
    builder: usize,
    keeper: usize,
    /// When there last was a bed for everybody
    called: f64,
    /// How many stay at home
    pub home: usize,
    /// Since when each of them hasn't got away from where it is, and with how much in its bag
    stays: Vec<(f64, f64, f64, u32)>,
}

impl Crew {
    pub fn new(n: usize, policy: Policy) -> Crew {
        let policy = Policy { stash: n > 1, ..policy };
        let mate = Mate { up: false, dim: Dim::Overworld, x: 0.0, z: 0.0, deep: 0.0, hp: 20.0, armour: 0.0, bag: Bag::default(), wears: vec![], order: Order::Wait, leg: None, bed: false, lost: None };
        Crew { brains: (0..n).map(|_| Brain::new(policy)).collect(), mates: vec![mate; n], builder: 0, keeper: 0, called: -100.0, home: 0, stays: vec![(0.0, 0.0, 0.0, 0); n] }
    }

    /// What bot `i` does next
    pub fn think(&mut self, i: usize, s: &Sight) -> Order {
        if self.brains.len() == 1 {
            return self.brains[0].think(s);
        }
        self.hear(i, s);
        self.share_out();
        let team = Team {
            me: i,
            mates: self.mates.clone(),
            job: if i >= self.brains.len() - self.home { Job::Home } else { Job::Nether },
            builder: self.builder,
            keeper: self.keeper,
            bed_time: self.bed_time(s.day, s.t),
        };
        self.brains[i].mem.taken = self.taken(i);
        self.brains[i].team = Some(team);
        let order = if self.makes_room(i, s) {
            let b = &mut self.brains[i];
            b.why = "make room, there are too many in this hole".into();
            b.by_guard = true;
            let has = s.bag.count(Item::Cobble);
            if !matches!(b.order, Order::Mine { what: Find::Stone, n } if n > has) {
                b.order = Order::Mine { what: Find::Stone, n: has + 8 };
            }
            b.order.clone()
        } else {
            self.brains[i].think(s)
        };
        self.mates[i].order = order.clone();
        self.mates[i].leg = self.brains[i].leg();
        self.tell(i);
        order
    }

    /// Several of them in one narrow hole are in each other's way and none gets out. One goes at a time, and the others dig into the wall
    fn makes_room(&mut self, i: usize, s: &Sight) -> bool {
        let has: u32 = s.bag.list().iter().filter(|b| !matches!(b.0, Item::Cobble | Item::Junk)).map(|b| (b.0 as u32 + 1) * b.1).sum();
        let (since, x, z, had) = self.stays[i];
        if s.far(x, z) > 2.5 || has != had || s.dead {
            self.stays[i] = (s.t, s.x, s.z, has);
            return false;
        }
        let moves = |o: &Order| matches!(o, Order::Go { .. } | Order::Hunt { .. } | Order::Mine { .. } | Order::Surface | Order::FillBucket);
        if s.t - since < 30.0 || !moves(&self.brains[i].order) || s.hp < 12.0 || s.wet || s.in_lava || s.bag.best_pick().is_none() {
            return false;
        }
        let me = &self.mates[i];
        let wedged = |j: usize| {
            let m = &self.mates[j];
            j == i || m.up && m.dim == me.dim && s.far(m.x, m.z) < 1.8 && (m.deep - me.deep).abs() < 3.0 && moves(&self.brains[j].order) && s.t - self.stays[j].0 > 20.0
        };
        let all: Vec<usize> = (0..self.mates.len()).filter(|&j| wedged(j)).collect();
        all.len() > 1 && all[(s.t / 15.0) as usize % all.len()] != i
    }

    /// Bot `i` is gone for now, or back
    pub fn lost(&mut self, i: usize) {
        self.mates[i].up = false;
    }

    fn hear(&mut self, i: usize, s: &Sight) {
        let b = &self.brains[i];
        self.mates[i] = Mate {
            up: !s.dead,
            dim: s.dim,
            x: s.x,
            z: s.z,
            deep: s.deep,
            hp: s.hp,
            armour: s.armour(),
            bag: s.bag.clone(),
            wears: s.worn.iter().chain([&s.shield]).flatten().map(|t| t.item).collect(),
            order: self.mates[i].order.clone(),
            leg: self.mates[i].leg,
            bed: s.bag.has(Item::Bed) || s.things.iter().any(|t| t.item == Item::Bed && s.far(t.x, t.z) < 90.0),
            lost: b.mem.lost.as_ref().filter(|l| s.t - l.at < 600.0).map(|l| l.bag.clone()),
        };
        // what comes into view for one of them comes into view for all
        for (j, b) in self.brains.iter_mut().enumerate() {
            if j != i {
                b.mem.learn(s.dim, &s.fresh);
            }
        }
    }

    /// What it has found out by thinking
    fn tell(&mut self, i: usize) {
        let m = &mut self.brains[i].mem;
        let gone = std::mem::take(&mut m.gone);
        // where one has died twice, or two of them once, nobody goes for a while
        let grave = m.graves.last().copied();
        let squares = std::mem::take(&mut m.new_squares);
        let camps = m.camps.clone();
        let (chest, stashed, up, down, rays, stronghold, eyes, open) = (m.stash, m.stashed.clone(), m.overworld_portal, m.nether_portal, m.rays.clone(), m.stronghold, m.missing_eyes, m.end_open);
        for (j, b) in self.brains.iter_mut().enumerate() {
            if j == i {
                continue;
            }
            let m = &mut b.mem;
            for &(dim, spot, x, z) in &gone {
                m.drop_spot(dim, spot, x, z);
            }
            m.seen.extend(squares.iter().copied());
            for c in &camps {
                match m.camps.iter_mut().find(|o| (o.0 - c.0).hypot(o.1 - c.1) < 24.0) {
                    Some(o) => o.2 = o.2.max(c.2),
                    None => m.camps.push(*c),
                }
            }
            if let Some(g) = grave
                && !m.graves.contains(&g)
            {
                m.graves.push(g);
            }
            m.stash = chest;
            m.stashed = stashed.clone();
            m.overworld_portal = up;
            m.nether_portal = down;
            m.rays = rays.clone();
            m.stronghold = stronghold;
            m.missing_eyes = eyes;
            m.end_open = open;
        }
    }

    fn share_out(&mut self) {
        // whoever is furthest on the way to it makes the portal
        let done = |m: &Mate| if !m.up || m.dim != Dim::Overworld { 0 } else { 1 + 100 * m.has(Item::Obsidian) + 60 * m.has(Item::DiamondPick).min(1) + 3 * m.has(Item::Diamond).min(5) + 2 * m.has(Item::IronPick).min(1) + if m.armour >= 13.0 { 55 } else { 0 } };
        let best = (0..self.mates.len()).max_by_key(|&i| (done(&self.mates[i]), usize::MAX - i)).unwrap();
        // as long as it has nothing for it yet, the first one with diamonds takes over
        let now = &self.mates[self.builder];
        let begun = if now.has(Item::DiamondPick) + now.has(Item::Obsidian) > 0 { 50 } else { 8 };
        if !self.mates[self.builder].up || done(&self.mates[best]) > done(&self.mates[self.builder]) + begun {
            self.builder = best;
        }
        if self.home > 0 && self.mates[self.mates.len() - 1].up {
            self.keeper = self.mates.len() - 1;
            return;
        }
        let eyes = |m: &Mate| if !m.up || m.dim != Dim::Overworld { 0 } else { 1 + 30 * m.has(Item::Eye) + 3 * m.has(Item::Pearl) + 3 * m.has(Item::BlazeRod) + 2 * m.has(Item::BlazePowder) };
        let best = (0..self.mates.len()).max_by_key(|&i| (eyes(&self.mates[i]), usize::MAX - i)).unwrap();
        let now = &self.mates[self.keeper];
        if !now.up || now.dim != Dim::Overworld || eyes(&self.mates[best]) > eyes(now) + 20 {
            self.keeper = best;
        }
    }

    fn bed_time(&mut self, day: f64, t: f64) -> bool {
        let up = |m: &&Mate| m.dim == Dim::Overworld;
        let all = (635.0..1120.0).contains(&day) && self.mates.iter().filter(up).all(|m| m.up && m.bed);
        if all {
            self.called = t;
        }
        // a bed that is just being put down is nowhere for a moment
        all || (635.0..1120.0).contains(&day) && t - self.called < 5.0
    }

    /// Places where one of the others is already at it
    fn taken(&self, i: usize) -> Vec<(Dim, Spot, f64, f64)> {
        let mut all = vec![];
        for (j, m) in self.mates.iter().enumerate() {
            if j == i || !m.up {
                continue;
            }
            let spots: &[Spot] = match m.order {
                Order::Hunt { .. } => &[Spot::Animals, Spot::Sheep],
                Order::Go { x, z } => {
                    // on the way there counts as well
                    for spot in [Spot::Animals, Spot::Sheep, Spot::Beds, Spot::Hay] {
                        all.push((m.dim, spot, x, z));
                    }
                    &[]
                }
                _ => &[],
            };
            for &spot in spots {
                all.push((m.dim, spot, m.x, m.z));
            }
        }
        all
    }
}

pub trait Look {
    fn step(&mut self, _all: &[World], _c: &Common, _crew: &Crew) {}
}

impl Look for () {}

pub struct Setup {
    pub bots: usize,
    pub home: usize,
    /// They know nothing of each other. To see what sharing the world alone does
    pub strangers: bool,
}

/// One world with a crew in it, until one of them has the elytra. Marks are for whoever is first
pub fn play(seed: u64, rules: Rules, policy: Policy, hours: f64, setup: &Setup, look: &mut impl Look) -> Tale {
    let n = setup.bots;
    let mut all: Vec<World> = (0..n)
        .map(|i| {
            let mut w = World::new(seed, rules);
            w.id = i as u8;
            w.dice = crate::dice::Dice::new(seed ^ 0xb07 ^ (i as u64) << 32);
            w
        })
        .collect();
    let mut c = all[0].common();
    let mut crew = if setup.strangers { Crew { brains: (0..n).map(|_| Brain::new(policy)).collect(), ..Crew::new(n, policy) } } else { Crew::new(n, policy) };
    crew.home = setup.home;
    let mut tale = Tale::new(seed);
    for w in &mut all {
        w.lend(&mut c);
        w.look_first();
        w.lend(&mut c);
    }
    let mut last = vec![Order::Wait; n];
    'over: while all[0].t < hours * 3600.0 {
        let here: Vec<_> = all.iter().map(|w| (w.dim, w.x, w.z, w.deep, w.dead, w.asleep)).collect();
        let mut morning = false;
        for i in 0..n {
            let w = &mut all[i];
            let near = |o: &(Dim, f64, f64, f64, bool, bool)| o.0 == w.dim && !o.4 && (o.1 - w.x).hypot(o.2 - w.z) < 48.0 && (o.3 - w.deep).abs() < 24.0;
            w.company = here.iter().enumerate().filter(|(j, o)| *j != i && near(o)).count() as u32;
            w.others_up = here.iter().enumerate().any(|(j, o)| j != i && o.0 == Dim::Overworld && !o.5);
            w.lend(&mut c);
            let sight = w.sight();
            let order = if setup.strangers { crew.brains[i].think(&sight) } else { crew.think(i, &sight) };
            let b = &crew.brains[i];
            let o = tale.orders.entry(order.kind()).or_insert((0, 0.0, order.status()));
            if order != last[i] {
                o.0 += 1;
                tale.guarded += b.by_guard as u32;
            }
            o.1 += DT;
            w.step(&order);
            morning |= w.morning;
            last[i] = order;
            for m in Mark::ALL {
                if !tale.marks.contains_key(&m) && m.reached(w, b) {
                    tale.marks.insert(m, w.t);
                }
            }
            w.lend(&mut c);
        }
        if morning {
            all.iter_mut().for_each(|w| w.day = 0.0);
        }
        look.step(&all, &c, &crew);
        if tale.marks.contains_key(&Mark::Elytra) {
            break 'over;
        }
    }
    tale.t = all[0].t;
    for (w, b) in all.iter().zip(&crew.brains) {
        tale.deaths.extend(w.deaths.iter().cloned());
        tale.hung += b.hung;
        tale.stuck += b.stuck;
        tale.kills += w.kills;
        tale.walked += w.walked;
        for (k, v) in &b.troubles {
            *tale.troubles.entry(*k).or_default() += v;
        }
        for (item, k) in w.bag.list() {
            match tale.bag.iter_mut().find(|b| b.0 == item) {
                Some(b) => b.1 += k,
                None => tale.bag.push((item, k)),
            }
        }
    }
    tale.last = crew.brains[0].why.clone();
    tale
}

/// Nothing comes from nothing: what there is of each thing has to be what the world gave less what was used up
pub fn balance(all: &[World], c: &Common) -> BTreeMap<Item, (i64, i64)> {
    let mut off = BTreeMap::new();
    for &item in Item::ALL {
        let made: i64 = all.iter().map(|w| w.made[item as usize]).sum();
        let shared = c.things.iter().filter(|t| t.1.item == item).count() as i64 + c.stashes.iter().map(|s| &s.bag).chain(c.piles.iter().map(|p| &p.bag)).map(|b| b.count(item) as i64).sum::<i64>();
        let there = shared + all.iter().map(|w| w.everywhere(item)).sum::<i64>();
        if made != there {
            off.insert(item, (made, there));
        }
    }
    off
}
