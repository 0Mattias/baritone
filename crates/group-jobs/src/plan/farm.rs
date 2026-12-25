//! One field, many bots. The field is cut into plots, and each plot belongs to one bot at a time. What is ripe is seen from
//! looks at the field now and then, so nobody walks to a plot where there is nothing to do.

use super::*;

#[derive(Clone, Debug)]
pub struct Field {
    /// The soil and one block over it.
    pub area: Area,
    pub seeds: Item,
    pub crop: Item,
    /// The two above are only a guess: go by what grows there, or by what the bots have to plant if nothing does.
    pub any: bool,
    /// Go on for ever, or stop when nothing is ripe or bare any more.
    pub forever: bool,
    /// How wide and long a plot is about.
    pub plot: i32,
    /// Everybody works on the whole field, as without a planner. Only there to compare with.
    pub all: bool,
}
impl Field { pub fn wheat(area: Area, forever: bool) -> Field { Field { area, seeds: "wheat_seeds".into(), crop: "wheat".into(), any: false, forever, plot: 7, all: false } } }

struct Plot { area: Area, ripe: u32, /** When somebody first saw something ripe there. */ since: Option<i64>, growing: u32, bare: u32, /** Of those, where nobody can plant anything. It may be too dark. */ dead: u32, /** Somebody has planted all they could since the last look. */ tried: bool, seen: Option<i64>, by: Option<(String, Task)>, asked: Option<(u64, i64)>, not_before: i64 }
struct Hand { task: Task, act: Act, plot: Option<usize> }

pub struct Farm { field: Field, plots: Vec<Plot>, hands: BTreeMap<String, Hand>, /** Out of seeds, and none in the chests. */ bare: bool, /** Who couldn't pick up what it had cut. */ full: BTreeSet<String> }

/// Ticks between looks at a plot that nobody is on.
const LOOK: i64 = 100;
/// Ticks after which a single ripe plant is worth a walk, too.
const OLD: i64 = 600;
/// What grows, what to plant for it and what comes of it.
const CROPS: [(&str, &str, &str); 5] = [("wheat", "wheat_seeds", "wheat"), ("carrots", "carrot", "carrot"), ("potatoes", "potato", "potato"), ("beetroots", "beetroot_seeds", "beetroot"), ("nether_wart", "nether_wart", "nether_wart")];
/// Seeds that a farmer keeps.
const SEEDS: u32 = 64;

impl Farm {
    pub fn new(field: Field) -> Farm {
        let a = field.area;
        let wide = if field.all { i32::MAX / 4 } else { field.plot };
        let steps = |from: i32, to: i32| { let w = to - from + 1; let n = (f64::from(w) / f64::from(wide)).round().max(1.) as i32; (0..n).map(move |i| (from + w * i / n, from + w * (i + 1) / n - 1)).collect::<Vec<_>>() };
        let plots = steps(a.min.z, a.max.z).into_iter().flat_map(|(z0, z1)| steps(a.min.x, a.max.x).into_iter().map(move |(x0, x1)| Area { min: Pos { x: x0, y: a.min.y, z: z0 }, max: Pos { x: x1, y: a.max.y, z: z1 } }))
            .map(|area| Plot { area, ripe: 0, since: None, growing: 0, bare: 0, dead: 0, tried: false, seen: None, by: None, asked: None, not_before: 0 }).collect();
        Farm { field, plots, hands: BTreeMap::new(), bare: false, full: BTreeSet::new() }
    }
    pub fn plot_count(&self) -> usize { self.plots.len() }
    /// Worth going there. While hardly any of a plot is ripe it isn't, or a bot would run after every single plant. With two fifths,
    /// three bots at a small field stood there for a minute with a third of it ripe.
    fn worth(&self, p: &Plot, seeds: bool, now: i64) -> bool {
        let bare = p.bare - p.dead;
        let work = p.ripe + if seeds { bare } else { 0 };
        p.seen.is_some() && work > 0 && (!self.field.forever || p.growing == 0 || work * 5 >= p.ripe + bare + p.growing || p.since.is_some_and(|t| now - t > OLD))
    }
    fn seeds(&self, desk: &Desk) -> bool { have(&desk.stores.all_free(), &self.field.seeds) > 0 || desk.stores.unknown() || desk.bots.values().any(|b| self.hands.contains_key(&b.id) && have(b.bag(), &self.field.seeds) > 0) }
    fn open(&self, desk: &Desk) -> Vec<usize> {
        let seeds = self.seeds(desk);
        (0..self.plots.len()).filter(|i| { let p = &self.plots[*i]; (self.field.all || p.by.is_none()) && p.not_before <= desk.now && self.worth(p, seeds, desk.now) }).collect()
    }

    fn follow(&mut self, desk: &mut Desk, id: &str) -> bool {
        let Some(h) = self.hands.get(id) else { return false };
        let on = desk.bots[id].on(h.task);
        if matches!(on, On::NotYet | On::Going) { return true; }
        let (task, plot) = (h.task, h.plot);
        self.hands.remove(id);
        desk.stores.forget(task);
        if on == On::Dropped { return false; }
        if let Some(i) = plot {
            let had = have(desk.bots[id].bag(), &self.field.seeds) > 0;
            let p = &mut self.plots[i];
            p.tried = on == On::Done && had;
            if !self.field.all { p.by = None; }
            // Somebody has to look before anybody goes there again.
            p.seen = None;
            p.since = None;
            p.asked = None;
            if on == On::Stuck(Why::NoWay) { p.not_before = desk.now + 200; }
            if on == On::Stuck(Why::Full) { self.full.insert(id.into()); }
        }
        false
    }
    fn choose(&mut self, desk: &mut Desk, id: &str) -> Option<Hand> {
        let b = &desk.bots[id];
        if self.fits(b, desk).is_none() { return None; }
        let (here, bag, room) = (b.at(), b.bag().clone(), b.room());
        let open = self.open(desk);
        let mut keep = Goods::from([(super::fish::ROD.into(), MINE)]);
        if !open.is_empty() || self.field.forever { keep.insert(self.field.seeds.clone(), SEEDS); }
        let goods = without(&bag, &keep);
        let mine: u32 = have(&goods, &self.field.crop) + have(&goods, &self.field.seeds);
        // Home with it when the bag is nearly full, or when there is nothing else to do.
        if (room < 4 && total(&goods) > 0 || open.is_empty() && mine > 0) && let Some(c) = desk.stores.put(here) { return Some(Hand { task: desk.task(), act: Act::Put { chest: c, keep }, plot: None }); }
        // Apart from others, and near.
        let held: Vec<Area> = self.plots.iter().filter(|p| p.by.is_some()).map(|p| p.area).collect();
        let i = open.into_iter().min_by(|a, b| {
            let score = |i: usize| { let p = &self.plots[i]; here.flat(p.area.middle()) + 4. * held.iter().filter(|h| h.grow(1, 0, 0).meets(&p.area)).count() as f64 };
            score(*a).total_cmp(&score(*b))
        })?;
        let p = &self.plots[i];
        // Only bare soil, and no seeds on it: fetch some.
        if p.bare > p.dead && p.ripe == 0 && have(&bag, &self.field.seeds) == 0 {
            let want = Goods::from([(self.field.seeds.clone(), (p.bare - p.dead).max(SEEDS))]);
            let (c, goods) = desk.stores.find(&want, here)?;
            let task = desk.task();
            desk.stores.book(c, task, goods.clone());
            return Some(Hand { task, act: Act::Take { chest: c, goods }, plot: None });
        }
        let task = desk.task();
        self.plots[i].by = Some((id.into(), task));
        Some(Hand { task, act: Act::Farm { area: self.plots[i].area, seeds: Some(self.field.seeds.clone()) }, plot: Some(i) })
    }
}

impl Job for Farm {
    fn room(&self, desk: &Desk) -> usize {
        let open = self.open(desk).len();
        if self.field.all { return if open > 0 { 1000 } else { self.hands.len() }; }
        open + self.hands.len()
    }
    fn fits(&self, bot: &Bot, desk: &Desk) -> Option<f64> { (!desk.stuffed(bot) || have(bot.bag(), &self.field.seeds) > 0 && !self.full.contains(&bot.id)).then(|| self.field.area.away(bot.at())) }
    fn area(&self) -> Area { self.field.area }
    fn endless(&self) -> bool { self.field.forever }
    fn seen(&mut self, _: &str, id: u64, what: &Seen, now: i64) {
        if let Seen::Nothing { .. } = what { for p in self.plots.iter_mut().filter(|p| p.asked.is_some_and(|a| a.0 == id)) { p.asked = None; } }
        let Seen::Crops { ripe, growing, bare, most } = what else { return };
        for p in self.plots.iter_mut().filter(|p| p.asked.is_some_and(|a| a.0 == id)) {
            (p.ripe, p.growing, p.bare, p.seen, p.asked) = (*ripe, *growing, *bare, Some(now), None);
            p.since = if *ripe == 0 { None } else { p.since.or(Some(now)) };
            // What is bare right after somebody planted all they could stays bare.
            p.dead = if std::mem::take(&mut p.tried) { *bare } else { p.dead.min(*bare) };
        }
        // The first that anybody sees settles it for the whole field.
        if self.field.any && let Some(most) = most {
            if let Some((_, seeds, crop)) = CROPS.iter().find(|c| *c.0 == **most) { (self.field.seeds, self.field.crop) = ((*seeds).into(), (*crop).into()); }
            self.field.any = false;
        }
    }
    fn left(&mut self, bot: &str) { self.hands.remove(bot); }
    fn parts(&self) -> Vec<(String, Area)> { self.hands.iter().filter_map(|(b, h)| Some((b.clone(), self.plots[h.plot?].area))).collect() }

    fn plan(&mut self, desk: &mut Desk, crew: &[String]) -> Plan {
        self.full.retain(|b| desk.bots.get(b).is_some_and(|b| desk.stuffed(b)));
        for p in &mut self.plots {
            if p.by.as_ref().is_some_and(|(b, t)| self.hands.get(b).is_none_or(|h| h.task != *t) && desk.cold(*t)) { p.by = None; p.seen = None; }
            let old = p.seen.is_none_or(|t| desk.now - t > LOOK);
            if (p.by.is_none() || self.field.all) && old && p.asked.is_none_or(|(_, t)| desk.now - t > 40) { p.asked = desk.look(p.area.middle(), Glance::Crops { area: p.area }, p.asked).map(|id| (id, desk.now)); }
        }
        if self.field.any && self.plots.iter().all(|p| p.seen.is_some()) {
            // Nothing grows anywhere. What they have most of is what they were given for it.
            let most = |s: &str| have(&desk.stores.all_free(), s) + crew.iter().map(|b| have(desk.bots[b].bag(), s)).sum::<u32>();
            if let Some((n, (_, seeds, crop))) = CROPS.iter().map(|c| (most(c.1), c)).max_by_key(|(n, _)| *n) && n > 0 { (self.field.seeds, self.field.crop) = ((*seeds).into(), (*crop).into()); self.field.any = false; }
        }
        let mut acts = BTreeMap::new();
        for id in crew {
            if !self.follow(desk, id) && let Some(h) = self.choose(desk, id) { self.hands.insert(id.clone(), h); }
            if let Some(h) = self.hands.get(id) { acts.insert(id.clone(), (h.task, h.act.clone())); }
        }
        let sum = |f: fn(&Plot) -> u32| self.plots.iter().map(f).sum::<u32>();
        let (ripe, growing, bare, dead) = (sum(|p| p.ripe), sum(|p| p.growing), sum(|p| p.bare - p.dead), sum(|p| p.dead));
        let dead = if dead > 0 { format!(". {dead} places where nothing can be planted") } else { String::new() };
        let known = self.plots.iter().all(|p| p.seen.is_some());
        self.bare = bare > 0 && !self.seeds(desk);
        let idle = self.hands.is_empty() && self.plots.iter().all(|p| p.by.is_none());
        let stage = if !known && idle { Stage::Going("looking at the field".into()) }
        else if !idle { Stage::Going(format!("{ripe} ripe, {bare} to plant")) }
        else if ripe > 0 || bare > 0 && !self.bare { Stage::Waiting(if crew.is_empty() && !self.open(desk).is_empty() { desk.nobody("farm") } else { format!("{growing} growing{dead}") }) }
        else if self.bare && !self.field.forever { Stage::Off(format!("harvested, but {bare} places are bare and there are no seeds{}", desk.stores.out_of_reach())) }
        else if self.field.forever { Stage::Waiting(format!("{growing} growing{}{dead}", if self.bare { ", and no seeds for the rest" } else { "" })) }
        else { Stage::Done(format!("harvested and planted, {growing} growing{dead}")) };
        Plan { stage, acts, shoo: vec![] }
    }
}
