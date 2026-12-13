#!/usr/bin/env python3
"""敵方預警標示貼圖（2026-12-13【草稿】）：依「來源 × 類型」分四種，都不用玩家技能的橘色。

  首領傷害 boss_dmg  ：紅，實線粗邊＋往內的鋸齒（像牙口）
  首領控制 boss_cc   ：紫，實線邊＋同心細環＋三道漩渦
  場地傷害 field_dmg ：黃綠，虛線邊＋外圈斜紋警示帶
  場地牽制 field_cc  ：青，點點邊＋滿地小泡泡

每種有四張：外框（disc/box，整段預警都在）與倒數填色（fill/fillbox，從小長到滿＝命中）。
輸出：textures/item/warn_*.png；models/item/warn_*.json；items/warn_*.json
"""
import json
import os

import numpy as np
from PIL import Image

HERE = os.path.dirname(__file__)
OUT = os.path.join(HERE, "..", "resourcepack", "assets", "magicsurvival")
N = 256

KINDS = {
    "boss_dmg": ((225, 25, 45), (255, 120, 120)),
    "boss_cc": ((165, 60, 255), (225, 170, 255)),
    "field_dmg": ((185, 255, 25), (240, 255, 160)),
    "field_cc": ((25, 210, 235), (175, 250, 255)),
}


def grid():
    yy, xx = np.mgrid[0:N, 0:N].astype(np.float32)
    x = (xx + 0.5) / N * 2 - 1
    y = (yy + 0.5) / N * 2 - 1
    return x, y


def band(d, at, w):
    return np.exp(-((d - at) / w) ** 2)


def frac(v):
    return v - np.floor(v)


def outline(kind, box):
    """回傳 (alpha, edge_mix)：alpha 0~1，edge_mix＝要用亮邊色的比例。"""
    x, y = grid()
    if box:
        d = 0.97 - np.maximum(np.abs(x), np.abs(y))
        # 沿周長的位置（給虛線、點點、鋸齒用）：上下邊用 x、左右邊用 y
        along = np.where(np.abs(x) > np.abs(y), y, x)
        per = (along + 1) / 2 * 6            # 每邊約 6 段
    else:
        r = np.sqrt(x ** 2 + y ** 2)
        d = 0.985 - r
        th = np.arctan2(y, x)
        per = (th / (2 * np.pi) + 0.5)
    inside = d >= 0
    a = np.where(inside, 0.10, 0.0)
    edge = np.zeros_like(a)
    if kind == "boss_dmg":
        line = band(d, 0.02, 0.018)
        teeth_n = 16 if not box else 1
        tri = 1 - np.abs(frac(per * teeth_n) - 0.5) * 2              # 0~1 三角波
        tooth = inside & (d < 0.13 * tri)
        a = np.where(tooth, 0.62, a)
        ring2 = band(d, 0.17, 0.008)
        a = np.maximum(a, 0.55 * ring2 * inside)
        a = np.maximum(a, 0.95 * line * (d > -0.03))
        edge = np.maximum(line, tooth * 0.35)
    elif kind == "boss_cc":
        line = band(d, 0.02, 0.014)
        a = np.maximum(a, 0.95 * line * (d > -0.03))
        for at in (0.24, 0.46, 0.68):
            a = np.maximum(a, 0.5 * band(d, at, 0.009) * inside)
        if not box:
            r = np.sqrt(x ** 2 + y ** 2)
            th = np.arctan2(y, x)
            sw = frac((th + r * 4.2) / (2 * np.pi / 3))
            arm = (np.abs(sw - 0.5) < 0.06) & inside & (r > 0.08)
            a = np.where(arm, np.maximum(a, 0.42), a)
            a = np.maximum(a, 0.8 * (r < 0.07))
        else:
            chev = (np.abs(frac(y * 3 + np.abs(x) * 1.2) - 0.5) < 0.06) & inside
            a = np.where(chev, np.maximum(a, 0.42), a)
        edge = line
    elif kind == "field_dmg":
        dash = frac(per * (12 if not box else 1.2)) < 0.62
        line = band(d, 0.02, 0.016) * dash
        a = np.maximum(a, 0.95 * line * (d > -0.03))
        stripe = (frac((x + y) * 5) < 0.5) & inside & (d > 0.05) & (d < 0.24)
        a = np.where(stripe, np.maximum(a, 0.5), a)
        a = np.where(inside & (d >= 0.24), 0.08, a)
        edge = line
    elif kind == "field_cc":
        dots = np.zeros_like(a)
        if box:
            for k in range(8):
                for s in (-1, 1):
                    cx = -0.85 + k * (1.7 / 7)
                    dots = np.maximum(dots, ((x - cx) ** 2 + (y - s * 0.93) ** 2 < 0.035 ** 2) * 1.0)
                    dots = np.maximum(dots, ((y - cx) ** 2 + (x - s * 0.93) ** 2 < 0.035 ** 2) * 1.0)
        else:
            for k in range(28):
                t = 2 * np.pi * k / 28
                dots = np.maximum(dots, ((x - 0.94 * np.cos(t)) ** 2 + (y - 0.94 * np.sin(t)) ** 2 < 0.034 ** 2) * 1.0)
        a = np.maximum(a, 0.95 * dots)
        # 滿地小泡泡（錯位網格）
        sp = 0.16
        gy = np.round(y / sp)
        gx = np.round((x - (gy % 2) * sp / 2) / sp)
        bx = gx * sp + (gy % 2) * sp / 2
        by = gy * sp
        bub = ((x - bx) ** 2 + (y - by) ** 2 < 0.022 ** 2) & inside & (d > 0.1)
        a = np.where(bub, np.maximum(a, 0.45), a)
        a = np.maximum(a, 0.35 * band(d, 0.0, 0.01) * inside)
        edge = dots
    return np.clip(a, 0, 0.95), np.clip(edge, 0, 1)


def fill(box):
    x, y = grid()
    d = (0.97 - np.maximum(np.abs(x), np.abs(y))) if box else (0.985 - np.sqrt(x ** 2 + y ** 2))
    inside = d >= 0
    a = np.where(inside, 0.30, 0.0)
    rim = band(d, 0.025, 0.02)
    a = np.maximum(a, 0.75 * rim * (d > -0.03))
    return np.clip(a, 0, 0.9), np.clip(rim, 0, 1)


def save(name, rgb, edge_rgb, a, edge, tex):
    col = np.array(rgb, np.float32)[None, None, :] * (1 - edge[..., None]) + np.array(edge_rgb, np.float32)[None, None, :] * edge[..., None]
    arr = np.dstack([col, a * 255]).clip(0, 255).astype(np.uint8)
    Image.fromarray(arr, "RGBA").save(os.path.join(tex, name + ".png"))
    model = {"textures": {"0": "magicsurvival:item/" + name, "particle": "magicsurvival:item/" + name},
             "elements": [{"from": [0, 0, 8], "to": [16, 16, 8],
                           "faces": {"north": {"uv": [0, 0, 16, 16], "texture": "#0"},
                                     "south": {"uv": [0, 0, 16, 16], "texture": "#0"}}}]}
    with open(os.path.join(OUT, "models", "item", name + ".json"), "w", encoding="utf-8") as fh:
        json.dump(model, fh, indent=1)
    with open(os.path.join(OUT, "items", name + ".json"), "w", encoding="utf-8") as fh:
        json.dump({"model": {"type": "minecraft:model", "model": "magicsurvival:item/" + name}}, fh, indent=1)


def main():
    tex = os.path.join(OUT, "textures", "item")
    for kind, (rgb, edge_rgb) in KINDS.items():
        for box in (False, True):
            a, e = outline(kind, box)
            save("warn_%s_%s" % (kind, "box" if box else "disc"), rgb, edge_rgb, a, e, tex)
            a, e = fill(box)
            save("warn_%s_%s" % (kind, "fillbox" if box else "fill"), rgb, edge_rgb, a, e, tex)
    print("warn done")


if __name__ == "__main__":
    main()
