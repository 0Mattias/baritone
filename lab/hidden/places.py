"""Places that players leave behind, for a private Minecraft 1.21.4 test world.

PLACES: name -> (difficulty, description, function).  function(r, x, y, z): r is a random.Random, x y z the first air
block over the ground in the middle of the place. It returns server console commands with absolute coordinates.
"""
import math

WOODS = ['oak', 'oak', 'oak', 'spruce', 'spruce', 'birch', 'birch', 'jungle', 'acacia', 'dark_oak', 'mangrove', 'cherry']
COLORS = ['white', 'orange', 'magenta', 'light_blue', 'yellow', 'lime', 'pink', 'gray', 'light_gray', 'cyan', 'purple', 'blue', 'brown', 'green', 'red', 'black']
SOFT = 'replace #minecraft:replaceable'   # air, water, plants, snow: what a player simply builds over
DIRS = ['north', 'east', 'south', 'west']

POOR = [('cobblestone', 64), ('oak_log', 30), ('coal', 40), ('bread', 20), ('wheat_seeds', 50), ('iron_ingot', 20), ('torch', 64), ('dirt', 64), ('stone_pickaxe', 1), ('wooden_sword', 1),
        ('rotten_flesh', 30), ('raw_iron', 30), ('stick', 40), ('leather', 9), ('cooked_beef', 20), ('apple', 5), ('flint', 8), ('bone', 20), ('string', 16), ('oak_sapling', 12), ('gravel', 40), ('andesite', 64)]
RICH = [('diamond', 40), ('obsidian', 64), ('golden_apple', 20), ('end_crystal', 64), ('totem_of_undying', 1), ('ender_pearl', 16), ('netherite_ingot', 6), ('experience_bottle', 64), ('gunpowder', 64),
        ('firework_rocket', 64), ('elytra', 1), ('diamond_pickaxe[enchantments={"minecraft:efficiency":5,"minecraft:unbreaking":3}]', 1), ('netherite_chestplate', 1), ('iron_block', 64), ('tnt', 64),
        ('ender_chest', 10), ('white_shulker_box', 1), ('red_shulker_box[container=[{slot:0,item:{id:"minecraft:obsidian",count:64}},{slot:1,item:{id:"minecraft:end_crystal",count:64}}]]', 1), ('gold_block', 20), ('bookshelf', 40)]


def turn(block, k):
    """The same block after k quarter turns clockwise, seen from above"""
    if k == 0 or '[' not in block.split('{')[0]: return block
    head, rest = block.split('[', 1); inside, tail = rest.split(']', 1); out = []
    t = lambda d: DIRS[(DIRS.index(d) + k) % 4]
    for p in inside.split(','):
        a, v = p.split('=')
        if a in DIRS: a = t(a)
        elif a == 'facing' and v in DIRS: v = t(v)
        elif a == 'axis' and k % 2 and v in 'xz': v = 'z' if v == 'x' else 'x'
        elif a == 'rotation': v = str((int(v) + 4 * k) % 16)
        elif a == 'shape' and v in ('north_south', 'east_west'):
            if k % 2: v = 'east_west' if v == 'north_south' else 'north_south'
        elif a == 'shape' and v.startswith('ascending_'): v = 'ascending_' + t(v[10:])
        elif a == 'shape' and v.split('_')[0] in ('north', 'south'):
            v = '_'.join(sorted((t(d) for d in v.split('_')), key=lambda d: d in ('east', 'west')))
        out.append(a + '=' + v)
    return head + '[' + ','.join(out) + ']' + tail


class B:
    """Builds in coordinates of its own: 0 0 0 is the first air block, the whole place is turned by k quarter turns"""

    def __init__(self, r, x, y, z, k=None):
        self.r, self.o, self.c = r, (x, y, z), []
        self.k = r.randrange(4) if k is None else k
        self.low = -58 - y                       # the lowest height that is surely over the bedrock

    def at(self, x, y, z):
        for _ in range(self.k): x, z = -z, x
        return self.o[0] + x, self.o[1] + y, self.o[2] + z

    def s(self, x, y, z, block, mode=''):
        if mode: self.f(x, y, z, x, y, z, block, mode); return
        self.c.append(('setblock %d %d %d ' % self.at(x, y, z) + turn(block, self.k)).strip())

    def f(self, x1, y1, z1, x2, y2, z2, block, mode=''):
        x1, x2 = sorted((x1, x2)); y1, y2 = sorted((y1, y2)); z1, z2 = sorted((z1, z2))
        y1, y2 = max(y1, self.low - 4), max(y2, self.low - 4)
        flat = (x2 - x1 + 1) * (z2 - z1 + 1)
        if flat > 32000:
            m = (x1 + x2) // 2; self.f(x1, y1, z1, m, y2, z2, block, mode); self.f(m + 1, y1, z1, x2, y2, z2, block, mode); return
        step = max(1, 32000 // flat)
        assert mode != 'hollow' or step > y2 - y1
        for y in range(y1, y2 + 1, step):
            a, b = self.at(x1, y, z1), self.at(x2, min(y2, y + step - 1), z2)
            lo, hi = [min(p) for p in zip(a, b)], [max(p) for p in zip(a, b)]
            self.c.append(('fill %d %d %d %d %d %d ' % (*lo, *hi) + turn(block, self.k) + ' ' + mode).strip())

    def clear(self, x1, z1, x2, z2, h, trees=30):
        """What stands in the way goes, and the trees that reach in are chopped"""
        self.f(x1, 0, z1, x2, h, z2, 'air')
        if trees:
            for t in ('logs', 'leaves'): self.f(x1 - 1, 0, z1 - 1, x2 + 1, trees, z2 + 1, 'air', 'replace #minecraft:' + t)

    def base(self, x1, z1, x2, z2, block='dirt', deep=6):
        """Fills what is missing below"""
        self.f(x1, -1 - deep, z1, x2, -1, z2, block, SOFT)

    def lawn(self, x1, z1, x2, z2, h=8, deep=6):
        self.clear(x1, z1, x2, z2, h); self.base(x1, z1, x2, z2, 'dirt', deep)
        self.f(x1, -1, z1, x2, -1, z2, 'grass_block', 'replace dirt')

    def summon(self, x, y, z, kind, nbt=''):
        a = self.at(x, y, z)
        self.c.append('summon %s %.1f %d %.1f {%sRotation:[%d.0f,0.0f]%s}' % (kind, a[0] + .5, a[1], a[2] + .5, 'PersistenceRequired:1b,' if 'boat' not in kind and 'minecart' not in kind and 'stand' not in kind else '', self.r.randrange(0, 360, 15), ',' + nbt if nbt else ''))

    def put(self, x, y, z, items, n):
        """n of the items into the container that stands there"""
        a = self.at(x, y, z)
        for slot in self.r.sample(range(27), n):
            it, top = self.r.choice(items)
            self.c.append('item replace block %d %d %d container.%d with %s %d' % (*a, slot, it, self.r.randint(max(1, top // 4), top)))

    def chest(self, x, y, z, facing='south', items=POOR, n=None, block='chest'):
        self.s(x, y, z, block + (f'[facing={facing}]' if block in ('chest', 'barrel', 'trapped_chest') or 'shulker' in block else ''))
        self.put(x, y, z, items, self.r.randint(2, 7) if n is None else n)

    def chest2(self, x, y, z, items=POOR, n=None):
        """Two beside each other along x, open to the south"""
        self.s(x, y, z, 'chest[facing=south,type=right]'); self.s(x + 1, y, z, 'chest[facing=south,type=left]')
        for i in (0, 1): self.put(x + i, y, z, items, self.r.randint(2, 6) if n is None else n)

    def door(self, x, y, z, kind, facing='south', open=False):
        for half, i in (('lower', 0), ('upper', 1)): self.s(x, y + i, z, f'{kind}_door[facing={facing},half={half},open={str(open).lower()}]')

    def bed(self, x, y, z, color, facing='north'):
        dx, dz = {'north': (0, -1), 'south': (0, 1), 'east': (1, 0), 'west': (-1, 0)}[facing]
        self.s(x, y, z, f'{color}_bed[facing={facing},part=foot]'); self.s(x + dx, y, z + dz, f'{color}_bed[facing={facing},part=head]')

    def sign(self, x, y, z, kind, *lines, rot=0, wall=None):
        m = ','.join("'\"%s\"'" % (lines[i] if i < len(lines) else '') for i in range(4))
        self.s(x, y, z, (f'{kind}_wall_sign[facing={wall}]' if wall else f'{kind}_sign[rotation={rot}]') + '{front_text:{messages:[' + m + ']}}')

    def disc(self, cx, y, cz, R, block, mode=''):
        for dz in range(-int(R), int(R) + 1):
            w = int(math.sqrt(max(0, R * R - dz * dz)))
            self.f(cx - w, y, cz + dz, cx + w, y, cz + dz, block, mode)

    def ball(self, cx, cy, cz, R, block, mode=''):
        for dy in range(-int(R), int(R) + 1): self.disc(cx, cy + dy, cz, math.sqrt(R * R - dy * dy), block, mode)

    def tree(self, x, z, kind='oak', h=5, y=0, chop=0, stay='false'):
        """A small tree as they grow; chop: so many blocks of the trunk are gone"""
        self.f(x, y + chop, z, x, y + h - 1, z, f'{kind}_log[axis=y]')
        lv = f'{kind}_leaves[persistent={stay}]'
        for dy, R in ((h - 3, 2), (h - 2, 2), (h - 1, 1)):
            self.f(x - R, y + dy, z - R + (R > 1), x + R, y + dy, z + R - (R > 1), lv, 'keep')
            if R > 1:
                for s in (-1, 1): self.f(x - 1 - self.r.randrange(2), y + dy, z + s * R, x + 1 + self.r.randrange(2), y + dy, z + s * R, lv, 'keep')
        self.f(x - 1, y + h, z, x + 1, y + h, z, lv, 'keep'); self.f(x, y + h, z - 1, x, y + h, z + 1, lv, 'keep')

    def mound(self, R, h, cz=0):
        """A knoll of earth over a stone core that melts into a slope that is there already"""
        rad = [R * (1 - i / (h + 1)) ** .7 for i in range(h + 1)]
        self.disc(0, -1, cz, rad[0], 'dirt', SOFT)
        for i in range(h): self.disc(0, i, cz, rad[i], 'grass_block', SOFT)
        for i in range(h): self.disc(0, i - 1, cz, rad[i], 'dirt', 'replace grass_block')
        for i in range(h - 2): self.disc(0, i, cz, max(1, rad[i + 2] - 1.5), 'stone', 'replace dirt')

    def litter(self, x1, z1, x2, z2, n, blocks, y=0):
        for _ in range(n): self.s(self.r.randint(x1, x2), y, self.r.randint(z1, z2), self.r.choice(blocks))


def house(b, w, d, h, wall, post, floor, wood, roof='gable', win='glass_pane', found='cobblestone', roofkind=None, door=True):
    """Four walls and a roof, 2w+1 wide and 2d+1 deep, its door to the north"""
    rk = roofkind or wood
    b.clear(-w - 2, -d - 2, w + 2, d + 2, h + w + 3); b.base(-w, -d, w, d, found, 7)
    b.f(-w, -1, -d, w, -1, d, floor)
    for z in (-d, d): b.f(-w, 0, z, w, h - 1, z, wall)
    for x in (-w, w): b.f(x, 0, -d, x, h - 1, d, wall)
    for x in (-w, w):
        for z in (-d, d): b.f(x, 0, z, x, h - 1, z, post)
    if roof == 'gable':
        for j in range(0, w):
            for z in (-d, d): b.f(-(w - j) + 1, h + j, z, w - j - 1, h + j, z, wall)
        for a in range(w + 1, 0, -1):
            b.f(-a, h + w - a, -d - 1, -a, h + w - a, d + 1, f'{rk}_stairs[facing=east]')
            b.f(a, h + w - a, -d - 1, a, h + w - a, d + 1, f'{rk}_stairs[facing=west]')
        b.f(0, h + w, -d - 1, 0, h + w, d + 1, f'{rk}_slab')
    elif roof == 'flat': b.f(-w, h, -d, w, h, d, rk + ('_planks' if rk in WOODS else ''))
    elif roof == 'slab': b.f(-w - 1, h, -d - 1, w + 1, h, d + 1, f'{rk}_slab')
    if win:
        for z in range(-d + 2, d - 1, 3):
            for x in (-w, w): b.f(x, 1, z, x, 1, min(z + 1, d - 1), win)
        if w > 2:
            for x in (-w + 2, w - 2): b.s(x, 1, -d, win)
        b.s(0, 1, d, win)
    if door: b.f(0, 0, -d, 0, 1, -d, 'air'); b.door(0, 0, -d, wood)
    b.clear(0, -d - 2, 0, -d - 1, 1, 0)


def fit_out(b, w, d, color=None, rich=False):
    """A bed, chests, a furnace and light along the walls inside"""
    r = b.r
    b.bed(-w + 1, 0, d - 2, color or r.choice(COLORS)); b.s(w - 1, 0, d - 1, 'crafting_table'); b.s(w - 1, 0, d - 2, 'furnace[facing=west]')
    b.chest(w - 1, 0, d - 3, 'west', RICH if rich else POOR) if d > 2 else None
    if w > 2: b.chest2(-1, 0, d - 1); 
    b.s(-w + 1, 2, 0, 'wall_torch[facing=east]'); b.s(w - 1, 2, 0, 'wall_torch[facing=west]')


# ---------------------------------------------------------------- easy

def cobble_highway(r, x, y, z):
    b = B(r, x, y, z); n = r.randint(80, 195); w = r.choice([1, 2, 2]); m = r.choice(['cobblestone', 'cobblestone', 'stone_bricks', 'cobbled_deepslate'])
    b.clear(-n, -w - 1, n, w + 1, 4, 0); b.f(-n, -1, -w, n, -1, w, m)
    if r.random() < .6:
        for s in (-1, 1): b.f(-n, 0, s * (w + 1), n, 0, s * (w + 1), m + '_slab' if m != 'stone_bricks' else 'stone_brick_slab'); b.f(-n, -1, s * (w + 1), n, -1, s * (w + 1), m)
    for a in range(-n + 5, n, r.choice([10, 12, 16])):
        b.f(a, -14, -w, a, -2, -w, m, SOFT); b.f(a, -14, w, a, -2, w, m, SOFT)
        s = r.choice([-1, 1]); b.s(a, 0, s * (w + 1), 'cobblestone_wall'); b.f(a, -1, s * (w + 1), a, -1, s * (w + 1), m); b.s(a, 1, s * (w + 1), 'torch')
    for _ in range(r.randint(3, 14)): b.s(r.randint(-n, n), -1, r.randint(-w, w), r.choice(['dirt', 'andesite', 'oak_planks', 'netherrack']))
    return b.c


def obsidian_highway(r, x, y, z):
    b = B(r, x, y, z); n = r.randint(90, 198); w = r.choice([2, 2, 3])
    b.clear(-n, -w - 1, n, w + 1, 4, 0); b.f(-n, -1, -w, n, -1, w, 'obsidian')
    for s in (-1, 1): b.f(-n, 0, s * (w + 1), n, 0, s * (w + 1), 'obsidian')
    for _ in range(r.randint(2, 8)):                       # somebody blew holes into it
        a = r.randint(-n, n - 6); b.f(a, -1, r.randint(-w, 0), a + r.randint(1, 5), -1, r.randint(0, w), 'air')
    for _ in range(r.randint(3, 10)): b.s(r.randint(-n, n), 0, r.randint(-w, w), r.choice(['cobblestone', 'netherrack', 'obsidian', 'ender_chest', 'torch']))
    return b.c


def castle(r, x, y, z):
    b = B(r, x, y, z); W = r.randint(18, 34); D = r.randint(18, 34); H = r.randint(7, 11); m = r.choice(['stone_bricks', 'stone_bricks', 'cobblestone', 'deepslate_bricks']); t = r.choice([3, 4])
    b.lawn(-W - 4, -D - 4, W + 4, D + 4, 26); b.f(-W, -1, -D, W, -1, D, r.choice(['cobblestone', 'gravel', 'stone_bricks']))
    b.f(-W, 0, -D, W, H, D, m); b.f(-W + 3, 0, -D + 3, W - 3, H, D - 3, 'air'); b.f(-W + 1, H, -D + 1, W - 1, H, D - 1, 'air')
    b.f(-W, H + 1, -D, W, H + 1, D, 'air')
    for a in range(-W, W + 1, 2):
        for zz in (-D, D): b.s(a, H + 1, zz, m)
    for a in range(-D, D + 1, 2):
        for xx in (-W, W): b.s(xx, H + 1, a, m)
    for sx in (-1, 1):
        for sz in (-1, 1):
            cx, cz, T = sx * W, sz * D, H + r.randint(4, 6)
            b.f(cx - t, -5, cz - t, cx + t, -1, cz + t, m, SOFT); b.f(cx - t, 0, cz - t, cx + t, T, cz + t, m); b.f(cx - t + 1, 0, cz - t + 1, cx + t - 1, T - 1, cz + t - 1, 'air')
            b.f(cx, 0, cz - sz * t, cx, 1, cz - sz * t, 'air'); b.f(cx, H + 1, cz - sz * t, cx, H + 2, cz - sz * t, 'air'); b.f(cx + 1, 0, cz + t - 1, cx + 1, T, cz + t - 1, 'ladder[facing=north]')
            for a in range(-t, t + 1, 2):
                for q in (-t, t): b.s(cx + a, T + 1, cz + q, m); b.s(cx + q, T + 1, cz + a, m)
            b.s(cx, 5, cz + sz * t, 'glass_pane')
    b.f(-2, 0, -D, 2, 4, -D + 2, 'air'); b.f(-2, 3, -D, 2, 4, -D, 'iron_bars'); b.f(-2, -1, -D - 4, 2, -1, -D, 'spruce_planks')
    k = r.randint(6, 9); K = H + r.randint(3, 7)
    b.f(-k, 0, 2 - k, k, K, 2 + k, m, 'hollow'); b.f(-k + 1, 5, 3 - k, k - 1, 5, 1 + k, 'spruce_planks'); b.f(0, 0, 2 - k, 0, 1, 2 - k, 'air'); b.door(0, 0, 2 - k, 'spruce')
    for a in range(-k + 2, k - 1, 3):
        for q in (2 - k, 2 + k): b.f(a, 2, q, a, 3, q, 'glass_pane') if a else None; b.f(a, 7, q, a, 8, q, 'glass_pane')
    for a in range(-k, k + 1, 2):
        for q in (2 - k, 2 + k): b.s(a, K + 1, q, m)
        for q in (-k, k): b.s(q, K + 1, a + 2, m)
    for a in range(-W + 3, W - 2, 6): b.s(a, 3, -D + 3, 'wall_torch[facing=south]'); b.s(a, 3, D - 3, 'wall_torch[facing=north]')
    c = r.choice(COLORS)
    for a in (-4, 4): b.s(a, 5, -D - 1, f'{c}_wall_banner[facing=north]')
    for a in (-3, 1): b.chest2(a, 0, k, RICH)
    b.bed(-k + 2, 6, k - 1, c); b.f(-k + 1, 0, 2, -k + 1, 2, k, 'bookshelf'); b.s(-k + 3, 0, 4, 'enchanting_table'); b.s(k - 2, 0, 4, 'anvil')
    b.f(k - 1, 0, 3 - k, k - 1, 5, 3 - k, 'air'); b.f(k - 1, 0, 3 - k, k - 1, 5, 3 - k, 'ladder[facing=west]')
    for a in (-1, 0, 1): b.s(a * 2, 6, 0, 'lantern')
    return b.c


def modern_house(r, x, y, z):
    b = B(r, x, y, z); m = r.choice(['white_concrete', 'smooth_quartz', 'quartz_block']); dark = r.choice(['gray_concrete', 'black_concrete', 'spruce_planks', 'dark_oak_planks']); g = r.choice(['glass', 'light_gray_stained_glass', 'light_blue_stained_glass', 'black_stained_glass'])
    w = r.randint(7, 11); d = r.randint(6, 8)
    b.lawn(-w - 5, -d - 10, w + 5, d + 4, 15); b.f(-w - 1, -1, -d - 1, w + 1, -1, d + 1, m); b.f(-w + 1, -1, -d + 1, w - 1, -1, d - 1, dark)
    b.f(-w, 0, -d, w, 4, d, m, 'hollow'); b.f(-w + 2, 0, -d, w - 4, 3, -d, g); b.f(-w + 1, 0, d, 1, 3, d, g); b.f(w, 1, -d + 2, w, 2, d - 2, g)
    b.f(-w + 1, -1, -d + 1, w - 1, 0, d - 1, 'air'); b.f(-w + 1, -1, -d + 1, w - 1, -1, d - 1, dark)
    b.f(w - 2, 0, -d, w - 2, 1, -d, 'air'); b.s(w - 2, 0, -d, 'iron_door[facing=south,half=lower]'); b.s(w - 2, 1, -d, 'iron_door[facing=south,half=upper]'); b.s(w - 1, 1, -d - 1, 'stone_button[face=wall,facing=north]')
    b.f(-2, 5, -d + 1, w + 2, 9, d, m, 'hollow'); b.f(0, 6, -d + 1, w, 8, -d + 1, g); b.f(-2, 6, -d + 4, -2, 8, d - 2, g); b.f(-2, 6, -d + 2, -2, 7, -d + 2, 'air')
    b.f(-w, 5, -d, -3, 5, -d, 'glass_pane'); b.f(-w, 5, -d, -w, 5, d, 'glass_pane'); b.f(-w, 5, d, -3, 5, d, 'glass_pane')
    b.f(w - 1, 0, d - 1, w - 1, 5, d - 1, 'ladder[facing=west]')
    b.f(-5, -3, -d - 8, 5, -1, -d - 4, m); b.f(-4, -2, -d - 7, 4, -1, -d - 5, 'water'); b.s(-5, -2, -d - 6, 'sea_lantern'); b.s(5, -2, -d - 6, 'sea_lantern')
    for a in range(-w + 3, w, 4): b.s(a, 4, 0, 'sea_lantern'); 
    for a in range(1, w, 4): b.s(a, 9, 0, 'sea_lantern')
    b.f(-w + 1, 0, 0, -w + 1, 0, 3, f'{r.choice(COLORS)}_wool'); b.s(-w + 4, 0, 1, 'dark_oak_slab[type=top]'); b.chest2(2, 0, d - 1, RICH); b.s(5, 0, d - 1, 'crafting_table'); b.bed(3, 6, d - 2, r.choice(COLORS)); b.chest(6, 6, d - 1, 'north')
    for a in (-w - 3, w + 3): b.f(a, 0, -d - 7, a, 1, d, r.choice(['oak_leaves[persistent=true]', 'azalea_leaves[persistent=true]']))
    b.f(w - 2, -1, -d - 9, w - 2, -1, -d - 2, 'smooth_stone')
    return b.c


ART = [
    ('GGGGGGGG/GGGGGGGG/GKKGGKKG/GKKGGKKG/GGGKKGGG/GGKKKKGG/GGKKKKGG/GGKGGKGG', {'G': 'lime', 'K': 'black'}),
    ('..KKK.KKK../.KRRRKRRRK./KRWRRRRRRRK/KRWRRRRRRRK/KRRRRRRRRRK/.KRRRRRRRK./..KRRRRRK../...KRRRK.../....KRK..../.....K.....', {'K': 'black', 'R': 'red', 'W': 'white'}),
    ('....KKKKK..../..KKRRWWRRKK../.KRRRWWWWRRRK./.KWWRRWWRRWWK./KWWWRRRRRRWWWK/KRWWRRRRRRWWRK/KRRRRKKKKRRRRK/.KKKWKWWKWKKK../..KWWKWWKWWK../..KWWWWWWWWK../...KKKKKKKK...', {'K': 'black', 'R': 'red', 'W': 'white'}),
    ('.........KKK/........KCCK/.......KCBCK/......KCBCK./.....KCBCK../KK..KCBCK.../KBKKCBCK..../.KBKBCK...../.KBBKK....../..KBBK....../.KNKKBK...../KNNK.KKK..../KNK........./KK..........', {'K': 'black', 'C': 'light_blue', 'B': 'cyan', 'N': 'brown'}),
    ('...YYYYYY.../..YYYYYYYY../.YYYYYYYYYY./YYYKYYYYKYYY/YYYKYYYYKYYY/YYYYYYYYYYYY/YYKYYYYYYKYY/YYYKYYYYKYYY/.YYYKKKKYYY./..YYYYYYYY../...YYYYYY...', {'Y': 'yellow', 'K': 'black'}),
]


def pixel_art(r, x, y, z):
    b = B(r, x, y, z); rows, pal = r.choice(ART); rows = rows.split('/'); q = r.choice([1, 2, 2, 3]); m = r.choice(['wool', 'wool', 'concrete', 'terracotta']); W = max(map(len, rows))
    b.clear(-W * q // 2 - 1, -2, W * q // 2 + 1, 2, len(rows) * q + 2)
    for i, row in enumerate(rows):
        top = (len(rows) - i) * q - 1; a = 0
        while a < len(row):
            e = a
            while e < len(row) and row[e] == row[a]: e += 1
            if row[a] != '.': b.f(a * q - W * q // 2, top - q + 1, 0, e * q - 1 - W * q // 2, top, 0, f'{pal[row[a]]}_{m}')
            a = e
    b.f(-W * q // 2, -8, 0, W * q // 2 - 1, -1, 0, 'dirt', SOFT)
    if r.random() < .5: b.f(1, 0, 1, 1, len(rows) * q - 1, 1, 'dirt')      # what the builder stood on
    return b.c


def flat_map_art(r, x, y, z):
    b = B(r, x, y, z); n = r.choice([40, 48, 64, 64]); up = r.choice([0, 0, 3, 12]); m = r.choice(['wool', 'concrete', 'carpet']); kind = r.choice(['sunset', 'rings', 'planet']); h = n // 2; cols = r.sample(COLORS, 5); f1, f2 = r.uniform(.1, .3), r.uniform(.05, .15)
    b.clear(-h - 1, -h - 1, h, h, up + 3)
    if up == 0: b.base(-h, -h, h - 1, h - 1, 'dirt', 8)
    else:
        for i in (-h, 0, h - 1):
            for j in (-h, 0, h - 1): b.f(i, -10, j, i, up - 2, j, 'cobblestone', SOFT)
    if m == 'carpet' or up: b.f(-h, up - 1, -h, h - 1, up - 1, h - 1, 'cobblestone')
    lay = up if m == 'carpet' or up else -1

    def color(i, j):
        if kind == 'sunset':
            ridge = n * .62 + 5 * math.sin(i * f1) + 4 * math.sin(i * f2 + 2)
            if j > n * .82: return 'blue' if (i // 3 + j) % 5 else 'light_blue'
            if j > ridge: return 'black' if j > ridge + 5 else 'gray'
            if math.hypot(i - n * .4, j - n * .45) < n * .13: return 'yellow'
            return ['purple', 'magenta', 'pink', 'orange', 'orange', 'yellow'][min(5, int(j / n * 8))]
        if kind == 'rings': return cols[int(math.hypot(i - n / 2, j - n / 2) + 2 * math.atan2(j - n / 2, i - n / 2)) // 4 % 5]
        q = math.hypot(i - n / 2, j - n / 2)
        if q < n * .3: return cols[int(j * .35 + math.sin(i * f1)) % 3]
        if abs((j - n / 2) + .35 * (i - n / 2)) < 2.2 and q < n * .46: return 'light_gray'
        return 'white' if (i * 31 + j * 17 + i * j) % 61 == 0 else 'black'
    for j in range(n):
        a = 0
        while a < n:
            e = a; c = color(a, j)
            while e < n and color(e, j) == c: e += 1
            b.f(a - h, lay, j - h, e - 1 - h, lay, j - h, f'{c}_{m}'); a = e
    return b.c


def mob_tower(r, x, y, z):
    b = B(r, x, y, z); H = r.randint(20, 27); m = r.choice(['cobblestone', 'cobblestone', 'stone_bricks', 'cobbled_deepslate']); R = 9
    b.lawn(-4, -5, 5, 6, 3, 5); b.clear(-R - 1, -R - 1, R + 2, R + 2, H + 7, 40)
    b.f(-1, 0, -1, 2, H, 2, m); b.f(0, 1, 0, 1, H, 1, 'air')
    b.f(-R, H, -R, R + 1, H + 5, R + 1, m, 'hollow'); b.f(-R + 1, H + 1, -R + 1, R, H + 1, R, m); b.f(0, H + 1, -R + 1, 1, H + 1, R, 'air'); b.f(-R + 1, H + 1, 0, R, H + 1, 1, 'air'); b.f(0, H, 0, 1, H, 1, 'air')
    for a in (0, 1): b.s(-R + 1, H + 1, a, 'water'); b.s(R, H + 1, a, 'water'); b.s(a, H + 1, -R + 1, 'water'); b.s(a, H + 1, R, 'water')
    b.f(0, 1, -1, 1, 1, -1, 'air'); b.f(0, 1, -1, 1, 1, -1, 'cobblestone_slab[type=top]')
    b.f(0, 0, -1, 1, 0, -1, 'hopper[facing=north]'); b.chest2(0, 0, -2); b.f(-1, 0, -4, 2, 2, -2, 'air', 'keep')
    b.f(3, 0, 0, 3, H, 0, 'ladder[facing=east]'); b.s(4, 0, -3, 'crafting_table'); b.litter(-4, -5, 4, -3, 3, ['torch', 'cobblestone', 'furnace'])
    if r.random() < .5:
        for a in range(-R, R + 1, 5): b.s(a, H + 6, a, 'torch')
    return b.c


def iron_farm(r, x, y, z):
    b = B(r, x, y, z); H = r.randint(5, 11); m = r.choice(['cobblestone', 'oak_planks', 'smooth_stone', 'spruce_planks']); g = r.choice(['glass', 'white_stained_glass', 'cobblestone_wall'])
    b.lawn(-6, -6, 6, 6, 3, 4); b.clear(-9, -9, 9, 13, H + 9)
    for sx in (-8, 8):
        for sz in (-8, 8): b.f(sx, -10, sz, sx, H - 1, sz, 'cobblestone', SOFT)
    b.f(-8, H, -8, 8, H, 8, m); b.f(-8, H + 1, -8, 8, H + 3, 8, g); b.f(-7, H + 1, -7, 7, H + 3, 7, 'air')
    b.f(-1, 1, -1, 1, H, 1, 'cobblestone'); b.f(0, 1, 0, 0, H, 0, 'air'); b.s(0, 0, 0, 'hopper[facing=south]'); b.s(-1, 0, 0, 'cobblestone'); b.s(1, 0, 0, 'cobblestone'); b.chest(0, 0, 1, 'south', [('iron_ingot', 64), ('poppy', 64)], 9)
    for sx in (-7, 7):
        for sz in (-7, 7): b.s(sx, H + 1, sz, 'water')
    b.f(-1, H + 3, 0, 1, H + 3, 0, 'cobblestone'); b.s(0, H + 3, 0, 'lava'); b.f(0, H + 3, -1, 0, H + 3, 1, 'cobblestone', 'keep')
    b.s(0, H + 2, 0, 'oak_sign')
    b.f(-3, H + 1, 9, 3, H + 1, 13, m); b.f(-3, H + 2, 9, 3, H + 4, 13, 'glass'); b.f(-2, H + 2, 10, 2, H + 3, 12, 'air'); b.f(-3, H + 4, 9, 3, H + 4, 13, 'oak_slab')
    for a in (-2, 0, 2): b.bed(a, H + 2, 11, 'white', 'south'); b.summon(a, H + 2, 10, 'villager')
    b.f(4, 0, 11, 4, H + 4, 11, 'ladder[facing=east]'); b.f(3, -8, 11, 3, H + 1, 11, 'cobblestone', SOFT)
    if r.random() < .6: b.summon(0, 0, -5, 'iron_golem', 'PlayerCreated:1b')
    return b.c


def beacon_base(r, x, y, z):
    b = B(r, x, y, z); n = r.choice([1, 2, 3, 4, 4]); m = r.choice(['iron_block', 'iron_block', 'gold_block', 'emerald_block', 'diamond_block']); R = n + 5
    b.lawn(-R, -R, R, R, n + 6)
    for i in range(n): b.f(-(n - i), i, -(n - i), n - i, i, n - i, m)
    if r.random() < .4: b.litter(-n, -n, n, n, 6, ['gold_block', 'iron_block', 'emerald_block'])
    b.s(0, n, 0, 'beacon{primary_effect:"minecraft:%s"}' % r.choice(['speed', 'haste']))
    if r.random() < .7: b.s(0, n + 1, 0, r.choice(COLORS) + '_stained_glass')
    if r.random() < .5:
        for sx in (-R + 1, R - 1):
            for sz in (-R + 1, R - 1): b.f(sx, 0, sz, sx, 3, sz, 'quartz_pillar'); b.s(sx, 4, sz, 'glowstone')
    b.chest(n + 2, 0, 0, 'east', RICH); b.s(n + 2, 0, 1, 'crafting_table'); b.s(n + 2, 0, -1, 'ender_chest[facing=east]')
    return b.c


def starter_house(r, x, y, z):
    b = B(r, x, y, z); wd = r.choice(WOODS); w = r.randint(3, 5); d = r.randint(3, 6); h = r.choice([3, 4]); post = r.choice([f'{wd}_log', f'stripped_{wd}_log', 'cobblestone'])
    house(b, w, d, h, f'{wd}_planks', post, r.choice([f'{wd}_planks', 'cobblestone', 'spruce_planks']), wd, r.choice(['gable', 'gable', 'gable', 'flat', 'slab']), r.choice(['glass', 'glass_pane']), roofkind=r.choice([None, None, 'cobblestone', 'dark_oak']))
    fit_out(b, w, d); b.s(-1, 1, -d - 1, 'wall_torch[facing=north]'); b.s(1, 1, -d - 1, 'wall_torch[facing=north]')
    if r.random() < .6:                                   # a small field beside it
        q = w + 4; b.lawn(q - 1, -4, q + 5, 4, 4, 4); b.f(q, -1, -3, q + 4, -1, 3, 'farmland[moisture=7]'); b.f(q + 2, -1, -3, q + 2, -1, 3, 'water'); b.f(q, 0, -3, q + 1, 0, 3, 'wheat[age=%d]' % r.randint(2, 7)); b.f(q + 3, 0, -3, q + 4, 0, 3, r.choice(['carrots[age=7]', 'potatoes[age=5]', 'wheat[age=7]']))
    if r.random() < .5: b.f(-w - 2, 0, 0, -w - 2, 0, 2, f'{wd}_log[axis=z]'); b.f(-w - 2, -3, 0, -w - 2, -1, 2, 'dirt', SOFT)
    if r.random() < .5: b.f(0, -4, -d - 7, 1, 2, -d - 1, 'dirt_path', 'replace grass_block')
    return b.c


def wheat_farm(r, x, y, z):
    b = B(r, x, y, z); L = r.randint(8, 22); n = r.randint(1, 4); W = n * 9 // 2 + 1; crops = r.sample(['wheat[age=7]', 'wheat[age=4]', 'carrots[age=7]', 'potatoes[age=7]', 'beetroots[age=3]'], 3); fence = r.choice(WOODS)
    b.lawn(-W - 1, -L - 1, W + 1, L + 1, 5)
    for i in range(n):
        x0 = -W + 1 + i * 9; b.f(x0, -1, -L + 1, x0 + 8, -1, L - 1, 'farmland[moisture=7]'); b.f(x0, 0, -L + 1, x0 + 8, 0, L - 1, r.choice(crops)); b.f(x0 + 4, 0, -L + 1, x0 + 4, 0, L - 1, 'air'); b.f(x0 + 4, -1, -L + 1, x0 + 4, -1, L - 1, 'water')
        if r.random() < .6: b.f(x0 + 4, 0, -L + 1, x0 + 4, 0, L - 1, 'oak_slab')
    if r.random() < .8:
        for q in (-W, W + 1): b.f(q, 0, -L, q, 0, L, f'{fence}_fence')
        for q in (-L, L): b.f(-W, 0, q, W + 1, 0, q, f'{fence}_fence')
        b.s(0, 0, -L, f'{fence}_fence_gate[facing=north]')
        for q in range(-L, L + 1, 7): b.s(-W, 1, q, 'torch'); b.s(W + 1, 1, q, 'torch')
    b.s(-W - 1, 0, -L, 'composter[level=%d]' % r.randint(0, 7)); b.chest(-W - 1, 0, -L + 1, 'west', [('wheat', 64), ('wheat_seeds', 64), ('carrot', 64), ('bone_meal', 40)])
    return b.c


def watch_tower(r, x, y, z):
    b = B(r, x, y, z); H = r.randint(16, 42); R = r.choice([2, 2, 3]); m = r.choice(['cobblestone', 'stone_bricks', 'oak_planks', 'bricks', 'spruce_planks', 'cobbled_deepslate'])
    b.clear(-R - 2, -R - 2, R + 2, R + 2, H + 6, H + 6); b.base(-R, -R, R, R, 'cobblestone', 7)
    b.f(-R, 0, -R, R, H, R, m)
    b.f(-R + 1, 0, -R + 1, R - 1, H, R - 1, 'air'); b.f(-R - 1, H, -R - 1, R + 1, H, R + 1, m); b.f(-R - 1, H + 1, -R - 1, R + 1, H + 1, R + 1, r.choice(['oak_fence', 'cobblestone_wall', 'spruce_fence'])); b.f(-R, H + 1, -R, R, H + 1, R, 'air')
    b.f(0, 0, R - 1, 0, H, R - 1, 'ladder[facing=north]')
    for sx in (-1, 1):
        for sz in (-1, 1): b.f(sx * (R + 1), H + 2, sz * (R + 1), sx * (R + 1), H + 3, sz * (R + 1), 'oak_fence')
    if r.random() < .6: b.f(-R - 1, H + 4, -R - 1, R + 1, H + 4, R + 1, r.choice(['oak_slab', 'cobblestone_slab', 'spruce_slab']))
    for q in range(4, H - 2, 6): b.s(0, q, -R, 'glass_pane'); b.s(R, q + 2, 0, 'glass_pane'); b.s(-R + 1, q, 0, 'wall_torch[facing=east]')
    b.f(0, 0, -R, 0, 1, -R, 'air'); b.door(0, 0, -R, 'oak'); b.s(-R, H + 1, 0, 'torch'); b.chest(R, H + 1, 0, 'west')
    return b.c


def griefed_base(r, x, y, z):
    b = B(r, x, y, z); w = r.randint(8, 14); d = r.randint(8, 14); m = r.choice(['stone_bricks', 'obsidian', 'cobblestone', 'oak_planks', 'quartz_block']); f2 = r.choice(['oak_planks', 'polished_andesite', 'obsidian', 'spruce_planks'])
    b.clear(-w - 3, -d - 3, w + 3, d + 3, 9); b.base(-w, -d, w, d, 'stone', 6); b.f(-w, -1, -d, w, -1, d, f2); b.f(-w, 0, -d, w, 5, d, m, 'hollow'); b.f(-w + 1, 0, -d + 1, w - 1, 4, d - 1, 'air'); b.f(0, 0, -d + 1, 0, 4, d - 1, m); b.f(0, 0, 0, 0, 2, 1, 'air')
    b.f(-w + 2, -6, -d + 2, -2, -2, d - 3, 'stone_bricks', 'hollow'); b.f(-w + 3, -5, -d + 3, -w + 7, -5, -d + 3, 'chest[facing=south]'); b.bed(3, 0, d - 1, r.choice(COLORS))
    for q in range(2, w - 1, 2): b.s(q, 0, -d + 1, 'furnace[facing=south]')
    for _ in range(r.randint(5, 9)): b.ball(r.randint(-w, w), r.randint(3, 7), r.randint(-d, d), r.uniform(3, 5.5), 'air')
    for _ in range(r.randint(6, 10)): b.ball(r.randint(-w, w), r.randint(-3, 3), r.choice([-d, d, r.randint(-d, d)]), r.uniform(2.3, 4.6), 'air')
    for _ in range(r.randint(2, 4)): b.ball(r.choice([-1, 1]) * (w + r.randint(4, 9)), 0, r.randint(-d - 6, d + 6), r.uniform(2, 3.6), 'air')
    b.litter(-w, -d, w, d, 14, ['cobblestone', 'obsidian', 'netherrack', m, 'fire', 'cobweb', 'soul_sand']); b.litter(-w, -d, w, d, 8, [m, 'cobblestone'], 2)
    for _ in range(r.randint(1, 3)):                       # water and lava poured over it from above
        cx, cz, H = r.randint(-w, w), r.randint(-d, d), r.randint(7, 13)
        for i in range(H): b.disc(cx + r.randint(-1, 1), H - i - 2, cz + r.randint(-1, 1), min(6, .8 + i * .55), r.choice(['cobblestone', 'cobblestone', 'cobblestone', 'stone']), 'keep')
        b.s(cx, H, cz, r.choice(['lava', 'water', 'cobblestone'])); b.s(cx, H - 1, cz, 'obsidian')
    b.s(r.randint(-w, w), 1, -d - 2, 'lava') if r.random() < .4 else None
    b.sign(w + 1, 0, 0, 'oak', r.choice(['get rekt', 'gg ez', 'nice base', 'found u']), rot=r.randrange(16)); return b.c


def stone_bridge(r, x, y, z):
    b = B(r, x, y, z); g = r.randint(8, 18); up = r.randint(2, 6); L = g + up + r.randint(4, 10); w = r.choice([1, 2, 2]); m, st, wl = r.choice([('stone_bricks', 'stone_brick', 'stone_brick'), ('cobblestone', 'cobblestone', 'cobblestone'), ('oak_planks', 'oak', None), ('spruce_planks', 'spruce', None)])
    rail = f'{wl}_wall' if wl else f'{st}_fence'
    b.f(-g, -1, -26, g, 6, 26, 'air'); b.f(-g + 1, -4, -26, g - 1, -2, 26, 'water'); b.f(-g + 1, -5, -26, g - 1, -5, 26, r.choice(['gravel', 'sand', 'clay']))   # the stream under it
    b.clear(-L - up, -w - 1, L + up, w + 1, up + 6); b.f(-L, up - 1, -w, L, up - 1, w, m)
    for s in (-1, 1):
        b.f(-L, up - 1, s * (w + 1), L, up - 1, s * (w + 1), m); b.f(-L, up, s * (w + 1), L, up, s * (w + 1), rail)
        for i in range(up): b.f(s * (L + 1 + i), up - 1 - i, -w - 1, s * (L + 1 + i), up - 1 - i, w + 1, f'{st}_stairs[facing={"west" if s > 0 else "east"}]'); b.f(s * (L + 1 + i), -5, -w - 1, s * (L + 1 + i), up - 2 - i, w + 1, m, SOFT)
    for a in range(-L, L + 1, r.choice([6, 7, 8])): b.f(a, -14, -w, a, up - 2, w, m, SOFT); b.s(a, up + 1, w + 1, r.choice(['lantern', 'torch']))
    return b.c


# ---------------------------------------------------------------- fair

def dirt_hut(r, x, y, z):
    b = B(r, x, y, z); w = r.choice([1, 2, 2]); d = r.choice([2, 2, 3]); h = r.choice([2, 3])
    b.clear(-w - 1, -d - 1, w + 1, d + 1, h + 2, 12); b.base(-w, -d, w, d, 'dirt', 3)
    b.f(-w, 0, -d, w, h, d, 'dirt'); b.f(-w + 1, 0, -d + 1, w - 1, h - 1, d - 1, 'air'); b.f(0, 0, -d, 0, 1, -d, 'air')
    if r.random() < .6: b.door(0, 0, -d, r.choice(WOODS), open=r.random() < .4)
    elif r.random() < .5: b.s(0, 0, -d, 'dirt')
    if r.random() < .4: b.litter(-w, -d, w, d, 3, ['cobblestone', 'oak_planks', 'grass_block'], h)
    b.s(0, 0, d - 1, 'crafting_table'); b.s(-w + 1 if w > 1 else 0, 1 if w == 1 else 0, d - 1, 'furnace[facing=north]' if w > 1 else 'torch'); b.s(w - 1, 1 if w > 1 else 0, d - 2, 'torch') if w == 1 else b.s(1, 1, 0, 'wall_torch[facing=west]')
    if w > 1 and r.random() < .5: b.chest(1, 0, d - 1, 'north')
    if r.random() < .5: b.s(0, h + 1, 0, 'torch')
    return b.c


def plank_shack(r, x, y, z):
    b = B(r, x, y, z); wd = r.choice(WOODS); w = r.choice([2, 2, 3]); d = r.choice([2, 3]); m = r.choice([f'{wd}_planks', f'{wd}_planks', f'{wd}_log'])
    house(b, w, d, 3, m, r.choice([m, f'{wd}_log']), r.choice(['dirt', f'{wd}_planks', 'grass_block']), wd, r.choice(['flat', 'slab']), r.choice([None, 'glass', 'air']), 'dirt')
    if r.random() < .5: b.f(r.randint(-w, 0), 3, r.randint(-d, 0), w, 3, d, 'air')            # the roof was never finished
    b.s(-w + 1, 0, d - 1, 'crafting_table'); b.s(w - 1, 0, d - 1, 'furnace[facing=north]'); b.s(0, 1, d - 1, 'wall_torch[facing=north]')
    if r.random() < .6: b.chest(-w + 1, 0, 0, 'east')
    if r.random() < .5: b.bed(w - 1, 0, 0, r.choice(['white', 'white', 'red', 'black', 'gray']))
    return b.c


def hill_hole(r, x, y, z):
    b = B(r, x, y, z); R = r.randint(10, 15); h = r.randint(6, 9); b.mound(R, h, 3); fz = 3 - int(R * .58)
    b.f(-1, 0, 2 - R, 1, 3, fz - 1, 'air'); b.f(-2, 0, fz, 2, 3, fz, r.choice(['dirt', 'cobblestone', 'dirt']), SOFT); w, d = r.randint(1, 3), r.randint(3, 5)
    b.f(0, 0, fz, 0, 1, fz + 1, 'air'); b.f(-w, 0, fz + 2, w, 2, fz + 2 + d, 'air'); b.f(-w, -1, fz + 2, w, -1, fz + 2 + d, r.choice(['stone', 'cobblestone', 'dirt'])); b.f(0, -1, fz, 0, -1, fz + 1, 'stone')
    b.door(0, 0, fz, r.choice(['oak', 'spruce', 'birch'])); b.s(1, 1, fz - 1, 'wall_torch[facing=north]')
    e = fz + 2 + d; b.s(-w, 0, e, 'crafting_table'); b.s(w, 0, e, 'furnace[facing=north]'); b.chest(0, 0, e, 'north'); b.s(w, 1, fz + 2, 'wall_torch[facing=west]'); b.f(w + 1, 1, fz + 2, w + 1, 1, fz + 2, 'stone', SOFT)
    if d > 3: b.bed(-w, 0, fz + 3, r.choice(['white', 'red', 'lime']), 'north')
    return b.c


def portal_frame(b, gone=0, block='obsidian', corners=True):
    r = b.r; w, h = r.choice([(2, 3), (2, 3), (2, 3), (3, 4), (4, 5)]); cells = []
    for i in range(-1, w + 1):
        for j in (-1, h): cells.append((i, j))
    for j in range(h):
        for i in (-1, w): cells.append((i, j))
    if not corners: cells = [c for c in cells if not (c[0] in (-1, w) and c[1] in (-1, h))]
    lost = set(r.sample(cells, gone))
    for i, j in cells:
        if (i, j) not in lost: b.s(i, j + 1, 0, block)
    return w, h


def nether_portal_lit(r, x, y, z):
    b = B(r, x, y, z); b.clear(-3, -3, 6, 3, 8); b.base(-2, -2, 5, 2, 'dirt', 5)
    w, h = portal_frame(b, corners=r.random() < .5); b.f(0, 1, 0, w - 1, h, 0, 'nether_portal[axis=x]')
    if r.random() < .7: m = r.choice(['cobblestone', 'stone_bricks', 'netherrack', 'oak_planks']); b.f(-2, 0, -2, w + 1, 0, 2, m, 'keep'); b.s(-2, 1, -2, 'torch'); b.s(w + 1, 1, 2, 'torch')
    else: b.f(0, 0, 1, w - 1, 0, 1, 'cobblestone_stairs[facing=north]')
    if r.random() < .4: b.chest(w + 1, 1 if b.c[-1].endswith('torch') else 0, -1, 'west')
    return b.c


def ice_road(r, x, y, z):
    b = B(r, x, y, z); n = r.randint(75, 170); ice = r.choice(['packed_ice', 'packed_ice', 'blue_ice', 'ice']); side = r.choice(['cobblestone', 'stone_brick_slab', 'cobblestone_slab', 'oak_slab', 'snow_block', None])
    b.clear(-n, -2, n, 2, 3, 0); b.f(-n, -1, -1, n, -1, 1, ice)
    if side:
        for s in (-2, 2): b.f(-n, -1, s, n, -1, s, 'cobblestone' if 'cobble' in side else 'stone_bricks' if 'brick' in side else 'oak_planks' if 'oak' in side else 'snow_block'); b.f(-n, 0, s, n, 0, s, side)
    if ice != 'ice':
        for a in range(-n + 3, n, 24): b.s(a, 0 if not side else 1, -2, 'torch') if side in ('cobblestone', 'snow_block') else None
    b.summon(r.randint(-10, 10), 0, 0, r.choice(['oak_boat', 'spruce_boat', 'birch_boat'])) if r.random() < .5 else None
    return b.c


def rail_line(r, x, y, z):
    b = B(r, x, y, z); n = r.randint(75, 180); m = r.choice(['gravel', 'cobblestone', 'oak_planks', 'spruce_planks']); g = r.choice([9, 16, 26, 32])
    b.clear(-n, -1, n, 1, 3, 0); b.f(-n, -2, 0, n, -2, 0, 'cobblestone', SOFT); b.f(-n, -1, 0 if r.random() < .5 else -1, n, -1, 1 if m == 'gravel' else 0, m)
    for a in range(-n, n + 1, 16): b.f(a, -12, 0, a, -3, 0, r.choice(['oak_fence', 'cobblestone', 'oak_log']), SOFT)
    for a in range(-n + 4, n, g): b.s(a, -1, 0, 'redstone_block')
    b.f(-n, 0, 0, n, 0, 0, 'rail[shape=east_west]')
    for a in range(-n + 4, n, g): b.s(a, 0, 0, 'powered_rail[shape=east_west,powered=true]')
    if r.random() < .5: b.summon(r.randint(-n, n), 0, 0, 'minecart')
    if r.random() < .4: q = r.randint(-n, n - 12); b.f(q, 0, 0, q + r.randint(2, 9), 0, 0, 'air')
    return b.c


def cane_farm(r, x, y, z):
    b = B(r, x, y, z); L = r.randint(5, 15); n = r.randint(1, 4); W = (n * 3 + 1) // 2 + 1; so = r.choice(['sand', 'dirt', 'grass_block'])
    b.lawn(-W, -L - 1, W + 1, L + 1, 5)
    for i in range(n):
        x0 = -W + 1 + i * 3; b.f(x0, -1, -L, x0 + 2, -1, L, so); b.f(x0, -2, -L, x0 + 2, -2, L, 'dirt'); b.f(x0 + 1, -1, -L, x0 + 1, -1, L, 'water')
        for q in (x0, x0 + 2):
            b.f(q, 0, -L, q, 0, L, 'sugar_cane')
            for a in range(-L, L + 1, 4): t = r.randint(0, 2); b.f(q, 1, a, q, 2, min(L, a + r.randint(0, 3)), 'sugar_cane') if t == 2 else b.f(q, 1, a, q, 1, min(L, a + 2), 'sugar_cane') if t else None
    if r.random() < .5: b.chest(-W, 0, 0, 'west', [('sugar_cane', 64), ('paper', 64), ('book', 30)])
    if r.random() < .5: b.s(-W, 0, L, 'torch'); b.s(W + 1, 0, -L, 'torch')
    return b.c


def pumpkin_farm(r, x, y, z):
    b = B(r, x, y, z); L = r.randint(4, 12); n = r.randint(1, 3); kind = r.choice(['pumpkin', 'pumpkin', 'melon']); W = n * 7 // 2 + 1
    b.lawn(-W, -L - 1, W + 1, L + 1, 5)
    for i in range(n):
        x0 = -W + 1 + i * 7; b.f(x0 + 1, -1, -L, x0 + 5, -1, L, 'farmland[moisture=7]'); b.f(x0 + 3, -1, -L, x0 + 3, -1, L, 'water'); b.f(x0, -1, -L, x0, -1, L, 'dirt'); b.f(x0 + 6, -1, -L, x0 + 6, -1, L, 'dirt')
        for q, a, f in ((x0 + 1, x0, 'west'), (x0 + 5, x0 + 6, 'east')):
            b.f(q, 0, -L, q, 0, L, f'{kind}_stem[age=7]')
            for zz in range(-L, L + 1):
                if r.random() < .4: b.s(a, 0, zz, kind); b.s(q, 0, zz, f'attached_{kind}_stem[facing={f}]')
    if r.random() < .5: b.f(-W, 0, -L - 1, W + 1, 0, -L - 1, 'oak_fence'); b.f(-W, 0, L + 1, W + 1, 0, L + 1, 'oak_fence')
    if r.random() < .5: b.s(0, 0, L + 1, 'jack_o_lantern[facing=south]')
    return b.c


def tree_farm(r, x, y, z):
    b = B(r, x, y, z); wd = r.choice(['oak', 'birch', 'spruce', 'jungle', 'acacia', 'cherry', 'birch']); g = r.choice([4, 5, 6]); n, m = r.randint(2, 4), r.randint(2, 4)
    b.lawn(-n * g - 2, -m * g - 2, n * g + 2, m * g + 2, 9)
    for i in range(-n, n + 1):
        for j in range(-m, m + 1):
            t = r.random()
            if t < .45: b.s(i * g, 0, j * g, f'{wd}_sapling')
            elif t < .8: b.tree(i * g, j * g, wd, r.randint(4, 7))
            if (i + j) % 3 == 0 and r.random() < .7: b.s(i * g + 2, 0, j * g + 2, 'torch')
    b.chest(1, 0, 1, 'south', [(f'{wd}_log', 64), (f'{wd}_sapling', 64), ('stone_axe', 1), ('bone_meal', 60)])
    return b.c


def animal_pen(r, x, y, z):
    b = B(r, x, y, z); w, d = r.randint(4, 9), r.randint(4, 9); f = r.choice(['oak', 'oak', 'spruce', 'birch', 'dark_oak', 'acacia']); kinds = r.sample(['cow', 'sheep', 'pig', 'chicken'], 2)
    b.lawn(-w, -d, w, d, 5, 4)
    for q in (-w, w): b.f(q, 0, -d, q, 0, d, f'{f}_fence')
    for q in (-d, d): b.f(-w, 0, q, w, 0, q, f'{f}_fence')
    b.s(0, 0, -d, f'{f}_fence_gate[facing=north]')
    if r.random() < .5: b.f(-w + 1, 0, 0, w - 1, 0, 0, f'{f}_fence')
    for i in range(r.randint(3, 6)):
        s = 1 if i % 2 else -1; b.summon(r.randint(-w + 2, w - 2), 0, s * r.randint(1, d - 2), kinds[i % 2], 'Color:%db' % r.choice([0, 0, 15, 7, 12]) if kinds[i % 2] == 'sheep' else '')
    if r.random() < .5: b.s(-w, 1, -d, 'torch'); b.s(w, 1, d, 'torch')
    if r.random() < .4: b.s(w - 1, 0, d - 1, 'water_cauldron[level=3]'); b.s(w - 2, 0, d - 1, 'hay_block')
    return b.c


def mine_entrance(r, x, y, z):
    b = B(r, x, y, z); n = r.randint(12, 26); m = r.choice(['oak', 'spruce', 'dark_oak']); w = r.choice([0, 1])
    b.clear(-2, -4, 2, 1, 4); b.base(-2, -4, 2, 0, 'dirt', 3)
    for i in range(n):                                     # steps down to the south
        b.f(-w, -i, i, w, 2 - i, i, 'air'); b.f(-w, -i - 1, i, w, -i - 1, i, 'cobblestone_stairs[facing=north]')
        if i % 5 == 2: b.s(-w - 1, 1 - i, i, 'cobblestone', SOFT); b.s(-w, 1 - i, i, 'wall_torch[facing=east]')
    e = n + r.randint(10, 21); b.f(-w, -n, n, w, 1 - n, e, 'air')
    for q in range(n + 2, e, 7): b.s(-w - 1, 1 - n, q, 'stone', SOFT); b.s(-w, 1 - n, q, 'wall_torch[facing=east]')
    b.f(-1, -n, e - 6, 9, -n + 1, e - 6, 'air')
    for s in (-1, 1): b.f(s * (w + 1), 0, -1, s * (w + 1), 2, -1, f'{m}_log'); b.s(s * (w + 1), 1, -2, 'wall_torch[facing=north]')
    b.f(-w - 1, 3, -1, w + 1, 3, -1, f'{m}_log[axis=x]'); b.f(-w, 0, -1, w, 2, 0, 'air')
    b.litter(-2, -4, 2, -3, 4, ['cobblestone', 'gravel', 'torch', 'cobblestone', 'crafting_table']); b.chest(w + 1, 0, -3, 'north'); b.sign(-w - 1, 0, -3, m, r.choice(['MINE', 'mine', 'iron here', 'careful lava']), rot=8)
    return b.c


def abandoned_base(r, x, y, z):
    b = B(r, x, y, z); wd = r.choice(WOODS); w, d = r.randint(3, 5), r.randint(4, 6); h = 4
    house(b, w, d, h, r.choice([f'{wd}_planks', 'cobblestone', f'{wd}_planks']), f'{wd}_log', r.choice(['cobblestone', f'{wd}_planks']), wd, 'gable', 'glass_pane', door=r.random() < .4)
    b.s(w - 1, 0, d - 1, 'furnace[facing=north]'); b.s(w - 2, 0, d - 1, 'chest[facing=north]'); b.s(-w + 1, 0, d - 1, 'crafting_table')
    for _ in range(r.randint(4, 8)): a = r.randint(-w, w); b.ball(a, h + w - abs(a), r.randint(-d, d), r.uniform(1.4, 2.7), 'air')
    for _ in range(r.randint(2, 4)): b.ball(r.choice([-w, w]), r.randint(1, 3), r.randint(-d, d), r.uniform(1, 2), 'air')
    for _ in range(r.randint(4, 9)): b.s(r.randint(-w, w), -1, r.randint(-d, d), 'grass_block')
    for _ in range(6): b.s(r.randint(-w + 1, w - 1), r.randint(1, 3), r.choice([-d + 1, d - 1]), 'cobweb')
    b.f(-w - 1, 0, -d, -w - 1, 2, 0, 'vine[east=true]', 'keep')
    b.lawn(w + 3, -4, w + 8, 3, 3, 3); b.f(w + 4, -1, -3, w + 7, -1, 2, 'dirt'); b.s(w + 5, -1, 0, 'water'); b.f(w + 3, 0, -4, w + 8, 0, -4, 'oak_fence'); b.s(w + 5, 0, -4, 'air'); b.f(w + 8, 0, -4, w + 8, 0, 1, 'oak_fence'); b.s(w + 4, -1, 1, 'grass_block')
    return b.c


def redstone_machine(r, x, y, z):
    b = B(r, x, y, z); n = r.randint(4, 11); kind = r.choice(['cane', 'cane', 'smelter', 'door'])
    if kind == 'cane':                                     # observers see the cane grow, pistons cut it
        b.lawn(-n - 2, -3, n + 2, 4, 6); m = r.choice(['cobblestone', 'smooth_stone', 'oak_planks'])
        b.f(-n, 0, 1, n, 1, 1, m); b.f(-n, 1, -1, n, 1, -1, 'glass'); b.f(-n, 0, -1, n, 0, -1, m); b.f(-n, -1, 0, n, -1, 0, 'hopper[facing=west]'); b.f(-n, 0, 0, n, 0, 0, 'dirt'); b.s(-n - 1, -1, 0, 'chest[facing=west]'); b.put(-n - 1, -1, 0, [('sugar_cane', 64)], 5)
        b.f(-n, 0, 1, n, 0, 1, 'water'); b.f(-n, 0, 2, n, 0, 2, m); b.s(-n - 1, 0, 1, m); b.s(n + 1, 0, 1, m); b.f(-n, 1, 0, n, 1, 0, 'sugar_cane'); b.f(-n, 2, 1, n, 2, 1, 'piston[facing=north]'); b.f(-n, 3, 1, n, 3, 1, 'observer[facing=north]'); b.f(-n, 2, 2, n, 2, 2, m); b.f(-n, 3, 2, n, 3, 2, 'redstone_wire'); b.f(-n, 2, -1, n, 3, -1, 'glass')
    elif kind == 'smelter':
        b.lawn(-n - 3, -3, n + 3, 3, 6); b.f(-n, -1, -1, n, -1, 1, 'smooth_stone'); b.f(-n, 1, 0, n, 1, 0, r.choice(['furnace[facing=north]', 'blast_furnace[facing=north]'])); b.f(-n, 0, 0, n, 0, 0, 'hopper[facing=west]'); b.f(-n, 1, 1, n, 1, 1, 'hopper[facing=north]'); b.f(-n, 2, 0, n, 2, 0, 'hopper[facing=down]')
        b.f(-n, 3, 0, n, 3, 0, 'rail[shape=east_west]'); b.f(-n, 2, 1, n, 2, 1, 'chest[facing=south]'); b.f(n + 1, 0, 0, n + 1, 2, 0, 'cobblestone'); b.s(n + 1, 3, 0, 'powered_rail[shape=east_west]'); b.chest(-n - 1, 0, 0, 'west', [('iron_ingot', 64), ('smooth_stone', 64)]); b.summon(n + 1, 3, 0, 'hopper_minecart')
    else:                                                  # a piston gate that stands open, all its wiring to be seen
        b.lawn(-7, -4, 7, 4, 7); b.f(-6, 0, 0, 6, 5, 0, 'stone_bricks'); b.f(-1, 0, 0, 2, 3, 0, 'air')
        for i in range(4):
            for q, f in ((-3, 'east'), (4, 'west')): b.s(q, i, 0, f'sticky_piston[facing={f}]'); b.s(q + (1 if q < 0 else -1), i, 0, 'stone_bricks')
            b.s(-4, i, 1, 'stone_bricks' if i % 2 else 'redstone_torch'); b.s(5, i, 1, 'stone_bricks' if i % 2 else 'redstone_torch')
        for q in range(-4, 6): b.s(q, -2, 1, 'stone'); b.s(q, -1, 1, 'redstone_wire' if -4 < q < 5 else 'stone')
        for q in (-6, 7): b.f(q, 0, 2, q, 0, 3, 'stone'); b.f(q, 1, 2, q, 1, 3, 'repeater[facing=south,delay=2]')
        b.s(3, 1, -1, 'lever[face=wall,facing=north,powered=true]'); b.s(-3, 4, -1, 'lantern'); b.s(0, 5, 1, 'redstone_lamp')
    return b.c


def cobble_pillar(r, x, y, z):
    b = B(r, x, y, z); n = r.choice([1, 1, 1, 2, 3]); 
    for i in range(n):
        a, c = (0, 0) if i == 0 else (r.randint(-14, 14), r.randint(-14, 14)); H = r.randint(9, 46); m = r.choice(['cobblestone', 'cobblestone', 'cobblestone', 'cobbled_deepslate', 'netherrack', 'oak_planks'])
        b.f(a, -6, c, a, -1, c, m, SOFT); b.f(a, 0, c, a, H, c, m)
        if r.random() < .3: b.s(a, H + 1, c, 'torch')
    return b.c


def lone_bed(r, x, y, z):
    b = B(r, x, y, z); b.f(-1, 0, -1, 1, 1, 1, 'air'); b.base(0, -1, 0, 0, 'dirt', 2); b.bed(0, 0, 0, r.choice(COLORS + ['white', 'white', 'red']))
    if r.random() < .4: b.s(1, 0, 0, 'torch')
    if r.random() < .3: b.base(-1, 0, -1, 0, 'dirt', 2); b.s(-1, 0, 0, 'crafting_table')
    return b.c


def sign_post(r, x, y, z):
    b = B(r, x, y, z); wd = r.choice(['oak', 'spruce', 'birch', 'acacia']); T = [('KEEP', 'OUT'), ('spawn', '<---', '2400 blocks'), ('my base', 'pls dont grief'), ('to the', 'end portal', '--->'), ('free food', 'in chest'), ('TURN', 'BACK'), ('old town', 'est. 2013'), ('x -1200', 'z 860')]
    b.sign(0, 0, 0, wd, *r.choice(T), rot=r.randrange(16))
    if r.random() < .5: b.f(1, 0, 0, 1, 1, 0, f'{wd}_fence'); b.s(1, 2, 0, 'torch'); b.f(1, -3, 0, 1, -1, 0, 'dirt', SOFT)
    if r.random() < .3: b.chest(-1, 0, 0, 'north', [('bread', 20), ('carrot', 20)], 2)
    return b.c


def pets(r, x, y, z):
    b = B(r, x, y, z); own = 'Owner:[I;%d,%d,%d,%d]' % tuple(r.randint(1, 10 ** 9) for _ in range(4)); b.lawn(-3, -3, 3, 3, 3, 3)
    for _ in range(r.randint(1, 4)): b.summon(r.randint(-2, 2), 0, r.randint(-2, 2), 'wolf', own + ',Sitting:1b,CollarColor:%db' % r.choice([14, 14, 11, 5, 0]))
    if r.random() < .5: b.summon(2, 0, -2, 'cat', own + ',Sitting:1b')
    if r.random() < .6: b.f(-3, 0, 0, -3, 0, 1, 'oak_fence'); b.summon(-2, 0, 0, r.choice(['horse', 'donkey']), own + ',Tame:1b')
    if r.random() < .4: b.s(3, 0, 0, 'hay_block')
    return b.c


# ---------------------------------------------------------------- hard

def dirt_road(r, x, y, z):
    b = B(r, x, y, z); n = r.randint(75, 190); w = r.choice([1, 1, 2]); m = r.choice(['dirt_path', 'dirt_path', 'dirt_path', 'gravel', 'coarse_dirt']); p, q, A = r.uniform(.01, .03), r.uniform(0, 6), r.uniform(2, 14)
    a = -n
    while a < n:                                           # it follows the ground: only what is grass becomes road
        e = min(n, a + r.randint(3, 6)); c = round(A * (math.sin(a * p + q) - math.sin(q)))
        if m == 'dirt_path': b.f(a, -12, c, e, 14, c + w, 'air', 'replace short_grass')
        b.f(a, -14, c, e, 14, c + w, m, 'replace grass_block'); a = e
    return b.c


def village_house(r, x, y, z):
    b = B(r, x, y, z); st = r.choice(['plains', 'plains', 'taiga', 'savanna', 'desert', 'snowy']); w, d = r.choice([2, 3, 3]), r.choice([3, 4])
    wall, post, floor, wd, roof, kind = {'plains': ('oak_planks', 'oak_log', 'cobblestone', 'oak', 'gable', None), 'taiga': ('spruce_planks', 'spruce_log', 'cobblestone', 'spruce', 'gable', None), 'savanna': ('acacia_planks', 'acacia_log', 'acacia_planks', 'acacia', 'slab', 'acacia'),
                                         'desert': ('smooth_sandstone', 'cut_sandstone', 'sandstone', 'jungle', 'flat', 'smooth_sandstone'), 'snowy': ('stripped_spruce_log', 'spruce_log', 'spruce_planks', 'spruce', 'gable', None)}[st]
    house(b, w, d, 3 if st != 'plains' else 4, wall, post, floor, wd, roof, 'glass_pane', 'dirt' if st != 'desert' else 'sandstone', kind)
    if st in ('plains', 'taiga'): 
        for q in (-d, d): b.f(-w + 1, 0, q, w - 1, 0, q, 'cobblestone', f'replace {wall}')
        for q in (-w, w): b.f(q, 0, -d + 1, q, 0, d - 1, 'cobblestone', f'replace {wall}')
    b.s(0, 2, -d - 1, 'wall_torch[facing=north]'); b.bed(-w + 1, 0, d - 2, {'plains': 'white', 'taiga': 'blue', 'savanna': 'orange', 'desert': 'green', 'snowy': 'red'}[st]); b.s(w - 1, 0, d - 1, 'crafting_table'); b.s(w - 1, 0, d - 2, 'furnace[facing=west]'); b.s(0, 2, d - 1, 'wall_torch[facing=north]')
    b.chest(0, 0, d - 1, 'north'); b.f(-1 if w > 2 else 0, -5, -d - 6, 0, 3, -d - 1, 'dirt_path', 'replace grass_block')
    return b.c


def cleared_flat(r, x, y, z):
    b = B(r, x, y, z); w, d = r.randint(12, 40), r.randint(12, 40); b.lawn(-w, -d, w, d, 14, 8)
    if r.random() < .3: b.f(-w, -1, -d, w, -1, d, 'dirt', 'replace grass_block')
    if r.random() < .5:                                    # a few plants came back
        for _ in range(w * d // 25): b.s(r.randint(-w, w), 0, r.randint(-d, d), r.choice(['short_grass', 'short_grass', 'short_grass', 'dandelion', 'poppy']))
    return b.c


def dirt_pillar(r, x, y, z):
    b = B(r, x, y, z); H = r.randint(5, 24); b.f(0, -3, 0, 0, -1, 0, 'dirt', SOFT); b.f(0, 0, 0, 0, H, 0, r.choice(['dirt', 'dirt', 'dirt', 'sand', 'gravel'])) 
    return b.c


def boat_on_shore(r, x, y, z):
    b = B(r, x, y, z); R = r.randint(5, 9); cz = R + 2; bed = r.choice(['sand', 'gravel', 'dirt', 'clay'])
    b.f(-R - 2, 0, cz - R - 2, R + 2, 4, cz + R + 2, 'air', 'replace #minecraft:replaceable')
    for i in range(4): b.disc(0, -1 - i, cz, R + 1.5 - i * 1.3, bed)
    for i in range(3): b.disc(r.randint(-1, 1), -1 - i, cz, R - i * 1.4, 'water')
    b.summon(r.randint(-2, 2), 0, r.choice([0, 0, 1, 4]), r.choice(['oak_boat', 'oak_boat', 'spruce_boat', 'birch_boat', 'jungle_boat', 'oak_chest_boat'])); return b.c


def crafting_leftover(r, x, y, z):
    b = B(r, x, y, z); b.s(0, 0, 0, 'crafting_table')
    if r.random() < .8: b.f(1, -2, 0, 1, -1, 0, 'dirt', SOFT); b.s(1, 0, 0, r.choice(['furnace[facing=north]', 'furnace[facing=north]', 'furnace[facing=north]', 'smoker[facing=north]'])); b.put(1, 0, 0, [], 0)
    if r.random() < .25: b.f(0, -2, 1, 0, -1, 1, 'dirt', SOFT); b.s(0, 0, 1, 'torch')
    return b.c


def bunker(b, deep, big, m, rich=True):
    """Rooms whose floor is deep blocks under the ground; the shaft comes down at 0 0. Returns the height of the floor"""
    r = b.r; fl = max(b.low + 1, -deep); w, d, h = r.randint(2, 5 if big else 3), r.randint(3, 7 if big else 4), r.choice([3, 3, 4])
    b.f(-w - 1, fl - 1, -1, w + 1, fl + h, 2 * d + 1, m, 'hollow'); b.f(0, fl, 0, 0, fl + h, 0, 'air')
    b.f(-w, fl, 2 * d - 1, -w, fl, 2 * d - 1, 'air'); b.bed(-w, fl, 2 * d - 1, r.choice(COLORS), 'south'); b.s(w, fl, 2 * d, 'crafting_table'); b.s(w, fl, 2 * d - 1, 'furnace[facing=west]'); b.s(w, fl + 1, 2 * d - 1, 'furnace[facing=west]')
    for i in range(r.randint(1, 3)): b.chest(-w, fl, 2 + 2 * i, 'east', RICH if rich else POOR, 6)
    b.s(-w, fl, 1, 'ender_chest[facing=east]') if rich else None
    b.s(w, fl + 2, 2, 'wall_torch[facing=west]'); b.s(-w, fl + 2, 2 * d - 2, 'wall_torch[facing=east]')
    if big and r.random() < .7:                            # a second room: a farm under lamps
        q = w + 2; b.f(q, fl - 2, 1, q + 9, fl + 4, 2 * d, m, 'hollow')
        for i in range(3, 2 * d, 3): b.s(q + 2, fl + 3, i, 'glowstone'); b.s(q + 7, fl + 3, i, 'glowstone')      # crops drop where it is dark
        b.f(w + 1, fl, 3, q, fl + 1, 3, 'air'); b.f(q + 1, fl - 1, 2, q + 8, fl - 1, 2 * d - 1, 'farmland[moisture=7]'); b.f(q + 4, fl - 1, 2, q + 4, fl - 1, 2 * d - 1, 'water'); b.f(q + 1, fl, 2, q + 3, fl, 2 * d - 1, 'wheat[age=7]'); b.f(q + 5, fl, 2, q + 8, fl, 2 * d - 1, 'carrots[age=7]')
    return fl


def bunker_trapdoor(r, x, y, z):
    b = B(r, x, y, z); fl = bunker(b, r.randint(5, 38), r.random() < .4, r.choice(['stone', 'cobblestone', 'stone_bricks', 'oak_planks']), r.random() < .5)
    b.f(-1, fl + 3, -1, 1, -2, 1, 'dirt', SOFT); b.f(0, fl, 0, 0, -1, 0, 'air'); b.f(0, fl, -1, 0, -2, -1, 'stone', SOFT); b.f(0, fl, 0, 0, -2, 0, 'ladder[facing=south]')
    b.s(0, -1, 0, r.choice(['oak', 'spruce', 'birch', 'dark_oak', 'mangrove']) + '_trapdoor[facing=south,half=top]'); return b.c


def bunker_sealed(r, x, y, z):
    b = B(r, x, y, z); deep = r.choice([r.randint(8, 20), r.randint(20, 60), r.randint(50, 110)]); fl = bunker(b, deep, r.random() < .6, r.choice(['stone', 'stone_bricks', 'obsidian', 'deepslate_bricks', 'spruce_planks']))
    if r.random() < .5: b.f(0, fl + 3, 0, 0, max(fl + 4, -r.randint(5, 9)), 0, 'air')          # the shaft ends in the earth, the last blocks are put back
    return b.c


def buried_barrels(r, x, y, z):
    b = B(r, x, y, z); dp = r.randint(3, 7); k = r.choice(['chest', 'barrel', 'barrel']); n = r.randint(1, 4)
    b.f(-1, -dp, -1, 1, -dp + 1, 1, 'air')
    for i in range(n): a, c = [(-1, 1), (1, 1), (-1, -1), (1, -1)][i]; b.chest(a, -dp, c, 'north' if c > 0 else 'south', RICH, 8, k)
    if r.random() < .5: b.s(0, -dp, 0, 'torch')
    return b.c


def shulker_hole(r, x, y, z):
    b = B(r, x, y, z); col = r.choice(COLORS); dp = r.randint(1, 3); b.f(0, -dp, 0, 0, -1, 0, 'air'); b.chest(0, -dp, 0, 'up', RICH, 9, f'{col}_shulker_box')
    if dp > 1 and r.random() < .6: b.s(0, -1, 0, r.choice(['dirt', 'grass_block']))
    return b.c


def ender_chest_hole(r, x, y, z):
    b = B(r, x, y, z); dp = r.randint(2, 4); b.f(0, -dp, 0, 0, -1, 0, 'air'); b.s(0, -dp, 0, 'ender_chest[facing=north]')
    if r.random() < .4: b.f(0, -dp, 1, 0, -dp + 1, 1, 'air'); b.s(0, -dp, 1, 'crafting_table')
    return b.c


def hand_tunnel(r, x, y, z):
    b = B(r, x, y, z); dp = r.randint(6, 30); L = r.randint(45, 90) - dp; t = r.random() < .6; z0 = -46
    for i in range(dp): b.f(0, -i - 1, z0 + i, 0, 1 - i, z0 + i, 'air')
    b.f(0, -dp, z0 + dp, 0, 1 - dp, z0 + dp + L, 'air')
    if t:
        for i in range(z0 + dp + 3, z0 + dp + L, r.randint(7, 13)): b.s(1, 1 - dp, i, 'stone', SOFT); b.s(0, 1 - dp, i, 'wall_torch[facing=west]')
    for i in range(z0 + dp + 8, z0 + dp + L - 6, 9):
        if r.random() < .4: b.f(1, -dp, i, r.randint(2, 7), 1 - dp, i, 'air')
    if r.random() < .3: b.s(0, -dp, z0 + dp + L, 'crafting_table')
    return b.c


def tree_base(r, x, y, z):
    b = B(r, x, y, z); wd = r.choice(['oak', 'oak', 'dark_oak', 'spruce', 'jungle']); R = r.choice([1, 2, 2]); H = r.randint(9, 15); lv = f'{wd}_leaves[persistent=true]'
    b.f(-R, -4, -R, R, -1, R, 'dirt', SOFT); b.f(-R, 0, -R, R, H, R, f'{wd}_log'); b.f(-R + 1, 0, -R + 1, R - 1, H - 2, R - 1, 'air')
    if R > 1:
        for sx in (-R, R):
            for sz in (-R, R): b.f(sx, 0, sz, sx, H, sz, 'air')
        for sx, sz in ((-R - 1, 0), (R + 1, 1), (0, R + 1), (1, -R - 1)): b.f(sx, -2, sz, sx, r.randint(0, 2), sz, f'{wd}_log', SOFT)
    if wd == 'spruce':
        for i in range(4, H + 6): q = max(1, (H + 6 - i) * .55 + (1.4 if i % 2 else 0)); b.disc(0, i, 0, q, lv, 'keep')
    else:
        for i in range(r.randint(4, 7)): b.ball(r.randint(-4, 4), H + r.randint(-2, 2), r.randint(-4, 4), r.uniform(2.6, 4.1), lv, 'keep')
    b.f(-R + 1, 0, -R + 1, R - 1, H - 2, R - 1, 'air'); b.f(0, 0, R - 1, 0, H - 2, R - 1, 'ladder[facing=north]')
    if R > 1: b.chest(-1, 0, -1, 'south', POOR); b.chest(1, 0, -1, 'south', RICH, block='barrel'); b.f(-1, 5, -1, 1, 5, 0, f'{wd}_planks'); b.chest(1, 6, -1, 'west'); b.s(-1, 6, 0, 'crafting_table'); b.s(-1, 6, -1, 'torch')
    else: b.chest(0, H - 2, 0, 'north', RICH, block='barrel')
    for _ in range(r.randint(2, 5)):
        a, c = r.choice([-1, 1]) * r.randint(5, 9), r.choice([-1, 1]) * r.randint(5, 9); b.f(a, -4, c, a, -1, c, 'dirt', SOFT); b.tree(a, c, wd if wd != 'dark_oak' else 'oak', r.randint(5, 7))
    return b.c


def boulder_stash(r, x, y, z):
    b = B(r, x, y, z); R = r.uniform(2.6, 4); b.f(-3, -3, -3, 3, -1, 3, 'dirt', SOFT); kinds = r.choice([['stone', 'andesite', 'cobblestone'], ['mossy_cobblestone', 'cobblestone', 'mossy_cobblestone'], ['stone', 'stone', 'granite'], ['stone', 'diorite', 'andesite']])
    b.ball(0, 0, 0, R, kinds[0]); b.ball(r.randint(-2, 2), 0, r.randint(-2, 2), R - .8, kinds[1])
    for _ in range(12): a = r.uniform(0, 6.3); b.s(round(math.cos(a) * (R - .5)), r.randint(0, 1), round(math.sin(a) * (R - .5)), kinds[2])
    b.f(-1, -2, -1, 1, 0, 1, 'air'); b.chest(-1, -2, -1, 'south', RICH, 8); b.chest(1, -2, -1, 'south', RICH, 5, 'barrel'); b.s(1, -2, 1, 'torch') if r.random() < .5 else None
    return b.c


def chopped_trees(r, x, y, z):
    b = B(r, x, y, z); wd = r.choice(['oak', 'birch', 'spruce', 'oak', 'jungle'])
    for _ in range(r.randint(3, 7)):
        a, c = r.randint(-9, 9), r.randint(-9, 9); h = r.randint(5, 7); b.f(a, -4, c, a, -1, c, 'dirt', SOFT); b.tree(a, c, wd, h, chop=min(h - 2, r.choice([2, 3, 3, 4])))
        if r.random() < .3: b.s(a, 0, c, f'{wd}_log')
        elif r.random() < .3: b.s(a, 0, c, f'{wd}_sapling')
    return b.c


def grave(r, x, y, z):
    b = B(r, x, y, z); b.f(-1, 0, -2, 1, 2, 2, 'air'); b.base(0, -2, 0, 2, 'dirt', 3); b.f(0, -1, 0, 0, -1, 1, r.choice(['podzol', 'coarse_dirt', 'gravel', 'mossy_cobblestone']))
    s = r.choice(['stone_brick', 'cobblestone', 'mossy_cobblestone']); b.s(0, 0, -1, r.choice([f'{s}_wall', f'{s}_stairs[facing=north]', 'mossy_cobblestone', 'chiseled_stone_bricks'])); b.s(0, 0, 1, r.choice(['poppy', 'cornflower', 'white_tulip', 'air', 'azure_bluet'])) if not b.c[-2].endswith(('gravel', 'cobblestone')) else None
    if r.random() < .6: b.sign(0, 0, 2 if r.random() < .5 else -2, 'oak', 'RIP', r.choice(['Biscuit', 'my horse', 'good dog', 'old friend']), rot=r.choice([0, 8]))
    return b.c


def portal_broken(r, x, y, z):
    b = B(r, x, y, z); w, h = portal_frame(b, gone=r.randint(3, 7)); b.f(0, 0, 0, w - 1, 0, 0, 'obsidian' if r.random() < .5 else 'dirt', SOFT); b.f(-1, -3, 0, w, -1, 0, 'dirt', SOFT)
    for _ in range(r.randint(0, 3)): b.s(r.randint(-2, 3), 0, r.choice([-1, 1]), 'obsidian')
    if r.random() < .4: b.s(0, 0, 1, 'cobblestone')
    return b.c


E, F, H = 'easy', 'fair', 'hard'
PLACES = {
    'cobble_highway': (E, 'A straight cobblestone road, 160 to 390 blocks long, with torches at its side.', cobble_highway),
    'obsidian_highway': (E, 'A wide obsidian highway, 180 to 396 blocks long, with low rails and some holes blown into it.', obsidian_highway),
    'castle': (E, 'A big stone castle with a wall, four corner towers and a keep.', castle),
    'modern_house': (E, 'A white modern house of concrete or quartz with big windows and a pool.', modern_house),
    'pixel_art': (E, 'An upright picture of coloured blocks, up to about 40 blocks tall.', pixel_art),
    'flat_map_art': (E, 'A flat picture of wool, concrete or carpet, 40 to 64 blocks wide, made to be put on a map.', flat_map_art),
    'mob_tower': (E, 'The classic dark box on a long shaft that drops monsters to their death.', mob_tower),
    'iron_farm': (E, 'A raised platform with villagers, water and lava that makes iron golems for iron.', iron_farm),
    'beacon_base': (E, 'A shining beacon on a pyramid of metal blocks.', beacon_base),
    'starter_house': (E, 'A wooden starter house with bed, chests and furnace, often with a little field.', starter_house),
    'wheat_farm': (E, 'Fields of crops in strips with water between them, mostly fenced in.', wheat_farm),
    'watch_tower': (E, 'A tall lookout tower with a ladder inside and a railing on top.', watch_tower),
    'griefed_base': (E, 'A base that was blown up: holes, half walls, craters and casts of lava and water.', griefed_base),
    'stone_bridge': (E, 'A stone or wooden bridge with railings over a dug stream.', stone_bridge),
    'dirt_hut': (F, 'A first-night hut of dirt with a door hole, a crafting table and a torch.', dirt_hut),
    'plank_shack': (F, 'A small shack of planks or logs with a flat roof that is sometimes unfinished.', plank_shack),
    'hill_hole': (F, 'A small room dug into a hillside, closed by a door with a torch beside it.', hill_hole),
    'nether_portal_lit': (F, 'A burning nether portal standing alone or on a small platform.', nether_portal_lit),
    'ice_road': (F, 'A road of ice for boats, 150 to 340 blocks long.', ice_road),
    'rail_line': (F, 'A single railway track on gravel, stone or planks, 150 to 360 blocks long.', rail_line),
    'cane_farm': (F, 'Rows of sugar cane along straight water channels.', cane_farm),
    'pumpkin_farm': (F, 'Rows of pumpkins or melons with their stems and water.', pumpkin_farm),
    'tree_farm': (F, 'Trees and saplings planted in a grid, with torches between them.', tree_farm),
    'animal_pen': (F, 'A fenced pen with a few farm animals and no crops.', animal_pen),
    'mine_entrance': (F, 'A stairway down into a mine with a wooden frame, torches and a sign.', mine_entrance),
    'abandoned_base': (F, 'An old house with holes in its roof and walls, cobwebs, vines and a dried-up field.', abandoned_base),
    'redstone_machine': (F, 'An open machine of pistons, observers, hoppers or furnaces.', redstone_machine),
    'cobble_pillar': (F, 'One to three single-block pillars that a player climbed, 9 to 46 blocks tall.', cobble_pillar),
    'lone_bed': (F, 'A single bed left in the open.', lone_bed),
    'sign_post': (F, 'A sign with a few words, sometimes with a torch on a post or a chest.', sign_post),
    'pets': (F, 'Tamed dogs, a cat or a horse that sit where their owner left them.', pets),
    'dirt_road': (H, 'A winding path of trodden earth, gravel or coarse dirt that follows the ground for 150 to 380 blocks.', dirt_road),
    'village_house': (H, 'A house built by a player in the style of the game\'s own villages, standing alone.', village_house),
    'cleared_flat': (H, 'A rectangle of land that was levelled and never built on.', cleared_flat),
    'dirt_pillar': (H, 'A single column of dirt, sand or gravel, 5 to 24 blocks tall.', dirt_pillar),
    'boat_on_shore': (H, 'An empty boat left at the edge of a small pond.', boat_on_shore),
    'crafting_leftover': (H, 'A lone crafting table, mostly with a furnace beside it.', crafting_leftover),
    'bunker_trapdoor': (H, 'An underground base 5 to 38 blocks down that shows only a wooden trapdoor.', bunker_trapdoor),
    'bunker_sealed': (H, 'An underground base 8 to 110 blocks down with nothing at all on the surface; nobody should notice it.', bunker_sealed),
    'buried_barrels': (H, 'One to four full chests or barrels in a pocket of earth 3 to 7 blocks down, with untouched ground above; nobody should notice it.', buried_barrels),
    'shulker_hole': (H, 'A single full shulker box in a hole one to three blocks deep, sometimes covered again.', shulker_hole),
    'ender_chest_hole': (H, 'An ender chest at the bottom of a hole one block wide.', ender_chest_hole),
    'hand_tunnel': (H, 'A narrow stairway down to a long tunnel dug by hand, whose only sign above is a small hole.', hand_tunnel),
    'tree_base': (H, 'A thick tree with a ladder and chests inside its hollow trunk, among a few ordinary trees.', tree_base),
    'boulder_stash': (H, 'A boulder of natural rock with chests in a hollow inside; nobody should notice it.', boulder_stash),
    'chopped_trees': (H, 'A few trees whose lower trunks were cut out, so that their tops hang in the air.', chopped_trees),
    'grave': (H, 'A tiny grave with a headstone, a flower and sometimes a sign.', grave),
    'portal_broken': (H, 'An unlit portal frame of obsidian with several blocks missing.', portal_broken),
}
