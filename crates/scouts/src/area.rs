//! What to look at. In chunks, because that is what a server sends.

use serde::{Deserialize, Serialize};
use std::fmt;

/// Land to look at, in blocks. Both ends belong to it.
#[derive(Clone, Copy, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Area {
    /// Two corners: x and z.
    Box([i32; 2], [i32; 2]),
    /// A middle and how far around it.
    Round([i32; 2], i32),
}

/// So many chunks at once are enough for days, and more would only fill the memory.
pub const MOST: i64 = 4_000_000;

impl Area {
    /// A strip from a place on in one direction: `far` blocks long and `wide` across.
    pub fn strip(from: [i32; 2], way: Way, far: i32, wide: i32) -> Area {
        let (a, w) = (from, wide / 2);
        match way {
            Way::North => Area::Box([a[0] - w, a[1] - far], [a[0] + w, a[1]]),
            Way::South => Area::Box([a[0] - w, a[1]], [a[0] + w, a[1] + far]),
            Way::West => Area::Box([a[0] - far, a[1] - w], [a[0], a[1] + w]),
            Way::East => Area::Box([a[0], a[1] - w], [a[0] + far, a[1] + w]),
        }
    }
    /// The first and the last chunk each way, both included.
    pub fn chunks(&self) -> [[i32; 2]; 2] {
        let (a, b) = match *self { Area::Box(a, b) => ([a[0].min(b[0]), a[1].min(b[1])], [a[0].max(b[0]), a[1].max(b[1])]), Area::Round(m, r) => ([m[0].saturating_sub(r), m[1].saturating_sub(r)], [m[0].saturating_add(r), m[1].saturating_add(r)]) };
        [a.map(|v| v >> 4), b.map(|v| v >> 4)]
    }
    pub fn holds(&self, c: [i32; 2]) -> bool {
        let [a, b] = self.chunks();
        if (0..2).any(|i| c[i] < a[i] || c[i] > b[i]) { return false; }
        match *self {
            Area::Box(..) => true,
            Area::Round(m, r) => { let d = [0, 1].map(|i| (c[i] * 16 + 8 - m[i]) as f64); d[0].hypot(d[1]) <= r as f64 + 8. }
        }
    }
    pub fn middle(&self) -> [i32; 2] { match *self { Area::Box(a, b) => [(a[0] + b[0]) / 2, (a[1] + b[1]) / 2], Area::Round(m, _) => m } }
    pub fn check(&self) -> Result<(), String> {
        let far = match *self { Area::Box(a, b) => a.into_iter().chain(b).map(i32::unsigned_abs).max().unwrap_or(0), Area::Round(m, r) => { if r <= 0 { return Err("the radius has to be more than nothing".into()); } m.into_iter().map(i32::unsigned_abs).max().unwrap_or(0).saturating_add(r as u32) } };
        if far > 29_999_000 { return Err("that is outside of the world".into()); }
        let [a, b] = self.chunks();
        if (b[0] - a[0] + 1) as i64 * (b[1] - a[1] + 1) as i64 > MOST { return Err("that is too much land for one order. Take a part of it first".into()); }
        Ok(())
    }
}

impl fmt::Display for Area {
    fn fmt(&self, f: &mut fmt::Formatter) -> fmt::Result {
        match self { Area::Box(a, b) => write!(f, "{} {} to {} {}", a[0], a[1], b[0], b[1]), Area::Round(m, r) => write!(f, "{r} around {} {}", m[0], m[1]) }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Way { North, South, West, East }
impl Way {
    pub fn name(self) -> &'static str { match self { Way::North => "north", Way::South => "south", Way::West => "west", Way::East => "east" } }
    pub fn read(s: &str) -> Option<Way> { Some(match s.to_lowercase().as_str() { "north" | "n" => Way::North, "south" | "s" => Way::South, "west" | "w" => Way::West, "east" | "e" => Way::East, _ => return None }) }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn areas_hold_what_they_say() {
        let b = Area::Box([100, -5], [-20, 40]);
        assert_eq!(b.chunks(), [[-2, -1], [6, 2]]);
        assert!(b.holds([-2, -1]) && b.holds([6, 2]) && !b.holds([7, 2]) && !b.holds([0, 3]));
        let r = Area::Round([0, 0], 160);
        assert!(r.holds([0, 0]) && r.holds([9, 0]) && !r.holds([9, 9]));
        assert_eq!(Area::strip([0, 0], Way::North, 1000, 200), Area::Box([-100, -1000], [100, 0]));
        assert!(Area::Round([0, 0], 0).check().is_err() && Area::Box([0, 0], [i32::MAX, 0]).check().is_err() && Area::Box([-100_000, -100_000], [100_000, 100_000]).check().is_err());
        assert!(Area::Round([5000, 5000], 8000).check().is_ok());
    }
}
