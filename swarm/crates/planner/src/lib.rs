//! Which bot goes where.
//!
//! Give it every line that comes from the bots with [`Planner::hear`], call [`Planner::tick`] on every server tick, and send
//! out what it returns. It holds no clock, no socket and no thread, so the simulator and a real server drive the same code.
//!
//! What to do is a [`Job`]. The planner keeps the crew list, hands bots to jobs, notices the ones that fall silent and
//! numbers the orders. A new kind of work, such as farming, is a new `Job` and changes nothing here.

pub mod ambush;
pub mod cage;
pub mod clock;
pub mod crew;
pub mod fight;
pub mod intercept;

pub use crew::{Bot, Track};
use std::collections::{BTreeMap, VecDeque};
use swarm_link::{Act, Down, Gone, Order, State, Up, VERSION, Vec3, feed::Feed};

#[derive(Clone, Debug)]
pub struct Rules {
    /// Ticks between plans. The design asks for about 4 a second.
    pub every: i64,
    /// An order runs out after this many ticks, and the bot lands.
    pub good_for: i64,
    /// A bot that says nothing for this long is lost.
    pub silent: i64,
    /// A bot below any of these is sent down.
    pub hp: f32,
    pub rockets: u32,
    pub wing: u32,
}
impl Default for Rules {
    fn default() -> Self { Rules { every: 5, good_for: 40, silent: 20, hp: 6., rockets: 3, wing: 20 } }
}

impl Rules {
    /// Why somebody like this can't fly any more, if so.
    pub fn tired(&self, s: &State) -> Option<&'static str> {
        if s.hp < self.hp { Some("hurt") } else if s.rockets < self.rockets { Some("out of rockets") } else if s.wing < self.wing { Some("elytra worn out") } else { None }
    }
}

/// The one refusal that new fireworks or a new elytra don't change. See LINK.md.
pub const UNKNOWN_ORDER: &str = "don't know how";

/// What a job sees when it plans.
pub struct View<'a> { pub now: i64, pub crew: Vec<&'a Bot>, pub others: &'a BTreeMap<String, Track>, /** Whom this is about, where a job asks somebody else. */ pub target: Option<&'a str> }

#[derive(Clone, Debug, PartialEq)]
pub enum Stage {
    /// Not enough bots, or nothing to go by yet.
    Waiting(String),
    Going(String),
    Done(String),
    /// Given up, and why.
    Off(String),
}
impl Stage {
    pub fn over(&self) -> bool { matches!(self, Stage::Done(_) | Stage::Off(_)) }
    pub fn text(&self) -> &str { match self { Stage::Waiting(t) | Stage::Going(t) | Stage::Done(t) | Stage::Off(t) => t } }
}

/// One plan. A bot of the crew without an act is told to land.
pub struct Plan { pub stage: Stage, pub acts: BTreeMap<String, Act>, pub net: Vec<Vec3> }

pub trait Job: Send {
    /// The fewest bots it can work with, and the most it has a use for.
    fn size(&self) -> (usize, usize);
    /// Lower is better, None is unfit. Only free bots are asked about.
    fn fits(&self, bot: &Bot, others: &BTreeMap<String, Track>, now: i64) -> Option<f64>;
    fn plan(&mut self, view: &View) -> Plan;
    /// A hit by one of the crew.
    fn touched(&mut self, _bot: &str, _other: &str, _now: i64) {}
    /// What a bot's game shows of somebody: health, totems used up, when it was hurt.
    fn told(&mut self, _foe: &swarm_link::Foe, _now: i64) {}
    /// Somebody isn't there any more, or is on the server again. Every job hears of it.
    fn gone(&mut self, _gone: &Gone, _now: i64) {}
    fn back(&mut self, _other: &str, _now: i64) {}
    /// Whether it can do without a bot of its crew from here on. Another job may take that one, and else it lands.
    fn frees(&self, _bot: &str) -> bool { false }
}

pub type JobId = u32;

/// Something worth showing or keeping.
#[derive(Clone, Debug, PartialEq)]
pub enum Note {
    Joined { bot: String, name: String },
    Work { bot: String, text: String },
    Target { bot: String, other: String, at: Vec3 },
    Touch { bot: String, other: String },
    Lost { bot: String, why: String },
    Stage { job: JobId, stage: Stage },
    Net { job: JobId, at: Vec<Vec3> },
}
impl Note {
    /// The same thing in the viewer's words.
    pub fn show(&self, now: i64, feed: &mut Feed) {
        match self {
            Note::Joined { bot, name } => feed.bot(bot, name, now),
            Note::Work { bot, text } => feed.job(bot, now, text),
            Note::Target { bot, other, at } => feed.target(bot, now, Some(other), at),
            Note::Touch { bot, other } => feed.touch(bot, now, other),
            Note::Lost { bot, why } => feed.lost(bot, now, why),
            Note::Stage { stage, .. } => feed.say(now, stage.text()),
            Note::Net { at, .. } => feed.net(now, at),
        }
    }
}

/// An order in words, for whoever is watching.
fn words(act: &Act) -> String {
    match act { Act::Fly { .. } => "getting into place".into(), Act::Meet { other, .. } => format!("going for {other}"), Act::Glide { .. } => "gliding".into(), Act::Travel { .. } => "travelling".into(), Act::Land => "landing".into(), Act::Go { .. } => "walking".into(), Act::Build { .. } => "building".into(), Act::Strike { other, role, .. } => if role == "rest" { "getting well".into() } else { format!("striking at {other}") }, Act::Unknown => "unknown order".into() }
}

struct Running { id: JobId, job: Box<dyn Job>, stage: Stage, net: Vec<Vec3> }

pub struct Planner {
    pub rules: Rules,
    pub bots: BTreeMap<String, Bot>,
    /// Bots that fell silent. They are taken back when they speak again.
    quiet: BTreeMap<String, Bot>,
    pub others: BTreeMap<String, Track>,
    /// The last that was seen of everybody who left the server, died or went out of sight.
    pub gone: BTreeMap<String, Gone>,
    jobs: Vec<Running>,
    next: JobId,
    n: u64,
    planned: Option<i64>,
    soon: bool,
    notes: Vec<Note>,
    replies: VecDeque<Down>,
}

impl Planner {
    pub fn new(rules: Rules) -> Self {
        Planner { rules, bots: BTreeMap::new(), quiet: BTreeMap::new(), others: BTreeMap::new(), gone: BTreeMap::new(), jobs: vec![], next: 1, n: 0, planned: None, soon: false, notes: vec![], replies: VecDeque::new() }
    }

    /// Jobs that were added first get their bots first.
    pub fn add(&mut self, job: impl Job + 'static) -> JobId {
        let id = self.next;
        self.next += 1;
        self.jobs.push(Running { id, job: Box::new(job), stage: Stage::Waiting("starting".into()), net: vec![] });
        self.soon = true;
        id
    }
    /// Ends a job. Its bots land with the next plan, unless another job takes them.
    pub fn stop(&mut self, id: JobId, why: &str) {
        if let Some(r) = self.jobs.iter_mut().find(|r| r.id == id && !r.stage.over()) {
            r.stage = Stage::Off(why.into());
            self.notes.push(Note::Stage { job: id, stage: r.stage.clone() });
            self.soon = true;
        }
    }
    pub fn stage(&self, id: JobId) -> Option<&Stage> { self.jobs.iter().find(|r| r.id == id).map(|r| &r.stage) }

    /// Takes one message. `now` is the server's tick on arrival. An error says what is wrong with it; the planner goes on.
    pub fn hear(&mut self, msg: Up, now: i64) -> Result<(), String> {
        match msg {
            Up::Hello { v, bot, name, can } => {
                if v > VERSION { return Err(format!("{bot} speaks version {v} and this planner {VERSION}")); }
                let name = if name.is_empty() { bot.clone() } else { name };
                // Two accounts in one swarm never hunt each other.
                self.others.remove(&bot);
                self.quiet.remove(&bot);
                if !self.bots.contains_key(&bot) { self.notes.push(Note::Joined { bot: bot.clone(), name: name.clone() }); }
                self.replies.push_back(Down::Welcome { v: VERSION, bot: bot.clone() });
                self.bots.insert(bot.clone(), Bot::new(bot, name, can, now));
            }
            Up::State(s) => {
                if s.t > now + 20 { return Err(format!("{} is {} ticks ahead of the server", s.bot, s.t - now)); }
                // It was only slow, for instance while its game loaded new land. It says hello once, so it is taken back here.
                if let Some(b) = self.quiet.remove(&s.bot) {
                    self.notes.push(Note::Joined { bot: s.bot.clone(), name: b.name.clone() });
                    self.bots.insert(s.bot.clone(), b);
                }
                let b = self.bots.get_mut(&s.bot).ok_or_else(|| format!("{} has not said hello", s.bot))?;
                self.soon |= b.state.is_none();
                b.update(s, now);
            }
            Up::Saw(s) => {
                if self.quiet.contains_key(&s.bot) { return Ok(()); } // its own state comes right after, and brings it back
                if !self.bots.contains_key(&s.bot) { return Err(format!("{} has not said hello", s.bot)); }
                if s.t > now + 20 { return Err(format!("{} is {} ticks ahead of the server", s.bot, s.t - now)); }
                if !self.bots.contains_key(&s.other) { self.soon |= self.others.entry(s.other).or_default().see(s.t, s.p, s.gliding); }
            }
            Up::Touch { bot, other, .. } => {
                let job = self.bots.get(&bot).ok_or_else(|| format!("{bot} has not said hello"))?.job;
                if let Some(r) = self.jobs.iter_mut().find(|r| Some(r.id) == job) { r.job.touched(&bot, &other, now); }
                self.notes.push(Note::Touch { bot, other });
                self.soon = true;
            }
            Up::Cannot { bot, n, why, .. } => {
                // Only a refusal of the order it has now. An older one says nothing about today.
                let Some(b) = self.bots.get_mut(&bot).filter(|b| b.n == n) else { return Ok(()) };
                let said = format!("could not do its order: {why}");
                if why == UNKNOWN_ORDER { self.lose(&bot, &said); return Ok(()); }
                // It is still there, and may get new fireworks. Until `rest` it isn't asked again.
                (b.spent, b.job, b.doing) = (true, None, "");
                self.notes.push(Note::Lost { bot, why: said });
                self.soon = true;
            }
            Up::Bye { bot, why, .. } => { self.quiet.remove(&bot); self.lose(&bot, if why.is_empty() { "left" } else { &why }) }
            Up::Gone(g) => {
                if !self.bots.contains_key(&g.bot) || self.bots.contains_key(&g.other) { return Ok(()); }
                // Several bots say so, each with the place that it saw last. The newest is right.
                if g.how == "far" && self.others.get(&g.other).is_some_and(|o| o.age(now) < 20) { return Ok(()); } // another one still sees it
                if self.gone.get(&g.other).is_none_or(|o| g.at - o.at > 40 || g.t > o.t || g.how != o.how && !["left", "died"].contains(&o.how.as_str())) {
                    for r in &mut self.jobs { r.job.gone(&g, now); }
                    self.gone.insert(g.other.clone(), g);
                    self.soon = true;
                }
            }
            Up::Back { other, .. } => if self.gone.remove(&other).is_some() { for r in &mut self.jobs { r.job.back(&other, now); } self.soon = true; },
            Up::Foe(f) => if self.bots.contains_key(&f.bot) && !self.bots.contains_key(&f.other) { for r in &mut self.jobs { r.job.told(&f, now); } self.soon = true; },
            Up::Work { bot, job, how, bag, .. } => if let Some(b) = self.bots.get_mut(&bot) { (b.bag, b.work) = (bag, Some((job, how))); },
            Up::Where { .. } | Up::Route { .. } | Up::Unknown => {}
        }
        Ok(())
    }

    /// For when the server's clock starts somewhere else: forgets all that has a time to it, and every job. Whoever is
    /// connected stays, and orders go on counting, because a bot skips one with a lower number than its last.
    pub fn restart(&mut self, now: i64) {
        self.bots.append(&mut self.quiet);
        for b in self.bots.values_mut() { *b = Bot { n: b.n, ..Bot::new(b.id.clone(), b.name.clone(), std::mem::take(&mut b.can), now) }; }
        self.others.clear();
        self.gone.clear();
        self.jobs.clear();
        (self.planned, self.soon) = (None, false);
    }

    /// Bots that were sent down or refused may fly again, if they have since healed or been given new gear.
    pub fn rest(&mut self) {
        for b in self.bots.values_mut().filter(|b| b.spent) { b.spent = b.tired(&self.rules).is_some(); }
    }

    fn lose(&mut self, bot: &str, why: &str) {
        if self.bots.remove(bot).is_some() { self.notes.push(Note::Lost { bot: bot.into(), why: why.into() }); self.soon = true; }
    }

    /// To be called on every server tick. Plans when it is time, or at once after a touch or a lost bot.
    pub fn tick(&mut self, now: i64) -> (Vec<Down>, Vec<Note>) {
        let silent: Vec<String> = self.bots.values().filter(|b| now - b.heard > self.rules.silent).map(|b| b.id.clone()).collect();
        for id in silent {
            let bot = self.bots.get(&id).cloned();
            self.lose(&id, "silent");
            if let Some(b) = bot { self.quiet.insert(id, Bot { job: None, ..b }); }
        }
        let mut out: Vec<Down> = self.replies.drain(..).collect();
        if self.soon || self.planned.is_none_or(|p| now - p >= self.rules.every) {
            self.soon = false;
            self.planned = Some(now);
            self.plan(now, &mut out);
        }
        (out, std::mem::take(&mut self.notes))
    }

    fn plan(&mut self, now: i64, out: &mut Vec<Down>) {
        let mut acts: BTreeMap<String, (String, Act)> = BTreeMap::new();
        for r in &mut self.jobs {
            let over = r.stage.over();
            for b in self.bots.values_mut().filter(|b| b.job == Some(r.id)) {
                let tired = b.tired(&self.rules);
                if over || tired.is_some() {
                    b.job = None;
                    acts.insert(b.id.clone(), (r.id.to_string(), Act::Land));
                    if let Some(why) = tired { b.spent = true; self.notes.push(Note::Lost { bot: b.id.clone(), why: why.into() }); }
                }
            }
            if over { continue; }
            for b in self.bots.values_mut().filter(|b| b.job == Some(r.id) && r.job.frees(&b.id)) { b.job = None; acts.insert(b.id.clone(), (r.id.to_string(), Act::Land)); }
            let (_, most) = r.job.size();
            let have = self.bots.values().filter(|b| b.job == Some(r.id)).count();
            let mut free: Vec<(f64, String)> = self.bots.values().filter(|b| b.job.is_none() && !b.spent && b.state.is_some() && b.tired(&self.rules).is_none()).filter_map(|b| Some((r.job.fits(b, &self.others, now)?, b.id.clone()))).collect();
            free.sort_by(|a, b| a.0.total_cmp(&b.0));
            for (_, id) in free.into_iter().take(most.saturating_sub(have)) { self.bots.get_mut(&id).expect("listed above").job = Some(r.id); }

            let crew: Vec<&Bot> = self.bots.values().filter(|b| b.job == Some(r.id)).collect();
            let names: Vec<String> = crew.iter().map(|b| b.id.clone()).collect();
            let mut p = r.job.plan(&View { now, crew, others: &self.others, target: None });
            if p.stage != r.stage { self.notes.push(Note::Stage { job: r.id, stage: p.stage.clone() }); }
            if p.net != r.net { self.notes.push(Note::Net { job: r.id, at: p.net.clone() }); }
            r.net = p.net;
            r.stage = p.stage;
            if r.stage.over() { p.acts.clear(); }
            for id in names { let act = p.acts.remove(&id).unwrap_or(Act::Land); acts.insert(id, (r.id.to_string(), act)); }
            if r.stage.over() { for b in self.bots.values_mut().filter(|b| b.job == Some(r.id)) { b.job = None; } }
        }
        for (id, (job, act)) in acts {
            let Some(b) = self.bots.get_mut(&id) else { continue };
            self.n += 1;
            b.n = self.n;
            if b.doing != act.name() { b.doing = act.name(); self.notes.push(Note::Work { bot: id.clone(), text: words(&act) }); }
            if let Act::Meet { other, at, .. } | Act::Strike { other, at, .. } = &act { if b.target.as_ref() != Some(other) { b.target = Some(other.clone()); self.notes.push(Note::Target { bot: id.clone(), other: other.clone(), at: *at }); } }
            let job = act.piece().map_or(job.clone(), |p| format!("{job}-{p}"));
            out.push(Down::Order(Order { bot: id, n: self.n, t: now, until: now + self.rules.good_for, job, act }));
        }
    }
}
