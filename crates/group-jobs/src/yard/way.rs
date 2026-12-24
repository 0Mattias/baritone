//! How a made-up bot finds its way: steps like Baritone's, with the time each takes. Like Baritone it takes no notice of other
//! players until it runs into one.

use super::rules::*;
use super::world::{Block, World};
use crate::{Area, Pos};
use std::cmp::Reverse;
use std::collections::{BinaryHeap, HashMap};
use std::hash::{BuildHasherDefault, Hasher};
use std::rc::Rc;

/// A quick hash for places. Nobody here wants to fool it.
#[derive(Default)]
pub struct Quick(u64);
impl Hasher for Quick {
    fn finish(&self) -> u64 { self.0 ^ (self.0 >> 29) }
    fn write(&mut self, b: &[u8]) { for b in b { self.write_i32(i32::from(*b)); } }
    fn write_i32(&mut self, v: i32) { self.0 = (self.0.rotate_left(21) ^ v as u32 as u64).wrapping_mul(0x9E37_79B9_7F4A_7C15); }
}
type Map<V> = HashMap<Pos, V, BuildHasherDefault<Quick>>;

/// The plan of a building as a grid, so that a bot can look things up fast.
#[derive(Debug, PartialEq)]
pub struct Grid { pub area: Area, want: Vec<Block> }
impl Grid {
    pub fn new(site: &crate::plan::Site) -> Grid {
        let [x, y, z] = site.area.size();
        let mut g = Grid { area: site.area, want: vec![Block::Air; (x * y * z) as usize] };
        for (p, b) in &site.want { let i = g.i(*p); g.want[i] = Block::made(b); }
        g
    }
    fn i(&self, p: Pos) -> usize { let [x, _, z] = self.area.size(); (((p.y - self.area.min.y) * z + p.z - self.area.min.z) * x + p.x - self.area.min.x) as usize }
    /// What should be here. None outside.
    pub fn want(&self, p: Pos) -> Option<Block> { self.area.has(p).then(|| self.want[self.i(p)]) }
}

/// What a bot may do to get somewhere.
pub struct Leave<'a> {
    pub world: &'a World,
    /// Buildings that it knows of. What is right in them stays.
    pub sites: &'a [Rc<Grid>],
    /// Its own part. Blocks that belong there can be put there on the way.
    pub mine: Option<Area>,
    /// Parts of others.
    pub off: &'a [Area],
    pub scaffold: bool,
    /// Where it has just run into somebody and couldn't put anything.
    pub taken: Option<Pos>,
    pub has: &'a dyn Fn(Block) -> bool,
    /// Dig through what is right, if there is no other way.
    pub force: bool,
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Step { pub to: Pos, pub cost: f64, /** What planning adds to that, to do it only when it's worth it. */ pub dear: f64, pub put: Option<(Pos, Block)>, pub dig: [Option<Pos>; 2], pub flat: bool }

impl Leave<'_> {
    fn off(&self, p: Pos) -> bool { self.off.iter().any(|a| a.has(p)) }
    fn right(&self, p: Pos) -> bool { let b = self.world.get(p); self.sites.iter().any(|s| s.want(p).is_some_and(|w| w == b && w != Block::Air)) }
    /// What it would put here to stand on, and how dear that is.
    fn put(&self, p: Pos) -> Option<(Block, f64)> {
        if !self.world.free(p) || self.off(p) || self.taken == Some(p) { return None; }
        let want = self.sites.iter().find_map(|s| s.want(p));
        if let Some(w) = want && w != Block::Air && self.mine.is_some_and(|m| m.has(p)) && (self.has)(w) { return Some((w, 0.)); }
        if !self.scaffold || matches!(self.world.get(p), Block::Wheat(_)) { return None; }
        // Dirt where something else belongs has to be dug away again.
        Some((Block::Dirt, if want.is_some_and(|w| w != Block::Air) { 60. } else { 20. }))
    }
    /// Whether it may dig here, and how long that takes.
    fn dig(&self, p: Pos) -> Option<(Option<Pos>, f64, f64)> {
        let b = self.world.get(p);
        if b.free() { return Some((None, 0., 0.)); }
        if !matches!(b, Block::Dirt | Block::Made(_)) || p.y < 3 || self.off(p) { return None; }
        if self.right(p) { return self.force.then_some((Some(p), DIG, 400.)); }
        // Nothing but what is known to be wrong, or scaffolding.
        (b == Block::Dirt || self.sites.iter().any(|s| s.area.has(p))).then_some((Some(p), DIG, 4.))
    }
    /// All steps from here. The bot stands here, whatever the world says: it may have put something under itself on the way.
    pub fn steps(&self, p: Pos, out: &mut Vec<Step>) {
        let w = self.world;
        out.clear();
        for n in p.sides() {
            // Level, digging through what is in the way.
            if let (Some((a, ca, da)), Some((b, cb, db))) = (self.dig(n), self.dig(n.up(1))) {
                let (cost, dear) = (WALK + ca + cb, da + db);
                if w.solid(n.down(1)) { out.push(Step { to: n, cost, dear, put: None, dig: [a, b], flat: a.is_none() && b.is_none() }); }
                else {
                    if let Some((put, more)) = self.put(n.down(1)) { out.push(Step { to: n, cost: BRIDGE + ca + cb, dear: dear + more, put: Some((n.down(1), put)), dig: [a, b], flat: false }); }
                    // Down.
                    if a.is_none() && b.is_none() { for k in 1..=BUCKET_FALL { let q = n.down(k); if !w.free(q) { break; } if w.solid(q.down(1)) { out.push(Step { to: q, cost: WALK + DROP + 2. * f64::from(k - 1) + if k > FALL { BUCKET } else { 0. }, dear: if k > FALL { 10. } else { 0. }, put: None, dig: [None; 2], flat: false }); break; } } }
                }
            }
            // Up.
            if w.solid(n) && w.free(p.up(2)) && let (Some((a, ca, da)), Some((b, cb, db))) = (self.dig(n.up(1)), self.dig(n.up(2))) { out.push(Step { to: n.up(1), cost: CLIMB + ca + cb, dear: da + db, put: None, dig: [a, b], flat: false }); }
        }
        // Across a corner.
        for (x, z) in [(1, 1), (1, -1), (-1, 1), (-1, -1)] {
            let n = p.add(x, 0, z);
            if w.stand(n) && [p.add(x, 0, 0), p.add(0, 0, z)].iter().all(|q| w.free(*q) && w.free(q.up(1))) { out.push(Step { to: n, cost: WALK * std::f64::consts::SQRT_2, dear: 0., put: None, dig: [None; 2], flat: true }); }
        }
        // Straight up on something put under the feet, and straight down through it.
        if w.free(p.up(2)) && let Some((put, more)) = self.put(p) { out.push(Step { to: p.up(1), cost: PILLAR, dear: more, put: Some((p, put)), dig: [None; 2], flat: false }); }
        let d = p.down(1);
        if w.solid(d) && w.solid(d.down(1)) && let Some((dig, cost, dear)) = self.dig(d) { out.push(Step { to: d, cost: cost + DROP, dear, put: None, dig: [dig, None], flat: false }); }
    }
}

/// The cheapest way to any goal. `goal` says what it costs on top to end up there. None if there is no way, or it's further
/// than `most` places.
pub fn find(l: &Leave, from: Pos, goals: &HashMap<Pos, f64>, most: usize) -> Option<Vec<Step>> {
    if goals.is_empty() { return None; }
    // Never wrong about the rest of the way, so the first way found is the best: the box round all goals.
    let near = Area::round(goals.keys().copied())?;
    let least = goals.values().copied().fold(f64::MAX, f64::min);
    let rest = |p: Pos| near.away(p) * WALK * 0.99 + least;
    let mut best: Map<(f64, Option<(Pos, Step)>)> = Map::default();
    best.insert(from, (0., None));
    let mut open = BinaryHeap::from([Reverse((Num(rest(from)), from, false))]);
    let mut steps = vec![];
    let mut seen = 0;
    while let Some(Reverse((Num(f), p, end))) = open.pop() {
        if end {
            let mut way = vec![];
            let mut p = p;
            while let Some((before, s)) = best[&p].1 { way.push(s); p = before; }
            way.reverse();
            return Some(way);
        }
        let g = best[&p].0;
        if f > g + rest(p) + 1e-6 { continue; }
        if let Some(c) = goals.get(&p) { open.push(Reverse((Num(g + c), p, true))); }
        seen += 1;
        if seen > most { return None; }
        l.steps(p, &mut steps);
        for s in &steps {
            let n = g + s.cost + s.dear;
            if best.get(&s.to).is_none_or(|b| n < b.0 - 1e-9) { best.insert(s.to, (n, Some((p, *s)))); open.push(Reverse((Num(n + rest(s.to)), s.to, false))); }
        }
    }
    None
}

#[derive(PartialEq, Clone, Copy)]
struct Num(f64);
impl Eq for Num {}
impl PartialOrd for Num { fn partial_cmp(&self, o: &Num) -> Option<std::cmp::Ordering> { Some(self.cmp(o)) } }
impl Ord for Num { fn cmp(&self, o: &Num) -> std::cmp::Ordering { self.0.total_cmp(&o.0) } }

#[cfg(test)]
mod tests {
    use super::*;
    use crate::place::at;
    fn go(w: &World, from: Pos, to: Pos, scaffold: bool) -> Option<Vec<Step>> { find(&Leave { world: w, sites: &[], mine: None, off: &[], scaffold, taken: None, has: &|_| false, force: false }, from, &HashMap::from([(to, 0.)]), 50_000) }
    #[test]
    fn round_over_and_up() {
        let mut w = World::flat(20, 12, 20, 1);
        assert_eq!(go(&w, at(2, 3, 2), at(8, 3, 2), false).unwrap().len(), 6);
        // A wall three high: round it without blocks, or over it.
        for z in 0..19 { for y in 3..6 { w.set(at(5, y, z), Block::made("bricks")); } }
        let round = go(&w, at(2, 3, 2), at(8, 3, 2), false).unwrap();
        assert!(round.iter().any(|s| s.to.z == 19));
        let over = go(&w, at(2, 3, 2), at(8, 3, 2), true).unwrap();
        assert!(over.iter().any(|s| s.put.is_some()) && over.len() < round.len(), "{over:?}");
        // A roof 10 up is reached on a pillar.
        w.set(at(12, 7, 12), Block::made("bricks"));
        let up = go(&w, at(14, 3, 14), at(12, 8, 12), true).unwrap();
        assert!(up.iter().filter(|s| s.put.is_some()).count() >= 3);
        assert_eq!(go(&w, at(14, 3, 14), at(12, 8, 12), false), None);
    }
}
