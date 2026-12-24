//! Opponents. They flee the way `swarm-train`'s runners do, and on top of that they fight: totems, golden apples, maces, bows.
use crate::{arena::Arena, body::Body, mind::{Kind, Mind}};
use swarm_link::Vec3;
use swarm_pilot::{Fix, air::Rng, geo::*, rules, runner::Eyes, strike::{Do, Eye, Item, Order, Role, Set, Strike, aim, gap}};

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Style {
    /// Flees one way or another, heals, and swings at whoever is in reach.
    Flee(Kind),
    /// Turns on whoever is on his own, with the same dives as the bots, and climbs away in between.
    Ace,
    /// Straight down to the ground, and digs in there.
    Ground,
    /// Shoots at whoever follows, over his shoulder.
    Archer,
    /// When somebody is about to hit, it takes the elytra off, drops like a stone and opens it again below.
    Drop,
    /// Stays above everybody, always, and comes down on whoever climbs.
    Lid,
}
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Skill {
    pub style: Style,
    /// Ticks until it reacts to what it sees, and until a new totem is in its hand.
    pub react: i64, pub reload: i64,
    /// Eats when health and what an apple adds are below this.
    pub eat: f64,
    /// How far it notices anybody.
    pub sight: f64,
    pub eyes: Eyes,
}

pub struct Foe { pub s: Skill, mind: Mind, strike: Strike, g: Rng, popped: Option<i64>, seen_pops: u32, prey: Option<usize>, until: i64, aimed: bool, late: Vec<Vec<Option<Eye>>>, drop: i32, swings: i64 }
impl Foe {
    pub fn new(s: Skill, seed: u64) -> Foe {
        let kind = match s.style { Style::Flee(k) => k, Style::Ace => Kind::Swoop, Style::Archer => Kind::Line, Style::Drop => Kind::Swoop, Style::Lid => Kind::High, Style::Ground => Kind::Hug };
        Foe { s, mind: Mind::new(kind, s.eyes, s.sight, 0., seed), strike: Strike::new(Set { hurt: 0., ..Set::default() }), g: Rng::new(seed ^ 0xF0E), popped: None, seen_pops: 0, prey: None, until: 0, aimed: false, late: vec![], drop: 0, swings: 0 }
    }

    pub fn play(&mut self, a: &Arena, me: usize, ways: &[Vec3]) -> Do {
        let (now, w) = (a.now, a.w);
        let f = &a.f[me];
        // What it sees, as late as it reacts.
        let fresh: Vec<Option<Eye>> = (0..a.f.len()).map(|j| if a.side[j] == a.side[me] { None } else { a.eye(me, j).filter(|e| len(sub(e.fix.at, f.p)) < self.s.sight) }).collect();
        self.late.push(fresh.clone());
        if self.late.len() > self.s.react as usize + 1 { self.late.remove(0); }
        let seen = &self.late[0];
        let far = Fix { at: [1e7, 100., 1e7], vel: [0.; 3], t: now };
        let bots: Vec<Fix> = seen.iter().map(|e| e.map_or(far, |e| e.fix)).collect();
        let near: Vec<(usize, Eye, f64)> = seen.iter().enumerate().filter_map(|(j, e)| e.map(|e| (j, e, len(sub(e.fix.on(now), f.p))))).collect();
        let closest = near.iter().map(|n| n.2).fold(1e9, f64::min);

        let mut d = Do { look: f.look, hold: None, hit: false, click: false, keep: false, stow: false, jump: false };
        if f.pops > self.seen_pops { self.seen_pops = f.pops; self.popped = Some(now); }
        let mut m = f.me(w);

        // On the ground.
        if f.grounded && !f.gliding {
            if self.s.style == Style::Ground || closest < 60. && f.hp + f.extra < 14. { return d; } // the arena counts how long it digs
            d.jump = true; d.look = unit([f.look[0], 0.6, f.look[2]]);
            if !f.winged { d.hold = Some(Item::Suit); d.click = true; d.jump = false; }
            return d;
        }

        // Going for somebody, with the bots' own dives.
        let fights = matches!(self.s.style, Style::Ace | Style::Lid);
        if fights || self.prey.is_some() {
            if self.prey.is_none_or(|p| !a.f[p].up() || now > self.until) {
                self.prey = None;
                // Whoever has the fewest friends near, and is near.
                let alone = |j: usize, p: Vec3| near.iter().filter(|n| n.0 != j).map(|n| len(sub(n.1.fix.at, p))).fold(120., f64::min);
                let pick = near.iter().filter(|n| n.2 < 90.).max_by(|x, y| (alone(x.0, x.1.fix.at) - x.2).total_cmp(&(alone(y.0, y.1.fix.at) - y.2)));
                if let Some(p) = pick.filter(|_| now > self.until && f.hp + f.extra > 12. && f.off == Item::Totem) { self.prey = Some(p.0); self.until = now + 110; }
                else if now > self.until { self.until = now + 20; }
            }
            let busy = !f.winged || !f.gliding;
            if let Some(p) = self.prey.filter(|_| busy || f.off == Item::Totem && f.hp + f.extra > 9.) && let Some(e) = seen[p] {
                m.arrows = 0;
                let others: Vec<Eye> = near.iter().filter(|n| n.0 != p).map(|n| n.1).collect();
                let (x, say) = self.strike.tick(&m, &Order { role: Role::Strike, told: e.fix, due: 0, need: 40., shoot: false }, fresh[p].as_ref(), &others, now);
                if say.doing == "getting away" || say.doing == "opening the elytra" { self.until = self.until.min(now + 8); }
                let mut x = x;
                x.look = a.steer_clear(me, x.look, x.hold == Some(Item::Rocket) || f.burn > 0);
                return x;
            }
        }
        if !f.winged || !f.gliding {
            // Out of a drop.
            self.drop -= 1;
            let (x, _) = self.strike.tick(&m, &Order { role: Role::Rest, told: Fix { at: add(f.p, [0., -90., 0.]), vel: [0.; 3], t: now }, due: 0, need: 1., shoot: false }, None, &[], now);
            if self.drop > 0 { return Do { look: f.look, hold: None, hit: false, click: false, keep: false, stow: false, jump: false }; }
            return x;
        }

        // Fleeing.
        let mut b = Body::new(f.p, f.v, &mut self.g);
        (b.look, b.burn, b.fallen) = (f.look, f.burn, f.fall);
        let mv = self.mind.fly(now, &b, &bots, ways, w);
        d.look = mv.look;
        let mut fire = mv.fire;
        if self.s.style == Style::Ground && closest < 160. { d.look = unit([f.v[0] * 0.4, -0.9, f.v[2] * 0.4]); fire = false; if f.p[1] - w.top(f.p[0], f.p[2]) < 18. { d.look = unit([f.v[0], 0.12, f.v[2]]); } if f.p[1] - w.top(f.p[0], f.p[2]) < 6. { d.look = unit([f.v[0], -0.2, f.v[2]]); } }
        d.look = a.steer_clear(me, d.look, fire || f.burn > 0);

        // Down like a stone, away from somebody who comes from above.
        if self.s.style == Style::Drop && now > self.until {
            let hit = near.iter().any(|(_, e, _)| { let (x, v) = (sub(e.fix.on(now), f.p), sub(e.fix.vel, f.v)); let c = -dot(x, v) / dot(v, v).max(1e-6); c > 0. && c < 6. && len(add(x, mul(v, c))) < 4. });
            if hit && f.p[1] - w.top(f.p[0], f.p[2]) > 60. { self.until = now + 60; self.drop = 14; d.hold = Some(Item::Suit); d.click = true; return d; }
        }

        // The hands: a hit at whoever is there, then a totem, then health, then speed.
        let reach = fresh.iter().enumerate().filter_map(|(j, e)| e.map(|e| (j, e))).filter(|(_, e)| gap(f.eyes(), e.fix.at, 0.6) < 2.9).min_by(|x, y| len(sub(x.1.fix.at, f.p)).total_cmp(&len(sub(y.1.fix.at, f.p))));
        if let Some((_, e)) = reach && f.busy.is_none() && now >= self.swings && f.hold == Item::Sword { self.swings = now + 13; d.look = unit(sub(add(e.fix.at, [0., 0.3, 0.]), f.eyes())); d.hit = true; return d; }
        if f.off != Item::Totem && f.kit.totems > 0 && self.popped.is_none_or(|t| now - t >= self.s.reload) { d.hold = Some(Item::Totem); d.stow = true; return d; }
        if let Some(b) = f.busy {
            d.keep = true;
            if b == Item::Bow && f.busy_for >= 20 {
                let e = near.iter().min_by(|x, y| x.2.total_cmp(&y.2)).map(|n| n.1.fix);
                match e.and_then(|e| aim(&m, f.eyes(), e, now)) { Some(l) if self.aimed => { d.look = l; d.keep = false; self.aimed = false; } Some(l) => { d.look = l; self.aimed = true; } None => d.keep = f.busy_for < 50 }
            }
            return d;
        }
        if f.hp + f.extra < self.s.eat && f.kit.apples > 0 && (closest > 15. || f.hp + f.extra < 10.) { d.hold = Some(Item::Apple); d.click = true; d.keep = true; return d; }
        if fire && m.can_fire && m.burning <= 0 { d.hold = Some(Item::Rocket); d.click = true; return d; }
        if self.s.style == Style::Archer && closest < 45. && f.kit.arrows > 0 && f.burn > 0 { d.hold = Some(Item::Bow); d.click = true; d.keep = true; return d; }
        d.hold = Some(Item::Sword);
        let _ = rules::REACH;
        d
    }
}
