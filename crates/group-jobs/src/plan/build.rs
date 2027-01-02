//! One building, many bots. The plan is cut into parts of about the same size, and each part belongs to one bot at a time.
//!
//! A part can start when what is under it stands, so nobody builds in the air or over somebody's head. When all parts are done
//! somebody looks everything over, and what is missing or too much becomes new parts. The same look at the start is how a half
//! finished building is taken up again.

use super::*;
use std::sync::Arc;

#[derive(Clone, Debug)]
pub struct Cut {
    /// About how many blocks a part has.
    pub blocks: usize,
    /// How high a part is at most.
    pub high: i32,
    /// Whether what is beside and below has to stand too, and not only what is right under it.
    pub wide: bool,
    /// How much a bot minds, in blocks to walk: a part next to somebody else's, and each block of height.
    pub apart: f64,
    pub low: f64,
    /// Everybody works on everything, as without a planner. Only there to compare with.
    pub all: bool,
}
impl Default for Cut { fn default() -> Self { Cut { blocks: 48, high: 10, wide: false, apart: 12., low: 2., all: false } } }

/// As much as one bot builds without looking up. About what fits into its bag, with room for its tools.
const ALONE: usize = 1000;
/// From how many blocks on it's no house any more.
const LARGE: usize = 600;
/// How high the parts of several bots are.
const STOREY: i32 = 3;
/// How many bots a building of so many blocks keeps busy: four on a house, more on a hall.
pub fn enough(blocks: usize) -> usize { blocks.div_ceil(100).clamp(2, 4).max(blocks / 250) }
impl Cut {
    /// One bot alone has nobody to share with, and is fastest when it sees all of it. Several get low parts, so that nobody
    /// puts a roof over the place where somebody else still has to go, and three for each two of them. In simulation that
    /// took 31 seconds for a house of 226 blocks and 46 for a cottage. With twice as many it was 48 for the house, for all
    /// the walks in between, and with fewer 57 and more for the cottage, since some ran out of work.
    pub fn for_crew(blocks: usize, bots: usize) -> Cut {
        if bots <= 1 { return Cut { blocks: ALONE, high: 48, ..Cut::default() }; }
        // Of a hall more than half was on hold for the last part of the storey below, so there each of them is half as big.
        let most = if blocks > LARGE { Cut::default().blocks / 2 } else { Cut::default().blocks };
        Cut { blocks: (2 * blocks).div_ceil(3 * bots).clamp(16, most), high: STOREY, ..Cut::default() }
    }
}

#[derive(Clone, Debug)]
struct Part {
    area: Area,
    /// What is still to be placed. None until somebody has looked.
    need: Option<Goods>,
    extra: u32,
    /// Parts that have to stand before this one can start, and those that it can hold on to: for each loose piece of it, any one
    /// of these. An empty list means that it stands on the ground.
    under: Vec<usize>,
    hold: Vec<Vec<usize>>,
    by: Option<(String, Task)>,
    not_before: i64,
    /// How often nobody could get there.
    tries: u32,
    /// How often somebody stood in the way.
    ways: u32,
    /// The least that was left when nobody could get on, to see whether the next one got any further.
    last: u32,
    asked: Option<(u64, i64)>,
    /// Only this one can do it, or even see it: what it has put there itself to stand on.
    only: Option<String>,
    /// How many of those are only things that lie around. Everybody sees those, and can pick them up.
    lying: u32,
    /// Who has said what is there. Its own steps count as something that has to go, and nobody else can see them.
    saw: Option<String>,
    /// The steps that somebody takes away while others take theirs, and where it touches nothing meanwhile.
    zone: Option<(Vec<Area>, Vec<Pos>)>,
    /// Who found no way there. The next one may come from another side.
    no: Vec<String>,
    /// To somebody who stands right there, once the one on its way has let go of it.
    promised: Option<(String, i64)>,
}
fn along(p: Pos, axis: usize) -> i32 { [p.x, p.y, p.z][axis] }
fn along_mut(p: &mut Pos, axis: usize) -> &mut i32 { match axis { 0 => &mut p.x, 1 => &mut p.y, _ => &mut p.z } }

impl Part {
    /// Nothing is missing any more, but something that they climbed on may still be there.
    fn stands_whole(&self) -> bool { self.by.is_none() && self.need.as_ref().is_some_and(|n| n.is_empty()) }
    fn done(&self) -> bool { self.extra == 0 && self.need.as_ref().is_some_and(|n| n.is_empty()) }
}

/// When one last went to get back what they have climbed on, and whether that was for want of dirt or because it had nothing else to do.
#[derive(Clone, Copy, Default)]
struct Back { at: i64, short: bool, low: bool }

/// What a bot of the crew is on.
struct Hand { task: Task, act: Act, part: Option<usize>, chest: bool }

pub struct Build {
    site: Arc<Site>,
    cut: Cut,
    parts: Vec<Part>,
    hands: BTreeMap<String, Hand>,
    crew: BTreeSet<String>,
    /// The last look round: which round this is, and none before it.
    round: u32,
    /// Tiles of this round that touch have been put together.
    joined: bool,
    /// Whether anybody had anything to do in this round.
    worked: bool,
    /// Whether somebody went through there since the last look at all of it, and how often it was looked over again for that.
    passed: bool,
    again: u32,
    /// Everything is built that can be, and this is what for ever is missing.
    waiting: bool,
    /// What was missing then. When there is less of that, it's worth trying again where nobody could get on.
    short: Goods,
    /// Since when there has been less.
    better: Option<i64>,
    /// Parts hold on to each other in a circle, so somebody has to begin with what can be done.
    loose: bool,
    /// Bots that have run out of what comes next. Only counts when everybody works on everything.
    out: BTreeSet<String>,
    /// Bots that stand in the way, with the tick on which that was said.
    way: Vec<(String, i64)>,
    /// Who stood in the way last, where, and when.
    blocked: Option<(String, Pos, i64)>,
    /// Since when it waits, to try once more now and then where nobody could get on.
    since: i64,
    /// Gets no part now, so that it goes out of the way.
    leaves: Option<String>,
    /// Since when everybody has been told to come out of it, before it's looked over.
    out_since: Option<i64>,
    /// Who has built since the last time that everybody was asked what is left of its scaffolding.
    climbed: BTreeSet<String>,
    /// Of those, who couldn't be asked any more.
    gone: BTreeSet<String>,
    /// Who has worked on it, and may still carry some of its material when it's done.
    helped: BTreeSet<String>,
    /// Whether everybody has taken its own steps away before the first look.
    swept: bool,
    /// Whether all of a big build has been looked at for gaps before they take away what they climbed on. On their way somebody had opened walls that were
    /// done, and that came to light only after they had cleared up. So they climbed up to those eight again, and cleared up once more.
    fills: bool,
    /// Whether they began with that while the last of it was still being built, so that it has to be done once more.
    early: bool,
    /// Each knows only its own steps, and alone those are no stairs. So all of them are asked, and the one that is highest takes
    /// away everybody's, down from room to room. The others stay where they are: there are no stairs down from a roof, and looking for
    /// a way they dug through it.
    gathers: bool,
    steps: BTreeSet<Pos>,
    keeper: Option<String>,
    /// Who took part in that, when, and how often they shared it out.
    sharers: Vec<String>,
    /// Who found no way to the last steps. In a tower that had been closed by then one climbed up inside for those that hung on its
    /// outside, again and again, and the other three stood out there with nothing to do.
    failed: BTreeSet<String>,
    shared_at: i64,
    shared: u32,
    /// How many were left when they were shared out last.
    shared_with: u32,
    /// What they have taken to climb with, which may be nothing that the building is made of.
    lent: BTreeSet<Item>,
    /// Since when they bring that back.
    tidy: Option<i64>,
    /// Who went to pick up what lies about, or to get its own steps back.
    back: BTreeMap<String, Back>,
    /// Who has had nothing to do, and since when.
    idle: BTreeMap<String, i64>,
    /// Whether somebody has walked through a big build with that since the last look at it.
    brought: bool,
}

/// How often it is looked over before the planner says that something keeps going wrong.
const ROUNDS: u32 = 8;
/// Nobody could get there this often: leave it out.
const TRIES: u32 = 4;
/// That often somebody in the way counts as one of those.
const WAYS: u32 = 4;
/// Blocks to climb and bridge with.
pub const SCAFFOLD: &str = "dirt";
const SCAFFOLD_MOST: u32 = 64;
const SCAFFOLD_LEAST: u32 = 12;
/// With so much of it again one goes on building. It doesn't look for the last of them longer than this, and goes again only so long after that.
/// One at a time: three of them went for the same steps, and only one still built.
const ENOUGH_BACK: u32 = 32;
const LONGEST_BACK: i64 = 800;
const BACK_AGAIN: i64 = 2000;
/// So long it stays where it is when there's nothing to do for a moment. Then it picks up what lies about: after five minutes that is gone.
const IDLE: i64 = 200;
/// Of so many blocks there is no more than one left to build.
const NEARLY: usize = 12;
const GROUND_FLOOR: i32 = 2;
/// What else will do, where there is more of it than the building still needs. Baritone climbs with these too.
const INSTEAD: [&str; 3] = ["cobblestone", "stone", "netherrack"];
/// The way to a pile of steps takes as long as so many of them. The last six at a castle were in the tips of two towers and in a room, and one went
/// for all of them while the other three stood there.
const THE_WAY_THERE: usize = 5;
/// For fewer steps than this nobody else sets out to take them down. But whoever still stands on one has to come down from it.
const ENOUGH_STEPS: usize = 6;
/// With so many left while others have nothing to do they are shared out again. So long after the last time, and so often.
const SHARE_AGAIN: u32 = 15;
/// Further than anybody has to go in a castle, for one that couldn't climb up there.
const NO_DIRT: f64 = 60.;
const SHARE_AFTER: i64 = 800;
const SHARES: u32 = 30;
/// A storey to clear up is at least this high.
const HIGH_SLICE: i32 = 6;
/// So long those further up let the others pass who go further down. They'd take the stairs away under them.
const LET_PASS: i64 = 160;
/// How much longer the way of the other one has to be.
const SPARES: f64 = 16.;
const PROMISED: i64 = 100;
/// And in a slice narrower than this it has no stairs of its own. At a keep one dug its way down through a wall.
const WIDE_SLICE: i32 = 8;
/// Ticks between looks into a chest that somebody may have filled.
const LOOK_IN: i64 = 600;
/// And between tries where nobody could get on.
const AGAIN: i64 = 600;
/// Two things further apart than this are two parts, however small.
const APART: i32 = 8;
/// A part longer than this can't be seen from one place.
const LONGEST: i32 = 48;
/// Whoever has built itself in digs its way out, and leaves a hole. So nobody looks it over before all of them are outside, or
/// for this long: one that can't get out isn't to hold up the rest.
const COME_OUT: i64 = 600;
/// What is left over goes back into a chest at the end, but nobody waits longer than this for that.
const TIDY: i64 = 600;
/// So often nobody has said what is there.
const NO_ANSWER: u32 = 6;

impl Build {
    pub fn new(site: Arc<Site>, cut: Cut) -> Build {
        let parts = if cut.all { vec![Part { area: site.area, need: None, extra: 0, under: vec![], hold: vec![], by: None, not_before: 0, tries: 0, ways: 0, last: u32::MAX, asked: None, only: None, lying: 0, saw: None, zone: None, no: vec![], promised: None }] } else { split(&site, &cut) };
        Build { fills: false, early: false, site, cut, parts, hands: BTreeMap::new(), crew: BTreeSet::new(), round: 0, joined: false, worked: false, passed: false, again: 0, waiting: false, short: Goods::new(), better: None, loose: false, out: BTreeSet::new(), way: vec![], blocked: None, since: 0, leaves: None, out_since: None, climbed: BTreeSet::new(), gone: BTreeSet::new(), swept: false, gathers: false, steps: BTreeSet::new(), keeper: None, sharers: vec![], failed: BTreeSet::new(), shared_at: 0, shared: 0, shared_with: u32::MAX, back: BTreeMap::new(), idle: BTreeMap::new(), brought: false, lent: BTreeSet::new(), helped: BTreeSet::new(), tidy: None }
    }
    pub fn part_count(&self) -> usize { self.parts.len() }
    /// Whether it is as good as it gets: done, out of something that nobody has, or out of reach.
    /// For what nobody has nobody needs to go there. What lies there may be what they climbed on, and that the next round takes. A keep lacked one
    /// cobblestone, they stood on twenty of those, and tried three times to do without before they took them away.
    fn settled(&self, i: usize, got: &Goods) -> bool { let p = &self.parts[i]; p.done() || p.tries >= TRIES || p.need.as_ref().is_some_and(|n| (p.extra == 0 || self.round == 0 && !self.swept && !n.is_empty()) && both(n, got).is_empty()) }
    /// Whether others can go on with what comes on top of it: all of it is there, and at most somebody still takes away what it
    /// has climbed on.
    fn stands(&self, i: usize, got: &Goods) -> bool { self.settled(i, got) || self.round == 0 && self.parts[i].need.as_ref().is_some_and(|n| both(n, got).is_empty()) }
    fn ready(&self, i: usize, got: &Goods) -> bool {
        let p = &self.parts[i];
        let holds = |h: &Vec<usize>| h.is_empty() || h.iter().any(|u| self.stands(*u, got));
        p.under.iter().all(|u| self.stands(*u, got)) && (p.hold.iter().all(holds) || self.loose)
    }
    fn open(&self, now: i64, got: &Goods) -> Vec<usize> { if self.round > 0 && !self.joined { return vec![]; } (0..self.parts.len()).filter(|i| { let p = &self.parts[*i]; p.need.is_some() && (self.cut.all || p.by.is_none()) && p.not_before <= now && !self.settled(*i, got) && self.ready(*i, got) && !self.waits_its_turn(p) }).collect() }
    /// On the way to its own steps one opens a wall and closes it again. At a big build all four went to close the same holes, over
    /// the steps that another was just taking away, and it had no end. So there they go up one after the other.
    fn waits_its_turn(&self, p: &Part) -> bool { self.site.want.len() > LARGE && self.alone(p) && self.parts.iter().any(|q| q.by.is_some() && self.alone(q)) }
    fn alone(&self, p: &Part) -> bool { p.only.is_some() && p.area == self.site.area && p.zone.is_none() }
    /// Everything that there is for this building: in chests, and in the bags of those who are on it or free.
    fn got(&self, desk: &Desk) -> Goods {
        let mut g = desk.stores.all_free();
        for b in desk.bots.values().filter(|b| b.here() && desk.may(b) && (b.job.is_none() || self.crew.contains(&b.id))) { plus(&mut g, b.bag()); }
        // Nobody has looked in some chest, so there may be anything.
        if desk.stores.unknown() { for p in &self.parts { if let Some(n) = &p.need { plus(&mut g, n); } } }
        g
    }
    /// Whether this one is there and may still work here, also when it has nothing to do at the moment.
    fn near(&self, desk: &Desk, id: &str) -> bool { desk.bots.get(id).is_some_and(|b| b.here() && desk.may(b) && (b.job.is_none() || self.crew.contains(id))) }
    fn need_all(&self) -> Goods { let mut g = Goods::new(); for p in &self.parts { if let Some(n) = &p.need { plus(&mut g, n); } } g }
    /// Whether some of this is the building's, or was only borrowed.
    fn ours(&self, bag: &Goods) -> bool { self.site.want.values().chain(&self.lent).any(|w| have(bag, w) > 0) }
    /// Whether it gets away from there without breaking anything, now that all steps are gone. One on the third floor of a keep had some bricks left,
    /// and dug its way down to the chest with them through a wall that was done.
    fn gets_down(&self, at: Pos) -> bool { !self.big() || self.site.want.keys().map(|p| p.y).min().is_none_or(|y| at.y <= y + 1) }
    /// Whoever has helped here and still carries something of it, if there is a chest for that.
    fn laden<'a>(&'a self, desk: &'a Desk) -> impl Iterator<Item = &'a String> { self.helped.iter().filter(|b| self.near(desk, b) && self.gets_down(desk.bots[*b].at()) && self.ours(desk.bots[*b].bag()) && desk.stores.put(desk.bots[*b].at()).is_some()) }
    /// What nobody has. That goes for something to climb with too, once there is a part that nobody can get to.
    fn missing(&self, got: &Goods) -> Goods {
        let mut g = without(&self.need_all(), got);
        if have(got, SCAFFOLD) < SCAFFOLD_LEAST && self.parts.iter().any(|p| p.only.is_none() && !p.done() && p.tries >= TRIES) { g.entry(SCAFFOLD.into()).or_insert(SCAFFOLD_MOST); }
        g
    }
    fn drop_part(&mut self, bot: &str) { for p in self.parts.iter_mut().filter(|p| p.promised.is_none() && p.by.as_ref().is_some_and(|b| b.0 == bot)) { p.by = None; } }
    fn is_for(&self, i: usize, bot: &str) -> bool { self.parts[i].promised.as_ref().is_none_or(|p| p.0 == bot) }

    /// Settles what a bot has just finished, or says that it goes on.
    fn follow(&mut self, desk: &mut Desk, id: &str) -> bool {
        let Some(h) = self.hands.get(id) else { return false };
        let b = &desk.bots[id];
        let on = b.on(h.task);
        let r = b.state.as_ref().map(|s| s.report.clone()).unwrap_or_default();
        let part = h.part;
        // Still at it with nothing to do: it has only just heard of it and hasn't looked yet.
        // One that couldn't even start hasn't either.
        let blank = matches!(r.how, How::Going | How::Stuck(Why::NoWay | Why::Plan)) && r.need.is_empty() && r.extra == 0;
        if let (Some(i), false) = (part, h.chest) && r.task == h.task && !self.cut.all && !blank {
            let p = &mut self.parts[i];
            // One that only takes away what it has climbed on leaves what is missing to all of them, see `seen`.
            if p.only.is_some() && !r.need.is_empty() { self.worked = true; }
            p.need = Some(if p.only.is_some() { Goods::new() } else { r.need.clone() });
            p.extra = if self.fills && self.round == 0 && !self.swept { 0 } else { r.extra };
        }
        if matches!(on, On::NotYet | On::Going) { return true; }
        let (task, chest) = (h.task, h.chest);
        self.hands.remove(id);
        if chest {
            desk.stores.forget(task);
            // It keeps its part, and builds next. Unless it couldn't get to the chest.
            if matches!(on, On::Dropped | On::Stuck(Why::NoWay)) && let Some(i) = part { self.parts[i].by = None; }
            return false;
        }
        let Some(i) = part else { return false };
        if self.cut.all {
            if r.task == task { self.parts[i].need = Some(r.need); self.parts[i].extra = r.extra; }
            if on == On::Stuck(Why::Out) { self.out.insert(id.into()); }
            return false;
        }
        let others = desk.bots.keys().any(|b| b != id && self.near(desk, b) && !self.parts[i].no.contains(b));
        let p = &mut self.parts[i];
        // Whoever dropped it may have an order for it on the way, so it's free only when `cold` says so.
        if on == On::Dropped { return false; }
        p.by = None;
        match on {
            On::Stuck(Why::InTheWay { who, at }) => {
                self.blocked = Some((who.clone(), at, desk.now));
                p.not_before = desk.now + 40 + (task % 5) as i64 * 20;
                // Whoever stands there may have no way out itself. Outside a keep one did, and the other three waited for it until the end.
                p.ways += 1;
                if p.ways % WAYS == 0 { p.tries += 1; }
                // Two in one place, each in the way of the other: one has to leave, or they stand there whatever part they get.
                if self.crew.contains(&who) && self.way.iter().any(|w| w.0 == id) { self.leaves = Some(id.into()); }
                self.way.push((who, desk.now));
            }
            // Some of it may only be possible once the part beside it stands. Running out counts too when nothing got better since
            // the last time: whoever has to break glass to get out again would fetch new glass for ever.
            // All of it stands, but for what it has climbed on. Going down for that after each part they dug their way up again
            // through the walls, so at a big build all of that goes at the end.
            On::Stuck(Why::NoWay) if self.round == 0 && p.only.is_none() && self.site.want.len() > LARGE && r.need.is_empty() => p.tries = TRIES,
            On::Stuck(why) if why == Why::NoWay || why == Why::Out && !desk.stores.unknown() => {
                // Somebody high up on a flagpole was asked four times for the one on the other tower, and the other three stood there.
                if why == Why::NoWay && p.only.is_some() { self.failed.insert(id.into()); }
                if why == Why::NoWay { p.not_before = desk.now + if others { 40 } else { 200 }; p.no.push(id.into()); }
                let left = total(&r.need) + r.extra;
                if left >= p.last { p.tries += 1; }
                p.last = p.last.min(left);
            }
            _ => {}
        }
        false
    }

    /// A part of somebody who is still on the way up to it, for one who stands right there and has what it takes. Two stood on a
    /// roof with nothing to do while the other two climbed up to the last of it from the ground.
    fn nearer(&self, desk: &Desk, id: &str) -> Option<usize> {
        if self.round > 0 || self.cut.all { return None; }
        let b = &desk.bots[id];
        self.parts.iter().enumerate().filter(|(_, p)| p.promised.is_none() && p.only.is_none() && p.zone.is_none() && p.extra == 0 && !p.no.iter().any(|b| b == id)).filter_map(|(i, p)| {
            let (other, need) = (p.by.as_ref().filter(|o| o.0 != id)?, p.need.as_ref().filter(|n| total(n) > 0 && without(n, b.bag()).is_empty())?);
            let to = p.area.middle();
            let way = |from: Pos| from.far(to) + 2. * f64::from((p.area.min.y - from.y).max(0));
            let spares = way(desk.bots.get(&other.0)?.at()) - way(b.at());
            (spares > SPARES && !need.is_empty()).then_some((i, spares))
        }).max_by(|a, b| a.1.total_cmp(&b.1)).map(|n| n.0)
    }
    /// Work for a bot that has none.
    fn choose(&mut self, desk: &mut Desk, id: &str, crew: usize) -> Option<Hand> {
        let got = self.got(desk);
        let b = &desk.bots[id];
        if !desk.may(b) || self.fits(b, desk).is_none() || self.leaves.take_if(|l| l == id).is_some() { self.drop_part(id); return None; }
        let (here, bag, room) = (b.at(), b.bag().clone(), b.room());
        let open = self.open(desk.now, &got);
        let mine = self.parts.iter().position(|p| p.by.as_ref().is_some_and(|b| b.0 == id)).filter(|i| !self.settled(*i, &got) && self.is_for(*i, id));
        if mine.is_none() {
            self.drop_part(id);
            // What it has climbed on somewhere else is still there, and only it knows which that is.
            if desk.called.contains(id) && !self.calls().iter().any(|b| b == id) { return None; }
        }
        let free = desk.stores.all_free();
        let held: Vec<Area> = self.parts.iter().filter(|p| p.by.as_ref().is_some_and(|b| b.0 != id)).map(|p| p.area).collect();
        let pick = mine.or_else(|| open.into_iter().filter(|i| {
            // Something that this bot can do: with what it has or can fetch.
            let p = &self.parts[*i];
            if p.only.as_ref().is_some_and(|b| b != id) || !self.is_for(*i, id) { return false; }
            if p.only.is_none() && p.no.iter().any(|b| b == id) && desk.bots.keys().any(|b| self.near(desk, b) && !p.no.contains(b)) { return false; }
            if self.better_off(desk, *i, id) { return false; }
            p.extra > 0 || desk.stores.unknown() || p.need.as_ref().is_some_and(|n| !both(n, &bag).is_empty() || !both(n, &free).is_empty())
        }).min_by(|a, b| {
            let score = |i: usize| {
                let p = &self.parts[i];
                let need = p.need.clone().unwrap_or_default();
                let close = held.iter().filter(|h| h.grow(1, 1, 1).meets(&p.area)).count() as f64;
                let lacks = !without(&need, &bag).is_empty();
                here.far(p.area.middle()) + self.cut.low * f64::from(p.area.min.y - self.site.area.min.y) + self.cut.apart * close + if lacks { 15. } else { 0. }
            };
            score(*a).total_cmp(&score(*b))
        }));
        if let (None, Some(i)) = (pick, self.nearer(desk, id)) {
            let p = &mut self.parts[i];
            p.promised = Some((id.into(), desk.now));
            if let Some((other, _)) = &p.by && let Some(h) = self.hands.remove(other) { desk.stores.forget(h.task); }
        }
        let Some(i) = pick else {
            // Nothing for it here. What it still has of the material goes back when somebody else has to do what that is for. But only then: for the last
            // hundred blocks of a keep they went down to the chest with all that they had after each small part, and up again. Of a part that lacks
            // something whoever has it does the rest as soon as it's free.
            if desk.now - *self.idle.entry(id.into()).or_insert(desk.now) > IDLE {
                if self.may_go_back(desk, id, false) { return Some(self.goes_back(desk, id, false)); }
                // What it has picked up is for those who have none.
                if self.gets_down(here) && (self.round > 0 || !self.swept) && self.big() && have(&bag, SCAFFOLD) > SCAFFOLD_LEAST && have(&free, SCAFFOLD) == 0
                    && self.hands.iter().any(|(b, h)| b != id && h.part.is_some_and(|i| desk.bots.get(b).is_some_and(|b| have(b.bag(), SCAFFOLD) < self.climb(i, b.at()))))
                    && let Some(c) = desk.stores.put(here) {
                    let mut keep = without(&bag, &Goods::from([(SCAFFOLD.into(), have(&bag, SCAFFOLD))]));
                    keep.insert(super::fish::ROD.into(), MINE);
                    return Some(Hand { task: desk.task(), act: Act::Put { chest: c, keep }, part: None, chest: true });
                }
            }
            let wanted = self.parts.iter().enumerate().any(|(i, p)| (p.only.as_ref().is_some_and(|b| b != id) || !self.is_for(i, id) || p.no.iter().any(|b| b == id))
                && p.need.as_ref().is_some_and(|n| n.iter().any(|(k, n)| have(&bag, k) > 0 && *n > have(&free, k) + p.by.as_ref().and_then(|o| desk.bots.get(&o.0)).map_or(0, |b| have(b.bag(), k)))));
            if (wanted || self.tidy.is_some() && self.gets_down(here)) && self.ours(&bag) && let Some(c) = desk.stores.put(here) { self.brought |= self.tidy.is_some(); return Some(Hand { task: desk.task(), act: Act::Put { chest: c, keep: Goods::from([(super::fish::ROD.into(), MINE)]) }, part: None, chest: true }); }
            // Has somebody filled the chest? Only a look: what it took along would be counted twice for a moment.
            if self.waiting && let Some((c, t)) = desk.stores.stalest() && desk.now - t > LOOK_IN { let task = desk.task(); desk.stores.book(c, task, Goods::new()); return Some(Hand { task, act: Act::Take { chest: c, goods: Goods::new() }, part: None, chest: true }); }
            return None;
        };
        let need = self.parts[i].need.clone().unwrap_or_default();
        let task = desk.task();
        self.idle.remove(id);
        let climb = self.climb(i, here);
        if self.may_go_back(desk, id, true) && have(&free, SCAFFOLD) == 0 && !desk.stores.unknown() && INSTEAD.iter().fold(have(&bag, SCAFFOLD), |n, k| n + have(&bag, k).saturating_sub(have(&need, k))) < climb {
            self.drop_part(id);
            return Some(self.goes_back(desk, id, true));
        }
        let mut lacks = without(&need, &bag);
        // Without anything to climb with, some of it can't be reached.
        if room == 0 {}
        else if have(&bag, SCAFFOLD) < climb && have(&free, SCAFFOLD) > 0 { lacks.insert(SCAFFOLD.into(), SCAFFOLD_MOST - have(&bag, SCAFFOLD)); }
        // There may be no dirt at all. Who can't climb goes up through the finished house. On the way to the chest anyway, or when it's
        // looked over and nothing may be broken any more.
        else if !self.cut.all && (self.round > 0 || !lacks.is_empty()) && INSTEAD.iter().fold(have(&bag, SCAFFOLD), |n, k| n + have(&bag, k).saturating_sub(have(&need, k))) < SCAFFOLD_LEAST {
            let all = self.need_all();
            if let Some(k) = INSTEAD.iter().find(|k| have(&free, k) >= have(&all, k) + SCAFFOLD_LEAST) { *lacks.entry((*k).into()).or_default() += SCAFFOLD_LEAST; self.lent.insert((*k).into()); }
        }
        let shop = if self.cut.all { self.out.remove(id) || both(&need, &bag).is_empty() } else { true };
        // What it needs doesn't all fit in, so it builds with what it has and comes back for the rest.
        let full = room < 4 && !both(&need, &bag).is_empty();
        if shop && !lacks.is_empty() {
            // A bag full of other things first.
            if room < 4 && let Some(c) = desk.stores.put(here) {
                let mut keep = both(&self.need_all(), &bag);
                keep.insert(super::fish::ROD.into(), MINE);
                if have(&bag, SCAFFOLD) > 0 { keep.insert(SCAFFOLD.into(), SCAFFOLD_MOST); }
                if without(&bag, &keep).values().sum::<u32>() > 0 { self.parts[i].by = Some((id.into(), task)); return Some(Hand { task, act: Act::Put { chest: c, keep }, part: Some(i), chest: true }); }
            }
            // Fetch for this part, and while it's there for the next ones too: a fair share, and no more than fits.
            let mut want = if self.cut.all { Goods::new() } else { lacks.clone() };
            let mut slots = i64::from(room) - 3 - want.values().map(|n| i64::from(n.div_ceil(64))).sum::<i64>();
            let share = if self.cut.all { need.clone() } else { without(&self.need_all(), &need) };
            for (k, n) in &share {
                let fair = n.div_ceil(crew as u32).saturating_sub(have(&bag, k).saturating_sub(if self.cut.all { 0 } else { have(&need, k) }));
                let n = fair.min(slots.max(0) as u32 * 64);
                if n > 0 { *want.entry(k.clone()).or_default() += n; slots -= i64::from(n.div_ceil(64)); }
            }
            let dirt = SCAFFOLD_MOST.saturating_sub(have(&bag, SCAFFOLD));
            if dirt > 16 { want.insert(SCAFFOLD.into(), dirt); }
            if !full && (!both(&lacks, &free).is_empty() || desk.stores.unknown()) && let Some((c, goods)) = desk.stores.find(&lacks, here).map(|(c, _)| (c, desk.stores.free(c, None).map_or(want.clone(), |f| both(&want, &f)))) {
                desk.stores.book(c, task, goods.clone());
                self.helped.insert(id.into());
                self.parts[i].by = Some((id.into(), task));
                return Some(Hand { task, act: Act::Take { chest: c, goods }, part: Some(i), chest: true });
            }
        }
        self.parts[i].by = Some((id.into(), task));
        self.worked = true;
        self.climbed.insert(id.into());
        self.helped.insert(id.into());
        Some(Hand { task, act: Act::Build { site: self.site.clone(), area: self.parts[i].area, off: vec![], leave: false, steps: if let Some((_, steps)) = &self.parts[i].zone { steps.clone() } else if self.keeper.as_deref() == Some(id) && self.alone(&self.parts[i]) { self.steps.iter().copied().collect() } else { vec![] } }, part: Some(i), chest: false })
    }

    /// Out of dirt a bot walked across a castle to places that it couldn't climb up to, and back again, while two hundred steps stood about where
    /// everything was done. So it gets its own back from there. What isn't done yet is none of its business then.
    fn unfinished(&self) -> Vec<Area> { self.parts.iter().filter(|p| !p.stands_whole()).map(|p| p.area).collect() }
    /// Nearly all of it lies on the ground floor, a hundred at a time at a castle, and after five minutes it's gone. Who has picked that up and still
    /// has no dirt takes its steps away up there.
    fn may_go_back(&self, desk: &Desk, id: &str, short: bool) -> bool {
        self.round == 0 && !self.swept && self.big() && !self.cut.all && self.climbed.contains(id) && self.back.get(id).is_none_or(|b| desk.now - b.at > BACK_AGAIN || short && b.short && b.low)
            && !self.hands.values().any(Self::gets_steps_back) && self.parts.iter().any(Part::stands_whole)
    }
    fn goes_back(&mut self, desk: &mut Desk, id: &str, short: bool) -> Hand {
        let low = !self.back.get(id).is_some_and(|b| short && b.short && b.low && desk.now - b.at <= BACK_AGAIN);
        self.back.insert(id.into(), Back { at: desk.now, short, low });
        let mut area = self.site.area;
        if low { area.max.y = area.max.y.min(self.site.want.keys().map(|p| p.y).min().unwrap_or(area.min.y) + GROUND_FLOOR); }
        Hand { task: desk.task(), act: Act::Build { site: self.site.clone(), area, off: self.unfinished(), leave: false, steps: vec![] }, part: None, chest: false }
    }
    /// Whether only single blocks here and there are left to place. In the later rounds no step is left to climb up on either.
    fn fills_gaps(&self) -> bool { self.big() && !self.cut.all && (self.round > 0 || self.fills && !self.swept) }
    /// Whether this one couldn't climb up there, and another that has nothing to do could, with all that goes there in its bag.
    fn better_off(&self, desk: &Desk, i: usize, id: &str) -> bool {
        let could = |b: &Bot| have(b.bag(), SCAFFOLD) >= self.climb(i, b.at());
        let p = &self.parts[i];
        self.fills_gaps() && p.only.is_none() && !could(&desk.bots[id])
            && p.need.as_ref().is_some_and(|n| desk.bots.values().any(|b| b.id != id && self.crew.contains(&b.id) && !self.hands.contains_key(&b.id) && self.near(desk, &b.id) && self.fits(b, desk).is_some() && self.is_for(i, &b.id) && !p.no.contains(&b.id) && could(b) && without(n, b.bag()).is_empty()))
    }
    /// How much dirt it should have before it goes there. For the last two blocks of a castle one with two dirt dug stairs up through a wall that was
    /// done, eleven blocks of it, while another stood by with twenty-five. Before that, the steps of all of them are still on the way up.
    fn climb(&self, i: usize, from: Pos) -> u32 {
        if !self.fills_gaps() { return SCAFFOLD_LEAST; }
        SCAFFOLD_LEAST.max((self.parts[i].area.min.y - from.y + 4).clamp(0, ENOUGH_BACK as i32 - 4) as u32)
    }
    fn gets_steps_back(h: &Hand) -> bool { h.part.is_none() && matches!(h.act, Act::Build { .. }) }

    /// Tiles where something is wrong become one part if they touch. Whoever climbs up to clear one of them puts scaffolding in
    /// the next, and two bots would go on clearing away each other's for a long time.
    fn join(&mut self) {
        self.joined = true;
        let mut out: Vec<Part> = vec![];
        let mut own: Vec<Part> = vec![];
        for mut p in std::mem::take(&mut self.parts) {
            if p.done() { continue; }
            // At a castle the one who had looked picked up all that lay around, for more than a minute, and the other three stood there.
            if p.lying > 0 && p.lying == p.extra && p.need.as_ref().is_some_and(|n| n.is_empty()) { own.push(p); continue; }
            // Nothing is missing, and something has to go: that may be what the one who says so has climbed on, so it's for that one.
            // To anybody else it would be ground, and nothing to do.
            if p.saw.is_some() && p.need.as_ref().is_some_and(|n| n.is_empty()) { p.only = p.saw.clone(); own.push(p); continue; }
            while let Some(i) = out.iter().position(|q| q.area.grow(1, 0, 0).meets(&p.area)) {
                let q = out.swap_remove(i);
                p.area = Area::round([p.area.min, p.area.max, q.area.min, q.area.max]).expect("two boxes");
                p.extra += q.extra;
                if let (Some(a), Some(b)) = (&mut p.need, &q.need) { plus(a, b); }
            }
            out.push(p);
        }
        // One box round two of them can hold a tile of somebody's own. Two bots in one place is worse than a look more.
        let n = own.len();
        own.retain(|p| !out.iter().any(|q| q.area.meets(&p.area)));
        self.worked |= own.len() < n;
        out.extend(own);
        self.parts = out;
    }
    /// At the end of a castle there is only the tip of a tower to build, and one at a time can do that. The other three stood there for three minutes
    /// while there were thirty gaps to fill further down. So whoever has nothing to do begins with those, but not where the others still build.
    fn fills_early(&mut self, desk: &mut Desk, got: &Goods) {
        if self.fills || self.round > 0 || self.cut.all || self.swept || !self.big() || self.climbed.len() < 2 { return; }
        let left = total(&self.need_all()) as usize;
        if left == 0 || left * NEARLY > self.site.want.len() || self.parts.iter().any(|p| p.need.is_none()) || !self.open(desk.now, got).is_empty() { return; }
        let idle = self.crew.iter().filter(|b| !self.hands.contains_key(*b) && self.idle.get(*b).is_some_and(|t| desk.now - t > IDLE)).count();
        if idle < 2 { return; }
        let keeps: Vec<usize> = (0..self.parts.len()).filter(|i| self.parts[*i].by.is_some() || !self.stands(*i, got)).collect();
        let now = |i: &usize| keeps.iter().position(|k| k == i);
        let mut parts: Vec<Part> = keeps.iter().map(|i| {
            let mut p = self.parts[*i].clone();
            p.under = p.under.iter().filter_map(now).collect();
            p.hold = p.hold.iter().map(|h| h.iter().map(now).collect::<Option<Vec<usize>>>().unwrap_or_default()).collect();
            p
        }).collect();
        for h in self.hands.values_mut() { h.part = h.part.and_then(|i| now(&i)); }
        let built: Vec<Area> = parts.iter().map(|p| p.area).collect();
        parts.extend(tiles(&self.site, false).into_iter().filter_map(|mut t| {
            for a in built.iter().filter(|a| a.min.x <= t.area.max.x && a.max.x >= t.area.min.x && a.min.z <= t.area.max.z && a.max.z >= t.area.min.z) { t.area.max.y = t.area.max.y.min(a.min.y - 1); }
            (t.area.max.y >= t.area.min.y).then_some(t)
        }));
        self.parts = parts;
        (self.fills, self.early) = (true, true);
    }
    /// What is left is for whoever looked at it, and that was always the same one: the nearest. When it has found no way there before, all of them
    /// say where their steps are, and somebody else takes them.
    fn passes_on(&mut self, desk: &Desk) -> bool {
        let left: Vec<&Part> = self.parts.iter().filter(|p| !p.done()).collect();
        if self.site.want.len() <= LARGE || left.is_empty() || !left.iter().all(|p| p.only.is_some()) || !left.iter().any(|p| p.only.as_ref().is_some_and(|b| self.failed.contains(b))) { return false; }
        let all: BTreeSet<String> = self.sharers.iter().chain(&self.helped).filter(|b| self.near(desk, b)).cloned().collect();
        if all.iter().all(|b| self.failed.contains(b)) { self.failed.clear(); return false; }
        self.climbed.extend(all);
        self.climbed.extend(self.parts.iter().filter_map(|p| p.only.clone()));
        self.sweep(desk);
        (self.gathers, self.steps) = (true, BTreeSet::new());
        for p in &mut self.parts { p.tries = TRIES - 1; }
        true
    }
    /// Everybody who has climbed takes away what is left of that, all of them at once. Nobody else sees which dirt beside it was
    /// put there to climb on. Says whether there is somebody to ask.
    fn sweep(&mut self, desk: &Desk) -> bool {
        let (climbed, away): (Vec<String>, Vec<String>) = std::mem::take(&mut self.climbed).into_iter().partition(|b| desk.bots.get(b).is_some_and(|b| b.here()));
        for b in &climbed { self.gone.remove(b); }
        self.gone.extend(away);
        if climbed.is_empty() { return false; }
        self.parts = climbed.into_iter().map(|b| Part { area: self.site.area, need: None, extra: 0, under: vec![], hold: vec![], by: None, not_before: 0, tries: 0, ways: 0, last: u32::MAX, asked: None, only: Some(b), lying: 0, saw: None, zone: None, no: vec![], promised: None }).collect();
        self.joined = true;
        true
    }
    /// The parts are about to be others, and a hand knows its own by the number only. One that was still at work got the number of
    /// a part that wasn't there any more, and that took the whole controller down.
    fn let_go(&mut self, desk: &mut Desk) {
        for h in self.hands.values().filter(|h| h.part.is_some()) { desk.stores.forget(h.task); }
        self.hands.retain(|_, h| h.part.is_none());
        for p in &mut self.parts { p.by = None; }
    }
    /// Whether somebody is on its way through there who has no part in it. Whoever goes through a door leaves it open.
    fn passes(&self, desk: &Desk) -> bool {
        self.site.want.values().any(|b| b.ends_with("_door") || b.ends_with("_gate")) && desk.bots.values().any(|b| b.here() && self.site.area.grow(1, 2, 1).has(b.at())
            && matches!(&b.order, Some(o) if matches!(o.act, Act::Go { .. }) && matches!(b.on(o.task), On::NotYet | On::Going)))
    }
    /// Steps that touch each other are one way down. Two shared one in the stairwell of a keep: one stood on top of it, the other took it
    /// out from below, and then neither could take the rest. And how much work each of them is.
    fn piles(&self) -> Vec<(Area, usize)> {
        let mut left: BTreeSet<(i32, i32, i32)> = self.steps.iter().map(|s| (s.x, s.y, s.z)).collect();
        let mut piles = vec![];
        while let Some(first) = left.pop_first() {
            let mut seen = vec![first];
            let mut i = 0;
            while i < seen.len() {
                let (x, y, z) = seen[i];
                for (dx, dy, dz) in (0..27).map(|n| (n % 3 - 1, n / 3 % 3 - 1, n / 9 - 1)) {
                    let next = (x + dx, y + dy, z + dz);
                    if left.remove(&next) { seen.push(next); }
                }
                i += 1;
            }
            let n = seen.len() + THE_WAY_THERE;
            piles.extend(Area::round(seen.into_iter().map(|(x, y, z)| Pos { x, y, z })).map(|a| (a, n)));
        }
        piles
    }
    /// The steps lie in piles all over it, and each of them takes those in its own half, quarter or storey. Two of them in one place
    /// went to close the same holes for ever, so each stays out of what the others have.
    fn shares(&self, hands: usize, a: Area, piles: &[(Area, usize)]) -> Vec<Area> {
        let all: usize = piles.iter().map(|p| p.1).sum();
        if hands < 2 || all < 2 * ENOUGH_STEPS { return vec![a]; }
        let mut best: Option<(f64, usize, i32)> = None;
        for (axis, least, worth) in [(0, WIDE_SLICE, 1.), (2, WIDE_SLICE, 1.), (1, HIGH_SLICE, 0.6)] {
            let (from, to) = (along(a.min, axis), along(a.max, axis) + 1);
            for cut in from + least..=to - least {
                if piles.iter().any(|(p, _)| along(p.min, axis) < cut && cut <= along(p.max, axis)) { continue; }
                let low: usize = piles.iter().filter(|(p, _)| along(p.max, axis) < cut).map(|p| p.1).sum();
                let few = low.min(all - low);
                let score = worth * few as f64 - 0.01 * f64::from((2 * cut - from - to).abs());
                if few >= ENOUGH_STEPS && best.is_none_or(|b| score > b.0) { best = Some((score, axis, cut)); }
            }
        }
        let Some((_, axis, cut)) = best else { return vec![a] };
        let (mut low, mut high) = (a, a);
        *along_mut(&mut low.max, axis) = cut - 1;
        *along_mut(&mut high.min, axis) = cut;
        let (down, up): (Vec<_>, Vec<_>) = piles.iter().copied().partition(|(p, _)| along(p.max, axis) < cut);
        let n = down.iter().map(|p| p.1).sum::<usize>();
        let few = ((hands * n + all / 2) / all).clamp(1, hands - 1);
        let mut shares = self.shares(few, low, &down);
        shares.extend(self.shares(hands - few, high, &up));
        shares
    }
    /// Who takes what. At a castle two stood on its flags with their own steps right beside them, and the other two found no way up there
    /// from the ground any more. At a keep three stood on the roof while one did it all. So everybody gets what it's nearest to.
    fn levels(&self, desk: &Desk, near: &[String]) -> Vec<(String, Area, Vec<Pos>)> {
        // One may lie on the very top, or right beside it.
        let inside = |s: &Pos| { let a = self.site.area; Pos { x: s.x.clamp(a.min.x, a.max.x), y: s.y.clamp(a.min.y, a.max.y), z: s.z.clamp(a.min.z, a.max.z) } };
        let piles: Vec<(Area, usize)> = self.piles().iter().map(|p| (Area { min: inside(&p.0.min), max: inside(&p.0.max) }, p.1)).collect();
        let mut left = near.to_vec();
        let mut all: Vec<(String, Area, Vec<Pos>)> = vec![];
        let mut shares: Vec<(Area, Vec<Pos>)> = self.shares(near.len(), self.site.area, &piles).into_iter().map(|a| (a, self.steps.iter().filter(|s| a.has(inside(s))).copied().collect())).collect();
        let way = |b: &String, steps: &[Pos]| {
            let at = desk.bots[b].at();
            steps.iter().map(|s| s.far(at) + 2. * f64::from((s.y - at.y).max(0))).fold(f64::MAX, f64::min) + if Self::gets_up(&desk.bots[b], steps) { 0. } else { NO_DIRT }
        };
        while !shares.is_empty() && !left.is_empty() {
            // The one that has the furthest to go for it chooses last.
            let (i, k) = (0..shares.len()).flat_map(|i| (0..left.len()).map(move |k| (i, k))).min_by(|a, b| way(&left[a.1], &shares[a.0].1).total_cmp(&way(&left[b.1], &shares[b.0].1))).expect("neither is empty");
            let (a, steps) = shares.swap_remove(i);
            all.push((left.swap_remove(k), a, steps));
        }
        all.sort_by_key(|a| (a.1.min.y, a.1.min.x, a.1.min.z));
        all
    }
    /// Whether it has enough to climb up to the nearest of them. The last steps of a castle were for the one that had no dirt at all. It dug its way up to
    /// them through the walls, closed those again and dug anew, for seven minutes, and the other three stood there with a hundred dirt.
    fn gets_up(b: &Bot, steps: &[Pos]) -> bool {
        let up = steps.iter().map(|s| s.y - b.at().y - 1).min().unwrap_or(0).clamp(0, SCAFFOLD_LEAST as i32);
        have(b.bag(), SCAFFOLD) >= up as u32
    }
    fn taking(&self, who: &str, off: Vec<Area>, steps: Vec<Pos>) -> Part {
        Part { area: self.site.area, need: Some(Goods::new()), extra: steps.len() as u32, under: vec![], hold: vec![], by: None, not_before: 0, tries: 0, ways: 0, last: u32::MAX, asked: None, only: Some(who.into()), lying: 0, saw: None, zone: Some((off, steps)), no: vec![], promised: None }
    }
    /// Everybody has said where its steps are, so one of them takes them all.
    fn gather(&mut self, desk: &mut Desk) {
        self.gathers = false;
        self.shared_at = desk.now;
        let extra = self.parts.iter().map(|p| p.extra).max().unwrap_or(0);
        let able: Vec<String> = self.parts.iter().filter_map(|p| p.only.clone()).filter(|b| self.near(desk, b)).collect();
        if able.iter().all(|b| self.failed.contains(b)) { self.failed.clear(); }
        let steps: Vec<Pos> = self.steps.iter().copied().collect();
        let who = able.into_iter().filter(|b| !self.failed.contains(b)).max_by_key(|b| (Self::gets_up(&desk.bots[b], &steps), desk.bots[b].at().y));
        // One that doesn't say where they are takes its own away itself. What lies around counts as extra too, and everybody counts
        // all the dirt inside. At a hall one had died and left fifty things lying there, so the others took turns with their own steps.
        let (Some(who), true) = (who, self.steps.len() >= 2 * ENOUGH_STEPS || !self.steps.is_empty() && self.steps.len() as u32 >= extra / 2) else { return };
        self.let_go(desk);
        self.keeper = None;
        let mut near: Vec<String> = self.parts.iter().filter_map(|p| p.only.clone()).filter(|o| self.near(desk, o)).collect();
        self.sharers = near.clone();
        let mut p = self.parts.swap_remove(0);
        (p.need, p.extra, p.by, p.tries, p.last, p.only) = (Some(Goods::new()), self.steps.len() as u32, None, 0, u32::MAX, Some(who.clone()));
        let all = self.levels(desk, &near);
        if all.len() > 1 {
            let areas: Vec<Area> = all.iter().map(|z| z.1).collect();
            let passes: Vec<(i32, i32)> = all.iter().filter(|z| !z.2.is_empty()).map(|z| (z.1.max.y, desk.bots[&z.0].at().y)).collect();
            self.parts = all.into_iter().filter(|z| !z.2.is_empty()).map(|(b, a, steps)| {
                let mut p = self.taking(&b, areas.iter().filter(|o| **o != a).copied().collect(), steps);
                if passes.iter().any(|(top, at)| *top < a.min.y && *at > *top + 1) { p.not_before = desk.now + LET_PASS; }
                p
            }).collect();
            return;
        }
        // One for the rooms, and one for what hangs on the outside. That one never opens a wall. Most are on the roof by then, but the rooms
        // are still full of steps to come down on, and the other one begins at the top.
        let walls = Area::round(self.site.want.keys().copied()).unwrap_or(self.site.area);
        let (out, steps): (Vec<Pos>, Vec<Pos>) = self.steps.iter().partition(|s| s.x < walls.min.x || s.x > walls.max.x || s.z < walls.min.z || s.z > walls.max.z);
        near.retain(|b| *b != who);
        if let Some(other) = near.iter().min_by_key(|b| desk.bots[*b].at().y) && out.len() >= ENOUGH_STEPS && !steps.is_empty() {
            self.parts = vec![self.taking(other, vec![walls], out), self.taking(&who, vec![], steps)];
            return;
        }
        self.parts = vec![p];
        self.keeper = Some(who);
    }
    /// At a castle one was at it for five minutes after the other three were done with theirs. So the rest is shared out again. In
    /// later rounds too, where one of them has all that the last look has found.
    fn shares_again(&mut self, desk: &mut Desk, got: &Goods) {
        if self.gathers || self.site.want.len() <= LARGE || self.shared >= SHARES || desk.now - self.shared_at < SHARE_AFTER { return; }
        let open: Vec<&Part> = (0..self.parts.len()).filter(|i| !self.settled(*i, got)).map(|i| &self.parts[i]).collect();
        // Whoever still has to place something goes on with that. What nobody could place is looked for again afterwards.
        if self.cut.all || !(self.swept && self.joined) || !open.iter().all(|p| p.need.as_ref().is_some_and(|n| n.is_empty())) { return; }
        let all: BTreeSet<String> = self.sharers.iter().chain(&self.helped).filter(|b| self.near(desk, b)).cloned().collect();
        let idle = all.iter().filter(|b| !open.iter().any(|p| p.only.as_ref() == Some(b) || p.by.as_ref().is_some_and(|o| o.0 == **b))).count();
        // Everybody counts all of them. At a castle four times nine was enough to share the last nine out again every forty seconds, and each
        // time another one began to build its way up to them.
        let left = open.iter().map(|p| p.extra).max().unwrap_or(0);
        let dirt = |b: &String| desk.bots.get(b).map_or(0, |b| have(b.bag(), SCAFFOLD));
        let bare = desk.now - self.shared_at > 2 * SHARE_AFTER && open.len() == 1 && open[0].by.as_ref().is_some_and(|o| dirt(&o.0) == 0 && all.iter().any(|b| *b != o.0 && dirt(b) >= SCAFFOLD_LEAST));
        // It has said that it finds no way, and would be asked three times more.
        let stuck = open.len() == 1 && open[0].only.as_ref().is_some_and(|o| self.failed.contains(o)) && all.iter().any(|b| !self.failed.contains(b) && dirt(b) >= SCAFFOLD_LEAST);
        let bare = bare || stuck;
        if idle == 0 || left < SHARE_AGAIN && !bare { return; }
        // The last one at a castle hung in the tip of a tower. Whoever went up there put twenty steps under itself on the way, and was told to take
        // those down again before it had got there, for a quarter of an hour.
        if !bare && left >= self.shared_with && desk.now - self.shared_at < 4 * SHARE_AFTER { return; }
        self.shared_with = left;
        self.climbed.extend(all);
        self.climbed.extend(self.parts.iter().filter_map(|p| p.only.clone()));
        self.let_go(desk);
        self.sweep(desk);
        (self.gathers, self.steps, self.shared, self.shared_at, self.worked) = (true, BTreeSet::new(), self.shared + 1, desk.now, true);
        for p in &mut self.parts { p.tries = TRIES - 1; }
    }
    /// Asks for a look at every part that nobody has looked at. Says whether some are still open.
    fn look(&mut self, desk: &mut Desk) -> bool {
        let mut open = false;
        let mut asked = 0;
        for p in self.parts.iter_mut().filter(|p| p.need.is_none()) {
            open = true;
            if p.asked.is_none_or(|(_, t)| desk.now - t > 40) && asked < 16 {
                asked += 1;
                let what = Glance::Build { site: self.site.clone(), area: p.area };
                p.asked = match &p.only { Some(b) => Some(desk.look_by(b, what, p.asked)), None => desk.look(p.area.middle(), what, p.asked) }.map(|id| (id, desk.now));
            }
        }
        open
    }
}

impl Job for Build {
    fn room(&self, desk: &Desk) -> usize {
        let got = self.got(desk);
        // It has to be those very ones too.
        if self.tidy.is_some() { return if self.laden(desk).next().is_some() { 1000 } else { 0 }; }
        if self.cut.all { return if self.settled(0, &got) || self.parts[0].need.is_none() { 0 } else { 1000 }; }
        // It has to be that very one, not whoever is nearest.
        if self.parts.iter().any(|p| p.only.is_some() && p.need.is_some() && !p.done() && p.tries < TRIES) { return 1000; }
        let look_in = self.waiting && desk.stores.stalest().is_some_and(|(_, t)| desk.now - t > LOOK_IN);
        usize::from(look_in) + self.open(desk.now, &got).len() + self.parts.iter().filter(|p| p.by.as_ref().is_some_and(|b| self.hands.contains_key(&b.0))).count()
    }
    fn enough(&self) -> usize { enough(self.site.want.len()) }
    fn fits(&self, bot: &Bot, desk: &Desk) -> Option<f64> { let some = self.site.want.values().any(|w| have(bot.bag(), w) > 0); (some || !desk.stuffed(bot)).then(|| self.site.area.away(bot.at()) - if some { 30. } else { 0. }) }
    fn seen(&mut self, bot: &str, id: u64, what: &Seen, _: i64) {
        if let Seen::Nothing { .. } = what { for p in self.parts.iter_mut().filter(|p| p.asked.is_some_and(|a| a.0 == id)) { p.asked = None; } }
        let Seen::Build { need, extra, lying, steps } = what else { return };
        if self.gathers { self.steps.extend(steps); }
        for p in self.parts.iter_mut().filter(|p| p.asked.is_some_and(|a| a.0 == id)) {
            p.asked = None;
            if p.need.is_none() {
                // This was only about what one of them has climbed on. If a block is gone, all of them look for that together.
                if p.only.is_some() && !need.is_empty() { self.worked = true; }
                p.need = Some(if p.only.is_some() { Goods::new() } else { need.clone() });
                (p.extra, p.lying) = if self.fills && self.round == 0 && !self.swept { (0, 0) } else { (*extra, *lying) };
                p.saw = Some(bot.into());
            }
        }
    }
    fn calls(&self) -> Vec<String> { self.parts.iter().filter(|p| p.need.is_some() && !p.done() && p.tries < TRIES && p.by.is_none()).filter_map(|p| p.only.clone()).collect() }
    fn left(&mut self, bot: &str) { self.hands.remove(bot); self.crew.remove(bot); }
    fn parts(&self) -> Vec<(String, Area)> { self.parts.iter().filter_map(|p| Some((p.by.as_ref()?.0.clone(), p.area))).filter(|(b, _)| self.hands.contains_key(b)).collect() }
    fn area(&self) -> Area { self.site.area }
    fn ground(&self) -> Option<Area> { Some(self.site.area) }
    fn big(&self) -> bool { self.site.want.len() > LARGE }
    /// High up at a big build everybody stays until all of it is done. There may be no stairs, and looking for a way down they dug one.
    fn soon(&self) -> bool { self.big() }

    fn plan(&mut self, desk: &mut Desk, crew: &[String]) -> Plan {
        self.crew = crew.iter().cloned().collect();
        // Parts of bots that aren't on it any more, as soon as it's certain that they have let go.
        for i in 0..self.parts.len() { if self.parts[i].by.as_ref().is_some_and(|(b, t)| !self.hands.contains_key(b) && desk.cold(*t)) { self.parts[i].by = None; } }
        // Who is gone can't tell any more what it has left, and who doesn't answer won't either. As long as it may still be at work, nobody else is.
        if self.parts.iter().any(|p| p.only.is_some()) && self.hands.is_empty() {
            let (stay, go): (Vec<Part>, Vec<Part>) = std::mem::take(&mut self.parts).into_iter().partition(|p| p.by.is_some() || p.only.as_ref().is_none_or(|b| match p.need {
                // One that is at work somewhere else can say so all the same.
                None => desk.bots.get(b).is_some_and(|b| b.here()) && p.asked.is_none_or(|a| desk.asked(a.0) < NO_ANSWER),
                Some(_) => p.done() || desk.bots.get(b).is_some_and(|b| b.here() && desk.may(b) && self.fits(b, desk).is_some()),
            }));
            self.parts = stay;
            for p in go { self.worked |= p.extra > 0; self.gone.extend(p.only); }
        }
        for p in &mut self.parts { p.promised.take_if(|t| desk.now - t.1 > PROMISED); }
        self.passed |= self.passes(desk);
        let looking = self.look(desk);
        let mut looking = looking;
        if self.round > 0 && !looking && !self.joined { self.let_go(desk); self.join(); looking = self.passes_on(desk); }
        if self.gathers && !looking { self.gather(desk); }
        let got = self.got(desk);
        if !looking { self.shares_again(desk, &got); self.fills_early(desk, &got); }
        let looking = looking || self.gathers;
        // What is just being carried counts twice or not at all for a moment, so it has to stay that way.
        if looking || total(&self.missing(&got)) >= total(&self.short) { self.better = None; }
        else if desk.now - *self.better.get_or_insert(desk.now) > 60 { (self.short, self.better) = (Goods::new(), None); for p in &mut self.parts { (p.tries, p.last, p.not_before) = (0, u32::MAX, 0); } }
        if self.waiting && self.blocked.is_some() && desk.now - self.since > AGAIN { self.since = desk.now; self.blocked = None; for p in self.parts.iter_mut().filter(|p| p.tries >= TRIES) { (p.tries, p.not_before) = (TRIES - 1, 0); } }
        self.loose = false;
        self.loose = !looking && self.parts.iter().all(|p| p.by.is_none() && p.not_before <= desk.now) && self.open(desk.now, &got).is_empty();
        let mut acts = BTreeMap::new();
        let built = self.round > 0 || self.swept || (0..self.parts.len()).all(|i| self.settled(i, &got));
        for id in crew {
            if self.hands.get(id).is_some_and(Self::gets_steps_back) {
                let back = self.back.get(id).copied().unwrap_or_default();
                let enough = if back.short { have(desk.bots[id].bag(), SCAFFOLD) >= ENOUGH_BACK } else { desk.now - back.at > LONGEST_BACK / 2 && !self.open(desk.now, &got).is_empty() };
                if built || enough || desk.now - back.at > if back.low { 2 * LONGEST_BACK } else { LONGEST_BACK } { self.hands.remove(id); }
            }
            if !self.follow(desk, id) { if let Some(h) = self.choose(desk, id, crew.len()) { self.hands.insert(id.clone(), h); } }
            if let Some(h) = self.hands.get(id) {
                let mut act = h.act.clone();
                if let Act::Build { off, .. } = &mut act && let Some((keeps, _)) = h.part.and_then(|i| self.parts[i].zone.as_ref()) { *off = keeps.clone(); }
                // For the last block of a keep's loft one put down a step, took it away before it had gone on, and so on for minutes. So
                // what it climbs on stays for as long as anything is missing, in later rounds too.
                // Not for what nobody has: a keep was one cobblestone short, and they stood there waiting with thirty steps all over it.
                // What two of them have climbed on can be anywhere, so nobody is kept out of anything then.
                if let Act::Build { off, leave, .. } = &mut act && !self.cut.all && !Self::gets_steps_back(h) && !h.part.is_some_and(|i| self.parts[i].zone.is_some() || self.alone(&self.parts[i])) { *leave = self.site.want.len() > LARGE && (self.round == 0 || h.part.is_some_and(|i| self.parts[i].need.as_ref().is_none_or(|n| !both(n, &got).is_empty()))); *off = self.parts.iter().filter(|p| p.by.as_ref().is_some_and(|b| b.0 != *id)).map(|p| p.area).collect(); }
                acts.insert(id.clone(), (h.task, act));
            }
        }
        self.way.retain(|(_, t)| desk.now - t < 100);
        let got = self.got(desk);
        let left: Goods = self.need_all();
        let busy = self.parts.iter().any(|p| p.by.is_some());
        // Somebody who only looks whether the chest has been filled doesn't change what is missing.
        let peeks = self.hands.values().all(|h| h.part.is_none() && matches!(h.act, Act::Take { .. }));
        let over = !looking && !busy && peeks && (0..self.parts.len()).all(|i| self.settled(i, &got));
        let waited = std::mem::replace(&mut self.waiting, false);
        // One that already works at another house may still be on its way out of this one.
        let inside = || desk.bots.values().any(|b| b.here() && desk.may(b) && self.site.area.grow(0, 2, 0).has(b.at()));
        // From the top of a keep they bridged out into the air on their way down. So there everybody takes its own steps first, and comes down with them.
        let from_up_there = self.round == 0 && !self.cut.all && !self.swept && self.site.want.len() > LARGE && self.climbed.len() > 1;
        let coming = over && !self.big() && !from_up_there && !waited && (self.round == 0 || self.worked) && desk.now - self.out_since.unwrap_or(desk.now) < COME_OUT && inside();
        if coming { self.out_since.get_or_insert(desk.now); } else { self.out_since = None; }
        let stage = if coming { Stage::Going("coming out, to look it all over".into()) } else if over {
            // Somebody else's body is nothing that more blocks would help with.
            let blocked = self.blocked.as_ref().filter(|b| desk.now - b.2 < 2 * AGAIN).map(|(who, at, _)| format!("{who} stands at {} {} {}, where a block goes", at.x, at.y, at.z));
            let lost = self.parts.iter().filter(|p| p.only.is_none() && !p.done() && p.tries >= TRIES).count();
            // All of it is right, and only what somebody has climbed on is still there.
            let steps = self.parts.iter().filter(|p| p.only.is_some()).map(|p| p.extra).sum::<u32>();
            let short = self.missing(&got);
            if self.better.is_none() { self.short = short.clone(); }
            // Whoever looks first sees only its own steps, and the others' would come to light one round after the other.
            let gaps = self.big() && self.round == 0 && !self.cut.all && !self.swept && self.climbed.len() > 1 && (!std::mem::replace(&mut self.fills, true) || std::mem::take(&mut self.early));
            let first = !gaps && self.round == 0 && !self.cut.all && !std::mem::replace(&mut self.swept, true) && self.climbed.len() > 1;
            let stage = if gaps {
                self.parts = tiles(&self.site, false);
                Stage::Going("looking for gaps".into())
            }
            else if first {
                self.sweep(desk);
                (self.gathers, self.steps) = (self.site.want.len() > LARGE, BTreeSet::new());
                // Whoever can't get to one of them is asked again at the end, so nobody waits long for that now.
                for p in &mut self.parts { p.tries = TRIES - 1; }
                Stage::Going("looking for what they climbed on".into())
            }
            else if (self.round == 0 || self.worked) && self.round < ROUNDS && (lost == 0 || self.round < 2) {
                // Look at all of it once more, in tiles that reach from the ground to the top.
                self.round += 1;
                self.worked = false;
                self.joined = false;
                self.passed = false;
                self.parts = tiles(&self.site, self.cut.all);
                Stage::Going("looking it all over".into())
            }
            // At a house one was on its way out as the others looked, so the door was still shut then, and stayed open behind it.
            else if lost == 0 && steps == 0 && left.is_empty() && self.parts.iter().all(|p| p.extra == 0) && self.passed && self.again < ROUNDS {
                if !self.passes(desk) { (self.again, self.passed, self.parts) = (self.again + 1, false, tiles(&self.site, self.cut.all)); }
                Stage::Going("looking it all over".into())
            }
            else if lost > 0 && self.better.is_some() { Stage::Going("something has been brought".into()) }
            else if lost > 0 && let Some(b) = blocked { self.waiting = true; Stage::Waiting(b) }
            // What nobody could get to may only hang on what is missing.
            else if lost > 0 && !short.is_empty() { self.waiting = true; Stage::Waiting(format!("everything else that can be is built. It needs {}{}", say(&short), desk.stores.out_of_reach())) }
            else if lost > 0 && left.is_empty() { Stage::Off(format!("built, but {} blocks have to go that nobody can get to", self.parts.iter().map(|p| p.extra).sum::<u32>())) }
            else if lost > 0 { Stage::Off(format!("built, but for {} that nobody can get to", say(&left))) }
            else if steps > 0 { Stage::Done(format!("built and looked over, but {steps} blocks that they climbed on are still there")) }
            else if self.parts.iter().any(|p| p.extra > 0) { Stage::Off("built, but something keeps going wrong".into()) }
            else if !left.is_empty() { self.waiting = true; Stage::Waiting(format!("everything else is built. It needs {}{}", say(&left), desk.stores.out_of_reach())) }
            else {
                if self.cut.all || self.climbed.is_empty() && self.gone.is_empty() { Stage::Done("built and looked over".into()) }
                else if self.round < ROUNDS && self.sweep(desk) { Stage::Going("looking for what they climbed on".into()) }
                else { Stage::Done("built and looked over, but something that they climbed on may still be there".into()) }
            };
            // Whoever had nothing to do any more was let go with what it had left.
            let stage = match stage {
                Stage::Done(_) if self.laden(desk).next().is_some() && desk.now - *self.tidy.get_or_insert(desk.now) < TIDY => Stage::Going("bringing back what is left".into()),
                Stage::Done(_) if self.big() && self.round < ROUNDS && std::mem::take(&mut self.brought) => {
                    (self.round, self.worked, self.joined, self.passed, self.tidy) = (self.round + 1, false, false, false, None);
                    self.parts = tiles(&self.site, self.cut.all);
                    Stage::Going("looking it all over".into())
                }
                other => { if !matches!(other, Stage::Done(_)) { self.tidy = None; } other }
            };
            // What comes after a wait is looked over again, however often that happens.
            if self.waiting { self.round = 1; self.worked = false; if !waited { self.since = desk.now; } }
            stage
        } else if looking && self.parts.iter().any(|p| p.need.is_none() && p.asked.is_some_and(|a| desk.asked(a.0) >= NO_ANSWER)) { Stage::Waiting(format!("nobody says what is there. Does every bot have {}?", self.site.name)) }
        else if looking { Stage::Going(if self.round == 0 { "looking at what is there" } else { "looking it all over" }.into()) }
        else {
            // A person, or a bot that does something else. Nobody here can send them away.
            let who = self.blocked.as_ref().filter(|b| desk.now - b.2 < 300 && !desk.bots.get(&b.0).is_some_and(|b| b.here() && desk.may(b)));
            match who {
                Some((who, at, _)) => Stage::Waiting(format!("{} blocks to go. {who} stands at {} {} {}, where one goes", total(&left), at.x, at.y, at.z)),
                // Between two tries at the last of it. Somebody can fetch what is missing meanwhile.
                None if crew.is_empty() && !self.missing(&got).is_empty() && self.open(desk.now, &got).is_empty() => Stage::Waiting(format!("{} blocks to go. It needs {}{}", total(&left), say(&self.missing(&got)), desk.stores.out_of_reach())),
                // Nobody could get at the last of it, and there is a pause before the next try.
                None if crew.is_empty() && self.open(desk.now, &got).is_empty() && self.parts.iter().any(|p| p.not_before > desk.now && p.tries < TRIES) => Stage::Going(format!("{} blocks to go, trying again in a moment", total(&left))),
                None if crew.is_empty() => Stage::Waiting(desk.nobody("build")),
                None if self.tidy.is_some() => Stage::Going("bringing back what is left".into()),
                None => Stage::Going(format!("{} blocks to go", total(&left))),
            }
        };
        Plan { stage, acts, shoo: self.way.iter().map(|w| w.0.clone()).collect() }
    }
}

/// Cuts the plan: first into storeys, then each storey in halves along its longer side until the parts are small enough.
fn split(site: &Site, cut: &Cut) -> Vec<Part> {
    let Some(whole) = Area::round(site.want.keys().copied()) else { return vec![] };
    let mut groups: Vec<Vec<Pos>> = vec![];
    let pairs = pairs(&site.want);
    let mut y = whole.min.y;
    while y <= whole.max.y {
        // A storey lower where that keeps both halves of a door in one.
        let doors: Vec<i32> = pairs.iter().filter(|(a, b)| a.x == b.x && a.z == b.z).map(|(a, _)| a.y).collect();
        let next = if cut.high > 1 && doors.contains(&(y + cut.high - 1)) && !doors.contains(&(y + cut.high - 2)) { y + cut.high - 1 } else { y + cut.high };
        let mut todo: Vec<Vec<Pos>> = vec![site.want.keys().copied().filter(|p| (y..next).contains(&p.y)).collect()];
        while let Some(mut g) = todo.pop() {
            let Some(a) = Area::round(g.iter().copied()) else { continue };
            let [x, _, z] = a.size();
            // The flags on the four towers of a castle were one part, and one of them did all four while the others stood there.
            if let Some((wide, at)) = gap(&g) { let (a, b) = g.into_iter().partition(|p| if wide { p.x } else { p.z } < at); todo.push(a); todo.push(b); continue; }
            if g.len() <= cut.blocks && x.max(z) <= LONGEST || x.max(z) < 4 { groups.push(g); continue; }
            let along = |p: &Pos| if x >= z { p.x } else { p.z };
            g.sort_by_key(along);
            let middle = along(&g[g.len() / 2]);
            let (low, high) = if x >= z { (a.min.x, a.max.x) } else { (a.min.z, a.max.z) };
            let middle = middle.clamp(low + 2, high - 1);
            // The nearest place that goes through no pair, if there is one.
            let inside: BTreeSet<Pos> = g.iter().copied().collect();
            let tears: BTreeSet<i32> = pairs.iter().filter(|(p, q)| inside.contains(p) && inside.contains(q) && along(p) != along(q)).map(|(p, q)| along(p).max(along(q))).collect();
            let middle = (low + 2..high).filter(|m| !tears.contains(m)).min_by_key(|m| (m - middle).abs()).unwrap_or(middle);
            let (a, b) = g.into_iter().partition(|p| along(p) < middle);
            todo.push(a);
            todo.push(b);
        }
        y = next;
    }
    let owner: BTreeMap<Pos, usize> = groups.iter().enumerate().flat_map(|(i, g)| g.iter().map(move |p| (*p, i))).collect();
    let areas: Vec<Area> = groups.iter().map(|g| Area::round(g.iter().copied()).expect("not empty")).collect();
    let mut parts: Vec<Part> = groups.iter().enumerate().map(|(i, g)| {
        let under = (0..areas.len()).filter(|j| *j != i && areas[*j].max.y < areas[i].min.y && { let a = areas[*j].grow(i32::from(cut.wide), 0, 0); a.min.x <= areas[i].max.x && areas[i].min.x <= a.max.x && a.min.z <= areas[i].max.z && areas[i].min.z <= a.max.z }).collect();
        // Pieces of it that don't touch each other each need something of their own to hold on to.
        let mut left: BTreeSet<Pos> = g.iter().copied().collect();
        let mut hold = vec![];
        while let Some(first) = left.pop_first() {
            let (mut todo, mut to, mut ground) = (vec![first], BTreeSet::new(), false);
            while let Some(p) = todo.pop() {
                ground |= p.y == whole.min.y;
                for q in p.six() { if left.remove(&q) { todo.push(q); } else if let Some(j) = owner.get(&q) && *j != i { to.insert(*j); } }
            }
            hold.push(if ground { vec![] } else { to.into_iter().collect() });
        }
        Part { area: areas[i], need: None, extra: 0, under, hold, by: None, not_before: 0, tries: 0, ways: 0, last: u32::MAX, asked: None, only: None, lying: 0, saw: None, zone: None, no: vec![], promised: None }
    }).collect();
    begin_somewhere(&mut parts);
    parts
}

/// Where there is nothing at all for a while between two halves of it: along x or not, and where the second one begins.
fn gap(g: &[Pos]) -> Option<(bool, i32)> {
    [true, false].into_iter().find_map(|wide| {
        let at: BTreeSet<i32> = g.iter().map(|p| if wide { p.x } else { p.z }).collect();
        at.iter().zip(at.iter().skip(1)).find(|(a, b)| *b - *a > APART).map(|(_, b)| (wide, *b))
    })
}

/// Two parts can each have nothing but the other to hold on to, like a floor that hangs free in a hall. Everything over them would
/// wait for the end of all the rest, when somebody begins anyway. So the lowest of them may begin as soon as what is under it stands.
fn begin_somewhere(parts: &mut [Part]) {
    let mut can = vec![false; parts.len()];
    loop {
        while let Some(i) = (0..parts.len()).find(|i| !can[*i] && parts[*i].under.iter().all(|u| can[*u]) && parts[*i].hold.iter().all(|h| h.is_empty() || h.iter().any(|u| can[*u]))) { can[i] = true; }
        let Some(i) = (0..parts.len()).filter(|i| !can[*i] && parts[*i].under.iter().all(|u| can[*u])).min_by_key(|i| parts[*i].area.min.y) else { return };
        for h in parts[i].hold.iter_mut().filter(|h| !h.iter().any(|u| can[*u])) { h.clear(); }
    }
}

/// Blocks that only come out right when the same bot places both: the halves of a door, a bed or a big chest, and the corner of
/// a track with what leads up to it. The lower one, or the one further west or north, comes first.
fn pairs(want: &BTreeMap<Pos, Item>) -> Vec<(Pos, Pos)> {
    let same = |p: Pos, q: Pos, ends: &[&str]| want.get(&p).zip(want.get(&q)).is_some_and(|(a, b)| a == b && ends.iter().any(|e| a.ends_with(e)));
    let rail = |p: Pos| (-1..=1).any(|y| want.get(&p.add(0, y, 0)).is_some_and(|b| b.ends_with("rail")));
    let corner = |p: Pos| (rail(p.add(1, 0, 0)) || rail(p.add(-1, 0, 0))) && (rail(p.add(0, 0, 1)) || rail(p.add(0, 0, -1)));
    let mut out = vec![];
    for (p, b) in want {
        if same(*p, p.add(0, 1, 0), &["_door"]) { out.push((*p, p.add(0, 1, 0))); }
        for q in [p.add(1, 0, 0), p.add(0, 0, 1)] {
            if same(*p, q, &["_bed", "chest"]) { out.push((*p, q)); }
            if b.ends_with("rail") { for y in -1..=1 { let q = q.add(0, y, 0); if want.get(&q).is_some_and(|b| b.ends_with("rail")) && (corner(*p) || corner(q)) { out.push((*p, q)); } } }
        }
    }
    out
}

/// The whole site in tiles from the bottom to the top.
fn tiles(site: &Site, one: bool) -> Vec<Part> {
    let a = site.area;
    let wide = if one { i32::MAX / 4 } else { 10 };
    let part = |area| Part { area, need: None, extra: 0, under: vec![], hold: vec![], by: None, not_before: 0, tries: 0, ways: 0, last: u32::MAX, asked: None, only: None, lying: 0, saw: None, zone: None, no: vec![], promised: None };
    let steps = |from: i32, to: i32| { let n = ((to - from + 1) as f64 / f64::from(wide)).ceil().max(1.) as i32; let w = to - from + 1; (0..n).map(move |i| (from + w * i / n, from + w * (i + 1) / n - 1)).collect::<Vec<_>>() };
    steps(a.min.z, a.max.z).into_iter().flat_map(|(z0, z1)| steps(a.min.x, a.max.x).into_iter().map(move |(x0, x1)| Area { min: Pos { x: x0, y: a.min.y, z: z0 }, max: Pos { x: x1, y: a.max.y, z: z1 } })).map(part).collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::yard::designs;
    #[test]
    fn keeps_what_belongs_together_in_one_part() {
        let mut want: BTreeMap<Pos, Item> = BTreeMap::new();
        for x in 0..24 { for z in 0..7 { want.insert(crate::place::at(x, 0, z), "stone".into()); } }
        for y in 1..6 { for x in 0..24 { want.insert(crate::place::at(x, y, 0), "stone".into()); } }
        // Doors on the edge of a storey, and chests, beds and a bend in the middle of everything.
        for x in [3, 11, 19] { for y in [2, 3] { want.insert(crate::place::at(x, y, 0), "oak_door".into()); } }
        for x in [5, 11, 17] { for d in 0..2 { want.insert(crate::place::at(x + d, 1, 2), "chest".into()); want.insert(crate::place::at(x + d, 1, 4), "red_bed".into()); } }
        for x in 8..12 { want.insert(crate::place::at(x, 1, 6), "rail".into()); }
        want.insert(crate::place::at(11, 1, 5), "rail".into());
        let site = Site { name: "pairs".into(), area: Area::round(want.keys().copied()).unwrap().grow(2, 0, 2), want };
        assert!(pairs(&site.want).len() >= 3 + 6 + 2);
        for blocks in [8, 16, 24, 48] { for high in [2, 3, 5] {
            let parts = split(&site, &Cut { blocks, high, ..Cut::default() });
            for (a, b) in pairs(&site.want) { assert!(parts.iter().any(|p| p.area.has(a) && p.area.has(b)), "{blocks} {high} {a:?} {b:?}"); }
            for p in site.want.keys() { assert_eq!(parts.iter().filter(|q| q.area.has(*p)).count(), 1); }
        } }
    }
    #[test]
    fn everybody_takes_its_own_steps_away_before_the_first_look() {
        use crate::yard::{Wire, plays};
        for seed in 1..5 {
            let (mut y, s) = plays::site(designs::hall, 4, seed, Wire::default());
            y.warm_up();
            let id = y.boss.add("build", Build::new(s.clone(), Cut::for_crew(s.want.len(), 4)), None).unwrap();
            assert!(y.run(plays::MOST, |y| plays::over(y, id)).is_some(), "{seed}: hangs");
            assert!(plays::right(&y, &s), "{seed}: {:?}", y.boss.stage(id));
            let said = |what: &str| y.notes.iter().position(|n| matches!(&n.1, Note::Job { stage: Stage::Going(t), .. } if t == what));
            let (steps, look) = (said("looking for what they climbed on"), said("looking it all over"));
            assert!(steps.is_some() && steps < look, "{seed}: {steps:?} {look:?}");
        }
    }
    #[test]
    fn looks_at_the_doors_once_nobody_goes_through_them_any_more() {
        use crate::yard::{Wire, plays};
        for seed in 1..5 {
            let (mut y, s) = plays::site(designs::hall, 4, seed, Wire::default());
            y.warm_up();
            let mut with = (*s).clone();
            let at = *with.want.iter().find(|(p, b)| p.y == s.area.min.y && &***b == "cobblestone").unwrap().0;
            with.want.insert(at, "oak_door".into());
            for b in &mut y.bots { b.bag.insert("oak_door".into(), 1); }
            let with = Arc::new(with);
            let id = y.boss.add("build", Build::new(with.clone(), Cut::for_crew(with.want.len(), 4)), None).unwrap();
            let goes = |y: &crate::yard::Yard| y.boss.bots.values().any(|b| with.area.has(b.at()) && matches!(&b.order, Some(o) if matches!(o.act, Act::Go { .. }) && b.on(o.task) == On::Going));
            assert!(y.run(plays::MOST, |y| plays::over(y, id)).is_some(), "{seed}: hangs");
            assert!(!goes(&y), "{seed}");
            assert!(plays::right(&y, &with), "{seed}: {:?}", y.boss.stage(id));
        }
    }
    #[test]
    fn twelve_bots_share_three_houses() {
        use crate::yard::{Wire, plays};
        for seed in 1..4 {
            let d: &dyn Fn(Pos) -> Arc<Site> = &designs::cottage;
            let (mut y, sites) = plays::town(&[d; 3], 12, seed, Wire::default());
            y.warm_up();
            let ids: Vec<u32> = sites.iter().map(|s| y.boss.add("build", Build::new(s.clone(), Cut::for_crew(s.want.len(), 12)), None).unwrap()).collect();
            y.run(400, |_| false);
            for id in &ids { let n = y.boss.parts().iter().filter(|p| p.0 == *id).count(); assert!((3..=5).contains(&n), "{seed}: {n} on house {id}"); }
            assert!(y.run(plays::MOST, |y| ids.iter().all(|id| plays::over(y, *id))).is_some(), "{seed}: hangs");
            for (s, id) in sites.iter().zip(&ids) { assert!(plays::right(&y, s), "{seed}: {:?}", y.boss.stage(*id)); }
            assert!(y.clashes.is_empty());
        }
    }
    /// Everything over a floor that hangs free waited until nobody had anything else to do.
    #[test]
    fn a_floor_that_hangs_free_keeps_nobody_waiting() {
        let mut t = String::new();
        for x in 0..16 { for z in 0..8 {
            if x == 0 || z == 0 || x == 15 || z == 7 { for y in 0..9 { t += &format!("{x} {y} {z} stone_bricks\n"); } }
            else if (2..14).contains(&x) && (2..6).contains(&z) { t += &format!("{x} 4 {z} oak_planks\n"); }
            t += &format!("{x} 9 {z} bricks\n");
        } }
        let site = designs::read(crate::place::at(5, 3, 5), &t);
        let parts = split(&site, &Cut { blocks: 24, high: STOREY, ..Cut::default() });
        let mut done = vec![false; parts.len()];
        while let Some(i) = (0..parts.len()).find(|i| !done[*i] && parts[*i].under.iter().all(|u| done[*u]) && parts[*i].hold.iter().all(|h| h.is_empty() || h.iter().any(|u| done[*u]))) { done[i] = true; }
        assert!(done.iter().all(|d| *d), "{:?}", parts.iter().zip(&done).filter(|(_, d)| !**d).map(|(p, _)| p.area).collect::<Vec<_>>());
    }
    #[test]
    fn at_a_big_build_they_clear_away_one_after_the_other() {
        for (wide, both) in [(10, true), (30, false)] {
            let site = designs::read(crate::place::at(5, 3, 5), &(0..wide * 30).map(|i| format!("{} {} 0 stone_bricks\n", i % wide, i / wide)).collect::<String>());
            let mut b = Build::new(site, Cut { blocks: 48, high: STOREY, ..Cut::default() });
            let one = |who: &str| Part { area: b.site.area, need: Some(Goods::new()), extra: 3, under: vec![], hold: vec![], by: None, not_before: 0, tries: 0, ways: 0, last: u32::MAX, asked: None, only: Some(who.into()), lying: 0, saw: None, zone: None, no: vec![], promised: None };
            b.parts = vec![one("a"), one("b")];
            assert_eq!(b.open(0, &Goods::new()).len(), 2);
            b.parts[0].by = Some(("a".into(), 1));
            assert_eq!(b.open(0, &Goods::new()), if both { vec![1] } else { vec![] }, "{wide}");
        }
    }
    /// Whoever had finished his part of a keep walked down all of it, and climbed up again for the last of the roof.
    #[test]
    fn at_a_big_build_nobody_goes_down_for_a_moment_without_work() {
        for (wide, big) in [(10, false), (30, true)] {
            let site = designs::read(crate::place::at(5, 3, 5), &(0..wide * 30).map(|i| format!("{} {} 0 stone_bricks\n", i % wide, i / wide)).collect::<String>());
            let mut b = Build::new(site, Cut { blocks: 48, high: STOREY, ..Cut::default() });
            assert_eq!(b.soon(), big, "{wide}");
            for p in &mut b.parts { p.need = Some(Goods::new()); }
            assert_eq!(b.soon(), big, "and until the last step is gone");
        }
    }
    /// Four of them wanted down through the same hole in a floor of a keep at once, and pushed each other to and fro in it. One after the other was
    /// no better: in the rooms there was no way down, so they opened floors for it.
    #[test]
    fn from_a_high_build_nobody_comes_down_unless_it_is_in_the_way() {
        let mut t = String::new();
        for y in 0..16 { for x in 0..11 { for z in 0..11 { if x == 0 || z == 0 || x == 10 || z == 10 || y % 5 == 4 && (x, z) != (5, 5) { t += &format!("{x} {y} {z} stone_bricks\n"); } } } }
        let (mut y, s) = crate::yard::plays::stocked(|o| designs::read(o, &t), 4, 11, crate::yard::Wire::default());
        y.warm_up();
        let id = y.boss.add("build", Build::new(s.clone(), Cut::for_crew(s.want.len(), 4)), None).expect("not stopped");
        let mut most = 0;
        y.run(6000, |y| {
            most = most.max(y.bots.iter().filter(|b| b.at.y > s.area.min.y + 5 && matches!(&b.order, Some(o) if matches!(o.act, Act::Go { to, near: 1, .. } if to.y == s.area.min.y))).count());
            y.boss.stage(id).is_some_and(|s| s.over())
        });
        assert!(most <= 1, "{most} at once"); // one that stood in somebody's way, and there was no room beside it
    }
    /// Alone, the steps of one of them are no stairs, and it built new ones to get to its own.
    #[test]
    fn one_takes_everybodys_steps_away_and_the_others_stay_where_they_are() {
        let mut t = String::new();
        for y in 0..16 { for x in 0..11 { for z in 0..11 { if x == 0 || z == 0 || x == 10 || z == 10 || y % 5 == 4 && (x, z) != (5, 5) { t += &format!("{x} {y} {z} stone_bricks\n"); } } } }
        let (mut y, s) = crate::yard::plays::stocked(|o| designs::read(o, &t), 4, 11, crate::yard::Wire::default());
        y.warm_up();
        let id = y.boss.add("build", Build::new(s.clone(), Cut::for_crew(s.want.len(), 4)), None).expect("not stopped");
        let (mut who, mut went) = (BTreeSet::new(), BTreeSet::new());
        y.run(6000, |y| {
            for b in &y.bots {
                match b.order.as_ref().map(|o| &o.act) {
                    Some(Act::Build { area, steps, .. }) if *area == s.area && !steps.is_empty() => { who.insert(b.id.clone()); }
                    Some(Act::Go { .. }) if !who.is_empty() && !who.contains(&b.id) && b.at.y > s.area.min.y + 4 && s.area.has(b.at) => { went.insert(b.id.clone()); }
                    _ => {}
                }
            }
            y.boss.stage(id).is_some_and(|s| s.over())
        });
        assert!((1..5).contains(&who.len()) && went.is_empty(), "{who:?} {went:?}");
    }
    /// The last one to say where its steps were was done, and another was just about to take its own away.
    #[test]
    fn nobody_keeps_a_part_that_is_not_there_any_more() {
        let (mut y, s) = crate::yard::plays::stocked(|o| designs::hall(o), 4, 11, crate::yard::Wire::default());
        y.warm_up();
        let ids: Vec<String> = y.bots.iter().map(|b| b.id.clone()).collect();
        let mut b = Build::new(s.clone(), Cut::for_crew(s.want.len(), 4));
        let (m, nobody) = (&mut y.boss, BTreeSet::new());
        let desk = &mut Desk { called: &nobody, now: 1000, bots: &m.bots, stores: &mut m.stores, rules: &m.rules, leases: &m.leases, next: &mut m.next, looks: vec![], looked: &mut m.looked, job: 1, far: vec![], who: None };
        b.climbed = ids.iter().cloned().collect();
        assert!(b.sweep(desk));
        for p in &mut b.parts { (p.need, p.extra, p.asked) = (Some(Goods::new()), 3, None); }
        let at = b.parts.len() - 1;
        let (who, task) = (b.parts[at].only.clone().unwrap(), desk.task());
        b.parts[at].by = Some((who.clone(), task));
        b.hands.insert(who.clone(), Hand { task, act: Act::Build { site: s.clone(), area: s.area, off: vec![], leave: false, steps: vec![] }, part: Some(at), chest: false });
        (b.gathers, b.steps) = (true, (0..12).map(|i| Pos { x: s.area.min.x + i % 4, y: s.area.min.y + i / 4, z: s.area.min.z }).collect());
        b.plan(desk, &ids);
        assert!((1..3).contains(&b.parts.len()));
        assert!(b.hands.values().all(|h| h.part.is_none_or(|i| i < b.parts.len())));
    }
    /// In a tower that had been closed by then one climbed up inside for three that hung on its outside, for a quarter of an hour.
    #[test]
    fn after_one_that_found_no_way_to_the_last_steps_it_is_somebody_elses_turn() {
        let (mut y, s) = crate::yard::plays::stocked(|o| designs::hall(o), 4, 11, crate::yard::Wire::default());
        y.warm_up();
        let ids: Vec<String> = y.bots.iter().map(|b| b.id.clone()).collect();
        let mut b = Build::new(s.clone(), Cut::for_crew(s.want.len(), 4));
        let (m, nobody) = (&mut y.boss, BTreeSet::new());
        let desk = &mut Desk { called: &nobody, now: 1000, bots: &m.bots, stores: &mut m.stores, rules: &m.rules, leases: &m.leases, next: &mut m.next, looks: vec![], looked: &mut m.looked, job: 1, far: vec![], who: None };
        let mut turns = vec![];
        for _ in 0..5 {
            b.climbed = ids.iter().cloned().collect();
            assert!(b.sweep(desk));
            for p in &mut b.parts { (p.need, p.extra, p.asked) = (Some(Goods::new()), 3, None); }
            (b.gathers, b.steps) = (true, (0..3).map(|i| Pos { x: s.area.min.x - 1, y: s.area.min.y + 3 + i, z: s.area.min.z }).collect());
            b.gather(desk);
            assert_eq!(b.parts.len(), 1);
            let who = b.parts[0].only.clone().unwrap();
            b.failed.insert(who.clone());
            turns.push(who);
        }
        assert_eq!(turns[..4].iter().collect::<BTreeSet<_>>().len(), 4, "{turns:?}");
        assert!(ids.contains(&turns[4]), "and then all over again");
    }
    /// And when all of it is looked at again in a later round it's not the one that looked at it, if that was the one that found no way.
    #[test]
    fn whoever_found_no_way_does_not_get_what_it_sees_in_the_next_round_either() {
        let (mut y, s) = crate::yard::plays::stocked(|o| designs::hall(o), 4, 11, crate::yard::Wire::default());
        y.warm_up();
        let ids: Vec<String> = y.bots.iter().map(|b| b.id.clone()).collect();
        let mut b = Build::new(s.clone(), Cut::for_crew(s.want.len(), 4));
        let (m, nobody) = (&mut y.boss, BTreeSet::new());
        let desk = &mut Desk { called: &nobody, now: 1000, bots: &m.bots, stores: &mut m.stores, rules: &m.rules, leases: &m.leases, next: &mut m.next, looks: vec![], looked: &mut m.looked, job: 1, far: vec![], who: None };
        b.helped = ids.iter().cloned().collect();
        b.parts = tiles(&b.site, false);
        for p in &mut b.parts { (p.need, p.extra, p.saw) = (Some(Goods::new()), 3, Some(ids[0].clone())); }
        b.join();
        let before: Vec<_> = b.parts.iter().map(|p| p.only.clone()).collect();
        assert!(!before.is_empty() && !b.passes_on(desk) && !b.gathers, "nobody has failed yet");
        b.failed.insert(ids[0].clone());
        assert!(b.passes_on(desk) && b.gathers);
        for p in &mut b.parts { (p.need, p.extra, p.asked) = (Some(Goods::new()), 3, None); }
        b.steps = (0..3).map(|i| Pos { x: s.area.min.x - 1, y: s.area.min.y + 3 + i, z: s.area.min.z }).collect();
        b.gather(desk);
        assert!(b.parts.len() == 1 && b.parts[0].only.as_ref().is_some_and(|w| *w != ids[0]));
    }
    /// What lies around is for whoever is free, each in a place of its own. What somebody has climbed on stays with that one.
    #[test]
    fn puts_back_only_what_somebody_else_has_to_do() {
        let (mut y, s) = crate::yard::plays::site(|o| designs::hall(o), 2, 11, crate::yard::Wire::default());
        y.warm_up();
        let ids: Vec<String> = y.bots.iter().map(|b| b.id.clone()).collect();
        let stone = s.want.values().next().unwrap().clone();
        for (lacks, able, puts) in [(0, true, false), (1, true, false), (0, false, false), (1, false, true)] {
            let m = &mut y.boss;
            for (i, n) in [(0, 30), (1, 10)] { m.bots.get_mut(&ids[i]).unwrap().state.as_mut().unwrap().bag = Goods::from([(stone.clone(), n)]); }
            let nobody = BTreeSet::new();
            let desk = &mut Desk { called: &nobody, now: 1000, bots: &m.bots, stores: &mut m.stores, rules: &m.rules, leases: &m.leases, next: &mut m.next, looks: vec![], looked: &mut m.looked, job: 1, far: vec![], who: None };
            let mut b = Build::new(s.clone(), Cut::for_crew(s.want.len(), 2));
            for p in &mut b.parts { (p.need, p.extra, p.asked) = (Some(Goods::new()), 0, None); }
            let there = have(&desk.stores.all_free(), &stone);
            (b.parts[0].need, b.parts[0].by) = (Some(Goods::from([(stone.clone(), 10 + there + lacks)])), Some((ids[1].clone(), 1)));
            if !able { b.parts[0].no.push(ids[0].clone()); }
            let hand = b.choose(desk, &ids[0], 2);
            assert_eq!(hand.is_some_and(|h| matches!(h.act, Act::Put { .. })), puts, "the other one lacks {lacks}, and it could do it itself: {able}");
        }
    }
    #[test]
    fn fills_the_gaps_before_it_clears_up() {
        use crate::yard::{Wire, plays, world::Block};
        for seed in 1..5 {
            let (mut y, s) = plays::stocked(designs::hall, 4, seed, Wire::default());
            y.warm_up();
            let id = y.boss.add("build", Build::new(s.clone(), Cut::for_crew(s.want.len(), 4)), None).unwrap();
            let low: Vec<Pos> = s.want.keys().filter(|p| p.y == s.area.min.y + 1).take(3).copied().collect();
            let half = y.run(plays::MOST, |y| s.want.keys().filter(|p| y.world.get(**p) != Block::Air).count() * 3 > s.want.len() * 2);
            assert!(half.is_some(), "{seed}");
            for p in &low { y.world.set(*p, Block::Air); } // somebody came through there
            let says = |y: &crate::yard::Yard, what: &str| matches!(y.boss.stage(id), Some(Stage::Going(t)) if t == what);
            assert!(y.run(plays::MOST, |y| says(y, "looking for what they climbed on")).is_some(), "{seed}");
            assert!(s.want.keys().all(|p| y.world.get(*p) != Block::Air), "{seed}: {:?}", s.want.keys().filter(|p| y.world.get(**p) == Block::Air).collect::<Vec<_>>());
            assert!(y.run(plays::MOST, |y| plays::over(y, id)).is_some(), "{seed}: hangs");
            assert!(plays::right(&y, &s), "{seed}: {:?}", y.boss.stage(id));
        }
    }
    #[test]
    fn what_is_left_over_goes_back_into_the_chest() {
        use crate::yard::{Wire, plays};
        for seed in 1..4 {
            let (mut y, s) = plays::site(designs::cottage, 4, seed, Wire::default());
            y.warm_up();
            let id = y.boss.add("build", Build::new(s.clone(), Cut::for_crew(s.want.len(), 4)), None).unwrap();
            assert!(y.run(plays::MOST, |y| plays::over(y, id)).is_some(), "{seed}: hangs");
            y.run(200, |_| false);
            let still: Vec<(String, Goods)> = y.bots.iter().map(|b| (b.id.clone(), y.boss.bots[&b.id].bag().iter().filter(|(k, _)| s.want.values().any(|w| w == *k)).map(|(k, n)| (k.clone(), *n)).collect())).filter(|(_, g): &(String, Goods)| !g.is_empty()).collect();
            assert!(still.is_empty(), "{seed}: {still:?}");
        }
    }
    #[test]
    fn nobody_digs_its_way_down_with_what_is_left_over() {
        use crate::yard::{Wire, plays};
        let (mut y, s) = plays::site(designs::hall, 4, 3, Wire::default());
        y.warm_up();
        let low = s.want.keys().map(|p| p.y).min().unwrap();
        let b = Build::new(s.clone(), Cut::for_crew(s.want.len(), 4));
        let at = |y: i32| Pos { x: s.area.min.x, y, z: s.area.min.z };
        assert!(b.big() && b.gets_down(at(low)) && b.gets_down(at(low + 1)) && !b.gets_down(at(low + 5)));
        let id = y.boss.add("build", b, None).unwrap();
        let (mut brings, mut looks) = (false, false);
        assert!(y.run(plays::MOST, |y| {
            let Some(Stage::Going(t)) = y.boss.stage(id) else { return plays::over(y, id) };
            (brings, looks) = (brings || t == "bringing back what is left", brings && t == "looking it all over" || looks);
            false
        }).is_some(), "hangs");
        assert!(brings && looks, "{brings} {looks}: nobody has looked what they did on their way");
        assert!(plays::right(&y, &s));
    }
    #[test]
    fn what_nobody_has_waits_for_the_next_round() {
        let (_, s) = crate::yard::plays::site(|o| designs::hall(o), 2, 11, crate::yard::Wire::default());
        let stone = s.want.values().next().unwrap().clone();
        let mut b = Build::new(s.clone(), Cut::for_crew(s.want.len(), 2));
        (b.parts[0].need, b.parts[0].extra) = (Some(Goods::from([(stone.clone(), 1)])), 20);
        assert!(b.settled(0, &Goods::new()) && !b.settled(0, &Goods::from([(stone.clone(), 1)])), "before they take away what they climbed on");
        b.round = 1;
        assert!(!b.settled(0, &Goods::new()), "what is too much has to go then");
    }
    #[test]
    fn what_it_climbs_on_stays_only_for_what_somebody_has() {
        let (mut y, s) = crate::yard::plays::stocked(|o| designs::hall(o), 4, 11, crate::yard::Wire::default());
        y.warm_up();
        let ids: Vec<String> = y.bots.iter().map(|b| b.id.clone()).collect();
        let stone = s.want.values().next().unwrap().clone();
        for (lacks, stays) in [(stone, true), ("bedrock".to_string().into(), false)] {
            let (m, nobody) = (&mut y.boss, BTreeSet::new());
            let desk = &mut Desk { called: &nobody, now: 1000, bots: &m.bots, stores: &mut m.stores, rules: &m.rules, leases: &m.leases, next: &mut m.next, looks: vec![], looked: &mut m.looked, job: 1, far: vec![], who: None };
            let mut b = Build::new(s.clone(), Cut::for_crew(s.want.len(), 4));
            b.parts = tiles(&b.site, false);
            for p in &mut b.parts { (p.need, p.extra, p.saw) = (Some(Goods::from([(lacks.clone(), 1)])), 3, Some(ids[0].clone())); }
            (b.round, b.swept, b.joined, b.shared) = (1, true, true, SHARES);
            let acts = b.plan(desk, &ids).acts;
            let leaves: Vec<bool> = acts.values().filter_map(|(_, a)| match a { Act::Build { leave, .. } => Some(*leave), _ => None }).collect();
            assert!(!leaves.is_empty() && leaves.iter().all(|l| *l == stays), "{lacks}: {leaves:?}");
        }
    }
    #[test]
    fn whoever_has_no_dirt_left_gets_its_own_steps_back() {
        let (mut y, s) = crate::yard::plays::stocked(|o| designs::hall(o), 4, 11, crate::yard::Wire::default());
        y.warm_up();
        let ids: Vec<String> = y.bots.iter().map(|b| b.id.clone()).collect();
        for dirt in [0, 1] {
            let (m, nobody) = (&mut y.boss, BTreeSet::new());
            for b in m.bots.values_mut() { let bag = &mut b.state.as_mut().unwrap().bag; bag.remove(SCAFFOLD); for k in INSTEAD { bag.remove(k); } }
            let desk = &mut Desk { called: &nobody, now: 5000, bots: &m.bots, stores: &mut m.stores, rules: &m.rules, leases: &m.leases, next: &mut m.next, looks: vec![], looked: &mut m.looked, job: 1, far: vec![], who: None };
            let mut b = Build::new(s.clone(), Cut::for_crew(s.want.len(), 4));
            let done = b.parts.len() / 2;
            let (dirt_in, most) = (Goods::from([(SCAFFOLD.into(), 1)]), Goods::from([(SCAFFOLD.into(), 6400)]));
            while let Some((c, _)) = desk.stores.find(&dirt_in, s.area.min) { let t = desk.task(); desk.stores.book(c, t, most.clone()); } // somebody else gets all of it
            assert_eq!(have(&desk.stores.all_free(), SCAFFOLD), 0);
            for (i, p) in b.parts.iter_mut().enumerate() { p.need = Some(if i < done { Goods::new() } else { let mut g = Goods::new(); for (_, w) in s.want.iter().filter(|(at, _)| p.area.has(**at)) { plus(&mut g, &Goods::from([(w.clone(), 1)])); } g }); }
            b.climbed = ids.iter().cloned().collect();
            if dirt > 0 { b.back = ids.iter().map(|b| (b.clone(), Back { at: 4500, short: true, low: false })).collect(); }
            b.plan(desk, &ids);
            let back: Vec<&Hand> = b.hands.values().filter(|h| Build::gets_steps_back(h)).collect();
            assert_eq!(back.len(), if dirt > 0 { 0 } else { 1 }, "one of them, and not again right away");
            for h in back { let Act::Build { off, leave, .. } = &h.act else { unreachable!() }; assert!(!leave && off.len() == b.parts.len() - done); }
        }
    }
    #[test]
    fn whoever_has_nothing_to_do_fills_gaps_while_the_last_of_it_is_built() {
        let (mut y, s) = crate::yard::plays::stocked(|o| designs::hall(o), 4, 11, crate::yard::Wire::default());
        y.warm_up();
        let ids: Vec<String> = y.bots.iter().map(|b| b.id.clone()).collect();
        let (m, nobody) = (&mut y.boss, BTreeSet::new());
        let desk = &mut Desk { called: &nobody, now: 5000, bots: &m.bots, stores: &mut m.stores, rules: &m.rules, leases: &m.leases, next: &mut m.next, looks: vec![], looked: &mut m.looked, job: 1, far: vec![], who: None };
        let (high, block) = s.want.iter().max_by_key(|(p, _)| p.y).map(|(p, w)| (*p, w.clone())).expect("a hall");
        let begin = || {
            let mut b = Build::new(s.clone(), Cut::for_crew(s.want.len(), 4));
            b.climbed = ids.iter().cloned().collect();
            b.crew = b.climbed.clone();
            let i = b.parts.iter().position(|p| p.area.has(high)).expect("somebody's");
            for p in &mut b.parts { p.need = Some(Goods::new()); }
            (b.parts[i].need, b.parts[i].by) = (Some(Goods::from([(block.clone(), 1)])), Some((ids[0].clone(), 7)));
            b.hands.insert(ids[0].clone(), Hand { task: 7, act: Act::Build { site: s.clone(), area: b.parts[i].area, off: vec![], leave: true, steps: vec![] }, part: Some(i), chest: false });
            b.idle = ids[1..].iter().map(|b| (b.clone(), 5000 - IDLE - 1)).collect();
            let at = b.parts[i].area;
            (b, at)
        };
        let all = Goods::from([(block.clone(), 9)]);
        let (mut b, at) = begin();
        b.fills_early(desk, &all);
        assert!(b.fills && b.early);
        assert_eq!(b.hands[&ids[0]].part, Some(0));
        assert!(b.parts[0].area == at && b.parts[0].by.is_some() && b.parts[0].under.is_empty());
        assert!(b.parts.len() > 1 && b.parts[1..].iter().all(|p| p.need.is_none() && !p.area.meets(&at)), "nobody looks where it builds");
        let (mut b, _) = begin();
        b.idle = ids[1..].iter().map(|b| (b.clone(), 5000 - IDLE)).collect();
        b.fills_early(desk, &all);
        assert!(!b.fills, "a moment without work is no reason");
        let (mut b, _) = begin();
        for p in &mut b.parts { if p.by.is_none() { p.need = Some(Goods::from([(block.clone(), 1)])); } }
        b.fills_early(desk, &all);
        assert!(!b.fills, "there is something to build");
        let (mut b, _) = begin();
        let i = b.parts.iter().position(|p| p.by.is_some()).expect("its own");
        b.parts[i].need = Some(Goods::from([(block.clone(), s.want.len() as u32 / NEARLY as u32 + 1)]));
        b.fills_early(desk, &all);
        assert!(!b.fills, "most of it isn't there yet");
    }
    #[test]
    fn for_the_last_gap_high_up_whoever_has_dirt_goes() {
        let (mut y, s) = crate::yard::plays::stocked(|o| designs::hall(o), 4, 11, crate::yard::Wire::default());
        y.warm_up();
        let ids: Vec<String> = y.bots.iter().map(|b| b.id.clone()).collect();
        for rich in 0..ids.len() {
            let (m, nobody) = (&mut y.boss, BTreeSet::new());
            let mut b = Build::new(s.clone(), Cut::for_crew(s.want.len(), 4));
            b.fills = true;
            let (high, block) = s.want.iter().max_by_key(|(p, _)| p.y).map(|(p, w)| (*p, w.clone())).expect("a hall");
            let i = b.parts.iter().position(|p| p.area.has(high)).expect("somebody's");
            for p in &mut b.parts { p.need = Some(Goods::new()); }
            b.parts[i].need = Some(Goods::from([(block.clone(), 1)]));
            for (k, id) in ids.iter().enumerate() {
                let bag = &mut m.bots.get_mut(id).unwrap().state.as_mut().unwrap().bag;
                for k in INSTEAD { bag.remove(k); }
                bag.insert(block.clone(), 1);
                bag.insert(SCAFFOLD.into(), if k == rich { 32 } else { 2 });
            }
            let desk = &mut Desk { called: &nobody, now: 5000, bots: &m.bots, stores: &mut m.stores, rules: &m.rules, leases: &m.leases, next: &mut m.next, looks: vec![], looked: &mut m.looked, job: 1, far: vec![], who: None };
            b.plan(desk, &ids);
            assert_eq!(b.parts[i].by.as_ref().map(|b| &b.0), Some(&ids[rich]));
            b.hands.clear();
            (b.parts[i].by, b.fills, b.round, b.joined, b.swept) = (None, false, 1, true, true);
            b.plan(desk, &ids);
            assert_eq!(b.parts[i].by.as_ref().map(|b| &b.0), Some(&ids[rich]), "in a later round too");
        }
    }
    #[test]
    fn what_only_lies_around_they_all_pick_up_together() {
        let (mut y, s) = crate::yard::plays::stocked(|o| designs::hall(o), 4, 11, crate::yard::Wire::default());
        y.warm_up();
        let ids: Vec<String> = y.bots.iter().map(|b| b.id.clone()).collect();
        let (m, nobody) = (&mut y.boss, BTreeSet::new());
        let desk = &mut Desk { called: &nobody, now: 1000, bots: &m.bots, stores: &mut m.stores, rules: &m.rules, leases: &m.leases, next: &mut m.next, looks: vec![], looked: &mut m.looked, job: 1, far: vec![], who: None };
        let busy = |lying: u32, desk: &mut Desk| {
            let mut b = Build::new(s.clone(), Cut::for_crew(s.want.len(), 4));
            b.parts = tiles(&b.site, false);
            assert!(b.parts.len() >= 4);
            for p in &mut b.parts { (p.need, p.extra, p.lying, p.saw) = (Some(Goods::new()), 3, lying, Some(ids[0].clone())); }
            (b.round, b.swept, b.shared) = (1, true, SHARES);
            b.plan(desk, &ids);
            b.hands.values().filter_map(|h| h.part).collect::<BTreeSet<_>>().len()
        };
        assert_eq!(busy(3, desk), 4);
        assert_eq!(busy(2, desk), 1, "one of the three is a step");
    }
    #[test]
    fn whoever_stands_high_up_takes_the_steps_up_there() {
        let (mut y, s) = crate::yard::plays::stocked(|o| designs::hall(o), 4, 11, crate::yard::Wire::default());
        y.warm_up();
        let ids: Vec<String> = y.bots.iter().map(|b| b.id.clone()).collect();
        let a = s.area;
        let corner = |x: i32, y: i32| Pos { x: a.min.x + x, y: a.min.y + y, z: a.min.z + 1 };
        for (i, at) in [corner(1, 20), corner(a.max.x - a.min.x, 20), corner(2, 0), corner(8, 0)].into_iter().enumerate() { y.boss.bots.get_mut(&ids[i]).unwrap().state.as_mut().unwrap().at = at; }
        let mut b = Build::new(s.clone(), Cut::for_crew(s.want.len(), 4));
        let (m, nobody) = (&mut y.boss, BTreeSet::new());
        let desk = &mut Desk { called: &nobody, now: 1000, bots: &m.bots, stores: &mut m.stores, rules: &m.rules, leases: &m.leases, next: &mut m.next, looks: vec![], looked: &mut m.looked, job: 1, far: vec![], who: None };
        b.climbed = ids.iter().cloned().collect();
        assert!(b.sweep(desk));
        for p in &mut b.parts { (p.need, p.extra, p.asked) = (Some(Goods::new()), 10, None); }
        b.gathers = true;
        b.steps = (0..4).map(|i| corner(2, 16 + i)).chain((0..2).map(|i| corner(a.max.x - a.min.x - 1, 18 + i))).chain((0..20).map(|i| corner(i % 10, i / 10))).collect();
        let all = b.steps.clone();
        b.plan(desk, &ids);
        let of = |who: &str| b.parts.iter().filter(|p| p.only.as_deref() == Some(who)).flat_map(|p| p.zone.as_ref().unwrap().1.clone()).collect::<Vec<Pos>>();
        assert_eq!(of(&ids[0]).len() + of(&ids[1]).len(), 6, "up there");
        assert_eq!(of(&ids[2]).len() + of(&ids[3]).len(), 20, "down here");
        assert_eq!(b.parts.iter().flat_map(|p| p.zone.as_ref().unwrap().1.clone()).collect::<BTreeSet<Pos>>(), all);
        for p in &b.parts { let (off, steps) = p.zone.as_ref().unwrap(); assert!(!off.is_empty() && steps.iter().all(|s| !off.iter().any(|o| o.has(*s)))); }
        for (i, p) in b.parts.iter().enumerate() { for s in s.area.all() { let free = |p: &Part| !p.zone.as_ref().unwrap().0.iter().any(|o| o.has(s)); assert!(!free(p) || b.parts[i + 1..].iter().all(|q| !free(q)), "two of them at {s:?}"); } }
    }
    /// Somebody up on a flagpole was asked four times for the one on the other tower of a castle, and the other three stood there.
    #[test]
    fn the_next_one_tries_where_somebody_found_no_way() {
        let (mut y, s) = crate::yard::plays::stocked(|o| designs::hall(o), 4, 11, crate::yard::Wire::default());
        y.warm_up();
        let ids: Vec<String> = y.bots.iter().map(|b| b.id.clone()).collect();
        let (m, nobody) = (&mut y.boss, BTreeSet::new());
        let desk = &mut Desk { called: &nobody, now: 1000, bots: &m.bots, stores: &mut m.stores, rules: &m.rules, leases: &m.leases, next: &mut m.next, looks: vec![], looked: &mut m.looked, job: 1, far: vec![], who: None };
        let mut b = Build::new(s.clone(), Cut::for_crew(s.want.len(), 4));
        for p in &mut b.parts { p.need = Some(Goods::new()); }
        b.parts[0].need = Some(s.want.values().take(1).map(|w| (w.clone(), 1)).collect());
        for left in (0..4).rev() {
            b.parts[0].no = ids[..3 - left].to_vec();
            assert!((0..3 - left).all(|i| b.choose(desk, &ids[i], 4).is_none()), "{left}");
            assert!(b.choose(desk, &ids[3 - left], 4).is_some(), "{left}");
            b.parts[0].by = None;
        }
        b.parts[0].no = ids.clone();
        assert!(b.choose(desk, &ids[0], 4).is_some(), "all of them have tried, so once more");
    }
    /// One of four took all the steps down at a castle, and the others stood there and looked on.
    #[test]
    fn each_takes_the_steps_down_in_its_own_slice() {
        let (mut y, s) = crate::yard::plays::stocked(|o| designs::hall(o), 4, 11, crate::yard::Wire::default());
        y.warm_up();
        let ids: Vec<String> = y.bots.iter().map(|b| b.id.clone()).collect();
        let (m, nobody) = (&mut y.boss, BTreeSet::new());
        let desk = &mut Desk { called: &nobody, now: 1000, bots: &m.bots, stores: &mut m.stores, rules: &m.rules, leases: &m.leases, next: &mut m.next, looks: vec![], looked: &mut m.looked, job: 1, far: vec![], who: None };
        for (steps, hands) in [(1, 1), (2, 2), (10, 4), (100, 4)] {
            let mut b = Build::new(s.clone(), Cut::for_crew(s.want.len(), 4));
            b.climbed = ids.iter().cloned().collect();
            assert!(b.sweep(desk));
            for p in &mut b.parts { (p.need, p.extra, p.asked) = (Some(Goods::new()), steps as u32, None); }
            (b.gathers, b.steps) = (true, s.area.all().step_by(s.area.all().count() / steps).take(steps).collect());
            let acts = b.plan(desk, &ids).acts;
            let work: Vec<_> = acts.values().filter_map(|(_, a)| match a { Act::Build { area, off, leave, steps, .. } => Some((*area, off.clone(), *leave, steps.clone())), _ => None }).collect();
            assert_eq!(work.len(), hands, "{work:?}");
            for (area, off, leave, mine) in &work {
                assert!(*area == s.area && !leave && off.len() == hands - 1);
                assert!(off.iter().all(|o| o.size()[0] >= WIDE_SLICE && (o.size()[1] >= HIGH_SLICE || o.size()[1] == s.area.size()[1])));
                assert!(mine.iter().all(|p| s.area.has(*p) && !off.iter().any(|o| o.has(*p))), "{mine:?} {off:?}");
            }
            assert_eq!(work.iter().map(|w| w.3.len()).sum::<usize>(), b.steps.len(), "every one of them");
        }
    }
    /// At a castle one was at it for five minutes after the other three were done with theirs.
    #[test]
    fn shares_the_rest_out_again_when_the_others_are_done() {
        let (mut y, s) = crate::yard::plays::stocked(|o| designs::hall(o), 4, 11, crate::yard::Wire::default());
        y.warm_up();
        let ids: Vec<String> = y.bots.iter().map(|b| b.id.clone()).collect();
        let (m, nobody) = (&mut y.boss, BTreeSet::new());
        let desk = &mut Desk { called: &nobody, now: 1000, bots: &m.bots, stores: &mut m.stores, rules: &m.rules, leases: &m.leases, next: &mut m.next, looks: vec![], looked: &mut m.looked, job: 1, far: vec![], who: None };
        let mut b = Build::new(s.clone(), Cut::for_crew(s.want.len(), 4));
        b.climbed = ids.iter().cloned().collect();
        assert!(b.sweep(desk));
        b.swept = true;
        let all: Vec<Pos> = s.area.all().step_by(s.area.all().count() / 100).take(100).collect();
        for p in &mut b.parts { (p.need, p.extra, p.asked) = (Some(Goods::new()), 100, None); }
        (b.gathers, b.steps) = (true, all.iter().copied().collect());
        b.plan(desk, &ids);
        assert_eq!(b.parts.len(), 4);
        let rest: Vec<Pos> = b.parts[0].zone.as_ref().unwrap().1.clone();
        for p in &mut b.parts[1..] { p.extra = 0; }
        desk.now += SHARE_AFTER - 1;
        b.plan(desk, &ids);
        assert!(!b.gathers, "a moment ago they did");
        desk.now += 1;
        b.parts[0].extra = SHARE_AGAIN - 1;
        b.plan(desk, &ids);
        assert!(!b.gathers, "so few are for one");
        (b.parts[0].extra, b.shared_with) = (rest.len() as u32, rest.len() as u32);
        b.plan(desk, &ids);
        assert!(!b.gathers, "no fewer than the last time: it may be on its way up to the last one");
        (b.parts[0].extra, b.shared_with) = (SHARE_AGAIN - 1, u32::MAX);
        b.parts[1].extra = SHARE_AGAIN - 1;
        b.plan(desk, &ids);
        assert!(!b.gathers, "both count the same few");
        b.parts[1].extra = 0;
        // That is how it looks after a later look, when one of them has found all of it.
        for p in &mut b.parts { p.zone = None; }
        b.parts.truncate(1);
        b.sharers.clear();
        b.helped = ids.iter().cloned().collect();
        b.parts[0].extra = rest.len() as u32;
        b.plan(desk, &ids);
        assert!(b.gathers && b.parts.len() == 4 && b.parts.iter().all(|p| p.need.is_none()), "all of them are asked again");
        for p in &mut b.parts { (p.need, p.extra, p.asked) = (Some(Goods::new()), rest.len() as u32, None); }
        b.steps = rest.iter().copied().collect();
        b.plan(desk, &ids);
        assert!(!b.gathers && b.parts.len() > 1, "{}", b.parts.len());
        assert_eq!(b.parts.iter().map(|p| p.zone.as_ref().unwrap().1.len()).sum::<usize>(), rest.len(), "every one of them");
    }
    #[test]
    fn the_last_steps_high_up_are_for_one_with_dirt() {
        let (mut y, s) = crate::yard::plays::stocked(|o| designs::hall(o), 4, 11, crate::yard::Wire::default());
        y.warm_up();
        let ids: Vec<String> = y.bots.iter().map(|b| b.id.clone()).collect();
        let low = s.want.keys().map(|p| p.y).min().expect("a hall");
        let high: BTreeSet<Pos> = s.area.all().filter(|p| p.y == s.area.max.y && p.y > low + 2).take(3).collect();
        assert_eq!(high.len(), 3);
        for rich in 0..ids.len() {
            let (m, nobody) = (&mut y.boss, BTreeSet::new());
            for (k, id) in ids.iter().enumerate() {
                let st = m.bots.get_mut(id).unwrap().state.as_mut().unwrap();
                st.bag.remove(SCAFFOLD);
                if k == rich { st.bag.insert(SCAFFOLD.into(), 20); }
            }
            let desk = &mut Desk { called: &nobody, now: 1000, bots: &m.bots, stores: &mut m.stores, rules: &m.rules, leases: &m.leases, next: &mut m.next, looks: vec![], looked: &mut m.looked, job: 1, far: vec![], who: None };
            let mut b = Build::new(s.clone(), Cut::for_crew(s.want.len(), 4));
            b.climbed = ids.iter().cloned().collect();
            assert!(b.sweep(desk));
            b.swept = true;
            for p in &mut b.parts { (p.need, p.extra, p.asked) = (Some(Goods::new()), 3, None); }
            (b.gathers, b.steps) = (true, high.clone());
            b.plan(desk, &ids);
            assert_eq!(b.parts.iter().filter_map(|p| p.only.as_ref()).collect::<Vec<_>>(), [&ids[rich]]);
            // One that has used up all of its own on the way is asked no longer.
            let poor = ids[(rich + 1) % ids.len()].clone();
            (b.parts[0].only, b.parts[0].by) = (Some(poor.clone()), Some((poor, 1)));
            desk.now += 2 * SHARE_AFTER;
            b.shares_again(desk, &Goods::new());
            assert!(!b.gathers, "it may just be on its way");
            desk.now += 1;
            b.shares_again(desk, &Goods::new());
            assert!(b.gathers, "one of the others has enough");
            // Nor one that has found no way.
            (b.gathers, b.joined) = (false, true);
            b.parts.truncate(1);
            (b.parts[0].need, b.parts[0].extra, b.parts[0].tries, b.parts[0].only) = (Some(Goods::new()), 3, 1, Some(ids[(rich + 1) % ids.len()].clone()));
            desk.now += SHARE_AFTER;
            b.shares_again(desk, &Goods::new());
            assert!(!b.gathers, "so few are for one");
            b.failed.insert(ids[(rich + 1) % ids.len()].clone());
            b.shares_again(desk, &Goods::new());
            assert!(b.gathers, "somebody else goes");
        }
    }
    /// One stood on top of a pile in the stairwell of a keep while another took it out from below, and both were stuck.
    #[test]
    fn a_pile_of_steps_is_for_one_of_them() {
        let (mut y, s) = crate::yard::plays::stocked(|o| designs::hall(o), 4, 11, crate::yard::Wire::default());
        y.warm_up();
        let mut high = (*s).clone();
        high.area.max.y = high.area.min.y + 29;
        let s = std::sync::Arc::new(high);
        let ids: Vec<String> = y.bots.iter().map(|b| b.id.clone()).collect();
        let (m, nobody) = (&mut y.boss, BTreeSet::new());
        let desk = &mut Desk { called: &nobody, now: 1000, bots: &m.bots, stores: &mut m.stores, rules: &m.rules, leases: &m.leases, next: &mut m.next, looks: vec![], looked: &mut m.looked, job: 1, far: vec![], who: None };
        let mut b = Build::new(s.clone(), Cut::for_crew(s.want.len(), 4));
        let low = s.area.min;
        let at = |x: i32, y: i32| Pos { x: low.x + x, y: low.y + y, z: low.z + 2 };
        b.steps = (0..18).map(|y| at(2 + y % 2, y)).collect();
        assert_eq!(b.levels(desk, &ids).len(), 1, "one pile, however high it is");
        b.steps.extend((20..28).map(|y| at(9, y)));
        let levels = b.levels(desk, &ids);
        assert!(levels.len() > 1);
        for (p, _) in b.piles() { assert_eq!(levels.iter().filter(|l| l.2.iter().any(|s| p.has(*s))).count(), 1, "{p:?}"); }
    }
    /// At a hall one had died and left fifty things lying there. They count as extra, so nobody shared, and one took all the steps away alone.
    #[test]
    fn what_lies_around_keeps_nobody_from_sharing() {
        let (mut y, s) = crate::yard::plays::stocked(|o| designs::hall(o), 4, 11, crate::yard::Wire::default());
        y.warm_up();
        let ids: Vec<String> = y.bots.iter().map(|b| b.id.clone()).collect();
        let a = s.area;
        let mut b = Build::new(s.clone(), Cut::for_crew(s.want.len(), 4));
        let (m, nobody) = (&mut y.boss, BTreeSet::new());
        let desk = &mut Desk { called: &nobody, now: 1000, bots: &m.bots, stores: &mut m.stores, rules: &m.rules, leases: &m.leases, next: &mut m.next, looks: vec![], looked: &mut m.looked, job: 1, far: vec![], who: None };
        b.climbed = ids.iter().cloned().collect();
        assert!(b.sweep(desk));
        for p in &mut b.parts { (p.need, p.extra, p.asked) = (Some(Goods::new()), 90, None); }
        b.gathers = true;
        b.steps = [(1, 1), (a.max.x - a.min.x - 1, 1), (1, a.max.z - a.min.z - 1), (a.max.x - a.min.x - 1, a.max.z - a.min.z - 1)].into_iter().flat_map(|(x, z)| (0..6).map(move |y| Pos { x: a.min.x + x, y: a.min.y + y, z: a.min.z + z })).collect();
        b.plan(desk, &ids);
        assert!(b.parts.iter().filter(|p| p.zone.is_some()).count() > 1, "{}", b.parts.len());
    }
    /// At a castle two of four had nothing to do, and the other two took more than half an hour.
    #[test]
    fn each_clears_up_at_a_tower_of_its_own() {
        let (mut y, s) = crate::yard::plays::stocked(|o| designs::hall(o), 4, 11, crate::yard::Wire::default());
        y.warm_up();
        let mut wide = (*s).clone();
        wide.area.max = Pos { x: wide.area.min.x + 28, y: wide.area.min.y + 24, z: wide.area.min.z + 28 };
        let s = std::sync::Arc::new(wide);
        let ids: Vec<String> = y.bots.iter().map(|b| b.id.clone()).collect();
        let (m, nobody) = (&mut y.boss, BTreeSet::new());
        let desk = &mut Desk { called: &nobody, now: 1000, bots: &m.bots, stores: &mut m.stores, rules: &m.rules, leases: &m.leases, next: &mut m.next, looks: vec![], looked: &mut m.looked, job: 1, far: vec![], who: None };
        let mut b = Build::new(s.clone(), Cut::for_crew(s.want.len(), 4));
        let low = s.area.min;
        // A pile at each tower, and a bridge between two of them.
        for (x, z) in [(2, 2), (26, 2), (2, 26), (26, 26)] { b.steps.extend((0..12).map(|y| Pos { x: low.x + x, y: low.y + y, z: low.z + z })); }
        b.steps.extend((8..20).map(|x| Pos { x: low.x + x, y: low.y + 9, z: low.z + 26 }));
        let levels = b.levels(desk, &ids);
        assert_eq!(levels.len(), 4);
        assert!(levels.iter().all(|l| l.2.len() >= 12), "{:?}", levels.iter().map(|l| l.2.len()).collect::<Vec<_>>());
        assert_eq!(levels.iter().map(|l| l.2.len()).sum::<usize>(), b.steps.len());
        for (i, a) in levels.iter().enumerate() { for b in &levels[..i] { assert!(!a.1.meets(&b.1) && a.0 != b.0); } }
    }
    /// Outside a keep one stood on a step and had no way down, and another wanted that step. So the other three waited for it until the end.
    #[test]
    fn nobody_waits_for_ever_for_one_who_stands_in_the_way() {
        let (mut y, s) = crate::yard::plays::stocked(|o| designs::hall(o), 4, 11, crate::yard::Wire::default());
        y.warm_up();
        let ids: Vec<String> = y.bots.iter().map(|b| b.id.clone()).collect();
        let (m, nobody) = (&mut y.boss, BTreeSet::new());
        let mut b = Build::new(s.clone(), Cut::for_crew(s.want.len(), 4));
        b.parts = vec![b.taking(&ids[0], vec![], vec![s.area.min])];
        let mut times = 0;
        while !b.settled(0, &Goods::new()) {
            times += 1;
            assert!(times < 40, "for ever");
            let report = &mut m.bots.get_mut(&ids[0]).unwrap().state.as_mut().unwrap().report;
            *report = Report { task: times, how: How::Stuck(Why::InTheWay { who: ids[1].clone(), at: s.area.min }), need: Goods::new(), extra: 1 };
            b.parts[0].by = Some((ids[0].clone(), times));
            b.hands.insert(ids[0].clone(), Hand { task: times, act: Act::Halt, part: Some(0), chest: false });
            let desk = &mut Desk { called: &nobody, now: 1000 * times as i64, bots: &m.bots, stores: &mut m.stores, rules: &m.rules, leases: &m.leases, next: &mut m.next, looks: vec![], looked: &mut m.looked, job: 1, far: vec![], who: None };
            assert!(!b.follow(desk, &ids[0]));
        }
        assert!(times > 10, "it mostly goes away by itself, {times}");
    }
    /// High up in a keep one without work stood where somebody wanted to build. It was sent down to the ground, and as there was no way without breaking
    /// anything it dug one, down through eight blocks of the wall.
    #[test]
    fn whoever_is_in_the_way_high_up_only_steps_aside_and_breaks_nothing() {
        for high in [12, 1] {
            let (mut y, s) = crate::yard::plays::stocked(|o| designs::hall(o), 4, 11, crate::yard::Wire::default());
            y.warm_up();
            let m = &mut y.boss;
            m.add("build", Build::new(s.clone(), Cut::for_crew(s.want.len(), 4)), None).expect("not stopped");
            let id = m.bots.keys().next().unwrap().clone();
            let at = s.area.min.add(6, high, 6);
            m.bots.get_mut(&id).unwrap().state.as_mut().unwrap().at = at;
            let mut ways = vec![];
            for n in 0..12 {
                let mut acts = BTreeMap::new();
                m.park(n, &[id.clone()], &mut acts);
                let (_, task, act) = acts.remove(&id).expect("it goes");
                let Act::Go { to, gently, .. } = act.clone() else { panic!("{act:?}") };
                ways.push((to, gently));
                let bot = m.bots.get_mut(&id).unwrap();
                bot.state.as_mut().unwrap().report = Report { task, how: How::Stuck(Why::NoWay), need: Goods::new(), extra: 0 };
                bot.order = Some(Order { bot: id.clone(), n: task, until: 1000, task, act });
            }
            let digs: Vec<_> = ways.iter().enumerate().filter(|(_, w)| !w.1).collect();
            assert!(!digs.is_empty() && digs.iter().all(|(i, w)| *i >= 4 && (high < 4 || *i >= 8 && w.0.y == at.y)), "only when there is no way at all, and high up only to beside it: {ways:?}");
            assert_eq!(ways[0].0.y == at.y, high > 4, "first beside where it is: {ways:?}");
            assert!(ways.iter().all(|w| w.0.y != at.y || s.area.covers(w.0)), "and not out into the air: {ways:?}");
            // and from where it stands beside it already
            let m = &mut y.boss;
            let bot = m.bots.get_mut(&id).unwrap();
            (bot.order, bot.state.as_mut().unwrap().at) = (None, Pos { x: s.area.max.x + 5, ..at });
            let mut acts = BTreeMap::new();
            m.park(100, &[id.clone()], &mut acts);
            let Act::Go { to, .. } = acts.remove(&id).expect("it goes").2 else { panic!() };
            assert_eq!(to.x < s.area.max.x + 5, high > 4, "{to:?}");
            assert!(ways.iter().any(|w| w.0.y == s.area.min.y), "and down, if there is a way: {ways:?}");
        }
    }
    /// The next part began only when the last cobblestone that somebody had climbed on was gone.
    #[test]
    fn others_go_on_while_somebody_takes_its_own_steps_away() {
        let site = designs::read(crate::place::at(5, 3, 5), &(0..40).map(|i| format!("{} {} 0 stone_bricks\n", i % 8, i / 8)).collect::<String>());
        let mut b = Build::new(site, Cut { blocks: 48, high: STOREY, ..Cut::default() });
        let (low, high) = (b.parts.iter().position(|p| p.under.is_empty()).unwrap(), b.parts.iter().position(|p| !p.under.is_empty()).unwrap());
        for p in &mut b.parts { p.need = Some(Goods::from([("stone_bricks".into(), 5)])); }
        let got = Goods::from([("stone_bricks".into(), 64)]);
        assert!(!b.ready(high, &got));
        (b.parts[low].need, b.parts[low].extra) = (Some(Goods::new()), 7);
        assert!(b.ready(high, &got));
        assert!(!b.settled(low, &got), "and it still has to take them away");
    }
    #[test]
    fn each_flag_of_a_castle_is_a_part() {
        let mut t = String::new();
        for (x, z) in [(0, 0), (20, 0), (0, 20), (20, 20)] { for y in 0..3 { t += &format!("{x} {y} {z} oak_fence\n{} {y} {z} red_wool\n", x + 1); } }
        let site = designs::read(crate::place::at(5, 3, 5), &t);
        let parts = split(&site, &Cut { blocks: 80, high: 5, ..Cut::default() });
        assert_eq!(parts.len(), 4);
        assert!(parts.iter().all(|p| p.area.size()[0] == 2 && p.area.size()[2] == 1));
    }
    #[test]
    fn every_block_belongs_to_one_part() {
        for site in [designs::cottage(crate::place::at(5, 3, 5)), designs::hall(crate::place::at(5, 3, 5)), designs::tower(crate::place::at(5, 3, 5))] {
            for blocks in [8, 24, 36, 80] { for high in [1, 2, 3, 5] {
                let parts = split(&site, &Cut { blocks, high, ..Cut::default() });
                for p in site.want.keys() { assert_eq!(parts.iter().filter(|q| q.area.has(*p)).count(), 1, "{} {blocks} {high} {p:?}", site.name); }
                for (i, a) in parts.iter().enumerate() { for b in &parts[..i] { assert!(!a.area.meets(&b.area), "{} {:?} {:?}", site.name, a.area, b.area); } }
                // Done in some order, every part gets its turn.
                let mut done = vec![false; parts.len()];
                loop {
                    let next: Vec<usize> = (0..parts.len()).filter(|i| !done[*i] && parts[*i].under.iter().all(|u| done[*u]) && parts[*i].hold.iter().all(|h| h.is_empty() || h.iter().any(|u| done[*u]))).collect();
                    if next.is_empty() { break; }
                    for i in next { done[i] = true; }
                }
                assert!(done.iter().all(|d| *d), "{} {blocks} {high}: {:?}", site.name, parts.iter().zip(&done).filter(|(_, d)| !**d).map(|(p, _)| p.area).collect::<Vec<_>>());
            } }
            for a in [tiles(&site, false), tiles(&site, true)] { for p in site.area.all() { assert_eq!(a.iter().filter(|q| q.area.has(p)).count(), 1); } }
        }
    }
}
