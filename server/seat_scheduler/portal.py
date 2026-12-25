"""Low-level client for the library portal (read + one reservation POST).

No login, no captcha solving service, no proxy, no real network use in tests.
The only configured origin is the portal URL passed at construction; in
production that is the fixed ``http://58.154.100.28/ic-web/`` origin.  A
shared CookieJar is mandatory because the captcha challenge is bound to it.
"""

from __future__ import annotations

import http.client
import http.cookiejar
import json
import socket
import threading
import time
import urllib.request
from contextlib import contextmanager
from dataclasses import dataclass
from email.message import Message
from typing import Any, Callable, Iterator, Mapping
from urllib.parse import quote, urlencode, urlsplit

PORTAL_BASE_URL = "http://58.154.100.28/ic-web/"
DEFAULT_BOOKING_TITLE = "图书馆座位预约"
DEFAULT_TIMEOUT_SECONDS = 15.0
MAX_JSON_BYTES = 4 * 1024 * 1024
MAX_CAPTCHA_BYTES = 1024 * 1024
MAX_TRANSPORT_BYTES = 4 * 1024 * 1024
DEFAULT_MIN_REQUEST_INTERVAL = 0.8

_EXPLICIT_UNAVAILABLE = frozenset(
    {
        "false",
        "0",
        "closed",
        "close",
        "disabled",
        "disable",
        "unavailable",
        "stopped",
        "stop",
        "off",
        "no",
        "不可用",
        "关闭",
        "已关闭",
        "停用",
        "未开放",
        "暂停",
    }
)
_SEAT_WRAPPER_KEYS = ("seatList", "list", "records", "rows", "data")


class PortalError(Exception):
    """Base class for failures while talking to the portal."""


class PortalNetworkError(PortalError):
    """Connection/timeout/reset before a complete HTTP response was read."""


class PortalFormatError(PortalError):
    """HTTP body/header/shape was not what the protocol requires."""


class PortalHttpError(PortalError):
    def __init__(self, status: int):
        super().__init__(f"portal http status {status}")
        self.status = status


class PortalApiError(PortalError):
    def __init__(self, code: int, message: str = ""):
        super().__init__(f"portal api code {code}")
        self.code = code
        self.message = message


@dataclass(frozen=True)
class PortalResponse:
    status: int
    headers: Mapping[str, str]
    body: bytes


@dataclass(frozen=True)
class PortalEnvelope:
    code: int
    message: str
    data: Any = None


@dataclass(frozen=True)
class SeatInfo:
    dev_id: int
    rule_id: int | None
    only_view: bool
    explicitly_unavailable: bool

    @property
    def available_for_attempt(self) -> bool:
        return (
            not self.only_view
            and not self.explicitly_unavailable
            and self.rule_id is not None
            and self.rule_id > 0
        )


class _CookieResponse:
    def __init__(self, headers: Message):
        self._headers = headers

    def info(self) -> Message:
        return self._headers


def is_captcha_rejection(message: Any) -> bool:
    if not isinstance(message, str):
        return False
    return (
        ("验证码" in message)
        or ("驗證碼" in message)
        or ("驗證码" in message)
        or ("验证碼" in message)
        or ("captcha" in message.lower())
    )


def _header(headers: Mapping[str, str], name: str) -> str:
    lowered = name.lower()
    for key, value in headers.items():
        if key.lower() == lowered:
            return value
    return ""


def _valid_token(token: Any) -> bool:
    if not isinstance(token, str) or not token or len(token) > 4096:
        return False
    return all(0x21 <= ord(ch) <= 0x7E for ch in token)


class HttpTransport:
    """Minimal HTTP transport with one shared cookiejar and no redirects."""

    def __init__(
        self,
        base_url: str = PORTAL_BASE_URL,
        cookie_jar: Any | None = None,
        timeout: float = DEFAULT_TIMEOUT_SECONDS,
        max_response_bytes: int = MAX_TRANSPORT_BYTES,
    ):
        parts = urlsplit(base_url)
        if (
            parts.scheme not in ("http", "https")
            or not parts.hostname
            or parts.username is not None
            or parts.password is not None
            or parts.path != "/ic-web/"
            or parts.query
            or parts.fragment
        ):
            raise ValueError("invalid portal base url")
        try:
            port = parts.port or (443 if parts.scheme == "https" else 80)
        except ValueError as exc:
            raise ValueError("invalid portal base url") from exc
        self.base_url = base_url
        self._scheme = parts.scheme
        self._host = parts.hostname
        self._port = port
        self._timeout = float(timeout)
        self._max_response_bytes = int(max_response_bytes)
        self.cookie_jar = cookie_jar if cookie_jar is not None else http.cookiejar.CookieJar()

    def _validate_url(self, url: str) -> Any:
        if not isinstance(url, str) or not url or any(ord(ch) <= 0x20 or ord(ch) == 0x7F for ch in url):
            raise PortalFormatError("invalid portal url")
        parts = urlsplit(url)
        try:
            port = parts.port or (443 if parts.scheme == "https" else 80)
        except ValueError as exc:
            raise PortalFormatError("invalid portal url") from exc
        if (
            parts.scheme != self._scheme
            or parts.hostname != self._host
            or port != self._port
            or parts.username is not None
            or parts.password is not None
            or parts.fragment
            or not parts.path.startswith("/ic-web/")
            or "\\" in parts.path
            or ".." in parts.path.split("/")
        ):
            raise PortalFormatError("portal url outside configured origin")
        return parts

    def request(
        self,
        method: str,
        url: str,
        headers: Mapping[str, str] | None = None,
        body: bytes | None = None,
    ) -> PortalResponse:
        parts = self._validate_url(url)
        target = parts.path + (("?" + parts.query) if parts.query else "")
        req = urllib.request.Request(url, data=body if method != "GET" else None, headers=dict(headers or {}), method=method)
        self.cookie_jar.add_cookie_header(req)
        outgoing = {key: value for key, value in req.header_items() if key.lower() != "host"}
        try:
            from .socks_tunnel import make_http_connection
        except ImportError:
            from socks_tunnel import make_http_connection
        conn: http.client.HTTPConnection | None = None
        try:
            conn = make_http_connection(self._host, self._port, self._scheme, self._timeout)
            conn.request(method, target, body=body if method != "GET" else None, headers=outgoing)
            response = conn.getresponse()
            status = int(response.status)
            response_headers = response.headers
            # A complete set of headers has arrived; capture Set-Cookie before
            # reading the body so even an error response cannot lose it.
            self.cookie_jar.extract_cookies(_CookieResponse(response_headers), req)
            chunks: list[bytes] = []
            total = 0
            while True:
                chunk = response.read(64 * 1024)
                if not chunk:
                    break
                total += len(chunk)
                if total > self._max_response_bytes:
                    raise PortalFormatError("portal response too large")
                chunks.append(chunk)
            headers_lower = {key.lower(): value for key, value in response_headers.items()}
            return PortalResponse(status=status, headers=headers_lower, body=b"".join(chunks))
        except PortalError:
            raise
        except (socket.timeout, TimeoutError, OSError, http.client.HTTPException, UnicodeError) as exc:
            raise PortalNetworkError("portal transport failed") from exc
        finally:
            if conn is not None:
                try:
                    conn.close()
                except Exception:
                    pass


def _parse_int_positive(value: Any) -> int | None:
    if isinstance(value, bool):
        return None
    if isinstance(value, int):
        return value if 0 < value <= 9_223_372_036_854_775_807 else None
    if isinstance(value, str) and 0 < len(value) <= 19 and value.isascii() and value.isdigit():
        parsed = int(value)
        return parsed if 0 < parsed <= 9_223_372_036_854_775_807 else None
    return None


def _bool_or_none(value: Any) -> bool | None:
    if isinstance(value, bool):
        return value
    if isinstance(value, int) and value in (0, 1):
        return bool(value)
    if isinstance(value, str):
        lowered = value.strip().lower()
        if lowered in ("true", "1", "yes"):
            return True
        if lowered in ("false", "0", "no"):
            return False
    return None


def _scalar_text(value: Any) -> str:
    if value is None:
        return ""
    if isinstance(value, bool):
        return "true" if value else "false"
    if isinstance(value, (int, float)):
        return str(value).strip().lower()
    if isinstance(value, str):
        return value.strip().lower()
    return "__invalid__"


def parse_seat(raw: Any) -> SeatInfo | None:
    if not isinstance(raw, dict):
        return None
    dev_id = _parse_int_positive(raw.get("devId"))
    if dev_id is None:
        dev_id = _parse_int_positive(raw.get("id"))
    if dev_id is None:
        return None
    rule_id = _parse_int_positive(raw.get("resvRuleId"))
    if rule_id is None:
        rule = raw.get("resvRule")
        if isinstance(rule, dict):
            rule_id = _parse_int_positive(rule.get("ruleId"))
    if "onlyView" not in raw or raw.get("onlyView") is None:
        only_view = False
    else:
        parsed_only = _bool_or_none(raw.get("onlyView"))
        only_view = True if parsed_only is None else parsed_only
    status_text = _scalar_text(raw.get("status"))
    open_text = _scalar_text(raw.get("openState"))
    explicitly_unavailable = (
        status_text in _EXPLICIT_UNAVAILABLE
        or open_text in _EXPLICIT_UNAVAILABLE
        or status_text == "__invalid__"
        or open_text == "__invalid__"
    )
    return SeatInfo(
        dev_id=dev_id,
        rule_id=rule_id,
        only_view=only_view,
        explicitly_unavailable=explicitly_unavailable,
    )


def parse_seat_list(data: Any) -> dict[int, SeatInfo]:
    """Parse the portal's data array (or known list wrappers) defensively."""
    if isinstance(data, list):
        items = data
    elif isinstance(data, dict):
        items = None
        for key in _SEAT_WRAPPER_KEYS:
            candidate = data.get(key)
            if isinstance(candidate, list):
                items = candidate
                break
        if items is None:
            raise PortalFormatError("seat list wrapper missing")
    else:
        raise PortalFormatError("seat list data is not an array")
    result: dict[int, SeatInfo] = {}
    for item in items:
        seat = parse_seat(item)
        if seat is not None and seat.dev_id not in result:
            result[seat.dev_id] = seat
    return result


class PortalClient:
    """JSON + captcha portal calls with serialized shared-cookie state."""

    def __init__(
        self,
        transport: Any | None = None,
        *,
        ocr: Callable[[bytes], Any] | None = None,
        base_url: str = PORTAL_BASE_URL,
        now_ms: Callable[[], int] | None = None,
        mono: Callable[[], float] = time.monotonic,
        sleep: Callable[[float], None] = time.sleep,
        min_request_interval: float = DEFAULT_MIN_REQUEST_INTERVAL,
    ):
        self.transport = transport if transport is not None else HttpTransport(base_url=base_url)
        self.ocr = ocr
        self._lock = threading.RLock()
        self._now_ms = now_ms or (lambda: int(time.time() * 1000))
        self._mono = mono
        self._sleep = sleep
        self._min_interval = max(0.0, float(min_request_interval))
        self._last_request_at: float | None = None
        self._last_captcha_id = 0

    @contextmanager
    def exclusive(self) -> Iterator[None]:
        """Hold across captcha fetch + OCR + submit so cookies cannot interleave."""
        with self._lock:
            yield

    def adopt_cookie_jar(self, jar: Any) -> bool:
        """Bind a freshly authenticated jar before continuing a reservation.

        Called by the single-flight relogin coordinator while the caller's
        exclusive section is held.  The RLock is re-entrant for that caller;
        other portal calls wait until the swap has completed.
        """
        if jar is None or not hasattr(self.transport, "cookie_jar"):
            return False
        with self._lock:
            self.transport.cookie_jar = jar
        return True

    def _pace_locked(self) -> None:
        if self._min_interval > 0:
            now = self._mono()
            if self._last_request_at is not None:
                wait = self._last_request_at + self._min_interval - now
                if wait > 0:
                    self._sleep(wait)
            self._last_request_at = self._mono()
        else:
            self._last_request_at = self._mono()

    def _request(
        self,
        method: str,
        path_and_query: str,
        headers: Mapping[str, str],
        body: bytes | None = None,
    ) -> PortalResponse:
        if not path_and_query.startswith("/ic-web/") or ".." in path_and_query.split("/"):
            raise PortalFormatError("bad portal path")
        if hasattr(self.transport, "base_url"):
            url = self.transport.base_url.rstrip("/") + "/" + path_and_query[len("/ic-web/") :]
        else:
            # Fake transports normally inspect the relative path; give them a
            # fixed synthetic origin so behavior matches production code.
            url = PORTAL_BASE_URL.rstrip("/") + "/" + path_and_query[len("/ic-web/") :]
        response = self.transport.request(method, url, dict(headers), body)
        if not isinstance(response, PortalResponse):
            # Duck-typed fake responses are accepted if they expose the fields.
            try:
                response = PortalResponse(response.status, response.headers, response.body)
            except Exception as exc:
                raise PortalFormatError("bad transport response") from exc
        return response

    @staticmethod
    def _auth_headers(token: Any) -> dict[str, str]:
        if not _valid_token(token):
            raise PortalFormatError("invalid portal token")
        return {
            "Accept": "application/json, text/plain, */*",
            "lan": "1",
            "token": token,
        }

    @staticmethod
    def _parse_json_envelope(response: PortalResponse) -> PortalEnvelope:
        if not (200 <= response.status < 300):
            raise PortalHttpError(response.status)
        raw = response.body
        if not isinstance(raw, (bytes, bytearray)) or len(raw) > MAX_JSON_BYTES or len(raw) == 0:
            raise PortalFormatError("bad portal json size")
        try:
            obj = json.loads(bytes(raw).decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError, ValueError) as exc:
            raise PortalFormatError("invalid portal json") from exc
        if not isinstance(obj, dict):
            raise PortalFormatError("portal json is not an object")
        code = obj.get("code")
        if type(code) is not int:
            raise PortalFormatError("portal code missing")
        message = obj.get("message")
        if not isinstance(message, str):
            message = ""
        return PortalEnvelope(code=code, message=message, data=obj.get("data"))

    def list_seats(self, token: str, room_id: int, date: str) -> PortalEnvelope:
        if type(room_id) is not int or room_id <= 0:
            raise ValueError("bad room id")
        query = urlencode(
            [("roomIds", str(room_id)), ("resvDates", date), ("sysKind", "8")],
            quote_via=quote,
        )
        headers = self._auth_headers(token)
        with self._lock:
            self._pace_locked()
            response = self._request("GET", "/ic-web/reserve?" + query, headers)
        return self._parse_json_envelope(response)

    def get_tips(self, token: str, dev_id: int, rule_id: int, choose_begin_time: str) -> PortalEnvelope:
        if type(dev_id) is not int or dev_id <= 0 or type(rule_id) is not int or rule_id <= 0:
            raise ValueError("bad tips parameters")
        query = urlencode(
            [
                ("devId", str(dev_id)),
                ("classKind", "8"),
                ("resvRuleId", str(rule_id)),
                ("chooseBeginTime", choose_begin_time),
                ("isConsole", "false"),
            ],
            quote_via=quote,
        )
        headers = self._auth_headers(token)
        with self._lock:
            self._pace_locked()
            response = self._request("GET", "/ic-web/device/tips?" + query, headers)
        return self._parse_json_envelope(response)

    def fetch_captcha(self, token: str) -> bytes:
        headers = self._auth_headers(token)
        headers["Accept"] = "image/jpeg, image/png, */*;q=0.8"
        with self._lock:
            stamp = int(self._now_ms())
            if stamp <= self._last_captcha_id:
                stamp = self._last_captcha_id + 1
            self._last_captcha_id = stamp
            self._pace_locked()
            response = self._request("GET", f"/ic-web/captcha?id={stamp}", headers)
        if not (200 <= response.status < 300):
            raise PortalHttpError(response.status)
        body = response.body
        if not isinstance(body, (bytes, bytearray)) or len(body) == 0 or len(body) > MAX_CAPTCHA_BYTES:
            raise PortalFormatError("bad captcha size")
        data = bytes(body)
        ctype = _header(response.headers, "content-type").split(";", 1)[0].strip().lower()
        if ctype.startswith("image/"):
            is_jpeg = data.startswith(b"\xff\xd8\xff")
            is_png = data.startswith(b"\x89PNG\r\n\x1a\n")
            if not (is_jpeg or is_png):
                raise PortalFormatError("captcha image magic mismatch")
            return data
        if "json" in ctype or data.lstrip().startswith(b"{"):
            try:
                envelope = self._parse_json_envelope(response)
            except PortalHttpError as exc:
                raise PortalApiError(0, "") from exc
            if envelope.code == 0:
                raise PortalFormatError("expected image, got ok json")
            raise PortalApiError(envelope.code, envelope.message)
        raise PortalFormatError("unexpected captcha content type")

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
        if type(acc_no) is not int or acc_no <= 0 or type(dev_id) is not int or dev_id <= 0:
            raise ValueError("bad submit parameters")
        safe_title = title.strip() if isinstance(title, str) else ""
        if not safe_title:
            safe_title = DEFAULT_BOOKING_TITLE
        payload = {
            "sysKind": 8,
            "appAccNo": acc_no,
            "memberKind": 1,
            "resvMember": [acc_no],
            "resvBeginTime": begin_time,
            "resvEndTime": end_time,
            "testName": safe_title,
            "captcha": captcha,
            "resvProperty": 0,
            "resvDev": [dev_id],
            "memo": memo,
        }
        body = json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
        headers = self._auth_headers(token)
        headers["Content-Type"] = "application/json; charset=UTF-8"
        with self._lock:
            self._pace_locked()
            response = self._request("POST", "/ic-web/reserve", headers, body)
        return self._parse_json_envelope(response)
