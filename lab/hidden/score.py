"""score.py TRUTH.json FINDS.json HALF: how many of the hidden places were found, and what was told that isn't one"""
import json,sys,collections as C
T=json.load(open(sys.argv[1])); half=int(sys.argv[3]); F=[f for f in json.load(open(sys.argv[2])) if f['what']!='player' and abs(f['at'][0])<=half and abs(f['at'][2])<=half]
gap=lambda a,b:max(max(a['low'][i]-b['high'][i],b['low'][i]-a['high'][i],0) for i in (0,2))
by=C.defaultdict(list); wrong=[]; hit={}
for f in F:
    n=[t for t in T if gap(f,t)<=24]
    if not n: wrong.append(f)
    for t in n: hit.setdefault(id(t),[]).append(f)
for t in T: by[t['hard']].append((t,hit.get(id(t),[])))
W=C.Counter(f['word'] for f in wrong)
for h in ('easy','fair','hard'):
    l=by[h]; print(f"{h}: {sum(1 for t,f in l if f)} of {len(l)} on the list, {sum(1 for t,f in l if any(x['sure']>=.7 for x in f))} likely or sure. Missed: {', '.join(sorted(t['name'] for t,f in l if not f)) or 'none'}")
print('not one of them:',dict(W),'of',len(F))
for f in wrong: print('  ',f['word'],f['what'],f['at'],f['why'][:4],f['within'])
