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
        "fur": ((126, 80, 50), "fur"), "fur_dark": ((78, 50, 34), "fur"), "skin": ((176, 124, 90), "vein"),
        "skin_dark": ((132, 88, 62), "vein"), "loin": ((124, 34, 32), "plain"),
        "horn": ((236, 228, 204), "plain"), "hoof": ((40, 32, 28), "plain"), "eye": ((255, 70, 40), "plain"),
        "gold": ((236, 196, 76), "metal"), "wood": ((104, 76, 48), "metal"), "stone": ((122, 124, 132), "stone"),
        "bronze": ((176, 122, 58), "metal"), "leather": ((66, 44, 34), "fur"), "steel": ((210, 215, 228), "metal"),
        "meander": ((226, 184, 66), "meander"), "scar": ((196, 150, 128), "scar"),
    },
    pivots={"legL": (4.7, 19.5, 8), "legR": (11.3, 19.5, 8), "armL": (-4.3, 40, 7), "armR": (20.3, 40, 7),
            "head": (8, 39, 2), "weapon": (21, 17, 7)},
    parts=flat(
        # 腿：粗壯的大腿、護膝、分趾蹄
        L("leg", "thigh", (1.5, 10, 3.5), (7.8, 19.5, 12.5), "fur_dark"),
        L("leg", "thigh_fur", (1.1, 13, 4.5), (1.8, 19, 11.5), "fur"),
        L("leg", "shin", (2.2, 4, 5), (7.2, 10, 11), "fur"),
        L("leg", "knee", (1, 9, 3), (8, 13.5, 5.2), "bronze"),
        L("leg", "knee_spike", (3.6, 10.2, 1.8), (5.4, 12.4, 3), "horn"),
        L("leg", "anklet", (1.8, 5, 4.6), (7.6, 6.4, 11.4), "bronze"),
        L("leg", "tuft", (1.8, 3.4, 5), (7.8, 5, 11.5), "fur_dark"),
        L("leg", "hoof_a", (1.8, 0, 3), (4.8, 4, 12), "hoof"),
        L("leg", "hoof_b", (4.8, 0, 3), (7.8, 4, 12), "hoof"),
        [   # 軀幹：寬厚的胸膛、六塊腹肌、回紋腰帶、骷髏項鍊
            ("body_hips", (0.5, 19, 3.5), (15.5, 25, 12.5), "loin"),
            ("body_belt", (0, 23, 3), (16, 26, 13), "leather"),
            ("body_belt_m1", (0.6, 23.4, 2.6), (5.4, 25.6, 3), "meander"), ("body_belt_m2", (10.6, 23.4, 2.6), (15.4, 25.6, 3), "meander"),
            ("body_buckle", (5.5, 22.6, 2.4), (10.5, 26.4, 3), "gold"), ("body_gem", (7.2, 23.8, 2, ), (8.8, 25.2, 2.4), "eye"),
            ("body_flap_f", (4, 10, 2.6), (12, 22.6, 3.4), "loin"), ("body_flap_m", (4, 10, 2.2), (12, 12.4, 2.6), "meander"),
            ("body_flap_b", (4, 10, 12.2), (12, 22.6, 13), "loin"),
            ("body_tail", (7.2, 9, 13.2), (8.8, 20, 15), "fur_dark"), ("body_tail_tuft", (6.4, 5.5, 13), (9.6, 10, 16), "fur"),
            ("body_core", (-1, 25, 2.5), (17, 42, 13.5), "fur"),
            ("body_pec_l", (0, 33, 1), (7.9, 40.5, 2.6), "skin"), ("body_pec_r", (8.1, 33, 1), (16, 40.5, 2.6), "skin"),
            ("body_scar", (9.5, 33.4, 0.6), (13, 34.6, 1.1), "scar"),
            ("body_ab1", (4, 26, 1.8), (7.8, 28.6, 2.6), "skin_dark"), ("body_ab2", (8.2, 26, 1.8), (12, 28.6, 2.6), "skin_dark"),
            ("body_ab3", (4, 29, 1.8), (7.8, 31.6, 2.6), "skin_dark"), ("body_ab4", (8.2, 29, 1.8), (12, 31.6, 2.6), "skin_dark"),
            ("body_lat_l", (-2.2, 30, 4), (-0.6, 40, 12), "skin_dark"), ("body_lat_r", (16.6, 30, 4), (18.2, 40, 12), "skin_dark"),
            ("body_mane", (3, 30, 13.2), (13, 44, 16.5), "fur_dark"), ("body_mane2", (4.5, 41, 12), (11.5, 47, 15.5), "fur"),
            ("body_neck", (4, 39, 3.5), (12, 44, 12), "fur"),
            ("body_torc", (3.4, 38.4, 2.8), (12.6, 40.4, 12.6), "bronze"), ("body_torc_m", (5, 38.6, 2.4), (11, 40.2, 2.8), "meander"),
            ("body_chain", (4, 36.8, 1.1), (12, 37.8, 1.8), "steel"),
            ("body_skull", (7, 34.4, 0.2), (9, 37.4, 1.3), "horn"), ("body_skull_eye", (7.3, 35.6, 0), (8.7, 36.4, 0.3), "hoof"),
        ],
        [   # 頭：粗眉、獠牙、鼻環、五節彎角、戰紋
            ("head_head", (2.5, 38.5, -6), (13.5, 48, 4.5), "fur"),
            ("head_mane", (3, 38, 3), (13, 46, 7), "fur_dark"),
            ("head_snout", (4.5, 38.5, -11.5), (11.5, 44.5, -5.5), "skin"), ("head_bridge", (6, 44, -10), (10, 46.2, -5), "fur_dark"),
            ("head_jaw", (5, 36.8, -9.5), (11, 39.4, -4), "skin_dark"),
            ("head_fang_l", (5.4, 36, -9.2), (6.4, 38.6, -8.4), "horn"), ("head_fang_r", (9.6, 36, -9.2), (10.6, 38.6, -8.4), "horn"),
            ("head_nostril_l", (5.4, 40.4, -11.9), (6.9, 42, -11.4), "hoof"), ("head_nostril_r", (9.1, 40.4, -11.9), (10.6, 42, -11.4), "hoof"),
            ("head_ring_t", (7.3, 40.2, -12.2), (8.7, 41.2, -11.5), "gold"),
            ("head_ring_l", (6.6, 38, -12.2), (7.4, 40.6, -11.5), "gold"), ("head_ring_r", (8.6, 38, -12.2), (9.4, 40.6, -11.5), "gold"),
            ("head_ring_b", (7.3, 37.6, -12.2), (8.7, 38.4, -11.5), "gold"),
            ("head_sock_l", (3.8, 43.4, -6.3), (7.2, 46.2, -5.6), "hoof"), ("head_sock_r", (8.8, 43.4, -6.3), (12.2, 46.2, -5.6), "hoof"),
            ("head_eye_l", (4.6, 44, -6.8), (6.4, 45.5, -6.2), "eye"), ("head_eye_r", (9.6, 44, -6.8), (11.4, 45.5, -6.2), "eye"),
            ("head_brow_l", (3.4, 45.9, -6.8), (7.6, 47.6, -4.6), "fur_dark"), ("head_brow_r", (8.4, 45.9, -6.8), (12.6, 47.6, -4.6), "fur_dark"),
            ("head_paint_l", (2.2, 40.5, -4), (2.5, 43.5, 1.5), "loin"), ("head_paint_r", (13.5, 40.5, -4), (13.8, 43.5, 1.5), "loin"),
            ("head_ear_l", (0.4, 42.5, 0.5), (2.6, 45, 3.5), "fur_dark"), ("head_ear_r", (13.4, 42.5, 0.5), (15.6, 45, 3.5), "fur_dark"),
            ("head_horn_l1", (1.4, 44.5, -0.5), (3.8, 47.6, 3.5), "horn"), ("head_horn_l2", (-0.8, 45.4, 0), (1.5, 48, 3), "horn"),
            ("head_horn_l3", (-3.2, 44.4, 0.3), (-0.8, 47, 2.8), "horn"), ("head_horn_l4", (-5, 42.4, 0.6), (-3, 45.4, 2.5), "horn"),
            ("head_horn_l5", (-5.8, 40, 1), (-4.2, 43.2, 2.2), "horn"),
            ("head_horn_r1", (12.2, 44.5, -0.5), (14.6, 47.6, 3.5), "horn"), ("head_horn_r2", (14.5, 45.4, 0), (16.8, 48, 3), "horn"),
            ("head_horn_r3", (16.8, 44.4, 0.3), (19.2, 47, 2.8), "horn"), ("head_horn_r4", (19, 42.4, 0.6), (21, 45.4, 2.5), "horn"),
            ("head_horn_r5", (20.2, 40, 1), (21.8, 43.2, 2.2), "horn"),
        ],
        # 手臂：巨大的肩甲與尖刺、回紋護腕、粗壯前臂
        L("arm", "pauldron", (-7.5, 35.5, 1), (1, 43, 15), "fur_dark"),
        L("arm", "plate", (-7, 41.5, 2), (0, 43.5, 14), "bronze"),
        L("arm", "plate_m", (-6, 43.4, 4), (-1, 43.9, 12), "meander"),
        L("arm", "spike1", (-5.5, 43.5, 5), (-3, 48, 7.5), "horn"),
        L("arm", "spike2", (-8.5, 39, 9), (-6, 44, 11.5), "horn"),
        L("arm", "spike3", (-8.5, 37, 2.5), (-6, 41.5, 5), "horn"),
        L("arm", "upper", (-8, 28, 2.5), (-0.5, 37, 12.5), "skin"),
        L("arm", "bicep", (-9, 31, 4.5), (-8, 36, 10.5), "skin_dark"),
        L("arm", "lower", (-9, 18, 2), (-1.5, 28.5, 12), "skin"),
        L("arm", "bracer", (-9.7, 20, 1.5), (-0.8, 26.5, 12.5), "bronze"),
        L("arm", "bracer_m", (-9.95, 21.4, 3), (-9.7, 25, 10.5), "meander"),
        L("arm", "stud1", (-10.3, 26.6, 3.6), (-9.7, 27.6, 4.8), "gold"), L("arm", "stud2", (-10.3, 26.6, 9.2), (-9.7, 27.6, 10.4), "gold"),
        L("arm", "fist", (-9.5, 13, 2), (-0.5, 19.5, 12), "skin"),
        L("arm", "knuckle", (-9, 17.4, 0.6), (-1, 19.2, 2), "skin_dark"),
        # 武器：雙刃戰斧（拉布里斯），石刃鑲金紋
        [("weapon_haft", (19.5, 0, 5.5), (22.5, 48, 8.5), "wood"),
         ("weapon_wrap1", (19.2, 15, 5.2), (22.8, 20, 8.8), "leather"), ("weapon_wrap2", (19.2, 26, 5.2), (22.8, 30, 8.8), "leather"),
         ("weapon_blade_fa", (20, 33, -6), (22, 47, 5.5), "stone"), ("weapon_blade_fb", (20, 35, -9), (22, 45, -6), "stone"),
         ("weapon_edge_f", (20.2, 36, -10.4), (21.8, 44, -9), "steel"), ("weapon_inlay_f", (22, 36, -5), (22.4, 44, 3), "meander"),
         ("weapon_blade_ba", (20, 33, 8.5), (22, 47, 20), "stone"), ("weapon_blade_bb", (20, 35, 20), (22, 45, 23), "stone"),
         ("weapon_edge_b", (20.2, 36, 23), (21.8, 44, 24.4), "steel"), ("weapon_inlay_b", (22, 36, 11), (22.4, 44, 19), "meander"),
         ("weapon_boss", (19.4, 38, 5.4), (22.6, 42, 8.6), "gold"),
         ("weapon_butt", (19.3, 0, 5.3), (22.7, 3, 8.7), "bronze")],
    ))


BOSSES["harpy"] = dict(
    colors={
        "feather": ((150, 172, 204), "fur"), "feather_dark": ((66, 82, 118), "fur"), "feather_light": ((214, 224, 238), "fur"),
        "feather_mid": ((104, 126, 168), "fur"),
        "tip": ((246, 224, 96), "metal"), "skin": ((216, 172, 142), "vein"), "skin_dark": ((176, 132, 108), "vein"),
        "beak": ((232, 190, 60), "metal"), "eye": ((255, 244, 100), "plain"), "talon": ((52, 52, 62), "metal"),
        "gold": ((236, 196, 76), "metal"), "claw": ((226, 220, 200), "plain"), "cloth": ((70, 92, 150), "fur"),
    },
    pivots={"legL": (5.6, 24, 8.5), "legR": (10.4, 24, 8.5), "wingL": (2.6, 37, 8), "wingR": (13.4, 37, 8), "head": (8, 40, 7.5)},
    parts=flat(
        # 腿：羽毛厚大腿＋小腿＋三爪
        L("leg", "thigh", (3.4, 15, 5), (7.8, 25.5, 11.4), "feather"),
        L("leg", "thigh2", (3, 18, 5.6), (4, 24, 10.8), "feather_light"),
        L("leg", "shin", (4.8, 9, 6.8), (7.2, 15.6, 9.8), "skin_dark"),
        L("leg", "foot", (4, 7, 3.2), (7.8, 9.4, 9.8), "talon"),
        L("leg", "claw1", (4, 5.2, 1.4), (5.2, 7.4, 3.6), "claw"),
        L("leg", "claw2", (5.5, 5.2, 1.4), (6.6, 7.4, 3.6), "claw"),
        L("leg", "claw3", (6.9, 5.2, 1.4), (7.9, 7.4, 3.6), "claw"),
        L("leg", "heel", (4.6, 5.4, 9.6), (6.6, 8.8, 11.8), "claw"),
        [   # 身體：厚實的胸膛、多層羽毛胸口、金項圈、寬大尾羽
            ("body_pelvis", (3.2, 21.5, 5), (12.8, 28.5, 12.2), "cloth"),
            ("body_torso", (2.8, 27, 4.8), (13.2, 40.4, 12.6), "skin"),
            ("body_fluff", (2.2, 33, 3.4), (13.8, 40, 5.4), "feather_light"), ("body_fluff2", (3, 29.5, 3.8), (13, 34, 5.2), "feather"),
            ("body_fluff3", (3.6, 36.6, 2.6), (12.4, 40.6, 3.6), "feather_light"),
            ("body_side_l", (1.6, 30, 5.4), (2.9, 39, 11.8), "feather_mid"), ("body_side_r", (13.1, 30, 5.4), (14.4, 39, 11.8), "feather_mid"),
            ("body_back", (3.4, 27.6, 12.4), (12.6, 40, 14.2), "feather_dark"), ("body_back2", (4.6, 30, 14), (11.4, 38, 15.4), "feather_mid"),
            ("body_collar", (2.8, 39.4, 4.4), (13.2, 41.2, 12.8), "gold"), ("body_gem", (7, 36.4, 2.2), (9, 38.8, 3.2), "eye"),
            ("body_tail1", (6, 11, 12.4), (10, 26, 16.2), "feather"), ("body_tail2", (3.8, 14, 12.4), (6.2, 25, 15.4), "feather_dark"),
            ("body_tail3", (9.8, 14, 12.4), (12.2, 25, 15.4), "feather_dark"), ("body_tail4", (7, 17, 15.6), (9, 27, 17.6), "feather_light"),
            ("body_tail_tip", (6.6, 6.5, 12.8), (9.4, 12, 15.8), "tip"),
            ("body_belt", (3, 22, 4.8), (13, 24.2, 12.4), "gold"),
        ],
        [   # 頭：更大的猛禽頭、彎喙、厚羽冠
            ("head_head", (4.4, 39.8, 4), (11.6, 47.4, 11), "skin"),
            ("head_jaw", (5.2, 38.8, 3.4), (10.8, 40.6, 8), "skin_dark"),
            ("head_beak", (6.8, 41.2, 1.8), (9.2, 44.4, 4.2), "beak"), ("head_hook", (7, 39.8, 1.6), (9, 42, 3), "beak"),
            ("head_eye_l", (5, 43.4, 3.6), (6.8, 45, 4.4), "eye"), ("head_eye_r", (9.2, 43.4, 3.6), (11, 45, 4.4), "eye"),
            ("head_brow_l", (4.6, 45, 3.6), (7.4, 46.2, 4.8), "feather_dark"), ("head_brow_r", (8.6, 45, 3.6), (11.4, 46.2, 4.8), "feather_dark"),
            ("head_crest1", (5.4, 46, 6.4), (10.6, 48, 13.4), "feather_dark"), ("head_crest2", (6.2, 40, 10.6), (9.8, 47.4, 14.4), "feather"),
            ("head_crest3", (6.8, 46.6, 3.8), (9.2, 48, 8), "tip"),
            ("head_ear_l", (2.6, 42, 5.2), (4.6, 46.8, 9), "feather_light"), ("head_ear_r", (11.4, 42, 5.2), (13.4, 46.8, 9), "feather_light"),
        ],
        # 翅膀：厚實的翼根與前緣，羽片前後交錯疊成立體的翼面
        L("wing", "root", (-2, 33.4, 5), (4.4, 42, 11), "feather_dark"),
        L("wing", "lead", (-12, 38, 5.4), (-1, 41.4, 10.6), "feather_mid"),
        L("wing", "lead2", (-16, 32, 5.8), (-11, 41, 10.2), "feather_mid"),
        L("wing", "cover", (-7, 35.4, 4.6), (-0.4, 41.6, 11.4), "feather"),
        L("wing", "f1a", (-9, 30, 4.8), (-1.6, 38, 8.4), "feather"), L("wing", "f1b", (-8, 30.4, 7.6), (-1.4, 37.6, 11.2), "feather_mid"),
        L("wing", "f2a", (-14, 27, 4.8), (-8, 35, 8.4), "feather_light"), L("wing", "f2b", (-13, 27.6, 7.6), (-7.4, 34.6, 11.2), "feather"),
        L("wing", "f3a", (-16, 20, 5), (-11, 30, 8.4), "feather"), L("wing", "f3b", (-15.6, 20.6, 7.6), (-10.6, 29.4, 11), "feather_dark"),
        L("wing", "f4a", (-16, 12, 5.4), (-12.6, 22, 8.4), "feather_dark"), L("wing", "f4b", (-15.4, 12.6, 7.6), (-12, 21.4, 10.8), "feather_mid"),
        L("wing", "tip", (-15.6, 7.4, 6, ), (-13, 13.4, 10), "tip"),
        L("wing", "edge", (-11, 41.2, 5.2), (-2, 42.8, 10.8), "tip"),
    ))

# ---------------- 野外魔物（細緻度低於首領：約 25~45 個方塊）----------------
BOSSES["rockbeast"] = dict(
    colors={
        "rock": ((118, 112, 104), "stone"), "rock_dark": ((72, 68, 66), "stone"), "clay": ((150, 102, 70), "fur"),
        "crystal": ((255, 178, 62), "metal"), "bone": ((226, 218, 194), "plain"), "eye": ((255, 150, 40), "plain"),
        "moss": ((84, 112, 58), "fur"),
    },
    pivots={"legL": (4.5, 12, 14), "legR": (11.5, 12, 14), "armL": (4.5, 14, 4.5), "armR": (11.5, 14, 4.5), "head": (8, 16, 1)},
    parts=flat(
        L("leg", "thigh", (2.5, 5, 11), (6.5, 13, 17.5), "rock_dark"),
        L("leg", "shin", (3, 1, 13), (6, 5.5, 16.5), "clay"),
        L("leg", "foot", (2.2, 0, 12.2), (6.8, 1.8, 17.4), "rock"),
        L("arm", "up", (2.2, 7, 2), (6.8, 14.5, 7.4), "rock_dark"),
        L("arm", "plate", (1.6, 10, 1.6), (7.4, 14.8, 3.2), "rock"),
        L("arm", "low", (3, 1.6, 3), (6, 7.4, 6.4), "clay"),
        L("arm", "paw", (2.2, 0, 1.6), (6.8, 1.8, 7), "rock"),
        L("arm", "claw", (2.8, 0, 0.4), (6.2, 1, 1.8), "bone"),
        [   # 身體：厚重背甲、琥珀水晶、小棍棒尾
            ("body_core", (2, 10.5, 1), (14, 21, 19), "rock"),
            ("body_belly", (3, 8.6, 2), (13, 11, 18), "clay"),
            ("body_plate1", (3, 20.6, 2.5), (13, 23.2, 8), "rock_dark"),
            ("body_plate2", (3.4, 20.6, 8.6), (12.6, 23.6, 13.8), "rock_dark"),
            ("body_plate3", (3.8, 20.6, 14.4), (12.2, 22.6, 18.4), "rock_dark"),
            ("body_moss", (4, 23, 4), (9, 23.8, 11), "moss"),
            ("body_crystal1", (6.5, 23, 4.5), (9.5, 29, 7.5), "crystal"),
            ("body_crystal2", (3.6, 23, 10.4), (6.2, 27.4, 13), "crystal"),
            ("body_crystal3", (9.8, 23, 11.4), (12.4, 26.4, 14), "crystal"),
            ("body_tail", (6.8, 12, 19), (9.2, 16, 25), "rock_dark"),
            ("body_tailclub", (5.6, 10.6, 24.4), (10.4, 16.4, 29), "rock"),
        ],
        [   # 頭：方正的岩頭、雙角、琥珀冠
            ("head_head", (4, 12.5, -5), (12, 20.5, 3.4), "rock"),
            ("head_snout", (5.4, 12.2, -8.6), (10.6, 16.4, -4.6), "rock_dark"),
            ("head_jaw", (5.6, 10.4, -7.2), (10.4, 12.6, -2), "rock_dark"),
            ("head_brow", (3.8, 18.6, -5.4), (12.2, 20.4, -2.8), "rock_dark"),
            ("head_horn_l", (3.4, 19.4, -2.4), (5.6, 25, 0.4), "bone"), ("head_horn_r", (10.4, 19.4, -2.4), (12.6, 25, 0.4), "bone"),
            ("head_crest", (6.2, 20.4, -1.4), (9.8, 24, 4.2), "crystal"),
            ("head_eye_l", (4.8, 16.8, -5.4), (6.6, 18.2, -4.8), "eye"), ("head_eye_r", (9.4, 16.8, -5.4), (11.2, 18.2, -4.8), "eye"),
            ("head_tusk_l", (5.2, 11.6, -7.8), (6.2, 14.6, -6.8), "bone"), ("head_tusk_r", (9.8, 11.6, -7.8), (10.8, 14.6, -6.8), "bone"),
        ],
    ))

BOSSES["bogtoad"] = dict(
    colors={
        "skin": ((96, 122, 64), "vein"), "skin_dark": ((58, 78, 42), "vein"), "belly": ((176, 170, 104), "fur"),
        "venom": ((150, 255, 90), "plain"), "wart": ((136, 108, 70), "plain"), "eye": ((236, 220, 70), "plain"),
        "pupil": ((20, 22, 18), "plain"), "mouth": ((60, 30, 34), "plain"), "web": ((120, 142, 80), "plain"),
    },
    pivots={"legL": (3, 8, 13), "legR": (13, 8, 13), "armL": (3.5, 6, 4), "armR": (12.5, 6, 4), "head": (8, 8, 3)},
    parts=flat(
        L("leg", "thigh", (0.4, 2, 9.6), (4.6, 8.6, 16.4), "skin_dark"),
        L("leg", "shin", (-0.4, 1, 13), (3.4, 4, 19), "skin"),
        # 後腳蹼往前收在身側（腳趾跟臉同方向，像青蛙蹲著）
        L("leg", "foot", (-1.4, 0, 10.6), (3.6, 1.6, 17.2), "web"),
        L("leg", "toe1", (-1.4, 0, 8.2), (-0.4, 1.2, 11), "web"), L("leg", "toe2", (0.4, 0, 8), (1.4, 1.2, 11), "web"),
        L("leg", "toe3", (2.2, 0, 8.2), (3.2, 1.2, 11), "web"),
        L("arm", "up", (1.6, 2.4, 3), (4.8, 6.6, 6), "skin_dark"),
        L("arm", "hand", (0.6, 0, 1.8), (5, 2.4, 6.4), "web"),
        [   # 身體：寬扁的蟾身、背瘤、側面毒囊
            ("body_core", (1.5, 3.6, 3), (14.5, 12.4, 17), "skin"),
            ("body_belly", (2.5, 2.4, 3.6), (13.5, 4.4, 16.4), "belly"),
            ("body_ridge", (5, 12.2, 4), (11, 13.8, 15.4), "skin_dark"),
            ("body_wart1", (3, 12, 5), (5.2, 13.8, 7.2), "wart"), ("body_wart2", (10.8, 12, 7), (13, 13.8, 9.2), "wart"),
            ("body_wart3", (4, 12, 11), (6.2, 13.6, 13.2), "wart"), ("body_wart4", (9.6, 12, 12.6), (11.8, 13.6, 14.8), "wart"),
            ("body_sac_l", (-0.4, 5.4, 6.4), (1.8, 10.6, 12.6), "venom"), ("body_sac_r", (14.2, 5.4, 6.4), (16.4, 10.6, 12.6), "venom"),
            ("body_sac_back", (6.2, 12.2, 15.4), (9.8, 15.4, 17.6), "venom"),
        ],
        [   # 頭：寬嘴、突出的眼泡
            ("head_head", (3, 6.6, -4.4), (13, 13.4, 4.4), "skin"),
            ("head_mouth", (3.4, 6.6, -5.2), (12.6, 8.6, 3), "mouth"),
            ("head_lip", (3, 8.4, -5), (13, 9.6, 3.4), "skin_dark"),
            ("head_nostril_l", (6.2, 11, -4.8), (7.2, 12, -4.4), "pupil"), ("head_nostril_r", (8.8, 11, -4.8), (9.8, 12, -4.4), "pupil"),
            ("head_eyeb_l", (2.6, 12.8, -2.6), (6.2, 16.4, 1), "skin_dark"), ("head_eyeb_r", (9.8, 12.8, -2.6), (13.4, 16.4, 1), "skin_dark"),
            ("head_eye_l", (3, 13.6, -3.2), (5.8, 16.2, -1.6), "eye"), ("head_eye_r", (10.2, 13.6, -3.2), (13, 16.2, -1.6), "eye"),
            ("head_pupil_l", (3.8, 14.2, -3.6), (5, 15.6, -3), "pupil"), ("head_pupil_r", (11, 14.2, -3.6), (12.2, 15.6, -3), "pupil"),
            ("head_throat", (5, 5, -3), (11, 7, 2.6), "venom"),
        ],
    ))

def P(prefix, name, f, t, g):
    """同一根骨頭上的左右對稱一對（名稱 prefix_name_l / prefix_name_r）。"""
    return [(f"{prefix}_{name}_l", f, t, g), (f"{prefix}_{name}_r", (16 - t[0], f[1], f[2]), (16 - f[0], t[1], t[2]), g)]


BOSSES["stonewolf"] = dict(
    colors={
        "fur": ((128, 124, 118), "fur"), "fur_dark": ((84, 80, 78), "fur"), "stone": ((112, 110, 108), "stone"),
        "stone_dark": ((64, 62, 62), "stone"), "eye": ((255, 70, 50), "plain"), "bone": ((230, 222, 200), "plain"),
        "nose": ((30, 28, 30), "plain"),
    },
    pivots={"legL": (4.6, 10, 14.5), "legR": (11.4, 10, 14.5), "armL": (4.7, 11, 5), "armR": (11.3, 11, 5), "head": (8, 12, 3)},
    parts=flat(
        L("leg", "thigh", (3, 5, 12), (6.2, 11.4, 16.6), "fur_dark"), L("leg", "shin", (3.4, 1, 13.6), (5.8, 5.4, 16), "fur"),
        L("leg", "paw", (3, 0, 12.6), (6.2, 1.6, 17), "stone_dark"),
        L("arm", "up", (3.2, 5, 3.4), (6.2, 11.6, 6.8), "fur_dark"), L("arm", "low", (3.6, 1, 4), (6, 5.4, 6.2), "fur"),
        L("arm", "paw", (3.2, 0, 3.2), (6.4, 1.6, 7.2), "stone_dark"),
        [("body_core", (3.5, 7, 3), (12.5, 14.5, 17), "fur"), ("body_belly", (4.2, 6.2, 4), (11.8, 7.6, 16), "fur_dark"),
         ("body_plate1", (4, 14.4, 4), (12, 16.6, 8), "stone"), ("body_plate2", (4.4, 14.4, 8.6), (11.6, 16.2, 12.8), "stone"),
         ("body_plate3", (4.8, 14.4, 13.4), (11.2, 15.8, 16.6), "stone"),
         ("body_spike1", (7, 16.4, 5), (9, 19, 7), "stone_dark"), ("body_spike2", (7, 16, 10), (9, 18.4, 12), "stone_dark"),
         ("body_tail", (7.2, 10.5, 17), (8.8, 13.2, 22), "fur"), ("body_tail_tip", (6.8, 9.5, 21), (9.2, 13.2, 24), "stone")],
        [("head_head", (5, 9, -3), (11, 15.4, 3.4), "fur"), ("head_snout", (6.2, 9, -6.6), (9.8, 12.4, -3), "fur_dark"),
         ("head_nose", (7, 11, -7.2), (9, 12.4, -6.4), "nose"), ("head_helm", (5.4, 15.2, -2), (10.6, 16.8, 2.8), "stone"),
         ("head_ear_l", (5, 15.2, 0.6), (6.8, 18, 2.6), "fur_dark"), ("head_ear_r", (9.2, 15.2, 0.6), (11, 18, 2.6), "fur_dark"),
         ("head_eye_l", (5.6, 12.6, -3.2), (6.8, 13.6, -2.8), "eye"), ("head_eye_r", (9.2, 12.6, -3.2), (10.4, 13.6, -2.8), "eye"),
         ("head_fang_l", (6.4, 8.2, -6.2), (7, 9.6, -5.6), "bone"), ("head_fang_r", (9, 8.2, -6.2), (9.6, 9.6, -5.6), "bone")],
    ))

BOSSES["boarman"] = dict(
    colors={
        "hide": ((124, 86, 62), "fur"), "hide_dark": ((86, 58, 44), "fur"), "skin": ((172, 124, 98), "vein"),
        "skin_dark": ((128, 88, 70), "vein"), "tusk": ((232, 226, 206), "plain"), "cloth": ((72, 52, 40), "fur"),
        "iron": ((120, 122, 132), "metal"), "wood": ((100, 72, 46), "metal"), "eye": ((255, 200, 60), "plain"),
        "bristle": ((48, 36, 30), "fur"), "hoof": ((38, 30, 28), "plain"), "nose": ((60, 36, 36), "plain"),
    },
    pivots={"legL": (5.2, 20, 8.5), "legR": (10.8, 20, 8.5), "armL": (0.6, 35, 7.6), "armR": (15.4, 35, 7.6),
            "head": (8, 35, 7), "weapon": (15.4, 18, 7.6)},
    parts=flat(
        L("leg", "thigh", (3, 10, 6), (7.4, 20.4, 11), "hide_dark"), L("leg", "shin", (3.2, 3, 6.4), (7.2, 10.4, 10.6), "hide"),
        L("leg", "hoof", (2.8, 0, 5.4), (7.4, 3.2, 11.6), "hoof"),
        L("arm", "up", (-1.4, 25, 5.2), (2.6, 35.4, 10.2), "hide"), L("arm", "low", (-1.8, 17, 4.8), (2.4, 25.4, 10.4), "skin"),
        L("arm", "fist", (-2, 14, 4.4), (2.6, 18.2, 10.8), "skin_dark"),
        [("body_hips", (3, 19, 5), (13, 24.4, 11.6), "cloth"), ("body_belly", (2.6, 23, 4.4), (13.4, 29.4, 12.2), "skin"),
         ("body_chest", (1.4, 28, 4), (14.6, 36.4, 12.8), "hide"), ("body_belt", (2.4, 22.4, 4.2), (13.6, 24.2, 12), "wood"),
         ("body_buckle", (6.4, 22.2, 3.8), (9.6, 24.4, 4.4), "iron"),
         ("body_mane1", (4, 34, 11.8), (12, 39.4, 14), "bristle"), ("body_mane2", (5, 29, 12.4), (11, 35, 14.6), "bristle"),
         ("body_flap", (5, 14, 4.8), (11, 22, 5.6), "cloth"),
         ("body_pauld_l", (-2, 34, 4.6), (3, 38.4, 11.6), "iron"), ("body_pauld_r", (13, 34, 4.6), (18, 38.4, 11.6), "iron"),
         ("body_spike_l", (-1, 38, 6.4), (1, 42, 9), "tusk"), ("body_spike_r", (15, 38, 6.4), (17, 42, 9), "tusk")],
        [("head_head", (4.4, 35.2, 3.2), (11.6, 43, 10.6), "hide"), ("head_snout", (5.8, 35.4, 0.4), (10.2, 39.6, 3.4), "skin_dark"),
         ("head_nose", (6.6, 36.4, -0.4), (9.4, 38.6, 0.6), "nose"),
         ("head_tusk_l", (5, 34, 0.6), (6.2, 38.8, 2.2), "tusk"), ("head_tusk_r", (9.8, 34, 0.6), (11, 38.8, 2.2), "tusk"),
         ("head_ear_l", (3, 40, 5.6), (4.6, 44.4, 8), "hide_dark"), ("head_ear_r", (11.4, 40, 5.6), (13, 44.4, 8), "hide_dark"),
         ("head_eye_l", (5.2, 39.8, 2.8), (6.6, 41, 3.4), "eye"), ("head_eye_r", (9.4, 39.8, 2.8), (10.8, 41, 3.4), "eye"),
         ("head_crest", (7, 43, 3.6), (9, 46.4, 10.4), "bristle")],
        [("weapon_handle", (14.4, 12, 6.8), (16.4, 24, 8.8), "wood"), ("weapon_blade", (13.2, 23, 5.6), (17.6, 36, 9.6), "iron"),
         ("weapon_edge", (17.4, 24, 5.8), (18.4, 35, 9.4), "tusk"), ("weapon_guard", (13, 22, 5.8), (17.8, 23.4, 9.4), "wood")],
    ))

BOSSES["emberlizard"] = dict(
    colors={
        "scale": ((176, 66, 38), "vein"), "scale_dark": ((112, 40, 26), "vein"), "belly": ((238, 172, 82), "fur"),
        "ember": ((255, 150, 30), "metal"), "flame": ((255, 216, 84), "plain"), "eye": ((255, 244, 130), "plain"),
        "horn": ((232, 220, 196), "plain"),
    },
    pivots={"legL": (5.9, 15, 8.5), "legR": (10.1, 15, 8.5), "armL": (2.6, 26.5, 8.3), "armR": (13.4, 26.5, 8.3), "head": (8, 26, 8)},
    parts=flat(
        L("leg", "thigh", (4.4, 9, 6.6), (7.4, 15.4, 10.4), "scale_dark"), L("leg", "shin", (4.8, 4.4, 7), (7, 9.4, 10), "scale"),
        L("leg", "foot", (4.2, 3, 5.4), (7.6, 4.8, 10.6), "ember"),
        L("arm", "up", (1.4, 21, 6.4), (3.8, 27, 10.2), "scale"), L("arm", "low", (0.8, 15.4, 6.6), (3.4, 21.4, 9.6), "scale_dark"),
        L("arm", "claw", (0.6, 13, 6.2), (3.6, 15.8, 9.8), "ember"),
        [("body_hips", (4, 14, 6), (12, 19.4, 11), "scale_dark"), ("body_torso", (3.6, 18.4, 5.6), (12.4, 27.4, 11.4), "scale"),
         ("body_belly", (4.6, 15, 5), (11.4, 26, 5.7), "belly"),
         ("body_fin1", (7.2, 18, 11.4), (8.8, 30, 14), "ember"), ("body_fin2", (7.4, 20, 14), (8.6, 26, 15.8), "flame"),
         ("body_tail", (7, 12, 10.4), (9, 16.4, 16), "scale_dark"), ("body_tail2", (7.4, 9.6, 15.4), (8.6, 13.6, 21), "scale"),
         ("body_tail_tip", (7, 8, 20.4), (9, 12.6, 23.6), "flame"),
         ("body_flame1", (3.4, 0, 4), (12.6, 3, 12.6), "flame"), ("body_flame2", (5, 2.6, 5), (11, 4, 11), "ember")],
        [("head_head", (5.2, 26, 5), (10.8, 31.6, 11.6), "scale"), ("head_snout", (6.2, 27, 2.4), (9.8, 30.2, 5), "scale"),
         ("head_jaw", (6.4, 26, 2.8), (9.6, 27.2, 5.2), "belly"),
         ("head_eye_l", (5.2, 29.6, 4.6), (6.4, 30.8, 5.2), "eye"), ("head_eye_r", (9.6, 29.6, 4.6), (10.8, 30.8, 5.2), "eye"),
         ("head_horn_l", (5.4, 31, 8), (6.6, 34.8, 11), "horn"), ("head_horn_r", (9.4, 31, 8), (10.6, 34.8, 11), "horn"),
         ("head_frill_l", (3.4, 27, 7), (5.2, 31.6, 10), "ember"), ("head_frill_r", (10.8, 27, 7), (12.6, 31.6, 10), "ember"),
         ("head_crest", (7.2, 31.4, 6), (8.8, 34.6, 11.6), "flame")],
    ))

BOSSES["frostwalker"] = dict(
    colors={
        "ice": ((176, 226, 245), "metal"), "ice_dark": ((104, 158, 196), "stone"), "bone": ((214, 226, 232), "plain"),
        "cloth": ((70, 100, 142), "fur"), "eye": ((140, 240, 255), "plain"), "fur": ((236, 240, 247), "fur"),
        "wood": ((130, 120, 108), "metal"),
    },
    pivots={"legL": (5.5, 22, 8), "legR": (10.5, 22, 8), "armL": (1.2, 34, 8), "armR": (14.8, 34, 8), "head": (8, 34, 8),
            "weapon": (15.6, 18, 8)},
    parts=flat(
        L("leg", "thigh", (4, 12, 6.6), (7, 22.4, 9.6), "bone"), L("leg", "shin", (4.2, 3, 6.8), (6.8, 12.4, 9.4), "ice"),
        L("leg", "foot", (3.6, 0, 5.8), (7.2, 3.4, 10.4), "ice_dark"),
        L("arm", "up", (-0.6, 26, 6.6), (2.6, 34.4, 9.4), "bone"), L("arm", "low", (-0.6, 19, 6.6), (2.2, 26.4, 9.4), "ice"),
        L("arm", "hand", (-0.8, 16.6, 6.4), (2.4, 19.6, 9.6), "ice_dark"),
        [("body_pelvis", (4, 21, 6), (12, 24.4, 10.4), "cloth"), ("body_rib", (4, 24, 6), (12, 34, 10.6), "ice_dark"),
         ("body_rib1", (4.4, 25.4, 5.6), (11.6, 26.8, 6.2), "bone"), ("body_rib2", (4.4, 28.2, 5.6), (11.6, 29.6, 6.2), "bone"),
         ("body_rib3", (4.4, 31, 5.6), (11.6, 32.4, 6.2), "bone"),
         ("body_mantle", (2.4, 32, 5), (13.6, 35.6, 11.4), "fur"), ("body_cloth", (5, 14, 5.6), (11, 22, 6.4), "cloth"),
         ("body_shard1", (6, 34, 9.6), (10, 41.4, 12), "ice"), ("body_shard2", (3.4, 33.6, 9), (6, 38.8, 11.6), "ice"),
         ("body_shard3", (10, 33.6, 9), (12.6, 38.8, 11.6), "ice")],
        [("head_skull", (5, 34, 5.4), (11, 40.6, 11), "bone"), ("head_jaw", (5.6, 33, 4.6), (10.4, 34.8, 9), "bone"),
         ("head_eye_l", (5.6, 37, 4.8), (7, 38.6, 5.4), "eye"), ("head_eye_r", (9, 37, 4.8), (10.4, 38.6, 5.4), "eye"),
         ("head_nose", (7.4, 35.8, 4.8), (8.6, 37, 5.4), "ice_dark"), ("head_crown", (5, 40.4, 5.6), (11, 42.2, 11), "ice_dark"),
         ("head_spike1", (6.4, 42, 7), (7.6, 47.4, 9.4), "ice"), ("head_spike2", (8.6, 41.8, 7), (9.8, 46.2, 9.4), "ice"),
         ("head_spike3", (7.4, 42, 9.4), (8.8, 45.4, 10.8), "ice")],
        [("weapon_staff", (14.8, 12, 7.2), (16.4, 34, 8.8), "wood"), ("weapon_crystal", (14, 32, 6.2), (17.2, 40.6, 9.8), "ice"),
         ("weapon_tip", (15, 40, 7), (16.2, 44, 9), "ice_dark")],
    ))

BOSSES["thunderbird"] = dict(
    colors={
        "feather": ((66, 74, 128), "fur"), "feather_light": ((214, 224, 255), "fur"), "spark": ((255, 240, 92), "metal"),
        "beak": ((240, 200, 70), "metal"), "eye": ((255, 255, 210), "plain"), "talon": ((50, 50, 62), "metal"),
        "cloud": ((112, 122, 176), "fur"),
    },
    pivots={"legL": (6.8, 7, 8.5), "legR": (9.2, 7, 8.5), "wingL": (4.4, 13, 8), "wingR": (11.6, 13, 8), "head": (8, 12, 6)},
    parts=flat(
        L("leg", "thigh", (5.8, 3, 7), (7.8, 7, 9.8), "feather"), L("leg", "talon", (5.4, 0, 5.6), (8, 1.8, 10), "talon"),
        L("leg", "claw", (5.8, 0, 4.4), (7.4, 1, 5.8), "beak"),
        [("body_torso", (4.4, 5, 4.4), (11.6, 14, 12.6), "feather"), ("body_chest", (5, 6, 3.6), (11, 12, 4.8), "feather_light"),
         ("body_back", (5, 13.8, 5.6), (11, 15, 12), "cloud"), ("body_core", (6.6, 7, 3.2), (9.4, 10.4, 4), "spark"),
         ("body_tail1", (6.2, 6, 12.6), (9.8, 9.8, 19), "feather"), ("body_tail2", (4.6, 6.4, 12.6), (6.4, 9, 17.6), "feather_light"),
         ("body_tail3", (9.6, 6.4, 12.6), (11.4, 9, 17.6), "feather_light"), ("body_tail_tip", (7, 6.2, 18.6), (9, 9.6, 22.6), "spark")],
        [("head_head", (5.8, 12, 2.4), (10.2, 17.2, 7.8), "feather"), ("head_beak", (7, 12.6, -1), (9, 15, 2.6), "beak"),
         ("head_eye_l", (5.6, 14.4, 2.2), (6.8, 15.8, 3), "eye"), ("head_eye_r", (9.2, 14.4, 2.2), (10.4, 15.8, 3), "eye"),
         ("head_crest", (6.8, 17, 3.6), (9.2, 21.4, 7.6), "spark"), ("head_crest2", (7.4, 16.6, 6.8), (8.6, 19.8, 10.4), "feather_light")],
        L("wing", "root", (-1, 11, 5.6), (4.6, 14.6, 10.6), "feather"),
        L("wing", "lead", (-15, 12, 5.8), (-0.6, 14.4, 9.8), "feather"),
        L("wing", "mid", (-14, 10.4, 5.4), (-2, 12.4, 11), "feather_light"),
        L("wing", "prim", (-16, 8.6, 6.4), (-8, 10.8, 10.4), "feather"),
        L("wing", "edge", (-15.6, 13.8, 6), (-6, 14.8, 9.6), "spark"),
    ))

BOSSES["ashking"] = dict(
    colors={
        "char": ((58, 48, 48), "stone"), "char_dark": ((32, 28, 30), "stone"), "lava": ((255, 112, 32), "metal"),
        "flame": ((255, 214, 74), "plain"), "bone": ((232, 224, 202), "plain"), "eye": ((255, 244, 130), "plain"),
        "ash": ((128, 118, 112), "fur"),
    },
    pivots={"legL": (4, 18, 16.5), "legR": (12, 18, 16.5), "armL": (3.8, 19, 5), "armR": (12.2, 19, 5), "head": (8, 22, 1)},
    parts=flat(
        L("leg", "thigh", (1.5, 7, 13), (6.5, 18.4, 20), "char_dark"), L("leg", "shin", (2, 1.8, 15), (6, 7.4, 19.4), "char"),
        L("leg", "hoof", (1.4, 0, 14), (6.6, 2, 20.4), "char_dark"), L("leg", "rim", (1.2, 2, 13.8), (6.8, 2.8, 20.6), "lava"),
        L("arm", "up", (1, 8, 2), (6.6, 19.4, 8.4), "char_dark"), L("arm", "plate", (0.4, 13, 1.6), (7.2, 19.8, 3.4), "char"),
        L("arm", "low", (2, 1.8, 3), (6, 8.4, 7), "char"), L("arm", "paw", (1.2, 0, 1.2), (6.8, 2, 8), "char_dark"),
        L("arm", "claw", (2, 0, -0.6), (6, 1.2, 1.4), "bone"), L("arm", "rim", (1, 2, 1), (7, 2.8, 8.2), "lava"),
        [("body_core", (0.5, 14, 0), (15.5, 28, 22), "char"), ("body_belly", (2, 11, 2), (14, 14.4, 20), "ash"),
         ("body_glow", (5.6, 16, -0.6), (10.4, 24, 0.2), "lava"),
         ("body_plate1", (2, 27.8, 2), (14, 31, 9), "char_dark"), ("body_plate2", (2.4, 27.8, 9.6), (13.6, 31.4, 16), "char_dark"),
         ("body_plate3", (3, 27.8, 16.6), (13, 30.6, 21.6), "char_dark"),
         ("body_ridge1", (7, 31, 3), (9, 38, 6), "flame"), ("body_ridge2", (6.6, 31, 10), (9.4, 36.4, 13), "lava"),
         ("body_ridge3", (7, 30.6, 16.6), (9, 35, 19), "flame"),
         ("body_tail", (7, 16, 22), (9, 22, 30), "char_dark"), ("body_tail_flame", (6, 16, 28.6), (10, 24, 31.8), "flame")],
        [("head_head", (3.6, 17, -6), (12.4, 27.6, 2.6), "char"), ("head_snout", (5, 17, -11), (11, 22.6, -5.6), "char_dark"),
         ("head_jaw", (5.4, 14.6, -9.6), (10.6, 17.4, -3), "char_dark"),
         ("head_horn_l", (2, 26, -3), (4.2, 31.4, 0), "bone"), ("head_horn_r", (11.8, 26, -3), (14, 31.4, 0), "bone"),
         ("head_horn2_l", (0.4, 30.4, -3.4), (2.6, 36.4, -0.2), "bone"), ("head_horn2_r", (13.4, 30.4, -3.4), (15.6, 36.4, -0.2), "bone"),
         ("head_crown", (6, 27, -2), (10, 33.4, 2.6), "flame"),
         ("head_eye_l", (4.6, 22.6, -6.2), (6.6, 24.4, -5.6), "eye"), ("head_eye_r", (9.4, 22.6, -6.2), (11.4, 24.4, -5.6), "eye"),
         ("head_tusk_l", (5.4, 15, -10.2), (6.4, 19, -9), "bone"), ("head_tusk_r", (9.6, 15, -10.2), (10.6, 19, -9), "bone"),
         ("head_nostril", (6.6, 19, -11.4), (9.4, 20.8, -10.8), "lava")],
    ))

import copy


def variant(base, colors=None, newcolors=None, drop=(), extra=(), pivots=None):
    """從現有模型衍生新模型：換色盤（colors：舊名稱→新 RGB）、刪部件（drop：名稱前綴）、加部件（extra）。"""
    spec = copy.deepcopy(BOSSES[base])
    for k, rgb in (colors or {}).items():
        old = spec["colors"][k]
        kind = old[1] if len(old) == 2 and isinstance(old[1], str) else "plain"
        spec["colors"][k] = (rgb, kind)
    for k, v in (newcolors or {}).items():
        spec["colors"][k] = v
    spec["parts"] = [p for p in spec["parts"] if not any(p[0].startswith(d) for d in drop)] + list(extra)
    if pivots:
        spec["pivots"] = {**spec["pivots"], **pivots}
    return spec


# ---- 第二批野怪：由第一批模型衍生（換色、換部件），暫定外觀 ----
BOSSES["icewolf"] = variant("stonewolf",
    colors={"fur": (206, 224, 240), "fur_dark": (140, 170, 200), "stone": (176, 226, 245), "stone_dark": (104, 158, 196), "eye": (120, 230, 255)},
    drop=("body_spike",),
    extra=[("body_icicle1", (6.4, 16, 4.6), (8.4, 21.6, 6.8), "stone"), ("body_icicle2", (7, 16, 9.6), (9, 20.6, 11.8), "stone"),
           ("body_icicle3", (5.2, 15.6, 13), (7, 19.4, 14.8), "stone"), ("head_fang2_l", (6.2, 6.6, -6.4), (7, 9.2, -5.8), "bone"),
           ("head_fang2_r", (9, 6.6, -6.4), (9.8, 9.2, -5.8), "bone")])
BOSSES["frostking"] = variant("stonewolf",
    colors={"fur": (226, 236, 248), "fur_dark": (120, 150, 190), "stone": (150, 206, 240), "stone_dark": (84, 130, 180), "eye": (255, 255, 255), "bone": (200, 232, 250)},
    drop=("body_spike",),
    extra=[("body_icicle1", (6, 16, 4), (8.4, 24, 7), "stone"), ("body_icicle2", (7.6, 16, 9), (10, 23, 12), "stone"),
           ("body_icicle3", (4.8, 15.6, 12.6), (7, 21, 15), "stone"), ("body_icicle4", (9.6, 15.6, 13), (11.6, 20.6, 15.4), "stone"),
           ("head_crown1", (5.6, 16.6, -2.4), (7, 22, -0.6), "stone"), ("head_crown2", (7.4, 16.8, -2), (8.8, 23.4, -0.2), "stone"),
           ("head_crown3", (9, 16.6, -2.4), (10.4, 22, -0.6), "stone"), ("head_fang2_l", (6.2, 6.6, -6.4), (7, 9.2, -5.8), "bone"),
           ("head_fang2_r", (9, 6.6, -6.4), (9.8, 9.2, -5.8), "bone"), ("body_mane", (4.4, 13.6, 2), (11.6, 16.4, 4), "fur")])
BOSSES["lavasalamander"] = variant("rockbeast",
    colors={"rock": (150, 70, 40), "rock_dark": (80, 36, 28), "clay": (200, 110, 50), "crystal": (255, 214, 80), "bone": (240, 220, 190), "eye": (255, 240, 120), "moss": (255, 140, 40)},
    drop=("head_horn", "body_plate", "body_crystal", "body_tailclub", "body_moss"),
    extra=[("body_ridge1", (6.8, 21, 3), (9.2, 25, 6.4), "crystal"), ("body_ridge2", (6.6, 21, 8), (9.4, 26, 11.6), "crystal"),
           ("body_ridge3", (6.8, 21, 13.4), (9.2, 25, 17), "crystal"), ("body_lava", (3, 20.4, 2), (13, 21.4, 18.4), "moss"),
           ("body_tailflame", (6.4, 12, 24), (9.6, 18, 28), "crystal")])
BOSSES["stormhawk"] = variant("thunderbird",
    colors={"feather": (240, 244, 255), "feather_light": (255, 255, 255), "spark": (120, 220, 255), "cloud": (160, 180, 230), "beak": (255, 214, 90)},
    extra=[("body_tail4", (7, 6.4, 17.6), (9, 9.6, 23), "spark"), ("head_crest3", (6.4, 17.4, 5.6), (9.6, 23, 9), "spark"),
           ("wingL_extra", (-16, 11.4, 6.2), (-8, 12.6, 10.2), "spark"), ("wingR_extra", (24, 11.4, 6.2), (32, 12.6, 10.2), "spark")])
BOSSES["stormqueen"] = variant("thunderbird",
    colors={"feather": (88, 70, 150), "feather_light": (230, 216, 255), "spark": (255, 236, 110), "cloud": (60, 50, 110), "beak": (250, 210, 80), "eye": (255, 255, 160)},
    extra=[("body_tail4", (7, 6.4, 17.6), (9, 9.6, 23.6), "spark"), ("body_tail5", (4.4, 6.2, 17), (6, 8.6, 22), "spark"),
           ("body_tail6", (10, 6.2, 17), (11.6, 8.6, 22), "spark"),
           ("head_crown1", (6.2, 17, 3.4), (7.2, 23.6, 5.2), "spark"), ("head_crown2", (8.8, 17, 3.4), (9.8, 23.6, 5.2), "spark"),
           ("body_ruff", (4.2, 11.4, 2.6), (11.8, 14.6, 5), "feather_light"),
           ("wingL_extra", (-16, 11.4, 6.2), (-7, 12.8, 10.4), "spark"), ("wingR_extra", (23, 11.4, 6.2), (32, 12.8, 10.4), "spark")])
BOSSES["rockgolem"] = variant("boarman",
    colors={"hide": (112, 108, 100), "hide_dark": (72, 68, 64), "skin": (132, 128, 120), "skin_dark": (90, 86, 82), "tusk": (255, 190, 70),
            "cloth": (84, 78, 70), "iron": (150, 150, 158), "eye": (255, 170, 50), "bristle": (96, 120, 70), "hoof": (50, 46, 44), "nose": (60, 56, 54)},
    drop=("head_tusk", "head_snout", "head_nose", "head_ear", "head_crest", "body_mane", "body_spike", "weapon_"),
    extra=[("head_brow", (4.2, 40.6, 2.6), (11.8, 42, 5.4), "hide_dark"), ("body_crystal1", (6.4, 38, 10), (9.6, 46, 13), "tusk"),
           ("body_crystal2", (3, 37, 9.6), (5.6, 42, 12), "tusk"), ("body_crystal3", (10.4, 37, 9.6), (13, 42.6, 12), "tusk"),
           ("body_moss", (3, 36.4, 4), (13, 37.4, 11), "bristle"),
           ("weapon_hammer_handle", (14.4, 10, 6.8), (16.4, 26, 8.8), "hide_dark"),
           ("weapon_hammer_head", (12, 24, 4.4), (19, 33, 11.2), "hide"), ("weapon_hammer_gem", (14, 32.6, 6.2), (17, 35, 9.4), "tusk")])
BOSSES["quakecolossus"] = variant("boarman",
    colors={"hide": (92, 88, 84), "hide_dark": (52, 48, 48), "skin": (118, 112, 106), "skin_dark": (70, 66, 64), "tusk": (255, 120, 50),
            "cloth": (60, 54, 50), "iron": (140, 140, 150), "eye": (255, 120, 40), "bristle": (70, 90, 60), "hoof": (30, 28, 28), "nose": (50, 46, 44)},
    drop=("head_tusk", "head_snout", "head_nose", "head_ear", "head_crest", "body_mane", "body_spike", "weapon_"),
    extra=[("head_brow", (4.2, 40.6, 2.6), (11.8, 42, 5.4), "hide_dark"),
           ("body_crystal1", (6, 38, 10), (10, 47.6, 13.4), "tusk"), ("body_crystal2", (2.6, 37, 9.4), (5.8, 44, 12.4), "tusk"),
           ("body_crystal3", (10.2, 37, 9.4), (13.4, 44, 12.4), "tusk"), ("body_crystal4", (4.4, 36.4, 11), (6.6, 40, 13), "tusk"),
           ("body_crack", (6.4, 24, 3.6), (9.6, 33, 4.2), "tusk"), ("body_crack2", (3, 29, 3.8), (6, 30.4, 4.4), "tusk"),
           ("head_horn_l", (3.6, 42, 4), (5.4, 47, 7), "tusk"), ("head_horn_r", (10.6, 42, 4), (12.4, 47, 7), "tusk"),
           ("weapon_hammer_handle", (14.4, 8, 6.8), (16.4, 26, 8.8), "hide_dark"),
           ("weapon_hammer_head", (11, 24, 3.4), (20, 34, 12.2), "hide"), ("weapon_hammer_gem", (13.4, 33.6, 6), (17.6, 36.6, 9.6), "tusk")])
BOSSES["marshscorpion"] = variant("bogtoad",
    colors={"skin": (70, 62, 96), "skin_dark": (44, 38, 64), "belly": (120, 110, 150), "venom": (170, 255, 80), "wart": (96, 84, 120), "eye": (255, 90, 90), "web": (60, 54, 84)},
    drop=("head_eyeb", "head_throat", "body_wart", "body_sac_back"),
    extra=[("body_tail1", (6.4, 8, 16.6), (9.6, 14, 20.4), "skin_dark"), ("body_tail2", (6.8, 13, 18.4), (9.2, 20, 21.4), "skin"),
           ("body_tail3", (7, 19, 14), (9, 22, 21), "skin_dark"), ("body_stinger", (7.2, 19, 11), (8.8, 22.4, 14.4), "venom"),
           ("armL_claw", (-1.4, 0.6, -2), (3.4, 4.6, 2.4), "skin_dark"), ("armR_claw", (12.6, 0.6, -2), (17.4, 4.6, 2.4), "skin_dark"),
           ("head_eyeb_l", (3, 13, -2), (6, 15.2, 0.4), "skin_dark"), ("head_eyeb_r", (10, 13, -2), (13, 15.2, 0.4), "skin_dark")])
BOSSES["snakemother"] = variant("frostwalker",
    colors={"ice": (110, 170, 90), "ice_dark": (60, 100, 60), "bone": (222, 214, 190), "cloth": (84, 50, 110), "eye": (255, 230, 90), "fur": (60, 40, 80), "wood": (96, 72, 50)},
    drop=("head_spike", "head_crown", "body_shard", "weapon_crystal", "weapon_tip"),
    extra=[("head_snake1", (3.6, 40, 5.6), (5.2, 46, 7.4), "ice"), ("head_snake2", (10.8, 40, 5.6), (12.4, 46, 7.4), "ice"),
           ("head_snake3", (5.8, 40.4, 9.4), (7.4, 47, 11), "ice_dark"), ("head_snake4", (8.8, 40.4, 9.4), (10.4, 47, 11), "ice_dark"),
           ("head_snake5", (7.2, 40.6, 6), (8.8, 48, 7.6), "ice"), ("body_scales", (4.4, 24.4, 5.6), (11.6, 34, 6.2), "ice"),
           ("weapon_orb", (14, 32, 6.2), (17.2, 36.4, 9.8), "eye"), ("weapon_tip", (15, 36, 7), (16.2, 40, 9), "ice_dark")])
BOSSES["rockthrower"] = variant("frostwalker",
    colors={"ice": (150, 130, 106), "ice_dark": (104, 90, 76), "bone": (206, 196, 176), "cloth": (96, 72, 54), "eye": (255, 190, 70), "fur": (120, 96, 72), "wood": (112, 82, 52)},
    drop=("head_spike", "head_crown", "body_shard", "weapon_crystal", "weapon_tip", "body_rib"),
    extra=[("body_pouch", (4, 22, 4.8), (12, 27, 5.8), "fur"), ("weapon_sling", (13.6, 30, 6), (17.4, 35, 10), "ice_dark"),
           ("body_sash", (4.2, 25, 5.6), (11.8, 33, 6.2), "cloth")])

# ---------------- 第二批首領（白階、藍階）：由既有模型衍生，暫定外觀 ----------------
BOSSES["satyr"] = variant("boarman",
    colors={"hide": (156, 116, 78), "hide_dark": (98, 70, 48), "skin": (196, 146, 108), "skin_dark": (150, 106, 76),
            "tusk": (226, 208, 166), "cloth": (96, 58, 70), "iron": (120, 90, 56), "bristle": (70, 48, 34), "eye": (255, 220, 90), "nose": (70, 44, 40)},
    newcolors={"leaf": ((84, 142, 70), "fur"), "wine": ((128, 40, 72), "plain")},
    drop=("head_tusk", "head_snout", "head_nose", "head_ear", "head_crest", "body_mane", "body_spike", "body_pauld", "weapon_"),
    extra=[("head_muzzle", (5.6, 35.4, 0.2), (10.4, 40.6, 3.6), "skin_dark"), ("head_nose2", (6.8, 37.2, -0.4), (9.2, 39.2, 0.6), "nose"),
           ("head_horn_l", (3.8, 42.4, 4.8), (5.6, 47, 7.4), "tusk"), ("head_horn_r", (10.4, 42.4, 4.8), (12.2, 47, 7.4), "tusk"),
           ("head_horn2_l", (2.4, 45.8, 4.2), (4.2, 48, 6.8), "tusk"), ("head_horn2_r", (11.8, 45.8, 4.2), (13.6, 48, 6.8), "tusk"),
           ("head_beard", (6.6, 31, 0.6), (9.4, 35.6, 3), "hide_dark"), ("head_ear2_l", (2.2, 39.6, 5), (4, 42.2, 8), "hide"),
           ("head_ear2_r", (12, 39.6, 5), (13.8, 42.2, 8), "hide"), ("head_wreath", (4.4, 43, 3.6), (11.6, 44.4, 10.4), "leaf"),
           ("body_vine", (1.2, 28.6, 3.8), (14.8, 30, 4.6), "leaf"), ("body_wineskin", (11, 20.4, 3.6), (15, 26.6, 6.4), "wine"),
           ("weapon_staff", (14.6, 8, 7), (16.2, 38, 8.6), "iron"), ("weapon_crook", (13.4, 36.6, 6.4), (17.6, 40.6, 9.2), "iron"),
           ("weapon_grapes", (13.8, 31, 6.2), (15.4, 36, 9), "wine")])
BOSSES["draugr"] = variant("boarman",
    colors={"hide": (86, 96, 104), "hide_dark": (54, 60, 68), "skin": (118, 138, 144), "skin_dark": (84, 100, 108), "tusk": (206, 214, 204),
            "cloth": (62, 70, 62), "iron": (132, 106, 88), "bristle": (44, 54, 60), "eye": (120, 224, 255), "nose": (40, 50, 56), "wood": (82, 70, 58)},
    drop=("head_tusk", "head_snout", "head_nose", "head_ear", "head_crest", "body_mane", "body_spike", "weapon_cleaver"),
    extra=[("head_face", (5, 35.4, 1), (11, 40.4, 3.6), "skin_dark"), ("head_helm", (4, 40, 2.6), (12, 44.4, 11.4), "iron"),
           ("head_helmhorn_l", (2.4, 42, 5), (4.4, 47.4, 7.6), "tusk"), ("head_helmhorn_r", (11.6, 42, 5), (13.6, 47.4, 7.6), "tusk"),
           ("head_nasal", (7.4, 36, 0.6), (8.6, 44, 1.6), "iron"),
           ("body_cloak", (2, 16, 11.8), (14, 36, 13.2), "cloth"), ("body_rust", (2.4, 29, 3.8), (13.6, 31, 4.4), "wood"),
           ("armL_shield", (-6, 20, 3), (-2.6, 36, 12.6), "wood"), ("armL_boss", (-7, 26, 6.4), (-6, 30, 9.4), "iron"),
           ("weapon_haft", (14.6, 10, 6.8), (16.2, 32, 8.4), "wood"), ("weapon_axe", (11.6, 28, 4.6), (19.6, 38, 10.4), "iron"),
           ("weapon_axe2", (12.6, 37.6, 5.2), (18.6, 40, 9.8), "tusk")])
BOSSES["frostgiant"] = variant("troll",
    colors={"skin": (174, 206, 228), "skin_dark": (110, 150, 190), "cloth": (96, 82, 70), "ice": (214, 242, 255), "tusk": (236, 246, 255),
            "eye": (110, 255, 255), "wood": (110, 96, 84), "club_ice": (196, 236, 252)},
    drop=("head_tusk", "body_hump"),
    extra=[("head_beard1", (6.4, 29, -7.4), (9.6, 36, -5), "ice"), ("head_beard2", (4.6, 31, -6.6), (6.4, 36, -4.6), "ice"),
           ("head_beard3", (9.6, 31, -6.6), (11.4, 36, -4.6), "ice"), ("head_crown1", (5, 43, -4), (7, 48, -1), "ice"),
           ("head_crown2", (7, 43, -4.4), (9, 48, -1.4), "ice"), ("head_crown3", (9, 43, -4), (11, 48, -1), "ice"),
           ("body_mantle", (-5, 40, 1), (21, 45, 14), "cloth"), ("body_frost1", (-2, 38, 0.2), (2, 42, 1.2), "ice"),
           ("body_frost2", (14, 38, 0.2), (18, 42, 1.2), "ice"), ("body_ribbon", (1, 22, 2.4), (15, 25, 3.2), "ice")])
BOSSES["valkyrie"] = variant("harpy",
    colors={"feather": (238, 242, 250), "feather_dark": (182, 196, 224), "feather_light": (255, 255, 255), "feather_mid": (212, 222, 242),
            "tip": (250, 214, 96), "skin": (236, 200, 174), "skin_dark": (206, 168, 142), "beak": (244, 206, 90), "eye": (110, 190, 255),
            "talon": (200, 176, 90), "gold": (244, 204, 84), "claw": (232, 222, 190), "cloth": (96, 110, 190)},
    newcolors={"hair": ((250, 214, 120), "fur"), "steel": ((214, 220, 236), "metal"), "wood2": ((120, 90, 60), "metal")},
    drop=("head_beak", "head_hook", "head_crest", "head_brow", "head_ear", "leg_claw", "legL_claw", "legR_claw", "legL_heel", "legR_heel"),
    pivots={"weapon": (14, 26, 8)},
    extra=[("head_helm", (4.2, 44.2, 3.6), (11.8, 48, 11.6), "gold"), ("head_helmwing_l", (1.4, 44, 5), (4.2, 48, 9.4), "feather_light"),
           ("head_helmwing_r", (11.8, 44, 5), (14.6, 48, 9.4), "feather_light"), ("head_braid", (6.8, 36.4, 11.4), (9.2, 46, 13), "hair"),
           ("head_nose", (7.2, 42.2, 3.4), (8.8, 43.6, 4.2), "skin_dark"), ("head_visor", (4.6, 43.8, 3.2), (11.4, 44.8, 4.2), "gold"),
           ("body_cuirass", (3, 28, 3.8), (13, 40, 4.8), "gold"), ("body_cuirass2", (4, 33, 3.2), (12, 35, 4), "steel"),
           ("body_skirt", (3, 20.4, 4.6), (13, 24, 5.6), "gold"),
           ("weapon_shaft", (13.2, 8, 7), (14.6, 46, 8.4), "wood2"), ("weapon_tip", (12.8, 44, 6.6), (15, 48, 8.8), "steel"),
           ("weapon_pennant", (14.6, 40, 7.4), (18, 44, 8), "tip")])
BOSSES["sphinx"] = variant("rockbeast",
    colors={"rock": (216, 186, 122), "rock_dark": (160, 128, 82), "clay": (192, 152, 94), "crystal": (52, 112, 196), "bone": (240, 230, 200),
            "eye": (255, 232, 120), "moss": (232, 196, 70)},
    drop=("head_horn", "head_crest", "body_crystal", "body_plate", "body_moss", "body_tailclub", "head_tusk", "head_brow"),
    extra=[("head_nemes", (3.2, 12.4, -4.2), (12.8, 22.6, 5), "crystal"), ("head_nemes_l", (2.2, 8, -2), (4.2, 18, 4.4), "moss"),
           ("head_nemes_r", (11.8, 8, -2), (13.8, 18, 4.4), "moss"), ("head_crown", (6.4, 22.4, -2.4), (9.6, 27, 2), "moss"),
           ("head_beard", (7.2, 8.2, -8.4), (8.8, 12, -6.8), "moss"), ("body_collar", (2.6, 17, -1.2), (13.4, 21, 2.6), "moss"),
           ("body_winga_l", (0.4, 17, 3.6), (2.2, 28, 16.4), "bone"), ("body_wingb_l", (-0.6, 15, 6), (1, 24, 15.4), "crystal"),
           ("body_winga_r", (13.8, 17, 3.6), (15.6, 28, 16.4), "bone"), ("body_wingb_r", (15, 15, 6), (16.6, 24, 15.4), "crystal"),
           ("body_tailtuft", (6.2, 10.6, 24.4), (9.8, 16, 29), "moss"), ("body_spine", (6.8, 21, 4), (9.2, 22.6, 17), "rock_dark")])
BOSSES["centaur"] = variant("rockbeast",
    colors={"rock": (140, 96, 62), "rock_dark": (96, 64, 44), "clay": (168, 118, 78), "crystal": (210, 170, 70), "bone": (230, 220, 196),
            "eye": (255, 200, 80), "moss": (76, 52, 36)},
    newcolors={"skin": ((200, 150, 114), "vein"), "skin_dark": ((160, 114, 86), "vein"), "leather": ((96, 62, 40), "fur"),
               "bow": ((120, 82, 50), "metal"), "gold": ((236, 196, 76), "metal"), "mane": ((52, 34, 26), "fur")},
    pivots={"head": (8, 34, 2)},
    drop=("head_", "body_crystal", "body_plate", "body_moss", "body_tailclub"),
    extra=[("head_head", (5, 34, -1), (11, 40.6, 5.2), "skin"), ("head_jaw", (5.6, 33.2, -1.6), (10.4, 35, 3), "skin_dark"),
           ("head_hair", (4.6, 39.6, -1.2), (11.4, 42, 6), "mane"), ("head_hairback", (5.4, 34, 5), (10.6, 41, 7), "mane"),
           ("head_eye_l", (5.6, 37.2, -1.4), (6.8, 38.4, -0.8), "eye"), ("head_eye_r", (9.2, 37.2, -1.4), (10.4, 38.4, -0.8), "eye"),
           ("head_band", (4.8, 40, -1.4), (11.2, 41.2, 5.4), "gold"),
           ("body_torso", (3.4, 21, -1), (12.6, 34, 6), "skin"), ("body_chest", (3, 27, -1.6), (13, 33, 0.4), "skin_dark"),
           ("body_strap", (3.4, 21, -1.4), (12.6, 24, -0.2), "leather"), ("body_quiver", (9.6, 22, 6), (12, 36, 8.4), "leather"),
           ("body_arrows", (10, 35.6, 6.4), (11.6, 39, 7.8), "bone"),
           ("body_arm_l", (1, 24, -3), (3.6, 32, 1), "skin"), ("body_arm_r", (12.4, 24, -3), (15, 32, 1), "skin"),
           ("body_hand_l", (1.4, 22.4, -5), (3.4, 25, -2), "skin_dark"), ("body_hand_r", (12.6, 22.4, -5), (14.6, 25, -2), "skin_dark"),
           ("body_bow", (13.2, 18, -8), (14.4, 40, -6), "bow"), ("body_bowtip", (13, 38, -7.6), (14.6, 42, -5), "gold"),
           ("body_mane", (7, 21, 1.6), (9, 33, 7), "mane"), ("body_saddle", (3.6, 20.8, 5), (12.4, 22.6, 12), "leather")])

# ---------------- 亡魂墓原：無屬性亡靈（掘墓人、墓燈幽魂、亡骸騎士） ----------------
BOSSES["gravedigger"] = variant("frostwalker",
    colors={"ice": (128, 122, 110), "ice_dark": (78, 64, 50), "bone": (168, 160, 140), "cloth": (64, 56, 50),
            "eye": (110, 236, 222), "fur": (44, 40, 46), "wood": (92, 68, 46)},
    newcolors={"spade": ((112, 114, 120), "metal"), "soil": ((70, 52, 40), "stone"), "glow": ((120, 240, 230), "plain"),
               "rag": ((86, 76, 62), "fur")},
    drop=("head_spike", "head_crown", "body_shard", "body_mantle", "weapon_"),
    extra=[
        # 兜帽：罩住頭頂、兩側和後腦，臉露出來
        ("head_hood", (4.4, 36, 6), (11.6, 42.4, 11.8), "fur"), ("head_hoodtop", (5, 42, 6.6), (11, 43.4, 11.4), "fur"),
        ("head_hoodtip", (6.6, 41.6, 11.2), (9.4, 43.2, 13), "fur"),
        # 駝背、破布披肩、圍裙、腰間的魂燈
        ("body_hump", (4.4, 29, 10.2), (11.6, 35, 12.4), "rag"), ("body_shawl", (2.6, 31.4, 5.2), (13.4, 35, 11.2), "fur"),
        ("body_apron", (4.6, 12, 5.2), (11.4, 25, 5.8), "rag"), ("body_mud", (5, 12, 4.8), (11, 15, 5.4), "soil"),
        ("body_lantern", (11.6, 17, 4.4), (14, 20.6, 6.8), "glow"), ("body_lanterncap", (11.4, 20.4, 4.2), (14.2, 21.4, 7), "spade"),
        ("body_lanternhook", (12.4, 21.2, 5.2), (13.2, 23, 6), "spade"),
        # 鏟子：從手往下拄到地上
        ("weapon_handle", (14.9, 6, 7.3), (16.3, 33, 8.7), "wood"), ("weapon_grip", (14, 32, 7.3), (17.2, 33.6, 8.7), "wood"),
        ("weapon_spade", (13.6, 0.6, 6.4), (17.6, 7, 9.6), "spade"), ("weapon_dirt", (13.8, 0.4, 6.2), (17.4, 2.4, 9.8), "soil")])

BOSSES["lanternwraith"] = variant("frostwalker",
    colors={"ice": (52, 58, 74), "ice_dark": (30, 32, 44), "bone": (190, 200, 206), "cloth": (40, 44, 60),
            "eye": (130, 250, 240), "fur": (24, 26, 36), "wood": (58, 56, 62)},
    newcolors={"glow": ((140, 250, 240), "plain"), "brass": ((96, 86, 70), "metal"), "wisp": ((66, 96, 112), "fur")},
    drop=("leg", "head_spike", "head_crown", "head_jaw", "head_nose", "body_shard", "body_rib", "body_pelvis",
          "body_cloth", "weapon_", "arm"),
    extra=[
        # 沒有腳：長袍往下收成一縷幽影
        ("body_robe", (3.6, 20, 5.2), (12.4, 34, 11.4), "fur"), ("body_robe2", (4.4, 13, 5.8), (11.6, 20.4, 10.8), "ice"),
        ("body_tail1", (5.4, 7, 6.6), (10.6, 13.4, 10.2), "ice_dark"), ("body_tail2", (6.4, 2.4, 7.4), (9.6, 7.4, 9.8), "wisp"),
        ("body_tail3", (7.2, 0, 8.2), (8.8, 2.8, 9.4), "wisp"), ("body_hem", (3.4, 19, 5), (12.6, 20.6, 11.6), "wisp"),
        # 兜帽裡只看得到一雙眼和下巴骨
        ("head_hood", (4.2, 33.6, 5.4), (11.8, 42.6, 12), "fur"), ("head_drape_l", (3.4, 30, 6.4), (4.6, 39, 11.6), "fur"), ("head_drape_r", (11.4, 30, 6.4), (12.6, 39, 11.6), "fur"),
        ("head_void", (5.2, 34.4, 5), (10.8, 40.4, 5.6), "ice_dark"),
        ("head_eye2_l", (5.8, 37.4, 4.6), (7.2, 38.6, 5.2), "eye"), ("head_eye2_r", (8.8, 37.4, 4.6), (10.2, 38.6, 5.2), "eye"),
        ("head_chin", (6.6, 34.4, 4.6), (9.4, 35.4, 5.2), "bone"),
        # 袖子＋骨手，右手提墓燈
        ("armL_sleeve", (-0.8, 24, 6), (3, 34.4, 10.4), "fur"), ("armL_hand", (-0.2, 21, 6.8), (2.2, 24.4, 9.4), "bone"),
        ("armR_sleeve", (13, 24, 6), (16.8, 34.4, 10.4), "fur"), ("armR_hand", (13.8, 21, 6.8), (16.2, 24.4, 9.4), "bone"),
        ("weapon_chain", (15.2, 15, 7.6), (16, 21.4, 8.4), "brass"), ("weapon_cap", (13.8, 14, 6.4), (17.4, 15.4, 9.6), "brass"),
        ("weapon_lantern", (14, 8.6, 6.6), (17.2, 14.2, 9.4), "glow"), ("weapon_base", (13.8, 7.6, 6.4), (17.4, 8.8, 9.6), "brass")],
    pivots={"armL": (1.2, 34, 8), "armR": (14.8, 34, 8), "weapon": (15.6, 21, 8)})

BOSSES["graveknight"] = variant("draugr",
    colors={"hide": (58, 60, 70), "hide_dark": (36, 36, 44), "skin": (88, 92, 104), "skin_dark": (34, 34, 40),
            "tusk": (196, 190, 172), "cloth": (52, 36, 66), "iron": (84, 88, 100), "bristle": (30, 30, 36),
            "eye": (120, 250, 236), "nose": (26, 26, 32), "wood": (60, 46, 40)},
    newcolors={"steel": ((150, 160, 174), "metal"), "soul": ((110, 236, 226), "plain"), "rust": ((96, 64, 48), "metal")},
    drop=("weapon_", "armL_shield", "armL_boss", "head_helmhorn", "body_rust", "body_buckle"),
    extra=[
        # 頭盔眼縫透出魂火，頭頂破羽飾
        ("head_visor", (4.6, 37.6, 1.6), (11.4, 38.8, 2.4), "soul"), ("head_plume", (7.2, 43.6, 4), (8.8, 47.6, 11), "cloth"),
        ("head_crest2", (6.8, 44, 3.6), (9.2, 45, 10), "iron"),
        # 胸甲裂縫的魂光、破披風下擺、肋骨裂口
        ("body_crack", (7.2, 26, 3.6), (8.8, 34, 4.2), "soul"), ("body_cloak2", (2.6, 12, 12.6), (13.4, 16.4, 13.8), "cloth"),
        ("body_tasset_l", (2.4, 16, 4.2), (7.6, 22.6, 11.8), "iron"), ("body_tasset_r", (8.4, 16, 4.2), (13.6, 22.6, 11.8), "iron"),
        ("body_chain", (2.6, 22.4, 3.8), (13.4, 24, 4.4), "rust"),
        # 雙手大劍
        ("weapon_pommel", (14.6, 8.6, 7), (16.4, 10.4, 8.8), "iron"), ("weapon_grip", (14.9, 10, 7.3), (16.1, 17.6, 8.5), "wood"),
        ("weapon_guard", (12.2, 17.4, 6.6), (18.8, 19, 9.2), "iron"), ("weapon_blade", (14.1, 19, 7.4), (16.9, 44, 8.4), "steel"),
        ("weapon_fuller", (15, 20, 7.1), (16, 40, 7.5), "soul"), ("weapon_tip", (14.7, 43.8, 7.5), (16.3, 47.4, 8.3), "steel")])


MEANDER = ["11111110", "10000010", "10111010", "10101010", "10100010", "10111110", "10000000", "11111111"]


def tile_image(rgb, seed, kind="plain"):
    """一個色塊：底色加細緻雜訊；kind 可加紋路（fur 毛流、vein 血管肌理、meander 希臘回紋、scar 傷疤、stone 裂紋、metal 金屬刷紋）。"""
    rnd = random.Random(seed)
    img = Image.new("RGB", (TILE, TILE))
    px = img.load()
    streak = [rnd.randint(-22, 22) for _ in range(TILE)]
    for y in range(TILE):
        for x in range(TILE):
            n = rnd.randint(-10, 10)
            if kind == "fur":
                n += streak[x] + (8 if (x * 3 + y) % 7 == 0 else 0)      # 直向毛流
            elif kind == "vein":
                n += 14 if (x + y * 2) % 9 == 0 else (-12 if (x * 2 - y) % 11 == 0 else 0)
            elif kind == "metal":
                n += streak[y] // 2
            elif kind == "stone":
                n += -26 if (x * 5 + y * 3) % 13 == 0 else 0
            elif kind == "scale":
                n += -30 if (x + y) % 4 == 0 or (x - y) % 4 == 0 else (8 if (x * 3 + y * 5) % 11 == 0 else 0)   # 菱形鱗片
            elif kind == "rot":
                n += -34 if (x * 7 + y * 3) % 10 < 2 else (14 if (x + y * 5) % 9 == 0 else 0)   # 腐朽斑駁
            edge = 0.86 if x in (0, TILE - 1) or y in (0, TILE - 1) else 1.0
            c = [max(0, min(255, int((v + n) * edge))) for v in rgb]
            if kind == "meander":
                on = MEANDER[y % 8][x % 8] == "1"
                c = [int(v * (1.0 if on else 0.42)) for v in rgb]
            elif kind == "scar" and 5 <= y <= 9 and abs(x - y - 2) <= 1:
                c = [min(255, int(v * 1.5) + 40) for v in rgb]
            px[x, y] = tuple(c)
    return img


def atlas(colors):
    names = list(colors)
    cols = 4
    rows = max(1, math.ceil(len(names) / cols))
    img = Image.new("RGBA", (cols * TILE, rows * TILE), (0, 0, 0, 0))
    where = {}
    for i, n in enumerate(names):
        tx, ty = i % cols, i // cols
        col = colors[n]
        kind = "plain"
        if len(col) == 2 and isinstance(col[1], str):
            col, kind = col
        img.paste(tile_image(col, i * 7 + 3, kind), (tx * TILE, ty * TILE))
        where[n] = (tx * TILE, ty * TILE)
    return img, where


FACES = ["north", "east", "south", "west", "up", "down"]


def build(bid, spec):
    colors, parts = spec["colors"], spec["parts"]
    if spec.get("big"):      # 超過 40 像素的大方塊先切成幾塊（遊戲模型每軸最多 48）
        np_ = []
        for p in parts:
            name, f, t, g = p[:4]
            nx, ny, nz = [max(1, math.ceil((t[k] - f[k]) / 40)) for k in range(3)]
            if (nx, ny, nz) == (1, 1, 1):
                np_.append(p); continue
            for ix in range(nx):
                for iy in range(ny):
                    for iz in range(nz):
                        ff = (f[0] + (t[0] - f[0]) * ix / nx, f[1] + (t[1] - f[1]) * iy / ny, f[2] + (t[2] - f[2]) * iz / nz)
                        tt = (f[0] + (t[0] - f[0]) * (ix + 1) / nx, f[1] + (t[1] - f[1]) * (iy + 1) / ny, f[2] + (t[2] - f[2]) * (iz + 1) / nz)
                        np_.append((f"{name}.{ix}{iy}{iz}", ff, tt, g) + tuple(p[4:]))
        parts = np_
    import texkit
    detailed = texkit.wants(bid)          # 野怪：每面獨立、依材質畫紋路的細緻貼圖（texkit.py）
    if detailed:
        img, fuv = texkit.paint(bid, colors, parts)
    else:
        img, where = atlas(colors)
    W, H = img.size
    elems = []
    for idx, p in enumerate(parts):
        name, f, t, g = p[:4]
        rot = p[4] if len(p) > 4 else None
        if detailed:
            uv = fuv[idx]
            faces = {fc: {"uv": [uv[fc][0] / W * 16, uv[fc][1] / H * 16, uv[fc][2] / W * 16, uv[fc][3] / H * 16],
                          "texture": "#0"} for fc in FACES}
        else:
            u, v = where[g]
            uv = [u, v, u + TILE, v + TILE]                       # Blockbench 用像素
            guv = [u / W * 16, v / H * 16, (u + TILE) / W * 16, (v + TILE) / H * 16]   # 遊戲模型的 UV 是 0~16 的比例，不是像素
            faces = {fc: {"uv": guv, "texture": "#0"} for fc in FACES}
        e = {
            "name": name,
            "from": [f[0], f[1] + Y_OFF, f[2]], "to": [t[0], t[1] + Y_OFF, t[2]],
            "faces": faces,
            "bb_uv": uv,
        }
        if rot:
            e["rotation"] = {"angle": rot[1], "axis": rot[0], "origin": [rot[2][0], rot[2][1] + Y_OFF, rot[2][2]]}
        if not spec.get("big"):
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
    big = spec.get("big", False)
    if not big:
        json.dump(game, open(os.path.join(PACK, "models", "item", f"boss_{bid}.json"), "w"), indent=1)
        json.dump({"model": {"type": "minecraft:model", "model": f"magicsurvival:item/boss_{bid}"}},
                  open(os.path.join(PACK, "items", f"boss_{bid}.json"), "w"), indent=1)
    # 骨架：每根骨頭一個獨立模型，遊戲裡各自擺動。
    # 大型首領：超過遊戲模型 −16～32 的限制時，自動把骨頭沿長軸切成 <骨>、<骨>Z1、<骨>Z2…（共用同一個關節），
    # 每一塊再各自平移回限制範圍內，並把平移量寫進骨架檔（offset，單位：格）。
    bones = {}
    for e in game["elements"]:
        bones.setdefault(e["name"].split("_")[0], []).append(e)

    def extent(els, ax):
        return max(e["to"][ax] for e in els) - min(e["from"][ax] for e in els)

    def split(els):
        for ax in (1, 0, 2):
            if extent(els, ax) > 47.9:
                srt = sorted(els, key=lambda e: e["from"][ax] + e["to"][ax])
                out, cur, lo, hi = [], [], None, None
                for e in srt:
                    if cur and max(hi, e["to"][ax]) - min(lo, e["from"][ax]) > 47.9:
                        out.append(cur); cur = []; lo = hi = None
                    cur.append(e)
                    lo = e["from"][ax] if lo is None else min(lo, e["from"][ax])
                    hi = e["to"][ax] if hi is None else max(hi, e["to"][ax])
                out.append(cur)
                res = []
                for c in out: res.extend(split(c))
                return res
        return [els]

    def shift(els):
        off = [0, 0, 0]
        for ax in range(3):
            lo = min(e["from"][ax] for e in els); hi = max(e["to"][ax] for e in els)
            if lo < -16 or hi > 32:
                off[ax] = round((lo + hi) / 2 - 8, 3)
                assert hi - off[ax] <= 32 and lo - off[ax] >= -16, (bid, ax, lo, hi)
        return off

    rig = []
    for bone, els0 in bones.items():
        for i, els in enumerate(split(els0)):
            nm = bone if i == 0 else f"{bone}Z{i}"
            off = shift(els)
            sh = []
            for e in els:
                e2 = dict(e)
                e2["from"] = [e["from"][k] - off[k] for k in range(3)]
                e2["to"] = [e["to"][k] - off[k] for k in range(3)]
                if "rotation" in e:
                    r = dict(e["rotation"]); r["origin"] = [r["origin"][k] - off[k] for k in range(3)]
                    e2["rotation"] = r
                sh.append(e2)
            for e in sh:
                for c in e["from"] + e["to"]:
                    assert -16 <= c <= 32, (bid, e["name"], c)
            m = {**game, "elements": sh}
            json.dump(m, open(os.path.join(PACK, "models", "item", f"boss_{bid}_{nm.lower()}.json"), "w"), indent=1)
            json.dump({"model": {"type": "minecraft:model", "model": f"magicsurvival:item/boss_{bid}_{nm.lower()}"}},
                      open(os.path.join(PACK, "items", f"boss_{bid}_{nm.lower()}.json"), "w"), indent=1)
            pv = spec.get("pivots", {}).get(bone, (8, 8 - Y_OFF, 8))
            ent = {"bone": nm, "pivot": [(pv[0] - 8) / 16, (pv[1] + Y_OFF - 8) / 16, (pv[2] - 8) / 16]}
            if any(off): ent["offset"] = [off[0] / 16, off[1] / 16, off[2] / 16]
            rig.append(ent)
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
              "faces": {k: {"uv": e["bb_uv"][k] if isinstance(e["bb_uv"], dict) else e["bb_uv"], "texture": 0} for k in e["faces"]},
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
    if not big:
        json.dump(bb, open(os.path.join(ART, f"boss_{bid}.bbmodel"), "w"), ensure_ascii=False)
    if detailed:
        texkit.preview(os.path.join(ART, f"boss_{bid}_preview.png"), elems, img, Y_OFF)
    else:
        preview(bid, elems, img, spec)


def preview(bid, elems, img, spec=None):
    """預覽：兩個角度並排（正面偏左、背面偏右），平面著色，自動縮放到填滿畫面。"""
    spec = spec or {}
    PW, PH = spec.get("psize", (760, 560))
    out = Image.new("RGB", (PW, PH), (62, 66, 82))
    views = []
    for k, yaw in enumerate((-35, 145)):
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
                for a_, b_, c_ in q:
                    x = (xs[a_] - 8); y = ys[b_] - Y_OFF; z = (zs[c_] - 8)
                    x2 = x * math.cos(ya) + z * math.sin(ya)
                    z2 = -x * math.sin(ya) + z * math.cos(ya)
                    y2 = y * math.cos(pa) - z2 * math.sin(pa)
                    z3 = y * math.sin(pa) + z2 * math.cos(pa)
                    pts.append((x2, y2, z3))
                n = norm[fc]
                nx = n[0] * math.cos(ya) + n[2] * math.sin(ya)
                nz = -n[0] * math.sin(ya) + n[2] * math.cos(ya)
                nz3 = n[1] * math.sin(pa) + nz * math.cos(pa)
                if nz3 > 0:
                    continue
                light = 0.55 + 0.45 * max(0, n[1] * 0.8 + nx * -0.3 + nz3 * -0.6)
                polys.append((sum(p[2] for p in pts) / 4, pts, tuple(int(c * min(1.1, light)) for c in col)))
        polys.sort(key=lambda a_: -a_[0])
        views.append(polys)
    xs_ = [p[0] for v in views for _, pts, _ in v for p in pts]
    ys_ = [p[1] for v in views for _, pts, _ in v for p in pts]
    w, h = max(xs_) - min(xs_), max(ys_) - min(ys_)
    S = min((PW / 2 - 40) / max(w, 1), (PH - 60) / max(h, 1))
    mx_, my_ = (max(xs_) + min(xs_)) / 2, min(ys_)
    d = ImageDraw.Draw(out)
    for k, polys in enumerate(views):
        for _, pts, c in polys:
            d.polygon([(PW / 4 + k * PW / 2 + (p[0] - mx_) * S, PH - 30 - (p[1] - my_) * S) for p in pts], fill=c, outline=(0, 0, 0))
    out.save(os.path.join(ART, f"boss_{bid}_preview.png"))


if __name__ == "__main__":
    import sys
    for bid, spec in BOSSES.items():
        if len(sys.argv) > 1 and bid not in sys.argv[1:]:
            continue
        build(bid, spec)
        print("ok", bid, len(spec["parts"]), "cubes")
