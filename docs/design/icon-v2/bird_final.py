#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""叶饰·鸟形终稿：倾 6°、眼心 (131,247)、眼径 10，输出四套配色的终稿 SVG。

用法：python docs/design/icon-v2/bird_final.py
输出：docs/design/icon-v2/G-yeShi/bird/final/  （每套 <名>.svg / -mono.svg / -adaptive-circle.svg）
之后由 tools/release/render_svg_icons.py --bird 渲染进 app/src/main/res/drawable-nodpi/。
"""
from __future__ import annotations

import json
import math
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from build_icons import build_g, circle, inside, subpath_points, to_d  # noqa: E402
from bird_variant import rotate, svg, CX, CY  # noqa: E402

OUT = HERE / "G-yeShi" / "bird" / "final"

TILT = 6.0
EYE = (131.0, 247.0)
EYE_R = 10.0

# 四套最终配色（来自 color_study.py 的 C04 / C05 / C08 / C09）
SCHEMES = [
    {"id": "C04", "code": "V14", "name": "苍绿月白",
     "bg": "#223E36", "leaf": "#D6ECF0", "root": "#D6ECF0"},
    {"id": "C05", "code": "V15", "name": "暖纸竹青",
     "bg": "#F5F2EB", "leaf": "#789262", "root": "#789262"},
    {"id": "C08", "code": "V16", "name": "暖纸墨紫·陶土红首",
     "bg": "#F5F2EB", "leaf": "#1D1830", "root": "#B4553C"},
    {"id": "C09", "code": "V17", "name": "松针暖纸·陶土红首",
     "bg": "#1F4A3D", "leaf": "#F5F2EB", "root": "#E0937A"},
]


def final_shapes():
    base = build_g()["shapes"]
    shapes = [{**s, "subs": [rotate([sp], TILT)[0] for sp in s["subs"]],
               "holes": [rotate([h], TILT)[0] for h in s["holes"]]} for s in base]
    shapes[3]["holes"] = list(shapes[3]["holes"]) + circle(EYE[0], EYE[1], EYE_R)
    return shapes


def eye_margin(shapes):
    poly = subpath_points(shapes[3]["subs"][0], 90)
    m = 1e9
    for k in range(72):
        a = 2 * math.pi * k / 72
        p = (EYE[0] + EYE_R * math.cos(a), EYE[1] + EYE_R * math.sin(a))
        if not inside(p, poly):
            return -1.0
        m = min(m, min(math.hypot(p[0] - q[0], p[1] - q[1]) for q in poly))
    return m


def max_r(shapes):
    return max(math.hypot(p[0] - CX, p[1] - CY)
               for s in shapes for p in subpath_points(s["subs"][0], 60))


def paths_of(shapes, leaf, root):
    out = []
    for i, s in enumerate(shapes):
        subs = list(s["subs"]) + list(s["holes"])
        out.append((to_d(subs), root if i == 3 else leaf, s["rule"]))
    return out


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    shapes = final_shapes()
    mg = eye_margin(shapes)
    r = max_r(shapes)
    print(f"倾角 {TILT}°  眼心 {EYE}  眼径 {EYE_R}  眼余量 {mg:.1f}px  最大半径 {r:.1f}px")
    if mg <= 0:
        raise SystemExit("眼睛越出头条轮廓，终止")
    if r > 168:
        raise SystemExit(f"超出安全半径 168：{r:.1f}")

    manifest = {"tilt": TILT, "eye": EYE, "eye_r": EYE_R,
                "eye_margin": round(mg, 2), "max_radius": round(r, 2),
                "schemes": []}
    for sc in SCHEMES:
        ps = paths_of(shapes, sc["leaf"], sc["root"])
        mono = [(d, sc["leaf"], rule) for d, _f, rule in ps]
        name = sc["code"]
        (OUT / f"{name}.svg").write_text(svg(ps, sc["bg"]), encoding="utf-8")
        (OUT / f"{name}-fg.svg").write_text(svg(ps, None), encoding="utf-8")
        (OUT / f"{name}-mono.svg").write_text(svg(mono, None), encoding="utf-8")
        (OUT / f"{name}-adaptive-circle.svg").write_text(
            svg(ps, sc["bg"], viewbox="85.333 85.333 341.333 341.333", rounded=False),
            encoding="utf-8")
        manifest["schemes"].append({**sc, "files": [
            f"{name}.svg", f"{name}-fg.svg", f"{name}-mono.svg",
            f"{name}-adaptive-circle.svg"]})
        print(f"[{sc['code']}] {sc['name']}  底 {sc['bg']} 叶 {sc['leaf']} 首 {sc['root']}")

    (OUT / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2),
                                       encoding="utf-8")
    print(f"[OK] {OUT}")


if __name__ == "__main__":
    main()
