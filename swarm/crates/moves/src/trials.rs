//! One flight of each kind of job, flown by the new way or by the simple one that it is compared with.
use crate::{sky::{Brain, Event, Move, Net, Scene, Sky}, souls::{Attacker, Passer, Route, Runner, Style, anywhere}};
use std::collections::BTreeMap;
use std::f64::consts::TAU;
use swarm_link::{Act, Vec3};
use swarm_pilot::{Fix, air::Rng, geo::*, runner::Eyes};
use swarm_planner::{Bot, Job, Plan, Rules, Stage, Track, View, escort::{self, Escort}, intercept::{Intercept, Settings as Catch}, pack::{self, Pack}, search::{self, From, Search}, swap::Swap};
use swarm_train::{mind::Kind, world::World};

/// The numbers of one flight. What they mean depends on the job, see `main.rs`.
#[derive(Clone, Debug, Default)]
pub struct Outcome { pub good: bool, pub when: Option<i64>, pub share: f64, pub hits: u32, pub wrong: u32, pub lost: u32, pub stranded: u32, pub note: String }

/// One moment, for a film.
pub struct Frame { pub bots: Vec<(Vec3, Vec3, bool, bool, i32)>, pub souls: Vec<(Vec3, Vec3, bool, bool)>, pub says: Vec<String>, pub jobs: Vec<Option<String>> }
pub type Film<'a> = Option<&'a mut Vec<Frame>>;

fn frame(s: &Sky, ev: &[Event]) -> Frame {
    Frame {
        bots: s.bots.iter().map(|b| (b.b.p, b.b.look, b.b.burn > 0, b.b.up && !b.down, b.b.rockets)).collect(),
        souls: s.souls.iter().map(|b| (b.b.p, b.b.look, b.b.burn > 0, b.b.up && !b.gone)).collect(),
        says: ev.iter().map(|e| match e { Event::Touch { bot, other } => format!("touch {bot} {other}"), Event::Struck { other, by, .. } => format!("struck {other} {by}"), Event::Died { who, .. } => format!("died {who}"), Event::Say(t) => format!("say {t}") }).collect(),
        jobs: s.bots.iter().map(|b| b.have.as_ref().map(|o| match &o.act { Act::Meet { other, .. } => format!("meet {other}"), a => a.name().into() })).collect(),
    }
}
fn dead(s: &Sky) -> u32 { s.bots.iter().filter(|b| !b.b.up).count() as u32 }

// ---- 1a. An area.

/// Side by side over the area in lanes, back and forth. The simple way to search.
struct Lanes { x: f64, z: f64, half: f64, target: String, y: f64, at: BTreeMap<String, (usize, usize)>, /** The lane that they begin with. */ begin: Option<usize> }
impl Job for Lanes {
    fn size(&self) -> (usize, usize) { (1, 10) }
    fn fits(&self, b: &Bot, _: &BTreeMap<String, Track>, _: i64) -> Option<f64> { b.fix().map(|_| 0.) }
    fn plan(&mut self, v: &View) -> Plan {
        if v.others.get(&self.target).is_some_and(|t| t.known() && t.age(v.now) <= 10) { return Plan { stage: Stage::Done("found".into()), acts: BTreeMap::new(), net: vec![] }; }
        let (n, wide) = (v.crew.len(), 1.9 * v.far);
        let lanes = ((2. * self.half / wide).ceil() as usize).max(1);
        let gap = 2. * self.half / lanes as f64;
        // The end of the area where they begin is the nearer one.
        let first = v.crew.iter().filter_map(|b| b.fix()).map(|f| f.at[0]).sum::<f64>() < self.x * n as f64;
        // And so are the lanes that they begin with. The others come after those.
        let middle = v.crew.iter().filter_map(|b| b.fix()).map(|f| f.at[2]).sum::<f64>() / n.max(1) as f64;
        let begin = *self.begin.get_or_insert((((middle - self.z + self.half) / gap - n as f64 / 2.).round().max(0.) as usize).min(lanes.saturating_sub(n)));
        let mut acts = BTreeMap::new();
        for (i, b) in v.crew.iter().enumerate() {
            let Some(f) = b.fix() else { continue };
            let new = self.at.is_empty() || !self.at.contains_key(&b.id);
            let e = self.at.entry(b.id.clone()).or_insert((i, 0));
            if new { e.1 = if first { 1 } else { 0 }; }
            let end = |l: usize, side: usize| [self.x + if side == 1 { self.half - 0.8 * v.far } else { -self.half + 0.8 * v.far }, self.y, self.z - self.half + ((l + begin) % lanes) as f64 * gap + gap / 2.];
            let p = f.on(v.now);
            let to = end(e.0, e.1);
            if (to[0] - p[0]).hypot(to[2] - p[2]) < 40. { *e = (e.0 + n, 1 - e.1); }
            // First to its lane, then along it.
            let to = end(e.0, e.1);
            let to = if (to[2] - p[2]).abs() > 60. { [p[0] + (to[0] - p[0]).signum() * (to[2] - p[2]).abs().min((to[0] - p[0]).abs()) * 0.3, to[1], to[2]] } else { to };
            let u = unit([to[0] - p[0], 0., to[2] - p[2]]);
            acts.insert(b.id.clone(), b.go([p[0] + u[0] * 400., self.y, p[2] + u[2] * 400.], mul(u, 1.683), v.now));
        }
        Plan { stage: Stage::Going("lanes".into()), acts, net: vec![] }
    }
}

#[derive(Clone, Copy, Debug)]
pub struct Case { pub kind: usize, pub net: Net, pub n: usize, pub k: usize }

/// How the runners of a search behave. The first three are for tuning.
pub const HIDERS: [&str; 6] = ["still", "roams", "roams, flees", "circles", "bends, flees", "low, flees"];
fn hider(kind: usize, over: f64, g: &mut Rng, home: Vec3, seed: u64) -> Runner {
    let head = anywhere(g);
    let route = |bends| Some(Route::new(head, over, bends, seed));
    match kind {
        0 => Runner::new(Kind::Line, Eyes::Screen, 0., None, Some(home), seed),
        1 => Runner::new(Kind::Line, Eyes::Screen, 0., route(0.), None, seed),
        2 => Runner::new(Kind::Line, Eyes::Screen, 200., route(1500.), None, seed),
        3 => Runner::new(Kind::Line, Eyes::Screen, 0., route(250.), None, seed),
        4 => Runner::new(Kind::Swoop, Eyes::All, 256., route(500.), None, seed),
        _ => Runner::new(Kind::Hug, Eyes::All, 256., Some(Route::new(head, 18., 600., seed)), None, seed),
    }
}

/// Finds somebody in a square of 3,000 blocks. `when` is the tick on which a bot saw him.
pub fn search(w: &World, c: &Case, new: bool, seed: u64, mut film: Film) -> Outcome {
    let (floor, roof) = w.span();
    let mut s = Sky::new(w, c.net, Rules::default(), seed);
    let half = 1500.;
    let (x, z) = (s.g.range(0., 2048.), s.g.range(0., 2048.));
    let g = &mut Rng::new(seed ^ 0x5EA);
    // The bots come in from one side.
    let side = g.range(-half, half) * 0.8;
    for i in 0..c.n { let p = s.free(x - half + 50., z + side + i as f64 * 15., 60.); s.add_bot(p, [1.5, 0., 0.]); }
    let at = loop { let p = [x + g.range(-half, half), 0., z + g.range(-half, half)]; if (p[0] - x + half - 50.).hypot(p[2] - z - side) > c.net.range + 60. { break p; } };
    let over = if w.open() { g.range(20., 120.) } else { 25. };
    let home = s.free(at[0], at[2], over);
    let brain = hider(c.kind, over, g, home, seed);
    let v = route_v(&brain);
    s.add_soul("runner", home, v, Box::new(brain));
    let y = search::height(floor, roof);
    if new { s.planner.add(Search::new(search::Settings { target: Some("runner".into()), friends: vec![], from: From::Area { x, z, half }, min: 1, max: 10, floor, roof, limit: 100_000 })); }
    else { s.planner.add(Lanes { x, z, half, target: "runner".into(), y, at: BTreeMap::new(), begin: None }); }
    let mut o = Outcome::default();
    while s.t < 6000 {
        let ev = s.tick();
        if let Some(f) = film.as_deref_mut() { f.push(frame(&s, &ev)); }
        if s.seen(0) { o.when = Some(s.t); if film.is_none() || s.t > 40 { break; } }
        if !s.souls[0].b.up { o.note = "runner died".into(); break; }
    }
    o.good = o.when.is_some_and(|t| t <= 4800);
    o.lost = dead(&s);
    o
}
fn route_v(r: &Runner) -> Vec3 { r.route.as_ref().map_or([0.9, 0., 0.], |r| [1.6 * r.head.cos(), 0., 1.6 * r.head.sin()]) }

// ---- 1b. Somebody who was lost.

pub const LOST: [(&str, Kind, f64); 7] = [("line", Kind::Line, 0.), ("swoop", Kind::Swoop, 700.), ("feint", Kind::Feint, 300.), ("hug", Kind::Hug, 300.), ("high", Kind::High, 500.), ("smart", Kind::Smart, 250.), ("any", Kind::Any, 400.)];

/// The bots had him in sight, and then for 5 to 25 seconds they don't: he went into a cave, or the server showed him no more.
/// `when` is how many ticks after that somebody sees him again.
pub fn lost(w: &World, c: &Case, new: bool, seed: u64, mut film: Film) -> Outcome {
    let (floor, roof) = w.span();
    let roof = if w.open() { 1000. } else { roof };
    let mut s = Sky::new(w, c.net, Rules::default(), seed);
    let g = &mut Rng::new(seed ^ 0x1057);
    let (x, z, a) = (g.range(0., 2048.), g.range(0., 2048.), anywhere(g));
    let away = g.range(60., 0.9 * c.net.range.min(200.));
    let rp = s.free(x, z, 60.);
    for i in 0..c.n { let p = s.free(x - a.cos() * away - a.sin() * (i as f64 - 1.5) * 20., z - a.sin() * away + a.cos() * (i as f64 - 1.5) * 20., 60.); s.add_bot(p, mul([a.cos(), 0., a.sin()], 1.6)); }
    let (_, kind, bends) = LOST[c.kind];
    s.add_soul("runner", rp, mul([a.cos(), 0., a.sin()], 1.7), Box::new(Runner::new(kind, Eyes::All, 160., Some(Route::new(a, 60., bends, seed)), None, seed)));
    if new { s.planner.add(Pack::new(pack::Settings { floor, roof, touches: 1, limit: 100_000, ..pack::Settings::new(&["runner"]) })); }
    else { s.planner.add(Intercept::new(Catch { min: 1, floor, roof, touches: 1, limit: 100_000, ..Catch::new("runner") })); }
    let gone = 100 + g.below(400) as i64;
    let mut o = Outcome::default();
    while s.t < 20 + gone + 2400 {
        s.blind = s.t >= 20 && s.t < 20 + gone;
        let ev = s.tick();
        if let Some(f) = film.as_deref_mut() { f.push(frame(&s, &ev)); }
        if s.t > 20 + gone && o.when.is_none() && s.seen(0) { o.when = Some(s.t - 20 - gone); if film.is_none() { break; } }
        if !s.souls[0].b.up || s.souls[0].first.is_some() { break; }
    }
    o.good = o.when.is_some_and(|t| t <= 1200);
    o.note = format!("out of sight for {gone}");
    o.lost = dead(&s);
    o
}

/// Whoever the bots are to stay with set out before them. The first three are for tuning.
pub const AHEAD: [&str; 7] = ["circles there", "bends a lot", "comes back", "lands there", "wide circles", "bends", "straight on"];
/// Goes to a place and round it, or sits down there.
struct Errand { to: Vec3, round: f64, k: usize, rest: bool, over: f64 }
impl Brain for Errand {
    fn think(&mut self, s: &Scene) -> Move {
        let a = self.k as f64 * TAU / 4.;
        let to = [self.to[0] + self.round * a.cos(), 0., self.to[2] + self.round * a.sin()];
        let (p, y) = (s.me.p, s.w.top(s.me.p[0], s.me.p[2]).max(s.w.top(s.me.p[0] + s.me.v[0] * 40., s.me.p[2] + s.me.v[2] * 40.)) + self.over);
        let d = [to[0] - p[0], 0., to[2] - p[2]];
        if len(d) < 30. { self.k += 1; }
        // Sitting down is to fly round as slowly as it goes.
        let slow = self.rest && len(d) < 60.;
        let look = unit([unit(d)[0], ((y - p[1]) / 40.).clamp(-0.4, 0.6), unit(d)[2]]);
        let fire = !slow || s.me.v[0].hypot(s.me.v[2]) < 0.8;
        Move { look: swarm_train::body::avoid(s.w, p, s.me.v, look, fire || s.me.burn > 0, 0.25), fire, hits: vec![], gone: false }
    }
}
pub fn ahead(w: &World, c: &Case, about: f64, seed: u64, mut film: Film) -> Outcome {
    let (floor, roof) = w.span();
    let roof = if w.open() { 1000. } else { roof };
    let mut s = Sky::new(w, c.net, Rules::default(), seed);
    let g = &mut Rng::new(seed ^ 0xF21E);
    let (x, z, a) = (g.range(0., 2048.), g.range(0., 2048.), anywhere(g));
    let p = s.free(x, z, 40.);
    let far = c.net.range + g.range(100., 500.);
    let to = [x + far * a.cos(), 0., z + far * a.sin()];
    let v = mul([a.cos(), 0., a.sin()], 1.6);
    let errand = |round, rest| -> Box<dyn Brain + Send> { Box::new(Errand { to, round, k: 0, rest, over: 60. }) };
    let brain: Box<dyn Brain + Send> = match c.kind {
        0 => errand(100., false),
        1 => Box::new(Passer { route: Route::new(a, 60., 300., seed) }),
        2 => errand(far, false),
        3 => errand(30., true),
        4 => errand(300., false),
        5 => Box::new(Passer { route: Route::new(a, 60., 1200., seed) }),
        _ => Box::new(Passer { route: Route::new(a, 60., 0., seed) }),
    };
    s.add_soul("ward", p, v, brain);
    for i in 0..c.n { let q = add(p, [8. * i as f64, 1., 8.]); s.add_bot(q, mul(v, 0.8)); }
    let mut o = Outcome::default();
    // They wait where they are, until he has been out of sight for a while.
    let mut since = None;
    while s.t < 8000 {
        let ev = s.tick();
        if let Some(f) = film.as_deref_mut() { f.push(frame(&s, &ev)); }
        if !s.souls[0].b.up { o.note = "the player died".into(); break; }
        match since {
            None if s.t > 100 && !s.seen(0) => { since = Some(s.t + 100 + g.below(900) as i64); }
            None => {}
            Some(t) if s.t == t => { s.planner.add(Escort::new(escort::Settings { floor, roof, about, patience: 100_000, ..escort::Settings::new("ward") })); }
            Some(t) if s.t > t && s.seen(0) => { o.when = Some(s.t - t); break; }
            Some(t) if s.t > t + 3600 => break,
            _ => {}
        }
    }
    o.good = o.when.is_some_and(|t| t <= 1200);
    o.share = o.when.is_some() as u8 as f64;
    o.lost = dead(&s);
    o
}

// ---- 2. Escort.

/// Flies beside the player, and each goes for the nearest stranger it sees within 60 blocks. The simple way.
struct Beside { ward: String, foes: Vec<String>, hurt: Vec<String> }
impl Job for Beside {
    fn size(&self) -> (usize, usize) { (1, 10) }
    fn fits(&self, b: &Bot, _: &BTreeMap<String, Track>, _: i64) -> Option<f64> { b.fix().map(|_| 0.) }
    fn hurt(&mut self, _o: &str, by: &str, _ours: bool, _t: i64) { if by != self.ward { self.hurt.push(by.into()); } }
    fn plan(&mut self, v: &View) -> Plan {
        let mut acts = BTreeMap::new();
        let ward: Option<Fix> = v.others.get(&self.ward).filter(|t| t.age(v.now) <= 40).and_then(|t| t.fix());
        for (i, b) in v.crew.iter().enumerate() {
            let Some(me) = b.fix() else { continue };
            let p = me.on(v.now);
            let foe = v.others.iter().filter(|(n, t)| (self.foes.contains(n) || self.hurt.contains(n)) && t.known() && t.age(v.now) <= 20).filter_map(|(n, t)| Some((n, t.fix()?))).map(|(n, f)| (len(sub(f.on(v.now), p)), n, f)).min_by(|a, b| a.0.total_cmp(&b.0)).filter(|x| x.0 < 60.);
            let act = match (foe, ward) {
                (Some((_, n, f)), _) => Act::Meet { other: n.clone(), at: f.at, vel: f.vel, from: f.t, alone: false },
                (None, Some(f)) => { let a = f.vel[2].atan2(f.vel[0]) + (i as f64 + 0.5) * TAU / v.crew.len() as f64; let q = add(f.on(v.now), [9. * a.cos(), 0., 9. * a.sin()]); if len(sub(q, p)) > 40. { b.go(q, f.vel, v.now) } else { Act::Fly { at: q, vel: f.vel, from: v.now } } }
                (None, None) => Act::Fly { at: p, vel: [0.; 3], from: v.now },
            };
            acts.insert(b.id.clone(), act);
        }
        Plan { stage: Stage::Going("beside".into()), acts, net: vec![] }
    }
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Guard { Nobody, Beside, Escort, /** The attackers' names aren't known beforehand. */ Strangers, Wary }

pub const TUNE: [Style; 3] = [Style::Straight, Style::Diver, Style::Stern];
pub const NEW: [Style; 5] = [Style::Above, Style::Tease, Style::HitRun, Style::Slippery, Style::Brawler];

/// 90 seconds with a player who flies on. `k` attackers. `hits` on the player, `wrong` hits on somebody passing by.
pub fn escort(w: &World, c: &Case, styles: &[Style], how: Guard, seed: u64, mut film: Film) -> Outcome {
    let (floor, roof) = w.span();
    let roof = if w.open() { 1000. } else { roof };
    let mut s = Sky::new(w, c.net, Rules::default(), seed);
    let g = &mut Rng::new(seed ^ 0xE5C);
    let (x, z, a) = (g.range(0., 2048.), g.range(0., 2048.), anywhere(g));
    let over = if w.open() { 70. } else { 25. };
    let mut p = s.free(x, z, over);
    if w.open() { p[1] += 20.; }
    let v = mul([a.cos(), 0., a.sin()], 1.65);
    if how != Guard::Nobody { for i in 0..c.n { let b = i as f64 * TAU / c.n as f64; let back = if c.k == 0 { -30. } else { 0. }; s.add_bot(add(p, [6. * b.cos() + back * a.cos(), 1., 6. * b.sin() + back * a.sin()]), v); } }
    // Some hold fireworks all the time, and most let one burn out before they light the next.
    let mut route = Route::new(a, over, 1200., seed);
    route.gap = [0, 5, 10][g.below(3) as usize];
    s.add_soul("ward", p, v, Box::new(Passer { route }));
    let mut names = vec![];
    for i in 0..c.k {
        // From somewhere outside of their sight or at the edge of it, one after the other or together.
        let (b, far) = (anywhere(g), g.range(100., 260.));
        let ahead = g.range(200., 900.);
        let q = s.free(x + a.cos() * ahead + far * b.cos(), z + a.sin() * ahead + far * b.sin(), over + g.range(-20., 80.));
        let style = styles[(c.kind + i) % styles.len()];
        let n = format!("foe{}", i + 1);
        s.add_soul(&n, q, v, Box::new(Attacker::new(style, "ward", seed * 31 + i as u64)));
        names.push(n);
    }
    // And two who have nothing to do with it. One of them flies right through.
    for i in 0..2 {
        let ahead = g.range(300., 1800.);
        let (b, k) = (anywhere(g), g.range(100., 250.));
        let q = s.free(x + a.cos() * ahead + k * b.cos(), z + a.sin() * ahead + k * b.sin(), over + g.range(-5., 30.));
        let head = b + std::f64::consts::PI + g.range(-0.3, 0.3);
        s.add_soul(&format!("passer{}", i + 1), q, [head.cos(), 0., head.sin()], Box::new(Passer { route: Route::new(head, over, 0., seed + 77 + i as u64) }));
    }
    let foes = if matches!(how, Guard::Escort | Guard::Beside) { names.clone() } else { vec![] };
    match how {
        Guard::Nobody => {}
        Guard::Beside => { s.planner.add(Beside { ward: "ward".into(), foes, hurt: vec![] }); }
        _ => { s.planner.add(Escort::new(escort::Settings { foes, floor, roof, wary: how == Guard::Wary, ..escort::Settings::new("ward") })); }
    }
    let mut o = Outcome { good: true, ..Outcome::default() };
    let mut off = (0., 1e-9, 0.);
    while s.t < 1800 {
        let ev = s.tick();
        if s.t > 200 { for b in &s.bots { let d = len(sub(b.b.p, s.souls[0].b.p)); off.0 += d; off.1 += 1.; if d < 6. { off.2 += 1.; } } }
        for e in &ev { match e { Event::Struck { other, .. } if other == "ward" => o.hits += 1, Event::Touch { other, .. } if other.starts_with("passer") || other == "ward" => o.wrong += 1, _ => {} } }
        if let Some(f) = film.as_deref_mut() { f.push(frame(&s, &ev)); }
        if !s.souls[0].b.up { if s.souls[0].b.why == "struck" { o.good = false; } else { o.note = s.souls[0].b.why.into(); } break; }
    }
    if c.k == 0 { o.share = off.0 / off.1 / 100.; o.when = Some((off.2 / off.1 * 100.) as i64); }
    if o.good && c.k > 0 { o.when = Some(s.t); }
    if c.k > 0 { o.share = s.souls[1..=c.k].iter().filter(|f| f.gone || !f.b.up).count() as f64 / c.k.max(1) as f64; }
    o.lost = dead(&s);
    o
}

// ---- 3. Several runners.

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Split { /** One job for each, as today: the first takes all it can use. */ Today, /** The same number for each, for good. */ Even, Pack }

/// `k` runners, `n` bots, 90 seconds. `share` is how many of the runners were hit.
pub fn pack(w: &World, c: &Case, kinds: &[Kind], how: Split, seed: u64, mut film: Film) -> Outcome {
    let (floor, roof) = w.span();
    let roof = if w.open() { 1000. } else { roof };
    let mut s = Sky::new(w, c.net, Rules::default(), seed);
    let g = &mut Rng::new(seed ^ 0x9AC);
    let (x, z) = (g.range(0., 2048.), g.range(0., 2048.));
    let over = if w.open() { 60. } else { 25. };
    for i in 0..c.n { let p = s.free(x + (i % 3) as f64 * 15., z + (i / 3) as f64 * 15., over); s.add_bot(p, [1., 0., 0.]); }
    let mut names = vec![];
    // They are together, or everywhere.
    let (b, spread) = (anywhere(g), if g.unit() < 0.5 { 0.5 } else { 3.1 });
    for i in 0..c.k {
        let (a, far) = (b + g.range(-spread, spread), g.range(90., 0.9 * c.net.range.max(160.)));
        let p = s.free(x + far * a.cos(), z + far * a.sin(), over);
        let n = format!("runner{}", i + 1);
        let head = anywhere(g);
        s.add_soul(&n, p, [1.6 * head.cos(), 0., 1.6 * head.sin()], Box::new(Runner::new(kinds[(c.kind + i) % kinds.len()], Eyes::Screen, 256., Some(Route::new(head, over, 600., seed + i as u64)), None, seed * 17 + i as u64)));
        names.push(n);
    }
    let one = |n: &str, max: usize| Intercept::new(Catch { min: 1, max, floor, roof, touches: 1, limit: 100_000, ..Catch::new(n) });
    match how {
        Split::Pack => { s.planner.add(Pack::new(pack::Settings { floor, roof, limit: 100_000, ..pack::Settings::new(&names.iter().map(|n| n.as_str()).collect::<Vec<_>>()) })); }
        Split::Even => for (i, n) in names.iter().enumerate() { s.planner.add(one(n, c.n / c.k + (i < c.n % c.k) as usize)); },
        Split::Today => for n in &names { s.planner.add(one(n, 8)); },
    }
    let mut o = Outcome::default();
    while s.t < crate::env("TICKS", 1800.) as i64 {
        let ev = s.tick();
        if let Some(f) = film.as_deref_mut() { f.push(frame(&s, &ev)); }
        if s.souls.iter().all(|r| r.first.is_some() || !r.b.up) { o.when = Some(s.t); break; }
    }
    o.share = s.souls.iter().filter(|r| r.first.is_some()).count() as f64 / c.k as f64;
    o.good = o.share == 1.;
    o.lost = dead(&s);
    o
}

// ---- 4. Swapping out.

/// 40 minutes with a player who goes round a place `away` from the supplies. `n` bots, four of them wanted. `share` is the part
/// of the time with at least four beside the player.
pub fn swap(w: &World, c: &Case, away: f64, lasts: i32, how: u32, seed: u64, mut film: Film) -> Outcome {
    let (floor, roof) = w.span();
    let roof = if w.open() { 1000. } else { roof };
    let g = &mut Rng::new(seed ^ 0x5A9);
    let (x, z, a) = (g.range(0., 2048.), g.range(0., 2048.), anywhere(g));
    let mut at = [x, 0., z];
    // Supplies lie on dry and fairly even ground.
    let even = |x: f64, z: f64| { let h: Vec<f64> = (0..16).map(|i| { let a = i as f64 * TAU / 16.; w.top(x + a.cos() * if i % 2 == 0 { 12. } else { 28. }, z + a.sin() * if i % 2 == 0 { 12. } else { 28. }) }).collect(); let (l, m) = (h.iter().copied().fold(1e9, f64::min), h.iter().copied().fold(-1e9, f64::max)); l > 40. && m - l < 14. };
    for _ in 0..2000 { if even(at[0], at[2]) { break; } at[0] += 9.; at[2] += 2.; }
    at[1] = w.top(at[0], at[2]);
    let mut rules = Rules::default();
    if how > 0 { rules.swap = Some(Swap { rockets: 640, wing: 432, ahead: how == 2, ..Swap::new(at, 4) }); }
    let mut s = Sky::new(w, c.net, rules, seed);
    s.depot = Some((at, 640, 432));
    let mid = [at[0] + away * a.cos(), 0., at[2] + away * a.sin()];
    let p = s.free(mid[0] + 250., mid[2], 70.);
    for i in 0..c.n {
        let k = if i < 4 { s.add_bot([p[0] + 8. * i as f64, p[1].max(w.top(p[0] + 8. * i as f64, p[2] + 8.) + 20.), p[2] + 8.], [0., 0., 1.6]) } else { let k = s.add_bot([at[0] + 2. * i as f64, at[1], at[2]], [0.; 3]); s.bots[k].down = true; k };
        s.bots[k].b.rockets = 640;
        s.bots[k].lasts = lasts;
    }
    s.add_soul("ward", p, [0., 0., 1.6], Box::new(Circle { mid, r: 250. }));
    s.planner.add(Escort::new(escort::Settings { floor, roof, max: 4, limit: 1_000_000, patience: 100_000, ..escort::Settings::new("ward") }));
    let mut o = Outcome::default();
    let (mut full, mut all, mut least) = (0u32, 0u32, 9);
    let end = 48_000;
    while s.t < end {
        let ev = s.tick();
        if s.t % 20 == 0 && s.t > 400 {
            let there = s.bots.iter().filter(|b| b.b.up && !b.down && len(sub(b.b.p, s.souls[0].b.p)) < 60.).count();
            all += 1; full += (there >= 4) as u32; least = least.min(there);
        }
        if let Some(f) = film.as_deref_mut() { f.push(frame(&s, &ev)); }
        if !s.souls[0].b.up { o.note = "ward died".into(); break; }
    }
    o.share = full as f64 / all.max(1) as f64;
    o.good = o.share >= 0.95;
    o.lost = dead(&s);
    o.hits = least as u32;
    o.stranded = s.bots.iter().filter(|b| b.stranded || b.dry).count() as u32;
    if std::env::var("WHY").is_ok() { eprintln!("{away} {lasts} {:?} seed {seed} share {:.2} lost {} {:?} rockets/wing {:?} depot {at:?}", w.land, o.share, o.lost, s.bots.iter().map(|b| if b.b.up { if b.stranded { "stranded" } else if b.dry { "dry" } else { "ok" } } else { b.b.why }).collect::<Vec<_>>(), s.bots.iter().map(|b| (b.b.rockets, b.wing)).collect::<Vec<_>>()); }
    o
}
/// Round and round.
struct Circle { mid: Vec3, r: f64 }
impl crate::sky::Brain for Circle {
    fn think(&mut self, s: &crate::sky::Scene) -> crate::sky::Move {
        let p = s.me.p;
        let d = [p[0] - self.mid[0], 0., p[2] - self.mid[2]];
        let u = unit(d);
        let k = ((len(d) - self.r) / 80.).clamp(-1., 1.);
        let top = [0., 40., 80.].iter().map(|k| s.w.top(p[0] - u[2] * k, p[2] + u[0] * k)).fold(s.w.span().0, f64::max) + 70.; // and never down into the nothing between islands
        let look = unit([-u[2] - k * u[0], ((top - p[1]) * 0.02).clamp(-0.4, 0.5), u[0] - k * u[2]]);
        crate::sky::Move { look: swarm_train::body::avoid(s.w, p, s.me.v, look, true, 0.25), fire: true, hits: vec![], gone: false }
    }
}
