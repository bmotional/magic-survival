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


def main():
    tex = os.path.join(OUT, "textures", "item")
    mod = os.path.join(OUT, "models", "item")
    itm = os.path.join(OUT, "items")
    for d in (tex, mod, itm):
        os.makedirs(d, exist_ok=True)
    n = 0
    for path in sorted(glob.glob(os.path.join(SRC, "item_*.*"))):
        name = os.path.splitext(os.path.basename(path))[0][len("item_"):]
        im = key_magenta(Image.open(path))
        box = im.getchannel("A").point(lambda v: 255 if v > 40 else 0).getbbox()
        if not box:
            print("跳過（整張被去背）：", path)
            continue
        im = im.crop(box)
        side = int(max(im.size) * (1 + 2 * MARGIN))
        sq = Image.new("RGBA", (side, side), (0, 0, 0, 0))
        sq.paste(im, ((side - im.width) // 2, (side - im.height) // 2))
        sq.resize((SIZE, SIZE), Image.LANCZOS).save(os.path.join(tex, name + ".png"))
        with open(os.path.join(mod, name + ".json"), "w", encoding="utf-8") as fh:
            json.dump({"parent": "minecraft:item/generated",
                       "textures": {"layer0": "magicsurvival:item/" + name}}, fh, indent=1)
        with open(os.path.join(itm, name + ".json"), "w", encoding="utf-8") as fh:
            json.dump({"model": {"type": "minecraft:model", "model": "magicsurvival:item/" + name}}, fh, indent=1)
        n += 1
    print("done: %d icons" % n)


if __name__ == "__main__":
    main()
