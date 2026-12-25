//! What a scout says about the land. It only counts; what that means is worked out in the `scouts` crate, which sees more than
//! one chunk. LINK.md says how to read it.

use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct Spied {
    pub bot: String,
    pub t: i64,
    #[serde(default)]
    pub dim: String,
    pub of: Vec<Chunk>,
}

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct Chunk {
    /// Chunk numbers, not blocks.
    pub at: [i32; 2],
    /// For each 4 by 4 columns, x fastest, one byte with the color on a map and one with half the height over the bottom of the
    /// world. In base64.
    #[serde(default)]
    pub top: String,
    /// How many sections look as if the server read them from its disk, and how many as if it had just made them.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub age: Option<[u32; 2]>,
    /// By block, for each height at which there are some eight numbers: how many, how many of them under the open sky, and the
    /// lowest and the highest corner of the box round them: x and z within the chunk, y in the world.
    #[serde(default, skip_serializing_if = "BTreeMap::is_empty")]
    pub has: BTreeMap<String, Vec<i32>>,
}

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct Met {
    pub bot: String,
    pub t: i64,
    #[serde(default)]
    pub dim: String,
    pub of: Vec<Thing>,
}

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct Thing {
    /// The server's number for it, until the server starts again.
    pub id: i64,
    /// `oak_boat`, `tame wolf`, `named cow`. Never the name itself.
    pub what: String,
    pub at: [i32; 3],
}
