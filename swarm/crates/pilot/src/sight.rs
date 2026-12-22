//! What a bot makes of the places it's shown of one other player. The server sends one every second tick, but they don't
//! arrive that evenly, and the game's clock is set right about once a second. Taken as they come, a sighting that is a tick
//! late makes a player look a third slower than it is, and a bot that aims by that flies past it.
use crate::{Fix, geo::*};
use std::collections::VecDeque;
use swarm_link::Vec3;

/// Ticks from one place that the server sends to the next.
const BEAT: i64 = 2;
/// Out of sight for longer than this, and how it moved before says nothing about now.
const GAP: i64 = 20;
/// A player that stands still is sent no new places.
const REPEAT: i64 = 10;
/// So many late ones in a row aren't late: the beat has moved.
const LATE: u32 = 4;

#[derive(Clone, Debug, Default)]
pub struct Sight { seen: VecDeque<(i64, Vec3)>, late: u32 }

impl Sight {
    /// To be called on every tick with the place that is shown, and the tick it is taken to be from. True when that is news.
    pub fn see(&mut self, at: Vec3, mut t: i64) -> bool {
        if let Some((last, place)) = self.seen.back().copied() {
            if t <= last || place == at && t - last < REPEAT { return false; }
            if t - last > GAP { self.seen.clear(); self.late = 0; }
            else if (t - last) % BEAT == 0 { self.late = 0; }
            else if t - last > 1 && self.late < LATE { self.late += 1; t -= 1; }
            else {
                // This one is on the beat, so the one before was a tick late.
                self.late = 0;
                if t - last == 1 { self.seen.back_mut().expect("just read").0 -= 1; }
            }
        }
        self.seen.push_back((t, at));
        if self.seen.len() > 24 { self.seen.pop_front(); }
        true
    }

    /// The last place, with the movement since the one before it.
    pub fn fix(&self) -> Option<Fix> {
        let (t, at) = *self.seen.back()?;
        let (then, was) = *self.seen.iter().rev().find(|(x, _)| t - x >= BEAT).unwrap_or(self.seen.front()?);
        Some(Fix { at, vel: if t > then { mul(sub(at, was), 1. / (t - then) as f64) } else { [0.; 3] }, t })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// A player that flies straight, shown on these ticks, one place further each time.
    fn shown(ticks: &[i64]) -> Fix {
        let mut s = Sight::default();
        for (i, t) in ticks.iter().enumerate() { assert!(s.see([3.4 * i as f64, 100., 0.], *t)); }
        s.fix().unwrap()
    }

    #[test]
    fn a_late_place_is_not_a_slow_player() {
        // The first one can be late too, and a clock that was set right is followed after a while.
        for (ticks, t) in [(&[0, 2, 4][..], 4), (&[0, 2, 5], 4), (&[0, 2, 5, 6], 6), (&[1, 2], 2), (&[1, 2, 4], 4), (&[0, 2, 5, 7, 9, 11, 13, 15, 17], 17)] {
            let f = shown(ticks);
            assert!((f.vel[0] - 1.7).abs() < 1e-9 && f.t == t, "{ticks:?} {f:?}");
        }
    }

    #[test]
    fn the_same_place_is_no_news() {
        let mut s = Sight::default();
        assert_eq!([(0., 0), (3., 2), (3., 3), (3., 4), (3., 12)].map(|(x, t)| s.see([x, 0., 0.], t)), [true, true, false, false, true]);
        assert_eq!(s.fix().unwrap().vel, [0.; 3]);
    }
}
