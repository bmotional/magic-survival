#!/usr/bin/env python3
"""技能輪盤貼圖：art/wheel/wheel_normal.jpg（平常）與 wheel_lit.jpg（亮起），皆黑底白線。

輸出（遊戲內用標題文字顯示，字型 magicsurvival:wheel）：
  底圖 2x2 切片 U+E700..E703（左上、右上、左下、右下）
  選中扇區 2x2 切片 U+E710(上) / E720(右) / E730(下) / E740(左) 各 +0..+3；
  預亮（朝該方向轉了一點但還沒選中）U+E750 / E760 / E770 / E780
  空白 U+E7F1＝往回 1 像素（接縫），U+E7F2＝往回一整排
上排與下排用不同的 ascent 疊出 2x2，因為標題只有單行。
"""
import json
import os

import numpy as np
from PIL import Image, ImageFilter

HERE = os.path.dirname(__file__)
ART = os.path.join(HERE, "..", "art", "wheel")
OUT = os.path.join(HERE, "..", "resourcepack", "assets", "magicsurvival")
SIZE = 512          # 整張輪盤像素（2x2，每片 256）
TILE = SIZE // 2
TILE_H = 16         # 每片在標題座標的高度（標題放大 4 倍；整個輪盤約 128 個介面像素）
TOP_ASCENT = 13     # 讓整個輪盤的垂直中心落在畫面中心（推導見 WheelService 註解）
TINT = ((110, 18, 0), (255, 110, 30), (255, 238, 200))   # 火：暗、中、亮


def tinted(path, gain, thicken):
    lum = Image.open(path).convert("L").resize((SIZE, SIZE), Image.LANCZOS)
    if thicken:
        lum = lum.filter(ImageFilter.MaxFilter(3))
    t = np.clip(np.asarray(lum).astype(np.float32) / 255.0 * gain, 0, 1)
    lo, mid, hi = [np.array(c, np.float32) for c in TINT]
    u = t[..., None]
    col = np.where(u < 0.55, lo + (mid - lo) * (u / 0.55), mid + (hi - mid) * ((u - 0.55) / 0.45))
    alpha = np.clip((t - 0.05) / 0.95, 0, 1) * 255
    return np.dstack([col, alpha]).clip(0, 255).astype(np.uint8)


def wedge(sector):
    yy, xx = np.mgrid[0:SIZE, 0:SIZE].astype(np.float32)
    dx, dy = xx - SIZE / 2, yy - SIZE / 2
    if sector == 0:
        return (dy < 0) & (np.abs(dx) <= -dy)
    if sector == 1:
        return (dx > 0) & (np.abs(dy) <= dx)
    if sector == 2:
        return (dy > 0) & (np.abs(dx) <= dy)
    return (dx < 0) & (np.abs(dy) <= -dx)


def save_tiles(rgba, prefix, base_code, providers, font_dir):
    im = Image.fromarray(rgba, "RGBA")
    names = [(0, 0), (1, 0), (0, 1), (1, 1)]
    for i, (cx, cy) in enumerate(names):
        tile = np.array(im.crop((cx * TILE, cy * TILE, (cx + 1) * TILE, (cy + 1) * TILE)))
        # 左右邊各放一個幾乎看不見的點（alpha=1），避免遊戲把空白邊裁掉造成寬度不一致
        tile[TILE // 2, 0, 3] = max(tile[TILE // 2, 0, 3], 1)
        tile[TILE // 2, TILE - 1, 3] = max(tile[TILE // 2, TILE - 1, 3], 1)
        name = "%s_%d.png" % (prefix, i)
        Image.fromarray(tile, "RGBA").save(os.path.join(font_dir, name))
        providers.append({"type": "bitmap", "file": "magicsurvival:font/" + name,
                          "ascent": TOP_ASCENT - (TILE_H if cy else 0), "height": TILE_H,
                          "chars": [chr(base_code + i)]})


def main():
    font_dir = os.path.join(OUT, "textures", "font")
    os.makedirs(font_dir, exist_ok=True)
    os.makedirs(os.path.join(OUT, "font"), exist_ok=True)
    providers = []
    base = tinted(os.path.join(ART, "wheel_normal.jpg"), 0.95, True)
    save_tiles(base, "wheel_base", 0xE700, providers, font_dir)
    lit = tinted(os.path.join(ART, "wheel_lit.jpg"), 0.8, False)
    for s in range(4):
        m = wedge(s)
        part = lit.copy()
        part[~m, 3] = 0
        save_tiles(part, "wheel_sel%d" % s, 0xE710 + 0x10 * s, providers, font_dir)
        faint = part.copy()
        faint[..., 3] = (faint[..., 3].astype(np.float32) * 0.4).astype(np.uint8)
        save_tiles(faint, "wheel_hint%d" % s, 0xE750 + 0x10 * s, providers, font_dir)
    # 每片前進距離 = (int)(0.5 + 16) + 1 = 17；接縫退 1，一排 2 片＝32，換排退 32
    providers.append({"type": "space", "advances": {chr(0xE7F1): -1, chr(0xE7F2): -32}})
    with open(os.path.join(OUT, "font", "wheel.json"), "w", encoding="utf-8") as fh:
        json.dump({"providers": providers}, fh, ensure_ascii=False, indent=1)
    print("wheel done")


if __name__ == "__main__":
    main()
