#!/usr/bin/env python3
"""The lab's own little mod. mod.py put CHECKOUT copies its source into a checkout of Baritone (any 1.21.4 one), mod.py take JAR OUT makes the mod
out of the unoptimized jar that Gradle built there. Baritone's own jar under test is built without it."""
import json, pathlib, shutil, sys, zipfile
here = pathlib.Path(__file__).parent / "mod"
if sys.argv[1] == "put":
    to = pathlib.Path(sys.argv[2]) / "src/launch/java/labtool"
    (to / "mixins").mkdir(parents=True)
    shutil.copy(here / "Lab.java", to)
    for f in here.glob("Mixin*.java"): shutil.copy(f, to / "mixins")
else:
    names = []
    with zipfile.ZipFile(sys.argv[2]) as a, zipfile.ZipFile(sys.argv[3], "w", zipfile.ZIP_DEFLATED) as b:
        for n in a.namelist():
            if n.startswith("labtool/") and n.endswith(".class"):
                b.writestr(n, a.read(n)); names.append(n)
        mixins = [n[len("labtool/mixins/"):-6] for n in names if n.startswith("labtool/mixins/")]
        # the names that Gradle's remapping noted for the mixins
        maps = [n for n in a.namelist() if n.endswith("refmap.json") and b"labtool" in a.read(n)]
        assert len(maps) == 1, [n for n in a.namelist() if n.endswith(".json")]
        b.writestr("labtool.refmap.json", a.read(maps[0]))
        b.writestr("labtool.mixins.json", json.dumps({"required": True, "refmap": "labtool.refmap.json", "package": "labtool.mixins", "compatibilityLevel": "JAVA_17", "client": mixins, "injectors": {"defaultRequire": 1}}))
        b.writestr("fabric.mod.json", json.dumps({"schemaVersion": 1, "id": "labtool", "version": "1", "name": "Flight lab", "environment": "client", "mixins": ["labtool.mixins.json"]}))
    assert len(mixins) == 2, names
    print(names)
