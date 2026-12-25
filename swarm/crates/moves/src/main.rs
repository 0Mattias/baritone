//! `swarm-moves search|lost|ahead|escort|pack|swap [tune|unseen]`: each new way beside the simple one, on the same flights.
//! RUNS=n flights for each line of the table. `swarm-moves film lost|escort|pack|swap SEED` writes one flight down, tick by tick.
mod film;
mod sky;
mod souls;
mod trials;

use sky::Net;
use swarm_pilot::air::Rng;
use swarm_train::{mind::Kind, world::{Land, World}};
use trials::{Case, Guard, Outcome, Split};

fn env(k: &str, or: f64) -> f64 { std::env::var(k).ok().and_then(|v| v.parse().ok()).unwrap_or(or) }

/// Flies them all, over the cores, in the order they came in.
fn fly<T: Sync>(tasks: &[T], one: impl Fn(&T) -> Outcome + Sync) -> Vec<Outcome> {
    let next = std::sync::atomic::AtomicUsize::new(0);
    let cores = std::thread::available_parallelism().map_or(4, |n| n.get());
    let mut all: Vec<(usize, Outcome)> = std::thread::scope(|s| {
        let hands: Vec<_> = (0..cores).map(|_| s.spawn(|| { let mut mine = vec![]; loop { let i = next.fetch_add(1, std::sync::atomic::Ordering::Relaxed); let Some(t) = tasks.get(i) else { return mine }; mine.push((i, one(t))); } })).collect();
        hands.into_iter().flat_map(|h| h.join().expect("a flight crashed")).collect()
    });
    all.sort_by_key(|x| x.0);
    all.into_iter().map(|x| x.1).collect()
}

fn net(g: &mut Rng) -> Net { let range = [128., 160., 320.][g.below(3) as usize]; Net { range: env("RANGE", range), ping: g.below(5) as i32, shake: [0., 0.1, 0.3][g.below(3) as usize] } }

struct Task { land: usize, case: Case, seed: u64 }

fn line(name: &str, o: &[Outcome]) {
    let n = o.len().max(1) as f64;
    let mut t: Vec<f64> = o.iter().filter_map(|o| o.when).map(|t| t as f64 / 20.).collect();
    t.sort_by(f64::total_cmp);
    println!("{name:<34} good {:5.1}%  share {:5.1}%  middle {:6.1} s  hits {:5.2}  wrong {:4.2}  lost {:5.3}  stranded {:5.3}  n {}", 100. * o.iter().filter(|o| o.good).count() as f64 / n, 100. * o.iter().map(|o| o.share).sum::<f64>() / n, t.get(t.len() / 2).copied().unwrap_or(f64::NAN),
        o.iter().map(|o| o.hits as f64).sum::<f64>() / n, o.iter().map(|o| o.wrong as f64).sum::<f64>() / n, o.iter().map(|o| o.lost as f64).sum::<f64>() / n, o.iter().map(|o| o.stranded as f64).sum::<f64>() / n, o.len());
}

fn main() {
    let a: Vec<String> = std::env::args().skip(1).collect();
    if a.first().is_some_and(|s| s == "film") { return film::make(&a[1..]); }
    let (what, unseen) = (a.first().map_or("", |s| s.as_str()), a.get(1).is_some_and(|s| s == "unseen"));
    let runs = env("RUNS", 20.) as u64;
    let base = env("BLOCK", if unseen { 100_000. } else { 0. }) as u64;
    let kinds: &[Land] = if unseen { &[Land::Flat, Land::Peaks, Land::Ravines, Land::Islands] } else { &[Land::Flat, Land::Peaks] };
    let lands: Vec<World> = kinds.iter().map(|l| World::new(*l, if !unseen { 1 } else if base >= 700_000 { 14 } else if base >= 500_000 { 13 } else if base >= 400_000 { 12 } else if base >= 300_000 { 11 } else if base >= 200_000 { 10 } else { 9 })).collect();
    let t0 = std::time::Instant::now();
    let make = |kind: usize, salt: u64, set: &dyn Fn(&mut Rng, &mut Case)| -> Vec<Task> { (0..runs).map(|i| { let seed = base + i + salt * 1000; let g = &mut Rng::new(seed ^ 0xCA5E); let mut case = Case { kind, net: net(g), n: 4, k: 1 }; set(g, &mut case); Task { land: i as usize % lands.len(), case, seed } }).collect() };
    let mut sums: Vec<(String, Vec<Outcome>)> = vec![];
    let only = std::env::var("PLANS").unwrap_or_default();
    let wanted = |plan: &str| only.is_empty() || only.split('|').any(|p| p == plan);
    let mut row = |label: &str, plan: &str, o: Vec<Outcome>| { line(&format!("{label}, {plan}"), &o); match sums.iter_mut().find(|s| s.0 == plan) { Some(s) => s.1.extend(o), None => sums.push((plan.into(), o)) } };
    match what {
        "search" => for k in if unseen { 0..6 } else { 0..3 } {
            let t = make(k, 1 + k as u64, &|_, _| {});
            for (plan, new) in [("lanes", false), ("search", true)] { if !wanted(plan) { continue; } row(trials::HIDERS[k], plan, fly(&t, |t| trials::search(&lands[t.land], &t.case, new, t.seed, None))); }
        },
        "lost" => for k in if unseen { 0..7 } else { 0..3 } {
            let t = make(k, 11 + k as u64, &|_, _| {});
            for (plan, new) in [("today", false), ("seek", true)] { if !wanted(plan) { continue; } row(trials::LOST[k].0, plan, fly(&t, |t| trials::lost(&lands[t.land], &t.case, new, t.seed, None))); }
        },
        "ahead" => for k in if unseen { 0..7 } else { 0..3 } {
            let t = make(k, 51 + k as u64, &|g, c| c.n = 2 + g.below(2) as usize);
            for (plan, about) in [("today", -1.), ("new", 0.25)] { if !wanted(plan) { continue; } row(trials::AHEAD[k], plan, fly(&t, |t| trials::ahead(&lands[t.land], &t.case, about, t.seed, None))); }
        },
        "escort" => {
            let styles: Vec<_> = if unseen { trials::TUNE.into_iter().chain(trials::NEW).collect() } else { trials::TUNE.to_vec() };
            for (i, st) in styles.iter().enumerate().filter(|s| std::env::var("STYLE").map_or(true, |x| x.contains(&s.1.name()))) {
                let t = make(0, 21 + i as u64, &|g, c| c.k = 1 + g.below(3) as usize);
                for (plan, how) in [("nobody", Guard::Nobody), ("beside", Guard::Beside), ("escort", Guard::Escort), ("escort, strangers", Guard::Strangers), ("escort, wary", Guard::Wary)] { if !wanted(plan) { continue; } row(&st.name(), plan, fly(&t, |t| trials::escort(&lands[t.land], &t.case, &[*st], how, t.seed, None))); }
            }
        }
        "beside" => { let t = make(0, 20, &|_, c| c.k = 0); row("nobody attacks", "escort", fly(&t, |t| trials::escort(&lands[t.land], &t.case, &[souls::Style::Diver], Guard::Escort, t.seed, None))); }
        "pack" => {
            let seen: Vec<Kind> = vec![Kind::Line, Kind::Swoop, Kind::Hug, Kind::High];
            let new: Vec<Kind> = vec![Kind::Split, Kind::Feint, Kind::Pearl, Kind::Smart, Kind::Any, Kind::Kite, Kind::Line, Kind::Swoop];
            for (n, k) in [(6, 2), (6, 3), (8, 3), (8, 4)] {
                let t = make(0, 31 + (n * 10 + k) as u64, &|g, c| { c.n = n; c.k = k; c.kind = g.below(8) as usize; });
                for (plan, how) in [("today", Split::Today), ("even", Split::Even), ("pack", Split::Pack)] { if !wanted(plan) { continue; } row(&format!("{n} bots {k} runners"), plan, fly(&t, |t| trials::pack(&lands[t.land], &t.case, if unseen { &new } else { &seen }, how, t.seed, None))); }
            }
        }
        "swap" => for (away, lasts) in [(500., 80), (1500., 80), (2500., 80), (500., 20), (1500., 20)] { if env("AWAY", away) != away { continue; }
            let t = make(0, 41 + away as u64 / 100 + lasts as u64, &|_, c| c.n = 6);
            for (plan, how) in [("today", 0), ("home when low", 1), ("swap", 2)] { if !wanted(plan) { continue; } row(&format!("{away} away, wing {}", if lasts == 20 { "plain" } else { "unbreaking" }), plan, fly(&t, |t| trials::swap(&lands[t.land], &t.case, away, lasts, how, t.seed, None))); }
        },
        _ => { eprintln!("search, lost, ahead, escort, pack or swap"); std::process::exit(2); }
    }
    println!();
    for (plan, o) in &sums { line(&format!("ALL, {plan}"), o); }
    println!("{} flights in {:.0} s", sums.iter().map(|s| s.1.len()).sum::<usize>(), t0.elapsed().as_secs_f64());
}
