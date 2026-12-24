#!/usr/bin/env python3
"""Makes the four little plans that the brain builds with. They go into the game's `schematics` folder.

    python3 make.py
"""
import gzip, pathlib

HERE = pathlib.Path(__file__).resolve().parent


def schem(w, h, l, blocks):
    """The second version of Sponge's format. What isn't in `blocks` is air"""
    head = lambda kind, name: bytes([kind]) + len(name).to_bytes(2, "big") + name.encode()
    names = ["air", *sorted(set(blocks.values()))]
    data = bytes(names.index(blocks.get((x, y, z), "air")) for y in range(h) for z in range(l) for x in range(w))
    out = head(10, "Schematic") + head(3, "Version") + (2).to_bytes(4, "big") + head(3, "DataVersion") + (4189).to_bytes(4, "big")
    out += b"".join(head(2, k) + v.to_bytes(2, "big") for k, v in (("Width", w), ("Height", h), ("Length", l)))
    out += head(10, "Palette") + b"".join(head(3, "minecraft:" + n) + i.to_bytes(4, "big") for i, n in enumerate(names)) + b"\0"
    out += head(7, "BlockData") + len(data).to_bytes(4, "big") + data + b"\0"
    return gzip.compress(out, mtime=0)


# room for one block, dug in a tunnel
(HERE / "air.schem").write_bytes(schem(1, 1, 1, {}))
# two high and a roof, where endermen can't stand
for file, block in (("roof", "cobblestone"), ("roof-nether", "netherrack")):
    (HERE / f"{file}.schem").write_bytes(schem(3, 3, 3, {(x, 2, z): block for x in range(3) for z in range(3)}))
# the frame of a Nether portal without its corners
(HERE / "portal.schem").write_bytes(schem(4, 5, 1, {(x, y, 0): "obsidian" for x in range(4) for y in range(5) if (x in (0, 3)) != (y in (0, 4))}))
