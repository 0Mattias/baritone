//! Blocks, chests, things lying about and plants that grow.

use super::{dice::Dice, rules};
use crate::place::at;
use crate::plan::words::*;
use crate::{Area, Pos};
use std::cmp::Reverse;
use std::collections::{BTreeMap, BinaryHeap};

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum Block { Air, Grass, Dirt, Stone, Sand, Path, Water, Farmland, Chest, Wheat(u8), Made(u8) }
/// Building blocks that the yard knows.
pub const MADE: &[&str] = &["cobblestone", "oak_planks", "oak_log", "glass", "deepslate_tiles", "bricks", "stone_bricks", "spruce_planks"];
/// More kinds than a bag has slots.
pub const COLORED: &[&str] = &["white_wool", "orange_wool", "magenta_wool", "light_blue_wool", "yellow_wool", "lime_wool", "pink_wool", "gray_wool", "light_gray_wool", "cyan_wool", "purple_wool", "blue_wool", "brown_wool", "green_wool", "red_wool", "black_wool", "white_concrete", "orange_concrete", "magenta_concrete", "light_blue_concrete", "yellow_concrete", "lime_concrete", "pink_concrete", "gray_concrete", "light_gray_concrete", "cyan_concrete", "purple_concrete", "blue_concrete", "brown_concrete", "green_concrete", "red_concrete", "black_concrete", "white_terracotta", "orange_terracotta", "magenta_terracotta", "light_blue_terracotta", "yellow_terracotta", "lime_terracotta", "pink_terracotta", "gray_terracotta", "light_gray_terracotta", "cyan_terracotta", "purple_terracotta", "blue_terracotta", "brown_terracotta", "green_terracotta", "red_terracotta", "black_terracotta", "oak_door"];

impl Block {
    pub fn name(self) -> String {
        match self { Block::Air => "air", Block::Grass => "grass", Block::Dirt => "dirt", Block::Stone => "stone", Block::Sand => "sand", Block::Path => "path", Block::Water => "water", Block::Farmland => "farmland", Block::Chest => "chest", Block::Wheat(n) => return format!("wheat{n}"), Block::Made(i) => MADE.get(i as usize).unwrap_or_else(|| &COLORED[i as usize - MADE.len()]) }.into()
    }
    pub fn made(name: &str) -> Block { if name == "dirt" { return Block::Dirt; } Block::Made(MADE.iter().chain(COLORED).position(|m| *m == name).unwrap_or_else(|| panic!("the yard has no {name}")) as u8) }
    pub fn solid(self) -> bool { !matches!(self, Block::Air | Block::Water | Block::Wheat(_)) }
    /// Room for a bot. Water isn't: these bots don't swim.
    pub fn free(self) -> bool { matches!(self, Block::Air | Block::Wheat(_)) }
}

#[derive(Clone, Debug)]
pub struct Drop { pub at: Pos, pub item: Item, pub n: u32, pub t: i64 }

pub struct World {
    size: [i32; 3],
    blocks: Vec<Block>,
    pub chests: BTreeMap<Pos, Goods>,
    pub drops: Vec<Drop>,
    grows: BinaryHeap<Reverse<(i64, Pos)>>,
    pub dice: Dice,
    /// Things that lay about too long, or fell into nothing.
    pub gone: Goods,
}
/// Slots of a double chest.
pub const CHEST: u32 = 54;

pub fn slots(g: &Goods) -> u32 { g.iter().map(|(k, n)| if &**k == "fishing_rod" { *n } else { n.div_ceil(64) }).sum() }

/// How many more of this fit in so many slots. Rods don't stack.
pub fn space(g: &Goods, item: &str, most: u32) -> u32 {
    let free = most.saturating_sub(slots(g));
    if item == "fishing_rod" { free } else { free * 64 + (64 - have(g, item) % 64) % 64 }
}

impl World {
    /// Flat grass. Feet are at height 3.
    pub fn flat(x: i32, y: i32, z: i32, seed: u64) -> World {
        let mut w = World { size: [x, y, z], blocks: vec![Block::Air; (x * y * z) as usize], chests: BTreeMap::new(), drops: vec![], grows: BinaryHeap::new(), dice: Dice::new(seed), gone: Goods::new() };
        for p in Area::new(at(0, 0, 0), at(x - 1, 2, z - 1)).all() { w.set(p, [Block::Stone, Block::Dirt, Block::Grass][p.y as usize]); }
        w
    }
    pub fn all(&self) -> Area { Area::new(at(0, 0, 0), at(self.size[0] - 1, self.size[1] - 1, self.size[2] - 1)) }
    fn i(&self, p: Pos) -> Option<usize> { let [x, y, z] = self.size; ((0..x).contains(&p.x) && (0..y).contains(&p.y) && (0..z).contains(&p.z)).then(|| ((p.y * z + p.z) * x + p.x) as usize) }
    /// The edge of the world is a wall.
    pub fn get(&self, p: Pos) -> Block { self.i(p).map_or(Block::Stone, |i| self.blocks[i]) }
    pub fn set(&mut self, p: Pos, b: Block) { if let Some(i) = self.i(p) { self.blocks[i] = b; } }
    pub fn solid(&self, p: Pos) -> bool { self.get(p).solid() }
    pub fn free(&self, p: Pos) -> bool { self.get(p).free() }
    /// Whether somebody can stand here.
    pub fn stand(&self, p: Pos) -> bool { self.free(p) && self.free(p.up(1)) && self.solid(p.down(1)) }

    pub fn chest(&mut self, p: Pos, goods: &[(&str, u32)]) {
        self.set(p, Block::Chest);
        let g = self.chests.entry(p).or_default();
        for (k, n) in goods { *g.entry((*k).into()).or_default() += n; }
    }
    /// A field with a line of water every nine blocks. `grown` gives the age of each plant, None for bare soil.
    pub fn field(&mut self, soil: Area, now: i64, mut grown: impl FnMut(Pos) -> Option<u8>) {
        for p in soil.all() {
            if (p.x - soil.min.x) % 9 == 4 && (p.z - soil.min.z) % 9 == 4 { self.set(p, Block::Water); continue; }
            self.set(p, Block::Farmland);
            match grown(p) { Some(a) => { self.set(p.up(1), Block::Wheat(a)); if a < 7 { self.sow(p.up(1), now); } } None => self.set(p.up(1), Block::Air) }
        }
    }
    pub fn pond(&mut self, top: Area) { for p in top.all() { self.set(p, Block::Water); self.set(p.down(1), Block::Water); } for p in top.grow(1, 0, 0).all() { if self.get(p) == Block::Grass { self.set(p, Block::Sand); } } }

    /// When this plant grows next. In rows it would be faster, but these fields are full.
    fn sow(&mut self, p: Pos, now: i64) {
        let wet = |w: &World, q: Pos| w.get(q) == Block::Farmland;
        let mut points = 4.;
        for x in -1..=1 { for z in -1..=1 { if (x, z) != (0, 0) && wet(self, p.add(x, -1, z)) { points += 0.75; } } }
        let plant = |w: &World, q: Pos| matches!(w.get(q), Block::Wheat(_));
        let (ns, ew) = (plant(self, p.add(0, 0, 1)) || plant(self, p.add(0, 0, -1)), plant(self, p.add(1, 0, 0)) || plant(self, p.add(-1, 0, 0)));
        let corner = [(1, 1), (1, -1), (-1, 1), (-1, -1)].iter().any(|(x, z)| plant(self, p.add(*x, 0, *z)));
        if ns && ew || corner { points /= 2.; }
        let chance = 1. / ((25f64 / points).floor() + 1.);
        // How long until a chance of that size comes true, at one try every GROW ticks on average.
        let wait = -(1. - self.dice.part()).ln() * rules::GROW / chance;
        self.grows.push(Reverse((now + wait.ceil() as i64, p)));
    }
    pub fn plant(&mut self, p: Pos, now: i64) { self.set(p, Block::Wheat(0)); self.sow(p, now); }
    pub fn tick(&mut self, now: i64) {
        while let Some(Reverse((t, p))) = self.grows.peek().copied() {
            if t > now { break; }
            self.grows.pop();
            if let Block::Wheat(a) = self.get(p) && a < 7 { self.set(p, Block::Wheat(a + 1)); if a < 6 { self.sow(p, now); } }
        }
        if now % 100 == 0 { let gone = &mut self.gone; self.drops.retain(|d| { let old = now - d.t > 6000; if old { *gone.entry(d.item.clone()).or_default() += d.n; } !old }); }
    }
    /// Harvests a plant. What it gives lies about.
    pub fn reap(&mut self, p: Pos, now: i64) {
        let Block::Wheat(a) = self.get(p) else { return };
        self.set(p, Block::Air);
        let spot = |w: &mut World| { if !w.dice.chance(rules::SCATTER) { return p; } let q = p.add(w.dice.between(-1, 1) as i32, 0, w.dice.between(-1, 1) as i32); if w.free(q) && w.get(q.down(1)) != Block::Water { q } else { p } };
        if a < 7 { let q = spot(self); self.drop(q, "wheat_seeds", 1, now); return; }
        let q = spot(self);
        self.drop(q, "wheat", 1, now);
        // One, and three more with a chance of 4 in 7 each.
        let n = 1 + (0..3).filter(|_| self.dice.chance(4. / 7.)).count() as u32;
        let q = spot(self);
        self.drop(q, "wheat_seeds", n, now);
    }
    pub fn drop(&mut self, p: Pos, item: &str, n: u32, t: i64) {
        if n == 0 { return; }
        if let Some(d) = self.drops.iter_mut().find(|d| d.at == p && &*d.item == item) { d.n += n; d.t = t; } else { self.drops.push(Drop { at: p, item: item.into(), n, t }); }
    }

    /// Looks from `eye` at `to`. Gives the first solid block on the way within reach, and the free cell in front of it.
    pub fn ray(&self, eye: [f64; 3], to: [f64; 3], reach: f64) -> Option<(Pos, Pos)> {
        let d = [to[0] - eye[0], to[1] - eye[1], to[2] - eye[2]];
        let len = (d[0] * d[0] + d[1] * d[1] + d[2] * d[2]).sqrt();
        if len < 1e-9 { return None; }
        let d = d.map(|v| v / len);
        let mut c = eye.map(|v| v.floor() as i32);
        let step = d.map(|v| if v > 0. { 1 } else { -1 });
        let mut t: [f64; 3] = std::array::from_fn(|i| if d[i].abs() < 1e-12 { f64::INFINITY } else { ((f64::from(c[i]) + if d[i] > 0. { 1. } else { 0. }) - eye[i]) / d[i] });
        let dt = d.map(|v| if v.abs() < 1e-12 { f64::INFINITY } else { 1. / v.abs() });
        let mut before = at(c[0], c[1], c[2]);
        loop {
            let i = if t[0] <= t[1] && t[0] <= t[2] { 0 } else if t[1] <= t[2] { 1 } else { 2 };
            // A little further than the point itself, which lies on the face.
            if t[i] > reach.min(len + 0.01) { return None; }
            c[i] += step[i];
            t[i] += dt[i];
            let p = at(c[0], c[1], c[2]);
            if self.solid(p) { return Some((p, before)); }
            before = p;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn a_ray_stops_at_the_first_block() {
        let mut w = World::flat(16, 10, 16, 1);
        w.set(at(5, 3, 5), Block::made("glass"));
        assert_eq!(w.ray([2.5, 4.6, 5.5], [5., 3.5, 5.5], 4.5), Some((at(5, 3, 5), at(4, 3, 5))));
        w.set(at(4, 3, 5), Block::made("glass"));
        assert_eq!(w.ray([2.5, 4.6, 5.5], [5., 3.5, 5.5], 4.5).unwrap().0, at(4, 3, 5));
        assert_eq!(w.ray([2.5, 4.6, 5.5], [12., 3.5, 5.5], 4.5).map(|h| h.0), None, "too far");
        assert_eq!(w.ray([2.5, 4.6, 5.5], [2.5, 3., 5.5], 4.5), Some((at(2, 2, 5), at(2, 3, 5))));
    }
    #[test]
    fn wheat_takes_about_as_long_as_it_should() {
        // A full field on wet soil: the wiki's rules give a chance of 1 in 6 inside, so 7 stages take about 48 minutes on average.
        let mut w = World::flat(40, 8, 40, 3);
        w.field(Area::new(at(5, 2, 5), at(31, 2, 31)), 0, |_| Some(0));
        let ripe = |w: &World| Area::new(at(5, 3, 5), at(31, 3, 31)).all().filter(|p| w.get(*p) == Block::Wheat(7)).count();
        let mut half = 0;
        for t in 0..200_000 { w.tick(t); if t % 200 == 0 && half == 0 && ripe(&w) * 2 >= 720 { half = t; } }
        assert_eq!(ripe(&w), 720);
        assert!((45_000..65_000).contains(&half), "{} minutes", half / 1200);
    }
}
