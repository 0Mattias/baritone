//! Bots die, quit, freeze and lose the planner, chests are robbed, blocks are broken, the controller is started again, and
//! somebody presses stop. What has to hold all the same:
//!
//! - no two bots ever work on the same part,
//! - nothing appears or disappears that shouldn't,
//! - after a stop nobody does anything until a person says so,
//! - and in the end the building stands, exactly as planned.

use group_jobs::plan::{From, Stage, build::*, farm::*, fish::*};
use group_jobs::place::at;
use group_jobs::yard::{bot::Did, designs, dice::Dice, plays::*, *};

fn each(seeds: std::ops::Range<u64>, f: impl Fn(u64) + Sync) {
    let next = std::sync::atomic::AtomicU64::new(seeds.start);
    std::thread::scope(|s| for _ in 0..4 { s.spawn(|| loop { let i = next.fetch_add(1, std::sync::atomic::Ordering::Relaxed); if i >= seeds.end { break; } f(i); }); });
}

/// So many bad things at random moments. Everybody who goes away comes back.
fn troubles(d: &mut Dice, bots: usize, n: usize, within: i64, chest: group_jobs::Pos) -> Vec<(i64, Trouble)> {
    (0..n).map(|_| {
        let bot = d.between(0, bots as i64 - 1) as usize;
        (d.between(1, within), match d.between(0, 7) {
            0 => Trouble::Die { bot, back: Some(rules::RESPAWN) },
            1 => Trouble::Quit { bot, back: Some(d.between(20, 800)) },
            2 => Trouble::Cut { bot, ticks: d.between(5, 600) },
            3 => Trouble::Freeze { bot, ticks: d.between(5, 600) },
            4 => Trouble::Break { blocks: d.between(1, 6) as usize },
            5 => Trouble::Stand { at: at(d.between(12, 30) as i32, 3, d.between(12, 26) as i32), ticks: d.between(50, 1000) },
            6 => Trouble::Restart,
            _ => Trouble::Rob { chest, item: *d.one(&["glass", "oak_planks", "dirt"]), left: d.between(20, 60) as u32 },
        })
    }).collect()
}

fn no_clash(y: &Yard, what: &str) { assert!(y.clashes.is_empty(), "{what}: two bots on one part, first {:?} of {}", y.clashes[0], y.clashes.len()); }

#[test]
fn a_building_gets_finished_whatever_happens() {
    each(0..48, |seed| {
        let mut d = Dice::new(seed + 900);
        let bots = d.between(1, 7) as usize;
        let design: Design = [designs::cottage as Design, designs::hall, designs::tower][(seed % 3) as usize];
        let (mut y, s) = site(design, bots, seed, Wire { ticks: d.between(0, 5), late: d.between(0, 5) });
        // Enough of everything, also for what dies with a bot.
        for (k, n) in designs::bill(&s) { *y.world.chests.get_mut(&CHEST_AT).unwrap().entry(k).or_default() += 4 * n + 128; }
        let n = d.between(3, 14) as usize;
        y.trouble = troubles(&mut d, bots, n, 6000, CHEST_AT).into_iter().map(|(t, x)| (t + 110, x)).collect();
        let site = s.clone();
        y.jobs = Some(Box::new(move |b| { b.add("build", Build::new(site.clone(), Cut::default()), None).unwrap(); }));
        y.warm_up();
        let before = y.count();
        y.boss.add("build", Build::new(s.clone(), Cut::default()), None).unwrap();
        let t = y.run(60_000, |y| y.now > 6400 && over(y, 1) && y.trouble.is_empty());
        let what = format!("seed {seed}, {bots} bots, {}, {:?}", s.name, y.boss.stage(1));
        no_clash(&y, &what);
        assert_eq!(before, y.count(), "{what}");
        assert!(t.is_some(), "{what}: not finished");
        // Blocks that somebody breaks after the last look are nobody's fault.
        if !right(&y, &s) {
            y.boss.add("again", Build::new(s.clone(), Cut::default()), None).unwrap();
            let id = 2;
            y.run(30_000, |y| over(y, id));
        }
        assert!(right(&y, &s), "{what}: not right");
    });
}

#[test]
fn a_stop_is_a_stop() {
    each(0..60, |seed| {
        let mut d = Dice::new(seed + 5000);
        let bots = d.between(2, 8) as usize;
        let wire = Wire { ticks: d.between(0, 5), late: d.between(0, 5) };
        let (mut y, v) = village(bots, seed, wire);
        y.warm_up();
        let jobs = all_three(&v);
        jobs(&mut y.boss);
        y.jobs = Some(Box::new(all_three(&v)));
        let stop = d.between(200, 5000);
        y.trouble = troubles(&mut d, bots, 10, stop + 800, at(20, 3, 20)).into_iter().map(|(t, x)| (t + y.now, x)).collect();
        let mut all = y.trouble.clone();
        y.run(stop, |_| false);
        // The last moment before is as mean as it gets: somebody can't hear it, and somebody is about to die.
        y.trouble.push((y.now + 1, Trouble::Cut { bot: 0, ticks: d.between(50, 700) }));
        y.trouble.push((y.now + 2, Trouble::Freeze { bot: 1, ticks: d.between(50, 700) }));
        all.extend(y.trouble.iter().rev().take(2).cloned());
        y.tick();
        y.boss.stop();
        let t0 = y.now;
        let (mut cut, mut frozen) = (vec![0; bots], vec![0; bots]);
        for (t, x) in &all { match x { Trouble::Cut { bot, ticks } => cut[*bot] = cut[*bot].max(t + ticks), Trouble::Freeze { bot, ticks } => frozen[*bot] = frozen[*bot].max(t + ticks), _ => {} } }
        for (k, b) in y.bots.iter().enumerate() { frozen[k] = frozen[k].max(b.frozen_until); }
        y.deeds.clear();
        y.run(2500, |_| false);
        for x in &y.deeds {
            // An order lasts 2 seconds at most. A step that has begun is finished, also by whoever froze in the middle of one, but
            // nothing is placed or dug any more.
            if x.did == Did::Pushed { continue; }
            let most = t0 + 40 + wire.ticks + wire.late + 2;
            let (most, late) = if x.did == Did::Step { (most + 30, frozen[x.bot] + 30) } else { (most, 0) };
            assert!(x.t <= most || x.t <= late, "seed {seed}: {} {:?} at {} after the stop at {t0}", y.bots[x.bot].id, x.did, x.t);
        }
        // Those who can hear it stop much sooner: the way there, and one step.
        let soon = t0 + 1 + wire.ticks + wire.late + 1;
        for x in y.deeds.iter().filter(|x| x.did != Did::Pushed && (cut[x.bot] <= t0 - 5 || cut[x.bot] == 0) && frozen[x.bot] <= t0) { assert!(x.t <= soon + if x.did == Did::Step { 30 } else { 0 }, "seed {seed}: {} {:?} {} ticks after the stop", y.bots[x.bot].id, x.did, x.t - t0); }
        assert!(y.boss.stopped());
        assert!(y.boss.add("more", Fish::new(v.pond, None), None).is_err());
        assert!(y.boss.release(From::Machine).is_err());
        y.deeds.clear();
        y.trouble.clear();
        y.run(1200, |_| false);
        if let Some(x) = y.deeds.iter().find(|x| x.did != Did::Pushed) { panic!("seed {seed}: {x:?}"); }
        // Released, they wait for a job, and then go on where they were.
        y.boss.release(From::Person).unwrap();
        y.run(200, |_| false);
        assert!(y.deeds.iter().all(|x| matches!(x.did, Did::Step | Did::Pushed)), "seed {seed}");
        let id = y.boss.add("build", Build::new(v.site.clone(), Cut::default()), None).unwrap();
        y.run(30_000, |y| over(y, id));
        no_clash(&y, &format!("seed {seed}"));
        let short = matches!(y.boss.stage(id), Some(Stage::Waiting(t)) if t.contains("It needs"));
        assert!(right(&y, &v.site) || short, "seed {seed}: {:?} {:?} {:?} {:?}", y.boss.stage(id), y.boss.stores, y.bots.iter().map(|b| (&b.id, b.at, b.doing(), &b.report, &b.bag)).collect::<Vec<_>>(), y.notes.iter().rev().take(6).collect::<Vec<_>>());
    });
}

#[test]
fn out_of_glass_it_builds_the_rest_and_waits() {
    let (mut y, s) = site(designs::cottage, 4, 3, Wire::default());
    let c = y.world.chests.get_mut(&CHEST_AT).unwrap();
    c.insert("glass".into(), 10);
    y.warm_up();
    let id = y.boss.add("build", Build::new(s.clone(), Cut::default()), None).unwrap();
    y.run(20_000, |y| matches!(y.boss.stage(id), Some(Stage::Waiting(t)) if t.contains("It needs")));
    let glass = designs::bill(&s)["glass"];
    assert_eq!(y.boss.stage(id), Some(&Stage::Waiting(format!("everything else is built. It needs {} glass", glass - 10))));
    // Somebody brings more.
    y.trouble.push((y.now + 100, Trouble::Fill { chest: CHEST_AT, item: "glass", n: 64 }));
    let t = y.run(6000, |y| over(y, id));
    assert!(t.is_some() && right(&y, &s), "{:?}", y.boss.stage(id));
    no_clash(&y, "glass");
}

#[test]
fn one_left_of_six_finishes_alone() {
    let gone = (0..5).map(|bot| (300 + bot as i64 * 200, if bot % 2 == 0 { Trouble::Die { bot, back: None } } else { Trouble::Quit { bot, back: None } })).collect::<Vec<_>>();
    let (mut y, s) = site(designs::cottage, 6, 4, Wire::default());
    for (k, n) in designs::bill(&s) { *y.world.chests.get_mut(&CHEST_AT).unwrap().entry(k).or_default() += 3 * n; }
    y.warm_up();
    y.trouble = gone.into_iter().map(|(t, x)| (t + y.now, x)).collect();
    let id = y.boss.add("build", Build::new(s.clone(), Cut::default()), None).unwrap();
    assert!(y.run(20_000, |y| over(y, id)).is_some());
    assert!(right(&y, &s));
    no_clash(&y, "one left");
}

#[test]
fn somebody_who_stands_in_the_way_only_holds_up_what_is_there() {
    let (mut y, s) = site(designs::floor_12, 3, 5, Wire::default());
    y.warm_up();
    let m = s.area.middle();
    y.trouble.push((y.now + 1, Trouble::Stand { at: at(m.x, 3, m.z), ticks: 3000 }));
    let id = y.boss.add("build", Build::new(s.clone(), Cut::default()), None).unwrap();
    // Everything but the block that they stand on.
    let g = way::Grid::new(&s);
    let left = |y: &Yard| bot::Bot::compare(&y.world, &g, s.area).0.len();
    assert!(y.run(2900, |y| left(y) == 1).is_some(), "{} left", left(&y));
    assert!(y.run(20_000, |y| over(y, id)).is_some() && right(&y, &s), "{:?}", y.boss.stage(id));
}

#[test]
fn a_field_is_harvested_and_planted_once() {
    each(0..12, |seed| {
        let mut d = Dice::new(seed + 40);
        let bots = d.between(1, 6) as usize;
        let (mut y, area) = field(20, bots, seed, Wire::default(), 7);
        y.warm_up();
        let before = y.count();
        y.trouble = troubles(&mut d, bots, 5, 1500, CHEST_AT).into_iter().filter(|(_, x)| !matches!(x, Trouble::Rob { .. } | Trouble::Stand { .. } | Trouble::Restart)).map(|(t, x)| (t + y.now, x)).collect();
        let id = y.boss.add("farm", Farm::new(Field::wheat(area, false)), None).unwrap();
        assert!(y.run(30_000, |y| over(y, id)).is_some(), "seed {seed}: {:?}", y.boss.stage(id));
        no_clash(&y, &format!("seed {seed}"));
        let plants = area.all().filter(|p| p.y == 3 && y.world.get(p.down(1)) == world::Block::Farmland);
        for p in plants { assert!(matches!(y.world.get(p), world::Block::Wheat(_)), "seed {seed}: bare at {p:?}"); }
        let after = y.count();
        // One wheat for each plant that was harvested, and the seeds that went into the ground are gone.
        assert_eq!(after["wheat"] as usize, y.done(Did::Reap), "seed {seed}");
        assert!(after["wheat_seeds"] + y.done(Did::Plant) as u32 >= before["wheat_seeds"] + y.done(Did::Reap) as u32, "seed {seed}");
    });
}

#[test]
fn fishing_goes_on_until_the_last_rod_breaks() {
    let (mut y, area) = pond(4, 6, Wire::default(), 5);
    y.warm_up();
    let id = y.boss.add("fish", Fish::new(area, None), None).unwrap();
    y.run(200_000, |y| matches!(y.boss.stage(id), Some(Stage::Waiting(t)) if t.contains("rods")));
    assert_eq!(y.done(Did::Catch), 5 * 64, "{:?}", y.boss.stage(id));
    no_clash(&y, "fish");
    // And with a number it ends there, with the catch in the chest.
    let (mut y, area) = pond(3, 7, Wire::default(), 5);
    y.warm_up();
    let id = y.boss.add("fish", Fish::new(area, Some(40)), None).unwrap();
    assert!(y.run(60_000, |y| over(y, id)).is_some(), "{:?}", y.boss.stage(id));
    let c = &y.world.chests[&CHEST_AT];
    let n: u32 = c.iter().filter(|(k, _)| &***k != "fishing_rod").map(|(_, n)| n).sum();
    assert!((40..45).contains(&n), "{c:?}");
}

#[test]
fn builders_help_on_the_farm_and_fish_when_they_are_done() {
    let (mut y, v) = village(6, 11, Wire::default());
    y.warm_up();
    all_three(&v)(&mut y.boss);
    y.run(12_000, |_| false);
    assert!(right(&y, &v.site));
    assert!(y.done(Did::Reap) > 100 && y.done(Did::Catch) > 60, "{} {}", y.done(Did::Reap), y.done(Did::Catch));
    no_clash(&y, "village");
    // Between two jobs somebody waits for a tick or two.
    y.run(60, |y| y.bots.iter().all(|b| b.doing() != "waiting"));
    assert!(y.bots.iter().all(|b| b.doing() != "waiting"), "{:?}", y.bots.iter().map(|b| b.doing()).collect::<Vec<_>>());
}
