//! `swarm-run RUNNER`: waits for the runner and the bots, flies the test, and writes the flights down. See FIRST-TEST.md.
use std::collections::HashMap;
use std::io::{BufRead, BufReader, Read, Write};
use std::net::{TcpListener, TcpStream};
use std::sync::mpsc::{Receiver, Sender, channel};
use std::thread;
use std::time::Duration;
use swarm_planner::intercept::How;
use swarm_pilot::runner::{Eyes, Style};
use swarm_run::{Setup, Show, Start};

const USAGE: &str = "swarm-run RUNNER [--bots 3] [--start ring|camp|posts|behind] [--flights 20] [--how net|rush|alone|net,alone]
          [--origin X,Y,Z] [--heading DEGREES] [--floor Y] [--roof Y] [--react 5] [--sight 128] [--wide 180] [--seconds 60]
          [--style rule,dodge,dive,stop,back,ram,weave,low,mixed,sly|all] [--eyes all|screen] [--seed 1]
          [--home X,Y,Z] [--listen 127.0.0.1:4747] [--out flights]
RUNNER is the name of the player that runs. With several ways in --how or --style the flights take
turns. The same --seed gives the same runners: flight 5 of --seed 1 is flight 1 of --seed 5.
--home is the ground at the start. With it, a line that starts with CONSOLE is a command for the server's
console, which brings back a player who can't get to the next flight.";

enum News { New(u64, Sender<String>), Line(u64, String), Gone(u64) }

fn main() {
    let (set, listen, out) = read(std::env::args().skip(1).collect()).unwrap_or_else(|e| { eprintln!("{e}\n{USAGE}"); std::process::exit(2) });
    let door = TcpListener::bind(&listen).unwrap_or_else(|e| { eprintln!("can't listen on {listen}: {e}"); std::process::exit(1) });
    std::fs::create_dir_all(&out).unwrap_or_else(|e| { eprintln!("can't write to {out}: {e}"); std::process::exit(1) });
    println!("Waiting for {} and {} bots. In each game: #set swarmPlanner {listen}", set.runner, set.bots);
    let (tell, hear) = channel();
    thread::spawn(move || for (id, c) in door.incoming().flatten().enumerate() { greet(id as u64, c, tell.clone()); });
    serve(Show::new(set), &hear, &out);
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
            // A line that long is not from a bot.
            match r.by_ref().take(1 << 16).read_until(b'\n', &mut l) { Ok(n) if n > 0 && l.ends_with(b"\n") => {} _ => break }
            if tell.send(News::Line(id, String::from_utf8_lossy(&l).trim().to_string())).is_err() { break; }
        }
        let _ = tell.send(News::Gone(id));
    });
}

fn serve(mut show: Show, hear: &Receiver<News>, out: &str) {
    let (mut doors, mut names) = (HashMap::<u64, Sender<String>>::new(), HashMap::<u64, String>::new());
    let (mut touched, mut written) = (HashMap::<String, (u32, u32)>::new(), 0);
    let mut last = 0;
    while let Ok(n) = hear.recv() {
        match n {
            News::New(id, s) => { doors.insert(id, s); }
            News::Line(id, l) => {
                if let Ok(swarm_link::Up::Hello { bot, .. }) = swarm_link::Up::read(&l) {
                    // Somebody who comes back is let in, and the old connection is dropped.
                    names.retain(|o, n| { let keep = *n != bot || *o == id; if !keep { doors.remove(o); } keep });
                    names.insert(id, bot);
                }
                if let Err(e) = show.hear(&l) { println!("skipped a line: {e}"); }
            }
            News::Gone(id) => { doors.remove(&id); if let Some(n) = names.remove(&id) { show.gone(&n); } }
        }
        for (to, line) in show.lines() { if let Some(d) = names.iter().find(|(_, n)| **n == to).and_then(|(id, _)| doors.get(id)) { let _ = d.send(line); } }
        for n in show.news.drain(..) { println!("- {n}"); }
        for c in show.console.drain(..) { println!("CONSOLE {c}"); }
        for (f, feed) in &show.flown[written..] {
            println!("{}", f.say());
            let t = touched.entry(format!("{:?}, {} runner", f.how, f.style.name())).or_default();
            t.0 += f.touched.is_some() as u32; t.1 += 1;
            let file = format!("{out}/{}-{:03}-{:?}-{}.jsonl", stamp(), f.number, f.how, f.style.name()).to_lowercase();
            let table = std::fs::OpenOptions::new().create(true).append(true).open(format!("{out}/flights.jsonl")).and_then(|mut t| writeln!(t, "{}", f.json()));
            if let Err(e) = std::fs::write(&file, feed).and(table) { println!("can't write {file}: {e}"); }
        }
        written = show.flown.len();
        if show.finished() {
            // Stay until everybody had time to hear that they should land.
            last += 1;
            if last > 200 || doors.is_empty() { break; }
        }
    }
    let mut t: Vec<_> = touched.into_iter().collect();
    t.sort();
    for (how, (hit, all)) in t { println!("{how}: touched in {hit} of {all} flights"); }
    // The runner by itself, so that the first numbers say how well the bots fly.
    let runner = show.runner().to_string();
    let sum = |its: bool, f: fn(&swarm_run::measure::Trouble) -> u32| show.flown.iter().flat_map(|(f, _)| &f.trouble).filter(|(b, _)| (**b == runner) == its).map(|(_, t)| f(t)).sum::<u32>();
    let all = |its: bool| (sum(its, |t| t.walls), sum(its, |t| (t.down && !t.died) as u32), sum(its, |t| t.died as u32));
    let ((w, c, d), (rw, rc, rd)) = (all(false), all(true));
    println!("walls hit: {w}, came down: {c}, died: {d}");
    println!("and the runner: {rw} walls, came down {rc} times, died {rd} times");
}

fn stamp() -> u64 { std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_secs()) }

fn place(v: &str) -> Option<[f64; 3]> {
    let p: Vec<f64> = v.split(',').map(|n| n.parse().ok().filter(|n: &f64| n.is_finite())).collect::<Option<_>>()?;
    p.try_into().ok()
}

fn read(args: Vec<String>) -> Result<(Setup, String, String), String> {
    let mut set = Setup { runner: String::new(), bots: 3, start: Start::Ring, flights: vec![], origin: [0., 0., 0.], heading: 0., floor: 64., roof: 152., react: 5, sight: 128., styles: vec![], eyes: Eyes::All, seed: 1, wide: 180., limit: 1200, home: None };
    let (mut listen, mut out, mut flights, mut how, mut origin) = ("127.0.0.1:4747".to_string(), "flights".to_string(), 20usize, vec![How::Net], None);
    let mut styles = vec![Style::Rule];
    let mut it = args.into_iter();
    while let Some(a) = it.next() {
        if !a.starts_with("--") { if set.runner.is_empty() { set.runner = a; continue; } return Err(format!("what is {a}?")); }
        let v = it.next().ok_or(format!("{a} needs a value"))?;
        let bad = |_| format!("{a} can't be {v}");
        match a.as_str() {
            "--bots" => set.bots = v.parse().map_err(|_| bad(()))?,
            "--flights" => flights = v.parse().map_err(|_| bad(()))?,
            "--start" => set.start = match v.as_str() { "ring" => Start::Ring, "camp" => Start::Camp, "posts" => Start::Posts, "behind" => Start::Behind, _ => return Err(bad(())) },
            "--how" => how = v.split(',').map(|h| match h { "net" => Ok(How::Net), "rush" => Ok(How::Rush), "alone" => Ok(How::Alone), _ => Err(bad(())) }).collect::<Result<_, _>>()?,
            "--style" if v == "all" => styles = Style::ALL.to_vec(),
            "--style" => styles = v.split(',').map(|k| Style::read(k).ok_or(bad(()))).collect::<Result<_, _>>()?,
            "--eyes" => set.eyes = match v.as_str() { "all" => Eyes::All, "screen" => Eyes::Screen, _ => return Err(bad(())) },
            "--seed" => set.seed = v.parse().map_err(|_| bad(()))?,
            "--origin" => origin = Some(place(&v).ok_or(bad(()))?),
            "--home" => set.home = Some(place(&v).ok_or(bad(()))?),
            "--heading" => set.heading = v.parse().map_err(|_| bad(()))?,
            "--floor" => set.floor = v.parse().map_err(|_| bad(()))?,
            "--roof" => set.roof = v.parse().map_err(|_| bad(()))?,
            "--react" => set.react = v.parse().map_err(|_| bad(()))?,
            "--sight" => set.sight = v.parse().map_err(|_| bad(()))?,
            "--wide" => set.wide = v.parse().map_err(|_| bad(()))?,
            "--seconds" => set.limit = v.parse::<i64>().map_err(|_| bad(()))? * 20,
            "--listen" => listen = v,
            "--out" => out = v,
            _ => return Err(format!("what is {a}?")),
        }
    }
    if set.runner.is_empty() { return Err("who runs?".into()); }
    if !(1..=10).contains(&set.bots) || flights == 0 || set.roof - set.floor < 30. || !(60.0..=500.).contains(&set.wide) { return Err("needs 1 to 10 bots, a flight, 30 blocks of air, and a net 60 to 500 blocks wide".into()); }
    set.origin = origin.unwrap_or([0.5, (set.floor + set.roof) / 2., 0.5]);
    set.flights = (0..flights).map(|i| how[i % how.len()]).collect();
    // Every way of flying the bots meets every kind of runner.
    set.styles = (0..flights).map(|i| styles[i / how.len() % styles.len()]).collect();
    Ok((set, listen, out))
}
