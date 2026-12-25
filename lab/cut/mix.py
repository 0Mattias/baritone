import sys,json,bisect,subprocess,glob
# mix.py EDIT.txt OUT : each line PREFIX SHOT FROM TO [SPEED]. small numbers at the edge, straight cuts
C="/mnt/project-files/baritone-survival/film/clean"
R=json.load(open("/home/claude/cut/runs.json"))   # prefix: {dir, plan, offset, tag, start:{shot:seconds}}
class Run:
    def __init__(s,r):
        s.r=r; P=json.load(open(r["plan"])); s.A=P["anchors"]; s.fps=P["fps"]; s.first=float(open(r["dir"]+"/first").read())
        s.F={}; 
        for l in open(r["dir"]+"/frames.tsv").read().splitlines():
            f=l.split("\t"); s.F.setdefault(int(f[1])+1,[]).append((float(f[2]),float(f[6]),float(f[4])))
    def t(s,ms):
        w=(ms-s.first)/1000; A=s.A; i=min(max(1,bisect.bisect([a[0] for a in A],w)),len(A)-1); a,b=A[i-1],A[i]
        return max(0,a[1]+(b[1]-a[1])*(w-a[0])/max(1,b[0]-a[0]))+s.r["offset"]
import os
runs={k:Run(v) for k,v in R.items() if os.path.exists(v["dir"]+"/first")}
W,H,fps=1920,1080,30; ins=[]; flt=[]; ev=[]; at=0.0
def ts(x): c=round(x*100); return f"{c//360000}:{c//6000%60:02d}:{c//100%60:02d}.{c%100:02d}"
def box(x,w,h): return f"m {x:.1f} 0 l {x+w:.1f} 0 {x+w:.1f} {h} {x:.1f} {h} "
for i,l in enumerate(x for x in open(sys.argv[1]).read().splitlines() if x.strip() and x[0]!="#"):
    f=l.split(); p,shot,a,b=f[0],int(f[1]),float(f[2]),float(f[3]); v=float(f[4]) if len(f)>4 else 1.0
    r=runs[p]; st=r.r.get("start",{}).get(str(shot),0); clip=glob.glob(f"{C}/{p}{shot:02d}-*.mp4")[0]
    n=round((b-a)/v*fps); ins+=["-i",clip]; flt.append(f"[{i}:v]trim=start={a-st:.4f}:end={b-st:.4f},setpts=(PTS-STARTPTS)/{v},fps={fps},trim=end_frame={n},setsar=1[v{i}]")
    fr=r.F[shot]
    for k in range(0,n,3):
        s=fr[min(len(fr)-1,round((a+k/fps*v)*fps))]; t=int(r.t(s[0])); hp=round(s[1]); t0,t1=at+k/fps,at+min(n,k+3)/fps
        d=lambda y,x:ev.append(f"Dialogue: 0,{ts(t0)},{ts(t1)},S,,0,0,0,,{{\\an{y}{x}")
        d(1,f"\\pos(40,1044)}}{t//3600}:{t//60%60:02d}:{t%60:02d}{{\\fs19\\alpha&H60&}}   {r.r['tag']}")
        d(3,f"\\pos(1880,1044)}}{hp}")
        live="".join(box(j*6,3.4,11) for j in range(hp)); dead="".join(box(j*6,3.4,11) for j in range(hp,20))
        if live: d(7,f"\\pos(1716,1026)\\p1\\bord0\\shad0}}{live}")
        if dead: d(7,f"\\pos(1716,1026)\\p1\\bord0\\shad0\\1c&H3F21D0&\\1a&H50&}}{box(0,0.01,11)}{dead}")
    at+=n/fps
open("/home/claude/cut/t/mix.ass","w").write("[Script Info]\nScriptType: v4.00+\nPlayResX: 1920\nPlayResY: 1080\n\n[V4+ Styles]\nFormat: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding\nStyle: S,Charter,32,&H10DFE8EC,&H0,&H90000000,&H90000000,0,0,0,0,100,100,0,0,1,0,1.2,1,0,0,0,1\n\n[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n"+"\n".join(ev)+"\n")
g=";".join(flt)+";"+"".join(f"[v{i}]" for i in range(len(flt)))+f"concat=n={len(flt)}:v=1[c];[c]ass=/home/claude/cut/t/mix.ass:fontsdir=/mnt/project-files/anaphase-look/fonts[o]"
print(round(at,1),"seconds",len(flt),"shots"); subprocess.run(["ffmpeg","-v","error","-y",*ins,"-filter_complex",g,"-map","[o]","-r",str(fps),"-c:v","libx264","-crf",sys.argv[3] if len(sys.argv)>3 else "19","-preset","medium","-pix_fmt","yuv420p","-movflags","+faststart",sys.argv[2]],check=True)
