#!/usr/bin/env python3
"""天賦樹／技能樹的整面背景（以箱子標題字型畫成，背包格也包進畫面裡）。

讀 src/main/resources/trees/<page>.json 的格子配置，輸出：
  resourcepack/assets/magicsurvival/textures/font/tree_<page>_<0..3>.png（2x2 切片，每片 176x222 像素）
  resourcepack/assets/magicsurvival/font/tree.json（字型：切片 U+E800 + 0x10*頁序 + 0..3；空白 U+E8F0..）
介面座標：箱子介面 176x222，標題原點在 (8,6)、基線在 y=13；格子 (x=7+18c, y=17+18r)。
貼圖 2 像素 = 1 介面像素，所以整面 352x444，每片 88x111 介面像素。
"""
import json, os, sys, math
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

HERE = os.path.dirname(__file__)
ROOT = os.path.join(HERE, "..")
sys.path.insert(0, HERE)
from gen_ui import load_lum  # noqa: E402

OUT = os.path.join(ROOT, "resourcepack", "assets", "magicsurvival")
LAYOUTS = os.path.join(ROOT, "src", "main", "resources", "trees")
PAGES = ["talent", "skill"]          # 頁序決定字元區段
S = 4                                # 繪圖超取樣倍率（最後縮到 2 像素＝1 介面像素）
W, H = 176 * S, 222 * S

BG_IN = np.array([22, 18, 32], float)
BG_OUT = np.array([9, 8, 14], float)
LINE = np.array([236, 214, 178], float)
GOLD = (214, 176, 96)
GOLD_DIM = (120, 98, 62)


def background():
    yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
    d = np.sqrt(((xx - W / 2) / (W / 2)) ** 2 + ((yy - H * 0.42) / (H / 2)) ** 2)
    t = np.clip(d, 0, 1.2)[..., None] / 1.2
    field = BG_IN * (1 - t) + BG_OUT * t
    lum = np.asarray(load_lum("frame.jpg").resize((W, H), Image.LANCZOS), np.float32) / 255.0
    a = np.clip(lum * 1.15, 0, 1)[..., None] ** 0.9
    rgb = field * (1 - a) + LINE * a
    return Image.fromarray(rgb.astype(np.uint8), "RGB").convert("RGBA")


def cell_xy(r, c):
    """row 0–5 箱子（y=17+18r）、6–8 背包三排（y=139+18(r-6)）、9 快捷欄（y=197）。"""
    y = 17 + 18 * r if r <= 5 else (139 + 18 * (r - 6) if r <= 8 else 197)
    return 7 + 18 * c, y


def center(r, c):
    x, y = cell_xy(r, c)
    return (x + 9) * S, (y + 9) * S


def glow_layer(draw_fn):
    layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    draw_fn(ImageDraw.Draw(layer))
    return layer


def draw_edges(img, nodes):  # noqa
    byid = {n["id"]: n for n in nodes}
    segs = []
    for n in nodes:
        p = byid.get(n.get("parent"))
        if not p:
            continue
        x0, y0 = center(p["row"], p["col"])
        x1, y1 = center(n["row"], n["col"])
        y0 += 9 * S - 1
        y1 -= 9 * S - 1
        ym = (y0 + y1) // 2 if n["row"] - p["row"] > 1 or x0 != x1 else (y0 + y1) // 2
        # 往下：父底 → 中線 → 橫移 → 子頂
        segs += [((x0, y0), (x0, ym)), ((x0, ym), (x1, ym)), ((x1, ym), (x1, y1))]

    def d(dr):
        for a, b in segs:
            dr.line([a, b], fill=GOLD + (150,), width=S * 2)
    glow = glow_layer(d).filter(ImageFilter.GaussianBlur(S * 1.6))
    img.alpha_composite(glow)
    dr = ImageDraw.Draw(img)
    for a, b in segs:
        dr.line([a, b], fill=GOLD_DIM + (255,), width=S)
    # 亮芯
    for a, b in segs:
        dr.line([a, b], fill=(240, 206, 140, 255), width=max(1, S // 2))


def octagon(x0, y0, size, cut):
    s = size
    return [(x0 + cut, y0), (x0 + s - cut, y0), (x0 + s, y0 + cut), (x0 + s, y0 + s - cut),
            (x0 + s - cut, y0 + s), (x0 + cut, y0 + s), (x0, y0 + s - cut), (x0, y0 + cut)]


def draw_round(img, r, c):
    x, y = cell_xy(r, c)
    box = [x * S + S, y * S + S, (x + 18) * S - S, (y + 18) * S - S]
    glow = glow_layer(lambda d: d.ellipse(box, outline=GOLD + (200,), width=S * 2))
    img.alpha_composite(glow.filter(ImageFilter.GaussianBlur(S * 1.6)))
    dr = ImageDraw.Draw(img)
    dr.ellipse(box, fill=(10, 9, 15, 255), outline=GOLD + (255,), width=max(2, S // 2 + 1))
    dr.ellipse([box[0] + 2 * S, box[1] + 2 * S, box[2] - 2 * S, box[3] - 2 * S], outline=GOLD_DIM + (255,), width=max(1, S // 3))


def draw_compass(img, r, c):
    cx, cy = center(r, c)
    R = 30 * S
    layer = glow_layer(lambda d: d.ellipse([cx - R, cy - R, cx + R, cy + R], outline=GOLD + (170,), width=S * 2))
    img.alpha_composite(layer.filter(ImageFilter.GaussianBlur(S * 1.8)))
    dr = ImageDraw.Draw(img)
    dr.ellipse([cx - R, cy - R, cx + R, cy + R], outline=GOLD_DIM + (255,), width=S)
    r2 = R - 3 * S
    dr.ellipse([cx - r2, cy - r2, cx + r2, cy + r2], outline=(70, 58, 40, 255), width=max(1, S // 2))
    for a in range(0, 360, 45):
        ca, sa = math.cos(math.radians(a)), math.sin(math.radians(a))
        dr.line([(cx + ca * (R - 3 * S), cy + sa * (R - 3 * S)), (cx + ca * (R + 2 * S), cy + sa * (R + 2 * S))], fill=GOLD + (255,), width=S)


def draw_plate(img, r, c, strong=False):
    x, y = cell_xy(r, c)
    x0, y0 = x * S, y * S
    size = 18 * S
    glow = glow_layer(lambda d: d.polygon(octagon(x0, y0, size, 4 * S), outline=GOLD + (220,), width=S * 2))
    img.alpha_composite(glow.filter(ImageFilter.GaussianBlur(S * (2.4 if strong else 1.6))))
    dr = ImageDraw.Draw(img)
    dr.polygon(octagon(x0, y0, size, 4 * S), fill=(10, 9, 15, 255), outline=GOLD + (255,), width=max(2, S // 2 + 1))
    inner = octagon(x0 + 2 * S, y0 + 2 * S, size - 4 * S, 3 * S)
    dr.polygon(inner, outline=GOLD_DIM + (255,), width=max(1, S // 3))
    if strong:
        for dx, dy in ((x0 + size // 2, y0 - S), (x0 + size // 2, y0 + size + S)):
            dr.polygon([(dx, dy - 2 * S), (dx + 2 * S, dy), (dx, dy + 2 * S), (dx - 2 * S, dy)], fill=GOLD + (255,))


def make_page(page):
    cfg = json.load(open(os.path.join(LAYOUTS, page + ".json"), encoding="utf-8"))
    img = background()
    draw_edges(img, cfg["nodes"])
    for n in cfg["nodes"]:
        draw_plate(img, n["row"], n["col"], strong=(n["id"] == "root"))
    for d in cfg.get("decor", []):
        if d["type"] == "compass":
            draw_compass(img, d["row"], d["col"])
    for n in cfg.get("footer", []):
        if n.get("style") == "round":
            draw_round(img, n["row"], n["col"])
        else:
            draw_plate(img, n["row"], n["col"])
    small = img.resize((176 * 2, 222 * 2), Image.LANCZOS)
    a = np.array(small)
    a[..., 3] = 255                                   # 整面不透明，避免字型裁掉空白邊使寬度不一致
    small = Image.fromarray(a, "RGBA")
    small.convert("RGB").save(os.path.join(ROOT, "art", "ui", "_preview_tree_%s.png" % page))
    return small


def main():
    font_dir = os.path.join(OUT, "textures", "font")
    os.makedirs(font_dir, exist_ok=True)
    providers = []
    for pi, page in enumerate(PAGES):
        if not os.path.exists(os.path.join(LAYOUTS, page + ".json")):
            continue
        im = make_page(page)
        base = 0xE800 + 0x10 * pi
        for i, (cx, cy) in enumerate([(0, 0), (1, 0), (0, 1), (1, 1)]):
            tile = im.crop((cx * 176, cy * 222, (cx + 1) * 176, (cy + 1) * 222))
            name = "tree_%s_%d.png" % (page, i)
            tile.save(os.path.join(font_dir, name))
            providers.append({"type": "bitmap", "file": "magicsurvival:font/" + name,
                              "ascent": 13 - (111 if cy else 0), "height": 111, "chars": [chr(base + i)]})
    # 每片前進 (int)(0.5+88)+1 = 89；接縫退 1、一排 177、標題文字起點退到 x=62
    providers.append({"type": "space", "advances": {chr(0xE8F0): -8, chr(0xE8F1): -1, chr(0xE8F2): -177, chr(0xE8F3): -115}})
    with open(os.path.join(OUT, "font", "tree.json"), "w", encoding="utf-8") as fh:
        json.dump({"providers": providers}, fh, ensure_ascii=False, indent=1)
    print("tree done")


if __name__ == "__main__":
    main()
