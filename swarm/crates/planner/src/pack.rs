//! Several runners at once.
//!
//! Each runner gets the bots that raise the chance of catching everybody the most. That is worked out again with every plan, so
//! bots move over when somebody is caught, lost, or comes past. Whoever gets out of sight is looked for, by the bots that have
//! nothing better to do.

use crate::{Bot, Job, Plan, Stage, Track, View, intercept::{self, Intercept}, search::{Cloud, From, height}};
use std::collections::BTreeMap;
use swarm_link::{Act, Vec3};
use swarm_pilot::{CRUISE, geo::*, meeting};

#[derive(Clone, Debug)]
pub struct Settings {
    /// Whom to catch, by the exact names in `saw`.
    pub targets: Vec<String>,
    pub min: usize,
    pub max: usize,
    pub floor: f64,
    pub roof: f64,
    /// Touches that each of them needs.
    pub touches: u32,
    /// Ticks for the whole job.
    pub limit: i64,
    /// Where to look for those whom nobody has seen yet: the middle, and how far to each side. Without it the job waits for them.
    pub area: Option<(f64, f64, f64)>,
    /// Look for somebody who got out of sight.
    pub seek: bool,
    /// Move bots over. Without it each keeps the runner that it got first, to compare with.
    pub shift: bool,
}
impl Settings {
    pub fn new(targets: &[&str]) -> Settings { Settings { targets: targets.iter().map(|t| t.to_string()).collect(), min: 1, max: 10, floor: 64., roof: 320., touches: 1, limit: 2400, area: None, seek: true, shift: true } }
}

struct Prey { name: String, hits: u32, job: Intercept, cloud: Option<Cloud> }

pub struct Pack { pub set: Settings, prey: Vec<Prey>, crew: BTreeMap<String, usize>, begun: Option<i64>, /** When they were shared out, among whom, who, and which of the runners were out of sight. */ shared: Option<(i64, Vec<usize>, Vec<String>, Vec<bool>)> }

/// Ticks until the bots may be shared out again when nothing has changed.
const AGAIN: i64 = 100;

impl Pack {
    pub fn new(set: Settings) -> Pack {
        let prey = set.targets.iter().map(|n| Prey { name: n.clone(), hits: 0, job: Self::job(&set, n), cloud: None }).collect();
        Pack { set, prey, crew: BTreeMap::new(), begun: None, shared: None }
    }
    fn job(s: &Settings, n: &str) -> Intercept { Intercept::new(intercept::Settings { min: 1, max: 10, floor: s.floor, roof: s.roof, touches: s.touches, limit: s.limit, ..intercept::Settings::new(n) }) }
    /// How many of them have been caught.
    pub fn caught(&self) -> usize { self.prey.iter().filter(|p| p.hits >= self.set.touches).count() }

    /// Who goes for whom. `open` are the numbers of those still to be caught.
    fn share(&mut self, v: &View, open: &[usize]) {
        self.crew.retain(|b, p| v.crew.iter().any(|c| c.id == *b) && open.contains(p));
        if v.crew.is_empty() { return; }
        if !self.set.shift && self.crew.len() == v.crew.len() { return; }
        let soar = v.crew.iter().all(|b| b.soars());
        // Ticks until a bot is there, and how much that runner counts.
        let eta = |b: &Bot, p: &Prey| -> (f64, f64) {
            let Some(f) = b.fix() else { return (4000., 0.) };
            let me = f.on(v.now);
            let pace = if soar { 2.1 } else { CRUISE };
            match v.others.get(&p.name).filter(|t| t.known() && t.age(v.now) <= 40).and_then(|t| t.fix()) {
                Some(f) => { let d = sub(f.on(v.now), me); (meeting(d, f.vel, pace).unwrap_or(1500. + len(d) / pace).min(3000.), 1.) }
                None => match &p.cloud { Some(c) => { let m = c.middle(); ((m[0] - me[0]).hypot(m[1] - me[2]) / pace + 150., 0.2) } None => (3000., 0.1) },
            }
        };
        // Bots that don't dive catch nobody alone. They need three for a net.
        let n = v.crew.len();
        let most = if soar { open.len().min(n) } else { open.len().min((n / 3).max(1)) };
        let mut order: Vec<usize> = (0..open.len()).collect();
        // The nearest ones, when there aren't bots enough for all.
        let near = |k: &usize| { let mut t: Vec<f64> = v.crew.iter().map(|b| { let (t, w) = eta(b, &self.prey[open[*k]]); t / w.max(0.05) }).collect(); t.sort_by(f64::total_cmp); t.iter().take((n / most).max(1)).sum::<f64>() };
        if most < open.len() { let far: Vec<f64> = order.iter().map(near).collect(); order.sort_by(|a, b| far[*a].total_cmp(&far[*b])); order.truncate(most); }
        // Nobody changes over without a reason: the same runners, the same bots, and it isn't long ago.
        let what: Vec<usize> = order.iter().map(|k| open[*k]).collect();
        let who: Vec<String> = v.crew.iter().map(|b| b.id.clone()).collect();
        let hidden: Vec<bool> = open.iter().map(|i| self.prey[*i].cloud.is_some()).collect();
        if self.shared.as_ref().is_some_and(|s| (&s.1, &s.2, &s.3) == (&what, &who, &hidden) && v.now - s.0 < AGAIN) && self.crew.len() == n { return; }
        self.shared = Some((v.now, what, who, hidden));
        // The same number for each, and the rest where they help most. Of all pairs the soonest first.
        let mut room: Vec<usize> = vec![n / most; most];
        let mut rest = n % most;
        let mut free: Vec<&&Bot> = v.crew.iter().collect();
        let mut crew = BTreeMap::new();
        while !free.is_empty() {
            let mut best = (f64::INFINITY, 0, 0);
            for (i, b) in free.iter().enumerate() { for (k, o) in order.iter().enumerate().filter(|(k, _)| room[*k] > 0 || rest > 0) {
                let (t, worth) = eta(b, &self.prey[open[*o]]);
                let stay = if self.crew.get(&b.id) == Some(&open[*o]) { 0.2 } else { 1. };
                let t = (t + 40.) * stay / worth.max(0.05) * if room[k] > 0 { 1. } else { 3. };
                if t < best.0 { best = (t, i, k); }
            } }
            if room[best.2] > 0 { room[best.2] -= 1; } else { rest -= 1; }
            crew.insert(free.remove(best.1).id.clone(), open[order[best.2]]);
        }
        self.crew = crew;
    }
}

impl Job for Pack {
    fn size(&self) -> (usize, usize) { (self.set.min, self.set.max) }

    fn fits(&self, bot: &Bot, others: &BTreeMap<String, Track>, now: i64) -> Option<f64> {
        if !bot.knows("meet") || !bot.knows("fly") { return None; }
        let me = bot.fix()?.on(now);
        Some(self.prey.iter().filter_map(|p| Some(len(sub(others.get(&p.name)?.fix()?.on(now), me)))).fold(1e6, f64::min))
    }

    fn touched(&mut self, bot: &str, other: &str, now: i64) { for p in self.prey.iter_mut().filter(|p| p.name == other) { p.hits += 1; p.job.touched(bot, other, now); } }

    fn plan(&mut self, v: &View) -> Plan {
        let end = |stage| Plan { stage, acts: BTreeMap::new(), net: vec![] };
        let all = self.prey.len();
        let open: Vec<usize> = (0..all).filter(|i| self.prey[*i].hits < self.set.touches).collect();
        if open.is_empty() { return end(Stage::Done(format!("all {all} touched"))); }
        let begun = *self.begun.get_or_insert(v.now);
        if v.now - begun > self.set.limit { return end(Stage::Off(format!("{} of {all} touched, and time is up", all - open.len()))); }

        // Whoever nobody sees any more, or yet.
        let eyes: Vec<Vec3> = v.crew.iter().filter_map(|b| Some(b.fix()?.on(v.now))).collect();
        for &i in &open {
            let p = &mut self.prey[i];
            let t = v.others.get(&p.name);
            if t.is_some_and(|t| t.age(v.now) <= 40) { p.cloud = None; continue; }
            let from = match t.and_then(|t| t.fix()) { Some(f) if self.set.seek => Some(From::Last(f)), Some(_) => None, None => self.set.area.map(|(x, z, half)| From::Area { x, z, half }) };
            if p.cloud.is_none() && let Some(from) = from { p.cloud = Some(Cloud::new(from, v.now)); }
            if let Some(c) = &mut p.cloud { c.step(v.now, &eyes, v.far); }
        }
        self.share(v, &open);

        let y = height(self.set.floor, self.set.roof);
        let mut out = Plan { stage: Stage::Going(format!("{} of {all} touched", all - open.len())), acts: BTreeMap::new(), net: vec![] };
        for &i in &open {
            let crew: Vec<&Bot> = v.crew.iter().filter(|b| self.crew.get(&b.id) == Some(&i)).copied().collect();
            if crew.is_empty() { continue; }
            let p = &mut self.prey[i];
            if let Some(c) = &mut p.cloud { out.acts.append(&mut c.acts(v, &crew, |_, _| y)); continue; }
            let mut q = p.job.plan(&View { crew, ..*v });
            if q.stage.over() {
                // It gave up. As long as somebody sees him there may be another chance.
                p.job = Self::job(&self.set, &p.name);
                q = p.job.plan(&View { crew: v.crew.iter().filter(|b| self.crew.get(&b.id) == Some(&i)).copied().collect(), ..*v });
            }
            out.acts.append(&mut q.acts);
            out.net.append(&mut q.net);
        }
        // Nobody lands while there is still somebody to catch.
        for b in &v.crew { if !out.acts.contains_key(&b.id) && let Some(f) = b.fix() { out.acts.insert(b.id.clone(), Act::Fly { at: f.at, vel: [0.; 3], from: v.now }); } }
        out
    }
}
