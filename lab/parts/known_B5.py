"""The big castles of known_S3 in creative, with what he did while nothing got on: known_B5 [castle0,castle1,castle4,keep4,hall4,hall0,late4]. A number after a colon starts at that height ("castle4:12": all below is there already).
Counted as in known_S3. The log also has each wait of more than 20 s, second by second, and what the time went on"""
import argparse, math, re, time
from batch import Batch
from parts import known_K as K, known_S3 as S
from parts.second_look import awake, END

LONG = 20


def said(b, a, z):
    "The chat of that time: times in front, what repeats itself left out"
    out, last = [], None
    for m in re.finditer(r"\[(\d\d:\d\d:\d\d)\].*?\[CHAT\] (?:\[Baritone\] )?(.*)", b.g.log.since(a)[:z - a]):
        l = m[2]
        if re.match(r"Favoring|Path ends|Sprinting|Path almost|Finished finding|A\* cost|Even with", l): continue
        l = re.sub(r"BetterBlockPos\{x=(-?\d+),y=(-?\d+),z=(-?\d+)\}", r"\1,\2,\3", l); l = re.sub(r"\{x=(-?\d+),y=(-?\d+),z=(-?\d+)", r"{\1,\2,\3", l)
        l = re.sub(r"movements considered", "", l)
        if re.sub(r'-?\d+', '', l[:60]) != last or l.startswith('S'): out.append(f"{m[1][3:]} {l[:420]}"); last = re.sub(r'-?\d+', '', l[:60])
    return out


def whole(b, what, seconds):
    what, _, begin = what.partition(":"); m = re.fullmatch(r"([a-z]+)(\d+)", what); cells, size = S.PLANS[m[1]](); layers = int(m[2]); w, h, l = size
    K.SPOT[0] += 1; x, y, z = 8 + 64 * (K.SPOT[0] % 16), -60, K.Z + 100; items = {}
    for c in cells.values(): items[K.base(c)] = items.get(K.base(c), 0) + 1
    order = sorted(items, key=lambda i: -items[i])
    b.clean(*(["#buildInLayers true", f"#layerHeight {layers}"] if layers else []), *(["#allowInventory true"] if len(order) > 8 else []))
    b.c(f"forceload add {x - 12} {z - 12} {x + w + 12} {z + l + 12}", f"tp @p {x - 6}.5 -60 {z - 6}.5", "(1 s)", "gamerule commandModificationBlockLimit 1000000", *(f"fill {x - 10} {a} {z - 10} {x + w + 9} {a + 7} {z + l + 9} air" for a in range(-60, -12, 8)), f"fill {x - 10} -64 {z - 10} {x + w + 9} -61 {z + l + 9} stone")
    K.schem(b, what, cells, size)
    if m[1] == "late" or begin: b.c(*S.begun(cells, x, y, z, int(begin or 16), S.LATE if m[1] == "late" else ()))
    b.c("gamemode creative @p", *(f"give @p {i} 64" for i in order + ([] if "cobblestone" in order else ["dirt"])), f"tp @p {x - 4}.5 {y} {z + l // 2}.5 -90 0", "(2 s)"); b.g.do(f"mark {what}"); b.mark(); tick0 = len(b.g.ticks())
    box = (x - 8, y - 1, z - 8, x + w + 7, y + h - 1, z + l + 7); at = lambda p: (p[0] - x, p[1] - y, p[2] - z)
    def look(): return {at(p): K.base(c) for p, c in b.cells(*box).items()}
    plan = {p: K.base(c) for p, c in cells.items()}
    def count(now): return [p for p, c in plan.items() if now.get(p) != c], [p for p, c in now.items() if p[1] >= 0 and c not in ("air", "?") and p not in plan], [p for p, c in now.items() if p[1] == -1 and c != "stone"]
    b.t(f"#build {what}.schem {x} {y} {z}"); t0 = since = time.monotonic(); best = tidy = None; line = "no last word"; old = look(); rows = []; start = 0; waits = []; marks = []; steps = {}; hops = {}; undone = {}; far = idle = 0; tried = b.g.mark()
    def tell(a, z_):
        "A wait: rows a to z_"
        part = rows[a:z_]; b.lab.say(f"  WAIT {what} {part[0][0]:.0f} to {part[-1][0]:.0f} s, {part[0][3]} missing {part[0][4]} too many"); out, last = [], None
        for t, pos, changes, *_ in part:
            if last is None or math.dist(pos, last) > 2 or changes: out.append(f"{t:.0f} @{pos[0]:.0f},{pos[1]:.0f},{pos[2]:.0f}" + "".join(f" [{p[0]},{p[1]},{p[2]} {o}>{n}]" for p, o, n in changes[:6])); last = pos
        text = " | ".join(out); b.lab.say("    " + (text if len(text) < 5000 else text[:3000] + " ... " + text[-2000:])); talk = said(b, part[0][5], part[-1][5]); text = "\n      ".join(talk if len(talk) < 50 else talk[:30] + ["..."] + talk[-18:]); b.lab.say("    " + text)
    while time.monotonic() - t0 < seconds:
        time.sleep(.6); s = b.g.state(); now = look(); t = time.monotonic(); changes = [(p, old.get(p, "?"), c) for p, c in now.items() if old.get(p) != c]
        for p, o, n in changes:
            if p in plan:
                if o == plan[p]: undone[p] = undone.get(p, 0) + 1
            elif n != "air": steps[p] = steps.get(p, 0) + 1
        miss, over, dug = count(now); n = (len(miss), len(over)); pos = [a - o for a, o in zip(s["pos"], (x, y, z))]
        if rows: far += math.dist(pos, rows[-1][1])
        rows.append((t - t0, pos, changes, *n, b.g.mark())); old = now
        if best and len(miss) < 6 and (tidy is None or sum(n) < tidy): tidy = sum(n); n = min(n, (best[0], best[1] - 1))  # a step less, also while a block is out for the way
        if best is None or n < best:
            if t - since > LONG: waits.append((since - t0, t - since)); tell(start, len(rows))
            if best: idle = max(idle, t - since)
            best, since, start = n, t, len(rows) - 1
        if not marks or t - t0 > marks[-1][0] + 60: marks.append((t - t0, *n, int(far), sum(steps.values()), sum(undone.values())))
        talk = b.g.log.since(tried); tried += len(talk.encode()); done = [l for l in re.findall(r"\[CHAT\] (.*)", talk) if re.search(END, l)]
        if done or s["hp"] <= 0: line = done[-1] if done else "died"; break
        if t - since > (200 if len(miss) > 5 else 500): idle = max(idle, t - since); break
    secs = time.monotonic() - t0
    if time.monotonic() - since > LONG and len(rows) - start > 2: tell(start, len(rows))
    elif rows and (rows[-1][3] or rows[-1][4]): tell(max(0, len(rows) - 60), len(rows))  # how it came to be left
    b.t("#stop"); time.sleep(.5); miss, over, dug = count(look()); b.c(f"forceload remove {x - 12} {z - 12} {x + w + 12} {z + l + 12}")
    ticks = b.g.ticks()[tick0:]; slow = sum(r[2] > 100 for r in ticks); took = [int(v) for l in b.chat() for v in re.findall(r"Took (\d+)ms", l)]; done = "Done" in line; show = lambda ps: " ".join("%d,%d,%d" % p for p in sorted(ps, key=lambda q: q[1])[:20]); top = lambda d: " ".join("%d,%d,%d:%d" % (*p, k) for p, k in sorted(d.items(), key=lambda q: -q[1])[:12])
    still = sum(math.dist(a[3], c[3]) < .02 for a, c in zip(ticks, ticks[1:])) / 20
    b.lab.say(f"  {what}: {'done' if done else line.replace('[Baritone] ', '')[:140]} after {secs:.0f} s, missing {show(miss)}, too many {show(over)}, dug {show(dug)}\n    seconds:missing:too many:way:steps put up:right ones broken " + " ".join(":".join(f"{v:.0f}" for v in r) for r in marks) + f"\n    stood still {still:.0f} s, {len(took)} searches {sum(took) / 1000:.0f} s (longest {max(took, default=0)} ms), way {far:.0f}, steps {sum(steps.values())} at {len(steps)} places, most {top(steps)}, right ones broken {sum(undone.values())}, most {top(undone)}, waits " + " ".join(f"{a:.0f}+{d:.0f}" for a, d in waits))
    if over: b.lab.say(f"  LEFT {what}, he at {[round(v - o, 1) for v, o in zip((b.g.state() or {'pos': (x, y, z)})['pos'], (x, y, z))]}: " + " ".join("%d,%d,%d" % q for q in sorted(over)[:300]))
    b.lab.result(what, f"{what}: {len(cells)} blocks", done and not miss and not over and not dug, f"{'done' if done else 'not done'}, {len(miss)} missing, {len(over)} left, {len(dug)} dug, {secs:.0f} s, longest wait {idle:.0f} s, {slow} ticks over 100 ms, {sum(v > 50 for v in took)} searches over 50 ms", "all")


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("only"); p.add_argument("--seconds", type=int, default=2400); q = p.parse_args(more)
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        if len([j for j in lab.jars.values() if j]) > 1: lab.say(f"===== the {'first' if build == 'new' else 'second'} build named =====")
        K.SPOT[0] = 0; b = Batch(lab, build); awake(b)
        for what in q.only.split(","):
            try: whole(b, what, q.seconds)
            except Exception as e: lab.say(f"  {what}: the lab stumbled over {type(e).__name__} {e}"); lab.result(what, what, None, f"{type(e).__name__} {e}")
        b.g.stop(); b.s.stop()
