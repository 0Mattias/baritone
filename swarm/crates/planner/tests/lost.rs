//! Where bots that climb and dive go when nobody sees the flyer any more.
use swarm_link::{Act, Down, Saw, State, Up, VERSION, Vec3};
use swarm_pilot::{CRUISE, geo::*};
use swarm_planner::{Planner, Rules, intercept::{Intercept, Settings}};

struct Scene { p: Planner, id: u32, t: i64 }
impl Scene {
    fn new(bots: usize) -> Scene {
        let mut p = Planner::new(Rules::default());
        let id = p.add(Intercept::new(Settings::new("runner")));
        for i in 0..bots { p.hear(Up::Hello { v: VERSION, bot: format!("b{i}"), name: String::new(), can: ["fly", "meet", "glide", "land", "soar"].map(String::from).into() }, 0).unwrap(); }
        Scene { p, id, t: 0 }
    }
    /// One tick with the bots at these places, and what the first of them sees. Answers where the bots are sent, if anywhere.
    fn tick(&mut self, bots: &[Vec3], sees: Option<(i64, Vec3)>) -> Option<Vec3> {
        let t = self.t;
        if let Some((at, p)) = sees { self.p.hear(Up::Saw(Saw { bot: "b0".into(), t: at, other: "runner".into(), p, gliding: true }), t).unwrap(); }
        for (i, p) in bots.iter().enumerate() { self.p.hear(Up::State(State { bot: format!("b{i}"), t, p: *p, hp: 20., gliding: true, rockets: 64, wing: 400, ..Default::default() }), t).unwrap(); }
        self.t += 1;
        self.p.tick(t).0.into_iter().find_map(|d| match d { Down::Order(o) => match o.act { Act::Meet { at, vel, from, .. } => Some(add(at, mul(vel, (t - from) as f64))), _ => None }, _ => None })
    }
}
fn row(x: f64) -> [Vec3; 3] { [0., 15., 30.].map(|z| [x, 100., z]) }

#[test]
fn a_runner_that_turned_round_out_of_sight_is_followed() {
    // It comes at them, is seen for a moment or for a while, and turns at the edge of sight.
    for seen in [3, 60] {
        let (mut s, mut x, mut last) = (Scene::new(3), 0., 0.);
        for t in 0..700i64 {
            let there = |t: i64| [320. + CRUISE * (seen - t).abs() as f64, 100., 0.];
            if t > seen { x += 2.1; }
            if t > seen + 40 && there(t)[0] - x < 320. { break; }
            if let Some(p) = s.tick(&row(x), (t <= seen).then(|| (t, there(t)))) { last = p[0] - there(t)[0]; if t > seen + 40 { assert!(last.abs() < 100., "{seen}, at {t}: {last}"); } }
        }
        assert!(last != 0.);
    }
}

#[test]
fn whoever_is_near_and_seldom_told_of_has_not_fled() {
    // It stands still, and is told of every 10 ticks.
    for first in 0..10 {
        let mut s = Scene::new(3);
        for t in 0..300i64 { if let Some(p) = s.tick(&row(-60.), (t % 10 == first && t > 2).then(|| (t - 3, [0., 100., 0.]))) { assert!(len(sub(p, [0., 100., 0.])) < 1.); } }
    }
}

#[test]
fn the_guess_stays_ahead_of_the_bots_and_one_far_away_changes_nothing() {
    for (sight, speed) in [(48., 1.68), (96., 1.68), (320., 1.68), (320., 2.)] {
        let (mut s, mut x) = (Scene::new(4), 0.);
        for t in 0..800i64 {
            let r = |t: i64| [sight - 30. + speed * t as f64, 100., 0.];
            x += if t < 100 { speed - 0.3 } else { 2.1 };
            if x > r(t)[0] - 25. { break; }
            let [a, b, c] = row(x);
            if let Some(p) = s.tick(&[a, b, c, [2500., 100., 0.]], (t <= 100).then(|| (t - 2, r(t - 2)))) { assert!(p[0] > x, "sight {sight}, {speed}: at {t} it is {:.0} behind", x - p[0]); }
        }
    }
}

#[test]
fn who_vanishes_from_close_by_is_soon_given_up() {
    let mut s = Scene::new(4);
    let round = [[-250., 100., 0.], [60., 100., 0.], [0., 100., 250.], [0., 100., -250.]];
    // Everybody was seen from far away before.
    for t in 0..20 { s.tick(&round, Some((t, [-570. + 1.5 * t as f64, 100., 0.]))); }
    let last = (20..900i64).filter(|t| s.tick(&round, (*t < 200).then(|| (*t, [0., 100., 0.]))).map(|p| assert!(*t < 60 || len(sub(p, [0., 100., 0.])) < 1.)).is_some()).last();
    assert!((500..560).contains(&last.unwrap()), "{last:?}");
    assert!(!s.p.stage(s.id).unwrap().over());
}

#[test]
fn a_jump_in_its_places_is_no_speed() {
    let mut s = Scene::new(3);
    for t in 0..500i64 { if let Some(p) = s.tick(&row(0.), (t <= 20).then(|| (t, [if t < 20 { 100. } else { 250. }, 100., 0.]))) { assert!(p[0] < 251. + 3.1 * (t - 20).max(0) as f64); } }
}

#[test]
fn what_a_bot_outside_the_crew_saw_is_not_the_crews_own_sight() {
    // The scout sees 96 blocks far. The crew is 350 away, and the runner flies on as it did, across.
    let mut s = Scene::new(3);
    s.p.hear(Up::Hello { v: VERSION, bot: "scout".into(), name: String::new(), can: vec!["fly".into()] }, 0).unwrap();
    let mut x = 0.;
    for t in 0..260i64 {
        let r = [350., 100., 1.5 * t as f64];
        if t <= 60 {
            s.p.hear(Up::State(State { bot: "scout".into(), t, p: [370., 100., r[2]], hp: 20., gliding: true, rockets: 64, wing: 400, ..Default::default() }), t).unwrap();
            s.p.hear(Up::Saw(Saw { bot: "scout".into(), t, other: "runner".into(), p: r, gliding: true }), t).unwrap();
        }
        if t > 60 { x += 1.; }
        if let Some(p) = s.tick(&row(x), None) { assert!(t < 10 || len(sub(p, r)) < 5., "at {t}: {:.0}", len(sub(p, r))); }
    }
}
