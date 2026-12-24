//! `swarm-train today|new`: how good a plan is against every runner, over every land. `last`: on runners and lands that the search
//! never saw. `search`: the search. `dodge`: a runner tuned to get away. `judge FILE`: plans side by side. `cases`: examples for the
//! Java side, and `more-cases` those for sweeping and guarding. `TRACE="kite tail peaks 3"` shows one fight in numbers, and `FILM=file.json` writes it down.
mod hunt;
mod sky;

use swarm_train::{body, mind, world};
use mind::Kind;
use sky::{Outcome, Plan, Setup, Start, fight};
use swarm_pilot::{flee::ways, runner::{Eyes, Style}, soar::Soar};
use swarm_planner::{Rules, intercept::Settings};
use world::{Land, World};

fn env(k: &str, or: f64) -> f64 { std::env::var(k).ok().and_then(|v| v.parse().ok()).unwrap_or(or) }

pub struct Task { pub s: Setup, pub land: usize, pub seed: u64 }

/// Flies them all, over the cores.
fn fly(tasks: &[Task], lands: &[World], plan: &(dyn Fn(&World, &Setup) -> Plan + Sync)) -> Vec<Outcome> {
    let (next, ways) = (std::sync::atomic::AtomicUsize::new(0), ways());
    let cores = std::thread::available_parallelism().map_or(4, |n| n.get());
    let mut all: Vec<(usize, Outcome)> = std::thread::scope(|t| {
        let hands: Vec<_> = (0..cores).map(|_| t.spawn(|| { let mut mine = vec![]; loop {
            let i = next.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
            let Some(x) = tasks.get(i) else { return mine };
            let w = &lands[x.land];
            mine.push((i, fight(&x.s, &plan(w, &x.s), w, x.seed * 7919 + 13, &ways, None)));
        } })).collect();
        hands.into_iter().flat_map(|h| h.join().expect("a fight crashed")).collect()
    });
    all.sort_by_key(|x| x.0);
    all.into_iter().map(|x| x.1).collect()
}

fn today(w: &World, s: &Setup) -> Plan {
    let (floor, roof) = w.span();
    Plan { set: Settings { min: s.n.min(3), floor, roof, touches: 3, limit: s.ticks, ..Settings::new("runner") }, rules: Rules::default(), again: false, soar: None, perch: 0. }
}

fn show(name: &str, o: &[Outcome]) {
    let n = o.len().max(1) as f64;
    let pc = |f: &dyn Fn(&Outcome) -> bool| 100. * o.iter().filter(|o| f(o)).count() as f64 / n;
    let mut t: Vec<f64> = o.iter().filter_map(|o| o.first).map(|t| t as f64 / 20.).collect();
    t.sort_by(f64::total_cmp);
    println!("{name:<34} round {:4.0}%  touched {:4.0}%  3 hits {:4.0}%  after {:5.1} s  lost {:4.2}  walls {:4.2}  crashed {:3.0}%  rockets {:4.0}", pc(&|o| o.round.is_some()), pc(&|o| o.first.is_some()), pc(&|o| o.third.is_some()), t.get(t.len() / 2).copied().unwrap_or(f64::NAN), o.iter().map(|o| o.lost as f64).sum::<f64>() / n, o.iter().map(|o| o.walls as f64).sum::<f64>() / n, pc(&|o| o.crashed && o.first.is_none()), o.iter().map(|o| o.rockets).sum::<f64>() / n);
}

/// Orders with what the soaring rule does, for testing another pilot against it. The numbers are `Soar::default()`.
fn cases() {
    use swarm_link::Act;
    use swarm_pilot::{CRUISE, Fix, air::Rng, geo::*, soar::{Me, steer}};
    let g = &mut Rng::new(7);
    let near = |v: [f64; 3], k: f64| v.map(|x| (x * k).round() / k);
    for i in 0..400 {
        let far = [12., 28., 60., 160., 300.][i % 5];
        let mut any = |r: f64| [g.range(-r, r), g.range(-r / 2., r / 2.), g.range(-r, r)];
        let (at, d, way, mine) = (near(add([0., 200., 0.], any(400.)), 1e3), any(far), unit(any(1.)), any(1.));
        let vel = near(mul(way, [CRUISE, 1.2, 2.2][i % 3]), 1e3);
        let my = near(mul(unit(mine), [1.68, 2.4, 1.2, 2.9][i / 5 % 4]), 1e3);
        let to = near(add(at, d), 1e3);
        let now = 100;
        let from = now - (i % 7) as i64;
        let act = Act::Meet { other: "runner".into(), at: to, vel, from, alone: false };
        let eye = (i % 3 != 2).then(|| Fix { at: near(add(to, any(4.)), 1e3), vel, t: now - 2 });
        let steady = eye.map(|e| Fix { vel: near(add(vel, any(0.1)), 1e3), ..e });
        let me = Me { at, vel: my, burning: i % 4 == 1, ground: (i * 37 % 256) as f64, room: if i % 4 == 0 { (i * 13 % 60) as f64 } else { 256. } };
        let step = steer(&me, &act, eye, steady, now, &Soar::default()).expect("flying");
        let fix = |f: Option<Fix>| f.map(|e| serde_json::json!({"at": e.at, "vel": e.vel, "t": e.t}));
        println!("{}", serde_json::json!({"me": me.at, "vel": me.vel, "burning": me.burning, "ground": me.ground, "room": me.room, "act": act, "eye": fix(eye), "steady": fix(steady), "now": now, "look": near(step.look, 1e6), "coast": step.coast}));
    }
}

/// The same for the orders to sweep and to guard.
fn more_cases() {
    use swarm_link::Act;
    use swarm_pilot::{CRUISE, Fix, air::Rng, geo::*, guard, soar::{Me, steer}};
    let g = &mut Rng::new(11);
    let near = |v: [f64; 3], k: f64| v.map(|x| (x * k).round() / k);
    for i in 0..500 {
        let mut any = |r: f64| [g.range(-r, r), g.range(-r / 2., r / 2.), g.range(-r, r)];
        let at = near(add([0., 200., 0.], any(400.)), 1e3);
        let vel = near(mul(unit(any(1.)), [CRUISE, 1.2, 0., 2.2][i % 4]), 1e3);
        let my = near(mul(unit(any(1.)), [1.68, 2.4, 1.2, 0.5][i / 5 % 4]), 1e3);
        let (now, from) = (100, 100 - (i % 7) as i64);
        let me = Me { at, vel: my, burning: i % 3 == 1, ground: (i * 37 % 256) as f64, room: if i % 5 == 0 { (i * 13 % 60) as f64 } else { 256. } };
        let sees = |f: Option<Fix>| f.map(|e| serde_json::json!({"at": e.at, "vel": e.vel, "t": e.t}));
        let (act, eye, foes) = if i < 200 {
            (Act::Sweep { at: near(add(at, any([25., 90., 400., 1500.][i / 4 % 4])), 1e3), vel, from }, None, vec![])
        } else {
            let ward = near(add(at, any([4., 12., 30., 90.][i / 4 % 4])), 1e3);
            let foes: Vec<Option<Fix>> = (0..i % 4).map(|k| (i % 7 != k).then(|| Fix { at: near(add(ward, any([8., 20., 60.][(i + k) % 3])), 1e3), vel: near(any(1.7), 1e3), t: now - [1, 3, 14][(i / 3 + k) % 3] })).collect();
            let act = Act::Guard { other: "friend".into(), off: near(any(3.2), 1e3), at: ward, vel, from, foes: (0..foes.len()).map(|k| format!("foe{k}")).collect(), out: [15., 0., 40.][i % 3] };
            (act, (i % 3 != 2).then(|| Fix { at: near(add(ward, any(3.)), 1e3), vel, t: now - 2 - (i % 11) as i64 }), foes)
        };
        let step = if i < 200 { steer(&me, &act, None, None, now, &Soar::default()) } else { guard::steer(&me, &act, eye, &foes, now, &Soar::default()) }.expect("flying");
        println!("{}", serde_json::json!({"me": me.at, "vel": me.vel, "burning": me.burning, "ground": me.ground, "room": me.room, "act": act, "eye": sees(eye), "foes": foes.into_iter().map(sees).collect::<Vec<_>>(), "now": now, "look": near(step.look, 1e6), "coast": step.coast}));
    }
    // Sweeps to a place far off and below, about where one stops climbing.
    for i in 0..60 {
        let at = near([g.range(-400., 400.), 300., g.range(-400., 400.)], 1e3);
        let to = near([at[0] + g.range(300., 1500.), 300. - [40., 80., 97., 103., 130., 250.][i % 6], at[2] + g.range(-900., 900.)], 1e3);
        let (vel, my) = (near([g.range(-1.7, 1.7), 0., g.range(-1.7, 1.7)], 1e3), near([g.range(0.7, 1.5), g.range(-0.3, 0.9), g.range(0.7, 1.)], 1e3));
        let (me, act) = (Me { at, vel: my, burning: i % 2 == 0, ground: 200., room: 256. }, Act::Sweep { at: to, vel, from: 98 });
        let step = steer(&me, &act, None, None, 100, &Soar::default()).expect("flying");
        println!("{}", serde_json::json!({"me": me.at, "vel": me.vel, "burning": me.burning, "ground": me.ground, "room": me.room, "act": act, "eye": null, "foes": [], "now": 100, "look": near(step.look, 1e6), "coast": step.coast}));
    }
}

fn main() {
    let runs = env("RUNS", 40.) as u64;
    let kinds = [Kind::Old(Style::Rule), Kind::Old(Style::Sly), Kind::Old(Style::Mixed), Kind::Line, Kind::Swoop, Kind::High, Kind::Kite, Kind::Split, Kind::Hug, Kind::Feint, Kind::Pearl, Kind::Smart, Kind::Any];
    let base = Setup { n: env("BOTS", 3.) as usize, start: Start::Ring, kind: Kind::Line, eyes: Eyes::Screen, range: 320., sight: 320., ping: env("PING", 2.) as i32, shake: 0.1, react: 4, fights: true, ticks: 2400 };
    let t0 = std::time::Instant::now();
    if std::env::args().nth(1).as_deref() == Some("search") { return hunt::search(); }
    if std::env::args().nth(1).as_deref() == Some("cases") { return cases(); }
    if std::env::args().nth(1).as_deref() == Some("more-cases") { return more_cases(); }
    if std::env::args().nth(1).as_deref() == Some("last") { return hunt::last(); }
    if std::env::args().nth(1).as_deref() == Some("dodge") { return hunt::dodge(); }
    if std::env::args().nth(1).as_deref() == Some("judge") { return hunt::judge(); }
    let lands: Vec<World> = Land::ALL.iter().map(|l| World::new(*l, 1)).collect();
    let how = std::env::args().nth(1).unwrap_or_default();
    let plan = move |w: &World, s: &Setup| { let mut p = today(w, s); match how.as_str() { "again" => p.again = true, "best" => p = hunt::plan(w, s, &hunt::best(w.open())), "new" => { if w.open() { p.set.roof = 1000.; } p.soar = Some(Soar::default()); } _ => {} } p };
    if let Ok(what) = std::env::var("TRACE") {
        // KIND START LAND SEED
        let x: Vec<&str> = what.split(' ').collect();
        let kind = *kinds.iter().find(|k| k.name().replace(" ", "_") == x[0]).expect("a kind");
        let start = [Start::Ring, Start::Camp, Start::Posts, Start::Tail].into_iter().find(|s| format!("{s:?}").to_lowercase() == x[1]).expect("a start");
        let w = lands.iter().find(|w| w.land.name() == x[2]).expect("a land");
        let s = Setup { kind, start, ..base };
        let mut f = vec![];
        let o = fight(&s, &plan(w, &s), w, x[3].parse::<u64>().unwrap() * 7919 + 13, &ways(), Some(&mut f));
        let sp = |i: usize, g: &dyn Fn(&sky::Frame) -> [f64; 3]| { let j = i.max(1); let (a, b) = (g(&f[j - 1]), g(&f[j])); ((b[0] - a[0]).hypot(b[2] - a[2]), b[1] - a[1]) };
        for i in (0..f.len()).step_by(env("STEP", 40.) as usize) {
            let r = f[i].runner.0; let v = sp(i, &|f| f.runner.0);
            let c = f[i].runner.1; let c = c[2].atan2(c[0]);
            print!("{i:5} h {:4.0} v {:4.2}/{:5.2} {}| ", r[1] - w.top(r[0], r[2]), v.0, v.1, if f[i].runner.3 { "*" } else { " " });
            for k in 0..f[i].bots.len() { let b = &f[i].bots[k]; let v = sp(i, &|f| f.bots[k].0); let d = [b.0[0] - r[0], b.0[1] - r[1], b.0[2] - r[2]]; print!("{:5.0}@{:4.0} up{:5.0} v {:4.2}/{:5.2}{} | ", d[0].hypot(d[2]), ((d[2].atan2(d[0]) - c).to_degrees() + 540.).rem_euclid(360.) - 180., d[1], v.0, v.1, if b.2 { "*" } else { " " }); }
            println!("{} {}", f[i].hits, f[i].stage);
        }
        println!("{o:?}");
        if let Ok(file) = std::env::var("FILM") {
            // Heights every 8 blocks, and each player's place on every tick.
            let grid = |f: &dyn Fn(f64, f64) -> f64| (0..256 * 256).map(|i| f((i % 256) as f64 * 8. + 4., (i / 256) as f64 * 8. + 4.) as i32).collect::<Vec<_>>();
            let r = |p: [f64; 3]| p.map(|x| (x * 100.).round() / 100.);
            let frames: Vec<_> = f.iter().map(|f| serde_json::json!({"r": r(f.runner.0), "rb": f.runner.3, "b": f.bots.iter().map(|b| serde_json::json!([r(b.0), b.2, b.3])).collect::<Vec<_>>(), "h": f.hits, "s": f.stage})).collect();
            std::fs::write(file, serde_json::json!({"land": w.land.name(), "ground": grid(&|x, z| w.top(x, z)), "roof": grid(&|x, z| w.under(x, z)), "first": o.first, "third": o.third, "frames": frames}).to_string()).expect("written");
        }
        return;
    }
    let starts = [Start::Ring, Start::Camp, Start::Posts, Start::Tail];
    println!("{:<10}{}", "touched %", starts.iter().map(|s| format!("{:<27}", format!("{s:?}"))).collect::<String>());
    println!("{:<10}{}", "", starts.iter().map(|_| format!("{:<27}", lands.iter().map(|w| format!("{:>4}", &w.land.name()[..3])).collect::<String>())).collect::<String>());
    let mut all = vec![];
    for kind in kinds {
        let tasks: Vec<Task> = starts.iter().flat_map(|start| { let base = &base; (0..lands.len()).flat_map(move |land| (0..runs).map(move |i| Task { s: Setup { start: *start, kind, ..base.clone() }, land, seed: i + 1 })) }).collect();
        let o = fly(&tasks, &lands, &plan);
        let cells: Vec<f64> = o.chunks(runs as usize).map(|c| 100. * c.iter().filter(|o| o.first.is_some()).count() as f64 / runs as f64).collect();
        println!("{:<10}{}", kind.name(), cells.chunks(lands.len()).map(|c| format!("{:<27}", c.iter().map(|x| format!("{x:4.0}")).collect::<String>())).collect::<String>());
        all.push(o);
    }
    let per = runs as usize * lands.len();
    for (i, s) in starts.iter().enumerate() { show(&format!("{s:?}"), &all.iter().flat_map(|o| o[i * per..(i + 1) * per].to_vec()).collect::<Vec<_>>()); }
    eprintln!("{:?}", t0.elapsed());
}
