//! Stands between the game and the server and writes down all that goes through, so that a run can be looked at again later from any side.
//! What it writes to its standard output, one after the other: 8 bytes of milliseconds, 1 byte for the way (0 to the game, 1 to the server,
//! 2 a new connection), 4 bytes of length, and the bytes. All numbers with the low byte first.

use std::io::{Read, Write};
use std::net::{Shutdown, TcpListener, TcpStream};
use std::sync::mpsc::{RecvTimeoutError, Sender, channel};
use std::time::{Duration, Instant};

pub fn run(port: u16, server: &str) -> std::io::Result<()> {
    let door = TcpListener::bind(("127.0.0.1", port))?;
    let began = Instant::now();
    // so that the tapes of several bots can be laid side by side
    eprintln!("began {}", std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis()));
    let (tell, heard) = channel::<(u64, u8, Vec<u8>)>();
    std::thread::spawn(move || {
        let mut out = std::io::BufWriter::with_capacity(1 << 16, std::io::stdout().lock());
        loop {
            let (t, way, bytes) = match heard.recv_timeout(Duration::from_secs(1)) {
                Ok(piece) => piece,
                Err(RecvTimeoutError::Timeout) if out.flush().is_ok() => continue,
                Err(_) => return,
            };
            let head = [&t.to_le_bytes()[..], &[way], &(bytes.len() as u32).to_le_bytes()].concat();
            if out.write_all(&head).and_then(|()| out.write_all(&bytes)).is_err() {
                return; // nobody writes it down any more, but the game goes on
            }
        }
    });
    for game in door.incoming() {
        let game = game?;
        let Ok(server) = TcpStream::connect(server) else { continue };
        game.set_nodelay(true)?;
        server.set_nodelay(true)?;
        let _ = tell.send((began.elapsed().as_millis() as u64, 2, vec![]));
        pass(server.try_clone()?, game.try_clone()?, 0, tell.clone(), began);
        pass(game, server, 1, tell.clone(), began);
    }
    Ok(())
}

fn pass(mut from: TcpStream, mut to: TcpStream, way: u8, tell: Sender<(u64, u8, Vec<u8>)>, began: Instant) {
    std::thread::spawn(move || {
        let mut room = vec![0; 1 << 16];
        while let Ok(n @ 1..) = from.read(&mut room) {
            if to.write_all(&room[..n]).is_err() {
                break;
            }
            let _ = tell.send((began.elapsed().as_millis() as u64, way, room[..n].to_vec()));
        }
        let _ = from.shutdown(Shutdown::Both);
        let _ = to.shutdown(Shutdown::Both);
    });
}
