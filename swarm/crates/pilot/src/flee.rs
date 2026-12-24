//! How the flyer of the tests runs away. It takes the way out on which the first bot reaches it latest. The simulator and
//! the real test use this same code, so that their numbers can be compared.
use crate::{CRUISE, geo::*};
use std::f64::consts::PI;
use swarm_link::Vec3;

/// The 416 ways it chooses from.
pub fn ways() -> Vec<Vec3> {
    (-6..=6).flat_map(|p| { let p = p as f64 * 15. * PI / 180.; (0..32).map(move |a| { let y = a as f64 * 2. * PI / 32.; [p.cos() * y.cos(), p.sin(), p.cos() * y.sin()] }) }).collect()
}

/// None when it sees nobody. `here` is where it measures from, `v` how it moves, `bots` where it sees them.
#[allow(clippy::too_many_arguments)]
pub fn escape(p: Vec3, here: Vec3, v: Vec3, bots: &[Vec3], ways: &[Vec3], sight: f64, floor: f64, roof: f64) -> Option<Vec3> {
    let near: Vec<Vec3> = bots.iter().map(|b| sub(*b, here)).filter(|d| len(*d) < sight).collect();
    if near.is_empty() { return None; }
    let (cur, mut best) = (unit(v), (-1., None));
    for u in ways {
        let y = p[1] + u[1] * 20.;
        if y < floor + 3. || y > roof - 3. { continue; }
        let mut m = 1e9f64;
        for d in &near { let q = dot(*u, *d); m = m.min(if q > 0.1 { (dot(*d, *d) / (2. * CRUISE * q)).min(600.) } else { 600. - q }); }
        m += dot(*u, cur) * 0.5;
        if m > best.0 { best = (m, Some(*u)); }
    }
    best.1
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn runs_from_who_it_sees_and_only_from_them() {
        let (w, v) = (ways(), [CRUISE, 0., 0.]);
        let go = |bots: &[Vec3]| escape([0., 76., 0.], [0., 76., 0.], v, bots, &w, 128., 32., 120.);
        assert_eq!(go(&[[200., 76., 0.]]), None);
        assert!(go(&[[60., 76., 0.]]).unwrap()[0] < 0.1);
        assert!(go(&[[60., 76., 0.], [-60., 76., 0.]]).unwrap()[0].abs() < 0.3);
    }
}
