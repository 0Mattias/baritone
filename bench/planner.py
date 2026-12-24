#!/usr/bin/env python3
"""A planner that only asks for the land: planner.py PORT OUT. Keeps every line with the time that it came."""
import gzip, json, socket, sys, threading, time
port, out = int(sys.argv[1]), sys.argv[2]
RADIUS, AT_ONCE = 9, 32
def serve(c, nth):
    log = gzip.open(f"{out}.{nth}.jsonl.gz", "wt"); f = c.makefile("r", encoding="utf-8"); start = time.time()
    bot, can, at, dim, roof, have, asked, late, n, size, times, last = "", [], None, "", False, {}, {}, {}, 0, 0, [], 0
    def say(o): c.sendall((json.dumps(o, separators=(",", ":")) + "\n").encode())
    gone = same = 0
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
                else: have[key] = m["sum"]; size += len(line); last = now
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
    log.close(); times.sort()
    print(f"connection {nth} {dim} scan={'scan' in can} chunks={len(have)} bytes_each={size/max(1,len(have)):.0f} gone={gone} answer_ms p50={1000*times[len(times)//2] if times else 0:.0f} p99={1000*times[len(times)*99//100] if times else 0:.0f} seconds={time.time()-start:.0f}", flush=True)
s = socket.create_server(("127.0.0.1", port)); i = 0
while True:
    c, _ = s.accept(); i += 1; threading.Thread(target=serve, args=(c, i), daemon=True).start()
