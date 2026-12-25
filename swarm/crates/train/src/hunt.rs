//! The search for a better plan, and the judging of it on runners and lands that the search never saw.
use crate::{Task, env, fly, mind::Kind, sky::{Outcome, Plan, Setup, Start}, today, world::{Land, World}};
use swarm_pilot::{air::Rng, runner::{Eyes, Style}, soar::Soar};
use swarm_planner::intercept::How;

/// Name, least, most, and what the search ended on.
pub const DIALS: [(&str, f64, f64, f64); 23] = [
    ("up", 15., 60., 28.), ("down", 25., 55., 33.), ("least", 15., 120., 45.), ("most", 60., 400., 330.), ("pace", 1.6, 2.6, 2.2), ("soon", 20., 400., 100.), ("miss", 2., 14., 5.), ("bite", 0., 1.2, 0.65), ("stay", 4., 30., 13.), ("near", 12., 45., 35.), ("lead", 0.3, 1.6, 1.), ("hold", 1., 12., 5.), ("keep", 0., 4., 0.35), ("stuck", -0.2, 0.6, -0.15), ("wide", 40., 260., 180.), ("patience", 20., 400., 350.), ("low", 4., 30., 19.), ("perch", 0., 250., 0.), ("rise", 0.2, 1.6, 1.2), ("trust", 40., 1200., 800.), ("slope", 12., 50., 29.), ("under", 4., 20., 10.), ("over", 4., 20., 10.),
];
pub type Dials = Vec<f64>;

pub fn plan(w: &World, s: &Setup, d: &[f64]) -> Plan {
    let mut p = today(w, s);
    p.again = env("AGAIN", 0.) > 0.;
    p.soar = Some(Soar { up: d[0], down: d[1], least: d[2], most: d[3], rise: d[18], pace: d[4], soon: d[5], miss: d[6], bite: d[7], stay: d[8], floor: 14., low: d[16], slope: d[20], under: d[21], over: d[22], near: d[9], lead: d[10], hold: d[11] as usize, keep: d[12], stuck: d[13], tight: env("TIGHT", 50.) });
    p.set.how = How::Net; // it goes at once, since its bots soar
    p.set.trust = d[19] as i64;
    p.set.wide = d[14];
    p.perch = d[17];
    p.set.patience = d[15] as i64;
    if w.open() { p.set.roof = 1000.; }
    p
}
pub fn best(_open: bool) -> Dials { std::env::var("DIALS").ok().map(|s| s.split(',').map(|x| x.trim().parse().expect("a number")).collect()).unwrap_or_else(|| DIALS.iter().map(|d| d.3).collect()) }

pub fn score(o: &Outcome, ticks: i64) -> f64 {
    let soon = |t: Option<i64>| t.map_or(0., |t| 1. - 0.35 * t as f64 / ticks as f64);
    soon(o.first) + 0.4 * soon(o.third) - 0.3 * o.lost as f64
}

const SEEN: [Kind; 8] = [Kind::Old(Style::Rule), Kind::Old(Style::Mixed), Kind::Line, Kind::Swoop, Kind::High, Kind::Kite, Kind::Hug, Kind::Any];

/// Fights by lot, of the kinds the search may see.
fn lots(g: &mut Rng, n: usize, lands: usize) -> Vec<Task> {
    (0..n).map(|i| {
        let start = [Start::Ring, Start::Camp, Start::Camp, Start::Posts, Start::Tail, Start::Tail][g.below(6) as usize];
        let range = [320., 320., 192.][g.below(3) as usize];
        let n = [3, 3, 3, 4][g.below(4) as usize];
        Task { s: Setup { n, start, kind: SEEN[i % SEEN.len()], eyes: if g.unit() < 0.7 { Eyes::Screen } else { Eyes::All }, range, sight: range, ping: [0, 2, 4][g.below(3) as usize], shake: 0.1, react: 4, fights: true, ticks: 2400 }, land: g.below(lands as u64) as usize, seed: 1_000_000 + g.below(1 << 30) }
    }).collect()
}

pub fn search() {
    let open = env("ROOF", 0.) == 0.;
    let kinds = if env("BOTH", 0.) > 0. { [Land::Peaks, Land::Nether] } else if open { [Land::Flat, Land::Peaks] } else { [Land::Roof, Land::Nether] };
    let lands: Vec<World> = (0..3).flat_map(|k| kinds.map(|l| World::new(l, 100 + k))).collect();
    let g = &mut Rng::new(env("SEED", 1.) as u64);
    let (many, keep, fights, rounds) = (env("MANY", 36.) as usize, env("KEEP", 8.) as usize, env("FIGHTS", 160.) as usize, env("ROUNDS", 20.) as usize);
    // Which dials it may turn.
    let fixed: Vec<usize> = std::env::var("FIXED").map(|s| s.split(',').map(|n| DIALS.iter().position(|d| d.0 == n).expect("a dial")).collect()).unwrap_or_default();
    let mut mid = best(open);
    let mut wide: Vec<f64> = DIALS.iter().map(|d| (d.2 - d.1) * 0.25).collect();
    for i in &fixed { wide[*i] = 0.; }
    let normal = |g: &mut Rng| (0..12).map(|_| g.unit()).sum::<f64>() - 6.;
    for round in 0..rounds {
        let tasks = lots(g, fights, lands.len());
        let mut all: Vec<(f64, Dials)> = (0..many).map(|i| {
            let d: Dials = if i == 0 { mid.clone() } else { (0..DIALS.len()).map(|k| (mid[k] + wide[k] * normal(g)).clamp(DIALS[k].1, DIALS[k].2)).collect() };
            (0., d)
        }).collect();
        // All of them on a part of the fights, and the better half on the rest.
        let part = fights / 3;
        for (s, d) in &mut all { *s = fly(&tasks[..part], &lands, &|w: &World, s: &Setup| plan(w, s, d)).iter().map(|o| score(o, 2400)).sum::<f64>(); }
        all.sort_by(|a, b| b.0.total_cmp(&a.0));
        all.truncate(many / 2);
        for (s, d) in &mut all { *s += fly(&tasks[part..], &lands, &|w: &World, s: &Setup| plan(w, s, d)).iter().map(|o| score(o, 2400)).sum::<f64>(); *s /= fights as f64; }
        all.sort_by(|a, b| b.0.total_cmp(&a.0));
        for k in 0..DIALS.len() {
            let v: Vec<f64> = all[..keep].iter().map(|a| a.1[k]).collect();
            let m = v.iter().sum::<f64>() / keep as f64;
            let s = (v.iter().map(|x| (x - m).powi(2)).sum::<f64>() / keep as f64).sqrt();
            if wide[k] > 0. { mid[k] = 0.3 * mid[k] + 0.7 * m; wide[k] = (0.4 * wide[k] + 0.6 * s).max((DIALS[k].2 - DIALS[k].1) * 0.03); }
        }
        println!("round {round}: best {:.3}, kept {:.3}  DIALS={}", all[0].0, all[..keep].iter().map(|a| a.0).sum::<f64>() / keep as f64, mid.iter().map(|x| format!("{x:.2}")).collect::<Vec<_>>().join(","));
    }
}

/// The plans of a file, each a name and its dials, or the one that the search ended on.
fn given() -> Vec<(String, Option<Dials>)> {
    let Some(file) = std::env::args().nth(2) else { return vec![("new".into(), Some(best(true)))] };
    std::fs::read_to_string(file).expect("a file").lines().filter(|l| !l.trim().is_empty()).map(|l| { let (n, d) = l.split_once(' ').expect("a name and dials"); (n.into(), Some(d.split(',').map(|x| x.trim().parse().expect("a number")).collect())) }).collect()
}

/// One line for each plan: name, score, and for each start how often it touched.
fn table(rows: &[(String, Option<Dials>)], tasks: &[Task], lands: &[World]) {
    for (name, d) in rows {
        let o = fly(tasks, lands, &|w: &World, s: &Setup| match d { Some(d) => plan(w, s, d), None => Plan { again: name.contains("again"), ..today(w, s) } });
        if let Ok(k) = std::env::var("FAILS") {
            let mut c = std::collections::BTreeMap::<String, (u32, u32)>::new();
            for (t, o) in tasks.iter().zip(&o).filter(|(t, _)| t.s.kind.name() == k) { let e = c.entry(format!("{:?} {} {:?} sees {}", t.s.start, lands[t.land].land.name(), t.s.eyes, t.s.range)).or_default(); e.0 += o.first.is_some() as u32; e.1 += 1; }
            for (k, (a, b)) in c { println!("    {k}: {a} of {b}"); }
        }
        let part = |f: &dyn Fn(&Task) -> bool| { let v: Vec<&Outcome> = tasks.iter().zip(&o).filter(|(t, _)| f(t)).map(|(_, o)| o).collect(); if v.is_empty() { f64::NAN } else { 100. * v.iter().filter(|o| o.first.is_some()).count() as f64 / v.len() as f64 } };
        let n = o.len() as f64;
        println!("{name:<22} score {:.3}  touched {:3.0}%  3 hits {:3.0}%  lost {:.2}  | {} | open {:3.0} roof {:3.0}", tasks.iter().zip(&o).map(|(t, o)| score(o, t.s.ticks)).sum::<f64>() / n, part(&|_| true), 100. * o.iter().filter(|o| o.third.is_some()).count() as f64 / n, o.iter().map(|o| o.lost as f64).sum::<f64>() / n,
            [Start::Ring, Start::Camp, Start::Posts, Start::Tail].map(|s| format!("{s:?} {:3.0}", part(&|t| t.s.start == s))).join("  "), part(&|t| lands[t.land].open()), part(&|t| !lands[t.land].open()));
        if env("KINDS", 0.) > 0. {
            for k in SEEN { print!("  {} {:.0}", k.name(), part(&|t| t.s.kind == k)); }
            for r in [320., 192.] { print!("  | sees {r} {:.0}", part(&|t| t.s.range == r)); }
            for n in [3, 4] { print!("  | {n} bots {:.0}", part(&|t| t.s.n == n)); }
            for n in [0, 2, 4] { print!("  | ping {n} {:.0}", part(&|t| t.s.ping == n)); }
            for l in [Land::Flat, Land::Peaks, Land::Roof, Land::Nether] { print!("  | {} {:.0}", l.name(), part(&|t| lands[t.land].land == l)); }
            println!();
        }
    }
}

/// Compares plans on fights that the search didn't fly, of the kinds that it knows. Plans come from a file: a name, then the dials.
pub fn judge() {
    let only = env("ROOF", 0.) > 0.;
    let lands: Vec<World> = (0..3).flat_map(|k| if only { [Land::Nether, Land::Roof, Land::Roof, Land::Nether] } else { [Land::Flat, Land::Peaks, Land::Roof, Land::Nether] }.map(|l| World::new(l, 200 + k))).collect();
    let tasks = lots(&mut Rng::new(99), env("FIGHTS", 800.) as usize, lands.len());
    let mut rows: Vec<(String, Option<Dials>)> = vec![];
    if env("TODAY", 1.) > 0. { rows.push(("today".into(), None)); rows.push(("today, again".into(), None)); }
    rows.extend(given());
    table(&rows, &tasks, &lands);
}

/// Kinds, lands and seeds that the search never saw. Every kind from every start over every land, equally often.
fn unseen(kinds: &[Kind], lands: usize, each: usize, seed: u64) -> Vec<Task> {
    let g = &mut Rng::new(seed);
    let mut all = vec![];
    for start in [Start::Ring, Start::Camp, Start::Posts, Start::Tail] { for kind in kinds { for land in 0..lands { for _ in 0..each {
        let range = [320f64, 192.][g.below(2) as usize].min(env("SIGHT", 1e3));
        all.push(Task { s: Setup { n: 3, start, kind: *kind, eyes: if g.unit() < 0.5 { Eyes::Screen } else { Eyes::All }, range, sight: range, ping: [0, 2, 4][g.below(3) as usize] + env("LAG", 0.) as i32, shake: env("SHAKE", 0.1), react: 4, fights: true, ticks: 2400 }, land, seed: 5_000_000 + g.below(1 << 30) });
    } } } }
    all
}

/// The plans of a file on what the search never saw.
pub fn last() {
    let lands: Vec<World> = [(Land::Ravines, 300), (Land::Islands, 301), (Land::Peaks, 302), (Land::Nether, 303)].map(|(l, s)| World::new(l, s + 10 * env("BLOCK", 0.) as u64)).into();
    let hidden = [Kind::Old(Style::Sly), Kind::Split, Kind::Feint, Kind::Pearl, Kind::Smart];
    let mut rows: Vec<(String, Option<Dials>)> = if env("TODAY", 1.) > 0. { vec![("today".into(), None), ("today, again".into(), None)] } else { vec![] };
    rows.extend(given());
    let each = env("EACH", 6.) as usize;
    let only = env("ONLY", 0.) as usize; // 1 for the ones it never saw
    for (what, kinds) in [("runners it never saw, over land it never saw", &hidden[..]), ("runners it practised on, over land it never saw", &SEEN[..])].into_iter().take(if only > 0 { only } else { 2 }) {
        println!("{what}");
        let mut tasks = unseen(kinds, lands.len(), each, 777 + env("BLOCK", 0.) as u64);
        // Over only one of the lands, by its number.
        let land = env("LAND", -1.);
        tasks.retain(|t| land < 0. || t.land as f64 == land);
        for (name, d) in &rows {
            let o = fly(&tasks, &lands, &|w: &World, s: &Setup| match d { Some(d) => plan(w, s, d), None => Plan { again: name.contains("again"), ..today(w, s) } });
            let pc = |f: &dyn Fn(&Task) -> bool, h: &dyn Fn(&Outcome) -> bool| { let v: Vec<&Outcome> = tasks.iter().zip(&o).filter(|(t, _)| f(t)).map(|(_, o)| o).collect(); 100. * v.iter().filter(|o| h(o)).count() as f64 / v.len().max(1) as f64 };
            let hit = |o: &Outcome| o.first.is_some();
            let mut t: Vec<f64> = o.iter().filter_map(|o| o.first).map(|t| t as f64 / 20.).collect();
            t.sort_by(f64::total_cmp);
            println!("  {name:<14} {} fights  touched {:.1}%  3 hits {:.1}%  round {:.0}%  after {:.0} s  lost {:.3} of a bot, {:.4} by itself  walls {:.2}  runner crashed {:.0}%  rockets {:.0}", o.len(), pc(&|_| true, &hit), pc(&|_| true, &|o| o.third.is_some()), pc(&|_| true, &|o| o.round.is_some()), t.get(t.len() / 2).unwrap_or(&f64::NAN), o.iter().map(|o| o.lost as f64).sum::<f64>() / o.len() as f64, o.iter().map(|o| o.fell as f64).sum::<f64>() / o.len() as f64, o.iter().map(|o| o.walls as f64).sum::<f64>() / o.len() as f64, pc(&|_| true, &|o| o.crashed && o.first.is_none()), o.iter().map(|o| o.rockets).sum::<f64>() / o.len() as f64);
            println!("      {}", [Start::Ring, Start::Camp, Start::Posts, Start::Tail].map(|s| format!("{s:?} {:.0}", pc(&|t| t.s.start == s, &hit))).join("  "));
            println!("      {}", kinds.iter().map(|k| format!("{} {:.0}", k.name(), pc(&|t| t.s.kind == *k, &hit))).collect::<Vec<_>>().join("  "));
            println!("      {}", lands.iter().enumerate().map(|(i, l)| format!("{} {:.0}", l.land.name(), pc(&|t| t.land == i, &hit))).collect::<Vec<_>>().join("  "));
        }
    }
}

/// Looks for the numbers of a [`Kind::Tuned`] runner that get it away from one plan most often.
pub fn dodge() {
    use crate::mind::TUNED;
    let lands: Vec<World> = [(Land::Flat, 400), (Land::Peaks, 401), (Land::Nether, 402)].map(|(l, s)| World::new(l, s)).into();
    let g = &mut Rng::new(env("SEED", 5.) as u64);
    let dials = std::env::var("DIALS").ok().map(|_| best(true));
    let of = |w: &World, s: &Setup| match &dials { Some(d) => plan(w, s, d), None => Plan { again: true, ..today(w, s) } };
    let normal = |g: &mut Rng| (0..12).map(|_| g.unit()).sum::<f64>() - 6.;
    let mut mid = TUNED.map(|d| (d.0 + d.1) / 2.);
    let mut wide = TUNED.map(|d| (d.1 - d.0) * 0.3);
    let (many, keep) = (env("MANY", 40.) as usize, env("KEEP", 8.) as usize);
    for round in 0..env("ROUNDS", 12.) as usize {
        let base = unseen(&[Kind::Line], lands.len(), env("EACH", 5.) as usize, 9000 + round as u64);
        let mut all: Vec<(f64, [f64; 12])> = (0..many).map(|i| {
            let d: [f64; 12] = std::array::from_fn(|k| if i == 0 { mid[k] } else { (mid[k] + wide[k] * normal(g)).clamp(TUNED[k].0, TUNED[k].1) });
            let tasks: Vec<Task> = base.iter().map(|t| Task { s: Setup { kind: Kind::Tuned(d), ..t.s.clone() }, land: t.land, seed: t.seed }).collect();
            let o = fly(&tasks, &lands, &of);
            (o.iter().map(|o| score(o, 2400) + if o.crashed { 0.7 } else { 0. }).sum::<f64>() / o.len() as f64, d)
        }).collect();
        all.sort_by(|a, b| a.0.total_cmp(&b.0));
        for k in 0..12 {
            let v: Vec<f64> = all[..keep].iter().map(|a| a.1[k]).collect();
            let m = v.iter().sum::<f64>() / keep as f64;
            let s = (v.iter().map(|x| (x - m).powi(2)).sum::<f64>() / keep as f64).sqrt();
            (mid[k], wide[k]) = (0.2 * mid[k] + 0.8 * m, (0.3 * wide[k] + 0.7 * s).max((TUNED[k].1 - TUNED[k].0) * 0.03));
        }
        println!("round {round}: best {:.3}, kept {:.3}  TUNED={}", all[0].0, all[..keep].iter().map(|a| a.0).sum::<f64>() / keep as f64, mid.iter().map(|x| format!("{x:.2}")).collect::<Vec<_>>().join(","));
    }
    // And on fights that this search didn't fly.
    let tasks = unseen(&[Kind::Tuned(mid)], lands.len(), 40, 31337);
    for (what, again) in [("this plan", false), ("today, again", true)] {
        let o = fly(&tasks, &lands, &|w: &World, s: &Setup| if again { Plan { again: true, ..today(w, s) } } else { of(w, s) });
        println!("{what}: touched {:.1}% of {}, {}", 100. * o.iter().filter(|o| o.first.is_some()).count() as f64 / o.len() as f64, o.len(), [Start::Ring, Start::Camp, Start::Posts, Start::Tail].map(|s| { let v: Vec<_> = tasks.iter().zip(&o).filter(|(t, _)| t.s.start == s).collect(); format!("{s:?} {:.0}", 100. * v.iter().filter(|(_, o)| o.first.is_some()).count() as f64 / v.len() as f64) }).join("  "));
    }
}
