import argparse
import base64
import gzip
import hashlib
import signal
import struct
import re
import json
import select
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse


lock = threading.Lock()
stats = {"connections": 0, "active": 0, "completed": 0, "cancelled": 0}
outcomes = {}
receipts = {}
web_logs = []
push_subscriptions = []
push_events = []
content = bytes(range(256)) * 1024
etag = '"fixture-v1"'


WEBVIEW_MAIN = """<!doctype html><html><head><meta charset="utf-8"><title>Dusk WebView</title></head>
<body><h1 id="title">Dusk WebView 夹具</h1>
<iframe id="cross" src="__FRAME__" width="240" height="120"></iframe>
<input id="file" type="file" accept="image/*" style="position:absolute;left:-9999px">
<a id="download" href="/fixture/file/m6" download="fixture.bin">下载</a>
<script>
function log(event) { fetch('/fixture/web/log?event=' + encodeURIComponent(event)).catch(function(){}); }
log('main-loaded');
window.addEventListener('dusk:message', function(e) {
  var t = e.detail && e.detail.type ? e.detail.type : 'unknown';
  log('main-received-' + t);
});
setTimeout(function() {
  var has = !!(window.DuskNative && typeof window.DuskNative.postMessage === 'function');
  log('main-bridge=' + has);
  if (has) window.DuskNative.postMessage(JSON.stringify({type: 'ping', payload: 'main'}));
}, 150);
</script></body></html>"""

WEBVIEW_FRAME = """<!doctype html><html><head><meta charset="utf-8"><title>Dusk Frame</title></head>
<body><p>frame</p><script>
function log(event) { fetch('/fixture/web/log?event=' + encodeURIComponent(event)).catch(function(){}); }
log('frame-loaded');
var has = !!(window.DuskNative && typeof window.DuskNative.postMessage === 'function');
log('frame-bridge=' + has);
try {
  if (has) window.DuskNative.postMessage(JSON.stringify({type: 'ping', payload: 'iframe'}));
  else if (window.parent && window.parent !== window) window.parent.postMessage('{"type":"ping","payload":"iframe-parent"}', '*');
} catch (e) {}
</script></body></html>"""

class FixtureServer(ThreadingHTTPServer):
    request_queue_size = 256


class FixtureHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def setup(self):
        super().setup()
        self.connection.settimeout(2)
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

    def send_body(self, status, body, cors=True, headers=None, mime="application/json; charset=utf-8"):
        data = body if isinstance(body, bytes) else body.encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", mime)
        for name, value in (headers or {}).items():
            self.send_header(name, value)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        if cors and self.headers.get("Origin"):
            self.send_header("Access-Control-Allow-Origin", self.headers["Origin"])
            self.send_header("Vary", "Origin")
            self.send_header("Access-Control-Allow-Credentials", "true")
            self.send_header("Access-Control-Expose-Headers", "Content-Range, ETag, X-Debug-Marker")
            self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
            self.send_header("Access-Control-Allow-Headers", "X-Request-ID, X-Fixture-Preflight, Content-Type, Range, If-Range, Idempotency-Key, Cache-Control, Last-Event-ID, Pragma, Authorization, X-Api-Key")
        self.end_headers()
        self.wfile.write(data)
        self.wfile.flush()

    def do_OPTIONS(self):
        denied = parse_qs(urlparse(self.path).query).get("cors") == ["deny"]
        self.send_body(403 if denied else 204, "", cors=not denied)
        print(json.dumps({"method": "OPTIONS", "allowed": not denied}), flush=True)

    def do_POST(self):
        path = urlparse(self.path).path
        if self.headers.get("Transfer-Encoding") == "chunked":
            data = bytearray()
            while True:
                size = int(self.rfile.readline().split(b";")[0], 16)
                if size == 0:
                    self.rfile.readline()
                    break
                data.extend(self.rfile.read(size))
                self.rfile.read(2)
        else:
            data = self.rfile.read(int(self.headers.get("Content-Length", 0)))
        if path == "/fixture/session/logout":
            return self.send_body(204, "", headers={"Set-Cookie": "fixture=; Max-Age=0; HttpOnly; Path=/"})
        if path == "/fixture/upload":
            return self.send_body(204 if data == content else 422, "")
        if path == "/fixture/web/log":
            with lock:
                web_logs.append(data.decode("utf-8", "replace"))
            return self.send_body(204, "")
        if path == "/fixture/push/subscribe":
            with lock:
                push_subscriptions.append(data.decode("utf-8", "replace"))
            return self.send_body(200, "{}")
        if path == "/fixture/push/enqueue":
            with lock:
                push_events.append(data.decode("utf-8", "replace"))
            return self.send_body(200, "{}")
        if path.startswith("/fixture/operations/"):
            key = self.headers.get("Idempotency-Key")
            if not key:
                return self.send_body(400, "{}")
            digest = hashlib.sha256(data).hexdigest()
            with lock:
                saved = receipts.setdefault((path, key), digest)
            return self.send_body(200 if saved == digest else 409, json.dumps({"receipt": saved}))
        self.send_body(404, "{}")

    def events(self, query):
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Connection", "close")
        self.send_header("Access-Control-Allow-Origin", "*")
        self.end_headers()
        self.close_connection = True
        with lock:
            stats["active"] += 1
        try:
            self.wfile.write(b"id: 7\nretry: 1500\nevent: item\ndata: one\ndata: two\n\n")
            self.wfile.flush()
            for _ in range(500 if "hold" in query else 1):
                time.sleep(0.02)
                self.wfile.write(b": tick\n\n")
                self.wfile.flush()
            self.wfile.write(b"data: end\n\n")
        except (ConnectionError, OSError):
            with lock:
                stats["cancelled"] += 1
        finally:
            with lock:
                stats["active"] -= 1

    def socket_echo(self):
        key = self.headers.get("Sec-WebSocket-Key")
        if not key:
            return self.send_body(400, "{}")
        digest = hashlib.sha1((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").encode()).digest()
        self.send_response(101)
        self.send_header("Upgrade", "websocket")
        self.send_header("Connection", "Upgrade")
        self.send_header("Sec-WebSocket-Accept", base64.b64encode(digest).decode())
        self.end_headers()
        self.close_connection = True
        # 升级后按帧等待，空闲保护须覆盖 echoAndClose 的 5 秒总预算。
        self.connection.settimeout(10)
        while True:
            head = self.rfile.read(2)
            if len(head) != 2 or not head[1] & 128:
                return
            opcode, size = head[0] & 15, head[1] & 127
            if size == 126:
                size = struct.unpack("!H", self.rfile.read(2))[0]
            if size > 65535 or size == 127:
                return
            mask = self.rfile.read(4)
            body = bytes(b ^ mask[i % 4] for i, b in enumerate(self.rfile.read(size)))
            length = bytes([size]) if size < 126 else b"\x7e" + struct.pack("!H", size)
            self.wfile.write(bytes([128 | (10 if opcode == 9 else opcode)]) + length + body)
            self.wfile.flush()
            if opcode == 8:
                return

    def file_range(self):
        headers = {"ETag": etag, "Accept-Ranges": "bytes"}
        size = len(content)
        value = self.headers.get("Range")
        if not value or self.headers.get("If-Range", etag) != etag:
            return self.send_body(200, content, headers=headers, mime="application/octet-stream")
        match = re.fullmatch(r"bytes=(\d+)-(\d*)", value)
        start, end = (int(match[1]), min(int(match[2] or size), size - 1)) if match else (size, -1)
        if start > end:
            headers["Content-Range"] = f"bytes */{size}"
            return self.send_body(416, "", headers=headers)
        headers["Content-Range"] = f"bytes {start}-{end}/{size}"
        return self.send_body(206, content[start:end+1], headers=headers, mime="application/octet-stream")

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
        if url.path == "/fixture/events":
            return self.events(query)
        if url.path == "/fixture/ws":
            return self.socket_echo()
        if url.path.startswith("/fixture/file/"):
            return self.file_range()
        if url.path == "/fixture/session/start":
            return self.send_body(200, "{}", headers={"Set-Cookie": "fixture=active; HttpOnly; Path=/"})
        if url.path == "/fixture/session":
            return self.send_body(200 if "fixture=active" in self.headers.get("Cookie", "") else 401, "{}")
        if url.path == "/fixture/routes":
            return self.send_body(200, json.dumps({"version": 1, "routes": [{"id": "home", "deepLinks": ["dusk://home"]}], "fallback": "home"}))
        if url.path == "/fixture/flags":
            return self.send_body(200, json.dumps({"demo": "true"}))
        if url.path == "/fixture/update":
            return self.send_body(204, "")
        if url.path == "/fixture/debug/host":
            return self.send_body(200, json.dumps({"port": self.server.server_port}))
        if url.path == "/fixture/debug/no-cors":
            return self.send_body(200, json.dumps({"cors": False}), cors=False)
        if url.path == "/fixture/debug/text":
            return self.send_body(200, json.dumps({"id": "debug", "token": "fixture-token-value", "password": "fixture-password-value", "name": "林远"}, ensure_ascii=False), headers={"Set-Cookie": "fixture_session=fixture-cookie-secret; Path=/", "X-Debug-Marker": "text"})
        if url.path == "/fixture/debug/large":
            return self.send_body(200, json.dumps({"data": "x" * 2048}))
        if url.path == "/fixture/debug/binary":
            return self.send_body(200, bytes(range(256)) * 4, mime="application/octet-stream")
        if url.path == "/fixture/debug/compressed":
            payload = gzip.compress(json.dumps({"compressed": True, "value": "compressed-fixture"}).encode("utf-8"))
            return self.send_body(200, payload, headers={"Content-Encoding": "gzip"}, mime="application/json; charset=utf-8")
        if url.path == "/fixture/debug/events":
            return self.send_body(200, "data: one\n\n", mime="text/event-stream")
        if url.path == "/fixture/debug/slow":
            delay = float(query.get("ms", ["600"])[0]) / 1000.0
            time.sleep(min(max(delay, 0.0), 5.0))
            return self.send_body(200, json.dumps({"slow": True, "port": self.server.server_port}))
        if url.path == "/fixture/web/view":
            host = self.headers.get("Host", "127.0.0.1:18891").split(":")[0]
            frame = "http://" + host + ":18892/fixture/web/frame"
            return self.send_body(200, WEBVIEW_MAIN.replace("__FRAME__", frame), cors=False, mime="text/html; charset=utf-8")
        if url.path == "/fixture/web/frame":
            return self.send_body(200, WEBVIEW_FRAME, cors=False, mime="text/html; charset=utf-8")
        if url.path == "/fixture/web/deny-frame":
            return self.send_body(200, "<!doctype html><html><body>denied</body></html>", cors=False,
                                  mime="text/html; charset=utf-8", headers={"X-Frame-Options": "DENY"})
        if url.path == "/fixture/web/hang":
            delay = float(query.get("seconds", ["5"])[0])
            time.sleep(min(max(delay, 0.1), 10.0))
            return self.send_body(200, "<!doctype html><html><body>slow</body></html>", cors=False, mime="text/html; charset=utf-8")
        if url.path == "/fixture/web/log":
            with lock:
                if "event" in query:
                    web_logs.append(query["event"][0])
                events = list(web_logs)
                if query.get("reset") == ["1"]:
                    web_logs.clear()
            return self.send_body(200, json.dumps({"events": events}))
        if url.path == "/fixture/push/subscriptions":
            with lock:
                items = list(push_subscriptions)
            return self.send_body(200, json.dumps({"subscriptions": items}))
        if url.path == "/fixture/push/stream":
            with lock:
                after = int(query.get("after", ["0"])[0])
                items = push_events[max(after, 0):]
            body = "\n".join(items) + ("\n" if items else "")
            return self.send_body(200, body, cors=False, mime="application/x-ndjson")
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
    servers = [FixtureServer((args.host, port), FixtureHandler) for port in args.ports]
    for server in servers:
        threading.Thread(target=server.serve_forever, daemon=True).start()
    print("HTTP-01_READY " + ",".join(str(port) for port in args.ports), flush=True)
    stopping = threading.Event()
    signal.signal(signal.SIGTERM, lambda *_: stopping.set())
    signal.signal(signal.SIGINT, lambda *_: stopping.set())
    try:
        stopping.wait()
    finally:
        for server in servers:
            server.shutdown()
            server.server_close()
