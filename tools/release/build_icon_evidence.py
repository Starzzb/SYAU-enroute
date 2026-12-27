#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""生成「青途 EnRoute · 叶饰·鸟形」公开留痕包（不联网、不改 App 资源）。

用法：python tools/release/build_icon_evidence.py
输出：docs/_probe/icon-evidence-2026-12-26/
  · 终稿 SVG（V14–V17 主形 + 单色 + 前景 + 自适应圆）
  · 512 PNG（V14–V17，Inkscape 直出）
  · 迭代过程 SVG（B0–B6 / R1–R8）+ 候选板
  · SHA256SUMS.txt + MANIFEST.json（含每个文件的哈希、字节数、时间戳）
  · README.md（创作链、时间线、留痕说明）

留痕目的：为「美术作品完成时点与权属」提供可核验的公开证据包；
不等同于著作权登记或商标注册，正式维权以时间戳 / 登记证书与法院认定为准。
"""
from __future__ import annotations

import hashlib
import json
import shutil
import subprocess
from datetime import datetime, timezone, timedelta
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / "docs/design/icon-v2/G-yeShi/bird"
OUT = ROOT / "docs/_probe/icon-evidence-2026-12-26"
INKSCAPE = Path(r"D:\scoop\apps\inkscape\current\bin\inkscape.exe")

TZ = timezone(timedelta(hours=8))
CODES = ("V14", "V15", "V16", "V17")


def sha256(p: Path) -> str:
    h = hashlib.sha256()
    with p.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def render(svg: Path, png: Path, size: int = 512) -> None:
    r = subprocess.run([str(INKSCAPE), str(svg), "--export-type=png",
                        f"--export-filename={png}", f"--export-width={size}",
                        f"--export-height={size}"], capture_output=True, text=True, timeout=180)
    if r.returncode != 0 or not png.exists():
        raise SystemExit(f"Inkscape 失败 {svg}\n{r.stdout}\n{r.stderr}")


def main() -> int:
    if not INKSCAPE.exists():
        raise SystemExit(f"找不到 Inkscape: {INKSCAPE}")
    if OUT.exists():
        shutil.rmtree(OUT)
    (OUT / "final").mkdir(parents=True)
    (OUT / "process").mkdir(parents=True)

    # 终稿 SVG + PNG
    for code in CODES:
        for suffix in ("", "-fg", "-mono", "-adaptive-circle"):
            src = SRC / "final" / f"{code}{suffix}.svg"
            if not src.exists():
                raise SystemExit(f"缺少 {src}")
            shutil.copyfile(src, OUT / "final" / src.name)
        render(SRC / "final" / f"{code}.svg", OUT / "final" / f"{code}.png", 512)
    shutil.copyfile(SRC / "final" / "manifest.json", OUT / "final" / "manifest.json")

    # 迭代过程（证明创作链，非一夕拼凑）
    for p in sorted(SRC.glob("*.svg")):
        shutil.copyfile(p, OUT / "process" / p.name)
    for name in ("candidates.png", "refine.png", "README.md"):
        shutil.copyfile(SRC / name, OUT / "process" / name)

    # 生成所有文件的哈希清单（按路径排序）
    files = sorted((p for p in OUT.rglob("*") if p.is_file() and p.name != "SHA256SUMS.txt"),
                   key=lambda p: p.relative_to(OUT).as_posix())
    lines = [f"{sha256(p)}  {p.relative_to(OUT).as_posix()}  ({p.stat().st_size} B)" for p in files]
    (OUT / "SHA256SUMS.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")

    now = datetime.now(TZ).isoformat(timespec="seconds")
    manifest = {
        "title": "青途 EnRoute · 叶饰·鸟形启动图标",
        "author": "Starzzb",
        "evidence_bundle_created_at": now,
        "shape_lock": {
            "description": "四片叶构成向左上飞的小鸟，左一片叶（头）点真镂空眼睛",
            "tilt_deg": 6.0,
            "eye_center": [131.0, 247.0],
            "eye_radius": 10.0,
            "eye_margin_px": 4.8,
            "max_radius_px": 166.01,
            "safe_radius_px": 168.0,
            "curve": "全部三次贝塞尔 C，无 A 正圆弧 / 矩形 / 等宽描边；负空间真镂空",
        },
        "schemes": json.loads((SRC / "final" / "manifest.json").read_text(encoding="utf-8"))["schemes"],
        "file_count": len(files),
        "sha256_of_sums": sha256(OUT / "SHA256SUMS.txt"),
        "note": "本包为公开留痕证据，不等同于著作权登记或商标注册。",
    }
    (OUT / "MANIFEST.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n",
                                       encoding="utf-8")

    readme = f"""# 青途 EnRoute · 叶饰·鸟形 · 公开留痕包

- 作者：Starzzb
- 留痕包生成时间：{now}（Asia/Hong_Kong）
- 设计来源：参考图角色头部「类叶子装饰」抽象 + 用户提出「四片叶可近似读作向左上飞行的小鸟，在左边第一片叶点眼睛」，见 `docs/_probe/refs/` 与 `docs/design/icon-v2/G-yeShi/bird/README.md`。
- 形状锁定：整体倾 6°，眼心 (131,247)、眼径 10（眼余量 4.8px，真镂空），最大半径 166.01px（Android 自适应安全半径 168）。
- 终稿四套配色：V14 苍绿月白 / V15 暖纸竹青 / V16 暖纸墨紫·陶土红首 / V17 松针暖纸·陶土红首。
- 创作链：`process/` 收录 B0–B6 与 R1–R8 共 15 份迭代 SVG 及两张候选板；`final/` 收录四套终稿 SVG、512 PNG 与 `manifest.json`。
- 完整性：`SHA256SUMS.txt` 含全部 {len(files)} 个文件的 SHA-256 与字节数；`MANIFEST.json` 含机器可读元数据。

## 说明

本包用于在公开平台（GitHub）记录「该图形在某时点已由本账号公开」，可作为创作在先的辅助证据；
**不等同于国家著作权登记或商标注册**。若需更强证据力，可在公开前另做可信时间戳
（https://ipr.tsa.cn/ ，支持脱敏哈希认证）或作品著作权登记。

注意：GitHub 提交与 Release 的时间戳由 GitHub 服务器记录、且改动任一字节哈希即改变，
可作为「who / when」的辅助证据；但公开同时会把图样暴露给潜在抢注者，
且提交历史与公开内容本身不会自动完成商标注册或司法意义上的权属认定。

所有图形均为原创矢量绘制，未复制任何在先商标；公开前已做初步近似检索，见
`docs/_probe/trademark-similarity-bird-2026-12-26.md`。
"""
    (OUT / "README.md").write_text(readme, encoding="utf-8")
    print(f"[OK] {OUT}  ({len(files)} files)")
    print(f"[OK] SHA256SUMS: {sha256(OUT / 'SHA256SUMS.txt')}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
