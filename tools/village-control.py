"""Draws the control center pictures of Snowy Village, on the skin's own big pixels: uv run --no-project --with pillow python tools/village-control.py"""
import os
from PIL import Image, ImageDraw
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../app/src/main/assets/skins/village/')
WOOD, DARK, LIGHT, GOLD, NIGHT, BLUE = '#8a4a2a', '#4a2418', '#b56a3a', '#ffd23b', '#11163e', '#1f2760'
def new(w, h): im = Image.new('RGBA', (w, h)); return im, ImageDraw.Draw(im)
def save(im, name): im.save(OUT + 'cc-' + name + '.png', optimize=True)
def snow(d, x0, x1, y, deep):
    for x in range(x0, x1 + 1):
        t = [2, 3, 3, 4, 4, 3, 3, 2, 2, 3, 4, 5, 5, 4, 3, 2][(x * 5 // 7) % 16] * deep // 4
        d.line((x, y - 3, x, y + t), fill='#ffffff'); d.point((x, y + t + 1), fill='#b9c6f2')

# the sign, with ropes long enough to swing below its place
ROPE = 34; w, h = 222, 246; X, Y = 2, ROPE; im, d = new(w + 5, ROPE + h + 1)
for x in (X + 30, X + w - 34): d.rectangle((x, 0, x + 3, Y), fill=DARK); d.rectangle((x + 1, 0, x + 1, Y), fill=LIGHT)
d.rectangle((X, Y, X + w, Y + h), fill=DARK); d.rectangle((X + 2, Y + 2, X + w - 2, Y + h - 2), fill=WOOD)
for y in range(Y + 2, Y + h - 2, 16):
    d.line((X + 2, y, X + w - 2, y), fill='#6d3820')
    for n in range(9): d.point((X + 8 + ((y * 7 + n * 37) % (w - 16)), y + 5 + n % 8), fill=LIGHT)
d.rectangle((X + 7, Y + 9, X + w - 7, Y + h - 7), fill=NIGHT, outline=DARK); snow(d, 0, X + w + 2, Y, 6)
for i, x in enumerate(range(X + 12, X + w - 8, 14)):
    y = Y + 11 + [0, 2, 3, 2][i % 4]; d.rectangle((x, y, x + 2, y + 3), fill=['#ff4a4a', GOLD, '#4ad8ff', '#5aff7a', '#ff6ae0'][i % 5]); d.point((x + 1, y - 1), fill='#2f6d3a')
save(im, 'sign')

# each stands 2 to the right of and 3 below the corner of its picture
for on in (False, True):
    end = '-on' if on else ''
    im, d = new(101, 35); d.rectangle((2, 3, 98, 32), fill=GOLD if on else DARK); d.rectangle((4, 5, 96, 30), fill=GOLD if on else BLUE)
    if on: d.rectangle((0, 1, 100, 34), outline='#ffffff')
    snow(d, 2, 98, 3, 3); save(im, 'key' + end)
    im, d = new(200, 31); d.rectangle((2, 3, 197, 28), fill=GOLD if on else BLUE, outline=GOLD if on else DARK)
    if on: d.rectangle((0, 1, 199, 30), outline='#ffffff')
    d.rectangle((7, 9, 16, 21), fill='#ff4a4a'); ribbon = '#fff3cf' if on else GOLD; d.rectangle((11, 9, 12, 21), fill=ribbon); d.rectangle((7, 13, 16, 14), fill=ribbon); save(im, 'note' + end)
    im, d = new(24, 25); d.rectangle((2, 3, 21, 22), fill=GOLD if on else BLUE, outline=GOLD if on else LIGHT)
    if on: d.rectangle((0, 1, 23, 24), outline='#ffffff')
    save(im, 'gear' + end)

ICONS = {'wifi':'''...######...
.##......##.
#...####...#
..##....##..
.....##.....
....####....
.....##.....''','bluetooth':'''.....#......
.....##.....
..#..#.#....
...#.#..#...
....###.....
....###.....
...#.#..#...
..#..#.#....
.....##.....
.....#......''','sleep':'''....###.....
..###.......
.###........
.###........
.####.......
.#####....#.
..########..
...######...''','sound':'''.....#...#..
...###.#..#.
######..#.#.
######..#.#.
######..#.#.
######..#.#.
...###.#..#.
.....#...#..''','inputs':'''############
#..........#
#....#.....#
#.######...#
#....#.....#
#..........#
############
...######...''','accessibility':'''.....##.....
.....##.....
.##########.
.....##.....
....####....
....#..#....
...##..##...
...#....#...''','off':'''.....##.....
..#..##..#..
.##..##..##.
##...##...##
##........##
##........##
.##......##.
..########..''','settings':'''....##....
.##.##.##.
.########.
..##..##..
###....###
###....###
..##..##..
.########.
.##.##.##.
....##....'''}
for name, art in ICONS.items():
    rows = art.split('\n'); im, d = new(12, 12)
    for j, row in enumerate(rows):
        for i, q in enumerate(row):
            if q == '#': d.point((i + (12 - len(row)) // 2, j + (12 - len(rows)) // 2), fill='#ffffff')
    save(im, name)
