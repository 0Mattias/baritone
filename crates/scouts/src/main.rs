//! `scouts`: reads what scouts have written down, and tells and draws what is in it.
//!
//! ```text
//! scouts finds FILE... [--dim NAME] [--json] [--least 0.5]
//! scouts map FILE... --out MAP.png [--scale 1] [--age] [--plain] [--dim NAME]
//! ```

use scouts::{finds, map, world::World};
use std::io::BufReader;
use std::path::PathBuf;

fn main() { if let Err(e) = run(std::env::args().skip(1).collect()) { eprintln!("{e}"); std::process::exit(1); } }

fn run(a: Vec<String>) -> Result<(), String> {
    let mut it = a.into_iter();
    let what = it.next().unwrap_or_default();
    let (mut files, mut dim, mut json, mut least, mut out, mut scale, mut age, mut plain) = (vec![], "minecraft:overworld".to_string(), false, finds::LEAST, None, 1usize, false, false);
    while let Some(k) = it.next() {
        let mut v = || it.next().ok_or(format!("{k} needs a value"));
        match k.as_str() {
            "--dim" => { let d = v()?; dim = if d.contains(':') { d } else { format!("minecraft:{d}") }; }
            "--json" => json = true,
            "--least" => least = v()?.parse().map_err(|_| "--least needs a number")?,
            "--out" => out = Some(PathBuf::from(v()?)),
            "--scale" => scale = v()?.parse().map_err(|_| "--scale needs a number")?,
            "--age" => age = true,
            "--plain" => plain = true,
            _ if k.starts_with("--") => return Err(format!("what is {k}?")),
            _ => files.push(k),
        }
    }
    if files.is_empty() { return Err("scouts finds FILE..., or scouts map FILE... --out MAP.png".into()); }
    let mut w = World::default();
    for f in &files { w.read(BufReader::new(std::fs::File::open(f).map_err(|e| format!("{f}: {e}"))?)).map_err(|e| format!("{f}: {e}"))?; }
    let l: Vec<finds::Find> = finds::finds(&w, &dim).into_iter().filter(|f| f.sure >= least).collect();
    match what.as_str() {
        "finds" if json => println!("{}", serde_json::to_string(&l).map_err(|e| e.to_string())?),
        "finds" => { println!("{} chunks, {} finds", w.dim(&dim).map_or(0, |d| d.cells.len()), l.len()); for (i, f) in l.iter().enumerate() { println!("{:3}. {}", i + 1, f.text()); } }
        "map" => {
            let d = w.dim(&dim).ok_or("nobody has seen anything there")?;
            let mut p = map::draw(d, map::frame(d, None).ok_or("nobody has seen anything there")?, scale, age, None);
            if !plain { p.mark(&l); }
            let o = out.ok_or("--out says where to put the picture")?;
            std::fs::write(&o, p.png()).map_err(|e| format!("{}: {e}", o.display()))?;
        }
        _ => return Err(format!("what is {what}? finds or map")),
    }
    Ok(())
}
