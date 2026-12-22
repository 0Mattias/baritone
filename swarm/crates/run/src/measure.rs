//! What a flight showed, and the three things that would explain a failed test: how fast everybody was, how old the bots'
//! picture of the runner was, and how fast they turned.
use crate::Start;
use std::collections::BTreeMap;
use swarm_link::{Saw, State, Vec3};
use swarm_pilot::geo::*;
use swarm_planner::intercept::How;

#[derive(Default)]
pub struct Measure { since: Option<i64>, paths: BTreeMap<String, Vec<State>>, runner: Vec<State>, fresh: Vec<Saw>, saws: Vec<(Saw, i64)>, touches: Vec<(String, i64)> }

#[derive(Clone, Debug)]
pub struct Flight {
    pub number: usize,
    pub how: How,
    pub start: Start,
    pub seconds: f64,
    pub ended: String,
    /// By whom, and after how many seconds.
    pub touched: Option<(String, f64)>,
    pub touches: usize,
    /// The runner's sideways speed before and after the first touch, in blocks a second.
    pub hit: Option<(f64, f64)>,
    /// Usual speed on rockets, in blocks a second.
    pub runner_speed: f64,
    pub bot_speed: BTreeMap<String, f64>,
    /// The most a bot turns in a tick, in degrees, leaving out the wildest twentieth.
    pub turn: f64,
    /// How many ticks old a sighting is when it gets here, and how far off the bots' own idea of that is.
    pub age: Option<f64>,
    pub age_error: Option<f64>,
    pub rockets: BTreeMap<String, u32>,
}

impl Measure {
    pub fn begin(&mut self, now: i64) { *self = Measure { since: Some(now), ..Default::default() }; }
    pub fn bot(&mut self, s: &State) {
        // A bot says what it saw before it says which tick it is, and that only every second tick. So this is right to a tick.
        let seen = std::mem::take(&mut self.fresh);
        for saw in seen { if saw.bot == s.bot { self.saws.push((saw, s.t)); } else { self.fresh.push(saw); } }
        if self.since.is_some() { self.paths.entry(s.bot.clone()).or_default().push(s.clone()); }
    }
    pub fn runner(&mut self, s: &State) { if self.since.is_some() { self.runner.push(s.clone()); } }
    pub fn saw(&mut self, s: &Saw) { if self.since.is_some() { self.fresh.push(s.clone()); } }
    pub fn touch(&mut self, bot: &str, t: i64) { if self.since.is_some() { self.touches.push((bot.into(), t)); } }

    pub fn end(&mut self, number: usize, how: How, start: Start, now: i64, why: &str) -> Flight {
        let m = std::mem::take(self);
        let since = m.since.unwrap_or(now);
        let first = m.touches.first().cloned();
        let hit = first.as_ref().and_then(|(_, t)| {
            let flat = |s: &State| s.v[0].hypot(s.v[2]) * 20.;
            let before = m.runner.iter().rfind(|s| s.t < *t - 2)?;
            let after = m.runner.iter().filter(|s| s.t >= *t - 2 && s.t <= *t + 6).map(flat).reduce(f64::min)?;
            Some((flat(before), after))
        });
        let ages: Vec<(f64, f64)> = m.saws.iter().filter_map(|(s, at)| { let t = when(&m.runner, s.p, s.t)?; Some((*at as f64 - t, s.t as f64 - t)) }).collect();
        let usual = |f: fn(&(f64, f64)) -> f64| (!ages.is_empty()).then(|| share(ages.iter().map(f).collect(), 0.5));
        let turns: Vec<f64> = m.paths.values().flat_map(|p| p.windows(2)).filter_map(|w| { let (a, b) = (w[0].look?, w[1].look?); Some(dot(along(a), along(b)).clamp(-1., 1.).acos().to_degrees() / (w[1].t - w[0].t).max(1) as f64) }).collect();
        Flight {
            number, how, start, seconds: (now - since) as f64 / 20., ended: why.into(),
            touched: first.map(|(b, t)| (b, (t - since) as f64 / 20.)), touches: m.touches.len(), hit,
            runner_speed: speed(&m.runner),
            bot_speed: m.paths.iter().map(|(b, p)| (b.clone(), speed(p))).collect(),
            turn: share(turns, 0.95), age: usual(|a| a.0), age_error: usual(|a| a.1),
            rockets: m.paths.iter().map(|(b, p)| (b.clone(), p.windows(2).map(|w| w[0].rockets.saturating_sub(w[1].rockets)).sum())).collect(),
        }
    }
}

fn along(look: [f32; 2]) -> Vec3 { let (y, p) = ((look[0] as f64).to_radians(), (look[1] as f64).to_radians()); [-y.sin() * p.cos(), -p.sin(), y.cos() * p.cos()] }
fn share(mut v: Vec<f64>, k: f64) -> f64 { v.sort_by(f64::total_cmp); if v.is_empty() { 0. } else { v[((v.len() - 1) as f64 * k) as usize] } }
/// Of the ticks on which it moved, the speed that three quarters of them stay under. Turns are slow and say little.
fn speed(p: &[State]) -> f64 { share(p.windows(2).filter(|w| w[1].t > w[0].t).map(|w| len(sub(w[1].p, w[0].p)) / (w[1].t - w[0].t) as f64 * 20.).collect(), 0.75) }

/// On which tick the runner was at a place, by its own account, within two seconds of when the bot thinks. A runner that turns
/// round passes the same place twice. None when it passed further than half a block away.
fn when(path: &[State], at: Vec3, about: i64) -> Option<f64> {
    path.windows(2).filter(|w| w[1].t > w[0].t && (w[0].t - about).abs() <= 40).map(|w| {
        let d = sub(w[1].p, w[0].p);
        let k = (dot(sub(at, w[0].p), d) / dot(d, d).max(1e-9)).clamp(0., 1.);
        (len(sub(at, add(w[0].p, mul(d, k)))), w[0].t as f64 + k * (w[1].t - w[0].t) as f64)
    }).min_by(|a, b| a.0.total_cmp(&b.0)).filter(|(off, _)| *off < 0.5).map(|(_, t)| t)
}

impl Flight {
    pub fn say(&self) -> String {
        let mut s = match &self.touched {
            Some((b, t)) => format!("Flight {}, {:?}: touched by {b} after {t:.1} s", self.number, self.how),
            None => format!("Flight {}, {:?}: not touched in {:.1} s ({})", self.number, self.how, self.seconds, self.ended),
        };
        if let Some((a, b)) = self.hit { s += &format!(". The hit took it from {a:.1} to {b:.1} blocks a second"); }
        let bots: Vec<String> = self.bot_speed.values().map(|v| format!("{v:.1}")).collect();
        s += &format!("\n  speed: runner {:.1}, bots {}; turns up to {:.0} degrees a tick", self.runner_speed, bots.join(" "), self.turn);
        if let (Some(a), Some(e)) = (self.age, self.age_error) { s += &format!("\n  sightings are {a:.1} ticks old, and the bots' own count is off by {e:+.1}"); }
        s
    }
    pub fn json(&self) -> String {
        let r = |v: f64| (v * 100.).round() / 100.;
        serde_json::json!({
            "flight": self.number, "how": format!("{:?}", self.how), "start": format!("{:?}", self.start), "seconds": r(self.seconds), "ended": self.ended,
            "touched": self.touched.as_ref().map(|(b, t)| serde_json::json!({"by": b, "after": r(*t)})), "touches": self.touches,
            "hit": self.hit.map(|(a, b)| [r(a), r(b)]), "runner_speed": r(self.runner_speed), "bot_speed": self.bot_speed.iter().map(|(b, v)| (b.clone(), r(*v))).collect::<BTreeMap<_, _>>(),
            "turn": r(self.turn), "age": self.age.map(r), "age_error": self.age_error.map(r), "rockets": self.rockets,
        }).to_string()
    }
}
