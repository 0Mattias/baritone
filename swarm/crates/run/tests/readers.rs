//! What a fresh reader found in the escort and in swarm-go.
use swarm_link::*;
use swarm_planner::{Planner, Rules, escort::{self, Escort}};
use swarm_run::go::{Go, Move, Setup};
const ALL: [&str; 8] = ["fly", "meet", "land", "soar", "sweep", "guard", "hurt", "refill"];
fn hello(b: &str, v: u32) -> String { Up::Hello { v, bot: b.into(), name: String::new(), can: ALL.iter().map(|s| s.to_string()).collect() }.line() }

/// The manifest: `cargo run -p swarm-run -- Runner`, as every test sheet has it, needs to know which of the two programs.
#[test]
fn the_command_of_the_test_sheets_names_one_program() {
    let m = std::fs::read_to_string(concat!(env!("CARGO_MANIFEST_DIR"), "/Cargo.toml")).unwrap();
    assert!(m.contains("default-run"), "cargo run -p swarm-run -- ... can't tell swarm-run from swarm-go");
}

/// LINK.md: "It gets no orders until its state shows that it can fly again, and then it does."
#[test]
fn a_bot_of_swarm_go_that_is_well_again_gets_work_again() {
    for what in ["hurt", "no rockets", "cannot"] {
        let mut go = Go::new(Setup { player: "friend".into(), bots: 2, limit: 100_000, ..Setup::new(Move::Escort) });
        for b in ["a", "b"] { go.hear(&hello(b, 1)).unwrap(); }
        let (mut last, mut n) = (0, 0u64);
        for t in 1..=2400i64 {
            for b in ["a", "b"] {
                let me = b == "a" && (200..400).contains(&t);
                go.hear(&Up::Saw(Saw { bot: b.into(), t, other: "friend".into(), p: [5., 150., 5.], gliding: true }).line()).unwrap();
                if me && what == "cannot" && t == 200 { go.hear(&Up::Cannot { bot: b.into(), t, n, why: "no fireworks".into() }.line()).unwrap(); }
                go.hear(&Up::State(State { bot: b.into(), t, p: [0., 150., 0.], hp: if me && what == "hurt" { 4. } else { 20. }, gliding: !me, rockets: if me && what == "no rockets" { 0 } else { 600 }, wing: 432, order: n, ..State::default() }).line()).unwrap();
            }
            for (to, l) in go.lines() { if to == "a" && let Down::Order(o) = Down::read(&l).unwrap() { n = o.n; if o.act != Act::Land { last = t; } } }
        }
        assert!(last > 2300, "{what}: well again since tick 400, and the last order to do something was at tick {last} of 2400");
    }
}

/// The same as `a_player_with_a_newer_link_shuts_nobody_out` in flights.rs, for swarm-go.
#[test]
fn a_bot_with_a_newer_link_shuts_nobody_out_of_swarm_go() {
    let mut go = Go::new(Setup { player: "friend".into(), bots: 2, ..Setup::new(Move::Escort) });
    go.hear(&hello("newer", VERSION + 1)).unwrap();
    for b in ["a", "b"] { go.hear(&hello(b, 1)).unwrap(); }
    let mut refused = 0;
    for t in 1..100i64 { for b in ["a", "b"] { refused += go.hear(&Up::State(State { bot: b.into(), t, p: [0., 150., 0.], hp: 20., gliding: true, rockets: 600, wing: 432, ..State::default() }).line()).is_err() as u32; } }
    assert!(refused <= 1, "{refused} of 198 states refused");
}

/// The player has fallen under the world. Whoever goes along dies as well.
#[test]
fn an_escort_stays_out_of_the_void() {
    let mut p = Planner::new(Rules::default());
    for b in ["a", "b"] { p.hear(Up::read(&hello(b, 1)).unwrap(), 0).unwrap(); }
    p.add(Escort::new(escort::Settings { floor: 80., roof: 300., ..escort::Settings::new("ward") }));
    let mut lowest = 1e9f64;
    for t in 1..=120i64 {
        let y = 100. - 2.5 * t as f64;
        for b in ["a", "b"] {
            p.hear(Up::Saw(Saw { bot: b.into(), t, other: "ward".into(), p: [0., y, 0.], gliding: true }), t).unwrap();
            p.hear(Up::State(State { bot: b.into(), t, p: [3., y.max(-40.), 0.], v: [0., -2., 0.], hp: 20., gliding: true, rockets: 600, wing: 432, ..State::default() }), t).unwrap();
        }
        for d in p.tick(t).0 { if let Down::Order(Order { act: Act::Guard { off, at, .. }, .. }) = d { lowest = lowest.min(at[1] + off[1]); } }
    }
    assert!(lowest > -64., "told to be at y {lowest:.0}, with a floor of 80");
}
