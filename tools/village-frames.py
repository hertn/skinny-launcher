# Makes a snowy window frame smaller by taking strips out of its middle, where the snow line fits together again.
from PIL import Image
D = "app/src/main/assets/skins/village/"
def smaller(name, dx, dy, tall):
    im = Image.open(D + name).convert("RGBA"); w, h = im.size
    if h != tall: return print(name, "is already", im.size)
    col = lambda x: [im.getpixel((x, y)) for y in range(h)]
    x = min(range(14, w - 14 - dx, 2), key=lambda x: sum(a != b for a, b in zip(col(x), col(x + dx))) + sum(a != b for a, b in zip(col(x - 1), col(x + dx - 1))))
    y = h // 2 // 2 * 2; out = Image.new("RGBA", (w - dx, h - dy))
    for bx, sx, ww in ((0, 0, x), (x, x + dx, w - x - dx)):
        for by, sy, hh in ((0, 0, y), (y, y + dy, h - y - dy)): out.paste(im.crop((sx, sy, sx + ww, sy + hh)), (bx, by))
    out.save(D + name, optimize=True); print(name, out.size)
smaller("window.png", 8, 4, 56); smaller("window-on.png", 14, 8, 68)
