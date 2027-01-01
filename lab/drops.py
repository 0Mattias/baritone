"""What he did in the ticks before each fall that hurt, out of a record (.rec): python3 drops.py FILE [most] [before] [origin x y z]"""
import sys


def read(path):
    rows = []
    for l in open(path, encoding="utf-8", errors="replace"):
        w = l.split()
        if not w: continue
        if w[0] == "T" and len(w) >= 19: rows.append(("T", int(w[1]), [float(v) for v in w[4:13]], w[15]))
        elif w[0] in "CS" and len(w) > 2: rows.append((w[0], int(w[1]) if w[1].isdigit() else 0, l.split(None, 2)[2].strip().replace("[Baritone] ", ""), ""))
    return rows


def drops(rows, most=4, before=26, o=(0, 0, 0)):
    ticks = [i for i, r in enumerate(rows) if r[0] == "T"]; seen, out = -1, []
    for a, b in zip(ticks, ticks[1:]):
        if rows[b][2][8] > rows[a][2][8] - .9 or len(out) >= most: continue
        low = rows[b][2][1]; near = [i for i in range(max(0, b - 400), b) if rows[i][0] == "T"][-70:]  # the hurt may come a while after the ground
        up = [i for i in near if "g" in rows[i][3] and rows[i][2][1] - low >= 3]
        if not up: continue
        k = up[-1]
        if k <= seen: continue
        seen = b; n, at = 0, k
        while at > 0 and n < before: at -= 1; n += rows[at][0] == "T"
        fell = rows[k][2][1] - rows[b][2][1]
        if fell < 3: continue
        words = [f"fell {fell:.1f}, health {rows[a][2][8]:.1f} to {rows[b][2][8]:.1f}, tick {rows[b][1]}, he at {[round(v - q, 2) for v, q in zip(rows[k][2][:3], o)]}"]
        for r in rows[max(0, at - 30):at]:
            if r[0] != "T" and not any(s in r[2] for s in ("Favoring", "loaded chunks", "Took ", "Sprinting")): words.append(f"  before: {r[2][:260]}")
        for r in rows[at:k + 14]:
            if r[0] == "T": words.append("    %d %.2f %.2f %.2f  v %.2f %.2f %.2f yaw %.0f pitch %.0f %s" % (r[1], *(v - q for v, q in zip(r[2][:3], o)), *r[2][3:6], (r[2][6] + 180) % 360 - 180, r[2][7], r[3]))
            elif not any(s in r[2] for s in ("Favoring", "loaded chunks", "Took ", "Sprinting")): words.append(f"  {r[0]} {r[2][:420]}")
        out.append("\n".join(words))
    return out


if __name__ == "__main__":
    a = sys.argv; print("\n\n".join(drops(read(a[1]), int(a[2]) if len(a) > 2 else 4, int(a[3]) if len(a) > 3 else 26, tuple(int(v) for v in a[4:7]) if len(a) > 6 else (0, 0, 0))))
