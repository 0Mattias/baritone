"""templates.py SERVER_JAR OUT: the blocks in the building pieces that come with the game, by structure"""
import zipfile,io,gzip,struct,json,sys,collections as C
z=zipfile.ZipFile(sys.argv[1]); inner=[n for n in z.namelist() if n.startswith('META-INF/versions/') and n.endswith('.jar')][0]
j=zipfile.ZipFile(io.BytesIO(z.read(inner)))
def nbt(b):
    p=0
    def u(f):
        nonlocal p; s=struct.calcsize(f); v=struct.unpack_from(f,b,p)[0]; p+=s; return v
    def st():
        nonlocal p; n=u('>H'); s=b[p:p+n].decode('utf-8','replace'); p+=n; return s
    def val(t):
        nonlocal p
        if t in (1,2,3,4,5,6): return u({1:'>b',2:'>h',3:'>i',4:'>q',5:'>f',6:'>d'}[t])
        if t==8: return st()
        if t==9: k=u('>b'); n=u('>i'); return [val(k) for _ in range(n)]
        if t==10:
            d={}
            while (k:=u('>b')): n=st(); d[n]=val(k)
            return d
        if t in (7,11,12): n=u('>i'); s={7:1,11:4,12:8}[t]; p+=n*s; return n
        raise ValueError(t)
    k=u('>b'); st(); return val(k)
NAME={'underwater_ruin':'ocean_ruin','bastion':'bastion_remnant','woodland_mansion':'mansion','nether_fossils':'fossil'}
out=C.defaultdict(set)
for n in j.namelist():
    if not n.startswith('data/minecraft/structure/') or not n.endswith('.nbt'): continue
    top=n.split('/')[3].replace('.nbt',''); top=NAME.get(top,top); d=nbt(gzip.decompress(j.read(n)))
    pal=d.get('palettes') or [d.get('palette',[])]
    for q in pal:
        for s in q: out[top].add(s['Name'].removeprefix('minecraft:'))
    for b in d.get('blocks',[]):
        m=b.get('nbt') or {}
        if isinstance(m,dict) and 'final_state' in m: out[top].add(m['final_state'].split('[')[0].split('{')[0].removeprefix('minecraft:'))
json.dump({k:sorted(v) for k,v in out.items()},open(sys.argv[2],'w')); print({k:len(v) for k,v in out.items()})
