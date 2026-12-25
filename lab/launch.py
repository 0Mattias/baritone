#!/usr/bin/env python3
"""Fetches Minecraft 1.21.4 with Fabric's loader from their official servers, and starts it. For a build machine only.
launch.py setup DIR | launch.py run DIR GAMEDIR JAR [JVM ARGS...]"""
import concurrent.futures as cf, hashlib, json, os, pathlib, subprocess, sys, urllib.request
VERSION, LOADER = "1.21.4", "0.16.9"
def get(url):
    for i in range(5):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "ci"}), timeout=60) as r: return r.read()
        except Exception as e:
            if i == 4: raise
def fetch(url, path, sha=None):
    if path.exists(): return
    data = get(url)
    if sha and hashlib.sha1(data).hexdigest() != sha: raise SystemExit("bad download " + url)
    path.parent.mkdir(parents=True, exist_ok=True); path.write_bytes(data)
def allowed(lib):
    rules = lib.get("rules")
    if not rules: return True
    ok = False
    for r in rules:
        if "os" not in r or r["os"].get("name") == "linux": ok = r["action"] == "allow"
    return ok
def setup(d):
    manifest = json.loads(get("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"))
    v = next(x for x in manifest["versions"] if x["id"] == VERSION)
    meta = json.loads(get(v["url"]))
    fabric = json.loads(get(f"https://meta.fabricmc.net/v2/versions/loader/{VERSION}/{LOADER}/profile/json"))
    jobs, cp, have = [], [], set()
    for lib in fabric["libraries"]:
        g, a, ver = lib["name"].split(":")[:3]
        rel = f"{g.replace('.', '/')}/{a}/{ver}/{a}-{ver}.jar"
        jobs.append((lib["url"].rstrip("/") + "/" + rel, d / "libraries" / rel, None)); cp.append("libraries/" + rel); have.add((g, a))
    for lib in meta["libraries"]:
        art = lib.get("downloads", {}).get("artifact")
        if not art or not allowed(lib): continue
        name = lib["name"].split(":")
        if tuple(name[:2]) in have and len(name) == 3: continue
        jobs.append((art["url"], d / "libraries" / art["path"], art["sha1"])); cp.append("libraries/" + art["path"])
    jobs.append((meta["downloads"]["client"]["url"], d / "client.jar", meta["downloads"]["client"]["sha1"])); cp.append("client.jar")
    jobs.append((meta["downloads"]["server"]["url"], d / "server.jar", meta["downloads"]["server"]["sha1"]))
    index = json.loads(get(meta["assetIndex"]["url"])); iid = meta["assetIndex"]["id"]
    (d / "assets/indexes").mkdir(parents=True, exist_ok=True); (d / f"assets/indexes/{iid}.json").write_text(json.dumps(index))
    for name, o in index["objects"].items():
        if name.endswith(".ogg"): continue  # nobody listens
        h = o["hash"]; jobs.append((f"https://resources.download.minecraft.net/{h[:2]}/{h}", d / "assets/objects" / h[:2] / h, h))
    with cf.ThreadPoolExecutor(16) as ex: list(ex.map(lambda j: fetch(*j), jobs))
    (d / "launch.json").write_text(json.dumps({"cp": cp, "main": fabric["mainClass"], "index": iid}))
FILM = ["graphicsMode:1", "ao:true", "entityShadows:true", "renderClouds:\"fancy\"", "fov:0.0", "bobView:false", "fovEffectScale:0.0", "gamma:0.8"] if os.environ.get("LAB_FILM") else ["graphicsMode:0", "ao:false", "entityShadows:false"]
def run(d, game, jar, jvm):
    info = json.loads((d / "launch.json").read_text())
    (game / "mods").mkdir(parents=True, exist_ok=True)
    for old in (game / "mods").glob("*.jar"): old.unlink()
    (game / "mods/baritone.jar").write_bytes(pathlib.Path(jar).read_bytes())
    (game / "options.txt").write_text("\n".join(["version:4189", "renderDistance:" + os.environ.get("LAB_VIEW", "10"), "simulationDistance:6", "pauseOnLostFocus:false", "onboardAccessibility:false", "tutorialStep:none",
        "maxFps:" + ("120" if os.environ.get("LAB_FILM") else "60"), "enableVsync:false", "inactivityFpsLimit:\"minimized\"", "skipMultiplayerWarning:true", "joinedFirstServer:true", "soundCategory_master:0.0", "narrator:0"] + FILM) + "\n")
    cp = ":".join(str(d / p) for p in info["cp"])
    cmd = ["java", *(["-Xms2G", "-Xmx4G"] if os.environ.get("LAB_FILM") else ["-Xms1G", "-Xmx" + os.environ.get("LAB_HEAP", "1900M")]), "-XX:+UnlockExperimentalVMOptions", "-XX:+UseG1GC", "-XX:G1NewSizePercent=20", "-XX:G1ReservePercent=20", "-XX:MaxGCPauseMillis=50", "-XX:G1HeapRegionSize=" + ("32M" if os.environ.get("LAB_FILM") else "4M"),
           *jvm, "-cp", cp, info["main"], "--username", os.environ.get("LAB_USER", "Bot"), "--version", VERSION, "--gameDir", str(game), "--assetsDir", str(d / "assets"), "--assetIndex", info["index"],
           "--accessToken", "0", "--userType", "legacy", "--versionType", "release", "--width", os.environ.get("LAB_WIDTH", "854"), "--height", os.environ.get("LAB_HEIGHT", "480"), *os.environ.get("LAB_ARGS", "").split()]
    os.chdir(game); os.execvp("java", cmd)
a = sys.argv
if a[1] == "setup": setup(pathlib.Path(a[2]).resolve())
else: run(pathlib.Path(a[2]).resolve(), pathlib.Path(a[3]).resolve(), a[4], a[5:])
