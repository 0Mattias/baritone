//! Buildings to try it with, made up here.

use crate::place::at;
use crate::plan::words::*;
use crate::{Area, Pos};
use std::collections::BTreeMap;
use std::sync::Arc;

struct Draw { o: Pos, want: BTreeMap<Pos, Item> }
impl Draw {
    fn put(&mut self, x: i32, y: i32, z: i32, b: &str) { self.want.insert(self.o.add(x, y, z), b.into()); }
    fn air(&mut self, x: i32, y: i32, z: i32) { self.want.remove(&self.o.add(x, y, z)); }
    /// The site, with a rim of air round it and over it.
    fn done(self, name: &str) -> Arc<Site> {
        let a = Area::round(self.want.keys().copied()).expect("it has blocks");
        Arc::new(Site { name: name.into(), area: a.grow(2, 0, 2), want: self.want })
    }
}

/// A cottage of 11 by 9 with a gable roof. 400 blocks or so.
pub fn cottage(o: Pos) -> Arc<Site> { house(o, 11, 9, 4, "cottage", "oak_planks", "deepslate_tiles") }
/// A hall of 25 by 13 with six windows on each side. 1,500 blocks or so.
pub fn hall(o: Pos) -> Arc<Site> { house(o, 25, 13, 6, "hall", "bricks", "deepslate_tiles") }

fn house(o: Pos, w: i32, d: i32, h: i32, name: &str, wall: &str, roof: &str) -> Arc<Site> {
    // The roof hangs over by one block.
    let mut m = Draw { o: o.add(1, 0, 1), want: BTreeMap::new() };
    for x in 0..w { for z in 0..d {
        let (ex, ez) = (x == 0 || x == w - 1, z == 0 || z == d - 1);
        if !ex && !ez { continue; }
        for y in 0..h {
            let b = if ex && ez { "oak_log" } else if y == 0 { "cobblestone" } else { wall };
            m.put(x, y, z, b);
        }
        // Windows, two high and two wide, with a post between.
        let along = if ez { x } else { z };
        let long = if ez { w } else { d };
        if along % 4 != 0 && along % 4 != 3 && along < long - 1 { for y in 1..3 { m.put(x, y, z, "glass"); } }
    } }
    // The door, and the wall over it.
    for y in 0..2 { m.air(w / 2, y, 0); }
    if name == "cottage" { m.put(w / 2, 2, 0, wall); m.put(w / 2 - 1, 1, 0, wall); m.put(w / 2 + 1, 1, 0, wall); }
    // The roof runs along x. Each row is one higher and one further in.
    for x in -1..=w { for k in 0..=d / 2 + 1 {
        let y = h - 1 + k;
        let (a, b) = (k - 1, d - k);
        if a > b { break; }
        m.put(x, y, a, roof);
        m.put(x, y, b, roof);
        // The gable under it.
        if (x == 0 || x == w - 1) && k > 0 { for z in a + 1..b { m.put(x, y, z, "spruce_planks"); } }
    } }
    m.done(name)
}

/// A round tower, 9 across and 16 high, with floors that have a hole in the middle. Narrow, so bots get in each other's way.
pub fn tower(o: Pos) -> Arc<Site> {
    let mut m = Draw { o: o.add(4, 0, 4), want: BTreeMap::new() };
    for y in 0..16 { for x in -4..=4i32 { for z in -4..=4i32 {
        let r = f64::from(x * x + z * z).sqrt();
        if r < 4.5 && r >= 3.5 { m.put(x, y, z, if y % 5 == 4 { "oak_log" } else { "stone_bricks" }); }
        else if r < 3.5 && y % 5 == 4 && !(x.abs() <= 1 && z.abs() <= 1) { m.put(x, y, z, "spruce_planks"); }
    } } }
    for y in 0..2 { m.air(0, y, -4); }
    // Battlements.
    for x in -4..=4i32 { for z in -4..=4i32 { let r = f64::from(x * x + z * z).sqrt(); if r < 4.5 && r >= 3.5 && (x + z) % 2 == 0 { m.put(x, 16, z, "stone_bricks"); } } }
    m.done("tower")
}

/// A house from a file with a block in each line: x y z name. Only to try it with, so what is wrong in there ends it.
pub fn read(o: Pos, text: &str) -> Arc<Site> {
    let mut m = Draw { o, want: BTreeMap::new() };
    for l in text.lines() { let w: Vec<&str> = l.split_whitespace().collect(); let n = |i: usize| w[i].parse().expect("a number"); m.put(n(0), n(1), n(2), w[3]); }
    m.done("file")
}

/// A floor, one block thick.
pub fn floor(o: Pos, w: i32, d: i32) -> Arc<Site> {
    let mut m = Draw { o, want: BTreeMap::new() };
    for x in 0..w { for z in 0..d { m.put(x, 0, z, if (x + z) % 2 == 0 { "stone_bricks" } else { "bricks" }); } }
    m.done("floor")
}

/// How many of each it takes.
pub fn bill(s: &Site) -> Goods { let mut g = Goods::new(); for b in s.want.values() { *g.entry(b.clone()).or_default() += 1; } g }

/// A line of letters for each height, to see it in a terminal.
pub fn show(s: &Site) -> String {
    let a = s.area;
    (a.min.y..=a.max.y - 2).map(|y| format!("height {}\n{}", y - a.min.y, (a.min.z..=a.max.z).map(|z| (a.min.x..=a.max.x).map(|x| s.want.get(&at(x, y, z)).map_or('.', |b| b.chars().next().unwrap_or('?'))).collect::<String>() + "\n").collect::<String>())).collect()
}
pub fn floor_12(o: Pos) -> Arc<Site> { floor(o, 12, 12) }
