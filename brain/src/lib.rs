//! One bot, from an empty inventory to an elytra.
//!
//! [`brain`] decides, with rules and a plan that it makes again whenever something changed. It only knows what a [`sight::Sight`] tells it
//! and what it remembers, and it only acts by [`order::Order`]s. [`world`] is a made-up Minecraft that carries the orders out, good
//! enough to starve, burn, fall and get lost in. [`play`] puts the two together. [`steps`] is the map of what needs what, and says for
//! each order whether Baritone can do it today.

pub mod brain;
pub mod crew;
pub mod dice;
pub mod link;
pub mod order;
pub mod play;
pub mod sight;
pub mod steps;
pub mod things;
pub mod world;
