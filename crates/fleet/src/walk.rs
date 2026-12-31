//! Bots on foot: building, farming, fishing. Somebody else plans that, behind [`Walkers`]. This is the seam between the two.
//!
//! - **A bot belongs to one planner at a time**, the swarm planner or the one here. [`Known::walks`] says which. Only the owner hears
//!   what the bot says about its orders, and only the owner's orders go out.
//! - **Every change of hands starts with a `halt` from the fleet itself.** It takes the next number, and whoever has the bot next
//!   counts on from there. So the bot never has two orders to choose from, and nothing older can come through.
//! - **There is one stop**, the fleet's. While it holds, nothing but `halt` gets past [`Fleet::pass`], whatever the planner here
//!   says. [`Goal::Release`] undoes it for both, and only a person can give that.
//! - The swarm planner sends down whoever has no rockets. It only does so with bots that have a job of its own, so for it a bot on
//!   foot is busy with job [`AFOOT`], which never exists.
//! - **All work on foot is in one dimension at a time**, and so are the chests. Nothing else in it says where its blocks are.

use crate::jobs::Shared;
use crate::place::word;
use crate::{Fleet, Goal, Going, Weight, Who, count};
use std::collections::{BTreeMap, BTreeSet};
use swarm_link::ground::{Area, Spot};
use swarm_link::{Act, Down, Order, Up};
use swarm_planner::{Bot, Job, JobId, Plan, Stage, Track, View};

/// Plans for bots on foot. It has no clock and no connection, and it can count its orders and jobs from one: the fleet turns the
/// numbers into what each bot expects, and back.
pub trait Walkers: Send {
    /// Takes a goal: build, farm or fish, with sorted corners. Nobody works on it yet. The number is its own. An error is for the
    /// person who asked, and then nothing has changed. `instead` are jobs that end with this one, because it takes all their bots.
    /// `bots` is how many will be on it.
    fn start(&mut self, goal: &Goal, bots: usize, instead: &[u32]) -> Result<u32, String>;
    /// This bot now works on that job and on no other.
    fn take(&mut self, bot: &str, job: u32);
    /// It works on that job too, and still on those that it has.
    fn also(&mut self, bot: &str, job: u32);
    /// This bot isn't its any more. It may still be busy with its last order until that runs out or it says something newer.
    fn leave(&mut self, bot: &str);
    fn end(&mut self, job: u32);
    fn stage(&self, job: u32) -> Option<Stage>;
    fn chest(&mut self, at: Spot);
    /// Ends every job. Everybody is told to halt, again and again, and `start` refuses until `release`.
    fn stop(&mut self);
    fn release(&mut self);
    /// The server's clock jumped: forget jobs, bots, chests and a stop. The last two are told again.
    fn restart(&mut self);
    /// Everything its bots say, from `hello` to `bye`. How far a bot is with its orders is in `work`, where an `n` of 0 means that
    /// it has none of them yet. The `order` in `state` can't tell that.
    fn hear(&mut self, msg: &Up, now: i64);
    /// Called on every server tick. Gives orders and looks. The `job` of an order names the piece of work: the same again means go on.
    fn tick(&mut self, now: i64) -> Vec<Down>;
}

/// What a bot on foot is busy with, as far as the swarm planner knows. Its own jobs count from one.
const AFOOT: JobId = 0;
/// The longest side of a field and of a pond, and the most of both from top to bottom.
const FIELD: i32 = 256;
const POND: i32 = 64;
const DEEP: i32 = 16;

pub(crate) struct Feet { crew: Box<dyn Walkers>, /** The numbers of jobs, here and there. */ jobs: BTreeMap<JobId, u32>, chests: BTreeSet<Spot>, /** Where all of that is, once a bot has said so. */ dim: Option<String> }

/// Keeps a job on foot on the swarm planner's list, so that it has a number, a stage and an end like the others. It takes no bots.
struct OnFoot(Shared);
impl Job for OnFoot {
    fn size(&self) -> (usize, usize) { (0, 0) }
    fn fits(&self, _: &Bot, _: &BTreeMap<String, Track>, _: i64) -> Option<f64> { None }
    fn plan(&mut self, _: &View) -> Plan { Plan { stage: self.0.lock().over.clone().unwrap_or(Stage::Waiting("starting".into())), acts: BTreeMap::new(), net: vec![] } }
}

pub(crate) const STANDING: &str = "standing still";
fn words(act: &Act) -> &'static str {
    match act { Act::Go { .. } => "walking", Act::Build { .. } => "building", Act::Farm { .. } => "farming", Act::Fish { .. } => "fishing", Act::Take { .. } => "fetching supplies", Act::Put { .. } => "putting things away", _ => STANDING }
}

fn place(p: Spot) -> Result<Spot, String> {
    if p[0].unsigned_abs().max(p[2].unsigned_abs()) > 30_000_000 { return Err("that is outside the world".into()); }
    if !(-64..=320).contains(&p[1]) { return Err(format!("there are no blocks at height {}", p[1])); }
    Ok(p)
}
/// The lowest and the highest corner.
fn sorted(a: Spot, b: Spot, longest: i32) -> Result<Area, String> {
    let (a, b) = (place(a)?, place(b)?);
    let (lo, hi): (Spot, Spot) = (std::array::from_fn(|i| a[i].min(b[i])), std::array::from_fn(|i| a[i].max(b[i])));
    for i in 0..3 { let (long, most) = (hi[i] - lo[i] + 1, if i == 1 { DEEP } else { longest }); if long > most { return Err(format!("that is {long} blocks {}, and {most} is the most", if i == 1 { "high" } else { "long" })); } }
    Ok([lo, hi])
}

impl Fleet {
    /// Plugs in whoever plans for bots on foot. Without that, goals for the ground are refused.
    pub fn with_walkers(mut self, crew: Box<dyn Walkers>) -> Fleet { self.feet = Some(Feet { crew, jobs: BTreeMap::new(), chests: BTreeSet::new(), dim: None }); self }

    pub(crate) fn walks(&self, bot: &str) -> bool { self.known.get(bot).is_some_and(|k| k.walks.is_some()) }

    /// The fleet's own order to stop. Whoever plans for this bot counts on from it.
    fn halt(&mut self, bot: &str) {
        let (Some(t), Some(k)) = (self.now, self.known.get_mut(bot)) else { return };
        k.top += 1;
        k.base = k.top;
        k.walks = k.walks.map(|_| STANDING);
        let o = Order { bot: bot.into(), n: k.top, t, until: t + self.planner.rules.good_for, job: "halt".into(), act: Act::Halt };
        self.send(bot.into(), Down::Order(o));
    }
    /// From here to nobody, or to the swarm planner.
    pub(crate) fn off_foot(&mut self, bot: &str) {
        if !self.walks(bot) { return; }
        self.halt(bot);
        if let Some(k) = self.known.get_mut(bot) { k.walks = None; }
        if let Some(f) = &mut self.feet { f.crew.leave(bot); }
    }

    /// Passes on what bots on foot say. True when that is nobody else's business.
    pub(crate) fn overhear(&mut self, bot: &str, msg: &Up) -> bool {
        let walks = self.walks(bot);
        if walks && let (Some(f), Some(now)) = (&mut self.feet, self.now) {
            // An order that this controller never gave: its number means nothing here.
            if !matches!(msg, Up::Work(r) if r.n > self.known[bot].top - self.known[bot].base) { f.crew.hear(msg, now); }
            if let Up::Cannot { why, .. } = msg && self.moans(bot, now) { self.say(Weight::Bad, format!("{bot} can't do its job: {why}")); }
        }
        matches!(msg, Up::Work(_) | Up::Chest { .. } | Up::Seen { .. }) || walks && matches!(msg, Up::Cannot { .. })
    }

    /// One tick on foot. Comes before the swarm planner's.
    pub(crate) fn step_on_foot(&mut self, t: i64) {
        let Some(mut f) = self.feet.take() else { return };
        for (id, k) in &self.known { if k.walks.is_some() && let Some(b) = self.planner.bots.get_mut(id) { b.job = Some(AFOOT); } }
        for w in self.works.iter().filter(|w| w.over.is_some()) { if let Some(job) = f.jobs.remove(&w.id) { f.crew.end(job); w.shared.lock().crew.clear(); } }
        for d in f.crew.tick(t) { self.pass(d, t); }
        for w in &self.works { if let Some(s) = f.jobs.get(&w.id).and_then(|j| f.crew.stage(*j)) { w.shared.lock().over = Some(s); } }
        self.feet = Some(f);
    }
    /// The one way out for orders on foot.
    fn pass(&mut self, mut d: Down, t: i64) {
        let (Down::Order(Order { bot, .. }) | Down::Look { bot, .. }) = &d else { return };
        let bot = bot.clone();
        let Some(k) = self.known.get_mut(&bot).filter(|k| k.walks.is_some()) else { return };
        if let Down::Order(o) = &mut d {
            if !o.act.on_foot() || self.stopped.is_some() && o.act != Act::Halt { return; }
            o.n += k.base;
            o.until = o.until.min(t + self.planner.rules.good_for);
            k.top = k.top.max(o.n);
            k.walks = Some(words(&o.act));
        }
        self.send(bot, d);
    }

    pub(crate) fn stop_on_foot(&mut self) {
        let Some(f) = &mut self.feet else { return };
        f.crew.stop();
        f.jobs.clear();
        for b in self.known.iter().filter(|k| k.1.walks.is_some()).map(|k| k.0.clone()).collect::<Vec<_>>() { self.halt(&b); }
    }
    pub(crate) fn release_on_foot(&mut self) { if let Some(f) = &mut self.feet { f.crew.release(); } }
    /// For a clock that jumped, before the swarm planner starts over. Nobody belongs to anybody then.
    pub(crate) fn restart_on_foot(&mut self, start: i64) {
        self.now = Some(start);
        for b in self.known.keys().cloned().collect::<Vec<_>>() { self.off_foot(&b); }
        if let Some(f) = &mut self.feet { f.crew.restart(); f.jobs.clear(); for c in &f.chests { f.crew.chest(*c); } }
    }

    /// Whether this is a job on foot that goes on.
    pub(crate) fn on_foot(&self, job: JobId) -> bool { self.feet.as_ref().is_some_and(|f| f.jobs.contains_key(&job)) && self.works.iter().any(|w| w.id == job && w.over.is_none()) }
    pub(crate) fn end_on_foot(&mut self, job: JobId) -> String {
        self.close(job, Going::Stopped, "ended");
        self.planner.stop(job, "ended");
        format!("Job {job} ended. Its bots stand still.")
    }
    /// Nothing can be done in two dimensions at once: the same numbers are another place there. Once no job goes on, the work can move,
    /// and the chests of the old place are forgotten. True when that happened.
    fn move_to(&mut self, crew: &[String]) -> Result<bool, String> {
        let Some(dim) = self.together(crew)?.map(|p| p.dim) else { return Ok(false) };
        let f = self.feet.as_ref().ok_or(NOBODY)?;
        let Some(old) = f.dim.as_ref().filter(|d| **d != dim) else { if let Some(f) = &mut self.feet { f.dim = Some(dim); } return Ok(false) };
        if self.works.iter().any(|w| w.over.is_none() && f.jobs.contains_key(&w.id)) { return Err(format!("there is work on foot in {} already, and it can't be in {} at the same time. End it first", word(old), word(&dim))); }
        let lost = !f.chests.is_empty();
        for b in self.known.keys().cloned().collect::<Vec<_>>() { self.off_foot(&b); }
        if let Some(f) = &mut self.feet { f.crew.restart(); f.jobs.clear(); f.chests.clear(); f.dim = Some(dim); if self.stopped.is_some() { f.crew.stop(); } }
        Ok(lost)
    }
    pub(crate) fn chest(&mut self, at: Spot) -> Result<String, String> {
        let at = place(at)?;
        if self.feet.is_none() { return Err(NOBODY.into()); }
        // It is where the bots are.
        let here: Vec<String> = self.known.iter().filter(|(_, k)| k.gone.is_none()).map(|(n, _)| n.clone()).collect();
        self.move_to(&here).map_err(|e| e.replace("Say who of them should go", "So nobody knows where that chest is"))?;
        // Once there is a chest everybody is sent there, and nothing takes it off the list again.
        if !here.iter().any(|n| self.planner.bots.get(n).is_some_and(|b| ["take", "put"].iter().all(|a| b.can.iter().any(|c| c == a)))) { return Err("no bot here knows how to use chests yet. Give them what they need yourself".into()); }
        let f = self.feet.as_mut().ok_or(NOBODY)?;
        if f.chests.insert(at) { f.crew.chest(at); }
        Ok(format!("There are supplies at {} {} {}.", at[0], at[1], at[2]))
    }

    /// Build, farm or fish. The last word counts, as in the air: whoever is called leaves what it did before.
    pub(crate) fn work(&mut self, mut goal: Goal, from: &str) -> Result<String, String> {
        let (who, act, text) = match &mut goal {
            Goal::Build { file, x, y, z, who, .. } => {
                // It names a file on every bot's computer, and goals don't only come from people.
                if file.is_empty() || file.len() > 100 || file.starts_with('.') || file.contains(['/', '\\', ':']) || file.chars().any(char::is_control) { return Err(format!("{file:?} is no file name. It has to be in Baritone's schematics folder, so leave out the path")); }
                place([*x, *y, *z])?;
                (who.clone(), "build", ["builds", "build"].map(|v| format!("{v} {file}")))
            }
            Goal::Farm { from, to, who } => {
                [*from, *to] = sorted(*from, *to, FIELD)?;
                // Only the soil was named. The crops stand on it.
                if from[1] == to[1] { to[1] += 1; }
                (who.clone(), "farm", ["farms", "farm"].map(|v| format!("{v} there")))
            }
            Goal::Fish { from, to, who, .. } => { [*from, *to] = sorted(*from, *to, POND)?; (who.clone(), "fish", ["fishes", "fish"].map(|v| format!("{v} there"))) }
            _ => return Err("that isn't work on foot".into()),
        };
        if self.feet.is_none() { return Err(NOBODY.into()); }
        let (crew, not) = self.able(&who, act)?;
        let lost = self.move_to(&crew)?;
        let Some(f) = &mut self.feet else { return Err(NOBODY.into()) };
        // From here on nothing can go wrong, so nobody is taken off anything for nothing.
        // Those who build already stay with that too, if they are asked to.
        let builds = |b: &String| self.works.iter().any(|w| w.over.is_none() && matches!(w.goal, Goal::Build { .. }) && w.shared.lock().crew.contains(b));
        let stay: BTreeSet<String> = if matches!(goal, Goal::Build { also: true, .. }) { crew.iter().filter(|b| builds(b)).cloned().collect() } else { BTreeSet::new() };
        let instead: Vec<u32> = self.works.iter().filter(|w| w.over.is_none() && !w.shared.lock().crew.iter().any(|b| stay.contains(b)) && w.shared.lock().crew.iter().all(|b| crew.contains(b))).filter_map(|w| f.jobs.get(&w.id).copied()).collect();
        let job = f.crew.start(&goal, crew.len(), &instead)?;
        // Whoever walks already is halted by `free`.
        for b in &crew { if !self.walks(b) { self.halt(b); } }
        self.free(crew.iter().filter(|b| !stay.contains(*b)).cloned().collect());
        let n = crew.len();
        for b in &crew {
            let on = stay.contains(b);
            if !on && let Some(k) = self.known.get_mut(b) { k.walks = Some(STANDING); }
            if let Some(f) = &mut self.feet { if on { f.crew.also(b, job); } else { f.crew.take(b, job); } }
        }
        let s = Shared::new(crew);
        let id = self.start(goal, from, s.clone(), OnFoot(s));
        if let Some(f) = &mut self.feet { f.jobs.insert(id, job); }
        Ok(format!("{}.{}", count(n, &text[0], &text[1]), not.map_or(String::new(), |w| format!(" Not everybody: {w}.")) + if lost { " The chests were somewhere else, so name new ones." } else { "" }))
    }
    /// Who of them can do this on foot, and why the others can't. Rockets and wings don't matter here.
    fn able(&self, who: &Who, act: &str) -> Result<(Vec<String>, Option<String>), String> {
        let chests = self.feet.as_ref().is_some_and(|f| !f.chests.is_empty());
        let why = |n: &String| {
            let b = self.planner.bots.get(n)?;
            let s = b.state.as_ref()?;
            // Saying nothing means the orders of the first days, and those are all for the air.
            let lacks = |a: &str| !b.can.iter().any(|c| c == a);
            if s.hp <= 0. { Some(format!("{n} is dead")) }
            else if s.gliding { Some(format!("{n} is in the air, so land it first")) }
            else if ["halt", "go", "look"].iter().any(|a| lacks(a)) { Some(format!("{n} can only fly")) }
            else { [act, "take", "put"].iter().take(if chests { 3 } else { 1 }).find(|a| lacks(a)).map(|a| format!("{n} doesn't know how to {a}{}", if *a == act { "" } else { " things" })) }
        };
        let (can, not): (Vec<String>, Vec<String>) = self.resolve(who, true)?.into_iter().partition(|n| why(n).is_none());
        let not = (!not.is_empty()).then(|| not.iter().take(3).filter_map(why).collect::<Vec<_>>().join(", "));
        if can.is_empty() { Err(not.unwrap_or_default()) } else { Ok((can, not)) }
    }
}
const NOBODY: &str = "nobody here can plan work on foot yet";

/// Without JSON and without a connection: messages go in and orders come out as they are.
#[cfg(test)]
mod tests {
    use super::*;
    use crate::{Mood, YOU};
    use std::sync::{Arc, Mutex};
    use swarm_link::ground::{How, Report};
    use swarm_link::{State, VERSION};

    /// Gives everybody who is on a job the same order over and over. A `rude` one ignores stops and orders strangers about.
    #[derive(Default)]
    struct Fake { rude: bool, /** Has every file. */ any: bool, stopped: bool, jobs: u32, n: u64, on: BTreeMap<String, Option<u32>>, stages: BTreeMap<u32, Stage>, log: Arc<Mutex<Vec<String>>> }
    impl Fake { fn note(&self, s: String) { self.log.lock().unwrap().push(s); } }
    impl Walkers for Fake {
        fn start(&mut self, goal: &Goal, _: usize, instead: &[u32]) -> Result<u32, String> {
            if let Goal::Build { file, .. } = goal && !self.any { return Err(format!("there is no {file}")); }
            if self.stopped { return Err("stopped".into()); }
            self.jobs += 1;
            if !instead.is_empty() { self.note(format!("{} instead of {instead:?}", self.jobs)); }
            self.stages.insert(self.jobs, Stage::Going("at it".into()));
            Ok(self.jobs)
        }
        fn take(&mut self, bot: &str, job: u32) { self.note(format!("take {bot} {job}")); self.on.insert(bot.into(), Some(job)); }
        fn also(&mut self, bot: &str, job: u32) { self.note(format!("also {bot} {job}")); }
        fn leave(&mut self, bot: &str) { self.note(format!("leave {bot}")); if !self.rude { self.on.remove(bot); } }
        fn end(&mut self, job: u32) { self.note(format!("end {job}")); self.on.values_mut().filter(|j| **j == Some(job)).for_each(|j| *j = None); self.stages.remove(&job); }
        fn stage(&self, job: u32) -> Option<Stage> { self.stages.get(&job).cloned() }
        fn chest(&mut self, at: Spot) { self.note(format!("chest {at:?}")); }
        fn stop(&mut self) { self.note("stop".into()); self.stopped = true; if !self.rude { self.on.values_mut().for_each(|j| *j = None); self.stages.clear(); } }
        fn release(&mut self) { self.note("release".into()); self.stopped = false; }
        fn restart(&mut self) { *self = Fake { rude: self.rude, log: self.log.clone(), ..Fake::default() }; self.note("restart".into()); }
        fn hear(&mut self, msg: &Up, _: i64) { match msg { Up::Work(r) => self.note(format!("{} has {}", r.bot, r.n)), Up::Bye { bot, .. } => self.note(format!("bye {bot}")), Up::Cannot { bot, n, .. } => self.note(format!("{bot} refuses {n}")), _ => {} } }
        fn tick(&mut self, now: i64) -> Vec<Down> {
            if now % 5 != 0 && !self.rude { return vec![]; }
            let area = [[0, 63, 0], [9, 64, 9]];
            self.on.iter().map(|(b, j)| { self.n += 1; Down::Order(Order { bot: b.clone(), n: self.n, t: now, until: now + 1000, job: format!("w{}", j.unwrap_or(0)), act: if j.is_some() { Act::Farm { area, seeds: None } } else { Act::Halt } }) }).collect()
        }
    }

    /// A bot as LINK.md has it, as far as orders go.
    struct Player { name: String, state: State, act: Act, job: String, until: i64, /** Every order it took. */ got: Vec<Order>, can: Vec<String>, online: bool }
    struct Try { fleet: Fleet, t: i64, bots: Vec<Player>, log: Arc<Mutex<Vec<String>>> }
    impl Try {
        /// The first `wings` of them have what they need to fly.
        fn new(names: &[&str], wings: usize, rude: bool) -> Try {
            let log = Arc::new(Mutex::new(vec![]));
            let mut t = Try { fleet: Fleet::new(None).with_walkers(Box::new(Fake { rude, log: log.clone(), ..Fake::default() })), t: 1000, bots: vec![], log };
            for (i, n) in names.iter().enumerate() {
                let state = State { bot: (*n).into(), p: [0.5, 64., 0.5], hp: 20., rockets: if i < wings { 64 } else { 0 }, wing: if i < wings { 432 } else { 0 }, ..State::default() };
                t.bots.push(Player { name: (*n).into(), state, act: Act::Halt, job: String::new(), until: 0, got: vec![], can: ["fly", "meet", "land", "halt", "go", "look", "farm", "fish", "build", "take", "put"].map(String::from).to_vec(), online: true });
                t.hello(i);
            }
            t.run(3);
            t
        }
        fn hello(&mut self, i: usize) { let b = &self.bots[i]; self.fleet.heard(Up::Hello { v: VERSION, bot: b.name.clone(), name: String::new(), can: b.can.clone() }).unwrap(); }
        fn say(&mut self, l: &str) -> String { self.ask(l, YOU).unwrap_or_else(|e| panic!("{l}: {e}")) }
        fn ask(&mut self, l: &str, from: &str) -> Result<String, String> { let a = self.fleet.ask(Goal::read(l).unwrap(), from); self.deliver(); a }
        /// Bots take what came, as LINK.md says: nothing with a lower number, and nothing that has run out.
        fn deliver(&mut self) {
            for (to, d) in std::mem::take(&mut self.fleet.out) {
                let b = self.bots.iter_mut().find(|b| b.name == to).unwrap();
                let Down::Order(o) = d else { continue };
                if !b.online { continue; }
                assert!(o.n > b.state.order, "{to} got {o:?} after {}", b.state.order);
                assert!(o.until <= self.t + 40, "{o:?} is good for too long");
                b.state.order = o.n;
                // Baritone today: nothing to come down from.
                if o.act != Act::Land || b.state.gliding { b.act = o.act.clone(); b.until = o.until; }
                if o.act.on_foot() { b.job = o.job.clone(); }
                b.got.push(o);
            }
        }
        fn run(&mut self, ticks: i64) {
            for _ in 0..ticks {
                self.t += 1;
                for b in self.bots.iter_mut() {
                    if self.t > b.until { b.act = if b.state.gliding { Act::Land } else { Act::Halt }; }
                    match b.act { Act::Fly { .. } => b.state.gliding = true, Act::Land | Act::Halt => b.state.gliding = false, _ => {} }
                    b.state.t = self.t;
                    if !b.online { continue; }
                    let _ = self.fleet.heard(Up::State(b.state.clone()));
                    let r = Report { bot: b.name.clone(), t: self.t, n: b.state.order, job: b.job.clone(), how: How::Going, need: BTreeMap::new(), extra: 0, bag: BTreeMap::new(), room: 36, rod: 0 };
                    let _ = self.fleet.heard(Up::Work(r));
                }
                if !self.bots.iter().any(|b| b.online) { self.fleet.idle(); }
                self.deliver();
            }
        }
        fn act(&self, i: usize) -> &'static str { self.bots[i].act.name() }
        /// What it was told since the last time, the same only once.
        fn told(&mut self, i: usize) -> Vec<&'static str> { let mut v: Vec<_> = self.bots[i].got.drain(..).map(|o| o.act.name()).collect(); v.dedup(); v }
        fn logged(&self, s: &str) -> bool { self.log.lock().unwrap().iter().any(|l| l == s) }
    }
    const FARM: &str = "farm 0 63 0 9 63 9";

    #[test]
    fn one_stop_for_those_in_the_air_and_on_foot_and_only_a_person_undoes_it() {
        for rude in [false, true] {
            let mut t = Try::new(&["Air", "Foot", "Late"], 1, rude);
            t.say("goto Air 300 300");
            t.say(&format!("{FARM} Foot,Late"));
            t.run(30);
            assert_eq!([t.act(0), t.act(1), t.act(2)], ["fly", "farm", "farm"]);
            for i in 0..3 { t.told(i); }
            // Late can't hear the stop.
            t.bots[2].online = false;
            t.say("stop");
            // Told at once, and not with the next plan.
            assert_eq!([t.act(0), t.act(1)], ["land", "halt"], "rude: {rude}");
            t.run(41);
            assert_eq!(t.act(2), "halt", "its order ran out");
            t.bots[2].online = true;
            t.hello(2);
            t.run(200);
            // A planner that doesn't stop is not listened to, so whoever comes back is told nothing, and stands still.
            assert_eq!((t.told(0), t.told(1), t.told(2)), (vec!["land"], vec!["halt"], if rude { vec![] } else { vec!["halt"] }), "rude: {rude}");
            assert_eq!(t.act(2), "halt");
            let s = t.fleet.snapshot();
            assert!(s.stopped && s.jobs.iter().all(|j| j.going == Going::Stopped) && s.bots.iter().all(|b| b.mood == Mood::Free), "{s:?}");
            assert_eq!(t.ask(&format!("{FARM} all"), YOU), Err("everybody is stopped. Say release first".into()));
            assert_eq!(t.ask("release", "ai"), Err("only a person can release them".into()));
            assert!(!t.logged("release"));
            t.run(20);
            assert_eq!(t.act(1), "halt");
            t.say("release");
            assert!(t.logged("release"));
            if rude { continue; }
            t.run(60);
            assert_eq!([t.act(0), t.act(1), t.act(2)], ["halt"; 3], "a release alone starts nothing");
            t.say(&format!("{FARM} Foot"));
            t.run(10);
            assert_eq!([t.act(0), t.act(1), t.act(2)], ["halt", "farm", "halt"]);
        }
    }

    #[test]
    fn a_bot_goes_from_one_planner_to_the_other_and_back_with_a_halt_between() {
        for rude in [false, true] {
            let mut t = Try::new(&["Alpha", "Bravo"], 2, rude);
            t.say(&format!("{FARM} all"));
            t.run(20);
            assert_eq!(t.told(0), ["halt", "farm"]);
            assert_eq!(t.fleet.snapshot().bots[0].doing, "farming");
            // Away from the field. `deliver` checks that the numbers only ever go up.
            t.say("goto Alpha 500 0 200");
            t.run(100);
            assert_eq!(t.told(0), ["halt", "fly"], "rude: {rude}");
            assert_eq!(t.act(1), "farm");
            assert_eq!(t.fleet.snapshot().jobs[0].crew, ["Bravo"]);
            assert_eq!(t.ask(&format!("{FARM} Alpha"), YOU), Err("Alpha is in the air, so land it first".into()));
            assert_eq!(t.say(&format!("{FARM} all")), "One bot farms there. Not everybody: Alpha is in the air, so land it first.");
            assert_eq!(t.act(0), "fly");
            t.say("land Alpha");
            t.run(20);
            t.told(0);
            t.say(&format!("{FARM} Alpha"));
            t.run(60);
            assert_eq!(t.told(0), ["halt", "farm"]);
            // Landing means halting for whoever is on foot, and nobody picks it up again.
            t.say("stop Alpha");
            assert_eq!(t.act(0), "halt");
            t.run(100);
            assert_eq!([t.act(0), t.act(1)], ["halt", "farm"], "rude: {rude}");
        }
    }

    #[test]
    fn no_rockets_and_no_wings_are_no_reason_to_be_sent_down() {
        let mut t = Try::new(&["Alpha", "Bravo"], 0, false);
        assert!(t.ask("goto Alpha 5 5", YOU).unwrap_err().contains("out of rockets"));
        t.say(&format!("{FARM} all"));
        t.run(300);
        assert_eq!((t.told(0), t.told(1)), (vec!["halt", "farm"], vec!["halt", "farm"]));
        let s = t.fleet.snapshot();
        assert!(s.bots.iter().all(|b| b.mood == Mood::Busy && b.job == Some(s.jobs[0].id)) && s.jobs[0].says == "at it", "{s:?}");
        assert!(!s.news.iter().any(|n| n.weight == Weight::Bad && n.text.contains("land")), "{:?}", s.news);
        // What can't be done takes nobody off anything.
        assert!(t.ask("goto Alpha 5 5", YOU).is_err() && t.ask("hold all", YOU).is_err());
        t.run(50);
        assert_eq!([t.act(0), t.act(1)], ["farm", "farm"]);
    }

    #[test]
    fn jobs_on_foot_are_on_the_list_and_end_like_the_others() {
        let mut t = Try::new(&["Alpha", "Bravo", "Charlie"], 3, false);
        t.say("goto Charlie 300 0");
        t.say(&format!("{FARM} Alpha,Bravo"));
        t.run(10);
        let s = t.fleet.snapshot();
        assert_eq!(s.jobs.iter().map(|j| j.id).collect::<Vec<_>>(), [1, 2]);
        // Only the soil was named.
        assert_eq!(s.jobs[1].goal.to_string(), "farm 0 63 0 9 64 9 Alpha,Bravo");
        // The last word counts, also between two jobs on foot.
        t.say("fish 0 62 0 9 62 9 Bravo");
        t.run(10);
        let s = t.fleet.snapshot();
        assert_eq!((s.jobs[1].crew.clone(), s.jobs[2].crew.clone()), (vec!["Alpha".to_string()], vec!["Bravo".to_string()]));
        assert_eq!(t.say("end 3"), "Job 3 ended. Its bots stand still.");
        assert!(t.ask("end 3", YOU).is_err());
        t.run(10);
        assert!(t.logged("end 2") && !t.logged("end 1"));
        assert_eq!([t.act(0), t.act(1), t.act(2)], ["farm", "halt", "fly"]);
        // One that takes everybody from another comes in its place.
        t.say(&format!("{FARM} Alpha,Bravo"));
        assert!(t.logged("3 instead of [1]"));
        t.run(1);
        t.say(&format!("{FARM} Bravo"));
        assert!(!t.logged("4 instead of [3]"));
        t.say("goto Alpha 0 300");
        t.run(5);
        assert!(t.logged("end 1") && t.logged("end 3"), "nobody is left on it");
        assert_eq!(t.fleet.snapshot().jobs[1].going, Going::Stopped);
    }

    #[test]
    fn a_second_house_takes_nobody_off_the_first() {
        let mut t = Try::new(&["Alpha", "Bravo", "Charlie"], 0, false);
        t.fleet.feet.as_mut().unwrap().crew = Box::new(Fake { any: true, log: t.log.clone(), ..Fake::default() });
        t.say("build a.schem 0 64 0 Alpha,Bravo");
        t.log.lock().unwrap().clear();
        t.say("also build b.schem 40 64 0 all");
        let log = t.log.lock().unwrap().clone();
        for l in ["also Alpha 2", "also Bravo 2", "take Charlie 2"] { assert!(log.iter().any(|x| x == l), "{l}: {log:?}"); }
        assert!(!log.iter().any(|l| l.starts_with("leave Alpha") || l.contains("instead")), "{log:?}");
        let on = |t: &Try| t.fleet.works.iter().filter(|w| w.over.is_none()).map(|w| w.shared.lock().crew.len()).collect::<Vec<_>>();
        assert_eq!(on(&t), [2, 3]);
        // The last word still counts where nobody says also.
        t.say("build c.schem 80 64 0 all");
        assert_eq!(on(&t), [3]);
    }
    #[test]
    fn whoever_drops_out_for_a_while_goes_on_with_it() {
        let mut t = Try::new(&["Alpha"], 0, false);
        t.say(&format!("{FARM} all"));
        t.run(10);
        for bye in [false, true] {
            if bye { t.fleet.heard(Up::Bye { bot: "Alpha".into(), t: t.t, why: "connection lost".into() }).unwrap(); }
            t.bots[0].online = false;
            t.run(crate::SILENT + 20);
            assert_eq!(t.act(0), "halt", "by itself");
            assert_eq!(t.fleet.snapshot().bots[0].mood, Mood::Lost);
            t.bots[0].online = true;
            t.hello(0);
            t.run(10);
            assert_eq!(t.act(0), "farm", "bye: {bye}");
        }
        assert!(t.logged("bye Alpha"));
    }

    #[test]
    fn numbers_fit_whatever_came_before() {
        let mut t = Try::new(&["Alpha"], 0, false);
        // An earlier controller got to 7000.
        t.bots[0].state.order = 7000;
        t.run(2);
        t.say(&format!("{FARM} all"));
        t.run(30);
        assert_eq!(t.act(0), "farm");
        assert!(t.bots[0].got.iter().all(|o| o.n > 7000));
        let last = t.log.lock().unwrap().iter().rev().find_map(|l| l.strip_prefix("Alpha has ").map(|n| n.parse::<u64>().unwrap())).unwrap();
        assert!((1..50).contains(&last), "its own numbers, not {last}");
        // Refusals too, and one of the fleet's own halt isn't passed on.
        let n = t.bots[0].state.order;
        t.fleet.heard(Up::Cannot { bot: "Alpha".into(), t: t.t, n, why: "no hoe".into() }).unwrap();
        t.fleet.heard(Up::Cannot { bot: "Alpha".into(), t: t.t, n: 7001, why: "what?".into() }).unwrap();
        let log: Vec<String> = t.log.lock().unwrap().iter().filter(|l| l.contains("refuses")).cloned().collect();
        assert!(log.len() == 1 && (last..=last + 1).any(|n| log[0] == format!("Alpha refuses {n}")), "{log:?} {last}");
        assert!(t.fleet.snapshot().news.iter().any(|n| n.text == "Alpha can't do its job: no hoe"));
        assert!(t.fleet.walks("Alpha"));
    }

    #[test]
    fn a_clock_that_jumps_halts_everybody_on_foot() {
        for d in [-900, 90_000] { for stop in [false, true] {
            let mut t = Try::new(&["Alpha"], 0, false);
            t.say("chest 5 64 5");
            t.say(&format!("{FARM} all"));
            t.run(10);
            if stop { t.say("stop"); }
            t.t += d;
            // The order it has may look good for ever now.
            t.run(3);
            assert_eq!(t.bots[0].got.last().unwrap().act, Act::Halt, "{d}");
            assert!(t.logged("restart") && t.log.lock().unwrap().iter().filter(|l| *l == "chest [5, 64, 5]").count() == 2);
            t.run(60);
            assert_eq!((t.act(0), t.fleet.stopped()), ("halt", stop));
            if stop { t.say("release"); }
            t.say(&format!("{FARM} all"));
            t.run(10);
            assert_eq!(t.act(0), "farm");
        } }
    }

    #[test]
    fn what_cannot_be_done_is_refused_in_words() {
        let mut t = Try::new(&["Alpha", "Bravo"], 2, false);
        t.bots[1].can = vec![];
        t.hello(1);
        t.run(2);
        for (l, says) in [("build ../x.schem 0 64 0 all", "is no file name"), ("build house.schem 0 64 0 Alpha", "there is no house.schem"), ("build house.schem 0 900 0 all", "no blocks at height 900"), ("farm 0 63 0 900 63 9 all", "901 blocks long, and 256 is the most"),
            ("farm 0 0 0 9 63 9 all", "64 blocks high"), ("fish 0 62 0 99 62 9 all", "64 is the most"), ("chest 99999999 64 0", "outside the world"), ("farm -2147483648 63 0 2147483647 63 0 all", "outside the world"), ("farm 0 63 0 9 63 9 Bravo", "Bravo can only fly"), ("farm 0 63 0 9 63 9 Zulu", "no bot or group Zulu")] {
            let e = t.ask(l, YOU).unwrap_err();
            assert!(e.contains(says), "{l}: {e}");
        }
        assert_eq!(t.say("chest 7 64 -7"), "There are supplies at 7 64 -7.");
        t.bots[0].can.retain(|c| c != "take");
        t.hello(0);
        t.run(2);
        assert_eq!(t.ask(&format!("{FARM} Alpha"), YOU), Err("Alpha doesn't know how to take things".into()));
        assert!(t.bots.iter_mut().all(|b| b.got.is_empty()), "nobody was sent anything");
        let mut f = Fleet::new(None);
        assert!(f.ask(Goal::read("chest 1 2 3").unwrap(), YOU).unwrap_err().contains("plan work on foot"));
        assert!(f.ask(Goal::read(&format!("{FARM} all")).unwrap(), YOU).unwrap_err().contains("plan work on foot"));
    }

    #[test]
    fn all_work_on_foot_is_in_one_dimension() {
        let mut t = Try::new(&["Alpha", "Bravo", "Charlie"], 3, false);
        let go = |t: &mut Try, i: usize, server: &str, dim: &str| { let bot = t.bots[i].name.clone(); t.fleet.heard(Up::Where { bot, t: t.t, server: server.into(), dim: format!("minecraft:{dim}"), roof: dim == "the_nether" }).unwrap(); t.deliver(); };
        // Charlie is an older one and doesn't say.
        go(&mut t, 0, "a.org", "overworld");
        go(&mut t, 1, "a.org", "the_nether");
        t.run(5);
        assert_eq!(t.ask("chest 5 64 5", YOU), Err("Alpha is in the Overworld and Bravo in the Nether. So nobody knows where that chest is".into()));
        assert!(t.ask(&format!("{FARM} all"), YOU).unwrap_err().contains("Bravo in the Nether. Say who"));
        t.say(&format!("{FARM} Alpha,Charlie"));
        assert_eq!(t.ask("fish 0 62 0 9 62 9 Bravo", YOU), Err("there is work on foot in the Overworld already, and it can't be in the Nether at the same time. End it first".into()));
        t.run(20);
        assert_eq!([t.act(0), t.act(1), t.act(2)], ["farm", "halt", "farm"]);
        // Through a portal: halted at once, and off the job. The other one goes on.
        go(&mut t, 0, "a.org", "the_nether");
        assert_eq!((t.act(0), t.fleet.snapshot().jobs[0].crew.clone()), ("halt", vec!["Charlie".to_string()]));
        t.run(60);
        assert_eq!([t.act(0), t.act(2)], ["halt", "farm"]);
        // Now all that say something are in the Nether. With the work over, it moves there, and numbers still only go up.
        assert!(t.ask("chest 5 64 5", YOU).unwrap_err().contains("End it first"));
        t.say("end 1");
        t.say("chest 5 64 5");
        t.say(&format!("{FARM} Alpha,Bravo"));
        t.run(20);
        assert_eq!([t.act(0), t.act(1), t.act(2)], ["farm", "farm", "halt"]);
        t.say("end 2");
        for i in 0..2 { go(&mut t, i, "a.org", "the_end"); }
        assert!(t.say(&format!("{FARM} all")).ends_with("The chests were somewhere else, so name new ones."));
        t.run(20);
        // To another server: halted and gone.
        go(&mut t, 0, "b.org", "the_end");
        t.run(60);
        assert_eq!([t.act(0), t.act(1), t.act(2)], ["halt", "farm", "farm"]);
        assert!(t.ask(&format!("{FARM} Alpha"), YOU).unwrap_err().contains("on another server"));
        t.say("stop");
        assert_eq!([t.act(1), t.act(2)], ["halt", "halt"]);
        go(&mut t, 1, "a.org", "overworld");
        // Alone it can say where a chest is, also while everybody is stopped, and that lets nobody go.
        t.say("group Two Bravo");
        t.run(30);
        t.say("release");
        t.say(&format!("{FARM} Two"));
        t.run(20);
        assert_eq!(t.act(1), "farm");
    }
}
