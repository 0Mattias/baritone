//! Who steers the bots in a fight.
use std::collections::VecDeque;
use swarm_link::{Act, Down, Order, Saw, State, Up, VERSION, Vec3};
use swarm_pilot::{CRUISE, Fix, WATCH, geo::*, meeting, steer};
use swarm_planner::{Note, Planner};

/// One bot, as it knows itself.
#[derive(Clone, Copy)]
pub struct Eyes { pub me: Vec3, pub v: Vec3, pub rockets: u32, pub gone: bool, pub sees: bool, /** The flyer, as this bot's client shows it. */ pub flyer: Option<Fix> }
/// Where it looks on this tick, None for a bot that is landing, and whether it hits what it can reach.
#[derive(Clone, Copy, Debug)]
pub struct Aim { pub look: Option<Vec3>, pub hits: bool }

pub trait Pilots {
    fn before(&mut self, _t: i64, _bots: &[crate::fight::Flyer], _flyer: Vec3, _range: f64) {}
    fn aim(&mut self, t: i64, bots: &[Eyes], flyer: Fix) -> Vec<Aim>;
    fn hit(&mut self, _t: i64, _bot: usize) {}
    /// Over how many ticks a bot judges how the flyer moves. The design had 6.
    fn watches(&self) -> usize { 6 }
    fn notes(&mut self) -> Vec<(i64, Note)> { vec![] }
}

/// The design's rules, with nobody in charge.
#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Alone { /** Turn to where it is seen. */ Tail, /** Cut it off, or turn to where it will be. */ Lead, /** Cut it off, or fly alongside. */ Net }
impl Pilots for Alone {
    fn aim(&mut self, t: i64, bots: &[Eyes], f: Fix) -> Vec<Aim> {
        bots.iter().map(|b| {
            let d = sub(f.at, b.me);
            let look = match self {
                Alone::Tail => unit(d),
                Alone::Net => designed(b.me, f, t, 8.),
                Alone::Lead => designed(b.me, f, t, f64::INFINITY),
            };
            Aim { look: Some(look), hits: true }
        }).collect()
    }
}

/// `cut_off` as the design had it, to compare with its numbers.
fn designed(me: Vec3, f: Fix, now: i64, turn_in: f64) -> Vec3 {
    let near = len(sub(f.at, me));
    let d = if near > 12. { sub(f.on(now), me) } else { sub(f.at, me) };
    match meeting(d, f.vel, CRUISE) {
        Some(t) if t < 400. => unit(add(d, mul(f.vel, t))),
        _ if near > turn_in => unit(add(unit(f.vel), mul(unit(d), 0.15))),
        _ => unit(d),
    }
}

/// How the lines travel, and what a bot does by itself.
#[derive(Clone, Copy, Debug)]
pub struct Wire {
    /// Ticks from bot to planner, and from planner to bot.
    pub up: i64,
    pub down: i64,
    /// The bot steers by its own view of the flyer. Without it, only by the last order.
    pub own_eyes: bool,
    /// A bot knows how old its picture of the flyer is, and says so. Without it, it takes the picture for the present.
    pub honest: bool,
    /// The planner stops for good on this tick.
    pub dies: Option<i64>,
}
pub const LOCAL: Wire = Wire { up: 1, down: 1, own_eyes: true, honest: true, dies: None };

/// The real planner. Everything goes through text lines, as it will over a socket.
pub struct Led { pub planner: Planner, wire: Wire, ups: VecDeque<(i64, String)>, downs: VecDeque<(i64, String)>, have: Vec<Option<Order>>, said: Vec<(i64, Note)>, greeted: bool, pub orders: usize, pub bytes: usize }
pub fn name(i: usize) -> String { format!("bot{}", i + 1) }
pub const RUNNER: &str = "runner";

impl Led {
    pub fn new(planner: Planner, wire: Wire) -> Self { Led { planner, wire, ups: VecDeque::new(), downs: VecDeque::new(), have: vec![], said: vec![], greeted: false, orders: 0, bytes: 0 } }

    fn send(&mut self, t: i64, u: Up) { let l = u.line(); self.bytes += l.len() + 1; self.ups.push_back((t + self.wire.up, l)); }

    fn exchange(&mut self, t: i64) {
        while self.ups.front().is_some_and(|(at, _)| *at <= t) {
            let (_, l) = self.ups.pop_front().expect("checked");
            if self.wire.dies.is_none_or(|d| t < d) { self.planner.hear(Up::read(&l).expect("a line this program wrote"), t).expect("a message in order"); }
        }
        if self.wire.dies.is_none_or(|d| t < d) {
            let (downs, notes) = self.planner.tick(t);
            self.said.extend(notes.into_iter().map(|n| (t, n)));
            for d in downs { let l = d.line(); self.bytes += l.len() + 1; self.downs.push_back((t + self.wire.down, l)); }
        }
        while self.downs.front().is_some_and(|(at, _)| *at <= t) {
            let (_, l) = self.downs.pop_front().expect("checked");
            if let Down::Order(o) = Down::read(&l).expect("a line this program wrote") {
                let i: usize = o.bot[3..].parse::<usize>().expect("a name from here") - 1;
                self.orders += 1;
                if self.have[i].as_ref().is_none_or(|h| o.n > h.n) { self.have[i] = Some(o); }
            }
        }
    }

    fn report(&mut self, t: i64, bots: &[(Eyes, Fix)]) {
        if !self.greeted {
            self.greeted = true;
            self.have = vec![None; bots.len()];
            for i in 0..bots.len() { self.send(t, Up::Hello { v: VERSION, bot: name(i), name: name(i), can: ["fly", "meet", "land"].map(Into::into).into() }); }
        }
        for (i, (b, flyer)) in bots.iter().enumerate().filter(|(_, (b, _))| !b.gone) {
            let order = self.have[i].as_ref().map_or(0, |o| o.n);
            self.send(t, Up::State(State { bot: name(i), t, p: b.me, v: b.v, look: None, hp: 20., gliding: true, rockets: 256u32.saturating_sub(b.rockets), wing: 432, order }));
            if b.sees { self.send(t, Up::Saw(Saw { bot: name(i), t: flyer.t, other: RUNNER.into(), p: flyer.at, gliding: true })); }
        }
    }
}

impl Pilots for Led {
    fn before(&mut self, t: i64, bots: &[crate::fight::Flyer], flyer: Vec3, range: f64) {
        let shown = Fix { at: flyer, vel: [0.; 3], t };
        let eyes: Vec<(Eyes, Fix)> = bots.iter().map(|b| Eyes { me: b.p, v: [0.; 3], rockets: 0, gone: false, sees: len(sub(flyer, b.p)) <= range, flyer: None }).map(|e| (e, shown)).collect();
        self.report(t, &eyes);
        self.exchange(t);
    }
    fn aim(&mut self, t: i64, bots: &[Eyes], flyer: Fix) -> Vec<Aim> {
        let honest = self.wire.honest;
        let flyer = |b: &Eyes| { let f = b.flyer.unwrap_or(flyer); if honest { f } else { Fix { t, ..f } } };
        // A new sighting comes every second tick, and so do the reports.
        if t % 2 == 0 { let seen: Vec<_> = bots.iter().map(|b| (*b, flyer(b))).collect(); self.report(t, &seen); }
        self.exchange(t);
        bots.iter().enumerate().map(|(i, b)| {
            let Some(o) = self.have[i].as_ref().filter(|o| t <= o.until) else { return Aim { look: if self.have[i].is_none() && !b.gone { Some(unit(b.v)) } else { None }, hits: false } };
            let eye = Some(flyer(b)).filter(|_| self.wire.own_eyes && b.sees);
            Aim { look: steer(b.me, &o.act, eye, t), hits: matches!(o.act, Act::Meet { .. }) }
        }).collect()
    }
    fn watches(&self) -> usize { WATCH as usize }
    fn hit(&mut self, t: i64, bot: usize) { self.send(t, Up::Touch { bot: name(bot), t, other: RUNNER.into() }); }
    fn notes(&mut self) -> Vec<(i64, Note)> { std::mem::take(&mut self.said) }
}
