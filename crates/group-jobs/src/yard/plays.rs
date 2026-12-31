//! Set pieces: a world with something to do in it. Tests, timings and pictures all start from these.

use super::{Trouble, Wire, Yard, designs, world::*};
use crate::place::at;
use crate::plan::{Boss, From, Stage, build::*, farm::*, fish::*, words::*};
use crate::{Area, Pos};
use std::sync::Arc;

pub type Design = fn(Pos) -> Arc<Site>;
pub const CHEST_AT: Pos = at(8, 3, 6);
/// Nothing here takes longer than this unless it hangs.
pub const MOST: i64 = 30_000;
const HOUSE_AT: Pos = at(14, 3, 14);

/// A building site: the chest is about ten blocks from the building, with a fifth more in it than needed.
pub fn site(design: Design, bots: usize, seed: u64, wire: Wire) -> (Yard, Arc<Site>) {
    let s = design(HOUSE_AT);
    let far = s.area.max;
    let mut w = World::flat(far.x + 12, far.y + 10, far.z + 12, seed);
    // As the bill says and a fifth more, in two chests side by side if one is too small.
    let mut goods: Vec<(String, u32)> = designs::bill(&s).iter().map(|(k, n)| (k.to_string(), n + n / 5 + 4)).collect();
    goods.push(("dirt".into(), 640));
    let list: Vec<(&str, u32)> = goods.iter().map(|(k, n)| (k.as_str(), *n)).collect();
    w.chest(CHEST_AT, &list);
    (Yard::new(w, bots, at(3, 3, 3), wire), s)
}
/// A field with everything ripe.
pub fn field(size: i32, bots: usize, seed: u64, wire: Wire, age: u8) -> (Yard, Area) {
    let soil = Area::new(at(10, 2, 10), at(9 + size, 2, 9 + size));
    let mut w = World::flat(size + 22, 9, size + 22, seed);
    w.field(soil, 0, |_| Some(age));
    w.chest(CHEST_AT, &[("wheat_seeds", 64)]);
    (Yard::new(w, bots, at(3, 3, 3), wire), soil.grow(0, 0, 1))
}
/// A pond of 24 by 16.
pub fn pond(bots: usize, seed: u64, wire: Wire, rods: u32) -> (Yard, Area) {
    let top = Area::new(at(12, 2, 12), at(35, 2, 27));
    let mut w = World::flat(48, 9, 40, seed);
    w.pond(top);
    w.chest(CHEST_AT, &[("fishing_rod", rods)]);
    (Yard::new(w, bots, at(3, 3, 3), wire), top)
}

pub fn over(y: &Yard, id: u32) -> bool { y.boss.stage(id).is_some_and(Stage::over) }
pub fn right(y: &Yard, s: &Site) -> bool { let g = super::way::Grid::new(s); let (n, e) = super::bot::Bot::compare(&y.world, &g, s.area); n.is_empty() && e.is_empty() }

/// The same with nothing in the chest: every bot has all that the building takes and half as much again.
pub fn stocked(design: impl Fn(Pos) -> Arc<Site>, bots: usize, seed: u64, wire: Wire) -> (Yard, Arc<Site>) {
    let s = design(HOUSE_AT);
    let far = s.area.max;
    let mut y = Yard::new(World::flat(far.x + 12, far.y + 10, far.z + 12, seed), bots, at(3, 3, 3), wire);
    for b in &mut y.bots { b.bag = designs::bill(&s).into_iter().map(|(k, n)| (k, n + n / 2 + 2)).chain([("dirt".into(), 32)]).collect(); }
    (y, s)
}
/// Several buildings in rows of four, and every bot has all that they take.
pub fn town(designs: &[&dyn Fn(Pos) -> Arc<Site>], bots: usize, seed: u64, wire: Wire) -> (Yard, Vec<Arc<Site>>) {
    let sites: Vec<Arc<Site>> = designs.iter().enumerate().map(|(i, d)| d(at(14 + 24 * (i as i32 % 4), 3, 14 + 24 * (i as i32 / 4)))).collect();
    let far = Area::round(sites.iter().map(|s| s.area.max)).expect("a building").max;
    let mut y = Yard::new(World::flat(far.x + 12, far.y + 10, far.z + 12, seed), bots, at(3, 3, 3), wire);
    let mut all = Goods::new();
    for s in &sites { for (k, n) in designs::bill(s) { *all.entry(k).or_default() += n + n / 2 + 2; } }
    for b in &mut y.bots { b.bag = all.clone().into_iter().chain([("dirt".into(), 64)]).collect(); }
    (y, sites)
}
/// What each of them does right now, in a letter: builds, fetches or puts away, walks out of the way, or has nothing to do.
pub fn letter(b: &super::bot::Bot) -> char { match b.doing() { "building" => if b.report.how == How::Going { 'b' } else { ',' }, "fetching" | "storing" => 'f', "making room" => 'w', _ => '.' } }

/// Ticks to build it, from the order to the last look, or None if it wasn't right in time.
pub fn build_time(design: Design, bots: usize, seed: u64, wire: Wire, cut: &Cut, trouble: Vec<(i64, Trouble)>) -> (Option<i64>, Yard, Arc<Site>) {
    let (mut y, s) = site(design, bots, seed, wire);
    y.watch = !cut.all;
    y.warm_up();
    y.trouble = trouble.into_iter().map(|(t, x)| (t + y.now, x)).collect();
    let id = y.boss.add("build", Build::new(s.clone(), cut.clone()), None).expect("not stopped");
    let t = y.run(MOST, |y| over(y, id)).filter(|_| right(&y, &s));
    (t, y, s)
}
pub fn farm_time(size: i32, bots: usize, seed: u64, wire: Wire, plot: i32, all: bool) -> (Option<i64>, Yard) {
    let (mut y, area) = field(size, bots, seed, wire, 7);
    y.watch = !all;
    y.warm_up();
    let id = y.boss.add("farm", Farm::new(Field { plot, all, ..Field::wheat(area, false) }), None).expect("not stopped");
    let t = y.run(MOST, |y| over(y, id));
    (t, y)
}
/// Catches in so many ticks.
pub fn fish_count(bots: usize, seed: u64, wire: Wire, ticks: i64) -> (usize, Yard) {
    let (mut y, area) = pond(bots, seed, wire, 64);
    y.warm_up();
    y.boss.add("fish", Fish::new(area, None), None).expect("not stopped");
    y.run(ticks, |_| false);
    (y.done(super::Did::Catch), y)
}

/// A cottage, a field and a pond in one place, with a chest between them. For the pictures and for trying everything at once.
pub struct Village { pub site: Arc<Site>, pub field: Area, pub pond: Area, pub view: Area }
pub fn village(bots: usize, seed: u64, wire: Wire) -> (Yard, Village) {
    let mut w = World::flat(46, 24, 42, seed);
    let site = designs::cottage(at(4, 3, 4));
    let soil = Area::new(at(24, 2, 4), at(41, 2, 21));
    // Ripe in part and still growing in part.
    let mut dice = super::dice::Dice::new(seed ^ 77);
    w.field(soil, 0, |p| Some(if p.z < 13 { 7 } else { dice.between(3, 6) as u8 }));
    let pond = Area::new(at(10, 2, 25), at(33, 2, 37));
    w.pond(pond);
    let mut goods: Vec<(String, u32)> = designs::bill(&site).iter().map(|(k, n)| (k.to_string(), n + n / 5 + 4)).collect();
    goods.extend([("dirt".into(), 640), ("wheat_seeds".into(), 64), ("fishing_rod".into(), 8)]);
    let list: Vec<(&str, u32)> = goods.iter().map(|(k, n)| (k.as_str(), *n)).collect();
    w.chest(at(20, 3, 20), &list);
    let view = Area::new(at(0, 0, 0), at(45, 20, 41));
    (Yard::new(w, bots, at(18, 3, 22), wire), Village { site, field: soil.grow(0, 0, 1), pond, view })
}
/// All three jobs, the build first.
pub fn all_three(v: &Village) -> impl Fn(&mut Boss) + 'static {
    let (site, field, pond) = (v.site.clone(), v.field, v.pond);
    move |b: &mut Boss| {
        b.add("build", Build::new(site.clone(), Cut::default()), None).expect("not stopped");
        b.add("farm", Farm::new(Field::wheat(field, true)), None).expect("not stopped");
        b.add("fish", Fish::new(pond, None), None).expect("not stopped");
    }
}
pub fn person() -> From { From::Person }
