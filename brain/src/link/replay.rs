//! Plays what [`super::tap`] wrote down to a game once more, for a film. The game believes that it is on the server again. It only hears the
//! next bit when whoever makes the film says so, so a slow machine can take all the time that it needs for each picture.

use std::fs::File;
use std::io::{BufRead, BufReader, Read, Write};
use std::net::TcpListener;
use std::sync::{Arc, Mutex};
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{Duration, Instant};

pub struct Piece {
    pub t: u64,
    pub way: u8,
    pub bytes: Vec<u8>,
}

/// One after the other, without the rest in memory. A tape that was cut off ends where it was cut
pub struct Tape(BufReader<File>);

impl Tape {
    pub fn open(path: &str) -> std::io::Result<Tape> {
        Ok(Tape(BufReader::with_capacity(1 << 20, File::open(path)?)))
    }
}

impl Iterator for Tape {
    type Item = Piece;
    fn next(&mut self) -> Option<Piece> {
        let mut head = [0; 13];
        self.0.read_exact(&mut head).ok()?;
        let mut bytes = vec![0; u32::from_le_bytes(head[9..].try_into().unwrap()) as usize];
        self.0.read_exact(&mut bytes).ok()?;
        Some(Piece { t: u64::from_le_bytes(head[..8].try_into().unwrap()), way: head[8], bytes })
    }
}

/// The number of the connection with the most in it, because a game may have come and gone before
pub fn longest(path: &str) -> std::io::Result<usize> {
    let mut all = Vec::new();
    for p in Tape::open(path)? {
        match p.way {
            2 => all.push(0),
            _ => *all.last_mut().unwrap_or(&mut 0) += p.bytes.len(),
        }
    }
    Ok((0..all.len()).max_by_key(|&i| all[i]).unwrap_or(0))
}

/// The pieces of one connection
fn one(path: &str, which: usize) -> std::io::Result<impl Iterator<Item = Piece>> {
    let mut n = 0;
    Ok(Tape::open(path)?
        .map(move |p| {
            n += (p.way == 2) as usize;
            (n, p)
        })
        .skip_while(move |(n, _)| *n <= which)
        .take_while(move |(n, _)| *n == which + 1)
        .map(|x| x.1)
        .filter(|p| p.way < 2))
}

/// To the game, and where one packet ends and the next begins
struct Line {
    to: std::net::TcpStream,
    /// Bytes until the packet is over, once its length is known
    left: Option<u64>,
    len: (u64, u32),
    last: Instant,
}

impl Line {
    fn send(&mut self, bytes: &[u8]) -> std::io::Result<()> {
        let mut at = 0;
        while at < bytes.len() {
            if let Some(left) = self.left {
                let n = left.min((bytes.len() - at) as u64);
                at += n as usize;
                self.left = Some(left - n).filter(|&l| l > 0);
            } else {
                let b = bytes[at];
                at += 1;
                self.len.0 |= ((b & 0x7F) as u64) << (7 * self.len.1);
                self.len.1 += 1;
                if b & 0x80 == 0 {
                    self.left = Some(self.len.0).filter(|&l| l > 0);
                    self.len = (0, 0);
                }
            }
        }
        self.last = Instant::now();
        self.to.write_all(bytes)
    }

    /// The game leaves when it hears nothing for half a minute, and big pictures take longer than that
    fn still_here(&mut self) -> std::io::Result<()> {
        if self.left.is_none() && self.len.1 == 0 && self.last.elapsed() > Duration::from_secs(5) {
            self.last = Instant::now();
            self.to.write_all(&[10, 0, 0x27, 0, 0, 0, 0, 0, 0, 0, 7])?;
        }
        Ok(())
    }
}

/// The game connects to `port`. The one who makes the film connects to 25567, says `to MILLISECONDS`, and hears `at MILLISECONDS BYTES`
/// when the game has been sent all up to then
pub fn run(path: &str, port: u16) -> std::io::Result<()> {
    let which = longest(path)?;
    let door = TcpListener::bind(("127.0.0.1", port))?;
    let say = TcpListener::bind(("127.0.0.1", 25567))?;
    println!("ready, connection {which}");
    let (game, _) = door.accept()?;
    game.set_nodelay(true)?;
    let said = Arc::new(AtomicU64::new(0));
    let (mut from, count) = (game.try_clone()?, said.clone());
    std::thread::spawn(move || {
        let mut room = [0; 1 << 14];
        while let Ok(n @ 1..) = from.read(&mut room) {
            count.fetch_add(n as u64, Ordering::SeqCst);
        }
    });
    let mut game = Line { to: game, left: None, len: (0, 0), last: Instant::now() };
    let mut tape = one(path, which)?.peekable();
    let began = tape.peek().map_or(0, |p| p.t);
    // while the two greet each other, each has to wait for the other
    let mut heard = 0;
    let mut spoke = false;
    let mut patience = Duration::from_secs(5);
    while tape.peek().is_some_and(|p| p.t < began + 6000) {
        let p = tape.next().unwrap();
        if p.way == 1 {
            spoke = true;
            continue;
        }
        if std::mem::take(&mut spoke) {
            let since = Instant::now();
            while said.load(Ordering::SeqCst) == heard && since.elapsed() < patience {
                std::thread::sleep(Duration::from_millis(2));
            }
            // from then on they no longer take turns
            if said.load(Ordering::SeqCst) == heard {
                patience = Duration::from_millis(20);
            }
            std::thread::sleep(Duration::from_millis(60));
            heard = said.load(Ordering::SeqCst);
        }
        game.send(&p.bytes)?;
    }
    println!("greeted");
    let game = Arc::new(Mutex::new(game));
    let quiet = game.clone();
    std::thread::spawn(move || {
        while quiet.lock().unwrap().still_here().is_ok() {
            std::thread::sleep(Duration::from_millis(500));
        }
    });
    let (boss, _) = say.accept()?;
    boss.set_nodelay(true)?;
    let mut back = boss.try_clone()?;
    for line in BufReader::new(boss).lines() {
        let line = line?;
        let Some(to) = line.strip_prefix("to ").and_then(|t| t.trim().parse::<u64>().ok()) else { continue };
        let mut n = 0;
        while tape.peek().is_some_and(|p| p.t <= to) {
            let p = tape.next().unwrap();
            if p.way == 0 {
                game.lock().unwrap().send(&p.bytes)?;
                n += p.bytes.len();
            }
        }
        writeln!(back, "{} {to} {n}", if tape.peek().is_some() { "at" } else { "end" })?;
    }
    Ok(())
}

/// Where the player was and how it looked at the end of each of the game's ticks, from what the game told the server
pub fn poses(path: &str, out: &mut impl Write) -> std::io::Result<()> {
    let which = longest(path)?;
    let mut have: Vec<u8> = Vec::new();
    let (mut frames, mut playing) = (0, false);
    let (mut p, mut look, mut ground, mut sneaks, mut sprints, mut slot) = ([0.0f64; 3], [0.0f32; 2], false, false, false, 0u16);
    let mut swings = 0;
    writeln!(out, "t\tx\ty\tz\tyaw\tpitch\tground\tsneaks\tsprints\tslot\tswings")?;
    for piece in one(path, which)?.filter(|p| p.way == 1) {
        have.extend(&piece.bytes);
        let mut at = 0;
        while let Some((len, k)) = varint(&have[at..]) {
            let (from, to) = (at + k, at + k + len as usize);
            if have.len() < to {
                break;
            }
            let mut body = &have[from..to];
            at = to;
            frames += 1;
            if frames > 2 {
                // from here on each says first how long it is unpacked, and 0 if it isn't packed
                let Some((packed, k)) = varint(body) else { continue };
                if packed != 0 {
                    continue; // nothing that long is about how it moves
                }
                body = &body[k..];
            }
            let Some((id, k)) = varint(body) else { continue };
            let b = &body[k..];
            if !playing {
                playing = frames > 3 && id == 0x03;
                continue;
            }
            let f64_at = |i: usize| b.get(i..i + 8).map_or(0.0, |b| f64::from_be_bytes(b.try_into().unwrap()));
            let f32_at = |i: usize| b.get(i..i + 4).map_or(0.0, |b| f32::from_be_bytes(b.try_into().unwrap()));
            match id {
                0x1C | 0x1D => {
                    p = [f64_at(0), f64_at(8), f64_at(16)];
                    if id == 0x1D {
                        look = [f32_at(24), f32_at(28)];
                    }
                    ground = b.last().is_some_and(|f| f & 1 != 0);
                }
                0x1E => {
                    look = [f32_at(0), f32_at(4)];
                    ground = b.last().is_some_and(|f| f & 1 != 0);
                }
                0x1F => ground = b.last().is_some_and(|f| f & 1 != 0),
                // whose number, and then what it does
                0x28 => match varint(b).and_then(|(_, k)| varint(&b[k..])).map(|a| a.0) {
                    Some(0) => sneaks = true,
                    Some(1) => sneaks = false,
                    Some(3) => sprints = true,
                    Some(4) => sprints = false,
                    _ => {}
                },
                0x33 => slot = b.get(..2).map_or(0, |b| u16::from_be_bytes(b.try_into().unwrap())),
                0x3A => swings += 1,
                0x0B => {
                    writeln!(out, "{}\t{:.3}\t{:.3}\t{:.3}\t{:.1}\t{:.1}\t{}\t{}\t{}\t{slot}\t{swings}", piece.t, p[0], p[1], p[2], look[0], look[1], ground as u8, sneaks as u8, sprints as u8)?;
                    swings = 0;
                }
                _ => {}
            }
        }
        have.drain(..at);
    }
    Ok(())
}

fn varint(b: &[u8]) -> Option<(u32, usize)> {
    let mut n = 0;
    for (i, &x) in b.iter().take(5).enumerate() {
        n |= ((x & 0x7F) as u32) << (7 * i);
        if x & 0x80 == 0 {
            return Some((n, i + 1));
        }
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn numbers_of_any_length() {
        assert_eq!(varint(&[0x7F]), Some((127, 1)));
        assert_eq!(varint(&[0xAC, 0x02, 9]), Some((300, 2)));
        assert_eq!(varint(&[0xAC]), None);
    }

    /// A tape with one connection that comes to nothing and one that moves
    #[test]
    fn finds_the_player_on_a_tape() {
        let frame = |id: u8, body: &[u8], late: bool| {
            let mut b = if late { vec![0, id] } else { vec![id] };
            b.extend(body);
            let mut f = vec![b.len() as u8];
            f.extend(b);
            f
        };
        let mut go = Vec::new();
        for v in [1.5f64, 64.0, -7.25] {
            go.extend(v.to_be_bytes());
        }
        go.push(1);
        let mut said = frame(0, &[1], false);
        said.extend(frame(0, &[2], false));
        said.extend(frame(3, &[], true)); // that it has heard who it is
        said.extend(frame(3, &[], true)); // that it is all set up
        said.extend(frame(0x1C, &go, true));
        said.extend(frame(0x0B, &[], true));
        let mut tape = Vec::new();
        let mut put = |t: u64, way: u8, b: &[u8]| {
            tape.extend(t.to_le_bytes());
            tape.push(way);
            tape.extend((b.len() as u32).to_le_bytes());
            tape.extend(b);
        };
        put(1, 2, &[]);
        put(2, 1, &[1]);
        put(5, 2, &[]);
        let half = said.len() / 2;
        put(6, 1, &said[..half]);
        put(9, 1, &said[half..]);
        let path = std::env::temp_dir().join(format!("tape-{}", std::process::id()));
        std::fs::write(&path, tape).unwrap();
        let mut out = Vec::new();
        poses(path.to_str().unwrap(), &mut out).unwrap();
        std::fs::remove_file(path).unwrap();
        let text = String::from_utf8(out).unwrap();
        assert_eq!(text.lines().nth(1), Some("9\t1.500\t64.000\t-7.250\t0.0\t0.0\t1\t0\t0\t0\t0"));
        assert_eq!(text.lines().count(), 2);
    }
}
