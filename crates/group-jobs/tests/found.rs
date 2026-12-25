//! The smallest case for each thing that went wrong in the review, so that it stays away.

use group_jobs::plan::{Boss, Note, Rules, Stage, build::*, farm::*, fish::*, words::*};
use group_jobs::place::at;
use group_jobs::yard::{designs, plays::*, world::*, *};
use group_jobs::{Area, Pos};
use std::collections::{BTreeMap, BTreeSet};
use std::sync::Arc;

fn drawn(blocks: impl IntoIterator<Item = (Pos, &'static str)>) -> Arc<Site> {
    let want: BTreeMap<Pos, Item> = blocks.into_iter().map(|(p, b)| (p, b.into())).collect();
    Arc::new(Site { name: "drawn".into(), area: Area::round(want.keys().copied()).unwrap().grow(2, 0, 2), want })
}
fn yard(s: &Site, bots: usize, chests: &[(Pos, &[(&str, u32)])]) -> Yard {
    let far = s.area.max;
    let mut w = World::flat(far.x + 12, far.y + 10, far.z + 12, 1);
    for (p, g) in chests { w.chest(*p, g); }
    let mut y = Yard::new(w, bots, at(3, 3, 3), Wire::default());
    y.warm_up();
    y
}
fn waits(y: &Yard, id: u32) -> bool { matches!(y.boss.stage(id), Some(Stage::Waiting(t)) if t.starts_with("everything else") && t.contains("It needs")) }

/// A post of bricks with a head of glass, and too few bricks: the glass has nothing to hang on yet.
#[test]
fn what_others_rest_on_is_missing() {
    let s = drawn((0..12).map(|y| (at(16, 3 + y, 16), if y < 8 { "bricks" } else { "glass" })));
    let mut y = yard(&s, 2, &[(CHEST_AT, &[("glass", 20), ("bricks", 5), ("dirt", 64)])]);
    let id = y.boss.add("post", Build::new(s.clone(), Cut::default()), None).unwrap();
    assert!(y.run(30_000, |y| waits(y, id)).is_some(), "{:?}", y.boss.stage(id));
    y.run(3000, |_| false);
    // It goes on saying so while somebody looks into the chest now and then.
    y.notes.clear();
    y.run(3000, |_| false);
    assert!(!y.notes.iter().any(|n| matches!(n.1, Note::Job { .. })) && y.notes.len() > 2, "{:?}", y.notes);
    assert!(y.boss.stage(id).unwrap().text().contains("3 bricks") && !y.boss.stage(id).unwrap().text().contains("glass"), "{:?}", y.boss.stage(id));
    y.trouble.push((y.now + 1, Trouble::Fill { chest: CHEST_AT, item: "bricks", n: 10 }));
    assert!(y.run(20_000, |y| over(y, id)).is_some() && right(&y, &s), "{:?}", y.boss.stage(id));
}

/// A closed box of glass with a hole in it: whoever mends the hole from inside breaks out again. It may be given up, but it has
/// to end.
#[test]
fn a_closed_box_of_glass_ends() {
    for seed in 0..60 {
        let o = at(16, 3, 16);
        let n = 4 + (seed % 3) as i32;
        let s = drawn(Area::new(o, o.add(n, n, n)).all().filter(|p| [p.x - o.x, p.y - o.y, p.z - o.z].iter().any(|v| *v == 0 || *v == n)).map(|p| (p, "glass")));
        let mut y = yard(&s, 1, &[(CHEST_AT, &[("glass", 1728), ("dirt", 320)])]);
        for p in s.want.keys() { y.world.set(*p, Block::made("glass")); }
        let mut d = dice::Dice::new(seed);
        for _ in 0..1 + seed % 3 { let all: Vec<Pos> = s.want.keys().copied().collect(); y.world.set(*d.one(&all), Block::Air); }
        let id = y.boss.add("box", Build::new(s.clone(), Cut::default()), None).unwrap();
        assert!(y.run(40_000, |y| over(y, id)).is_some(), "seed {seed}: {:?} after {} blocks", y.boss.stage(id), y.done(bot::Did::Place));
    }
}

/// Two jobs in the same place would put two bots on the same part: each job only knows of its own.
#[test]
fn two_jobs_in_one_place() {
    let (mut y, v) = village(6, 1, Wire::default());
    y.warm_up();
    all_three(&v)(&mut y.boss);
    assert!(y.boss.add("same", Build::new(v.site.clone(), Cut::default()), None).is_err());
    assert!(y.boss.add("same", Farm::new(Field::wheat(v.field, false)), None).is_err());
    assert!(y.boss.add("same", Fish::new(v.pond, None), None).is_err());
    y.run(3000, |_| false);
    assert!(y.clashes.is_empty(), "{} clashes", y.clashes.len());
    // Ended, it can be given again right away.
    y.boss.end(1, "again");
    assert!(y.boss.add("same", Build::new(v.site.clone(), Cut::default()), None).is_ok());
    y.run(3000, |_| false);
    assert!(y.clashes.is_empty(), "{} clashes", y.clashes.len());
}

fn wall() -> Arc<Site> { drawn((0..8).flat_map(|x| (0..3).map(move |y| (at(14 + x, 3 + y, 16), if y == 2 { "glass" } else { "bricks" })))) }
/// Walls in what stands here, so that nobody gets to it.
fn seal(y: &mut Yard, c: Pos) { for p in Area::new(c, c).grow(1, 0, 1).all() { if p != c { y.world.set(p, Block::Stone); } } }

/// One chest that nobody can get to must not keep everybody from the other, or from saying what is missing.
#[test]
fn a_chest_out_of_reach() {
    let s = wall();
    let (good, bad) = (at(8, 3, 6), at(6, 3, 5));
    let mut y = yard(&s, 2, &[(good, &[("bricks", 64), ("glass", 2), ("dirt", 128)]), (bad, &[])]);
    seal(&mut y, bad);
    let id = y.boss.add("wall", Build::new(s.clone(), Cut::default()), None).unwrap();
    assert!(y.run(10_000, |y| waits(y, id)).is_some(), "{:?}", y.boss.stage(id));
    assert_eq!(y.boss.stage(id).unwrap().text(), "everything else is built. It needs 6 glass. Nobody can get to the chest at 6 3 5");
    y.trouble.push((y.now + 1, Trouble::Fill { chest: good, item: "glass", n: 64 }));
    assert!(y.run(6000, |y| over(y, id)).is_some() && right(&y, &s), "{:?}", y.boss.stage(id));
    // Only that one, and later it's dug free.
    let mut y = yard(&s, 2, &[(bad, &[("bricks", 64), ("glass", 64), ("dirt", 128)])]);
    seal(&mut y, bad);
    let id = y.boss.add("wall", Build::new(s.clone(), Cut::default()), None).unwrap();
    assert!(y.run(10_000, |y| waits(y, id)).is_some(), "{:?}", y.boss.stage(id));
    for p in [bad.add(1, 0, 0), bad.add(1, 1, 0), bad.up(1)] { y.world.set(p, Block::Air); }
    assert!(y.run(6000, |y| over(y, id)).is_some() && right(&y, &s), "{:?}", y.boss.stage(id));
}

/// What a bot carries that this job may not have is no use to it.
#[test]
fn the_glass_is_in_the_wrong_bag() {
    let s = wall();
    let mut y = yard(&s, 2, &[(CHEST_AT, &[("bricks", 64), ("glass", 2), ("dirt", 128)])]);
    y.bots[1].bag.insert("glass".into(), 20);
    let id = y.boss.add("wall", Build::new(s.clone(), Cut::default()), Some(BTreeSet::from(["Alpha".to_string()]))).unwrap();
    assert!(y.run(10_000, |y| waits(y, id)).is_some(), "{:?}", y.boss.stage(id));
}

/// Further away than anybody can see: somebody has to go there first.
#[test]
fn far_away() {
    let s = drawn((0..8).map(|x| (at(150 + x, 3, 16), "bricks")));
    let mut y = yard(&s, 2, &[(CHEST_AT, &[("bricks", 64), ("dirt", 128)])]);
    let id = y.boss.add("row", Build::new(s.clone(), Cut::default()), None).unwrap();
    assert!(y.run(10_000, |y| over(y, id)).is_some() && right(&y, &s), "{:?}", y.boss.stage(id));
}

/// Without anything to climb on the top stays open. Then that is what's missing.
#[test]
fn no_dirt_to_climb_on() {
    let (mut y, s) = site(designs::cottage, 3, 1, Wire::default());
    y.world.chests.get_mut(&CHEST_AT).unwrap().remove("dirt");
    y.warm_up();
    let id = y.boss.add("cottage", Build::new(s.clone(), Cut::default()), None).unwrap();
    assert!(y.run(30_000, |y| waits(y, id)).is_some(), "{:?}", y.boss.stage(id));
    assert!(y.boss.stage(id).unwrap().text().contains("It needs 64 dirt"), "{:?}", y.boss.stage(id));
    y.trouble.push((y.now + 1, Trouble::Fill { chest: CHEST_AT, item: "dirt", n: 256 }));
    assert!(y.run(20_000, |y| over(y, id)).is_some() && right(&y, &s), "{:?}", y.boss.stage(id));
}

/// The glass comes one by one. However often it had to wait, it looks everything over before it says that it's done.
#[test]
fn brought_one_by_one() {
    let s = drawn((0..12).map(|x| (at(14 + x, 3, 16), "glass")));
    let mut y = yard(&s, 1, &[(CHEST_AT, &[("glass", 1), ("dirt", 64)])]);
    let id = y.boss.add("row", Build::new(s.clone(), Cut::default()), None).unwrap();
    for left in (0..11).rev() {
        assert!(y.run(3000, |y| y.boss.stage(id).unwrap().text().ends_with(&format!("It needs {} glass", left + 1))).is_some(), "{left}: {:?}", y.boss.stage(id));
        // Somebody breaks one, and brings one more for it.
        let n = if left == 0 { let p = *s.want.keys().find(|p| y.world.solid(**p)).unwrap(); y.world.set(p, Block::Air); 2 } else { 1 };
        y.trouble.push((y.now + 1, Trouble::Fill { chest: CHEST_AT, item: "glass", n }));
        y.run(5, |_| false);
    }
    assert!(y.run(6000, |y| over(y, id)).is_some() && right(&y, &s), "{:?}", y.boss.stage(id));
}

/// A row of bricks level with the ground, and one with a chest in its place.
#[test]
fn what_is_there_already_is_not_what_was_planned() {
    let s = drawn((0..8).map(|x| (at(14 + x, 2, 16), "bricks")));
    let mut y = yard(&s, 2, &[(CHEST_AT, &[("bricks", 64), ("dirt", 128)])]);
    let id = y.boss.add("row", Build::new(s.clone(), Cut::default()), None).unwrap();
    assert!(y.run(20_000, |y| over(y, id)).is_some());
    assert!(s.want.keys().all(|p| y.world.get(*p) == Block::made("bricks")), "{:?}", y.boss.stage(id));
    let s = drawn((0..8).map(|x| (at(14 + x, 3, 16), "bricks")));
    let mut y = yard(&s, 2, &[(CHEST_AT, &[("bricks", 64), ("dirt", 128)]), (at(16, 3, 16), &[])]);
    let id = y.boss.add("row", Build::new(s.clone(), Cut::default()), None).unwrap();
    assert!(y.run(20_000, |y| over(y, id)).is_some());
    assert_eq!(y.boss.stage(id), Some(&Stage::Off("built, but for 1 bricks that nobody can get to".into())));
    assert_eq!(y.world.get(at(16, 3, 16)), Block::Chest);
}

/// Bots that say exactly what a test wants them to say. The planner can't tell the difference.
struct Puppets { boss: Boss, site: Arc<Site>, now: i64, standing: Pos, orders: BTreeMap<String, Order> }
impl Puppets {
    fn new(site: Arc<Site>) -> Puppets { Puppets { boss: Boss::new(Rules::default(), Default::default()), site, now: 0, standing: at(10, 3, 10), orders: BTreeMap::new() } }
    /// Nothing is built yet, whoever looks.
    fn tick(&mut self, says: &[(&str, u64, Report)]) {
        self.now += 1;
        for (bot, n, report) in says {
            self.boss.hear(Up::State(State { bot: (*bot).into(), t: self.now, at: self.standing, hp: 20., n: *n, report: report.clone(), bag: Goods::from([("bricks".into(), 640), ("dirt".into(), 64)]), room: 20, rod: 0 }), self.now);
        }
        for d in self.boss.tick(self.now).0 {
            match d {
                Down::Order(o) => { self.orders.insert(o.bot.clone(), o); }
                Down::Look { bot, id, what: Glance::Build { area, .. } } => {
                    let n = self.site.want.keys().filter(|p| area.has(**p)).count() as u32;
                    self.boss.hear(Up::Seen { bot, t: self.now, id, what: Seen::Build { need: Goods::from([("bricks".into(), n)]), extra: 0 } }, self.now);
                }
                Down::Look { .. } => {}
            }
        }
    }
    fn part(&self, bot: &str) -> Option<Area> { match &self.orders.get(bot)?.act { Act::Build { area, .. } if self.orders[bot].until >= self.now => Some(*area), _ => None } }
}

/// Whoever has just been told of a part, in the middle of a step, hasn't looked at it yet. That mustn't count as nothing left to do
/// there, or somebody starts on top of it.
#[test]
fn an_empty_first_report_is_no_report() {
    let s = drawn((0..14).map(|y| (at(16, 3 + y, 16), "bricks")));
    let mut p = Puppets::new(s.clone());
    p.boss.add("post", Build::new(s, Cut::default()), None).unwrap();
    for _ in 0..200 {
        let says: Vec<(&str, u64, Report)> = ["Alpha", "Bravo"].into_iter().map(|b| {
            let o = p.orders.get(b);
            (b, o.map_or(0, |o| o.n), Report { task: o.map_or(0, |o| o.task), how: if p.part(b).is_some() { How::Going } else { How::Done }, ..Report::default() })
        }).collect();
        p.tick(&says);
        let parts: Vec<Area> = ["Alpha", "Bravo"].iter().filter_map(|b| p.part(b)).collect();
        assert!(parts.iter().all(|a| a.min.y == 3), "{parts:?} at {}", p.now);
    }
    assert!(p.part("Alpha").is_some() || p.part("Bravo").is_some());
}

/// An answer that takes longer than the time until it's asked again still counts.
#[test]
fn slow_answers() {
    for ticks in [15, 23, 30] {
        let (mut y, s) = site(designs::floor_12, 3, 1, Wire { ticks, late: 0 });
        y.warm_up();
        let id = y.boss.add("floor", Build::new(s.clone(), Cut::default()), None).unwrap();
        assert!(y.run(30_000, |y| over(y, id)).is_some() && right(&y, &s), "{ticks} ticks: {:?}", y.boss.stage(id));
        assert!(y.clashes.is_empty());
    }
}

/// The planner gives a part to somebody else as soon as a bot says that it's stuck. An older order for it that was still on its way
/// must not start that bot again, also when the one before has run out in the meantime.
#[test]
fn done_with_it_is_done_with_it() {
    let s = drawn([(at(16, 3, 16), "bricks"), (at(18, 3, 16), "glass")]);
    let mut w = World::flat(40, 12, 40, 1);
    let mut b = bot::Bot::new("Alpha", 0, at(15, 3, 15), 1);
    b.bag.insert("bricks".into(), 1);
    let order = |n, until| Order { bot: "Alpha".into(), n, until, task: 7, act: Act::Build { site: s.clone(), area: s.area, off: vec![] } };
    let mut deeds = vec![];
    b.hear(order(1, 40));
    for t in 1..=60 { b.tick(&mut w, &[], t, &mut deeds); }
    // Out of glass, and the order has run out. Now one comes in late, and there happens to be glass.
    assert_eq!(b.report.how, How::Stuck(Why::Out));
    deeds.clear();
    b.bag.insert("glass".into(), 1);
    b.hear(order(2, 100));
    for t in 61..=100 { b.tick(&mut w, &[], t, &mut deeds); assert_eq!(b.part(t), None); }
    assert!(deeds.is_empty(), "{deeds:?}");
}

/// Cut off for a moment, a fisher comes back and gets another place. The one it had before must be free again for the next.
#[test]
fn nothing_stays_taken_after_a_hiccup() {
    for wide in 5..12 {
        let (mut y, all) = pond(12, 6, Wire::default(), 24);
        let area = Area::new(all.min, all.min.add(wide, 0, 6));
        // Everybody can fish there who comes when nothing has happened.
        y.warm_up();
        y.boss.add("fish", Fish::new(area, None), None).unwrap();
        y.run(1500, |_| false);
        let fits = y.bots.iter().filter(|b| b.doing() == "fishing").count();
        let (mut y, _) = pond(fits, 6, Wire::default(), 24);
        // The last one comes after the first has been cut off.
        y.trouble.push((1, Trouble::Quit { bot: fits - 1, back: Some(2000) }));
        y.warm_up();
        y.boss.add("fish", Fish::new(area, None), None).unwrap();
        y.trouble.push((1200, Trouble::Cut { bot: 0, ticks: 30 }));
        y.run(3500, |_| false);
        let now = y.bots.iter().filter(|b| b.doing() == "fishing").count();
        assert!(now == fits && y.clashes.is_empty(), "{wide} wide: {now} of {fits} fish, {:?}", y.boss.stage(1));
    }
}

/// Fishing never ends, so a building that is given later would never get anybody.
#[test]
fn what_goes_on_for_ever_gives_one_up() {
    let (mut y, v) = village(4, 1, Wire::default());
    y.warm_up();
    y.boss.add("fish", Fish::new(v.pond, None), None).unwrap();
    y.run(1000, |_| false);
    let id = y.boss.add("cottage", Build::new(v.site.clone(), Cut::default()), None).unwrap();
    assert!(y.run(20_000, |y| over(y, id)).is_some() && right(&y, &v.site), "{:?}", y.boss.stage(id));
    assert!(y.bots.iter().filter(|b| b.doing() == "fishing").count() >= 3);
}

/// With a full bag and a full chest nobody can fetch, harvest or fish. Then it says so, and goes on when there is room.
#[test]
fn everything_is_full() {
    let wait = |y: &mut Yard, id: u32| {
        y.run(1500, |_| false);
        assert_eq!(y.boss.stage(id), Some(&Stage::Waiting("the bags are full, and no chest has room".into())));
        assert!(y.notes.len() < 30, "{:?}", y.notes);
        y.trouble.push((y.now + 1, Trouble::Rob { chest: CHEST_AT, item: "stone", left: 0 }));
        let t = y.run(6000, |y| over(y, id));
        assert!(t.is_some(), "{:?}", y.boss.stage(id));
    };
    let stuff = |y: &mut Yard, bag: u32| {
        y.world.chests.get_mut(&CHEST_AT).unwrap().insert("stone".into(), 64 * 54);
        y.bots[0].bag.insert("stone".into(), 64 * bag);
        y.warm_up();
    };
    let s = wall();
    let mut y = yard(&s, 1, &[(CHEST_AT, &[("bricks", 64), ("glass", 64), ("dirt", 128)])]);
    stuff(&mut y, 33);
    let id = y.boss.add("wall", Build::new(s.clone(), Cut::default()), None).unwrap();
    wait(&mut y, id);
    assert!(right(&y, &s));
    let (mut y, area) = field(9, 1, 1, Wire::default(), 7);
    stuff(&mut y, 33);
    let id = y.boss.add("farm", Farm::new(Field::wheat(area, false)), None).unwrap();
    wait(&mut y, id);
    let (mut y, area) = pond(1, 6, Wire::default(), 5);
    y.bots[0].bag.insert("fishing_rod".into(), 1);
    stuff(&mut y, 32);
    let id = y.boss.add("fish", Fish::new(area, Some(3)), None).unwrap();
    wait(&mut y, id);
}

/// Two bots in one place, and whatever part they get, each says that the other is in the way. One has to leave. Seen in a tower
/// with two bots on one pillar, who stood there from tick 3,535 on (fuzz.rs, odd, seed 10821 at the time).
#[test]
fn two_in_each_others_way() {
    let s = drawn((0..48).map(|k| (at(16 + k / 4 * 3, 3 + k % 4, 16), "bricks")));
    let mut p = Puppets::new(s.clone());
    p.boss.add("posts", Build::new(s, Cut { blocks: 4, ..Cut::default() }), None).unwrap();
    let bots = ["Alpha", "Bravo"];
    let mut since: BTreeMap<&str, (u64, i64)> = BTreeMap::new();
    let mut alone = 0;
    for _ in 0..600 {
        let says: Vec<(&str, u64, Report)> = bots.into_iter().map(|b| {
            let o = p.orders.get(b);
            let (task, n) = o.map_or((0, 0), |o| (o.task, o.n));
            let s = since.entry(b).or_insert((task, p.now));
            if s.0 != task { *s = (task, p.now); }
            let how = if p.part(b).is_none() { How::Done } else if p.now - s.1 > 45 { How::Stuck(Why::InTheWay { who: bots[usize::from(b == bots[0])].into(), at: at(10, 3, 10) }) } else { How::Going };
            (b, n, Report { task, how, need: Goods::from([("bricks".into(), 4)]), extra: 0 })
        }).collect();
        p.tick(&says);
        if p.now > 150 && bots.iter().filter(|b| p.part(b).is_none()).count() == 1 { alone += 1; }
    }
    assert!(alone > 60, "{alone} ticks alone");
}

/// Two bots in a hole in what they build, one block wide. Both could only get out on a block under their own feet, where the other
/// stands too, so one of them has to dig its way out.
#[test]
fn two_in_one_shaft() {
    let hole = at(17, 3, 17);
    let s = drawn(Area::new(hole, hole.up(5)).grow(1, 0, 0).all().filter(|p| (p.x, p.z) != (hole.x, hole.z)).map(|p| (p, "bricks")));
    for seed in 0..20 {
        let mut y = yard(&s, 2, &[(CHEST_AT, &[("bricks", 640), ("dirt", 128)])]);
        y.run(seed, |_| false);
        for p in s.want.keys().filter(|p| p.y < 8) { y.world.set(*p, Block::made("bricks")); }
        for b in &mut y.bots { (b.at, b.to) = (hole, hole); b.bag = Goods::from([("dirt".into(), 64), ("bricks".into(), 128)]); }
        let id = y.boss.add("shaft", Build::new(s.clone(), Cut { blocks: 12, ..Cut::default() }), None).unwrap();
        assert!(y.run(12_000, |y| over(y, id)).is_some(), "seed {seed}: {:?} {:?}", y.boss.stage(id), y.bots.iter().map(|b| (b.at, &b.report.how)).collect::<Vec<_>>());
        assert!(!y.boss.stage(id).unwrap().text().contains("nothing"), "{:?}", y.boss.stage(id));
    }
}

/// Whoever falls to death drops what it carries, like anybody else who dies, and nothing is lost.
#[test]
fn a_deadly_fall() {
    let mut w = World::flat(40, 40, 40, 1);
    w.set(at(16, 29, 16), Block::Dirt);
    let mut y = Yard::new(w, 1, at(16, 30, 16), Wire::default());
    y.bots[0].bag.insert("bricks".into(), 5);
    y.run(5, |_| false);
    y.world.set(at(16, 29, 16), Block::Air);
    let before = y.count();
    y.run(50, |_| false);
    assert!(y.bots[0].hp <= 0. && y.bots[0].bag.is_empty(), "{} {:?}", y.bots[0].hp, y.bots[0].bag);
    assert_eq!(before, y.count());
    // It comes back, as after any other death.
    y.world.set(at(16, 29, 16), Block::Stone);
    y.run(rules::RESPAWN, |_| false);
    assert_eq!(y.bots[0].hp, 20.);
}

/// Off the nearest side of the site there is no place to stand. Whoever has to make room takes another side.
#[test]
fn no_room_on_the_near_side() {
    for open in 0..4 {
        let s = drawn(Area::new(at(12, 3, 12), at(15, 3, 15)).all().map(|p| (p, "bricks")));
        let mut y = yard(&s, 1, &[(at(20, 3, 20), &[("bricks", 640), ("dirt", 640)])]);
        // Rocks, too high to see over, on three sides.
        let g = s.area;
        for (k, a) in [Area::new(at(g.min.x - 7, 3, 3), at(g.min.x - 1, 9, 26)), Area::new(at(g.max.x + 1, 3, 3), at(g.max.x + 7, 9, 19)), Area::new(at(3, 3, g.min.z - 6), at(24, 9, g.min.z - 1)), Area::new(at(3, 3, g.max.z + 1), at(19, 9, g.max.z + 6))].into_iter().enumerate() {
            if k != open { for p in a.all() { if !y.world.solid(p) { y.world.set(p, Block::Stone); } } }
        }
        let b = &mut y.bots[0];
        (b.at, b.to) = (at(13, 3, 13), at(13, 3, 13));
        // It has nothing to do there, because it's not among those who may.
        y.boss.add("floor", Build::new(s.clone(), Cut::default()), Some(BTreeSet::new())).unwrap();
        y.run(3000, |_| false);
        assert!(!g.has(y.bots[0].at), "side {open}: {:?} {:?}", y.bots[0].at, y.bots[0].order);
    }
}

/// Beside the site stands somebody's house, and whoever made room dug through its wall to stand in it. Now it only has to get out of
/// the site, on any side, and breaks nothing for that before it has said that there is no way.
#[test]
fn nobody_makes_room_in_the_house_next_door() {
    let s = drawn(Area::new(at(16, 3, 16), at(19, 3, 19)).all().map(|p| (p, "bricks")));
    let mut p = Puppets::new(s.clone());
    p.boss.add("floor", Build::new(s.clone(), Cut::default()), Some(BTreeSet::new())).unwrap();
    let mut told = vec![];
    p.standing = at(15, 3, 17);
    for _ in 0..120 {
        let (task, n) = p.orders.get("Alpha").map_or((0, 0), |o| (o.task, o.n));
        p.tick(&[("Alpha", n, Report { task, how: How::Stuck(Why::NoWay), ..Report::default() })]);
        if let Some(Order { act: Act::Go { to, gently, out, .. }, .. }) = p.orders.get("Alpha") && told.last() != Some(&(*to, *gently)) {
            assert!(out.is_some_and(|o| o.has(s.area.min) && o.has(s.area.max) && !o.has(*to)), "{out:?} {to:?}");
            told.push((*to, *gently));
        }
    }
    assert!(told.len() > 2 && told[0].1 && !told[1].1 && told[0].0 != told[1].0, "{told:?}");
}

/// Rods don't stack, so a full bag has no room for any.
#[test]
fn no_room_for_rods() {
    let mut w = World::flat(20, 9, 20, 1);
    w.chest(CHEST_AT, &[("fishing_rod", 40), ("dirt", 640)]);
    let mut b = bot::Bot::new("Alpha", 0, at(7, 3, 6), 1);
    b.bag = Goods::from([("dirt".into(), 64 * 30), ("fishing_rod".into(), 1)]);
    b.hear(Order { bot: "Alpha".into(), n: 1, until: 999, task: 1, act: Act::Take { chest: CHEST_AT, goods: Goods::from([("fishing_rod".into(), 9)]) } });
    for t in 1..400 { b.tick(&mut w, &[], t, &mut vec![]); }
    assert_eq!((b.bag["fishing_rod"], b.room()), (3, 0));
}

/// Whoever has built itself in digs its way out, and that leaves a hole. In real Minecraft every third house was called done with
/// one. So the last look comes when everybody is outside, or after half a minute when somebody can't get out.
#[test]
fn nobody_looks_before_everybody_is_out() {
    // With a roof whoever stays is in there. Without one it stands on top, and can go.
    for (never, roof) in [(false, true), (true, true), (true, false)] {
        let s = drawn((0..4).flat_map(|x| [3, 7].map(|y| (at(16 + x, y, 16), "bricks"))).filter(|(p, _)| roof || p.y == 3));
        let mut b = Boss::new(Rules::default(), Default::default());
        let id = b.add("row", Build::new(s.clone(), Cut::default()), None).unwrap();
        let (mut built, mut out, mut looks, mut last) = (None, None, vec![], None::<Order>);
        for now in 1..4000 {
            let (task, going) = last.as_ref().map_or((0, false), |o| (o.task, matches!(o.act, Act::Build { .. }) && built.is_none()));
            // It works for five seconds, and then needs five more to find a way out.
            if going && now > 300 { built = Some(now); }
            if !never && built.is_some_and(|t| now > t + 100) { out.get_or_insert(now); }
            let need = if built.is_some() { Goods::new() } else { Goods::from([("bricks".into(), 4)]) };
            let place = if out.is_some() { at(30, 3, 30) } else { at(17, 4, 16) };
            b.hear(Up::State(State { bot: "Alpha".into(), t: now, at: place, hp: 20., n: last.as_ref().map_or(0, |o| o.n), report: Report { task, how: if going && built.is_none() { How::Going } else { How::Done }, need: need.clone(), ..Report::default() }, bag: Goods::from([("bricks".into(), 64), ("dirt".into(), 64)]), room: 20, rod: 0 }), now);
            for d in b.tick(now).0 {
                match d {
                    Down::Order(o) => last = Some(o),
                    Down::Look { bot, id, .. } => { if built.is_some() { looks.push(now); } b.hear(Up::Seen { bot, t: now, id, what: Seen::Build { need: need.clone(), extra: 0 } }, now); }
                }
            }
        }
        let (built, first) = (built.expect("it builds"), *looks.first().expect("somebody looks"));
        if never { assert!((600..700).contains(&(first - built)), "{}", first - built); } else { assert!(first >= out.unwrap(), "{first} {out:?}"); }
        let still = if never && roof { ", but Alpha is still in it, and may break something to get out" } else { "" };
        assert_eq!(b.stage(id), Some(&Stage::Done(format!("built and looked over{still}"))));
        assert!(looks.len() < 30, "{looks:?}");
    }
}

/// It went back in for a step while the last look was under way, was shut in and broke a stone of the floor to get out. In real
/// Minecraft one house of fifty was called done with that hole.
#[test]
fn whatever_breaks_after_the_last_look_is_mended() {
    let (how, hole) = breaks_after_a_look(1);
    assert_eq!((how, hole), (Stage::Done("built and looked over".into()), 0));
    let (how, hole) = breaks_after_a_look(3);
    assert_eq!((how, hole), (Stage::Done("built and looked over".into()), 0));
}
/// With bots of an older build that happened in real Minecraft too: each time that they mended the floor, they got shut in again.
/// It gave up after nine times and still said that it was built and looked over.
#[test]
fn it_says_so_if_they_always_break_it_again() {
    let (how, hole) = breaks_after_a_look(1000);
    assert!(matches!(&how, Stage::Off(w) if w.contains("at the last look 1 bricks were missing")), "{how:?}");
    assert_eq!(hole, 1);
}
/// Somebody breaks a block on the way out, each time that it has built something in there, so many times. A look right after the
/// building doesn't see that yet. How it ends, and what is missing then.
fn breaks_after_a_look(times: u32) -> (Stage, u32) {
    let s = drawn((0..4).map(|x| (at(16 + x, 3, 16), "bricks")));
    let mut b = Boss::new(Rules::default(), Default::default());
    let id = b.add("row", Build::new(s.clone(), Cut::default()), None).unwrap();
    let (mut hole, mut built, mut last, mut since, mut broken) = (4, None, None::<Order>, 0, 0);
    for now in 1..20_000 {
        let (task, going) = last.as_ref().map_or((0, false), |o| (o.task, matches!(o.act, Act::Build { .. }) && hole > 0));
        if going { since += 1; } else { since = 0; }
        if since > 60 { (hole, built) = (0, Some(now)); }
        if built == Some(now - 20) && broken < times { (hole, broken) = (1, broken + 1); }
        let place = if going || built.is_some_and(|t| now < t + 40) { at(17, 4, 16) } else { at(30, 3, 30) };
        let need = if hole > 0 { Goods::from([("bricks".into(), hole)]) } else { Goods::new() };
        b.hear(Up::State(State { bot: "Alpha".into(), t: now, at: place, hp: 20., n: last.as_ref().map_or(0, |o| o.n), report: Report { task, how: if going { How::Going } else { How::Done }, need: need.clone(), ..Report::default() }, bag: Goods::from([("bricks".into(), 64), ("dirt".into(), 64)]), room: 20, rod: 0 }), now);
        for d in b.tick(now).0 {
            match d {
                Down::Order(o) => last = Some(o),
                Down::Look { bot, id, .. } => b.hear(Up::Seen { bot, t: now, id, what: Seen::Build { need: need.clone(), extra: 0 } }, now),
            }
        }
        if let Some(how @ (Stage::Done(_) | Stage::Off(_))) = b.stage(id) { return (how.clone(), hole); }
    }
    panic!("it never ends: {:?}", b.stage(id));
}

/// A bot remembers what it has put somewhere to climb on, and to all others that is ground. In real Minecraft two steps of
/// cobblestone stayed beside a house, because somebody else had looked it over. Then they stayed because the one who had put them
/// there said so when it was asked about one corner, and somebody else was sent there, who saw nothing to do, six times.
#[test]
fn whoever_has_climbed_on_something_takes_it_away() {
    for others in 1..4 {
        let s = drawn([(at(12, 3, 16), "bricks"), (at(30, 3, 16), "bricks")]);
        let (steps_at, names) = (at(32, 3, 16), ["Alpha", "Bravo", "Clara", "Delta"]);
        let mut b = Boss::new(Rules::default(), Default::default());
        let id = b.add("two", Build::new(s.clone(), Cut { blocks: 1, ..Cut::default() }), None).unwrap();
        let (mut done, mut steps, mut on) = (vec![], 2, BTreeMap::<String, (Order, i64)>::new());
        let mut end = None;
        for now in 1..4000 {
            // Afterwards Bravo stands nearest to that corner, but all others nearer to the building.
            for (i, bot) in names.iter().enumerate().take(others + 1) {
                let mut r = Report { how: How::Done, ..Report::default() };
                if let Some((Order { task, act: Act::Build { area, .. }, until, .. }, since)) = on.get(*bot) && *until >= now {
                    let there: Vec<_> = s.want.keys().copied().filter(|p| area.has(*p) && !done.contains(p)).collect();
                    let mine = *bot == "Bravo" && area.grow(3, 3, 3).has(steps_at) && done.len() == 2;
                    (r.task, r.how) = (*task, if now < since + if there.is_empty() && !mine { 10 } else { 60 } { How::Going } else { How::Done });
                    if r.how == How::Done { done.extend(there); if mine { steps = 0; } }
                }
                let place = if *bot != "Bravo" { at(10 + i as i32, 3, 18) } else if done.len() < 2 { at(30, 3, 18) } else { at(37, 3, 16) };
                b.hear(Up::State(State { bot: (*bot).into(), t: now, at: place, hp: 20., n: on.get(*bot).map_or(0, |o| o.0.n), report: r, bag: Goods::from([("bricks".into(), 64), ("dirt".into(), 64)]), room: 20, rod: 0 }), now);
            }
            for d in b.tick(now).0 {
                match d {
                    Down::Order(o) => { let since = on.get(&o.bot).filter(|x| x.0.task == o.task).map_or(now, |x| x.1); on.insert(o.bot.clone(), (o, since)); }
                    Down::Look { bot, id, what: Glance::Build { area, .. } } => {
                        let n = s.want.keys().filter(|p| area.has(**p) && !done.contains(p)).count() as u32;
                        let extra = if bot == "Bravo" && area.grow(3, 3, 3).has(steps_at) && done.len() == 2 { steps } else { 0 };
                        b.hear(Up::Seen { bot, t: now, id, what: Seen::Build { need: if n > 0 { Goods::from([("bricks".into(), n)]) } else { Goods::new() }, extra } }, now);
                    }
                    Down::Look { .. } => {}
                }
            }
            if b.stage(id).is_some_and(|s| s.over()) { end = Some(now); break; }
        }
        assert_eq!((b.stage(id).unwrap().text(), done.len(), steps), ("built and looked over", 2, 0), "{others} others, {end:?}");
    }
}

/// One bot alone gets all of a house at once. What doesn't fit into its bag it fetches later: it used to walk to the chest again
/// and again for the rest, and never placed a block.
#[test]
fn more_than_a_bag_holds() {
    let kinds: Vec<&'static str> = world::COLORED[..45].to_vec();
    let s = drawn(kinds.iter().enumerate().flat_map(|(i, k)| (0..2).map(move |z| (at(8 + (i % 23) as i32, 3 + (i / 23) as i32, 16 + z), *k))));
    let mut all: Vec<(&str, u32)> = kinds.iter().map(|k| (*k, 8)).collect();
    all.push(("dirt", 128));
    let mut y = yard(&s, 1, &[(CHEST_AT, &all)]);
    let id = y.boss.add("many", Build::new(s.clone(), Cut { blocks: 1000, high: 48, ..Cut::default() }), None).unwrap();
    assert!(y.run(20_000, |y| over(y, id)).is_some(), "{:?}", y.boss.stage(id));
    assert_eq!(y.boss.stage(id), Some(&Stage::Done("built and looked over".into())));
}

/// Without dirt there is still something to climb with, as long as the building doesn't need it itself. In real Minecraft a bot took
/// two planks and a slab to a roof, and went up there through the finished house.
#[test]
fn takes_something_else_to_climb_with() {
    let s = drawn([(at(16, 3, 16), "cobblestone"), (at(16, 4, 16), "bricks")]);
    for (there, least) in [(40, 12), (12, 0)] {
        let mut b = Boss::new(Rules::default(), Default::default());
        b.stores.add(CHEST_AT);
        b.add("post", Build::new(s.clone(), Cut::default()), None).unwrap();
        let mut n = 0;
        let took = (1..2000).find_map(|now| {
            b.hear(Up::State(State { bot: "Alpha".into(), t: now, at: at(10, 3, 10), hp: 20., n, report: Report { how: How::Done, ..Report::default() }, bag: Goods::new(), room: 30, rod: 0 }), now);
            b.hear(Up::Chest { bot: "Alpha".into(), t: now, at: CHEST_AT, holds: Goods::from([("bricks".into(), 9), ("cobblestone".into(), there)]), room: 20 }, now);
            b.tick(now).0.into_iter().find_map(|d| match d {
                Down::Order(Order { act: Act::Take { goods, .. }, .. }) if !goods.is_empty() => Some(goods),
                Down::Order(o) => { n = o.n; None }
                Down::Look { bot, id, .. } => { b.hear(Up::Seen { bot, t: now, id, what: Seen::Build { need: Goods::from([("bricks".into(), 1), ("cobblestone".into(), 1)]), extra: 0 } }, now); None }
            })
        }).expect("it goes to the chest");
        assert!(took["bricks"] >= 1 && took["cobblestone"] > least && (least > 0 || took["cobblestone"] == 1), "{took:?}");
    }
}

/// What isn't used up goes back into a chest, also when somebody else places the last block. In real Minecraft a bot stood beside
/// the house with 29 blocks in its bag: both chests were out of its reach when it was let go.
#[test]
fn nobody_keeps_what_is_left() {
    let s = drawn([(at(12, 3, 16), "bricks"), (at(30, 3, 16), "bricks")]);
    let mut b = Boss::new(Rules::default(), Default::default());
    b.stores.add(CHEST_AT);
    let id = b.add("two", Build::new(s.clone(), Cut { blocks: 1, ..Cut::default() }), None).unwrap();
    let (mut done, mut left, mut on) = (vec![], BTreeMap::from([("Alpha", 0u32), ("Bravo", 9)]), BTreeMap::<&str, (Order, i64)>::new());
    for now in 1..4000 {
        // Alpha takes ten times as long. Bravo is in there until then, and gets to no chest.
        for (bot, x, ticks) in [("Alpha", 10, 600), ("Bravo", 32, 60)] {
            let mut r = Report { how: How::Done, ..Report::default() };
            if let Some((Order { task, act, until, .. }, since)) = on.get(bot) && *until >= now {
                r.task = *task;
                match act {
                    Act::Build { area, .. } => if now < since + ticks { r.how = How::Going } else { done.extend(s.want.keys().copied().filter(|p| area.has(*p) && !done.contains(p)).collect::<Vec<_>>()); },
                    Act::Put { .. } if done.len() < 2 => r.how = How::Stuck(Why::NoWay),
                    Act::Put { .. } => { left.insert(bot, 0); }
                    _ => {}
                }
            }
            let bag = Goods::from([("bricks".into(), left[bot] + u32::from(done.len() < 2)), ("dirt".into(), 64)]);
            b.hear(Up::State(State { bot: bot.into(), t: now, at: at(x, 3, 12), hp: 20., n: on.get(bot).map_or(0, |o| o.0.n), report: r, bag, room: 20, rod: 0 }), now);
        }
        if now % 50 == 1 { b.hear(Up::Chest { bot: "Alpha".into(), t: now, at: CHEST_AT, holds: Goods::new(), room: 20 }, now); }
        for d in b.tick(now).0 {
            match d {
                Down::Order(o) => { let bot = if o.bot == "Alpha" { "Alpha" } else { "Bravo" }; let since = on.get(bot).filter(|x| x.0.task == o.task).map_or(now, |x| x.1); on.insert(bot, (o, since)); }
                Down::Look { bot, id, what: Glance::Build { area, .. } } => {
                    let n = s.want.keys().filter(|p| area.has(**p) && !done.contains(p)).count() as u32;
                    b.hear(Up::Seen { bot, t: now, id, what: Seen::Build { need: if n > 0 { Goods::from([("bricks".into(), n)]) } else { Goods::new() }, extra: 0 } }, now);
                }
                Down::Look { .. } => {}
            }
        }
        if b.stage(id).is_some_and(|s| s.over()) { assert_eq!((b.stage(id).unwrap().text(), left["Bravo"]), ("built and looked over", 0)); return; }
    }
    panic!("{:?}, {done:?}, {left:?}", b.stage(id));
}

/// Four bots stood beside a small field while a few plants of it were ripe: two fifths of a plot had to be, before anybody went.
#[test]
fn nothing_stays_ripe_for_two_minutes() {
    let mut worst = 0;
    for seed in 0..4 {
        let (mut y, area) = field(18, 4, seed, Wire::default(), 7);
        y.warm_up();
        y.boss.add("farm", Farm::new(Field::wheat(area, true)), None).unwrap();
        let mut since: std::collections::HashMap<Pos, i64> = Default::default();
        for _ in 0..60_000 {
            y.tick();
            if y.now % 20 == 0 { for p in area.all() { if y.world.get(p) == Block::Wheat(7) { worst = worst.max(y.now - *since.entry(p).or_insert(y.now)); } else { since.remove(&p); } } }
        }
    }
    assert!(worst < 2400, "{} s", worst / 20);
    println!("{} s", worst / 20);
}
