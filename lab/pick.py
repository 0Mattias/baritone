#!/usr/bin/env python3
# pick.py DIR EVERY [FROM TO]: where all four are and what they do, every so many seconds
import lzma, sys, pathlib
d = pathlib.Path(sys.argv[1]); every = int(sys.argv[2]); a = int(sys.argv[3]) if len(sys.argv) > 3 else 0; b = int(sys.argv[4]) if len(sys.argv) > 4 else 10**9
T = []
for i in range(1, 5):
    f = d / f"Bot{i}/trace.tsv.xz"
    T.append({int(r[0]): r for r in (l.rstrip("\n").split("\t") for l in lzma.open(f, "rt")) if r[0].isdigit()})
end = max(max(t) for t in T)
for s in range(a, min(b, end) + 1, every):
    out = []
    for t in T:
        r = next((t[k] for k in range(s, s + 4) if k in t), None)
        out.append(f"{r[2][:2]} {float(r[3]):5.0f} {float(r[4]):3.0f} {float(r[5]):5.0f} {r[6]:>4} {r[9]:>3} {r[12][:6]:6}" if r else "-" * 34)
    print(f"{s//60:3}:{s%60:02}", " | ".join(out))
