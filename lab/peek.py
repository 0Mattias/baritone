"""peek.py SEED x y z R : makes that corner of the world and draws it, level by level (needs mc/server.jar)"""
import sys, os, subprocess, pathlib, time, struct, zlib, io, json
seed,x,y,z,R=sys.argv[1],*map(int,sys.argv[2:6])
d=pathlib.Path(f"w{seed}"); d.mkdir(exist_ok=True)
(d/"eula.txt").write_text("eula=true\n")
(d/"server.properties").write_text(f"level-seed={seed}\nserver-ip=127.0.0.1\nserver-port=25999\nonline-mode=false\nview-distance=3\nsimulation-distance=3\npause-when-empty-seconds=-1\n")
p=subprocess.Popen(["nice","java","-Xmx2G","-jar","/home/claude/mc/server.jar","nogui"],cwd=d,stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True)
for l in p.stdout:
    if "Done (" in l: break
p.stdin.write(f"tick freeze\nforceload add {x-R} {z-R} {x+R} {z+R}\n"); p.stdin.flush(); time.sleep(12)
p.stdin.write("save-all flush\nstop\n"); p.stdin.flush(); p.stdout.read(); p.wait()
def nbt(b):
    f=io.BytesIO(b); r=lambda n:f.read(n); u=lambda c,n:struct.unpack(">"+c,r(n))[0]
    s=lambda: r(u("H",2)).decode("utf8","replace")
    def v(t):
        if t==1:return u("b",1)
        if t==2:return u("h",2)
        if t==3:return u("i",4)
        if t==4:return u("q",8)
        if t==5:return u("f",4)
        if t==6:return u("d",8)
        if t==7:return r(u("i",4))
        if t==8:return s()
        if t==9:
            k=u("b",1);n=u("i",4);return [v(k) for _ in range(n)]
        if t==10:
            o={}
            while (k:=u("b",1)):
                n=s();o[n]=v(k)
            return o
        if t==11:n=u("i",4);return struct.unpack(f">{n}i",r(4*n))
        if t==12:n=u("i",4);return struct.unpack(f">{n}q",r(8*n))
    u("b",1);s();return v(10)
C={}
def chunk(cx,cz):
    if (cx,cz) in C:return C[cx,cz]
    b=(d/f"world/region/r.{cx>>5}.{cz>>5}.mca").read_bytes(); i=4*((cx&31)+(cz&31)*32); o=int.from_bytes(b[i:i+3],"big")*4096
    n=int.from_bytes(b[o:o+4],"big"); c=nbt(zlib.decompress(b[o+5:o+4+n])); C[cx,cz]={s["Y"]:s for s in c["sections"]}; return C[cx,cz]
def block(x,y,z):
    s=chunk(x>>4,z>>4).get(y>>4); 
    if not s or "block_states" not in s:return "air"
    pal=s["block_states"]["palette"]; dat=s["block_states"].get("data")
    if not dat:e=pal[0]
    else:
        bits=max(4,(len(pal)-1).bit_length()); per=64//bits; i=((y&15)<<8)|((z&15)<<4)|(x&15); e=pal[(dat[i//per]>>(bits*(i%per)))&((1<<bits)-1)]
    return e["Name"][10:]+("" if e.get("Properties",{}).get("level","0")=="0" else "~")
for yy in range(y+4,y-4,-1):
    print("y",yy)
    for zz in range(z-R,z+R+1): print("%5d "%zz+"".join({"air":".","cave_air":".","lava":"L","lava~":"l","water":"W","water~":"w","obsidian":"O"}.get(block(xx,yy,zz),"#") if (xx,zz)!=(x,z) else {"air":"_"}.get(block(xx,yy,zz),"@") for xx in range(x-R,x+R+1)))
