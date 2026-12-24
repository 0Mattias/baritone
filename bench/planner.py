#!/usr/bin/env python3
"""A planner that only asks for the land: planner.py PORT OUT. Keeps every line with the time that it came."""
import base64, collections, gzip, json, re, socket, sys, threading, time, zlib
port, out = int(sys.argv[1]), sys.argv[2]
RADIUS, AT_ONCE = 9, 32
NAME = re.compile(r"[a-z0-9_./-]+(\\[[a-z0-9_]+=[a-z0-9_]+(,[a-z0-9_]+=[a-z0-9_]+)*\\])?$")
def check(m, seen):
    """What is wrong with an answer by LINK.md, or nothing. Counts blocks, and cells of air that border on something unseen."""
    low, high, names = m["low"], m["high"], m["names"]
    if low % 16 or high % 16 or high < low: return "heights"
    b = zlib.decompress(base64.b64decode(m["data"], validate=True)); i, cells = 0, []
    def number():
        nonlocal i
        n = s = 0
        while True:
            v = b[i]; i += 1; n |= (v & 127) << s; s += 7
            if v < 128: return n
    while i < len(b):
        n, k = number(), number()
        if k >= len(names) + 2: return "a number without a name"
        cells += [k] * n
    tall = high - low
    if len(cells) != tall * 256: return f"{len(cells)} blocks for {tall * 256}"
    bad = [n for n in names if not NAME.match(n)]
    if bad: return f"name {bad[0]}"
    if len(m["where"]) != 16 or max(int(c, 16) for c in m["where"]) >= len(m["biomes"]) or not all(m["biomes"]): return "biomes"
    for k, n in collections.Counter(cells).items(): seen["unseen" if k == 0 else "air" if k == 1 else names[k - 2].split("[")[0]] += n
    steps = (1, -1, tall, -tall, tall * 16, -tall * 16)
    for at, k in enumerate(cells):
        if k != 1: continue
        y, z, x = at % tall, at // tall % 16, at // tall // 16
        for d, ok in zip(steps, (y < tall - 1, y > 0, z < 15, z > 0, x < 15, x > 0)):
            if ok and cells[at + d] == 0: seen["HOLE"] += 1
    seen["CHUNKS"] += 1
def serve(c, nth):
    log = gzip.open(f"{out}.{nth}.jsonl.gz", "wt"); f = c.makefile("r", encoding="utf-8"); start = time.time()
    bot, can, at, dim, roof, have, asked, late, n, size, times, last = "", [], None, "", False, {}, {}, {}, 0, 0, [], 0
    def say(o): c.sendall((json.dumps(o, separators=(",", ":")) + "\n").encode())
    gone = same = 0; kept = []
    try:
        for line in f:
            now = time.time(); log.write(f"{now-start:.3f} {line}")
            m = json.loads(line); k = m["k"]
            if k == "hello": bot, can = m["bot"], m["can"]; say({"k": "welcome", "v": 1, "bot": bot})
            elif k == "where": dim, roof = m["dim"], m.get("roof"); have, asked, late = {}, {}, {}
            elif k == "state": at = m["p"]
            elif k == "ground":
                key = tuple(m["at"]); t = asked.pop(key, None)
                if t: times.append(now - t)
                if m.get("gone"): gone += 1; late[key] = now + 1
                else: have[key] = m["sum"]; kept.append(m) if "data" in m and len(kept) < 400 else None; size += len(line); last = now
                if m.get("edge"): late[key] = now + 3
            if "scan" not in can or not at or not dim: continue
            if len(asked) > AT_ONCE // 2: continue
            cx, cz = int(at[0] // 16), int(at[2] // 16)
            near = sorted((x * x + z * z, cx + x, cz + z) for x in range(-RADIUS, RADIUS + 1) for z in range(-RADIUS, RADIUS + 1))
            want = [(x, z) for _, x, z in near if (x, z) not in asked and ((x, z) not in have and late.get((x, z), 0) < now or 0 < late.get((x, z), 0) < now)][:AT_ONCE - len(asked)]
            if not want: continue
            n += 1; q = {"k": "scan", "bot": bot, "id": n, "at": [[x, z] + ([have[x, z]] if (x, z) in have else []) for x, z in want]}
            if roof: q.update(sky=False, deep=[0, 122])
            for w in want: asked[w] = now; late.pop(w, None)
            say(q)
    except Exception as e: print("ended", e)
    log.close(); times.sort(); seen, wrong = collections.Counter(), collections.Counter()
    for m in kept:
        try: w = check(m, seen)
        except Exception as e: w = repr(e)
        if w: wrong[w] += 1
    print(f"connection {nth} {dim} scan={'scan' in can} chunks={len(have)} bytes_each={size/max(1,len(have)):.0f} gone={gone} answer_ms p50={1000*times[len(times)//2] if times else 0:.0f} p99={1000*times[len(times)*99//100] if times else 0:.0f} seconds={time.time()-start:.0f}", flush=True)
    if kept: print(f"  read {seen.pop('CHUNKS', 0)} of {len(kept)} chunks, wrong {dict(wrong)}, holes {seen.pop('HOLE', 0)}, blocks {len(seen)}: {seen.most_common(14)}", flush=True)
s = socket.create_server(("127.0.0.1", port)); i = 0
while True:
    c, _ = s.accept(); i += 1; threading.Thread(target=serve, args=(c, i), daemon=True).start()
