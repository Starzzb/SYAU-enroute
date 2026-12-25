"""Shared fixtures for the seat scheduler tests.  No real portal calls."""

from __future__ import annotations

import base64
import copy
import sys
import tempfile
import threading
from contextlib import contextmanager
from pathlib import Path
from typing import Any, Callable, Iterator

HERE = Path(__file__).resolve().parent
PKG_DIR = HERE.parent
if str(PKG_DIR) not in sys.path:
    sys.path.insert(0, str(PKG_DIR))
if str(HERE) not in sys.path:
    sys.path.insert(0, str(HERE))

from crypto_envelope import (  # noqa: E402
    KID,
    build_request_envelope,
    load_public_key_spki_b64,
    public_spki_b64,
)
from portal import PortalApiError, PortalEnvelope, PortalHttpError, PortalNetworkError  # noqa: E402
from scheduler import SeatScheduler  # noqa: E402
from store import EncryptedJobStore  # noqa: E402

PACKAGE_ASSET = PKG_DIR / "assets" / "library_captcha_q8.bin"
REPO_ROOT = PKG_DIR.parents[1]
APP_ASSET = REPO_ROOT / "app" / "src" / "main" / "assets" / "library_captcha_q8.bin"
FIXTURE_DIR = REPO_ROOT / "app" / "src" / "test" / "resources" / "library"
MASTER_KEY = bytes(range(32))
NOW_MS = 1_800_000_000_000  # fixed test clock (not related to real dates)
TEST_DATE = "20261222"
BEGIN_TIME = "2026-12-22 08:00:00"
END_TIME = "2026-12-22 09:00:00"


class Clock:
    def __init__(self, now: int = NOW_MS):
        self.now = int(now)
        self.mono_value = float(self.now) / 1000.0

    def __call__(self) -> int:
        return self.now

    def mono(self) -> float:
        return self.mono_value

    def advance(self, ms: int) -> int:
        self.now += int(ms)
        self.mono_value += float(ms) / 1000.0
        return self.now

    def tick_seconds(self, seconds: float) -> None:
        ms = int(round(float(seconds) * 1000.0))
        self.now += ms
        self.mono_value += float(seconds)


def make_secret(fill: int = 0x5A) -> str:
    return base64.urlsafe_b64encode(bytes([fill]) * 32).rstrip(b"=").decode("ascii")


def make_create_body(
    *,
    now: int = NOW_MS,
    job_id: str = "job-00000001",
    secret: str | None = None,
    token: str = "fixture-token-not-real",
    acc_no: int = 2024000000,
    room_id: int = 1001,
    date: str = TEST_DATE,
    begin_time: str = BEGIN_TIME,
    end_time: str = END_TIME,
    run_at: int | None = None,
    candidates: list[int] | None = None,
    test_name: str = "",
    memo: str = "",
    relogin: dict[str, Any] | None = None,
    time_options: list[dict[str, Any]] | None = None,
) -> dict[str, Any]:
    plan: dict[str, Any] = {
        "roomId": room_id,
        "date": date,
        "beginTime": begin_time,
        "endTime": end_time,
        "runAt": now if run_at is None else run_at,
        "candidateDevIds": [101, 102] if candidates is None else candidates,
        "testName": test_name,
        "memo": memo,
    }
    if time_options is not None:
        plan["timeOptions"] = copy.deepcopy(time_options)
    body: dict[str, Any] = {
        "ts": now,
        "token": token,
        "accNo": acc_no,
        "jobId": job_id,
        "jobSecret": secret if secret is not None else make_secret(),
        "plan": plan,
    }
    if relogin is not None:
        body["relogin"] = copy.deepcopy(relogin)
    return body


def seat(dev_id: int, rule_id: int = 7001, **extra: Any) -> dict[str, Any]:
    item: dict[str, Any] = {"devId": dev_id, "resvRule": {"ruleId": rule_id}, "status": "available"}
    item.update(extra)
    return item


class FakePortal:
    """Scripted PortalClient-shaped double; records every call."""

    def __init__(self) -> None:
        self.ocr_script: list[Any] = []
        self.ocr_default: Any = "ABCD"
        self.list_env: PortalEnvelope | Exception = PortalEnvelope(
            0, "", [seat(101), seat(102)]
        )
        self.list_script: list[Any] = []
        self.list_hook: Callable[[], None] | None = None
        self.tips_script: list[Any] = []
        self.tips_default: Any = PortalEnvelope(0, "", {})
        self.tips_hook: Callable[[int], None] | None = None
        self.captcha_script: list[Any] = []
        self.captcha_counter = 0
        self.captcha_hook: Callable[[], None] | None = None
        self.submit_script: list[Any] = []
        self.submit_default: Any = PortalEnvelope(0, "ok", None)
        self.submit_hook: Callable[[int, int], None] | None = None
        self.list_calls: list[dict[str, Any]] = []
        self.tips_calls: list[dict[str, Any]] = []
        self.fetch_calls: list[dict[str, Any]] = []
        self.submit_calls: list[dict[str, Any]] = []
        self.ocr_calls: list[bytes] = []
        # Mirror PortalClient.exclusive(): the captcha JPEG, its OCR and the
        # following POST must be one non-interleaved cookie session.
        self._exclusive_lock = threading.RLock()
        self._exclusive_depth = 0
        self.exclusive_entries = 0
        self.exclusive_violations = 0

    @contextmanager
    def exclusive(self) -> Iterator[None]:
        with self._exclusive_lock:
            self._exclusive_depth += 1
            self.exclusive_entries += 1
            try:
                yield
            finally:
                self._exclusive_depth -= 1

    def _note_exclusive_use(self) -> None:
        if self._exclusive_depth <= 0:
            self.exclusive_violations += 1

    @property
    def ocr(self) -> Callable[[bytes], Any]:
        return self.recognize

    def recognize(self, image: bytes) -> Any:
        self._note_exclusive_use()
        self.ocr_calls.append(bytes(image))
        if self.ocr_script:
            value = self.ocr_script.pop(0)
            if isinstance(value, Exception):
                raise value
            return value
        return self.ocr_default

    @staticmethod
    def _next(script: list[Any], default: Any) -> Any:
        value = script.pop(0) if script else default
        if isinstance(value, Exception):
            raise value
        return copy.deepcopy(value)

    def list_seats(self, token: str, room_id: int, date: str) -> PortalEnvelope:
        self.list_calls.append({"token": token, "roomId": room_id, "date": date})
        if self.list_hook is not None:
            self.list_hook()
        return self._next_list()

    def _next_list(self) -> PortalEnvelope:
        return self._next(self.list_script, self.list_env)

    def get_tips(self, token: str, dev_id: int, rule_id: int, choose_begin_time: str) -> PortalEnvelope:
        self.tips_calls.append(
            {"token": token, "devId": dev_id, "ruleId": rule_id, "chooseBeginTime": choose_begin_time}
        )
        if self.tips_hook is not None:
            self.tips_hook(dev_id)
        return self._next(self.tips_script, self.tips_default)

    def fetch_captcha(self, token: str) -> bytes:
        self._note_exclusive_use()
        self.captcha_counter += 1
        self.fetch_calls.append({"token": token, "seq": self.captcha_counter})
        if self.captcha_hook is not None:
            self.captcha_hook()
        if self.captcha_script:
            value = self.captcha_script.pop(0)
            if isinstance(value, Exception):
                raise value
            return bytes(value)
        return b"\xff\xd8\xff\xe0fixture-captcha-" + str(self.captcha_counter).encode("ascii")

    def submit(
        self,
        token: str,
        acc_no: int,
        begin_time: str,
        end_time: str,
        title: str,
        captcha: str,
        dev_id: int,
        memo: str,
    ) -> PortalEnvelope:
        self._note_exclusive_use()
        self.submit_calls.append(
            {
                "token": token,
                "accNo": acc_no,
                "beginTime": begin_time,
                "endTime": end_time,
                "title": title,
                "captcha": captcha,
                "devId": dev_id,
                "memo": memo,
            }
        )
        if self.submit_hook is not None:
            self.submit_hook(dev_id, len(self.submit_calls))
        return self._next(self.submit_script, self.submit_default)


class Harness:
    def __init__(
        self,
        portal: FakePortal | None = None,
        now: int = NOW_MS,
        scheduler_cls: type[SeatScheduler] = SeatScheduler,
        relogin: Any | None = None,
        scheduler_kwargs: dict[str, Any] | None = None,
    ):
        self._tmp = tempfile.TemporaryDirectory(prefix="seat_sched_test_")
        self.tmp_path = Path(self._tmp.name)
        self.data_dir = self.tmp_path / "data"
        self.store = EncryptedJobStore(self.data_dir, MASTER_KEY)
        self.clock = Clock(now)
        self.portal = portal if portal is not None else FakePortal()
        self.sleeps: list[float] = []
        self.on_sleep: Callable[[float], None] | None = None

        def fake_sleep(seconds: float) -> None:
            self.sleeps.append(float(seconds))
            if self.on_sleep is not None:
                self.on_sleep(float(seconds))
            self.clock.tick_seconds(float(seconds))

        kwargs: dict[str, Any] = {
            "ocr": self.portal.recognize,
            "now_ms": self.clock,
            "mono": self.clock.mono,
            "sleep": fake_sleep,
            # The virtual clock is advanced by fake_sleep, so one call per wait
            # is enough to exercise the full 120 s budget in milliseconds.
            "wait_slice": 1e9,
            "retention_ms": 24 * 60 * 60 * 1000,
            "relogin": relogin,
        }
        if scheduler_kwargs:
            kwargs.update(scheduler_kwargs)
        self.scheduler = scheduler_cls(self.store, self.portal, **kwargs)

    def cleanup(self) -> None:
        self._tmp.cleanup()

    def create(self, **overrides: Any) -> dict[str, Any]:
        body = make_create_body(now=self.clock.now, **overrides)
        return self.scheduler.create(body, now_ms=self.clock.now)

    def status(self, job_id: str, secret: str) -> dict[str, Any]:
        return self.scheduler.status(
            {"ts": self.clock.now, "jobId": job_id, "jobSecret": secret}, now_ms=self.clock.now
        )


def envelope_for(public_key: Any, action: str, body: dict[str, Any]):
    return build_request_envelope(public_key, action, body)
