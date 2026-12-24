//! Which way one bot should fly for the order it has. The planner speaks a few times a second; this runs on every tick, in
//! the bot, with the bot's own view of the target. In the game Baritone does this part and also keeps clear of walls. The
//! simulator uses this code, and `cases` writes examples that a Java version can be tested against.

pub mod air;
pub mod flee;
pub mod geo;
pub mod guard;
pub mod runner;
pub mod soar;

use geo::*;
use swarm_link::{Act, Vec3};

/// Blocks per tick on rockets, measured in the simulator with Baritone's own elytra and rocket step: 33.7 blocks a second.
pub const CRUISE: f64 = 1.683;

/// Ticks over which a bot judges how the flyer moves: from one sighting to the next. Over 6, as the design had it, the bot
/// is late for every turn, and most of all for a dive.
pub const WATCH: i64 = 2;

/// Where something is, how it moves, and on which tick that was true.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Fix { pub at: Vec3, pub vel: Vec3, pub t: i64 }
impl Fix {
    pub fn on(&self, t: i64) -> Vec3 { add(self.at, mul(self.vel, (t - self.t) as f64)) }
}

/// Ticks until something flying at `speed` from the origin can be where `d` moving at `vel` will be. None when it never can.
pub fn meeting(d: Vec3, vel: Vec3, speed: f64) -> Option<f64> {
    let (a, b, c) = (dot(vel, vel) - speed * speed, 2. * dot(vel, d), dot(d, d));
    if a.abs() < 0.05 { return (b < -1e-6).then(|| -c / b); }
    let q = b * b - 4. * a * c;
    if q < 0. { return None; }
    let s = q.sqrt();
    [(-b - s) / (2. * a), (-b + s) / (2. * a)].into_iter().filter(|t| *t > 0.).reduce(f64::min)
}

/// The direction for this tick, or None when the order asks for no flying. `eye` is what this bot sees of the target itself.
pub fn steer(me: Vec3, act: &Act, eye: Option<Fix>, now: i64) -> Option<Vec3> {
    match act {
        Act::Fly { at, vel, from } | Act::Sweep { at, vel, from } => Some(join(me, Fix { at: *at, vel: *vel, t: *from }, now)),
        Act::Meet { at, vel, from, alone, .. } => {
            let told = Fix { at: *at, vel: *vel, t: *from };
            // Its own eyes, unless what the planner says is newer.
            Some(cut_off(me, eye.filter(|e| e.t >= told.t || now - e.t <= 10).unwrap_or(told), now, if *alone { f64::INFINITY } else { TURN_IN }))
        }
        Act::Guard { .. } => guard::place(act, eye, now).map(|f| join(me, f, now)),
        Act::Glide { way } => Some(unit(*way)),
        Act::Travel { .. } | Act::Land | Act::Refill { .. } | Act::Unknown => None,
    }
}

/// From here on in, straight at the flyer. The design had 8 blocks, but there a bot falls in behind it, at equal speed and
/// just out of reach. Alongside it keeps coming closer until it can hit.
pub const TURN_IN: f64 = 3.;

/// Close in, how many ticks a bot aims ahead of where it sees the flyer: half as many as that place is old, within these two.
/// Over a network places are older, and with too little lead a bot ends up behind the flyer, just out of reach.
pub const LEAD: (f64, f64) = (0.5, 1.4);

/// Straight to the place where the flyer can be met. When there is none, alongside it and not behind it, so that the net
/// stays whole and the flyer has to turn into somebody. `turn_in` is the distance at which that ends.
pub fn cut_off(me: Vec3, flyer: Fix, now: i64, turn_in: f64) -> Vec3 {
    let seen = sub(flyer.at, me);
    let near = len(seen);
    // Close in, aim at where it is seen: that is where a hit is judged. A little ahead of that, to stay there afterwards.
    let d = if near > 12. { sub(flyer.on(now), me) } else { add(seen, mul(flyer.vel, ((now - flyer.t) as f64 * 0.5).max(LEAD.0).min(LEAD.1))) };
    match meeting(d, flyer.vel, CRUISE) {
        Some(t) if t < 400. => unit(add(d, mul(flyer.vel, t))),
        // Come in faster while there is room, or a flyer that turns finds a gap that is still open.
        _ if near > turn_in => unit(add(unit(flyer.vel), mul(unit(d), if near > 25. { 0.3 } else { 0.15 }))),
        _ => unit(d),
    }
}

/// To a point that may move, and then along with it.
fn join(me: Vec3, slot: Fix, now: i64) -> Vec3 {
    let d = sub(slot.on(now), me);
    let pace = len(slot.vel);
    if pace < 0.3 {
        if len(d) > 24. { return unit(d); }
        // Wait by circling, 12 blocks out.
        let flat = [d[0], 0., d[2]];
        let r = len(flat).max(0.01);
        let round = [-flat[2] / r, d[1] * 0.05, flat[0] / r];
        return unit(add(round, mul(flat, (r - 12.) / 12. / r)));
    }
    let along = unit(slot.vel);
    if len(d) < 10. { return unit(add(along, mul(sub(d, mul(along, dot(d, along))), 0.05))); }
    match meeting(d, slot.vel, CRUISE) {
        Some(t) if t < 2400. => unit(add(d, mul(slot.vel, t))),
        _ => unit(add(along, mul(unit(d), 0.15))),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn meets_what_comes_towards_it_and_not_what_runs_away() {
        let t = meeting([100., 0., 0.], [-CRUISE, 0., 0.], CRUISE).unwrap();
        assert!((t - 100. / (2. * CRUISE)).abs() < 1e-6);
        assert_eq!(meeting([100., 0., 0.], [CRUISE, 0., 0.], CRUISE), None);
        assert!(meeting([100., 0., 0.], [1., 0., 0.], CRUISE).unwrap() > 0.);
        assert_eq!(meeting([100., 0., 0.], [2.5, 0., 0.], CRUISE), None);
    }

    #[test]
    fn a_meeting_point_is_really_met() {
        for (d, v) in [([80., 3., 40.], [-0.4, 0.1, 1.2]), ([10., 0., -90.], [1.1, 0., 0.9]), ([-60., 20., 5.], [1.683, 0., 0.])] {
            let t = meeting(d, v, CRUISE).unwrap();
            assert!((len(add(d, mul(v, t))) - CRUISE * t).abs() < 1e-6);
        }
    }

    #[test]
    fn flies_alongside_when_it_cannot_cut_off() {
        let runner = Fix { at: [50., 80., 0.], vel: [CRUISE, 0., 0.], t: 0 };
        let aim = cut_off([0., 80., 30.], runner, 0, TURN_IN);
        assert!(cut_off([0., 80., 30.], runner, 0, f64::INFINITY)[2] < -0.4);
        assert!(aim[0] > 0.95 && aim[2] < 0., "{aim:?}");
    }

    #[test]
    fn catches_a_slower_flyer_from_behind() {
        for (speed, turn) in [(0.5, 0.), (0.5, 0.02), (0.8, -0.02), (1., 0.), (1.25, 0.02), (1.5, 0.), (1.5, 0.01)] {
            let (mut me, mut at, mut way): (Vec3, Vec3, f64) = ([-60., 84., 10.], [0., 80., 0.], 0.);
            let mut trail = vec![at; 10];
            let caught = (0..900).find(|t| {
                way += turn;
                at = add(at, [speed * way.cos(), 0., speed * way.sin()]);
                trail.push(at);
                // What it sees is three ticks old.
                let seen = trail[trail.len() - 4];
                let eye = Fix { at: seen, vel: mul(sub(seen, trail[trail.len() - 4 - WATCH as usize]), 1. / WATCH as f64), t: t - 3 };
                me = add(me, mul(cut_off(me, eye, *t, TURN_IN), CRUISE));
                len(sub(seen, me)) < 3. && len(sub(at, me)) < 6.
            });
            assert!(caught.is_some(), "gets away at {speed}, turning {turn}");
        }
    }

    #[test]
    fn follows_the_planner_when_it_sees_nothing() {
        let act = Act::Meet { other: "r".into(), at: [100., 80., 0.], vel: [0., 0., 0.5], from: 0, alone: false };
        let aim = steer([0., 80., 0.], &act, None, 0).unwrap();
        assert!(aim[0] > 0.9 && aim[2] > 0.);
        let old = Fix { at: [-100., 80., 0.], vel: [0.; 3], t: -200 };
        assert_eq!(steer([0., 80., 0.], &act, Some(old), 0).unwrap(), aim);
        assert_eq!(steer([0.; 3], &Act::Land, None, 0), None);
    }

    #[test]
    fn waits_near_a_still_point() {
        let (mut p, act) = ([60., 80., 0.], Act::Fly { at: [0., 80., 0.], vel: [0.; 3], from: 0 });
        for t in 0..400 { p = add(p, mul(steer(p, &act, None, t).unwrap(), CRUISE)); if t > 60 { assert!(len(sub(p, [0., 80., 0.])) < 26., "{p:?}"); } }
    }

    #[test]
    fn joins_a_moving_point_and_stays() {
        let act = Act::Fly { at: [-300., 90., 40.], vel: [CRUISE, 0., 0.], from: 0 };
        let mut p = [200., 80., 0.];
        for t in 0..600 { p = add(p, mul(steer(p, &act, None, t).unwrap(), CRUISE)); if t > 250 { let s = [-300. + CRUISE * (t + 1) as f64, 90., 40.]; assert!(len(sub(p, s)) < 12., "tick {t}: {p:?} {s:?}"); } }
    }
}
