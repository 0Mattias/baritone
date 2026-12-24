//! Writes a fight as `flight-stream`, for the viewer.
use crate::fight::{Flyer, Outcome};
use crate::pilots::{Aim, RUNNER, name};
use swarm_link::{Vec3, feed::Feed};
use swarm_pilot::geo::look;
use swarm_planner::Note;

pub struct Recorder { pub feed: Feed, ticks: Vec<Vec<Row>>, done: String }
struct Row { id: String, p: Vec3, look: Option<[f32; 2]>, hp: f32, rockets: u32 }

impl Recorder {
    pub fn new(title: &str) -> Self { Recorder { feed: Feed::new(title, "1.21.4", "overworld"), ticks: vec![], done: String::new() } }
    pub fn tick(&mut self, _t: i64, e: &Flyer, way: Vec3, hp: f64, bots: &[Flyer], aims: &[Aim]) {
        let mut rows = vec![Row { id: RUNNER.into(), p: e.p, look: Some(look(way)), hp: hp as f32, rockets: e.rockets }];
        for (i, b) in bots.iter().enumerate().filter(|(_, b)| b.p[0].abs() < 1e6) { rows.push(Row { id: name(i), p: b.p, look: aims[i].look.map(look), hp: 20., rockets: b.rockets }); }
        self.ticks.push(rows);
    }
    pub fn close(&mut self, o: &Outcome) { self.done = match o.first { Some(t) => format!("touched after {:.1} s", t as f64 / 20.), None => "got away".into() }; }

    /// Bots as the flyer has them: how far, and at which angle from its course.
    pub fn trace(&self, every: usize) {
        for (t, r) in self.ticks.iter().enumerate().step_by(every) {
            let back = self.ticks.get(t.saturating_sub(5)).map_or(r[0].p, |b| b[0].p);
            let c = (r[0].p[2] - back[2]).atan2(r[0].p[0] - back[0]);
            let b: Vec<String> = r[1..].iter().map(|b| { let d = [b.p[0] - r[0].p[0], b.p[1] - r[0].p[1], b.p[2] - r[0].p[2]]; format!("{:4.0} at {:4.0} up {:4.0}", d[0].hypot(d[2]), ((d[2].atan2(d[0]) - c).to_degrees() + 540.).rem_euclid(360.) - 180., d[1]) }).collect();
            println!("{t:5} course {:4.0} | {}", c.to_degrees(), b.join(" | "));
        }
    }

    /// Puts the planner's notes between the ticks. Notes from before the fight count as its first tick.
    pub fn finish(mut self, notes: Vec<(i64, Note)>) -> String {
        let mut notes = notes.into_iter().peekable();
        self.feed.bot(RUNNER, "Runner", 0);
        for (t, rows) in self.ticks.iter().enumerate() {
            let t = t as i64;
            while let Some((_, n)) = notes.next_if(|(at, _)| *at <= t) { n.show(t, &mut self.feed); }
            for r in rows { self.feed.tick(&r.id, t, &r.p, r.look, r.hp, true, &[("rockets", r.rockets as f64)]); }
        }
        let last = self.ticks.len().saturating_sub(1) as i64;
        for (_, n) in notes { n.show(last, &mut self.feed); }
        let bots = self.ticks.first().map_or(0, |r| r.len() - 1);
        self.feed.end(RUNNER, &self.done.clone());
        for i in 0..bots { self.feed.end(&name(i), "done"); }
        self.feed.lines.join("\n") + "\n"
    }
}
