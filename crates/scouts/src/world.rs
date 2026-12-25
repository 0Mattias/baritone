//! What all scouts together know: every chunk that one of them was ever sent, as small as it gets, with who saw it and when. It is
//! written down line by line as it comes, in the words of the link, so that a file can be read again, joined with another one and
//! gone on with days later.

use serde::{Deserialize, Serialize};
use std::collections::{BTreeMap, HashMap};
use std::io::{BufRead, BufReader, Read, Write};
use std::path::{Path, PathBuf};
use swarm_link::Vec3;
use swarm_link::spy::{Chunk, Met, Spied, Thing};

pub type At = [i32; 2];

/// Some of one kind of block in a chunk, about at one height.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Part { pub kind: u16, pub n: u32, pub open: u32, /** In the world. */ pub low: [i32; 3], pub high: [i32; 3] }

#[derive(Clone, Debug)]
pub struct Cell { pub top: [u8; 32], pub parts: Vec<Part>, /** Somebody was here before: the server had it on its disk. Unknown where it doesn't say. */ pub old: Option<bool>, /** Seconds since 1970. */ pub when: u64, /** Of the server. */ pub t: i64, pub by: u16 }

/// Another player, at one moment.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct Sighting { pub other: String, pub at: Vec3, pub t: i64, pub when: u64, pub by: String, #[serde(default)] pub gliding: bool }

#[derive(Default)]
pub struct Dim {
    pub cells: HashMap<At, Cell>,
    pub things: BTreeMap<i64, (Thing, u64)>,
    pub players: Vec<Sighting>,
    /// All chunks in the order in which they came, again when they came again.
    pub came: Vec<At>,
}

#[derive(Default)]
pub struct World { pub dims: BTreeMap<String, Dim>, kinds: Vec<String>, numbers: HashMap<String, u16>, bots: Vec<String>, log: Option<std::io::BufWriter<std::fs::File>>, file: Option<PathBuf>, /** Tells others that the file is in use. */ held: Option<std::fs::File>, /** Counts up with everything new. */ pub news: u64 }

#[derive(Serialize, Deserialize)]
#[serde(tag = "k", rename_all = "lowercase")]
enum Line { Scouted { v: u32, #[serde(default)] server: String }, Spied { when: u64, #[serde(flatten)] of: Spied }, Met { when: u64, #[serde(flatten)] of: Met }, Player { dim: String, #[serde(flatten)] of: Sighting }, #[serde(other)] Unknown }

/// A player that hardly moved is only written down again after this many ticks, or when it is this far off.
const AGAIN: i64 = 100;
const FAR: f64 = 48.;

pub fn letters(s: &str) -> Option<Vec<u8>> {
    let (mut out, mut hold, mut bits) = (Vec::with_capacity(s.len() * 3 / 4), 0u32, 0);
    for c in s.bytes() {
        let v = match c { b'A'..=b'Z' => c - b'A', b'a'..=b'z' => c - b'a' + 26, b'0'..=b'9' => c - b'0' + 52, b'+' => 62, b'/' => 63, b'=' => break, _ => return None };
        hold = hold << 6 | v as u32;
        bits += 6;
        if bits >= 8 { bits -= 8; out.push((hold >> bits) as u8); hold &= (1 << bits) - 1; }
    }
    Some(out)
}

/// Everybody who has a file open holds a small one beside it, and only who has that alone may write the file anew.
fn hold(path: &Path, alone: bool) -> Result<std::fs::File, String> {
    let f = std::fs::OpenOptions::new().create(true).write(true).truncate(false).open(path.with_extension("lock")).map_err(|e| format!("{}: {e}", path.display()))?;
    match if alone { f.try_lock() } else { f.lock_shared().map_err(std::fs::TryLockError::Error) } {
        Err(std::fs::TryLockError::WouldBlock) => Err(format!("{} is in use. Type forget players in the controller that has it open", path.display())),
        // Some disks know nothing of that.
        _ => Ok(f),
    }
}

/// Takes the sightings of other players from before that second out of a file that nobody has open. Every other line stays as it is.
pub fn forget_in(path: &Path, before: u64) -> Result<usize, String> {
    #[derive(Deserialize)]
    struct Said { k: String, #[serde(default)] when: u64 }
    let bad = |e: std::io::Error| format!("{}: {e}", path.display());
    // One that broke off in the middle has a name in it and no time any more, so it goes too.
    let goes = |l: &[u8]| {
        let has = |w: &[u8]| l.windows(w.len()).any(|x| x == w);
        match serde_json::from_slice::<Said>(l) { Ok(s) => s.k == "player" && s.when < before, Err(_) => has(b"\"player\"") }
    };
    let lines = || std::fs::File::open(path).map(|f| BufReader::new(f).split(b'\n')).map_err(bad);
    let mut n = 0;
    for l in lines()? { if goes(&l.map_err(bad)?) { n += 1; } }
    if n == 0 { return Ok(0); }
    let _held = hold(path, true)?;
    let part = path.with_extension("jsonl.part");
    let write = || -> std::io::Result<()> {
        let mut f = std::io::BufWriter::new(std::fs::File::create(&part)?);
        for l in BufReader::new(std::fs::File::open(path)?).split(b'\n') { let l = l?; if !goes(&l) { f.write_all(&l)?; f.write_all(b"\n")?; } }
        f.into_inner().map_err(|e| e.into_error())?.sync_all()?;
        std::fs::rename(&part, path)
    };
    write().map_err(|e| { let _ = std::fs::remove_file(&part); bad(e) })?;
    Ok(n)
}

/// The same for every file of land in a folder but this one, with the lists and maps beside them. Says how many went, and what went wrong.
pub fn forget_all(folder: &Path, before: u64, but: Option<&Path>) -> (usize, Vec<String>) {
    let (mut n, mut wrong) = (0, vec![]);
    let l = match std::fs::read_dir(folder) { Ok(l) => l, Err(e) => return (0, vec![format!("{}: {e}", folder.display())]) };
    for f in l.flatten().map(|f| f.path()).filter(|f| f.extension().is_some_and(|e| e == "jsonl") && Some(f.as_path()) != but && is_land(f)) {
        match forget_in(&f, before).and_then(|k| { n += k; if k > 0 || crate::map::names_beside(&f, before) { crate::map::write_anew(&f) } else { Ok(()) } }) { Ok(()) => {} Err(e) => wrong.push(e) }
    }
    (n, wrong)
}
/// Whether a file is one of ours, and not something else that ends in jsonl.
fn is_land(f: &Path) -> bool {
    let mut l = vec![];
    std::fs::File::open(f).is_ok_and(|f| BufReader::new(f.take(4096)).read_until(b'\n', &mut l).is_ok()) && matches!(serde_json::from_slice::<Line>(&l), Ok(Line::Scouted { .. }))
}

impl World {
    /// Goes on with a file, or begins one.
    pub fn open(path: &Path, server: &str) -> Result<World, String> {
        let bad = |e: std::io::Error| format!("{}: {e}", path.display());
        let mut w = World { file: Some(path.into()), held: hold(path, false).ok(), ..World::default() };
        // An empty one is left by whoever was stopped before the first line was written. Without that line nobody would know it for one of ours.
        let new = !path.exists() || std::fs::metadata(path).is_ok_and(|m| m.len() == 0);
        if !new { w.read(BufReader::new(std::fs::File::open(path).map_err(bad)?)).map_err(bad)?; }
        // Whoever broke off in the middle of a line leaves its end to be written.
        let torn = !new && std::fs::File::open(path).and_then(|mut f| { use std::io::{Seek, SeekFrom}; let mut b = [b'\n']; if f.seek(SeekFrom::End(0))? > 0 { f.seek(SeekFrom::End(-1))?; f.read_exact(&mut b)?; } Ok(b[0] != b'\n') }).map_err(bad)?;
        let mut f = std::io::BufWriter::new(std::fs::OpenOptions::new().create(true).append(true).open(path).map_err(bad)?);
        if torn { writeln!(f).map_err(bad)?; }
        if new { writeln!(f, "{}", serde_json::to_string(&Line::Scouted { v: 1, server: server.into() }).unwrap_or_default()).map_err(bad)?; }
        w.log = Some(f);
        Ok(w)
    }
    /// Reads what another file or an earlier day has. A line that can't be read, such as the last one after a crash, is skipped.
    pub fn read(&mut self, from: impl BufRead) -> std::io::Result<()> {
        for l in from.split(b'\n') {
            let l = l?;
            match serde_json::from_slice::<Line>(&l) {
                Ok(Line::Spied { when, of }) => self.spied(&of, when),
                Ok(Line::Met { when, of }) => self.met(&of, when),
                Ok(Line::Player { dim, of }) => self.player(&dim, of),
                _ => {}
            }
        }
        Ok(())
    }
    /// Lets go of every sighting of another player from before that second, here and in the file. Says how many there were.
    pub fn forget(&mut self, before: u64) -> Result<usize, String> {
        self.save();
        let here: usize = self.dims.values().map(|d| d.players.iter().filter(|p| p.when < before).count()).sum();
        let mut there = 0;
        if let Some(path) = self.file.clone() {
            (self.log, self.held) = (None, None);
            let done = forget_in(&path, before);
            self.held = hold(&path, false).ok();
            self.log = std::fs::OpenOptions::new().append(true).open(&path).ok().map(std::io::BufWriter::new);
            there = done?;
            if self.log.is_none() { return Err(format!("{} can't be gone on with", path.display())); }
        }
        for d in self.dims.values_mut() { d.players.retain(|p| p.when >= before); }
        if here + there > 0 { self.news += 1; }
        Ok(here.max(there))
    }
    fn write(&mut self, l: &Line) { if let Some(f) = &mut self.log && writeln!(f, "{}", serde_json::to_string(l).unwrap_or_default()).is_err() { self.log = None; } }
    pub fn save(&mut self) { if let Some(f) = &mut self.log { let _ = f.flush(); } }

    pub fn kind(&self, k: u16) -> &str { &self.kinds[k as usize] }
    pub fn bot(&self, b: u16) -> &str { &self.bots[b as usize] }
    pub fn bot_name(&self, b: u16) -> String { self.bots.get(b as usize).cloned().unwrap_or_default() }
    fn number(&mut self, k: &str) -> u16 { if let Some(n) = self.numbers.get(k) { return *n; } let n = self.kinds.len().min(u16::MAX as usize) as u16; if (n as usize) == self.kinds.len() { self.kinds.push(k.into()); } self.numbers.insert(k.into(), n); n }

    pub fn spied(&mut self, s: &Spied, when: u64) {
        let by = self.bots.iter().position(|b| *b == s.bot).unwrap_or_else(|| { self.bots.push(s.bot.clone()); self.bots.len() - 1 }) as u16;
        for c in &s.of {
            let Some(cell) = self.cell(c, s.t, when, by) else { continue };
            let d = self.dims.entry(s.dim.clone()).or_default();
            // Our own scouts leave old land behind them. So the first word on that counts.
            let old = d.cells.get(&c.at).map_or(cell.old, |b| b.old);
            d.cells.insert(c.at, Cell { old, ..cell });
            d.came.push(c.at);
        }
        self.news += 1;
        if self.log.is_some() { self.write(&Line::Spied { when, of: s.clone() }); }
    }
    fn cell(&mut self, c: &Chunk, t: i64, when: u64, by: u16) -> Option<Cell> {
        if c.at.iter().any(|v| v.unsigned_abs() > 1_900_000) { return None; }
        let mut top = [0; 32];
        top.copy_from_slice(letters(&c.top).filter(|b| b.len() == 32)?.as_slice());
        let mut parts = vec![];
        for (k, v) in &c.has {
            let kind = self.number(k);
            for p in v.chunks_exact(8) {
                let at = |i: usize| [c.at[0] * 16 + (p[i] & 15), p[i + 1], c.at[1] * 16 + (p[i + 2] & 15)];
                parts.push(Part { kind, n: p[0].max(0) as u32, open: p[1].max(0) as u32, low: at(2), high: at(5) });
            }
        }
        // Two sections are the least that says anything: one alone may be in order by chance.
        let old = c.age.and_then(|[d, n]| if n > 0 { Some(false) } else if d >= 2 { Some(true) } else { None });
        Some(Cell { top, parts, old, when, t, by })
    }
    pub fn met(&mut self, m: &Met, when: u64) {
        let d = self.dims.entry(m.dim.clone()).or_default();
        for t in &m.of { d.things.insert(t.id, (t.clone(), when)); }
        self.news += 1;
        if self.log.is_some() { self.write(&Line::Met { when, of: m.clone() }); }
    }
    pub fn player(&mut self, dim: &str, s: Sighting) {
        let d = self.dims.entry(dim.into()).or_default();
        if d.players.iter().rev().find(|p| p.other == s.other).is_some_and(|p| (0..AGAIN).contains(&(s.t - p.t)) && (p.at[0] - s.at[0]).hypot(p.at[2] - s.at[2]) < FAR) { return; }
        d.players.push(s.clone());
        self.news += 1;
        if self.log.is_some() { self.write(&Line::Player { dim: dim.into(), of: s }); }
    }
    pub fn dim(&self, dim: &str) -> Option<&Dim> { self.dims.get(dim) }
}

#[cfg(test)]
mod tests {
    use super::*;
    pub fn spied(x: i32, has: &[(&str, [i32; 8])]) -> Spied { Spied { bot: "a".into(), t: 5, dim: "d".into(), of: vec![Chunk { at: [x, -2], top: "B0oBRAdJAUYHRwdIAUMHRwFCAUMHRwdDAUIHRwdHB0U=".into(), age: Some([0, 9]), has: has.iter().map(|(k, v)| (k.to_string(), v.to_vec())).collect() }] } }

    #[test]
    fn a_file_brings_everything_back_and_goes_on() {
        let f = std::env::temp_dir().join(format!("scouted-{}.jsonl", std::process::id()));
        let _ = std::fs::remove_file(&f);
        let mut w = World::open(&f, "here").unwrap();
        w.spied(&spied(3, &[("chest", [2, 1, 1, 64, 2, 3, 65, 4])]), 100);
        w.met(&Met { bot: "a".into(), t: 6, dim: "d".into(), of: vec![Thing { id: 7, what: "oak_boat".into(), at: [1, 2, 3] }] }, 101);
        let p = Sighting { other: "X".into(), at: [1., 2., 3.], t: 6, when: 102, by: "a".into(), gliding: false };
        w.player("d", p.clone());
        w.player("d", Sighting { t: 9, ..p.clone() });
        w.save();
        drop(w);
        // The computer went off in the middle of a line.
        std::fs::OpenOptions::new().append(true).open(&f).unwrap().write_all(b"{\"k\":\"spied\",\"wh").unwrap();
        let w = World::open(&f, "here").unwrap();
        let d = w.dim("d").unwrap();
        let c = &d.cells[&[3, -2]];
        assert_eq!((c.when, c.old, c.top[1], c.parts.len(), w.kind(c.parts[0].kind)), (100, Some(false), 74, 1, "chest"));
        assert_eq!(c.parts[0].low, [49, 64, -30]);
        assert_eq!((d.things.len(), d.players.len()), (1, 1));
        let _ = std::fs::remove_file(&f);
    }
    #[test]
    fn players_are_forgotten_and_nothing_else_is() {
        let dir = std::env::temp_dir().join(format!("scouted-forget-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        let (f, g) = (dir.join("a.jsonl"), dir.join("b.jsonl"));
        let p = |other: &str, when| Sighting { other: other.into(), at: [1., 2., 3.], t: when as i64 * 20, when, by: "a".into(), gliding: false };
        for f in [&f, &g] {
            let mut w = World::open(f, "here").unwrap();
            w.spied(&spied(3, &[("player_head", [2, 1, 1, 64, 2, 3, 65, 4])]), 100);
            w.player("d", p("Old", 100));
            w.player("d", p("New", 900));
        }
        // Lines that nobody here knows stay, a torn one with a name goes.
        std::fs::OpenOptions::new().append(true).open(&f).unwrap().write_all(b"{\"k\":\"ground\",\"x\":1}\n{\"k\":\"player\",\"other\":\"To").unwrap();
        crate::map::write_beside(&g, "d").unwrap();
        let read = |f: &Path| std::fs::read_to_string(f).unwrap();
        assert!(read(&g.with_extension("finds.txt")).contains("Old") && read(&g.with_extension("finds.json")).contains("Old"));
        let mut w = World::open(&f, "here").unwrap();
        // Nobody else writes it anew under our hands.
        assert!(forget_in(&f, 500).unwrap_err().contains("in use"));
        assert_eq!(w.forget(500), Ok(2));
        assert_eq!((w.dims["d"].players.len(), w.dims["d"].cells.len()), (1, 1));
        // And it goes on being written.
        w.player("d", p("Later", 990));
        w.save();
        let s = read(&f);
        assert!(!s.contains("Old") && !s.contains("\"To") && s.contains("New") && s.contains("Later") && s.contains("ground") && s.contains("player_head"), "{s}");
        // All others in the folder, with their lists.
        std::fs::write(dir.join("else.jsonl"), "{\"k\":\"player\",\"when\":1}\n").unwrap();
        assert_eq!(forget_all(&dir, 500, Some(&f)), (1, vec![]));
        for e in ["jsonl", "finds.txt", "finds.json"] { let s = read(&g.with_extension(e)); assert!(!s.contains("Old") && s.contains("New"), "{e}: {s}"); }
        assert!(read(&dir.join("else.jsonl")).contains("player"));
        assert_eq!(w.forget(u64::MAX), Ok(2));
        assert_eq!(forget_all(&dir, u64::MAX, Some(&f)), (1, vec![]));
        for f in std::fs::read_dir(&dir).unwrap().flatten().filter(|f| f.file_name() != "else.jsonl") { let s = std::fs::read(f.path()).unwrap(); assert!(!["Old", "New", "Later"].iter().any(|n| s.windows(n.len()).any(|x| x == n.as_bytes())), "{:?}", f.path()); }
        drop(w);
        assert_eq!(World::open(&f, "here").unwrap().dims["d"].cells.len(), 1);
        let _ = std::fs::remove_dir_all(&dir);
    }
    #[test]
    fn a_file_that_was_empty_is_cleared_too() {
        let dir = std::env::temp_dir().join(format!("scouted-empty-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        let f = dir.join("a.jsonl");
        // Stopped by force in the first seconds: the file is there, and nothing in it.
        std::fs::write(&f, "").unwrap();
        let mut w = World::open(&f, "here").unwrap();
        w.player("d", Sighting { other: "X".into(), at: [1., 2., 3.], t: 6, when: 102, by: "a".into(), gliding: false });
        drop(w);
        assert_eq!(forget_all(&dir, u64::MAX, None), (1, vec![]));
        assert!(!std::fs::read_to_string(&f).unwrap().contains("\"X\""));
        let _ = std::fs::remove_dir_all(&dir);
    }
    #[test]
    fn nonsense_is_left_out() {
        let mut w = World::default();
        let mut s = spied(1, &[("x", [1; 8])]);
        s.of[0].top = "??".into();
        w.spied(&s, 1);
        assert!(w.dims.get("d").is_none_or(|d| d.cells.is_empty()));
        w.spied(&Spied { of: vec![Chunk { at: [i32::MAX, 0], ..Default::default() }], ..Default::default() }, 1);
        w.spied(&spied(2, &[]), 1);
        assert_eq!(w.dims["d"].came, [[2, -2]]);
    }
}
