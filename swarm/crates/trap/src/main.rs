//! `swarm-trap plans FOLDER` writes every plan of a cage into a `schematics` folder. `swarm-trap try` plays it through.
mod rules;
use rules::{FLYING, FULL, Life, smash};
use swarm_link::Vec3;
use swarm_pilot::{air::{Rng, boost, glide}, geo::*};
use swarm_planner::cage::{AFTER, Cage, POSTS, falls};

/// What somebody who is back does.
#[derive(Clone, Copy, Debug, PartialEq)]
enum Does { /** Straight up and away on fireworks. */ Fly, /** Through the wall with a pickaxe. */ Dig, /** Throws a pearl over the wall. */ Pearl, /** Eats a chorus fruit, which puts it somewhere within 8 blocks. */ Chorus, /** Logs out again as fast as it can. */ Leave, /** Looks round first, for two seconds. */ Stare }
#[derive(Clone, Copy, Debug, PartialEq)]
enum Trap { /** Bots that dive at the place one after another, and no cage. */ Air, /** Open above. */ Open, /** With a lid that a fourth bot opens. */ Lid }
#[derive(Clone, Copy, Debug, Default, PartialEq)]
enum End { Dead, Out, Left, #[default] Alive }

struct Try { posts: [i32; 3], trap: Trap, does: Does, bots: usize, wind: bool, totems: u32, quick: bool, full: bool, ping: i64 }

/// From the moment it has joined. Everything is on one tick's clock, 20 a second.
fn play(s: &Try, seed: u64) -> (End, i64, u32) {
    let g = &mut Rng::new(seed);
    // The game protects it until its own has loaded.
    let load = 5 + g.below(56) as i64;
    let react = load + if s.quick { 2 + g.below(3) as i64 } else { 6 + g.below(10) as i64 } + if s.does == Does::Stare { 40 } else { 0 };
    let refill = if s.quick { 1 + g.below(2) as i64 } else { 6 + g.below(7) as i64 };
    // Whoever logs out in a fight is mostly hurt, and nobody heals while away.
    let mut life = Life::new(g.range(6., 20.), s.totems, refill, if s.full { FULL } else { FLYING });
    let mut p: Vec3 = [0.5, 1.2 + g.unit() * 0.8, 0.5];
    let (mut v, mut burning, mut gliding, mut pearl) = ([0f64; 3], 0, true, None::<i64>);
    // A bot sees that it moves, and steps off its post. Until it is clear of the edge takes four more ticks.
    let sees = load + 2 + s.ping / 2 + g.below(3) as i64;
    // An order takes a few ticks to come to anything, and obsidian 43.
    let open = if s.trap == Trap::Lid { sees + 3 + g.below(4) as i64 + 43 } else { 0 };
    // Height, speed, fallen, and when it steps off. The time of the hole is known 43 ticks ahead, so each goes when its fall ends right
    // after it, the lowest first. Nobody is right to the tick.
    let mut on: Vec<(f64, f64, f64, i64)> = s.posts.iter().zip(AFTER).take(s.bots).map(|(h, after)| (*h, falls(*h), after)).map(|(h, falls, after)| (h as f64, 0., 0., if s.trap == Trap::Lid { open + after - falls + g.below(3) as i64 } else { sees + 4 + g.below(3) as i64 })).collect();
    let mut air: Vec<(Vec3, Vec3, f64, bool, i64, i64)> = (0..s.bots).map(|i| { let a = i as f64 * std::f64::consts::TAU / s.bots as f64; ([28. * a.cos(), 25. + 12. * i as f64, 28. * a.sin()], [-a.sin(), 0., a.cos()], 0., false, 0, 0) }).collect();
    let wall = s.trap != Trap::Air;
    for t in 0..600 {
        life.tick();
        if t >= load {
            if s.does == Does::Leave && t >= react { return (End::Left, t, life.popped); }
            let act = t >= react;
            let down = p[1] <= 0.;
            if down { p[1] = 0.; }
            match s.does {
                Does::Dig if wall => if t >= react + if s.quick { 43 } else { 86 } + 5 { /* one block is enough for whoever glides out */ return (End::Out, t, life.popped); },
                Does::Pearl if act && pearl.is_none() && t >= open => pearl = Some(t + 42),
                Does::Chorus if act && pearl.is_none() => pearl = Some(t + 32),
                _ => {}
            }
            if pearl.is_some_and(|at| t >= at) { return (End::Out, t, life.popped); }
            let flies = act && !matches!(s.does, Does::Dig | Does::Pearl | Does::Chorus) || act && !wall;
            // Once it stands it has to jump, and press jump again in the air, before a firework does anything.
            if down { gliding = false; if flies { v = [0., 0.42, 0.]; } else { v = [0.; 3]; } }
            else if !gliding { v[1] = (v[1] - 0.08) * 0.98; if flies && v[1] < 0.25 { gliding = true; } }
            if gliding && !down {
                let look = if flies { if wall && p[1] < 3. { [0., 1., 0.] } else { unit([0.8, 0.5, 0.3]) } } else { [1., 0., 0.] };
                if flies && burning <= 0 { burning = 26; }
                v = glide(v, look);
                if burning > 1 && burning < 25 { v = boost(v, look, 1.); }
                burning -= 1;
            }
            p = add(p, v);
            if wall && p[1] < 2. { p[0] = 0.5; p[2] = 0.5; }
            if p[1] < 0. { p[1] = 0.; }
            if t < open && p[1] > if gliding { 1.4 } else { 0.2 } { p[1] = if gliding { 1.4 } else { 0.2 }; v[1] = v[1].min(0.); }
        }
        let tall = if gliding { 0.6 } else { 1.8 };
        let far = |eye: Vec3| { let d = [(eye[0] - p[0]).abs() - 0.3, (eye[1] - p[1] - tall).max(p[1] - eye[1]).max(0.), (eye[2] - p[2]).abs() - 0.3]; d[0].max(0.).hypot(d[1]).hypot(d[2].max(0.)) };
        if wall {
            for b in &mut on {
                if t < b.3 { continue; }
                b.1 = (b.1 - 0.08) * 0.98;
                if b.1 < 0. { b.2 -= b.1; }
                b.0 += b.1;
                if t < open && b.0 <= 3. { b.0 = 3.; b.1 = 0.; b.2 = 0.; continue; } // it stands on the lid
                if b.0 < -0.5 || b.2 == 0. && b.1 <= 0. && b.0 <= 0. { b.3 = i64::MAX; continue; }
                if t > load && t >= open && b.1 < 0. && far([0.5, b.0 + 1.62, 0.5]) <= 3. {
                    if life.hit(smash(b.2)) { if s.wind { b.1 = 2.21; b.2 = 0.; } else { b.3 = i64::MAX; } } else if b.0 <= 0. { b.3 = i64::MAX; }
                }
                if b.0 <= 0. { b.3 = i64::MAX; }
            }
        } else {
            for (q, u, fell, dives, burn, ready) in &mut air {
                let to = sub(p, *q);
                if q[1] < p[1] + 1.5 || q[1] < 4. { *dives = false; } else if q[1] > p[1] + 28. && t >= *ready { *dives = true; }
                let look = if *dives { unit(add(to, mul(v, len(to) / 1.8))) } else { let flat = unit([to[0], 0., to[2]]); let away = if len([to[0], 0., to[2]]) > 45. { flat } else { unit([u[0], 0., u[2]]) }; unit([away[0] * 0.6, 0.8, away[2] * 0.6]) };
                *u = glide(*u, look);
                if !*dives && *burn <= 0 { *burn = 26; }
                if *burn > 0 && !*dives { *u = boost(*u, look, 1.); }
                *burn -= 1;
                *q = add(*q, *u);
                if u[1] > -0.5 { *fell = f64::min(*fell, 1.); } else { *fell -= u[1]; }
                if t > load && *dives && *fell > 3. && far(add(*q, [0., 0.4, 0.])) <= 2.6 { life.hit(smash(*fell)); *fell = 0.; *dives = false; u[1] = 0.; *ready = t + 33; }
            }
        }
        if life.dead() { return (End::Dead, t, life.popped); }
        if p[1] > 26. || len([p[0], 0., p[2]]) > 40. { return (End::Out, t, life.popped); }
    }
    (End::Alive, 600, life.popped)
}

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    match args.first().map(String::as_str) {
        Some("plans") => {
            let to = std::path::PathBuf::from(args.get(1).expect("a folder"));
            std::fs::create_dir_all(&to).expect("the folder");
            let all = Cage::all();
            for c in &all { for open in [false, true] { std::fs::write(to.join(c.file(open)), c.plan(open)).expect("the file"); } }
            println!("{} sizes in {}, each with and without the hole. The smallest needs {:?}, the largest {:?}", all.len(), to.display(), all[0].need(), all[all.len() - 1].need());
        }
        Some("try") => table(),
        Some("posts") => posts(),
        _ => eprintln!("swarm-trap plans FOLDER | try | posts"),
    }
}

fn table() {
    const N: u64 = 4000;
    let run = |s: &Try| { let mut n = [0u32; 4]; let mut when = 0; for k in 0..N { let (e, t, _) = play(s, 77_000 + k); n[e as usize] += 1; if e == End::Dead { when += t; } } (n.map(|x| 100. * x as f64 / N as f64), when as f64 / n[0].max(1) as f64) };
    let ways = [Does::Fly, Does::Stare, Does::Dig, Does::Pearl, Does::Chorus, Does::Leave];
    for (quick, who) in [(false, "a person"), (true, "a program that reacts in 2 to 4 ticks")] {
        println!("\n{who}: killed before it got out, in percent, by what it does and with 0 / 1 / 2 / 4 totems");
        println!("{:<38} {}", "", ways.map(|d| format!("{:<20}", format!("{d:?}"))).join(""));
        for (name, trap, bots, wind, full, ping) in [("circling, 4 bots", Trap::Air, 4, false, false, 0), ("open cage, 3 on posts", Trap::Open, 3, false, false, 0), ("lid, 1 on the lowest post", Trap::Lid, 1, false, false, 0), ("lid, 3 on posts", Trap::Lid, 3, false, false, 0), ("lid, 3 with wind burst 3", Trap::Lid, 3, true, false, 0), ("lid, 3, and it wears a chestplate", Trap::Lid, 3, false, true, 0), ("lid, 3 wind burst, chestplate", Trap::Lid, 3, true, true, 0), ("lid, 3, 300 ms of ping", Trap::Lid, 3, false, false, 6)] {
            let row = ways.map(|does| format!("{:<20}", [0, 1, 2, 4].map(|totems| format!("{:.0}", run(&Try { posts: POSTS, trap, does, bots, wind, totems, quick, full, ping }).0[0])).join(" / ")));
            println!("{name:<38} {}", row.join(""));
        }
    }
}

/// How high the posts should be.
fn posts() {
    for posts in [[8, 13, 19], [10, 17, 25], [12, 20, 29], [12, 22, 34], [14, 24, 36], [16, 28, 42], [20, 32, 46]] {
        let mut line = format!("{posts:?}");
        for full in [false, true] { for quick in [false, true] { for totems in [1, 2] {
            let n = (0..4000).filter(|k| play(&Try { posts, trap: Trap::Lid, does: [Does::Fly, Does::Stare, Does::Dig][*k as usize % 3], bots: 3, wind: false, totems, quick, full, ping: 0 }, *k).0 == End::Dead).count();
            line += &format!("  {}{} {totems}: {:.0}%", if full { "plate " } else { "elytra " }, if quick { "quick" } else { "person" }, n as f64 / 40.);
        } } }
        println!("{line}");
    }
}
