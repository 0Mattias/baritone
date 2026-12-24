#!/usr/bin/env python3
"""python3 -I make_files.py <minecraft>/schematics : the four files for the checks in the game"""
import gzip, os, struct, sys
def s(x): b = x.encode(); return struct.pack('>H', len(b)) + b
def tag(v):
    if isinstance(v, dict): return 10, b''.join(bytes([tag(w)[0]]) + s(k) + tag(w)[1] for k, w in v.items()) + b'\0'
    if isinstance(v, str): return 8, s(v)
    if isinstance(v, bytes): return 7, struct.pack('>i', len(v)) + v
    if isinstance(v, tuple): return 2, struct.pack('>h', v[0])
    return 3, struct.pack('>i', v)
def write(name, root, v): open(os.path.join(sys.argv[1], name), 'wb').write(gzip.compress(b'\x0a' + s(root) + tag(v)[1]))
# x 0..5: red wool, spruce planks, diorite, top half cobblestone slab, a skull (left alone), stone
old = [(35, 14), (5, 1), (1, 3), (44, 11), (144, 1), (1, 0)]
write('old.schematic', 'Schematic', {'Width': (6,), 'Height': (1,), 'Length': (1,), 'Materials': 'Alpha', 'Blocks': bytes(i & 255 for i, _ in old), 'Data': bytes(d for _, d in old)})
# the same first three, as version 3
write('v3.schem', '', {'Schematic': {'Version': 3, 'DataVersion': 4189, 'Width': (3,), 'Height': (1,), 'Length': (1,), 'Blocks': {'Palette': {'minecraft:red_wool': 0, 'minecraft:spruce_planks': 1, 'minecraft:diorite': 2}, 'Data': bytes([0, 1, 2])}}})
write('v9.schem', '', {'Schematic': {'Version': 9}})

write('cobble6.schem', 'Schematic', {'Version': 2, 'DataVersion': 4189, 'Width': (6,), 'Height': (1,), 'Length': (2,), 'PaletteMax': 1, 'Palette': {'minecraft:cobblestone': 0}, 'BlockData': bytes(12)})
