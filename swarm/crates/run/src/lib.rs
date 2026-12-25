//! The test on a real server, without the sockets: lines from the players in, lines for them out. `main.rs` does the rest.
//!
//! One of the players is the runner. It is flown by the same rule that the simulator's flyer runs by, with what its own
//! client sees of the bots. The planner is never told where it is: it only knows what the bots see.

pub mod go;
pub mod measure;

use measure::{Flight, Measure};
use std::collections::BTreeMap;
use std::f64::consts::{PI, TAU};
use swarm_link::{Act, Down, Order, State, Up, VERSION, Vec3, feed::Feed};
use swarm_pilot::{CRUISE, Fix, flee, geo::*, runner::{Eyes, Runner as Person, Style}};
use swarm_planner::clock::{Clocks, FAR};
use swarm_planner::intercept::{How, Intercept, Settings};
use swarm_planner::{Bot, Job, JobId, Plan, Planner, Rules, Stage, Track, UNKNOWN_ORDER, View};

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Start {
    /// Around the runner, 80 blocks out.
    Ring,
    /// Together, 600 blocks ahead on its route.
    Camp,
    /// Spread out around a point 1000 blocks ahead on its route, 480 blocks from it. The runner flies in between two of them.
    Posts,
    /// Side by side, 150 blocks behind it.
    Behind,
}

#[derive(Clone, Debug)]
pub struct Setup {
    /// The player that runs, by name.
    pub runner: String,
    pub bots: usize,
    pub start: Start,
    /// One entry for each flight.
    pub flights: Vec<How>,
    /// Where the runner waits, and the way it goes from there, in degrees from east to south.
    pub origin: Vec3,
    pub heading: f64,
    pub floor: f64,
    pub roof: f64,
    /// Ticks until the runner acts on what it sees, and how far it looks.
    pub react: i64,
    pub sight: f64,
    /// How it flies, one entry for each flight, and whom it notices.
    pub styles: Vec<Style>,
    pub eyes: Eyes,
    /// The first flight's seed. Each flight after it has the next number.
    pub seed: u64,
    /// How far out the net is put up. Further than the runner notices anybody, and nearer than the bots see.
    pub wide: f64,
    /// Ticks for a flight, counted from the start signal.
    pub limit: i64,
    /// A place on the ground under open sky, for the feet of a player who has to be brought back.
    pub home: Option<Vec3>,
}

/// Somebody who gets no nearer to its place for this many ticks doesn't get there alone. Shut in a cave, for instance.
const LATE: i64 = 600;
/// Seconds without damage for somebody who is brought back, and ticks until the next flight may start. No flight is flown
/// with that protection on, or a crash wouldn't show.
const SAFE_SECONDS: i64 = 10;
const SAFE_TICKS: i64 = 400;
/// The runner lights one about every 26 ticks, and most flights are over in a third of the time they may take.
const FLIGHT_ROCKET: u32 = 26 * 3;

/// What to type into the server's console to bring a player back. To the ground and never into the air: a player who isn't
/// gliding falls from there. It may still arrive with speed, so nothing hurts it for a moment.
pub fn bring_back(name: &str, home: Vec3) -> Vec<String> {
    // The name came over a socket. Anything else than a player's name could be another command.
    if name.is_empty() || name.len() > 16 || !name.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'_') { return vec![]; }
    vec![format!("effect give {name} minecraft:resistance {SAFE_SECONDS} 4 true"), format!("tp {name} {} {} {}", home[0], home[1], home[2])]
}

/// Holds each bot at its own place until everybody is there.
struct Gather { places: BTreeMap<String, Vec3> }
impl Job for Gather {
    fn size(&self) -> (usize, usize) { (self.places.len(), self.places.len()) }
    fn fits(&self, bot: &Bot, _: &BTreeMap<String, Track>, _: i64) -> Option<f64> { self.places.contains_key(&bot.id).then_some(0.) }
    fn plan(&mut self, v: &View) -> Plan {
        let acts = v.crew.iter().filter_map(|b| Some((b.id.clone(), Act::Fly { at: *self.places.get(&b.id)?, vel: [0.; 3], from: v.now }))).collect();
        Plan { stage: Stage::Going("gathering".into()), acts, net: vec![] }
    }
}

/// Brings down who is in the air and has nothing to do. Somebody whose game crashed is still gliding when it comes back, its
/// order is gone, and it would sink into whatever is ahead. This is always the last job, so it gets who is left over.
#[derive(Default)]
pub(crate) struct Strays { primed: BTreeMap<String, u8> }
impl Job for Strays {
    fn size(&self) -> (usize, usize) { (1, usize::MAX) }
    /// Who had an order before is on its way down already.
    fn fits(&self, bot: &Bot, _: &BTreeMap<String, Track>, _: i64) -> Option<f64> { bot.state.as_ref().is_some_and(astray).then_some(0.) }
    fn takes_worn(&self) -> bool { true }
    fn plan(&mut self, v: &View) -> Plan {
        // It may crash again.
        self.primed.retain(|id, _| v.crew.iter().any(|b| b.id == *id && b.state.as_ref().is_some_and(astray)));
        // Baritone ignores `land` while it has no order at all, so it gets another one to drop first. When it doesn't say that
        // it took that, it is told to land all the same.
        let acts = v.crew.iter().filter_map(|b| {
            let s = b.state.as_ref().filter(|s| astray(s))?;
            let n = self.primed.entry(b.id.clone()).or_default();
            *n = n.saturating_add(1);
            (*n <= 3).then(|| (b.id.clone(), Act::Fly { at: s.p, vel: [0.; 3], from: v.now }))
        }).collect();
        Plan { stage: Stage::Going(String::new()), acts, net: vec![] }
    }
}
/// In the air, and without any order since it joined.
fn astray(s: &State) -> bool { s.gliding && s.hp > 0. && s.order == 0 }

/// What the runner's own client says, and what it is told. `out` when it said that it can't fly, until it is refilled.
#[derive(Default)]
struct Runner { pilot: Option<Person>, here: bool, out: bool, state: Option<State>, seen: BTreeMap<String, Vec<(i64, Vec3)>>, n: u64, head: f64, met: bool, died: bool }

enum Phase {
    /// Players are missing.
    Joining,
    /// On the way to the start. `ready` is since when everybody has been there.
    Gathering { job: JobId, ready: Option<i64> },
    /// `next` gathers the bots for the flight after this one, as soon as this one is decided.
    Flying { job: JobId, since: i64, over: Option<i64>, next: Option<JobId> },
    Finished,
}

pub struct Show {
    set: Setup,
    planner: Planner,
    runner: Runner,
    phase: Phase,
    /// The job that brings down who is left over, see [`Strays`].
    strays: Option<JobId>,
    now: Option<i64>,
    /// Greetings from before the first state. Only a state says what time it is.
    hellos: Vec<Up>,
    clocks: Clocks,
    feed: Feed,
    measure: Measure,
    ways: Vec<Vec3>,
    /// Who got a place the last time the bots gathered.
    gathered: Vec<String>,
    done: usize,
    out: Vec<(String, String)>,
    pub flown: Vec<(Flight, String)>,
    pub news: Vec<String>,
    /// Commands for the server's console, see [`bring_back`].
    pub console: Vec<String>,
    /// How near each player came that isn't at its place yet, and when it last got nearer.
    behind: BTreeMap<String, (f64, i64)>,
    /// When somebody was last brought back.
    brought: Option<i64>,
    /// Since when somebody is missing, or when that was last said.
    missing: Option<i64>,
}

impl Show {
    pub fn new(set: Setup) -> Self {
        Show { set, planner: Planner::new(Rules::default()), runner: Runner::default(), phase: Phase::Joining, strays: None, now: None, hellos: vec![], clocks: Clocks::default(), feed: Feed::default(), measure: Measure::default(), ways: flee::ways(), gathered: vec![], done: 0, out: vec![], flown: vec![], news: vec![], console: vec![], behind: BTreeMap::new(), brought: None, missing: None }
    }
    pub fn finished(&self) -> bool { matches!(self.phase, Phase::Finished) }
    /// The runner's name.
    pub fn runner(&self) -> &str { &self.set.runner }

    /// One line from a player. An error says what is wrong with it, and changes nothing.
    pub fn hear(&mut self, line: &str) -> Result<(), String> {
        let mut msg = Up::read(line)?;
        match &msg {
            Up::Hello { bot, .. } => self.clocks.join(bot),
            Up::State(s) => self.clocks.state(&s.bot, s.t, self.now.unwrap_or(s.t)),
            _ => {}
        }
        let mut refused = Ok(());
        if let Up::State(s) = &msg {
            match self.now {
                None => self.now = Some(s.t - 1),
                Some(now) if far(s.t + self.clocks.back(&s.bot), now) => {
                    // One player on another server is refused. When most of them agree, it's the clock here that is wrong.
                    let clocks = || self.clocks.said();
                    if clocks().filter(|t| !far(*t, s.t)).count() * 2 <= clocks().count() { return Err(format!("{} says it is tick {}, and the others {now}", s.bot, s.t)); }
                    self.news.push(format!("the server's clock went from {now} to {}", s.t));
                    self.restart(Some(s.t - 1));
                }
                _ => {}
            }
            // One that is refused must not cost the others theirs.
            for h in std::mem::take(&mut self.hellos) { if let Err(e) = self.take(h) { refused = Err(e); } }
        } else if self.now.is_none() {
            if matches!(msg, Up::Hello { .. }) { self.hellos.push(msg); }
            return Ok(());
        }
        self.clocks.heard(&mut msg, self.now.unwrap_or(0));
        if let Up::Bye { bot, .. } = &msg { self.clocks.leave(bot); }
        self.take(msg).and(refused)
    }

    fn take(&mut self, msg: Up) -> Result<(), String> {
        let now = self.now.expect("set by the first state");
        let whose = match &msg {
            Up::Hello { bot, .. } | Up::Touch { bot, .. } | Up::Hurt { bot, .. } | Up::Cannot { bot, .. } | Up::Bye { bot, .. } => bot.clone(),
            Up::State(s) => s.bot.clone(),
            Up::Saw(s) => s.bot.clone(),
            Up::Where { .. } | Up::Route { .. } | Up::Unknown => return Ok(()),
        };
        // The planner's clock follows whoever is furthest. A tick is planned once, see `step`.
        let ahead = if let Up::State(s) = &msg { s.t.max(now) } else { now };
        if whose == self.set.runner { self.take_runner(msg)?; } else {
            match &msg {
                Up::Hello { bot, .. } => self.news.push(format!("{bot} joined")),
                Up::State(s) => { self.measure.bot(s); if self.flying() { show(&mut self.feed, s); } }
                Up::Saw(s) if s.other == self.set.runner => self.measure.saw(s),
                Up::Touch { bot, t, other } if *other == self.set.runner => { self.measure.touch(bot, *t); self.news.push(format!("{bot} touched {other}")); }
                Up::Cannot { bot, why, .. } | Up::Bye { bot, why, .. } => self.news.push(format!("{bot} is out: {why}")),
                _ => {}
            }
            self.planner.hear(msg, ahead)?;
        }
        if ahead > now { self.pending(ahead); }
        Ok(())
    }

    fn take_runner(&mut self, msg: Up) -> Result<(), String> {
        match msg {
            Up::Hello { v, bot, .. } => {
                if v > VERSION { return Err(format!("{bot} speaks version {v}")); }
                self.runner = Runner { here: true, ..Runner::default() };
                self.out.push((bot.clone(), Down::Welcome { v: VERSION, bot: bot.clone() }.line()));
                self.news.push(format!("{bot} joined, and will run"));
            }
            Up::State(s) => {
                if let (Phase::Flying { over: None, .. }, Some(b)) = (&self.phase, &self.runner.state) { self.runner.died |= measure::lost(b, &s); }
                self.measure.runner(&s);
                if self.flying() { show(&mut self.feed, &s); }
                self.runner.out &= self.worn(&s).is_some();
                self.runner.state = Some(s);
            }
            Up::Saw(s) => {
                let seen = self.runner.seen.entry(s.other).or_default();
                if seen.last().is_none_or(|(t, _)| s.t > *t) { seen.push((s.t, s.p)); }
                if seen.len() > 40 { seen.remove(0); }
            }
            Up::Cannot { why, .. } if why != UNKNOWN_ORDER => if !std::mem::replace(&mut self.runner.out, true) { self.news.push(format!("the runner can't fly: {why}")); },
            Up::Cannot { why, .. } | Up::Bye { why, .. } => { self.runner.here = false; self.news.push(format!("the runner is out: {why}")); }
            _ => {}
        }
        Ok(())
    }

    /// A player's connection broke.
    pub fn gone(&mut self, name: &str) {
        let now = self.now.unwrap_or(0);
        self.clocks.leave(name);
        self.hellos.retain(|h| !matches!(h, Up::Hello { bot, .. } if bot == name));
        if name == self.set.runner { self.runner.here = false; self.news.push("the runner is gone".into()); }
        else if self.planner.hear(Up::Bye { bot: name.into(), t: now, why: "connection lost".into() }, now).is_ok() { self.news.push(format!("{name} is gone")); }
        // Nobody moves the clock on any more, and it may be another one when they come back.
        if self.clocks.is_empty() { self.restart(None); }
    }

    /// Forgets all that has a time to it. The flights that are done stay done.
    fn restart(&mut self, now: Option<i64>) {
        if let (Phase::Flying { job, over, next, .. }, Some(was)) = (&self.phase, self.now) {
            match (*job, *over, *next) {
                (job, Some(t), next) => self.end(t, was, job, next),
                _ => self.news.push(format!("flight {} is flown again from the start", self.done + 1)),
            }
        }
        if !self.finished() { self.phase = Phase::Joining; }
        self.planner.restart(now.unwrap_or(0));
        self.strays = None;
        (self.runner.state, self.runner.out) = (None, false);
        self.runner.seen.clear();
        self.behind.clear();
        self.gathered.clear();
        self.clocks.restart();
        (self.now, self.brought, self.missing) = (now, None, None);
    }

    fn flying(&self) -> bool { matches!(self.phase, Phase::Flying { .. }) }

    /// Every tick up to `to`, each once.
    fn pending(&mut self, to: i64) {
        let from = self.now.expect("set by the first state");
        for now in from + 1..=to {
            self.now = Some(now);
            self.stage(now);
            let (orders, notes) = self.planner.tick(now);
            for d in orders { match d { Down::Order(o) => self.send(o), Down::Welcome { ref bot, .. } => self.out.push((bot.clone(), d.line())), Down::Unknown => {} } }
            // What the strays' job says is for nobody.
            for n in notes.iter().filter(|n| !matches!(n, swarm_planner::Note::Stage { stage, .. } if stage.text().is_empty())) {
                if self.flying() && !matches!(n, swarm_planner::Note::Joined { .. }) { n.show(now, &mut self.feed); }
                if let swarm_planner::Note::Stage { stage, .. } = n { self.news.push(stage.text().into()); }
                // One that refused an order has said so itself.
                if let swarm_planner::Note::Lost { bot, why } = n && !why.starts_with("could not") { self.news.push(format!("{bot} is out: {why}")); }
            }
            self.run(now);
        }
    }

    /// Every player gets its orders by its own clock.
    fn send(&mut self, mut order: Order) {
        self.clocks.told(&mut order);
        self.out.push((order.bot.clone(), Down::Order(order).line()));
    }

    /// Lines to send: to whom, and what.
    pub fn lines(&mut self) -> Vec<(String, String)> { std::mem::take(&mut self.out) }

    fn way(&self) -> Vec3 { let a = self.set.heading.to_radians(); [a.cos(), 0., a.sin()] }

    fn places(&self) -> BTreeMap<String, Vec3> {
        let (n, way) = (self.gathered.len(), self.way());
        self.gathered.iter().enumerate().map(|(i, b)| (b.clone(), match self.set.start {
            // One of them right ahead, which is how the simulated ring lies on average best.
            Start::Ring => { let a = self.set.heading.to_radians() + i as f64 * TAU / n as f64; add(self.set.origin, [80. * a.cos(), 0., 80. * a.sin()]) }
            // Far enough apart to circle without bumping into each other.
            Start::Posts => { let a = self.set.heading.to_radians() + PI + (i as f64 + 0.5) * TAU / n as f64; add(add(self.set.origin, mul(way, 1000.)), [480. * a.cos(), 0., 480. * a.sin()]) }
            Start::Camp => add(add(self.set.origin, mul(way, 600.)), mul([-way[2], 0., way[0]], 30. * (i as f64 - (n as f64 - 1.) / 2.))),
            Start::Behind => add(add(self.set.origin, mul(way, -150.)), mul([-way[2], 0., way[0]], 30. * (i as f64 - (n as f64 - 1.) / 2.))),
        })).collect()
    }

    fn add(&mut self, job: impl Job + 'static) -> JobId {
        if let Some(j) = self.strays { self.planner.stop(j, ""); }
        let id = self.planner.add(job);
        self.strays = Some(self.planner.add(Strays::default()));
        id
    }

    fn gather(&mut self) -> JobId {
        self.gathered = self.fit();
        self.behind.clear();
        self.add(Gather { places: self.places() })
    }

    fn stage(&mut self, now: i64) {
        if self.strays.is_none() { self.strays = Some(self.planner.add(Strays::default())); }
        match self.phase {
            Phase::Joining => {
                self.planner.rest();
                if self.fit().len() < self.set.bots || !self.runner_fit() { return self.miss(now); }
                self.missing = None;
                let job = self.gather();
                self.phase = Phase::Gathering { job, ready: None };
            }
            Phase::Gathering { job, ready } => {
                self.planner.rest();
                // Also when one came back since the places were given out: it has none.
                if self.fit() != self.gathered || self.gathered.len() < self.set.bots || !self.runner_fit() {
                    self.planner.stop(job, "somebody is missing");
                    self.phase = Phase::Joining;
                    return;
                }
                let places = self.places();
                self.fetch(&places, now);
                let all = there(self.runner.state.as_ref(), self.set.origin) && places.iter().all(|(id, at)| there(self.planner.bots[id].state.as_ref(), *at));
                let ready = if all { ready.or(Some(now)) } else { None };
                self.phase = Phase::Gathering { job, ready };
                if ready.is_some_and(|r| now - r >= 60) && self.brought.is_none_or(|b| now - b >= SAFE_TICKS) { self.go(job, now); }
            }
            Phase::Flying { job, since, over, next } => {
                let ended = self.planner.stage(job).is_some_and(Stage::over) || now - since > self.set.limit || !self.runner.here || self.runner.out || self.runner.died || self.runner_sinks().is_some();
                match over {
                    None if ended => {
                        self.planner.stop(job, if self.runner.died { "the runner died" } else if self.runner.out || !self.runner.here { "the runner is out" } else if let Some(why) = self.runner_sinks() { why } else { "time is up" });
                        // Without the next job they would start to land, on whatever is under them.
                        let next = (self.done + 1 < self.set.flights.len()).then(|| self.gather());
                        self.phase = Phase::Flying { job, since, over: Some(now), next };
                    }
                    // Two more seconds, to see what a hit did to the runner.
                    Some(t) if now - t >= 40 => self.end(t, now, job, next),
                    _ => {}
                }
            }
            Phase::Finished => {}
        }
    }

    /// The bots that are here and can fly.
    fn fit(&self) -> Vec<String> { self.planner.bots.values().filter(|b| b.state.is_some() && !b.spent && b.tired(&self.planner.rules).is_none()).map(|b| b.id.clone()).collect() }

    /// Why the runner can't start a flight, if so. One that began with the last few fireworks would end at once, and count.
    /// It may be hurt, and the bots wouldn't be let go like that.
    fn worn(&self, s: &State) -> Option<&'static str> { if s.hp <= 0. { Some("dead") } else if s.wing < self.planner.rules.wing_at(s.p[1]) + (self.set.limit / 20).clamp(0, 200) as u32 { Some("short of elytra for a whole flight") } else if s.rockets < self.planner.rules.rockets + self.set.limit.clamp(0, 4000) as u32 / FLIGHT_ROCKET { Some("short of fireworks for a flight") } else { self.planner.rules.tired(&State { hp: 20., ..s.clone() }) } }
    /// Its elytra or its fireworks last for the way down and not much longer. It flies on until it drops, over lava as well,
    /// and nobody else says when to stop.
    fn runner_sinks(&self) -> Option<&'static str> {
        let (s, r) = (self.runner.state.as_ref()?, &self.planner.rules);
        if s.wing < r.wing_at(s.p[1]) { Some("the runner's elytra is worn out") } else if s.rockets < r.rockets { Some("the runner is out of fireworks") } else { None }
    }
    fn runner_fit(&self) -> bool { self.runner.here && !self.runner.out && self.runner.state.as_ref().is_some_and(|s| self.worn(s).is_none()) }

    /// Says once a minute who holds everybody up, and why.
    fn miss(&mut self, now: i64) {
        if now - *self.missing.get_or_insert(now) < 1200 { return; }
        self.missing = Some(now);
        let mut why: Vec<String> = self.planner.bots.values().filter_map(|b| Some(format!("{} is {}", b.id, b.tired(&self.planner.rules)?))).collect();
        if !self.runner.here { why.push("the runner isn't here".into()); } else if let Some(w) = self.runner.state.as_ref().and_then(|s| self.worn(s)) { why.push(format!("the runner is {w}")); }
        why.push(format!("{} of {} bots are here", self.planner.bots.len(), self.set.bots));
        self.news.push(format!("still waiting: {}", why.join(", ")));
    }

    /// Looks who doesn't get to its place, and asks for that player to be brought back to the ground where all of them started.
    /// From there it flies to its place by itself.
    fn fetch(&mut self, places: &BTreeMap<String, Vec3>, now: i64) {
        let states = places.iter().filter_map(|(b, at)| Some((self.planner.bots.get(b)?.state.as_ref()?, *at))).chain(self.runner.state.as_ref().map(|s| (s, self.set.origin)));
        // Somebody who is dead comes back on its own ground anyway.
        let all: Vec<(String, State, Vec3)> = states.filter(|(s, _)| s.hp > 0.).map(|(s, at)| (s.bot.clone(), s.clone(), at)).collect();
        for (name, s, place) in all {
            let far = len(sub(s.p, place));
            if there(Some(&s), place) { self.behind.remove(&name); continue; }
            let (best, since) = self.behind.entry(name.clone()).or_insert((far, now));
            if far < *best - 5. { (*best, *since) = (far, now); }
            if now - *since < LATE { continue; }
            (*best, *since) = (far, now);
            let how = if s.gliding { "in the air" } else { "not gliding" };
            self.news.push(format!("{name} doesn't get to its place: {how} at {:.0} {:.0} {:.0}, {far:.0} blocks away", s.p[0], s.p[1], s.p[2]));
            let lines = self.set.home.map(|h| bring_back(&name, h)).unwrap_or_default();
            if lines.is_empty() { self.news.push("bring it back to the ground at the start, not into the air. With --home X,Y,Z this prints the commands".into()); continue; }
            self.console.extend(lines);
            self.brought = Some(now);
        }
    }

    fn style(&self) -> Style { self.set.styles[self.done] }

    fn go(&mut self, gather: JobId, now: i64) {
        let how = self.set.flights[self.done];
        self.planner.stop(gather, "go");
        let job = self.add(Intercept::new(Settings { min: self.set.bots.min(3), floor: self.set.floor, roof: self.set.roof, limit: self.set.limit, wide: self.set.wide, how, ..Settings::new(&self.set.runner) }));
        self.phase = Phase::Flying { job, since: now, over: None, next: None };
        self.runner.head = self.set.heading.to_radians();
        self.runner.met = false;
        self.runner.pilot = Some(Person::new(self.style(), self.set.eyes, self.set.seed + self.done as u64));
        self.runner.died = false;
        self.feed = Feed::new(&format!("Flight {}, {how:?}, {:?}, {} runner", self.done + 1, self.set.start, self.style().name()), "1.21.4", "overworld");
        self.feed.bot(&self.set.runner, &self.set.runner, now);
        for b in self.planner.bots.values() { self.feed.bot(&b.id, &b.name, now); }
        self.measure.begin(now);
    }

    fn end(&mut self, over: i64, now: i64, job: JobId, next: Option<JobId>) {
        let why = self.planner.stage(job).map_or("", |s| s.text()).to_string();
        let mut flight = self.measure.end(self.done + 1, self.set.flights[self.done], self.set.start, over, now, &why);
        (flight.style, flight.seed) = (self.style(), self.set.seed + self.done as u64);
        let mut feed = std::mem::take(&mut self.feed);
        let outcome = flight.touched.as_ref().map_or("got away".into(), |(b, s)| format!("touched by {b} after {s:.1} s"));
        feed.end(&self.set.runner, &outcome);
        for b in self.planner.bots.keys() { feed.end(b, "done"); }
        self.flown.push((flight, feed.lines.join("\n") + "\n"));
        self.done += 1;
        // The next flight starts from wherever they are.
        self.phase = next.map_or(Phase::Finished, |job| Phase::Gathering { job, ready: None });
    }

    /// The runner's order for this tick.
    fn run(&mut self, now: i64) {
        let Some(s) = self.runner.state.clone().filter(|_| self.runner.here) else { return };
        let act = match self.phase {
            Phase::Joining if self.done == 0 && !astray(&s) && self.runner.n == 0 => return,
            Phase::Joining if self.done == 0 => Act::Land,
            Phase::Finished => Act::Land,
            // It would refuse everything else.
            _ if self.runner.out => Act::Land,
            // At once. What it has left is for the way to dry ground.
            Phase::Flying { .. } if self.runner_sinks().is_some() => Act::Land,
            Phase::Joining | Phase::Gathering { .. } if !self.runner_fit() => Act::Land,
            Phase::Joining | Phase::Gathering { .. } => Act::Fly { at: self.set.origin, vel: [0.; 3], from: now },
            Phase::Flying { .. } => {
                // Everybody who was ever seen, so that each keeps its number. Who is out of sight is far away.
                let bots: Vec<Fix> = self.runner.seen.values().map(|s| shown(s, now, now - (self.set.react - 1)).unwrap_or(Fix { at: [1e7; 3], vel: [0.; 3], t: now })).collect();
                let step = self.runner.pilot.as_mut().and_then(|r| r.fly(now, s.p, s.v, &bots, &self.ways, self.set.sight, self.set.floor, self.set.roof));
                let look = match step {
                    Some(u) => { self.runner.head = u.look[2].atan2(u.look[0]); self.runner.met = true; u.look }
                    None => [self.runner.head.cos(), 0.03, self.runner.head.sin()],
                };
                let look = unit(look);
                if step.is_some_and(|u| u.coast) { Act::Glide { way: look } }
                // A point that keeps its distance: the pilot then looks exactly this way.
                else { Act::Fly { at: add(s.p, mul(look, 100.)), vel: mul(look, CRUISE), from: now } }
            }
        };
        // It needs an order before it can drop that and land, like the bots.
        let act = if act == Act::Land && astray(&s) && self.runner.n < 3 { Act::Fly { at: s.p, vel: [0.; 3], from: now } } else { act };
        if act == Act::Land && self.runner.n > 0 && now % 20 != 0 { return; }
        self.runner.n += 1;
        self.send(Order { bot: self.set.runner.clone(), n: self.runner.n, t: now, until: now + 40, job: "run".into(), act });
    }
}

/// Ten seconds or more apart, so not the same clock.
fn far(a: i64, b: i64) -> bool { (a - b).abs() > FAR }

fn there(s: Option<&State>, at: Vec3) -> bool { s.is_some_and(|s| s.gliding && len(sub(s.p, at)) < 40.) }

/// The newest of these places that isn't newer than `upto`, with the movement since the one before. None after two seconds.
fn shown(places: &[(i64, Vec3)], now: i64, upto: i64) -> Option<Fix> {
    let i = places.iter().rposition(|(t, _)| *t <= upto).filter(|i| now - places[*i].0 < 40)?;
    let (t, at) = places[i];
    let vel = i.checked_sub(1).map_or([0.; 3], |b| mul(sub(at, places[b].1), 1. / (t - places[b].0) as f64));
    Some(Fix { at, vel, t })
}

fn show(feed: &mut Feed, s: &State) { feed.tick(&s.bot, s.t, &s.p, s.look, s.hp, s.gliding, &[("rockets", s.rockets as f64)]); }
