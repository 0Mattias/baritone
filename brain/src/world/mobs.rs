//! Mobs: how strong they are, where they come from, what they drop. Strength is the game's on normal, speeds are measured by eye, and how
//! often they turn up in the Overworld was counted in 30 hours of the real game; in the other two it is a guess.

use super::lands::Land;
use crate::dice::Dice;
use crate::sight::{Dim, Kind};
use crate::things::Item;

pub struct Body {
    pub hp: f64,
    /// What a hit takes without armour
    pub hit: f64,
    pub speed: f64,
    /// Blocks. More than 3 means that it shoots
    pub reach: f64,
    /// Seconds between two attacks
    pub every: f64,
    pub fire: bool,
}

pub fn body(kind: Kind) -> Body {
    let (hp, hit, speed, reach, every, fire) = match kind {
        Kind::Zombie => (20.0, 3.0, 2.4, 1.6, 1.0, false),
        Kind::Skeleton => (20.0, 3.5, 2.6, 15.0, 2.0, false),
        Kind::Creeper => (20.0, 24.0, 2.6, 2.8, 1.5, false),
        Kind::Spider => (16.0, 2.0, 3.9, 1.8, 1.0, false),
        Kind::Enderman => (40.0, 7.0, 8.0, 2.2, 3.5, false), // in 95 real fights in armour it cost 0.6 of 20 each, it can jump away and not only hit
        Kind::Silverfish => (8.0, 1.0, 3.2, 1.2, 1.0, false),
        Kind::Blaze => (20.0, 5.0, 3.0, 18.0, 2.4, true),
        Kind::WitherSkeleton => (20.0, 11.0, 3.3, 2.0, 1.0, false), // 8, and what withering adds
        Kind::Piglin => (16.0, 8.0, 4.4, 2.0, 1.0, false),
        Kind::Crossbow => (16.0, 3.5, 4.0, 8.0, 3.0, false),
        Kind::Hoglin => (40.0, 6.0, 4.6, 2.2, 1.6, false),
        Kind::Ghast => (10.0, 14.0, 2.0, 40.0, 3.0, false),
        Kind::MagmaCube => (16.0, 6.0, 2.6, 2.0, 1.0, false),
        Kind::Shulker => (45.0, 4.0, 0.0, 16.0, 3.0, false), // 30, and the shell that it closes
    };
    Body { hp, hit, speed, reach, every, fire }
}

/// What it leaves behind when the bot kills it
pub fn drops(kind: Kind, d: &mut Dice) -> Vec<(Item, u32)> {
    let mut n = |item, low, high| (item, d.whole(low, high) as u32);
    let mut all = match kind {
        Kind::Zombie => vec![n(Item::RottenFlesh, 0, 2)],
        Kind::Skeleton => vec![n(Item::Arrow, 0, 2), n(Item::Junk, 0, 2)],
        Kind::Creeper => vec![n(Item::Junk, 0, 2)],
        Kind::Spider => vec![n(Item::Thread, 0, 2)],
        Kind::Enderman => vec![n(Item::Pearl, 0, 1)],
        Kind::Blaze => vec![n(Item::BlazeRod, 0, 1)],
        Kind::WitherSkeleton => vec![n(Item::Junk, 0, 2)],
        Kind::Hoglin => vec![n(Item::RawMeat, 2, 4)],
        Kind::MagmaCube => vec![n(Item::Junk, 0, 1)],
        _ => vec![],
    };
    all.retain(|a| a.1 > 0);
    all
}

/// Where the bot is, as far as mobs care
pub struct Place {
    pub dim: Dim,
    pub land: Land,
    pub dark: bool,
    pub moving: bool,
    /// In a mine: in its own narrow tunnel, or in an open cave
    pub under: bool,
    pub cave: bool,
    pub golden: bool,
    pub at_spawner: bool,
    pub in_stronghold: bool,
}

/// How often, in times per second, one comes near enough to notice the bot, and which ones
pub fn comes(p: &Place) -> (f64, &'static [(Kind, f64)]) {
    use Kind::*;
    const NIGHT: &[(Kind, f64)] = &[(Zombie, 54.0), (Skeleton, 20.0), (Creeper, 18.0), (Spider, 8.0), (Enderman, 1.0)];
    const DAY: &[(Kind, f64)] = &[(Zombie, 17.0), (Skeleton, 16.0), (Creeper, 9.0), (Crossbow, 4.0), (Spider, 6.0), (Enderman, 3.0)];
    const FORTRESS: &[(Kind, f64)] = &[(Blaze, 10.0), (WitherSkeleton, 8.0), (Skeleton, 2.0), (MagmaCube, 3.0)];
    match p.dim {
        _ if p.at_spawner => (1.0 / 30.0, FORTRESS),
        Dim::Overworld if p.in_stronghold => (1.0 / 15.0, &[(Silverfish, 5.0), (Zombie, 2.0), (Skeleton, 2.0), (Creeper, 1.0)]),
        Dim::Overworld if p.under && p.cave => (1.0 / 60.0, NIGHT),
        Dim::Overworld if p.under => (1.0 / 530.0, NIGHT),
        Dim::Overworld if p.land == Land::Ocean => (if p.dark { 1.0 / 60.0 } else { 0.0 }, &[(Zombie, 1.0)]),
        Dim::Overworld if p.dark => (if p.moving { 1.0 / 85.0 } else { 1.0 / 140.0 }, NIGHT),
        Dim::Overworld => (1.0 / 420.0, DAY),
        Dim::Nether => match p.land {
            Land::Crimson if p.golden => (1.0 / 60.0, &[(Hoglin, 1.0)]),
            Land::Crimson => (1.0 / 25.0, &[(Hoglin, 1.0), (Piglin, 1.0), (Crossbow, 1.0)]),
            Land::Warped => (1.0 / 9.0, &[(Enderman, 1.0)]),
            Land::Valley => (1.0 / 35.0, &[(Skeleton, 3.0), (Ghast, 2.0), (Enderman, 1.0)]),
            Land::Basalt => (1.0 / 40.0, &[(MagmaCube, 6.0), (Ghast, 1.0)]),
            _ if p.golden => (1.0 / 110.0, &[(Ghast, 2.0), (MagmaCube, 1.0), (Enderman, 0.5)]),
            _ => (1.0 / 55.0, &[(Ghast, 2.0), (Piglin, 2.0), (Crossbow, 2.0), (MagmaCube, 1.0), (Enderman, 0.5)]),
        },
        Dim::End if p.land == Land::Void => (1.0 / 400.0, &[(Enderman, 1.0)]),
        Dim::End => (1.0 / 20.0, &[(Enderman, 1.0)]),
    }
}

/// They come in groups. How many at most, about as in the game
pub fn group(kind: Kind) -> i64 {
    match kind {
        Kind::Ghast | Kind::MagmaCube | Kind::Silverfish | Kind::Shulker => 1,
        Kind::Enderman | Kind::Creeper | Kind::Spider | Kind::Blaze | Kind::Zombie | Kind::Skeleton => 2,
        _ => 4,
    }
}

pub fn pick(from: &[(Kind, f64)], d: &mut Dice) -> Kind {
    let mut at = d.f() * from.iter().map(|k| k.1).sum::<f64>();
    for &(kind, share) in from {
        at -= share;
        if at < 0.0 {
            return kind;
        }
    }
    from[0].0
}
