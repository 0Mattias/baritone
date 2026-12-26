"""Part 6 of the first list and SKILLS-AGAIN: swarm/skills.py of the commit that is tested, with its own marks. --only and --times go through to it."""
import json, pathlib, re, subprocess, sys

FLAT = '{"biome":"minecraft:plains","features":false,"lakes":false,"layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:stone","height":123},{"block":"minecraft:dirt","height":3},{"block":"minecraft:grass_block","height":1}],"structure_overrides":["minecraft:strongholds"]}'


def run(lab, more):
    s = lab.server(props={"level-type": "minecraft\\:flat", "generator-settings": FLAT, "difficulty": "normal", "view-distance": 10, "level-seed": 1}).start()
    g = lab.game("Bot1", view=10, settings={"swarmPlanner": "127.0.0.1:4747"}).start().join()
    lab.say("in: " + str(g.state()))
    script = lab.src / "swarm/skills.py"; tries = 0
    if "--times" in more:  # each of --only that often. skills.py itself has no such thing
        i = more.index("--times"); tries = int(more[i + 1]); more = more[:i] + more[i + 2:]
        script = script.with_name("skills_often.py"); script.write_text(re.sub(r"@trial\(\d+, \d+,", f"@trial({tries}, {tries},", (lab.src / "swarm/skills.py").read_text()))
    p = subprocess.run([sys.executable, "-u", str(script), "lab", "--out", str(lab.out / "skills.txt"), *more], stdout=open(lab.out / "skills.log", "w"), stderr=subprocess.STDOUT)
    said = (lab.out / "skills.log").read_text()
    print(said)
    lab.say(f"skills.py ended with {p.returncode}")
    f = lab.out / "skills.txt"
    if f.exists():
        for r in json.loads(f.read_text())["trials"]:
            each = [f"x {e['x']}: {', '.join(map(str, e['notes']))[:300]}" for e in r["each"] if not e["ok"]]
            lab.result("skill " + r["trial"], r["what"], None if r["void"] else r["passed"], f"{r['good']} of {r['of']}", f"{r['need']} of {r['of']}", each)
