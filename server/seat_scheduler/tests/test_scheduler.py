"""Scheduler state machine, validation, cancellation, recovery and retention."""

from __future__ import annotations

import copy
import hashlib
import json
import logging
import threading
import time
import unittest
import uuid

from helpers import (
    BEGIN_TIME,
    END_TIME,
    NOW_MS,
    TEST_DATE,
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
from scheduler import RequestError, SeatScheduler

DAY_MS = 24 * 60 * 60 * 1000
JOB_ID = "job-00000001"


class ValidationAndAuthTests(unittest.TestCase):
    def setUp(self):
        self.h = Harness()
        self.addCleanup(self.h.cleanup)

    def assert_rejected(self, body, code="invalid_plan", now=None):
        with self.assertRaises(RequestError) as ctx:
            self.h.scheduler.create(body, now_ms=self.h.clock.now if now is None else now)
        self.assertEqual(ctx.exception.code, code)
        self.assertEqual(self.h.store.list_job_ids(), [])

    def test_default_request_is_valid(self):
        result = self.h.create()
        self.assertEqual(result, {"ok": True, "job": {"id": JOB_ID, "state": "scheduled", "runAt": NOW_MS}})
        self.assertEqual(self.h.portal.list_calls, [])

    def test_plan_boundaries_and_types(self):
        cases = []
        base = make_create_body(now=NOW_MS)

        def add(mutator, code="invalid_plan"):
            body = copy.deepcopy(base)
            mutator(body)
            cases.append((body, code))

        add(lambda b: b.update(token=""), "invalid_request")
        add(lambda b: b.update(token="bad token with space"), "invalid_request")
        add(lambda b: b.update(token="x" * 4097), "invalid_request")
        add(lambda b: b.update(token="line\nbreak"), "invalid_request")
        add(lambda b: b.update(token=123), "invalid_request")
        add(lambda b: b.update(accNo=True), "invalid_request")
        add(lambda b: b.update(accNo=0), "invalid_request")
        add(lambda b: b.update(accNo="2024000000"), "invalid_request")
        add(lambda b: b.update(jobId="short"), "invalid_request")
        add(lambda b: b.update(jobId="bad/id/../escape"), "invalid_request")
        add(lambda b: b.update(jobId="job-" + "x" * 61), "invalid_request")
        add(lambda b: b.update(jobSecret="not-43"), "invalid_request")
        add(lambda b: b.update(extra=1), "invalid_request")
        add(lambda b: b.pop("jobId"), "invalid_request")
        add(lambda b: b.update(ts=True), "invalid_request")
        for key in ["candidateDevIds", "date", "beginTime", "endTime", "runAt"]:
            add(lambda b, key=key: b["plan"].pop(key))
        add(lambda b: b["plan"].update(extra=1))
        add(lambda b: b["plan"].update(roomId=True))
        add(lambda b: b["plan"].update(roomId=0))
        add(lambda b: b["plan"].update(date="2026122"))
        add(lambda b: b["plan"].update(date="20260230"))
        add(lambda b: b["plan"].update(beginTime="2026-12-22 08:00"))
        add(lambda b: b["plan"].update(beginTime="2026-12-22 8:00:00"))
        add(lambda b: b["plan"].update(endTime="2026-12-22 07:00:00"))
        add(lambda b: b["plan"].update(endTime=BEGIN_TIME))
        add(lambda b: b["plan"].update(endTime="2026-12-23 09:00:00"))
        add(lambda b: b["plan"].update(beginTime="2026-12-21 08:00:00", endTime="2026-12-21 09:00:00"))
        add(lambda b: b["plan"].update(runAt=NOW_MS - 1))
        add(lambda b: b["plan"].update(runAt=NOW_MS + 7 * DAY_MS + 1))
        add(lambda b: b["plan"].update(runAt=True))
        add(lambda b: b["plan"].update(runAt=float(NOW_MS)))
        add(lambda b: b["plan"].update(candidateDevIds=[]))
        add(lambda b: b["plan"].update(candidateDevIds=list(range(1, 14))))
        add(lambda b: b["plan"].update(candidateDevIds=[101, 101]))
        add(lambda b: b["plan"].update(candidateDevIds=[101, True]))
        add(lambda b: b["plan"].update(candidateDevIds=[101, "102"]))
        add(lambda b: b["plan"].update(candidateDevIds=[101, 0]))
        add(lambda b: b["plan"].update(candidateDevIds="101"))
        add(lambda b: b["plan"].update(memo="m" * 51))
        add(lambda b: b["plan"].update(memo="😀" * 26))  # 52 UTF-16 code units
        add(lambda b: b["plan"].update(memo="bad\nline"))
        add(lambda b: b["plan"].update(testName="t" * 101))
        add(lambda b: b["plan"].update(testName=1))
        add(lambda b: b["plan"].update(memo=None))
        for body, code in cases:
            with self.subTest(body={k: body.get(k) for k in ("token", "jobId")} if isinstance(body.get("token"), str) and len(body.get("token", "")) > 100 else body):
                self.assert_rejected(body, code)

    def test_valid_boundaries(self):
        self.h.create(candidates=list(range(1, 13)), memo="m" * 50, test_name="t" * 100, run_at=NOW_MS + 7 * DAY_MS)
        h2 = Harness()
        self.addCleanup(h2.cleanup)
        h2.create(job_id="different-job-2", candidates=[101], memo="😀" * 25, test_name=" 标题 ", run_at=NOW_MS)
        h3 = Harness()
        self.addCleanup(h3.cleanup)
        with self.assertRaises(RequestError) as ctx:
            h3.create(job_id="different-job-3", run_at=NOW_MS - 1)
        self.assertEqual(ctx.exception.code, "invalid_plan")
        h4 = Harness()
        self.addCleanup(h4.cleanup)
        with self.assertRaises(RequestError) as ctx:
            h4.create(candidates=[])
        self.assertEqual(ctx.exception.code, "invalid_plan")

    def test_private_fields_encrypted_and_hashed(self):
        secret = make_secret(0x5A)
        body = make_create_body(job_id=JOB_ID, secret=secret, token="fixture-token-not-real", memo="private-memo-marker")
        result = self.h.scheduler.create(body)
        self.assertNotIn(secret, json.dumps(result))
        self.assertNotIn("token", result["job"])
        raw = (self.h.data_dir / (JOB_ID + ".json")).read_bytes()
        for forbidden in [secret, "fixture-token-not-real", "private-memo-marker", "jobSecret", "token"]:
            self.assertNotIn(forbidden.encode("utf-8"), raw)
        stored = self.h.store.load(JOB_ID)
        self.assertEqual(stored["secretHash"], hashlib.sha256(secret.encode("ascii")).hexdigest())
        self.assertEqual(stored["token"], "fixture-token-not-real")
        self.assertEqual(stored["plan"]["memo"], "private-memo-marker")
        self.assertNotIn("jobSecret", stored)
        self.assertNotIn("secret", stored)

    def test_idempotent_create_never_overwrites_plan(self):
        first = make_create_body(job_id=JOB_ID, secret=make_secret(0x5A), candidates=[101, 102], memo="original")
        self.assertEqual(self.h.scheduler.create(first)["job"]["runAt"], NOW_MS)
        second = make_create_body(job_id=JOB_ID, secret=make_secret(0x5A), candidates=[103], memo="changed", run_at=NOW_MS + 60_000)
        result = self.h.scheduler.create(second)
        self.assertEqual(result["job"]["runAt"], NOW_MS)
        stored = self.h.store.load(JOB_ID)
        self.assertEqual(stored["plan"]["candidateDevIds"], [101, 102])
        self.assertEqual(stored["plan"]["memo"], "original")
        self.assertEqual(stored["runAt"], NOW_MS)
        # A different secret for the same job id is refused, not an overwrite.
        with self.assertRaises(RequestError) as ctx:
            self.h.scheduler.create(make_create_body(job_id=JOB_ID, secret=make_secret(0x5B), candidates=[103]))
        self.assertEqual(ctx.exception.code, "invalid_request")
        self.assertEqual(self.h.store.load(JOB_ID)["plan"]["candidateDevIds"], [101, 102])
        self.h.scheduler.run_due_once()
        self.assertEqual(self.h.status(JOB_ID, make_secret(0x5A))["job"]["state"], "success")
        after = self.h.scheduler.create(second)
        self.assertEqual(after["job"]["state"], "success")
        self.assertEqual(self.h.store.load(JOB_ID)["plan"]["candidateDevIds"], [101, 102])

    def test_status_cancel_ticket_and_sanitized_view(self):
        secret = make_secret(0x5A)
        self.h.scheduler.create(make_create_body(job_id=JOB_ID, secret=secret, token="fixture-token-not-real"))
        view = self.h.status(JOB_ID, secret)
        self.assertEqual(set(view), {"ok", "job"})
        self.assertEqual(
            set(view["job"]),
            {"id", "state", "runAt", "updatedAt", "currentIndex", "total", "message", "attempts", "steps",
             "planDate", "planBeginTime", "planEndTime", "candidateIds"},
        )
        dumped = json.dumps(view, ensure_ascii=False)
        for forbidden in ["fixture-token-not-real", secret, "secretHash", "accNo", "candidateDevIds", '"plan":', "token"]:
            self.assertNotIn(forbidden, dumped)
        self.assertEqual(view["job"]["attempts"], [])
        # A new job exposes a real, ordered initial trace; "plan" is a step
        # code now, never the plan metadata itself.
        self.assertEqual(
            [(s["seq"], s["step"], s["status"], s["detail"]) for s in view["job"]["steps"]],
            [(1, "plan", "ok", "scheduled"), (2, "wait", "pending", "scheduled")],
        )
        for body in [
            {"ts": NOW_MS, "jobId": "unknown-job-id", "jobSecret": secret},
            {"ts": NOW_MS, "jobId": JOB_ID, "jobSecret": make_secret(0x5B)},
            {"ts": NOW_MS, "jobId": JOB_ID, "jobSecret": "bad"},
            {"ts": NOW_MS, "jobId": "../../../../etc", "jobSecret": secret},
        ]:
            with self.subTest(body=body):
                with self.assertRaises(RequestError) as ctx:
                    self.h.scheduler.status(body)
                self.assertEqual(ctx.exception.code, "not_found")
                with self.assertRaises(RequestError) as ctx:
                    self.h.scheduler.cancel(body)
                self.assertEqual(ctx.exception.code, "not_found")
        for body in [
            {"ts": NOW_MS, "jobId": JOB_ID},
            {"ts": True, "jobId": JOB_ID, "jobSecret": secret},
            {"ts": NOW_MS, "jobId": JOB_ID, "jobSecret": secret, "extra": 1},
            "not a dict",
        ]:
            with self.assertRaises(RequestError) as ctx:
                self.h.scheduler.status(body)
            self.assertEqual(ctx.exception.code, "invalid_request")


class ExecutionTests(unittest.TestCase):
    def setUp(self):
        self.h = Harness()
        self.addCleanup(self.h.cleanup)
        self.secret = make_secret(0x5A)

    def create(self, **kwargs):
        kwargs.setdefault("job_id", JOB_ID)
        kwargs.setdefault("secret", self.secret)
        return self.h.scheduler.create(make_create_body(now=self.h.clock.now, **kwargs))

    def job(self):
        return self.h.status(JOB_ID, self.secret)["job"]

    def run_job(self, now=None):
        ran = self.h.scheduler.run_due_once(self.h.clock.now if now is None else now)
        self.assertEqual(ran, [JOB_ID])

    def test_full_success_and_attempt_trace(self):
        self.create(candidates=[101, 102], memo="靠窗", test_name="")
        self.run_job()
        job = self.job()
        self.assertEqual(job["state"], "success")
        self.assertEqual(job["currentIndex"], 0)
        self.assertEqual(job["total"], 2)
        self.assertEqual(job["attempts"], [{"seatId": 101, "stage": "submit", "outcome": "accepted"}])
        self.assertEqual(job["expiresAt"], NOW_MS + DAY_MS)
        self.assertLessEqual(len(job["message"]), 160)
        self.assertEqual(len(self.h.portal.list_calls), 1)
        self.assertEqual(len(self.h.portal.tips_calls), 1)
        self.assertEqual(len(self.h.portal.fetch_calls), 1)
        self.assertEqual(len(self.h.portal.submit_calls), 1)
        call = self.h.portal.submit_calls[0]
        self.assertEqual(call["token"], "fixture-token-not-real")
        self.assertEqual(call["accNo"], 2024000000)
        self.assertEqual(call["beginTime"], BEGIN_TIME)
        self.assertEqual(call["endTime"], END_TIME)
        self.assertEqual(call["captcha"], "ABCD")
        self.assertEqual(call["devId"], 101)
        self.assertEqual(call["memo"], "靠窗")
        self.assertEqual(self.h.portal.tips_calls[0]["ruleId"], 7001)
        self.assertEqual(self.h.portal.list_calls[0], {"token": "fixture-token-not-real", "roomId": 1001, "date": TEST_DATE})
        # A completed job never posts again.
        self.assertEqual(self.h.scheduler.run_due_once(), [])
        self.assertEqual(len(self.h.portal.submit_calls), 1)

    def test_captcha_rejections_three_then_next_candidate(self):
        self.create(candidates=[101, 102])
        self.h.portal.submit_script = [
            PortalEnvelope(1, "验证码错误"),
            PortalEnvelope(1, "驗證碼不正确"),
            PortalEnvelope(1, "captcha rejected"),
            PortalEnvelope(0, "OK"),
        ]
        self.run_job()
        job = self.job()
        self.assertEqual(job["state"], "success")
        self.assertEqual(job["currentIndex"], 1)
        self.assertEqual([c["devId"] for c in self.h.portal.submit_calls], [101, 101, 101, 102])
        self.assertEqual(len(self.h.portal.fetch_calls), 4)
        self.assertEqual(len(self.h.portal.ocr_calls), 4)
        self.assertEqual(len(set(self.h.portal.ocr_calls)), 4)  # fresh image bytes each try
        self.assertEqual(
            job["attempts"],
            [
                {"seatId": 101, "stage": "captcha", "outcome": "captcha_tried"},
                {"seatId": 101, "stage": "captcha", "outcome": "captcha_tried"},
                {"seatId": 101, "stage": "captcha", "outcome": "captcha_tried"},
                {"seatId": 102, "stage": "submit", "outcome": "accepted"},
            ],
        )
        self.assertEqual(len(self.h.portal.fetch_calls), len(self.h.portal.submit_calls))

    def test_single_candidate_captcha_cap_is_three_submissions(self):
        self.create(candidates=[101])
        self.h.portal.submit_default = PortalEnvelope(1, "验证码错误")
        self.h.portal.submit_script = [PortalEnvelope(1, "验证码错误") for _ in range(6)]
        self.run_job()
        job = self.job()
        self.assertEqual(job["state"], "exhausted")
        self.assertEqual(job["currentIndex"], 1)
        self.assertEqual(len(self.h.portal.submit_calls), 3)
        self.assertEqual(len(self.h.portal.fetch_calls), 3)
        self.assertEqual(job["attempts"], [{"seatId": 101, "stage": "captcha", "outcome": "captcha_tried"}] * 3)
        self.assertNotIn("success", job["message"])

    def test_business_rejection_switches_candidate(self):
        self.create(candidates=[101, 102])
        self.h.portal.submit_script = [PortalEnvelope(1, "该座位不可预约"), PortalEnvelope(0, "ok")]
        self.run_job()
        job = self.job()
        self.assertEqual(job["state"], "success")
        self.assertEqual(job["currentIndex"], 1)
        self.assertEqual([c["devId"] for c in self.h.portal.submit_calls], [101, 102])
        self.assertEqual(job["attempts"][0], {"seatId": 101, "stage": "submit", "outcome": "rejected"})
        self.assertEqual(job["attempts"][1], {"seatId": 102, "stage": "submit", "outcome": "accepted"})

    def test_unavailable_and_tips_refusal_do_not_submit(self):
        self.h.portal.list_env = PortalEnvelope(
            0, "", [seat(101, status="disabled"), seat(102, onlyView=True), seat(103), seat(104)]
        )
        self.h.portal.tips_script = [PortalEnvelope(1, "rules not met"), PortalEnvelope(0, "")]
        self.create(candidates=[101, 102, 103, 104])
        self.run_job()
        job = self.job()
        self.assertEqual(job["state"], "success")
        self.assertEqual([c["devId"] for c in self.h.portal.tips_calls], [103, 104])
        self.assertEqual([c["devId"] for c in self.h.portal.submit_calls], [104])
        self.assertEqual(
            job["attempts"],
            [
                {"seatId": 101, "stage": "rule", "outcome": "rule_refused"},
                {"seatId": 102, "stage": "rule", "outcome": "rule_refused"},
                {"seatId": 103, "stage": "tips", "outcome": "rule_refused"},
                {"seatId": 104, "stage": "submit", "outcome": "accepted"},
            ],
        )

    def test_all_candidates_refused_is_exhausted(self):
        self.h.portal.list_env = PortalEnvelope(0, "", [])
        self.create(candidates=[101, 102])
        self.run_job()
        job = self.job()
        self.assertEqual(job["state"], "exhausted")
        self.assertEqual(job["currentIndex"], 2)
        self.assertEqual(len(self.h.portal.submit_calls), 0)
        self.assertEqual([a["outcome"] for a in job["attempts"]], ["rule_refused", "rule_refused"])

    def test_preparatory_captcha_failures_never_submit_for_that_candidate(self):
        self.create(candidates=[101, 102])
        self.h.portal.captcha_script = [PortalApiError(1, "busy"), b"\xff\xd8\xff\xe0second"]
        self.h.portal.ocr_script = ["abc", "ABCD"]  # first try: unreadable/OCR shape error
        self.run_job()
        job = self.job()
        self.assertEqual(job["state"], "error")
        self.assertEqual(len(self.h.portal.fetch_calls), 1)
        self.assertEqual(len(self.h.portal.submit_calls), 0)
        self.assertEqual(job["attempts"], [])
        # Terminal errors are never retried by the dispatcher.
        self.assertEqual(self.h.scheduler.run_due_once(NOW_MS + 60_000), [])
        self.assertEqual(len(self.h.portal.submit_calls), 0)

    def test_uncertain_submission_is_never_retried(self):
        for failure in [PortalNetworkError("timeout fixture"), PortalHttpError(502), PortalFormatError("bad response")]:
            with self.subTest(failure=type(failure).__name__):
                h = Harness()
                try:
                    secret = make_secret(0x5A)
                    h.scheduler.create(make_create_body(now=h.clock.now, job_id=JOB_ID, secret=secret, candidates=[101, 102]))
                    h.portal.submit_script = [failure, PortalEnvelope(0, "must not be consumed")]
                    self.assertEqual(h.scheduler.run_due_once(h.clock.now), [JOB_ID])
                    job = h.status(JOB_ID, secret)["job"]
                    self.assertEqual(job["state"], "uncertain")
                    self.assertEqual(len(h.portal.submit_calls), 1)
                    self.assertEqual(job["attempts"], [{"seatId": 101, "stage": "submit", "outcome": "network_uncertain"}])
                    self.assertNotIn("success", job["message"])
                    self.assertEqual(h.scheduler.run_due_once(h.clock.now + 60_000), [])
                    self.assertEqual(len(h.portal.submit_calls), 1)
                    canceled = h.scheduler.cancel({"ts": h.clock.now, "jobId": JOB_ID, "jobSecret": secret})["job"]
                    self.assertEqual(canceled["state"], "uncertain")
                    self.assertEqual(h.scheduler.recover(h.clock.now + 60_000), {})
                    self.assertEqual(h.status(JOB_ID, secret)["job"]["state"], "uncertain")
                finally:
                    h.cleanup()

    def test_code_300_at_each_stage_terminates(self):
        scenarios = ["list", "tips", "submit", "captcha"]
        for stage in scenarios:
            with self.subTest(stage=stage):
                h = Harness()
                try:
                    secret = make_secret(0x5A)
                    h.portal.list_env = PortalEnvelope(0, "", [seat(101), seat(102)])
                    if stage == "list":
                        h.portal.list_env = PortalEnvelope(300, "login expired")
                    elif stage == "tips":
                        h.portal.tips_script = [PortalEnvelope(300, "login expired")]
                    elif stage == "submit":
                        h.portal.submit_script = [PortalEnvelope(300, "login expired"), PortalEnvelope(0, "no")]
                    elif stage == "captcha":
                        h.portal.captcha_script = [PortalApiError(300, "login expired")]
                    h.scheduler.create(make_create_body(now=h.clock.now, job_id=JOB_ID, secret=secret, candidates=[101, 102]))
                    h.scheduler.run_due_once(h.clock.now)
                    job = h.status(JOB_ID, secret)["job"]
                    self.assertEqual(job["state"], "session_expired")
                    self.assertEqual(len(h.portal.submit_calls), 0 if stage in ("list", "tips", "captcha") else 1)
                    if stage != "list":
                        self.assertIn({"seatId": 101, "stage": "session", "outcome": "session_expired"}, job["attempts"])
                    self.assertEqual(h.scheduler.run_due_once(h.clock.now + 60_000), [])
                finally:
                    h.cleanup()

    def test_read_failures_do_not_submit(self):
        scenarios = {
            "list-network": lambda p: setattr(p, "list_env", PortalNetworkError("offline")),
            "list-malformed": lambda p: setattr(p, "list_env", PortalEnvelope(0, "ok", {"unknownWrapper": []})),
            "list-business": lambda p: setattr(p, "list_env", PortalEnvelope(1, "refused")),
            "tips-network": lambda p: setattr(p, "tips_default", PortalNetworkError("offline")),
            "captcha-network": lambda p: setattr(p, "captcha_script", [PortalNetworkError("offline")]),
            "ocr-absent": lambda p: setattr(p, "ocr_script", [None]),
        }
        for name, arrange in scenarios.items():
            with self.subTest(name=name):
                h = Harness()
                try:
                    secret = make_secret(0x5A)
                    h.scheduler.create(make_create_body(now=h.clock.now, job_id=JOB_ID, secret=secret, candidates=[101, 102]))
                    arrange(h.portal)
                    h.scheduler.run_due_once(h.clock.now)
                    job = h.status(JOB_ID, secret)["job"]
                    self.assertEqual(job["state"], "error")
                    self.assertEqual(len(h.portal.submit_calls), 0)
                    self.assertEqual(h.scheduler.run_due_once(h.clock.now + 60_000), [])
                finally:
                    h.cleanup()

    def test_logs_do_not_contain_secrets_or_portal_messages(self):
        records = []

        class Capture(logging.Handler):
            def emit(self, record):
                records.append(self.format(record))

        logger = logging.getLogger("seat-test-capture")
        logger.handlers[:] = [Capture()]
        logger.setLevel(logging.DEBUG)
        logger.propagate = False
        self.h.scheduler._logger = logger
        self.create(candidates=[101], memo="memo-private-marker", test_name="title-private-marker")
        self.h.portal.submit_script = [PortalNetworkError("portal-secret-message " + self.secret)]
        self.run_job()
        self.assertTrue(records)
        joined = "\n".join(records)
        for forbidden in [self.secret, "fixture-token-not-real", "ABCD", "memo-private-marker", "title-private-marker", "portal-secret-message"]:
            self.assertNotIn(forbidden, joined)


class CancelRecoveryTests(unittest.TestCase):
    def setUp(self):
        self.h = Harness()
        self.addCleanup(self.h.cleanup)
        self.secret = make_secret(0x5A)

    def create(self, **kwargs):
        kwargs.setdefault("job_id", JOB_ID)
        kwargs.setdefault("secret", self.secret)
        return self.h.scheduler.create(make_create_body(now=self.h.clock.now, **kwargs))

    def test_cancel_scheduled_is_terminal_and_irreversible(self):
        self.create(run_at=NOW_MS + 30_000)
        result = self.h.scheduler.cancel({"ts": NOW_MS, "jobId": JOB_ID, "jobSecret": self.secret})
        self.assertEqual(result["job"]["state"], "canceled")
        self.assertEqual(result["job"]["expiresAt"], NOW_MS + DAY_MS)
        self.assertEqual(self.h.scheduler.run_due_once(NOW_MS + 60_000), [])
        self.assertEqual(self.h.portal.list_calls, [] if False else self.h.portal.list_calls)
        self.assertEqual(len(self.h.portal.list_calls), 0)
        again = self.h.scheduler.cancel({"ts": NOW_MS + 5000, "jobId": JOB_ID, "jobSecret": self.secret})["job"]
        self.assertEqual(again["state"], "canceled")
        self.assertEqual(again["expiresAt"], NOW_MS + DAY_MS)

    def test_cancel_while_running_before_submit_prevents_any_post(self):
        self.create(candidates=[101])
        entered, release = threading.Event(), threading.Event()

        def hook():
            entered.set()
            release.wait(3)

        self.h.portal.list_hook = hook
        errors = []

        def worker():
            try:
                self.h.scheduler.run_due_once(NOW_MS)
            except Exception as exc:  # pragma: no cover - diagnostic only
                errors.append(exc)

        thread = threading.Thread(target=worker)
        thread.start()
        try:
            self.assertTrue(entered.wait(3))
            result = self.h.scheduler.cancel({"ts": NOW_MS, "jobId": JOB_ID, "jobSecret": self.secret})["job"]
            self.assertEqual(result["state"], "canceled")
        finally:
            release.set()
            thread.join(4)
        self.assertFalse(thread.is_alive())
        self.assertEqual(errors, [])
        self.assertEqual(len(self.h.portal.submit_calls), 0)
        self.assertEqual(self.h.portal.tips_calls, [])
        self.assertEqual(self.h.status(JOB_ID, self.secret)["job"]["state"], "canceled")

    def test_cancel_while_post_inflight_marks_uncertain_and_is_not_overwritten(self):
        self.create(candidates=[101, 102])
        entered, release = threading.Event(), threading.Event()

        def hook(dev_id, attempt):
            entered.set()
            release.wait(3)

        self.h.portal.submit_hook = hook
        errors = []

        def worker():
            try:
                self.h.scheduler.run_due_once(NOW_MS)
            except Exception as exc:  # pragma: no cover
                errors.append(exc)

        thread = threading.Thread(target=worker)
        thread.start()
        try:
            self.assertTrue(entered.wait(3))
            result = self.h.scheduler.cancel({"ts": NOW_MS + 100, "jobId": JOB_ID, "jobSecret": self.secret})["job"]
            self.assertEqual(result["state"], "uncertain")
            self.assertEqual(result["attempts"][-1], {"seatId": 101, "stage": "submit", "outcome": "network_uncertain"})
            # Even though the fake POST will return code 0, the cancel verdict
            # made while its outcome was unknown stays authoritative.
        finally:
            release.set()
            thread.join(4)
        self.assertFalse(thread.is_alive())
        self.assertEqual(errors, [])
        self.assertEqual(len(self.h.portal.submit_calls), 1)
        final = self.h.status(JOB_ID, self.secret)["job"]
        self.assertEqual(final["state"], "uncertain")
        self.assertEqual(len(final["attempts"]), 1)
        self.assertEqual(self.h.scheduler.run_due_once(NOW_MS + 60_000), [])
        self.assertEqual(len(self.h.portal.submit_calls), 1)

    def _seed(self, state, phase, **changes):
        self.create(candidates=[101, 102])
        record = self.h.store.load(JOB_ID)
        record["state"] = state
        record["phase"] = phase
        record["message"] = "seeded"
        record.update(changes)
        self.h.store.save(JOB_ID, record)
        return record

    def test_restart_running_and_retrying_idle_requeues_safely(self):
        for state, extra in [("running", {}), ("retrying", {"captchaAttempts": 2})]:
            with self.subTest(state=state):
                h = Harness()
                try:
                    secret = make_secret(0x5A)
                    h.scheduler.create(make_create_body(now=h.clock.now, job_id=JOB_ID, secret=secret, candidates=[101, 102]))
                    record = h.store.load(JOB_ID)
                    record.update({"state": state, "phase": "idle", "message": "seeded"}, **extra)
                    h.store.save(JOB_ID, record)
                    restarted = SeatScheduler(h.store, h.portal, ocr=h.portal.recognize, now_ms=h.clock)
                    result = restarted.recover(h.clock.now)
                    self.assertEqual(result, {JOB_ID: "scheduled"})
                    recovered = h.store.load(JOB_ID)
                    self.assertEqual(recovered["state"], "scheduled")
                    self.assertEqual(recovered["phase"], "idle")
                    self.assertEqual(recovered["captchaAttempts"], extra.get("captchaAttempts", 0))
                    self.assertEqual(len(h.portal.submit_calls), 0)
                    self.assertEqual(restarted.run_due_once(h.clock.now), [JOB_ID])
                    self.assertEqual(h.status(JOB_ID, secret)["job"]["state"], "success")
                    self.assertEqual(len(h.portal.submit_calls), 1)
                finally:
                    h.cleanup()

    def test_restart_with_submitting_marker_becomes_uncertain(self):
        for state in ["running", "retrying", "scheduled"]:
            with self.subTest(state=state):
                h = Harness()
                try:
                    secret = make_secret(0x5A)
                    h.scheduler.create(make_create_body(now=h.clock.now, job_id=JOB_ID, secret=secret, candidates=[101, 102]))
                    record = h.store.load(JOB_ID)
                    record.update({"state": state, "phase": "submitting", "message": "seeded", "updatedAt": h.clock.now})
                    h.store.save(JOB_ID, record)
                    restarted = SeatScheduler(h.store, h.portal, ocr=h.portal.recognize, now_ms=h.clock)
                    self.assertEqual(restarted.recover(h.clock.now), {JOB_ID: "uncertain"})
                    job = h.status(JOB_ID, secret)["job"]
                    self.assertEqual(job["state"], "uncertain")
                    self.assertEqual(job["expiresAt"], NOW_MS + DAY_MS)
                    self.assertEqual(restarted.run_due_once(h.clock.now + 60_000), [])
                    self.assertEqual(len(h.portal.list_calls), 0)
                    self.assertEqual(len(h.portal.submit_calls), 0)
                    self.assertEqual(restarted.recover(h.clock.now + 60_000), {})
                finally:
                    h.cleanup()

    def test_restart_scheduled_due_runs_with_persisted_token_and_plan(self):
        self.create(candidates=[102], run_at=NOW_MS + 10_000, memo="persisted")
        self.h.clock.advance(10_000)
        restarted = SeatScheduler(self.h.store, self.h.portal, ocr=self.h.portal.recognize, now_ms=self.h.clock)
        self.assertEqual(restarted.recover(self.h.clock.now), {JOB_ID: "scheduled"})
        self.assertEqual(restarted.run_due_once(self.h.clock.now), [JOB_ID])
        self.assertEqual(self.h.status(JOB_ID, self.secret)["job"]["state"], "success")
        self.assertEqual(self.h.portal.submit_calls[0]["memo"], "persisted")
        self.assertEqual(self.h.portal.submit_calls[0]["token"], "fixture-token-not-real")

    def test_retention_cleanup_only_terminal_jobs(self):
        self.create(candidates=[101])
        self.h.scheduler.run_due_once(NOW_MS)
        self.assertEqual(self.h.status(JOB_ID, self.secret)["job"]["state"], "success")
        future_id, future_secret = "job-00000002", make_secret(0x5B)
        self.h.scheduler.create(make_create_body(now=NOW_MS, job_id=future_id, secret=future_secret, run_at=NOW_MS + 2 * DAY_MS))
        canceled_id, canceled_secret = "job-00000003", make_secret(0x5C)
        self.h.scheduler.create(make_create_body(now=NOW_MS, job_id=canceled_id, secret=canceled_secret, run_at=NOW_MS + DAY_MS))
        self.h.scheduler.cancel({"ts": NOW_MS, "jobId": canceled_id, "jobSecret": canceled_secret})
        expires = NOW_MS + DAY_MS
        self.assertEqual(self.h.scheduler.cleanup_expired(expires - 1), 0)
        self.assertEqual(self.h.scheduler.cleanup_expired(expires), 2)
        self.assertEqual(self.h.store.list_job_ids(), [future_id])
        with self.assertRaises(RequestError) as ctx:
            self.h.status(JOB_ID, self.secret)
        self.assertEqual(ctx.exception.code, "not_found")
        # Canceled is irreversible: its record is gone, not resurrected.
        with self.assertRaises(RequestError):
            self.h.status(canceled_id, canceled_secret)
        self.assertEqual(self.h.store.load(future_id)["state"], "scheduled")

    def test_background_dispatcher_start_and_stop(self):
        self.create(candidates=[101])
        scheduler = self.h.scheduler
        scheduler.start()
        try:
            deadline = time.monotonic() + 4.0
            state = None
            while time.monotonic() < deadline:
                state = self.h.status(JOB_ID, self.secret)["job"]["state"]
                if state in {"success", "error", "uncertain"}:
                    break
                time.sleep(0.02)
            self.assertEqual(state, "success")
        finally:
            scheduler.stop(wait=True)
        self.assertEqual(len(self.h.portal.submit_calls), 1)
        self.assertFalse(scheduler._started)


class ExclusivePortalSessionTests(unittest.TestCase):
    def test_captcha_to_submit_is_serialized_across_concurrent_jobs(self):
        portal = FakePortal()
        h = Harness(portal)
        self.addCleanup(h.cleanup)
        for job_id in ("job-conc-a", "job-conc-b"):
            h.scheduler.create(
                make_create_body(
                    now=h.clock.now,
                    job_id=job_id,
                    secret=make_secret(0x5A),
                    candidates=[101],
                )
            )

        entered = threading.Event()
        release = threading.Event()
        count_lock = threading.Lock()
        hooks = []

        def captcha_hook():
            with count_lock:
                hooks.append(1)
                which = len(hooks)
            if which == 1:
                entered.set()
                self.assertTrue(release.wait(5.0), "test release timed out")

        portal.captcha_hook = captcha_hook
        errors = []

        def run(job_id):
            try:
                h.scheduler._run_inflight_direct(job_id)
            except BaseException as exc:  # surfaced in the main test thread
                errors.append(exc)

        first = threading.Thread(target=run, args=("job-conc-a",), daemon=True)
        second = threading.Thread(target=run, args=("job-conc-b",), daemon=True)
        first.start()
        self.assertTrue(entered.wait(3.0))
        second.start()
        # Job B may list seats and check tips, but while A is between its
        # captcha GET and POST, B must not fetch another captcha from the
        # shared cookie jar.
        time.sleep(0.25)
        self.assertEqual(len(portal.fetch_calls), 1)
        self.assertEqual(len(portal.submit_calls), 0)
        release.set()
        first.join(timeout=5.0)
        second.join(timeout=5.0)
        self.assertFalse(first.is_alive())
        self.assertFalse(second.is_alive())
        self.assertEqual(errors, [])
        self.assertEqual(len(portal.fetch_calls), 2)
        self.assertEqual(len(portal.submit_calls), 2)
        self.assertEqual(portal.exclusive_violations, 0)
        self.assertGreaterEqual(portal.exclusive_entries, 2)
        for job_id in ("job-conc-a", "job-conc-b"):
            self.assertEqual(
                h.scheduler.status(
                    {"ts": h.clock.now, "jobId": job_id, "jobSecret": make_secret(0x5A)},
                    now_ms=h.clock.now,
                )["job"]["state"],
                "success",
            )


class TicketCompatibilityTests(unittest.TestCase):
    def setUp(self):
        self.h = Harness()
        self.addCleanup(self.h.cleanup)

    def test_server_minted_ticket_when_both_fields_omitted(self):
        body = make_create_body(now=NOW_MS)
        body.pop("jobId")
        body.pop("jobSecret")
        result = self.h.scheduler.create(body, now_ms=NOW_MS)
        self.assertEqual(set(result), {"ok", "job"})
        job = result["job"]
        self.assertEqual(set(job), {"id", "secret", "state", "runAt"})
        self.assertEqual(job["state"], "scheduled")
        self.assertEqual(job["runAt"], NOW_MS)
        self.assertEqual(str(uuid.UUID(job["id"])), job["id"])
        self.assertEqual(uuid.UUID(job["id"]).version, 4)
        self.assertRegex(job["secret"], r"^[A-Za-z0-9_-]{43}$")
        self.assertNotIn("fixture-token-not-real", json.dumps(result))

        record = self.h.store.load(job["id"])
        self.assertEqual(record["secretHash"], hashlib.sha256(job["secret"].encode("ascii")).hexdigest())
        self.assertNotIn("secret", record)
        self.assertNotIn("jobSecret", record)
        raw = (self.h.data_dir / (job["id"] + ".json")).read_bytes()
        self.assertNotIn(b"fixture-token-not-real", raw)
        self.assertNotIn(job["secret"].encode("ascii"), raw)
        status = self.h.status(job["id"], job["secret"])["job"]
        self.assertEqual(status["id"], job["id"])
        self.assertEqual(status["state"], "scheduled")
        self.assertNotIn("secret", status)
        self.assertNotIn("token", status)

    def test_client_ticket_is_not_echoed_and_retry_never_overwrites_plan(self):
        first = self.h.create(candidates=[101], memo="first", test_name="First")
        self.assertEqual(set(first["job"]), {"id", "state", "runAt"})
        before = self.h.store.load(JOB_ID)

        # Same id + same secret: idempotent, even though the retry carries a
        # different plan and later runAt.  Nothing is overwritten.
        second = self.h.create(candidates=[102], memo="second", test_name="Second", run_at=NOW_MS + 5000)
        self.assertEqual(second, first)
        after = self.h.store.load(JOB_ID)
        self.assertEqual(after["plan"], before["plan"])
        self.assertEqual(after["plan"]["candidateDevIds"], [101])
        self.assertEqual(after["plan"]["memo"], "first")
        self.assertEqual(after["plan"]["testName"], "First")
        self.assertEqual(after["createdAt"], NOW_MS)
        self.assertEqual(after["runAt"], NOW_MS)
        self.assertEqual(self.h.store.list_job_ids(), [JOB_ID])

        # Same id + different secret never overwrites or reveals the record.
        with self.assertRaises(RequestError) as ctx:
            self.h.create(secret=make_secret(0x5B), candidates=[102], memo="attacker")
        self.assertEqual(ctx.exception.code, "invalid_request")
        self.assertEqual(self.h.store.load(JOB_ID)["plan"], before["plan"])

        # A retry after successful execution reports the stored job and does
        # not reset it to scheduled or submit again.
        self.assertEqual(self.h.scheduler.run_due_once(NOW_MS), [JOB_ID])
        self.assertEqual(self.h.status(JOB_ID, make_secret(0x5A))["job"]["state"], "success")
        retried = self.h.create(candidates=[102], memo="again", run_at=NOW_MS + 60_000)
        self.assertEqual(retried["job"]["state"], "success")
        self.assertEqual(retried["job"]["runAt"], NOW_MS)
        self.assertNotIn("secret", retried["job"])
        self.assertEqual(len(self.h.portal.submit_calls), 1)
        self.assertEqual(self.h.store.load(JOB_ID)["plan"], before["plan"])

    def test_client_ticket_fields_are_required_together_and_strict(self):
        base = make_create_body(now=NOW_MS)
        cases = []
        body = copy.deepcopy(base); body.pop("jobSecret"); cases.append(body)
        body = copy.deepcopy(base); body.pop("jobId"); cases.append(body)
        body = copy.deepcopy(base); body["jobId"] = "short"; cases.append(body)
        body = copy.deepcopy(base); body["jobId"] = "../escape"; cases.append(body)
        body = copy.deepcopy(base); body["jobId"] = 12345678; cases.append(body)
        body = copy.deepcopy(base); body["jobSecret"] = "A" * 42; cases.append(body)
        body = copy.deepcopy(base); body["jobSecret"] = "A" * 44; cases.append(body)
        body = copy.deepcopy(base); body["jobSecret"] = "!" * 43; cases.append(body)
        body = copy.deepcopy(base); body["jobSecret"] = make_secret() + "="; cases.append(body)
        for body in cases:
            with self.subTest(body_keys=sorted(body)):
                with self.assertRaises(RequestError) as ctx:
                    self.h.scheduler.create(body, now_ms=NOW_MS)
                self.assertEqual(ctx.exception.code, "invalid_request")
        self.assertEqual(self.h.store.list_job_ids(), [])


if __name__ == "__main__":
    unittest.main()
