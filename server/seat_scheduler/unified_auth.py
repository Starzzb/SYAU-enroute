"""Explicitly opted-in unified-identity login for a fresh portal token.

This module only performs the ordinary CAS login flow (GET login page, GET
RSA key, POST encrypted form, follow redirects, read ``auth/userInfo``).  It
does not solve or bypass a login captcha and makes no claim that a real
account has been verified: production usage is unverified until exercised
with a disposable account by the operator.

The form follows the App's proven CAS client layout: ``ul``, ``pl``, ``lt``
and ``execution`` are each RSA/PKCS#1-v1.5 encrypted with the CAS key and
Base64 encoded, then URL-encoded.  No credential, form body, ticket or token
is logged or placed in an exception message.
"""

from __future__ import annotations

import base64
import binascii
import html
import http.client
import http.cookiejar
import json
import re
import socket
import ssl
import urllib.request
from dataclasses import dataclass, field
from typing import Any, Mapping
from urllib.parse import parse_qs, urlencode, urljoin, urlsplit

try:  # package import
    from .portal import PORTAL_BASE_URL, PortalError, PortalFormatError, PortalResponse, PortalNetworkError
except ImportError:  # direct execution / flat sys.path
    from portal import PORTAL_BASE_URL, PortalError, PortalFormatError, PortalResponse, PortalNetworkError

UNIFIED_CAS_ORIGIN = "https://pass.syau.edu.cn"
UNIFIED_LOGIN_PATH = "/tpass/login"
UNIFIED_RSA_PATH = "/tpass/rsa"
DEFAULT_AUTH_TIMEOUT_SECONDS = 15.0
MAX_AUTH_RESPONSE_BYTES = 2 * 1024 * 1024
MAX_REDIRECTS = 8
MAX_USERNAME_CHARS = 64
MAX_PASSWORD_BYTES = 256

_ATTR_RE = re.compile(r"([A-Za-z_:][-A-Za-z0-9_:.]*)\s*=\s*(?:\"([^\"]*)\"|'([^']*)'|([^\s\"'=<>`]+))")
_INPUT_RE = re.compile(r"<input\b([^>]*)>", re.IGNORECASE)


class UnifiedAuthError(RuntimeError):
    """Generic authentication failure; never embeds server content."""


@dataclass(frozen=True)
class AuthSession:
    token: str = field(repr=False)
    cookies: Any = field(repr=False)


def _valid_session_token(value: Any) -> bool:
    return (
        isinstance(value, str)
        and 0 < len(value) <= 4096
        and all(0x21 <= ord(ch) <= 0x7E for ch in value)
    )


def _header(headers: Mapping[str, str], name: str) -> str:
    wanted = name.lower()
    for key, value in headers.items():
        if key.lower() == wanted:
            return value
    return ""


def _json_object(body: bytes) -> dict[str, Any]:
    if not isinstance(body, (bytes, bytearray)) or not body or len(body) > MAX_AUTH_RESPONSE_BYTES:
        raise UnifiedAuthError("bad_json")
    try:
        value = json.loads(bytes(body).decode("utf-8"))
    except (UnicodeDecodeError, ValueError):
        raise UnifiedAuthError("bad_json") from None
    if not isinstance(value, dict):
        raise UnifiedAuthError("bad_json")
    return value


def _origin_of(parts: Any) -> tuple[str, str, int]:
    scheme = parts.scheme.lower()
    host = (parts.hostname or "").lower()
    try:
        port = parts.port or (443 if scheme == "https" else 80 if scheme == "http" else -1)
    except ValueError:
        raise UnifiedAuthError("bad_auth_url") from None
    return scheme, host, port


def _validate_common_url(url: Any) -> Any:
    if not isinstance(url, str) or not url or len(url) > 8192:
        raise UnifiedAuthError("bad_auth_url")
    if any(ord(ch) <= 0x20 or ord(ch) == 0x7F for ch in url) or "\\" in url:
        raise UnifiedAuthError("bad_auth_url")
    try:
        parts = urlsplit(url)
    except ValueError:
        raise UnifiedAuthError("bad_auth_url") from None
    _origin_of(parts)
    if parts.username is not None or parts.password is not None:
        raise UnifiedAuthError("bad_auth_url")
    if ".." in parts.path.split("/"):
        raise UnifiedAuthError("bad_auth_url")
    return parts


class AuthHttpTransport:
    """Small HTTP(S) transport across only the fixed portal and CAS origins."""

    def __init__(
        self,
        *,
        base_url: str = PORTAL_BASE_URL,
        timeout: float = DEFAULT_AUTH_TIMEOUT_SECONDS,
        max_response_bytes: int = MAX_AUTH_RESPONSE_BYTES,
        ssl_context: ssl.SSLContext | None = None,
    ):
        base = urlsplit(base_url)
        scheme, host, port = _origin_of(base)
        if scheme not in ("http", "https") or not host or base.path != "/ic-web/":
            raise ValueError("invalid portal base url")
        self._portal_origin = (scheme, host, port)
        self._cas_origin = ("https", "pass.syau.edu.cn", 443)
        self._timeout = float(timeout)
        self._max_response_bytes = int(max_response_bytes)
        self._ssl_context = ssl_context or ssl.create_default_context()
        self.cookie_jar = http.cookiejar.CookieJar()

    def _validate_url(self, url: str) -> Any:
        parts = _validate_common_url(url)
        origin = _origin_of(parts)
        if origin == self._portal_origin:
            allowed_path = (
                parts.path.startswith("/ic-web/")
                or parts.path.startswith("/authcenter/")
                or parts.path == "/"
            )
        elif origin == self._cas_origin:
            allowed_path = parts.path.startswith("/tpass/")
        else:
            allowed_path = False
        if not allowed_path:
            raise UnifiedAuthError("bad_auth_url")
        return parts

    def request(
        self,
        method: str,
        url: str,
        headers: Mapping[str, str] | None = None,
        body: bytes | None = None,
    ) -> PortalResponse:
        if method not in ("GET", "POST"):
            raise UnifiedAuthError("bad_auth_request")
        parts = self._validate_url(url)
        target = parts.path + (("?" + parts.query) if parts.query else "")
        outgoing_headers = {"User-Agent": "enroute-seat-relay/1", "Accept-Encoding": "identity"}
        outgoing_headers.update(dict(headers or {}))
        req = urllib.request.Request(
            url,
            data=body if method == "POST" else None,
            headers=outgoing_headers,
            method=method,
        )
        self.cookie_jar.add_cookie_header(req)
        outgoing = {key: value for key, value in req.header_items() if key.lower() != "host"}
        scheme, host, port = _origin_of(parts)
        try:
            from .socks_tunnel import make_http_connection
        except ImportError:
            from socks_tunnel import make_http_connection
        conn: http.client.HTTPConnection | None = None
        try:
            conn = make_http_connection(host, port, scheme, self._timeout, self._ssl_context)
            conn.request(method, target, body=body if method == "POST" else None, headers=outgoing)
            response = conn.getresponse()
            status = int(response.status)
            response_headers = response.headers
            # Keep every Set-Cookie before consuming the body.
            self.cookie_jar.extract_cookies(_AuthCookieResponse(response_headers), req)
            chunks: list[bytes] = []
            total = 0
            while True:
                chunk = response.read(64 * 1024)
                if not chunk:
                    break
                total += len(chunk)
                if total > self._max_response_bytes:
                    raise UnifiedAuthError("auth_response_too_large")
                chunks.append(chunk)
            lower_headers = {key.lower(): value for key, value in response_headers.items()}
            return PortalResponse(status=status, headers=lower_headers, body=b"".join(chunks))
        except UnifiedAuthError:
            raise
        except (socket.timeout, TimeoutError, OSError, http.client.HTTPException, UnicodeError, ssl.SSLError):
            raise UnifiedAuthError("auth_network_error") from None
        finally:
            if conn is not None:
                try:
                    conn.close()
                except Exception:
                    pass


class _AuthCookieResponse:
    def __init__(self, headers: Any):
        self._headers = headers

    def info(self) -> Any:
        return self._headers


def _parse_cas_inputs(page: bytes) -> tuple[str, str]:
    if not isinstance(page, (bytes, bytearray)) or not page or len(page) > MAX_AUTH_RESPONSE_BYTES:
        raise UnifiedAuthError("bad_cas_page")
    text = bytes(page).decode("utf-8", "replace")
    values: dict[str, str] = {}
    for match in _INPUT_RE.finditer(text):
        attrs: dict[str, str] = {}
        for attr in _ATTR_RE.finditer(match.group(1)):
            value = next((part for part in attr.groups()[1:] if part is not None), "")
            attrs[attr.group(1).lower()] = html.unescape(value)
        name = attrs.get("name", "").lower()
        if name in ("lt", "execution"):
            values[name] = attrs.get("value", "")
    lt = values.get("lt", "")
    execution = values.get("execution", "")
    if not lt or len(lt) > 2048 or any(ord(ch) < 0x20 or ord(ch) == 0x7F for ch in lt):
        raise UnifiedAuthError("missing_cas_lt")
    if not execution or len(execution) > 512 or any(ord(ch) < 0x20 or ord(ch) == 0x7F for ch in execution):
        raise UnifiedAuthError("missing_cas_execution")
    return lt, execution


def _rsa_encrypt(cas_public_key: Any, plain: str) -> str:
    try:
        from cryptography.hazmat.primitives import serialization
        from cryptography.hazmat.primitives.asymmetric import padding, rsa
    except Exception:
        raise UnifiedAuthError("rsa_unavailable") from None
    if not isinstance(cas_public_key, str) or not 32 <= len(cas_public_key) <= 8192:
        raise UnifiedAuthError("bad_cas_key")
    try:
        der = base64.b64decode(cas_public_key, validate=True)
        key = serialization.load_der_public_key(der)
    except Exception:
        raise UnifiedAuthError("bad_cas_key") from None
    if not isinstance(key, rsa.RSAPublicKey):
        raise UnifiedAuthError("bad_cas_key")
    raw = plain.encode("utf-8")
    # RSA/PKCS#1-v1.5 adds at least 11 bytes of padding.
    if len(raw) > key.key_size // 8 - 11:
        raise UnifiedAuthError("credential_too_long_for_cas_key")
    try:
        ciphertext = key.encrypt(raw, padding.PKCS1v15())
    except Exception:
        raise UnifiedAuthError("cas_encrypt_failed") from None
    return base64.b64encode(ciphertext).decode("ascii")


class UnifiedAuthClient:
    """Ordinary CAS login against the fixed portal and CAS origins."""

    def __init__(
        self,
        transport: Any | None = None,
        *,
        base_url: str = PORTAL_BASE_URL,
        timeout: float = DEFAULT_AUTH_TIMEOUT_SECONDS,
        max_response_bytes: int = MAX_AUTH_RESPONSE_BYTES,
    ):
        parts = urlsplit(base_url)
        base_origin = _origin_of(parts)
        if base_origin[0] not in ("http", "https") or not base_origin[1] or parts.path != "/ic-web/":
            raise ValueError("invalid portal base url")
        self._base_url = base_url
        self._portal_origin = base_origin
        self._portal_origin_text = f"{base_origin[0]}://{parts.netloc}"
        self._transport = (
            transport
            if transport is not None
            else AuthHttpTransport(base_url=base_url, timeout=timeout, max_response_bytes=max_response_bytes)
        )
        self._address_url = urljoin(base_url, "auth/address")
        self._userinfo_url = urljoin(base_url, "auth/userInfo")

    def _validate_auth_url(self, url: str) -> Any:
        parts = _validate_common_url(url)
        origin = _origin_of(parts)
        cas_origin = ("https", "pass.syau.edu.cn", 443)
        if origin == self._portal_origin:
            allowed_path = (
                parts.path.startswith("/ic-web/")
                or parts.path.startswith("/authcenter/")
                or parts.path == "/"
            )
        elif origin == cas_origin:
            allowed_path = parts.path.startswith("/tpass/")
        else:
            allowed_path = False
        if not allowed_path:
            raise UnifiedAuthError("bad_auth_url")
        return parts

    def _validate_cas_login_url(self, url: str) -> str:
        parts = self._validate_auth_url(url)
        # urlsplit().port is None for the default HTTPS port, so compare the
        # normalized origin rather than requiring an explicit ``:443``.
        if _origin_of(parts) != ("https", "pass.syau.edu.cn", 443) or parts.path != UNIFIED_LOGIN_PATH:
            raise UnifiedAuthError("bad_cas_login_url")
        query = parse_qs(parts.query, keep_blank_values=True)
        services = query.get("service", [])
        if len(services) != 1:
            raise UnifiedAuthError("bad_cas_service")
        service = urlsplit(services[0])
        if _origin_of(service) != self._portal_origin:
            raise UnifiedAuthError("bad_cas_service")
        if service.username is not None or service.password is not None:
            raise UnifiedAuthError("bad_cas_service")
        prefix = "/authcenter/doAuth/"
        if not service.path.startswith(prefix) or len(service.path) <= len(prefix):
            raise UnifiedAuthError("bad_cas_service")
        return url

    def _request(
        self,
        method: str,
        url: str,
        headers: Mapping[str, str],
        body: bytes | None = None,
    ) -> PortalResponse:
        if method not in ("GET", "POST"):
            raise UnifiedAuthError("bad_auth_request")
        is_fixed_rsa = url == UNIFIED_CAS_ORIGIN + UNIFIED_RSA_PATH
        self._validate_auth_url(url)
        if method == "GET":
            if body is not None:
                raise UnifiedAuthError("bad_auth_request")
        elif is_fixed_rsa:
            # The RSA-key request is the one fixed, body-less POST.
            if body != b"":
                raise UnifiedAuthError("bad_auth_request")
        else:
            # The only other POST is the encrypted credential form, and it may
            # target only the already validated fixed CAS login endpoint.
            if not isinstance(body, bytes) or not body:
                raise UnifiedAuthError("bad_auth_request")
            try:
                self._validate_cas_login_url(url)
            except UnifiedAuthError:
                raise UnifiedAuthError("bad_auth_post_target") from None
        try:
            response = self._transport.request(method, url, dict(headers), body)
        except UnifiedAuthError:
            raise
        except (PortalNetworkError, PortalFormatError, PortalError):
            raise UnifiedAuthError("auth_transport_failed") from None
        except Exception:
            raise UnifiedAuthError("auth_transport_failed") from None
        if not isinstance(response, PortalResponse):
            try:
                response = PortalResponse(response.status, response.headers, response.body)
            except Exception:
                raise UnifiedAuthError("bad_auth_response") from None
        if not isinstance(response.status, int) or not isinstance(response.headers, Mapping) or not isinstance(response.body, (bytes, bytearray)):
            raise UnifiedAuthError("bad_auth_response")
        return response

    def _follow_get(self, url: str, headers: Mapping[str, str], hops: int = MAX_REDIRECTS) -> tuple[str, PortalResponse]:
        current = url
        for _ in range(hops + 1):
            self._validate_auth_url(current)
            response = self._request("GET", current, headers, None)
            if response.status in (301, 302, 303, 307, 308):
                location = _header(response.headers, "location").strip()
                if not location:
                    raise UnifiedAuthError("auth_redirect_missing")
                current = urljoin(current, location)
                self._validate_auth_url(current)
                continue
            return current, response
        raise UnifiedAuthError("too_many_auth_redirects")

    def _follow_login_post(self, url: str, headers: Mapping[str, str], body: bytes) -> tuple[str, PortalResponse]:
        current = url
        method = "POST"
        request_headers: Mapping[str, str] = headers
        request_body: bytes | None = body
        for _ in range(MAX_REDIRECTS + 1):
            self._validate_auth_url(current)
            response = self._request(method, current, request_headers, request_body)
            if response.status in (307, 308):
                # Never forward an encrypted credential form to a redirected
                # POST target; only a 301/302/303 becomes a body-less GET.
                raise UnifiedAuthError("auth_post_redirect_refused")
            if response.status in (301, 302, 303):
                location = _header(response.headers, "location").strip()
                if not location:
                    raise UnifiedAuthError("auth_redirect_missing")
                current = urljoin(current, location)
                self._validate_auth_url(current)
                method = "GET"
                request_headers = {"Accept": "text/html,application/xhtml+xml,*/*;q=0.8"}
                request_body = None
                continue
            return current, response
        raise UnifiedAuthError("too_many_auth_redirects")

    @staticmethod
    def _validate_credentials(username: Any, password: Any) -> None:
        if (
            not isinstance(username, str)
            or not (1 <= len(username) <= MAX_USERNAME_CHARS)
            or not all(0x21 <= ord(ch) <= 0x7E for ch in username)
        ):
            raise UnifiedAuthError("invalid_relogin_credentials")
        if not isinstance(password, str) or not password:
            raise UnifiedAuthError("invalid_relogin_credentials")
        try:
            raw = password.encode("utf-8")
        except UnicodeEncodeError:
            raise UnifiedAuthError("invalid_relogin_credentials") from None
        if len(raw) > MAX_PASSWORD_BYTES:
            raise UnifiedAuthError("invalid_relogin_credentials")

    def _fresh_jar(self) -> None:
        if hasattr(self._transport, "cookie_jar"):
            try:
                self._transport.cookie_jar = http.cookiejar.CookieJar()
            except Exception:
                pass

    def login(self, username: str, password: str) -> AuthSession:
        """Run one ordinary CAS login and return a fresh portal token.

        Raises ``UnifiedAuthError`` with a fixed reason code only.
        """
        self._validate_credentials(username, password)
        self._fresh_jar()

        # 1. Ask the portal for its current CAS login entry address.  This is
        # the same anonymous GET the web client uses before redirecting.
        address_query = urlencode(
            {
                "finalAddress": self._portal_origin_text + "/#/ic/home",
                "errPageUrl": self._portal_origin_text + "/#/error",
                "manager": "false",
                "consoleType": "16",
            }
        )
        address = self._request(
            "GET",
            self._address_url + "?" + address_query,
            {"Accept": "application/json, text/plain, */*"},
            None,
        )
        if address.status != 200:
            raise UnifiedAuthError("auth_address_http_error")
        address_obj = _json_object(address.body)
        if address_obj.get("code") != 0 or not isinstance(address_obj.get("data"), str) or not address_obj["data"]:
            raise UnifiedAuthError("auth_address_refused")
        entry = urljoin(self._portal_origin_text + "/", address_obj["data"])
        self._validate_auth_url(entry)

        # 2. Follow only allowed redirects to the fixed CAS login page.
        login_url, page = self._follow_get(
            entry,
            {"Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"},
        )
        if page.status != 200:
            raise UnifiedAuthError("cas_login_page_http_error")
        self._validate_cas_login_url(login_url)
        lt, execution = _parse_cas_inputs(page.body)

        # 3. Obtain the per-login CAS RSA key (empty-body POST as in the App).
        key_response = self._request(
            "POST",
            UNIFIED_CAS_ORIGIN + UNIFIED_RSA_PATH,
            {
                "Accept": "application/json, text/plain, */*",
                "Content-Type": "application/x-www-form-urlencoded",
                "Referer": login_url,
            },
            b"",
        )
        if key_response.status != 200:
            raise UnifiedAuthError("cas_rsa_http_error")
        key_obj = _json_object(key_response.body)
        cas_key = key_obj.get("publicKey")
        if not isinstance(cas_key, str):
            raise UnifiedAuthError("bad_cas_key")

        encrypted_username = _rsa_encrypt(cas_key, username)
        encrypted_password = _rsa_encrypt(cas_key, password)
        # The observed login form RSA-encrypts only ul/pl.  lt and execution
        # are hidden form values and must be submitted unchanged.
        form = urlencode(
            [
                ("ul", encrypted_username),
                ("pl", encrypted_password),
                ("lt", lt),
                ("execution", execution),
                ("_eventId", "submit"),
            ]
        ).encode("ascii")

        # 4. Submit only to the already validated fixed CAS login URL.  The
        # POST body is never replayed as a POST across redirects.
        final_url, final_response = self._follow_login_post(
            login_url,
            {
                "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                "Content-Type": "application/x-www-form-urlencoded",
                "Referer": login_url,
                "Origin": UNIFIED_CAS_ORIGIN,
            },
            form,
        )
        if not (200 <= final_response.status < 300):
            raise UnifiedAuthError("cas_login_http_error")

        # 5. The only success evidence is an actual portal token from the
        # authenticated portal endpoint.  A CAS HTML page or redirect is not
        # treated as success on its own.
        userinfo = self._request(
            "GET",
            self._userinfo_url,
            {"Accept": "application/json, text/plain, */*", "lan": "1"},
            None,
        )
        if userinfo.status != 200:
            raise UnifiedAuthError("userinfo_http_error")
        info_obj = _json_object(userinfo.body)
        if info_obj.get("code") != 0:
            raise UnifiedAuthError("userinfo_refused")
        data = info_obj.get("data")
        token = data.get("token") if isinstance(data, dict) else None
        if not _valid_session_token(token) and isinstance(data, dict):
            nested = data.get("userInfo")
            if isinstance(nested, dict):
                token = nested.get("token")
        if not _valid_session_token(token):
            raise UnifiedAuthError("userinfo_without_token")
        cookies = getattr(self._transport, "cookie_jar", None)
        return AuthSession(token=token, cookies=cookies)
