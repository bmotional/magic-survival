#!/usr/bin/env python3
"""毒霧特效貼圖（材質包模型做的場地特效，取代原版藥水漩渦粒子）。

輸出（resourcepack/assets/magicsurvival/）：
  textures/item/fog_poison_puff{a,b}{1,2,3}.png  霧團（永遠面向鏡頭的一片），1→3 越來越淡，用來做消散
  textures/item/fog_poison_carpet{1,2}.png       貼地的霧毯（平放、慢慢旋轉），2 是消散用的淡版
  models/item/…、items/…                         對應的模型與物品定義
"""
import json
import os

import numpy as np
from PIL import Image

HERE = os.path.dirname(__file__)
OUT = os.path.join(HERE, "..", "resourcepack", "assets", "magicsurvival")

# 12/13 使用者定案：玩家的毒改梅紫（首領的毒、預警維持綠色）。偏紅的梅紫，跟召喚的藍紫、首領控制預警的亮紫分開。
SHADOW = np.array([48, 18, 44], np.float32)
BASE = np.array([132, 48, 122], np.float32)
LIGHT = np.array([222, 150, 210], np.float32)
FADES = (1.0, 0.62, 0.30)


def noise(n, seed, octaves=4, base=4):
    """分形值雜訊（0~1），用放大的隨機格子疊加。"""
    rng = np.random.default_rng(seed)
    acc = np.zeros((n, n), np.float32)
    amp, tot, g = 1.0, 0.0, base
    for _ in range(octaves):
        grid = rng.random((g, g)).astype(np.float32)
        img = Image.fromarray((grid * 255).astype(np.uint8)).resize((n, n), Image.BICUBIC)
        acc += amp * np.asarray(img, np.float32) / 255
        tot += amp
        amp *= 0.5
        g *= 2
    acc /= tot
    return (acc - acc.min()) / (acc.max() - acc.min() + 1e-6)


def shade(t):
    """t：0 暗 → 1 亮，暗梅 → 梅紫 → 粉紫。"""
    t = np.clip(t, 0, 1)[..., None]
    lo = SHADOW + (BASE - SHADOW) * np.clip(t * 2, 0, 1)
    return lo + (LIGHT - BASE) * np.clip(t * 2 - 1, 0, 1)


def puff(seed, n=64):
    """一團翻滾的霧：幾顆軟球疊成雲朵狀，邊緣被雜訊吃得不規則，朝左上受光、右下偏暗，看起來有體積。"""
    rng = np.random.default_rng(seed)
    yy, xx = np.mgrid[0:n, 0:n].astype(np.float32)
    x = (xx + 0.5) / n * 2 - 1
    y = (yy + 0.5) / n * 2 - 1
    lobes = [(0.0, 0.05, 0.40)] + [(np.cos(t) * 0.46, np.sin(t) * 0.36 + 0.04, 0.26 + 0.10 * rng.random())
                                    for t in np.linspace(0, np.pi * 2, 7)[:-1] + rng.random() * 6]

    def dens_at(ox, oy):
        acc = np.zeros((n, n), np.float32)
        for cx, cy, rad in lobes:
            acc += np.exp(-(((x + ox - cx) ** 2 + (y + oy - cy) ** 2) / (rad * rad)) * 1.6)
        return acc

    nz = noise(n, seed + 7, 4, 4)
    d0 = dens_at(0, 0) * (0.8 + 0.45 * (nz - 0.5))
    toward = dens_at(0.10, 0.10)                  # 往右下取樣：受光面比較「薄」
    body = np.clip((d0 - 0.22) / 0.8, 0, 1)
    fall = np.clip((0.98 - np.sqrt(x ** 2 + y ** 2)) / 0.25, 0, 1)
    a = np.clip(body ** 1.3 * (0.8 + 0.4 * (nz - 0.5)), 0, 1) * fall * 0.62
    light = np.clip(0.42 + 0.55 * (toward - dens_at(-0.10, -0.10)) + 0.25 * (nz - 0.5) + 0.12 * body, 0, 1)
    return shade(light), a


def carpet(seed, n=256):
    """貼地的霧毯：極座標扭轉的雜訊做出漩渦紋路，邊緣柔和淡出。"""
    yy, xx = np.mgrid[0:n, 0:n].astype(np.float32)
    x = (xx + 0.5) / n * 2 - 1
    y = (yy + 0.5) / n * 2 - 1
    r = np.sqrt(x ** 2 + y ** 2)
    th = np.arctan2(y, x) + 2.4 * r               # 越外圈扭得越多
    big = noise(n, seed, 5, 4)
    sx = ((np.cos(th) * r + 1) / 2 * (n - 1)).astype(int).clip(0, n - 1)
    sy = ((np.sin(th) * r + 1) / 2 * (n - 1)).astype(int).clip(0, n - 1)
    swirl = big[sy, sx]
    blot = noise(n, seed + 3, 4, 8)
    fall = np.clip((1.0 - r) / 0.35, 0, 1) ** 1.4   # 外圈 35% 柔和淡出
    a = np.clip(fall * (0.18 + 0.42 * swirl + 0.12 * (blot - 0.5)), 0, 0.6)
    light = np.clip(0.25 + 0.7 * swirl - 0.2 * r, 0, 1)
    return shade(light), a


def save(name, col, a):
    tex = os.path.join(OUT, "textures", "item")
    Image.fromarray(np.dstack([col, a * 255]).clip(0, 255).astype(np.uint8), "RGBA").save(os.path.join(tex, name + ".png"))
    model = {"textures": {"0": "magicsurvival:item/" + name, "particle": "magicsurvival:item/" + name},
             "elements": [{"from": [0, 0, 8], "to": [16, 16, 8],
                           "faces": {"north": {"uv": [0, 0, 16, 16], "texture": "#0"},
                                     "south": {"uv": [0, 0, 16, 16], "texture": "#0"}}}]}
    with open(os.path.join(OUT, "models", "item", name + ".json"), "w", encoding="utf-8") as fh:
        json.dump(model, fh, indent=1)
    with open(os.path.join(OUT, "items", name + ".json"), "w", encoding="utf-8") as fh:
        json.dump({"model": {"type": "minecraft:model", "model": "magicsurvival:item/" + name}}, fh, indent=1)


def main():
    for key, seed in (("a", 11), ("b", 29)):
        col, a = puff(seed)
        for i, f in enumerate(FADES, 1):
            save("fog_poison_puff%s%d" % (key, i), col, a * f)
    col, a = carpet(5)
    save("fog_poison_carpet1", col, a)
    save("fog_poison_carpet2", col, a * 0.45)
    print("fog done")


if __name__ == "__main__":
    main()
