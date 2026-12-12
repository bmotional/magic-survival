"""商人交易畫面底圖（村民交易介面）、百／十金幣圖示、裝備欄按鈕與七格剪影（2026-12-13，程式畫的暫用版）。

之後有 Gemini 美術圖時，換掉這裡畫的部分即可；座標照原版村民交易畫面（276×166，貼圖 512×256）：
付款格 (136,37)(162,37)、結果格 (220,37)、背包 (108,84) 起每格 18、快捷欄 y=142、
交易清單 (5,18) 起 88×20 共 7 列、捲軸 (94,18) 6×27、可捲動高度 139。
"""
import json, os
from PIL import Image, ImageDraw, ImageEnhance

ROOT = os.path.join(os.path.dirname(__file__), "..")
MC = os.path.join(ROOT, "resourcepack", "assets", "minecraft", "textures", "gui", "container")
MS = os.path.join(ROOT, "resourcepack", "assets", "magicsurvival")

BG = (14, 12, 20, 255)
WELL = (9, 8, 13, 255)
EDGE = (64, 58, 70, 255)
HILITE = (90, 82, 96, 255)
LINE = (236, 214, 178, 255)
GOLD = (214, 168, 74, 255)
PARCH = (222, 204, 166, 255)
PARCH_EDGE = (150, 120, 80, 255)


def villager():
    S = 4
    img = Image.new("RGBA", (512 * S, 256 * S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)

    def R(x1, y1, x2, y2, fill=None, outline=None, width=1, radius=0):
        box = [x1 * S, y1 * S, x2 * S - 1, y2 * S - 1]
        if radius:
            d.rounded_rectangle(box, radius=radius * S, fill=fill, outline=outline, width=width * S // 2 or 1)
        else:
            d.rectangle(box, fill=fill, outline=outline, width=width * S // 2 or 1)

    # 外框
    R(0, 0, 276, 166, fill=BG, outline=LINE, width=2, radius=4)
    R(2, 2, 274, 164, outline=(120, 104, 86, 255), width=1, radius=3)
    # 標題列與背包標題列（原版文字是深灰色，所以墊淺色羊皮紙底）
    R(4, 3, 272, 16, fill=PARCH, outline=PARCH_EDGE, width=1, radius=2)
    R(105, 70, 272, 82, fill=PARCH, outline=PARCH_EDGE, width=1, radius=2)
    # 交易清單凹槽與捲軸軌道
    R(4, 17, 102, 160, fill=WELL, outline=EDGE, width=1)
    R(93, 18, 101, 159, fill=(20, 18, 26, 255), outline=EDGE, width=1)

    def cell(x, y, w=18, h=18, out=EDGE):
        R(x, y, x + w, y + h, fill=WELL, outline=out, width=1)
        d.line([x * S + 3, y * S + 3, (x + w) * S - 4, y * S + 3], fill=HILITE, width=1)

    # 付款兩格、結果格（大一點、金邊）
    cell(135, 36)
    cell(161, 36)
    cell(215, 32, 26, 26, out=GOLD)
    # 箭頭
    ax, ay = 185, 41
    d.rectangle([ax * S, (ay + 2) * S, (ax + 18) * S, (ay + 5) * S], fill=LINE)
    d.polygon([((ax + 18) * S, (ay - 2) * S), ((ax + 26) * S, (ay + 3.5) * S), ((ax + 18) * S, (ay + 9) * S)], fill=LINE)
    # 付款區上方的小字提示用的金線裝飾
    d.line([135 * S, 31 * S, 179 * S, 31 * S], fill=(120, 104, 86, 255), width=S // 2)
    # 背包 3×9 與快捷欄
    for r in range(3):
        for c in range(9):
            cell(107 + c * 18, 83 + r * 18)
    for c in range(9):
        cell(107 + c * 18, 141)
    os.makedirs(MC, exist_ok=True)
    img.save(os.path.join(MC, "villager.png"))
    img.crop((0, 0, 276 * S, 166 * S)).resize((276 * 2, 166 * 2), Image.LANCZOS).save(
        os.path.join(ROOT, "art", "ui", "_preview_villager.png"))


def item(name, tex, model_only=False):
    os.makedirs(os.path.join(MS, "items"), exist_ok=True)
    os.makedirs(os.path.join(MS, "models", "item"), exist_ok=True)
    with open(os.path.join(MS, "items", name + ".json"), "w") as f:
        json.dump({"model": {"type": "minecraft:model", "model": "magicsurvival:item/" + name}}, f, indent=1)
    with open(os.path.join(MS, "models", "item", name + ".json"), "w") as f:
        json.dump({"parent": "minecraft:item/generated", "textures": {"layer0": "magicsurvival:item/" + name}}, f, indent=1)
    if tex is not None:
        tex.save(os.path.join(MS, "textures", "item", name + ".png"))


def coins():
    base = Image.open(os.path.join(MS, "textures", "item", "gold_coin.png")).convert("RGBA")
    item("coin_100", base.copy())
    # 十金幣：小一號、偏銅色
    small = base.resize((96, 96), Image.LANCZOS)
    small = ImageEnhance.Color(small).enhance(0.75)
    r, g, b, a = small.split()
    r = r.point(lambda v: min(255, int(v * 1.05)))
    g = g.point(lambda v: int(v * 0.82))
    b = b.point(lambda v: int(v * 0.7))
    small = Image.merge("RGBA", (r, g, b, a))
    canvas = Image.new("RGBA", base.size, (0, 0, 0, 0))
    canvas.paste(small, (16, 16), small)
    item("coin_10", canvas)


# 16×16 剪影：每個字元一格，# 是剪影
SHAPES = {
    "slot_helmet": [
        "................",
        "................",
        "....########....",
        "...##########...",
        "..############..",
        "..############..",
        "..###......###..",
        "..###......###..",
        "..###......###..",
        "..##........##..",
        "................",
        "................", "................", "................", "................", "................"],
    "slot_chest": [
        "................",
        "..####....####..",
        ".######..######.",
        ".##############.",
        ".##############.",
        "..############..",
        "...##########...",
        "...##########...",
        "...##########...",
        "...##########...",
        "...##########...",
        "...##########...",
        "...##########...",
        "................", "................", "................"],
    "slot_legs": [
        "................",
        "...##########...",
        "...##########...",
        "...##########...",
        "...####..####...",
        "...####..####...",
        "...####..####...",
        "...####..####...",
        "...####..####...",
        "...####..####...",
        "...####..####...",
        "...####..####...",
        "................", "................", "................", "................"],
    "slot_boots": [
        "................", "................", "................", "................",
        "...###....###...",
        "...###....###...",
        "...###....###...",
        "...###....###...",
        "...###....###...",
        "..####...####...",
        ".#####..#####...",
        ".#####..#####...",
        "................", "................", "................", "................"],
    "slot_gloves": [
        "................",
        "......#.#.#.....",
        "....#.#.#.#.....",
        "....#.#.#.#.....",
        "....#######.....",
        "....#######.##..",
        "....#########...",
        "....########....",
        "....#######.....",
        ".....######.....",
        ".....######.....",
        ".....######.....",
        "................", "................", "................", "................"],
    "slot_necklace": [
        "................",
        "...#........#...",
        "...#........#...",
        "....#......#....",
        "....#......#....",
        ".....#....#.....",
        "......#..#......",
        ".......##.......",
        "......####......",
        ".....######.....",
        "......####......",
        ".......##.......",
        "................", "................", "................", "................"],
    "slot_belt": [
        "................", "................", "................", "................", "................",
        "################",
        "######....######",
        "######.##.######",
        "######....######",
        "################",
        "................", "................", "................", "................", "................", "................"],
}


def silhouettes():
    for name, rows in SHAPES.items():
        im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
        px = im.load()
        for y, row in enumerate(rows[:16]):
            for x, ch in enumerate(row[:16]):
                if ch == "#":
                    px[x, y] = (200, 200, 210, 110)
        item(name, im)


def equip_button():
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()
    for y, row in enumerate(SHAPES["slot_chest"]):
        for x, ch in enumerate(row):
            if ch == "#":
                edge = any(
                    not (0 <= x + dx < 16 and 0 <= y + dy < 16) or SHAPES["slot_chest"][y + dy][x + dx] != "#"
                    for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)))
                px[x, y] = (120, 80, 30, 255) if edge else (226, 178, 80, 255)
    # 右下角小加號
    for i in range(11, 16):
        px[13, i - 0 if i < 16 else 15] = (255, 245, 200, 255)
    for i in range(11, 16):
        px[i, 13] = (255, 245, 200, 255)
    item("equip_button", im)


if __name__ == "__main__":
    villager()
    coins()
    silhouettes()
    equip_button()
    print("done")
