//! One clock for the planner, whatever the server does to the players' own.
//!
//! A game counts 20 ticks a second by itself, and the server sets that to its own count every 20 of its ticks. A server that
//! can't keep up, or stood still, sets everybody back by a second or more, again and again. The planner would do nothing each
//! time until the old tick came round again. So whatever a player says is moved on by as much as its clock was set back, and
//! whatever it is told is moved back by that.
use std::collections::BTreeMap;
use swarm_link::{Act, Order, Up};

/// Up to this many ticks back it is left alone, because orders hold for longer than that.
const SMALL: i64 = 10;
/// This many ticks ahead of everybody else, a clock that was set back isn't back any more. Two games don't say what time it is
/// at the same moment, so they can be a little apart.
const RIGHT: i64 = 4;
/// More than this and it is another clock. Then the planner has to start over.
pub const FAR: i64 = 200;

#[derive(Clone, Copy, Default)]
struct Clock { said: Option<i64>, back: i64 }

/// Who is connected, the last tick each of them named, and how far its clock was set back so far.
#[derive(Default)]
pub struct Clocks { of: BTreeMap<String, Clock> }

impl Clocks {
    pub fn join(&mut self, bot: &str) { self.of.insert(bot.into(), Clock::default()); }
    pub fn leave(&mut self, bot: &str) { self.of.remove(bot); }
    pub fn is_empty(&self) -> bool { self.of.is_empty() }
    /// The ticks as the players named them.
    pub fn said(&self) -> impl Iterator<Item = i64> { self.of.values().filter_map(|c| c.said) }
    pub fn back(&self, bot: &str) -> i64 { self.of.get(bot).map_or(0, |c| c.back) }
    /// For when the planner starts over with the players' clock.
    pub fn restart(&mut self) { for c in self.of.values_mut() { c.back = 0; } }

    /// A state came from this player, with this tick in it. For the planner it is `now`.
    pub fn state(&mut self, bot: &str, t: i64, now: i64) {
        let Some(&c) = self.of.get(bot) else { return };
        let mut back = c.back;
        // Who else has this time on its own clock, and was set back more often. A server that can't keep up for minutes does
        // that hundreds of times, so there is no end to how far that is from the planner's time. Whoever joins in between, or
        // hung for a while, goes along. It still has the old clock when that would put it ahead of everybody.
        let along = self.of.iter().filter(|(b, o)| *b != bot && o.back > c.back + SMALL && o.said.is_some_and(|s| (s - t).abs() <= FAR) && t + o.back <= now + RIGHT).map(|(_, o)| o.back).max();
        match c.said {
            // Everybody is set back at once. Whoever says so first goes on where it was, a state being sent every other tick,
            // and the others go along, so that they still agree on when something was.
            Some(was) if (SMALL + 1..=FAR).contains(&(was - t)) => {
                let along = self.of.values().filter(|o| o.back > c.back && o.said.is_some_and(|s| (s - t).abs() <= SMALL)).map(|o| o.back).max();
                back = along.unwrap_or(c.back + was + 2 - t);
            }
            _ if t + c.back < now - SMALL && along.is_some() => back = along.unwrap_or(c.back),
            // It was set back because a packet came late, and the next one put it right again.
            Some(_) if back > 0 && t + back > now + RIGHT => back = (now - t).max(0),
            // It comes to a server that was set back before.
            None if (SMALL + 1..=FAR).contains(&(now - t)) => back = now - t,
            _ => {}
        }
        self.of.insert(bot.into(), Clock { said: Some(t), back });
    }
    /// To be called after [`Clocks::state`], for a state.
    pub fn heard(&self, msg: &mut Up, now: i64) {
        match msg {
            Up::State(s) => s.t += self.back(&s.bot),
            // What a player saw comes before its state, so it can be the first to say that its clock was put right again.
            Up::Saw(s) => if self.back(&s.bot) > 0 { s.t = (s.t + self.back(&s.bot)).min(now + 1); },
            Up::Touch { bot, t, .. } | Up::Hurt { bot, t, .. } | Up::Cannot { bot, t, .. } | Up::Bye { bot, t, .. } => *t += self.back(bot),
            _ => {}
        }
    }
    pub fn told(&self, order: &mut Order) {
        let back = self.back(&order.bot);
        order.t -= back;
        order.until -= back;
        if let Act::Fly { from, .. } | Act::Sweep { from, .. } | Act::Guard { from, .. } | Act::Meet { from, .. } = &mut order.act { *from -= back; }
    }
}
