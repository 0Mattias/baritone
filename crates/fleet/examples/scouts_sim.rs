//! scouts_sim "ORDER" SCOUTS POINTS SECONDS_A_POINT [kill=SECOND]... [chest] [player=X,Z] [quiet]: how a crew of scouts does without a game
#[path = "../tests/sim/mod.rs"]
mod sim;
use sim::*;

fn main() {
    let a: Vec<String> = std::env::args().skip(1).collect();
    let n: usize = a[1].parse().unwrap();
    let chest = a.iter().any(|k| k == "chest");
    let mut s = Sim::new(n, a[2].parse().unwrap(), a[3].parse().unwrap(), &["fly", "travel", "land", "scout", "refill", "take", "put", "halt", "go"]);
    if chest { println!("{:?}", s.ask("chest 0 70 0")); }
    for p in a.iter().filter_map(|k| k.strip_prefix("player=")) { let v: Vec<f64> = p.split(',').map(|v| v.parse().unwrap()).collect(); s.players.push(Player { name: "Somebody".into(), p: [v[0], 70., v[1]] }); }
    println!("{:?}", s.ask(&a[0]));
    let mut kills: Vec<i64> = a.iter().filter_map(|k| k.strip_prefix("kill=")?.parse().ok()).collect();
    kills.sort();
    let from = s.t;
    let mut dead = 0;
    while s.t - from < 20 * 3600 * 6 {
        s.run(20);
        if kills.first().is_some_and(|k| (s.t - from) / 20 >= *k) { kills.remove(0); s.kill(dead, dead % 2 == 0); dead += 1; }
        if s.over() { break; }
    }
    let time = (s.t - from) as f64 / 20.;
    if !a.iter().any(|k| k == "quiet") { for l in &s.news { println!("{l}"); } }
    let area = s.sent.len() as f64 * 256e-6;
    let twice: u32 = s.sent.values().map(|v| v - 1).sum();
    let used: u32 = s.bots.iter().map(|b| b.used).sum();
    println!("{:.0} min, {area:.1} km2, {:.0} km2 an hour together, {:.0} for each scout, seen twice {:.0}%, {used} fireworks ({:.2} km2 each), lost {:?}, {}", time / 60., area / time * 3600., area / time * 3600. / n as f64, twice as f64 * 100. / s.sent.len() as f64, area / used.max(1) as f64, s.bots.iter().filter_map(|b| b.dead).collect::<Vec<_>>(), if s.nearest < 1e9 { format!("never nearer than {:.0} to the player", s.nearest) } else { String::new() });
    println!("job: {:?}", s.fleet.snapshot().jobs.iter().map(|j| (&j.says, j.going)).collect::<Vec<_>>());
}
