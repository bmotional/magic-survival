#!/usr/bin/env python3
"""玩家技能範圍標示貼圖（白色柔光）：地面發光圓盤與長方形（半透明、邊緣亮），用物品展示實體貼在地上。
輸出：textures/item/range_disc.png、range_box.png；models/item/range_*.json；items/range_*.json
"""
import json
import os

import numpy as np
from PIL import Image

HERE = os.path.dirname(__file__)
OUT = os.path.join(HERE, "..", "resourcepack", "assets", "magicsurvival")
N = 256
# 玩家技能範圍（12/13 定案）：所有玩家技能共用白色柔光，敵人的紅、紫、黃綠、青與六個元素都不用白色。
FILL = np.array([236, 242, 255], np.float32)
EDGE = np.array([255, 255, 255], np.float32)
# 副本出口光柱維持原本的暖橘色（不是技能範圍）。
BEAM = np.array([255, 120, 30], np.float32)


def compose(d):
    """d：到邊緣的距離（0 在邊上，往內為正，單位 0~1）。內部淡淡填色，靠近邊緣漸亮，邊線最亮。"""
    inside = d >= 0
    glow = np.clip(1 - d / 0.22, 0, 1) ** 1.6          # 越靠近邊越亮
    a = np.where(inside, 0.20 + 0.32 * glow, 0.0)
    line = np.exp(-((d - 0.012) / 0.012) ** 2)          # 邊線
    a = np.clip(a + 0.85 * line * (d > -0.02), 0, 0.95)
    col = FILL[None, None, :] * (1 - line[..., None]) + EDGE[None, None, :] * line[..., None]
    return np.dstack([col, a * 255]).clip(0, 255).astype(np.uint8)


def compose_line(d):
    """只畫外框（寶石範圍預覽選「只畫外框」）：一條比實心版稍粗的亮邊，內側一點點柔光，中間全透明。"""
    line = np.exp(-((d - 0.014) / 0.014) ** 2)
    glow = np.where(d >= 0, np.clip(1 - d / 0.07, 0, 1) ** 2 * 0.25, 0.0)
    a = np.clip(0.95 * line * (d > -0.025) + glow, 0, 0.95)
    col = np.broadcast_to(EDGE[None, None, :], d.shape + (3,))
    return np.dstack([col, a * 255]).clip(0, 255).astype(np.uint8)


def make_beam(tex):
    """光柱貼圖：橫向中心最亮、邊緣淡出，縱向頂端淡出；模型是十字交叉的兩片直立面。"""
    W, H = 128, 256
    yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
    x = (xx + 0.5) / W * 2 - 1
    y = (yy + 0.5) / H                                   # 0 頂 → 1 底
    prof = np.exp(-(x / 0.42) ** 2) * 0.85 + np.exp(-(x / 0.12) ** 2) * 0.9
    fade = np.clip(y / 0.55, 0, 1) ** 1.3 * np.clip((1 - y) / 0.04, 0, 1)   # 頂端長長淡出、底端貼地
    a = np.clip(prof * fade * 0.8, 0, 0.92)
    core = np.exp(-(x / 0.16) ** 2)[..., None]
    col = BEAM[None, None, :] * (1 - core) + np.array([255, 245, 210], np.float32)[None, None, :] * core
    Image.fromarray(np.dstack([col, a * 255]).clip(0, 255).astype(np.uint8), "RGBA").save(os.path.join(tex, "light_beam.png"))
    model = {"textures": {"0": "magicsurvival:item/light_beam", "particle": "magicsurvival:item/light_beam"},
             "elements": [
                 {"from": [0, 0, 8], "to": [16, 16, 8],
                  "faces": {"north": {"uv": [0, 0, 16, 16], "texture": "#0"}, "south": {"uv": [0, 0, 16, 16], "texture": "#0"}}},
                 {"from": [8, 0, 0], "to": [8, 16, 16],
                  "faces": {"east": {"uv": [0, 0, 16, 16], "texture": "#0"}, "west": {"uv": [0, 0, 16, 16], "texture": "#0"}}}]}
    with open(os.path.join(OUT, "models", "item", "light_beam.json"), "w", encoding="utf-8") as fh:
        json.dump(model, fh, indent=1)
    with open(os.path.join(OUT, "items", "light_beam.json"), "w", encoding="utf-8") as fh:
        json.dump({"model": {"type": "minecraft:model", "model": "magicsurvival:item/light_beam"}}, fh, indent=1)


def main():
    yy, xx = np.mgrid[0:N, 0:N].astype(np.float32)
    cx = (xx + 0.5) / N * 2 - 1
    cy = (yy + 0.5) / N * 2 - 1
    r = np.sqrt(cx ** 2 + cy ** 2)
    disc = compose((0.985 - r) / 1.0)
    box = compose((0.97 - np.maximum(np.abs(cx), np.abs(cy))) / 1.0)
    tex = os.path.join(OUT, "textures", "item")
    disc_line = compose_line((0.985 - r) / 1.0)
    box_line = compose_line((0.97 - np.maximum(np.abs(cx), np.abs(cy))) / 1.0)
    for name, arr in (("range_disc", disc), ("range_box", box), ("range_disc_line", disc_line), ("range_box_line", box_line)):
        Image.fromarray(arr, "RGBA").save(os.path.join(tex, name + ".png"))
        model = {"textures": {"0": "magicsurvival:item/" + name, "particle": "magicsurvival:item/" + name},
                 "elements": [{"from": [0, 0, 8], "to": [16, 16, 8],
                               "faces": {"north": {"uv": [0, 0, 16, 16], "texture": "#0"},
                                         "south": {"uv": [0, 0, 16, 16], "texture": "#0"}}}]}
        with open(os.path.join(OUT, "models", "item", name + ".json"), "w", encoding="utf-8") as fh:
            json.dump(model, fh, indent=1)
        with open(os.path.join(OUT, "items", name + ".json"), "w", encoding="utf-8") as fh:
            json.dump({"model": {"type": "minecraft:model", "model": "magicsurvival:item/" + name}}, fh, indent=1)
    make_beam(tex)
    print("range done")


if __name__ == "__main__":
    main()
