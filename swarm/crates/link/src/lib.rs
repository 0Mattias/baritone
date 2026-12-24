//! `swarm-link`, version 1: one JSON object on each line. LINK.md describes it for whoever writes the other end.
//!
//! A reader skips kinds, orders and fields that it does not know, so small additions keep the version. A change that an
//! old reader would get wrong raises it.

pub mod feed;

use std::collections::BTreeMap;
use serde::{Deserialize, Deserializer, Serialize, Serializer};

pub const VERSION: u32 = 1;
/// Blocks, or blocks per tick.
pub type Vec3 = [f64; 3];

/// Bot to planner.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(tag = "k", rename_all = "lowercase")]
pub enum Up {
    /// First line of every connection, and again after a reconnect.
    Hello { v: u32, bot: String, #[serde(default)] name: String, #[serde(default)] can: Vec<String> },
    State(State),
    Saw(Saw),
    /// This bot's hit reached `other`.
    Touch { bot: String, t: i64, other: String },
    /// Order `n` will not be followed.
    Cannot { bot: String, t: i64, n: u64, #[serde(default)] why: String },
    Bye { bot: String, t: i64, #[serde(default)] why: String },
    /// After `hello`, and whenever it changes: bots in different places never meet, whatever their coordinates say.
    Where {
        bot: String,
        #[serde(default)]
        t: i64,
        /// Its address as that game has it, or empty when it doesn't know.
        #[serde(default)]
        server: String,
        /// For instance `minecraft:the_nether`.
        #[serde(default)]
        dim: String,
        /// Rock overhead everywhere. Nobody can fly straight at anything there, or circle.
        #[serde(default)]
        roof: bool,
    },
    /// What is ahead on a journey, now and then, and nothing when it is over. To look at, not to steer by.
    Route { bot: String, #[serde(default)] t: i64, #[serde(default)] at: Vec<Vec3> },
    /// A player that this bot had in sight isn't there any more.
    Gone(Gone),
    /// One that had left the server is on it again. Nobody can do anything to it before its own game has loaded.
    Back { bot: String, t: i64, other: String },
    /// What its game shows of somebody in a fight, whenever that changes.
    Foe(Foe),
    /// How work on foot goes. Only what the planner here needs of it.
    Work { bot: String, t: i64, #[serde(default)] job: String, #[serde(default)] how: How, #[serde(default)] bag: BTreeMap<String, u32> },
    #[serde(other)]
    Unknown,
}

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct How {
    /// `going`, `done` or `stuck`.
    pub is: String,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub why: String,
}

/// The last that was seen of a player, and what became of it.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct Gone {
    pub bot: String,
    /// The tick on which it was at `p`, and the one on which it was gone.
    pub t: i64,
    pub at: i64,
    pub other: String,
    /// `left` the server, `died`, `far` for out of sight, or `jumped` for away from close by, still on the server.
    pub how: String,
    #[serde(serialize_with = "milli", deserialize_with = "finite")]
    pub p: Vec3,
    #[serde(serialize_with = "milli", deserialize_with = "finite")]
    pub v: Vec3,
    #[serde(default)]
    pub gliding: bool,
    /// How high dry ground is below it. Nothing over lava, water, the void or land that isn't loaded.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub ground: Option<f64>,
}

/// The bot itself, every tick or every second tick.
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct State {
    pub bot: String,
    /// The server's tick. All bots have to use the same clock.
    pub t: i64,
    #[serde(serialize_with = "milli", deserialize_with = "finite")]
    pub p: Vec3,
    #[serde(serialize_with = "milli", deserialize_with = "finite")]
    pub v: Vec3,
    /// Yaw and pitch in degrees, as the game counts them.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub look: Option<[f32; 2]>,
    pub hp: f32,
    #[serde(default)]
    pub gliding: bool,
    /// Rockets left, all slots together.
    #[serde(default)]
    pub rockets: u32,
    /// Elytra durability left.
    #[serde(default)]
    pub wing: u32,
    /// The newest order that arrived, 0 for none.
    #[serde(default)]
    pub order: u64,
    /// How far it is with a journey: `up`, `search`, `way`, `there`, `down` or `failed`. Not said without one.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub trip: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub fit: Option<Fit>,
}

/// How fit a bot is for a fight. Only from one that can `strike`.
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct Fit {
    /// Health on top, from golden apples and totems.
    #[serde(default)]
    pub extra: f32,
    #[serde(default)]
    pub totems: u32,
    #[serde(default)]
    pub apples: u32,
    #[serde(default)]
    pub arrows: u32,
    /// The tick on which it will hit, if it can, and how hard, before armor.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub eta: Option<i64>,
    #[serde(default)]
    pub blow: f32,
}

/// What a game shows of another player in a fight.
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct Foe {
    pub bot: String,
    pub t: i64,
    pub other: String,
    /// Health with what an apple adds, where the server tells.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub hp: Option<f32>,
    /// Totems that it has used up since this bot first saw it.
    #[serde(default)]
    pub pops: u32,
    /// When it was last hurt, by anybody, and by how hard a blow of this bot's, if it was that.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub hurt: Option<i64>,
    #[serde(default)]
    pub blow: f32,
}

/// Another player, as this bot's client shows it.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct Saw {
    pub bot: String,
    pub t: i64,
    pub other: String,
    #[serde(serialize_with = "milli", deserialize_with = "finite")]
    pub p: Vec3,
    #[serde(default)]
    pub gliding: bool,
}

/// Planner to bot.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(tag = "k", rename_all = "lowercase")]
pub enum Down {
    /// The answer to `hello`.
    Welcome { v: u32, bot: String },
    Order(Order),
    #[serde(other)]
    Unknown,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct Order {
    pub bot: String,
    /// Counts up. A bot ignores an order that is older than the one it has.
    pub n: u64,
    pub t: i64,
    /// Good up to this tick. After it, and with nothing newer, the bot lands by itself.
    pub until: i64,
    #[serde(default)]
    pub job: String,
    pub act: Act,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(tag = "do", rename_all = "lowercase")]
pub enum Act {
    /// Be at a point that moves: `at` on tick `from`, then `vel` further each tick. `vel` zero means wait around there.
    Fly {
        #[serde(serialize_with = "milli", deserialize_with = "finite")]
        at: Vec3,
        #[serde(serialize_with = "milli", deserialize_with = "finite")]
        vel: Vec3,
        from: i64,
    },
    /// Cut `other` off and hit it. `at`, `vel` and `from` say where the planner has it, for a bot that cannot see it.
    Meet {
        other: String,
        #[serde(serialize_with = "milli", deserialize_with = "finite")]
        at: Vec3,
        #[serde(serialize_with = "milli", deserialize_with = "finite")]
        vel: Vec3,
        from: i64,
        /// With nowhere to cut it off, turn in behind it instead of flying alongside. Only for comparing with that.
        #[serde(default, skip_serializing_if = "std::ops::Not::not")]
        alone: bool,
    },
    /// Come down on `other` from above with a mace and get away again, over and over. `role` is `strike`, `hold`
    /// for staying at its side with a sword, or `rest` for getting away and eating. Don't hit before the tick `due`. `need` is the blow that is wanted, before armor. `shoot` allows the bow in between.
    Strike {
        other: String,
        #[serde(serialize_with = "milli", deserialize_with = "finite")]
        at: Vec3,
        #[serde(serialize_with = "milli", deserialize_with = "finite")]
        vel: Vec3,
        from: i64,
        role: String,
        #[serde(default)]
        due: i64,
        #[serde(default)]
        need: f32,
        #[serde(default)]
        shoot: bool,
    },
    /// Hold this look and light no fireworks. For the runner of a test: nobody who chases slows down on purpose.
    Glide {
        #[serde(serialize_with = "milli", deserialize_with = "finite")]
        way: Vec3,
    },
    /// Go to a place however far off, with the bot's own pathfinder, and circle there. Under a roof it always lands instead.
    Travel {
        #[serde(serialize_with = "milli", deserialize_with = "finite")]
        to: Vec3,
        /// Come down at the end.
        #[serde(default, skip_serializing_if = "std::ops::Not::not")]
        land: bool,
        /// The dimension that `to` is in. A bot that is in another one refuses.
        #[serde(default, skip_serializing_if = "Option::is_none")]
        dim: Option<String>,
    },
    /// Stop flying where it is safe.
    Land,
    /// On foot: walk to within `near` blocks, up to `high` higher or lower.
    Go {
        to: [i32; 3],
        near: i32,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        high: Option<i32>,
    },
    /// On foot: make `area` as the plan in `file` has it, with the plan's lowest corner at `corner`.
    Build { file: String, corner: [i32; 3], area: [[i32; 3]; 2], #[serde(default)] off: Vec<[[i32; 3]; 2]>, #[serde(default, skip_serializing_if = "Option::is_none")] sum: Option<String> },
    #[serde(other)]
    Unknown,
}

impl Act {
    pub fn name(&self) -> &'static str {
        match self { Act::Fly { .. } => "fly", Act::Meet { .. } => "meet", Act::Strike { .. } => "strike", Act::Glide { .. } => "glide", Act::Travel { .. } => "travel", Act::Land => "land", Act::Go { .. } => "go", Act::Build { .. } => "build", Act::Unknown => "unknown" }
    }
    /// A name for this piece of work on foot. The same work keeps it, or the bot would begin again with every order.
    pub fn piece(&self) -> Option<String> {
        match self {
            Act::Go { to: [x, y, z], .. } => Some(format!("go-{x}-{y}-{z}")),
            Act::Build { file, corner: [x, y, z], .. } => Some(format!("build-{file}-{x}-{y}-{z}")),
            _ => None,
        }
    }
}

impl Up {
    pub fn line(&self) -> String { serde_json::to_string(self).expect("plain data") }
    pub fn read(line: &str) -> Result<Up, String> { serde_json::from_str(line).map_err(|e| e.to_string()) }
}
impl Down {
    pub fn line(&self) -> String { serde_json::to_string(self).expect("plain data") }
    pub fn read(line: &str) -> Result<Down, String> { serde_json::from_str(line).map_err(|e| e.to_string()) }
}

/// Three places are enough and keep the lines short.
fn milli<S: Serializer>(v: &Vec3, s: S) -> Result<S::Ok, S::Error> { v.map(|x| (x * 1000.).round() / 1000.).serialize(s) }
fn finite<'de, D: Deserializer<'de>>(d: D) -> Result<Vec3, D::Error> {
    let v = Vec3::deserialize(d)?;
    if v.iter().all(|x| x.abs() < 1e8) { Ok(v) } else { Err(serde::de::Error::custom("a place outside the world")) }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn every_message_survives_the_trip() {
        let act = Act::Meet { other: "runner".into(), at: [1.5, 80., -3.25], vel: [1.683, 0., 0.], from: 40, alone: true };
        let downs = [Down::Welcome { v: VERSION, bot: "a".into() }, Down::Order(Order { bot: "a".into(), n: 7, t: 41, until: 81, job: "1".into(), act }), Down::Order(Order { bot: "a".into(), n: 8, t: 42, until: 82, job: "run".into(), act: Act::Glide { way: [0., 0.6, -0.8] } }), Down::Order(Order { bot: "a".into(), n: 9, t: 43, until: 83, job: "2".into(), act: Act::Travel { to: [3000., 200., -5.5], land: true, dim: Some("minecraft:overworld".into()) } }), Down::Order(Order { bot: "a".into(), n: 10, t: 44, until: 84, job: "2".into(), act: Act::Build { file: "a.schem".into(), corner: [1, 2, 3], area: [[1, 2, 3], [4, 5, 6]], off: vec![], sum: Some("00ff00ff".into()) } }), Down::Order(Order { bot: "a".into(), n: 11, t: 45, until: 85, job: "2".into(), act: Act::Go { to: [1, 2, 3], near: 1, high: Some(0) } })];
        for d in downs { assert_eq!(Down::read(&d.line()).unwrap(), d); }
        let ups = [
            Up::Hello { v: VERSION, bot: "a".into(), name: "Dev".into(), can: vec!["fly".into()] },
            Up::State(State { bot: "a".into(), t: 3, p: [0.5, 80., 0.5], v: [1., 0., 0.], look: Some([-90., 3.5]), hp: 20., gliding: true, rockets: 64, wing: 400, order: 2, trip: Some("way".into()), fit: Some(Fit { extra: 16., totems: 2, apples: 3, arrows: 0, eta: Some(40), blow: 61.5 }) }),
            Up::Foe(Foe { bot: "a".into(), t: 9, other: "runner".into(), hp: Some(12.5), pops: 1, hurt: Some(8), blow: 40. }),
            Up::Saw(Saw { bot: "a".into(), t: 3, other: "runner".into(), p: [9., 80., 0.], gliding: true }),
            Up::Touch { bot: "a".into(), t: 4, other: "runner".into() },
            Up::Cannot { bot: "a".into(), t: 5, n: 7, why: "no rockets".into() },
            Up::Bye { bot: "a".into(), t: 6, why: "stopping".into() },
            Up::Where { bot: "a".into(), t: 3, server: "localhost".into(), dim: "minecraft:the_nether".into(), roof: true },
            Up::Route { bot: "a".into(), t: 3, at: vec![[1., 2., 3.], [4., 5., 6.]] },
            Up::Gone(Gone { bot: "a".into(), t: 3, at: 5, other: "runner".into(), how: "left".into(), p: [9., 80., 0.], v: [1.5, 0., 0.], gliding: true, ground: Some(64.) }),
            Up::Back { bot: "a".into(), t: 900, other: "runner".into() },
            Up::Work { bot: "a".into(), t: 9, job: "1-go".into(), how: How { is: "stuck".into(), why: "noway".into() }, bag: [("obsidian".to_string(), 64)].into() },
        ];
        for u in ups { assert_eq!(Up::read(&u.line()).unwrap(), u); }
    }

    #[test]
    fn new_kinds_fields_and_orders_are_skipped_not_refused() {
        assert_eq!(Up::read(r#"{"k":"mood","bot":"a"}"#).unwrap(), Up::Unknown);
        assert_eq!(Down::read(r#"{"k":"party"}"#).unwrap(), Down::Unknown);
        let o = Down::read(r#"{"k":"order","bot":"a","n":1,"t":0,"until":9,"act":{"do":"fish","at":[1,2,3]},"mood":"good"}"#).unwrap();
        assert!(matches!(o, Down::Order(Order { act: Act::Unknown, .. })));
        assert!(matches!(Up::read(r#"{"k":"state","bot":"a","t":0,"p":[0,1,2],"v":[0,0,0],"hp":20}"#).unwrap(), Up::State(_)));
    }

    #[test]
    fn broken_lines_are_errors() {
        for l in ["", "{", "[]", r#"{"k":"state","bot":"a"}"#, r#"{"k":"state","bot":"a","t":0,"p":[1e99,0,0],"v":[0,0,0],"hp":20}"#] { assert!(Up::read(l).is_err(), "{l}"); }
    }
}
