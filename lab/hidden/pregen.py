"""pregen.py SEED X0 Z0 X1 Z1 DIR PORT: makes a vanilla world's chunks X0..X1, Z0..Z1 (chunk numbers), saved in DIR"""
import sys, time, pathlib, re
sys.path.insert(0,str(pathlib.Path(__file__).resolve().parent.parent))
from lab import Lab
seed,x0,z0,x1,z1=map(int,sys.argv[1:6]); d=pathlib.Path(sys.argv[6]); port=int(sys.argv[7])
lab=Lab(d/'out',pathlib.Path.home()/'flight-lab/mc-1.21.4','/dev/null',{},d)
s=lab.server('world',props={'level-seed':seed,'server-port':port,'rcon.port':port+1,'difficulty':'normal','view-distance':10,'simulation-distance':3},heap='3500M').start()
s('gamerule doMobSpawning false','gamerule randomTickSpeed 0','gamerule doFireTick false')
t=time.time(); n=0; S=16
total=((x1-x0)//S+1)*((z1-z0)//S+1); sq=[(x,z) for z in range(z0,z1+1,S) for x in (range(x0,x1+1,S) if ((z-z0)//S)%2==0 else reversed(range(x0,x1+1,S)))]
live=[]
def full(x,z): return all(s.passed(f'loaded {a*16} 64 {b*16}') for a in (x,min(x+S-1,x1)) for b in (z,min(z+S-1,z1)))
for x,z in sq:
    s(f'forceload add {x*16} {z*16} {min(x+S-1,x1)*16} {min(z+S-1,z1)*16}'); live.append((x,z))
    while len(live)>2:
        a=live[0]
        while not full(*a): time.sleep(.05)
        s(f'forceload remove {a[0]*16} {a[1]*16} {min(a[0]+S-1,x1)*16} {min(a[1]+S-1,z1)*16}'); live.pop(0); n+=1
        if n%10==0: print(f'{n} of {total} squares, {n*S*S/(time.time()-t):.0f} chunks a second',flush=True)
for a in live:
    while not full(*a): time.sleep(.05)
s('forceload remove all'); s('save-all flush'); s.stop(); print(f'done in {time.time()-t:.0f} s',flush=True)
