#!/usr/bin/env python3
"""產生左下角血魔圓球的材質包圖片（紅＝生命、藍＝魔力）。

用法：python3 tools/gen_orb.py
輸出：resourcepack/ 底下的字型、圖片與 pack.mcmeta。
想換成自己畫的圖：保持檔名與尺寸（每張 60x120）直接覆蓋 assets/magicsurvival/textures/font/ 即可。
"""
import json
import os

import numpy as np
from PIL import Image

LEVELS = 24          # 0..24 共 25 格
ORB_H = 64           # 圓球在畫面上的高度（遊戲介面像素）。原 40，放大到 64
# 字型基準線在快捷欄上方 68 像素；要讓圓球底部離畫面底部約 10 像素：
# 頂端 = 螢幕高度 - 10 - ORB_H，基準線 = 螢幕高度 - 68，所以 ascent = 基準線 - 頂端 = ORB_H - 58
ASCENT = ORB_H - 58
SS = 4               # 超取樣倍率
SIZE = 120           # 完整圓球邊長（輸出像素）
N = SIZE * SS
OUT = os.path.join(os.path.dirname(__file__), "..", "resourcepack")
TEX = os.path.join(OUT, "assets", "magicsurvival", "textures", "font")
FONT = os.path.join(OUT, "assets", "magicsurvival", "font")

yy, xx = np.mgrid[0:N, 0:N].astype(np.float32)
cx = cy = (N - 1) / 2.0
dist = np.sqrt((xx - cx) ** 2 + (yy - cy) ** 2)
R_OUT = N / 2.0 - 1
R_IN = R_OUT - 10 * SS
EDGE = 1.2 * SS  # 抗鋸齒邊緣寬度


def smooth(d, edge=EDGE):
    return np.clip(d / edge, 0.0, 1.0)


def lerp(a, b, t):
    a = np.array(a, dtype=np.float32)
    b = np.array(b, dtype=np.float32)
    return a + (b - a) * t[..., None]


def render(hp, mp):
    img = np.zeros((N, N, 4), dtype=np.float32)

    # 玻璃底色（空的部分：深灰半透明）
    glass_alpha = smooth(R_IN - dist)
    t_v = np.clip((yy - (cy - R_IN)) / (2 * R_IN), 0, 1)
    glass = lerp((74, 74, 84), (40, 40, 48), t_v)
    img[..., :3] = glass
    img[..., 3] = 205 * glass_alpha

    # 液體
    for side, frac, top, bottom, hi in (
        (0, hp, (236, 70, 70), (112, 12, 24), (255, 170, 160)),
        (1, mp, (84, 150, 255), (18, 36, 140), (190, 225, 255)),
    ):
        half = (xx < cx + 0.5) if side == 0 else (xx >= cx + 0.5)
        y_top = cy - R_IN
        y_surface = (cy + R_IN) - frac * (2 * R_IN)
        liquid = half & (dist < R_IN) & (yy >= y_surface)
        if frac <= 0:
            continue
        depth = np.clip((yy - y_surface) / max(1.0, (cy + R_IN) - y_surface), 0, 1)
        col = lerp(top, bottom, depth)
        # 水平立體感：靠圓球中心較亮
        shade = 1.0 - 0.28 * np.clip(np.abs(xx - (cx - 0.25 * R_IN if side == 0 else cx + 0.25 * R_IN)) / R_IN, 0, 1)
        col = col * shade[..., None]
        # 液面亮帶
        band = np.clip(1.0 - (yy - y_surface) / (5 * SS), 0, 1) * 0.65
        col = col * (1 - band[..., None]) + np.array(hi, dtype=np.float32) * band[..., None]
        m = liquid.astype(np.float32) * glass_alpha
        for c in range(3):
            img[..., c] = img[..., c] * (1 - m) + col[..., c] * m
        img[..., 3] = np.maximum(img[..., 3], 255 * m)

    # 玻璃高光（左上）
    hl = np.exp(-(((xx - (cx - 0.38 * R_IN)) / (0.34 * R_IN)) ** 2 + ((yy - (cy - 0.55 * R_IN)) / (0.2 * R_IN)) ** 2))
    hl *= (dist < R_IN - 4 * SS)
    for c in range(3):
        img[..., c] = img[..., c] * (1 - 0.35 * hl) + 255 * 0.35 * hl
    img[..., 3] = np.maximum(img[..., 3], 90 * hl)

    # 金屬外框
    ring = smooth(R_OUT - dist) * smooth(dist - R_IN + EDGE)
    t = np.clip((xx + yy) / (2.0 * N), 0, 1)
    metal = lerp((168, 168, 178), (46, 46, 54), t)
    rim = np.clip((dist - (R_OUT - 3 * SS)) / (3 * SS), 0, 1)       # 外緣亮邊
    inner = np.clip(1 - (dist - R_IN) / (3 * SS), 0, 1)             # 內緣陰影
    metal = metal * (1 - 0.25 * inner[..., None]) + 255 * 0.18 * rim[..., None]
    # 鉚釘
    for k in range(8):
        ang = k * np.pi / 4 + np.pi / 8
        rx = cx + (R_OUT - 5 * SS) * np.cos(ang)
        ry = cy + (R_OUT - 5 * SS) * np.sin(ang)
        d = np.sqrt((xx - rx) ** 2 + (yy - ry) ** 2)
        rv = smooth(2.3 * SS - d)
        metal = metal * (1 - 0.7 * rv[..., None]) + np.array((215, 195, 120), dtype=np.float32) * 0.7 * rv[..., None]
    for c in range(3):
        img[..., c] = img[..., c] * (1 - ring) + metal[..., c] * ring
    img[..., 3] = np.maximum(img[..., 3], 255 * ring)

    # 中間金色分隔線
    strip = (np.abs(xx - cx) <= 1.6 * SS) & (dist <= R_OUT - EDGE)
    gold_t = np.clip(np.abs(xx - cx) / (1.6 * SS), 0, 1)
    gold = lerp((240, 208, 120), (140, 110, 50), gold_t)
    sm = strip.astype(np.float32)
    for c in range(3):
        img[..., c] = img[..., c] * (1 - sm) + gold[..., c] * sm
    img[..., 3] = np.maximum(img[..., 3], 255 * sm)

    out = Image.fromarray(np.clip(img, 0, 255).astype(np.uint8), "RGBA")
    return out.resize((SIZE, SIZE), Image.LANCZOS)


def make_cover():
    """材質包封面（只是縮圖，與遊戲內顯示無關）：紫藍漸層加簡單的魔法陣。"""
    import math
    from PIL import ImageDraw
    n = 256
    img = Image.new("RGB", (n, n))
    px = img.load()
    for y in range(n):
        for x in range(n):
            t = (x + y) / (2.0 * n)
            px[x, y] = (int(60 + (24 - 60) * t), int(24 + (40 - 24) * t), int(110 + (90 - 110) * t))
    d = ImageDraw.Draw(img)
    c = n // 2
    gold = (236, 206, 120)
    for r, w in ((112, 4), (96, 2)):
        d.ellipse((c - r, c - r, c + r, c + r), outline=gold, width=w)
    pts = [(c + 90 * math.cos(math.radians(a - 90)), c + 90 * math.sin(math.radians(a - 90))) for a in range(0, 360, 60)]
    d.polygon([pts[0], pts[2], pts[4]], outline=gold)
    d.polygon([pts[1], pts[3], pts[5]], outline=gold)
    d.ellipse((c - 14, c - 14, c + 14, c + 14), fill=gold)
    return img.resize((64, 64), Image.LANCZOS)


def main():
    os.makedirs(TEX, exist_ok=True)
    os.makedirs(FONT, exist_ok=True)
    providers = []
    for i in range(LEVELS + 1):
        f = i / LEVELS
        full = render(f, f)
        half = SIZE // 2
        left = full.crop((0, 0, half, SIZE))
        right = full.crop((half, 0, SIZE, SIZE))
        left.save(os.path.join(TEX, "hp_%02d.png" % i))
        right.save(os.path.join(TEX, "mp_%02d.png" % i))
        providers.append({"type": "bitmap", "file": "magicsurvival:font/hp_%02d.png" % i,
                          "ascent": ASCENT, "height": ORB_H, "chars": [chr(0xE100 + i)]})
        providers.append({"type": "bitmap", "file": "magicsurvival:font/mp_%02d.png" % i,
                          "ascent": ASCENT, "height": ORB_H, "chars": [chr(0xE200 + i)]})
    # 空白：E0F0 往回 1 像素（接縫），E0F1 把圓球推到快捷欄左邊
    # E0F0：兩半圓球之間往回 1 像素。E300 起：正向空白 1、2、4…512 像素，程式用二進位組合出任意水平位置
    adv = {chr(0xE0F0): -1}
    for k in range(10):
        adv[chr(0xE300 + k)] = 2 ** k
    providers.append({"type": "space", "advances": adv})
    with open(os.path.join(FONT, "hud.json"), "w", encoding="utf-8") as fh:
        json.dump({"providers": providers}, fh, ensure_ascii=False, indent=1)
    with open(os.path.join(OUT, "pack.mcmeta"), "w", encoding="utf-8") as fh:
        json.dump({"pack": {"min_format": 80, "max_format": 999,
                            "description": "魔法生存伺服器材質包"}}, fh, ensure_ascii=False, indent=1)
    make_cover().save(os.path.join(OUT, "pack.png"))
    print("done: %d levels" % (LEVELS + 1))


if __name__ == "__main__":
    main()
