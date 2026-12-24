#!/usr/bin/env python3
"""Minecraft for a test machine: the client with Fabric's loader and the server, from their official servers. And what differs between versions.
mc.py setup DIR [VERSION] gets both. Used by lab.py. The server is private: it listens on this machine only and is thrown away with it."""
import concurrent.futures as cf, hashlib, json, pathlib, re, sys, urllib.request
VERSION = "1.21.4"
# the loader is the one that the version's own branch is built with (fabric_version in gradle.properties)
LOADERS = {"1.21.4": "0.16.9", "1.21.5": "0.16.10", "1.21.8": "0.16.14", "1.21.10": "0.17.2", "1.21.11": "0.18.5", "26.1.2": "0.19.3", "26.2": "0.19.3"}
RULES = {"doDaylightCycle": "advance_time", "doWeatherCycle": "advance_weather", "doMobSpawning": "spawn_mobs", "keepInventory": "keep_inventory", "doImmediateRespawn": "immediate_respawn", "randomTickSpeed": "random_tick_speed",
         "naturalRegeneration": "natural_health_regeneration", "spawnRadius": "respawn_radius", "commandBlockOutput": "command_block_output", "sendCommandFeedback": "send_command_feedback"}
SLOTS = {"100": "feet", "101": "legs", "102": "chest", "103": "head", "-106": "offhand"}


def num(version): return tuple(map(int, version.split(".")))
def java(version): return "25" if num(version) >= (26,) else "21"


def fit(version, line):
    """A console command as this version wants it. All commands are written for 1.21.4, and every one goes through here on its way to the server"""
    v = num(version)
    if v >= (1, 21, 5):
        line = re.sub(r"enchantments=\{levels:(\{[^{}]*\})\}", r"enchantments=\1", line)
        line = re.sub(r"\bInventory\[\{Slot:(10[0-3]|-106)b\}\]", lambda m: "equipment." + SLOTS[m[1]], line)
    if v >= (1, 21, 11):
        line = re.sub(r"\bgamerule doFireTick (\w+)", lambda m: f"gamerule fire_spread_radius_around_player {0 if m[1] == 'false' else 128}", line)
        line = re.sub(r"\bgamerule (\w+)", lambda m: "gamerule " + RULES.get(m[1], m[1]), line)
    return line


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


def setup(d, version=VERSION):
    if (d / "launch.json").exists() and (d / "server.jar").exists(): return
    manifest = json.loads(get("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"))
    meta = json.loads(get(next(x for x in manifest["versions"] if x["id"] == version)["url"]))
    fabric = json.loads(get(f"https://meta.fabricmc.net/v2/versions/loader/{version}/{LOADERS[version]}/profile/json"))
    jobs, cp, have = [], [], set()
    for lib in fabric["libraries"]:
        g, a, ver = lib["name"].split(":")[:3]
        if a == "intermediary" and num(version) >= (26,): continue  # these games come with their own names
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
    (d / "launch.json").write_text(json.dumps({"cp": cp, "main": fabric["mainClass"], "index": iid, "version": version}))


if __name__ == "__main__": setup(pathlib.Path(sys.argv[2]).resolve(), *sys.argv[3:])
