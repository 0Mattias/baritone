//! What is built around the place where somebody logged out. The game puts a player back exactly there, without any speed.
//!
//! A room of obsidian with a lid, and three posts beside it of different heights. Without the lid somebody who is quick is gone on
//! fireworks before the first hit. One bot digs a hole into the lid as soon as the player moves, which takes it 43 ticks and
//! the player at least as long to get out through a wall. The others step off their posts so that they come through when it is open.
//! A mace does more the further it fell. The lowest hits first and the others harder and harder, which gets past the half second for
//! which a player can't be hurt again, and past a totem that isn't in hand again yet.
use std::collections::BTreeMap;
use swarm_link::Vec3;

/// How high the posts are over the floor inside. A hit from there has fallen 3.2 blocks less.
pub const POSTS: [i32; 3] = [12, 22, 34];
/// How many ticks after the lid is open the one on each post should hit.
pub const AFTER: [i64; 3] = [1, 2, 4];
/// Ticks until somebody who steps off this high over the floor is near enough to hit a player who stands on it.
pub fn falls(h: i32) -> i64 { let (mut y, mut v, mut t) = (h as f64, 0f64, 0); while y + 1.62 - 1.8 > 3. { v = (v - 0.08) * 0.98; y += v; t += 1; } t }
/// The most room inside that there are plans for.
pub const MOST: [i32; 3] = [4, 5, 4];

/// The room inside, in whole blocks.
#[derive(Clone, Copy, Debug, PartialEq, Eq, serde::Serialize, serde::Deserialize)]
pub struct Cage { /** The lowest corner of the room inside. */ pub at: [i32; 3], pub size: [i32; 3] }

impl Cage {
    /// Around somebody last seen at `p` who moved by `v` a tick. Other players are told of a place every other tick, so it can have
    /// moved on for one more. None when that is more room than there are plans for.
    pub fn around(p: Vec3, v: Vec3, gliding: bool) -> Option<Cage> {
        let on: Vec3 = std::array::from_fn(|i| p[i] + v[i]);
        let side = |i: usize| ((p[i].min(on[i]) - 0.3).floor() as i32, (p[i].max(on[i]) + 0.3 - 1e-9).floor() as i32);
        // One in the air falls a little as soon as its game has loaded. That is the first sign that it can be hurt.
        let low = (p[1].min(on[1]) + 0.01).floor() as i32 - gliding as i32;
        let high = ((p[1].max(on[1]) + if gliding { 0.6 } else { 1.8 } - 1e-9).floor() as i32).max(low + 1);
        let ((x0, x1), (z0, z1)) = (side(0), side(2));
        let c = Cage { at: [x0, low, z0], size: [x1 - x0 + 1, high - low + 1, z1 - z0 + 1] };
        (0..3).all(|i| c.size[i] <= MOST[i]).then_some(c)
    }
    /// The name of the plan, as it is built, or with the hole in the lid.
    pub fn file(&self, open: bool) -> String { let [w, h, d] = self.size; format!("trap-{w}x{h}x{d}{}.schem", if open { "-open" } else { "" }) }
    /// The block of the lid that is dug out.
    pub fn hole(&self) -> [i32; 3] { let ([x, y, z], [w, h, d]) = (self.at, self.size); [x + w / 2, y + h, z + d - 1] }
    /// The lowest corner of the plan, and the highest.
    pub fn area(&self) -> [[i32; 3]; 2] {
        let ([x, y, z], [w, _, d]) = (self.at, self.size);
        [[x - 1, y - 1, z - 1], [x + w, y - 1 + POSTS[2], z + d]]
    }
    /// The block that somebody on a post has its feet in. The fourth is on top of a wall, for whoever digs the hole.
    pub fn post(&self, i: usize) -> [i32; 3] {
        let ([x, y, z], [w, _, d]) = (self.at, self.size);
        let (dx, dy, dz) = [(-1, POSTS[0], d / 2), (w, POSTS[1], d / 2), (w / 2, POSTS[2], -1), (w / 2, self.size[1], d)][i];
        [x + dx, y + dy, z + dz]
    }
    pub fn holds(&self, p: Vec3) -> bool { (0..3).all(|i| p[i] >= self.at[i] as f64 - 0.05 && p[i] <= (self.at[i] + self.size[i]) as f64 + 0.05) }

    /// Every block of it, by its place in the plan.
    pub fn blocks(&self, open: bool) -> BTreeMap<[i32; 3], &'static str> {
        let [w, h, d] = self.size;
        let mut b = BTreeMap::new();
        for x in 0..w + 2 { for z in 0..d + 2 {
            let (inx, inz) = ((1..=w).contains(&x), (1..=d).contains(&z));
            if inx && inz { b.insert([x, 0, z], "obsidian"); b.insert([x, h + 1, z], "obsidian"); }
            else if inx || inz { for y in 1..=h { b.insert([x, y, z], "obsidian"); } }
        } }
        for (i, high) in POSTS.iter().enumerate() {
            let [x, _, z] = self.post(i);
            for y in h + 1..=*high { b.insert([x - self.at[0] + 1, y, z - self.at[2] + 1], "cobblestone"); }
        }
        if open { let [x, _, z] = self.hole(); b.remove(&[x - self.at[0] + 1, h + 1, z - self.at[2] + 1]); }
        b
    }
    pub fn need(&self) -> BTreeMap<&'static str, u32> { let mut n = BTreeMap::new(); for b in self.blocks(false).values() { *n.entry(*b).or_insert(0) += 1; } n }

    /// The plan as a file, in the second version of Sponge's format. Every bot needs it in its `schematics` folder.
    pub fn plan(&self, open: bool) -> Vec<u8> {
        let ([w, _, d], b) = (self.size, self.blocks(open));
        let (w, h, l) = (w + 2, POSTS[2] + 1, d + 2);
        let names = ["air", "cobblestone", "obsidian"];
        let mut out: Vec<u8> = vec![];
        let head = |out: &mut Vec<u8>, kind: u8, name: &str| { out.push(kind); out.extend((name.len() as u16).to_be_bytes()); out.extend(name.as_bytes()); };
        head(&mut out, 10, "Schematic");
        head(&mut out, 3, "Version"); out.extend(2i32.to_be_bytes());
        head(&mut out, 3, "DataVersion"); out.extend(4189i32.to_be_bytes());
        for (k, v) in [("Width", w), ("Height", h), ("Length", l)] { head(&mut out, 2, k); out.extend((v as i16).to_be_bytes()); }
        head(&mut out, 10, "Palette");
        for (i, n) in names.iter().enumerate() { head(&mut out, 3, &format!("minecraft:{n}")); out.extend((i as i32).to_be_bytes()); }
        out.push(0);
        head(&mut out, 7, "BlockData"); out.extend((w * h * l).to_be_bytes());
        for y in 0..h { for z in 0..l { for x in 0..w { out.push(b.get(&[x, y, z]).map_or(0, |b| names.iter().position(|n| n == b).expect("one of them") as u8)); } } }
        out.push(0);
        // The game wants it packed. Packed without making it smaller is good enough.
        let mut gz = vec![0x1f, 0x8b, 8, 0, 0, 0, 0, 0, 0, 255, 0];
        gz.extend((out.len() as u16).to_le_bytes()); gz.extend((!(out.len() as u16)).to_le_bytes());
        gz.extend(&out);
        // With the sum right behind what it is the sum of, every file of one length would have the same sum itself.
        gz.extend([1, 0, 0, 255, 255]);
        gz.extend(crc(&out).to_le_bytes()); gz.extend((out.len() as u32).to_le_bytes());
        gz
    }
    /// What `build` says the file has to be.
    pub fn sum(&self, open: bool) -> String { format!("{:08x}", crc(&self.plan(open))) }
    /// All the plans there are.
    pub fn all() -> Vec<Cage> {
        let mut all = vec![];
        for w in 1..=MOST[0] { for h in 2..=MOST[1] { for d in 1..=MOST[2] { all.push(Cage { at: [0; 3], size: [w, h, d] }); } } }
        all
    }
}

fn crc(data: &[u8]) -> u32 { !data.iter().fold(!0u32, |c, b| (0..8).fold(c ^ *b as u32, |c, _| if c & 1 == 1 { c >> 1 ^ 0xEDB8_8320 } else { c >> 1 })) }

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn holds_somebody_wherever_the_last_tick_took_it() {
        for (p, v, gliding) in [([8.6, 180.4, 8.4], [1.2, -0.7, 0.9], true), ([-3.05, 64.5, 7.5], [0.; 3], false), ([0.95, 70., 0.02], [0., 0., 0.28], false)] {
            let c = Cage::around(p, v, gliding).unwrap();
            let b = c.blocks(false);
            for k in [0., 1.] {
                let q: Vec3 = std::array::from_fn(|i| p[i] + v[i] * k);
                assert!(c.holds(q), "{c:?} {q:?}");
                for (dx, dz) in [(-0.299, -0.299), (0.299, -0.299), (-0.299, 0.299), (0.299, 0.299)] { for dy in [0.02, if gliding { 0.58 } else { 1.78 }] {
                    let cell = [(q[0] + dx).floor() as i32 - c.at[0] + 1, (q[1] + dy).floor() as i32 - c.at[1] + 1, (q[2] + dz).floor() as i32 - c.at[2] + 1];
                    assert!(matches!(b.get(&cell), None), "{c:?} {q:?} is in {:?}", b.get(&cell));
                } }
            }
        }
        assert_eq!(Cage::around([8.5, 64., 8.5], [0.; 3], false).unwrap().size, [1, 2, 1]);
        assert_eq!(Cage::around([8.5, 64., 8.5], [6., 0., 0.], true), None);
    }

    #[test]
    fn has_no_way_out_but_the_hole() {
        for c in Cage::all() {
            let (b, open, [w, h, d]) = (c.blocks(false), c.blocks(true), c.size);
            for x in 1..=w { for z in 1..=d { for y in 1..=h { assert_eq!(b.get(&[x, y, z]), None); } assert_eq!((b[&[x, 0, z]], b[&[x, h + 1, z]]), ("obsidian", "obsidian")); } }
            for y in 1..=h { for x in 1..=w { assert!(b[&[x, y, 0]] == "obsidian" && b[&[x, y, d + 1]] == "obsidian"); } for z in 1..=d { assert!(b[&[0, y, z]] == "obsidian" && b[&[w + 1, y, z]] == "obsidian"); } }
            for i in 0..4 { let [x, y, z] = c.post(i); assert!(b.contains_key(&[x + 1, y, z + 1]) && !b.contains_key(&[x + 1, y + 1, z + 1]), "{c:?} post {i}"); }
            let [x, y, z] = c.hole();
            assert_eq!((b.len(), open.get(&[x + 1, y + 1, z + 1])), (open.len() + 1, None));
            assert_ne!(c.sum(false), c.sum(true));
        }
        assert_eq!(Cage { at: [0; 3], size: [1, 2, 1] }.need(), [("obsidian", 10), ("cobblestone", 62)].into());
    }
}
