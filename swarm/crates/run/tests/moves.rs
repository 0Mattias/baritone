//! The longer jobs from end to end without a game: every player is a few lines a tick in and an order out. Nothing
//! is in their way and nothing comes late, because how well a job goes is what `swarm-moves` measures. This looks at whether
//! all of it fits together.
use swarm_link::{Act, Down, Order, Saw, State, Up, VERSION, Vec3};
use swarm_pilot::{Fix, air::{boost, glide}, geo::*, guard, soar::{Me, Soar}, steer};
use swarm_run::go::{Go, Move, Setup};

struct Body { name: String, p: Vec3, v: Vec3, hp: f32, rockets: u32, wing: u32, gliding: bool, busy: i64, wait: i64, order: Option<Order>, knows: bool }

struct World { go: Go, all: Vec<Body>, t: i64, view: f64, acts: std::collections::BTreeSet<&'static str>, supplies: Option<Vec3> }

impl World {
    fn new(set: Setup, all: &[(&str, Vec3)], knows: bool) -> World {
        let supplies = set.supplies;
        let mut w = World { go: Go::new(set), all: all.iter().map(|(n, p)| Body { name: n.to_string(), p: *p, v: [1., 0., 0.], hp: 20., rockets: 256, wing: 432, gliding: true, busy: 0, wait: 0, order: None, knows }).collect(), t: 0, view: 160., acts: Default::default(), supplies };
        for b in &w.all {
            let can = if knows { vec!["fly", "meet", "land", "soar", "sweep", "guard", "hurt", "refill"] } else { vec!["fly", "meet", "land"] };
            w.go.hear(&Up::Hello { v: VERSION, bot: b.name.clone(), name: String::new(), can: can.into_iter().map(String::from).collect() }.line()).unwrap();
        }
        w
    }
    fn at(&self, n: &str) -> usize { self.all.iter().position(|b| b.name == n).unwrap() }

    fn tick(&mut self) {
        self.t += 1;
        let t = self.t;
        if t % 2 == 0 { for i in 0..self.all.len() {
            let b = &self.all[i];
            for o in self.all.iter().filter(|o| o.name != b.name) { let d = sub(o.p, b.p); if d[0].hypot(d[2]) < self.view { self.go.hear(&Up::Saw(Saw { bot: b.name.clone(), t, other: o.name.clone(), p: o.p, gliding: o.gliding }).line()).unwrap(); } }
            self.go.hear(&Up::State(State { bot: b.name.clone(), t, p: b.p, v: b.v, look: None, hp: b.hp, gliding: b.gliding, rockets: b.rockets, wing: b.wing, order: b.order.as_ref().map_or(0, |o| o.n), trip: None }).line()).unwrap();
        } }
        for (to, l) in self.go.lines() { if let Down::Order(o) = Down::read(&l).unwrap() { let i = self.at(&to); self.acts.insert(o.act.name()); assert!(self.all[i].knows || ["fly", "meet", "land"].contains(&o.act.name()), "{o:?}"); self.all[i].order = Some(o); } }
        let was: Vec<(String, Fix)> = self.all.iter().map(|b| (b.name.clone(), Fix { at: b.p, vel: b.v, t })).collect();
        let see = |n: &str| was.iter().find(|w| w.0 == n).map(|w| w.1);
        let mut hits = vec![];
        for (i, b) in self.all.iter_mut().enumerate() {
            let Some(act) = b.order.as_ref().filter(|o| t <= o.until).map(|o| o.act.clone()) else { b.v = [0.; 3]; continue };
            let me = Me { at: b.p, vel: b.v, burning: false, ground: 100., room: 200. };
            let mut coast = false;
            let look = match &act {
                Act::Guard { other, foes, .. } => guard::steer(&me, &act, see(other), &foes.iter().map(|f| see(f)).collect::<Vec<_>>(), t, &Soar::default()).map(|s| { coast = s.coast; s.look }),
                Act::Refill { at, rockets, wing, .. } => {
                    if len(sub(*at, b.p)) < 20. { b.gliding = false; b.v = [0.; 3]; b.busy += 1; if b.busy > 60 { (b.rockets, b.wing) = (*rockets, *wing); } None } else { Some(unit(sub(*at, b.p))) }
                }
                Act::Meet { other, .. } => steer(b.p, &act, see(other), t),
                a => steer(b.p, a, None, t),
            };
            if let Some(l) = look { b.gliding = true; b.busy = 0; b.v = glide(b.v, l); if !coast { b.v = boost(b.v, l, 1.); } b.p = add(b.p, b.v); if t % 26 == 0 { b.rockets = b.rockets.saturating_sub(1); } }
            b.wait -= 1;
            let may: Vec<&String> = match &act { Act::Meet { other, .. } => vec![other], Act::Guard { foes, .. } => foes.iter().collect(), _ => vec![] };
            if let Some(o) = may.into_iter().find(|o| see(o).is_some_and(|f| len(sub(f.at, b.p)) < 3.)) && b.wait <= 0 { b.wait = 13; hits.push((i, o.clone())); }
        }
        for (i, o) in hits {
            let by = self.all[i].name.clone();
            let k = self.at(&o);
            self.all[k].hp -= 1.;
            self.go.hear(&Up::Touch { bot: by.clone(), t, other: o.clone() }.line()).unwrap();
            for b in self.all.iter().filter(|b| b.name != by && b.knows) { self.go.hear(&Up::Hurt { bot: b.name.clone(), t, other: o.clone(), by: by.clone() }.line()).unwrap(); }
        }
    }
    fn run(&mut self, ticks: i64) { for _ in 0..ticks { self.tick(); if self.go.finished() { return; } } }
}

fn ring(x: f64, z: f64, r: f64) -> Vec<Vec3> { vec![[x + r, 150., z], [x, 150., z + r], [x - r, 150., z], [x, 150., z - r]] }
const BOTS: [(&str, Vec3); 4] = [("bot0", [0., 150., 0.]), ("bot1", [5., 150., 0.]), ("bot2", [10., 150., 0.]), ("bot3", [15., 150., 0.])];

#[test]
fn finds_somebody_in_a_square() {
    for knows in [true, false] {
        let mut set = Setup { area: Some((0., 0., 1000.)), runners: vec!["runner".into()], bots: 4, ..Setup::new(Move::Search) };
        set.rounds.insert("runner".into(), ring(600., -500., 100.));
        let mut w = World::new(set, &[&BOTS[..], &[("runner", [700., 150., -500.])]].concat(), knows);
        w.run(6000);
        assert!(w.go.result.seen.is_some(), "{:?}", w.go.say());
        assert_eq!(w.go.result.why, "found runner");
        assert_eq!(w.acts.contains("sweep"), knows);
    }
}

#[test]
fn catches_two_and_hits_nobody_else() {
    let mut set = Setup { runners: vec!["one".into(), "two".into()], bots: 4, ..Setup::new(Move::Pack) };
    set.rounds.insert("one".into(), ring(100., 0., 120.));
    set.rounds.insert("two".into(), ring(-100., 0., 120.));
    set.rounds.insert("passer".into(), ring(0., 0., 60.));
    let mut w = World::new(set, &[&BOTS[..], &[("one", [100., 150., 50.]), ("two", [-100., 150., 50.]), ("passer", [0., 150., 60.])]].concat(), true);
    w.run(6000);
    assert_eq!(w.go.result.hit.len(), 2, "{:?}", w.go.say());
    assert_eq!(w.go.result.wrong, 0);
}

#[test]
fn stays_with_a_player_and_hits_only_whoever_attacks() {
    let mut set = Setup { player: "friend".into(), bots: 4, attack: vec!["bad".into()], after: 600, limit: 2400, ..Setup::new(Move::Escort) };
    set.rounds.insert("friend".into(), vec![[0., 150., 0.], [3000., 150., 0.], [0., 150., 0.]]);
    set.rounds.insert("passer".into(), vec![[0., 152., 3.], [3000., 152., 3.], [0., 152., 3.]]);
    let mut w = World::new(set, &[&BOTS[..], &[("friend", [0., 150., 5.]), ("bad", [0., 160., 150.]), ("passer", [0., 152., 8.])]].concat(), true);
    w.run(4000);
    assert!(w.acts.contains("guard"));
    let bad = w.at("bad");
    assert!(w.all[bad].hp < 20., "nobody hit it: {:?}", w.go.say());
    assert_eq!(w.all[w.at("passer")].hp, 20.);
    assert_eq!(w.go.result.wrong, 0);
    assert!(w.go.result.there * 10 > w.go.result.all * 8, "{:?}", w.go.say());
}

#[test]
fn somebody_full_comes_before_the_others_run_dry() {
    let mut set = Setup { player: "friend".into(), bots: 3, duty: 2, supplies: Some([0., 100., 0.]), rockets: 120, limit: 20_000, ..Setup::new(Move::Escort) };
    set.rounds.insert("friend".into(), ring(400., 0., 100.));
    let mut w = World::new(set, &[&BOTS[..3], &[("friend", [400., 150., 90.])]].concat(), true);
    for b in &mut w.all { b.rockets = 120; }
    let friend = w.at("friend");
    for _ in 0..16_000 { w.all[friend].rockets = 500; w.tick(); assert!(w.all.iter().all(|b| b.rockets > 0), "{:?}", w.go.say()); }
    assert!(w.supplies.is_some() && w.go.result.refilled >= 3, "{:?}", w.go.say());
    assert!(w.go.result.there * 100 >= w.go.result.all * 95, "{:?}", w.go.say());
}

#[test]
fn says_what_is_missing() {
    assert!(Setup::new(Move::Search).problem().is_some());
    assert!(Setup { player: "a".into(), supplies: Some([0.; 3]), bots: 2, duty: 2, ..Setup::new(Move::Escort) }.problem().is_some());
    assert!(Setup { player: "a".into(), supplies: Some([0.; 3]), rockets: 20, ..Setup::new(Move::Escort) }.problem().is_some());
    assert!(Setup { player: "a".into(), supplies: Some([0.; 3]), wing: 500, ..Setup::new(Move::Escort) }.problem().is_some());
    assert!(Setup { player: "a".into(), ..Setup::new(Move::Escort) }.problem().is_none());
}

#[test]
fn everybody_may_leave_and_come_back() {
    let mut set = Setup { runners: vec!["one".into()], bots: 2, limit: 100_000, ..Setup::new(Move::Pack) };
    set.rounds.insert("one".into(), ring(3000., 0., 120.));
    let mut w = World::new(set, &[&BOTS[..2], &[("one", [3000., 150., 100.])]].concat(), true);
    w.run(200);
    for b in ["bot0", "bot1"] { w.go.gone(b); }
    let mut alone = w.all.split_off(2);
    let bots = std::mem::replace(&mut w.all, std::mem::take(&mut alone));
    w.run(200);
    for b in bots { w.go.hear(&Up::Hello { v: VERSION, bot: b.name.clone(), name: String::new(), can: vec!["fly".into(), "meet".into(), "land".into()] }.line()).unwrap(); w.all.push(b); }
    w.acts.clear();
    w.run(200);
    assert!(!w.go.finished() && !w.acts.is_empty());
}

#[test]
fn a_runner_goes_to_its_first_place_before_the_search_begins() {
    let mut set = Setup { area: Some((0., 0., 1000.)), runners: vec!["runner".into()], bots: 4, ..Setup::new(Move::Search) };
    set.rounds.insert("runner".into(), ring(700., 500., 60.));
    let mut w = World::new(set, &[&BOTS[..], &[("runner", [20., 150., 0.])]].concat(), true);
    w.run(8000);
    assert!(w.go.result.seen.is_some_and(|t| t > 3.), "{:?}", w.go.say());
}

/// A game that crashed in the air comes back gliding, and its player has no order any more. The others do the job.
#[test]
fn whoever_comes_back_gliding_and_is_not_needed_is_brought_down() {
    let mut set = Setup { player: "friend".into(), bots: 3, duty: 2, supplies: Some([0., 100., 0.]), rockets: 256, limit: 20_000, ..Setup::new(Move::Escort) };
    set.rounds.insert("friend".into(), ring(400., 0., 100.));
    let mut w = World::new(set, &[&BOTS[..3], &[("friend", [400., 150., 90.])]].concat(), true);
    w.run(400);
    let left = (0..3).find(|i| w.all[*i].order.as_ref().is_none_or(|o| o.until < w.t)).expect("one of three isn't needed");
    let name = w.all[left].name.clone();
    w.go.gone(&name);
    let can = ["fly", "meet", "land", "soar", "sweep", "guard", "hurt", "refill"].map(String::from).to_vec();
    w.go.hear(&Up::Hello { v: VERSION, bot: name, name: String::new(), can }.line()).unwrap();
    (w.all[left].order, w.all[left].gliding) = (None, true);
    // Its first order can't be to land, because a bot without an order ignores that.
    let mut told: Vec<&str> = vec![];
    for _ in 0..60 { w.tick(); w.all[left].gliding = true; if let Some(o) = &w.all[left].order { let n = o.act.name(); if told.last() != Some(&n) { told.push(n); } } }
    assert_eq!(told, ["fly", "land"]);
}

/// A bot sent home for a worn elytra at 60 seconds would leave a gap. So somebody comes before that.
#[test]
fn somebody_full_comes_before_an_elytra_wears_out() {
    let mut set = Setup { player: "friend".into(), bots: 3, duty: 2, supplies: Some([0., 100., 0.]), rockets: 2000, wing: 250, limit: 20_000, ..Setup::new(Move::Escort) };
    set.rounds.insert("friend".into(), ring(200., 0., 60.));
    let mut w = World::new(set, &[&BOTS[..3], &[("friend", [200., 150., 50.])]].concat(), true);
    for b in &mut w.all { (b.rockets, b.wing) = (2000, 250); }
    for _ in 0..16_000 {
        w.tick();
        let t = w.t;
        for b in w.all.iter_mut().filter(|b| b.name != "friend" && b.gliding && t % 20 == 0) { b.wing = b.wing.saturating_sub(1); }
    }
    assert!(w.go.news.iter().all(|n| !n.contains("worn out")), "{:?}", w.go.news);
    assert!(w.go.result.refilled >= 3 && w.go.result.there * 100 >= w.go.result.all * 95, "{:?}", w.go.say());
}

/// Those that `swarm-go` flies come down in time too, and go on with new gear.
#[test]
fn a_flown_player_comes_down_before_its_elytra_is_gone() {
    let mut set = Setup { player: "friend".into(), bots: 2, limit: 20_000, ..Setup::new(Move::Escort) };
    set.rounds.insert("friend".into(), ring(100., 0., 60.));
    let mut w = World::new(set, &[&BOTS[..2], &[("friend", [100., 150., 50.])]].concat(), true);
    let friend = w.at("friend");
    w.run(400);
    w.all[friend].wing = 50;
    w.run(100);
    assert_eq!(w.all[friend].order.as_ref().unwrap().act, Act::Land);
    (w.all[friend].wing, w.all[friend].gliding) = (400, false);
    w.run(20);
    assert_eq!(w.all[friend].order.as_ref().unwrap().act.name(), "fly");
    // After a crash it glides on without an order, and a bot without one ignores the word to land.
    w.go.gone("friend");
    w.go.hear(&Up::Hello { v: VERSION, bot: "friend".into(), name: String::new(), can: vec!["fly".into(), "meet".into(), "land".into()] }.line()).unwrap();
    (w.all[friend].hp, w.all[friend].order) = (4., None);
    let mut told: Vec<&str> = vec![];
    for _ in 0..60 { w.tick(); w.all[friend].gliding = true; if let Some(o) = &w.all[friend].order { let n = o.act.name(); if told.last() != Some(&n) { told.push(n); } } }
    assert_eq!(told, ["fly", "land"]);
}
