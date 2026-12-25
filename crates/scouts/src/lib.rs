//! Bots go out as scouts, see the land, and tell where people made something. [`area`] is what to look at, [`route`] who flies where, [`job`]
//! ties that to the swarm planner, [`world`] keeps what they saw, [`finds`] makes sense of it and [`map`] draws it.

pub mod area;
pub mod finds;
pub mod job;
pub mod map;
pub mod route;
pub mod world;
