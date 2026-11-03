#!/usr/bin/env python3
"""Local-only Android performance fixtures and controlled 503 proxy. No cloud traffic.

Serve a directory containing synthetic config.json/manifest.json on 8085 and proxy
the disposable API at 127.0.0.1:8080 on 8086. Use adb reverse for the three ports.
The control endpoint simulates unavailable HTTP; it does not suspend Render or disable the phone's network.
"""
import argparse
from functools import partial
from http.server import BaseHTTPRequestHandler, SimpleHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import re

LOCK = threading.Lock()
STATE = {"mode": "awake", "until": 0.0}
REQUESTS = []


class Fixtures(SimpleHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def do_GET(self):
        parsed = urllib.parse.urlsplit(self.path)
        if parsed.path == "/control":
            params = urllib.parse.parse_qs(parsed.query)
            mode = params.get("state", ["awake"])[0]
            seconds = min(150, max(0, float(params.get("seconds", ["0"])[0])))
            if mode not in ("awake", "sleep"):
                self.send_error(400)
                return
            with LOCK:
                STATE.update(mode=mode, until=time.monotonic() + seconds if seconds else 0)
            self.reply({"mode": mode, "auto_awake_after_s": seconds})
        elif parsed.path == "/metrics":
            with LOCK:
                values = list(REQUESTS)
            self.reply({"simulated_http_only": True, "requests": values})
        else:
            super().do_GET()

    def reply(self, value):
        body = json.dumps(value).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


class Proxy(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *_):
        pass

    def forward(self):
        started = time.monotonic()
        length = int(self.headers.get("Content-Length", "0"))
        if length > 11 * 1024 * 1024:
            self.send_error(413)
            return
        body = self.rfile.read(length) if length else None
        with LOCK:
            if STATE["until"] and time.monotonic() >= STATE["until"]:
                STATE.update(mode="awake", until=0)
            sleeping = STATE["mode"] == "sleep"
        if sleeping:
            status, data, headers = 503, b'{"message":"Synthetic sleeping server","code":"lab.sleep"}', {
                "Content-Type": "application/json", "Retry-After": "1"}
        else:
            headers = {k: v for k, v in self.headers.items() if k.lower() not in ("host", "connection", "content-length")}
            request = urllib.request.Request("http://127.0.0.1:8080" + self.path, data=body, headers=headers, method=self.command)
            try:
                response = urllib.request.urlopen(request, timeout=160)
            except urllib.error.HTTPError as error:
                response = error
            except OSError:
                response = None
            if response is None:
                status, data, headers = 503, b'{"code":"lab.unreachable"}', {"Content-Type": "application/json"}
            else:
                with response:
                    status, data, headers = response.status, response.read(), dict(response.headers)
        self.send_response(status)
        for key, value in headers.items():
            if key.lower() not in ("content-length", "transfer-encoding", "connection", "server", "date"):
                self.send_header(key, value)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(data)
        route = re.sub(r"[a-f0-9]{8}-[a-f0-9-]{27,}", "UUID", urllib.parse.urlsplit(self.path).path)
        with LOCK:
            REQUESTS.append({"method": self.command, "route": route, "status": status,
                             "elapsed_ms": round((time.monotonic() - started) * 1000, 2),
                             "response_bytes": len(data), "request_bytes": length, "simulated_sleep": sleeping})
            del REQUESTS[:-2000]

    do_GET = do_POST = do_PUT = do_DELETE = do_HEAD = forward


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--directory", type=Path, required=True)
    args = parser.parse_args()
    fixture = ThreadingHTTPServer(("127.0.0.1", 8085), partial(Fixtures, directory=str(args.directory.resolve())))
    proxy = ThreadingHTTPServer(("127.0.0.1", 8086), Proxy)
    threading.Thread(target=fixture.serve_forever, daemon=True).start()
    print("Local device lab ready: fixtures=8085 proxy=8086; synthetic data only", flush=True)
    try:
        proxy.serve_forever()
    finally:
        fixture.shutdown()
        proxy.server_close()


if __name__ == "__main__":
    main()
