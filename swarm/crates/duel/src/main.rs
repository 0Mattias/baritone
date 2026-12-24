//! `swarm-duel`: fights by the game's rules. See the README beside it.
mod arena;
#[path = "../../train/src/body.rs"]
#[allow(dead_code)]
mod body;
mod foe;
mod lab;
#[path = "../../train/src/mind.rs"]
#[allow(dead_code)]
mod mind;
#[path = "../../train/src/world.rs"]
#[allow(dead_code)]
mod world;

use arena::Kit;
use foe::{Skill, Style};
use lab::{Outcome, Plan, Setup, Start, fight};
use mind::Kind;
use std::sync::atomic::{AtomicUsize, Ordering};
use swarm_link::Vec3;
use swarm_pilot::{runner::Eyes, strike::Set};
use swarm_planner::fight::{Play, Settings};
use world::{Land, World};

pub fn env(name: &str, or: f64) -> f64 { std::env::var(name).ok().and_then(|v| v.parse().ok()).unwrap_or(or) }

#[derive(Clone)]
pub struct Task { pub s: Setup, pub land: usize, pub seed: u64 }

fn ways() -> Vec<Vec3> { let n = 200; (0..n).map(|i| { let y: f64 = 1. - 2. * (i as f64 + 0.5) / n as f64; let (q, a) = ((1. - y * y).sqrt(), i as f64 * 2.399963); [q * a.cos(), y, q * a.sin()] }).collect() }

pub fn run(tasks: &[Task], lands: &[World], plan: &(dyn Fn(&Task) -> Plan + Sync)) -> Vec<Outcome> {
    let next = AtomicUsize::new(0);
    let ways = &ways();
    let mut all: Vec<(usize, Outcome)> = std::thread::scope(|s| {
        let hands: Vec<_> = (0..std::thread::available_parallelism().map_or(4, |n| n.get())).map(|_| s.spawn(|| { let mut mine = vec![]; loop { let i = next.fetch_add(1, Ordering::Relaxed); let Some(t) = tasks.get(i) else { return mine }; mine.push((i, fight(&t.s, &plan(t), &lands[t.land], t.seed, ways, None))); } })).collect();
        hands.into_iter().flat_map(|h| h.join().expect("a fight")).collect()
    });
    all.sort_by_key(|a| a.0);
    all.into_iter().map(|a| a.1).collect()
}

pub fn skill(style: Style) -> Skill { Skill { style, react: 4, reload: 8, eat: 14., sight: 128., eyes: Eyes::Screen } }

fn line(name: &str, o: &[Outcome]) {
    let n = o.len() as f64;
    let pct = |f: &dyn Fn(&Outcome) -> bool| 100. * o.iter().filter(|x| f(x)).count() as f64 / n;
    let mean = |f: &dyn Fn(&Outcome) -> f64| o.iter().map(f).sum::<f64>() / n;
    let mut t: Vec<i64> = o.iter().filter(|x| x.out).map(|x| x.ended).collect(); t.sort();
    println!("{name:<26} out {:3.0}% (dead {:3.0}% dug {:2.0}%) after {:4.1} s | hit {:3.0}% hits {:4.1} shots {:3.0} smash {:4.1} pops {:3.1} | lost {:.2} (fell {:.2}) own pops {:.2} apples {:.1} rockets {:.0}", pct(&|x| x.out), pct(&|x| x.dead), pct(&|x| x.dug), t.get(t.len() / 2).map_or(f64::NAN, |t| *t as f64 / 20.), pct(&|x| x.first.is_some()), mean(&|x| x.hits as f64), mean(&|x| x.shots as f64), mean(&|x| x.smashes as f64), mean(&|x| x.won_pops as f64), mean(&|x| x.lost as f64), mean(&|x| x.fell as f64), mean(&|x| x.pops as f64), mean(&|x| x.apples), mean(&|x| x.rockets));
}

fn main() {
    let what = std::env::args().nth(1).unwrap_or_default();
    let lands: Vec<World> = [Land::Flat, Land::Peaks].map(|l| World::new(l, env("LANDS", 100.) as u64)).into();
    let each = env("EACH", 12.) as usize;
    let styles = [Style::Flee(Kind::Line), Style::Flee(Kind::Swoop), Style::Flee(Kind::High), Style::Flee(Kind::Any), Style::Ace, Style::Ground];
    let play = |p: &[Play]| Plan::Fight(Set { shot: (env("NEAR", 7.), env("FAR", 55.)), ..Set::default() }, Settings { plays: p.to_vec(), ..Settings::new(&[]) });
    match what.as_str() {
        "film" => {
            let k = env("KIND", 0.) as usize;
            let s = Setup { n: env("N", 4.) as usize, start: Start::Ring, foes: vec![skill(styles[k])], range: 320., ping: 0, foe_ping: 0, shake: 0.1, ticks: 2400, kit: Kit { arrows: env("ARROWS", 0.) as u32, wind: env("WIND", 0.) as u32, flight: env("FLIGHT", 3.) as u32, ..Kit::default() }, foe_kit: Kit::default() };
            let mut f = vec![];
            let o = fight(&s, &play(&[Play { group: env("GROUP", 1.) as u8, hold: env("HOLD", 3.) as u8 }]), &lands[0], env("SEED", 1.) as u64, &ways(), Some(&mut f));
            for x in f.iter().take(env("TO", 400.) as usize).skip(env("FROM", 0.) as usize) {
                let e = x.who[s.n];
                println!("{:4} foe {:5.0} {:4.0} {:5.0} v {:4.2}/{:5.2} hp {:4.1}+{:4.1} {}", x.t, e.0[0], e.0[1], e.0[2], e.1[0].hypot(e.1[2]), e.1[1], e.3, e.4, x.who[..s.n].iter().map(|b| { let d = swarm_pilot::geo::sub(b.0, e.0); format!("| {:3.0},{:4.0} {:4.1}/{:4.1} {}{} {:.0} {:<10.10}", d[0].hypot(d[2]), d[1], b.1[0].hypot(b.1[2]), b.1[1], if b.5 { "g" } else { "-" }, if b.6 { "*" } else { " " }, b.3 + b.4, b.8) }).collect::<Vec<_>>().join(" "));
            }
            println!("{o:?}");
        }
        _ => {
            let mut rows = vec![("today".to_string(), Plan::Today), ("climb".into(), Plan::Climb), ("chooses".into(), play(&swarm_planner::fight::PLAYS))];
            for group in [1, 2, 3] { for hold in [0, 3, 5, 8] { rows.push((format!("{group}/{hold}"), play(&[Play { group, hold }]))); } }
            for (label, plan) in rows {
                if std::env::var("ONLY").is_ok_and(|o| !o.split(',').any(|x| x == label.as_str())) { continue; }
                println!("== {label}");
                let mut all = vec![];
                for style in styles {
                    let tasks: Vec<Task> = (0..each * 4).map(|i| Task { s: Setup { n: env("N", 4.) as usize, start: [Start::Ring, Start::Camp, Start::Tail, Start::Above][i % 4], foes: vec![skill(style)], range: 320., ping: [0, 2, 4][i / 4 % 3], foe_ping: 2, shake: 0.1, ticks: 2400, kit: Kit { arrows: env("ARROWS", 0.) as u32, wind: env("WIND", 0.) as u32, flight: env("FLIGHT", 3.) as u32, ..Kit::default() }, foe_kit: Kit { totems: env("TOTEMS", 2.) as u32, ..Kit::default() } }, land: i % 2, seed: env("SEED", 1.) as u64 * 10_000 + i as u64 }).collect();
                    let o = run(&tasks, &lands, &|_| plan.clone());
                    if env("KINDS", 1.) > 0. { line(&format!("{style:?}"), &o); }
                    all.extend(o);
                }
                line("all", &all);
            }
        }
    }
}
