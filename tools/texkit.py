#!/usr/bin/env python3
"""野怪模型的細緻貼圖（原版質感加強）。

舊做法：每個顏色一張 16×16 色塊，所有方塊的每一面都拉伸貼同一張，大塊糊、小塊擠。
新做法（只套用在 DETAILED 裡的野怪，首領不受影響）：
  - 每個方塊的每一面各有自己的一塊貼圖，1 像素模型 = 1 個貼圖像素，跟原版生物一樣的密度。
  - 依材質畫紋路：毛（毛流、毛尖）、皮（斑駁、毛孔）、鱗（一片片鱗）、石（斑塊、裂縫、亮點）、
    金屬（刷紋、亮帶、鉚釘）、腐（斑駁）；側面上亮下暗、頂面亮、底面暗、面的邊緣稍暗。
  - 每塊外圍留 1 像素同色邊，避免遠看時貼圖互相滲色。
  - 整張貼圖寬是 2 的次方、高是 16 的倍數，不會拖低遊戲貼圖集的 mipmap 等級。
"""
import math
import random
import zlib

from PIL import Image, ImageDraw

# 全部野怪模型（礫行蠕蟲照使用者要求維持原樣，不在名單內）
DETAILED = {
    "stonewolf", "boarman", "emberlizard", "frostwalker", "thunderbird", "rockbeast", "bogtoad", "rockthrower",
    "lavasalamander", "icewolf", "stormhawk", "rockgolem", "marshscorpion", "frostking", "stormqueen",
    "quakecolossus", "snakemother", "ashking", "scorchscorpion", "snowmane", "thundergoat", "sporeshroom",
    "muspelguard", "icebearking", "thundercyclops", "stonejotun", "nidhoggwhelp", "cryptsword", "cryptarcher",
    "caveolm", "cottonsprite", "sulfurgecko", "caveslime", "lostdwarf", "abysskeeper", "drownedghost",
    "abyssfish", "seapriest", "trialwind", "netherflame", "wailingsoul", "slag", "netherjailer", "netherboar",
    "voidwalker", "voidclam", "gravedigger", "lanternwraith", "graveknight",
}

FACES = ["north", "east", "south", "west", "up", "down"]
MEANDER = ["11111110", "10000010", "10111010", "10101010", "10100010", "10111110", "10000000", "11111111"]


# 會自動在腳掌前緣加上爪尖的模型（四足獸的 foot 也算；人形的腳、蹄不加）
PAW_FEET = {"rockbeast", "lavasalamander", "caveolm"}


def add_claws(bid, spec):
    """四足野怪的腳掌前緣加 2～3 根小爪尖，讓腳不再只是一塊方塊。"""
    if bid not in DETAILED or spec.get("_clawed"):
        return
    spec["_clawed"] = True
    add = []
    for p in spec["parts"]:
        name, f, t = p[0], p[1], p[2]
        tail = name.split("_", 1)[1] if "_" in name else ""
        if not (tail.startswith("paw") or (bid in PAW_FEET and (tail.startswith("foot") or tail.startswith("toe")))):
            continue
        w = t[0] - f[0]
        if w < 1.8 or t[1] - f[1] < 0.8:
            continue
        n = 3 if w >= 3.2 else 2
        bone = name.split("_", 1)[0]
        for i in range(n):
            cx = f[0] + w * (i + 0.5) / n
            add.append((f"{bone}_{tail}nail{i}", (cx - 0.35, f[1], f[2] - 0.7), (cx + 0.35, f[1] + 0.7, f[2] + 0.2), "_nail"))
    if add:
        spec["colors"].setdefault("_nail", ((222, 214, 196), "plain"))
        spec["parts"] = spec["parts"] + add


def wants(bid):
    return bid in DETAILED


def _n(s):
    return max(1, int(round(s)))


def face_size(f, t, fc):
    dx, dy, dz = (t[0] - f[0], t[1] - f[1], t[2] - f[2])
    if fc in ("north", "south"):
        return _n(dx), _n(dy)
    if fc in ("east", "west"):
        return _n(dz), _n(dy)
    return _n(dx), _n(dz)


class _Noise:
    """小型數值雜訊：格點隨機值＋雙線性內插。"""

    def __init__(self, rnd, step):
        self.r, self.step, self.cache = rnd.random() * 1000, step, {}

    def _g(self, i, j):
        k = (i, j)
        if k not in self.cache:
            self.cache[k] = random.Random(zlib.crc32(f"{i},{j},{self.r:.6f}".encode())).random() * 2 - 1
        return self.cache[k]

    def __call__(self, x, y):
        fx, fy = x / self.step, y / self.step
        i, j = math.floor(fx), math.floor(fy)
        a, b = fx - i, fy - j
        a, b = a * a * (3 - 2 * a), b * b * (3 - 2 * b)
        top = self._g(i, j) * (1 - a) + self._g(i + 1, j) * a
        bot = self._g(i, j + 1) * (1 - a) + self._g(i + 1, j + 1) * a
        return top * (1 - b) + bot * b


def _paint_face(w, h, rgb, kind, fc, rnd, group=""):
    """回傳 h 列 w 行的 RGB。"""
    side = fc not in ("up", "down")
    blob = _Noise(rnd, 3.0)
    blob2 = _Noise(rnd, 1.6)
    cols = [rnd.randint(-14, 14) for _ in range(w)]
    rows = [rnd.randint(-10, 10) for _ in range(h)]
    tiny = w <= 2 or h <= 2
    glow = kind == "plain" and max(rgb) >= 200 and tiny        # 小眼睛、小亮點：保持乾淨亮色
    cracks = set()
    if kind == "stone" and w >= 4 and h >= 4:
        for _ in range(1 + (w * h) // 60):
            x, y = rnd.randrange(w), rnd.randrange(h)
            for _ in range(rnd.randint(3, 3 + max(w, h) // 2)):
                cracks.add((x, y))
                x = min(w - 1, max(0, x + rnd.choice((-1, 0, 1))))
                y = min(h - 1, max(0, y + rnd.choice((0, 1, 1))))
    out = []
    for y in range(h):
        row = []
        for x in range(w):
            d = 0.0          # 加減亮度（0～255 的差值）
            m = 1.0          # 乘數
            r = rnd.random()
            if glow:
                d += rnd.randint(-4, 4)
            elif kind == "plain":
                d += rnd.randint(-5, 5) + blob(x, y) * 5
            elif kind == "fur":
                d += cols[x] * 0.8 + blob(x, y) * 8 + rnd.randint(-5, 5)
                if r < 0.13:
                    d -= 20                                   # 深色毛束
                elif r > 0.93:
                    d += 14                                   # 亮毛尖
                if side and y == h - 1 and h >= 3 and rnd.random() < 0.55:
                    d -= 18                                   # 下緣毛尖參差
            elif kind == "vein":
                d += blob(x, y) * 14 + blob2(x, y) * 5 + rnd.randint(-4, 4)
                if r < 0.05:
                    d -= 18                                   # 毛孔、斑點
            elif kind == "scale":
                ry = y // 2
                lx = (x + (ry % 2) * 2) % 4
                if y % 2 == 1:
                    d -= 20                                   # 每片鱗下緣的陰影
                elif lx == 0:
                    d -= 10
                elif lx == 1:
                    d += 12                                   # 鱗片亮面
                d += blob(x, y) * 6 + rnd.randint(-3, 3)
            elif kind == "stone":
                d += blob(x, y) * 16 + blob2(x, y) * 6 + rnd.randint(-5, 5)
                if (x, y) in cracks:
                    d -= 34
                elif r > 0.94:
                    d += 16
            elif kind == "metal":
                d += rows[y] * 0.6 + rnd.randint(-3, 3)
                if h >= 4 and y == max(1, h // 4):
                    d += 18                                   # 亮帶
                if w >= 6 and h >= 6 and (x, y) in ((1, 1), (w - 2, 1), (1, h - 2), (w - 2, h - 2)):
                    d += 26                                   # 鉚釘
            elif kind == "rot":
                d += blob(x, y) * 18 + rnd.randint(-6, 6)
                if blob2(x, y) > 0.45:
                    d -= 26
            elif kind == "meander":
                m *= 1.0 if MEANDER[y % 8][x % 8] == "1" else 0.45
            elif kind == "scar":
                d += rnd.randint(-5, 5)
                if abs(x - y) <= 0 and 2 <= y <= h - 3:
                    d += 50
            # 光影：側面上亮下暗、頂亮底暗；面的外圈稍暗，讓方塊輪廓清楚
            if not glow:
                if side:
                    if h > 1:
                        m *= 1.07 - 0.17 * (y / (h - 1))
                elif fc == "up":
                    m *= 1.06
                else:
                    m *= 0.84
                if not tiny and (x in (0, w - 1) or y in (0, h - 1)):
                    m *= 0.86
            if group.startswith("eye") and side and w >= 2 and h >= 2:
                if (x, y) == (0, 0):
                    d, m = 90, 1.0                            # 眼睛反光點
                elif (x, y) == (w - 1, h - 1):
                    m *= 0.55                                 # 瞳孔陰影
            row.append(tuple(max(0, min(255, int((v + d) * m))) for v in rgb))
        out.append(row)
    return out


def paint(bid, colors, parts):
    """parts：(名稱, from, to, 群組, ...)。回傳 (圖片, 每個方塊每一面的像素 UV [u1,v1,u2,v2])。"""
    rects = []      # (index, face, w, h)
    for i, p in enumerate(parts):
        f, t = p[1], p[2]
        for fc in FACES:
            w, h = face_size(f, t, fc)
            rects.append((i, fc, w, h))
    area = sum((w + 2) * (h + 2) for _, _, w, h in rects)
    W = 64
    while W * W < area * 1.25 or W < max(w + 2 for _, _, w, _ in rects):
        W *= 2
    # 層架式排列：高的先放
    order = sorted(range(len(rects)), key=lambda k: (-rects[k][3], -rects[k][2]))
    pos = {}
    x = y = shelf = 0
    for k in order:
        _, _, w, h = rects[k]
        if x + w + 2 > W:
            x, y, shelf = 0, y + shelf, 0
        pos[k] = (x, y)
        x += w + 2
        shelf = max(shelf, h + 2)
    H = y + shelf
    H = max(16, int(math.ceil(H / 16.0)) * 16)
    img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    px = img.load()
    uvs = [dict() for _ in parts]
    for k, (i, fc, w, h) in enumerate(rects):
        p = parts[i]
        col = colors[p[3]]
        kind = "plain"
        if len(col) == 2 and isinstance(col[1], str):
            col, kind = col
        rnd = random.Random(zlib.crc32(f"{bid}|{p[0]}|{fc}".encode()))
        tex = _paint_face(w, h, col, kind, fc, rnd, p[3])
        ox, oy = pos[k]
        for yy in range(-1, h + 1):
            for xx in range(-1, w + 1):
                c = tex[min(h - 1, max(0, yy))][min(w - 1, max(0, xx))]
                px[ox + 1 + xx, oy + 1 + yy] = c + (255,)
        uvs[i][fc] = [ox + 1, oy + 1, ox + 1 + w, oy + 1 + h]
    return img, uvs


# ------------------------------------------------------------------ 預覽：把貼圖真的畫上去
def _face_grid(fc, f, t):
    """回傳面的四個角（左上、右上、右下、左下）方便逐像素切格。"""
    x0, y0, z0 = f
    x1, y1, z1 = t
    if fc == "north":
        return [(x1, y1, z0), (x0, y1, z0), (x0, y0, z0), (x1, y0, z0)]
    if fc == "south":
        return [(x0, y1, z1), (x1, y1, z1), (x1, y0, z1), (x0, y0, z1)]
    if fc == "west":
        return [(x0, y1, z0), (x0, y1, z1), (x0, y0, z1), (x0, y0, z0)]
    if fc == "east":
        return [(x1, y1, z1), (x1, y1, z0), (x1, y0, z0), (x1, y0, z1)]
    if fc == "up":
        return [(x0, y1, z0), (x1, y1, z0), (x1, y1, z1), (x0, y1, z1)]
    return [(x0, y0, z1), (x1, y0, z1), (x1, y0, z0), (x0, y0, z0)]


NORM = {"north": (0, 0, -1), "south": (0, 0, 1), "west": (-1, 0, 0), "east": (1, 0, 0), "up": (0, 1, 0), "down": (0, -1, 0)}


def preview(path, elems, img, y_off, size=(900, 620)):
    PW, PH = size
    SS = 2
    out = Image.new("RGB", (PW * SS, PH * SS), (62, 66, 82))
    tex = img.load()
    views = []
    for k, yaw in enumerate((-35, 145)):
        ya, pa = math.radians(yaw), math.radians(-18)

        def proj(p):
            x, y, z = p[0] - 8, p[1] - y_off, p[2] - 8
            x2 = x * math.cos(ya) + z * math.sin(ya)
            z2 = -x * math.sin(ya) + z * math.cos(ya)
            y2 = y * math.cos(pa) - z2 * math.sin(pa)
            z3 = y * math.sin(pa) + z2 * math.cos(pa)
            return (x2, y2, z3)

        faces = []
        for e in elems:
            for fc in FACES:
                n = NORM[fc]
                nx = n[0] * math.cos(ya) + n[2] * math.sin(ya)
                nz = -n[0] * math.sin(ya) + n[2] * math.cos(ya)
                nz3 = n[1] * math.sin(pa) + nz * math.cos(pa)
                if nz3 > 0:
                    continue
                light = 0.62 + 0.38 * max(0, n[1] * 0.8 + nx * -0.3 + nz3 * -0.6)
                c4 = [proj(p) for p in _face_grid(fc, e["from"], e["to"])]
                faces.append((sum(p[2] for p in c4) / 4, c4, e["bb_uv"][fc], light))
        faces.sort(key=lambda a: -a[0])
        views.append(faces)
    pts_all = [p for v in views for _, c4, _, _ in v for p in c4]
    xs = [p[0] for p in pts_all]
    ys = [p[1] for p in pts_all]
    S = min((PW / 2 - 40) / max(1, max(xs) - min(xs)), (PH - 60) / max(1, max(ys) - min(ys))) * SS
    mx, my = (max(xs) + min(xs)) / 2, min(ys)
    d = ImageDraw.Draw(out)
    for k, faces in enumerate(views):
        cx = (PW / 4 + k * PW / 2) * SS
        for _, c4, uv, light in faces:
            u1, v1, u2, v2 = uv
            w, h = u2 - u1, v2 - v1
            a, b, c, dd = [((p[0] - mx) * S + cx, (PH - 30) * SS - (p[1] - my) * S) for p in c4]
            for j in range(h):
                for i in range(w):
                    def at(s, t):
                        top = (a[0] + (b[0] - a[0]) * s, a[1] + (b[1] - a[1]) * s)
                        bot = (dd[0] + (c[0] - dd[0]) * s, dd[1] + (c[1] - dd[1]) * s)
                        return (top[0] + (bot[0] - top[0]) * t, top[1] + (bot[1] - top[1]) * t)
                    q = [at(i / w, j / h), at((i + 1) / w, j / h), at((i + 1) / w, (j + 1) / h), at(i / w, (j + 1) / h)]
                    col = tex[u1 + i, v1 + j][:3]
                    col = tuple(min(255, int(v * light)) for v in col)
                    d.polygon(q, fill=col, outline=col)
            d.line([a, b, c, dd, a], fill=(20, 20, 26), width=1)
    out = out.resize((PW, PH), Image.LANCZOS)
    out.save(path)
