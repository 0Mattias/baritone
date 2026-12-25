//! What the brain remembers. Baritone itself only keeps the shape of the land and a few kinds of blocks, so trees, animals and ores have to be
//! remembered here.

use crate::sight::{Dim, Seen, Sight, Spot};
use crate::things::{Bag, Item};
use std::collections::{HashMap, HashSet};

#[derive(Clone, Copy, PartialEq, Debug)]
pub struct Known {
    pub x: f64,
    pub z: f64,
    pub n: u32,
    /// Don't go there before this time, it didn't work
    pub not_before: f64,
}

/// Where the bot died and what it had
#[derive(Clone, Debug)]
pub struct Lost {
    pub dim: Dim,
    pub x: f64,
    pub z: f64,
    pub deep: f64,
    pub at: f64,
    pub bag: Bag,
    pub tries: u32,
}

#[derive(Default)]
pub struct Memory {
    spots: HashMap<(Dim, Spot), Vec<Known>>,
    /// Which chunks it has seen, in squares of 4 by 4
    pub seen: HashSet<(Dim, i32, i32)>,
    pub chunks: u32,
    pub water: HashSet<(i32, i32)>,
    pub stash: Option<(f64, f64)>,
    pub stashed: Bag,
    pub overworld_portal: Option<(f64, f64)>,
    pub nether_portal: Option<(f64, f64)>,
    pub bed: Option<(f64, f64)>,
    pub lost: Option<Lost>,
    pub rays: Vec<(f64, f64, f64)>,
    pub stronghold: Option<(f64, f64)>,
    /// How many eyes the portal still needs
    pub missing_eyes: Option<u32>,
    pub end_open: bool,
    pub deaths: u32,
    /// Where it has died, and when. Twice in the same place is enough
    pub graves: Vec<(Dim, f64, f64, f64)>,
    /// Where one of its crew is already at it
    pub taken: Vec<(Dim, Spot, f64, f64)>,
    /// For the others: what turned out not to be there, and where it has been for the first time
    pub gone: Vec<(Dim, Spot, f64, f64)>,
    pub new_squares: Vec<(Dim, i32, i32)>,
    /// Where pillagers were about, and when. There are always more of them
    pub camps: Vec<(f64, f64, f64)>,
}

impl Memory {
    pub fn learn(&mut self, dim: Dim, seen: &[Seen]) {
        for s in seen {
            if s.spot == Spot::Frames {
                self.missing_eyes = Some(s.n - 1);
                self.stronghold = Some((s.x, s.z));
            }
            if s.spot == Spot::Water && dim == Dim::Overworld {
                self.water.insert(((s.x / 16.0).floor() as i32, (s.z / 16.0).floor() as i32));
            }
            let list = self.spots.entry((dim, s.spot)).or_default();
            match list.iter_mut().find(|k| k.x == s.x && k.z == s.z).filter(|_| s.spot != Spot::Water) {
                Some(k) => k.n = s.n,
                None if s.n > 0 => list.push(Known { x: s.x, z: s.z, n: s.n, not_before: 0.0 }),
                None => {}
            }
            // ores are everywhere. the newest few hundred are plenty
            if list.len() > 400 && matches!(s.spot, Spot::Coal | Spot::Iron | Spot::Gold | Spot::Diamond | Spot::Gravel | Spot::Logs) {
                list.drain(..100);
            }
        }
    }

    pub fn near(&self, s: &Sight, spot: Spot, least: u32) -> Option<Known> {
        let far = |k: &Known| (k.x - s.x).hypot(k.z - s.z);
        self.spots.get(&(s.dim, spot))?.iter().filter(|k| k.n >= least && k.not_before <= s.t && !self.is_bad(s.dim, k.x, k.z, s.t) && !self.is_taken(s.dim, spot, k)).min_by(|a, b| far(a).total_cmp(&far(b))).copied()
    }

    /// The nearest one that somebody has nothing against
    pub fn near_but(&self, s: &Sight, spot: Spot, good: impl Fn(&Known) -> bool) -> Option<Known> {
        let far = |k: &Known| (k.x - s.x).hypot(k.z - s.z);
        self.spots.get(&(s.dim, spot))?.iter().filter(|k| k.n > 0 && good(k) && !self.is_bad(s.dim, k.x, k.z, s.t)).min_by(|a, b| far(a).total_cmp(&far(b))).copied()
    }

    /// Whether something waits there that has killed it more than once lately
    pub fn is_bad(&self, dim: Dim, x: f64, z: f64, now: f64) -> bool {
        dim == Dim::Overworld && self.camps.iter().any(|c| (c.0 - x).hypot(c.1 - z) < 80.0 && now - c.2 < 2400.0)
            || self.graves.iter().filter(|g| g.0 == dim && (g.1 - x).hypot(g.2 - z) < 48.0 && now - g.3 < 1200.0).count() > 1
    }

    fn is_taken(&self, dim: Dim, spot: Spot, k: &Known) -> bool {
        self.taken.iter().any(|t| t.0 == dim && t.1 == spot && (t.2 - k.x).hypot(t.3 - k.z) < 20.0)
    }

    pub fn any(&self, dim: Dim, spot: Spot) -> bool {
        self.spots.get(&(dim, spot)).is_some_and(|l| l.iter().any(|k| k.n > 0))
    }

    /// Whether one of them is in the chunk with this place
    pub fn is_at(&self, dim: Dim, spot: Spot, x: f64, z: f64) -> bool {
        let mid = |v: f64| (v / 16.0).floor() * 16.0 + 8.0;
        self.spots.get(&(dim, spot)).is_some_and(|l| l.iter().any(|k| k.n > 0 && k.x == mid(x) && k.z == mid(z)))
    }

    pub fn avoid(&mut self, dim: Dim, spot: Spot, x: f64, z: f64, until: f64) {
        if let Some(k) = self.spots.get_mut(&(dim, spot)).and_then(|l| l.iter_mut().find(|k| k.x == x && k.z == z)) {
            k.not_before = until;
        }
    }

    pub fn forget(&mut self, dim: Dim, spot: Spot, x: f64, z: f64) {
        self.gone.push((dim, spot, x, z));
        self.drop_spot(dim, spot, x, z);
    }

    pub fn drop_spot(&mut self, dim: Dim, spot: Spot, x: f64, z: f64) {
        if let Some(l) = self.spots.get_mut(&(dim, spot)) {
            l.retain(|k| k.x != x || k.z != z);
        }
    }

    pub fn stashed(&self, item: Item) -> u32 {
        if self.stash.is_some() { self.stashed.count(item) } else { 0 }
    }
}
