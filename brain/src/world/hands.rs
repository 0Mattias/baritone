//! The other way into this world: not by the brain's own orders but by what a real bot's code has made of a planner's lines. It stands in
//! for the part of the fork that clicks and walks in Minecraft, and answers with what that part would know.

use super::lands::Land;
use super::{Cause, DT, Portal, Stash, VIEW, Work, World, chunk};
use crate::link::json::Json;
use crate::link::names;
use crate::order::{Find, Order};
use crate::sight::{Dim, How, Kind, Thing, Why};
use crate::things::{At, Bag, Item, recipe};

/// The surface is this high everywhere
pub const TOP: f64 = 64.0;
const ANIMALS: u32 = 1_000_000;
const FRAME: u32 = 900_000_000;

/// One piece of work, as the bot's code has read it
#[derive(Clone, Debug, Default, PartialEq)]
pub struct Task {
    pub kind: String,
    pub to: Option<[f64; 3]>,
    pub near: f64,
    pub high: f64,
    pub what: Option<String>,
    pub count: u32,
    pub off: usize,
    pub names: Vec<String>,
    pub from: String,
    pub fuel: String,
    pub side: Option<String>,
    pub id: u32,
    pub stay: bool,
    pub goods: Vec<(String, u32)>,
    pub file: String,
    pub corner: [f64; 3],
}

impl Task {
    pub fn read(j: &Json) -> Task {
        let text = |k: &str| j.get(k).text().unwrap_or("").to_string();
        Task {
            kind: text("kind"),
            to: j.get("to").spot(),
            near: j.get("near").f(),
            high: j.get("high").f(),
            what: j.get("what").text().map(Into::into),
            count: j.get("count").f() as u32,
            off: j.get("off").f() as usize,
            names: j.get("names").list().iter().filter_map(|n| n.text()).map(Into::into).collect(),
            from: text("from"),
            fuel: text("fuel"),
            side: j.get("side").text().map(Into::into),
            id: j.get("id").f() as u32,
            stay: j.get("stay").is(),
            goods: j.get("goods").entries().iter().map(|e| (e.0.clone(), e.1.f() as u32)).collect(),
            file: text("file"),
            corner: j.get("corner").spot().unwrap_or_default(),
        }
    }
}

#[derive(Clone, Copy, PartialEq, Debug)]
pub enum End {
    Going,
    Done,
    NoWay,
    Out,
    Full,
    Nothing,
}

/// What the bot is at, and what this world needs on top of the rough one: what lies about, two kinds of wood, water that was poured
#[derive(Default)]
pub struct Hands {
    pub task: Option<Task>,
    work: Work,
    pub end: Option<End>,
    pub left: Option<u32>,
    pub away: f64,
    pub moves: bool,
    /// Lines that it has to say by itself
    pub says: Vec<Json>,
    birch: [u32; 2],
    wheat: u32,
    pub lies: Vec<Lying>,
    poured: Option<[f64; 3]>,
    roof: Option<(f64, f64)>,
    pub portal_corner: Option<[f64; 3]>,
    next_id: u32,
    pick_up: f64,
    dug: Option<[f64; 3]>,
    ovens: Vec<Oven>,
    /// What went wrong that never should: a line that made no sense for this world
    pub faults: Vec<String>,
}

/// A furnace goes on without the bot, for as long as what is in there burns
#[derive(Clone, Debug)]
struct Oven {
    dim: Dim,
    at: [f64; 3],
    from: Item,
    raw: u32,
    out: u32,
    burns: f64,
    /// How far the next one is
    at_it: f64,
    looked: f64,
}

impl Oven {
    fn until(&mut self, t: f64) {
        let mut left = t - self.looked;
        self.looked = t;
        while left > 0.0 && self.raw > 0 && self.burns > 0.0 {
            let step = left.min(self.burns).min(10.0 - self.at_it);
            left -= step;
            self.burns -= step;
            self.at_it += step;
            if self.at_it > 9.99 {
                self.at_it = 0.0;
                self.raw -= 1;
                self.out += 1;
            }
        }
        self.burns = (self.burns - left).max(0.0);
        if self.burns == 0.0 || self.raw == 0 {
            self.at_it = 0.0;
        }
    }
}

#[derive(Clone, Debug)]
pub struct Lying {
    pub id: u32,
    pub item: Item,
    pub n: u32,
    pub dim: Dim,
    pub at: [f64; 3],
    pub age: f64,
}

fn flat(a: [f64; 3], b: [f64; 3]) -> f64 {
    (a[0] - b[0]).hypot(a[2] - b[2])
}

impl From<How> for End {
    fn from(how: How) -> End {
        match how {
            How::Going => End::Going,
            How::Done => End::Done,
            How::Stuck(Why::Full) => End::Full,
            How::Stuck(Why::Lacks) => End::Out,
            How::Stuck(_) => End::NoWay,
        }
    }
}

impl Hands {
    /// Starts on a piece of work, or says why not
    pub fn begin(&mut self, task: Task) -> Option<String> {
        self.work = Work { timer: -0.25, ..Work::default() };
        self.end = None;
        self.left = None;
        self.moves = false;
        self.away = 0.0;
        self.task = Some(task);
        None
    }

    pub fn drop(&mut self) {
        self.task = None;
    }

    fn fault(&mut self, what: String) -> End {
        if !self.faults.contains(&what) {
            self.faults.push(what);
        }
        End::NoWay
    }

    fn loose(&mut self, w: &World, item: Item, n: u32, x: f64, z: f64) {
        if n > 0 {
            self.next_id += 1;
            self.lies.push(Lying { id: FRAME + 1000 + self.next_id, item, n, dim: w.dim, at: [x, TOP - w.deep, z], age: 0.0 });
        }
    }

    /// How many of the wood are birch. Whatever takes some away takes oak first
    fn wood(&mut self, bag: &Bag) -> [u32; 2] {
        self.birch = [self.birch[0].min(bag.count(Item::Log)), self.birch[1].min(bag.count(Item::Planks))];
        self.birch
    }

    /// What is in the bag, by Minecraft's names
    pub fn goods(&mut self, bag: &Bag) -> Vec<(String, u32)> {
        let birch = self.wood(bag);
        let mut all = Vec::new();
        for (item, n) in bag.list() {
            match item {
                Item::Log | Item::Planks => {
                    let i = (item == Item::Planks) as usize;
                    all.push((["birch_log", "birch_planks"][i].to_string(), birch[i]));
                    all.push((names::name(item).to_string(), n - birch[i]));
                }
                _ => all.push((names::name(item).to_string(), n)),
            }
        }
        all.push(("wheat".into(), self.wheat));
        all.retain(|g| g.1 > 0);
        all
    }

    fn count(&mut self, bag: &Bag, name: &str) -> u32 {
        self.goods(bag).iter().filter(|g| g.0 == name).map(|g| g.1).sum()
    }
}

impl World {
    /// One step of the world, with the bot at whatever its code is at
    pub fn step_hands(&mut self, h: &mut Hands) {
        self.t += DT;
        self.day = (self.day + DT) % 1200.0;
        self.moving = false;
        self.doing = "wait";
        self.work = None;
        self.melee = true;
        if let Some(task) = h.task.clone() {
            self.doing = doing(&task.kind);
            // mobs hit somebody who fights back less often
            if task.kind == "HIT" {
                self.work = Some((Order::Fight { id: task.id }, Work::default()));
            }
            if h.end.is_none() {
                let mut work = std::mem::take(&mut h.work);
                work.took += DT;
                if work.timer < 0.0 {
                    work.timer = (work.timer + DT).min(0.0);
                } else {
                    let end = self.hands(&task, h, &mut work);
                    h.end = (end != End::Going).then_some(end);
                }
                h.work = work;
            }
        }
        let (x, z) = (self.x, self.z);
        self.roofed = h.roof.is_some_and(|r| (r.0 - x).hypot(r.1 - z) < 1.5);
        h.moves = self.moving;
        if !self.dead {
            self.pick_up(h);
            self.live();
        }
        if self.dead {
            h.birch = [0; 2];
            h.wheat = 0;
        }
        self.look_around();
        self.fresh.clear();
    }

    /// What lies close by comes along by itself
    fn pick_up(&mut self, h: &mut Hands) {
        let me = [self.x, TOP - self.deep, self.z];
        let near = |at: [f64; 3]| flat(at, me) < 2.0 && (at[1] - me[1]).abs() < 2.5;
        let dim = self.dim;
        h.lies.iter_mut().for_each(|l| l.age += DT);
        h.lies.retain(|l| l.age < 300.0);
        let mut i = 0;
        while i < h.lies.len() {
            let l = &mut h.lies[i];
            if l.dim == dim && near(l.at) && l.age > 0.5 {
                let got = self.bag.add(l.item, l.n);
                self.made[l.item as usize] += got as i64;
                l.n -= got;
            }
            if h.lies[i].n == 0 {
                h.lies.swap_remove(i);
            } else {
                i += 1;
            }
        }
        let Some(i) = self.piles.iter().position(|p| p.dim == dim && near([p.x, TOP - p.deep, p.z])) else {
            h.pick_up = 0.0;
            return;
        };
        h.pick_up += DT;
        if h.pick_up < 1.5 {
            return;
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
        }
    }

    fn animals(&self) -> Vec<(u32, bool, f64, f64)> {
        let mut all = Vec::new();
        if self.dim != Dim::Overworld {
            return all;
        }
        let (cx, cz) = (chunk(self.x), chunk(self.z));
        for i in cx - 4..=cx + 4 {
            for j in cz - 4..=cz + 4 {
                let c = self.map.look(Dim::Overworld, i, j);
                for k in 0..(c.animals + c.sheep).min(16) {
                    let id = ANIMALS + (((i & 511) as u32) << 13 | ((j & 511) as u32) << 4 | k);
                    let at = |c: i32, k: u32| c as f64 * 16.0 + 2.0 + (k * 7 % 13) as f64;
                    all.push((id, k < c.sheep, at(i, k), at(j, k + 5)));
                }
            }
        }
        all
    }

    /// The frame that the elytra hangs in, if its ship is close enough to show it
    fn frame(&self) -> Option<(u32, [f64; 3])> {
        if self.dim != Dim::End {
            return None;
        }
        let (cx, cz) = (chunk(self.x), chunk(self.z));
        for i in cx - 4..=cx + 4 {
            for j in cz - 4..=cz + 4 {
                if self.map.look(Dim::End, i, j).ship {
                    let at = [i as f64 * 16.0 + 8.0, TOP + 70.0, j as f64 * 16.0 + 8.0];
                    return Some((FRAME + ((i & 31) as u32 * 32 + (j & 31) as u32), at)).filter(|_| self.far(at[0], at[2]) < 64.0);
                }
            }
        }
        None
    }

    fn own(&self, item: Item, at: [f64; 3]) -> bool {
        self.things.iter().any(|t| t.0 == self.dim && t.1.item == item && (t.1.x - at[0]).abs() < 1.0 && (t.1.z - at[2]).abs() < 1.0 && (TOP - t.1.deep - at[1]).abs() < 1.5)
    }

    fn hands(&mut self, task: &Task, h: &mut Hands, w: &mut Work) -> End {
        if self.dead && task.kind != "RESPAWN" {
            return End::Going; // the bot's code has to notice that by itself
        }
        if self.lava.is_some() {
            return self.act(&if task.kind == "OUT" { Order::GetOut } else { Order::Wait }, w).into();
        }
        if !matches!(&*task.kind, "SHUT" | "EAT" | "WEAR" | "CRAFT" | "SMELT" | "TOSS" | "PUT" | "TAKE" | "USE" | "THROW") {
            self.shut_in = false;
        }
        let item = |s: &str| names::item(s);
        let what = task.what.clone().unwrap_or_default();
        let to = task.to.unwrap_or_default();
        h.away = if task.to.is_some() { flat(to, [self.x, 0.0, self.z]) } else { 0.0 };
        let after = |w: &mut Work, seconds: f64| {
            w.timer += DT;
            w.timer >= seconds
        };
        match &*task.kind {
            "RESPAWN" => self.act(&Order::Respawn, w).into(),
            "GO" => self.walk(to, task.near.max(0.7), task.high, h, w),
            "MINE" => self.dig(task, h, w),
            "CRAFT" => {
                let make = item(&what);
                let has = h.count(&self.bag, &what);
                if has >= task.count {
                    return End::Done;
                }
                let wheat = (what == "wheat", what == "bread");
                if make == Item::Junk && !wheat.0 {
                    return h.fault(format!("no such thing as {what}"));
                }
                let missing = task.count - has;
                // what the grid asks for, and whether it's in there
                let mut lacks = false;
                let names_in: Vec<&String> = task.names.iter().filter(|n| !n.is_empty()).collect();
                let count_of = |h: &mut Hands, bag: &Bag, n: &str| if n == "#planks" { bag.count(Item::Planks) } else { h.count(bag, n) };
                for n in &names_in {
                    lacks |= count_of(h, &self.bag, n) < names_in.iter().filter(|m| m == &n).count() as u32;
                }
                if task.names.len() == 9 && !self.own(Item::Table, to) {
                    return End::NoWay;
                }
                if task.to.is_some() && self.far(to[0], to[2]) > 4.0 {
                    self.shut_in = false;
                    return if self.travel(to[0], to[2], TOP - to[1], 3.0) == How::Stuck(Why::Lacks) { End::NoWay } else { End::Going };
                }
                if lacks {
                    return End::Out;
                }
                if wheat.0 || wheat.1 {
                    if !after(w, 0.75) {
                        return End::Going;
                    }
                    w.timer = 0.0;
                    let good = if wheat.0 { names_in == ["hay_block"] } else { task.names[..3] == ["wheat", "wheat", "wheat"] && names_in.len() == 3 };
                    if !good {
                        return h.fault(format!("{what} isn't made from {:?}", task.names));
                    }
                    if wheat.0 {
                        self.spend(Item::Hay, 1);
                        h.wheat += 9;
                    } else {
                        h.wheat -= 3;
                        self.gain(Item::Bread, 1);
                    }
                    return End::Going;
                }
                let Some(r) = recipe(make).filter(|r| r.at != At::Furnace) else { return h.fault(format!("nobody makes {what} by hand")) };
                let birch = what.starts_with("birch_");
                let fits = r.from.iter().all(|&(from, n)| {
                    names_in.iter().filter(|g| if from == Item::Planks { ***g == "#planks" || g.ends_with("_planks") } else { names::item(g) == from }).count() as u32 == n
                }) && names_in.len() as u32 == r.from.iter().map(|f| f.1).sum::<u32>()
                    && (make != Item::Planks || names_in[0].starts_with("birch_") == birch);
                if !fits {
                    return h.fault(format!("{what} isn't made from {:?}", task.names));
                }
                // one round of it takes a moment, and then it looks again what there is
                let rounds = missing.div_ceil(r.gives).min(r.from.iter().map(|&(i, k)| (if birch { h.birch[0] } else if make == Item::Planks { self.bag.count(i) - h.birch[0] } else { self.bag.count(i) }) / k).min().unwrap());
                if !after(w, 0.75 + 0.1 * rounds as f64) {
                    return End::Going;
                }
                w.timer = 0.0;
                if self.bag.fits(make) == 0 {
                    return End::Full;
                }
                for &(i, k) in r.from {
                    self.spend(i, k * rounds);
                }
                if birch {
                    h.birch[0] -= rounds;
                    h.birch[1] += r.gives * rounds;
                }
                self.gain(make, r.gives * rounds);
                End::Going
            }
            "SMELT" => {
                let make = item(&what);
                h.left = Some(task.count.saturating_sub(self.bag.count(make)));
                if !self.own(Item::Furnace, to) {
                    return End::NoWay;
                }
                if self.far(to[0], to[2]) > 4.0 || (self.deep - (TOP - to[1])).abs() > 4.0 {
                    self.shut_in = false;
                    return if self.travel(to[0], to[2], TOP - to[1], 3.0) == How::Stuck(Why::Lacks) { End::NoWay } else { End::Going };
                }
                let from = item(&task.from);
                if recipe(make).is_none_or(|r| r.at != At::Furnace || r.from[0].0 != from) {
                    return h.fault(format!("no furnace makes {what} from {}", task.from));
                }
                let does = match item(&task.fuel) {
                    Item::Coal => 80.0,
                    Item::Planks | Item::Log => 15.0,
                    _ => return h.fault(format!("{} doesn't burn", task.fuel)),
                };
                if !after(w, 0.5) {
                    return End::Going;
                }
                let (dim, t) = (self.dim, self.t);
                let i = h.ovens.iter().position(|o| o.dim == dim && flat(o.at, to) < 1.0 && (o.at[1] - to[1]).abs() < 1.0).unwrap_or_else(|| {
                    h.ovens.push(Oven { dim, at: to, from, raw: 0, out: 0, burns: 0.0, at_it: 0.0, looked: t });
                    h.ovens.len() - 1
                });
                let fuel = h.count(&self.bag, &task.fuel);
                let o = &mut h.ovens[i];
                o.until(t);
                if o.out > 0 {
                    let makes = if o.from == Item::RawMeat { Item::Meat } else if o.from == Item::RawGold { Item::Gold } else { Item::Iron };
                    o.out -= self.gain(makes, o.out);
                    if o.out > 0 {
                        return End::Full;
                    }
                }
                let left = task.count.saturating_sub(self.bag.count(make));
                let has = self.bag.count(from);
                if o.from != from || left == 0 || fuel == 0 && o.burns == 0.0 {
                    self.gain(o.from, std::mem::take(&mut o.raw));
                    o.from = from;
                    return if left == 0 { End::Done } else if fuel == 0 { End::Out } else { End::Going };
                }
                let raw = left.min(64).min(o.raw + has);
                if raw == 0 {
                    return End::Out;
                }
                if raw > o.raw {
                    self.spend(from, raw - o.raw);
                    o.raw = raw;
                }
                if o.burns == 0.0 {
                    self.spend(item(&task.fuel), 1);
                    o.burns = does;
                }
                End::Going
            }
            "WEAR" => {
                let i = item(&what);
                if self.worn.iter().flatten().chain(&self.shield).any(|t| t.item == i) {
                    return End::Done;
                }
                self.act(&Order::Wear(i), w).into()
            }
            "TOSS" => {
                if !after(w, 0.3 + 0.2 * task.goods.len() as f64) {
                    return End::Going;
                }
                for (name, n) in &task.goods {
                    self.spend(item(name), *n);
                }
                End::Done
            }
            "EAT" => {
                let i = item(&what);
                if i.food().is_none() {
                    return End::Nothing;
                }
                if self.bag.has(i) && self.food >= 20.0 {
                    return if after(w, 2.0) { End::Nothing } else { End::Going };
                }
                self.act(&Order::Eat(i), w).into()
            }
            "THROW" => {
                let i = item(&what);
                if !self.bag.has(i) {
                    return End::Out;
                }
                if i != Item::Eye {
                    return if after(w, 0.5) { self.spend(i, 1); End::Done } else { End::Going };
                }
                if self.dim != Dim::Overworld || self.deep > 4.0 {
                    return if after(w, 1.0) { End::Nothing } else { End::Going };
                }
                let how = self.act(&Order::ThrowEye, w);
                if how == How::Done {
                    let (x, z, a) = self.eye.unwrap();
                    let from = [x, TOP + 1.6, z];
                    h.says.push(Json::map().with("k", "eye").with("from", from).with("to", [x + 12.0 * a.cos(), TOP + 9.0, z + 12.0 * a.sin()]));
                }
                how.into()
            }
            "USE" => self.click(task, h, w),
            "SLEEP" => {
                if !self.own(Item::Bed, to) {
                    return End::NoWay;
                }
                let night = (627.0..1173.0).contains(&self.day);
                if night && self.beasts.iter().any(|b| b.angry && self.far(b.x, b.z) < 10.0) {
                    return if after(w, 4.0) { End::Nothing } else { End::Going };
                }
                self.act(&if night { Order::Sleep } else { Order::SetSpawn }, w).into()
            }
            "HIT" => self.strike(task, h, w),
            "STEP" => {
                let nether = self.portals.iter().any(|p| p.dim == self.dim && p.lit && (p.x - to[0]).abs() < 2.0 && (p.z - to[2]).abs() < 2.0);
                let end = self.dim == Dim::Overworld && self.map.look(self.dim, chunk(to[0]), chunk(to[2])).frames == Some(0);
                if !nether && !end {
                    return End::NoWay;
                }
                // done is never said: once it works, all of this is somewhere else
                match self.act(&Order::Enter(if nether { crate::order::Gate::Nether } else { crate::order::Gate::End }), w) {
                    How::Stuck(_) => End::NoWay,
                    _ => End::Going,
                }
            }
            "OUT" => self.act(&Order::GetOut, w).into(),
            "SHUT" => {
                let i = item(&what);
                if !self.bag.has(i) {
                    return End::Out;
                }
                if self.shut_in {
                    return End::Done;
                }
                if self.deep < 2.0 {
                    return End::NoWay; // nothing to hold a roof
                }
                // nobody can put a block where something stands
                w.timer = if self.spared > 0.0 || self.crowded() { (w.timer - DT).max(0.0) } else { w.timer + DT };
                if w.timer < 1.5 {
                    return End::Going;
                }
                self.spend(i, 2);
                self.shut_in = true;
                End::Done
            }
            "TAKE" | "PUT" => {
                let Some(i) = self.stashes.iter().position(|s| s.dim == self.dim && (s.x - to[0]).abs() < 1.0 && (s.z - to[2]).abs() < 1.0) else { return End::NoWay };
                let putting = task.kind == "PUT";
                let goods: Vec<(Item, u32)> = if putting {
                    self.bag
                        .list()
                        .into_iter()
                        .filter(|g| !gear(g.0))
                        .map(|(i, n)| (i, n.saturating_sub(task.goods.iter().filter(|k| item(&k.0) == i).map(|k| k.1).sum())))
                        .filter(|g| g.1 > 0)
                        .collect()
                } else {
                    task.goods.iter().map(|g| (item(&g.0), g.1)).collect()
                };
                if goods.is_empty() {
                    return End::Done;
                }
                let how = self.act(&if putting { Order::Put { goods } } else { Order::Take { goods } }, w);
                if matches!(how, How::Done | How::Stuck(Why::Full)) {
                    let bag = self.stashes[i].bag.clone();
                    let holds = bag.list().into_iter().fold(Json::map(), |j, (i, n)| j.with(names::name(i), n));
                    h.says.push(Json::map().with("k", "chest").with("at", to).with("holds", holds).with("room", bag.free()));
                }
                how.into()
            }
            "BUILD" => {
                if task.file == "air.schem" {
                    if !after(w, 0.5 + self.dig_time(1.5, true)) {
                        return End::Going;
                    }
                    self.dig_through(1.0);
                    h.dug = Some(task.corner);
                    return End::Done;
                }
                if task.file == "roof.schem" || task.file == "roof-nether.schem" {
                    let of = if task.file == "roof.schem" { Item::Cobble } else { Item::Netherrack };
                    let at = (task.corner[0] + 1.5, task.corner[2] + 1.5);
                    if matches!(self.here().land, Land::LavaSea | Land::Void | Land::Ocean) {
                        return End::NoWay;
                    }
                    if h.roof == Some(at) {
                        return End::Done;
                    }
                    if self.bag.count(of) < 9 {
                        return End::Out;
                    }
                    if !after(w, 12.0) {
                        return End::Going;
                    }
                    self.spend(of, 9);
                    h.roof = Some(at);
                    return End::Done;
                }
                if h.portal_corner == Some(task.corner) {
                    return End::Done;
                }
                let how = self.act(&Order::BuildPortal, w);
                if how == How::Done {
                    let p: &mut Portal = self.portals.last_mut().unwrap();
                    (p.x, p.z) = (task.corner[0] + 2.0, task.corner[2] + 0.5);
                    h.portal_corner = Some(task.corner);
                }
                how.into()
            }
            other => h.fault(format!("doesn't know {other}")),
        }
    }

    fn walk(&mut self, to: [f64; 3], near: f64, high: f64, h: &mut Hands, w: &mut Work) -> End {
        let deep = TOP - to[1];
        let any = high > 64.0;
        // up the tower of a city
        if !any && deep < -20.0 {
            let ship = self.frame().filter(|f| flat(f.1, to) < 8.0);
            if ship.is_none() {
                return End::NoWay;
            }
            return match self.climb(to) {
                How::Done => End::Done,
                How::Going => End::Going,
                _ => End::NoWay,
            };
        }
        let far = self.far(to[0], to[2]);
        // a few blocks down where it stands. the rough world knows nothing between the surface and a mine
        if !any && far <= near.max(1.5) && self.deep < 6.0 && deep < 6.0 && deep > 0.0 {
            if matches!(self.here().land, Land::LavaSea | Land::Void | Land::Ocean) {
                return End::NoWay;
            }
            if (self.deep - deep).abs() <= high.min(0.9) {
                return End::Done;
            }
            w.timer += DT;
            let each = 0.25 + 1.2 * self.dig_time(if self.dim == Dim::Nether { 0.4 } else { 0.6 }, self.dim == Dim::Nether);
            if w.timer >= each {
                w.timer = 0.0;
                self.deep = if self.deep < deep { (self.deep + 1.0).min(deep) } else { (self.deep - 1.0).max(deep) };
                self.gain(if self.dim == Dim::Nether { Item::Netherrack } else { Item::Junk }, 1);
            }
            return End::Going;
        }
        let deep = if any { if self.deep > 4.0 { self.deep } else { 0.0 } } else { deep.max(0.0) };
        if !w.hung && self.dice.within(self.rules.hangs / 1800.0, DT) {
            w.hung = true;
        }
        if w.hung {
            return End::Going;
        }
        if !any && far <= near && (self.deep - deep).abs() <= high.max(1.0) {
            return End::Done;
        }
        let end = match self.travel(to[0], to[2], deep, near) {
            How::Stuck(_) => End::NoWay,
            how => how.into(),
        };
        h.away = (self.far(to[0], to[2]) - near).max(0.0);
        end
    }

    fn climb(&mut self, to: [f64; 3]) -> How {
        match self.travel(to[0], to[2], 0.0, 3.0) {
            How::Done => {}
            other => return other,
        }
        let at = (chunk(to[0]), chunk(to[2]));
        if self.climbs != Some(at) {
            self.climbs = Some(at);
            self.climbed = 0.0;
            for _ in 0..self.dice.whole(5, 9) {
                let far = self.dice.between(6.0, 24.0);
                self.appear(Kind::Shulker, far, true);
            }
        }
        if self.climbed >= 60.0 / self.rules.quick {
            return How::Done;
        }
        if self.bag.blocks() == 0 {
            return How::Stuck(Why::Lacks);
        }
        self.climbed += DT;
        self.moving = true;
        let n = self.dice.chance(40.0 * DT / 60.0) as u32;
        self.use_blocks(n);
        How::Going
    }

    fn dig(&mut self, task: &Task, h: &mut Hands, w: &mut Work) -> End {
        let all = |names: &[&str]| task.names.iter().any(|n| names.contains(&&**n));
        let ours = [("crafting_table", Item::Table), ("furnace", Item::Furnace), ("#beds", Item::Bed)].into_iter().find(|o| all(&[o.0]));
        let what = match () {
            _ if all(&["#logs"]) => Find::Logs,
            _ if all(&["stone"]) => Find::Stone,
            _ if all(&["#coal_ores"]) => Find::Coal,
            _ if all(&["#iron_ores"]) => Find::Iron,
            _ if all(&["gold_ore"]) => Find::Gold,
            _ if all(&["#diamond_ores"]) => Find::Diamond,
            _ if all(&["gravel"]) => Find::Gravel,
            _ if all(&["obsidian"]) => Find::Obsidian,
            _ if all(&["hay_block"]) => Find::Hay,
            _ if all(&["#beds"]) => Find::Bed,
            _ if all(&["netherrack"]) => Find::Netherrack,
            _ if all(&["end_stone"]) => Find::EndStone,
            _ if ours.is_some() => Find::Bed,
            _ => return h.fault(format!("nobody digs up {:?}", task.names)),
        };
        let drops = match (what, ours) {
            (_, Some(o)) => o.1,
            (Find::Logs, _) => Item::Log,
            (Find::Stone, _) => Item::Cobble,
            (Find::Coal, _) => Item::Coal,
            (Find::Iron, _) => Item::RawIron,
            (Find::Gold, _) => Item::RawGold,
            (Find::Diamond, _) => Item::Diamond,
            (Find::Gravel, _) => Item::Flint,
            (Find::Obsidian, _) => Item::Obsidian,
            (Find::Hay, _) => Item::Hay,
            (Find::Netherrack, _) => Item::Netherrack,
            (Find::EndStone, _) => Item::EndStone,
            (Find::Bed, _) => Item::Bed,
        };
        if what == Find::Gravel && task.what.as_deref() != Some("flint") {
            return h.fault("gravel doesn't always give what was asked for".into());
        }
        let have = self.bag.count(drops);
        h.left = Some(task.count.saturating_sub(have));
        if have >= task.count {
            return End::Done;
        }
        // without a word about it, it takes its own bed too
        let order = match ours.filter(|o| task.off == 0 && self.things.iter().any(|t| t.0 == self.dim && t.1.item == o.1 && self.far(t.1.x, t.1.z) < 48.0)) {
            Some(o) => Order::PickUp(o.1),
            None if ours.is_some_and(|o| o.1 != Item::Bed) => return End::NoWay,
            None => Order::Mine { what, n: task.count },
        };
        let how = self.act(&order, w);
        if what == Find::Logs && self.bag.count(Item::Log) > have && (chunk(self.x) + chunk(self.z)) & 3 == 0 {
            h.birch[0] += self.bag.count(Item::Log) - have; // that was a birch
        }
        // Baritone digs with whatever it has, and then nothing falls. it stops when it has tried them all
        if how == How::Stuck(Why::Lacks) { End::NoWay } else { how.into() }
    }

    fn strike(&mut self, task: &Task, h: &mut Hands, w: &mut Work) -> End {
        if let Some(with) = &task.what
            && !self.bag.has(names::item(with))
            && w.n == 0
        {
            return End::Out;
        }
        w.n = 1;
        if let Some(i) = self.beasts.iter().position(|b| b.id == task.id) {
            w.phase = 1;
            if !task.stay {
                if self.beasts[i].kind == Kind::Ghast {
                    return End::NoWay; // up there
                }
                self.fight(task.id);
                return End::Going;
            }
            self.beasts[i].angry = true;
            if self.far(self.beasts[i].x, self.beasts[i].z) < 2.8 {
                self.fight(task.id);
            }
            return End::Going;
        }
        if let Some((id, at)) = self.frame().filter(|f| f.0 == task.id) {
            let _ = id;
            if self.climbed < 60.0 / self.rules.quick || self.far(at[0], at[2]) > 5.0 {
                return End::NoWay; // far up there
            }
            w.timer += DT;
            if w.timer < 1.0 {
                return End::Going;
            }
            self.map.cell(Dim::End, chunk(at[0]), chunk(at[2])).ship = false;
            h.next_id += 1;
            h.lies.push(Lying { id: FRAME + 1000 + h.next_id, item: Item::Elytra, n: 1, dim: Dim::End, at: [at[0] + 1.0, TOP - self.deep, at[2]], age: 0.0 });
            return End::Done;
        }
        let Some((_, sheep, x, z)) = self.animals().into_iter().find(|a| a.0 == task.id) else {
            // done if it was there a moment ago
            return if w.phase == 1 { End::Done } else { End::NoWay };
        };
        match self.travel(x, z, 0.0, 2.8) {
            How::Done => {}
            How::Stuck(_) => return End::NoWay,
            How::Going => return End::Going,
        }
        let hits = (9.0 / self.bag.best_sword().and_then(|t| t.item.sword()).unwrap_or(1.0)).ceil();
        w.timer += DT;
        self.moving = true;
        if w.timer < 4.0 + 0.7 * hits {
            return End::Going;
        }
        self.tired += 0.1 * hits + 1.0;
        if let Some(t) = self.bag.best_sword() {
            self.wear(t.item, hits as u32);
        }
        let cell = self.map.cell(Dim::Overworld, chunk(x), chunk(z));
        if sheep { cell.sheep -= 1 } else { cell.animals -= 1 }
        let meat = self.dice.whole(1, if sheep { 2 } else { 3 }) as u32;
        let side = self.dice.between(1.0, 3.0);
        h.loose(self, Item::RawMeat, meat, x + side, z);
        if sheep {
            let n = self.dice.chance(0.85) as u32;
            h.loose(self, Item::Wool, n, x + side, z + 1.0);
        } else if self.dice.chance(0.25) {
            let n = self.dice.whole(0, 2) as u32;
            h.loose(self, Item::Feather, n, x, z + side);
        }
        End::Done
    }

    /// Using a thing on a block
    /// A block that may stand anywhere near
    fn put_near(&mut self, i: Item, name: &str, h: &mut Hands, w: &mut Work) -> End {
        let under = self.deep > 4.0;
        w.timer += DT;
        if matches!(self.here().land, Land::Ocean | Land::Void | Land::LavaSea) && !under {
            return End::NoWay;
        }
        if w.timer < if under { 2.0 } else { 0.8 } {
            return End::Going;
        }
        let (bx, bz) = (self.x.floor(), self.z.floor());
        let y = TOP - self.deep.floor();
        for (dx, dz) in [(1.0, 0.0), (-1.0, 0.0), (0.0, 1.0), (0.0, -1.0), (2.0, 0.0), (0.0, 2.0), (-2.0, 0.0), (0.0, -2.0)] {
            let (x, z) = (bx + dx, bz + dz);
            if self.things.iter().any(|t| t.0 == self.dim && t.1.x == x + 0.5 && t.1.z == z + 0.5) {
                continue;
            }
            self.bag.take(i, 1);
            let (dim, x, z, deep) = (self.dim, x + 0.5, z + 0.5, TOP - y);
            self.things.push((dim, Thing { item: i, by: self.id, x, z, deep }));
            if i == Item::Chest {
                self.stashes.push(Stash { dim, x, z, bag: Bag::of_size(27) });
            }
            h.says.push(Json::map().with("k", "put").with("what", name).with("at", [x - 0.5, y, z - 0.5]));
            return End::Done;
        }
        End::Nothing
    }

    fn click(&mut self, task: &Task, h: &mut Hands, w: &mut Work) -> End {
        if task.to.is_none() {
            let name = task.what.clone().unwrap_or_default();
            let i = names::item(&name);
            return if self.bag.has(i) { self.put_near(i, &name, h, w) } else { End::Out };
        }
        let on = task.to.unwrap_or_default();
        let side = task.side.as_deref();
        let i = names::item(task.what.as_deref().unwrap_or(""));
        if !self.bag.has(i) {
            return End::Out;
        }
        if self.far(on[0], on[2]) > 4.5 {
            self.shut_in = false;
            return if matches!(self.travel(on[0], on[2], TOP - on[1], 4.0), How::Stuck(_)) { End::NoWay } else { End::Going };
        }
        w.timer += DT;
        if w.timer < 0.75 {
            return End::Going;
        }
        match i {
            Item::Table | Item::Furnace | Item::Chest | Item::Bed => {
                if side != Some("up") {
                    return h.fault(format!("{i} on the {side:?} of something"));
                }
                // the ground isn't flat, and in a tunnel there is only what it has dug
                let odd = ((on[0] as i64 * 7 + on[2] as i64 * 13 + on[1] as i64 * 5).rem_euclid(4)) == 0;
                let under = self.deep > 4.0;
                if on[1] >= TOP - self.deep || matches!(self.here().land, Land::Ocean | Land::Void | Land::LavaSea) && !under {
                    return if w.timer > 5.0 { End::NoWay } else { End::Going };
                }
                let free = if under { h.dug == Some([on[0], on[1] + 1.0, on[2]]) } else { !odd };
                if !free {
                    return if w.timer > 3.0 { End::Nothing } else { End::Going };
                }
                if self.things.iter().any(|t| t.0 == self.dim && t.1.x == on[0] + 0.5 && t.1.z == on[2] + 0.5) {
                    return if w.timer > 3.0 { End::Nothing } else { End::Going };
                }
                self.bag.take(i, 1);
                let (dim, x, z, deep) = (self.dim, on[0] + 0.5, on[2] + 0.5, TOP - on[1] - 1.0);
                self.things.push((dim, Thing { item: i, by: self.id, x, z, deep }));
                if i == Item::Chest {
                    self.stashes.push(Stash { dim, x, z, bag: Bag::of_size(27) });
                }
                End::Done
            }
            Item::WaterBucket => {
                if self.dim == Dim::Nether {
                    self.spend(i, 1);
                    self.gain(Item::Bucket, 1);
                    return h.fault("water in the Nether".into());
                }
                self.spend(i, 1);
                self.gain(Item::Bucket, 1);
                let to = [on[0], on[1] + 1.0, on[2]];
                h.poured = Some(to);
                if flat(on, [self.x, 0.0, self.z]) < 2.0 {
                    self.burning = 0.0;
                }
                if let Some((x, z)) = self.lava_at(on) {
                    let cell = self.map.cell(self.dim, chunk(x), chunk(z));
                    let made = cell.lava.min(4);
                    cell.lava -= made;
                    self.poured += made;
                    self.poured_at = (x, z);
                    if self.dice.chance(0.004 * self.rules.clumsy) {
                        self.into_lava();
                    }
                }
                End::Done
            }
            Item::Bucket => {
                let ours = h.poured.is_some_and(|p| flat(p, on) < 1.0 && (p[1] - on[1]).abs() < 0.5);
                let lake = self.dim == Dim::Overworld && self.map.look(self.dim, chunk(on[0]), chunk(on[2])).water;
                if !ours && !lake {
                    return if w.timer > 3.0 { End::Nothing } else { End::Going };
                }
                h.poured = h.poured.filter(|_| !ours);
                self.spend(i, 1);
                self.gain(Item::WaterBucket, 1);
                End::Done
            }
            Item::FlintSteel => {
                let Some(p) = self.portals.iter_mut().find(|p| p.dim == self.dim && (p.x - on[0]).abs() < 2.0 && (p.z - on[2]).abs() < 2.0) else {
                    return End::Nothing;
                };
                p.lit = true;
                self.wear(i, 1);
                End::Done
            }
            Item::Eye => {
                let at = (chunk(on[0]), chunk(on[2]));
                let Some(left) = self.map.look(self.dim, at.0, at.1).frames else { return End::NoWay };
                self.in_stronghold = true;
                self.moving = true;
                if self.searched < 40.0 / self.rules.quick {
                    self.searched += DT;
                    return End::Going;
                }
                if left == 0 {
                    return End::Nothing;
                }
                self.spend(i, 1);
                self.map.cell(self.dim, at.0, at.1).frames = Some(left - 1);
                if left == 1 {
                    self.end_open = true;
                    self.in_stronghold = false;
                }
                End::Done
            }
            other => h.fault(format!("nobody uses {other} on anything")),
        }
    }

    /// The edge of the lava lake beside a block, if it is beside one
    fn lava_at(&mut self, on: [f64; 3]) -> Option<(f64, f64)> {
        let (x, z) = self.nearest(|c| c.lava > 0)?;
        ((x - on[0]).hypot(z - on[2]) < 6.0).then_some((x, z))
    }

    // ---- what it says when it is asked

    pub fn me(&self, h: &mut Hands) -> Json {
        let thing = |t: &crate::things::Tool| Json::map().with("what", names::name(t.item)).with("left", t.left);
        let mut worn = Json::map();
        for (i, slot) in ["head", "chest", "legs", "feet"].into_iter().enumerate() {
            if let Some(t) = &self.worn[i] {
                worn = worn.with(slot, thing(t));
            }
        }
        if let Some(t) = &self.shield {
            worn = worn.with("offhand", thing(t));
        }
        let bag = h.goods(&self.bag).into_iter().fold(Json::map(), |j, (k, n)| j.with(&k, n));
        Json::map()
            .with("of", "me")
            .with("hp", self.hp.max(0.0))
            .with("food", self.food.ceil())
            .with("air", 300)
            .with("burns", self.burning > 0.0)
            .with("lava", self.lava.is_some())
            .with("wet", false)
            .with("ground", self.air <= 0.0)
            .with("sleeps", false)
            .with("day", (self.day * 20.0).floor())
            .with("deep", self.deep.ceil())
            .with("open", if self.shut_in { 0 } else if self.deep >= 2.0 { 1 } else { 9 })
            .with("worn", worn)
            .with("bag", bag)
            .with("tools", self.bag.tools.iter().map(thing).collect::<Vec<_>>())
    }

    pub fn near(&self, h: &Hands, what: &Json) -> Json {
        let far = what.get("far").num().unwrap_or(64.0).min(64.0);
        let y = TOP - self.deep;
        let r = |v: f64| (v * 10.0).round() / 10.0;
        let mut alive: Vec<(f64, Json)> = Vec::new();
        for b in &self.beasts {
            let mut one = Json::map()
                .with("id", b.id)
                .with("p", [r(b.x), y, r(b.z)])
                .with("what", names::mob(b.kind))
                .with("hp", b.hp.max(0.1))
                .with("angry", b.angry);
            if b.kind == Kind::Crossbow {
                one = one.with("holds", "crossbow");
            }
            alive.push((self.far(b.x, b.z), one));
        }
        for (id, sheep, x, z) in self.animals() {
            let one = Json::map().with("id", id).with("p", [x, TOP, z]).with("what", if sheep { "sheep" } else { "cow" }).with("hp", 10).with("angry", false);
            alive.push((self.far(x, z), one));
        }
        alive.retain(|a| a.0 <= far);
        alive.sort_by(|a, b| a.0.total_cmp(&b.0));
        let mut lies = Vec::new();
        for l in h.lies.iter().filter(|l| l.dim == self.dim && self.far(l.at[0], l.at[2]) <= far) {
            lies.push(Json::map().with("id", l.id).with("p", l.at).with("what", names::name(l.item)).with("n", l.n));
        }
        for p in self.piles.iter().filter(|p| p.dim == self.dim && self.far(p.x, p.z) <= far) {
            for (item, n) in p.bag.list() {
                lies.push(Json::map().with("id", FRAME + 500).with("p", [r(p.x), TOP - p.deep, r(p.z)]).with("what", names::name(item)).with("n", n));
            }
        }
        let frames: Vec<Json> = self.frame().filter(|f| self.far(f.1[0], f.1[2]) <= far).map(|f| Json::map().with("id", f.0).with("p", f.1).with("what", "elytra")).into_iter().collect();
        let mut seen = Json::map().with("of", "near").with("alive", alive.into_iter().take(64).map(|a| a.1).collect::<Vec<_>>()).with("lies", lies.into_iter().take(64).collect::<Vec<_>>()).with("frames", frames);
        if what.has("blocks") {
            let chunks = what.get("chunks").is();
            let most = (what.get("most").num().unwrap_or(16.0) as usize).clamp(1, if chunks { 256 } else { 64 });
            let mut places = Json::map();
            for name in what.get("blocks").list().iter().take(8).filter_map(|n| n.text()) {
                places = places.with(name, self.places(name, chunks, most));
            }
            seen = seen.with("blocks", places);
        }
        seen
    }

    fn places(&self, name: &str, chunks: bool, most: usize) -> Json {
        let mut all: Vec<(f64, Vec<f64>)> = Vec::new();
        let mut add = |x: f64, y: f64, z: f64, n: u32| {
            let mut p = vec![x.floor(), y.floor(), z.floor()];
            if chunks {
                p.push(n.min(64) as f64);
            }
            all.push(((x - self.x).hypot(z - self.z), p));
        };
        let own = match name {
            "crafting_table" => Some(Item::Table),
            "furnace" => Some(Item::Furnace),
            "chest" => Some(Item::Chest),
            "#beds" => Some(Item::Bed),
            _ => None,
        };
        if let Some(i) = own {
            self.things.iter().filter(|t| t.0 == self.dim && t.1.item == i && self.far(t.1.x, t.1.z) < 190.0).for_each(|t| add(t.1.x, TOP - t.1.deep, t.1.z, 1));
        }
        if name == "nether_portal" {
            self.portals.iter().filter(|p| p.dim == self.dim && p.lit && self.far(p.x, p.z) < 190.0).for_each(|p| add(p.x, TOP + 1.0, p.z, 6));
        }
        if name == "obsidian" && self.poured > 0 && self.far(self.poured_at.0, self.poured_at.1) < 190.0 && self.dim != Dim::Nether {
            if chunks { add(self.poured_at.0, TOP - 1.0, self.poured_at.1, self.poured) } else { (0..self.poured).for_each(|i| add(self.poured_at.0 + i as f64, TOP - 1.0, self.poured_at.1, 1)) }
        }
        let (cx, cz) = (chunk(self.x), chunk(self.z));
        for i in cx - VIEW..=cx + VIEW {
            for j in cz - VIEW..=cz + VIEW {
                let c = self.map.look(self.dim, i, j);
                let over = self.dim == Dim::Overworld;
                let (n, y) = match name {
                    "#logs" if over => (c.logs, 66.0),
                    "water" | "water[level=0]" if over => (c.water as u32 * 64, 62.0),
                    "lava" | "lava[level=0]" if over => (c.lava, 63.0),
                    "gravel" if over => (c.gravel, 63.0),
                    "hay_block" if over => (c.hay, 65.0),
                    "#beds" if over => (c.beds, 64.0),
                    "#coal_ores" if over && !self.rules.hidden_ores => (c.coal, 50.0),
                    "#iron_ores" if over && !self.rules.hidden_ores => (c.iron, 18.0),
                    "gold_ore" if over && !self.rules.hidden_ores => (c.gold, -16.0),
                    "#diamond_ores" if over && !self.rules.hidden_ores => (c.diamond, -52.0),
                    "spawner" => (c.blazes as u32, 74.0),
                    "warped_nylium" => ((c.land == Land::Warped) as u32 * 64, 63.0),
                    "purpur_block" => (c.city as u32 * 64, 90.0),
                    "dragon_wall_head" => (c.ship as u32, 140.0),
                    "end_stone" => ((c.land == Land::EndIsland) as u32 * 64, 63.0),
                    "end_portal" => (if c.frames == Some(0) { 9 } else { 0 }, 32.0),
                    "end_portal_frame[eye=false]" => (c.frames.unwrap_or(0), 32.0),
                    _ => (0, 0.0),
                };
                if n == 0 {
                    continue;
                }
                let (lx, lz) = (i as f64 * 16.0, j as f64 * 16.0);
                if name == "end_portal" {
                    add(lx + 8.0, y, lz + 8.0, n);
                } else if name.starts_with("end_portal_frame") && !chunks {
                    (0..n).for_each(|k| add(lx + 6.0 + (k % 4) as f64, y, lz + 6.0 + (k / 4) as f64, 1));
                } else {
                    // the edge of it that is nearest, as the rough world has it
                    add(self.x.clamp(lx + 4.0, lx + 12.0), y, self.z.clamp(lz + 4.0, lz + 12.0), n);
                }
            }
        }
        all.sort_by(|a, b| a.0.total_cmp(&b.0));
        all.into_iter().take(most).map(|a| Json::from(a.1)).collect::<Vec<_>>().into()
    }

    /// In the void, or burnt with everything
    pub fn why_dead(&self) -> Option<Cause> {
        self.deaths.last().filter(|_| self.dead).map(|d| d.cause)
    }
}

/// What `bag` in the bot's `work` lines leaves out, because nobody should have it put that away
pub fn gear(item: Item) -> bool {
    item.lasts().is_some() || matches!(item, Item::Meat | Item::Bread | Item::Arrow)
}

fn doing(kind: &str) -> &'static str {
    match kind {
        "GO" => "go",
        "MINE" => "mine",
        "CRAFT" => "craft",
        "SMELT" => "smelt",
        "HIT" => "fight",
        "USE" => "use",
        "OUT" => "get out",
        "SHUT" => "hide",
        "EAT" => "eat",
        "BUILD" => "build",
        "SLEEP" => "sleep",
        "STEP" => "enter",
        "RESPAWN" => "respawn",
        "TAKE" | "PUT" => "chest",
        _ => "something",
    }
}
