//! The controller's command line for real bots, `run --listen PORT`, and nothing else of it: no window, no made-up bots, no AI. The loop, the words
//! and everything below it are those of version 4.2 (966c8fb).

use fleet::desk::{Desk, Options};
use fleet::{YOU, Goal, Going, Mood, Snapshot, WORDS, Weight};
use std::io::{BufRead, IsTerminal, Write};
use std::net::{Ipv4Addr, SocketAddr};
use std::path::PathBuf;
use std::sync::mpsc::{Receiver, TryRecvError, channel};
use std::time::{Duration, Instant};

pub const HELP: &str = "baritone-control run --listen PORT [-c \"goal; goal\"] [--do FILE] [--record FILE] [--plans FOLDER] [--scouted FOLDER] [--players-for DAYS] [--json]\n";
const MORE: &str = "\
wait SECONDS | there | done | down   go on after that, when the newest job is there or over, or when nobody flies
wait bots NUMBER             go on when that many bots are here
wait there SECONDS           the same, but no longer than that. Also after done, down and bots NUMBER
stop, quit                   typed during a wait, these don't wait. Through a pipe, write stop now or quit now for that
forget players               forgets where scouts saw other players, on every server. After 30 days that goes by itself (--players-for)
who                          every bot and what it does
quit                         everybody lands, and this ends";

#[derive(Default)]
struct Args { listen: u16, lines: Option<Vec<String>>, json: bool, record: Option<PathBuf>, plans: Option<PathBuf>, scouted: Option<PathBuf>, players_for: Option<u64> }

fn read(a: Vec<String>) -> Result<Args, String> {
    let mut out = Args::default();
    let mut it = a.into_iter();
    while let Some(k) = it.next() {
        let mut v = || it.next().ok_or_else(|| format!("{k} needs a value"));
        match k.as_str() {
            "run" => {}
            "-c" => out.lines = Some(v()?.split(';').map(Into::into).collect()),
            "--do" => { let f = v()?; out.lines = Some(std::fs::read_to_string(&f).map_err(|e| format!("{f}: {e}"))?.lines().map(Into::into).collect()); }
            "--record" => out.record = Some(PathBuf::from(v()?)),
            "--plans" => out.plans = Some(PathBuf::from(v()?)),
            "--scouted" => out.scouted = Some(PathBuf::from(v()?)),
            "--players-for" => { let d = v()?; out.players_for = Some(if d == "ever" { u64::MAX } else { d.parse().map_err(|_| "--players-for needs a number of days, or ever")? }); }
            "--listen" => out.listen = v()?.parse().map_err(|_| "--listen needs a port")?,
            "--json" => out.json = true,
            _ => return Err(format!("what is {k}?\n\n{HELP}")),
        }
    }
    if out.listen == 0 { return Err(HELP.into()); }
    Ok(out)
}

/// As in the whole controller, but for how words are split
fn is_stop(words: &str) -> bool {
    const STOP: [&str; 7] = ["stop", "halt", "abort", "freeze", "stoop", "sotp", "emergency"];
    const FILL: [&str; 47] = ["all", "everyone", "everybody", "everything", "now", "please", "it", "that", "this", "bot", "bots", "the", "right", "immediately", "just", "ok", "okay", "no", "oh", "hey", "god", "my", "at", "once", "of", "them", "you", "guys", "flying", "for", "a", "moment", "can", "could", "will", "wait", "what", "re", "are", "doing", "make", "here", "moving", "there", "and", "land", "down"];
    // "STOP!!1" and "stopppp" are said in a hurry.
    let w: Vec<String> = words.to_lowercase().split(|c: char| !c.is_alphanumeric()).map(|w| w.trim_end_matches(|c: char| c.is_ascii_digit()).to_string()).filter(|w| !w.is_empty()).map(|w| STOP.iter().find(|k| w.strip_prefix(**k).is_some_and(|r| r.chars().all(|c| k.ends_with(c)))).map_or(w, |k| k.to_string())).collect();
    w.iter().any(|w| STOP.contains(&w.as_str())) && w.iter().all(|w| STOP.contains(&w.as_str()) || FILL.contains(&w.as_str()))
}

fn main() {
    if let Err(e) = read(std::env::args().skip(1).collect()).and_then(run) { eprintln!("{e}"); std::process::exit(1); }
}

/// What a script waits for.
#[derive(Clone, Copy, Debug, PartialEq)]
enum Wait { Until(Instant), There, Over, Down, Bots(usize) }
/// And until when at most.
fn wait(s: &str) -> Result<(Wait, Option<Instant>), String> {
    let w: Vec<&str> = s.split_whitespace().collect();
    let bad = || "wait SECONDS, or wait there, done, down, ai or bots NUMBER, and after that the seconds at most".to_string();
    let later = |v: &str| v.parse::<f64>().ok().filter(|v| (0. ..=86400.).contains(v)).map(|v| Instant::now() + Duration::from_secs_f64(v)).ok_or_else(bad);
    let (what, most) = match w[..] {
        ["there", ..] => (Wait::There, 1),
        ["done" | "over" | "job", ..] => (Wait::Over, 1),
        ["down", ..] => (Wait::Down, 1),
        ["bots", n, ..] => (Wait::Bots(n.parse().map_err(|_| bad())?), 2),
        [v] => return Ok((Wait::Until(later(v)?), None)),
        _ => return Err(bad()),
    };
    match w[most..] { [] => Ok((what, None)), [v] => Ok((what, Some(later(v)?))), _ => Err(bad()) }
}
fn enough(w: Wait, s: &Snapshot) -> bool {
    let last = s.jobs.last();
    match w {
        Wait::Until(t) => Instant::now() >= t,
        Wait::There => last.is_none_or(|j| !matches!(j.going, Going::Waiting | Going::Going) || j.says.starts_with("there") || j.says.starts_with("with ") || j.says == "circling"),
        Wait::Over => last.is_none_or(|j| !matches!(j.going, Going::Waiting | Going::Going)),
        Wait::Bots(n) => s.bots.iter().filter(|b| b.mood != Mood::Lost).count() >= n,
        Wait::Down => s.bots.iter().all(|b| !b.gliding || b.mood == Mood::Lost),
    }
}

/// Reads typed lines on a thread of its own, because reading waits.
fn typed() -> Receiver<String> {
    let (tell, hear) = channel();
    std::thread::spawn(move || for l in std::io::stdin().lock().lines().map_while(Result::ok) { if tell.send(l).is_err() { return; } });
    hear
}

fn run(a: Args) -> Result<(), String> {
    let desk = Desk::open(Options { door: SocketAddr::from((Ipv4Addr::LOCALHOST, a.listen)), ground: None, plans: a.plans.clone(), scouted: a.scouted.clone(), players_for: a.players_for, record: a.record.clone(), watch: false })?;
    let say = |s: &str| if a.json { eprintln!("{s}"); } else { println!("{s}"); };
    say(&format!("In each game: #set swarmPlanner {}", desk.door));
    let script = a.lines.is_some();
    let mut lines: std::collections::VecDeque<String> = a.lines.unwrap_or_default().into();
    let keys = (!script).then(typed);
    let asks = keys.is_some() && std::io::stdin().is_terminal();
    if asks { say("Type a goal, or help."); }
    let (mut waits, mut told, mut last, mut wrong) = (None::<(Wait, Option<Instant>)>, 0u64, Instant::now(), 0);
    let mut ended = script;
    loop {
        std::thread::sleep(Duration::from_millis(20));
        if !desk.alive() { return Err("the controller broke down. The bots land by themselves".into()); }
        let s = desk.snapshot();
        for n in s.news.iter().filter(|n| n.n > told) { if !a.json { println!("{:>7.1} s  {}{}", clock(n.t, &s), if n.weight == Weight::Bad { "! " } else { "" }, n.text); } }
        if let Some(n) = s.news.last() { told = n.n; }
        if a.json && last.elapsed() > Duration::from_millis(250) { last = Instant::now(); if writeln!(std::io::stdout(), "{}", serde_json::to_string(&*s).map_err(|e| e.to_string())?).is_err() { return Ok(()); } }
        // What is typed waits for its turn. A stop doesn't.
        if let Some(k) = &keys && !ended { loop { match k.try_recv() {
            Ok(l) => {
                let word = l.trim().to_lowercase();
                let at_once = if asks { is_stop(&word) || matches!(word.as_str(), "quit" | "exit" | "quit now") } else { matches!(word.as_str(), "stop now" | "quit now") };
                if !at_once { lines.push_back(l); continue; }
                lines.clear();
                waits = None;
                if is_stop(&word) { match desk.ask_now(Goal::Stop, YOU) { Ok(a) => say(&format!("           {a}")), Err(e) => say(&format!("Not done: {e}")) } } else { return Ok(()); }
            }
            Err(TryRecvError::Empty) => break,
            Err(TryRecvError::Disconnected) => { ended = true; break; }
        } } }
        if let Some((w, most)) = waits {
            if enough(w, &s) { waits = None; }
            else if most.is_some_and(|t| Instant::now() >= t) { waits = None; wrong += 1; say("Not so in time, and on with the next line."); }
            else { continue; }
        }
        let line = match lines.pop_front() { Some(l) => l, None if !ended => continue, None if script => break, None => { say("No more lines. Everybody lands."); return Ok(()); } };
        let line = line.trim();
        if line.is_empty() || line.starts_with('#') { continue; }
        let (word, rest) = line.split_once(' ').unwrap_or((line, ""));
        let done = match word {
            "quit" | "exit" => break,
            "help" => { say(&format!("{WORDS}\n{MORE}")); Ok(()) }
            "who" => { say(&who(&s)); Ok(()) }
            "finds" => { say(&finds(&s, rest.trim().parse().unwrap_or(10))); Ok(()) }
            "forget" if rest.trim() == "players" => desk.forget_players().map(|a| say(&format!("           {a}"))),
            "wait" => wait(rest).map(|w| waits = Some(w)),
            _ => Goal::read(line).and_then(|g| desk.ask_now(g, YOU)).map(|a| say(&format!("           {a}"))),
        };
        if let Err(e) = done { say(&format!("Not done: {e}")); wrong += 1; }
    }
    if script && wrong > 0 { return Err(format!("{wrong} of the lines could not be done")); }
    Ok(())
}
/// Seconds since the first news.
fn clock(t: i64, s: &Snapshot) -> f64 {
    static ZERO: std::sync::OnceLock<i64> = std::sync::OnceLock::new();
    (t - ZERO.get_or_init(|| s.news.iter().map(|n| n.t).filter(|t| *t > 0).min().unwrap_or(t))).max(0) as f64 / 20.
}

pub fn finds(s: &Snapshot, most: usize) -> String {
    if s.finds.is_empty() { return "nothing found so far".into(); }
    s.finds.iter().take(most).enumerate().map(|(i, f)| format!("{:3}. {}", i + 1, f.text())).collect::<Vec<_>>().join("\n")
}

pub fn who(s: &Snapshot) -> String {
    let place = |b: &fleet::BotView| b.world.as_ref().filter(|w| w.server != "made up").map_or(String::new(), |w| format!("  {}{}{}", w.server, if w.server.is_empty() { "" } else { ", " }, fleet::place::word(&w.dim)));
    let mut out: Vec<String> = s.bots.iter().map(|b| format!("{:<10} {:<28} at {:>5.0} {:>4.0} {:>5.0}  {:>3.0} blocks/s  {:>2.0} health  {:>3} rockets  {:>3} s of wings{}", b.name, b.doing, b.at[0], b.at[1], b.at[2], b.speed, b.hp, b.rockets, b.wing, place(b))).collect();
    out.extend(s.others.iter().map(|o| format!("{:<10} {:<28} at {:>5.0} {:>4.0} {:>5.0}  {:>3.0} blocks/s", o.name, if o.unseen > 20 { format!("not yours, seen {} s ago", o.unseen / 20) } else { "not yours".into() }, o.at[0], o.at[1], o.at[2], o.speed)));
    out.extend(s.jobs.iter().filter(|j| matches!(j.going, Going::Waiting | Going::Going)).map(|j| format!("job {:<6} {}: {}", j.id, j.goal, j.says)));
    if s.stopped { out.push("Everybody is stopped. release lets them go again.".into()); }
    out.join("\n")
}

