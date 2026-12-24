//! The map of every step from nothing to an elytra: what it needs, and what Baritone can already do for it.
//!
//! Read from the code of the fork: main branch at c11cd653, `claude/group-orders` at e1147e80, `claude/hunt-all` at 199dbb39. A second reader
//! tried to refute each row. Nothing here was run in a real game. What is the game's own behaviour, and not in the code, is from knowledge.

use crate::order::Status::{self, *};

pub struct Step {
    pub name: &'static str,
    /// Names of the steps before it
    pub after: &'static [&'static str],
    /// What the brain orders for it
    pub orders: &'static str,
    /// What is there today
    pub today: &'static str,
    /// What is missing
    pub missing: &'static str,
    pub status: Status,
}

const fn step(name: &'static str, after: &'static [&'static str], orders: &'static str, today: &'static str, missing: &'static str, status: Status) -> Step {
    Step { name, after, orders, today, missing, status }
}

pub const STEPS: &[Step] = &[
    step("Wood", &[], "mine", "`#mine 8 oak_log birch_log spruce_log` and so on. With no tree in sight it digs down instead of looking around, so set `exploreForBlocks false` and send it on with `#goto`", "", Today),
    step("First pickaxe", &["Wood"], "craft, place", "Putting the table down: `#sel clear`, `#sel 1 x y z`, `#sel 2 x y z`, `#sel set crafting_table`", "Crafting: clicks in a window", Missing),
    step("Stone tools", &["First pickaxe"], "mine, craft", "`#mine 16 cobblestone stone`. By hand it breaks stone for ever and gets nothing", "Crafting", Missing),
    step("Food", &["Stone tools"], "hunt, smelt", "`#follow entity cow` stays 3 blocks behind it. `#mine hay_block` for bread", "Hitting. Cooking: clicks in a furnace, and waiting", Missing),
    step("Bed", &["Food"], "hunt, craft, sleep", "`#mine white_bed` breaks one in a village, but doesn't notice that it has it (fixed on `claude/hunt-all`)", "Lying down: a right click on a block", Missing),
    step("Iron", &["Stone tools"], "mine, smelt", "`#mine 34 iron_ore deepslate_iron_ore` sees ore through stone. For servers that hide ore there is `allowOnlyExposedOres`", "Smelting", Missing),
    step("Iron gear", &["Iron"], "craft, wear", "", "Crafting, and putting it on", Missing),
    step("Water", &["Iron gear"], "fill bucket", "`#goto water` fails at nearly every lake and wanders off (fixed on `claude/hunt-all`)", "Scooping water up and pouring it. Today a bucket is only for falls", Missing),
    step("Diamonds", &["Iron gear", "Water"], "mine", "`#mine 5 diamond_ore deepslate_diamond_ore`. It leaves ore with lava beside or above it, but digs ore that lies on lava", "", Today),
    step("Obsidian", &["Diamonds", "Water"], "pour, mine", "`#mine 10 obsidian`, but not what has lava or still water beside it, and that is most of a lake", "Pouring water over lava, and taking it away again before it digs", Missing),
    step("Nether portal", &["Obsidian"], "build portal, light portal", "The frame: `#sel set obsidian` on its four sides, or `#build` with a small plan", "Lighting it", Missing),
    step("Diamond gear", &["Diamonds", "Nether portal"], "mine, craft, wear", "`#mine`", "Crafting, and putting it on", Missing),
    step("The Nether", &["Nether portal", "Diamond gear"], "enter, go", "`#goto nether_portal` walks right in. With none known it wanders off for ever", "", Today),
    step("Blaze rods", &["The Nether"], "go, fight", "`#goto x z` far away in a straight line, then `#goto spawner` once `#find` knows one", "Fighting. Something that looks at what comes into view on the way: today `#find` only answers in chat", Missing),
    step("Ender pearls", &["The Nether"], "ambush", "`#sel` builds the low roof", "Looking an enderman in the eye, and hitting", Missing),
    step("Eyes of ender", &["Blaze rods", "Ender pearls"], "craft", "", "Crafting", Missing),
    step("Packing", &["Eyes of ender"], "mine, hunt", "`#mine 1050 cobblestone stone`, 17 slots of it", "Throwing things away. With a full bag `#mine` just stands there", Missing),
    step("Stronghold", &["Packing"], "throw eye, go", "`#goto x z`. `#goto end_portal_frame` fails and wanders off (fixed on `claude/hunt-all`, then it digs down to it)", "Throwing an eye, and reading which way it flies", Missing),
    step("End portal", &["Stronghold"], "fill frames, enter", "", "Eyes into the frames. And Baritone never steps into an End portal", Missing),
    step("Outer islands", &["End portal"], "bridge", "`#goto 1100 0` should work, but only straight along x or z: sideways the search gives up without a word. Needs `allowInventory true`. By its own costs about 26 minutes. Nobody has tried it", "What to do when something pushes it off", Today),
    step("End ship", &["Outer islands"], "go", "`#goto dragon_wall_head` once `#find` knows one: only ships have that block", "Looking at what comes into view on the way", Missing),
    step("Elytra", &["End ship"], "take elytra", "`#goto` climbs up, digging and placing", "Hitting the frame that it hangs in. Shulkers", Missing),
];

/// What has to go on all the time, whichever step it is at
pub const ALWAYS: &[Step] = &[
    step("Say how it is", &[], "", "Place, health and speed over the swarm's link. On `claude/group-orders` also the bag, and why an order on foot ended", "Hunger, armour, mobs, day time, blocks in view. `#goto` ends the same way whether it arrived or not", Branch),
    step("Eat", &[], "eat", "At 6 or less it only stops sprinting", "All of it", Missing),
    step("Get well", &[], "hide", "`#sel shell cobblestone` could wall it in, far too slowly", "Closing a hole at once", Missing),
    step("Run away", &[], "flee", "`#goal x z`, then `#invert`. It runs until told to stop", "It runs from a place, not from mobs. And it doesn't keep away from spawners: `Avoidance.java:70` looks for `mob_spawner`, but they are stored as `spawner` (fixed on `claude/hunt-all`)", Today),
    step("Fight", &[], "fight", "The swarm hits other players (`SwarmProcess.hit`)", "Mobs, a shield, the sword in hand", Missing),
    step("Out of lava", &[], "get out", "A bot that is walking climbs out if the bank is level", "Nothing starts it", Missing),
    step("Come back after dying", &[], "respawn, fetch", "It remembers where it died", "The click on respawn. The old order goes on after it, at the same numbers, even in another dimension", Missing),
    step("Bag", &[], "drop", "", "Throwing things away", Missing),
    step("Orders that hang", &[], "wait", "`#stop`, and the order again. But `#stop` also throws it out of the swarm's link", "It can stand still for ever without a word. The brain watches for that itself", Today),
];
