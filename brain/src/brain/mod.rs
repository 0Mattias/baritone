//! Decides what one bot does next.
//!
//! There is no list of steps that it works through. Each time it looks at what the bot has and where it is, works back from the elytra to
//! the first thing that is missing, and gives the order for that. So when the bot dies or loses its pickaxe there is nothing to repair: the
//! next answer is simply another one. Above it stand the rules in [`guard`]. They are asked first, every time, and the plan never hears of it.

pub mod guard;
pub mod memory;
mod plan;
pub mod team;

use crate::order::{Find, Order, Skill};
use crate::sight::{Dim, How, Kind, Sight, Why};
use memory::{Lost, Memory};
use std::collections::BTreeMap;

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Route {
    /// Over nothing to the outer islands, straight from where the End portal lets it out, and leave the dragon alone
    Bridge,
    /// Kill the dragon and take the gateway
    Dragon,
}

/// What can be chosen. The defaults did best, or as well as anything, in 200 made-up worlds
#[derive(Clone, Copy, PartialEq, Debug)]
pub struct Policy {
    pub route: Route,
    /// Food points to take on a long trip
    pub food: f64,
    /// Armour points before it goes to the Nether, 0 for none
    pub armour: f64,
    pub gold_boots: bool,
    pub diamond_sword: bool,
    /// Keep spare things in a chest beside the portal. Made no difference in the made-up world, so it is off
    pub stash: bool,
    pub diamond_armour: bool,
    /// Eyes of ender to bring for the portal. It takes 12, less those that are in it already
    pub eyes: u32,
    /// Eyes of ender on top of what the portal needs
    pub spare_eyes: u32,
    /// Blocks for the way over nothing
    pub bridge: u32,
    /// Below this it stops everything else to get well
    pub weak: f64,
    /// Below this it runs
    pub flee: f64,
    /// How much worse a fight goes than it reckons
    pub fear: f64,
    /// Whether the safety rules are on. Only off to see what they are worth
    pub guard: bool,
}

impl Default for Policy {
    fn default() -> Policy {
        Policy {
            route: Route::Bridge,
            food: 120.0,
            armour: 15.0,
            gold_boots: false,
            diamond_sword: true,
            stash: false,
            diamond_armour: true,
            eyes: 12,
            spare_eyes: 1,
            bridge: 1050,
            weak: 14.0,
            flee: 8.0,
            fear: 1.0,
            guard: true,
        }
    }
}

pub struct Brain {
    /// The others, if it isn't alone
    pub team: Option<team::Team>,
    pub policy: Policy,
    pub mem: Memory,
    pub order: Order,
    /// Why it gave that order, in a few words
    pub why: String,
    /// Which part gave it
    pub by_guard: bool,
    /// Orders that got stuck or stood still, for the report
    pub hung: u32,
    pub stuck: u32,
    pub troubles: BTreeMap<(&'static str, Why), u32>,
    leg: Option<(f64, f64)>,
    /// The bed that it comes back to after dying
    home_bed: Option<(f64, f64)>,
    no_bed_there: bool,
    settle: bool,
    /// A bed that stands where it should, and isn't taken along
    home_bed_stays: Option<(f64, f64)>,
    keep: guard::Keep,
    turned_back: bool,
    /// It couldn't dig in where it is, so there is no use in trying until then
    no_hole_until: f64,
    /// Where it goes when it can't put anything down where it is
    ashore: Option<(f64, f64)>,
    /// How often it ran away in a row, and when last
    legs: u32,
    ran: f64,
    looked: f64,
    again: u32,
    mark: (f64, f64, f64, f64, u32),
    marked: f64,
    /// Where it hung the last time, and how often in a row
    hung_at: (f64, f64),
    hangs: u32,
    /// Since when it waits for an enderman that doesn't come
    lurks: f64,
    /// Since when it has been going round in circles: where, when, with what, and how many orders ago
    rut: (f64, f64, f64, u32, u32),
    away_until: f64,
    /// Since when it has been digging or hunting without getting anything for it, and what it had then
    dry: (f64, u32),
    /// When and where it threw something away
    tossed: (f64, f64, f64),
    /// When and where it was out of air
    soaked: Vec<(f64, f64, f64)>,
    last: Option<Sight>,
}

impl Brain {
    pub fn new(policy: Policy) -> Brain {
        Brain {
            team: None,
            policy,
            mem: Memory::default(),
            order: Order::Wait,
            why: String::new(),
            by_guard: false,
            hung: 0,
            stuck: 0,
            troubles: BTreeMap::new(),
            leg: None,
            home_bed: None,
            no_bed_there: false,
            settle: false,
            home_bed_stays: None,
            keep: guard::Keep { blocks: 256, bow: policy.route == Route::Dragon },
            turned_back: false,
            no_hole_until: 0.0,
            ashore: None,
            legs: 0,
            ran: 0.0,
            looked: -100.0,
            again: 0,
            mark: (0.0, 0.0, 0.0, 0.0, 0),
            marked: 0.0,
            hung_at: (0.0, 0.0),
            hangs: 0,
            lurks: 0.0,
            rut: (0.0, 0.0, 0.0, 0, 0),
            away_until: 0.0,
            dry: (0.0, 0),
            tossed: (0.0, 0.0, 0.0),
            soaked: vec![],
            last: None,
        }
    }

    pub fn think(&mut self, s: &Sight) -> Order {
        self.remember(s);
        let order = self.decide(s);
        self.last = Some(s.clone());
        self.order = order.clone();
        order
    }

    fn decide(&mut self, s: &Sight) -> Order {
        if s.dead {
            self.say("dead");
            self.by_guard = false;
            return Order::Respawn;
        }
        // once it has given this life up, it doesn't save it again
        if self.order == Order::Jump && s.dim == Dim::End && s.bag.best_pick().is_none() {
            return Order::Jump;
        }
        if self.order == Order::Hide && matches!(s.how, How::Stuck(_)) {
            self.no_hole_until = s.t + 20.0;
        }
        let without;
        let seen = if s.t < self.no_hole_until {
            without = Sight { can: s.can.without(Skill::UseOnBlock), ..s.clone() };
            &without
        } else {
            s
        };
        if self.policy.guard
            && let Some(order) = guard::rule(seen, &self.policy, &self.order, self.keep, self.legs, s.t - self.lurks, &mut self.why)
            && s.can.may(&order)
            && !(matches!(order, Order::Drop { .. }) && s.how != How::Stuck(Why::Full) && self.order != order && s.t - self.tossed.0 < 20.0 && s.far(self.tossed.1, self.tossed.2) < 8.0)
        {
            self.by_guard = true;
            if let Order::Drop { .. } = order {
                // it picks up again what lies right there
                if self.order != order || self.tossed.0 == 0.0 {
                    self.tossed = (s.t, s.x, s.z);
                }
            }
            if order == Order::GetOut && s.wet && !s.in_lava && self.order != order && s.dim == Dim::Overworld {
                self.soaked.retain(|w| s.t - w.0 < 120.0 && s.far(w.1, w.2) < 32.0);
                self.soaked.push((s.t, s.x, s.z));
                if self.soaked.len() > 1 {
                    // whatever it digs here runs full of water
                    self.soaked.clear();
                    self.ashore = Some(self.dry_land(s));
                }
            }
            if matches!(order, Order::Flee { .. }) && order != self.order {
                self.legs += 1;
                self.ran = s.t;
            }
            return order;
        }
        if s.t - self.ran > 15.0 {
            self.legs = 0;
        }
        let was_guard = std::mem::replace(&mut self.by_guard, false);
        // standing still for longer than anything takes: let go of the order, and give it again if it is still the right one
        let mark = (s.x, s.z, s.deep, s.food + s.hp, s.bag.list().iter().map(|i| (i.0 as u32 + 1) * i.1).sum());
        if mark != self.mark || matches!(self.order, Order::Wait | Order::Hide | Order::Ambush) || self.order == Order::Sleep && self.team.is_some() {
            self.mark = mark;
            self.marked = s.t;
        } else if s.t - self.marked > 25.0 {
            self.marked = s.t;
            self.hung += 1;
            self.leg = None;
            self.hangs = if s.far(self.hung_at.0, self.hung_at.1) < 4.0 { self.hangs + 1 } else { 1 };
            self.hung_at = (s.x, s.z);
            if self.hangs % 3 == 0 {
                self.say("it hangs here, try somewhere else");
                return self.elsewhere(s);
            }
            self.say("it hangs, begin again");
            return Order::Wait;
        }
        // looking for something that isn't there takes as long as it is let
        if self.dry.1 != mark.4 || !matches!(self.order, Order::Mine { .. } | Order::Hunt { .. }) {
            self.dry = (s.t, mark.4);
        } else if s.t - self.dry.0 > 100.0 && s.can.may(&Order::Go { x: 0.0, z: 0.0 }) {
            self.dry.0 = s.t;
            self.learn_from(s, Why::NoneSeen);
            self.away_until = s.t + 40.0;
            let go = self.elsewhere(s);
            self.say("nothing comes of it, look somewhere else");
            return go;
        }
        // an order that goes well is left alone, except that on the way somewhere it looks up now and then
        let walking = matches!(self.order, Order::Go { .. } | Order::Bridge { .. } | Order::Ambush);
        if s.how == How::Going && !was_guard && self.order != Order::Wait && (!walking || s.t - self.looked < 2.0) {
            return self.order.clone();
        }
        self.looked = s.t;
        if s.t < self.away_until && s.how == How::Going && matches!(self.order, Order::Go { .. }) {
            return self.order.clone();
        }
        if let How::Stuck(why) = s.how
            && !was_guard
        {
            self.stuck += 1;
            self.learn_from(s, why);
        }
        // the same thing going wrong again and again: go somewhere else for a while
        if matches!(s.how, How::Stuck(_)) && !was_guard {
            self.again += 1;
        } else if s.how == How::Done && !was_guard {
            self.again = 0;
        }
        if self.again >= 5 {
            self.again = 0;
            self.say("it doesn't work here, try somewhere else");
            return self.elsewhere(s);
        }
        let mut order = self.plan(s);
        // a mine that begins in the middle of a lake ends without air
        if s.wet
            && s.deep < 4.0
            && matches!(order, Order::Mine { what: Find::Stone | Find::Coal | Find::Iron | Find::Gold | Find::Diamond | Find::Gravel, .. })
        {
            let (x, z) = self.land(s).unwrap_or_else(|| match self.elsewhere(s) {
                Order::Go { x, z } => (x, z),
                _ => (s.x + 100.0, s.z),
            });
            self.say("ashore first");
            self.ashore = Some((x, z));
            order = Order::Go { x, z };
        }
        // each order for itself looks fine, but nothing comes of them all together
        let loot = s.bag.list().iter().filter(|i| !matches!(i.0, crate::things::Item::Junk | crate::things::Item::Cobble)).map(|i| (i.0 as u32 + 1) * 1009 * i.1).fold(0u32, u32::wrapping_add);
        let rests = matches!(order, Order::Wait | Order::Hide | Order::Sleep | Order::Ambush | Order::Smelt { .. } | Order::Fight { .. });
        if s.far(self.rut.0, self.rut.1) > 14.0 || loot != self.rut.3 || rests {
            self.rut = (s.x, s.z, s.t, loot, 0);
        } else if order != self.order {
            self.rut.4 += 1;
            if s.t - self.rut.2 > 60.0 && self.rut.4 >= 8 && s.can.may(&Order::Go { x: 0.0, z: 0.0 }) {
                self.rut = (s.x, s.z, s.t, loot, 0);
                self.order = order;
                self.learn_from(s, Why::NoneSeen);
                self.away_until = s.t + 40.0;
                let go = self.elsewhere(s);
                self.say("round in circles here, go somewhere else");
                return go;
            }
        }
        if s.can.may(&order) { order } else { Order::Wait }
    }

    pub fn leg(&self) -> Option<(f64, f64)> {
        self.leg
    }

    pub(crate) fn say(&mut self, why: impl Into<String>) {
        self.why = why.into();
    }

    fn remember(&mut self, s: &Sight) {
        self.mem.learn(s.dim, &s.fresh);
        if self.last.as_ref().is_some_and(|l| l.dim != s.dim) {
            // what it was on its way to is in another world now
            self.leg = None;
            self.ashore = None;
        }
        if !s.dead {
            let square = (s.dim, (s.x / 64.0).floor() as i32, (s.z / 64.0).floor() as i32);
            if self.last.as_ref().is_none_or(|l| (l.x / 16.0).floor() != (s.x / 16.0).floor() || (l.z / 16.0).floor() != (s.z / 16.0).floor() || l.dim != s.dim) {
                self.mem.chunks += 1;
                for i in -1..=1 {
                    for j in -1..=1 {
                        let square = (square.0, square.1 + i, square.2 + j);
                        if self.mem.seen.insert(square) && self.team.is_some() {
                            self.mem.new_squares.push(square);
                        }
                    }
                }
            }
        }
        // one that is here has come, and the roof does its work
        if s.mobs.iter().any(|m| m.kind == Kind::Enderman && m.angry && s.far(m.x, m.z) < 6.0) {
            self.lurks = s.t;
        }
        if let Some(p) = s.portal {
            match s.dim {
                Dim::Overworld => self.mem.overworld_portal = Some(p),
                Dim::Nether => self.mem.nether_portal = Some(p),
                Dim::End => {}
            }
        }
        if let Some(c) = &s.chest {
            self.mem.stashed = c.clone();
        }
        if s.dim == Dim::Overworld {
            for m in s.mobs.iter().filter(|m| m.kind == Kind::Crossbow) {
                match self.mem.camps.iter_mut().find(|c| (c.0 - m.x).hypot(c.1 - m.z) < 24.0) {
                    Some(c) => c.2 = s.t,
                    None => self.mem.camps.push((m.x, m.z, s.t)),
                }
            }
            if self.mem.lost.as_ref().is_some_and(|l| l.dim == s.dim && self.mem.is_bad(l.dim, l.x, l.z, s.t)) {
                self.mem.lost = None;
            }
            let near = |item| s.things.iter().filter(|t| t.item == item).map(|t| (t.x, t.z)).min_by(|a, b| s.far(a.0, a.1).total_cmp(&s.far(b.0, b.1)));
            if let Some(b) = near(crate::things::Item::Bed) {
                self.mem.bed = Some(b);
            } else if self.mem.bed.is_some_and(|b| s.far(b.0, b.1) < 60.0) {
                self.mem.bed = None;
            }
            if self.order == Order::Place(crate::things::Item::Bed) && s.how == How::Done && self.settle {
                self.home_bed_stays = self.mem.bed;
            }
            if self.home_bed_stays.is_some_and(|b| s.far(b.0, b.1) < 60.0 && self.mem.bed.is_none_or(|m| m != b && !s.things.iter().any(|t| (t.x, t.z) == b))) {
                self.home_bed_stays = None;
            }
            if let Some(c) = near(crate::things::Item::Chest) {
                self.mem.stash = Some(c);
            }
        }
        if self.order == Order::SetSpawn && s.how == How::Done || self.order == Order::Sleep && s.how == How::Done {
            self.home_bed = self.mem.bed;
        }
        if let Some(ray) = s.eye
            && !self.mem.rays.contains(&ray)
        {
            self.mem.rays.push(ray);
        }
        // it just died: what it had on it lies there now, unless lava or the void took it
        if let Some(l) = &self.last
            && s.dead
            && !l.dead
        {
            self.mem.deaths += 1;
            self.ashore = None;
            self.leg = None;
            let mut bag = l.bag.clone();
            bag.size = 64;
            for t in l.worn.iter().chain([&l.shield]).flatten() {
                bag.add_tool(*t);
            }
            self.mem.graves.push((l.dim, l.x, l.z, s.t));
            // whatever killed it there twice will do so a third time
            let gone = l.in_lava || l.dim == Dim::End || self.mem.is_bad(l.dim, l.x, l.z, s.t);
            self.mem.lost = (!gone && !bag.is_empty()).then_some(Lost { dim: l.dim, x: l.x, z: l.z, deep: l.deep, at: s.t, bag, tries: 0 });
        }
    }
}
