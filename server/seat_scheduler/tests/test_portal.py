"""Portal wire shapes, cookie/header handling and defensive parsers (no network)."""

from __future__ import annotations

import json
import unittest
from urllib.parse import parse_qs, urlsplit

from helpers import NOW_MS
from portal import (
    DEFAULT_BOOKING_TITLE,
    HttpTransport,
    PortalApiError,
    PortalClient,
    PortalEnvelope,
    PortalFormatError,
    PortalHttpError,
    PortalResponse,
    is_captcha_rejection,
    parse_seat_list,
)


def json_response(obj, status=200, headers=None):
    return PortalResponse(status, headers or {"content-type": "application/json; charset=UTF-8"}, json.dumps(obj, ensure_ascii=False).encode("utf-8"))


class FakeTransport:
    def __init__(self):
        self.calls = []
        self.script = []

    def request(self, method, url, headers, body):
        self.calls.append({"method": method, "url": url, "headers": dict(headers), "body": body})
        value = self.script.pop(0)
        if isinstance(value, Exception):
            raise value
        return value


class PortalClientTests(unittest.TestCase):
    def setUp(self):
        self.transport = FakeTransport()
        self.sleeps = []
        self.clock = [100.0]
        self.ocr_values = []
        self.client = PortalClient(
            self.transport,
            ocr=lambda image: self.ocr_values.pop(0),
            now_ms=lambda: NOW_MS,
            mono=lambda: self.clock[0],
            sleep=self.sleeps.append,
            min_request_interval=0.8,
        )

    def test_list_seats_request(self):
        self.transport.script.append(json_response({"code": 0, "message": "ok", "data": [{"devId": 101, "resvRule": {"ruleId": 7001}}]}))
        env = self.client.list_seats("fixture-token", 1001, "20261222")
        self.assertEqual(env.code, 0)
        call = self.transport.calls[0]
        self.assertEqual(call["method"], "GET")
        self.assertIsNone(call["body"])
        parts = urlsplit(call["url"])
        self.assertEqual(parts.path, "/ic-web/reserve")
        self.assertEqual(parse_qs(parts.query), {"roomIds": ["1001"], "resvDates": ["20261222"], "sysKind": ["8"]})
        self.assertEqual(call["headers"]["lan"], "1")
        self.assertEqual(call["headers"]["token"], "fixture-token")
        self.assertNotIn("Content-Type", call["headers"])

    def test_tips_request(self):
        self.transport.script.append(json_response({"code": 0, "message": "ok", "data": {}}))
        self.client.get_tips("fixture-token", 101, 7001, "2026-12-22 08:00:00")
        call = self.transport.calls[0]
        self.assertEqual(call["method"], "GET")
        parts = urlsplit(call["url"])
        self.assertEqual(parts.path, "/ic-web/device/tips")
        self.assertEqual(
            parse_qs(parts.query),
            {"devId": ["101"], "classKind": ["8"], "resvRuleId": ["7001"], "chooseBeginTime": ["2026-12-22 08:00:00"], "isConsole": ["false"]},
        )

    def test_captcha_jpeg_and_increasing_id(self):
        image = b"\xff\xd8\xff\xe0fake-jpeg-bytes"
        self.transport.script.extend([
            PortalResponse(200, {"content-type": "image/jpeg"}, image),
            PortalResponse(200, {"content-type": "image/jpeg; charset=binary"}, image),
        ])
        self.assertEqual(self.client.fetch_captcha("fixture-token"), image)
        self.assertEqual(self.client.fetch_captcha("fixture-token"), image)
        ids = [parse_qs(urlsplit(c["url"]).query)["id"][0] for c in self.transport.calls]
        self.assertEqual(ids, [str(NOW_MS), str(NOW_MS + 1)])
        self.assertTrue(all(urlsplit(c["url"]).path == "/ic-web/captcha" for c in self.transport.calls))
        self.assertTrue(all(c["headers"]["lan"] == "1" for c in self.transport.calls))

    def test_captcha_json_errors(self):
        self.transport.script.append(json_response({"code": 300, "message": "session"}))
        with self.assertRaises(PortalApiError) as ctx:
            self.client.fetch_captcha("fixture-token")
        self.assertEqual(ctx.exception.code, 300)
        self.transport.script.append(json_response({"code": 1, "message": "busy"}))
        with self.assertRaises(PortalApiError) as ctx:
            self.client.fetch_captcha("fixture-token")
        self.assertEqual(ctx.exception.code, 1)
        self.transport.script.append(json_response({"code": 0, "message": "ok"}))
        with self.assertRaises(PortalFormatError):
            self.client.fetch_captcha("fixture-token")
        self.transport.script.append(PortalResponse(200, {"content-type": "image/jpeg"}, b"not-jpeg"))
        with self.assertRaises(PortalFormatError):
            self.client.fetch_captcha("fixture-token")

    def test_submit_exact_payload(self):
        self.transport.script.append(json_response({"code": 0, "message": "ok", "data": None}))
        env = self.client.submit(
            "fixture-token", 2024000000, "2026-12-22 08:00:00", "2026-12-22 09:00:00", "", "AB3D", 101, "备注"
        )
        self.assertEqual(env.code, 0)
        call = self.transport.calls[0]
        self.assertEqual(call["method"], "POST")
        self.assertEqual(urlsplit(call["url"]).path, "/ic-web/reserve")
        self.assertEqual(call["headers"]["lan"], "1")
        self.assertEqual(call["headers"]["token"], "fixture-token")
        self.assertTrue(call["headers"]["Content-Type"].startswith("application/json"))
        payload = json.loads(call["body"].decode("utf-8"))
        self.assertEqual(
            payload,
            {
                "sysKind": 8,
                "appAccNo": 2024000000,
                "memberKind": 1,
                "resvMember": [2024000000],
                "resvBeginTime": "2026-12-22 08:00:00",
                "resvEndTime": "2026-12-22 09:00:00",
                "testName": DEFAULT_BOOKING_TITLE,
                "captcha": "AB3D",
                "resvProperty": 0,
                "resvDev": [101],
                "memo": "备注",
            },
        )
        self.assertEqual(len(payload), 11)
        self.transport.script.append(json_response({"code": 1, "message": "该座位不可预约"}))
        env = self.client.submit(
            "fixture-token", 2024000000, "2026-12-22 08:00:00", "2026-12-22 09:00:00", "自定义", "AB3D", 101, ""
        )
        self.assertEqual(env.code, 1)
        self.assertEqual(json.loads(self.transport.calls[1]["body"].decode("utf-8"))["testName"], "自定义")

    def test_defensive_json_parsing(self):
        for response in [
            PortalResponse(500, {}, b"{}"),
            json_response(["not-object"]),
            json_response({"message": "missing code"}),
            json_response({"code": "0"}),
            json_response({"code": True}),
            PortalResponse(200, {}, b"{bad"),
            PortalResponse(200, {}, b""),
        ]:
            with self.subTest(response=response):
                self.client2 = PortalClient(FakeTransport(), min_request_interval=0)
                self.client2.transport.script.append(response)
                expected = PortalHttpError if response.status == 500 else PortalFormatError
                with self.assertRaises(expected):
                    self.client2.list_seats("fixture-token", 1001, "20261222")

    def test_low_rate_pacing_and_serialization(self):
        self.transport.script.extend([json_response({"code": 0}), json_response({"code": 0})])
        self.client.list_seats("fixture-token", 1001, "20261222")
        self.assertEqual(self.sleeps, [])
        self.clock[0] = 100.3
        self.client.get_tips("fixture-token", 101, 7001, "2026-12-22 08:00:00")
        self.assertEqual(len(self.sleeps), 1)
        self.assertAlmostEqual(self.sleeps[0], 0.5, places=6)

    def test_invalid_token_is_rejected_locally(self):
        for token in ["", "has space", "has\nnewline", 123]:
            with self.subTest(token=token):
                with self.assertRaises(PortalFormatError):
                    self.client.list_seats(token, 1001, "20261222")
        self.assertEqual(self.transport.calls, [])


class ParserTests(unittest.TestCase):
    def test_captcha_message_keywords(self):
        for message in ["验证码错误", "验证碼不正确", "Invalid Captcha", "CAPTCHA mismatch"]:
            self.assertTrue(is_captcha_rejection(message), message)
        for message in ["", "该座位不可预约", "登录已过期", "预约时间冲突", None]:
            self.assertFalse(is_captcha_rejection(message), message)

    def test_parse_seat_variants(self):
        raw = [
            {"devId": "101", "resvRule": {"ruleId": "7001"}, "status": "unknown", "onlyView": 0},
            {"id": 102, "resvRuleId": 7002, "openState": 1},
            {"devId": 103, "onlyView": True, "status": "disabled"},
            {"devId": 104, "status": "available", "openState": 0, "resvRule": {"ruleId": 7004}},
            {"devId": 101, "resvRule": {"ruleId": 9999}},
            {"devId": True, "resvRule": {"ruleId": 1}},
            "garbage",
        ]
        parsed = parse_seat_list({"seatList": raw})
        self.assertEqual(set(parsed), {101, 102, 103, 104})
        self.assertEqual(parsed[101].rule_id, 7001)
        self.assertTrue(parsed[101].available_for_attempt)
        self.assertEqual(parsed[102].rule_id, 7002)
        self.assertTrue(parsed[102].available_for_attempt)
        self.assertFalse(parsed[103].available_for_attempt)
        self.assertFalse(parsed[104].available_for_attempt)

    def test_parse_wrappers_and_errors(self):
        self.assertEqual(parse_seat_list([]), {})
        for wrapper in ["data", "list", "records", "rows"]:
            self.assertIn(101, parse_seat_list({wrapper: [{"devId": 101}]}))
        for bad in [{}, {"data": "no"}, None, 3]:
            with self.assertRaises(PortalFormatError):
                parse_seat_list(bad)


class HttpTransportValidationTests(unittest.TestCase):
    def test_url_lock(self):
        transport = HttpTransport("https://portal.example/ic-web/")
        for url in [
            "https://portal.example/ic-web/reserve?x=1",
            "https://portal.example:443/ic-web/captcha?id=1",
        ]:
            self.assertEqual(transport._validate_url(url).hostname, "portal.example")
        for url in [
            "http://portal.example/ic-web/reserve",
            "https://other.example/ic-web/reserve",
            "https://user@portal.example/ic-web/reserve",
            "https://portal.example/other",
            "https://portal.example/ic-web/../secret",
            "https://portal.example/ic-web/%0d%0aX: y",
            "https://portal.example/ic-web/bad path",
            "https://portal.example/ic-web/bad\\path",
            "",
        ]:
            with self.subTest(url=url):
                with self.assertRaises(PortalFormatError):
                    transport._validate_url(url)
        for bad in ["http://example.com/", "ftp://example.com/ic-web/", "http://example.com/ic-web/?q=1", "http://u:p@example.com/ic-web/"]:
            with self.assertRaises(ValueError):
                HttpTransport(bad)


if __name__ == "__main__":
    unittest.main()
