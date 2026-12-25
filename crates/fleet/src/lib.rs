//! The controller without a window: who is there, what they are told to do, and the one place where goals come in.
//!
//! Lines from the bots go into [`Fleet::hear`], goals into [`Fleet::ask`], and [`Fleet::lines`] gives what to send back. It has
//! no clock, no socket and no thread, so tests and the made-up sky drive the same code as [`desk::Desk`], which adds those.
//!
//! ```text
//!   button, typed line, script, later an AI ──> Goal ──> Fleet::ask ──> Job ──> swarm planner ──> orders ──> bots
//!                                    Snapshot <── Fleet::snapshot <── swarm planner <── what bots say
//! ```
//!
//! An AI needs those two ends and nothing else: it reads a [`Snapshot`] and gives [`Goal`]s, both plain JSON. It can't send
//! an order to a bot, and it can't undo a stop: only [`YOU`] can release.

pub mod crew;
pub mod desk;
pub mod goal;
pub mod jobs;
pub mod place;
pub mod plan_file;
mod record;
pub mod scout;
pub mod walk;

pub use goal::{Goal, Look, Shape, WORDS, Who};
pub use scouts::finds::Find;
use jobs::{Catch, Follow, Goto, Ground, Hold, Land, Lead, Roofs, Shared};
use place::{Place, same_server, word};
use record::Record;
use serde::Serialize;
use std::collections::{BTreeMap, BTreeSet, VecDeque};
use swarm_link::{Act, Down, Order, State, Up, VERSION, Vec3};
use swarm_pilot::geo::*;
use swarm_planner::clock::{Clocks, FAR};
use swarm_planner::intercept::{How, Intercept, Settings};
use swarm_planner::{Job, JobId, Note, Planner, Rules, Stage};
use walk::{Feet, STANDING};

/// What a person's goals are `from`. Whatever else gives goals goes by a name of its own.
pub const YOU: &str = "you";
/// The answer to a goal that was made up before a person's last word. See [`Fleet::ask_since`].
pub const LATE: &str = "a person said something newer";

/// The most bots the planner can surround somebody with.
const NET_MOST: usize = 10;
/// Why the planner is told that a bot left, when it only is on another server.
const ELSEWHERE: &str = "elsewhere";
/// What a bot says when its player typed `#stop`.
const STOPPED: &str = "stopped by its player";
/// Ticks without a word until a bot counts as gone. A game that loads new land or draws one picture a second says nothing for
/// a second at a time, and a bot goes on for two seconds with its last order. A connection that breaks says so at once.
const SILENT: i64 = 60;
/// Kept for the list of what happened.
const NEWS: usize = 400;

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize)]
#[serde(rename_all = "lowercase")]
pub enum Mood { /** Nothing to do. */ Free, Busy, /** Too worn, hurt or short of rockets to fly. */ Spent, /** Said goodbye, or says nothing any more. */ Lost }

#[derive(Clone, Debug, Serialize)]
pub struct BotView {
    pub name: String,
    pub mood: Mood,
    /// In a few words.
    pub doing: String,
    pub job: Option<JobId>,
    pub groups: Vec<String>,
    pub at: Vec3,
    /// Blocks a second.
    pub speed: f64,
    pub vel: Vec3,
    pub look: Option<[f32; 2]>,
    pub hp: f32,
    pub gliding: bool,
    pub rockets: u32,
    pub wing: u32,
    /// Where its job wants it.
    pub place: Option<Vec3>,
    /// Ticks since it last said something.
    pub quiet: i64,
    /// Which server and dimension it is in. Older bots don't say.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub world: Option<Place>,
    /// How far it is with a journey: `up`, `search`, `way`, `there`, `down` or `failed`.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub trip: Option<String>,
    /// The way ahead that its pathfinder found.
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub ahead: Vec<Vec3>,
}
#[derive(Clone, Debug, Serialize)]
pub struct OtherView { pub name: String, pub at: Vec3, pub vel: Vec3, pub speed: f64, pub gliding: bool, /** Ticks since any bot saw it. */ pub unseen: i64, /** The dimension it was seen in. */ #[serde(skip_serializing_if = "Option::is_none")] pub dim: Option<String> }

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize)]
#[serde(rename_all = "lowercase")]
pub enum Going { Waiting, Going, Done, Failed, Stopped }
#[derive(Clone, Debug, Serialize)]
pub struct JobView {
    pub id: JobId,
    pub goal: Goal,
    pub says: String,
    pub going: Going,
    pub crew: Vec<String>,
    /// Everybody it was given to, also those that are off it by now.
    pub asked: Vec<String>,
    /// The places of a net that is being put up.
    pub net: Vec<Vec3>,
    /// Who asked for it.
    pub from: String,
    pub since: i64,
}
#[derive(Clone, Debug, Serialize)]
pub struct News { /** Counts up, also when the server's clock goes back. */ pub n: u64, pub t: i64, pub weight: Weight, pub text: String }
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize)]
#[serde(rename_all = "lowercase")]
pub enum Weight { Plain, Good, Bad }

/// Everything there is to know, at one moment. For the window, for `--json`, and for whoever makes goals.
#[derive(Clone, Debug, Default, Serialize)]
pub struct Snapshot {
    pub now: i64,
    /// Everybody was told to come down, and nothing starts until the release.
    pub stopped: bool,
    /// How many goals of a person were taken so far, and how often everybody was stopped. Both only go up.
    pub hand: u64,
    pub stops: u64,
    pub bots: Vec<BotView>,
    pub others: Vec<OtherView>,
    /// Jobs that go on, and the last few that are over.
    pub jobs: Vec<JobView>,
    pub groups: BTreeMap<String, Vec<String>>,
    pub news: Vec<News>,
    /// What scouts found, best first.
    pub finds: Vec<Find>,
}

struct Work { id: JobId, asked: Vec<String>, goal: Goal, from: String, shared: Shared, since: i64, net: Vec<Vec3>, /** How it ended, and when. */ over: Option<(Going, String, i64)> }
/// A bot as last heard, also after it is gone.
struct Known { hello: Up, state: Option<State>, gone: Option<String>, /** Its coming was put on the list, and its going not yet. */ said: bool,
    /// Bots take no order with a lower number than their last. So numbers go on where they were, whatever the planner counts:
    /// what is sent is the planner's number and `base`, and `top` is the highest that this bot ever had.
    base: u64, top: u64,
    /// When it last refused an order out loud.
    moaned: i64,
    /// How often it got something to do only so that it could drop it.
    primed: u8,
    /// In the air for this controller, from when it got a job until it is seen on the ground without one.
    led: bool,
    /// It came back in the air and without an order, see [`Fleet::catch`].
    stray: bool,
    place: Option<Place>, ahead: Vec<Vec3>,
    /// Busy on foot, and with what. Then it isn't the swarm planner's. See [`walk`].
    walks: Option<&'static str> }

pub struct Fleet {
    planner: Planner,
    feet: Option<Feet>,
    ground: Option<Ground>,
    known: BTreeMap<String, Known>,
    groups: BTreeMap<String, BTreeSet<String>>,
    works: Vec<Work>,
    stopped: Option<JobId>,
    lead: Lead,
    roofs: Roofs,
    /// The server that this is about: the one of the first bot that said so.
    home: Option<String>,
    /// States in a row from another server, with nobody left on this one.
    alone: u32,
    /// States in a row from another server, with nobody from this one in between.
    elsewhere: u32,
    /// In which dimension a player that isn't one of the bots was last seen.
    seen_in: BTreeMap<String, String>,
    now: Option<i64>,
    /// What each bot's own clock says, and how far the server has set it back.
    clocks: Clocks,
    out: Vec<(String, Down)>,
    news: VecDeque<News>,
    told: u64,
    record: Record,
    scouts: scout::Scouts,
    /// States in a row from another time.
    odd: u32,
    /// See [`Snapshot`].
    hand: u64,
    stops: u64,
}

impl Fleet {
    pub fn new(ground: Option<Ground>) -> Fleet {
        // A bot with 20 seconds of elytra left can't get down from 200 blocks in time. This many can.
        let rules = Rules { wing: 60, silent: SILENT, ..Rules::default() };
        Fleet { planner: Planner::new(rules), feet: None, ground, known: BTreeMap::new(), groups: BTreeMap::new(), works: vec![], stopped: None, lead: Lead::default(), roofs: Roofs::default(), home: None, alone: 0, elsewhere: 0, seen_in: BTreeMap::new(), now: None, clocks: Clocks::default(), out: vec![], news: VecDeque::new(), told: 0, record: Record::new(), scouts: scout::Scouts::default(), odd: 0, hand: 0, stops: 0 }
    }

    fn say(&mut self, weight: Weight, text: impl Into<String>) {
        let text = text.into();
        let t = self.now.unwrap_or(0);
        self.record.say(t, &text);
        self.told += 1;
        self.news.push_back(News { n: self.told, t, weight, text });
        if self.news.len() > NEWS { self.news.pop_front(); }
    }

    /// Puts something on the list that went wrong outside of the fleet.
    pub fn complain(&mut self, text: &str) { self.say(Weight::Bad, text); }

    // ---- what bots say ----------------------------------------------------------------------------

    /// One line from the bot called `from`. An error says what is wrong with the line, and changes nothing.
    pub fn hear(&mut self, line: &str) -> Result<(), String> { self.heard(Up::read(line)?) }
    fn heard(&mut self, mut msg: Up) -> Result<(), String> {
        let bot = match &msg {
            Up::Hello { bot, .. } | Up::Touch { bot, .. } | Up::Cannot { bot, .. } | Up::Bye { bot, .. } => bot.clone(),
            Up::State(s) => s.bot.clone(),
            Up::Saw(s) => s.bot.clone(),
            Up::Where { bot, server, dim, roof, .. } => { let (bot, place) = (bot.clone(), Place { server: server.clone(), dim: dim.clone(), roof: *roof }); return self.arrived(&bot, place); }
            Up::Route { bot, at, .. } => { if let Some(k) = self.known.get_mut(bot) { k.ahead = at.clone(); } return Ok(()); }
            Up::Work(r) => r.bot.clone(),
            Up::Chest { bot, .. } | Up::Seen { bot, .. } => bot.clone(),
            Up::Spied(s) => s.bot.clone(),
            Up::Met(m) => m.bot.clone(),
            Up::Unknown => return Ok(()),
        };
        // Its clock, its places and whom it sees mean nothing here.
        if self.known.get(&bot).is_some_and(|k| k.place.as_ref().is_some_and(|p| !self.is_here(p))) && !matches!(msg, Up::Hello { .. } | Up::Bye { .. }) {
            if let (Up::State(s), Some(k)) = (msg, self.known.get_mut(&bot)) {
                k.state = Some(s);
                // When everybody else has been gone for a while, this is about the server that is left.
                let place = k.place.clone().unwrap_or_default();
                let alone = !self.known.values().any(|k| k.gone.is_none() && k.place.as_ref().is_some_and(|p| self.is_here(p)));
                self.alone = if alone { self.alone + 1 } else { 0 };
                // While only bots from elsewhere talk, one of them keeps the time here, so that the silence of the others is noticed.
                self.elsewhere += 1;
                if self.elsewhere > 10 && self.known.iter().find(|(_, k)| k.gone.as_ref().is_some_and(|w| w.starts_with("on another server"))).is_some_and(|(n, _)| *n == bot) { self.idle(); self.idle(); }
                if self.alone > 100 { (self.home, self.alone) = (Some(place.server.clone()), 0); self.scouted_here(&place.server); return self.arrived(&bot, place); }
            }
            return Ok(());
        }
        if let Some(k) = self.known.get_mut(&bot) { match &mut msg {
            Up::State(s) => {
                // An order from before this controller was there.
                if s.order > k.top && s.order < 1 << 53 { k.base += s.order - k.top; k.top = s.order; }
                // Nought means that it never had one, and stays that.
                if s.order > 0 { s.order = s.order.saturating_sub(k.base).max(1); }
            }
            Up::Cannot { n, .. } => { if *n <= k.base { return Ok(()); } *n -= k.base; }
            Up::Work(r) => r.n = r.n.saturating_sub(k.base),
            _ => {}
        } }
        if self.scouted_heard(&msg) { return Ok(()); }
        // From here on all is by the time here, whatever the server does to the bot's clock.
        match &msg {
            Up::Hello { .. } => self.clocks.join(&bot),
            Up::State(s) => self.clocks.state(&bot, s.t, self.now.unwrap_or(s.t)),
            _ => {}
        }
        self.clocks.heard(&mut msg, self.now.unwrap_or(0));
        if let Up::Work(r) = &mut msg { r.t += self.clocks.back(&bot); }
        // A clock that was put forward says so with what it saw first. The state that follows is what counts.
        if let (Up::Saw(s), Some(now)) = (&msg, self.now) && s.t > now + 20 && s.t - now <= FAR { return Ok(()); }
        // A state isn't checked yet, so that comes below.
        if !matches!(msg, Up::State(_)) && self.overhear(&bot, &msg) { return Ok(()); }
        let mut to = None;
        match &msg {
            Up::Hello { v, .. } => {
                if *v > VERSION { return Err(format!("{bot} speaks version {v} of the link, and this only {VERSION}")); }
                if bot.is_empty() || bot.contains([',', ' ']) || Who::one(&bot).is_all() { return Err(format!("\"{bot}\" can't be a bot's name")); }
                let (base, top, walks) = self.known.get(&bot).map_or((0, 0, None), |k| (k.base, k.top, k.walks));
                let led = self.known.get(&bot).is_some_and(|k| k.led && k.gone.as_deref() != Some(STOPPED));
                // Until it says so again, which it does right after this.
                let place = self.known.get_mut(&bot).and_then(|k| k.place.take());
                self.known.insert(bot.clone(), Known { hello: msg.clone(), state: None, gone: None, said: false, base, top, moaned: i64::MIN, primed: 0, led, stray: false, place, ahead: vec![], walks });
                if self.now.is_none() { return Ok(()); }
            }
            Up::State(s) => {
                self.elsewhere = 0;
                let was = self.clocks.back(&bot);
                let now = self.clock(s)?;
                // The planner started over by this bot's clock.
                let s = &State { t: s.t - was + self.clocks.back(&bot), ..s.clone() };
                msg = Up::State(s.clone());
                let Some(k) = self.known.get_mut(&bot) else { return Err(format!("{bot} has not said hello")) };
                k.gone = None;
                let before = k.state.replace(s.clone());
                if let Some(b) = &before { if s.hp < b.hp - 0.01 { let (lost, left) = (b.hp - s.hp, s.hp); self.say(Weight::Bad, if left <= 0. { format!("{bot} died") } else { format!("{bot} lost {} health, {left:.0} left", if lost < 1. { format!("{lost:.1}") } else { format!("{lost:.0}") }) }); } }
                self.record.state(before.as_ref(), s);
                self.overhear(&bot, &msg);
                if now > s.t { self.planner.hear(msg, now)?; return Ok(()); }
                to = Some(s.t);
            }
            Up::Touch { other, .. } => { let text = format!("{bot} touched {other}"); self.say(Weight::Good, text); }
            // Without a single state nobody knows what time it is, so nobody knows how old this is.
            Up::Bye { .. } if self.now.is_none() => { self.known.remove(&bot); return Ok(()); }
            Up::Saw(_) | Up::Cannot { .. } if self.now.is_none() => return Ok(()),
            Up::Saw(s) => {
                let dim = self.known.get(&bot).and_then(|k| k.place.as_ref()).map(|p| p.dim.clone());
                let other = s.other.clone();
                if let Some(dim) = dim.filter(|_| !self.known.contains_key(&other)) && self.seen_in.insert(other.clone(), dim.clone()).is_some_and(|old| old != dim) { self.gone_from(&other); }
            }
            _ => {}
        }
        let now = to.or(self.now);
        let again = if let Up::Cannot { n, why, .. } = &msg { self.known.get(&bot).filter(|k| k.state.as_ref().is_some_and(|s| *n >= s.order)).map(|k| (k.hello.clone(), why.clone())) } else { None };
        let now = now.unwrap_or(0);
        let gone = matches!(msg, Up::Bye { .. });
        self.planner.hear(msg, now)?;
        if let Some((hello, why)) = again {
            // The planner strikes it off, but it is still there and still talks. It is taken back, without its job.
            self.leave(&bot);
            self.planner.hear(hello, now)?;
            // Not each time. While everybody is stopped it is told again and again.
            if self.moans(&bot, now) { self.say(Weight::Bad, format!("{bot} can't do its job: {why}")); }
        }
        if gone { self.clocks.leave(&bot); }
        if let Some(t) = to { self.advance(t); }
        Ok(())
    }

    fn moans(&mut self, bot: &str, now: i64) -> bool { self.known.get_mut(bot).is_some_and(|k| { let new = now.saturating_sub(k.moaned) > 200 || now < k.moaned; if new { k.moaned = now; } new }) }

    // ---- who is where -----------------------------------------------------------------------------

    fn is_here(&self, p: &Place) -> bool { self.home.as_ref().is_none_or(|s| same_server(s, &p.server)) }

    /// A bot says where it is, first of all and when that changes.
    fn arrived(&mut self, bot: &str, place: Place) -> Result<(), String> {
        let now = self.now.unwrap_or(0);
        if self.home.is_none() && !place.server.is_empty() { self.home = Some(place.server.clone()); self.scouted_here(&place.server); }
        let here = self.is_here(&place);
        let Some(k) = self.known.get_mut(bot) else { return Err(format!("{bot} has not said hello")) };
        let old = k.place.replace(place.clone());
        k.ahead.clear();
        { let mut r = self.roofs.lock().unwrap_or_else(std::sync::PoisonError::into_inner); if place.roof { r.insert(bot.into()); } else { r.remove(bot); } }
        if !here {
            let why = format!("on another server, {}", place.server);
            k.gone = Some(why.clone());
            k.said = true;
            self.clocks.leave(bot);
            self.leave(bot);
            self.gone_from(bot);
            // Quietly out of the planner. What there is to say comes from here.
            let at = self.home.clone().unwrap_or_default();
            let _ = self.planner.hear(Up::Bye { bot: bot.into(), t: now, why: ELSEWHERE.into() }, now);
            self.say(Weight::Bad, format!("{bot} is {why}. The others are on {at}, and one controller works on one server"));
            return Ok(());
        }
        let back = k.gone.as_ref().is_some_and(|w| w.starts_with("on another server"));
        if back {
            k.gone = None;
            k.said = false;
            let hello = k.hello.clone();
            self.clocks.join(bot);
            if self.now.is_some() { self.planner.hear(hello, now)?; }
        }
        if let Some(old) = old && old.dim != place.dim && !back {
            // It drops its order by itself: the numbers in it mean another place there.
            self.leave(bot);
            self.gone_from(bot);
            self.say(Weight::Plain, format!("{bot} is in {} now", word(&place.dim)));
        }
        Ok(())
    }
    /// Whoever follows or chases somebody that went to another dimension would fly to a place where nobody is.
    fn gone_from(&mut self, whom: &str) {
        let ids: Vec<JobId> = self.works.iter().filter(|w| w.over.is_none() && matches!(&w.goal, Goal::Follow { whom: w, .. } | Goal::Intercept { whom: w, .. } if w == whom)).map(|w| w.id).collect();
        for id in ids { let _ = self.take(Goal::End { job: id }, "controller"); self.say(Weight::Bad, format!("Job {id} is over: {whom} went somewhere else")); }
    }
    fn dim(&self, name: &str) -> Option<&str> { self.known.get(name).and_then(|k| k.place.as_ref()).map(|p| p.dim.as_str()).or_else(|| self.seen_in.get(name).map(String::as_str)) }
    /// The place of a crew that has to be in one. Bots that don't say where they are may be anywhere.
    fn together(&self, crew: &[String]) -> Result<Option<Place>, String> {
        let mut found: Option<(&String, &Place)> = None;
        for b in crew {
            let Some(p) = self.known.get(b).and_then(|k| k.place.as_ref()) else { continue };
            match found { None => found = Some((b, p)), Some((a, q)) if q.dim != p.dim => return Err(format!("{a} is in {} and {b} in {}. Say who of them should go", word(&q.dim), word(&p.dim))), _ => {} }
        }
        Ok(found.map(|(_, p)| p.clone()))
    }
    /// Those of the crew that are where `whom` is, and who isn't. Error when that leaves nobody, or when they can't fly freely there.
    fn beside(&self, crew: Vec<String>, whom: &str, what: &str) -> Result<(Vec<String>, String), String> {
        let there = self.dim(whom).map(str::to_string);
        let (near, far): (Vec<String>, Vec<String>) = crew.into_iter().partition(|b| there.is_none() || self.dim(b).is_none_or(|d| Some(d) == there.as_deref()));
        if near.is_empty() { return Err(format!("{whom} is in {}, and none of them is", word(there.as_deref().unwrap_or("")))); }
        self.open_sky(&near, what)?;
        let note = if far.is_empty() { String::new() } else { format!(" Not {}: {whom} is in {}.", far.join(", "), word(there.as_deref().unwrap_or(""))) };
        Ok((near, note))
    }
    fn open_sky(&self, crew: &[String], what: &str) -> Result<(), String> {
        match crew.iter().find_map(|b| self.known.get(b)?.place.as_ref().filter(|p| p.roof).map(|p| (b, p))) { Some((b, p)) => Err(format!("{b} is in {}, and bots can't {what} under a roof. goto, land and stop work there", word(&p.dim))), None => Ok(()) }
    }

    /// The clock follows whoever is furthest. Says what time it is, or why this state can't be right.
    fn clock(&mut self, s: &State) -> Result<i64, String> {
        match self.now {
            Some(now) if s.t.abs_diff(now) <= 200 => { self.odd = 0; Ok(now) }
            // Nobody contradicts it: it is the only one, or everybody has been talking of another time for a while. They are on
            // another server, or the same one started again, or were away for long.
            Some(_) if { self.odd += 1; self.odd > 40 || !self.planner.bots.keys().any(|b| *b != s.bot) } => { let t = s.t - self.clocks.back(&s.bot) - 1; self.again(t); self.now = Some(t); Ok(t) }
            Some(now) => Err(format!("{} says it is tick {}, and the others {now}. Is it on another server?", s.bot, s.t)),
            None => {
                self.now = Some(s.t - 1);
                // Who came before anybody said what time it is, comes now.
                for h in self.known.values().map(|k| k.hello.clone()).collect::<Vec<_>>() { self.planner.hear(h, s.t - 1)?; }
                Ok(s.t - 1)
            }
        }
    }
    /// Starts the planner over with the same bots, for a clock that jumped. No job survives that.
    fn again(&mut self, start: i64) {
        self.odd = 0;
        self.restart_on_foot(start);
        self.clocks.restart();
        let rules = self.planner.rules.clone();
        // Also those that only were silent. They are not going to say hello again.
        let hellos: Vec<Up> = self.known.values().filter(|k| k.gone.as_ref().is_none_or(|w| w == "silent")).map(|k| k.hello.clone()).collect();
        for k in self.known.values_mut() { k.base = k.top; }
        self.planner = Planner::new(rules);
        for h in hellos { let _ = self.planner.hear(h, start); }
        if self.works.iter().any(|w| w.over.is_none() && Some(w.id) != self.stopped) { self.say(Weight::Bad, "the server's clock jumped, so no job goes on"); }
        // The new planner counts jobs from one again.
        self.works.clear();
        if self.stopped.take().is_some() { self.stop(); }
        self.record.restart();
    }

    /// Plans every tick up to `to`, each once.
    fn advance(&mut self, to: i64) {
        let from = self.now.unwrap_or(to - 1);
        // One bot's clock was put forward, and nobody had the time to say anything in between. That is no silence.
        let leap = to - from - 10;
        if leap > 0 { for b in self.planner.bots.values_mut() { b.heard += leap; } }
        for t in from + 1..=to { self.now = Some(t); self.step(t); }
    }
    /// To be called about 20 times a second while nobody says anything, so that silence is noticed. It stops by itself.
    pub fn idle(&mut self) {
        let Some(now) = self.now else { return };
        let heard = self.known.values().filter(|k| k.gone.is_none()).filter_map(|k| k.state.as_ref()).map(|s| s.t).max();
        if heard.is_some_and(|h| now - h < self.planner.rules.silent + 5) { self.advance(now + 1); }
    }

    fn step(&mut self, t: i64) {
        if t % 20 == 0 { self.planner.rest(); }
        self.step_on_foot(t);
        *self.lead.lock().unwrap_or_else(std::sync::PoisonError::into_inner) = self.planner.bots.iter().filter_map(|(id, b)| Some((id.clone(), b.fix()?))).collect();
        let (orders, notes) = self.planner.tick(t);
        for mut d in orders {
            if let Down::Order(o) = &mut d && let Some(k) = self.known.get_mut(&o.bot) { if k.walks.is_some() { continue; } o.n += k.base; k.top = o.n; }
            let whom = match &d { Down::Order(o) => o.bot.clone(), Down::Welcome { bot, .. } => bot.clone(), _ => continue };
            self.send(whom, d);
        }
        for n in notes { self.note(n, t); }
        if t % 10 == 0 { self.catch(t); }
        self.finish(t);
        self.scouted_step(t);
        for (name, track) in &self.planner.others { if track.age(t) == 0 || t % 2 == 0 && track.age(t) <= 4 { if let Some(f) = track.fix() { self.record.other(name, f.t, f.at, track.gliding); } } }
    }

    /// The planner gives no order at all to a bot that is hurt or worn out when it comes. If it is in the air it has to land.
    /// So has one that flew for this controller before: its game crashed or the server was started again, it is still gliding
    /// when it comes back, and it would sink into whatever is ahead. One that wasn't
    /// flying for it, or was stopped, may be flown by its player.
    fn catch(&mut self, t: i64) {
        let rules = &self.planner.rules;
        let (mut safe, mut back) = (vec![], vec![]);
        for (id, b) in &self.planner.bots {
            let Some(k) = self.known.get_mut(id) else { continue };
            let Some(s) = b.state.as_ref() else { continue };
            if b.job.is_some() { k.led = true; } else if !s.gliding { k.led = false; }
            if !s.gliding || s.hp <= 0. || b.job.is_some() { k.stray = false; continue; }
            if s.order == 0 && k.led && !std::mem::replace(&mut k.stray, true) { back.push(id.clone()); }
            if !k.stray && b.tired(rules).is_none() { continue; }
            // Baritone ignores `land` while it has no order at all, so the first is another one.
            let act = if s.order == 0 && k.primed < 3 { k.primed += 1; jobs::to_drop(s.p, t, jobs::travels(b) && k.place.as_ref().is_some_and(|p| p.roof)) } else { Act::Land };
            k.base += 1;
            k.top += 1;
            let o = Order { bot: id.clone(), n: k.top, t, until: t + rules.good_for, job: "safety".into(), act };
            safe.push(o);
        }
        for o in safe { self.send(o.bot.clone(), Down::Order(o)); }
        for id in back { self.say(Weight::Bad, format!("{id} is back in the air without a job, so it lands")); }
    }

    /// The one way out. An order goes by the bot's own clock, and all here by one that no server sets back.
    pub(crate) fn send(&mut self, whom: String, mut d: Down) {
        if let Down::Order(o) = &mut d { self.clocks.told(o); }
        self.out.push((whom, d));
    }

    fn note(&mut self, n: Note, t: i64) {
        self.record.note(&n, t);
        match n {
            // `hear` says that in its own words.
            Note::Lost { why, .. } if why.starts_with("could not do") || why == ELSEWHERE => {}
            Note::Joined { bot, .. } => {
                if let Some(id) = self.stopped && let Some(w) = self.works.iter().find(|w| w.id == id) { w.shared.lock().crew.insert(bot.clone()); }
                if self.known.get_mut(&bot).is_some_and(|k| !std::mem::replace(&mut k.said, true)) { self.say(Weight::Plain, format!("{bot} is here")); }
            }
            Note::Lost { bot, why } => {
                // Worn out or hurt: it is told to land and stays on the list. Anything else and it is gone.
                if self.planner.bots.contains_key(&bot) { self.leave(&bot); self.say(Weight::Bad, format!("{bot} has to land: {why}")); }
                else {
                    // A bot that only fell silent keeps its job, and goes on with it when it speaks again.
                    // Work on foot is long, so there it may come back too.
                    if why != "silent" && !self.walks(&bot) { self.leave(&bot); }
                    if let Some(k) = self.known.get_mut(&bot) { k.gone = Some(why.clone()); k.said = false; }
                    self.say(Weight::Bad, format!("{bot} is gone: {why}"));
                }
            }
            Note::Net { job, at } => { if let Some(w) = self.works.iter_mut().find(|w| w.id == job) { w.net = at; } }
            _ => {}
        }
    }

    /// Writes down how jobs ended.
    fn finish(&mut self, t: i64) {
        let mut said = vec![];
        // A landing is over when everybody was seen on the ground. A bot that is only silent may still be in the air.
        for w in self.works.iter().filter(|w| w.over.is_none() && matches!(w.goal, Goal::Land { .. })) {
            let known = &self.known;
            let mut s = w.shared.lock();
            if s.over.is_none() && s.crew.iter().all(|b| known.get(b).is_none_or(|k| k.state.as_ref().is_some_and(|s| !s.gliding || s.hp <= 0.))) { s.over = Some(Stage::Done("down".into())); drop(s); self.planner.stop(w.id, "down"); }
        }
        for w in self.works.iter_mut().filter(|w| w.over.is_none()) {
            let stage = w.shared.lock().over.clone().or_else(|| self.planner.stage(w.id).cloned());
            let end = match stage { Some(Stage::Done(s)) => (Going::Done, s), Some(Stage::Off(s)) => (Going::Failed, s), _ => continue };
            if !matches!(w.goal, Goal::Land { .. }) { said.push((if end.0 == Going::Done { Weight::Good } else { Weight::Bad }, format!("Job {}: {}", w.id, end.1))); }
            w.over = Some((end.0, end.1, t));
            w.net.clear();
        }
        for (k, s) in said { self.say(k, s); }
        let ended: Vec<(JobId, Going)> = self.works.iter().filter(|w| matches!(w.goal, Goal::Scout { .. })).filter_map(|w| Some((w.id, w.over.as_ref()?.0))).collect();
        for (id, how) in ended { self.scouted_over(id, how); }
        // Finished jobs stay on the list for a while. One that still has bots has to stay: they circle in it, also when they
        // are silent just now, and nobody could take them off a job that is forgotten.
        let over = self.works.iter().filter(|w| w.over.is_some()).count();
        let mut drop = over.saturating_sub(12);
        self.works.retain(|w| { let go = drop > 0 && w.over.is_some() && w.shared.lock().crew.is_empty(); if go { drop -= 1; } !go });
    }

    /// Takes a bot off whatever it is on. A job that nobody is left for ends.
    fn leave(&mut self, bot: &str) {
        self.off_foot(bot);
        if let Some(b) = self.planner.bots.get_mut(bot) { b.job = None; }
        let now = self.now.unwrap_or(0);
        for w in &mut self.works {
            if Some(w.id) == self.stopped { continue; }
            let mut s = w.shared.lock();
            s.places.remove(bot);
            if s.crew.remove(bot) && s.crew.is_empty() { drop(s); self.planner.stop(w.id, "nobody is left on it"); w.over.get_or_insert((Going::Stopped, "its bots do something else now".into(), now)); }
        }
    }

    // ---- what people want -------------------------------------------------------------------------

    /// The one way in for goals. `from` says who wants it, for the list. The answer is one line in plain words; an error
    /// says why nothing happened.
    pub fn ask(&mut self, goal: Goal, from: &str) -> Result<String, String> {
        let done = self.take(goal.clone(), from);
        if goal == Goal::Stop { self.stops += 1; }
        if goal == Goal::Stop || from == YOU && done.is_ok() { self.hand += 1; }
        match &done {
            Ok(_) => self.say(Weight::Plain, format!("{from}: {goal}")),
            Err(e) => self.say(Weight::Bad, format!("{from}: {goal}. Not done: {e}")),
        }
        // Orders go out now and not with the next tick. A stop above all.
        if let Some(t) = self.now { self.step(t); }
        done
    }

    /// The same for whoever isn't a person and needs time to think. The goal is only taken when no person has said anything
    /// since the [`Snapshot`] with this `hand`. So nothing that was made up before a stop comes after it, not even when they
    /// were released in between.
    pub fn ask_since(&mut self, goal: Goal, from: &str, hand: u64) -> Result<String, String> { if self.hand == hand { self.ask(goal, from) } else { Err(LATE.into()) } }

    fn take(&mut self, goal: Goal, from: &str) -> Result<String, String> {
        if self.stopped.is_some() && !matches!(goal, Goal::Stop | Goal::Release | Goal::Group { .. } | Goal::Land { .. } | Goal::Chest { .. }) { return Err("everybody is stopped. Say release first".into()); }
        match &goal {
            Goal::Stop => { self.stop(); Ok("Everybody comes down. Nothing starts until you release them.".into()) }
            Goal::Release if from != YOU => Err("only a person can release them".into()),
            Goal::Release => {
                let id = self.stopped.take().ok_or("nothing is stopped")?;
                self.planner.stop(id, "released");
                self.release_on_foot();
                self.close(id, Going::Done, "released");
                if let Some(w) = self.works.iter().find(|w| w.id == id) { w.shared.lock().crew.clear(); }
                for b in self.planner.bots.values_mut() { b.job = None; }
                Ok("Released. They wait for a job.".into())
            }
            Goal::Group { name, who } => self.group(name, who),
            Goal::End { job } if self.on_foot(*job) => Ok(self.end_on_foot(*job)),
            Goal::Build { .. } | Goal::Farm { .. } | Goal::Fish { .. } => self.work(goal, from),
            Goal::Chest { x, y, z } => self.chest([*x, *y, *z]),
            Goal::End { job } => {
                let crew: Vec<String> = self.works.iter().find(|w| w.id == *job && w.over.is_none() && Some(w.id) != self.stopped).ok_or_else(|| format!("there is no job {job} going on"))?.shared.lock().crew.iter().cloned().collect();
                self.close(*job, Going::Stopped, "ended");
                self.planner.stop(*job, "ended");
                if self.open_sky(&crew, "").is_err() {
                    let s = Shared::new(self.free(crew.clone()));
                    self.start(Goal::Land { who: Who(crew) }, from, s.clone(), Land::new(s, false, self.roofs.clone()));
                    return Ok(format!("Job {job} ended. Its bots land."));
                }
                if !crew.is_empty() {
                    let crew = self.free(crew);
                    let s = Shared::new(crew.clone());
                    self.start(Goal::Hold { who: Who(crew) }, from, s.clone(), Hold::new(s, self.ground.clone()));
                }
                Ok(format!("Job {job} ended. Its bots circle."))
            }
            Goal::Land { who } => {
                if self.stopped.is_some() { return Ok("They are coming down already.".into()); }
                let crew = self.resolve(who, true)?;
                let n = crew.len();
                let s = Shared::new(self.free(crew));
                self.start(goal, from, s.clone(), Land::new(s, false, self.roofs.clone()));
                Ok(format!("{} down.", count(n, "comes", "come")))
            }
            Goal::Hold { who } => {
                let mut crew = self.resolve(who, false)?;
                // Nobody can circle on foot, so they go on with their work.
                crew.retain(|b| !self.walks(b));
                let n = crew.iter().filter(|b| self.planner.bots.get(*b).and_then(|b| b.state.as_ref()).is_some_and(|s| s.gliding)).count();
                if n == 0 { return Err("none of them is in the air".into()); }
                self.open_sky(&crew, "circle")?;
                let s = Shared::new(self.free(crew));
                self.start(goal, from, s.clone(), Hold::new(s, self.ground.clone()));
                Ok(format!("{} where they are.", count(n, "circles", "circle")))
            }
            Goal::Scout { who, to, again } => self.scout(who, to, *again, from),
            Goal::Goto { who, x, z, y } => {
                if x.abs() > 3e7 || z.abs() > 3e7 { return Err("that is outside the world".into()); }
                if let Some(y) = y && !(-64. ..=2000.).contains(y) { return Err(format!("{y} is no height to fly at")); }
                let crew = self.resolve(who, false)?;
                let place = self.together(&crew)?;
                let roof = place.as_ref().is_some_and(|p| p.roof);
                if roof && let Some(b) = crew.iter().find(|b| !self.planner.bots.get(*b).is_some_and(jobs::travels)) { return Err(format!("{b}'s Baritone is too old to find a way through {}", place.map_or(String::new(), |p| word(&p.dim)))); }
                let n = crew.len();
                let s = Shared::new(self.free(crew));
                let text = format!("{} to {:.0} {:.0}{}.", count(n, "flies", "fly"), x, z, match (roof, n) { (false, _) => "", (_, 1) => " and lands there", _ => " and land there" });
                let job = Goto::new(s.clone(), *x, *z, *y, self.ground.clone(), place);
                self.start(goal, from, s, job);
                Ok(text)
            }
            Goal::Follow { who, whom, shape } => {
                let whom = self.somebody(whom)?;
                let mut crew = self.resolve(who, false)?;
                crew.retain(|b| *b != whom);
                if crew.is_empty() { return Err(format!("{whom} can't follow itself")); }
                if let Some(l) = self.circle(&whom, &crew) { return Err(format!("{l} follows one of them already, so they would go round for ever")); }
                let (crew, note) = self.beside(crew, &whom, "follow anybody")?;
                let n = crew.len();
                let s = Shared::new(self.free(crew));
                let job = Follow::new(s.clone(), &whom, *shape, self.ground.clone(), self.lead.clone());
                let text = format!("{} {whom}.{note}", count(n, "follows", "follow"));
                self.start(Goal::Follow { who: who.clone(), whom, shape: *shape }, from, s, job);
                Ok(text)
            }
            Goal::Intercept { who, whom } => {
                let whom = self.somebody(whom)?;
                if self.known.contains_key(&whom) { return Err(format!("{whom} is one of yours")); }
                let (mut crew, mut note) = self.beside(self.resolve(who, false)?, &whom, "surround anybody")?;
                if crew.len() > NET_MOST {
                    // The nearest ones. The others go on with what they were doing.
                    if let Some(f) = self.planner.others.get(&whom).and_then(|t| t.fix()) { let far = |b: &String| self.planner.bots.get(b).and_then(|b| b.fix()).map_or(f64::MAX, |b| len(sub(b.at, f.at))); crew.sort_by(|a, b| far(a).total_cmp(&far(b))); }
                    note = format!("{note} {NET_MOST} is the most that fit in a net, so the other {} aren't on it.", crew.len() - NET_MOST);
                    crew.truncate(NET_MOST);
                }
                let n = crew.len();
                // Fewer than three leave a way out on some side, whatever they do.
                let how = if n >= 3 { How::Net } else { note = format!("{note} {} can't surround anybody, so this only works on somebody slower.", if n == 1 { "One" } else { "Two" }); How::Rush };
                let s = Shared::new(self.free(crew));
                let floor = self.ground.as_ref().and_then(|g| { let f = self.planner.others.get(&whom)?.fix()?; Some(g(f.at[0], f.at[2]) + 10.) }).unwrap_or(64.);
                let job = Catch::new(s.clone(), Intercept::new(Settings { min: n.min(3), max: n, floor, roof: floor + 256., how, ..Settings::new(&whom) }), self.ground.clone());
                self.start(Goal::Intercept { who: who.clone(), whom: whom.clone() }, from, s, job);
                Ok(format!("{} {whom}.{note}", count(n, "goes for", "go for")))
            }
        }
    }

    fn stop(&mut self) {
        if self.stopped.is_some() { return; }
        let open: Vec<JobId> = self.works.iter().filter(|w| w.over.is_none()).map(|w| w.id).collect();
        for id in open { self.close(id, Going::Stopped, "everybody was stopped"); }
        for w in &self.works { self.planner.stop(w.id, "everybody was stopped"); w.shared.lock().crew.clear(); }
        for b in self.planner.bots.values_mut() { b.job = None; }
        self.stop_on_foot();
        let s = Shared::new(self.planner.bots.keys().cloned());
        self.stopped = Some(self.start(Goal::Stop, "you", s.clone(), Land::new(s, true, self.roofs.clone())));
    }
    fn close(&mut self, id: JobId, how: Going, why: &str) {
        let now = self.now.unwrap_or(0);
        if let Some(w) = self.works.iter_mut().find(|w| w.id == id) { w.over.get_or_insert((how, why.into(), now)); w.net.clear(); }
    }
    fn start(&mut self, goal: Goal, from: &str, shared: Shared, job: impl Job + 'static) -> JobId {
        let id = self.planner.add(job);
        let asked = shared.lock().crew.iter().cloned().collect();
        self.works.push(Work { id, asked, goal, from: from.into(), shared, since: self.now.unwrap_or(0), net: vec![], over: None });
        id
    }
    /// Takes bots off their jobs, for a new one.
    fn free(&mut self, crew: Vec<String>) -> Vec<String> { for b in &crew { self.leave(b); } crew }

    /// The bots that `who` means and that can do something. `worn`: also those that can only land.
    fn resolve(&self, who: &Who, worn: bool) -> Result<Vec<String>, String> {
        let rules = &self.planner.rules;
        let fit = |b: &str| self.planner.bots.get(b).is_some_and(|b| b.state.is_some() && (worn || !b.spent && b.tired(rules).is_none()));
        if self.planner.bots.is_empty() { return Err("no bot is here".into()); }
        let mut names: Vec<String> = vec![];
        let mut add = |n: &String| if !names.contains(n) { names.push(n.clone()) };
        let whole = who.is_all();
        if whole { self.planner.bots.keys().for_each(&mut add); }
        for n in who.0.iter().filter(|_| !whole) {
            let same = |k: &&String| k.eq_ignore_ascii_case(n);
            // A bot first: one may come later that is called like a group.
            if let Some(b) = self.known.keys().find(same) { add(b); }
            else if let Some(g) = self.groups.keys().find(same) { self.groups[g].iter().for_each(&mut add); }
            else { return Err(format!("there is no bot or group {n}")); }
        }
        if names.is_empty() { return Err("say which bots".into()); }
        let (can, not): (Vec<String>, Vec<String>) = names.into_iter().partition(|n| fit(n));
        if can.is_empty() {
            let why = |n: &String| match self.planner.bots.get(n) { None => match self.known.get(n).and_then(|k| k.gone.as_ref()).filter(|w| w.starts_with("on another server")) { Some(w) => format!("{n} is {w}"), None => format!("{n} is gone") }, Some(b) => format!("{n} can't fly: {}", b.tired(rules).unwrap_or("nothing heard yet")) };
            return Err(not.iter().take(3).map(why).collect::<Vec<_>>().join(", "));
        }
        Ok(can)
    }
    /// Another player or a bot, by name.
    fn somebody(&self, name: &str) -> Result<String, String> {
        let same = |k: &&String| k.eq_ignore_ascii_case(name);
        self.known.iter().filter(|(_, k)| k.state.is_some()).map(|(n, _)| n).find(same).or_else(|| self.planner.others.keys().find(same)).cloned().ok_or_else(|| format!("nobody has seen {name}"))
    }
    /// Whether `whom` in the end follows one of `crew`, and who does.
    fn circle(&self, whom: &str, crew: &[String]) -> Option<String> {
        let mut at = whom.to_string();
        for _ in 0..self.known.len() + 1 {
            let next = self.works.iter().filter(|w| w.over.is_none() && w.shared.lock().crew.contains(&at)).find_map(|w| match &w.goal { Goal::Follow { whom, .. } => Some(whom.clone()), _ => None })?;
            if crew.contains(&next) { return Some(at); }
            at = next;
        }
        None
    }
    fn group(&mut self, name: &str, who: &Who) -> Result<String, String> {
        if name.is_empty() || name.len() > 16 || name.contains([',', ' ']) || Who::one(name).is_all() || name.eq_ignore_ascii_case("none") { return Err(format!("\"{name}\" can't be a group's name")); }
        if self.known.keys().any(|b| b.eq_ignore_ascii_case(name)) { return Err(format!("{name} is a bot")); }
        let old = self.groups.keys().find(|g| g.eq_ignore_ascii_case(name)).cloned();
        if who.0.is_empty() { return old.and_then(|g| self.groups.remove(&g)).map(|_| format!("Group {name} is gone.")).ok_or_else(|| format!("there is no group {name}")); }
        let crew: BTreeSet<String> = self.resolve(who, true)?.into_iter().collect();
        let text = format!("{} is {}.", name, crew.iter().cloned().collect::<Vec<_>>().join(", "));
        if let Some(g) = old { self.groups.remove(&g); }
        self.groups.insert(name.into(), crew);
        Ok(text)
    }

    // ---- what comes out ---------------------------------------------------------------------------

    /// Lines to send: to whom, and what.
    pub fn lines(&mut self) -> Vec<(String, String)> { std::mem::take(&mut self.out).into_iter().map(|(to, d)| (to, d.line())).collect() }
    /// What happened since the last call, in the viewer's format. The first lines come with the first call.
    pub fn recording(&mut self) -> Vec<String> { self.record.take() }
    pub fn now(&self) -> Option<i64> { self.now }
    pub fn stopped(&self) -> bool { self.stopped.is_some() }

    pub fn snapshot(&self) -> Snapshot {
        let now = self.now.unwrap_or(0);
        let rules = &self.planner.rules;
        let bots = self.known.iter().filter_map(|(name, k)| {
            let s = k.state.as_ref()?;
            let work = self.works.iter().rev().find(|w| w.shared.lock().crew.contains(name));
            let live = self.planner.bots.get(name);
            let (mood, doing) = if let Some(why) = &k.gone { (Mood::Lost, if why == "silent" { "says nothing".into() } else { why.clone() }) }
                else if s.hp <= 0. { (Mood::Spent, "dead".into()) }
                else if let Some(doing) = k.walks { (if doing == STANDING { Mood::Free } else { Mood::Busy }, if self.stopped.is_some() { "stopped" } else { doing }.into()) }
                else if let Some(why) = live.and_then(|b| b.tired(rules)) { (Mood::Spent, if s.gliding { format!("landing: {why}") } else { why.into() }) }
                else if self.stopped.is_some() { (Mood::Free, if s.gliding { "coming down".into() } else { "stopped".into() }) }
                else if let Some(w) = work {
                    let text = match (&w.goal, &w.over) {
                        (_, Some((g, ..))) if matches!(w.goal, Goal::Intercept { .. }) => format!("circling, {}", if *g == Going::Done { "job done" } else { "job over" }),
                        (Goal::Goto { x, z, .. }, _) if s.trip.as_deref().is_some_and(|t| t != "there") => {
                            let left = w.shared.lock().places.get(name).map_or(0., |p| (p[0] - s.p[0]).hypot(p[2] - s.p[2]));
                            match s.trip.as_deref() { Some("up") => "taking off".into(), Some("search") => "looking for a way".into(), Some("down") if s.gliding => "coming down".into(), Some("down") => "there, on the ground".into(), Some("failed") => "found no way".into(), _ => format!("to {x:.0} {z:.0}, {left:.0} blocks left") }
                        }
                        (Goal::Goto { x, z, .. }, _) => if w.shared.lock().places.get(name).is_some_and(|p| (p[0] - s.p[0]).hypot(p[2] - s.p[2]) < 45.) { if s.gliding { "circling" } else { "there, on the ground" }.into() } else { format!("to {x:.0} {z:.0}") },
                        (Goal::Follow { whom, .. }, _) => format!("with {whom}"),
                        (Goal::Intercept { whom, .. }, _) => match self.planner.stage(w.id) { Some(Stage::Going(g)) if g == "closing in" => format!("going for {whom}"), Some(Stage::Going(_)) => format!("round {whom}"), _ => format!("waits for {whom}") },
                        (Goal::Scout { .. }, _) => self.scouts.reports.get(&w.id).and_then(|r| r.lock().ok()?.phases.get(name).copied()).unwrap_or("about to scout").into(),
                        (Goal::Hold { .. }, _) => if s.gliding { "circling".into() } else { "on the ground".into() },
                        (Goal::Land { .. }, _) => if s.gliding { "coming down".into() } else { "on the ground".into() },
                        _ => String::new(),
                    };
                    let idle = matches!(w.goal, Goal::Hold { .. } | Goal::Land { .. }) || w.over.is_some();
                    (if idle { Mood::Free } else { Mood::Busy }, text)
                } else { (Mood::Free, if s.gliding { "gliding".into() } else { "on the ground".into() }) };
            let place = work.filter(|w| w.over.is_none()).and_then(|w| w.shared.lock().places.get(name).copied());
            Some(BotView { name: name.clone(), mood, doing, job: work.filter(|w| w.over.is_none() && Some(w.id) != self.stopped).map(|w| w.id), groups: self.groups.iter().filter(|g| g.1.contains(name)).map(|g| g.0.clone()).collect(), at: s.p, speed: if s.gliding { len(s.v) } else { (s.v[0].powi(2) + s.v[2].powi(2)).sqrt() } * 20., vel: s.v, look: s.look, hp: s.hp, gliding: s.gliding, rockets: s.rockets, wing: s.wing, place, quiet: now - s.t, world: k.place.clone(), trip: s.trip.clone(), ahead: k.ahead.clone() })
        }).collect();
        let others = self.planner.others.iter().filter(|(name, _)| !self.known.contains_key(*name)).filter_map(|(name, t)| { let f = t.fix()?; Some(OtherView { name: name.clone(), at: f.at, vel: f.vel, speed: if t.gliding { len(f.vel) } else { (f.vel[0].powi(2) + f.vel[2].powi(2)).sqrt() } * 20., gliding: t.gliding, unseen: (now - f.t).max(0), dim: self.seen_in.get(name).cloned() }) }).collect();
        let jobs = self.works.iter().filter(|w| Some(w.id) != self.stopped && !matches!(w.goal, Goal::Stop)).map(|w| {
            let (going, says) = match &w.over { Some((g, s, _)) => (*g, s.clone()), None => match self.planner.stage(w.id) { Some(Stage::Going(s)) => (Going::Going, s.clone()), Some(s) => (Going::Waiting, s.text().into()), None => (Going::Waiting, String::new()) } };
            JobView { id: w.id, goal: w.goal.clone(), says, going, crew: w.shared.lock().crew.iter().cloned().collect(), asked: w.asked.clone(), net: w.net.clone(), from: w.from.clone(), since: w.since }
        }).collect();
        Snapshot { now, stopped: self.stopped.is_some(), hand: self.hand, stops: self.stops, bots, others, jobs, groups: self.groups.iter().map(|(k, v)| (k.clone(), v.iter().cloned().collect())).collect(), news: self.news.iter().cloned().collect(), finds: self.scouts.list.clone() }
    }
}

fn count(n: usize, one: &str, many: &str) -> String { if n == 1 { format!("One bot {one}") } else { format!("{n} bots {many}") } }
