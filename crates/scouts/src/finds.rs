//! Out of what the scouts counted: which places people made. The game builds a lot by itself, so everything near each other is taken
//! together first, then what belongs to a village, a mine or a temple is explained away with it, and only what is left over counts.
//!
//! `nature.json` says which blocks the game's own structures are made of. It was counted in worlds that nobody ever played in.

use crate::world::{At, Dim, World};
use serde::Serialize;
use std::collections::{BTreeMap, BTreeSet, HashMap};
use std::sync::OnceLock;

/// Boxes with no more than this between them are one place, in blocks to the side and up.
const NEAR: i32 = 10;
const NEAR_UP: i32 = 8;
/// The same for what is left over, which is scattered more.
const SPREAD: i32 = 34;
const SPREAD_UP: i32 = 24;
/// Less sure than this isn't worth telling.
pub const LEAST: f64 = 0.3;

#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Hash, Serialize)]
#[serde(rename_all = "lowercase")]
pub enum What { Player, Base, Storage, Portal, Road, Farm, Machine, Building, Tower, Animals, Traces }
impl What {
    pub fn name(self) -> &'static str { match self { What::Player => "player", What::Base => "base", What::Storage => "storage", What::Portal => "portal", What::Road => "road", What::Farm => "farm", What::Machine => "machine", What::Building => "building", What::Tower => "tower", What::Animals => "animals", What::Traces => "traces" } }
}

#[derive(Clone, Debug, Serialize)]
pub struct Find {
    pub what: What,
    /// From 0 to 1.
    pub sure: f64,
    /// In one word: `sure`, `likely` or `maybe`.
    pub word: &'static str,
    pub at: [i32; 3],
    pub low: [i32; 3],
    pub high: [i32; 3],
    /// Blocks that people must have put there, as far as they were told.
    pub blocks: u32,
    /// What speaks for it most, first.
    pub why: Vec<String>,
    /// The game's own structures that it is in.
    pub within: Vec<String>,
    /// Nothing of it is under the open sky.
    pub hidden: bool,
    /// There is something in it that the game hardly ever builds.
    #[serde(skip)]
    pub strong: bool,
    /// Seconds since 1970, when it was seen last.
    pub when: u64,
    pub by: String,
}
impl Find {
    /// Best first: what somebody would want to look at.
    pub fn worth(&self) -> f64 {
        let kind = match self.what { What::Player => 3., What::Base | What::Storage => 2., What::Portal | What::Machine => 1.6, What::Farm | What::Building | What::Animals => 1.3, What::Road => 1.2, _ => 0.8 };
        self.sure * self.sure * kind * (1. + (self.blocks as f64).max(1.).log10() * 0.35)
    }
    pub fn text(&self) -> String {
        let within = if self.within.is_empty() { String::new() } else { format!(", in a {}", self.within.join(" and a ").replace('_', " ")) };
        format!("{} {} at {} {} {}{}{}: {}", self.word, self.what.name(), self.at[0], self.at[1], self.at[2], if self.hidden { ", below the ground" } else { "" }, within, self.why.join(", "))
    }
}
pub fn word(p: f64) -> &'static str { if p >= 0.93 { "sure" } else if p >= 0.7 { "likely" } else { "maybe" } }

fn nature() -> &'static BTreeMap<String, BTreeSet<String>> {
    static N: OnceLock<BTreeMap<String, BTreeSet<String>>> = OnceLock::new();
    N.get_or_init(|| serde_json::from_str(include_str!("nature.json")).expect("made by nature.py"))
}

/// Whether the game uses this kind anywhere in what it builds.
fn built(k: &str) -> bool {
    static N: OnceLock<BTreeSet<String>> = OnceLock::new();
    N.get_or_init(|| nature().values().flatten().cloned().collect()).contains(k)
}

/// How much one block of a kind says that people were there, alone in the wild. 1 is about two chances in three.
fn weight(k: &str, n: u32, y: i32) -> f64 {
    if let Some(t) = k.strip_prefix("+tower ") { return if ["dirt", "cobblestone", "netherrack", "cobbled_deepslate"].contains(&t) || t.contains("planks") { 1.6 } else if t == "grass_block" || t == "podzol" || t.contains("log") { 0.05 } else { 0.15 }; }
    if k.starts_with("+shaft") { return 0.; }
    if let Some(t) = k.strip_prefix('!') {
        return match t { "chest_minecart" | "villager" | "zombie_villager" | "painting" => 0., "armor_stand" => 1., "item_frame" | "glow_item_frame" | "leash_knot" | "end_crystal" => 2., _ if t.starts_with("named") => 2.5, _ if t.starts_with("tame") => 1.4, _ => 1.2 };
    }
    const STRONG: [&str; 34] = ["shulker_box", "concrete", "beacon", "ender_chest", "hopper", "observer", "piston", "enchanting_table", "anvil", "nether_portal", "respawn_anchor", "lodestone", "banner", "powered_rail", "detector_rail", "activator_rail", "slime_block", "honey", "conduit", "netherite", "diamond_block", "emerald_block", "iron_block", "note_block", "jukebox", "quartz_b", "quartz_p", "quartz_s", "smooth_quartz", "purpur", "end_rod", "comparator", "end_stone_brick", "daylight_detector"];
    match k {
        // Lava that meets water makes these by itself.
        "obsidian" => if n >= 10 && y > 40 { 1.1 } else if y > 40 { 0.4 } else { 0.03 / n as f64 },
        "cobblestone" => if n >= 12 { 0.7 } else { 0.25 },
        "stone_slab" | "bone_block" | "spawner" => 0.1,
        "mossy_cobblestone" => 0.1,
        // The game buries single ones at the shore.
        "chest" => if n == 1 { 0.55 } else { 1.1 },
        // Left behind by whoever only walked through.
        "torch" | "wall_torch" => 1.,
        "farmland" => 1.,
        "cobweb" => 0.3,
        _ if STRONG.iter().any(|s| k.contains(s)) => 2.2,
        _ => 1.1,
    }
}

#[derive(Clone, Debug)]
struct Piece { kind: String, n: u32, open: u32, low: [i32; 3], high: [i32; 3], when: u64, by: u16 }

/// Puts together what is near each other.
fn groups(p: &[Piece], side: i32, up: i32) -> Vec<Vec<usize>> {
    let mut root: Vec<usize> = (0..p.len()).collect();
    fn find(r: &mut [usize], mut i: usize) -> usize { while r[i] != i { r[i] = r[r[i]]; i = r[i]; } i }
    let mut cells: HashMap<At, Vec<usize>> = HashMap::new();
    let size = side.max(16) + 16;
    for (i, q) in p.iter().enumerate() { cells.entry([q.low[0].div_euclid(size), q.low[2].div_euclid(size)]).or_default().push(i); }
    for (i, q) in p.iter().enumerate() {
        let c = [q.low[0].div_euclid(size), q.low[2].div_euclid(size)];
        for x in -1..=1 { for z in -1..=1 { for j in cells.get(&[c[0] + x, c[1] + z]).into_iter().flatten() {
            if *j <= i { continue; }
            let o = &p[*j];
            let gap = |a: usize| (o.low[a] - q.high[a]).max(q.low[a] - o.high[a]);
            if gap(0) <= side && gap(2) <= side && gap(1) <= up { let (a, b) = (find(&mut root, i), find(&mut root, *j)); root[a] = b; }
        } } }
    }
    let mut out: BTreeMap<usize, Vec<usize>> = BTreeMap::new();
    for i in 0..p.len() { let r = find(&mut root, i); out.entry(r).or_default().push(i); }
    out.into_values().collect()
}

/// What one place has of each kind.
struct Sum<'a> { of: BTreeMap<&'a str, u32>, /** Nothing of it is under the open sky. */ hidden: bool, low: [i32; 3], high: [i32; 3], chunks: BTreeSet<At>, wet: f64 }
impl Sum<'_> {
    fn has(&self, k: &str) -> bool { self.of.contains_key(k) }
    fn any(&self, k: &[&str]) -> bool { k.iter().any(|k| self.has(k)) }
    fn like(&self, k: &str) -> bool { self.of.keys().any(|o| o.contains(k)) }
    fn n(&self, k: &str) -> u32 { self.of.get(k).copied().unwrap_or(0) }
}

/// Which of the game's own structures are in there. Each needs something that hardly anything else has.
fn within(s: &Sum) -> Vec<&'static str> {
    let mut out = vec![];
    let mut add = |yes: bool, name: &'static str| if yes { out.push(name); };
    // Often only a crumb of one is near enough, and then all of it is what such a structure is made of.
    let only = |n: &str| nature().get(n).is_some_and(|v| s.of.keys().all(|k| v.contains(*k)));
    let wood = s.any(&["oak_planks", "oak_fence", "dark_oak_planks", "dark_oak_fence"]);
    add(wood && s.any(&["cobweb", "rail"]) || s.n("cobweb") >= 4 && s.has("spawner") || s.low[1] < 45 && s.high[1] < 50 && s.any(&["oak_fence", "dark_oak_fence"]) && s.any(&["oak_planks", "dark_oak_planks"]) && s.of.len() <= 5 || s.hidden && s.high[1] < 60 && !s.any(&["chest", "wall_torch", "cobblestone"]) && only("mineshaft"), "mineshaft");
    add(s.any(&["trial_spawner", "vault"]) || s.like("waxed_") && s.high[1] < 20 || s.like("tuff_bricks") && s.high[1] < 45, "trial_chambers");
    add(s.like("deepslate_tile") && s.high[1] < 10, "ancient_city");
    add(s.any(&["dark_prismarine", "prismarine_bricks"]) && s.has("prismarine") || s.has("wet_sponge"), "monument");
    let street = s.n("dirt_path") >= 8 && s.chunks.len() >= 6 || s.has("bell");
    add(street || s.n("smooth_sandstone") > 40 && s.any(&["hay_block", "bell", "farmland"]), "village");
    add(s.has("crying_obsidian") || s.has("obsidian") && (s.has("gold_block") || s.any(&["mossy_stone_brick_slab", "mossy_stone_brick_stairs", "stone_brick_slab"])) && only("ruined_portal"), "ruined_portal");
    add(s.has("spawner") && s.has("mossy_cobblestone") && s.has("cobblestone") || s.hidden && s.has("mossy_cobblestone") && only("dungeon"), "dungeon");
    add(s.has("bone_block"), "fossil");
    add(s.wet > 0.02 && s.high[1] < 70 && s.any(&["suspicious_gravel", "suspicious_sand"]) && s.any(&["mossy_stone_bricks", "cracked_stone_bricks", "cut_sandstone"]) || s.wet > 0.02 && s.high[1] < 66 && s.has("cut_sandstone") && s.has("polished_granite") && only("ocean_ruin") || s.wet > 0.2 && (s.has("suspicious_gravel") || s.has("suspicious_sand") || s.any(&["mossy_stone_bricks", "cracked_stone_bricks"])) && s.high[1] < 66 || s.wet > 0.05 && s.high[1] < 66 && !s.has("chest") && only("ocean_ruin"), "ocean_ruin");
    add(s.any(&["mud_bricks", "packed_mud"]) && s.like("suspicious") || s.like("suspicious_gravel") && s.wet < 0.2 || s.any(&["mud_bricks", "mud_brick_slab"]) && only("trail_ruins"), "trail_ruins");
    let lumber = |w: &str| s.has(&format!("{w}_planks")) && [ "stairs", "fence", "slab", "trapdoor" ].iter().filter(|k| s.has(&format!("{w}_{k}"))).count() >= 2;
    add(s.wet > 0.05 && !s.any(&["torch", "wall_torch", "crafting_table", "furnace", "glass_pane", "glass"]) && ["oak", "spruce", "birch", "jungle", "dark_oak"].iter().any(|w| lumber(w)) && s.of.len() <= 16 || s.wet > 0.05 && s.high[1] < 72 && !s.has("chest") && only("shipwreck"), "shipwreck");
    add(s.any(&["end_portal_frame", "infested_stone_bricks", "infested_mossy_stone_bricks"]) && s.high[1] < 60, "stronghold");
    add(s.has("chiseled_sandstone") && s.has("cut_sandstone") && (s.has("tnt") || s.has("suspicious_sand") || s.has("stone_pressure_plate") || s.has("blue_terracotta")) || s.has("cut_sandstone") && s.any(&["sandstone_stairs", "chiseled_sandstone"]) && only("desert_pyramid"), "desert_pyramid");
    add(s.has("sandstone_slab") && s.of.len() <= 3, "desert_well");
    add(s.has("mossy_cobblestone") && s.has("cobblestone") && (s.any(&["tripwire_hook", "tripwire"]) || s.has("cobblestone_stairs") && s.has("lever")) || s.n("mossy_cobblestone") >= 60 && s.has("cobblestone") && only("jungle_pyramid"), "jungle_pyramid");
    add(s.has("potted_red_mushroom") || s.has("spruce_planks") && s.any(&["cauldron", "water_cauldron"]) && s.has("crafting_table") && s.of.len() <= 9, "swamp_hut");
    add(s.has("dark_oak_planks") && s.has("birch_planks") && s.any(&["cobblestone_wall", "white_banner", "white_wall_banner"]) && !s.has("red_carpet") || s.has("white_wool") && s.any(&["dark_oak_fence", "oak_fence"]) && only("pillager_outpost"), "pillager_outpost");
    add(s.n("dark_oak_planks") > 600 && s.n("cobblestone") > 200 && s.has("birch_planks"), "mansion");
    add(s.like("infested") && s.any(&["brewing_stand", "iron_bars"]) || s.has("red_carpet") && s.has("white_carpet") && s.of.len() <= 9 || s.has("light_gray_carpet") && s.any(&["white_carpet", "furnace", "redstone_torch"]) && only("igloo"), "igloo");
    add(s.has("nether_bricks") && s.any(&["nether_brick_fence", "nether_brick_stairs"]), "fortress");
    add(s.any(&["gilded_blackstone", "polished_blackstone_bricks"]) && s.like("blackstone"), "bastion_remnant");
    add(s.has("purpur_block") && s.any(&["end_stone_bricks", "purpur_pillar"]), "end_city");
    out
}

/// Somewhere that people made something. Best first.
pub fn finds(w: &World, dim: &str) -> Vec<Find> { w.dim(dim).map_or_else(Vec::new, |d| { let mut l = in_dim(w, d, None); l.extend(people(d)); l.sort_by(|a, b| b.worth().total_cmp(&a.worth())); l }) }
/// The same for a part of it, without players: from the first to the last chunk each way.
pub fn finds_between(w: &World, dim: &str, low: At, high: At) -> Vec<Find> { w.dim(dim).map_or_else(Vec::new, |d| in_dim(w, d, Some([low, high]))) }

fn in_dim(w: &World, d: &Dim, part: Option<[At; 2]>) -> Vec<Find> {
    let mut p: Vec<Piece> = vec![];
    let cells: Vec<&crate::world::Cell> = match part { None => d.cells.values().collect(), Some([a, b]) => (a[0]..=b[0]).flat_map(|x| (a[1]..=b[1]).filter_map(move |z| d.cells.get(&[x, z]))).collect() };
    let there = |at: [i32; 3]| part.is_none_or(|[a, b]| (a[0]..=b[0]).contains(&(at[0] >> 4)) && (a[1]..=b[1]).contains(&(at[2] >> 4)));
    for c in cells { for q in &c.parts { let kind = w.kind(q.kind); if !kind.starts_with("+shaft") { p.push(Piece { kind: kind.into(), n: q.n, open: q.open, low: q.low, high: q.high, when: c.when, by: c.by }); } } }
    for (t, when) in d.things.values().filter(|t| there(t.0.at)) { p.push(Piece { kind: format!("!{}", t.what), n: 1, open: 1, low: t.at, high: t.at, when: *when, by: 0 }); }
    // Always the same answer, however they came.
    p.sort_by(|a, b| (a.low, &a.kind).cmp(&(b.low, &b.kind)));
    let mut rest: Vec<(Piece, Vec<&'static str>)> = vec![];
    for g in groups(&p, NEAR, NEAR_UP) { for (i, inside) in explain(d, &p, g) { rest.push((p[i].clone(), inside)); } }
    let left: Vec<Piece> = rest.iter().map(|r| r.0.clone()).collect();
    let mut out = vec![];
    for g in groups(&left, SPREAD, SPREAD_UP) {
        // Crumbs of one structure may only be enough to tell once they are put together.
        let mut inside: BTreeSet<&str> = g.iter().flat_map(|i| rest[*i].1.iter().copied()).collect();
        let g: Vec<usize> = explain(d, &left, g).into_iter().map(|(i, more)| { inside.extend(more); i }).collect();
        if g.is_empty() { continue; }
        let s = sum(d, g.iter().map(|i| &left[*i]));
        inside.remove("fossil");
        if let Some(f) = judge(w, &s, g.iter().map(|i| &left[*i]).collect(), inside) { out.push(f); }
    }
    out.sort_by(|a, b| b.worth().total_cmp(&a.worth()));
    out
}

/// What isn't explained by the game's own structures, each with those that are there. Once one is explained away, another may show.
fn explain(d: &Dim, p: &[Piece], mut g: Vec<usize>) -> Vec<(usize, Vec<&'static str>)> {
    let mut all: Vec<&'static str> = vec![];
    for _ in 0..4 {
        let new: Vec<&'static str> = within(&sum(d, g.iter().map(|i| &p[*i]))).into_iter().filter(|n| !all.contains(n)).collect();
        if new.is_empty() { break; }
        // What stands right beside one, but isn't what such a structure is made of, stays.
        let known: Vec<&BTreeSet<String>> = new.iter().filter_map(|n| nature().get(*n)).collect();
        g.retain(|i| p[*i].kind.starts_with(['+', '!']) || !known.iter().any(|k| k.contains(&p[*i].kind)));
        all.extend(new);
        if g.is_empty() { break; }
    }
    g.into_iter().map(|i| (i, all.clone())).collect()
}

fn sum<'a>(d: &Dim, p: impl Iterator<Item = &'a Piece>) -> Sum<'a> {
    let mut s = Sum { of: BTreeMap::new(), hidden: true, low: [i32::MAX; 3], high: [i32::MIN; 3], chunks: BTreeSet::new(), wet: 0. };
    for q in p {
        *s.of.entry(q.kind.as_str()).or_insert(0) += q.n;
        s.hidden &= q.open == 0;
        for i in 0..3 { s.low[i] = s.low[i].min(q.low[i]); s.high[i] = s.high[i].max(q.high[i]); }
        s.chunks.insert([q.low[0] >> 4, q.low[2] >> 4]);
    }
    let (mut wet, mut all) = (0, 0);
    let around: BTreeSet<At> = if s.chunks.len() > 60 { s.chunks.clone() } else { s.chunks.iter().flat_map(|c| (0..9).map(move |i| [c[0] + i % 3 - 1, c[1] + i / 3 - 1])).collect() };
    for c in &around { if let Some(c) = d.cells.get(c) { for i in 0..16 { all += 1; if c.top[i * 2] == 12 { wet += 1; } } } }
    s.wet = wet as f64 / all.max(1) as f64;
    s
}

fn judge(w: &World, s: &Sum, p: Vec<&Piece>, inside: BTreeSet<&str>) -> Option<Find> {
    let y = (s.low[1] + s.high[1]) / 2;
    let mut why: Vec<(f64, String)> = vec![];
    for (k, n) in &s.of {
        let one = if *k == "chest" && s.hidden { 0.4 } else { 1. } * weight(k, *n, y) * (if weight(k, *n, y) >= 2. { 1. } else { 0.55 } + 0.22 * (*n as f64).log2()).min(1.6);
        // The game's structures may hold a few blocks that weren't counted, because they are rare.
        let one = if inside.is_empty() || one >= 2. || !built(k) { one } else { one * 0.45 };
        if one > 0. { why.push((one, if *n == 1 { k.trim_start_matches(['+', '!']).to_string() } else { format!("{n} {}", k.trim_start_matches(['+', '!'])) }.replace('_', " "))); }
    }
    why.sort_by(|a, b| b.0.total_cmp(&a.0));
    let all: f64 = why.iter().map(|x| x.0).sum();
    let sure = 1. - (-all).exp();
    if sure < LEAST { return None; }
    let blocks: u32 = p.iter().map(|q| if q.kind.starts_with(['+', '!']) { 0 } else { q.n }).sum();
    let what = what(s, blocks, &p);
    let mid = middle(&p);
    let inside_none = inside.is_empty();
    let last = p.iter().max_by_key(|q| q.when)?;
    Some(Find { what, sure, word: word(sure), at: mid, low: s.low, high: s.high, blocks, why: why.into_iter().take(5).map(|x| x.1).collect(), within: inside.into_iter().map(Into::into).collect(), hidden: p.iter().all(|q| q.open == 0), strong: inside_none && s.of.iter().any(|(k, n)| weight(k, *n, y) >= 2.), when: last.when, by: w.bot_name(last.by) })
}

/// Where most of it is.
fn middle(p: &[&Piece]) -> [i32; 3] {
    let mut m = [0f64; 3];
    let mut n = 0.;
    for q in p { let k = (q.n as f64).sqrt(); n += k; for (i, m) in m.iter_mut().enumerate() { *m += k * (q.low[i] + q.high[i]) as f64 / 2.; } }
    m.map(|v| (v / n.max(1e-9)).round() as i32)
}

fn what(s: &Sum, blocks: u32, p: &[&Piece]) -> What {
    let count = |f: &dyn Fn(&str) -> bool| -> u32 { s.of.iter().filter(|(k, _)| f(k)).map(|(_, n)| *n).sum() };
    let boxes = count(&|k| k == "chest" || k == "barrel" || k == "trapped_chest");
    let lives = s.any(&["crafting_table", "furnace", "blast_furnace", "smoker", "enchanting_table", "brewing_stand"]) || count(&|k| k.ends_with("_bed")) > 0;
    let crops = count(&|k| ["farmland", "wheat", "carrots", "potatoes", "beetroots", "melon_stem", "pumpkin_stem", "nether_wart"].contains(&k));
    let wires = count(&|k| k.contains("redstone") || k.contains("piston") || ["observer", "hopper", "repeater", "comparator", "dispenser", "dropper"].contains(&k));
    if s.like("shulker_box") || boxes >= 8 { return if lives && blocks > 150 { What::Base } else { What::Storage }; }
    if s.has("nether_portal") && blocks < 80 { return What::Portal; }
    if let Some(l) = long(s, p) && l && !lives { return What::Road; }
    if lives && (boxes > 0 || blocks >= 30) { return What::Base; }
    if s.has("nether_portal") || !lives && (8..=20).contains(&s.n("obsidian")) && blocks <= 30 { return What::Portal; }
    if wires >= 6 { return What::Machine; }
    if crops >= 12 && crops * 4 > blocks { return What::Farm; }
    if blocks == 0 { return if s.of.keys().any(|k| k.starts_with("!tame") || k.starts_with("!named")) { What::Animals } else if s.of.keys().any(|k| k.starts_with('+')) { What::Tower } else { What::Traces }; }
    if blocks >= 40 || boxes >= 2 { What::Building } else if s.of.keys().any(|k| k.starts_with("+tower")) { What::Tower } else { What::Traces }
}

/// Whether it is much longer than wide, as a road is. Nothing when it is too small to say.
fn long(s: &Sum, p: &[&Piece]) -> Option<bool> {
    if s.chunks.len() < 5 { return None; }
    let c: Vec<[f64; 2]> = p.iter().map(|q| [(q.low[0] + q.high[0]) as f64 / 2., (q.low[2] + q.high[2]) as f64 / 2.]).collect();
    let n = c.len() as f64;
    let m = [0, 1].map(|i| c.iter().map(|q| q[i]).sum::<f64>() / n);
    let (mut a, mut b, mut e) = (0., 0., 0.);
    for q in &c { let d = [q[0] - m[0], q[1] - m[1]]; a += d[0] * d[0]; b += d[1] * d[1]; e += d[0] * d[1]; }
    let (t, r) = ((a + b) / 2., (((a - b) / 2.).powi(2) + e * e).sqrt());
    Some((t + r).sqrt() > 5. * (t - r).max(n * 4.).sqrt() && ((t + r) / n).sqrt() * 3.4 > 64.)
}

/// Players that were seen, each where it was seen last, and once for every hour.
pub fn people(d: &Dim) -> Vec<Find> {
    let mut last: BTreeMap<(&str, u64), Vec<&crate::world::Sighting>> = BTreeMap::new();
    for s in &d.players { last.entry((&s.other, s.when / 3600)).or_default().push(s); }
    last.into_values().filter_map(|l| {
        let s = l.last()?;
        let at = s.at.map(|v| v.floor() as i32);
        let b = l.iter().map(|s| s.at.map(|v| v.floor() as i32)).fold((at, at), |(a, b), p| ([0, 1, 2].map(|i| a[i].min(p[i])), [0, 1, 2].map(|i| b[i].max(p[i]))));
        Some(Find { what: What::Player, sure: 1., word: "sure", at, low: b.0, high: b.1, blocks: 0, why: vec![s.other.clone(), if s.gliding { "flying".into() } else { "on foot".into() }], within: vec![], hidden: false, strong: true, when: s.when, by: s.by.clone() })
    }).collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::world::Sighting;
    use swarm_link::spy::{Chunk, Spied};

    fn world(has: &[([i32; 2], &[(&str, [i32; 8])])]) -> World {
        let mut w = World::default();
        let of = has.iter().map(|(at, h)| Chunk { at: *at, top: "B0oBRAdJAUYHRwdIAUMHRwFCAUMHRwdDAUIHRwdHB0U=".into(), age: None, has: h.iter().map(|(k, v)| (k.to_string(), v.to_vec())).collect() }).collect();
        w.spied(&Spied { bot: "a".into(), t: 5, dim: "d".into(), of }, 100);
        w
    }
    const DUNGEON: &[(&str, [i32; 8])] = &[("spawner", [1, 0, 5, -20, 5, 5, -20, 5]), ("mossy_cobblestone", [30, 0, 1, -21, 1, 9, -17, 9]), ("cobblestone", [70, 0, 1, -21, 1, 9, -17, 9]), ("chest", [2, 0, 2, -20, 2, 3, -20, 8])];

    #[test]
    fn the_games_own_dungeon_is_no_find_and_a_box_in_it_is() {
        assert!(finds(&world(&[([0, 0], DUNGEON)]), "d").is_empty());
        let more: Vec<(&str, [i32; 8])> = DUNGEON.iter().copied().chain([("purple_shulker_box", [1, 0, 4, -20, 4, 4, -20, 4])]).collect();
        let f = finds(&world(&[([0, 0], &more)]), "d");
        assert_eq!((f.len(), f[0].what, &f[0].within[..]), (1, What::Storage, &["dungeon".to_string()][..]));
        assert!(f[0].hidden && f[0].sure > 0.6, "{f:?}");
    }
    #[test]
    fn a_hut_is_one_find_and_a_mine_far_below_another_thing() {
        let hut: &[(&str, [i32; 8])] = &[("oak_planks", [60, 30, 2, 64, 2, 8, 67, 8]), ("crafting_table", [1, 0, 3, 64, 3, 3, 64, 3]), ("furnace", [1, 0, 4, 64, 3, 4, 64, 3]), ("red_bed", [2, 0, 5, 64, 5, 5, 64, 6]), ("chest", [1, 0, 6, 64, 3, 6, 64, 3])];
        let mine: &[(&str, [i32; 8])] = &[("oak_planks", [30, 0, 0, 10, 0, 15, 14, 15]), ("rail", [9, 0, 0, 10, 5, 15, 10, 5]), ("cobweb", [3, 0, 2, 11, 2, 4, 12, 4])];
        let both: Vec<(&str, [i32; 8])> = hut.iter().copied().collect();
        let w = world(&[([0, 0], &both), ([1, 0], mine)]);
        let f = finds(&w, "d");
        assert_eq!(f.len(), 1, "{f:?}");
        assert!(f[0].what == What::Base && f[0].word == "sure" && f[0].low[1] == 64, "{f:?}");
        assert!(f[0].text().contains("sure base at"), "{}", f[0].text());
    }
    #[test]
    fn a_road_is_a_road() {
        let bits: Vec<([i32; 2], &[(&str, [i32; 8])])> = (0..12).map(|x| ([x, 0], &[("stone_bricks", [48, 48, 0, 70, 4, 15, 70, 6])] as &[(&str, [i32; 8])])).collect();
        let f = finds(&world(&bits), "d");
        assert_eq!((f.len(), f[0].what), (1, What::Road));
    }
    #[test]
    fn a_player_is_told_with_the_last_place() {
        let mut w = World::default();
        for i in 0..5 { w.player("d", Sighting { other: "X".into(), at: [i as f64 * 60., 70., 0.], t: i * 40, when: 7200 + i as u64, by: "a".into(), gliding: true }); }
        let f = finds(&w, "d");
        assert_eq!((f.len(), f[0].at), (1, [240, 70, 0]));
    }
}
