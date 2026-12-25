//! `swarm-link`, version 1: one JSON object on each line. LINK.md describes it for whoever writes the other end.
//!
//! A reader skips kinds, orders and fields that it does not know, so small additions keep the version. A change that an
//! old reader would get wrong raises it.

pub mod feed;
pub mod ground;
pub mod spy;

use ground::{Area, Glance, Goods, Report, Sight, Spot};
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
    /// How its work on foot goes.
    Work(Report),
    /// It opened a chest, and this is what is in it now.
    Chest { bot: String, t: i64, at: Spot, holds: Goods, /** Empty slots. */ room: u32 },
    /// The answer to a `look`, with its number.
    Seen { bot: String, t: i64, id: u64, what: Sight },
    /// A scout: what the chunks that it loads look like from far, and what in them isn't plain nature.
    Spied(spy::Spied),
    /// A scout: things that it passes and that move or hang on a wall.
    Met(spy::Met),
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
    /// A question to a bot that is near enough, whatever it is working on. No order: it keeps what it has.
    Look { bot: String, id: u64, what: Glance },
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
    /// Go that way high over the land and with hardly any fireworks, and tell about it. For a bot with `scout` in `can`.
    Scout {
        #[serde(serialize_with = "milli", deserialize_with = "finite")]
        to: Vec3,
    },
    /// Fly to the chest and take fireworks and an elytra there. For a bot with `refill` in `can`.
    Refill { at: ground::Spot, rockets: u32, wing: u32, #[serde(default, skip_serializing_if = "Option::is_none")] dim: Option<String> },
    /// Stop flying where it is safe.
    Land,
    /// Stop working on foot as soon as it is safe, let go of all keys, and stand there. In the air: come down like `Land`.
    Halt,
    /// Walk to within `near` blocks of `to`.
    Go { to: Spot, near: u32 },
    /// Make `area` as the plan in `file` says, with the plan's lowest corner at `corner`. Every bot has that file itself. `off` are
    /// the parts of others: no digging and no scaffolding there.
    Build { file: String, corner: Spot, area: Area, /** CRC-32 of the planner's own copy of the file, as 8 hex digits. */ #[serde(default, skip_serializing_if = "Option::is_none")] sum: Option<String>, #[serde(default, skip_serializing_if = "Vec::is_empty")] off: Vec<Area> },
    /// Harvest what is ripe and plant what is bare, until nothing is left to do. `area` holds the soil and the crops.
    Farm { area: Area, /** The only thing to plant there. */ #[serde(default, skip_serializing_if = "Option::is_none")] seeds: Option<String> },
    /// Stand at `stand` and fish at `water`.
    Fish { stand: Spot, water: Spot },
    /// Take these out of a chest, or as many as there are.
    Take { chest: Spot, goods: Goods },
    /// Put everything in a chest but these.
    Put { chest: Spot, #[serde(default)] keep: Goods },
    #[serde(other)]
    Unknown,
}

impl Act {
    pub fn name(&self) -> &'static str {
        match self { Act::Fly { .. } => "fly", Act::Meet { .. } => "meet", Act::Glide { .. } => "glide", Act::Travel { .. } => "travel", Act::Land => "land", Act::Scout { .. } => "scout", Act::Refill { .. } => "refill", Act::Unknown => "unknown",
            Act::Halt => "halt", Act::Go { .. } => "go", Act::Build { .. } => "build", Act::Farm { .. } => "farm", Act::Fish { .. } => "fish", Act::Take { .. } => "take", Act::Put { .. } => "put" }
    }
    /// For a bot that walks.
    pub fn on_foot(&self) -> bool { !matches!(self, Act::Fly { .. } | Act::Meet { .. } | Act::Glide { .. } | Act::Travel { .. } | Act::Scout { .. } | Act::Refill { .. } | Act::Land | Act::Unknown) }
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
    use ground::How;

    #[test]
    fn every_message_survives_the_trip() {
        let act = Act::Meet { other: "runner".into(), at: [1.5, 80., -3.25], vel: [1.683, 0., 0.], from: 40, alone: true };
        let downs = [Down::Welcome { v: VERSION, bot: "a".into() }, Down::Order(Order { bot: "a".into(), n: 7, t: 41, until: 81, job: "1".into(), act }), Down::Order(Order { bot: "a".into(), n: 8, t: 42, until: 82, job: "run".into(), act: Act::Glide { way: [0., 0.6, -0.8] } }), Down::Order(Order { bot: "a".into(), n: 9, t: 43, until: 83, job: "2".into(), act: Act::Travel { to: [3000., 200., -5.5], land: true, dim: Some("minecraft:overworld".into()) } })];
        for d in downs { assert_eq!(Down::read(&d.line()).unwrap(), d); }
        let ups = [
            Up::Hello { v: VERSION, bot: "a".into(), name: "Dev".into(), can: vec!["fly".into()] },
            Up::State(State { bot: "a".into(), t: 3, p: [0.5, 80., 0.5], v: [1., 0., 0.], look: Some([-90., 3.5]), hp: 20., gliding: true, rockets: 64, wing: 400, order: 2, trip: Some("way".into()) }),
            Up::Saw(Saw { bot: "a".into(), t: 3, other: "runner".into(), p: [9., 80., 0.], gliding: true }),
            Up::Touch { bot: "a".into(), t: 4, other: "runner".into() },
            Up::Cannot { bot: "a".into(), t: 5, n: 7, why: "no rockets".into() },
            Up::Bye { bot: "a".into(), t: 6, why: "stopping".into() },
            Up::Where { bot: "a".into(), t: 3, server: "localhost".into(), dim: "minecraft:the_nether".into(), roof: true },
            Up::Route { bot: "a".into(), t: 3, at: vec![[1., 2., 3.], [4., 5., 6.]] },
        ];
        for u in ups { assert_eq!(Up::read(&u.line()).unwrap(), u); }
    }

    #[test]
    fn work_on_foot_survives_the_trip() {
        let goods = Goods::from([("oak_planks".into(), 64), ("glass".into(), 3)]);
        let (a, area) = ([-5, 64, 12], [[-5, 64, 12], [4, 70, 20]]);
        let acts = [Act::Halt, Act::Go { to: a, near: 1 }, Act::Build { file: "house.schem".into(), corner: a, area, sum: Some("0a1b2c3d".into()), off: vec![area] }, Act::Build { file: "house.schem".into(), corner: a, area, sum: None, off: vec![] }, Act::Farm { area, seeds: None }, Act::Farm { area, seeds: Some("carrot".into()) }, Act::Fish { stand: a, water: a }, Act::Take { chest: a, goods: goods.clone() }, Act::Put { chest: a, keep: Goods::new() }];
        for act in acts { assert!(act.on_foot()); let d = Down::Order(Order { bot: "a".into(), n: 7, t: 41, until: 81, job: "w3".into(), act }); assert_eq!(Down::read(&d.line()).unwrap(), d); }
        for what in [Glance::Build { file: "house.schem".into(), corner: a, area, sum: None }, Glance::Build { file: "house.schem".into(), corner: a, area, sum: Some("0a1b2c3d".into()) }, Glance::Crops { area }, Glance::Water { area }] { let d = Down::Look { bot: "a".into(), id: 9, what }; assert_eq!(Down::read(&d.line()).unwrap(), d); }
        for how in [How::Going, How::Done, How::Stuck { why: "out".into(), who: None, at: None }, How::Stuck { why: "blocked".into(), who: Some("Bravo".into()), at: Some(a) }] {
            let u = Up::Work(Report { bot: "a".into(), t: 3, n: 7, job: "w3".into(), how, need: goods.clone(), extra: 2, bag: goods.clone(), room: 20, rod: 0 });
            assert_eq!(Up::read(&u.line()).unwrap(), u);
        }
        for what in [Sight::Build { need: goods.clone(), extra: 1 }, Sight::Crops { ripe: 1, growing: 2, bare: 3, most: None }, Sight::Crops { ripe: 1, growing: 2, bare: 3, most: Some("wheat".into()) }, Sight::Water { water: vec![a], stands: vec![] }, Sight::Nothing { why: "has no plan".into() }] { let u = Up::Seen { bot: "a".into(), t: 3, id: 9, what }; assert_eq!(Up::read(&u.line()).unwrap(), u); }
        let u = Up::Chest { bot: "a".into(), t: 3, at: a, holds: goods, room: 20 };
        assert_eq!(Up::read(&u.line()).unwrap(), u);
        // The examples of LINK.md.
        let lines: Vec<&str> = include_str!("../../../LINK.md").lines().filter(|l| l.starts_with('{')).collect();
        // `craft` is a skill. Nobody here gives that order, so it is the one that isn't known.
        let (skills, known): (Vec<&str>, Vec<&str>) = lines.iter().partition(|l| l.contains(r#""do":"craft""#));
        assert!(skills.len() == 1 && matches!(Down::read(skills[0]), Ok(Down::Order(o)) if o.act == Act::Unknown), "{skills:?}");
        assert!(known.len() == 12 && known.iter().all(|l| Up::read(l).is_ok_and(|u| u != Up::Unknown) || matches!(Down::read(l), Ok(Down::Order(o)) if o.act != Act::Unknown)), "{known:?}");
        // As short as LINK.md allows, and with words from later.
        assert!(matches!(Up::read(r#"{"k":"work","bot":"a","t":3,"n":0,"how":{"is":"going"}}"#).unwrap(), Up::Work(r) if r.job.is_empty() && r.bag.is_empty()));
        assert!(matches!(Up::read(r#"{"k":"work","bot":"a","t":3,"n":0,"how":{"is":"dreaming","of":"sheep"}}"#).unwrap(), Up::Work(r) if r.how == How::Unknown));
        assert!(matches!(Down::read(r#"{"k":"look","bot":"a","id":1,"what":{"at":"stars"}}"#).unwrap(), Down::Look { what: Glance::Unknown, .. }));
    }

    #[test]
    fn new_kinds_fields_and_orders_are_skipped_not_refused() {
        assert_eq!(Up::read(r#"{"k":"mood","bot":"a"}"#).unwrap(), Up::Unknown);
        assert_eq!(Down::read(r#"{"k":"party"}"#).unwrap(), Down::Unknown);
        let o = Down::read(r#"{"k":"order","bot":"a","n":1,"t":0,"until":9,"act":{"do":"dance","at":[1,2,3]},"mood":"good"}"#).unwrap();
        assert!(matches!(o, Down::Order(Order { act: Act::Unknown, .. })));
        assert!(matches!(Up::read(r#"{"k":"state","bot":"a","t":0,"p":[0,1,2],"v":[0,0,0],"hp":20}"#).unwrap(), Up::State(_)));
    }

    #[test]
    fn broken_lines_are_errors() {
        for l in ["", "{", "[]", r#"{"k":"state","bot":"a"}"#, r#"{"k":"state","bot":"a","t":0,"p":[1e99,0,0],"v":[0,0,0],"hp":20}"#] { assert!(Up::read(l).is_err(), "{l}"); }
    }
}
