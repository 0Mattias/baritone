use baritone_brain::brain::{Brain, Policy, Route};
use baritone_brain::crew;
use baritone_brain::link::{joint, live, replay, together};
use baritone_brain::order::{Can, Order, Skill, Status};
use baritone_brain::play::{Film, Mark, Tale, Watch, many, on_all_cores, play};
use baritone_brain::steps::{ALWAYS, STEPS};
use baritone_brain::world::lands::Lands;
use baritone_brain::world::{Rules, World};
use std::collections::BTreeMap;

struct Talk {
    last: String,
    deaths: usize,
}

impl Watch for Talk {
    fn step(&mut self, w: &World, b: &Brain, order: &Order) {
        let line = format!("{} ({})", order.words(), b.why);
        if line != self.last {
            println!(
                "{:>7.1} {:?} {:>5.0} {:>5.0} -{:<3.0} hp {:>4.1} food {:>4.1} slots {:>2} | {}{line}",
                w.t,
                w.dim,
                w.x,
                w.z,
                w.deep,
                w.hp,
                w.food,
                w.bag.slots(),
                if b.by_guard { "! " } else { "" }
            );
            self.last = line;
        }
        if w.how == baritone_brain::sight::How::Stuck(baritone_brain::sight::Why::Full) {
            println!("        FULL {:?} {:?}", order, w.bag.list());
        }
        if w.deaths.len() > self.deaths {
            self.deaths = w.deaths.len();
            println!("        DIED: {}", w.deaths.last().unwrap().cause.words());
        }
    }
}

struct TalkAll {
    last: Vec<String>,
    deaths: Vec<usize>,
}

impl crew::Look for TalkAll {
    fn step(&mut self, all: &[World], c: &baritone_brain::world::Common, crew: &crew::Crew) {
        for (i, w) in all.iter().enumerate() {
            let b = &crew.brains[i];
            let line = format!("{} ({})", b.order.words(), b.why);
            if line != self.last[i] {
                println!("{:>7.1} d{:<4.0} #{i} {:?} {:>5.0} {:>5.0} -{:<3.0} hp {:>4.1} food {:>4.1} slots {:>2} {:?} | {}{line}", w.t, w.day, w.dim, w.x, w.z, w.deep, w.hp, w.food, w.bag.slots(), w.how, if b.by_guard { "! " } else { "" });
                self.last[i] = line;
            }
            if w.deaths.len() > self.deaths[i] {
                self.deaths[i] = w.deaths.len();
                println!("        #{i} DIED: {}", w.deaths.last().unwrap().cause.words());
            }
        }
        if all[0].t % 600.0 == 0.0 {
            println!("        CHEST {:?}", c.stashes.iter().map(|s| s.bag.list()).collect::<Vec<_>>());
        }
    }
}

pub fn clock(t: f64) -> String {
    format!("{}:{:02}", t as u64 / 3600, t as u64 / 60 % 60)
}

fn report(all: &[Tale]) {
    let n = all.len() as f64;
    let mut times: Vec<f64> = all.iter().filter_map(Tale::won).collect();
    times.sort_by(f64::total_cmp);
    let at = |p: f64| times.get(((times.len() as f64 - 1.0) * p).round() as usize).map_or("-".into(), |t| clock(*t));
    println!("{} of {} got the elytra ({:.1}%). Half of those within {}, nine of ten within {}", times.len(), all.len(), 100.0 * times.len() as f64 / n, at(0.5), at(0.9));
    let never = all.iter().filter(|t| t.deaths.is_empty() && t.won().is_some()).count();
    println!("Deaths per run {:.2}, without any {:.1}%", all.iter().map(|t| t.deaths.len()).sum::<usize>() as f64 / n, 100.0 * never as f64 / n);
    for m in Mark::ALL {
        let mut t: Vec<f64> = all.iter().filter_map(|t| t.marks.get(&m).copied()).collect();
        t.sort_by(f64::total_cmp);
        println!("  {:<14} {:>5.1}%  {}", m.words(), 100.0 * t.len() as f64 / n, t.get(t.len() / 2).map_or("-".into(), |t| clock(*t)));
    }
    let mut causes: BTreeMap<String, u32> = BTreeMap::new();
    for d in all.iter().flat_map(|t| &t.deaths) {
        *causes.entry(format!("{:?}: {} while {}", d.dim, d.cause.words(), d.doing)).or_default() += 1;
    }
    let mut causes: Vec<_> = causes.into_iter().collect();
    causes.sort_by_key(|c| std::cmp::Reverse(c.1));
    println!("Deaths: {}", causes.iter().take(14).map(|c| format!("{} {}", c.0, c.1)).collect::<Vec<_>>().join(", "));
    let mut when: BTreeMap<String, u32> = BTreeMap::new();
    for d in all.iter().flat_map(|t| &t.deaths) {
        let armour = if d.armour < 1.0 { "naked" } else if d.armour < 13.0 { "some armour" } else { "armoured" };
        *when.entry(format!("{:?} {} {} {armour}", d.dim, if d.dark { "dark" } else { "" }, if d.under { "under" } else { "surface" })).or_default() += 1;
    }
    let mut when: Vec<_> = when.into_iter().collect();
    when.sort_by_key(|c| std::cmp::Reverse(c.1));
    println!("When: {}", when.iter().take(10).map(|c| format!("{} {}", c.0, c.1)).collect::<Vec<_>>().join(", "));
    let mut ends: BTreeMap<&str, Vec<u64>> = BTreeMap::new();
    for t in all.iter().filter(|t| t.won().is_none()) {
        ends.entry(&t.last).or_default().push(t.seed);
    }
    let mut ends: Vec<_> = ends.into_iter().collect();
    ends.sort_by_key(|e| std::cmp::Reverse(e.1.len()));
    for (why, seeds) in ends.iter().take(12) {
        println!("  not there, last: {why}: {} {:?}", seeds.len(), &seeds[..seeds.len().min(5)]);
    }
    let mut troubles: BTreeMap<_, u32> = BTreeMap::new();
    all.iter().flat_map(|t| &t.troubles).for_each(|(k, n)| *troubles.entry(k).or_default() += n);
    let mut troubles: Vec<_> = troubles.into_iter().collect();
    troubles.sort_by_key(|t| std::cmp::Reverse(t.1));
    println!("Stuck per run: {}", troubles.iter().take(8).map(|((o, w), k)| format!("{o} {w:?} {:.1}", *k as f64 / n)).collect::<Vec<_>>().join(", "));
    println!(
        "Orders per run {:.0}, by the safety rules {:.0}, hung {:.1}, stuck {:.1}, kills {:.0}, walked {:.0}",
        all.iter().map(|t| t.orders.values().map(|o| o.0).sum::<u32>()).sum::<u32>() as f64 / n,
        all.iter().map(|t| t.guarded).sum::<u32>() as f64 / n,
        all.iter().map(|t| t.hung).sum::<u32>() as f64 / n,
        all.iter().map(|t| t.stuck).sum::<u32>() as f64 / n,
        all.iter().map(|t| t.kills).sum::<u32>() as f64 / n,
        all.iter().map(|t| t.walked).sum::<f64>() / n,
    );
}

fn row(name: &str, won: &[Option<f64>], deaths: f64, bots: usize) {
    let mut t: Vec<f64> = won.iter().flatten().copied().collect();
    t.sort_by(f64::total_cmp);
    // those that never got there come last
    let at = |p: f64| t.get((won.len() as f64 * p) as usize).map_or("never".into(), |t| clock(*t));
    let hours: f64 = won.iter().map(|w| w.unwrap_or(43_200.0) / 3600.0).sum::<f64>() / won.len() as f64;
    println!("| {name} | {:.0}% | {} | {} | {deaths:.1} | {:.2} |", 100.0 * t.len() as f64 / won.len() as f64, at(0.5), at(0.9), deaths / hours / bots as f64);
}

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let arg = |i: usize, or: f64| args.get(i).and_then(|a| a.parse().ok()).unwrap_or(or);
    match args.first().map(String::as_str) {
        Some("one") => {
            let t = play(arg(1, 1.0) as u64, Rules::default(), Policy::default(), arg(2, 24.0), &mut Talk { last: String::new(), deaths: 0 });
            println!("{:?}\n{:?}", t.marks, t.bag);
        }
        // through the fork's own code: `joint CLASSES GSON SEEDS [HOURS] [DELAY] [BREAKS] [PRINT]`, see java/build.sh
        Some("joint") => {
            let (from, to) = args[3].split_once("..").map_or_else(|| (args[3].parse().unwrap(), 0), |(a, b)| (a.parse::<u64>().unwrap(), b.parse().unwrap()));
            let setup = joint::Setup { classes: args[1].clone(), gson: args[2].clone(), line: joint::Line { delay: arg(5, 2.0) as i64, breaks: arg(6, 20.0) }, print: args.get(7).and_then(|a| a.parse().ok()), orders: args.get(7).is_some_and(|a| a == "orders"), to: args.iter().find_map(|a| a.strip_prefix("to:").map(Into::into)) };
            let next = std::sync::atomic::AtomicU64::new(from);
            let mut all: Vec<joint::Joined> = std::thread::scope(|s| {
                let threads: Vec<_> = (0..std::thread::available_parallelism().map_or(4, |n| n.get()))
                    .map(|_| {
                        s.spawn(|| {
                            let mut mine = Vec::new();
                            loop {
                                let seed = next.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
                                if seed >= to.max(from + 1) {
                                    return mine;
                                }
                                let j = joint::play(seed, Rules::default(), Policy::default(), arg(4, 12.0), &setup);
                                eprintln!("{seed}: {:?} after {}, {} deaths, {}", j.tale.furthest(), clock(j.tale.t), j.tale.deaths.len(), j.tale.last);
                                mine.push(j);
                            }
                        })
                    })
                    .collect();
                threads.into_iter().flat_map(|t| t.join().unwrap()).collect()
            });
            all.sort_by_key(|j| j.tale.seed);
            let n = all.len() as f64;
            let sum = |f: fn(&joint::Joined) -> &BTreeMap<String, u32>| {
                let mut m: BTreeMap<&str, u32> = BTreeMap::new();
                all.iter().flat_map(f).for_each(|(k, v)| *m.entry(k).or_default() += v);
                let mut m: Vec<_> = m.into_iter().collect();
                m.sort_by_key(|x| std::cmp::Reverse(x.1));
                m.iter().map(|(k, v)| format!("{k} {:.1}", *v as f64 / n)).collect::<Vec<_>>().join(", ")
            };
            println!("Orders to the bot per run: {}", sum(|j| &j.acts));
            println!("Stuck per run: {}", sum(|j| &j.stuck));
            println!("Lines per run {:.0}, lost connections {:.1}", all.iter().map(|j| j.lines).sum::<u64>() as f64 / n, all.iter().map(|j| j.breaks).sum::<u32>() as f64 / n);
            let mut faults: BTreeMap<&str, u32> = BTreeMap::new();
            all.iter().flat_map(|j| &j.faults).for_each(|f| *faults.entry(f).or_default() += 1);
            println!("Faults: {faults:?}");
            report(&all.into_iter().map(|j| j.tale).collect::<Vec<_>>());
        }
        // several bots in one real world: `together PORT HOURS OUT BOTS`. With one bot it is the same program, for comparing them
        Some("together") => {
            let won = together::run(&together::Setup { port: arg(1, 4747.0) as u16, hours: arg(2, 24.0), out: args[3].clone(), bots: arg(4, 4.0) as usize });
            println!("{won:?}");
        }
        // with a real game: `live [PORT] [HOURS] [LOG]`, and there `#set swarmPlanner 127.0.0.1:PORT`
        Some("live") => {
            let won = live::run(&live::Live { port: arg(1, 4747.0) as u16, hours: arg(2, 24.0), out: args.get(3).cloned() });
            std::process::exit(match won {
                Ok(won) => !won as i32,
                Err(e) => {
                    eprintln!("{e}");
                    2
                }
            });
        }
        // the same with each guess about the world made worse
        Some("worse") => {
            let n = arg(1, 200.0) as u64;
            let r = Rules::default();
            let l = r.lands;
            let all: [(&str, Rules); 12] = [
                ("as it is", r),
                ("mobs hit half as hard again", Rules { bite: 1.5, ..r }),
                ("twice as many mobs", Rules { crowd: 2.0, ..r }),
                ("three times as many mobs", Rules { crowd: 3.0, ..r }),
                ("it fights worse, by a third", Rules { fencing: 0.67, ..r }),
                ("three times the falls and slips", Rules { clumsy: 3.0, ..r }),
                ("orders hang five times as often", Rules { hangs: 5.0, ..r }),
                ("everything takes half as long again", Rules { quick: 0.67, ..r }),
                ("the server hides ores", Rules { hidden_ores: true, ..r }),
                ("a third of the trees, animals, ores", Rules { lands: Lands { plenty: 0.33, ..l }, ..r }),
                ("everything twice as far apart", Rules { lands: Lands { far: 2.0, ..l }, ..r }),
                ("half as many mobs", Rules { crowd: 0.5, ..r }),
            ];
            let only = args.get(2).map(|a| a.parse::<usize>().unwrap());
            for (_, (name, rules)) in all.into_iter().enumerate().filter(|(i, _)| only.is_none_or(|o| *i >= o)) {
                let t = many(5000..5000 + n, rules, Policy::default(), 12.0);
                let mut won: Vec<f64> = t.iter().filter_map(Tale::won).collect();
                won.sort_by(f64::total_cmp);
                println!("| {name} | {:.0}% | {} | {:.1} |", 100.0 * won.len() as f64 / n as f64, won.get(won.len() / 2).map_or("-".into(), |t| clock(*t)), t.iter().map(|t| t.deaths.len()).sum::<usize>() as f64 / n as f64);
            }
        }
        // one run, line by line, for `film.py`
        Some("film") => {
            let mut film = Film::new();
            play(arg(1, 1.0) as u64, Rules::default(), Policy::default(), arg(2, 12.0), &mut film);
            print!("{}", film.out);
        }
        // several bots in one world: `crew BOTS WORLDS HOURS [home:N] [from:N] [strangers]`
        Some("crew") => {
            let opt = |k: &str, or: u64| args.iter().find_map(|a| a.strip_prefix(k)?.parse().ok()).unwrap_or(or);
            let setup = crew::Setup { bots: arg(1, 4.0) as usize, home: opt("home:", 0) as usize, strangers: args.iter().any(|a| a == "strangers") };
            let from = opt("from:", 0);
            if args.iter().any(|a| a == "talk") {
                let t = crew::play(from, Rules::default(), Policy::default(), arg(3, 12.0), &setup, &mut TalkAll { last: vec![String::new(); setup.bots], deaths: vec![0; setup.bots] });
                println!("{:?}", t.marks);
                return;
            }
            report(&on_all_cores(from..from + arg(2, 100.0) as u64, |seed| crew::play(seed, Rules::default(), Policy::default(), arg(3, 12.0), &setup, &mut ())));
        }
        // the count: bots in one world against one, on worlds it wasn't tuned on. `against WORLDS [FROM]`
        Some("against") => {
            let (n, from) = (arg(1, 100.0) as u64, arg(2, 10_000.0) as u64);
            let line = |name: &str, bots: usize, strangers: bool, rules: Rules| -> Vec<Tale> {
                let setup = crew::Setup { bots, home: 0, strangers };
                let all = on_all_cores(from..from + n, |seed| crew::play(seed, rules, Policy::default(), 12.0, &setup, &mut ()));
                row(name, &all.iter().map(Tale::won).collect::<Vec<_>>(), all.iter().map(|t| t.deaths.len()).sum::<usize>() as f64 / n as f64, bots);
                all
            };
            let r = Rules::default();
            println!("| | Got there | Half within | Nine of ten within | Deaths | Deaths per bot and hour |\n| --- | --- | --- | --- | --- | --- |");
            let one = line("one bot", 1, false, r);
            // luck alone: four of them, each in a world of its own, and whoever is first counts
            let more = on_all_cores(from + 1_000_000..from + 1_000_000 + 4 * n, |seed| crew::play(seed, r, Policy::default(), 12.0, &crew::Setup { bots: 1, home: 0, strangers: false }, &mut ()));
            let best: Vec<Option<f64>> = more.chunks(4).map(|c| c.iter().filter_map(Tale::won).min_by(f64::total_cmp)).collect();
            row("the best of four, each alone in its own world", &best, more.iter().map(|t| t.deaths.len()).sum::<usize>() as f64 / n as f64, 4);
            line("four in one world that know nothing of each other", 4, true, r);
            for bots in [2, 3, 4, 6, 8] {
                line(&format!("{bots} together"), bots, false, r);
            }
            drop(one);
            for (name, r) in [("twice as many mobs", Rules { crowd: 2.0, ..r }), ("orders hang five times as often", Rules { hangs: 5.0, ..r }), ("everything twice as far apart", Rules { lands: Lands { far: 2.0, ..r.lands }, ..r }), ("it fights worse, by a third", Rules { fencing: 0.67, ..r })] {
                line(&format!("{name}: one"), 1, false, r);
                line(&format!("{name}: 4 together"), 4, false, r);
            }
        }
        Some("steps") => {
            for (title, steps) in [("Steps", STEPS), ("All the time", ALWAYS)] {
                println!("\n## {title}\n\n| Step | Today | What it has | What is missing |\n| --- | --- | --- | --- |");
                for s in steps {
                    println!("| {} | {} | {} | {} |", s.name, match s.status { Status::Today => "yes", Status::Branch => "on a branch", Status::Missing => "no" }, if s.today.is_empty() { "Nothing" } else { s.today }, s.missing);
                }
            }
        }
        Some("trouble") => {
            for t in many(0..arg(1, 200.0) as u64, Rules::default(), Policy::default(), 12.0) {
                for (k, n) in t.troubles.iter().filter(|x| *x.1 > 60) {
                    println!("{} {k:?} {n} {:?}", t.seed, t.won().map(clock));
                }
            }
        }
        // which of the missing skills matter: each one taken away, and what today's Baritone gets to
        Some("without") => {
            let n = arg(1, 200.0) as u64;
            let line = |name: &str, can: Can| {
                let all = many(0..n, Rules { can, ..Rules::default() }, Policy::default(), 12.0);
                let won = all.iter().filter(|t| t.won().is_some()).count() as f64 / n as f64;
                let mut far: Vec<_> = all.iter().filter_map(Tale::furthest).collect();
                far.sort();
                println!("{name:<32} elytra {:>5.1}%  half get as far as: {:<14} deaths {:.1}", 100.0 * won, far[far.len() / 2].words(), all.iter().map(|t| t.deaths.len()).sum::<usize>() as f64 / n as f64);
            };
            let part = arg(2, 0.0) as u32;
            if part != 2 {
                line("everything", Can::ALL);
                line("Baritone today", Can::today());
                line("today and the branch", Can::today().with(Skill::Chests));
                for s in Skill::ALL.into_iter().filter(|s| s.status() != Status::Today && *s != Skill::Report) {
                    line(&format!("all but: {}", s.words()), Can::ALL.without(s));
                }
            }
            if part != 1 {
                let mut can = Can::today().with(Skill::Report).with(Skill::Chests);
                for s in [Skill::Window, Skill::Hit, Skill::UseInHand, Skill::UseOnBlock, Skill::Respawn, Skill::StepIn] {
                    can = can.with(s);
                    line(&format!("... and then: {}", s.words()), can);
                }
            }
        }
        Some("many") => {
            let mut p = Policy::default();
            let mut r = Rules::default();
            if args.iter().any(|a| a == "dragon") {
                p.route = Route::Dragon;
            }
            for a in &args {
                if let Some((k, v)) = a.split_once('=').and_then(|(k, v)| Some((k, v.parse::<f64>().ok()?))) {
                    match k {
                        "food" => p.food = v,
                        "weak" => p.weak = v,
                        "bridge" => p.bridge = v as u32,
                        "eyes" => p.eyes = v as u32,
                        "spare" => p.spare_eyes = v as u32,
                        "stash" => p.stash = v > 0.0,
                        "gold" => p.gold_boots = v > 0.0,
                        "darmour" => p.diamond_armour = v > 0.0,
                        "dsword" => p.diamond_sword = v > 0.0,
                        "guard" => p.guard = v > 0.0,
                        "bite" => r.bite = v,
                        "fear" => p.fear = v,
                        "armour" => p.armour = v,
                        "flee" => p.flee = v,
                        "crowd" => r.crowd = v,
                        "fencing" => r.fencing = v,
                        _ => panic!("no {k}"),
                    }
                }
            }
            let from = args.iter().find_map(|a| a.strip_prefix("from:")?.parse().ok()).unwrap_or(0u64);
            report(&many(from..from + arg(1, 200.0) as u64, r, p, arg(2, 24.0)))
        }
        Some("tap") => {
            if let Err(e) = baritone_brain::link::tap::run(arg(1, 25566.0) as u16, args.get(2).map_or("127.0.0.1:25565", |a| a)) {
                eprintln!("{e}");
            }
        }
        Some("replay") => replay::run(&args[1], arg(2, 25566.0) as u16).unwrap(),
        Some("poses") => replay::poses(&args[1], &mut std::io::BufWriter::new(std::io::stdout().lock())).unwrap(),
        _ => println!("one SEED HOURS | many N HOURS | live PORT HOURS LOG | joint CLASSES GSON SEEDS"),
    }
}
