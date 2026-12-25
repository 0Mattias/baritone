//! Scouts without a game, far faster than real: they fly at the pace that was measured in the game, turn no faster than there, wear their
//! elytra and are sent the land around them.
#![allow(dead_code)]

use fleet::{Fleet, Goal, Going, YOU};
use std::collections::{BTreeMap, BTreeSet};
use swarm_link::spy::{Chunk, Spied};
use swarm_link::{Act, Down, Saw, State, Up, Vec3};

/// Blocks a tick over a long way, and degrees a tick in a turn. A wave rises and falls between these heights.
const PACE: f64 = 1.6;
const TURN: f64 = 4.;
const HIGH: f64 = 200.;
const GROUND: f64 = 70.;
pub const TOP: &str = "B0oBRAdJAUYHRwdIAUMHRwFCAUMHRwdDAUIHRwdHB0U=";

pub struct Bot { pub name: String, pub p: Vec3, pub yaw: f64, pub gliding: bool, pub rockets: u32, pub used: u32, pub wing: f64, pub tough: f64, pub alive: bool, pub dead: Option<&'static str>, pub order: u64, pub act: Option<(Act, i64)>, pub near: BTreeSet<[i32; 2]>, pub way: f64, pub fetch: i64, pub since: i64, up: i64 }
pub struct Player { pub name: String, pub p: Vec3 }
pub struct Sim { pub fleet: Fleet, pub t: i64, pub bots: Vec<Bot>, pub players: Vec<Player>, pub view: i32, pub sent: BTreeMap<[i32; 2], u32>, pub has: BTreeMap<[i32; 2], Vec<(String, Vec<i32>)>>, pub news: Vec<String>, told: u64, pub nearest: f64 }

impl Sim {
    /// `wing`: the points of their elytra, and `tough`: how many seconds one lasts.
    pub fn new(n: usize, wing: u32, tough: f64, can: &[&str]) -> Sim {
        let mut s = Sim { fleet: Fleet::new(None).with_walkers(Box::new(fleet::crew::Crew::new(std::env::temp_dir()))), t: 100, bots: vec![], players: vec![], view: 11, sent: BTreeMap::new(), has: BTreeMap::new(), news: vec![], told: 0, nearest: f64::MAX };
        for i in 0..n { s.join(&format!("Scout{}", i + 1), [i as f64 * 3., GROUND, 0.], wing, tough, can); }
        s.run(20);
        s
    }
    pub fn join(&mut self, name: &str, p: Vec3, wing: u32, tough: f64, can: &[&str]) {
        self.say(&Up::Hello { v: 1, bot: name.into(), name: name.into(), can: can.iter().map(|c| c.to_string()).collect() });
        self.say(&Up::Where { bot: name.into(), t: self.t, server: "test".into(), dim: "minecraft:overworld".into(), roof: false });
        self.bots.push(Bot { name: name.into(), p, yaw: 0., gliding: false, rockets: 64, used: 0, wing: wing as f64, tough, alive: true, dead: None, order: 0, act: None, near: BTreeSet::new(), way: 0., fetch: 0, since: 0, up: 0 });
    }
    fn say(&mut self, u: &Up) { self.fleet.hear(&serde_json::to_string(u).unwrap()).unwrap(); }
    pub fn ask(&mut self, l: &str) -> Result<String, String> { self.fleet.ask(Goal::read(l)?, YOU) }
    /// Gone from one moment to the next, as when a game crashes. `loud` when the connection says so.
    pub fn kill(&mut self, i: usize, loud: bool) { self.bots[i].alive = false; self.bots[i].dead = Some("killed"); if loud { let (b, t) = (self.bots[i].name.clone(), self.t); self.say(&Up::Bye { bot: b, t, why: "its game is gone".into() }); } }
    pub fn over(&self) -> bool { self.fleet.snapshot().jobs.iter().filter(|j| matches!(j.goal, Goal::Scout { .. })).all(|j| !matches!(j.going, Going::Going | Going::Waiting)) }
    pub fn run(&mut self, ticks: i64) { for _ in 0..ticks { self.tick(); } }
    /// Until the job is over, and says how many ticks that took.
    pub fn until_over(&mut self, most: i64) -> i64 { let from = self.t; while self.t - from < most { self.run(20); if self.over() { break; } } self.t - from }

    fn tick(&mut self) {
        self.t += 1;
        let t = self.t;
        for (to, l) in self.fleet.lines() {
            let Ok(Down::Order(o)) = serde_json::from_str::<Down>(&l) else { continue };
            if let Some(b) = self.bots.iter_mut().find(|b| b.name == to && b.alive) { b.order = o.n; b.act = Some((o.act, o.until)); }
        }
        let mut up = vec![];
        for b in self.bots.iter_mut().filter(|b| b.alive) {
            let (from, lapsed) = (b.p, b.act.as_ref().is_some_and(|a| a.1 < t));
            let (goal, land) = match &b.act { Some((Act::Scout { to }, _)) if !lapsed => (Some(*to), false), Some((Act::Travel { to, land, .. }, _)) if !lapsed => (Some(*to), *land), Some((Act::Refill { at, .. }, _)) if !lapsed => (Some(at.map(|v| v as f64)), true), Some((Act::Fly { at, .. }, _)) if !lapsed => (Some(*at), false), _ => (None, true) };
            let refill = matches!(b.act, Some((Act::Refill { .. }, _)));
            let far = goal.map_or(0., |g| (g[0] - b.p[0]).hypot(g[2] - b.p[2]));
            if !b.gliding {
                if refill && far < 60. { b.fetch += 1; if b.fetch > 200 { b.fetch = 0; b.wing = 432.; b.rockets = 128; } }
                else if goal.is_some() && far > 40. && b.wing > 1. && b.rockets > 1 { b.gliding = true; b.rockets -= 2; b.used += 2; b.up = t; b.yaw = 90.; }
            } else {
                b.wing -= 1. / 20. / b.tough;
                if b.wing <= 0. { b.alive = false; b.dead = Some("fell with a broken elytra"); }
                if let Some(g) = goal { let want = (g[2] - b.p[2]).atan2(g[0] - b.p[0]).to_degrees(); let d = (want - b.yaw + 540.).rem_euclid(360.) - 180.; if far > 30. { b.yaw += d.clamp(-TURN, TURN); } else { b.yaw += TURN; } }
                let down = land && far < 60.;
                let pace = if t - b.up < 60 { 0.6 } else if down { 0.8 } else { PACE };
                b.p[0] += b.yaw.to_radians().cos() * pace;
                b.p[2] += b.yaw.to_radians().sin() * pace;
                b.way += pace;
                if down { b.p[1] -= 0.4; b.yaw += TURN; if b.p[1] <= GROUND { b.p[1] = GROUND; b.gliding = false; } }
                else { b.p[1] = (b.p[1] + 1.).min(HIGH + 70. * ((t as f64) / 60.).sin()); }
                // About two a minute.
                if (t - b.up) % 560 == 559 && b.rockets > 0 { b.rockets -= 1; b.used += 1; }
            }
            let c = [b.p[0], b.p[2]].map(|v| (v / 16.).floor() as i32);
            let r = self.view;
            let now: BTreeSet<[i32; 2]> = (-r..=r).flat_map(|x| (-r..=r).map(move |z| (x, z))).filter(|(x, z)| { let [a, b] = [*x, *z].map(|v: i32| (v.abs() - 1).max(0)); a * a + b * b < r * r }).map(|(x, z)| [c[0] + x, c[1] + z]).collect();
            let new: Vec<[i32; 2]> = now.difference(&b.near).copied().collect();
            if !new.is_empty() {
                for l in new.chunks(60) { up.push(Up::Spied(Spied { bot: b.name.clone(), t, dim: "minecraft:overworld".into(), of: l.iter().map(|c| Chunk { at: *c, top: TOP.into(), age: None, has: self.has.get(c).map(|h| h.iter().cloned().collect()).unwrap_or_default() }).collect() })); }
                for c in new { *self.sent.entry(c).or_default() += 1; }
                b.near = now;
            }
            for p in &self.players { let d = (p.p[0] - b.p[0]).hypot(p.p[2] - b.p[2]); if b.gliding { self.nearest = self.nearest.min(d); } if d < 256. && t % 5 == 0 { up.push(Up::Saw(Saw { bot: b.name.clone(), t, other: p.name.clone(), p: p.p, gliding: false })); } }
            up.push(Up::State(State { bot: b.name.clone(), t, p: b.p, v: [b.p[0] - from[0], b.p[1] - from[1], b.p[2] - from[2]], look: None, hp: 20., gliding: b.gliding, rockets: b.rockets, wing: b.wing.max(0.) as u32, order: b.order, trip: None }));
        }
        for u in &up { self.say(u); }
        let s = self.fleet.snapshot();
        for n in s.news.iter().filter(|n| n.n > self.told) { self.news.push(format!("{:>7.0} s  {}", n.t as f64 / 20., n.text)); }
        self.told = s.news.last().map_or(self.told, |n| n.n);
    }
}
