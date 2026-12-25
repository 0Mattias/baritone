"""#farm on a ripe field of 9 by 9 over and over, faster than the game usually goes: farmstall [--rounds N] [--rate TICKS A SECOND] . Stops at the first round that never ends and writes down all that Baritone knows then"""
import argparse, random, re, time
from batch import Batch


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("--rounds", type=int, default=400); a.add_argument("--rate", type=int, default=100); a.add_argument("--first", type=int, default=0); a.add_argument("--minutes", type=float, default=60); a = a.parse_args(more)
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        lab.say(f"=== {build} ==="); b = Batch(lab, build); y, x0, z0 = -20, 20, 6420; b.c("forceload add -16 6384 63 6463", "tp @p 24 -18 6424", "(4 s)"); b.clean("#chatDebug false"); b.c(f"tick rate {a.rate}"); b.g.do(f"fast {1000 / a.rate}")
        long = []; ticks = []; stalls = 0; done = 0; end = time.monotonic() + a.minutes * 60; s = a.rate / 20
        for n in range(a.first, a.first + a.rounds):
            if time.monotonic() > end: break
            r = random.Random(1000 + n); reach = 14 if n % 3 == 2 else 8; side = n % 4; along = r.randrange(9) + .5; out = -1.5 - r.randrange(2); px, pz = [(along, out), (along, 9 - out), (out, along), (9 - out, along)][side]
            b.t("#stop"); time.sleep(1 / s)
            b.c("clear @p", "kill @e[type=item]", "gamemode survival @p", f"fill {x0 - 12} {y - 2} {z0 - 12} {x0 + 20} {y - 1} {z0 + 20} stone", f"fill {x0 - 12} {y} {z0 - 12} {x0 + 20} {y + 2} {z0 + 20} air", f"fill {x0} {y - 1} {z0} {x0 + 8} {y - 1} {z0 + 8} farmland[moisture=7]",
                f"setblock {x0 + 4} {y - 1} {z0 + 4} water", f"fill {x0} {y} {z0} {x0 + 8} {y} {z0 + 8} wheat[age=7]", f"setblock {x0 + 4} {y} {z0 + 4} air", f"tp @p {x0 + px} {y} {z0 + pz} {r.randrange(360)} 20", "give @p wheat_seeds 64", "effect give @p instant_health 1 10", "effect give @p saturation 1 10")
            time.sleep(2.5 / s); feet = b.g.state()["pos"]; t0 = b.g.state()["tick"]; b.t(f"#farm {reach}"); cells = [(x, z) for x in range(x0, x0 + 9) for z in range(z0, z0 + 9) if (x - int(feet[0] // 1)) ** 2 + (z - int(feet[2] // 1)) ** 2 <= reach ** 2]
            ripe = lambda: [(x, z) for (x, _, z), c in b.g.dump(x0, y, z0, x0 + 8, y, z0 + 8).items() if "age=7" in c and (x, z) in cells]; left = ripe(); since = b.g.state()["tick"]
            while left:
                time.sleep(.25); now = ripe(); st = b.g.state()
                if len(now) < len(left): since = st["tick"]
                left = now
                if st["tick"] - since > 600: break
            done += 1; ticks.append(b.g.state()["tick"] - t0)
            if left:
                stalls += 1; lab.say(f"  round {n} never ends: {len(left)} ripe left {left[:6]}, he is at {b.g.state()} , started at {feet}, range {reach}"); f = lab.out / f"stall-{build}-{n}.txt"; f.write_text(b.g.do("inside getFarmProcess").replace(" | ", "\n") + "\n" + "\n".join(b.g.chat(b.marked)[-20:]))
                b.t("#farm"); time.sleep(20 / s); lab.say(f"    a new #farm leaves {len(ripe())}")
                if stalls >= 3: break
            if done % 50 == 0: lab.say(f"  {done} rounds, {sum(ticks) / len(ticks):.0f} ticks each, {stalls} never ended")
        b.check("farmstall", __doc__.split(":")[0], not stalls, f"{stalls} of {done} rounds never ended", "none")
        for g in lab.games: g.stop()
