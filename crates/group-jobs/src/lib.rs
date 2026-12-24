//! Splits a build, a farm and a fishing spot between several bots.
//!
//! [`plan`] is the planner. It has no clock, no socket and no Minecraft in it: what bots say goes into [`plan::Boss::hear`],
//! [`plan::Boss::tick`] is called on every server tick, and what it returns is sent to the bots.
//!
//! [`yard`] is a made-up world with made-up bots to try the planner in. **No bot here is real, and nothing in here has talked
//! to Minecraft.** What the yard only guesses is listed in [`yard::rules`].

pub mod plan;
pub mod place;
pub mod yard;
pub use place::{Area, Pos};
