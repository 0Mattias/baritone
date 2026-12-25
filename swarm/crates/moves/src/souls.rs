//! The players who aren't bots: the one who is escorted, attackers, people passing by, and runners with a mind of `swarm-train`.
use crate::sky::{Brain, Move, Scene};
use std::f64::consts::{PI, TAU};
use swarm_link::{Act, Vec3};
use swarm_pilot::{Fix, air::Rng, geo::*, runner::Eyes, soar::{self, Me, Soar}, steer};
use swarm_train::mind::{Kind, Mind};

fn way(a: f64) -> Vec3 { [a.cos(), 0., a.sin()] }
fn tip(way: Vec3, deg: f64) -> Vec3 { let l = way[0].hypot(way[2]).max(1e-9); let (s, c) = deg.to_radians().sin_cos(); [way[0] / l * c, s, way[2] / l * c] }

/// Flies on its way at this height over the ground, straying a little. On fireworks alone.
pub struct Route { pub head: f64, pub over: f64, lean: f64, turn: i64, g: Rng, /** Turns for good now and then, on average after this many ticks. 0 for never. */ pub bends: f64, /** Ticks without a firework after each. */ pub gap: i64, burnt: i64 }
impl Route {
    pub fn new(head: f64, over: f64, bends: f64, seed: u64) -> Route { Route { head, over, lean: 0., turn: 0, g: Rng::new(seed ^ 0x2077), bends, gap: 0, burnt: 0 } }
    fn go(&mut self, s: &Scene) -> (Vec3, bool) {
        if s.t >= self.turn { self.lean = self.g.range(-0.2, 0.2); self.turn = s.t + 40 + self.g.below(80) as i64; if self.bends > 0. && self.g.unit() < 80. / self.bends { self.head += self.g.range(-1.8, 1.8); } }
        let a = self.head + self.lean;
        let p = s.me.p;
        let ground = [0., 30., 60., 100.].iter().map(|k| s.w.top(p[0] + a.cos() * k, p[2] + a.sin() * k)).fold(f64::MIN, f64::max);
        let want = (ground + self.over).min(s.w.under(p[0], p[2]) - 12.);
        if s.me.burn > 0 || s.me.lag > 0 { self.burnt = s.t; }
        (tip(way(a), ((want - p[1]) * 1.2).clamp(-25., 35.)), s.t - self.burnt >= self.gap)
    }
}
impl Brain for Route {
    fn think(&mut self, s: &Scene) -> Move { let (look, fire) = self.go(s); Move { look: steady(s, look, fire), fire, hits: vec![], gone: false } }
}
fn steady(s: &Scene, look: Vec3, fire: bool) -> Vec3 { swarm_train::body::avoid(s.w, s.me.p, s.me.v, unit(look), fire || s.me.burn > 0, 0.25) }

/// Waits around a place, high up or low, and runs as soon as it notices somebody.
pub struct Runner { pub mind: Mind, pub route: Option<Route>, home: Option<Vec3>, pub sight: f64, ways: Vec<Vec3>, scared: i64 }
impl Runner {
    pub fn new(kind: Kind, eyes: Eyes, sight: f64, route: Option<Route>, home: Option<Vec3>, seed: u64) -> Runner { Runner { mind: Mind::new(kind, eyes, sight, 20., seed), route, home, sight, ways: swarm_pilot::flee::ways(), scared: i64::MIN / 2 } }
}
impl Brain for Runner {
    fn think(&mut self, s: &Scene) -> Move {
        let sight = self.sight.min(s.range);
        let near = s.bots.iter().any(|b| len(sub(b.at, s.me.p)) < sight);
        if near { self.scared = s.t; }
        // For ten seconds after it saw the last of them it only wants to be away.
        if s.t - self.scared > 200 {
            if let Some(h) = self.home {
                let act = Act::Fly { at: h, vel: [0.; 3], from: s.t };
                let look = steer(s.me.p, &act, None, s.t).expect("flying");
                let fire = s.me.v[0].hypot(s.me.v[2]) < 0.9;
                return Move { look: steady(s, look, fire), fire, hits: vec![], gone: false };
            }
            if let Some(r) = &mut self.route { let (look, fire) = r.go(s); self.mind.base = r.head; return Move { look: steady(s, look, fire), fire, hits: vec![], gone: false }; }
        }
        if near { self.mind.base = s.me.v[2].atan2(s.me.v[0]); if let Some(r) = &mut self.route { r.head = self.mind.base; } self.home = None; if self.route.is_none() { self.route = Some(Route::new(self.mind.base, 60., 900., s.t as u64)); } }
        let m = self.mind.fly(s.t, s.me, s.bots, &self.ways, s.w);
        Move { look: m.look, fire: m.fire, hits: vec![], gone: false }
    }
}

/// How somebody goes for a player who is escorted.
#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Style {
    /// Straight in on fireworks.
    Straight,
    /// Climbs and dives, as the bots do.
    Diver,
    /// Comes from behind and below, close to the ground.
    Stern,
    /// Gets high above first, and drops with a mace.
    Above,
    /// Comes close, turns off when a bot comes for him, waits outside, and tries again.
    Tease,
    /// Hits once and flies on, a long way out, before he comes back.
    HitRun,
    /// Keeps away from bots that come near him, but keeps at it.
    Slippery,
    /// Goes for the bots first.
    Brawler,
}
impl Style { pub fn name(self) -> String { format!("{self:?}").to_lowercase() } }

/// Somebody who attacks `prey`, and gives up when he is hurt badly.
pub struct Attacker { pub style: Style, pub prey: String, out: i64, hits: u32, g: Rng, side: f64, struck: i64, swung: bool, pub gives_up: u32 }
impl Attacker { pub fn new(style: Style, prey: &str, seed: u64) -> Attacker { let mut g = Rng::new(seed ^ 0xA77A); let side = if g.unit() < 0.5 { 1. } else { -1. }; Attacker { style, prey: prey.into(), out: -1, hits: 0, side, g, struck: -100, swung: false, gives_up: 3 } } }
impl Brain for Attacker {
    fn think(&mut self, s: &Scene) -> Move {
        let me = s.me.p;
        let bot = s.bots.iter().min_by(|a, b| len(sub(a.at, me)).total_cmp(&len(sub(b.at, me)))).copied();
        let gap = bot.map_or(1e9, |b| len(sub(b.on(s.t), me)));
        let names: Vec<String> = (1..=s.bots.len()).map(|i| format!("bot{i}")).collect();
        if s.hits > self.hits { self.hits = s.hits; self.struck = s.t; }
        let below = s.w.top(me[0], me[2]).max(s.w.top(me[0] + s.me.v[0] * 12., me[2] + s.me.v[2] * 12.));
        let body = Me { at: me, vel: s.me.v, burning: s.me.burn > 0 || s.me.lag > 0, ground: me[1] - below, room: s.w.under(me[0], me[2]) - me[1] };
        let quit = self.hits >= self.gives_up;
        let Some((_, f)) = s.souls.iter().find(|x| x.0 == self.prey).filter(|_| !quit) else {
            // Enough. Away. Until then he always knows where the player is, as if a friend told him.
            let away = bot.filter(|_| gap < 200.).map_or(s.me.v, |b| sub(me, b.at));
            return Move { look: steady(s, tip(away, 8.), true), fire: true, hits: vec![], gone: quit && gap > 100. };
        };
        let d = sub(f.on(s.t), me);
        let far = len(d);
        let act = |at: Fix| Act::Meet { other: String::new(), at: at.at, vel: at.vel, from: at.t, alone: false };
        let dive = |at: Fix| { let m = soar::steer(&body, &act(at), None, None, s.t, &Soar::default()).expect("flying"); (m.look, !m.coast) };
        let straight = |at: Fix| (steer(me, &act(at), None, s.t).expect("flying"), true);
        let aside = |v: Vec3, k: f64| { let u = unit([v[0], 0., v[2]]); unit(add(u, mul([-u[2], 0., u[0]], k))) };
        let mut hits = vec![self.prey.clone()];
        let (look, fire) = match self.style {
            Style::Straight => straight(*f),
            Style::Diver => dive(*f),
            Style::Stern => {
                let back = sub(f.on(s.t), mul(unit(f.vel), 25.));
                if far > 45. || self.out < 0 && dot(unit(d), unit(f.vel)) < 0.6 { let low = [back[0], (s.w.top(back[0], back[2]) + 12.).min(f.at[1]), back[2]]; if len(sub(low, me)) < 14. { self.out = 0; } dive(Fix { at: low, vel: f.vel, t: s.t }) } else { self.out = 0; dive(*f) }
            }
            Style::Above => {
                let high = add(f.on(s.t), [0., 70., 0.]);
                let flat = d[0].hypot(d[2]);
                if self.out < 0 && me[1] > f.at[1] + 45. && flat < 60. { self.out = s.t + 100; }
                if s.t > self.out { self.out = -1; }
                if self.out >= 0 { (unit(add(d, mul(f.vel, (far / 2.4).min(30.)))), false) } else { dive(Fix { at: high, vel: f.vel, t: s.t }) }
            }
            Style::Tease => {
                if s.t > self.out && gap < 14. && far > 6. { self.out = s.t + 60 + self.g.below(60) as i64; self.side = -self.side; }
                if s.t < self.out { hits.clear(); (tip(aside(if gap < 40. { mul(d, -1.) } else { f.vel }, 0.6 * self.side), 6.), true) } else { dive(*f) }
            }
            Style::HitRun => {
                if far < 3.6 && s.t > self.out + 40 { self.out = s.t + 50; }
                if s.t < self.out { (tip(aside(s.me.v, 0.5 * self.side), 10.), true) } else { dive(*f) }
            }
            Style::Slippery => {
                let (l, fire) = dive(*f);
                if gap < 11. && far > 5. && let Some(b) = bot { let off = unit(sub(me, b.on(s.t + 3))); (unit(add(l, mul(off, 0.9))), true) } else { (l, fire) }
            }
            Style::Brawler => {
                hits.extend(names.iter().cloned());
                if gap < 40. && far > 8. && let Some(b) = bot { dive(b) } else { dive(*f) }
            }
        };
        // Struck a moment ago: whoever did that is close, and gets one back.
        if s.t - self.struck < 30 { hits.extend(names); }
        self.swung = !hits.is_empty();
        Move { look: steady(s, look, fire), fire, hits, gone: false }
    }
}

/// Somebody on his own way, which happens to lead past, or right through.
pub struct Passer { pub route: Route }
impl Brain for Passer { fn think(&mut self, s: &Scene) -> Move { self.route.think(s) } }

/// A way that isn't the same twice.
pub fn anywhere(g: &mut Rng) -> f64 { g.range(-PI, PI) % TAU }
