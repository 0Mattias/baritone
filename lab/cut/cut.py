import sys,json,subprocess,bisect,os
from PIL import Image,ImageDraw,ImageFont
# cut.py RUNDIR STORYJSON OFFSET CLEANDIR PREFIX OUT KEEP : KEEP is "shot:from-to:name,..." in seconds of that shot. Each clean and in full quality, and all one after the other with small numbers
d,plan,off,clean,pre,out,keep=sys.argv[1:8]; off=float(off)
P=json.load(open(plan)); A=P["anchors"]; fps=P["fps"]; W,H=P["size"]
F=[l.split("\t") for l in open(f"{d}/frames.tsv").read().splitlines()]
first=float(open(f"{d}/first").read())
def game(ms):
    w=(ms-first)/1000; i=min(max(1,bisect.bisect([a[0] for a in A],w)),len(A)-1); a,b=A[i-1],A[i]
    return a[1]+(b[1]-a[1])*(w-a[0])/max(1,b[0]-a[0])
K={}
for x in keep.split(","):
    s,r,n=x.split(":"); a,b=map(float,r.split("-")); K[int(s)]=(round(a*fps),round(b*fps),n)
k=H/720; T="/mnt/project-files/anaphase-look/fonts/Charter-Regular.ttf"
big=ImageFont.truetype(T,round(17*k)); bone=(236,232,223)
raw="-f rawvideo -pix_fmt rgb24 -s %dx%d -r %d"%(W,H,fps)
def enc(p,crf): return subprocess.Popen(f"ffmpeg -v error -y {raw} -i - -c:v libx264 -crf {crf} -preset medium -pix_fmt yuv420p -colorspace bt709 -color_primaries bt709 -color_trc bt709 -vf scale=out_color_matrix=bt709 -movflags +faststart".split()+[p],stdin=subprocess.PIPE)
src=subprocess.Popen(["ffmpeg","-v","error","-i",f"{d}/film.mp4","-f","rawvideo","-pix_fmt","rgb24","-"],stdout=subprocess.PIPE)
dst=enc(out,18); one=None; cur=None; n=0; prev=None
for f in F:
    b=src.stdout.read(W*H*3)
    if len(b)<W*H*3: break
    s=int(f[1]); n=0 if s!=prev else n+1; prev=s
    if s not in K or not K[s][0]<=n<K[s][1]: continue
    if cur!=s:
        if one: one.stdin.close(); one.wait()
        os.makedirs(clean,exist_ok=True); one=enc(f"{clean}/{pre}{s+1:02d}-{K[s][2]}.mp4",13); cur=s
    one.stdin.write(b)
    im=Image.frombytes("RGB",(W,H),b); o=Image.new("RGBA",(W,H),(0,0,0,0)); g=ImageDraw.Draw(o); m=round(24*k)
    t=max(0,game(float(f[2])))+off; hp=round(float(f[6]))
    def put(x,y,v,right=False):
        x-=g.textlength(v,font=big) if right else 0
        g.text((x+1,y+1),v,font=big,fill=(0,0,0,150)); g.text((x,y),v,font=big,fill=bone+(240,))
    y=H-m-round(17*k); put(m,y,f"{int(t)//3600:d}:{int(t)//60%60:02d}:{int(t)%60:02d}"); put(W-m,y,f"{hp}",True)
    bw=4*k; x0=W-m-round(30*k)-20*bw
    for i in range(20):
        x=x0+i*bw; g.rectangle([x,H-m-round(8*k),x+bw*.55,H-m-round(1*k)],fill=(bone+(235,)) if i<hp else (208,33,63,150))
    dst.stdin.write(Image.alpha_composite(im.convert("RGBA"),o).convert("RGB").tobytes())
if one: one.stdin.close(); one.wait()
dst.stdin.close(); dst.wait()
