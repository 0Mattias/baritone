//! Runners that flee the way good players do. Where each way comes from is in RUNNERS.md. `swarm_pilot::runner` has the ten
//! kinds of the first tests, and `Old` flies those.
use crate::{body::{Body, avoid}, world::World};
use std::f64::consts::{PI, TAU};
use swarm_link::Vec3;
use swarm_pilot::{CRUISE, Fix, air::{Rng, boost, glide}, flee::escape, geo::*, runner::{Eyes, Runner as OldRunner, Style}};

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Kind {
    /// The runners of the first tests.
    Old(Style),
    /// Straight away on fireworks, all the time.
    Line,
    /// Climbs on fireworks and dives without, which is a third faster than fireworks alone.
    Swoop,
    /// Climbs away above everybody, and spends the height on a long dive when somebody comes near, or at the top.
    High,
    /// Flees, turns round on a pursuer who is on his own, and dives at him.
    Kite,
    /// Goes for the one who is furthest from the others, hits him, and gets out where he was.
    Split,
    /// Low, along the lowest ground there is: ravines, valleys, between pillars, over lava.
    Hug,
    /// Turns off to one side, waits for them to follow, and goes the other way.
    Feint,
    /// Throws an ender pearl at the ground when somebody is close, and flies on from there.
    Pearl,
    /// Works out what would happen, for about a hundred ways to fly on, and takes the best. Knows the game's flying exactly.
    Smart,
    /// One of the others, by lot, and another after a while.
    Any,
    /// Climbs, dives, snakes and turns off by numbers that a search picked to get away from one plan. See [`TUNED`].
    Tuned([f64; 12]),
}
impl Kind {
    pub fn name(self) -> String { match self { Kind::Old(s) => format!("old {}", s.name()), Kind::Tuned(_) => "tuned".into(), k => format!("{k:?}").to_lowercase() } }
}

/// What the numbers of [`Kind::Tuned`] are, with the least and the most: pitch up and down, how high and how low it goes, how many
/// ticks before somebody arrives it turns off, for whom that comes this near, how much up or down it turns off, whether it does
/// that on fireworks, how near somebody is when it goes down for speed, how wide and how fast it snakes, and for how long it
/// holds on to a turn.
pub const TUNED: [(f64, f64); 12] = [(8., 60.), (15., 70.), (30., 600.), (6., 60.), (3., 30.), (2., 16.), (-1.2, 1.2), (0., 1.), (15., 200.), (0., 1.2), (10., 90.), (1., 25.)];

pub struct Move { pub look: Vec3, pub fire: bool, pub pearl: bool }

pub struct Mind {
    pub kind: Kind, now: Kind, eyes: Eyes, sight: f64, g: Rng, old: OldRunner, known: Vec<i64>, glance: i64, flat: Vec<Vec3>,
    climbing: bool, until: i64, next: i64, way: Vec3, side: f64, prey: Option<usize>, pearls: i64, plan: (i64, Move), head: f64, turn: i64, wander: f64, lean: [f64; 3],
    /// The way it goes while it knows about nobody, in radians.
    pub base: f64,
}

fn tip(way: Vec3, deg: f64) -> Vec3 { let l = way[0].hypot(way[2]).max(1e-9); let (s, c) = deg.to_radians().sin_cos(); [way[0] / l * c, s, way[2] / l * c] }
fn turned(way: Vec3, a: f64) -> Vec3 { let (s, c) = a.sin_cos(); [way[0] * c - way[2] * s, way[1], way[0] * s + way[2] * c] }

impl Mind {
    pub fn new(kind: Kind, eyes: Eyes, sight: f64, wander: f64, seed: u64) -> Mind {
        let mut g = Rng::new(seed ^ 0x51ED);
        let style = if let Kind::Old(s) = kind { s } else { Style::Rule };
        let lean = [g.unit(), g.unit(), g.unit()];
        Mind { kind, now: kind, eyes, sight, old: OldRunner::new(style, eyes, seed), known: vec![], glance: 0, flat: (0..32).map(|i| { let a = i as f64 * TAU / 32.; [a.cos(), 0., a.sin()] }).collect(),
            climbing: false, until: 0, next: 0, way: [1., 0., 0.], side: 1., prey: None, pearls: 0, plan: (i64::MIN, Move { look: [1., 0., 0.], fire: true, pearl: false }), head: 0., turn: 0, wander, lean, base: 0., g }
    }

    /// Whom it knows about, with their numbers. The same rule as `swarm_pilot::runner`.
    fn notices(&mut self, t: i64, me: &Body, bots: &[Fix]) -> Vec<(usize, Fix)> {
        self.known.resize(bots.len(), i64::MIN / 2);
        let glance = self.eyes == Eyes::All || t >= self.glance;
        if glance { let watched = self.known.iter().any(|k| t - k < 200); self.glance = t + if watched { 10 + self.g.below(20) } else { 60 + self.g.below(100) } as i64; }
        let v = me.v;
        bots.iter().enumerate().filter_map(|(i, b)| {
            let d = sub(b.at, me.p);
            let ahead = d[0] * v[0] + d[2] * v[2] > 52f64.to_radians().cos() * d[0].hypot(d[2]) * v[0].hypot(v[2]);
            if len(d) < self.sight && (glance || ahead || len(d) < 40.) { self.known[i] = t; }
            (t - self.known[i] < 40).then_some((i, *b))
        }).collect()
    }

    pub fn fly(&mut self, t: i64, me: &Body, bots: &[Fix], ways: &[Vec3], w: &World) -> Move {
        let (floor, roof) = w.span();
        let old = matches!(self.kind, Kind::Old(_));
        let near = if old { vec![] } else { self.notices(t, me, bots) };
        let boosted = me.burn > 0;
        let step = if old { self.old.fly(t, me.p, me.v, bots, ways, self.sight, floor, roof).map(|s| { self.head = s.look[2].atan2(s.look[0]); Move { look: s.look, fire: !s.coast, pearl: false } }) }
            else if near.is_empty() { None } else { Some(self.flee(t, me, &near, w)) };
        let mut m = step.unwrap_or_else(|| {
            // On its way somewhere. It strays from its route now and then, as people do.
            if self.wander > 0. && t >= self.turn { self.head = self.base + self.g.range(-1., 1.) * self.wander.to_radians(); self.turn = t + 40 + self.g.below(60) as i64; }
            let up = if me.p[1] < w.top(me.p[0], me.p[2]) + 30. { 0.15 } else { 0.03 };
            Move { look: [self.head.cos(), up, self.head.sin()], fire: true, pearl: false }
        });
        m.look = unit(m.look);
        // Nobody turns his view by more than about 60 degrees in a twentieth of a second.
        let c = dot(me.look, m.look).clamp(-1., 1.).acos();
        let most = 60f64.to_radians();
        if c > most { let s = sub(m.look, mul(me.look, dot(me.look, m.look))); let s = if len(s) < 1e-6 { [-me.look[2], 0., me.look[0]] } else { unit(s) }; m.look = unit(add(mul(me.look, most.cos()), mul(s, most.sin()))); }
        m.look = avoid(w, me.p, me.v, m.look, boosted, 0.25);
        m
    }

    /// The level way on which the first of them is latest.
    fn off(&self, me: &Body, near: &[(usize, Fix)], t: i64) -> Vec3 {
        let at: Vec<Vec3> = near.iter().map(|(_, b)| { let mut p = b.on(t + 5); p[1] = me.p[1]; p }).collect();
        let here = add(me.p, mul([me.v[0], 0., me.v[2]], 5.));
        escape([0., 100., 0.], here, [me.v[0], 0., me.v[2]], &at, &self.flat, f64::INFINITY, 0., 1e6).unwrap_or(unit([me.v[0], 0., me.v[2]]))
    }
    /// Square to somebody who is about to arrive.
    fn dodge(&mut self, me: &Body, near: &[(usize, Fix)], t: i64) -> Option<Vec3> {
        let (_, w) = near.iter().filter_map(|(_, b)| {
            let (d, w) = (sub(b.on(t), me.p), sub(b.vel, me.v));
            let c = -dot(d, w) / dot(w, w).max(1e-6);
            (c > 0. && c < 13. && len(add(d, mul(w, c))) < 7.).then_some((c, unit(w)))
        }).min_by(|a, b| a.0.total_cmp(&b.0))?;
        let l = w[0].hypot(w[2]);
        if l < 0.3 { return Some(tip(me.v, 0.)); }
        let s = [-w[2] / l, 0., w[0] / l];
        let s = if dot(s, me.v) < 0. { mul(s, -1.) } else { s };
        Some(unit([s[0], if me.p[1] > 100. { -0.5 } else { 0.3 }, s[2]]))
    }

    /// Up on fireworks and down without them.
    fn swoop(&mut self, me: &Body, way: Vec3, gap: f64, w: &World) -> Move {
        let floor = w.top(me.p[0], me.p[2]).max(w.top(me.p[0] + way[0] * 40., me.p[2] + way[2] * 40.));
        let (h, room) = (me.p[1] - floor, w.under(me.p[0], me.p[2]) - me.p[1]);
        let hi = 90. + 160. * self.lean[0];
        if self.climbing && (h > hi || room < 14. || gap < 45. && h > 35.) { self.climbing = false; }
        if !self.climbing && h < 14. + 10. * self.lean[1] { self.climbing = true; }
        if self.climbing { Move { look: tip(way, 24. + 18. * self.lean[2]), fire: true, pearl: false } } else { Move { look: tip(way, -38.), fire: false, pearl: false } }
    }

    fn flee(&mut self, t: i64, me: &Body, near: &[(usize, Fix)], w: &World) -> Move {
        let on = |b: &Fix| b.on(t);
        let gap = near.iter().map(|(_, b)| len(sub(on(b), me.p))).fold(1e9, f64::min);
        if self.kind == Kind::Any && t >= self.next {
            self.now = [Kind::Line, Kind::Swoop, Kind::Swoop, Kind::High, Kind::Kite, Kind::Split, Kind::Hug, Kind::Feint][self.g.below(8) as usize];
            self.next = t + 80 + self.g.below(160) as i64;
        }
        let way = self.off(me, near, t);
        let floor = w.top(me.p[0], me.p[2]);
        let h = me.p[1] - floor;
        let go = |look: Vec3| Move { look, fire: true, pearl: false };
        if let Kind::Tuned(d) = self.now {
            if t < self.until { return Move { look: self.way, fire: d[7] > 0.5, pearl: false }; }
            let soon = near.iter().filter_map(|(_, b)| {
                let (x, w) = (sub(b.on(t), me.p), sub(b.vel, me.v));
                let c = -dot(x, w) / dot(w, w).max(1e-6);
                (c > 0. && c < d[4] && len(add(x, mul(w, c))) < d[5]).then_some((c, unit(w)))
            }).min_by(|a, b| a.0.total_cmp(&b.0));
            if let Some((_, w)) = soon {
                let s = [-w[2], 0., w[0]];
                let s = if len(s) < 0.3 { unit([-me.v[2], 0., me.v[0]]) } else { unit(s) };
                let s = if dot(s, way) < 0. { mul(s, -1.) } else { s };
                self.way = unit([s[0], if h < 20. { d[6].abs() } else { d[6] }, s[2]]);
                self.until = t + d[11] as i64;
                return Move { look: self.way, fire: d[7] > 0.5, pearl: false };
            }
            let room = w.under(me.p[0], me.p[2]) - me.p[1];
            if self.climbing && (h > d[2] || room < 10. || gap < d[8] && h > d[3] + 25.) { self.climbing = false; }
            if !self.climbing && h < d[3] { self.climbing = true; }
            let way = turned(way, d[9] * (TAU * t as f64 / d[10]).sin());
            return if self.climbing { go(tip(way, d[0])) } else { Move { look: tip(way, -d[1]), fire: false, pearl: false } };
        }
        if self.now == Kind::Smart { return self.smart(t, me, near, w); }
        if !matches!(self.now, Kind::Line | Kind::Kite | Kind::Split) && let Some(u) = self.dodge(me, near, t) { return go(u); }
        match self.now {
            Kind::Line | Kind::Pearl => {
                let pearl = self.now == Kind::Pearl && gap < 28. && t >= self.pearls && h > 6. && !w.hot([me.p[0], floor - 0.5, me.p[2]]);
                if pearl {
                    self.pearls = t + 60 + self.g.below(60) as i64;
                    let back = turned(tip(me.v, -50.), PI * self.g.range(0.4, 1.6));
                    return Move { look: back, fire: false, pearl: true };
                }
                go(tip(way, if h < 25. { 12. } else { 3. }))
            }
            Kind::High => {
                let top = near.iter().map(|(_, b)| on(b)[1]).fold(-1e9, f64::max);
                // Up there it has more speed in hand than anybody below. It spends that when somebody comes near, or at the top.
                if !self.climbing && h < 60. || h < 30. { self.climbing = true; }
                if h > 220. + 380. * self.lean[0] || me.p[1] > top + 40. && gap < 60. || w.under(me.p[0], me.p[2]) - me.p[1] < 16. { self.climbing = false; }
                if gap < 45. && h > 50. { return Move { look: tip(way, -48.), fire: false, pearl: false }; }
                if self.climbing { return go(tip(way, 40.)); }
                if h > 60. { return Move { look: tip(way, -38.), fire: false, pearl: false }; }
                go(tip(way, 5.))
            }
            Kind::Kite => {
                let first = near.iter().min_by(|a, b| len(sub(on(&a.1), me.p)).total_cmp(&len(sub(on(&b.1), me.p)))).expect("somebody");
                let second = near.iter().filter(|b| b.0 != first.0).map(|(_, b)| len(sub(on(b), me.p))).fold(1e9, f64::min);
                if self.prey.is_none() && t >= self.until && gap < 90. && second > 1.4 * gap { self.prey = Some(first.0); self.until = t + 90; }
                if let Some((_, b)) = self.prey.and_then(|i| near.iter().find(|b| b.0 == i)) {
                    let d = sub(on(b), me.p);
                    if t >= self.until || len(d) < 2.5 { self.prey = None; self.until = t + 100; }
                    else if me.p[1] < on(b)[1] + 14. && len(d) > 20. && w.open() { return go(tip(d, 45.)); }
                    else { return go(sub(b.on(t + (len(d) / 3.4) as i64), me.p)); }
                } else { self.prey = None; }
                self.swoop(me, way, gap, w)
            }
            Kind::Split => {
                // The one with the most room around him.
                let alone = |i: usize, p: Vec3| near.iter().filter(|b| b.0 != i).map(|(_, b)| len(sub(on(b), p))).fold(400., f64::min);
                if self.prey.is_none() && t >= self.until && gap < 110. { self.prey = near.iter().max_by(|a, b| (alone(a.0, on(&a.1)) - 1.5 * len(sub(on(&a.1), me.p))).total_cmp(&(alone(b.0, on(&b.1)) - 1.5 * len(sub(on(&b.1), me.p))))).map(|b| b.0); self.until = t + 80; }
                if let Some((_, b)) = self.prey.and_then(|i| near.iter().find(|b| b.0 == i)) {
                    let d = sub(on(b), me.p);
                    if t >= self.until || len(d) < 2.5 { self.prey = None; self.until = t + 120; self.way = unit(me.v); }
                    return go(sub(b.on(t + (len(d) / 3.4) as i64), me.p));
                }
                self.prey = None;
                if t < self.until - 85 { return Move { look: tip(self.way, -20.), fire: h < 30., pearl: false }; }
                self.swoop(me, way, gap, w)
            }
            Kind::Hug => {
                // Lower ground is better, and so is ground that is lower than what is beside it.
                let mut best = (f64::NEG_INFINITY, way);
                for u in &self.flat {
                    let room = near.iter().map(|(_, b)| { let d = sub(on(b), me.p); let q = dot(*u, d); if q > 0.1 { (dot(d, d) / (2. * CRUISE * q)).min(150.) } else { 150. } }).fold(150., f64::min);
                    let low: f64 = [12., 24., 40., 60.].iter().map(|k| { let (x, z) = (me.p[0] + u[0] * k, me.p[2] + u[2] * k); (w.top(x, z) - floor).clamp(-40., 60.) }).sum::<f64>() / 4.;
                    let s = room - 1.1 * low + 22. * dot(*u, unit(me.v));
                    if s > best.0 { best = (s, *u); }
                }
                let want = 6. + 5. * self.lean[0];
                go(tip(best.1, ((want - h) * 2.2).clamp(-50., 35.)))
            }
            Kind::Feint => {
                if t >= self.next && gap < 75. && gap > 22. { self.side = if self.g.unit() < 0.5 { 1. } else { -1. }; self.until = t + 8 + self.g.below(8) as i64; self.next = self.until + 45 + self.g.below(40) as i64; self.way = unit([me.v[0], 0., me.v[2]]); }
                if t < self.until { return go(turned(self.way, self.side * 1.5)); }
                if t < self.until + 22 { return go(tip(turned(self.way, -self.side * 1.7), -25.)); }
                self.swoop(me, way, gap, w)
            }
            _ => self.swoop(me, way, gap, w),
        }
    }

    /// About a hundred ways to fly on for two seconds, with everybody coming straight at it, and the one that ends best.
    fn smart(&mut self, t: i64, me: &Body, near: &[(usize, Fix)], w: &World) -> Move {
        if t < self.plan.0 { let m = &self.plan.1; return Move { look: m.look, fire: m.fire, pearl: false }; }
        let gap = near.iter().map(|(_, b)| len(sub(b.on(t), me.p))).fold(1e9, f64::min);
        let ticks = if gap < 60. { 24 } else { 48 };
        let mut best = (f64::NEG_INFINITY, Move { look: unit(me.v), fire: true, pearl: false });
        for a in 0..16 { for (deg, fire) in [(-75., false), (-38., false), (-38., true), (-5., true), (4., true), (35., true), (60., true)] {
            let look = tip([(a as f64 * TAU / 16.).cos(), 0., (a as f64 * TAU / 16.).sin()], deg);
            let (mut p, mut v, mut burn) = (me.p, me.v, me.burn);
            let mut bots: Vec<(Vec3, f64)> = near.iter().map(|(_, b)| (b.on(t), len(b.vel).max(CRUISE))).collect();
            let (mut worst, mut ok) = (1e9f64, true);
            for k in 0..ticks {
                v = glide(v, look);
                if burn > 0 { burn -= 1; v = boost(v, look, 1.); } else if fire { burn = 24; }
                if k % 4 == 0 && w.touches(p, mul(v, 4.), 0.2) { ok = false; worst = worst.min(k as f64 * 0.5); break; }
                p = add(p, v);
                for (b, s) in &mut bots { let d = sub(p, *b); let l = len(d); *b = add(*b, mul(d, (*s / l.max(1e-6)).min(1.))); worst = worst.min(l); }
            }
            let last = bots.iter().map(|(b, _)| len(sub(*b, p))).fold(1e9, f64::min);
            let energy = if w.open() { 0.12 * (p[1] - w.top(p[0], p[2])).min(150.) + 8. * len(v) } else { 4. * len(v) };
            let s = worst.min(40.) * 3. + last.min(300.) + energy + 3. * dot(look, unit(me.v)) - if ok { 0. } else { 200. };
            if s > best.0 { best = (s, Move { look, fire, pearl: false }); }
        } }
        let out = Move { look: best.1.look, fire: best.1.fire, pearl: false };
        self.plan = (t + if gap < 60. { 3 } else { 8 }, best.1);
        out
    }
}
