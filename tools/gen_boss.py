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


def mir(prefix_l, prefix_r, name, f, t, g):
    """左右對稱的一對方塊（x 以 8 為中心鏡射）。"""
    return [(f"{prefix_l}_{name}", f, t, g),
            (f"{prefix_r}_{name}", (16 - t[0], f[1], f[2]), (16 - f[0], t[1], t[2]), g)]


def mirp(p):
    return (16 - p[0], p[1], p[2])


def L(prefix, name, f, t, g):
    return mir(prefix + "L", prefix + "R", name, f, t, g)


def flat(*groups):
    out = []
    for g in groups:
        out.extend(g if isinstance(g, list) else [g])
    return out


# 骨架：部件名稱的前綴（legL_/legR_/armL_/armR_/head_/body_）決定它跟著哪一根骨頭動；pivot 是關節位置（模型像素）
BOSSES["troll"] = dict(
    colors={
        "skin": (112, 134, 156), "skin_dark": (76, 94, 114), "cloth": (84, 66, 58),
        "ice": (176, 226, 245), "tusk": (230, 226, 210), "eye": (160, 240, 255),
        "wood": (112, 82, 52), "club_ice": (200, 238, 250),
    },
    pivots={"legL": (4.75, 13, 8), "legR": (11.25, 13, 8), "armL": (-6, 41, 7), "armR": (22, 41, 7), "head": (8, 35, -1), "weapon": (24.5, 14, 5)},
    parts=flat(
        L("leg", "leg", (2, 0, 5), (7.5, 13, 11), "skin_dark"),
        L("leg", "foot", (1, 0, 3), (8, 3, 12), "skin"),
        L("leg", "toes", (1.5, 0, 2), (7.5, 2, 3), "skin_dark"),
        [("body_hips", (1, 13, 4), (15, 23, 12), "cloth"), ("body_belly", (0, 23, 3), (16, 31, 13), "skin"),
         ("body_belt", (0.5, 22.5, 2.5), (15.5, 24.5, 13.5), "wood"),
         ("body_chest", (-3, 29, 1), (19, 41, 14), "skin"), ("body_hump", (3, 40, 5), (13, 44, 13), "skin_dark"),
         ("body_neck_bones", (2, 38, 0.2), (14, 40, 1), "tusk"), ("body_skull", (7, 35, -0.4), (9, 38, 1), "tusk"),
         ("body_spike_b", (6, 40, 12), (10, 48, 16), "ice"), ("body_spike_b2", (10, 40, 11), (13, 46, 14), "ice"),
         ("body_spike_b3", (3, 40, 11), (6, 46, 14), "ice")],
        [("head_head", (4.5, 35, -6), (11.5, 43, 2), "skin"), ("head_jaw", (5, 34, -8), (11, 37, -3), "skin_dark"),
         ("head_brow", (4.5, 42, -6.8), (11.5, 43.6, -5), "skin_dark"), ("head_nose", (7, 38, -7.2), (9, 40, -6), "skin_dark"),
         ("head_tusk_l", (4.5, 35, -8.5), (6, 40, -7), "tusk"), ("head_tusk_r", (10, 35, -8.5), (11.5, 40, -7), "tusk"),
         ("head_eye_l", (5.5, 40, -6.4), (7, 41.5, -6), "eye"), ("head_eye_r", (9, 40, -6.4), (10.5, 41.5, -6), "eye"),
         ("head_ear_l", (3.2, 38, -2), (4.5, 41, 0.5), "skin"), ("head_ear_r", (11.5, 38, -2), (12.8, 41, 0.5), "skin")],
        L("arm", "up", (-9, 30, 3), (-3, 42, 11), "skin"),
        L("arm", "low", (-11, 14, 1), (-4, 31, 10), "skin_dark"),
        L("arm", "cuff", (-11.5, 26, 0.5), (-3.5, 28, 10.5), "cloth"),
        L("arm", "fist", (-12, 10, 0), (-3, 17, 11), "skin"),
        L("arm", "spike", (-8, 42, 5), (-4, 48, 9), "ice"),
        [("weapon_club_handle", (22.5, 12, 3), (26.5, 34, 7), "wood"), ("weapon_club_head", (20, 34, 0), (29, 46, 10), "wood"),
         ("weapon_club_ice", (21, 44, 2), (28, 48, 8), "club_ice"),
         ("weapon_club_spike1", (28.5, 36, 3), (31, 39, 7), "club_ice"), ("weapon_club_spike2", (18, 36, 3), (20.5, 39, 7), "club_ice")],
    ))

BOSSES["minotaur"] = dict(
    colors={
        "fur": (122, 78, 48), "fur_dark": (82, 52, 34), "skin": (168, 118, 84), "loin": (110, 36, 34),
        "horn": (232, 224, 200), "hoof": (44, 34, 30), "eye": (255, 60, 40), "gold": (230, 190, 70),
        "wood": (104, 76, 48), "stone": (126, 126, 132), "bronze": (170, 118, 56), "leather": (70, 48, 36),
        "steel": (205, 210, 222), "skin_dark": (128, 86, 60),
    },
    pivots={"legL": (5, 19, 8), "legR": (11, 19, 8), "armL": (-3.5, 39, 7), "armR": (19.5, 39, 7), "head": (8, 39, 2), "weapon": (21, 17, 7)},
    parts=flat(
        L("leg", "thigh", (2.5, 10, 4.5), (7.5, 19, 11.5), "fur_dark"),
        L("leg", "shin", (3, 4, 5.5), (7, 10, 10.5), "fur"),
        L("leg", "tuft", (2.5, 3, 5), (7.5, 5, 11), "fur_dark"),
        L("leg", "hoof_a", (2.5, 0, 3.5), (5, 3.5, 11.5), "hoof"),
        L("leg", "hoof_b", (5, 0, 3.5), (7.5, 3.5, 11.5), "hoof"),
        L("leg", "knee", (2, 9, 3.5), (8, 13, 5.5), "bronze"),
        [("body_hips", (1.5, 19, 4), (14.5, 24, 12), "loin"),
         ("body_belt", (1, 22, 3.5), (15, 25, 12.5), "leather"), ("body_buckle", (6, 22, 3), (10, 25, 3.5), "gold"),
         ("body_skull", (7.2, 23, 2.6), (8.8, 24.6, 3), "horn"),
         ("body_flap_f", (4.5, 12, 3), (11.5, 22, 3.8), "loin"), ("body_flap_b", (4.5, 12, 12.2), (11.5, 22, 13), "loin"),
         ("body_tail", (7.3, 10, 13.2), (8.7, 20, 14.8), "fur_dark"), ("body_tail_tuft", (6.8, 7, 13), (9.2, 11, 15.4), "fur"),
         ("body_core", (1, 25, 3), (15, 40, 13), "fur"),
         ("body_pec_l", (1.5, 32, 1.8), (7.7, 38, 3), "skin"), ("body_pec_r", (8.3, 32, 1.8), (14.5, 38, 3), "skin"),
         ("body_ab1", (5.5, 26, 2.4), (10.5, 28.6, 3), "skin_dark"), ("body_ab2", (5.5, 29, 2.4), (10.5, 31.6, 3), "skin_dark"),
         ("body_mane", (4, 32, 12.8), (12, 42, 15), "fur_dark"), ("body_mane2", (5.5, 40, 12), (10.5, 45, 14.5), "fur_dark"),
         ("body_neck", (5, 38, 4), (11, 43, 11), "fur"),
         ("body_collar", (4, 37.5, 3.5), (12, 39, 11.5), "bronze")],
        [("head_head", (3.5, 39, -5), (12.5, 48, 4), "fur"),
         ("head_snout", (5, 39, -10), (11, 44, -5), "skin"), ("head_jaw", (5.5, 38, -8), (10.5, 40, -4), "skin_dark"),
         ("head_nostril_l", (5.6, 41, -10.4), (6.9, 42.4, -10), "hoof"), ("head_nostril_r", (9.1, 41, -10.4), (10.4, 42.4, -10), "hoof"),
         ("head_ring", (7.2, 38.4, -10.6), (8.8, 40, -9.8), "gold"),
         ("head_eye_l", (4.5, 44, -5.4), (6.5, 45.5, -5), "eye"), ("head_eye_r", (9.5, 44, -5.4), (11.5, 45.5, -5), "eye"),
         ("head_brow_l", (4, 45.5, -5.6), (7, 46.8, -4.4), "fur_dark"), ("head_brow_r", (9, 45.5, -5.6), (12, 46.8, -4.4), "fur_dark"),
         ("head_ear_l", (1.2, 43, 0.5), (3.5, 45, 3), "fur_dark"), ("head_ear_r", (12.5, 43, 0.5), (14.8, 45, 3), "fur_dark"),
         ("head_horn_l1", (2, 45, -0.2), (4, 47.5, 2.8), "horn"), ("head_horn_l2", (-0.3, 46, 0.2), (2, 48, 2.4), "horn"),
         ("head_horn_l3", (-2.2, 44.5, 0.4), (-0.2, 47, 2.2), "horn"), ("head_horn_l4", (-3.2, 42.5, 0.7), (-1.4, 45, 2), "horn"),
         ("head_horn_r1", (12, 45, -0.2), (14, 47.5, 2.8), "horn"), ("head_horn_r2", (14, 46, 0.2), (16.3, 48, 2.4), "horn"),
         ("head_horn_r3", (16.2, 44.5, 0.4), (18.2, 47, 2.2), "horn"), ("head_horn_r4", (17.4, 42.5, 0.7), (19.2, 45, 2), "horn")],
        L("arm", "pauldron", (-5.5, 36, 2), (0.5, 42, 14), "fur_dark"),
        L("arm", "spike1", (-4.5, 42, 5.5), (-2.5, 47.5, 7.5), "horn"),
        L("arm", "spike2", (-6.5, 39, 10), (-4.5, 43, 12), "horn"),
        L("arm", "upper", (-6.5, 29, 3.5), (-1, 36.5, 11.5), "skin"),
        L("arm", "lower", (-7.5, 19, 3), (-1.5, 29, 11), "skin"),
        L("arm", "bracer", (-8, 21, 2.5), (-1, 26.5, 11.5), "bronze"),
        L("arm", "stud1", (-8.4, 22, 4.5), (-7.9, 23.6, 6), "gold"), L("arm", "stud2", (-8.4, 22, 8), (-7.9, 23.6, 9.5), "gold"),
        L("arm", "fist", (-8, 14, 2.5), (-1, 19.5, 11.5), "skin"),
        [("weapon_haft", (19.5, 1, 5.5), (22.5, 46, 8.5), "wood"), ("weapon_wrap", (19.2, 19, 5.2), (22.8, 24, 8.8), "leather"),
         ("weapon_blade_f", (20, 34, -6), (22, 46, 5.5), "stone"), ("weapon_blade_b", (20, 34, 8.5), (22, 46, 20), "stone"),
         ("weapon_edge_f", (20.2, 35, -7.4), (21.8, 45, -6), "steel"), ("weapon_edge_b", (20.2, 35, 20), (21.8, 45, 21.4), "steel"),
         ("weapon_cap", (19.5, 45.5, 5.5), (22.5, 48, 8.5), "bronze"), ("weapon_butt", (19.5, 0, 5.5), (22.5, 2, 8.5), "bronze")],
    ))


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
    # 骨架：每根骨頭一個獨立模型，遊戲裡各自擺動
    bones = {}
    for e in game["elements"]:
        bones.setdefault(e["name"].split("_")[0], []).append(e)
    rig = []
    for bone, els in bones.items():
        m = {**game, "elements": els}
        json.dump(m, open(os.path.join(PACK, "models", "item", f"boss_{bid}_{bone.lower()}.json"), "w"), indent=1)
        json.dump({"model": {"type": "minecraft:model", "model": f"magicsurvival:item/boss_{bid}_{bone.lower()}"}},
                  open(os.path.join(PACK, "items", f"boss_{bid}_{bone.lower()}.json"), "w"), indent=1)
        pv = spec.get("pivots", {}).get(bone, (8, 8 - Y_OFF, 8))
        rig.append({"bone": bone, "pivot": [(pv[0] - 8) / 16, (pv[1] + Y_OFF - 8) / 16, (pv[2] - 8) / 16]})
    rd = os.path.join(ROOT, "src", "main", "resources", "bossrig")
    os.makedirs(rd, exist_ok=True)
    json.dump({"bones": rig}, open(os.path.join(rd, f"{bid}.json"), "w"), indent=1)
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
