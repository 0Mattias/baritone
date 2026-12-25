#!/usr/bin/env python3
"""plan.py RUNDIR OUT.JSON SHOTS.txt [w h fps crf tick]: film.json for a run that was recorded here. Shots start with the clock on the wall as the story has it"""
import json,re,sys
run,out,shots=sys.argv[1:4]; w,h,fps,crf,tick=[int(x) for x in (sys.argv[4:] or [1280,720,30,21,25])]
sec=lambda t:(lambda a:a[0]*3600+a[1]*60+a[2])([float(x) for x in t.split(':')])
L=open(f'{run}/story.log').read().splitlines(); t0=None; A=[]
for l in L:
    m=re.match(r'\[(\S+)\] (\S+) (Overworld|Nether|End) (-?\d+) (-?\d+) (-?\d+) ',l)
    if not m: continue
    if t0 is None: t0=sec(m[1])
    a=[round((sec(m[1])-t0)%86400),sec(m[2]),int(m[4]),int(m[5]) if False else int(m[5])]
    A.append(a)
S=[]
for l in open(shots):
    l=l.split('#')[0].split()
    if l: S.append([round((sec(l[0])-t0)%86400,2),float(l[1]),float(l[2]),l[3],*[float(x) for x in l[4:9]],l[9]])
step=max(1,len(A)//150)
json.dump({"tick":tick,"fps":fps,"crf":crf,"size":[w,h],"anchors":A[::step],"shots":S},open(out,'w'))
print(len(A),"anchors",len(S),"shots")
