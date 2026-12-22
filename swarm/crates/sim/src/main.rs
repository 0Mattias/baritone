//! `swarm-try same|first|link|camp|spoil|slow|lost|uneven|people`: the experiments. `record DIR`: fights for the viewer. `cases`: examples for
//! testing another pilot against the reference. `trace N SIDE roof|open SEED`: one fight in numbers.
mod fight;
mod pilots;
mod record;

use fight::{LAYER, OPEN, Outcome, Runner, Setup, Start, fight};
use swarm_pilot::{flee::ways, runner::{Eyes, Style}};
use pilots::{Alone, LOCAL, Led, Pilots, RUNNER, Wire};
use swarm_planner::intercept::{How, Intercept, Settings};
use record::Recorder;
use swarm_planner::{Planner, Rules};

/// Fights in each line, and the first seed. The rules were tuned on other seeds (`SEEDS=100000`) than the ones reported.
fn runs() -> u64 { env("RUNS", 500) }
fn seeds() -> u64 { env("SEEDS", 0) }
fn env(k: &str, or: u64) -> u64 { std::env::var(k).ok().and_then(|v| v.parse().ok()).unwrap_or(or) }

#[derive(Clone)]
enum Who { Alone(Alone), Led(Wire, Rules, Settings) }
fn settings(s: &Setup) -> Settings { Settings { min: s.n.min(3), floor: s.floor, roof: s.roof, touches: 99, wide: env("WIDE", 180) as f64, patience: env("PATIENCE", 200) as i64, ..Settings::new(RUNNER) } }
fn led(s: &Setup) -> Who { Who::Led(LOCAL, Rules::default(), settings(s)) }

fn crew(w: &Who) -> Box<dyn Pilots> {
    match w {
        Who::Alone(a) => Box::new(*a),
        Who::Led(wire, rules, set) => { let mut p = Planner::new(rules.clone()); p.add(Intercept::new(set.clone())); Box::new(Led::new(p, *wire)) }
    }
}

/// The same seeds as the design's simulator, spread over the cores.
fn many(s: &Setup, w: &Who, runs: u64) -> Vec<Outcome> { many_from(s, w, runs, seeds()) }
fn many_from(s: &Setup, w: &Who, runs: u64, skip: u64) -> Vec<Outcome> {
    let cores = std::thread::available_parallelism().map_or(4, |n| n.get()) as u64;
    let ways = ways();
    let mut all: Vec<(u64, Outcome)> = std::thread::scope(|t| {
        let hands: Vec<_> = (0..cores).map(|k| { let (ways, w) = (&ways, w.clone()); t.spawn(move || (1 + skip..=runs + skip).filter(|i| i % cores == k).map(|i| (i, fight(s, i * 7919 + 13, ways, crew(&w).as_mut(), None))).collect::<Vec<_>>()) }).collect();
        hands.into_iter().flat_map(|h| h.join().expect("a fight crashed")).collect()
    });
    all.sort_by_key(|(i, _)| *i);
    all.into_iter().map(|(_, o)| o).collect()
}
fn share(o: &[Outcome], f: impl Fn(&Outcome) -> bool) -> f64 { 100. * o.iter().filter(|o| f(o)).count() as f64 / o.len() as f64 }
fn show(name: &str, s: &Setup, w: &Who) -> Vec<Outcome> {
    let o = many(s, w, runs());
    let t: Vec<f64> = o.iter().filter_map(|o| o.first).map(|t| t as f64 / 20.).collect();
    println!("{name:<58} touched {:5.1}%  3 hits {:5.1}%  6 hits {:5.1}%  after {:4.1} s  rockets {:4.1}", share(&o, |o| o.first.is_some()), share(&o, |o| o.third.is_some()), share(&o, |o| o.down.is_some()), t.iter().sum::<f64>() / t.len().max(1) as f64, o.iter().map(|o| o.rockets).sum::<f64>() / o.len() as f64);
    o
}

fn same() {
    println!("The design's own rules in this simulator. Has to match ../sim/results.");
    let ring = Setup { start: Start::Ring, ..OPEN };
    show("open sky, shell, 4 bots, net rule (a.txt: 78.2)", &OPEN, &Who::Alone(Alone::Net));
    show("open sky, ring, 3 bots, net rule (a.txt: 54.2)", &Setup { n: 3, ..ring }, &Who::Alone(Alone::Net));
    show("open sky, shell, 6 bots, net rule (a.txt: 99.8)", &Setup { n: 6, ..OPEN }, &Who::Alone(Alone::Net));
    show("roof, ring, 3 bots, net rule (l.txt: 72.4)", &LAYER, &Who::Alone(Alone::Net));
    show("roof, ring, 3 bots, each on its own (l.txt: 0.2)", &LAYER, &Who::Alone(Alone::Lead));
    show("roof, ring, 3 bots, each turns to where it sees it", &LAYER, &Who::Alone(Alone::Tail));
    show("open sky, 4 bots behind it, net rule (a.txt: 0.0)", &Setup { start: Start::Behind, ..OPEN }, &Who::Alone(Alone::Net));
    show("straight flyer, 1 bot ahead (l.txt: 94.2)", &Setup { n: 1, start: Start::Ahead, runner: Runner::Straight, ..OPEN }, &Who::Alone(Alone::Net));
}

fn first() {
    println!("The first real test, bots already in place. Rule alone, then the planner over text lines.");
    for (what, s) in [("roof, 3 bots", LAYER), ("roof, 4 bots", Setup { n: 4, ..LAYER }), ("open sky, 3 bots", Setup { n: 3, start: Start::Ring, ..OPEN }), ("open sky, 4 bots", OPEN), ("open sky, 6 bots", Setup { n: 6, ..OPEN })] {
        show(&format!("{what}: rule alone"), &s, &Who::Alone(Alone::Net));
        show(&format!("{what}: planner"), &s, &led(&s));
    }
}

/// What the link between planner and bots has to be able to do.
fn link() {
    println!("Roof, 3 bots in place. How often the planner speaks, how late it is, and what the bot does by itself.");
    let s = LAYER;
    for (what, every, wire) in [
        ("plans 4 a second, bot steers with its own eyes", 5, LOCAL),
        ("plans 2 a second, own eyes", 10, LOCAL),
        ("plans 1 a second, own eyes", 20, LOCAL),
        ("4 a second, own eyes, lines 5 ticks late each way", 5, Wire { up: 5, down: 5, ..LOCAL }),
        ("4 a second, own eyes, lines 10 ticks late each way", 5, Wire { up: 10, down: 10, ..LOCAL }),
        ("bot steers by orders only, 20 a second", 1, Wire { own_eyes: false, ..LOCAL }),
        ("bot steers by orders only, 10 a second", 2, Wire { own_eyes: false, ..LOCAL }),
        ("bot steers by orders only, 4 a second", 5, Wire { own_eyes: false, ..LOCAL }),
        ("bot steers by orders only, 2 a second", 10, Wire { own_eyes: false, ..LOCAL }),
        ("bots take an old sighting for the present", 5, Wire { honest: false, ..LOCAL }),
        ("planner stops after 2 seconds", 5, Wire { dies: Some(40), ..LOCAL }),
    ] {
        show(what, &s, &Who::Led(wire, Rules { every, ..Rules::default() }, settings(&s)));
        show("  the same from a camp", &CAMP, &Who::Led(wire, Rules { every, ..Rules::default() }, settings(&CAMP)));
    }
    for delay in [1, 2, 3, 4, 5, 6] { let s = Setup { delay, ..LAYER }; show(&format!("what a bot sees is {delay} to {} ticks old", delay + 1), &s, &led(&s)); }
}

/// The part the design left out: the bots wait together on the flyer's route, and have to get round it.
const CAMP: Setup = Setup { start: Start::Camp { ahead: 600., side: 0. }, ticks: 2400, range: 512., wander: 20., ..LAYER };
fn camp() {
    println!("Bots wait together near the route, and see 512 blocks far. The flyer sees 128 and flies on until it sees somebody.");
    for (sky, base) in [("roof", CAMP), ("open sky", Setup { floor: OPEN.floor, roof: OPEN.roof, ..CAMP })] {
        for n in [2, 3, 4, 6] {
            let s = Setup { n, ..base };
            show(&format!("{sky}, {n} bots, straight at it"), &s, &Who::Alone(Alone::Net));
            show(&format!("{sky}, {n} bots, planner"), &s, &led(&s));
        }
        show(&format!("{sky}, 3 bots, planner, 200 blocks beside the route"), &Setup { start: Start::Camp { ahead: 600., side: 200. }, ..base }, &led(&base));
        show(&format!("{sky}, 3 bots, planner, 400 blocks beside the route"), &Setup { start: Start::Camp { ahead: 600., side: 400. }, ..base }, &led(&base));
    }
}

/// What spoils it. Three bots under a roof, first from the camp and then with the bots in place.
fn spoil() {
    let near = Setup { r: 80., ..LAYER };
    for (what, base) in [("camp", CAMP), ("in place", near)] {
        println!("{what}: 3 bots under a roof, planner");
        let go = |name: String, s: Setup| { show(&format!("{what}, {name}"), &s, &led(&s)); };
        go("nothing changed".into(), base);
        for top in [1.02, 1.05, 1.1] { go(format!("flyer {:.0}% faster", (top - 1.) * 100.), Setup { top, ..base }); }
        for turns in [30., 15., 8.] { go(format!("bots turn at most {turns} degrees a tick"), Setup { turns, ..base }); }
        for delay in [2, 4, 5] { go(format!("bots see it {delay} to {} ticks late", delay + 1), Setup { delay, ..base }); }
        go("flyer reacts in 1 tick".into(), Setup { react: 1, ..base });
        go("flyer reacts in 10 ticks".into(), Setup { react: 10, ..base });
        go("flyer turns at random now and then".into(), Setup { jink: 0.03, ..base });
        if what == "camp" {
            for wander in [0., 45., 90.] { go(format!("flyer strays up to {wander} degrees"), Setup { wander, ..base }); }
            for sight in [64., 160., 192.] { go(format!("flyer sees {sight} blocks far"), Setup { sight, ..base }); }
            for range in [160., 256., 384.] { go(format!("bots see {range} blocks far"), Setup { range, ..base }); }
        }
    }
}

/// Runners that don't follow one rule, and notice bots as far off as the game shows them, 320 blocks at view distance 20.
fn people() {
    let only = std::env::var("ONLY").ok();
    let near = Setup { sight: 320., range: 320., uneven: 0.1, delay: 2, ..LAYER };
    let camp = Setup { start: CAMP.start, ticks: 2400, wander: 20., ..near };
    let posts = |side| Setup { start: Start::Posts { ahead: 1000., side, out: 480. }, ..camp };
    for (what, base, eyes) in [("in place, sees all round", near, Eyes::All), ("posts, looks ahead", posts(0.), Eyes::Screen), ("posts 150 off its route, looks ahead", posts(150.), Eyes::Screen), ("posts, sees all round", posts(0.), Eyes::All), ("camp, looks ahead", camp, Eyes::Screen), ("camp, sees all round", camp, Eyes::All)] {
        if only.as_ref().is_some_and(|o| !what.contains(o.as_str())) { continue; }
        println!("{what}");
        for style in Style::ALL { let s = Setup { runner: Runner::Flee(style, eyes), ..base }; show(&format!("  {}", style.name()), &s, &led(&s)); }
    }
}

/// The real game: sightings come unevenly.
fn uneven() {
    println!("Sightings that come unevenly. The chance is for a sighting to be a tick late, and for a bot's clock to be a tick off.");
    for (what, base) in [("in place", LAYER), ("from a camp", CAMP), ("open sky, 4 bots", OPEN)] { for uneven in [0.001, 0.05, 0.1, 0.2, 0.4] {
        let s = Setup { uneven, delay: 2, ..base };
        show(&format!("{what}, {:.0}%", uneven * 100.), &s, &led(&s));
    } }
}

/// A flyer that is slower than the bots, down to about the speed of one that glides without fireworks.
fn slow() {
    println!("A slower flyer under a roof. Bots in place, from one camp, and one bot that starts behind it.");
    for top in [0.95, 0.9, 0.75, 0.6, 0.45, 0.3] {
        let speed = format!("{:.2} blocks a tick", top * swarm_pilot::CRUISE);
        for (what, base) in [("in place", LAYER), ("from a camp", CAMP)] { let s = Setup { top, ..base }; show(&format!("{speed}, 3 bots {what}, planner"), &s, &led(&s)); }
        for (what, runner) in [("flees", Runner::Flee(Style::Rule, Eyes::All)), ("flies straight", Runner::Straight)] {
            let s = Setup { n: 1, start: Start::Behind, top, runner, ..LAYER };
            // A net needs three. This is the steering alone.
            show(&format!("{speed}, {what}, 1 bot goes for it from behind"), &s, &Who::Led(LOCAL, Rules::default(), Settings { how: How::Rush, ..settings(&s) }));
        }
    }
}

/// One bot disappears, with and without a spare.
fn lost() {
    println!("One bot disappears under a roof, bots in place 80 blocks out.");
    for n in [3, 4, 5, 6] { for drop in [None, Some(10), Some(40)] {
        let s = Setup { n, drop, ..LAYER };
        let when = drop.map_or("nobody lost".into(), |d| format!("one lost after {:.1} s", d as f64 / 20.));
        show(&format!("{n} bots, {when}: rule alone"), &s, &Who::Alone(Alone::Net));
        show(&format!("{n} bots, {when}: planner"), &s, &led(&s));
    } }
}

/// One camp fight as seen from the flyer, for tuning.
fn trace(n: usize, side: f64, roof: bool, seed: u64) {
    let s = Setup { n, start: Start::Camp { ahead: 600., side }, ticks: 2400, ..if roof { LAYER } else { OPEN } };
    let Who::Led(wire, rules, set) = led(&s) else { unreachable!() };
    let mut p = Planner::new(rules); p.add(Intercept::new(set));
    let mut l = Led::new(p, wire);
    let mut r = Recorder::new("trace");
    let o = fight(&s, (100_000 + seed) * 7919 + 13, &ways(), &mut l, Some(&mut r));
    println!("{o:?}");
    for (t, n) in l.notes() { if let swarm_planner::Note::Stage { stage, .. } = n { println!("{t} {}", stage.text()); } }
    r.trace(20);
}

/// Fights for the viewer, one file each.
fn record(dir: &str) {
    std::fs::create_dir_all(dir).expect("a folder to write to");
    for (file, title, s, seed) in [
        ("camp-3-bots", "Simulated: 3 bots from one camp, planner", CAMP, 1),
        ("camp-4-bots-open", "Simulated: 4 bots from one camp, open sky, planner", Setup { n: 4, floor: OPEN.floor, roof: OPEN.roof, ..CAMP }, 1),
        ("in-place-3-bots", "Simulated: the first test, 3 bots in place, planner", LAYER, 1),
        ("one-lost", "Simulated: 3 bots in place, one disappears", Setup { drop: Some(40), ..LAYER }, 1),
    ] {
        let mut p = Planner::new(Rules::default());
        p.add(Intercept::new(Settings { touches: 1, ..settings(&s) }));
        let (mut l, mut r) = (Led::new(p, LOCAL), Recorder::new(title));
        let o = fight(&s, seed * 7919 + 13, &ways(), &mut l, Some(&mut r));
        println!("{file}: {o:?}, {} orders, {:.1} kB of lines a second", l.orders, l.bytes as f64 / (o.ended + 1) as f64 * 20. / 1000.);
        std::fs::write(format!("{dir}/{file}.jsonl"), r.finish(l.notes())).expect("written");
    }
}

/// Orders with the direction the reference pilot takes, for testing another pilot against this one.
fn cases() {
    use swarm_link::Act;
    use swarm_pilot::{CRUISE, Fix, geo::*, steer};
    let mut g = swarm_pilot::air::Rng::new(1);
    let near = |v: [f64; 3], k: f64| v.map(|x| (x * k).round() / k);
    // The second half has a flyer that is slower than the bots, from a glide without fireworks on up.
    for i in 0..600 {
        let mut any = |r: f64| [g.range(-r, r), g.range(-r / 4., r / 4.), g.range(-r, r)];
        let far = [15., 60., 250.][i / 3 % 3];
        let (me, d, way) = (near(add([0., 90., 0.], any(500.)), 1e3), any(far), unit(any(1.)));
        let speed = if i >= 300 { 0.5 + (i * 7 % 101) as f64 / 100. } else if i % 5 == 0 { 0. } else { CRUISE };
        let vel = if speed == 0. { [0.; 3] } else { near(mul(way, speed), 1e3) };
        let (at, now) = (near(add(me, d), 1e3), 100);
        let from = now - (i % 7) as i64;
        let act = if i % 3 == 0 { Act::Fly { at, vel, from } } else { Act::Meet { other: "runner".into(), at, vel, from, alone: i % 4 == 0 } };
        let eye = (i % 3 == 2).then(|| Fix { at: near(add(at, any(5.)), 1e3), vel, t: now - 3 });
        let look = steer(me, &act, eye, now).expect("flying");
        println!("{}", serde_json::json!({"me": me, "act": act, "eye": eye.map(|e| serde_json::json!({"at": e.at, "vel": e.vel, "t": e.t})), "now": now, "look": near(look, 1e6)}));
    }
}

fn main() {
    let what: Vec<String> = std::env::args().skip(1).collect();
    match what.first().map(String::as_str) {
        Some("same") => same(),
        Some("first") => first(),
        Some("link") => link(),
        Some("camp") => camp(),
        Some("spoil") => spoil(),
        Some("slow") => slow(),
        Some("lost") => lost(),
        Some("uneven") => uneven(),
        Some("people") => people(),
        Some("record") => record(what.get(1).map_or("flights", String::as_str)),
        Some("cases") => cases(),
        Some("trace") => trace(what[1].parse().unwrap(), what[2].parse().unwrap(), what[3] == "roof", what[4].parse().unwrap()),
        _ => { eprintln!("swarm-try same|first|link|camp|spoil|slow|lost|uneven|people|cases|record DIR"); std::process::exit(2); }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The numbers in ../sim/results: the same physics, the same flyer and the same random numbers.
    #[test]
    fn gives_the_designs_numbers() {
        for (s, want) in [(LAYER, 72.4), (OPEN, 78.2), (Setup { n: 3, start: Start::Ring, ..OPEN }, 54.2)] {
            let got = share(&many_from(&s, &Who::Alone(Alone::Net), 500, 0), |o| o.first.is_some());
            assert!((got - want).abs() < 0.05, "{got} instead of {want}");
        }
    }

    #[test]
    fn the_planner_beats_the_designs_rule_when_the_bots_are_in_place() {
        let (alone, led) = (many_from(&LAYER, &Who::Alone(Alone::Net), 200, 0), many_from(&LAYER, &led(&LAYER), 200, 0));
        assert!(share(&led, |o| o.first.is_some()) > share(&alone, |o| o.first.is_some()) + 15.);
    }

    #[test]
    fn from_a_camp_the_planner_gets_there_and_chasing_does_not() {
        let hit = |w: &Who| share(&many_from(&CAMP, w, 60, 700_000), |o| o.first.is_some());
        assert!(hit(&led(&CAMP)) > 85.);
        assert!(hit(&Who::Alone(Alone::Net)) < 5.);
    }

    /// Without the correction in `Sight` this was 81%.
    #[test]
    fn sightings_that_come_unevenly_cost_little() {
        for base in [LAYER, OPEN] { let s = Setup { uneven: 0.2, delay: 2, ..base }; let got = share(&many_from(&s, &led(&s), 300, 700_000), |o| o.first.is_some()); assert!(got > 95., "{got}"); }
    }

    #[test]
    fn a_slower_flyer_is_always_caught() {
        for top in [0.9, 0.6, 0.3] {
            for base in [LAYER, CAMP] { let s = Setup { top, ..base }; assert!(many_from(&s, &led(&s), 20, 700_000).iter().all(|o| o.third.is_some()), "{s:?}"); }
            let s = Setup { n: 1, start: Start::Behind, top, ..LAYER };
            let w = Who::Led(LOCAL, Rules::default(), Settings { how: How::Rush, ..settings(&s) });
            assert!(many_from(&s, &w, 20, 700_000).iter().all(|o| o.first.is_some()), "{s:?}");
        }
    }

    #[test]
    fn bots_come_down_when_the_planner_dies() {
        let w = Who::Led(Wire { dies: Some(40), ..LOCAL }, Rules::default(), settings(&LAYER));
        for o in many_from(&LAYER, &w, 20, 0) { assert!(o.ended <= 40 + Rules::default().good_for + 2, "{o:?}"); }
    }

    #[test]
    fn a_recording_keeps_the_viewers_rules() {
        let mut p = Planner::new(Rules::default());
        p.add(Intercept::new(Settings { touches: 1, ..settings(&CAMP) }));
        let (mut l, mut r) = (Led::new(p, LOCAL), Recorder::new("test"));
        fight(&CAMP, 7919 + 13, &ways(), &mut l, Some(&mut r));
        let text = r.finish(l.notes());
        let rows: Vec<serde_json::Value> = text.lines().map(|l| serde_json::from_str(l).unwrap()).collect();
        assert_eq!((rows[0]["k"].as_str(), rows[0]["format"].as_str(), rows[0]["version"].as_u64()), (Some("head"), Some("flight-stream"), Some(1)));
        let mut next = std::collections::HashMap::<String, u64>::new();
        for v in &rows {
            let bot = v["bot"].as_str().unwrap_or("").to_string();
            match v["k"].as_str().unwrap() {
                "bot" => { next.insert(bot, 0); }
                // Every tick once, in order, for a bot that was announced.
                "t" => { let n = next.get_mut(&bot).expect("announced"); assert_eq!(v["t"].as_u64(), Some(*n)); *n += 1; assert!(v["p"].as_array().unwrap().iter().all(|x| x.is_f64())); }
                "e" => { assert!(v["t"].is_u64()); assert!(bot.is_empty() || next.contains_key(&bot)); }
                _ => {}
            }
        }
        assert_eq!(next.len(), 4);
        for e in ["net", "target", "touch", "job"] { assert!(rows.iter().any(|v| v["e"] == e), "no {e}"); }
    }
}
