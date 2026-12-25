"""plant.py WORLD_DIR SEED HALF HOW_MANY TRUTH.json PORT: hides places of players in a saved world, at random spots on dry land"""
import sys,random,json,re,pathlib,time
here=pathlib.Path(__file__).resolve().parent; sys.path[:0]=[str(here.parent),str(here)]
import places as P
from lab import Lab
d=pathlib.Path(sys.argv[1]); seed,half,many=map(int,sys.argv[2:5]); port=int(sys.argv[6]); r=random.Random(seed)
lab=Lab(d/'out',pathlib.Path.home()/'flight-lab/mc-1.21.4','/dev/null',{},d)
s=lab.server('world',props={'server-port':port,'rcon.port':port+1,'difficulty':'normal','view-distance':10,'simulation-distance':3},heap='3500M').start()
s('gamerule doMobSpawning false','gamerule randomTickSpeed 0','gamerule doFireTick false','gamerule commandModificationBlockLimit 200000')
names=sorted(P.PLACES); todo=names+[r.choice(names) for _ in range(many-len(names))]; r.shuffle(todo); at=[]; truth=[]; t0=time.time()
def load(x0,z0,x1,z1,on):
    a,b,c,e=x0>>4,z0>>4,x1>>4,z1>>4
    for i in range(a,c+1,16):
        for j in range(b,e+1,16): s(f"forceload {'add' if on else 'remove'} {i*16} {j*16} {min(i+15,c)*16} {min(j+15,e)*16}")
    while on and not all(s.passed(f'loaded {i*16} 64 {j*16}') for i in range(a,c+1,3) for j in range(b,e+1,3)): time.sleep(.1)
for name in todo:
    for _ in range(400):
        x,z=r.randrange(-half,half),r.randrange(-half,half)
        if any((x-a)**2+(z-b)**2<165**2 for a,b in at): continue
        load(x-20,z-20,x+20,z+20,True); s('kill @e[type=marker]',f'execute positioned {x} 0 {z} positioned over motion_blocking_no_leaves run summon marker ~ ~ ~'); q=s.pos('@e[type=marker,limit=1]')
        y=int(q[1]) if q else None; wet=y is None or s.passed(f'block {x} {y-1} {z} water') or s.passed(f'block {x} {y-1} {z} ice') or s.passed(f'block {x} {y} {z} water')
        load(x-20,z-20,x+20,z+20,False)
        if not wet: break
    else: print('no room for',name); continue
    hard,what,f=P.PLACES[name]; c=f(r,x,y,z); low=[9**9]*3; high=[-9**9]*3
    for l in c:
        m=re.match(r'(?:execute .*? run )?(setblock|fill|summon \S+) (.*)',l)
        if not m: continue
        n=[int(float(v)) for v in re.findall(r'(?<![\w.:=\[{])-?\d+(?:\.\d+)?(?= |$)',m[2])[:6 if m[1]=='fill' else 3]]
        for i in range(0,len(n)-2,3):
            for k in range(3): low[k]=min(low[k],n[i+k]); high[k]=max(high[k],n[i+k])
    load(low[0]-4,low[2]-4,high[0]+4,high[2]+4,True); bad=0
    for l in c:
        a=s(l); bad+= bool(re.search('not loaded|Unknown|Incorrect|Expected|Invalid',a))
    load(low[0]-4,low[2]-4,high[0]+4,high[2]+4,False)
    at.append((x,z)); truth.append({'name':name,'hard':hard,'at':[x,y,z],'low':low,'high':high,'commands':len(c),'bad':bad})
    if len(truth)%10==0: print(f'{len(truth)} places, {time.time()-t0:.0f} s',flush=True)
s('kill @e[type=marker]','save-all flush'); s.stop(); json.dump(truth,open(sys.argv[5],'w'),indent=0); print('done',len(truth),'bad commands',sum(t['bad'] for t in truth),flush=True)
