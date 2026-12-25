#!/usr/bin/env python3
"""The lab's own little mod. mod.py put CHECKOUT copies its source into a checkout of Baritone and fits it to that one's Minecraft, mod.py take JAR OUT
makes the mod out of the unoptimized jar that Gradle built there (run in the checkout). Baritone's own jar under test is built without it."""
import json, pathlib, re, shutil, sys, zipfile
here = pathlib.Path(__file__).parent / "mod"
# mod/*.java is for 1.21.4. From which version on what reads otherwise, file by file. Each has to be there, or the build stops
NEWER = [
    ((1, 21, 5), "Lab.java", [
        ("p.getInventory().selected = Integer.parseInt(a[0]);", "p.getInventory().setSelectedSlot(Integer.parseInt(a[0]));"),
        ("rec.println(row(mc, p, gap));", "rec.println(row(mc, p, gap));\n            Fit.tick(rec, ticks, mc, p);"),
        ("return !render && mc.level", "Fit.asked = true;\n        return !render && mc.level"),
        ("s.is(Items.FIREWORK_ROCKET)", "s.getItem() == Items.FIREWORK_ROCKET"), ("chest.is(Items.ELYTRA)", "chest.getItem() == Items.ELYTRA"),
        ('mc.setScreen(new ChatScreen(""));', "mc.setScreen(Fit.chat());"),
        ("Screenshot.grab(mc.gameDirectory, rest, mc.getMainRenderTarget(), m -> {});", "Fit.shot(mc, rest);"),
        # the game itself notices that the connection is gone, a tick later. Then the title screen
        ("                    mc.disconnect();\n                    mc.setScreen(new TitleScreen());\n", "                    Fit.leaving = true;\n"),
        ("        ticks++;\n", "        ticks++;\n        if (Fit.leaving && mc.level == null) {\n            Fit.leaving = false;\n            mc.setScreen(new TitleScreen());\n        }\n")]),
    ((1, 21, 5), "MixinLabRender.java", [("cancellable = true)", "cancellable = true, require = 0)")]),
    ((1, 21, 6), "Lab.java", [("mc.level.disconnect();", 'mc.level.disconnect(net.minecraft.network.chat.Component.literal("The lab leaves"));')]),
    ((1, 21, 9), "Lab.java", [("ReceivingLevelScreen", "LevelLoadingScreen"),
        ("mc.screen.charTyped(rest.isEmpty() ? ' ' : rest.charAt(0), 0);", "mc.screen.charTyped(Fit.event(net.minecraft.client.input.CharacterEvent.class, rest.isEmpty() ? ' ' : rest.charAt(0)));"),
        ("mc.screen.keyPressed(Integer.parseInt(rest), 0, 0);", "mc.screen.keyPressed(Fit.event(net.minecraft.client.input.KeyEvent.class, Integer.parseInt(rest)));")]),
    ((1, 21, 11), "Lab.java", [("dimension().location()", "dimension().identifier()")]),
    # what is drawn is put together before it is drawn there. One of the two names may be missing
    ((26, 1), "MixinLabRender.java", [('method = "render"', 'method = {"render", "extract"}')]),
    ((26, 2), "Lab.java", [("mc.screen", "mc.gui.screen()"), ("mc.setScreen(", "mc.gui.setScreen(")]),
]
version = tuple(map(int, re.search(r"(?m)^minecraft_version\s*=\s*([\d.]+)", (pathlib.Path(sys.argv[2]) if sys.argv[1] == "put" else pathlib.Path(".")).joinpath("gradle.properties").read_text())[1].split(".")))
if sys.argv[1] == "put":
    to = pathlib.Path(sys.argv[2]) / "src/launch/java/labtool"
    (to / "mixins").mkdir(parents=True)
    for f in ("Lab.java", "Clock.java"): shutil.copy(here / f, to)
    for f in here.glob("Mixin*.java"): shutil.copy(f, to / "mixins")
    if version > (1, 21, 4): shutil.copy(here / "newer/Fit.java", to)
    for since, name, pairs in NEWER:
        if version < since: continue
        f = to / name if name == "Lab.java" else to / "mixins" / name; text = f.read_text()
        for old, new in pairs: assert old in text, f"{name}: no {old}"; text = text.replace(old, new)
        f.write_text(text)
else:
    names = []
    with zipfile.ZipFile(sys.argv[2]) as a, zipfile.ZipFile(sys.argv[3], "w", zipfile.ZIP_DEFLATED) as b:
        for n in a.namelist():
            if n.startswith("labtool/") and n.endswith(".class"):
                b.writestr(n, a.read(n)); names.append(n)
        mixins = [n[len("labtool/mixins/"):-6] for n in names if n.startswith("labtool/mixins/")]
        # the names that Gradle's remapping noted for the mixins
        maps = [n for n in a.namelist() if n.endswith("refmap.json") and b"labtool" in a.read(n)]
        # none from 26.1 on, where nothing is renamed, and none where Gradle wrote the names into the mixins themselves
        assert len(maps) == 1 or not maps and version > (1, 21, 4), [n for n in a.namelist() if n.endswith(".json")]
        if maps: b.writestr("labtool.refmap.json", a.read(maps[0]))
        else: print("no refmap in here. That's right for 26.1 and up")
        b.writestr("labtool.mixins.json", json.dumps({"required": True, **({"refmap": "labtool.refmap.json"} if maps else {}), "package": "labtool.mixins", "compatibilityLevel": "JAVA_17", "client": mixins, "injectors": {"defaultRequire": 1}}))
        b.writestr("fabric.mod.json", json.dumps({"schemaVersion": 1, "id": "labtool", "version": "1", "name": "Flight lab", "environment": "client", "mixins": ["labtool.mixins.json"]}))
    assert len(mixins) == 3, names
    print(names)
