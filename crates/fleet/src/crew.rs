//! [`group_jobs`] behind the seam in [`crate::walk`]: turns the link's words into its own, and back. Nothing is decided here.

use crate::Goal;
use crate::plan_file;
use crate::walk::Walkers;
use group_jobs::plan::{self, Boss, From, Glance as G, How as H, Rules, Seen, Site, Why, build::*, farm::*, fish::*, stores::Stores};
use group_jobs::{Area as Box3, Pos};
use std::collections::{BTreeMap, BTreeSet};
use std::path::PathBuf;
use std::sync::Arc;
use swarm_link::ground::{Area, Glance, Goods, How, Report, Sight, Spot};
use swarm_link::{Act, Down, Order, Up};
use swarm_planner::Stage;

fn pos([x, y, z]: Spot) -> Pos { Pos { x, y, z } }
fn spot(p: Pos) -> Spot { [p.x, p.y, p.z] }
fn box3([a, b]: Area) -> Box3 { Box3 { min: pos(a), max: pos(b) } }
fn area(a: Box3) -> Area { [spot(a.min), spot(a.max)] }
fn goods(g: &plan::Goods) -> Goods { g.iter().map(|(k, n)| (k.to_string(), *n)).collect() }
fn own(g: &Goods) -> plan::Goods { g.iter().map(|(k, n)| (k.as_str().into(), *n)).collect() }
/// The fleet's own `halt` has a `job` without a number, which is no task.
fn task(job: &str) -> u64 { job.strip_prefix('w').and_then(|n| n.parse().ok()).unwrap_or(0) }

/// As much as one bot builds without looking up. About what fits into its bag, with room for its tools.
const ALONE: usize = 1000;
/// How high the parts of several bots are.
const STOREY: i32 = 3;
/// Older reports than this say nothing about now. Bots send one every 10 ticks.
const FRESH: i64 = 40;

pub struct Crew { /** Where the plans are on this computer. */ folder: PathBuf, boss: Boss, reports: BTreeMap<String, Report>, /** What is being built, where its lowest corner is, and the sum of the file. */ sites: Vec<(Arc<Site>, Spot, String)>, /** Number, name and place of each job. */ jobs: Vec<(u32, String, Box3)> }
impl Crew {
    pub fn new(folder: PathBuf) -> Self { Crew { folder, boss: Boss::new(Rules { silent: crate::SILENT, ..Rules::default() }, Stores::default()), reports: BTreeMap::new(), sites: vec![], jobs: vec![] } }
    fn corner(&self, s: &Arc<Site>) -> (Spot, Option<String>) { self.sites.iter().find(|x| Arc::ptr_eq(&x.0, s)).map_or(([0; 3], None), |x| (x.1, Some(x.2.clone()))) }
    /// The planner has only one job for each place. Here that is checked before anything ends for the new one.
    fn add(&mut self, name: &str, job: impl plan::Job + 'static, instead: &[u32]) -> Result<u32, String> {
        let area = job.area();
        self.jobs.retain(|j| self.boss.stage(j.0).is_some_and(|s| !s.over()));
        if let Some(j) = self.jobs.iter().find(|j| !instead.contains(&j.0) && j.2.meets(&area)) { return Err(format!("{} goes on there already. Name everybody who should work there, or end it first", j.1)); }
        for j in instead { self.boss.end(*j, "something newer"); }
        let id = self.boss.add(name, job, Some(BTreeSet::new()))?;
        self.jobs.push((id, name.into(), area));
        Ok(id)
    }
}
impl Walkers for Crew {
    fn start(&mut self, goal: &Goal, bots: usize, instead: &[u32]) -> Result<u32, String> {
        match goal {
            Goal::Build { file, x, y, z, .. } => {
                let (blocks, sum) = plan_file::read(&self.folder, file)?;
                let want: BTreeMap<Pos, plan::Item> = blocks.into_iter().map(|(p, b)| (pos(p).add(*x, *y, *z), b.as_str().into())).collect();
                // A rim of air, so that scaffolding beside it is taken away.
                let area = Box3::round(want.keys().copied()).ok_or_else(|| format!("{file} is empty"))?.grow(2, 0, 2);
                // One bot alone has nobody to share with, and is fastest when it sees all of it. Several get low parts, so that nobody
                // puts a roof over the place where somebody else still has to go, and three for each two of them. In simulation that
                // took 31 seconds for a house of 226 blocks and 46 for a cottage. With twice as many it was 48 for the house, for all
                // the walks in between, and with fewer 57 and more for the cottage, since some ran out of work.
                let cut = if bots <= 1 { Cut { blocks: ALONE, high: 48, ..Cut::default() } } else { Cut { blocks: (2 * want.len()).div_ceil(3 * bots).clamp(16, Cut::default().blocks), high: STOREY, ..Cut::default() } };
                let site = Arc::new(Site { name: file.clone(), area, want });
                let id = self.add(file, Build::new(site.clone(), cut), instead)?;
                self.sites.push((site, [*x, *y, *z], sum));
                Ok(id)
            }
            Goal::Farm { from, to, .. } => self.add("farm", Farm::new(Field { any: true, ..Field::wheat(box3([*from, *to]), true) }), instead),
            Goal::Fish { from, to, count, .. } => self.add("fish", Fish::new(box3([*from, *to]), *count), instead),
            _ => Err("that isn't work on foot".into()),
        }
    }
    fn take(&mut self, bot: &str, job: u32) { self.boss.only(bot, Some(job)); }
    fn leave(&mut self, bot: &str) {
        self.reports.remove(bot);
        self.boss.only(bot, None);
        self.boss.hear(plan::Up::Bye { bot: bot.into(), why: "does something else".into() }, 0);
    }
    fn end(&mut self, job: u32) { self.boss.end(job, "ended"); }
    fn stage(&self, job: u32) -> Option<Stage> {
        Some(match self.boss.stage(job)?.clone() { plan::Stage::Waiting(s) => Stage::Waiting(s), plan::Stage::Going(s) => Stage::Going(s), plan::Stage::Done(s) => Stage::Done(s), plan::Stage::Off(s) => Stage::Off(s) })
    }
    fn chest(&mut self, at: Spot) { self.boss.stores.add(pos(at)); }
    fn stop(&mut self) { self.boss.stop(); self.sites.clear(); self.jobs.clear(); }
    /// The fleet lets only a person do this.
    fn release(&mut self) { let _ = self.boss.release(From::Person); }
    fn restart(&mut self) { *self = Crew::new(std::mem::take(&mut self.folder)); }

    fn hear(&mut self, msg: &Up, now: i64) {
        let up = match msg {
            Up::Work(r) => { self.reports.insert(r.bot.clone(), r.clone()); return }
            // Without a report nobody knows what it carries, so for the planner it isn't there yet.
            Up::State(s) => {
                let Some(r) = self.reports.get(&s.bot).filter(|r| s.t - r.t <= FRESH) else { return };
                let how = match &r.how {
                    How::Going | How::Unknown => H::Going,
                    How::Done => H::Done,
                    How::Stuck { why, who, at } => H::Stuck(match (why.as_str(), who, at) { ("out", ..) => Why::Out, ("full", ..) => Why::Full, ("plan", ..) => Why::Plan, ("blocked", Some(who), Some(at)) => Why::InTheWay { who: who.clone(), at: pos(*at) }, _ => Why::NoWay }),
                };
                let at = s.p.map(|v| v.floor() as i32);
                plan::Up::State(plan::State { bot: s.bot.clone(), t: s.t, at: pos(at), hp: s.hp, n: r.n, report: plan::Report { task: task(&r.job), how, need: own(&r.need), extra: r.extra }, bag: own(&r.bag), room: r.room, rod: r.rod })
            }
            Up::Chest { bot, t, at, holds, room } => plan::Up::Chest { bot: bot.clone(), t: *t, at: pos(*at), holds: own(holds), room: *room },
            Up::Seen { bot, t, id, what } => plan::Up::Seen { bot: bot.clone(), t: *t, id: *id, what: match what {
                Sight::Build { need, extra } => Seen::Build { need: own(need), extra: *extra },
                Sight::Crops { ripe, growing, bare, most } => Seen::Crops { ripe: *ripe, growing: *growing, bare: *bare, most: most.as_deref().map(Into::into) },
                Sight::Water { water, stands } => Seen::Water { water: water.iter().copied().map(pos).collect(), stands: stands.iter().copied().map(pos).collect() },
                Sight::Nothing { why } => Seen::Nothing { why: why.clone() },
                Sight::Unknown => return,
            } },
            Up::Bye { bot, why, .. } => { self.reports.remove(bot); plan::Up::Bye { bot: bot.clone(), why: why.clone() } }
            _ => return,
        };
        self.boss.hear(up, now);
    }
    fn tick(&mut self, now: i64) -> Vec<Down> {
        let (out, _) = self.boss.tick(now);
        out.into_iter().map(|d| match d {
            plan::Down::Order(o) => Down::Order(Order { bot: o.bot, n: o.n, t: now, until: o.until, job: format!("w{}", o.task), act: match o.act {
                plan::Act::Halt => Act::Halt,
                plan::Act::Go { to, near, gently, out } => Act::Go { to: spot(to), near: near.max(0) as u32, gently, out: out.map(area) },
                plan::Act::Build { site, area: a, off } => { let (corner, sum) = self.corner(&site); Act::Build { file: site.name.clone(), corner, sum, area: area(a), off: off.into_iter().map(area).collect() } }
                plan::Act::Farm { area: a, seeds } => Act::Farm { area: area(a), seeds: seeds.map(|s| s.to_string()) },
                plan::Act::Fish { stand, water } => Act::Fish { stand: spot(stand), water: spot(water) },
                plan::Act::Take { chest, goods: g } => Act::Take { chest: spot(chest), goods: goods(&g) },
                plan::Act::Put { chest, keep } => Act::Put { chest: spot(chest), keep: goods(&keep) },
            } }),
            plan::Down::Look { bot, id, what } => Down::Look { bot, id, what: match what {
                G::Build { site, area: a } => { let (corner, sum) = self.corner(&site); Glance::Build { file: site.name.clone(), corner, sum, area: area(a) } }
                G::Crops { area: a } => Glance::Crops { area: area(a) },
                G::Water { area: a } => Glance::Water { area: area(a) },
            } },
        }).collect()
    }
}
