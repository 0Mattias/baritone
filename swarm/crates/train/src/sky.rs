//! One fight, over land, with lag. The bots are told what to do by the real planner.
use crate::{body::{Body, avoid, level}, mind::{Kind, Mind}, world::World};
use std::collections::VecDeque;
use std::f64::consts::{PI, TAU};
use swarm_link::{Act, Down, Order, Saw, State, Up, VERSION, Vec3};
use swarm_pilot::{Fix, air::Rng, geo::*, runner::Eyes, soar::{self, Me, Soar}, steer};
use swarm_planner::{Note, Planner, Rules, intercept::{Intercept, Settings, cover}};

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Start { /** Round it already, 80 blocks off. */ Ring, /** Together, 600 blocks ahead on its route. */ Camp, /** Spread out round a point on its route. */ Posts, /** Together behind it, 120 to 200 blocks. */ Tail }

#[derive(Clone, Debug)]
pub struct Setup {
    pub n: usize, pub start: Start, pub kind: Kind, pub eyes: Eyes,
    /// How far players are shown to each other. The same for both sides, unless `blind` makes the runner notice less.
    pub range: f64, pub sight: f64,
    /// Round trip to the server in ticks: how late a firework begins, and with half of it how old every place is.
    pub ping: i32,
    /// Chance that a place comes a tick or two late.
    pub shake: f64,
    /// Ticks until the runner reacts to what it sees.
    pub react: usize,
    /// It hits whoever comes into its reach.
    pub fights: bool,
    pub ticks: i64,
}

#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct Outcome {
    pub first: Option<i64>, pub third: Option<i64>,
    /// It had a bot on every side, none further than 220 blocks.
    pub round: Option<i64>,
    pub lost: u32, /** Of those, not by the runner's hand. */ pub fell: u32, pub walls: u32, pub hurt: f64, pub crashed: bool, pub fled: bool, pub ended: i64, pub rockets: f64,
}

/// What a bot does by itself, and what the planner is told to do.
#[derive(Clone, Debug)]
pub struct Plan { pub set: Settings, pub rules: Rules, /** Starts over when the planner gives up. */ pub again: bool, /** Flies with height, by these numbers. */ pub soar: Option<Soar>, /** Bots that wait for somebody wait this much higher, where there is sky. */ pub perch: f64 }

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
}

impl Sight {
    /// The movement over up to a second and a half.
    fn steady(&self) -> Option<Fix> {
        let (t, p) = *self.seen.back()?;
        let (o, q) = *self.seen.iter().find(|(o, _)| t - o <= 30)?;
        Some(Fix { at: p, vel: if t > o { mul(sub(p, q), 1. / (t - o) as f64) } else { [0.; 3] }, t })
    }
}

pub struct Frame { pub runner: (Vec3, Vec3, f64, bool), pub bots: Vec<(Vec3, Vec3, bool, bool)>, pub hits: u32, pub stage: String }

const RUNNER: &str = "runner";
fn name(i: usize) -> String { format!("bot{}", i + 1) }
fn number(s: &str) -> usize { s[3..].parse::<usize>().expect("a name from here") - 1 }

pub fn fight(s: &Setup, plan: &Plan, w: &World, seed: u64, ways: &[Vec3], mut film: Option<&mut Vec<Frame>>) -> Outcome {
    let g = &mut Rng::new(seed);
    let (floor, roof) = w.span();
    let spot = [g.range(0., 2048.), 0., g.range(0., 2048.)];
    let base = if w.open() { 60. } else { 0. };
    // Up from the ground until there is room.
    let free = |mut p: Vec3| { p[1] = (w.top(p[0], p[2]) + base).max(p[1]).min(w.under(p[0], p[2]) - 6.); let mut k = 0; while w.touches(p, [0.; 3], 2.) && k < 60 { p[0] += 7.; p[1] = (w.top(p[0], p[2]) + if w.open() { 40. } else { 12. }).max(p[1].min(w.under(p[0], p[2]) - 6.)).min(w.under(p[0], p[2]) - 4.); k += 1; } p };
    let mid = if w.open() { w.low + base } else { (floor + roof) / 2. };
    let mut e = Body::new(free([spot[0], mid, spot[2]]), [1.68, 0., 0.], g);
    let phase = g.range(0., TAU);
    let mut b: Vec<Body> = (0..s.n).map(|i| {
        let (f, n) = (i as f64, s.n as f64);
        let d = match s.start {
            Start::Ring => { let a = phase + f * TAU / n; [80. * a.cos(), 0., 80. * a.sin()] }
            Start::Camp => [600. + 12. * (f - (n - 1.) / 2.), 0., 0.],
            Start::Posts => { let a = PI + (f + 0.5) * TAU / n; [1000. + 480. * a.cos(), 0., 480. * a.sin()] }
            Start::Tail => [-120. - g.range(0., 80.), 0., (f - (n - 1.) / 2.) * 25.],
        };
        let at = add(add(e.p, d), [g.range(-6., 6.), g.range(-6., 6.), g.range(-6., 6.)]);
        let mut p = free(at);
        if w.open() && matches!(s.start, Start::Camp | Start::Posts) { p[1] += plan.perch; }
        Body::new(p, mul(unit([e.p[0] - p[0], 0., e.p[2] - p[2]]), 1.68), g)
    }).collect();
    let mut mind = Mind::new(s.kind, s.eyes, s.sight.min(s.range), if matches!(s.start, Start::Camp | Start::Posts) { 20. } else { 0. }, seed);
    let mut planner = Planner::new(plan.rules.clone());
    let mut job = planner.add(Intercept::new(plan.set.clone()));
    let mut downs: VecDeque<(i64, Order)> = VecDeque::new();
    let mut have: Vec<Option<Order>> = vec![None; s.n];
    let mut sights = vec![Sight::default(); s.n];
    // What is on its way to each client: when it comes, and the place.
    let mut mail: Vec<VecDeque<(i64, Vec3)>> = vec![VecDeque::new(); s.n];
    let own: Vec<i64> = (0..s.n).map(|_| (s.ping / 2) as i64 + g.below(2) as i64).collect();
    let mut past: Vec<VecDeque<Vec3>> = b.iter().map(|x| (0..24).map(|_| x.p).collect()).collect();
    let (mut wait, mut swing, mut safe, mut hits) = (vec![0i32; s.n], 0i32, 0i32, 0u32);
    let mut held: Vec<Option<(i64, soar::Step)>> = vec![None; s.n];
    let mut pushes: Vec<(i64, Option<usize>, Vec3)> = vec![];
    let mut out = Outcome::default();
    let mut unseen = 0;
    let mut pearl: Option<(Vec3, Vec3)> = None;
    let mut stage = String::new();
    for i in 0..s.n { let _ = planner.hear(Up::Hello { v: VERSION, bot: name(i), name: name(i), can: if plan.soar.is_some() { ["fly", "meet", "glide", "land", "soar"].map(String::from).into() } else { vec![] } }, -12); }

    for t in -12..s.ticks {
        if t >= 0 {
            out.ended = t;
            // The runner.
            let lag = s.react + (s.ping / 2) as usize;
            let bots: Vec<Fix> = past.iter().zip(&b).map(|(x, y)| { let k = x.len() - 1 - lag; if y.up { Fix { at: x[k], vel: mul(sub(x[k], x[k - 2]), 0.5), t: t - lag as i64 } } else { Fix { at: [1e7, 100., 1e7], vel: [0.; 3], t } } }).collect();
            let m = mind.fly(t, &e, &bots, ways, w);
            pushes.retain(|(at, who, p)| { if *at <= t { let x = if let Some(i) = who { &mut b[*i] } else { &mut e }; x.v[0] = x.v[0] / 2. + p[0] * 0.4; x.v[2] = x.v[2] / 2. + p[2] * 0.4; } *at > t });
            if m.pearl { pearl = Some((e.p, add(mul(m.look, 1.5), e.v))); }
            e.tick(w, m.look, m.fire, s.ping, g);
            if let Some((p, v)) = pearl.as_mut() {
                let (q, left) = w.slide(*p, *v);
                if left != *v {
                    // It lands there, stands for a moment, and takes off again.
                    if q[1] > w.lava + 1. && q[1] > -50. { e.p = add(q, [0., 1., 0.]); e.v = [0., 0.42, 0.]; e.burn = 0; e.wait = 6; e.fallen = 0.; e.hurt(5., "pearl"); }
                    pearl = None;
                } else { *p = q; *v = [v[0] * 0.99, v[1] * 0.99 - 0.03, v[2] * 0.99]; if p[1] < -60. { pearl = None; } }
            }
            if !e.up { out.crashed = true; break; }
        }

        // What the bots see and tell.
        for i in (0..s.n).filter(|i| b[*i].up) {
            // About six places in ten come a tick after the last, and the others two.
            if len(sub(e.p, b[i].p)) <= s.range && (t < 0 || g.unit() < 0.75) { let late = own[i] + if g.unit() < s.shake { 1 + g.below(2) as i64 } else { 0 }; mail[i].push_back((t + late, if t < 0 { sub(e.p, mul(e.v, -t as f64)) } else { e.p })); }
            while mail[i].front().is_some_and(|(at, _)| *at <= t) { let (_, p) = mail[i].pop_front().expect("checked"); sights[i].see(t - own[i], p); }
            if t & 1 == 0 {
                if let Some((at, p)) = sights[i].seen.back() && t - at < 6 { let _ = planner.hear(Up::Saw(Saw { bot: name(i), t: *at, other: RUNNER.into(), p: *p, gliding: true }), t); }
                let x = &b[i];
                let _ = planner.hear(Up::State(State { bot: name(i), t, p: x.p, v: x.v, look: None, hp: x.hp as f32, gliding: true, rockets: x.rockets as u32, wing: 432, order: have[i].as_ref().map_or(0, |o| o.n), trip: None, fit: None }), t);
            }
        }
        let (d, notes) = planner.tick(t);
        for d in d { if let Down::Order(o) = d { downs.push_back((t + 1 + (s.ping / 2) as i64, o)); } }
        while downs.front().is_some_and(|(at, _)| *at <= t) { let (_, o) = downs.pop_front().expect("checked"); let i = number(&o.bot); have[i] = Some(o); }
        for n in notes { if let Note::Stage { stage: st, .. } = n { stage = st.text().into(); } }
        if planner.stage(job).is_none_or(|x| x.over()) {
            if hits > 0 && out.third.is_some() || !plan.again { if t > 0 && b.iter().enumerate().all(|(i, x)| !x.up || have[i].as_ref().is_some_and(|o| matches!(o.act, Act::Land))) { break; } }
            else { job = planner.add(Intercept::new(plan.set.clone())); }
        }
        if t < 0 { continue; }

        // The bots.
        for i in 0..s.n {
            if !b[i].up { past[i].push_back(b[i].p); past[i].pop_front(); continue; }
            let order = have[i].as_ref().filter(|o| t <= o.until);
            let eye = sights[i].fix().map(|f| if plan.soar.is_some() { soar::lost(f, t) } else { f });
            let boosted = b[i].burn > 0 || b[i].lag > 0;
            let (look, fire, meets) = match order {
                Some(o) => {
                    let eye = eye.filter(|_| matches!(o.act, Act::Meet { .. }));
                    if let Some(h) = plan.soar.as_ref().filter(|_| matches!(o.act, Act::Meet { .. })) {
                        let (p, v) = (b[i].p, b[i].v);
                        let below = w.top(p[0], p[2]).max(w.top(p[0] + v[0] * 12., p[2] + v[2] * 12.));
                        let me = Me { at: p, vel: v, burning: boosted, ground: p[1] - below, room: w.under(p[0], p[2]) - p[1] };
                        // Far off, a new thought every third tick will do. It only makes this program quicker.
                        let far = eye.is_none_or(|f| len(sub(f.at, p)) > 70.);
                        let m = if let Some((at, m)) = held[i].filter(|(at, _)| far && t - at < 3) { held[i] = Some((at, m)); Some(m) } else { let m = soar::steer(&me, &o.act, eye, sights[i].steady().map(|f| soar::lost(f, t)), t, h); held[i] = m.map(|m| (t, m)); m };
                        if let Some(m) = m { (m.look, !m.coast, true) } else { ([v[0], 0., v[2]], v[0].hypot(v[2]) < 0.9, false) }
                    } else {
                    let waiting = matches!(o.act, Act::Fly { vel, .. } if len(vel) < 0.3);
                    match steer(b[i].p, &o.act, eye, t) {
                        Some(l) => (l, !waiting || b[i].v[0].hypot(b[i].v[2]) < 0.9, matches!(o.act, Act::Meet { .. })),
                        None => ([b[i].v[0], 0., b[i].v[2]], b[i].v[0].hypot(b[i].v[2]) < 0.9, false),
                    }}
                }
                None => ([b[i].v[0], 0., b[i].v[2]], b[i].v[0].hypot(b[i].v[2]) < 0.9, false),
            };
            let burning = boosted || fire;
            let look = level(w, &b[i], unit(look), burning);
            let look = avoid(w, b[i].p, b[i].v, look, burning, 0.3);
            b[i].tick(w, look, fire, s.ping, g);
            if !b[i].up { let _ = planner.hear(Up::Bye { bot: name(i), t, why: "died".into() }, t); }
            past[i].push_back(b[i].p); past[i].pop_front();
            wait[i] = (wait[i] - 1).max(0);
            let seen = sights[i].seen.back().map_or([1e7; 3], |x| x.1);
            if meets && b[i].up && wait[i] == 0 && len(sub(seen, b[i].p)) <= 3.3 {
                if len(sub(e.p, b[i].p)) <= 6.3 && safe <= 0 {
                    (wait[i], safe) = (13, 10); hits += 1; e.hp -= 3.5;
                    pushes.push((t + 2, None, unit([e.p[0] - b[i].p[0], 0., e.p[2] - b[i].p[2]])));
                    let _ = planner.hear(Up::Touch { bot: name(i), t, other: RUNNER.into() }, t);
                    out.first = out.first.or(Some(t));
                    if hits == 3 { out.third = Some(t); }
                } else { wait[i] = 5; }
            }
        }
        safe -= 1; swing -= 1;
        // It hits back.
        if s.fights && swing <= 0 {
            let lag = 1 + s.ping as usize / 2;
            if let Some(i) = (0..s.n).filter(|i| b[*i].up && len(sub(past[*i][past[*i].len() - 1 - lag], e.p)) <= 3.3 && len(sub(b[*i].p, e.p)) <= 6.3).min_by(|x, y| len(sub(b[*x].p, e.p)).total_cmp(&len(sub(b[*y].p, e.p)))) {
                swing = 13;
                // From a dive it is a mace, and nobody lives through that.
                b[i].hurt(if s.kind == Kind::Kite && e.fallen > 8. { 20. } else { 6. }, "struck");
                pushes.push((t + 2, Some(i), unit([b[i].p[0] - e.p[0], 0., b[i].p[2] - e.p[2]])));
                if !b[i].up { let _ = planner.hear(Up::Bye { bot: name(i), t, why: "died".into() }, t); }
            }
        }
        let up: Vec<Vec3> = b.iter().filter(|x| x.up).map(|x| x.p).collect();
        if out.round.is_none() && up.len() > 2 && up.iter().all(|p| len(sub(*p, e.p)) < 220.) && cover(&up, e.p, true) > 0.25 { out.round = Some(t); }
        if let Some(f) = film.as_deref_mut() { f.push(Frame { runner: (e.p, e.look, e.hp, e.burn > 0), bots: b.iter().map(|x| (x.p, x.look, x.burn > 0, x.up)).collect(), hits, stage: stage.clone() }); }
        if out.third.is_some() || up.is_empty() { break; }
        unseen = if up.iter().all(|p| len(sub(*p, e.p)) > s.range) && t > 700 { unseen + 1 } else { 0 };
        if unseen > 200 { out.fled = true; break; }
    }
    out.lost = b.iter().filter(|x| !x.up).count() as u32;
    out.fell = b.iter().filter(|x| !x.up && x.why != "struck").count() as u32;
    if crate::env("WHY", 0.) > 0. { for x in b.iter().filter(|x| !x.up && x.why != "struck") { eprintln!("{} | {} {:?} {} | v {:.2}/{:.2} above ground {:.0} from the runner {:.0} at {}", x.why, s.kind.name(), s.start, w.land.name(), x.v[0].hypot(x.v[2]), x.v[1], x.p[1] - w.top(x.p[0], x.p[2]), len(sub(x.p, e.p)), out.ended); } }
    out.walls = b.iter().map(|x| x.walls).sum();
    out.hurt = b.iter().map(|x| 20. - x.hp.max(0.)).sum();
    out.rockets = b.iter().map(|x| (256 - x.rockets) as f64).sum::<f64>() / s.n as f64;
    out
}
