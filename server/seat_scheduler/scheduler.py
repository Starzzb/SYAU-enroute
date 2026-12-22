"""Durable, conservative seat-reservation job scheduler.

Only this module decides whether a reservation POST may be sent.  Every POST
is gated by a persisted ``phase = "submitting"`` marker and a per-job lock;
a crash or network ambiguity after that marker is never retried.
"""

from __future__ import annotations

import base64
import binascii
import hashlib
import hmac
import logging
import re
import secrets
import threading
import time
import uuid
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime
from typing import Any, Callable

try:  # package import
    from .portal import (
        PortalApiError,
        PortalClient,
        PortalEnvelope,
        PortalError,
        PortalFormatError,
        is_captcha_rejection,
        parse_seat_list,
    )
    from .store import EncryptedJobStore, StoreCorruptError, StoreError
except ImportError:  # direct execution / flat sys.path (tests, `python server.py`)
    from portal import (
        PortalApiError,
        PortalClient,
        PortalEnvelope,
        PortalError,
        PortalFormatError,
        is_captcha_rejection,
        parse_seat_list,
    )
    from store import EncryptedJobStore, StoreCorruptError, StoreError

JOB_ID_RE = re.compile(r"^[A-Za-z0-9_-]{8,64}$")
JOB_SECRET_RE = re.compile(r"^[A-Za-z0-9_-]{43}$")
DATE_RE = re.compile(r"^\d{8}$")
TIME_RE = re.compile(r"^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:00$")

MAX_CANDIDATES = 12
MAX_TEST_NAME = 100
MAX_MEMO = 50
RUN_AT_MAX_AHEAD_MS = 7 * 24 * 60 * 60 * 1000
RETENTION_MS = 24 * 60 * 60 * 1000
MAX_CAPTCHA_SUBMISSIONS = 3
MAX_INT64 = 9_223_372_036_854_775_807

SCHEDULED = "scheduled"
RUNNING = "running"
RETRYING = "retrying"
SUCCESS = "success"
EXHAUSTED = "exhausted"
SESSION_EXPIRED = "session_expired"
CANCELED = "canceled"
ERROR = "error"
UNCERTAIN = "uncertain"
ACTIVE_STATES = frozenset({SCHEDULED, RUNNING, RETRYING})
TERMINAL_STATES = frozenset({SUCCESS, EXHAUSTED, SESSION_EXPIRED, CANCELED, ERROR, UNCERTAIN})
ALL_STATES = ACTIVE_STATES | TERMINAL_STATES

MESSAGE_SCHEDULED = "计划已创建，等待执行"
MESSAGE_RUNNING = "正在处理预约"
MESSAGE_QUERYING = "正在查询可预约座位"
MESSAGE_RETRYING = "验证码未通过，正在重试"
MESSAGE_SUBMITTING = "正在提交预约"
MESSAGE_SUCCESS = "预约成功"
MESSAGE_EXHAUSTED = "候选座位均已尝试"
MESSAGE_SESSION_EXPIRED = "门户会话已失效，请重新登录 App"
MESSAGE_CANCELED = "已取消"
MESSAGE_ERROR = "执行失败，请稍后重试"
MESSAGE_UNCERTAIN = "提交结果未知，请到门户核实，不会自动重试"
MESSAGE_REQUEUED = "服务重启，重新排队"

_SAFE_STAGES = frozenset({"rule", "tips", "captcha", "submit", "session"})
_SAFE_OUTCOMES = frozenset(
    {"rule_refused", "captcha_tried", "rejected", "accepted", "session_expired", "network_uncertain"}
)
_SAFE_MESSAGES = frozenset(
    {
        MESSAGE_SCHEDULED,
        MESSAGE_RUNNING,
        MESSAGE_QUERYING,
        MESSAGE_RETRYING,
        MESSAGE_SUBMITTING,
        MESSAGE_SUCCESS,
        MESSAGE_EXHAUSTED,
        MESSAGE_SESSION_EXPIRED,
        MESSAGE_CANCELED,
        MESSAGE_ERROR,
        MESSAGE_UNCERTAIN,
        MESSAGE_REQUEUED,
    }
)


class RequestError(Exception):
    """A safe, client-visible error code; never carries request content."""

    def __init__(self, code: str):
        super().__init__(code)
        self.code = code


def _is_int(value: Any) -> bool:
    return type(value) is int


def _valid_secret(value: Any) -> bool:
    if not isinstance(value, str) or not JOB_SECRET_RE.fullmatch(value):
        return False
    try:
        raw = base64.b64decode(value + "=", altchars=b"-_", validate=True)
    except (binascii.Error, ValueError):
        return False
    if len(raw) != 32:
        return False
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode("ascii") == value


def _secret_hash(secret: str) -> str:
    return hashlib.sha256(secret.encode("ascii")).hexdigest()


def _has_control(value: str) -> bool:
    return any(ord(ch) < 0x20 or ord(ch) == 0x7F for ch in value)


def _parse_local_time(value: Any) -> datetime | None:
    if not isinstance(value, str) or not TIME_RE.fullmatch(value):
        return None
    try:
        parsed = datetime.strptime(value, "%Y-%m-%d %H:%M:%S")
    except ValueError:
        return None
    if parsed.strftime("%Y-%m-%d %H:%M:%S") != value:
        return None
    return parsed


def validate_create(body: Any, now_ms: int) -> tuple[dict[str, Any], str | None]:
    """Return (normalized request, jobSecret).

    A client may bring its own pre-created ticket (the current App does), or
    omit both ticket fields and let the server mint one (the original wire
    contract).  Time window is checked by the caller.
    """
    if not isinstance(body, dict):
        raise RequestError("invalid_request")
    base_keys = {"ts", "token", "accNo", "plan"}
    keys = set(body.keys())
    if keys not in (base_keys, base_keys | {"jobId", "jobSecret"}):
        raise RequestError("invalid_request")
    if not _is_int(body["ts"]):
        raise RequestError("invalid_request")
    token = body["token"]
    if not isinstance(token, str) or not (1 <= len(token) <= 4096) or _has_control(token):
        raise RequestError("invalid_request")
    if not _valid_token_ascii(token):
        raise RequestError("invalid_request")
    acc_no = body["accNo"]
    if not _is_int(acc_no) or not (1 <= acc_no <= MAX_INT64):
        raise RequestError("invalid_request")
    if "jobId" in body:
        job_id = body["jobId"]
        if not isinstance(job_id, str) or not JOB_ID_RE.fullmatch(job_id):
            raise RequestError("invalid_request")
        secret = body["jobSecret"]
        if not _valid_secret(secret):
            raise RequestError("invalid_request")
    else:
        job_id = None
        secret = None
    plan = body["plan"]
    if not isinstance(plan, dict):
        raise RequestError("invalid_plan")
    allowed_plan = {"roomId", "date", "beginTime", "endTime", "runAt", "candidateDevIds", "testName", "memo"}
    if not set(plan.keys()).issubset(allowed_plan):
        raise RequestError("invalid_plan")
    required_plan = {"roomId", "date", "beginTime", "endTime", "runAt", "candidateDevIds"}
    if not required_plan.issubset(plan.keys()):
        raise RequestError("invalid_plan")
    room_id = plan["roomId"]
    if not _is_int(room_id) or not (1 <= room_id <= MAX_INT64):
        raise RequestError("invalid_plan")
    date = plan["date"]
    if not isinstance(date, str) or not DATE_RE.fullmatch(date):
        raise RequestError("invalid_plan")
    try:
        date_obj = datetime.strptime(date, "%Y%m%d").date()
    except ValueError as exc:
        raise RequestError("invalid_plan") from exc
    if date_obj.strftime("%Y%m%d") != date:
        raise RequestError("invalid_plan")
    begin = _parse_local_time(plan["beginTime"])
    end = _parse_local_time(plan["endTime"])
    if begin is None or end is None or end <= begin:
        raise RequestError("invalid_plan")
    if begin.date() != date_obj or end.date() != date_obj:
        raise RequestError("invalid_plan")
    run_at = plan["runAt"]
    if not _is_int(run_at) or run_at < 0:
        raise RequestError("invalid_plan")
    candidates = plan["candidateDevIds"]
    if not isinstance(candidates, list) or not (1 <= len(candidates) <= MAX_CANDIDATES):
        raise RequestError("invalid_plan")
    normalized_candidates: list[int] = []
    seen: set[int] = set()
    for item in candidates:
        if not _is_int(item) or not (1 <= item <= MAX_INT64) or item in seen:
            raise RequestError("invalid_plan")
        seen.add(item)
        normalized_candidates.append(item)
    test_name = plan.get("testName", "")
    memo = plan.get("memo", "")
    if not isinstance(test_name, str) or not isinstance(memo, str):
        raise RequestError("invalid_plan")
    if len(test_name) > MAX_TEST_NAME or len(test_name.encode("utf-16-le", "surrogatepass")) // 2 > MAX_TEST_NAME:
        raise RequestError("invalid_plan")
    if len(memo) > MAX_MEMO or len(memo.encode("utf-16-le", "surrogatepass")) // 2 > MAX_MEMO:
        raise RequestError("invalid_plan")
    if _has_control(test_name) or _has_control(memo):
        raise RequestError("invalid_plan")
    normalized = {
        "roomId": room_id,
        "date": date,
        "beginTime": plan["beginTime"],
        "endTime": plan["endTime"],
        "runAt": run_at,
        "candidateDevIds": normalized_candidates,
        "testName": test_name.strip(),
        "memo": memo.strip(),
    }
    return {"token": token, "accNo": acc_no, "jobId": job_id, "plan": normalized}, secret


def _valid_token_ascii(token: str) -> bool:
    return all(0x21 <= ord(ch) <= 0x7E for ch in token)


class SeatScheduler:
    def __init__(
        self,
        store: EncryptedJobStore,
        portal: PortalClient,
        ocr: Callable[[bytes], Any] | None = None,
        *,
        now_ms: Callable[[], int] | None = None,
        retention_ms: int = RETENTION_MS,
        logger: logging.Logger | None = None,
        executor_workers: int = 2,
    ):
        self.store = store
        self.portal = portal
        self.ocr = ocr if ocr is not None else getattr(portal, "ocr", None)
        self._now_ms = now_ms or (lambda: int(time.time() * 1000))
        self._retention_ms = int(retention_ms)
        self._logger = logger or logging.getLogger("enroute.seat")
        self._workers = max(1, int(executor_workers))
        self._locks_guard = threading.Lock()
        self._locks: dict[str, threading.RLock] = {}
        self._submit_lock = threading.Lock()
        self._inflight: set[str] = set()
        self._executor: ThreadPoolExecutor | None = None
        self._dispatcher: threading.Thread | None = None
        self._stop_event = threading.Event()
        self._started = False
        self._last_cleanup = 0.0
        self._poll_interval = 0.25

    # ------------------------------------------------------------------ locks
    def _lock_for(self, job_id: str) -> threading.RLock:
        with self._locks_guard:
            lock = self._locks.get(job_id)
            if lock is None:
                lock = threading.RLock()
                self._locks[job_id] = lock
            return lock

    def _log(self, level: int, job_id: str, note: str) -> None:
        # Only a validated job id and a fixed/error-class note; never bodies,
        # tokens, secrets, envelopes, or portal messages.
        self._logger.log(level, "seat job %s: %s", job_id, note)

    def _load_locked(self, job_id: str) -> dict[str, Any] | None:
        return self.store.load(job_id)

    # ------------------------------------------------------------ public API
    def create(self, body: Any, now_ms: int | None = None) -> dict[str, Any]:
        now = self._now_ms() if now_ms is None else int(now_ms)
        normalized, secret = validate_create(body, now)
        minted_secret: str | None = None
        if normalized["jobId"] is None:
            job_id = str(uuid.uuid4())
            minted_secret = secrets.token_urlsafe(32)
            secret = minted_secret
        else:
            job_id = normalized["jobId"]
        assert isinstance(secret, str)
        secret_hash = _secret_hash(secret)
        lock = self._lock_for(job_id)
        with lock:
            try:
                existing = self._load_locked(job_id)
            except StoreError:
                self._log(logging.ERROR, job_id, "store_unreadable")
                raise RequestError("internal_error") from None
            if existing is not None:
                stored_hash = existing.get("secretHash")
                if not isinstance(stored_hash, str) or not hmac.compare_digest(stored_hash, secret_hash):
                    raise RequestError("invalid_request")
                # Idempotent: return the original job and never mutate its plan.
                return {"ok": True, "job": self._create_view(existing)}
            plan = normalized["plan"]
            run_at = plan["runAt"]
            delta = run_at - now
            if delta < 0 or delta > RUN_AT_MAX_AHEAD_MS:
                raise RequestError("invalid_plan")
            job = {
                "recordVersion": 1,
                "id": job_id,
                "secretHash": secret_hash,
                "state": SCHEDULED,
                "runAt": run_at,
                "createdAt": now,
                "updatedAt": now,
                "currentIndex": 0,
                "total": len(plan["candidateDevIds"]),
                "message": MESSAGE_SCHEDULED,
                "attempts": [],
                "phase": "idle",
                "captchaAttempts": 0,
                "plan": plan,
                "token": normalized["token"],
                "accNo": normalized["accNo"],
            }
            try:
                self.store.save(job_id, job)
            except StoreError:
                self._log(logging.ERROR, job_id, "store_write_failed")
                raise RequestError("internal_error") from None
        view = self._create_view(job)
        if minted_secret is not None:
            # Only a server-minted credential is returned; a caller-supplied
            # ticket secret is never echoed back.
            view["secret"] = minted_secret
        return {"ok": True, "job": view}

    def status(self, body: Any, now_ms: int | None = None) -> dict[str, Any]:
        job_id, secret_hash = self._ticket(body)
        lock = self._lock_for(job_id)
        with lock:
            job = self._authorized_job(job_id, secret_hash)
            return {"ok": True, "job": self._status_view(job)}

    def cancel(self, body: Any, now_ms: int | None = None) -> dict[str, Any]:
        now = self._now_ms() if now_ms is None else int(now_ms)
        job_id, secret_hash = self._ticket(body)
        lock = self._lock_for(job_id)
        with lock:
            job = self._authorized_job(job_id, secret_hash)
            state = job.get("state")
            if state in TERMINAL_STATES:
                # Idempotent; an uncertain submission stays uncertain and is
                # never relabelled as a clean cancellation.
                return {"ok": True, "job": self._status_view(job)}
            if job.get("phase") == "submitting":
                self._append_attempt(job, self._current_seat(job), "submit", "network_uncertain")
                self._set_terminal(job, UNCERTAIN, MESSAGE_UNCERTAIN, now)
            else:
                self._set_terminal(job, CANCELED, MESSAGE_CANCELED, now)
            try:
                self.store.save(job_id, job)
            except StoreError:
                self._log(logging.ERROR, job_id, "store_write_failed")
                raise RequestError("internal_error") from None
            return {"ok": True, "job": self._status_view(job)}

    # -------------------------------------------------------------- views/auth
    def _ticket(self, body: Any) -> tuple[str, str]:
        if not isinstance(body, dict) or not {"ts", "jobId", "jobSecret"}.issubset(body.keys()):
            raise RequestError("invalid_request")
        if set(body.keys() - {"ts", "jobId", "jobSecret"}):
            raise RequestError("invalid_request")
        if not _is_int(body["ts"]):
            raise RequestError("invalid_request")
        job_id = body["jobId"]
        secret = body["jobSecret"]
        if not isinstance(job_id, str) or not JOB_ID_RE.fullmatch(job_id):
            raise RequestError("not_found")
        if not _valid_secret(secret):
            raise RequestError("not_found")
        return job_id, _secret_hash(secret)

    def _authorized_job(self, job_id: str, secret_hash: str) -> dict[str, Any]:
        try:
            job = self._load_locked(job_id)
        except StoreError:
            self._log(logging.ERROR, job_id, "store_unreadable")
            raise RequestError("not_found") from None
        if job is None:
            raise RequestError("not_found")
        stored_hash = job.get("secretHash")
        if not isinstance(stored_hash, str) or not hmac.compare_digest(stored_hash, secret_hash):
            raise RequestError("not_found")
        return job

    def _create_view(self, job: dict[str, Any]) -> dict[str, Any]:
        return {"id": job["id"], "state": job["state"], "runAt": job["runAt"]}

    def _status_view(self, job: dict[str, Any]) -> dict[str, Any]:
        state = job.get("state") if job.get("state") in ALL_STATES else ERROR
        message = job.get("message")
        if not isinstance(message, str) or message not in _SAFE_MESSAGES:
            message = MESSAGE_ERROR
        message = message[:160]
        attempts: list[dict[str, Any]] = []
        raw_attempts = job.get("attempts")
        if isinstance(raw_attempts, list):
            for item in raw_attempts:
                if not isinstance(item, dict):
                    continue
                seat_id = item.get("seatId")
                stage = item.get("stage")
                outcome = item.get("outcome")
                if _is_int(seat_id) and stage in _SAFE_STAGES and outcome in _SAFE_OUTCOMES:
                    attempts.append({"seatId": seat_id, "stage": stage, "outcome": outcome})
        view: dict[str, Any] = {
            "id": job["id"],
            "state": state,
            "runAt": job["runAt"],
            "updatedAt": job["updatedAt"],
            "currentIndex": job["currentIndex"],
            "total": job["total"],
            "message": message,
            "attempts": attempts,
        }
        expires = job.get("expiresAt")
        if _is_int(expires):
            view["expiresAt"] = expires
        return view

    # ------------------------------------------------------------- mutations
    def _append_attempt(self, job: dict[str, Any], seat_id: int, stage: str, outcome: str) -> None:
        attempts = job.get("attempts")
        if not isinstance(attempts, list):
            attempts = []
            job["attempts"] = attempts
        if stage in _SAFE_STAGES and outcome in _SAFE_OUTCOMES and _is_int(seat_id):
            attempts.append({"seatId": seat_id, "stage": stage, "outcome": outcome})

    def _current_seat(self, job: dict[str, Any]) -> int:
        plan = job.get("plan") if isinstance(job.get("plan"), dict) else {}
        candidates = plan.get("candidateDevIds") if isinstance(plan.get("candidateDevIds"), list) else []
        idx = job.get("currentIndex", 0)
        if isinstance(idx, int) and 0 <= idx < len(candidates) and _is_int(candidates[idx]):
            return candidates[idx]
        return 0

    def _set_terminal(self, job: dict[str, Any], state: str, message: str, now: int) -> None:
        job["state"] = state
        job["message"] = message
        job["phase"] = "idle"
        job["updatedAt"] = now
        job["terminalAt"] = now
        job["expiresAt"] = now + self._retention_ms

    def _advance(self, job: dict[str, Any], now: int, message: str) -> None:
        job["currentIndex"] = int(job.get("currentIndex", 0)) + 1
        job["captchaAttempts"] = 0
        job["phase"] = "idle"
        job["message"] = message
        job["updatedAt"] = now

    # --------------------------------------------------------------- recovery
    def recover(self, now_ms: int | None = None) -> dict[str, str]:
        now = self._now_ms() if now_ms is None else int(now_ms)
        result: dict[str, str] = {}
        try:
            ids = self.store.list_job_ids()
        except Exception as exc:
            self._log(logging.ERROR, "-", "store_list_failed:" + type(exc).__name__)
            return result
        for job_id in ids:
            lock = self._lock_for(job_id)
            with lock:
                try:
                    job = self._load_locked(job_id)
                except Exception as exc:
                    self._log(logging.ERROR, job_id, "store_unreadable:" + type(exc).__name__)
                    result[job_id] = "unreadable"
                    continue
                if job is None:
                    continue
                state = job.get("state")
                if state not in ACTIVE_STATES:
                    continue
                if job.get("phase") == "submitting":
                    self._set_terminal(job, UNCERTAIN, MESSAGE_UNCERTAIN, now)
                    try:
                        self.store.save(job_id, job)
                    except StoreError:
                        self._log(logging.ERROR, job_id, "store_write_failed")
                        continue
                    result[job_id] = UNCERTAIN
                elif state in (RUNNING, RETRYING):
                    job["state"] = SCHEDULED
                    job["phase"] = "idle"
                    job["message"] = MESSAGE_REQUEUED
                    job["updatedAt"] = now
                    try:
                        self.store.save(job_id, job)
                    except StoreError:
                        self._log(logging.ERROR, job_id, "store_write_failed")
                        continue
                    result[job_id] = SCHEDULED
                else:
                    result[job_id] = SCHEDULED
        return result

    def cleanup_expired(self, now_ms: int | None = None) -> int:
        now = self._now_ms() if now_ms is None else int(now_ms)
        removed = 0
        try:
            ids = self.store.list_job_ids()
        except Exception as exc:
            self._log(logging.ERROR, "-", "store_list_failed:" + type(exc).__name__)
            return 0
        for job_id in ids:
            lock = self._lock_for(job_id)
            with lock:
                try:
                    job = self._load_locked(job_id)
                except Exception:
                    self._log(logging.ERROR, job_id, "store_unreadable")
                    continue
                if job is None or job.get("state") not in TERMINAL_STATES:
                    continue
                expires = job.get("expiresAt")
                if _is_int(expires) and expires <= now:
                    try:
                        self.store.delete(job_id)
                        removed += 1
                    except StoreError:
                        self._log(logging.ERROR, job_id, "store_delete_failed")
        return removed

    # --------------------------------------------------------------- workers
    def run_due_once(self, now_ms: int | None = None) -> list[str]:
        """Synchronous dispatcher step, useful for tests and manual recovery."""
        now = self._now_ms() if now_ms is None else int(now_ms)
        ran: list[str] = []
        for job_id in self.store.list_job_ids():
            try:
                job = self.store.load(job_id)
            except Exception:
                continue
            if job is None or job.get("state") != SCHEDULED or not _is_int(job.get("runAt")):
                continue
            if job["runAt"] > now:
                continue
            self._execute_guarded(job_id)
            ran.append(job_id)
        return ran

    def start(self) -> None:
        if self._started:
            return
        self.recover()
        with self._submit_lock:
            self._executor = ThreadPoolExecutor(max_workers=self._workers, thread_name_prefix="seat-job")
            self._stop_event.clear()
            self._started = True
            self._dispatcher = threading.Thread(target=self._dispatch_loop, name="seat-dispatcher", daemon=True)
            self._dispatcher.start()

    def stop(self, wait: bool = True) -> None:
        if not self._started:
            return
        self._stop_event.set()
        dispatcher = self._dispatcher
        if dispatcher is not None and dispatcher is not threading.current_thread():
            dispatcher.join(timeout=5.0)
        with self._submit_lock:
            executor = self._executor
            self._executor = None
            self._dispatcher = None
            self._started = False
        if executor is not None:
            executor.shutdown(wait=wait, cancel_futures=True)

    def _dispatch_loop(self) -> None:
        while not self._stop_event.is_set():
            try:
                self._submit_due()
                mono = time.monotonic()
                if mono - self._last_cleanup >= 60.0:
                    self._last_cleanup = mono
                    self.cleanup_expired()
            except Exception as exc:
                self._log(logging.ERROR, "-", "dispatcher_error:" + type(exc).__name__)
            self._stop_event.wait(self._poll_interval)

    def _submit_due(self, now_ms: int | None = None) -> None:
        now = self._now_ms() if now_ms is None else int(now_ms)
        try:
            ids = self.store.list_job_ids()
        except Exception:
            return
        for job_id in ids:
            with self._submit_lock:
                executor = self._executor
                if executor is None or self._stop_event.is_set():
                    return
                if job_id in self._inflight:
                    continue
                # Re-check eligibility while holding the submit lock so a
                # created/updated job is not submitted twice.
                try:
                    job = self.store.load(job_id)
                except Exception:
                    continue
                if job is None or job.get("state") != SCHEDULED or not _is_int(job.get("runAt")):
                    continue
                if job["runAt"] > now:
                    continue
                self._inflight.add(job_id)
                try:
                    executor.submit(self._run_inflight, job_id)
                except Exception:
                    self._inflight.discard(job_id)

    def _run_inflight(self, job_id: str) -> None:
        try:
            self._execute_guarded(job_id)
        finally:
            with self._submit_lock:
                self._inflight.discard(job_id)

    def _execute_guarded(self, job_id: str) -> None:
        self._run_inflight_direct(job_id)

    def _run_inflight_direct(self, job_id: str) -> None:
        try:
            self._execute(job_id)
        except Exception as exc:
            # Never include the exception text: it may derive from portal data.
            self._log(logging.ERROR, job_id, "worker_error:" + type(exc).__name__)
            lock = self._lock_for(job_id)
            with lock:
                try:
                    job = self._load_locked(job_id)
                except Exception:
                    return
                if job is None or job.get("state") not in ACTIVE_STATES:
                    return
                now = self._now_ms()
                if job.get("phase") == "submitting":
                    self._append_attempt(job, self._current_seat(job), "submit", "network_uncertain")
                    self._set_terminal(job, UNCERTAIN, MESSAGE_UNCERTAIN, now)
                else:
                    self._set_terminal(job, ERROR, MESSAGE_ERROR, now)
                try:
                    self.store.save(job_id, job)
                except StoreError:
                    self._log(logging.ERROR, job_id, "store_write_failed")

    def _finish_error(self, job_id: str, message: str = MESSAGE_ERROR) -> None:
        lock = self._lock_for(job_id)
        with lock:
            job = self._load_locked(job_id)
            if job is None or job.get("state") not in (RUNNING, RETRYING):
                return
            self._set_terminal(job, ERROR, message, self._now_ms())
            try:
                self.store.save(job_id, job)
            except StoreError:
                self._log(logging.ERROR, job_id, "store_write_failed")

    def _recognize(self, image: bytes) -> str | None:
        if self.ocr is None:
            return None
        try:
            result = self.ocr(image)
        except Exception:
            return None
        if isinstance(result, str):
            candidate = result
        elif hasattr(result, "text"):
            candidate = getattr(result, "text")
        else:
            candidate = None
        if not isinstance(candidate, str):
            return None
        if len(candidate) != 4 or not candidate.isascii() or not candidate.isalnum() or candidate != candidate.upper():
            return None
        if any(ch not in "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789" for ch in candidate):
            return None
        return candidate

    def _execute(self, job_id: str) -> None:
        lock = self._lock_for(job_id)
        now = self._now_ms()
        with lock:
            job = self._load_locked(job_id)
            if job is None or job.get("state") != SCHEDULED:
                return
            run_at = job.get("runAt")
            if not _is_int(run_at) or run_at > now:
                return
            job["state"] = RUNNING
            job["phase"] = "idle"
            job["message"] = MESSAGE_QUERYING
            job["updatedAt"] = now
            try:
                self.store.save(job_id, job)
            except StoreError:
                self._log(logging.ERROR, job_id, "store_write_failed")
                raise
            plan = job["plan"]
            token = job["token"]
            acc_no = job["accNo"]
        room_id = plan["roomId"]
        date = plan["date"]
        candidates: list[int] = plan["candidateDevIds"]
        title = plan["testName"]
        begin_time = plan["beginTime"]
        end_time = plan["endTime"]
        memo = plan["memo"]

        # --- read seats (GET: failure never submits)
        try:
            seats_env = self.portal.list_seats(token, room_id, date)
        except PortalError as exc:
            self._log(logging.WARNING, job_id, "list_seats_failed:" + type(exc).__name__)
            self._finish_error(job_id)
            return
        with lock:
            job = self._load_locked(job_id)
            if job is None or job.get("state") != RUNNING:
                return
            if seats_env.code == 300:
                self._set_terminal(job, SESSION_EXPIRED, MESSAGE_SESSION_EXPIRED, self._now_ms())
                self._save_or_log(job_id, job)
                return
            if seats_env.code != 0:
                self._log(logging.WARNING, job_id, "list_seats_refused")
                self._set_terminal(job, ERROR, MESSAGE_ERROR, self._now_ms())
                self._save_or_log(job_id, job)
                return
        try:
            seats = parse_seat_list(seats_env.data)
        except PortalError:
            self._finish_error(job_id)
            return

        # --- candidates
        while True:
            with lock:
                job = self._load_locked(job_id)
                if job is None or job.get("state") not in (RUNNING, RETRYING):
                    return
                idx = job.get("currentIndex", 0)
                total = job.get("total", len(candidates))
                if not _is_int(idx) or idx < 0 or idx >= total or idx >= len(candidates):
                    self._set_terminal(job, EXHAUSTED, MESSAGE_EXHAUSTED, self._now_ms())
                    self._save_or_log(job_id, job)
                    return
                if job.get("phase") != "idle":
                    return
                if job.get("state") == RETRYING:
                    job["state"] = RUNNING
                    job["message"] = MESSAGE_RUNNING
                    job["updatedAt"] = self._now_ms()
                    self._save_or_log(job_id, job)
                seat_id = candidates[idx]
                captcha_attempts = int(job.get("captchaAttempts", 0))
                if captcha_attempts >= MAX_CAPTCHA_SUBMISSIONS:
                    # Recovered after three already-recorded submissions.
                    self._advance(job, self._now_ms(), MESSAGE_RUNNING)
                    self._save_or_log(job_id, job)
                    continue
            seat = seats.get(seat_id)
            if seat is None or not seat.available_for_attempt:
                with lock:
                    job = self._load_locked(job_id)
                    if job is None or job.get("state") not in (RUNNING, RETRYING):
                        return
                    self._append_attempt(job, seat_id, "rule", "rule_refused")
                    self._advance(job, self._now_ms(), MESSAGE_RUNNING)
                    self._save_or_log(job_id, job)
                continue

            # --- tips (GET)
            try:
                tips_env = self.portal.get_tips(token, seat_id, seat.rule_id, begin_time)
            except PortalError as exc:
                self._log(logging.WARNING, job_id, "tips_failed:" + type(exc).__name__)
                self._finish_error(job_id)
                return
            with lock:
                job = self._load_locked(job_id)
                if job is None or job.get("state") not in (RUNNING, RETRYING):
                    return
                if tips_env.code == 300:
                    self._append_attempt(job, seat_id, "session", "session_expired")
                    self._set_terminal(job, SESSION_EXPIRED, MESSAGE_SESSION_EXPIRED, self._now_ms())
                    self._save_or_log(job_id, job)
                    return
                if tips_env.code != 0:
                    self._append_attempt(job, seat_id, "tips", "rule_refused")
                    self._advance(job, self._now_ms(), MESSAGE_RUNNING)
                    self._save_or_log(job_id, job)
                    continue

            # --- captcha loop for this candidate
            # Hold the shared cookie jar from image fetch through POST.
            with self.portal.exclusive():
                while True:
                    with lock:
                        job = self._load_locked(job_id)
                        if job is None or job.get("state") not in (RUNNING, RETRYING):
                            return
                        if job.get("phase") != "idle":
                            return
                        if int(job.get("captchaAttempts", 0)) >= MAX_CAPTCHA_SUBMISSIONS:
                            self._advance(job, self._now_ms(), MESSAGE_RUNNING)
                            self._save_or_log(job_id, job)
                            break
                        if job.get("state") == RETRYING:
                            job["state"] = RUNNING
                            job["message"] = MESSAGE_RUNNING
                            job["updatedAt"] = self._now_ms()
                            self._save_or_log(job_id, job)
                    try:
                        image = self.portal.fetch_captcha(token)
                    except PortalApiError as exc:
                        with lock:
                            job = self._load_locked(job_id)
                            if job is None or job.get("state") not in (RUNNING, RETRYING):
                                return
                            if exc.code == 300:
                                self._append_attempt(job, seat_id, "session", "session_expired")
                                self._set_terminal(job, SESSION_EXPIRED, MESSAGE_SESSION_EXPIRED, self._now_ms())
                            else:
                                # A captcha GET refusal is not a booking verdict.
                                # Nothing was submitted; stop honestly as error.
                                self._log(logging.WARNING, job_id, "captcha_refused")
                                self._set_terminal(job, ERROR, MESSAGE_ERROR, self._now_ms())
                            self._save_or_log(job_id, job)
                        if job.get("state") in (SESSION_EXPIRED, ERROR):
                            return
                    except PortalError as exc:
                        self._log(logging.WARNING, job_id, "captcha_failed:" + type(exc).__name__)
                        self._finish_error(job_id)
                        return
                    captcha_text = self._recognize(image)
                    if captcha_text is None:
                        with lock:
                            job = self._load_locked(job_id)
                            if job is None or job.get("state") not in (RUNNING, RETRYING):
                                return
                            # Unreadable captcha: never guess and never submit.
                            self._log(logging.WARNING, job_id, "captcha_ocr_failed")
                            self._set_terminal(job, ERROR, MESSAGE_ERROR, self._now_ms())
                            self._save_or_log(job_id, job)
                        return

                    # --- final gate + persisted "submitting" marker
                    with lock:
                        job = self._load_locked(job_id)
                        if job is None or job.get("state") not in (RUNNING, RETRYING):
                            return
                        if job.get("phase") != "idle":
                            return
                        job["state"] = RUNNING
                        job["phase"] = "submitting"
                        job["captchaAttempts"] = int(job.get("captchaAttempts", 0)) + 1
                        job["message"] = MESSAGE_SUBMITTING
                        job["updatedAt"] = self._now_ms()
                        try:
                            self.store.save(job_id, job)
                        except StoreError:
                            self._log(logging.ERROR, job_id, "store_write_failed")
                            raise
                        attempt_no = job["captchaAttempts"]

                    # --- the one and only reservation POST for this captcha
                    try:
                        result_env = self.portal.submit(
                            token, acc_no, begin_time, end_time, title, captcha_text, seat_id, memo
                        )
                    except PortalError as exc:
                        self._log(logging.WARNING, job_id, "submit_outcome_unknown:" + type(exc).__name__)
                        with lock:
                            job = self._load_locked(job_id)
                            if (
                                job is not None
                                and job.get("state") == RUNNING
                                and job.get("phase") == "submitting"
                            ):
                                self._append_attempt(job, seat_id, "submit", "network_uncertain")
                                self._set_terminal(job, UNCERTAIN, MESSAGE_UNCERTAIN, self._now_ms())
                                self._save_or_log(job_id, job)
                        return

                    with lock:
                        job = self._load_locked(job_id)
                        if (
                            job is None
                            or job.get("state") != RUNNING
                            or job.get("phase") != "submitting"
                        ):
                            # A cancel raced with the POST; its uncertain/canceled
                            # verdict is authoritative and is never overwritten.
                            return
                        job["phase"] = "idle"
                        now = self._now_ms()
                        if result_env.code == 0:
                            self._append_attempt(job, seat_id, "submit", "accepted")
                            self._set_terminal(job, SUCCESS, MESSAGE_SUCCESS, now)
                            self._save_or_log(job_id, job)
                            return
                        if result_env.code == 300:
                            self._append_attempt(job, seat_id, "session", "session_expired")
                            self._set_terminal(job, SESSION_EXPIRED, MESSAGE_SESSION_EXPIRED, now)
                            self._save_or_log(job_id, job)
                            return
                        if is_captcha_rejection(result_env.message):
                            self._append_attempt(job, seat_id, "captcha", "captcha_tried")
                            if attempt_no >= MAX_CAPTCHA_SUBMISSIONS:
                                self._advance(job, now, MESSAGE_RUNNING)
                                self._save_or_log(job_id, job)
                                break
                            job["state"] = RETRYING
                            job["message"] = MESSAGE_RETRYING
                            job["updatedAt"] = now
                            self._save_or_log(job_id, job)
                            continue
                        # Explicit business rejection at a nonzero code: safe to
                        # move to the next candidate; never treated as success.
                        self._append_attempt(job, seat_id, "submit", "rejected")
                        self._advance(job, now, MESSAGE_RUNNING)
                        self._save_or_log(job_id, job)
                        break

    def _save_or_log(self, job_id: str, job: dict[str, Any]) -> None:
        try:
            self.store.save(job_id, job)
        except StoreError:
            self._log(logging.ERROR, job_id, "store_write_failed")
            raise
