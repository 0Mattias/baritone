//! Scouts: a job like the others, and what comes back from it. Everything that a bot tells of the land goes into one [`World`], also when
//! it isn't out as a scout, and what people made there is told as soon as enough of the land around it is known.

use crate::jobs::Shared;
use crate::{Fleet, Going, Weight, count, place::word};
use crate::goal::{Goal, Look, Who};
use scouts::area::Area;
use scouts::finds::{Find, What, finds, finds_between};
use scouts::job::{Order, Scouting, now, sighting};
use scouts::world::{At, World};
use std::collections::{BTreeMap, HashMap};
use std::path::PathBuf;
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};
use swarm_link::Up;
use swarm_planner::Bot;

/// Land is gone through in squares of this many chunks, with so many more around it that no village is cut in two.
const TILE: i32 = 16;
const AROUND: i32 = 9;
/// Ticks without anything new in a square before it is gone through.
const SETTLED: i64 = 100;
/// Two finds no further apart than this are the same one, seen better.
const SAME: f64 = 48.;
/// Less sure ones are on the list, and nobody is told out loud.
const LOUD: f64 = 0.7;
/// On the list for whoever shows it.
const MOST: usize = 200;
/// A player is told of again after this many ticks.
const AGAIN: i64 = 6000;
/// Ticks between two times that the list and the map are written.
const EVERY: i64 = 6000;
/// Where another player was is forgotten after so many days, unless somebody says otherwise.
pub const DAYS: u64 = 30;

pub type Scouted = Arc<Mutex<World>>;
pub(crate) fn open(w: &Scouted) -> MutexGuard<'_, World> { w.lock().unwrap_or_else(PoisonError::into_inner) }

#[derive(Default)]
pub(crate) struct Scouts {
    pub world: Scouted,
    /// Where the land of each server is kept. Without it everything is forgotten when this ends.
    pub folder: Option<PathBuf>,
    file: Option<PathBuf>,
    /// When the list and the map were last put beside it, and how much was known then.
    written: Option<(i64, u64)>,
    writing: Option<std::thread::JoinHandle<Result<(), String>>>,
    /// Sightings of other players are kept for so many days, or [`DAYS`].
    pub days: Option<u64>,
    /// The second at which old ones were last looked for.
    swept: u64,
    /// How many of the chunks that came were taken in, by dimension.
    upto: BTreeMap<String, usize>,
    /// When something new came last, by square.
    fresh: HashMap<(String, At), i64>,
    pub finds: BTreeMap<(String, At), Vec<Find>>,
    /// The best of them and players.
    pub list: Vec<Find>,
    told: Vec<(String, [i32; 3], What)>,
    met: BTreeMap<String, i64>,
    /// How each job stands.
    pub reports: BTreeMap<u32, Arc<Mutex<scouts::job::Report>>>,
    /// The dimension of a job, and what the list held when it began.
    pub jobs: BTreeMap<u32, String>,
}

fn tile(c: At) -> At { c.map(|v| v.div_euclid(TILE)) }
fn far(a: [i32; 3], b: [i32; 3]) -> f64 { ((a[0] - b[0]) as f64).hypot((a[2] - b[2]) as f64) }

impl Fleet {
    /// Keeps what was scouted in this folder, a file for every server, and goes on with what is there.
    pub fn with_scouted(mut self, folder: PathBuf) -> Fleet { self.scouts.folder = Some(folder); self }
    /// Where other players were is kept for so many days: 0 for not at all, `u64::MAX` for good.
    pub fn with_players_for(mut self, days: u64) -> Fleet { self.scouts.days = Some(days); self }
    /// The second from which on sightings of other players are kept.
    fn players_since(&self) -> u64 { match self.scouts.days.unwrap_or(DAYS) { 0 => u64::MAX, d => now().saturating_sub(d.saturating_mul(86400)) } }
    /// Forgets where other players were, in every server's file, and writes the lists and maps without them.
    pub fn forget_players(&mut self) -> Result<String, String> {
        let n = open(&self.scouts.world).forget(u64::MAX)?;
        self.scouts.met.clear();
        self.scouts.list.retain(|f| f.what != What::Player);
        self.write_without(u64::MAX, true);
        let here = match n { 0 => "nothing was kept of other players here".to_string(), 1 => "one sighting of another player here is forgotten".into(), n => format!("{n} sightings of other players here are forgotten") };
        Ok(match (&self.scouts.folder, &self.scouts.file) { (None, _) => here, (_, None) => "all sightings of other players in the folder are being taken out".into(), _ => format!("{here}. Every other server in the folder is cleared too, and the lists and maps are written without players") })
    }
    /// On its own, after whatever is still being written: takes older sightings out of the other files, and out of the list and the map beside this one.
    fn write_without(&mut self, before: u64, this: bool) {
        let (Some(folder), file, was) = (self.scouts.folder.clone(), self.scouts.file.clone(), self.scouts.writing.take()) else { return };
        if !folder.exists() { return; }
        self.scouts.writing = Some(std::thread::spawn(move || {
            let mut wrong: Vec<String> = was.and_then(|h| h.join().ok()).and_then(Result::err).into_iter().collect();
            if let Some(f) = &file && (this || scouts::map::names_beside(f, before)) { wrong.extend(scouts::map::write_anew(f).err()); }
            wrong.extend(scouts::world::forget_all(&folder, before, file.as_deref()).1);
            if wrong.is_empty() { Ok(()) } else { Err(wrong.join(". ")) }
        }));
    }
    /// Lets go of what is too old, in the open file first.
    fn sweep(&mut self) {
        let before = self.players_since();
        self.scouts.swept = now();
        let old = { let mut w = open(&self.scouts.world); if w.dims.values().any(|d| d.players.iter().any(|p| p.when < before)) { w.forget(before) } else { Ok(0) } };
        match old { Ok(n) => self.write_without(before, n > 0), Err(e) => self.say(Weight::Bad, format!("Old sightings of players can't be taken out: {e}")) }
    }
    /// All land that was ever told of. Don't hold on to it: the fleet waits.
    pub fn scouted(&self) -> Scouted { self.scouts.world.clone() }
    /// Where that is written down.
    pub fn scouted_file(&self) -> Option<PathBuf> { self.scouts.file.clone() }

    /// The first bot has said which server this is.
    pub(crate) fn scouted_here(&mut self, server: &str) {
        let Some(folder) = self.scouts.folder.clone().filter(|_| !server.is_empty()) else { return };
        let name: String = server.chars().map(|c| if c.is_ascii_alphanumeric() || c == '.' || c == '-' { c } else { '_' }).take(80).collect();
        let file = folder.join(format!("{}.jsonl", name.trim_matches('.')));
        if self.scouts.file.as_ref() == Some(&file) { return; }
        let w = std::fs::create_dir_all(&folder).map_err(|e| format!("{}: {e}", folder.display())).and_then(|()| World::open(&file, server));
        match w {
            Err(e) => self.say(Weight::Bad, format!("What the scouts see can't be written down: {e}")),
            Ok(w) => {
                let all: usize = w.dims.values().map(|d| d.cells.len()).sum();
                self.scouts.finds.clear();
                self.scouts.told.clear();
                self.scouts.fresh.clear();
                // What is known already is no news.
                for (dim, d) in &w.dims {
                    self.scouts.upto.insert(dim.clone(), d.came.len());
                    for f in finds(&w, dim).into_iter().filter(|f| f.what != What::Player) {
                        self.scouts.told.push((dim.clone(), f.at, f.what));
                        self.scouts.finds.entry((dim.clone(), tile([f.at[0] >> 4, f.at[2] >> 4]))).or_default().push(f);
                    }
                }
                *open(&self.scouts.world) = w;
                self.scouts.file = Some(file);
                if all > 0 { self.say(Weight::Plain, format!("{:.1} square kilometers of this server are known from before", all as f64 * 256e-6)); }
                self.sweep();
            }
        }
    }

    /// Takes in what a bot tells of the land. True when that is all there is to it.
    pub(crate) fn scouted_heard(&mut self, msg: &Up) -> bool {
        match msg {
            Up::Spied(s) => open(&self.scouts.world).spied(s, now()),
            Up::Met(m) => open(&self.scouts.world).met(m, now()),
            Up::Saw(s) if !self.known.contains_key(&s.other) => {
                let Some(dim) = self.known.get(&s.bot).and_then(|k| k.place.as_ref()).map(|p| p.dim.clone()) else { return false };
                let out = self.works.iter().any(|w| w.over.is_none() && matches!(w.goal, Goal::Scout { .. }) && w.shared.lock().crew.contains(&s.bot));
                // Only what a scout sees on its way is kept. Nobody else's bots are watched for that.
                if !out { return false; }
                if self.scouts.days != Some(0) { open(&self.scouts.world).player(&dim, sighting(s)); }
                let t = self.now.unwrap_or(0);
                if self.scouts.met.insert(s.other.clone(), t).is_none_or(|last| !(0..AGAIN).contains(&(t - last))) {
                    self.say(Weight::Good, format!("{} sees the player {} at {:.0} {:.0} {:.0}, and keeps away", s.bot, s.other, s.p[0], s.p[1], s.p[2]));
                }
                return false;
            }
            _ => return false,
        }
        true
    }

    /// Goes through a few squares of land in which nothing new came for a while. Called on every tick.
    pub(crate) fn scouted_step(&mut self, t: i64) {
        if t % 10 != 0 { return; }
        if self.scouts.writing.as_ref().is_some_and(|h| h.is_finished()) && let Some(Ok(Err(e))) = self.scouts.writing.take().map(|h| h.join()) { self.say(Weight::Bad, format!("What the scouts saw can't be written down: {e}")); }
        if t % 1200 == 0 && self.scouts.file.is_some() && now().saturating_sub(self.scouts.swept) > 3600 { self.sweep(); }
        let world = self.scouts.world.clone();
        let mut w = open(&world);
        if t % 200 == 0 { w.save(); }
        for (dim, d) in &w.dims {
            let from = self.scouts.upto.insert(dim.clone(), d.came.len()).unwrap_or(0);
            for c in d.came.get(from..).unwrap_or(&[]) { self.scouts.fresh.insert((dim.clone(), tile(*c)), t); }
        }
        // Nobody is out any more, so nothing more comes of what is half seen.
        let out = self.works.iter().any(|w| w.over.is_none() && matches!(w.goal, Goal::Scout { .. }) && w.shared.lock().crew.iter().any(|b| self.known.get(b).is_some_and(|k| k.gone.is_none() && k.state.as_ref().is_some_and(|s| s.gliding))));
        let mut ready: Vec<(String, At)> = self.scouts.fresh.iter().filter(|(_, at)| !(0..SETTLED).contains(&(t - **at))).map(|(k, _)| k.clone()).collect();
        ready.sort();
        ready.truncate(4);
        let mut said = vec![];
        for (dim, q) in ready {
            let Some(d) = w.dim(&dim) else { continue };
            let low = q.map(|v| v * TILE);
            let l: Vec<Find> = finds_between(&w, &dim, low.map(|v| v - AROUND), low.map(|v| v + TILE - 1 + AROUND)).into_iter().filter(|f| tile([f.at[0] >> 4, f.at[2] >> 4]) == q).collect();
            // Half of a village may look like a house that somebody built. What is over the edge of the known land waits, unless
            // there is something in it that the game never builds.
            let edge = |f: &Find| (f.low[0] >> 4) - 1..=(f.high[0] >> 4) + 1;
            let half = |f: &Find| edge(f).any(|x| ((f.low[2] >> 4) - 1..=(f.high[2] >> 4) + 1).any(|z| !d.cells.contains_key(&[x, z])));
            let mut waits = false;
            for f in l.iter().filter(|f| f.sure >= LOUD) {
                if self.scouts.told.iter().any(|(k, at, _)| *k == dim && far(*at, f.at) < SAME) { continue; }
                if out && !f.strong && half(f) { waits = true; continue; }
                self.scouts.told.push((dim.clone(), f.at, f.what));
                said.push(format!("{} found a {}", f.by, f.text()));
            }
            if waits { self.scouts.fresh.insert((dim.clone(), q), t); } else { self.scouts.fresh.remove(&(dim.clone(), q)); }
            if l.is_empty() { self.scouts.finds.remove(&(dim, q)); } else { self.scouts.finds.insert((dim, q), l); }
        }
        let l = self.list(&w);
        let news = w.news;
        drop(w);
        self.scouts.list = l;
        // For whoever looks in now and then, and in case this ends without a word.
        if self.scouts.written.is_none_or(|(at, n)| !(0..EVERY).contains(&(t - at)) && n != news) && news > 0 { self.scouts.written = Some((t, news)); self.scouted_write(None); }
        for s in said { self.say(Weight::Good, s); }
    }

    /// Best first, players too.
    fn list(&self, w: &World) -> Vec<Find> {
        let mut l: Vec<Find> = self.scouts.finds.values().flatten().cloned().collect();
        for d in w.dims.values() { l.extend(scouts::finds::people(d)); }
        l.sort_by(|a, b| b.worth().total_cmp(&a.worth()));
        l.truncate(MOST);
        l
    }

    /// A job of scouts is over: writes the list and the map beside the land, for whoever comes back later.
    pub(crate) fn scouted_over(&mut self, id: u32, how: Going) {
        let Some(dim) = self.scouts.jobs.remove(&id) else { return };
        if how == Going::Done { self.scouts.fresh.values_mut().for_each(|t| *t = i64::MIN / 2); }
        self.scouted_write(Some(dim));
    }
    /// Puts the list and the map beside the land, of this dimension or of the one that knows most.
    fn scouted_write(&mut self, dim: Option<String>) {
        let Some(f) = self.scouts.file.clone() else { return };
        let Some(dim) = ({ let mut w = open(&self.scouts.world); w.save(); dim.or_else(|| w.dims.iter().max_by_key(|d| d.1.cells.len()).map(|d| d.0.clone())) }) else { return };
        // On its own: reading it all again takes a while, and the bots in the air don't wait.
        if self.scouts.writing.as_ref().is_some_and(|h| !h.is_finished()) { return; }
        self.scouts.writing = Some(std::thread::spawn(move || scouts::map::write_beside(&f, &dim)));
    }
    /// Waits until the list and the map are written.
    pub fn scouted_done(&mut self) { if let Some(h) = self.scouts.writing.take() { if let Ok(Err(e)) = h.join() { eprintln!("{e}"); } } }

    /// The land that somebody means, once it is known where the bots are.
    fn land(&self, to: &Look, crew: &[String]) -> Result<Area, String> {
        let at: Vec<[f64; 2]> = crew.iter().filter_map(|b| self.known.get(b)?.state.as_ref()).map(|s| [s.p[0], s.p[2]]).collect();
        let mid = || [0, 1].map(|i| (at.iter().map(|p| p[i]).sum::<f64>() / at.len().max(1) as f64).round() as i32);
        let a = match *to {
            Look::Box(a, b) => Area::Box(a, b),
            Look::Round(m, r) => Area::Round(m, r),
            Look::Here(r) => Area::Round(mid(), r),
            Look::Way { way, far, wide } => { if far <= 0 || wide <= 0 { return Err("how far and how wide have to be more than nothing".into()); } Area::strip(mid(), way, far, wide) }
        };
        a.check()?;
        Ok(a)
    }

    pub(crate) fn scout(&mut self, who: &Who, to: &Look, again: bool, from: &str) -> Result<String, String> {
        let knows = |b: &Bot| b.knows("scout");
        // "3" means any three.
        let many = match &who.0[..] { [n] => n.parse::<usize>().ok(), _ => None };
        if many == Some(0) { return Err("nobody would go".into()); }
        let any = Who::all();
        let mut crew = self.resolve(if many.is_some() { &any } else { who }, false)?;
        let all = crew.len();
        crew.retain(|b| self.planner.bots.get(b).is_some_and(knows));
        if crew.is_empty() { return Err("none of them can scout. In each game: #set swarmScout true".into()); }
        let cant = if many.is_none() { all - crew.len() } else { 0 };
        crew.retain(|b| !self.walks(b) || many.is_none());
        if let Some(n) = many {
            // Those with nothing to do first, and of those the ones that can go furthest.
            let busy = |b: &String| self.works.iter().any(|w| w.over.is_none() && w.shared.lock().crew.contains(b));
            let wing = |b: &String| self.planner.bots.get(b).and_then(|b| b.state.as_ref()).map_or(0, |s| s.wing);
            crew.sort_by_key(|b| (busy(b), std::cmp::Reverse(wing(b)), b.clone()));
            crew.truncate(n);
            if crew.is_empty() { return Err("all of them are busy on foot".into()); }
        }
        let place = self.together(&crew)?;
        if place.as_ref().is_some_and(|p| p.roof) { return Err(format!("scouts need the open sky, and there is none in {}", place.map_or(String::new(), |p| word(&p.dim).to_string()))); }
        let dim = place.map_or_else(|| "minecraft:overworld".to_string(), |p| p.dim);
        let area = self.land(to, &crew)?;
        let short = many.filter(|n| *n > crew.len()).map(|n| format!(" There are no {n} that can.")).unwrap_or_default();
        let rest = if cant > 0 { format!(" {}: #set swarmScout true.", count(cant, "can't scout", "can't scout")) } else { String::new() };
        let n = crew.len();
        let chest = self.feet.as_ref().and_then(|f| { let m = area.middle(); f.chests.iter().min_by_key(|c| (c[0] as i64 - m[0] as i64).pow(2) + (c[2] as i64 - m[1] as i64).pow(2)).copied() });
        let s = Shared::new(self.free(crew.clone()));
        let mine = s.clone();
        let job = Scouting::new(Order { area, again, chest }, self.scouts.world.clone(), &dim, move || mine.lock().crew.iter().cloned().collect());
        let report = job.report.clone();
        let goal = Goal::Scout { who: if many.is_some() { Who(crew) } else { who.clone() }, to: match area { Area::Box(a, b) => Look::Box(a, b), Area::Round(m, r) => Look::Round(m, r) }, again };
        let id = self.start(goal, from, s, job);
        self.scouts.reports.insert(id, report);
        self.scouts.jobs.insert(id, dim);
        let [a, b] = area.chunks();
        let size = (b[0] - a[0] + 1) as f64 * (b[1] - a[1] + 1) as f64 * 256e-6 * if matches!(area, Area::Round(..)) { std::f64::consts::FRAC_PI_4 } else { 1. };
        Ok(format!("{} out over {size:.1} square kilometers: {area}.{short}{rest}", count(n, "goes", "go")))
    }
}
