#!/usr/bin/env python3
"""Count JUnit XML results under the relative build output directory."""
import glob
import os
import xml.etree.ElementTree as ET

pattern = os.path.join("app", "build", "test-results", "testDebugUnitTest", "*.xml")
t = f = e = s = n = 0
for p in glob.glob(pattern):
    r = ET.parse(p).getroot()
    n += 1
    t += int(r.get("tests", 0))
    f += int(r.get("failures", 0))
    e += int(r.get("errors", 0))
    s += int(r.get("skipped", 0))
print(f"TOTAL {t} fail {f} err {e} skip {s} suites {n}")
