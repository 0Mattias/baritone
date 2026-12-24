//! `guard`: staying close to a place that moves.
//!
//! At equal speed somebody who falls behind stays behind, and one who only looks at his place overshoots it. So this flies the
//! next moments in its head, for many ways to look, with a firework and without, and takes the one that ends nearest to the place
//! and at its speed.
use swarm_link::Act;
use crate::{Fix, air::{boost, glide}, geo::*, soar::{self, Me, Soar, Step}};

/// From here on in it works like that. Further off it flies to where the place will be.
pub const NEAR: f64 = 40.;
const TICKS: usize = 12;
const LATE: f64 = 0.7;
/// A firework that burns goes on for about this long.
const BURNS: usize = 8;

/// Where that is, by its own eyes if it sees the player.
pub fn place(act: &Act, eye: Option<Fix>, now: i64) -> Option<Fix> {
    let Act::Guard { off, at, vel, from, .. } = act else { return None };
    let f = eye.filter(|e| e.t >= *from || now - e.t <= 10).unwrap_or(Fix { at: *at, vel: *vel, t: *from });
    Some(Fix { at: add(f.at, *off), ..f })
}

/// What to do on this tick. `eyes` are the foes as this bot sees them, in the order that the planner gave them, None for one it
/// doesn't see. The first one is its own, as long as he is near.
pub fn steer(me: &Me, act: &Act, ward: Option<Fix>, eyes: &[Option<Fix>], now: i64, s: &Soar) -> Option<Step> {
    let Act::Guard { off, out, .. } = act else { return None };
    let place = place(act, ward, now)?;
    let here = sub(place.on(now), *off);
    // Its own one, or else the one who is nearest to the player, and a little to this bot as well.
    let there = |f: &&Fix| now - f.t <= 10 && len(sub(f.on(now), here)) < *out;
    let far = |f: &Fix| len(sub(f.on(now), here)) + 0.3 * len(sub(f.on(now), me.at));
    let foe = eyes.first().and_then(|e| e.as_ref()).filter(there).or_else(|| eyes.iter().flatten().filter(there).min_by(|a, b| far(a).total_cmp(&far(b))));
    if let Some(f) = foe.filter(|_| len(sub(me.at, here)) < *out + 10.) { return Some(soar::strike(me, *f, now, s).0); }
    Some(keep(me, place, now))
}

pub fn keep(me: &Me, place: Fix, now: i64) -> Step {
    let to = place.on(now);
    let d = sub(to, me.at);
    let far = len(d);
    // Where it will be soon, seen from here.
    let ahead = add(d, mul(place.vel, 10.));
    let base = unit(if len(ahead) < 1. { me.vel } else { ahead });
    if far > NEAR { return Step { look: crate::steer(me.at, &swarm_link::Act::Fly { at: place.at, vel: place.vel, from: place.t }, None, now).expect("flying"), coast: false }; }
    let along = unit(if len(place.vel) > 0.3 { place.vel } else { base });
    let mut best = (f64::INFINITY, Step { look: base, coast: false });
    for middle in [base, along] {
        let side = unit(if middle[1].abs() > 0.98 { [1., 0., 0.] } else { [-middle[2], 0., middle[0]] });
        let up = [side[1] * middle[2] - side[2] * middle[1], side[2] * middle[0] - side[0] * middle[2], side[0] * middle[1] - side[1] * middle[0]];
        for (ring, n) in [(0., 1), (6., 6), (14., 8), (28., 8), (50., 8)] { for i in 0..n {
            let (a, o): (f64, f64) = (i as f64 * std::f64::consts::TAU / n as f64, f64::to_radians(ring));
            let look = add(mul(middle, o.cos()), add(mul(side, o.sin() * a.cos()), mul(up, o.sin() * a.sin())));
            for coast in [false, true] {
                if coast && me.ground < 12. { continue; }
                let (mut p, mut v, mut cost) = ([0f64; 3], me.vel, 0.);
                for k in 0..TICKS {
                    v = glide(v, look);
                    if !coast || me.burning && k < BURNS { v = boost(v, look, 1.); }
                    p = add(p, v);
                    let gap = sub(add(d, mul(place.vel, (k + 1) as f64)), p);
                    // Whoever is ahead can always wait. To be behind is worse.
                    let off = len(gap) + dot(gap, along).max(0.) * LATE;
                    cost += off * if k + 4 > TICKS { 1. } else { 0.25 };
                }
                cost += 5. * len(sub(v, place.vel));
                if cost < best.0 { best = (cost, Step { look, coast }); }
            }
        } }
    }
    best.1
}

#[cfg(test)]
mod tests {
    use super::*;
    use swarm_link::Vec3;

    /// Flies after a place that a player on fireworks would keep, with fireworks that burn as long as the game's do.
    fn drift(start: Vec3, speed: f64) -> (f64, f64) {
        let (mut p, mut v, mut burn): (Vec3, Vec3, i32) = (start, [speed, 0., 0.], 0);
        let (mut worst, mut sum) = (0f64, 0.);
        for t in 0..600 {
            let a = (t as f64 / 60.).sin() * 0.2;
            let vel = [speed * a.cos(), 0., speed * a.sin()];
            let at = [speed * t as f64 * 0.99, 200., 60. * speed * 0.2 * (1. - (t as f64 / 60.).cos())];
            let m = keep(&Me { at: p, vel: v, burning: burn > 0, ground: 100., room: 100. }, Fix { at, vel, t }, t);
            if burn > 0 { burn -= 1; } else if !m.coast { burn = 26; }
            v = glide(v, m.look);
            if burn > 0 { v = boost(v, m.look, 1.); }
            p = add(p, v);
            if t >= 200 { let off = len(sub(p, at)); worst = worst.max(off); sum += off; }
        }
        (worst, sum / 400.)
    }

    // A firework lasts for 26 ticks and goes at its own speed, so the slower the player is, the less this can be helped. Looking
    // further ahead made it no better.
    #[test]
    fn stays_within_a_few_blocks() {
        for (start, speed) in [([0., 200., 0.], 1.6), ([8., 205., 3.], 1.5), ([-6., 198., -4.], 1.3)] { let (worst, usual) = drift(start, speed); assert!(worst < 14. && usual < 9., "{start:?} at {speed}: {worst} at worst, {usual} on average"); }
    }
}
