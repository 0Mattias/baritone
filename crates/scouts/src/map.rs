//! The land as a picture: a pixel for each 4 by 4 columns, in the colors of a map in the game, with light from the north-west.
//! What nobody has seen stays dark.

use crate::finds::{Find, What};
use crate::world::{At, Dim};
use flate2::{Compression, Crc, write::ZlibEncoder};
use std::io::Write;

const COLORS: [u32; 62] = [
    0, 0x7fb238, 0xf7e9a3, 0xc7c7c7, 0xff0000, 0xa0a0ff, 0xa7a7a7, 0x007c00, 0xffffff, 0xa4a8b8, 0x976d4d, 0x707070, 0x4040ff, 0x8f7748, 0xfffcf5, 0xd87f33, 0xb24cd8, 0x6699d8, 0xe5e533, 0x7fcc19, 0xf27fa5, 0x4c4c4c, 0x999999, 0x4c7f99, 0x7f3fb2,
    0x334cb2, 0x664c33, 0x667f33, 0x993333, 0x191919, 0xfaee4d, 0x5cdbd5, 0x4a80ff, 0x00d93a, 0x815631, 0x700200, 0xd1b1a1, 0x9f5224, 0x95576c, 0x706c8a, 0xba8524, 0x677535, 0xa04d4e, 0x392923, 0x876b62, 0x575c5c, 0x7a4958, 0x4c3e5c, 0x4c3223, 0x4c522a, 0x8e3c2e, 0x251610,
    0xbd3031, 0x943f61, 0x5c191d, 0x167e86, 0x3a8e8c, 0x562c3e, 0x14b485, 0x646464, 0xd8af93, 0x7fa796,
];
/// Water as deep as the sea, which the game itself makes darker as well.
const WATER: usize = 12;
const UNSEEN: [u8; 3] = [14, 15, 18];

pub struct Picture { pub wide: usize, pub high: usize, pub px: Vec<[u8; 3]>, /** The block in the upper left corner. */ pub corner: [i32; 2], /** Blocks for each pixel. */ pub blocks: f64 }

/// Which chunks to draw: those that were seen, and those of an area.
pub fn frame(d: &Dim, also: Option<[At; 2]>) -> Option<[At; 2]> {
    let mut f = also;
    for c in d.cells.keys() { let (a, b) = f.map_or((*c, *c), |f| (f[0], f[1])); f = Some([[a[0].min(c[0]), a[1].min(c[1])], [b[0].max(c[0]), b[1].max(c[1])]]); }
    f
}

/// `age` tints land where somebody was before. `until` leaves out what came later, for a film.
pub fn draw(d: &Dim, frame: [At; 2], scale: usize, age: bool, until: Option<i64>) -> Picture {
    let [a, b] = frame;
    let (w, h) = (((b[0] - a[0] + 1) * 4) as usize, ((b[1] - a[1] + 1) * 4) as usize);
    let cell = |c: At| d.cells.get(&c).filter(|x| until.is_none_or(|t| x.t <= t));
    let mut px = vec![UNSEEN; w * h];
    let height = |x: i32, z: i32| cell([x >> 2, z >> 2]).map(|c| c.top[((z & 3) * 4 + (x & 3)) as usize * 2 + 1] as i32);
    for cx in a[0]..=b[0] { for cz in a[1]..=b[1] {
        let Some(c) = cell([cx, cz]) else { continue };
        for i in 0..16 {
            let (x, z) = (cx * 4 + i as i32 % 4, cz * 4 + i as i32 / 4);
            let (color, y) = (c.top[i * 2] as usize, c.top[i * 2 + 1] as i32);
            let k = COLORS.get(color).copied().unwrap_or(0);
            let mut rgb = [k >> 16 & 255, k >> 8 & 255, k & 255].map(|v| v as f64);
            if color == WATER { rgb = [44., 74., 148.]; }
            let slope = (y - height(x - 1, z).unwrap_or(y)) + (y - height(x, z - 1).unwrap_or(y));
            let light = if color == WATER { 1. } else { (0.86 + slope as f64 * 0.045).clamp(0.52, 1.16) + (y - 64) as f64 * 0.0006 };
            if age && c.old == Some(true) { rgb = [rgb[0] * 0.55 + 255. * 0.45, rgb[1] * 0.55 + 150. * 0.45, rgb[2] * 0.55]; }
            px[((z - a[1] * 4) as usize) * w + (x - a[0] * 4) as usize] = rgb.map(|v| (v * light).clamp(0., 255.) as u8);
        }
    } }
    let s = scale.max(1);
    let mut big = vec![UNSEEN; w * s * h * s];
    for y in 0..h * s { for x in 0..w * s { big[y * w * s + x] = px[y / s * w + x / s]; } }
    Picture { wide: w * s, high: h * s, px: big, corner: [a[0] * 16, a[1] * 16], blocks: 4. / s as f64 }
}

const DIGITS: [[u8; 7]; 10] = [[14, 17, 19, 21, 25, 17, 14], [4, 12, 4, 4, 4, 4, 14], [14, 17, 1, 2, 4, 8, 31], [31, 2, 4, 2, 1, 17, 14], [2, 6, 10, 18, 31, 2, 2], [31, 16, 30, 1, 1, 17, 14], [6, 8, 16, 30, 17, 17, 14], [31, 1, 2, 4, 8, 8, 8], [14, 17, 17, 14, 17, 17, 14], [14, 17, 17, 15, 1, 2, 12]];

/// The list of finds and the map with them, beside the file that has the land: `X.finds.txt`, `X.finds.json` and `X.png`.
pub fn write_beside(file: &std::path::Path, dim: &str) -> Result<(), String> {
    let bad = |e: std::io::Error| format!("{}: {e}", file.display());
    let mut w = crate::world::World::default();
    w.read(std::io::BufReader::new(std::fs::File::open(file).map_err(bad)?)).map_err(bad)?;
    let l = crate::finds::finds(&w, dim);
    let Some(d) = w.dim(dim) else { return Ok(()) };
    let text: String = l.iter().enumerate().map(|(i, f)| format!("{:3}. {}\n", i + 1, f.text())).collect();
    // First beside it and then in one go, so that nobody ever opens half of one.
    let put = |end: &str, b: &[u8]| { let (to, part) = (file.with_extension(end), file.with_extension(format!("{end}.part"))); std::fs::write(&part, b).and_then(|()| std::fs::rename(&part, &to)).map_err(bad) };
    put("finds.txt", format!("{:.1} square kilometers seen, {} finds, best first\n\n{text}", d.cells.len() as f64 * 256e-6, l.len()).as_bytes())?;
    put("finds.json", &serde_json::to_vec(&l).map_err(|e| e.to_string())?)?;
    if let Some(f) = frame(d, None) { let mut p = draw(d, f, 1, false, None); p.mark(&l); put("png", &p.png())?; }
    Ok(())
}
/// Whether the list beside a file still tells of players from before that second.
pub fn names_beside(file: &std::path::Path, before: u64) -> bool {
    std::fs::read(file.with_extension("finds.json")).ok().and_then(|b| serde_json::from_slice::<Vec<serde_json::Value>>(&b).ok()).is_some_and(|l| l.iter().any(|f| f["what"] == "player" && f["when"].as_u64().is_none_or(|w| w < before)))
}
/// Takes the list and the map away and writes them again out of the file, of the dimension that it knows most of.
pub fn write_anew(file: &std::path::Path) -> Result<(), String> {
    let beside = ["finds.txt", "finds.json", "png"];
    let was = beside.iter().any(|e| file.with_extension(e).exists());
    for e in beside { for e in [e.to_string(), format!("{e}.part")] { let f = file.with_extension(e); if f.exists() { std::fs::remove_file(&f).map_err(|e| format!("{}: {e}", f.display()))?; } } }
    if !was { return Ok(()); }
    let mut w = crate::world::World::default();
    w.read(std::io::BufReader::new(std::fs::File::open(file).map_err(|e| format!("{}: {e}", file.display()))?)).map_err(|e| format!("{}: {e}", file.display()))?;
    match w.dims.iter().max_by_key(|d| d.1.cells.len()).map(|d| d.0.clone()) { Some(dim) => write_beside(file, &dim), None => Ok(()) }
}
pub fn color(w: What) -> [u8; 3] {
    match w { What::Player => [255, 70, 70], What::Base | What::Storage => [255, 196, 64], What::Portal => [196, 120, 255], What::Road => [120, 220, 255], What::Farm | What::Animals => [140, 235, 120], What::Machine => [255, 130, 90], _ => [235, 235, 235] }
}

impl Picture {
    fn dot(&mut self, x: i32, y: i32, c: [u8; 3]) { if x >= 0 && y >= 0 && (x as usize) < self.wide && (y as usize) < self.high { self.px[y as usize * self.wide + x as usize] = c; } }
    pub fn at(&self, block: [f64; 2]) -> [i32; 2] { [0, 1].map(|i| ((block[i] - self.corner[i] as f64) / self.blocks) as i32) }
    pub fn line(&mut self, a: [f64; 2], b: [f64; 2], c: [u8; 3]) {
        let (a, b) = (self.at(a), self.at(b));
        let n = (b[0] - a[0]).abs().max((b[1] - a[1]).abs()).max(1);
        for i in 0..=n { self.dot(a[0] + (b[0] - a[0]) * i / n, a[1] + (b[1] - a[1]) * i / n, c); }
    }
    pub fn number(&mut self, n: usize, x: i32, y: i32, big: i32, c: [u8; 3]) {
        for (i, d) in n.to_string().bytes().enumerate() {
            for (r, row) in DIGITS[(d - b'0') as usize].iter().enumerate() { for q in 0..5 { if row >> (4 - q) & 1 == 1 { for dx in 0..big { for dy in 0..big { self.dot(x + (i as i32 * 6 + q) * big + dx, y + r as i32 * big + dy, c); } } } } }
        }
    }
    pub fn ring(&mut self, at: [i32; 2], r: i32, thick: i32, c: [u8; 3]) {
        for y in -r - 1..=r + 1 { for x in -r - 1..=r + 1 { let d = ((x * x + y * y) as f64).sqrt(); if d <= r as f64 + 1.2 && d >= (r - thick) as f64 - 1.2 { self.dot(at[0] + x, at[1] + y, if d <= r as f64 && d >= (r - thick) as f64 { c } else { [0, 0, 0] }); } } }
    }
    /// A ring for each find, with its number in the list.
    pub fn mark(&mut self, finds: &[Find]) {
        let r = 9;
        for (i, f) in finds.iter().enumerate().rev() {
            let p = self.at([f.at[0] as f64, f.at[2] as f64]);
            self.ring(p, r, if f.sure >= 0.93 { 3 } else { 1 }, color(f.what));
            for (dx, dy) in [(1, 1), (0, 1), (1, 0), (-1, 0), (0, -1)] { self.number(i + 1, p[0] + r + 4 + dx, p[1] - 7 + dy, 2, [0, 0, 0]); }
            self.number(i + 1, p[0] + r + 4, p[1] - 7, 2, color(f.what));
        }
    }
    pub fn png(&self) -> Vec<u8> {
        let mut raw = Vec::with_capacity((self.wide * 3 + 1) * self.high);
        for row in self.px.chunks_exact(self.wide.max(1)) { raw.push(0); for p in row { raw.extend_from_slice(p); } }
        let mut z = ZlibEncoder::new(vec![], Compression::new(6));
        let _ = z.write_all(&raw);
        let mut out = b"\x89PNG\r\n\x1a\n".to_vec();
        let mut head = vec![];
        head.extend_from_slice(&(self.wide as u32).to_be_bytes());
        head.extend_from_slice(&(self.high as u32).to_be_bytes());
        head.extend_from_slice(&[8, 2, 0, 0, 0]);
        for (name, body) in [(b"IHDR", head), (b"IDAT", z.finish().unwrap_or_default()), (b"IEND", vec![])] {
            out.extend_from_slice(&(body.len() as u32).to_be_bytes());
            let mut crc = Crc::new();
            crc.update(name);
            crc.update(&body);
            out.extend_from_slice(name);
            out.extend_from_slice(&body);
            out.extend_from_slice(&crc.sum().to_be_bytes());
        }
        out
    }
}
