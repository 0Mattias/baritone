//! `meet`, flown with height. A firework never pushes a player past 1.68 blocks a tick, but a dive without one does:
//! up to 3 blocks a tick at 40 degrees. Up on fireworks and down without them, a bot makes 2 to 2.2 blocks a tick on the
//! way, which is a fifth to a third more than anybody who only holds fireworks. So a bot that is behind can catch up.
use crate::{CRUISE, Fix, air::{boost, glide}, geo::*, meeting};
use swarm_link::{Act, Vec3};

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Me {
    pub at: Vec3, pub vel: Vec3,
    /// A firework is pushing right now.
    pub burning: bool,
    /// How far it is down to the ground, here or a little ahead, and up to a roof. Large when there is none.
    pub ground: f64, pub room: f64,
}

/// Where to look, and whether to leave the fireworks alone.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Step { pub look: Vec3, pub coast: bool }

/// This much air from the ground to a roof is as good as open sky.
const SKY: f64 = 200.;
const SLOW: f64 = 0.9;
/// This close to its place a bot that sweeps flies like one with `fly`.
const JOIN: f64 = 40.;
/// And it climbs no further than this over its place. Higher up it would be no faster, and coming down for good takes a minute for every
/// 250 blocks.
const SWEEP_MOST: f64 = 100.;

/// After two seconds out of sight nobody knows whether somebody still goes up or down. Following it down could end in the void, so
/// from then on only its way over the ground counts.
pub fn lost(f: Fix, now: i64) -> Fix { if now - f.t > 40 { Fix { vel: [f.vel[0], 0., f.vel[2]], ..f } } else { f } }

/// The numbers of this rule. They come from a search in `swarm-train`.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Soar {
    /// Pitch in degrees, up on fireworks and down without.
    pub up: f64, pub down: f64,
    /// The same under a roof, where there is little height to win, and how close to the roof and to the ground it goes there.
    pub low: f64, pub slope: f64, pub under: f64, pub over: f64,
    /// When no dive gets there: the least height over the ground to go down from, and the most over the target to climb to.
    pub least: f64, pub most: f64,
    /// And this much height for each block that it is off is enough as well.
    pub rise: f64,
    /// What it reckons with as its own speed when it cuts somebody off from far away.
    pub pace: f64,
    /// Fireworks alone are good enough when they get there within this many ticks.
    pub soon: f64,
    /// A dive has to come this close, and close by this many blocks a tick when it gets there.
    pub miss: f64, pub bite: f64,
    /// And once it is diving, this close is still worth going on for.
    pub stay: f64,
    /// Not down any further than this over the ground.
    pub floor: f64,
    /// From here on in it works out what would happen for each of many ways to fly.
    pub near: f64,
    /// How many ticks ahead it aims close in, for each tick that the place it sees is old.
    pub lead: f64,
    /// Ticks for which one of the many ways is held before it is taken to steer straight for the target.
    pub hold: usize,
    /// How much being fast at the end counts against being close.
    pub keep: f64,
    /// Behind it and closing by less than this many blocks a tick, it climbs for another dive.
    pub stuck: f64,
    /// With less air than this from the ground to the roof it flies on fireworks alone.
    pub tight: f64,
}
impl Default for Soar {
    fn default() -> Self { Soar { up: 28., down: 33., low: 19., slope: 29., under: 10., over: 10., least: 45., most: 330., rise: 1.2, pace: 2.2, soon: 100., miss: 5., bite: 0.65, stay: 13., floor: 14., near: 35., lead: 1., hold: 5, keep: 0.35, stuck: -0.15, tight: 50. } }
}

/// `way` made level and then tipped up by this many degrees.
fn tip(way: Vec3, deg: f64) -> Vec3 { let l = way[0].hypot(way[2]).max(1e-9); let (s, c) = deg.to_radians().sin_cos(); [way[0] / l * c, s, way[2] / l * c] }

/// None when the order asks for no flying.
///
/// `steady` is the same as `eye`, with the movement judged over a second or two. Over a network one late place makes somebody
/// look twice as fast for a moment, and a dive that starts on that ends too early.
///
/// Where it wouldn't win anything, or could end badly, it is flown on fireworks alone.
pub fn steer(me: &Me, act: &Act, eye: Option<Fix>, steady: Option<Fix>, now: i64, s: &Soar) -> Option<Step> {
    let plain = || crate::steer(me.at, act, eye, now).map(|look| Step { look, coast: false });
    if me.ground + me.room < s.tight { return plain(); }
    match act {
        Act::Meet { at, vel, from, .. } => {
            let told = Fix { at: *at, vel: *vel, t: *from };
            let f = eye.filter(|e| e.t >= told.t || now - e.t <= 10).unwrap_or(told);
            let d = sub(f.on(now), me.at);
            let slow = steady.filter(|e| e.t >= told.t || now - e.t <= 10).unwrap_or(told);
            // With hardly any speed over the ground a glide only falls. That happens at a wall.
            let safe = |step: Step| if step.coast && me.vel[0].hypot(me.vel[2]) < SLOW { plain() } else { Some(step) };
            if len(d) >= s.near { return safe(travel(me, sub(slow.on(now), me.at), slow.vel, s)); }
            let (step, miss) = strike(me, f, now, s);
            // Behind it, and no faster: that would stay so forever. Up again, for another dive.
            let closing = dot(sub(me.vel, f.vel), unit(d));
            let stern = dot(unit(d), unit(f.vel)) > 0.5;
            safe(if miss > 3. && stern && len(d) > 3.5 && closing < s.stuck && me.room > 30. { travel(me, sub(slow.on(now), me.at), slow.vel, s) } else { step })
        }
        // The same way of travelling to a point, and then along with it.
        Act::Sweep { at, vel, from } => {
            let d = sub(add(*at, mul(*vel, (now - from) as f64)), me.at);
            if len(d) < JOIN || me.vel[0].hypot(me.vel[2]) < SLOW { return plain(); }
            Some(travel(me, d, *vel, &Soar { most: SWEEP_MOST, ..*s }))
        }
        _ => crate::steer(me.at, act, eye, now).map(|look| Step { look, coast: false }),
    }
}

/// How a dive without fireworks from here would go, holding one pitch: how close it comes, when, and how fast it closes then.
struct Dive { miss: f64, ticks: usize, bite: f64, look: Vec3 }

/// The dive that gets there with the most speed to spare, of a few pitches. `d` is how far off it is and `vel` how it moves.
fn dive(me: &Me, d: Vec3, vel: Vec3, s: &Soar) -> Dive {
    let mut best = Dive { miss: f64::INFINITY, ticks: 0, bite: 0., look: unit(d) };
    let mut score = f64::INFINITY;
    let low = 3. - me.ground;
    for deg in [-62., -50., -42., -35., -28., -20., -12., -4., 4.] {
        // Where it will be when a dive like this gets there, worked out twice.
        let mut t = len(d) / s.pace.max(0.5);
        for _ in 0..2 { t = (len([d[0] + vel[0] * t, 0., d[2] + vel[2] * t]) / 2.3).min(300.); }
        let look = tip(add(d, mul(vel, t)), deg);
        let (mut p, mut v, mut e) = ([0f64; 3], me.vel, d);
        let (mut now, mut under) = (Dive { miss: len(d), ticks: 0, bite: 0., look }, 0f64);
        for k in 1..=300 {
            // Near the end it can still turn towards it.
            let l = if len(sub(e, p)) < 25. { unit(sub(add(e, mul(vel, 4.)), p)) } else { look };
            v = glide(v, l);
            if me.burning && k < 10 { v = boost(v, l, 1.); }
            p = add(p, v);
            e = add(e, vel);
            if p[1] < low { break; }
            let gap = len(sub(e, p));
            under = under.max(e[1] - p[1]);
            if gap < now.miss { now = Dive { miss: gap, ticks: k, bite: dot(sub(v, vel), unit(sub(e, sub(p, v)))), look }; } else if gap > now.miss + 12. || k > 60 && gap > now.miss + 3. { break; }
        }
        let c = now.miss.max(2.) * 6. + now.ticks as f64 * 0.3 - now.bite.min(1.5) * 25. + (under - 3.).max(0.) * 4.;
        if c < score { (score, best) = (c, now); }
    }
    best
}

/// A long way, to something that moves: up on fireworks until a dive from here gets there, and then down.
pub(crate) fn travel(me: &Me, d: Vec3, vel: Vec3, s: &Soar) -> Step {
    let flat = [d[0], 0., d[2]];
    // It comes this way, or across. Fireworks get there first.
    if let Some(t) = meeting(d, vel, CRUISE).filter(|t| *t < s.soon) { return Step { look: unit(add(d, mul(vel, t))), coast: false }; }
    let down = dive(me, d, vel, s);
    // Once it is on its way down it stays on it, as long as that leads anywhere near.
    let fast = me.vel[0].hypot(me.vel[2]) > 1.75 || me.vel[1] < -0.35;
    if down.miss < s.miss && (down.bite > s.bite || fast) || fast && down.miss < s.stay { return Step { look: down.look, coast: true }; }
    let t = meeting(flat, [vel[0], 0., vel[2]], s.pace).unwrap_or(200.).min(400.);
    let way = add(flat, mul(vel, t));
    // No dive gets there yet. As high as is worth it, or as the roof lets it, and then down for speed all the same.
    let (height, sky) = (-d[1], me.ground + me.room > SKY);
    let full = if sky { height > s.most.min(s.least + s.rise * len(flat)) } else { me.room < s.under };
    let deep = if sky { height < 0. || me.ground < s.floor } else { me.ground < s.over };
    if !deep && (full && (!sky || me.ground > s.least) || fast) { return Step { look: if height > 0.4 * len(flat) { down.look } else { tip(way, -if sky { s.down } else { s.slope }) }, coast: true }; }
    // Up as steeply as it takes to look at somebody who is far above.
    let above = d[1].atan2(way[0].hypot(way[2])).to_degrees();
    Step { look: tip(way, if me.room < s.under { 0. } else { above.max(if sky { s.up } else { s.low }) }), coast: false }
}

/// The last stretch. For each of many ways to look, with a firework and without, it flies the next moments in its head and takes
/// the one that comes closest soonest.
pub(crate) fn strike(me: &Me, f: Fix, now: i64, s: &Soar) -> (Step, f64) {
    let old = (now - f.t) as f64 * s.lead;
    let start = add(f.at, mul(f.vel, old));
    let d = sub(start, me.at);
    let far = len(d);
    let base = meeting(d, f.vel, len(me.vel).max(CRUISE)).filter(|t| *t < 60.).map_or(unit(add(d, mul(f.vel, 4.))), |t| unit(add(d, mul(f.vel, t))));
    let side = unit(if base[1].abs() > 0.98 { [1., 0., 0.] } else { [-base[2], 0., base[0]] });
    let up = [side[1] * base[2] - side[2] * base[1], side[2] * base[0] - side[0] * base[2], side[0] * base[1] - side[1] * base[0]];
    let ticks = ((far / 1.2) as usize + 6).clamp(10, 40);
    let mut best = (f64::INFINITY, Step { look: base, coast: false }, f64::INFINITY);
    for (ring, n) in [(0., 1), (8., 6), (20., 8), (45., 8), (80., 8)] { for i in 0..n {
        let (a, o): (f64, f64) = (i as f64 * std::f64::consts::TAU / n as f64, f64::to_radians(ring));
        let look = add(mul(base, o.cos()), add(mul(side, o.sin() * a.cos()), mul(up, o.sin() * a.sin())));
        for coast in [false, true] {
            let (mut p, mut v, mut e, mut cost, mut miss) = (me.at, me.vel, start, f64::INFINITY, f64::INFINITY);
            for k in 0..ticks {
                let l = if k < s.hold { look } else { unit(sub(add(e, mul(f.vel, (len(sub(e, p)) / 2.5).min(12.))), p)) };
                v = glide(v, l);
                // One that burns goes on burning for a while.
                if !coast || me.burning && k < 10 { v = boost(v, l, 1.); }
                p = add(p, v);
                e = add(e, f.vel);
                let gap = len(sub(e, p));
                miss = miss.min(gap);
                let c = (gap - 2.).max(0.) + 0.12 * k as f64;
                if c < cost { cost = c; }
            }
            let cost = cost - s.keep * len(v);
            if cost < best.0 { best = (cost, Step { look, coast }, miss); }
        }
    } }
    (best.1, best.2)
}
