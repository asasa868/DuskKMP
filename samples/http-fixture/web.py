import argparse
import mimetypes
import pathlib
from http.server import ThreadingHTTPServer
from urllib.parse import urlparse

from server import FixtureHandler


class WebHandler(FixtureHandler):
    def do_GET(self):
        path = urlparse(self.path).path
        if path.startswith("/v1/") or path == "/metrics":
            return super().do_GET()
        target = (self.server.static_root / (path.lstrip("/") or "index.html")).resolve()
        if not target.is_relative_to(self.server.static_root) or not target.is_file():
            self.send_body(404, "{}")
            return
        body = target.read_bytes()
        self.send_response(200)
        self.send_header("Content-Type", mimetypes.guess_type(str(target))[0] or "application/octet-stream")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)
        self.wfile.flush()


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", required=True)
    parser.add_argument("--port", type=int, default=18894)
    args = parser.parse_args()
    mimetypes.add_type("application/wasm", ".wasm")
    server = ThreadingHTTPServer(("127.0.0.1", args.port), WebHandler)
    server.static_root = pathlib.Path(args.root).resolve()
    print("WEB_FIXTURE_READY " + str(server.static_root), flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        server.server_close()
