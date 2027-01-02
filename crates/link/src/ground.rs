//! Work on foot: what a bot says about it, and the words that orders and answers share. Whole blocks, never decimals.
//! LINK.md says what a bot has to do with each.

use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

/// One block: x, y, z.
pub type Spot = [i32; 3];
/// The lowest and the highest corner. Both belong to it.
pub type Area = [Spot; 2];
/// How many of each, by Minecraft name without `minecraft:`.
pub type Goods = BTreeMap<String, u32>;

/// How the work goes that a bot has on foot. Sent every 10 ticks, also without work, and at once when `job` or `how` changes.
/// Everything in it is from the same tick, so that `job` and `n` always fit together.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct Report {
    pub bot: String,
    pub t: i64,
    /// The newest order it has, as in `state`.
    pub n: u64,
    /// The `job` of its newest order for the ground, empty for none.
    #[serde(default)]
    pub job: String,
    pub how: How,
    /// Building: what is still to be placed in its part, and how many blocks there have to go.
    #[serde(default, skip_serializing_if = "BTreeMap::is_empty")]
    pub need: Goods,
    #[serde(default)]
    pub extra: u32,
    /// What it carries, and how many slots are empty.
    #[serde(default)]
    pub bag: Goods,
    #[serde(default)]
    pub room: u32,
    /// Catches left in its best fishing rod.
    #[serde(default)]
    pub rod: u32,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(tag = "is", rename_all = "lowercase")]
pub enum How {
    Going,
    Done,
    /// Can't go on, and stands still. `why` is `out` (none left of what it needs), `full` (no room), `noway` (can't get there) or
    /// `blocked` (`who` stands at `at`, where a block has to go),
    /// or `plan` (it doesn't have that file, or another one under that name). A reader takes any other word for `noway`.
    Stuck { why: String, #[serde(default, skip_serializing_if = "Option::is_none")] who: Option<String>, #[serde(default, skip_serializing_if = "Option::is_none")] at: Option<Spot> },
    #[serde(other)]
    Unknown,
}

/// What to look at.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(tag = "at", rename_all = "lowercase")]
pub enum Glance {
    /// A part of a building, against the plan in `file` with its lowest corner at `corner`.
    Build { file: String, corner: Spot, area: Area, #[serde(default, skip_serializing_if = "Option::is_none")] sum: Option<String> },
    Crops { area: Area },
    Water { area: Area },
    #[serde(other)]
    Unknown,
}
/// What was there.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(tag = "of", rename_all = "lowercase")]
pub enum Sight {
    /// `steps` is where it has put something to climb on, when `area` is all of the building and more, and `lying` how many of the
    /// `extra` are only things that lie around.
    Build { need: Goods, extra: u32, #[serde(default, skip_serializing_if = "Vec::is_empty")] steps: Vec<Spot>, #[serde(default)] lying: u32 },
    Crops { ripe: u32, growing: u32, bare: u32, /** What most of it is, by the name of the block. */ #[serde(default, skip_serializing_if = "Option::is_none")] most: Option<String> },
    /// Water on top with nothing over it, and dry places beside it to stand on. At most 1500 of each: a line has an end.
    Water { water: Vec<Spot>, stands: Vec<Spot> },
    /// This bot will never tell, for instance because it doesn't have the plan.
    Nothing { why: String },
    #[serde(other)]
    Unknown,
}
