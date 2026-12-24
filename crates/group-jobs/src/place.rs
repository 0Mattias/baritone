//! Places and boxes, in whole blocks.

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, PartialOrd, Ord)]
pub struct Pos { pub x: i32, pub y: i32, pub z: i32 }

/// Shorthand for [`Pos`].
pub const fn at(x: i32, y: i32, z: i32) -> Pos { Pos { x, y, z } }

impl Pos {
    pub const fn add(self, x: i32, y: i32, z: i32) -> Pos { at(self.x + x, self.y + y, self.z + z) }
    pub const fn up(self, n: i32) -> Pos { self.add(0, n, 0) }
    pub const fn down(self, n: i32) -> Pos { self.add(0, -n, 0) }
    /// As the crow flies.
    pub fn far(self, o: Pos) -> f64 { (((self.x - o.x).pow(2) + (self.y - o.y).pow(2) + (self.z - o.z).pow(2)) as f64).sqrt() }
    /// The same, without the height.
    pub fn flat(self, o: Pos) -> f64 { (((self.x - o.x).pow(2) + (self.z - o.z).pow(2)) as f64).sqrt() }
    pub fn sides(self) -> [Pos; 4] { [self.add(1, 0, 0), self.add(0, 0, 1), self.add(-1, 0, 0), self.add(0, 0, -1)] }
    pub fn six(self) -> [Pos; 6] { [self.down(1), self.up(1), self.add(1, 0, 0), self.add(-1, 0, 0), self.add(0, 0, 1), self.add(0, 0, -1)] }
}

/// A box. Both corners belong to it.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, PartialOrd, Ord)]
pub struct Area { pub min: Pos, pub max: Pos }

impl Area {
    pub fn new(a: Pos, b: Pos) -> Area { Area { min: at(a.x.min(b.x), a.y.min(b.y), a.z.min(b.z)), max: at(a.x.max(b.x), a.y.max(b.y), a.z.max(b.z)) } }
    /// The smallest box round some places.
    pub fn round(all: impl IntoIterator<Item = Pos>) -> Option<Area> {
        all.into_iter().fold(None, |a: Option<Area>, p| Some(a.map_or(Area { min: p, max: p }, |a| Area { min: at(a.min.x.min(p.x), a.min.y.min(p.y), a.min.z.min(p.z)), max: at(a.max.x.max(p.x), a.max.y.max(p.y), a.max.z.max(p.z)) })))
    }
    pub fn has(&self, p: Pos) -> bool { (self.min.x..=self.max.x).contains(&p.x) && (self.min.y..=self.max.y).contains(&p.y) && (self.min.z..=self.max.z).contains(&p.z) }
    /// Whether `p` is over or under it, or in it.
    pub fn covers(&self, p: Pos) -> bool { (self.min.x..=self.max.x).contains(&p.x) && (self.min.z..=self.max.z).contains(&p.z) }
    pub fn meets(&self, o: &Area) -> bool { self.min.x <= o.max.x && o.min.x <= self.max.x && self.min.y <= o.max.y && o.min.y <= self.max.y && self.min.z <= o.max.z && o.min.z <= self.max.z }
    pub fn grow(&self, side: i32, down: i32, up: i32) -> Area { Area { min: self.min.add(-side, -down, -side), max: self.max.add(side, up, side) } }
    pub fn middle(&self) -> Pos { at((self.min.x + self.max.x).div_euclid(2), (self.min.y + self.max.y).div_euclid(2), (self.min.z + self.max.z).div_euclid(2)) }
    pub fn size(&self) -> [i32; 3] { [self.max.x - self.min.x + 1, self.max.y - self.min.y + 1, self.max.z - self.min.z + 1] }
    /// From the bottom up.
    pub fn all(self) -> impl Iterator<Item = Pos> { (self.min.y..=self.max.y).flat_map(move |y| (self.min.z..=self.max.z).flat_map(move |z| (self.min.x..=self.max.x).map(move |x| at(x, y, z)))) }
    /// How far the nearest block of it is, without the height. Nought inside.
    pub fn away(&self, p: Pos) -> f64 { p.flat(at(p.x.clamp(self.min.x, self.max.x), p.y, p.z.clamp(self.min.z, self.max.z))) }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn boxes() {
        let a = Area::new(at(3, 0, 5), at(1, 2, 4));
        assert_eq!(a, Area { min: at(1, 0, 4), max: at(3, 2, 5) });
        assert_eq!(a.all().count(), 18);
        assert!(a.has(at(1, 0, 4)) && a.has(at(3, 2, 5)) && !a.has(at(4, 2, 5)));
        assert!(a.meets(&Area::new(at(3, 2, 5), at(9, 9, 9))) && !a.meets(&Area::new(at(4, 0, 4), at(9, 9, 9))));
        assert_eq!(a.away(at(6, 50, 9)), 5.);
        assert_eq!(Area::round([at(1, 2, 3), at(-1, 5, 3)]), Some(Area { min: at(-1, 2, 3), max: at(1, 5, 3) }));
    }
}
