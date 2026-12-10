#!/usr/bin/env python3
"""對話框內的樹狀圖用字型（font magicsurvival:tree）。

節點字元 = U+F000 + 節點序號*24 + 變體；節點序號依 ICON_IDS（0–5 技能、6–17 天賦，要與 TreePicture.java 一致）。
  變體 0 鎖定、1 可點、1+等級 = 已點（天賦最高 6、技能最高 20；數字直接畫在圖上）。
其他字元：U+F300 選取環、U+F310 連線（暗）、U+F311 連線（亮）。
空白（space 提供者）：U+F3F0 +6 間隔、U+F3F1 -28 退回、U+F3F3 +28 空格、U+F3F4 +108 置中邊距。
節點 64x64 像素顯示成 27 介面像素高（三行字高），前進距離 28；連線圖 64x21 顯示 9 高（一行）。
"""
import json, os
from PIL import Image, ImageDraw, ImageFilter, ImageFont

HERE = os.path.dirname(__file__)
OUT = os.path.join(HERE, "..", "resourcepack", "assets", "magicsurvival")
ICONS = os.path.join(OUT, "textures", "item")
FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
ICON_IDS = ["ember_pillar", "blast", "meteor", "meteor_shower", "fire_dash", "detonate",
            "spell_mastery", "element_boost", "crit_rate", "crit_damage", "vitality", "guard",
            "cooldown", "mana_cap", "mana_regen", "mana_save", "range", "move_speed"]
SKILL_COUNT = 6
MAX_SKILL, MAX_TALENT = 20, 6
GOLD = (214, 176, 96)
BRIGHT = (255, 224, 140)
DIM = (86, 80, 98)
WHITE = (205, 205, 216)


def octagon(s, cut):
    return [(cut, 0), (s - cut, 0), (s, cut), (s, s - cut), (s - cut, s), (cut, s), (0, s - cut), (0, cut)]


def node(icon_id, state, lv, mx):
    """state: locked / avail / active / max"""
    S = 64
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    ring = {"locked": DIM, "avail": WHITE, "active": GOLD, "max": BRIGHT}[state]
    if state in ("active", "max"):
        glow = Image.new("RGBA", (S, S), (0, 0, 0, 0))
        ImageDraw.Draw(glow).polygon(octagon(S - 4, 14), outline=ring + (255,), width=5)
        img.alpha_composite(glow.filter(ImageFilter.GaussianBlur(3)))
    d = ImageDraw.Draw(img)
    poly = [(x + 2, y + 2) for x, y in octagon(S - 5, 14)]
    d.polygon(poly, fill=(12, 10, 18, 240), outline=ring + (255,), width=4 if state == "max" else 3)
    ic = Image.open(os.path.join(ICONS, "skill_%s.png" % icon_id)).convert("RGBA").resize((38, 38), Image.LANCZOS)
    if state == "locked":
        a = ic.split()[3].point(lambda v: int(v * 0.35))
        g = ic.convert("L").convert("RGBA")
        g.putalpha(a)
        ic = g
    img.alpha_composite(ic, (11, 9))
    if lv > 0:
        r = 15
        cx, cy = 47, 47
        d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=(10, 8, 14, 255), outline=ring + (255,), width=2)
        f = ImageFont.truetype(FONT, 21 if lv < 10 else 17)
        t = str(lv)
        bb = d.textbbox((0, 0), t, font=f)
        d.text((cx - (bb[2] + bb[0]) / 2, cy - (bb[3] + bb[1]) / 2 - 1), t, font=f, fill=BRIGHT + (255,))
    px = img.load()                       # 左右邊緣各放一個幾乎透明的點，避免遊戲裁掉空白邊
    for x in (0, S - 1):
        r, g, b, a = px[x, S // 2]
        px[x, S // 2] = (r, g, b, max(a, 1))
    return img


def ring_overlay():
    S = 64
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.polygon([(x - 1, y - 1) for x, y in octagon(S + 1, 14)], outline=(255, 255, 255, 255), width=3)
    glow = img.filter(ImageFilter.GaussianBlur(2))
    glow.alpha_composite(img)
    px = glow.load()
    for x in (0, S - 1):
        r, g, b, a = px[x, S // 2]
        px[x, S // 2] = (r, g, b, max(a, 1))
    return glow


def connector(color):
    img = Image.new("RGBA", (64, 21), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rectangle([29, 0, 34, 20], fill=color + (255,))
    px = img.load()
    for x in (0, 63):
        px[x, 10] = color + (1,)
    return img


def main():
    fd = os.path.join(OUT, "textures", "font")
    os.makedirs(fd, exist_ok=True)
    providers = []

    def add(name, img, ascent, height, code):
        img.save(os.path.join(fd, name))
        providers.append({"type": "bitmap", "file": "magicsurvival:font/" + name, "ascent": ascent,
                          "height": height, "chars": [chr(code)]})

    for n, iid in enumerate(ICON_IDS):
        mx = MAX_SKILL if n < SKILL_COUNT else MAX_TALENT
        base = 0xF000 + n * 24
        add("tn_%d_0.png" % n, node(iid, "locked", 0, mx), 7, 27, base)
        add("tn_%d_1.png" % n, node(iid, "avail", 0, mx), 7, 27, base + 1)
        for lv in range(1, mx + 1):
            add("tn_%d_%d.png" % (n, lv + 1), node(iid, "max" if lv == mx else "active", lv, mx), 7, 27, base + 1 + lv)
    add("tn_ring.png", ring_overlay(), 7, 27, 0xF300)
    add("tn_conn_dim.png", connector((70, 64, 82)), 7, 9, 0xF310)
    add("tn_conn_gold.png", connector(GOLD), 7, 9, 0xF311)
    providers.append({"type": "space", "advances": {
        chr(0xF3F0): 6, chr(0xF3F1): -28, chr(0xF3F3): 28, chr(0xF3F4): 108, " ": 4}})
    with open(os.path.join(OUT, "font", "tree.json"), "w", encoding="utf-8") as fh:
        json.dump({"providers": providers}, fh, ensure_ascii=False, indent=1)
    print("tree glyphs", len(providers))


if __name__ == "__main__":
    main()
