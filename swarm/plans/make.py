#!/usr/bin/env python3
"""Makes the plans of FIFTH-TEST.md and of mac-test/JOINED-TEST.md, and a datapack that counts how many of their blocks are right in the game.

    python3 make.py        writes house.schem, cottage.schem, floor.schem and datapack/ beside itself
"""
import gzip, json, pathlib, shutil

HERE = pathlib.Path(__file__).resolve().parent


def house():
    """9 by 4 by 9: a floor, walls and a roof, 226 blocks. No door, nothing that has to be turned."""
    return {(x, y, z): "cobblestone" if y == 0 else "oak_planks" if y < 3 else "oak_slab[type=bottom]"
            for x in range(9) for y in range(4) for z in range(9) if y in (0, 3) or x in (0, 8) or z in (0, 8)}


def cottage():
    """7 by 6 by 5, with what has to be placed from the right side: stairs, a door, torches on the walls, upright logs."""
    b = {(x, 0, z): "cobblestone" for x in range(7) for z in range(5)}
    for x in range(7):
        for z in range(5):
            if x in (0, 6) or z in (0, 4):
                for y in (1, 2):
                    b[x, y, z] = "oak_log[axis=y]" if x in (0, 6) and z in (0, 4) else "oak_planks"
    for z in (1, 2, 3): b[0, 3, z] = b[6, 3, z] = "oak_planks"
    b[0, 4, 2] = b[6, 4, 2] = "oak_planks"
    b[0, 2, 2] = b[6, 2, 2] = "glass"
    b[3, 1, 0] = "oak_door[facing=south,half=lower,hinge=left]"
    b[3, 2, 0] = "oak_door[facing=south,half=upper,hinge=left]"
    for x in range(7):
        b[x, 3, 0] = b[x, 4, 1] = "oak_stairs[facing=south,half=bottom,shape=straight]"
        b[x, 3, 4] = b[x, 4, 3] = "oak_stairs[facing=north,half=bottom,shape=straight]"
        b[x, 5, 2] = "oak_slab[type=bottom]"
    b[1, 2, 1] = b[5, 2, 1] = "wall_torch[facing=south]"
    b[3, 2, 3] = "wall_torch[facing=north]"
    return b


def floor():
    """4 by 2 by 4: double slabs, which take two each, and a rim of carpet, which nobody can stand on to place the rest."""
    b = {(x, 0, z): "oak_slab[type=double]" for x in range(4) for z in range(4)}
    b.update({(x, 1, z): "white_carpet" for x in range(4) for z in range(4) if x in (0, 3) or z in (0, 3)})
    return b


def schem(blocks):
    """The second version of Sponge's format."""
    w, h, l = (max(p[i] for p in blocks) + 1 for i in range(3))
    head = lambda kind, name: bytes([kind]) + len(name).to_bytes(2, "big") + name.encode()
    names = ["air", *sorted(set(blocks.values()))]
    data = bytes(names.index(blocks.get((x, y, z), "air")) for y in range(h) for z in range(l) for x in range(w))
    out = head(10, "Schematic") + head(3, "Version") + (2).to_bytes(4, "big") + head(3, "DataVersion") + (4189).to_bytes(4, "big")
    out += b"".join(head(2, k) + v.to_bytes(2, "big") for k, v in (("Width", w), ("Height", h), ("Length", l)))
    out += head(10, "Palette") + b"".join(head(3, "minecraft:" + n) + i.to_bytes(4, "big") for i, n in enumerate(names)) + b"\0"
    out += head(7, "BlockData") + len(data).to_bytes(4, "big") + data + b"\0"
    return gzip.compress(out, mtime=0)


def count(name, blocks):
    """Run at the plan's lowest corner. Air inside of its box and one block around it counts too."""
    w, h, l = (max(p[i] for p in blocks) + 1 for i in range(3))
    add = "run scoreboard players add {} swarm 1"
    lines = ["scoreboard objectives add swarm dummy", "scoreboard players set right swarm 0", "scoreboard players set left_over swarm 0"]
    for y in range(h):
        for z in range(-1, l + 1):
            for x in range(-1, w + 1):
                if (x, y, z) in blocks:
                    lines.append(f"execute if block ~{x} ~{y} ~{z} minecraft:{blocks[x, y, z]} " + add.format("right"))
                else:
                    lines.append(f"execute unless block ~{x} ~{y} ~{z} minecraft:air " + add.format("left_over"))
    lines.append(f'tellraw @a ["{name}: ",{{"score":{{"name":"right","objective":"swarm"}}}}," of {len(blocks)} right, ",{{"score":{{"name":"left_over","objective":"swarm"}}}}," blocks too many"]')
    return "\n".join(lines) + "\n"


def main():
    pack = HERE / "datapack"
    shutil.rmtree(pack, ignore_errors=True)
    functions = pack / "data/swarm/function"
    functions.mkdir(parents=True)
    (pack / "pack.mcmeta").write_text(json.dumps({"pack": {"pack_format": 61, "description": "Counts what the bots have built"}}) + "\n")
    for name, blocks in (("house", house()), ("cottage", cottage()), ("floor", floor())):
        (HERE / f"{name}.schem").write_bytes(schem(blocks))
        (functions / f"{name}.mcfunction").write_text(count(name, blocks))
        items = {}
        for b in blocks.values():
            item = b.split("[")[0].replace("wall_torch", "torch")
            items[item] = items.get(item, 0) + (2 if "type=double" in b else 1)
        print(name, len(blocks), items)


if __name__ == "__main__": main()
