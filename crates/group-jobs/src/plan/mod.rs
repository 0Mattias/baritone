//! Who does what. The planner hands out work, the bots do it, and whoever sets the goals never talks to a bot directly.
//!
//! **Nobody works on the same thing twice.** Every piece of work is a [`Task`], and a bot may only go on with it while its last
//! order is good, two seconds at a time. When a bot dies, disconnects or falls silent, its piece is given to somebody else only
//! once it is certain that the first one has let go: it said so itself, or its order has run out. See [`Desk::cold`].
//!
//! **A stop is a stop.** [`Boss::stop`] ends every job and tells every bot to halt, again and again, also those that come later or
//! come back. Nothing starts until a person calls [`Boss::release`]. A bot that can't be reached halts by itself when its order
//! runs out.

pub mod build;
pub mod farm;
pub mod fish;
pub mod stores;
pub mod words;

use crate::{Area, Pos};
use std::collections::{BTreeMap, BTreeSet};
use stores::Stores;
pub use words::*;

#[derive(Clone, Debug)]
pub struct Rules {
    /// Ticks between plans.
    pub every: i64,
    /// An order runs out after this many ticks.
    pub good_for: i64,
    /// A bot that says nothing for this long is lost.
    pub silent: i64,
    /// How long after its order ran out a bot may still be finishing one step. Longer than any step that can't be broken off.
    pub grace: i64,
}
impl Default for Rules { fn default() -> Self { Rules { every: 5, good_for: 40, silent: 20, grace: 45 } } }

/// Who wants something. Only a person can undo a stop.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum From { Person, Machine }

#[derive(Clone, Debug)]
pub struct Bot {
    pub id: String,
    pub state: Option<State>,
    pub heard: i64,
    /// Why it isn't there, if it isn't.
    pub gone: Option<String>,
    pub job: Option<JobId>,
    /// The order it was sent last.
    pub order: Option<Order>,
    /// The number of the first order for the task it has now.
    first: u64,
    /// Jobs that had nothing for it, and until when it isn't offered to them again.
    spare: BTreeMap<JobId, i64>,
    /// Jobs that it never can do, and why.
    pub barred: BTreeMap<JobId, String>,
}
/// How a bot and a task stand.
#[derive(Clone, Debug, PartialEq)]
pub enum On { /** It can't have heard of it yet. */ NotYet, Going, Done, Stuck(Why), /** It has dropped it: it died, or its order ran out. */ Dropped }
impl Bot {
    pub fn here(&self) -> bool { self.gone.is_none() && self.state.as_ref().is_some_and(|s| s.hp > 0.) }
    pub fn at(&self) -> Pos { self.state.as_ref().map_or(crate::place::at(0, 0, 0), |s| s.at) }
    pub fn bag(&self) -> &Goods { static NONE: Goods = Goods::new(); self.state.as_ref().map_or(&NONE, |s| &s.bag) }
    pub fn room(&self) -> u32 { self.state.as_ref().map_or(0, |s| s.room) }
    pub fn on(&self, task: Task) -> On {
        let Some(s) = &self.state else { return On::NotYet };
        if s.report.task == task { return match &s.report.how { How::Going => On::Going, How::Done => On::Done, How::Stuck(w) => On::Stuck(w.clone()) }; }
        if self.order.as_ref().is_some_and(|o| o.task == task) && s.n >= self.first { On::Dropped } else { On::NotYet }
    }
}

pub type JobId = u32;
#[derive(Clone, Debug, PartialEq)]
pub enum Stage { Waiting(String), Going(String), Done(String), Off(String) }
impl Stage {
    pub fn over(&self) -> bool { matches!(self, Stage::Done(_) | Stage::Off(_)) }
    pub fn text(&self) -> &str { match self { Stage::Waiting(t) | Stage::Going(t) | Stage::Done(t) | Stage::Off(t) => t } }
}

struct Lease { bot: String, n: u64, until: i64, job: JobId }

/// What a job works with while it plans.
pub struct Desk<'a> {
    pub now: i64,
    pub bots: &'a BTreeMap<String, Bot>,
    pub stores: &'a mut Stores,
    rules: &'a Rules,
    leases: &'a BTreeMap<Task, Lease>,
    next: &'a mut u64,
    looks: Vec<(String, u64, Glance)>,
    /// How often each look was asked for, and by which job.
    looked: &'a mut BTreeMap<u64, (JobId, u32)>,
    job: JobId,
    /// Places that nobody was near enough to look at.
    far: Vec<Pos>,
    /// The bots that this job may have, if not all.
    pub who: Option<&'a BTreeSet<String>>,
    /// Bots that another job needs, and nobody else will do there. They get nothing new here.
    pub called: &'a BTreeSet<String>,
}
impl Desk<'_> {
    pub fn task(&mut self) -> Task { *self.next += 1; *self.next }
    /// Whether this job may have this bot.
    pub fn may(&self, bot: &Bot) -> bool { self.who.is_none_or(|w| w.contains(&bot.id)) && !bot.barred.contains_key(&self.job) }
    /// How often this look was asked for.
    pub fn asked(&self, id: u64) -> u32 { self.looked.get(&id).map_or(0, |l| l.1) }
    /// Whether its bag is full and there is nowhere to empty it.
    pub fn stuffed(&self, bot: &Bot) -> bool { bot.room() == 0 && self.stores.put(bot.at()).is_none() }
    /// Why a job has nobody.
    fn nobody(&self, to: &str) -> String { if self.bots.values().any(|b| b.here() && self.may(b) && b.job.is_none() && self.stuffed(b)) { "the bags are full, and no chest has room".into() } else { format!("nobody is free to {to}") } }
    /// Whether it is certain that nobody is working on this task any more.
    pub fn cold(&self, task: Task) -> bool { cold(task, self.leases, self.bots, self.rules, self.now) }
    /// Asks whoever is nearest what is there. The answer comes to [`Job::seen`] with this number, or never.
    /// Asked `again` it keeps its number, so that a slow answer to the first time still counts, and goes to the next one. If nobody is near, somebody who has nothing else to do goes there.
    pub fn look(&mut self, near: Pos, what: Glance, again: Option<(u64, i64)>) -> Option<u64> {
        if !self.bots.values().any(|b| b.here() && b.at().flat(near) <= SIGHT) { let (Glance::Build { area, .. } | Glance::Crops { area } | Glance::Water { area }) = &what; self.far.push(area.min.add(-2, 0, -2)); }
        let mut who: Vec<&Bot> = self.bots.values().filter(|b| b.here() && !b.barred.contains_key(&self.job) && b.at().flat(near) <= SIGHT).collect();
        if who.is_empty() { return None; }
        who.sort_by(|a, b| a.at().far(near).total_cmp(&b.at().far(near)));
        let turn = again.map_or(0, |a| self.asked(a.0)) as usize;
        let who = who[turn % who.len()].id.clone();
        let id = again.map_or_else(|| self.task(), |a| a.0);
        self.looked.insert(id, (self.job, turn as u32 + 1));
        self.looks.push((who, id, what));
        Some(id)
    }
    /// The same, but asks this one, about what nobody else knows.
    pub fn look_by(&mut self, who: &str, what: Glance, again: Option<(u64, i64)>) -> u64 {
        let id = again.map_or_else(|| self.task(), |a| a.0);
        self.looked.insert(id, (self.job, self.asked(id) + 1));
        self.looks.push((who.into(), id, what));
        id
    }
}
/// As far as a bot is sure to have the land loaded.
/// How far beside a building somebody high up may have gone on its own steps.
const FAR_UP_THERE: i32 = 12;
/// Nobody goes down further than this for a moment without work.
const STAY_UP: i32 = 4;
/// At a small build the next part is ready in a few seconds. Two climbed down from a roof, which took as long, and up again.
const STAY_FOR: i64 = 200;
const SIGHT: f64 = 96.;

fn cold(task: Task, leases: &BTreeMap<Task, Lease>, bots: &BTreeMap<String, Bot>, rules: &Rules, now: i64) -> bool {
    let Some(l) = leases.get(&task) else { return true };
    if now > l.until + rules.grace { return true; }
    let Some(s) = bots.get(&l.bot).and_then(|b| b.state.as_ref()) else { return false };
    if s.report.task == task { s.report.how != How::Going } else { s.n >= l.n }
}

/// One plan of one job. A bot of its crew without an act has nothing to do there and is free for something else.
pub struct Plan {
    pub stage: Stage,
    pub acts: BTreeMap<String, (Task, Act)>,
    /// Bots that stand where they shouldn't.
    pub shoo: Vec<String>,
}

pub trait Job: Send {
    /// How many bots it can use right now.
    fn room(&self, desk: &Desk) -> usize;
    /// How many of those really help. More only get one another's way, so they go to another job first.
    fn enough(&self) -> usize { usize::MAX }
    /// Lower is better, None is unfit.
    fn fits(&self, bot: &Bot, desk: &Desk) -> Option<f64>;
    /// Bots that nobody else can stand in for. They come from a job that goes on for ever, too.
    fn calls(&self) -> Vec<String> { vec![] }
    /// It never ends by itself, so its bots may be taken away for a job that was given earlier.
    fn endless(&self) -> bool { false }
    /// The answer to a look, also when there will be none.
    fn seen(&mut self, _bot: &str, _id: u64, _what: &Seen, _now: i64) {}
    fn plan(&mut self, desk: &mut Desk, crew: &[String]) -> Plan;
    /// This bot isn't on it any more.
    fn left(&mut self, bot: &str);
    /// The part each bot has, for whoever is watching.
    fn parts(&self) -> Vec<(String, Area)>;
    /// All that it works on. No other job may touch that while this one runs.
    fn area(&self) -> Area;
    /// Where nobody should stand about.
    fn ground(&self) -> Option<Area> { None }
    /// Whether whoever has nothing to do up there will soon be needed there again.
    fn soon(&self) -> bool { false }
    /// Whether there is so much of it that they come down from it one after the other.
    fn big(&self) -> bool { false }
}

struct Running { id: JobId, name: String, job: Box<dyn Job>, stage: Stage, who: Option<BTreeSet<String>> }

#[derive(Clone, Debug, PartialEq)]
pub enum Note { Here(String), Gone { bot: String, why: String }, Job { id: JobId, name: String, stage: Stage }, Work { bot: String, text: &'static str }, Stopped, Released }

pub struct Boss {
    pub rules: Rules,
    pub bots: BTreeMap<String, Bot>,
    pub stores: Stores,
    jobs: Vec<Running>,
    leases: BTreeMap<Task, Lease>,
    looked: BTreeMap<u64, (JobId, u32)>,
    next: u64,
    next_job: JobId,
    stopped: bool,
    planned: Option<i64>,
    /// The first tick. Until every order of a controller from before has run out, nothing starts.
    since: Option<i64>,
    pulled: i64,
    /// Since when nobody has had any work for it.
    idle: BTreeMap<String, i64>,
    notes: Vec<Note>,
}

impl Boss {
    pub fn new(rules: Rules, stores: Stores) -> Boss {
        Boss { rules, bots: BTreeMap::new(), stores, jobs: vec![], leases: BTreeMap::new(), looked: BTreeMap::new(), next: 0, next_job: 1, stopped: false, planned: None, since: None, pulled: i64::MIN / 2, idle: BTreeMap::new(), notes: vec![] }
    }
    /// Jobs that are given first get their bots first. `who` limits it to some bots. Two jobs can't have the same place: each
    /// only knows of its own parts, so two bots would work on the same one.
    pub fn add(&mut self, name: &str, job: impl Job + 'static, who: Option<BTreeSet<String>>) -> Result<JobId, String> {
        if self.stopped { return Err("everybody is stopped. Say release first".into()); }
        if let Some(r) = self.jobs.iter().find(|r| !r.stage.over() && r.job.area().meets(&job.area())) { return Err(format!("{} is already at work there. End it first", r.name)); }
        let id = self.next_job;
        self.next_job += 1;
        self.jobs.push(Running { id, name: name.into(), job: Box::new(job), stage: Stage::Waiting("starting".into()), who });
        self.planned = None;
        Ok(id)
    }
    /// This bot works on that job and on no other, or on none. Only for jobs that were given with a list of bots.
    pub fn only(&mut self, bot: &str, job: Option<JobId>) {
        for r in &mut self.jobs { if let Some(w) = &mut r.who { if Some(r.id) == job { w.insert(bot.into()); } else { w.remove(bot); } } }
        self.planned = None;
    }
    /// This bot works on that job too.
    pub fn also(&mut self, bot: &str, job: JobId) {
        if let Some(w) = self.jobs.iter_mut().find(|r| r.id == job).and_then(|r| r.who.as_mut()) { w.insert(bot.into()); }
        self.planned = None;
    }
    /// Ends one job. Its bots halt, unless another job takes them.
    pub fn end(&mut self, id: JobId, why: &str) {
        let Some(r) = self.jobs.iter_mut().find(|r| r.id == id && !r.stage.over()) else { return };
        r.stage = Stage::Off(why.into());
        self.notes.push(Note::Job { id, name: r.name.clone(), stage: r.stage.clone() });
        for b in self.bots.values_mut().filter(|b| b.job == Some(id)) { b.job = None; }
        self.planned = None;
    }
    /// Everybody halts, and nothing starts again until [`Boss::release`].
    pub fn stop(&mut self) {
        for id in self.jobs.iter().map(|r| r.id).collect::<Vec<_>>() { self.end(id, "everybody was stopped"); }
        if !std::mem::replace(&mut self.stopped, true) { self.notes.push(Note::Stopped); }
        self.planned = None;
    }
    pub fn release(&mut self, from: From) -> Result<(), &'static str> {
        if from != From::Person { return Err("only a person can release them"); }
        if !std::mem::replace(&mut self.stopped, false) { return Err("nothing is stopped"); }
        self.notes.push(Note::Released);
        Ok(())
    }
    pub fn stopped(&self) -> bool { self.stopped }
    pub fn stage(&self, id: JobId) -> Option<&Stage> { self.jobs.iter().find(|r| r.id == id).map(|r| &r.stage) }
    /// Who has which part, by job.
    pub fn parts(&self) -> Vec<(JobId, String, Area)> { self.jobs.iter().filter(|r| !r.stage.over()).flat_map(|r| r.job.parts().into_iter().map(move |(b, a)| (r.id, b, a))).collect() }

    /// Takes one message.
    pub fn hear(&mut self, up: Up, now: i64) {
        let id = up.bot().to_string();
        let b = self.bots.entry(id.clone()).or_insert_with(|| Bot { id: id.clone(), state: None, heard: now, gone: Some(String::new()), job: None, order: None, first: 0, spare: BTreeMap::new(), barred: BTreeMap::new() });
        b.heard = now;
        match up {
            Up::Hello { .. } => {}
            Up::State(s) => {
                if b.state.as_ref().is_some_and(|o| o.t > s.t) { return; }
                // A controller that was started again counts on from where the last one was.
                self.next = self.next.max(s.n);
                if b.gone.take().is_some() { self.notes.push(Note::Here(id.clone())); }
                if s.report.how == How::Stuck(Why::NoWay) && let Some(o) = b.order.as_ref().filter(|o| o.task == s.report.task) && let Act::Take { chest, .. } | Act::Put { chest, .. } = &o.act { self.stores.shut(*chest, now); }
                if s.report.how == How::Stuck(Why::Plan) && let Some(l) = self.leases.get(&s.report.task).filter(|l| l.bot == id && l.job != 0) { b.barred.entry(l.job).or_insert_with(|| "doesn't have the plan".into()); }
                let died = s.hp <= 0. && b.state.as_ref().is_none_or(|o| o.hp > 0.);
                b.state = Some(s);
                if died { self.notes.push(Note::Gone { bot: id.clone(), why: "died".into() }); self.leave(&id); }
            }
            Up::Chest { at, holds, room, t, .. } => self.stores.opened(at, holds, room, t),
            Up::Seen { id: look, what, .. } => {
                let of = self.looked.remove(&look);
                if let (Seen::Nothing { why }, Some((job, _))) = (&what, of) { b.barred.insert(job, why.clone()); }
                for r in self.jobs.iter_mut().filter(|r| !r.stage.over()) { r.job.seen(&id, look, &what, now); }
            }
            Up::Bye { why, .. } => self.lose(&id, &why),
        }
    }
    fn lose(&mut self, bot: &str, why: &str) {
        let Some(b) = self.bots.get_mut(bot) else { return };
        if b.gone.is_none() { self.notes.push(Note::Gone { bot: bot.into(), why: why.into() }); }
        b.gone = Some(why.into());
        self.leave(bot);
    }
    fn leave(&mut self, bot: &str) {
        let job = self.bots.get_mut(bot).and_then(|b| b.job.take());
        for r in self.jobs.iter_mut().filter(|r| Some(r.id) == job) { r.job.left(bot); }
    }

    /// To be called on every server tick.
    pub fn tick(&mut self, now: i64) -> (Vec<Down>, Vec<Note>) {
        let silent: Vec<String> = self.bots.values().filter(|b| b.gone.is_none() && now - b.heard > self.rules.silent).map(|b| b.id.clone()).collect();
        for b in silent { self.lose(&b, "silent"); }
        let mut out = vec![];
        if self.planned.is_none_or(|p| now - p >= self.rules.every || now < p) { self.planned = Some(now); self.plan(now, &mut out); }
        (out, std::mem::take(&mut self.notes))
    }

    fn plan(&mut self, now: i64, out: &mut Vec<Down>) {
        self.stores.try_again(now);
        let done: Vec<Task> = self.leases.keys().copied().filter(|t| cold(*t, &self.leases, &self.bots, &self.rules, now)).collect();
        for t in done { let l = &self.leases[&t]; if !self.bots.get(&l.bot).and_then(|b| b.order.as_ref()).is_some_and(|o| o.task == t) || now > l.until + self.rules.grace { self.leases.remove(&t); self.stores.forget(t); } }
        let mut acts: BTreeMap<String, (JobId, Task, Act)> = BTreeMap::new();
        let since = *self.since.get_or_insert(now);
        if !self.stopped && now >= since + self.rules.good_for + self.rules.grace {
            self.hand_out(now);
            // Somebody out of reach may still be at work for a job that is over. Until that is certain, nothing new starts.
            let late = self.leases.iter().any(|(t, l)| l.job != 0 && self.jobs.iter().any(|r| r.id == l.job && r.stage.over()) && !cold(*t, &self.leases, &self.bots, &self.rules, now));
            let (mut shoo, mut far) = (vec![], vec![]);
            let calls: Vec<(JobId, BTreeSet<String>)> = self.jobs.iter().filter(|r| !r.stage.over()).map(|r| (r.id, r.job.calls().into_iter().collect())).collect();
            for r in self.jobs.iter_mut().filter(|r| !r.stage.over()) {
                if late { r.stage = Stage::Waiting("a bot out of reach still has a moment left on its last order".into()); continue; }
                let crew: Vec<String> = self.bots.values().filter(|b| b.job == Some(r.id)).map(|b| b.id.clone()).collect();
                let called = calls.iter().filter(|(id, _)| *id != r.id).flat_map(|(_, b)| b.iter().cloned()).collect();
                let mut desk = Desk { called: &called, now, bots: &self.bots, stores: &mut self.stores, rules: &self.rules, leases: &self.leases, next: &mut self.next, looks: vec![], looked: &mut self.looked, job: r.id, far: vec![], who: r.who.as_ref() };
                let mut p = r.job.plan(&mut desk, &crew);
                // Nobody who is here can do it, so it would wait for ever.
                let here: Vec<&Bot> = self.bots.values().filter(|b| b.here() && r.who.as_ref().is_none_or(|w| w.contains(&b.id))).collect();
                if !p.stage.over() && let Some(b) = here.first() && here.iter().all(|b| b.barred.contains_key(&r.id)) { p.stage = Stage::Off(format!("{} {}{}", b.id, b.barred[&r.id], if here.len() > 1 { ", and nobody else has it either" } else { "" })); }
                far.extend(desk.far.first().map(|p| (*p, r.who.clone())));
                for (bot, id, what) in desk.looks { out.push(Down::Look { bot, id, what }); }
                if p.stage != r.stage { self.notes.push(Note::Job { id: r.id, name: r.name.clone(), stage: p.stage.clone() }); r.stage = p.stage; }
                shoo.extend(p.shoo);
                let over = r.stage.over();
                let mut mine = p.acts;
                for id in crew {
                    match mine.remove(&id).filter(|_| !over) {
                        Some((task, act)) => { acts.insert(id, (r.id, task, act)); }
                        None => { r.job.left(&id); let b = self.bots.get_mut(&id).expect("of the crew"); b.job = None; b.spare.insert(r.id, now + 30); }
                    }
                }
            }
            for (to, who) in far {
                let going = |b: &Bot| b.order.as_ref().is_some_and(|o| o.act == Act::Go { to, near: 4, gently: false } && matches!(b.on(o.task), On::NotYet | On::Going));
                let free = self.bots.values().filter(|b| b.here() && !acts.contains_key(&b.id) && who.as_ref().is_none_or(|w| w.contains(&b.id)));
                let Some(b) = free.min_by(|a, b| going(b).cmp(&going(a)).then(a.at().flat(to).total_cmp(&b.at().flat(to)))) else { continue };
                if !going(b) { self.next += 1; acts.insert(b.id.clone(), (0, self.next, Act::Go { to, near: 4, gently: false })); }
            }
            self.park(now, &shoo, &mut acts);
        }
        // Whoever has nothing to do is told so, and so is everybody after a stop, also while they can't answer.
        for id in self.bots.keys() {
            if acts.contains_key(id) { continue; }
            let b = &self.bots[id];
            let task = match &b.order { Some(o) if o.act == Act::Halt => o.task, _ => { self.next += 1; self.next } };
            acts.insert(id.clone(), (0, task, Act::Halt));
        }
        for (id, (job, task, act)) in acts {
            let b = self.bots.get_mut(&id).expect("listed above");
            self.next += 1;
            let n = self.next;
            if b.order.as_ref().is_none_or(|o| o.task != task) { b.first = n; if b.order.as_ref().is_none_or(|o| o.act.name() != act.name()) { self.notes.push(Note::Work { bot: id.clone(), text: act.name() }); } }
            let until = now + self.rules.good_for;
            self.leases.insert(task, Lease { bot: id.clone(), n, until, job });
            let o = Order { bot: id, n, until, task, act };
            b.order = Some(o.clone());
            out.push(Down::Order(o));
        }
    }

    /// Gives free bots to jobs. Every job gets one before any gets a second. After that the first job takes as many as help, then
    /// the next one, and whoever is left goes where there is still something to do.
    fn hand_out(&mut self, now: i64) {
        let ids: Vec<(usize, JobId)> = self.jobs.iter().enumerate().filter(|(_, r)| !r.stage.over()).map(|(i, r)| (i, r.id)).collect();
        for &(i, id) in &ids {
            for b in self.jobs[i].job.calls() {
                let Some(bot) = self.bots.get_mut(&b).filter(|b| b.here() && !b.barred.contains_key(&id)) else { continue };
                let Some(from) = bot.job else { if ids.len() > 1 && self.jobs[i].who.as_ref().is_none_or(|w| w.contains(&b)) { bot.job = Some(id); } continue };
                if let Some(j) = self.jobs.iter().position(|r| r.id == from && from != id && r.job.endless()) { self.jobs[j].job.left(&b); self.bots.get_mut(&b).expect("found above").job = Some(id); }
            }
        }
        let nobody = BTreeSet::new();
        for round in 0..3 {
            for &(i, id) in &ids {
                let desk = Desk { called: &nobody, now, bots: &self.bots, stores: &mut self.stores, rules: &self.rules, leases: &self.leases, next: &mut self.next, looks: vec![], looked: &mut self.looked, job: id, far: vec![], who: self.jobs[i].who.as_ref() };
                let r = &self.jobs[i];
                let room = r.job.room(&desk);
                let have = self.bots.values().filter(|b| b.job == Some(id)).count();
                let most = match round { 0 => room.min(1), 1 => room.min(r.job.enough()), _ => room };
                let who = |b: &Bot| b.here() && r.who.as_ref().is_none_or(|w| w.contains(&b.id)) && !b.barred.contains_key(&id) && b.spare.get(&id).is_none_or(|t| *t <= now);
                let mut free: Vec<(f64, String)> = self.bots.values().filter(|b| b.job.is_none() && who(b)).filter_map(|b| Some((r.job.fits(b, &desk)?, b.id.clone()))).collect();
                // Nobody is free: take one from a job that goes on for ever, if that leaves somebody there. A later one, or any if
                // this job has nobody at all, or it would never get its first. Not too often, or they would only walk to and fro.
                let mut from = None;
                if free.is_empty() && have < most && now - self.pulled > 100 {
                    from = ids.iter().rev().filter(|(j, _)| (*j > i && round > 0 || *j != i && have == 0) && self.jobs[*j].job.endless()).find_map(|(j, other)| {
                        if self.bots.values().filter(|b| b.job == Some(*other)).count() < 2 { return None; }
                        let b = self.bots.values().filter(|b| b.job == Some(*other) && who(b)).filter_map(|b| Some((r.job.fits(b, &desk)?, b.id.clone()))).min_by(|a, b| a.0.total_cmp(&b.0))?;
                        Some((*j, b))
                    });
                }
                if let Some((j, b)) = from { self.jobs[j].job.left(&b.1); self.pulled = now; free.push(b); }
                free.sort_by(|a, b| a.0.total_cmp(&b.0));
                for (_, b) in free.into_iter().take(most.saturating_sub(have)) { self.bots.get_mut(&b).expect("listed above").job = Some(id); }
            }
        }
    }

    /// Bots without work go out of the way of those that have some.
    fn park(&mut self, now: i64, shoo: &[String], acts: &mut BTreeMap<String, (JobId, Task, Act)>) {
        let grounds: Vec<(Area, bool, bool)> = self.jobs.iter().filter(|r| !r.stage.over()).filter_map(|r| Some((r.job.ground()?, r.job.soon(), r.job.big()))).collect();
        let mut idle: Vec<String> = self.bots.values().filter(|b| b.here() && !acts.contains_key(&b.id)).map(|b| b.id.clone()).collect();
        self.idle.retain(|b, _| idle.contains(b));
        for b in &idle { self.idle.entry(b.clone()).or_insert(now); }
        // Four of them in one hole of a floor pushed each other to and fro and nobody got through. Whoever is on its way goes on first.
        idle.sort_by_key(|b| !matches!(&self.bots[b].order, Some(o) if matches!(o.act, Act::Go { .. }) && matches!(self.bots[b].on(o.task), On::NotYet | On::Going)));
        for b in idle {
            let bot = &self.bots[&b];
            // On its way out already.
            if let Some(o) = &bot.order && let Act::Go { .. } = o.act && matches!(bot.on(o.task), On::NotYet | On::Going) { acts.insert(b.clone(), (0, o.task, o.act.clone())); continue; }
            let p = bot.at();
            let Some((g, soon, big)) = grounds.iter().find(|g| g.0.grow(1, 2, 3).has(p)) else {
                if shoo.contains(&b) {
                    // One stood beside the top of a round tower, and each step aside was a longer bridge out into the air, eight blocks in
                    // the end. So high up it's towards the building.
                    let high = grounds.iter().find(|g| g.2 && p.y > g.0.min.y + STAY_UP && g.0.grow(FAR_UP_THERE, 2, 3).has(p)).map(|g| g.0.middle());
                    let to = high.map_or(p.add(3, 0, 3), |m| if (m.x - p.x).abs() > (m.z - p.z).abs() { p.add(3 * (m.x - p.x).signum(), 0, 0) } else { p.add(0, 0, 3 * (m.z - p.z).signum()) });
                    let gently = bot.order.as_ref().is_none_or(|o| o.act != Act::Go { to, near: 1, gently: true });
                    self.next += 1;
                    acts.insert(b.clone(), (0, self.next, Act::Go { to, near: 1, gently }));
                }
                continue
            };
            // From the top of a keep to the ground, and up again for the last of its roof, takes longer than that roof.
            if p.y > g.min.y + STAY_UP && !shoo.contains(&b) && (*soon || *big || now - self.idle[&b] < STAY_FOR) { continue; }
            let (w, e, n, s) = (p.x - g.min.x, g.max.x - p.x, p.z - g.min.z, g.max.z - p.z);
            let y = g.min.y;
            let mut out = vec![(w, Pos { x: g.min.x - 4, y, z: p.z }), (e, Pos { x: g.max.x + 4, y, z: p.z }), (n, Pos { x: p.x, y, z: g.min.z - 4 }), (s, Pos { x: p.x, y, z: g.max.z + 4 })];
            out.sort_by_key(|o| o.0);
            // High up it only has to step aside. One of them was sent down to the ground from there, and dug its way through eight blocks of a keep's wall.
            let high = *big && p.y > g.min.y + STAY_UP;
            let mut near = 0;
            if high {
                let m = g.middle();
                let mut beside: Vec<Pos> = [(3, 0), (-3, 0), (0, 3), (0, -3)].map(|(x, z)| p.add(x, 0, z)).into_iter().filter(|q| g.covers(*q)).collect();
                beside.sort_by_key(|q| q.flat(Pos { y: q.y, ..m }) as i64);
                near = beside.len();
                out.splice(0..0, beside.into_iter().map(|q| (0, q)));
            }
            // Off the nearest side, or the next one if there was no way to the last. Somebody's house may stand there, so nothing gets
            // broken before all four have been tried.
            let last = bot.order.as_ref().and_then(|o| if let Act::Go { to, near: 1, gently } = o.act { out.iter().position(|(_, q)| *q == to).map(|i| (i, gently)) } else { None });
            // Up there it only digs when there is no other way, and only to where it's three blocks beside. One stood in a hole of a keep's wall that
            // it had made itself, with no way out of it, until the whole job was given up.
            let (side, gently) = match last { None => (0, true), Some((i, _)) if i + 1 == out.len() => (0, near == 0 && high), Some((i, false)) if high && i + 1 >= near => (0, true), Some((i, gently)) => (i + 1, gently) };
            let to = out[side].1;
            self.next += 1;
            acts.insert(b.clone(), (0, self.next, Act::Go { to, near: 1, gently }));
        }
    }
}
