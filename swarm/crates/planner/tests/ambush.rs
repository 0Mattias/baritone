//! From the logout to the end of the wait, with the messages that a bot would send.
use std::collections::BTreeMap;
use swarm_link::{Act, Down, Gone, How, Order, Saw, State, Up, VERSION, Vec3};
use swarm_planner::{Planner, Rules, Stage, ambush::{Ambush, Settings, Spot}, cage::Cage};

struct World { p: Planner, id: u32, t: i64, bots: BTreeMap<String, (Vec3, BTreeMap<String, u32>, Option<(String, String, String)>)>, have: BTreeMap<String, Order>, seen: Option<Vec3>, other: Vec<(String, Vec3)> }
fn left(gliding: bool, v: Vec3, ground: Option<f64>) -> Gone { Gone { bot: "a".into(), t: 98, at: 100, other: "runner".into(), how: "left".into(), p: [8.6, 90.4, 8.4], v, gliding, ground } }

impl World {
    fn new(n: usize, set: Settings, g: Gone) -> World {
        let mut w = World { p: Planner::new(Rules::default()), id: 0, t: 100, bots: BTreeMap::new(), have: BTreeMap::new(), seen: None, other: vec![] };
        for i in 0..n {
            let b = ["a", "b", "c", "d", "e"][i].to_string();
            w.p.hear(Up::Hello { v: VERSION, bot: b.clone(), name: b.clone(), can: ["fly", "meet", "land", "halt", "go", "build"].map(String::from).into() }, 99).unwrap();
            w.bots.insert(b, ([i as f64 * 20., 100., 0.], BTreeMap::new(), None));
        }
        w.id = w.p.add(Ambush::new(set, g));
        w
    }
    fn give(&mut self, bot: &str, what: &[(&str, u32)]) { self.bots.get_mut(bot).unwrap().1 = what.iter().map(|(a, b)| (a.to_string(), *b)).collect(); }
    fn run(&mut self, ticks: i64) {
        for _ in 0..ticks {
            self.t += 1;
            for (b, (p, bag, work)) in &self.bots {
                self.p.hear(Up::State(State { bot: b.clone(), t: self.t, p: *p, hp: 20., rockets: 64, wing: 400, ..Default::default() }), self.t).unwrap();
                let (job, is, why) = work.clone().unwrap_or_default();
                self.p.hear(Up::Work { bot: b.clone(), t: self.t, job, how: How { is, why }, bag: bag.clone() }, self.t).unwrap();
                if let Some(p) = self.seen { self.p.hear(Up::Saw(Saw { bot: b.clone(), t: self.t, other: "runner".into(), p, gliding: true }), self.t).unwrap(); }
                for (n, p) in &self.other { self.p.hear(Up::Saw(Saw { bot: b.clone(), t: self.t, other: n.clone(), p: *p, gliding: true }), self.t).unwrap(); }
            }
            for d in self.p.tick(self.t).0 { if let Down::Order(o) = d { self.have.insert(o.bot.clone(), o); } }
        }
    }
    /// The bot has done what it has been ordered to on foot.
    fn done(&mut self, bot: &str, is: &str, why: &str) { let job = self.have[bot].job.clone(); self.bots.get_mut(bot).unwrap().2 = Some((job, is.into(), why.into())); }
    fn count(&self, name: &str) -> usize { self.have.values().filter(|o| o.act.name() == name).count() }
    fn stage(&self) -> String { self.p.stage(self.id).unwrap().text().into() }
}

#[test]
fn builds_a_trap_and_leaves_four_at_it() {
    let mut w = World::new(5, Settings::new("runner"), left(true, [1.2, -0.7, 0.4], Some(70.)));
    w.run(20);
    assert_eq!((w.count("fly"), w.stage()), (5, "runner logged out, circling, no trap: nobody has the blocks".into()));
    let c = Cage::around([8.6, 90.4, 8.4], [1.2, -0.7, 0.4], true).unwrap();
    w.give("c", &[("obsidian", 128), ("cobblestone", 128)]);
    w.run(20);
    assert_eq!((w.have["c"].act.name(), w.count("fly")), ("go", 4));
    w.done("c", "going", ""); w.run(20);
    assert_eq!(w.have["c"].act.name(), "go");
    w.done("c", "done", ""); w.run(20);
    let Act::Build { file, area, corner, sum, .. } = &w.have["c"].act else { panic!("{:?}", w.have["c"]) };
    assert_eq!((file.clone(), *area, *corner, sum.clone().unwrap()), (c.file(false), c.area(), c.area()[0], c.sum(false)));
    // The same order again keeps its name, so the bot goes on with it.
    let job = w.have["c"].job.clone();
    w.run(20);
    assert_eq!(w.have["c"].job, job);
    w.done("c", "done", ""); w.run(20);
    assert_eq!((w.count("go"), w.count("land"), w.stage()), (4, 1, "runner logged out, waiting at the trap".into()));
    // One runs out, and one of the free ones takes over.
    let first = w.have.values().find(|o| o.act.name() == "go").unwrap().bot.clone();
    w.p.hear(Up::Bye { bot: first.clone(), t: w.t, why: "stopping".into() }, w.t).unwrap();
    w.bots.remove(&first); w.have.remove(&first);
    w.run(20);
    assert_eq!(w.count("go"), 4);
}

#[test]
fn goes_for_it_when_it_is_back_and_ends_when_it_is_dead_or_away() {
    for dead in [true, false] {
        let mut w = World::new(3, Settings::new("runner"), left(true, [0.; 3], None));
        w.run(100);
        w.p.hear(Up::Gone(left(true, [0.; 3], None)), w.t).unwrap();
        w.p.hear(Up::Back { bot: "a".into(), t: w.t, other: "runner".into() }, w.t).unwrap();
        w.seen = Some([8.6, 90.4, 8.4]);
        w.run(10);
        assert_eq!((w.count("meet"), w.stage()), (3, "runner is back".into()));
        if dead { w.seen = None; w.p.hear(Up::Gone(Gone { t: w.t, at: w.t, how: "died".into(), ..left(true, [0.; 3], None) }), w.t).unwrap(); } else { w.seen = Some([40., 95., 8.]); }
        w.run(10);
        assert_eq!(w.p.stage(w.id), Some(&Stage::Done(if dead { "runner is dead" } else { "runner is back, and out of the trap" }.into())));
    }
}

#[test]
fn waits_again_when_it_leaves_again() {
    let mut w = World::new(3, Settings::new("runner"), left(false, [0.; 3], Some(90.)));
    w.run(100);
    w.p.hear(Up::Gone(left(false, [0.; 3], Some(90.))), w.t).unwrap();
    w.p.hear(Up::Back { bot: "a".into(), t: w.t, other: "runner".into() }, w.t).unwrap();
    w.run(5);
    w.p.hear(Up::Gone(Gone { t: w.t, at: w.t, ..left(false, [0.; 3], Some(90.)) }), w.t).unwrap();
    w.run(5);
    assert!(w.stage().starts_with("runner logged out"), "{}", w.stage());
}

#[test]
fn gives_up_after_a_while_and_says_so() {
    let mut w = World::new(3, Settings { patrol: 300, ..Settings::new("runner") }, left(true, [1.6, 0., 0.], None));
    w.run(290); assert_eq!(w.count("fly"), 3);
    w.run(20); assert_eq!(w.p.stage(w.id), Some(&Stage::Off("runner hasn't come back".into())));
}

#[test]
fn builds_nothing_where_the_place_is_not_known_or_too_high() {
    for g in [left(true, [1.6, 0., 0.], None), left(true, [1.6, 0., 0.], Some(20.)), Gone { t: 60, ..left(false, [0.; 3], Some(90.)) }, left(true, [9., 0., 0.], Some(90.))] {
        assert_eq!(Ambush::new(Settings::new("runner"), g).spot.cage, None);
    }
    assert!(Ambush::new(Settings::new("runner"), left(false, [0.; 3], Some(90.4))).spot.cage.is_some());
}

#[test]
fn strangers_call_everybody_back_but_friends_do_not() {
    let g = left(false, [0.; 3], Some(90.));
    let spot = Spot { cage: Cage::around(g.p, g.v, false), gone: g, stands: true };
    for (friend, called) in [("nobody", true), ("y", false)] {
        let mut w = World::new(5, Settings::new("runner"), left(false, [0.; 3], Some(90.)));
        w.p.stop(w.id, "for this test");
        w.id = w.p.add(Ambush::again(Settings { friends: vec![friend.into()], ..Settings::new("runner") }, spot.clone()));
        w.run(30);
        assert_eq!(w.count("go"), 4);
        w.other = vec![("x".into(), [30., 95., 0.]), ("y".into(), [40., 95., 0.])];
        w.run(20);
        assert_eq!(w.count("fly") == 5, called, "{:?}", w.stage());
    }
}

#[test]
fn goes_on_after_a_restart() {
    let mut w = World::new(5, Settings::new("runner"), left(false, [0.; 3], Some(90.)));
    w.give("a", &[("obsidian", 64), ("cobblestone", 64)]);
    w.run(10); w.done("a", "done", ""); w.run(10); w.done("a", "done", ""); w.run(10);
    let g = left(false, [0.; 3], Some(90.));
    let a = Ambush::again(Settings::new("runner"), Spot { cage: Cage::around(g.p, g.v, false), gone: g, stands: true });
    let line = a.save();
    w.p.restart(w.t);
    w.id = w.p.add(Ambush::load(Settings::new("runner"), &line).unwrap());
    w.run(30);
    assert_eq!((w.count("go"), w.stage()), (4, "runner logged out, waiting at the trap".into()));
    assert!(Ambush::load(Settings::new("runner"), "{}").is_err());
}

/// Nobody drops before the lid is open, and the hole is begun as soon as the player moves, or once anybody can be hurt.
#[test]
fn opens_the_lid_and_drops_when_it_is_open() {
    for moves in [true, false] {
        let g = left(true, [0.; 3], Some(70.));
        let c = Cage::around(g.p, g.v, true).unwrap();
        let mut w = World::new(5, Settings::new("runner"), g.clone());
        w.p.stop(w.id, "for this test");
        w.id = w.p.add(Ambush::again(Settings::new("runner"), Spot { cage: Some(c), gone: g.clone(), stands: true }));
        w.run(50);
        w.p.hear(Up::Gone(g.clone()), w.t).unwrap();
        w.p.hear(Up::Back { bot: "a".into(), t: w.t, other: "runner".into() }, w.t).unwrap();
        w.seen = Some(g.p);
        w.run(20);
        assert_eq!((w.count("build"), w.count("meet"), w.count("go")), (0, 0, 4), "{}", w.stage());
        if moves { w.seen = Some([8.6, 90.2, 8.4]); w.run(6); } else { w.run(46); }
        assert_eq!((w.count("build"), w.count("meet")), (1, 0));
        let o = w.have.values().find(|o| o.act.name() == "build").unwrap();
        assert!(matches!(&o.act, Act::Build { file, area, .. } if *file == c.file(true) && *area == [c.hole(); 2]));
        // The highest steps off first, because it falls longest, and whoever flies comes when it is open.
        let mut order = vec![];
        for _ in 0..60 { w.run(1); let n = w.count("meet"); if order.last() != Some(&n) { order.push(n); } }
        assert_eq!((w.count("build"), order), (1, vec![0, 1, 2, 3, 4]));
    }
}
