"""Server-reported execution steps: real-event trace, whitelist, compatibility.

All portal/CAS interactions here are scripted in-process fakes.  No real
account, token, captcha or portal write is involved.
"""

from __future__ import annotations

import copy
import json
import threading
import unittest

from helpers import (
    FakePortal,
    Harness,
    make_create_body,
    make_secret,
    seat,
)
from portal import (
    PortalApiError,
    PortalEnvelope,
    PortalFormatError,
    PortalHttpError,
    PortalNetworkError,
)
from relogin import ReloginCoordinator, ReloginSession
from scheduler import (
    MAX_STEPS,
    STEP_CAPTCHA,
    STEP_PLAN,
    STEP_RULE,
    STEP_SEAT_LIST,
    STEP_SESSION,
    STEP_SUBMIT,
    STEP_TIPS,
    STEP_WAIT,
    SeatScheduler,
    _append_step,
)

DAY_MS = 24 * 60 * 60 * 1000
JOB_ID = "job-00000001"
SECRET = make_secret(0x5A)
CREDS = {"enabled": True, "username": "fixture-user", "password": "fixture-pass-not-real"}

ALLOWED_STEPS = {
    STEP_PLAN,
    STEP_WAIT,
    STEP_SESSION,
    STEP_SEAT_LIST,
    STEP_RULE,
    STEP_TIPS,
    STEP_CAPTCHA,
    STEP_SUBMIT,
}
ALLOWED_STATUSES = {"pending", "running", "ok", "failed", "skipped", "uncertain"}
ALLOWED_KEYS = {"seq", "step", "status", "seatId", "at", "detail"}


def ok_list(*seats: int) -> PortalEnvelope:
    return PortalEnvelope(0, "", [seat(dev_id) for dev_id in (seats or (101,))])


class StepsHarnessMixin:
    def make_harness(self, **kwargs) -> Harness:
        h = Harness(**kwargs)
        self.addCleanup(h.cleanup)
        return h

    @staticmethod
    def create(h: Harness, **overrides) -> dict:
        overrides.setdefault("job_id", JOB_ID)
        overrides.setdefault("secret", SECRET)
        return h.create(**overrides)

    @staticmethod
    def trace(job: dict) -> list[tuple]:
        return [
            (s["step"], s["status"], s.get("detail"), s.get("seatId"))
            for s in job["steps"]
        ]


SUCCESS_TRACE = [
    ("plan", "ok", "scheduled", None),
    ("wait", "ok", "due", None),
    ("session", "ok", "verified", None),
    ("seat_list", "ok", "loaded", None),
    ("rule", "ok", None, 101),
    ("tips", "ok", None, 101),
    ("captcha", "ok", "recognized", 101),
    ("submit", "ok", "accepted", 101),
]


class StepTraceTests(StepsHarnessMixin, unittest.TestCase):
    def setUp(self):
        self.h = self.make_harness()
        self.addCleanup(self.h.cleanup)

    def job(self) -> dict:
        return self.h.status(JOB_ID, SECRET)["job"]

    def test_success_trace_is_ordered_complete_and_survives_restart(self):
        self.create(self.h, candidates=[101], memo="靠窗", test_name="私有标题")
        initial = self.job()
        self.assertEqual(
            self.trace(initial),
            [("plan", "ok", "scheduled", None), ("wait", "pending", "scheduled", None)],
        )
        self.assertEqual(self.h.scheduler.run_due_once(), [JOB_ID])
        job = self.job()
        self.assertEqual(job["state"], "success")
        self.assertEqual(self.trace(job), SUCCESS_TRACE)
        self.assertEqual([s["seq"] for s in job["steps"]], list(range(1, len(job["steps"]) + 1)))
        for entry in job["steps"]:
            self.assertTrue(set(entry) <= ALLOWED_KEYS, entry)
            self.assertIn(entry["step"], ALLOWED_STEPS)
            self.assertIn(entry["status"], ALLOWED_STATUSES)
            self.assertIsInstance(entry["at"], int)
        for entry in job["steps"]:
            if entry["step"] in {"rule", "tips", "captcha", "submit"}:
                self.assertEqual(entry["seatId"], 101)
        dumped = json.dumps(job, ensure_ascii=False)
        for forbidden in [
            "fixture-token-not-real",
            SECRET,
            "ABCD",
            "靠窗",
            "私有标题",
            "fixture-pass",
            "fixture-user",
            "password",
            "username",
            "relogin",
        ]:
            self.assertNotIn(forbidden, dumped)

        stored = self.h.store.load(JOB_ID)
        self.assertEqual(stored["steps"], job["steps"])
        for key in ("token", "relogin", "accNo"):
            self.assertNotIn(key, stored)
        restarted = SeatScheduler(
            self.h.store, self.h.portal, ocr=self.h.portal.recognize, now_ms=self.h.clock
        )
        after_restart = restarted.status(
            {"ts": self.h.clock.now, "jobId": JOB_ID, "jobSecret": SECRET},
            now_ms=self.h.clock.now,
        )["job"]
        self.assertEqual(after_restart["steps"], job["steps"])

    def test_rule_skips_and_tips_refusal_switch_to_next_candidate(self):
        self.h.portal.list_env = PortalEnvelope(
            0,
            "",
            [
                seat(101, status="disabled"),
                seat(102, onlyView=True),
                {"devId": 106, "status": "available"},
                seat(103),
                seat(104),
            ],
        )
        self.h.portal.tips_script = [PortalEnvelope(1, "rules not met"), PortalEnvelope(0, "")]
        self.create(self.h, candidates=[101, 102, 106, 103, 105, 104])
        self.assertEqual(self.h.scheduler.run_due_once(), [JOB_ID])
        job = self.job()
        self.assertEqual(job["state"], "success")
        self.assertEqual(job["currentIndex"], 5)
        trace = self.trace(job)
        self.assertEqual(trace[:4], SUCCESS_TRACE[:4])
        self.assertEqual(
            trace[4:],
            [
                ("rule", "skipped", "unavailable", 101),
                ("rule", "skipped", "only_view", 102),
                ("rule", "skipped", "no_rule", 106),
                ("rule", "ok", None, 103),
                ("tips", "failed", "rule_refused", 103),
                ("rule", "skipped", "seat_missing", 105),
                ("rule", "ok", None, 104),
                ("tips", "ok", None, 104),
                ("captcha", "ok", "recognized", 104),
                ("submit", "ok", "accepted", 104),
            ],
        )
        self.assertEqual([c["devId"] for c in self.h.portal.tips_calls], [103, 104])
        self.assertEqual([c["devId"] for c in self.h.portal.submit_calls], [104])
        # Legacy attempts keep their old shape and outcomes.
        self.assertEqual(
            job["attempts"],
            [
                {"seatId": 101, "stage": "rule", "outcome": "rule_refused"},
                {"seatId": 102, "stage": "rule", "outcome": "rule_refused"},
                {"seatId": 106, "stage": "rule", "outcome": "rule_refused"},
                {"seatId": 103, "stage": "tips", "outcome": "rule_refused"},
                {"seatId": 105, "stage": "rule", "outcome": "rule_refused"},
                {"seatId": 104, "stage": "submit", "outcome": "accepted"},
            ],
        )

    def test_captcha_rejected_twice_then_accepted_tracks_every_attempt(self):
        self.create(self.h, candidates=[101])
        self.h.portal.submit_script = [
            PortalEnvelope(1, "验证码错误"),
            PortalEnvelope(1, "验证码不正确"),
            PortalEnvelope(0, "ok"),
        ]
        self.assertEqual(self.h.scheduler.run_due_once(), [JOB_ID])
        job = self.job()
        self.assertEqual(job["state"], "success")
        self.assertEqual(len(self.h.portal.submit_calls), 3)
        self.assertEqual(len(self.h.portal.fetch_calls), 3)
        expected = list(SUCCESS_TRACE[:6])
        for _ in range(2):
            expected.append(("captcha", "failed", "rejected", 101))
            expected.append(("submit", "failed", "rejected", 101))
        expected.append(("captcha", "ok", "recognized", 101))
        expected.append(("submit", "ok", "accepted", 101))
        self.assertEqual(self.trace(job), expected)
        self.assertEqual(
            job["attempts"],
            [
                {"seatId": 101, "stage": "captcha", "outcome": "captcha_tried"},
                {"seatId": 101, "stage": "captcha", "outcome": "captcha_tried"},
                {"seatId": 101, "stage": "submit", "outcome": "accepted"},
            ],
        )

    def test_all_candidates_captcha_rejected_is_exhausted_without_success(self):
        self.create(self.h, candidates=[101, 102])
        self.h.portal.submit_script = [PortalEnvelope(1, "验证码错误") for _ in range(10)]
        self.assertEqual(self.h.scheduler.run_due_once(), [JOB_ID])
        job = self.job()
        self.assertEqual(job["state"], "exhausted")
        self.assertEqual(job["currentIndex"], 2)
        self.assertEqual(len(self.h.portal.submit_calls), 6)
        self.assertEqual(len(self.h.portal.fetch_calls), 6)
        expected = list(SUCCESS_TRACE[:4])
        for seat_id in (101, 102):
            expected.append(("rule", "ok", None, seat_id))
            expected.append(("tips", "ok", None, seat_id))
            for _ in range(3):
                expected.append(("captcha", "failed", "rejected", seat_id))
                expected.append(("submit", "failed", "rejected", seat_id))
        self.assertEqual(self.trace(job), expected)
        self.assertNotIn("ok", [s["status"] for s in job["steps"] if s["step"] == "submit"])
        self.assertNotIn("success", job["message"])
        self.assertEqual(job["message"], "候选座位均已尝试")

    def test_session_expired_without_relogin_marks_session_and_stage_failed(self):
        self.h.portal.list_script = [PortalEnvelope(300, "fixture login expired")]
        self.create(self.h, candidates=[101])
        self.assertEqual(self.h.scheduler.run_due_once(), [JOB_ID])
        job = self.job()
        self.assertEqual(job["state"], "session_expired")
        self.assertEqual(job["message"], "门户会话已失效，请重新登录 App")
        self.assertEqual(self.h.portal.submit_calls, [])
        self.assertEqual(
            self.trace(job),
            [
                ("plan", "ok", "scheduled", None),
                ("wait", "ok", "due", None),
                ("session", "failed", "session_expired", None),
                ("seat_list", "failed", "session_expired", None),
            ],
        )

    def test_uncertain_submit_is_recorded_uncertain_and_never_retried_or_overwritten(self):
        self.create(self.h, candidates=[101])
        self.h.portal.submit_script = [PortalNetworkError("fixture-timeout")]
        self.assertEqual(self.h.scheduler.run_due_once(), [JOB_ID])
        job = self.job()
        self.assertEqual(job["state"], "uncertain")
        self.assertEqual(
            self.trace(job),
            list(SUCCESS_TRACE[:7]) + [("submit", "uncertain", "network_uncertain", 101)],
        )
        self.assertNotIn("success", job["message"])
        snapshot = copy.deepcopy(job["steps"])
        self.assertEqual(self.h.scheduler.run_due_once(self.h.clock.now + 60_000), [])
        self.assertEqual(len(self.h.portal.submit_calls), 1)
        canceled = self.h.scheduler.cancel(
            {"ts": self.h.clock.now, "jobId": JOB_ID, "jobSecret": SECRET},
            now_ms=self.h.clock.now,
        )["job"]
        self.assertEqual(canceled["state"], "uncertain")
        self.assertEqual(canceled["steps"], snapshot)
        self.assertEqual(self.h.scheduler.recover(self.h.clock.now + 60_000), {})
        restarted = SeatScheduler(
            self.h.store, self.h.portal, ocr=self.h.portal.recognize, now_ms=self.h.clock
        )
        after = restarted.status(
            {"ts": self.h.clock.now, "jobId": JOB_ID, "jobSecret": SECRET},
            now_ms=self.h.clock.now,
        )["job"]
        self.assertEqual(after["state"], "uncertain")
        self.assertEqual(after["steps"], snapshot)

    def test_each_uncertain_submit_failure_kind_is_marked_uncertain(self):
        for failure in (
            PortalNetworkError("timeout fixture"),
            PortalHttpError(502),
            PortalFormatError("bad response"),
        ):
            with self.subTest(failure=type(failure).__name__):
                h = self.make_harness()
                h.portal.submit_script = [failure]
                self.create(h, job_id=JOB_ID, candidates=[101])
                self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
                job = h.status(JOB_ID, SECRET)["job"]
                self.assertEqual(job["state"], "uncertain")
                self.assertEqual(
                    self.trace(job)[-1], ("submit", "uncertain", "network_uncertain", 101)
                )
                self.assertEqual(
                    [s["status"] for s in job["steps"] if s["step"] == "submit"],
                    ["uncertain"],
                )

    def test_read_failures_report_failed_stage_without_success_or_submit(self):
        self.create(self.h, candidates=[101])
        # Persistent transport failure: one transient error now recovers inside
        # the bounded read-retry budget, so keep failing to reach the terminal
        # error stage this trace test verifies.
        self.h.portal.list_env = PortalNetworkError("offline")
        self.assertEqual(self.h.scheduler.run_due_once(), [JOB_ID])
        job = self.job()
        self.assertEqual(job["state"], "error")
        self.assertEqual(
            self.trace(job),
            [
                ("plan", "ok", "scheduled", None),
                ("wait", "ok", "due", None),
                ("session", "failed", "inconclusive", None),
                ("seat_list", "failed", "network_error", None),
            ],
        )
        self.assertEqual(self.h.portal.submit_calls, [])
        self.assertNotIn("ok", [s["status"] for s in job["steps"] if s["step"] == "submit"])

    def test_parse_failure_marks_seat_list_failed_but_session_was_verified(self):
        self.create(self.h, candidates=[101])
        self.h.portal.list_env = PortalEnvelope(0, "ok", {"unknownWrapper": []})
        self.assertEqual(self.h.scheduler.run_due_once(), [JOB_ID])
        job = self.job()
        self.assertEqual(job["state"], "error")
        self.assertEqual(
            self.trace(job),
            [
                ("plan", "ok", "scheduled", None),
                ("wait", "ok", "due", None),
                ("session", "ok", "verified", None),
                ("seat_list", "failed", "bad_response", None),
            ],
        )

    def test_unnamed_or_unreadable_captcha_is_failed_after_captcha_running(self):
        for label, arrange, detail in [
            ("ocr", lambda p: setattr(p, "ocr_script", [None]), "ocr_failed"),
            ("fetch", lambda p: setattr(p, "captcha_script", [PortalApiError(1, "busy")]), "fetch_failed"),
        ]:
            with self.subTest(label=label):
                h = self.make_harness()
                arrange(h.portal)
                self.create(h, job_id=JOB_ID, candidates=[101])
                self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
                job = h.status(JOB_ID, SECRET)["job"]
                self.assertEqual(job["state"], "error")
                self.assertEqual(h.portal.submit_calls, [])
                self.assertEqual(
                    self.trace(job)[-1], ("captcha", "failed", detail, 101)
                )

    def test_cancel_scheduled_marks_wait_skipped_canceled(self):
        self.create(self.h, run_at=self.h.clock.now + 30_000)
        canceled = self.h.scheduler.cancel(
            {"ts": self.h.clock.now, "jobId": JOB_ID, "jobSecret": SECRET},
            now_ms=self.h.clock.now,
        )["job"]
        self.assertEqual(canceled["state"], "canceled")
        self.assertEqual(
            [(s["step"], s["status"], s.get("detail")) for s in canceled["steps"]],
            [("plan", "ok", "scheduled"), ("wait", "skipped", "canceled")],
        )
        self.assertEqual(self.h.portal.list_calls, [])

    def test_cancel_while_seat_list_inflight_settles_open_steps_as_skipped(self):
        self.create(self.h, candidates=[101])
        entered, release = threading.Event(), threading.Event()

        def hook():
            entered.set()
            release.wait(3)

        self.h.portal.list_hook = hook
        errors = []

        def worker():
            try:
                self.h.scheduler.run_due_once(self.h.clock.now)
            except Exception as exc:  # pragma: no cover - diagnostic only
                errors.append(exc)

        thread = threading.Thread(target=worker)
        thread.start()
        try:
            self.assertTrue(entered.wait(3))
            result = self.h.scheduler.cancel(
                {"ts": self.h.clock.now + 100, "jobId": JOB_ID, "jobSecret": SECRET},
                now_ms=self.h.clock.now + 100,
            )["job"]
            self.assertEqual(result["state"], "canceled")
            self.assertEqual(
                [(s["step"], s["status"], s.get("detail")) for s in result["steps"]],
                [
                    ("plan", "ok", "scheduled"),
                    ("wait", "ok", "due"),
                    ("session", "skipped", "canceled"),
                    ("seat_list", "skipped", "canceled"),
                ],
            )
        finally:
            release.set()
            thread.join(4)
        self.assertFalse(thread.is_alive())
        self.assertEqual(errors, [])
        self.assertEqual(self.h.portal.submit_calls, [])
        self.assertEqual(self.h.portal.tips_calls, [])
        final = self.job()
        self.assertEqual(final["state"], "canceled")
        self.assertEqual(
            [(s["step"], s["status"], s.get("detail")) for s in final["steps"]],
            [
                ("plan", "ok", "scheduled"),
                ("wait", "ok", "due"),
                ("session", "skipped", "canceled"),
                ("seat_list", "skipped", "canceled"),
            ],
        )


class ReloginStepTests(StepsHarnessMixin, unittest.TestCase):
    def relogin_harness(self, login):
        coordinator = ReloginCoordinator(login, ttl_seconds=120.0)
        return self.make_harness(relogin=coordinator)

    def test_list_code300_relogin_reports_refresh_pending_then_ok_and_recovers(self):
        calls = []

        def login(username, password):
            calls.append((username, password))
            return ReloginSession("fresh-token-1")

        h = self.relogin_harness(login)
        h.portal.list_script = [PortalEnvelope(300, "fixture expired"), ok_list(101)]
        self.create(h, candidates=[101], token="old-token", relogin=CREDS)
        self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
        self.assertEqual(calls, [("fixture-user", "fixture-pass-not-real")])
        self.assertEqual([c["token"] for c in h.portal.list_calls], ["old-token", "fresh-token-1"])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "success")
        self.assertEqual(
            self.trace(job),
            [
                ("plan", "ok", "scheduled", None),
                ("wait", "ok", "due", None),
                ("session", "failed", "session_expired", None),
                ("seat_list", "failed", "session_expired", None),
                ("session", "ok", "refreshed", None),
                ("seat_list", "ok", "loaded", None),
                ("rule", "ok", None, 101),
                ("tips", "ok", None, 101),
                ("captcha", "ok", "recognized", 101),
                ("submit", "ok", "accepted", 101),
            ],
        )
        stored = h.store.load(JOB_ID)
        for key in ("token", "relogin", "accNo"):
            self.assertNotIn(key, stored)
        dumped = json.dumps(job, ensure_ascii=False)
        for forbidden in [
            "old-token",
            "fresh-token-1",
            CREDS["username"],
            CREDS["password"],
            "relogin",
            "token",
            "password",
            "username",
        ]:
            self.assertNotIn(forbidden, dumped)

    def test_same_token_relogin_failure_marks_session_refresh_failed(self):
        h = self.relogin_harness(lambda username, password: ReloginSession("old-token"))
        h.portal.list_script = [PortalEnvelope(300, "fixture expired"), ok_list(101)]
        self.create(h, candidates=[101], token="old-token", relogin=CREDS)
        self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "session_expired")
        self.assertEqual(job["message"], "门户会话已失效，自动续登未成功")
        self.assertEqual(
            self.trace(job),
            [
                ("plan", "ok", "scheduled", None),
                ("wait", "ok", "due", None),
                ("session", "failed", "session_expired", None),
                ("seat_list", "failed", "session_expired", None),
                ("session", "failed", "refresh_failed", None),
            ],
        )
        self.assertEqual(len(h.portal.list_calls), 1)
        self.assertEqual(h.portal.submit_calls, [])
        for status in ("pending", "running"):
            self.assertNotIn(status, [s["status"] for s in job["steps"]])
        stored = h.store.load(JOB_ID)
        for key in ("token", "relogin", "accNo"):
            self.assertNotIn(key, stored)

    def test_login_exception_marks_session_refresh_failed_and_scrubs_secrets(self):
        def login(username, password):
            raise RuntimeError("fixture-secret-login-detail")

        h = self.relogin_harness(login)
        h.portal.list_script = [PortalEnvelope(300, "fixture expired")]
        self.create(h, candidates=[101], token="old-token", relogin=CREDS)
        self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "session_expired")
        self.assertEqual(job["message"], "门户会话已失效，自动续登未成功")
        self.assertEqual(self.trace(job)[-1], ("session", "failed", "refresh_failed", None))
        dumped = json.dumps(job, ensure_ascii=False)
        for forbidden in [
            "old-token",
            "fixture-secret-login-detail",
            CREDS["username"],
            CREDS["password"],
            "relogin",
            "token",
            "password",
            "username",
        ]:
            self.assertNotIn(forbidden, dumped)

    def test_relogin_budget_exhaustion_marks_refresh_failed_without_login(self):
        calls = []

        def login(username, password):  # pragma: no cover - must not be called
            calls.append(1)
            return ReloginSession("fresh-token-1")

        h = self.relogin_harness(login)
        h.portal.list_script = [PortalEnvelope(300, "fixture expired")]
        self.create(h, candidates=[101], token="old-token", relogin=CREDS)
        record = h.store.load(JOB_ID)
        record["reloginAttempts"] = 3
        h.store.save(JOB_ID, record)
        self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
        self.assertEqual(calls, [])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "session_expired")
        self.assertEqual(job["message"], "门户会话已失效，自动续登未成功")
        self.assertEqual(
            self.trace(job),
            [
                ("plan", "ok", "scheduled", None),
                ("wait", "ok", "due", None),
                ("session", "failed", "session_expired", None),
                ("seat_list", "failed", "session_expired", None),
                ("session", "failed", "refresh_failed", None),
            ],
        )
        self.assertEqual(len(h.portal.list_calls), 1)
        stored = h.store.load(JOB_ID)
        for key in ("token", "relogin", "accNo"):
            self.assertNotIn(key, stored)

    def test_submit_code300_reports_expiry_refresh_and_fresh_captcha_then_accept(self):
        h = self.relogin_harness(lambda username, password: ReloginSession("fresh-token-1"))
        h.portal.submit_script = [PortalEnvelope(300, "fixture expired"), PortalEnvelope(0, "ok")]
        self.create(h, candidates=[101], token="old-token", relogin=CREDS)
        self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
        self.assertEqual([c["token"] for c in h.portal.submit_calls], ["old-token", "fresh-token-1"])
        self.assertEqual([c["token"] for c in h.portal.fetch_calls], ["old-token", "fresh-token-1"])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "success")
        self.assertEqual(
            self.trace(job),
            [
                ("plan", "ok", "scheduled", None),
                ("wait", "ok", "due", None),
                ("session", "ok", "verified", None),
                ("seat_list", "ok", "loaded", None),
                ("rule", "ok", None, 101),
                ("tips", "ok", None, 101),
                ("captcha", "ok", "recognized", 101),
                ("submit", "failed", "session_expired", 101),
                ("session", "ok", "refreshed", None),
                ("captcha", "ok", "recognized", 101),
                ("submit", "ok", "accepted", 101),
            ],
        )
        stored = h.store.load(JOB_ID)
        for key in ("token", "relogin", "accNo"):
            self.assertNotIn(key, stored)

    def test_tips_code300_reports_failed_tips_then_refresh_and_retry(self):
        h = self.relogin_harness(lambda username, password: ReloginSession("fresh-token-1"))
        h.portal.tips_script = [PortalEnvelope(300, "fixture expired"), PortalEnvelope(0, "")]
        self.create(h, candidates=[101], token="old-token", relogin=CREDS)
        self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "success")
        trace = self.trace(job)
        self.assertEqual(trace[:4], SUCCESS_TRACE[:4])
        self.assertEqual(
            trace[4:],
            [
                ("rule", "ok", None, 101),
                ("tips", "failed", "session_expired", 101),
                ("session", "ok", "refreshed", None),
                ("tips", "ok", None, 101),
                ("captcha", "ok", "recognized", 101),
                ("submit", "ok", "accepted", 101),
            ],
        )
        self.assertEqual([c["token"] for c in h.portal.tips_calls], ["old-token", "fresh-token-1"])


class StepViewAndLegacyTests(StepsHarnessMixin, unittest.TestCase):
    def setUp(self):
        self.h = self.make_harness()
        self.addCleanup(self.h.cleanup)

    def job(self) -> dict:
        return self.h.status(JOB_ID, SECRET)["job"]

    def test_status_view_filters_unknown_steps_and_unsafe_fields(self):
        self.create(self.h)
        record = self.h.store.load(JOB_ID)
        record["steps"] = [
            {"seq": 99, "step": "plan", "status": "ok", "at": self.h.clock.now, "detail": "scheduled"},
            {"step": "evil", "status": "ok"},
            {"step": "submit", "status": "bogus"},
            {"step": "rule", "status": "failed", "seatId": True, "at": "x", "detail": "portal raw secret message"},
            {"step": "captcha", "status": "failed", "seatId": -5, "at": self.h.clock.now + 1, "detail": "REJECTED"},
            {"step": "submit", "status": "ok", "seatId": 101, "at": self.h.clock.now + 5, "detail": "accepted", "extra": "raw portal text"},
            "not-a-dict",
            None,
            42,
        ]
        self.h.store.save(JOB_ID, record)
        job = self.job()
        self.assertEqual(
            job["steps"],
            [
                {"seq": 1, "step": "plan", "status": "ok", "at": self.h.clock.now, "detail": "scheduled"},
                {"seq": 2, "step": "rule", "status": "failed"},
                {"seq": 3, "step": "captcha", "status": "failed", "at": self.h.clock.now + 1},
                {
                    "seq": 4,
                    "step": "submit",
                    "status": "ok",
                    "seatId": 101,
                    "at": self.h.clock.now + 5,
                    "detail": "accepted",
                },
            ],
        )
        for entry in job["steps"]:
            self.assertTrue(set(entry) <= ALLOWED_KEYS)
        dumped = json.dumps(job, ensure_ascii=False)
        for forbidden in ["portal raw", "evil", "bogus", "REJECTED", "extra"]:
            self.assertNotIn(forbidden, dumped)

    def test_status_view_bounds_steps_length(self):
        self.create(self.h)
        record = self.h.store.load(JOB_ID)
        record["steps"] = [
            {"step": "tips", "status": "ok", "at": self.h.clock.now} for _ in range(MAX_STEPS + 50)
        ]
        self.h.store.save(JOB_ID, record)
        job = self.job()
        self.assertEqual(len(job["steps"]), MAX_STEPS)
        self.assertEqual([s["seq"] for s in job["steps"]], list(range(1, MAX_STEPS + 1)))
        for entry in job["steps"]:
            self.assertTrue(set(entry) <= ALLOWED_KEYS)

    def test_legacy_record_without_steps_derives_safe_trace_from_attempts(self):
        self.create(self.h)
        record = self.h.store.load(JOB_ID)
        record.pop("steps", None)
        record.update(
            {
                "state": "exhausted",
                "message": "候选座位均已尝试",
                "currentIndex": 4,
                "updatedAt": self.h.clock.now + 1_000,
                "attempts": [
                    {"seatId": 101, "stage": "rule", "outcome": "rule_refused"},
                    {"seatId": 102, "stage": "tips", "outcome": "rule_refused"},
                    {"seatId": 103, "stage": "captcha", "outcome": "captcha_tried"},
                    {"seatId": 104, "stage": "submit", "outcome": "network_uncertain"},
                    {"seatId": 105, "stage": "submit", "outcome": "accepted"},
                ],
            }
        )
        self.h.store.save(JOB_ID, record)
        job = self.job()
        self.assertEqual(job["state"], "exhausted")
        self.assertEqual(
            self.trace(job),
            [
                ("plan", "ok", "scheduled", None),
                ("wait", "ok", "due", None),
                ("rule", "failed", "rule_refused", 101),
                ("tips", "failed", "rule_refused", 102),
                ("captcha", "failed", "rejected", 103),
                ("submit", "failed", "rejected", 103),
                ("submit", "uncertain", "network_uncertain", 104),
                ("submit", "ok", "accepted", 105),
            ],
        )
        self.assertEqual([s["seq"] for s in job["steps"]], list(range(1, 9)))
        for entry in job["steps"]:
            self.assertTrue(set(entry) <= ALLOWED_KEYS)
            self.assertIn(entry["step"], ALLOWED_STEPS)
            if entry["step"] in {"rule", "tips", "captcha", "submit"}:
                # No per-attempt timestamp is invented for legacy attempts.
                self.assertNotIn("at", entry)

        # A legacy session_expired record with the relogin-failed message.
        record["state"] = "session_expired"
        record["message"] = "门户会话已失效，自动续登未成功"
        record["attempts"] = []
        record.pop("steps", None)
        self.h.store.save(JOB_ID, record)
        job = self.job()
        self.assertEqual(job["steps"][-1]["step"], "session")
        self.assertEqual(job["steps"][-1]["status"], "failed")
        self.assertEqual(job["steps"][-1]["detail"], "refresh_failed")

        # Missing steps + uncertain state still derives an uncertain submit.
        record["state"] = "uncertain"
        record["message"] = "提交结果未知，请到门户核实，不会自动重试"
        record["attempts"] = []
        record.pop("steps", None)
        self.h.store.save(JOB_ID, record)
        job = self.job()
        self.assertEqual(self.trace(job)[-1], ("submit", "uncertain", "network_uncertain", None))

    def test_corrupt_non_list_steps_falls_back_to_derivation(self):
        self.create(self.h)
        record = self.h.store.load(JOB_ID)
        record.update(
            {
                "state": "success",
                "message": "预约成功",
                "attempts": [{"seatId": 101, "stage": "submit", "outcome": "accepted"}],
                "steps": "corrupt-not-a-list",
            }
        )
        self.h.store.save(JOB_ID, record)
        job = self.job()
        self.assertEqual(job["state"], "success")
        self.assertEqual(
            self.trace(job),
            [
                ("plan", "ok", "scheduled", None),
                ("wait", "ok", "due", None),
                ("submit", "ok", "accepted", 101),
            ],
        )

    def test_legacy_scheduled_record_without_steps_runs_and_persists_new_steps(self):
        self.create(self.h, candidates=[101])
        record = self.h.store.load(JOB_ID)
        record.pop("steps", None)
        self.h.store.save(JOB_ID, record)
        before = self.job()
        self.assertEqual(
            self.trace(before),
            [("plan", "ok", "scheduled", None), ("wait", "pending", "scheduled", None)],
        )
        self.assertEqual(self.h.scheduler.run_due_once(), [JOB_ID])
        job = self.job()
        self.assertEqual(job["state"], "success")
        self.assertEqual(self.trace(job), SUCCESS_TRACE)
        stored = self.h.store.load(JOB_ID)
        self.assertIsInstance(stored["steps"], list)
        self.assertEqual(len(stored["steps"]), len(SUCCESS_TRACE))

    def test_legacy_running_idle_record_is_requeued_with_real_step_trace(self):
        self.create(self.h, candidates=[101])
        record = self.h.store.load(JOB_ID)
        record.pop("steps", None)
        record.update({"state": "running", "phase": "idle", "message": "seeded"})
        self.h.store.save(JOB_ID, record)
        restarted = SeatScheduler(
            self.h.store, self.h.portal, ocr=self.h.portal.recognize, now_ms=self.h.clock
        )
        self.assertEqual(restarted.recover(self.h.clock.now), {JOB_ID: "scheduled"})
        recovered = self.h.store.load(JOB_ID)
        self.assertEqual(
            [(s["step"], s["status"], s.get("detail")) for s in recovered["steps"]],
            [
                ("plan", "ok", "scheduled"),
                ("wait", "ok", "due"),
                ("wait", "pending", "requeued"),
            ],
        )
        self.assertEqual(restarted.run_due_once(self.h.clock.now), [JOB_ID])
        job = self.job()
        self.assertEqual(job["state"], "success")
        self.assertEqual(
            self.trace(job),
            [
                ("plan", "ok", "scheduled", None),
                ("wait", "ok", "due", None),
                ("wait", "ok", "due", None),
                ("session", "ok", "verified", None),
                ("seat_list", "ok", "loaded", None),
                ("rule", "ok", None, 101),
                ("tips", "ok", None, 101),
                ("captcha", "ok", "recognized", 101),
                ("submit", "ok", "accepted", 101),
            ],
        )

    def test_recover_with_submitting_marker_marks_unfinished_submit_uncertain(self):
        self.create(self.h, candidates=[101])
        record = self.h.store.load(JOB_ID)
        record.update(
            {
                "state": "running",
                "phase": "submitting",
                "message": "正在提交预约",
                "updatedAt": self.h.clock.now,
                "steps": [
                    {"seq": 1, "step": "plan", "status": "ok", "at": self.h.clock.now, "detail": "scheduled"},
                    {"seq": 2, "step": "wait", "status": "ok", "at": self.h.clock.now, "detail": "due"},
                    {"seq": 3, "step": "session", "status": "ok", "at": self.h.clock.now, "detail": "verified"},
                    {"seq": 4, "step": "seat_list", "status": "ok", "at": self.h.clock.now, "detail": "loaded"},
                    {"seq": 5, "step": "rule", "status": "ok", "at": self.h.clock.now, "seatId": 101},
                    {"seq": 6, "step": "tips", "status": "ok", "at": self.h.clock.now, "seatId": 101},
                    {"seq": 7, "step": "captcha", "status": "ok", "at": self.h.clock.now, "seatId": 101, "detail": "recognized"},
                    {"seq": 8, "step": "submit", "status": "running", "at": self.h.clock.now, "seatId": 101},
                ],
            }
        )
        self.h.store.save(JOB_ID, record)
        restarted = SeatScheduler(
            self.h.store, self.h.portal, ocr=self.h.portal.recognize, now_ms=self.h.clock
        )
        self.assertEqual(restarted.recover(self.h.clock.now), {JOB_ID: "uncertain"})
        job = restarted.status(
            {"ts": self.h.clock.now, "jobId": JOB_ID, "jobSecret": SECRET},
            now_ms=self.h.clock.now,
        )["job"]
        self.assertEqual(job["state"], "uncertain")
        self.assertEqual(
            self.trace(job)[-1], ("submit", "uncertain", "network_uncertain", 101)
        )
        self.assertEqual(self.h.portal.submit_calls, [])
        self.assertEqual(self.h.portal.list_calls, [])

    def test_persisted_steps_are_bounded_by_eviction_and_status_caps_output(self):
        self.create(self.h)
        # Drive the internal append helper with a valid job under the lock to
        # prove persistence stays bounded even under pathological repetition.
        lock = self.h.scheduler._lock_for(JOB_ID)
        with lock:
            job = self.h.store.load(JOB_ID)
            for _ in range(MAX_STEPS + 25):
                self.assertIsNotNone(
                    _append_step(job, "tips", "ok", at=self.h.clock.now)
                )
            self.assertEqual(len(job["steps"]), MAX_STEPS)
            seqs = [s["seq"] for s in job["steps"]]
            self.assertEqual(seqs, sorted(seqs))
            self.assertEqual(len(set(seqs)), len(seqs))
            self.h.store.save(JOB_ID, job)
        view = self.job()
        self.assertEqual(len(view["steps"]), MAX_STEPS)
        self.assertEqual([s["seq"] for s in view["steps"]], list(range(1, MAX_STEPS + 1)))


if __name__ == "__main__":
    unittest.main()
