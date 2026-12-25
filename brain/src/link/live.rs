//! The brain with a real game at the other end: it waits for one bot to connect, as LINK.md has it, and plays until it has the elytra.
//! It goes by the bot's own count of ticks and never by a clock, so it stops when the game stops.

use super::json::Json;
use super::talker::Talker;
use crate::brain::{Brain, Policy};
use crate::order::Order;
use crate::play::Mark;
use crate::sight::{Dim, How, Sight};
use crate::things::Item;
use std::collections::{BTreeMap, BTreeSet, VecDeque};
use std::fs::{File, OpenOptions};
use std::io::{BufRead, BufReader, Write};
use std::net::TcpListener;
use std::time::Instant;

pub struct Live {
    pub port: u16,
    pub hours: f64,
    /// A folder for what happened: `story.log`, `trace.tsv` with a line a second, and the last lines before anything went wrong
    pub out: Option<String>,
}

/// Lines of both sides to keep for looking back, about a minute
const BACK: usize = 1500;
/// So many looks back are enough to read
const LOOKS: u32 = 80;

struct Notes {
    dir: Option<std::path::PathBuf>,
    story: Option<File>,
    trace: Option<File>,
    hurts: Option<File>,
    back: VecDeque<String>,
    looks: u32,
    looked: BTreeMap<String, u32>,
}

impl Notes {
    fn new(dir: Option<&String>) -> std::io::Result<Notes> {
        let dir = dir.map(std::path::PathBuf::from);
        if let Some(d) = &dir {
            std::fs::create_dir_all(d)?;
        }
        let open = |name: &str| dir.as_ref().map(|d| OpenOptions::new().create(true).append(true).open(d.join(name))).transpose();
        Ok(Notes { story: open("story.log")?, trace: open("trace.tsv")?, hurts: open("hurt.tsv")?, dir, back: VecDeque::new(), looks: 0, looked: BTreeMap::new() })
    }

    fn say(&mut self, text: &str) {
        let line = format!("{} {text}", wall());
        println!("{line}");
        if let Some(f) = &mut self.story {
            let _ = writeln!(f, "{line}");
        }
    }

    /// The time, how much, what was left, where, the order, what it was doing, how fast it fell, and what was around it
    fn hurt(&mut self, line: &str) {
        if let Some(f) = &mut self.hurts {
            let _ = writeln!(f, "{line}");
        }
    }

    fn keep(&mut self, from: char, line: &str) {
        self.back.push_back(format!("{from} {line}"));
        if self.back.len() > BACK {
            self.back.pop_front();
        }
    }

    /// Writes down the last lines. The same trouble a few times over is enough
    fn look_back(&mut self, clock: &str, why: &str) {
        let n = self.looked.entry(why.into()).or_default();
        *n += 1;
        if *n > 6 && !why.starts_with("died") || self.looks >= LOOKS {
            return;
        }
        self.looks += 1;
        if let Some(d) = &self.dir {
            let name = format!("back-{}-{}.log", clock.replace(':', ""), why.replace(|c: char| !c.is_ascii_alphanumeric(), "_"));
            let _ = std::fs::write(d.join(name), self.back.iter().map(|l| l.as_str()).collect::<Vec<_>>().join("\n"));
        }
    }
}

/// The time of day, as the server's log has it
fn wall() -> String {
    let s = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_secs());
    format!("[{:02}:{:02}:{:02}]", s / 3600 % 24, s / 60 % 60, s % 60)
}

/// What it has got so far, as far as its bag shows it
fn marks(s: &Sight, brain: &Brain) -> Vec<Mark> {
    let has = |i: Item| s.bag.has(i) || s.wears(i);
    let mut all = Vec::new();
    let mut add = |yes: bool, m: Mark| {
        if yes {
            all.push(m);
        }
    };
    add(has(Item::Log) || has(Item::Planks), Mark::Wood);
    add(has(Item::StonePick), Mark::StonePick);
    add(has(Item::Meat) || has(Item::Bread), Mark::Food);
    add(has(Item::Iron), Mark::Iron);
    add(s.armour() >= 13.0, Mark::Armour);
    add(has(Item::Diamond), Mark::Diamond);
    add(has(Item::Obsidian), Mark::Obsidian);
    add(s.dim == Dim::Nether, Mark::Nether);
    add(has(Item::BlazeRod), Mark::Rod);
    add(has(Item::Pearl), Mark::Pearl);
    add(s.bag.count(Item::Eye) >= 11, Mark::Eyes);
    add(brain.mem.missing_eyes.is_some(), Mark::Stronghold);
    add(s.dim == Dim::End, Mark::End);
    add(s.dim == Dim::End && s.x.hypot(s.z) > 1000.0, Mark::OuterIslands);
    add(s.dim == Dim::End && brain.mem.any(Dim::End, crate::sight::Spot::Ship), Mark::Ship);
    add(has(Item::Elytra), Mark::Elytra);
    all
}

/// Whether it has got the elytra
pub fn run(live: &Live) -> std::io::Result<bool> {
    // only this computer: whoever can talk to the brain can talk to the bot
    let door = TcpListener::bind(("127.0.0.1", live.port))?;
    let mut notes = Notes::new(live.out.as_ref())?;
    let mut brain = Brain::new(Policy::default());
    // where its portal is in the Nether, when another brain went in
    if let Some(at) = std::fs::read_to_string("home").ok() {
        let at: Vec<f64> = at.split_whitespace().filter_map(|v| v.parse().ok()).collect();
        if let [x, z, ..] = at[..] {
            brain.mem.nether_portal = Some((x, z));
        }
        // and where the eyes that it threw said that the stronghold is
        if let [_, _, x, z] = at[..] {
            brain.mem.rays = vec![(x - 1000.0, z, 0.0), (x, z - 1000.0, std::f64::consts::FRAC_PI_2)];
        }
    }
    let mut talker = Talker::new("");
    let mut now: Option<i64> = None;
    let (mut ticks, mut deaths, mut dead) = (0i64, 0, false);
    let mut last = Order::Wait;
    let mut did = String::new();
    let mut got: BTreeSet<Mark> = BTreeSet::new();
    let mut held = [0; 3];
    let (mut hp_before, mut v_before, mut last_dim) = (0.0, 0.0f64, Dim::Overworld);
    // how long it has been in the same place with the same things
    let mut still = (0i64, String::new());
    notes.say(&format!("waiting for a bot on 127.0.0.1:{}", live.port));
    loop {
        let (link, _) = door.accept()?;
        link.set_nodelay(true)?;
        let mut to = link.try_clone()?;
        talker.greeted = false;
        notes.say("a bot has connected");
        for line in BufReader::new(link).lines() {
            let Ok(line) = line else { break };
            notes.keep('<', &line);
            let mut out: Vec<String> = Vec::new();
            if let Some(m) = Json::read(&line) {
                match m.get("k").text() {
                    Some("hello") => out.push(Json::map().with("k", "welcome").with("v", 1).with("bot", m.get("bot").text().unwrap_or("")).to_string()),
                    Some("state") => {
                        let t = m.get("t").f() as i64;
                        // another server counts from somewhere else, and nobody has to catch up with a long pause
                        let from = now.filter(|&n| n < t && t - n <= 20).unwrap_or(t - 1);
                        if now.is_none_or(|n| t > n) {
                            now = Some(t);
                        }
                        for k in from + 1..=t {
                            ticks += 1;
                            talker.tick(k);
                            if k % 5 == 0 && talker.greeted {
                                let sight = talker.sight();
                                for m in marks(&sight, &brain) {
                                    if got.insert(m) {
                                        notes.say(&format!("{} MARK {} at {:.0} {:.0}, {deaths} deaths", clock(ticks), m.words(), sight.x, sight.z));
                                    }
                                }
                                let holds = [Item::BlazeRod, Item::Pearl, Item::Eye].map(|i| sight.bag.count(i));
                                if holds != held {
                                    notes.say(&format!("{} HAS {} blaze rods, {} pearls, {} eyes", clock(ticks), holds[0], holds[1], holds[2]));
                                    held = holds;
                                }
                                if sight.bag.has(Item::Elytra) {
                                    notes.say(&format!("{} it has the elytra, after {deaths} deaths", clock(ticks)));
                                    return Ok(true);
                                }
                                let how = sight.how;
                                last_dim = sight.dim;
                                let order = brain.think(&sight);
                                if order != last {
                                    if let How::Stuck(w) = how {
                                        notes.say(&format!("{} STUCK {w:?} {}, {}", clock(ticks), last.words(), talker.said()));
                                        notes.look_back(&clock(ticks), &format!("stuck {w:?} {}", last.kind()));
                                    }
                                    notes.say(&format!("{} {:?} {:.0} {:.0} -{:.0} hp {:.0} food {:.0} | {} ({})", clock(ticks), sight.dim, sight.x, sight.z, sight.deep, sight.hp, sight.food, order.words(), brain.why));
                                }
                                talker.set(&order);
                                last = order;
                                let doing = talker.doing();
                                if doing != did && !doing.is_empty() {
                                    notes.say(&format!("{}     {doing}", clock(ticks)));
                                }
                                did = doing;
                                if k % 20 == 0 {
                                    let here = format!("{:?} {:.0} {:.0} {:.0} {:?}", sight.dim, sight.x / 2.0, sight.z / 2.0, sight.deep / 2.0, sight.bag.list());
                                    if here != still.1 || sight.shut_in {
                                        still = (ticks, here);
                                    } else if ticks - still.0 == 1200 || (ticks - still.0) % 6000 == 0 && ticks > still.0 {
                                        notes.say(&format!("{} STILL for {} s: {} {did}", clock(ticks), (ticks - still.0) / 20, last.words()));
                                        notes.look_back(&clock(ticks), &format!("still {}", last.kind()));
                                    }
                                    if let Some(f) = &mut notes.trace {
                                        let mobs = sight.mobs.iter().map(|m| format!("{:?}#{}{}{:.0}", m.kind, m.id, if m.angry { '!' } else { ':' }, sight.far(m.x, m.z))).collect::<Vec<_>>().join(" ");
                                        let _ = writeln!(f, "{}\t{}\t{:?}\t{:.1}\t{:.1}\t{:.1}\t{:.0}\t{:.1}\t{:.0}\t{:.0}\t{:.0}\t{}\t{}\t{mobs}", ticks / 20, wall(), sight.dim, sight.x, m.get("p").spot().map_or(0.0, |p| p[1]), sight.z, sight.deep, sight.hp, sight.food, sight.armour(), sight.day, sight.shut_in as u8, last.kind());
                                    }
                                }
                            }
                        }
                        let now_dead = m.get("hp").f() <= 0.0;
                        let hp = m.get("hp").f();
                        if hp < hp_before - 0.4 {
                            // who it was the game doesn't say, so this says who was there
                            let v = m.get("v").spot().map_or(0.0, |v| v[1]);
                            notes.hurt(&format!("{}\t{:.1}\t{:.1}\t{:?}\t{}\t{}\t{:.0}\t{}", clock(ticks), hp_before - hp, hp.max(0.0), last_dim, last.kind(), talker.doing_kind(), v_before.min(v) * 20.0, talker.around_it()));
                        }
                        (hp_before, v_before) = (hp, m.get("v").spot().map_or(0.0, |v| v[1]));
                        if now_dead && !dead {
                            deaths += 1;
                            notes.say(&format!("{} DIED, number {deaths}, while: {} ({})", clock(ticks), last.words(), brain.why));
                            notes.look_back(&clock(ticks), &format!("died {deaths}"));
                        }
                        dead = now_dead;
                    }
                    _ => {}
                }
            }
            talker.hear(&line);
            for f in std::mem::take(&mut talker.faults) {
                notes.say(&format!("{} FAULT {f}", clock(ticks)));
            }
            out.extend(talker.lines());
            for l in out {
                notes.keep('>', &l);
                if writeln!(to, "{l}").is_err() {
                    break;
                }
            }
            if ticks as f64 >= live.hours * 72_000.0 {
                notes.say(&format!("{} time is up, after {deaths} deaths", clock(ticks)));
                return Ok(false);
            }
        }
        notes.say(&format!("{} the bot is gone, waiting for it", clock(ticks)));
    }
}

fn clock(ticks: i64) -> String {
    let s = ticks / 20;
    format!("{}:{:02}:{:02}", s / 3600, s / 60 % 60, s % 60)
}

/// For trying it without a game: `joint` in place of the bot, at the other end of a real connection
pub struct Remote {
    to: std::net::TcpStream,
    from: std::sync::mpsc::Receiver<String>,
    seen: Instant,
}

impl Remote {
    pub fn open(address: &str) -> std::io::Result<Remote> {
        let to = std::net::TcpStream::connect(address)?;
        to.set_nodelay(true)?;
        let (tell, from) = std::sync::mpsc::channel();
        let read = BufReader::new(to.try_clone()?);
        std::thread::spawn(move || {
            for l in read.lines().map_while(Result::ok) {
                if tell.send(l).is_err() {
                    break;
                }
            }
        });
        Ok(Remote { to, from, seen: Instant::now() })
    }

    /// One tick: what the bot has said goes out, and what has come is returned. It takes a moment, so that answers come in time
    pub fn tick(&mut self, said: Vec<String>) -> Result<Vec<String>, String> {
        for l in said {
            writeln!(self.to, "{l}").map_err(|e| e.to_string())?;
        }
        std::thread::sleep(std::time::Duration::from_micros(400));
        let mut heard = Vec::new();
        loop {
            match self.from.try_recv() {
                Ok(l) => {
                    self.seen = Instant::now();
                    heard.push(l);
                }
                Err(std::sync::mpsc::TryRecvError::Empty) => return if self.seen.elapsed().as_secs() > 20 { Err("no word for 20 seconds".into()) } else { Ok(heard) },
                Err(_) => return Err("it's gone".into()),
            }
        }
    }
}
