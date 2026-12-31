"""together 5.9, and with it every block that comes and goes in and above the house, and where the four stand: known_J31 [--rounds N]"""
import argparse, threading, time
from parts import together as T


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("--rounds", type=int, default=2); q = a.parse_args(more)
    real = T.Together.done if hasattr(T, "Together") else None
    cls = next(c for c in vars(T).values() if isinstance(c, type) and hasattr(c, "done") and hasattr(c, "boss"))
    first = cls.done
    def done(d, p, seconds):
        x, z = d.x, 0; box = x, T.G, z, x + 8, T.G + 4, z + 8; stop = threading.Event(); out = []; g = d.gs[0]
        def look():
            old = {}; t0 = time.monotonic()
            while not stop.is_set():
                f = g.dir / "cells31.txt"; f.unlink(missing_ok=True)
                try:
                    g.do("dump %d %d %d %d %d %d " % box + str(f)); names = [n for l in f.read_text().splitlines() for c, n in [l.split(" ", 1)] for _ in range(int(c))]
                    now = dict(zip(((a, b, c) for b in range(box[1], box[4] + 1) for c in range(box[2], box[5] + 1) for a in range(box[0], box[3] + 1)), names)); at = {h.name: tuple(round(v - o, 1) for v, o in zip(h.state()["pos"], (x, T.G, z))) for h in d.gs}
                except Exception as e: out.append(repr(e)); time.sleep(.3); continue
                ch = [f"[{c[0] - x},{c[1] - T.G},{c[2] - z} {old[c]}>{now[c]}]" for c in now if old and now[c] != old[c]]; old = now
                if ch: out.append(f"{time.monotonic() - t0:.1f} {' '.join(ch)} | " + " ".join(f"{k}@{','.join(map(str, v))}" for k, v in at.items()))
                time.sleep(.05)
        w = threading.Thread(target=look, daemon=True); w.start()
        try: return first(d, p, seconds)
        finally:
            stop.set(); w.join(5); [lab.say("   " + l) for l in out if any(s in l for s in ("cobblestone>air", ",1,", ",2,", "Error")) or True]
    cls.done = done
    try: T.run(lab, ["5.9", "--rounds", str(q.rounds)])
    finally: cls.done = first
