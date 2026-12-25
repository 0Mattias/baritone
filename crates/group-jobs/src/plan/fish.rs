//! One pond, many bots. Each gets a place on the shore and a place in the water of its own, so that no line crosses another and
//! no bobber lands on somebody.

use super::*;

pub const ROD: &str = "fishing_rod";
/// Everybody on the shore keeps this far from the next.
const APART: f64 = 3.;
/// And this far from another's line, or the hook catches them.
const LINE: f64 = 2.;
/// How far to throw.
const THROW: std::ops::RangeInclusive<i32> = 4..=8;

#[derive(Clone, Debug, PartialEq)]
pub struct Spot {
    pub stand: Pos,
    pub water: Pos,
    /// Water all round, which is what treasure needs.
    pub open: bool,
}
struct Hand { task: Task, act: Act, spot: Option<usize> }

pub struct Fish {
    area: Area,
    /// Catches after which it's enough, if there is such a number.
    most: Option<u32>,
    spots: Option<Vec<Spot>>,
    by: BTreeMap<usize, (String, Task)>,
    bad: BTreeMap<usize, i64>,
    asked: Option<(u64, i64)>,
    hands: BTreeMap<String, Hand>,
    caught: u32,
    /// Places given up since the last catch.
    vain: u32,
    last: BTreeMap<String, u32>,
    /// The rods that somebody came with. They keep them.
    own: BTreeMap<String, u32>,
}

/// What comes out of the water. Also a rod now and then, but those are counted as rods.
const CATCH: [&str; 22] = ["cod", "salmon", "pufferfish", "tropical_fish", "bow", "enchanted_book", "name_tag", "nautilus_shell", "saddle", "lily_pad", "bamboo", "bowl", "leather", "leather_boots", "rotten_flesh", "stick", "string", "potion", "bone", "ink_sac", "tripwire_hook", "treasure"];
fn catch(bag: &Goods) -> u32 { bag.iter().filter(|(k, _)| CATCH.contains(&&***k) || &***k == "junk").map(|(_, n)| n).sum() }

impl Fish {
    /// `area` holds the surface of the water.
    pub fn new(area: Area, most: Option<u32>) -> Fish { Fish { area, most, spots: None, by: BTreeMap::new(), bad: BTreeMap::new(), asked: None, hands: BTreeMap::new(), caught: 0, vain: 0, last: BTreeMap::new(), own: BTreeMap::new() } }
    pub fn caught(&self) -> u32 { self.caught }
    fn free(&self, now: i64) -> Vec<usize> { (0..self.spots.as_ref().map_or(0, Vec::len)).filter(|i| !self.by.contains_key(i) && self.bad.get(i).is_none_or(|t| *t <= now)).collect() }
    fn enough(&self) -> bool { self.most.is_some_and(|m| self.caught >= m) }
}

/// Places for as many as fit, best first. Pure, so that it can be tested alone.
pub fn spots(water: &[Pos], stands: &[Pos]) -> Vec<Spot> {
    let wet: BTreeSet<Pos> = water.iter().copied().collect();
    let open = |w: Pos| (-2..=2).all(|x| (-2..=2).all(|z| wet.contains(&w.add(x, 0, z))));
    let mut all: Vec<(f64, Spot)> = vec![];
    for s in stands {
        for (x, z) in [(1, 0), (0, 1), (-1, 0), (0, -1)] {
            // Straight out, over nothing but water.
            let mut best: Option<(f64, Spot)> = None;
            for n in THROW {
                let w = Pos { x: s.x + x * n, y: s.y - 1, z: s.z + z * n };
                if !(1..=n).all(|k| wet.contains(&Pos { x: s.x + x * k, y: w.y, z: s.z + z * k })) { break; }
                let o = open(w);
                let score = if o { 0. } else { 100. } + (f64::from(n) - 5.).abs();
                if best.as_ref().is_none_or(|b| score < b.0) { best = Some((score, Spot { stand: *s, water: w, open: o })); }
            }
            all.extend(best);
        }
    }
    let line = |a: &Spot, p: Pos| (0..=8).map(|k| { let k = f64::from(k) / 8.; let (x, z) = (f64::from(a.stand.x) + f64::from(a.water.x - a.stand.x) * k, f64::from(a.stand.z) + f64::from(a.water.z - a.stand.z) * k); (x - f64::from(p.x)).hypot(z - f64::from(p.z)) }).fold(f64::MAX, f64::min);
    let apart = |a: &Spot, b: &Spot| a.stand.flat(b.stand) >= APART && a.water.flat(b.water) >= APART && line(a, b.stand) >= LINE && line(b, a.stand) >= LINE && line(a, b.water) >= LINE && line(b, a.water) >= LINE;
    // Greedy: the best place first, and then always the one that is best and nearest to those taken, which packs the shore.
    let mut out: Vec<Spot> = vec![];
    while let Some((_, s)) = all.iter().filter(|(_, s)| out.iter().all(|o| apart(o, s))).min_by(|a, b| {
        let near = |s: &Spot| out.iter().map(|o| o.stand.flat(s.stand)).fold(f64::MAX, f64::min).min(1000.) * 0.01;
        (a.0 + near(&a.1)).total_cmp(&(b.0 + near(&b.1)))
    }) { out.push(s.clone()); }
    out
}

impl Job for Fish {
    fn room(&self, desk: &Desk) -> usize {
        if self.enough() { return self.hands.len(); }
        let rods = have(&desk.stores.all_free(), ROD) as usize + if desk.stores.unknown() { 1 } else { 0 } + desk.bots.values().filter(|b| !self.hands.contains_key(&b.id) && b.job.is_none() && b.here() && desk.may(b) && have(b.bag(), ROD) > 0).count();
        self.free(desk.now).len().min(rods) + self.hands.len()
    }
    fn fits(&self, bot: &Bot, desk: &Desk) -> Option<f64> {
        let rod = have(bot.bag(), ROD) > 0;
        // With a bag full of its own things there is no room for a catch, however often it goes to a chest.
        let room = bot.room() >= 2 || !without(bot.bag(), &self.keep(&bot.id)).is_empty();
        (room && !desk.stuffed(bot) && (rod || have(&desk.stores.all_free(), ROD) > 0 || desk.stores.unknown())).then(|| self.area.away(bot.at()) - if rod { 20. } else { 0. })
    }
    fn area(&self) -> Area { self.area }
    fn endless(&self) -> bool { self.most.is_none() }
    fn seen(&mut self, _: &str, id: u64, what: &Seen, _: i64) {
        if let Seen::Nothing { .. } = what && self.asked.is_some_and(|a| a.0 == id) { self.asked = None; }
        if let Seen::Water { water, stands } = what && self.asked.is_some_and(|a| a.0 == id) { self.spots = Some(spots(water, stands)); self.asked = None; }
    }
    fn left(&mut self, bot: &str) { self.hands.remove(bot); self.last.remove(bot); }
    fn parts(&self) -> Vec<(String, Area)> { let Some(s) = &self.spots else { return vec![] }; self.hands.iter().filter_map(|(b, h)| { let s = &s[h.spot?]; Some((b.clone(), Area { min: s.water, max: s.water }.grow(1, 0, 0))) }).collect() }

    fn plan(&mut self, desk: &mut Desk, crew: &[String]) -> Plan {
        if self.spots.is_none() && self.asked.is_none_or(|(_, t)| desk.now - t > 40) { self.asked = desk.look(self.area.middle(), Glance::Water { area: self.area }, self.asked).map(|id| (id, desk.now)); }
        let hands = &self.hands;
        // Also when the bot is back and at another place by now.
        self.by.retain(|_, (b, t)| hands.get(b).is_some_and(|h| h.task == *t) || !desk.cold(*t));
        let mut acts = BTreeMap::new();
        for id in crew {
            let b = &desk.bots[id];
            self.own.entry(id.clone()).or_insert_with(|| have(b.bag(), ROD));
            let now = catch(b.bag());
            let before = self.last.insert(id.clone(), now).unwrap_or(now);
            if now > before { self.vain = 0; }
            self.caught += now.saturating_sub(before);
            let mut go_on = false;
            if let Some(h) = self.hands.get(id) {
                let on = b.on(h.task);
                go_on = matches!(on, On::NotYet | On::Going) && !(self.enough() && h.spot.is_some());
                if !go_on {
                    let h = self.hands.remove(id).expect("just seen");
                    desk.stores.forget(h.task);
                    // Broken off by the planner, so it may still have its line in the water until it has heard of it.
                    if let Some(i) = h.spot && !matches!(on, On::NotYet | On::Going | On::Dropped) { self.by.remove(&i); }
                    if let (Some(i), On::Stuck(Why::NoWay | Why::InTheWay { .. })) = (h.spot, &on) { self.bad.insert(i, desk.now + 600); self.vain += 1; }
                }
            }
            if !go_on && let Some(h) = self.choose(desk, id) { self.hands.insert(id.clone(), h); }
            if let Some(h) = self.hands.get(id) { acts.insert(id.clone(), (h.task, h.act.clone())); }
        }
        let n = self.hands.values().filter(|h| h.spot.is_some()).count();
        let stage = match &self.spots {
            None => Stage::Going("looking for places".into()),
            Some(s) if s.is_empty() => Stage::Off("there is no place to fish from".into()),
            Some(_) if self.enough() && self.hands.is_empty() => Stage::Done(format!("{} caught", self.caught)),
            Some(_) if crew.is_empty() => Stage::Waiting(if self.fits_nobody(desk) { "there are no fishing rods left".into() } else { desk.nobody("fish") }),
            Some(s) => Stage::Going(format!("{n} fishing, room for {}, {} caught{}", s.len(), self.caught, if self.vain >= 4 { ". Nobody gets to a place or gets a line into the water there" } else { "" })),
        };
        Plan { stage, acts, shoo: vec![] }
    }
}
impl Fish {
    fn keep(&self, bot: &str) -> Goods { let own = self.own.get(bot).copied().unwrap_or(0); Goods::from([(ROD.into(), if self.enough() { own } else { own.max(2) })]) }
    fn fits_nobody(&self, desk: &Desk) -> bool { !desk.bots.values().any(|b| b.here() && desk.may(b) && (desk.stuffed(b) || self.fits(b, desk).is_some())) }
    fn choose(&mut self, desk: &mut Desk, id: &str) -> Option<Hand> {
        let b = &desk.bots[id];
        if desk.stuffed(b) { return None; }
        let (here, bag, room) = (b.at(), b.bag().clone(), b.room());
        let keep = self.keep(id);
        if (room < 2 || self.enough()) && !without(&bag, &keep).is_empty() && let Some(c) = desk.stores.put(here) { return Some(Hand { task: desk.task(), act: Act::Put { chest: c, keep }, spot: None }); }
        if self.enough() { return None; }
        if have(&bag, ROD) == 0 {
            let (c, goods) = desk.stores.find(&Goods::from([(ROD.into(), 1)]), here)?;
            let task = desk.task();
            desk.stores.book(c, task, goods.clone());
            return Some(Hand { task, act: Act::Take { chest: c, goods }, spot: None });
        }
        let spots = self.spots.as_ref()?;
        let i = self.free(desk.now).into_iter().min_by(|a, b| here.flat(spots[*a].stand).total_cmp(&here.flat(spots[*b].stand)))?;
        let s = spots[i].clone();
        let task = desk.task();
        self.by.insert(i, (id.into(), task));
        Some(Hand { task, act: Act::Fish { stand: s.stand, water: s.water }, spot: Some(i) })
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::place::at;
    #[test]
    fn nobody_stands_in_anothers_line() {
        // A pond of 14 by 10 with a shore all round.
        let water: Vec<Pos> = Area::new(at(0, 2, 0), at(13, 2, 9)).all().collect();
        let stands: Vec<Pos> = Area::new(at(-1, 3, -1), at(14, 3, 10)).all().filter(|p| p.x == -1 || p.x == 14 || p.z == -1 || p.z == 10).collect();
        let s = spots(&water, &stands);
        assert!(s.len() >= 6, "{}", s.len());
        assert!(s[0].open);
        for (i, a) in s.iter().enumerate() { for b in &s[..i] { assert!(a.stand.flat(b.stand) >= APART && a.water.flat(b.water) >= APART, "{a:?} {b:?}"); } }
        assert!(spots(&[], &stands).is_empty());
        assert!(spots(&water[..3], &stands).is_empty(), "a puddle is no place to fish");
    }
}
