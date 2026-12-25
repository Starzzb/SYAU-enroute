"""In-memory single-flight coordinator for explicitly opted-in re-login.

No credential is stored here.  The cache key is a per-process keyed digest,
and a cache entry contains only a freshly issued portal token (or a negative
outcome) for a short TTL.  Callers must already have validated the credential
strings.
"""

from __future__ import annotations

import hashlib
import hmac
import secrets
import threading
import time
from collections import OrderedDict
from dataclasses import dataclass, field
from typing import Any, Callable


_TRANSIENT_AUTH_CODES = frozenset(
    {
        "auth_network_error",
        "auth_transport_failed",
        "auth_address_http_error",
        "cas_login_page_http_error",
        "cas_rsa_http_error",
        "cas_login_http_error",
    }
)


def is_transient_login_error(exc: BaseException) -> bool:
    """Best-effort classification for a transient CAS/portal transport error.

    Only fixed exception classes and fixed UnifiedAuthError codes are matched;
    exception text is never logged or returned.  Invalid credentials and
    unexpected login errors are NOT transient, so they keep the password
    attempt cap and do not trigger a retry loop.
    """
    if isinstance(exc, (TimeoutError, ConnectionError, OSError)):
        return True
    name = type(exc).__name__
    if name == "PortalNetworkError":
        return True
    if name == "PortalHttpError":
        status = getattr(exc, "status", None)
        return isinstance(status, int) and (status >= 500 or status in (408, 429))
    if name == "UnifiedAuthError" and isinstance(exc, RuntimeError):
        return str(exc) in _TRANSIENT_AUTH_CODES
    return False


def _valid_token(value: Any) -> bool:
    return (
        isinstance(value, str)
        and 0 < len(value) <= 4096
        and all(0x21 <= ord(ch) <= 0x7E for ch in value)
    )


@dataclass(frozen=True)
class ReloginSession:
    """A new portal token plus an optional idempotent cookie-jar adoption."""

    token: str = field(repr=False)
    activate: Callable[[], None] | None = field(default=None, repr=False, compare=False)


@dataclass(frozen=True)
class _Entry:
    rejected_token: str = field(repr=False)
    session: ReloginSession | None = field(repr=False)
    at: float
    failure: str | None = field(default=None, repr=False)


class ReloginCoordinator:
    """Serialize logins and let waiters share one outcome.

    A fresh successful login is reused for any caller presenting a different
    (older) rejected token while the entry is fresh.  A failed login is reused
    for callers presenting the same rejected token, so a burst of jobs cannot
    turn one expired session into a burst of password attempts.
    """

    def __init__(
        self,
        login: Callable[[str, str], Any],
        *,
        ttl_seconds: float = 120.0,
        max_entries: int = 64,
        mono: Callable[[], float] = time.monotonic,
    ):
        if not callable(login):
            raise TypeError("login must be callable")
        self._login = login
        self._ttl = max(1.0, float(ttl_seconds))
        self._max_entries = max(1, int(max_entries))
        self._mono = mono
        self._lock = threading.Lock()
        self._key_secret = secrets.token_bytes(32)
        self._entries: OrderedDict[bytes, _Entry] = OrderedDict()

    def _key(self, username: str, password: str) -> bytes:
        digest = hmac.new(self._key_secret, b"enroute-seat-relogin-v1\0", hashlib.sha256)
        digest.update(username.encode("utf-8"))
        digest.update(b"\0")
        digest.update(password.encode("utf-8"))
        return digest.digest()

    @staticmethod
    def _session_from(value: Any) -> ReloginSession | None:
        if isinstance(value, ReloginSession):
            session = value
        elif isinstance(value, str):
            session = ReloginSession(value)
        else:
            return None
        return session if _valid_token(session.token) else None

    @staticmethod
    def _activate(session: ReloginSession) -> bool:
        if session.activate is None:
            return True
        try:
            session.activate()
        except Exception:
            return False
        return True

    def _fresh(self, entry: _Entry | None, now: float) -> bool:
        return entry is not None and now - entry.at <= self._ttl

    def reauthenticate(self, username: str, password: str, rejected_token: str) -> str | None:
        """Return a usable new token, or ``None``.  Never logs its inputs."""
        return self.reauthenticate_outcome(username, password, rejected_token)[0]

    def reauthenticate_outcome(
        self, username: str, password: str, rejected_token: str
    ) -> tuple[str | None, str]:
        """Return ``(new_token_or_none, outcome)``.

        ``outcome`` is one of ``ok``, ``failed`` (credentials, activation or
        shape failure; cached for the same rejected token) or ``transient``
        (network/timeout/5xx; never negatively cached so a bounded caller
        retry can attempt login again without consuming the password budget).
        """
        if not isinstance(username, str) or not isinstance(password, str) or not isinstance(rejected_token, str):
            return None, "failed"
        key = self._key(username, password)
        outcome: ReloginSession | None = None
        with self._lock:
            now = self._mono()
            entry = self._entries.get(key)
            reuse = False
            if self._fresh(entry, now):
                assert entry is not None
                session = entry.session
                if session is not None:
                    # A different newer token: another caller already refreshed
                    # the portal session.  Re-adopt its cookie jar if provided.
                    if session.token != rejected_token:
                        self._entries.move_to_end(key)
                        outcome, reuse = session, True
                    # Same token string returned by a very recent login: it is
                    # still the single-flight result for this rejected token.
                    elif entry.rejected_token == rejected_token:
                        self._entries.move_to_end(key)
                        outcome, reuse = session, True
                elif entry.rejected_token == rejected_token:
                    # Share the failure rather than retrying credentials.
                    self._entries.move_to_end(key)
                    return None, "failed"
            if not reuse and outcome is None:
                if entry is not None:
                    self._entries.pop(key, None)

                try:
                    outcome = self._session_from(self._login(username, password))
                except Exception as exc:
                    if is_transient_login_error(exc):
                        # Never cache a transient network failure: the caller
                        # may retry after a bounded backoff.  It also must not
                        # behave like a wrong-password negative cache.
                        self._entries.pop(key, None)
                        return None, "transient"
                    outcome = None
                if outcome is None:
                    self._entries[key] = _Entry(
                        rejected_token=rejected_token,
                        session=None,
                        at=self._mono(),
                        failure="failed",
                    )
                    self._entries.move_to_end(key)
                    while len(self._entries) > self._max_entries:
                        self._entries.popitem(last=False)
                    return None, "failed"
                self._entries[key] = _Entry(
                    rejected_token=rejected_token,
                    session=outcome,
                    at=self._mono(),
                )
                self._entries.move_to_end(key)
                while len(self._entries) > self._max_entries:
                    self._entries.popitem(last=False)

        # Cookie-jar adoption takes the portal mutex.  A worker may call us
        # while it already holds that mutex (captcha / submit), so activation
        # must happen after releasing the coordinator mutex: never acquire
        # the portal mutex while holding ours (lock inversion).
        if not self._activate(outcome):
            # Do not let later callers reuse a session whose cookie jar could
            # not be adopted.  Only invalidate it if the entry still points to
            # this exact session; another caller may already have refreshed it.
            with self._lock:
                current = self._entries.get(key)
                if current is not None and current.session is outcome:
                    self._entries[key] = _Entry(
                        rejected_token=current.rejected_token,
                        session=None,
                        at=self._mono(),
                        failure="failed",
                    )
                    self._entries.move_to_end(key)
            return None, "failed"
        return outcome.token, "ok"

    def clear(self) -> None:
        with self._lock:
            self._entries.clear()
