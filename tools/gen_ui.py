"""由 art/ui 的 Gemini 圖產生：箱子介面底圖（generic_54）與按鈕三態（nine-slice）。"""
import json, os
import numpy as np
from PIL import Image, ImageDraw

ROOT = os.path.join(os.path.dirname(__file__), "..")
ART = os.path.join(ROOT, "art", "ui")
OUT = os.path.join(ROOT, "resourcepack", "assets", "minecraft", "textures", "gui")

BG = np.array([14, 12, 20], float)
LINE = np.array([236, 214, 178], float)     # 微暖的銀白


def load_lum(name, thr=14):
    im = Image.open(os.path.join(ART, name)).convert("L")
    a = np.asarray(im, float)
    ys, xs = np.where(a > thr * 2.2)
    box = (xs.min(), ys.min(), xs.max() + 1, ys.max() + 1)
    pad = 6
    box = (max(0, box[0] - pad), max(0, box[1] - pad), min(im.width, box[2] + pad), min(im.height, box[3] + pad))
    return im.crop(box)


def colorize(lum_img, gain=1.15):
    a = np.asarray(lum_img, float) / 255.0
    a = np.clip(a * gain, 0, 1) ** 0.9
    rgb = BG[None, None, :] * (1 - a[..., None]) + LINE[None, None, :] * a[..., None]
    return Image.fromarray(rgb.astype(np.uint8), "RGB")


def make_container():
    S = 4                                   # 貼圖 1024，GUI 座標仍是 256 格
    W, H = 176 * S, 222 * S
    frame = colorize(load_lum("frame.jpg")).resize((W, H), Image.LANCZOS)
    canvas = Image.new("RGBA", (1024, 1024), (0, 0, 0, 0))
    canvas.paste(frame.convert("RGBA"), (0, 0))
    d = ImageDraw.Draw(canvas)

    def cell(x, y):
        d.rectangle([x * S, y * S, (x + 18) * S - 1, (y + 18) * S - 1], fill=(9, 8, 13, 255),
                    outline=(64, 58, 70, 255), width=2)
        d.line([x * S + 3, y * S + 3, (x + 18) * S - 4, y * S + 3], fill=(90, 82, 96, 255), width=1)

    for r in range(6):
        for c in range(9):
            cell(7 + c * 18, 17 + r * 18)
    for r in range(3):
        for c in range(9):
            cell(7 + c * 18, 139 + r * 18)
    for c in range(9):
        cell(7 + c * 18, 197)
    os.makedirs(os.path.join(OUT, "container"), exist_ok=True)
    canvas.save(os.path.join(OUT, "container", "generic_54.png"))
    canvas.crop((0, 0, W, H)).save(os.path.join(ROOT, "art", "ui", "_preview_container.png"))


def make_button(name, out, gain=1.15, dim=1.0):
    lum = load_lum(name)
    H = 80
    sc = H / lum.height
    img = lum.resize((max(1, round(lum.width * sc)), H), Image.LANCZOS)
    col = colorize(img, gain)
    if dim != 1.0:
        a = np.asarray(col, float)
        a = BG + (a - BG) * dim
        col = Image.fromarray(a.astype(np.uint8), "RGB")
    side = 130
    TW = 800
    mid_w = TW - 2 * side
    left = col.crop((0, 0, side, H))
    right = col.crop((col.width - side, 0, col.width, H))
    mid = col.crop((side, 0, col.width - side, H)).resize((mid_w, H), Image.LANCZOS)
    o = Image.new("RGB", (TW, H))
    o.paste(left, (0, 0)); o.paste(mid, (side, 0)); o.paste(right, (TW - side, 0))
    os.makedirs(os.path.join(OUT, "sprites", "widget"), exist_ok=True)
    p = os.path.join(OUT, "sprites", "widget", out + ".png")
    o.save(p)
    meta = {"gui": {"scaling": {"type": "nine_slice", "width": 200, "height": 20,
                                "border": {"left": 20, "right": 20, "top": 3, "bottom": 3}}}}
    json.dump(meta, open(p + ".mcmeta", "w"), indent=1)
    return o


if __name__ == "__main__":
    # make_container()  # 已停用：使用者不要沿用箱子畫面
    a = make_button("button_normal.jpg", "button")
    b = make_button("button_hover.jpg", "button_highlighted", gain=1.3)
    c = make_button("button_disabled.jpg", "button_disabled", gain=1.6, dim=0.55)
    sheet = Image.new("RGB", (800, 270), (40, 40, 48))
    for i, im in enumerate((a, b, c)):
        sheet.paste(im, (0, i * 90))
    sheet.save(os.path.join(ART, "_preview_buttons.png"))
# 注意：格子高亮圓光（container/slot_highlight_back|front.png）是一次性用腳本產生的，換風格時請在此補上產生程式。
