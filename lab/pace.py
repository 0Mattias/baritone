#!/usr/bin/env python3
"""pace.py MAX WORLD...: keeps the clock of each server as fast as this machine can take, so that the monsters never fall behind the bot. A world is a folder with server/ in it"""
import pathlib, re, socket, struct, sys, time
top = float(sys.argv[1]); worlds = [pathlib.Path(w) for w in sys.argv[2:]]; rate = {w: top for w in worlds}; good = {w: 0 for w in worlds}
def ask(w, text):
    p = dict(l.split("=", 1) for l in (w / "server/server.properties").read_text().splitlines() if "=" in l)
    with socket.create_connection(("127.0.0.1", int(p["rcon.port"])), 5) as s:
        def say(t, kind):
            b = struct.pack("<ii", 1, kind) + t.encode() + b"\0\0"; s.sendall(struct.pack("<i", len(b)) + b); d = b""
            while len(d) < 4: d += s.recv(4 - len(d)) or sys.exit
            n = struct.unpack("<i", d)[0]; d = b""
            while len(d) < n: d += s.recv(n - len(d))
            return d[8:-2].decode(errors="replace")
        say(p["rcon.password"], 3); return say(text, 2)
gone = 0
while gone < 30:
    gone += 1
    for w in worlds:
        try:
            t = ask(w, "tick query"); mean, late = float(re.search(r"per tick: ([\d.]+)", t)[1]), float(re.search(r"P95: ([\d.]+)", t)[1]); step = 1000 / rate[w]; old = rate[w]; gone = 0
            # a tick may be late now and then, but not one in twenty
            if mean > 0.75 * step or late > 1.3 * step: rate[w] = max(20, round(old * 0.85)); good[w] = 0
            else:
                good[w] += 1
                if good[w] >= 3 and late < 0.8 * step: rate[w] = min(top, old + 2)
            if rate[w] != old: ask(w, f"tick rate {rate[w]}")
            if "-v" in sys.argv: print(w.name, rate[w], mean, late, flush=True)
            with open(w / "out/pace.tsv", "a") as f: f.write(f"{time.strftime('%H:%M:%S')}\t{rate[w]}\t{mean}\t{late}\n")
        except Exception as e: pass
    time.sleep(5)
