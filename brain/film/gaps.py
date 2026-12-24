"""Draws the gap list as one picture: python3 film/gaps.py gaps.png. The words are short forms of `src/steps.rs`."""
import sys
from PIL import Image, ImageDraw, ImageFont
def f(size, bold=False): return ImageFont.truetype(f"/usr/share/fonts/opentype/inter/Inter-{'SemiBold' if bold else 'Regular'}.otf", size)
BG, INK, SOFT, GREEN, RED, GOLD, LINE = (15, 18, 22), (236, 239, 243), (150, 160, 172), (98, 201, 128), (240, 92, 84), (244, 190, 84), (40, 46, 55)
STEPS = [("Wood", ""), ("First pickaxe", "Craft"), ("Stone tools", "Craft"), ("Food", "Hit, cook"), ("Bed", "Hit, craft, lie down"), ("Iron", "Smelt"), ("Iron gear", "Craft, put it on"),
         ("Water", "Fill a bucket"), ("Diamonds", ""), ("Obsidian", "Pour water"), ("Nether portal", "Light it"), ("Diamond gear", "Craft, put it on"), ("Into the Nether", ""),
         ("Blaze rods", "Fight"), ("Ender pearls", "Fight"), ("Eyes of ender", "Craft"), ("Packing", "Throw things away"), ("Stronghold", "Throw an eye"),
         ("End portal", "Put eyes in, step in"), ("Outer islands", None), ("End ship", "Notice it on the way"), ("Elytra", "Hit its frame")]
ADD = [("Baritone as it is", "Wood"), ("+ craft and smelt", "Stone pickaxe"), ("+ hit", "Iron"), ("+ eat and throw", "Iron armour"), ("+ use a thing on a block", "Ender pearls"),
       ("+ respawn", "Stronghold"), ("+ step into the End portal", "Elytra, in 77 of 100 worlds")]
W, H = 1600, 1130
im = Image.new("RGB", (W, H), BG); d = ImageDraw.Draw(im)
d.text((50, 36), "What Baritone can do today", font=f(38, 1), fill=INK)
d.text((50, 88), "On the way from nothing to an elytra. Read from its code, not tried in the game", font=f(21), fill=SOFT)
for i, (name, missing) in enumerate(STEPS):
    y = 146 + i * 43
    d.line((50, y - 6, 830, y - 6), fill=LINE)
    c = RED if missing else GREEN if missing == '' else GOLD
    d.ellipse((54, y + 7, 70, y + 23), fill=c)
    d.text((90, y), f"{i + 1}. {name}", font=f(23, 1), fill=INK)
    d.text((420, y + 1), missing or ("Has a command" if missing == "" else "Bridge there, untried"), font=f(22), fill=c)
x = 910
d.text((x, 140), "What each new skill would open up", font=f(28, 1), fill=INK)
d.text((x, 180), "How far half of the made-up runs get", font=f(21), fill=SOFT)
for i, (skill, far) in enumerate(ADD):
    y = 240 + i * 112
    if i: d.line((x + 11, y - 78, x + 11, y + 6), fill=SOFT, width=3)
    last = i == len(ADD) - 1
    d.ellipse((x, y + 8, x + 22, y + 30), fill=GREEN if last else SOFT)
    d.text((x + 46, y), skill, font=f(26, 1), fill=INK)
    d.text((x + 46, y + 36), far, font=f(23), fill=GREEN if last else SOFT)
d.text((x, 1050), "Also needed: a bot that reports hunger, mobs and what it sees", font=f(20), fill=SOFT)
im.save(sys.argv[1])
