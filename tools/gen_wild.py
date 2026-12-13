#!/usr/bin/env python3
"""野怪模型第三批（12/13）：把還借原版外觀的野怪全部補上自製模型。
沿用 gen_boss.py 的做法（方塊＋色塊貼圖、骨頭名稱前綴決定跟著哪根骨頭動），風格比照第一批野怪。
座標：x、z 以 8 為中心，y 從腳底 0 往上，前方是 −z；1 像素＝1/16 格（模型倍率 1.0 時）。
執行：python3 tools/gen_wild.py [id ...]
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import gen_boss as G

B = {}


def C(n, c, s, g):
    """以中心點＋尺寸建方塊。"""
    return (n, (c[0] - s[0] / 2, c[1] - s[1] / 2, c[2] - s[2] / 2), (c[0] + s[0] / 2, c[1] + s[1] / 2, c[2] + s[2] / 2), g)


def CM(bl, br, n, c, s, g):
    """左右一對：左邊放在 c（x < 8），右邊鏡射；bl/br 是左右的骨頭名稱。"""
    return [C(f"{bl}_{n}", c, s, g), C(f"{br}_{n}", (16 - c[0], c[1], c[2]), s, g)]


def S(bone, n, c, s, g):
    """同一根骨頭上左右對稱的一對。"""
    return [C(f"{bone}_{n}_l", c, s, g), C(f"{bone}_{n}_r", (16 - c[0], c[1], c[2]), s, g)]


def flat(*xs):
    out = []
    for x in xs:
        out.extend(x if isinstance(x, list) else [x])
    return out


# ============================================================ 人形骨架
def biped(leg_h, torso_h, torso_w, torso_d, hip_x, leg_w, arm_w, arm_len, head, cols, arm_x=None, hand=True):
    """回傳 (parts, pivots)。cols：leg、foot、torso、arm、hand、head 的顏色群組名稱。"""
    lc, fc, tc, ac, hc, hdc = (cols[k] for k in ("leg", "foot", "torso", "arm", "hand", "head"))
    zc = 8
    ax = arm_x if arm_x is not None else 8 - torso_w / 2 - arm_w / 2 + 0.2
    sh_y = leg_h + torso_h - 1
    parts = flat(
        CM("legL", "legR", "thigh", (8 - hip_x, leg_h * 0.72, zc), (leg_w, leg_h * 0.56, leg_w), lc),
        CM("legL", "legR", "shin", (8 - hip_x, leg_h * 0.3, zc), (leg_w * 0.88, leg_h * 0.42, leg_w * 0.88), lc),
        CM("legL", "legR", "foot", (8 - hip_x, 1, zc - 0.8), (leg_w + 0.6, 2, leg_w + 2), fc),
        C("body_torso", (8, leg_h + torso_h / 2, zc), (torso_w, torso_h, torso_d), tc),
        CM("armL", "armR", "up", (ax, sh_y - arm_len * 0.27, zc), (arm_w, arm_len * 0.56, arm_w), ac),
        CM("armL", "armR", "low", (ax, sh_y - arm_len * 0.72, zc), (arm_w * 0.9, arm_len * 0.4, arm_w * 0.9), ac),
    )
    if hand:
        parts += CM("armL", "armR", "hand", (ax, sh_y - arm_len - 1, zc), (arm_w + 0.4, 2.4, arm_w + 0.4), hc)
    hy = leg_h + torso_h
    parts.append(C("head_head", (8, hy + head[1] / 2, zc - 0.5), head, hdc))
    piv = {"legL": (8 - hip_x, leg_h, zc), "legR": (8 + hip_x, leg_h, zc), "armL": (ax, sh_y, zc), "armR": (16 - ax, sh_y, zc),
           "head": (8, hy, zc), "weapon": (16 - ax, sh_y - arm_len - 1, zc)}
    return parts, piv


# ============================================================ 四足骨架（前腳＝armL/armR、後腳＝legL/legR）
def quad(body_len, body_h, body_w, leg_h, leg_w, cols, leg_x=None, front_z=None, hind_z=None, body_y=None):
    lc, fc, bc = cols["leg"], cols["foot"], cols["body"]
    lx = leg_x if leg_x is not None else body_w / 2 - leg_w / 2
    z0, z1 = 8 - body_len / 2, 8 + body_len / 2
    fz = front_z if front_z is not None else z0 + leg_w * 0.9
    hz = hind_z if hind_z is not None else z1 - leg_w * 0.9
    by = body_y if body_y is not None else leg_h
    parts = flat(
        CM("armL", "armR", "up", (8 - lx, leg_h * 0.68, fz), (leg_w, leg_h * 0.64 + 1, leg_w), lc),
        CM("armL", "armR", "low", (8 - lx, leg_h * 0.25, fz), (leg_w * 0.86, leg_h * 0.4, leg_w * 0.86), lc),
        CM("armL", "armR", "paw", (8 - lx, 0.8, fz - 0.5), (leg_w + 0.6, 1.6, leg_w + 1.2), fc),
        CM("legL", "legR", "up", (8 - lx, leg_h * 0.68, hz), (leg_w + 0.6, leg_h * 0.64 + 1, leg_w + 0.8), lc),
        CM("legL", "legR", "low", (8 - lx, leg_h * 0.25, hz), (leg_w * 0.86, leg_h * 0.4, leg_w * 0.86), lc),
        CM("legL", "legR", "paw", (8 - lx, 0.8, hz - 0.5), (leg_w + 0.6, 1.6, leg_w + 1.2), fc),
        C("body_core", (8, by + body_h / 2, 8), (body_w, body_h, body_len), bc),
    )
    piv = {"armL": (8 - lx, leg_h + 0.5, fz), "armR": (8 + lx, leg_h + 0.5, fz),
           "legL": (8 - lx, leg_h + 0.5, hz), "legR": (8 + lx, leg_h + 0.5, hz)}
    return parts, piv


# ============================================================ 地下：墓窟遺骸（持劍、持弓）
def crypt(weapon):
    spec = G.variant("frostwalker",
        colors={"ice": (196, 186, 160), "ice_dark": (120, 108, 88), "bone": (216, 206, 178), "cloth": (88, 74, 58),
                "eye": (255, 210, 120), "fur": (70, 60, 50), "wood": (96, 72, 50)},
        newcolors={"rust": ((104, 96, 90), "metal"), "steel": ((170, 172, 180), "metal"), "string": ((220, 214, 196), "plain")},
        drop=("head_spike", "head_crown", "body_shard", "body_mantle", "weapon_"),
        extra=[
            # 生鏽的半盔、破布條、斷掉的肋骨
            ("head_helm", (4.6, 39.6, 5), (11.4, 42.4, 11.4), "rust"), ("head_helmrim", (4.2, 39.2, 4.6), (11.8, 40.2, 11.8), "rust"),
            ("head_dent", (9, 41.6, 4.6), (10.6, 42.6, 6), "ice_dark"),
            ("body_rag", (4.4, 31, 4.8), (11.6, 34.6, 5.8), "fur"), ("body_ragtail", (5.6, 16, 5.6), (8.4, 22, 6.4), "fur"),
            ("body_spine", (7.2, 22, 10.4), (8.8, 34, 11.2), "bone"),
            ("body_belt", (3.8, 21.4, 5.6), (12.2, 23, 10.6), "cloth"),
            ("armL_bracer", (-0.8, 20, 6.2), (2.4, 22.6, 9.8), "rust"),
        ])
    if weapon == "sword":
        spec["parts"] += [("weapon_grip", (14.9, 14, 7.3), (16.1, 19, 8.5), "wood"),
                          ("weapon_guard", (13.4, 18.6, 6.8), (17.6, 19.8, 9), "rust"),
                          ("weapon_blade", (14.6, 19.6, 7.5), (16.4, 34, 8.3), "steel"),
                          ("weapon_notch", (16.2, 26, 7.5), (16.8, 27.4, 8.3), "ice_dark"),
                          ("weapon_tip", (14.9, 33.8, 7.6), (16.1, 36, 8.2), "steel")]
    else:
        spec["parts"] += [("weapon_grip", (14.8, 16, 7.2), (16.2, 20, 8.8), "wood"),
                          ("weapon_limbu", (15, 20, 7.4), (16, 28, 8.6), "wood"), ("weapon_limbu2", (15, 27.4, 8.4), (16, 31, 9.8), "wood"),
                          ("weapon_limbd", (15, 8, 7.4), (16, 16, 8.6), "wood"), ("weapon_limbd2", (15, 5, 8.4), (16, 8.6, 9.8), "wood"),
                          ("weapon_string", (15.3, 5.6, 9.8), (15.7, 30.4, 10.2), "string"),
                          ("body_quiver", (9.4, 24, 10.6), (12.4, 34, 13), "cloth"),
                          ("body_arrows", (9.8, 33.6, 11), (12, 37, 12.6), "rust")]
    return spec


B["cryptsword"] = crypt("sword")
B["cryptarcher"] = crypt("bow")

# ============================================================ 冥府獄卒：焦黑骨骸＋籠盔、鐵鍊、鑰匙圈、石劍
B["netherjailer"] = G.variant("frostwalker",
    colors={"ice": (52, 50, 54), "ice_dark": (28, 26, 30), "bone": (70, 66, 68), "cloth": (92, 36, 30),
            "eye": (255, 120, 50), "fur": (60, 30, 28), "wood": (72, 56, 44)},
    newcolors={"iron": ((92, 92, 100), "metal"), "stone": ((120, 116, 112), "stone"), "brass": ((170, 130, 60), "metal"),
               "ember": ((255, 140, 40), "plain")},
    drop=("head_spike", "head_crown", "body_shard", "body_mantle", "weapon_"),
    extra=[
        # 籠子頭盔：四根直條＋頂環
        ("head_cage1", (4.4, 34.6, 4.6), (5.4, 42, 5.6), "iron"), ("head_cage2", (10.6, 34.6, 4.6), (11.6, 42, 5.6), "iron"),
        ("head_cage3", (7.5, 34.6, 4.4), (8.5, 42, 5.4), "iron"), ("head_cage4", (4.4, 34.6, 10.4), (11.6, 42, 11.4), "iron"),
        ("head_cagetop", (4.2, 41.6, 4.4), (11.8, 43, 11.6), "iron"), ("head_cagering", (7.2, 42.8, 7.2), (8.8, 44.4, 8.8), "iron"),
        # 獄卒披巾、腰間鑰匙圈、鎖鏈
        ("body_tabard", (5, 14, 5.2), (11, 30, 5.8), "cloth"), ("body_tabardmark", (7, 24, 4.9), (9, 27, 5.3), "ember"),
        ("body_chainx", (3.6, 26, 5.4), (12.4, 27.2, 6), "iron"), ("body_chainx2", (3.6, 29, 10.2), (12.4, 30.2, 10.8), "iron"),
        ("body_keyring", (2.4, 18, 6.6), (4.2, 21.4, 9.4), "brass"), ("body_key", (2.6, 15, 7.4), (3.6, 18.2, 8.6), "brass"),
        ("body_pauldl", (0.4, 32, 6), (4.4, 35.4, 10.4), "iron"), ("body_pauldr", (11.6, 32, 6), (15.6, 35.4, 10.4), "iron"),
        ("armL_shackle", (-1, 19.6, 6.2), (2.6, 21.4, 9.8), "iron"), ("armL_chainhang", (0.2, 13, 7.4), (1.4, 19.8, 8.6), "iron"),
        # 石劍：寬厚的石片
        ("weapon_grip", (14.9, 13, 7.3), (16.1, 19, 8.5), "wood"), ("weapon_guard", (13.2, 18.6, 6.6), (17.8, 20, 9.2), "iron"),
        ("weapon_blade", (14.2, 19.8, 7.2), (16.8, 36, 8.6), "stone"), ("weapon_crack", (15.2, 25, 7), (16, 31, 7.3), "ember"),
    ])

# ============================================================ 迷失的矮人礦工
_p, _v = biped(9, 11, 13, 8, 3.2, 4.6, 3.6, 10.5, (10, 8, 8),
               dict(leg="pants", foot="boot", torso="shirt", arm="skin", hand="glove", head="skin"))
B["lostdwarf"] = dict(
    colors={"skin": ((200, 150, 120), "vein"), "pants": ((84, 70, 58), "fur"), "boot": ((52, 40, 34), "plain"),
            "shirt": ((110, 76, 50), "fur"), "glove": ((70, 52, 40), "fur"), "beard": ((172, 92, 50), "fur"),
            "helm": ((134, 130, 120), "metal"), "candle": ((236, 220, 170), "plain"), "flame": ((255, 210, 90), "plain"),
            "eye": ((40, 30, 30), "plain"), "wood": ((110, 80, 52), "metal"), "iron": ((150, 152, 160), "metal"),
            "ore": ((90, 200, 220), "plain"), "belt": ((60, 44, 34), "plain"), "brass": ((200, 160, 70), "metal")},
    pivots=_v,
    parts=_p + [
        ("head_nose", (7, 23.4, 1.4), (9, 26, 2.6), "skin"),
        ("head_eye_l", (5.4, 25.6, 3.3), (6.8, 26.6, 3.7), "eye"), ("head_eye_r", (9.2, 25.6, 3.3), (10.6, 26.6, 3.7), "eye"),
        ("head_brow", (4.6, 26.4, 3.1), (11.4, 27.6, 3.8), "beard"),
        ("head_beard", (3.6, 17, 2.2), (12.4, 24.2, 5), "beard"), ("head_beard2", (5, 13.4, 2.6), (11, 17.4, 4.6), "beard"),
        ("head_beardtip", (6.6, 11, 3), (9.4, 13.8, 4.4), "beard"), ("head_braid_l", (3.4, 14, 3.4), (5, 18, 4.8), "brass"),
        ("head_helm", (2.6, 27, 2.8), (13.4, 30.6, 12.4), "helm"), ("head_helmtop", (4, 30.4, 4.4), (12, 32, 11), "helm"),
        ("head_candle", (7, 31.6, 4), (9, 35, 6), "candle"), ("head_flame", (7.3, 34.8, 4.3), (8.7, 36.6, 5.7), "flame"),
        ("head_brim", (2.2, 26.6, 2), (13.8, 27.6, 4.4), "helm"),
        ("body_belt", (1.2, 9.6, 3.6), (14.8, 11.6, 12.4), "belt"), ("body_buckle", (6.4, 9.4, 3.2), (9.6, 11.8, 3.8), "brass"),
        ("body_belly", (2, 11.6, 3.2), (14, 16, 4.2), "shirt"),
        ("body_pack", (3, 11, 12), (13, 21, 15.6), "pants"), ("body_ore", (4, 19.6, 12.4), (8, 22.4, 15), "ore"),
        ("body_ore2", (8.6, 20, 12.6), (11.4, 22.8, 14.6), "ore"), ("body_rope", (2, 13, 12.2), (14, 14.2, 13), "wood"),
        ("weapon_haft", (14.6, -1, 7.4), (15.8, 14, 8.6), "wood"),
        ("weapon_head", (12, 13, 7.2), (18.4, 14.8, 8.8), "iron"), ("weapon_point", (17.8, 11.4, 7.4), (19.2, 13.4, 8.6), "iron"),
        ("weapon_point2", (11, 11.8, 7.4), (12.4, 13.6, 8.6), "iron"),
    ])
# 鎬子的握把從手往下（武器關節在手），調整成握在手中、鎬頭朝上
B["lostdwarf"]["parts"] = [p if not p[0].startswith("weapon_") else
                           (p[0], (p[1][0], p[1][1] + 7, p[1][2]), (p[2][0], p[2][1] + 7, p[2][2]), p[3]) for p in B["lostdwarf"]["parts"]]

# ============================================================ 孢子菇人
_p, _v = biped(14, 12, 9, 7, 2.4, 3.8, 3, 11, (8, 6, 7),
               dict(leg="stalk", foot="root", torso="stalk", arm="stalk_dark", hand="root", head="gill"))
B["sporeshroom"] = dict(
    colors={"stalk": ((222, 212, 186), "fur"), "stalk_dark": ((186, 172, 144), "fur"), "root": ((120, 100, 76), "fur"),
            "gill": ((196, 160, 140), "vein"), "cap": ((170, 52, 70), "vein"), "cap_dark": ((112, 32, 52), "vein"),
            "spot": ((242, 236, 210), "plain"), "spore": ((176, 230, 120), "plain"), "eye": ((255, 240, 140), "plain"),
            "moss": ((96, 130, 64), "fur"), "void": ((40, 28, 30), "plain")},
    pivots=_v,
    parts=_p + [
        # 傘蓋：兩層＋白斑，罩住頭
        ("head_cap", (-1, 31, -1.6), (17, 35.6, 16.6), "cap"), ("head_cap2", (1.4, 35.4, 0.8), (14.6, 39.2, 14.2), "cap"),
        ("head_cap3", (4.4, 39, 3.8), (11.6, 41.6, 11.2), "cap_dark"), ("head_rim", (-1.4, 30, -2), (17.4, 31.2, 17), "gill"),
        ("head_spot1", (2, 35.6, 2.4), (5, 36.2, 5.4), "spot"), ("head_spot2", (10, 37.2, 3), (13, 37.8, 6), "spot"),
        ("head_spot3", (6, 39.4, 8), (9, 40, 10.6), "spot"), ("head_spot4", (11.6, 35.6, 11), (14.4, 36.2, 13.6), "spot"),
        ("head_spot5", (-1.2, 32, 7), (-0.6, 34.4, 9.6), "spot"), ("head_spot6", (16.6, 32.4, 4), (17.2, 34.6, 6.6), "spot"),
        ("head_face", (5, 27, 3.6), (11, 30.6, 4.1), "void"),
        ("head_eye_l", (5.6, 28.4, 3.3), (7.2, 29.8, 3.8), "eye"), ("head_eye_r", (8.8, 28.4, 3.3), (10.4, 29.8, 3.8), "eye"),
        # 身上的小菇、孢子囊、青苔
        ("body_moss", (3.6, 14, 4.4), (12.4, 16.4, 11.6), "moss"),
        ("body_shroom1", (2.2, 22, 6), (4, 24, 8), "cap"), ("body_shroom1s", (2.8, 20, 6.6), (3.6, 22.2, 7.4), "stalk"),
        ("body_shroom2", (11, 24.4, 11), (14, 26.4, 13.6), "cap"), ("body_shroom2s", (12, 22, 11.8), (13, 24.6, 12.8), "stalk"),
        ("body_sac", (5.4, 18, 3.6), (10.6, 23, 4.8), "spore"), ("body_sac2", (6.4, 23.6, 11.4), (9.6, 26.6, 12.6), "spore"),
        ("armR_shroom", (12.2, 18, 6.4), (14.6, 20.4, 9.4), "cap"),
    ])

# ============================================================ 穆斯貝爾火衛：亡骸騎士骨架換成黑曜岩甲＋炎劍
B["muspelguard"] = G.variant("graveknight",
    colors={"hide": (44, 34, 40), "hide_dark": (26, 20, 26), "skin": (80, 46, 36), "skin_dark": (30, 20, 22),
            "tusk": (255, 170, 60), "cloth": (150, 40, 26), "iron": (60, 48, 52), "bristle": (40, 26, 24),
            "eye": (255, 220, 90), "nose": (30, 18, 18), "wood": (70, 40, 30), "steel": (255, 150, 50),
            "soul": (255, 216, 90), "rust": (120, 60, 30)},
    newcolors={"lava": ((255, 96, 24), "metal"), "flame": ((255, 226, 110), "plain")},
    drop=("head_plume", "head_crest2"),
    extra=[
        ("head_horn_l", (2.4, 41, 4.4), (4.6, 46.4, 6.8), "lava"), ("head_horn_r", (11.4, 41, 4.4), (13.6, 46.4, 6.8), "lava"),
        ("head_horn2_l", (1.6, 45.6, 4.6), (3.2, 48, 6.4), "flame"), ("head_horn2_r", (12.8, 45.6, 4.6), (14.4, 48, 6.4), "flame"),
        ("head_flame", (6.4, 44, 5), (9.6, 47.8, 9), "flame"),
        ("body_core2", (6, 29, 3.4), (10, 33, 4), "lava"), ("body_seam_l", (3, 24, 3.6), (4, 33, 4.1), "lava"),
        ("body_seam_r", (12, 24, 3.6), (13, 33, 4.1), "lava"),
        ("weapon_flame1", (13.4, 30, 7.6), (14.2, 42, 8.2), "flame"), ("weapon_flame2", (16.8, 24, 7.6), (17.6, 38, 8.2), "flame"),
    ])

# ============================================================ 雷霆獨眼：巨人改成單一大眼、雷紋、戰斧
B["thundercyclops"] = G.variant("troll",
    colors={"skin": (150, 136, 120), "skin_dark": (106, 92, 80), "cloth": (60, 66, 104), "ice": (255, 236, 90),
            "tusk": (232, 226, 206), "eye": (255, 255, 200), "wood": (90, 66, 46), "club_ice": (150, 154, 166)},
    newcolors={"iris": ((70, 160, 255), "plain"), "pupil": ((20, 20, 30), "plain"), "steel": ((176, 182, 196), "metal"),
               "bolt": ((120, 220, 255), "plain")},
    drop=("head_eye_", "head_tusk", "body_spike", "body_skull", "body_neck_bones", "arm" + "L_spike", "armR_spike", "weapon_"),
    extra=[
        ("head_eyeball", (5.2, 38.6, -6.9), (10.8, 42.6, -6), "eye"), ("head_iris", (6.6, 39.4, -7.2), (9.4, 41.8, -6.6), "iris"),
        ("head_pupil", (7.4, 40, -7.5), (8.6, 41.2, -7), "pupil"), ("head_horn", (7, 43, -4), (9, 48, -1), "tusk"),
        ("head_hair", (4, 42.6, -2), (12, 44, 2.2), "cloth"),
        ("body_bolt1", (1, 33, 0.6), (3, 39, 1.1), "bolt"), ("body_bolt2", (2.6, 30, 0.6), (4.6, 34, 1.1), "bolt"),
        ("body_bolt3", (13, 33, 0.6), (15, 39, 1.1), "bolt"), ("body_bolt4", (11.4, 30, 0.6), (13.4, 34, 1.1), "bolt"),
        ("body_pelt", (-3.6, 38, 0.4), (6, 42, 14.6), "cloth"),
        ("armL_band", (-11.6, 24.4, 0.4), (-3.4, 26.4, 10.6), "bolt"), ("armR_band", (19.4, 24.4, 0.4), (27.6, 26.4, 10.6), "bolt"),
        ("weapon_haft", (23.4, 8, 4), (25.6, 40, 6.2), "wood"), ("weapon_bit", (25.4, 30, 3), (31, 41, 7.2), "steel"),
        ("weapon_bit2", (19, 32, 3.4), (23.6, 39, 6.8), "steel"), ("weapon_edge", (30.6, 29, 3.6), (31.8, 42, 6.6), "bolt"),
    ])

# ============================================================ 石心約頓：岩石巨人，胸口石心（弱點）
B["stonejotun"] = G.variant("troll",
    colors={"skin": (128, 124, 116), "skin_dark": (86, 82, 78), "cloth": (82, 106, 62), "ice": (110, 108, 102),
            "tusk": (196, 190, 176), "eye": (255, 170, 60), "wood": (100, 96, 90), "club_ice": (140, 136, 128)},
    newcolors={"core": ((255, 150, 50), "metal"), "moss": ((92, 128, 60), "fur"), "rock": ((150, 146, 138), "stone")},
    drop=("head_tusk", "body_spike", "body_skull", "body_neck_bones", "weapon_club_spike"),
    extra=[
        ("body_core", (5, 31, 0.4), (11, 37, 1.2), "core"), ("body_corerim", (4, 30, 0.8), (12, 38, 1.1), "rock"),
        ("body_crag1", (-3, 41, 4), (3, 47, 10), "rock"), ("body_crag2", (13, 41, 4), (19, 46, 10), "rock"),
        ("body_crag3", (5, 41, 8), (11, 48, 14), "rock"), ("body_moss", (-2.6, 40.6, 1.4), (18.6, 41.6, 13.6), "moss"),
        ("head_crag", (5, 42.6, -4), (11, 45.4, 1), "rock"), ("head_moss", (4.6, 42.4, -5), (11.4, 43.2, 1.6), "moss"),
        ("armL_crag", (-10, 38, 3), (-5, 43, 9), "rock"), ("armR_crag", (21, 38, 3), (26, 43, 9), "rock"),
        ("weapon_club_moss", (20.2, 43.6, 0.4), (28.8, 44.6, 9.6), "moss"),
    ])

# ============================================================ 虛空行者：細長、虛空斗篷、長手
_p, _v = biped(24, 13, 8, 4.6, 2, 3, 2.4, 22, (9, 9.6, 9.4),
               dict(leg="void", foot="void_dark", torso="void", arm="void", hand="void_dark", head="void"))
B["voidwalker"] = dict(
    colors={"void": ((30, 22, 40), "fur"), "void_dark": ((16, 12, 22), "plain"), "eye": ((210, 120, 255), "plain"),
            "glow": ((150, 70, 220), "plain"), "robe": ((52, 34, 70), "fur"), "star": ((236, 220, 255), "plain"),
            "bone": ((180, 170, 196), "plain")},
    pivots=_v,
    parts=_p + [
        ("head_eye_l", (4.6, 41.4, 2.4), (7.2, 42.6, 2.9), "eye"), ("head_eye_r", (8.8, 41.4, 2.4), (11.4, 42.6, 2.9), "eye"),
        ("head_crack", (7.4, 38.4, 2.5), (8.6, 40.8, 2.9), "glow"),
        ("head_horn_l", (3.4, 45.4, 5), (5, 48, 7), "bone"), ("head_horn_r", (11, 45.4, 5), (12.6, 48, 7), "bone"),
        ("body_robe", (3.2, 28, 5), (12.8, 37.6, 11.4), "robe"), ("body_robe2", (3.6, 14, 5.6), (12.4, 28.4, 10.8), "robe"),
        ("body_hem1", (3.4, 11, 5.8), (6, 14.2, 10.6), "robe"), ("body_hem2", (10, 9, 5.8), (12.6, 14.2, 10.6), "robe"),
        ("body_rune", (7, 26, 4.6), (9, 33, 5.1), "glow"), ("body_star1", (4, 20, 5.4), (5, 21, 5.8), "star"),
        ("body_star2", (10.6, 30, 4.8), (11.6, 31, 5.2), "star"), ("body_star3", (6, 16, 5.4), (7, 17, 5.8), "star"),
        ("body_collar", (2.6, 35.6, 4.4), (13.4, 37.8, 11.8), "void_dark"),
        ("armL_claw", (1.4, 9.6, 6.4), (3, 11.4, 9.6), "bone"), ("armR_claw", (13, 9.6, 6.4), (14.6, 11.4, 9.6), "bone"),
    ])

# ============================================================ 深淵守門者：無眼的深暗巨物，胸腔透出靈魂光
_p, _v = biped(16, 16, 15, 9, 3.6, 5, 4.6, 20, (11, 9, 9),
               dict(leg="flesh", foot="flesh_dark", torso="flesh", arm="flesh", hand="flesh_dark", head="flesh"))
B["abysskeeper"] = dict(
    colors={"flesh": ((20, 48, 58), "vein"), "flesh_dark": ((10, 28, 36), "vein"), "soul": ((60, 230, 220), "plain"),
            "bone": ((150, 170, 160), "plain"), "rib": ((40, 74, 80), "stone"), "spot": ((30, 120, 130), "plain")},
    pivots=_v,
    parts=_p + [
        ("body_rib1", (1.4, 22, 3.2), (14.6, 23.4, 3.8), "rib"), ("body_rib2", (1.4, 25.4, 3.2), (14.6, 26.8, 3.8), "rib"),
        ("body_rib3", (1.4, 28.8, 3.2), (14.6, 30.2, 3.8), "rib"), ("body_heart", (5.6, 23.4, 3.3), (10.4, 28.8, 3.7), "soul"),
        ("body_hump", (2, 28, 11.6), (14, 34, 14.2), "flesh_dark"), ("body_spot1", (3, 18, 12.4), (5, 20, 12.8), "spot"),
        ("body_spot2", (10.6, 21, 12.4), (12.6, 23, 12.8), "spot"), ("body_spot3", (6, 30, 14.1), (8.6, 32, 14.4), "spot"),
        ("head_mouth", (4.4, 32.6, 3.1), (11.6, 35, 3.7), "soul"), ("head_teeth", (4.8, 34.6, 3), (11.2, 35.4, 3.6), "bone"),
        ("head_brow", (2.2, 39, 2.6), (13.8, 41, 5), "flesh_dark"),
        ("head_horn_l", (0.4, 39, 6), (2.6, 46, 8.4), "rib"), ("head_horn_l2", (-1.4, 44, 6.4), (1, 48, 8.4), "soul"),
        ("head_horn_r", (13.4, 39, 6), (15.6, 46, 8.4), "rib"), ("head_horn_r2", (15, 44, 6.4), (17.4, 48, 8.4), "soul"),
        ("armL_claw", (-0.4, 8.2, 5.4), (2.6, 10, 7.4), "bone"), ("armR_claw", (13.4, 8.2, 5.4), (16.4, 10, 7.4), "bone"),
        ("armL_glow", (0.6, 20, 5.4), (1.8, 26, 5.8), "soul"), ("armR_glow", (14.2, 20, 5.4), (15.4, 26, 5.8), "soul"),
    ])

# ============================================================ 溺亡水鬼：泡水發白的亡者、海帶、藤壺、珊瑚矛
B["drownedghost"] = G.variant("frostwalker",
    colors={"ice": (112, 156, 150), "ice_dark": (64, 100, 104), "bone": (150, 190, 184), "cloth": (56, 86, 110),
            "eye": (170, 255, 240), "fur": (40, 70, 60), "wood": (110, 92, 70)},
    newcolors={"kelp": ((56, 120, 60), "fur"), "barnacle": ((214, 208, 190), "stone"), "coral": ((236, 100, 130), "plain"),
               "pale": ((150, 190, 186), "vein")},
    drop=("head_spike", "head_crown", "body_shard", "body_mantle", "body_rib", "weapon_"),
    extra=[
        ("body_shirt", (4.2, 24, 5.6), (11.8, 34, 10.6), "cloth"), ("body_tear", (5, 24, 5.3), (8, 27, 5.8), "pale"),
        ("body_kelp1", (3.6, 18, 10.4), (5.2, 32, 11.4), "kelp"), ("body_kelp2", (10.6, 20, 10.4), (12, 33, 11.2), "kelp"),
        ("body_barnacle1", (9.6, 30, 5.2), (11.4, 31.6, 5.8), "barnacle"), ("body_barnacle2", (4.6, 28, 5.2), (6, 29.4, 5.8), "barnacle"),
        ("head_hair", (4.6, 37, 10.4), (11.4, 41, 12), "kelp"), ("head_hair2", (5.4, 31, 10.8), (7.4, 37.4, 11.8), "kelp"),
        ("head_hair3", (8.8, 32, 10.8), (10.8, 37.4, 11.8), "kelp"), ("head_hairtop", (4.6, 40.4, 5.4), (11.4, 41.6, 11.4), "kelp"),
        ("head_barnacle", (9.6, 38, 4.6), (11.2, 39.6, 5.4), "barnacle"),
        ("armL_kelp", (-0.4, 18, 9.2), (1, 26, 10), "kelp"),
        ("weapon_haft", (15, 6, 7.4), (16, 36, 8.4), "wood"), ("weapon_prong1", (14.2, 35, 7.6), (14.8, 41, 8.2), "coral"),
        ("weapon_prong2", (15.2, 35.6, 7.6), (15.8, 43, 8.2), "coral"), ("weapon_prong3", (16.2, 35, 7.6), (16.8, 41, 8.2), "coral"),
        ("weapon_bind", (14.2, 33.4, 7.2), (16.8, 35.2, 8.8), "kelp"),
    ])

# ============================================================ 試煉風靈：飄浮的風之核心＋旋轉氣流環（wisp 會繞 Y 軸轉）
B["trialwind"] = dict(
    colors={"core": ((176, 236, 255), "plain"), "wind": ((150, 200, 230), "fur"), "wind2": ((210, 236, 250), "fur"),
            "stone": ((120, 130, 150), "stone"), "eye": ((255, 255, 255), "plain"), "rune": ((90, 220, 210), "plain"),
            "dark": ((60, 76, 100), "stone")},
    pivots={"head": (8, 20, 8), "wisp": (8, 10, 8), "armL": (2, 18, 8), "armR": (14, 18, 8), "tail": (8, 10, 8)},
    parts=[
        C("body_core", (8, 14, 8), (6, 6, 6), "core"), C("body_corecage", (8, 14, 8), (7.4, 1.2, 7.4), "dark"),
        C("body_shell1", (8, 17.6, 8), (8, 1.6, 8), "stone"), C("body_shell2", (8, 10.4, 8), (7, 1.6, 7), "stone"),
        C("body_rune1", (8, 14, 4.4), (2, 3, 0.6), "rune"), C("body_rune2", (8, 14, 11.6), (2, 3, 0.6), "rune"),
        C("head_head", (8, 23.6, 7.6), (7, 6, 6.6), "stone"), C("head_brow", (8, 25.6, 4.2), (7.6, 1.4, 1.4), "dark"),
        C("head_eye_l", (6.2, 23.4, 4.2), (1.6, 1.4, 0.6), "eye"), C("head_eye_r", (9.8, 23.4, 4.2), (1.6, 1.4, 0.6), "eye"),
        C("head_crest", (8, 28, 8.6), (2, 3, 4), "wind2"), C("head_crest2", (8, 30, 10), (1.4, 2.6, 2.6), "wind"),
        C("armL_bracer", (2, 15, 8), (3, 5, 3), "stone"), C("armL_gust", (1.4, 11.4, 8), (2.4, 3, 2.4), "wind2"),
        C("armR_bracer", (14, 15, 8), (3, 5, 3), "stone"), C("armR_gust", (14.6, 11.4, 8), (2.4, 3, 2.4), "wind2"),
        # 下半身是一道旋風（越往下越細）
        C("tail_w1", (8, 7.6, 8.4), (5.6, 2.6, 5.6), "wind"), C("tail_w2", (8.6, 5, 8.8), (4, 2.6, 4), "wind2"),
        C("tail_w3", (9, 2.6, 9.2), (2.6, 2.4, 2.6), "wind"), C("tail_w4", (9.2, 0.6, 9.4), (1.4, 1.6, 1.4), "wind2"),
        # 環繞的氣流片
        C("wisp_a", (8, 13, 0.6), (6, 1.2, 1.2), "wind2"), C("wisp_b", (8, 16, 15.4), (6, 1.2, 1.2), "wind2"),
        C("wisp_c", (0.6, 11, 8), (1.2, 1.2, 6), "wind"), C("wisp_d", (15.4, 18, 8), (1.2, 1.2, 6), "wind"),
        C("wisp_e", (3, 20, 3), (2, 1, 2), "core"), C("wisp_f", (13, 8, 13), (2, 1, 2), "core"),
    ])

# ============================================================ 冥火精：飄浮的熔岩核心＋火舌頭、環繞的熔岩碎塊
B["netherflame"] = dict(
    colors={"core": ((255, 210, 90), "plain"), "lava": ((255, 110, 30), "metal"), "flame": ((255, 170, 40), "plain"),
            "flame2": ((255, 236, 140), "plain"), "rock": ((60, 40, 36), "stone"), "eye": ((255, 255, 230), "plain"),
            "char": ((36, 26, 26), "stone")},
    pivots={"head": (8, 21, 8), "wisp": (8, 14, 8), "armL": (2.4, 19, 8), "armR": (13.6, 19, 8), "tail": (8, 10, 8)},
    parts=[
        C("body_core", (8, 15, 8), (7, 8, 7), "lava"), C("body_heart", (8, 15, 4.4), (3, 3, 0.6), "core"),
        C("body_crust1", (8, 18.6, 8), (8, 1.4, 8), "rock"), C("body_crust2", (5, 13, 4.4), (2.4, 3, 0.8), "rock"),
        C("body_crust3", (11.4, 16, 11.6), (2.6, 3, 0.8), "rock"),
        C("head_head", (8, 24, 7.8), (6.4, 5.4, 6.4), "flame"), C("head_face", (8, 23.6, 4.5), (5, 3.2, 0.4), "char"),
        C("head_eye_l", (6.6, 24.2, 4.2), (1.6, 1.2, 0.4), "eye"), C("head_eye_r", (9.4, 24.2, 4.2), (1.6, 1.2, 0.4), "eye"),
        C("head_tongue1", (8, 28.6, 8.4), (3.4, 3.8, 3.4), "flame2"), C("head_tongue2", (6, 27.6, 9.6), (2, 3.6, 2), "flame"),
        C("head_tongue3", (10.4, 27.4, 9.4), (2, 3.4, 2), "flame"), C("head_tongue4", (8, 31.4, 9.4), (1.6, 2.6, 1.6), "flame2"),
        C("head_horn_l", (4.2, 26.4, 7), (1.4, 3.4, 1.4), "char"), C("head_horn_r", (11.8, 26.4, 7), (1.4, 3.4, 1.4), "char"),
        C("armL_arm", (2.4, 16, 8), (2.6, 5, 2.6), "rock"), C("armL_fire", (2.2, 12.4, 8), (2, 2.6, 2), "flame"),
        C("armR_arm", (13.6, 16, 8), (2.6, 5, 2.6), "rock"), C("armR_fire", (13.8, 12.4, 8), (2, 2.6, 2), "flame"),
        C("tail_f1", (8, 9, 8.4), (5, 3, 5), "flame"), C("tail_f2", (8.4, 6, 8.8), (3.4, 3, 3.4), "flame2"),
        C("tail_f3", (8.8, 3.4, 9.2), (2, 2.6, 2), "flame"), C("tail_f4", (9, 1.2, 9.4), (1, 2, 1), "flame2"),
        C("wisp_r1", (8, 14, -0.4), (2.4, 2.4, 2.4), "rock"), C("wisp_r1g", (8, 14, -1.8), (1.2, 1.2, 0.6), "lava"),
        C("wisp_r2", (16.4, 12, 8), (2.4, 2.4, 2.4), "rock"), C("wisp_r3", (8, 16, 16.4), (2.4, 2.4, 2.4), "rock"),
        C("wisp_r4", (-0.4, 13, 8), (2.4, 2.4, 2.4), "rock"), C("wisp_r4g", (-1.8, 13, 8), (0.6, 1.2, 1.2), "lava"),
    ])

# ============================================================ 哀泣魂靈：巨大的靈魂火臉、張口哀嚎、長長的魂尾
B["wailingsoul"] = dict(
    colors={"soul": ((150, 220, 236), "fur"), "soul2": ((206, 242, 250), "fur"), "soul_dark": ((80, 140, 170), "fur"),
            "void": ((20, 26, 40), "plain"), "eye": ((120, 255, 240), "plain"), "flame": ((90, 220, 230), "plain"),
            "tear": ((170, 255, 250), "plain")},
    pivots={"head": (8, 14, 8), "jaw": (8, 19, 6), "tail": (8, 14, 10), "wisp": (8, 20, 8), "armL": (-2, 26, 8), "armR": (18, 26, 8)},
    parts=[
        C("head_head", (8, 27, 8), (22, 20, 18), "soul"), C("head_brow", (8, 33.4, -1.4), (20, 3, 1.4), "soul_dark"),
        C("head_eyev_l", (3.6, 29.6, -1.3), (5, 4.6, 0.8), "void"), C("head_eyev_r", (12.4, 29.6, -1.3), (5, 4.6, 0.8), "void"),
        C("head_eye_l", (3.6, 29.6, -1.8), (2, 2, 0.4), "eye"), C("head_eye_r", (12.4, 29.6, -1.8), (2, 2, 0.4), "eye"),
        C("head_tear_l", (3.6, 24.4, -1.3), (1.4, 5, 0.6), "tear"), C("head_tear_r", (12.4, 24.4, -1.3), (1.4, 5, 0.6), "tear"),
        C("head_crown1", (8, 39, 8), (14, 4, 12), "soul2"), C("head_crown2", (8, 42.4, 9), (8, 4, 8), "flame"),
        C("head_crown3", (8, 46, 10), (3.4, 4, 3.4), "soul2"), C("head_side_l", (-4, 31, 9), (2.4, 8, 8), "soul2"),
        C("head_side_r", (20, 31, 9), (2.4, 8, 8), "soul2"),
        # 下巴：張開的大口（jaw 會一直微微開合）
        C("jaw_jaw", (8, 17, 4), (16, 4, 10), "soul_dark"), C("jaw_mouth", (8, 19, -0.6), (12, 4, 1), "void"),
        # 魂尾與飄動的手
        C("tail_t1", (5, 13, 12), (6, 6, 6), "soul"), C("tail_t2", (11.6, 11, 13), (5, 7, 5), "soul2"),
        C("tail_t3", (4.4, 6.4, 14), (3.6, 6, 3.6), "soul2"), C("tail_t4", (12, 5, 15), (3, 6, 3), "soul"),
        C("tail_t5", (8, 9, 15), (4, 9, 4), "soul_dark"), C("tail_t6", (8, 2, 17), (2, 4, 2), "flame"),
        C("armL_arm", (-3, 20, 8), (3, 10, 3), "soul2"), C("armL_hand", (-3, 14, 7), (4, 3, 4), "soul"),
        C("armR_arm", (19, 20, 8), (3, 10, 3), "soul2"), C("armR_hand", (19, 14, 7), (4, 3, 4), "soul"),
        C("wisp_a", (8, 22, -6), (2, 2, 2), "flame"), C("wisp_b", (22, 25, 8), (2, 2, 2), "flame"),
        C("wisp_c", (-6, 18, 8), (2, 2, 2), "flame"), C("wisp_d", (8, 30, 22), (2, 2, 2), "flame"),
    ])

# ============================================================ 熔渣塊（岩漿立方怪）：焦殼＋熔岩裂縫、環繞火星
B["slag"] = dict(
    colors={"crust": ((54, 40, 38), "stone"), "crust2": ((84, 60, 50), "stone"), "lava": ((255, 110, 30), "metal"),
            "glow": ((255, 214, 90), "plain"), "eye": ((255, 250, 200), "plain"), "ember": ((255, 160, 40), "plain")},
    pivots={"wisp": (8, 8, 8), "head": (8, 8, 8)},
    parts=[
        C("body_core", (8, 7.2, 8), (14, 14, 14), "lava"),
        # 焦殼是一塊塊不規則的岩片，中間露出熔岩縫
        C("body_c1", (4.4, 11.6, 3.6), (6.4, 5, 7.6), "crust"), C("body_c2", (11.8, 12, 4.4), (6, 4.4, 8.4), "crust2"),
        C("body_c3", (5, 12.2, 12.2), (7.6, 4, 6.6), "crust2"), C("body_c4", (12, 11, 12), (5.6, 6.4, 6.8), "crust"),
        C("body_c5", (3.6, 3.4, 4.4), (6, 6, 8), "crust2"), C("body_c6", (12.6, 3, 3.8), (5.4, 5.4, 7), "crust"),
        C("body_c7", (4, 4, 12.4), (6.8, 7, 6.4), "crust"), C("body_c8", (12, 4.4, 12.6), (6.6, 6.4, 6), "crust2"),
        C("body_c9", (8, 14.6, 8), (5, 1.2, 5), "crust"),
        C("body_glow1", (8, 7.4, 0.9), (1.4, 8, 0.4), "glow"), C("body_glow2", (8, 7.4, 15.1), (1.4, 8, 0.4), "glow"),
        C("head_eye_l", (5, 8.6, 0.3), (2.4, 1.8, 0.6), "eye"), C("head_eye_r", (11, 8.6, 0.3), (2.4, 1.8, 0.6), "eye"),
        C("head_mouth", (8, 5.4, 0.3), (5, 1, 0.6), "glow"),
        C("wisp_e1", (8, 17, -2), (1.4, 1.4, 1.4), "ember"), C("wisp_e2", (18, 12, 8), (1.4, 1.4, 1.4), "glow"),
        C("wisp_e3", (-2, 16, 10), (1.4, 1.4, 1.4), "ember"),
    ])

# ============================================================ 洞窟黏怪：灰綠凝膠、嵌著石塊與發光菇
B["caveslime"] = dict(
    colors={"gel": ((104, 150, 110), "vein"), "gel2": ((130, 176, 130), "vein"), "stone": ((110, 110, 112), "stone"),
            "eye": ((20, 26, 22), "plain"), "shine": ((230, 255, 230), "plain"), "glow": ((120, 230, 255), "plain"),
            "moss": ((70, 110, 50), "fur"), "mouth": ((40, 70, 46), "plain")},
    pivots={"head": (8, 8, 8), "wisp": (8, 8, 8)},
    parts=[
        C("body_core", (8, 7, 8), (15, 14, 15), "gel"), C("body_top", (8, 14.3, 8), (13, 0.8, 13), "gel2"),
        C("body_stone1", (3.6, 3, 0.4), (4, 4, 1), "stone"), C("body_stone2", (12, 10, 15.6), (4.4, 4, 1), "stone"),
        C("body_stone3", (15.6, 4, 10), (1, 4, 4), "stone"), C("body_moss", (8, 14.8, 10), (8, 0.8, 6), "moss"),
        C("body_shroom", (5, 16, 11), (2.4, 1.4, 2.4), "glow"), C("body_shroom_s", (5, 15.2, 11), (0.8, 1.2, 0.8), "gel2"),
        C("body_shroom2", (11.6, 15.6, 5), (1.8, 1.2, 1.8), "glow"),
        C("head_eye_l", (5, 9, 0.2), (2.6, 3, 0.6), "eye"), C("head_eye_r", (11, 9, 0.2), (2.6, 3, 0.6), "eye"),
        C("head_shine_l", (4.4, 9.8, -0.2), (0.8, 0.8, 0.4), "shine"), C("head_shine_r", (10.4, 9.8, -0.2), (0.8, 0.8, 0.4), "shine"),
        C("head_mouth", (8, 5, 0.2), (4, 1.4, 0.6), "mouth"),
    ])

# ============================================================ 冥府野豬
_p, _v = quad(24, 13, 14, 9, 4.6, dict(leg="hide_dark", foot="hoof", body="hide"))
B["netherboar"] = dict(
    colors={"hide": ((150, 80, 62), "fur"), "hide_dark": ((104, 52, 42), "fur"), "hoof": ((40, 30, 28), "plain"),
            "bristle": ((230, 200, 130), "fur"), "tusk": ((236, 230, 210), "plain"), "snout": ((196, 120, 110), "vein"),
            "eye": ((255, 120, 60), "plain"), "nostril": ((60, 30, 30), "plain"), "crimson": ((170, 30, 40), "fur"),
            "ember": ((255, 160, 50), "plain")},
    pivots={**_v, "head": (8, 17, -3.4), "tail": (8, 19, 20)},
    parts=_p + [
        C("body_shoulder", (8, 17, 0.6), (15, 15, 9), "hide"), C("body_belly", (8, 9.4, 9), (12, 1.6, 20), "hide_dark"),
        C("body_mane1", (8, 23.8, 1), (4, 4, 6), "bristle"), C("body_mane2", (8, 23, 7), (3.4, 3, 6), "bristle"),
        C("body_mane3", (8, 22.2, 13), (3, 2.4, 6), "bristle"),
        C("body_crimson", (4, 22.4, 4), (3, 1.2, 4), "crimson"), C("body_crimson2", (12.4, 22, 12), (2.6, 1, 3), "crimson"),
        C("tail_tail", (8, 18, 21), (1.6, 4, 2), "hide_dark"), C("tail_tuft", (8, 15.6, 21.6), (2.2, 2, 2.2), "bristle"),
        C("head_head", (8, 14, -7.4), (11, 10, 9), "hide"), C("head_snout", (8, 11.4, -13), (7, 6, 3), "snout"),
        C("head_nostril_l", (6.6, 11.8, -14.6), (1.4, 1.4, 0.4), "nostril"), C("head_nostril_r", (9.4, 11.8, -14.6), (1.4, 1.4, 0.4), "nostril"),
        C("head_tusk_l", (3.6, 13, -12.4), (1.4, 6, 1.4), "tusk"), C("head_tusk_r", (12.4, 13, -12.4), (1.4, 6, 1.4), "tusk"),
        C("head_tusktip_l", (3.6, 16.6, -13.4), (1, 2, 1), "tusk"), C("head_tusktip_r", (12.4, 16.6, -13.4), (1, 2, 1), "tusk"),
        C("head_eye_l", (3.2, 16, -10), (0.6, 1.4, 1.6), "eye"), C("head_eye_r", (12.8, 16, -10), (0.6, 1.4, 1.6), "eye"),
        C("head_ear_l", (2, 18.6, -4.4), (3, 1.4, 3), "hide_dark"), C("head_ear_r", (14, 18.6, -4.4), (3, 1.4, 3), "hide_dark"),
        C("head_ember", (8, 19.4, -7), (3, 1, 4), "ember"),
    ])

# ============================================================ 虛空貝：紫殼、內裡的虛空珍珠、一隻眼（wisp：環繞的碎晶）
B["voidclam"] = dict(
    colors={"shell": ((120, 86, 150), "stone"), "shell2": ((150, 112, 176), "stone"), "ridge": ((80, 56, 104), "stone"),
            "flesh": ((60, 30, 60), "vein"), "pearl": ((236, 214, 255), "metal"), "eye": ((255, 240, 120), "plain"),
            "pupil": ((30, 10, 40), "plain"), "shard": ((200, 150, 255), "plain")},
    pivots={"head": (8, 7, 14), "wisp": (8, 8, 8)},
    parts=[
        C("body_bottom", (8, 2.6, 8), (15, 5.2, 15), "shell"), C("body_rim", (8, 5.4, 8), (15.6, 0.8, 15.6), "ridge"),
        C("body_flesh", (8, 6.6, 8.6), (12, 2.4, 11), "flesh"), C("body_pearl", (8, 7.6, 9.6), (4.4, 4.4, 4.4), "pearl"),
        C("body_eye", (8, 7.4, 4.4), (3.4, 2.4, 1), "eye"), C("body_pupil", (8, 7.4, 3.8), (1.2, 1.8, 0.4), "pupil"),
        C("body_ridgeb1", (4, 2.6, 0.4), (2, 4, 0.6), "ridge"), C("body_ridgeb2", (12, 2.6, 0.4), (2, 4, 0.6), "ridge"),
        # 上殼（head 骨頭：跟著出招微微掀開）
        C("head_top", (8, 11, 8), (15.4, 3.4, 15.4), "shell2"), C("head_top2", (8, 13.4, 8.6), (11, 1.6, 11), "shell"),
        C("head_ridge1", (4.4, 12.8, 8), (1.2, 1.6, 15.6), "ridge"), C("head_ridge2", (8, 14.4, 8), (1.2, 1.4, 12), "ridge"),
        C("head_ridge3", (11.6, 12.8, 8), (1.2, 1.6, 15.6), "ridge"), C("head_lip", (8, 9.2, 0.6), (15, 0.8, 1.2), "ridge"),
        C("wisp_s1", (8, 12, -3.6), (1.2, 2.4, 1.2), "shard"), C("wisp_s2", (19.6, 9, 8), (1.2, 2, 1.2), "shard"),
        C("wisp_s3", (-3.6, 14, 8), (1.2, 2.2, 1.2), "shard"),
    ])

# ============================================================ 海淵守衛魚：深海鮟鱇（燈籠、尖刺、大眼）
B["abyssfish"] = dict(
    colors={"scale": ((60, 96, 110), "scale"), "scale2": ((92, 140, 150), "scale"), "belly": ((176, 196, 180), "fur"),
            "spike": ((230, 206, 150), "plain"), "eye": ((255, 230, 110), "plain"), "pupil": ((20, 20, 26), "plain"),
            "lure": ((130, 255, 230), "plain"), "fin": ((150, 90, 70), "fur"), "teeth": ((240, 236, 220), "plain"),
            "mouth": ((40, 20, 28), "plain")},
    pivots={"head": (8, 7, 3), "tail": (8, 7, 14), "jaw": (8, 4.6, 6)},
    parts=[
        C("body_core", (8, 7, 8), (12, 11, 12), "scale"), C("body_belly", (8, 2, 8), (10, 1.2, 10), "belly"),
        C("body_back", (8, 12.8, 8), (9, 1, 9), "scale2"),
        C("body_spike1", (8, 14.6, 6), (1.2, 3, 1.2), "spike"), C("body_spike2", (8, 14.2, 10), (1.2, 2.4, 1.2), "spike"),
        C("body_spike3", (1.4, 9, 6), (2, 1.2, 1.2), "spike"), C("body_spike4", (14.6, 9, 6), (2, 1.2, 1.2), "spike"),
        C("body_spike5", (1.4, 5, 11), (2, 1.2, 1.2), "spike"), C("body_spike6", (14.6, 5, 11), (2, 1.2, 1.2), "spike"),
        C("body_fin_l", (1.2, 6, 9), (1, 4, 5), "fin"), C("body_fin_r", (14.8, 6, 9), (1, 4, 5), "fin"),
        C("head_face", (8, 8, 1.4), (11, 9, 2), "scale2"), C("head_eye", (8, 10.2, 0.2), (4, 4, 0.8), "eye"),
        C("head_pupil", (8, 10.2, -0.3), (1.4, 2.6, 0.4), "pupil"),
        C("head_stalk", (8, 15, 0.4), (0.8, 4, 0.8), "spike"), C("head_stalk2", (8, 17.4, -1.4), (0.8, 0.8, 3.6), "spike"),
        C("head_lure", (8, 16.6, -3.4), (2.2, 2.2, 2.2), "lure"),
        C("jaw_jaw", (8, 3.6, 1.2), (11, 2.4, 4), "scale"), C("jaw_mouth", (8, 5, 0.4), (9, 1, 1), "mouth"),
        C("jaw_tooth1", (5, 5.8, 0), (0.8, 1.6, 0.6), "teeth"), C("jaw_tooth2", (8, 5.8, -0.2), (0.8, 1.8, 0.6), "teeth"),
        C("jaw_tooth3", (11, 5.8, 0), (0.8, 1.6, 0.6), "teeth"),
        C("tail_base", (8, 7, 15.4), (5, 6, 3), "scale"), C("tail_fin", (8, 7, 18.4), (1, 10, 3.6), "fin"),
        C("tail_fintip", (8, 7, 20.6), (0.8, 12, 1), "spike"),
    ])

# 海神祭司：同一套鮟鱇骨架放大，蒼白鱗片＋金冠、觸鬚鬍
G.BOSSES["abyssfish"] = B["abyssfish"]
B["seapriest"] = G.variant("abyssfish",
    colors={"scale": (170, 180, 170), "scale2": (210, 214, 196), "belly": (226, 220, 196), "spike": (240, 200, 90),
            "eye": (255, 120, 90), "lure": (255, 230, 120), "fin": (110, 70, 120)},
    newcolors={"gold": ((236, 196, 76), "metal"), "tent": ((140, 110, 150), "fur")},
    extra=[C("body_crown1", (8, 15, 9), (7, 2.4, 7), "gold"), C("body_crown2", (5.4, 17.4, 9), (1.2, 2.6, 1.2), "gold"),
           C("body_crown3", (10.6, 17.4, 9), (1.2, 2.6, 1.2), "gold"), C("body_crown4", (8, 18, 11.4), (1.2, 3, 1.2), "gold"),
           C("jaw_tent1", (5, 0.6, 1.6), (1, 4, 1), "tent"), C("jaw_tent2", (8, 0, 1.4), (1, 5, 1), "tent"),
           C("jaw_tent3", (11, 0.6, 1.6), (1, 4, 1), "tent"), C("body_robe", (8, 3.6, 13.4), (11, 6, 1), "fin")])

# ============================================================ 盲眼洞螈：慘白偏粉、沒有眼睛、頭後三對紅色鰓、細小四腳、長尾
# 本體是原版蜘蛛（會爬牆），頭要包住原版蜘蛛眼睛發光層的位置，所以頭做得寬厚
def _olm_leg(bl, br, z):
    return flat(CM(bl, br, "up", (1.6, 4.4, z), (5, 1.4, 1.6), "skin2"),
                CM(bl, br, "low", (-0.6, 2, z), (1.4, 4, 1.4), "skin2"),
                CM(bl, br, "toe", (-0.8, 0.3, z - 0.6), (2.2, 0.6, 2.4), "skin"))

B["caveolm"] = dict(
    colors={"skin": ((232, 196, 188), "fur"), "skin2": ((206, 166, 160), "fur"), "belly": ((246, 222, 214), "plain"),
            "gill": ((214, 74, 86), "vein"), "gill2": ((240, 120, 126), "plain"), "mouth": ((120, 70, 74), "plain"),
            "spot": ((190, 150, 148), "plain")},
    pivots={"legFL": (5, 4.4, 2.6), "legFR": (11, 4.4, 2.6), "legBL": (5, 4.4, 13), "legBR": (11, 4.4, 13),
            "head": (8, 7, 3), "tail": (8, 5, 16)},
    parts=[
        C("body_front", (8, 5.6, 5), (8, 5.6, 6), "skin"), C("body_mid", (8, 5.4, 10.4), (7.4, 5.2, 5.2), "skin2"),
        C("body_back", (8, 5.2, 14.6), (6.6, 4.8, 4), "skin"), C("body_belly", (8, 2.6, 9.6), (6.4, 0.6, 12), "belly"),
        C("body_spot1", (6, 8.5, 7), (1.6, 0.3, 1.6), "spot"), C("body_spot2", (10, 8.2, 12), (1.4, 0.3, 1.4), "spot"),
        C("head_head", (8, 7.8, -0.4), (9.6, 8.6, 7.4), "skin"), C("head_brow", (8, 12, 0), (8, 0.8, 5.6), "skin2"),
        C("head_snout", (8, 6.4, -4.6), (7.6, 4.4, 1), "skin2"), C("head_mouth", (8, 4.4, -4.25), (7.4, 0.4, 0.4), "mouth"),
        C("head_chin", (8, 3.3, -0.4), (8.8, 0.6, 6.8), "belly"),
        C("head_blind_l", (5.2, 9.6, -4.2), (1.2, 1, 0.4), "spot"), C("head_blind_r", (10.8, 9.6, -4.2), (1.2, 1, 0.4), "spot"),
    ] + flat(*[S("head", f"gill{i}", (2.2 - i * 0.4, 9.6 + i * 1.6, 2.4 + i * 0.6), (1.2, 1.2, 3.2), "gill")
               for i in range(3)]) + flat(*[S("head", f"frill{i}", (1.4 - i * 0.4, 9.6 + i * 1.6, 4.6 + i * 0.6), (0.8, 1.8, 0.8), "gill2")
               for i in range(3)])
      + _olm_leg("legFL", "legFR", 3) + _olm_leg("legBL", "legBR", 13.4) + [
        C("tail_t1", (8, 4.8, 19), (5.4, 4.2, 5), "skin2"), C("tail_t2", (8, 4.2, 23.6), (4, 3.4, 4.4), "skin"),
        C("tail_t3", (8, 3.6, 27.6), (2.6, 2.6, 3.8), "skin2"), C("tail_fin", (8, 7.2, 23), (0.6, 1.8, 11), "skin"),
        C("tail_fin2", (8, 2, 24), (0.6, 1, 8), "belly"),
    ])

# ============================================================ 焦岩蠍：岩殼、熔岩縫、大鉗、翹起的尾刺
def scorpion():
    parts = [
        C("body_core", (8, 6.6, 9), (12, 6.4, 14), "shell"), C("body_plate1", (8, 10.2, 5), (11, 1.4, 5), "shell2"),
        C("body_plate2", (8, 10.2, 10), (10.4, 1.4, 4.4), "shell2"), C("body_plate3", (8, 10, 14.4), (9.4, 1.2, 4), "shell2"),
        C("body_seam1", (8, 10.4, 7.6), (10, 0.6, 0.6), "lava"), C("body_seam2", (8, 10.4, 12.3), (9.4, 0.6, 0.6), "lava"),
        C("body_belly", (8, 3.2, 9), (10, 0.8, 12), "lava"),
        C("head_head", (8, 7.4, -0.6), (10, 8, 6.4), "shell"), C("head_brow", (8, 11.6, -1.8), (9, 1.2, 4), "shell2"),
        C("head_eye_l", (6.4, 9.4, -3.9), (1.4, 1.2, 0.6), "eye"), C("head_eye_r", (9.6, 9.4, -3.9), (1.4, 1.2, 0.6), "eye"),
        C("head_mandible_l", (6.4, 5.4, -4.4), (1.4, 2, 2), "lava"), C("head_mandible_r", (9.6, 5.4, -4.4), (1.4, 2, 2), "lava"),
        # 尾巴：一節節翹到背上，尾刺朝前
        C("tail_t1", (8, 9, 17.4), (5, 5, 4), "shell"), C("tail_t2", (8, 13.6, 19), (4.4, 5, 3.6), "shell2"),
        C("tail_t3", (8, 18.4, 18.4), (4, 5, 3.4), "shell"), C("tail_t4", (8, 22.4, 15.6), (3.6, 3.6, 4), "shell2"),
        C("tail_bulb", (8, 22.4, 11.8), (4, 4, 4), "lava"), C("tail_sting", (8, 21, 9), (1.4, 1.4, 3), "glow"),
        C("tail_seam", (8, 16, 19), (4.6, 0.6, 3.8), "lava"),
    ]
    # 大鉗（前腳骨頭 armL/armR）
    for side, sx in (("armL", -1), ("armR", 1)):
        x = 8 + sx * 6.6
        parts += [C(f"{side}_up", (x, 7, -2), (2.6, 2.6, 6), "shell"), C(f"{side}_claw", (x, 7.4, -7), (4.4, 3.6, 4.4), "shell2"),
                  C(f"{side}_pin1", (x - sx * 1.2, 7.4, -10.6), (1.4, 2.6, 3), "shell"),
                  C(f"{side}_pin2", (x + sx * 1.2, 7.4, -10.2), (1.4, 2.6, 2.4), "lava"),
                  C(f"{side}_lower", (x, 3.4, -2), (2, 6, 2), "shell")]
    # 三對步足
    for i, z in enumerate((4, 8.6, 13.2)):
        bl, br = ("legL", "legR")
        parts += CM(bl, br, f"up{i}", (1.4, 6.4, z), (5.6, 1.6, 1.6), "shell2")
        parts += CM(bl, br, f"low{i}", (-1, 2.8, z + 0.6), (1.4, 6, 1.4), "shell")
    piv = {"armL": (1.4, 7, 1), "armR": (14.6, 7, 1), "legL": (4, 6.4, 8.6), "legR": (12, 6.4, 8.6), "head": (8, 7, 3), "tail": (8, 9, 16)}
    return parts, piv


_p, _v = scorpion()
B["scorchscorpion"] = dict(
    colors={"shell": ((70, 52, 46), "stone"), "shell2": ((104, 76, 62), "stone"), "lava": ((255, 120, 30), "metal"),
            "glow": ((255, 226, 120), "plain"), "eye": ((255, 200, 60), "plain")},
    pivots=_v, parts=_p)

# 沼澤毒蠍：同一副蠍子骨架，紫褐甲殼、背上青苔、綠色毒囊與尾刺（取代舊的蟾蜍改色版）
_p, _v = scorpion()
_p += [
    C("body_moss1", (6, 11.2, 6), (4, 0.8, 3), "moss"), C("body_moss2", (10.4, 11.2, 11), (3.4, 0.8, 3.4), "moss"),
    C("body_moss3", (7.4, 11, 14.6), (2.6, 0.8, 2), "moss"), C("tail_drip", (8, 18.6, 9.4), (0.8, 1.6, 0.8), "glow"),
]
B["marshscorpion"] = dict(
    colors={"shell": ((86, 70, 104), "stone"), "shell2": ((118, 100, 138), "stone"), "lava": ((120, 200, 70), "metal"),
            "glow": ((190, 255, 110), "plain"), "eye": ((255, 150, 120), "plain"), "moss": ((88, 132, 64), "fur")},
    pivots=_v, parts=_p)

# ============================================================ 熊骨架（雪鬃獸、冰甲熊王）
def bear(extra):
    p, v = quad(22, 12, 14, 10, 5, dict(leg="fur_dark", foot="claw_dark", body="fur"))
    p += [
        C("body_hump", (8, 22, 3.4), (13, 4, 9), "fur"), C("body_belly", (8, 9.6, 9), (12, 1.4, 18), "fur_dark"),
        C("tail_tail", (8, 17, 19.6), (3, 3, 2.4), "fur"),
        C("head_head", (8, 17, -5.6), (10, 9, 8), "fur"), C("head_snout", (8, 14.4, -11), (6, 5, 4), "fur_light"),
        C("head_nose", (8, 16, -13.2), (2.4, 1.6, 0.8), "nose"),
        C("head_eye_l", (5.2, 18.6, -9.7), (1.4, 1.2, 0.5), "eye"), C("head_eye_r", (10.8, 18.6, -9.7), (1.4, 1.2, 0.5), "eye"),
        C("head_ear_l", (4, 22.2, -4.4), (2.4, 2.4, 1.6), "fur_dark"), C("head_ear_r", (12, 22.2, -4.4), (2.4, 2.4, 1.6), "fur_dark"),
        C("jaw_jaw", (8, 12.2, -10.4), (5, 1.6, 4), "fur_dark"),
    ]
    p += S("armL", "claws", (3, 0.5, 2.4), (4, 1, 1.6), "claw") if False else []
    p += [C("armL_claw", (3, 0.5, 1.6), (4.4, 1, 1.6), "claw"), C("armR_claw", (13, 0.5, 1.6), (4.4, 1, 1.6), "claw")]
    v.update({"head": (8, 16, -2), "jaw": (8, 13, -8.4), "tail": (8, 17, 18.6)})
    return p + extra, v


_p, _v = bear([
    # 雪鬃：肩頸一圈蓬鬆白鬃、背上冰晶、藍色彎角
    C("body_mane", (8, 18, -0.4), (16, 12, 6), "mane"), C("body_mane2", (8, 24.4, 1), (12, 3, 6), "mane"),
    C("head_mane", (8, 19, -2.4), (12.4, 6, 3), "mane"),
    C("body_ice1", (6, 24.6, 9), (2, 4, 2), "ice"), C("body_ice2", (10, 24, 13), (2, 3, 2), "ice"),
    C("head_horn_l", (3.4, 23.6, -5), (1.6, 4, 1.6), "horn"), C("head_horn_l2", (2.6, 26.4, -3.4), (1.4, 1.4, 3), "horn"),
    C("head_horn_r", (12.6, 23.6, -5), (1.6, 4, 1.6), "horn"), C("head_horn_r2", (13.4, 26.4, -3.4), (1.4, 1.4, 3), "horn"),
])
B["snowmane"] = dict(
    colors={"fur": ((150, 168, 190), "fur"), "fur_dark": ((104, 120, 146), "fur"), "fur_light": ((196, 208, 222), "fur"),
            "mane": ((250, 252, 255), "fur"), "nose": ((40, 44, 56), "plain"), "eye": ((90, 200, 255), "plain"),
            "claw": ((70, 80, 100), "plain"), "claw_dark": ((110, 120, 140), "fur"), "ice": ((170, 226, 250), "metal"),
            "horn": ((110, 170, 220), "metal")},
    pivots=_v, parts=_p)

_p, _v = bear([
    # 冰甲：背甲、肩甲、額甲、冰冠（冰甲吸收傷害時看起來就是這層）
    C("body_armor1", (8, 22.8, 4), (14.4, 3, 7), "ice"), C("body_armor2", (8, 22.4, 11), (13.6, 2.6, 6), "ice2"),
    C("body_armor3", (8, 21.8, 16.4), (12.4, 2.4, 4.6), "ice"),
    C("body_spike1", (8, 26.6, 3), (2.4, 5, 2.4), "ice2"), C("body_spike2", (8, 25.6, 10), (2, 4, 2), "ice2"),
    C("body_spike3", (4, 25, 6), (1.6, 3, 1.6), "ice"), C("body_spike4", (12, 25, 6), (1.6, 3, 1.6), "ice"),
    C("armL_plate", (2.4, 12, 4), (5.6, 5, 6), "ice"), C("armR_plate", (13.6, 12, 4), (5.6, 5, 6), "ice"),
    C("head_plate", (8, 21.8, -6.4), (10.4, 1.6, 7), "ice"), C("head_crown1", (5.4, 23.6, -6.4), (1.6, 3.4, 1.6), "ice2"),
    C("head_crown2", (8, 24.4, -7), (1.8, 5, 1.8), "ice2"), C("head_crown3", (10.6, 23.6, -6.4), (1.6, 3.4, 1.6), "ice2"),
])
B["icebearking"] = dict(
    colors={"fur": ((236, 240, 244), "fur"), "fur_dark": ((190, 200, 212), "fur"), "fur_light": ((250, 250, 252), "fur"),
            "nose": ((30, 34, 44), "plain"), "eye": ((60, 170, 255), "plain"), "claw": ((50, 60, 80), "plain"),
            "claw_dark": ((150, 164, 184), "fur"), "ice": ((150, 214, 246), "metal"), "ice2": ((200, 240, 255), "plain")},
    pivots=_v, parts=_p)

# ============================================================ 雷角山羊：大彎角發電、背上雷紋
_p, _v = quad(18, 10, 10, 13, 3.4, dict(leg="fur_dark", foot="hoof", body="fur"))
B["thundergoat"] = dict(
    colors={"fur": ((200, 196, 186), "fur"), "fur_dark": ((140, 134, 126), "fur"), "hoof": ((50, 46, 44), "plain"),
            "horn": ((92, 84, 74), "stone"), "spark": ((255, 236, 90), "plain"), "eye": ((255, 230, 80), "plain"),
            "beard": ((236, 232, 222), "fur"), "nose": ((60, 52, 50), "plain"), "bolt": ((120, 210, 255), "plain")},
    pivots={**_v, "head": (8, 22, 0), "tail": (8, 22, 16.6)},
    parts=_p + [
        C("body_chest", (8, 17.6, 1.6), (10.4, 9, 5), "fur"), C("body_shag", (8, 13, 8), (11, 2, 16), "fur_dark"),
        C("body_bolt1", (8, 23.2, 5), (1.4, 0.6, 5), "bolt"), C("body_bolt2", (8, 23.2, 11), (1.4, 0.6, 4), "spark"),
        C("tail_tail", (8, 22.6, 17.6), (2, 2, 2.4), "fur"),
        C("head_neck", (8, 24, -0.6), (5, 6, 4), "fur"), C("head_head", (8, 27.6, -3.4), (6, 5, 7), "fur"),
        C("head_snout", (8, 26, -7.6), (4.4, 3.4, 3), "fur"), C("head_nose", (8, 26.6, -9.2), (2.6, 1.4, 0.4), "nose"),
        C("head_beard", (8, 22.6, -6.4), (2, 3.6, 1.6), "beard"),
        C("head_eye_l", (4.9, 28.6, -4.4), (0.4, 1, 1.4), "eye"), C("head_eye_r", (11.1, 28.6, -4.4), (0.4, 1, 1.4), "eye"),
        C("head_ear_l", (4, 28.4, -1.4), (2.4, 1, 1.4), "fur_dark"), C("head_ear_r", (12, 28.4, -1.4), (2.4, 1, 1.4), "fur_dark"),
        # 彎角：往後再往下捲，尖端放電
        C("head_horn_l1", (5.6, 31, -2.6), (2, 3, 2), "horn"), C("head_horn_l2", (4.6, 32.4, 0.4), (2, 2, 4), "horn"),
        C("head_horn_l3", (3.8, 30.4, 2.6), (2, 4, 2), "horn"), C("head_horn_l4", (3.6, 27.4, 1.6), (1.6, 2.4, 1.6), "spark"),
        C("head_horn_r1", (10.4, 31, -2.6), (2, 3, 2), "horn"), C("head_horn_r2", (11.4, 32.4, 0.4), (2, 2, 4), "horn"),
        C("head_horn_r3", (12.2, 30.4, 2.6), (2, 4, 2), "horn"), C("head_horn_r4", (12.4, 27.4, 1.6), (1.6, 2.4, 1.6), "spark"),
    ])

# ============================================================ 礫行蠕蟲：一節節的礫石甲殼、圓形口器
B["gravelworm"] = dict(
    colors={"shell": ((136, 128, 120), "stone"), "shell2": ((104, 98, 92), "stone"), "flesh": ((176, 120, 110), "vein"),
            "teeth": ((230, 222, 200), "plain"), "mouth": ((50, 26, 30), "plain"), "dirt": ((110, 84, 60), "fur")},
    pivots={"head": (8, 5, 1), "tail": (8, 5, 13)},
    parts=[
        C("body_s1", (8, 4.6, 4.4), (8.6, 8, 5), "shell"), C("body_s2", (8, 4.2, 9.2), (8, 7.4, 5), "shell2"),
        C("body_ring1", (8, 4.4, 6.9), (7.4, 6.4, 0.6), "flesh"), C("body_ring2", (8, 4.2, 11.7), (7, 6, 0.6), "flesh"),
        C("body_dirt", (8, 8.8, 6), (5, 0.8, 4), "dirt"),
        C("head_head", (8, 5, -0.6), (9.4, 9, 4.4), "shell"), C("head_lip", (8, 5, -3), (8, 7.6, 0.8), "flesh"),
        C("head_mouth", (8, 5, -3.5), (5.6, 5.2, 0.4), "mouth"),
        C("head_tooth1", (8, 7.4, -3.6), (1, 1.4, 1), "teeth"), C("head_tooth2", (8, 2.6, -3.6), (1, 1.4, 1), "teeth"),
        C("head_tooth3", (5.6, 5, -3.6), (1.4, 1, 1), "teeth"), C("head_tooth4", (10.4, 5, -3.6), (1.4, 1, 1), "teeth"),
        C("head_spike_l", (3, 8, 0), (1.2, 1.2, 2.6), "shell2"), C("head_spike_r", (13, 8, 0), (1.2, 1.2, 2.6), "shell2"),
        C("tail_s3", (8, 3.8, 14), (7, 6.6, 5), "shell"), C("tail_ring3", (8, 3.8, 16.6), (6, 5.4, 0.6), "flesh"),
        C("tail_s4", (8, 3.2, 18.6), (5.6, 5.4, 4.4), "shell2"), C("tail_s5", (8, 2.6, 22.4), (4, 4.2, 3.6), "shell"),
        C("tail_tip", (8, 2, 25), (2.4, 3, 2), "shell2"),
    ])

# 小毒蛇（蛇母孵出）：細長的綠蛇
B["hatchling"] = dict(
    colors={"scale": ((96, 150, 70), "scale"), "scale2": ((60, 104, 50), "scale"), "belly": ((214, 206, 130), "fur"),
            "eye": ((255, 220, 60), "plain"), "tongue": ((220, 60, 70), "plain")},
    pivots={"head": (8, 3, 2), "tail": (8, 2, 12)},
    parts=[
        C("body_s1", (8, 2.2, 5), (3.6, 3.4, 6), "scale"), C("body_s2", (8, 2, 10), (3.2, 3, 5), "scale2"),
        C("body_belly", (8, 0.4, 7), (3, 0.6, 10), "belly"),
        C("head_head", (8, 3.2, 0.4), (4.6, 3.2, 4.4), "scale"), C("head_eye_l", (5.6, 4, -0.6), (0.4, 1, 1), "eye"),
        C("head_eye_r", (10.4, 4, -0.6), (0.4, 1, 1), "eye"), C("head_tongue", (8, 2.4, -2.6), (0.6, 0.4, 1.8), "tongue"),
        C("head_hood", (8, 4.2, 2.4), (5.6, 2.4, 1), "scale2"),
        C("tail_s3", (8, 1.6, 15), (2.6, 2.6, 5), "scale"), C("tail_s4", (8, 1.2, 19.4), (1.8, 2, 4), "scale2"),
        C("tail_tip", (8, 0.8, 22.6), (1, 1.2, 2.4), "scale"),
    ])

# ============================================================ 棉絮精靈：一團會飄的白棉球、兩顆小黑眼、粉色臉頰，底下垂一條絲（線的來源）
B["cottonsprite"] = dict(
    colors={"fluff": ((246, 244, 240), "fur"), "fluff2": ((226, 222, 230), "fur"), "eye": ((34, 30, 40), "plain"),
            "shine": ((255, 255, 255), "plain"), "cheek": ((250, 170, 186), "plain"), "silk": ((236, 236, 250), "plain")},
    pivots={"head": (8, 8, 8)},
    parts=[
        C("body_x", (8, 8, 8), (10, 7, 7), "fluff"), C("body_y", (8, 8, 8), (7, 10, 7), "fluff2"),
        C("body_z", (8, 8, 8.4), (7, 7, 9.2), "fluff"),
        C("body_tuft1", (6.4, 13.4, 7), (2, 1.6, 2), "fluff"), C("body_tuft2", (9.8, 13.6, 9), (1.8, 1.8, 1.8), "fluff2"),
        C("body_tuft3", (3.4, 10.4, 10), (1.6, 1.6, 1.6), "fluff2"), C("body_tuft4", (12.6, 6, 6), (1.6, 1.6, 1.6), "fluff2"),
        C("body_tuft5", (11, 11.4, 12.6), (1.6, 1.6, 1.6), "fluff"),
        C("body_silk", (8, 1.6, 9), (0.4, 3, 0.4), "silk"), C("body_silk2", (8.4, 0.2, 9), (1, 0.6, 0.6), "silk"),
        C("head_eye_l", (6.2, 9, 3.2), (1.6, 2.2, 1.2), "eye"), C("head_eye_r", (9.8, 9, 3.2), (1.6, 2.2, 1.2), "eye"),
        C("head_shine_l", (5.9, 9.7, 2.55), (0.6, 0.6, 0.1), "shine"), C("head_shine_r", (9.5, 9.7, 2.55), (0.6, 0.6, 0.1), "shine"),
        C("head_cheek_l", (4.9, 7.2, 3.3), (1.4, 0.8, 1), "cheek"), C("head_cheek_r", (11.1, 7.2, 3.3), (1.4, 0.8, 1), "cheek"),
        C("head_mouth", (8, 7, 3.3), (0.8, 0.4, 1), "eye"),
    ])

# ============================================================ 硫磺壁虎：灰黑鱗皮、黃斑、大眼、背上一排硫磺結晶（自爆前會發亮膨脹）
B["sulfurgecko"] = dict(
    colors={"skin": ((84, 76, 62), "scale"), "skin2": ((58, 52, 44), "scale"), "belly": ((196, 176, 120), "fur"),
            "sulfur": ((236, 214, 70), "plain"), "sulfur2": ((255, 240, 140), "plain"), "eye": ((255, 170, 40), "plain"),
            "pupil": ((30, 20, 10), "plain"), "pad": ((140, 128, 96), "plain")},
    pivots={"legL": (5, 3, 12), "legR": (11, 3, 12), "armL": (5, 3, 4), "armR": (11, 3, 4), "head": (8, 4, 1.4), "tail": (8, 3.6, 15)},
    parts=[
        C("body_core", (8, 4.2, 8.4), (7, 4.4, 12), "skin"), C("body_belly", (8, 1.8, 8.4), (6, 0.6, 10.4), "belly"),
        C("body_spot1", (5.6, 6.5, 6), (1.6, 0.3, 1.6), "sulfur"), C("body_spot2", (10.4, 6.5, 10.6), (1.6, 0.3, 1.6), "sulfur"),
        C("body_sac", (8, 7.8, 8.4), (5, 2.4, 8), "skin2"),
        C("body_crystal1", (8, 11.6, 6.4), (2.6, 6, 2.6), "sulfur"), C("body_crystal2", (8, 13.4, 9.6), (2.4, 8.4, 2.4), "sulfur2"),
        C("body_crystal3", (8, 10.8, 12.6), (2, 4.6, 2), "sulfur"), C("body_crystal4", (6, 10, 8.4), (1.6, 3, 1.6), "sulfur2"),
        C("body_crystal5", (10, 10.4, 7.6), (1.6, 3.4, 1.6), "sulfur"), C("body_crystal6", (8, 18, 9.6), (1.4, 1.6, 1.4), "sulfur2"),
        C("head_head", (8, 4.4, 0), (6.4, 3.6, 5), "skin"), C("head_snout", (8, 3.8, -3.2), (4.6, 2.4, 2), "skin"),
        C("head_jaw", (8, 2.4, -1.2), (5.6, 0.8, 5), "belly"),
        C("head_eye_l", (4.6, 5.4, -0.6), (1.2, 2.2, 2.2), "eye"), C("head_eye_r", (11.4, 5.4, -0.6), (1.2, 2.2, 2.2), "eye"),
        C("head_pupil_l", (4.1, 5.4, -0.6), (0.4, 1.8, 0.5), "pupil"), C("head_pupil_r", (11.9, 5.4, -0.6), (0.4, 1.8, 0.5), "pupil"),
        C("head_crest", (8, 6.6, 1), (1.4, 1.4, 1.4), "sulfur"),
        C("tail_t1", (8, 3.6, 16.6), (4.6, 3.2, 4), "skin2"), C("tail_t2", (8, 3.2, 20.2), (3.4, 2.6, 3.6), "skin"),
        C("tail_t3", (8, 3.6, 23.4), (2.4, 2.2, 3), "skin2"), C("tail_curl", (8, 5.6, 25.2), (2, 3, 2), "skin"),
        C("tail_glow", (8, 7.6, 25.2), (1.6, 1.6, 1.6), "sulfur"),
    ] + CM("armL", "armR", "up", (2.4, 3, 3.6), (4, 1.4, 1.4), "skin2") + CM("armL", "armR", "low", (0.8, 1.6, 3.2), (1.4, 2.6, 1.4), "skin2")
      + CM("armL", "armR", "pad", (0.6, 0.3, 2.6), (2.4, 0.6, 2.4), "pad")
      + CM("legL", "legR", "up", (2.4, 3, 12.4), (4, 1.6, 1.6), "skin2") + CM("legL", "legR", "low", (0.8, 1.6, 12.6), (1.4, 2.6, 1.4), "skin2")
      + CM("legL", "legR", "pad", (0.6, 0.3, 13), (2.4, 0.6, 2.4), "pad"),
)

# ============================================================ 尼德霍格幼龍：腐綠鱗、收起的翅膀、長頸、毒涎
_p, _v = quad(22, 11, 13, 11, 4.4, dict(leg="scale_dark", foot="claw", body="scale"))
B["nidhoggwhelp"] = dict(
    colors={"scale": ((56, 76, 50), "scale"), "scale_dark": ((34, 46, 34), "scale"), "belly": ((150, 140, 90), "fur"),
            "claw": ((210, 200, 170), "plain"), "horn": ((196, 186, 150), "plain"), "eye": ((200, 255, 80), "plain"),
            "venom": ((150, 255, 70), "plain"), "wing": ((70, 50, 60), "vein"), "wingbone": ((40, 30, 36), "plain"),
            "rot": ((96, 80, 70), "rot"), "mouth": ((60, 20, 30), "plain")},
    pivots={**_v, "neck": (8, 20, -1.6), "head": (8, 27.6, -6.4), "jaw": (8, 26.4, -9), "tail": (8, 17, 19)},
    parts=_p + [
        C("body_belly", (8, 10.6, 8), (11, 1.4, 18), "belly"), C("body_rot", (5, 22.2, 10), (4, 0.8, 6), "rot"),
        C("body_spine1", (8, 23, 3), (1.6, 2.4, 3), "horn"), C("body_spine2", (8, 22.8, 8.4), (1.4, 2, 3), "horn"),
        C("body_spine3", (8, 22.4, 13.6), (1.2, 1.8, 3), "horn"),
        # 收在身側的翅膀（不拍動，算身體）
        C("body_wingbone_l", (1, 22, 5), (1.4, 2, 10), "wingbone"), C("body_wing_l", (0.8, 17.6, 9.6), (1, 7, 12), "wing"),
        C("body_wingbone_r", (15, 22, 5), (1.4, 2, 10), "wingbone"), C("body_wing_r", (15.2, 17.6, 9.6), (1, 7, 12), "wing"),
        C("body_wingclaw_l", (1, 24, 0.6), (1.2, 2.4, 1.2), "claw"), C("body_wingclaw_r", (15, 24, 0.6), (1.2, 2.4, 1.2), "claw"),
        # 長頸＋頭＋下顎
        C("neck_n1", (8, 21.6, -2.2), (5.4, 6, 5), "scale"), C("neck_n2", (8, 25.4, -4.4), (4.6, 5, 4.4), "scale_dark"),
        C("head_head", (8, 29.4, -9), (7, 5.4, 8), "scale"), C("head_snout", (8, 28.6, -13.8), (5, 3.4, 4), "scale"),
        C("head_brow_l", (5, 31.6, -10.4), (2, 1.4, 4), "scale_dark"), C("head_brow_r", (11, 31.6, -10.4), (2, 1.4, 4), "scale_dark"),
        C("head_eye_l", (4.6, 30.4, -11.4), (0.6, 1.2, 1.8), "eye"), C("head_eye_r", (11.4, 30.4, -11.4), (0.6, 1.2, 1.8), "eye"),
        C("head_horn_l", (5, 33, -6), (1.4, 2, 5), "horn"), C("head_horn_r", (11, 33, -6), (1.4, 2, 5), "horn"),
        C("head_horn_l2", (5, 34.6, -2.8), (1.2, 2.4, 1.2), "horn"), C("head_horn_r2", (11, 34.6, -2.8), (1.2, 2.4, 1.2), "horn"),
        C("head_nostril", (8, 29.8, -15.9), (3, 0.8, 0.4), "venom"),
        C("jaw_jaw", (8, 25.8, -12.2), (4.4, 1.6, 7), "scale_dark"), C("jaw_mouth", (8, 26.8, -12.4), (3.6, 0.6, 6), "mouth"),
        C("jaw_drip", (8, 24.2, -14.6), (1, 2, 1), "venom"),
        C("tail_t1", (8, 15.4, 21), (6, 5, 5), "scale"), C("tail_t2", (8, 13.6, 25.4), (4.4, 4, 4.6), "scale_dark"),
        C("tail_t3", (8, 12, 29.2), (3, 3, 4), "scale"), C("tail_spike", (8, 13, 30.8), (1.2, 4, 2), "venom"),
    ])

def _clip(spec):
    """遊戲模型每軸只能在 −16～32（y 是 0～48）；超出一點點的方塊直接切齊邊界。"""
    out = []
    for p in spec["parts"]:
        n, f, t = p[0], list(p[1]), list(p[2])
        for k in range(3):
            lo, hi = (0, 48) if k == 1 else (-16, 32)
            f[k], t[k] = max(lo, f[k]), min(hi, t[k])
        if all(t[k] - f[k] > 0.05 for k in range(3)):
            out.append((n, tuple(f), tuple(t)) + tuple(p[3:]))
    spec["parts"] = out


for _s in B.values():
    _clip(_s)
IDS = list(B)
G.BOSSES.update(B)

# 原版質感加強：補小零件（牙齒、眉毛、頰毛、鼻孔、喙尖、副眼、鬃毛），控制在原版生物的零件量
def _pair(name, f, t, g):
    """左右成對：給左邊（名稱以 _l 結尾），自動產生右邊（以 x=8 鏡射）。"""
    return [(name, f, t, g), (name[:-2] + "_r", (16 - t[0], f[1], f[2]), (16 - f[0], t[1], t[2]), g)]


_DARK, _TOOTH = ((34, 28, 30), "plain"), ((236, 228, 206), "plain")
_SKULL_TEETH = ([("head_mouthgap", (5.8, 34.5, 4.4), (10.2, 35.1, 4.7), "_dark")]
                + [(f"head_tooth{i}", (x, 34.2, 4.2), (x + 0.7, 35.0, 4.5), "_tooth") for i, x in enumerate((6.2, 7.65, 9.1))])
EXTRA = {}
for _b in ("cryptarcher", "cryptsword", "drownedghost", "frostwalker", "gravedigger", "netherjailer", "rockthrower", "snakemother"):
    EXTRA[_b] = _SKULL_TEETH
for _b in ("stonewolf", "icewolf", "frostking"):         # 狼：兩頰蓬毛、眉骨
    EXTRA[_b] = (_pair("head_ruff_l", (4.2, 9.4, -1.6), (5.2, 13.4, 2.4), "fur_dark")
                 + [("head_brow", (5.2, 13.6, -3.3), (10.8, 14.2, -2.9), "fur_dark")])
for _b in ("stormhawk", "stormqueen", "thunderbird"):    # 猛禽：下彎的喙尖、眉羽
    EXTRA[_b] = ([("head_beaktip", (7.3, 11.8, -1.2), (8.7, 13.0, -0.2), "beak")]
                 + _pair("head_brow_l", (5.4, 15.8, 2.0), (7.0, 16.4, 3.2), "feather_light"))
for _b in ("marshscorpion", "scorchscorpion"):           # 蠍子：一對小副眼
    EXTRA[_b] = _pair("head_eye2_l", (4.4, 9.6, -4.0), (5.2, 10.4, -3.7), "eye")
for _b in ("lavasalamander", "rockbeast"):
    EXTRA[_b] = _pair("head_nostril_l", (6.2, 14.6, -8.9), (7.2, 15.4, -8.6), "_dark")
for _b in ("icebearking", "snowmane"):                   # 熊：兩根犬齒
    EXTRA[_b] = _pair("head_fang_l", (6.2, 12.0, -13.3), (6.9, 13.4, -12.7), "_tooth")
for _b in ("stonejotun", "thundercyclops"):              # 巨人：下顎往上的獠牙
    EXTRA[_b] = _pair("head_tusk_l", (5.6, 36.6, -8.4), (6.6, 38.6, -7.6), "_tooth")
EXTRA["caveolm"] = _pair("head_nostril_l", (5.6, 7.0, -5.4), (6.6, 7.8, -5.1), "_dark")
EXTRA["sulfurgecko"] = _pair("head_nostril_l", (6.4, 4.0, -4.45), (7.2, 4.6, -4.2), "_dark")
EXTRA["nidhoggwhelp"] = _pair("head_fang_l", (6.2, 25.6, -15.6), (6.9, 27.0, -14.9), "_tooth")
EXTRA["emberlizard"] = _pair("head_tooth_l", (6.6, 26.9, 2.2), (7.2, 27.6, 2.6), "_tooth")
EXTRA["rockgolem"] = [("head_mouth", (6.0, 36.6, 2.9), (10.0, 37.4, 3.3), "_dark")]
EXTRA["sporeshroom"] = [("head_mouth", (7.2, 27.6, 3.4), (8.8, 28.0, 3.7), "_dark")]
EXTRA["netherboar"] = [("head_bristle", (7.0, 18.6, -4.8), (9.0, 20.8, -3.0), "bristle")]

import texkit as _T
for _bid, _parts in EXTRA.items():
    _sp = G.BOSSES[_bid]
    if _sp.get("_extra"):
        continue
    _sp["_extra"] = True
    _sp["colors"].setdefault("_dark", _DARK)
    _sp["colors"].setdefault("_tooth", _TOOTH)
    for _p in _parts:
        assert _p[3] in _sp["colors"], (_bid, _p)
    _sp["parts"] = _sp["parts"] + list(_parts)
for _bid in sorted(_T.DETAILED):
    _T.add_claws(_bid, G.BOSSES[_bid])
    _clip(G.BOSSES[_bid])

def write_tops():
    """每個野怪模型的頭頂高度（像素，腳底＝0），給伺服器把名字和血量擺在模型頭上。"""
    import json, os
    tops = {bid: round(max(p[2][1] for p in spec["parts"]), 2) for bid, spec in G.BOSSES.items() if spec.get("parts")}
    path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources", "bossrig", "_wildtops.json")
    with open(path, "w") as f:
        json.dump(tops, f, ensure_ascii=False, indent=0, sort_keys=True)


if __name__ == "__main__":
    write_tops()
    want = sys.argv[1:] or IDS
    for bid in want:
        G.build(bid, G.BOSSES[bid])
        print("ok", bid, len(G.BOSSES[bid]["parts"]), "cubes")
