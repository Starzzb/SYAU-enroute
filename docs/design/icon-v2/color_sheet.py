#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""配色方案紧凑对比板：10 案一屏看完（512 / 圆形遮罩 / 192·96·48·24px / 灰度 / 主题着色）。

用法：python docs/design/icon-v2/color_sheet.py
输入：docs/design/icon-v2/G-yeShi/colors/*.svg（由 color_study.py 生成）
输出：docs/design/icon-v2/G-yeShi/colors/sheet.png
"""
from __future__ import annotations

import json
import shutil
import subprocess
import tempfile
from pathlib import Path

from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
OUT = HERE / "G-yeShi" / "colors"
INKSCAPE = Path(r"D:\scoop\apps\inkscape\current\bin\inkscape.exe")
PAPER = (245, 242, 235, 255)
INK = (29, 24, 48, 255)
GRAY = (140, 140, 140, 255)
TINTS = ("#F5F2EB", "#D6ECF0", "#8FBFA6", "#E0937A", "#A8C2CF", "#D9B96E")


def hex2rgb(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def render(svg, out, size):
    r = subprocess.run([str(INKSCAPE), str(svg), "--export-type=png",
                        f"--export-filename={out}", f"--export-width={size}",
                        f"--export-height={size}"], capture_output=True, text=True, timeout=180)
    if r.returncode != 0 or not out.exists():
        raise SystemExit(f"Inkscape 失败 {svg}\n{r.stdout}\n{r.stderr}")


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


def main():
    recs = json.loads((OUT / "schemes.json").read_text(encoding="utf-8"))
    tmp = Path(tempfile.mkdtemp(prefix="csheet_"))
    try:
        cards = []
        for r in recs:
            sid = r["id"]
            render(OUT / f"{sid}.svg", tmp / f"{sid}.png", 512)
            render(OUT / f"{sid}-adaptive-circle.svg", tmp / f"{sid}_a.png", 512)
            render(OUT / f"{sid}-mono.svg", tmp / f"{sid}_m.png", 512)
            cards.append((r,
                          Image.open(tmp / f"{sid}.png").convert("RGBA"),
                          Image.open(tmp / f"{sid}_a.png").convert("RGBA"),
                          Image.open(tmp / f"{sid}_m.png").convert("RGBA")))

        COLS = 2
        CW, CH = 980, 430
        rows = (len(cards) + COLS - 1) // COLS
        sheet = Image.new("RGBA", (COLS * CW + 40, rows * CH + 90), (231, 226, 214, 255))
        dr = ImageDraw.Draw(sheet)
        dr.text((24, 20), "青途 EnRoute · 叶饰配色 10 案 · 形状锁定只换色", fill=INK)

        for i, (r, main, adapt, mono) in enumerate(cards):
            ox = 20 + (i % COLS) * CW
            oy = 60 + (i // COLS) * CH
            dr.text((ox, oy), f"{r['id']}  {r['name']}", fill=INK)
            dr.text((ox, oy + 18),
                    f"底 {r['bg']}  叶 {r['leaf']}  根 {r['root']}   "
                    f"叶/底 {r['contrast_leaf_bg']}:1  根/底 {r['contrast_root_bg']}:1",
                    fill=(92, 95, 92, 255))
            y = oy + 44
            x = ox
            sheet.alpha_composite(main.resize((200, 200), Image.LANCZOS), (x, y))
            x += 212
            sheet.alpha_composite(mask_circle(adapt).resize((200, 200), Image.LANCZOS), (x, y))
            x += 216
            for sz in (192, 96, 48, 24):
                sheet.alpha_composite(main.resize((sz, sz), Image.LANCZOS), (x, y + 200 - sz))
                x += sz + 12
            sheet.alpha_composite(main.convert("L").convert("RGBA").resize((96, 96), Image.LANCZOS),
                                  (x, y + 104))
            # 主题着色模拟
            for k, t in enumerate(TINTS):
                cell = Image.new("RGBA", (56, 56), hex2rgb(t) + (255,))
                cell.alpha_composite(recolor(mono.resize((44, 44), Image.LANCZOS), INK), (6, 6))
                sheet.alpha_composite(cell, (ox + 212 + k * 62, y + 214))
            dr.text((ox + 212 + 6 * 62 + 8, y + 234), "主题着色", fill=(107, 111, 108, 255))
            dr.text((ox, y + 286), r["idea"], fill=(60, 63, 60, 255))
            dr.text((ox, y + 306), r["fit"], fill=(92, 95, 92, 255))

        sheet.convert("RGB").save(OUT / "sheet.png", "PNG")
        print(f"[OK] {OUT / 'sheet.png'}  {sheet.size}")
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


if __name__ == "__main__":
    main()
