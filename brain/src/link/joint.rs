//! One run in which nothing is short-circuited: the brain talks to the fork's own Java code in the fork's own line protocol, with the
//! delays and the lost connections that a real one has, and that code works in the made-up world.

use super::json::Json;
use super::talker::Talker;
use crate::brain::{Brain, Policy};
use crate::dice::Dice;
use crate::order::Order;
use crate::play::{Mark, Tale};
use crate::sight::Dim;
use crate::world::hands::{End, Hands, TOP, Task, gear};
use crate::world::{Rules, World};
use std::collections::{BTreeMap, VecDeque};
use std::io::{BufRead, BufReader, BufWriter, Write};
use std::process::{Child, ChildStdin, ChildStdout, Command, Stdio};

/// What the line between the two is like
#[derive(Clone, Copy, Debug)]
pub struct Line {
    /// Ticks that a line takes, each way
    pub delay: i64,
    /// Minutes between two lost connections, about. 0 for never
    pub breaks: f64,
}

pub struct Setup {
    /// Where `java/build.sh` has put its classes, and Gson
    pub classes: String,
    pub gson: String,
    pub line: Line,
    /// Print what goes over the line, from this minute on
    pub print: Option<f64>,
    /// Print what the brain orders, and what the bot could not do
    pub orders: bool,
    /// Where the brain is, if it isn't in here: `live` at this address, over a real connection
    pub to: Option<String>,
}

struct Game {
    child: Child,
    to: BufWriter<ChildStdin>,
    from: BufReader<ChildStdout>,
}

pub struct Joined {
    pub tale: Tale,
    pub acts: BTreeMap<String, u32>,
    pub stuck: BTreeMap<String, u32>,
    pub faults: Vec<String>,
    pub lines: u64,
    pub breaks: u32,
}

pub fn play(seed: u64, rules: Rules, policy: Policy, hours: f64, setup: &Setup) -> Joined {
    let mut child = Command::new("java")
        .args(["-Xss1m", "-Xmx200m", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1", "-cp", &format!("{}:{}", setup.classes, setup.gson), "baritone.process.swarm.Joint", "bot1"])
        .env_remove("JAVA_TOOL_OPTIONS")
        .stdin(Stdio::piped())
        .stdout(Stdio::piped())
        .spawn()
        .expect("java");
    let mut game = Game { to: BufWriter::new(child.stdin.take().unwrap()), from: BufReader::new(child.stdout.take().unwrap()), child };
    let mut w = World::new(seed, rules);
    let mut h = Hands::default();
    let mut remote = setup.to.as_ref().map(|a| super::live::Remote::open(a).expect("nobody there"));
    let mut b = Brain::new(policy);
    let mut talker = Talker::new("bot1");
    let mut dice = Dice::new(seed ^ 0x71c5);
    let mut faults: Vec<String> = Vec::new();
    let mut down: VecDeque<(i64, String)> = VecDeque::new();
    let mut up: VecDeque<(i64, String)> = VecDeque::new();
    let mut asked: VecDeque<(i64, Json)> = VecDeque::new();
    let mut searches: VecDeque<(i64, i64, Json)> = VecDeque::new();
    let mut tale = Tale {
        seed,
        marks: BTreeMap::new(),
        deaths: Vec::new(),
        t: 0.0,
        spent: [0.0; 3],
        orders: BTreeMap::new(),
        guarded: 0,
        hung: 0,
        stuck: 0,
        kills: 0,
        walked: 0.0,
        last: String::new(),
        bag: Vec::new(),
        troubles: BTreeMap::new(),
    };
    let (mut lines, mut breaks) = (0, 0);
    let mut closed = 0i64; // ticks until the connection opens
    let mut opens = true;
    let mut quiet_at = 0i64;
    let mut last = Order::Wait;
    let first = 1000i64;
    let mut now = first;
    while w.t < hours * 3600.0 {
        now += 1;
        let print = setup.print.is_some_and(|p| w.t >= p * 60.0 && w.t < p * 60.0 + 120.0);
        // the connection
        if closed > 0 {
            closed -= 1;
            opens = closed == 0;
        } else if setup.line.breaks > 0.0 && dice.within(1.0 / (setup.line.breaks * 60.0), 0.05) {
            closed = dice.whole(20, 200);
            breaks += 1;
            up.clear();
            down.clear();
            talker.greeted = false;
        }
        // the bot's tick
        let goods: Json = h.goods(&w.bag).into_iter().filter(|g| !gear(super::names::item(&g.0))).fold(Json::map(), |j, (k, n)| j.with(&k, n));
        let dim = ["minecraft:overworld", "minecraft:the_nether", "minecraft:the_end"][w.dim as usize];
        let body = Json::map().with("t", now).with("hp", if w.dead { 0.0 } else { w.hp.max(0.1) }).with("p", [w.x, TOP - w.deep, w.z]).with("dim", dim).with("bag", goods).with("room", w.bag.free());
        let _ = writeln!(game.to, "B{body}");
        if closed == 0 {
            if std::mem::take(&mut opens) {
                let _ = writeln!(game.to, "C");
            }
            while down.front().is_some_and(|l| l.0 <= now) {
                let line = down.pop_front().unwrap().1;
                if print {
                    println!("{:>8.2} > {line}", w.t);
                }
                let _ = writeln!(game.to, "L{line}");
            }
        }
        let _ = writeln!(game.to, "T");
        loop {
            let _ = game.to.flush();
            let mut line = String::new();
            if game.from.read_line(&mut line).unwrap_or(0) == 0 {
                faults.push("the bot's code has crashed".into());
                break;
            }
            let line = line.trim_end();
            let mut answer = String::new();
            if line == "." {
                break;
            } else if let Some(l) = line.strip_prefix('>') {
                if closed == 0 {
                    lines += 1;
                    if setup.orders && l.contains("\"stuck\"") {
                        println!("{:>8.2}     < {} {:?}", w.t, &l[..l.find("\"bag\"").unwrap_or(l.len())], talker.doing());
                        if l.contains("full") {
                            println!("        {} free, {} worn by {:?} {:?}", w.bag.free(), w.bag.slots(), w.bag.list(), w.bag.tools);
                        }
                    }
                    if print && !l.contains("\"state\"") && !l.contains("\"seen\"") {
                        println!("{:>8.2} < {l}", w.t);
                    }
                    up.push_back((now + setup.line.delay, l.into()));
                }
                continue;
            } else if let Some(l) = line.strip_prefix('!') {
                faults.push(format!("the bot can't read {l}"));
                continue;
            } else if let Some(t) = line.strip_prefix("begin") {
                answer = h.begin(Task::read(&Json::read(t).unwrap())).unwrap_or_default();
            } else if line == "look" {
                let end = match h.end {
                    None | Some(End::Going) => "going",
                    Some(End::Done) => "done",
                    Some(End::NoWay) => "noway",
                    Some(End::Out) => "out",
                    Some(End::Full) => "full",
                    Some(End::Nothing) => "nothing",
                };
                let kind = h.task.as_ref().map_or("", |t| &t.kind);
                let mut j = Json::map().with("end", end).with("busy", h.moves && matches!(kind, "HIT" | "MINE") || kind == "SLEEP").with("away", h.away);
                if let Some(left) = h.left {
                    j = j.with("left", left);
                }
                answer = j.to_string();
            } else if line == "drop" {
                if h.task.is_some() {
                    quiet_at = now + if dice.chance(0.3) { dice.whole(1, 12) } else { 0 };
                }
                h.drop();
            } else if line == "quiet" {
                answer = (now >= quiet_at).to_string();
            } else if let Some(a) = line.strip_prefix("ask") {
                let (id, what) = a.split_once(' ').unwrap();
                let what = Json::read(what).unwrap();
                if what.has("blocks") { searches.push_back((now + dice.whole(1, 5), id.parse().unwrap(), what)) } else { asked.push_back((id.parse().unwrap(), what)) }
            } else if line == "answer" {
                if !h.says.is_empty() {
                    answer = h.says.remove(0).to_string();
                } else if searches.front().is_some_and(|x| x.0 <= now) {
                    // looking through all chunks takes a moment, and shows how it is by then
                    let (_, id, what) = searches.pop_front().unwrap();
                    answer = Json::map().with("id", id).with("what", w.near(&h, &what)).to_string();
                } else if let Some((id, what)) = asked.pop_front() {
                    let seen = if what.get("at").text() == Some("me") { w.me(&mut h) } else { w.near(&h, &what) };
                    answer = Json::map().with("id", id).with("what", seen).to_string();
                    if answer.len() > 65_000 {
                        faults.push(format!("a line with {} characters", answer.len()));
                    }
                }
            }
            let _ = writeln!(game.to, "{answer}");
        }
        if faults.iter().any(|f| f.contains("crashed")) {
            break;
        }
        if let Some(r) = &mut remote {
            match r.tick(up.drain(..).map(|l| l.1).collect()) {
                Ok(heard) => down.extend(heard.into_iter().map(|l| (now, l))),
                Err(why) => {
                    if !w.bag.has(crate::things::Item::Elytra) {
                        faults.push(why);
                    }
                    break;
                }
            }
            if (now - first) % 5 == 0 {
                w.step_hands(&mut h);
            }
            continue;
        }
        // the planner's
        while up.front().is_some_and(|l| l.0 <= now) {
            talker.hear(&up.pop_front().unwrap().1);
        }
        talker.tick(now - setup.line.delay);
        if (now - first) % 5 == 0 {
            if talker.greeted {
                let sight = talker.sight();
                let order = b.think(&sight);
                let n = tale.orders.entry(order.kind()).or_insert((0, 0.0, order.status()));
                if order != last {
                    n.0 += 1;
                    tale.guarded += b.by_guard as u32;
                    if print || setup.orders {
                        println!("{:>8.2} {:?} {:.0} {:.0} -{:.0} hp {:.1} food {:.1} | {} ({})", w.t, w.dim, w.x, w.z, w.deep, w.hp, w.food, order.words(), b.why);
                    }
                }
                n.1 += crate::world::DT;
                talker.set(&order);
                last = order;
            }
            w.step_hands(&mut h);
            for m in Mark::ALL {
                if !tale.marks.contains_key(&m) && m.reached(&w, &b) {
                    tale.marks.insert(m, w.t);
                }
            }
            if tale.marks.contains_key(&Mark::Elytra) {
                break;
            }
        }
        for l in talker.lines() {
            if closed == 0 {
                lines += 1;
                down.push_back((now + setup.line.delay, l));
            }
        }
    }
    let _ = game.child.kill();
    let _ = game.child.wait();
    tale.t = w.t;
    tale.deaths = w.deaths;
    tale.hung = b.hung;
    tale.stuck = b.stuck;
    tale.kills = w.kills;
    tale.walked = w.walked;
    tale.last = format!("{} in {}", b.why, match w.dim { Dim::Overworld => "the overworld", Dim::Nether => "the Nether", Dim::End => "the End" });
    tale.troubles = b.troubles;
    tale.bag = w.bag.list();
    faults.append(&mut h.faults);
    faults.append(&mut talker.faults);
    Joined { tale, acts: talker.acts.into_iter().collect(), stuck: talker.stuck.into_iter().collect(), faults, lines, breaks }
}
