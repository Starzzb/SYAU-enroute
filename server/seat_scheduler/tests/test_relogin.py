"""Fake-transport tests for explicitly opted-in session renewal.

No real account, credential, portal, or CAS endpoint is contacted here.
"""

from __future__ import annotations

import json
import threading
import time
import unittest

import helpers
from helpers import (
    BEGIN_TIME,
    END_TIME,
    NOW_MS,
    FakePortal,
    Harness,
    PortalApiError,
    PortalEnvelope,
    PortalNetworkError,
    make_secret,
    seat,
)
from relogin import ReloginCoordinator, ReloginSession
from scheduler import RequestError


SECRET = make_secret(0x67)
JOB_ID = "job-00000001"
CREDS = {
    "enabled": True,
    "username": "fixture-user",
    "password": "fixture-pass-not-real",
}


def ok_list(*seats: int) -> PortalEnvelope:
    return PortalEnvelope(0, "", [seat(dev_id) for dev_id in (seats or (101,))])


class ScriptedLogin:
    def __init__(self, results):
        self.results = list(results)
        self.calls = []
        self.hook = None
        self.started = threading.Event()
        self.release = None

    def __call__(self, username: str, password: str):
        self.calls.append((username, password))
        self.started.set()
        if self.hook is not None:
            self.hook()
        if self.release is not None:
            if not self.release.wait(5):
                raise TimeoutError("fixture login gate not released")
        value = self.results.pop(0) if self.results else None
        if isinstance(value, BaseException):
            raise value
        return value


class TokenRejectingPortal(FakePortal):
    """First captcha GET for the old token reports portal business code 300."""

    def __init__(self, old_token: str):
        super().__init__()
        self.old_token = old_token

    def fetch_captcha(self, token: str) -> bytes:
        if token == self.old_token:
            self.captcha_counter += 1
            self.fetch_calls.append({"token": token, "seq": self.captcha_counter})
            raise PortalApiError(300, "fixture-session-expired")
        return super().fetch_captcha(token)


class ReloginBase(unittest.TestCase):
    def harness(self, results=None, portal=None):
        login = ScriptedLogin(results if results is not None else [ReloginSession("fresh-token-1")])
        coordinator = ReloginCoordinator(login, ttl_seconds=120.0)
        h = Harness(portal=portal, relogin=coordinator)
        self.addCleanup(h.cleanup)
        return h, login, coordinator

    def create(self, h, *, token="old-token", relogin=CREDS, candidates=None):
        created = h.create(
            job_id=JOB_ID,
            secret=SECRET,
            token=token,
            candidates=[101, 102] if candidates is None else candidates,
            relogin=relogin,
        )
        self.assertTrue(created["ok"], created)
        return created

    def assert_no_portal_secret(self, h, value, *, absent=()):
        stored = h.store.load(JOB_ID)
        self.assertIsNotNone(stored)
        raw = (h.data_dir / (JOB_ID + ".json")).read_text(encoding="utf-8")
        status = h.status(JOB_ID, SECRET)
        serialized = json.dumps(status, ensure_ascii=False)
        for secret in absent:
            self.assertNotIn(secret, raw)
            self.assertNotIn(secret, serialized)
            self.assertNotIn(secret, json.dumps(stored, ensure_ascii=False, default=str))
        for forbidden in ("password", "username", "relogin", "token", "accNo", "jobSecret"):
            self.assertNotIn(forbidden, serialized)


class ReloginSchedulerTests(ReloginBase):
    def test_list_code300_relogins_then_succeeds_with_fresh_token(self):
        h, login, _ = self.harness([ReloginSession("fresh-token-1")])
        h.portal.list_script = [PortalEnvelope(300, "fixture-expired"), ok_list(101)]
        self.create(h)
        self.assertEqual(h.scheduler.run_due_once(), [JOB_ID])
        self.assertEqual(login.calls, [(CREDS["username"], CREDS["password"])])
        self.assertEqual([c["token"] for c in h.portal.list_calls], ["old-token", "fresh-token-1"])
        self.assertEqual([c["token"] for c in h.portal.tips_calls], ["fresh-token-1"])
        self.assertEqual([c["token"] for c in h.portal.fetch_calls], ["fresh-token-1"])
        self.assertEqual([c["token"] for c in h.portal.submit_calls], ["fresh-token-1"])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "success")
        # The list call has no candidate seat yet, so only the final accepted
        # submit is recorded in the sanitized attempt list.
        self.assertEqual(job["attempts"], [{"seatId": 101, "stage": "submit", "outcome": "accepted"}])
        stored = h.store.load(JOB_ID)
        self.assertEqual(stored["reloginAttempts"], 1)
        self.assert_no_portal_secret(
            h, job,
            absent=("old-token", "fresh-token-1", CREDS["password"], CREDS["username"], str(SECRET)),
        )
        self.assertNotIn("token", stored)
        self.assertNotIn("relogin", stored)
        self.assertNotIn("accNo", stored)

    def test_tips_code300_relogins_and_retries_same_candidate(self):
        h, login, _ = self.harness([ReloginSession("fresh-token-1")])
        h.portal.tips_script = [PortalEnvelope(300, "fixture-expired"), PortalEnvelope(0, "")]
        self.create(h)
        h.scheduler.run_due_once()
        self.assertEqual(len(login.calls), 1)
        self.assertEqual([c["token"] for c in h.portal.tips_calls], ["old-token", "fresh-token-1"])
        self.assertEqual([c["devId"] for c in h.portal.tips_calls], [101, 101])
        self.assertEqual([c["token"] for c in h.portal.submit_calls], ["fresh-token-1"])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "success")
        self.assertEqual(job["attempts"][0], {"seatId": 101, "stage": "session", "outcome": "session_expired"})

    def test_captcha_code300_relogins_before_ocr_and_submit(self):
        portal = TokenRejectingPortal("old-token")
        h, login, _ = self.harness([ReloginSession("fresh-token-1")], portal=portal)
        self.create(h)
        h.scheduler.run_due_once()
        self.assertEqual(len(login.calls), 1)
        self.assertEqual([c["token"] for c in portal.fetch_calls], ["old-token", "fresh-token-1"])
        self.assertEqual(len(portal.ocr_calls), 1)
        self.assertEqual([c["token"] for c in portal.submit_calls], ["fresh-token-1"])
        self.assertEqual(h.status(JOB_ID, SECRET)["job"]["state"], "success")

    def test_submit_code300_only_retries_after_new_token(self):
        h, login, _ = self.harness([ReloginSession("fresh-token-1")])
        h.portal.submit_script = [PortalEnvelope(300, "fixture-expired"), PortalEnvelope(0, "")]
        self.create(h, token="old-token")
        h.scheduler.run_due_once()
        self.assertEqual(len(login.calls), 1)
        self.assertEqual([c["token"] for c in h.portal.submit_calls], ["old-token", "fresh-token-1"])
        self.assertEqual([c["devId"] for c in h.portal.submit_calls], [101, 101])
        self.assertEqual([c["captcha"] for c in h.portal.submit_calls], ["ABCD", "ABCD"])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "success")
        self.assertEqual(job["attempts"][-1], {"seatId": 101, "stage": "submit", "outcome": "accepted"})

    def test_same_token_from_login_is_not_retried_and_secrets_are_erased(self):
        h, login, _ = self.harness([ReloginSession("old-token")])
        h.portal.submit_script = [PortalEnvelope(300, "fixture-expired"), PortalEnvelope(0, "")]
        self.create(h)
        h.scheduler.run_due_once()
        self.assertEqual(len(login.calls), 1)
        self.assertEqual(len(h.portal.submit_calls), 1)
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "session_expired")
        self.assertEqual(job["message"], "门户会话已失效，自动续登未成功")
        self.assert_no_portal_secret(
            h, job, absent=("old-token", CREDS["password"], CREDS["username"], str(SECRET))
        )

    def test_login_failure_is_terminal_and_fixed_message_no_echo(self):
        h, login, _ = self.harness([RuntimeError("fixture-secret-detail-must-not-escape")])
        h.portal.list_script = [PortalEnvelope(300, "fixture-expired")]
        self.create(h)
        h.scheduler.run_due_once()
        self.assertEqual(len(login.calls), 1)
        self.assertEqual(h.portal.submit_calls, [])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "session_expired")
        self.assertEqual(job["message"], "门户会话已失效，自动续登未成功")
        self.assertEqual(job["attempts"], [])
        self.assert_no_portal_secret(h, job, absent=("old-token", CREDS["password"], CREDS["username"]))
        self.assertNotIn("fixture-secret-detail-must-not-escape", json.dumps(job, ensure_ascii=False))

    def test_automatic_relogin_attempts_are_capped_at_three(self):
        results = [ReloginSession("fresh-token-1"), ReloginSession("fresh-token-2"), ReloginSession("fresh-token-3")]
        h, login, _ = self.harness(results)
        h.portal.submit_script = [PortalEnvelope(300, "fixture-expired") for _ in range(4)]
        self.create(h)
        h.scheduler.run_due_once()
        self.assertEqual(len(login.calls), 3)
        self.assertEqual([c["token"] for c in h.portal.submit_calls], ["old-token", "fresh-token-1", "fresh-token-2", "fresh-token-3"])
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "session_expired")
        self.assertEqual(job["message"], "门户会话已失效，自动续登未成功")
        self.assertEqual(h.store.load(JOB_ID)["reloginAttempts"], 3)

    def test_persisted_attempt_cap_is_honored_on_restart(self):
        h, login, _ = self.harness([ReloginSession("fresh-token-1")])
        h.portal.list_script = [PortalEnvelope(300, "fixture-expired")]
        self.create(h)
        job = h.store.load(JOB_ID)
        job["reloginAttempts"] = 3
        h.store.save(JOB_ID, job)
        h.scheduler.run_due_once()
        self.assertEqual(login.calls, [])
        self.assertEqual(h.status(JOB_ID, SECRET)["job"]["state"], "session_expired")

    def test_without_relogin_opt_in_code300_still_expires_without_login(self):
        h, login, coordinator = self.harness()
        h.portal.list_script = [PortalEnvelope(300, "fixture-expired")]
        self.create(h, relogin=None)
        h.scheduler.run_due_once()
        self.assertEqual(login.calls, [])
        self.assertEqual(h.portal.submit_calls, [])
        self.assertEqual(h.status(JOB_ID, SECRET)["job"]["state"], "session_expired")
        self.assertIsNone(h.store.load(JOB_ID).get("relogin"))

    def test_network_uncertain_submit_does_not_trigger_relogin_or_retry(self):
        h, login, _ = self.harness()
        h.portal.submit_script = [PortalNetworkError("fixture-timeout")]
        self.create(h)
        with self.assertLogs("enroute.seat", level="WARNING") as captured:
            h.scheduler.run_due_once()
        self.assertEqual(login.calls, [])
        self.assertEqual(len(h.portal.submit_calls), 1)
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "uncertain")
        self.assertEqual(job["attempts"][-1], {"seatId": 101, "stage": "submit", "outcome": "network_uncertain"})
        self.assert_no_portal_secret(
            h, job, absent=("old-token", CREDS["username"], CREDS["password"], str(SECRET))
        )
        self.assertNotIn("token", h.store.load(JOB_ID))
        self.assertNotIn("relogin", h.store.load(JOB_ID))
        self.assertNotIn("accNo", h.store.load(JOB_ID))
        log_text = "\n".join(captured.output)
        self.assertIn("submit_outcome_unknown:PortalNetworkError", log_text)
        self.assertNotIn(CREDS["username"], log_text)
        self.assertNotIn(CREDS["password"], log_text)
        self.assertNotIn("old-token", log_text)
        self.assertNotIn("fixture-timeout", log_text)

    def test_cancel_scheduled_job_scrubs_credentials_before_any_portal_call(self):
        h, login, _ = self.harness()
        self.create(h)
        cancelled = h.scheduler.cancel(
            {"ts": h.clock.now, "jobId": JOB_ID, "jobSecret": SECRET},
            now_ms=h.clock.now,
        )
        self.assertEqual(cancelled["job"]["state"], "canceled")
        stored = h.store.load(JOB_ID)
        for key in ("token", "relogin", "accNo"):
            self.assertNotIn(key, stored)
        self.assertEqual(h.portal.list_calls, [])
        self.assertEqual(h.portal.submit_calls, [])
        self.assertEqual(login.calls, [])
        self.assert_no_portal_secret(
            h, cancelled["job"], absent=("old-token", CREDS["username"], CREDS["password"], str(SECRET))
        )

    def test_pre_submit_read_failure_scrubs_credentials_and_never_logs_them(self):
        h, login, _ = self.harness()
        h.portal.list_env = PortalNetworkError("fixture-private-transport-detail")
        self.create(h)
        with self.assertLogs("enroute.seat", level="WARNING") as captured:
            h.scheduler.run_due_once()
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "error")
        self.assertEqual(job["message"], "执行失败，请稍后重试")
        self.assertEqual(h.portal.submit_calls, [])
        self.assertEqual(login.calls, [])
        stored = h.store.load(JOB_ID)
        for key in ("token", "relogin", "accNo"):
            self.assertNotIn(key, stored)
        self.assert_no_portal_secret(
            h, job, absent=("old-token", CREDS["username"], CREDS["password"], str(SECRET))
        )
        log_text = "\n".join(captured.output)
        self.assertIn("list_seats_failed:PortalNetworkError", log_text)
        self.assertNotIn("fixture-private-transport-detail", log_text)
        self.assertNotIn(CREDS["password"], log_text)
        self.assertNotIn(CREDS["username"], log_text)

    def test_exhausted_candidates_scrub_credentials(self):
        h, login, _ = self.harness()
        h.portal.list_env = PortalEnvelope(0, "", [seat(101, status="closed")])
        self.create(h, candidates=[101])
        h.scheduler.run_due_once()
        job = h.status(JOB_ID, SECRET)["job"]
        self.assertEqual(job["state"], "exhausted")
        self.assertEqual(job["attempts"], [{"seatId": 101, "stage": "rule", "outcome": "rule_refused"}])
        self.assertEqual(h.portal.submit_calls, [])
        self.assertEqual(login.calls, [])
        stored = h.store.load(JOB_ID)
        for key in ("token", "relogin", "accNo"):
            self.assertNotIn(key, stored)
        self.assert_no_portal_secret(
            h, job, absent=("old-token", CREDS["username"], CREDS["password"], str(SECRET))
        )


class ReloginValidationTests(ReloginBase):
    def test_explicit_opt_out_is_accepted_but_does_not_enable_relogin(self):
        h, login, _ = self.harness()
        self.create(h, relogin={"enabled": False})
        self.assertIsNone(h.store.load(JOB_ID).get("relogin"))

    def test_create_rejects_malformed_or_oversized_relogin(self):
        bad_values = [
            True,
            "yes",
            [],
            {},
            {"enabled": 1, "username": "fixture-user", "password": "fixture-pass-not-real"},
            {"enabled": True, "username": "fixture-user"},
            {"enabled": True, "username": "fixture-user", "password": "fixture-pass-not-real", "extra": 1},
            {"enabled": True, "username": "", "password": "fixture-pass-not-real"},
            {"enabled": True, "username": "fixture user", "password": "fixture-pass-not-real"},
            {"enabled": True, "username": "u" * 65, "password": "fixture-pass-not-real"},
            {"enabled": True, "username": "fixture-user", "password": ""},
            {"enabled": True, "username": "fixture-user", "password": "p" * 257},
            {"enabled": True, "username": "fixture-user", "password": "fixture\u0000pass"},
            {"enabled": False, "username": "fixture-user", "password": "fixture-pass-not-real"},
        ]
        for value in bad_values:
            with self.subTest(value=value):
                h, login, _ = self.harness()
                with self.assertRaises(RequestError) as raised:
                    h.create(job_id=JOB_ID, secret=SECRET, relogin=value)
                self.assertEqual(str(raised.exception), "invalid_request")
                self.assertEqual(login.calls, [])
                self.assertIsNone(h.store.load(JOB_ID))

    def test_relogin_create_response_never_echoes_credentials(self):
        h, _, _ = self.harness()
        result = self.create(h)
        dumped = json.dumps(result, ensure_ascii=False)
        self.assertNotIn(CREDS["username"], dumped)
        self.assertNotIn(CREDS["password"], dumped)
        self.assertNotIn("relogin", dumped)
        self.assertEqual(set(result["job"]), {"id", "state", "runAt"})


class ReloginCoordinatorTests(unittest.TestCase):
    def test_two_waiters_share_one_login_and_one_session(self):
        login = ScriptedLogin([ReloginSession("fresh-token-shared")])
        gate = threading.Event()
        login.release = gate
        coordinator = ReloginCoordinator(login, ttl_seconds=120.0)
        results = []
        errors = []
        activate_calls = []

        def login_with_activate(username, password):
            login.started.set()
            gate.wait(5)
            login.calls.append((username, password))
            return ReloginSession("fresh-token-shared", activate=lambda: activate_calls.append(1))
        login.hook = None
        login.release = None
        coordinator = ReloginCoordinator(login_with_activate, ttl_seconds=120.0)

        def call(rejected):
            try:
                results.append(coordinator.reauthenticate("fixture-user", "fixture-pass-not-real", rejected))
            except BaseException as exc:  # pragma: no cover - diagnostic path
                errors.append(exc)
        first = threading.Thread(target=call, args=("token-a",))
        first.start()
        self.assertTrue(login.started.wait(2), "first login did not start")
        # A second caller arrives while the first login is still in flight.
        # It blocks on the coordinator mutex and then consumes the cached result.
        second = threading.Thread(target=call, args=("token-b",))
        second.start()
        time.sleep(0.05)
        gate.set()
        first.join(5)
        second.join(5)
        self.assertEqual(errors, [])
        self.assertEqual(results, ["fresh-token-shared", "fresh-token-shared"])
        self.assertEqual(len(activate_calls), 2)
        self.assertEqual(login.calls, [("fixture-user", "fixture-pass-not-real")])

    def test_failed_login_is_shared_only_for_same_rejected_token_and_ttl_expires(self):
        now = [100.0]
        calls = []
        should_succeed = [False, False, True]

        def login(username, password):
            calls.append((username, password))
            return ReloginSession("fresh-token-ttl") if should_succeed.pop(0) else None

        coordinator = ReloginCoordinator(login, ttl_seconds=10.0, mono=lambda: now[0])
        self.assertIsNone(coordinator.reauthenticate("fixture-user", "pw", "same-old"))
        self.assertIsNone(coordinator.reauthenticate("fixture-user", "pw", "same-old"))
        self.assertEqual(len(calls), 1)
        now[0] += 1
        self.assertIsNone(coordinator.reauthenticate("fixture-user", "pw", "other-old"))
        self.assertEqual(len(calls), 2)
        now[0] += 11
        self.assertEqual(coordinator.reauthenticate("fixture-user", "pw", "other-old"), "fresh-token-ttl")
        self.assertEqual(len(calls), 3)

    def test_invalid_token_shapes_never_become_success_and_repr_hides_secrets(self):
        coordinator = ReloginCoordinator(lambda u, p: ReloginSession("bad token with spaces"))
        self.assertIsNone(coordinator.reauthenticate("fixture-user", "fixture-pass-not-real", "old"))
        session = ReloginSession("fresh-token-repr")
        self.assertNotIn("fresh-token-repr", repr(session))
        self.assertNotIn("fixture-pass-not-real", repr(coordinator))

    def test_coordinator_metadata_does_not_expose_password_next_to_key(self):
        coordinator = ReloginCoordinator(lambda u, p: ReloginSession("fresh-token-key"))
        self.assertEqual(coordinator.reauthenticate("fixture-user", "fixture-pass-unique", "old"), "fresh-token-key")
        keys = list(coordinator._entries.keys())
        self.assertEqual(len(keys), 1)
        self.assertIsInstance(keys[0], bytes)
        self.assertNotIn(b"fixture-pass-unique", keys[0])

    def test_activation_never_runs_while_coordinator_mutex_is_held(self):
        observed = []
        coordinator_holder = []

        def activate():
            # If this were called under the coordinator mutex, the nonblocking
            # acquire would fail.  Portal's RLock is taken in production here.
            acquired = coordinator_holder[0]._lock.acquire(blocking=False)
            observed.append(acquired)
            if acquired:
                coordinator_holder[0]._lock.release()

        coordinator = ReloginCoordinator(
            lambda u, p: ReloginSession("fresh-token-lock", activate=activate)
        )
        coordinator_holder.append(coordinator)
        self.assertEqual(coordinator.reauthenticate("fixture-user", "fixture-pass", "old"), "fresh-token-lock")
        self.assertEqual(observed, [True])

    def test_failed_cookie_activation_is_negatively_cached_without_reuse(self):
        calls = []
        activations = []

        def login(u, p):
            calls.append((u, p))

            def fail():
                activations.append(1)
                raise RuntimeError("fixture-cookie-bind-failed")

            return ReloginSession("fresh-token-not-bindable", activate=fail)

        coordinator = ReloginCoordinator(login, ttl_seconds=120.0)
        self.assertIsNone(coordinator.reauthenticate("fixture-user", "fixture-pass", "old"))
        self.assertIsNone(coordinator.reauthenticate("fixture-user", "fixture-pass", "old"))
        self.assertEqual(len(calls), 1)
        self.assertEqual(len(activations), 1)

    def test_portal_mutex_and_coordinator_mutex_have_no_lock_order_inversion(self):
        # Reproduce the cross-job ordering: caller A holds the portal mutex
        # and asks the coordinator for a token; caller B is inside the
        # coordinator's login (holding its mutex) and its session activation
        # needs the portal mutex.  Activation must wait outside our mutex so
        # A can enter the coordinator and make progress once B releases it.
        portal_mutex = threading.RLock()
        b_in_login = threading.Event()
        release_b = threading.Event()
        a_logged_in = threading.Event()
        b_results = []
        a_results = []
        failures = []

        def adopt_cookie_jar():
            with portal_mutex:
                return True

        def login(username, password):
            if username == "fixture-user-b":
                b_in_login.set()
                if not release_b.wait(5):
                    raise TimeoutError("fixture-test-gate")
                return ReloginSession("fresh-token-b", activate=adopt_cookie_jar)
            a_logged_in.set()
            return ReloginSession("fresh-token-a", activate=adopt_cookie_jar)

        coordinator = ReloginCoordinator(login, ttl_seconds=120.0)

        def call_a():
            try:
                a_results.append(
                    coordinator.reauthenticate("fixture-user-a", "fixture-pass-a", "rejected-a")
                )
            except BaseException as exc:  # pragma: no cover - diagnostic path
                failures.append(exc)

        def call_b():
            try:
                b_results.append(
                    coordinator.reauthenticate("fixture-user-b", "fixture-pass-b", "rejected-b")
                )
            except BaseException as exc:  # pragma: no cover - diagnostic path
                failures.append(exc)

        # A is in a captcha/submit section and asks for reauthentication.
        portal_mutex.acquire()
        b = threading.Thread(target=call_b)
        b.start()
        try:
            self.assertTrue(b_in_login.wait(2), "B did not enter login")
            a = threading.Thread(target=call_a)
            a.start()
            release_b.set()
            # Only A's login (after acquiring the released coordinator mutex)
            # can set this while we keep the portal mutex blocked.  The old
            # implementation held the coordinator mutex across activation and
            # deadlocked here.
            self.assertTrue(a_logged_in.wait(3), "A could not enter coordinator: lock inversion")
        finally:
            portal_mutex.release()
        a.join(5)
        b.join(5)
        self.assertFalse(a.is_alive())
        self.assertFalse(b.is_alive())
        self.assertEqual(failures, [])
        self.assertEqual(a_results, ["fresh-token-a"])
        self.assertEqual(b_results, ["fresh-token-b"])


if __name__ == "__main__":
    unittest.main()
