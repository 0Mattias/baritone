//! What has to hold in every run, however it goes.

use baritone_brain::brain::{Brain, Policy};
use baritone_brain::order::{Can, Order, Skill, Status};
use baritone_brain::play::{Mark, Watch, many, play};
use baritone_brain::sight::Dim;
use baritone_brain::steps::{ALWAYS, STEPS};
use baritone_brain::things::{At, Bag, Item, RECIPES, recipe};
use baritone_brain::world::{Rules, World};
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
    assert!(won.len() >= 36, "only {} of 60", won.len());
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
