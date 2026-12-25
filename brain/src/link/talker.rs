//! Turns the brain's orders into lines for a bot, one small order after the other, and the bot's lines into what the brain sees. All that
//! it knows comes in by [`Talker::hear`], and all that it wants goes out by [`Talker::lines`].

use super::json::Json;
use super::names;
use crate::order::{Can, Find, Gate, Order};
use crate::sight::{Dim, How, Kind, Mob, Seen, Sight, Spot, Thing, Why};
use crate::things::{At, Bag, Item, Tool, recipe};
use std::collections::{HashMap, HashSet};

/// Any height will do, for somebody who only knows a place on the map
const ANY: i64 = 4096;
/// An order is good for so long, and is sent again well before that
const GOOD: i64 = 60;
const AGAIN: i64 = 20;
/// Chunks this near are loaded for sure, so what isn't there any more is gone
const SURE: i32 = 6;

type Place = [f64; 3];

#[derive(Clone, Debug)]
struct Alive {
    id: u32,
    what: String,
    holds: Option<String>,
    at: Place,
    hp: f64,
    angry: bool,
    sees: bool,
}

#[derive(Clone, Debug)]
struct Lies {
    what: String,
    at: Place,
}

/// A furnace, and how many in there are still to be made or taken out
#[derive(Clone, Debug)]
struct Oven {
    dim: Dim,
    at: Place,
    make: String,
    from: String,
    n: u32,
    /// When they should be done
    due: i64,
}

/// It is at a furnace, with so much in its bag when it began
#[derive(Clone, Debug)]
struct Cook {
    oven: Oven,
    raw: u32,
    made: u32,
    coal: u32,
    /// Only fills it and goes on to the next one
    leaves: bool,
    /// Since when all of it is in there
    inside: Option<i64>,
}

/// What a script wants next
enum Next {
    Act(Json),
    /// Exactly where these blocks are, the nearest ones
    Ask(&'static [&'static str]),
    Sleep(i64),
    End(How),
}

#[derive(Clone, PartialEq, Debug)]
enum State {
    Ready,
    Acting,
    /// Needs to know how things are now, because something has just changed
    Looking { since: i64 },
    Exact { id: i64, since: i64 },
    Sleeping { until: i64 },
    Over,
}

#[derive(Clone, Copy, PartialEq)]
enum Asked {
    Me,
    Near,
    Chunks,
    Exact,
}

pub struct Talker {
    bot: String,
    out: Vec<String>,
    /// The bot's own clock, as far as it is known
    pub now: i64,
    n: i64,
    id: i64,
    jobs: u64,
    asked: HashMap<i64, (Asked, i64, Dim)>,
    act: Option<Json>,
    sent: i64,
    pub greeted: bool,
    // what it has heard
    dim: Dim,
    at: Place,
    hp: f64,
    me: Json,
    me_at: i64,
    near_at: i64,
    chunks_at: i64,
    chunks_from: (Dim, i32, i32),
    alive: Vec<Alive>,
    /// When each of them was last seen to be after the bot
    after_us: HashMap<u32, i64>,
    lies: Vec<Lies>,
    frames: Vec<(u32, Place)>,
    exact: HashMap<String, Vec<Place>>,
    /// Water and lava that it couldn't get to
    hopeless: Vec<(Dim, Place)>,
    /// Where it poured water and no obsidian came of it, or where it couldn't pour
    dry: Vec<(Dim, Place)>,
    /// When it wasn't lying in the bed yet
    up: i64,
    /// How much obsidian there was when it poured the last time
    poured: Option<u32>,
    /// Where it saw something of a bastion
    ruins: Vec<Place>,
    /// Water that it poured itself and still has to take along again, and since when
    spilt: Option<(Dim, Place, i64)>,
    known: HashMap<(Dim, Spot, i32, i32), (u32, Place)>,
    fresh: Vec<Seen>,
    eye: Option<(f64, f64, f64)>,
    chest: Option<(Place, Json)>,
    /// What it has put down itself
    pub own: Vec<(Dim, Item, Place)>,
    /// The lowest block of the hole in a portal, by where it was seen or built
    portals: Vec<(Dim, Place)>,
    burning_portals: Vec<(Dim, Place)>,
    end_portal: Option<Place>,
    roof: Option<Place>,
    obsidian: u32,
    /// The squares with obsidian in them that there was no way to, or none any more, and those of the last look
    barren: Vec<(i32, i32)>,
    /// Obsidian that it couldn't dig up, so it is not what comes of its water
    duds: Vec<Place>,
    dug_in_vain: bool,
    /// Where it ran out of air while it was digging. What lies there stays there
    pub soaked: Vec<Place>,
    /// Squares with wood under the sea, in ships that went down
    sunken: Vec<(i32, i32)>,
    dark: Vec<(i32, i32)>,
    /// Where it was under the open sky the last time, and where it has been trying to get up from, since when and how often
    open: Option<Place>,
    climb: (Place, i64, u32),
    // the order that it is on
    pub order: Order,
    pub how: How,
    state: State,
    phase: u32,
    tries: u32,
    /// Where it began to dig down the last time
    shaft: Option<Place>,
    goal: u32,
    last: Option<Result<(), String>>,
    spot: Place,
    /// Where the thing stands that it has just put down
    put: Option<Place>,
    /// The furnaces that it has filled and not come back to
    ovens: Vec<Oven>,
    cook: Option<Cook>,
    pub acts: HashMap<String, u32>,
    pub stuck: HashMap<String, u32>,
    said: String,
    /// Lines that can't be right
    pub faults: Vec<String>,
    /// Others share its chests, so its gear may go in there too
    pub crew: bool,
    /// Beds and furnaces of the others, which it leaves alone
    pub theirs: Vec<(Dim, Item, Place)>,
    /// Chests, tables and portals that it has just made, for the others
    pub built: Vec<(Dim, Option<Item>, Place)>,
}

fn spot(p: Place) -> [f64; 3] {
    p.map(f64::floor)
}

fn chunk(v: f64) -> i32 {
    (v / 16.0).floor() as i32
}

/// A bed takes two blocks
fn around(b: Place) -> Json {
    Json::from(vec![Json::from([b[0] - 1.0, b[1], b[2] - 1.0]), Json::from([b[0] + 1.0, b[1], b[2] + 1.0])])
}

fn act(kind: &str) -> Json {
    Json::map().with("do", kind)
}

fn go(to: Place, near: i64, high: i64) -> Json {
    act("go").with("to", spot(to)).with("near", near).with("high", high)
}

/// What to look for in each dimension, in as few questions as will do
fn wanted(dim: Dim) -> &'static [&'static [(&'static str, Option<Spot>)]] {
    match dim {
        Dim::Overworld => &[
            &[("#logs", Some(Spot::Logs)), ("water", Some(Spot::Water)), ("lava", Some(Spot::Lava)), ("gravel", Some(Spot::Gravel)), ("hay_block", Some(Spot::Hay)), ("#beds", Some(Spot::Beds)), ("obsidian", None), ("nether_portal", None)],
            &[("#coal_ores", Some(Spot::Coal)), ("#iron_ores", Some(Spot::Iron)), ("gold_ore", Some(Spot::Gold)), ("#diamond_ores", Some(Spot::Diamond)), ("end_portal", None), ("end_portal_frame[eye=false]", Some(Spot::Frames))],
        ],
        Dim::Nether => &[&[("spawner", Some(Spot::Blazes)), ("warped_nylium", Some(Spot::Warped)), ("nether_portal", None), ("gilded_blackstone", None)]],
        Dim::End => &[&[("purpur_block", Some(Spot::City)), ("dragon_wall_head", Some(Spot::Ship)), ("end_stone", Some(Spot::Island))]],
    }
}

impl Talker {
    pub fn new(bot: &str) -> Talker {
        Talker {
            bot: bot.into(),
            out: Vec::new(),
            now: 0,
            n: 0,
            id: 0,
            jobs: 0,
            asked: HashMap::new(),
            act: None,
            sent: 0,
            greeted: false,
            dim: Dim::Overworld,
            at: [0.0; 3],
            hp: 20.0,
            me: Json::map(),
            me_at: -1,
            near_at: -1,
            chunks_at: -1000,
            chunks_from: (Dim::End, 0, 0),
            alive: vec![],
            after_us: HashMap::new(),
            lies: vec![],
            frames: vec![],
            exact: HashMap::new(),
            hopeless: vec![],
            dry: vec![],
            poured: None,
            up: 0,
            ruins: vec![],
            spilt: None,
            known: HashMap::new(),
            fresh: vec![],
            eye: None,
            chest: None,
            own: vec![],
            portals: vec![],
            burning_portals: vec![],
            end_portal: None,
            roof: None,
            obsidian: 0,
            barren: vec![],
            duds: vec![],
            dug_in_vain: false,
            soaked: vec![],
            sunken: vec![],
            dark: vec![],
            open: None,
            climb: ([f64::NAN; 3], 0, 0),
            order: Order::Wait,
            how: How::Done,
            state: State::Over,
            phase: 0,
            tries: 0,
            shaft: None,
            goal: 0,
            last: None,
            spot: [0.0; 3],
            put: None,
            ovens: vec![],
            cook: None,
            acts: HashMap::new(),
            stuck: HashMap::new(),
            said: String::new(),
            faults: vec![],
            crew: false,
            theirs: vec![],
            built: vec![],
        }
    }

    pub fn lines(&mut self) -> Vec<String> {
        std::mem::take(&mut self.out)
    }

    fn say(&mut self, line: Json) {
        self.out.push(line.to_string());
    }

    fn ask(&mut self, kind: Asked, what: Json) -> i64 {
        self.id += 1;
        self.asked.insert(self.id, (kind, self.now, self.dim));
        let line = Json::map().with("k", "look").with("bot", &*self.bot).with("id", self.id).with("what", what);
        self.say(line);
        self.id
    }

    // ---- what the bot says

    pub fn hear(&mut self, text: &str) {
        let Some(line) = Json::read(text) else {
            self.faults.push(format!("can't read {text}"));
            return;
        };
        if let Some(t) = line.get("t").num() {
            self.now = self.now.max(t as i64);
        }
        match line.get("k").text().unwrap_or("") {
            "hello" => {
                self.greeted = true;
                self.bot = line.get("bot").text().unwrap_or("").into();
                self.asked.clear();
                self.sent = i64::MIN / 2;
                let can: HashSet<&str> = line.get("can").list().iter().filter_map(|c| c.text()).collect();
                for need in ["halt", "go", "build", "take", "put", "mine", "craft", "smelt", "wear", "drop", "eat", "throw", "use", "sleep", "hit", "respawn", "step", "shut", "out", "me", "near"] {
                    if !can.contains(need) {
                        self.faults.push(format!("the bot can't {need}"));
                    }
                }
                if let State::Looking { .. } | State::Exact { .. } = self.state {
                    self.look_again();
                }
            }
            "where" => {
                let dim = match line.get("dim").text().unwrap_or("") {
                    "minecraft:the_nether" => Dim::Nether,
                    "minecraft:the_end" => Dim::End,
                    _ => Dim::Overworld,
                };
                if dim != self.dim {
                    self.dim = dim;
                    self.alive.clear();
                    self.lies.clear();
                    self.frames.clear();
                    self.exact.clear();
                    self.burning_portals.clear();
                    self.end_portal = None;
                    self.obsidian = 0;
                    self.roof = None;
                    if self.state == State::Acting {
                        // a step into a portal is over when it's somewhere else
                        self.last = Some(Ok(()));
                        self.look_again();
                    }
                }
            }
            "state" => {
                if let Some(p) = line.get("p").spot() {
                    self.at = p;
                }
                if self.dim == Dim::Overworld && self.me.get("deep").num().is_some_and(|d| d < 1.0) && !self.me.get("wet").is() {
                    self.open = Some(self.at);
                }
                self.hp = line.get("hp").f();
            }
            "work" => {
                let how = line.get("how");
                let over = how.get("is").text().is_some_and(|w| w != "going");
                if self.state == State::Acting && over && line.get("job").text() == Some(&*self.job()) {
                    let end = if how.get("is").text() == Some("done") { Ok(()) } else { Err(how.get("why").text().unwrap_or("").to_string()) };
                    if let Err(why) = &end {
                        let what = self.act.as_ref().map(|a| a.get("do").text().unwrap_or("").to_string()).unwrap_or_default();
                        *self.stuck.entry(format!("{what} {why}")).or_default() += 1;
                        self.said = format!("{what} {why}");
                    }
                    self.last = Some(end);
                    self.look_again();
                }
            }
            "chest" => {
                if let Some(at) = line.get("at").spot() {
                    self.chest = Some((at, line.get("holds").clone()));
                }
            }
            "put" => self.put = line.get("at").spot(),
            "eye" => {
                if let (Some(a), Some(b)) = (line.get("from").spot(), line.get("to").spot()) {
                    self.eye = Some((a[0], a[2], (b[2] - a[2]).atan2(b[0] - a[0])));
                }
            }
            "seen" => {
                let id = line.get("id").f() as i64;
                if let Some((kind, at, dim)) = self.asked.remove(&id) {
                    let what = line.get("what").clone();
                    if dim == self.dim {
                        self.seen(kind, at, id, what);
                    }
                }
            }
            _ => {}
        }
    }

    /// What the bot said about the last thing that went wrong
    pub fn said(&self) -> &str {
        &self.said
    }

    pub fn doing_kind(&self) -> &str {
        self.act.as_ref().and_then(|a| a.get("do").text()).unwrap_or("nothing")
    }

    /// What might have hurt it
    pub fn around_it(&self) -> String {
        let far = |a: &Alive| (a.at[0] - self.at[0]).hypot(a.at[2] - self.at[2]).hypot(a.at[1] - self.at[1]);
        let mut all: Vec<_> = self.alive.iter().filter(|a| names::kind(&a.what, None).is_some() && far(a) < 24.0).map(|a| (far(a), a)).collect();
        all.sort_by(|a, b| a.0.total_cmp(&b.0));
        let mut words: Vec<String> = all.iter().take(4).map(|(d, a)| format!("{}{}{d:.0}", a.what, if a.angry { '!' } else { ':' })).collect();
        for (yes, w) in [(self.me.get("burns").is(), "burns"), (self.me.get("lava").is(), "lava"), (self.me.get("wet").is(), "wet"), (self.me.get("air").num().is_some_and(|a| a <= 0.0), "no air"), (self.me.get("food").num() == Some(0.0), "starving")] {
            if yes {
                words.push(w.into());
            }
        }
        words.join(" ")
    }

    pub fn doing(&self) -> String {
        self.act.as_ref().map(|a| a.to_string()).unwrap_or_default()
    }

    fn job(&self) -> String {
        format!("b{}", self.jobs)
    }

    /// How many small orders it has given
    pub fn jobs(&self) -> u64 {
        self.jobs
    }

    /// Whatever came in between, that water is still there
    fn spilt(&self) -> Option<Place> {
        self.spilt.filter(|w| w.0 == self.dim && self.now - w.2 < 2400 && self.far(w.1) < 32.0 && self.count(Item::WaterBucket) == 0 && self.count(Item::Bucket) > 0).map(|w| w.1)
    }

    fn look_again(&mut self) {
        self.state = State::Looking { since: self.now };
        self.act = None;
        self.ask_me();
        self.ask_near();
    }

    fn ask_me(&mut self) {
        self.ask(Asked::Me, Json::map().with("at", "me"));
    }

    fn ask_near(&mut self) {
        self.ask(Asked::Near, Json::map().with("at", "near").with("far", 64));
    }

    fn seen(&mut self, kind: Asked, asked: i64, id: i64, what: Json) {
        match kind {
            Asked::Me if what.get("of").text() == Some("me") => {
                self.me_at = self.me_at.max(asked);
                self.hp = what.get("hp").f();
                self.me = what;
            }
            Asked::Near if what.get("of").text() == Some("near") => {
                self.near_at = self.near_at.max(asked);
                self.alive = what
                    .get("alive")
                    .list()
                    .iter()
                    .filter_map(|a| {
                        Some(Alive {
                            id: a.get("id").num()? as u32,
                            what: a.get("what").text()?.into(),
                            holds: a.get("holds").text().map(Into::into),
                            at: a.get("p").spot()?,
                            hp: a.get("hp").num()?,
                            angry: a.get("angry").is(),
                            sees: a.get("sees").is(),
                        })
                    })
                    .collect();
                self.notice();
                self.lies = what.get("lies").list().iter().filter_map(|a| Some(Lies { what: a.get("what").text()?.into(), at: a.get("p").spot()? })).collect();
                self.frames = what.get("frames").list().iter().filter(|f| f.get("what").text() == Some("elytra")).filter_map(|f| Some((f.get("id").num()? as u32, f.get("p").spot()?))).collect();
                self.count_animals();
            }
            Asked::Chunks => {
                // only in the ruins of the piglins. the spawner there makes magma cubes, and whoever waits at it for a blaze meets the brutes
                for p in what.get("blocks").get("gilded_blackstone").list().iter().filter_map(Json::spot) {
                    if !self.ruins.iter().any(|r| (r[0] - p[0]).hypot(r[2] - p[2]) < 8.0) {
                        self.ruins.push(p);
                    }
                }
                for (name, places) in what.get("blocks").entries() {
                    self.chunks(name, places);
                }
            }
            Asked::Exact => {
                for (name, places) in what.get("blocks").entries() {
                    self.exact.insert(name.clone(), places.list().iter().filter_map(Json::spot).collect());
                }
                if matches!(self.state, State::Exact { id: i, .. } if i == id) {
                    self.state = State::Ready;
                }
            }
            _ => {}
        }
    }

    /// Which ones are after the bot. The game's own word for it isn't enough: a zombie only counts as aggressive in the moment before it hits,
    /// and a creeper not while it goes off. So whoever is near and sees the bot is taken for one that comes
    fn notice(&mut self) {
        let golden = self.me.get("worn").entries().iter().any(|w| w.1.get("what").text().is_some_and(|n| n.starts_with("golden_")));
        let dark = self.dim != Dim::Overworld || self.deep() > 4.0 || (12_500.0..23_500.0).contains(&self.me.get("day").f());
        for a in &self.alive {
            let far = (a.at[0] - self.at[0]).hypot(a.at[2] - self.at[2]).hypot(a.at[1] - self.at[1]);
            let Some(kind) = names::kind(&a.what, a.holds.as_deref()) else { continue };
            let near = match kind {
                Kind::Zombie | Kind::WitherSkeleton | Kind::Hoglin | Kind::MagmaCube => 14.0,
                Kind::Creeper | Kind::Silverfish => 10.0,
                Kind::Spider if dark => 12.0,
                Kind::Skeleton | Kind::Shulker => 15.0,
                Kind::Blaze => 24.0,
                Kind::Ghast => 32.0,
                Kind::Piglin | Kind::Crossbow if !golden => 12.0,
                _ => 0.0,
            };
            if a.angry || a.sees && far < near && !names::is_calm(&a.what) {
                self.after_us.insert(a.id, self.now);
            }
        }
        let now = self.now;
        self.after_us.retain(|_, t| now - *t < 200);
    }

    fn count_animals(&mut self) {
        if self.dim != Dim::Overworld {
            return;
        }
        let mut there: HashMap<(Spot, i32, i32), (u32, Place)> = HashMap::new();
        for a in &self.alive {
            let sheep = a.what == "sheep";
            if !sheep && !matches!(&*a.what, "cow" | "pig" | "mooshroom" | "chicken") {
                continue;
            }
            for spot in [Spot::Animals, Spot::Sheep] {
                if spot == Spot::Animals || sheep {
                    there.entry((spot, chunk(a.at[0]), chunk(a.at[2]))).or_insert((0, a.at)).0 += 1;
                }
            }
        }
        // the whole chunk is within what it was asked for
        for spot in [Spot::Animals, Spot::Sheep] {
            self.compare(spot, &there, 2);
        }
    }

    fn chunks(&mut self, name: &str, places: &Json) {
        let all: Vec<(Place, u32)> = places.list().iter().filter_map(|p| Some((p.spot()?, p.list().get(3)?.f() as u32))).collect();
        match name {
            "obsidian" => {
                let ours: Vec<_> = self.portals.iter().map(|p| (chunk(p.1[0]), chunk(p.1[2]))).collect();
                let all: Vec<((i32, i32), u32)> = all.iter().map(|p| ((chunk(p.0[0]) as i32, chunk(p.0[2]) as i32), p.1)).filter(|p| !ours.iter().any(|o| (o.0 as i32, o.1 as i32) == p.0) && !self.barren.contains(&p.0)).collect();
                self.obsidian = all.iter().map(|p| p.1).sum();
                self.dark = all.iter().map(|p| p.0).collect();
            }
            "nether_portal" => {
                self.burning_portals.clear();
                for (at, _) in all {
                    self.burning_portals.push((self.dim, at));
                    if !self.portals.iter().any(|p| p.0 == self.dim && (p.1[0] - at[0]).hypot(p.1[2] - at[2]) < 6.0) {
                        self.portals.push((self.dim, at));
                    }
                }
            }
            "end_portal" => {
                self.end_portal = all.first().map(|p| p.0);
                if let Some(p) = self.end_portal {
                    let at = (chunk(p[0]), chunk(p[2]));
                    // none missing, which is one more than gone
                    self.tell(Spot::Frames, at, 1, p);
                }
            }
            _ => {
                let Some(spot) = wanted(self.dim).iter().flat_map(|w| w.iter()).find(|w| w.0 == name).and_then(|w| w.1) else { return };
                let mut there = HashMap::new();
                for (at, mut n) in all {
                    // those further down stand in a trial chamber, and whoever lives there doesn't sleep
                    if spot == Spot::Beds && at[1] < 50.0 {
                        continue;
                    }
                    if spot == Spot::Blazes && self.ruins.iter().any(|r| (r[0] - at[0]).hypot(r[2] - at[2]) < 90.0) {
                        continue;
                    }
                    // no tree grows down there
                    if spot == Spot::Logs && self.dim == Dim::Overworld && at[1] < 62.0 {
                        let c = (chunk(at[0]), chunk(at[2]));
                        if !self.sunken.contains(&c) {
                            self.sunken.push(c);
                        }
                        continue;
                    }
                    if self.soaked.iter().any(|p| (p[0] - at[0]).hypot(p[2] - at[2]) < 10.0 && at[1] < p[1] + 3.0) {
                        continue;
                    }
                    if spot == Spot::Beds && self.crew {
                        // those that one of them put down aren't anybody's to take. each is two blocks
                        n = n.saturating_sub(2 * self.own.iter().chain(&self.theirs).filter(|o| o.0 == self.dim && o.1 == Item::Bed && chunk(o.2[0]) == chunk(at[0]) && chunk(o.2[2]) == chunk(at[2])).count() as u32);
                        if n == 0 {
                            continue;
                        }
                    }
                    there.insert((spot, chunk(at[0]), chunk(at[2])), (n + (spot == Spot::Frames) as u32, at));
                }
                self.compare(spot, &there, if spot == Spot::Frames { -1 } else { SURE });
            }
        }
    }

    fn tell(&mut self, spot: Spot, at: (i32, i32), n: u32, place: Place) {
        let before = self.known.insert((self.dim, spot, at.0, at.1), (n, place)).map_or(0, |k| k.0);
        if before != n {
            self.fresh.push(Seen { spot, x: at.0 as f64 * 16.0 + 8.0, z: at.1 as f64 * 16.0 + 8.0, n });
        }
    }

    /// `sure` is how many chunks away nothing means that there is nothing
    fn compare(&mut self, spot: Spot, there: &HashMap<(Spot, i32, i32), (u32, Place)>, sure: i32) {
        let me = (chunk(self.at[0]), chunk(self.at[2]));
        let gone: Vec<_> = self
            .known
            .iter()
            .filter(|(k, v)| k.0 == self.dim && k.1 == spot && v.0 > 0 && (k.2 - me.0).abs().max((k.3 - me.1).abs()) <= sure && !there.contains_key(&(spot, k.2, k.3)))
            .map(|(k, v)| ((k.2, k.3), v.1))
            .collect();
        for (at, place) in gone {
            self.tell(spot, at, 0, place);
        }
        let mut all: Vec<_> = there.iter().filter(|t| t.0.0 == spot).map(|(k, v)| ((k.1, k.2), *v)).collect();
        all.sort_by_key(|a| a.0);
        for (at, (n, place)) in all {
            self.tell(spot, at, n, place);
        }
    }

    // ---- what the brain sees

    /// How much ground is above it. The roof of the Nether doesn't count, nobody goes up there
    fn deep(&self) -> f64 {
        if self.dim != Dim::Overworld {
            return 0.0;
        }
        self.me.get("deep").f()
    }

    /// How high it was where it began to dig down
    fn shaft(&mut self) -> f64 {
        let at = spot(self.at);
        match self.shaft {
            Some(s) if (s[0] - at[0]).hypot(s[2] - at[2]) < 2.5 && at[1] <= s[1] => s[1],
            _ => {
                self.shaft = Some(at);
                at[1]
            }
        }
    }

    fn holds(&self, item: Item) -> Vec<(String, u32)> {
        self.me.get("bag").entries().iter().filter(|e| e.0 != "wheat" && names::item(&e.0) == item).map(|e| (e.0.clone(), e.1.f() as u32)).collect()
    }

    fn count(&self, item: Item) -> u32 {
        self.holds(item).iter().map(|h| h.1).sum()
    }

    fn far(&self, p: Place) -> f64 {
        (p[0] - self.at[0]).hypot(p[2] - self.at[2])
    }

    /// Straight up, and if that doesn't go, because there is a lake or lava above it, somewhere else around here
    fn up(&mut self, top: f64, failed: bool) -> (Place, i64) {
        let at = spot(self.at);
        let (from, since, times) = self.climb;
        self.climb = if (from[0] - at[0]).hypot(from[2] - at[2]) < 6.0 && (from[1] - at[1]).abs() < 6.0 {
            if failed || self.now - since > 300 { (from, self.now, times + 1) } else { self.climb }
        } else {
            (at, self.now, 0)
        };
        match (self.climb.2, self.open) {
            (0, _) => ([self.at[0], top, self.at[2]], 2),
            (1, Some(open)) => (open, 4),
            (k, _) => {
                let (a, r) = (2.4 * k as f64, 14.0 * k.min(8) as f64);
                ([self.at[0] + r * a.cos(), top, self.at[2] + r * a.sin()], 12)
            }
        }
    }

    /// Close enough to pick it up, and not only on the map
    fn is_at(&self, p: Place) -> bool {
        self.far(p) < 1.5 && (p[1] - self.at[1]).abs() < 2.0
    }

    fn mine(&self, item: Item, within: f64) -> Option<Place> {
        let far = |p: &Place| self.far(*p) + 1.5 * (p[1] - self.at[1]).abs();
        self.own.iter().filter(|o| o.0 == self.dim && o.1 == item).map(|o| o.2).min_by(|a, b| far(a).total_cmp(&far(b))).filter(|p| self.far(*p) < within)
    }

    /// One of the others has built something. A portal has no item
    pub fn told(&mut self, dim: Dim, item: Option<Item>, at: Place) {
        match item {
            Some(item) if !self.own.iter().any(|o| o.0 == dim && o.2 == at) => self.own.push((dim, item, at)),
            None if !self.portals.iter().any(|p| p.0 == dim && (p.1[0] - at[0]).hypot(p.1[2] - at[2]) < 6.0) => self.portals.push((dim, at)),
            _ => {}
        }
    }

    pub fn dead(&self) -> bool {
        self.hp <= 0.0
    }

    pub fn sight(&mut self) -> Sight {
        let tool = |j: &Json| Some(Tool { item: names::item(j.get("what").text()?), left: j.get("left").f() as u32 });
        let mut bag = Bag::default();
        for (name, n) in self.me.get("bag").entries() {
            let item = names::item(name);
            if item.lasts().is_none() && name != "wheat" {
                bag.add(item, n.f() as u32);
            }
        }
        bag.tools = self.me.get("tools").list().iter().filter_map(tool).filter(|t| t.item != Item::Junk).collect();
        // one kind of junk is like another here, but not in the bag
        let kinds = |of: &dyn Fn(Item) -> bool| -> u32 { self.me.get("bag").entries().iter().map(|(name, n)| (names::item(name), n.f() as u32)).filter(|i| i.0.lasts().is_none() && of(i.0)).map(|(i, n)| n.div_ceil(i.stack())).sum() };
        let more = kinds(&|_| true).saturating_sub(bag.slots() - bag.tools.len() as u32) + self.me.get("tools").list().iter().filter_map(tool).filter(|t| t.item == Item::Junk).count() as u32;
        bag.size = bag.size.saturating_sub(more);
        let worn = self.me.get("worn");
        let top = self.at[1].floor() + self.deep();
        let (dim, at) = (self.dim, self.at);
        let near = |p: &Place, r: f64| (p[0] - at[0]).hypot(p[2] - at[2]) < r;
        let burning: Vec<Place> = self.burning_portals.iter().filter(|p| p.0 == dim).map(|p| p.1).collect();
        Sight {
            t: self.now as f64 / 20.0,
            day: self.me.get("day").f() / 20.0,
            dim,
            x: at[0],
            z: at[2],
            deep: self.deep(),
            hp: self.hp.max(0.0),
            food: self.me.get("food").num().unwrap_or(20.0),
            dead: self.dead(),
            burning: self.me.get("burns").is(),
            in_lava: self.me.get("lava").is(),
            shut_in: self.me.get("open").num() == Some(0.0),
            in_air: self.me.has("ground") && !self.me.get("ground").is(),
            wet: self.me.get("wet").is(),
            air: self.me.get("air").num().unwrap_or(300.0) / 20.0,
            worn: ["head", "chest", "legs", "feet"].map(|s| tool(worn.get(s))),
            shield: tool(worn.get("offhand")).filter(|t| t.item == Item::Shield),
            how: self.how,
            fresh: std::mem::take(&mut self.fresh),
            mobs: self
                .alive
                .iter()
                .filter_map(|a| Some((a, names::kind(&a.what, a.holds.as_deref())?)))
                // one far below or above, in a cave or on a hill, takes a long way round
                .filter(|(a, kind)| (a.at[1] - at[1]).abs() < 12.0 || matches!(kind, Kind::Ghast | Kind::Blaze))
                .map(|(a, kind)| Mob { id: a.id, kind, x: a.at[0], z: a.at[2], hp: a.hp, angry: self.after_us.get(&a.id).is_some_and(|t| self.now - t < 60) })
                .collect(),
            things: self.own.iter().filter(|o| o.0 == dim && near(&o.2, 128.0)).map(|o| Thing { item: o.1, by: 0, x: o.2[0] + 0.5, z: o.2[2] + 0.5, deep: (top - o.2[1]).max(0.0) }).collect(),
            portal: burning.iter().find(|p| near(p, 128.0)).map(|p| (p[0], p[2])),
            cold_portal: self.cold().is_some(),
            eye: self.eye,
            spilt: self.spilt().is_some(),
            poured: if dim == Dim::Overworld { self.obsidian } else { 0 },
            gateway: false,
            chest: self.chest.as_ref().filter(|c| near(&c.0, 6.0) && self.own.iter().any(|o| o.0 == dim && o.1 == Item::Chest && o.2 == c.0)).map(|c| {
                let mut b = Bag::of_size(27);
                for (name, n) in c.1.entries() {
                    b.add(names::item(name), n.f() as u32);
                }
                b
            }),
            cooking: self.ovens.iter().filter(|o| o.dim == dim && near(&o.at, 40.0)).map(|o| (names::item(&o.make), o.n)).collect(),
            can: Can::ALL,
            bag,
        }
    }

    fn cold(&self) -> Option<Place> {
        let burns = |p: &Place| self.burning_portals.iter().any(|b| b.0 == self.dim && (b.1[0] - p[0]).hypot(b.1[2] - p[2]) < 6.0);
        self.portals.iter().filter(|p| p.0 == self.dim && self.far(p.1) < 100.0 && !burns(&p.1)).map(|p| p.1).next()
    }

    // ---- what the brain wants

    /// The brain's order. The same one again means go on, unless it's over
    pub fn set(&mut self, order: &Order) {
        if *order == self.order && self.how == How::Going {
            return;
        }
        if *order == Order::GetOut && matches!(self.order, Order::Mine { .. }) && self.me.get("wet").is() {
            self.soaked.push(spot(self.at));
            if self.soaked.len() > 24 {
                self.soaked.remove(0);
            }
        }
        self.leave_oven();
        self.order = order.clone();
        self.how = How::Going;
        self.state = State::Ready;
        self.phase = 0;
        self.tries = 0;
        self.goal = 0;
        self.poured = None;
        self.spot = [f64::NAN; 3];
        self.last = None;
    }

    /// Once a tick, after what there was to hear
    pub fn tick(&mut self, now: i64) {
        self.now = self.now.max(now);
        if !self.greeted {
            return;
        }
        if self.now % 10 == 0 {
            self.ask_me();
        }
        if self.now % 5 == 2 {
            self.ask_near();
        }
        let here = (self.dim, chunk(self.at[0]), chunk(self.at[2]));
        if self.now - self.chunks_at >= 60 || here != self.chunks_from && self.now - self.chunks_at >= 20 {
            self.chunks_at = self.now;
            self.chunks_from = here;
            for names in wanted(self.dim) {
                let names: Vec<Json> = names.iter().map(|n| n.0.into()).collect();
                self.ask(Asked::Chunks, Json::map().with("at", "near").with("far", 1).with("blocks", names).with("chunks", true).with("most", 256));
            }
        }
        // whoever lies in it comes back there. The night can pass without it
        let lies = self.order == Order::SetSpawn
            && self.mine(Item::Bed, 48.0).is_some_and(|b| (b[0] + 0.5 - self.at[0]).hypot(b[2] + 0.5 - self.at[2]) < 1.8 && (0.6..0.8).contains(&(self.at[1] - b[1])));
        if !lies {
            self.up = self.now;
        }
        if self.state == State::Acting && (self.is_filled() || self.now - self.up > 30) {
            self.last = Some(Ok(()));
            self.look_again();
        }
        for _ in 0..8 {
            match self.state {
                State::Looking { since } if self.me_at >= since && self.near_at >= since => self.state = State::Ready,
                State::Looking { since } if self.now - since > 60 => self.look_again(),
                State::Exact { since, .. } if self.now - since > 60 => self.look_again(),
                State::Sleeping { until } if self.now >= until => self.look_again(),
                State::Ready => match self.script() {
                    Next::Act(a) => {
                        let what = a.get("do").text().unwrap_or("").to_string();
                        match (a.get("what").text(), a.get("on").spot()) {
                            (Some("water_bucket"), Some(on)) if what == "use" => self.spilt = Some((self.dim, [on[0], on[1] + 1.0, on[2]], self.now)),
                            (Some("bucket"), Some(_)) if what == "use" => self.spilt = None,
                            _ => {}
                        }
                        *self.acts.entry(what).or_default() += 1;
                        self.act = Some(a);
                        self.jobs += 1;
                        self.sent = i64::MIN / 2;
                        self.state = State::Acting;
                    }
                    Next::Ask(names) => {
                        let names: Vec<Json> = names.iter().map(|n| (*n).into()).collect();
                        let id = self.ask(Asked::Exact, Json::map().with("at", "near").with("far", 1).with("blocks", names).with("most", 64));
                        self.state = State::Exact { id, since: self.now };
                    }
                    Next::Sleep(t) => self.state = State::Sleeping { until: self.now + t },
                    Next::End(how) => {
                        self.how = how;
                        self.state = State::Over;
                    }
                },
                _ => break,
            }
        }
        if self.now - self.sent >= AGAIN
            && let Some(a) = self.act.clone()
        {
            self.sent = self.now;
            self.n += 1;
            let line = Json::map().with("k", "order").with("bot", &*self.bot).with("n", self.n).with("t", self.now).with("until", self.now + GOOD).with("job", self.job()).with("act", a);
            self.say(line);
        }
    }

    /// The next small step of the order. `last` is how the one before went
    fn script(&mut self) -> Next {
        use Next::*;
        let last = self.last.take();
        let phase = self.phase;
        let failed = |why: &str| match why {
            "out" => Why::Lacks,
            "full" => Why::Full,
            "noway" => Why::NoWay,
            _ => Why::Refused,
        };
        let stuck = |w: Why| End(How::Stuck(w));
        let me = self.at;
        let feet = spot(me);
        let top = feet[1] + self.deep();
        let sword = [Item::DiamondSword, Item::IronSword, Item::StoneSword].into_iter().find(|&i| self.count(i) > 0).map(names::name);
        self.phase += 1;
        // most are one step, and then that's how it went
        let once = |a: Json| if phase == 0 { Act(a) } else {
            match &last {
                Some(Err(why)) => End(How::Stuck(failed(why))),
                _ => End(How::Done),
            }
        };
        match self.order.clone() {
            Order::Wait => if phase == 0 && self.act.is_some() { Act(act("halt")) } else { End(How::Done) },
            Order::Respawn => once(act("respawn")),
            Order::Go { x, z } | Order::Bridge { x, z } => {
                // straight up first, and if that doesn't work, along down there
                if phase == 0 && self.deep() > 4.0 && self.tries < 1 {
                    self.phase = 0;
                    self.tries += 1;
                    let (to, high) = self.up(top, last.is_some());
                    return Act(go(to, 3, high));
                }
                if phase == 0 {
                    return Act(go([x, 64.0, z], 2, ANY));
                }
                match last {
                    Some(Err(_)) if self.dim == Dim::End && self.count(Item::EndStone) + self.count(Item::Cobble) + self.count(Item::Netherrack) == 0 => stuck(Why::Lacks),
                    Some(Err(why)) => stuck(failed(&why)),
                    _ => End(How::Done),
                }
            }
            Order::Flee { x, z } => once(go([x, 64.0, z], 3, ANY)),
            Order::Down { deep } => once(go([me[0], top - deep, me[2]], 1, 1)),
            Order::Surface => {
                if phase > 0 {
                    return once(Json::Null);
                }
                let (to, high) = self.up(top, false);
                Act(go(to, if high > 2 { 3 } else { 1 }, high))
            }
            Order::GetOut => {
                if self.me.get("lava").is() || self.me.get("air").num().unwrap_or(300.0) < 200.0 && self.me.get("wet").is() {
                    self.phase = 0;
                    return Act(act("out"));
                }
                match phase {
                    0 if self.me.get("burns").is() && self.count(Item::WaterBucket) > 0 => {
                        self.spot = feet;
                        Act(act("use").with("what", "water_bucket").with("on", [feet[0], feet[1] - 1.0, feet[2]]).with("side", "up"))
                    }
                    1 if last == Some(Ok(())) => Act(act("use").with("what", "bucket").with("on", self.spot)),
                    _ => End(How::Done),
                }
            }
            Order::Hide => {
                let block = names::SOLID.iter().map(|b| (*b, self.me.get("bag").get(b).f() as u32)).filter(|b| b.1 >= 2).max_by_key(|b| b.1).map(|b| b.0);
                if phase == 0 && self.me.get("open").num() == Some(0.0) {
                    return End(How::Done);
                }
                if phase > 1 {
                    // at an edge there is nothing to put a wall against, and further down there always is
                    if last == Some(Err("noway".into())) && self.tries < 20 {
                        self.tries = 20;
                        self.phase = 1;
                        self.shaft = Some(feet);
                        return Act(go([me[0], feet[1] - 3.0, me[2]], 1, 0));
                    }
                    return match last {
                        Some(Err(why)) => stuck(if why == "out" { Why::Lacks } else { Why::Refused }),
                        _ => End(How::Done),
                    };
                }
                // straight down, the sky stays right above it. so what counts is how far it has come
                let sky = self.shaft().max(top);
                if sky - feet[1] < 2.5 && self.tries < 20 {
                    // by hand that takes more than one go
                    self.tries += 1;
                    self.phase = 1;
                    return if self.tries > 5 { stuck(Why::Refused) } else { Act(go([me[0], sky - 3.0, me[2]], 1, 0)) };
                }
                match block {
                    Some(b) => {
                        self.phase = 2;
                        Act(act("shut").with("what", b))
                    }
                    // there is always something around to close it with
                    None if self.tries < 10 => {
                        self.tries = 10;
                        self.phase = 1;
                        Act(act("mine").with("blocks", ["stone", "dirt", "grass_block", "deepslate", "netherrack", "end_stone", "sand", "sandstone"].map(Json::from).to_vec()).with("n", 6))
                    }
                    None => stuck(Why::Lacks),
                }
            }
            Order::Fetch { x, z } => {
                let there = |l: &&Lies| (l.at[0] - x).hypot(l.at[2] - z) < 10.0;
                // as long as it gets less it goes well
                let n = self.lies.iter().filter(there).count() as f64;
                if n > 0.0 && self.goal == 1 && n < self.spot[0] && phase < 150 {
                    self.tries = 0;
                }
                self.spot[0] = n;
                let lies = self.lies.iter().filter(there).min_by(|a, b| self.far(a.at).total_cmp(&self.far(b.at))).map(|l| l.at);
                if matches!(last, Some(Err(_))) {
                    return stuck(Why::NoWay);
                }
                match lies {
                    None if (x - me[0]).hypot(z - me[2]) > 6.0 && self.goal != 1 => {
                        self.tries += 1;
                        if self.tries > 3 { stuck(Why::NoWay) } else { Act(go([x, 64.0, z], 3, ANY)) }
                    }
                    None if self.goal == 1 => {
                        self.goal = 0;
                        End(How::Done)
                    }
                    None => stuck(Why::NoneSeen),
                    Some(_) if self.tries > 12 => {
                        self.goal = 0;
                        stuck(Why::Full)
                    }
                    Some(at) => {
                        self.goal = 1;
                        self.tries += 1;
                        if self.is_at(at) { Sleep(20) } else { Act(go(at, 1, 1)) }
                    }
                }
            }
            Order::Mine { what, n } => {
                let (blocks, of) = names::blocks(what);
                if phase == 0 {
                    let mut a = act("mine").with("blocks", blocks.iter().map(|b| Json::from(*b)).collect::<Vec<_>>()).with("n", n);
                    if let Some(of) = of {
                        a = a.with("of", of);
                    }
                    let mut off: Vec<Json> = vec![];
                    if what == Find::Bed {
                        // those of others, not the one it has put down
                        off.extend(self.own.iter().chain(&self.theirs).filter(|o| o.0 == self.dim && o.1 == Item::Bed).take(36).map(|o| around(o.2)));
                    }
                    if what == Find::Bed && me[1] > 52.0 {
                        // and none out of a trial chamber
                        off.push(Json::from(vec![Json::from([feet[0] - 400.0, -64.0, feet[2] - 400.0]), Json::from([feet[0] + 400.0, 49.0, feet[2] + 400.0])]));
                    }
                    off.extend(self.soaked.iter().filter(|p| self.far(**p) < 80.0).map(|p| Json::from(vec![Json::from([p[0] - 7.0, -64.0, p[2] - 7.0]), Json::from([p[0] + 7.0, p[1] + 3.0, p[2] + 7.0])])));
                    if what == Find::Logs {
                        let mut near = self.sunken.clone();
                        near.retain(|c| (c.0 as f64 * 16.0 + 8.0 - me[0]).hypot(c.1 as f64 * 16.0 + 8.0 - me[2]) < 160.0);
                        off.extend(near.iter().map(|c| Json::from(vec![Json::from([c.0 as f64 * 16.0, -64.0, c.1 as f64 * 16.0]), Json::from([c.0 as f64 * 16.0 + 15.0, 61.0, c.1 as f64 * 16.0 + 15.0])])));
                    }
                    off.truncate(60);
                    if !off.is_empty() {
                        a = a.with("off", off);
                    }
                    return Act(a);
                }
                if what == Find::Obsidian && matches!(last, Some(Err(_))) {
                    self.barren.append(&mut self.dark);
                    self.dug_in_vain = true;
                    self.obsidian = 0;
                }
                match last {
                    Some(Err(why)) if why == "noway" => stuck(if what != Find::Stone { Why::NoneSeen } else { Why::NoWay }),
                    Some(Err(why)) => stuck(failed(&why)),
                    _ => End(How::Done),
                }
            }
            Order::PickUp(item) => {
                let Some(at) = self.mine(item, 48.0) else { return stuck(Why::NoneSeen) };
                if phase == 0 {
                    let name = if item == Item::Bed { "#beds" } else { names::name(item) };
                    let mut a = act("mine").with("blocks", [name]).with("n", self.count(item) + 1);
                    let off: Vec<Json> = self.theirs.iter().filter(|o| o.0 == self.dim && o.1 == item && (o.2[0] - at[0]).abs().max((o.2[2] - at[2]).abs()) > 1.0).take(64).map(|o| around(o.2)).collect();
                    if !off.is_empty() {
                        a = a.with("off", off);
                    }
                    return Act(a);
                }
                match last {
                    Some(Err(why)) if why == "full" => stuck(Why::Full),
                    Some(Err(_)) => {
                        self.own.retain(|o| o.2 != at);
                        stuck(Why::NoneSeen)
                    }
                    _ => {
                        self.own.retain(|o| o.2 != at);
                        End(How::Done)
                    }
                }
            }
            Order::Place(item) => {
                if phase == 0 {
                    let Some(name) = self.holds(item).first().map(|h| h.0.clone()) else { return stuck(Why::Lacks) };
                    // the bot sees where there is room for it, and says where that was
                    self.put = None;
                    return Act(act("use").with("what", name));
                }
                match (last, self.put.take()) {
                    (_, Some(at)) => {
                        self.own.push((self.dim, item, at));
                        if matches!(item, Item::Chest | Item::Table) {
                            self.built.push((self.dim, Some(item), at));
                        }
                        End(How::Done)
                    }
                    (Some(Err(why)), _) if why == "out" => stuck(Why::Lacks),
                    _ => stuck(Why::Refused),
                }
            }
            Order::Craft { item, n } => self.craft(item, n, phase, last),
            Order::Smelt { item, n } => self.smelt(item, n, phase, last),
            Order::Eat(item) => {
                let Some(name) = self.holds(item).first().map(|h| h.0.clone()) else { return stuck(Why::Lacks) };
                once(act("eat").with("what", name))
            }
            Order::Wear(item) => once(act("wear").with("what", names::name(item))),
            Order::Drop { item, n } => {
                let mut left = n;
                let mut goods = Json::map();
                for (name, k) in self.holds(item) {
                    let k = k.min(left);
                    if k > 0 {
                        goods = goods.with(&name, k);
                        left -= k;
                    }
                }
                once(act("drop").with("goods", goods))
            }
            Order::Fight { id } => {
                if phase == 0 {
                    let mut a = act("hit").with("id", id);
                    if let Some(s) = sword {
                        a = a.with("with", s);
                    }
                    return Act(a);
                }
                match last {
                    Some(Err(why)) if why == "noway" => stuck(Why::NoWay),
                    _ => End(How::Done),
                }
            }
            Order::Ambush => {
                if self.roof.is_none_or(|r| (r[0] - me[0]).hypot(r[2] - me[2]) > 1.5) {
                    if phase > 0 {
                        return match last {
                            Some(Ok(())) => {
                                self.roof = Some([self.spot[0] + 0.5, me[1], self.spot[2] + 0.5]);
                                Sleep(1)
                            }
                            Some(Err(why)) if why == "out" => stuck(Why::Lacks),
                            _ => stuck(Why::Refused),
                        };
                    }
                    self.spot = feet;
                    let (a, b) = ([feet[0] - 1.0, feet[1], feet[2] - 1.0], [feet[0] + 1.0, feet[1] + 2.0, feet[2] + 1.0]);
                    return Act(act("build").with("file", if self.count(Item::Cobble) < 9 && self.count(Item::Netherrack) >= 9 { "roof-nether.schem" } else { "roof.schem" }).with("corner", a).with("area", [a, b]));
                }
                let next = self.alive.iter().filter(|a| a.what == "enderman").min_by(|a, b| self.far(a.at).total_cmp(&self.far(b.at)));
                match next {
                    Some(a) => {
                        let mut a = act("hit").with("id", a.id).with("stay", true);
                        if let Some(s) = sword {
                            a = a.with("with", s);
                        }
                        Act(a)
                    }
                    None => Sleep(10),
                }
            }
            Order::Hunt { wool } => {
                let good = |a: &&Alive| a.what == "sheep" || !wool && matches!(&*a.what, "cow" | "pig" | "mooshroom" | "chicken");
                // there is less on a chicken
                let far = |a: &Alive| self.far(a.at) + if a.what == "chicken" { 16.0 } else { 0.0 };
                match phase {
                    0 => {
                        let Some(a) = self.alive.iter().filter(good).min_by(|a, b| far(a).total_cmp(&far(b))) else { return stuck(Why::NoneSeen) };
                        let mut a = act("hit").with("id", a.id);
                        if let Some(s) = sword {
                            a = a.with("with", s);
                        }
                        Act(a)
                    }
                    1 if matches!(last, Some(Err(_))) => stuck(Why::NoWay),
                    1 => Sleep(12),
                    _ => {
                        let loot = self.lies.iter().filter(|l| self.far(l.at) < 8.0 && matches!(names::item(&l.what), Item::RawMeat | Item::Wool | Item::Feather)).min_by(|a, b| self.far(a.at).total_cmp(&self.far(b.at)));
                        match loot {
                            Some(l) if phase < 8 => if self.is_at(l.at) { Sleep(10) } else { Act(go(l.at, 1, 1)) },
                            Some(_) if self.me.get("bag").entries().len() >= 30 => stuck(Why::Full),
                            _ => End(How::Done),
                        }
                    }
                }
            }
            Order::Sleep | Order::SetSpawn => {
                let Some(at) = self.mine(Item::Bed, 48.0) else { return stuck(Why::NoneSeen) };
                if phase > 0
                    && let Some(Err(why)) = &last
                    && why == "noway"
                {
                    self.own.retain(|o| o.2 != at);
                    return stuck(Why::NoneSeen);
                }
                once(act("sleep").with("at", at))
            }
            Order::Put { goods } | Order::Take { goods } => {
                let put = matches!(self.order, Order::Put { .. });
                let Some(at) = self.mine(Item::Chest, 100.0) else { return stuck(Why::NoneSeen) };
                if phase == 0 {
                    if put {
                        // the bot is told what to keep
                        let mut keep = Json::map();
                        for (name, n) in self.me.get("bag").entries() {
                            let away = goods.iter().find(|g| g.0 == names::item(name)).map_or(0, |g| g.1);
                            let n = (n.f() as u32).saturating_sub(away);
                            if n > 0 {
                                keep = keep.with(name, n);
                            }
                        }
                        if self.crew {
                            keep = keep.with("*", 1);
                        }
                        return Act(act("put").with("chest", at).with("keep", keep));
                    }
                    let mut out = Json::map();
                    let holds: Vec<(String, u32)> = self.chest.iter().flat_map(|c| c.1.entries()).map(|e| (e.0.clone(), e.1.f() as u32)).collect();
                    for (item, n) in goods {
                        let mut left = n;
                        for (name, k) in holds.iter().filter(|h| names::item(&h.0) == item) {
                            let k = (*k).min(left);
                            if k > 0 {
                                out = out.with(name, k);
                                left -= k;
                            }
                        }
                    }
                    return Act(act("take").with("chest", at).with("goods", out));
                }
                match last {
                    Some(Err(why)) if why == "noway" => {
                        self.own.retain(|o| o.2 != at);
                        stuck(Why::NoneSeen)
                    }
                    Some(Err(why)) => stuck(failed(&why)),
                    // tools and food stay with the bot whatever it is told
                    _ if put && !self.crew && goods.iter().any(|g| crate::world::hands::gear(g.0)) => stuck(Why::Full),
                    _ => End(How::Done),
                }
            }
            Order::FillBucket => {
                if self.count(Item::Bucket) == 0 && phase == 0 {
                    return stuck(Why::Lacks);
                }
                match phase {
                    0 if let Some(at) = self.spilt() => {
                        self.spot = at;
                        self.phase = 2;
                        Act(act("use").with("what", "bucket").with("on", at))
                    }
                    0 => Ask(&["water[level=0]"]),
                    // a lake deep down in the mountain is not worth the way: with every full bag it would come up again
                    1 => match self.nearest("water[level=0]").filter(|p| (p[1] - me[1]).abs() < 24.0) {
                        Some(at) => {
                            self.spot = at;
                            Act(act("use").with("what", "bucket").with("on", at))
                        }
                        None => stuck(Why::NoneSeen),
                    },
                    _ => match last {
                        Some(Err(why)) => {
                            self.hopeless.push((self.dim, self.spot));
                            stuck(failed(&why))
                        }
                        _ => End(How::Done),
                    },
                }
            }
            Order::Pour { n } => match phase % 5 {
                0 => Ask(&["lava[level=0]", "obsidian"]),
                1 => {
                    self.tries += 1;
                    let there: Vec<Place> = self.exact.get("obsidian").cloned().unwrap_or_default();
                    if std::mem::take(&mut self.dug_in_vain) {
                        self.duds.extend(there.iter().copied());
                    }
                    let made = there.iter().filter(|p| !self.duds.contains(p)).count() as u32;
                    self.obsidian = self.obsidian.max(made);
                    if made > 0 {
                        self.barren.clear();
                    }
                    // nothing came of the last water: there is a wall between, or it ran off somewhere else
                    if self.poured.take().is_some_and(|before| made <= before) {
                        self.dry.push((self.dim, self.spot));
                    }
                    let enough = if made > 0 { End(How::Done) } else { stuck(Why::NoWay) };
                    if made >= n || self.tries > 20 {
                        return enough;
                    }
                    if self.nearest("lava[level=0]").is_none() {
                        return if made > 0 { End(How::Done) } else { stuck(Why::NoneSeen) };
                    }
                    if self.count(Item::WaterBucket) == 0 {
                        return stuck(Why::Lacks);
                    }
                    let Some(shore) = self.shore(feet) else {
                        let all = self.exact.get("lava[level=0]").cloned().unwrap_or_default();
                        self.hopeless.extend(all.into_iter().map(|l| (self.dim, l)));
                        return enough;
                    };
                    self.spot = shore;
                    self.poured = Some(made);
                    Act(act("use").with("what", "water_bucket").with("on", self.spot).with("side", "up"))
                }
                2 => match last {
                    Some(Err(why)) => {
                        self.poured = None;
                        // the shore is long, and somewhere it is open
                        if why == "noway" {
                            self.dry.push((self.dim, self.spot));
                            self.phase = 0;
                            return Sleep(2);
                        }
                        stuck(failed(&why))
                    }
                    _ => Sleep(40),
                },
                3 => Act(act("use").with("what", "bucket").with("on", [self.spot[0], self.spot[1] + 1.0, self.spot[2]])),
                _ => Sleep(2),
            },
            Order::BuildPortal => {
                if phase == 0 {
                    if self.count(Item::Obsidian) < 10 {
                        return stuck(Why::Lacks);
                    }
                    let c = [feet[0] + 2.0, feet[1], feet[2] + 2.0];
                    self.spot = c;
                    return Act(act("build").with("file", "portal.schem").with("corner", c).with("area", [c, [c[0] + 3.0, c[1] + 4.0, c[2]]]));
                }
                match last {
                    Some(Err(why)) => stuck(if why == "out" { Why::Lacks } else { Why::Refused }),
                    _ => {
                        let at = [self.spot[0] + 1.0, self.spot[1] + 1.0, self.spot[2]];
                        self.portals.push((self.dim, at));
                        self.built.push((self.dim, None, at));
                        End(How::Done)
                    }
                }
            }
            Order::LightPortal => {
                let Some(at) = self.cold() else { return if phase > 0 { End(How::Done) } else { stuck(Why::NoneSeen) } };
                match phase {
                    0 => Act(act("use").with("what", "flint_and_steel").with("on", [at[0], at[1] - 1.0, at[2]]).with("side", "up")),
                    _ => match last {
                        Some(Err(why)) if why == "nothing" => {
                            self.portals.retain(|p| p.1 != at);
                            stuck(Why::NoneSeen)
                        }
                        Some(Err(why)) => stuck(failed(&why)),
                        _ => {
                            self.burning_portals.push((self.dim, at));
                            End(How::Done)
                        }
                    },
                }
            }
            Order::Enter(gate) => {
                if phase > 0 {
                    return match last {
                        Some(Ok(())) => End(How::Done),
                        _ => {
                            self.burning_portals.clear();
                            stuck(Why::NoneSeen)
                        }
                    };
                }
                let to = match gate {
                    Gate::Nether => self.burning_portals.iter().filter(|p| p.0 == self.dim).map(|p| p.1).min_by(|a, b| self.far(*a).total_cmp(&self.far(*b))),
                    Gate::End => self.end_portal,
                    Gate::Gateway => None,
                };
                match to {
                    Some(to) => Act(act("step").with("to", to)),
                    None => stuck(Why::NoneSeen),
                }
            }
            // four times out of five it comes down again, a dozen blocks away
            Order::ThrowEye => match phase {
                0 => Act(act("throw").with("what", "ender_eye")),
                1 => match last {
                    Some(Err(why)) => stuck(failed(&why)),
                    _ => Sleep(60),
                },
                2 => match self.lies.iter().find(|l| l.what == "ender_eye" && self.far(l.at) < 40.0) {
                    Some(l) => Act(go(l.at, 1, 2)),
                    None => End(How::Done),
                },
                _ => End(How::Done),
            },
            Order::FillFrames => {
                const FRAME: &str = "end_portal_frame[eye=false]";
                match phase % 2 {
                    0 if self.tries > 60 => stuck(Why::NoWay),
                    0 => Ask(&[FRAME, "end_portal"]),
                    _ => {
                        self.tries += 1;
                        if let Some(p) = self.exact.get("end_portal").and_then(|e| e.first().copied()) {
                            self.chunks("end_portal", &Json::from(vec![Json::from([p[0], p[1], p[2], 9.0])]));
                            return End(How::Done);
                        }
                        let Some(at) = self.nearest(FRAME) else { return stuck(Why::NoneSeen) };
                        if self.count(Item::Eye) == 0 {
                            return stuck(Why::Lacks);
                        }
                        if self.far(at) > 6.0 || (self.at[1] - at[1]).abs() > 4.0 {
                            if matches!(last, Some(Err(_))) {
                                return stuck(Why::NoWay);
                            }
                            return Act(go(at, 4, 3));
                        }
                        Act(act("use").with("what", "ender_eye").with("on", at))
                    }
                }
            }
            Order::TakeElytra => {
                if self.count(Item::Elytra) > 0 {
                    return End(How::Done);
                }
                self.tries += 1;
                if self.tries > 12 {
                    return stuck(Why::NoneSeen);
                }
                if let Some(Err(why)) = &last {
                    let none = self.count(Item::EndStone) + self.count(Item::Cobble) + self.count(Item::Netherrack) == 0;
                    return stuck(if none { Why::Lacks } else { failed(why) });
                }
                if let Some(l) = self.lies.iter().find(|l| l.what == "elytra") {
                    return if self.is_at(l.at) { Sleep(10) } else { Act(go(l.at, 1, 1)) };
                }
                if let Some(&(id, at)) = self.frames.first() {
                    return if self.spot == at { Act(act("hit").with("id", id)) } else {
                        self.spot = at;
                        Act(go([at[0], at[1] - 1.0, at[2]], 3, 2))
                    };
                }
                let ship = self.known.iter().filter(|(k, v)| k.0 == Dim::End && k.1 == Spot::Ship && v.0 > 0).map(|(k, _)| [k.2 as f64 * 16.0 + 8.0, 64.0, k.3 as f64 * 16.0 + 8.0]).min_by(|a, b| self.far(*a).total_cmp(&self.far(*b)));
                match ship {
                    Some(s) if self.far(s) > 12.0 => Act(go(s, 6, ANY)),
                    _ => stuck(Why::NoneSeen),
                }
            }
            Order::Jump => {
                // Baritone doesn't walk off an edge. the endermen do it too, if one looks at them
                self.phase = 0;
                match self.alive.iter().filter(|a| a.what == "enderman" && self.far(a.at) < 60.0).min_by(|a, b| self.far(a.at).total_cmp(&self.far(b.at))) {
                    Some(a) if last.is_none() => Act(act("hit").with("id", a.id).with("stay", true)),
                    _ => Sleep(20),
                }
            }
            Order::FightDragon => stuck(Why::Refused),
        }
    }

    fn nearest(&self, name: &str) -> Option<Place> {
        // up and down it has to dig
        let cost = |p: &Place| self.far(*p) + 3.0 * (p[1] - self.at[1]).abs() + if self.hopeless.contains(&(self.dim, *p)) { 1e4 } else { 0.0 };
        self.exact.get(name)?.iter().copied().filter(|p| cost(p) < 1e4).min_by(|a, b| cost(a).total_cmp(&cost(b)))
    }

    /// Where to pour water so that it runs over the lava: on the ground beside it, the nearest that hasn't been tried in vain. Every third time
    /// it is the ground it stands on, when the lava is right there
    fn shore(&self, feet: Place) -> Option<Place> {
        let lava = self.exact.get("lava[level=0]")?;
        let tried = |p: &Place| self.dry.contains(&(self.dim, *p));
        let own = [feet[0], feet[1] - 1.0, feet[2]];
        let beside = |p: &Place| (p[0] + 0.5 - self.at[0]).hypot(p[2] + 0.5 - self.at[2]) < 3.0 && (-1.5..0.5).contains(&(p[1] - feet[1]));
        if self.tries % 3 == 0 && !tried(&own) && lava.iter().any(beside) {
            return Some(own);
        }
        let cost = |p: &Place| self.far([p[0] + 0.5, p[1], p[2] + 0.5]) + 3.0 * (p[1] + 1.0 - self.at[1]).abs();
        // only the lava on top has a shore
        let top = lava.iter().filter(|l| !self.hopeless.contains(&(self.dim, **l)) && !lava.contains(&[l[0], l[1] + 1.0, l[2]]));
        let around = top.flat_map(|l| [[1.0, 0.0], [-1.0, 0.0], [0.0, 1.0], [0.0, -1.0]].map(|d| [l[0] + d[0], l[1], l[2] + d[1]]));
        around.filter(|p| !lava.contains(p) && !tried(p)).min_by(|a, b| cost(a).total_cmp(&cost(b)))
    }

    fn named(&self, name: &str) -> u32 {
        self.me.get("bag").get(name).f() as u32
    }

    /// Whether the furnace that it only fills has all of it and burns. While it clicks, the rest of the stack is out of the bag as well, so
    /// the number is right only in the end
    fn is_filled(&mut self) -> bool {
        let (now, me) = (self.now, self.me_at);
        let Some(c) = self.cook.as_ref().filter(|c| c.leaves) else { return false };
        let (all, coal) = (self.named(&c.oven.from) + c.oven.n == c.raw, self.named("coal") + 1 == c.coal);
        let c = self.cook.as_mut().unwrap();
        c.inside = c.inside.filter(|_| all).or(all.then_some(now));
        // still warm from the last time, it takes no coal
        c.inside.is_some_and(|t| me > t + if coal { 5 } else { 40 })
    }

    /// What is gone from the bag and hasn't come back as something else is still in there
    fn leave_oven(&mut self) {
        let Some(c) = self.cook.take() else { return };
        let mut o = c.oven;
        let before = self.ovens.iter().position(|k| k.dim == o.dim && k.at == o.at).map_or(0, |i| self.ovens.swap_remove(i).n);
        o.n = (before + c.raw + c.made).saturating_sub(self.named(&o.from) + self.named(&o.make));
        o.due = self.now + 200 * o.n as i64;
        if o.n > 0 {
            self.ovens.push(o);
        }
    }

    /// In as many furnaces as stand here and there is coal for. One piece does eight, and while the bot is away nobody puts in the next
    fn smelt(&mut self, item: Item, n: u32, phase: u32, last: Option<Result<(), String>>) -> Next {
        let stuck = |w: Why| Next::End(How::Stuck(w));
        let Some(r) = recipe(item) else { return stuck(Why::Refused) };
        if phase == 0 {
            self.goal = self.count(item) + n;
        }
        let was = self.cook.as_ref().map(|c| (c.oven.dim, c.oven.at));
        self.leave_oven();
        if let (Some(Err(why)), Some(was)) = (&last, was) {
            // whatever it was, there is no more to be had from that one
            self.ovens.retain(|o| (o.dim, o.at) != was);
            match &**why {
                "out" => self.tries += (self.tries < 6) as u32,
                "noway" => {
                    self.own.retain(|o| (o.0, o.2) != was);
                    return stuck(Why::NoWay);
                }
                why => return stuck(if why == "full" { Why::Full } else { Why::Refused }),
            }
        }
        let have = self.count(item);
        let mut full: Vec<Oven> = self.ovens.iter().filter(|o| o.dim == self.dim && self.far(o.at) < 48.0 && names::item(&o.make) == item).cloned().collect();
        full.sort_by_key(|o| o.due);
        if have >= self.goal && full.is_empty() {
            return Next::End(How::Done);
        }
        let mut empty: Vec<Place> = self
            .own
            .iter()
            .filter(|o| o.0 == self.dim && o.1 == Item::Furnace && self.far(o.2) < 8.0 && (o.2[1] - self.at[1]).abs() < 4.0)
            .map(|o| o.2)
            .filter(|p| !self.ovens.iter().any(|o| o.dim == self.dim && o.at == *p))
            .collect();
        empty.sort_by(|a, b| self.far(*a).total_cmp(&self.far(*b)));
        let left = self.goal.saturating_sub(have + full.iter().map(|o| o.n).sum::<u32>());
        let raw = self.holds(r.from[0].0).into_iter().max_by_key(|h| h.1).filter(|_| left > 0);
        let coal = self.named("coal");
        let fuel = [Item::Coal, Item::Planks, Item::Log].into_iter().flat_map(|i| self.holds(i)).map(|h| h.0).nth(self.tries as usize);
        let soon = full.first().is_some_and(|o| o.due < self.now + 60);
        let (oven, k, leaves) = match (raw, full.first()) {
            // several at once, or one more while the others burn
            (Some((from, has)), _) if !soon && coal > 1 && !empty.is_empty() && (!full.is_empty() || empty.len() > 1 && left > 1) => {
                let each = left.div_ceil(coal.min(empty.len() as u32)).min(8).min(has);
                (Oven { dim: self.dim, at: empty[0], make: String::new(), from, n: each, due: 0 }, each, true)
            }
            // the one that was filled first
            (_, Some(o)) => (o.clone(), o.n, false),
            (Some((from, has)), None) => {
                let Some(at) = self.mine(Item::Furnace, 48.0) else { return stuck(Why::NoneSeen) };
                (Oven { dim: self.dim, at, make: String::new(), from, n: left.min(has), due: 0 }, left.min(has), false)
            }
            (None, None) => return if phase > 1 { Next::End(How::Done) } else { stuck(Why::Lacks) },
        };
        let Some(fuel) = fuel.or(full.first().map(|_| "coal".into())) else { return stuck(Why::Lacks) };
        // each kind of meat becomes its own kind of food, and the bot counts by name
        let make = match &*oven.from {
            raw @ ("beef" | "porkchop" | "mutton" | "chicken") => format!("cooked_{raw}"),
            _ => names::name(item).into(),
        };
        let (raw, made) = (self.named(&oven.from), self.named(&make));
        let a = act("smelt").with("make", &*make).with("n", made + k).with("from", &*oven.from).with("fuel", &*fuel).with("at", oven.at);
        self.cook = Some(Cook { oven: Oven { make, ..oven }, raw, made, coal, leaves, inside: None });
        Next::Act(a)
    }

    fn craft(&mut self, item: Item, n: u32, phase: u32, last: Option<Result<(), String>>) -> Next {
        let stuck = |w: Why| Next::End(How::Stuck(w));
        if phase == 0 {
            self.goal = self.count(item) + n;
        }
        if self.count(item) >= self.goal {
            return Next::End(How::Done);
        }
        if let Some(Err(why)) = last {
            if why == "noway"
                && let Some(at) = self.mine(Item::Table, 48.0)
            {
                self.own.retain(|o| o.2 != at); // it isn't there any more, or behind a wall. another one is quickly made
            }
            return stuck(match &*why {
                "out" => Why::Lacks,
                "full" => Why::Full,
                "noway" => Why::NoneSeen,
                _ => Why::Refused,
            });
        }
        if phase > 12 {
            return stuck(Why::Refused);
        }
        let Some(r) = recipe(item).filter(|r| r.at != At::Furnace) else { return stuck(Why::Refused) };
        let missing = self.goal - self.count(item);
        let make = |name: &str, n: u32, grid: Vec<String>, at: Option<Place>| {
            let mut a = act("craft").with("make", name).with("n", n).with("grid", grid);
            if let Some(at) = at {
                a = a.with("at", at);
            }
            Next::Act(a)
        };
        let table = self.mine(Item::Table, 48.0);
        if r.at == At::Table && table.is_none() {
            return stuck(Why::NoneSeen);
        }
        let table = table.filter(|_| r.at == At::Table);
        match item {
            Item::Planks => {
                // each kind of log makes its own planks
                let Some((log, logs)) = self.holds(Item::Log).into_iter().max_by_key(|h| h.1) else { return stuck(Why::Lacks) };
                let planks = log.trim_start_matches("stripped_").replace("_log", "_planks");
                let have = self.holds(Item::Planks).into_iter().find(|h| h.0 == planks).map_or(0, |h| h.1);
                let mut grid = names::grid(item);
                grid[0] = log;
                make(&planks, have + missing.min(4 * logs), grid, None)
            }
            Item::Bread => {
                let wheat = self.me.get("bag").get("wheat").f() as u32;
                let hay = self.count(Item::Hay);
                if wheat < 3 * missing && hay > 0 {
                    let grid = ["hay_block", "", "", ""].map(String::from).to_vec();
                    return make("wheat", wheat + 9 * (3 * missing - wheat).div_ceil(9).min(hay), grid, None);
                }
                if wheat < 3 {
                    return stuck(Why::Lacks);
                }
                let grid = ["wheat", "wheat", "wheat", "", "", "", "", "", ""].map(String::from).to_vec();
                make("bread", self.count(item) + missing.min(wheat / 3), grid, table)
            }
            _ => make(names::name(item), self.goal, names::grid(item), table),
        }
    }
}
