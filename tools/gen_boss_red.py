#!/usr/bin/env python3
"""紅階以上首領（彌諾陶洛斯重製、九頭蛇、美杜莎、地獄三頭犬、阿瑞斯、海拉、芬里爾）。
比例：1 格方塊＝1 公尺＝16 像素（人 1.8 公尺＝約 29 像素）。模型倍率一律 1.0，場地與判定框都依這個比例。
座標＝整體像素座標（x、z 以 8 為中心，y 從腳底 0 往上），可超過原版 −16～32 的限制：
gen_boss.build 會自動把骨頭切塊、平移回範圍內並把平移量寫進骨架檔。
"""
import math
import sys
import os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import gen_boss as G

B = G.BOSSES


def P(n, a, b, g, rot=None):
    f = (min(a[0], b[0]), min(a[1], b[1]), min(a[2], b[2]))
    t = (max(a[0], b[0]), max(a[1], b[1]), max(a[2], b[2]))
    return (n, f, t, g) if rot is None else (n, f, t, g, rot)


def C(n, c, s, g, rot=None):
    """以中心點＋尺寸（w,h,d）建方塊。"""
    return P(n, (c[0] - s[0] / 2, c[1] - s[1] / 2, c[2] - s[2] / 2), (c[0] + s[0] / 2, c[1] + s[1] / 2, c[2] + s[2] / 2), g, rot)


def M(parts):
    """左右鏡射（x → 16−x）。名稱的 L/R 後綴互換，其他的名稱加 m。"""
    out = []
    for p in parts:
        n, f, t, g = p[:4]
        pre, _, rest = n.partition("_")
        if pre.endswith("L"): pre = pre[:-1] + "R"
        elif pre.endswith("R"): pre = pre[:-1] + "L"
        else: rest = rest + "m"
        q = P(pre + "_" + rest, (16 - t[0], f[1], f[2]), (16 - f[0], t[1], t[2]), g)
        if len(p) > 4:
            ax, ang, o = p[4]
            q = (q[0], q[1], q[2], q[3], (ax, -ang if ax in ("y", "z") else ang, (16 - o[0], o[1], o[2])))
        out.append(q)
    return out


def curve(pts, n):
    """Catmull-Rom 曲線上取 n 個點。"""
    if len(pts) == 2:
        return [tuple(pts[0][k] + (pts[1][k] - pts[0][k]) * i / (n - 1) for k in range(3)) for i in range(n)]
    ext = [pts[0]] + list(pts) + [pts[-1]]
    segs = len(pts) - 1
    out = []
    for i in range(n):
        u = i / (n - 1) * segs
        j = min(int(u), segs - 1)
        t = u - j
        p0, p1, p2, p3 = ext[j], ext[j + 1], ext[j + 2], ext[j + 3]
        out.append(tuple(0.5 * ((2 * p1[k]) + (-p0[k] + p2[k]) * t + (2 * p0[k] - 5 * p1[k] + 4 * p2[k] - p3[k]) * t * t
                               + (-p0[k] + 3 * p1[k] - 3 * p2[k] + p3[k]) * t ** 3) for k in range(3)))
    return out


def tube(name, pts, r0, r1, groups, n=None, flat_y=1.0):
    """沿曲線疊方塊成管狀（蛇頸、尾巴、鎖鏈）。groups 可為字串或清單（輪流使用）。"""
    if isinstance(groups, str): groups = [groups]
    if n is None:
        length = sum(math.dist(pts[i], pts[i + 1]) for i in range(len(pts) - 1))
        n = max(3, int(length / (0.9 * (r0 + r1) / 2)))
    out = []
    for i, c in enumerate(curve(pts, n)):
        u = i / (n - 1)
        r = r0 + (r1 - r0) * u
        out.append(C(f"{name}{i}", c, (2 * r, 2 * r * flat_y, 2 * r), groups[(i // 2) % len(groups)]))
    return out


def fit(spec, k, kxz=None):
    """整隻等比縮放（以腳底中心為基準）。"""
    kh = k if kxz is None else kxz
    def sx(v): return 8 + (v - 8) * kh
    new = []
    for p in spec["parts"]:
        n, f, t, g = p[:4]
        q = (n, (sx(f[0]), f[1] * k, sx(f[2])), (sx(t[0]), t[1] * k, sx(t[2])), g)
        if len(p) > 4:
            ax, ang, o = p[4]
            q = q + ((ax, ang, (sx(o[0]), o[1] * k, sx(o[2]))),)
        new.append(q)
    spec["parts"] = new
    spec["pivots"] = {b: (sx(v[0]), v[1] * k, sx(v[2])) for b, v in spec["pivots"].items()}
    return spec


def remap(spec, sel, fn):
    """把名稱前綴（骨骼名）在 sel 裡的部件，全部套用座標變換 fn（點→點，必須是各軸正向縮放加平移）。"""
    new = []
    for p in spec["parts"]:
        n, f, t, g = p[:4]
        if n.split("_")[0] in sel:
            q = (n, fn(f), fn(t), g)
            if len(p) > 4:
                ax, ang, o = p[4]
                q = q + ((ax, ang, fn(o)),)
            new.append(q)
        else:
            new.append(p)
    spec["parts"] = new
    spec["pivots"] = {b: (fn(v) if b in sel else v) for b, v in spec["pivots"].items()}


def proportion(spec, leg, head, heads, wide=1.0, chains=()):
    """修頭重腳輕：腿（和拖地的鎖鏈）以地面為基準拉長 leg 倍，身體、頸、頭、尾整體抬高；
    頭部（heads 內的骨骼，不含頸）以各自中心縮成 head 倍；整隻左右加寬 wide 倍。"""
    legs = [b for b in spec["pivots"] if b.startswith("leg")]
    legtop = spec["pivots"][legs[0]][1]
    dy = legtop * (leg - 1)
    ground = set(legs) | set(chains)
    allb = {p[0].split("_")[0] for p in spec["parts"]}
    up = allb - ground
    P0 = min(q[1] for p in spec["parts"] if p[0].split("_")[0] in legs and not p[0].split("_", 1)[1].startswith(("paw", "claw", "link", "fetter", "rf"))
             for q in (p[1], p[2]))          # 小腿底部：腳掌與爪子不拉長，只拉長小腿以上
    kk = (legtop * leg - P0) / (legtop - P0)
    remap(spec, set(legs), lambda v: (v[0], v[1] if v[1] <= P0 else P0 + (v[1] - P0) * kk, v[2]))
    remap(spec, set(chains), lambda v: (v[0], v[1] * leg, v[2]))
    remap(spec, up, lambda v: (v[0], v[1] + dy, v[2]))
    for hb in heads:       # 頭縮小：以頭部方塊（不含頸）的中心為基準
        pts = [q for p in spec["parts"] if p[0].split("_")[0] == hb and not p[0].startswith(hb + "_neck") for q in (p[1], p[2])]
        c = [(min(q[i] for q in pts) + max(q[i] for q in pts)) / 2 for i in range(3)]
        keep = {p[0] for p in spec["parts"] if p[0].startswith(hb + "_neck")}
        new = []
        for p in spec["parts"]:
            if p[0].split("_")[0] == hb and p[0] not in keep:
                fn = lambda v: tuple(c[i] + (v[i] - c[i]) * head for i in range(3))
                q = (p[0], fn(p[1]), fn(p[2]), p[3])
                if len(p) > 4:
                    ax, ang, o = p[4]; q = q + ((ax, ang, fn(o)),)
                new.append(q)
            else:
                new.append(p)
        spec["parts"] = new
    if wide != 1.0:
        remap(spec, allb, lambda v: (8 + (v[0] - 8) * wide, v[1], v[2]))
    return spec


def broaden(spec, xs, legthick=1.3):
    """加寬：xs 為各骨骼的左右放大倍率（以中線 x=8 為基準）；腿另外以各部件自身中心把粗細放大 legthick，站姿隨身體撐開。"""
    new = []
    for p in spec["parts"]:
        pre = p[0].split("_")[0]
        k = xs.get(pre, 1.0)
        n, f, t, g = p[:4]
        if pre.startswith("leg"):
            cx, cz = (f[0] + t[0]) / 2, (f[2] + t[2]) / 2
            ncx = 8 + (cx - 8) * k
            hx, hz = (t[0] - f[0]) / 2 * legthick, (t[2] - f[2]) / 2 * legthick
            q = (n, (ncx - hx, f[1], cz - hz), (ncx + hx, t[1], cz + hz), g)
            if len(p) > 4:
                ax, ang, o = p[4]; q = q + ((ax, ang, (8 + (o[0] - 8) * k, o[1], o[2])),)
        else:
            fn = lambda v: (8 + (v[0] - 8) * k, v[1], v[2])
            q = (n, fn(f), fn(t), g)
            if len(p) > 4:
                ax, ang, o = p[4]; q = q + ((ax, ang, fn(o)),)
        new.append(q)
    spec["parts"] = new
    spec["pivots"] = {b: (8 + (v[0] - 8) * xs.get(b, 1.0), v[1], v[2]) for b, v in spec["pivots"].items()}
    return spec


import random


def roughen(spec, alt, seed=1, mind=9.0, per=0.010, size=(1.6, 3.4), cap=7):
    """放大後補回細節：在大方塊表面長出小突起（毛簇、鱗脊、鉚釘、裂岩），用互補色群組讓凹凸看得出來。"""
    rnd = random.Random(seed)
    out = []
    for i, p in enumerate(spec["parts"]):
        n, f, t, g = p[:4]
        if g not in alt or len(p) > 4:
            continue
        d = [t[k] - f[k] for k in range(3)]
        if sorted(d)[1] < mind:
            continue
        cnt = min(cap, int(2 * (d[0] * d[1] + d[1] * d[2] + d[0] * d[2]) * per))
        pre = n.split("_")[0]
        for j in range(cnt):
            face = rnd.choice(("up", "up", "n", "s", "e", "w"))
            sz = rnd.uniform(*size); h = rnd.uniform(1.0, 2.4)
            ax = {"up": 1, "n": 2, "s": 2, "e": 0, "w": 0}[face]
            lo = [f[k] + sz * 0.6 for k in range(3)]; hi = [t[k] - sz * 0.6 for k in range(3)]
            c = [rnd.uniform(lo[k], hi[k]) if hi[k] > lo[k] else (f[k] + t[k]) / 2 for k in range(3)]
            pos = face in ("up", "s", "e")
            c[ax] = (t[ax] if pos else f[ax]) + (h / 2 - 0.5) * (1 if pos else -1)
            a = list(c); b = list(c)
            for k in range(3):
                half = (h if k == ax else sz) / 2
                a[k] -= half; b[k] += half
            ng = alt[g]
            out.append((f"{pre}_rf{i}_{j}", tuple(a), tuple(b), ng))
    spec["parts"] = spec["parts"] + out
    return spec


def upscale(spec, k, alt, seed=1, **kw):
    fit(spec, k)
    return roughen(spec, alt, seed, **kw)


# ============================================================ 彌諾陶洛斯（重製：1.17 倍＝約 3.5 公尺，加戰鬥痕跡）
def make_minotaur():
    spec = G.copy.deepcopy(B["minotaur"])
    spec["colors"].update({"iron": ((70, 70, 78), "metal"), "blood": ((120, 20, 22), "plain"), "ember": ((255, 150, 60), "plain")})
    extra = []
    for bone in ("L",):
        extra += G.flat(
            G.L("arm", "manacle", (-9.9, 16.6, 1), (-0.5, 18.8, 13), "iron"),
            G.L("arm", "manacle2", (-10.1, 16.9, 2.4), (-9.6, 18.5, 4.6), "gold"),
            G.L("arm", "chain1", (-6.4, 14.4, 6), (-4.8, 16.6, 7.6), "iron"),
            G.L("arm", "chain2", (-6.0, 12.4, 6.5), (-5.2, 14.6, 7.2), "steel"),
            G.L("arm", "chain3", (-6.4, 10.6, 6), (-4.8, 12.6, 7.6), "iron"),
            G.L("arm", "chain4", (-6.0, 8.8, 6.5), (-5.2, 10.8, 7.2), "steel"),
            G.L("arm", "scar", (-9.1, 29, 2.8), (-8.6, 35, 3.6), "scar"),
        )
    extra += [
        ("body_strapA", (0.5, 28.8, 0.8), (16.5, 31, 1.7), "leather", ("z", -22.5, (8, 30, 1.2))),
        ("body_strapB", (0.5, 33.6, 0.8), (16.5, 35.8, 1.7), "leather", ("z", 22.5, (8, 34.6, 1.2))),
        ("body_strapbuckle", (6.8, 31.2, 0.4), (9.2, 33.6, 1.2), "gold"),
        ("body_war1", (2.6, 36.6, 0.5), (4.6, 39.6, 0.9), "blood"), ("body_war2", (11.4, 36.6, 0.5), (13.4, 39.6, 0.9), "blood"),
        ("body_war3", (5.4, 34.6, 0.5), (6.4, 37.2, 0.9), "blood"), ("body_war4", (9.6, 34.6, 0.5), (10.6, 37.2, 0.9), "blood"),
        ("body_skullL", (-1.2, 17.4, 6), (0.6, 21.4, 10), "horn"), ("body_skullLe", (-1.4, 19.2, 6.8), (-1.1, 20.6, 7.6), "hoof"),
        ("body_skullLe2", (-1.4, 19.2, 8.4), (-1.1, 20.6, 9.2), "hoof"),
        ("body_skullR", (15.4, 17.4, 6), (17.2, 21.4, 10), "horn"), ("body_skullRe", (15.1, 19.2, 6.8), (15.4, 20.6, 7.6), "hoof"),
        ("body_skullRe2", (15.1, 19.2, 8.4), (15.4, 20.6, 9.2), "hoof"),
    ]
    for i in range(5):
        extra.append((f"body_bspike{i}", (7.1, 29 + i * 3.4, 16.4), (8.9, 31.6 + i * 3.4, 19 - i * 0.3), "horn"))
    extra += [
        ("head_eyeglowL", (4.2, 43.7, -7.1), (6.6, 45.9, -6.8), "ember"), ("head_eyeglowR", (9.4, 43.7, -7.1), (11.8, 45.9, -6.8), "ember"),
        ("head_scarf", (10.6, 40.6, -10), (11.0, 46, -6.4), "scar"), ("head_hornband1", (-2.6, 44.2, 0.1), (-0.8, 45.6, 3.1), "gold"),
        ("head_hornband2", (16.8, 44.2, 0.1), (18.6, 45.6, 3.1), "gold"),
        ("weapon_blood_f", (22.1, 37, -8.6), (22.5, 41.6, -5), "blood"), ("weapon_blood_b", (22.1, 37.4, 12), (22.5, 42, 17), "blood"),
        ("weapon_notch", (20.2, 34, -10.6), (21.8, 35.6, -9.6), "hoof"),
    ]
    spec["parts"] = spec["parts"] + extra
    spec["big"] = True
    fit(spec, 1.84)      # 5.5 公尺（遊戲手感比例）
    roughen(spec, {"fur": "fur_dark", "fur_dark": "fur", "skin": "skin_dark", "bronze": "gold", "stone": "steel", "leather": "fur_dark"}, seed=11)
    ex = []
    # 放大後補細節：肩甲加刺、腰間多掛骷髏、斧柄骷髏、背脊骨刺加高、手腕鐵鍊加長
    for i in range(5):
        ex.append(P(f"armL_xsp{i}", (-22 + i * 2, 63 + (i % 2) * 3, 8 + i * 5), (-18 + i * 2, 74 + (i % 3) * 3, 12 + i * 5), "horn"))
        ex.append(P(f"armR_xsp{i}", (30 - i * 2, 63 + (i % 2) * 3, 8 + i * 5), (34 - i * 2, 74 + (i % 3) * 3, 12 + i * 5), "horn"))
    for i in range(7):
        ex.append(P(f"armL_xch{i}", (-12.6 - (i % 2) * 0.8, 28 - i * 3.4, 12.4), (-9.8 - (i % 2) * 0.8, 31 - i * 3.4, 15.2), "iron" if i % 2 else "steel"))
        ex.append(P(f"armR_xch{i}", (25.8 + (i % 2) * 0.8, 28 - i * 3.4, 12.4), (28.6 + (i % 2) * 0.8, 31 - i * 3.4, 15.2), "iron" if i % 2 else "steel"))
    for i in range(4):
        ex.append(P(f"body_xsk{i}", (4 + i * 5.2, 30, 2.6), (8 + i * 5.2, 35, 6.6), "horn"))
        ex.append(P(f"body_xske{i}", (4.8 + i * 5.2, 32, 2.2), (6.4 + i * 5.2, 33.8, 2.8), "hoof"))
    for i in range(7):
        ex.append(P(f"body_xbs{i}", (6.4, 50 + i * 6.4, 28.4 - i * 0.4), (9.6, 56 + i * 6.4, 33.4 - i * 0.4), "horn"))
    for i in range(5):
        ex.append(P(f"weapon_xsk{i}", (40.4, 6 + i * 11, 8.6), (44.2, 10.4 + i * 11, 12.4), "horn" if i % 2 else "bronze"))
    spec["parts"] = spec["parts"] + ex
    spec["psize"] = (900, 760)
    return spec


B["minotaur"] = make_minotaur()


# ============================================================ 美杜莎（蛇身女妖，約 3.3 公尺高）
def make_medusa():
    col = {
        "scale": ((52, 104, 76), "scale"), "scale_dark": ((30, 64, 50), "scale"), "belly": ((190, 196, 130), "plain"),
        "skin": ((150, 182, 132), "vein"), "skin_dark": ((112, 146, 100), "vein"), "gold": ((232, 192, 74), "metal"),
        "bronze": ((170, 116, 56), "metal"), "cloth": ((58, 30, 70), "plain"), "eye": ((210, 255, 70), "plain"),
        "snake1": ((72, 140, 80), "scale"), "snake2": ((120, 150, 60), "scale"), "snake3": ((52, 96, 120), "scale"),
        "fang": ((246, 240, 220), "plain"), "dark": ((20, 20, 26), "plain"), "red": ((220, 40, 40), "plain"),
        "steel": ((206, 212, 226), "metal"), "leather": ((70, 46, 32), "fur"), "stone": ((130, 130, 136), "stone"),
    }
    parts = []
    # 盤繞的蛇身（螺旋）
    spiral = []
    for i in range(46):
        th = i * 0.28
        r = 10.5 - i * 0.12
        spiral.append((8 + r * math.cos(th), 1.5 + i * 0.36, 8 + r * math.sin(th)))
    for i, c in enumerate(spiral):
        rr = 5.8 - i * 0.03
        parts.append(C(f"body_coil{i}", c, (2 * rr, 2 * rr * 0.9, 2 * rr), ["scale", "scale", "scale_dark"][i // 2 % 3]))
        if i % 3 == 0: parts.append(C(f"body_belly{i}", (c[0], c[1] - rr * 0.78, c[2]), (rr * 1.2, 1.6, rr * 1.2), "belly"))
    parts += [P("body_trunk", (2.5, 10, 2.5), (13.5, 24, 13.5), "scale"), P("body_trunk2", (3.4, 14, 1.8), (12.6, 22, 3), "belly")]
    # 軀幹：腰、胸、金色胸甲、肩
    parts += [
        P("body_waist", (4.6, 22, 5), (11.4, 28, 11), "skin"),
        P("body_chest", (3.2, 28, 4), (12.8, 37, 12), "skin"),
        P("body_cup1", (3.0, 30.4, 3.2), (7.8, 35, 5), "gold"), P("body_cup2", (8.2, 30.4, 3.2), (13, 35, 5), "gold"),
        P("body_sash", (3, 26.6, 4.4), (13, 28.6, 12.4), "cloth"), P("body_sashtail", (9, 19, 3.6), (12.2, 26.8, 4.4), "cloth"),
        P("body_belt", (4.4, 23.4, 4.6), (11.6, 25, 11.4), "gold"), P("body_beltgem", (7.2, 23.2, 4.2), (8.8, 25.2, 4.8), "eye"),
        P("body_collar", (4.4, 36, 5.2), (11.6, 38, 10.8), "gold"),
        P("body_neck", (6.4, 37, 6.6), (9.6, 41, 9.4), "skin_dark"),
        P("body_back", (3.6, 28, 11.8), (12.4, 36.6, 13), "skin_dark"),
    ]
    # 頭與臉
    parts += [
        P("head_head", (4.6, 40, 4.6), (11.4, 47.4, 11.6), "skin"),
        P("head_jaw", (5.4, 39.4, 4), (10.6, 41.6, 8), "skin_dark"),
        P("head_nose", (7.4, 42.4, 3.6), (8.6, 44.4, 4.6), "skin_dark"),
        P("head_eyeL", (5.4, 44.2, 4.2), (7.2, 45.6, 4.7), "eye"), P("head_eyeR", (8.8, 44.2, 4.2), (10.6, 45.6, 4.7), "eye"),
        P("head_browL", (5.2, 45.8, 4.1), (7.6, 46.6, 4.9), "dark"), P("head_browR", (8.4, 45.8, 4.1), (10.8, 46.6, 4.9), "dark"),
        P("head_mouth", (6.6, 41.2, 3.9), (9.4, 42, 4.5), "dark"),
        P("head_fang1", (6.8, 40.2, 3.7), (7.4, 41.8, 4.3), "fang"), P("head_fang2", (8.6, 40.2, 3.7), (9.2, 41.8, 4.3), "fang"),
        P("head_tiara", (4.2, 46.4, 4.2), (11.8, 47.8, 11.8), "gold"), P("head_tiaragem", (7.2, 46.4, 3.8), (8.8, 48.2, 4.6), "red"),
        P("head_earL", (3.8, 42, 7), (4.6, 44.4, 9.4), "skin_dark"), P("head_earR", (11.4, 42, 7), (12.2, 44.4, 9.4), "skin_dark"),
    ]
    # 手臂：左手攤開、右手握彎刀
    arm = G.flat(
        G.L("arm", "shoulder", (-0.4, 33.4, 5.4), (3.8, 37.6, 10.6), "gold"),
        G.L("arm", "upper", (0.6, 27.6, 6.2), (3.4, 34.4, 9.8), "skin"),
        G.L("arm", "lower", (0, 20.6, 6), (3, 27.8, 10), "skin"),
        G.L("arm", "bracer", (-0.4, 21.4, 5.6), (3.4, 25.6, 10.4), "bronze"),
        G.L("arm", "hand", (0.2, 17.8, 6.2), (3.2, 21, 9.8), "skin_dark"),
        G.L("arm", "claw1", (0.2, 15.4, 6.2), (1, 18, 7.2), "fang"), G.L("arm", "claw2", (1.4, 15.2, 7.2), (2.2, 18, 8.2), "fang"),
        G.L("arm", "claw3", (2.4, 15.4, 8.4), (3.2, 18, 9.4), "fang"),
    )
    parts += arm
    # 武器：彎刀
    parts += [
        P("weapon_grip", (12.9, 17.6, 7.2), (14.5, 23.6, 8.8), "leather"), P("weapon_guard", (12, 23.4, 6.2), (15.4, 24.8, 9.8), "gold"),
        P("weapon_b1", (13, 24.6, 7.3), (14.4, 33, 8.7), "steel"), P("weapon_b2", (13, 32.6, 6.4), (14.4, 38.6, 8.4), "steel"),
        P("weapon_b3", (13, 37.6, 4.8), (14.4, 42, 7.2), "steel"), P("weapon_b4", (13, 40.4, 3), (14.4, 44, 5.4), "steel"),
        P("weapon_edge", (14.4, 26, 5.6), (14.9, 40, 7.4), "gold"),
        P("weapon_pommel", (13, 16.6, 7), (14.6, 18, 9), "gold"),
    ]
    # 折起的金色翅膀
    wing = []
    for i in range(6):
        wing.append(P(f"wingS_f{i}", (2.6 - i * 1.5, 22 - i * 1.4, 12.6 + i * 0.5), (4.4 - i * 1.5, 40 - i * 2.2, 13.8 + i * 0.5), "gold", ("z", 22.5, (3.5 - i * 1.5, 38, 13))))
    wing += [P("wingS_arch", (3.4, 36, 12.2), (5.2, 41, 15), "bronze"), P("wingS_arch2", (-1.8, 36, 12.8), (3.4, 38, 14.6), "bronze")]
    parts += wing + M(wing)
    # 蛇髮
    hair = []
    snakes = [(-8, 0, "snake1"), (-5, -4, "snake2"), (-2, 6, "snake3"), (0, -8, "snake1"), (3, 3, "snake2"), (6, -5, "snake3"), (8, 7, "snake1"),
              (10, -2, "snake2"), (12, 5, "snake3")]
    for k, (ox, oz, gname) in enumerate(snakes):
        sx = 8 + ox * 0.55
        side = 1 if ox >= 0 else -1
        path = [(sx, 47, 8 + oz * 0.2), (8 + ox * 1.1, 51 + (k % 3) * 2, 8 + oz * 0.8 + 2), (8 + ox * 1.9, 52 + (k % 4) * 3, 8 + oz * 1.2 + 6),
                (8 + ox * 2.4 + side * 2, 44 - (k % 3) * 3, 8 + oz * 1.4 + 10)]
        hair += tube(f"hair_s{k}", path, 1.7, 1.0, gname, n=16)
        hx, hy, hz = path[-1]
        hair += [C(f"hair_h{k}", (hx, hy - 1, hz - 1), (2.6, 2.2, 3.2), gname), C(f"hair_e{k}", (hx, hy - 0.6, hz - 2.7), (1.6, 0.8, 0.5), "eye"),
                 C(f"hair_f{k}", (hx, hy - 2.4, hz - 2.2), (0.6, 1.2, 0.5), "fang")]
    parts += hair
    # 尾巴（尾端會擺動）
    tail = tube("tail_t", [(8, 4, 24), (8, 3.4, 34), (12, 3, 44), (10, 3, 54), (6, 3, 62)], 5.6, 1.4, ["scale", "scale", "scale_dark"], n=16)
    tail += [C("tail_r1", (6, 3, 63.4), (3, 3, 3), "gold"), C("tail_r2", (6, 3, 66), (2.6, 2.6, 2.6), "gold"), C("tail_r3", (6, 3, 68.4), (2.2, 2.2, 2.2), "gold")]
    parts += tail
    # 腳下散落的石化雕像碎塊
    for i, (x, z, h) in enumerate([(-14, 0, 5), (28, 4, 7), (-10, 20, 4), (26, -8, 6), (4, -20, 5)]):
        parts.append(P(f"body_stone{i}", (x, 0, z), (x + 4, h, z + 4), "stone"))
    spec = dict(colors=col, parts=parts, big=True, psize=(900, 620),
                pivots={"armL": (2.6, 35, 8), "armR": (13.4, 35, 8), "head": (8, 40, 8), "weapon": (13.7, 20, 8), "hair": (8, 46, 8), "tail": (8, 4, 24)})
    return fit(spec, 1.12, 1.3)


B["medusa"] = make_medusa()


# ============================================================ 地獄三頭犬（肩高 4 公尺，身長約 6 公尺）
def dhead(pre, ox, oy, oz, k, ember=True):
    """一顆犬頭，臉朝 −z，原點在頭的中心。"""
    def a(x, y, z): return (ox + x * k, oy + y * k, oz + z * k)
    parts = []
    def add(n, p0, p1, g, rot=None):
        parts.append(P(f"{pre}_{n}", a(*p0), a(*p1), g, rot))
    add("skull", (-9, -7, -14), (9, 9, 12), "fur"); add("snout", (-5.5, -6, -30), (5.5, 3, -13), "fur_dark")
    add("nose", (-3, 0.6, -31), (3, 4, -29), "dark"); add("bridge", (-4, 3, -28), (4, 6.4, -12), "fur")
    add("jaw", (-5, -12.5, -28), (5, -6, -8), "fur_dark"); add("tongue", (-2.6, -8, -27), (2.6, -6.6, -12), "tongue")
    for i, x in enumerate((-4.2, -1.6, 1.6, 4.2)):
        add(f"fangU{i}", (x - 0.7, -8, -29.6), (x + 0.7, -3.2 + (i % 3 == 0) * 1.6, -28.4), "bone")
    add("fangL1", (-4.2, -10.2, -29), (-3, -5, -27.6), "bone"); add("fangL2", (3, -10.2, -29), (4.2, -5, -27.6), "bone")
    add("eyeL", (-8.6, 4, -14.4), (-4.6, 6.2, -13.4), "eye"); add("eyeR", (4.6, 4, -14.4), (8.6, 6.2, -13.4), "eye")
    add("browL", (-9.4, 6, -14.6), (-3.4, 8.4, -9), "fur_dark"); add("browR", (3.4, 6, -14.6), (9.4, 8.4, -9), "fur_dark")
    add("earL", (-8.6, 8, 4), (-4.4, 19, 8.4), "fur_dark"); add("earR", (4.4, 8, 4), (8.6, 19, 8.4), "fur_dark")
    add("earinL", (-7.8, 9, 3.4), (-5.2, 16, 4.4), "ember_d"); add("earinR", (5.2, 9, 3.4), (7.8, 16, 4.4), "ember_d")
    add("mane1", (-8, -9, 6), (8, 10, 16), "fur_dark"); add("mane2", (-5, 6, 8), (5, 14, 18), "fur")
    add("scar", (3.6, 3.4, -20), (3.9, 8.4, -14), "scar")
    if ember:
        add("flame1", (-2.4, -7.6, -31), (2.4, -3, -29.4), "ember"); add("flame2", (-1.4, -3, -32), (1.4, 0, -30), "ember")
        add("ember1", (-5, 2, -9), (-3.4, 6, -8), "ember"); add("ember2", (3.4, 2, -9), (5, 6, -8), "ember")
    return parts


def dleg(pre, xc, zc, hind):
    if hind:
        top = [P(f"{pre}_thigh", (xc - 8, 30, zc - 9), (xc + 8, 56, zc + 9), "fur"), P(f"{pre}_thigh2", (xc - 6, 24, zc - 7), (xc + 6, 38, zc + 13), "fur_dark"),
               P(f"{pre}_hock", (xc - 4.4, 8, zc + 5), (xc + 4.4, 26, zc + 12.6), "fur_dark")]
        paw0 = zc + 1
    else:
        top = [P(f"{pre}_upper", (xc - 7.5, 30, zc - 8), (xc + 7.5, 56, zc + 8), "fur"), P(f"{pre}_lower", (xc - 4.6, 6, zc - 5), (xc + 4.6, 32, zc + 5), "fur_dark")]
        paw0 = zc
    return top + [P(f"{pre}_paw", (xc - 7, 0, paw0 - 10), (xc + 7, 6, paw0 + 5), "fur_dark")] + \
        [P(f"{pre}_claw{i}", (xc - 6 + i * 4.4, 0.4, paw0 - 12.4), (xc - 4.2 + i * 4.4, 3.4, paw0 - 9.6), "bone") for i in range(3)] + \
        [P(f"{pre}_ember", (xc - 7.2, 30 + (xc > 8) * 0, zc - 2), (xc - 6.5, 44, zc + 3), "ember")] if not hind else top + \
        [P(f"{pre}_paw", (xc - 7, 0, paw0 - 10), (xc + 7, 6, zc + 13), "fur_dark"), P(f"{pre}_ankle", (xc - 4.4, 5, zc + 5), (xc + 4.4, 9, zc + 12.6), "fur_dark")] + \
        [P(f"{pre}_claw{i}", (xc - 6 + i * 4.4, 0.4, paw0 - 12.4), (xc - 4.2 + i * 4.4, 3.4, paw0 - 9.6), "bone") for i in range(3)]


def make_cerberus():
    col = {
        "fur": ((104, 88, 92), "fur"), "fur_dark": ((58, 46, 52), "fur"), "ember": ((255, 120, 36), "plain"), "ember_d": ((176, 52, 22), "plain"),
        "bone": ((236, 228, 204), "plain"), "dark": ((10, 10, 12), "plain"), "tongue": ((196, 40, 52), "plain"), "eye": ((255, 214, 70), "plain"),
        "iron": ((84, 84, 98), "metal"), "steel": ((170, 176, 190), "metal"), "scale": ((64, 74, 44), "scale"), "scar": ((130, 100, 96), "scar"),
        "rock": ((54, 46, 52), "stone"),
    }
    parts = []
    for n, xc, zc, hind in (("legFL", -1, -14, False), ("legFR", 17, -14, False), ("legBL", -2, 52, True), ("legBR", 18, 52, True)):
        parts += dleg(n, xc, zc, hind)
    parts += [
        P("body_main", (-6, 30, -26), (22, 62, 58), "fur"), P("body_belly", (-4, 27, -20), (20, 31, 54), "fur_dark"),
        P("body_rump", (-4, 34, 50), (20, 60, 66), "fur"), P("body_mane1", (-7, 56, -30), (23, 72, -8), "fur_dark"),
        P("body_mane2", (-5, 62, -10), (21, 70, 24), "fur"), P("body_chest", (-6, 36, -34), (22, 60, -22), "fur"),
        P("body_collar", (-4, 46, -36), (20, 52, -32), "iron"),
    ]
    for i in range(10):
        z = -22 + i * 8.4
        h = 7 + (3 if i % 3 == 0 else 0) - i * 0.25
        parts.append(P(f"body_sp{i}", (6.4, 70 if i < 3 else 62, z), (9.6, (70 if i < 3 else 62) + h, z + 3), "bone"))
    for i in range(9):   # 側腹的熔岩裂紋
        z = -18 + i * 8.6
        parts.append(P(f"body_crackR{i}", (22, 38 + (i % 3) * 5, z), (22.6, 52 + (i % 2) * 5, z + 1.6), "ember"))
        parts.append(P(f"body_crackL{i}", (-6.6, 40 + (i % 3) * 4, z + 3), (-6, 54 + (i % 2) * 4, z + 4.6), "ember"))
    for i in range(6):   # 背上岩甲
        parts.append(P(f"body_rock{i}", (-2 + (i % 3) * 7.4, 62, -2 + i * 9), (3 + (i % 3) * 7.4, 66 + (i % 2) * 2, 5 + i * 9), "rock"))
    # 鎖鏈與項圈
    for i in range(8):
        parts.append(P(f"body_ch{i}", (-6.8, 50 - i * 3.4, -30 + i * 0.6), (-5.2, 52.2 - i * 3.4, -28.4 + i * 0.6), "steel" if i % 2 else "iron"))
    # 三顆頭：中央較大、兩側 0.8 倍
    neckC = tube("head1_neck", [(8, 56, -22), (8, 66, -36), (8, 74, -50)], 12, 9.4, "fur", n=9)
    parts += neckC + dhead("head1", 8, 76, -70, 1.45)
    for pre, sx in (("head2", -17), ("head3", 33)):
        sx2 = 8 + (sx - 8) * 1.45
        nk = tube(f"{pre}_neck", [(8 + (sx - 8) * 0.3, 54, -22), (8 + (sx2 - 8) * 0.8, 62, -36), (sx2, 66, -48)], 9.4, 7.6, "fur", n=8)
        parts += nk + dhead(pre, sx2, 68, -64, 1.2)
    parts += [P("head1_collar", (-2, 66, -54), (18, 74, -48), "iron")] + [P(f"head1_spike{i}", (0.2 + i * 3.9, 74, -53.6), (1.8 + i * 3.9, 80, -50), "steel") for i in range(5)]
    # 蛇尾
    tail = tube("tail_t", [(8, 52, 64), (8, 62, 78), (8, 72, 90), (8, 68, 104), (8, 56, 112)], 5, 2.2, ["scale", "scale", "fur_dark"], n=18)
    tail += [C("tail_h", (8, 53, 115), (6, 5, 8), "scale"), C("tail_e1", (5.6, 54.4, 118.6), (1.4, 1.2, 0.6), "ember"), C("tail_e2", (10.4, 54.4, 118.6), (1.4, 1.2, 0.6), "ember"),
             C("tail_f1", (6.6, 50.6, 118.4), (0.8, 2, 0.6), "bone"), C("tail_f2", (9.4, 50.6, 118.4), (0.8, 2, 0.6), "bone")]
    parts += tail
    return dict(colors=col, parts=parts, big=True, pscale=1.5, psize=(1100, 760),
                pivots={"legFL": (-1, 56, -14), "legFR": (17, 56, -14), "legBL": (-2, 56, 52), "legBR": (18, 56, 52),
                        "head1": (8, 56, -22), "head2": (-2, 54, -20), "head3": (18, 54, -20), "tail": (8, 52, 64)})


def _cerb():
    sp = upscale(make_cerberus(), 1.5, {"fur": "fur_dark", "fur_dark": "fur", "rock": "ember_d", "iron": "steel", "scale": "scale"}, seed=21)
    ex = []
    for i in range(18):    # 熔岩裂紋加密
        z = -50 + i * 7.4
        ex.append(P(f"body_xcR{i}", (31, 54 + (i % 4) * 7, z), (31.8, 70 + (i % 3) * 6, z + 2.4), "ember"))
        ex.append(P(f"body_xcL{i}", (-15.8, 56 + (i % 3) * 8, z + 4), (-15, 72 + (i % 4) * 5, z + 6.4), "ember"))
    for i in range(10):    # 背脊岩甲上的火冠
        ex.append(P(f"body_xfl{i}", (4 + (i % 3) * 5, 100 + (i % 2) * 2, -30 + i * 9), (8 + (i % 3) * 5, 108 + (i % 3) * 3, -26 + i * 9), "ember"))
    for i in range(6):     # 項圈與斷鏈
        ex.append(P(f"head1_xch{i}", (-3 + i * 3.8, 80, -52), (-1 + i * 3.8, 90 + (i % 2) * 3, -49), "steel"))
    sp["parts"] = sp["parts"] + ex
    return proportion(sp, 1.28, 0.86, ["head1", "head2", "head3"])


B["cerberus"] = _cerb()


# ============================================================ 芬里爾（肩高 8 公尺，身長約 15 公尺）
def make_fenrir():
    col = {
        "fur": ((98, 106, 124), "fur"), "fur_dark": ((56, 62, 80), "fur"), "fur_light": ((176, 186, 206), "fur"), "snow": ((236, 244, 252), "plain"),
        "ice": ((150, 214, 250), "stone"), "eye": ((120, 244, 255), "plain"), "bone": ((242, 240, 228), "plain"), "gum": ((120, 34, 44), "plain"),
        "tongue": ((190, 62, 78), "plain"), "dark": ((12, 14, 20), "plain"), "chain": ((190, 198, 214), "metal"), "rune": ((110, 200, 255), "plain"),
        "scar": ((176, 156, 160), "scar"), "gold": ((220, 190, 90), "metal"),
    }
    parts = []

    def leg(pre, xc, zc, hind):
        w = 8 if not hind else 9
        out = [P(f"{pre}_upper", (xc - w, 36, zc - w), (xc + w, 74 if not hind else 84, zc + w + (4 if hind else 0)), "fur"),
               P(f"{pre}_lower", (xc - 5.6, 8, zc - 5.6 + (4 if hind else 0)), (xc + 5.6, 40, zc + 5.6 + (6 if hind else 0)), "fur_dark"),
               P(f"{pre}_paw", (xc - 7.4, 0, zc - 12), (xc + 7.4, 10, zc + 6), "fur_dark"),
               P(f"{pre}_fetter", (xc - 6.8, 22, zc - 6.8 + (4 if hind else 0)), (xc + 6.8, 27, zc + 6.8 + (6 if hind else 0)), "chain"),
               P(f"{pre}_link1", (xc - 1.2, 11, zc - 8.4), (xc + 1.2, 22, zc - 6.8), "chain"),
               P(f"{pre}_fur", (xc - w - 1.4, 52, zc - 5), (xc - w + 1.2, 74, zc + 6), "fur_light")]
        out += [P(f"{pre}_claw{i}", (xc - 6 + i * 4.8, 0.4, zc - 14.6), (xc - 3.8 + i * 4.8, 4, zc - 11.6), "bone") for i in range(3)]
        return out
    for n, xc, zc, hind in (("legFL", -2, -26, False), ("legFR", 18, -26, False), ("legBL", -3, 64, True), ("legBR", 19, 64, True)):
        parts += leg(n, xc, zc, hind)
    parts += [
        P("body_main", (-14, 62, -40), (30, 112, 76), "fur"), P("body_chest", (-12, 52, -50), (28, 108, -20), "fur"),
        P("body_belly", (-8, 54, -34), (24, 64, 70), "fur_dark"), P("body_rump", (-10, 60, 58), (26, 108, 90), "fur"),
        P("body_mane1", (-12, 104, -46), (28, 130, -12), "fur_light"), P("body_mane2", (-8, 108, -14), (24, 124, 30), "fur"),
        P("body_snow", (-10, 124, -40), (26, 127, 0), "snow"), P("body_snow2", (-8, 112, 0), (24, 114.4, 70), "snow"),
        P("body_fetter", (-15, 76, -6), (31, 84, 4), "chain"), P("body_rune1", (30, 84, 8), (30.8, 98, 16), "rune"), P("body_rune2", (30, 74, 22), (30.8, 90, 28), "rune"),
        P("body_rune3", (-14.8, 86, 12), (-14, 100, 20), "rune"),
        P("body_scarA", (30, 66, 36), (30.6, 94, 40), "scar"), P("body_scarB", (30, 70, 46), (30.6, 98, 49), "scar"),
    ]
    for i in range(16):   # 脊背冰刺
        z = -36 + i * 7.6
        base = 112 + (14 if z < -12 else 0) if z < 0 else 114
        h = 14 + (i % 3) * 5 - (4 if i > 11 else 0)
        parts.append(P(f"body_sp{i}", (5.6, base, z), (10.4, base + h, z + 4.4), "ice" if i % 2 else "fur_light"))
    for i, (x, z, ang) in enumerate([(-8, -6, -22.5), (24, 6, 22.5), (-6, 34, -22.5), (22, 44, 22.5)]):
        parts.append(P(f"body_cr{i}", (x - 2.4, 112, z - 3), (x + 2.4, 138, z + 3), "ice", ("z", ang, (x, 112, z))))
    # 頭與頸（頭朝 −z）
    neck = tube("head_neck", [(8, 96, -44), (8, 112, -62), (8, 124, -80)], 22, 17, "fur", n=10)
    parts += neck
    ox, oy, oz = 8, 124, -98
    HK = 1.4
    def hd(n, a, b, g, rot=None): return P(f"head_{n}", (ox + a[0] * HK, oy + a[1] * HK, oz + a[2] * HK), (ox + b[0] * HK, oy + b[1] * HK, oz + b[2] * HK), g, rot)
    parts += [
        hd("skull", (-16, -14, -20), (16, 16, 14), "fur"), hd("snout", (-10, -10, -54), (10, 5, -20), "fur_dark"), hd("bridge", (-7, 5, -52), (7, 9, -18), "fur"),
        hd("nose", (-6, 3, -56), (6, 8, -52), "dark"), hd("browL", (-17, 9, -22), (-4, 15, -10), "fur_dark"), hd("brow", (4, 9, -22), (17, 15, -10), "fur_dark"),
        hd("eyeL", (-14, 4, -22), (-8, 9, -20.4), "eye"), hd("eyeR", (8, 4, -22), (14, 9, -20.4), "eye"),
        hd("upgum", (-9, -12, -50), (9, -9, -14), "gum"),
        hd("earL", (-15, 14, -4), (-7, 38, 6), "fur_dark"), hd("earR", (7, 14, -4), (15, 38, 6), "fur_dark"),
        hd("earinL", (-13.6, 16, -5), (-8.4, 32, -3.6), "fur_light"), hd("earinR", (8.4, 16, -5), (13.6, 32, -3.6), "fur_light"),
        hd("mane", (-20, -16, 6), (20, 22, 26), "fur_light"), hd("mane2", (-12, 16, 4), (12, 30, 22), "fur"),
        hd("scar1", (15.6, -4, -30), (16.4, 10, -24), "scar"), hd("scar2", (15.6, -4, -22), (16.4, 8, -17), "scar"),
        hd("collar", (-21, -16, 8), (21, -8, 12), "chain"),
        hd("frost1", (-8, 15, -14), (-4, 24, -10), "ice"), hd("frost2", (4, 15, -14), (8, 24, -10), "ice"),
    ]
    for i, x in enumerate((-8, -3, 3, 8)):   # 上排獠牙
        parts.append(hd(f"fangU{i}", (x - 1.6, -20 if i in (0, 3) else -16, -52), (x + 1.6, -9, -49), "bone"))
    for i in range(5):
        parts.append(hd(f"toothU{i}", (-8 + i * 3.6, -14, -44 + i * 0), (-6.6 + i * 3.6, -9, -42), "bone"))
    # 下顎（開闔）
    jaw = [P("jaw_main", (ox - 8.6 * HK, oy - 21 * HK, oz - 50 * HK), (ox + 8.6 * HK, oy - 13 * HK, oz - 8 * HK), "fur_dark"), P("jaw_chin", (ox - 6 * HK, oy - 24 * HK, oz - 48 * HK), (ox + 6 * HK, oy - 21 * HK, oz - 30 * HK), "fur"),
           P("jaw_tongue", (ox - 3.6 * HK, oy - 15 * HK, oz - 46 * HK), (ox + 3.6 * HK, oy - 13.4 * HK, oz - 14 * HK), "tongue"), P("jaw_gum", (ox - 7.6 * HK, oy - 14.4 * HK, oz - 48 * HK), (ox + 7.6 * HK, oy - 12.6 * HK, oz - 10 * HK), "gum")]
    for i, x in enumerate((-7, -2.4, 2.4, 7)):
        jaw.append(P(f"jaw_fang{i}", (ox + (x - 1.4) * HK, oy - 14 * HK, oz - 50 * HK), (ox + (x + 1.4) * HK, oy + (-4 - (i % 2) * 2) * HK, oz - 47.4 * HK), "bone"))
    parts += jaw
    # 斷裂的鎖鏈（頸圈拖下來）
    ch = tube("chain_c", [(8, 98, -66), (30, 74, -70), (38, 40, -62), (30, 8, -58), (14, 2, -44)], 2.6, 2.6, ["chain", "dark"], n=26)
    ch += tube("chain_d", [(8, 98, -66), (-22, 70, -66), (-32, 36, -56), (-24, 4, -48)], 2.6, 2.6, ["chain", "dark"], n=22)
    parts += ch
    # 尾
    tail = tube("tail_t", [(8, 96, 86), (8, 112, 106), (8, 128, 126), (8, 134, 148), (8, 124, 166)], 14, 6, ["fur", "fur", "fur_light"], n=22)
    tail += [C(f"tail_p{i}", (8 + (i - 2) * 5, 118 + (i % 2) * 6, 166 + i * 2), (9, 14, 9), "fur_light") for i in range(5)]
    parts += tail
    return dict(colors=col, parts=parts, big=True, pscale=1.0, psize=(1300, 900),
                pivots={"legFL": (-2, 76, -26), "legFR": (18, 76, -26), "legBL": (-3, 84, 64), "legBR": (19, 84, 64),
                        "head": (8, 100, -50), "jaw": (8, 118, -98), "tail": (8, 96, 86), "chain": (8, 98, -66)})


def _fen():
    sp = upscale(make_fenrir(), 1.25, {"fur": "fur_light", "fur_dark": "fur", "fur_light": "snow", "ice": "ice", "chain": "gold"}, seed=31, cap=4, per=0.006)
    ex = []
    for i in range(20):    # 符文與舊傷沿著身側
        z = -70 + i * 11
        ex.append(P(f"body_xrR{i}", (35.6, 90 + (i % 4) * 9, z), (36.6, 104 + (i % 3) * 8, z + 3), "rune"))
        ex.append(P(f"body_xrL{i}", (-20.6, 92 + (i % 3) * 10, z + 5), (-19.6, 106 + (i % 4) * 7, z + 8), "rune" if i % 3 else "scar"))
    for i in range(10):    # 肩頸冰霜結晶
        ex.append(P(f"head_xic{i}", (-28 + i * 6, 150 + (i % 3) * 4, -90 - (i % 2) * 6), (-24 + i * 6, 166 + (i % 4) * 5, -86 - (i % 2) * 6), "ice"))
    sp["parts"] = sp["parts"] + ex
    proportion(sp, 1.32, 0.84, ["head", "jaw"], chains=["chain"])
    return broaden(sp, {"body": 1.65, "legFL": 1.65, "legFR": 1.65, "legBL": 1.65, "legBR": 1.65, "head": 1.3, "jaw": 1.3, "chain": 1.3, "tail": 1.2})


B["fenrir"] = _fen()


# ============================================================ 九頭蛇（身長約 12 公尺，頸高 4～7 公尺）
def make_hydra():
    col = {
        "scale": ((56, 108, 70), "scale"), "scale_dark": ((30, 66, 48), "scale"), "belly": ((176, 186, 112), "plain"), "venom": ((140, 255, 60), "plain"),
        "eye": ((255, 232, 70), "plain"), "bone": ((240, 232, 206), "plain"), "mouth": ((156, 40, 66), "plain"), "mud": ((62, 54, 36), "stone"),
        "gold": ((230, 198, 82), "metal"), "gold_s": ((214, 170, 60), "scale"), "dark": ((14, 22, 18), "plain"), "scar": ((140, 120, 90), "scar"),
    }
    parts = [
        P("body_core", (-22, 8, -40), (38, 46, 100), "scale"), P("body_back", (-12, 40, -30), (28, 56, 84), "scale_dark"),
        P("body_belly", (-18, 2, -34), (34, 10, 96), "belly"), P("body_shoulder", (-18, 22, -48), (34, 44, -28), "scale"),
        P("body_rump", (-18, 16, 90), (34, 40, 108), "scale"),
    ]
    for i in range(12):   # 背脊刺
        z = -34 + i * 9.4
        parts.append(P(f"body_sp{i}", (6.4, 56, z), (9.6, 62 + (i % 3) * 3, z + 3.4), "bone"))
    for i, (x, z) in enumerate([(-22, -30), (34, -30), (-22, 72), (34, 72)]):   # 四隻粗腿與爪
        parts.append(P(f"body_leg{i}", (x - 4, 0, z - 8), (x + 14, 26, z + 12), "scale_dark"))
        parts += [P(f"body_claw{i}{j}", (x - 3 + j * 5, 0, z - 12), (x - 1 + j * 5, 3, z - 7.6), "bone") for j in range(3)]
    for i in range(8):    # 沼澤泥團與毒液斑
        parts.append(P(f"body_mud{i}", (-34 + i * 11, 0, -52 + (i % 3) * 8), (-26 + i * 11, 3 + (i % 3), -44 + (i % 3) * 8), "mud"))
    for i in range(7):
        parts.append(P(f"body_vn{i}", (38, 14 + (i % 3) * 7, -24 + i * 15), (38.6, 20 + (i % 3) * 7, -18 + i * 15), "venom"))
    # 九條蛇頸：3×3 排列，高度、方向各不相同
    layout = [(-14, -30, 78, -0.5, "scale"), (8, -34, 100, 0.0, "scale"), (30, -30, 84, 0.5, "scale"),
              (-16, -6, 104, -0.7, "scale_dark"), (8, -8, 124, 0.0, "gold_s"), (32, -6, 108, 0.7, "scale_dark"),
              (-14, 20, 86, -0.4, "scale"), (8, 24, 96, 0.1, "scale"), (30, 20, 80, 0.4, "scale")]
    for i, (bx, bz, h, side, g) in enumerate(layout, 1):
        gold = i == 5
        pre = f"hd{i}"
        base = (bx, 48, bz)
        fx = (bx - 8) * 1.9
        fz = (bz + 8) * 1.1 - 8
        top = (bx + fx, 48 + h, bz + fz - 14)
        mid1 = (bx + fx * 0.15, 48 + h * 0.35, bz + fz * 0.1)
        mid2 = (bx + fx * 0.6, 48 + h * 0.72, bz + fz * 0.5 - 4)
        r0, r1 = (11, 6) if gold else (7.4, 4.4)
        parts += tube(f"{pre}_n", [base, mid1, mid2, top], r0, r1, [g, "scale_dark"], n=int(h / 6.5) + 4)
        k = 2.0 if gold else 1.5
        hx, hy, hz = top[0], top[1] + 1, top[2] - 4
        def add(n, a, b, gg, rot=None): parts.append(P(f"{pre}_{n}", (hx + a[0] * k, hy + a[1] * k, hz + a[2] * k), (hx + b[0] * k, hy + b[1] * k, hz + b[2] * k), gg, rot))
        add("skull", (-6, -5, -9), (6, 5, 7), g); add("snout", (-4, -4, -20), (4, 2.6, -8), g); add("jaw", (-3.4, -7, -19), (3.4, -4, -6), "belly")
        add("mouth", (-3, -4.6, -19), (3, -3.4, -9), "mouth")
        add("fangL", (-3, -10, -19), (-2, -4, -17.4), "bone"); add("fangR", (2, -10, -19), (3, -4, -17.4), "bone")
        add("eyeL", (-6.6, 1.6, -7.8), (-4.4, 4, -6.6), "eye"); add("eyeR", (4.4, 1.6, -7.8), (6.6, 4, -6.6), "eye")
        add("crestL", (-10, -2, -2), (-6, 8, 6), "venom" if not gold else "gold"); add("crestR", (6, -2, -2), (10, 8, 6), "venom" if not gold else "gold")
        add("horn1", (-5, 5, 1), (-3, 11, 4), "bone"); add("horn2", (3, 5, 1), (5, 11, 4), "bone")
        add("drip", (-0.8, -14, -18), (0.8, -8, -16.6), "venom")
        if gold:
            add("crown", (-7, 5, -4), (7, 8.6, 6), "gold"); add("gem", (-1.4, 8.6, -4), (1.4, 12, -2), "venom")
    # 尾巴
    tail = tube("tail_t", [(8, 24, 104), (8, 20, 124), (18, 14, 146), (20, 9, 166)], 16, 3.4, ["scale", "scale", "scale_dark"], n=22)
    tail += [C(f"tail_s{i}", (8 + i * 2.6, 36 - i * 1.6, 112 + i * 10), (3, 8, 5), "bone") for i in range(4)]
    parts += tail
    return dict(colors=col, parts=parts, big=True, pscale=1.5, psize=(1200, 820),
                pivots={**{f"hd{i}": (layout[i - 1][0], 48, layout[i - 1][1]) for i in range(1, 10)}, "tail": (8, 24, 104)})


def _hyd():
    sp = upscale(make_hydra(), 1.33, {"scale": "scale_dark", "scale_dark": "scale", "gold_s": "gold", "belly": "belly", "mud": "mud"}, seed=41, cap=3, per=0.006)
    ex = []
    for i in range(16):    # 背脊毒囊與骨刺
        z = -60 + i * 14
        ex.append(P(f"body_xvn{i}", (-2 + (i % 3) * 7, 74 + (i % 2) * 3, z), (3 + (i % 3) * 7, 84 + (i % 3) * 3, z + 5), "venom"))
    for i in range(10):    # 身側舊傷（被砍斷又長出來的頸根）
        ex.append(P(f"body_xsc{i}", (60.2, 18 + (i % 4) * 9, -50 + i * 18), (61.2, 28 + (i % 3) * 8, -44 + i * 18), "scar"))
    sp["parts"] = sp["parts"] + ex
    return sp


B["hydra"] = _hyd()


# ============================================================ 阿瑞斯（戰神，約 5 公尺）
def make_ares():
    col = {
        "bronze": ((158, 108, 52), "metal"), "bronze_d": ((104, 70, 40), "metal"), "iron": ((46, 42, 52), "metal"), "crimson": ((150, 26, 32), "plain"),
        "crimson_d": ((88, 14, 22), "plain"), "gold": ((236, 194, 74), "metal"), "skin": ((176, 124, 98), "vein"), "skin_d": ((134, 90, 70), "vein"),
        "eye": ((255, 70, 40), "plain"), "steel": ((206, 212, 226), "metal"), "leather": ((60, 40, 32), "fur"), "ember": ((255, 150, 50), "plain"),
        "meander": ((226, 184, 66), "meander"), "bone": ((236, 228, 204), "plain"), "wood": ((90, 62, 42), "metal"),
    }
    parts = []
    legs = G.flat(
        G.L("leg", "boot", (-5, 0, 0), (7, 7, 18), "iron"), G.L("leg", "toe", (-4.4, 0, -2.4), (6.4, 4, 0), "bronze_d"),
        G.L("leg", "greave", (-4.4, 7, 2), (6.6, 25, 14), "bronze"), G.L("leg", "greave_m", (-4.6, 10, 1), (6.8, 22, 2.4), "meander"),
        G.L("leg", "knee", (-5, 24, 0.4), (7, 31, 5), "gold"), G.L("leg", "kneespike", (-0.6, 25.6, -2), (1.8, 29.4, 0.6), "bone"),
        G.L("leg", "thigh", (-4.6, 29, 1.6), (6.8, 46, 14.6), "bronze_d"), G.L("leg", "cuisse", (-5, 31, 0.8), (7.2, 44, 3), "bronze"),
    )
    parts += legs
    body = [
        P("body_pelvis", (-2, 42, 2), (18, 52, 14), "iron"), P("body_belt", (-2.6, 48, 1.4), (18.6, 52, 14.6), "gold"), P("body_buckle", (5.6, 47.6, 0.6), (10.4, 52.4, 1.6), "ember"),
        P("body_tasset1", (-2.6, 36, 1.4), (4, 48, 3), "crimson"), P("body_tasset2", (12, 36, 1.4), (18.6, 48, 3), "crimson"), P("body_tasset3", (4.4, 38, 1.4), (11.6, 48, 2.6), "crimson_d"),
        P("body_cuirass", (-4, 52, 0.4), (20, 74, 16), "bronze"), P("body_pecL", (-3.6, 62, -1.6), (7.8, 72, 1), "bronze"), P("body_pecR", (8.2, 62, -1.6), (19.6, 72, 1), "bronze"),
        P("body_ab1", (1.6, 53.6, -0.8), (6.8, 57.6, 0.6), "bronze_d"), P("body_ab2", (9.2, 53.6, -0.8), (14.4, 57.6, 0.6), "bronze_d"),
        P("body_ab3", (1.6, 58.4, -0.8), (6.8, 62, 0.6), "bronze_d"), P("body_ab4", (9.2, 58.4, -0.8), (14.4, 62, 0.6), "bronze_d"),
        P("body_emblem", (6, 63, -2.4), (10, 70, -1), "ember"), P("body_emblem2", (6.6, 61, -2), (9.4, 63, -1), "gold"),
        P("body_collar", (2, 74, 3), (14, 78, 13), "iron"), P("body_neck", (5, 74, 5), (11, 80, 11), "skin_d"),
        P("body_back", (-4, 52, 15.6), (20, 74, 18), "iron"), P("body_spine", (6.6, 52, 18), (9.4, 74, 19.4), "gold"),
        P("body_cape", (-2, 30, 18), (18, 76, 19.6), "crimson"), P("body_cape_d", (0, 20, 19.4), (16, 40, 20.6), "crimson_d"),
        P("body_cape_t1", (-1, 14, 20.4), (4.6, 30, 21.4), "crimson_d"), P("body_cape_t2", (6, 10, 20.4), (10.6, 28, 21.4), "crimson"), P("body_cape_t3", (12, 16, 20.4), (17, 32, 21.4), "crimson_d"),
        P("body_sheath", (-3.6, 36, 6), (-1.6, 52, 14), "leather"), P("body_hilt", (-3.8, 51, 8), (-1.4, 56, 12), "gold"), P("body_pommel", (-4, 55.6, 8.6), (-1.2, 58, 11.4), "ember"),
        P("body_trophy1", (13, 44, 0.4), (16, 48, 2.4), "bone"), P("body_trophy2", (2, 44, 0.4), (5, 48, 2.4), "bone"),
    ]
    parts += body
    # 頭盔與臉
    parts += [
        P("head_face", (3, 79, 3), (13, 88, 12), "skin"), P("head_helm", (2, 85, 1.6), (14, 93, 13.4), "bronze"), P("head_helm2", (2.4, 88, 1), (13.6, 95.4, 14), "bronze_d"),
        P("head_cheekL", (2, 79, 2), (4, 88, 9), "bronze"), P("head_cheekR", (12, 79, 2), (14, 88, 9), "bronze"),
        P("head_nasal", (7.2, 80, 1.4), (8.8, 90, 2.6), "bronze"), P("head_brow", (3, 86.4, 1.8), (13, 88.2, 3), "bronze"),
        P("head_eyeL", (4.4, 84.2, 2.6), (7, 86, 3), "eye"), P("head_eyeR", (9, 84.2, 2.6), (11.6, 86, 3), "eye"),
        P("head_mouth", (6.2, 80.2, 2.6), (9.8, 81.2, 3), "iron"), P("head_beard", (5.4, 76.6, 3), (10.6, 80.4, 7), "leather"),
        P("head_hornL", (0.6, 88, 4), (2.6, 96, 8), "bone"), P("head_hornR", (13.4, 88, 4), (15.4, 96, 8), "bone"),
        P("head_crestbar", (6.4, 94.6, 0.6), (9.6, 97, 14.4), "gold"),
    ]
    for i in range(9):   # 馬毛冠羽
        parts.append(P(f"head_plume{i}", (6.8, 96.6 + (i % 3) * 0.4 + max(0, 4 - abs(i - 4)) * 1.2, 0.2 + i * 1.7), (9.2, 99 + max(0, 4 - abs(i - 4)) * 1.6, 1.8 + i * 1.7), "crimson" if i % 2 else "crimson_d"))
    # 左臂＋巨盾；右臂＋長矛
    arm = G.flat(
        G.L("arm", "pauldron", (-16, 68, -1), (-3.6, 80, 17), "bronze"), G.L("arm", "pauldron2", (-17, 66, 0), (-13, 74, 16), "bronze_d"),
        G.L("arm", "spikeA", (-12, 80, 4), (-8.6, 89, 8), "bone"), G.L("arm", "spikeB", (-17, 74, 6), (-14, 82, 10), "bone"),
        G.L("arm", "upper", (-13, 56, 3.6), (-4.2, 70, 14), "skin"), G.L("arm", "vambrace", (-13.6, 40, 3), (-4, 57, 14.6), "bronze"),
        G.L("arm", "vambrace_m", (-14, 44, 4), (-13.6, 54, 13), "meander"), G.L("arm", "gauntlet", (-13, 32, 3.6), (-4.4, 41, 14), "iron"),
        G.L("arm", "knuckle", (-12.4, 30, 3), (-5, 33, 5), "bronze"),
    )
    parts += arm
    shield = [
        P("armL_shield", (-30, 36, -5), (-6, 74, -2.4), "bronze"), P("armL_rim1", (-30.6, 35.4, -5.4), (-5.4, 37.6, -2), "gold"), P("armL_rim2", (-30.6, 72.4, -5.4), (-5.4, 74.6, -2), "gold"),
        P("armL_rim3", (-30.6, 35.4, -5.4), (-28.4, 74.6, -2), "gold"), P("armL_rim4", (-7.6, 35.4, -5.4), (-5.4, 74.6, -2), "gold"),
        P("armL_boss", (-22, 50, -9), (-14, 62, -5), "gold"), P("armL_ember", (-20, 53, -10.4), (-16, 59, -9), "ember"),
        P("armL_ring", (-27, 40, -6.4), (-9, 42, -5), "bronze_d"), P("armL_ring2", (-27, 66, -6.4), (-9, 68, -5), "bronze_d"),
        P("armL_spk1", (-19, 74.6, -5), (-17, 80, -3), "bone"), P("armL_spk2", (-29, 56, -5), (-33, 58, -3), "bone"),
    ]
    parts += shield
    right = [
        P("armR_pauldron", (19.6, 68, -1), (32, 80, 17), "bronze"), P("armR_pauldron2", (29, 66, 0), (33, 74, 16), "bronze_d"),
        P("armR_spikeA", (24, 80, 4), (27.4, 89, 8), "bone"), P("armR_spikeB", (30, 74, 6), (33, 82, 10), "bone"),
        P("armR_upper", (20.2, 56, 3.6), (29, 70, 14), "skin"), P("armR_vambrace", (20, 40, 3), (29.6, 57, 14.6), "bronze"),
        P("armR_vambrace_m", (29.6, 44, 4), (30, 54, 13), "meander"), P("armR_gauntlet", (19.6, 32, 3.6), (29, 41, 14), "iron"),
        P("armR_fist", (20, 30, 3), (28.6, 33, 14), "skin_d"),
    ]
    parts += right
    spear = [
        P("weapon_shaft", (22.4, -2, 6.2), (25.6, 100, 9.8), "wood"), P("weapon_wrap1", (22, 28, 5.8), (26, 34, 10.2), "leather"), P("weapon_wrap2", (22, 38, 5.8), (26, 42, 10.2), "leather"),
        P("weapon_collar", (21.6, 100, 5.6), (26.4, 104, 10.4), "gold"),
        P("weapon_blade1", (22.8, 104, 7), (25.2, 120, 9), "steel"), P("weapon_blade2", (21.4, 106, 7.2), (26.6, 116, 8.8), "steel"),
        P("weapon_blade3", (23.4, 120, 7.4), (24.6, 128, 8.6), "steel"), P("weapon_edge", (20.8, 108, 7.4), (21.4, 114, 8.6), "gold"), P("weapon_edge2", (26.6, 108, 7.4), (27.2, 114, 8.6), "gold"),
        P("weapon_ember", (23, 104, 6.6), (25, 114, 7), "ember"),
        P("weapon_pennant", (25.6, 94, 7.4), (36, 100, 8.6), "crimson"), P("weapon_pennant2", (34, 90, 7.4), (42, 97, 8.6), "crimson_d"),
        P("weapon_butt", (22, -4, 5.8), (26, 0, 10.2), "bronze"),
    ]
    parts += spear
    spec = dict(colors=col, parts=parts, big=True, pscale=2.6, psize=(1000, 760),
                pivots={"legL": (1, 46, 8), "legR": (15, 46, 8), "armL": (-8, 72, 9), "armR": (24.6, 72, 9), "head": (8, 80, 8), "weapon": (24, 36, 8)})
    # 設計時身高約 100，縮到約 80 像素（5 公尺）
    return fit(spec, 0.80)


def _ares():
    sp = upscale(make_ares(), 1.4, {"bronze": "gold", "bronze_d": "bronze", "iron": "bronze_d", "crimson": "crimson_d", "skin": "skin_d"}, seed=51, mind=7.0)
    ex = []
    for i in range(12):    # 胸甲與肩甲上的鉚釘、戰痕
        ex.append(P(f"body_xrv{i}", (-4 + i * 2.4, 74 + (i % 3) * 5, -3.6), (-2.6 + i * 2.4, 76 + (i % 3) * 5, -2.2), "gold"))
    for i in range(6):     # 披風破口與腰間骷髏戰利品
        ex.append(P(f"body_xtr{i}", (-4 + i * 5.2, 58, -2.4), (-0.4 + i * 5.2, 63, 1.6), "bone"))
    for i in range(8):     # 長矛上的血跡與火焰
        ex.append(P(f"weapon_xfl{i}", (36 + (i % 2) * 1.6, 150 + i * 2.6, 9), (38.6 + (i % 2) * 1.6, 153 + i * 2.6, 12), "ember"))
    sp["parts"] = sp["parts"] + ex
    return sp


B["ares"] = _ares()


# ============================================================ 海拉（半死半生的冥界女王，約 4.5 公尺）
def make_hel():
    col = {
        "skin": ((218, 208, 218), "vein"), "skin_dead": ((74, 94, 88), "rot"), "bone": ((214, 210, 190), "plain"), "bone_d": ((150, 146, 130), "rot"),
        "robe": ((58, 48, 92), "plain"), "robe_t": ((58, 86, 78), "rot"), "hair": ((34, 30, 52), "fur"), "iron": ((72, 78, 94), "metal"),
        "ice": ((140, 222, 255), "plain"), "gflame": ((110, 255, 170), "plain"), "dark": ((8, 8, 12), "plain"), "gold": ((190, 170, 90), "metal"),
        "wood": ((52, 42, 46), "metal"), "scar": ((130, 120, 150), "scar"),
    }
    parts = []
    # 腿：左邊活人（被長袍蓋住），右邊白骨
    parts += [P("legL_thigh", (3, 16, 4.6), (7.6, 34, 11), "robe"), P("legL_shin", (3.2, 2, 5), (7.4, 17, 10.6), "skin"), P("legL_foot", (2.6, 0, 3), (7.8, 3, 12), "robe")]
    parts += [P("legR_femur", (9.4, 16, 6), (12, 34, 10), "bone"), P("legR_joint", (9, 15, 5.4), (12.4, 18, 10.6), "bone_d"),
              P("legR_tibia", (9.6, 3, 6.4), (11.6, 16, 9.8), "bone"), P("legR_foot", (9, 0, 4), (12.4, 3, 12.6), "bone_d")]
    parts += [P("legR_rag", (8.2, 20, 4.4), (12.8, 32, 11.4), "robe_t")]
    # 長袍裙襬：左半深紫黑、右半破爛腐綠，下緣參差
    for i in range(10):
        x0 = 1.2 + i * 1.36
        h = 6 + (i % 4) * 2.6 + (3 if i >= 5 else 0)
        parts.append(P(f"body_skirt{i}", (x0, h, 2.6 - (i % 2) * 0.6), (x0 + 1.4, 30, 13.4 + (i % 2) * 0.8), "robe" if i < 5 else "robe_t"))
    parts += [
        P("body_hip", (3.6, 28, 4.4), (12.4, 34, 11.6), "robe"), P("body_waistL", (4.6, 33, 5.2), (8, 42, 10.8), "robe"), P("body_ribspine", (7.4, 33, 9.2), (8.8, 52, 11), "bone_d"),
        P("body_waistR", (8, 33, 5.4), (11.6, 42, 10.6), "bone_d"),
        P("body_chestL", (3.4, 42, 4.6), (8, 54, 11.6), "robe"), P("body_chestLa", (3, 46, 3.8), (8, 51, 5), "skin"),
        P("body_neck", (6.4, 54, 6.4), (9.6, 58, 9.6), "skin"),
        P("body_back", (3.4, 36, 11.6), (12.6, 54, 12.8), "robe"), P("body_collar", (3.6, 52, 4.4), (12.4, 55, 11.8), "iron"),
        P("body_cape", (2, 8, 12.8), (14, 56, 14), "robe"), P("body_cape_t1", (1.4, 2, 13.8), (5, 30, 14.8), "robe_t"), P("body_cape_t2", (9, 0, 13.8), (14.4, 26, 14.8), "robe"),
        P("body_pend", (7.4, 40, 3.4), (8.8, 51, 4.2), "gold"), P("body_pendgem", (7, 38, 3), (9.2, 40.4, 4.4), "ice"),
    ]
    for i in range(5):   # 外露肋骨
        parts.append(P(f"body_rib{i}", (8, 43 + i * 2.2, 3.8 - (i == 2) * 0.4), (12.2, 44.2 + i * 2.2, 5), "bone"))
        parts.append(P(f"body_ribs{i}", (11.4, 43 + i * 2.2, 5), (12.4, 44.2 + i * 2.2, 11), "bone_d"))
    parts += [P("body_heart", (9.6, 46, 6), (11, 49, 8), "gflame")]
    # 頭：左半臉活人、右半臉骷髏
    parts += [
        P("head_faceL", (4.8, 58, 4.4), (8, 69, 11.4), "skin"), P("head_skullR", (8, 58, 4.4), (11.4, 69, 11.4), "bone"),
        P("head_jawR", (8, 57.2, 4.2), (10.6, 59.4, 8), "bone_d"), P("head_eyeL", (5.4, 63.4, 4), (7.4, 64.8, 4.4), "ice"), P("head_eyeR", (8.8, 63.4, 4), (10.8, 64.8, 4.4), "gflame"),
        P("head_socketR", (8.6, 63, 4.2), (11, 65.2, 4.5), "dark"), P("head_nose", (7.4, 61, 3.8), (8.6, 63, 4.6), "dark"),
        P("head_lipL", (5.6, 59.8, 4.2), (8, 60.6, 4.6), "robe"), P("head_teeth", (8, 59.6, 4), (10.4, 60.6, 4.4), "bone"),
        P("head_scar", (5.2, 60, 4.2), (5.6, 66, 4.5), "scar"),
        P("head_crown", (4.2, 68.4, 3.8), (11.8, 70.4, 11.8), "iron"),
    ]
    for i in range(7):
        parts.append(P(f"head_cspike{i}", (4.6 + i * 1.08, 70.4, 3.6 + (i % 2) * 7), (5.6 + i * 1.08, 74.4 + (i % 3) * 1.8, 4.6 + (i % 2) * 7), "iron"))
        parts.append(P(f"head_cflame{i}", (4.8 + i * 1.08, 74.4 + (i % 3) * 1.8, 3.8 + (i % 2) * 7), (5.4 + i * 1.08, 76.4 + (i % 3) * 1.8, 4.4 + (i % 2) * 7), "gflame"))
    # 長髮（隨動作擺動）
    for i, x in enumerate((3.2, 4.4, 5.6, 11.4, 12.4)):
        parts.append(P(f"hair_a{i}", (x, 36 - (i % 3) * 5, 10.6 + (i % 2)), (x + 1.4, 69, 13 + (i % 2)), "hair"))
    parts += [P("hair_top", (4, 68, 3.6), (12, 71, 12), "hair"), P("hair_sideL", (3.2, 58, 4.4), (4.8, 69, 12), "hair"), P("hair_back", (4, 40, 12.4), (12, 70, 14.4), "hair")]
    # 手臂：左手活人（持權杖）、右手白骨長爪
    parts += G.flat(
        [P("armL_shoulder", (-1.4, 52, 4.6), (4, 57.6, 11.4), "iron"), P("armL_upper", (-0.4, 42, 6), (3.6, 53, 10), "skin"), P("armL_lower", (-0.8, 32, 5.6), (3.2, 42, 10.4), "robe"),
         P("armL_hand", (-0.6, 28.6, 5.6), (3, 32.6, 10.2), "skin")] +
        [P(f"armL_claw{i}", (-0.4 + i * 1.2, 25.4, 5.8 + i * 1.3), (0.6 + i * 1.2, 28.8, 6.8 + i * 1.3), "skin") for i in range(3)],
    )
    parts += [P("armR_shoulder", (12, 52, 4.6), (17.4, 57.6, 11.4), "iron"), P("armR_upper", (12.6, 42, 6.6), (14.6, 53, 9.4), "bone"), P("armR_elbow", (12.2, 41, 6.2), (15, 43.4, 9.8), "bone_d"),
              P("armR_lower", (12.8, 31, 6.4), (14.6, 42, 9.6), "bone"), P("armR_hand", (12.4, 27.6, 5.8), (15, 31.4, 10.2), "bone_d")]
    parts += [P(f"armR_claw{i}", (12.4 + i * 1.0, 20, 5.8 + i * 1.3), (13.2 + i * 1.0, 27.8, 6.6 + i * 1.3), "bone") for i in range(4)]
    # 武器：骷髏法杖（右手）
    parts += [P("weapon_shaft", (14.4, 0, 7), (16.2, 66, 8.8), "wood"), P("weapon_skull", (12.8, 66, 5.8), (17.8, 73, 10.4), "bone"),
              P("weapon_skulleyeL", (13.4, 69, 5.4), (14.8, 70.6, 5.9), "gflame"), P("weapon_skulleyeR", (15.8, 69, 5.4), (17.2, 70.6, 5.9), "gflame"),
              P("weapon_jaw", (13.4, 64.4, 6.4), (17.2, 66.2, 9.6), "bone_d"), P("weapon_flame1", (14, 73, 7), (16.6, 79, 9.2), "gflame"), P("weapon_flame2", (14.8, 79, 7.6), (16, 83, 8.6), "gflame"),
              P("weapon_ring", (13.6, 58, 6.2), (17, 60, 9.6), "gold"), P("weapon_ring2", (13.6, 30, 6.2), (17, 32, 9.6), "gold")]
    # 繞身的亡魂（慢速繞轉）
    for i in range(14):
        th = i * 0.9
        r = 20 + (i % 3) * 3.4
        parts.append(C(f"wisp_{i}", (8 + r * math.cos(th), 8 + i * 4.2, 8 + r * math.sin(th)), (2.6, 3.6, 2.6), "ice" if i % 2 else "gflame"))
        parts.append(C(f"wisp_t{i}", (8 + r * math.cos(th - 0.18), 6.4 + i * 4.2, 8 + r * math.sin(th - 0.18)), (1.6, 2.2, 1.6), "ice"))
    spec = dict(colors=col, parts=parts, big=True, psize=(1000, 700),
                pivots={"legL": (5.4, 34, 8), "legR": (10.6, 34, 8), "armL": (1.4, 54, 8), "armR": (14.6, 54, 8), "head": (8, 58, 8), "weapon": (15.4, 30, 8),
                        "hair": (8, 66, 8), "wisp": (8, 8, 8)})
    return fit(spec, 1.0, 2.1)


B["hel"] = make_hel()


# ============================================================ 亡靈戰士：改成骷髏頭、靈魂火（取代原本的人臉）
def remake_draugr():
    sp = G.copy.deepcopy(B["draugr"])
    sp["colors"].update({"bone": ((218, 216, 198), "plain"), "bone_d": ((150, 148, 130), "rot"), "socket": ((8, 12, 16), "plain"), "soul": ((110, 230, 255), "plain")})
    sp["parts"] = [p for p in sp["parts"] if not p[0].startswith(("head_face", "head_nasal"))]
    ex = [
        ("head_skull", (4.6, 34.6, 0.6), (11.4, 41.8, 5.8), "bone"), ("head_cranium", (4.2, 38.6, 1.4), (11.8, 42.6, 10.8), "bone"),
        ("head_cheekL", (4.2, 35.2, 0.4), (5.6, 38.2, 3), "bone_d"), ("head_cheekR", (10.4, 35.2, 0.4), (11.8, 38.2, 3), "bone_d"),
        ("head_sockL", (5.2, 38.4, 0.2), (7.4, 40.8, 1.0), "socket"), ("head_sockR", (8.6, 38.4, 0.2), (10.8, 40.8, 1.0), "socket"),
        ("head_soulL", (5.8, 38.9, 0), (6.8, 40, 0.4), "soul"), ("head_soulR", (9.2, 38.9, 0), (10.2, 40, 0.4), "soul"),
        ("head_nose", (7.3, 36.6, 0.2), (8.7, 38.4, 1), "socket"),
        ("head_jaw", (5.4, 33.2, 0.6), (10.6, 35.2, 4.4), "bone_d"),
        ("head_tooth1", (5.8, 34.8, 0.2), (6.6, 36.2, 0.8), "bone"), ("head_tooth2", (7.1, 34.8, 0.2), (7.9, 36.2, 0.8), "bone"),
        ("head_tooth3", (8.4, 34.8, 0.2), (9.2, 36.2, 0.8), "bone"), ("head_tooth4", (9.7, 34.8, 0.2), (10.5, 36.2, 0.8), "bone"),
        ("head_crack", (7.8, 40.8, 0.2), (8.2, 43, 0.6), "bone_d"),
        ("head_flame1", (5.6, 44.2, 4), (7.2, 47.4, 6), "soul"), ("head_flame2", (8, 44.2, 5), (9.6, 48, 7), "soul"), ("head_flame3", (10, 44.2, 4), (11.2, 46.6, 6), "soul"),
        # 外露肋骨與骨手
        ("body_rib1", (3.8, 28, 2.4), (12.2, 29.2, 3.2), "bone"), ("body_rib2", (3.8, 30.6, 2.4), (12.2, 31.8, 3.2), "bone"), ("body_rib3", (3.8, 33.2, 2.4), (12.2, 34.4, 3.2), "bone"),
        ("body_spine", (7.4, 24, 2.6), (8.6, 36, 3.4), "bone_d"),
        ("body_soul", (7, 29.6, 2.4), (9, 32.4, 3.2), "soul"),
    ]
    sp["parts"] = sp["parts"] + ex
    sp["colors"]["eye"] = ((110, 230, 255), "plain")
    return sp


B["draugr"] = remake_draugr()


# ============================================================ 斯芬克斯：獅身、人面、鷹翼（約 4 公尺高，約 6 公尺長）
def make_sphinx():
    col = {
        "fur": ((214, 176, 106), "fur"), "fur_d": ((166, 126, 70), "fur"), "fur_l": ((238, 208, 146), "fur"), "skin": ((206, 150, 104), "vein"),
        "skin_d": ((160, 108, 72), "vein"), "gold": ((238, 196, 70), "metal"), "blue": ((40, 92, 190), "metal"), "blue_d": ((24, 56, 130), "metal"),
        "kohl": ((16, 14, 20), "plain"), "eye": ((255, 232, 110), "plain"), "claw": ((240, 232, 206), "plain"), "red": ((200, 40, 40), "plain"),
        "fe_g": ((236, 206, 96), "metal"), "fe_b": ((46, 110, 206), "metal"), "fe_w": ((244, 240, 226), "plain"), "stone": ((176, 150, 104), "stone"),
    }
    parts = []

    def leg(pre, xc, zc, hind):
        if hind:
            out = [P(f"{pre}_thigh", (xc - 6, 14, zc - 7), (xc + 6, 34, zc + 9), "fur"), P(f"{pre}_shin", (xc - 3.6, 4, zc + 2), (xc + 3.6, 16, zc + 9), "fur_d")]
            pz = zc + 5
        else:
            out = [P(f"{pre}_upper", (xc - 5.6, 14, zc - 6), (xc + 5.6, 36, zc + 6), "fur"), P(f"{pre}_lower", (xc - 4, 4, zc - 4), (xc + 4, 16, zc + 4), "fur_d")]
            pz = zc
        out += [P(f"{pre}_paw", (xc - 6, 0, pz - 9), (xc + 6, 5, pz + 4), "fur_d")]
        out += [P(f"{pre}_claw{i}", (xc - 5 + i * 3.6, 0.2, pz - 11), (xc - 3.6 + i * 3.6, 2.6, pz - 8.6), "claw") for i in range(3)]
        return out
    for n, xc, zc, hind in (("legFL", 0, -8, False), ("legFR", 16, -8, False), ("legBL", -1, 34, True), ("legBR", 17, 34, True)):
        parts += leg(n, xc, zc, hind)
    parts += [
        P("body_main", (-4, 28, -14), (20, 46, 40), "fur"), P("body_chest", (-4, 24, -18), (20, 44, -4), "fur_l"), P("body_belly", (-1, 25, -8), (17, 29, 36), "fur_d"),
        P("body_rump", (-3, 26, 34), (19, 44, 46), "fur"), P("body_collar", (-5, 40, -16), (21, 54, -4), "blue"),
        P("body_c1", (-5.4, 44, -17), (21.4, 46, -14), "gold"), P("body_c2", (-5.4, 48, -17), (21.4, 50, -14), "gold"), P("body_c3", (-5.4, 52, -17), (21.4, 54, -14), "gold"),
        P("body_band", (-4.4, 36, -10), (20.4, 38, 38), "blue_d"), P("body_bandg", (-4.6, 36.6, -10), (20.6, 37.4, 38), "gold"),
        P("body_ankh", (6.8, 40, -17.4), (9.2, 50, -16.2), "gold"), P("body_ankh2", (5, 46, -17.4), (11, 48, -16.2), "gold"),
    ]
    for i in range(6):   # 背脊與毛流
        parts.append(P(f"body_fur{i}", (6, 46, -8 + i * 8), (10, 49 + (i % 2), -4 + i * 8), "fur_l"))
    # 頸與人面（戴條紋頭巾 nemes、蛇形額飾、假鬍）
    parts += [
        P("head_neck", (4.4, 42, -16), (11.6, 56, -6), "skin"),
        P("head_face", (4.4, 54, -20), (11.6, 66, -9), "skin"), P("head_jaw", (5.4, 51.4, -19), (10.6, 54.4, -11), "skin_d"),
        P("head_nose", (7.2, 57, -21.4), (8.8, 61.4, -19.4), "skin_d"), P("head_lips", (6.2, 54, -20.4), (9.8, 55.4, -19.4), "red"),
        P("head_eyeL", (5, 61, -20.6), (7, 62.6, -19.8), "eye"), P("head_eyeR", (9, 61, -20.6), (11, 62.6, -19.8), "eye"),
        P("head_kohlL", (4.6, 60.6, -20.8), (7.4, 61.4, -19.4), "kohl"), P("head_kohlR", (8.6, 60.6, -20.8), (11.4, 61.4, -19.4), "kohl"),
        P("head_browL", (4.6, 63, -20.6), (7.4, 64, -19.4), "kohl"), P("head_browR", (8.6, 63, -20.6), (11.4, 64, -19.4), "kohl"),
        P("head_nemes", (2.6, 62, -22), (13.4, 70, -3), "blue"), P("head_nemes2", (3.4, 68, -22.6), (12.6, 72.4, -6), "gold"),
        P("head_stripe1", (2.4, 64, -21), (13.6, 65.4, -5), "gold"), P("head_stripe2", (2.4, 67, -21), (13.6, 68.4, -5), "gold"),
        P("head_lapL", (1.4, 44, -20), (4.2, 64, -10), "blue"), P("head_lapR", (11.8, 44, -20), (14.6, 64, -10), "blue"),
        P("head_lapgL", (1.2, 46, -20.4), (2.2, 62, -9.6), "gold"), P("head_lapgR", (13.8, 46, -20.4), (14.8, 62, -9.6), "gold"),
        P("head_uraeus", (7, 69.8, -23.6), (9, 76, -21.4), "gold"), P("head_uraeus2", (7.2, 74.6, -24.6), (8.8, 77.4, -22), "red"),
        P("head_beard", (7.1, 44, -22), (8.9, 54, -19.6), "blue"), P("head_beardg", (6.9, 52.6, -22.4), (9.1, 54, -19.6), "gold"),
        P("head_back", (3, 46, -6), (13, 70, 1), "blue_d"),
    ]
    # 鷹翼：兩側高高揚起，羽毛由金、藍、白排成層次
    for side, xs in (("L", -1), ("R", 1)):
        x0 = -4 if side == "L" else 20
        parts.append(P(f"plume{side}_arm", (x0 - 2 if side == "L" else x0, 44, 0), (x0 + 2 if side == "L" else x0 + 4, 64, 8), "gold"))
        for r_, (g, ln) in enumerate((("fe_g", 30), ("fe_b", 26), ("fe_w", 22))):
            for i in range(7):
                ang = (-8 - i * 11) * xs
                ox = x0 + xs * (4 + i * 3.2)
                oy = 60 - i * 2.4 - r_ * 3
                parts.append(P(f"plume{side}_f{r_}{i}", (ox - 1.4, oy, 2 + r_ * 2.2), (ox + 1.4, oy + ln - i * 1.6, 3.8 + r_ * 2.2), g, ("z", max(-45, min(45, ang)), (ox, oy, 3))))
    # 尾巴與尾簇
    parts += [P("tail_a", (7, 34, 44), (9, 36, 54), "fur_d"), P("tail_b", (7, 34, 53), (9, 44, 60), "fur_d"), P("tail_c", (7, 43, 58), (9, 48, 62), "fur_d"),
              P("tail_tuft", (5.6, 46, 58), (10.4, 56, 64), "gold"), P("tail_tuft2", (6.4, 50, 60), (9.6, 58, 62), "blue")]
    for i in range(4):   # 腳邊散落的石塊與沙堆
        parts.append(P(f"body_rock{i}", (-12 + i * 12, 0, -24 + (i % 2) * 6), (-8 + i * 12, 2 + i % 3, -20 + (i % 2) * 6), "stone"))
    return dict(colors=col, parts=parts, big=True, psize=(1000, 760),
                pivots={"legFL": (0, 36, -8), "legFR": (16, 36, -8), "legBL": (-1, 34, 34), "legBR": (17, 34, 34), "head": (8, 46, -12), "tail": (8, 34, 44)})


B["sphinx"] = make_sphinx()

if __name__ == "__main__":
    ids = sys.argv[1:] or ["minotaur", "medusa", "cerberus", "fenrir", "hydra", "ares", "hel", "draugr", "sphinx"]
    for bid in ids:
        G.build(bid, B[bid])
        print("ok", bid, len(B[bid]["parts"]), "cubes")
