//! Surround one flyer, then close in.
//!
//! At equal speed nobody is caught from behind, and a flyer is only caught when it starts inside the shape that its pursuers
//! make. So this first fills places around it, out of its sight, that move along with it. When the shape is closed, every bot
//! goes for the flyer at once. If the flyer gets out, or turns out to be faster, the job ends instead of chasing.

use crate::{Bot, Job, Plan, Stage, Track, View};
use std::collections::BTreeMap;
use std::f64::consts::{PI, TAU};
use swarm_link::{Act, Vec3};
use swarm_pilot::{CRUISE, Fix, geo::*, meeting};

/// The net, or one of the two ways of doing without that it is compared with.
#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub enum How {
    #[default]
    Net,
    /// Everybody goes for the flyer at once, by the same steering rule but without a net first.
    Rush,
    /// And with nobody to cut off, each turns in behind the flyer.
    Alone,
}

#[derive(Clone, Debug)]
pub struct Settings {
    /// The player to catch, by the exact name in `saw`.
    pub target: String,
    pub min: usize,
    pub max: usize,
    /// Floor and roof of the air it happens in. A low roof keeps everybody in one layer, and a flat ring is enough.
    pub floor: f64,
    pub roof: f64,
    /// How far out the places are while the net is put up. It has to be further than the flyer looks.
    pub wide: f64,
    /// Touches that finish the job.
    pub touches: u32,
    /// Ticks without a whole net before giving up.
    pub patience: i64,
    /// Ticks for the whole job.
    pub limit: i64,
    /// For how many ticks bots that soar go on after a flyer that nobody sees any more.
    pub trust: i64,
    pub how: How,
}
impl Settings {
    pub fn new(target: &str) -> Self { Settings { target: target.into(), min: 3, max: 8, floor: 64., roof: 320., wide: 180., touches: 1, patience: 200, limit: 2400, trust: 800, how: How::Net } }
}

#[derive(Clone, Copy, Debug, PartialEq)]
enum Phase { Placing, Closing }

pub struct Intercept { pub set: Settings, phase: Phase, begun: Option<i64>, whole: i64, touches: u32, slots: BTreeMap<String, Vec3>, waits: BTreeMap<String, Vec3>, /** Whether the whole crew climbs and dives. */ soar: bool,
    /// When the flyer was last seen, and the place of the bot nearest to it.
    by: (i64, Vec3),
    /// Where it is taken to be, since a tick, after nobody found it where it should have been.
    fled: Option<Fix>,
}

impl Intercept {
    pub fn new(set: Settings) -> Self { Intercept { set, phase: Phase::Placing, begun: None, whole: 0, touches: 0, slots: BTreeMap::new(), waits: BTreeMap::new(), soar: false, by: (i64::MIN, [0.; 3]), fled: None } }
    fn flat(&self, n: usize) -> bool { n < 4 || self.set.roof - self.set.floor < 1.5 * self.set.wide }

    fn end(&self, stage: Stage) -> Plan { Plan { stage, acts: BTreeMap::new(), net: vec![] } }
}

/// Somebody who wasn't seen for so many ticks is out of sight. Until then a place may only be late, and one who stands still is
/// told of every 10 ticks.
const UNSEEN: i64 = 25;
/// So many blocks inside the range of sight it would certainly be seen.
const INSIDE: f64 = 15.;
/// Further off than this share of the range of sight, somebody can have flown out of it.
const EDGE: f64 = 0.6;
/// For how many ticks somebody who vanished from close by is still looked for.
const NEARBY: i64 = 350;
/// No server shows players further off, and nobody flies faster for long.
const MOST_VIEW: f64 = 512.;
const FASTEST: f64 = 3.;

/// How closed the net is: over every way out, how well the best placed bot covers it, and then the worst of those. 1 would be
/// a bot in every direction. Below 0 there is a way out that leads away from everyone.
pub fn cover(bots: &[Vec3], flyer: Vec3, flat: bool) -> f64 {
    let d: Vec<Vec3> = bots.iter().map(|b| { let mut d = sub(*b, flyer); if flat { d[1] = 0.; } unit(d) }).collect();
    ways(flat).iter().map(|u| d.iter().map(|b| dot(*u, *b)).fold(-1., f64::max)).fold(1., f64::min)
}
/// What a net without mistakes would reach.
fn best_cover(n: usize, flat: bool) -> f64 {
    if flat { (PI / n as f64).cos() } else { cover(&ball(n, 0.), [0.; 3], false) }
}
fn ways(flat: bool) -> Vec<Vec3> {
    if flat { return (0..48).map(|i| { let a = i as f64 * TAU / 48.; [a.cos(), 0., a.sin()] }).collect(); }
    ball(200, 0.)
}
/// `n` directions spread evenly over a ball.
fn ball(n: usize, turn: f64) -> Vec<Vec3> {
    if n == 4 {
        // A tetrahedron with two places low and two high, so that nobody has to pass right under or over the flyer.
        let (h, r) = ((1f64 / 3.).sqrt(), (2f64 / 3.).sqrt());
        return (0..4).map(|i| { let a = turn + i as f64 * PI / 2.; [r * a.cos(), if i % 2 == 0 { h } else { -h }, r * a.sin()] }).collect();
    }
    (0..n).map(|i| { let y = 1. - 2. * (i as f64 + 0.5) / n as f64; let (q, a) = ((1. - y * y).sqrt(), turn + i as f64 * 2.399963); [q * a.cos(), y, q * a.sin()] }).collect()
}

/// Ticks until a bot is in a place that moves with the flyer. Large, and larger the further off, when it never gets there.
fn trip(bot: Vec3, slot: Fix, now: i64) -> f64 {
    let d = sub(slot.on(now), bot);
    if len(d) < 12. { return len(d) / CRUISE; }
    meeting(d, slot.vel, CRUISE).filter(|t| *t < 4000.).unwrap_or(1e4 + len(d))
}

/// Gives every bot a place so that the last one is there soonest. Exact, by trying which places the first k bots take.
fn share(cost: &[Vec<f64>]) -> (f64, Vec<usize>) {
    let n = cost.len();
    let mut best = vec![(f64::INFINITY, f64::INFINITY, usize::MAX); 1 << n];
    best[0] = (0., 0., usize::MAX);
    for m in 0..1usize << n {
        let k = m.count_ones() as usize;
        if k == n || best[m].0.is_infinite() { continue; }
        for s in (0..n).filter(|s| m & 1 << s == 0) {
            let c = (best[m].0.max(cost[k][s]), best[m].1 + cost[k][s], s);
            let to = &mut best[m | 1 << s];
            if (c.0, c.1) < (to.0, to.1) { *to = c; }
        }
    }
    let (mut m, mut out) = ((1 << n) - 1, vec![0; n]);
    for k in (0..n).rev() { out[k] = best[m].2; m &= !(1 << out[k]); }
    (best[(1 << n) - 1].0, out)
}

impl Job for Intercept {
    fn size(&self) -> (usize, usize) { (self.set.min, self.set.max.min(10)) }

    fn fits(&self, bot: &Bot, others: &BTreeMap<String, Track>, now: i64) -> Option<f64> {
        if !bot.knows("meet") || !bot.knows("fly") { return None; }
        // Nobody joins a net that is already closing: it would only show the flyer the way out.
        // With bots that soar there's no net.
        if self.phase == Phase::Closing && self.begun.is_some() && !(self.soar && bot.soars()) { return None; }
        let me = bot.fix()?.on(now);
        Some(others.get(&self.set.target).and_then(|t| t.fix()).map_or(0., |f| len(sub(f.on(now), me))))
    }

    fn touched(&mut self, _bot: &str, other: &str, _now: i64) { if other == self.set.target { self.touches += 1; } }

    fn plan(&mut self, v: &View) -> Plan {
        let mut s = self.set.clone();
        // Bots that climb and dive are faster than a flyer on fireworks. They catch up from anywhere, and a net first only costs time.
        let soar = !v.crew.is_empty() && v.crew.iter().all(|b| b.soars());
        self.soar = soar;
        if soar && s.how == How::Net { s.how = How::Rush; }
        if self.touches >= s.touches { return self.end(Stage::Done(format!("{} touched", s.target))); }
        let fix = v.others.get(&s.target).filter(|t| if soar { t.age(v.now) <= if self.begun.is_some() { s.trust } else { 40 } } else { t.known() && t.age(v.now) <= 40 }).and_then(|t| t.fix());
        if v.crew.len() < s.min {
            let why = format!("{} bots, needs {}", v.crew.len(), s.min);
            return if self.begun.is_some() { self.end(Stage::Off(format!("too few left: {why}"))) } else { self.wait(v, why) };
        }
        let fix = fix.map(|f| swarm_pilot::soar::lost(f, v.now));
        let sure = v.others.get(&s.target).is_some_and(|t| t.known());
        let fix = if soar { fix.and_then(|f| self.after(v, f, sure)) } else { fix };
        let Some(f) = fix else {
            // Those can still catch up when somebody sees it again.
            if soar && self.begun.is_none_or(|b| v.now - b <= s.limit) { return self.wait(v, format!("nobody sees {}", s.target)); }
            return if self.begun.is_some() { self.end(Stage::Off(format!("lost sight of {}", s.target))) } else { self.wait(v, format!("nobody sees {}", s.target)) };
        };
        if self.begun.is_none() { self.whole = v.now; }
        let begun = *self.begun.get_or_insert(v.now);
        self.waits.clear();
        if v.now - begun > s.limit { return self.end(Stage::Off("took too long".into())); }

        let here = f.on(v.now);
        let bots: Vec<Vec3> = v.crew.iter().map(|b| b.fix().map_or(here, |b| b.on(v.now))).collect();
        let flat = self.flat(bots.len());
        let cover = cover(&bots, here, flat);
        if self.phase == Phase::Placing && s.how != How::Net { self.phase = Phase::Closing; }
        if self.phase == Phase::Placing {
            let far: Vec<f64> = bots.iter().map(|b| len(sub(*b, here))).collect();
            let around = far.iter().all(|d| *d < s.wide * 1.3);
            // Judged by distance alone. A change of course can as well be the way it was going to take.
            let noticed = far.iter().any(|d| *d < s.wide * 0.75);
            if noticed && cover <= 0. && v.now - self.whole > s.patience { return self.end(Stage::Off(format!("{} saw them too early", s.target))); }
            if !noticed || cover > 0. { self.whole = v.now; }
            if around && cover > if noticed { 0.1 } else { 0.8 * best_cover(bots.len(), flat) } { self.phase = Phase::Closing; self.whole = v.now; }
        }
        if self.phase == Phase::Closing { return self.close(v, f, cover, s.how); }
        self.place(v, f, &bots, flat)
    }
}

impl Intercept {
    /// Where to go after somebody who may be out of sight, or None when nobody can tell. Players are shown to each other up to a
    /// distance, so who gets out of sight at the edge of it is further away than that. If it should be nearer by the way it went, it has
    /// turned round, and it flees from the bot that was nearest. Who vanishes from close by has died or left, and isn't looked for long.
    fn after(&mut self, v: &View, f: Fix, sure: bool) -> Option<Fix> {
        let bots: Vec<Vec3> = v.crew.iter().filter_map(|b| b.fix()).map(|b| b.on(v.now)).collect();
        let off = |b: &Vec3, p: Vec3| (b[0] - p[0]).hypot(b[2] - p[2]);
        let nearest = |p: Vec3| bots.iter().copied().min_by(|a, b| off(a, p).total_cmp(&off(b, p)));
        // Two bots with a tick between them, or a teleport, and it seems to fly at any speed.
        let still = Fix { vel: if sure { mul(f.vel, (FASTEST / len(f.vel).max(1e-9)).min(1.)) } else { [0.; 3] }, ..f };
        if f.t != self.by.0 { (self.by, self.fled) = ((f.t, nearest(f.at)?), None); }
        if v.now - f.t <= UNSEEN { return Some(still); }
        // It can have been a bot outside the crew that saw it.
        let seen = v.others.get(&self.set.target).and_then(|t| t.off).unwrap_or(MOST_VIEW);
        let gone = seen.min(off(&self.by.1, f.at)).min(MOST_VIEW);
        let far = v.far.max(gone);
        if gone < far * EDGE { return (v.now - f.t <= self.set.trust.min(NEARBY)).then_some(still); }
        let went = self.fled.unwrap_or(still);
        let here = went.on(v.now);
        if (sure || self.fled.is_some()) && off(&nearest(here)?, here) > far - INSIDE { return Some(Fix { at: here, vel: went.vel, t: v.now }); }
        let (from, by) = if self.fled.is_none() { (f.at, self.by.1) } else { (here, nearest(here)?) };
        let mut way = [from[0] - by[0], 0., from[2] - by[2]];
        if len(way) < 1. { way = [went.vel[0], 0., went.vel[2]]; }
        let vel = mul(unit(way), CRUISE);
        let mut at = if self.fled.is_none() { add(from, mul(vel, (v.now - f.t) as f64)) } else { from };
        // Not there either. Then it is still further out.
        for _ in 0..60 { if nearest(at).is_none_or(|b| off(&b, at) > far) { break; } at = add(at, mul(unit(way), 10.)); }
        self.fled = Some(Fix { at, vel, t: v.now });
        self.fled
    }
    fn wait(&mut self, v: &View, why: String) -> Plan {
        // Stay up around where they were when the wait began, so that nobody lands with the job about to start.
        let mut acts = BTreeMap::new();
        for b in &v.crew {
            let Some(f) = b.fix() else { continue };
            acts.insert(b.id.clone(), Act::Fly { at: *self.waits.entry(b.id.clone()).or_insert(f.at), vel: [0.; 3], from: v.now });
        }
        Plan { stage: Stage::Waiting(why), acts, net: vec![] }
    }

    fn close(&mut self, v: &View, f: Fix, cover: f64, how: How) -> Plan {
        if cover > 0. { self.whole = v.now; }
        if how == How::Net && v.now - self.whole > self.set.patience { return self.end(Stage::Off(format!("{} got out of the net", self.set.target))); }
        let act = Act::Meet { other: self.set.target.clone(), at: f.at, vel: f.vel, from: f.t, alone: how == How::Alone };
        Plan { stage: Stage::Going("closing in".into()), acts: v.crew.iter().map(|b| (b.id.clone(), act.clone())).collect(), net: vec![] }
    }

    fn place(&mut self, v: &View, f: Fix, bots: &[Vec3], flat: bool) -> Plan {
        let (n, wide, here) = (bots.len(), self.set.wide, f.on(v.now));
        let low = |p: Vec3| [p[0], p[1].clamp(self.set.floor + 10., (self.set.roof - 10.).max(self.set.floor + 10.)), p[2]];
        // Keep the places from before while the same bots are on it. New ones each time would make everybody turn round.
        let same = self.slots.len() == n && v.crew.iter().all(|b| self.slots.contains_key(&b.id));
        if !same {
            let heading = f.vel[2].atan2(f.vel[0]);
            let mut best = (f64::INFINITY, vec![]);
            for k in 0..12 {
                let turn = heading + k as f64 * if flat { TAU / n as f64 / 12. } else { TAU / 12. };
                let ways: Vec<Vec3> = if flat { (0..n).map(|i| { let a = turn + i as f64 * TAU / n as f64; [a.cos(), 0., a.sin()] }).collect() } else { ball(n, turn) };
                let cost: Vec<Vec<f64>> = bots.iter().map(|b| ways.iter().map(|w| trip(*b, Fix { at: low(add(here, mul(*w, wide))), vel: f.vel, t: v.now }, v.now)).collect()).collect();
                let (c, who) = share(&cost);
                if c < best.0 { best = (c, who.iter().map(|s| ways[*s]).collect()); }
            }
            self.slots = v.crew.iter().zip(&best.1).map(|(b, w)| (b.id.clone(), *w)).collect();
        }
        let (mut acts, mut net) = (BTreeMap::new(), vec![]);
        for (b, p) in v.crew.iter().zip(bots) {
            let way = self.slots[&b.id];
            net.push(low(add(here, mul(way, wide))));
            // Round the flyer, not past it: the next point is at most an eighth of a turn further on the circle.
            let d = sub(*p, here);
            let (a, to) = (d[2].atan2(d[0]), way[2].atan2(way[0]));
            let left = (to - a + PI).rem_euclid(TAU) - PI;
            let at = if left.abs() > PI / 4. && way[1].abs() < 0.95 {
                let a = a + left.signum() * PI / 4.;
                [here[0] + wide * a.cos(), here[1] + way[1] * wide, here[2] + wide * a.sin()]
            } else { add(here, mul(way, wide)) };
            acts.insert(b.id.clone(), Act::Fly { at: low(at), vel: f.vel, from: v.now });
        }
        Plan { stage: Stage::Going("placing the net".into()), acts, net }
    }
}
#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cover_tells_a_whole_net_from_an_open_one() {
        let ring = |n: usize| (0..n).map(|i| { let a = i as f64 * TAU / n as f64; [80. * a.cos(), 70., 80. * a.sin()] }).collect::<Vec<_>>();
        assert!(cover(&ring(3), [0., 90., 0.], true) > 0.45);
        assert!(cover(&ring(2), [0., 70., 0.], true) < 0.05);
        assert!(cover(&[[80., 70., 0.], [80., 70., 40.], [80., 70., -40.]], [0., 70., 0.], true) < -0.8);
        // A flat ring leaves the way up open.
        assert!(cover(&ring(6), [0., 70., 0.], false) < 0.15);
        assert!(cover(&ball(4, 0.), [0.; 3], false) > 0.2);
    }

    #[test]
    fn share_is_the_best_there_is() {
        let c = vec![vec![1., 9., 4.], vec![2., 3., 9.], vec![1., 5., 9.]];
        let (worst, who) = share(&c);
        assert_eq!((worst, who), (4., vec![2, 1, 0]));
    }
}
