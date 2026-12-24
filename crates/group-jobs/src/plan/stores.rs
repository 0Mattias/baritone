//! What is in the chests, as far as anybody knows, and what of it is spoken for. Two bots are never sent for the same last stack.

use super::words::*;
use crate::Pos;
use std::collections::BTreeMap;

#[derive(Clone, Debug, Default)]
pub struct Chest {
    /// None until somebody has opened it.
    pub holds: Option<Goods>,
    pub room: u32,
    pub seen: i64,
    booked: BTreeMap<Task, Goods>,
    /// Nobody could get to it, and when that was. Until somebody tries again it's as if it weren't there.
    shut: Option<i64>,
}
/// Ticks until somebody tries again. Also for one that was full.
const SHUT: i64 = 600;
#[derive(Clone, Debug, Default)]
pub struct Stores { chests: BTreeMap<Pos, Chest>, now: i64 }

impl Stores {
    pub fn new(at: impl IntoIterator<Item = Pos>) -> Stores { Stores { chests: at.into_iter().map(|p| (p, Chest::default())).collect(), now: 0 } }
    /// Another chest. Nobody has looked into it yet.
    pub fn add(&mut self, at: Pos) { self.chests.entry(at).or_default(); }
    pub fn is_empty(&self) -> bool { self.chests.is_empty() }
    pub fn chests(&self) -> impl Iterator<Item = (&Pos, &Chest)> { self.chests.iter() }
    pub(super) fn opened(&mut self, at: Pos, holds: Goods, room: u32, t: i64) {
        let c = self.chests.entry(at).or_default();
        if c.holds.is_none() || t >= c.seen { c.holds = Some(holds); c.room = room; c.seen = t; c.shut = None; }
    }
    pub(super) fn shut(&mut self, at: Pos, now: i64) { if let Some(c) = self.chests.get_mut(&at) { c.shut.get_or_insert(now); } }
    pub(super) fn try_again(&mut self, now: i64) { self.now = now; for c in self.chests.values_mut() { if c.shut.is_some_and(|t| now - t > SHUT) { c.shut = None; } } }
    /// Says which ones nobody can get to, if there are any.
    pub fn out_of_reach(&self) -> String { self.chests.iter().filter(|(_, c)| c.shut.is_some()).map(|(p, _)| format!(". Nobody can get to the chest at {} {} {}", p.x, p.y, p.z)).collect() }
    /// What nobody else is on the way for. None if nobody has looked yet.
    pub fn free(&self, at: Pos, me: Option<Task>) -> Option<Goods> {
        let c = self.chests.get(&at).filter(|c| c.shut.is_none())?;
        let mut g = c.holds.clone()?;
        for (_, b) in c.booked.iter().filter(|(t, _)| Some(**t) != me) { g = without(&g, b); }
        Some(g)
    }
    /// All chests together.
    pub fn all_free(&self) -> Goods { let mut g = Goods::new(); for p in self.chests.keys() { if let Some(f) = self.free(*p, None) { plus(&mut g, &f); } } g }
    pub fn unknown(&self) -> bool { self.chests.values().any(|c| c.holds.is_none() && c.shut.is_none()) }
    /// The chest that has most of what is wanted, and what to take from it. One that nobody has opened is worth a look if no
    /// other has anything.
    pub fn find(&self, want: &Goods, near: Pos) -> Option<(Pos, Goods)> {
        if want.is_empty() { return None; }
        let best = self.chests.keys().filter_map(|p| { let g = both(want, &self.free(*p, None)?); (!g.is_empty()).then_some((*p, g)) }).max_by(|a, b| (total(&a.1) as f64 - a.0.far(near) * 0.1).total_cmp(&(total(&b.1) as f64 - b.0.far(near) * 0.1)));
        // One bot at a time goes to look.
        best.or_else(|| self.chests.iter().filter(|(_, c)| c.holds.is_none() && c.booked.is_empty() && c.shut.is_none()).map(|(p, _)| *p).min_by(|a, b| a.far(near).total_cmp(&b.far(near))).map(|p| (p, want.clone())))
    }
    /// The one that was opened longest ago, to see whether somebody has put something in.
    pub fn stalest(&self) -> Option<(Pos, i64)> { self.chests.iter().filter(|(_, c)| c.booked.is_empty() && c.shut.is_none()).map(|(p, c)| (*p, c.seen)).min_by_key(|(_, t)| *t) }
    /// The nearest with room, as far as anybody knows.
    pub fn put(&self, near: Pos) -> Option<Pos> { self.chests.iter().filter(|(_, c)| c.shut.is_none() && (c.holds.is_none() || c.room > 2 || self.now - c.seen > SHUT)).map(|(p, _)| *p).min_by(|a, b| a.far(near).total_cmp(&b.far(near))) }
    pub fn book(&mut self, at: Pos, task: Task, goods: Goods) { if let Some(c) = self.chests.get_mut(&at) { c.booked.insert(task, goods); } }
    pub fn forget(&mut self, task: Task) { for c in self.chests.values_mut() { c.booked.remove(&task); } }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::place::at;
    fn g(w: &[(&str, u32)]) -> Goods { w.iter().map(|(k, n)| ((*k).into(), *n)).collect() }
    #[test]
    fn nobody_is_sent_for_what_is_spoken_for() {
        let (a, b) = (at(0, 0, 0), at(50, 0, 0));
        let mut s = Stores::new([a, b]);
        s.opened(a, g(&[("glass", 10)]), 5, 1);
        s.opened(b, g(&[("glass", 3), ("log", 64)]), 5, 1);
        assert_eq!(s.find(&g(&[("glass", 8)]), a), Some((a, g(&[("glass", 8)]))));
        s.book(a, 7, g(&[("glass", 8)]));
        assert_eq!(s.find(&g(&[("glass", 8)]), a), Some((a, g(&[("glass", 2)]))));
        s.book(a, 8, g(&[("glass", 2)]));
        assert_eq!(s.find(&g(&[("glass", 8)]), a), Some((b, g(&[("glass", 3)]))));
        s.book(b, 9, g(&[("glass", 3)]));
        assert_eq!(s.find(&g(&[("glass", 8)]), a), None);
        s.forget(7);
        assert_eq!(total(&s.all_free()), 8 + 64);
    }
}
