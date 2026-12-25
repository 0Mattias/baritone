//! What a bot tells the brain. Nothing in here is something that a real client couldn't know.

use crate::order::Can;
use crate::things::{Bag, Item, Tool};

#[derive(Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Debug)]
pub enum Dim {
    Overworld,
    Nether,
    End,
}

/// Things that stay where they are, one entry for each chunk they are in
#[derive(Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Debug)]
pub enum Spot {
    Logs,
    Animals,
    Sheep,
    Water,
    Lava,
    Coal,
    Iron,
    Gold,
    Diamond,
    Gravel,
    Hay,
    Beds,
    /// The spawner that blazes come out of
    Blazes,
    /// Part of a fortress
    Bricks,
    /// A forest full of endermen
    Warped,
    /// Frames of an End portal. `n` is how many still need an eye
    Frames,
    City,
    /// A city with a ship, which is where the elytra is
    Ship,
    /// Ground in the End to stand on
    Island,
}

impl Spot {
    pub const COUNT: usize = Spot::Island as usize + 1;
}

/// Something in a chunk that just came into view, or that changed. `n` of 0 means that it is gone
#[derive(Clone, Copy, PartialEq, Debug)]
pub struct Seen {
    pub spot: Spot,
    pub x: f64,
    pub z: f64,
    pub n: u32,
}

#[derive(Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Debug)]
pub enum Kind {
    Zombie,
    Skeleton,
    Creeper,
    Spider,
    Enderman,
    Silverfish,
    Blaze,
    WitherSkeleton,
    Piglin,
    /// A piglin that shoots
    Crossbow,
    Hoglin,
    Ghast,
    MagmaCube,
    Shulker,
}

#[derive(Clone, Copy, PartialEq, Debug)]
pub struct Mob {
    pub id: u32,
    pub kind: Kind,
    pub x: f64,
    pub z: f64,
    /// How much higher it stands
    pub up: f64,
    /// The server sends it along
    pub hp: f64,
    /// It is after us
    pub angry: bool,
}

/// How the last order goes
#[derive(Clone, Copy, PartialEq, Debug)]
pub enum How {
    Going,
    Done,
    Stuck(Why),
}

#[derive(Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Debug)]
pub enum Why {
    /// None of it in any loaded chunk
    NoneSeen,
    NoWay,
    Full,
    /// Something that it needs isn't in the bag, or the tool for it
    Lacks,
    /// Not here, or not now
    Refused,
}

/// Something of our own that stands somewhere
#[derive(Clone, Copy, PartialEq, Debug)]
pub struct Thing {
    pub item: Item,
    pub x: f64,
    pub z: f64,
    pub deep: f64,
}

#[derive(Clone, Debug)]
pub struct Sight {
    /// Seconds since the bot joined
    pub t: f64,
    /// Seconds into the day, 0 to 1200. Dark from about 660 to 1140
    pub day: f64,
    pub dim: Dim,
    pub x: f64,
    pub z: f64,
    /// Blocks under the surface. 0 on top
    pub deep: f64,
    pub hp: f64,
    pub food: f64,
    pub dead: bool,
    pub burning: bool,
    pub in_lava: bool,
    /// Closed in on all sides
    pub shut_in: bool,
    /// Falling, or thrown up by something
    pub in_air: bool,
    pub wet: bool,
    /// For how many seconds it can still hold its breath
    pub air: f64,
    pub bag: Bag,
    pub worn: [Option<Tool>; 4],
    pub shield: Option<Tool>,
    pub how: How,
    pub fresh: Vec<Seen>,
    pub mobs: Vec<Mob>,
    /// Tables, furnaces, chests and beds close by, and those it put down itself
    pub things: Vec<Thing>,
    /// A Nether portal within sight that burns
    pub portal: Option<(f64, f64)>,
    /// A frame of obsidian that isn't lit
    pub cold_portal: bool,
    /// Which way the last eye of ender went: from where, and the angle
    pub eye: Option<(f64, f64, f64)>,
    /// Obsidian that was made and not dug yet
    pub poured: u32,
    /// The gateway to the outer islands is there
    pub gateway: bool,
    /// What the open chest holds, when it stands at one
    pub chest: Option<Bag>,
    /// What is still in the furnaces close by, by what comes of it. It was called away from there
    pub cooking: Vec<(Item, u32)>,
    /// The nearest thing worth picking up that lies about, like the pearl of an enderman
    pub loot: Option<(f64, f64)>,
    pub can: Can,
}

impl Sight {
    pub fn dark(&self) -> bool {
        self.dim == Dim::Overworld && (650.0..1150.0).contains(&self.day)
    }

    pub fn cooks(&self, item: Item) -> u32 {
        self.cooking.iter().filter(|c| c.0 == item).map(|c| c.1).sum()
    }

    pub fn far(&self, x: f64, z: f64) -> f64 {
        (x - self.x).hypot(z - self.z)
    }

    pub fn armour(&self) -> f64 {
        self.worn.iter().flatten().filter_map(|t| t.item.armour()).map(|a| a.0).sum()
    }

    pub fn wears(&self, item: Item) -> bool {
        self.worn.iter().flatten().any(|t| t.item == item) || self.shield.is_some_and(|t| t.item == item)
    }
}
