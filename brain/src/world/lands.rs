//! How a made-up world looks: what is in which chunk. The same seed always gives the same world.
//!
//! Numbers marked "guess" are mine. The others are the game's, as I know them.

use crate::dice::{Dice, at};
use crate::sight::{Dim, Spot};
use std::collections::HashMap;

#[derive(Clone, Copy, PartialEq, Eq, Hash, Debug)]
pub enum Land {
    Ocean,
    Plains,
    Forest,
    Desert,
    Hills,
    Snow,
    Swamp,
    // Nether
    Wastes,
    Crimson,
    Warped,
    Valley,
    Basalt,
    LavaSea,
    // End
    Void,
    EndIsland,
}

/// One chunk, 16 by 16 blocks
#[derive(Clone, Debug)]
pub struct Cell {
    pub land: Land,
    pub water: bool,
    /// An open lake of lava on the surface. How many blocks
    pub lava: u32,
    /// Open caves under it, dark and full of mobs
    pub cave: bool,
    pub logs: u32,
    pub animals: u32,
    pub sheep: u32,
    pub coal: u32,
    pub iron: u32,
    pub gold: u32,
    pub diamond: u32,
    pub gravel: u32,
    pub hay: u32,
    pub beds: u32,
    pub blazes: bool,
    /// Missing eyes in the portal of a stronghold
    pub frames: Option<u32>,
    pub city: bool,
    pub ship: bool,
}

impl Cell {
    fn bare(land: Land) -> Cell {
        Cell {
            land,
            water: false,
            lava: 0,
            cave: false,
            logs: 0,
            animals: 0,
            sheep: 0,
            coal: 0,
            iron: 0,
            gold: 0,
            diamond: 0,
            gravel: 0,
            hay: 0,
            beds: 0,
            blazes: false,
            frames: None,
            city: false,
            ship: false,
        }
    }

    /// What the bot is told about it
    pub fn spots(&self, dim: Dim) -> Vec<(Spot, u32)> {
        let mut all = Vec::with_capacity(8);
        let mut say = |spot, n: u32| {
            if n > 0 {
                all.push((spot, n))
            }
        };
        match dim {
            Dim::Overworld => {
                say(Spot::Logs, self.logs);
                say(Spot::Animals, self.animals + self.sheep);
                say(Spot::Sheep, self.sheep);
                say(Spot::Water, self.water as u32);
                say(Spot::Lava, self.lava);
                say(Spot::Coal, self.coal);
                say(Spot::Iron, self.iron);
                say(Spot::Gold, self.gold);
                say(Spot::Diamond, self.diamond);
                say(Spot::Gravel, self.gravel);
                say(Spot::Hay, self.hay);
                say(Spot::Beds, self.beds);
                if let Some(n) = self.frames {
                    all.push((Spot::Frames, n + 1)); // one more, because 0 means gone
                }
            }
            Dim::Nether => {
                say(Spot::Blazes, self.blazes as u32);
                say(Spot::Warped, (self.land == Land::Warped) as u32);
            }
            Dim::End => {
                say(Spot::City, self.city as u32);
                say(Spot::Ship, self.ship as u32);
                say(Spot::Island, (self.land == Land::EndIsland) as u32);
            }
        }
        all
    }
}

/// What can be made harder or easier about the lands
#[derive(Clone, Copy, PartialEq, Debug)]
pub struct Lands {
    /// How much there is of trees, animals and ores
    pub plenty: f64,
    /// How far strongholds, fortresses and cities are apart
    pub far: f64,
}

pub struct Map {
    pub seed: u64,
    pub how: Lands,
    cells: HashMap<(Dim, i32, i32), Cell>,
    pub strongholds: [(i32, i32); 3],
}

fn smooth(seed: u64, salt: u64, x: f64, z: f64) -> f64 {
    let (cx, cz) = (x.floor(), z.floor());
    let ease = |t: f64| t * t * (3.0 - 2.0 * t);
    let (u, v) = (ease(x - cx), ease(z - cz));
    let p = |i: f64, j: f64| at(seed, salt, (cx + i) as i64, (cz + j) as i64).f();
    let (a, b) = (p(0., 0.) + (p(1., 0.) - p(0., 0.)) * u, p(0., 1.) + (p(1., 1.) - p(0., 1.)) * u);
    a + (b - a) * v
}

/// Two layers of noise, about evenly spread between 0 and 1
fn noise(seed: u64, salt: u64, x: i32, z: i32, wide: f64) -> f64 {
    let (x, z) = (x as f64 / wide, z as f64 / wide);
    let n = 0.7 * smooth(seed, salt, x, z) + 0.3 * smooth(seed, salt + 1, x * 2.7 + 9.0, z * 2.7 - 5.0);
    ((n - 0.5) * 1.75 + 0.5).clamp(0.0, 1.0)
}

/// Number of whole things, when `mean` is the middle
fn some(d: &mut Dice, mean: f64) -> u32 {
    let n = mean * d.between(0.3, 1.7);
    n as u32 + d.chance(n.fract()) as u32
}

impl Map {
    pub fn new(seed: u64, how: Lands) -> Map {
        // the first ring: three of them, 1280 to 2816 blocks out, a third of a turn apart
        let mut d = Dice::new(seed ^ 0x57);
        let turn = d.f() * std::f64::consts::TAU;
        let strongholds = std::array::from_fn(|i| {
            let a = turn + i as f64 * std::f64::consts::TAU / 3.0 + d.between(-0.15, 0.15);
            let far = d.between(1280.0, 2816.0) * how.far;
            ((far * a.cos() / 16.0) as i32, (far * a.sin() / 16.0) as i32)
        });
        Map { seed, how, cells: HashMap::new(), strongholds }
    }

    pub fn cell(&mut self, dim: Dim, cx: i32, cz: i32) -> &mut Cell {
        let (seed, how, strongholds) = (self.seed, self.how, self.strongholds);
        self.cells.entry((dim, cx, cz)).or_insert_with(|| make(seed, how, &strongholds, dim, cx, cz))
    }

    /// Without changing or remembering anything, for pictures
    pub fn look(&self, dim: Dim, cx: i32, cz: i32) -> Cell {
        self.cells.get(&(dim, cx, cz)).cloned().unwrap_or_else(|| make(self.seed, self.how, &self.strongholds, dim, cx, cz))
    }
}

fn overworld_land(seed: u64, cx: i32, cz: i32) -> Land {
    let sea = noise(seed, 1, cx, cz, 60.0);
    if sea < 0.27 {
        return Land::Ocean;
    }
    let (warm, wet) = (noise(seed, 3, cx, cz, 45.0), noise(seed, 5, cx, cz, 28.0));
    let high = noise(seed, 7, cx, cz, 30.0);
    match () {
        _ if high > 0.8 => Land::Hills,
        _ if warm > 0.74 && wet < 0.6 => Land::Desert,
        _ if warm < 0.22 => Land::Snow,
        _ if wet > 0.8 => Land::Swamp,
        _ if wet > 0.45 => Land::Forest,
        _ => Land::Plains,
    }
}

fn nether_land(seed: u64, cx: i32, cz: i32) -> Land {
    if noise(seed, 11, cx, cz, 9.0) < 0.3 {
        return Land::LavaSea;
    }
    let (a, b) = (noise(seed, 13, cx, cz, 14.0), noise(seed, 15, cx, cz, 14.0));
    match () {
        _ if a > 0.72 => Land::Crimson,
        _ if a < 0.24 => Land::Warped,
        _ if b > 0.76 => Land::Valley,
        _ if b < 0.2 => Land::Basalt,
        _ => Land::Wastes,
    }
}

fn end_land(seed: u64, cx: i32, cz: i32) -> Land {
    let far = (cx as f64 * 16.0 + 8.0).hypot(cz as f64 * 16.0 + 8.0);
    let ground = match () {
        _ if far < 90.0 => true,
        _ if far < 1000.0 => false,
        // about two fifths of it is ground
        _ => noise(seed, 17, cx, cz, 9.0) > 0.54,
    };
    if ground { Land::EndIsland } else { Land::Void }
}

/// Whether the middle of a structure that comes once in every `every` by `every` chunks is in this chunk
fn centre(seed: u64, salt: u64, cx: i32, cz: i32, every: i32, apart: i32) -> Option<Dice> {
    let (rx, rz) = (cx.div_euclid(every), cz.div_euclid(every));
    let mut d = at(seed, salt, rx as i64, rz as i64);
    let room = (every - apart).max(1) as i64;
    let (ox, oz) = (d.whole(0, room - 1) as i32, d.whole(0, room - 1) as i32);
    (cx == rx * every + ox && cz == rz * every + oz).then_some(d)
}

fn make(seed: u64, how: Lands, strongholds: &[(i32, i32); 3], dim: Dim, cx: i32, cz: i32) -> Cell {
    let mut d = at(seed, 100 + dim as u64, cx as i64, cz as i64);
    let wider = |chunks: i32| ((chunks as f64 * how.far) as i32).max(2);
    match dim {
        Dim::Overworld => {
            let mut c = Cell::bare(overworld_land(seed, cx, cz));
            // trees of 5 logs each
            let trees = match c.land {
                Land::Forest => 7.0,
                Land::Swamp => 2.5,
                Land::Snow => 1.2,
                Land::Hills => 0.5,
                Land::Plains => 0.08,
                _ => 0.0,
            };
            c.logs = 5 * some(&mut d, trees * how.plenty);
            // about every tenth chunk starts with a group of animals
            if !matches!(c.land, Land::Ocean | Land::Desert) && d.chance(0.1 * how.plenty) {
                let n = d.whole(2, 4) as u32;
                if d.chance(12.0 / 40.0) { c.sheep = n } else { c.animals = n }
            }
            let river = (noise(seed, 9, cx, cz, 26.0) - 0.5).abs() < 0.022;
            c.water = matches!(c.land, Land::Ocean | Land::Swamp) || river || (c.land != Land::Desert && d.chance(0.01));
            c.lava = if c.land != Land::Ocean && d.chance(1.0 / 200.0) { d.whole(12, 40) as u32 } else { 0 };
            c.cave = d.chance(0.7); // guess
            let ore = how.plenty;
            c.coal = some(&mut d, 120.0 * ore);
            c.iron = some(&mut d, if c.land == Land::Hills { 110.0 } else { 70.0 } * ore);
            c.gold = some(&mut d, 20.0 * ore);
            c.diamond = some(&mut d, 15.0 * ore);
            c.gravel = if d.chance(0.35 * how.plenty) { d.whole(15, 60) as u32 } else { 0 };
            // a village about every 544 blocks, where the land fits
            if let Some(mut v) = centre(seed, 21, cx, cz, wider(34), 8)
                && matches!(overworld_land(seed, cx, cz), Land::Plains | Land::Desert | Land::Snow)
            {
                c.hay = if v.chance(0.75) { v.whole(4, 25) as u32 } else { 0 };
                c.beds = v.whole(3, 10) as u32;
                c.water = true;
            }
            if strongholds.contains(&(cx, cz)) {
                c.frames = Some((0..12).filter(|_| !d.chance(0.1)).count() as u32);
            }
            c
        }
        Dim::Nether => {
            let mut c = Cell::bare(nether_land(seed, cx, cz));
            // every 432 blocks either a fortress (2 of 5) or a bastion
            if let Some(mut f) = centre(seed, 23, cx, cz, wider(27), 4) {
                c.blazes = f.chance(0.4);
                if c.blazes {
                    c.land = Land::Wastes; // its floor is brick, also where it crosses the lava
                }
            }
            c
        }
        Dim::End => {
            let mut c = Cell::bare(end_land(seed, cx, cz));
            let far = (cx as f64).hypot(cz as f64) * 16.0;
            if far > 1100.0
                && let Some(mut e) = centre(seed, 25, cx, cz, wider(20), 11)
            {
                // it needs high ground, so most of the places stay empty. both chances are guesses
                c.city = c.land == Land::EndIsland && e.chance(0.4);
                c.ship = c.city && e.chance(0.5);
            }
            c
        }
    }
}

/// How fast a bot gets along on the surface, in blocks per second. Guesses, below the 5.6 of sprinting on flat ground
pub fn pace(land: Land) -> f64 {
    match land {
        Land::Plains | Land::Desert => 5.0,
        Land::Snow => 4.6,
        Land::Forest => 4.2,
        Land::Hills => 3.6,
        Land::Swamp => 3.3,
        Land::Ocean => 2.0, // swims, Baritone has no boats
        Land::Wastes | Land::Crimson | Land::Warped => 3.6,
        Land::Valley => 2.8,
        Land::Basalt => 2.6,
        Land::LavaSea => 1.3, // round it, or over it on blocks
        Land::EndIsland => 4.6,
        Land::Void => 0.0,
    }
}
