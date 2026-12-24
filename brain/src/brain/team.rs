//! What a bot knows about the others of its crew. It is a copy, made anew before each thought, see [`crate::crew`].

use crate::order::Order;
use crate::sight::Dim;
use crate::things::{Bag, Item};

#[derive(Clone, Debug)]
pub struct Mate {
    /// Alive and connected
    pub up: bool,
    pub dim: Dim,
    pub x: f64,
    pub z: f64,
    pub deep: f64,
    pub hp: f64,
    pub armour: f64,
    pub bag: Bag,
    pub wears: Vec<Item>,
    pub order: Order,
    /// Where it is on its way to have a look
    pub leg: Option<(f64, f64)>,
    /// It has a bed with it, or one that stands close by
    pub bed: bool,
    /// What it lost when it died and may still get back
    pub lost: Option<Bag>,
}

impl Mate {
    pub fn has(&self, item: Item) -> u32 {
        self.bag.count(item) + self.wears.iter().filter(|w| **w == item).count() as u32 + self.lost.as_ref().map_or(0, |b| b.count(item))
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Job {
    /// Gears up and goes into the Nether for rods and pearls
    Nether,
    /// Stays up here: food for all, the chest, and what the way through the End takes
    Home,
}

#[derive(Clone, Debug)]
pub struct Team {
    pub me: usize,
    pub mates: Vec<Mate>,
    pub job: Job,
    /// Who makes the portal
    pub builder: usize,
    /// Who makes the eyes of ender and carries them
    pub keeper: usize,
    /// Everybody up here goes to bed now, because the night only passes if all do
    pub bed_time: bool,
}

impl Team {
    pub fn others(&self) -> impl Iterator<Item = &Mate> {
        self.mates.iter().enumerate().filter(|m| m.0 != self.me).map(|m| m.1)
    }

    /// How many of it the others have
    pub fn count(&self, item: Item) -> u32 {
        self.others().map(|m| m.has(item)).sum()
    }
}
