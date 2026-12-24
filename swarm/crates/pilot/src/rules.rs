//! What a hit does in Minecraft 1.21.4. Every number here was measured by running the game's own server, see
//! `src/test/java/baritone/rules`, and the tests below hold them against that.

/// What somebody wears.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Armor { pub points: f64, pub tough: f64, /** Of 25: how much Protection takes off. */ pub ward: f64, pub steady: f64 }
/// Netherite with Protection IV, and an elytra in place of the chestplate.
pub const FLYING: Armor = Armor { points: 12., tough: 9., ward: 12., steady: 0.3 };
pub const PLATED: Armor = Armor { points: 20., tough: 12., ward: 16., steady: 0.4 };

/// What is left of a blow. `resist` is the effect that an enchanted golden apple gives.
pub fn through(raw: f64, a: Armor, resist: bool) -> f64 {
    let left = (a.points - raw / (2. + a.tough / 4.)).clamp(a.points * 0.2, 20.);
    raw * (1. - left / 25.) * if resist { 0.8 } else { 1. } * (1. - a.ward / 25.)
}
/// The blow that takes this much health through that armor.
pub fn blow_for(health: f64, a: Armor, resist: bool) -> f64 {
    let (mut lo, mut hi) = (0., 1000.);
    for _ in 0..40 { let m = (lo + hi) / 2.; if through(m, a, resist) < health { lo = m; } else { hi = m; } }
    hi
}

/// Whoever fell this far without gliding smashes with a mace.
pub const SMASH: f64 = 1.5;
/// What the fall adds to a mace with this level of Density. Nothing for whoever still glides.
pub fn smash(fall: f64, density: f64) -> f64 {
    if fall <= SMASH { return 0.; }
    fall.min(3.) * 4. + (fall.min(8.) - 3.).max(0.) * 2. + (fall - 8.).max(0.) + 0.5 * density * fall
}
/// A mace as it comes down. `charge` runs from 0 right after taking it in hand to 1 after 33 ticks. Fully charged it's critical as well.
pub fn mace(fall: f64, density: f64, charge: f64, gliding: bool) -> f64 {
    let base = if charge > 0.3 { 6. } else { 1. }; // the hand's strength follows what is in it a tick late
    let hit = base * (0.2 + 0.8 * charge * charge) + if gliding { 0. } else { smash(fall, density) };
    if charge > 0.9 && fall > 0. { hit * 1.5 } else { hit }
}
/// A netherite sword with Sharpness V.
pub fn sword(fall: f64, charge: f64) -> f64 { 8. * (0.2 + 0.8 * charge * charge) * if charge > 0.9 && fall > 0. { 1.5 } else { 1. } + 3. * charge }
/// An arrow of a fully drawn bow with Power V, by its speed. `luck` from 0 to 1.
pub fn arrow(speed: f64, luck: f64) -> f64 { let d = (speed * 5.).ceil(); d + (luck * ((d / 2.).floor() + 2.)).floor() }

/// Ticks to full strength.
pub const MACE_TICKS: f64 = 20. / 0.6;
pub const SWORD_TICKS: f64 = 20. / 1.6;
/// Somebody who was hit can't be hurt again for this long, except by a bigger blow, and then only by the difference.
pub const SAFE: i64 = 10;
/// How far the server lets anybody hit, and how far a game does.
pub const SERVER_REACH: f64 = 6.;
pub const REACH: f64 = 3.;
/// An arrow, on every tick after it has moved.
pub fn fly(v: [f64; 3]) -> [f64; 3] { [v[0] * 0.99, v[1] * 0.99 - 0.05, v[2] * 0.99] }
/// A player in the air without an elytra.
pub fn drop(v: [f64; 3]) -> [f64; 3] { [v[0] * 0.91, (v[1] - 0.08) * 0.98, v[2] * 0.91] }

#[cfg(test)]
mod tests {
    use super::*;
    fn near(a: f64, b: f64, by: f64) { assert!((a - b).abs() < by, "{a} is not {b}"); }

    #[test]
    fn a_mace_hits_like_the_games() {
        for (fall, none, flying, full) in [(1.6, 24.6, 9.6136, 3.5140), (3., 38.25, 17.5032, 6.9676), (5., 51.75, 24.3267, 11.4388), (8., 72., 33.8458, 20.1139), (12., 93., 43.7174, 28.1232), (40., 240., 112.8192, 72.5760), (150., 817.5, 384.2904, 247.2120)] {
            let raw = mace(fall, 5., 1., false);
            near(raw, none, 0.01); near(through(raw, FLYING, false), flying, 0.01); near(through(raw, PLATED, false), full, 0.01);
        }
        near(through(mace(12., 0., 1., false), FLYING, false), 22.5638, 0.01);
        near(through(mace(30., 0., 1., true), FLYING, false), 2.83, 0.01);
        // Taken in hand a moment ago.
        for (fall, flying) in [(5., 12.3485), (8., 20.3080), (12., 26.8891), (20., 40.0513), (40., 72.9569)] { near(through(mace(fall, 5., 0., false), FLYING, false), flying, 0.7); }
    }
    #[test]
    fn a_sword_and_an_arrow_too() {
        near(through(sword(0., 1.), FLYING, false), 3.5666, 0.01); near(through(sword(5., 1.), FLYING, false), 5.1572, 0.01); near(through(sword(5., 1.), PLATED, false), 1.7280, 0.01);
        let mean = |v: f64| (0..100).map(|i| through(arrow(v, i as f64 / 100.), FLYING, false)).sum::<f64>() / 100.;
        // It had flown ten blocks.
        // Ten to twenty shots each, so within a deviation or so.
        for (start, took) in [(3., 7.03), (4.68, 11.77), (5.2, 13.7), (5.6, 14.76)] { near(mean(start * 0.975), took, 1.1); }
    }
    #[test]
    fn finds_the_blow_for_somebody() { near(through(blow_for(20., FLYING, false), FLYING, false), 20., 1e-6); }
}
