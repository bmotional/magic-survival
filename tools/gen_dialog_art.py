#!/usr/bin/env python3
"""對話框用的字型圖示與橫幅：font magicsurvival:icons。
圖示 U+E900+序號（順序必須和 GameMenus.ICON_IDS 一致）直接引用 item/skill_<id>.png；
橫幅 U+E9F0 由 art/ui/button_normal.jpg 縮成 256 像素寬。
"""
import json, os, sys
from PIL import Image

HERE = os.path.dirname(__file__)
sys.path.insert(0, HERE)
from gen_ui import load_lum, colorize  # noqa: E402

OUT = os.path.join(HERE, "..", "resourcepack", "assets", "magicsurvival")
ICON_IDS = ["ember_pillar", "blast", "meteor", "meteor_shower", "fire_dash", "detonate",
            "spell_mastery", "element_boost", "crit_rate", "crit_damage", "vitality", "guard",
            "cooldown", "mana_cap", "mana_regen", "mana_save", "range", "move_speed"]


def main():
    providers = []
    for i, name in enumerate(ICON_IDS):
        providers.append({"type": "bitmap", "file": "magicsurvival:item/skill_%s.png" % name,
                          "ascent": 11, "height": 14, "chars": [chr(0xE900 + i)]})
    banner = colorize(load_lum("button_normal.jpg"), 1.2)
    w = 256
    banner = banner.resize((w, max(8, round(banner.height * w / banner.width))), Image.LANCZOS).convert("RGBA")
    a = banner.load()
    for y in range(banner.height):              # 左右邊各放一個幾乎透明的點，避免遊戲裁掉空白邊
        for x in (0, banner.width - 1):
            r, g, b, _ = a[x, y]
            a[x, y] = (r, g, b, 255)
    os.makedirs(os.path.join(OUT, "textures", "font"), exist_ok=True)
    banner.save(os.path.join(OUT, "textures", "font", "banner.png"))
    providers.append({"type": "bitmap", "file": "magicsurvival:font/banner.png",
                      "ascent": 9, "height": 14, "chars": [chr(0xE9F0)]})
    with open(os.path.join(OUT, "font", "icons.json"), "w", encoding="utf-8") as fh:
        json.dump({"providers": providers}, fh, ensure_ascii=False, indent=1)
    print("dialog art done", banner.size)


if __name__ == "__main__":
    main()
