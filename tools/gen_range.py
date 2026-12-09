#!/usr/bin/env python3
"""技能範圍標示貼圖：地面發光圓盤與長方形（半透明、邊緣亮），用物品展示實體貼在地上。
輸出：textures/item/range_disc.png、range_box.png；models/item/range_*.json；items/range_*.json
"""
import json
import os

import numpy as np
from PIL import Image

HERE = os.path.dirname(__file__)
OUT = os.path.join(HERE, "..", "resourcepack", "assets", "magicsurvival")
N = 256
FILL = np.array([255, 120, 30], np.float32)
EDGE = np.array([255, 205, 130], np.float32)


def compose(d):
    """d：到邊緣的距離（0 在邊上，往內為正，單位 0~1）。內部淡淡填色，靠近邊緣漸亮，邊線最亮。"""
    inside = d >= 0
    glow = np.clip(1 - d / 0.22, 0, 1) ** 1.6          # 越靠近邊越亮
    a = np.where(inside, 0.20 + 0.32 * glow, 0.0)
    line = np.exp(-((d - 0.012) / 0.012) ** 2)          # 邊線
    a = np.clip(a + 0.85 * line * (d > -0.02), 0, 0.95)
    col = FILL[None, None, :] * (1 - line[..., None]) + EDGE[None, None, :] * line[..., None]
    return np.dstack([col, a * 255]).clip(0, 255).astype(np.uint8)


def main():
    yy, xx = np.mgrid[0:N, 0:N].astype(np.float32)
    cx = (xx + 0.5) / N * 2 - 1
    cy = (yy + 0.5) / N * 2 - 1
    r = np.sqrt(cx ** 2 + cy ** 2)
    disc = compose((0.985 - r) / 1.0)
    box = compose((0.97 - np.maximum(np.abs(cx), np.abs(cy))) / 1.0)
    tex = os.path.join(OUT, "textures", "item")
    for name, arr in (("range_disc", disc), ("range_box", box)):
        Image.fromarray(arr, "RGBA").save(os.path.join(tex, name + ".png"))
        model = {"textures": {"0": "magicsurvival:item/" + name, "particle": "magicsurvival:item/" + name},
                 "elements": [{"from": [0, 0, 8], "to": [16, 16, 8],
                               "faces": {"north": {"uv": [0, 0, 16, 16], "texture": "#0"},
                                         "south": {"uv": [0, 0, 16, 16], "texture": "#0"}}}]}
        with open(os.path.join(OUT, "models", "item", name + ".json"), "w", encoding="utf-8") as fh:
            json.dump(model, fh, indent=1)
        with open(os.path.join(OUT, "items", name + ".json"), "w", encoding="utf-8") as fh:
            json.dump({"model": {"type": "minecraft:model", "model": "magicsurvival:item/" + name}}, fh, indent=1)
    print("range done")


if __name__ == "__main__":
    main()
