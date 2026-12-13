#!/usr/bin/env python3
"""火系技能實體特效貼圖（2026-12-13 技能手感改版的火系樣品）。

讓每個火系技能都有「看得到邊界的實體」，取代只有粒子的做法：
  fx_fire_orb            火球本體（面向鏡頭，亮核心＋橘色外焰）
  fx_fire_flash          命中閃光（面向鏡頭，白黃色星芒，只亮 2～3 tick）
  fx_fire_ring{1,2,3}    地面衝擊波環（平放；外緣＝傷害範圍邊緣），1→3 越來越淡
  fx_fire_scorch{1,2,3}  地面焦痕（平放；範圍＝傷害範圍，帶餘燼亮點），1→3 越來越淡
  fx_fire_column         火柱（十字交叉兩片，會閃動的動畫貼圖）
  fx_fire_patch          地面燃燒火焰（平放，會閃動，火焰衝刺的軌跡）
  fx_fire_meteor         隕石本體（立方體，熔岩裂紋）

只是外觀；範圍、傷害都在程式裡。產生：python3 tools/gen_fire.py
"""
import json
import os

import numpy as np
from PIL import Image

HERE = os.path.dirname(__file__)
OUT = os.path.join(HERE, "..", "resourcepack", "assets", "magicsurvival")

WHITE = np.array([255, 250, 228], np.float32)
YELLOW = np.array([255, 214, 92], np.float32)
ORANGE = np.array([255, 128, 30], np.float32)
RED = np.array([196, 48, 14], np.float32)
CHAR = np.array([34, 22, 18], np.float32)
FADES = (1.0, 0.58, 0.26)


def noise(n, seed, octaves=4, base=4, h=None):
    """分形值雜訊（0~1）。"""
    h = h or n
    rng = np.random.default_rng(seed)
    acc = np.zeros((h, n), np.float32)
    amp, tot, g = 1.0, 0.0, base
    for _ in range(octaves):
        grid = rng.random((g, g)).astype(np.float32)
        img = Image.fromarray((grid * 255).astype(np.uint8)).resize((n, h), Image.BICUBIC)
        acc += amp * np.asarray(img, np.float32) / 255
        tot += amp
        amp *= 0.5
        g *= 2
    acc /= tot
    return (acc - acc.min()) / (acc.max() - acc.min() + 1e-6)


def heat(t):
    """t：0 冷 → 1 熱。暗紅 → 橘 → 黃 → 白。"""
    t = np.clip(t, 0, 1)[..., None]
    c = RED + (ORANGE - RED) * np.clip(t * 3, 0, 1)
    c = c + (YELLOW - ORANGE) * np.clip(t * 3 - 1, 0, 1)
    return c + (WHITE - YELLOW) * np.clip(t * 3 - 2, 0, 1)


def grid(n):
    yy, xx = np.mgrid[0:n, 0:n].astype(np.float32)
    return (xx + 0.5) / n * 2 - 1, (yy + 0.5) / n * 2 - 1


# ---------------------------------------------------------------- 貼圖

def orb(n=64):
    x, y = grid(n)
    r = np.sqrt(x ** 2 + y ** 2)
    th = np.arctan2(y, x)
    nz = noise(n, 3, 4, 4)
    edge = 0.62 + 0.22 * np.sin(th * 5 + nz * 4) * (nz - 0.3)        # 外焰的不規則邊緣
    a = np.clip((edge - r) / 0.28, 0, 1)
    core = np.clip((0.42 - r) / 0.3, 0, 1)
    t = np.clip(core * 1.1 + a * 0.45 + 0.15 * (nz - 0.5), 0, 1)
    return heat(t), np.clip(a * 0.95 + core * 0.05, 0, 1)


def flash(n=64):
    x, y = grid(n)
    r = np.sqrt(x ** 2 + y ** 2)
    th = np.arctan2(y, x)
    rays = np.clip(np.cos(th * 4) ** 16 + np.cos(th * 4 + np.pi / 4) ** 24 * 0.6, 0, 1)
    glow = np.clip(1 - r, 0, 1) ** 2.2
    streak = np.clip(1 - r / 0.98, 0, 1) * rays
    a = np.clip(glow * 1.2 + streak * 0.8, 0, 1)
    t = np.clip(0.55 + 0.6 * glow, 0, 1)
    return heat(t), a


def ring(n=256):
    """衝擊波環：外緣最亮、往內淡出；外緣剛好在貼圖邊（＝傷害範圍邊緣）。"""
    x, y = grid(n)
    r = np.sqrt(x ** 2 + y ** 2)
    th = np.arctan2(y, x)
    nz = noise(n, 41, 4, 6)
    band = np.exp(-((r - 0.93) / 0.045) ** 2)                       # 亮環
    inner = np.clip((r - 0.35) / 0.58, 0, 1) ** 2 * 0.45             # 往內的熱浪
    streaks = np.clip(np.cos(th * 18 + nz * 6) * 0.5 + 0.5, 0, 1) ** 3 * inner
    a = np.clip(band + inner * 0.55 + streaks * 0.35, 0, 1) * (r < 0.995)
    t = np.clip(band * 0.72 + inner * 0.3 + 0.1 * (nz - 0.5), 0, 1)
    return heat(t), a


def scorch(n=256):
    """焦痕：焦黑的不規則圓，裡面有一點一點的餘燼；邊緣淡出。"""
    x, y = grid(n)
    r = np.sqrt(x ** 2 + y ** 2)
    th = np.arctan2(y, x)
    nz = noise(n, 7, 5, 4)
    fine = noise(n, 9, 4, 16)
    edge = 0.86 + 0.1 * (noise(n, 13, 3, 6) - 0.5)
    body = np.clip((edge - r) / 0.22, 0, 1)
    a = np.clip(body * (0.55 + 0.35 * nz), 0, 0.9)
    col = CHAR[None, None, :] * (0.7 + 0.6 * fine[..., None])
    # 餘燼：雜訊最亮的地方轉成發光的橘色點，越靠中心越多
    ember = np.clip((fine - 0.78) / 0.12, 0, 1) * np.clip(1.1 - r, 0, 1)
    cracks = np.clip(1 - np.abs(np.sin(th * 7 + nz * 9)) * 18, 0, 1) * np.clip((0.8 - r) / 0.6, 0, 1)
    glow = np.clip(ember + cracks * 0.7, 0, 1)[..., None]
    col = col * (1 - glow) + heat(np.clip(0.35 + glow[..., 0] * 0.5, 0, 1)) * glow
    return col, a


def flame_frames(n, frames, seed, shape):
    """會往上竄的火焰，多格動畫（每格 n×n，直向排）。shape(x, y) 給火焰的範圍遮罩。"""
    out_c, out_a = [], []
    for f in range(frames):
        x, y = grid(n)
        up = (1 - y) / 2                                              # 0 下 → 1 上
        nz = noise(n, seed + f * 17, 4, 4)
        tongues = noise(n, seed + 100 + f * 23, 3, 3)
        m = shape(x, y)
        lick = np.clip(1.15 - up * 1.2 + (tongues - 0.5) * 0.9, 0, 1)   # 越往上越稀，火舌高低不齊
        a = np.clip(m * lick * (0.6 + 0.6 * nz), 0, 1)
        t = np.clip(m * (1 - up) ** 1.5 * 0.62 + 0.28 * nz - 0.08, 0, 1)
        out_c.append(heat(t))
        out_a.append(a)
    return np.concatenate(out_c, 0), np.concatenate(out_a, 0)


def column_shape(x, y):
    return np.clip((0.95 - np.abs(x)) / 0.35, 0, 1) * np.clip((y + 1.0) / 0.1, 0, 1)


def patch_shape(x, y):
    r = np.sqrt(x ** 2 + y ** 2)
    return np.clip((0.92 - r) / 0.3, 0, 1)


def patch_frames(n, frames, seed):
    """平放的燃燒火焰：一圈圈往外翻的火光。"""
    out_c, out_a = [], []
    x, y = grid(n)
    r = np.sqrt(x ** 2 + y ** 2)
    th = np.arctan2(y, x)
    for f in range(frames):
        nz = noise(n, seed + f * 11, 4, 4)
        flick = noise(n, seed + 50 + f * 7, 3, 8)
        m = patch_shape(x, y)
        a = np.clip(m * (0.35 + 0.55 * nz + 0.2 * np.sin(th * 6 + f * 1.6) * flick), 0, 0.92)
        t = np.clip(0.08 + 0.45 * nz * (1 - r * 0.6) + 0.15 * flick, 0, 1)
        out_c.append(heat(t))
        out_a.append(a)
    return np.concatenate(out_c, 0), np.concatenate(out_a, 0)


def meteor_tex(n=32):
    """隕石表面：暗色岩石＋發光裂紋。"""
    nz = noise(n, 21, 4, 4)
    cr = noise(n, 23, 3, 4)
    rock = CHAR[None, None, :] * 1.4 + np.array([30, 18, 12], np.float32) * nz[..., None]
    crack = np.clip(1 - np.abs(cr - 0.5) * 26, 0, 1)
    col = rock * (1 - crack[..., None]) + heat(0.3 + 0.4 * crack) * crack[..., None]
    return col, np.ones((n, n), np.float32)


# ---------------------------------------------------------------- 輸出

def write_png(name, col, a):
    tex = os.path.join(OUT, "textures", "item")
    Image.fromarray(np.dstack([col, a * 255]).clip(0, 255).astype(np.uint8), "RGBA").save(os.path.join(tex, name + ".png"))


def write_anim(name, frametime):
    with open(os.path.join(OUT, "textures", "item", name + ".png.mcmeta"), "w", encoding="utf-8") as fh:
        json.dump({"animation": {"frametime": frametime, "interpolate": True}}, fh, indent=1)


def tex_refs(name):
    return {"0": "magicsurvival:item/" + name, "particle": "magicsurvival:item/" + name}


FULL = {"uv": [0, 0, 16, 16], "texture": "#0"}


def model_plane(name):
    return {"textures": tex_refs(name),
            "elements": [{"from": [0, 0, 8], "to": [16, 16, 8], "faces": {"north": FULL, "south": FULL}}]}


def model_cross(name):
    return {"textures": tex_refs(name),
            "elements": [{"from": [0, 0, 8], "to": [16, 16, 8], "faces": {"north": FULL, "south": FULL}},
                         {"from": [8, 0, 0], "to": [8, 16, 16], "faces": {"east": FULL, "west": FULL}}]}


def model_cube(name):
    faces = {k: FULL for k in ("north", "south", "east", "west", "up", "down")}
    return {"textures": tex_refs(name), "elements": [{"from": [0, 0, 0], "to": [16, 16, 16], "faces": faces}]}


def write_model(name, model):
    with open(os.path.join(OUT, "models", "item", name + ".json"), "w", encoding="utf-8") as fh:
        json.dump(model, fh, indent=1)
    with open(os.path.join(OUT, "items", name + ".json"), "w", encoding="utf-8") as fh:
        json.dump({"model": {"type": "minecraft:model", "model": "magicsurvival:item/" + name}}, fh, indent=1)


def main():
    col, a = orb()
    write_png("fx_fire_orb", col, a)
    write_model("fx_fire_orb", model_plane("fx_fire_orb"))

    col, a = flash()
    write_png("fx_fire_flash", col, a)
    write_model("fx_fire_flash", model_plane("fx_fire_flash"))

    col, a = ring()
    for i, f in enumerate(FADES, 1):
        write_png("fx_fire_ring%d" % i, col, a * f)
        write_model("fx_fire_ring%d" % i, model_plane("fx_fire_ring%d" % i))

    col, a = scorch()
    for i, f in enumerate(FADES, 1):
        write_png("fx_fire_scorch%d" % i, col, a * f)
        write_model("fx_fire_scorch%d" % i, model_plane("fx_fire_scorch%d" % i))

    col, a = flame_frames(64, 6, 31, column_shape)
    write_png("fx_fire_column", col, a)
    write_anim("fx_fire_column", 2)
    write_model("fx_fire_column", model_cross("fx_fire_column"))

    col, a = patch_frames(64, 6, 61)
    write_png("fx_fire_patch", col, a)
    write_anim("fx_fire_patch", 2)
    write_model("fx_fire_patch", model_plane("fx_fire_patch"))

    col, a = meteor_tex()
    write_png("fx_fire_meteor", col, a)
    write_model("fx_fire_meteor", model_cube("fx_fire_meteor"))
    print("fire fx done")


if __name__ == "__main__":
    main()
