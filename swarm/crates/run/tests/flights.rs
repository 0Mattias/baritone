//! Whole flights without sockets or a game. Every player is a few lines a tick in, an order out, and the simulator's elytra
//! step, but less kind than the simulator: orders come a tick late, a hit counts from where the runner is by then, fireworks
//! leave gaps, and a bot that waits is slow.
use swarm_link::{Act, Down, Order, Saw, State, Up, VERSION, Vec3};
use swarm_pilot::{Fix, WATCH, geo::*, runner::{Eyes, Style}, soar::{self, Me, Soar}, steer};
use swarm_planner::intercept::How;
use swarm_run::{Setup, Show, Start};

/// How old, in ticks, a player's place is when another client shows it. One more on every second tick.
const AGE: usize = 2;

fn glide(m: Vec3, l: Vec3) -> Vec3 {
    let [mut x, mut y, mut z] = m;
    let (side, flat, lift) = (l[0].hypot(l[2]).max(1e-6), x.hypot(z), 1. - l[1] * l[1]);
    y += -0.08 + lift * 0.06;
    if y < 0. { let s = y * -0.1 * lift; y += s; x += l[0] * s / side; z += l[2] * s / side; }
    if l[1] > 0. { let s = flat * l[1] * 0.04; y += s * 3.2; x -= l[0] * s / side; z -= l[2] * s / side; }
    x += (l[0] / side * flat - x) * 0.1;
    z += (l[2] / side * flat - z) * 0.1;
    [x * 0.99, y * 0.98, z * 0.99]
}

struct Body { /** The last place where it saw the runner, by the runner's trail. */ saw: Option<(Fix, Fix)>, name: String, p: Vec3, v: Vec3, burning: i64, gap: i64, order: Option<Order>, trail: Vec<Vec3>, safe: i64, wait: i64 }
impl Body {
    fn new(name: String, x: f64) -> Body { Body { saw: None, name, p: [x, 100., 0.], v: [1., 0., 0.], burning: 0, gap: 0, order: None, trail: vec![], safe: 0, wait: 0 } }
    fn was(&self, ago: usize) -> Vec3 { self.trail[self.trail.len().saturating_sub(1 + ago)] }
}

/// `quiet`: who says nothing, and from when to when. `hurt`: the same for who has 3 points of health left.
/// `empty`: who has only `left` fireworks, and from when to when. With none it lands, and says so to every order.
/// `cave`: who gets shut in when a flight ends, until somebody brings it back.
/// `soar`: whether the bots climb and dive to somebody they are to meet.
/// `lenient`: a line that is refused doesn't fail the test.
/// `far`: how far the bots and the runner are shown each other over the ground, the bots first.
struct World { soar: bool, far: [f64; 2], server: Option<Server>, lenient: bool, empty: Option<(usize, i64, i64)>, left: u32, cave: Option<usize>, quiet: Option<(usize, i64, i64)>, hurt: Option<(usize, i64, i64)>, /** Whose elytra is nearly worn out. */ thin: Option<usize>, show: Show, all: Vec<Body>, mail: Vec<(i64, String, Order)>, floor: f64, roof: f64, dice: u64, t: i64, says: i64 }
/// Its count, which every game's clock is set to every 20 of its ticks, and how fast it goes. Now and then a packet comes late.
/// `behind` says how far each game's clock is behind the ticks that the game has really run.
struct Server { count: f64, speed: f64, late: i64, packets: Vec<(i64, usize, i64)>, behind: Vec<i64> }
impl World {
    /// The games count 20 ticks a second by themselves, whatever the server does.
    fn slow(&mut self, speed: f64, late: i64) { self.lenient = true; self.server = Some(Server { count: self.t as f64, speed, late, packets: vec![], behind: vec![0; self.all.len()] }); }
    fn wing(&self, i: usize) -> u32 { if self.thin == Some(i) { 45 } else { 400 } }
    fn behind(&self, i: usize) -> i64 { self.server.as_ref().map_or(0, |s| s.behind[i]) }
    fn clocks(&mut self) {
        let Some(mut s) = self.server.take() else { return };
        let (t, was) = (self.t, s.count as i64);
        s.count += s.speed / 20.;
        if s.count as i64 / 20 > was / 20 { for i in 0..self.all.len() {
            let at = t + if s.late > 0 && self.below(4) == 0 { self.below(s.late as u64) } else { 0 };
            let at = s.packets.iter().filter(|p| p.1 == i).map(|p| p.0).max().map_or(at, |b| b.max(at));
            s.packets.push((at, i, s.count as i64));
        } }
        for (_, i, count) in s.packets.extract_if(.., |p| p.0 <= t) { s.behind[i] = t - count; }
        self.server = Some(s);
    }

    fn new(set: Setup, seed: u64) -> World { let bots = set.bots; World::with(set, seed, bots) }
    fn with(set: Setup, seed: u64, bots: usize) -> World {
        let names = std::iter::once(set.runner.clone()).chain((0..bots).map(|i| format!("bot{i}")));
        let all: Vec<Body> = names.enumerate().map(|(i, name)| Body::new(name, i as f64 * 5.)).collect();
        let (floor, roof) = (set.floor, set.roof);
        let mut w = World { soar: false, far: [f64::INFINITY; 2], server: None, lenient: false, empty: None, left: 0, cave: None, quiet: None, hurt: None, thin: None, show: Show::new(set), all, mail: vec![], floor, roof, dice: seed * 2 + 1, t: 1000, says: AGE as i64 };
        for b in &w.all { w.show.hear(&hello(&b.name)).unwrap(); }
        w
    }
    /// The same with bots that climb and dive.
    fn soaring(set: Setup, seed: u64) -> World {
        let mut w = World::new(set, seed);
        w.soar = true;
        for b in &w.all[1..] { w.show.hear(&Up::Hello { v: VERSION, bot: b.name.clone(), name: String::new(), can: ["fly", "meet", "glide", "land", "soar"].map(String::from).into() }.line()).unwrap(); }
        w
    }
    fn below(&mut self, n: u64) -> i64 { self.dice ^= self.dice << 13; self.dice ^= self.dice >> 7; self.dice ^= self.dice << 17; ((self.dice.wrapping_mul(0x2545F4914F6CDD1D) >> 33) % n) as i64 }

    fn tick(&mut self) { self.tick_without(&[]); }
    /// These are not connected.
    fn tick_without(&mut self, away: &[&str]) {
        self.t += 1;
        let t = self.t;
        self.clocks();
        for b in &mut self.all { b.trail.push(b.p); }
        let now = |w: Option<(usize, i64, i64)>, i| w.is_some_and(|(who, from, to)| who == i && (from..to).contains(&t));
        let down = |i| self.left == 0 && now(self.empty, i);
        if t % 2 == 0 { for (i, b) in self.all.iter().enumerate().filter(|(i, b)| !now(self.quiet, *i) && !away.contains(&b.name.as_str())) {
            // What it saw comes first, as in Baritone.
            for o in self.all.iter().filter(|o| o.name != b.name && flat(sub(o.p, b.p)) <= self.far[(i == 0) as usize]) { let r = self.show.hear(&Up::Saw(Saw { bot: b.name.clone(), t: t - self.says - self.behind(i), other: o.name.clone(), p: o.was(AGE), gliding: true }).line()); assert!(self.lenient || r.is_ok(), "{r:?}"); }
            let r = self.show.hear(&Up::State(State { bot: b.name.clone(), t: t - self.behind(i), p: b.p, v: b.v, look: None, hp: if now(self.hurt, i) { 3. } else { 20. }, gliding: self.cave != Some(i) && !down(i), rockets: if now(self.empty, i) { self.left } else { 640 }, wing: self.wing(i), order: b.order.as_ref().map_or(0, |o| o.n), trip: None }).line());
            assert!(self.lenient || r.is_ok(), "{r:?}");
        } }
        for (to, l) in self.show.lines() { if let Down::Order(mut o) = Down::read(&l).unwrap() {
            // A bot keeps its own time, as in Baritone.
            let behind = self.behind(self.all.iter().position(|b| b.name == to).unwrap());
            if let Act::Fly { from, .. } | Act::Meet { from, .. } = &mut o.act { *from += behind; }
            self.mail.push((t + 1, to, o));
        } }
        while self.mail.first().is_some_and(|m| m.0 <= t) {
            let (_, to, o) = self.mail.remove(0);
            let i = self.all.iter().position(|b| b.name == to).unwrap();
            if self.left == 0 && now(self.empty, i) && o.act != Act::Land { self.show.hear(&Up::Cannot { bot: to, t, n: o.n, why: "no fireworks".into() }.line()).unwrap(); } else { self.all[i].order = Some(o); }
        }
        for i in 0..self.all.len() { if self.cave != Some(i) && !(self.left == 0 && now(self.empty, i)) { self.fly(i, t); } }
    }

    fn fly(&mut self, i: usize, t: i64) {
        let (age, p) = (AGE + t as usize % 2, self.all[i].p);
        let Some(o) = self.all[i].order.clone() else { return };
        let r = &self.all[0];
        if i > 0 && flat(sub(r.p, p)) <= self.far[0] {
            let f = |over: usize| Fix { at: r.was(age), vel: mul(sub(r.was(age), r.was(age + over)), 1. / over as f64), t: t - age as i64 };
            self.all[i].saw = Some((f(WATCH as usize), f(30)));
        }
        let r = &self.all[0];
        // A bot that climbs and dives forgets after a while whether somebody went up or down.
        let known = self.all[i].saw.filter(|_| matches!(o.act, Act::Meet { .. })).map(|(e, s)| if self.soar { (soar::lost(e, t), soar::lost(s, t)) } else { (e, s) });
        let eye = known.map(|k| k.0);
        // The runner has moved on this tick already.
        if eye.is_some_and(|e| len(sub(e.at, p)) < 3.3) && self.all[i].wait <= 0 && r.safe <= 0 && len(sub(r.p, p)) < 6.3 {
            self.show.hear(&Up::Touch { bot: self.all[i].name.clone(), t: t - self.behind(i), other: self.all[0].name.clone() }.line()).unwrap();
            (self.all[0].safe, self.all[i].wait) = (10, 13);
            for k in [0, 2] { self.all[0].v[k] /= 2.; }
        }
        let mut l = steer(p, &o.act, eye, t).unwrap_or([1., 0.1, 0.]);
        let mut coast = matches!(o.act, Act::Glide { .. });
        if self.soar && i > 0 && matches!(o.act, Act::Meet { .. }) {
            let me = Me { at: p, vel: self.all[i].v, burning: self.all[i].burning > 0, ground: p[1] - self.floor, room: if self.roof < 200. { self.roof - p[1] } else { 256. } };
            if let Some(s) = soar::steer(&me, &o.act, eye, known.map(|k| k.1), t, &Soar::default()) { (l, coast) = (s.look, s.coast); }
        }
        let open = self.soar && i > 0 && self.roof >= 200.; // there is only sky over a bot
        if p[1] > self.roof - 8. && !open { l[1] = l[1].min(if p[1] > self.roof - 2. { -0.2 } else { 0.05 }); }
        if p[1] < self.floor + 8. { l[1] = l[1].max(if p[1] < self.floor + 2. { 0.4 } else { 0.12 }); }
        let l = unit(l);
        let (burn, gap) = (40 + self.below(6) + self.below(7), 1 + self.below(4));
        let b = &mut self.all[i];
        (b.safe, b.wait) = (b.safe - 1, b.wait - 1);
        let waiting = matches!(&o.act, Act::Fly { vel, .. } if len(*vel) < 0.3) && b.v[0].hypot(b.v[2]) > 0.9;
        if b.burning <= 0 && !waiting && !coast { if b.gap > 0 { b.gap -= 1; } else { (b.burning, b.gap) = (burn, gap); } }
        b.v = glide(b.v, l);
        if b.burning > 0 { b.burning -= 1; for k in 0..3 { b.v[k] = b.v[k] * 0.5 + l[k] * 0.85; } }
        b.p = add(b.p, b.v);
    }

    fn all_flights(&mut self) { let end = self.t + 90_000; while !self.show.finished() { self.tick(); assert!(self.t < end, "never done: {:?}", self.show.news); } }
}

fn flat(v: Vec3) -> f64 { v[0].hypot(v[2]) }
fn hello(name: &str) -> String { Up::Hello { v: VERSION, bot: name.into(), name: String::new(), can: vec![] }.line() }
fn set(start: Start, flights: Vec<How>) -> Setup { Setup { runner: "Runner".into(), bots: 3, start, origin: [0., 108., 0.], heading: 30., floor: 64., roof: 152., react: 5, sight: 128., styles: vec![Style::Rule; flights.len()], eyes: Eyes::All, seed: 1, wide: 180., limit: 1200, home: None, flights } }
/// Touched out of 80.
fn touched(start: Start, how: How) -> usize {
    let hands: Vec<_> = (0..8).map(|k| std::thread::spawn(move || { let mut w = World::new(set(start, vec![how; 10]), 77 + k); w.all_flights(); w.show.flown.iter().filter(|f| f.0.touched.is_some()).count() })).collect();
    hands.into_iter().map(|h| h.join().unwrap()).sum()
}

#[test]
fn a_net_touches_the_runner_and_a_chase_does_not() {
    let (ring, camp, chase) = (touched(Start::Ring, How::Net), touched(Start::Camp, How::Net), touched(Start::Camp, How::Alone));
    println!("of 80: {ring} in place, {camp} from a camp, {chase} chasing");
    assert!(ring > 60 && camp > 60 && chase < 8, "{ring} {camp} {chase}");
}

/// Everybody sees everybody.
const ALL: [f64; 2] = [f64::INFINITY; 2];
/// Touched out of 80, and how often a bot came down, by bots that start behind it or far ahead, against runners that see far under open sky.
fn caught(start: Start, style: Style, soar: bool, far: [f64; 2], limit: i64) -> (usize, u32) {
    let hands: Vec<_> = (0..8).map(|k| std::thread::spawn(move || {
        let set = Setup { roof: 320., origin: [0., 110., 0.], sight: 320., styles: vec![style; 10], eyes: Eyes::Screen, limit, seed: 1 + k * 10, ..set(start, vec![How::Net; 10]) };
        let mut w = if soar { World::soaring(set, 77 + k) } else { World::new(set, 77 + k) };
        w.far = far;
        w.all_flights();
        (w.show.flown.iter().filter(|f| f.0.touched.is_some()).count(), w.show.flown.iter().flat_map(|f| f.0.trouble.values()).map(|t| t.down as u32).sum::<u32>())
    })).collect();
    hands.into_iter().map(|h| h.join().unwrap()).fold((0, 0), |a, b| (a.0 + b.0, a.1 + b.1))
}

#[test]
fn bots_that_climb_and_dive_catch_up() {
    for start in [Start::Behind, Start::Camp] {
        let (was, is) = (caught(start, Style::Rule, false, ALL, 2400), caught(start, Style::Rule, true, ALL, 2400));
        println!("{start:?}, of 80: {} on fireworks, {} up and down", was.0, is.0);
        assert!(was.0 < 8 && is.0 > 60 && is.1 == 0);
    }
}

#[test]
fn bots_keep_after_a_runner_that_they_lost_sight_of() {
    // It comes at a camp, turns round at the edge of sight, and is gone for the bots at once. It was 12 of 80 when they went on to
    // where it had been flying to, and then waited.
    for start in [Start::Camp, Start::Behind] {
        let is = caught(start, Style::Rule, true, [320.; 2], 1800);
        println!("{start:?}, everybody sees 320 blocks, of 80: {}", is.0);
        assert!(is.0 > 56 && is.1 == 0);
    }
}

#[test]
fn a_flight_says_what_was_measured() {
    let mut w = World::new(set(Start::Ring, vec![How::Net, How::Rush]), 5);
    w.all_flights();
    assert_eq!(w.show.flown.iter().map(|f| f.0.how).collect::<Vec<_>>(), [How::Net, How::Rush]);
    for (f, feed) in &w.show.flown {
        assert!((32.0..35.).contains(&f.runner_speed), "{f:?}");
        assert!(f.bot_speed.len() == 3 && f.bot_speed.values().all(|v| (32.0..35.).contains(v)), "{f:?}");
        assert!((f.age.unwrap() - AGE as f64).abs() < 0.2 && f.age_error.unwrap().abs() < 0.2, "{f:?}");
        let rows: Vec<serde_json::Value> = feed.lines().map(|l| serde_json::from_str(l).unwrap()).collect();
        assert_eq!(rows[0]["format"], "flight-stream");
        assert_eq!(rows.iter().filter(|r| r["k"] == "bot").count(), 4);
        serde_json::from_str::<serde_json::Value>(&f.json()).unwrap();
    }
}

#[test]
fn every_runner_flies_and_the_same_seed_flies_it_again() {
    let fly = |style, seed| { let mut w = World::new(Setup { styles: vec![style; 2], sight: 320., seed, ..set(Start::Ring, vec![How::Net; 2]) }, 5); w.all_flights(); w.show.flown };
    for style in Style::ALL {
        let (one, again) = (fly(style, 3), fly(style, 3));
        assert_eq!(one.iter().map(|f| &f.1).collect::<Vec<_>>(), again.iter().map(|f| &f.1).collect::<Vec<_>>(), "{style:?}");
        assert!((one[1].0.seed, one[1].0.style) == (4, style) && one.iter().all(|f| f.0.trouble.is_empty()), "{:?}", one[1].0);
    }
    assert_ne!(fly(Style::Mixed, 3)[0].1, fly(Style::Mixed, 4)[0].1);
}

#[test]
fn spread_out_beforehand_they_catch_a_runner_that_sees_far() {
    let hit: usize = [Style::Mixed, Style::Dive].into_iter().map(|k| {
        let mut w = World::new(Setup { styles: vec![k; 5], sight: 320., eyes: Eyes::Screen, wide: 250., limit: 2400, ..set(Start::Posts, vec![How::Net; 5]) }, 5);
        w.all_flights();
        w.show.flown.iter().filter(|f| f.0.touched.is_some()).count()
    }).sum();
    assert!(hit >= 7, "{hit} of 10");
}

/// From a camp the runner meets a bot head on and flies back along its own route. Matching a sighting with the wrong pass made
/// the count look off by 1.5 to 4 ticks in 9 of the first 20 real flights.
#[test]
fn a_runner_that_turns_round_does_not_spoil_the_age() {
    let mut w = World::new(set(Start::Camp, vec![How::Net; 6]), 5);
    w.all_flights();
    for (f, _) in &w.show.flown { assert!(f.age_error.unwrap().abs() < 0.2 && (f.age.unwrap() - AGE as f64).abs() < 0.2, "{f:?}"); }
}

#[test]
fn a_wrong_age_shows() {
    // The same places, but the bots say that they are two ticks newer than they are.
    let mut w = World::new(set(Start::Ring, vec![How::Net]), 5);
    w.says -= 2;
    w.all_flights();
    let f = &w.show.flown[0].0;
    assert!((f.age_error.unwrap() - 2.).abs() < 0.2 && (f.age.unwrap() - AGE as f64).abs() < 0.2, "{f:?}");
}

#[test]
fn bad_lines_change_nothing() {
    let mut w = World::new(set(Start::Ring, vec![How::Net]), 9);
    for _ in 0..20 { w.tick(); }
    for l in ["", "{", "[1]", r#"{"k":"state","bot":"bot0"}"#] { assert!(w.show.hear(l).is_err(), "{l}"); }
    // A player on another server has another clock.
    assert!(w.show.hear(&Up::State(State { bot: "bot0".into(), t: 9_000_000, hp: 20., ..State::default() }).line()).is_err());
    assert!(w.show.hear(&Up::Saw(Saw { bot: "nobody".into(), t: w.t, other: "Runner".into(), p: [0.; 3], gliding: true }).line()).is_err());
    assert!(w.show.hear(r#"{"k":"mood","bot":"bot0"}"#).is_ok());
    w.all_flights();
    assert_eq!(w.show.flown.len(), 1);
}

#[test]
fn waits_for_somebody_who_left_and_ends_a_flight_without_a_runner() {
    let mut w = World::new(set(Start::Ring, vec![How::Net; 2]), 3);
    for _ in 0..30 { w.tick(); }
    w.show.gone("bot1");
    for _ in 0..400 { w.t += 1; let t = w.t; for b in ["Runner", "bot0", "bot2"] { w.show.hear(&Up::State(State { bot: b.into(), t, p: [0., 108., 0.], hp: 20., gliding: true, rockets: 64, wing: 400, ..State::default() }).line()).unwrap(); } }
    assert!(w.show.flown.is_empty() && !w.show.news.iter().any(|n| n == "closing in"), "{:?}", w.show.news);
    w.show.lines();
    w.show.hear(&hello("bot1")).unwrap();
    let before = w.t;
    while !w.show.news.iter().any(|n| n == "closing in") { w.tick(); assert!(w.t < before + 5000, "{:?}", w.show.news); }
    w.show.gone("Runner");
    let left = w.t;
    // Without the runner's own lines, and only until the bots have reported for three seconds more.
    while w.show.flown.is_empty() { w.t += 1; let t = w.t; for b in ["bot0", "bot1", "bot2"] { w.show.hear(&Up::State(State { bot: b.into(), t, p: [0., 108., 0.], hp: 20., gliding: true, rockets: 64, wing: 400, ..State::default() }).line()).unwrap(); } assert!(w.t < left + 60); }
    assert!(!w.show.finished());
}

/// A game stands still for a while when it loads new land, and a bot may hit a mountain. Neither may hold up the flights after it.
#[test]
fn goes_on_after_a_bot_was_silent_or_hurt() {
    for hurt in [false, true] { for from in [40, 60, 100] {
        let mut w = World::new(set(Start::Ring, vec![How::Net; 3]), 11);
        while !w.show.news.iter().any(|n| n == "closing in") { w.tick(); }
        let gap = Some((2, w.t + from, w.t + from + if hurt { 400 } else { 40 }));
        if hurt { w.hurt = gap } else { w.quiet = gap }
        w.all_flights();
        assert_eq!(w.show.flown.len(), 3);
        assert!(w.show.flown[1..].iter().any(|f| f.0.touched.is_some()), "{:?}", w.show.news);
    } }
}

/// The runner of the real test got lost in a cave after a flight, and was teleported back into the air five times. Three fell.
#[test]
fn a_player_that_is_stuck_is_brought_back_to_the_ground() {
    for (who, name) in [(0, "Runner"), (2, "bot1")] {
        let mut w = World::new(Setup { home: Some([4., 70., -3.5]), ..set(Start::Ring, vec![How::Net; 3]) }, 11);
        while w.show.flown.is_empty() { w.tick(); }
        assert!(w.show.console.is_empty());
        w.cave = Some(who);
        let shut = w.t;
        while w.show.console.is_empty() { w.tick(); assert!(w.t < shut + 1000, "{:?}", w.show.news); }
        assert_eq!(std::mem::take(&mut w.show.console), [format!("effect give {name} minecraft:resistance 10 4 true"), format!("tp {name} 4 70 -3.5")]);
        (w.all[who].p, w.all[who].v, w.cave) = ([4., 70., -3.5], [0.; 3], None);
        let (back, closing) = (w.t, |w: &World| w.show.news.iter().filter(|n| *n == "closing in").count());
        let before = closing(&w);
        // Nobody flies while that player can't be hurt.
        while w.t < back + 380 { w.tick(); assert_eq!(closing(&w), before); }
        w.all_flights();
        assert!(w.show.flown.len() == 3 && w.show.console.is_empty(), "{:?}", w.show.news);
    }
}

#[test]
fn nobody_is_teleported_without_a_place_or_a_proper_name() {
    let mut w = World::new(set(Start::Ring, vec![How::Net; 2]), 11);
    while w.show.flown.is_empty() { w.tick(); }
    w.cave = Some(1);
    for _ in 0..1500 { w.tick(); }
    assert!(w.show.console.is_empty() && w.show.news.iter().any(|n| n.contains("bot0 doesn't get to its place: not gliding")), "{:?}", w.show.news);
    for name in ["", "a b", "@a", "x\nstop", "seventeen_letters"] { assert!(swarm_run::bring_back(name, [0.; 3]).is_empty(), "{name}"); }
}

#[test]
fn says_who_holds_everybody_up() {
    let mut w = World::new(set(Start::Ring, vec![How::Net; 2]), 11);
    w.hurt = Some((2, 0, 4000));
    for _ in 0..1500 { w.tick(); }
    assert!(w.show.news.iter().any(|n| n.starts_with("still waiting: bot1 is hurt")), "{:?}", w.show.news);
}

/// It used to be out for good after its first "cannot", refilled or not.
#[test]
fn whoever_ran_out_of_fireworks_flies_again_once_refilled() {
    for who in [0, 2] { for from in [1, 30, 77] {
        let mut w = World::new(set(Start::Ring, vec![How::Net; 4]), 11 + from as u64);
        while !w.show.news.iter().any(|n| n == "closing in") { w.tick(); }
        w.empty = Some((who, w.t + from, w.t + from + 600));
        w.all_flights();
        assert_eq!(w.show.flown.len(), 4);
        assert!(w.show.flown[2..].iter().any(|f| f.0.touched.is_some()), "{who} {from} {:?}", w.show.news);
    } }
}

/// With one bot more than it needs, everybody waited for the one that had run out, and that one waited for an order.
#[test]
fn one_bot_too_many_holds_nobody_up() {
    for need in [2, 3] { for left in [0, 2] { for from in [1, 30, 77] {
        let mut w = World::with(Setup { bots: need, ..set(Start::Ring, vec![How::Net; 6]) }, 5 + from as u64, need + 1);
        while !w.show.news.iter().any(|n| n == "closing in") { w.tick(); }
        (w.left, w.empty) = (left, Some((2, w.t + from, w.t + from + 200)));
        w.all_flights();
        assert_eq!(w.show.flown.len(), 6);
    } } }
}

/// A clock that nobody moved on while everybody was away used to shut them all out.
#[test]
fn takes_everybody_back_after_a_break() {
    for away in [150, 201, 5000, -900] { for flying in [false, true] {
        let mut w = World::new(set(Start::Ring, vec![How::Net; 3]), 11);
        while w.show.flown.is_empty() || flying && !w.show.news.iter().rev().take(3).any(|n| n == "closing in") { w.tick(); }
        let names: Vec<String> = w.all.iter().map(|b| b.name.clone()).collect();
        for n in &names { w.show.gone(n); }
        w.t += away;
        for b in &mut w.all { b.order = None; }
        w.mail.clear();
        for n in &names { w.show.hear(&hello(n)).unwrap(); }
        w.all_flights();
        assert_eq!(w.show.flown.len(), 3, "{away} {flying}");
    } }
}

/// Servers that go at half and at a quarter of their speed, and one whose packets come late. The flights go on and end as ever.
#[test]
fn flies_on_a_slow_server() {
    for (speed, late) in [(10., 0), (8., 0), (5., 0), (20., 40)] {
        let mut w = World::new(set(Start::Ring, vec![How::Net; 4]), 11);
        w.slow(speed, late);
        w.all_flights();
        assert_eq!(w.show.flown.len(), 4, "{speed} {late}");
        assert!(!w.show.news.iter().any(|n| n.contains("clock") || n.contains("again from the start")), "{speed} {late}: {:?}", w.show.news);
    }
}

/// A server that stood still for a few seconds puts everybody back to where it last saw them. That's as far as a death takes
/// somebody, and it used to end the flight.
#[test]
fn whoever_is_put_back_is_not_dead() {
    let mut w = World::new(set(Start::Posts, vec![How::Net; 3]), 11);
    let mut back = 0;
    while w.show.flown.len() < 3 {
        while w.show.flown.len() < 3 && !w.show.news.last().is_some_and(|n| n == "closing in") { w.tick(); }
        if w.show.flown.len() == back {
            for _ in 0..20 { w.tick(); }
            for b in &mut w.all { let at = b.was(50); assert!(len(sub(at, b.p)) > 48., "{at:?}"); b.p = at; }
            back += 1;
        }
        let flown = w.show.flown.len();
        while w.show.flown.len() == flown && !w.show.finished() { w.tick(); }
    }
    assert_eq!(back, 3);
    for (f, _) in &w.show.flown { assert!(f.ended != "the runner died" && f.trouble.values().all(|t| !t.died), "{}", f.say()); }
}

/// Nobody leaves, but the server's clock starts somewhere else, as when a proxy moves everybody to another world.
#[test]
fn goes_along_when_everybodys_clock_jumps() {
    for jump in [-900, 5000] { for flying in [false, true] {
        let mut w = World::new(set(Start::Ring, vec![How::Net; 3]), 11);
        while w.show.flown.is_empty() || flying && !w.show.news.iter().rev().take(3).any(|n| n == "closing in") { w.tick(); }
        (w.t, w.lenient) = (w.t + jump, true);
        for b in &mut w.all { b.order = None; }
        w.mail.clear();
        w.all_flights();
        assert!(w.show.flown.len() == 3 && w.show.news.iter().filter(|n| n.starts_with("the server's clock")).count() == 1, "{:?}", w.show.news);
    } }
}

/// A step back that's no jump to another clock. Nobody got an order until the clock was back where it had been, and by then
/// they were landing.
#[test]
fn notices_soon_when_the_clock_steps_back() {
    for back in [22, 60, 180, 200] { for flying in [false, true] {
        let mut w = World::new(set(Start::Ring, vec![How::Net; 3]), 11);
        while w.show.flown.is_empty() || flying && !w.show.news.iter().rev().take(3).any(|n| n == "closing in") { w.tick(); }
        (w.t, w.lenient) = (w.t - back, true);
        for b in &mut w.all { b.order = None; }
        w.mail.clear();
        for _ in 0..24 { w.tick(); }
        assert!(w.all.iter().all(|b| b.order.is_some()), "{back} {flying}: {:?}", w.show.news);
        w.all_flights();
        assert_eq!(w.show.flown.len(), 3, "{back} {flying}");
    } }
}

/// One game may be behind, or go to another server. The clock is still that of the others.
#[test]
fn one_clock_that_steps_back_changes_nothing() {
    let state = |b: &str, t| Up::State(State { bot: b.into(), t, p: [0., 108., 0.], hp: 20., gliding: true, rockets: 64, wing: 400, ..State::default() }).line();
    let mut s = Show::new(set(Start::Ring, vec![How::Net]));
    for b in ["bot0", "Runner", "bot1", "bot2"] { s.hear(&hello(b)).unwrap(); }
    for t in 500..520 { for b in ["Runner", "bot0", "bot1", "bot2"] { s.hear(&state(b, if b == "bot0" && t > 510 { t - 100 } else { t })).unwrap(); } }
    assert!(s.news.iter().all(|n| !n.starts_with("the server's clock")), "{:?}", s.news);
}

/// A server that can't keep up sets everybody's clock back every 20 ticks of its own. Nobody used to get an order until the
/// old tick came round again, and the bots landed.
#[test]
fn a_clock_that_is_set_back_a_little_stops_nobody() {
    let all = ["Runner", "bot0", "bot1", "bot2"];
    for back in [2, 10, 11, 25, 60, 199] {
        let mut s = Show::new(set(Start::Ring, vec![How::Net]));
        for b in all { s.hear(&hello(b)).unwrap(); }
        let (mut said, mut last) = (std::collections::BTreeMap::new(), std::collections::BTreeMap::new());
        for i in (0..400).step_by(2) { for (k, b) in all.iter().enumerate() {
            // Three times, and not at the same moment for everybody.
            let steps = if k < 2 { i / 100 } else { (i - 2).max(0) / 100 };
            let t = 1000 + i - back * steps;
            said.insert(b.to_string(), t);
            s.hear(&Up::State(State { bot: b.to_string(), t, p: [0., 108., 0.], hp: 20., gliding: true, rockets: 64, wing: 400, ..State::default() }).line()).unwrap();
            for (to, l) in s.lines() { if let Down::Order(o) = Down::read(&l).unwrap() {
                // Everybody gets its orders by its own clock.
                assert!((o.t - said[&to]).abs() <= 12 && o.until == o.t + 40, "{back} back, {to} at {}: {o:?}", said[&to]);
                last.insert(to, i);
            } }
            if i > 20 { assert!(i - last[*b] <= 20, "{back} back: nothing for {b} at {i} since {}", last[*b]); }
        } }
        assert!(!s.news.iter().any(|n| n.contains("clock")), "{:?}", s.news);
    }
}

/// Whoever came after a player with a newer link used to be forgotten, and refused from then on.
#[test]
fn a_player_with_a_newer_link_shuts_nobody_out() {
    let mut s = Show::new(set(Start::Ring, vec![How::Net]));
    s.hear(&Up::Hello { v: VERSION + 1, bot: "newer".into(), name: String::new(), can: vec![] }.line()).unwrap();
    for b in ["Runner", "bot0", "bot1", "bot2"] { s.hear(&hello(b)).unwrap(); }
    for t in 1000..1010 { for b in ["Runner", "bot0", "bot1", "bot2"] {
        let r = s.hear(&Up::State(State { bot: b.into(), t, p: [0., 108., 0.], hp: 20., gliding: true, rockets: 64, wing: 400, ..State::default() }).line());
        assert_eq!(r.is_err(), t == 1000 && b == "Runner", "{b} {t} {r:?}");
    } }
    let told: std::collections::BTreeSet<String> = s.lines().into_iter().map(|l| l.0).collect();
    assert_eq!(told.len(), 4, "{told:?}");
}

/// The first to come may be on another server. It must not shut out the others.
#[test]
fn one_player_on_another_server_shuts_nobody_out() {
    let state = |b: &str, t| Up::State(State { bot: b.into(), t, p: [0., 108., 0.], hp: 20., gliding: true, rockets: 64, wing: 400, ..State::default() }).line();
    let mut s = Show::new(set(Start::Ring, vec![How::Net]));
    for b in ["bot0", "Runner", "bot1", "bot2"] { s.hear(&hello(b)).unwrap(); }
    s.hear(&state("bot0", 9_000_000)).unwrap();
    for t in 50..60 { for b in ["Runner", "bot1", "bot2"] { let r = s.hear(&state(b, t)); assert!(r.is_ok() || t == 50, "{b} {t} {r:?}"); } }
    assert!(s.hear(&state("bot0", 9_000_010)).is_err());
    for b in ["bot1", "Runner"] { s.hear(&state(b, 60)).unwrap(); }
}

/// Whoever runs out, whenever, and gets some more: the flights go on.
#[test]
fn running_out_at_random_never_holds_up_the_flights_for_good() {
    for k in 0..60 {
        let extra = k as usize % 2;
        let mut w = World::with(set(Start::Ring, vec![How::Net; 4]), 100 + k, 3 + extra);
        w.lenient = true;
        for _ in 0..8 {
            (w.left, w.empty) = (w.below(3) as u32, Some((w.below(4 + extra as u64) as usize, w.t + w.below(400), w.t + 400 + w.below(400))));
            for _ in 0..800 { w.tick(); }
        }
        w.all_flights();
        assert_eq!(w.show.flown.len(), 4, "{k} {:?}", w.show.news);
    }
}

/// Everything that this player is told while the others that are named are away, each order once.
fn told(w: &mut World, i: usize, away: &[&str], ticks: i64) -> Vec<Act> {
    let (mut n, mut acts) = (0, vec![]);
    for _ in 0..ticks {
        w.tick_without(away);
        if let Some(o) = &w.all[i].order && o.n != n { n = o.n; acts.push(o.act.clone()); }
    }
    acts
}

/// A game that crashes leaves its player in the air. When it comes back it is still gliding, and has no order any more. Nobody
/// said anything to it while others were missing, and it sank into whatever was ahead.
#[test]
fn whoever_comes_back_in_the_air_is_brought_down() {
    for hurt in [false, true] {
        let mut w = World::new(set(Start::Ring, vec![How::Net; 2]), 11);
        while w.show.flown.is_empty() { w.tick(); }
        w.show.gone("bot2");
        if hurt { w.hurt = Some((2, w.t, w.t + 2000)); }
        // It may happen again and again before the other one is back.
        for time in 0..4 {
            w.show.gone("bot1");
            told(&mut w, 2, &["bot1", "bot2"], 100);
            w.all[2].order = None;
            w.show.hear(&hello("bot1")).unwrap();
            let acts = told(&mut w, 2, &["bot2"], 100);
            // `land` alone does nothing to a bot that has no order at all.
            assert!(matches!(acts.first(), Some(Act::Fly { .. })), "{hurt} {time}: {acts:?}");
            assert_eq!(acts.last(), Some(&Act::Land), "{hurt} {time}: {acts:?}");
        }
        w.show.hear(&hello("bot2")).unwrap();
        w.all_flights();
        assert_eq!(w.show.flown.len(), 2);
    }
}

/// The same for the runner, before the first flight as well. It doesn't burn its fireworks until everybody is there.
#[test]
fn a_runner_that_comes_in_the_air_is_brought_down() {
    // Whatever time it is: told to land first, it ignores that and every `land` after it.
    for late in 1..20 {
        let mut w = World::new(set(Start::Ring, vec![How::Net]), 11);
        w.t += late;
        let acts = told(&mut w, 0, &["bot1"], 100);
        assert!(matches!(acts.first(), Some(Act::Fly { .. })), "{late}: {acts:?}");
        assert_eq!(acts.last(), Some(&Act::Land), "{late}: {acts:?}");
    }
    let mut w = World::new(set(Start::Ring, vec![How::Net]), 11);
    let acts = told(&mut w, 0, &["bot1"], 300);
    assert!(matches!(acts.first(), Some(Act::Fly { .. })), "{acts:?}");
    assert_eq!(acts.last(), Some(&Act::Land), "{acts:?}");
    assert!(acts.iter().filter(|a| matches!(a, Act::Fly { .. })).count() < 10, "{acts:?}");
    w.show.hear(&hello("bot1")).unwrap();
    w.all_flights();
}

/// The bots go down by themselves when their elytra gets thin. The runner flew on until it dropped.
#[test]
fn a_runner_with_a_thin_elytra_lands_and_flies_again_with_a_new_one() {
    let mut w = World::new(set(Start::Ring, vec![How::Net; 2]), 11);
    while !w.show.news.iter().any(|n| n == "closing in") { w.tick(); }
    w.thin = Some(0);
    let news = w.show.news.len();
    told(&mut w, 0, &[], 10);
    assert!(w.show.news[news..].iter().any(|n| n.contains("worn out")), "{:?}", w.show.news);
    assert_eq!(told(&mut w, 0, &[], 200).last(), Some(&Act::Land), "{:?}", w.show.news);
    assert_eq!(w.show.flown.len(), 1);
    w.thin = None;
    w.all_flights();
    assert_eq!(w.show.flown.len(), 2);
}

/// The same with its fireworks. It flew on over a lake of lava until it had no speed left, and only then was it told to land.
#[test]
fn a_runner_that_runs_out_of_fireworks_lands_with_the_last_of_them() {
    let mut w = World::new(set(Start::Ring, vec![How::Net; 2]), 11);
    while !w.show.news.iter().any(|n| n == "closing in") { w.tick(); }
    (w.left, w.empty) = (2, Some((0, w.t, i64::MAX)));
    let news = w.show.news.len();
    let acts = told(&mut w, 0, &[], 30);
    assert_eq!(acts.last(), Some(&Act::Land), "{acts:?}");
    assert!(w.show.news[news..].iter().any(|n| n.contains("out of fireworks")), "{:?}", w.show.news);
    told(&mut w, 0, &[], 200);
    assert_eq!(w.show.flown.len(), 1);
    w.empty = None;
    w.all_flights();
    assert_eq!(w.show.flown.len(), 2);
}

/// With so few it isn't sent into the next flight. That would be over at once, and count as one that nobody touched.
#[test]
fn a_runner_that_is_short_of_fireworks_waits_for_more() {
    let mut w = World::new(set(Start::Ring, vec![How::Net; 1]), 11);
    (w.left, w.empty) = (6, Some((0, w.t, i64::MAX)));
    for _ in 0..1500 { w.tick(); }
    assert!(!w.show.news.iter().any(|n| n == "closing in"), "{:?}", w.show.news);
    assert!(w.show.news.iter().any(|n| n.contains("short of fireworks")), "{:?}", w.show.news);
    w.empty = None;
    w.all_flights();
    assert_eq!(w.show.flown.len(), 1);
}
