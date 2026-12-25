//! What has to hold in every run, however it goes.

use baritone_brain::brain::{Brain, Policy};
use baritone_brain::order::{Can, Order, Skill, Status};
use baritone_brain::play::{Mark, Watch, many, play};
use baritone_brain::sight::{Dim, How, Kind, Mob, Seen, Sight, Spot};
use baritone_brain::steps::{ALWAYS, STEPS};
use baritone_brain::things::{At, Bag, Item, RECIPES, Tool, recipe};
use baritone_brain::world::{Rules, World};
use baritone_brain::link::json::Json;
use baritone_brain::link::talker::Talker;
use std::collections::{HashMap, HashSet};

/// Worse than the made-up world is: every rule and every way of losing things comes up often
fn rough() -> Rules {
    Rules { bite: 1.5, crowd: 1.5, clumsy: 3.0, hangs: 5.0, ..Rules::default() }
}

struct Books;

impl Watch for Books {
    fn step(&mut self, w: &World, _: &Brain, order: &Order) {
        assert!(w.bag.slots() <= 36, "{} slots after {order:?}", w.bag.slots());
        for &item in Item::ALL {
            assert_eq!(w.everywhere(item), w.made[item as usize], "{item:?} after {order:?} at {:.0} s", w.t);
        }
    }
}

#[test]
fn nothing_comes_from_nothing() {
    for seed in 0..8 {
        play(seed, rough(), Policy::default(), 8.0, &mut Books);
        play(seed, Rules::default(), Policy::default(), 8.0, &mut Books);
    }
}

/// The rules that must win, checked against the world as it was when the order was given
struct Rulebook {
    before: Option<(Dim, bool, bool, bool)>,
}

impl Watch for Rulebook {
    fn step(&mut self, w: &World, b: &Brain, order: &Order) {
        // beds open a little before the first mobs come
        let now = (w.dim, w.dead, w.lava.is_some(), (627.0..1165.0).contains(&w.day));
        if let Some((dim, dead, lava, late)) = self.before.replace(now) {
            assert_eq!(dead, *order == Order::Respawn, "dead: {dead}, and it orders {order:?}");
            assert!(!lava || dead || *order == Order::GetOut, "in lava, and it orders {order:?}");
            // a bed anywhere else blows up
            assert!(!matches!(order, Order::Sleep | Order::SetSpawn) || dim == Dim::Overworld, "{order:?} in {dim:?}");
            assert!(*order != Order::Sleep || late, "to bed in the daytime");
            assert!(!matches!(order, Order::FillBucket | Order::Pour { .. }) || dim == Dim::Overworld, "water in {dim:?}");
            assert!(!b.why.is_empty());
        }
    }
}

#[test]
fn the_safety_rules_always_win() {
    for seed in 100..120 {
        play(seed, rough(), Policy::default(), 8.0, &mut Rulebook { before: None });
    }
}

#[test]
fn the_same_seed_is_the_same_run() {
    for seed in 0..4 {
        let go = || play(seed, rough(), Policy::default(), 4.0, &mut ());
        let (a, b) = (go(), go());
        assert_eq!((a.marks, a.orders, a.bag, a.walked.to_bits()), (b.marks, b.orders, b.bag, b.walked.to_bits()));
    }
}

/// Never does what the bot can't
struct Within(Can);

impl Watch for Within {
    fn step(&mut self, _: &World, _: &Brain, order: &Order) {
        // the dead have nothing else to ask for
        assert!(self.0.may(order) || *order == Order::Respawn, "{order:?} needs more than it has");
    }
}

#[test]
fn it_orders_nothing_that_the_bot_cannot_do() {
    for skill in Skill::ALL.into_iter().filter(|s| *s != Skill::Report) {
        let can = Can::ALL.without(skill);
        for seed in 0..3 {
            play(seed, Rules { can, ..Rules::default() }, Policy::default(), 2.0, &mut Within(can));
        }
    }
    let today = Can::today();
    let t = play(1, Rules { can: today, ..Rules::default() }, Policy::default(), 2.0, &mut Within(today));
    assert_eq!(t.furthest(), Some(Mark::Wood));
}

/// It gets there most of the time, also after dying
#[test]
fn it_gets_there() {
    let all = many(20_000..20_060, Rules::default(), Policy::default(), 12.0);
    let won: Vec<_> = all.iter().filter(|t| t.won().is_some()).collect();
    // twelve hours are short for it, with beasts as strong as the real ones and more
    assert!(won.len() >= 14, "only {} of 60", won.len());
    assert!(won.iter().filter(|t| t.deaths.len() > 3).count() > 5, "none of them came back from a loss");
    // without the rules hardly anything gets there
    let bare = many(20_000..20_020, Rules::default(), Policy { guard: false, ..Policy::default() }, 6.0);
    assert!(bare.iter().filter(|t| t.won().is_some()).count() < 4);
}

#[test]
fn every_step_comes_after_the_ones_it_needs() {
    let mut names = HashSet::new();
    for s in STEPS {
        assert!(s.after.iter().all(|a| names.contains(a)), "{} comes too early", s.name);
        assert!(names.insert(s.name));
    }
    assert!(STEPS.iter().chain(ALWAYS).all(|s| (s.status != Status::Missing) || !s.missing.is_empty()));
}

/// Every recipe leads back to things that lie around in the world
#[test]
fn recipes_lead_back_to_the_ground() {
    use Item::*;
    let found = [Log, Cobble, Coal, RawIron, RawGold, Diamond, Flint, Wool, Hay, RawMeat, BlazeRod, Pearl, Feather, Thread, Obsidian];
    let mut can: HashMap<Item, bool> = found.into_iter().map(|i| (i, true)).collect();
    for _ in 0..8 {
        for r in RECIPES {
            assert!(r.gives > 0 && !r.from.is_empty());
            let there = r.from.iter().all(|(i, _)| can.contains_key(i));
            let place = match r.at {
                At::Hand => true,
                At::Table => can.contains_key(&Table),
                At::Furnace => can.contains_key(&Furnace),
            };
            if there && place {
                can.insert(r.makes, true);
            }
        }
    }
    for r in RECIPES {
        assert!(can.contains_key(&r.makes), "no way to {:?}", r.makes);
        assert_eq!(recipe(r.makes).unwrap().gives, r.gives, "{:?} is there twice", r.makes);
    }
}

#[test]
fn a_bag_has_36_slots() {
    let mut bag = Bag::default();
    assert_eq!(bag.add(Item::Cobble, 5000), 36 * 64);
    assert_eq!((bag.free(), bag.fits(Item::Cobble), bag.fits(Item::Log)), (0, 0, 0));
    assert_eq!(bag.take(Item::Cobble, 65), 65);
    assert_eq!(bag.fits(Item::Pearl), 16);
    assert_eq!(bag.take(Item::Pearl, 3), 0);
}

/// What a bot with these things sees that stands on the grass at noon, with nothing about
fn plain(things: &[Item]) -> Sight {
    let mut s = World::new(1, Rules::default()).sight();
    (s.dim, s.day, s.hp, s.food, s.deep, s.wet) = (Dim::Overworld, 300.0, 20.0, 20.0, 0.0, false);
    s.mobs.clear();
    for &i in things {
        match i.lasts() {
            Some(left) if i.armour().is_some() => s.worn[i.armour().unwrap().1] = Some(Tool { item: i, left }),
            Some(left) => s.bag.tools.push(Tool { item: i, left }),
            None => {
                s.bag.add(i, 64);
            }
        }
    }
    s
}

/// It dug down beside the sea, came up for air and dug down again, a dozen times over
#[test]
fn it_leaves_where_holes_run_full() {
    let mut b = Brain::new(Policy::default());
    let mut s = plain(&[Item::StonePick, Item::StoneSword, Item::Cobble]);
    s.day = 800.0;
    let water: Vec<Seen> = (-3..=0).flat_map(|i| (-6..6).map(move |j| (i, j))).map(|(i, j)| Seen { spot: Spot::Water, x: s.x + 16.0 * i as f64, z: s.z + 16.0 * j as f64, n: 64 }).collect();
    s.fresh = water;
    let mut wet = 0;
    for _ in 0..4 {
        let order = b.think(&s);
        s.fresh.clear();
        s.how = How::Going;
        if let Order::Go { x, z } = order {
            assert_eq!(wet, 2, "after two times");
            assert!(s.far(x, z) > 40.0 && x > s.x + 20.0, "to dry land, not {:.0} {:.0} from here", x - s.x, z - s.z);
            return;
        }
        assert!(matches!(order, Order::Mine { .. }), "{order:?}");
        s.t += 15.0;
        (s.deep, s.wet, s.air, s.how) = (6.0, true, 3.0, How::Going);
        assert_eq!(b.think(&s), Order::GetOut);
        wet += 1;
        s.t += 5.0;
        s.x += 1.0;
        (s.deep, s.wet, s.air, s.how) = (0.0, false, 15.0, How::Done);
    }
    panic!("it goes on and on");
}

/// Some of them are angry and stay where they are. In diamond armour it doesn't wait long for them
#[test]
fn it_goes_to_the_enderman_that_never_comes() {
    let diamond = [Item::DiamondHelmet, Item::DiamondChest, Item::DiamondLegs, Item::DiamondBoots];
    let iron = [Item::IronHelmet, Item::IronChest, Item::IronLegs, Item::IronBoots];
    for (worn, least) in [(diamond, 5.0), (iron, 30.0)] {
        let mut s = plain(&[worn[0], worn[1], worn[2], worn[3], Item::DiamondSword, Item::Meat, Item::Cobble]);
        s.dim = Dim::Nether;
        s.fresh = vec![Seen { spot: Spot::Warped, x: s.x, z: s.z, n: 64 }];
        for far in [12.0, 30.0] {
            let mut b = Brain::new(Policy::default());
            s.mobs.clear();
            s.how = How::Done;
            assert_eq!(b.think(&s), Order::Ambush);
            s.how = How::Going;
            s.mobs = vec![Mob { id: 7, kind: Kind::Enderman, x: s.x + far, z: s.z, up: 0.0, hp: 40.0, angry: true }];
            let began = s.t;
            while b.think(&s) != (Order::Fight { id: 7 }) {
                s.t += 0.25;
                assert!(s.t - began < 60.0, "{far} blocks away, and it waits");
            }
            assert!(s.t - began > least, "{far} blocks away, and it goes at once");
            s.t += 100.0;
        }
    }
}

/// A bot that says how it is, and does nothing
fn told(t: &mut Talker, now: i64, at: [f64; 3], bag: &str, near: &str) -> Vec<Json> {
    t.hear(&format!(r#"{{"k":"state","bot":"a","t":{now},"p":[{},{},{}],"hp":20}}"#, at[0], at[1], at[2]));
    t.tick(now);
    let lines: Vec<Json> = t.lines().iter().map(|l| Json::read(l).unwrap()).collect();
    for l in lines.iter().filter(|l| l.get("k").text() == Some("look")) {
        let what = match l.get("what").get("at").text() {
            Some("me") => format!(r#"{{"of":"me","hp":20,"food":20,"air":300,"day":6000,"deep":0,"open":9,"worn":{{}},"bag":{bag},"tools":[]}}"#),
            _ if l.get("what").has("blocks") => r#"{"of":"near","blocks":{}}"#.into(),
            _ => format!(r#"{{"of":"near",{near}}}"#),
        };
        t.hear(&format!(r#"{{"k":"seen","bot":"a","t":{now},"id":{},"what":{what}}}"#, l.get("id").f()));
    }
    lines.into_iter().filter(|l| l.get("k").text() == Some("order")).map(|l| l.get("act").clone()).collect()
}

fn talker() -> Talker {
    let mut t = Talker::new("a");
    t.hear(r#"{"k":"hello","v":1,"bot":"a","can":[]}"#);
    t
}

/// It died in a shaft, and stood on the grass above what it had lost until it gave up
#[test]
fn it_goes_down_to_what_it_lost() {
    let mut t = talker();
    let near = r#""alive":[],"lies":[{"id":1,"what":"stone_sword","n":1,"p":[0.5,36,0.5]}],"frames":[]"#;
    let mut acts = vec![];
    for now in 0..100 {
        acts.extend(told(&mut t, now, [0.5, 65.0, 0.5], "{}", near));
        t.set(&Order::Fetch { x: 0.0, z: 0.0 });
    }
    assert_eq!(acts[0].get("to").spot(), Some([0.0, 36.0, 0.0]), "{:?}", acts[0].to_string());
}

/// One furnace takes five minutes for thirty
#[test]
fn it_fills_all_furnaces() {
    let mut t = talker();
    let (mut raw, mut coal, mut iron) = (30, 10, 0);
    let mut inside = [(0, 0i64); 3];
    let mut at = None;
    for now in 0..4000 {
        for place in 1..=3 {
            if now == 20 * place {
                t.set(&Order::Place(Item::Furnace));
            }
        }
        if now == 100 {
            t.set(&Order::Smelt { item: Item::Iron, n: 30 });
        }
        if t.order == (Order::Smelt { item: Item::Iron, n: 30 }) && t.how == How::Done {
            assert_eq!((raw, iron), (0, 30));
            assert!(now < 2700, "it took {} seconds", now / 20);
            return;
        }
        let bag = format!(r#"{{"furnace":3,"raw_iron":{raw},"coal":{coal},"iron_ingot":{iron}}}"#);
        for a in told(&mut t, now, [0.5, 65.0, 0.5], &bag, r#""alive":[],"lies":[],"frames":[]"#) {
            at = Some(a);
        }
        let Some(a) = at.clone().filter(|_| now % 10 == 0) else { continue };
        let done = format!(r#"{{"k":"work","bot":"a","t":{now},"job":"b{}","how":{{"is":"done"}}}}"#, t.jobs());
        match a.get("do").text().unwrap() {
            "use" => {
                t.hear(&format!(r#"{{"k":"put","bot":"a","t":{now},"what":"furnace","at":[{},65,0]}}"#, now / 20));
                t.hear(&done);
                at = None;
            }
            "smelt" => {
                let oven = &mut inside[a.get("at").spot().unwrap()[0] as usize - 1];
                // what is done by now comes out, what is missing goes in, and one piece of coal
                let made = if oven.1 > 0 { (((now - oven.1) / 200) as i32).min(oven.0).min(8) } else { 0 };
                if made > 0 {
                    (oven.0, iron, oven.1) = (oven.0 - made, iron + made, now);
                }
                let left = (a.get("n").f() as i32 - iron).max(0);
                let goes = (left - oven.0).clamp(-oven.0, raw);
                if goes > 0 && oven.0 == 0 {
                    oven.1 = now;
                    coal -= 1;
                }
                (oven.0, raw) = (oven.0 + goes, raw - goes);
                if left == 0 {
                    t.hear(&done);
                    at = None;
                }
            }
            _ => {}
        }
    }
    panic!("never done: {raw} left, {iron} made");
}
