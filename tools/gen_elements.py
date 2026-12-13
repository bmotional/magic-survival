#!/usr/bin/env python3
"""冰、雷（風暴）、地、毒、召喚的技能實體特效貼圖（2026-12-13 技能手感改版，照火系樣品的做法）。

每個元素 el（ice / storm / earth / poison / summon）都有：
  fx_<el>_orb            投射物本體（面向鏡頭）
  fx_<el>_flash          命中閃光（面向鏡頭，只亮 2～3 tick）
  fx_<el>_ring{1,2,3}    地面衝擊波環（平放；外緣＝傷害範圍邊緣），1→3 越來越淡
  fx_<el>_mark{1,2,3}    地面痕跡（平放；大小＝傷害範圍）：冰霜、電灼、裂地、毒液、召喚陣
另外：
  fx_ice_spike、fx_earth_spike      冰刺、石刺（十字交叉兩片）
  fx_storm_twister、fx_earth_twister 龍捲風、沙塵旋風（十字交叉兩片，會動）
  fx_storm_bolt                      電弧（十字交叉兩片，會閃；連鎖閃電的光束）
  fx_ice_cloud、fx_storm_cloud       雪雲、雷雲（平放在空中）
  fx_wind_twister、fx_wind_ring{1,2,3} 颶風、風之步用的灰白風（12/13 使用者：原本雷色龍捲風刺眼、看不出是颶風）
                                     漏斗是四片 45° 交錯（看起來比較有體積），半透明灰白、橫向環帶往上捲

只是外觀；範圍、傷害都在程式裡。產生：python3 tools/gen_elements.py
"""
import numpy as np

from gen_fire import FADES, FULL, grid, model_cross, model_plane, noise, write_anim, write_model, write_png

PAL = {
    "ice": [(30, 70, 150), (100, 190, 245), (235, 250, 255)],
    "storm": [(70, 50, 150), (120, 170, 255), (245, 248, 255)],
    "earth": [(55, 38, 24), (160, 120, 72), (238, 214, 160)],
    "poison": [(46, 16, 42), (150, 52, 138), (238, 170, 226)],     # 梅紫（12/13 使用者：玩家的毒不跟首領搶綠色）
    "summon": [(70, 25, 110), (190, 95, 240), (252, 225, 255)],
}
WIND = [(95, 105, 120), (170, 180, 192), (226, 232, 238)]       # 只做 twister、ring


def ramp(el, t):
    """t：0 暗 → 1 亮，照元素的三色漸層。"""
    s = [np.array(c, np.float32) for c in (WIND if el == "wind" else PAL[el])]
    t = np.clip(t, 0, 1)[..., None]
    lo = s[0] + (s[1] - s[0]) * np.clip(t * 2, 0, 1)
    return lo + (s[2] - s[1]) * np.clip(t * 2 - 1, 0, 1)


# ---------------------------------------------------------------- 共用形狀

def orb(el, n=64):
    x, y = grid(n)
    r = np.sqrt(x ** 2 + y ** 2)
    th = np.arctan2(y, x)
    nz = noise(n, 3 + len(el), 4, 4)
    if el == "ice":                                    # 菱形冰晶
        d = np.abs(x) * 1.0 + np.abs(y) * 0.62
        a = np.clip((0.78 - d) / 0.08, 0, 1)
        facet = np.clip(0.5 + 0.5 * np.sign(x * y) * 0.4 + 0.3 * (1 - d), 0, 1)
        glow = np.clip((0.95 - r) / 0.4, 0, 1) * 0.35
        return ramp(el, np.clip(facet * a + 0.2, 0, 1)), np.clip(a * 0.95 + glow, 0, 1)
    if el == "earth":                                  # 不規則的岩塊
        edge = 0.7 + 0.18 * (noise(n, 17, 3, 4) - 0.5) + 0.06 * np.sin(th * 5)
        a = np.clip((edge - r) / 0.05, 0, 1)
        shade = 0.25 + 0.4 * nz - 0.25 * (x + y) * 0.5
        return ramp(el, np.clip(shade, 0, 1)), a
    edge = 0.62 + 0.2 * np.sin(th * 4 + nz * 4) * (nz - 0.3)
    a = np.clip((edge - r) / 0.28, 0, 1)
    core = np.clip((0.42 - r) / 0.3, 0, 1)
    if el == "storm":                                  # 帶電光球：加放射狀電紋
        arcs = np.clip(1 - np.abs(np.sin(th * 3 + nz * 10)) * 10, 0, 1) * np.clip(1 - r, 0, 1)
        a = np.clip(a + arcs * 0.8, 0, 1)
        core = np.clip(core + arcs * 0.5, 0, 1)
    t = np.clip(core * 1.1 + a * 0.45 + 0.15 * (nz - 0.5), 0, 1)
    return ramp(el, t), np.clip(a * 0.95 + core * 0.05, 0, 1)


def flash(el, n=64):
    x, y = grid(n)
    r = np.sqrt(x ** 2 + y ** 2)
    th = np.arctan2(y, x)
    k = 3 if el == "ice" else 4                       # 冰是六芒
    rays = np.clip(np.cos(th * k) ** 16 + np.cos(th * k + np.pi / (2 * k)) ** 24 * 0.6, 0, 1)
    glow = np.clip(1 - r, 0, 1) ** 2.2
    streak = np.clip(1 - r / 0.98, 0, 1) * rays
    a = np.clip(glow * 1.2 + streak * 0.8, 0, 1)
    return ramp(el, np.clip(0.55 + 0.6 * glow, 0, 1)), a


def ring(el, n=256):
    x, y = grid(n)
    r = np.sqrt(x ** 2 + y ** 2)
    th = np.arctan2(y, x)
    nz = noise(n, 41 + len(el), 4, 6)
    band = np.exp(-((r - 0.93) / 0.045) ** 2)
    inner = np.clip((r - 0.35) / 0.58, 0, 1) ** 2 * 0.45
    streaks = np.clip(np.cos(th * 18 + nz * 6) * 0.5 + 0.5, 0, 1) ** 3 * inner
    a = np.clip(band + inner * 0.55 + streaks * 0.35, 0, 1) * (r < 0.995)
    return ramp(el, np.clip(band * 0.8 + inner * 0.3 + 0.1 * (nz - 0.5), 0, 1)), a


def mark(el, n=256):
    """地面痕跡：邊緣大約在貼圖 86%，程式放大到剛好蓋滿範圍。"""
    x, y = grid(n)
    r = np.sqrt(x ** 2 + y ** 2)
    th = np.arctan2(y, x)
    nz = noise(n, 7 + len(el), 5, 4)
    fine = noise(n, 9 + len(el), 4, 16)
    edge = 0.86 + 0.08 * (noise(n, 13, 3, 6) - 0.5)
    body = np.clip((edge - r) / 0.2, 0, 1)
    if el == "ice":                                     # 冰霜：淡藍霜面＋放射冰紋
        frost = np.clip(1 - np.abs(np.sin(th * 9 + nz * 3)) * 6, 0, 1) * np.clip((0.9 - r) / 0.5, 0, 1)
        a = np.clip(body * (0.35 + 0.25 * fine) + frost * 0.5 * body, 0, 0.9)
        return ramp(el, np.clip(0.55 + 0.35 * fine + frost * 0.4, 0, 1)), a
    if el == "storm":                                   # 電灼：焦黑底＋藍白分岔電紋
        char = np.array([28, 26, 40], np.float32)[None, None, :] * (0.7 + 0.6 * fine[..., None])
        arc = np.clip(1 - np.abs(np.sin(th * 5 + nz * 12 + r * 6)) * 7, 0, 1) * np.clip((0.85 - r) / 0.6, 0, 1)
        a = np.clip(body * (0.5 + 0.3 * nz) + arc * 0.4, 0, 0.9)
        col = char * (1 - arc[..., None]) + ramp(el, 0.6 + 0.4 * arc) * arc[..., None]
        return col, a
    if el == "earth":                                   # 裂地：深色裂縫（不是整片塗滿）
        cr = np.clip(1 - np.abs(np.sin(th * 7 + nz * 9)) * 5, 0, 1)
        cr2 = np.clip(1 - np.abs(np.sin(r * 18 + nz * 6)) * 7, 0, 1) * 0.6
        lines = np.clip(cr + cr2, 0, 1) * body
        dust = body * (0.2 + 0.25 * nz)
        a = np.clip(lines * 0.85 + dust, 0, 0.9)
        col = ramp(el, np.clip(0.05 + 0.4 * (1 - lines) * nz, 0, 1))
        return col, a
    if el == "poison":                                  # 毒液：亮綠水窪＋氣泡
        bub = np.clip((fine - 0.8) / 0.1, 0, 1)
        a = np.clip(body * (0.45 + 0.35 * nz), 0, 0.85)
        return ramp(el, np.clip(0.3 + 0.4 * nz + bub * 0.5, 0, 1)), a
    # summon：召喚陣（同心圓＋星形＋符文點）
    c1 = np.exp(-((r - 0.84) / 0.02) ** 2) + np.exp(-((r - 0.70) / 0.015) ** 2)
    sides = 6
    ang = (th % (2 * np.pi / sides)) - np.pi / sides
    hexr = 0.70 * np.cos(np.pi / sides) / np.cos(ang)
    star = np.exp(-((r - hexr) / 0.015) ** 2)
    runes = np.clip((fine - 0.72) / 0.08, 0, 1) * ((r > 0.72) & (r < 0.82))
    inner = np.exp(-((r - 0.25) / 0.02) ** 2)
    lines = np.clip(c1 + star + runes + inner, 0, 1)
    glow = np.clip((0.86 - r) / 0.8, 0, 1) * 0.18
    return ramp(el, np.clip(0.5 + 0.5 * lines, 0, 1)), np.clip(lines * 0.95 + glow, 0, 1)


def spike(el, n=64):
    """直立的刺（十字交叉兩片用）：底寬頂尖。"""
    x, y = grid(n)
    up = (1 - y) / 2
    half = 0.85 * (1 - up) ** 0.9
    nz = noise(n, 33 + len(el), 4, 4)
    a = np.clip((half - np.abs(x)) / 0.06, 0, 1)
    if el == "ice":
        t = 0.45 + 0.4 * up + 0.25 * (x > 0) - 0.1 * nz
        return ramp(el, np.clip(t, 0, 1)), a * 0.92
    t = 0.12 + 0.35 * nz + 0.2 * (x < 0) + 0.15 * up
    return ramp(el, np.clip(t, 0, 1)), a


def twister_frames(el, n=64, frames=6):
    """旋風（十字交叉兩片用）：下窄上寬、斜向的風紋往上捲。"""
    out_c, out_a = [], []
    for f in range(frames):
        x, y = grid(n)
        up = (1 - y) / 2
        width = 0.25 + 0.7 * up ** 1.2
        m = np.clip((width - np.abs(x)) / 0.15, 0, 1)
        nz = noise(n, 70 + len(el) + f * 13, 4, 4)
        streak = np.clip(np.sin((x * 6 - up * 9) + f * 1.05 + nz * 3) * 0.5 + 0.5, 0, 1) ** 2
        a = np.clip(m * (0.25 + 0.6 * streak) * (0.7 + 0.3 * nz), 0, 0.85)
        out_c.append(ramp(el, np.clip(0.35 + 0.45 * streak + 0.1 * nz, 0, 1)))
        out_a.append(a)
    return np.concatenate(out_c, 0), np.concatenate(out_a, 0)


def bolt_frames(n=64, frames=4):
    """電弧（直向的鋸齒亮線，每格位置不同，閃爍）。"""
    out_c, out_a = [], []
    for f in range(frames):
        x, y = grid(n)
        rng = np.random.default_rng(200 + f)
        pts = np.cumsum(rng.normal(0, 0.12, 9))
        pts -= np.linspace(pts[0], pts[-1], 9)
        path = np.interp((y + 1) / 2 * 8, np.arange(9), pts * 0.6)
        d = np.abs(x - path)
        core = np.exp(-(d / 0.05) ** 2)
        glow = np.exp(-(d / 0.22) ** 2) * 0.55
        a = np.clip(core + glow, 0, 1)
        out_c.append(ramp("storm", np.clip(0.55 + 0.45 * core, 0, 1)))
        out_a.append(a)
    return np.concatenate(out_c, 0), np.concatenate(out_a, 0)


def cloud(el, n=128):
    x, y = grid(n)
    r = np.sqrt(x ** 2 + y ** 2)
    nz = noise(n, 90 + len(el), 5, 4)
    body = np.clip((0.88 - r + (nz - 0.5) * 0.35) / 0.2, 0, 1)
    if el == "ice":
        col = np.array([220, 232, 245], np.float32)[None, None, :] * (0.8 + 0.25 * nz[..., None])
        return col, np.clip(body * (0.45 + 0.4 * nz), 0, 0.85)
    col = np.array([58, 56, 78], np.float32)[None, None, :] * (0.7 + 0.5 * nz[..., None])
    return col, np.clip(body * (0.55 + 0.4 * nz), 0, 0.9)


def wind_twister_frames(n=64, frames=8):
    """颶風漏斗：下窄上寬，兩側比中間濃（像看穿一圈空氣），橫向弧形環帶一格一格往上捲，半透明灰白、不刺眼。"""
    out_c, out_a = [], []
    nz = noise(n, 311, 4, 4)
    for f in range(frames):
        x, y = grid(n)
        up = (1 - y) / 2
        width = 0.14 + 0.8 * up ** 1.5
        u = np.clip(x / width, -1, 1)
        limb = np.clip((1 - np.abs(x / width)) / 0.25, 0, 1)
        edge = 0.3 + 0.7 * u ** 2
        ph = up * 22 + np.arcsin(u) * 1.6 - f * 2 * np.pi / frames
        bands = (0.5 + 0.5 * np.sin(ph + nz * 2.5)) ** 3
        top = np.clip((1 - up) / 0.1, 0, 1)
        a = limb * top * (0.14 + 0.3 * edge + 0.4 * bands) * (0.75 + 0.35 * nz)
        light = np.array([214, 221, 229], np.float32)
        dark = np.array([128, 138, 152], np.float32)
        dust = np.array([140, 128, 110], np.float32)
        t = np.clip(0.35 + 0.65 * bands, 0, 1)[..., None]
        col = dark + (light - dark) * t
        dmix = np.clip((0.18 - up) / 0.18, 0, 1)[..., None] * 0.6
        col = col * (1 - dmix) + dust * dmix
        out_c.append(col)
        out_a.append(np.clip(a, 0, 0.7))
    return np.concatenate(out_c, 0), np.concatenate(out_a, 0)


def model_star(name):
    """四片直立面，每 45° 一片（比十字交叉更像有體積的漏斗）。"""
    def el(angle):
        e = {"from": [0, 0, 8], "to": [16, 16, 8], "faces": {"north": FULL, "south": FULL}}
        if angle:
            e["rotation"] = {"origin": [8, 8, 8], "axis": "y", "angle": angle}
        return e
    return {"textures": {"0": "magicsurvival:item/" + name, "particle": "magicsurvival:item/" + name},
            "elements": [el(0), el(45), el(-45),
                         {"from": [8, 0, 0], "to": [8, 16, 16], "faces": {"east": FULL, "west": FULL}}]}


# ---------------------------------------------------------------- 輸出

def plane(name, col, a):
    write_png(name, col, a)
    write_model(name, model_plane(name))


def cross(name, col, a, frametime=None):
    write_png(name, col, a)
    if frametime:
        write_anim(name, frametime)
    write_model(name, model_cross(name))


def main():
    for el in PAL:
        plane("fx_%s_orb" % el, *orb(el))
        plane("fx_%s_flash" % el, *flash(el))
        col, a = ring(el)
        for i, f in enumerate(FADES, 1):
            plane("fx_%s_ring%d" % (el, i), col, a * f)
        col, a = mark(el)
        for i, f in enumerate(FADES, 1):
            plane("fx_%s_mark%d" % (el, i), col, a * f)
    cross("fx_ice_spike", *spike("ice"))
    cross("fx_earth_spike", *spike("earth"))
    cross("fx_storm_twister", *twister_frames("storm"), frametime=2)
    cross("fx_earth_twister", *twister_frames("earth"), frametime=2)
    cross("fx_storm_bolt", *bolt_frames(), frametime=1)
    plane("fx_ice_cloud", *cloud("ice"))
    plane("fx_storm_cloud", *cloud("storm"))
    col, a = wind_twister_frames()
    write_png("fx_wind_twister", col, a)
    write_anim("fx_wind_twister", 2)
    write_model("fx_wind_twister", model_star("fx_wind_twister"))
    col, a = ring("wind")
    for i, f in enumerate(FADES, 1):
        plane("fx_wind_ring%d" % i, col, a * f * 0.8)
    print("element fx done")


if __name__ == "__main__":
    main()
