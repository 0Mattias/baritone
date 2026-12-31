"""The houses of known_G3 with a line for each bot, second by second: known_C4 [what known_G3 takes]
b builds, w walks, f fetches or puts away, . has no part. Under it how many blocks are to go, or what the controller says instead"""
import re
from parts import known_G3


SHORT = {"building": "b", "walking": "w", "standing still": ".", "fetching supplies": "f", "putting things away": "p"}


def tracks(lines, names):
    """The lines that `who` gave, one letter for each time it was asked"""
    rows, says, row, k = {n: "" for n in names}, [], {}, 0
    for l in lines:
        m = re.match(r"(Runner|Bot\d+)\s+(.*?)\s+at\s+-?\d+\s+-?\d+\s+-?\d+", l)
        if m: row[m[1]] = SHORT.get(m[2], "?"); continue
        j = re.match(r"job \d+\s+.*?: (.*)", l)
        if j and row:
            for n in names: rows[n] += row.get(n, " ")
            t = re.sub(r" blocks to go$", "", j[1]); (not says or says[-1][1] != t) and says.append((k, t)); k += 1; row = {}
    return rows, says


def run(lab, more):
    held = []; real = known_G3.control
    def control(*a, **k): p = real(*a, **k); held.append(p); return p
    known_G3.control = control; build = known_G3.Yard.build
    def shown(self, kind, seed, crew):
        r = build(self, kind, seed, crew); rows, says = tracks(held[-1].lines, self.names[:crew]); n = max(map(len, rows.values()), default=0) or 1
        r["none"] = sum(v.count(".") for v in rows.values()) * r["secs"] / n; r["of"] = r["secs"] * crew
        lab.say(f"  {kind} {seed}: no part {r['none']:.0f} of {r['of']:.0f} bot-seconds, {n} looks in {r['secs']:.0f} s\n" + "\n".join(f"      {b:<7}{v}" for b, v in rows.items()) + "\n      " + "; ".join(f"{a} {b}" for a, b in says)[:1500])
        return r
    known_G3.Yard.build = shown
    known_G3.run(lab, more)
