#!/usr/bin/env python3
"""local.py: the flight lab on a cloud computer of ours, without GitHub's machines.
    local.py setup [VERSION]             gets the game, the server and the builds' sources ready, and starts both once
    local.py fly "PART | BUILD | MORE"   flies a line of the plan here: BUILD is a name out of builds.txt or a commit, "A vs B" two of them
    local.py fly --dir CHECKOUT "PART | MORE"   the same with the build of a checkout on this computer, not pushed yet
    local.py quick "PART | BUILD | MORE"   the same for a part on foot, sooner: on a faster clock, and what doesn't pass there flies once more at normal speed, which is what counts
LAB_CONTROL=FILE in front takes a controller of your own for the parts with several bots.
LAB_FASTER=3 in front lets the test's clock run three times as fast, for the server, the games and the scripts alike. See clock/README.md.
LAB_TIMER=3 in front lets only the games run three times as fast, as a player's timer mod does, and the server as always. LAB_TIMER=Runner:3 only that one.
Everything lies in ~/flight-lab. The servers listen on 127.0.0.1 only."""
import fcntl, hashlib, json, os, pathlib, re, shutil, subprocess, sys, time
here = pathlib.Path(__file__).parent; sys.path.insert(0, str(here)); home = pathlib.Path(os.environ.get("LAB_HOME", pathlib.Path.home() / "flight-lab"))
import mc
FORK = "0mattias/baritone"


def sh(*c, **k): return subprocess.run([str(x) for x in c], **k)


def tools():
    for t, why in (("java", "Java 21 or newer"), ("xvfb-run", "apt-get install xvfb"), ("git", "git")):
        if not shutil.which(t): sys.exit(f"{t} is missing: {why}")


def game(version):
    d = home / f"mc-{version}"; t = time.time(); mc.setup(d, version); print(f"the game {version} is there, {time.time() - t:.0f} s"); return d


def gradle(src, out, mod=False):
    """Builds the Fabric jar of a checkout with Fabric's own Loom, or the lab's mod. The same source as on GitHub, another build tool: Baritone's own asks for a site that our computers may not open"""
    home.mkdir(parents=True, exist_ok=True); held = open(home / "build.lock", "w"); fcntl.flock(held, fcntl.LOCK_EX)  # one build at a time, they share a folder. Let go of when this returns
    d = home / ("build-mod" if mod else "build"); shutil.copytree(here / "local", d, dirs_exist_ok=True); shutil.rmtree(d / "build", ignore_errors=True); g = shutil.which("gradle") or sys.exit("gradle 8.12 or newer is missing")
    for i in range(6):  # Maven Central holds back who asks too often. What came so far is kept
        r = sh(g, "--no-daemon", "--max-workers=3", "build", "-x", "test", f"-Psrc={src}", *(["-Pkind=mod"] if mod else []), cwd=d, capture_output=True, text=True)
        if r.returncode == 0: break
        said = "\n".join(l for l in (r.stdout + r.stderr).split("\n") if "error:" in l or "Could not" in l or "status code" in l)[:3000]
        if not re.search("Could not (find|GET|HEAD|resolve)|status code", said) or "error:" in said or i == 5: sys.exit("the build failed:\n" + (said or (r.stdout + r.stderr)[-3000:]))
        print("Maven Central holds us back, once more in 30 s", flush=True); time.sleep(30)
    out.parent.mkdir(parents=True, exist_ok=True); shutil.copy(next(f for f in (d / "build/libs").glob("*.jar") if "sources" not in f.name), out); print(f"built {out.name}", flush=True); return out


def source(commit):
    src = home / f"src/{commit}"
    if not (src / ".git/FETCH_HEAD").exists(): sh("git", "init", "-q", src); sh("git", "-C", src, "fetch", "-q", "--depth", 1, f"https://github.com/{FORK}", commit, check=True); sh("git", "-C", src, "checkout", "-q", "FETCH_HEAD", check=True)
    return src


def controller():
    """The bots' controller, out of its source on the fork. Five minutes or so, once for each commit"""
    commit = (here / "controller.txt").read_text().split()[0]; f = home / f"control/{commit}/baritone-control"
    if not f.exists():
        shutil.which("cargo") or sys.exit("cargo is missing, and the bots' controller is written in Rust"); print("building the bots' controller", flush=True)
        sh("cargo", "build", "--release", "-q", cwd=source(commit), check=True); f.parent.mkdir(parents=True); shutil.copy(source(commit) / "target/release/baritone-control", f)
    return f


def setup(version=mc.VERSION):
    tools(); d = game(version); sys.path.insert(0, str(here)); from lab import Lab, OPTIONS
    w = home / "try"; shutil.rmtree(w, ignore_errors=True); lab = Lab(w / "out", d, "/dev/null", {}, w / "work"); t = time.monotonic(); s = lab.server("try", props={"level-type": "minecraft\\:flat"}).start(); print(f"the server started in {time.monotonic() - t:.0f} s")
    g = lab.work / "game"; g.mkdir(); (g / "options.txt").write_text("".join(f"{k}:{v}\n" for k, v in OPTIONS.items())); i = json.loads((d / "launch.json").read_text()); t = time.monotonic()
    p = sh_bg(["xvfb-run", "-a", "-s", "-screen 0 1280x720x24", "java", "-Xmx2G", "-cp", ":".join(str(d / q) for q in i["cp"]), i["main"], "--username", "Tester", "--version", version, "--gameDir", str(g), "--assetsDir", str(d / "assets"), "--assetIndex", i["index"], "--uuid", "0" * 32, "--accessToken", "0", "--userType", "legacy", "--versionType", "release", "--quickPlayMultiplayer", "127.0.0.1:25565"], g, w / "game.log")
    try: ok = s.log.wait("Tester joined the game", 120); print(f"a game joined it after {time.monotonic() - t:.0f} s" if ok else "the game didn't get in, see " + str(w / "game.log"))
    finally: os.killpg(p.pid, 15); s.stop()


def clock():
    """The clock that a whole test shares, out of its source"""
    c = here / "clock/clock.c"; f = home / f"clock-{hashlib.sha256(c.read_bytes()).hexdigest()[:8]}.so"
    if not f.exists():
        cc = shutil.which("cc") or shutil.which("gcc") or shutil.which("clang") or sys.exit("a C compiler is missing, LAB_FASTER needs one"); t = f.with_suffix(f".{os.getpid()}"); sh(cc, "-O2", "-shared", "-fPIC", "-o", t, c, "-ldl", check=True); t.rename(f)
    return f


# the parts on foot that say the same on a faster clock: how many times as fast to ask for, and how a result's name leads to the check that flies again
FOOT = {"core": (5, r"(\d+\.\d+)"), "batch34": (5, r"(\d+\.\d+)"), "batch56": (5, r"(\d+\.\d+)"), "batch789": (5, r"(\d+\.\d+)"), "batch10": (5, r"(\d+\.\d+)"), "gaps": (5, r"F(\d+)"), "build": (5, r"(C\d)"), "skills": (5, r"skill (\S+)"), "pace": (10, r"pace (\S+)")}


def sh_bg(c, cwd, out): return subprocess.Popen(c, cwd=cwd, stdout=open(out, "wb"), stderr=subprocess.STDOUT, start_new_session=True)


def fly(a, faster=os.environ.get("LAB_FASTER"), instead=None):
    """instead: what comes after the build, in place of what the line says. Returns how it ended, and where everything lies"""
    tools(); own = None
    if a[0] == "--dir": own = pathlib.Path(a[1]).resolve(); a = a[2:]
    q = [x.strip() for x in a[0].split("|")]; known = {l.split()[0]: l.split() for l in (here / "builds.txt").read_text().split("\n") if l.strip() and not l.startswith("#")}
    part, b, more = (q[0], None, q[1] if len(q) > 1 else "") if own else (q[0], q[1], q[2] if len(q) > 2 else ""); names = (b or "").split(" vs "); more = more if instead is None else instead
    commit = lambda n: known[n][1] if n in known else n
    version = next((known[n][2] for n in names if n in known and len(known[n]) > 2 and known[n][2] in mc.LOADERS), mc.VERSION); d = game(version)
    if own: src, jars = own, [gradle(own, home / f"jars/own-{os.getpid()}.jar")]
    else: src = source(commit(names[0])); jars = [j if (j := home / f"jars/{commit(n)}.jar").exists() else gradle(source(commit(n)), j) for n in names]
    mod = home / f"labtool-{hashlib.sha256(b''.join(f.read_bytes() for f in sorted((here / 'mod').rglob('*.java')))).hexdigest()[:8]}.jar"
    if not mod.exists():
        m = home / "mod-src"; shutil.rmtree(m, ignore_errors=True); m.mkdir(parents=True); shutil.copy(src / "gradle.properties", m); sh(sys.executable, here / "mod.py", "put", m, check=True); gradle(m, mod, True)
    n = f"{part}-{time.strftime('%H%M%S')}-{os.getpid()}"; out = home / f"out/{n}"
    fast = []
    if faster: out.mkdir(parents=True); fast = ["env", f"LD_PRELOAD={clock()}", f"LAB_CLOCK={out / 'clock'}", f"LAB_FASTER={faster}"]
    c = ["xvfb-run", "-a", "-s", "-screen 0 1280x720x24", *fast, sys.executable, "-u", here / "run.py", part, "--new", jars[0], *(["--old", jars[1]] if len(jars) > 1 else []), "--src", src, "--mc", d, "--mod", mod, "--out", out, "--work", home / f"work/{n}", *more.split()]
    if "lab.control" in (here / f"parts/{part}.py").read_text() or re.search("from swarm|import swarm", (here / f"parts/{part}.py").read_text()): c += ["--control", os.environ.get("LAB_CONTROL") or controller()]
    if os.geteuid() == 0 and shutil.which("unshare"): c = ["unshare", "-n", sys.executable, here / "lo.py", *c]  # so two flights at once don't take each other's ports, and nobody else reaches the server
    e = sh(*c).returncode; shutil.rmtree(home / f"work/{n}", ignore_errors=True); print(f"recordings and logs: {out}", flush=True); return e, out


def quick(a):
    """A round on foot on a faster clock. A pass there counts. Whatever else comes out flies once more at normal speed, since a few things hang on a single tick"""
    line = [x.strip() for x in a[-1].split("|")]; part = line[0]; more = (line[1:] if a[0] == "--dir" else line[2:]) or [""]; more = more[0].split(); t = time.time()
    if part not in FOOT: sys.exit(f"{part} isn't on foot, or was never held against normal speed. Take fly for it. On foot are: {', '.join(FOOT)}")
    e, out = fly(a, os.environ.get("LAB_FASTER") or FOOT[part][0]); f = out / "results.jsonl"; got = [json.loads(l) for l in f.read_text().split("\n") if l] if f.exists() else []; took = time.time() - t
    again = [] if part == "pace" else list(dict.fromkeys(m[1] if (m := re.match(FOOT[part][1], r["check"])) else r["check"] for r in got if r["ok"] is not True)); good = sum(r["ok"] is True for r in got)
    print(f"=== QUICK: {good} of {len(got)} passed on the faster clock, {took:.0f} s with everything" + (f". Once more at normal speed: {', '.join(again)}" if again else "") + ("" if not e else ". It broke off, so what has no result above hasn't flown"), flush=True)
    if not again: return e, out
    if part == "core": again = list(dict.fromkeys("1.25" if x == "1.26" else x for x in again))  # they fly together
    if part == "skills": rest = re.sub(r"--only \S+", "", " ".join(more)) + " --only " + ",".join(again)
    else: rest = " ".join([",".join(again), *(more[1:] if more and not more[0].startswith("-") else more)])
    e2, out2 = fly(a, None, rest); f = out2 / "results.jsonl"; now = [json.loads(l) for l in f.read_text().split("\n") if l] if f.exists() else []; last = {r["check"]: True for r in now}
    for r in now: last[r["check"]] = False if r["ok"] is False or last[r["check"]] is False else None if r["ok"] is None or last[r["check"]] is None else True
    gone = [x for x in again if not any(x in (r["check"], (re.match(FOOT[part][1], r["check"]) or [0, 0])[1]) for r in now)]
    names = lambda ok: ", ".join(k for k, v in last.items() if v is ok) or "none"
    print(f"=== QUICK, the end: missed at normal speed too: {names(False)}. Can not say: {names(None)}. {"No answer the second time: " + ", ".join(gone) + ". " if gone else ""}Everything else passed. {time.time() - t:.0f} s with everything" + ("" if not (e or e2) else ". But a run broke off, see above")); return e or e2, out2


if __name__ == "__main__":
    a = sys.argv[1:]
    if a[:1] == ["setup"]: setup(*a[1:])
    elif a[:1] == ["fly"] and len(a) > 1: sys.exit(fly(a[1:])[0])
    elif a[:1] == ["quick"] and len(a) > 1: sys.exit(quick(a[1:])[0])
    else: print(__doc__)
