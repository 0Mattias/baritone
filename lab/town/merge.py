"""merge.py OUT A B ...: recordings that go on where the one before has stopped, one after the other"""
import sys
out=open(sys.argv[1],'w'); end=0
for f in sys.argv[2:]:
    ls=[l.rstrip('\n').split(' ',2) for l in open(f)]; ls=[l for l in ls if len(l)==3 and l[0] in 'CB']; t0=min(float(l[1]) for l in ls); d=end-t0+(2 if end else 0) if end else 0
    for k,t,r in ls: out.write(f"{k} {float(t)+d:.2f} {r}\n"); end_=float(t)+d
    end=end_
print(end)
