#!/usr/bin/env python3
"""把 AI 生成的物品圖示（art/items/*.jpg|png，洋紅 #FF00FF 背景）處理成材質包用的透明 PNG。

流程：洋紅去背 → 裁到物件範圍並留邊 → 補成正方形 → 縮成 128x128。
並為每個圖示產生物品外觀定義（assets/magicsurvival/items/<名稱>.json 與 models/item/<名稱>.json），
遊戲內用 meta.setItemModel("magicsurvival:<名稱>") 指定。
檔名 item_xxx 會對應到外觀名稱 xxx。
"""
import glob
import json
import os

import numpy as np
from PIL import Image

HERE = os.path.dirname(__file__)
SRC = os.path.join(HERE, "..", "art", "items")
OUT = os.path.join(HERE, "..", "resourcepack", "assets", "magicsurvival")
SIZE = 128
MARGIN = 0.06


def key_magenta(im):
    a = np.asarray(im.convert("RGB")).astype(np.float32)
    d = np.sqrt((a[..., 0] - 255) ** 2 + a[..., 1] ** 2 + (a[..., 2] - 255) ** 2)
    alpha = np.clip((d - 90) / 90.0, 0, 1)
    # 邊緣洋紅色偏：把紅藍超過綠的部分拉回
    spill = np.clip((np.minimum(a[..., 0], a[..., 2]) - a[..., 1]) / 255.0, 0, 1) * (1 - alpha)
    a[..., 0] -= spill * (a[..., 0] - a[..., 1])
    a[..., 2] -= spill * (a[..., 2] - a[..., 1])
    rgba = np.dstack([a, alpha * 255]).clip(0, 255).astype(np.uint8)
    return Image.fromarray(rgba, "RGBA")


# 發光線條圖（art/items/glow_*.jpg，純黑背景、白色線條）：亮度當透明度，再依元素上色。
# 目前只有火系；之後每個元素加一組 (暗, 中, 亮) 顏色，就會多輸出一張 <名稱>_<元素>.png。
ELEMENT_TINT = {
    "fire": ((110, 18, 0), (255, 110, 30), (255, 238, 200)),
}
# 手持類物品（魔法陣）：第一人稱永遠看不見；第三人稱平時看不見，「使用中」（按住右鍵）才顯示，
# 做成平面朝向前方的小圓盤。背包、地面、物品展示框維持原圖示。數字可再微調（scale 越小越小）。
HELD = {
    "magic_circle": {
        "thirdperson_righthand": {"rotation": [0, 90, 0], "translation": [0, 6, -3], "scale": [0.5, 0.5, 0.5]},
        "thirdperson_lefthand": {"rotation": [0, 90, 0], "translation": [0, 6, -3], "scale": [0.5, 0.5, 0.5]},
    },
}
GUI_H = 166          # 3 排箱子介面的高度（遊戲介面像素）


def tint_glow(path, tint):
    from PIL import ImageFilter
    lum = Image.open(path).convert("L")
    # 線條很細，縮小後會變暗：先加粗約 5 像素，再與原圖的光暈疊合
    thick = lum.filter(ImageFilter.MaxFilter(5)).filter(ImageFilter.GaussianBlur(1.5))
    t = np.clip(np.maximum(np.asarray(thick), np.asarray(lum)).astype(np.float32) / 255.0 * 1.15, 0, 1)
    lo, mid, hi = [np.array(c, np.float32) for c in tint]
    u = t[..., None]
    col = np.where(u < 0.55, lo + (mid - lo) * (u / 0.55), mid + (hi - mid) * ((u - 0.55) / 0.45))
    t = np.clip((t - 0.07) / 0.93, 0, 1)
    alpha = np.clip(t * 1.6, 0, 1) ** 0.7
    rgba = np.dstack([col, alpha * 255]).clip(0, 255).astype(np.uint8)
    return Image.fromarray(rgba, "RGBA")


def save_icon(im, name, tex, mod, itm, size=SIZE):
    box = im.getchannel("A").point(lambda v: 255 if v > 40 else 0).getbbox()
    if not box:
        print("跳過（整張被去背）：", name)
        return False
    im = im.crop(box)
    side = int(max(im.size) * (1 + 2 * MARGIN))
    sq = Image.new("RGBA", (side, side), (0, 0, 0, 0))
    sq.paste(im, ((side - im.width) // 2, (side - im.height) // 2))
    sq.resize((size, size), Image.LANCZOS).save(os.path.join(tex, name + ".png"))
    tex_ref = {"layer0": "magicsurvival:item/" + name}
    with open(os.path.join(mod, name + ".json"), "w", encoding="utf-8") as fh:
        json.dump({"parent": "minecraft:item/generated", "textures": tex_ref}, fh, indent=1)
    plain = {"type": "minecraft:model", "model": "magicsurvival:item/" + name}
    base = name.split("__")[0]
    if base in HELD:
        with open(os.path.join(mod, name + "_held.json"), "w", encoding="utf-8") as fh:
            json.dump({"parent": "minecraft:item/generated", "textures": tex_ref, "display": HELD[base]}, fh, indent=1)
        empty = {"type": "minecraft:empty"}
        held = {"type": "minecraft:model", "model": "magicsurvival:item/" + name + "_held"}
        definition = {"model": {
            "type": "minecraft:select", "property": "minecraft:display_context",
            "cases": [
                {"when": ["firstperson_righthand", "firstperson_lefthand"], "model": empty},
                {"when": ["thirdperson_righthand", "thirdperson_lefthand"],
                 "model": {"type": "minecraft:condition", "property": "minecraft:using_item",
                           "on_true": held, "on_false": empty}},
            ],
            "fallback": plain}}
    else:
        definition = {"model": plain}
    with open(os.path.join(itm, name + ".json"), "w", encoding="utf-8") as fh:
        json.dump(definition, fh, indent=1)
    return True


COLS, ROWS = 4, 2     # 原版字型單張圖不能超過 256 像素，所以把大背景切成 4x2 小塊
TEXEL = 3             # 每個遊戲像素用 3 個圖片像素


def make_gui():
    """元素選擇介面背景：art/element_menu_bg.png → 裁到外框、去背、切成 4x2 塊字元（U+E510 起）。
    背景畫成 GUI_H 高、置中於 176 寬的箱子介面；程式用負空白字元把標題起點退到背景左緣。"""
    src = os.path.join(HERE, "..", "art", "element_menu_bg.png")
    if not os.path.exists(src):
        return
    im = key_magenta(Image.open(src))
    box = im.getchannel("A").point(lambda v: 255 if v > 40 else 0).getbbox()
    im = im.crop(box)
    tile_w = round(GUI_H * im.width / im.height) // COLS      # 每塊在遊戲裡的寬（像素）
    tile_h = GUI_H // ROWS
    w_gui, h_gui = tile_w * COLS, tile_h * ROWS
    im = im.resize((w_gui * TEXEL, h_gui * TEXEL), Image.LANCZOS)
    tex = os.path.join(OUT, "textures", "gui")
    os.makedirs(tex, exist_ok=True)
    font = os.path.join(OUT, "font")
    os.makedirs(font, exist_ok=True)
    prov = []
    for r in range(ROWS):
        for c in range(COLS):
            t = im.crop((c * tile_w * TEXEL, r * tile_h * TEXEL, (c + 1) * tile_w * TEXEL, (r + 1) * tile_h * TEXEL))
            t.save(os.path.join(tex, "menu_%d_%d.png" % (r, c)))
            prov.append({"type": "bitmap", "file": "magicsurvival:gui/menu_%d_%d.png" % (r, c),
                         "ascent": 13 - r * tile_h, "height": tile_h, "chars": [chr(0xE510 + r * COLS + c)]})
    adv = {}
    for k in range(10):
        adv[chr(0xE400 + k)] = -(2 ** k)      # 負空白：往左 1、2、4…512 像素
    prov.append({"type": "space", "advances": adv})
    # 對話框用的大圖示（U+E600 起）。單張不能超過 256 像素。
    big = os.path.join(HERE, "..", "art", "items", "item_element_fire.png")
    if os.path.exists(big):
        ico = key_magenta(Image.open(big))
        bb = ico.getchannel("A").point(lambda v: 255 if v > 40 else 0).getbbox()
        ico = ico.crop(bb)
        side = max(ico.size)
        sq = Image.new("RGBA", (side, side), (0, 0, 0, 0))
        sq.paste(ico, ((side - ico.width) // 2, (side - ico.height) // 2))
        sq.resize((256, 256), Image.LANCZOS).save(os.path.join(tex, "element_fire_big.png"))
        prov.append({"type": "bitmap", "file": "magicsurvival:gui/element_fire_big.png",
                     "ascent": 8, "height": 72, "chars": [chr(0xE600)]})
    with open(os.path.join(font, "gui.json"), "w", encoding="utf-8") as fh:
        json.dump({"providers": prov}, fh, ensure_ascii=False, indent=1)
    for old in ("element_menu.png",):
        f = os.path.join(tex, old)
        if os.path.exists(f):
            os.remove(f)
    print("gui: 寬 %d 高 %d，每塊 %dx%d（遊戲像素），圖片 %dx%d" % (w_gui, h_gui, tile_w, tile_h, tile_w * TEXEL, tile_h * TEXEL))


def main():
    tex = os.path.join(OUT, "textures", "item")
    mod = os.path.join(OUT, "models", "item")
    itm = os.path.join(OUT, "items")
    for d in (tex, mod, itm):
        os.makedirs(d, exist_ok=True)
    n = 0
    for path in sorted(glob.glob(os.path.join(SRC, "item_*.*"))):
        name = os.path.splitext(os.path.basename(path))[0][len("item_"):]
        n += save_icon(key_magenta(Image.open(path)), name, tex, mod, itm)
    for path in sorted(glob.glob(os.path.join(SRC, "glow_*.*"))):
        base = os.path.splitext(os.path.basename(path))[0][len("glow_"):]
        for element, tint in ELEMENT_TINT.items():
            im = tint_glow(path, tint)
            # 預設外觀（沒指定元素）用火系；各元素版本命名為 <名稱>__<元素>
            if element == "fire":
                n += save_icon(im, base, tex, mod, itm, 256)
            n += save_icon(im, base + "__" + element, tex, mod, itm, 256)
    make_gui()
    print("done: %d icons" % n)


if __name__ == "__main__":
    main()
