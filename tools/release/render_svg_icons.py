#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""用 Inkscape 直接从源 SVG 渲染透明背景 WebP 图标（禁止手工改写 SVG 圆弧命令）。

用法：
  # 渲染关于页 Logo（512px）与桌面图标前景（1080px，按安全区内缩 0.62 倍）并输出棋盘格预览拼图
  python tools/release/render_svg_icons.py --apply

  # 只读核验：渲染到临时目录，比对仓库已有 WebP 像素是否一致（不写仓库资源）
  python tools/release/render_svg_icons.py --verify

为什么必须走这里：把 SVG 的 `A/a` 圆弧手工换算成 VectorDrawable 曾算错圆弧参数，
导致 Logo 内圆 Z 形阶梯与外环缺口被 evenOdd 吞掉；Inkscape 原生解析 SVG 可 100% 保真。
"""
from __future__ import annotations

import argparse
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
INKSCAPE_CANDIDATES = [
    Path(r"D:\scoop\apps\inkscape\current\bin\inkscape.exe"),
    Path(r"C:\Program Files\Inkscape\bin\inkscape.exe"),
    Path("/usr/bin/inkscape"),
]


def find_inkscape() -> Path:
    for p in INKSCAPE_CANDIDATES:
        if p.exists():
            return p
    found = shutil.which("inkscape")
    if found:
        return Path(found)
    raise SystemExit("找不到 inkscape.exe，请确认已安装 Inkscape")


def render_png(ink: Path, svg: Path, out_png: Path, size: int) -> None:
    out_png.parent.mkdir(parents=True, exist_ok=True)
    cmd = [
        str(ink),
        str(svg),
        "--export-type=png",
        f"--export-filename={out_png}",
        f"--export-width={size}",
        f"--export-height={size}",
    ]
    # Windows Inkscape 对相对 --export-filename 可能写到非预期目录，强制绝对路径
    cmd[0] = str(Path(str(ink)).resolve())
    cmd = [cmd[0], str(svg.resolve()), "--export-type=png", f"--export-filename={out_png.resolve()}", f"--export-width={size}", f"--export-height={size}"]
    r = subprocess.run(cmd, capture_output=True, text=True, timeout=120)
    if r.returncode != 0 or not out_png.exists():
        raise SystemExit(f"Inkscape 渲染失败: {svg}\n{r.stdout}\n{r.stderr}")


def convert_webp(png_path: Path, webp_path: Path) -> None:
    from PIL import Image
    im = Image.open(png_path).convert("RGBA")
    webp_path.parent.mkdir(parents=True, exist_ok=True)
    im.save(webp_path, "WEBP", lossless=True, quality=100, method=6)


def diff_pixels(a: Path, b: Path) -> int:
    from PIL import Image, ImageChops
    ia, ib = Image.open(a).convert("RGBA"), Image.open(b).convert("RGBA")
    if ia.size != ib.size:
        return 999999
    diff = ImageChops.difference(ia, ib)
    bbox = diff.getbbox()
    if bbox is None:
        return 0
    # 忽略 alpha==0 的全透明像素 RGB 差（Inkscape 直出是 (255,255,255,0)，WebP 常存 (0,0,0,0)，视觉一致）
    cnt = 0
    for pa, pb in zip(list(ia.getdata()), list(ib.getdata())):
        if pa[3] == 0 and pb[3] == 0:
            continue
        if max(abs(pa[i] - pb[i]) for i in range(4)) > 8:
            cnt += 1
    return cnt


def make_preview(items: list[tuple[str, Path]], out_png: Path) -> None:
    from PIL import Image, ImageDraw
    tile = 280
    pad = 16
    canvas = Image.new("RGBA", (len(items) * (tile + pad) + pad, tile + 60), (235, 235, 235, 255))
    draw = ImageDraw.Draw(canvas)
    for idx, (label, path) in enumerate(items):
        ox = pad + idx * (tile + pad)
        # 棋盘格底
        for yy in range(0, tile, 20):
            for xx in range(0, tile, 20):
                c = (210, 210, 210, 255) if ((xx // 20 + yy // 20) % 2 == 0) else (250, 250, 250, 255)
                draw.rectangle([ox + xx, 20 + yy, ox + xx + 19, 20 + yy + 19], fill=c)
        im = Image.open(path).convert("RGBA").resize((tile, tile), Image.LANCZOS)
        canvas.alpha_composite(im, (ox, 20))
        draw.text((ox + 4, tile + 28), label, fill=(20, 20, 20, 255))
    out_png.parent.mkdir(parents=True, exist_ok=True)
    canvas.convert("RGB").save(out_png, "PNG")


BIRD_DIR = ROOT / "docs/design/icon-v2/G-yeShi/bird/final"
BIRD_CODES = ("V14", "V15", "V16", "V17")


def run_bird(ink: Path, apply: bool) -> int:
    """渲染「叶饰·鸟形」四套配色（V14–V17）的前景 / 单色 / 预览 WebP。

    源 SVG 由 docs/design/icon-v2/bird_final.py 生成（形状锁定：倾 6°、眼心 (131,247)、眼径 10）。
    产物命名与既有 v01–v13 一致：ic_vNN_fg.webp（512 透明底前景）、
    ic_vNN_mono.webp（512 单色层，供 Android 13+ 主题图标）、
    ic_vNN_preview.webp（160 带底圆角预览）。
    """
    if not BIRD_DIR.exists():
        raise SystemExit(f"缺少源 SVG 目录: {BIRD_DIR}\n先跑 python docs/design/icon-v2/bird_final.py")
    res = ROOT / "app/src/main/res/drawable-nodpi"
    targets: list[tuple[str, int, Path]] = []
    for code in BIRD_CODES:
        lower = code.lower()
        targets += [
            (f"{code}-fg.svg", 512, res / f"ic_{lower}_fg.webp"),
            (f"{code}-mono.svg", 512, res / f"ic_{lower}_mono.webp"),
            (f"{code}.svg", 160, res / f"ic_{lower}_preview.webp"),
        ]
    preview_dir = ROOT / "_work/icon-preview"
    with tempfile.TemporaryDirectory(prefix="bird_render_") as tmp:
        tmpd = Path(tmp)
        items: list[tuple[str, Path]] = []
        for src_name, size, dst in targets:
            src = BIRD_DIR / src_name
            if not src.exists():
                raise SystemExit(f"缺少源 SVG: {src}")
            png = tmpd / (src.stem + f"_{size}.png")
            render_png(ink, src, png, size)
            webp = tmpd / (src.stem + f"_{size}.webp")
            convert_webp(png, webp)
            if apply:
                dst.parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(webp, dst)
                print(f"[OK] 已写入 {dst.relative_to(ROOT)} ({size}x{size} 无损 WebP)")
                items.append((dst.name, dst))
            else:
                if not dst.exists():
                    print(f"[FAIL] 仓库缺少 {dst.relative_to(ROOT)}")
                    return 1
                n = diff_pixels(webp, dst)
                print(f"[{'OK' if n == 0 else 'FAIL'}] {dst.name} 差异像素数 = {n}")
                items.append((dst.name + (" match" if n == 0 else " DIFF"), webp))
                if n != 0:
                    preview_dir.mkdir(parents=True, exist_ok=True)
                    return 1
        preview_dir.mkdir(parents=True, exist_ok=True)
        out = preview_dir / ("bird-preview-applied.png" if apply else "bird-preview-verify.png")
        make_preview(items, out)
        print(f"[OK] 棋盘格预览图: {out}")
    return 0


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--svg", type=Path, default=ROOT / "docs/design/orbit-final/R2.svg")
    ap.add_argument("--inkscape", type=Path, default=None)
    ap.add_argument("--bird", action="store_true",
                    help="渲染「叶饰·鸟形」四套配色（V14–V17）的前景 / 单色 / 预览 WebP")
    g = ap.add_mutually_exclusive_group(required=True)
    g.add_argument("--apply", action="store_true", help="渲染并写入 app/src/main/res/drawable-nodpi/")
    g.add_argument("--verify", action="store_true", help="只读核验仓库现有 WebP 是否可由脚本精确复现")
    args = ap.parse_args()

    ink = args.inkscape or find_inkscape()
    if args.bird:
        return run_bird(ink, args.apply)
    if not args.svg.exists():
        raise SystemExit(f"SVG 不存在: {args.svg}")

    targets = [
        ("qingtu_logo.webp", 512, ROOT / "app/src/main/res/drawable-nodpi/qingtu_logo.webp"),
    ]
    preview_dir = ROOT / "_work/icon-preview"
    with tempfile.TemporaryDirectory(prefix="svg_render_") as tmp:
        tmpd = Path(tmp)
        preview_items = []
        for name, size, dst in targets:
            png = tmpd / f"{name}.png"
            render_png(ink, args.svg, png, size)
            webp = tmpd / name
            convert_webp(png, webp)
            if args.apply:
                shutil.copyfile(webp, dst)
                print(f"[OK] 已写入 {dst.relative_to(ROOT)} ({size}x{size} 无损 WebP)")
                preview_items.append((name, dst))
            else:
                n = diff_pixels(webp, dst)
                print(f"[{'OK' if n == 0 else 'FAIL'}] {name} 差异像素数 = {n}")
                preview_items.append((name + (" match" if n == 0 else " DIFF"), webp))
                if n != 0:
                    preview_dir.mkdir(parents=True, exist_ok=True)
                    return 1
        if args.verify or args.apply:
            prev_out = preview_dir / ("preview-verify.png" if args.verify else "preview-applied.png")
            make_preview(preview_items, prev_out)
            print(f"[OK] 棋盘格预览图: {prev_out}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
