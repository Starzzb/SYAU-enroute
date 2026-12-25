"""Offline CAS protocol tests using an in-memory transport.

The test RSA key is generated locally.  No real CAS account or network call is
used; the transport only answers fixture requests.
"""

from __future__ import annotations

import base64
import json
import unittest
from urllib.parse import parse_qs, quote, urlsplit

from helpers import PKG_DIR  # ensures the package path is initialized
from portal import PortalResponse
from unified_auth import (
    UNIFIED_CAS_ORIGIN,
    AuthSession,
    UnifiedAuthClient,
    UnifiedAuthError,
)

try:
    from cryptography.hazmat.primitives import serialization
    from cryptography.hazmat.primitives.asymmetric import padding, rsa
    HAVE_CRYPTOGRAPHY = True
except Exception:  # pragma: no cover - deployment venv installs cryptography
    HAVE_CRYPTOGRAPHY = False


PORTAL = "https://wb.dkarbon.cn"
CAS_LOGIN = (
    UNIFIED_CAS_ORIGIN
    + "/tpass/login?service="
    + quote(PORTAL + "/authcenter/doAuth/cas", safe="")
)


def json_response(payload, status=200):
    return PortalResponse(status, {"content-type": "application/json"}, json.dumps(payload).encode("utf-8"))


class FakeCasTransport:
    def __init__(self, *, userinfo=None, login_response=None):
        self.public_key_der = None
        self.requests = []
        self.userinfo = userinfo if userinfo is not None else {"code": 0, "data": {"token": "fresh-portal-token"}}
        self.login_response = login_response
        self.cookie_jar = object()

    def request(self, method, url, headers, body):
        self.requests.append({"method": method, "url": url, "headers": dict(headers), "body": body})
        parts = urlsplit(url)
        if method == "GET" and url.startswith(PORTAL + "/ic-web/auth/address?"):
            query = parse_qs(parts.query)
            self.assert_anonymous_address_query(query)
            return json_response({"code": 0, "data": CAS_LOGIN})
        if method == "POST" and url == UNIFIED_CAS_ORIGIN + "/tpass/rsa":
            self.assert_rsa_request(headers, body)
            return json_response({"publicKey": base64.b64encode(self.public_key_der).decode("ascii")})
        if method == "GET" and url == CAS_LOGIN:
            html = (
                b'<html><body><form>'
                b'<input type="hidden" name="lt" value="lt-fixture-1">'
                b'<input type="hidden" name="execution" value="execution-fixture-1">'
                b'</form></body></html>'
            )
            return PortalResponse(200, {"content-type": "text/html"}, html)
        if method == "POST" and url == CAS_LOGIN:
            self.assert_login_post(headers, body)
            if self.login_response is not None:
                return self.login_response
            return PortalResponse(302, {"location": PORTAL + "/authcenter/doAuth/cas?ticket=ST-fixture"}, b"")
        if method == "GET" and url.startswith(PORTAL + "/authcenter/doAuth/cas?"):
            self.assert_ticket_query(parts.query)
            return PortalResponse(200, {"content-type": "text/html"}, b"<html>fixture portal redirect landing</html>")
        if method == "GET" and url == PORTAL + "/ic-web/auth/userInfo":
            self.assert_userinfo_request(headers)
            return json_response(self.userinfo)
        raise AssertionError("unexpected fixture request: " + method + " " + url)

    def assert_anonymous_address_query(self, query):
        assert set(query) == {"finalAddress", "errPageUrl", "manager", "consoleType"}, query
        assert query["finalAddress"] == [PORTAL + "/#/ic/home"]
        assert query["errPageUrl"] == [PORTAL + "/#/error"]
        assert query["manager"] == ["false"]
        assert query["consoleType"] == ["16"]

    def assert_rsa_request(self, headers, body):
        assert headers.get("Referer") == CAS_LOGIN, headers
        assert headers.get("Content-Type") == "application/x-www-form-urlencoded", headers
        assert body == b"", body

    def assert_login_post(self, headers, body):
        assert headers.get("Referer") == CAS_LOGIN, headers
        assert headers.get("Origin") == UNIFIED_CAS_ORIGIN, headers
        assert headers.get("Content-Type") == "application/x-www-form-urlencoded", headers
        assert isinstance(body, bytes) and body, type(body)

    def assert_ticket_query(self, query):
        assert parse_qs(query) == {"ticket": ["ST-fixture"]}, query

    def assert_userinfo_request(self, headers):
        assert headers.get("lan") == "1", headers


@unittest.skipUnless(HAVE_CRYPTOGRAPHY, "cryptography is not installed in this interpreter")
class UnifiedAuthProtocolTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.private_key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        cls.public_key_der = cls.private_key.public_key().public_bytes(
            encoding=serialization.Encoding.DER,
            format=serialization.PublicFormat.SubjectPublicKeyInfo,
        )

    def client(self, transport):
        transport.public_key_der = self.public_key_der
        return UnifiedAuthClient(transport=transport, base_url=PORTAL + "/ic-web/")

    def decrypt_form(self, transport):
        login_posts = [r for r in transport.requests if r["method"] == "POST" and r["url"] == CAS_LOGIN]
        self.assertEqual(len(login_posts), 1)
        body = login_posts[0]["body"]
        self.assertIsInstance(body, bytes)
        # Only the account and password fields are RSA-encrypted by the
        # observed CAS form.  lt/execution are ordinary hidden inputs.
        self.assertNotIn(b"fixture-user", body)
        self.assertNotIn(b"fixture-pass-not-real", body)
        form = parse_qs(body.decode("ascii"), strict_parsing=True)
        self.assertEqual(set(form), {"ul", "pl", "lt", "execution", "_eventId"})
        self.assertEqual(form["_eventId"], ["submit"])
        self.assertEqual(form["lt"], ["lt-fixture-1"])
        self.assertEqual(form["execution"], ["execution-fixture-1"])
        plain = {}
        for field in ("ul", "pl"):
            self.assertEqual(len(form[field]), 1)
            ciphertext = base64.b64decode(form[field][0], validate=True)
            plain[field] = self.private_key.decrypt(ciphertext, padding.PKCS1v15()).decode("utf-8")
        return plain

    def test_ordinary_login_flow_encrypts_only_credentials_and_returns_only_evidenced_token(self):
        transport = FakeCasTransport()
        session = self.client(transport).login("fixture-user", "fixture-pass-not-real")
        self.assertIsInstance(session, AuthSession)
        self.assertEqual(session.token, "fresh-portal-token")
        self.assertEqual(self.decrypt_form(transport), {
            "ul": "fixture-user",
            "pl": "fixture-pass-not-real",
        })
        self.assertEqual(
            [(r["method"], r["url"]) for r in transport.requests],
            [
                ("GET", PORTAL + "/ic-web/auth/address?finalAddress=https%3A%2F%2Fwb.dkarbon.cn%2F%23%2Fic%2Fhome&errPageUrl=https%3A%2F%2Fwb.dkarbon.cn%2F%23%2Ferror&manager=false&consoleType=16"),
                ("GET", CAS_LOGIN),
                ("POST", UNIFIED_CAS_ORIGIN + "/tpass/rsa"),
                ("POST", CAS_LOGIN),
                ("GET", PORTAL + "/authcenter/doAuth/cas?ticket=ST-fixture"),
                ("GET", PORTAL + "/ic-web/auth/userInfo"),
            ],
        )

    def test_userinfo_nonzero_or_missing_token_cannot_be_success(self):
        cases = [
            ({"code": 403, "data": {"token": "must-not-be-used"}}, "userinfo_refused"),
            ({"code": 0, "data": {}}, "userinfo_without_token"),
            ({"code": 0, "data": {"token": "bad token with space"}}, "userinfo_without_token"),
        ]
        for userinfo, reason in cases:
            with self.subTest(reason=reason):
                transport = FakeCasTransport(userinfo=userinfo)
                with self.assertRaises(UnifiedAuthError) as raised:
                    self.client(transport).login("fixture-user", "fixture-pass-not-real")
                self.assertEqual(str(raised.exception), reason)
                # A completed CAS redirect/page alone is never enough.
                self.assertEqual(sum(1 for r in transport.requests if "userInfo" in r["url"]), 1)

    def test_cross_origin_redirect_is_refused_before_dispatch(self):
        transport = FakeCasTransport(login_response=PortalResponse(
            302, {"location": "https://evil.invalid/collect"}, b""
        ))
        with self.assertRaises(UnifiedAuthError) as raised:
            self.client(transport).login("fixture-user", "fixture-pass-not-real")
        self.assertEqual(str(raised.exception), "bad_auth_url")
        self.assertFalse(any("evil.invalid" in r["url"] for r in transport.requests))
        self.assertEqual(sum(1 for r in transport.requests if r["url"] == CAS_LOGIN and r["method"] == "POST"), 1)

    def test_post_redirect_307_refuses_to_forward_encrypted_form(self):
        transport = FakeCasTransport(login_response=PortalResponse(
            307, {"location": PORTAL + "/ic-web/auth/address"}, b""
        ))
        with self.assertRaises(UnifiedAuthError) as raised:
            self.client(transport).login("fixture-user", "fixture-pass-not-real")
        self.assertEqual(str(raised.exception), "auth_post_redirect_refused")
        self.assertEqual(sum(1 for r in transport.requests if r["method"] == "POST" and r["url"] == CAS_LOGIN), 1)

    def test_invalid_credentials_are_rejected_before_any_request(self):
        for username, password in [("", "pw"), ("has space", "pw"), ("u" * 65, "pw"), ("fixture-user", ""), ("fixture-user", "p" * 257)]:
            with self.subTest(username=username[:12], password_len=len(password)):
                transport = FakeCasTransport()
                with self.assertRaises(UnifiedAuthError) as raised:
                    self.client(transport).login(username, password)
                self.assertEqual(str(raised.exception), "invalid_relogin_credentials")
                self.assertEqual(transport.requests, [])

    def test_error_strings_and_repr_do_not_leak_credentials_or_token(self):
        transport = FakeCasTransport()
        session = self.client(transport).login("fixture-user", "fixture-pass-not-real")
        self.assertNotIn("fresh-portal-token", repr(session))
        transport2 = FakeCasTransport(userinfo={"code": 1, "data": {"token": "should-not-leak"}})
        with self.assertRaises(UnifiedAuthError) as raised:
            self.client(transport2).login("fixture-user", "fixture-pass-not-real")
        self.assertNotIn("fixture-pass-not-real", str(raised.exception))
        self.assertNotIn("should-not-leak", str(raised.exception))

    def test_request_layer_refuses_unexpected_methods_and_post_targets(self):
        transport = FakeCasTransport()
        client = self.client(transport)
        cases = [
            ("GET", PORTAL + "/ic-web/auth/userInfo", b"unexpected"),
            ("POST", PORTAL + "/ic-web/auth/userInfo", b"unexpected"),
            ("POST", UNIFIED_CAS_ORIGIN + "/tpass/rsa", b"not-empty"),
            ("POST", UNIFIED_CAS_ORIGIN + "/tpass/rsa", None),
            ("POST", UNIFIED_CAS_ORIGIN + "/tpass/login?service=" + quote("https://evil.invalid/", safe=""), b"x"),
            ("PUT", PORTAL + "/ic-web/auth/address", None),
        ]
        for method, url, body in cases:
            with self.subTest(method=method, url=url):
                with self.assertRaises(UnifiedAuthError):
                    client._request(method, url, {}, body)
        self.assertEqual(transport.requests, [])


if __name__ == "__main__":
    unittest.main()
