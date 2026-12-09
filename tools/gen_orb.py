#!/usr/bin/env python3
"""產生左下角血魔圓球的材質包圖片（紅＝生命、藍＝魔力）。

用法：python3 tools/gen_orb.py
輸出：resourcepack/ 底下的字型、圖片與 pack.mcmeta。
AI 美術分層（放在 art/orb/，檔名固定）：
  orb_frame.png        邊框，洋紅 #FF00FF 背景，中間開口也是洋紅（必要）
  orb_liquid_red.png   紅色液體，整張滿版（必要）
  orb_liquid_blue.png  藍色液體，整張滿版（選用；沒有就由紅色液體轉色相產生）
  orb_inner.png        空杯內底，整張滿版（選用）
  orb_gloss.png        玻璃高光，純黑背景（選用）
邊框與紅色液體都在時，改用這些圖組合出 25 格；缺任何一個就退回程式自己畫的版本。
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
ART = os.environ.get("ORB_ART_DIR") or os.path.join(os.path.dirname(__file__), "..", "art", "orb")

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


# ---------------------------------------------------------------- AI 分層組合
def _load(name, key_magenta=False):
    path = os.path.join(ART, name)
    if not os.path.exists(path):
        return None
    im = Image.open(path).convert("RGB").resize((N, N), Image.LANCZOS)
    a = np.asarray(im).astype(np.float32)
    if not key_magenta:
        return a
    # 洋紅去背：離 #FF00FF 越近越透明，並壓掉邊緣的洋紅色偏
    d = np.sqrt((a[..., 0] - 255) ** 2 + a[..., 1] ** 2 + (a[..., 2] - 255) ** 2)
    alpha = np.clip((d - 70) / 90.0, 0, 1)
    spill = np.clip((np.minimum(a[..., 0], a[..., 2]) - a[..., 1]) / 255.0, 0, 1) * (1 - alpha)
    a[..., 0] = a[..., 0] - spill * (a[..., 0] - a[..., 1])
    a[..., 2] = a[..., 2] - spill * (a[..., 2] - a[..., 1])
    return np.dstack([a, alpha * 255])


def _blue_from_red(red):
    """把紅色液體圖的色相轉到藍色（紅 0° → 約 220°），明暗與紋理不變。"""
    im = Image.fromarray(np.clip(red, 0, 255).astype(np.uint8), "RGB").convert("HSV")
    h, sat, v = [np.asarray(c).astype(np.int32) for c in im.split()]
    h = (h + 156) % 256            # 220/360*256 ≈ 156
    out = Image.merge("HSV", [Image.fromarray(c.astype(np.uint8)) for c in (h, sat, v)]).convert("RGB")
    return np.asarray(out).astype(np.float32)


class AiLayers:
    def __init__(self):
        self.frame = _load("orb_frame.png", True)
        self.red = _load("orb_liquid_red.png")
        self.blue = _load("orb_liquid_blue.png")
        if self.blue is None and self.red is not None:
            self.blue = _blue_from_red(self.red)   # 沒有藍色液體圖時，把紅色液體的色相轉成藍色
        self.inner = _load("orb_inner.png")
        self.gloss = _load("orb_gloss.png")
        self.ok = self.frame is not None and self.red is not None and self.blue is not None
        if not self.ok:
            return
        # 由邊框量出圓心與開口半徑（排除中間分隔條）：離中心最近的不透明像素
        opaque = self.frame[..., 3] > 200
        ys, xs = np.nonzero(opaque)
        self.cx = (xs.min() + xs.max()) / 2.0
        self.cy = (ys.min() + ys.max()) / 2.0
        far = np.abs(xx - self.cx) > 0.05 * N
        d = np.sqrt((xx - self.cx) ** 2 + (yy - self.cy) ** 2)
        self.r_in = float(d[opaque & far].min())
        if self.gloss is not None:
            self.gloss = self._fit_gloss(self.gloss)

    def _fit_gloss(self, g):
        """高光圖裡的圓通常比邊框開口大：量出圓的範圍，縮放並對齊到開口。"""
        ys, xs = np.nonzero(g.max(axis=2) > 28)
        if len(xs) == 0:
            return g
        gcx, gcy = (xs.min() + xs.max()) / 2.0, (ys.min() + ys.max()) / 2.0
        gr = max(xs.max() - xs.min(), ys.max() - ys.min()) / 2.0
        k = (self.r_in * 0.985) / gr          # 圖上 1 像素 → 輸出 k 像素
        im = Image.fromarray(g.clip(0, 255).astype(np.uint8), "RGB")
        # 輸出座標 (x,y) 對應原圖 ((x-cx)/k+gcx, (y-cy)/k+gcy)
        a = 1.0 / k
        out = im.transform((N, N), Image.AFFINE,
                           (a, 0, gcx - self.cx * a, 0, a, gcy - self.cy * a), Image.BICUBIC)
        return np.asarray(out).astype(np.float32)

    def render(self, hp, mp):
        cx, cy, r = self.cx, self.cy, self.r_in + 2 * SS   # 液體稍微塞到邊框底下，避免露縫
        d = np.sqrt((xx - cx) ** 2 + (yy - cy) ** 2)
        hole = smooth(r - d)
        out = np.zeros((N, N, 4), dtype=np.float32)

        def over(layer_rgb, mask):
            m = np.clip(mask, 0, 1)[..., None]
            out[..., :3] = out[..., :3] * (1 - m * 0) * (1 - m) + layer_rgb * m
            out[..., 3:] = np.maximum(out[..., 3:], 255 * m)

        base = self.inner if self.inner is not None else np.full((N, N, 3), (34, 34, 44), np.float32)
        over(base, hole * 0.92)
        y_top, y_bot = cy - r, cy + r
        for tex, frac, side, hi in ((self.red, hp, 0, (255, 190, 180)), (self.blue, mp, 1, (200, 230, 255))):
            if frac <= 0:
                continue
            half = (xx < cx + 0.5) if side == 0 else (xx >= cx + 0.5)
            ys = y_bot - frac * (y_bot - y_top)
            mask = half * hole * smooth(yy - ys)
            band = np.clip(1.0 - (yy - ys) / (4 * SS), 0, 1) * 0.55
            col = tex * (1 - band[..., None]) + np.array(hi, np.float32) * band[..., None]
            over(col, mask)
        if self.gloss is None:
            # 沒有 AI 高光圖時：左上一塊柔和的白色月牙，加右下一點淡青邊光
            hl = np.exp(-(((xx - (cx - 0.38 * r)) / (0.36 * r)) ** 2 + ((yy - (cy - 0.52 * r)) / (0.18 * r)) ** 2))
            rim = np.clip((d - 0.8 * r) / (0.2 * r), 0, 1) * ((xx - cx) + (yy - cy) > 0)
            gv = np.clip(hl * 0.22 + rim * 0.18, 0, 1)
            gloss = np.dstack([gv * 255, gv * 255, gv * 255 * 0.97 + 8]).astype(np.float32)
        else:
            gloss = self.gloss
        if True:
            g = gloss
            a = g.max(axis=2, keepdims=True) / 255.0 * hole[..., None]
            out[..., :3] = out[..., :3] * (1 - a) + g * a
            out[..., 3:] = np.maximum(out[..., 3:], 255 * a)
        # 邊框蓋在最上面
        fa = (self.frame[..., 3] / 255.0)[..., None]
        out[..., :3] = out[..., :3] * (1 - fa) + self.frame[..., :3] * fa
        out[..., 3:] = np.maximum(out[..., 3:], self.frame[..., 3:])
        img = Image.fromarray(np.clip(out, 0, 255).astype(np.uint8), "RGBA")
        return img.resize((SIZE, SIZE), Image.LANCZOS)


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
    layers = AiLayers()
    print("使用 AI 分層美術" if layers.ok else "沒有完整的 AI 分層圖，使用程式繪製版本")
    for i in range(LEVELS + 1):
        f = i / LEVELS
        full = layers.render(f, f) if layers.ok else render(f, f)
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
