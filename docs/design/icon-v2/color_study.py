#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""叶饰（G-yeShi）配色方案研究：形状完全锁定，只换颜色。

形状来源：build_icons.py 的 build_g()，本脚本不改任何几何。
用法：python docs/design/icon-v2/color_study.py

每个方案产出：
  <代号>.svg / <代号>-mono.svg / <代号>-adaptive-circle.svg
并汇总成：
  schemes.json      每方案色值 + WCAG 对比度 + 面积占比
  preview.png       全部方案并排（512 / 圆形遮罩 / 192·96·48·24px / 暖纸·墨紫·灰承载 / 灰度 / 主题着色模拟）

配色依据（详见 README 的「填色知识」一节）：
  · 60-30-10：底 60% / 叶 30% / 落点或根座 10%
  · WCAG 2.1 SC 1.4.11：图形对象对相邻色 ≥ 3:1
  · Microsoft 图标规范：暗/中/浅三档取值，至少一半面积在明暗主题下都达 3:1
  · Android 13+ monochrome 层由系统按壁纸主题着色 → 形状必须不靠颜色也读得出来
"""
from __future__ import annotations

import json
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from build_icons import build_g, shape_paths, svg_doc, mono_paths, to_d  # noqa: E402

OUT = HERE / "G-yeShi" / "colors"
INKSCAPE = Path(r"D:\scoop\apps\inkscape\current\bin\inkscape.exe")

# --------------------------------------------------------------------------- 色彩工具


def hex2rgb(h: str):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def srgb2lin(c: float) -> float:
    c /= 255.0
    return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4


def rel_lum(h: str) -> float:
    r, g, b = (srgb2lin(v) for v in hex2rgb(h))
    return 0.2126 * r + 0.7152 * g + 0.0722 * b


def contrast(a: str, b: str) -> float:
    la, lb = rel_lum(a), rel_lum(b)
    hi, lo = max(la, lb), min(la, lb)
    return (hi + 0.05) / (lo + 0.05)


def hsl(h: str):
    r, g, b = (v / 255.0 for v in hex2rgb(h))
    mx, mn = max(r, g, b), min(r, g, b)
    l = (mx + mn) / 2
    if mx == mn:
        return 0.0, 0.0, l
    d = mx - mn
    s = d / (2 - mx - mn) if l > 0.5 else d / (mx + mn)
    if mx == r:
        hh = ((g - b) / d) % 6
    elif mx == g:
        hh = (b - r) / d + 2
    else:
        hh = (r - g) / d + 4
    return hh * 60, s, l


# --------------------------------------------------------------------------- 方案定义
# 形状四件套固定：main_leaf / side_leaf / low_leaf / root（根座）
# role: bg=底, leaf=三片叶, root=根座
# leaf 与 root 同色 → 单色；root 用第二色 → 双色（60-30-10 的 10%）

SCHEMES = [
    {
        "id": "C01", "name": "墨紫纸白（现行基线）",
        "bg": "#1D1830", "leaf": "#F5F2EB", "root": "#F5F2EB",
        "idea": "沿用 R2 终稿的夜色墨紫 + 暖纸白，延续品牌资产。",
        "fit": "最稳、与现有图标系统一致；夜间桌面不刺眼。",
    },
    {
        "id": "C02", "name": "暖纸松针",
        "bg": "#F5F2EB", "leaf": "#1F4A3D", "root": "#1F4A3D",
        "idea": "把 App 主色松针绿放到纸白底上，直接对应 App 内 `Pine` token。",
        "fit": "日间桌面最清爽；与 App 内纸墨风格无缝。",
    },
    {
        "id": "C03", "name": "松针暖纸（反相）",
        "bg": "#1F4A3D", "leaf": "#F5F2EB", "root": "#F5F2EB",
        "idea": "C02 的反相：品牌绿做底，暖白做叶。",
        "fit": "绿色面积最大，「青」的意象最直白；深色桌面稳。",
    },
    {
        "id": "C04", "name": "苍绿月白",
        "bg": "#223E36", "leaf": "#D6ECF0", "root": "#D6ECF0",
        "idea": "传统色「苍绿」做底、「月白」做叶：冷调、克制、书卷气。",
        "fit": "比墨紫更贴「青」的本义（苍青）；比松针更沉。",
    },
    {
        "id": "C05", "name": "暖纸竹青",
        "bg": "#F5F2EB", "leaf": "#789262", "root": "#789262",
        "idea": "传统色「竹青」做叶：低饱和、温和，像晒过的竹皮。",
        "fit": "最柔和、最不抢眼；适合长时间看的工具型 App。",
    },
    {
        "id": "C06", "name": "墨绿茶白",
        "bg": "#245026", "leaf": "#F3F9F1", "root": "#F3F9F1",
        "idea": "传统色「墨绿」做底、「茶白」做叶：农业底色最重的一版。",
        "fit": "农科身份最直白；但绿色偏饱和，深色桌面可能偏重。",
    },
    {
        "id": "C07", "name": "黛蓝月白",
        "bg": "#425066", "leaf": "#D6ECF0", "root": "#D6ECF0",
        "idea": "传统色「黛蓝」做底：偏冷的蓝灰，像远山。",
        "fit": "与现有靛蓝 token 同族；气质冷静、偏理工。",
    },
    {
        "id": "C08", "name": "暖纸墨紫 + 陶土红根座",
        "bg": "#F5F2EB", "leaf": "#1D1830", "root": "#B4553C",
        "idea": "60-30-10：纸白底 60%、墨紫叶 30%、陶土红根座 10%（App 的 `Clay`）。",
        "fit": "唯一带强调色的一版；根座变成「落点」，叙事最完整。",
    },
    {
        "id": "C09", "name": "松针底 + 暖白叶 + 陶土红根座",
        "bg": "#1F4A3D", "leaf": "#F5F2EB", "root": "#E0937A",
        "idea": "C03 加一个暖色根座（用暗色模式下的 `ClayDark`）。",
        "fit": "深色底上的强调色；根座像一枚印章。",
    },
    {
        "id": "C10", "name": "墨底暖白（极简）",
        "bg": "#121413", "leaf": "#F2F2F0", "root": "#F2F2F0",
        "idea": "直接用 App 的 `Ink` / `InkDark` token：纯墨底 + 暖白。",
        "fit": "最中性、最不会和桌面冲突；但品牌色最弱。",
    },
]

# 面积占比（按 512 画布上四件套的实测像素面积，运行时由脚本统计后写入 schemes.json）


# --------------------------------------------------------------------------- 生成

def build_scheme(spec, geom):
    """geom: build_g() 返回的 shapes（4 件套，顺序 main/side/low/root）。"""
    paths = []
    for s, role in zip(geom, ("leaf", "leaf", "leaf", "root")):
        d = to_d(list(s["subs"]) + [h for h in s["holes"]])
        paths.append((d, spec[role], s["rule"]))
    return paths


def render(svg: Path, out: Path, size: int) -> None:
    out.parent.mkdir(parents=True, exist_ok=True)
    r = subprocess.run(
        [str(INKSCAPE), str(svg), "--export-type=png",
         f"--export-filename={out}", f"--export-width={size}", f"--export-height={size}"],
        capture_output=True, text=True, timeout=180)
    if r.returncode != 0 or not out.exists():
        raise SystemExit(f"Inkscape 失败 {svg}\n{r.stdout}\n{r.stderr}")


def area_share(geom, role_index) -> float:
    """用 512 渲染图统计某类零件的面积占比（alpha>127 计数）。"""
    return 0.0  # 占位，实际由 main() 用像素统计覆盖


def main() -> int:
    if not INKSCAPE.exists():
        raise SystemExit(f"找不到 Inkscape: {INKSCAPE}")
    OUT.mkdir(parents=True, exist_ok=True)
    g = build_g()
    geom = g["shapes"]

    records = []
    tmp = Path(tempfile.mkdtemp(prefix="colorstudy_"))
    try:
        for spec in SCHEMES:
            paths = build_scheme(spec, geom)
            sid = spec["id"]
            (OUT / f"{sid}.svg").write_text(svg_doc(paths, spec["bg"], "0 0 512 512", True), encoding="utf-8")
            (OUT / f"{sid}-mono.svg").write_text(
                svg_doc(mono_paths(paths, spec["leaf"]), None, "0 0 512 512", True), encoding="utf-8")
            (OUT / f"{sid}-adaptive-circle.svg").write_text(
                svg_doc(paths, spec["bg"], "85.333 85.333 341.333 341.333", False), encoding="utf-8")

            png = tmp / f"{sid}.png"
            render(OUT / f"{sid}.svg", png, 512)
            im = Image.open(png).convert("RGBA")
            a = im.getchannel("A")
            px = im.load()
            leaf = root = 0
            for y in range(0, 512, 2):
                for x in range(0, 512, 2):
                    if a.getpixel((x, y)) < 128:
                        continue
                    c = px[x, y][:3]
                    if c == hex2rgb(spec["root"]) and spec["root"] != spec["leaf"]:
                        root += 1
                    elif c == hex2rgb(spec["leaf"]):
                        leaf += 1
            total = 256 * 256
            records.append({
                **spec,
                "contrast_leaf_bg": round(contrast(spec["leaf"], spec["bg"]), 2),
                "contrast_root_bg": round(contrast(spec["root"], spec["bg"]), 2),
                "contrast_leaf_root": round(contrast(spec["leaf"], spec["root"]), 2),
                "contrast_bg_paper": round(contrast(spec["bg"], "#F5F2EB"), 2),
                "contrast_bg_ink": round(contrast(spec["bg"], "#151516"), 2),
                "leaf_hsl": [round(v, 1) for v in hsl(spec["leaf"])],
                "bg_hsl": [round(v, 1) for v in hsl(spec["bg"])],
                "area_leaf_pct": round(leaf / total * 100, 1),
                "area_root_pct": round(root / total * 100, 1),
            })
            print(f"[{sid}] {spec['name']}: 叶/底 {records[-1]['contrast_leaf_bg']}:1 "
                  f"根/底 {records[-1]['contrast_root_bg']}:1 "
                  f"叶/根 {records[-1]['contrast_leaf_root']}:1 "
                  f"底/纸 {records[-1]['contrast_bg_paper']}:1 "
                  f"底/墨 {records[-1]['contrast_bg_ink']}:1")

        (OUT / "schemes.json").write_text(
            json.dumps(records, ensure_ascii=False, indent=2), encoding="utf-8")

        sheet = make_sheet(records, tmp)
        sheet.save(OUT / "preview.png", "PNG")
        print(f"[OK] {OUT / 'preview.png'}")
        print(f"[OK] {OUT / 'schemes.json'}")
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
    return 0


# --------------------------------------------------------------------------- 预览板

HOSTS = (("#F5F2EB", "暖纸"), ("#151516", "墨"), ("#8C8C8C", "灰"))
SIZES = (192, 96, 48, 24)
THEME_TINTS = ("#F5F2EB", "#D6ECF0", "#8FBFA6", "#E0937A", "#A8C2CF", "#D9B96E")


def mask_circle(im):
    w, h = im.size
    m = Image.new("L", (w, h), 0)
    ImageDraw.Draw(m).ellipse([0, 0, w - 1, h - 1], fill=255)
    o = im.copy()
    o.putalpha(m)
    return o


def recolor(im, rgba):
    o = Image.new("RGBA", im.size, rgba)
    o.putalpha(im.getchannel("A"))
    return o


def make_sheet(records, tmp):
    W = 1960
    rows = []
    for rec in records:
        main = Image.open(tmp / f"{rec['id']}.png").convert("RGBA")
        adapt = Image.open(tmp / f"{rec['id']}_adapt.png").convert("RGBA") \
            if (tmp / f"{rec['id']}_adapt.png").exists() else main
        mono = Image.open(tmp / f"{rec['id']}_mono.png").convert("RGBA") \
            if (tmp / f"{rec['id']}_mono.png").exists() else None
        rows.append((rec, main, adapt, mono))

    # 先补渲染 adaptive / mono
    for rec, _m, _a, _mo in rows:
        sid = rec["id"]
        render(OUT / f"{sid}-adaptive-circle.svg", tmp / f"{sid}_adapt.png", 512)
        render(OUT / f"{sid}-mono.svg", tmp / f"{sid}_mono.png", 512)

    H = 80
    for rec, main, adapt, mono in rows:
        H += 40 + 300 + 30 + 110 + 30 + 110 + 40
    sheet = Image.new("RGBA", (W, H), (231, 226, 214, 255))
    dr = ImageDraw.Draw(sheet)
    y = 24
    dr.text((28, y), "青途 EnRoute · 叶饰（G-yeShi）配色方案 · 形状锁定只换色", fill=(29, 24, 48, 255))
    y += 36

    for rec, main, adapt, mono in rows:
        dr.text((28, y), f"{rec['id']}  {rec['name']}   底 {rec['bg']}  叶 {rec['leaf']}  根 {rec['root']}"
                        f"   叶/底 {rec['contrast_leaf_bg']}:1  根/底 {rec['contrast_root_bg']}:1",
                 fill=(29, 24, 48, 255))
        y += 30
        x = 28
        for img, cap in (
            (main.resize((300, 300), Image.LANCZOS), "512 圆角方底"),
            (mask_circle(adapt).resize((300, 300), Image.LANCZOS), "圆形遮罩"),
        ):
            sheet.alpha_composite(img, (x, y))
            dr.text((x, y + 306), cap, fill=(107, 111, 108, 255))
            x += 324
        for sz in SIZES:
            im = main.resize((sz, sz), Image.LANCZOS)
            sheet.alpha_composite(im, (x, y + 300 - sz))
            dr.text((x, y + 306), f"{sz}px", fill=(107, 111, 108, 255))
            x += sz + 24
        # 灰度
        g = main.convert("L").convert("RGBA").resize((96, 96), Image.LANCZOS)
        sheet.alpha_composite(g, (x, y + 204))
        dr.text((x, y + 306), "灰度", fill=(107, 111, 108, 255))
        y += 340

        # 三种承载上的透明标记（monochrome 层行为）
        x = 28
        for host, hname in HOSTS:
            cell = Image.new("RGBA", (300, 96), hex2rgb(host) + (255,))
            if mono is not None:
                m = mono.resize((72, 72), Image.LANCZOS)
                m = recolor(m, (245, 242, 235, 255) if hname == "墨" else (29, 24, 48, 255))
                cell.alpha_composite(m, (12, 12))
            sheet.alpha_composite(cell, (x, y))
            dr.text((x + 84, y + 40), f"承载 {hname}", fill=(107, 111, 108, 255))
            x += 324
        # 主题着色模拟
        if mono is not None:
            for i, tint in enumerate(THEME_TINTS):
                cell = Image.new("RGBA", (72, 72), hex2rgb(tint) + (255,))
                m = recolor(mono.resize((56, 56), Image.LANCZOS), (29, 24, 48, 255))
                cell.alpha_composite(m, (8, 8))
                sheet.alpha_composite(cell, (x + i * 80, y))
            dr.text((x, y + 78), "Android 13+ 主题着色模拟（系统按壁纸取色）", fill=(107, 111, 108, 255))
        y += 130
        dr.text((28, y), rec["idea"] + "  ｜  " + rec["fit"], fill=(92, 95, 92, 255))
        y += 44
    return sheet


if __name__ == "__main__":
    raise SystemExit(main())
