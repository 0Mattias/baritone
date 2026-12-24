//! One flight over flat land written down, tick by tick, for a film. Without a seed it looks for one that shows the move well,
//! so a film is an example and no measurement.
use crate::{sky::Net, souls::Style, trials::{self, Case, Frame, Guard, Split}};
use swarm_train::{mind::Kind, world::{Land, World}};

fn case(what: &str) -> Case { let (n, k) = match what { "pack" => (8, 4), "swap" => (6, 1), "escort" => (4, 2), _ => (4, 1) }; Case { kind: 1, net: Net { range: 160., ping: 2, shake: 0.1 }, n, k } }

fn fly(w: &World, what: &str, seed: u64) -> (trials::Outcome, Vec<Frame>) {
    let (c, mut f) = (case(what), vec![]);
    let o = match what {
        "lost" => trials::lost(w, &c, true, seed, Some(&mut f)),
        "escort" => trials::escort(w, &c, &[Style::Diver, Style::Stern], Guard::Escort, seed, Some(&mut f)),
        "pack" => trials::pack(w, &c, &[Kind::Line, Kind::Swoop, Kind::Hug, Kind::High], Split::Pack, seed, Some(&mut f)),
        "swap" => trials::swap(w, &c, 500., 80, 2, seed, Some(&mut f)),
        _ => panic!("lost, escort, pack or swap"),
    };
    (o, f)
}
fn when(f: &[Frame], what: &str) -> Vec<usize> { f.iter().enumerate().filter(|(_, x)| x.says.iter().any(|s| s.starts_with(what))).map(|x| x.0).collect() }

pub fn make(a: &[String]) {
    let what = a[0].as_str();
    let w = World::new(Land::Flat, 1);
    let seeds: Vec<u64> = a.get(1).map_or((0..80).collect(), |s| vec![s.parse().expect("a number")]);
    for seed in seeds {
        let (o, f) = fly(&w, what, seed);
        let (hit, blow) = (when(&f, "touch"), when(&f, "struck ward"));
        eprintln!("{seed}: {} good {} when {:?} frames {} hits {:?} blows {:?} lost {}", o.note, o.good, o.when, f.len(), &hit[..hit.len().min(8)], &blow[..blow.len().min(6)], o.lost);
        if a.len() < 2 { continue; }
        let names = |n: usize, s: &str| (1..=n).map(|i| format!("{s}{i}")).collect::<Vec<_>>();
        println!("{}", serde_json::json!({"bots": names(f[0].bots.len(), "bot"), "souls": f[0].souls.len(), "what": what}));
        let r = |v: [f64; 3]| v.map(|x| (x * 1000.).round() / 1000.);
        // Of forty minutes, the first time that somebody is relieved.
        let over = f.iter().position(|x| x.says.iter().any(|s| s.contains("taking over"))).filter(|_| what == "swap");
        for x in f.iter().skip(over.map_or(0, |i| i.saturating_sub(120))).take(if over.is_some() { 1800 } else { usize::MAX }) { println!("{}", serde_json::json!({"b": x.bots.iter().map(|b| (r(b.0), r(b.1), b.2, b.3, b.4)).collect::<Vec<_>>(), "s": x.souls.iter().map(|b| (r(b.0), r(b.1), b.2, b.3)).collect::<Vec<_>>(), "say": x.says, "do": x.jobs})); }
    }
}
