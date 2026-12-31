use group_jobs::yard::{self, designs, plays::*, *};
use group_jobs::plan::{build::Cut, words::*};

fn main() {
    let a: Vec<String> = std::env::args().skip(1).collect();
    let n: usize = a.get(1).and_then(|s| s.parse().ok()).unwrap_or(1);
    match a.first().map(String::as_str) {
        Some("show") => for s in [designs::cottage(group_jobs::place::at(0, 0, 0)), designs::hall(group_jobs::place::at(0, 0, 0)), designs::tower(group_jobs::place::at(0, 0, 0))] { println!("{} {} blocks: {}", s.name, s.want.len(), say(&designs::bill(&s))); if n > 1 { println!("{}", designs::show(&s)); } },
        Some("build") => {
            let d = design(a.get(2));
            let all = a.get(3).is_some_and(|s| s == "all");
            let (t, y, s) = build_time(d, n, a.get(4).and_then(|s| s.parse().ok()).unwrap_or(1), Wire::default(), &Cut { all, ..Cut::default() }, vec![]);
            for (t, n) in &y.notes { if !matches!(n, group_jobs::plan::Note::Work { .. } | group_jobs::plan::Note::Job { stage: group_jobs::plan::Stage::Going(_), .. }) { println!("{t} {n:?}"); } }
            println!("{t:?} {} right {} clashes {} steps {} placed {} dug {}", y.now, right(&y, &s), y.clashes.len(), y.done(yard::bot::Did::Step), y.done(yard::bot::Did::Place), y.done(yard::bot::Did::Dig));
            let (need, extra) = yard::bot::Bot::compare(&y.world, &yard::way::Grid::new(&s), s.area);
            println!("missing {:?}\nwrong {:?}", &need[..need.len().min(8)], &extra[..extra.len().min(8)]);
            if std::env::var("DEEDS").is_ok() { for d in y.deeds.iter().rev().filter(|d| d.did != yard::bot::Did::Step).take(60).collect::<Vec<_>>().iter().rev() { println!("{} {} {:?} {:?} {:?}", d.t, d.bot, d.did, d.at, s.want.get(&d.at)); } }
            for b in &y.bots { println!("{} {:?} {:?} {:?} {}", b.id, b.at, b.time, b.report, say(&b.bag)); }
        }
        // One line for each number of bots, over some seeds.
        Some("many") => {
            let d = design(a.get(2));
            let seeds: u64 = a.get(3).and_then(|s| s.parse().ok()).unwrap_or(4);
            let cut = Cut { all: a.get(4).is_some_and(|s| s == "all"), blocks: a.get(5).and_then(|s| s.parse().ok()).unwrap_or(48), high: a.get(6).and_then(|s| s.parse().ok()).unwrap_or(10), ..Cut::default() };
            let jobs: Vec<(usize, u64)> = (1..=n).flat_map(|b| (0..seeds).map(move |s| (b, s + 1))).collect();
            let got = spread(jobs, |(b, s)| { let (t, y, _) = build_time(d, b, s, Wire::default(), &cut, vec![]); (b, s, t, y.clashes.len(), y.bots.iter().fold([0; 4], |a, b| [a[0] + b.time.walk, a[1] + b.time.work, a[2] + b.time.chest, a[3] + b.time.wait])) });
            for b in 1..=n { let r: Vec<_> = got.iter().filter(|g| g.0 == b).collect(); println!("{b}: {:?} clashes {} walk/work/chest/wait of the first {:?}", r.iter().map(|g| g.2.map_or(-1, |t| t / 20)).collect::<Vec<_>>(), r.iter().map(|g| g.3).sum::<usize>(), r[0].4); }
        }
        // Houses from files, each bot with everything in its bag, cut as the controller cuts them. Says how long it took, and how
        // much of the time somebody had no part. With SHOW a line for each bot, a letter for each second.
        Some("crew") => {
            let seeds: u64 = a.get(2).and_then(|s| s.parse().ok()).unwrap_or(1);
            let show = std::env::var("SHOW").is_ok();
            let texts: Vec<(String, String)> = a.iter().skip(3).map(|f| (f.clone(), if ["cottage", "hall", "tower"].contains(&f.as_str()) { String::new() } else { std::fs::read_to_string(f).expect("a file") })).collect();
            let jobs: Vec<(usize, u64)> = (0..texts.len()).flat_map(|f| (0..seeds).map(move |s| (f, s + 11))).collect();
            let got = spread(jobs, |(f, seed)| {
                let (mut y, s) = stocked(|o| if texts[f].1.is_empty() { design(Some(&texts[f].0))(o) } else { designs::read(o, &texts[f].1) }, n, seed, Wire::default());
                y.warm_up();
                let id = y.boss.add("build", group_jobs::plan::build::Build::new(s.clone(), Cut::for_crew(s.want.len(), n)), None).expect("not stopped");
                let (from, mut idle, mut rows, mut says, mut first) = (y.now, 0, vec![String::new(); n], vec![], None);
                // So many blocks are gone when it is looked over, as it goes in the game.
                let gone: usize = std::env::var("GONE").ok().and_then(|n| n.parse().ok()).unwrap_or(0);
                let mut watch = |y: &Yard, until_look: bool| {
                    idle += y.bots.iter().filter(|b| !matches!(letter(b), 'b' | 'f')).count() as i64;
                    if first.is_none() && y.boss.stage(id).is_some_and(|s| s.text().contains("look it all over")) { first = Some((y.now - from, idle)); }
                    if (y.now - from) % 20 == 0 { for (r, b) in rows.iter_mut().zip(&y.bots) { r.push(letter(b)); } if let Some(t) = y.boss.stage(id).map(|s| s.text().to_string()) && says.last().is_none_or(|(_, l)| *l != t) { says.push(((y.now - from) / 20, t)); } }
                    over(y, id) || until_look && first.is_some()
                };
                y.run(12_000, |y| watch(y, true));
                if gone > 0 { y.trouble.push((y.now, Trouble::Break { blocks: gone })); }
                y.run(12_000, |y| watch(y, false));
                (f, (y.now - from) / 20, idle / 20, over(&y, id) && right(&y, &s), y.clashes.len(), rows, says, first.unwrap_or_default())
            });
            let (mut secs, mut idle, mut good) = (0, 0, 0);
            for g in &got {
                secs += g.1; idle += g.2; good += usize::from(g.3);
                if show { println!("{} {} s, {} s without a part{}", texts[g.0].0, g.1, g.2, if g.3 { "" } else { ", NOT RIGHT" }); for r in &g.5 { println!("   {r}"); } println!("   {}", g.6.iter().map(|(t, s)| format!("{t} {s}")).collect::<Vec<_>>().join("; ")); }
            }
            println!("{n} bots: {:.1} s each, {:.1} bot-seconds without a part of {:.1}, right {good} of {}, clashes {}; until the first look {:.1} s with {:.1}", secs as f64 / got.len() as f64, idle as f64 / got.len() as f64, (secs * n as i64) as f64 / got.len() as f64, got.len(), got.iter().map(|g| g.4).sum::<usize>(), got.iter().map(|g| g.7.0).sum::<i64>() as f64 / 20. / got.len() as f64, got.iter().map(|g| g.7.1).sum::<i64>() as f64 / 20. / got.len() as f64);
        }
        // N bots and all of these houses at once: how long until the last one stands.
        Some("town") => {
            let seeds: u64 = a.get(2).and_then(|s| s.parse().ok()).unwrap_or(1);
            let texts: Vec<String> = a.iter().skip(3).map(|f| std::fs::read_to_string(f).expect("a file")).collect();
            let got = spread((11..11 + seeds).collect(), |seed| {
                let made: Vec<_> = texts.iter().map(|t| move |o| designs::read(o, t)).collect();
                let (mut y, sites) = town(&made.iter().map(|d| d as &dyn Fn(group_jobs::Pos) -> _).collect::<Vec<_>>(), n, seed, Wire::default());
                y.warm_up();
                let ids: Vec<u32> = sites.iter().map(|s| y.boss.add("build", group_jobs::plan::build::Build::new(s.clone(), Cut::for_crew(s.want.len(), n)), None).expect("not stopped")).collect();
                let (from, mut idle, mut ends) = (y.now, 0, vec![0; ids.len()]);
                y.run(40_000, |y| {
                    idle += y.bots.iter().filter(|b| !matches!(letter(b), 'b' | 'f')).count() as i64;
                    for (e, id) in ends.iter_mut().zip(&ids) { if *e == 0 && over(y, *id) { *e = (y.now - from) / 20; } }
                    !ends.contains(&0)
                });
                if std::env::var("SHOW").is_ok() { for (s, id) in sites.iter().zip(&ids) { let (need, extra) = yard::bot::Bot::compare(&y.world, &yard::way::Grid::new(s), s.area); println!("{seed} {:?}: {:?} missing {:?} wrong {:?}", s.area, y.boss.stage(*id), &need[..need.len().min(4)], &extra[..extra.len().min(4)]); } }
                ((y.now - from) / 20, idle / 20, sites.iter().all(|s| right(&y, s)), y.clashes.len(), ends)
            });
            let sum = |f: &dyn Fn(&(i64, i64, bool, usize, Vec<i64>)) -> i64| got.iter().map(f).sum::<i64>() as f64 / got.len() as f64;
            println!("{n} bots, {} houses: {:.0} s, {:.0} bot-seconds without a part of {:.0}, right {} of {}, clashes {}, a house stands after {:.0} s in the middle, first {:?}", texts.len(), sum(&|g| g.0), sum(&|g| g.1), sum(&|g| g.0 * n as i64), got.iter().filter(|g| g.2).count(), got.len(), sum(&|g| g.3 as i64), sum(&|g| g.4.iter().sum::<i64>() / g.4.len() as i64), got[0].4);
        }
        Some("farm") => {
            let size: i32 = a.get(2).and_then(|s| s.parse().ok()).unwrap_or(27);
            let plot: i32 = a.get(3).and_then(|s| s.parse().ok()).unwrap_or(9);
            let all = a.get(4).is_some_and(|s| s == "all");
            let jobs: Vec<(usize, u64)> = (1..=n).flat_map(|b| (1..=3).map(move |s| (b, s))).collect();
            let got = spread(jobs, |(b, s)| { let (t, y) = farm_time(size, b, s, Wire::default(), plot, all); (b, t, y.done(yard::bot::Did::Reap), y.done(yard::bot::Did::Plant), y.clashes.len(), y.bots.iter().fold([0; 4], |a, b| [a[0] + b.time.walk, a[1] + b.time.work, a[2] + b.time.chest, a[3] + b.time.wait]), y.world.chests[&CHEST_AT].clone(), y.notes.last().cloned(), y.boss.stage(1).cloned(), y.world.chests.values().map(|g| total(g)).sum::<u32>()) });
            for b in 1..=n { let r: Vec<_> = got.iter().filter(|g| g.0 == b).collect(); println!("{b}: {:?} reaped {} planted {} clashes {} {:?} chest {} {:?}", r.iter().map(|g| g.1.map_or(-1, |t| t / 20)).collect::<Vec<_>>(), r[0].2, r[0].3, r[0].4, r[0].5, say(&r[0].6), r[0].7); }
        }
        Some("fish") => for b in 1..=n { let (c, y) = fish_count(b, 1, Wire::default(), 72_000); println!("{b}: {c} an hour, clashes {}, {:?}", y.clashes.len(), y.notes.last()); },
        Some("village") => {
            let (mut y, v) = village(n, 1, Wire::default());
            y.warm_up();
            all_three(&v)(&mut y.boss);
            y.run(24_000, |_| false);
            for (t, n) in &y.notes { if !matches!(n, group_jobs::plan::Note::Work { .. } | group_jobs::plan::Note::Job { stage: group_jobs::plan::Stage::Going(_), .. }) { println!("{t} {n:?}"); } }
            println!("clashes {} right {} {}", y.clashes.len(), right(&y, &v.site), say(&y.world.chests[&group_jobs::place::at(20, 3, 20)]));
            for b in &y.bots { println!("{} {:?} {:?} {} {}", b.id, b.at, b.time, b.doing(), say(&b.bag)); }
        }
        // The timings of the README, on seeds that the settings weren't chosen on: 11 to 10 + SEEDS.
        Some("times") => {
            let seeds: u64 = a.get(3).and_then(|s| s.parse().ok()).unwrap_or(8);
            let what = a.get(2).map_or("cottage", String::as_str);
            let has = |w: &str| a.iter().skip(4).any(|s| s == w);
            let (rough, rich) = (has("rough"), has("rich"));
            let jobs: Vec<(usize, bool, u64)> = (1..=n).flat_map(|b| [false, true].into_iter().flat_map(move |all| (11..11 + seeds).map(move |s| (b, all, s)))).filter(|j| !j.1 || j.0 == 1 || what == "farm").collect();
            let got = spread(jobs, |(b, all, s)| if what == "farm" { let (t, y) = farm_time(27, b, s, Wire::default(), 7, all); (b, all, t, y.clashes.len(), y.notes.last().cloned(), y.boss.stage(1).cloned(), 0) } else {
                let mut dice = yard::dice::Dice::new(s ^ 991);
                let two = |d: &mut yard::dice::Dice| d.between(0, b as i64 - 1) as usize;
                // One dies, one loses its connection for 15 seconds, one freezes for 5.
                let mut trouble = if rough { vec![(700, Trouble::Die { bot: two(&mut dice), back: Some(60) }), (1100, Trouble::Cut { bot: two(&mut dice), ticks: 300 }), (1500, Trouble::Freeze { bot: two(&mut dice), ticks: 100 })] } else { vec![] };
                // Much more in the chest than it needs.
                if rich { for item in ["bricks", "cobblestone", "oak_planks", "oak_stairs", "stone_bricks", "deepslate_tiles", "glass", "oak_log", "spruce_planks"] { trouble.insert(0, (1, Trouble::Fill { chest: CHEST_AT, item, n: 400 })); } }
                let (t, y, _) = build_time(design(a.get(2)), b, s, Wire::default(), &Cut { all, ..Cut::default() }, trouble); (b, all, t, y.clashes.len(), y.notes.last().cloned(), y.boss.stage(1).cloned(), y.world.chests.values().map(|g| total(g)).sum::<u32>()) });
            if std::env::var("WHY").is_ok() { for g in got.iter().filter(|g| g.2.is_none()) { println!("{} {} {:?} {}", g.0, g.1, g.5, g.6); } }
            for all in [false, true] { for b in 1..=n {
                let r: Vec<_> = got.iter().filter(|g| g.0 == b && g.1 == all).collect();
                if r.is_empty() { continue; }
                let mut t: Vec<f64> = r.iter().filter_map(|g| Some(g.2? as f64 / 20.)).collect();
                t.sort_by(f64::total_cmp);
                let mid = if t.is_empty() { f64::NAN } else { (t[(t.len() - 1) / 2] + t[t.len() / 2]) / 2. };
                println!("{what} {} {b} middle {mid:.0} least {:.0} most {:.0} done {} of {} clashes {}", if all { "unsplit" } else { "split" }, t.first().unwrap_or(&0.), t.last().unwrap_or(&0.), t.len(), r.len(), r.iter().map(|g| g.3).sum::<usize>());
            } }
        }
        // Scenes for `pictures/make.py`: scenes DIR village|cottage|hall|tower N FROM TO STEP, in ticks since the order.
        Some("scenes") => {
            let (dir, what) = (a[1].clone(), a[2].as_str());
            let num = |i: usize| a[i].parse::<i64>().expect("a number");
            let (n, from, to, step) = (num(3) as usize, num(4), num(5), num(6).max(1));
            let (mut y, s, view) = if what == "village" { let (y, v) = village(n, 1, Wire::default()); (y, v, None) } else {
                let (mut y, s) = site(design(a.get(2)), n, 11, Wire::default());
                for c in y.world.chests.values_mut() { for g in c.values_mut() { *g += 400; } }
                let v = group_jobs::Area::new(group_jobs::place::at(1, 0, 1), group_jobs::place::at(s.area.max.x + 5, s.area.max.y + 3, s.area.max.z + 5));
                (y, Village { site: s, field: v, pond: v, view: v }, Some(v))
            };
            y.warm_up();
            if view.is_none() { all_three(&s)(&mut y.boss); } else { y.boss.add("build", group_jobs::plan::build::Build::new(s.site.clone(), Cut::default()), None).expect("not stopped"); }
            let start = y.now;
            y.run(from, |_| false);
            let mut k = 0;
            loop {
                let t = (y.now - start) / 20;
                let stands = s.site.want.iter().filter(|(p, b)| y.world.get(**p).name() == b.to_string()).count() as u32;
                let title = if view.is_none() { "Build, farm and fish at once".into() } else { format!("{n} {}", if n == 1 { "bot alone" } else { "bots together" }) };
                let mut bars = vec![("Built", stands, s.site.want.len() as u32)];
                if view.is_none() { bars.push(("Harvested", y.done(yard::bot::Did::Reap) as u32, 0)); bars.push(("Caught", y.done(yard::bot::Did::Catch) as u32, 0)); }
                std::fs::write(format!("{dir}/{k:04}.json"), yard::scene::json(&y, &title, &format!("Simulated, {}:{:02} after the order", t / 60, t % 60), s.view, Some(&s.site), &bars)).expect("can't write");
                k += 1;
                if y.now - start + step > to || (view.is_some() && over(&y, 1)) { break; }
                y.run(step, |_| false);
            }
        }
        Some("guesses") => for r in yard::rules::ALL { println!("| {} | {} | {} |", r.what, r.value, r.from); },
        // Tries settings at random, for three to six bots.
        Some("tune") => {
            let mut d = yard::dice::Dice::new(5);
            let cuts: Vec<Cut> = (0..n).map(|i| if i == 0 { Cut::default() } else { Cut { blocks: *d.one(&[18, 24, 30, 36, 48, 60]), high: *d.one(&[4, 5, 6, 8, 10, 20]), wide: d.chance(0.3), apart: *d.one(&[0., 6., 12., 20.]), low: *d.one(&[0., 1., 2.]), ..Cut::default() } }).collect();
            let designs: [Design; 3] = [designs::cottage, designs::hall, designs::tower];
            let jobs: Vec<(usize, usize, usize, u64)> = (0..n).flat_map(|c| (0..3).flat_map(move |d| [3, 4, 6].into_iter().flat_map(move |b| [101, 102, 103].map(|s| (c, d, b, s))))).collect();
            let got = spread(jobs, |(c, d, b, s)| (c, d, build_time(designs[d], b, s, Wire::default(), &cuts[c], vec![]).0));
            let mut rank: Vec<(f64, usize, [f64; 3], usize)> = (0..n).map(|c| {
                let mean = |d: usize| { let v: Vec<f64> = got.iter().filter(|g| g.0 == c && g.1 == d).map(|g| g.2.map_or(1200., |t| t as f64 / 20.)).collect(); v.iter().sum::<f64>() / v.len() as f64 };
                let m = [mean(0), mean(1), mean(2)];
                (m[0] / 130. + m[1] / 270. + m[2] / 330., c, m, got.iter().filter(|g| g.0 == c && g.2.is_none()).count())
            }).collect();
            rank.sort_by(|a, b| a.0.total_cmp(&b.0));
            for (i, r) in rank.iter().enumerate() { if i < 14 || r.1 == 0 { println!("{:.3} {:?} failed {} {:?}", r.0, r.2.map(|v| v as i64), r.3, cuts[r.1]); } }
        }
        _ => eprintln!("show, build N DESIGN, many, times N DESIGN|farm SEEDS [rich] [rough], farm, fish N, village N, scenes, guesses, tune"),
    }
}

fn design(s: Option<&String>) -> Design { match s.map(String::as_str) { Some("hall") => designs::hall, Some("tower") => designs::tower, _ => designs::cottage } }
/// On all cores.
fn spread<J: Send + Sync + Copy, R: Send>(jobs: Vec<J>, f: impl Fn(J) -> R + Sync) -> Vec<R> {
    let next = std::sync::atomic::AtomicUsize::new(0);
    let out = std::sync::Mutex::new(vec![]);
    std::thread::scope(|s| for _ in 0..std::thread::available_parallelism().map_or(4, |n| n.get()) {
        s.spawn(|| loop { let i = next.fetch_add(1, std::sync::atomic::Ordering::Relaxed); let Some(j) = jobs.get(i) else { break }; let r = f(*j); out.lock().unwrap().push((i, r)); });
    });
    let mut out = out.into_inner().unwrap();
    out.sort_by_key(|o| o.0);
    out.into_iter().map(|o| o.1).collect()
}
