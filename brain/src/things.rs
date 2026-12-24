//! Items, how they stack, what they are made from, and a bag to carry them in. All of it is the game's own (1.21.4), from what I know of it.

use std::fmt;

macro_rules! items {
    ($($name:ident $words:literal $stack:literal),* $(,)?) => {
        #[derive(Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Debug)]
        pub enum Item { $($name),* }
        impl Item {
            pub const ALL: &'static [Item] = &[$(Item::$name),*];
            pub fn words(self) -> &'static str { match self { $(Item::$name => $words),* } }
            /// How many fit into one slot
            pub fn stack(self) -> u32 { match self { $(Item::$name => $stack),* } }
        }
    };
}

items! {
    Log "logs" 64, Planks "planks" 64, Stick "sticks" 64, Table "crafting table" 64,
    Cobble "cobblestone" 64, Netherrack "netherrack" 64, EndStone "end stone" 64, Junk "junk" 64,
    Furnace "furnace" 64, Chest "chest" 64, Coal "coal" 64,
    RawIron "raw iron" 64, Iron "iron ingots" 64, RawGold "raw gold" 64, Gold "gold ingots" 64, Diamond "diamonds" 64,
    Flint "flint" 64, FlintSteel "flint and steel" 1, Bucket "bucket" 16, WaterBucket "water bucket" 1, Obsidian "obsidian" 64,
    Wool "wool" 64, Bed "bed" 1, RawMeat "raw meat" 64, Meat "cooked meat" 64, Hay "hay bales" 64, Bread "bread" 64,
    RottenFlesh "rotten flesh" 64, Feather "feathers" 64, Thread "string" 64, Arrow "arrows" 64, Bow "bow" 1, Shield "shield" 1,
    WoodPick "wooden pickaxe" 1, StonePick "stone pickaxe" 1, IronPick "iron pickaxe" 1, DiamondPick "diamond pickaxe" 1,
    StoneAxe "stone axe" 1, StoneSword "stone sword" 1, IronSword "iron sword" 1, DiamondSword "diamond sword" 1,
    IronHelmet "iron helmet" 1, IronChest "iron chestplate" 1, IronLegs "iron leggings" 1, IronBoots "iron boots" 1,
    DiamondHelmet "diamond helmet" 1, DiamondChest "diamond chestplate" 1, DiamondLegs "diamond leggings" 1, DiamondBoots "diamond boots" 1, GoldBoots "golden boots" 1,
    Pearl "ender pearls" 16, BlazeRod "blaze rods" 64, BlazePowder "blaze powder" 64, Eye "eyes of ender" 64, Elytra "elytra" 1,
}

impl fmt::Display for Item {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(self.words())
    }
}

/// Where something is made
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum At {
    Hand,
    Table,
    Furnace,
}

pub struct Recipe {
    pub makes: Item,
    pub gives: u32,
    pub from: &'static [(Item, u32)],
    pub at: At,
}

const fn made(makes: Item, gives: u32, from: &'static [(Item, u32)], at: At) -> Recipe {
    Recipe { makes, gives, from, at }
}

use Item::*;

pub const RECIPES: &[Recipe] = &[
    made(Planks, 4, &[(Log, 1)], At::Hand),
    made(Stick, 4, &[(Planks, 2)], At::Hand),
    made(Table, 1, &[(Planks, 4)], At::Hand),
    made(BlazePowder, 2, &[(BlazeRod, 1)], At::Hand),
    made(Eye, 1, &[(BlazePowder, 1), (Pearl, 1)], At::Hand),
    made(FlintSteel, 1, &[(Iron, 1), (Flint, 1)], At::Hand),
    made(Furnace, 1, &[(Cobble, 8)], At::Table),
    made(Chest, 1, &[(Planks, 8)], At::Table),
    made(WoodPick, 1, &[(Planks, 3), (Stick, 2)], At::Table),
    made(StonePick, 1, &[(Cobble, 3), (Stick, 2)], At::Table),
    made(StoneAxe, 1, &[(Cobble, 3), (Stick, 2)], At::Table),
    made(StoneSword, 1, &[(Cobble, 2), (Stick, 1)], At::Table),
    made(IronPick, 1, &[(Iron, 3), (Stick, 2)], At::Table),
    made(IronSword, 1, &[(Iron, 2), (Stick, 1)], At::Table),
    made(DiamondPick, 1, &[(Diamond, 3), (Stick, 2)], At::Table),
    made(DiamondSword, 1, &[(Diamond, 2), (Stick, 1)], At::Table),
    made(Bucket, 1, &[(Iron, 3)], At::Table),
    made(Shield, 1, &[(Planks, 6), (Iron, 1)], At::Table),
    made(IronHelmet, 1, &[(Iron, 5)], At::Table),
    made(IronChest, 1, &[(Iron, 8)], At::Table),
    made(IronLegs, 1, &[(Iron, 7)], At::Table),
    made(IronBoots, 1, &[(Iron, 4)], At::Table),
    made(DiamondHelmet, 1, &[(Diamond, 5)], At::Table),
    made(DiamondChest, 1, &[(Diamond, 8)], At::Table),
    made(DiamondLegs, 1, &[(Diamond, 7)], At::Table),
    made(DiamondBoots, 1, &[(Diamond, 4)], At::Table),
    made(GoldBoots, 1, &[(Gold, 4)], At::Table),
    made(Gold, 1, &[(RawGold, 1)], At::Furnace),
    made(Bed, 1, &[(Wool, 3), (Planks, 3)], At::Table),
    made(Bread, 3, &[(Hay, 1)], At::Table), // a bale is 9 wheat
    made(Bow, 1, &[(Stick, 3), (Thread, 3)], At::Table),
    made(Arrow, 4, &[(Flint, 1), (Stick, 1), (Feather, 1)], At::Table),
    made(Iron, 1, &[(RawIron, 1)], At::Furnace),
    made(Meat, 1, &[(RawMeat, 1)], At::Furnace),
];

pub fn recipe(item: Item) -> Option<&'static Recipe> {
    RECIPES.iter().find(|r| r.makes == item)
}

impl Item {
    /// Uses before it breaks. None for what doesn't wear out
    pub fn lasts(self) -> Option<u32> {
        Some(match self {
            WoodPick => 59,
            StonePick | StoneAxe | StoneSword => 131,
            IronPick | IronSword => 250,
            DiamondPick | DiamondSword => 1561,
            FlintSteel => 64,
            Shield => 336,
            Bow => 384,
            IronHelmet => 165,
            IronChest => 240,
            IronLegs => 225,
            IronBoots => 195,
            DiamondHelmet => 363,
            DiamondChest => 528,
            DiamondLegs => 495,
            DiamondBoots => 429,
            GoldBoots => 91,
            Elytra => 432,
            _ => return None,
        })
    }

    /// Food points and saturation
    pub fn food(self) -> Option<(f64, f64)> {
        Some(match self {
            Meat => (7.0, 10.5), // between beef and mutton,
            Bread => (5.0, 6.0),
            RawMeat => (3.0, 1.8),
            RottenFlesh => (4.0, 0.8),
            _ => return None,
        })
    }

    /// Armour points, and which of the four places it goes to
    pub fn armour(self) -> Option<(f64, usize)> {
        Some(match self {
            IronHelmet => (2.0, 0),
            IronChest => (6.0, 1),
            IronLegs => (5.0, 2),
            IronBoots => (2.0, 3),
            DiamondHelmet => (3.0, 0),
            DiamondChest => (8.0, 1),
            DiamondLegs => (6.0, 2),
            DiamondBoots => (3.0, 3),
            GoldBoots => (1.0, 3),
            _ => return None,
        })
    }

    /// Diamond armour also takes away some of what makes hard hits get through
    pub fn tough(self) -> f64 {
        if matches!(self, DiamondHelmet | DiamondChest | DiamondLegs | DiamondBoots) { 2.0 } else { 0.0 }
    }

    /// How good a pickaxe it is: 1 wood, 2 stone, 3 iron, 4 diamond
    pub fn pick(self) -> u8 {
        match self {
            WoodPick => 1,
            StonePick => 2,
            IronPick => 3,
            DiamondPick => 4,
            _ => 0,
        }
    }

    pub fn sword(self) -> Option<f64> {
        Some(match self {
            StoneSword => 5.0,
            IronSword => 6.0,
            DiamondSword => 7.0,
            _ => return None,
        })
    }

    /// Blocks that Baritone puts under its feet. End stone has to be added to `acceptableThrowawayItems`
    pub fn is_block(self) -> bool {
        matches!(self, Cobble | Netherrack | EndStone)
    }
}

#[derive(Clone, Copy, PartialEq, Debug)]
pub struct Tool {
    pub item: Item,
    pub left: u32,
}

/// What a bot carries: 36 slots. What it wears and holds in its other hand isn't in here.
#[derive(Clone, PartialEq, Debug)]
pub struct Bag {
    counts: [u32; Item::ALL.len()],
    /// Things that wear out, each one by itself
    pub tools: Vec<Tool>,
    pub size: u32,
}

impl Default for Bag {
    fn default() -> Bag {
        Bag::of_size(36)
    }
}

impl Bag {
    pub fn of_size(size: u32) -> Bag {
        Bag { counts: [0; Item::ALL.len()], tools: Vec::new(), size }
    }

    pub fn count(&self, item: Item) -> u32 {
        if item.lasts().is_some() { self.tools.iter().filter(|t| t.item == item).count() as u32 } else { self.counts[item as usize] }
    }

    pub fn has(&self, item: Item) -> bool {
        self.count(item) > 0
    }

    pub fn slots(&self) -> u32 {
        self.tools.len() as u32 + Item::ALL.iter().map(|&i| self.counts[i as usize].div_ceil(i.stack())).sum::<u32>()
    }

    pub fn free(&self) -> u32 {
        self.size.saturating_sub(self.slots())
    }

    /// How many more of it fit
    pub fn fits(&self, item: Item) -> u32 {
        let have = if item.lasts().is_some() { 0 } else { self.counts[item as usize] };
        self.free() * item.stack() + (have.div_ceil(item.stack()) * item.stack() - have)
    }

    /// Puts in what fits and says how many that was
    pub fn add(&mut self, item: Item, n: u32) -> u32 {
        let n = n.min(self.fits(item));
        match item.lasts() {
            Some(left) => (0..n).for_each(|_| self.tools.push(Tool { item, left })),
            None => self.counts[item as usize] += n,
        }
        n
    }

    pub fn add_tool(&mut self, tool: Tool) -> bool {
        let fits = self.free() > 0;
        if fits {
            self.tools.push(tool);
        }
        fits
    }

    /// Takes out up to `n` and says how many that was
    pub fn take(&mut self, item: Item, n: u32) -> u32 {
        let n = n.min(self.count(item));
        if item.lasts().is_some() {
            for _ in 0..n {
                self.take_tool(item);
            }
        } else {
            self.counts[item as usize] -= n;
        }
        n
    }

    /// The most worn one goes first
    pub fn take_tool(&mut self, item: Item) -> Option<Tool> {
        let i = (0..self.tools.len()).filter(|&i| self.tools[i].item == item).min_by_key(|&i| self.tools[i].left)?;
        Some(self.tools.swap_remove(i))
    }

    /// All of one kind, how often they can still be used
    pub fn uses(&self, item: Item) -> u32 {
        self.tools.iter().filter(|t| t.item == item).map(|t| t.left).sum()
    }

    pub fn best_pick(&self) -> Option<Tool> {
        self.tools.iter().copied().filter(|t| t.item.pick() > 0).max_by_key(|t| (t.item.pick(), u32::MAX - t.left))
    }

    pub fn best_sword(&self) -> Option<Tool> {
        self.tools.iter().copied().filter(|t| t.item.sword().is_some()).max_by_key(|t| (t.item as u32, u32::MAX - t.left))
    }

    /// Uses the most worn one of a kind. Says whether that broke it
    pub fn wear(&mut self, item: Item, uses: u32) -> bool {
        let Some(i) = (0..self.tools.len()).filter(|&i| self.tools[i].item == item).min_by_key(|&i| self.tools[i].left) else { return false };
        self.tools[i].left = self.tools[i].left.saturating_sub(uses);
        let broke = self.tools[i].left == 0;
        if broke {
            self.tools.swap_remove(i);
        }
        broke
    }

    pub fn blocks(&self) -> u32 {
        self.count(Cobble) + self.count(Netherrack) + self.count(EndStone)
    }

    /// Food points of everything that is good to eat
    pub fn food(&self) -> f64 {
        [Meat, Bread].iter().map(|&i| self.count(i) as f64 * i.food().unwrap().0).sum()
    }

    pub fn list(&self) -> Vec<(Item, u32)> {
        Item::ALL.iter().map(|&i| (i, self.count(i))).filter(|&(_, n)| n > 0).collect()
    }

    pub fn is_empty(&self) -> bool {
        self.slots() == 0
    }
}
