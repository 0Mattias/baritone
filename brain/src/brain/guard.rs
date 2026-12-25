//! The rules that always win. Each looks at nothing but the bot as it is right now, so none of them can be argued away by the plan.

use super::Policy;
use crate::order::Order;
use crate::sight::{Dim, How, Kind, Mob, Sight};
use crate::things::Item;

/// What the plan has a use for, so that a rule doesn't throw it away
#[derive(Clone, Copy, PartialEq, Debug)]
pub struct Keep {
    pub blocks: u32,
    /// Arrows and what they are made from
    pub bow: bool,
}

/// So many seconds it waits under its roof for an enderman
pub fn patience(s: &Sight) -> f64 {
    if s.armour() >= 18.0 { 8.0 } else { 40.0 }
}

/// Whether it is fit to go to an enderman, away from its roof
pub fn after_endermen(s: &Sight) -> bool {
    s.armour() >= 15.0 && s.hp >= 17.0 && s.bag.best_sword().is_some()
}

/// The first rule that has something to say, in order of how fast it kills. `keep` is what the plan has a use for. Without that
/// this threw away for hours what the plan dug up again
pub fn rule(s: &Sight, p: &Policy, now: &Order, keep: Keep, legs: u32, lurks: f64, why: &mut String) -> Option<Order> {
    let mut say = |order, w: &str| {
        w.clone_into(why);
        Some(order)
    };
    // its feet come up for a moment while it swims, and that isn't out yet
    if s.in_lava || *now == Order::GetOut && s.burning && s.how == How::Going && s.dim != Dim::Nether {
        return say(Order::GetOut, "in lava");
    }
    if s.burning && s.bag.has(Item::WaterBucket) && s.dim != Dim::Nether {
        return say(Order::GetOut, "on fire");
    }
    // one of them it beats, and several at once beat it. but none of them stands in water
    let crowd = s.mobs.iter().filter(|m| m.kind == Kind::Enderman && m.angry && s.far(m.x, m.z).hypot(m.up) < 6.0).count();
    if s.dim != Dim::Nether
        && s.can.may(&Order::GetOut)
        && (*now == Order::GetOut && s.how == How::Going && s.dim == Dim::End || s.bag.has(Item::WaterBucket) && !s.wet && (crowd > 1 && s.hp < 17.0 || crowd > 0 && s.hp < 9.0))
    {
        return say(Order::GetOut, "water against the endermen");
    }
    // digging and fetching water leads into it, and nothing else is as sure to kill
    if s.wet && (s.air < 5.0 || s.air < 13.0 && matches!(now, Order::Hide | Order::Sleep | Order::Smelt { .. }) || s.air < 10.0 && *now == Order::GetOut) {
        return say(Order::GetOut, "out of air");
    }
    // in deep water it leaves those further down where they are: it would have to come up for air before it gets to them
    let sunk = |m: &Mob| s.wet && m.up < -2.5 && matches!(m.kind, Kind::Zombie | Kind::Skeleton | Kind::Spider | Kind::Creeper);
    let after_us = |r: f64| s.mobs.iter().filter(move |m| m.angry && !sunk(m) && s.far(m.x, m.z) < r);
    let near = |r: f64| after_us(r).min_by(|a, b| s.far(a.x, a.z).total_cmp(&s.far(b.x, b.z)));
    let can_hide = s.can.may(&Order::Hide) && !(s.dim == Dim::End && (s.bag.blocks() < 12 || s.x.hypot(s.z) < 1000.0 && s.x.hypot(s.z) > 110.0));
    // digging up something to close it with takes longer than anybody needs to get here
    let can_hide = can_hide && (s.bag.blocks() > 1 || near(16.0).is_none());
    let food = best_food(s);
    let heals = s.food >= 18.0 || food.is_some();
    let armed = s.bag.best_sword().is_some();

    let weak = p.weak + if s.dim == Dim::Nether { 2.0 } else { 0.0 };

    if !s.shut_in || s.hp >= 17.0 {
        let close: Vec<Mob> = after_us(16.0).filter(|m| !matches!(m.kind, Kind::Ghast | Kind::Shulker)).copied().collect();
        let nearest = after_us(40.0).map(|m| s.far(m.x, m.z)).fold(f64::MAX, f64::min);
        let blazes = close.iter().filter(|m| m.kind == Kind::Blaze).count();
        // their fire goes through armour, and there is always one more of them
        if blazes > 0 && blazes == close.len() && s.hp <= 10.0 && can_hide && close.iter().all(|m| s.far(m.x, m.z) > 2.0 || m.up.abs() > 2.0) {
            return say(Order::Hide, "too many blazes, get well first");
        }
        // what was begun gets finished, unless somebody has arrived meanwhile
        match now {
            Order::Hide if !s.shut_in && nearest > 2.2 && nearest < 40.0 => return Some(Order::Hide),
            Order::Flee { .. } if nearest > 13.0 && nearest < 40.0 && can_hide => return say(Order::Hide, "far enough ahead, close the hole"),
            Order::Flee { x, z } if s.far(*x, *z) > 6.0 && nearest < 20.0 => return Some(now.clone()),
            // half a fight is the worst of all: it takes the blows and deals none
            Order::Fight { id } if s.hp > if blazes > 0 { 10.0 } else { 4.0 } && (close.len() < 3 || s.deep > 4.0) && close.iter().any(|m| m.id == *id && s.far(m.x, m.z) < 5.0) => return Some(now.clone()),
            // under its roof it hits by itself. but some are angry and never come, and then it goes to them
            Order::Ambush if close.iter().all(|m| m.kind == Kind::Enderman) && s.hp > 9.0 && !close.is_empty() => {
                if lurks > patience(s) && after_endermen(s) && close.len() < 3 {
                    let m = close.iter().min_by(|a, b| s.far(a.x, a.z).total_cmp(&s.far(b.x, b.z))).unwrap();
                    return say(Order::Fight { id: m.id }, "an enderman that is angry and doesn't come");
                }
                return Some(Order::Ambush);
            }
            _ => {}
        }
        // somebody has to be near enough, or be shooting. the others may just as well fall behind
        let shooter = |m: &Mob| matches!(m.kind, Kind::Skeleton | Kind::Blaze | Kind::Crossbow);
        let reason = close.iter().any(|m| shooter(m) || m.kind == Kind::Enderman || s.far(m.x, m.z) < if s.deep > 4.0 && s.armour() < 10.0 { 14.0 } else if m.kind == Kind::Creeper { 11.0 } else { 7.0 });
        if reason && s.can.may(&Order::Fight { id: 0 }) || reason && !close.is_empty() {
            let mut ways = weigh(s, &close);
            ways.fight *= p.fear;
            // running on and on only wakes up more of them
            ways.run += 3.0 * legs as f64;
            // digging down to somebody with a creeper behind it is how it got blown up
            let far = |m: &Mob| s.far(m.x, m.z).hypot(m.up) + if m.up.abs() > 3.5 { 8.0 } else { 0.0 };
            let first = close.iter().filter(|m| m.kind != Kind::Creeper || close.len() == 1 || far(m) < 7.0);
            let first = first.min_by(|a, b| far(a).total_cmp(&far(b))).unwrap_or(&close[0]);
            let name = format!("{:?}", first.kind).to_lowercase();
            let fight = s.can.may(&Order::Fight { id: 0 }) && (armed || s.hp > 13.0);
            let hide = if can_hide { ways.hide } else { f64::MAX };
            if fight && (ways.fight < 5.0 && s.hp - ways.fight > 5.0 || ways.fight <= hide.min(ways.run)) {
                return say(Order::Fight { id: first.id }, &name);
            }
            if hide <= ways.run {
                // nobody can close a hole while somebody stands in it
                if ways.early && fight {
                    return say(Order::Fight { id: first.id }, &name);
                }
                return say(Order::Hide, &format!("{name}, close the hole"));
            }
            return say(away(s, now, &close), &format!("{name}, run"));
        }
    }


    if s.shut_in && after_us(16.0).any(|m| m.kind != Kind::Blaze || s.hp < 19.0) {
        return say(Order::Hide, "wait until they are gone");
    }

    let shot_at = after_us(40.0).any(|m| matches!(m.kind, Kind::Ghast | Kind::Blaze | Kind::Shulker));
    let quiet = near(10.0).is_none() && !shot_at || s.shut_in;
    if !quiet && shot_at && can_hide && s.hp < weak {
        return say(Order::Hide, "out of the line of fire");
    }
    if quiet {
        let hungry = s.food <= 14.0 || s.hp < 17.0 && s.food < 18.0 || s.hp < weak && s.food < 20.0 || s.shut_in && s.hp < 20.0 && s.food < 19.0;
        if let Some(f) = food.filter(|_| hungry) {
            return say(Order::Eat(f), "hungry");
        }
        // starving: anything will do
        if s.food <= 6.0
            && let Some(f) = [Item::RawMeat, Item::RottenFlesh].into_iter().find(|&f| s.bag.has(f))
        {
            return say(Order::Eat(f), "starving");
        }
        // stay in until it is well, if it can get well
        if can_hide && heals && (s.hp < weak || (s.shut_in || *now == Order::Hide) && s.hp < 19.0) {
            return say(Order::Hide, "get well first");
        }
    }
    if quiet {
        for (item, _) in s.bag.list() {
            if let Some((points, place)) = item.armour() {
                let worn = s.worn[place].map_or(0.0, |t| t.item.armour().unwrap().0);
                let gold = item == Item::GoldBoots;
                let better = if s.dim == Dim::Nether && place == 3 { gold && !s.wears(Item::GoldBoots) } else { points > worn && !(gold && worn > 0.0) };
                if better {
                    return say(Order::Wear(item), "put it on");
                }
            }
            if item == Item::Shield && s.shield.is_none() {
                return say(Order::Wear(item), "put it on");
            }
        }
        if s.bag.free() <= 1
            && let Some(order) = lighten(s, keep)
        {
            return say(order, "bag is full");
        }
    }
    None
}

fn best_food(s: &Sight) -> Option<Item> {
    [Item::Bread, Item::Meat].into_iter().find(|&f| s.bag.has(f))
}

/// What each way out will cost, in points of health
struct Ways {
    fight: f64,
    hide: f64,
    run: f64,
    /// Whether somebody gets here before the hole is closed
    early: bool,
}

fn weigh(s: &Sight, close: &[Mob]) -> Ways {
    let sword = s.bag.best_sword().and_then(|t| t.item.sword()).unwrap_or(1.0);
    let tunnel = s.deep > 4.0;
    let skin = 1.0 - s.armour().min(20.0) / 28.0;
    let shield = if s.shield.is_some() { 0.6 } else { 0.9 };
    let mine = if s.dim == Dim::Nether { 3.5 } else if s.food > 6.0 { 4.6 } else { 3.4 };
    let mut all: Vec<(f64, f64, f64, f64, Kind)> = close
        .iter()
        .map(|m| {
            let (speed, reach) = moves(m.kind);
            let kills = (m.hp / (0.8 * sword)).ceil() * 0.65 + 0.4;
            // when it gets here, what it takes a second, how long it lasts, how fast it is
            (((s.far(m.x, m.z) - reach) / speed).max(0.0), bites(m.kind) * skin, kills, speed, m.kind)
        })
        .collect();
    all.sort_by(|a, b| a.0.total_cmp(&b.0));
    let (mut fight, mut clock) = (0.0, 0.0);
    for &(comes, bite, kills, _, kind) in &all {
        let begins = comes.max(clock);
        clock = begins + kills;
        // in a tunnel the next one has to wait behind the first
        let here = if tunnel { kills } else { clock - comes };
        // behind a shield it can go off as much as it likes, and without one the bot hits it and runs back each time
        fight += if kind == Kind::Creeper { if s.shield.is_some() { 1.5 } else { 7.0 * skin } } else { bite * shield * here };
    }
    let takes = if tunnel { 2.0 } else { 4.0 };
    // those who are here before it's done have to be beaten first
    let hide = all.iter().filter(|m| m.0 < takes).map(|&(comes, bite, kills, _, kind)| if kind == Kind::Creeper { 7.0 * skin } else { bite * (shield * kills + takes - comes) }).sum::<f64>();
    let early = all.first().is_some_and(|m| m.0 < takes && m.4 != Kind::Creeper);
    let run = if tunnel {
        60.0
    } else {
        2.0 + 3.0 * s.dark() as u32 as f64 + all.iter().map(|&(comes, bite, _, speed, kind)| if speed > 0.9 * mine || moves(kind).1 > 4.0 { bite * 6.0 } else { bite * (1.0 - comes).max(0.0) }).sum::<f64>()
    };
    Ways { fight, hide, run, early }
}

/// Blocks a second, and from how far it can do something
fn moves(kind: Kind) -> (f64, f64) {
    match kind {
        Kind::Zombie | Kind::Creeper | Kind::Silverfish => (3.0, 2.0),
        Kind::Skeleton => (3.0, 15.0),
        Kind::Spider => (3.9, 2.0),
        Kind::Enderman => (8.0, 2.5),
        Kind::Blaze => (3.0, 18.0),
        Kind::WitherSkeleton => (3.3, 2.5),
        Kind::Piglin => (4.4, 2.0),
        Kind::Crossbow => (4.0, 8.0),
        Kind::Hoglin => (4.6, 2.5),
        Kind::Ghast => (2.0, 40.0),
        Kind::MagmaCube => (2.6, 2.0),
        Kind::Shulker => (0.1, 16.0),
    }
}

/// Points a second that it takes from somebody without armour
fn bites(kind: Kind) -> f64 {
    match kind {
        Kind::Zombie => 2.0,
        Kind::Skeleton => 1.2,
        Kind::Creeper => 6.0,
        Kind::Spider => 1.5,
        Kind::Enderman => 4.5,
        Kind::Silverfish => 0.8,
        Kind::Blaze => 2.5,
        Kind::WitherSkeleton => 7.0,
        Kind::Piglin => 5.0,
        Kind::Crossbow => 1.0,
        Kind::Hoglin => 3.0,
        Kind::Ghast => 1.5,
        Kind::MagmaCube => 3.5,
        Kind::Shulker => 1.2,
    }
}

/// Away from the middle of them, 24 blocks
fn away(s: &Sight, now: &Order, from: &[Mob]) -> Order {
    if let Order::Flee { x, z } = now
        && s.far(*x, *z) > 6.0
    {
        return now.clone(); // already running, don't turn at every step
    }
    let n = from.len() as f64;
    let (x, z) = (from.iter().map(|m| m.x).sum::<f64>() / n, from.iter().map(|m| m.z).sum::<f64>() / n);
    let far = s.far(x, z).max(0.1);
    let to = |a: f64, b: f64| (a + (a - b) / far * 24.0).round();
    Order::Flee { x: to(s.x, x), z: to(s.z, z) }
}

/// What it can do without, whatever takes the most room first
pub fn lighten(s: &Sight, keep: Keep) -> Option<Order> {
    use Item::*;
    let kept = |item: Item| match item {
        Junk | RottenFlesh | WoodPick => 0,
        Netherrack if s.dim == Dim::Overworld => 0,
        Netherrack => 192,
        EndStone => 1100,
        Cobble => keep.blocks,
        Feather | Arrow | Thread if !keep.bow => 0,
        Feather | Hay | Arrow | Thread => 16,
        Coal | Log | Planks | Stick => 32,
        Flint | StonePick | StoneAxe | Furnace | Table | Chest | FlintSteel | Shield | IronSword | IronPick | Bed => 1,
        StoneSword => !(s.bag.has(IronSword) || s.bag.has(DiamondSword)) as u32,
        Wool => 3,
        IronHelmet | IronChest | IronLegs | IronBoots | GoldBoots => 0,
        _ => u32::MAX,
    };
    let room = |item: Item, n: u32| if item.lasts().is_some() { n } else { s.bag.count(item).div_ceil(item.stack()) - (s.bag.count(item) - n).div_ceil(item.stack()) };
    s.bag
        .list()
        .into_iter()
        .filter_map(|(item, n)| n.checked_sub(kept(item)).filter(|&n| n > 0).map(|n| (item, n)))
        .filter(|&(item, n)| room(item, n) > 0)
        .max_by_key(|&(item, n)| room(item, n))
        // still full: then some of the blocks, there are more of them everywhere but over the End
        .or_else(|| Some((Cobble, s.bag.count(Cobble))).filter(|&(_, n)| n > 256 && s.bag.free() == 0 && s.dim != Dim::End).map(|(i, n)| (i, n % 64 + 64)))
        // and then something small that is easy to get again
        .or_else(|| [Flint, Wool, Furnace, Table, StoneAxe, StonePick, RawMeat, Coal].into_iter().map(|i| (i, s.bag.count(i))).find(|x| x.1 > 0 && s.bag.free() == 0))
        .map(|(item, n)| Order::Drop { item, n })
}
