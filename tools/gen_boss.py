#!/usr/bin/env python3
"""首領方塊模型產生器。
每隻首領＝一組方塊（cube）＋色塊貼圖，輸出：
  resourcepack/assets/magicsurvival/models/item/boss_<id>.json   （遊戲用，Java 方塊模型）
  resourcepack/assets/magicsurvival/items/boss_<id>.json
  resourcepack/assets/magicsurvival/textures/item/boss_<id>.png
  art/bosses/boss_<id>.bbmodel                                   （用 Blockbench 開啟精修）
  art/bosses/boss_<id>_preview.png                               （預覽圖）
座標用「方塊像素」：16 格＝1 個方塊；x、z 以 8 為中心，y 從 0（腳底）往上。
面向 −z（北）。遊戲模型限制每軸 −16～32，所以輸出時 y 會統一 −16。
"""
import base64
import io
import json
import math
import os
import random
import uuid

import numpy as np
from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.join(HERE, "..")
PACK = os.path.join(ROOT, "resourcepack", "assets", "magicsurvival")
ART = os.path.join(ROOT, "art", "bosses")
Y_OFF = -16
TILE = 16

# 每隻首領：顏色群組（名稱 → RGB）與方塊清單
# 方塊：(名稱, from, to, 群組[, (軸, 角度, 原點)])
BOSSES = {}

BOSSES["troll"] = dict(
    colors={
        "skin": (112, 134, 156), "skin_dark": (76, 94, 114), "cloth": (84, 66, 58),
        "ice": (176, 226, 245), "tusk": (230, 226, 210), "eye": (160, 240, 255),
        "wood": (112, 82, 52), "club_ice": (200, 238, 250),
    },
    parts=[
        ("leg_l", (2, 0, 5), (7.5, 13, 11), "skin_dark"), ("leg_r", (8.5, 0, 5), (14, 13, 11), "skin_dark"),
        ("foot_l", (1, 0, 3), (8, 3, 12), "skin"), ("foot_r", (8, 0, 3), (15, 3, 12), "skin"),
        ("hips", (1, 13, 4), (15, 23, 12), "cloth"), ("belly", (0, 23, 3), (16, 31, 13), "skin"),
        ("chest", (-3, 29, 1), (19, 41, 14), "skin"), ("hump", (3, 40, 5), (13, 44, 13), "skin_dark"),
        ("head", (4.5, 35, -6), (11.5, 43, 2), "skin"), ("jaw", (5, 34, -8), (11, 37, -3), "skin_dark"),
        ("tusk_l", (4.5, 35, -8.5), (6, 40, -7), "tusk"), ("tusk_r", (10, 35, -8.5), (11.5, 40, -7), "tusk"),
        ("eye_l", (5.5, 40, -6.4), (7, 41.5, -6), "eye"), ("eye_r", (9, 40, -6.4), (10.5, 41.5, -6), "eye"),
        ("arm_l_up", (-9, 30, 3), (-3, 42, 11), "skin"), ("arm_l_low", (-11, 14, 1), (-4, 31, 10), "skin_dark"),
        ("fist_l", (-12, 10, 0), (-3, 17, 11), "skin"),
        ("arm_r_up", (19, 30, 3), (25, 42, 11), "skin"), ("arm_r_low", (20, 14, 1), (27, 31, 10), "skin_dark"),
        ("fist_r", (19, 10, 0), (28, 17, 11), "skin"),
        ("club_handle", (22.5, 12, 3), (26.5, 34, 7), "wood"), ("club_head", (20, 34, 0), (29, 46, 10), "wood"),
        ("club_ice", (21, 44, 2), (28, 48, 8), "club_ice"),
        ("spike_l", (-8, 42, 5), (-4, 48, 9), "ice"), ("spike_r", (20, 42, 5), (24, 48, 9), "ice"),
        ("spike_b", (6, 40, 12), (10, 48, 16), "ice"),
    ])

BOSSES["minotaur"] = dict(
    colors={
        "fur": (122, 78, 48), "fur_dark": (82, 52, 34), "skin": (168, 118, 84), "loin": (92, 40, 36),
        "horn": (232, 224, 200), "hoof": (44, 34, 30), "eye": (255, 60, 40), "gold": (230, 190, 70),
        "wood": (104, 76, 48), "stone": (126, 126, 132),
    },
    parts=[
        ("leg_l", (2, 3, 5), (7, 12, 11), "fur_dark"), ("leg_r", (9, 3, 5), (14, 12, 11), "fur_dark"),
        ("hoof_l", (2, 0, 4), (7, 3, 12), "hoof"), ("hoof_r", (9, 0, 4), (14, 3, 12), "hoof"),
        ("hips", (1, 12, 4), (15, 22, 12), "loin"), ("torso", (-1, 22, 2), (17, 40, 14), "fur"),
        ("chest", (1, 26, 0), (15, 38, 3), "skin"),
        ("sh_l", (-5, 34, 3), (0, 42, 13), "fur_dark"), ("sh_r", (16, 34, 3), (21, 42, 13), "fur_dark"),
        ("arm_l", (-7, 18, 3), (-1, 36, 11), "skin"), ("fist_l", (-8, 14, 2), (0, 20, 12), "skin"),
        ("arm_r", (17, 18, 3), (23, 36, 11), "skin"), ("fist_r", (16, 14, 2), (24, 20, 12), "skin"),
        ("neck", (5, 38, 4), (11, 42, 12), "fur"), ("head", (3.5, 38, -5), (12.5, 47, 4), "fur"),
        ("snout", (5, 38, -9), (11, 43, -5), "skin"), ("ring", (7, 38.5, -9.4), (9, 39.5, -9), "gold"),
        ("eye_l", (4.5, 43, -5.4), (6.5, 44.5, -5), "eye"), ("eye_r", (9.5, 43, -5.4), (11.5, 44.5, -5), "eye"),
        ("horn_l", (1.5, 43, 0), (4, 46, 3), "horn"), ("horn_l2", (-2, 45, 0.5), (1.5, 48, 2.5), "horn"),
        ("horn_r", (12, 43, 0), (14.5, 46, 3), "horn"), ("horn_r2", (14.5, 45, 0.5), (18, 48, 2.5), "horn"),
        ("haft", (21, 6, 3), (24, 40, 6), "wood"), ("axe", (20, 34, -6), (25, 44, 15), "stone"),
    ])


def tile_image(rgb, seed):
    """一個色塊：底色加細緻雜訊，邊緣略暗，看起來比純色有質感。"""
    rnd = random.Random(seed)
    img = Image.new("RGB", (TILE, TILE))
    px = img.load()
    for y in range(TILE):
        for x in range(TILE):
            n = rnd.randint(-10, 10)
            edge = 0.86 if x in (0, TILE - 1) or y in (0, TILE - 1) else 1.0
            px[x, y] = tuple(max(0, min(255, int((c + n) * edge))) for c in rgb)
    return img


def atlas(colors):
    names = list(colors)
    cols = 4
    rows = max(1, math.ceil(len(names) / cols))
    img = Image.new("RGBA", (cols * TILE, rows * TILE), (0, 0, 0, 0))
    where = {}
    for i, n in enumerate(names):
        tx, ty = i % cols, i // cols
        img.paste(tile_image(colors[n], i * 7 + 3), (tx * TILE, ty * TILE))
        where[n] = (tx * TILE, ty * TILE)
    return img, where


FACES = ["north", "east", "south", "west", "up", "down"]


def build(bid, spec):
    colors, parts = spec["colors"], spec["parts"]
    img, where = atlas(colors)
    W, H = img.size
    elems = []
    for p in parts:
        name, f, t, g = p[:4]
        rot = p[4] if len(p) > 4 else None
        u, v = where[g]
        uv = [u, v, u + TILE, v + TILE]                       # Blockbench 用像素
        guv = [u / W * 16, v / H * 16, (u + TILE) / W * 16, (v + TILE) / H * 16]   # 遊戲模型的 UV 是 0~16 的比例，不是像素
        e = {
            "name": name,
            "from": [f[0], f[1] + Y_OFF, f[2]], "to": [t[0], t[1] + Y_OFF, t[2]],
            "faces": {fc: {"uv": guv, "texture": "#0"} for fc in FACES},
            "bb_uv": uv,
        }
        if rot:
            e["rotation"] = {"angle": rot[1], "axis": rot[0], "origin": [rot[2][0], rot[2][1] + Y_OFF, rot[2][2]]}
        for c in e["from"] + e["to"]:
            assert -16 <= c <= 32, (bid, name, c)
        elems.append(e)
    model = {
        "texture_size": [W, H],
        "textures": {"0": f"magicsurvival:item/boss_{bid}", "particle": f"magicsurvival:item/boss_{bid}"},
        "elements": elems,
    }
    os.makedirs(os.path.join(PACK, "models", "item"), exist_ok=True)
    os.makedirs(os.path.join(PACK, "items"), exist_ok=True)
    os.makedirs(os.path.join(PACK, "textures", "item"), exist_ok=True)
    os.makedirs(ART, exist_ok=True)
    game = {**model, "elements": [{k: v for k, v in e.items() if k != "bb_uv"} for e in elems]}
    json.dump(game, open(os.path.join(PACK, "models", "item", f"boss_{bid}.json"), "w"), indent=1)
    json.dump({"model": {"type": "minecraft:model", "model": f"magicsurvival:item/boss_{bid}"}},
              open(os.path.join(PACK, "items", f"boss_{bid}.json"), "w"), indent=1)
    img.save(os.path.join(PACK, "textures", "item", f"boss_{bid}.png"))
    # Blockbench 專案檔
    buf = io.BytesIO()
    img.save(buf, "PNG")
    tex_uuid = str(uuid.uuid4())
    bb_el, order = [], []
    for e in elems:
        u_ = str(uuid.uuid4())
        order.append(u_)
        be = {"name": e["name"], "box_uv": False, "rescale": False, "locked": False, "light_emission": 0,
              "render_order": "default", "allow_mirror_modeling": True, "from": e["from"], "to": e["to"],
              "autouv": 0, "color": 0, "origin": e.get("rotation", {}).get("origin", [8, 8, 8]),
              "faces": {k: {"uv": e["bb_uv"], "texture": 0} for k in e["faces"]},
              "type": "cube", "uuid": u_}
        if "rotation" in e:
            r = e["rotation"]
            be["rotation"] = [r["angle"] if r["axis"] == "x" else 0, r["angle"] if r["axis"] == "y" else 0,
                              r["angle"] if r["axis"] == "z" else 0]
        bb_el.append(be)
    bb = {"meta": {"format_version": "4.10", "model_format": "java_block", "box_uv": False},
          "name": f"boss_{bid}", "parent": "", "ambientocclusion": True, "front_gui_light": False,
          "visible_box": [1, 1, 0], "resolution": {"width": W, "height": H},
          "elements": bb_el, "outliner": order,
          "textures": [{"path": "", "name": f"boss_{bid}.png", "folder": "", "namespace": "", "id": "0",
                        "particle": True, "render_mode": "default", "render_sides": "auto", "frame_time": 1,
                        "frame_order_type": "loop", "frame_order": "", "frame_interpolate": False, "visible": True,
                        "internal": True, "saved": False, "uuid": tex_uuid,
                        "source": "data:image/png;base64," + base64.b64encode(buf.getvalue()).decode()}]}
    json.dump(bb, open(os.path.join(ART, f"boss_{bid}.bbmodel"), "w"), ensure_ascii=False)
    preview(bid, elems, img)


def preview(bid, elems, img):
    """簡易預覽：兩個角度並排（正面偏左、背面偏右），平面著色。"""
    S = 6.4
    out = Image.new("RGB", (760, 560), (30, 32, 40))
    for k, yaw in enumerate((-35, 145)):
        d = ImageDraw.Draw(out)
        polys = []
        ya, pa = math.radians(yaw), math.radians(-18)
        for e in elems:
            f, t = e["from"], e["to"]
            xs, ys, zs = (f[0], t[0]), (f[1], t[1]), (f[2], t[2])
            u, v = e["bb_uv"][:2]
            col = img.getpixel((u + 8, v + 8))[:3]
            quads = {"north": [(0, 0, 0), (1, 0, 0), (1, 1, 0), (0, 1, 0)], "south": [(0, 0, 1), (1, 0, 1), (1, 1, 1), (0, 1, 1)],
                     "west": [(0, 0, 0), (0, 0, 1), (0, 1, 1), (0, 1, 0)], "east": [(1, 0, 0), (1, 0, 1), (1, 1, 1), (1, 1, 0)],
                     "up": [(0, 1, 0), (1, 1, 0), (1, 1, 1), (0, 1, 1)], "down": [(0, 0, 0), (1, 0, 0), (1, 0, 1), (0, 0, 1)]}
            norm = {"north": (0, 0, -1), "south": (0, 0, 1), "west": (-1, 0, 0), "east": (1, 0, 0), "up": (0, 1, 0), "down": (0, -1, 0)}
            for fc, q in quads.items():
                pts = []
                for a, b, c in q:
                    x = (xs[a] - 8); y = ys[b] - Y_OFF; z = (zs[c] - 8)
                    x2 = x * math.cos(ya) + z * math.sin(ya)
                    z2 = -x * math.sin(ya) + z * math.cos(ya)
                    y2 = y * math.cos(pa) - z2 * math.sin(pa)
                    z3 = y * math.sin(pa) + z2 * math.cos(pa)
                    pts.append((x2, y2, z3))
                n = norm[fc]
                nx = n[0] * math.cos(ya) + n[2] * math.sin(ya)
                nz = -n[0] * math.sin(ya) + n[2] * math.cos(ya)
                nz3 = n[1] * math.sin(pa) + nz * math.cos(pa)
                if nz3 > 0:      # 背向相機（相機在 +z 看向 -z）
                    continue
                light = 0.55 + 0.45 * max(0, n[1] * 0.8 + nx * -0.3 + nz3 * -0.6)
                polys.append((sum(p[2] for p in pts) / 4, pts, tuple(int(c * min(1.1, light)) for c in col)))
        polys.sort(key=lambda a: -a[0])
        for _, pts, c in polys:
            d.polygon([(190 + k * 380 + p[0] * S, 500 - p[1] * S) for p in pts], fill=c, outline=(0, 0, 0))
    out.save(os.path.join(ART, f"boss_{bid}_preview.png"))


if __name__ == "__main__":
    import sys
    for bid, spec in BOSSES.items():
        if len(sys.argv) > 1 and bid not in sys.argv[1:]:
            continue
        build(bid, spec)
        print("ok", bid, len(spec["parts"]), "cubes")
