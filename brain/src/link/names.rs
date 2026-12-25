//! What Minecraft calls the things that the brain thinks about, and how they lie in a crafting grid.

use crate::order::Find;
use crate::sight::Kind;
use crate::things::{Item, Item::*};

pub fn name(item: Item) -> &'static str {
    match item {
        Log => "oak_log",
        Planks => "oak_planks",
        Stick => "stick",
        Table => "crafting_table",
        Cobble => "cobblestone",
        Netherrack => "netherrack",
        EndStone => "end_stone",
        Junk => "dirt",
        Furnace => "furnace",
        Chest => "chest",
        Coal => "coal",
        RawIron => "raw_iron",
        Iron => "iron_ingot",
        RawGold => "raw_gold",
        Gold => "gold_ingot",
        Diamond => "diamond",
        Flint => "flint",
        FlintSteel => "flint_and_steel",
        Bucket => "bucket",
        WaterBucket => "water_bucket",
        Obsidian => "obsidian",
        Wool => "white_wool",
        Bed => "white_bed",
        RawMeat => "beef",
        Meat => "cooked_beef",
        Hay => "hay_block",
        Bread => "bread",
        RottenFlesh => "rotten_flesh",
        Feather => "feather",
        Thread => "string",
        Arrow => "arrow",
        Bow => "bow",
        Shield => "shield",
        WoodPick => "wooden_pickaxe",
        StonePick => "stone_pickaxe",
        IronPick => "iron_pickaxe",
        DiamondPick => "diamond_pickaxe",
        StoneAxe => "stone_axe",
        StoneSword => "stone_sword",
        IronSword => "iron_sword",
        DiamondSword => "diamond_sword",
        IronHelmet => "iron_helmet",
        IronChest => "iron_chestplate",
        IronLegs => "iron_leggings",
        IronBoots => "iron_boots",
        DiamondHelmet => "diamond_helmet",
        DiamondChest => "diamond_chestplate",
        DiamondLegs => "diamond_leggings",
        DiamondBoots => "diamond_boots",
        GoldBoots => "golden_boots",
        Pearl => "ender_pearl",
        BlazeRod => "blaze_rod",
        BlazePowder => "blaze_powder",
        Eye => "ender_eye",
        Elytra => "elytra",
    }
}

/// Junk is everything that the brain has no use for
pub fn item(name: &str) -> Item {
    if name.ends_with("_log") {
        return Log;
    }
    if name.ends_with("_planks") {
        return Planks;
    }
    if name.ends_with("_bed") {
        return Bed;
    }
    if matches!(name, "mutton" | "porkchop" | "chicken") {
        return RawMeat;
    }
    if matches!(name, "cooked_mutton" | "cooked_porkchop" | "cooked_chicken") {
        return Meat;
    }
    Item::ALL.iter().copied().find(|&i| self::name(i) == name).unwrap_or(Junk)
}

/// Blocks that a hole can be closed with
pub const SOLID: &[&str] = &["cobblestone", "cobbled_deepslate", "dirt", "netherrack", "end_stone", "andesite", "diorite", "granite", "tuff", "sandstone", "blackstone", "basalt"];

/// The blocks to dig up, and what to count if they don't always drop it
pub fn blocks(what: Find) -> (&'static [&'static str], Option<&'static str>) {
    match what {
        Find::Logs => (&["#logs"], None),
        Find::Stone => (&["stone", "cobblestone"], None),
        Find::Coal => (&["#coal_ores"], None),
        Find::Iron => (&["#iron_ores"], None),
        Find::Gold => (&["gold_ore", "deepslate_gold_ore"], None),
        Find::Diamond => (&["#diamond_ores"], None),
        Find::Gravel => (&["gravel"], Some("flint")),
        Find::Obsidian => (&["obsidian"], None),
        Find::Hay => (&["hay_block"], None),
        Find::Bed => (&["#beds"], None),
        Find::Netherrack => (&["netherrack"], None),
        Find::EndStone => (&["end_stone"], None),
    }
}

/// What goes where, row by row. A letter for each thing, and which one that is
fn shape(make: Item) -> (&'static str, &'static [(char, Item)]) {
    match make {
        Planks => ("L   ", &[('L', Log)]),
        Stick => ("P P ", &[('P', Planks)]),
        Table => ("PPPP", &[('P', Planks)]),
        BlazePowder => ("R   ", &[('R', BlazeRod)]),
        Eye => ("EP  ", &[('E', Pearl), ('P', BlazePowder)]),
        FlintSteel => ("IF  ", &[('I', Iron), ('F', Flint)]),
        Furnace => ("CCCC CCCC", &[('C', Cobble)]),
        Chest => ("PPPP PPPP", &[('P', Planks)]),
        WoodPick => ("MMM S  S ", &[('M', Planks), ('S', Stick)]),
        StonePick => ("MMM S  S ", &[('M', Cobble), ('S', Stick)]),
        IronPick => ("MMM S  S ", &[('M', Iron), ('S', Stick)]),
        DiamondPick => ("MMM S  S ", &[('M', Diamond), ('S', Stick)]),
        StoneAxe => ("MM MS  S ", &[('M', Cobble), ('S', Stick)]),
        StoneSword => (" M  M  S ", &[('M', Cobble), ('S', Stick)]),
        IronSword => (" M  M  S ", &[('M', Iron), ('S', Stick)]),
        DiamondSword => (" M  M  S ", &[('M', Diamond), ('S', Stick)]),
        Bucket => ("I I I    ", &[('I', Iron)]),
        Shield => ("PIPPPP P ", &[('P', Planks), ('I', Iron)]),
        IronHelmet => ("MMMM M   ", &[('M', Iron)]),
        DiamondHelmet => ("MMMM M   ", &[('M', Diamond)]),
        IronChest => ("M MMMMMMM", &[('M', Iron)]),
        DiamondChest => ("M MMMMMMM", &[('M', Diamond)]),
        IronLegs => ("MMMM MM M", &[('M', Iron)]),
        DiamondLegs => ("MMMM MM M", &[('M', Diamond)]),
        IronBoots => ("M MM M   ", &[('M', Iron)]),
        DiamondBoots => ("M MM M   ", &[('M', Diamond)]),
        GoldBoots => ("M MM M   ", &[('M', Gold)]),
        Bed => ("WWWPPP   ", &[('W', Wool), ('P', Planks)]),
        Bow => (" STS T ST", &[('S', Stick), ('T', Thread)]),
        Arrow => (" F  S  E ", &[('F', Flint), ('S', Stick), ('E', Feather)]),
        Bread => ("WWW      ", &[]),
        _ => ("", &[]),
    }
}

/// One craft of it. Wood is asked for by its tag, because a bag soon has more than one kind
pub fn grid(make: Item) -> Vec<String> {
    let (rows, key) = shape(make);
    rows.chars()
        .map(|c| match key.iter().find(|k| k.0 == c) {
            Some((_, Planks)) => "#planks".into(),
            Some((_, item)) => name(*item).into(),
            None => String::new(),
        })
        .collect()
}

pub fn mob(kind: Kind) -> &'static str {
    match kind {
        Kind::Zombie => "zombie",
        Kind::Skeleton => "skeleton",
        Kind::Creeper => "creeper",
        Kind::Spider => "spider",
        Kind::Enderman => "enderman",
        Kind::Silverfish => "silverfish",
        Kind::Blaze => "blaze",
        Kind::WitherSkeleton => "wither_skeleton",
        Kind::Piglin | Kind::Crossbow => "piglin",
        Kind::Hoglin => "hoglin",
        Kind::Ghast => "ghast",
        Kind::MagmaCube => "magma_cube",
        Kind::Shulker => "shulker",
    }
}

/// They leave the bot alone until something makes them angry
pub fn is_calm(name: &str) -> bool {
    matches!(name, "iron_golem" | "zombified_piglin" | "wolf" | "bee" | "llama" | "panda" | "enderman")
}

pub fn kind(name: &str, holds: Option<&str>) -> Option<Kind> {
    Some(match name {
        "zombie" | "husk" | "drowned" | "zombie_villager" => Kind::Zombie,
        "skeleton" | "stray" | "bogged" => Kind::Skeleton,
        "creeper" => Kind::Creeper,
        // those that the brain has no word for, by what they are most like
        "slime" => Kind::MagmaCube,
        "witch" | "pillager" | "illusioner" => Kind::Crossbow,
        "vindicator" | "evoker" | "ravager" => Kind::WitherSkeleton,
        "polar_bear" | "iron_golem" => Kind::Hoglin,
        "zombified_piglin" => Kind::Piglin,
        "wolf" | "bee" | "phantom" | "vex" | "llama" | "panda" => Kind::Spider,
        "guardian" => Kind::Skeleton,
        "spider" | "cave_spider" => Kind::Spider,
        "enderman" => Kind::Enderman,
        "silverfish" | "endermite" => Kind::Silverfish,
        "blaze" => Kind::Blaze,
        "wither_skeleton" => Kind::WitherSkeleton,
        "piglin" if holds == Some("crossbow") => Kind::Crossbow,
        "piglin" => Kind::Piglin,
        "hoglin" => Kind::Hoglin,
        "ghast" => Kind::Ghast,
        "magma_cube" => Kind::MagmaCube,
        "shulker" => Kind::Shulker,
        _ => return None,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::things::{At, RECIPES};

    #[test]
    fn every_thing_has_one_name() {
        for &i in Item::ALL {
            assert_eq!(item(name(i)), i);
        }
    }

    /// The pictures add up to what the recipes say
    #[test]
    fn grids_are_the_recipes() {
        for r in RECIPES.iter().filter(|r| r.at != At::Furnace && r.makes != Bread) {
            let grid = grid(r.makes);
            assert_eq!(grid.len(), if r.at == At::Table { 9 } else { 4 }, "{:?}", r.makes);
            for &(from, n) in r.from {
                let is = |g: &&String| **g == name(from) || from == Planks && **g == "#planks";
                assert_eq!(grid.iter().filter(is).count() as u32, n, "{:?}", r.makes);
            }
            assert_eq!(grid.iter().filter(|g| !g.is_empty()).count() as u32, r.from.iter().map(|f| f.1).sum::<u32>(), "{:?}", r.makes);
        }
    }
}
