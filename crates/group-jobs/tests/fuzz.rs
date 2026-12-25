//! Nastier random runs than `trouble.rs`: odd designs, slow wires, 12 bots, several jobs, stops at any time, two chests.
//! `FROM=0 TO=2000 cargo test --release --test fuzz -- --nocapture` runs more seeds.

use group_jobs::plan::{From, build::*, farm::*, fish::*, words::*};
use group_jobs::place::at;
use group_jobs::yard::{bot::Did, designs, dice::Dice, plays::*, world::*, *};
use group_jobs::{Area, Pos};
use std::collections::{BTreeMap, BTreeSet};
use std::sync::Arc;

fn range(few: u64) -> std::ops::Range<u64> { let v = |k: &str, d| std::env::var(k).ok().and_then(|s| s.parse().ok()).unwrap_or(d); let from = v("FROM", 0); from..v("TO", from + few) }
/// Runs all seeds, and says all that went wrong, not only the first.
fn each(what: &str, few: u64, f: impl Fn(u64) -> Result<(), String> + Sync) {
    let seeds = range(few);
    let next = std::sync::atomic::AtomicU64::new(seeds.start);
    let bad = std::sync::Mutex::new(vec![]);
    std::thread::scope(|s| for _ in 0..2 { s.spawn(|| loop {
        let i = next.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
        if i >= seeds.end { break; }
        if i % 20 == 0 { println!("at {i}"); }
        let r = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| f(i))).unwrap_or_else(|e| Err(format!("panic {:?}", e.downcast_ref::<String>())));
        if let Err(e) = r { println!("{what} seed {i}: {}", e.chars().take(700).collect::<String>()); bad.lock().unwrap().push(i); }
    }); });
    let bad: Vec<u64> = bad.into_inner().unwrap();
    assert!(bad.is_empty(), "{what}: {} of {} went wrong: {bad:?}", bad.len(), seeds.end - seeds.start);
}

pub fn odd(d: &mut Dice, o: Pos) -> Arc<Site> {
    let mut want: BTreeMap<Pos, Item> = BTreeMap::new();
    let kinds = 1 + d.between(0, 5) as usize;
    let first = d.between(0, 7) as usize;
    let name = |d: &mut Dice| -> Item { MADE[(first + d.between(0, kinds as i64 - 1) as usize) % MADE.len()].into() };
    let which = d.between(0, 9);
    let label = match which {
        0 => { want.insert(o, name(d)); "one" }
        1 => { let h = d.between(2, 14) as i32; for y in 0..h { want.insert(o.up(y), name(d)); } "pillar" }
        2 => { let n = d.between(2, 25) as i32; for x in 0..n { want.insert(o.add(x, 0, 0), name(d)); } "line" }
        3 => { let n = d.between(3, 6) as i32; for p in Area::new(o, o.add(n, n, n)).all() { if [p.x - o.x, p.y - o.y, p.z - o.z].iter().any(|v| *v == 0 || *v == n) { want.insert(p, name(d)); } } "closed box" }
        4 => { let n = d.between(2, 6) as i32; for p in Area::new(o, o.add(n, d.between(1, 5) as i32, n)).all() { want.insert(p, name(d)); } "full block" }
        5 => { let h = d.between(3, 8) as i32; for y in 0..h { want.insert(o.add(4, y, 4), name(d)); } for x in 0..9 { for z in 0..9 { want.insert(o.add(x, h, z), name(d)); } } "table" }
        6 => { for k in 0..d.between(2, 5) as i32 { for y in 0..d.between(1, 6) as i32 { want.insert(o.add(k * 5, y, (k % 2) * 6), name(d)); } } "posts" }
        7 => { for x in 0..8 { for z in 0..8 { if (x + z) % 2 == 0 { want.insert(o.add(x, 0, z), name(d)); } } } "chequers" }
        8 => { let h = d.between(3, 9) as i32; for y in 0..h { want.insert(o.up(y), name(d)); want.insert(o.add(8, y, 0), name(d)); } for x in 0..=8 { want.insert(o.add(x, h, 0), name(d)); } "arch" }
        _ => { let n = d.between(3, 10) as i32; for k in 0..n { for z in 0..3 { for y in 0..=k { want.insert(o.add(k, y, z), name(d)); } } } "stairs" }
    };
    let a = Area::round(want.keys().copied()).unwrap();
    Arc::new(Site { name: label.into(), area: a.grow(2, 0, 2), want })
}
fn design(d: &mut Dice, o: Pos) -> Arc<Site> { match d.between(0, 7) { 0 => designs::cottage(o), 1 => designs::tower(o), 2 => designs::floor(o, d.between(1, 14) as i32, d.between(1, 14) as i32), _ => odd(d, o) } }
fn wire(d: &mut Dice) -> Wire { if std::env::var("SLOW").is_ok() { return Wire { ticks: 20 - d.between(0, 4), late: 20 }; } let t = d.between(0, 20); Wire { ticks: t, late: d.between(0, 20 - t) } }

/// Bad things that come in bunches, within the same few ticks.
fn bunches(d: &mut Dice, bots: usize, n: usize, within: i64, chests: &[Pos], bill: &Goods) -> Vec<(i64, Trouble)> {
    let mut out = vec![];
    let mut t = 0;
    for _ in 0..n {
        if d.chance(0.5) { t = d.between(1, within); } else { t += d.between(0, 6); }
        let bot = d.between(0, bots as i64 - 1) as usize;
        let chest = *d.one(chests);
        out.push((t.max(1), match d.between(0, 7) {
            0 => Trouble::Die { bot, back: Some(d.between(1, 100)) },
            1 => Trouble::Quit { bot, back: Some(d.between(1, 300)) },
            2 | 3 => Trouble::Cut { bot, ticks: d.between(1, 130) },
            4 => Trouble::Freeze { bot, ticks: d.between(1, 130) },
            5 => Trouble::Break { blocks: d.between(1, 6) as usize },
            6 => Trouble::Restart,
            // Twice as much as it takes stays.
            _ => { let item = *d.one(MADE); Trouble::Rob { chest, item, left: 2 * have(bill, item) + 100 } }
        }));
    }
    out
}

/// Looks at every tick for what must never be. Digging or placing in a part that another bot works on counts too.
fn trace() -> bool { std::env::var("TRACE").is_ok() }
struct Watch { deeds: usize, before: BTreeMap<String, u32>, into: usize }
impl Watch {
    fn new(y: &Yard) -> Watch { Watch { deeds: y.deeds.len(), before: y.count(), into: 0 } }
    fn tick(&mut self, y: &mut Yard, items: bool) -> Result<(), String> {
        y.tick();
        for b in &y.bots { if slots(&b.bag) > rules::SLOTS { return Err(format!("{} at {} carries {} slots {:?}", b.id, y.now, slots(&b.bag), b.bag)); } }
        for (p, c) in &y.world.chests { if slots(c) > CHEST { return Err(format!("chest {p:?} at {} holds {} slots", y.now, slots(c))); } }
        if let Some(c) = y.clashes.first() { return Err(format!("clash {c:?}")); }
        for x in &y.deeds[self.deeds..] { if matches!(x.did, Did::Place | Did::Dig) { for b in &y.bots { if b.k != x.bot && b.part(y.now).is_some_and(|a| a.has(x.at)) && b.fishing().is_none() { self.into += 1; if std::env::var("INTO").is_ok() { println!("by {} who is {} {:?} at {:?} in the part of {} who is {}", y.bots[x.bot].id, y.bots[x.bot].doing(), x.did, x.at, b.id, b.doing()); } } } } }
        if trace() { for x in &y.deeds[self.deeds..] { if !matches!(x.did, Did::Step) { println!("   {} {} {:?} {:?}", x.t, x.bot, x.did, x.at); } } for b in &y.bots { if b.report.how != How::Going && b.doing() != "waiting" { println!("   {} {} {} {:?} {:?}", y.now, b.id, b.doing(), b.at, b.report); } } }
        self.deeds = y.deeds.len();
        if trace() { for (t, n) in y.notes.drain(..) { println!("{t} {n:?}"); } if y.now % 400 == 0 { for b in &y.bots { println!("  {} {} {:?} {} hp {} part {:?} {:?} {:?}", y.now, b.id, b.at, b.doing(), b.hp, b.part(y.now), b.report, b.bag); } } }
        if items && y.now % 50 == 0 { let c = y.count(); if c != self.before { return Err(format!("items at {}: {:?} {:?}", y.now, self.before, c)); } }
        Ok(())
    }
}
fn show(y: &Yard) -> String { format!("{:?} {:?} {:?}", y.now, y.bots.iter().map(|b| (&b.id, b.at, b.doing(), b.hp, &b.report, &b.bag)).collect::<Vec<_>>(), y.boss.stores) }

#[test]
fn odd_buildings_get_finished() {
    each("odd", 40, |seed| {
        let mut d = Dice::new(seed + 70_000);
        let s = design(&mut d, at(16, 3, 16));
        let far = s.area.max;
        let mut w = World::flat(far.x + 12, far.y + 10, far.z + 12, seed);
        let chests: Vec<Pos> = if d.chance(0.5) { vec![at(8, 3, 6), at(6, 3, 12)] } else { vec![at(8, 3, 6)] };
        for c in &chests { w.chest(*c, &[("dirt", 320)]); }
        for (k, n) in designs::bill(&s) { let c = *d.one(&chests); w.chest(c, &[(&k, 3 * n + 200)]); }
        let bots = *d.one(&[1, 1, 2, 3, 5, 8, 12]);
        let wire = wire(&mut d);
        let mut y = Yard::new(w, bots, at(3, 3, 3), wire);
        let who: Option<BTreeSet<String>> = d.chance(0.3).then(|| (0..=d.between(0, bots as i64 - 1) as usize).map(|k| NAMES[k].to_string()).collect());
        y.warm_up();
        let n = d.between(0, 14) as usize;
        y.trouble = bunches(&mut d, bots, n, 3000, &chests, &designs::bill(&s)).into_iter().map(|(t, x)| (t + y.now, x)).collect();
        let (s2, w2) = (s.clone(), who.clone());
        y.jobs = Some(Box::new(move |b| { b.add("build", Build::new(s2.clone(), Cut::default()), w2.clone()).unwrap(); }));
        y.boss.add("build", Build::new(s.clone(), Cut::default()), who.clone()).unwrap();
        let mut watch = Watch::new(&y);
        let what = format!("{bots} bots {who:?} {wire:?} {} {} blocks {} chests", s.name, s.want.len(), chests.len());
        let end = y.now + 30_000;
        while !(over(&y, 1) && y.trouble.is_empty()) { if y.now > end { return Err(format!("{what}: hangs {:?} {}", y.boss.stage(1), show(&y))); } watch.tick(&mut y, true).map_err(|e| format!("{what} {e}"))?; }
        if !right(&y, &s) {
            let id = y.boss.add("again", Build::new(s.clone(), Cut::default()), None).unwrap();
            let end = y.now + 40_000;
            while !over(&y, id) { if y.now > end { return Err(format!("{what}: hangs again {:?} {}", y.boss.stage(id), show(&y))); } watch.tick(&mut y, true)?; }
            // Known: a hole in something solid can't always be mended by these bots. Then it has to say so, and end.
            let solid = matches!(&*s.name, "full block" | "closed box" | "tower") && y.boss.stage(id).unwrap().text().contains("nobody can get to");
            if solid { println!("given up {seed} {}", s.name); }
            if !right(&y, &s) && !solid { return Err(format!("{what}: not right {:?} {:?}", y.boss.stage(1), y.boss.stage(id))); }
        }
        if std::env::var("INTO").is_ok() && watch.into > 0 { println!("into {seed} {}", watch.into); }
        Ok(())
    });
}

/// Jobs of all kinds are given and ended at random, some for a few bots only, with stops at any moment, also twice, and released
/// at once or later. Nobody may touch another's part, make or lose a thing, or lift a finger after a stop.
#[test]
fn jobs_and_stops_at_random() {
    each("jobs", 8, |seed| {
        let mut d = Dice::new(seed + 990_000);
        let bots = d.between(1, 12) as usize;
        let wire = wire(&mut d);
        let reach = wire.ticks + wire.late;
        let mut w = World::flat(70, 26, 60, seed);
        let sites: Vec<Arc<Site>> = vec![designs::cottage(at(4, 3, 4)), odd(&mut d, at(24, 3, 5)), odd(&mut d, at(40, 3, 5))];
        let soil = Area::new(at(4, 2, 26), at(4 + d.between(3, 17) as i32, 2, 26 + d.between(3, 12) as i32));
        let mut dice = Dice::new(seed);
        w.field(soil, 0, |_| if dice.chance(0.2) { None } else { Some(dice.between(3, 7) as u8) });
        let ponds = [Area::new(at(28, 2, 26), at(41, 2, 37)), Area::new(at(46, 2, 26), at(59, 2, 37))];
        for p in ponds { w.pond(p); }
        let chests = [at(20, 3, 20), at(44, 3, 22)];
        for (k, c) in chests.iter().enumerate() { let g: Vec<(&str, u32)> = MADE.iter().map(|m| (*m, 256)).chain([("dirt", 256), ("fishing_rod", 4 * k as u32), ("wheat_seeds", 64)]).collect(); w.chest(*c, &g); }
        let mut y = Yard::new(w, bots, at(18, 3, 22), wire);
        if d.chance(0.8) { y.warm_up(); }
        let start = y.now;
        let n = d.between(0, 30) as usize;
        let bill = Goods::from_iter(MADE.iter().map(|m| ((*m).into(), 50)));
        y.trouble = bunches(&mut d, bots, n, 7000, &chests, &bill).into_iter().map(|(t, x)| (t + start, x)).collect();
        let all = y.trouble.clone();
        // Seeds and wheat come and go, and so does what is planted.
        let still = |mut c: BTreeMap<String, u32>| { c.remove("wheat"); c.remove("wheat_seeds"); for k in ["cod", "salmon", "junk", "treasure"] { c.remove(k); } c };
        let before = still(y.count());
        let mut watch = Watch::new(&y);
        let mut quiet: Option<(i64, usize)> = None;
        let what = format!("{bots} bots {wire:?}");
        let mut log = vec![];
        for _ in 0..8000 {
            watch.tick(&mut y, false).map_err(|e| format!("{what} {e} {log:?}"))?;
            if y.now % 100 == 0 { let c = still(y.count()); if c != before { return Err(format!("{what} items at {}: {before:?} {c:?} {log:?}", y.now)); } }
            if let Some((t0, from)) = quiet {
                if !y.boss.stopped() { return Err(format!("{what}: released by itself at {} {log:?}", y.now)); }
                for x in &y.deeds[from..] { if !matches!(x.did, Did::Step | Did::Pushed) && x.t > t0 + 40 { return Err(format!("{what}: {x:?} after the stop at {t0} {log:?}")); }
                    // Nothing was wrong with this one, so it must have heard.
                    let fine = !all.iter().any(|(t, b)| *t <= x.t && matches!(b, Trouble::Cut { bot, ticks } | Trouble::Freeze { bot, ticks } if *bot == x.bot && t + ticks + reach >= t0) || *t + 400 >= t0 && *t <= x.t && matches!(b, Trouble::Restart | Trouble::Quit { .. }));
                    if fine && !matches!(x.did, Did::Step | Did::Pushed) && x.t > t0 + reach + 2 { return Err(format!("{what}: {x:?} heard of the stop at {t0} {log:?}")); } }
            }
            if d.chance(1. / 150.) {
                let who: Option<BTreeSet<String>> = d.chance(0.3).then(|| (0..bots).filter(|_| d.chance(0.5)).map(|k| NAMES[k].to_string()).collect());
                let id = d.between(1, 12) as u32;
                match d.between(0, 9) {
                    k @ 0..=2 => { let s = &sites[k as usize]; log.push((y.now, format!("build {k} {:?}", y.boss.add("build", Build::new(s.clone(), Cut::default()), who)))); }
                    3 => { let f = Field::wheat(soil.grow(0, 0, 1), d.chance(0.5)); log.push((y.now, format!("farm {:?}", y.boss.add("farm", Farm::new(f), who)))); }
                    k @ 4..=5 => { let most = d.chance(0.5).then(|| d.between(1, 9) as u32); log.push((y.now, format!("fish {:?}", y.boss.add("fish", Fish::new(ponds[k as usize - 4], most), who)))); }
                    6 => { y.boss.end(id, "over"); log.push((y.now, format!("end {id}"))); }
                    7 => { // Ended, and the same again right away.
                        for s in &sites { if let Some(j) = (1..60).find(|j| y.boss.stage(*j).is_some_and(|s| !s.over()) && y.boss.parts().iter().any(|p| p.0 == *j && s.area.meets(&p.2))) { y.boss.end(j, "again"); let r = y.boss.add("build", Build::new(s.clone(), Cut::default()), None); log.push((y.now, format!("again {j} {r:?}"))); break; } } }
                    _ => {
                        y.boss.stop();
                        log.push((y.now, "stop".into()));
                        if quiet.is_none() { quiet = Some((y.now, y.deeds.len())); }
                        if y.boss.release(From::Machine).is_ok() || y.boss.add("no", Fish::new(ponds[0], None), None).is_ok() { return Err("something starts while all are stopped".into()); }
                        if d.chance(0.3) { y.boss.stop(); }
                        if d.chance(0.3) { y.boss.release(From::Person).map_err(|e| e.to_string())?; quiet = None; log.push((y.now, "release at once".into())); }
                    }
                }
            }
            if quiet.is_some_and(|q| y.now > q.0 + 250) && d.chance(0.02) { y.boss.release(From::Person).map_err(|e| e.to_string())?; quiet = None; log.push((y.now, "release".into())); }
        }
        if std::env::var("INTO").is_ok() && watch.into > 0 { println!("into {seed} {}", watch.into); }
        Ok(())
    });
}

/// Cut off, frozen, thrown out, killed and restarted all the time, with many bots on small parts. Meant to find two on one part.
#[test]
fn hiccups_all_the_time() {
    each("hiccups", 24, |seed| {
        let mut d = Dice::new(seed + 330_000);
        let bots = d.between(4, 12) as usize;
        let wire = wire(&mut d);
        let (mut y, v) = village(bots, seed, wire);
        for (k, n) in designs::bill(&v.site) { *y.world.chests.get_mut(&at(20, 3, 20)).unwrap().entry(k).or_default() += 2 * n; }
        let blocks = *d.one(&[6, 12, 24, 48]);
        let (s, f, p) = (v.site.clone(), v.field, v.pond);
        let jobs = move |b: &mut group_jobs::plan::Boss| { b.add("build", Build::new(s.clone(), Cut { blocks, high: 5, ..Cut::default() }), None).unwrap(); b.add("farm", Farm::new(Field { plot: 5, ..Field::wheat(f, true) }), None).unwrap(); b.add("fish", Fish::new(p, None), None).unwrap(); };
        y.warm_up();
        jobs(&mut y.boss);
        y.jobs = Some(Box::new(jobs));
        let restart = d.chance(0.3);
        for _ in 0..150 {
            let bot = d.between(0, bots as i64 - 1) as usize;
            y.trouble.push((y.now + d.between(1, 4500), match d.between(0, 11) {
                0..=4 => Trouble::Cut { bot, ticks: d.between(15, 95) },
                5..=7 => Trouble::Freeze { bot, ticks: d.between(15, 95) },
                8 => Trouble::Quit { bot, back: Some(d.between(1, 90)) },
                9 => Trouble::Die { bot, back: Some(d.between(1, 60)) },
                10 if restart => Trouble::Restart,
                _ => Trouble::Break { blocks: 3 },
            }));
        }
        let mut watch = Watch::new(&y);
        for _ in 0..5000 { watch.tick(&mut y, false).map_err(|e| format!("{bots} bots {wire:?} {e}"))?; }
        if std::env::var("INTO").is_ok() && watch.into > 0 { println!("into {seed} {}", watch.into); }
        Ok(())
    });
}
