//! The planner from outside: lines in, orders out.
use std::collections::BTreeMap;
use swarm_link::{Act, Down, Order, Saw, State, Up, VERSION, Vec3};
use swarm_pilot::{CRUISE, geo::*, steer};
use swarm_planner::clock::Clocks;
use swarm_planner::intercept::{Intercept, Settings};
use swarm_planner::{Bot, Job, Note, Plan, Planner, Rules, Stage, Track, View};

fn hello(p: &mut Planner, bot: &str, now: i64) { p.hear(Up::Hello { v: VERSION, bot: bot.into(), name: String::new(), can: vec![] }, now).unwrap(); }
fn state(bot: &str, t: i64, at: Vec3) -> State { State { bot: bot.into(), t, p: at, hp: 20., gliding: true, rockets: 64, wing: 400, ..Default::default() } }
fn here(p: &mut Planner, bot: &str, t: i64, at: Vec3) { p.hear(Up::State(state(bot, t, at)), t).unwrap(); }
fn orders(out: &[Down]) -> BTreeMap<String, Order> { out.iter().filter_map(|d| match d { Down::Order(o) => Some((o.bot.clone(), o.clone())), _ => None }).collect() }

/// A job that has nothing to do with flyers: each bot gets its own spot. Farming would start like this.
struct Spots { most: usize, seen: Vec<usize>, end: bool }
impl Job for Spots {
    fn size(&self) -> (usize, usize) { (1, self.most) }
    fn fits(&self, bot: &Bot, _: &BTreeMap<String, Track>, _: i64) -> Option<f64> { Some(bot.fix()?.at[0].abs()) }
    fn plan(&mut self, v: &View) -> Plan {
        self.seen.push(v.crew.len());
        let acts = v.crew.iter().enumerate().map(|(i, b)| (b.id.clone(), Act::Fly { at: [i as f64 * 16., 70., 0.], vel: [0.; 3], from: v.now })).collect();
        Plan { stage: if self.end { Stage::Done("finished".into()) } else { Stage::Going("at it".into()) }, acts, net: vec![] }
    }
}
fn spots(most: usize) -> Spots { Spots { most, seen: vec![], end: false } }

#[test]
fn another_kind_of_job_needs_no_change_to_the_planner() {
    let mut p = Planner::new(Rules::default());
    let first = p.add(spots(2));
    let second = p.add(spots(5));
    for (i, b) in ["a", "b", "c"].iter().enumerate() { hello(&mut p, b, 0); here(&mut p, b, 0, [100. * i as f64, 70., 0.]); }
    let o = orders(&p.tick(0).0);
    // The nearest two to the job that was added first, the third to the other.
    assert_eq!(o.values().map(|o| o.job.as_str()).collect::<Vec<_>>(), [first.to_string(), first.to_string(), second.to_string()]);
    p.stop(first, "enough");
    here(&mut p, "a", 1, [0.; 3]);
    let o = orders(&p.tick(1).0);
    assert!(o.values().all(|o| o.job == second.to_string() && matches!(o.act, Act::Fly { .. })), "the second job takes over the free bots: {o:?}");
}

#[test]
fn a_finished_job_sends_its_bots_down_once() {
    let mut p = Planner::new(Rules::default());
    let id = p.add(Spots { end: true, ..spots(1) });
    hello(&mut p, "a", 0);
    here(&mut p, "a", 0, [0.; 3]);
    assert!(matches!(orders(&p.tick(0).0)["a"].act, Act::Land));
    assert_eq!(p.stage(id), Some(&Stage::Done("finished".into())));
    for t in 1..15 { here(&mut p, "a", t, [0.; 3]); assert!(orders(&p.tick(t).0).is_empty()); }
}

#[test]
fn orders_count_up_and_run_out() {
    let mut p = Planner::new(Rules::default());
    p.add(spots(1));
    hello(&mut p, "a", 100);
    let mut last = 0;
    let mut when = vec![];
    for t in 100..130 {
        here(&mut p, "a", t, [0.; 3]);
        for o in orders(&p.tick(t).0).values() { assert!(o.n > last); last = o.n; assert_eq!((o.t, o.until), (t, t + 40)); when.push(t); }
    }
    assert_eq!(when, [100, 105, 110, 115, 120, 125]);
}

#[test]
fn a_silent_bot_is_lost_and_may_come_back() {
    let mut p = Planner::new(Rules::default());
    p.add(spots(2));
    for b in ["a", "b"] { hello(&mut p, b, 0); here(&mut p, b, 0, [0.; 3]); }
    let mut lost = vec![];
    for t in 1..40 { here(&mut p, "a", t, [0.; 3]); for n in p.tick(t).1 { if let Note::Lost { bot, why } = n { lost.push((t, bot, why)); } } }
    assert_eq!(lost, [(21, "b".to_string(), "silent".to_string())]);
    // Its game stood still for a moment. It doesn't know that it was missed, so it won't say hello again.
    here(&mut p, "b", 41, [0.; 3]);
    here(&mut p, "a", 41, [0.; 3]);
    assert_eq!(orders(&p.tick(41).0).len(), 2);
    // One that left has to.
    p.hear(Up::Bye { bot: "b".into(), t: 42, why: String::new() }, 42).unwrap();
    assert!(p.hear(Up::State(state("b", 43, [0.; 3])), 43).is_err());
    hello(&mut p, "b", 44);
    here(&mut p, "b", 44, [0.; 3]);
    here(&mut p, "a", 44, [0.; 3]);
    assert_eq!(orders(&p.tick(44).0).len(), 2);
}

#[test]
fn a_bot_that_is_hurt_or_out_of_rockets_goes_down_and_stays_down() {
    for change in [|s: &mut State| s.hp = 3., |s: &mut State| s.rockets = 1, |s: &mut State| s.wing = 5] {
        let mut p = Planner::new(Rules::default());
        p.add(spots(1));
        hello(&mut p, "a", 0);
        here(&mut p, "a", 0, [0.; 3]);
        assert!(matches!(orders(&p.tick(0).0)["a"].act, Act::Fly { .. }));
        let mut s = state("a", 5, [0.; 3]);
        change(&mut s);
        p.hear(Up::State(s), 5).unwrap();
        assert!(matches!(orders(&p.tick(5).0)["a"].act, Act::Land));
        here(&mut p, "a", 10, [0.; 3]);
        assert!(orders(&p.tick(10).0).is_empty(), "healthy again, but it stays out until it says hello");
    }
}

#[test]
fn a_refused_order_takes_the_bot_out_but_an_old_refusal_does_not() {
    let mut p = Planner::new(Rules::default());
    p.add(spots(1));
    hello(&mut p, "a", 0);
    here(&mut p, "a", 0, [0.; 3]);
    let old = orders(&p.tick(0).0)["a"].n;
    here(&mut p, "a", 5, [0.; 3]);
    let new = orders(&p.tick(5).0)["a"].n;
    p.hear(Up::Cannot { bot: "a".into(), t: 6, n: old, why: String::new() }, 6).unwrap();
    assert!(p.bots.contains_key("a"));
    p.hear(Up::Cannot { bot: "a".into(), t: 6, n: new, why: "no elytra on".into() }, 6).unwrap();
    here(&mut p, "a", 10, [0.; 3]);
    assert!(p.bots["a"].spent && orders(&p.tick(10).0).is_empty());
    // It may have got an elytra since.
    p.rest();
    here(&mut p, "a", 15, [0.; 3]);
    let again = orders(&p.tick(15).0)["a"].n;
    assert!(again > new);
    // A game that doesn't know an order won't learn it.
    p.hear(Up::Cannot { bot: "a".into(), t: 16, n: again, why: "don't know how".into() }, 16).unwrap();
    assert!(!p.bots.contains_key("a"));
}

#[test]
fn after_a_restart_the_same_bots_go_on_with_higher_numbers() {
    let mut p = Planner::new(Rules::default());
    p.add(spots(1));
    hello(&mut p, "a", 5000);
    here(&mut p, "a", 5000, [0.; 3]);
    let before = orders(&p.tick(5000).0)["a"].n;
    p.restart(40);
    p.add(spots(1));
    here(&mut p, "a", 41, [0.; 3]);
    assert!(orders(&p.tick(41).0)["a"].n > before);
}

#[test]
fn bad_messages_are_refused_and_change_nothing() {
    let mut p = Planner::new(Rules::default());
    assert!(p.hear(Up::Hello { v: VERSION + 1, bot: "a".into(), name: String::new(), can: vec![] }, 0).is_err());
    assert!(p.hear(Up::State(state("a", 0, [0.; 3])), 0).is_err());
    hello(&mut p, "a", 0);
    assert!(p.hear(Up::State(state("a", 500, [0.; 3])), 0).is_err(), "a clock far ahead");
    assert!(p.hear(Up::Saw(Saw { bot: "nobody".into(), t: 0, other: "r".into(), p: [0.; 3], gliding: true }), 0).is_err());
    assert!(p.bots["a"].state.is_none() && p.others.is_empty());
    assert!(p.hear(Up::Unknown, 0).is_ok());
}

/// Flies bots by the reference pilot, without wind, drag or walls.
struct Air { p: Planner, id: u32, bots: BTreeMap<String, Vec3>, have: BTreeMap<String, Order>, runner: Vec3, vel: Vec3, t: i64, stages: Vec<String> }
impl Air {
    fn new(set: Settings, at: &[Vec3], runner: Vec3) -> Air {
        let mut p = Planner::new(Rules::default());
        let id = p.add(Intercept::new(set));
        let bots: BTreeMap<String, Vec3> = at.iter().enumerate().map(|(i, a)| (format!("b{i}"), *a)).collect();
        for b in bots.keys() { hello(&mut p, b, 0); }
        Air { p, id, bots, have: BTreeMap::new(), runner, vel: [CRUISE, 0., 0.], t: 0, stages: vec![] }
    }
    fn step(&mut self) {
        for (b, at) in &self.bots {
            here(&mut self.p, b, self.t, *at);
            self.p.hear(Up::Saw(Saw { bot: b.clone(), t: self.t, other: "runner".into(), p: self.runner, gliding: true }), self.t).unwrap();
        }
        let (out, notes) = self.p.tick(self.t);
        for n in notes { if let Note::Stage { stage, .. } = n { self.stages.push(stage.text().into()); } }
        self.have.extend(orders(&out));
        for (b, at) in &mut self.bots { if let Some(l) = self.have.get(b).and_then(|o| steer(*at, &o.act, None, self.t)) { *at = add(*at, mul(l, CRUISE)); } }
        self.runner = add(self.runner, self.vel);
        self.t += 1;
    }
    fn nearest(&self) -> f64 { self.bots.values().map(|b| len(sub(*b, self.runner))).fold(1e9, f64::min) }
}
fn layer() -> Settings { Settings { floor: 32., roof: 120., ..Settings::new("runner") } }

#[test]
fn the_net_goes_up_out_of_sight_and_only_then_closes() {
    for (side, n) in [(0., 3), (0., 4), (150., 3), (-150., 5), (250., 4)] {
        let camp: Vec<Vec3> = (0..n).map(|i| [700. + 12. * i as f64, 76., side]).collect();
        let mut a = Air::new(layer(), &camp, [0., 76., 0.]);
        while !a.stages.iter().any(|s| s == "closing in") {
            a.step();
            assert!(a.nearest() > 128., "seen from {:.0} at tick {}, camp {side}, {n} bots", a.nearest(), a.t);
            assert!(a.t < 900, "never closed: camp {side}, {n} bots");
        }
        // Somebody on every side: no way out leads away from all of them.
        for k in 0..36 { let u = [(k as f64 / 5.73).cos(), 0., (k as f64 / 5.73).sin()]; assert!(a.bots.values().any(|b| dot(unit(sub(*b, a.runner)), u) > 0.05)); }
    }
}

#[test]
fn everybody_goes_for_the_same_player_and_a_touch_ends_it() {
    let mut a = Air::new(layer(), &[[80., 76., 0.], [-40., 76., 70.], [-40., 76., -70.]], [0., 76., 0.]);
    for _ in 0..12 { a.step(); }
    assert!(a.have.values().all(|o| matches!(&o.act, Act::Meet { other, .. } if other == "runner")), "{:?}", a.have);
    a.p.hear(Up::Touch { bot: "b0".into(), t: a.t, other: "somebody else".into() }, a.t).unwrap();
    a.step();
    assert!(!a.p.stage(a.id).unwrap().over(), "a touch of another player is not the job");
    a.p.hear(Up::Touch { bot: "b0".into(), t: a.t, other: "runner".into() }, a.t).unwrap();
    a.step();
    assert_eq!(a.p.stage(a.id), Some(&Stage::Done("runner touched".into())));
    assert!(a.have.values().all(|o| o.act == Act::Land));
}

#[test]
fn bots_that_soar_go_at_once_and_go_on_when_nobody_sees_it() {
    for soar in [false, true] {
        let mut p = Planner::new(Rules::default());
        let job = p.add(Intercept::new(layer()));
        let can: Vec<String> = ["fly", "meet", "glide", "land", "soar"][..if soar { 5 } else { 4 }].iter().map(|s| s.to_string()).collect();
        let bots = ["a", "b", "c"];
        for b in bots { p.hear(Up::Hello { v: VERSION, bot: b.into(), name: String::new(), can: can.clone() }, 0).unwrap(); }
        let (mut met, mut down) = (vec![], 0f64);
        for t in 0..1300 {
            for (i, b) in bots.iter().enumerate() { here(&mut p, b, t, [CRUISE * t as f64, 80., 20. * i as f64]); }
            // Seen for ten seconds, then not for a long while, and then again.
            if t < 200 || t > 1200 { p.hear(Up::Saw(Saw { bot: "a".into(), t, other: "runner".into(), p: [200. + 1.5 * t as f64, 400. - 0.7 * t as f64, 0.], gliding: true }), t).unwrap(); }
            for o in orders(&p.tick(t).0).values() { if let Act::Meet { at, vel, from, .. } = o.act { met.push(t); down = down.max(400. - 0.7 * 200. - (at[1] + vel[1] * (t - from) as f64) - if t > 1200 { 1e3 } else { 0. }); } }
        }
        let within = |a: i64, b: i64| met.iter().any(|t| (a..b).contains(t));
        assert_eq!([within(0, 20), within(300, 990), within(1010, 1200), within(1200, 1300)], if soar { [true, true, false, true] } else { [false; 4] }, "{soar}");
        assert!(down < 40., "nobody knows whether it still goes down, and it was followed down by {down}");
        assert_eq!(p.stage(job).unwrap().over(), !soar);
    }
}

#[test]
fn too_few_bots_wait_and_never_start() {
    let mut a = Air::new(layer(), &[[300., 76., 0.], [320., 76., 0.]], [0., 76., 0.]);
    a.vel = [0.; 3];
    for _ in 0..60 { a.step(); }
    assert_eq!(a.p.stage(a.id), Some(&Stage::Waiting("2 bots, needs 3".into())));
    assert!(a.nearest() > 200.);
}

#[test]
fn it_ends_when_a_bot_is_lost_or_the_flyer_is_too_fast() {
    let ring = [[80., 76., 0.], [-40., 76., 70.], [-40., 76., -70.]];
    let mut a = Air::new(layer(), &ring, [0., 76., 0.]);
    for _ in 0..15 { a.step(); }
    a.bots.remove("b1");
    for _ in 0..30 { a.step(); }
    assert_eq!(a.p.stage(a.id), Some(&Stage::Off("too few left: 2 bots, needs 3".into())));

    let mut a = Air::new(layer(), &ring, [0., 76., 0.]);
    a.vel = [1.2, 0., 2.8];
    for _ in 0..400 { a.step(); }
    assert_eq!(a.p.stage(a.id), Some(&Stage::Off("runner got out of the net".into())));
}

#[test]
fn bots_of_the_swarm_are_never_a_target() {
    let mut p = Planner::new(Rules::default());
    let id = p.add(Intercept::new(Settings { min: 1, ..Settings::new("b") }));
    for t in 0..30 {
        for b in ["a", "b"] { if t == 0 { hello(&mut p, b, 0); } here(&mut p, b, t, [0., 70., 0.]); }
        p.hear(Up::Saw(Saw { bot: "a".into(), t, other: "b".into(), p: [9., 70., t as f64], gliding: true }), t).unwrap();
        p.tick(t);
    }
    assert_eq!(p.stage(id), Some(&Stage::Waiting("nobody sees b".into())));
}

#[test]
fn a_player_that_joins_the_swarm_stops_being_a_target() {
    let mut p = Planner::new(Rules::default());
    hello(&mut p, "a", 0);
    p.hear(Up::Saw(Saw { bot: "a".into(), t: 0, other: "b".into(), p: [9., 70., 0.], gliding: true }), 0).unwrap();
    assert!(p.others.contains_key("b"));
    hello(&mut p, "b", 1);
    assert!(!p.others.contains_key("b"));
}

/// A server that can't keep up sets everybody back again and again, for as long as that lasts. Whoever joined or hung after a
/// few minutes of it was refused from then on, because the planner's time was so far from its own.
#[test]
fn whoever_comes_late_to_a_slow_server_gets_its_time() {
    for speed in [0.3, 0.6] {
        let mut clocks = Clocks::default();
        clocks.join("a");
        clocks.join("b");
        clocks.join("hangs");
        let (mut now, mut count, mut own) = (1000, 1000., [1000; 4]);
        for i in 0..6000 {
            // By then it nearly keeps up. What it sets a clock back by is too little to be noticed.
            let speed = if i < 4900 { speed } else { 0.8 };
            count += speed;
            for t in &mut own { *t += 1; }
            if (count as i64) / 20 > ((count - speed) as i64) / 20 { own = [count as i64; 4]; }
            if i == 5000 { clocks.join("late"); }
            for (n, bot) in ["a", "b", "hangs", "late"].iter().enumerate() {
                if (i + n) % 2 > 0 || *bot == "late" && i < 5000 || *bot == "hangs" && (1000..5000).contains(&i) { continue; }
                clocks.state(bot, own[n], now);
                let t = own[n] + clocks.back(bot);
                if i % 1000 > 100 || n < 2 { assert!((t - now).abs() <= 45, "{speed}: {bot} is at {t} and the planner at {now}, after {i} ticks"); }
                now = now.max(t);
            }
        }
        assert!(clocks.back("a") > 200, "{speed}: never far apart");
    }
}

/// From 220 blocks up coming down takes 40 seconds and more. With 20 left a bot fell the rest of the way.
#[test]
fn a_bot_comes_down_while_its_elytra_still_lasts() {
    let r = Rules::default();
    for y in [-60., 64., 120., 220., 319., 500.] {
        // A glide's way down as measured in the simulation: a second for 4.3 blocks, and up to 7 more to find a place.
        let takes = 7. + (y - 64.) / 4.3;
        let last = (0..432).rev().find(|w| r.tired(&State { wing: *w, ..state("a", 0, [0., y, 0.]) }).is_some()).unwrap();
        assert!(last as f64 > takes, "at {y} it is told with {last} left, and needs {takes:.0}");
    }
    // Down there it isn't sent up again with what only just got it down.
    assert!(r.tired(&State { wing: 40, ..state("a", 0, [0., 64., 0.]) }).is_some());
}

/// One of them hangs when the server stands still for five seconds, and its clock was a little off before. The others took
/// that little for all of it, and the planner did nothing until they had caught up.
#[test]
fn a_stall_costs_nobody_time_while_one_hangs() {
    let mut clocks = Clocks::default();
    for b in ["a", "b", "hangs"] { clocks.join(b); }
    let mut now = 1000;
    for t in 1000..1060 { for b in ["a", "b", "hangs"] { clocks.state(b, t, now); now = now.max(t); } }
    // Its game was set back by a packet that came late.
    clocks.state("hangs", 1045, now);
    assert_eq!(clocks.back("hangs"), 16);
    for t in 1060..1100 { for b in ["a", "b"] { clocks.state(b, t, now); now = now.max(t + clocks.back(b)); } }
    for t in 1000..1010 { for b in ["a", "b"] {
        clocks.state(b, t, now);
        let at = t + clocks.back(b);
        assert!((at - now).abs() < 4, "{b} is at {at} and the planner at {now}");
        now = now.max(at);
    } }
}
