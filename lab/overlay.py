#!/usr/bin/env python3
"""Lets a checkout of Baritone run without drawing anything: overlay.py CHECKOUT"""
import pathlib, shutil, sys
here = pathlib.Path(__file__).parent / "overlay"; root = pathlib.Path(sys.argv[1])
shutil.copy(here / "MixinLabNoRender.java", root / "src/launch/java/baritone/launch/mixins")
f = root / "src/launch/resources/mixins.baritone.json"; t = f.read_text(); new = t.replace('"MixinBlockStateBase",', '"MixinLabNoRender",\n    "MixinBlockStateBase",')
assert new != t; f.write_text(new)
