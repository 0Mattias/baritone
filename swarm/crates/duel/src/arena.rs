//! The fight itself, by the rules that were measured in the game: who is where, what is in whose hands, what a hit takes.
//!
//! Every player has a game of its own. That moves its player at once, and hears from the others late. The server hears of
//! everything late, and decides about hits by what it knows then.
use crate::world::World;
use std::collections::VecDeque;
use swarm_link::Vec3;
use swarm_pilot::{Fix, air::{Rng, boost, glide}, geo::*, rules::{self, FLYING, PLATED}, strike::{Do, Eye, Item, Me, gap}};

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Kit { pub totems: u32, pub apples: u32, pub arrows: u32, pub rockets: u32, pub density: f64, pub wind: u32, /** Flight duration of the fireworks. */ pub flight: u32 }
impl Default for Kit { fn default() -> Self { Kit { totems: 2, apples: 8, arrows: 0, rockets: 192, density: 5., wind: 0, flight: 3 } } }

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum End { Up, /** Killed by somebody. */ Slain, /** By the ground, lava or the void. */ Fell, /** Dug itself in, out of reach. */ Dug }

#[derive(Clone, Debug)]
pub struct Fighter {
    pub p: Vec3, pub v: Vec3, pub look: Vec3,
    /// What its own game thinks, and the server.
    pub gliding: bool, pub glides: bool, pub winged: bool, pub grounded: bool,
    pub fall: f64, pub burn: i32, wait: i32, lit: i32,
    pub hp: f64, pub extra: f64, extra_t: i32, regen: i32, pub resist: i32, food: f64,
    safe: i32, last: f64,
    pub hold: Item, held: i32, pub off: Item, pub busy: Option<Item>, pub busy_for: i32, look_before: Vec3,
    pub kit: Kit, pub wing: f64,
    pub ping: i32, pub end: End, pub why: &'static str,
    /// Its places by the tick, newest last.
    past: VecDeque<Vec3>,
    plated_at: i64, pub dug: i32,
    /// For the count.
    pub pops: u32, pub ate: u32, pub took: f64, pub dealt: f64, pub hits: u32, pub shots: u32, pub last_hurt: i64,
}
impl Fighter {
    pub fn new(p: Vec3, v: Vec3, kit: Kit, ping: i32) -> Fighter {
        Fighter { p, v, look: unit(v), gliding: true, glides: true, winged: true, grounded: false, fall: 0., burn: 0, wait: 0, lit: 0, hp: 20., extra: 0., extra_t: 0, regen: 0, resist: 0, food: 12.,
            safe: 0, last: 0., hold: Item::Mace, held: 60, off: Item::Totem, busy: None, busy_for: 0, look_before: unit(v), kit, wing: 432. * 4., ping, end: End::Up, why: "", past: (0..24).map(|_| p).collect(), plated_at: -100, dug: 0,
            pops: 0, ate: 0, took: 0., dealt: 0., hits: 0, shots: 0, last_hurt: -1000 }
    }
    pub fn up(&self) -> bool { self.end == End::Up }
    pub fn tall(&self) -> f64 { if self.gliding { 0.6 } else { 1.8 } }
    pub fn eyes(&self) -> Vec3 { add(self.p, [0., if self.gliding { 0.4 } else { 1.62 }, 0.]) }
    /// Where the server has it.
    fn served(&self) -> Vec3 { self.past[self.past.len() - 1 - (self.ping / 2) as usize] }
    fn charge(&self) -> f64 { let n = match self.hold { Item::Mace => rules::MACE_TICKS, Item::Sword => rules::SWORD_TICKS, _ => 5. }; ((self.held as f64 + 0.5) / n).min(1.) }
    fn die(&mut self, end: End, why: &'static str) { if self.up() { self.end = end; self.why = why; } }
    pub fn me(&self, w: &World) -> Me {
        let below = w.top(self.p[0], self.p[2]).max(w.top(self.p[0] + self.v[0] * 12., self.p[2] + self.v[2] * 12.));
        Me { at: self.p, vel: self.v, gliding: self.gliding, winged: self.winged, grounded: self.grounded, fall: self.fall, burning: self.burn.max(self.lit), can_fire: self.wait <= 0 && self.lit <= 0, hold: self.hold, off: self.off, charge: self.charge(), hp: self.hp, extra: self.extra,
            totems: self.kit.totems, apples: self.kit.apples, arrows: self.kit.arrows, rockets: self.kit.rockets, busy: self.busy, busy_for: self.busy_for, ground: self.p[1] - below, room: w.under(self.p[0], self.p[2]) - self.p[1], ping: self.ping }
    }
}

#[derive(Clone, Debug)]
enum Mail { Hit { by: usize, on: usize, from: Vec3, raw: f64, smash: bool }, Push { on: usize, v: Vec3 }, Blast { on: usize, v: Vec3 }, Lift { on: usize }, Unwing { on: usize }, Wing { on: usize } }
#[derive(Clone, Debug)]
pub struct Arrow { pub p: Vec3, pub v: Vec3, by: usize, age: i32 }

/// What one player's game knows of another.
#[derive(Clone, Debug, Default)]
struct Sight { seen: VecDeque<(i64, Vec3)>, mail: VecDeque<(i64, i64, Vec3, bool)>, gliding: bool }
impl Sight {
    fn see(&mut self, t: i64, p: Vec3) {
        if let Some((o, q)) = self.seen.back() { if t <= *o || *q == p && t - o < 10 { return; } if t - o > 20 { self.seen.clear(); } }
        self.seen.push_back((t, p));
        if self.seen.len() > 32 { self.seen.pop_front(); }
    }
    fn fix(&self) -> Option<Fix> {
        let (t, p) = *self.seen.back()?;
        let before = self.seen.iter().rev().find(|(o, _)| t - o >= 2).or(self.seen.front()).copied()?;
        let way = sub(p, before.1);
        let (mut path, mut old) = (0., (t, p));
        for s in self.seen.iter().rev() { if t - s.0 > 8 { break; } path += len(sub(old.1, s.1)); old = *s; }
        let n = t - old.0;
        Some(Fix { at: p, vel: if n > 0 && len(way) > 1e-6 { mul(way, path / n as f64 / len(way)) } else { [0.; 3] }, t })
    }
    fn steady(&self) -> Option<Fix> {
        let (t, p) = *self.seen.back()?;
        let (o, q) = *self.seen.iter().find(|(o, _)| t - o <= 30)?;
        Some(Fix { at: p, vel: if t > o { mul(sub(p, q), 1. / (t - o) as f64) } else { [0.; 3] }, t })
    }
}

#[derive(Clone, Copy, Debug)]
pub struct Blow { pub t: i64, pub by: usize, pub on: usize, pub took: f64, pub pop: bool, pub kill: bool, pub fall: f64, pub what: &'static str }

pub struct Arena<'a> {
    pub w: &'a World, pub f: Vec<Fighter>, /** Whoever has the same number is on the same side. */ pub side: Vec<u8>,
    pub arrows: Vec<Arrow>, mail: Vec<(i64, Mail)>, sights: Vec<Vec<Sight>>, pub g: Rng, pub now: i64, pub range: f64, pub shake: f64, pub blows: Vec<Blow>,
}

const EAT: i32 = 32;

impl<'a> Arena<'a> {
    pub fn new(w: &'a World, f: Vec<Fighter>, side: Vec<u8>, range: f64, shake: f64, seed: u64) -> Self {
        let n = f.len();
        let mut a = Arena { w, f, side, arrows: vec![], mail: vec![], sights: vec![vec![Sight::default(); n]; n], g: Rng::new(seed ^ 0xD0E1), now: 0, range, shake, blows: vec![] };
        for i in 0..n { let v = a.f[i].v; let p = a.f[i].p; a.f[i].past = (0..24).map(|k| sub(p, mul(v, (23 - k) as f64))).collect(); for j in 0..n { for k in (0..12i64).rev() { let q = sub(a.f[j].p, mul(a.f[j].v, k as f64)); if len(sub(q, p)) < range { a.sights[i][j].see(-k - 1, q); a.sights[i][j].gliding = true; } } } }
        a
    }
    pub fn eye(&self, by: usize, of: usize) -> Option<Eye> {
        let s = &self.sights[by][of];
        let fix = s.fix().filter(|f| self.now - f.t < 40)?;
        Some(Eye { fix, steady: s.steady().unwrap_or(fix), gliding: s.gliding })
    }
    /// The newest place of `of` that this game has, if it's fresh.
    pub fn saw(&self, by: usize, of: usize) -> Option<(i64, Vec3, bool)> { self.sights[by][of].seen.back().filter(|(t, _)| self.now - t < 8).map(|(t, p)| (*t, *p, self.sights[by][of].gliding)) }

    /// The way round walls and off the ground that Baritone's flying has.
    pub fn steer_clear(&self, i: usize, want: Vec3, boosted: bool) -> Vec3 {
        let f = &self.f[i];
        if self.w.open() && f.p[1] + f.v[1].min(0.) * 12. > self.w.high + 30. { return want; }
        crate::body::avoid(self.w, f.p, f.v, unit(want), boosted, 0.3)
    }

    /// One tick: everybody does what it wants, then the server.
    pub fn tick(&mut self, all: &[Do]) {
        let n = self.f.len();
        self.now += 1;
        let now = self.now;
        for i in 0..n { if self.f[i].up() { self.act(i, &all[i]); } }
        for i in 0..n { if self.f[i].up() { self.fly(i, all[i].jump); } let p = self.f[i].p; self.f[i].past.push_back(p); self.f[i].past.pop_front(); }
        // What has arrived at the server.
        let mut due: Vec<Mail> = vec![];
        self.mail.retain(|(t, m)| if *t <= now { due.push(m.clone()); false } else { true });
        due.sort_by_key(|m| !matches!(m, Mail::Unwing { .. })); // one that came with the last tick's packets counts before a hit
        for m in due { match m {
            Mail::Unwing { on } => self.f[on].glides = false,
            Mail::Wing { on } => self.f[on].glides = true,
            Mail::Push { on, v } => self.f[on].v = add(mul([self.f[on].v[0], 0., self.f[on].v[2]], 0.5), [v[0], self.f[on].v[1], v[2]]),
            Mail::Blast { on, v } => self.f[on].v = add(self.f[on].v, v),
            Mail::Lift { on } => self.f[on].v[1] = [0.01, 1.21, 1.76, 2.21][self.f[on].kit.wind.min(3) as usize],
            Mail::Hit { by, on, from, raw, smash } => if self.f[on].up() {
                let there = self.f[on].served();
                if gap(from, there, self.f[on].tall()) <= rules::SERVER_REACH { self.hurt(by, on, raw, if smash { "mace" } else { "hand" }, sub(there, from));
                    // Wind Burst throws the target the other way.
                    if smash && self.f[by].kit.wind > 0 { let late = (self.f[on].ping / 2) as i64 + 1; self.mail.push((now + late, Mail::Blast { on, v: mul(unit(sub(there, sub(from, [0., 1.2, 0.]))), 1.1) })); } }
            },
        } }
        self.arrows();
        for i in 0..n { if self.f[i].up() { self.live(i); } }
        // Who sees whom.
        for i in 0..n { for j in 0..n { if i != j && self.f[i].up() {
            if self.f[j].up() && len(sub(self.f[j].p, self.f[i].p)) < self.range && self.g.unit() < 0.75 {
                // The place that the server has now left the other's game a while ago.
                let late = (self.f[i].ping / 2) as i64 + if self.g.unit() < self.shake { 1 + self.g.below(2) as i64 } else { 0 };
                let (p, t, g) = (self.f[j].served(), now - (self.f[j].ping / 2) as i64, self.f[j].gliding);
                self.sights[i][j].mail.push_back((now + late, t, p, g));
            }
            while self.sights[i][j].mail.front().is_some_and(|m| m.0 <= now) { let (_, t, p, g) = self.sights[i][j].mail.pop_front().expect("checked"); self.sights[i][j].see(t, p); self.sights[i][j].gliding = g; }
        } } }
    }

    fn act(&mut self, i: usize, d: &Do) {
        let now = self.now;
        let up = (self.f[i].ping / 2) as i64;
        let f = &mut self.f[i];
        f.look_before = f.look;
        f.look = unit(d.look);
        f.wait -= 1;
        f.held += 1;
        // Letting go of the button.
        if let Some(b) = f.busy {
            if !d.keep {
                if b == Item::Bow && f.busy_for >= 20 && f.kit.arrows > 0 {
                    f.kit.arrows -= 1; f.shots += 1;
                    let l = f.look_before;
                    let spread = |g: &mut Rng| (g.unit() - g.unit()) * 0.0172275;
                    let l = unit(add(l, [spread(&mut self.g), spread(&mut self.g), spread(&mut self.g)]));
                    let v = add(mul(l, 3.), f.v);
                    let p = add(f.eyes(), [0., -0.1, 0.]);
                    self.arrows.push(Arrow { p, v, by: i, age: -(up as i32) });
                }
                f.busy = None;
            } else {
                f.busy_for += 1;
                if b == Item::Apple && f.busy_for >= EAT {
                    f.kit.apples -= 1; f.ate += 1; f.busy = None;
                    f.extra = f.extra.max(16.); f.extra_t = 2400; f.regen = f.regen.max(400); f.resist = 6000; f.food = (f.food + 9.6).min(20.);
                }
                if f.busy.is_some() { return; }
            }
        }
        // Fireworks in the off hand leave the other one alone.
        let offhand = d.hold == Some(Item::Rocket) && f.off == Item::Rocket;
        if let Some(h) = d.hold && h != f.hold && !offhand { let was = f.hold; f.hold = h; if was != h { f.held = 0; } }
        if d.stow { if f.hold == Item::Totem && f.kit.totems > 0 { f.off = Item::Totem; f.hold = Item::Other; f.held = 0; } }
        if d.hit {
            let from = f.eyes();
            let (charge, raw_fall) = (f.charge(), f.fall);
            f.held = 0;
            // Its own server view decides between a smash and a tap. Two packets that come together leave no tick between plate and hit.
            let bunched = self.g.unit() < self.shake * 0.3;
            let smash = f.plated_at > -100 && !f.winged && now > f.plated_at && !bunched && f.fall > rules::SMASH && f.hold == Item::Mace;
            let raw = match f.hold { Item::Mace => rules::mace(raw_fall, f.kit.density, charge, !smash), Item::Sword => rules::sword(raw_fall, charge), _ => 1. };
            // The one it looks at.
            let look = f.look;
            let on = (0..self.f.len()).filter(|j| self.side[*j] != self.side[i] && self.f[*j].up()).filter_map(|j| { let s = self.sights[i][j].seen.back()?; let g = gap(from, s.1, self.f[j].tall()); let to = unit(sub(add(s.1, [0., 0.3, 0.]), from)); (g <= rules::REACH && (g < 0.7 || dot(to, look) > 0.85)).then_some((g, j)) }).min_by(|a, b| a.0.total_cmp(&b.0));
            if let Some((_, on)) = on {
                self.mail.push((now + up, Mail::Hit { by: i, on, from, raw, smash }));
                if smash && gap(from, self.f[on].served(), 0.6) <= rules::SERVER_REACH + 1. { self.f[i].fall = 0.; let ping = self.f[i].ping as i64; self.mail.push((now + ping, Mail::Lift { on: i })); }
            }
            return;
        }
        if d.click {
            match if offhand { Item::Rocket } else { f.hold } {
                Item::Rocket if f.gliding && f.kit.rockets > 0 && f.wait <= 0 => { f.kit.rockets -= 1; f.wait = 4; f.lit = 1 + f.ping; }
                Item::Suit => {
                    f.winged = !f.winged;
                    if f.winged { f.plated_at = -100; } else { f.plated_at = now; self.mail.push((now + up + 1, Mail::Unwing { on: i })); }
                }
                Item::Apple if f.kit.apples > 0 && d.keep => { f.busy = Some(Item::Apple); f.busy_for = 0; }
                Item::Bow if f.kit.arrows > 0 && d.keep => { f.busy = Some(Item::Bow); f.busy_for = 0; }
                _ => {}
            }
        }
    }

    fn fly(&mut self, i: usize, jump: bool) {
        let ping = self.f[i].ping;
        let (w, now) = (self.w, self.now);
        let f = &mut self.f[i];
        // Its own game hears that the glide is over once the server has said so.
        if f.gliding && !f.winged && now > f.plated_at + 1 + ping as i64 { f.gliding = false; f.burn = 0; }
        if f.gliding && f.winged && !f.glides && f.plated_at == -100 && self.mail.iter().all(|m| !matches!(m.1, Mail::Unwing { on } if on == i)) { f.gliding = false; f.burn = 0; }
        if jump && !f.gliding && f.winged && !f.grounded { f.gliding = true; self.mail.push((now + (ping / 2) as i64, Mail::Wing { on: i })); }
        let f = &mut self.f[i];
        if f.lit > 0 { f.lit -= 1; if f.lit == 0 && f.gliding { f.burn = 10 * (1 + f.kit.flight as i32) + self.g.below(6) as i32 + self.g.below(7) as i32; } }
        if f.grounded && !f.gliding {
            // On the ground it digs, and hardly moves.
            let l = unit([f.look[0], 0., f.look[2]]);
            f.v = mul(l, 0.05);
            f.p = add(f.p, f.v); f.p[1] = w.top(f.p[0], f.p[2]).max(f.p[1] - 1.); f.fall = 0.;
            if jump && f.winged { f.v[1] = 0.42; f.p[1] += 0.42; f.grounded = false; }
            return;
        }
        f.v = if f.gliding { glide(f.v, f.look) } else { rules::drop(f.v) };
        if f.burn > 0 { f.burn -= 1; if f.gliding { f.v = boost(f.v, f.look, 1.); } }
        let before = f.v;
        let (p, left) = w.slide(f.p, before);
        let down = left[1] == 0. && before[1] < 0.;
        if down { let hurt = (f.fall - 3.).ceil(); f.fall = 0.; if hurt > 0. { let soft = hurt * (1. - 0.04 * (12f64 + 12.).min(20.)); f.hp -= soft; f.took += soft; if f.hp <= 0. { f.die(End::Fell, "fell"); } } }
        else if before[1] > -0.5 && f.gliding { f.fall = f.fall.min(1.); } else if before[1] < 0. { f.fall -= before[1]; }
        let lost = before[0].hypot(before[2]) - left[0].hypot(left[2]);
        if lost > 1e-9 && f.gliding { f.hp -= (lost * 10. - 3.).max(0.); if f.hp <= 0. { f.die(End::Fell, "hit a wall"); } }
        (f.p, f.v) = (p, left);
        if w.hot(f.p) { f.die(End::Fell, "lava or the void"); }
        if down { f.grounded = true; f.gliding = false; f.glides = false; f.burn = 0; } else { f.grounded = false; }
    }

    fn arrows(&mut self) {
        let mut hits = vec![];
        let (f, side, w) = (&self.f, &self.side, self.w);
        self.arrows.retain_mut(|a| {
            a.age += 1;
            if a.age <= 0 { return true; }
            // Everybody's box, a little larger, along the way of this tick.
            let hit = (0..f.len()).filter(|j| side[*j] != side[a.by] && f[*j].up()).find(|j| {
                let c = add(f[*j].served(), [0., f[*j].tall() / 2., 0.]);
                let half = [0.6, f[*j].tall() / 2. + 0.3, 0.6];
                let (mut lo, mut hi) = (0f64, 1f64);
                for k in 0..3 { let d = c[k] - a.p[k]; if a.v[k].abs() < 1e-9 { if d.abs() > half[k] { return false; } continue; } let (x, y) = ((d - half[k]) / a.v[k], (d + half[k]) / a.v[k]); lo = lo.max(x.min(y)); hi = hi.min(x.max(y)); }
                lo <= hi
            });
            if let Some(j) = hit { hits.push((a.by, j, len(a.v), a.v)); return false; }
            a.p = add(a.p, a.v); a.v = rules::fly(a.v);
            a.age < 60 && a.p[1] > w.top(a.p[0], a.p[2])
        });
        for (by, on, speed, v) in hits { let luck = self.g.unit(); self.hurt(by, on, rules::arrow(speed, luck), "arrow", v); }
    }

    fn hurt(&mut self, by: usize, on: usize, raw: f64, what: &'static str, way: Vec3) {
        let now = self.now;
        let fall = if what == "mace" { raw } else { 0. };
        let f = &mut self.f[on];
        let fresh = f.safe <= 10;
        let part = if fresh { raw } else { raw - f.last };
        if part <= 0. { return; }
        f.last = raw;
        if fresh { f.safe = 20; }
        f.last_hurt = now;
        let armor = if f.winged { FLYING } else { PLATED };
        let took = rules::through(part, armor, f.resist > 0);
        let soak = took.min(f.extra);
        f.extra -= soak; f.hp -= took - soak; f.took += took;
        let (mut pop, mut kill) = (false, false);
        if f.hp <= 0. {
            if f.off == Item::Totem || f.hold == Item::Totem {
                if f.off == Item::Totem { f.off = Item::Other; } else { f.hold = Item::Other; }
                f.kit.totems = f.kit.totems.saturating_sub(1);
                f.hp = 1.; f.extra = 8.; f.extra_t = 100; f.regen = 900; f.resist = 0; f.pops += 1; pop = true;
            } else { f.hp = 0.; f.die(End::Slain, what); kill = true; }
        }
        // It's pushed away from the hit, and keeps half its speed.
        if fresh && !kill { let k = 0.4 * (1. - armor.steady); let u = unit([way[0], 0., way[2]]); let late = (f.ping / 2) as i64 + 1; self.mail.push((now + late, Mail::Push { on, v: mul(u, k) })); }
        let a = &mut self.f[by];
        a.dealt += took; a.hits += 1;
        self.blows.push(Blow { t: now, by, on, took, pop, kill, fall, what });
    }

    fn live(&mut self, i: usize) {
        let now = self.now;
        let f = &mut self.f[i];
        if f.safe > 0 { f.safe -= 1; }
        if f.extra_t > 0 { f.extra_t -= 1; if f.extra_t == 0 { f.extra = 0.; } }
        if f.resist > 0 { f.resist -= 1; }
        if f.regen > 0 { f.regen -= 1; if f.regen % 25 == 0 { f.hp = (f.hp + 1.).min(20.); } }
        // Fed well it heals a point every ten ticks for as long as that lasts, and then one in four seconds.
        if f.food > 0. && now % 10 == 0 && f.hp < 20. { let k = f.food.min(6.) / 6.; f.hp = (f.hp + k).min(20.); f.food -= 1.5 * k; }
        else if now % 80 == 0 { f.hp = (f.hp + 1.).min(20.); }
        if f.glides && now % 20 == 0 { f.wing -= 1.; }
        // A good pickaxe is through two blocks of anything soft in well under a second.
        if f.grounded && !f.gliding { f.dug += 1; if f.dug > 16 { f.die(End::Dug, "dug in"); } } else { f.dug = 0; }
    }
}
