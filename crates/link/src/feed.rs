//! What the viewer gets: `flight-stream` version 1, as the viewer's own FORMAT.md describes it. Nothing in the viewer has to
//! change for a swarm. A tick in `t` counts from the bot's own `start`; a whole-group event counts on the shared clock.

use crate::Vec3;
use serde_json::{Value, json};
use std::collections::BTreeMap;

#[derive(Default)]
pub struct Feed { start: BTreeMap<String, i64>, last: BTreeMap<String, i64>, pub lines: Vec<String> }

fn near(p: &Vec3) -> [f64; 3] { p.map(|v| (v * 1000.).round() / 1000.) }

impl Feed {
    pub fn new(title: &str, game: &str, dimension: &str) -> Self {
        let mut f = Feed::default();
        f.put(json!({"k": "head", "format": "flight-stream", "version": 1, "game": game, "title": title}));
        f.put(json!({"k": "world", "id": "w", "dimension": dimension}));
        f
    }
    fn put(&mut self, v: Value) { self.lines.push(v.to_string()); }

    pub fn bot(&mut self, id: &str, name: &str, now: i64) {
        self.start.insert(id.into(), now);
        self.put(json!({"k": "bot", "bot": id, "world": "w", "name": name, "label": name, "start": now}));
    }
    /// One tick of one player. A tick that was sent before is dropped, because the viewer refuses it.
    pub fn tick(&mut self, id: &str, now: i64, p: &Vec3, look: Option<[f32; 2]>, hp: f32, gliding: bool, numbers: &[(&str, f64)]) {
        let Some(start) = self.start.get(id) else { return };
        if now < *start || self.last.get(id).is_some_and(|l| *l >= now) { return; }
        let mut v = json!({"k": "t", "bot": id, "t": now - start, "p": near(p), "hp": hp, "gliding": gliding});
        if let Some(l) = look { v["look"] = json!(l.map(|a| (a as f64 * 100.).round() / 100.)); }
        for (k, n) in numbers { v[*k] = json!((n * 1000.).round() / 1000.); }
        self.last.insert(id.into(), now);
        self.put(v);
    }
    fn event(&mut self, id: &str, now: i64, mut v: Value) {
        let Some(start) = self.start.get(id) else { return };
        v["k"] = json!("e"); v["bot"] = json!(id); v["t"] = json!((now - start).max(0));
        self.put(v);
    }
    pub fn job(&mut self, id: &str, now: i64, text: &str) { self.event(id, now, json!({"e": "job", "text": text})); }
    pub fn target(&mut self, id: &str, now: i64, other: Option<&str>, at: &Vec3) {
        let mut v = json!({"e": "target", "at": near(at)});
        if let Some(o) = other { v["other"] = json!(o); }
        self.event(id, now, v);
    }
    pub fn touch(&mut self, id: &str, now: i64, other: &str) { self.event(id, now, json!({"e": "touch", "other": other})); }
    pub fn lost(&mut self, id: &str, now: i64, why: &str) { self.event(id, now, json!({"e": "lost", "text": why})); }
    pub fn net(&mut self, now: i64, at: &[Vec3]) { self.put(json!({"k": "e", "t": now.max(0), "e": "net", "at": at.iter().map(near).collect::<Vec<_>>()})); }
    pub fn say(&mut self, now: i64, text: &str) { self.put(json!({"k": "e", "t": now.max(0), "e": "say", "text": text})); }
    pub fn end(&mut self, id: &str, outcome: &str) { self.put(json!({"k": "end", "bot": id, "outcome": outcome})); }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ticks_count_from_each_bots_start_and_never_repeat() {
        let mut f = Feed::new("t", "1.21.4", "overworld");
        f.bot("a", "A", 100);
        for now in [99, 100, 100, 101] { f.tick("a", now, &[0., 80., 0.], None, 20., true, &[]); }
        let t: Vec<i64> = f.lines.iter().map(|l| serde_json::from_str::<Value>(l).unwrap()).filter(|v| v["k"] == "t").map(|v| v["t"].as_i64().unwrap()).collect();
        assert_eq!(t, [0, 1]);
    }
}
