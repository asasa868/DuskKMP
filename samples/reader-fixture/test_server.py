# @projectName DuskKMP
# @author Lzq
# @date 2026/12/16
# @version 0.1.0-alpha02
# @description 通过独立回环 HTTP 客户端验证五十三项契约、有状态旅程和失败边界。

from http.client import HTTPConnection, RemoteDisconnected
import json
from pathlib import Path
import threading
import unittest
from urllib.parse import parse_qsl, urlencode

from server import CONTRACTS, FixtureServer


class ReaderFixtureTest(unittest.TestCase):
    def setUp(self):
        self.server = FixtureServer(port=0)
        self.thread = threading.Thread(target=self.server.serve_forever)
        self.thread.start()
        self.cookie = None

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join(timeout=2)
        self.assertFalse(self.thread.is_alive())

    def request(self, method, path, form=None, headers=None):
        connection = HTTPConnection("127.0.0.1", self.server.server_port, timeout=3)
        request_headers = dict(headers or {})
        if self.cookie:
            request_headers["Cookie"] = self.cookie
        body = None
        if method == "POST":
            body = urlencode(form or {}).encode("utf-8")
            request_headers["Content-Type"] = "application/x-www-form-urlencoded"
        try:
            connection.request(method, path, body, request_headers)
            response = connection.getresponse()
            data = response.read()
            response_headers = dict(response.getheaders())
            if "Set-Cookie" in response_headers:
                self.cookie = response_headers["Set-Cookie"].split(";", 1)[0]
            return response.status, response_headers, data
        finally:
            connection.close()

    def data(self, method, path, form=None):
        status, headers, body = self.request(method, path, form)
        self.assertEqual(200, status, body)
        self.assertEqual("local-only", headers["X-Dusk-Reader-Fixture"])
        return json.loads(body)

    def login(self):
        result = self.data("POST", "/user/login", {"username": "本地读者", "password": "仅供本地测试"})
        self.assertEqual(0, result["errorCode"])
        self.assertIn("dusk_reader_session=", self.cookie)

    def arm(self, code, mode, **extra):
        return self.data("POST", "/__fixture__/fault", dict(code=code, mode=mode, **extra))

    def test_all_fifty_three_contracts_use_actual_http_and_validate_wire_fields(self):
        self.assertEqual(53, len(CONTRACTS))
        self.assertEqual([f"B{i:02}" for i in range(1, 54)], [row["code"] for row in CONTRACTS])
        for contract in CONTRACTS:
            with self.subTest(code=contract["code"]):
                self.login()
                sample = contract["sample"]
                suffix = "?" + urlencode(dict(parse_qsl(sample["query"]))) if sample["query"] else ""
                status, _, body = self.request(contract["method"], "/" + sample["path"] + suffix,
                                               dict(parse_qsl(sample["form"], keep_blank_values=True)))
                self.assertEqual(200, status, body)
                self.assertIn("errorCode", json.loads(body))
                self.assertEqual(contract["code"], self.server.events[-1]["code"])
                self.assertTrue(self.server.events[-1]["contractValid"])

    def test_five_home_pages_and_login_require_real_cookie(self):
        for path in ("/article/list/0/json", "/tree/json", "/wxarticle/chapters/json", "/navi/json"):
            self.assertEqual(0, self.data("GET", path)["errorCode"])
        self.assertEqual(-1001, self.data("GET", "/user/lg/userinfo/json")["errorCode"])

        self.login()

        self.assertEqual(7, self.data("GET", "/user/lg/userinfo/json")["data"]["userInfo"]["id"])
        self.data("GET", "/user/logout/json")
        self.assertEqual(-1001, self.data("GET", "/user/lg/userinfo/json")["errorCode"])

    def test_absent_and_empty_queries_are_valid_but_empty_fields_are_rejected(self):
        for path in ("/article/list/0/json", "/article/list/0/json?"):
            with self.subTest(path=path):
                self.assertEqual(0, self.data("GET", path)["errorCode"])
        self.assertEqual(400, self.request("GET", "/article/list/0/json?&")[0])

    def test_collection_write_read_update_and_delete_are_observable(self):
        self.login()
        self.data("POST", "/lg/collect/2/json")
        rows = self.data("GET", "/lg/collect/list/0/json")["data"]["datas"]
        self.assertIn(2, [row["originId"] for row in rows])
        self.data("POST", "/lg/uncollect_originId/2/json")
        rows = self.data("GET", "/lg/collect/list/0/json")["data"]["datas"]
        self.assertNotIn(2, [row["originId"] for row in rows])
        form = {"title": "站外收藏", "author": "作者", "link": "https://example.com/reader"}
        row = self.data("POST", "/lg/collect/add/json", form)["data"]
        self.data("POST", f"/lg/collect/user_article/update/{row['id']}/json", dict(form, title="已编辑"))
        self.assertIn("已编辑", [item["title"] for item in self.data("GET", "/lg/collect/list/0/json")["data"]["datas"]])
        self.data("POST", f"/lg/uncollect/{row['id']}/json", {"originId": -1})
        self.assertNotIn(row["id"], [item["id"] for item in self.data("GET", "/lg/collect/list/0/json")["data"]["datas"]])

    def test_todo_create_complete_filter_and_delete_keep_types_and_date(self):
        self.login()
        form = {"title": "中文 & + 待办", "content": "测试内容", "date": "2026-12-16", "type": 0, "priority": 1}
        row = self.data("POST", "/lg/todo/add/json", form)["data"]
        self.assertEqual("2026-12-16", row["dateStr"])
        self.assertEqual(0, row["status"])
        self.data("POST", f"/lg/todo/done/{row['id']}/json", {"status": 1})
        rows = self.data("GET", "/lg/todo/v2/list/1/json?orderby=4&status=1")["data"]["datas"]
        self.assertEqual([row["id"]], [item["id"] for item in rows])
        self.data("POST", f"/lg/todo/delete/{row['id']}/json")
        self.assertEqual([], self.data("GET", "/lg/todo/v2/list/1/json?orderby=4&status=1")["data"]["datas"])

    def test_messages_search_pagination_and_original_use_real_http(self):
        self.login()
        self.assertEqual(1, self.data("GET", "/message/lg/count_unread/json")["data"])
        self.assertEqual(1, len(self.data("GET", "/message/lg/unread_list/1/json")["data"]["datas"]))
        self.assertEqual([], self.data("GET", "/message/lg/readed_list/1/json")["data"]["datas"])
        first = self.data("POST", "/article/query/0/json", {"k": "中文 & + / ?"})["data"]
        self.assertFalse(first["over"])
        self.assertEqual("中文 & + / ?", self.server.events[-1]["form"]["k"])
        second = self.data("POST", "/article/query/1/json", {"k": "中文 & + / ?"})["data"]
        self.assertTrue(second["over"])
        self.assertNotEqual(first["datas"][0]["id"], second["datas"][0]["id"])
        self.assertEqual([], self.data("POST", "/article/query/0/json", {"k": "无结果"})["data"]["datas"])
        status, _, body = self.request("GET", "/original/1")
        self.assertEqual(200, status)
        self.assertIn("本地夹具原文", body.decode())

    def test_fault_is_consumed_once_and_retry_receives_same_page(self):
        self.arm("B01", "http503")
        self.assertEqual(503, self.request("GET", "/article/list/0/json")[0])
        self.assertEqual(1, self.data("GET", "/article/list/0/json")["data"]["datas"][0]["id"])
        for mode, expected in (("business", -9), ("session", -1001)):
            self.arm("B02", mode)
            self.assertEqual(expected, self.data("GET", "/banner/json")["errorCode"])
        self.arm("B02", "malformed")
        self.assertRaises(json.JSONDecodeError, json.loads, self.request("GET", "/banner/json")[2])
        self.arm("B02", "missingData")
        self.assertNotIn("data", self.data("GET", "/banner/json"))

    def test_session_expiry_and_unknown_write_outcome_remain_observable(self):
        self.login()
        self.arm("B24", "unknownWrite")
        with self.assertRaises(RemoteDisconnected):
            self.request("POST", "/lg/todo/add/json", {"title": "结果未知", "content": "", "date": "2026-12-16", "type": 0, "priority": 1})
        rows = self.data("GET", "/lg/todo/v2/list/1/json?orderby=4")["data"]["datas"]
        self.assertEqual(1, sum(row["title"] == "结果未知" for row in rows))
        self.data("POST", "/__fixture__/expire")
        self.assertEqual(-1001, self.data("GET", "/lg/todo/v2/list/1/json?orderby=4")["errorCode"])

    def test_delay_empty_and_disconnect_boundaries_are_configurable(self):
        self.arm("B01", "delay", delayMs=10)
        self.assertEqual(0, self.data("GET", "/article/list/0/json")["errorCode"])
        self.assertTrue(any(event.get("status") == "delayed" for event in self.server.events))
        self.arm("B01", "empty")
        self.assertEqual([], self.data("GET", "/article/list/0/json")["data"]["datas"])
        self.arm("B02", "empty")
        self.assertEqual([], self.data("GET", "/banner/json")["data"])
        self.arm("B01", "disconnect")
        with self.assertRaises(RemoteDisconnected):
            self.request("GET", "/article/list/0/json")

    def test_invalid_method_parameters_duplicate_fields_and_unknown_path_are_rejected(self):
        self.assertEqual(400, self.request("GET", "/user/login?username=a&password=b")[0])
        self.assertEqual(400, self.request("GET", "/article/list/0/json?unknown=1")[0])
        self.assertEqual(400, self.request("GET", "/article/list/0/json?cid=1&cid=2")[0])
        self.assertEqual(404, self.request("GET", "/lg/collect/../../etc/passwd")[0])
        self.assertEqual(400, self.request("POST", "/__fixture__/fault", {"code": "B99", "mode": "delay"})[0])

    def test_cors_accepts_only_explicit_loopback_origin_and_logs_never_expose_credentials(self):
        self.login()
        self.assertNotIn("仅供本地测试", json.dumps(self.server.events, ensure_ascii=False))
        self.assertNotIn(self.cookie, json.dumps(self.server.events, ensure_ascii=False))
        self.assertEqual("<已脱敏>", self.server.events[-1]["form"]["username"])
        _, headers, _ = self.request("OPTIONS", "/user/login", headers={"Origin": "http://127.0.0.1:8080"})
        self.assertEqual("http://127.0.0.1:8080", headers["Access-Control-Allow-Origin"])
        self.assertEqual("true", headers["Access-Control-Allow-Credentials"])
        _, headers, _ = self.request("OPTIONS", "/user/login", headers={"Origin": "https://example.com"})
        self.assertNotIn("Access-Control-Allow-Origin", headers)
        self.assertEqual("127.0.0.1", self.server.server_address[0])

    def test_same_origin_static_host_does_not_expose_parent_directories(self):
        self.server.web_root = Path(__file__).parent.resolve()
        status, _, body = self.request("GET", "/contracts.json")
        self.assertEqual(200, status)
        self.assertEqual(53, len(json.loads(body)["contracts"]))
        from tempfile import TemporaryDirectory
        with TemporaryDirectory() as directory:
            self.server.web_root = Path(directory).resolve()
            (self.server.web_root / "index.html").write_text("reader fixture entry", encoding="utf-8")
            status, _, body = self.request("GET", "/?reader-fixture")
            self.assertEqual((200, b"reader fixture entry"), (status, body))
        self.assertEqual(404, self.request("GET", "/%2e%2e/benchmark/build.gradle.kts")[0])


if __name__ == "__main__":
    unittest.main()
