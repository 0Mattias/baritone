//! What goes between the planner and the bots. Meant as additions to `swarm-link`, version 1: same envelope, new orders for
//! work on the ground, and new things for a bot to say.

use crate::{Area, Pos};
use std::collections::BTreeMap;
use std::sync::Arc;

/// A block or an item, by its Minecraft name without `minecraft:`.
pub type Item = Arc<str>;
/// How many of each.
pub type Goods = BTreeMap<Item, u32>;
/// A piece of work somebody was given. The same number in a later order means: go on with it.
pub type Task = u64;

/// What the building should look like. Bots get it once, by the name of a file that every one of them has.
#[derive(Clone, Debug, PartialEq)]
pub struct Site {
    pub name: String,
    /// The plan and a rim of air round it, so that scaffolding beside the building counts as wrong and is taken away.
    pub area: Area,
    /// Everything in `area` that isn't in here should be air.
    pub want: BTreeMap<Pos, Item>,
}

#[derive(Clone, Debug, PartialEq)]
pub enum Act {
    /// Stop working as soon as it's safe, and stay there. What a stop sends.
    Halt,
    /// Walk to within `near` blocks of `to`.
    Go { to: Pos, near: i32, /** Without breaking anything on the way. */ gently: bool },
    /// Make this part of a site as the plan says. `off` are the parts of others: don't dig or put scaffolding there.
    Build { site: Arc<Site>, area: Area, off: Vec<Area>, /** What it has climbed on stays for now. */ leave: bool, /** What others have climbed on, to be taken away like its own. */ steps: Vec<Pos> },
    /// Harvest what is ripe and plant what is bare, until there is nothing left to do. `area` holds the soil and the crops.
    /// `seeds` is the only thing to plant there, if it matters.
    Farm { area: Area, seeds: Option<Item> },
    /// Stand at `stand` and fish at `water`, until the rod breaks, the bag is full or something else is ordered.
    Fish { stand: Pos, water: Pos },
    /// Take these out of a chest, or as many as there are.
    Take { chest: Pos, goods: Goods },
    /// Put everything in a chest but these.
    Put { chest: Pos, keep: Goods },
}
impl Act {
    pub fn name(&self) -> &'static str { match self { Act::Halt => "halt", Act::Go { .. } => "go", Act::Build { .. } => "build", Act::Farm { .. } => "farm", Act::Fish { .. } => "fish", Act::Take { .. } => "take", Act::Put { .. } => "put" } }
}

#[derive(Clone, Debug, PartialEq)]
pub struct Order {
    pub bot: String,
    /// Counts up. An order with a lower number than the last is ignored.
    pub n: u64,
    /// The last server tick it is good for. After that a bot with nothing newer halts by itself, and only then may its part
    /// go to somebody else.
    pub until: i64,
    pub task: Task,
    pub act: Act,
}

/// What to look at. Any bot near enough can answer, whatever it is working on.
#[derive(Clone, Debug, PartialEq)]
pub enum Glance { Build { site: Arc<Site>, area: Area }, Crops { area: Area }, Water { area: Area } }

#[derive(Clone, Debug, PartialEq)]
pub enum Down { Order(Order), Look { bot: String, id: u64, what: Glance } }
impl Down { pub fn bot(&self) -> &str { match self { Down::Order(o) => &o.bot, Down::Look { bot, .. } => bot } } }

/// How the task goes that a bot is on.
#[derive(Clone, Debug, PartialEq, Default)]
pub enum How {
    #[default]
    Going,
    Done,
    /// Can't go on, and stands still until it's told something else.
    Stuck(Why),
}
#[derive(Clone, Debug, PartialEq)]
pub enum Why {
    /// It has none of what's still to be placed, planted or fished with.
    Out,
    /// No room for more.
    Full,
    /// Somebody stands where a block has to go.
    InTheWay { who: String, at: Pos },
    /// There is no way there.
    NoWay,
    /// It doesn't have the plan of this building, or another one under the same name.
    Plan,
}

#[derive(Clone, Debug, PartialEq, Default)]
pub struct Report {
    pub task: Task,
    pub how: How,
    /// Building: what is still to be placed in its part.
    pub need: Goods,
    /// Building: blocks in its part that have to go.
    pub extra: u32,
}

#[derive(Clone, Debug, PartialEq)]
pub struct State {
    pub bot: String,
    pub t: i64,
    /// Feet.
    pub at: Pos,
    pub hp: f32,
    /// The newest order it has.
    pub n: u64,
    pub report: Report,
    pub bag: Goods,
    /// Empty slots.
    pub room: u32,
    /// Catches left in the rod that has most, and how many rods there are.
    pub rod: u32,
}

#[derive(Clone, Debug, PartialEq)]
pub enum Seen {
    /// `steps` is where it has put something to climb on.
    Build { need: Goods, extra: u32, lying: u32, steps: Vec<Pos> },
    /// `most` is the block that most of it is.
    Crops { ripe: u32, growing: u32, bare: u32, most: Option<Item> },
    /// Water on top with nothing over it, and dry places beside it to stand on.
    Water { water: Vec<Pos>, stands: Vec<Pos> },
    /// It never will tell, and this is why.
    Nothing { why: String },
}

#[derive(Clone, Debug, PartialEq)]
pub enum Up {
    Hello { bot: String },
    State(State),
    /// It opened a chest, and this is what is in it now.
    Chest { bot: String, t: i64, at: Pos, holds: Goods, room: u32 },
    Seen { bot: String, t: i64, id: u64, what: Seen },
    Bye { bot: String, why: String },
}
impl Up { pub fn bot(&self) -> &str { match self { Up::Hello { bot } | Up::Chest { bot, .. } | Up::Seen { bot, .. } | Up::Bye { bot, .. } => bot, Up::State(s) => &s.bot } } }

/// More than anybody carries: all of it stays with whoever has it.
pub const MINE: u32 = 10_000;

pub fn total(g: &Goods) -> u32 { g.values().sum() }
pub fn have(g: &Goods, i: &str) -> u32 { g.get(i).copied().unwrap_or(0) }
/// `a` without `b`.
pub fn without(a: &Goods, b: &Goods) -> Goods { a.iter().filter_map(|(k, n)| { let n = n.saturating_sub(have(b, k)); (n > 0).then(|| (k.clone(), n)) }).collect() }
pub fn plus(a: &mut Goods, b: &Goods) { for (k, n) in b { *a.entry(k.clone()).or_default() += n; } }
/// What is in both.
pub fn both(a: &Goods, b: &Goods) -> Goods { a.iter().filter_map(|(k, n)| { let n = (*n).min(have(b, k)); (n > 0).then(|| (k.clone(), n)) }).collect() }
/// "12 glass and 3 planks"
pub fn say(g: &Goods) -> String {
    let mut w: Vec<String> = g.iter().map(|(k, n)| format!("{n} {}", k.replace('_', " "))).collect();
    let last = w.pop();
    match (w.is_empty(), last) { (_, None) => "nothing".into(), (true, Some(l)) => l, (false, Some(l)) => format!("{} and {l}", w.join(", ")) }
}
