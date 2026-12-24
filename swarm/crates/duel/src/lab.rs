//! One whole fight, with the bots led by the real planner over the real messages.
use crate::{arena::{Arena, End, Fighter, Kit}, foe::{Foe, Skill}, world::World};
use std::collections::VecDeque;
use std::f64::consts::{PI, TAU};
use swarm_link::{Act, Down, Fit, Order as Line, Saw, State, Up, VERSION, Vec3};
use swarm_pilot::{Fix, air::Rng, geo::*, soar::{self, Soar}, steer, strike::{Do, Eye, Item, Order, Role, Say, Set, Strike}};
use swarm_planner::{Planner, Rules, fight::{Fight, Play, Settings}, intercept::{How, Intercept, Settings as Net}};

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Start { Ring, Camp, Tail, Above }
#[derive(Clone, Debug)]
pub struct Setup { pub n: usize, pub start: Start, pub foes: Vec<Skill>, pub range: f64, pub ping: i32, pub foe_ping: i32, pub shake: f64, pub ticks: i64, pub kit: Kit, pub foe_kit: Kit }
#[derive(Clone, Debug)]
pub enum Plan { /** Today's swarm, which goes on after a hit, with a sword. */ Today, /** The same, climbing and diving to catch up. */ Climb, Fight(Set, Settings) }

#[derive(Clone, Debug, Default)]
pub struct Outcome {
    pub first: Option<i64>, /** Everybody they were after was killed by a bot, off the ground. */ pub out: bool, pub ended: i64, /** Killed, on the ground too or by the ground. */ pub dead: bool, pub dug: bool,
    pub lost: u32, pub fell: u32, pub hits: u32, pub shots: u32, pub smashes: u32, pub pops: u32, pub won_pops: u32, pub rockets: f64, pub apples: f64, pub dealt: f64, pub took: f64, pub whys: Vec<&'static str>, pub plays: Vec<(i64, Play)>, pub kill: &'static str,
}
pub struct Frame { pub t: i64, pub who: Vec<(Vec3, Vec3, Vec3, f64, f64, bool, bool, bool, &'static str)>, pub arrows: Vec<Vec3> }

fn name(i: usize) -> String { format!("bot{}", i + 1) }
fn foe(i: usize) -> String { format!("foe{}", i + 1) }

pub fn fight(s: &Setup, plan: &Plan, w: &World, seed: u64, ways: &[Vec3], mut film: Option<&mut Vec<Frame>>) -> Outcome {
    let g = &mut Rng::new(seed);
    let (floor, roof) = w.span();
    let spot = [g.range(0., 2048.), 0., g.range(0., 2048.)];
    let base = if w.open() { 90. } else { 0. };
    let free = |mut p: Vec3| { p[1] = (w.top(p[0], p[2]) + base).max(p[1]).min(w.under(p[0], p[2]) - 6.); let mut k = 0; while w.touches(p, [0.; 3], 2.) && k < 60 { p[0] += 7.; p[1] = (w.top(p[0], p[2]) + if w.open() { 60. } else { 12. }).max(p[1].min(w.under(p[0], p[2]) - 6.)).min(w.under(p[0], p[2]) - 4.); k += 1; } p };
    let mid = if w.open() { w.low + base } else { (floor + roof) / 2. };
    let head = free([spot[0], mid, spot[2]]);
    let phase = g.range(0., TAU);
    let mut f = vec![];
    for i in 0..s.n {
        let (k, n) = (i as f64, s.n as f64);
        let d = match s.start {
            Start::Ring => { let a = phase + k * TAU / n; [80. * a.cos(), 10., 80. * a.sin()] }
            Start::Camp => [300. + 12. * (k - (n - 1.) / 2.), 20., (k - (n - 1.) / 2.) * 12.],
            Start::Tail => [-90. - g.range(0., 60.), 0., (k - (n - 1.) / 2.) * 25.],
            Start::Above => [30. * (phase + k).cos(), 60., 30. * (phase + k).sin()],
        };
        let p = free(add(add(head, d), [g.range(-6., 6.), g.range(-6., 6.), g.range(-6., 6.)]));
        let v = mul(unit([head[0] - p[0], 0., head[2] - p[2]]), 1.6);
        let mut x = Fighter::new(p, v, s.kit, s.ping);
        if !matches!(plan, Plan::Fight(..)) { x.off = Item::Rocket; x.hold = Item::Sword; } // that's how they fly today
        f.push(x);
    }
    for (i, _) in s.foes.iter().enumerate() { let mut x = Fighter::new(free(add(head, [0., 0., 14. * i as f64])), [1.6, 0., 0.], s.foe_kit, s.foe_ping); x.hold = Item::Sword; f.push(x); }
    let n = s.n;
    let all = f.len();
    let side: Vec<u8> = (0..all).map(|i| (i >= n) as u8).collect();
    let mut a = Arena::new(w, f, side, s.range, s.shake, seed);
    let mut foes: Vec<Foe> = s.foes.iter().enumerate().map(|(i, k)| Foe::new(*k, seed ^ (i as u64 * 977))).collect();

    let mut planner = Planner::new(Rules { hp: 0., ..Rules::default() });
    let names: Vec<String> = (0..foes.len()).map(foe).collect();
    let net = |w: &World| { let mut x = Net::new("foe1"); (x.floor, x.roof) = w.span(); x.touches = u32::MAX; x.how = How::Net; x.min = x.min.min(n); x };
    let mut job = match plan { Plan::Fight(_, set) => planner.add(Fight::new(Settings { targets: names.clone(), ..set.clone() })), _ => planner.add(Intercept::new(net(w))) };
    for i in 0..n { let can: Vec<String> = match plan { Plan::Fight(..) => vec!["fly", "land", "strike"], Plan::Climb => vec!["fly", "meet", "land", "soar"], Plan::Today => vec!["fly", "meet", "land"] }.into_iter().map(String::from).collect(); let _ = planner.hear(Up::Hello { v: VERSION, bot: name(i), name: name(i), can }, 0); }
    // The planner has watched it for a moment already.
    for k in 0..12i64 { for j in 0..foes.len() { let q = sub(a.f[n + j].p, mul(a.f[n + j].v, (12 - k) as f64)); if (0..n).any(|i| len(sub(a.f[i].p, q)) < s.range) { let _ = planner.hear(Up::Saw(Saw { bot: name(0), t: k - 12, other: names[j].clone(), p: q, gliding: true }), 0); } } }

    let up = (s.ping / 2) as i64;
    let mut downs: VecDeque<(i64, Line)> = VecDeque::new();
    let mut ups: VecDeque<(i64, Up)> = VecDeque::new();
    let mut have: Vec<Option<Line>> = vec![None; n];
    let mut pilots: Vec<Strike> = (0..n).map(|_| Strike::new(if let Plan::Fight(set, _) = plan { *set } else { Set::default() })).collect();
    let mut says = vec![Say::default(); all];
    let mut swings = vec![0i64; n];
    let mut told = (0usize, vec![0u32; all]);
    let mut out = Outcome::default();
    let mut near = vec![(1e3f64, String::new()); n];
    let sees = |a: &Arena, i: usize, j: usize| -> Option<Eye> { a.eye(i, j) };

    for t in 1..=s.ticks {
        let mut all_do: Vec<Do> = vec![];
        // The bots.
        for i in 0..n {
            let x = &a.f[i];
            let idle = Do { look: x.look, hold: None, hit: false, click: false, keep: false, stow: false, jump: false };
            if !x.up() { all_do.push(idle); continue; }
            let order = have[i].as_ref().filter(|o| t <= o.until);
            let me = x.me(w);
            let mut d = match order.map(|o| &o.act) {
                Some(Act::Strike { other, at, vel, from, role, due, need, shoot }) => {
                    let j = n + other[3..].parse::<usize>().expect("a name from here") - 1;
                    let o = Order { role: match role.as_str() { "rest" => Role::Rest, "hold" => Role::Hold, _ => Role::Strike }, told: Fix { at: *at, vel: *vel, t: *from }, due: *due, need: *need as f64, shoot: *shoot };
                    let others: Vec<Eye> = (n..all).filter(|k| a.f[*k].up()).filter_map(|k| sees(&a, i, k)).collect();
                    let (d, say) = pilots[i].tick(&me, &o, sees(&a, i, j).as_ref(), &others, t);
                    says[i] = say;
                    d
                }
                Some(act) => {
                    // Today's way.
                    let eye = sees(&a, i, n).filter(|_| matches!(act, Act::Meet { .. }));
                    let mut d = idle;
                    let mut fire = false;
                    if !x.gliding { d.jump = !x.grounded || t % 2 == 0; d.look = unit([x.look[0], 0.5, x.look[2]]); }
                    else if let Some(m) = matches!(plan, Plan::Climb).then(|| soar::steer(&soar::Me { at: me.at, vel: me.vel, burning: me.burning > 0, ground: me.ground, room: me.room }, act, eye.map(|e| soar::lost(e.fix, t)), eye.map(|e| soar::lost(e.steady, t)), t, &Soar::default())).flatten() { d.look = m.look; fire = !m.coast; }
                    else if let Some(l) = steer(x.p, act, eye.map(|e| e.fix), t) { d.look = l; fire = !matches!(act, Act::Fly { vel, .. } if len(*vel) < 0.3) || x.v[0].hypot(x.v[2]) < 0.9; }
                    if fire && me.can_fire && me.burning <= 0 { d.hold = Some(Item::Rocket); d.click = true; }
                    if let Some(e) = eye && t >= swings[i] && swarm_pilot::strike::gap(x.eyes(), e.fix.at, 0.6) < 2.9 { d.hit = true; d.hold = None; d.click = false; d.look = unit(sub(add(e.fix.at, [0., 0.3, 0.]), x.eyes())); swings[i] = t + 13; }
                    d
                }
                None => Do { look: unit([x.v[0], 0., x.v[2]]), ..idle },
            };
            if x.gliding && !d.hit {
                let boosted = x.burn > 0 || d.hold == Some(Item::Rocket) && d.click;
                d.look = a.steer_clear(i, d.look, boosted);
            }
            all_do.push(d);
        }
        for j in 0..foes.len() { let d = if a.f[n + j].up() { foes[j].play(&a, n + j, ways) } else { all_do[0] }; all_do.push(d); }
        let before = a.blows.len();
        a.tick(&all_do);

        // What the planner hears, a little late.
        for i in 0..n {
            if !a.f[i].up() { if have[i].take().is_some() { ups.push_back((t + up, Up::Bye { bot: name(i), t, why: "died".into() })); } continue; }
            if t & 1 == 0 {
                for j in n..all { if let Some((at, p, gl)) = a.saw(i, j) { ups.push_back((t + 1, Up::Saw(Saw { bot: name(i), t: at, other: names[j - n].clone(), p, gliding: gl }))); } }
                let x = &a.f[i];
                let fit = matches!(plan, Plan::Fight(..)).then(|| Fit { extra: x.extra as f32, totems: x.kit.totems, apples: x.kit.apples, arrows: x.kit.arrows, eta: says[i].eta, blow: says[i].blow as f32 });
                ups.push_back((t + 1, Up::State(State { bot: name(i), t, p: x.p, v: x.v, look: None, hp: x.hp as f32, gliding: x.gliding, rockets: x.kit.rockets, wing: x.wing as u32, order: 0, trip: None, fit })));
            }
        }
        for b in a.blows[before..].iter().filter(|b| b.on >= n) {
            out.hits += 1; if b.what == "mace" { out.smashes += 1; }
            out.first = out.first.or(Some(t));
            if b.kill { out.kill = b.what; }
            ups.push_back((t + up + 1, Up::Touch { bot: name(b.by), t, other: names[b.on - n].clone() }));
            ups.push_back((t + up + 1, Up::Foe(swarm_link::Foe { bot: name(b.by), t, other: names[b.on - n].clone(), hp: Some((a.f[b.on].hp + a.f[b.on].extra) as f32), pops: a.f[b.on].pops, hurt: Some(b.t), blow: b.fall as f32 })));
        }
        if t % 10 == 0 { for j in n..all { if a.f[j].up() { ups.push_back((t + up + 1, Up::Foe(swarm_link::Foe { bot: name(told.0), t, other: names[j - n].clone(), hp: Some((a.f[j].hp + a.f[j].extra) as f32), pops: a.f[j].pops, hurt: None, blow: 0. }))); } } told.0 = (told.0 + 1) % n; }
        for j in n..all { if !a.f[j].up() && told.1[j] == 0 { told.1[j] = 1; ups.push_back((t + up + 1, Up::Gone(swarm_link::Gone { bot: name(0), t, at: t, other: names[j - n].clone(), how: "died".into(), p: a.f[j].p, v: a.f[j].v, gliding: true, ground: None }))); } }
        while ups.front().is_some_and(|m| m.0 <= t) { let (_, m) = ups.pop_front().expect("checked"); let _ = planner.hear(m, t); }
        let (d, _) = planner.tick(t);
        for d in d { if let Down::Order(o) = d { downs.push_back((t + 1, o)); } }
        while downs.front().is_some_and(|m| m.0 <= t) { let (_, o) = downs.pop_front().expect("checked"); let i = o.bot[3..].parse::<usize>().expect("a name") - 1; have[i] = Some(o); }
        if planner.stage(job).is_none_or(|x| x.over()) && !matches!(plan, Plan::Fight(..)) { job = planner.add(Intercept::new(net(w))); }

        if let Some(f) = film.as_deref_mut() { f.push(Frame { t, who: a.f.iter().enumerate().map(|(i, x)| (x.p, x.v, x.look, x.hp, x.extra, x.gliding, x.burn > 0, x.up(), says[i].doing)).collect(), arrows: a.arrows.iter().map(|x| x.p).collect() }); }
        if crate::env("DIVES", 0.) > 0. { for i in 0..n { let (x, e) = (&a.f[i], &a.f[n]); let g = swarm_pilot::strike::gap(x.eyes(), e.p, e.tall()); let d = sub(e.p, x.p); let m = &mut near[i]; if says[i].doing == "hitting" { println!("HIT  t {t} bot{i} {:4} gap {g:4.1} fall {:4.1} v {:4.2}/{:5.2} foe v {:4.2}/{:5.2} due {:?}", "", x.fall, x.v[0].hypot(x.v[2]), x.v[1], e.v[0].hypot(e.v[2]), e.v[1], have[i].as_ref().map(|o| if let Act::Strike { due, .. } = o.act { due - t } else { 0 })); m.0 = 1e3; }
            if g < m.0 { *m = (g, format!("t {t} bot{i} {:<14} gap {g:4.1} below {:5.1} level {:4.1} fall {:4.1} v {:4.2}/{:5.2} foe v {:4.2}/{:5.2} eta {:?} gliding {}", says[i].doing, -d[1], d[0].hypot(d[2]), x.fall, x.v[0].hypot(x.v[2]), x.v[1], e.v[0].hypot(e.v[2]), e.v[1], says[i].eta.map(|e| e - t), x.gliding)); }
            else if g > m.0 + 8. { if m.0 < 9. { println!("MISS {}", m.1); } *m = (1e3, String::new()); } if g > 25. { m.0 = 1e3; } } }
        out.ended = t;
        if a.f[n..].iter().all(|x| !x.up()) || a.f[..n].iter().all(|x| !x.up()) { break; }
    }
    let foes = &a.f[n..];
    out.dead = foes.iter().all(|x| matches!(x.end, End::Slain | End::Fell));
    out.out = foes.iter().all(|x| x.end == End::Slain);
    out.dug = foes.iter().any(|x| x.end == End::Dug);
    out.won_pops = foes.iter().map(|x| x.pops).sum();
    let bots = &a.f[..n];
    out.lost = bots.iter().filter(|x| !x.up()).count() as u32;
    out.fell = bots.iter().filter(|x| x.end == End::Fell).count() as u32;
    out.whys = bots.iter().filter(|x| !x.up()).map(|x| x.why).collect();
    out.shots = bots.iter().map(|x| x.shots).sum();
    out.pops = bots.iter().map(|x| x.pops).sum();
    out.rockets = bots.iter().map(|x| (s.kit.rockets - x.kit.rockets) as f64).sum::<f64>();
    out.apples = bots.iter().map(|x| x.ate as f64).sum::<f64>();
    out.dealt = bots.iter().map(|x| x.dealt).sum(); out.took = bots.iter().map(|x| x.took).sum();
    let _ = PI;
    out
}
