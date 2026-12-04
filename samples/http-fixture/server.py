import argparse
import json
import select
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse


lock = threading.Lock()
stats = {"connections": 0, "active": 0, "completed": 0, "cancelled": 0}
outcomes = {}


class FixtureHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def setup(self):
        super().setup()
        with lock:
            stats["connections"] += 1

    def finish(self):
        try:
            super().finish()
        finally:
            with lock:
                stats["connections"] -= 1

    def log_message(self, *_):
        pass

    def send_body(self, status, body, cors=True):
        data = body.encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        if cors and self.headers.get("Origin"):
            self.send_header("Access-Control-Allow-Origin", self.headers["Origin"])
            self.send_header("Vary", "Origin")
            self.send_header("Access-Control-Allow-Methods", "GET, OPTIONS")
            self.send_header("Access-Control-Allow-Headers", "X-Request-ID, X-Fixture-Preflight")
        self.end_headers()
        self.wfile.write(data)
        self.wfile.flush()

    def do_OPTIONS(self):
        denied = parse_qs(urlparse(self.path).query).get("cors") == ["deny"]
        self.send_body(403 if denied else 204, "", cors=not denied)
        print(json.dumps({"method": "OPTIONS", "allowed": not denied}), flush=True)

    def do_GET(self):
        url = urlparse(self.path)
        query = parse_qs(url.query)
        if url.path == "/metrics":
            with lock:
                snapshot = dict(stats)
                snapshot["connections"] -= 1
                if "requestId" in query:
                    snapshot = {"outcome": outcomes.get(query["requestId"][0], "pending")}
            self.send_body(200, json.dumps(snapshot))
            return
        if url.path != "/v1/profiles/demo":
            self.send_body(404, "{}")
            return
        scenario = query.get("scenario", ["success"])[0]
        outcome = "success"
        with lock:
            stats["active"] += 1
            if self.headers.get("X-Request-ID"):
                outcomes[self.headers["X-Request-ID"]] = "active"
        try:
            if scenario == "slow":
                deadline = time.monotonic() + 2
                while time.monotonic() < deadline:
                    ready, _, _ = select.select([self.connection], [], [], 0.02)
                    if ready:
                        import socket
                        if self.connection.recv(1, socket.MSG_PEEK) == b"":
                            outcome = "cancelled"
                            return
            profile = {"id": "demo", "displayName": "林远"}
            body = json.dumps(profile, ensure_ascii=False)
            status = 200
            if scenario == "failure":
                status, body, outcome = 500, '{"error":"fixture_failure"}', "http_failure"
            elif scenario == "malformed":
                body = "{invalid"
            elif scenario == "missing":
                body = '{"id":"demo"}'
            elif scenario == "extra":
                body = json.dumps(dict(profile, extra=1))
            elif scenario == "business":
                body = json.dumps({"code": 37, "msg": "拒绝", "data": profile})
            self.send_body(status, body, cors=query.get("cors") != ["deny"])
        except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
            outcome = "cancelled"
        finally:
            with lock:
                stats["active"] -= 1
                stats["completed"] += 1
                if outcome == "cancelled":
                    stats["cancelled"] += 1
                if self.headers.get("X-Request-ID"):
                    outcomes[self.headers["X-Request-ID"]] = outcome
            print(json.dumps({"path": url.path, "scenario": scenario, "requestId": self.headers.get("X-Request-ID"), "outcome": outcome}), flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--ports", nargs="+", type=int, default=[18891, 18892])
    args = parser.parse_args()
    servers = [ThreadingHTTPServer((args.host, port), FixtureHandler) for port in args.ports]
    for server in servers:
        threading.Thread(target=server.serve_forever, daemon=True).start()
    print("HTTP-01_READY " + ",".join(str(port) for port in args.ports), flush=True)
    try:
        threading.Event().wait()
    except KeyboardInterrupt:
        for server in servers:
            server.shutdown()
            server.server_close()
