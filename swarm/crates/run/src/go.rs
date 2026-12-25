//! The longer jobs with real bots, without the sockets: lines from the players in, lines for them out. `bin/swarm-go.rs` does
//! the rest.
//!
//! Some of the players can be flown by this as well, so that a test needs nobody at the keyboard: one who goes round a few
//! places, like a runner to look for or a player to stay with, and ones who attack. They are no bots of the planner. It only
//! knows of them what the bots see.
use crate::{Strays, far, measure::lost};
use std::collections::BTreeMap;
use swarm_link::{Act, Down, Order, State, Up, VERSION, Vec3};
use swarm_pilot::{CRUISE, geo::*};
use swarm_planner::{JobId, Note, Planner, Rules, Stage, UNKNOWN_ORDER, clock::Clocks, escort::{self, Escort}, pack::{self, Pack}, search::{self, From, Search}, swap::Swap};

#[derive(Clone, Debug, PartialEq)]
pub enum Move {
    /// Look for the first of `runners`, or for anybody, in `area`.
    Search,
    /// Catch all of `runners`.
    Pack,
    /// Stay with `player` and keep attackers off.
    Escort,
}

#[derive(Clone, Debug)]
pub struct Setup {
    pub job: Move,
    pub bots: usize,
    pub runners: Vec<String>,
    pub player: String,
    /// Attackers that are known from the start. Others count once they have hurt the player or a bot.
    pub foes: Vec<String>,
    /// Never to be hit.
    pub friends: Vec<String>,
    /// The middle of what is to be searched, and how far it goes to each side.
    pub area: Option<(f64, f64, f64)>,
    /// A chest with fireworks and elytra. With it bots are swapped out, and `duty` of them are wanted at a time.
    pub supplies: Option<Vec3>,
    pub dim: Option<String>,
    pub duty: usize,
    /// What a full bot has.
    pub rockets: u32,
    pub wing: u32,
    pub floor: f64,
    pub roof: f64,
    /// Ticks for the job.
    pub limit: i64,
    /// Players that this flies from one place to the next, round and round.
    pub rounds: BTreeMap<String, Vec<Vec3>>,
    /// Players that this has attack the player, this many ticks after the start.
    pub attack: Vec<String>,
    pub after: i64,
}
impl Setup {
    pub fn new(job: Move) -> Setup {
        Setup { job, bots: 3, runners: vec![], player: String::new(), foes: vec![], friends: vec![], area: None, supplies: None, dim: None, duty: 2, rockets: 256, wing: 400, floor: 80., roof: 300., limit: 6000, rounds: BTreeMap::new(), attack: vec![], after: 400 }
    }
    /// What is missing or makes no sense.
    pub fn problem(&self) -> Option<&'static str> {
        match self.job {
            Move::Search if self.area.is_none() => Some("a search needs --area X,Z,HALF"),
            Move::Pack if self.runners.is_empty() => Some("name the runners with --runner A,B"),
            Move::Escort if self.player.is_empty() => Some("name the player with --player NAME"),
            _ if !self.attack.is_empty() && self.player.is_empty() => Some("--attack needs --player"),
            _ if self.supplies.is_some() && self.duty >= self.bots => Some("with --supplies there have to be more --bots than --duty, or nobody can take over"),
            _ if self.supplies.is_some() && !(64..=36 * 64).contains(&self.rockets) => Some("--rockets is what a bot carries when it's full: 64 to 2304"),
            _ if self.supplies.is_some() && !(150..=432).contains(&self.wing) => Some("--wing is what is left of a good elytra: 150 to 432"),
            _ if self.roof < self.floor + 40. => Some("--roof has to be 40 blocks over --floor, or more"),
            _ if self.rounds.values().any(|r| r.len() < 2) => Some("a round needs two places or more"),
            _ => None,
        }
    }
    fn job(&self) -> Box<dyn FnOnce(&mut Planner) -> JobId> {
        let (floor, roof, limit) = (self.floor, self.roof, self.limit);
        let max = if self.supplies.is_some() { self.duty } else { self.bots };
        let (x, z, half) = self.area.unwrap_or_default();
        match self.job {
            Move::Search => { let s = search::Settings { target: self.runners.first().cloned(), friends: self.friends(), from: From::Area { x, z, half }, min: 1, max, floor, roof, limit }; Box::new(move |p| p.add(Search::new(s))) }
            Move::Pack => { let names: Vec<&str> = self.runners.iter().map(|r| r.as_str()).collect(); let s = pack::Settings { max, floor, roof, limit, area: self.area, ..pack::Settings::new(&names) }; Box::new(move |p| p.add(Pack::new(s))) }
            Move::Escort => { let s = escort::Settings { max, floor, roof, limit, foes: self.foes.clone(), friends: self.friends.clone(), patience: limit, ..escort::Settings::new(&self.player) }; Box::new(move |p| p.add(Escort::new(s))) }
        }
    }
    fn friends(&self) -> Vec<String> { self.friends.iter().cloned().chain(std::iter::once(self.player.clone())).filter(|p| !p.is_empty()).collect() }
    fn flown(&self, name: &str) -> bool { self.rounds.contains_key(name) || self.attack.iter().any(|a| a == name) }
}

/// A player that this flies.
#[derive(Default)]
struct Flown { state: Option<State>, n: u64, leg: usize, died: bool, out: bool }

/// What came of it.
#[derive(Clone, Debug, Default, PartialEq)]
pub struct Outcome {
    /// Seconds until one of the runners was seen, and until each was hit.
    pub seen: Option<f64>,
    pub hit: BTreeMap<String, f64>,
    /// Hits on the player, on bots, and by bots on somebody who was no runner and no attacker.
    pub player_hurt: u32,
    pub bots_hurt: u32,
    pub wrong: u32,
    /// Seconds in which at least as many bots as wanted were within 60 blocks of the player, and all seconds since the bots
    /// first were.
    pub there: u32,
    pub all: u32,
    /// How often a bot came back full from the supplies, and which bots died.
    pub refilled: u32,
    pub died: Vec<String>,
    pub player_died: bool,
    pub why: String,
}

pub struct Go {
    set: Setup,
    planner: Planner,
    clocks: Clocks,
    now: Option<i64>,
    hellos: Vec<Up>,
    flown: BTreeMap<String, Flown>,
    job: Option<(JobId, i64)>,
    /// The job that brings down who is left over, see [`Strays`].
    strays: Option<JobId>,
    over: Option<i64>,
    last: BTreeMap<String, State>,
    empty: BTreeMap<String, bool>,
    missing: Option<i64>,
    out: Vec<(String, String)>,
    pub news: Vec<String>,
    pub result: Outcome,
}

impl Go {
    pub fn new(set: Setup) -> Go {
        let mut rules = Rules::default();
        rules.swap = set.supplies.map(|at| Swap { dim: set.dim.clone(), rockets: set.rockets, wing: set.wing, ..Swap::new(at, set.duty) });
        Go { set, planner: Planner::new(rules), clocks: Clocks::default(), now: None, hellos: vec![], flown: BTreeMap::new(), job: None, strays: None, over: None, last: BTreeMap::new(), empty: BTreeMap::new(), missing: None, out: vec![], news: vec![], result: Outcome::default() }
    }
    /// The job is over, and everybody had two seconds to hear that they should land.
    pub fn finished(&self) -> bool { self.over.is_some_and(|t| self.now.is_none_or(|n| n - t > 100)) }
    /// Lines to send: to whom, and what.
    pub fn lines(&mut self) -> Vec<(String, String)> { std::mem::take(&mut self.out) }

    pub fn hear(&mut self, line: &str) -> Result<(), String> {
        let mut msg = Up::read(line)?;
        let mut refused = Ok(());
        match &msg {
            Up::Hello { bot, .. } => self.clocks.join(bot),
            Up::State(s) => self.clocks.state(&s.bot, s.t, self.now.unwrap_or(s.t)),
            _ => {}
        }
        if let Up::State(s) = &msg {
            match self.now {
                None => self.now = Some(s.t - 1),
                Some(now) if far(s.t + self.clocks.back(&s.bot), now) => {
                    let said: Vec<i64> = self.clocks.said().collect();
                    if said.iter().filter(|t| !far(**t, s.t)).count() * 2 <= said.len() { return Err(format!("{} says it is tick {}, and the others {now}", s.bot, s.t)); }
                    self.news.push("the server's clock starts somewhere else, so the job begins again".into());
                    self.planner.restart(s.t - 1);
                    self.clocks.restart();
                    (self.now, self.job, self.strays, self.missing) = (Some(s.t - 1), None, None, None);
                    self.result = Outcome::default();
                    self.last.clear();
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

    fn since(&self, now: i64) -> f64 { self.job.map_or(0., |(_, t)| (now - t) as f64 / 20.) }

    fn take(&mut self, msg: Up) -> Result<(), String> {
        let now = self.now.expect("set by the first state");
        let whose = match &msg {
            Up::Hello { bot, .. } | Up::Touch { bot, .. } | Up::Hurt { bot, .. } | Up::Cannot { bot, .. } | Up::Bye { bot, .. } => bot.clone(),
            Up::State(s) => s.bot.clone(),
            Up::Saw(s) => s.bot.clone(),
            Up::Where { .. } | Up::Route { .. } | Up::Unknown => return Ok(()),
        };
        let ahead = if let Up::State(s) = &msg { s.t.max(now) } else { now };
        if let Up::State(s) = &msg { self.state(s, now); }
        if self.set.flown(&whose) { self.take_flown(&whose, msg, now)?; } else {
            match &msg {
                Up::Hello { bot, .. } => self.news.push(format!("{bot} joined")),
                Up::Saw(s) if self.job.is_some() && self.result.seen.is_none() && self.set.runners.contains(&s.other) => { let t = self.since(now); self.result.seen = Some(t); self.news.push(format!("{} sees {} after {t:.0} s", s.bot, s.other)); }
                Up::Touch { bot, other, .. } => {
                    let t = self.since(now);
                    if self.set.runners.contains(other) { if !self.result.hit.contains_key(other) { self.result.hit.insert(other.clone(), t); } }
                    else if !self.set.foes.contains(other) && !self.set.attack.contains(other) { self.result.wrong += 1; }
                    self.news.push(format!("{bot} hit {other} after {t:.0} s"));
                }
                Up::Cannot { bot, why, .. } | Up::Bye { bot, why, .. } => self.news.push(format!("{bot}: {why}")),
                _ => {}
            }
            self.planner.hear(msg, ahead)?;
        }
        if ahead > now { self.pending(ahead); }
        Ok(())
    }

    /// What everybody's own health says. Every bot hears of the same blow, so those words aren't counted.
    fn state(&mut self, s: &State, now: i64) {
        if let Some(b) = self.last.insert(s.bot.clone(), s.clone()).filter(|_| self.job.is_some() && self.over.is_none()) {
            let bot = !self.set.flown(&s.bot);
            if s.hp < b.hp && s.hp > 0. { if s.bot == self.set.player { self.result.player_hurt += 1; } else if bot { self.result.bots_hurt += 1; } }
            if lost(&b, s) || s.hp <= 0. && b.hp > 0. {
                if s.bot == self.set.player { self.result.player_died = true; } else if bot { self.result.died.push(s.bot.clone()); }
                self.news.push(format!("{} died after {:.0} s", s.bot, self.since(now)));
            }
        }
        if let Some(w) = &self.planner.rules.swap {
            let full = s.rockets * 10 >= w.rockets * 8 && s.wing * 10 >= w.wing * 8;
            if self.empty.insert(s.bot.clone(), !full) == Some(true) && full && self.job.is_some() && !self.set.flown(&s.bot) { self.result.refilled += 1; self.news.push(format!("{} is full again after {:.0} s", s.bot, self.since(now))); }
        }
    }

    fn take_flown(&mut self, whose: &str, msg: Up, now: i64) -> Result<(), String> {
        match msg {
            Up::Hello { v, bot, .. } => {
                if v > VERSION { return Err(format!("{bot} speaks version {v}")); }
                self.flown.insert(bot.clone(), Flown::default());
                self.out.push((bot.clone(), Down::Welcome { v: VERSION, bot: bot.clone() }.line()));
                self.news.push(format!("{bot} joined, and is flown from here"));
            }
            // It is brought down in time as well, and goes on once it has new gear.
            Up::State(s) => if let Some(f) = self.flown.get_mut(whose) {
                let tired = self.planner.rules.tired(&s).filter(|_| s.hp > 0.);
                if let Some(why) = tired.filter(|_| s.gliding && !f.out) { self.news.push(format!("{whose} has to land: {why}")); }
                f.out = tired.is_some() || f.out && s.gliding;
                f.state = Some(s);
            },
            Up::Touch { other, .. } if other == self.set.player => self.news.push(format!("{whose} hit {other} after {:.0} s", self.since(now))),
            Up::Cannot { why, .. } if why != UNKNOWN_ORDER => if let Some(f) = self.flown.get_mut(whose) && !std::mem::replace(&mut f.out, true) { self.news.push(format!("{whose}: {why}")); },
            Up::Cannot { why, .. } | Up::Bye { why, .. } => { self.flown.remove(whose); self.news.push(format!("{whose} is out: {why}")); }
            _ => {}
        }
        Ok(())
    }

    /// A player's connection broke.
    pub fn gone(&mut self, name: &str) {
        let now = self.now.unwrap_or(0);
        self.clocks.leave(name);
        self.last.remove(name);
        self.hellos.retain(|h| !matches!(h, Up::Hello { bot, .. } if bot == name));
        if self.flown.remove(name).is_some() || self.planner.hear(Up::Bye { bot: name.into(), t: now, why: "connection lost".into() }, now).is_ok() { self.news.push(format!("{name} is gone")); }
        if self.clocks.is_empty() { self.planner.restart(0); (self.now, self.job, self.strays) = (None, None, None); }
    }

    fn pending(&mut self, to: i64) {
        for now in self.now.expect("set by the first state") + 1..=to {
            self.now = Some(now);
            self.stage(now);
            let (orders, notes) = self.planner.tick(now);
            for d in orders { match d { Down::Order(o) => self.send(o), Down::Welcome { ref bot, .. } => self.out.push((bot.clone(), d.line())), Down::Unknown => {} } }
            for n in notes { match n { Note::Stage { stage, .. } if stage.text().is_empty() => {} Note::Stage { stage, .. } => self.news.push(stage.text().into()), Note::Work { bot, text } if text.starts_with("taking over") => self.news.push(format!("{bot} is {text}")), Note::Lost { bot, why } => self.news.push(format!("{bot} is out: {why}")), _ => {} } }
            self.fly(now);
        }
    }

    fn send(&mut self, mut order: Order) {
        self.clocks.told(&mut order);
        self.out.push((order.bot.clone(), Down::Order(order).line()));
    }

    /// Whoever has healed or has new gear gets work again. With a little to spare, so that nobody goes up and down.
    fn well(&mut self) {
        let rules = &self.planner.rules;
        let fit = |s: &State| rules.tired(&State { hp: s.hp - 4., wing: s.wing.saturating_sub(10), ..s.clone() }).is_none();
        for b in self.planner.bots.values_mut().filter(|b| b.spent && b.state.as_ref().is_some_and(fit)) { b.spent = false; }
    }

    fn stage(&mut self, now: i64) {
        // It has to be the last one, so that it gets only those whom the job doesn't want. Who is down is free again.
        let strays = *self.strays.get_or_insert_with(|| self.planner.add(Strays::default()));
        for b in self.planner.bots.values_mut().filter(|b| b.job == Some(strays) && b.state.as_ref().is_some_and(|s| !s.gliding)) { b.job = None; }
        if now % 100 == 0 { self.well(); }
        if self.over.is_some() { return; }
        self.planner.rest(); // who is well again gets something to do again
        let Some((job, since)) = self.job else {
            let names: Vec<&String> = self.set.rounds.keys().chain(&self.set.attack).filter(|n| !self.flown.get(*n).is_some_and(|f| f.state.is_some())).collect();
            // A runner who is still on the way from the start is no runner to look for.
            let late: Vec<&String> = self.set.rounds.keys().filter(|n| self.flown.get(*n).is_some_and(|f| f.leg == 0)).collect();
            let fit = self.planner.bots.values().filter(|b| b.state.is_some()).count();
            if fit >= self.set.bots && names.is_empty() && late.is_empty() {
                self.job = Some((self.set.job()(&mut self.planner), now));
                self.planner.stop(strays, "");
                self.strays = Some(self.planner.add(Strays::default()));
                self.news.push("go".into());
            } else if now - *self.missing.get_or_insert(now) >= 1200 {
                self.missing = Some(now);
                self.news.push(format!("still waiting: {fit} of {} bots are here{}", self.set.bots, names.iter().map(|n| format!(", {n} isn't")).chain(late.iter().map(|n| format!(", {n} isn't at its first place yet"))).collect::<String>()));
            }
            return;
        };
        if now % 20 == 0 && let Some(p) = self.last.get(&self.set.player).map(|s| s.p) {
            let want = if self.set.supplies.is_some() { self.set.duty } else { self.set.bots };
            let near = self.planner.bots.keys().filter(|b| self.last.get(*b).is_some_and(|s| s.gliding && len(sub(s.p, p)) < 60.)).count();
            if near >= want { self.result.there += 1; }
            if self.result.all > 0 || near >= want { self.result.all += 1; }
        }
        let stage = self.planner.stage(job).cloned();
        let why = match &stage { Some(s) if Stage::over(s) => s.text().to_string(), _ if now - since > self.set.limit => "time is up".into(), _ if self.result.player_died => "the player died".into(), _ => return };
        self.planner.stop(job, &why);
        // Nobody has to be full any more.
        self.planner.rules.swap = None;
        self.result.why = why;
        self.over = Some(now);
    }

    /// Those that this flies itself.
    fn fly(&mut self, now: i64) {
        let begun = self.job.map(|(_, t)| now - t);
        let mut orders = vec![];
        for (name, f) in &mut self.flown {
            let Some(s) = &f.state else { continue };
            f.died |= s.hp <= 0.;
            let act = if f.out || f.died || self.over.is_some() {
                // One that comes back gliding needs an order before it can drop that and land.
                if s.gliding && f.n < 3 && now % 5 == 0 { Act::Fly { at: s.p, vel: [0.; 3], from: now } } else if f.n >= 3 && now % 20 == 5 || !s.gliding && now % 20 == 0 { Act::Land } else { continue }
            } else if let Some(round) = self.set.rounds.get(name) {
                let to = round[f.leg % round.len()];
                let d = sub(to, s.p);
                if d[0].hypot(d[2]) < 25. { f.leg += 1; }
                // A point that is always a little ahead on the way there.
                if now % 5 != 0 { continue; }
                let way = unit(d);
                Act::Fly { at: add(s.p, mul(way, 12.)), vel: mul(way, CRUISE), from: now }
            } else {
                if now % 5 != 0 { continue; }
                // Attackers wait where they are until it's time, and then go for the player by what their own client shows.
                match (begun, self.last.get(&self.set.player)) {
                    (Some(t), Some(p)) if t >= self.set.after => Act::Meet { other: self.set.player.clone(), at: p.p, vel: p.v, from: p.t, alone: false },
                    _ => Act::Fly { at: self.set.rounds.get(&self.set.player).map_or(s.p, |r| add(r[0], [150., 40., 0.])), vel: [0.; 3], from: now },
                }
            };
            f.n += 1;
            orders.push(Order { bot: name.clone(), n: f.n, t: now, until: now + 40, job: "flown".into(), act });
        }
        for o in orders { self.send(o); }
    }

    /// One line for each thing that the marks are about.
    pub fn say(&self) -> Vec<String> {
        let r = &self.result;
        let mut all = vec![format!("over: {}", r.why)];
        if !self.set.runners.is_empty() { all.push(r.seen.map_or("no runner was seen".into(), |t| format!("a runner was seen after {t:.0} s"))); }
        if self.set.job == Move::Pack { all.push(format!("hit {} of {} runners: {}", r.hit.len(), self.set.runners.len(), r.hit.iter().map(|(n, t)| format!("{n} after {t:.0} s")).collect::<Vec<_>>().join(", "))); }
        if !self.set.player.is_empty() { all.push(format!("{} was hurt {} times{}", self.set.player, r.player_hurt, if r.player_died { " and died" } else { "" })); all.push(format!("enough bots beside {} in {} of {} seconds", self.set.player, r.there, r.all)); }
        if self.set.supplies.is_some() { all.push(format!("bots came back full {} times", r.refilled)); }
        all.push(format!("bots hurt {} times, died: {}, hits on others: {}", r.bots_hurt, if r.died.is_empty() { "none".into() } else { r.died.join(", ") }, r.wrong));
        all
    }
}
