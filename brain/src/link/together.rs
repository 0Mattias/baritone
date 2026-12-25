//! The crew with a real game at the other end. Each bot connects by itself, as LINK.md has it, and is heard as it comes: a bot thinks on its
//! own ticks, with what the others have said until then. So a slow game holds up nobody else.

use super::json::Json;
use super::live::{Notes, clock, marks, wall};
use super::talker::Talker;
use crate::brain::Policy;
use crate::crew::Crew;
use crate::order::Order;
use crate::play::Mark;
use crate::sight::{Dim, How};
use crate::things::Item;
use std::collections::{BTreeMap, BTreeSet};
use std::io::{BufRead, BufReader, Write};
use std::net::{TcpListener, TcpStream};
use std::path::Path;
use std::sync::mpsc::{Sender, channel};

pub struct Setup {
    pub port: u16,
    pub hours: f64,
    /// A folder. `crew.log` is about all of them, and each bot has a folder of its own in it with what `live` writes
    pub out: String,
    pub bots: usize,
}

enum Heard {
    Open(TcpStream),
    Line(String),
    Gone,
}

struct One {
    name: String,
    link: Option<(u32, TcpStream)>,
    talker: Talker,
    notes: Notes,
    now: Option<i64>,
    ticks: i64,
    deaths: u32,
    dead: bool,
    last: Order,
    did: String,
    got: BTreeSet<Mark>,
    hp: f64,
    v: f64,
    dim: Dim,
    still: (i64, String),
}

fn listen(n: u32, link: TcpStream, tell: Sender<(u32, Heard)>) {
    std::thread::spawn(move || {
        if let Ok(to) = link.try_clone() {
            let _ = tell.send((n, Heard::Open(to)));
            for line in BufReader::new(link).lines().map_while(Result::ok) {
                if tell.send((n, Heard::Line(line))).is_err() {
                    return;
                }
            }
        }
        let _ = tell.send((n, Heard::Gone));
    });
}

/// Whether one of them has the elytra
pub fn run(setup: &Setup) -> std::io::Result<bool> {
    // only this computer: whoever can talk to the brain can talk to the bots
    let door = TcpListener::bind(("127.0.0.1", setup.port))?;
    let out = Path::new(&setup.out);
    let mut all_notes = Notes::new(Some(&setup.out))?;
    let mut crew = Crew::new(setup.bots, Policy::default());
    let mut all: Vec<One> = Vec::new();
    for i in 0..setup.bots {
        let name = format!("Bot{}", i + 1);
        let dir = out.join(&name).to_string_lossy().into_owned();
        let mut talker = Talker::new("");
        talker.crew = setup.bots > 1;
        all.push(One {
            name,
            link: None,
            talker,
            notes: Notes::new(Some(&dir))?,
            now: None,
            ticks: 0,
            deaths: 0,
            dead: false,
            last: Order::Wait,
            did: String::new(),
            got: BTreeSet::new(),
            hp: 0.0,
            v: 0.0,
            dim: Dim::Overworld,
            still: (0, String::new()),
        });
    }
    let (tell, heard) = channel();
    std::thread::spawn(move || {
        for (n, link) in door.incoming().enumerate() {
            if let Ok(link) = link {
                let _ = link.set_nodelay(true);
                listen(n as u32, link, tell.clone());
            }
        }
    });
    // connections that haven't said yet whose they are
    let mut strangers: BTreeMap<u32, TcpStream> = BTreeMap::new();
    let mut first: BTreeSet<Mark> = BTreeSet::new();
    let mut began: Option<i64> = None;
    all_notes.say(&format!("waiting for {} on 127.0.0.1:{}", setup.bots, setup.port));
    for (n, what) in heard {
        let line = match what {
            Heard::Open(to) => {
                strangers.insert(n, to);
                continue;
            }
            Heard::Gone => {
                strangers.remove(&n);
                if let Some(i) = all.iter().position(|o| o.link.as_ref().is_some_and(|l| l.0 == n)) {
                    all[i].link = None;
                    all[i].talker.greeted = false;
                    crew.lost(i);
                    let at = clock(all[i].ticks);
                    all[i].notes.say(&format!("{at} the bot is gone, waiting for it"));
                }
                continue;
            }
            Heard::Line(line) => line,
        };
        let m = Json::read(&line);
        let i = match all.iter().position(|o| o.link.as_ref().is_some_and(|l| l.0 == n)) {
            Some(i) => i,
            None => {
                let name = m.as_ref().and_then(|m| m.get("bot").text()).unwrap_or("");
                let Some(i) = all.iter().position(|o| o.name == name) else { continue };
                let Some(to) = strangers.remove(&n) else { continue };
                all[i].link = Some((n, to));
                all[i].talker.greeted = false;
                all[i].notes.say("the bot has connected");
                i
            }
        };
        let one = &mut all[i];
        one.notes.keep('<', &line);
        let mut lines: Vec<String> = Vec::new();
        if let Some(m) = m {
            match m.get("k").text() {
                Some("hello") => lines.push(Json::map().with("k", "welcome").with("v", 1).with("bot", m.get("bot").text().unwrap_or("")).to_string()),
                Some("state") => {
                    let t = m.get("t").f() as i64;
                    let start = *began.get_or_insert(t);
                    // another server counts from somewhere else, and nobody has to catch up with a long pause
                    let from = one.now.filter(|&n| n < t && t - n <= 20).unwrap_or(t - 1);
                    if one.now.is_none_or(|n| t > n) {
                        one.now = Some(t);
                    }
                    for k in from + 1..=t {
                        // the world's time, so that all of them have the same
                        one.ticks = k - start;
                        one.talker.tick(k);
                        if k % 5 != 0 || !one.talker.greeted {
                            continue;
                        }
                        let sight = one.talker.sight();
                        for mark in marks(&sight, &crew.brains[i]) {
                            if one.got.insert(mark) {
                                one.notes.say(&format!("{} MARK {} at {:.0} {:.0}, {} deaths", clock(one.ticks), mark.words(), sight.x, sight.z, one.deaths));
                                if first.insert(mark) {
                                    all_notes.say(&format!("{} FIRST {} by {}", clock(one.ticks), mark.words(), one.name));
                                }
                            }
                        }
                        if sight.bag.has(Item::Elytra) {
                            all_notes.say(&format!("{} {} has the elytra", clock(one.ticks), one.name));
                            return Ok(true);
                        }
                        let how = sight.how;
                        one.dim = sight.dim;
                        let order = crew.think(i, &sight);
                        let why = &crew.brains[i].why;
                        if order != one.last {
                            if let How::Stuck(w) = how {
                                one.notes.say(&format!("{} STUCK {w:?} {}, {}", clock(one.ticks), one.last.words(), one.talker.said()));
                                one.notes.look_back(&clock(one.ticks), &format!("stuck {w:?} {}", one.last.kind()));
                            }
                            one.notes.say(&format!("{} {:?} {:.0} {:.0} -{:.0} hp {:.0} food {:.0} | {} ({why})", clock(one.ticks), sight.dim, sight.x, sight.z, sight.deep, sight.hp, sight.food, order.words()));
                        }
                        one.talker.set(&order);
                        one.last = order;
                        let doing = one.talker.doing();
                        if doing != one.did && !doing.is_empty() {
                            one.notes.say(&format!("{}     {doing}", clock(one.ticks)));
                        }
                        one.did = doing;
                        if k % 20 == 0 {
                            let here = format!("{:?} {:.0} {:.0} {:.0} {:?}", sight.dim, sight.x / 2.0, sight.z / 2.0, sight.deep / 2.0, sight.bag.list());
                            let (ticks, since) = (one.ticks, one.ticks - one.still.0);
                            if here != one.still.1 || sight.shut_in {
                                one.still = (ticks, here);
                            } else if since == 1200 || since % 6000 == 0 && since > 0 {
                                one.notes.say(&format!("{} STILL for {} s: {} {}", clock(ticks), since / 20, one.last.words(), one.did));
                                one.notes.look_back(&clock(ticks), &format!("still {}", one.last.kind()));
                            }
                            if let Some(f) = &mut one.notes.trace {
                                let mobs = sight.mobs.iter().map(|m| format!("{:?}#{}{}{:.0}", m.kind, m.id, if m.angry { '!' } else { ':' }, sight.far(m.x, m.z))).collect::<Vec<_>>().join(" ");
                                let _ = writeln!(f, "{}\t{}\t{:?}\t{:.1}\t{:.1}\t{:.1}\t{:.0}\t{:.1}\t{:.0}\t{:.0}\t{:.0}\t{}\t{}\t{mobs}", ticks / 20, wall(), sight.dim, sight.x, m.get("p").spot().map_or(0.0, |p| p[1]), sight.z, sight.deep, sight.hp, sight.food, sight.armour(), sight.day, sight.shut_in as u8, one.last.kind());
                            }
                            if ticks % 12_000 < 20 {
                                one.notes.say(&format!("{} BAG {:?} wears {:?}", clock(ticks), sight.bag.list(), sight.worn.iter().flatten().map(|t| t.item).collect::<Vec<_>>()));
                            }
                        }
                    }
                    let hp = m.get("hp").f();
                    let v = m.get("v").spot().map_or(0.0, |v| v[1]);
                    if hp < one.hp - 0.4 {
                        let text = format!("{}\t{:.1}\t{:.1}\t{:?}\t{}\t{}\t{:.0}\t{}", clock(one.ticks), one.hp - hp, hp.max(0.0), one.dim, one.last.kind(), one.talker.doing_kind(), one.v.min(v) * 20.0, one.talker.around_it());
                        one.notes.hurt(&text);
                    }
                    (one.hp, one.v) = (hp, v);
                    if hp <= 0.0 && !one.dead {
                        one.deaths += 1;
                        one.notes.say(&format!("{} DIED, number {}, while: {} ({})", clock(one.ticks), one.deaths, one.last.words(), crew.brains[i].why));
                        one.notes.look_back(&clock(one.ticks), &format!("died {}", one.deaths));
                        all_notes.say(&format!("{} DIED {} while: {} ({})", clock(one.ticks), one.name, one.last.words(), crew.brains[i].why));
                    }
                    one.dead = hp <= 0.0;
                }
                _ => {}
            }
        }
        one.talker.hear(&line);
        for f in std::mem::take(&mut one.talker.faults) {
            one.notes.say(&format!("{} FAULT {f}", clock(one.ticks)));
        }
        lines.extend(one.talker.lines());
        for l in lines {
            one.notes.keep('>', &l);
            if let Some((_, to)) = &mut one.link {
                let _ = writeln!(to, "{l}");
            }
        }
        let ticks = one.ticks;
        // what one builds the others may use, and what is one's own the others leave alone
        for (dim, item, at) in std::mem::take(&mut all[i].talker.built) {
            all_notes.say(&format!("{} {} has put down a {} at {at:?}", clock(ticks), all[i].name, item.map_or("portal", |i| i.words())));
            for j in (0..all.len()).filter(|&j| j != i) {
                all[j].talker.told(dim, item, at);
            }
        }
        if ticks % 20 == 0 && all.len() > 1 {
            // nor does anybody dive where one of them has run out of air
            let soaked: Vec<_> = all.iter().flat_map(|o| o.talker.soaked.iter().copied()).fold(vec![], |mut l, p| {
                if !l.contains(&p) {
                    l.push(p);
                }
                l
            });
            all[i].talker.soaked = soaked;
            all[i].talker.theirs = all.iter().enumerate().filter(|o| o.0 != i).flat_map(|o| o.1.talker.own.iter().filter(|t| matches!(t.1, Item::Bed | Item::Furnace)).copied()).collect();
        }
        if ticks as f64 >= setup.hours * 72_000.0 {
            all_notes.say(&format!("{} time is up, after {} deaths", clock(ticks), all.iter().map(|o| o.deaths).sum::<u32>()));
            return Ok(false);
        }
    }
    Ok(false)
}
