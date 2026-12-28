#!/usr/bin/env python3
"""公开遥测源码契约测试（直接 `python server/telemetry/test_public_no_cold.py` 可跑，不进私有目录）。

锁死 Phase 1 清退成果：公开遥测不含冷文件转发 / 学号信封头处理 / 冷文件管理查询；
公开接口只处理匿名白名单事件。
"""
from __future__ import annotations

import importlib.util
import json
import pathlib
import tempfile
import unittest

HERE = pathlib.Path(__file__).resolve().parent
SRC = (HERE / "server.py").read_text(encoding="utf-8")


class PublicTelemetryCleanTest(unittest.TestCase):
    def test_source_has_no_cold_users_backlink(self):
        for forbidden in (
            "_relay_telemetry_to_cold_users",
            "X-Enroute-Id",
            "X-Enroute-User",
            "COLD_USERS_URL",
            "cold_users",
            "127.0.0.1:7875",
            "/cold/local/",
            "ingest-telemetry",
        ):
            self.assertNotIn(forbidden, SRC, f"公开遥测源码禁止包含冷文件暗链：{forbidden}")

    def test_clean_line_strips_unknown_fields_and_keeps_public_schema(self):
        spec = importlib.util.spec_from_file_location("public_telemetry", HERE / "server.py")
        mod = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(mod)
        sample = {
            "v": 1, "e": "app.start", "t": 1798600000000, "i": "0123456789abcdef",
            "p": {"ver": "0.32.0+m69"},
            "sid": "2024000000", "extra_private": "should_drop",
        }
        cleaned = mod.clean_line(json.dumps(sample, ensure_ascii=False))
        self.assertIsNotNone(cleaned)
        self.assertNotIn("sid", cleaned)
        self.assertNotIn("extra_private", cleaned)
        self.assertEqual(cleaned.get("e"), "app.start")


if __name__ == "__main__":
    unittest.main()
