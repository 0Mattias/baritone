//! Strangers get room on every way that a scout takes, also to a chest and home.
mod sim;
use sim::*;

const CAN: [&str; 8] = ["fly", "travel", "land", "scout", "refill", "take", "put", "halt"];

#[test]
fn somebody_on_the_way_to_the_chest() {
    let mut s = Sim::new(3, 432, 1., &CAN);
    s.ask("chest 0 70 0").unwrap();
    s.ask("scout all north 5000 1600").unwrap();
    // They come up from below when all three are far out.
    s.run(20 * 90);
    s.nearest = f64::MAX;
    for x in [-300., 0., 300.] { s.players.push(Player { name: format!("Somebody{x}"), p: [x, 70., -900.] }); }
    s.until_over(20 * 5400);
    assert!(s.nearest > 140., "{}", s.nearest);
    assert!(s.bots.iter().all(|b| b.alive), "{:?}", s.news);
}
#[test]
fn somebody_at_the_chest() {
    let mut s = Sim::new(3, 432, 1., &CAN);
    s.ask("chest 0 70 0").unwrap();
    s.ask("scout all north 3000 1600").unwrap();
    s.run(20 * 120);
    s.nearest = f64::MAX;
    s.players.push(Player { name: "Somebody".into(), p: [20., 70., 30.] });
    s.run(20 * 1200);
    assert!(s.nearest > 145. && s.bots.iter().all(|b| b.alive && !b.gliding), "{} {:?}", s.nearest, s.news);
    // And on when they are gone.
    s.players.clear();
    s.until_over(20 * 3600);
    assert!(s.nearest > 145., "{}", s.nearest);
    assert!(s.bots.iter().all(|b| b.alive));
}
#[test]
fn somebody_at_home() {
    let mut s = Sim::new(3, 432, 1., &CAN);
    s.ask("scout all north 3000 1600").unwrap();
    s.run(20 * 120);
    s.nearest = f64::MAX;
    s.players.push(Player { name: "Somebody".into(), p: [20., 70., 30.] });
    s.until_over(20 * 3600);
    assert!(s.nearest > 145., "{}", s.nearest);
    assert!(s.bots.iter().all(|b| b.alive));
}
