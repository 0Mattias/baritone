//! Who flies where. The area is cut into lanes as wide as a scout sees, side by side. Each scout has a group of lanes next to each
//! other, flies the nearest stretch that nobody has seen, and then the next. What counts as seen are chunks that really came, so a
//! scout that is lost, turns back or leaves a hole needs no special case: what is missing goes back to whoever is free.

use crate::area::Area;
use std::collections::BTreeMap;

/// Stretches with a gap shorter than this between them are flown as one.
const JOIN: i32 = 10;
/// A lane that somebody is on already is only shared when there is this much left of it.
const SHARE: i32 = 60;
/// How much further a stretch in somebody else's group may seem, in chunks for each lane that it is off.
const OFF: f64 = 3.;
/// After so many tries to see the same stretch it is left alone.
const TRIES: u8 = 3;

/// A stretch of a lane, flown from `from` to `to`: chunks along it, both included.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Leg { pub lane: usize, pub from: i32, pub to: i32 }

/// A scout, as far as sharing out the work goes.
#[derive(Clone, Debug)]
pub struct Scout { pub name: String, /** In chunks. */ pub at: [f64; 2], pub leg: Option<Leg>, /** It got to the start of its leg. */ pub on: bool }

pub struct Lanes {
    pub area: Area,
    /// The lanes run along x, and else along z.
    pub along_x: bool,
    /// Chunks that a scout surely sees to each side.
    pub reach: i32,
    wide: i32,
    start: i32,
    first: i32,
    last: i32,
    /// For each lane and each chunk along it: how many chunks across it are still to be seen.
    missing: Vec<Vec<u16>>,
    /// The same chunk by chunk, across first and then along.
    open: Vec<bool>,
    left: usize,
    all: usize,
    tried: BTreeMap<(usize, i32), u8>,
}

impl Lanes {
    /// `seen` says which chunks are known already.
    pub fn new(area: Area, reach: i32, seen: impl Fn([i32; 2]) -> bool) -> Lanes {
        let [a, b] = area.chunks();
        let along_x = b[0] - a[0] >= b[1] - a[1];
        let (i, j) = if along_x { (0, 1) } else { (1, 0) };
        let reach = reach.max(1);
        // Neighbours share one chunk, because nobody flies perfectly straight.
        let most = 2 * reach;
        let across = b[j] - a[j] + 1;
        let lanes = (across + most - 1) / most;
        let wide = (across + lanes - 1) / lanes;
        let mut l = Lanes { area, along_x, reach, wide, start: a[j], first: a[i], last: b[i], missing: vec![vec![0; (b[i] - a[i] + 1) as usize]; lanes as usize], open: vec![false; ((b[i] - a[i] + 1) * (b[j] - a[j] + 1)) as usize], left: 0, all: 0, tried: BTreeMap::new() };
        for v in a[j]..=b[j] { for u in a[i]..=b[i] {
            let c = if along_x { [u, v] } else { [v, u] };
            if !area.holds(c) { continue; }
            l.all += 1;
            if !seen(c) { l.left += 1; l.open[((v - a[j]) * (b[i] - a[i] + 1) + u - a[i]) as usize] = true; l.missing[((v - a[j]) / wide) as usize][(u - a[i]) as usize] += 1; }
        } }
        l
    }
    /// A chunk has come. It doesn't matter how often.
    pub fn saw(&mut self, c: [i32; 2]) {
        if !self.area.holds(c) { return; }
        let (u, v) = self.turn(c);
        let o = &mut self.open[((v - self.start) * (self.last - self.first + 1) + u - self.first) as usize];
        if std::mem::take(o) { self.missing[((v - self.start) / self.wide) as usize][(u - self.first) as usize] -= 1; self.left -= 1; }
    }
    fn turn(&self, c: [i32; 2]) -> (i32, i32) { if self.along_x { (c[0], c[1]) } else { (c[1], c[0]) } }
    /// From chunks along and across a lane to blocks.
    pub fn block(&self, lane: usize, u: f64) -> [f64; 2] {
        let v = (self.start as f64 + (lane as f64 + 0.5) * self.wide as f64) * 16.;
        if self.along_x { [u * 16. + 8., v] } else { [v, u * 16. + 8.] }
    }
    pub fn len(&self) -> usize { self.missing.len() }
    pub fn is_empty(&self) -> bool { self.left == 0 }
    /// Chunks that are still to be seen, and all of them.
    pub fn left(&self) -> (usize, usize) { (self.left, self.all) }
    pub fn done(&self) -> f64 { if self.all == 0 { 1. } else { 1. - self.left as f64 / self.all as f64 } }

    /// Where to begin and to end to see all of a leg: a scout sees as far ahead as to the sides.
    pub fn ends(&self, leg: Leg) -> (f64, f64) {
        let (a, b) = (leg.from as f64, leg.to as f64);
        // What a server sends is round at the corners. So at the sides of the lane, land comes later than in its middle.
        let cut = (self.reach as f64 * 0.45).floor();
        if (b - a).abs() <= 2. * cut { return ((a + b) / 2., (a + b) / 2.); }
        if a < b { (a + cut, b - cut) } else { (a - cut, b + cut) }
    }
    /// How far a place is off the middle of a lane, in chunks.
    pub fn off(&self, lane: usize, at: [f64; 2]) -> f64 { (self.across(at) - (self.start as f64 + (lane as f64 + 0.5) * self.wide as f64)).abs() }
    /// Whether anything of this leg is still to be seen.
    pub fn open(&self, leg: Leg) -> bool { let (a, b) = (leg.from.min(leg.to), leg.from.max(leg.to)); (a..=b).any(|u| self.missing[leg.lane][(u - self.first) as usize] > 0) }

    /// The stretches of a lane that nobody has seen and nobody is on.
    fn stretches(&self, lane: usize, taken: &[(i32, i32)]) -> Vec<(i32, i32)> {
        let mut out: Vec<(i32, i32)> = vec![];
        for u in self.first..=self.last {
            if self.missing[lane][(u - self.first) as usize] == 0 || taken.iter().any(|t| (t.0..=t.1).contains(&u)) || self.tried.get(&(lane, u)).is_some_and(|n| *n >= TRIES) { continue; }
            match out.last_mut() { Some(l) if u - l.1 <= JOIN && !taken.iter().any(|t| t.0 > l.1 && t.1 < u) => l.1 = u, _ => out.push((u, u)) }
        }
        out
    }
    /// How far along its leg a scout is, never behind its start.
    pub fn along(&self, at: [f64; 2]) -> f64 { if self.along_x { at[0] } else { at[1] } }
    fn across(&self, at: [f64; 2]) -> f64 { if self.along_x { at[1] } else { at[0] } }
    fn rest(&self, s: &Scout, leg: Leg) -> (i32, i32) {
        // One that is still on its way there has all of it before it.
        let u = if s.on { self.along(s.at).round() as i32 } else { leg.from };
        if leg.from <= leg.to { (u.clamp(leg.from, leg.to), leg.to) } else { (leg.to, u.clamp(leg.to, leg.from)) }
    }

    /// Gives a leg to everybody who has none. `may` says whether that scout can get there and back. A leg may also become shorter,
    /// when somebody else takes its far end.
    pub fn share(&mut self, scouts: &mut [Scout], may: impl Fn(&Scout, [f64; 2], [f64; 2]) -> bool) {
        if scouts.is_empty() || self.left == 0 { return; }
        // Groups of lanes with about as much left to do in each, in the order in which the scouts stand across them.
        let sums: Vec<f64> = self.missing.iter().map(|l| l.iter().map(|m| *m as f64).sum()).collect();
        let total: f64 = sums.iter().sum::<f64>().max(1.);
        let mut order: Vec<usize> = (0..scouts.len()).collect();
        let place = |s: &Scout| s.leg.map_or(self.across(s.at), |l| self.start as f64 + (l.lane as f64 + 0.5) * self.wide as f64);
        order.sort_by(|a, b| place(&scouts[*a]).total_cmp(&place(&scouts[*b])).then(a.cmp(b)));
        let mut group = vec![(0usize, 0usize); scouts.len()];
        let mut upto = 0.;
        let mut bounds = vec![];
        for s in &sums { bounds.push((upto, upto + s)); upto += s; }
        for (k, i) in order.iter().enumerate() {
            let (lo, hi) = (total * k as f64 / scouts.len() as f64, total * (k + 1) as f64 / scouts.len() as f64);
            let lanes: Vec<usize> = (0..sums.len()).filter(|l| { let m = (bounds[*l].0 + bounds[*l].1) / 2.; m >= lo && m < hi && sums[*l] > 0. }).collect();
            let near = (0..sums.len()).min_by(|a, b| ((bounds[*a].0 + bounds[*a].1) / 2. - (lo + hi) / 2.).abs().total_cmp(&((bounds[*b].0 + bounds[*b].1) / 2. - (lo + hi) / 2.).abs())).unwrap_or(0);
            group[*i] = (lanes.first().copied().unwrap_or(near), lanes.last().copied().unwrap_or(near));
        }
        for i in order {
            if scouts[i].leg.is_some() { continue; }
            let at = scouts[i].at;
            let mut best: Option<(f64, Leg, Option<usize>)> = None;
            for lane in 0..self.missing.len() {
                if sums[lane] == 0. { continue; }
                let on: Vec<(usize, (i32, i32))> = scouts.iter().enumerate().filter_map(|(j, s)| s.leg.filter(|l| l.lane == lane).map(|l| (j, self.rest(s, l)))).collect();
                let taken: Vec<(i32, i32)> = on.iter().map(|o| o.1).collect();
                let off = if lane < group[i].0 { group[i].0 - lane } else { lane.saturating_sub(group[i].1) } as f64 * OFF;
                let mut offer = |from: i32, to: i32, extra: f64, cuts: Option<usize>| {
                    let (a, b) = (self.block(lane, from as f64), self.block(lane, to as f64));
                    let d = (a[0] / 16. - at[0]).hypot(a[1] / 16. - at[1]);
                    // A long stretch is worth a longer way to it.
                    let cost = d + off * (self.wide as f64 / 4.) + extra - ((from - to).abs() as f64).min(40.) * 0.5;
                    if best.as_ref().is_none_or(|b| cost < b.0) && may(&scouts[i], a, b) { best = Some((cost, Leg { lane, from, to }, cuts)); }
                };
                for (a, b) in self.stretches(lane, &taken) { offer(a, b, 0., None); offer(b, a, 0., None); }
                for (j, (a, b)) in on {
                    if b - a < SHARE || !self.open(Leg { lane, from: a, to: b }) { continue; }
                    let half = (a + b) / 2;
                    let forward = scouts[j].leg.is_some_and(|l| l.from <= l.to);
                    // It comes towards the other one from the far end. Only when nothing free is anywhere near as good.
                    if forward { offer(b, half + 1, 150., Some(j)); } else { offer(a, half - 1, 150., Some(j)); }
                }
            }
            if let Some((_, leg, cuts)) = best {
                if let Some(j) = cuts && let Some(l) = &mut scouts[j].leg { l.to = if l.from <= l.to { leg.to - 1 } else { leg.to + 1 }; }
                (scouts[i].leg, scouts[i].on) = (Some(leg), false);
            }
        }
    }
    /// A scout got to the end of its leg. What it still hasn't seen there was tried once more.
    pub fn flown(&mut self, leg: Leg) {
        for u in leg.from.min(leg.to)..=leg.from.max(leg.to) { if self.missing[leg.lane][(u - self.first) as usize] > 0 { *self.tried.entry((leg.lane, u)).or_insert(0) += 1; } }
    }
    /// Whether all that is still missing was tried often enough.
    pub fn given_up(&self) -> bool { (0..self.missing.len()).all(|l| self.stretches(l, &[]).is_empty()) }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::HashSet;

    /// Flies until all is seen. Scouts see `reach` chunks around them, in chunks a step. Returns the steps and the ways flown.
    fn fly(area: Area, reach: i32, starts: &[[f64; 2]], lose: Option<(usize, usize)>) -> (usize, f64, HashSet<[i32; 2]>) {
        let mut l = Lanes::new(area, reach, |_| false);
        let mut s: Vec<Scout> = starts.iter().enumerate().map(|(i, a)| Scout { name: format!("s{i}"), at: *a, leg: None, on: false }).collect();
        let mut seen = HashSet::new();
        let mut far = 0.;
        for step in 0..20000 {
            if let Some((when, who)) = lose && when == step { s.remove(who); }
            l.share(&mut s, |_, _, _| true);
            for a in 0..s.len() { for b in 0..a { if let (Some(p), Some(q)) = (s[a].leg, s[b].leg) && p.lane == q.lane { let (x, y) = (l.rest(&s[a], p), l.rest(&s[b], q)); assert!(x.1 < y.0 || y.1 < x.0, "two on one stretch: {p:?} {q:?}"); } } }
            for i in 0..s.len() {
                let Some(leg) = s[i].leg else { continue };
                let start = l.block(leg.lane, leg.from as f64).map(|v| v / 16.);
                s[i].on |= (s[i].at[0] - start[0]).hypot(s[i].at[1] - start[1]) < 1.5;
                let on = s[i].on;
                let to = if on { l.block(leg.lane, leg.to as f64) } else { l.block(leg.lane, leg.from as f64) }.map(|v| v / 16.);
                let d = [to[0] - s[i].at[0], to[1] - s[i].at[1]];
                let n = d[0].hypot(d[1]);
                let step = n.min(1.);
                if n > 0. { s[i].at = [s[i].at[0] + d[0] / n * step, s[i].at[1] + d[1] / n * step]; }
                far += step;
                let c = s[i].at.map(|v| v.floor() as i32);
                for x in -reach..=reach { for z in -reach..=reach { if seen.insert([c[0] + x, c[1] + z]) { l.saw([c[0] + x, c[1] + z]); } } }
                if on && n <= 1. || !l.open(leg) { l.flown(leg); s[i].leg = None; }
            }
            if l.is_empty() { return (step, far, seen); }
        }
        panic!("never done, {:?} left", l.left());
    }

    #[test]
    fn everything_gets_seen_and_little_twice() {
        for (area, n) in [(Area::Box([-1600, -1600], [1600, 1600]), 1), (Area::Box([-1600, -1600], [1600, 1600]), 3), (Area::Round([500, 0], 2000), 4), (Area::Box([0, 0], [8000, 700]), 3), (Area::Box([0, 0], [300, 9000]), 2)] {
            let starts: Vec<[f64; 2]> = (0..n).map(|i| [i as f64, 0.]).collect();
            let (steps, far, seen) = fly(area, 8, &starts, None);
            let [a, b] = area.chunks();
            let mut all = 0;
            for x in a[0]..=b[0] { for z in a[1]..=b[1] { if area.holds([x, z]) { all += 1; assert!(seen.contains(&[x, z])); } } }
            let best = all as f64 / 17.;
            assert!(far < best * 1.9 + 250. * n as f64, "{area}: {far:.0} chunks flown for {best:.0}");
            assert!((steps as f64) < far / n as f64 * 1.6 + 60., "{area}: {steps} steps, {far:.0} flown by {n}");
        }
    }
    #[test]
    fn what_a_lost_one_leaves_is_taken_over() {
        for who in 0..3 { let (_, _, seen) = fly(Area::Box([0, 0], [4000, 3000]), 8, &[[0., 0.], [1., 0.], [2., 0.]], Some((200, who))); assert!(seen.len() > 250 * 187); }
    }
    #[test]
    fn what_never_comes_is_given_up() {
        let mut l = Lanes::new(Area::Box([0, 0], [1600, 300]), 8, |c| c[0] != 50);
        for _ in 0..TRIES { let mut s = [Scout { name: "a".into(), at: [0., 0.], leg: None, on: false }]; l.share(&mut s, |_, _, _| true); for x in 0..l.len() { l.flown(Leg { lane: x, from: 0, to: 100 }); } }
        assert!(l.given_up() && !l.is_empty());
        let mut s = [Scout { name: "a".into(), at: [0., 0.], leg: None, on: false }];
        l.share(&mut s, |_, _, _| true);
        assert!(s[0].leg.is_none());
    }
}
