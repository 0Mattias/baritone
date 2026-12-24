//! Every number the yard runs on, and where it comes from. Ticks are 50 ms.
//!
//! **From the code** means Baritone's or the fork's, at `1b651277`. **From the game** means Minecraft's own rules as the Minecraft Wiki
//! has them. **A guess** is what nobody has measured. If a real test ever contradicts a guess, change it here and run it all again.

/// One row of the table that `group-jobs guesses` prints.
pub struct Rule { pub what: &'static str, pub value: f64, pub from: &'static str }
macro_rules! rules { ($($(#[$d:meta])* $name:ident: $t:ty = $v:expr, $what:literal, $from:literal;)*) => {
    $($(#[$d])* pub const $name: $t = $v;)*
    pub const ALL: &[Rule] = &[$(Rule { what: $what, value: $name as f64, from: $from }),*];
} }

rules! {
    WALK: f64 = 20. / 4.317, "ticks to walk one block", "the code, ActionCosts";
    SPRINT: f64 = 20. / 5.612, "ticks to sprint one block, on straight ways of 4 or more", "the code, ActionCosts";
    CLIMB: f64 = 9., "ticks to jump up one block", "a guess";
    DROP: f64 = 5., "ticks more to step down one block, and 2 for each further one", "a guess";
    PILLAR: f64 = 14., "ticks to jump and put a block under the feet", "a guess";
    BRIDGE: f64 = 20. / 1.3, "ticks to sneak on and put a block ahead", "the code's speed for sneaking";
    DIG: f64 = 15. + 6., "ticks to dig away a block of dirt by hand, and the wait after it", "the game (0.75 s) and the code (6 ticks)";
    PLACE: i64 = 4, "ticks between two placed blocks", "the code, rightClickSpeed";
    AIM: i64 = 1, "ticks to sneak and aim before the first one", "a guess";
    AFTER_DIG: i64 = 5, "ticks without placing after a block was broken", "the code, BuilderProcess";
    REACH: f64 = 4.5, "blocks of reach", "the code, blockReachDistance";
    FALL: i32 = 3, "blocks that a bot drops at most", "the code, maxFallHeightNoWater";
    BUCKET_FALL: i32 = 20, "blocks that a bot drops at most with a water bucket, which every builder here has", "the code, maxFallHeightBucket";
    BUCKET: f64 = 14., "ticks to put the water down and take it up again", "a guess";
    GIVE_UP: i64 = 600, "ticks without getting any further, after which a builder says that it's stuck", "a guess, Baritone doesn't notice this yet";
    THINK: i64 = 4, "ticks to find a way", "a guess";
    CROWD: f64 = 2., "times as long for a step into somebody else", "a guess";
    NUDGE: i64 = 8, "ticks until two bots in one place have pushed each other apart", "a guess";
    REAP: i64 = 2, "ticks for each harvested plant", "the code: one to aim, one to click";
    PLANT: i64 = 4, "ticks for each planted seed", "the code, rightClickSpeed";
    PICK_UP: i64 = 10, "ticks until something dropped can be picked up", "the game";
    SCATTER: f64 = 0.3, "share of the drops that land one block beside the plant", "a guess";
    OPEN_CHEST: i64 = 8, "ticks to open a chest and see what is in it", "a guess, Baritone can't do this yet";
    MOVE_STACK: i64 = 3, "ticks for each stack taken out or put in", "a guess, Baritone can't do this yet";
    CAST: i64 = 20, "ticks from the throw until the bobber lies still", "a guess, Baritone can't fish yet";
    BITE_LEAST: i64 = 100, "ticks to wait for a fish, at least, without Lure", "the game";
    BITE_MOST: i64 = 600, "ticks to wait for a fish, at most", "the game";
    COME_LEAST: i64 = 20, "ticks that the fish swims up, at least", "the game";
    COME_MOST: i64 = 80, "ticks that the fish swims up, at most", "the game";
    REACT: i64 = 4, "ticks from the bite to the pull", "a guess";
    LAND: i64 = 15, "ticks until the catch is in the bag", "a guess";
    ROD: u32 = 64, "catches until a rod breaks, without Unbreaking or Mending", "the game";
    FISH: f64 = 0.85, "share of catches that are fish", "the game";
    TREASURE: f64 = 0.05, "share that is treasure, in open water", "the game";
    GROW: f64 = 4096. / 3., "ticks between two chances of a plant to grow", "the game, randomTickSpeed 3";
    RESPAWN: i64 = 60, "ticks from death to standing at the spawn again", "a guess, Baritone can't do this yet";
    SLOTS: u32 = 33, "slots for goods, 3 are kept for tools", "the game has 36, the 3 are a guess";
    SAY: i64 = 2, "ticks between two reports of a bot", "the code, SwarmBot";
}
