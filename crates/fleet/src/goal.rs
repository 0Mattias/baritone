//! What somebody wants. This is the only thing that ever goes into the controller from outside: a button in the window, a
//! typed line, a script and, one day, an AI all make a [`Goal`] and hand it to [`crate::Fleet::ask`]. None of them can
//! reach a bot in any other way.

use serde::{Deserialize, Serialize};
use std::fmt;
use scouts::area::Way;
use swarm_link::ground::Spot;

/// Bots by name, groups by name, or `all`. Spelling in capitals or not doesn't matter.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(transparent)]
pub struct Who(pub Vec<String>);
impl Who {
    pub fn all() -> Who { Who(vec!["all".into()]) }
    pub fn one(name: &str) -> Who { Who(vec![name.into()]) }
    pub fn is_all(&self) -> bool { self.0.iter().any(|n| n.eq_ignore_ascii_case("all") || n.eq_ignore_ascii_case("everyone")) }
    fn read(s: &str) -> Who { Who(s.split(',').map(str::trim).filter(|n| !n.is_empty()).map(Into::into).collect()) }
}
impl fmt::Display for Who { fn fmt(&self, f: &mut fmt::Formatter) -> fmt::Result { f.write_str(&self.0.join(",")) } }

/// How bots place themselves round somebody they follow.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Shape { /** Behind on both sides, like geese. */ #[default] Wedge, /** Side by side. */ Line, /** One behind the other. */ Trail, /** All round. */ Ring }
impl Shape {
    pub const ALL: [Shape; 4] = [Shape::Wedge, Shape::Line, Shape::Trail, Shape::Ring];
    pub fn name(self) -> &'static str { match self { Shape::Wedge => "wedge", Shape::Line => "line", Shape::Trail => "trail", Shape::Ring => "ring" } }
}

/// The land that scouts are to look at, in blocks: x and z.
#[derive(Clone, Copy, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Look {
    /// Between two corners.
    Box([i32; 2], [i32; 2]),
    /// So far around a place.
    Round([i32; 2], i32),
    /// So far around where they are now.
    Here(i32),
    /// From where they are now in one direction.
    Way { way: Way, far: i32, wide: i32 },
}
/// How far scouts look around when nobody says, and how wide a strip is.
pub const AROUND: i32 = 2000;
pub const WIDE: i32 = 2000;

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(tag = "do", rename_all = "lowercase")]
pub enum Goal {
    /// Fly there and circle until told otherwise. Without a height the controller picks one.
    Goto { who: Who, x: f64, z: f64, #[serde(default, skip_serializing_if = "Option::is_none")] y: Option<f64> },
    /// Stay with somebody: another player or one of the bots.
    Follow { who: Who, whom: String, #[serde(default)] shape: Shape },
    /// Surround another player and close in.
    Intercept { who: Who, whom: String },
    /// Fly over all of that land, keep what they see, and tell where people made something. A number as `who` means any so many. With
    /// `again` they also look at what is known already.
    Scout { who: Who, to: Look, #[serde(default, skip_serializing_if = "std::ops::Not::not")] again: bool },
    /// Circle where they are now.
    Hold { who: Who },
    /// Drop what they're doing and come down where they are.
    Land { who: Who },
    /// Everybody comes down, and nothing starts again until [`Goal::Release`].
    Stop,
    Release,
    /// Gives some bots a name together. With nobody in it, the group is gone.
    Group { name: String, who: Who },
    /// Ends one job by its number. Its bots circle where they are.
    End { job: u32 },
    // On foot. Coordinates are whole blocks.
    /// Build the plan in a file, with its lowest corner here.
    Build { file: String, x: i32, y: i32, z: i32, who: Who },
    /// Keep the field between two corners harvested and planted, until told otherwise. The soil belongs to it.
    Farm { from: Spot, to: Spot, who: Who },
    /// Fish in the water between two corners, for ever or until there are `count`.
    Fish { from: Spot, to: Spot, who: Who, #[serde(default, skip_serializing_if = "Option::is_none")] count: Option<u32> },
    /// Says where supplies are. Bots on foot take from there and put things in.
    Chest { x: i32, y: i32, z: i32 },
}

pub const WORDS: &str = "\
goto WHO X Z [HEIGHT]        fly there and circle
follow WHO NAME [SHAPE]      stay with a player or a bot: wedge, line, trail, ring
intercept WHO NAME           surround another player and close in
scout WHO DIRECTION FAR [WIDE]
                             map a strip and tell where people made something: scout 3 north 5000
scout WHO X Z RADIUS         the same around a place, or X1 Z1 X2 Z2 for two corners, or just a
                             RADIUS around them. A number as WHO means any so many. With again
                             at the end they also look at what is known already
finds [HOW MANY]             what scouts found, best first
hold WHO                     circle here
land WHO                     come down here
stop                         everybody comes down, and nothing starts until you say release
release                      allow jobs again
group NAME WHO               name some bots together; `group NAME none` forgets it
end JOB                      end one job; its bots circle, or stand still if they walk
build FILE X Y Z WHO         build a plan together, its lowest corner at X Y Z
farm X1 Y1 Z1 X2 Y2 Z2 WHO   keep the field between two corners harvested and planted
fish X1 Y1 Z1 X2 Y2 Z2 WHO [COUNT]
                             fish in the water between two corners, for ever or COUNT catches
chest X Y Z                  there are supplies in this chest, for everybody on foot
WHO is all, a name, a group, or several with commas: Alpha,Bravo";

impl Goal {
    /// A goal from words, as in [`WORDS`], or from a line of JSON.
    pub fn read(line: &str) -> Result<Goal, String> {
        let line = line.trim();
        if line.starts_with('{') { return serde_json::from_str(line).map_err(|e| format!("can't read that goal: {e}")); }
        let w: Vec<&str> = line.split_whitespace().collect();
        let Some(first) = w.first() else { return Err("say what to do".into()) };
        let word = |i: usize, what: &str| w.get(i).copied().ok_or_else(|| format!("{first} needs {what}"));
        let number = |i: usize, what: &str| word(i, what)?.parse::<f64>().ok().filter(|v| v.is_finite()).ok_or_else(|| format!("{} is not a number", w[i]));
        let most = |n: usize| if w.len() > n { Err(format!("what is {}?", w[n])) } else { Ok(()) };
        let who = |i| word(i, "a bot, a group or all").map(Who::read);
        let whole = |i: usize, what: &str| word(i, what)?.parse::<i32>().map_err(|_| format!("{} is not a whole number", w[i]));
        let spot = |i: usize, what: &str| Ok::<Spot, String>([whole(i, what)?, whole(i + 1, what)?, whole(i + 2, what)?]);
        Ok(match first.to_lowercase().as_str() {
            "goto" | "go" => { most(5)?; Goal::Goto { who: who(1)?, x: number(2, "X and Z")?, z: number(3, "X and Z")?, y: if w.len() > 4 { Some(number(4, "a height")?) } else { None } } }
            "follow" => {
                most(4)?;
                let shape = match w.get(3) { None => Shape::Wedge, Some(s) => Shape::ALL.into_iter().find(|k| k.name().eq_ignore_ascii_case(s)).ok_or_else(|| format!("there is no shape {s}: wedge, line, trail or ring"))? };
                Goal::Follow { who: who(1)?, whom: word(2, "somebody to follow")?.into(), shape }
            }
            "intercept" | "catch" => { most(3)?; Goal::Intercept { who: who(1)?, whom: word(2, "somebody to intercept")?.into() } }
            "scout" | "map" | "explore" => {
                let again = w.len() > 2 && w[w.len() - 1].eq_ignore_ascii_case("again");
                let n = w.len() - again as usize;
                let who = who(1)?;
                let to = match w.get(2).filter(|_| n > 2) {
                    None => Look::Here(AROUND),
                    Some(d) => if let Some(way) = Way::read(d) {
                        if n > 5 { return Err(format!("what is {}?", w[5])); }
                        Look::Way { way, far: if n > 3 { whole(3, "how far")? } else { return Err("scout needs how far".into()) }, wide: if n > 4 { whole(4, "how wide")? } else { WIDE } }
                    } else { match n {
                        3 => Look::Here(whole(2, "a radius")?),
                        5 => Look::Round([whole(2, "X and Z")?, whole(3, "X and Z")?], whole(4, "a radius")?),
                        6 => Look::Box([whole(2, "two corners")?, whole(3, "two corners")?], [whole(4, "two corners")?, whole(5, "two corners")?]),
                        _ => return Err("scout needs a direction and how far, or X Z RADIUS, or X1 Z1 X2 Z2".into()),
                    } }
                };
                Goal::Scout { who, to, again }
            }
            "hold" | "wait" => { most(2)?; Goal::Hold { who: who(1)? } }
            "land" => { most(2)?; Goal::Land { who: who(1)? } }
            // A stop is never misread. Whatever comes after it that isn't a name of its own means everybody.
            "stop" => match w.get(1) { Some(n) if !Who::read(n).is_all() => { most(2)?; Goal::Land { who: Who::read(n) } } _ => Goal::Stop },
            "release" => { most(1)?; Goal::Release }
            "group" => { most(3)?; let who = who(2)?; Goal::Group { name: w[1].into(), who: if who.0.len() == 1 && who.0[0].eq_ignore_ascii_case("none") { Who(vec![]) } else { who } } }
            "end" => { most(2)?; Goal::End { job: word(1, "a job's number")?.trim_start_matches('#').parse().map_err(|_| format!("{} is not a job's number", w[1]))? } }
            "build" => { most(6)?; let file = word(1, "a file")?.into(); let [x, y, z] = spot(2, "X, Y and Z")?; Goal::Build { file, x, y, z, who: who(5)? } }
            "farm" => { most(8)?; Goal::Farm { from: spot(1, "two corners")?, to: spot(4, "two corners")?, who: who(7)? } }
            "fish" => {
                most(9)?;
                let count = match w.get(8) { None => None, Some(n) => Some(n.parse().ok().filter(|n| *n > 0).ok_or_else(|| format!("{n} is no number of fish"))?) };
                Goal::Fish { from: spot(1, "two corners")?, to: spot(4, "two corners")?, who: who(7)?, count }
            }
            "chest" => { most(4)?; let [x, y, z] = spot(1, "X, Y and Z")?; Goal::Chest { x, y, z } }
            _ => return Err(format!("I don't know \"{first}\". help lists what I know")),
        })
    }
}

impl fmt::Display for Goal {
    fn fmt(&self, f: &mut fmt::Formatter) -> fmt::Result {
        match self {
            Goal::Goto { who, x, z, y } => { write!(f, "goto {who} {} {}", x.round(), z.round())?; if let Some(y) = y { write!(f, " {}", y.round())?; } Ok(()) }
            Goal::Follow { who, whom, shape } => write!(f, "follow {who} {whom} {}", shape.name()),
            Goal::Intercept { who, whom } => write!(f, "intercept {who} {whom}"),
            Goal::Scout { who, to, again } => {
                match to {
                    Look::Box(a, b) => write!(f, "scout {who} {} {} {} {}", a[0], a[1], b[0], b[1]),
                    Look::Round(m, r) => write!(f, "scout {who} {} {} {r}", m[0], m[1]),
                    Look::Here(r) => write!(f, "scout {who} {r}"),
                    Look::Way { way, far, wide } => write!(f, "scout {who} {} {far} {wide}", way.name()),
                }?;
                if *again { f.write_str(" again")?; }
                Ok(())
            }
            Goal::Hold { who } => write!(f, "hold {who}"),
            Goal::Land { who } => write!(f, "land {who}"),
            Goal::Stop => f.write_str("stop"),
            Goal::Release => f.write_str("release"),
            Goal::Group { name, who } if who.0.is_empty() => write!(f, "group {name} none"),
            Goal::Group { name, who } => write!(f, "group {name} {who}"),
            Goal::End { job } => write!(f, "end {job}"),
            Goal::Build { file, x, y, z, who } => write!(f, "build {file} {x} {y} {z} {who}"),
            Goal::Farm { from: [a, b, c], to: [d, e, g], who } => write!(f, "farm {a} {b} {c} {d} {e} {g} {who}"),
            Goal::Fish { from: [a, b, c], to: [d, e, g], who, count } => { write!(f, "fish {a} {b} {c} {d} {e} {g} {who}")?; if let Some(n) = count { write!(f, " {n}")?; } Ok(()) }
            Goal::Chest { x, y, z } => write!(f, "chest {x} {y} {z}"),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn words_and_json_say_the_same() {
        for l in ["goto Alpha,Bravo 100 -200", "goto all 5 6 180", "follow A Runner ring", "intercept all Runner", "scout 3 north 5000 800", "scout all -5 6 700", "scout A,B 0 0 -900 800 again", "scout all 900", "hold B", "land Echo", "stop", "release", "group A Alpha,Bravo", "group A none", "end 4"] {
            let g = Goal::read(l).unwrap();
            assert_eq!(g.to_string(), l);
            assert_eq!(Goal::read(&serde_json::to_string(&g).unwrap()).unwrap(), g);
        }
    }
    #[test]
    fn scouts_go_with_few_words() {
        for (l, g) in [("scout 2 North 5000", Goal::Scout { who: Who::one("2"), to: Look::Way { way: Way::North, far: 5000, wide: WIDE }, again: false }), ("scout all", Goal::Scout { who: Who::all(), to: Look::Here(AROUND), again: false }), ("scout all again", Goal::Scout { who: Who::all(), to: Look::Here(AROUND), again: true })] { assert_eq!(Goal::read(l), Ok(g), "{l}"); }
        for (l, says) in [("scout", "needs a bot"), ("scout all north", "how far"), ("scout all 1 2", "needs a direction"), ("scout all 1 2 3 4 5", "needs a direction"), ("scout all up 5", "needs a direction"), ("scout all 1 b 3", "whole number")] { let e = Goal::read(l).unwrap_err(); assert!(e.contains(says), "{l}: {e}"); }
    }
    const FOOT: [&str; 5] = ["build house.schem -10 64 200 all", "farm 0 63 0 9 64 -9 Alpha,Bravo", "fish 5 62 5 12 62 20 fishers", "fish 5 62 5 12 62 20 all 40", "chest 7 64 -7"];
    /// Without JSON, so that these also run where there is none.
    #[test]
    fn work_on_foot_in_words() {
        for l in FOOT { assert_eq!(Goal::read(l).unwrap().to_string(), l); }
        assert_eq!(Goal::read(FOOT[0]), Ok(Goal::Build { file: "house.schem".into(), x: -10, y: 64, z: 200, who: Who::all() }));
        assert_eq!(Goal::read("FISH 5 62 5 12 62 20 Alpha 3"), Ok(Goal::Fish { from: [5, 62, 5], to: [12, 62, 20], who: Who::one("Alpha"), count: Some(3) }));
        for (l, says) in [("build", "build needs a file"), ("build a.schem 1 2", "build needs X, Y and Z"), ("build a.schem 1 2 3", "build needs a bot, a group or all"), ("build a.schem all", "all is not a whole number"), ("build a.schem 1 2 3 all now", "what is now?"),
            ("farm 1 2 3 all", "all is not a whole number"), ("farm 1 2 3 4", "farm needs two corners"), ("farm 1 2 3 4 5 6", "farm needs a bot"), ("farm 1.5 2 3 4 5 6 all", "1.5 is not a whole number"), ("farm 1 2 3 4 5 99999999999 all", "not a whole number"),
            ("fish 1 2 3 4 5 6 all many", "many is no number of fish"), ("fish 1 2 3 4 5 6 all 0", "0 is no number of fish"), ("fish 1 2 3 4 5 6 all 7 8", "what is 8?"), ("chest 1 2", "chest needs X, Y and Z"), ("chest 1 2 3 4", "what is 4?")] {
            let e = Goal::read(l).unwrap_err();
            assert!(e.contains(says), "{l}: {e}");
        }
    }
    #[test]
    fn work_on_foot_in_json() {
        for l in FOOT { let g = Goal::read(l).unwrap(); assert_eq!(Goal::read(&serde_json::to_string(&g).unwrap()).unwrap(), g); }
        assert_eq!(Goal::read(r#"{"do":"farm","from":[0,63,0],"to":[9,64,-9],"who":["Alpha","Bravo"]}"#), Goal::read(FOOT[1]));
        assert!(Goal::read(r#"{"do":"chest","x":1.5,"y":2,"z":3}"#).unwrap_err().contains("can't read"));
    }
    #[test]
    fn a_stop_is_a_stop_however_it_is_said() {
        for l in ["stop", "STOP", " stop all ", "stop everyone", "Stop all now"] { assert_eq!(Goal::read(l), Ok(Goal::Stop), "{l}"); }
        assert_eq!(Goal::read("stop Echo"), Ok(Goal::Land { who: Who::one("Echo") }));
    }
    #[test]
    fn what_makes_no_sense_is_refused_in_words() {
        for (l, says) in [("", "say what"), ("dance all", "don't know"), ("goto all 5", "needs X and Z"), ("goto all a b", "not a number"), ("goto all NaN 2", "not a number"), ("goto all 1 2 3 4", "what is 4"), ("follow all", "needs somebody"), ("follow all X heart", "no shape"), ("{\"do\":\"x\"}", "can't read"), ("end two", "not a job")] {
            let e = Goal::read(l).unwrap_err();
            assert!(e.contains(says), "{l}: {e}");
        }
    }
}
