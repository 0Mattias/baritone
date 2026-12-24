//! Writes down what happens in the viewer's open format (`flight-stream` 1, see FORMAT.md). The window draws from these lines,
//! and saved to a file they open in the flight viewer.

use serde_json::{Value, json};
use std::collections::BTreeMap;
use swarm_link::{State, Vec3};
use swarm_planner::Note;

/// A gap up to this many ticks is filled in evenly. Bots report every second tick.
const GAP: i64 = 20;

#[derive(Default)]
struct Line { start: i64, last: i64, at: Vec3, look: Option<[f32; 2]> }
#[derive(Default)]
pub struct Record { tracks: BTreeMap<String, Line>, lines: Vec<String>, round: usize }

fn near(p: &Vec3) -> [f64; 3] { p.map(|v| (v * 1000.).round() / 1000.) }

impl Record {
    pub fn new() -> Record {
        let mut r = Record::default();
        r.put(json!({"k": "head", "format": "flight-stream", "version": 1, "game": "1.21.4", "title": "Bot controller"}));
        r.put(json!({"k": "world", "id": "w", "dimension": "overworld"}));
        r
    }
    pub fn take(&mut self) -> Vec<String> { std::mem::take(&mut self.lines) }
    /// The clock jumped. Tracks go on under a new name, because a tick can't come twice.
    pub fn restart(&mut self) { self.tracks.clear(); self.round += 1; }
    fn id(&self, name: &str) -> String { if self.round == 0 { name.into() } else { format!("{name}~{}", self.round + 1) } }
    fn put(&mut self, v: Value) { self.lines.push(v.to_string()); }

    fn track(&mut self, id: &str, t: i64) {
        if self.tracks.contains_key(id) { return; }
        self.put(json!({"k": "build", "id": id, "label": id}));
        self.put(json!({"k": "bot", "bot": self.id(id), "world": "w", "name": id, "label": id, "build": id, "start": t}));
        self.tracks.insert(id.into(), Line { start: t, last: t - 1, at: [0.; 3], look: None });
    }
    #[allow(clippy::too_many_arguments)]
    fn tick(&mut self, id: &str, t: i64, p: Vec3, look: Option<[f32; 2]>, hp: f32, gliding: bool, numbers: &[(&str, f64)]) {
        self.track(id, t);
        let whole = self.id(id);
        let Some(l) = self.tracks.get_mut(id) else { return };
        if t <= l.last { return; }
        let (from, was, had, start) = (l.last, l.at, l.look, l.start);
        (l.last, l.at, l.look) = (t, p, look);
        let gap = t - from;
        for k in if gap <= GAP && from >= start { from + 1 } else { t }..=t {
            let f = (k - from) as f64 / gap as f64;
            let at: Vec3 = if k == t { p } else { std::array::from_fn(|i| was[i] + (p[i] - was[i]) * f) };
            let mut v = json!({"k": "t", "bot": whole, "t": k - start, "p": near(&at), "hp": hp, "gliding": gliding});
            if let Some(b) = look {
                // The short way round.
                let a = had.unwrap_or(b);
                let turn = (b[0] - a[0] + 180.).rem_euclid(360.) - 180.;
                let mid = if k == t { b } else { [b[0] - turn * (1. - f as f32), a[1] + (b[1] - a[1]) * f as f32] };
                v["look"] = json!(mid.map(|a| (a as f64 * 100.).round() / 100.));
            }
            for (n, x) in numbers { v[*n] = json!(x); }
            self.put(v);
        }
    }
    pub fn state(&mut self, before: Option<&State>, s: &State) {
        self.tick(&s.bot, s.t, s.p, s.look, s.hp, s.gliding, &[("rockets", s.rockets as f64), ("wing", s.wing as f64)]);
        if before.is_some_and(|b| s.rockets + 1 == b.rockets) { self.event(&s.bot, s.t, json!({"e": "rocket", "flight": 1})); }
    }
    /// Another player. Its facing isn't known, the viewer works it out.
    pub fn other(&mut self, name: &str, t: i64, p: Vec3, gliding: bool) { self.tick(name, t, p, None, 20., gliding, &[]); }

    fn event(&mut self, id: &str, t: i64, mut v: Value) {
        let Some(l) = self.tracks.get(id) else { return };
        v["k"] = json!("e"); v["bot"] = json!(self.id(id)); v["t"] = json!((t - l.start).max(0));
        self.put(v);
    }
    pub fn say(&mut self, t: i64, text: &str) { self.put(json!({"k": "e", "t": t.max(0), "e": "say", "text": text})); }
    pub fn note(&mut self, n: &Note, t: i64) {
        match n {
            Note::Work { bot, text } => self.event(bot, t, json!({"e": "job", "text": text})),
            Note::Target { bot, other, at } => self.event(bot, t, json!({"e": "target", "other": other, "at": near(at)})),
            Note::Touch { bot, other } => self.event(bot, t, json!({"e": "touch", "other": other})),
            Note::Lost { bot, why } => self.event(bot, t, json!({"e": "lost", "text": why})),
            Note::Net { at, .. } => self.put(json!({"k": "e", "t": t.max(0), "e": "net", "at": at.iter().map(near).collect::<Vec<_>>()})),
            Note::Joined { .. } | Note::Stage { .. } => {}
        }
    }
}
