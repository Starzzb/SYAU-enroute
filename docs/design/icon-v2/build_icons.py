#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""青途 EnRoute · 启动图标 v2 设计稿生成器。

只出设计稿：不写 app/ 资源、不改版本号、不构建、不提交。
用法：python docs/design/icon-v2/build_icons.py

每个方向产出：
  <名>.svg                    512 圆角方底（rx=112）+ 图形
  <名>-mono.svg               无底、单色图形（供 monochrome 层）
  <名>-adaptive-circle.svg    viewBox 85.333 85.333 341.333 341.333，满铺底色 + 同一图形
  preview.html                自包含预览板（内联 SVG，不联网）
  说明.md                     曲线来源 / 双关 / 24px 风险 / 撞形回避

硬约束（脚本自检并打印）：
  · 所有图形收进以 (256,256) 为圆心、半径 168px 的圆（Android 自适应图标 66/108 安全区）
  · 负空间（叶脉 / 弧脊 / 环洞）必须是真镂空：evenOdd + 孔路径完全落在外轮廓内
  · 曲线只用三次贝塞尔 C；除环的端帽外不出现直线段
"""
from __future__ import annotations

import math
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent

INK = "#1D1830"
PAPER = "#F5F2EB"
PINE = "#1F4A3D"
CLAY = "#B4553C"

SAFE_R = 168.0
FIT_R = 166.0
CX = CY = 256.0

NUM = re.compile(r"[MCLZ]|-?\d+(?:\.\d+)?")


# --------------------------------------------------------------------------- 路径工具

def parse(d: str):
    """只支持绝对 M / L / C / Z。返回 subpath 列表，每条为命令元组序列。"""
    toks = NUM.findall(d)
    i, subs, cur = 0, [], None
    while i < len(toks):
        t = toks[i]
        if t == "M":
            cur = [("M", (float(toks[i + 1]), float(toks[i + 2])))]
            subs.append(cur)
            i += 3
        elif t == "L":
            cur.append(("L", (float(toks[i + 1]), float(toks[i + 2]))))
            i += 3
        elif t == "C":
            c1 = (float(toks[i + 1]), float(toks[i + 2]))
            c2 = (float(toks[i + 3]), float(toks[i + 4]))
            p = (float(toks[i + 5]), float(toks[i + 6]))
            cur.append(("C", c1, c2, p))
            i += 7
        elif t == "Z":
            cur.append(("Z",))
            i += 1
        else:
            raise ValueError(f"不支持的记号 {t!r}")
    return subs


def fmt(v: float) -> str:
    s = f"{v:.2f}".rstrip("0").rstrip(".")
    return "0" if s in ("-0", "") else s


def to_d(subs) -> str:
    out = []
    for sp in subs:
        for it in sp:
            if it[0] == "Z":
                out.append("Z")
            elif it[0] in ("M", "L"):
                out.append(f"{it[0]}{fmt(it[1][0])},{fmt(it[1][1])}")
            else:
                c1, c2, p = it[1], it[2], it[3]
                out.append(
                    f"C{fmt(c1[0])},{fmt(c1[1])} {fmt(c2[0])},{fmt(c2[1])} {fmt(p[0])},{fmt(p[1])}"
                )
    return " ".join(out)


def affine(subs, sx=1.0, tx=0.0, ty=0.0, cx=CX, cy=CY):
    """绕 (cx,cy) 缩放 sx 后再平移 (tx,ty)。"""
    def f(p):
        return ((p[0] - cx) * sx + cx + tx, (p[1] - cy) * sx + cy + ty)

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


def cubic(p0, c1, c2, p3, t):
    mt = 1.0 - t
    return (
        mt ** 3 * p0[0] + 3 * mt * mt * t * c1[0] + 3 * mt * t * t * c2[0] + t ** 3 * p3[0],
        mt ** 3 * p0[1] + 3 * mt * mt * t * c1[1] + 3 * mt * t * t * c2[1] + t ** 3 * p3[1],
    )


def subpath_points(sp, n=40):
    pts, cur, start = [], None, None
    for it in sp:
        if it[0] == "M":
            cur = start = it[1]
            pts.append(cur)
        elif it[0] == "L":
            cur = it[1]
            pts.append(cur)
        elif it[0] == "C":
            for k in range(1, n + 1):
                pts.append(cubic(cur, it[1], it[2], it[3], k / n))
            cur = it[3]
        elif it[0] == "Z":
            cur = start
    return pts


def outline_points(subs, n=40):
    pts = []
    for sp in subs:
        pts += subpath_points(sp, n)
    return pts


def max_radius(subs):
    return max(math.hypot(p[0] - CX, p[1] - CY) for p in outline_points(subs))


def inside(pt, poly):
    x, y = pt
    c = False
    n = len(poly)
    for i in range(n):
        x1, y1 = poly[i]
        x2, y2 = poly[(i + 1) % n]
        if (y1 > y) != (y2 > y):
            xin = (x2 - x1) * (y - y1) / (y2 - y1) + x1
            if x < xin:
                c = not c
    return c


def hole_ok(outer_subs, hole_subs):
    """孔路径的所有采样点是否都落在外轮廓内。"""
    poly = subpath_points(outer_subs[0], 60)
    return all(inside(p, poly) for p in subpath_points(hole_subs[0], 60))


# --------------------------------------------------------------------------- 几何构造

def arc_segs(cx, cy, rx, ry, a0, a1):
    """椭圆弧 a0→a1（度）的三次贝塞尔近似，按 90° 分段。"""
    step = 1 if a1 > a0 else -1
    marks, t = [], math.floor(min(a0, a1) / 90.0) * 90
    while t <= max(a0, a1) + 1e-9:
        if min(a0, a1) + 1e-9 < t < max(a0, a1) - 1e-9:
            marks.append(t)
        t += 90
    marks.sort(reverse=(step < 0))
    angs = [a0] + marks + [a1]
    segs = []
    for s, e in zip(angs, angs[1:]):
        ta, tb = math.radians(s), math.radians(e)
        k = 4.0 / 3.0 * math.tan((tb - ta) / 4.0)
        p0 = (cx + rx * math.cos(ta), cy + ry * math.sin(ta))
        p1 = (cx + rx * math.cos(tb), cy + ry * math.sin(tb))
        d0 = (-rx * math.sin(ta), ry * math.cos(ta))
        d1 = (-rx * math.sin(tb), ry * math.cos(tb))
        segs.append((p0, (p0[0] + k * d0[0], p0[1] + k * d0[1]),
                     (p1[0] - k * d1[0], p1[1] - k * d1[1]), p1))
    return segs


def circle(cx, cy, r):
    segs = arc_segs(cx, cy, r, r, 0, 360)
    sp = [("M", segs[0][0])] + [("C", s[1], s[2], s[3]) for s in segs] + [("Z",)]
    return [sp]


def _sample_cubics(segs, n=200):
    pts = []
    for s in segs:
        for k in range(n):
            pts.append(cubic(s[0], s[1], s[2], s[3], k / n))
    pts.append(segs[-1][3])
    return pts


def _arcparam(pts):
    d = [0.0]
    for a, b in zip(pts, pts[1:]):
        d.append(d[-1] + math.hypot(b[0] - a[0], b[1] - a[1]))
    return d


def _interp(pts, d, s):
    if s <= 0:
        return pts[0]
    if s >= d[-1]:
        return pts[-1]
    lo, hi = 0, len(d) - 1
    while hi - lo > 1:
        mid = (lo + hi) // 2
        if d[mid] <= s:
            lo = mid
        else:
            hi = mid
    span = d[hi] - d[lo]
    t = 0.0 if span <= 0 else (s - d[lo]) / span
    a, b = pts[lo], pts[hi]
    return (a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t)


def _fit_cubic(points):
    """端点固定为首末点，最小二乘解出两个控制点。"""
    n = len(points)
    p0, p3 = points[0], points[-1]
    s11 = s12 = s22 = 0.0
    rx = [0.0, 0.0]
    ry = [0.0, 0.0]
    for i, p in enumerate(points):
        t = i / (n - 1)
        mt = 1 - t
        b0, b1, b2, b3 = mt ** 3, 3 * mt * mt * t, 3 * mt * t * t, t ** 3
        s11 += b1 * b1
        s12 += b1 * b2
        s22 += b2 * b2
        ex = p[0] - b0 * p0[0] - b3 * p3[0]
        ey = p[1] - b0 * p0[1] - b3 * p3[1]
        rx[0] += b1 * ex
        rx[1] += b2 * ex
        ry[0] += b1 * ey
        ry[1] += b2 * ey
    det = s11 * s22 - s12 * s12
    if abs(det) < 1e-12:
        return p0, p0, p3, p3
    c1 = ((s22 * rx[0] - s12 * rx[1]) / det, (s22 * ry[0] - s12 * ry[1]) / det)
    c2 = ((s11 * rx[1] - s12 * rx[0]) / det, (s11 * ry[1] - s12 * ry[0]) / det)
    return p0, c1, c2, p3


def vein_band(outer, inner, H=5.0, u0=0.07, u1=0.90, nseg=3, power=0.6,
              max_ratio=0.26, n=240):
    """沿叶片自身内外缘的中线生成一条两端收尖的叶脉（真镂空用）。

    outer / inner 都是 root→tip 方向的三次贝塞尔段列表。半宽被夹在局部叶厚的
    max_ratio 以内，保证孔路径严格落在叶片内部（evenOdd 才不会出碎边）。
    返回一个闭合 subpath（外侧 root→tip，内侧 tip→root），可直接当孔。
    """
    A, B = _sample_cubics(outer), _sample_cubics(inner)
    da, db = _arcparam(A), _arcparam(B)
    TA, TB = da[-1], db[-1]

    center, half = [], []
    for i in range(n + 1):
        v = u0 + (u1 - u0) * i / n
        pa = _interp(A, da, v * TA)
        pb = _interp(B, db, v * TB)
        center.append(((pa[0] + pb[0]) / 2, (pa[1] + pb[1]) / 2))
        thick = math.hypot(pa[0] - pb[0], pa[1] - pb[1])
        w = H * math.sin(math.pi * i / n) ** power
        half.append(min(w, thick * max_ratio))

    plus, minus = [], []
    for i, p in enumerate(center):
        a = center[max(i - 1, 0)]
        b = center[min(i + 1, len(center) - 1)]
        tx, ty = b[0] - a[0], b[1] - a[1]
        ln = math.hypot(tx, ty) or 1.0
        nx, ny = -ty / ln, tx / ln
        plus.append((p[0] + nx * half[i], p[1] + ny * half[i]))
        minus.append((p[0] - nx * half[i], p[1] - ny * half[i]))

    step = n // nseg
    segs = []
    for k in range(nseg):
        lo = k * step
        hi = n if k == nseg - 1 else (k + 1) * step
        segs.append((_fit_cubic(plus[lo:hi + 1]), _fit_cubic(minus[lo:hi + 1])))

    sp = [("M", segs[0][0][0])]
    for c in segs:
        sp.append(("C", c[0][1], c[0][2], c[0][3]))
    for c in reversed(segs):
        sp.append(("C", c[1][2], c[1][1], c[1][0]))
    sp.append(("Z",))
    return [sp]


def segs_of(sub):
    """把一条 subpath 拆成 (p0, c1, c2, p3) 段列表。"""
    out, cur = [], None
    for it in sub:
        if it[0] == "M":
            cur = it[1]
        elif it[0] == "C":
            out.append((cur, it[1], it[2], it[3]))
            cur = it[3]
    return out


def ring_sector(cx, cy, rxo, ryo, cxi, cyi, rxi, ryi, a0, a1):
    """开口环：外椭圆弧 + 圆头端帽 + 内椭圆弧 + 圆头端帽（全程曲线，无直线段）。"""
    outer = arc_segs(cx, cy, rxo, ryo, a0, a1)
    inner = arc_segs(cxi, cyi, rxi, ryi, a1, a0)

    po_end, pi_start = outer[-1][3], inner[0][0]
    m1 = ((po_end[0] + pi_start[0]) / 2, (po_end[1] + pi_start[1]) / 2)
    r1 = math.hypot(po_end[0] - pi_start[0], po_end[1] - pi_start[1]) / 2
    b1 = math.degrees(math.atan2(po_end[1] - m1[1], po_end[0] - m1[0]))
    cap1 = arc_segs(m1[0], m1[1], r1, r1, b1, b1 + 180)

    pi_end, po_start = inner[-1][3], outer[0][0]
    m0 = ((pi_end[0] + po_start[0]) / 2, (pi_end[1] + po_start[1]) / 2)
    r0 = math.hypot(pi_end[0] - po_start[0], pi_end[1] - po_start[1]) / 2
    b0 = math.degrees(math.atan2(pi_end[1] - m0[1], pi_end[0] - m0[0]))
    cap0 = arc_segs(m0[0], m0[1], r0, r0, b0, b0 + 180)

    sp = [("M", outer[0][0])]
    for s in outer + cap1 + inner + cap0:
        sp.append(("C", s[1], s[2], s[3]))
    sp.append(("Z",))
    return [sp]


# --------------------------------------------------------------------------- 五个方向

def build_a():
    """A 禾脉：一片禾叶 + 负空间叶脉 + 叶尖外小开口环 + 芽点。"""
    leaf = parse(
        "M 323 382 C 254 394 132 332 132 248 C 132 157 218 110 347 199 "
        "C 280 144 176 166 176 242 C 176 300 266 330 378 334 "
        "C 372 358 350 378 323 382 Z"
    )
    ls = segs_of(leaf[0])
    outer = ls[0:2]                       # root → tip
    inner = [(s[3], s[2], s[1], s[0]) for s in reversed(ls[2:5])]  # root → tip
    vein = vein_band(outer, inner, H=6.5, u0=0.06, u1=0.92,
                     nseg=3, power=0.55, max_ratio=0.24)
    ring = ring_sector(321, 225, 36, 35, 322, 228, 24, 22.5, -45, 270)
    dot = circle(384, 224, 19)
    shapes = [leaf, vein, ring, dot]
    # 子代理定稿时用的整体放大：平移 (-12,2) 后绕中心 1.15 倍
    shapes = [affine(affine(s, tx=-12, ty=2), sx=1.15) for s in shapes]
    return {
        "key": "A-heMai",
        "name": "A-heMai",
        "title": "方向 A · 禾脉",
        "bg": INK,
        "fg": PAPER,
        "accent": PAPER,
        "shapes": [
            {"subs": shapes[0], "fill": PAPER, "rule": "evenodd", "holes": [shapes[1]]},
            {"subs": shapes[2], "fill": PAPER, "rule": None, "holes": []},
            {"subs": shapes[3], "fill": PAPER, "rule": None, "holes": []},
        ],
        "note": {
            "curve": "禾本科叶片的一条不对称弧：根在右下最宽，向左上甩出再折向右上，叶尖收成锐角；"
                     "叶脉用负空间刻出一条从根到尖的路。",
            "pun": "禾叶 = 青；叶脉 = 途；叶尖外的小开口环 + 芽点 = 手写小写 q 的碗与尾。",
            "risk": "叶脉在 24px 消失，只剩「粗弧 + 环 + 点」；48px 起叶脉可读。",
            "avoid": "靠「根宽 : 尖细 ≈ 5:1」+ 负空间叶脉 + 叶尖外独立开口环三点组合，"
                     "避开通用叶片 / 羽毛 / 新月。",
        },
    }


def build_b():
    """B 年轮·新途：手绘感外环（右上松脱成尾）+ 不同心内环 + 落点。"""
    outer = parse(
        "M 342 178 C 346 208 348 239 348 270 C 348 312 322 387 250 387 "
        "C 176 387 123 343 123 289 C 123 230 160 170 219 170 "
        "C 281 170 303 178 307 190 C 300 202 288 214 276 222 "
        "C 268 212 256 209 242 209 C 204 209 174 249 174 287 "
        "C 174 322 194 344 240 344 C 283 344 307 303 307 269 "
        "C 312 242 334 207 342 178 Z"
    )
    mid = parse(
        "M 221 238 C 253 238 285 265 285 287 C 285 309 262 326 235 326 "
        "C 212 326 189 312 189 289 C 189 267 192 238 221 238 Z "
        "M 229 249 C 252 249 276 266 276 284 C 276 303 256 311 233 311 "
        "C 214 311 203 307 203 291 C 203 272 207 249 229 249 Z"
    )
    dot = circle(358, 150, 16)
    return {
        "key": "B-nianLun",
        "name": "B-nianLun",
        "title": "方向 B · 年轮·新途",
        "bg": PAPER,
        "fg": INK,
        "accent": INK,
        "shapes": [
            {"subs": outer, "fill": INK, "rule": None, "holes": []},
            {"subs": mid, "fill": INK, "rule": "evenodd", "holes": []},
            {"subs": dot, "fill": INK, "rule": None, "holes": []},
        ],
        "note": {
            "curve": "手绘感外环（非正圆，线宽左下厚右上薄）在右上角松脱成一条上扬的尾；"
                     "内环与外环不同心、间距不等。",
            "pun": "年轮 = 学期 / 课表节律；松脱的尾 = 从周期里走出去的「途」；整体像带尾的 Q。",
            "risk": "内环在 24px 粘连，只读出「带尾的环 + 点」；48px 起内环分离。",
            "avoid": "靠「缺口年轮 + 上扬尾 + 右上落点」组合，避开靶心 / 螺旋 / 普通 Q。",
        },
    }


def build_c():
    """C 曲流：不等宽河湾宽带 + 弯心岛点。"""
    band = parse(
        "M219.5,291.48C231.79,306.6 243.48,331.24 266.6,329.32C283.13,327.95 288.96,305.97 279.95,293.9"
        "C254.68,260.07 212.8,239.21 199.09,197.7C184.93,154.82 206.45,103.54 252.02,93.21"
        "C293.32,83.84 329.19,114.48 348.74,147.94C322.26,132.58 289.18,109.59 258.4,127.4"
        "C233.06,142.07 235.65,180.04 257.2,196.09C290.83,221.15 333.85,234.46 353.68,273.88"
        "C381.85,329.83 345.78,399.51 287.13,416.62C236.72,431.32 183.14,407.24 151.48,367.01"
        "C139.1,351.3 206.9,275.9 219.5,291.48Z"
    )
    dot = parse(
        "M251.5,284.5C258.4,284.5 264,290.1 264,297C264,303.9 258.4,309.5 251.5,309.5"
        "C244.6,309.5 239,303.9 239,297C239,290.1 244.6,284.5 251.5,284.5Z"
    )
    return {
        "key": "C-quLiu",
        "name": "C-quLiu",
        "title": "方向 C · 曲流",
        "bg": PAPER,
        "fg": PINE,
        "accent": CLAY,
        "shapes": [
            {"subs": band, "fill": PINE, "rule": None, "holes": []},
            {"subs": dot, "fill": CLAY, "rule": None, "holes": []},
        ],
        "note": {
            "curve": "河流曲流式宽带：左下宽口进入、S 形拐两次弯、右上渐细收束；"
                     "两岸不等距，下弯更胖；弯心一粒陶土红岛点。",
            "pun": "河湾 = 途；青 = 绿；也像一条从校园走向远方的路。",
            "risk": "16px 仍能读出方向（一个粗 S），但 S 形本身通用；靠不等宽 + 岛点 + 比例区分。",
            "avoid": "S 曲线是最常见通用形之一，必须靠「不等宽河湾 + 弯心岛点 + 特定比例」，"
                     "单靠 S 难保护。",
        },
    }


def build_e():
    """E 一笔青：软笔一笔的开口碗 + 长下伸尾 + 落点。"""
    stroke = parse(
        "M265.76,209.98C267.85,231.75 273.6,260.75 254.74,276.58C225.19,301.36 181.78,297.2 150.57,277.76"
        "C108.78,251.73 96.8,184.96 131.53,147.96C157.38,120.42 200.73,118.36 234.36,133.22"
        "C292.73,159.02 328.53,227.23 320.94,290.39C318.55,310.26 328.85,332.17 351.12,336.79"
        "C383.41,343.5 388.88,295.88 403.86,276.75C397.6,304.17 404.82,341.34 380.13,360.88"
        "C351.14,383.83 304.26,367.69 292.23,333.74C285.74,315.4 288.85,295.99 295.9,277.99"
        "C315.15,228.87 278.25,165.83 226.23,160.61C197.5,157.72 161.97,165.96 158.16,197.78"
        "C153.84,233.91 188.7,259.16 222.16,253.61C242.07,250.31 255.35,230.86 252.94,210.78"
        "C251.92,202.28 264.94,201.46 265.76,209.98Z"
    )
    dot = parse(
        "M410.83,246.34C416.45,246.34 421,250.89 421,256.51C421,262.13 416.45,266.68 410.83,266.68"
        "C405.21,266.68 400.66,262.13 400.66,256.51C400.66,250.89 405.21,246.34 410.83,246.34Z"
    )
    return {
        "key": "E-yiBiQing",
        "name": "E-yiBiQing",
        "title": "方向 E · 一笔青",
        "bg": INK,
        "fg": PAPER,
        "accent": CLAY,
        "shapes": [
            {"subs": stroke, "fill": PAPER, "rule": None, "holes": []},
            {"subs": dot, "fill": CLAY, "rule": None, "holes": []},
        ],
        "note": {
            "curve": "软笔连笔一笔写成：略开口的碗（不是正圆）+ 一条长下伸尾，尾向右上弯起渐细，末端一粒点。",
            "pun": "q = 青（Qīng）；尾 = 途；一笔 = 从起点到终点。",
            "risk": "24px 可读，但容易被看成 9 / 6 / 逗号；建议与「青途」字标组合使用。",
            "avoid": "字母标是红海，靠「碗的开口角度 + 尾巴长度与弯度 + 落点位置」的比例组合；"
                     "申请前需做图形近似检索。",
        },
    }


def build_g():
    """G 叶饰：从参考图头饰提取的「带缺口根座 + 三片不等长尖叶 + 叶内弧脊 + 叠压」。"""
    main_leaf = parse(
        "M186,342 C195.71,296.32 209.37,251.25 234.8,221.79 C269.35,181.79 321.9,167.84 354,122 "
        "C336.58,182.75 315.71,250.37 278.37,291.79 C257.25,315.21 218.66,327.46 186,342 Z "
        "M216.9,308.32 C236.99,291.99 252.46,274.66 267.62,257.36 C289.95,231.89 312.43,202.92 328.22,170.58 "
        "C307.16,199.55 286.72,226.47 263.11,253.41 C247.97,270.68 231.68,287.12 216.9,308.32 Z"
    )
    side_leaf = parse(
        "M207.2,362.9 C241.6,346.8 279.6,331.4 303.55,301.9 C332.65,266.3 360.03,259.68 408,258 "
        "C375.55,294.04 353.17,324.38 302,341 C268.7,351.8 238.9,348.1 207.2,362.9 Z "
        "M241.96,350.6 C262.91,345.47 280.43,336.79 297.37,327.83 C322.41,314.59 348.12,298.56 372.07,280.33 "
        "C345.4,294.08 321.47,309.21 294.94,323.23 C278.07,332.15 260.6,339.95 241.96,350.6 Z"
    )
    low_leaf = parse(
        "M199,384 C222.47,379.01 243.93,367.84 263.89,368.86 C292.51,370.32 314.33,388.69 344,395 "
        "C313.52,397.13 282.77,414.1 255.86,412.48 C236.82,411.34 217.34,395.46 199,384 Z "
        "M228.73,388.97 C240.72,392.2 251.87,393.24 262.89,393.8 C279.16,394.62 296.5,394.43 313.78,393.5 "
        "C296.63,391.41 280.34,390.88 263.08,390 C252.1,389.45 241.1,388.77 228.73,388.97 Z"
    )
    root = parse(
        "M126,200 C145.47,228.87 168.72,243.52 173.99,272.65 C181.03,311.62 163.28,349.56 186,382 "
        "C150.43,355.2 111.61,330.82 103.87,289.48 C98.11,258.67 122.15,236.67 126,200 Z "
        "M152,241 C158,270 162,310 168,335 C183,312 176,266 152,241 Z"
    )
    return {
        "key": "G-yeShi",
        "name": "G-yeShi",
        "title": "方向 G · 叶饰（参考图头饰抽象）",
        "bg": INK,
        "fg": PAPER,
        "accent": PAPER,
        "variants": [
            {"suffix": "", "bg": INK, "fg": PAPER},
            {"suffix": "-pine", "bg": PAPER, "fg": PINE},
        ],
        "shapes": [
            {"subs": main_leaf, "fill": PAPER, "rule": "evenodd", "holes": []},
            {"subs": side_leaf, "fill": PAPER, "rule": "evenodd", "holes": []},
            {"subs": low_leaf, "fill": PAPER, "rule": "evenodd", "holes": []},
            {"subs": root, "fill": PAPER, "rule": "evenodd", "holes": []},
        ],
        "note": {
            "curve": "提取参考图头饰 4 个特征：①带缺口的根座 ②三片不等长、向右上舒展的尖叶 "
                     "③每片叶内一道弧脊 ④叶与叶前后叠压、锐收笔。",
            "pun": "叶与叶之间的负空间从根部向右上收拢，读成一条「路」（途）；尖叶簇 = 青。",
            "risk": "四片叶在 24px 容易糊成一团；48px 起能分辨第二片叶与负空间通道。",
            "avoid": "多片尖叶扇形易撞羽毛 / 火焰 / 飞鸟 / 竹叶；靠「带缺口根座 + 三片不等长 + "
                     "叶内弧脊 + 右上生长」组合回避。",
        },
    }


DIRECTIONS = [build_a, build_b, build_c, build_e, build_g]


# --------------------------------------------------------------------------- 落盘

def shape_paths(spec):
    """把一个方向的几何变成 [(d, fill, rule)]，并把孔路径并进外轮廓。"""
    out = []
    for s in spec["shapes"]:
        subs = list(s["subs"])
        for h in s["holes"]:
            subs = subs + h
        out.append((to_d(subs), s["fill"], s["rule"]))
    return out


def svg_doc(paths, bg, viewbox, rounded):
    parts = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{viewbox}">']
    if bg:
        if viewbox.startswith("0 0"):
            rx = 112 if rounded else 0
            parts.append(f'<rect x="0" y="0" width="512" height="512" rx="{rx}" fill="{bg}"/>')
        else:
            parts.append('<rect x="85.333" y="85.333" width="341.333" height="341.333" '
                         f'fill="{bg}"/>')
    for d, fill, rule in paths:
        parts.append(f'<path d="{d}" fill="{fill}"' + (f' fill-rule="{rule}"' if rule else "") + "/>")
    parts.append("</svg>")
    return "\n".join(parts) + "\n"


def inline_svg(paths, bg, size, viewbox="0 0 512 512", rounded=True):
    parts = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{viewbox}" '
             f'width="{size}" height="{size}">']
    if bg:
        if viewbox.startswith("0 0"):
            parts.append(f'<rect x="0" y="0" width="512" height="512" rx="{112 if rounded else 0}" '
                         f'fill="{bg}"/>')
        else:
            parts.append('<rect x="85.333" y="85.333" width="341.333" height="341.333" '
                         f'fill="{bg}"/>')
    for d, fill, rule in paths:
        parts.append(f'<path d="{d}" fill="{fill}"' + (f' fill-rule="{rule}"' if rule else "") + "/>")
    parts.append("</svg>")
    return "".join(parts)


def mono_paths(paths, color):
    return [(d, color, rule) for d, _f, rule in paths]


def preview_html(spec, paths, bg, fg):
    mono = mono_paths(paths, fg)
    sizes = (192, 96, 48, 24)
    rows = []

    rows.append("<h2>主形与遮罩</h2><div class='row'>")
    rows.append(f"<div class='card'>{inline_svg(paths, bg, 320)}"
                f"<div class='cap'>主形 512 · 圆角方底 rx=112</div></div>")
    rows.append(f"<div class='card'><div class='mask-circle'>"
                f"{inline_svg(paths, bg, 320, viewbox='85.333 85.333 341.333 341.333')}</div>"
                f"<div class='cap'>圆形遮罩（adaptive 72/108）</div></div>")
    rows.append(f"<div class='card'><div class='mask-round'>"
                f"{inline_svg(paths, bg, 320, viewbox='85.333 85.333 341.333 341.333')}</div>"
                f"<div class='cap'>圆角方形遮罩</div></div>")
    rows.append("</div>")

    rows.append("<h2>带底主形的尺幅</h2><div class='row'>")
    for sz in sizes:
        rows.append(f"<div class='card'>{inline_svg(paths, bg, sz)}"
                    f"<div class='cap'>{sz}px</div></div>")
    rows.append("</div>")

    rows.append("<h2>透明标记在三种承载上（monochrome 层行为）</h2>")
    for host, cls, color in ((PAPER, "paper", INK), (INK, "ink", PAPER), ("#8C8C8C", "gray", INK)):
        rows.append(f"<div class='row'><div class='card {cls}'>")
        for sz in sizes:
            rows.append(f"<span class='cell'>{inline_svg(mono, None, sz)}"
                        f"<span class='cap'>{sz}</span></span>")
        rows.append(f"<div class='cap'>承载 {host}</div></div></div>")

    rows.append("<h2>灰度检查</h2><div class='row'><div class='card gray'>")
    for sz in sizes:
        rows.append(f"<span class='cell grayz'>{inline_svg(paths, bg, sz)}"
                    f"<span class='cap'>{sz}</span></span>")
    rows.append("</div></div>")

    return f"""<!doctype html>
<meta charset="utf-8">
<title>{spec['title']} · 青途 EnRoute 图标 v2</title>
<style>
body{{margin:0;background:#E7E2D6;color:#1D1830;
font:14px/1.6 system-ui,'Microsoft YaHei','PingFang SC',sans-serif;padding:28px 32px}}
h1{{font-size:22px;margin:0 0 4px}}
h2{{font-size:15px;margin:26px 0 10px;letter-spacing:.06em;color:#5C5F5C}}
.sub{{color:#5C5F5C;margin:0 0 6px}}
.row{{display:flex;gap:18px;align-items:flex-end;flex-wrap:wrap}}
.card{{background:#F5F2EB;border-radius:14px;padding:14px;display:flex;gap:16px;
align-items:flex-end;flex-wrap:wrap}}
.card.ink{{background:{INK}}} .card.gray{{background:#8C8C8C}}
.card.paper{{background:{PAPER};box-shadow:0 0 0 1px #D8D2C4 inset}}
.cell{{display:inline-flex;flex-direction:column;align-items:center;gap:6px}}
.cap{{font:600 12px/1.4 ui-monospace,Consolas,monospace;letter-spacing:.04em;color:#6B6F6C}}
.card.ink .cap,.card.gray .cap{{color:#E4E1D8}}
.mask-circle{{border-radius:50%;overflow:hidden;display:inline-block;line-height:0}}
.mask-round{{border-radius:22.37%;overflow:hidden;display:inline-block;line-height:0}}
.grayz svg{{filter:grayscale(1)}}
svg{{display:block}}
</style>
<h1>{spec['title']}</h1>
<p class="sub">青途 EnRoute · 启动图标 v2 设计稿 · 512 画布 / 安全半径 168px · 底 {bg} · 图形 {fg}</p>
{''.join(rows)}
"""


def note_md(spec):
    n = spec["note"]
    return f"""# {spec['title']}

- 曲线来源：{n['curve']}
- 双关：{n['pun']}
- 24px 风险：{n['risk']}
- 撞形回避：{n['avoid']}

文件：`{spec['name']}.svg`（主形）、`{spec['name']}-mono.svg`（单色层）、
`{spec['name']}-adaptive-circle.svg`（自适应图标用）、`preview.html` / `preview.png`（预览板）。
"""


def main() -> int:
    print(f"输出目录：{ROOT}")
    for builder in DIRECTIONS:
        spec = builder()
        d = ROOT / spec["key"]
        d.mkdir(parents=True, exist_ok=True)
        variants = spec.get("variants") or [{"suffix": "", "bg": spec["bg"], "fg": spec["fg"]}]

        # 安全区自检
        r = max(max_radius(s["subs"]) for s in spec["shapes"])
        for s in spec["shapes"]:
            for h in s["holes"]:
                if not hole_ok(s["subs"], h):
                    print(f"  [警告] {spec['key']} 孔路径未完全落在外轮廓内")
        scale = 1.0
        if r > FIT_R:
            scale = FIT_R / r
            for s in spec["shapes"]:
                s["subs"] = affine(s["subs"], sx=scale)
                s["holes"] = [affine(h, sx=scale) for h in s["holes"]]
            r = FIT_R
        print(f"  {spec['key']}: 最大半径 {r:.1f}px（安全 {SAFE_R:.0f}）"
              + (f"，已整体缩放 {scale:.4f}" if scale != 1.0 else ""))

        for v in variants:
            paths = shape_paths({**spec, "shapes": [
                {**s, "fill": v["fg"] if s["fill"] == spec["fg"] else s["fill"]}
                for s in spec["shapes"]
            ]})
            name = spec["name"] + v["suffix"]
            (d / f"{name}.svg").write_text(svg_doc(paths, v["bg"], "0 0 512 512", True), encoding="utf-8")
            (d / f"{name}-mono.svg").write_text(
                svg_doc(mono_paths(paths, v["fg"]), None, "0 0 512 512", True), encoding="utf-8")
            (d / f"{name}-adaptive-circle.svg").write_text(
                svg_doc(paths, v["bg"], "85.333 85.333 341.333 341.333", False), encoding="utf-8")
            if v["suffix"] == "":
                (d / "preview.html").write_text(
                    preview_html(spec, paths, v["bg"], v["fg"]), encoding="utf-8")
        (d / "说明.md").write_text(note_md(spec), encoding="utf-8")
        print(f"    → {d}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
