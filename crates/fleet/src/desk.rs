//! A [`Fleet`] at work: its own thread, a clock, and a door on this computer that bots connect to.
//!
//! It runs apart from any window, so a slow or hidden window never leaves a bot without orders. When it closes, everybody
//! is told to land first. If it dies without that, bots land by themselves two seconds later, because orders run out.

use crate::{Fleet, Goal, Snapshot, crew::Crew, jobs::Ground, plan_file};
use std::collections::HashMap;
use std::io::{BufRead, BufReader, BufWriter, Read, Write};
use std::net::{Shutdown, SocketAddr, TcpListener, TcpStream};
use std::path::PathBuf;
use std::sync::mpsc::{Receiver, RecvTimeoutError, Sender, SyncSender, channel, sync_channel};
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Arc, Mutex, PoisonError};
use std::thread::{self, JoinHandle};
use std::time::{Duration, Instant};
use swarm_link::Up;

const LONGEST_LINE: u64 = 1 << 16;
/// Lines that may wait for a bot. One that far behind is cut off, and comes back by itself.
const QUEUE: usize = 1000;
const MOST: usize = 64;
/// Lines of one connection that may wait to be read. After that it isn't read until there is room, so nobody who talks too
/// much keeps a stop waiting.
const UNREAD: usize = 200;

pub struct Options {
    /// Where bots connect. Port 0 takes any free one. Only an address of this computer is taken.
    pub door: SocketAddr,
    pub ground: Option<Ground>,
    /// The folder with plans of buildings, or where Minecraft usually has them.
    pub plans: Option<PathBuf>,
    /// The folder where the land is kept that scouts see, for every server on its own. Without it that is forgotten at the end.
    pub scouted: Option<PathBuf>,
    /// Days for which it is kept where scouts saw other players: 30 if nothing is said, 0 for not at all, `u64::MAX` for good.
    pub players_for: Option<u64>,
    /// Writes down everything that happens, for the flight viewer.
    pub record: Option<PathBuf>,
    /// Also hands those lines to [`Desk::recording`]. For a window.
    pub watch: bool,
}

enum Note { New(u64, SyncSender<String>, TcpStream), Line(u64, String, Unread), Gone(u64), Ask(Goal, String, Option<u64>, Sender<Result<String, String>>), Forget(Sender<Result<String, String>>), Close }

/// Counts a line as waiting for as long as it exists.
struct Unread(Arc<AtomicUsize>);
impl Drop for Unread { fn drop(&mut self) { self.0.fetch_sub(1, Ordering::AcqRel); } }

pub struct Desk { scouted: crate::scout::Scouted, tell: Sender<Note>, view: Arc<Mutex<Arc<Snapshot>>>, recording: Receiver<Vec<String>>, thread: Option<JoinHandle<()>>, pub door: SocketAddr }

impl Desk {
    pub fn open(o: Options) -> Result<Desk, String> {
        if !o.door.ip().is_loopback() { return Err(format!("{} is not on this computer. Bots elsewhere can't be let in yet: nobody would ask them who they are", o.door)); }
        let door = TcpListener::bind(o.door).map_err(|e| format!("{} can't be opened: {e}", o.door))?;
        let at = door.local_addr().map_err(|e| e.to_string())?;
        let file = o.record.map(|p| std::fs::File::create(&p).map(BufWriter::new).map_err(|e| format!("{}: {e}", p.display()))).transpose()?;
        let (tell, hear) = channel();
        let (show, recording) = channel();
        let view = Arc::new(Mutex::new(Arc::new(Snapshot::default())));
        let t = tell.clone();
        thread::Builder::new().name("door".into()).spawn(move || for (id, c) in door.incoming().flatten().enumerate() { if greet(id as u64, c, &t).is_err() { return; } }).map_err(|e| e.to_string())?;
        let fleet = Fleet::new(o.ground);
        let fleet = match o.scouted { Some(f) => fleet.with_scouted(f), None => fleet };
        let fleet = match o.players_for { Some(d) => fleet.with_players_for(d), None => fleet };
        let scouted = fleet.scouted();
        let work = Worker { fleet: fleet.with_walkers(Box::new(Crew::new(o.plans.unwrap_or_else(plan_file::usual_folder)))), doors: HashMap::new(), names: HashMap::new(), complained: HashMap::new(), file, show: o.watch.then_some(show), view: view.clone() };
        let thread = thread::Builder::new().name("fleet".into()).spawn(move || work.run(&hear)).map_err(|e| e.to_string())?;
        Ok(Desk { scouted, tell, view, recording, thread: Some(thread), door: at })
    }
    /// The answer comes when the goal was taken, which is at once. Don't wait for it in a window.
    pub fn ask(&self, goal: Goal, from: &str) -> Receiver<Result<String, String>> {
        let (tell, hear) = channel();
        if self.tell.send(Note::Ask(goal, from.into(), None, tell.clone())).is_err() { let _ = tell.send(Err("the controller has stopped".into())); }
        hear
    }
    pub fn ask_now(&self, goal: Goal, from: &str) -> Result<String, String> { self.ask(goal, from).recv_timeout(Duration::from_secs(5)).unwrap_or_else(|_| Err("no answer".into())) }
    /// Forgets where scouts saw other players, on every server.
    pub fn forget_players(&self) -> Result<String, String> {
        let (tell, hear) = channel();
        self.tell.send(Note::Forget(tell)).map_err(|_| "the controller has stopped")?;
        hear.recv_timeout(Duration::from_secs(30)).unwrap_or_else(|_| Err("no answer".into()))
    }
    /// For a thread of its own that watches and gives goals, but never as a person.
    pub fn line(&self) -> Line { Line { tell: self.tell.clone(), view: self.view.clone() } }
    /// All land that scouts have seen. The bots wait while somebody holds on to it, so look something up and let go.
    pub fn scouted(&self) -> crate::scout::Scouted { self.scouted.clone() }
    /// As of the last tick.
    pub fn snapshot(&self) -> Arc<Snapshot> { self.view.lock().unwrap_or_else(PoisonError::into_inner).clone() }
    pub fn recording(&self) -> Vec<String> { self.recording.try_iter().flatten().collect() }
    /// False after a fault in the controller itself. Bots then land by themselves.
    pub fn alive(&self) -> bool { self.thread.as_ref().is_some_and(|t| !t.is_finished()) }
}
#[derive(Clone)]
pub struct Line { tell: Sender<Note>, view: Arc<Mutex<Arc<Snapshot>>> }
impl Line {
    pub fn snapshot(&self) -> Arc<Snapshot> { self.view.lock().unwrap_or_else(PoisonError::into_inner).clone() }
    /// See [`Fleet::ask_since`].
    pub fn ask_since(&self, goal: Goal, from: &str, hand: u64) -> Result<String, String> {
        if from == crate::YOU { return Err("only a person is called that".into()); }
        let (tell, hear) = channel();
        self.tell.send(Note::Ask(goal, from.into(), Some(hand), tell)).map_err(|_| "the controller has stopped")?;
        hear.recv_timeout(Duration::from_secs(5)).unwrap_or_else(|_| Err("no answer".into()))
    }
}
impl Drop for Desk {
    fn drop(&mut self) {
        let _ = self.tell.send(Note::Close);
        if let Some(t) = self.thread.take() { let _ = t.join(); }
        // The door's thread waits for a visitor, sees that nobody is home, and closes the port.
        let _ = TcpStream::connect_timeout(&self.door, Duration::from_millis(200));
    }
}

/// Two threads for a connection, so that nothing ever waits for a bot. An error means that the fleet is gone.
fn greet(id: u64, c: TcpStream, tell: &Sender<Note>) -> Result<(), ()> {
    if !c.peer_addr().is_ok_and(|a| a.ip().is_loopback()) { return Ok(()); }
    let _ = c.set_nodelay(true);
    let _ = c.set_write_timeout(Some(Duration::from_secs(2)));
    let (Ok(mut back), Ok(hold)) = (c.try_clone(), c.try_clone()) else { return Ok(()) };
    let (send, lines) = sync_channel::<String>(QUEUE);
    tell.send(Note::New(id, send, hold)).map_err(|_| ())?;
    let tell = tell.clone();
    thread::spawn(move || { for l in lines { if back.write_all((l + "\n").as_bytes()).is_err() { break; } } let _ = back.shutdown(Shutdown::Both); });
    thread::spawn(move || {
        let mut r = BufReader::new(c);
        let unread = Arc::new(AtomicUsize::new(0));
        loop {
            while unread.load(Ordering::Acquire) >= UNREAD { thread::sleep(Duration::from_millis(5)); }
            let mut l = Vec::new();
            match r.by_ref().take(LONGEST_LINE).read_until(b'\n', &mut l) { Ok(n) if n > 0 && l.ends_with(b"\n") => {} _ => break }
            unread.fetch_add(1, Ordering::AcqRel);
            if tell.send(Note::Line(id, String::from_utf8_lossy(&l).trim().to_string(), Unread(unread.clone()))).is_err() { break; }
        }
        let _ = tell.send(Note::Gone(id));
    });
    Ok(())
}

struct Worker { fleet: Fleet, doors: HashMap<u64, (SyncSender<String>, TcpStream)>, names: HashMap<u64, String>, complained: HashMap<u64, u32>, file: Option<BufWriter<std::fs::File>>, show: Option<Sender<Vec<String>>>, view: Arc<Mutex<Arc<Snapshot>>> }

impl Worker {
    fn run(mut self, hear: &Receiver<Note>) {
        let (mut heard, mut shown, mut saved) = (Instant::now(), Instant::now() - Duration::from_secs(1), Instant::now());
        let mut idle = Instant::now();
        loop {
            let mut fresh = false;
            match hear.recv_timeout(Duration::from_millis(20)) {
                Ok(n) => {
                    // Whatever else has arrived by now is taken in the same go.
                    let (mut next, mut room) = (Some(n), 1000);
                    while let Some(n) = next {
                        fresh = true;
                        if matches!(n, Note::Line(..)) { heard = Instant::now(); }
                        if self.take(n) { return self.close(); }
                        room -= 1;
                        next = if room > 0 { hear.try_recv().ok() } else { None };
                    }
                }
                Err(RecvTimeoutError::Timeout) => {}
                Err(RecvTimeoutError::Disconnected) => return self.close(),
            }
            if heard.elapsed() > Duration::from_millis(400) && idle.elapsed() > Duration::from_millis(50) { idle = Instant::now(); self.fleet.idle(); fresh = true; }
            if !fresh { continue; }
            self.send();
            self.write();
            // The window draws at its own pace, and nobody reads faster than this.
            if shown.elapsed() > Duration::from_millis(33) { shown = Instant::now(); self.publish(); }
            if saved.elapsed() > Duration::from_secs(1) { saved = Instant::now(); if let Some(f) = &mut self.file { let _ = f.flush(); } }
        }
    }
    fn publish(&self) { *self.view.lock().unwrap_or_else(PoisonError::into_inner) = Arc::new(self.fleet.snapshot()); }

    /// True when it is time to close.
    fn take(&mut self, n: Note) -> bool {
        match n {
            Note::New(id, send, c) => { if self.doors.len() < MOST { self.doors.insert(id, (send, c)); } else { let _ = c.shutdown(Shutdown::Both); } }
            Note::Line(id, l, _unread) => self.line(id, &l),
            Note::Gone(id) => {
                self.doors.remove(&id);
                self.complained.remove(&id);
                if let Some(bot) = self.names.remove(&id) { let _ = self.fleet.hear(&Up::Bye { bot, t: self.fleet.now().unwrap_or(0), why: "connection lost".into() }.line()); }
            }
            Note::Ask(goal, from, since, tell) => { let a = match since { None => self.fleet.ask(goal, &from), Some(h) => self.fleet.ask_since(goal, &from, h) }; self.send(); self.publish(); let _ = tell.send(a); }
            Note::Forget(tell) => { let a = self.fleet.forget_players(); self.publish(); let _ = tell.send(a); }
            Note::Close => return true,
        }
        false
    }
    fn line(&mut self, id: u64, l: &str) {
        if !self.doors.contains_key(&id) { return; }
        let done = match Up::read(l) {
            Err(e) => Err(e),
            Ok(Up::Unknown) => Ok(()),
            Ok(Up::Hello { bot, .. }) => {
                // Somebody who comes back is let in, and the old connection is dropped.
                let old: Vec<u64> = self.names.iter().filter(|(o, n)| **n == bot && **o != id).map(|(o, _)| *o).collect();
                for o in old { self.names.remove(&o); self.cut(o); }
                self.fleet.hear(l).map(|()| { self.names.insert(id, bot); })
            }
            Ok(Up::Touch { bot, .. } | Up::Cannot { bot, .. } | Up::Bye { bot, .. } | Up::Chest { bot, .. } | Up::Seen { bot, .. }) => self.own(id, &bot, l),
            Ok(Up::State(s)) => self.own(id, &s.bot, l),
            Ok(Up::Saw(s)) => self.own(id, &s.bot, l),
            Ok(Up::Where { bot, .. } | Up::Route { bot, .. }) => self.own(id, &bot, l),
            Ok(Up::Work(r)) => self.own(id, &r.bot, l),
            Ok(Up::Spied(s)) => self.own(id, &s.bot, l),
            Ok(Up::Met(m)) => self.own(id, &m.bot, l),
        };
        if let Err(e) = done { let n = self.complained.entry(id).or_default(); *n += 1; if *n == 1 { self.fleet.complain(&e); } }
    }
    /// A connection speaks for its own bot and for nobody else.
    fn own(&mut self, id: u64, bot: &str, l: &str) -> Result<(), String> { if self.names.get(&id).is_some_and(|n| n == bot) { self.fleet.hear(l) } else { Err(format!("a line for {bot} came over a connection that isn't {bot}'s")) } }
    fn cut(&mut self, id: u64) { if let Some((_, c)) = self.doors.remove(&id) { let _ = c.shutdown(Shutdown::Both); } }

    fn send(&mut self) {
        let mut slow = vec![];
        for (to, line) in self.fleet.lines() {
            let Some(id) = self.names.iter().find(|(_, n)| **n == to).map(|(id, _)| *id) else { continue };
            if self.doors.get(&id).is_some_and(|(s, _)| s.try_send(line).is_err()) { slow.push(id); }
        }
        for id in slow { self.cut(id); }
    }
    fn write(&mut self) {
        let lines = self.fleet.recording();
        if lines.is_empty() { return; }
        if let Some(f) = &mut self.file && lines.iter().any(|l| writeln!(f, "{l}").is_err()) { self.file = None; self.fleet.complain("the recording can't be written any more. Is the disk full?"); }
        if let Some(s) = &self.show && s.send(lines).is_err() { self.show = None; }
    }
    /// Everybody is told to land. Then a moment for the lines to go out.
    fn close(&mut self) {
        let _ = self.fleet.ask(Goal::Stop, "closing");
        self.send();
        self.write();
        if let Some(f) = &mut self.file { let _ = f.flush(); }
        self.doors.values_mut().for_each(|(s, _)| *s = sync_channel(1).0);
        thread::sleep(Duration::from_millis(120));
        self.fleet.scouted_done();
    }
}
