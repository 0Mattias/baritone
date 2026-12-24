//! Reads what a building is made of, out of the files that Baritone reads too: `.schem` of versions 1 to 3 and `.litematic`.
//!
//! The planner only cuts a building into parts, so it needs to know where there are blocks and what they are called. The bots read
//! the same file by themselves, and what each part still needs comes from them.

use flate2::read::GzDecoder;
use std::collections::BTreeMap;
use std::io::Read;
use std::path::{Path, PathBuf};
use swarm_link::ground::Spot;

/// A file unpacked. A plan of a million blocks has a few megabytes.
const MOST_BYTES: u64 = 256 << 20;
/// Of blocks, with the air. A bot's order has room for as many.
const MOST_BLOCKS: i64 = 1 << 24;
const DEEPEST: u32 = 64;

/// Where Minecraft keeps them on this computer. Baritone looks there too, unless the game was started with another folder.
pub fn usual_folder() -> PathBuf {
    let of = |v: &str| std::env::var_os(v).map(PathBuf::from).unwrap_or_default();
    let game = if cfg!(target_os = "windows") { of("APPDATA").join(".minecraft") } else if cfg!(target_os = "macos") { of("HOME").join("Library/Application Support/minecraft") } else { of("HOME").join(".minecraft") };
    game.join("schematics")
}

/// Every block that isn't air, counted from the file's lowest corner, with the name of the item that makes it. And a sum of the
/// file, so that a bot can tell whether it has the same one.
pub fn read(folder: &Path, file: &str) -> Result<(BTreeMap<Spot, String>, String), String> {
    let kind = file.rsplit_once('.').map_or("", |e| e.1).to_ascii_lowercase();
    if !["schem", "litematic"].contains(&kind.as_str()) { return Err(format!("{file} has to be a .schem or a .litematic file")); }
    let packed = std::fs::read(folder.join(file)).map_err(|e| if e.kind() == std::io::ErrorKind::NotFound { format!("there is no {file} in {}", folder.display()) } else { format!("{file}: {e}") })?;
    let mut bytes = vec![];
    GzDecoder::new(&packed[..]).take(MOST_BYTES + 1).read_to_end(&mut bytes).map_err(|e| format!("{file} can't be unpacked: {e}"))?;
    if bytes.len() as u64 > MOST_BYTES { return Err(format!("{file} is too big")); }
    let plan = tag(&bytes).ok_or("it is cut off or broken").and_then(|t| if kind == "schem" { sponge(&t) } else { litematic(&t) }).map_err(|e| format!("{file} can't be read: {e}"))?;
    if plan.is_empty() { Err(format!("{file} has nothing but air in it")) } else { Ok((plan, sum(&packed))) }
}

/// CRC-32, as in the Java side.
fn sum(b: &[u8]) -> String { format!("{:08x}", !b.iter().fold(!0u32, |c, x| (0..8).fold(c ^ u32::from(*x), |c, _| if c & 1 == 1 { c >> 1 ^ 0xedb8_8320 } else { c >> 1 }))) }

/// What the files hold, as far as anybody here needs it.
#[derive(Debug)]
enum Tag { Number(i64), Text(String), Bytes(Vec<u8>), Longs(Vec<i64>), List(Vec<Tag>), Map(BTreeMap<String, Tag>), Other }
impl Tag {
    fn at(&self, k: &str) -> Option<&Tag> { if let Tag::Map(m) = self { m.get(k) } else { None } }
    fn number(&self, k: &str) -> Option<i64> { if let Some(Tag::Number(n)) = self.at(k) { Some(*n) } else { None } }
}

struct Reader<'a>(&'a [u8]);
impl<'a> Reader<'a> {
    fn bytes(&mut self, n: usize) -> Option<&'a [u8]> { let (a, b) = self.0.split_at_checked(n)?; self.0 = b; Some(a) }
    fn int(&mut self, n: usize) -> Option<i64> { let b = self.bytes(n)?; Some(b.iter().skip(1).fold(i64::from(b[0] as i8), |s, x| s << 8 | i64::from(*x))) }
    fn many(&mut self) -> Option<usize> { usize::try_from(self.int(4)?).ok() }
    fn text(&mut self) -> Option<String> { let n = self.int(2)? as u16; Some(String::from_utf8_lossy(self.bytes(n.into())?).into_owned()) }
    fn tag(&mut self, kind: u8, deep: u32) -> Option<Tag> {
        if deep > DEEPEST { return None; }
        Some(match kind {
            1 => Tag::Number(self.int(1)?),
            2 => Tag::Number(self.int(2)?),
            3 => Tag::Number(self.int(4)?),
            4 => Tag::Number(self.int(8)?),
            5 => { self.bytes(4)?; Tag::Other }
            6 => { self.bytes(8)?; Tag::Other }
            7 => { let n = self.many()?; Tag::Bytes(self.bytes(n)?.to_vec()) }
            8 => Tag::Text(self.text()?),
            9 => { let k = self.bytes(1)?[0]; let n = self.many().unwrap_or(0); let mut l = vec![]; if let size @ 1.. = [0, 1, 2, 4, 8, 4, 8].get(k as usize).copied().unwrap_or(0) { self.bytes(n.checked_mul(size)?)?; } else if k != 0 { for _ in 0..n { l.push(self.tag(k, deep + 1)?); } } Tag::List(l) }
            10 => { let mut m = BTreeMap::new(); loop { let k = self.bytes(1)?[0]; if k == 0 { break Tag::Map(m); } let name = self.text()?; let v = self.tag(k, deep + 1)?; m.insert(name, v); } }
            11 => { let n = self.many()?; self.bytes(n.checked_mul(4)?)?; Tag::Other }
            12 => { let n = self.many()?; Tag::Longs(self.bytes(n.checked_mul(8)?)?.chunks(8).map(|c| i64::from_be_bytes(c.try_into().unwrap_or_default())).collect()) }
            _ => return None,
        })
    }
}
fn tag(b: &[u8]) -> Option<Tag> { let mut r = Reader(b); if r.bytes(1)?[0] != 10 { return None; } r.text()?; r.tag(10, 0) }

fn sponge(t: &Tag) -> Result<BTreeMap<Spot, String>, &'static str> {
    if !t.at("Schematic").unwrap_or(t).number("Version").is_some_and(|v| (1..=3).contains(&v)) { return Err("it isn't version 1, 2 or 3"); }
    // Version 3 has all of it one level further down, and the blocks another one.
    let t = t.at("Schematic").unwrap_or(t);
    let side = |k| t.number(k).filter(|n| (1..=65_535).contains(n)).ok_or("it has no size");
    let (w, h, l) = (side("Width")?, side("Height")?, side("Length")?);
    if w * h * l > MOST_BLOCKS { return Err("it has more than 16 million blocks"); }
    let (from, data) = t.at("Blocks").map_or((t, "BlockData"), |b| (b, "Data"));
    let (Some(Tag::Map(palette)), Some(Tag::Bytes(data))) = (from.at("Palette"), from.at(data)) else { return Err("it has no blocks") };
    let names: BTreeMap<i64, Option<String>> = palette.iter().filter_map(|(k, v)| if let Tag::Number(n) = v { Some((*n, item(k))) } else { None }).collect();
    let mut out = BTreeMap::new();
    let mut bytes = data.iter();
    for i in 0..w * h * l {
        let (mut n, mut shift) = (0i64, 0);
        loop { let b = *bytes.next().ok_or("blocks are missing")?; n |= i64::from(b & 127) << shift; shift += 7; if b < 128 { break; } if shift > 28 { return Err("it is broken"); } }
        let name = names.get(&n).ok_or("a block has no name")?;
        if let Some(name) = name { out.insert([(i % w) as i32, (i / w / l) as i32, (i / w % l) as i32], name.clone()); }
    }
    Ok(out)
}

fn litematic(t: &Tag) -> Result<BTreeMap<Spot, String>, &'static str> {
    // Baritone reads no older ones.
    if t.number("Version").is_some_and(|v| v < 7) { return Err("it was saved for an older Minecraft than 1.21. Save it again with a newer Litematica"); }
    if t.number("Version") != Some(7) { return Err("Baritone knows version 7 only"); }
    let Some(Tag::Map(regions)) = t.at("Regions") else { return Err("it has no regions") };
    let three = |r: &Tag, k: &str| -> Result<[i64; 3], &'static str> { let v = r.at(k).ok_or("a region has no size")?; let n = |a| v.number(a).filter(|n| n.abs() <= 30_000_000).ok_or("a region has no size"); Ok([n("x")?, n("y")?, n("z")?]) };
    let mut all = vec![];
    let mut blocks = 0i64;
    for r in regions.values() {
        let (at, size) = (three(r, "Position")?, three(r, "Size")?);
        // A size below nought goes the other way from the position, which is part of it.
        let low: [i64; 3] = std::array::from_fn(|i| at[i].min(at[i] + size[i] + 1));
        let n = size.map(i64::abs);
        blocks = blocks.saturating_add(n[0].saturating_mul(n[1]).saturating_mul(n[2]));
        all.push((r, low, n));
    }
    if blocks > MOST_BLOCKS { return Err("it has more than 16 million blocks"); }
    let low: [i64; 3] = std::array::from_fn(|i| all.iter().map(|r| r.1[i]).min().unwrap_or(0));
    let mut out = BTreeMap::new();
    for (r, at, [w, h, l]) in all {
        let (Some(Tag::List(palette)), Some(Tag::Longs(data))) = (r.at("BlockStatePalette"), r.at("BlockStates")) else { return Err("a region has no blocks") };
        let names: Vec<Option<String>> = palette.iter().map(|p| if let Some(Tag::Text(n)) = p.at("Name") { item(n) } else { None }).collect();
        if names.is_empty() { return Err("a region has no blocks"); }
        let bits = (usize::BITS - (names.len() - 1).leading_zeros()).max(2) as i64;
        for i in 0..w * h * l {
            let (word, bit) = ((i * bits / 64) as usize, i * bits % 64);
            let mut n = *data.get(word).ok_or("blocks are missing")? as u64 >> bit;
            if bit + bits > 64 { n |= (*data.get(word + 1).ok_or("blocks are missing")? as u64) << (64 - bit); }
            let name = names.get((n & ((1 << bits) - 1)) as usize).ok_or("a block has no name")?;
            let p = [at[0] - low[0] + i % w, at[1] - low[1] + i / w / l, at[2] - low[2] + i / w % l].map(|v| i32::try_from(v).unwrap_or(i32::MAX));
            // Where regions overlap, one of them has the last word, and Baritone doesn't say which. A block is safer than air.
            if let Some(name) = name { out.insert(p, name.clone()); }
        }
    }
    Ok(out)
}

/// The name of the item for a block, as bots say it: without `minecraft:` and without its state. Nothing for air. A block that no
/// item makes keeps its name. Bots go by the game itself. This only has to know whether somebody carries something of use.
fn item(block: &str) -> Option<String> {
    let b = block.split('[').next().unwrap_or(block);
    let b = b.strip_prefix("minecraft:").unwrap_or(b);
    let b = match b {
        "air" | "cave_air" | "void_air" | "structure_void" => return None,
        "wall_torch" => "torch",
        "soul_wall_torch" => "soul_torch",
        "redstone_wall_torch" => "redstone_torch",
        "redstone_wire" => "redstone",
        "tripwire" => "string",
        "wheat" => "wheat_seeds",
        "carrots" => "carrot",
        "potatoes" => "potato",
        "beetroots" => "beetroot_seeds",
        "cocoa" => "cocoa_beans",
        _ => return Some(["_wall_sign", "_wall_hanging_sign", "_wall_banner", "_wall_head", "_wall_skull"].iter().find_map(|e| b.strip_suffix(e).map(|s| format!("{s}_{}", &e[6..]))).unwrap_or_else(|| b.into())),
    };
    Some(b.into())
}

#[cfg(test)]
pub(crate) mod tests {
    use super::*;

    /// gzip without packing anything, so that the tests need nothing to write files with.
    pub fn gzip(b: &[u8]) -> Vec<u8> {
        let mut o = vec![0x1f, 0x8b, 8, 0, 0, 0, 0, 0, 0, 255];
        let parts: Vec<&[u8]> = b.chunks(65_535).collect();
        for (i, c) in parts.iter().enumerate() { o.push(u8::from(i + 1 == parts.len())); o.extend((c.len() as u16).to_le_bytes()); o.extend((!(c.len() as u16)).to_le_bytes()); o.extend(*c); }
        let crc = !b.iter().fold(!0u32, |c, x| (0..8).fold(c ^ u32::from(*x), |c, _| if c & 1 == 1 { c >> 1 ^ 0xedb8_8320 } else { c >> 1 }));
        o.extend(crc.to_le_bytes()); o.extend((b.len() as u32).to_le_bytes()); o
    }
    #[derive(Default)]
    pub struct W(pub Vec<u8>);
    impl W {
        fn head(mut self, k: u8, name: &str) -> W { self.0.push(k); self.0.extend((name.len() as u16).to_be_bytes()); self.0.extend(name.as_bytes()); self }
        pub fn short(self, name: &str, v: i16) -> W { let mut s = self.head(2, name); s.0.extend(v.to_be_bytes()); s }
        pub fn int(self, name: &str, v: i32) -> W { let mut s = self.head(3, name); s.0.extend(v.to_be_bytes()); s }
        pub fn bytes(self, name: &str, v: &[u8]) -> W { let mut s = self.head(7, name); s.0.extend((v.len() as i32).to_be_bytes()); s.0.extend(v); s }
        fn longs(self, name: &str, v: &[i64]) -> W { let mut s = self.head(12, name); s.0.extend((v.len() as i32).to_be_bytes()); for x in v { s.0.extend(x.to_be_bytes()); } s }
        fn text(self, name: &str, v: &str) -> W { let mut s = self.head(8, name); s.0.extend((v.len() as u16).to_be_bytes()); s.0.extend(v.as_bytes()); s }
        pub fn map(self, name: &str, f: impl FnOnce(W) -> W) -> W { let mut s = f(self.head(10, name)); s.0.push(0); s }
        fn list(self, name: &str, v: &[&str]) -> W { let mut s = self.head(9, name); s.0.push(10); s.0.extend((v.len() as i32).to_be_bytes()); for x in v { s = s.text("Name", x).map("Properties", |w| w.text("facing", "north")); s.0.push(0); } s }
    }
    pub fn folder(name: &str, bytes: &[u8]) -> PathBuf {
        let d = std::env::temp_dir().join(format!("plans-{}-{name}", std::process::id()));
        std::fs::create_dir_all(&d).unwrap();
        std::fs::write(d.join(name), bytes).unwrap();
        d
    }
    /// A plan of planks, w by h by l, as a file of Sponge's second version.
    pub fn planks(w: i16, h: i16, l: i16) -> Vec<u8> {
        gzip(&W::default().map("Schematic", |s| s.int("Version", 2).short("Width", w).short("Height", h).short("Length", l).map("Palette", |p| p.int("minecraft:oak_planks", 0)).bytes("BlockData", &vec![0; w as usize * h as usize * l as usize])).0)
    }

    #[test] fn reads_every_schem() {
        // Two wide, two high, three long. 200 takes two bytes.
        let palette = |w: W| w.map("Palette", |p| p.int("minecraft:air", 0).int("minecraft:oak_stairs[facing=north,half=top]", 1).int("minecraft:oak_wall_sign[facing=west]", 200));
        let data = [1, 0, 0, 0, 0, 0xc8, 1, 0, 0, 0, 0, 0, 1];
        let size = |w: W| w.short("Width", 2).short("Height", 2).short("Length", 3);
        let two = W::default().map("Schematic", |w| palette(size(w.int("Version", 2))).bytes("BlockData", &data));
        let three = W::default().map("", |w| w.map("Schematic", |w| size(w.int("Version", 3)).map("Blocks", |w| palette(w).bytes("Data", &data))));
        let want = BTreeMap::from([([0, 0, 0], "oak_stairs".to_string()), ([1, 0, 2], "oak_sign".into()), ([1, 1, 2], "oak_stairs".into())]);
        for (name, w) in [("two.schem", two), ("three.schem", three)] { assert_eq!(read(&folder(name, &gzip(&w.0)), name).map(|r| r.0), Ok(want.clone()), "{name}"); }
    }

    #[test] fn reads_litematic() {
        // Five names take three bits, so the 22nd block is in two words. One region goes the other way from its position.
        let names = ["minecraft:air", "minecraft:stone", "minecraft:dirt", "minecraft:glass", "minecraft:water"];
        let ids: Vec<u64> = (0..24).map(|i| if i == 21 { 3 } else { u64::from(i == 0) }).collect();
        let mut data = [0u64; 2];
        for (i, n) in ids.iter().enumerate() { let b = i * 3; data[b / 64] |= n << (b % 64); if b % 64 > 61 { data[b / 64 + 1] |= n >> (64 - b % 64); } }
        let v = |w: W, k: &str, [x, y, z]: [i32; 3]| w.map(k, |w| w.int("x", x).int("y", y).int("z", z));
        let w = W::default().map("", |w| w.int("Version", 7).map("Regions", |w| w
            .map("a", |w| v(v(w, "Position", [5, 0, 0]), "Size", [2, 3, 4]).list("BlockStatePalette", &names).longs("BlockStates", &data.map(|d| d as i64)))
            .map("b", |w| v(v(w, "Position", [4, 1, 0]), "Size", [-2, 1, 1]).list("BlockStatePalette", &["minecraft:air", "minecraft:dirt"]).longs("BlockStates", &[0b0001]))));
        let want = BTreeMap::from([([2, 0, 0], "stone".to_string()), ([3, 2, 2], "glass".into()), ([0, 1, 0], "dirt".into())]);
        assert_eq!(read(&folder("a.litematic", &gzip(&w.0)), "a.litematic").map(|r| r.0), Ok(want));
        let old = W::default().map("", |w| w.int("Version", 6).map("Regions", |w| w));
        assert!(read(&folder("old.litematic", &gzip(&old.0)), "old.litematic").unwrap_err().contains("older Minecraft"));
        assert_eq!(sum(b"123456789"), "cbf43926");
    }

    #[test] fn says_what_is_wrong_with_a_file() {
        let good = planks(3, 3, 3);
        let other = gzip(&W::default().map("", |w| w.int("Version", 7)).0);
        let says = |name: &str, b: &[u8]| read(&folder(name, b), name).unwrap_err();
        assert!(says("a.schematic", &good).contains("has to be a .schem or a .litematic"));
        assert!(says("b.schem", b"hello").contains("can't be unpacked"));
        assert!(read(&folder("c.schem", &good), "d.schem").unwrap_err().contains("there is no d.schem in "));
        assert!(says("e.litematic", &other).contains("no regions"));
        let air = W::default().map("Schematic", |s| s.int("Version", 2).short("Width", 1).short("Height", 1).short("Length", 1).map("Palette", |p| p.int("minecraft:air", 0)).bytes("BlockData", &[0]));
        assert!(says("f.schem", &gzip(&air.0)).contains("nothing but air"));
        let huge = W::default().map("Schematic", |s| s.int("Version", 2).short("Width", 32_000).short("Height", 32_000).short("Length", 32_000).map("Palette", |p| p.int("minecraft:air", 0)).bytes("BlockData", &[0]));
        assert!(says("g.schem", &gzip(&huge.0)).contains("16 million"));
        // Cut off anywhere, or with any byte changed, it is refused or read, and nothing else happens.
        let raw = W::default().map("Schematic", |s| s.int("Version", 2).short("Width", 3).short("Height", 2).short("Length", 2).map("Palette", |p| p.int("minecraft:stone", 0)).bytes("BlockData", &[0; 12])).0;
        for i in 0..raw.len() {
            assert!(tag(&raw[..i]).is_none());
            for x in [0, 1, 127, 128, 255] { let mut r = raw.clone(); r[i] = x; if let Some(t) = tag(&r) { let _ = (sponge(&t), litematic(&t)); } }
        }
    }

    #[test] fn names_are_those_of_items() {
        for (b, i) in [("minecraft:wall_torch[facing=east]", "torch"), ("minecraft:oak_wall_hanging_sign", "oak_hanging_sign"), ("red_wall_banner", "red_banner"), ("minecraft:cobblestone_wall", "cobblestone_wall"), ("create:cogwheel", "create:cogwheel")] { assert_eq!(item(b).as_deref(), Some(i)); }
        assert_eq!(item("minecraft:cave_air"), None);
    }
}
