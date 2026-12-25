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
import math
import os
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
        HttpTransport,
        PortalHttpError,
        PortalNetworkError,
        is_captcha_rejection,
        parse_seat_list,
    )
    from .relogin import ReloginCoordinator, is_transient_login_error
    from .store import EncryptedJobStore, StoreCorruptError, StoreError
except ImportError:  # direct execution / flat sys.path (tests, `python server.py`)
    from portal import (
        PortalApiError,
        PortalClient,
        PortalEnvelope,
        PortalError,
        PortalFormatError,
        HttpTransport,
        PortalHttpError,
        PortalNetworkError,
        is_captcha_rejection,
        parse_seat_list,
    )
    from relogin import ReloginCoordinator, is_transient_login_error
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
# An opt-in job may ask for at most this many unified-login refreshes during
# its whole lifetime (successful, shared or failed calls all consume one).
# This bounds password attempts and also prevents a code-300 refresh loop.
MAX_RELOGIN_ATTEMPTS = 3
MAX_RELOGIN_USERNAME_CHARS = 64
MAX_RELOGIN_PASSWORD_BYTES = 256
MAX_INT64 = 9_223_372_036_854_775_807

# Release-window and transient-read retry bounds.  2026-12-25 热修：图书馆放号常晚于整点几分钟，
# 原 120s/150s 窗口在放号稍慢时直接放弃首选时段；默认窗口改为 600s/段（上限 1800s），总预算默认
# 900s（上限 2700s），网络/非 0 读重试独立预算默认 300s（上限 900s）。
DEFAULT_WINDOW_RETRY_SEC = 600.0
MAX_WINDOW_RETRY_SEC = 1800.0
DEFAULT_WINDOW_POLL_SEC = 3.0
MIN_WINDOW_POLL_SEC = 0.05
DEFAULT_WINDOW_TOTAL_SEC = 900.0
MAX_WINDOW_TOTAL_SEC = 2700.0
DEFAULT_NET_RETRY_SEC = 300.0
MAX_NET_RETRY_SEC = 900.0
MAX_TIME_OPTIONS = 4
NET_BACKOFF_SECONDS = (4.0, 5.0)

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
MESSAGE_RELOGIN_PENDING = "门户会话已过期，正在恢复登录"
MESSAGE_RELOGIN_FAILED = "门户会话已失效，自动续登未成功"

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
        MESSAGE_RELOGIN_PENDING,
        MESSAGE_RELOGIN_FAILED,
    }
)

# --------------------------------------------------------------- step trace
# Ordered, bounded, sanitized execution trace for status/cancel views.  A
# step only records what the scheduler actually observed: a request that was
# sent without a verdict stays "running"; an ambiguous reservation POST is
# "uncertain" and is never upgraded to success without a result.
STEP_PLAN = "plan"
STEP_WAIT = "wait"
STEP_SESSION = "session"
STEP_SEAT_LIST = "seat_list"
STEP_RULE = "rule"
STEP_TIPS = "tips"
STEP_CAPTCHA = "captcha"
STEP_SUBMIT = "submit"
MAX_STEPS = 192
_SAFE_STEP_CODES = frozenset(
    {STEP_PLAN, STEP_WAIT, STEP_SESSION, STEP_SEAT_LIST, STEP_RULE, STEP_TIPS, STEP_CAPTCHA, STEP_SUBMIT}
)
_SAFE_STEP_STATUSES = frozenset({"pending", "running", "ok", "failed", "skipped", "uncertain"})
# Fixed detail codes only.  Never portal messages, captcha text, tokens,
# cookies, account ids or credentials.
_SAFE_STEP_DETAILS = frozenset(
    {
        # plan / wait lifecycle
        "scheduled",
        "requeued",
        "due",
        "canceled",
        # session validation and optional refresh
        "checking",
        "verified",
        "session_expired",
        "inconclusive",
        "refresh_pending",
        "refreshed",
        "refresh_failed",
        "refresh_unavailable",
        # seat list / tips outcome causes
        "loaded",
        "refused",
        "network_error",
        "http_error",
        "bad_response",
        "portal_error",
        # bounded release-window and transient-read retry states
        "waiting_window",
        "network_retry",
        "window_exhausted",
        # local seat rule precheck
        "seat_missing",
        "only_view",
        "unavailable",
        "no_rule",
        "rule_refused",
        # captcha and submit outcomes
        "recognized",
        "fetch_failed",
        "ocr_failed",
        "rejected",
        "accepted",
        "network_uncertain",
    }
)


def _portal_error_detail(exc: BaseException) -> str:
    """Map a portal exception to a fixed, non-sensitive detail code."""
    if isinstance(exc, PortalHttpError):
        return "http_error"
    if isinstance(exc, PortalFormatError):
        return "bad_response"
    if isinstance(exc, PortalNetworkError):
        return "network_error"
    if isinstance(exc, PortalApiError):
        return "refused"
    return "portal_error"


def _rule_skip_detail(seat: Any) -> str:
    """Explain why a listed seat failed the local precheck (real fields only)."""
    if seat is None:
        return "seat_missing"
    if getattr(seat, "only_view", False):
        return "only_view"
    if getattr(seat, "explicitly_unavailable", False):
        return "unavailable"
    return "no_rule"


def _new_step_entry(
    seq: int,
    step: str,
    status: str,
    seat_id: Any = None,
    at: Any = None,
    detail: Any = None,
) -> dict[str, Any]:
    entry: dict[str, Any] = {"seq": seq, "step": step, "status": status}
    if _is_int(seat_id) and seat_id > 0:
        entry["seatId"] = seat_id
    if _is_int(at) and at >= 0:
        entry["at"] = at
    if isinstance(detail, str) and detail in _SAFE_STEP_DETAILS:
        entry["detail"] = detail
    return entry


def _derive_steps(job: dict[str, Any]) -> list[dict[str, Any]]:
    """Reconstruct a conservative trace for legacy records without ``steps``.

    Only facts already present in the old record are used: state, timestamps
    and the sanitized legacy ``attempts`` list.  No timestamp is invented for
    an individual legacy attempt and no success is inferred from a request.
    """
    steps: list[dict[str, Any]] = []

    def add(step: str, status: str, seat_id: Any = None, at: Any = None, detail: Any = None) -> None:
        if len(steps) >= MAX_STEPS:
            return
        steps.append(_new_step_entry(len(steps) + 1, step, status, seat_id, at, detail))

    created = job.get("createdAt")
    updated = job.get("updatedAt")
    state = job.get("state")
    if _is_int(created):
        add(STEP_PLAN, "ok", at=created, detail="scheduled")
    if state == SCHEDULED:
        add(STEP_WAIT, "pending", at=created if _is_int(created) else None, detail="scheduled")
    elif state in (RUNNING, RETRYING):
        add(STEP_WAIT, "ok", at=updated if _is_int(updated) else None, detail="due")
    elif state in (SUCCESS, EXHAUSTED, SESSION_EXPIRED, ERROR, UNCERTAIN):
        add(STEP_WAIT, "ok", detail="due")
    elif state == CANCELED:
        attempts_raw = job.get("attempts")
        progressed = (isinstance(attempts_raw, list) and bool(attempts_raw)) or (
            _is_int(job.get("currentIndex")) and job["currentIndex"] > 0
        )
        if progressed:
            add(STEP_WAIT, "ok", detail="due")
        else:
            add(STEP_WAIT, "skipped", detail="canceled")
    raw_attempts = job.get("attempts")
    if isinstance(raw_attempts, list):
        for item in raw_attempts:
            if not isinstance(item, dict):
                continue
            seat_id = item.get("seatId")
            if not (_is_int(seat_id) and seat_id > 0):
                seat_id = None
            stage = item.get("stage")
            outcome = item.get("outcome")
            if stage == "rule" and outcome == "rule_refused":
                add(STEP_RULE, "failed", seat_id=seat_id, detail="rule_refused")
            elif stage == "tips" and outcome == "rule_refused":
                add(STEP_TIPS, "failed", seat_id=seat_id, detail="rule_refused")
            elif stage == "captcha" and outcome == "captcha_tried":
                add(STEP_CAPTCHA, "failed", seat_id=seat_id, detail="rejected")
                add(STEP_SUBMIT, "failed", seat_id=seat_id, detail="rejected")
            elif stage == "submit" and outcome == "accepted":
                add(STEP_SUBMIT, "ok", seat_id=seat_id, detail="accepted")
            elif stage == "submit" and outcome == "rejected":
                add(STEP_SUBMIT, "failed", seat_id=seat_id, detail="rejected")
            elif stage == "submit" and outcome == "network_uncertain":
                add(STEP_SUBMIT, "uncertain", seat_id=seat_id, detail="network_uncertain")
            elif stage == "session" and outcome == "session_expired":
                add(STEP_SESSION, "failed", seat_id=seat_id, detail="session_expired")
    if state == SESSION_EXPIRED:
        has_failed_session = any(
            isinstance(s, dict) and s.get("step") == STEP_SESSION and s.get("status") == "failed" for s in steps
        )
        if not has_failed_session:
            detail = "refresh_failed" if job.get("message") == MESSAGE_RELOGIN_FAILED else "session_expired"
            add(STEP_SESSION, "failed", detail=detail)
    elif state == UNCERTAIN:
        has_uncertain_submit = any(
            isinstance(s, dict) and s.get("step") == STEP_SUBMIT and s.get("status") == "uncertain" for s in steps
        )
        if not has_uncertain_submit:
            add(STEP_SUBMIT, "uncertain", detail="network_uncertain")
    return steps


def _steps_for_write(job: dict[str, Any]) -> list[Any]:
    """Return the job's step list, seeding legacy records from old facts."""
    steps = job.get("steps")
    if not isinstance(steps, list):
        steps = _derive_steps(job)
        job["steps"] = steps
    return steps


def _next_step_seq(steps: list[Any]) -> int:
    highest = 0
    for entry in steps:
        if isinstance(entry, dict) and _is_int(entry.get("seq")) and entry["seq"] > highest:
            highest = entry["seq"]
    return max(highest, len(steps)) + 1


def _append_step(
    job: dict[str, Any],
    step: str,
    status: str,
    *,
    seat_id: Any = None,
    at: Any = None,
    detail: Any = None,
) -> dict[str, Any] | None:
    if step not in _SAFE_STEP_CODES or status not in _SAFE_STEP_STATUSES:
        return None
    steps = _steps_for_write(job)
    entry = _new_step_entry(_next_step_seq(steps), step, status, seat_id, at, detail)
    steps.append(entry)
    overflow = len(steps) - MAX_STEPS
    if overflow > 0:
        # Bounded persistence: oldest entries are evicted first.  A normal job
        # needs well below MAX_STEPS (12 candidates x 3 submissions worst case).
        del steps[:overflow]
    return entry


def _update_step(
    job: dict[str, Any],
    step: str,
    from_statuses: Any,
    to_status: str,
    *,
    detail: Any = None,
    at: Any = None,
    seat_id: Any = None,
    match_detail: str | None = None,
) -> bool:
    if step not in _SAFE_STEP_CODES or to_status not in _SAFE_STEP_STATUSES:
        return False
    steps = _steps_for_write(job)
    for index in range(len(steps) - 1, -1, -1):
        entry = steps[index]
        if not isinstance(entry, dict):
            continue
        if entry.get("step") != step or entry.get("status") not in from_statuses:
            continue
        if match_detail is not None and entry.get("detail") != match_detail:
            continue
        entry["status"] = to_status
        if _is_int(at) and at >= 0:
            entry["at"] = at
        if isinstance(detail, str) and detail in _SAFE_STEP_DETAILS:
            entry["detail"] = detail
        elif detail is None:
            entry.pop("detail", None)
        if _is_int(seat_id) and seat_id > 0:
            entry["seatId"] = seat_id
        return True
    return False


def _latest_step(job: dict[str, Any], step: str) -> dict[str, Any] | None:
    steps = job.get("steps")
    if not isinstance(steps, list):
        return None
    for entry in reversed(steps):
        if isinstance(entry, dict) and entry.get("step") == step:
            return entry
    return None


def _finalize_steps(job: dict[str, Any], terminal_state: str, now: int) -> None:
    """Resolve steps that never received a verdict when the job terminates."""
    steps = job.get("steps")
    if not isinstance(steps, list):
        return
    for entry in steps:
        if not isinstance(entry, dict):
            continue
        if entry.get("status") not in ("pending", "running"):
            continue
        if terminal_state == UNCERTAIN and entry.get("step") == STEP_SUBMIT:
            entry["status"] = "uncertain"
            entry["detail"] = "network_uncertain"
        elif terminal_state == CANCELED:
            entry["status"] = "skipped"
            entry["detail"] = "canceled"
        elif terminal_state == UNCERTAIN:
            entry["status"] = "skipped"
            entry["detail"] = "inconclusive"
        else:
            entry["status"] = "failed"
            entry["detail"] = "inconclusive"
        entry["at"] = now


def _sanitize_steps(raw: Any) -> list[dict[str, Any]]:
    """Whitelist-rebuild persisted steps for the wire; drop anything unknown."""
    if not isinstance(raw, list):
        return []
    output: list[dict[str, Any]] = []
    for item in raw:
        if len(output) >= MAX_STEPS:
            break
        if not isinstance(item, dict):
            continue
        step = item.get("step")
        status = item.get("status")
        if step not in _SAFE_STEP_CODES or status not in _SAFE_STEP_STATUSES:
            continue
        output.append(
            _new_step_entry(
                len(output) + 1,
                step,
                status,
                item.get("seatId"),
                item.get("at"),
                item.get("detail"),
            )
        )
    return output


class RequestError(Exception):
    """A safe, client-visible error code; never carries request content."""

    def __init__(self, code: str):
        super().__init__(code)
        self.code = code


def _is_int(value: Any) -> bool:
    return type(value) is int


def _env_seconds(name: str, default: float, maximum: float) -> float:
    raw = os.environ.get(name)
    if raw is None:
        return default
    try:
        value = float(raw)
    except (TypeError, ValueError):
        return default
    if not math.isfinite(value) or value < 0:
        return default
    return min(value, maximum)


def _clamp_seconds(value: Any, default: float, minimum: float, maximum: float) -> float:
    if value is None:
        return default
    try:
        parsed = float(value)
    except (TypeError, ValueError):
        return default
    if not math.isfinite(parsed) or parsed < 0:
        return default
    return max(minimum, min(parsed, maximum))


def _time_options_from_plan(plan: Any) -> list[dict[str, str]]:
    """Return the ordered time options; legacy plans become one option."""
    if not isinstance(plan, dict):
        return []
    raw = plan.get("timeOptions")
    if isinstance(raw, list) and raw:
        options: list[dict[str, str]] = []
        for item in raw:
            if not isinstance(item, dict):
                continue
            date = item.get("date")
            begin = item.get("beginTime")
            end = item.get("endTime")
            if isinstance(date, str) and isinstance(begin, str) and isinstance(end, str):
                options.append({"date": date, "beginTime": begin, "endTime": end})
        if options:
            return options
    date = plan.get("date")
    begin = plan.get("beginTime")
    end = plan.get("endTime")
    if isinstance(date, str) and isinstance(begin, str) and isinstance(end, str):
        return [{"date": date, "beginTime": begin, "endTime": end}]
    return []


def _time_option_label(index: int) -> str:
    return "首选" if index == 0 else f"备选{index}"


class _ExecutionBudget:
    """Per-execution retry budget (never persisted; resets after a restart)."""

    __slots__ = ("net_remaining", "net_waits", "window_remaining", "option_window_remaining")

    def __init__(self, net_retry_sec: float, window_total_sec: float):
        self.net_remaining = max(0.0, float(net_retry_sec))
        self.net_waits = 0
        self.window_remaining = max(0.0, float(window_total_sec))
        self.option_window_remaining = 0.0

    def begin_option_window(self, option_window_sec: float) -> None:
        self.option_window_remaining = max(0.0, min(float(option_window_sec), self.window_remaining))

    def next_release_poll_wait(self, delay: float) -> float:
        """Non-zero portal refusal before release (e.g. date not open yet): poll on the window cadence."""
        if self.window_remaining <= 1e-6 or self.option_window_remaining <= 1e-6:
            return 0.0
        step = min(max(0.05, float(delay)), self.window_remaining, self.option_window_remaining)
        self.window_remaining = max(0.0, self.window_remaining - step)
        self.option_window_remaining = max(0.0, self.option_window_remaining - step)
        return step

    def next_net_wait(self) -> float:
        if self.net_remaining <= 1e-9:
            return 0.0
        delay = NET_BACKOFF_SECONDS[0] if self.net_waits == 0 else NET_BACKOFF_SECONDS[1]
        delay = min(delay, self.net_remaining)
        self.net_waits += 1
        if delay <= 1e-9:
            return 0.0
        self.net_remaining = max(0.0, self.net_remaining - delay)
        return delay


def _is_retryable_read_error(exc: BaseException) -> bool:
    """Classify read-only pre-submit failures that are safe to retry."""
    if isinstance(exc, PortalNetworkError):
        return True
    if isinstance(exc, PortalHttpError):
        return exc.status >= 500 or exc.status in (408, 429)
    if isinstance(exc, PortalFormatError):
        return True
    if isinstance(exc, PortalApiError):
        return exc.code != 300
    return False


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


def _normalize_relogin(value: Any) -> dict[str, Any] | None:
    """Validate the explicit, optional unified-login opt-in.

    The strings returned here are private job material: they are persisted
    only inside the encrypted store record and are scrubbed when the job ends.
    """
    if not isinstance(value, dict):
        raise RequestError("invalid_request")
    enabled = value.get("enabled")
    if type(enabled) is not bool:
        raise RequestError("invalid_request")
    if not enabled:
        if set(value.keys()) != {"enabled"}:
            raise RequestError("invalid_request")
        return None
    if set(value.keys()) != {"enabled", "username", "password"}:
        raise RequestError("invalid_request")
    username = value["username"]
    password = value["password"]
    if (
        not isinstance(username, str)
        or not (1 <= len(username) <= MAX_RELOGIN_USERNAME_CHARS)
        or not all(0x21 <= ord(ch) <= 0x7E for ch in username)
    ):
        raise RequestError("invalid_request")
    if not isinstance(password, str) or not password or "\x00" in password:
        raise RequestError("invalid_request")
    try:
        raw = password.encode("utf-8")
    except UnicodeEncodeError:
        raise RequestError("invalid_request") from None
    if len(raw) > MAX_RELOGIN_PASSWORD_BYTES:
        raise RequestError("invalid_request")
    return {"username": username, "password": password}


def validate_create(body: Any, now_ms: int) -> tuple[dict[str, Any], str | None]:
    """Return (normalized request, jobSecret).

    A client may bring its own pre-created ticket (the current App does), or
    omit both ticket fields and let the server mint one (the original wire
    contract).  Time window is checked by the caller.
    """
    if not isinstance(body, dict):
        raise RequestError("invalid_request")
    base_keys = {"ts", "token", "accNo", "plan"}
    ticket_keys = {"jobId", "jobSecret"}
    optional_keys = {"relogin", "cookies"}
    keys = set(body.keys())
    # Any subset of optional_keys on top of base_keys (+ optional ticket_keys) is valid;
    # any unknown top-level key is rejected.
    if not base_keys.issubset(keys) or not keys.issubset(base_keys | optional_keys | ticket_keys) or ("jobId" in keys) != ("jobSecret" in keys):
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
    allowed_plan = {
        "roomId",
        "date",
        "beginTime",
        "endTime",
        "runAt",
        "candidateDevIds",
        "testName",
        "memo",
        "timeOptions",
    }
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

    normalized_time_options: list[dict[str, str]] | None = None
    if "timeOptions" in plan:
        raw_options = plan["timeOptions"]
        if not isinstance(raw_options, list) or not (1 <= len(raw_options) <= MAX_TIME_OPTIONS):
            raise RequestError("invalid_plan")
        normalized_time_options = []
        for raw_option in raw_options:
            if not isinstance(raw_option, dict) or set(raw_option.keys()) != {"date", "beginTime", "endTime"}:
                raise RequestError("invalid_plan")
            opt_date = raw_option["date"]
            opt_begin_text = raw_option["beginTime"]
            opt_end_text = raw_option["endTime"]
            if (
                not isinstance(opt_date, str)
                or not DATE_RE.fullmatch(opt_date)
                or not isinstance(opt_begin_text, str)
                or not isinstance(opt_end_text, str)
            ):
                raise RequestError("invalid_plan")
            try:
                opt_date_obj = datetime.strptime(opt_date, "%Y%m%d").date()
            except ValueError as exc:
                raise RequestError("invalid_plan") from exc
            if opt_date_obj.strftime("%Y%m%d") != opt_date:
                raise RequestError("invalid_plan")
            opt_begin = _parse_local_time(opt_begin_text)
            opt_end = _parse_local_time(opt_end_text)
            if opt_begin is None or opt_end is None or opt_end <= opt_begin:
                raise RequestError("invalid_plan")
            if opt_begin.date() != opt_date_obj or opt_end.date() != opt_date_obj:
                raise RequestError("invalid_plan")
            normalized_time_options.append(
                {
                    "date": opt_date,
                    "beginTime": opt_begin_text,
                    "endTime": opt_end_text,
                }
            )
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
    relogin = _normalize_relogin(body["relogin"]) if "relogin" in body else None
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
    if normalized_time_options is not None:
        normalized["timeOptions"] = normalized_time_options
    cookies: str | None = None
    if "cookies" in body:
        raw_c = body["cookies"]
        if not isinstance(raw_c, str) or not (1 <= len(raw_c) <= 4096) or _has_control(raw_c) or any(ord(c) > 126 or ord(c) < 32 for c in raw_c) or "\r" in raw_c or "\n" in raw_c:
            raise RequestError("invalid_request")
        # Keep only name=value pairs (drop path/domain/expires attributes so nothing else gets injected as headers)
        pairs = []
        for part in raw_c.split(";"):
            part = part.strip()
            if "=" not in part:
                continue
            k, v = part.split("=", 1)
            k = k.strip()
            v = v.strip()
            if not re.fullmatch(r"[A-Za-z0-9_\-]{1,64}", k) or k.lower() in ("path", "domain", "expires", "max-age", "samesite", "secure", "httponly", "priority", "version"):
                continue
            if any(ch in v for ch in "\r\n") or len(v) > 1024:
                continue
            pairs.append(f"{k}={v}")
        cookies = "; ".join(pairs)[:4096] if pairs else None
    return {"token": token, "accNo": acc_no, "cookies": cookies, "jobId": job_id, "plan": normalized, "relogin": relogin}, secret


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
        relogin: ReloginCoordinator | None = None,
        portal_factory: Any | None = None,
        mono: Callable[[], float] | None = None,
        sleep: Callable[[float], None] | None = None,
        wait_slice: float = 0.2,
        window_retry_sec: float | None = None,
        window_poll_sec: float | None = None,
        window_total_sec: float | None = None,
        net_retry_sec: float | None = None,
    ):
        self.store = store
        self.portal = portal
        self._portal_factory = portal_factory
        self._job_portals: dict[str, Any] = {}
        self._job_portals_lock = threading.Lock()
        self.ocr = ocr if ocr is not None else getattr(portal, "ocr", None)
        self._now_ms = now_ms or (lambda: int(time.time() * 1000))
        self._mono = mono if callable(mono) else time.monotonic
        self._retention_ms = int(retention_ms)
        self._logger = logger or logging.getLogger("enroute.seat")
        self.relogin = relogin
        self._workers = max(1, int(executor_workers))
        self._locks_guard = threading.Lock()
        self._locks: dict[str, threading.RLock] = {}
        self._cancel_events: dict[str, threading.Event] = {}
        self._submit_lock = threading.Lock()
        self._inflight: set[str] = set()
        self._executor: ThreadPoolExecutor | None = None
        self._dispatcher: threading.Thread | None = None
        self._stop_event = threading.Event()
        self._started = False
        self._last_cleanup = 0.0
        self._poll_interval = 0.25
        self._sleep = sleep if callable(sleep) else None
        try:
            slice_value = float(wait_slice)
        except (TypeError, ValueError):
            slice_value = 0.2
        if not math.isfinite(slice_value) or slice_value <= 0:
            slice_value = 0.2
        self._wait_slice = slice_value
        self._window_retry_sec = _clamp_seconds(
            window_retry_sec
            if window_retry_sec is not None
            else _env_seconds(
                "ENROUTE_SEAT_WINDOW_RETRY_SEC", DEFAULT_WINDOW_RETRY_SEC, MAX_WINDOW_RETRY_SEC
            ),
            DEFAULT_WINDOW_RETRY_SEC,
            0.0,
            MAX_WINDOW_RETRY_SEC,
        )
        poll_value = window_poll_sec if window_poll_sec is not None else _env_seconds(
            "ENROUTE_SEAT_WINDOW_POLL_SEC", DEFAULT_WINDOW_POLL_SEC, 30.0
        )
        if poll_value is not None and float(poll_value) <= 0:
            poll_value = DEFAULT_WINDOW_POLL_SEC
        self._window_poll_sec = _clamp_seconds(
            poll_value,
            DEFAULT_WINDOW_POLL_SEC,
            MIN_WINDOW_POLL_SEC,
            30.0,
        )
        if window_total_sec is not None:
            total_raw = window_total_sec
        elif "ENROUTE_SEAT_WINDOW_TOTAL_SEC" in os.environ:
            total_raw = _env_seconds(
                "ENROUTE_SEAT_WINDOW_TOTAL_SEC", DEFAULT_WINDOW_TOTAL_SEC, MAX_WINDOW_TOTAL_SEC
            )
        else:
            # Explicitly raising the per-option window above 150 s should not
            # silently be cut short by the total default for a single option.
            total_raw = max(DEFAULT_WINDOW_TOTAL_SEC, self._window_retry_sec)
        self._window_total_sec = _clamp_seconds(
            total_raw,
            DEFAULT_WINDOW_TOTAL_SEC,
            0.0,
            MAX_WINDOW_TOTAL_SEC,
        )
        self._net_retry_sec = _clamp_seconds(
            net_retry_sec
            if net_retry_sec is not None
            else _env_seconds("ENROUTE_SEAT_NET_RETRY_SEC", DEFAULT_NET_RETRY_SEC, MAX_NET_RETRY_SEC),
            DEFAULT_NET_RETRY_SEC,
            0.0,
            MAX_NET_RETRY_SEC,
        )

    # ------------------------------------------------------------------ locks
    def _lock_for(self, job_id: str) -> threading.RLock:
        with self._locks_guard:
            lock = self._locks.get(job_id)
            if lock is None:
                lock = threading.RLock()
                self._locks[job_id] = lock
            return lock

    def _cancel_event_for(self, job_id: str) -> threading.Event:
        with self._locks_guard:
            event = self._cancel_events.get(job_id)
            if event is None:
                event = threading.Event()
                self._cancel_events[job_id] = event
            return event

    def _wake_job(self, job_id: str) -> None:
        with self._locks_guard:
            event = self._cancel_events.get(job_id)
        if event is not None:
            event.set()

    def _wait_interruptible(self, job_id: str, seconds: float) -> bool:
        """Sleep in short slices; return False when canceled/stopped."""
        try:
            remaining = float(seconds)
        except (TypeError, ValueError):
            return True
        if not math.isfinite(remaining) or remaining <= 0:
            return True
        event = self._cancel_event_for(job_id)
        while remaining > 1e-9:
            if self._stop_event.is_set() or event.is_set():
                return False
            chunk = min(self._wait_slice, remaining)
            try:
                if self._sleep is not None:
                    self._sleep(chunk)
                else:
                    self._stop_event.wait(chunk)
            except Exception:
                # A test-injected wait hook failing must not corrupt the job.
                time.sleep(min(chunk, 0.05))
            remaining -= chunk
            if self._stop_event.is_set() or event.is_set():
                return False
        return True

    def _net_retry_wait(self, job_id: str, budget: _ExecutionBudget | None) -> bool:
        if budget is None:
            return False
        delay = budget.next_net_wait()
        if delay <= 0:
            return False
        start = self._mono()
        ok = self._wait_interruptible(job_id, delay)
        elapsed = self._mono() - start
        if math.isfinite(elapsed) and elapsed > delay:
            # Count real request/wait overrun against the remaining budget.
            extra = min(elapsed - delay, budget.net_remaining)
            budget.net_remaining = max(0.0, budget.net_remaining - extra)
        return ok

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
                "cookies": normalized.get("cookies"),
                "accNo": normalized["accNo"],
                "relogin": normalized["relogin"],
                "reloginAttempts": 0,
                "steps": [],
            }
            if "timeOptions" in plan:
                job["activeTimeIndex"] = 0
                job["windowPollCount"] = 0
            _append_step(job, STEP_PLAN, "ok", at=now, detail="scheduled")
            _append_step(job, STEP_WAIT, "pending", at=now, detail="scheduled")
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
        if isinstance(job.get("steps"), list):
            steps = _sanitize_steps(job.get("steps"))
        else:
            # Legacy records written before the steps field existed: derive a
            # conservative trace from state/attempts, never failing status.
            try:
                steps = _sanitize_steps(_derive_steps(job))
            except Exception:
                steps = []
        plan_obj = job.get("plan") if isinstance(job.get("plan"), dict) else {}
        view: dict[str, Any] = {
            "id": job["id"],
            "state": state,
            "runAt": job["runAt"],
            "updatedAt": job["updatedAt"],
            "currentIndex": job["currentIndex"],
            "total": job["total"],
            "message": message,
            "attempts": attempts,
            "steps": steps,
            "planDate": plan_obj.get("date") if isinstance(plan_obj.get("date"), str) else "",
            "planBeginTime": plan_obj.get("beginTime") if isinstance(plan_obj.get("beginTime"), str) else "",
            "planEndTime": plan_obj.get("endTime") if isinstance(plan_obj.get("endTime"), str) else "",
            "candidateIds": [c for c in plan_obj.get("candidateDevIds", []) if _is_int(c) and c > 0][:MAX_CANDIDATES] if isinstance(plan_obj.get("candidateDevIds"), list) else [],
        }
        expires = job.get("expiresAt")
        if _is_int(expires):
            view["expiresAt"] = expires
        plan = job.get("plan") if isinstance(job.get("plan"), dict) else {}
        has_time_options = "timeOptions" in plan
        raw_active = job.get("activeTimeIndex")
        if _is_int(raw_active) and raw_active >= 0:
            view["activeTimeIndex"] = raw_active
            view["activeTimeLabel"] = _time_option_label(raw_active)
        elif has_time_options:
            view["activeTimeIndex"] = 0
            view["activeTimeLabel"] = _time_option_label(0)
        raw_polls = job.get("windowPollCount")
        if _is_int(raw_polls) and raw_polls >= 0:
            view["windowPollCount"] = raw_polls
        elif has_time_options:
            view["windowPollCount"] = 0
        return view

    # ------------------------------------------------------ per-job sessions
    def _portal_for_job(self, job_id: str, job: dict[str, Any] | None = None) -> Any:
        """Return an isolated PortalClient for one running job so two accounts never share cookies."""
        with self._job_portals_lock:
            existing = self._job_portals.get(job_id)
            if existing is not None:
                return existing
            if self._portal_factory is None:
                # Unit tests / injected custom clients without a factory share the injected portal.
                return self.portal
            fresh = self._portal_factory()
            if fresh is None or fresh is self.portal:
                return self.portal
            raw_c = (job or {}).get("cookies")
            self._import_cookies_into_client(fresh, raw_c)
            self._job_portals[job_id] = fresh
            return fresh

    @staticmethod
    def _import_cookies_into_client(client: Any, cookie_header: Any) -> None:
        if not isinstance(cookie_header, str) or not cookie_header.strip():
            return
        jar = getattr(getattr(client, "transport", None), "cookie_jar", None)
        if jar is None:
            return
        import http.cookiejar
        import time as _t
        for part in cookie_header.split(";"):
            part = part.strip()
            if "=" not in part:
                continue
            name, value = part.split("=", 1)
            name, value = name.strip(), value.strip()
            if not name or not value:
                continue
            c = http.cookiejar.Cookie(
                version=0, name=name, value=value, port=None, port_specified=False,
                domain="58.154.100.28", domain_specified=False, domain_initial_dot=False,
                path="/", path_specified=True, secure=False, expires=int(_t.time()) + 7200,
                discard=True, comment=None, comment_url=None, rest={}, rfc2109=False,
            )
            try:
                jar.set_cookie(c)
            except Exception:
                pass

    def _drop_job_portal(self, job_id: str) -> None:
        with self._job_portals_lock:
            self._job_portals.pop(job_id, None)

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
        # Any step still waiting for a verdict is resolved by the terminal
        # state itself (ambiguous submit -> uncertain; cancel -> skipped).
        _finalize_steps(job, state, now)
        # A terminal job is never executed or refreshed again.  Erase the
        # portal token and unified-login credentials immediately; the
        # remaining encrypted status/plan record is deleted at expiresAt.
        for private_key in ("token", "cookies", "relogin", "accNo"):
            job.pop(private_key, None)
        job_id = job.get("id")
        if isinstance(job_id, str):
            self._wake_job(job_id)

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
                    # The worker died while idle between portal requests.  Any
                    # persisted pending/running step has no known verdict.
                    raw_steps = job.get("steps")
                    if isinstance(raw_steps, list):
                        for entry in raw_steps:
                            if not isinstance(entry, dict):
                                continue
                            if entry.get("status") not in ("pending", "running"):
                                continue
                            entry["at"] = now
                            if entry.get("step") == STEP_WAIT:
                                entry["status"] = "skipped"
                                entry["detail"] = "requeued"
                            else:
                                entry["status"] = "failed"
                                entry["detail"] = "inconclusive"
                    _append_step(job, STEP_WAIT, "pending", at=now, detail="requeued")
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

    @staticmethod
    def _serialize_cookie_jar(jar: Any) -> str | None:
        if jar is None:
            return None
        parts: list[str] = []
        try:
            iterator = iter(jar)
        except Exception:
            return None
        for cookie in iterator:
            name = getattr(cookie, "name", None)
            value = getattr(cookie, "value", None)
            if not isinstance(name, str) or not isinstance(value, str):
                continue
            if not re.fullmatch(r"[A-Za-z0-9_\-]{1,64}", name):
                continue
            if not value or len(value) > 1024 or ";" in value or any(ord(ch) < 0x21 or ord(ch) > 0x7E for ch in value):
                continue
            parts.append(f"{name}={value}")
            if len("; ".join(parts)) > 4096:
                return None
        raw = "; ".join(parts)
        if not raw or len(raw) > 4096 or _has_control(raw):
            return None
        if any(ord(ch) > 0x7E for ch in raw):
            return None
        return raw

    def _relogin_or_expire(
        self,
        job_id: str,
        rejected_token: str,
        portal_client: Any | None = None,
        budget: _ExecutionBudget | None = None,
    ) -> str | None:
        """Refresh a portal token after an explicit code-300 verdict.

        Only called when ``phase == idle`` (never after an ambiguous submit).
        Password/activation failures keep the original three-attempt cap.
        Transient network/timeout/5xx login failures are bounded separately
        by the read-recovery budget and do not consume the password cap.
        Returns the new token, or ``None`` when the worker must stop.
        """
        lock = self._lock_for(job_id)
        while True:
            with lock:
                job = self._load_locked(job_id)
                if job is None or job.get("state") not in (RUNNING, RETRYING) or job.get("phase") != "idle":
                    return None
                now = self._now_ms()
                creds = job.get("relogin")
                coordinator = self.relogin
                if not isinstance(creds, dict):
                    latest = _latest_step(job, STEP_SESSION)
                    if not (
                        isinstance(latest, dict)
                        and latest.get("status") == "failed"
                        and latest.get("detail") == "session_expired"
                    ):
                        _append_step(job, STEP_SESSION, "failed", at=now, detail="session_expired")
                    self._set_terminal(job, SESSION_EXPIRED, MESSAGE_SESSION_EXPIRED, now)
                    self._save_or_log(job_id, job)
                    return None
                if coordinator is None:
                    _append_step(job, STEP_SESSION, "failed", at=now, detail="refresh_unavailable")
                    self._set_terminal(job, SESSION_EXPIRED, MESSAGE_SESSION_EXPIRED, now)
                    self._save_or_log(job_id, job)
                    return None
                username = creds.get("username")
                password = creds.get("password")
                if not isinstance(username, str) or not isinstance(password, str):
                    _append_step(job, STEP_SESSION, "failed", at=now, detail="refresh_failed")
                    self._set_terminal(job, SESSION_EXPIRED, MESSAGE_RELOGIN_FAILED, now)
                    self._save_or_log(job_id, job)
                    return None
                used = job.get("reloginAttempts", 0)
                if not _is_int(used) or used < 0 or used >= MAX_RELOGIN_ATTEMPTS:
                    self._log(logging.WARNING, job_id, "relogin_budget_exhausted")
                    _append_step(job, STEP_SESSION, "failed", at=now, detail="refresh_failed")
                    self._set_terminal(job, SESSION_EXPIRED, MESSAGE_RELOGIN_FAILED, now)
                    self._save_or_log(job_id, job)
                    return None
                job["reloginAttempts"] = used + 1
                job["message"] = MESSAGE_RELOGIN_PENDING
                job["updatedAt"] = now
                latest = _latest_step(job, STEP_SESSION)
                if (
                    isinstance(latest, dict)
                    and latest.get("status") == "pending"
                    and latest.get("detail") == "refresh_pending"
                ):
                    latest["at"] = now
                else:
                    _append_step(job, STEP_SESSION, "pending", at=now, detail="refresh_pending")
                # Persist the consumed attempt and pending state before login.
                self._save_or_log(job_id, job)

            new_token: Any = None
            outcome = "failed"
            try:
                detailed = getattr(coordinator, "reauthenticate_outcome", None)
                if callable(detailed):
                    result = detailed(username, password, rejected_token)
                    if isinstance(result, tuple) and len(result) == 2:
                        new_token, raw_outcome = result
                        if raw_outcome in ("ok", "transient", "failed"):
                            outcome = raw_outcome
                    else:
                        new_token = result
                        outcome = "ok" if isinstance(new_token, str) else "failed"
                else:
                    new_token = coordinator.reauthenticate(username, password, rejected_token)
                    outcome = "ok" if isinstance(new_token, str) else "failed"
            except Exception as exc:
                # The coordinator normally swallows login failures; this is an
                # extra boundary and logs only the exception class, never text.
                self._log(logging.WARNING, job_id, "relogin_failed:" + type(exc).__name__)
                outcome = "transient" if is_transient_login_error(exc) else "failed"
                new_token = None

            if outcome == "transient":
                with lock:
                    job = self._load_locked(job_id)
                    if job is None or job.get("state") not in (RUNNING, RETRYING) or job.get("phase") != "idle":
                        return None
                    current_used = job.get("reloginAttempts", 0)
                    if _is_int(current_used) and current_used > 0:
                        job["reloginAttempts"] = current_used - 1
                    job["message"] = MESSAGE_RELOGIN_PENDING
                    job["updatedAt"] = self._now_ms()
                    latest = _latest_step(job, STEP_SESSION)
                    if (
                        isinstance(latest, dict)
                        and latest.get("status") == "pending"
                        and latest.get("detail") == "refresh_pending"
                    ):
                        latest["at"] = job["updatedAt"]
                    self._save_or_log(job_id, job)
                if self._net_retry_wait(job_id, budget):
                    continue
                if self._stop_event.is_set():
                    return None
                with lock:
                    job = self._load_locked(job_id)
                    if job is None or job.get("state") not in (RUNNING, RETRYING) or job.get("phase") != "idle":
                        return None
                    fail_now = self._now_ms()
                    _update_step(
                        job,
                        STEP_SESSION,
                        {"pending"},
                        "failed",
                        detail="refresh_failed",
                        at=fail_now,
                        match_detail="refresh_pending",
                    )
                    self._set_terminal(job, SESSION_EXPIRED, MESSAGE_RELOGIN_FAILED, fail_now)
                    self._save_or_log(job_id, job)
                    return None

            with lock:
                job = self._load_locked(job_id)
                if job is None or job.get("state") not in (RUNNING, RETRYING) or job.get("phase") != "idle":
                    # Cancel (or another terminal verdict) won the race.
                    return None
                if (
                    outcome != "ok"
                    or not isinstance(new_token, str)
                    or not _valid_token_ascii(new_token)
                    or new_token == rejected_token
                ):
                    self._log(logging.WARNING, job_id, "relogin_failed")
                    fail_now = self._now_ms()
                    _update_step(
                        job,
                        STEP_SESSION,
                        {"pending"},
                        "failed",
                        detail="refresh_failed",
                        at=fail_now,
                        match_detail="refresh_pending",
                    )
                    self._set_terminal(job, SESSION_EXPIRED, MESSAGE_RELOGIN_FAILED, fail_now)
                    self._save_or_log(job_id, job)
                    return None
                job["token"] = new_token
                if portal_client is not None and portal_client is not self.portal:
                    try:
                        src_jar = self.portal.transport.cookie_jar
                        import http.cookiejar as _hcj

                        fresh_jar = _hcj.CookieJar()
                        for c in src_jar:
                            fresh_jar.set_cookie(c)
                        portal_client.adopt_cookie_jar(fresh_jar)
                    except Exception:
                        pass
                # Keep the refreshed cookie header with the job so a restart
                # between reads reuses the same authenticated jar.
                try:
                    active_client = portal_client if portal_client is not None else self.portal
                    raw_cookies = self._serialize_cookie_jar(
                        getattr(getattr(active_client, "transport", None), "cookie_jar", None)
                    )
                    if raw_cookies:
                        job["cookies"] = raw_cookies
                except Exception:
                    pass
                job["message"] = MESSAGE_RETRYING if job.get("state") == RETRYING else MESSAGE_RUNNING
                job["updatedAt"] = self._now_ms()
                _update_step(
                    job,
                    STEP_SESSION,
                    {"pending"},
                    "ok",
                    detail="refreshed",
                    at=self._now_ms(),
                    match_detail="refresh_pending",
                )
                self._save_or_log(job_id, job)
                return new_token

    def _execute(self, job_id: str) -> None:
        lock = self._lock_for(job_id)
        with lock:
            job = self._load_locked(job_id)
            if job is None or job.get("state") != SCHEDULED:
                return
            cookies_for_job = job.get("cookies")
            job.pop("cookies", None)  # keep in encrypted record too until terminal? No: keep on disk for recovery; restore below
            job["cookies"] = cookies_for_job
        try:
            from .vpn_lease import VpnTaskLease
        except ImportError:
            try:
                from vpn_lease import VpnTaskLease
            except ImportError:
                from contextlib import nullcontext as VpnTaskLease  # type: ignore
        with VpnTaskLease():
            portal_client = self._portal_for_job(job_id, job)
            self._import_cookies_into_client(portal_client, cookies_for_job)
            try:
                self._execute_inner(job_id, portal_client)
            finally:
                self._drop_job_portal(job_id)

    @staticmethod
    def _has_available_candidate(seats: dict[Any, Any], candidates: list[int]) -> bool:
        for candidate in candidates:
            seat = seats.get(candidate)
            if seat is not None and getattr(seat, "available_for_attempt", False):
                return True
        return False

    def _query_seats_with_recovery(
        self,
        job_id: str,
        portal_client: Any,
        token: str,
        room_id: int,
        date: str,
        budget: _ExecutionBudget,
        release_poll: bool = False,
    ) -> tuple[dict[Any, Any], str] | None:
        """Read one option's seat list; retry bounded transient failures.

        Only read-only GETs happen here.  A code 300 may refresh an opted-in
        token and retry.  Network/timeout/5xx/format/non-300 refusals are
        retried until the per-job read budget is spent; an explicit cancel or
        scheduler stop exits immediately without overwriting any verdict.
        """
        lock = self._lock_for(job_id)
        while True:
            with lock:
                job = self._load_locked(job_id)
                if job is None or job.get("state") != RUNNING or job.get("phase") != "idle":
                    return None
                now = self._now_ms()
                job["windowPollCount"] = int(job.get("windowPollCount", 0) or 0) + 1
                latest = _latest_step(job, STEP_SEAT_LIST)
                if not (isinstance(latest, dict) and latest.get("status") == "running"):
                    _append_step(job, STEP_SEAT_LIST, "running", at=now)
                self._save_or_log(job_id, job)
            try:
                seats_env = portal_client.list_seats(token, room_id, date)
            except PortalError as exc:
                self._log(logging.WARNING, job_id, "list_seats_failed:" + type(exc).__name__)
                if isinstance(exc, PortalApiError) and exc.code == 300:
                    with lock:
                        job = self._load_locked(job_id)
                        if job is None or job.get("state") != RUNNING:
                            return None
                        now = self._now_ms()
                        _update_step(
                            job, STEP_SEAT_LIST, {"running"}, "failed", detail="session_expired", at=now
                        )
                        _update_step(
                            job,
                            STEP_SESSION,
                            {"pending"},
                            "failed",
                            detail="session_expired",
                            at=now,
                            match_detail="checking",
                        )
                        self._save_or_log(job_id, job)
                    refreshed = self._relogin_or_expire(job_id, token, portal_client, budget=budget)
                    if refreshed is None:
                        return None
                    token = refreshed
                    continue
                retryable = _is_retryable_read_error(exc)
                detail = _portal_error_detail(exc)
                with lock:
                    job = self._load_locked(job_id)
                    if job is None or job.get("state") != RUNNING:
                        return None
                    _update_step(
                        job,
                        STEP_SEAT_LIST,
                        {"running"},
                        "running" if retryable else "failed",
                        detail="network_retry" if retryable else detail,
                        at=self._now_ms(),
                    )
                    self._save_or_log(job_id, job)
                if retryable and self._net_retry_wait(job_id, budget):
                    continue
                if self._stop_event.is_set():
                    return None
                if retryable:
                    with lock:
                        job = self._load_locked(job_id)
                        if job is not None and job.get("state") == RUNNING:
                            _update_step(
                                job,
                                STEP_SEAT_LIST,
                                {"running"},
                                "failed",
                                detail=detail,
                                at=self._now_ms(),
                            )
                            self._save_or_log(job_id, job)
                self._finish_error(job_id)
                return None

            with lock:
                job = self._load_locked(job_id)
                if job is None or job.get("state") != RUNNING:
                    return None
                now = self._now_ms()
                if seats_env.code == 0:
                    # Only an explicit code 0 proves the session was accepted
                    # for this read; the list itself is marked ok only after
                    # its payload parses successfully.
                    _update_step(
                        job,
                        STEP_SESSION,
                        {"pending"},
                        "ok",
                        detail="verified",
                        at=now,
                        match_detail="checking",
                    )
                elif seats_env.code == 300:
                    _update_step(job, STEP_SEAT_LIST, {"running"}, "failed", detail="session_expired", at=now)
                    _update_step(
                        job,
                        STEP_SESSION,
                        {"pending"},
                        "failed",
                        detail="session_expired",
                        at=now,
                        match_detail="checking",
                    )
                else:
                    self._log(logging.WARNING, job_id, "list_seats_refused")
                    _update_step(
                        job,
                        STEP_SEAT_LIST,
                        {"running"},
                        "running",
                        detail="network_retry",
                        at=now,
                    )
                self._save_or_log(job_id, job)

            if seats_env.code == 300:
                new_token = self._relogin_or_expire(job_id, token, portal_client, budget=budget)
                if new_token is None:
                    return None
                token = new_token
                continue
            if seats_env.code != 0:
                if release_poll:
                    release_delay = budget.next_release_poll_wait(self._window_poll_sec)
                    if release_delay > 0 and self._wait_interruptible(job_id, release_delay):
                        continue
                if self._net_retry_wait(job_id, budget):
                    continue
                if self._stop_event.is_set():
                    return None
                with lock:
                    job = self._load_locked(job_id)
                    if job is not None and job.get("state") == RUNNING:
                        _update_step(
                            job,
                            STEP_SEAT_LIST,
                            {"running"},
                            "failed",
                            detail="refused",
                            at=self._now_ms(),
                        )
                        self._save_or_log(job_id, job)
                self._finish_error(job_id)
                return None

            try:
                seats = parse_seat_list(seats_env.data)
            except PortalError as exc:
                detail = _portal_error_detail(exc)
                with lock:
                    job = self._load_locked(job_id)
                    if job is not None and job.get("state") == RUNNING:
                        _update_step(
                            job,
                            STEP_SEAT_LIST,
                            {"running"},
                            "running",
                            detail="network_retry",
                            at=self._now_ms(),
                        )
                        self._save_or_log(job_id, job)
                if self._net_retry_wait(job_id, budget):
                    continue
                if self._stop_event.is_set():
                    return None
                with lock:
                    job = self._load_locked(job_id)
                    if job is not None and job.get("state") == RUNNING:
                        _update_step(
                            job,
                            STEP_SEAT_LIST,
                            {"running"},
                            "failed",
                            detail=detail,
                            at=self._now_ms(),
                        )
                        self._save_or_log(job_id, job)
                self._finish_error(job_id)
                return None

            with lock:
                job = self._load_locked(job_id)
                if job is None or job.get("state") != RUNNING:
                    return None
                _update_step(job, STEP_SEAT_LIST, {"running"}, "ok", detail="loaded", at=self._now_ms())
                self._save_or_log(job_id, job)
            return seats, token

    def _execute_inner(self, job_id: str, portal_client: Any) -> None:
        lock = self._lock_for(job_id)
        now = self._now_ms()
        with lock:
            job = self._load_locked(job_id)
            if job is None or job.get("state") != SCHEDULED:
                return
            run_at = job.get("runAt")
            if not _is_int(run_at) or run_at > now:
                return
            plan = job["plan"]
            time_options = _time_options_from_plan(plan)
            if not time_options:
                self._set_terminal(job, ERROR, MESSAGE_ERROR, now)
                self._save_or_log(job_id, job)
                return
            if not _is_int(job.get("activeTimeIndex")) or job.get("activeTimeIndex", 0) < 0:
                job["activeTimeIndex"] = 0
            if not _is_int(job.get("windowPollCount")) or job.get("windowPollCount", 0) < 0:
                job["windowPollCount"] = 0
            job["state"] = RUNNING
            job["phase"] = "idle"
            job["message"] = MESSAGE_QUERYING
            job["updatedAt"] = now
            _update_step(job, STEP_WAIT, {"pending"}, "ok", at=now, detail="due")
            _append_step(job, STEP_SESSION, "pending", at=now, detail="checking")
            try:
                self.store.save(job_id, job)
            except StoreError:
                self._log(logging.ERROR, job_id, "store_write_failed")
                raise
            token = job["token"]
            acc_no = job["accNo"]

        budget = _ExecutionBudget(self._net_retry_sec, self._window_total_sec)
        room_id = plan["roomId"]
        candidates: list[int] = plan["candidateDevIds"]
        title = plan["testName"]
        memo = plan["memo"]

        # --- time options in priority order (preferred first, then backups)
        while True:
            with lock:
                job = self._load_locked(job_id)
                if job is None or job.get("state") != RUNNING or job.get("phase") != "idle":
                    return
                active_idx = job.get("activeTimeIndex", 0)
                if not _is_int(active_idx) or active_idx < 0 or active_idx >= len(time_options):
                    self._set_terminal(job, EXHAUSTED, MESSAGE_EXHAUSTED, self._now_ms())
                    self._save_or_log(job_id, job)
                    return
                option = time_options[active_idx]
                begin_time = option["beginTime"]
                end_time = option["endTime"]
                option_date = option["date"]

            # --- read seats for this option (GET: failure never submits)
            budget.begin_option_window(self._window_retry_sec)
            queried = self._query_seats_with_recovery(
                job_id, portal_client, token, room_id, option_date, budget, release_poll=True
            )
            if queried is None:
                return
            seats, token = queried

            # --- release-window retry when no candidate of this option is
            # currently bookable.  Explicit rule refusals never enter here.
            with lock:
                job = self._load_locked(job_id)
                if job is None or job.get("state") != RUNNING or job.get("phase") != "idle":
                    return
                current_index = job.get("currentIndex", 0)
            needs_window = (
                current_index == 0
                and self._window_retry_sec > 0.0
                and budget.window_remaining > 1e-6
                and not self._has_available_candidate(seats, candidates)
            )
            if needs_window:
                with lock:
                    job = self._load_locked(job_id)
                    if job is None or job.get("state") != RUNNING or job.get("phase") != "idle":
                        return
                    _update_step(
                        job,
                        STEP_SEAT_LIST,
                        {"ok"},
                        "running",
                        detail="waiting_window",
                        at=self._now_ms(),
                    )
                    self._save_or_log(job_id, job)
                option_remaining = min(self._window_retry_sec, budget.window_remaining)
                found_open = False
                while option_remaining > 1e-6 and budget.window_remaining > 1e-6:
                    wait_for = min(
                        self._window_poll_sec,
                        option_remaining,
                        budget.window_remaining,
                    )
                    if wait_for <= 1e-9:
                        break
                    wait_started = self._mono()
                    if not self._wait_interruptible(job_id, wait_for):
                        return
                    wait_elapsed = self._mono() - wait_started
                    # Count at least the requested wait, even with a stub clock.
                    spent_wait = wait_elapsed if math.isfinite(wait_elapsed) and wait_elapsed >= wait_for else wait_for
                    option_remaining -= spent_wait
                    budget.window_remaining = max(0.0, budget.window_remaining - spent_wait)

                    with lock:
                        job = self._load_locked(job_id)
                        if job is None or job.get("state") != RUNNING or job.get("phase") != "idle":
                            return
                    poll_started = self._mono()
                    polled = self._query_seats_with_recovery(
                        job_id, portal_client, token, room_id, option_date, budget
                    )
                    if polled is None:
                        return
                    seats, token = polled
                    poll_elapsed = self._mono() - poll_started
                    if math.isfinite(poll_elapsed) and poll_elapsed > 0.0:
                        option_remaining -= poll_elapsed
                        budget.window_remaining = max(0.0, budget.window_remaining - poll_elapsed)
                    if self._has_available_candidate(seats, candidates):
                        found_open = True
                        break
                    if option_remaining > 1e-6 and budget.window_remaining > 1e-6:
                        with lock:
                            job = self._load_locked(job_id)
                            if job is None or job.get("state") != RUNNING or job.get("phase") != "idle":
                                return
                            _update_step(
                                job,
                                STEP_SEAT_LIST,
                                {"ok"},
                                "running",
                                detail="waiting_window",
                                at=self._now_ms(),
                            )
                            self._save_or_log(job_id, job)
                if not found_open and not self._has_available_candidate(seats, candidates):
                    with lock:
                        job = self._load_locked(job_id)
                        if job is None or job.get("state") != RUNNING:
                            return
                        _update_step(
                            job,
                            STEP_SEAT_LIST,
                            {"ok", "running"},
                            "failed",
                            detail="window_exhausted",
                            at=self._now_ms(),
                        )
                        self._save_or_log(job_id, job)
                    self._log(logging.INFO, job_id, "window_exhausted")

            # --- candidates within the active time option
            switched = False
            while True:
                with lock:
                    job = self._load_locked(job_id)
                    if job is None or job.get("state") not in (RUNNING, RETRYING):
                        return
                    idx = job.get("currentIndex", 0)
                    total = job.get("total", len(candidates))
                    if not _is_int(idx) or idx < 0:
                        self._set_terminal(job, EXHAUSTED, MESSAGE_EXHAUSTED, self._now_ms())
                        self._save_or_log(job_id, job)
                        return
                    if idx >= total or idx >= len(candidates):
                        next_idx = active_idx + 1
                        if next_idx < len(time_options):
                            job["activeTimeIndex"] = next_idx
                            job["currentIndex"] = 0
                            job["captchaAttempts"] = 0
                            job["phase"] = "idle"
                            job["state"] = RUNNING
                            job["message"] = MESSAGE_QUERYING
                            job["updatedAt"] = self._now_ms()
                            self._save_or_log(job_id, job)
                            switched = True
                        else:
                            self._set_terminal(job, EXHAUSTED, MESSAGE_EXHAUSTED, self._now_ms())
                            self._save_or_log(job_id, job)
                            return
                    if not switched:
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
                if switched:
                    break
                seat = seats.get(seat_id)
                if seat is None or not seat.available_for_attempt:
                    with lock:
                        job = self._load_locked(job_id)
                        if job is None or job.get("state") not in (RUNNING, RETRYING):
                            return
                        _append_step(
                            job,
                            STEP_RULE,
                            "skipped",
                            seat_id=seat_id,
                            at=self._now_ms(),
                            detail=_rule_skip_detail(seat),
                        )
                        self._append_attempt(job, seat_id, "rule", "rule_refused")
                        self._advance(job, self._now_ms(), MESSAGE_RUNNING)
                        self._save_or_log(job_id, job)
                    continue
                with lock:
                    job = self._load_locked(job_id)
                    if job is None or job.get("state") not in (RUNNING, RETRYING):
                        return
                    _append_step(job, STEP_RULE, "ok", seat_id=seat_id, at=self._now_ms())
                    self._save_or_log(job_id, job)

                # --- tips (GET).  Code 300 is an explicit refusal (not an
                # ambiguous submission): optionally refresh and retry the GET.
                advanced = False
                while True:
                    with lock:
                        job = self._load_locked(job_id)
                        if job is None or job.get("state") not in (RUNNING, RETRYING):
                            return
                        latest_tips = _latest_step(job, STEP_TIPS)
                        if not (isinstance(latest_tips, dict) and latest_tips.get("status") == "running"):
                            _append_step(job, STEP_TIPS, "running", seat_id=seat_id, at=self._now_ms())
                        else:
                            latest_tips["at"] = self._now_ms()
                        self._save_or_log(job_id, job)
                    try:
                        tips_env = portal_client.get_tips(token, seat_id, seat.rule_id, begin_time)
                    except PortalError as exc:
                        self._log(logging.WARNING, job_id, "tips_failed:" + type(exc).__name__)
                        retryable = _is_retryable_read_error(exc)
                        detail = _portal_error_detail(exc)
                        with lock:
                            job = self._load_locked(job_id)
                            if job is not None and job.get("state") in (RUNNING, RETRYING):
                                _update_step(
                                    job,
                                    STEP_TIPS,
                                    {"running"},
                                    "running" if retryable else "failed",
                                    detail="network_retry" if retryable else detail,
                                    at=self._now_ms(),
                                )
                                self._save_or_log(job_id, job)
                        if retryable and self._net_retry_wait(job_id, budget):
                            continue
                        if self._stop_event.is_set():
                            return
                        with lock:
                            job = self._load_locked(job_id)
                            if job is not None and job.get("state") in (RUNNING, RETRYING):
                                _update_step(
                                    job,
                                    STEP_TIPS,
                                    {"running"},
                                    "failed",
                                    detail=detail,
                                    at=self._now_ms(),
                                )
                                self._save_or_log(job_id, job)
                        self._finish_error(job_id)
                        return
                    with lock:
                        job = self._load_locked(job_id)
                        if job is None or job.get("state") not in (RUNNING, RETRYING):
                            return
                        now = self._now_ms()
                        if tips_env.code == 0:
                            _update_step(job, STEP_TIPS, {"running"}, "ok", at=now)
                        elif tips_env.code == 300:
                            _update_step(
                                job, STEP_TIPS, {"running"}, "failed", detail="session_expired", at=now
                            )
                            self._append_attempt(job, seat_id, "session", "session_expired")
                        else:
                            _update_step(job, STEP_TIPS, {"running"}, "failed", detail="rule_refused", at=now)
                            self._append_attempt(job, seat_id, "tips", "rule_refused")
                            self._advance(job, now, MESSAGE_RUNNING)
                            advanced = True
                        self._save_or_log(job_id, job)
                    if tips_env.code == 300:
                        new_token = self._relogin_or_expire(job_id, token, portal_client, budget=budget)
                        if new_token is None:
                            return
                        token = new_token
                        continue
                    if advanced:
                        break
                    break
                if advanced:
                    continue

                # --- captcha loop for this candidate
                # Hold the shared cookie jar from image fetch through POST.
                with portal_client.exclusive():
                    while True:
                        session_rejected = False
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
                            _append_step(job, STEP_CAPTCHA, "running", seat_id=seat_id, at=self._now_ms())
                            self._save_or_log(job_id, job)
                        try:
                            image = portal_client.fetch_captcha(token)
                        except PortalApiError as exc:
                            if exc.code != 300:
                                # A captcha GET refusal is not a booking verdict.
                                # Nothing was submitted; stop honestly as error.
                                self._log(logging.WARNING, job_id, "captcha_refused")
                                with lock:
                                    job = self._load_locked(job_id)
                                    if job is None or job.get("state") not in (RUNNING, RETRYING):
                                        return
                                    if job.get("phase") != "idle":
                                        return
                                    _update_step(
                                        job,
                                        STEP_CAPTCHA,
                                        {"running"},
                                        "failed",
                                        detail="fetch_failed",
                                        at=self._now_ms(),
                                    )
                                    self._set_terminal(job, ERROR, MESSAGE_ERROR, self._now_ms())
                                    self._save_or_log(job_id, job)
                                return
                            with lock:
                                job = self._load_locked(job_id)
                                if job is None or job.get("state") not in (RUNNING, RETRYING):
                                    return
                                if job.get("phase") != "idle":
                                    return
                                _update_step(
                                    job,
                                    STEP_CAPTCHA,
                                    {"running"},
                                    "failed",
                                    detail="session_expired",
                                    at=self._now_ms(),
                                )
                                self._append_attempt(job, seat_id, "session", "session_expired")
                                self._save_or_log(job_id, job)
                            new_token = self._relogin_or_expire(job_id, token, portal_client, budget=budget)
                            if new_token is None:
                                return
                            token = new_token
                            # Same candidate, fresh token/cookies and a new image.
                            # No reservation POST was attempted with this image.
                            continue
                        except PortalError as exc:
                            self._log(logging.WARNING, job_id, "captcha_failed:" + type(exc).__name__)
                            with lock:
                                job = self._load_locked(job_id)
                                if job is not None and job.get("state") in (RUNNING, RETRYING):
                                    _update_step(
                                        job,
                                        STEP_CAPTCHA,
                                        {"running"},
                                        "failed",
                                        detail=_portal_error_detail(exc),
                                        at=self._now_ms(),
                                    )
                                    self._save_or_log(job_id, job)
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
                                _update_step(
                                    job,
                                    STEP_CAPTCHA,
                                    {"running"},
                                    "failed",
                                    detail="ocr_failed",
                                    at=self._now_ms(),
                                )
                                self._set_terminal(job, ERROR, MESSAGE_ERROR, self._now_ms())
                                self._save_or_log(job_id, job)
                            return
                        # The image was fetched and recognized (never store the
                        # captcha text itself).  Whether the portal accepts it is
                        # decided only by the reservation POST below.  Persist
                        # before the submitting-marker reload.
                        with lock:
                            job = self._load_locked(job_id)
                            if job is None or job.get("state") not in (RUNNING, RETRYING):
                                return
                            if job.get("phase") != "idle":
                                return
                            _update_step(
                                job,
                                STEP_CAPTCHA,
                                {"running"},
                                "ok",
                                detail="recognized",
                                at=self._now_ms(),
                            )
                            self._save_or_log(job_id, job)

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
                            _append_step(job, STEP_SUBMIT, "running", seat_id=seat_id, at=self._now_ms())
                            try:
                                self.store.save(job_id, job)
                            except StoreError:
                                self._log(logging.ERROR, job_id, "store_write_failed")
                                raise
                            attempt_no = job["captchaAttempts"]

                        # --- the one and only reservation POST for this captcha
                        try:
                            result_env = portal_client.submit(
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
                                    _update_step(
                                        job,
                                        STEP_SUBMIT,
                                        {"running"},
                                        "uncertain",
                                        detail="network_uncertain",
                                        at=self._now_ms(),
                                        seat_id=seat_id,
                                    )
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
                                _update_step(
                                    job,
                                    STEP_SUBMIT,
                                    {"running"},
                                    "ok",
                                    detail="accepted",
                                    at=now,
                                    seat_id=seat_id,
                                )
                                self._append_attempt(job, seat_id, "submit", "accepted")
                                self._set_terminal(job, SUCCESS, MESSAGE_SUCCESS, now)
                                self._save_or_log(job_id, job)
                                return
                            if result_env.code == 300:
                                # Explicit code 300 is a known refusal, not an
                                # ambiguous POST outcome.  Record it, release the
                                # submit marker, then optionally refresh the token.
                                _update_step(
                                    job,
                                    STEP_SUBMIT,
                                    {"running"},
                                    "failed",
                                    detail="session_expired",
                                    at=now,
                                    seat_id=seat_id,
                                )
                                self._append_attempt(job, seat_id, "session", "session_expired")
                                self._save_or_log(job_id, job)
                                session_rejected = True
                            elif is_captcha_rejection(result_env.message):
                                # The POST is a known refusal: the captcha that was
                                # fetched+recognized for it is rejected as a whole.
                                _update_step(
                                    job,
                                    STEP_SUBMIT,
                                    {"running"},
                                    "failed",
                                    detail="rejected",
                                    at=now,
                                    seat_id=seat_id,
                                )
                                _update_step(
                                    job,
                                    STEP_CAPTCHA,
                                    {"ok"},
                                    "failed",
                                    detail="rejected",
                                    at=now,
                                    match_detail="recognized",
                                )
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
                            else:
                                # Explicit business rejection at a nonzero code: safe to
                                # move to the next candidate; never treated as success.
                                _update_step(
                                    job,
                                    STEP_SUBMIT,
                                    {"running"},
                                    "failed",
                                    detail="rejected",
                                    at=now,
                                    seat_id=seat_id,
                                )
                                self._append_attempt(job, seat_id, "submit", "rejected")
                                self._advance(job, now, MESSAGE_RUNNING)
                                self._save_or_log(job_id, job)
                                break
                        if session_rejected:
                            new_token = self._relogin_or_expire(job_id, token, portal_client, budget=budget)
                            if new_token is None:
                                return
                            token = new_token
                            if attempt_no >= MAX_CAPTCHA_SUBMISSIONS:
                                # A known-refused submission consumes one of the
                                # candidate's three allowed POST attempts.  With
                                # the refreshed session continue at the next seat.
                                with lock:
                                    job = self._load_locked(job_id)
                                    if job is None or job.get("state") not in (RUNNING, RETRYING):
                                        return
                                    if job.get("phase") != "idle":
                                        return
                                    self._advance(job, self._now_ms(), MESSAGE_RUNNING)
                                    self._save_or_log(job_id, job)
                                break
                            # Fresh image and fresh token for this same candidate;
                            # the rejected POST is never replayed.
                            continue
            if switched:
                continue
            return

    def _save_or_log(self, job_id: str, job: dict[str, Any]) -> None:
        try:
            self.store.save(job_id, job)
        except StoreError:
            self._log(logging.ERROR, job_id, "store_write_failed")
            raise
