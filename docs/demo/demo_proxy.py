"""
AegisOps live demo dashboard: serves dashboard.html and forwards its API calls (same origin, so no CORS needed).

    /telemetry/api/v1/...  ->  telemetry-app  (default http://localhost:8081), adds X-API-Key
    /commander/api/v1/...  ->  commander-app  (default http://localhost:8084), with the same shield JWT (commander checks it)
    /shield/api/v1/...     ->  shield-app     (default http://localhost:8082), logs in and adds the JWT;
                               only the reads the page needs + unblocking an IP (the demo's reset)

Demo tool only, not part of the pyramid. Python 3 standard library, nothing to install:

    python docs/demo/demo_proxy.py          then open http://localhost:8090

Environment (all optional): TELEMETRY_URL, COMMANDER_URL, SHIELD_URL, DASHBOARD_API_KEY (default local-demo-key),
AEGIS_ADMIN_USERNAME (admin) + AEGIS_ADMIN_PASSWORD (the same as shield-app's; without it the shield panels stay empty),
DEMO_PORT (8090).
Listens on 127.0.0.1 only: the API key and the shield token it adds must never be reachable from another machine.
"""
import json
import os
import re
import threading
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

HERE = Path(__file__).resolve().parent
PAGE = HERE / "dashboard.html"
UPSTREAMS = {
    "/telemetry": os.environ.get("TELEMETRY_URL", "http://localhost:8081"),
    "/commander": os.environ.get("COMMANDER_URL", "http://localhost:8084"),
    "/shield": os.environ.get("SHIELD_URL", "http://localhost:8082"),
}
# What the page may do on shield with the admin token: read, and unblock one IP. Nothing else.
SHIELD_ALLOWED = [
    ("GET", re.compile(r"^/api/v1/(blocklist|anomalies|rules|engine/stats)(\?[\w=&%.-]*)?$")),
    ("DELETE", re.compile(r"^/api/v1/blocklist/[0-9a-fA-F.:]+$")),
]
SHIELD_USER = os.environ.get("AEGIS_ADMIN_USERNAME", "admin")
SHIELD_PASSWORD = os.environ.get("AEGIS_ADMIN_PASSWORD", "")
_token = {"value": None}
_token_lock = threading.Lock()


def shield_token(refresh=False):
    """Logs in to shield-app once and keeps the JWT; logs in again when shield answers 401 (expired token)."""
    with _token_lock:
        if refresh or not _token["value"]:
            if not SHIELD_PASSWORD:
                raise PermissionError("AEGIS_ADMIN_PASSWORD not set")
            body = json.dumps({"username": SHIELD_USER, "password": SHIELD_PASSWORD}).encode()
            req = urllib.request.Request(UPSTREAMS["/shield"] + "/api/v1/auth/login", data=body, method="POST",
                                         headers={"Content-Type": "application/json"})
            with urllib.request.urlopen(req, timeout=5) as resp:
                _token["value"] = json.load(resp)["token"]
        return _token["value"]


API_KEY = os.environ.get("DASHBOARD_API_KEY", "local-demo-key")
PORT = int(os.environ.get("DEMO_PORT", "8090"))


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path in ("/", "/index.html"):
            body = PAGE.read_bytes()
            self._send(200, "text/html; charset=utf-8", body)
        else:
            self._forward()

    def do_POST(self):
        self._forward()

    def do_DELETE(self):
        self._forward()

    def _forward(self):
        for prefix, base in UPSTREAMS.items():
            rest = self.path[len(prefix):]
            if self.path.startswith(prefix + "/") and rest.startswith("/api/v1/"):
                break
        else:
            self._send(404, "text/plain", b"unknown path")
            return
        if prefix == "/shield" and not any(m == self.command and r.match(rest) for m, r in SHIELD_ALLOWED):
            self._send(403, "application/json", b'{"title":"not allowed through the demo proxy"}')
            return
        length = int(self.headers.get("Content-Length") or 0)
        data = self.rfile.read(length) if length else (b"" if self.command == "POST" else None)
        req = urllib.request.Request(base + rest, data=data, method=self.command)
        req.add_header("Accept", "application/json")
        if data:
            req.add_header("Content-Type", self.headers.get("Content-Type", "application/json"))
        for h in ("Idempotency-Key", "X-Actor"):
            if self.headers.get(h):
                req.add_header(h, self.headers[h])
        if prefix == "/telemetry":
            req.add_header("X-API-Key", API_KEY)
        try:
            # shield signs the token; commander checks the same token (core-ws), so one login serves both
            if prefix in ("/shield", "/commander"):
                req.add_header("Authorization", "Bearer " + shield_token())
            try:
                resp = urllib.request.urlopen(req, timeout=5)
            except urllib.error.HTTPError as e:
                if prefix not in ("/shield", "/commander") or e.code != 401:
                    raise
                req.add_header("Authorization", "Bearer " + shield_token(refresh=True))
                resp = urllib.request.urlopen(req, timeout=5)
            with resp:
                self._send(resp.status, resp.headers.get("Content-Type", "application/json"), resp.read())
        except urllib.error.HTTPError as e:
            self._send(e.code, e.headers.get("Content-Type", "application/json"), e.read())
        except PermissionError as e:
            self._send(503, "application/json", json.dumps({"title": "shield not connected", "detail": str(e)}).encode())
        except OSError as e:
            msg = f'{{"title":"{prefix[1:]} unreachable","detail":"{type(e).__name__}"}}'.encode()
            self._send(502, "application/json", msg)

    def _send(self, status, content_type, body):
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, fmt, *args):  # quiet: the page polls every second
        if not str(args[1] if len(args) > 1 else "").startswith("2"):
            super().log_message(fmt, *args)


if __name__ == "__main__":
    print(f"AegisOps demo dashboard on http://localhost:{PORT}  "
          f"(telemetry {UPSTREAMS['/telemetry']}, shield {UPSTREAMS['/shield']}, commander {UPSTREAMS['/commander']})"
          + ("" if SHIELD_PASSWORD else "  [AEGIS_ADMIN_PASSWORD not set: shield panels disabled]"))
    ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
