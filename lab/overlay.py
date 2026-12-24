#!/usr/bin/env python3
"""Lets a checkout of Baritone run without drawing anything: overlay.py CHECKOUT"""
import pathlib, shutil, sys
here = pathlib.Path(__file__).parent / "overlay"; root = pathlib.Path(sys.argv[1])
names = [p.stem for p in sorted(here.glob("Mixin*.java"))]
for n in names: shutil.copy(here / f"{n}.java", root / "src/launch/java/baritone/launch/mixins")
lab = root / "src/launch/java/baritone/launch/lab"; lab.mkdir(exist_ok=True); shutil.copy(here / "LabFilm.java", lab)
f = root / "src/launch/resources/mixins.baritone.json"; t = f.read_text(); new = t.replace('"MixinBlockStateBase",', "".join(f'"{n}",\n    ' for n in names) + '"MixinBlockStateBase",')
assert new != t; f.write_text(new)
