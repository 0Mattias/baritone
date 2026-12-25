#!/usr/bin/env python3
"""python3 -I make_files.py <server folder>/fourth-batch <game folder> : the data pack and the filter file"""
import json, os, sys
world, game = sys.argv[1:3]
pack = os.path.join(world, 'datapacks', 'hollow')
def put(path, value):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'w') as f: json.dump(value, f)
put(os.path.join(pack, 'pack.mcmeta'), {"pack": {"pack_format": 61, "description": "hollow"}})
put(os.path.join(pack, 'data/test/dimension_type/hollow.json'), {
    "ultrawarm": False, "natural": False, "coordinate_scale": 1.0, "has_skylight": True, "has_ceiling": False,
    "ambient_light": 0.0, "monster_spawn_light_level": 0, "monster_spawn_block_light_limit": 0, "piglin_safe": False,
    "bed_works": True, "respawn_anchor_works": False, "has_raids": False, "min_y": -64, "height": 384,
    "logical_height": 384, "infiniburn": "#minecraft:infiniburn_overworld", "effects": "minecraft:overworld"})
put(os.path.join(pack, 'data/test/dimension/hollow.json'), {
    "type": "test:hollow", "generator": {"type": "minecraft:flat", "settings": {
        "biome": "minecraft:plains", "lakes": False, "features": False, "structure_overrides": [],
        "layers": [{"block": "minecraft:stone", "height": 124}]}}})
put(os.path.join(pack, 'data/test/dimension/second.json'), {
    "type": "minecraft:the_nether", "generator": {"type": "minecraft:noise", "settings": "minecraft:nether",
        "biome_source": {"type": "minecraft:multi_noise", "preset": "minecraft:nether"}}})
put(os.path.join(game, 'filter.json'), [{"x": 0, "z": 0}])
