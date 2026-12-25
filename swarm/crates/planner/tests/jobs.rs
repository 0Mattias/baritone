//! The longer jobs, one plan at a time: who is sent where, and what bots that don't know the newer orders get instead.
use std::collections::BTreeMap;
use swarm_link::{Act, Down, Saw, State, Up, VERSION, Vec3};
use swarm_planner::{Planner, Rules, escort::{self, Escort}, pack::{self, Pack}, search::{self, From, Search}, swap::Swap};

const ALL: [&str; 8] = ["fly", "meet", "land", "soar", "sweep", "guard", "hurt", "refill"];

struct Crew { p: Planner, t: i64, bots: Vec<(String, Vec3, u32, bool)>, acts: BTreeMap<String, Act> }
impl Crew {
    fn new(rules: Rules, at: &[Vec3], can: &[&str]) -> Crew {
        let mut p = Planner::new(rules);
        let bots: Vec<_> = at.iter().enumerate().map(|(i, at)| (format!("b{i}"), *at, 640, true)).collect();
        for b in &bots { p.hear(Up::Hello { v: VERSION, bot: b.0.clone(), name: String::new(), can: can.iter().map(|c| c.to_string()).collect() }, 0).unwrap(); }
        Crew { p, t: 0, bots, acts: BTreeMap::new() }
    }
    /// So many ticks in which nobody moves, and `seen` are seen by all.
    fn run(&mut self, ticks: i64, seen: &[(&str, Vec3, Vec3)]) {
        for _ in 0..ticks {
            self.t += 1;
            let t = self.t;
            for (b, at, rockets, gliding) in &self.bots {
                for (n, p, v) in seen { self.p.hear(Up::Saw(Saw { bot: b.clone(), t, other: n.to_string(), p: std::array::from_fn(|i| p[i] + v[i] * t as f64), gliding: true }), t).unwrap(); }
                self.p.hear(Up::State(State { bot: b.clone(), t, p: *at, v: [1., 0., 0.], hp: 20., gliding: *gliding, rockets: *rockets, wing: 430, ..State::default() }), t).unwrap();
            }
            for d in self.p.tick(t).0 { if let Down::Order(o) = d { self.acts.insert(o.bot, o.act); } }
        }
    }
    fn whom(&self) -> Vec<&str> { self.acts.values().filter_map(|a| if let Act::Meet { other, .. } = a { Some(other.as_str()) } else { None }).collect() }
}
fn row(n: usize) -> Vec<Vec3> { (0..n).map(|i| [10. * i as f64, 150., 0.]).collect() }
const STILL: Vec3 = [0.; 3];

#[test]
fn a_search_sends_them_apart_and_ends_when_somebody_is_seen() {
    for (can, name) in [(&ALL[..], "sweep"), (&ALL[..3], "fly")] {
        let mut c = Crew::new(Rules::default(), &row(3), can);
        let set = search::Settings { target: Some("one".into()), friends: vec![], from: From::Area { x: 0., z: 0., half: 1000. }, min: 1, max: 3, floor: 64., roof: 300., limit: 5000 };
        let job = c.p.add(Search::new(set));
        c.run(10, &[]);
        let ways: Vec<Vec3> = c.acts.values().map(|a| match a { Act::Sweep { vel, .. } | Act::Fly { vel, .. } => *vel, a => panic!("{a:?}") }).collect();
        assert!(c.acts.values().all(|a| a.name() == name), "{:?}", c.acts);
        for i in 0..3 { for j in 0..i { assert!(ways[i][0] * ways[j][0] + ways[i][2] * ways[j][2] < 2.4, "{ways:?}"); } }
        c.run(10, &[("somebody", [0., 150., 50.], STILL)]);
        assert!(!c.p.stage(job).unwrap().over());
        c.run(10, &[("one", [0., 150., 50.], STILL)]);
        assert!(c.p.stage(job).unwrap().over());
    }
}

#[test]
fn an_escort_hits_whoever_hurt_the_player_or_a_bot_and_nobody_else() {
    let mut c = Crew::new(Rules::default(), &row(3), &ALL);
    c.p.add(Escort::new(escort::Settings { friends: vec!["pal".into()], ..escort::Settings::new("ward") }));
    let all = [("ward", [10., 150., 3.], STILL), ("bad", [20., 150., 10.], STILL), ("pal", [20., 150., 8.], STILL), ("passer", [5., 150., 6.], STILL)];
    let foes = |c: &Crew| { let mut f: Vec<String> = c.acts.values().flat_map(|a| if let Act::Guard { foes, .. } = a { foes.clone() } else { panic!("{a:?}") }).collect(); f.sort(); f.dedup(); f };
    c.run(20, &all);
    assert!(foes(&c).is_empty());
    let hurt = |c: &mut Crew, other: &str, by: &str| { let t = c.t; c.p.hear(Up::Hurt { bot: "b0".into(), t, other: other.into(), by: by.into() }, t).unwrap(); c.run(10, &all); };
    hurt(&mut c, "passer", "bad");
    assert!(foes(&c).is_empty(), "what others do to each other is none of its business");
    hurt(&mut c, "ward", "pal");
    hurt(&mut c, "b1", "ward");
    hurt(&mut c, "ward", "b2");
    assert!(foes(&c).is_empty(), "never a friend, nor the player, nor a bot");
    hurt(&mut c, "ward", "bad");
    assert_eq!(foes(&c), ["bad"]);
    hurt(&mut c, "b1", "passer");
    assert_eq!(foes(&c), ["bad", "passer"]);
}

#[test]
fn an_escort_without_the_newer_orders_still_flies_beside_the_player() {
    let mut c = Crew::new(Rules::default(), &row(3), &ALL[..3]);
    c.p.add(Escort::new(escort::Settings { foes: vec!["bad".into()], ..escort::Settings::new("ward") }));
    c.run(20, &[("ward", [10., 150., 3.], STILL)]);
    assert!(c.acts.values().all(|a| matches!(a, Act::Fly { .. })), "{:?}", c.acts);
    c.run(20, &[("ward", [10., 150., 3.], STILL), ("bad", [40., 150., 3.], [-0.05, 0., 0.])]);
    assert!(c.whom().contains(&"bad"), "{:?}", c.acts);
}

#[test]
fn a_pack_shares_the_bots_out_and_moves_them_over() {
    let mut c = Crew::new(Rules::default(), &row(4), &ALL);
    let job = c.p.add(Pack::new(pack::Settings::new(&["one", "two"])));
    let seen = [("one", [0., 150., 60.], STILL), ("two", [30., 150., -60.], STILL)];
    c.run(10, &seen);
    assert_eq!(c.whom().iter().filter(|n| **n == "one").count(), 2, "{:?}", c.acts);
    let by = c.acts.iter().find(|(_, a)| matches!(a, Act::Meet { other, .. } if other == "one")).unwrap().0.clone();
    let t = c.t;
    c.p.hear(Up::Touch { bot: by, t, other: "one".into() }, t).unwrap();
    c.run(10, &seen);
    assert_eq!(c.whom(), ["two"; 4], "{:?}", c.acts);
    c.p.hear(Up::Touch { bot: "b3".into(), t: c.t, other: "two".into() }, c.t).unwrap();
    c.run(5, &seen);
    assert!(c.p.stage(job).unwrap().over());
}

#[test]
fn somebody_full_is_sent_before_another_goes_home() {
    let rules = Rules { swap: Some(Swap::new([0., 64., 0.], 2)), ..Rules::default() };
    let mut c = Crew::new(rules, &[[600., 150., 0.], [610., 150., 0.], [0., 64., 0.]], &ALL);
    c.bots[2].3 = false;
    c.p.add(Escort::new(escort::Settings { max: 2, ..escort::Settings::new("ward") }));
    let ward = [("ward", [605., 150., 3.], STILL)];
    // The two that are there first keep the job, and the third waits.
    c.run(10, &ward);
    let duty: Vec<String> = c.acts.keys().cloned().collect();
    assert_eq!(duty.len(), 2, "{:?}", c.acts);
    // Those two use one firework every 26 ticks, and the third stays full.
    let (mut sent, mut home) = (None, None);
    for _ in 0..1000 {
        for b in c.bots.iter_mut().filter(|b| duty.contains(&b.0)) { b.2 = b.2.saturating_sub(1); }
        c.run(26, &ward);
        if sent.is_none() && c.acts.len() == 3 { sent = Some(c.bots[2].2); let i = c.bots.iter().position(|b| !duty.contains(&b.0)).unwrap(); c.bots[i].1 = [605., 150., 0.]; }
        home = c.acts.iter().find(|(_, a)| matches!(a, Act::Refill { .. })).map(|(b, _)| b.clone());
        if home.is_some() { break; }
    }
    assert!(sent.is_some(), "nobody took over");
    let home = home.expect("nobody went home");
    assert!(duty.contains(&home));
    assert!(c.bots.iter().find(|b| b.0 == home).unwrap().2 > 20, "it left too late");
}

#[test]
fn nobody_is_swapped_out_unless_it_is_asked_for() {
    let mut c = Crew::new(Rules::default(), &row(3), &ALL);
    for b in &mut c.bots { b.2 = 5; }
    c.p.add(Escort::new(escort::Settings::new("ward")));
    c.run(200, &[("ward", [10., 150., 3.], STILL)]);
    assert!(c.acts.values().all(|a| !matches!(a, Act::Refill { .. })));
}

#[test]
fn a_pack_without_any_bots_waits() {
    let mut c = Crew::new(Rules::default(), &row(2), &ALL);
    let job = c.p.add(Pack::new(pack::Settings::new(&["one", "two"])));
    c.run(10, &[("one", [0., 150., 60.], STILL)]);
    for b in ["b0", "b1"] { c.p.hear(Up::Bye { bot: b.into(), t: c.t, why: String::new() }, c.t).unwrap(); }
    for t in c.t..c.t + 100 { c.p.tick(t); }
    assert!(!c.p.stage(job).unwrap().over());
}

#[test]
fn a_bot_that_fell_silent_is_nobody_to_find() {
    let mut c = Crew::new(Rules::default(), &row(3), &ALL);
    let set = search::Settings { target: None, friends: vec![], from: From::Area { x: 0., z: 0., half: 1000. }, min: 1, max: 3, floor: 64., roof: 300., limit: 5000 };
    let job = c.p.add(Search::new(set));
    c.run(10, &[]);
    c.bots.remove(1);
    c.run(100, &[("b1", [10., 150., 0.], STILL)]);
    assert!(!c.p.stage(job).unwrap().over());
}

#[test]
fn whoever_defends_himself_against_the_player_is_no_attacker() {
    let mut c = Crew::new(Rules::default(), &row(2), &ALL);
    c.p.add(Escort::new(escort::Settings::new("ward")));
    let all = [("ward", [10., 150., 3.], STILL), ("x", [12., 150., 3.], STILL)];
    c.run(20, &all);
    let hurt = |c: &mut Crew, other: &str, by: &str| { let t = c.t; c.p.hear(Up::Hurt { bot: "b0".into(), t, other: other.into(), by: by.into() }, t).unwrap(); c.run(10, &all); };
    let any = |c: &Crew| c.acts.values().any(|a| matches!(a, Act::Guard { foes, .. } if !foes.is_empty()));
    hurt(&mut c, "x", "ward");
    hurt(&mut c, "ward", "x");
    assert!(!any(&c));
    c.run(300, &all);
    hurt(&mut c, "ward", "x");
    assert!(any(&c), "that was no answer any more");
}

#[test]
fn stays_beside_a_player_who_flies_low() {
    let mut c = Crew::new(Rules::default(), &row(3), &ALL);
    c.p.add(Escort::new(escort::Settings { floor: 150., ..escort::Settings::new("ward") }));
    c.run(20, &[("ward", [10., 148., 3.], STILL)]);
    for a in c.acts.values() { let Act::Guard { off, .. } = a else { panic!("{a:?}") }; assert!(off.iter().map(|x| x * x).sum::<f64>().sqrt() < 4., "{off:?}"); }
}

#[test]
fn a_bot_that_does_not_know_how_is_never_sent_for_supplies() {
    let rules = Rules { swap: Some(Swap::new([0., 64., 0.], 2)), ..Rules::default() };
    let mut c = Crew::new(rules, &row(2), &["fly", "meet", "land"]);
    c.p.add(Escort::new(escort::Settings::new("ward")));
    for r in (3..60).rev() { for b in &mut c.bots { b.2 = r; } c.run(26, &[("ward", [10., 150., 3.], STILL)]); assert!(c.acts.values().all(|a| a.name() != "refill"), "{:?}", c.acts); }
}

/// Three bots waited while the player set out, and then flew thousands of blocks past the place where he went round and round.
#[test]
fn one_goes_after_a_player_the_way_they_went() {
    let mut c = Crew::new(Rules::default(), &row(3), &ALL);
    c.p.add(Escort::new(escort::Settings::new("ward")));
    c.run(180, &[("ward", [0., 150., 0.], [1.6, 0., 0.3])]);
    c.run(200, &[]);
    let ways: Vec<Vec3> = c.acts.values().map(|a| match a { Act::Sweep { vel, .. } | Act::Fly { vel, .. } => *vel, a => panic!("{a:?}") }).collect();
    let there = |v: &Vec3| (v[0] * 1.6 + v[2] * 0.3) / (v[0].hypot(v[2]) * 1.6f64.hypot(0.3));
    assert_eq!(ways.iter().filter(|v| there(v) > 0.99).count(), 1, "{ways:?}");
}
