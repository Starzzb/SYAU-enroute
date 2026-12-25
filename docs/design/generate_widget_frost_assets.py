#!/usr/bin/env python3
"""生成「霜青」桌面课表小组件的原生背景素材。

Android 桌面小组件的 RemoteViews 不能像网页一样对任意壁纸实时做遮罩模糊。
这里把半透明玻璃、柔和色晕、磨砂细粒、亮边和投影烘焙进位图：
真实桌面仍会从半透明处透出来，但不会产生实时 backdrop blur。

用法（仓库根目录）:
    python docs/design/generate_widget_frost_assets.py

输出：app/src/main/res/drawable-nodpi/widget_frost_*.webp（有损透明 WebP，降低 APK 体积）
固定随机种子，重复运行得到相同像素。
"""

from __future__ import annotations

import math
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter


ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "app" / "src" / "main" / "res" / "drawable-nodpi"
OUT.mkdir(parents=True, exist_ok=True)


def _canvas(w: int, h: int) -> np.ndarray:
    return np.zeros((h, w, 3), dtype=np.float32)


def _alpha(w: int, h: int) -> np.ndarray:
    return np.zeros((h, w), dtype=np.float32)


def over(rgb: np.ndarray, alpha: np.ndarray, src_rgb, src_alpha: np.ndarray) -> None:
    """直通 alpha 的 source-over（原地更新 rgb / alpha，取值 0..255 / 0..1）。"""
    sa = np.clip(src_alpha, 0.0, 1.0).astype(np.float32)
    out_a = sa + alpha * (1.0 - sa)
    safe = np.maximum(out_a, 1e-6)
    src = np.asarray(src_rgb, dtype=np.float32)
    if src.ndim == 1:
        src = src[None, None, :]
    rgb[:] = (src * sa[..., None] + rgb * (alpha * (1.0 - sa))[..., None]) / safe[..., None]
    alpha[:] = out_a


def round_mask(w: int, h: int, box: tuple[float, float, float, float], radius: float, ss: int = 4) -> np.ndarray:
    im = Image.new("L", (w * ss, h * ss), 0)
    ImageDraw.Draw(im).rounded_rectangle(
        tuple(int(round(v * ss)) for v in box), radius=int(round(radius * ss)), fill=255
    )
    return np.asarray(im.resize((w, h), Image.Resampling.LANCZOS), dtype=np.float32) / 255.0


def ellipse_mask(w: int, h: int, box: tuple[float, float, float, float], ss: int = 4) -> np.ndarray:
    im = Image.new("L", (w * ss, h * ss), 0)
    ImageDraw.Draw(im).ellipse(tuple(int(round(v * ss)) for v in box), fill=255)
    return np.asarray(im.resize((w, h), Image.Resampling.LANCZOS), dtype=np.float32) / 255.0


def blur(mask: np.ndarray, radius: float) -> np.ndarray:
    im = Image.fromarray(np.uint8(np.clip(mask, 0.0, 1.0) * 255.0))
    return np.asarray(im.filter(ImageFilter.GaussianBlur(radius)), dtype=np.float32) / 255.0


def shifted(mask: np.ndarray, dx: int, dy: int) -> np.ndarray:
    h, w = mask.shape
    im = Image.fromarray(np.uint8(np.clip(mask, 0.0, 1.0) * 255.0))
    out = Image.new("L", (w, h), 0)
    out.paste(im, (dx, dy))
    return np.asarray(out, dtype=np.float32) / 255.0


def linear_t(w: int, h: int, box: tuple[float, float, float, float], angle_deg: float) -> np.ndarray:
    """CSS linear-gradient(angle) 的投影参数，返回 0..1。"""
    y, x = np.mgrid[0:h, 0:w].astype(np.float32)
    x0, y0, x1, y1 = box
    u = (x - x0) / max(x1 - x0, 1.0)
    v = (y - y0) / max(y1 - y0, 1.0)
    dx = math.sin(math.radians(angle_deg))
    dy = -math.cos(math.radians(angle_deg))
    proj = u * dx + v * dy
    lo = min(0.0, dx) + min(0.0, dy)
    hi = max(0.0, dx) + max(0.0, dy)
    return np.clip((proj - lo) / (hi - lo), 0.0, 1.0)


def gradient(
    w: int,
    h: int,
    box: tuple[float, float, float, float],
    angle_deg: float,
    stops: list[tuple[float, tuple[float, float, float, float]]],
) -> tuple[np.ndarray, np.ndarray]:
    t = linear_t(w, h, box, angle_deg)
    pos = [s[0] for s in stops]
    rgb = np.empty((h, w, 3), dtype=np.float32)
    for c in range(3):
        rgb[..., c] = np.interp(t, pos, [s[1][c] for s in stops])
    alpha = np.interp(t, pos, [s[1][3] for s in stops]).astype(np.float32)
    return rgb, alpha


def add_orb(
    rgb: np.ndarray,
    alpha: np.ndarray,
    mask: np.ndarray,
    cx: float,
    cy: float,
    radius: float,
    color: tuple[int, int, int],
    peak: float,
    power: float = 2.15,
) -> None:
    h, w = alpha.shape
    y, x = np.mgrid[0:h, 0:w].astype(np.float32)
    d = np.sqrt((x - cx) ** 2 + (y - cy) ** 2) / radius
    a = np.clip(1.0 - d, 0.0, 1.0) ** power * peak
    over(rgb, alpha, color, a * mask)


def add_top_highlight(
    rgb: np.ndarray,
    alpha: np.ndarray,
    mask: np.ndarray,
    y0: float,
    thickness: float,
    color: tuple[int, int, int],
    strength: float,
) -> None:
    h, w = alpha.shape
    y = np.arange(h, dtype=np.float32)[:, None]
    fade = np.clip(1.0 - (y - y0) / max(thickness, 1.0), 0.0, 1.0)
    over(rgb, alpha, color, mask * fade * strength)


def add_noise(rgb: np.ndarray, mask: np.ndarray, seed: int, sigma: float) -> None:
    rng = np.random.default_rng(seed)
    h, w = mask.shape
    # 细颗粒：亮度噪声；在深色玻璃上略明显，像磨砂而非电视雪花。
    n = rng.normal(0.0, sigma, (h, w)).astype(np.float32)
    rgb += (n * mask)[..., None]


def border(
    rgb: np.ndarray,
    alpha: np.ndarray,
    w: int,
    h: int,
    box: tuple[float, float, float, float],
    radius: float,
    width: float,
    color: tuple[int, int, int],
    a: float,
) -> None:
    x0, y0, x1, y1 = box
    outer = round_mask(w, h, box, radius)
    inner = round_mask(w, h, (x0 + width, y0 + width, x1 - width, y1 - width), max(radius - width, 0.0))
    over(rgb, alpha, color, np.clip(outer - inner, 0.0, 1.0) * a)


def save(rgb: np.ndarray, alpha: np.ndarray, name: str) -> None:
    rgba = np.dstack([np.clip(rgb, 0.0, 255.0), np.clip(alpha, 0.0, 1.0) * 255.0])
    out = Image.fromarray(np.uint8(np.round(rgba)))
    path = OUT / name
    out.save(path, format="WEBP", quality=88, method=6)
    print(f"{name:40s} {out.width}x{out.height}  {path.stat().st_size / 1024:.1f} KiB")


# ───────────────────────────── 根背景：整块玻璃 + 投影 ─────────────────────────────


def make_root(theme: str) -> None:
    w, h = 1080, 500
    box = (17.0, 13.0, 1063.0, 467.0)
    radius = 48.0
    rgb = _canvas(w, h)
    alpha = _alpha(w, h)
    mask = round_mask(w, h, box, radius)

    if theme == "light":
        # 比网页原型略提高不透明度：原生组件常被放在任意深色壁纸上，浅色玻璃也必须保住深色文字的对比度。
        stops = [
            (0.0, (255.0, 255.0, 255.0, 0.82)),
            (0.48, (243.0, 253.0, 251.0, 0.74)),
            (1.0, (226.0, 247.0, 244.0, 0.64)),
        ]
        shadow_rgb, shadow_a = (3, 28, 39), 0.22
        orbs = [
            (0.07, 1.03, 0.45, (34, 190, 181), 0.22),
            (0.91, -0.02, 0.36, (109, 143, 196), 0.17),
            (0.64, 1.06, 0.25, (70, 190, 207), 0.10),
        ]
        sheen = [(0.0, 0.30), (0.30, 0.0), (0.72, 0.0), (1.0, 0.09)]
        grain = 3.0
        edge = (255, 255, 255, 0.84)
    else:
        stops = [
            (0.0, (36.0, 68.0, 79.0, 0.91)),
            (0.48, (17.0, 42.0, 55.0, 0.86)),
            (1.0, (8.0, 25.0, 39.0, 0.81)),
        ]
        shadow_rgb, shadow_a = (0, 10, 20), 0.36
        orbs = [
            (0.07, 1.05, 0.52, (19, 168, 164), 0.34),
            (0.94, -0.03, 0.44, (83, 107, 204), 0.35),
            (0.64, 1.07, 0.33, (39, 143, 177), 0.19),
        ]
        sheen = [(0.0, 0.14), (0.32, 0.0), (0.74, 0.0), (1.0, 0.05)]
        grain = 3.1
        edge = (197, 243, 238, 0.32)

    # 柔和投影落在透明画布的边缘；桌面壁纸会从这些 alpha 区域透出。
    shadow = blur(shifted(mask, 0, 11), 15.0) * shadow_a
    over(rgb, alpha, shadow_rgb, shadow)

    glass_rgb, glass_a = gradient(w, h, box, 136.0, stops)
    over(rgb, alpha, glass_rgb, glass_a * mask)
    gw = box[2] - box[0]
    gh = box[3] - box[1]
    gx0, gy0 = box[0], box[1]
    for cu, cv, rr, color, peak in orbs:
        # 烘进玻璃的柔和色晕，裁到圆角矩形内部；不是对真实壁纸的模糊。
        add_orb(rgb, alpha, mask, gx0 + cu * gw, gy0 + cv * gh, rr * gw, color, peak)

    tt = linear_t(w, h, box, 112.0)
    sheen_a = np.interp(tt, [p for p, _ in sheen], [a for _, a in sheen])
    over(rgb, alpha, (255, 255, 255), sheen_a * mask)

    add_noise(rgb, mask, seed=4101 if theme == "light" else 4102, sigma=grain)
    border(rgb, alpha, w, h, box, radius, 2.2, edge[:3], edge[3])
    save(rgb, alpha, f"widget_frost_bg_{theme}.webp")


# ───────────────────────────── 课格 / 面板 / 药丸 ─────────────────────────────


def make_well(theme: str) -> None:
    w, h, radius = 360, 340, 42.0
    box = (0.0, 0.0, float(w), float(h))
    rgb = _canvas(w, h)
    alpha = _alpha(w, h)
    mask = round_mask(w, h, box, radius)
    if theme == "light":
        stops = [
            (0.0, (255.0, 255.0, 255.0, 0.41)),
            (1.0, (242.0, 252.0, 250.0, 0.25)),
        ]
        border_color, border_a = (255, 255, 255), 0.64
        hl, hl_a = (255, 255, 255), 0.46
        noise = 1.2
    else:
        stops = [
            (0.0, (226.0, 250.0, 246.0, 0.115)),
            (1.0, (203.0, 240.0, 238.0, 0.052)),
        ]
        border_color, border_a = (207, 245, 240), 0.205
        hl, hl_a = (230, 252, 249), 0.14
        noise = 1.35
    fill_rgb, fill_a = gradient(w, h, box, 145.0, stops)
    over(rgb, alpha, fill_rgb, fill_a * mask)
    add_noise(rgb, mask, seed=5101 if theme == "light" else 5102, sigma=noise)
    add_top_highlight(rgb, alpha, mask, 0.0, 3.4, hl, hl_a)
    border(rgb, alpha, w, h, box, radius, 2.0, border_color, border_a)
    save(rgb, alpha, f"widget_frost_well_{theme}.webp")


def make_now(theme: str) -> None:
    w, h, radius = 360, 340, 42.0
    box = (0.0, 0.0, float(w), float(h))
    rgb = _canvas(w, h)
    alpha = _alpha(w, h)
    mask = round_mask(w, h, box, radius)
    if theme == "light":
        stops = [
            (0.0, (14.0, 140.0, 147.0, 1.0)),
            (0.48, (8.0, 118.0, 129.0, 1.0)),
            (1.0, (7.0, 95.0, 107.0, 1.0)),
        ]
        edge = ((194, 250, 244), 0.64)
        sheen = (255, 255, 255, 0.20)
        noise = 2.2
    else:
        stops = [
            (0.0, (187.0, 244.0, 236.0, 0.975)),
            (0.55, (128.0, 222.0, 216.0, 0.955)),
            (1.0, (83.0, 182.0, 187.0, 0.945)),
        ]
        edge = ((238, 255, 252), 0.68)
        sheen = (255, 255, 255, 0.24)
        noise = 1.9
    fill_rgb, fill_a = gradient(w, h, box, 145.0, stops)
    over(rgb, alpha, fill_rgb, fill_a * mask)
    # 左上柔光：像磨砂玻璃边缘接到光，不给整块加塑料高光。
    tt = linear_t(w, h, box, 132.0)
    glow = np.clip(1.0 - tt / 0.56, 0.0, 1.0) ** 2.4 * sheen[3]
    over(rgb, alpha, sheen[:3], glow * mask)
    add_noise(rgb, mask, seed=5201 if theme == "light" else 5202, sigma=noise)
    add_top_highlight(rgb, alpha, mask, 0.0, 4.0, (255, 255, 255), 0.24 if theme == "light" else 0.30)
    border(rgb, alpha, w, h, box, radius, 2.2, edge[0], edge[1])
    save(rgb, alpha, f"widget_frost_now_{theme}.webp")


def make_panel(theme: str) -> None:
    w, h, radius = 960, 300, 46.0
    box = (0.0, 0.0, float(w), float(h))
    rgb = _canvas(w, h)
    alpha = _alpha(w, h)
    mask = round_mask(w, h, box, radius)
    if theme == "light":
        stops = [(0.0, (255.0, 255.0, 255.0, 0.38)), (1.0, (242.0, 252.0, 250.0, 0.22))]
        edge, hl, noise = ((255, 255, 255), 0.62), ((255, 255, 255), 0.38), 1.1
    else:
        stops = [(0.0, (224.0, 249.0, 245.0, 0.09)), (1.0, (203.0, 240.0, 238.0, 0.045))]
        edge, hl, noise = ((207, 245, 240), 0.20), ((230, 252, 249), 0.12), 1.35
    fill_rgb, fill_a = gradient(w, h, box, 145.0, stops)
    over(rgb, alpha, fill_rgb, fill_a * mask)
    add_noise(rgb, mask, seed=6101 if theme == "light" else 6102, sigma=noise)
    add_top_highlight(rgb, alpha, mask, 0.0, 3.2, hl[0], hl[1])
    border(rgb, alpha, w, h, box, radius, 2.0, edge[0], edge[1])
    save(rgb, alpha, f"widget_frost_panel_{theme}.webp")


def make_pill(theme: str) -> None:
    w, h, radius = 360, 96, 48.0
    box = (0.0, 0.0, float(w), float(h))
    rgb = _canvas(w, h)
    alpha = _alpha(w, h)
    mask = round_mask(w, h, box, radius)
    if theme == "light":
        stops = [(0.0, (255.0, 255.0, 255.0, 0.52)), (1.0, (243.0, 253.0, 251.0, 0.34))]
        edge, hl, noise = ((255, 255, 255), 0.68), ((255, 255, 255), 0.62), 0.9
    else:
        stops = [(0.0, (196.0, 241.0, 237.0, 0.125)), (1.0, (196.0, 241.0, 237.0, 0.075))]
        edge, hl, noise = ((201, 244, 239), 0.23), ((227, 253, 250), 0.17), 1.1
    fill_rgb, fill_a = gradient(w, h, box, 140.0, stops)
    over(rgb, alpha, fill_rgb, fill_a * mask)
    add_noise(rgb, mask, seed=6201 if theme == "light" else 6202, sigma=noise)
    add_top_highlight(rgb, alpha, mask, 0.0, 5.0, hl[0], hl[1])
    border(rgb, alpha, w, h, box, radius, 2.0, edge[0], edge[1])
    save(rgb, alpha, f"widget_frost_pill_{theme}.webp")


def make_tag(theme: str) -> None:
    w, h, radius = 112, 52, 26.0
    box = (0.0, 0.0, float(w), float(h))
    rgb = _canvas(w, h)
    alpha = _alpha(w, h)
    mask = round_mask(w, h, box, radius)
    if theme == "light":
        # light 主题的「此刻」格是深青底，标签用亮色半透明。
        stops = [(0.0, (255.0, 255.0, 255.0, 0.20)), (1.0, (255.0, 255.0, 255.0, 0.11))]
        edge = ((255, 255, 255), 0.30)
    else:
        # dark 主题的「此刻」格是浅青底，标签改用深墨半透明。
        stops = [(0.0, (5.0, 48.0, 53.0, 0.145)), (1.0, (5.0, 48.0, 53.0, 0.085))]
        edge = ((5, 48, 53), 0.17)
    fill_rgb, fill_a = gradient(w, h, box, 145.0, stops)
    over(rgb, alpha, fill_rgb, fill_a * mask)
    add_top_highlight(rgb, alpha, mask, 0.0, 3.0, (255, 255, 255), 0.16 if theme == "light" else 0.09)
    border(rgb, alpha, w, h, box, radius, 1.8, edge[0], edge[1])
    save(rgb, alpha, f"widget_frost_tag_{theme}.webp")


# ───────────────────────────── 小图标 ─────────────────────────────


def make_dots(theme: str) -> None:
    size = 64
    if theme == "light":
        accent = (10, 119, 128)
        halo_a, solid_a = 0.14, 1.0
        hollow = (85, 114, 120)
    else:
        accent = (121, 226, 215)
        halo_a, solid_a = 0.18, 1.0
        hollow = (154, 187, 189)

    # 实心 + 光环
    rgb, alpha = _canvas(size, size), _alpha(size, size)
    halo = ellipse_mask(size, size, (3, 3, 61, 61))
    solid = ellipse_mask(size, size, (19, 19, 45, 45))
    over(rgb, alpha, accent, halo * halo_a)
    over(rgb, alpha, accent, solid * solid_a)
    save(rgb, alpha, f"widget_frost_dot_active_{theme}.webp")

    # 空心环（零节数）
    rgb, alpha = _canvas(size, size), _alpha(size, size)
    outer = ellipse_mask(size, size, (17, 17, 47, 47))
    inner = ellipse_mask(size, size, (21, 21, 43, 43))
    over(rgb, alpha, hollow, np.clip(outer - inner, 0.0, 1.0) * 0.92)
    save(rgb, alpha, f"widget_frost_dot_hollow_{theme}.webp")


def make_mark(theme: str) -> None:
    size, ss = 200, 4
    if theme == "light":
        base = (255, 255, 255)
        base_a, edge_a, dash_a = 0.26, 0.62, 0.60
        accent = (10, 119, 128)
    else:
        base = (224, 249, 245)
        base_a, edge_a, dash_a = 0.09, 0.24, 0.27
        accent = (121, 226, 215)

    rgb, alpha = _canvas(size, size), _alpha(size, size)
    disk = ellipse_mask(size, size, (14, 14, 186, 186), ss)
    over(rgb, alpha, base, disk * base_a)

    # 外圈细亮边
    edge_im = Image.new("RGBA", (size * ss, size * ss), (0, 0, 0, 0))
    d = ImageDraw.Draw(edge_im)
    d.ellipse((14 * ss, 14 * ss, 186 * ss, 186 * ss), outline=(*base, int(edge_a * 255)), width=int(1.6 * ss))
    # 内圈虚线：原型里是 inset 7px 的 dashed ring，这里做 26 段短弧。
    inset = 44
    cx = cy = 100
    r = 56
    for i in range(26):
        start = i * (360.0 / 26.0) + 2.0
        end = start + (360.0 / 26.0) * 0.52
        d.arc(
            ((cx - r) * ss, (cy - r) * ss, (cx + r) * ss, (cy + r) * ss),
            start=start,
            end=end,
            fill=(*base, int(dash_a * 255)),
            width=int(2.0 * ss),
        )
    small = np.asarray(edge_im.resize((size, size), Image.Resampling.LANCZOS), dtype=np.float32) / 255.0
    over(rgb, alpha, small[..., :3] * 255.0, small[..., 3])

    # 中间一道青瓷短横。使用圆角矩形，不依赖系统字体里是否有「—」。
    dash_box = (72.0, 96.5, 128.0, 103.5)
    dash_mask = round_mask(size, size, dash_box, 3.5)
    over(rgb, alpha, accent, dash_mask)
    save(rgb, alpha, f"widget_frost_mark_{theme}.webp")


def make_pin(name: str, color: tuple[int, int, int], a: float) -> None:
    size, ss = 72, 4
    big = size * ss
    outer = Image.new("L", (big, big), 0)
    inner = Image.new("L", (big, big), 0)
    dot = Image.new("L", (big, big), 0)
    d1, d2, d3 = ImageDraw.Draw(outer), ImageDraw.Draw(inner), ImageDraw.Draw(dot)
    # 水滴外形：圆头 + 尖尾；内部挖空后形成线稿地图钉。
    d1.ellipse((17 * ss, 8 * ss, 55 * ss, 46 * ss), fill=255)
    d1.polygon([(20 * ss, 38 * ss), (52 * ss, 38 * ss), (36 * ss, 66 * ss)], fill=255)
    d2.ellipse((22 * ss, 13 * ss, 50 * ss, 41 * ss), fill=255)
    d2.polygon([(26 * ss, 38 * ss), (46 * ss, 38 * ss), (36 * ss, 58 * ss)], fill=255)
    d3.ellipse((31 * ss, 22 * ss, 41 * ss, 32 * ss), fill=255)
    o = np.asarray(outer.resize((size, size), Image.Resampling.LANCZOS), dtype=np.float32) / 255.0
    i = np.asarray(inner.resize((size, size), Image.Resampling.LANCZOS), dtype=np.float32) / 255.0
    c = np.asarray(dot.resize((size, size), Image.Resampling.LANCZOS), dtype=np.float32) / 255.0
    mask = np.clip(np.clip(o - i, 0.0, 1.0) + c, 0.0, 1.0)
    rgb, alpha = _canvas(size, size), _alpha(size, size)
    over(rgb, alpha, color, mask * a)
    save(rgb, alpha, name)


def main() -> None:
    for theme in ("light", "dark"):
        make_root(theme)
        make_well(theme)
        make_now(theme)
        make_panel(theme)
        make_pill(theme)
        make_tag(theme)
        make_dots(theme)
        make_mark(theme)
    make_pin("widget_frost_pin_normal_light.webp", (54, 89, 96), 0.82)
    make_pin("widget_frost_pin_normal_dark.webp", (201, 226, 224), 0.86)
    make_pin("widget_frost_pin_now_light.webp", (234, 255, 252), 0.82)
    make_pin("widget_frost_pin_now_dark.webp", (6, 43, 48), 0.74)


if __name__ == "__main__":
    main()
