# @projectName DuskKMP
# @author Lzq
# @date 2026/12/16
# @version 0.1.0-alpha02
# @description 仅绑定回环地址的有状态阅读夹具，提供真实传输、脱敏证据与确定性失败。

import argparse
from copy import deepcopy
from http.cookies import SimpleCookie
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import mimetypes
from pathlib import Path
import re
import secrets
import socket
import threading
import time
from urllib.parse import parse_qs, unquote, urlsplit


CONTRACTS = json.loads(Path(__file__).with_name("contracts.json").read_text(encoding="utf-8"))["contracts"]
MODES = {"http503", "malformed", "missingData", "business", "session", "empty", "delay", "disconnect", "unknownWrite"}
SECRET_KEYS = {"username", "password", "repassword", "cookie", "authorization", "token"}
PAGINATED = {"articles", "projects", "collections", "search", "todos", "ranking", "coins", "square", "shares", "privateArticles", "questions", "comments", "unread", "read", "wxArticles", "latestProjects"}


def envelope(data=None, code=0):
    return {"errorCode": code, "errorMsg": "本地夹具响应", "data": data}


class FixtureServer(ThreadingHTTPServer):
    """持有单次旅程状态；端口零供测试隔离，生产夹具禁止绑定外网地址。"""

    daemon_threads = True
    block_on_close = True

    def __init__(self, port=18909, web_root=None, events=None):
        self.lock = threading.RLock()
        self.web_root = Path(web_root).resolve() if web_root else None
        self.events_path = Path(events) if events else None
        self.events = []
        self.closed = threading.Event()
        self.sessions = set()
        self.faults = {}
        self.reset()
        super().__init__(("127.0.0.1", port), FixtureHandler)

    def reset(self):
        with self.lock:
            self.sessions.clear()
            self.faults.clear()
            self.collections = {101: {"id": 101, "originId": 1, "title": "夹具初始收藏", "author": "暮光"}}
            self.todos = {201: {"id": 201, "title": "阅读夹具文章", "content": "检查原文与历史", "dateStr": "2026-12-16", "status": 0, "type": 0, "priority": 1}}
            self.tools = {301: {"id": 301, "name": "夹具网站"}}
            self.shares = {401: {"id": 401, "title": "夹具分享"}}
            self.next_id = 1000

    def record(self, event):
        with self.lock:
            row = dict(sequence=len(self.events) + 1, **deepcopy(event))
            self.events.append(row)
            if self.events_path:
                self.events_path.parent.mkdir(parents=True, exist_ok=True)
                with self.events_path.open("a", encoding="utf-8") as stream:
                    stream.write(json.dumps(row, ensure_ascii=False) + "\n")

    def server_close(self):
        self.closed.set()
        super().server_close()


class FixtureHandler(BaseHTTPRequestHandler):
    """严格检查五十三项路径、方法与表单；控制端点独立于阅读服务契约。"""

    server_version = "DuskReaderFixture/0.1"

    def log_message(self, *_):
        # 默认请求行可能包含敏感查询，证据统一由脱敏记录器写出。
        pass

    def do_OPTIONS(self):
        self.reply(204, b"")

    def do_GET(self):
        self.dispatch()

    def do_POST(self):
        self.dispatch()

    def reply(self, status, data, content_type="application/json; charset=utf-8", headers=None):
        body = data if isinstance(data, bytes) else json.dumps(data, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Dusk-Reader-Fixture", "local-only")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type")
        origin = self.headers.get("Origin", "")
        parsed = urlsplit(origin)
        if parsed.scheme == "http" and parsed.hostname in {"127.0.0.1", "localhost"}:
            self.send_header("Access-Control-Allow-Origin", origin)
            self.send_header("Access-Control-Allow-Credentials", "true")
            self.send_header("Vary", "Origin")
        for key, value in (headers or {}).items():
            self.send_header(key, value)
        self.end_headers()
        try:
            self.wfile.write(body)
        except (BrokenPipeError, ConnectionResetError):
            pass

    def fields(self, value):
        if not value:
            return {}
        parsed = parse_qs(value, keep_blank_values=True, strict_parsing=True, max_num_fields=30)
        if any(len(values) != 1 for values in parsed.values()):
            raise ValueError("不接受重复参数")
        return {key: values[0] for key, values in parsed.items()}

    def dispatch(self):
        parsed = urlsplit(self.path)
        try:
            query = {} if parsed.path == "/" and parsed.query == "reader-fixture" else self.fields(parsed.query)
            length = int(self.headers.get("Content-Length", "0"))
            if length < 0 or length > 65536:
                raise ValueError("请求体超限")
            if self.command == "POST" and self.headers.get_content_type() != "application/x-www-form-urlencoded":
                self.reply(415, {"fixtureError": "只接受表单编码"})
                return
            form = self.fields(self.rfile.read(length).decode("utf-8")) if length else {}
        except (ValueError, UnicodeError):
            self.reply(400, {"fixtureError": "参数编码无效"})
            return
        if parsed.path.startswith("/__fixture__/"):
            self.control(parsed.path, form)
            return
        if self.command == "GET" and re.fullmatch(r"/original/[0-9]+", parsed.path):
            self.server.record({"kind": "original", "method": "GET", "path": parsed.path, "status": 200})
            self.reply(200, "<!doctype html><meta charset='utf-8'><title>本地夹具原文</title><h1>本地夹具原文</h1><p>此页面用于验证真实网页传输，不代表线上服务。</p>".encode(), "text/html; charset=utf-8")
            return
        matched = None
        for contract in CONTRACTS:
            pattern = re.sub(r"\{(page|id)\}", r"(?P<\1>[0-9]+)", contract["path"])
            match = re.fullmatch(pattern, parsed.path.lstrip("/"))
            if match:
                matched = contract, match.groupdict()
                break
        if matched is None:
            self.static(parsed.path)
            return
        contract, tokens = matched
        valid = self.command == contract["method"]
        arguments = {arg["key"]: arg for arg in contract["arguments"] if arg["key"] not in tokens}
        supplied = query if self.command == "GET" else form
        valid = valid and not (form if self.command == "GET" else query)
        valid = valid and supplied.keys() <= arguments.keys()
        for key, arg in arguments.items():
            valid = valid and (key in supplied or arg["optional"])
            if key in supplied and arg["numeric"]:
                valid = valid and bool(re.fullmatch(r"-?[0-9]+", supplied[key]))
        code = contract["code"]
        event = {"kind": "request", "code": code, "method": self.command, "path": parsed.path,
                 "query": self.redact(query), "form": self.redact(form), "contractValid": bool(valid)}
        if not valid:
            self.server.record(dict(event, status=400))
            self.reply(400, {"fixtureError": "请求未满足冻结契约", "code": code})
            return
        with self.server.lock:
            fault = self.server.faults.get(code)
            if fault:
                fault = dict(fault)
                self.server.faults[code]["count"] -= 1
                if self.server.faults[code]["count"] == 0:
                    del self.server.faults[code]
        mode = fault["mode"] if fault else None
        if mode == "delay":
            self.server.record(dict(event, status="delayed", delayMs=fault["delayMs"]))
            if self.server.closed.wait(fault["delayMs"] / 1000):
                return
        if mode in {"http503", "malformed", "missingData", "business", "session", "empty", "disconnect"}:
            status = 503 if mode == "http503" else 200
            self.server.record(dict(event, status="disconnected" if mode == "disconnect" else status, fault=mode))
            if mode == "disconnect":
                self.disconnect()
            elif mode == "malformed":
                self.reply(status, b"<html>fixture malformed</html>")
            elif mode == "missingData":
                self.reply(status, {"errorCode": 0})
            elif mode == "empty":
                empty = self.page([], tokens) if contract["name"] in PAGINATED else []
                if contract["name"] in {"shares", "privateArticles"}:
                    empty = {"shareArticles": empty}
                if contract["name"] == "unreadCount":
                    empty = 0
                self.reply(status, envelope(empty))
            else:
                self.reply(status, envelope(None, -1001 if mode == "session" else -9))
            return
        with self.server.lock:
            result, headers = self.route(contract, tokens, supplied)
        status = 200
        self.server.record(dict(event, status="disconnected" if mode == "unknownWrite" else status,
                                businessCode=result["errorCode"], fault=mode))
        if mode == "unknownWrite":
            self.disconnect()
        else:
            self.reply(status, result, headers=headers)

    def disconnect(self):
        self.close_connection = True
        try:
            self.connection.shutdown(socket.SHUT_RDWR)
        except OSError:
            pass

    @staticmethod
    def redact(fields):
        return {key: "<已脱敏>" if key.lower() in SECRET_KEYS else value for key, value in fields.items()}

    def control(self, path, form):
        server = self.server
        if self.command == "GET" and path == "/__fixture__/health":
            self.reply(200, {"service": "dusk-reader-fixture", "loopback": True, "contractCount": len(CONTRACTS)})
        elif self.command == "GET" and path == "/__fixture__/events":
            with server.lock:
                self.reply(200, deepcopy(server.events))
        elif self.command == "POST" and path == "/__fixture__/reset":
            server.reset()
            server.record({"kind": "reset"})
            self.reply(200, {"reset": True})
        elif self.command == "POST" and path == "/__fixture__/expire":
            with server.lock:
                server.sessions.clear()
            server.record({"kind": "expire"})
            self.reply(200, {"expired": True})
        elif self.command == "POST" and path == "/__fixture__/fault":
            try:
                code, mode = form["code"], form["mode"]
                count, delay = int(form.get("count", "1")), int(form.get("delayMs", "30000"))
                if code not in {c["code"] for c in CONTRACTS} or mode not in MODES or not 1 <= count <= 100 or not 0 <= delay <= 60000:
                    raise ValueError()
                with server.lock:
                    server.faults[code] = {"mode": mode, "count": count, "delayMs": delay}
                self.reply(200, {"armed": code, "mode": mode, "count": count})
            except (KeyError, ValueError):
                self.reply(400, {"fixtureError": "失败配置无效"})
        else:
            self.reply(404, {"fixtureError": "控制端点不存在"})

    def article(self, ident=1):
        # 地址使用服务端实际端口，客户端三端统一通过回环地址访问。
        return {"id": ident, "title": f"本地夹具文章 {ident}", "author": "暮光", "niceDate": "2026-12-16",
                "link": f"http://127.0.0.1:{self.server.server_port}/original/{ident}",
                "collect": any(row.get("originId") == ident for row in self.server.collections.values())}

    def page(self, rows, tokens, first=0, paginate=False):
        page = int(tokens.get("page", first))
        index = page - first
        data = rows[index:index + 1] if paginate and 0 <= index < len(rows) else ([] if paginate else rows if index == 0 else [])
        return {"datas": deepcopy(data), "curPage": page - first + 1, "pageCount": len(rows) if paginate else 1,
                "over": not paginate or index >= len(rows) - 1, "total": len(rows)}

    def route(self, contract, tokens, values):
        name, server = contract["name"], self.server
        cookie = SimpleCookie()
        try:
            cookie.load(self.headers.get("Cookie", ""))
        except Exception:
            cookie = SimpleCookie()
        session = cookie.get("dusk_reader_session")
        path = contract["path"]
        if (path.startswith("lg/") or "/lg/" in path) and (session is None or session.value not in server.sessions):
            return envelope(None, -1001), {}
        headers = {}
        if name in {"login", "register"}:
            if not values["username"].strip() or not values["password"] or (name == "register" and values["password"] != values["repassword"]):
                return envelope(None, -1), headers
            token = secrets.token_urlsafe(24)
            server.sessions.add(token)
            headers["Set-Cookie"] = f"dusk_reader_session={token}; Path=/; HttpOnly; SameSite=Lax"
            data = {"id": 7, "username": values["username"], "nickname": "夹具读者"}
        elif name == "logout":
            if session:
                server.sessions.discard(session.value)
            headers["Set-Cookie"] = "dusk_reader_session=; Max-Age=0; Path=/; HttpOnly; SameSite=Lax"
            data = None
        elif name == "userInfo":
            data = {"userInfo": {"id": 7, "username": "reader", "nickname": "夹具读者"}, "coinInfo": {"coinCount": 42, "rank": 7}}
        elif name == "collections":
            data = self.page([dict(row, link=row.get("link", self.article()["link"])) for row in server.collections.values()], tokens)
        elif name in {"collect", "addCollection"}:
            origin = int(tokens["id"]) if name == "collect" else -1
            if origin != -1 and any(row["originId"] == origin for row in server.collections.values()):
                return envelope(None), headers
            server.next_id += 1
            row = dict(self.article(origin) if origin != -1 else values, id=server.next_id, originId=origin)
            server.collections[row["id"]] = row
            data = None if contract["nullable"] else row
        elif name == "updateCollection":
            row = server.collections.get(int(tokens["id"]))
            if row is None:
                return envelope(None, -1), headers
            row.update(values)
            data = None
        elif name in {"uncollect", "uncollectOrigin"}:
            ident = int(tokens["id"])
            if name == "uncollect":
                server.collections.pop(ident, None)
            else:
                server.collections = {key: row for key, row in server.collections.items() if row.get("originId") != ident}
            data = None
        elif name == "todos":
            rows = [row for row in server.todos.values() if all(key not in values or str(row.get(key)) == values[key] for key in ("status", "type", "priority"))]
            data = self.page(rows, tokens, first=1)
        elif name in {"addTodo", "updateTodo", "doneTodo", "deleteTodo"}:
            ident = int(tokens.get("id", server.next_id + 1))
            if name == "addTodo":
                server.next_id += 1
                server.todos[ident] = {"id": ident}
            if ident not in server.todos:
                return envelope(None, -1), headers
            if name == "deleteTodo":
                server.todos.pop(ident)
                data = None
            else:
                row = server.todos[ident]
                row.update({key: int(value) if key in {"status", "type", "priority"} else value for key, value in values.items()})
                if "date" in values:
                    row["dateStr"] = values["date"]
                row.setdefault("status", 0)
                data = row
        elif name in {"userTools", "addTool", "updateTool", "deleteTool"}:
            if name == "userTools":
                data = [dict(row, link=row.get("link", self.article()["link"])) for row in server.tools.values()]
            elif name == "addTool":
                server.next_id += 1
                data = dict(values, id=server.next_id)
                server.tools[server.next_id] = data
            elif name == "deleteTool":
                server.tools.pop(int(values["id"]), None)
                data = None
            else:
                ident = int(values["id"])
                data = dict(values, id=ident)
                server.tools[ident] = data
        elif name in {"unread", "read", "comments", "ranking", "coins"}:
            row = {"id": 501, "title": "本地夹具消息", "contentMd": "夹具评论", "coinCount": 42, "rank": 7}
            data = self.page([] if name == "read" else [row], tokens, first=1)
        elif name == "unreadCount":
            data = 1
        elif name == "coinInfo":
            data = {"username": "夹具读者", "coinCount": 42, "rank": 7}
        elif name in {"shares", "privateArticles"}:
            data = {"shareArticles": self.page(list(server.shares.values()), tokens, first=1)}
        elif name in {"addShare", "deleteShare"}:
            if name == "addShare":
                server.next_id += 1
                server.shares[server.next_id] = dict(values, id=server.next_id)
            else:
                server.shares.pop(int(tokens["id"]), None)
            data = None
        elif name in {"articles", "projects", "search", "square", "questions", "wxArticles", "latestProjects"}:
            first = 0 if name in {"articles", "search", "square", "latestProjects"} else 1
            rows = [] if values.get("k") == "无结果" else [self.article(), self.article(2)]
            data = self.page(rows, tokens, first=first, paginate=True)
        elif name in {"tree", "projectTree", "wxChapters", "tutorials"}:
            data = [{"id": 1, "name": "本地夹具分类", "children": [{"id": 2, "name": "子分类"}]}]
        elif name == "navigation":
            data = [{"name": "夹具导航", "articles": [self.article()]}]
        elif name == "harmony":
            data = {key: {"name": title, "articleList": [self.article()]} for key, title in (("links", "链接"), ("open_sources", "开源"), ("tools", "工具"))}
        elif name in {"mavenPackages", "mavenSearch"}:
            data = [{"groupName": "io.github.dusk", "artifactMap": {"reader": [{"artifact": "reader", "version": "0.1.0-alpha02"}]}}]
        elif name == "hotkeys":
            data = [{"id": 1, "name": "夹具阅读"}]
        else:
            data = [self.article()]
        return envelope(deepcopy(data)), headers

    def static(self, raw_path):
        root = self.server.web_root
        target = (root / unquote(raw_path).lstrip("/")).resolve() if root else None
        if self.command != "GET" or root is None or not target.is_relative_to(root):
            self.reply(404, {"fixtureError": "路径不属于阅读契约或静态产物"})
            return
        if target.is_dir():
            target = target / "index.html"
        target = target.resolve()
        if not target.is_relative_to(root) or not target.is_file():
            self.reply(404, {"fixtureError": "静态产物不存在"})
            return
        kind = "application/wasm" if target.suffix == ".wasm" else mimetypes.guess_type(target.name)[0] or "application/octet-stream"
        self.reply(200, target.read_bytes(), kind)


def main():
    """启动仅本机可达的夹具；前台运行以便主工作器收集日志并释放进程。"""
    parser = argparse.ArgumentParser(description="本地回环阅读夹具，非线上服务")
    parser.add_argument("--port", type=int, default=18909)
    parser.add_argument("--web-root", type=Path)
    parser.add_argument("--events", type=Path)
    args = parser.parse_args()
    server = FixtureServer(args.port, args.web_root, args.events)
    print(f"本地阅读夹具：http://127.0.0.1:{server.server_port}/；契约：{len(CONTRACTS)} 项", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
