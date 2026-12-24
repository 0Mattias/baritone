//! Runners that don't follow one fixed rule. Each has a seed, and the same seed makes the same choices, so that a flight can
//! be flown again. None of them is a person: they are ways in which a person might fly, one at a time and mixed.
use crate::{CRUISE, Fix, air::Rng, flee::escape, geo::*};
use std::f64::consts::PI;
use swarm_link::Vec3;

#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub enum Style {
    /// Always the way on which the first bot reaches it latest. The flyer of the first test.
    #[default]
    Rule,
    /// Runs, and turns off hard when a bot is nearly there.
    Dodge,
    /// Dives and climbs.
    Dive,
    /// Stops using fireworks and pulls up, until it hangs in the air.
    Stop,
    /// Doubles back.
    Back,
    /// Flies at the nearest bot and past it.
    Ram,
    /// Snakes.
    Weave,
    /// Goes down and stays just over the ground.
    Low,
    /// All of these, by lot.
    Mixed,
    /// Tuned in the simulator to get away from the planner. It turns off hard just before a bot arrives, when that can't follow.
    Sly,
    /// Straight away from everybody, up on fireworks and down without them. Nobody on fireworks alone catches up with it. It
    /// isn't in `ALL`, so that those flights stay the same.
    Swoop,
}
impl Style {
    pub const ALL: [Style; 10] = [Style::Rule, Style::Dodge, Style::Dive, Style::Stop, Style::Back, Style::Ram, Style::Weave, Style::Low, Style::Mixed, Style::Sly];
    pub fn read(s: &str) -> Option<Style> { Style::ALL.into_iter().chain([Style::Swoop]).find(|k| k.name() == s) }
    pub fn name(self) -> String { format!("{self:?}").to_lowercase() }
}

/// Whom it notices.
#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub enum Eyes {
    /// Everybody within its sight, all round, at once.
    #[default]
    All,
    /// Who is on its screen, straight ahead. It looks round now and then, more often once it has seen somebody, and hears
    /// fireworks that are close.
    Screen,
}

/// Where to look on this tick, and whether to leave the fireworks alone.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Step { pub look: Vec3, pub coast: bool }

#[derive(Clone, Copy, Debug, PartialEq)]
enum Doing { Run, Way(Vec3), Stop, Ram, Weave, Low }

/// Half of what a screen shows, to the sides.
const SCREEN: f64 = 52.;
const HEARD: f64 = 40.;

pub struct Runner { pub style: Style, pub eyes: Eyes, dice: Rng, doing: Doing, until: i64, glance: i64, known: Vec<i64>, plan: (i64, Vec3), diving: bool }

impl Runner {
    pub fn new(style: Style, eyes: Eyes, seed: u64) -> Runner { Runner { style, eyes, dice: Rng::new(seed), doing: Doing::Run, until: 0, glance: 0, known: vec![], plan: (0, [0.; 3]), diving: false } }

    /// Which of the bots it knows about. `bots` keep their order from call to call.
    fn notices(&mut self, t: i64, p: Vec3, v: Vec3, bots: &[Fix], sight: f64) -> Vec<Fix> {
        if self.eyes == Eyes::All { return bots.iter().filter(|b| len(sub(b.at, p)) < sight).copied().collect(); }
        self.known.resize(bots.len(), i64::MIN / 2);
        let glance = t >= self.glance;
        if glance { let watched = self.known.iter().any(|k| t - k < 200); self.glance = t + if watched { 10 + self.dice.below(20) } else { 60 + self.dice.below(100) } as i64; }
        bots.iter().enumerate().filter_map(|(i, b)| {
            let d = sub(b.at, p);
            let ahead = d[0] * v[0] + d[2] * v[2] > SCREEN.to_radians().cos() * d[0].hypot(d[2]) * v[0].hypot(v[2]);
            if len(d) < sight && (glance || ahead || len(d) < HEARD) { self.known[i] = t; }
            // Out of the corner of an eye it still knows about where they were.
            (t - self.known[i] < 40).then_some(*b)
        }).collect()
    }

    /// None when it knows about nobody. `bots` is what its own client shows of them, as old as its reaction makes that.
    #[allow(clippy::too_many_arguments)]
    pub fn fly(&mut self, t: i64, p: Vec3, v: Vec3, bots: &[Fix], ways: &[Vec3], sight: f64, floor: f64, roof: f64) -> Option<Step> {
        let near = self.notices(t, p, v, bots, sight);
        let at: Vec<Vec3> = near.iter().map(|b| b.at).collect();
        let run = escape(p, p, v, &at, ways, f64::INFINITY, floor, roof)?;
        if self.style == Style::Rule { return Some(Step { look: run, coast: false }); }
        if self.style == Style::Sly { return Some(Step { look: self.sly(t, p, v, &near, ways, floor, roof), coast: false }); }
        if self.style == Style::Swoop {
            // Between 30 blocks over the floor and 15 under the roof.
            if p[1] > roof - 15. { self.diving = true; } else if p[1] < floor + 30. { self.diving = false; }
            // Away from everybody, and from those who are near above all.
            let away = near.iter().map(|b| { let d = sub(p, b.on(t)); mul([d[0], 0., d[2]], 1. / dot(d, d).max(1.)) }).fold([0.; 3], add);
            let way = unit(add(unit(away), mul(unit([v[0], 0., v[2]]), 0.5)));
            let deg: f64 = if self.diving { -38. } else { 35. };
            return Some(Step { look: [way[0] * deg.to_radians().cos(), deg.to_radians().sin(), way[2] * deg.to_radians().cos()], coast: self.diving });
        }
        let first = near.iter().min_by(|a, b| len(sub(a.on(t), p)).total_cmp(&len(sub(b.on(t), p)))).copied()?;
        let gap = len(sub(first.on(t), p));
        let close = gap < 28. && self.doing == Doing::Run && matches!(self.style, Style::Dodge | Style::Mixed);
        if t >= self.until || close { self.choose(t, p, v, close, floor, roof); }
        if self.doing == Doing::Ram && gap < 7. {
            // Past it, and on through the gap it came from.
            self.doing = Doing::Way(unit(add(unit(v), mul(self.across(v), 0.35))));
            self.until = t + 25;
        }
        let g = 2. * PI * t as f64 / 30.;
        let look = match self.doing {
            Doing::Run => run,
            Doing::Way(u) => u,
            Doing::Stop => unit([v[0], 0.8 * v[0].hypot(v[2]).max(0.2), v[2]]),
            Doing::Ram => unit(sub(first.on(t + (gap / CRUISE / 2.) as i64), p)),
            Doing::Weave => { let side = unit([-run[2], 0., run[0]]); unit(add(run, mul(side, 0.9 * g.sin()))) }
            Doing::Low => { let down = if p[1] > floor + 14. { -0.8 } else { -0.05 }; unit([run[0], down * run[0].hypot(run[2]).max(0.3), run[2]]) }
        };
        Some(Step { look: keep(p, look, floor, roof), coast: self.doing == Doing::Stop })
    }

    /// To one side or the other, level.
    fn across(&mut self, v: Vec3) -> Vec3 { let s = if self.dice.unit() < 0.5 { 1. } else { -1. }; unit([-v[2] * s, 0., v[0] * s]) }

    #[allow(clippy::too_many_arguments)]
    fn choose(&mut self, t: i64, p: Vec3, v: Vec3, close: bool, floor: f64, roof: f64) {
        let resting = self.doing != Doing::Run;
        let what = match self.style {
            Style::Mixed if close => [Style::Dodge, Style::Dodge, Style::Dive, Style::Stop, Style::Back, Style::Ram][self.dice.below(6) as usize],
            Style::Mixed => [Style::Rule, Style::Dive, Style::Stop, Style::Back, Style::Ram, Style::Weave, Style::Low][self.dice.below(7) as usize],
            // One thing, and a while of running in between.
            _ if resting && !close => Style::Rule,
            Style::Dodge if !close => Style::Rule,
            s => s,
        };
        let long = |g: &mut Rng, a: u64, b: u64| (a + g.below(b - a)) as i64;
        let (doing, ticks) = match what {
            Style::Dodge => { let (a, b) = (self.across(v), self.dice.range(-0.8, 0.8)); (Doing::Way(unit(add(a, [0., b, 0.]))), long(&mut self.dice, 8, 20)) }
            Style::Dive => {
                let up = if p[1] < floor + 25. { true } else if p[1] > roof - 25. { false } else { self.dice.unit() < 0.3 };
                let steep = self.dice.range(0.7, 1.4);
                let l = v[0].hypot(v[2]).max(1e-6);
                (Doing::Way([v[0] / l * steep.cos(), if up { steep.sin() } else { -steep.sin() }, v[2] / l * steep.cos()]), long(&mut self.dice, 10, 30))
            }
            Style::Stop => (Doing::Stop, long(&mut self.dice, 30, 70)),
            Style::Back => { let a = self.dice.range(-0.4, 0.4); let b = unit([-v[0], 0., -v[2]]); (Doing::Way(unit([b[0] * a.cos() - b[2] * a.sin(), self.dice.range(-0.4, 0.4), b[0] * a.sin() + b[2] * a.cos()])), long(&mut self.dice, 12, 40)) }
            Style::Ram => (Doing::Ram, long(&mut self.dice, 30, 80)),
            Style::Weave => (Doing::Weave, long(&mut self.dice, 60, 120)),
            Style::Low => (Doing::Low, long(&mut self.dice, 60, 160)),
            Style::Rule | Style::Mixed | Style::Sly | Style::Swoop => (Doing::Run, long(&mut self.dice, 15, 50)),
        };
        (self.doing, self.until) = (doing, t + ticks);
    }

    /// `escape` with better judgement: from where the bots will be, not in circles, down rather than up, and with a hard turn
    /// just before one of them arrives. The numbers were tuned in the simulator against the planner, on bad sightings.
    fn sly(&mut self, t: i64, p: Vec3, v: Vec3, bots: &[Fix], ways: &[Vec3], floor: f64, roof: f64) -> Vec3 {
        const LEAD: i64 = 5;
        let near: Vec<Vec3> = bots.iter().map(|b| sub(b.on(t + LEAD), add(p, mul(v, LEAD as f64)))).collect();
        // The way of the one that arrives first, if that is soon and it doesn't miss by much.
        let soon = bots.iter().filter_map(|b| {
            let (d, w) = (sub(b.on(t), p), sub(b.vel, v));
            let c = -dot(d, w) / dot(w, w).max(1e-6);
            (c > 0. && c < 16. && len(add(d, mul(w, c))) < 8.).then_some((c, unit(w)))
        }).min_by(|a, b| a.0.total_cmp(&b.0)).map(|(_, w)| w);
        if soon.is_none() && t < self.plan.0 { return self.plan.1; }
        let cur = unit(v);
        let mut best = (f64::NEG_INFINITY, cur);
        for u in ways {
            let y = p[1] + u[1] * 20.;
            if y < floor + 3. || y > roof - 3. { continue; }
            let room = near.iter().map(|d| {
                let q = dot(*u, *d);
                if q > 0.1 { dot(*d, *d) / (2. * CRUISE * q) } else { let far = len(*d); far + 3. * (far - q) }
            }).fold(600., f64::min);
            // Square to the way it comes.
            let square = soon.map_or(0., |w| { let q = dot(*u, w); 148. * (1. - q * q).max(0.).sqrt() });
            let m = room + square + 20. * dot(*u, cur) - 20. * u[1].abs();
            if m > best.0 { best = (m, *u); }
        }
        self.plan = (t + if soon.is_some() { 12 } else { 11 }, best.1);
        best.1
    }
}

/// Off the floor and the roof.
fn keep(p: Vec3, mut l: Vec3, floor: f64, roof: f64) -> Vec3 {
    if p[1] > roof - 8. && l[1] > 0. { l[1] = if p[1] > roof - 2. { -0.2 } else { 0.05 }; }
    if p[1] < floor + 8. && l[1] < 0.1 { l[1] = if p[1] < floor + 2. { 0.4 } else { 0.12 }; }
    unit(l)
}
