"""Multi-slot plans, release-window retry and transient session recovery."""

from __future__ import annotations

import copy
import http.cookiejar
import os
import types
import unittest
from unittest import mock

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
from portal import PortalEnvelope, PortalHttpError, PortalNetworkError
from relogin import ReloginCoordinator, ReloginSession
from scheduler import (
    _SAFE_STEP_DETAILS,
    RequestError,
    STEP_SEAT_LIST,
)

JOB_ID = "job-00000001"
SECRET = make_secret(0x5A)
CREDS = {"enabled": True, "username": "fixture-user", "password": "fixture-pass-not-real"}


def option(date: str, begin: str, end: str) -> dict[str, str]:
    return {"date": date, "beginTime": begin, "endTime": end}


OPT0 = option(TEST_DATE, BEGIN_TIME, END_TIME)
OPT1 = option("20261223", "2026-12-23 08:00:00", "2026-12-23 09:00:00")


def ok_seats(*ids: int, **extra: object) -> PortalEnvelope:
    return PortalEnvelope(0, "", [seat(dev_id, **extra) for dev_id in (ids or (101,))])


class ScriptedLogin:
    def __init__(self, results):
        self.results = list(results)
        self.calls = []

    def __call__(self, username: str, password: str):
        self.calls.append((username, password))
        value = self.results.pop(0) if self.results else None
        if isinstance(value, BaseException):
            raise value
        return value


class JarPortal(FakePortal):
    """Fake portal that exposes a real cookie jar for adoption tests."""

    def __init__(self) -> None:
        super().__init__()
        self.transport = types.SimpleNamespace(cookie_jar=http.cookiejar.CookieJar())
        self.adopted_jars = []

    def adopt_cookie_jar(self, jar) -> bool:
        self.transport.cookie_jar = jar
        self.adopted_jars.append(jar)
        return True


class OptionValidationAndLegacyTests(unittest.TestCase):
    def make(self, **kwargs) -> Harness:
        h = Harness(**kwargs)
        self.addCleanup(h.cleanup)
        return h

    def test_legacy_plan_without_time_options_is_unchanged(self):
        h = self.make()
        created = h.create(job_id=JOB_ID, secret=SECRET, candidates=[101])
        self.assertEqual(set(created["job"]), {"id", "state", "runAt"})
        stored = h.store.load(JOB_ID)
        self.assertNotIn("timeOptions", stored["plan"])
        initial = h.status(JOB_ID, SECRET)["job"]
        self.assertNotIn("activeTimeIndex", initial)
        self.assertNotIn("windowPollCount", initial)

        self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "success")
        self.assertEqual(job["activeTimeIndex"], 0)
        self.assertEqual(job["activeTimeLabel"], "首选")
        self.assertEqual(job["windowPollCount"], 1)
        self.assertEqual(h.portal.list_calls[0]["date"], TEST_DATE)
        self.assertEqual(h.portal.submit_calls[0]["beginTime"], BEGIN_TIME)
        self.assertEqual(h.portal.submit_calls[0]["endTime"], END_TIME)

    def test_time_options_accepts_one_to_four_and_status_is_visible_before_run(self):
        options = [
            option(f"202612{day:02d}", f"2026-12-{day:02d} 08:00:00", f"2026-12-{day:02d} 09:00:00")
            for day in (22, 23, 24, 25)
        ]
        h = self.make()
        created = h.create(job_id=JOB_ID, secret=SECRET, candidates=[101], time_options=options)
        self.assertEqual(set(created["job"]), {"id", "state", "runAt"})
        stored = h.store.load(JOB_ID)
        self.assertEqual(stored["plan"]["timeOptions"], options)
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["activeTimeIndex"], 0)
        self.assertEqual(job["activeTimeLabel"], "首选")
        self.assertEqual(job["windowPollCount"], 0)
        self.assertEqual(h.portal.list_calls, [])

    def test_time_options_reject_malformed_items_and_limits(self):
        bad_values = [
            None,
            "not-a-list",
            {},
            [],
            [copy.deepcopy(OPT0)] * 5,
            [None],
            [{"date": TEST_DATE, "beginTime": BEGIN_TIME}],
            [{**OPT0, "extra": 1}],
            [{**OPT0, "date": "2026122"}],
            [{**OPT0, "date": "20260230"}],
            [{**OPT0, "beginTime": "2026-12-22 08:00"}],
            [{**OPT0, "beginTime": 123}],
            [{**OPT0, "endTime": BEGIN_TIME}],
            [{**OPT0, "endTime": "2026-12-22 07:00:00"}],
            [{**OPT0, "endTime": "2026-12-23 09:00:00"}],
            [{**OPT0, "endTime": "2026-12-23 09:00:00", "beginTime": "2026-12-23 08:00:00", "date": "20261222"}],
            [OPT0, "bad"],
        ]
        for index, value in enumerate(bad_values):
            with self.subTest(index=index, value=value):
                h = self.make()
                body = make_create_body(job_id=f"job-bad-{index:04d}", now=NOW_MS)
                body["plan"]["timeOptions"] = value
                with self.assertRaises(RequestError) as ctx:
                    h.scheduler.create(body, now_ms=NOW_MS)
                self.assertEqual(ctx.exception.code, "invalid_plan")
                self.assertEqual(h.store.list_job_ids(), [])

    def test_env_bounds_are_clamped_to_safe_defaults(self):
        env = {
            "ENROUTE_SEAT_WINDOW_RETRY_SEC": "99999",
            "ENROUTE_SEAT_WINDOW_POLL_SEC": "0",
            "ENROUTE_SEAT_WINDOW_TOTAL_SEC": "999999",
            "ENROUTE_SEAT_NET_RETRY_SEC": "999999",
        }
        with mock.patch.dict(os.environ, env, clear=False):
            h = self.make()
            self.assertEqual(h.scheduler._window_retry_sec, 1800.0)
            self.assertEqual(h.scheduler._window_poll_sec, 3.0)
            self.assertEqual(h.scheduler._window_total_sec, 2700.0)
            self.assertEqual(h.scheduler._net_retry_sec, 900.0)


class ReleaseWindowRetryTests(unittest.TestCase):
    def make(self, **kwargs) -> Harness:
        h = Harness(**kwargs)
        self.addCleanup(h.cleanup)
        return h

    def create(self, h: Harness, **overrides):
        overrides.setdefault("job_id", JOB_ID)
        overrides.setdefault("secret", SECRET)
        return h.scheduler.create(make_create_body(now=h.clock.now, **overrides))

    def test_all_unavailable_polls_until_opening_then_accepts(self):
        h = self.make(scheduler_kwargs={"window_retry_sec": 6.0, "window_poll_sec": 3.0})
        h.portal.list_script = [
            PortalEnvelope(0, "", [seat(101, status="disabled")]),
            PortalEnvelope(0, "", []),
            ok_seats(101),
        ]
        captures = []

        def on_sleep(seconds):
            if not captures:
                captures.append(h.status(JOB_ID, SECRET)["job"])

        h.on_sleep = on_sleep
        self.create(h, candidates=[101], token="old-token")
        self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "success")
        self.assertNotEqual(job["message"], "候选座位均已尝试")
        self.assertEqual(job["activeTimeIndex"], 0)
        self.assertEqual(job["activeTimeLabel"], "首选")
        self.assertEqual(job["windowPollCount"], 3)
        self.assertEqual(len(h.portal.list_calls), 3)
        self.assertEqual(len(h.portal.tips_calls), 1)
        self.assertEqual(len(h.portal.submit_calls), 1)
        self.assertEqual(job["attempts"], [{"seatId": 101, "stage": "submit", "outcome": "accepted"}])
        self.assertEqual(h.sleeps, [3.0, 3.0])
        # During the first wait the job is visibly still in its window, and
        # repeated polls aggregate into the same seat_list step.
        during = captures[0]
        self.assertEqual(during["state"], "running")
        seat_steps = [s for s in during["steps"] if s["step"] == STEP_SEAT_LIST]
        self.assertEqual(len(seat_steps), 1)
        self.assertEqual(seat_steps[0]["status"], "running")
        self.assertEqual(seat_steps[0]["detail"], "waiting_window")
        self.assertEqual(during["windowPollCount"], 1)
        final_seat_steps = [s for s in job["steps"] if s["step"] == STEP_SEAT_LIST]
        self.assertEqual(len(final_seat_steps), 1)
        self.assertEqual(final_seat_steps[0]["status"], "ok")
        self.assertEqual(final_seat_steps[0]["detail"], "loaded")
        for entry in job["steps"]:
            self.assertIn(entry.get("detail"), _SAFE_STEP_DETAILS | {None})

    def test_preferred_window_timeout_skips_to_backup_option_and_succeeds(self):
        h = self.make(scheduler_kwargs={"window_retry_sec": 6.0, "window_poll_sec": 3.0})
        h.portal.list_script = [
            PortalEnvelope(0, "", [seat(101, status="disabled")]),
            PortalEnvelope(0, "", [seat(101, status="disabled")]),
            PortalEnvelope(0, "", [seat(101, status="disabled")]),
            ok_seats(101),
        ]
        self.create(h, candidates=[101], time_options=[OPT0, OPT1])
        self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "success")
        self.assertEqual(job["activeTimeIndex"], 1)
        self.assertEqual(job["activeTimeLabel"], "备选1")
        self.assertEqual(job["windowPollCount"], 4)
        self.assertEqual([c["date"] for c in h.portal.list_calls], [OPT0["date"]] * 3 + [OPT1["date"]])
        self.assertEqual(job["attempts"], [
            {"seatId": 101, "stage": "rule", "outcome": "rule_refused"},
            {"seatId": 101, "stage": "submit", "outcome": "accepted"},
        ])
        self.assertEqual(h.portal.submit_calls[0]["beginTime"], OPT1["beginTime"])
        self.assertEqual(h.portal.submit_calls[0]["endTime"], OPT1["endTime"])
        self.assertEqual(h.sleeps, [3.0, 3.0])
        seat_steps = [s for s in job["steps"] if s["step"] == STEP_SEAT_LIST]
        self.assertEqual([s["status"] for s in seat_steps], ["failed", "ok"])
        self.assertEqual(seat_steps[0]["detail"], "window_exhausted")
        self.assertEqual(seat_steps[1]["detail"], "loaded")

    def test_explicit_rule_refusal_switches_option_without_waiting(self):
        h = self.make(scheduler_kwargs={"window_retry_sec": 60.0, "window_poll_sec": 3.0})
        h.portal.tips_script = [PortalEnvelope(1, "rules not met"), PortalEnvelope(0, "")]
        self.create(h, candidates=[101], time_options=[OPT0, OPT1])
        self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "success")
        self.assertEqual(job["activeTimeIndex"], 1)
        self.assertEqual(h.sleeps, [])
        self.assertEqual([c["date"] for c in h.portal.list_calls], [OPT0["date"], OPT1["date"]])
        self.assertEqual([c["chooseBeginTime"] for c in h.portal.tips_calls], [OPT0["beginTime"], OPT1["beginTime"]])
        self.assertEqual(h.portal.submit_calls[0]["beginTime"], OPT1["beginTime"])
        self.assertEqual(job["attempts"], [
            {"seatId": 101, "stage": "tips", "outcome": "rule_refused"},
            {"seatId": 101, "stage": "submit", "outcome": "accepted"},
        ])

    def test_total_window_budget_caps_backup_wait_and_only_then_exhausts(self):
        h = self.make(
            scheduler_kwargs={
                "window_retry_sec": 6.0,
                "window_poll_sec": 3.0,
                "window_total_sec": 9.0,
            }
        )
        h.portal.list_env = PortalEnvelope(0, "", [seat(101, status="disabled")])
        self.create(h, candidates=[101], time_options=[OPT0, OPT1])
        self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "exhausted")
        self.assertEqual(job["activeTimeIndex"], 1)
        self.assertEqual(h.sleeps, [3.0, 3.0, 3.0])
        self.assertEqual(job["windowPollCount"], 5)
        self.assertEqual(job["attempts"], [
            {"seatId": 101, "stage": "rule", "outcome": "rule_refused"},
            {"seatId": 101, "stage": "rule", "outcome": "rule_refused"},
        ])


class NetworkAndReloginRecoveryTests(unittest.TestCase):
    def make(self, **kwargs) -> Harness:
        h = Harness(**kwargs)
        self.addCleanup(h.cleanup)
        return h

    def create(self, h: Harness, **overrides):
        overrides.setdefault("job_id", JOB_ID)
        overrides.setdefault("secret", SECRET)
        return h.scheduler.create(make_create_body(now=h.clock.now, **overrides))

    def test_transient_list_errors_retry_with_backoff_then_succeed(self):
        h = self.make()
        h.portal.list_script = [
            PortalNetworkError("offline"),
            PortalHttpError(503),
            PortalEnvelope(1, "busy"),
            ok_seats(101),
        ]
        self.create(h, candidates=[101])
        self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "success")
        # network errors use 4s/5s backoff; non-300 business refusal in the release window polls at 3s
        self.assertEqual(h.sleeps, [4.0, 5.0, 3.0])
        self.assertEqual(job["windowPollCount"], 4)
        self.assertEqual(len(h.portal.list_calls), 4)
        self.assertEqual(len(h.portal.submit_calls), 1)

    def test_prerelease_business_refusal_polls_until_release_and_reports_candidates(self):
        h = self.make(scheduler_kwargs={"window_retry_sec": 60.0, "window_poll_sec": 3.0})
        h.portal.list_script = [
            PortalEnvelope(1, "date not open yet"),
            PortalEnvelope(2, "not released"),
            ok_seats(101, resvStatus="1"),
        ]
        self.create(h, candidates=[101])
        self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
        view = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(view["state"], "success")
        self.assertEqual(view["planDate"], TEST_DATE)
        self.assertEqual(view["candidateIds"], [101])
        self.assertEqual(h.sleeps, [3.0, 3.0])
        self.assertEqual(len(h.portal.list_calls), 3)
        self.assertEqual(len(h.portal.submit_calls), 1)

    def test_tips_transient_network_error_recovers_on_same_candidate(self):
        h = self.make(scheduler_kwargs={"net_retry_sec": 60.0})
        h.portal.tips_script = [PortalNetworkError("offline"), PortalEnvelope(0, "")]
        self.create(h, candidates=[101])
        self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "success")
        self.assertEqual(h.sleeps, [4.0])
        self.assertEqual(len(h.portal.list_calls), 1)
        self.assertEqual(len(h.portal.tips_calls), 2)
        self.assertEqual(len(h.portal.fetch_calls), 1)
        self.assertEqual(len(h.portal.submit_calls), 1)
        self.assertEqual(job["windowPollCount"], 1)
        tips_steps = [s for s in job["steps"] if s["step"] == "tips"]
        self.assertEqual([(s["status"], s.get("detail")) for s in tips_steps], [("ok", None)])

    def test_persistent_read_failure_stops_at_network_budget_without_submit(self):
        h = self.make(scheduler_kwargs={"net_retry_sec": 12.0})
        h.portal.list_env = PortalNetworkError("offline")
        self.create(h, candidates=[101])
        self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "error")
        self.assertEqual(h.sleeps, [4.0, 5.0, 3.0])
        self.assertEqual(h.portal.list_calls.__len__(), 4)
        self.assertEqual(h.portal.submit_calls, [])
        self.assertEqual(job["steps"][-1]["step"], STEP_SEAT_LIST)
        self.assertEqual(job["steps"][-1]["status"], "failed")
        self.assertEqual(job["steps"][-1]["detail"], "network_error")

    def test_code_300_with_relogin_refreshes_token_and_cookie_jar(self):
        base = JarPortal()
        fresh = JarPortal()
        fresh.list_script = [PortalEnvelope(300, "expired"), ok_seats(101)]
        new_jar = http.cookiejar.CookieJar()
        cookie = http.cookiejar.Cookie(
            version=0, name="JSESSIONID", value="fresh-cookie", port=None,
            port_specified=False, domain="58.154.100.28", domain_specified=False,
            domain_initial_dot=False, path="/", path_specified=True,
            secure=False, expires=None, discard=True, comment=None,
            comment_url=None, rest={}, rfc2109=False,
        )
        new_jar.set_cookie(cookie)

        def login(username, password):
            self.assertEqual((username, password), (CREDS["username"], CREDS["password"]))
            return ReloginSession("fresh-token-1", activate=lambda: base.adopt_cookie_jar(new_jar))

        coordinator = ReloginCoordinator(login, ttl_seconds=120.0)
        h = self.make(
            portal=base,
            relogin=coordinator,
            scheduler_kwargs={"portal_factory": lambda: fresh},
        )
        self.create(h, candidates=[101], token="old-token", relogin=CREDS)
        self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
        self.assertEqual([c["token"] for c in fresh.list_calls], ["old-token", "fresh-token-1"])
        self.assertEqual([c["token"] for c in fresh.submit_calls], ["fresh-token-1"])
        self.assertEqual(len(fresh.adopted_jars), 1)
        self.assertIs(fresh.transport.cookie_jar, fresh.adopted_jars[0])
        self.assertEqual([c.value for c in fresh.transport.cookie_jar if c.name == "JSESSIONID"], ["fresh-cookie"])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "success")
        stored = h.store.load(JOB_ID)
        # Terminal scrubbing removes credentials after the accepted POST.
        for key in ("token", "relogin", "cookies", "accNo"):
            self.assertNotIn(key, stored)

    def test_transient_relogin_failure_retries_without_consuming_password_cap(self):
        login = ScriptedLogin([TimeoutError("fixture-timeout"), ReloginSession("fresh-token-1")])
        coordinator = ReloginCoordinator(login, ttl_seconds=120.0)
        h = self.make(relogin=coordinator)
        h.portal.list_script = [PortalEnvelope(300, "expired"), ok_seats(101)]
        self.create(h, candidates=[101], token="old-token", relogin=CREDS)
        self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "success")
        self.assertEqual(len(login.calls), 2)
        self.assertEqual(h.sleeps, [4.0])
        self.assertEqual(h.store.load(JOB_ID)["reloginAttempts"], 1)
        self.assertEqual([c["token"] for c in h.portal.list_calls], ["old-token", "fresh-token-1"])

    def test_credential_relogin_failure_remains_terminal_and_capped(self):
        login = ScriptedLogin([RuntimeError("wrong password fixture")])
        coordinator = ReloginCoordinator(login, ttl_seconds=120.0)
        h = self.make(relogin=coordinator)
        h.portal.list_env = PortalEnvelope(300, "expired")
        self.create(h, candidates=[101], token="old-token", relogin=CREDS)
        self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "session_expired")
        self.assertEqual(job["message"], "门户会话已失效，自动续登未成功")
        self.assertEqual(len(login.calls), 1)
        self.assertEqual(h.sleeps, [])
        self.assertEqual(h.portal.submit_calls, [])

    def test_submit_network_uncertain_is_never_retried_even_after_read_recovery(self):
        h = self.make()
        h.portal.list_script = [PortalNetworkError("offline"), ok_seats(101)]
        h.portal.submit_script = [PortalNetworkError("submit-timeout")]
        self.create(h, candidates=[101])
        self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "uncertain")
        self.assertEqual(h.sleeps, [4.0])
        self.assertEqual(len(h.portal.list_calls), 2)
        self.assertEqual(len(h.portal.submit_calls), 1)
        self.assertEqual(job["attempts"], [{"seatId": 101, "stage": "submit", "outcome": "network_uncertain"}])
        self.assertEqual(h.scheduler.run_due_once(h.clock.now + 60_000), [])
        self.assertEqual(len(h.portal.submit_calls), 1)


class RetryCancellationTests(unittest.TestCase):
    def make(self, **kwargs) -> Harness:
        h = Harness(**kwargs)
        self.addCleanup(h.cleanup)
        return h

    def create(self, h: Harness, **overrides):
        overrides.setdefault("job_id", JOB_ID)
        overrides.setdefault("secret", SECRET)
        return h.scheduler.create(make_create_body(now=h.clock.now, **overrides))

    def test_cancel_during_window_wait_stops_promptly(self):
        h = self.make(scheduler_kwargs={"window_retry_sec": 60.0, "window_poll_sec": 3.0})
        h.portal.list_env = PortalEnvelope(0, "", [seat(101, status="disabled")])
        self.create(h, candidates=[101])
        sleeps = {"count": 0}

        def on_sleep(seconds):
            sleeps["count"] += 1
            if sleeps["count"] == 2:
                result = h.scheduler.cancel(
                    {"ts": h.clock.now, "jobId": JOB_ID, "jobSecret": SECRET},
                    now_ms=h.clock.now,
                )
                self.assertEqual(result["job"]["state"], "canceled")

        h.on_sleep = on_sleep
        self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "canceled")
        self.assertEqual(h.sleeps, [3.0, 3.0])
        self.assertEqual(len(h.portal.list_calls), 2)
        self.assertEqual(h.portal.submit_calls, [])
        for entry in job["steps"]:
            self.assertNotIn(entry["status"], ("pending", "running"))

    def test_cancel_during_network_backoff_stops_without_terminal_error(self):
        h = self.make(scheduler_kwargs={"net_retry_sec": 60.0})
        h.portal.list_env = PortalNetworkError("offline")
        self.create(h, candidates=[101])

        def on_sleep(seconds):
            h.scheduler.cancel(
                {"ts": h.clock.now, "jobId": JOB_ID, "jobSecret": SECRET},
                now_ms=h.clock.now,
            )

        h.on_sleep = on_sleep
        self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "canceled")
        self.assertEqual(h.sleeps, [4.0])
        self.assertEqual(len(h.portal.list_calls), 1)
        self.assertEqual(h.portal.submit_calls, [])


if __name__ == "__main__":
    unittest.main()
