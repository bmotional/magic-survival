#!/usr/bin/env python3
"""用程式畫技能與天賦圖示（發光線條風格，64x64），暫代 AI 生成圖；之後有正式圖只要放進 art/skills/<名稱>.png 就會覆蓋。
輸出：textures/item/skill_<id>.png、models/item/skill_<id>.json、items/skill_<id>.json
"""
import json
import math
import os

from PIL import Image, ImageDraw, ImageFilter

HERE = os.path.dirname(__file__)
OUT = os.path.join(HERE, "..", "resourcepack", "assets", "magicsurvival")
ART = os.path.join(HERE, "..", "art", "skills")
S = 64
K = 8                      # 超取樣倍率
W = S * K

COL = {"fire": (255, 130, 40), "atk": (255, 90, 70), "life": (110, 230, 120), "cast": (90, 170, 255), "move": (190, 130, 255),
       "ice": (110, 200, 255), "storm": (255, 225, 90), "earth": (200, 150, 90),
       "poison": (130, 225, 80), "summon": (205, 125, 255)}


def pt(x, y):
    return (x * K, y * K)


def new():
    im = Image.new("RGBA", (W, W), (0, 0, 0, 0))
    return im, ImageDraw.Draw(im)


def ln(d, pts, w=2.2, col=(255, 255, 255, 255)):
    d.line([pt(*p) for p in pts], fill=col, width=int(w * K), joint="curve")


def circle(d, c, r, w=2.2, col=(255, 255, 255, 255)):
    d.ellipse([pt(c[0] - r, c[1] - r), pt(c[0] + r, c[1] + r)], outline=col, width=int(w * K))


def arc(d, c, r, a0, a1, w=2.2, col=(255, 255, 255, 255)):
    d.arc([pt(c[0] - r, c[1] - r), pt(c[0] + r, c[1] + r)], a0, a1, fill=col, width=int(w * K))


def poly(d, pts, w=2.2, col=(255, 255, 255, 255), close=True):
    p = list(pts) + ([pts[0]] if close else [])
    ln(d, p, w, col)


def flame(d, cx, base, h, wd):
    """一簇火焰輪廓。"""
    pts = [(cx, base), (cx - wd, base - h * 0.35), (cx - wd * 0.5, base - h * 0.6), (cx - wd * 0.15, base - h * 0.55),
           (cx, base - h), (cx + wd * 0.35, base - h * 0.6), (cx + wd, base - h * 0.35), (cx, base)]
    poly(d, pts, 2.2)


def star(d, c, r1, r2, n=8, w=2.0):
    pts = []
    for i in range(n * 2):
        a = math.pi * i / n - math.pi / 2
        r = r1 if i % 2 == 0 else r2
        pts.append((c[0] + r * math.cos(a), c[1] + r * math.sin(a)))
    poly(d, pts, w)


def drop(d, cx, cy, r):
    pts = [(cx, cy - r * 1.5)]
    for i in range(0, 181, 15):
        a = math.radians(i)
        pts.append((cx + r * math.sin(a) * (-1 if False else 1) * math.cos(0), cy + r * 0.3 - r * math.cos(a) * 0.0))
    # 水滴：尖頭加圓底
    pts = [(cx, cy - r * 1.6), (cx - r * 0.9, cy - r * 0.1)]
    for i in range(0, 181, 20):
        a = math.radians(180 - i)
        pts.append((cx + r * math.cos(a) * 1.0, cy + r * 0.45 + r * 0.9 * math.sin(math.radians(i)) * 1.0 - r * 0.55))
    pts += [(cx + r * 0.9, cy - r * 0.1)]
    poly(d, pts, 2.2)


# ---- 各圖示 ----
def i_ember_pillar(d):
    flame(d, 32, 52, 38, 11)
    ln(d, [(20, 52), (44, 52)], 2.2)
    ln(d, [(22, 57), (42, 57)], 1.6)


def i_blast(d):
    circle(d, (32, 32), 8)
    circle(d, (32, 32), 17, 1.8)
    for i in range(12):
        a = math.pi * 2 * i / 12
        ln(d, [(32 + 21 * math.cos(a), 32 + 21 * math.sin(a)), (32 + 27 * math.cos(a), 32 + 27 * math.sin(a))], 2.0)


def i_meteor(d):
    circle(d, (40, 40), 11)
    circle(d, (40, 40), 5, 1.8)
    for off in (-6, 0, 6):
        ln(d, [(30 + off, 30 - off), (10 + off, 10 - off)], 2.0)


def i_shower(d):
    for (x, y) in ((22, 26), (38, 40), (46, 20)):
        circle(d, (x, y), 5, 2.0)
        ln(d, [(x - 4, y - 4), (x - 14, y - 14)], 1.8)
    ln(d, [(14, 54), (50, 54)], 1.6)


def i_dash(d):
    poly(d, [(46, 32), (28, 14), (28, 25), (12, 25), (12, 39), (28, 39), (28, 50)], 2.2)
    for y in (24, 32, 40):
        ln(d, [(56, y), (48, y)], 1.8)


def i_detonate(d):
    star(d, (32, 32), 24, 10, 10)
    circle(d, (32, 32), 5, 1.8)


def i_spell(d):
    star(d, (32, 32), 22, 9, 5)
    circle(d, (32, 32), 4, 1.6)


def i_element(d):
    flame(d, 32, 54, 44, 14)
    flame(d, 32, 48, 24, 7)


def i_crit_rate(d):
    circle(d, (32, 32), 18)
    ln(d, [(32, 6), (32, 22)], 2.0)
    ln(d, [(32, 42), (32, 58)], 2.0)
    ln(d, [(6, 32), (22, 32)], 2.0)
    ln(d, [(42, 32), (58, 32)], 2.0)
    circle(d, (32, 32), 3, 1.6)


def i_crit_dmg(d):
    star(d, (32, 32), 26, 8, 6)


def i_vitality(d):
    pts = []
    for i in range(0, 361, 10):
        t = math.radians(i)
        x = 16 * math.sin(t) ** 3
        y = -(13 * math.cos(t) - 5 * math.cos(2 * t) - 2 * math.cos(3 * t) - math.cos(4 * t))
        pts.append((32 + x * 1.5, 34 + y * 1.5))
    poly(d, pts, 2.2)


def i_guard(d):
    poly(d, [(32, 8), (52, 15), (50, 36), (32, 56), (14, 36), (12, 15)], 2.4)
    ln(d, [(32, 16), (32, 46)], 1.8)
    ln(d, [(20, 28), (44, 28)], 1.8)


def i_cooldown(d):
    circle(d, (32, 32), 22)
    ln(d, [(32, 32), (32, 18)], 2.2)
    ln(d, [(32, 32), (43, 38)], 2.2)
    for i in range(12):
        a = math.pi * 2 * i / 12
        ln(d, [(32 + 19 * math.cos(a), 32 + 19 * math.sin(a)), (32 + 22 * math.cos(a), 32 + 22 * math.sin(a))], 1.6)


def i_mana_cap(d):
    drop(d, 32, 36, 14)
    ln(d, [(32, 34), (32, 48)], 2.0)
    ln(d, [(25, 41), (39, 41)], 2.0)


def i_mana_regen(d):
    drop(d, 32, 34, 11)
    arc(d, (32, 36), 22, 200, 340, 2.2)
    poly(d, [(50, 32), (54, 42), (44, 40)], 1.8, close=False)
    arc(d, (32, 36), 22, 20, 160, 2.2)
    poly(d, [(14, 40), (10, 30), (20, 32)], 1.8, close=False)


def i_mana_save(d):
    drop(d, 32, 36, 14)
    ln(d, [(25, 42), (39, 42)], 2.2)


def i_range(d):
    for r in (8, 16, 24):
        circle(d, (32, 32), r, 1.8)
    for i in range(4):
        a = math.pi / 2 * i
        ln(d, [(32 + 24 * math.cos(a), 32 + 24 * math.sin(a)), (32 + 29 * math.cos(a), 32 + 29 * math.sin(a))], 2.0)


def i_move(d):
    for x in (14, 28, 42):
        poly(d, [(x, 16), (x + 14, 32), (x, 48)], 2.4, close=False)


# ---- 冰／雷／土 技能圖示（暫定，之後可用 art/skills/<id>.png 覆蓋） ----
def i_fireball(d):
    circle(d, (30, 34), 11, 2.4)
    flame(d, 30, 40, 17, 7)
    ln(d, [(41, 26), (56, 14)], 2.4); ln(d, [(42, 32), (58, 24)], 2.0); ln(d, [(40, 21), (50, 8)], 2.0)


def i_ice_shard(d):
    poly(d, [(32, 6), (42, 30), (32, 58), (22, 30)], 2.4)
    ln(d, [(32, 6), (32, 58)], 1.6); ln(d, [(22, 30), (42, 30)], 1.6)
    ln(d, [(50, 14), (56, 8)], 1.8); ln(d, [(14, 46), (8, 52)], 1.8)


def i_frost_nova(d):
    c = (32, 32)
    for i in range(6):
        a = math.pi * i / 3
        ln(d, [c, (32 + 24 * math.cos(a), 32 + 24 * math.sin(a))], 2.2)
        for sgn in (-1, 1):
            b = a + sgn * 0.6
            ln(d, [(32 + 15 * math.cos(a), 32 + 15 * math.sin(a)), (32 + 21 * math.cos(b), 32 + 21 * math.sin(b))], 1.8)
    circle(d, c, 6, 1.8)


def i_blizzard(d):
    for i, (x, y) in enumerate([(14, 12), (32, 8), (50, 14), (22, 30), (42, 32), (12, 48), (32, 52), (52, 46)]):
        ln(d, [(x - 4, y), (x + 4, y)], 1.8); ln(d, [(x, y - 4), (x, y + 4)], 1.8); ln(d, [(x - 3, y - 3), (x + 3, y + 3)], 1.4); ln(d, [(x - 3, y + 3), (x + 3, y - 3)], 1.4)
    ln(d, [(6, 22), (20, 20), (34, 26), (58, 24)], 1.6)


def bolt(d, x, w=2.6):
    ln(d, [(x + 4, 6), (x - 6, 30), (x + 2, 30), (x - 8, 58)], w)


def i_lightning_strike(d):
    bolt(d, 34)
    circle(d, (26, 54), 6, 1.6)
    ln(d, [(48, 40), (54, 34)], 1.8)


def i_chain_lightning(d):
    pts = [(8, 18), (22, 30), (16, 38), (34, 46), (44, 30), (56, 44)]
    ln(d, pts, 2.4)
    for q in [(8, 18), (34, 46), (56, 44)]:
        circle(d, q, 4, 2.0)


def i_wind_step(d):
    ln(d, [(8, 22), (36, 22), (46, 14), (54, 20)], 2.4)
    ln(d, [(8, 34), (48, 34), (56, 42), (48, 50)], 2.4)
    ln(d, [(14, 46), (32, 46)], 2.0)
    ln(d, [(40, 8), (52, 8)], 1.6)


def i_hurricane(d):
    for r in (6, 12, 18, 24):
        arc(d, (32, 32), r, 200 + r * 4, 200 + r * 4 + 250, 2.2)
    circle(d, (32, 32), 2, 2.0)


def i_wind_blessing(d):
    arc(d, (32, 34), 20, 200, 340, 2.4)
    ln(d, [(12, 34), (52, 34)], 2.0)
    ln(d, [(32, 10), (32, 20)], 2.0); ln(d, [(20, 14), (24, 22)], 1.8); ln(d, [(44, 14), (40, 22)], 1.8)
    bolt(d, 36, 2.0)


def i_granite_shield(d):
    poly(d, [(14, 10), (50, 10), (52, 34), (32, 58), (12, 34)], 2.6)
    ln(d, [(32, 10), (32, 56)], 1.6); ln(d, [(14, 28), (50, 28)], 1.6)


def i_rock_shot(d):
    poly(d, [(36, 14), (50, 20), (52, 36), (40, 46), (26, 40), (24, 24)], 2.4)
    ln(d, [(36, 14), (34, 32), (40, 46)], 1.4)
    ln(d, [(4, 24), (20, 28)], 2.0); ln(d, [(2, 34), (18, 36)], 2.0); ln(d, [(6, 44), (22, 42)], 2.0)


def i_earth_spike(d):
    for cx, h in ((18, 26), (32, 44), (46, 30)):
        poly(d, [(cx - 7, 58), (cx, 58 - h), (cx + 7, 58)], 2.4)
    ln(d, [(6, 58), (58, 58)], 2.2)


def i_sandstorm(d):
    for y, x0 in ((14, 8), (26, 14), (38, 6), (50, 16)):
        arc(d, (x0 + 22, y), 14, 180, 340, 2.2)
    for x, y in ((50, 18), (54, 34), (46, 48), (10, 52)):
        circle(d, (x, y), 1.8, 1.6)


ICONS = {
    "ember_pillar": ("fire", i_ember_pillar), "blast": ("fire", i_blast), "meteor": ("fire", i_meteor),
    "meteor_shower": ("fire", i_shower), "fire_dash": ("fire", i_dash), "detonate": ("fire", i_detonate),
    "spell_mastery": ("atk", i_spell), "element_boost": ("atk", i_element), "crit_rate": ("atk", i_crit_rate),
    "crit_damage": ("atk", i_crit_dmg), "vitality": ("life", i_vitality), "guard": ("life", i_guard),
    "cooldown": ("cast", i_cooldown), "mana_cap": ("cast", i_mana_cap), "mana_regen": ("cast", i_mana_regen),
    "fireball": ("fire", i_fireball), "ice_shard": ("ice", i_ice_shard), "frost_nova": ("ice", i_frost_nova), "blizzard": ("ice", i_blizzard),
    "lightning_strike": ("storm", i_lightning_strike), "chain_lightning": ("storm", i_chain_lightning), "wind_step": ("storm", i_wind_step),
    "hurricane": ("storm", i_hurricane), "wind_blessing": ("storm", i_wind_blessing),
    "granite_shield": ("earth", i_granite_shield), "rock_shot": ("earth", i_rock_shot), "earth_spike": ("earth", i_earth_spike), "sandstorm": ("earth", i_sandstorm),
    "mana_save": ("cast", i_mana_save), "range": ("move", i_range), "move_speed": ("move", i_move),
}


# ---- 第三批（六種元素全開，2026-12-13） ----
def i_frost_glide(d):
    ln(d, [(8, 46), (40, 46), (56, 34)], 2.6)
    for x in (12, 22, 32):
        ln(d, [(x, 54), (x + 6, 50)], 1.6)
    star(d, (44, 18), 9, 4, 6, 2.0)


def i_ice_prison(d):
    poly(d, [(16, 56), (16, 18), (32, 8), (48, 18), (48, 56)], 2.4)
    for x in (24, 32, 40):
        ln(d, [(x, 16), (x, 56)], 1.6)
    ln(d, [(16, 36), (48, 36)], 1.6)


def i_frost_aura(d):
    circle(d, (32, 32), 24, 1.8)
    star(d, (32, 32), 12, 5, 6, 2.2)


def i_thunderstorm(d):
    arc(d, (24, 20), 10, 150, 360, 2.4); arc(d, (40, 18), 12, 180, 30, 2.4)
    ln(d, [(14, 26), (52, 26)], 2.2)
    for x in (20, 34, 46):
        ln(d, [(x, 30), (x - 4, 42), (x + 2, 42), (x - 3, 56)], 2.2)


def i_earth_charge(d):
    poly(d, [(14, 20), (38, 20), (50, 32), (38, 44), (14, 44)], 2.6)
    ln(d, [(4, 26), (10, 26)], 2.0); ln(d, [(2, 38), (10, 38)], 2.0)
    for x, y in ((52, 50), (58, 44), (46, 56)):
        circle(d, (x, y), 2.0, 1.6)


def i_earthquake(d):
    ln(d, [(4, 44), (60, 44)], 2.4)
    ln(d, [(32, 44), (28, 52), (34, 56), (30, 62)], 2.0)
    for r in (8, 14, 20):
        arc(d, (32, 44), r, 200, 340, 1.8)


def i_venom_bolt(d):
    drop(d, 38, 30, 12)
    ln(d, [(4, 40), (20, 36)], 2.0); ln(d, [(6, 50), (22, 44)], 2.0)


def i_toxic_cloud(d):
    arc(d, (22, 30), 12, 120, 300, 2.4); arc(d, (36, 24), 14, 180, 360, 2.4); arc(d, (46, 34), 10, 240, 90, 2.4)
    ln(d, [(14, 42), (54, 42)], 2.2)
    for x in (22, 34, 46):
        circle(d, (x, 52), 2.2, 1.6)


def i_corrosion(d):
    poly(d, [(12, 40), (52, 40), (46, 56), (18, 56)], 2.2)
    for x, y in ((24, 24), (36, 16), (44, 28)):
        drop(d, x, y, 5)


def i_plague(d):
    circle(d, (32, 32), 8, 2.2)
    for a in range(0, 360, 60):
        x = 32 + 20 * math.cos(math.radians(a)); y = 32 + 20 * math.sin(math.radians(a))
        circle(d, (x, y), 4, 1.8)
        ln(d, [(32 + 9 * math.cos(math.radians(a)), 32 + 9 * math.sin(math.radians(a))), (32 + 15 * math.cos(math.radians(a)), 32 + 15 * math.sin(math.radians(a)))], 1.4)


def i_venom_aura(d):
    circle(d, (32, 32), 24, 1.8)
    drop(d, 32, 34, 10)


def i_summon_imp(d):
    circle(d, (32, 34), 12, 2.4)
    poly(d, [(22, 26), (18, 10), (28, 22)], 2.0, close=False); poly(d, [(42, 26), (46, 10), (36, 22)], 2.0, close=False)
    flame(d, 32, 62, 12, 5)


def i_summon_wolf(d):
    poly(d, [(12, 50), (16, 22), (24, 32), (40, 32), (48, 22), (52, 50), (32, 58)], 2.4)
    circle(d, (25, 42), 2.0, 1.6); circle(d, (39, 42), 2.0, 1.6)


def i_summon_spider(d):
    circle(d, (32, 34), 9, 2.4)
    for s_ in (-1, 1):
        for k, a in enumerate((20, 0, -20, -40)):
            ln(d, [(32 + s_ * 8, 34 - k * 3 + 4), (32 + s_ * 20, 30 - a * 0.4), (32 + s_ * 26, 44 - k * 6)], 1.6)


def i_summon_stormbird(d):
    poly(d, [(8, 30), (32, 22), (56, 30), (40, 34), (32, 46), (24, 34)], 2.2)
    ln(d, [(30, 48), (26, 56), (32, 56), (28, 62)], 2.0)


def i_summon_golem(d):
    poly(d, [(18, 18), (46, 18), (50, 46), (14, 46)], 2.4)
    poly(d, [(24, 8), (40, 8), (40, 18), (24, 18)], 2.0)
    ln(d, [(20, 46), (20, 58)], 2.4); ln(d, [(44, 46), (44, 58)], 2.4)


def i_command(d):
    poly(d, [(10, 26), (28, 26), (48, 12), (48, 52), (28, 38), (10, 38)], 2.4)
    arc(d, (48, 32), 10, 300, 60, 1.8)


ICONS_NEW = {
    "frost_glide": ("ice", i_frost_glide), "ice_prison": ("ice", i_ice_prison), "frost_aura": ("ice", i_frost_aura),
    "thunderstorm": ("storm", i_thunderstorm), "earth_charge": ("earth", i_earth_charge), "earthquake": ("earth", i_earthquake),
    "venom_bolt": ("poison", i_venom_bolt), "toxic_cloud": ("poison", i_toxic_cloud), "corrosion": ("poison", i_corrosion),
    "plague": ("poison", i_plague), "venom_aura": ("poison", i_venom_aura),
    "summon_imp": ("summon", i_summon_imp), "summon_wolf": ("summon", i_summon_wolf), "summon_spider": ("summon", i_summon_spider),
    "summon_stormbird": ("summon", i_summon_stormbird), "summon_golem": ("summon", i_summon_golem), "command": ("summon", i_command),
}


def render(cat, fn):
    base, d = new()
    fn(d)
    mask = base.getchannel("A")
    col = COL[cat]
    # 底：暗色圓形徽章
    bg = Image.new("RGBA", (W, W), (0, 0, 0, 0))
    bd = ImageDraw.Draw(bg)
    bd.ellipse([pt(3, 3), pt(61, 61)], fill=(16, 10, 20, 215), outline=tuple(int(c * 0.55) for c in col) + (255,), width=int(1.6 * K))
    # 光暈
    glow = mask.filter(ImageFilter.GaussianBlur(3.2 * K))
    gl = Image.new("RGBA", (W, W), col + (0,))
    gl.putalpha(glow.point(lambda v: min(255, int(v * 1.1))))
    # 線條：中心偏白，外緣為屬性色
    core = mask.filter(ImageFilter.MinFilter(K + 1))
    line = Image.new("RGBA", (W, W), col + (0,))
    line.putalpha(mask)
    white = Image.new("RGBA", (W, W), (255, 245, 225, 0))
    white.putalpha(core)
    out = Image.alpha_composite(bg, gl)
    out = Image.alpha_composite(out, line)
    out = Image.alpha_composite(out, white)
    return out.resize((S, S), Image.LANCZOS)


def main():
    tex = os.path.join(OUT, "textures", "item")
    os.makedirs(ART, exist_ok=True)
    ICONS.update(ICONS_NEW)
    for id_, (cat, fn) in ICONS.items():
        override = os.path.join(ART, id_ + ".png")
        im = Image.open(override).convert("RGBA").resize((S * 2, S * 2), Image.LANCZOS) if os.path.exists(override) else render(cat, fn)
        name = "skill_" + id_
        im.save(os.path.join(tex, name + ".png"))
        with open(os.path.join(OUT, "models", "item", name + ".json"), "w", encoding="utf-8") as fh:
            json.dump({"parent": "minecraft:item/generated", "textures": {"layer0": "magicsurvival:item/" + name}}, fh, indent=1)
        with open(os.path.join(OUT, "items", name + ".json"), "w", encoding="utf-8") as fh:
            json.dump({"model": {"type": "minecraft:model", "model": "magicsurvival:item/" + name}}, fh, indent=1)
    print("icons:", len(ICONS))


if __name__ == "__main__":
    main()
