#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把 icon-v2 各方向的 SVG 渲染成 preview.png（Inkscape 直出 + Pillow 拼板）。

浏览器不可用时的替代路径：不经 HTTP / Playwright，直接本地出图。
用法：python docs/design/icon-v2/render_preview.py
"""
from __future__ import annotations

import shutil
import subprocess
import tempfile
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent
INKSCAPE = Path(r"D:\scoop\apps\inkscape\current\bin\inkscape.exe")
INK = (29, 24, 48, 255)
PAPER = (245, 242, 235, 255)
GRAY = (140, 140, 140, 255)
SIZES = (192, 96, 48, 24)
PAD = 20


def render(svg: Path, out: Path, size: int) -> None:
    out.parent.mkdir(parents=True, exist_ok=True)
    cmd = [str(INKSCAPE), str(svg), "--export-type=png",
           f"--export-filename={out}", f"--export-width={size}", f"--export-height={size}"]
    r = subprocess.run(cmd, capture_output=True, text=True, timeout=180)
    if r.returncode != 0 or not out.exists():
        raise SystemExit(f"Inkscape 失败 {svg}\n{r.stdout}\n{r.stderr}")


def mask_circle(im: Image.Image) -> Image.Image:
    w, h = im.size
    m = Image.new("L", (w, h), 0)
    ImageDraw.Draw(m).ellipse([0, 0, w - 1, h - 1], fill=255)
    out = im.copy()
    out.putalpha(m)
    return out


def mask_round(im: Image.Image, ratio=0.2237) -> Image.Image:
    w, h = im.size
    r = int(w * ratio)
    m = Image.new("L", (w, h), 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, w - 1, h - 1], radius=r, fill=255)
    out = im.copy()
    out.putalpha(m)
    return out


def label(d: Image.Image, xy, text, color=(60, 63, 60, 255)):
    ImageDraw.Draw(d).text(xy, text, fill=color)


def build(key: str, name: str) -> None:
    d = ROOT / key
    main = d / f"{name}.svg"
    mono = d / f"{name}-mono.svg"
    adapt = d / f"{name}-adaptive-circle.svg"
    tmp = Path(tempfile.mkdtemp(prefix="iconv2_"))
    try:
        big = tmp / "main512.png"
        mono512 = tmp / "mono512.png"
        adapt512 = tmp / "adapt512.png"
        render(main, big, 512)
        render(mono, mono512, 512)
        render(adapt, adapt512, 512)

        im_main = Image.open(big).convert("RGBA")
        im_mono = Image.open(mono512).convert("RGBA")
        im_adapt = Image.open(adapt512).convert("RGBA")

        W = 1680
        rows: list[tuple[str, list[tuple[Image.Image, str]]]] = []

        row1 = [
            (im_main.resize((360, 360), Image.LANCZOS), "主形 512 · rx=112"),
            (mask_circle(im_adapt).resize((360, 360), Image.LANCZOS), "圆形遮罩"),
            (mask_round(im_adapt).resize((360, 360), Image.LANCZOS), "圆角方形遮罩"),
        ]
        rows.append(("主形与遮罩", row1))

        row2 = [(im_main.resize((s, s), Image.LANCZOS), f"{s}px") for s in SIZES]
        rows.append(("带底主形尺幅", row2))

        for host, cname in ((PAPER, "暖纸"), (INK, "墨紫"), (GRAY, "灰")):
            cells = []
            for s in SIZES:
                cell = Image.new("RGBA", (s + 2 * PAD, s + 2 * PAD), host)
                m = im_mono.resize((s, s), Image.LANCZOS)
                # 图形色随承载反相，保证可见
                if cname == "墨紫":
                    m = recolor(m, (245, 242, 235, 255))
                else:
                    m = recolor(m, (29, 24, 48, 255))
                cell.alpha_composite(m, (PAD, PAD))
                cells.append((cell, f"{s}"))
            rows.append((f"透明标记 · 承载 {cname}", cells))

        g = im_main.convert("L").convert("RGBA")
        row4 = [(g.resize((s, s), Image.LANCZOS), f"{s}px") for s in SIZES]
        rows.append(("灰度检查", row4))

        H = 60 + sum(60 + max(c[0].height for c in cells) + 40 for _t, cells in rows)
        sheet = Image.new("RGBA", (W, H), (231, 226, 214, 255))
        dr = ImageDraw.Draw(sheet)
        y = 24
        dr.text((28, y), f"青途 EnRoute · 启动图标 v2 · {key}", fill=(29, 24, 48, 255))
        y += 40
        for title, cells in rows:
            dr.text((28, y), title, fill=(92, 95, 92, 255))
            y += 26
            x = 28
            for img, cap in cells:
                sheet.alpha_composite(img, (x, y))
                dr.text((x, y + img.height + 6), cap, fill=(107, 111, 108, 255))
                x += img.width + 24
            y += max(c[0].height for c in cells) + 44
        sheet.convert("RGB").save(d / "preview.png", "PNG")
        print(f"[OK] {d / 'preview.png'}")
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


def recolor(im: Image.Image, rgba) -> Image.Image:
    a = im.getchannel("A")
    out = Image.new("RGBA", im.size, rgba)
    out.putalpha(a)
    return out


def main() -> int:
    if not INKSCAPE.exists():
        raise SystemExit(f"找不到 Inkscape: {INKSCAPE}")
    targets = [
        ("A-heMai", "A-heMai"),
        ("B-nianLun", "B-nianLun"),
        ("C-quLiu", "C-quLiu"),
        ("E-yiBiQing", "E-yiBiQing"),
        ("G-yeShi", "G-yeShi"),
    ]
    for key, name in targets:
        build(key, name)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
