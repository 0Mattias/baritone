//! How the world carries out an order, one quarter of a second at a time.

use super::lands::{Land, pace};
use super::{Cause, DT, Portal, Stash, VIEW, Work, World, chunk, mobs};
use crate::order::{Find, Gate, Order};
use crate::sight::{Dim, How, Kind, Thing, Why};
use crate::things::{At, Item, Tool, recipe};

/// Baritone waits 6 ticks after each block that takes time to break (`blockBreakSpeed`)
const BREAK_PAUSE: f64 = 0.3;
/// Blocks per second over nothing, one placed under its feet for each. A guess
const BRIDGING: f64 = 1.2;

/// A piece of a bridge, two blocks long
fn plank(x: f64, z: f64) -> (i32, i32) {
    ((x / 2.0).floor() as i32, (z / 2.0).floor() as i32)
}

impl World {
    pub(super) fn act(&mut self, order: &Order, w: &mut Work) -> How {
        use Order::*;
        if self.dead {
            return match order {
                Respawn if self.rules.can.may(order) => {
                    w.timer += DT;
                    if w.timer < 2.0 { How::Going } else { self.come_back() }
                }
                _ => How::Stuck(Why::Refused),
            };
        }
        if !self.rules.can.may(order) {
            return How::Stuck(Why::Refused);
        }
        // lava comes first: whoever tries to get out does, everybody else wades on for longer
        if let Some(left) = self.lava {
            let left = left - if matches!(order, GetOut) { DT } else { DT * 0.35 };
            self.lava = (left > 0.0).then_some(left);
            return How::Going;
        }
        if !matches!(order, Hide | Wait | Eat(_) | Wear(_) | Craft { .. } | Smelt { .. } | Drop { .. } | Put { .. } | Take { .. } | Place(_) | PickUp(_)) {
            self.shut_in = false;
        }
        // traced in the code: it can stand still for ever, without a pause and without a message
        let baritone = matches!(order, Mine { .. } | Go { .. } | Bridge { .. } | Surface | Down { .. } | Fetch { .. });
        if baritone && !w.hung && self.dice.within(self.rules.hangs / 1800.0, DT) {
            w.hung = true;
        }
        if w.hung {
            return How::Going;
        }
        let after = |w: &mut Work, seconds: f64| {
            w.timer += DT;
            w.timer >= seconds
        };
        match order {
            Wait => How::Done,
            Respawn => How::Stuck(Why::Refused),
            GetOut => {
                if self.burning > 0.0 && self.bag.has(Item::WaterBucket) && self.dim != Dim::Nether && after(w, 0.75) {
                    self.burning = 0.0;
                }
                if self.burning > 0.0 { How::Going } else { How::Done }
            }
            Go { x, z } | Bridge { x, z } => self.travel(*x, *z, 0.0, 2.0),
            Flee { x, z } => {
                self.travel(*x, *z, self.deep, 3.0)
            }
            Down { deep } => {
                let (x, z) = (self.x, self.z);
                self.travel(x, z, *deep, 1.0)
            }
            Surface => {
                let (x, z) = (self.x, self.z);
                self.travel(x, z, 0.0, 1.0)
            }
            Hide => {
                let land = self.here().land;
                if land == Land::Void || land == Land::Ocean {
                    return How::Stuck(Why::Refused);
                }
                let need = if self.dim == Dim::End || land == Land::LavaSea { 12 } else { 0 };
                if self.bag.blocks() < need {
                    return How::Stuck(Why::Lacks);
                }
                if self.shut_in {
                    How::Done
                } else if { w.timer = if self.spared > 0.0 || self.crowded() { (w.timer - DT).max(0.0) } else { w.timer + DT }; w.timer >= if self.deep > 4.0 { 1.5 } else { 3.5 } } {
                    self.use_blocks(need);
                    self.shut_in = true;
                    How::Done
                } else {
                    How::Going
                }
            }
            Fetch { x, z } => {
                let near = |p: &super::Pile, s: &World| p.dim == s.dim && s.far(p.x, p.z) < 6.0;
                match self.travel(*x, *z, self.piles.iter().find(|p| p.dim == self.dim && (p.x - x).hypot(p.z - z) < 4.0).map_or(0.0, |p| p.deep), 2.0) {
                    How::Done => {}
                    other => return other,
                }
                let Some(i) = self.piles.iter().position(|p| near(p, self)) else { return How::Stuck(Why::NoneSeen) };
                if !after(w, 2.0) {
                    return How::Going;
                }
                let mut pile = self.piles.swap_remove(i);
                while let Some(t) = pile.bag.tools.pop() {
                    if !self.bag.add_tool(t) {
                        pile.bag.tools.push(t);
                        break;
                    }
                }
                for (item, n) in pile.bag.list().into_iter().filter(|x| x.0.lasts().is_none()) {
                    pile.bag.take(item, self.bag.add(item, n));
                }
                if !pile.bag.is_empty() {
                    self.piles.push(pile);
                    return How::Stuck(Why::Full);
                }
                How::Done
            }
            Mine { what, n } => self.mine(*what, *n, w),
            Hunt { wool } => self.hunt(*wool, w),
            Fight { id } => self.fight(*id),
            Ambush => {
                if matches!(self.here().land, Land::LavaSea | Land::Void | Land::Ocean) {
                    return How::Stuck(Why::Refused);
                }
                if !self.roofed {
                    if self.bag.blocks() < 9 {
                        return How::Stuck(Why::Lacks);
                    }
                    if after(w, 8.0) {
                        self.use_blocks(9);
                        self.roofed = true;
                    }
                    return How::Going;
                }
                // one at a time gets looked at
                let (x, z) = (self.x, self.z);
                let far = |b: &super::Beast| (b.x - x).hypot(b.z - z);
                if !self.beasts.iter().any(|b| b.kind == Kind::Enderman && b.angry)
                    && let Some(b) = self.beasts.iter_mut().filter(|b| b.kind == Kind::Enderman).min_by(|a, b| far(a).total_cmp(&far(b)))
                {
                    b.angry = true;
                }
                match self.beasts.iter().filter(|b| b.angry && far(b) < 2.8).map(|b| b.id).next() {
                    Some(id) => self.fight(id),
                    None => How::Going,
                };
                How::Going
            }
            Place(item) => {
                if !self.bag.has(*item) {
                    return How::Stuck(Why::Lacks);
                }
                if matches!(self.here().land, Land::Ocean | Land::Void | Land::LavaSea) && self.deep < 4.0 {
                    return How::Stuck(Why::Refused);
                }
                if !after(w, 1.5) {
                    return How::Going;
                }
                self.bag.take(*item, 1);
                let (dim, x, z) = (self.dim, self.x, self.z);
                let deep = self.deep;
                self.things.push((dim, Thing { item: *item, by: self.id, x, z, deep }));
                if *item == Item::Chest {
                    self.stashes.push(Stash { dim, x, z, bag: crate::things::Bag::of_size(27) });
                }
                How::Done
            }
            PickUp(item) => {
                let Some((x, z, deep)) = self.thing(*item, 48.0) else { return How::Stuck(Why::NoneSeen) };
                if *item == Item::Chest {
                    return How::Stuck(Why::Refused);
                }
                match self.travel(x, z, deep, 3.0) {
                    How::Done => {}
                    other => return other,
                }
                if !after(w, 1.5) {
                    return How::Going;
                }
                if self.bag.fits(*item) == 0 {
                    return How::Stuck(Why::Full);
                }
                let dim = self.dim;
                let i = self.things.iter().position(|t| t.0 == dim && t.1.item == *item && self.may_use(&t.1) && t.1.x == x && t.1.z == z).unwrap();
                self.things.swap_remove(i);
                self.bag.add(*item, 1);
                if *item == Item::Bed && self.spawn == Some((x, z)) {
                    self.spawn = None;
                }
                How::Done
            }
            Craft { item, n } => self.craft(*item, *n, w),
            Smelt { item, n } => self.smelt(*item, *n, w),
            Eat(item) => {
                let Some((points, full)) = item.food() else { return How::Stuck(Why::Refused) };
                if !self.bag.has(*item) {
                    return How::Stuck(Why::Lacks);
                }
                if self.food >= 20.0 {
                    return How::Stuck(Why::Refused);
                }
                if !after(w, 1.6) {
                    return How::Going;
                }
                self.spend(*item, 1);
                if *item == Item::RottenFlesh {
                    self.tired += 3.0;
                }
                self.food = (self.food + points).min(20.0);
                self.full = (self.full + full).min(self.food);
                How::Done
            }
            Wear(item) => {
                if !self.bag.has(*item) {
                    return How::Stuck(Why::Lacks);
                }
                if !after(w, 0.5) {
                    return How::Going;
                }
                let tool = self.bag.take_tool(*item).unwrap();
                let place = match item.armour() {
                    Some((_, i)) => &mut self.worn[i],
                    None => &mut self.shield,
                };
                if let Some(old) = place.replace(tool) {
                    self.bag.add_tool(old);
                }
                How::Done
            }
            Drop { item, n } => {
                if after(w, 0.5) {
                    self.spend(*item, *n);
                    return How::Done;
                }
                How::Going
            }
            Sleep | SetSpawn => {
                let Some((x, z, deep)) = self.thing(Item::Bed, 48.0) else { return How::Stuck(Why::NoneSeen) };
                match self.travel(x, z, deep, 2.5) {
                    How::Done => {}
                    other => return other,
                }
                if self.dim != Dim::Overworld {
                    self.hurt(60.0, Cause::BedBlewUp, false);
                    return How::Done;
                }
                if *order == SetSpawn {
                    if !after(w, 0.5) {
                        return How::Going;
                    }
                    self.spawn = Some((x, z));
                    return How::Done;
                }
                if self.asleep && self.day < 627.0 {
                    self.asleep = false;
                    return How::Done;
                }
                if !(627.0..1173.0).contains(&self.day) || self.beasts.iter().any(|b| b.angry && self.far(b.x, b.z) < 10.0) {
                    return How::Stuck(Why::Refused);
                }
                self.spawn = Some((x, z));
                if !after(w, 5.0) {
                    return How::Going;
                }
                if self.others_up {
                    self.asleep = true;
                    return How::Going;
                }
                self.day = 0.0;
                self.morning = true;
                self.beasts.retain(|b| !matches!(b.kind, Kind::Zombie | Kind::Skeleton));
                How::Done
            }
            Put { goods } | Take { goods } => {
                let dim = self.dim;
                let (x, z) = (self.x, self.z);
                let far = |s: &Stash| (s.x - x).hypot(s.z - z);
                let Some(i) = (0..self.stashes.len()).filter(|&i| self.stashes[i].dim == dim).min_by(|&a, &b| far(&self.stashes[a]).total_cmp(&far(&self.stashes[b])))
                else {
                    return How::Stuck(Why::NoneSeen);
                };
                let (sx, sz) = (self.stashes[i].x, self.stashes[i].z);
                if self.far(sx, sz) > 4.0 {
                    if self.far(sx, sz) > 100.0 {
                        return How::Stuck(Why::NoneSeen);
                    }
                    return match self.travel(sx, sz, 0.0, 3.0) {
                        How::Done => How::Going,
                        other => other,
                    };
                }
                // opening, and a click or two for each kind of thing
                if !after(w, 1.0 + 0.4 * goods.len() as f64) {
                    return How::Going;
                }
                let putting = matches!(order, Put { .. });
                let mut all = true;
                for &(item, n) in goods {
                    let (from, to) = if putting { (&mut self.bag, &mut self.stashes[i].bag) } else { (&mut self.stashes[i].bag, &mut self.bag) };
                    let n = n.min(from.count(item)).min(to.fits(item));
                    if item.lasts().is_some() {
                        for _ in 0..n {
                            let tool: Tool = from.take_tool(item).unwrap();
                            to.add_tool(tool);
                        }
                    } else {
                        from.take(item, n);
                        to.add(item, n);
                    }
                    all &= to.fits(item) > 0;
                }
                if all { How::Done } else { How::Stuck(Why::Full) }
            }
            FillBucket => {
                if !self.bag.has(Item::Bucket) {
                    return How::Stuck(Why::Lacks);
                }
                let Some((x, z)) = self.nearest(|c| c.water) else { return How::Stuck(Why::NoneSeen) };
                match self.travel(x, z, 0.0, 5.0) {
                    How::Done => {}
                    other => return other,
                }
                if !after(w, 1.0) {
                    return How::Going;
                }
                self.spend(Item::Bucket, 1);
                self.gain(Item::WaterBucket, 1);
                How::Done
            }
            Pour { n } => {
                if !self.bag.has(Item::WaterBucket) {
                    return How::Stuck(Why::Lacks);
                }
                let Some((x, z)) = self.nearest(|c| c.lava > 0) else { return How::Stuck(Why::NoneSeen) };
                match self.travel(x, z, 0.0, 5.0) {
                    How::Done => {}
                    other => return other,
                }
                w.timer += DT;
                if w.timer < 4.0 {
                    return How::Going;
                }
                // pour, wait until it has run, scoop it up again. a few blocks each time
                w.timer = 0.0;
                if self.dice.chance(0.004 * self.rules.clumsy) {
                    self.into_lava();
                }
                let (dim, cx, cz) = (self.dim, chunk(x), chunk(z));
                let cell = self.map.cell(dim, cx, cz);
                let made = cell.lava.min(4);
                cell.lava -= made;
                self.poured += made;
                self.poured_at = (x, z);
                let empty = self.map.cell(dim, cx, cz).lava == 0;
                if empty {
                    self.tell(cx, cz, true);
                }
                if self.poured >= *n || empty { How::Done } else { How::Going }
            }
            BuildPortal => {
                if self.bag.count(Item::Obsidian) < 10 {
                    return How::Stuck(Why::Lacks);
                }
                if matches!(self.here().land, Land::Ocean | Land::LavaSea | Land::Void) || self.deep > 4.0 {
                    return How::Stuck(Why::Refused);
                }
                if !after(w, 20.0) {
                    return How::Going;
                }
                self.spend(Item::Obsidian, 10);
                let (dim, x, z) = (self.dim, self.x, self.z);
                self.portals.push(Portal { dim, x, z, lit: false });
                How::Done
            }
            LightPortal => {
                if !self.bag.has(Item::FlintSteel) {
                    return How::Stuck(Why::Lacks);
                }
                let dim = self.dim;
                let Some(i) = (0..self.portals.len()).find(|&i| self.portals[i].dim == dim && !self.portals[i].lit && self.far(self.portals[i].x, self.portals[i].z) < 128.0)
                else {
                    return How::Stuck(Why::NoneSeen);
                };
                match self.travel(self.portals[i].x, self.portals[i].z, 0.0, 2.0) {
                    How::Done => {}
                    other => return other,
                }
                if !after(w, 1.0) {
                    return How::Going;
                }
                self.wear(Item::FlintSteel, 1);
                self.portals[i].lit = true;
                How::Done
            }
            Enter(gate) => self.enter(*gate, w),
            ThrowEye => {
                if !self.bag.has(Item::Eye) || self.dim != Dim::Overworld {
                    return How::Stuck(Why::Lacks);
                }
                if self.deep > 4.0 {
                    return How::Stuck(Why::Refused);
                }
                if !after(w, 4.0) {
                    return How::Going;
                }
                if self.dice.chance(0.2) {
                    self.spend(Item::Eye, 1);
                }
                let (x, z) = (self.x, self.z);
                let to = |s: &(i32, i32)| (s.0 as f64 * 16.0 + 8.0 - x, s.1 as f64 * 16.0 + 8.0 - z);
                let (dx, dz) = self.map.strongholds.iter().map(to).min_by(|a, b| a.0.hypot(a.1).total_cmp(&b.0.hypot(b.1))).unwrap();
                self.eye = Some((x, z, dz.atan2(dx) + self.dice.between(-0.004, 0.004)));
                How::Done
            }
            FillFrames => self.fill_frames(w),
            FightDragon => self.fight_dragon(w),
            Jump => {
                if self.dim != Dim::End {
                    return How::Stuck(Why::Refused);
                }
                let Some((x, z)) = self.nearest(|c| c.land == Land::Void) else { return How::Stuck(Why::NoneSeen) };
                match self.travel(x, z, 0.0, 8.0) {
                    How::Going => How::Going,
                    _ => {
                        self.raw(1000.0, Cause::Void);
                        How::Going
                    }
                }
            }
            TakeElytra => {
                let Some((x, z)) = self.nearest(|c| c.ship) else { return How::Stuck(Why::NoneSeen) };
                match self.travel(x, z, 0.0, 3.0) {
                    How::Done => {}
                    other => return other,
                }
                let (dim, cx, cz) = (self.dim, chunk(x), chunk(z));
                if self.climbs != Some((cx, cz)) {
                    // shulkers wait on the way up
                    self.climbs = Some((cx, cz));
                    self.climbed = 0.0;
                    for _ in 0..self.dice.whole(5, 9) {
                        let far = self.dice.between(6.0, 24.0);
                        self.appear(Kind::Shulker, far, true);
                    }
                }
                if self.climbed < 60.0 / self.rules.quick {
                    if self.bag.blocks() == 0 {
                        return How::Stuck(Why::Lacks);
                    }
                    self.climbed += DT;
                    self.moving = true;
                    let n = self.dice.chance(40.0 * DT / 60.0) as u32;
                    self.use_blocks(n);
                    return How::Going;
                }
                w.timer += DT;
                if w.timer < 1.5 {
                    return How::Going;
                }
                if self.bag.free() == 0 {
                    return How::Stuck(Why::Full);
                }
                self.map.cell(dim, cx, cz).ship = false;
                self.gain(Item::Elytra, 1);
                How::Done
            }
        }
    }

    fn come_back(&mut self) -> How {
        // the bed has to be there still
        let bed = self.spawn.filter(|s| self.things.iter().any(|t| t.0 == Dim::Overworld && t.1.item == Item::Bed && (t.1.x, t.1.z) == *s));
        self.spawn = bed;
        (self.x, self.z) = bed.unwrap_or(self.start);
        self.dim = Dim::Overworld;
        self.deep = 0.0;
        self.dead = false;
        self.hp = 20.0;
        self.food = 20.0;
        self.full = 5.0;
        self.beasts.clear();
        How::Done
    }

    /// The nearest chunk in view that has something, and where in it
    pub(super) fn nearest(&mut self, has: impl Fn(&super::Cell) -> bool) -> Option<(f64, f64)> {
        let (dim, cx, cz) = (self.dim, chunk(self.x), chunk(self.z));
        if has(self.map.cell(dim, cx, cz)) {
            return Some((self.x, self.z));
        }
        let (x, z) = (self.x, self.z);
        let mut best: Option<(f64, f64, f64)> = None;
        for r in 1..=VIEW {
            if best.is_some_and(|b| b.0 < (r - 1) as f64 * 16.0) {
                break;
            }
            for i in cx - r..=cx + r {
                for j in cz - r..=cz + r {
                    if (i - cx).abs().max((j - cz).abs()) == r && has(self.map.cell(dim, i, j)) {
                        // the edge of it that is nearest, and a bit in
                        let (px, pz) = (x.clamp(i as f64 * 16.0 + 4.0, i as f64 * 16.0 + 12.0), z.clamp(j as f64 * 16.0 + 4.0, j as f64 * 16.0 + 12.0));
                        let far = (px - x).hypot(pz - z);
                        if best.is_none_or(|b| far < b.0) {
                            best = Some((far, px, pz));
                        }
                    }
                }
            }
        }
        best.map(|b| (b.1, b.2))
    }

    pub(super) fn thing(&self, item: Item, within: f64) -> Option<(f64, f64, f64)> {
        let far = |t: &(f64, f64, f64)| self.far(t.0, t.1) + 1.5 * (t.2 - self.deep).abs();
        self.things
            .iter()
            .filter(|t| t.0 == self.dim && t.1.item == item && self.may_use(&t.1))
            .map(|t| (t.1.x, t.1.z, t.1.deep))
            .min_by(|a, b| far(a).total_cmp(&far(b)))
            .filter(|t| self.far(t.0, t.1) < within)
    }

    pub(super) fn use_blocks(&mut self, mut n: u32) {
        for item in [Item::Netherrack, Item::Cobble, Item::EndStone] {
            n -= self.spend(item, n);
        }
    }

    /// Seconds for one block of stone, with what is in the bag
    pub(super) fn dig_time(&self, hard: f64, needs_pick: bool) -> f64 {
        let deep = if self.dim == Dim::Overworld && self.deep > 64.0 && needs_pick { if hard > 2.0 { 1.5 } else { 2.0 } } else { 1.0 };
        let hard = hard * deep;
        let time = match self.bag.best_pick() {
            Some(t) if needs_pick => hard * 1.5 / [1.0, 2.0, 4.0, 6.0, 8.0][t.item.pick() as usize],
            _ if needs_pick => hard * 5.0,
            _ => hard * 1.5,
        };
        (if time <= 0.05 { 0.05 } else { time + BREAK_PAUSE }) / self.rules.quick
    }

    /// Breaks blocks of stone on the way
    pub(super) fn dig_through(&mut self, blocks: f64) {
        let whole = blocks as u32 + self.dice.chance(blocks.fract()) as u32;
        for _ in 0..whole {
            let Some(pick) = self.bag.best_pick() else { continue };
            self.wear(pick.item, 1);
            self.tired += 0.005;
            if self.dice.chance(0.75) {
                let what = match self.dim {
                    Dim::Nether => Item::Netherrack,
                    Dim::End => Item::EndStone,
                    _ if self.dice.chance(0.25) => Item::Junk,
                    _ => Item::Cobble,
                };
                self.gain(what, 1);
            }
        }
    }

    /// One step of the way to a place. `deep` is how far under the ground it is
    pub(super) fn travel(&mut self, x: f64, z: f64, deep: f64, near: f64) -> How {
        let far = self.far(x, z);
        let under = self.deep > 4.0;
        // out of a mine first if the way goes over land, down only once it is there
        let want = if deep > 4.0 && far < 24.0 { deep } else if deep > 4.0 && under { self.deep } else { 0.0 };
        if (self.deep - want).abs() > 1.0 {
            self.moving = true;
            let down = want > self.deep;
            let hard = if self.dim == Dim::Nether { 0.4 } else { 1.5 };
            // a stair takes one and a half blocks a level
            // but up it goes the way that it came, for the most part
            let blocks = if down { 1.5 } else { 0.3 };
            let level = blocks * self.dig_time(hard, true) + 0.25 / self.rules.quick;
            let step = (DT / level).min((self.deep - want).abs());
            self.deep += if down { step } else { -step };
            self.dig_through(blocks * step);
            self.tired += 0.05 * step;
            self.walked += step;
            self.stumble(step, Land::Plains);
            return How::Going;
        }
        if far <= near {
            return if (self.deep - deep).abs() <= 1.0 || deep <= 4.0 && self.deep <= 4.0 { How::Done } else { How::Going };
        }
        let cell = self.here();
        let (land, cave) = (cell.land, cell.cave);
        if land != Land::Void {
            self.trail.clear();
        }
        self.moving = true;
        let run = self.food > 6.0;
        let mut speed = if under {
            let dig = 1.0 / (2.0 * self.dig_time(1.5, true) + 0.25);
            if cave { (dig + 3.0) / 2.0 } else { dig }
        } else if self.dim == Dim::End && land == Land::Void && self.bridge.contains(&plank(self.x, self.z)) {
            4.3
        } else if self.dim == Dim::End && land == Land::Void {
            if self.bag.blocks() == 0 {
                // its own bridge is still there, and it can walk back over that
                let Some(&(bx, bz)) = self.trail.last() else { return How::Stuck(Why::Lacks) };
                let (far, step) = (self.far(bx, bz), 4.3 * self.rules.quick * DT);
                if far <= step {
                    (self.x, self.z) = (bx, bz);
                    self.trail.pop();
                } else {
                    self.x += (bx - self.x) / far * step;
                    self.z += (bz - self.z) / far * step;
                }
                self.walked += step;
                self.stumble(step, land);
                return How::Going;
            }
            if self.trail.last().is_none_or(|t| self.far(t.0, t.1) > 4.0) {
                self.trail.push((self.x, self.z));
            }
            BRIDGING
        } else {
            pace(land) * if run { 1.0 } else { 0.72 }
        };
        speed *= self.rules.quick;
        let step = (speed * DT).min(far);
        let before = plank(self.x, self.z);
        let stands = land == Land::Void && self.bridge.contains(&before);
        self.x += (x - self.x) / far * step;
        self.z += (z - self.z) / far * step;
        if land == Land::Void && plank(self.x, self.z) != before {
            self.bridge.insert(before);
        }
        self.walked += step;
        if under {
            self.dig_through(if cave { step } else { 2.0 * step });
            self.tired += 0.02 * step;
        } else if stands {
            self.tired += 0.1 * step;
        } else if land == Land::Void || land == Land::LavaSea {
            // over nothing, or over lava
            let n = step * if land == Land::Void { 1.0 } else { 0.3 };
            let n = n as u32 + self.dice.chance(n.fract()) as u32;
            self.use_blocks(n);
        } else {
            self.tired += if land == Land::Ocean { 0.01 } else if run { 0.13 } else { 0.01 } * step;
        }
        self.stumble(step, land);
        How::Going
    }

    fn mine(&mut self, what: Find, n: u32, w: &mut Work) -> How {
        // block, what falls, hardness, pickaxe that it takes, how deep it is
        let (item, hard, pick, deep) = match what {
            Find::Logs => (Item::Log, 2.0, 0, 0.0),
            Find::Stone => (Item::Cobble, 1.5, 1, self.deep.max(3.0)),
            Find::Coal => (Item::Coal, 3.0, 1, 14.0),
            Find::Iron => (Item::RawIron, 3.0, 2, 46.0),
            Find::Gold => (Item::RawGold, 3.0, 3, 80.0),
            Find::Diamond => (Item::Diamond, 3.0, 3, 116.0),
            Find::Gravel => (Item::Flint, 0.6, 0, 0.0),
            Find::Obsidian => (Item::Obsidian, 50.0, 4, 0.0),
            Find::Hay => (Item::Hay, 0.5, 0, 0.0),
            Find::Bed => (Item::Bed, 0.2, 0, 0.0),
            Find::Netherrack => (Item::Netherrack, 0.4, 1, 0.0),
            Find::EndStone => (Item::EndStone, 3.0, 1, 0.0),
        };
        if self.bag.count(item) >= n {
            return How::Done;
        }
        if self.bag.fits(item) == 0 {
            return How::Stuck(Why::Full);
        }
        let have = self.bag.best_pick().map_or(0, |t| t.item.pick());
        if have < pick {
            return How::Stuck(Why::Lacks);
        }
        let ground = match (what, self.dim) {
            (Find::Netherrack, d) => d == Dim::Nether && self.here().land != Land::LavaSea,
            (Find::EndStone, d) => d == Dim::End && self.here().land == Land::EndIsland,
            (Find::Stone, d) => d == Dim::Overworld && self.here().land != Land::Ocean,
            (Find::Obsidian, _) => self.poured > 0,
            _ => false,
        };
        let ore = matches!(what, Find::Coal | Find::Iron | Find::Gold | Find::Diamond) && self.dim == Dim::Overworld;
        if ground {
            if what == Find::Obsidian {
                match self.travel(self.poured_at.0, self.poured_at.1, 0.0, 6.0) {
                    How::Done => {}
                    other => return other,
                }
            } else if what == Find::Stone && self.deep < 2.0 {
                self.deep += DT;
                return How::Going;
            }
        } else if matches!(what, Find::Netherrack | Find::EndStone | Find::Stone | Find::Obsidian) {
            return How::Stuck(Why::NoneSeen);
        } else if ore && self.rules.hidden_ores {
            return self.branch(what, item, deep);
        } else {
            if w.to.is_none() {
                match self.nearest(|c| World::find_in(&mut c.clone(), what).is_some_and(|n| *n > 0)) {
                    Some(to) => w.to = Some(to),
                    None => return How::Stuck(Why::NoneSeen),
                }
            }
            let to = w.to.unwrap();
            match self.travel(to.0, to.1, deep, 2.0) {
                How::Done => {}
                other => return other,
            }
        }
        // at it
        let axe = what == Find::Logs && self.bag.has(Item::StoneAxe);
        let mut time = match what {
            Find::Logs => 3.0 / if axe { 4.0 } else { 1.0 } + BREAK_PAUSE + 0.4,
            Find::Obsidian => 9.4 + 1.0,
            _ => self.dig_time(hard, pick > 0),
        };
        // ores come in veins, and there is some way between two of them
        time += match what {
            Find::Coal => 0.3,
            Find::Iron => 4.0,
            Find::Gold => 6.0,
            Find::Diamond => 7.0,
            Find::Bed => 2.0,
            _ => 0.0,
        } / self.rules.quick;
        w.timer += DT;
        if w.timer < time {
            return How::Going;
        }
        w.timer -= time;
        self.tired += 0.005;
        if axe {
            self.wear(Item::StoneAxe, 1);
        } else if pick > 0 {
            let tool = self.bag.best_pick().unwrap().item;
            self.wear(tool, 1);
        }
        if self.deep > 106.0 {
            self.stumble(3.0, Land::Plains);
        }
        let drops = match what {
            Find::Gravel => self.dice.chance(0.1) as u32,
            Find::Obsidian => self.dice.chance(0.75) as u32, // some fall into the lava under them
            _ => 1,
        };
        if drops > 0 {
            self.gain(item, drops);
        }
        if what == Find::Obsidian {
            self.poured -= 1;
            if self.dice.chance(0.004 * self.rules.clumsy) {
                self.into_lava();
            }
        } else if !ground {
            let (dim, cx, cz) = (self.dim, chunk(self.x), chunk(self.z));
            let left = World::find_in(self.map.cell(dim, cx, cz), what).unwrap();
            *left = left.saturating_sub(1);
            if *left == 0 {
                w.to = None;
                self.tell(cx, cz, true);
            }
        }
        if self.bag.count(item) >= n { How::Done } else { How::Going }
    }

    /// Tunnels on and on where the ore should be, for servers that don't say where it is
    fn branch(&mut self, what: Find, item: Item, deep: f64) -> How {
        if self.here().land == Land::Ocean {
            return How::Stuck(Why::NoneSeen);
        }
        let before = self.walked;
        let (x, z) = (self.x, self.z);
        // straight on along one side of the compass, away from the start
        let to = if x.abs() > z.abs() { (x + 40.0 * x.signum(), z) } else { (x, z + 40.0 * z.signum()) };
        if (self.deep - deep).abs() > 1.0 {
            return self.travel(x, z, deep, 1.0);
        }
        self.travel(to.0, to.1, deep, 1.0);
        let (dim, cx, cz) = (self.dim, chunk(self.x), chunk(self.z));
        let layers = match what {
            Find::Diamond => 16.0,
            Find::Gold => 60.0,
            _ => 90.0,
        };
        // a tunnel shows about ten new blocks for each step
        let left = World::find_in(self.map.cell(dim, cx, cz), what).map_or(0, |n| *n);
        let vein = if what == Find::Diamond { 2 } else { 4 }.min(left);
        if vein > 0 && self.dice.chance((self.walked - before) * 10.0 * left as f64 / (256.0 * layers) / vein as f64) {
            self.gain(item, vein);
            *World::find_in(self.map.cell(dim, cx, cz), what).unwrap() -= vein;
        }
        How::Going
    }

    fn hunt(&mut self, wool: bool, w: &mut Work) -> How {
        if self.dim != Dim::Overworld {
            return How::Stuck(Why::NoneSeen);
        }
        let Some((x, z)) = self.nearest(|c| c.sheep > 0 || !wool && c.animals > 0) else { return How::Stuck(Why::NoneSeen) };
        if self.bag.fits(Item::RawMeat) == 0 {
            return How::Stuck(Why::Full);
        }
        match self.travel(x, z, 0.0, 6.0) {
            How::Done => {}
            other => return other,
        }
        // it runs, and needs a few hits
        let hits = (9.0 / self.bag.best_sword().and_then(|t| t.item.sword()).unwrap_or(1.0)).ceil();
        w.timer += DT;
        if w.timer < 4.0 + 0.7 * hits {
            self.moving = true;
            return How::Going;
        }
        w.timer = 0.0;
        self.tired += 0.1 * hits + 1.0;
        if let Some(t) = self.bag.best_sword() {
            self.wear(t.item, hits as u32);
        }
        let (dim, cx, cz) = (self.dim, chunk(x), chunk(z));
        let cell = self.map.cell(dim, cx, cz);
        let sheep = cell.sheep > 0 && (wool || cell.animals == 0);
        if sheep { cell.sheep -= 1 } else { cell.animals -= 1 }
        let gone = cell.sheep == 0 || cell.animals == 0;
        let meat = self.dice.whole(1, if sheep { 2 } else { 3 }) as u32;
        self.gain(Item::RawMeat, meat);
        if sheep {
            // nearly all of them are white, and a bed needs three of one colour
            let n = self.dice.chance(0.85) as u32;
            self.gain(Item::Wool, n);
        } else if self.dice.chance(0.25) {
            let n = self.dice.whole(0, 2) as u32;
            self.gain(Item::Feather, n);
        }
        if gone {
            self.tell(cx, cz, true);
        }
        How::Done
    }

    pub(super) fn fight(&mut self, id: u32) -> How {
        let Some(i) = self.beasts.iter().position(|b| b.id == id) else { return How::Done };
        let b = self.beasts[i];
        let body = mobs::body(b.kind);
        let far = self.far(b.x, b.z);
        let bow = far > 5.0 && !self.melee && self.bag.has(Item::Bow) && self.bag.has(Item::Arrow);
        if bow {
            if self.swing <= 0.0 {
                self.swing = 1.2;
                self.wear(Item::Bow, 1);
                self.spend(Item::Arrow, 1);
                if self.dice.chance(0.55 * self.rules.fencing) {
                    self.hit(i, 8.0, None);
                }
            }
            return How::Going;
        }
        if far > 2.8 {
            // it doesn't run into lava after anything, and can't get up to a ghast
            let speed = match b.kind {
                Kind::Ghast => 0.0,
                Kind::Shulker => 2.0,
                _ if self.here().land == Land::Void => 0.0,
                _ if self.food > 6.0 => 5.0,
                _ => 3.6,
            } * self.rules.quick;
            let step = (speed * DT).min(far - 2.0);
            self.x += (b.x - self.x) / far * step;
            self.z += (b.z - self.z) / far * step;
            self.tired += 0.1 * step;
            self.moving = step > 0.0;
            // hits its ball back
            if b.kind == Kind::Ghast && self.dice.within(0.06 * self.rules.fencing, DT) {
                self.hit(i, 100.0, None);
            }
            return How::Going;
        }
        if self.swing <= 0.0 {
            self.swing = 0.65;
            self.tired += 0.1;
            let back = self.dice.chance(0.9); // far enough for its fuse to go out
            let sword = self.bag.best_sword().map(|t| t.item);
            let lands = match b.kind {
                Kind::Blaze => 0.6,
                _ => 0.85,
            } * self.rules.fencing;
            if self.dice.chance(lands) {
                self.hit(i, sword.and_then(|s| s.sword()).unwrap_or(1.0), sword);
                if b.kind == Kind::Enderman && self.dice.chance(0.12) {
                    // gone, and not always back
                    self.beasts.retain(|b| b.id != id);
                    return How::Going;
                }
                if let Some(b) = self.beasts.iter_mut().find(|b| b.id == id) {
                    b.angry = true;
                    // hits push them back, and a creeper has to begin again
                    if body.speed > 0.0 && b.kind != Kind::Hoglin {
                        b.wait = if b.kind != Kind::Creeper { b.wait.max(0.35) } else if back { body.every } else { b.wait };
                    }
                }
            }
        }
        How::Going
    }

    fn hit(&mut self, i: usize, points: f64, with: Option<Item>) {
        self.beasts[i].hp -= points;
        self.beasts[i].angry = true;
        if let Some(sword) = with {
            self.wear(sword, 1);
        }
        if self.beasts[i].hp <= 0.0 {
            let b = self.beasts.swap_remove(i);
            self.kills += 1;
            for (item, n) in mobs::drops(b.kind, &mut self.dice) {
                // over lava or nothing, what it drops is mostly gone
                let land = self.here().land;
                if !matches!(land, Land::LavaSea | Land::Void) || self.dice.chance(0.3) {
                    self.gain(item, n);
                }
            }
        }
    }

    fn craft(&mut self, item: Item, n: u32, w: &mut Work) -> How {
        let Some(r) = recipe(item) else { return How::Stuck(Why::Refused) };
        if r.at == At::Furnace {
            return How::Stuck(Why::Refused);
        }
        if r.at == At::Table {
            let Some((x, z, deep)) = self.thing(Item::Table, 48.0) else { return How::Stuck(Why::NoneSeen) };
            if self.far(x, z) > 4.0 || (self.deep - deep).abs() > 4.0 {
                self.shut_in = false;
                return match self.travel(x, z, deep, 3.0) {
                    How::Done => How::Going,
                    other => other,
                };
            }
        }
        let times = n.div_ceil(r.gives);
        if r.from.iter().any(|&(i, k)| self.bag.count(i) < k * times) {
            return How::Stuck(Why::Lacks);
        }
        w.timer += DT;
        if w.timer < 0.75 + 0.05 * times as f64 {
            return How::Going;
        }
        for &(i, k) in r.from {
            self.spend(i, k * times);
        }
        let got = self.gain(item, times * r.gives);
        if got < times * r.gives { How::Stuck(Why::Full) } else { How::Done }
    }

    fn smelt(&mut self, item: Item, n: u32, w: &mut Work) -> How {
        let Some(r) = recipe(item).filter(|r| r.at == At::Furnace) else { return How::Stuck(Why::Refused) };
        let Some((x, z, deep)) = self.thing(Item::Furnace, 48.0) else { return How::Stuck(Why::NoneSeen) };
        if self.far(x, z) > 4.0 || (self.deep - deep).abs() > 4.0 {
            self.shut_in = false;
            return match self.travel(x, z, deep, 3.0) {
                How::Done => How::Going,
                other => other,
            };
        }
        let from = r.from[0].0;
        let left = n.saturating_sub(w.n).min(self.bag.count(from));
        if left == 0 {
            return if w.n > 0 { How::Done } else { How::Stuck(Why::Lacks) };
        }
        let dim = self.dim;
        let ovens = self.things.iter().filter(|t| t.0 == dim && t.1.item == Item::Furnace && t.1.by == self.id && self.far(t.1.x, t.1.z) < 8.0 && (t.1.deep - self.deep).abs() < 8.0).count() as u32;
        w.timer += DT;
        if w.timer < 10.0 {
            return How::Going;
        }
        w.timer = 0.0;
        // everything in the furnaces gets done together. a piece of coal does 8, a plank or a log 1.5
        let batch = left.min(ovens);
        for _ in 0..batch {
            let (fuel, does) = match () {
                _ if self.bag.has(Item::Coal) => (Item::Coal, 8.0),
                _ if self.bag.has(Item::Planks) => (Item::Planks, 1.5),
                _ if self.bag.has(Item::Log) => (Item::Log, 1.5),
                _ => return How::Stuck(Why::Lacks),
            };
            if self.dice.chance(1.0 / does) {
                self.spend(fuel, 1);
            }
            self.spend(from, 1);
            self.gain(item, 1);
            w.n += 1;
        }
        if w.n >= n { How::Done } else { How::Going }
    }

    fn enter(&mut self, gate: Gate, w: &mut Work) -> How {
        match gate {
            Gate::Nether => {
                let dim = self.dim;
                let near = self.portals.iter().filter(|p| p.dim == dim && p.lit).map(|p| (p.x, p.z)).min_by(|a, b| self.far(a.0, a.1).total_cmp(&self.far(b.0, b.1)));
                let Some((x, z)) = near.filter(|p| self.far(p.0, p.1) < 128.0) else { return How::Stuck(Why::NoneSeen) };
                match self.travel(x, z, 0.0, 1.5) {
                    How::Done => {}
                    other => return other,
                }
                w.timer += DT;
                if w.timer < 4.5 {
                    return How::Going;
                }
                let (to, k, reach) = if dim == Dim::Overworld { (Dim::Nether, 0.125, 16.0) } else { (Dim::Overworld, 8.0, 128.0) };
                let (tx, tz) = (x * k, z * k);
                let known = self.portals.iter().filter(|p| p.dim == to).map(|p| (p.x, p.z)).find(|p| (p.0 - tx).hypot(p.1 - tz) < reach);
                let (tx, tz) = known.unwrap_or_else(|| {
                    self.portals.push(Portal { dim: to, x: tx, z: tz, lit: true });
                    (tx, tz)
                });
                self.arrive(to, tx, tz)
            }
            Gate::End => {
                let Some((x, z)) = self.nearest(|c| c.frames == Some(0)) else { return How::Stuck(Why::NoneSeen) };
                match self.travel(x, z, 32.0, 2.0) {
                    How::Done => {}
                    other => return other,
                }
                self.arrive(Dim::End, 100.0, 0.0)
            }
            Gate::Gateway => {
                let Some((x, z)) = self.gateway.filter(|_| self.dim == Dim::End) else { return How::Stuck(Why::NoneSeen) };
                if !self.bag.has(Item::Pearl) {
                    return How::Stuck(Why::Lacks);
                }
                match self.travel(x, z, 0.0, 3.0) {
                    How::Done => {}
                    other => return other,
                }
                w.timer += DT;
                if w.timer < 8.0 {
                    return How::Going;
                }
                self.spend(Item::Pearl, 1);
                let far = x.hypot(z);
                // it comes out at the first ground behind 1024 blocks
                let mut r = 1030.0;
                while self.map.look(Dim::End, chunk(x / far * r), chunk(z / far * r)).land != Land::EndIsland {
                    r += 16.0;
                }
                self.arrive(Dim::End, x / far * r, z / far * r)
            }
        }
    }

    fn arrive(&mut self, dim: Dim, x: f64, z: f64) -> How {
        self.dim = dim;
        (self.x, self.z) = (x, z);
        self.deep = 0.0;
        self.beasts.clear();
        self.in_stronghold = false;
        self.shut_in = false;
        How::Done
    }

    fn fill_frames(&mut self, w: &mut Work) -> How {
        let Some((x, z)) = self.nearest(|c| c.frames.is_some()) else { return How::Stuck(Why::NoneSeen) };
        match self.travel(x, z, 32.0, 6.0) {
            How::Done => {}
            other => return other,
        }
        self.in_stronghold = true;
        self.moving = true;
        // halls and doors until it stands in front of it
        if self.searched < 40.0 / self.rules.quick {
            self.searched += DT;
            return How::Going;
        }
        w.timer += DT;
        if w.timer < 0.75 {
            return How::Going;
        }
        w.timer = 0.0;
        let (dim, cx, cz) = (self.dim, chunk(x), chunk(z));
        let left = self.map.cell(dim, cx, cz).frames.unwrap();
        if left > 0 {
            if self.spend(Item::Eye, 1) == 0 {
                self.tell(cx, cz, true);
                return How::Stuck(Why::Lacks);
            }
            self.map.cell(dim, cx, cz).frames = Some(left - 1);
            return How::Going;
        }
        self.tell(cx, cz, true);
        self.end_open = true;
        self.in_stronghold = false;
        How::Done
    }

    /// The least certain part of all: how long it takes and how much it hurts are guesses
    fn fight_dragon(&mut self, w: &mut Work) -> How {
        if self.dim != Dim::End {
            return How::Stuck(Why::NoneSeen);
        }
        if self.dragon.hp <= 0.0 {
            return How::Done;
        }
        if self.x.hypot(self.z) > 60.0 {
            return self.travel(self.x * 0.4, self.z * 0.4, 0.0, 3.0);
        }
        self.moving = true;
        w.timer += DT;
        self.tired += 0.3 * DT;
        // it charges, or spits
        if self.dice.within(self.rules.crowd / 14.0, DT) {
            let hit = self.dice.between(6.0, 12.0) * self.rules.bite;
            self.hurt(hit, Cause::Dragon, true);
            if self.dead {
                return How::Going;
            }
            if self.dice.chance(0.15 * self.rules.clumsy) {
                self.fall();
            }
            return How::Going;
        }
        let d = &mut self.dragon;
        if d.crystals > 0 {
            d.hp = (d.hp + 2.0 * DT).min(200.0);
            let bow = self.bag.has(Item::Bow) && self.bag.has(Item::Arrow);
            if !bow {
                return How::Stuck(Why::Lacks);
            }
            // the caged ones come last, and it has to climb up for them
            let caged = d.crystals <= d.caged;
            if caged && w.timer > 45.0 / self.rules.quick {
                w.timer = 0.0;
                self.dragon.crystals -= 1;
                if self.dice.chance(0.2 / self.rules.fencing) {
                    self.fall();
                }
            } else if !caged && w.timer > 3.0 {
                w.timer = 0.0;
                self.wear(Item::Bow, 1);
                self.spend(Item::Arrow, 1);
                if self.dice.chance(0.3 * self.rules.fencing) {
                    self.dragon.crystals -= 1;
                }
            }
            return How::Going;
        }
        // now it comes down to sit from time to time, and only then a sword does much
        d.next -= DT;
        if d.next <= 0.0 {
            d.sits = 9.0;
            d.next = 45.0;
        }
        if d.sits > 0.0 {
            d.sits -= DT;
            if self.swing <= 0.0 {
                self.swing = 0.65;
                if let Some(t) = self.bag.best_sword() {
                    self.wear(t.item, 1);
                    if self.dice.chance(0.7 * self.rules.fencing) {
                        self.dragon.hp -= t.item.sword().unwrap();
                    }
                }
            }
        }
        if self.dragon.hp <= 0.0 {
            let a = self.dice.f() * std::f64::consts::TAU;
            self.gateway = Some((96.0 * a.cos(), 96.0 * a.sin()));
            return How::Done;
        }
        How::Going
    }
}
