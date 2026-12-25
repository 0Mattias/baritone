#!/usr/bin/env python3
"""local.py: the flight lab on a cloud computer of ours, without GitHub's machines.
    local.py setup [VERSION]             gets the game, the server and the builds' sources ready, and starts both once
    local.py fly "PART | BUILD | MORE"   flies a line of the plan here: BUILD is a name out of builds.txt or a commit, "A vs B" two of them
    local.py fly --dir CHECKOUT "PART | MORE"   the same with the build of a checkout on this computer, not pushed yet
Everything lies in ~/flight-lab. The servers listen on 127.0.0.1 only."""
import json, os, pathlib, re, shutil, subprocess, sys, time
here = pathlib.Path(__file__).parent; sys.path.insert(0, str(here)); home = pathlib.Path(os.environ.get("LAB_HOME", pathlib.Path.home() / "flight-lab"))
import mc
FORK = "0mattias/baritone"
SITES = "maven.wagyourtail.xyz maven.minecraftforge.net maven.neoforged.net repo.spongepowered.org maven.parchmentmc.net files.multimc.org impactdevelopment.github.io"


def sh(*c, **k): return subprocess.run([str(x) for x in c], **k)


def tools():
    for t, why in (("java", "Java 21 or newer"), ("xvfb-run", "apt-get install xvfb"), ("git", "git")):
        if not shutil.which(t): sys.exit(f"{t} is missing: {why}")


def game(version):
    d = home / f"mc-{version}"; t = time.time(); mc.setup(d, version); print(f"the game {version} is there, {time.time() - t:.0f} s"); return d


def built(what, out, env):
    """Gradle's own unoptimized jar, built here"""
    if out.exists(): return out
    r = sh("bash", here / "build.sh", *what[:1], out, *what[1:], env=env, capture_output=True, text=True)
    if r.returncode:
        said = r.stdout + r.stderr
        sys.exit("Baritone can't be built here yet: this computer's network settings don't allow all the sites its build needs (" + SITES + "). Use GitHub's machines until then, see QUEUE.md" if "403" in said else "the build failed:\n" + said[-3000:])
    print(f"built {out.name}"); return out


def setup(version=mc.VERSION):
    tools(); d = game(version); sys.path.insert(0, str(here)); from lab import Lab, OPTIONS
    w = home / "try"; shutil.rmtree(w, ignore_errors=True); lab = Lab(w / "out", d, "/dev/null", {}, w / "work"); t = time.monotonic(); s = lab.server("try", props={"level-type": "minecraft\\:flat"}).start(); print(f"the server started in {time.monotonic() - t:.0f} s")
    g = lab.work / "game"; g.mkdir(); (g / "options.txt").write_text("".join(f"{k}:{v}\n" for k, v in OPTIONS.items())); i = json.loads((d / "launch.json").read_text()); t = time.monotonic()
    p = sh_bg(["xvfb-run", "-a", "-s", "-screen 0 1280x720x24", "java", "-Xmx2G", "-cp", ":".join(str(d / q) for q in i["cp"]), i["main"], "--username", "Tester", "--version", version, "--gameDir", str(g), "--assetsDir", str(d / "assets"), "--assetIndex", i["index"], "--uuid", "0" * 32, "--accessToken", "0", "--userType", "legacy", "--versionType", "release", "--quickPlayMultiplayer", "127.0.0.1:25565"], g, w / "game.log")
    try: ok = s.log.wait("Tester joined the game", 120); print(f"a game joined it after {time.monotonic() - t:.0f} s" if ok else "the game didn't get in, see " + str(w / "game.log"))
    finally: os.killpg(p.pid, 15); s.stop()


def sh_bg(c, cwd, out): return subprocess.Popen(c, cwd=cwd, stdout=open(out, "wb"), stderr=subprocess.STDOUT, start_new_session=True)


def fly(a):
    tools(); own = None
    if a[0] == "--dir": own = pathlib.Path(a[1]).resolve(); a = a[2:]
    q = [x.strip() for x in a[0].split("|")]; known = {l.split()[0]: l.split() for l in (here / "builds.txt").read_text().split("\n") if l.strip() and not l.startswith("#")}
    part, b, more = (q[0], None, q[1] if len(q) > 1 else "") if own else (q[0], q[1], q[2] if len(q) > 2 else ""); env = {**os.environ, "GITHUB_REPOSITORY": FORK}; names = (b or "").split(" vs ")
    commit = lambda n: known[n][1] if n in known else n
    version = next((known[n][2] for n in names if n in known and len(known[n]) > 2 and known[n][2] in mc.LOADERS), mc.VERSION); d = game(version)
    if own:
        r = sh("./gradlew", ":fabric:build", "-x", "test", "-Pavailable_loaders=fabric", "-Pmod_version=1.0.0", cwd=own, capture_output=True, text=True)
        if r.returncode: sys.exit((r.stdout + r.stderr)[-3000:])
        jars = [max((own / "dist").glob("baritone-unoptimized-fabric-*.jar"), key=lambda f: f.stat().st_mtime)]; src = own
    else:
        jars = [built([commit(n)], home / f"jars/{commit(n)}.jar", env) for n in names]; src = home / f"src/{commit(names[0])}"
        if not src.exists(): sh("git", "init", "-q", src); sh("git", "-C", src, "fetch", "-q", "--depth", 1, f"https://github.com/{FORK}", commit(names[0]), check=True); sh("git", "-C", src, "checkout", "-q", "FETCH_HEAD", check=True)
    mod = built([known["second"][1] if version == mc.VERSION else commit(names[0]), "mod"], home / f"labtool-{version}.jar", env); n = f"{part}-{time.strftime('%H%M%S')}"; out = home / f"out/{n}"
    c = ["xvfb-run", "-a", "-s", "-screen 0 1280x720x24", sys.executable, "-u", here / "run.py", part, "--new", jars[0], *(["--old", jars[1]] if len(jars) > 1 else []), "--src", src, "--mc", d, "--mod", mod, "--out", out, "--work", home / f"work/{n}", *more.split()]
    if (home / "baritone-control").exists(): c += ["--control", home / "baritone-control"]
    e = sh(*c).returncode; shutil.rmtree(home / f"work/{n}", ignore_errors=True); print(f"recordings and logs: {out}"); sys.exit(e)


if __name__ == "__main__":
    a = sys.argv[1:]
    if a[:1] == ["setup"]: setup(*a[1:])
    elif a[:1] == ["fly"] and len(a) > 1: fly(a[1:])
    else: print(__doc__)
