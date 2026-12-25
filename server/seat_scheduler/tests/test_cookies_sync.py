"""Tests for optional portal `cookies` upload and per-job session isolation."""
from __future__ import annotations

import sys
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

from helpers import Harness, make_create_body, make_secret, NOW_MS  # noqa: E402
from portal import HttpTransport, PortalClient  # noqa: E402
from scheduler import RequestError, SeatScheduler  # noqa: E402

JOB_ID = "job-00000001"


class PortalCookieSyncTests(unittest.TestCase):
    def setUp(self):
        self.h = Harness()
        self.addCleanup(self.h.cleanup)

    def test_cookies_accepted_and_erased_on_terminal(self):
        body = make_create_body(now=self.h.clock.now)
        body["cookies"] = "ic-cookie=abc123; Path=/; Domain=58.154.100.28; JSESSIONID=j1"
        res = self.h.scheduler.create(body, now_ms=self.h.clock.now)
        self.assertTrue(res["ok"])
        record = self.h.store.load(JOB_ID)
        # Only name=value pairs kept; Path=/ attribute dropped
        self.assertIn("ic-cookie=abc123", record["cookies"])
        self.assertNotIn("Path=/", record["cookies"])
        # Cookies never appear in status view
        st = self.h.status(JOB_ID, make_secret())["job"]
        self.assertNotIn("cookies", st)
        self.h.scheduler.cancel({"ts": self.h.clock.now, "jobId": JOB_ID, "jobSecret": make_secret()})
        after = self.h.store.load(JOB_ID)
        self.assertNotIn("cookies", after)
        self.assertNotIn("token", after)

    def test_bad_cookies_rejected(self):
        for bad in ["", "a=1\nX-Injected: 1", "ic-cookie=" + ("x" * 5000)]:
            body = make_create_body(now=self.h.clock.now)
            body["cookies"] = bad
            with self.assertRaises(RequestError):
                self.h.scheduler.create(body, now_ms=self.h.clock.now)

    def test_portal_for_job_builds_isolated_client_and_imports_cookie(self):
        import tempfile

        from store import EncryptedJobStore
        from helpers import MASTER_KEY

        tmp = tempfile.mkdtemp()
        self.addCleanup(lambda: __import__("shutil").rmtree(tmp, ignore_errors=True))
        store = EncryptedJobStore(tmp, MASTER_KEY)
        base_portal = PortalClient(transport=HttpTransport(), ocr=lambda b: "1234", min_request_interval=0)
        sch = SeatScheduler(
            store, base_portal, ocr=base_portal.ocr,
            portal_factory=lambda: PortalClient(transport=HttpTransport(), ocr=base_portal.ocr, min_request_interval=0),
        )
        job = {"cookies": "ic-cookie=session-value-42; Path=/"}
        c1 = sch._portal_for_job("job-a", job)
        c2 = sch._portal_for_job("job-b", {"cookies": "ic-cookie=other-account-99"})
        self.assertIsNot(c1, c2)
        self.assertIsNot(c1, base_portal)
        v1 = [c.value for c in c1.transport.cookie_jar if c.name == "ic-cookie"]
        v2 = [c.value for c in c2.transport.cookie_jar if c.name == "ic-cookie"]
        self.assertEqual(v1, ["session-value-42"])
        self.assertEqual(v2, ["other-account-99"])


if __name__ == "__main__":
    unittest.main()
