#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""叶饰 → 「左上飞行的鸟」微调：形状基本不动，只加眼睛 + 整体朝左上倾一点。

依据用户反馈：四片叶可读成一只向上飞行的小鸟；叶片与位置都对，只需微调，
并「在左边第一个叶子点个眼睛」把这一层有意为之。

用法：python docs/design/icon-v2/bird_variant.py
输出：docs/design/icon-v2/G-yeShi/bird/ 下的候选对比板，供挑选倾角与眼位。
"""
from __future__ import annotations

import math
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from build_icons import (  # noqa: E402
    build_g, circle, hole_ok, max_radius, parse, subpath_points, to_d,
)

OUT = HERE / "G-yeShi" / "bird"
INKSCAPE = Path(r"D:\scoop\apps\inkscape\current\bin\inkscape.exe")
CX = CY = 256.0


def rotate(subs, deg, cx=CX, cy=CY):
    """绕 (cx,cy) 旋转 deg 度（正 = 屏幕上逆时针，即 y 轴向下的坐标系里取负角）。"""
    a = math.radians(-deg)
    ca, sa = math.cos(a), math.sin(a)

    def f(p):
        x, y = p[0] - cx, p[1] - cy
        return (cx + x * ca - y * sa, cy + x * sa + y * ca)

    out = []
    for sp in subs:
        nsp = []
        for it in sp:
            if it[0] == "Z":
                nsp.append(it)
            elif it[0] in ("M", "L"):
                nsp.append((it[0], f(it[1])))
            else:
                nsp.append(("C", f(it[1]), f(it[2]), f(it[3])))
        out.append(nsp)
    return out


def affine_all(shapes, deg=0.0, sx=1.0, tx=0.0, ty=0.0):
    out = []
    for s in shapes:
        subs = [rotate([sp], deg)[0] for sp in s["subs"]]
        holes = [rotate([h], deg)[0] for h in s["holes"]]
        out.append({**s, "subs": subs, "holes": holes})
    if sx != 1.0 or tx or ty:
        for s in out:
            s["subs"] = [_scale(sp, sx, tx, ty) for sp in s["subs"]]
            s["holes"] = [_scale(h, sx, tx, ty) for h in s["holes"]]
    return out


def _scale(sp, sx, tx, ty):
    def f(p):
        return ((p[0] - CX) * sx + CX + tx, (p[1] - CY) * sx + CY + ty)
    nsp = []
    for it in sp:
        if it[0] == "Z":
            nsp.append(it)
        elif it[0] in ("M", "L"):
            nsp.append((it[0], f(it[1])))
        else:
            nsp.append(("C", f(it[1]), f(it[2]), f(it[3])))
    return nsp


def with_eye(shapes, eye_xy, eye_r):
    """在最左那片叶（root，shapes[3]）上打一个真镂空的圆眼。"""
    out = [dict(s) for s in shapes]
    head = out[3]
    eye = circle(eye_xy[0], eye_xy[1], eye_r)
    head["holes"] = list(head["holes"]) + eye
    return out


def svg(paths, bg, viewbox="0 0 512 512", rounded=True):
    p = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{viewbox}">']
    if bg:
        if viewbox.startswith("0 0"):
            p.append(f'<rect x="0" y="0" width="512" height="512" rx="{112 if rounded else 0}" fill="{bg}"/>')
        else:
            p.append('<rect x="85.333" y="85.333" width="341.333" height="341.333" '
                     f'fill="{bg}"/>')
    for d, fill, rule in paths:
        p.append(f'<path d="{d}" fill="{fill}"' + (f' fill-rule="{rule}"' if rule else "") + "/>")
    p.append("</svg>")
    return "\n".join(p) + "\n"


def paths_of(shapes, fg, root_fg=None):
    out = []
    for i, s in enumerate(shapes):
        fill = fg if (root_fg is None or i != 3) else root_fg
        subs = list(s["subs"]) + list(s["holes"])
        out.append((to_d(subs), fill, s["rule"]))
    return out


def render(svg_path, out, size):
    r = subprocess.run([str(INKSCAPE), str(svg_path), "--export-type=png",
                        f"--export-filename={out}", f"--export-width={size}",
                        f"--export-height={size}"], capture_output=True, text=True, timeout=180)
    if r.returncode != 0 or not out.exists():
        raise SystemExit(f"Inkscape 失败\n{r.stdout}\n{r.stderr}")


# 候选：倾角 × 眼位 × 眼径
CANDIDATES = [
    # (标签, 倾角, 眼心, 眼半径, 整体缩放)
    ("B0 原形无眼", 0.0, None, 0.0, 1.0),
    ("B1 +眼", 0.0, (131, 247), 10.0, 1.0),
    ("B2 +眼 倾4°", 4.0, (131, 247), 10.0, 1.0),
    ("B3 +眼 倾8°", 8.0, (131, 247), 10.0, 1.0),
    ("B4 +眼 倾12°", 12.0, (131, 247), 10.0, 1.0),
    ("B5 +眼 倾8° 眼径13", 8.0, (130, 248), 13.0, 1.0),
    ("B6 +眼 倾8° 眼上移", 8.0, (133, 236), 11.0, 1.0),
]


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    g = build_g()
    base = g["shapes"]
    tmp = Path(tempfile.mkdtemp(prefix="bird_"))
    tiles = []
    try:
        for label, deg, eye, er, sc in CANDIDATES:
            shapes = affine_all(base, deg=deg, sx=sc)
            if eye:
                shapes = with_eye(shapes, eye, er)
            ok = all(hole_ok(s["subs"], [h]) for s in shapes for h in s["holes"])
            r = max(max_radius(s["subs"]) for s in shapes)
            ps = paths_of(shapes, "#F5F2EB")
            f = OUT / f"{label.split()[0]}.svg"
            f.write_text(svg(ps, "#1D1830"), encoding="utf-8")
            render(f, tmp / f"{label.split()[0]}.png", 512)
            im = Image.open(tmp / f"{label.split()[0]}.png").convert("RGBA")
            tiles.append((label, im, ok, r))
            print(f"[{label}] 孔合法={ok} 最大半径={r:.1f}")

        COLS = 4
        CW, CH = 480, 400
        rows = (len(tiles) + COLS - 1) // COLS
        sheet = Image.new("RGBA", (COLS * CW + 40, rows * CH + 80), (231, 226, 214, 255))
        dr = ImageDraw.Draw(sheet)
        dr.text((24, 20), "叶饰 → 鸟 · 倾角与眼位候选（墨紫底，仅看形状）", fill=(29, 24, 48, 255))
        for i, (label, im, ok, r) in enumerate(tiles):
            ox = 20 + (i % COLS) * CW
            oy = 60 + (i // COLS) * CH
            sheet.alpha_composite(im.resize((300, 300), Image.LANCZOS), (ox, oy))
            for k, sz in enumerate((96, 48, 24)):
                sheet.alpha_composite(im.resize((sz, sz), Image.LANCZOS),
                                      (ox + 312, oy + 300 - sz - k * 0))
                break
            sheet.alpha_composite(im.resize((48, 48), Image.LANCZOS), (ox + 312, oy + 40))
            sheet.alpha_composite(im.resize((24, 24), Image.LANCZOS), (ox + 372, oy + 64))
            dr.text((ox, oy + 310), f"{label}  半径 {r:.1f}  孔合法 {ok}",
                    fill=(92, 95, 92, 255))
        sheet.convert("RGB").save(OUT / "candidates.png", "PNG")
        print(f"[OK] {OUT / 'candidates.png'}")
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


if __name__ == "__main__":
    main()
