//! One order, a whole crew of scouts, and what comes back, without a game.
mod sim;
use sim::*;

const CAN: [&str; 8] = ["fly", "travel", "land", "scout", "refill", "take", "put", "halt"];
fn hut(s: &mut Sim, c: [i32; 2]) { s.has.insert(c, [("oak_planks", vec![60, 30, 2, 64, 2, 8, 67, 8]), ("crafting_table", vec![1, 0, 3, 64, 3, 3, 64, 3]), ("furnace", vec![1, 0, 4, 64, 3, 4, 64, 3]), ("red_bed", vec![2, 0, 5, 64, 5, 5, 64, 6]), ("chest", vec![2, 0, 6, 64, 3, 6, 64, 4])].map(|(k, v)| (k.to_string(), v)).to_vec()); }

#[test]
fn a_crew_sees_all_of_it_and_everybody_comes_home() {
    let mut s = Sim::new(4, 432, 4., &CAN);
    hut(&mut s, [90, -120]);
    hut(&mut s, [-60, 40]);
    s.ask("scout all 0 0 2500").unwrap();
    let t = s.until_over(20 * 1800);
    assert!(s.over(), "{:?}", s.news);
    assert!(t < 20 * 1080, "{t}");
    assert!(s.bots.iter().all(|b| b.alive && !b.gliding && b.p[0].hypot(b.p[2]) < 400.));
    let f = s.fleet.snapshot().finds;
    assert_eq!(f.len(), 2, "{f:?}");
    assert!(f.iter().all(|f| f.word == "sure"));
    assert_eq!(s.news.iter().filter(|n| n.contains(" found a sure base")).count(), 2, "{:?}", s.news);
}
#[test]
fn three_means_any_three() {
    let mut s = Sim::new(5, 432, 4., &CAN);
    s.join("Walker", [0.; 3], 432, 4., &["fly", "land"]);
    s.run(5);
    assert!(s.ask("scout 3 west 2000 800").unwrap().starts_with("3 bots go out over 1.6 square"));
    s.run(200);
    assert_eq!(s.bots.iter().filter(|b| b.gliding).count(), 3);
    assert!(s.ask("scout Walker 500").unwrap_err().contains("swarmScout"));
    assert!(s.ask("scout 9 east 1000 500").unwrap().contains("There are no 9"));
}
#[test]
fn what_lost_scouts_leave_is_flown_by_the_others() {
    let mut s = Sim::new(4, 432, 4., &CAN);
    s.ask("scout all 0 0 2000").unwrap();
    s.run(20 * 90);
    s.kill(0, true);
    s.run(20 * 40);
    s.kill(1, false);
    s.until_over(20 * 2400);
    assert!(s.over() && s.news.iter().any(|n| n.contains("100% of")), "{:?}", s.news);
}
#[test]
fn worn_scouts_come_home_in_time_and_go_on_with_a_new_elytra() {
    let mut s = Sim::new(3, 432, 1., &CAN);
    s.ask("scout all 0 0 2500").unwrap();
    s.run(20 * 900);
    assert!(!s.over() && s.bots.iter().all(|b| b.alive && !b.gliding), "{:?}", s.news);
    for b in &mut s.bots { b.wing = 432.; b.rockets = 64; }
    for _ in 0..12 { s.run(20 * 460); for b in s.bots.iter_mut().filter(|b| !b.gliding) { b.wing = 432.; b.rockets = 64; } if s.over() { break; } }
    assert!(s.over() && s.bots.iter().all(|b| b.alive), "{:?}", s.news);
}
#[test]
fn with_a_chest_nobody_has_to_help() {
    let mut s = Sim::new(3, 432, 1., &CAN);
    s.ask("chest 0 70 0").unwrap();
    s.ask("scout all 0 0 2500").unwrap();
    s.until_over(20 * 5400);
    assert!(s.over() && s.bots.iter().all(|b| b.alive), "{:?} {:?}", s.news, s.fleet.snapshot().jobs);
}
#[test]
fn a_player_is_told_of_and_given_room() {
    let mut s = Sim::new(3, 432, 4., &CAN);
    s.players.push(Player { name: "Somebody".into(), p: [100., 70., -1500.] });
    s.ask("scout all north 3000 2000").unwrap();
    s.until_over(20 * 1800);
    assert!(s.over(), "{:?}", s.news);
    assert_eq!(s.news.iter().filter(|n| n.contains("sees the player Somebody")).count(), 1, "{:?}", s.news);
    assert!(s.nearest > 165., "{}", s.nearest);
    assert!(s.fleet.snapshot().finds.iter().any(|f| f.what == scouts::finds::What::Player));
}
#[test]
fn it_is_written_down_and_gone_on_with() {
    let dir = std::env::temp_dir().join(format!("scouted-fleet-{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&dir);
    let begin = || { let mut s = Sim::new(0, 0, 1., &CAN); s.fleet = fleet::Fleet::new(None).with_scouted(dir.clone()); for i in 0..2 { s.join(&format!("S{i}"), [0., 70., 0.], 432, 4., &CAN); } hut(&mut s, [20, 20]); s.run(20); s };
    let mut s = begin();
    s.ask("scout all 0 0 800").unwrap();
    let first = s.until_over(20 * 900);
    s.fleet.scouted_done();
    let list = std::fs::read_to_string(dir.join("test.finds.txt")).unwrap();
    assert!(list.contains("1 finds") && list.contains("sure base at"), "{list}");
    assert!(std::fs::read(dir.join("test.png")).unwrap().starts_with(b"\x89PNG"));
    drop(s);
    let mut s = begin();
    assert!(s.news.iter().any(|n| n.contains("known from before")), "{:?}", s.news);
    s.ask("scout all 0 0 800").unwrap();
    assert!(s.until_over(20 * 900) < first / 3 && !s.news.iter().any(|n| n.contains(" found ")), "{:?}", s.news);
    let _ = std::fs::remove_dir_all(&dir);
}
#[test]
fn players_are_kept_only_by_scouts_and_not_for_long() {
    let dir = std::env::temp_dir().join(format!("scouted-players-{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&dir);
    std::fs::create_dir_all(&dir).unwrap();
    let old = |name: &str| format!("{{\"k\":\"scouted\",\"v\":1,\"server\":\"x\"}}\n{{\"k\":\"player\",\"dim\":\"minecraft:overworld\",\"other\":\"{name}\",\"at\":[1,2,3],\"t\":5,\"when\":1000,\"by\":\"S0\",\"gliding\":false}}\n");
    // Seen long ago, here and on another server.
    std::fs::write(dir.join("test.jsonl"), old("Longago")).unwrap();
    std::fs::write(dir.join("other.jsonl"), old("Elsewhere")).unwrap();
    let begin = |days: Option<u64>| { let mut s = Sim::new(0, 0, 1., &CAN); s.fleet = fleet::Fleet::new(None).with_scouted(dir.clone()); if let Some(d) = days { s.fleet = std::mem::replace(&mut s.fleet, fleet::Fleet::new(None)).with_players_for(d); } for i in 0..2 { s.join(&format!("S{i}"), [0., 70., 0.], 432, 4., &CAN); } s };
    let all = || ["test.jsonl", "test.finds.txt", "test.finds.json", "other.jsonl"].map(|f| std::fs::read_to_string(dir.join(f)).unwrap_or_default()).concat();
    let mut s = begin(None);
    s.players.push(Player { name: "Somebody".into(), p: [100., 70., 60.] });
    s.run(20 * 30);
    s.fleet.scouted_done();
    assert!(!all().contains("Longago") && !all().contains("Elsewhere"), "{}", all());
    // They stand beside the bots, and nobody is out.
    let seen = |s: &Sim| s.fleet.scouted().lock().unwrap().dims.values().map(|d| d.players.len()).sum::<usize>();
    assert_eq!(seen(&s), 0);
    s.players[0].p = [100., 70., -700.];
    s.ask("scout all 0 0 900").unwrap();
    s.until_over(20 * 1200);
    s.run(200);
    s.fleet.scouted_done();
    assert!(seen(&s) > 0 && all().contains("Somebody") && std::fs::read_to_string(dir.join("test.finds.txt")).unwrap().contains("Somebody"), "{:?} {}", s.news, seen(&s));
    let land = s.fleet.scouted().lock().unwrap().dims.values().map(|d| d.cells.len()).sum::<usize>();
    assert!(s.fleet.forget_players().unwrap().contains("forgotten. Every other"));
    s.fleet.scouted_done();
    assert!(!all().contains("Somebody") && dir.join("test.finds.txt").exists() && dir.join("test.png").exists() && seen(&s) == 0);
    assert!(!s.fleet.snapshot().finds.iter().any(|f| f.what == scouts::finds::What::Player));
    drop(s);
    // The land is still there. And whoever wants none of it kept says so.
    let mut s = begin(Some(0));
    s.run(20);
    assert_eq!(s.fleet.scouted().lock().unwrap().dims.values().map(|d| d.cells.len()).sum::<usize>(), land);
    s.players.push(Player { name: "Somebody".into(), p: [100., 70., -700.] });
    s.ask("scout all 0 0 900 again").unwrap();
    s.until_over(20 * 1200);
    s.fleet.scouted_done();
    assert!(!all().contains("Somebody") && s.news.iter().any(|n| n.contains("sees the player Somebody")), "{:?}", s.news);
    let _ = std::fs::remove_dir_all(&dir);
}
#[test]
fn a_stop_stops_scouts() {
    let mut s = Sim::new(3, 432, 4., &CAN);
    s.ask("scout all 0 0 2500").unwrap();
    s.run(20 * 60);
    s.ask("stop").unwrap();
    s.run(20 * 60);
    assert!(s.bots.iter().all(|b| b.alive && !b.gliding), "{:?}", s.news);
}
