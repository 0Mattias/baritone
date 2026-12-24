//! `swarm-link`, version 1: one JSON object on each line. LINK.md describes it for whoever writes the other end.
//!
//! A reader skips kinds, orders and fields that it does not know, so small additions keep the version. A change that an
//! old reader would get wrong raises it.

pub mod feed;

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
    /// This bot's client was told that `other` was hurt, and by whom. Only bots with `hurt` in `can` say it.
    Hurt { bot: String, t: i64, other: String, by: String },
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
    #[serde(other)]
    Unknown,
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
    /// Like `Fly`, and up on fireworks and down without them where that is quicker. Only for bots with `sweep` in `can`.
    Sweep {
        #[serde(serialize_with = "milli", deserialize_with = "finite")]
        at: Vec3,
        #[serde(serialize_with = "milli", deserialize_with = "finite")]
        vel: Vec3,
        from: i64,
    },
    /// Stay `off` from that player, closely, and hit any of `foes` who comes into reach. Go for one of them who comes within
    /// `out` blocks of the player, and back as soon as he is further off. `at`, `vel` and `from` say where the
    /// planner has the player, for a bot that doesn't see them. Only for bots with `guard` in `can`.
    Guard {
        other: String,
        #[serde(serialize_with = "milli", deserialize_with = "finite")]
        off: Vec3,
        #[serde(serialize_with = "milli", deserialize_with = "finite")]
        at: Vec3,
        #[serde(serialize_with = "milli", deserialize_with = "finite")]
        vel: Vec3,
        from: i64,
        #[serde(default)]
        foes: Vec<String>,
        #[serde(default)]
        out: f64,
    },
    /// Go to the supplies at `at`, come down there, and take fireworks and an elytra until there are this many fireworks and
    /// this much durability. Then stay there. Only for bots with `refill` in `can`.
    Refill {
        #[serde(serialize_with = "milli", deserialize_with = "finite")]
        at: Vec3,
        rockets: u32,
        wing: u32,
        /// The dimension that `at` is in. A bot that is in another one refuses.
        #[serde(default, skip_serializing_if = "Option::is_none")]
        dim: Option<String>,
    },
    /// Stop flying where it is safe.
    Land,
    #[serde(other)]
    Unknown,
}

impl Act {
    pub fn name(&self) -> &'static str {
        match self { Act::Fly { .. } => "fly", Act::Meet { .. } => "meet", Act::Glide { .. } => "glide", Act::Travel { .. } => "travel", Act::Sweep { .. } => "sweep", Act::Guard { .. } => "guard", Act::Refill { .. } => "refill", Act::Land => "land", Act::Unknown => "unknown" }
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
        let downs = [Down::Welcome { v: VERSION, bot: "a".into() }, Down::Order(Order { bot: "a".into(), n: 7, t: 41, until: 81, job: "1".into(), act }), Down::Order(Order { bot: "a".into(), n: 8, t: 42, until: 82, job: "run".into(), act: Act::Glide { way: [0., 0.6, -0.8] } }),
            Down::Order(Order { bot: "a".into(), n: 12, t: 43, until: 83, job: "2".into(), act: Act::Travel { to: [3000., 200., -5.5], land: true, dim: Some("minecraft:overworld".into()) } }),
            Down::Order(Order { bot: "a".into(), n: 9, t: 43, until: 83, job: "2".into(), act: Act::Sweep { at: [1., 80., 2.], vel: [0., 0., 1.683], from: 43 } }),
            Down::Order(Order { bot: "a".into(), n: 11, t: 43, until: 83, job: "2".into(), act: Act::Guard { other: "friend".into(), off: [0., 1., 3.], at: [1., 80., 2.], vel: [0., 0., 1.683], from: 43, foes: vec!["runner".into()], out: 15. } }),
            Down::Order(Order { bot: "a".into(), n: 10, t: 44, until: 84, job: "supplies".into(), act: Act::Refill { at: [1., 64., 2.], rockets: 640, wing: 400, dim: Some("minecraft:overworld".into()) } })];
        for d in downs { assert_eq!(Down::read(&d.line()).unwrap(), d); }
        let ups = [
            Up::Hello { v: VERSION, bot: "a".into(), name: "Dev".into(), can: vec!["fly".into()] },
            Up::State(State { bot: "a".into(), t: 3, p: [0.5, 80., 0.5], v: [1., 0., 0.], look: Some([-90., 3.5]), hp: 20., gliding: true, rockets: 64, wing: 400, order: 2, trip: Some("way".into()) }),
            Up::Saw(Saw { bot: "a".into(), t: 3, other: "runner".into(), p: [9., 80., 0.], gliding: true }),
            Up::Touch { bot: "a".into(), t: 4, other: "runner".into() },
            Up::Hurt { bot: "a".into(), t: 4, other: "friend".into(), by: "runner".into() },
            Up::Cannot { bot: "a".into(), t: 5, n: 7, why: "no rockets".into() },
            Up::Bye { bot: "a".into(), t: 6, why: "stopping".into() },
            Up::Where { bot: "a".into(), t: 3, server: "localhost".into(), dim: "minecraft:the_nether".into(), roof: true },
            Up::Route { bot: "a".into(), t: 3, at: vec![[1., 2., 3.], [4., 5., 6.]] },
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
