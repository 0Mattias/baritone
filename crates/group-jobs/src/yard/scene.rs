//! One moment of the yard as JSON, for the picture maker in `pictures/`.

use super::world::Block;
use super::{Yard, bot::Bot};
use crate::plan::Site;
use crate::{Area, Pos};
use std::fmt::Write;

pub const COLOURS: [&str; 12] = ["#e8743b", "#3d7fd6", "#3fa35b", "#9a5bd9", "#e0a526", "#1fa3a0", "#d94f87", "#6b7280", "#8a5a2b", "#5b6ee1", "#a3b323", "#c0392b"];

fn text(s: &str) -> String { format!("\"{}\"", s.replace('\\', "\\\\").replace('"', "\\\"")) }
fn pos(p: Pos) -> String { format!("[{},{},{}]", p.x, p.y, p.z) }

/// `view` is the part of the world to draw. `bars` are name, how much, of how much.
pub fn json(y: &Yard, title: &str, note: &str, view: Area, site: Option<&Site>, bars: &[(&str, u32, u32)]) -> String {
    let mut names: Vec<String> = vec![];
    let mut id = |n: String| names.iter().position(|m| *m == n).unwrap_or_else(|| { names.push(n); names.len() - 1 });
    let mut blocks = String::new();
    for p in view.all() {
        let b = y.world.get(p);
        if b == Block::Air || y.world.all().has(p) && p.six().iter().all(|q| view.has(*q) && y.world.solid(*q)) { continue; }
        // The picture shows grass from above, and layers of earth on the cut sides.
        let _ = write!(blocks, "[{},{},{},{}],", p.x, p.y, p.z, id(match b { Block::Chest => "chest".into(), b => b.name() }));
    }
    let mut ghost = String::new();
    if let Some(s) = site { for (p, b) in &s.want { if y.world.get(*p) == Block::Air && view.has(*p) { let _ = write!(ghost, "[{},{},{},{}],", p.x, p.y, p.z, id(b.to_string())); } } }
    let yaw = |b: &Bot| { let look = b.part(y.now).map_or(b.to, |a| a.middle()); let d = (f64::from(look.x - b.at.x), f64::from(look.z - b.at.z)); if d == (0., 0.) { 45. } else { (-d.0).atan2(d.1).to_degrees() } };
    let list = |v: Vec<String>| v.join(",");
    let bots = list(y.bots.iter().map(|b| format!("{{\"name\":{},\"at\":{},\"yaw\":{:.0},\"color\":{},\"doing\":{},\"down\":{}}}", text(&b.id), pos(b.at), yaw(b), text(COLOURS[b.k]), text(b.doing()), !b.online || b.hp <= 0.)).chain(y.strangers().map(|s| format!("{{\"name\":{},\"at\":{},\"yaw\":0,\"color\":\"#444444\",\"doing\":\"\",\"down\":false}}", text(&s.id), pos(s.at)))).collect());
    let boxes = list(y.bots.iter().filter(|b| b.fishing().is_none()).filter_map(|b| Some(format!("{{\"min\":{},\"max\":{},\"color\":{}}}", pos(b.part(y.now)?.min), pos(b.part(y.now)?.max), text(COLOURS[b.k])))).collect());
    let lines = list(y.bots.iter().filter_map(|b| Some(format!("{{\"from\":{},\"to\":{}}}", pos(b.at.up(1)), pos(b.fishing()?)))).collect());
    let legend = list(y.bots.iter().map(|b| format!("[{},{},{}]", text(&b.id), text(b.doing()), text(COLOURS[b.k]))).collect());
    let bars = list(bars.iter().map(|(n, a, b)| format!("[{},{a},{b}]", text(n))).collect());
    format!("{{\"title\":{},\"note\":{},\"palette\":[{}],\"blocks\":[{}],\"ghost\":[{}],\"bots\":[{bots}],\"boxes\":[{boxes}],\"lines\":[{lines}],\"legend\":[{legend}],\"bars\":[{bars}]}}", text(title), text(note), list(names.iter().map(|n| text(n)).collect()), blocks.trim_end_matches(','), ghost.trim_end_matches(','))
}
