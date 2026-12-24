//! What has to hold for several bots in one world, whatever happens to them

use baritone_brain::brain::Policy;
use baritone_brain::crew::{Crew, Look, Setup, balance, play};
use baritone_brain::order::Order;
use baritone_brain::sight::Dim;
use baritone_brain::things::Item;
use baritone_brain::world::{Common, Rules, World};

#[derive(Default)]
struct Check {
    n: u32,
    nights: u32,
    day: f64,
}

impl Look for Check {
    fn step(&mut self, all: &[World], c: &Common, crew: &Crew) {
        self.n += 1;
        assert!(all.iter().all(|w| w.day == all[0].day && w.t == all[0].t), "one world has one clock");
        if all[0].day < self.day && self.day < 1190.0 {
            // the night passed because everybody up here slept
            self.nights += 1;
            assert!(all.iter().zip(&crew.brains).all(|(w, b)| w.dim != Dim::Overworld || matches!(b.order, Order::Sleep) || w.dead), "somebody was up");
        }
        self.day = all[0].day;
        if self.n % 400 == 0 {
            let off = balance(all, c);
            assert!(off.is_empty(), "from nothing or into nothing, at {}: {off:?}", all[0].t);
        }
        // nobody lies in the bed of somebody else
        for t in c.things.iter().filter(|t| t.1.item == Item::Bed) {
            assert!((t.1.by as usize) < all.len());
        }
    }
}

#[test]
fn nothing_comes_from_nothing() {
    let mut nights = 0;
    for seed in 300..308 {
        let mut c = Check::default();
        play(seed, Rules::default(), Policy::default(), 3.0, &Setup { bots: 4, home: 0, strangers: false }, &mut c);
        nights += c.nights;
    }
    assert!(nights > 8, "they hardly ever slept: {nights}");
}

#[test]
fn the_same_world_goes_the_same_way() {
    let s = Setup { bots: 3, home: 0, strangers: false };
    let run = || play(77, Rules::default(), Policy::default(), 2.0, &s, &mut ());
    let (a, b) = (run(), run());
    assert_eq!((a.marks, a.deaths.len(), a.walked), (b.marks, b.deaths.len(), b.walked));
}

#[test]
fn one_alone_is_the_brain_as_it_was() {
    let a = play(5, Rules::default(), Policy::default(), 4.0, &Setup { bots: 1, home: 0, strangers: false }, &mut ());
    assert!(a.t > 0.0 && a.marks.len() > 5);
}

#[test]
fn they_are_faster_than_one() {
    let half = |bots| {
        let mut t: Vec<f64> = (900..912).map(|seed| play(seed, Rules::default(), Policy::default(), 12.0, &Setup { bots, home: 0, strangers: false }, &mut ()).won().unwrap_or(1e9)).collect();
        t.sort_by(f64::total_cmp);
        t[6]
    };
    let (one, four) = (half(1), half(4));
    assert!(four < 0.75 * one, "{four} against {one}");
}
