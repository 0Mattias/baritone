//! A sky with any number of bots and other players, over land, with lag. The bots do what the real planner tells them, and it
//! hears only what they do. Players are shown to each other up to a distance over the ground, as the game does it.
use std::collections::{BTreeMap, VecDeque};
use swarm_link::{Act, Down, Order, Saw, State, Up, VERSION, Vec3};
use swarm_pilot::{Fix, air::Rng, geo::*, guard, soar::{self, Me, Soar}, steer};
use swarm_planner::{Note, Planner, Rules};
use swarm_train::{body::{Body, avoid, level}, world::World};

/// What the connection and the server are like.
#[derive(Clone, Copy, Debug)]
pub struct Net { /** How far players are shown, over the ground. */ pub range: f64, /** Round trip in ticks. */ pub ping: i32, /** Chance that a place comes a tick or two late. */ pub shake: f64 }

/// What a client knows of another player, as the fork's SwarmSight has it.
#[derive(Default, Clone)]
struct Sight { seen: VecDeque<(i64, Vec3)> }
impl Sight {
    fn see(&mut self, t: i64, p: Vec3) {
        if let Some((o, q)) = self.seen.back() { if t <= *o || *q == p && t - o < 10 { return; } if t - o > 20 { self.seen.clear(); } }
        self.seen.push_back((t, p));
        if self.seen.len() > 24 { self.seen.pop_front(); }
    }
    fn fix(&self) -> Option<Fix> {
        let (t, p) = *self.seen.back()?;
        let before = self.seen.iter().rev().find(|(o, _)| t - o >= 2).or(self.seen.front()).copied()?;
        let way = sub(p, before.1);
        let (mut path, mut old) = (0., (t, p));
        for s in self.seen.iter().rev() { if t - s.0 > 8 { break; } path += len(sub(old.1, s.1)); old = *s; }
        let n = t - old.0;
        Some(Fix { at: p, vel: if n > 0 && len(way) > 1e-6 { mul(way, path / n as f64 / len(way)) } else { [0.; 3] }, t })
    }
    fn steady(&self) -> Option<Fix> {
        let (t, p) = *self.seen.back()?;
        let (o, q) = *self.seen.iter().find(|(o, _)| t - o <= 30)?;
        Some(Fix { at: p, vel: if t > o { mul(sub(p, q), 1. / (t - o) as f64) } else { [0.; 3] }, t })
    }
}

pub struct Bot {
    pub name: String, pub b: Body,
    /// Durability left, and how many ticks a point of it lasts.
    pub wing: i32, pub lasts: i32, used: i32,
    /// On the ground, for good or for as long as there is no order, and until when it is busy there.
    pub down: bool, busy: i64, pub have: Option<Order>,
    own: i64, sights: BTreeMap<String, Sight>, mail: VecDeque<(i64, usize, Vec3)>, past: VecDeque<Vec3>, wait: i32, held: Option<(i64, soar::Step)>,
    /// Came down somewhere else than at the supplies, or fell because nothing was left.
    pub stranded: bool, pub dry: bool,
}

/// Somebody who isn't a bot.
pub struct Soul { pub name: String, pub b: Body, pub brain: Box<dyn Brain + Send>, past: VecDeque<Vec3>, safe: i32, swing: i32, pub hits: u32, /** Left the server, or was driven off. */ pub gone: bool, /** Sits on the ground. */ pub sits: bool, /** Hits that a bot landed on it. */ pub first: Option<i64> }

/// What somebody sees of the others when he decides, a little late.
pub struct Scene<'a> { pub t: i64, pub me: &'a Body, pub hits: u32, /** The bots, far away when dead. */ pub bots: &'a [Fix], pub souls: &'a [(String, Fix)], pub w: &'a World, pub range: f64 }
pub struct Move { pub look: Vec3, pub fire: bool, /** Whom he would hit if they come into reach: names. */ pub hits: Vec<String>, pub gone: bool }
pub trait Brain { fn think(&mut self, s: &Scene) -> Move; }

/// Something that happened.
#[derive(Clone, Debug, PartialEq)]
pub enum Event { Touch { bot: String, other: String }, Struck { other: String, by: String, bot: bool }, Died { who: String, why: &'static str }, Say(String) }

const REACH: f64 = 3.3;
/// Everybody has the same sword, and some armor.
const BLOW: f64 = 5.;

pub struct Sky<'a> { pub w: &'a World, pub net: Net, pub t: i64, pub g: Rng, pub bots: Vec<Bot>, pub souls: Vec<Soul>, pub planner: Planner, pub soar: Option<Soar>, /** Where bots can fill up, and with how much. */ pub depot: Option<(Vec3, i32, i32)>, downs: VecDeque<(i64, Order)>, pushes: Vec<(i64, bool, usize, Vec3)>, pub react: usize, /** Nobody who isn't a bot is shown to the bots. */ pub blind: bool, pub can: Vec<String>, pub log: Option<Vec<String>> }

const PAST: usize = 30;

impl<'a> Sky<'a> {
    pub fn new(w: &'a World, net: Net, rules: Rules, seed: u64) -> Sky<'a> {
        Sky { w, net, t: 0, g: Rng::new(seed), bots: vec![], souls: vec![], planner: Planner::new(rules), soar: Some(Soar::default()), depot: None, downs: VecDeque::new(), pushes: vec![], react: 4, blind: false, can: ["fly", "meet", "glide", "land", "soar", "sweep", "refill", "guard", "hurt"].map(String::from).into(), log: None }
    }
    /// A place in the air above the ground here, clear of everything.
    pub fn free(&self, x: f64, z: f64, over: f64) -> Vec3 {
        let mut p = [x, self.w.top(x, z) + over, z];
        for _ in 0..200 { p[1] = p[1].min(self.w.under(p[0], p[2]) - 6.); if !self.w.touches(p, [0.; 3], 2.) { break; } p[0] += 7.; p[1] = self.w.top(p[0], p[2]) + over; }
        p
    }
    pub fn add_bot(&mut self, p: Vec3, v: Vec3) -> usize {
        let i = self.bots.len();
        let name = format!("bot{}", i + 1);
        let b = Body::new(p, v, &mut self.g);
        let own = (self.net.ping / 2) as i64 + self.g.below(2) as i64;
        self.bots.push(Bot { name: name.clone(), past: (0..PAST).map(|_| p).collect(), b, wing: 432, lasts: 20, used: 0, down: false, busy: 0, have: None, own, sights: BTreeMap::new(), mail: VecDeque::new(), wait: 0, held: None, stranded: false, dry: false });
        let _ = self.planner.hear(Up::Hello { v: VERSION, bot: name.clone(), name, can: self.can.clone() }, self.t);
        i
    }
    pub fn add_soul(&mut self, name: &str, p: Vec3, v: Vec3, brain: Box<dyn Brain + Send>) -> usize {
        let b = Body::new(p, v, &mut self.g);
        self.souls.push(Soul { name: name.into(), past: (0..PAST).map(|_| p).collect(), b, brain, safe: 0, swing: 0, hits: 0, gone: false, sits: false, first: None });
        self.souls.len() - 1
    }
    fn far(a: Vec3, b: Vec3) -> f64 { (a[0] - b[0]).hypot(a[2] - b[2]) }
    pub fn seen(&self, i: usize) -> bool { let s = &self.souls[i]; self.bots.iter().any(|b| b.b.up && Self::far(b.b.p, s.b.p) <= self.net.range) }

    pub fn tick(&mut self) -> Vec<Event> {
        let mut ev = vec![];
        self.others(&mut ev);
        self.tell();
        self.plan(&mut ev);
        for i in 0..self.bots.len() { self.fly(i, &mut ev); }
        self.t += 1;
        ev
    }

    /// Everybody who isn't a bot.
    fn others(&mut self, ev: &mut Vec<Event>) {
        let t = self.t;
        let lag = self.react + self.net.ping as usize / 2;
        let old = |p: &VecDeque<Vec3>| { let k = PAST - 1 - lag; Fix { at: p[k], vel: mul(sub(p[k], p[k - 2]), 0.5), t: t - lag as i64 } };
        let bots: Vec<Fix> = self.bots.iter().map(|b| if b.b.up && !b.down { old(&b.past) } else { Fix { at: [1e7, 100., 1e7], vel: [0.; 3], t } }).collect();
        let souls: Vec<(String, Fix)> = self.souls.iter().filter(|s| !s.gone && s.b.up).map(|s| (s.name.clone(), old(&s.past))).collect();
        self.pushes.retain(|(at, bot, i, p)| { if *at <= t { let x = if *bot { &mut self.bots[*i].b } else { &mut self.souls[*i].b }; for a in [0, 2] { x.v[a] = x.v[a] / 2. + p[a] * 0.4; } } *at > t });
        let mut blows: Vec<(usize, String)> = vec![];
        for i in 0..self.souls.len() {
            let s = &mut self.souls[i];
            if s.gone || !s.b.up { continue; }
            s.safe -= 1; s.swing -= 1;
            if !s.sits {
                let rest: Vec<(String, Fix)> = souls.iter().filter(|x| x.0 != s.name).cloned().collect();
                let m = s.brain.think(&Scene { t, me: &s.b, hits: s.hits, bots: &bots, souls: &rest, w: self.w, range: self.net.range });
                s.b.rockets = 256;
                s.b.tick(self.w, m.look, m.fire, self.net.ping, &mut self.g);
                if m.gone { s.gone = true; }
                if s.swing <= 0 { for h in m.hits { blows.push((i, h)); } }
                if !s.b.up { ev.push(Event::Died { who: s.name.clone(), why: s.b.why }); }
            }
            s.past.push_back(s.b.p); s.past.pop_front();
        }
        // Their hits. Judged by where the one who hits saw the other, and by where that one is.
        let late = 1 + self.net.ping as usize / 2;
        for (i, whom) in blows {
            if self.souls[i].swing > 0 { continue; }
            let (me, by, fallen) = (self.souls[i].b.p, self.souls[i].name.clone(), self.souls[i].b.fallen);
            let ok = |past: &VecDeque<Vec3>, p: Vec3| len(sub(past[PAST - 1 - late], me)) <= REACH && len(sub(p, me)) <= 6.3;
            // From a long dive it is a mace, and that is far worse.
            let blow = if fallen > 12. { 2. * BLOW } else { BLOW };
            if let Some(k) = self.bots.iter().position(|b| b.name == whom && b.b.up && !b.down && ok(&b.past, b.b.p)) {
                self.souls[i].swing = 13;
                let b = &mut self.bots[k];
                b.b.hurt(blow, "struck");
                self.pushes.push((t + 2, true, k, unit([b.b.p[0] - me[0], 0., b.b.p[2] - me[2]])));
                if !b.b.up { let _ = self.planner.hear(Up::Bye { bot: b.name.clone(), t, why: "died".into() }, t); ev.push(Event::Died { who: b.name.clone(), why: "struck" }); }
                self.hurt(&whom, &by, ev, true);
            } else if let Some(k) = self.souls.iter().position(|s| s.name == whom && s.b.up && !s.gone && s.safe <= 0 && ok(&s.past, s.b.p)) {
                self.souls[i].swing = 13;
                let s = &mut self.souls[k];
                s.safe = 10; s.hits += 1;
                s.b.hurt(blow, "struck");
                self.pushes.push((t + 2, false, k, unit([s.b.p[0] - me[0], 0., s.b.p[2] - me[2]])));
                if !s.b.up { ev.push(Event::Died { who: whom.clone(), why: "struck" }); }
                self.hurt(&whom, &by, ev, false);
            }
        }
    }

    /// The game tells everybody nearby who was hurt by whom.
    fn hurt(&mut self, other: &str, by: &str, ev: &mut Vec<Event>, bot: bool) {
        ev.push(Event::Struck { other: other.into(), by: by.into(), bot });
        let at = self.souls.iter().find(|s| s.name == by).map_or([0.; 3], |s| s.b.p);
        for b in self.bots.iter().filter(|b| b.b.up && Self::far(b.b.p, at) <= self.net.range) { let _ = self.planner.hear(Up::Hurt { bot: b.name.clone(), t: self.t, other: other.into(), by: by.into() }, self.t); }
    }

    /// What the bots see and say.
    fn tell(&mut self) {
        let t = self.t;
        let at: Vec<(Vec3, bool)> = self.bots.iter().map(|b| (b.b.p, b.b.up)).chain(self.souls.iter().map(|s| (s.b.p, s.b.up && !s.gone))).collect();
        let names: Vec<String> = self.bots.iter().map(|b| b.name.clone()).chain(self.souls.iter().map(|s| s.name.clone())).collect();
        let n = self.bots.len();
        for i in 0..n {
            let b = &mut self.bots[i];
            if !b.b.up { continue; }
            for (k, (p, up)) in at.iter().enumerate() {
                // About six places in ten come a tick after the last, and the others two. Of other bots a few will do.
                if k == i || !up || Self::far(*p, b.b.p) > self.net.range || k >= n && self.blind || k < n && t % 20 != 0 { continue; }
                if self.g.unit() < 0.75 { let late = b.own + if self.g.unit() < self.net.shake { 1 + self.g.below(2) as i64 } else { 0 }; b.mail.push_back((t + late, k, *p)); }
            }
            let mut news = vec![];
            b.mail.retain(|(when, k, p)| { if *when <= t { b.sights.entry(names[*k].clone()).or_default().see(t - b.own, *p); news.push(*k); } *when > t });
            if t & 1 == 0 {
                for (n, s) in &b.sights { if let Some((when, p)) = s.seen.back() && t - when < 6 { let _ = self.planner.hear(Up::Saw(Saw { bot: b.name.clone(), t: *when, other: n.clone(), p: *p, gliding: true }), t); } }
                let _ = self.planner.hear(Up::State(State { bot: b.name.clone(), t, p: b.b.p, v: b.b.v, look: None, hp: b.b.hp as f32, gliding: !b.down, rockets: b.b.rockets.max(0) as u32, wing: b.wing.max(0) as u32, order: b.have.as_ref().map_or(0, |o| o.n), trip: None }), t);
            }
        }
    }

    fn plan(&mut self, ev: &mut Vec<Event>) {
        let t = self.t;
        let (d, notes) = self.planner.tick(t);
        for d in d { if let Down::Order(o) = d { if let Some(l) = &mut self.log { l.push(serde_json::to_string(&o).expect("plain data")); } self.downs.push_back((t + 1 + (self.net.ping / 2) as i64, o)); } }
        while self.downs.front().is_some_and(|(at, _)| *at <= t) { let (_, o) = self.downs.pop_front().expect("checked"); if let Some(b) = self.bots.iter_mut().find(|b| b.name == o.bot) { b.have = Some(o); } }
        for n in notes { match n { Note::Stage { stage, .. } => ev.push(Event::Say(stage.text().into())), Note::Work { bot, text } if text.starts_with("taking over") => ev.push(Event::Say(format!("{bot} is {text}"))), _ => {} } }
    }

    /// One bot, for one tick: what the fork's SwarmBot does.
    fn fly(&mut self, i: usize, ev: &mut Vec<Event>) {
        let (w, t) = (self.w, self.t);
        let x = &mut self.bots[i];
        if !x.b.up { x.past.push_back(x.b.p); x.past.pop_front(); return; }
        let act = x.have.as_ref().map(|o| if t <= o.until { o.act.clone() } else { Act::Land }).unwrap_or(Act::Land);
        if x.down {
            x.past.push_back(x.b.p); x.past.pop_front();
            match act {
                Act::Refill { at, rockets, wing, .. } => {
                    // It takes a while to walk to the chest, look for things and put an elytra on.
                    if Self::far(x.b.p, at) < 24. && t >= x.busy { if x.busy == 0 { x.busy = t + 200; } else if let Some((_, r, d)) = self.depot { x.b.rockets = (rockets as i32).min(r); x.wing = (wing as i32).min(d).max(x.wing); x.b.hp = 20.; } }
                }
                Act::Land => {}
                _ if x.b.rockets > 0 && x.wing > 1 => { x.down = false; x.busy = 0; let p = [x.b.p[0], w.top(x.b.p[0], x.b.p[2]) + 2.5, x.b.p[2]]; let mut v = act_way(&act, x.b.p, t); v[1] = 0.8; x.b.p = p; x.b.v = mul(unit(v), 0.8); x.b.fallen = 0.; }
                _ => {}
            }
            return;
        }
        x.used += 1;
        if x.used >= x.lasts { x.used = 0; x.wing -= 1; }
        let glides = x.wing > 1;
        let (p, v) = (x.b.p, x.b.v);
        let over = p[1] - w.top(p[0], p[2]);
        let boosted = x.b.burn > 0 || x.b.lag > 0;
        let level_way = [v[0], 0., v[2]];
        let slow = v[0].hypot(v[2]) < 0.9;
        // Landing has its own code and its own tests in the fork. Here it is a slow circle down, and done 14 blocks over the ground.
        let spiral = |to: Option<Vec3>| -> (Vec3, bool) {
            let c = to.unwrap_or(p);
            let r = [c[0] - p[0], 0., c[2] - p[2]];
            let l = r[0].hypot(r[2]);
            let way = if to.is_some() && l > 20. { unit(r) } else { let a = unit(level_way); let s = 0.12f64; [a[0] * s.cos() - a[2] * s.sin(), 0., a[0] * s.sin() + a[2] * s.cos()] };
            ([way[0], if l > 60. && over < 40. { 0.35 } else if l > 60. { 0. } else { -0.3 }, way[2]], if l > 60. { over < 40. || slow } else { over < 12. && slow && over > 6. })
        };
        let mut meets: Vec<String> = vec![];
        let (look, fire) = match &act {
            Act::Land => { x.held = None; if over < 14. { x.down = true; } spiral(None) }
            Act::Refill { at, .. } => { x.held = None; 
                // Coming down on a ledge or an island is the landing code's job, and it has its own tests in the fork. Whoever
                // gets this near is taken as landed, ten seconds later.
                if Self::far(p, *at) < 40. { x.down = true; x.b.p = *at; x.busy = t + 400; }
                // The way there is that of Baritone's pathfinder, which goes round an island and not up against its underside. Here
                // whoever is lower than the chest climbs first, and well away from it.
                let r = [at[0] - p[0], 0., at[2] - p[2]];
                if p[1] < at[1] + 10. { let out = if len(r) > 150. { 1. } else { -1. }; let u = if len(r) > 1. { unit(r) } else { [1., 0., 0.] }; ([u[0] * out, 0.6, u[2] * out], true) } else { spiral(Some(*at)) }
            }
            a => {
                let sight = if let Act::Meet { other, .. } = a { meets.push(other.clone()); x.sights.get(other) } else { None };
                let eye = sight.and_then(|s| s.fix()).map(|f| if self.soar.is_some() { soar::lost(f, t) } else { f });
                let steady = sight.and_then(|s| s.steady()).map(|f| soar::lost(f, t));
                let waiting = matches!(a, Act::Fly { vel, .. } if len(*vel) < 0.3);
                if let Some(h) = self.soar.as_ref().filter(|_| matches!(a, Act::Meet { .. } | Act::Sweep { .. })) {
                    let below = w.top(p[0], p[2]).max(w.top(p[0] + v[0] * 12., p[2] + v[2] * 12.));
                    let me = Me { at: p, vel: v, burning: boosted, ground: p[1] - below, room: w.under(p[0], p[2]) - p[1] };
                    let far = eye.is_none_or(|f| len(sub(f.at, p)) > 70.);
                    let m = if let Some((_, m)) = x.held.filter(|(at, _)| far && t - at < 3) { Some(m) } else { let m = soar::steer(&me, a, eye, steady, t, h); x.held = m.map(|m| (t, m)); m };
                    m.map_or((level_way, slow), |m| (m.look, !m.coast))
                } else if let Act::Guard { other, foes, .. } = a {
                    x.held = None;
                    meets.extend(foes.iter().cloned());
                    let me = Me { at: p, vel: v, burning: boosted, ground: over, room: w.under(p[0], p[2]) - p[1] };
                    let eyes: Vec<Option<Fix>> = foes.iter().map(|n| x.sights.get(n)?.fix()).collect();
                    let m = guard::steer(&me, a, x.sights.get(other).and_then(|s| s.fix()), &eyes, t, &Soar::default()).expect("a guard");
                    (m.look, !m.coast)
                } else {
                    x.held = None;
                    match steer(p, a, eye, t) { Some(l) => (l, !waiting || slow), None => (level_way, slow) }
                }
            }
        };
        if x.down { x.b.v = [0.; 3]; if self.depot.is_some_and(|(d, _, _)| Self::far(x.b.p, d) > 32.) || self.depot.is_none() { x.stranded = true; } return; }
        let burning = boosted || fire;
        let look = level(w, &x.b, unit(look), burning);
        let look = avoid(w, p, v, look, burning, 0.3);
        // A bot with a dead elytra falls.
        if glides { x.b.tick(w, look, fire, self.net.ping, &mut self.g); } else { x.dry = true; x.b.hurt(20., "elytra gone"); }
        if x.b.rockets == 0 { x.dry = true; }
        if !x.b.up { let _ = self.planner.hear(Up::Bye { bot: x.name.clone(), t, why: "died".into() }, t); ev.push(Event::Died { who: x.name.clone(), why: x.b.why }); }
        x.past.push_back(x.b.p); x.past.pop_front();
        x.wait = (x.wait - 1).max(0);
        // The nearest of those it may hit.
        let Some((whom, seen)) = meets.into_iter().filter_map(|n| { let p = x.sights.get(&n)?.seen.back()?.1; Some((n, p)) }).min_by(|a, b| len(sub(a.1, x.b.p)).total_cmp(&len(sub(b.1, x.b.p)))) else { return };
        if x.b.up && x.wait == 0 && len(sub(seen, x.b.p)) <= REACH {
            let (me, name) = (x.b.p, x.name.clone());
            let Some(k) = self.souls.iter().position(|s| s.name == whom && s.b.up && !s.gone) else { return };
            let s = &mut self.souls[k];
            if len(sub(s.b.p, me)) <= 6.3 && s.safe <= 0 {
                self.bots[i].wait = 13;
                s.safe = 10; s.hits += 1; s.first = s.first.or(Some(t));
                s.b.hurt(BLOW, "struck");
                self.pushes.push((t + 2, false, k, unit([s.b.p[0] - me[0], 0., s.b.p[2] - me[2]])));
                if !s.b.up { ev.push(Event::Died { who: whom.clone(), why: "struck" }); }
                let _ = self.planner.hear(Up::Touch { bot: name.clone(), t, other: whom.clone() }, t);
                ev.push(Event::Touch { bot: name, other: whom });
            } else { self.bots[i].wait = 5; }
        }
    }
}

/// Roughly where an order leads, to take off that way.
fn act_way(a: &Act, me: Vec3, t: i64) -> Vec3 {
    match a { Act::Fly { at, vel, from } | Act::Sweep { at, vel, from } | Act::Meet { at, vel, from, .. } | Act::Guard { at, vel, from, .. } => { let d = sub(add(*at, mul(*vel, (t - from) as f64)), me); let u = unit([d[0], 0., d[2]]); [u[0], 0., u[2]] } _ => [1., 0., 0.] }
}
