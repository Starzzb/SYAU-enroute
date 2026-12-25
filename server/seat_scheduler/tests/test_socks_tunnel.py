"""Unit tests for the optional SOCKS5 campus tunnel (local loopback stub only)."""
from __future__ import annotations

import socket
import threading
import unittest

from socks_tunnel import SocksConfigError, parse_socks5_from_env, socks5_connect, make_http_connection


class SocksConfigTests(unittest.TestCase):
    def test_empty_env_means_disabled(self):
        self.assertIsNone(parse_socks5_from_env({}))
        self.assertIsNone(parse_socks5_from_env({"ENROUTE_SEAT_SOCKS5": "  "}))

    def test_loopback_only_accepted(self):
        self.assertEqual(("127.0.0.1", 11080), parse_socks5_from_env({"ENROUTE_SEAT_SOCKS5": "127.0.0.1:11080"}))
        self.assertEqual(("127.0.0.1", 11080), parse_socks5_from_env({"ENROUTE_SEAT_SOCKS5": "socks5://localhost:11080"}))
        for bad in ("8.8.8.8:1080", "u:p@127.0.0.1:1080", "127.0.0.1:0", "127.0.0.1"):
            with self.assertRaises(SocksConfigError):
                parse_socks5_from_env({"ENROUTE_SEAT_SOCKS5": bad})

    def test_socks5_connect_uses_domain_atyp(self):
        seen = []
        listener = socket.socket()
        listener.bind(("127.0.0.1", 0))
        listener.listen(1)
        port = listener.getsockname()[1]
        echo = socket.socket()
        echo.bind(("127.0.0.1", 0))
        echo.listen(1)
        echo_port = echo.getsockname()[1]

        def proxy():
            conn, _ = listener.accept()
            with conn:
                g = conn.recv(3)
                conn.sendall(b"\x05\x00")
                head = conn.recv(5)
                ln = head[4]
                rest = b""
                while len(rest) < ln + 2:
                    rest += conn.recv(ln + 2 - len(rest))
                domain = rest[:ln].decode()
                dport = int.from_bytes(rest[ln:], "big")
                seen.append((g, domain, dport))
                upstream = socket.create_connection(("127.0.0.1", dport))
                conn.sendall(b"\x05\x00\x00\x01\x7f\x00\x00\x01\x00\x01")
                upstream.sendall(b"OK")
                conn.sendall(b"")
                upstream.close()

        t = threading.Thread(target=proxy, daemon=True)
        t.start()
        s = socks5_connect("127.0.0.1", port, "127.0.0.1", echo_port, 3.0)
        # Echo server accepts next to make close deterministic
        econn, _ = echo.accept()
        econn.close()
        s.close()
        t.join(timeout=2)
        listener.close()
        echo.close()
        self.assertEqual(1, len(seen))
        self.assertEqual(b"\x05\x01\x00", seen[0][0])
        self.assertEqual(echo_port, seen[0][2])

    def test_make_http_connection_default_ignores_proxy_when_disabled(self):
        conn = make_http_connection("58.154.100.28", 80, "http", 5.0)
        self.assertIsInstance(conn, __import__("http.client").client.HTTPConnection)
        conn.close()


if __name__ == "__main__":
    unittest.main()
