//! Where somebody will be. Nobody flies straight on while he is hunted, and everybody has habits. So this guesses in a few
//! simple ways at once, looks how far off each of them was lately, and believes the ones that were right.
use crate::geo::*;
use std::collections::VecDeque;
use swarm_link::Vec3;

const WAYS: usize = 5;
/// Ticks ahead for which the guesses are checked.
const AHEAD: [usize; 4] = [6, 14, 30, 60];
pub const FAR: usize = 160;

#[derive(Clone, Debug, Default)]
pub struct Reader { seen: VecDeque<(i64, Vec3)>, /** What was guessed: when, for when, and the places. */ bets: VecDeque<(i64, usize, [Vec3; WAYS])>, off: [[f64; WAYS]; 4] }

/// How it moves now: the last place, the movement, the turn in a tick, the movement over a second and a half and over three, and the middle of the last three seconds.
struct Now { at: Vec3, vel: Vec3, turn: f64, steady: Vec3, slow: Vec3, mid: Vec3 }

impl Reader {
    pub fn new() -> Self { Reader { seen: VecDeque::new(), bets: VecDeque::new(), off: [[4., 4., 4., 6., 6.], [8., 8., 8., 9., 9.], [16., 16., 15., 14., 14.], [36., 36., 30., 24., 24.]] } }

    /// A new place, and the movement that goes with it.
    pub fn see(&mut self, t: i64, at: Vec3) {
        if let Some((o, _)) = self.seen.back() { if t <= *o { return; } if t - o > 20 { self.seen.clear(); self.bets.clear(); } }
        self.seen.push_back((t, at));
        while self.seen.front().is_some_and(|(o, _)| t - o > 64) { self.seen.pop_front(); }
        // How good were the guesses for this tick?
        while let Some((when, k, p)) = self.bets.front().copied().filter(|b| b.0 <= t) {
            self.bets.pop_front();
            if t - when > 1 { continue; }
            for w in 0..WAYS { let e = len(sub(p[w], at)); self.off[k][w] += (e - self.off[k][w]) * 0.08; }
        }
        if self.seen.len() < 4 { return; }
        let n = self.now();
        for (k, a) in AHEAD.iter().enumerate() {
            let (sink, pull) = curves();
            let p = std::array::from_fn(|w| guess(&n, w, *a as f64, sink[*a], pull[*a]));
            let when = t + *a as i64;
            // In the order in which they come true.
            let i = self.bets.iter().rposition(|b| b.0 <= when).map_or(0, |i| i + 1);
            self.bets.insert(i, (when, k, p));
        }
    }
    /// The newest place it knows, and from when.
    pub fn last(&self) -> Option<(i64, Vec3)> { self.seen.back().copied() }

    fn over(&self, ticks: i64) -> Vec3 { let (t, p) = *self.seen.back().expect("seen"); let (o, q) = *self.seen.iter().find(|(o, _)| t - o <= ticks).expect("the last one at least"); if t > o { mul(sub(p, q), 1. / (t - o) as f64) } else { [0.; 3] } }
    fn now(&self) -> Now {
        let (t, at) = *self.seen.back().expect("seen");
        let vel = self.over(3);
        // Which way it went before that, for the turn.
        let head = |v: Vec3| v[2].atan2(v[0]);
        let old = self.seen.iter().rev().find(|(o, _)| t - o >= 5).copied();
        let older = self.seen.iter().rev().find(|(o, _)| t - o >= 9).copied();
        let turn = match (old, older) { (Some((a, p)), Some((b, q))) if a > b && vel[0].hypot(vel[2]) > 0.3 => { let mut d = head(vel) - head(sub(p, q)); if d > std::f64::consts::PI { d -= std::f64::consts::TAU; } if d < -std::f64::consts::PI { d += std::f64::consts::TAU; } (d / 5.5).clamp(-0.25, 0.25) } _ => 0. };
        let n = self.seen.len() as f64;
        let mid = mul(self.seen.iter().fold([0.; 3], |m, s| add(m, s.1)), 1. / n);
        Now { at, vel, turn, steady: self.over(30), slow: self.over(60), mid }
    }

    /// Its places on the ticks after the last one that was seen, the first being that one.
    pub fn path(&self, out: &mut Vec<Vec3>) {
        out.clear();
        if self.seen.is_empty() { return; }
        let n = self.now();
        let trust = |k: usize| { let mut w: [f64; WAYS] = std::array::from_fn(|i| (self.off[k][i] + 0.3).powi(-3)); let s: f64 = w.iter().sum(); for x in &mut w { *x /= s; } w };
        let w = [trust(0), trust(1), trust(2), trust(3)];
        let (sink, pull) = curves();
        for t in 0..FAR {
            let k = AHEAD.iter().position(|a| t <= *a).unwrap_or(3);
            let part = if k == 0 || t >= AHEAD[3] { 0. } else { (AHEAD[k] - t) as f64 / (AHEAD[k] - AHEAD[k - 1]) as f64 };
            let mut p = [0.; 3];
            for i in 0..WAYS { let x = if k == 0 { w[0][i] } else { w[k][i] * (1. - part) + w[k - 1][i] * part }; p = add(p, mul(guess(&n, i, t as f64, sink[t], pull[t]), x)); }
            out.push(p);
        }
    }
    /// How far off it usually is, this many ticks ahead: 6, 14, 30 or 60.
    pub fn doubt(&self, k: usize) -> f64 { self.off[k].iter().copied().fold(f64::INFINITY, f64::min) }
}

/// For how long somebody goes on up or down, because nobody does for ever, and how much of the way back to the middle is done by then.
fn curves() -> &'static ([f64; FAR], [f64; FAR]) {
    static CURVES: std::sync::OnceLock<([f64; FAR], [f64; FAR])> = std::sync::OnceLock::new();
    CURVES.get_or_init(|| (std::array::from_fn(|t| (1. - 0.97f64.powi(t as i32)) / 0.03), std::array::from_fn(|t| 1. - 0.94f64.powi(t as i32))))
}

/// Where it will be `t` ticks on, by one of the simple ways.
fn guess(n: &Now, way: usize, t: f64, sink: f64, pull: f64) -> Vec3 {
    let sink = |v: f64| v * sink;
    match way {
        0 => [n.at[0] + n.vel[0] * t, n.at[1] + sink(n.vel[1]), n.at[2] + n.vel[2] * t],
        1 => {
            // Round, for as long as people turn, and then straight on.
            let r = t.min(20.);
            if n.turn.abs() < 0.005 { return [n.at[0] + n.vel[0] * t, n.at[1] + sink(n.vel[1]), n.at[2] + n.vel[2] * t]; }
            let (s, c) = (n.turn * r).sin_cos();
            let (v, k) = (n.vel, 1. / n.turn);
            let x = [k * (v[0] * s + v[2] * (c - 1.)), k * (v[2] * s - v[0] * (c - 1.))];
            let on = [v[0] * c - v[2] * s, v[0] * s + v[2] * c];
            [n.at[0] + x[0] + on[0] * (t - r), n.at[1] + sink(v[1]), n.at[2] + x[1] + on[1] * (t - r)]
        }
        2 => [n.at[0] + n.steady[0] * t, n.at[1] + sink(n.steady[1]), n.at[2] + n.steady[2] * t],
        3 => [n.at[0] + n.slow[0] * t, n.at[1] + sink(n.slow[1]), n.at[2] + n.slow[2] * t],
        // Back towards the middle of where it has been.
        _ => { let k = pull; [n.at[0] + (n.mid[0] - n.at[0]) * k + n.slow[0] * t * 0.5, n.at[1] + sink(n.slow[1]), n.at[2] + (n.mid[2] - n.at[2]) * k + n.slow[2] * t * 0.5] }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    fn after(f: impl Fn(f64) -> Vec3, ahead: usize) -> f64 {
        let mut r = Reader::new();
        for t in 0..200 { r.see(t, f(t as f64)); }
        let mut p = vec![];
        r.path(&mut p);
        len(sub(p[ahead], f(199. + ahead as f64)))
    }
    #[test]
    fn knows_a_straight_flight_and_a_circle() {
        assert!(after(|t| [1.6 * t, 80., 0.], 60) < 1.);
        assert!(after(|t| { let a = t * 0.1; [16. * a.cos(), 80., 16. * a.sin()] }, 14) < 6.);
    }
    #[test]
    fn learns_that_somebody_who_zigzags_gets_nowhere_fast() {
        // To and fro, every second and a half, and slowly on.
        let zig = |t: f64| { let k = (t / 30.).floor(); let x = t - k * 30.; let to = if k as i64 % 2 == 0 { x } else { 30. - x }; [1.6 * to + 0.2 * t, 80., 0.] };
        let mean = |r: &dyn Fn(usize) -> f64| (0..30).map(r).sum::<f64>() / 30.;
        let off = mean(&|i| after(|t| zig(t + i as f64 * 2.), 30));
        assert!(off < 22., "{off}"); // straight on it would be off by 24 to 48
    }
}
