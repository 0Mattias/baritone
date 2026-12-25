import sys
d=sys.argv[1]; T=[]
for i in range(1,5):
    T.append({int(r[0]):r for r in (l.rstrip("\n").split("\t") for l in open(f"{d}/Bot{i}/trace.tsv")) if r[0].isdigit()})
def show(a,b,e):
    for s in range(a,b,e):
        o=[]
        for t in T:
            r=next((t[k] for k in range(s,s+4) if k in t),None)
            o.append(f"{r[2][:2]} {float(r[3]):5.0f} {float(r[4]):3.0f} {float(r[5]):5.0f} {r[12][:6]:6}" if r else "-"*23)
        print(f"{s//60}:{s%60:02}"," | ".join(o))
for x in sys.argv[2:]: show(*map(int,x.split(","))); print()
