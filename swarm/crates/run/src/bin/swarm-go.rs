//! `swarm-go search|pack|escort`: waits for the bots, gives them one of the longer jobs, and says what came of it. See
//! MOVES-TEST.md.
use std::collections::HashMap;
use std::io::{BufRead, BufReader, Read, Write};
use std::net::{TcpListener, TcpStream};
use std::sync::mpsc::{Sender, channel};
use std::thread;
use std::time::Duration;
use swarm_run::go::{Go, Move, Setup};

const USAGE: &str = "swarm-go search --area X,Z,HALF [--runner NAME]        look for somebody in a square
swarm-go pack --runner NAME,NAME [--area X,Z,HALF]     catch several
swarm-go escort --player NAME [--foe NAME,NAME] [--friend NAME,NAME]   stay with a player and keep attackers off
          [--bots 3] [--floor 80] [--roof 300] [--seconds 300] [--listen 127.0.0.1:4747] [--out moves.jsonl]
          [--supplies X,Y,Z --duty 2 [--rockets 256] [--wing 400] [--dim minecraft:overworld]]   a chest: bots are swapped out before they run low
          [--fly NAME=X,Y,Z/X,Y,Z/...]   fly this player round these places from here
          [--attack NAME,NAME [--after SECONDS]]       have these players attack the one of --player
In each game: #set swarmMoves true, and then #set swarmPlanner 127.0.0.1:4747. Bots and flown players need it both.";

enum News { New(u64, Sender<String>), Line(u64, String), Gone(u64) }

fn main() {
    let (set, listen, out) = read(std::env::args().skip(1).collect()).unwrap_or_else(|e| { eprintln!("{e}\n{USAGE}"); std::process::exit(2) });
    let door = TcpListener::bind(&listen).unwrap_or_else(|e| { eprintln!("can't listen on {listen}: {e}"); std::process::exit(1) });
    let mut file = std::fs::File::create(&out).unwrap_or_else(|e| { eprintln!("can't write to {out}: {e}"); std::process::exit(1) });
    println!("Waiting for {} bots. In each game: #set swarmMoves true, then #set swarmPlanner {listen}", set.bots);
    let (tell, hear) = channel();
    thread::spawn(move || for (id, c) in door.incoming().flatten().enumerate() { greet(id as u64, c, tell.clone()); });
    let mut go = Go::new(set);
    let (mut doors, mut names) = (HashMap::<u64, Sender<String>>::new(), HashMap::<u64, String>::new());
    while let Ok(n) = hear.recv() {
        match n {
            News::New(id, s) => { doors.insert(id, s); }
            News::Line(id, l) => {
                if let Ok(swarm_link::Up::Hello { bot, .. }) = swarm_link::Up::read(&l) {
                    names.retain(|o, n| { let keep = *n != bot || *o == id; if !keep { doors.remove(o); } keep });
                    names.insert(id, bot);
                }
                let _ = writeln!(file, "{l}");
                if let Err(e) = go.hear(&l) { println!("skipped a line: {e}"); }
            }
            News::Gone(id) => { doors.remove(&id); if let Some(n) = names.remove(&id) { go.gone(&n); } }
        }
        for (to, line) in go.lines() { let _ = writeln!(file, "{line}"); if let Some(d) = names.iter().find(|(_, n)| **n == to).and_then(|(id, _)| doors.get(id)) { let _ = d.send(line); } }
        for n in go.news.drain(..) { println!("- {n}"); }
        if go.finished() { break; }
    }
    for l in go.say() { println!("{l}"); }
}

fn greet(id: u64, c: TcpStream, tell: Sender<News>) {
    let _ = c.set_nodelay(true);
    let _ = c.set_write_timeout(Some(Duration::from_secs(2)));
    let Ok(mut back) = c.try_clone() else { return };
    let (send, lines) = channel::<String>();
    if tell.send(News::New(id, send)).is_err() { return; }
    thread::spawn(move || { for l in lines { if back.write_all((l + "\n").as_bytes()).is_err() { break; } } let _ = back.shutdown(std::net::Shutdown::Both); });
    thread::spawn(move || {
        let mut r = BufReader::new(c);
        loop {
            let mut l = Vec::new();
            match r.by_ref().take(1 << 16).read_until(b'\n', &mut l) { Ok(n) if n > 0 && l.ends_with(b"\n") => {} _ => break }
            if tell.send(News::Line(id, String::from_utf8_lossy(&l).trim().to_string())).is_err() { break; }
        }
        let _ = tell.send(News::Gone(id));
    });
}

fn numbers<const N: usize>(v: &str) -> Option<[f64; N]> { v.split(',').map(|n| n.trim().parse().ok().filter(|n: &f64| n.is_finite())).collect::<Option<Vec<f64>>>()?.try_into().ok() }
fn names(v: &str) -> Vec<String> { v.split(',').map(|n| n.trim().to_string()).filter(|n| !n.is_empty()).collect() }

fn read(args: Vec<String>) -> Result<(Setup, String, String), String> {
    let mut it = args.into_iter();
    let job = match it.next().as_deref() { Some("search") => Move::Search, Some("pack") => Move::Pack, Some("escort") => Move::Escort, _ => return Err("search, pack or escort?".into()) };
    let mut set = Setup::new(job);
    let (mut listen, mut out) = ("127.0.0.1:4747".to_string(), "moves.jsonl".to_string());
    while let Some(a) = it.next() {
        let v = it.next().ok_or(format!("{a} needs something after it"))?;
        let bad = || format!("can't use {v} for {a}");
        let num = |v: &str| v.parse::<f64>().ok().filter(|n| n.is_finite());
        match a.as_str() {
            "--bots" => set.bots = v.parse().map_err(|_| bad())?,
            "--runner" => set.runners = names(&v),
            "--player" => set.player = v,
            "--foe" => set.foes = names(&v),
            "--friend" => set.friends = names(&v),
            "--dim" => set.dim = Some(v),
            "--area" => { let [x, z, half] = numbers(&v).ok_or_else(bad)?; set.area = Some((x, z, half)); }
            "--supplies" => set.supplies = Some(numbers(&v).ok_or_else(bad)?),
            "--duty" => set.duty = v.parse().map_err(|_| bad())?,
            "--rockets" => set.rockets = v.parse().map_err(|_| bad())?,
            "--wing" => set.wing = v.parse().map_err(|_| bad())?,
            "--floor" => set.floor = num(&v).ok_or_else(bad)?,
            "--roof" => set.roof = num(&v).ok_or_else(bad)?,
            "--seconds" => set.limit = v.parse::<i64>().map_err(|_| bad())? * 20,
            "--fly" => { let (n, r) = v.split_once('=').ok_or_else(bad)?; set.rounds.insert(n.into(), r.split('/').map(numbers).collect::<Option<_>>().ok_or_else(bad)?); }
            "--attack" => set.attack = names(&v),
            "--after" => set.after = v.parse::<i64>().map_err(|_| bad())? * 20,
            "--listen" => listen = v,
            "--out" => out = v,
            _ => return Err(format!("what is {a}?")),
        }
    }
    set.problem().map_or(Ok((set, listen, out)), |p| Err(p.into()))
}
