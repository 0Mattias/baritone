//! Works back from the elytra to the first thing that is missing.

use super::team::Job;
use super::{Brain, Route, guard};
use crate::order::{Find, Gate, Order};
use crate::sight::{Dim, How, Kind, Sight, Spot, Why};
use crate::things::{At, Item, recipe};

/// How much of the iron goes where, in the order in which it is made
const IRON: &[(Item, u32)] = &[
    (Item::IronPick, 3),
    (Item::Shield, 1),
    (Item::IronSword, 2),
    (Item::Bucket, 3),
    (Item::IronChest, 8),
    (Item::IronLegs, 7),
    (Item::IronHelmet, 5),
    (Item::IronBoots, 4),
    (Item::FlintSteel, 1),
];

impl Brain {
    pub(super) fn plan(&mut self, s: &Sight) -> Order {
        if let Some((x, z)) = self.ashore.filter(|a| s.far(a.0, a.1) > 10.0 && s.how != How::Stuck(Why::Lacks)) {
            return Order::Go { x, z };
        }
        self.ashore = None;
        match s.dim {
            _ if s.bag.has(Item::Elytra) || s.wears(Item::Elytra) => {
                self.say("it has the elytra");
                Order::Wait
            }
            Dim::Overworld => self.overworld(s),
            Dim::Nether => self.nether(s),
            Dim::End => self.end(s),
        }
    }

    // ---- what went wrong last time

    pub(super) fn learn_from(&mut self, s: &Sight, why: Why) {
        self.leg = None;
        let order = self.order.clone();
        *self.troubles.entry((order.kind(), why)).or_default() += 1;
        match (&order, why) {
            (Order::Fetch { .. }, _) => self.mem.lost = None,
            // not straight up: then from somewhere a few steps on, each time in another direction
            (Order::Surface, Why::NoWay) => {
                let a = self.stuck as f64 * 2.4;
                self.ashore = Some(((s.x + 32.0 * a.cos()).round(), (s.z + 32.0 * a.sin()).round()));
            }
            (Order::Go { .. }, Why::NoWay) => self.ashore = None,
            (Order::Mine { what, .. }, Why::NoneSeen) => {
                if let Some(spot) = spot_of(*what)
                    && let Some(k) = self.mem.near(s, spot, 1)
                {
                    self.mem.forget(s.dim, spot, k.x, k.z);
                }
            }
            (Order::Hunt { wool }, Why::NoneSeen) => {
                let spot = if *wool { Spot::Sheep } else { Spot::Animals };
                if let Some(k) = self.mem.near(s, spot, 1) {
                    self.mem.forget(s.dim, spot, k.x, k.z);
                }
            }
            (Order::Pour { .. }, Why::NoneSeen) => {
                if let Some(k) = self.mem.near(s, Spot::Lava, 1) {
                    self.mem.forget(s.dim, Spot::Lava, k.x, k.z);
                }
            }
            // it was there and fell with the bot, the moment it had it
            (Order::TakeElytra, Why::NoneSeen) => {
                if let Some(k) = self.mem.near(s, Spot::Ship, 1) {
                    self.mem.forget(s.dim, Spot::Ship, k.x, k.z);
                }
            }
            (Order::PickUp(Item::Bed), _) => self.mem.bed = None,
            (Order::Enter(Gate::Nether), Why::NoneSeen) => match s.dim {
                Dim::Overworld => self.mem.overworld_portal = None,
                _ if s.cold_portal => {}
                _ => self.mem.nether_portal = None,
            },
            (Order::Put { .. } | Order::Take { .. }, Why::NoneSeen) => self.mem.stash = None,
            _ => {}
        }
    }

    // ---- getting things

    fn has(&self, s: &Sight, item: Item) -> u32 {
        s.bag.count(item) + s.wears(item) as u32
    }

    /// The next order on the way to having `n` of something, or None if it has them. This is the whole planner: it asks the same question for
    /// each thing that this one is made from.
    fn want(&mut self, s: &Sight, item: Item, n: u32) -> Option<Order> {
        let have = self.has(s, item);
        if have >= n {
            return None;
        }
        let missing = n - have;
        // out of the chest at home, if that is not too far
        let cheap = matches!(item, Item::Log | Item::Planks | Item::Stick | Item::Cobble | Item::Coal | Item::Flint | Item::Table | Item::Furnace | Item::StonePick | Item::StoneSword | Item::StoneAxe);
        let kept = self.mem.stashed(item).min(missing);
        if kept > 0
            && (!cheap || self.mem.stash.is_some_and(|c| s.far(c.0, c.1) < 40.0 && s.deep < 4.0))
            && s.can.may(&Order::Take { goods: vec![] })
            && let Some((x, z)) = self.mem.stash.filter(|c| s.far(c.0, c.1) < 700.0 || matches!(item, Item::Pearl | Item::BlazeRod | Item::BlazePowder | Item::Eye))
        {
            self.say(format!("{item} from the chest"));
            return Some(if s.far(x, z) > 60.0 { Order::Go { x, z } } else { Order::Take { goods: vec![(item, kept)] } });
        }
        if s.cooks(item) > 0 {
            self.say(format!("{item} from the furnace"));
            return Some(Order::Smelt { item, n: missing.min(s.cooks(item)) });
        }
        if let Some(r) = recipe(item) {
            let times = missing.div_ceil(r.gives);
            // what is asked for first must not be eaten up by what comes after it
            for &(from, k) in r.from {
                if let Some(order) = self.want(s, from, k * times) {
                    return Some(order);
                }
            }
            let at = |t: &crate::sight::Thing| s.far(t.x, t.z) < 44.0 && (t.deep - s.deep).abs() < if s.deep > 4.0 { 4.0 } else { 8.0 };
            let near = |what: Item| s.things.iter().any(|t| t.item == what && at(t));
            match r.at {
                At::Hand => {}
                At::Table => {
                    if !near(Item::Table) {
                        return self.set_up(s, Item::Table);
                    }
                }
                At::Furnace => {
                    // coal for all of it, or planks if there is no coal
                    let fuel = if missing < 12 { n.div_ceil(8) } else { n.div_ceil(8) + 2 };
                    if s.bag.count(Item::Coal) < fuel && s.bag.count(Item::Planks) + s.bag.count(Item::Log) < missing.min(12)
                        && let Some(order) = self.want(s, Item::Coal, fuel)
                    {
                        return Some(order);
                    }
                    let ovens = s.things.iter().filter(|t| t.item == Item::Furnace && s.far(t.x, t.z) < 8.0 && at(t)).count() as u32;
                    // one takes ten seconds for each, and only coal burns long enough to leave it alone
                    let more = ovens < missing.div_ceil(6).min(3) && s.bag.count(Item::Cobble) >= 8 && s.bag.count(Item::Coal) > ovens;
                    if !near(Item::Furnace) || more {
                        return self.set_up(s, Item::Furnace);
                    }
                    // down there with the hole closed it is the safest place of all
                    if (s.deep > 4.0 || s.dark()) && !s.shut_in && s.can.may(&Order::Hide) && s.how != How::Stuck(Why::Refused) {
                        self.say("close the hole before it cooks");
                        return Some(Order::Hide);
                    }
                    self.say(format!("smelt {item}"));
                    return Some(Order::Smelt { item, n: missing });
                }
            }
            self.say(format!("make {item}"));
            return Some(Order::Craft { item, n: missing });
        }
        match item {
            Item::Log => self.gather(s, Spot::Logs, Order::Mine { what: Find::Logs, n: n.max(if s.bag.has(Item::StonePick) { 16 } else { 8 }) }),
            Item::Cobble => self.dig(s, Item::WoodPick, Find::Stone, n.max(16)),
            Item::Coal => self.dig(s, Item::WoodPick, Find::Coal, n.max(10)),
            Item::RawIron => self.dig(s, Item::StonePick, Find::Iron, n),
            Item::Diamond => self.dig(s, Item::IronPick, Find::Diamond, n),
            Item::RawGold => self.dig(s, Item::IronPick, Find::Gold, n),
            Item::Flint => self.gather(s, Spot::Gravel, Order::Mine { what: Find::Gravel, n }),
            Item::Wool => self.gather(s, Spot::Sheep, Order::Hunt { wool: true }),
            Item::RawMeat => self.gather(s, Spot::Animals, Order::Hunt { wool: false }),
            Item::Obsidian => self.obsidian(s, n),
            // the water down there comes from above, and it is out of air before it has any
            Item::WaterBucket if s.spilt => {
                self.say("take its water along again");
                Some(Order::FillBucket)
            }
            Item::WaterBucket if s.deep > 4.0 && s.bag.has(Item::Bucket) => {
                self.say("up, for water");
                Some(Order::Surface)
            }
            Item::WaterBucket => self.want(s, Item::Bucket, 1).or_else(|| self.gather(s, Spot::Water, Order::FillBucket)),
            _ => {
                self.say(format!("no idea where to get {item}"));
                Some(Order::Wait)
            }
        }
    }

    /// Puts down a table or a furnace, and makes one first if need be
    fn set_up(&mut self, s: &Sight, item: Item) -> Option<Order> {
        if !s.bag.has(item) {
            return self.want(s, item, 1);
        }
        if s.deep > 4.0 && item == Item::Chest {
            self.say(format!("up, to put down a {item}"));
            return Some(Order::Surface);
        }
        self.say(format!("put down a {item}"));
        Some(self.on_ground(s, Order::Place(item)))
    }

    /// Something that needs ground under it. In the middle of the sea it goes ashore first
    fn on_ground(&mut self, s: &Sight, order: Order) -> Order {
        if s.how == How::Stuck(Why::Refused) && self.order == order || s.wet && s.deep < 1.0 {
            let to = match self.land(s).filter(|_| s.wet) {
                Some((x, z)) => Order::Go { x, z },
                None => self.explore(s, 100.0),
            };
            if let Order::Go { x, z } = to {
                self.ashore = Some((x, z));
            }
            to
        } else {
            order
        }
    }

    /// With a pickaxe that is good enough and lasts long enough
    fn dig(&mut self, s: &Sight, pick: Item, what: Find, n: u32) -> Option<Order> {
        let uses = |least: u8| s.bag.tools.iter().filter(|t| t.item.pick() >= least).map(|t| t.left).sum::<u32>();
        // the way down and the way through count too
        let need = match what {
            Find::Diamond => 260,
            Find::Iron => 60,
            _ => 12,
        };
        if uses(pick.pick()) < need {
            let better = match pick {
                Item::WoodPick if s.bag.count(Item::Cobble) >= 3 => Item::StonePick,
                other => other,
            };
            let more = s.bag.count(better) + 1;
            if let Some(order) = self.want(s, better, more) {
                return Some(order);
            }
        }
        let order = Order::Mine { what, n };
        match spot_of(what) {
            // the server may not say where ores are. then it digs where they should be
            Some(spot) if self.mem.chunks > 6 && self.mem.near(s, spot, 1).is_none() && self.mem.near(s, Spot::Coal, 1).is_none() => {
                self.say(format!("tunnel for {what:?}").to_lowercase());
                Some(if s.how == How::Stuck(Why::NoneSeen) { self.explore(s, 250.0) } else { order })
            }
            Some(spot) => self.gather(s, spot, order),
            None => {
                self.say(format!("dig {what:?}").to_lowercase());
                // a lot of it takes a while, and down there it is quiet
                if what == Find::Stone && n > 100 && s.deep < 15.0 && s.how != How::Stuck(Why::NoneSeen) {
                    return Some(Order::Down { deep: 20.0 });
                }
                Some(if s.how == How::Stuck(Why::NoneSeen) { self.explore(s, 100.0) } else { order })
            }
        }
    }

    /// Goes to the nearest one that it knows, or looks for one
    fn gather(&mut self, s: &Sight, spot: Spot, order: Order) -> Option<Order> {
        self.say(format!("{} for it", order.words()));
        // not down the same hole as the others. one bad cave killed three of four
        if s.deep <= 4.0
            && matches!(spot, Spot::Iron | Spot::Coal | Spot::Diamond | Spot::Gold)
            && let Some(t) = &self.team
        {
            let mines: Vec<(f64, f64)> = t.others().filter(|m| m.up && m.dim == s.dim && (m.deep > 4.0 || matches!(m.order, Order::Mine { .. }))).map(|m| (m.x, m.z)).collect();
            if mines.iter().any(|m| s.far(m.0, m.1) < 40.0)
                && let Some(k) = self.mem.near_but(s, spot, |k| mines.iter().all(|m| (m.0 - k.x).hypot(m.1 - k.z) > 56.0) && s.far(k.x, k.z) < 160.0)
            {
                self.say(format!("a mine of its own, {}", order.words()));
                return Some(Order::Go { x: k.x, z: k.z });
            }
        }
        match self.mem.near(s, spot, 1) {
            Some(k) if s.far(k.x, k.z) <= 100.0 => Some(order),
            Some(k) if s.far(k.x, k.z) <= 1500.0 => Some(Order::Go { x: k.x, z: k.z }),
            _ => {
                self.say(format!("look for {spot:?}").to_lowercase());
                Some(self.explore(s, 250.0))
            }
        }
    }

    fn obsidian(&mut self, s: &Sight, n: u32) -> Option<Order> {
        if let Some(order) = self.want(s, Item::DiamondPick, 1) {
            return Some(order);
        }
        let have = s.bag.count(Item::Obsidian);
        if have + s.poured >= n || s.poured > 0 && self.mem.near(s, Spot::Lava, 1).is_none_or(|k| s.far(k.x, k.z) > 100.0) {
            self.say("dig the obsidian");
            return Some(Order::Mine { what: Find::Obsidian, n: n.min(have + s.poured) });
        }
        if let Some(order) = self.want(s, Item::WaterBucket, 1) {
            return Some(order);
        }
        self.gather(s, Spot::Lava, Order::Pour { n: n - have })
    }

    // ---- getting around

    /// Somewhere well away from here with as little water about as it knows of
    pub(super) fn dry_land(&self, s: &Sight) -> (f64, f64) {
        let wet = |x: f64, z: f64| self.mem.water.contains(&((x / 16.0).floor() as i32, (z / 16.0).floor() as i32));
        let mut best = (f64::MAX, s.x + 60.0, s.z);
        for i in 0..72 {
            let (a, far) = ((i % 24) as f64 / 24.0 * std::f64::consts::TAU, 56.0 + 24.0 * (i / 24) as f64);
            let at = |r: f64| (s.x + r * a.cos(), s.z + r * a.sin());
            let (x, z) = at(far);
            let about = (0..9).filter(|k| wet(x + 16.0 * (k % 3 - 1) as f64, z + 16.0 * (k / 3 - 1) as f64)).count();
            let on_the_way = (1..=6).filter(|&k| { let p = at(far * k as f64 / 6.0); wet(p.0, p.1) }).count();
            let cost = 3.0 * wet(x, z) as u32 as f64 + about as f64 + 0.5 * on_the_way as f64 + far / 50.0 + if self.mem.is_bad(s.dim, x, z, s.t) { 20.0 } else { 0.0 };
            if cost < best.0 {
                best = (cost, x.round(), z.round());
            }
        }
        (best.1, best.2)
    }

    /// To where it hasn't been, about `leg` blocks on
    fn explore(&mut self, s: &Sight, leg: f64) -> Order {
        if s.deep > 4.0 {
            return Order::Surface;
        }
        if let Some((x, z)) = self.leg
            && s.far(x, z) > 20.0
        {
            return Order::Go { x, z };
        }
        let last = self.last.as_ref().map(|l| (s.x - l.x, s.z - l.z)).unwrap_or((0.0, 0.0));
        let mut best = (f64::MIN, s.x + leg, s.z);
        for i in 0..24 {
            let a = i as f64 / 24.0 * std::f64::consts::TAU;
            let mut score = 0.0;
            for j in 1..=6 {
                let far = leg * j as f64 / 6.0 + 90.0;
                let (x, z) = (s.x + far * a.cos(), s.z + far * a.sin());
                score += !self.mem.seen.contains(&(s.dim, (x / 64.0).floor() as i32, (z / 64.0).floor() as i32)) as u32 as f64;
                let near = far - 90.0;
                let wet = self.mem.water.contains(&(((s.x + near * a.cos()) / 16.0).floor() as i32, ((s.z + near * a.sin()) / 16.0).floor() as i32));
                score -= 1.5 * (wet && s.dim == Dim::Overworld) as u32 as f64;
            }
            // and not where one of the others is having a look
            if let Some(t) = &self.team {
                let (x, z) = (s.x + leg * a.cos(), s.z + leg * a.sin());
                let near = |m: &&super::team::Mate| m.up && m.dim == s.dim && m.leg.map_or_else(|| (m.x - x).hypot(m.z - z), |l| (l.0 - x).hypot(l.1 - z)) < 0.8 * leg;
                score -= 1.5 * t.others().filter(near).count() as f64;
            }
            // rather straight on than back
            score += 0.3 * (last.0 * a.cos() + last.1 * a.sin()).signum();
            if s.dim == Dim::End {
                // out there is a ring. don't go back in over the void
                let (x, z) = (s.x + leg * a.cos(), s.z + leg * a.sin());
                score -= if x.hypot(z) < 1080.0 { 20.0 } else { 0.0 };
                let ground = self.mem.near(s, Spot::Island, 1).is_some();
                score += 2.0 * (ground && self.island_towards(s, a)) as u32 as f64;
            }
            if score > best.0 {
                best = (score, s.x + leg * a.cos(), s.z + leg * a.sin());
            }
        }
        self.leg = Some((best.1.round(), best.2.round()));
        Order::Go { x: best.1.round(), z: best.2.round() }
    }

    /// The nearest square without water, out of those that it can see from here
    pub(super) fn land(&self, s: &Sight) -> Option<(f64, f64)> {
        let (cx, cz) = ((s.x / 16.0).floor() as i32, (s.z / 16.0).floor() as i32);
        let all = (-6..=6).flat_map(|a| (-6..=6).map(move |b| (cx + a, cz + b))).filter(|c| !self.mem.water.contains(c));
        all.map(|c| (c.0 as f64 * 16.0 + 8.0, c.1 as f64 * 16.0 + 8.0)).min_by(|a, b| s.far(a.0, a.1).total_cmp(&s.far(b.0, b.1)))
    }

    pub(super) fn elsewhere(&mut self, s: &Sight) -> Order {
        self.leg = None;
        self.explore(s, 120.0)
    }

    fn island_towards(&self, s: &Sight, a: f64) -> bool {
        self.mem.is_at(Dim::End, Spot::Island, s.x + 100.0 * a.cos(), s.z + 100.0 * a.sin())
    }

    // ---- the overworld

    fn eyes_to_make(&self, s: &Sight) -> u32 {
        let missing = self.mem.missing_eyes.unwrap_or(self.policy.eyes);
        let thrown = self.mem.rays.len() as u32;
        let throws = if self.mem.stronghold.is_some() { 0 } else { self.policy.spare_eyes.saturating_sub(thrown) };
        let have = s.bag.count(Item::Eye) + self.mem.stashed(Item::Eye) + self.with_others(Item::Eye);
        if self.mem.end_open || missing == 0 { 0 } else { (missing + throws).saturating_sub(have) }
    }

    fn with_others(&self, item: Item) -> u32 {
        self.team.as_ref().map_or(0, |t| t.count(item))
    }

    /// Pearls and rods that it still has to get
    fn short_of(&self, s: &Sight) -> (u32, u32) {
        let eyes = self.eyes_to_make(s);
        let have = |i| s.bag.count(i) + self.mem.stashed(i) + self.with_others(i);
        (eyes.saturating_sub(have(Item::Pearl)), eyes.saturating_sub(have(Item::BlazePowder) + 2 * have(Item::BlazeRod)).div_ceil(2))
    }

    fn overworld(&mut self, s: &Sight) -> Order {
        // what it lost comes first, before it is gone
        if let Some(order) = self.fetch(s) {
            return order;
        }
        if let Some(order) = self.night(s) {
            return order;
        }
        // an enderman that happens to stand there
        let (pearls, rods) = self.short_of(s);
        if pearls > 0
            && s.hp >= 18.0
            && s.armour() >= 18.0 // in iron it lost
            && s.bag.best_sword().is_some()
            && let Some(m) = s.mobs.iter().find(|m| m.kind == Kind::Enderman && s.far(m.x, m.z) < 32.0)
        {
            self.say("an enderman, for its pearl");
            return Order::Fight { id: m.id };
        }
        if let Some(order) = self.basics(s) {
            return self.stay_down(s).filter(|_| goes_up(&order)).unwrap_or(order);
        }
        if let Some(order) = self.hand_in(s) {
            return order;
        }
        if pearls + rods > 0 && self.team.as_ref().is_some_and(|t| t.job == Job::Home && (t.builder != t.me || self.mem.overworld_portal.is_some())) {
            self.keep.blocks = self.policy.bridge + 64;
            return self.ready(s, self.policy.bridge).unwrap_or_else(|| self.idle(s));
        }
        if pearls + rods > 0 {
            return self.to_the_nether(s);
        }
        self.to_the_end(s)
    }

    /// Pearls and rods go into the chest at home, for the one who makes eyes of ender out of them
    fn hand_in(&mut self, s: &Sight) -> Option<Order> {
        let t = self.team.as_ref()?;
        let c = self.mem.stash?;
        let keeper = t.me == t.keeper;
        if self.mem.end_open {
            return None;
        }
        // what it can make by itself it makes, and carries to the portal itself
        let pairs = s.bag.count(Item::Pearl).min(s.bag.count(Item::BlazePowder) + 2 * s.bag.count(Item::BlazeRod));
        if pairs > 0 {
            let n = s.bag.count(Item::Eye) + pairs;
            return self.want(s, Item::Eye, n);
        }
        if keeper {
            return None;
        }
        let goods: Vec<(Item, u32)> = [Item::Pearl, Item::BlazeRod, Item::BlazePowder].into_iter().map(|i| (i, s.bag.count(i))).filter(|g| g.1 > 0).collect();
        if goods.is_empty() || s.how == How::Stuck(Why::Full) {
            return None;
        }
        self.say("for the eyes of ender");
        Some(if s.deep > 4.0 { Order::Surface } else if s.far(c.0, c.1) > 60.0 { Order::Go { x: c.0, z: c.1 } } else { Order::Put { goods } })
    }

    fn fetch(&mut self, s: &Sight) -> Option<Order> {
        let lost = self.mem.lost.as_mut()?;
        if lost.dim != s.dim {
            return None;
        }
        let far = (lost.x - s.x).hypot(lost.z - s.z);
        // things only age while somebody is near. so there is time, unless it takes too long to be worth it
        let worth: f64 = lost.bag.tools.len() as f64 * 60.0 + lost.bag.count(Item::Iron) as f64 * 15.0 + lost.bag.count(Item::Diamond) as f64 * 100.0
            + (lost.bag.count(Item::Pearl) + lost.bag.count(Item::BlazeRod) + lost.bag.count(Item::Eye)) as f64 * 90.0
            + lost.bag.slots() as f64 * 10.0;
        if far / 4.0 > worth || s.t - lost.at > 1500.0 {
            self.mem.lost = None;
            return None;
        }
        // not at night without anything
        if s.dark() && s.armour() < 10.0 {
            return None;
        }
        // it lies deep down, and by hand that takes minutes
        if lost.deep > 6.0 && s.deep < 4.0 && s.bag.best_pick().is_none() {
            return None;
        }
        let (x, z) = (lost.x, lost.z);
        self.say("get back what it lost");
        if far < 8.0 && s.how == How::Done && matches!(self.order, Order::Fetch { .. }) {
            self.mem.lost = None;
            return None;
        }
        Some(if far > 100.0 { Order::Go { x, z } } else { Order::Fetch { x, z } })
    }

    fn night(&mut self, s: &Sight) -> Option<Order> {
        let bed_near = self.mem.bed.filter(|b| s.far(b.0, b.1) < 90.0);
        // the night only passes if everybody sleeps, also those who are down in the mine
        let together = self.team.as_ref().map(|t| t.bed_time);
        if !s.dark() && together != Some(true) {
            // take the bed along again, until it has a home
            if let Some(b) = self.mem.bed
                && self.home_bed_stays != Some(b)
                && !s.bag.has(Item::Bed)
                && s.far(b.0, b.1) < 48.0
                && s.bag.free() > 0
            {
                self.say("take the bed along");
                return Some(Order::PickUp(Item::Bed));
            }
            return None;
        }
        if s.deep > 4.0 && together != Some(true) {
            return None; // nobody comes into its own tunnel
        }
        let useable = |o: &Order| s.can.may(o);
        if (627.0..1165.0).contains(&s.day) && useable(&Order::Sleep) && together != Some(false) {
            if bed_near.is_some() {
                self.say("sleep");
                let (x, z) = bed_near.unwrap();
                if s.far(x, z) > 40.0 {
                    return Some(Order::Go { x, z });
                }
                if !(s.how == How::Stuck(Why::Refused) && self.order == Order::Sleep) {
                    return Some(Order::Sleep);
                }
            } else if s.bag.has(Item::Bed) {
                self.settle = false;
                // whoever dies in the open comes back to the same beasts, with nothing on
                if !s.shut_in && useable(&Order::Hide) && !matches!(self.order, Order::Hide | Order::Place(Item::Bed)) {
                    self.say("a hole to sleep in");
                    return Some(Order::Hide);
                }
                self.say("put the bed down");
                return Some(self.on_ground(s, Order::Place(Item::Bed)));
            }
        }
        // no bed: spend the night down in a mine, there is always something to dig
        let strong = s.armour() >= 13.0 && s.hp >= 14.0 && s.bag.best_sword().is_some();
        if strong {
            return None;
        }
        if s.bag.best_pick().is_some_and(|t| t.item.pick() >= 1) && s.bag.free() > 4 && s.hp >= 8.0 {
            if s.bag.best_pick().is_some_and(|t| t.item.pick() >= 2 && t.left > 60) && s.bag.count(Item::RawIron) + s.bag.count(Item::Iron) < 36 {
                self.say("dark up here, so get iron");
                return Some(Order::Mine { what: Find::Iron, n: 36 - s.bag.count(Item::Iron) }).filter(|_| s.how != How::Stuck(Why::NoneSeen));
            }
        }
        // enough of it already: then it makes its armour in here, and is out again before the morning
        if s.armour() < 13.0
            && s.hp >= 8.0
            && let Some(order) = self.iron(s)
            && matches!(order, Order::Craft { .. } | Order::Smelt { .. } | Order::Place(_) | Order::Hide)
        {
            return Some(order);
        }
        // with a pickaxe it can go down there, and one is made in a moment. who has nothing has nothing to lose either
        if s.bag.best_pick().is_none_or(|t| t.item.pick() < 2 || t.left <= 60) && s.bag.free() > 4 && !s.shut_in {
            let poor = s.armour() < 1.0 && s.bag.best_pick().is_none() && !s.mobs.iter().any(|m| m.kind != Kind::Enderman && s.far(m.x, m.z) < 24.0);
            if let Some(order) = self.want(s, Item::StonePick, s.bag.count(Item::StonePick) + 1)
                && (poor || !goes_up(&order))
            {
                return Some(order);
            }
        }
        self.say("dark, and no bed");
        if useable(&Order::Hide) && s.how != How::Stuck(Why::Refused) {
            if s.shut_in || s.bag.blocks() > 1 {
                return Some(Order::Hide);
            }
            // nothing to close a hole with. the wood for the next tools it needs anyway
            if s.bag.best_pick().is_none() && s.bag.count(Item::Log) < 6 && self.mem.near(s, Spot::Logs, 1).is_some_and(|k| s.far(k.x, k.z) < 60.0) {
                self.say("wood, while it is dark");
                return Some(Order::Mine { what: Find::Logs, n: 6 });
            }
        }
        Some(self.explore(s, 60.0))
    }

    /// Something to do down there until it's light, because in the dark it is the only place where it is left alone
    fn stay_down(&mut self, s: &Sight) -> Option<Order> {
        let strong = s.armour() >= 13.0 && s.hp >= 14.0 && s.bag.best_sword().is_some();
        if !s.dark() || s.day > 1100.0 || s.deep <= 4.0 || strong || s.food <= 6.0 {
            return None;
        }
        // nothing to eat, so it doesn't get well. the next one that comes along would be the last
        if s.hp < 8.0 && s.can.may(&Order::Hide) && s.how != How::Stuck(Why::Refused) {
            self.say("too weak for the dark");
            return Some(Order::Hide);
        }
        if s.bag.best_pick().is_some_and(|t| t.item.pick() >= 2 && t.left > 60) && s.bag.free() > 4 && s.bag.count(Item::RawIron) + s.bag.count(Item::Iron) < 36 && s.how != How::Stuck(Why::NoneSeen) {
            self.say("dark up there, so get iron");
            return Some(Order::Mine { what: Find::Iron, n: 36 });
        }
        None
    }

    /// Tools, food, a bed, iron, and what is made from it
    fn basics(&mut self, s: &Sight) -> Option<Order> {
        let picks: u32 = s.bag.tools.iter().filter(|t| t.item.pick() >= 2).map(|t| t.left).sum();
        if picks < 20 {
            return self.want(s, Item::StonePick, s.bag.count(Item::StonePick) + 1);
        }
        if swings(s, Item::StoneSword) < 15 {
            return self.want(s, if s.bag.count(Item::Iron) >= 2 { Item::IronSword } else { Item::StoneSword }, s.bag.count(Item::StoneSword) + 1);
        }
        if !s.bag.has(Item::StoneAxe) && s.bag.count(Item::Cobble) >= 3 && s.bag.count(Item::Stick) >= 2 && s.armour() < 1.0 {
            return self.want(s, Item::StoneAxe, 1);
        }
        // enough to eat, before it is urgent
        let raw = s.bag.count(Item::RawMeat) as f64 * 8.0;
        // nobody walks about for it with a full stomach when there is none in sight. by the way there will be some
        let some = raw > 0.0 || s.bag.has(Item::Hay) || [Spot::Hay, Spot::Animals].iter().any(|&k| self.mem.near(s, k, 1).is_some_and(|k| s.far(k.x, k.z) < 600.0));
        if s.bag.food() + raw + s.food < if some || s.hp < 14.0 { 36.0 } else { 16.0 } {
            if let Some(order) = self.food(s, 48.0) {
                return Some(order);
            }
        }
        if s.bag.food() < 16.0 && raw >= 16.0 {
            return self.want(s, Item::Meat, s.bag.count(Item::Meat) + s.bag.count(Item::RawMeat));
        }
        // with the iron for it in the bag nothing helps more than wearing it
        if s.bag.count(Item::Iron) >= 20 && s.armour() < 13.0
            && let Some(order) = self.iron(s)
        {
            return Some(order);
        }
        // a bed, as soon as there are sheep or a village. it doesn't go out of its way for long
        if !s.bag.has(Item::Bed) && (self.mem.bed.is_none() || self.home_bed_stays.is_some()) {
            if let Some(k) = self.mem.near(s, Spot::Beds, 1).filter(|k| s.far(k.x, k.z) < 500.0) {
                self.say("a bed from the village");
                if s.deep > 4.0 {
                    return Some(Order::Surface);
                }
                return Some(if s.far(k.x, k.z) > 100.0 { Order::Go { x: k.x, z: k.z } } else { Order::Mine { what: Find::Bed, n: 1 } });
            }
            if s.bag.count(Item::Wool) >= 3 || self.mem.near(s, Spot::Sheep, 1).is_some_and(|k| s.far(k.x, k.z) < 500.0) {
                return self.want(s, Item::Bed, 1);
            }
        }
        self.iron(s)
    }

    /// Meat, or bread from the hay of a village
    fn food(&mut self, s: &Sight, points: f64) -> Option<Order> {
        if s.bag.food() >= points {
            return None;
        }
        if s.cooks(Item::Meat) > 0 {
            return self.want(s, Item::Meat, s.bag.count(Item::Meat) + s.cooks(Item::Meat));
        }
        if s.bag.has(Item::Hay) {
            return self.want(s, Item::Bread, s.bag.count(Item::Bread) + 3 * s.bag.count(Item::Hay));
        }
        let hay = self.mem.near(s, Spot::Hay, 3).filter(|k| s.far(k.x, k.z) < 600.0);
        let herd = self.mem.near(s, Spot::Animals, 1);
        if let Some(k) = hay
            && herd.is_none_or(|h| s.far(h.x, h.z) > 0.4 * s.far(k.x, k.z))
        {
            let n = (((points - s.bag.food()) / 15.0).ceil() as u32).min(k.n).max(1);
            return self.gather(s, Spot::Hay, Order::Mine { what: Find::Hay, n });
        }
        let missing = ((points - s.bag.food()) / 8.0).ceil() as u32;
        // more than one at a time, so that it cooks once
        if s.bag.count(Item::RawMeat) >= missing {
            return self.want(s, Item::Meat, s.bag.count(Item::Meat) + missing);
        }
        self.gather(s, Spot::Animals, Order::Hunt { wool: false })
    }

    fn iron(&mut self, s: &Sight) -> Option<Order> {
        let self_has = |i: Item| s.bag.has(i) || s.wears(i);
        let owned = |b: &Brain, i: Item| b.has(s, i) > 0 || match i {
            Item::IronPick => s.bag.has(Item::DiamondPick),
            Item::IronSword => s.bag.has(Item::DiamondSword),
            Item::Bucket => s.bag.has(Item::WaterBucket) || b.mem.overworld_portal.is_some(),
            Item::IronHelmet => self_has(Item::DiamondHelmet),
            Item::IronChest => self_has(Item::DiamondChest),
            Item::IronLegs => self_has(Item::DiamondLegs),
            Item::IronBoots => s.wears(Item::GoldBoots) || self_has(Item::DiamondBoots),
            _ => false,
        };
        let wanted: Vec<(Item, u32)> = IRON
            .iter()
            .copied()
            .filter(|&(i, _)| i.armour().is_none() || self.policy.armour > 0.0)
            .filter(|&(i, _)| !owned(self, i) && self.mem.stashed(i) == 0)
            .collect();
        for i in IRON.iter().map(|i| i.0) {
            if !owned(self, i) && self.mem.stashed(i) > 0 {
                return self.want(s, i, 1);
            }
        }
        if wanted.is_empty() {
            return None;
        }
        // a pickaxe and a shield come first, the rest when those are there
        let early = wanted.iter().any(|w| w.0 == Item::Shield);
        let need: u32 = wanted.iter().take(if early { wanted.iter().position(|w| w.0 == Item::Shield).unwrap() + 1 } else { wanted.len() }).map(|w| w.1).sum();
        let have = s.bag.count(Item::Iron) + self.mem.stashed(Item::Iron);
        // it was called away from the furnaces
        if s.cooks(Item::Iron) > 0 {
            return self.want(s, Item::Iron, s.bag.count(Item::Iron) + s.cooks(Item::Iron));
        }
        // the first pickaxe helps with all the rest, so that one is made at once
        let first = wanted[0].0 == Item::IronPick && have >= 3;
        if !first && have < need {
            let raw = s.bag.count(Item::RawIron);
            if have + raw < need {
                // cobblestone for furnaces comes by itself on the way
                return self.want(s, Item::RawIron, need - have);
            }
            return self.want(s, Item::Iron, need);
        }
        self.want(s, wanted[0].0, 1)
    }

    fn to_the_nether(&mut self, s: &Sight) -> Order {
        let helps = self.team.as_ref().is_some_and(|t| t.builder != t.me);
        if self.mem.overworld_portal.is_none() && !s.cold_portal && helps {
            // somebody else makes the portal
            if let Some(order) = self.ready(s, 128) {
                return order;
            }
            // whoever has nothing left to do makes one as well. the first that burns is for all of them
            if s.armour() < 15.0 || s.hp < 16.0 || self.team.as_ref().is_some_and(|t| t.mates.iter().any(|m| m.up && m.bag.count(Item::Obsidian) >= 10)) {
                return self.idle(s);
            }
        }
        if self.mem.overworld_portal.is_none() && !s.cold_portal {
            // water puts out what the lava down there does to it
            let first_the_diamonds = s.deep > 4.0 && s.bag.has(Item::IronPick) && !s.bag.has(Item::DiamondPick) && s.bag.count(Item::Diamond) < 5;
            if s.can.may(&Order::FillBucket)
                && !first_the_diamonds
                && let Some(order) = self.want(s, Item::WaterBucket, 1)
            {
                return order;
            }
            if self.policy.diamond_sword && s.bag.has(Item::IronPick) && s.bag.count(Item::Diamond) < 5 && !s.bag.has(Item::DiamondPick) {
                return self.want(s, Item::Diamond, 5).unwrap();
            }
            if let Some(order) = self.want(s, Item::Obsidian, 10) {
                return order;
            }
            if s.deep > 4.0 {
                return Order::Surface;
            }
            self.say("build the portal");
            return self.on_ground(s, Order::BuildPortal);
        }
        if s.cold_portal && s.portal.is_none() {
            if let Some(order) = self.want(s, Item::FlintSteel, 1) {
                return order;
            }
            self.say("light the portal");
            return Order::LightPortal;
        }
        if self.policy.diamond_sword && s.bag.count(Item::Diamond) >= 2 && !s.bag.has(Item::DiamondSword) {
            return self.want(s, Item::DiamondSword, 1).unwrap();
        }
        if let Some(order) = self.ready(s, 128) {
            return order;
        }
        let (x, z) = self.mem.overworld_portal.unwrap();
        if s.far(x, z) > 60.0 {
            self.say("to the portal");
            return Order::Go { x, z };
        }
        if let Some(order) = self.home(s) {
            return order;
        }
        if s.hp < 18.0 && s.food >= 18.0 {
            self.say("get well before it goes through");
            return Order::Hide;
        }
        self.say("into the Nether");
        Order::Enter(Gate::Nether)
    }

    /// Packed and ready, so it stays near the one who looks for the stronghold
    fn follow_keeper(&mut self, s: &Sight) -> Order {
        let k = self.team.as_ref().map(|t| &t.mates[t.keeper]).filter(|k| k.up && k.dim == s.dim && s.far(k.x, k.z) > 150.0 && k.bag.has(Item::Eye)).map(|k| (k.x.round(), k.z.round()));
        match k {
            Some((x, z)) if !s.dark() => {
                self.say("after the one with the eyes");
                // it moves on. a place that it was at is good enough
                match self.order {
                    Order::Go { x: a, z: b } if (a - x).hypot(b - z) < 120.0 && s.far(a, b) > 20.0 => Order::Go { x: a, z: b },
                    _ => Order::Go { x, z },
                }
            }
            _ => self.idle(s),
        }
    }

    /// Nothing left to do but to wait for the others. Blocks and coal are always good for something
    fn idle(&mut self, s: &Sight) -> Order {
        if s.bag.free() > 6 && s.bag.count(Item::Cobble) < 640 {
            self.say("blocks, while it waits for the others");
            return Order::Mine { what: Find::Stone, n: 640 };
        }
        self.say("wait for the others");
        if s.how == How::Stuck(Why::Refused) { Order::Wait } else { Order::Hide }
    }

    /// What it takes along to a place where it can't get any
    fn ready(&mut self, s: &Sight, blocks: u32) -> Option<Order> {
        if swings(s, Item::IronSword) < 80 {
            let more = s.bag.count(Item::IronSword) + 1;
            return self.want(s, Item::IronSword, more);
        }
        // for the End one that lasts, because every way back to the ground there is made of blocks that it digs
        // and digging those that it takes along wears it down as well
        let (pick, uses) = if blocks > 200 { (Item::DiamondPick, if s.bag.free() > 1 { 1200 } else { 500 }) } else { (Item::IronPick, 80) };
        if s.bag.uses(Item::DiamondPick) + if blocks > 200 { 0 } else { s.bag.uses(Item::IronPick) } < uses {
            let more = s.bag.count(pick) + 1;
            return self.want(s, pick, more);
        }
        if s.shield.is_none_or(|t| t.left < 60) && !s.bag.has(Item::Shield) {
            return self.want(s, Item::Shield, 1 + s.shield.is_some() as u32);
        }
        if self.policy.diamond_armour {
            const ALL: [(Item, u32); 4] = [(Item::DiamondChest, 8), (Item::DiamondLegs, 7), (Item::DiamondHelmet, 5), (Item::DiamondBoots, 4)];
            let missing: Vec<_> = ALL.into_iter().filter(|&(i, _)| self.has(s, i) == 0).collect();
            // all the diamonds in one trip
            let kept = missing.iter().filter(|m| self.mem.stashed(m.0) == 0).map(|m| m.1).sum();
            if let Some(order) = self.want(s, Item::Diamond, kept) {
                return Some(order);
            }
            if let Some(m) = missing.first() {
                return self.want(s, m.0, 1);
            }
        }
        for (i, item) in [Item::IronHelmet, Item::IronChest, Item::IronLegs, Item::IronBoots].into_iter().enumerate() {
            let left = s.worn[i].map_or(0, |t| t.left);
            if left < 40 && !s.bag.has(item) && self.policy.armour > 0.0 {
                return self.want(s, item, 1 + s.wears(item) as u32);
            }
        }
        if let Some(order) = self.want(s, Item::FlintSteel, 1) {
            return Some(order);
        }
        if self.policy.gold_boots && self.has(s, Item::GoldBoots) == 0 {
            return self.want(s, Item::GoldBoots, 1);
        }
        if let Some(order) = self.food(s, self.policy.food * if blocks > 200 { 2.0 } else { 1.0 }) {
            return Some(order);
        }
        // never more than there is room for next to all the rest, or it throws them away again
        let stacks: u32 = [Item::Cobble, Item::Netherrack, Item::EndStone].iter().map(|&i| s.bag.count(i).div_ceil(64)).sum();
        let blocks = blocks.min(((s.bag.free() + stacks).saturating_sub(2) * 64).max(256));
        if s.bag.blocks() < blocks {
            // make room first, a bridge takes 17 slots
            if s.bag.free() * 64 + 63 < blocks - s.bag.blocks()
                && let Some(order) = guard::lighten(s, self.keep)
            {
                self.say("make room");
                return Some(order);
            }
            let others = s.bag.blocks() - s.bag.count(Item::Cobble);
            return self.want(s, Item::Cobble, blocks - others);
        }
        None
    }

    /// Beside the portal: a bed to come back to, and a chest for what it doesn't need down there
    fn home(&mut self, s: &Sight) -> Option<Order> {
        if s.deep > 4.0 {
            return Some(Order::Surface);
        }
        let there = self.home_bed_stays.is_some_and(|b| s.far(b.0, b.1) < 100.0);
        if s.bag.has(Item::Bed) && !there {
            self.settle = true;
            self.say("the bed stays here");
            return Some(self.on_ground(s, Order::Place(Item::Bed)));
        }
        let bed = self.mem.bed.filter(|b| s.far(b.0, b.1) < 48.0);
        if bed.is_some() && self.home_bed != bed && s.can.may(&Order::SetSpawn) {
            self.say("come back here after dying");
            let (x, z) = bed.unwrap();
            return Some(if s.far(x, z) > 40.0 { Order::Go { x, z } } else { Order::SetSpawn });
        }
        if !self.policy.stash || !s.can.may(&Order::Put { goods: vec![] }) {
            return None;
        }
        let chest = self.mem.stash.filter(|c| s.far(c.0, c.1) < 100.0 || self.team.is_some());
        if self.team.is_some() && chest.is_some_and(|c| s.far(c.0, c.1) > 90.0) {
            return None;
        }
        if chest.is_none() {
            return self.set_up(s, Item::Chest);
        }
        let goods = self.surplus(s);
        if goods.is_empty() || s.how == How::Stuck(Why::Full) {
            return None;
        }
        self.say("keep it safe at home");
        Some(Order::Put { goods })
    }

    fn surplus(&self, s: &Sight) -> Vec<(Item, u32)> {
        use Item::*;
        if self.team.is_some() {
            // what is good for one of the others. the rest only fills the chest
            let keep = |i: Item| match i {
                Iron | Gold | Diamond | Pearl | BlazeRod | BlazePowder | Eye | Obsidian => 0,
                IronPick if s.bag.has(DiamondPick) => 0,
                IronSword if s.bag.has(DiamondSword) => 0,
                DiamondPick | DiamondSword | Shield => 1,
                IronHelmet | IronChest | IronLegs | IronBoots | DiamondHelmet | DiamondChest | DiamondLegs | DiamondBoots => 0,
                _ => u32::MAX,
            };
            return s.bag.list().into_iter().filter_map(|(i, n)| n.checked_sub(keep(i)).filter(|&n| n > 0).map(|n| (i, n))).collect();
        }
        let keep = |i: Item| match i {
            Iron | Gold | Diamond | Pearl | BlazeRod | BlazePowder | Eye | Obsidian | Bucket | WaterBucket | Wool | Log | Planks | Thread | Feather | Bow | Arrow => 0,
            IronPick if s.bag.has(DiamondPick) => 0,
            StoneSword | StoneAxe | WoodPick | StonePick => 0,
            Coal => 16,
            _ => u32::MAX,
        };
        s.bag.list().into_iter().filter_map(|(i, n)| n.checked_sub(keep(i)).filter(|&n| n > 0).map(|n| (i, n))).collect()
    }

    // ---- the Nether

    fn nether(&mut self, s: &Sight) -> Order {
        if let Some(order) = self.fetch(s) {
            return order;
        }
        let (pearls, rods) = self.short_of(s);
        let worn_out = swings(s, Item::IronSword) < 15;
        let hungry = s.bag.food() < 24.0;
        if pearls + rods == 0 || worn_out || hungry {
            self.say(if pearls + rods == 0 { "enough, home" } else { "not without food and a sword, home" });
            return self.leave_nether(s);
        }
        // blazes that are there already
        let near = |k: Kind, r: f64| s.mobs.iter().filter(|m| m.kind == k && s.far(m.x, m.z) < r).min_by(|a, b| s.far(a.x, a.z).total_cmp(&s.far(b.x, b.z)));
        if rods > 0
            && let Some(m) = near(Kind::Blaze, 16.0)
        {
            self.say("a blaze, for its rod");
            return Order::Fight { id: m.id };
        }
        if self.order != Order::Ambush {
            self.lurks = s.t;
        }
        // in good armour it goes to them if none comes by itself, whoever else is about, but not into a crowd
        let done = matches!(self.order, Order::Fight { .. }) && matches!(s.how, How::Stuck(_));
        if pearls > 0
            && guard::after_endermen(s)
            && !done
            && (s.t - self.lurks > guard::PATIENCE || matches!(self.order, Order::Fight { .. }))
            && let Some(m) = near(Kind::Enderman, 64.0)
            && s.mobs.iter().filter(|o| o.angry && o.id != m.id && s.far(o.x, o.z) < 16.0).count() < 2
        {
            self.say("an enderman, for its pearl");
            return Order::Fight { id: m.id };
        }
        if s.t - self.lurks > 90.0
            && let Some(k) = self.mem.near(s, Spot::Warped, 1)
        {
            // none has come for so long that another place can only be better
            self.lurks = s.t;
            self.mem.forget(s.dim, Spot::Warped, k.x, k.z);
        }
        let blazes = self.mem.near(s, Spot::Blazes, 1).filter(|_| rods > 0);
        let forest = self.mem.near(s, Spot::Warped, 1).filter(|_| pearls > 0);
        let far = |k: &super::memory::Known| s.far(k.x, k.z);
        let to = match (blazes, forest) {
            (Some(a), Some(b)) => Some(if far(&a) < far(&b) { (a, "to the blazes") } else { (b, "to the endermen") }),
            (a, b) => a.map(|a| (a, "to the blazes")).or(b.map(|b| (b, "to the endermen"))),
        };
        match to {
            // putting up the roof takes it a few steps away, and that is no reason to begin again
            Some((k, why)) if s.far(k.x, k.z) < if self.order == Order::Ambush { 20.0 } else { 6.0 } => {
                self.say("wait for the next one");
                if why == "to the endermen" {
                    if s.bag.blocks() < 16 {
                        return Order::Mine { what: Find::Netherrack, n: 64 };
                    }
                    if s.can.may(&Order::Ambush) { Order::Ambush } else { Order::Wait }
                } else {
                    Order::Wait
                }
            }
            Some((k, why)) => {
                self.say(why);
                Order::Go { x: k.x, z: k.z }
            }
            None => {
                self.say(if rods > 0 { "look for a fortress" } else { "look for endermen" });
                self.explore(s, 200.0)
            }
        }
    }

    fn leave_nether(&mut self, s: &Sight) -> Order {
        match self.mem.nether_portal {
            Some((x, z)) if s.far(x, z) > 60.0 => Order::Go { x, z },
            Some(_) if s.cold_portal && s.portal.is_none() && s.bag.has(Item::FlintSteel) => Order::LightPortal,
            Some(_) => Order::Enter(Gate::Nether),
            _ => {
                self.say("the way home is gone");
                self.explore(s, 100.0)
            }
        }
    }

    // ---- the End

    fn to_the_end(&mut self, s: &Sight) -> Order {
        let missing = self.mem.missing_eyes.unwrap_or(self.policy.eyes);
        let keeper = self.team.as_ref().is_none_or(|t| t.me == t.keeper);
        // everything out of the chest first
        let made_of = [Item::BlazeRod, Item::BlazePowder, Item::Pearl, Item::Eye];
        let gather = keeper && !self.mem.end_open;
        for item in made_of.into_iter().filter(|_| gather) {
            let kept = self.mem.stashed(item);
            if kept > 0
                && let Some(order) = self.want(s, item, s.bag.count(item) + kept)
            {
                return order;
            }
        }
        if self.mem.missing_eyes != Some(0) && keeper {
            let eyes = s.bag.count(Item::Eye) + s.bag.count(Item::Pearl).min(s.bag.count(Item::BlazePowder) + 2 * s.bag.count(Item::BlazeRod));
            let keep = (self.policy.route == Route::Dragon) as u32;
            let goal = eyes.min(s.bag.count(Item::Eye) + s.bag.count(Item::Pearl) - keep.min(s.bag.count(Item::Pearl)));
            if s.bag.count(Item::Eye) < goal
                && let Some(order) = self.want(s, Item::Eye, goal)
            {
                return order;
            }
        }
        // packed at home, where the furnaces are
        let there = self.mem.stronghold.is_some_and(|p| s.far(p.0, p.1) < 300.0);
        let blocks = if self.policy.route == Route::Bridge { self.policy.bridge } else { 256 };
        let bridges = |m: &super::team::Mate| m.up && (m.dim == Dim::End || m.bag.blocks() >= 900);
        let blocks = if self.team.as_ref().is_some_and(|t| t.others().any(bridges)) && s.bag.blocks() < 900 { 448 } else { blocks };
        self.keep.blocks = blocks + 64;
        // the one with the eyes goes ahead and opens the way, while the others pack
        let ahead = self.team.is_some() && s.bag.has(Item::Eye) && missing > 0 && (keeper || self.mem.stronghold.is_some()) && s.armour() >= 10.0 && s.bag.food() >= 40.0;
        if ahead {
            // packs when that is done
        } else if !there || s.bag.blocks() + 40 < blocks || s.bag.food() < self.policy.food || s.armour() < 10.0 {
            if let Some(order) = self.ready(s, blocks) {
                return order;
            }
            if self.policy.route == Route::Dragon {
                if let Some(order) = self.want(s, Item::Bow, 1).or_else(|| self.want(s, Item::Arrow, 64)) {
                    return order;
                }
            }
        }
        if !s.bag.has(Item::Bed)
            && let Some(b) = self.mem.bed.filter(|b| !there && s.far(b.0, b.1) < 300.0)
        {
            self.home_bed_stays = None;
            self.say("take the bed along");
            return if s.far(b.0, b.1) > 40.0 { Order::Go { x: b.0, z: b.1 } } else { Order::PickUp(Item::Bed) };
        }
        let Some((x, z)) = self.mem.stronghold else { return if keeper { self.follow_eyes(s) } else { self.follow_keeper(s) } };
        if s.far(x, z) > 60.0 {
            self.say("to the stronghold");
            return if s.deep > 4.0 { Order::Surface } else { Order::Go { x, z } };
        }
        // a bed right above it: whoever dies in the End starts here again
        if s.deep < 4.0 {
            let refused = s.how == How::Stuck(Why::Refused) && self.order == Order::Place(Item::Bed);
            self.no_bed_there |= refused; // some of them are under the sea
            let there = self.home_bed_stays.is_some_and(|b| s.far(b.0, b.1) < 100.0);
            if s.bag.has(Item::Bed) && !self.no_bed_there && !there {
                self.settle = true;
                self.say("a bed close by, to come back to");
                return Order::Place(Item::Bed);
            }
            let bed = self.mem.bed.filter(|b| s.far(b.0, b.1) < 100.0);
            if bed.is_some() && self.home_bed != bed && s.can.may(&Order::SetSpawn) {
                self.say("come back here after dying");
                let (x, z) = bed.unwrap();
                return if s.far(x, z) > 40.0 { Order::Go { x, z } } else { Order::SetSpawn };
            }
        }
        if missing > 0 && self.team.is_some() && !s.bag.has(Item::Eye) {
            self.say("wait for the one with the eyes");
            return Order::Hide;
        }
        if missing > 0 {
            self.say("eyes into the portal");
            return Order::FillFrames;
        }
        if s.hp < 18.0 && s.food >= 18.0 {
            self.say("get well before it goes through");
            return Order::Hide;
        }
        self.say("into the End");
        Order::Enter(Gate::End)
    }

    /// Two throws from different places cross at the stronghold
    fn follow_eyes(&mut self, s: &Sight) -> Order {
        if s.deep > 4.0 {
            return Order::Surface;
        }
        let rays = &self.mem.rays;
        let fresh = |r: &(f64, f64, f64)| s.far(r.0, r.1) < 30.0;
        self.why = "follow the eyes of ender".into();
        match rays.len() {
            0 => Order::ThrowEye,
            1 => {
                let (x, z, a) = rays[0];
                // half along and half across, so that the second ray crosses the first at a good angle
                let (tx, tz) = (x + 350.0 * (a + 0.7).cos(), z + 350.0 * (a + 0.7).sin());
                if s.far(x, z) > 300.0 { Order::ThrowEye } else { Order::Go { x: tx.round(), z: tz.round() } }
            }
            n => {
                let ((x1, z1, a), (x2, z2, b)) = (rays[n - 2], rays[n - 1]);
                let cross = a.cos() * b.sin() - a.sin() * b.cos();
                let along = ((x2 - x1) * b.sin() - (z2 - z1) * b.cos()) / cross;
                let hit = (x1 + along * a.cos(), z1 + along * a.sin());
                let good = cross.abs() > 0.01 && along > 0.0 && along < 4000.0;
                if good && s.far(hit.0, hit.1) > 40.0 {
                    return Order::Go { x: hit.0.round(), z: hit.1.round() };
                }
                if fresh(&rays[n - 1]) {
                    // just thrown and still no crossing: walk the way it points
                    let (tx, tz) = (x2 + 300.0 * b.cos(), z2 + 300.0 * b.sin());
                    return Order::Go { x: tx.round(), z: tz.round() };
                }
                Order::ThrowEye
            }
        }
    }

    fn end(&mut self, s: &Sight) -> Order {
        let out = s.x.hypot(s.z);
        let on_island = self.mem.is_at(Dim::End, Spot::Island, s.x, s.z);
        let stranded = s.how == How::Stuck(Why::Lacks) && s.bag.blocks() == 0 && !on_island && out > 90.0;
        if stranded || s.bag.best_pick().is_none() && s.bag.blocks() < 20 && self.order != Order::TakeElytra {
            self.say("no blocks and no way to get any, so this life is over");
            return Order::Jump;
        }
        if out > 1000.0 {
            // never leave the ground without the blocks to come back to it
            if on_island && s.bag.best_pick().is_some() && (s.bag.blocks() < 200 || s.bag.blocks() < 448 && matches!(self.order, Order::Mine { .. } | Order::Eat(_))) {
                self.say("more blocks");
                return Order::Mine { what: Find::EndStone, n: s.bag.count(Item::EndStone) + 448 - s.bag.blocks() };
            }
            self.turned_back &= !on_island;
            if !on_island
                && let Some(k) = self.mem.near(s, Spot::Island, 1)
                && (self.turned_back || (s.bag.blocks() as f64) < 1.3 * s.far(k.x, k.z) + 24.0)
            {
                self.turned_back = true;
                self.say("back to the ground while there are blocks");
                return Order::Go { x: k.x, z: k.z };
            }
        }
        if let Some(k) = self.mem.near(s, Spot::Ship, 1) {
            self.say("a ship, and the elytra in it");
            return if s.far(k.x, k.z) > 90.0 { Order::Go { x: k.x, z: k.z } } else { Order::TakeElytra };
        }
        if out < 1000.0 {
            if self.policy.route == Route::Dragon && s.bag.has(Item::Pearl) {
                if s.gateway {
                    self.say("through the gateway");
                    return Order::Enter(Gate::Gateway);
                }
                if s.bag.has(Item::Bow) && s.bag.count(Item::Arrow) > 0 {
                    self.say("the dragon");
                    return Order::FightDragon;
                }
            }
            self.say("over nothing to the outer islands");
            if s.bag.blocks() < 900 && out < 90.0 {
                self.say("more blocks for the bridge");
                return Order::Mine { what: Find::EndStone, n: 960 };
            }
            // straight out from where it is
            let k = 1100.0 / out.max(1.0);
            return if out < 90.0 { Order::Bridge { x: 1100.0, z: 0.0 } } else { self.keep_bridge(s, k) };
        }
        self.say("look for a city with a ship");
        self.explore(s, 220.0)
    }

    fn keep_bridge(&mut self, s: &Sight, k: f64) -> Order {
        match self.order {
            Order::Bridge { x, z } if s.far(x, z) > 5.0 => Order::Bridge { x, z },
            _ => Order::Bridge { x: (s.x * k).round(), z: (s.z * k).round() },
        }
    }
}

/// Whether that is something for the surface
fn goes_up(order: &Order) -> bool {
    matches!(order, Order::Surface | Order::Go { .. } | Order::Hunt { .. } | Order::Mine { what: Find::Logs | Find::Hay | Find::Bed, .. })
}

/// How often it can still hit with swords that are at least this good
fn swings(s: &Sight, least: Item) -> u32 {
    s.bag.tools.iter().filter(|t| t.item.sword().is_some_and(|p| p >= least.sword().unwrap())).map(|t| t.left).sum()
}

pub fn spot_of(what: Find) -> Option<Spot> {
    Some(match what {
        Find::Logs => Spot::Logs,
        Find::Coal => Spot::Coal,
        Find::Iron => Spot::Iron,
        Find::Gold => Spot::Gold,
        Find::Diamond => Spot::Diamond,
        Find::Gravel => Spot::Gravel,
        Find::Hay => Spot::Hay,
        Find::Bed => Spot::Beds,
        _ => return None,
    })
}
