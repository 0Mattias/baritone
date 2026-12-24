//! What the game does with a hit. Every number here was measured in the game's own server, 1.21.4, and the tests repeat that.

/// Armor, toughness, and the points of Protection. With an elytra there is no chestplate.
#[derive(Clone, Copy, Debug)]
pub struct Armor { pub points: f64, pub tough: f64, pub protection: f64 }
pub const FLYING: Armor = Armor { points: 12., tough: 9., protection: 12. };
pub const FULL: Armor = Armor { points: 20., tough: 12., protection: 16. };

/// A mace with Density V, ready to strike, by somebody who falls and doesn't glide or sprint.
pub fn smash(fell: f64) -> f64 {
    if fell <= 0. { return 6.; }
    let bonus = if fell > 1.5 { 4. * fell.min(3.) + 2. * (fell - 3.).clamp(0., 5.) + (fell - 8.).max(0.) + 2.5 * fell } else { 0. };
    (6. + bonus) * 1.5
}
pub fn after(raw: f64, a: Armor) -> f64 { raw * (1. - (a.points - raw / (2. + a.tough / 4.)).clamp(a.points * 0.2, 20.) / 25.) * (1. - a.protection / 25.) }

#[derive(Clone, Debug)]
pub struct Life { pub hp: f64, pub absorbs: f64, pub totems: u32, /** Ticks until the next one is in its hand. */ pub empty: i64, pub refill: i64, pub armor: Armor, pub safe: i64, pub last: f64, pub regen: i64, pub popped: u32 }
impl Life {
    pub fn new(hp: f64, totems: u32, refill: i64, armor: Armor) -> Life { Life { hp, absorbs: 0., totems, empty: 0, refill, armor, safe: 0, last: 0., regen: 0, popped: 0 } }
    pub fn dead(&self) -> bool { self.hp <= 0. }
    pub fn tick(&mut self) {
        self.safe -= 1; self.empty -= 1;
        if self.regen > 0 { self.regen -= 1; if self.regen % 25 == 0 { self.hp = (self.hp + 1.).min(20.); } }
    }
    /// Within half a second of a hit only what a harder one does on top counts.
    pub fn hit(&mut self, raw: f64) -> bool {
        if self.dead() { return false; }
        let by = if self.safe > 10 { if raw <= self.last { return false; } raw - self.last } else { self.safe = 20; raw };
        self.last = raw;
        let by = after(by, self.armor);
        let taken = by.min(self.absorbs);
        self.absorbs -= taken;
        self.hp -= by - taken;
        if self.hp <= 0. && self.totems > 0 && self.empty <= 0 { self.totems -= 1; self.popped += 1; (self.hp, self.absorbs, self.regen, self.empty) = (1., 8., 900, self.refill); }
        true
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hits_as_hard_as_the_game() {
        for (fell, flying, full) in [(1.6, 9.6136, 3.5140), (3., 17.5032, 6.9676), (5., 24.3267, 11.4388), (8., 33.8458, 20.1139), (12., 43.7174, 28.1232), (20., 63.4608, 40.8240), (80., 211.5360, 136.0800)] {
            assert!((after(smash(fell), FLYING) - flying).abs() < 0.01 && (after(smash(fell), FULL) - full).abs() < 0.01, "{fell}: {} {}", after(smash(fell), FLYING), after(smash(fell), FULL));
        }
    }

    /// Three who step off together, as it went in the game, by how soon the next totem is in hand.
    #[test]
    fn rising_blows_get_past_a_totem_as_in_the_game() {
        for (refill, armor, dies) in [(1, FLYING, false), (3, FLYING, false), (5, FLYING, true), (8, FLYING, true), (100, FLYING, true), (1, FULL, false), (8, FULL, false), (100, FULL, false)] {
            let mut l = Life::new(20., 9, refill, armor);
            for t in 1..40 { l.tick(); for (at, fell) in [(11, 4.8445), (17, 10.8065), (21, 15.9095)] { if t == at { l.hit(smash(fell)); } } }
            assert_eq!(l.dead(), dies, "{refill} {l:?}");
        }
    }
}
