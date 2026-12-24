#!/usr/bin/env python3
"""Minecraft 1.21.4 for a test machine: the client with Fabric's loader and the server, from their official servers.
mc.py setup DIR gets both. Used by lab.py. The server is private: it listens on this machine only and is thrown away with it."""
import concurrent.futures as cf, hashlib, json, pathlib, sys, urllib.request
VERSION, LOADER = "1.21.4", "0.16.9"


def get(url):
    for i in range(6):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "ci"}), timeout=60) as r: return r.read()
        except Exception:
            if i == 5: raise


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
    if (d / "launch.json").exists() and (d / "server.jar").exists(): return
    manifest = json.loads(get("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"))
    meta = json.loads(get(next(x for x in manifest["versions"] if x["id"] == VERSION)["url"]))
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
    for what, name in (("client", "client.jar"), ("server", "server.jar")):
        jobs.append((meta["downloads"][what]["url"], d / name, meta["downloads"][what]["sha1"]))
    cp.append("client.jar")
    index = json.loads(get(meta["assetIndex"]["url"])); iid = meta["assetIndex"]["id"]
    (d / "assets/indexes").mkdir(parents=True, exist_ok=True); (d / f"assets/indexes/{iid}.json").write_text(json.dumps(index))
    for name, o in index["objects"].items():
        if name.endswith(".ogg"): continue  # nobody listens
        h = o["hash"]; jobs.append((f"https://resources.download.minecraft.net/{h[:2]}/{h}", d / "assets/objects" / h[:2] / h, h))
    with cf.ThreadPoolExecutor(16) as ex: list(ex.map(lambda j: fetch(*j), jobs))
    (d / "launch.json").write_text(json.dumps({"cp": cp, "main": fabric["mainClass"], "index": iid}))


if __name__ == "__main__": setup(pathlib.Path(sys.argv[2]).resolve())
