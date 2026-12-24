//! `strike`: fly at somebody from above with a mace, and get away again. What the game's rules make of it:
//!
//! - A mace adds damage for every block that its owner fell, but not to anybody who glides. So the bot puts a chestplate on in
//!   place of the elytra a tick or two before it hits, falls the last blocks, hits, and puts the elytra on again.
//! - The game counts a fall only while it goes down faster than half a block a tick. So the last part has to be steep.
//! - Somebody who was just hit is safe for half a second, but not from a bigger blow. So it matters when a bot arrives, and
//!   the planner says that with `due`.
//!
//! The bot decides all this by trying some ways to fly in its head, a few times a second, and takes the best.
use crate::{Fix, CRUISE, air::{boost, glide}, geo::*, read::Reader, rules::{self, drop}, soar::{self, Soar}};
use swarm_link::{Act, Vec3};

/// What can be in a hand. `Suit` is the slot with the chestplate, or the elytra while the plate is on.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum Item { Mace, Sword, Bow, Rocket, Suit, Apple, Totem, Shield, Other }

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Me {
    pub at: Vec3, pub vel: Vec3,
    /// By the client's own word. It hears a moment later than the server that a glide is over.
    pub gliding: bool,
    /// Wears the elytra, and not the plate.
    pub winged: bool,
    pub grounded: bool,
    /// Fallen so far, as the game counts it.
    pub fall: f64,
    /// Ticks that the firework may still push, 0 for none, and whether another one can be lit.
    pub burning: i32, pub can_fire: bool,
    pub hold: Item, pub off: Item,
    /// How ready the thing in the main hand is, 0 to 1.
    pub charge: f64,
    pub hp: f64, pub extra: f64,
    pub totems: u32, pub apples: u32, pub arrows: u32, pub rockets: u32,
    /// Eating or drawing a bow, and for how long.
    pub busy: Option<Item>, pub busy_for: i32,
    /// Down to the ground here or a little ahead, and up to a roof.
    pub ground: f64, pub room: f64,
    /// Ticks to the server and back.
    pub ping: i32,
}

/// Another player as this bot sees it. `steady` is its movement over a second or more.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Eye { pub fix: Fix, pub steady: Fix, pub gliding: bool }

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Role {
    /// Go for it. With `due`, don't hit before that tick, and use the time to climb.
    Strike,
    /// Stay at its side and hit it with a sword. Every hit takes half its speed, and that's what the others need.
    Hold,
    /// Get away from everybody, eat, and come back when told to.
    Rest,
}
#[derive(Clone, Debug, PartialEq)]
pub struct Order { pub role: Role, pub told: Fix, pub due: i64, /** The blow that is wanted, before armor. */ pub need: f64, /** May use the bow while it isn't diving. */ pub shoot: bool }

/// What to do on this tick, in this order: take `hold` in hand, hit, then the other mouse button. `stow` swaps what is in hand with the off hand.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Do { pub look: Vec3, pub hold: Option<Item>, pub hit: bool, pub click: bool, /** Go on holding the button down. */ pub keep: bool, pub stow: bool, pub jump: bool }
/// What the planner is told: when this bot will hit, and how hard.
#[derive(Clone, Copy, Debug, PartialEq, Default)]
pub struct Say { pub eta: Option<i64>, pub blow: f64, pub doing: &'static str }

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Set {
    /// Level of Density on the mace.
    pub density: f64,
    /// From here on it works out dives. Further off it only catches up.
    pub near: f64,
    /// How many ticks a dive is thought ahead.
    pub far: usize,
    /// What a tick later costs against a weak blow, and what missing `due` costs for each tick too early and too late.
    pub weak: f64, pub early: f64, pub late: f64,
    /// Never lower than this over the ground without having hit.
    pub floor: f64,
    /// It eats below this much health, and rests until it has this much again.
    pub hurt: f64,
    /// It hits when the target is this close to its eyes. The game allows 3.
    pub reach: f64,
    /// Bow: from how far to how far.
    pub shot: (f64, f64),
    /// Turn off for somebody who comes from above within this many ticks.
    pub wary: f64,
    /// For a place to dive from: the height that is enough, what a tick of climbing wins, what being behind costs in height, and how long the dive takes.
    pub top: f64, pub rise: f64, pub sink: f64, pub dive: f64,
    /// How much better a new way has to be, in ticks.
    pub firm: f64,
    pub soar: Soar,
}
impl Default for Set {
    fn default() -> Self { Set { density: 5., near: 90., far: 130, weak: 60., early: 2., late: 0.5, floor: 7., hurt: 10., reach: 2.85, shot: (7., 55.), wary: 9., top: 28., rise: 4.4, sink: 1.2, dive: 35., firm: 10., soar: Soar::default() } }
}

const EYES: f64 = 0.4; // over the feet of somebody who glides
const STANDING: f64 = 1.62;
const BURNS: i32 = 44;

/// How far eyes at `e` are from the body of a player with its feet at `p`.
pub fn gap(e: Vec3, p: Vec3, tall: f64) -> f64 {
    len([((e[0] - p[0]).abs() - 0.3).max(0.), (p[1] - e[1]).max(e[1] - p[1] - tall).max(0.), ((e[2] - p[2]).abs() - 0.3).max(0.)])
}
fn tip(way: Vec3, deg: f64) -> Vec3 { let l = way[0].hypot(way[2]).max(1e-9); let (s, c) = deg.to_radians().sin_cos(); [way[0] / l * c, s, way[2] / l * c] }

/// One way to fly: climb at this pitch for so many ticks, then down, first shallow until the target is so many blocks lower for each that it is off.
#[derive(Clone, Copy, Debug, PartialEq)]
struct Way { climb: f64, ticks: i32, steep: f64, flat: f64, fire: bool }
#[derive(Clone, Copy, Debug)]
struct Try { cost: f64, eta: i32, blow: f64, way: Way, miss: f64 }

#[derive(Clone, Debug)]
pub struct Strike {
    pub set: Set,
    way: Option<(i64, i64, Try)>,
    /// Ticks since the plate went on, or -1.
    fell: i32,
    tried: i32,
    evade: Option<(i64, Vec3)>,
    aimed: bool,
    jumped: bool,
    /// What the target will do, as far as this bot can tell.
    pub reader: Reader,
    path: Vec<Vec3>, path_t: i64,
}
impl Strike {
    pub fn new(set: Set) -> Self { Strike { set, way: None, fell: -1, tried: 0, evade: None, aimed: false, jumped: false, reader: Reader::new(), path: vec![], path_t: 0 } }

    pub fn tick(&mut self, me: &Me, o: &Order, eye: Option<&Eye>, others: &[Eye], now: i64) -> (Do, Say) {
        let level = [me.vel[0], 0., me.vel[2]];
        let mut d = Do { look: unit(if len(level) > 0.05 { level } else { [1., 0., 0.] }), hold: None, hit: false, click: false, keep: false, stow: false, jump: false };
        let f = eye.map(|e| e.fix).filter(|e| e.t >= o.told.t || now - e.t <= 10).unwrap_or(o.told);
        let f = soar::lost(f, now);
        self.reader.see(f.t, f.at);
        // The guess is good for some ticks.
        if self.path.is_empty() || self.way.is_none_or(|w| now >= w.0) || f.t - self.path_t > 6 || f.t < self.path_t { self.reader.path(&mut self.path); self.path_t = f.t; }
        if !me.gliding || !me.winged { return self.falling(me, o, eye, f, now, d); }
        self.fell = -1;
        self.tried = 0;

        let eyes = add(me.at, [0., EYES, 0.]);
        let to = sub(f.on(now), me.at);
        let far = len(to);
        let mut say = Say { eta: None, blow: 0., doing: "closing in" };
        let weak = me.hp + me.extra < self.set.hurt;
        // Where to fly.
        let mut fire = false;
        let mut diving = false;
        if let Some(way) = self.evades(me, others, now) { (d.look, fire, say.doing) = (way, true, "turning off"); self.way = None; }
        else if o.role == Role::Rest {
            say.doing = "resting";
            let away = if far < 160. { unit([-to[0], 0., -to[2]]) } else { let r = unit([to[0], 0., to[2]]); [-r[2], 0., r[0]] };
            let up = if me.at[1] - f.at[1] < 60. && me.room > 40. { 25. } else { 2. };
            (d.look, fire) = (tip(away, up), far < 200. || len(level) < 0.9);
            self.way = None;
        } else if far > self.set.near || o.role == Role::Hold {
            self.way = None;
            let act = Act::Meet { other: String::new(), at: o.told.at, vel: o.told.vel, from: o.told.t, alone: false };
            let m = soar::Me { at: me.at, vel: me.vel, burning: me.burning > 0, ground: me.ground, room: me.room };
            // Above it, not at it: what comes next is a dive.
            let up = |f: Fix| if o.role == Role::Hold { f } else { Fix { at: add(f.at, [0., (far * 0.25).min(30.).min((me.room + me.at[1] - f.at[1] - 8.).max(0.)), 0.]), ..f } };
            if let Some(s) = soar::steer(&m, &act, Some(up(f)), eye.map(|e| up(soar::lost(e.steady, now))), now, &self.set.soar) { (d.look, fire) = (s.look, !s.coast); }
        } else {
            let t = self.think(me, o, f, now);
            say.eta = (t.miss < 3.).then_some(now + t.eta as i64);
            say.blow = t.blow;
            let begun = self.way.map_or(now, |w| w.1);
            let left = t.way.ticks - (now - begun) as i32;
            let ahead = self.ahead(f, now, me);
            if left > 0 { (d.look, fire, say.doing) = (tip(lead(me.at, &self.path, ahead, CRUISE), t.way.climb.min(if me.room < 12. { 0. } else { 90. })), true, "climbing"); }
            else { (d.look, fire, say.doing) = (down(me.at, me.vel, &self.path, ahead, t.way.steep, t.way.flat), t.way.fire, "diving"); diving = true; }
            // The plate goes on when falling from here on ends in a hit.
            if say.eta.is_some() && now + 1 >= o.due - 3 && self.lets_go(me, o, f, now) {
                d.hold = Some(Item::Suit); d.click = true;
                self.fell = 0;
                return (d, Say { doing: "letting go", ..say });
            }
        }

        if o.role == Role::Hold && far <= self.set.near {
            say.doing = "holding";
            let seen = eye.is_some_and(|e| gap(eyes, e.fix.at, if e.gliding { 0.6 } else { 1.8 }) < self.set.reach && gap(eyes, on(&self.path, self.ahead(f, now, me) * 2.), 0.6) < rules::SERVER_REACH - 0.5);
            if seen && me.hold == Item::Sword && me.charge > 0.93 && me.busy.is_none() { d.look = unit(sub(add(f.at, [0., 0.3, 0.]), eyes)); d.hit = true; return (d, say); }
        }

        // The hands.
        let busy = me.busy.is_some();
        let close = say.eta.is_some_and(|e| e - now < 14);
        if busy && !(diving && close && me.busy == Some(Item::Bow)) {
            d.keep = true;
            if me.busy == Some(Item::Bow) && me.busy_for >= 20 {
                match aim(me, eyes, f, now) {
                    // The server goes by the look of the tick before. So first look there, then let go.
                    Some(l) if self.aimed => { d.look = l; d.keep = false; self.aimed = false; }
                    Some(l) => { d.look = l; self.aimed = true; }
                    None => { if me.busy_for > 60 { d.keep = false; } }
                }
            }
            return (d, say);
        }
        self.aimed = false;
        let must = fire && me.can_fire && me.burning <= 0 && me.rockets > 0;
        if me.off != Item::Totem && me.totems > 0 && me.hold == Item::Totem { d.stow = true; }
        else if me.off != Item::Totem && me.totems > 0 && !close { d.hold = Some(Item::Totem); d.stow = true; }
        else if weak && me.apples > 0 && !close && (o.role == Role::Rest || !must) { d.hold = Some(Item::Apple); d.click = true; d.keep = true; }
        else if must { d.hold = Some(Item::Rocket); d.click = true; }
        else if o.role == Role::Rest && me.apples > 0 && me.extra < 1. && me.hp < 18. { d.hold = Some(Item::Apple); d.click = true; d.keep = true; }
        else if o.shoot && me.arrows > 0 && !diving && far > self.set.shot.0 && far < self.set.shot.1 && (me.burning > 21 || !fire) && say.eta.is_none_or(|e| e - now > 28 && o.role != Role::Hold) { d.hold = Some(Item::Bow); d.click = true; d.keep = true; }
        else { d.hold = Some(if o.role == Role::Hold && far < 30. { Item::Sword } else { Item::Mace }); }
        (d, say)
    }

    /// How many ticks after the last place that was seen the target counts for a hit. A game shows others late, and the server judges
    /// by where they are by then. This is in between.
    fn ahead(&self, f: Fix, now: i64, me: &Me) -> f64 { let old = (now - f.t) as f64; (old * 0.5 + me.ping as f64 * 0.25).min(old + 1.) + (f.t - self.path_t) as f64 }

    /// After the plate went on, until it glides again.
    fn falling(&mut self, me: &Me, o: &Order, eye: Option<&Eye>, f: Fix, now: i64, mut d: Do) -> (Do, Say) {
        let say = |eta, doing| Say { eta, blow: rules::mace(me.fall, self.set.density, me.charge, false), doing };
        let tall = if eye.is_none_or(|e| e.gliding) { 0.6 } else { 1.8 };
        let eyes = add(me.at, [0., if me.gliding { EYES } else { STANDING }, 0.]);
        if me.winged {
            // Falling with the elytra on: press jump, and let go of it in between, or the game doesn't notice.
            self.fell = -1;
            d.jump = !self.jumped;
            self.jumped = d.jump;
            d.look = tip(if len([me.vel[0], 0., me.vel[2]]) > 0.2 { me.vel } else { sub(f.at, me.at) }, 25.);
            if !d.jump && me.rockets > 0 { d.hold = Some(Item::Rocket); }
            return (d, say(None, "opening the elytra"));
        }
        self.jumped = false;
        if self.fell < 0 { self.fell = 20; }
        self.fell += 1;
        d.hold = Some(Item::Mace);
        let seen = f.at;
        let there = add(f.at, mul(f.vel, (now - f.t) as f64 + me.ping as f64 * 0.5));
        let g = gap(eyes, seen, tall);
        if self.fell <= 9 {
            d.look = unit(sub(add(seen, [0., tall / 2., 0.]), eyes));
            if g <= self.set.reach.max(2.5) && gap(eyes, there, tall) < rules::SERVER_REACH - 0.4 && now + 1 >= o.due {
                d.hit = true;
                self.fell = 20;
                return (d, say(Some(now), "hitting"));
            }
            // It may still come.
            let (mut p, mut v, mut e) = (eyes, me.vel, seen);
            for k in 1..=5 { v = drop(v); p = add(p, v); e = add(e, f.vel); if gap(p, e, tall) < self.set.reach + 0.3 { return (d, say(Some(now + k), "falling")); } }
        }
        // Up again.
        self.tried += 1;
        if me.grounded && self.tried < 3 { return (d, say(None, "on the ground")); }
        d.hold = Some(Item::Suit); d.click = true;
        (d, say(None, "getting away"))
    }

    /// Whether to put the plate on now: falling then ends in a hit, and waiting a tick more wouldn't be better.
    fn lets_go(&self, me: &Me, o: &Order, f: Fix, now: i64) -> bool {
        let seen = f.at;
        let off = mul(f.vel, (now - f.t) as f64 + me.ping as f64 * 0.5);
        let falls = |p: Vec3, v: Vec3, e: Vec3, wait: i64| -> Option<(i32, f64)> {
            let (mut p, mut v, mut e, mut fall) = (p, v, e, me.fall);
            let mut best: Option<(i32, f64)> = None;
            for k in 1..=7 {
                // The game goes on gliding until the server has said that it's over.
                if k <= 1 + me.ping { v = glide(v, unit(v)); p = add(p, v); } else { v = drop(v); p = add(p, v); }
                if v[1] < -0.5 { fall -= v[1]; }
                e = add(e, f.vel);
                let eyes = add(p, [0., STANDING, 0.]);
                let g = gap(eyes, e, 0.6);
                if g <= self.set.reach && gap(eyes, add(e, off), 0.6) < rules::SERVER_REACH - 0.5 && now + wait + k as i64 >= o.due && fall > rules::SMASH + 0.5 { best = Some((k, fall)); break; }
            }
            best
        };
        let Some((k, _)) = falls(me.at, me.vel, seen, 0) else { return false };
        if me.ground < 4. + 2.2 * k as f64 && me.fall > 8. { return false; }
        if k <= 2 { return true; }
        // One more tick of gliding.
        let look = down(me.at, me.vel, &self.path, self.ahead(f, now, me), 0.6, -15.);
        let v = glide(me.vel, look);
        falls(add(me.at, v), v, add(seen, f.vel), 1).is_none()
    }

    fn think(&mut self, me: &Me, o: &Order, f: Fix, now: i64) -> Try {
        if let Some((at, _, t)) = self.way { if now < at { return Try { eta: t.eta - (now - (at - self.every(&t))) as i32, ..t }; } }
        let mut best: Option<Try> = None;
        let begun = self.way.map_or(now, |w| w.1);
        // What it is doing already gets a head start, so that it doesn't change its mind for nothing.
        let old = self.way.map(|(_, _, t)| Way { ticks: (t.way.ticks - (now - begun) as i32).max(0), ..t.way });
        if let Some(w) = old { let t = self.imagine(me, o, f, now, w, f64::INFINITY); best = Some(Try { cost: t.cost - self.set.firm, ..t }); }
        for (steep, flat, fire) in [(0.58, -15., false), (1.19, -15., false), (2.14, -35., false), (1.00, -35., false), (0.58, -10., true), (1.43, -10., true)] { let t = self.imagine(me, o, f, now, Way { climb: 0., ticks: 0, steep, flat, fire }, best.map_or(f64::INFINITY, |b| b.cost)); if best.is_none_or(|b| t.cost < b.cost) { best = Some(t); } }
        for climb in [18f64, 40., 65.] { for ticks in [6, 14, 26, 42, 60] {
            if me.room < 12. || climb.to_radians().sin() * 1.6 * ticks as f64 > me.room - 6. { continue; }
            for (steep, flat, fire) in [(1.19, -35., false), (0.84, -10., true)] { let t = self.imagine(me, o, f, now, Way { climb, ticks, steep, flat, fire }, best.map_or(f64::INFINITY, |b| b.cost)); if best.is_none_or(|b| t.cost < b.cost) { best = Some(t); } }
        } }
        let t = best.expect("some were tried");
        self.way = Some((now + self.every(&t), now, t));
        t
    }
    fn every(&self, t: &Try) -> i64 { if t.eta < 10 && t.miss < 3. { 1 } else if t.eta < 25 { 2 } else { 4 } }

    /// Flies one way in the head.
    fn imagine(&self, me: &Me, o: &Order, f: Fix, now: i64, way: Way, best: f64) -> Try {
        let (mut p, mut v, mut fall) = (me.at, me.vel, me.fall);
        let from = self.ahead(f, now, me);
        let mut burn = me.burning;
        let floor = me.at[1] - me.ground + self.set.floor;
        let mut out = Try { cost: 1e6, eta: 200, blow: 0., way, miss: 1e3 };
        // Where it gets to in the next two seconds, whatever it does in between.
        let along = mul(sub(on(&self.path, from + 40.), on(&self.path, from)), 1. / 40.);
        let along = [along[0], 0., along[2]];
        let pace = len(along);
        let along = if pace > 0.3 { mul(along, 1. / pace) } else { [0.; 3] };
        // How many ticks it takes to get a block further ahead of it.
        let gain = 1. / (2.05 - pace).max(0.35);
        let mut place = 1e6f64;
        let mut climb = [1., 0., 0.];
        for k in 0..self.set.far as i32 {
            if k as f64 > best { break; } // it can't get better than that any more
            if k < way.ticks && k % 4 == 0 { climb = tip(lead(p, &self.path, from + k as f64, CRUISE), way.climb); }
            let look = if k < way.ticks { climb } else { down(p, v, &self.path, from + k as f64, way.steep, way.flat) };
            if burn > 0 { burn -= 1; } else if k < way.ticks || way.fire { burn = BURNS; }
            v = glide(v, look);
            if burn > 0 { v = boost(v, look, 1.); }
            p = add(p, v);
            let e = on(&self.path, from + k as f64 + 1.);
            if v[1] > -0.5 { fall = fall.min(1.); } else { fall -= v[1]; }
            if p[1] < floor { break; }
            let d = sub(p, e);
            let g = if d[0].abs() + d[2].abs() + d[1].abs() > 12. { len(d) } else { gap(add(p, [0., STANDING, 0.]), e, 0.6) };
            if g < out.miss { out.miss = g; }
            if g < 2.7 && k >= way.ticks && fall > 2.5 && now + k as i64 + 3 >= o.due {
                out.miss = g; out.eta = k + 1;
                out.blow = rules::mace(fall + 1.5, self.set.density, if me.hold == Item::Mace && me.busy.is_none() { (me.charge + k as f64 / rules::MACE_TICKS).min(1.) } else { 0. }, false);
                break;
            }
            // Not there yet, but how good a place is this to begin a dive from? Best is ahead of it and high over it.
            if k & 3 == 3 && k >= way.ticks {
                let ahead = dot(d, along);
                let side = len(sub([d[0], 0., d[2]], mul(along, ahead)));
                let want = if pace > 0.3 { 0.45 * d[1].clamp(0., 60.) * pace / 1.6 } else { 0. };
                // What it lacks ahead it wins in a glide, which costs height, and what it lacks in height it has to climb.
                let back = (want - ahead).max(0.) + side;
                let c = k as f64 + self.set.dive + back * gain + (ahead - want - 10.).max(0.) * 0.3 + (self.set.top + back * self.set.sink - d[1]).max(0.) * self.set.rise;
                place = place.min(c);
            }
            if d[1] < -6. && k > way.ticks + 10 { break; }
        }
        let t = now + out.eta as i64;
        out.cost = if out.blow > 0. { out.eta as f64 + self.set.weak * (1. - (out.blow / o.need.max(1.)).min(1.)) + if t < o.due { self.set.early * (o.due - t) as f64 } else { self.set.late * (t - o.due.max(now)) as f64 } } else { place };
        out
    }

    /// Somebody is about to come down on this bot. Square to that, and then on.
    fn evades(&mut self, me: &Me, others: &[Eye], now: i64) -> Option<Vec3> {
        if let Some((until, way)) = self.evade { if now < until { return Some(way); } self.evade = None; }
        let (_, w) = others.iter().filter_map(|b| {
            let (d, w) = (sub(b.fix.on(now), me.at), sub(b.fix.vel, me.vel));
            let c = -dot(d, w) / dot(w, w).max(1e-6);
            (d[1] > 3. && b.fix.vel[1] < -0.45 && c > 0. && c < self.set.wary && len(add(d, mul(w, c))) < 5.).then_some((c, unit(w)))
        }).min_by(|a, b| a.0.total_cmp(&b.0))?;
        let s = unit([-w[2], 0., w[0]]);
        let s = if dot(s, me.vel) < 0. { mul(s, -1.) } else { s };
        let way = unit([s[0], 0.15, s[2]]);
        self.evade = Some((now + 9, way));
        Some(way)
    }
}

/// A place on the way that is expected.
fn on(path: &[Vec3], t: f64) -> Vec3 { path[(t.round().max(0.) as usize).min(path.len() - 1)] }

/// Level, towards where the target can be met at this speed.
fn lead(p: Vec3, path: &[Vec3], from: f64, pace: f64) -> Vec3 {
    let mut w = sub(on(path, from), p);
    for _ in 0..3 { w = sub(on(path, from + (w[0].hypot(w[2]) / pace).min(60.)), p); }
    let w = [w[0], 0., w[2]];
    if len(w) < 1. { let v = sub(on(path, from + 10.), on(path, from)); unit([v[0], 0., v[2]]) } else { unit(w) }
}

/// Down at it. While it isn't seen steeply enough yet, a shallow glide that keeps the height for later.
fn down(p: Vec3, v: Vec3, path: &[Vec3], from: f64, steep: f64, flat: f64) -> Vec3 {
    let d = sub(on(path, from), p);
    let speed = len(v).max(1.2) + 0.3;
    let mut to = d;
    for _ in 0..2 { to = sub(on(path, from + (len(to) / speed).min(60.)), p); }
    let level = to[0].hypot(to[2]);
    if d[1] < -4. && -to[1] < level * steep { return tip(if level < 0.5 { v } else { to }, flat); }
    // A glide sinks later than it looks. So look past it by what the movement still lacks.
    let want = unit(to);
    unit(add(want, mul(sub(want, unit(v)), 2.)))
}

/// Where to look for an arrow that meets the target. None when no arrow does.
pub fn aim(me: &Me, eyes: Vec3, f: Fix, now: i64) -> Option<Vec3> {
    let from = sub(eyes, [0., 0.1, 0.]);
    let start = add(f.at, mul(f.vel, (now + 1 - f.t) as f64 + me.ping as f64 * 0.5));
    let start = add(start, [0., 0.3, 0.]);
    let (mut s, mut sink, mut k, mut g) = (0., 0., 1., 0.);
    for t in 1..=22 {
        s += k; // how far one block a tick has got
        sink += g;
        k *= 0.99; g = g * 0.99 - 0.05;
        let want = sub(sub(add(start, mul(f.vel, t as f64)), from), add(mul(me.vel, s), [0., sink, 0.]));
        if len(want) <= 3. * s { return Some(unit(want)); }
    }
    None
}
