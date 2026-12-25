#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""下载 Robolectric 离线 android-all-instrumented jar 到仓库外目录，让本机 JVM UI 测试免联网运行。

默认目录 `O:/dev/tools/robolectric-deps`（与 app/build.gradle.kts 的 testOptions 自动检测路径一致）。
用法：python tools/release/setup_robolectric_offline.py [--dir O:/dev/tools/robolectric-deps]
"""
from __future__ import annotations

import argparse
import urllib.request
from pathlib import Path

BASE_URLS = [
    "https://maven.aliyun.com/repository/public/org/robolectric/android-all-instrumented",
    "https://repo.maven.apache.org/maven2/org/robolectric/android-all-instrumented",
]
ARTIFACTS = [
    # Robolectric 4.13 固定宿主框架 jar 版本（实测离线模式必须精确匹配此文件名，否则 LocalDependencyResolver 报 Path is not a file）
    "android-all-instrumented-14-robolectric-10818077-i6.jar",
    "android-all-instrumented-14-robolectric-10818077-i6.pom",
]


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--dir", default=r"O:/dev/tools/robolectric-deps")
    args = ap.parse_args()
    target_dir = Path(args.dir)
    target_dir.mkdir(parents=True, exist_ok=True)

    for name in ARTIFACTS:
        dst = target_dir / name
        if dst.exists() and (name.endswith(".pom") or dst.stat().st_size > 50_000_000):
            print(f"[SKIP] 已存在: {dst}")
            continue
        for base in BASE_URLS:
            ver_dir = name.rsplit("-", 1)[0] if name.endswith(".pom") else name
            # 更稳妥：按目录列表里的标准 maven 路径 org/robolectric/android-all-instrumented/<ver>/<file>
            version_dir = name[len("android-all-instrumented-"):-len(name.split("-")[-1]) - 1] if False else None
            # version 字符串固定为 14-robolectric-10818077-i6
            ver = "14-robolectric-10818077-i6"
            url = f"{base}/{ver}/{name}"
            try:
                print(f"[GET] {url} -> {dst}")
                urllib.request.urlretrieve(url, dst)
                break
            except Exception as e:
                print(f"[WARN] 下载失败，换镜像: {e}")
                if dst.exists():
                    dst.unlink()
        if not dst.exists():
            raise SystemExit(f"下载失败: {name}")
    print("[OK] Robolectric 离线环境就绪。运行 gradle :app:testDebugUnitTest --tests ... 即可全离线执行。")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
