#!/usr/bin/env python3
"""Puts the benchmark into a checkout of Baritone: overlay.py CHECKOUT"""
import re, shutil, sys, pathlib
here = pathlib.Path(__file__).parent / "overlay"
root = pathlib.Path(sys.argv[1])
b = root / "src/main/java/baritone/bench"; b.mkdir(parents=True, exist_ok=True)
shutil.copy(here / "Bench.java", b)
shutil.copy(here / "MixinBenchNoRender.java", root / "src/launch/java/baritone/launch/mixins")
f = root / "src/launch/resources/mixins.baritone.json"; t = f.read_text()
f.write_text(t.replace('"MixinBlockStateBase",', '"MixinBenchNoRender",\n    "MixinBlockStateBase",'))
f = root / "src/main/java/baritone/Baritone.java"; t = f.read_text()
new = t.replace("this.commandManager = new CommandManager(this);", "this.commandManager = new CommandManager(this);\n        baritone.bench.Bench.start(this);")
assert new != t; f.write_text(new)
f = root / "src/main/java/baritone/event/GameEventHandler.java"; t = f.read_text()
def wrap(m):
    name, args = m.group(2), m.group(3)
    names = ", ".join(a.split()[-1] for a in args.split(",") if a.strip())
    pre = "baritone.bench.Bench.preTick(event);\n        " if name == "onTick" else ""
    if name == "onRenderPass":
        return (f"public final void onRenderPass({args}) {{\n        long frameStart = baritone.bench.Bench.beginFrame();\n        try {{\n            onRenderPass0({names});\n        }} finally {{\n"
                f"            baritone.bench.Bench.endFrame(frameStart);\n        }}\n    }}\n\n    private void onRenderPass0({args}) {{")
    post = "\n        baritone.bench.Bench.postTick();" if name == "onPostTick" else ""
    return (f"public {m.group(1) or ''}void {name}({args}) {{\n        {pre}long benchStart = baritone.bench.Bench.begin();\n        try {{\n            {name}0({names});\n        }} finally {{\n"
            f"            baritone.bench.Bench.end(benchStart);\n        }}{post}\n    }}\n\n    private void {name}0({args}) {{")
t, n = re.subn(r"public (final )?void (on\w+)\(([^)]*)\) \{", wrap, t)
assert n > 10, n
# inside this class "baritone" is a field
t = t.replace("baritone.bench.Bench", "Bench").replace("import baritone.Baritone;", "import baritone.Baritone;\nimport baritone.bench.Bench;", 1)
f.write_text(t)
f = root / "scripts/proguard.pro"
f.write_text("-keep class baritone.bench.** { *; }\n-dontwarn java.lang.management.**\n-dontwarn com.sun.management.**\n-dontwarn jdk.jfr.**\n" + f.read_text())

f = root / "src/main/java/baritone/utils/IRenderer.java"; t = f.read_text()
new = t.replace("BufferUploader.drawWithShader(meshData);", "int benchCount = meshData.drawState().vertexCount();\n            long benchStart = System.nanoTime();\n            BufferUploader.drawWithShader(meshData);\n            baritone.bench.Bench.card(System.nanoTime() - benchStart, benchCount);")
assert new != t; f.write_text(new)

f = root / "src/main/java/baritone/utils/PathRenderer.java"; t = f.read_text()
if "inView.canSee(" in t:
    new = t.replace("x + 1, bottom + 2, z + 1)) {\n", "x + 1, bottom + 2, z + 1)) {\n                        baritone.bench.Bench.leftOut(stack, x, bottom, z);\n")
    assert new != t; f.write_text(new)
