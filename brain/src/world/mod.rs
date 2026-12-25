//! A made-up Minecraft, just real enough to fail in. Four ticks a second. One [`World`] has one bot in it.
//!
//! It is no copy of the game: there are chunks with things in them instead of single blocks, and a bot is a point. What it does have is
//! what kills a bot or keeps it from getting on: distance, darkness, hunger, mobs that chase and shoot, tools that break, bags that fill
//! up, lava, long falls, and orders that hang. It never tells the brain more than a client could know.

pub mod act;
pub mod hands;
pub mod lands;
pub mod mobs;

use crate::dice::Dice;
use crate::order::{Can, Find, Order};
use crate::sight::{Dim, How, Kind, Mob, Seen, Sight, Thing};
use crate::things::{Bag, Item, Tool};
use lands::{Cell, Land, Lands, Map};
use std::collections::HashSet;

/// Seconds in one step
pub const DT: f64 = 0.25;
/// Chunks that the server sends, each way
pub const VIEW: i32 = 8;

/// Everything about the world that is a guess and could be worse. 1 is what I think
#[derive(Clone, Copy, PartialEq, Debug)]
pub struct Rules {
    pub lands: Lands,
    /// How hard mobs hit
    pub bite: f64,
    /// How many mobs there are
    pub crowd: f64,
    /// How often its own hits land, and how well it keeps out of theirs
    pub fencing: f64,
    /// Falls, slips and lava on the way
    pub clumsy: f64,
    /// How often an order hangs without a word
    pub hangs: f64,
    /// How fast it walks, digs and bridges
    pub quick: f64,
    /// The server doesn't tell clients where ores are, like many do against x-ray
    pub hidden_ores: bool,
    pub can: Can,
}

impl Default for Rules {
    fn default() -> Rules {
        Rules {
            lands: Lands { plenty: 1.0, far: 1.0 },
            bite: 1.0,
            crowd: 1.0,
            fencing: 1.0,
            clumsy: 1.0,
            hangs: 1.0,
            quick: 1.0,
            hidden_ores: false,
            can: Can::ALL,
        }
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Debug)]
pub enum Cause {
    By(Kind),
    Lava,
    Fire,
    Fall,
    Void,
    Dragon,
    BedBlewUp,
}

impl Cause {
    pub fn words(self) -> String {
        match self {
            Cause::By(k) => {
                let mut s = String::new();
                for c in format!("{k:?}").chars() {
                    if c.is_uppercase() && !s.is_empty() {
                        s.push(' ');
                    }
                    s.extend(c.to_lowercase());
                }
                s
            }
            Cause::BedBlewUp => "bed that blew up".into(),
            other => format!("{other:?}").to_lowercase(),
        }
    }
}

#[derive(Clone, Copy, Debug)]
pub struct Beast {
    pub id: u32,
    pub kind: Kind,
    pub hp: f64,
    pub x: f64,
    pub z: f64,
    pub angry: bool,
    pub wait: f64,
}

#[derive(Clone, Debug)]
pub struct Stash {
    pub dim: Dim,
    pub x: f64,
    pub z: f64,
    pub bag: Bag,
}

/// What lies on the ground where the bot died
#[derive(Clone, Debug)]
pub struct Pile {
    pub dim: Dim,
    pub x: f64,
    pub z: f64,
    pub deep: f64,
    pub bag: Bag,
    /// Seconds that somebody was near enough for it to age. It is gone after 300
    pub age: f64,
}

#[derive(Clone, Copy, Debug)]
pub struct Portal {
    pub dim: Dim,
    pub x: f64,
    pub z: f64,
    pub lit: bool,
}

#[derive(Clone, Copy, Debug)]
pub struct Dragon {
    pub hp: f64,
    pub crystals: u32,
    /// Two of the crystals are in cages
    pub caged: u32,
    /// Seconds left that it sits on the portal, or until it does
    pub sits: f64,
    pub next: f64,
}

#[derive(Clone, Debug, Default)]
pub struct Work {
    pub phase: u8,
    pub timer: f64,
    pub to: Option<(f64, f64)>,
    pub took: f64,
    pub hung: bool,
    pub n: u32,
}

#[derive(Clone, Debug)]
pub struct Death {
    pub t: f64,
    pub dim: Dim,
    pub cause: Cause,
    pub doing: &'static str,
    pub dark: bool,
    pub under: bool,
    pub armour: f64,
}

/// What bots in one world have in common. Each of them is a [`World`] of its own, and before its step it gets this lent, see [`World::lend`]
pub struct Common {
    pub map: Map,
    pub things: Vec<(Dim, Thing)>,
    pub stashes: Vec<Stash>,
    pub piles: Vec<Pile>,
    pub portals: Vec<Portal>,
    pub poured: u32,
    pub poured_at: (f64, f64),
    pub end_open: bool,
    pub dragon: Dragon,
    pub gateway: Option<(f64, f64)>,
    pub bridge: HashSet<(i32, i32)>,
}

pub struct World {
    pub rules: Rules,
    /// Which one of a crew
    pub id: u8,
    /// Others within sight of the same mobs. The game keeps as many mobs around two players side by side as around one
    pub company: u32,
    /// Somebody else in the Overworld isn't in bed, so the night goes on
    pub others_up: bool,
    /// In bed, and long enough for the night to pass
    pub asleep: bool,
    /// The night has just passed
    pub morning: bool,
    /// Where something was built over nothing. It stays
    pub bridge: HashSet<(i32, i32)>,
    pub map: Map,
    pub dice: Dice,
    pub t: f64,
    pub day: f64,
    pub dim: Dim,
    pub x: f64,
    pub z: f64,
    pub deep: f64,
    pub hp: f64,
    pub food: f64,
    pub full: f64,
    tired: f64,
    heal: f64,
    pub dead: bool,
    pub burning: f64,
    /// Seconds until it is out of the lava, if it tries
    pub lava: Option<f64>,
    pub shut_in: bool,
    pub air: f64,
    /// Under a roof two blocks high, that endermen don't fit under
    pub roofed: bool,
    /// Seconds that nothing can hurt it after a hit
    spared: f64,
    pub bag: Bag,
    pub worn: [Option<Tool>; 4],
    pub shield: Option<Tool>,
    pub start: (f64, f64),
    pub spawn: Option<(f64, f64)>,
    pub things: Vec<(Dim, Thing)>,
    pub stashes: Vec<Stash>,
    pub piles: Vec<Pile>,
    pub portals: Vec<Portal>,
    pub beasts: Vec<Beast>,
    next_id: u32,
    spawner: f64,
    pub eye: Option<(f64, f64, f64)>,
    pub poured: u32,
    pub poured_at: (f64, f64),
    /// Seconds that it has looked for the portal room
    pub searched: f64,
    /// The ship that it climbs, and for how long already
    pub climbs: Option<(i32, i32)>,
    pub climbed: f64,
    /// Where it has bridged since the last ground
    pub trail: Vec<(f64, f64)>,
    pub end_open: bool,
    pub dragon: Dragon,
    pub gateway: Option<(f64, f64)>,
    pub work: Option<(Order, Work)>,
    pub how: How,
    doing: &'static str,
    moving: bool,
    in_stronghold: bool,
    swing: f64,
    tunnel_wait: f64,
    /// It never shoots, because no order says so
    pub melee: bool,
    at: Option<(Dim, i32, i32)>,
    told: HashSet<(Dim, i32, i32)>,
    fresh: Vec<Seen>,
    pub deaths: Vec<Death>,
    pub kills: u32,
    pub walked: f64,
    /// Things that came from the ground, a mob or a chest, less what was used up. For the check that nothing comes from nothing
    pub made: [i64; Item::ALL.len()],
}

pub fn chunk(v: f64) -> i32 {
    (v / 16.0).floor() as i32
}

impl World {
    pub fn new(seed: u64, rules: Rules) -> World {
        let mut map = Map::new(seed, rules.lands);
        // the game looks for dry land for the first spawn
        let mut start = (8.0, 8.0);
        'out: for r in 0..200i32 {
            for cx in -r..=r {
                for cz in -r..=r {
                    if cx.abs().max(cz.abs()) == r && map.look(Dim::Overworld, cx, cz).land != Land::Ocean {
                        start = (cx as f64 * 16.0 + 8.0, cz as f64 * 16.0 + 8.0);
                        break 'out;
                    }
                }
            }
        }
        map.cell(Dim::Overworld, chunk(start.0), chunk(start.1));
        World {
            rules,
            id: 0,
            company: 0,
            others_up: false,
            asleep: false,
            morning: false,
            bridge: HashSet::new(),
            map,
            dice: Dice::new(seed ^ 0xb07),
            t: 0.0,
            day: 0.0,
            dim: Dim::Overworld,
            x: start.0,
            z: start.1,
            deep: 0.0,
            hp: 20.0,
            food: 20.0,
            full: 5.0,
            tired: 0.0,
            heal: 0.0,
            dead: false,
            burning: 0.0,
            lava: None,
            shut_in: false,
            air: 0.0,
            roofed: false,
            spared: 0.0,
            bag: Bag::default(),
            worn: [None; 4],
            shield: None,
            start,
            spawn: None,
            things: Vec::new(),
            stashes: Vec::new(),
            piles: Vec::new(),
            portals: Vec::new(),
            beasts: Vec::new(),
            next_id: 1,
            spawner: 0.0,
            eye: None,
            poured: 0,
            poured_at: (0.0, 0.0),
            searched: 0.0,
            climbs: None,
            climbed: 0.0,
            trail: Vec::new(),
            end_open: false,
            dragon: Dragon { hp: 200.0, crystals: 10, caged: 2, sits: 0.0, next: 60.0 },
            gateway: None,
            work: None,
            how: How::Done,
            doing: "wait",
            moving: false,
            in_stronghold: false,
            swing: 0.0,
            tunnel_wait: 0.0,
            melee: false,
            at: None,
            told: HashSet::new(),
            fresh: Vec::new(),
            deaths: Vec::new(),
            kills: 0,
            walked: 0.0,
            made: [0; Item::ALL.len()],
        }
    }

    /// Everything that the bots of one world share
    pub fn common(&self) -> Common {
        Common {
            map: Map::new(self.map.seed, self.map.how),
            things: vec![],
            stashes: vec![],
            piles: vec![],
            portals: vec![],
            poured: 0,
            poured_at: (0.0, 0.0),
            end_open: false,
            dragon: self.dragon,
            gateway: None,
            bridge: HashSet::new(),
        }
    }

    /// Hands it over for one step, and the same call takes it back
    pub fn lend(&mut self, c: &mut Common) {
        use std::mem::swap;
        swap(&mut self.map, &mut c.map);
        swap(&mut self.things, &mut c.things);
        swap(&mut self.stashes, &mut c.stashes);
        swap(&mut self.piles, &mut c.piles);
        swap(&mut self.portals, &mut c.portals);
        swap(&mut self.poured, &mut c.poured);
        swap(&mut self.poured_at, &mut c.poured_at);
        swap(&mut self.end_open, &mut c.end_open);
        swap(&mut self.dragon, &mut c.dragon);
        swap(&mut self.gateway, &mut c.gateway);
        swap(&mut self.bridge, &mut c.bridge);
    }

    pub fn here(&mut self) -> &mut Cell {
        let (dim, cx, cz) = (self.dim, chunk(self.x), chunk(self.z));
        self.map.cell(dim, cx, cz)
    }

    pub(super) fn may_use(&self, t: &Thing) -> bool {
        t.by == self.id || matches!(t.item, Item::Table | Item::Chest)
    }

    pub fn dark(&self) -> bool {
        self.dim == Dim::Overworld && (650.0..1150.0).contains(&self.day)
    }

    /// Nobody can put a block where somebody stands
    fn crowded(&self) -> bool {
        self.beasts.iter().any(|b| b.angry && b.kind != Kind::Skeleton && self.far(b.x, b.z) < 2.0)
    }

    pub fn far(&self, x: f64, z: f64) -> f64 {
        (x - self.x).hypot(z - self.z)
    }

    /// One step of the world, with the bot following `order`
    pub fn step(&mut self, order: &Order) {
        self.t += DT;
        self.day += DT;
        if self.day >= 1200.0 {
            self.day -= 1200.0;
        }
        self.moving = false;
        self.morning = false;
        self.asleep &= *order == Order::Sleep && !self.dead;
        self.doing = order.kind();
        self.roofed &= matches!(order, Order::Ambush | Order::Eat(_) | Order::Wait | Order::Wear(_) | Order::Drop { .. });
        if self.how != How::Going || self.work.as_ref().is_none_or(|w| w.0 != *order) {
            // a new order takes a moment to arrive
            self.work = Some((order.clone(), Work { timer: -0.25, ..Work::default() }));
            self.how = How::Going;
        } else {
            let mut work = self.work.take().unwrap();
            work.1.took += DT;
            if work.1.timer < 0.0 {
                work.1.timer = (work.1.timer + DT).min(0.0);
            } else {
                self.how = self.act(order, &mut work.1);
            }
            self.work = Some(work);
        }
        if !self.dead {
            self.live();
        }
        self.look_around();
    }

    fn live(&mut self) {
        self.body();
        self.beasts_come();
        self.dragon_comes();
        self.beasts_act();
        for pile in &mut self.piles {
            if pile.dim == self.dim && (pile.x - self.x).hypot(pile.z - self.z) < 128.0 {
                pile.age += DT;
            }
        }
        for p in self.piles.iter().filter(|p| p.age >= 300.0) {
            for (item, n) in p.bag.list() {
                self.made[item as usize] -= n as i64;
            }
        }
        self.piles.retain(|p| p.age < 300.0);
    }

    // ---- the body

    fn body(&mut self) {
        self.spared -= DT;
        self.swing -= DT;
        self.air = (self.air - DT).max(0.0);
        if self.lava.is_some() {
            self.burning = 15.0;
            // 4 every half second
            self.hurt(4.0 * DT / 0.5, Cause::Lava, false);
        } else if self.burning > 0.0 {
            let wet = matches!(self.here().land, Land::Ocean | Land::Swamp) && self.deep < 1.0;
            self.burning = if wet { 0.0 } else { self.burning - DT };
            self.raw(1.0 * DT, Cause::Fire);
        }
        while self.tired >= 4.0 {
            self.tired -= 4.0;
            if self.full > 0.0 { self.full = (self.full - 1.0).max(0.0) } else { self.food = (self.food - 1.0).max(0.0) }
        }
        if self.dead {
            return;
        }
        self.heal += DT;
        if self.food >= 20.0 && self.full > 0.0 && self.hp < 20.0 {
            if self.heal >= 0.5 {
                self.heal = 0.0;
                self.hp = (self.hp + 1.0).min(20.0);
                self.tired += 6.0;
            }
        } else if self.food >= 18.0 && self.hp < 20.0 {
            if self.heal >= 4.0 {
                self.heal = 0.0;
                self.hp = (self.hp + 1.0).min(20.0);
                self.tired += 6.0;
            }
        } else if self.food <= 0.0 {
            // on normal, hunger stops at half a heart
            if self.heal >= 4.0 {
                self.heal = 0.0;
                self.hp = (self.hp - 1.0).max(1.0);
            }
        } else {
            self.heal = self.heal.min(4.0);
        }
    }

    /// Past armour, and without a pause after it
    pub(crate) fn raw(&mut self, hit: f64, cause: Cause) {
        if self.dead {
            return;
        }
        self.hp -= hit;
        if self.hp <= 0.0 {
            self.die(cause);
        }
    }

    /// What armour lets through. With `once`, half a second passes before the next one counts
    pub(crate) fn hurt(&mut self, hit: f64, cause: Cause, once: bool) {
        if self.dead || once && self.spared > 0.0 {
            return;
        }
        let armour: f64 = self.worn.iter().flatten().filter_map(|t| t.item.armour()).map(|a| a.0).sum();
        let tough: f64 = self.worn.iter().flatten().map(|t| t.item.tough()).sum();
        let hit = hit * (1.0 - (armour / 5.0).max(armour - 4.0 * hit / (8.0 + tough)).min(20.0) / 25.0);
        self.tired += 0.1;
        if once {
            self.spared = 0.5;
            for i in 0..4 {
                if let Some(t) = &mut self.worn[i] {
                    t.left = t.left.saturating_sub(1);
                    if t.left == 0 {
                        self.made[t.item as usize] -= 1;
                        self.worn[i] = None;
                    }
                }
            }
        }
        self.raw(hit, cause);
    }

    fn die(&mut self, cause: Cause) {
        self.hp = 0.0;
        self.dead = true;
        let armour = self.worn.iter().flatten().filter_map(|t| t.item.armour()).map(|a| a.0).sum();
        self.deaths.push(Death { t: self.t, dim: self.dim, cause, doing: self.doing, dark: self.dark(), under: self.deep > 4.0, armour });
        let mut bag = std::mem::replace(&mut self.bag, Bag::default());
        bag.size = 64;
        for t in self.worn.iter_mut().chain([&mut self.shield]).filter_map(Option::take) {
            bag.add_tool(t);
        }
        let gone = cause == Cause::Void || cause == Cause::Lava || matches!(self.here().land, Land::LavaSea | Land::Void) && self.deep < 4.0;
        if gone {
            for (item, n) in bag.list() {
                self.made[item as usize] -= n as i64;
            }
        } else if !bag.is_empty() {
            self.piles.push(Pile { dim: self.dim, x: self.x, z: self.z, deep: self.deep, bag, age: 0.0 });
        }
        self.lava = None;
        self.burning = 0.0;
        self.beasts.clear();
        self.shut_in = false;
        self.in_stronghold = false;
    }

    /// Falls and slips, once in so many blocks
    fn stumble(&mut self, blocks: f64, land: Land) {
        let c = self.rules.clumsy * blocks;
        let under = self.deep > 4.0;
        match self.dim {
            Dim::Overworld if under && self.deep > 106.0 && self.dice.chance(c / 2500.0) => self.into_lava(),
            Dim::Overworld if (under || land == Land::Hills) && self.dice.chance(c / 3000.0) => self.fall(),
            Dim::Nether if land == Land::LavaSea && self.dice.chance(c / 2500.0) => self.into_lava(),
            Dim::Nether if self.dice.chance(c / 3000.0) => self.fall(),
            Dim::End if land == Land::Void && self.dice.chance(c / 15000.0) => self.raw(1000.0, Cause::Void),
            _ => {}
        }
    }

    fn fall(&mut self) {
        // boots don't help against it, and neither does the rest
        let hit = if self.dice.chance(0.12) { self.dice.between(10.0, 30.0) } else { self.dice.between(2.0, 9.0) };
        self.raw(hit, Cause::Fall);
    }

    fn into_lava(&mut self) {
        if self.lava.is_none() {
            self.lava = Some(self.dice.between(1.0, 3.0));
        }
    }

    // ---- mobs

    fn beasts_come(&mut self) {
        if self.dead {
            return;
        }
        let cell = self.here().clone();
        let place = mobs::Place {
            dim: self.dim,
            land: cell.land,
            dark: self.dark(),
            moving: self.moving,
            under: self.deep > 4.0,
            cave: cell.cave,
            golden: self.worn.iter().flatten().any(|t| t.item == Item::GoldBoots),
            at_spawner: cell.blazes,
            in_stronghold: self.in_stronghold,
        };
        let (rate, who) = mobs::comes(&place);
        if self.beasts.len() < 8 && self.dice.within(rate * self.rules.crowd / 1.6 / (1 + self.company) as f64, DT) {
            let kind = mobs::pick(who, &mut self.dice);
            let most = mobs::group(kind);
            let far = match kind {
                Kind::Ghast => self.dice.between(25.0, 40.0),
                Kind::Enderman => self.dice.between(12.0, 32.0),
                _ if place.under => self.dice.between(6.0, 14.0),
                _ => self.dice.between(10.0, 24.0),
            };
            // it can keep from looking at an enderman, nearly always
            let angry = kind != Kind::Enderman || self.dice.chance(0.02);
            for _ in 0..self.dice.whole(1, most) {
                let far = far + self.dice.f() * 4.0;
                self.appear(kind, far, angry);
            }
        }
        if place.at_spawner && self.dim == Dim::Nether {
            self.spawner -= DT;
            if self.spawner <= 0.0 {
                self.spawner = self.dice.between(10.0, 40.0);
                for _ in 0..self.dice.whole(1, 4) {
                    if self.beasts.iter().filter(|b| b.kind == Kind::Blaze).count() < 6 {
                        let far = self.dice.between(3.0, 8.0);
                        self.appear(Kind::Blaze, far, true);
                    }
                }
            }
        }
    }

    /// It is after everybody near its island, also those who leave it alone
    fn dragon_comes(&mut self) {
        let out = self.x.hypot(self.z);
        if self.dim != Dim::End || self.dead || self.dragon.hp <= 0.0 || out > 210.0 || self.doing == "dragon" {
            return;
        }
        if self.dice.within(self.rules.crowd / 50.0, DT) {
            let hit = self.dice.between(5.0, 12.0) * self.rules.bite;
            self.hurt(hit, Cause::Dragon, true);
            if !self.dead && self.here().land == Land::Void && self.dice.chance(0.25 * self.rules.clumsy) {
                self.raw(1000.0, Cause::Void);
            }
        }
    }

    pub(crate) fn appear(&mut self, kind: Kind, far: f64, angry: bool) {
        let a = self.dice.f() * std::f64::consts::TAU;
        self.beasts.push(Beast {
            id: self.next_id,
            kind,
            hp: mobs::body(kind).hp,
            x: self.x + far * a.cos(),
            z: self.z + far * a.sin(),
            angry,
            wait: 1.0,
        });
        self.next_id += 1;
    }

    fn beasts_act(&mut self) {
        let fighting = matches!(self.work, Some((Order::Fight { .. } | Order::Ambush, _)));
        let day = self.dim == Dim::Overworld && !self.dark() && self.deep < 1.0;
        let mut all = std::mem::take(&mut self.beasts);
        let mut queue = self.tunnel_wait > 0.0;
        self.tunnel_wait -= DT;
        for b in &mut all {
            if self.dead {
                return;
            }
            let body = mobs::body(b.kind);
            b.wait -= DT;
            if day && matches!(b.kind, Kind::Zombie | Kind::Skeleton) {
                b.hp -= DT; // the sun burns them
            }
            let far = self.far(b.x, b.z);
            if self.shut_in {
                // a ghast can shoot netherrack open
                if b.kind == Kind::Ghast && b.angry && far < 40.0 && self.dice.within(0.02, DT) {
                    self.shut_in = false;
                }
                // it can't get at us, and after a while it goes away
                b.angry &= !self.dice.within(0.1, DT);
                continue;
            }
            // they lose sight of what is far away, and notice what comes close
            let sees = match b.kind {
                Kind::Ghast | Kind::Enderman => 64.0,
                Kind::Blaze => 40.0,
                Kind::Zombie => 30.0,
                _ => 16.0,
            };
            if b.angry && (far > sees * 1.2 || b.kind == Kind::Ghast && self.dice.within(0.05, DT)) {
                b.angry = false;
            } else if !b.angry && !matches!(b.kind, Kind::Enderman | Kind::Ghast) && far < sees * 0.6 {
                b.angry = true;
            }
            if !b.angry {
                continue;
            }
            if far > body.reach * 0.8 {
                let step = (body.speed * DT).min(far - body.reach * 0.5).max(0.0);
                b.x += (self.x - b.x) / far * step;
                b.z += (self.z - b.z) / far * step;
            }
            if b.kind == Kind::Creeper {
                // the fuse burns while it is close, and goes back when it isn't
                b.wait = if far > 3.2 { body.every } else { b.wait };
            }
            if far > body.reach || b.wait > 0.0 {
                continue;
            }
            // in a tunnel they stand behind one another
            if body.reach < 4.0 && self.deep > 4.0 && std::mem::replace(&mut queue, true) {
                continue;
            }
            b.wait = body.every;
            if body.reach < 4.0 && self.deep > 4.0 {
                self.tunnel_wait = 0.75;
            }
            let shoots = body.reach > 3.0;
            // moving makes it hard to hit, fighting well keeps it off
            let lands = match b.kind {
                // its ball is slow, and there is rock in between
                Kind::Ghast => if self.moving { 0.12 } else { 0.4 },
                _ if shoots => if self.moving { 0.35 } else { 0.65 },
                _ => 0.8,
            };
            let guarded = fighting && self.shield.is_some();
            let lands = match () {
                _ if b.kind == Kind::Creeper => 0.8,
                _ if self.roofed && b.kind == Kind::Enderman => 0.03, // too tall to get in
                _ if guarded => lands * if shoots { 0.35 } else { 0.55 },
                _ if fighting && !shoots => lands * 0.75,
                _ => lands,
            } / self.rules.fencing.max(0.1);
            if b.kind == Kind::Creeper {
                b.hp = 0.0; // gone either way
            }
            if !self.dice.chance(lands) {
                continue;
            }
            let mut hit = body.hit * self.dice.between(0.7, 1.3) * self.rules.bite;
            if guarded {
                if b.kind == Kind::Creeper {
                    hit *= 0.4;
                }
                if let Some(t) = &mut self.shield {
                    t.left = t.left.saturating_sub(3);
                    if t.left == 0 {
                        self.made[Item::Shield as usize] -= 1;
                        self.shield = None;
                    }
                }
            }
            self.hurt(hit, Cause::By(b.kind), true);
            if self.dead {
                return;
            }
            if body.fire && !guarded {
                self.burning = self.burning.max(5.0);
            }
            // a push can send it over an edge
            let land = self.here().land;
            let push = self.rules.clumsy * if matches!(b.kind, Kind::Ghast | Kind::Hoglin | Kind::Creeper) { 2.0 } else { 1.0 };
            match self.dim {
                Dim::Nether if land == Land::LavaSea && self.dice.chance(0.05 * push) => self.into_lava(),
                Dim::Nether if self.dice.chance(0.015 * push) => self.fall(),
                Dim::End if land == Land::Void && self.dice.chance(0.3 * push) => self.raw(1000.0, Cause::Void),
                Dim::End if b.kind == Kind::Shulker => {
                    self.air = 10.0;
                    // up it goes, 9 blocks for each hit, and down again. now and then not onto the ship
                    if self.dice.chance(0.12 * push) {
                        self.fall()
                    } else if self.dice.chance(0.01 * push) {
                        self.raw(1000.0, Cause::Void)
                    }
                }
                _ => {}
            }
            if b.kind == Kind::Ghast {
                let (x, z, dim) = (self.x, self.z, self.dim);
                for p in self.portals.iter_mut().filter(|p| p.dim == dim && (p.x - x).hypot(p.z - z) < 10.0) {
                    p.lit &= !self.dice.chance(0.3);
                }
            }
        }
        if self.dead {
            return;
        }
        let shut = self.shut_in;
        let (x, z) = (self.x, self.z);
        all.retain(|b| b.hp > 0.0 && (b.x - x).hypot(b.z - z) < 48.0 && !(shut && !b.angry && b.kind != Kind::Shulker));
        // those that aren't after anybody wander off
        let dice = &mut self.dice;
        all.retain(|b| b.angry || b.kind == Kind::Enderman || (b.x - x).hypot(b.z - z) < 12.0 || !dice.within(1.0 / 25.0, DT));
        self.beasts.append(&mut all);
    }

    // ---- what the bot sees

    fn look_around(&mut self) {
        let now = (self.dim, chunk(self.x), chunk(self.z));
        if self.at == Some(now) {
            return;
        }
        self.at = Some(now);
        for cx in now.1 - VIEW..=now.1 + VIEW {
            for cz in now.2 - VIEW..=now.2 + VIEW {
                if self.told.insert((now.0, cx, cz)) {
                    self.tell(cx, cz, false);
                }
            }
        }
    }

    /// Tells the bot about a chunk, for the first time or because something in it changed
    fn tell(&mut self, cx: i32, cz: i32, again: bool) {
        use crate::sight::Spot::*;
        let dim = self.dim;
        let hidden = self.rules.hidden_ores;
        let (x, z) = (cx as f64 * 16.0 + 8.0, cz as f64 * 16.0 + 8.0);
        let mut spots = self.map.cell(dim, cx, cz).spots(dim);
        if hidden {
            spots.retain(|s| !matches!(s.0, Coal | Iron | Gold | Diamond));
        }
        if again {
            for spot in [Logs, Animals, Sheep, Lava, Coal, Iron, Gold, Diamond, Gravel, Hay, Beds] {
                if !spots.iter().any(|s| s.0 == spot) {
                    self.fresh.push(Seen { spot, x, z, n: 0 });
                }
            }
        }
        self.fresh.extend(spots.into_iter().map(|(spot, n)| Seen { spot, x, z, n }));
    }

    pub fn look_first(&mut self) {
        self.look_around();
    }

    pub fn sight(&mut self) -> Sight {
        let (dim, x, z) = (self.dim, self.x, self.z);
        let near = |tx: f64, tz: f64, r: f64| (tx - x).hypot(tz - z) < r;
        let portal = |lit: bool| self.portals.iter().find(|p| p.dim == dim && p.lit == lit && near(p.x, p.z, 128.0));
        Sight {
            t: self.t,
            spilt: false,
            day: self.day,
            dim,
            x,
            z,
            deep: self.deep,
            hp: self.hp,
            food: self.food,
            dead: self.dead,
            burning: self.burning > 0.0,
            in_lava: self.lava.is_some(),
            shut_in: self.shut_in,
            in_air: self.air > 0.0,
            wet: false,
            air: 15.0,
            bag: self.bag.clone(),
            worn: self.worn,
            shield: self.shield,
            how: self.how,
            fresh: std::mem::take(&mut self.fresh),
            mobs: self.beasts.iter().map(|b| Mob { id: b.id, kind: b.kind, x: b.x, z: b.z, hp: b.hp, angry: b.angry }).collect(),
            things: self.things.iter().filter(|t| t.0 == dim && near(t.1.x, t.1.z, 128.0) && self.may_use(&t.1)).map(|t| t.1).collect(),
            portal: portal(true).map(|p| (p.x, p.z)),
            cold_portal: portal(false).is_some(),
            eye: self.eye,
            poured: if self.dim == Dim::Overworld && near(self.poured_at.0, self.poured_at.1, 128.0) { self.poured } else { 0 },
            gateway: self.gateway.is_some() && dim == Dim::End,
            cooking: vec![],
            chest: self.stashes.iter().find(|s| s.dim == dim && near(s.x, s.z, 6.0)).map(|s| s.bag.clone()),
            can: self.rules.can,
        }
    }

    /// Puts something in the bag that comes from the world, as much as fits
    pub(crate) fn gain(&mut self, item: Item, n: u32) -> u32 {
        let n = self.bag.add(item, n);
        self.made[item as usize] += n as i64;
        n
    }

    /// Uses something up
    pub(crate) fn spend(&mut self, item: Item, n: u32) -> u32 {
        let n = self.bag.take(item, n);
        self.made[item as usize] -= n as i64;
        n
    }

    pub(crate) fn wear(&mut self, item: Item, uses: u32) {
        if self.bag.wear(item, uses) {
            self.made[item as usize] -= 1;
        }
    }

    /// Everything there is of an item: in the bag, worn, in chests and on the ground. Has to be what `made` says
    pub fn everywhere(&self, item: Item) -> i64 {
        let worn = self.worn.iter().chain([&self.shield]).flatten().filter(|t| t.item == item).count() as i64;
        let standing = self.things.iter().filter(|t| t.1.item == item).count() as i64;
        let bags = self.stashes.iter().map(|s| &s.bag).chain(self.piles.iter().map(|p| &p.bag)).chain([&self.bag]);
        worn + standing + bags.map(|b| b.count(item) as i64).sum::<i64>()
    }

    pub fn find_in<'a>(cell: &'a mut Cell, what: Find) -> Option<&'a mut u32> {
        Some(match what {
            Find::Logs => &mut cell.logs,
            Find::Coal => &mut cell.coal,
            Find::Iron => &mut cell.iron,
            Find::Gold => &mut cell.gold,
            Find::Diamond => &mut cell.diamond,
            Find::Gravel => &mut cell.gravel,
            Find::Hay => &mut cell.hay,
            Find::Bed => &mut cell.beds,
            _ => return None,
        })
    }
}
