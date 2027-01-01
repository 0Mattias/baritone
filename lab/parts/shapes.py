"""Shapes that nobody had built here yet: a dome, a pyramid with a chamber in it, a round tower with a pointed roof, a bridge, a ship"""
import math

S, C, W, G, R = "stone_bricks", "cobblestone", "spruce_planks", "glass", "bricks"


def dome():
    "A hollow half sphere, 21 across, with a door and a ring of glass"
    B = {}; n = 10
    for x in range(-n, n + 1):
        for z in range(-n, n + 1):
            if math.hypot(x, z) <= n + .3: B[x + n, 0, z + n] = W
            for y in range(1, n + 2):
                d = math.sqrt(x * x + (y - 1) ** 2 + z * z)
                if n - 1.1 < d <= n + .3: B[x + n, y, z + n] = G if y == 6 else S
    for y in (1, 2):
        for z in (n - 1, n, n + 1):
            for x in range(3): B.pop((x, y, z), None)
    return B


def pyramid():
    "21 across, its shell two thick, a way in and nothing but air inside"
    B = {}; n = 21
    for y in range(11):
        for x in range(y, n - y):
            for z in range(y, n - y):
                if min(x - y, z - y, n - y - 1 - x, n - y - 1 - z) < 2 or y == 0: B[x, y, z] = S if y % 3 else R
    for x in range(5):
        for y in (1, 2): B.pop((x, y, n // 2), None)
    return B


def round_():
    "A round tower, 13 across and 18 up, with floors that have a hole, windows, a walk with battlements and a pointed roof"
    B = {}; r = 6; out = 7; at = lambda x, y, z, c: B.__setitem__((x + out, y, z + out), c)
    for x in range(-out, out + 1):
        for z in range(-out, out + 1):
            d = math.hypot(x, z)
            for y in range(19):
                if r - .6 < d <= r + .4: at(x, y, z, G if y % 6 in (2, 3) and y > 3 and 0 in (x, z) else S)
                elif d <= r - .6 and y % 6 == 0 and not (y and x in (2, 3) and z in (0, 1)): at(x, y, z, W)
            if r + .4 < d <= out + .4: at(x, 18, z, C); (x + z) % 2 or at(x, 19, z, S)
            for k in range(8):  # the roof
                if (e := r - .3 - .8 * k) >= 0 and e - 1.9 < d <= e or k == 7 and d == 0: at(x, 19 + k, z, R)
    for y in (1, 2): B.pop((out - r, y, out))
    return B


def bridge():
    "34 long and 5 wide, in an arch, with a wall on both sides and two piers"
    B = {}; n = 34
    for x in range(n):
        top = round(7 * math.sin(math.pi * (x + .5) / n))
        for z in range(5):
            B[x, top, z] = S
            if z in (0, 4): B[x, top + 1, z] = "cobblestone_wall"
            if x in (11, 22) and z in (1, 2, 3):
                for y in range(top): B[x, y, z] = C
    return B


def ship():
    "A hull that bulges, 27 long, with a deck, a cabin, a mast and a sail of wool"
    B = {}; n = 27
    for x in range(n):
        for y in range(6):
            half = round((2.2 + .6 * y) * math.sqrt(max(0, 1 - ((x - 12) / (11.5 + .4 * y)) ** 2)))
            for z in range(-half, half + 1):
                edge = abs(z) == half or y == 0
                if half > 0 and edge: B[x, y, z + 6] = "dark_oak_planks"
                elif half > 0 and y == 4: B[x, y, z + 6] = W
    for y in range(5, 17): B[12, y, 6] = "spruce_log[axis=y]"
    for y in range(9, 16):
        for z in range(1, 12):
            if z != 6: B[12, y, z] = "white_wool"
    for x in range(2, 7):
        for z in range(4, 9):
            for y in range(5, 9):
                if y == 8 or x in (2, 6) or z in (4, 8): B[x, y, z] = W
    for y in (5, 6): B.pop((6, y, 6))
    return B


SHAPES = {"dome": dome, "pyramid": pyramid, "round": round_, "bridge": bridge, "ship": ship}
