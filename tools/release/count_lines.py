#!/usr/bin/env python3
"""Count Kotlin source files and lines under the relative app source directory."""
import os

root = os.path.join("app", "src", "main", "java")
n = t = 0
for r, _d, files in os.walk(root):
    for name in files:
        if name.endswith(".kt"):
            n += 1
            with open(os.path.join(r, name), encoding="utf-8", errors="replace") as fh:
                t += sum(1 for _ in fh)
print("files", n, "lines", t)
