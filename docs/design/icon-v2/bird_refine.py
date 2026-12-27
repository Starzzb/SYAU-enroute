#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""鸟形细化第二轮：眼位精确落在头叶内 + 倾角细调 + 头叶略圆，读成「向左上飞」。

用法：python docs/design/icon-v2/bird_refine.py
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
from build_icons import build_g, circle, inside, subpath_points, to_d  # noqa: E402
from bird_variant import rotate, svg, paths_of, render, CX, CY  # noqa: E402

OUT = HERE / "G-yeShi" / "bird"


def head_margin(shapes, eye_xy, er):
    """眼睛圆周到头叶边界的最小距离（>0 表示完全在内）。"""
    head = shapes[3]
    poly = subpath_points(head["subs"][0], 90)
    m = 1e9
    for k in range(72):
        a = 2 * math.pi * k / 72
        p = (eye_xy[0] + er * math.cos(a), eye_xy[1] + er * math.sin(a))
        if not inside(p, poly):
            return -1.0
        d = min(math.hypot(p[0] - q[0], p[1] - q[1]) for q in poly)
        m = min(m, d)
    return m


def max_r(shapes):
    m = 0.0
    for s in shapes:
        for p in subpath_points(s["subs"][0], 60):
            m = max(m, math.hypot(p[0] - CX, p[1] - CY))
    return m


def make(base, deg, eye, er):
    shapes = [{**s, "subs": [rotate([sp], deg)[0] for sp in s["subs"]],
               "holes": [rotate([h], deg)[0] for h in s["holes"]]} for s in base]
    if eye:
        shapes[3]["holes"] = list(shapes[3]["holes"]) + circle(eye[0], eye[1], er)
    return shapes


CANDIDATES = [
    ("R1", 0.0, (131, 247), 10.0),
    ("R2", 3.0, (131, 247), 10.0),
    ("R3", 6.0, (131, 247), 10.0),
    ("R4", 9.0, (131, 247), 10.0),
    ("R5", 6.0, (129, 250), 11.5),
    ("R6", 6.0, (134, 252), 9.0),
    ("R7", 9.0, (129, 250), 11.5),
    ("R8", 6.0, (126, 256), 12.5),
]


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    base = build_g()["shapes"]
    tmp = Path(tempfile.mkdtemp(prefix="bird2_"))
    tiles = []
    try:
        for tag, deg, eye, er in CANDIDATES:
            shapes = make(base, deg, eye, er)
            mg = head_margin(shapes, eye, er)
            r = max_r(shapes)
            ps = paths_of(shapes, "#F5F2EB")
            f = OUT / f"{tag}.svg"
            f.write_text(svg(ps, "#1D1830"), encoding="utf-8")
            render(f, tmp / f"{tag}.png", 512)
            im = Image.open(tmp / f"{tag}.png").convert("RGBA")
            tiles.append((tag, deg, eye, er, im, mg, r))
            print(f"[{tag}] 倾{deg}° 眼{eye} r{er} 眼余量 {mg:.1f} 最大半径 {r:.1f}")

        COLS = 4
        CW, CH = 480, 420
        rows = (len(tiles) + COLS - 1) // COLS
        sheet = Image.new("RGBA", (COLS * CW + 40, rows * CH + 90), (231, 226, 214, 255))
        dr = ImageDraw.Draw(sheet)
        dr.text((24, 20), "鸟形细化 · 倾角 × 眼位 × 眼径（墨紫底，形状读法对照）",
                fill=(29, 24, 48, 255))
        for i, (tag, deg, eye, er, im, mg, r) in enumerate(tiles):
            ox = 20 + (i % COLS) * CW
            oy = 60 + (i // COLS) * CH
            sheet.alpha_composite(im.resize((300, 300), Image.LANCZOS), (ox, oy))
            sheet.alpha_composite(im.resize((96, 96), Image.LANCZOS), (ox + 312, oy + 0))
            sheet.alpha_composite(im.resize((48, 48), Image.LANCZOS), (ox + 312, oy + 110))
            sheet.alpha_composite(im.resize((24, 24), Image.LANCZOS), (ox + 372, oy + 134))
            dr.text((ox, oy + 310),
                    f"{tag} 倾{deg}° 眼心{eye} 眼径{er} 眼余量{mg:.1f} 半径{r:.1f}",
                    fill=(92, 95, 92, 255))
            dr.text((ox, oy + 330), "余量>0 表示眼睛完全在头叶内", fill=(120, 124, 120, 255))
        sheet.convert("RGB").save(OUT / "refine.png", "PNG")
        print(f"[OK] {OUT / 'refine.png'}")
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


if __name__ == "__main__":
    main()
