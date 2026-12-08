#!/usr/bin/env python3
"""API contract smoke tests for the shared admin backend.

The same test is run in CI before the APK build. Java endpoint presence is
checked statically; Python endpoints are exercised over a real local HTTP
server.
"""
import importlib.util
import json
import os
import re
import shutil
import sys
import tempfile
import threading
import unittest
import http.cookiejar
import urllib.error
import urllib.parse
import urllib.request
from http.server import ThreadingHTTPServer
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


class AdminApiContractTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.dir = ROOT / "tests" / ".contract-runtime"
        if cls.dir.exists():
            shutil.rmtree(cls.dir, ignore_errors=True)
        cls.dir.mkdir(parents=True)
        shutil.copy(ROOT / "server" / "server.py", cls.dir / "server.py")
        shutil.copy(ROOT / "shared" / "admin-page.html", cls.dir / "admin-page.html")
        shutil.copy(ROOT / "shared" / "devices-page.html", cls.dir / "devices-page.html")
        shutil.copy(ROOT / "shared" / "login.html", cls.dir / "login.html")
        shutil.copytree(ROOT / "shared" / "partials", cls.dir / "partials")
        shutil.copy(ROOT / "shared" / "admin-messages.json", cls.dir / "admin-messages.json")
        shutil.copy(ROOT / "shared" / "devices-messages.json", cls.dir / "devices-messages.json")
        (cls.dir / "questions.json").write_text(
            json.dumps({"questions": [], "subjects": [], "meta": {}}, ensure_ascii=False),
            encoding="utf-8",
        )

        spec = importlib.util.spec_from_file_location("contract_server", cls.dir / "server.py")
        cls.server_module = importlib.util.module_from_spec(spec)
        sys.modules["contract_server"] = cls.server_module
        spec.loader.exec_module(cls.server_module)
        cls.server_module._init_admin_auth()

        cls.httpd = ThreadingHTTPServer(("127.0.0.1", 0), cls.server_module.H)
        cls.port = cls.httpd.server_address[1]
        cls.thread = threading.Thread(target=cls.httpd.serve_forever, daemon=True)
        cls.thread.start()

        # 默认密码是只读模式；测试先用 admin 登录并改密，再执行管理写操作。
        cls.opener = urllib.request.build_opener(
            urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))

        def login(password):
            data = urllib.parse.urlencode({"password": password}).encode()
            cls.opener.open(urllib.request.Request(
                f"http://127.0.0.1:{cls.port}/login",
                data=data, method="POST"), timeout=5).read()

        login("admin")
        cls.opener.open(urllib.request.Request(
            f"http://127.0.0.1:{cls.port}/api/admin/password",
            data=json.dumps({"current": "admin", "new_password": "test-password",
                             "confirm": "test-password"}).encode(),
            headers={"Content-Type": "application/json"},
            method="POST"), timeout=5).read()
        login("test-password")

    @classmethod
    def tearDownClass(cls):
        cls.httpd.shutdown()
        cls.httpd.server_close()
        shutil.rmtree(cls.dir, ignore_errors=True)

    def request(self, method, path, body=None, headers=None):
        data = None if body is None else json.dumps(body, ensure_ascii=False).encode("utf-8")
        merged = {"Content-Type": "application/json"}
        if headers:
            merged.update(headers)
        req = urllib.request.Request(
            f"http://127.0.0.1:{self.port}{path}",
            data=data,
            headers=merged,
            method=method,
        )
        try:
            with self.opener.open(req, timeout=5) as resp:
                return resp.status, json.loads(resp.read() or b"{}")
        except urllib.error.HTTPError as exc:
            return exc.code, json.loads(exc.read() or b"{}")

    def request_form(self, path, form):
        data = urllib.parse.urlencode(form).encode()
        req = urllib.request.Request(
            f"http://127.0.0.1:{self.port}{path}",
            data=data,
            headers={"Content-Type": "application/x-www-form-urlencoded"},
            method="POST",
        )
        try:
            with self.opener.open(req, timeout=10) as resp:
                return resp.status, json.loads(resp.read() or b"{}")
        except urllib.error.HTTPError as exc:
            return exc.code, json.loads(exc.read() or b"{}")

    def test_bootstrap_shape(self):
        status, body = self.request("GET", "/api/admin/bootstrap")
        self.assertEqual(status, 200)
        for key in ("ok", "mode", "title", "version", "path", "bank", "meta", "features"):
            self.assertIn(key, body)
        self.assertIsInstance(body["bank"], dict)
        self.assertIsInstance(body["version"], str)
        self.assertIsInstance(body["features"], dict)
        self.assertIsInstance(body["features"]["restore"], bool)

    def test_subjects_shape_and_count(self):
        status, body = self.request(
            "POST", "/api/subjects",
            {"action": "add", "subject": {"name": "物理", "prefix": "physics"}},
        )
        self.assertEqual(status, 200)
        self.assertIn("result", body)
        self.assertEqual(body["result"]["name"], "物理")

        status, body = self.request("GET", "/api/subjects")
        self.assertEqual(status, 200)
        subject = next(s for s in body["subjects"] if s["name"] == "物理")
        self.assertIsInstance(subject["count"], int)

    def test_subject_result_shape(self):
        self.request(
            "POST", "/api/subjects",
            {"action": "add", "subject": {"name": "英语", "prefix": "english"}},
        )
        status, body = self.request(
            "POST", "/api/subjects",
            {"action": "delete", "name": "英语"},
        )
        self.assertEqual(status, 200)
        self.assertEqual(body["result"], {"name": "英语", "deleted": True})

    def test_save_malformed_payload_returns_400(self):
        """畸形载荷（空对象/非对象）必须是 400 JSON，而不是断连。"""
        for payload in ({"question": {}}, {}, {"question": "x"}):
            status, body = self.request("POST", "/api/questions/save", payload)
            self.assertEqual(status, 400, body)
            self.assert_error_shape(body)


    def test_save_delete_shape(self):
        status, body = self.request(
            "POST", "/api/questions/save",
            {
                "question": {
                    "subject": "数学", "grade": 5, "type": "choice",
                    "stem": "契约测试题", "options": ["1", "2"], "answer": "2",
                },
                "old_id": "",
            },
        )
        self.assertEqual(status, 200)
        self.assertIn("question", body)
        self.assertTrue(body["question"]["id"].startswith("math_g5_q"))
        qid = body["question"]["id"]

        status, body = self.request("POST", "/api/questions/delete", {"ids": [qid]})
        self.assertEqual(status, 200)
        self.assertIsInstance(body["deleted"], int)

    def test_import_shape(self):
        status, body = self.request(
            "POST", "/api/import?type=json",
            {
                "questions": [
                    {"subject": "数学", "grade": 5, "stem": "导入契约题",
                     "type": "choice", "options": ["1", "2"], "answer": "2"},
                    "bad-row",
                ]
            },
        )
        self.assertEqual(status, 200)
        for key in ("ok", "added", "updated", "skipped_dup", "count", "skipped_blank_rows"):
            self.assertIn(key, body)
        for key in ("added", "updated", "skipped_dup", "count", "skipped_blank_rows"):
            self.assertIsInstance(body[key], int)
        self.assertGreaterEqual(body["skipped_blank_rows"], 1)

    # ==================== 待复核（D-42） ====================

    def _save_question(self, qid, stem):
        return self.request("POST", "/api/questions/save", {
            "question": {
                "id": qid, "subject": "物理", "grade": 7, "type": "choice",
                "stem": stem, "options": ["甲", "乙"], "answer": "甲",
            },
            "old_id": "",
        })

    def test_question_review_flow(self):
        """待复核：标记 → 保存不清标记 → 复核完成 → 默认/排除取题。"""
        for i in (1, 2):
            status, body = self._save_question("reviewtest_q%d" % i, "待复核测试题 %d" % i)
            self.assertEqual(status, 200, body)

        # 标记第 1 题
        status, body = self.request("POST", "/api/question-review", {
            "question_id": "reviewtest_q1", "child_id": "t1", "pending": True})
        self.assertEqual(status, 200, body)
        self.assertTrue(body["pending"])

        # 撤销：只清 pending，不写 review_done_at（撤销 != 复核完成）
        status, body = self.request("POST", "/api/question-review", {
            "question_id": "reviewtest_q1", "pending": False})
        self.assertEqual(status, 200, body)
        self.assertFalse(body["pending"])
        status, body = self.request("GET", "/api/questions")
        q1 = next(q for q in body["data"]["questions"] if q["id"] == "reviewtest_q1")
        self.assertFalse(q1["review_pending"])
        self.assertIsNone(q1.get("review_done_at"))
        # 重新标记，继续后面的用例
        status, body = self.request("POST", "/api/question-review", {
            "question_id": "reviewtest_q1", "child_id": "t1", "pending": True})
        self.assertEqual(status, 200, body)

        status, body = self.request("GET", "/api/questions")
        q1 = next(q for q in body["data"]["questions"] if q["id"] == "reviewtest_q1")
        self.assertTrue(q1["review_pending"])
        self.assertEqual(q1["review_flag_by"], "t1")
        self.assertIsInstance(q1["review_flag_at"], int)

        # 模拟表单编辑：payload 不带复核字段，标记不能被清掉
        status, body = self.request("POST", "/api/questions/save", {
            "question": {
                "id": "reviewtest_q1", "subject": "物理", "grade": 7, "type": "choice",
                "stem": "待复核测试题 1（改）", "options": ["甲", "乙"], "answer": "甲",
            },
            "old_id": "reviewtest_q1",
        })
        self.assertEqual(status, 200, body)
        self.assertTrue(body["question"]["review_pending"])

        # 旧客户端：不带 exclude_pending，仍能取到待复核题
        status, body = self.request(
            "GET", "/api/next?child_id=t1&count=2&grade=7&subjects=%E7%89%A9%E7%90%86")
        self.assertEqual(status, 200, body)
        ids = [q["id"] for q in body["questions"]]
        self.assertIn("reviewtest_q1", ids)
        self.assertFalse(body.get("pending_fallback", False))

        # 新客户端排除待复核：count=1 时只剩另一题
        status, body = self.request(
            "GET", "/api/next?child_id=t1&count=1&grade=7&subjects=%E7%89%A9%E7%90%86&exclude_pending=1")
        self.assertEqual(status, 200, body)
        self.assertEqual([q["id"] for q in body["questions"]], ["reviewtest_q2"])
        self.assertFalse(body.get("pending_fallback", False))

        # 排除后不够一轮：回退为包含，并给出 pending_fallback
        status, body = self.request(
            "GET", "/api/next?child_id=t1&count=2&grade=7&subjects=%E7%89%A9%E7%90%86&exclude_pending=1")
        self.assertEqual(status, 200, body)
        self.assertTrue(body.get("pending_fallback", False))
        self.assertEqual(len(body["questions"]), 2)

        # 可用性统计同样支持排除
        status, body = self.request(
            "GET", "/api/availability?grade=7&subjects=%E7%89%A9%E7%90%86&exclude_pending=1")
        self.assertEqual(status, 200, body)
        physics = next(s for s in body["subjects"] if s["subject"] == "物理")
        self.assertEqual(physics["any"], 1)

        # 复核完成：清除标记并记录时间
        status, body = self.request("POST", "/api/questions/review-done",
                                    {"id": "reviewtest_q1"})
        self.assertEqual(status, 200, body)
        self.assertEqual(body["updated"], 1)

        status, body = self.request("GET", "/api/questions")
        q1 = next(q for q in body["data"]["questions"] if q["id"] == "reviewtest_q1")
        self.assertFalse(q1["review_pending"])
        self.assertIsInstance(q1["review_done_at"], int)

        # 再复核一次不应重复计数
        status, body = self.request("POST", "/api/questions/review-done",
                                    {"id": "reviewtest_q1"})
        self.assertEqual(status, 200, body)
        self.assertEqual(body["updated"], 0)

        # 不存在的题：404 + 统一错误结构
        status, body = self.request("POST", "/api/question-review",
                                    {"question_id": "no_such_q", "pending": True})
        self.assertEqual(status, 404)
        self.assert_error_shape(body)


    def assert_error_shape(self, body):
        for key in ("ok", "code", "field", "error"):
            self.assertIn(key, body)
        self.assertIs(body["ok"], False)
        self.assertIsInstance(body["code"], str)
        self.assertIsInstance(body["field"], str)
        self.assertIsInstance(body["error"], str)


    def test_tv_error_stays_legacy(self):
        status, body = self.request("GET", "/api/availability?grade=bad")
        self.assertEqual(status, 400)
        self.assertIn("error", body)
        self.assertNotIn("ok", body)
        self.assertNotIn("code", body)
        self.assertNotIn("field", body)

    def test_subject_error_code(self):
        status, body = self.request(
            "POST", "/api/subjects",
            {"action": "add", "subject": {"name": "", "prefix": ""}},
        )
        self.assertEqual(status, 400)
        self.assert_error_shape(body)
        self.assertEqual(body["code"], "SUBJECT_NAME_REQUIRED")

    def test_error_shape_404(self):
        status, body = self.request("GET", "/api/does-not-exist")
        self.assertEqual(status, 404)
        self.assert_error_shape(body)

    def test_error_shape_save(self):
        status, body = self.request(
            "POST", "/api/questions/save",
            {"question": {"subject": "数学", "grade": 0, "stem": "x",
                          "type": "choice", "options": ["1"], "answer": "1"}},
        )
        self.assertEqual(status, 400)
        self.assert_error_shape(body)

    def test_error_shape_import(self):
        status, body = self.request("POST", "/api/import?type=json", {"bad": True})
        self.assertEqual(status, 400)
        self.assert_error_shape(body)

    def test_legacy_import_endpoint_removed(self):
        status, body = self.request("POST", "/api/import.json", {"questions": []})
        self.assertEqual(status, 404)
        self.assert_error_shape(body)

    def test_java_routes_are_present(self):
        source = (ROOT / "app" / "src" / "main" / "java" / "com" / "kidslock" / "app"
                  / "WebRemoteServer.java").read_text(encoding="utf-8")
        for path in (
            "/api/admin/bootstrap", "/api/questions", "/api/questions/save",
            "/api/questions/delete", "/api/subjects", "/api/import",
            "/api/export.json", "/api/restore", "/api/reset", "/api/mastery/reset",
            "/settings", "/toggle-mode",
        ):
            self.assertIn('"' + path + '"', source, path)
        self.assertIn("skipped_blank_rows", source)

    def test_admin_error_catalog_covers_literal_keys(self):
        source = (ROOT / "server" / "server.py").read_text(encoding="utf-8")
        codes = set(re.findall(r'admin_msg\("errors", "([A-Z_]+)"', source))
        self.assertTrue(codes)
        messages = json.loads((ROOT / "shared" / "admin-messages.json").read_text(encoding="utf-8"))
        missing = sorted(code for code in codes if code not in messages["errors"])
        self.assertEqual(missing, [])
        for code in codes:
            self.assertNotEqual(messages["errors"][code], code)

    def test_devices_status_catalog_is_complete(self):
        source = (ROOT / "server" / "server.py").read_text(encoding="utf-8")
        codes = set(re.findall(r'devices_msg\("status", "([A-Z_]+)"\)', source))
        self.assertTrue(codes)
        messages = json.loads((ROOT / "shared" / "devices-messages.json").read_text(encoding="utf-8"))
        missing = sorted(code for code in codes if code not in messages["status"])
        self.assertEqual(missing, [])
        for code in codes:
            self.assertNotEqual(messages["status"][code], code)

    def test_exception_details_are_not_leaked(self):
        """R-26 补充说明：把异常对象塞进 detail 时，消息里不能出现原始异常/路径。"""
        module = self.server_module
        secret = "/srv/secret/kidslock/questions.json"

        text = module.admin_msg("errors", "SAVE_FAILED", detail=ValueError(secret))
        self.assertNotIn(secret, text)
        self.assertNotIn("ValueError", text)
        self.assertTrue(text)

        text = module.devices_msg("errors", "REFRESH_FAILED", detail=OSError(secret))
        self.assertNotIn(secret, text)
        self.assertNotIn("OSError", text)

        # 业务异常在构造时就会走脱敏
        err = module.DeviceError("REFRESH_FAILED", detail=ValueError(secret))
        self.assertNotIn(secret, str(err))
        err = module.AdminError("IMPORT_JSON_PARSE_FAILED", "", detail=ValueError(secret))
        self.assertNotIn(secret, str(err))

    def test_unknown_device_status_falls_back_to_chinese(self):
        self.assertEqual(self.server_module.devices_msg("status", "SOME_NEW_CODE"), "未知状态")

    def test_heartbeat_payload_error_is_localized(self):
        status, body = self.request("POST", "/api/device/heartbeat", [])
        self.assertEqual(status, 400)
        self.assertEqual(body["code"], "PAYLOAD_INVALID")
        self.assertIn("心跳", body["error"])

    def test_heartbeat_playing_ui_fallback_passthrough(self):
        """心跳的 uiFallback 必须透传到设备记录（卡片据此显示「界面识别」）。"""
        status, _ = self.request("POST", "/api/device/heartbeat", {
            "device_id": "playing_tv", "child_id": "playing_child",
            "playing": {"active": True, "title": "第1季 收官特辑", "artist": "",
                        "package": "tv.emby.embyatv", "uiFallback": True},
        })
        self.assertEqual(status, 200)
        status, body = self.request("GET", "/api/devices")
        device = next(d for d in body["devices"] if d["device_id"] == "playing_tv")
        self.assertEqual(device["playing"]["title"], "第1季 收官特辑")
        self.assertIs(device["playing"]["uiFallback"], True)


    def test_update_list_skips_missing_files(self):
        """索引里残留、但文件已不存在的条目不应出现在升级列表里。"""
        module = self.server_module
        os.makedirs(module.UPDATES_DIR, exist_ok=True)
        ghost = "f" * 64
        module._save_updates_index([{"sha256": ghost, "original_name": "ghost.apk",
                                     "size": 1, "uploaded_at": 1}])
        status, body = self.request("GET", "/api/device-updates")
        self.assertEqual(status, 200)
        names = [f.get("original_name") for f in body["files"]]
        self.assertNotIn("ghost.apk", names)


    def test_device_status_labels_are_localized(self):
        status, _ = self.request("POST", "/api/device/heartbeat", {
            "device_id": "contract_tv", "child_id": "contract_child", "web_enabled": False,
        })
        self.assertEqual(status, 200)
        status, body = self.request("GET", "/api/devices")
        self.assertEqual(status, 200)
        device = next(d for d in body["devices"] if d["device_id"] == "contract_tv")
        for key in ("app_label", "device_label", "web_status"):
            text = device[key]
            self.assertTrue(text, key)
            self.assertIsNone(re.fullmatch(r"[A-Z_]+", text), text)

    def test_devices_payload_reports_version(self):
        """设备页标题要显示服务端版本，接口必须带 version 且与 bootstrap 同源。"""
        status, body = self.request("GET", "/api/devices")
        self.assertEqual(status, 200)
        self.assertIsInstance(body.get("version"), str)
        self.assertTrue(body["version"])

        status, bootstrap = self.request("GET", "/api/admin/bootstrap")
        self.assertEqual(status, 200)
        self.assertEqual(body["version"], bootstrap["version"])

    def test_device_rename_and_clear(self):
        """设备重命名：自定义名 / 留空恢复 / 超长拒绝。"""
        module = self.server_module
        module.record_heartbeat({
            "device_id": "rename-test-device",
            "key": "rename-test-device",
            "model": "RENAME-BOX",
            "has_heartbeat": True,
        }, "10.0.0.9")

        status, body = self.request(
            "POST", "/api/devices/rename",
            {"key": "rename-test-device", "name": "  客厅电视  "})
        self.assertEqual(status, 200)
        self.assertEqual(body.get("display_name"), "客厅电视")

        with module.DEVICES_LOCK:
            rec = module.DEVICES["rename-test-device"]
            self.assertEqual(rec.get("display_name"), "客厅电视")
        view = module._device_view(rec, module._now_ms())
        self.assertEqual(view["display_name"], "客厅电视")
        self.assertEqual(view["model"], "RENAME-BOX")

        # 纯空格 = 留空 = 恢复原始命名
        status, body = self.request(
            "POST", "/api/devices/rename",
            {"key": "rename-test-device", "name": "   "})
        self.assertEqual(status, 200)
        self.assertEqual(body.get("display_name"), "")

        # 超长拒绝
        status, body = self.request(
            "POST", "/api/devices/rename",
            {"key": "rename-test-device", "name": "x" * 41})
        self.assertEqual(status, 400)
        self.assertEqual(body.get("code"), "DEVICE_NAME_TOO_LONG")

    def test_device_delete_removes_record(self):
        """删除设备：记录消失；重复删除返回 DEVICE_NOT_FOUND。"""
        module = self.server_module
        with module.DEVICES_LOCK:
            module.DEVICES["delete-test-device"] = {
                "key": "delete-test-device", "model": "DEL-BOX",
                "has_heartbeat": True, "ip": "10.0.0.11",
            }

        status, body = self.request(
            "POST", "/api/devices/delete", {"key": "delete-test-device"})
        self.assertEqual(status, 200)
        self.assertTrue(body.get("ok"))
        with module.DEVICES_LOCK:
            self.assertNotIn("delete-test-device", module.DEVICES)

        status, body = self.request(
            "POST", "/api/devices/delete", {"key": "delete-test-device"})
        self.assertEqual(status, 400)
        self.assertEqual(body.get("code"), "DEVICE_NOT_FOUND")

    def test_device_merge_keeps_target(self):
        """合并设备：来源被删除、目标保留；同 key 合并被拒绝。"""
        module = self.server_module
        with module.DEVICES_LOCK:
            module.DEVICES["merge-src"] = {
                "key": "merge-src", "model": "SRC", "has_heartbeat": True, "ip": "10.0.0.21",
            }
            module.DEVICES["merge-dst"] = {
                "key": "merge-dst", "model": "DST", "has_heartbeat": True, "ip": "10.0.0.22",
            }

        status, body = self.request(
            "POST", "/api/devices/merge",
            {"source_key": "merge-src", "target_key": "merge-dst"})
        self.assertEqual(status, 200)
        self.assertTrue(body.get("ok"))
        with module.DEVICES_LOCK:
            self.assertNotIn("merge-src", module.DEVICES)
            self.assertIn("merge-dst", module.DEVICES)
            self.assertEqual(module.DEVICES["merge-dst"].get("model"), "DST")

        status, body = self.request(
            "POST", "/api/devices/merge",
            {"source_key": "merge-dst", "target_key": "merge-dst"})
        self.assertEqual(status, 400)
        self.assertEqual(body.get("code"), "MERGE_KEYS_INVALID")

    def test_device_port_validation(self):
        """端口设置：合法端口写入；越界/非数字被拒；GET 返回 405。"""
        module = self.server_module
        with module.DEVICES_LOCK:
            module.DEVICES["port-test-device"] = {
                "key": "port-test-device", "ip": "10.0.0.31",
                "has_heartbeat": False, "web_port": 0,
            }

        status, body = self.request(
            "POST", "/api/devices/port", {"key": "port-test-device", "port": 8081})
        self.assertEqual(status, 200)
        with module.DEVICES_LOCK:
            self.assertEqual(int(module.DEVICES["port-test-device"].get("manual_port") or 0), 8081)

        for bad in (80, 70000, "abc"):
            status, body = self.request(
                "POST", "/api/devices/port", {"key": "port-test-device", "port": bad})
            self.assertEqual(status, 400, bad)
            self.assertEqual(body.get("code"), "PORT_INVALID", bad)

        status, body = self.request(
            "POST", "/api/devices/port", {"key": "missing-device", "port": 8081})
        self.assertEqual(status, 400)
        self.assertEqual(body.get("code"), "DEVICE_NOT_FOUND")

        status, body = self.request("GET", "/api/devices/port")
        self.assertEqual(status, 405)

    def raw_request(self, method, path):
        """直接发原始请求，用于检查 HEAD / 405 这类非 JSON 响应。"""
        import http.client as http_client
        conn = http_client.HTTPConnection("127.0.0.1", self.port, timeout=5)
        try:
            conn.request(method, path)
            resp = conn.getresponse()
            body = resp.read()
            return resp.status, dict(resp.getheaders()), body
        finally:
            conn.close()

    def test_host_header_split_supports_ipv6(self):
        """R-09：Host 解析支持 IPv6 方括号；无端口时回退到本机端口。"""
        module = self.server_module
        cases = [
            ("[::1]:8089", 8000, ("::1", 8089)),
            ("[::1]", 8000, ("::1", 8000)),
            ("Example.COM:8089", 80, ("example.com", 8089)),
            ("example.com", 8089, ("example.com", 8089)),
            ("[::1", 8000, (None, None)),
            ("", 8000, (None, None)),
            ("host:abc", 8000, (None, None)),
        ]
        for raw, server_port, expected in cases:
            self.assertEqual(module._split_host_port(raw, server_port), expected, raw)

    def test_server_supports_head_without_body(self):
        """R-08：HEAD 返回与 GET 相同的头，但不带响应体。"""
        status, headers, body = self.raw_request("HEAD", "/login")
        self.assertEqual(status, 200)
        self.assertEqual(body, b"")
        self.assertTrue(headers.get("Content-Length"))

    def test_unsupported_methods_return_405(self):
        """R-08：未实现的方法返回 405 + Allow，而不是 501。"""
        status, headers, body = self.raw_request("DELETE", "/api/questions")
        self.assertEqual(status, 405)
        self.assertEqual(headers.get("Allow"), "GET, HEAD, POST, OPTIONS")
        self.assertIn(b"METHOD_NOT_ALLOWED", body)

        status, headers, body = self.raw_request("OPTIONS", "/api/questions")
        self.assertEqual(status, 204)
        self.assertEqual(headers.get("Allow"), "GET, HEAD, POST, OPTIONS")

    def test_device_refresh_is_queued_and_maps_status(self):
        """R-12：refresh 通过前置校验后立即 202；IP 不在白名单时 403。"""
        module = self.server_module
        with module.DEVICES_LOCK:
            module.DEVICES["refresh-queued-device"] = {
                "key": "refresh-queued-device", "ip": "10.0.0.51",
                "has_heartbeat": True, "web_enabled": True,
                "web_listening": True, "web_refresh_token": "token-x",
            }

        status, body = self.request(
            "POST", "/api/devices/refresh", {"key": "refresh-queued-device"})
        self.assertEqual(status, 202)
        self.assertTrue(body.get("ok"))
        self.assertTrue(body.get("queued"))

        with module.DEVICES_LOCK:
            module.DEVICES["refresh-denied-device"] = {
                "key": "refresh-denied-device", "ip": "8.8.8.8",
                "has_heartbeat": True, "web_enabled": True,
                "web_listening": True, "web_refresh_token": "token-y",
            }
        status, body = self.request(
            "POST", "/api/devices/refresh", {"key": "refresh-denied-device"})
        self.assertEqual(status, 403)
        self.assertEqual(body.get("code"), "REFRESH_IP_DENIED")

    def test_device_refresh_rejects_unavailable(self):
        """刷新：设备不存在 / Web 未开启时返回明确错误，不做无意义外呼。"""
        module = self.server_module
        with module.DEVICES_LOCK:
            module.DEVICES["refresh-test-device"] = {
                "key": "refresh-test-device", "ip": "10.0.0.41",
                "has_heartbeat": True, "web_enabled": False,
            }

        status, body = self.request(
            "POST", "/api/devices/refresh", {"key": "refresh-test-device"})
        self.assertEqual(status, 400)
        self.assertEqual(body.get("code"), "REFRESH_WEB_OFF")

        status, body = self.request(
            "POST", "/api/devices/refresh", {"key": "missing-device"})
        self.assertEqual(status, 400)
        self.assertEqual(body.get("code"), "DEVICE_NOT_FOUND")

    def test_next_count_is_capped(self):
        """R-03：/api/next 的 count 不能无上限，超大值必须被 clamp 后正常返回。"""
        module = self.server_module
        self.assertTrue(hasattr(module, "MAX_NEXT_COUNT"))
        self.assertGreater(module.MAX_NEXT_COUNT, 0)

        status, body = self.request(
            "GET", "/api/next?count=100000&grade=5&child_id=cap-test")
        self.assertEqual(status, 200)
        questions = body.get("questions")
        self.assertIsInstance(questions, list)
        self.assertLessEqual(len(questions), module.MAX_NEXT_COUNT)

    def test_error_fallback_is_localized(self):
        """P-29：错误响应缺 error 时，回退文案必须是中文，不能露出英文 code。"""
        module = self.server_module
        codes = ("UNAUTHORIZED", "NOT_FOUND", "FEATURE_UNAVAILABLE", "SUBJECT_ERROR",
                 "MASTERY_ERROR", "IMPORT_FAILED", "STATIC_ERROR", "API_ERROR",
                 "METHOD_NOT_ALLOWED", "GENERIC_ERROR")
        for code in codes:
            text = module.localized_error(code)
            self.assertTrue(text, code)
            self.assertNotIn("{", text, code)
            self.assertRegex(text, r"[\u4e00-\u9fff]", code)
            self.assertNotEqual(text, code, code)

    def test_question_type_aliases(self):
        """题型别名归一：只认选择题与判断题。"""
        module = self.server_module
        for value in ("choice", "选择题", "选择", "单选", "单选题", " Choice "):
            self.assertEqual(module.normalize_question_type(value), "choice", value)
        for value in ("bool", "judge", "判断题", "判断", "对错", " BOOL "):
            self.assertEqual(module.normalize_question_type(value), "bool", value)
        for value in ("填空", "多选", "essay", "", None):
            self.assertEqual(module.normalize_question_type(value), "", repr(value))

    def test_import_skips_invalid_rows(self):
        """N-16：导入要逐条校验，不合规的跳过并计数，不能造假学科。"""
        module = self.server_module
        raw = (
            '{"questions": ['
            '{"subject": "数学", "grade": 5, "type": "choice", "stem": "合法题",'
            ' "options": ["1", "2"], "answer": "2"},'
            '{"subject": "", "grade": 5, "type": "choice", "stem": "空学科",'
            ' "options": ["1", "2"], "answer": "2"},'
            '{"subject": "数学", "grade": 5, "type": "choice", "stem": "答案不在选项",'
            ' "options": ["1", "2"], "answer": "9"},'
            '{"subject": "数学", "grade": 0, "type": "choice", "stem": "年级非法",'
            ' "options": ["1", "2"], "answer": "2"}'
            ']}'
        ).encode("utf-8")
        questions, _meta, _subjects, _blank, skipped_type = module.parse_json_to_questions(raw)
        self.assertEqual(skipped_type, 0)
        self.assertEqual(len(questions), 4)  # 解析层不校验，合并层才校验
        invalid = [q for q in questions if module._question_issues(q)]
        self.assertEqual(len(invalid), 3, [q["stem"] for q in invalid])

    def test_import_skips_unsupported_type(self):
        """导入时跳过不支持题型，并在结果里回报数量。"""
        module = self.server_module
        raw = (
            '{"questions": ['
            '{"subject": "数学", "grade": 5, "type": "选择题", "stem": "A",'
            ' "options": ["1", "2"], "answer": "2"},'
            '{"subject": "数学", "grade": 5, "type": "判断", "stem": "B",'
            ' "options": ["正确", "错误"], "answer": "正确"},'
            '{"subject": "数学", "grade": 5, "type": "填空", "stem": "C",'
            ' "answer": "x"},'
            '{"subject": "数学", "grade": 5, "stem": "无题型 D",'
            ' "options": ["1", "2"], "answer": "2"}'
            ']}'
        ).encode("utf-8")
        questions, _meta, _subjects, _blank, skipped_type = module.parse_json_to_questions(raw)
        self.assertEqual(len(questions), 2)
        self.assertEqual(skipped_type, 2)
        self.assertEqual([q["type"] for q in questions], ["choice", "bool"])

    def test_save_rejects_unsupported_type(self):
        """单题保存必须拒绝白名单外的题型。"""
        status, body = self.request(
            "POST", "/api/questions/save",
            {
                "question": {
                    "subject": "数学", "grade": 5, "type": "填空",
                    "stem": "契约测试题型拒绝", "answer": "x",
                },
                "old_id": "",
            })
        self.assertEqual(status, 400)
        self.assertEqual(body.get("code"), "TYPE_UNSUPPORTED")

    def test_device_view_exposes_full_screen_intent(self):
        """②：心跳里的全屏通知权限要透出到权限字典，缺字段时为 None（未知）。"""
        module = self.server_module
        now = module._now_ms()
        base = {"has_heartbeat": True, "last_seen": now - 1000, "permissions_reported": True}

        view = module._device_view(dict(base, full_screen_intent_allowed=True), now)
        self.assertIs(view["permissions"]["full_screen_intent"], True)

        view = module._device_view(dict(base, full_screen_intent_allowed=False), now)
        self.assertIs(view["permissions"]["full_screen_intent"], False)

        view = module._device_view(dict(base), now)
        self.assertIsNone(view["permissions"]["full_screen_intent"])

    def test_offline_device_reports_stale_service(self):
        """⑤：App 心跳过期时，后台服务状态必须降级为 STALE，不能继续显示运行中。"""
        module = self.server_module
        now = module._now_ms()
        stale_rec = {
            "has_heartbeat": True,
            "last_seen": now - module.HEARTBEAT_TIMEOUT_MS - 60_000,
            "last_fetch": 0,
            "service_state": "RUNNING",
            "service_heartbeat_at": now - module.HEARTBEAT_TIMEOUT_MS - 60_000,
            "last_ping_ok": False,
        }
        view = module._device_view(stale_rec, now)
        self.assertEqual(view["service_state"], "STALE")
        self.assertEqual(view["service_state_raw"], "RUNNING")

        fresh_rec = dict(stale_rec, last_seen=now - 1000)
        fresh_view = module._device_view(fresh_rec, now)
        self.assertEqual(fresh_view["service_state"], "RUNNING")

    def test_admin_page_texts_are_localized(self):
        status, body = self.request("GET", "/api/admin/bootstrap")
        self.assertEqual(status, 200)
        self.assertEqual(body["title"], "在线题库 · 编辑器")
        self.assertIn("题库", body["subtitle"])

    # ---------- 复审回归：P-01 / P-12 / P-16 ----------

    def test_probe_loop_clears_wake_flag(self):
        """P-01：PROBE_WAKE 被 set() 过之后必须 clear()，否则探测线程退化为死循环。"""
        source = (ROOT / "server" / "server.py").read_text(encoding="utf-8")
        start = source.index("def _probe_loop()")
        end = source.index("def start_probe_thread()")
        body = source[start:end]
        self.assertIn("PROBE_WAKE.clear()", body)
        self.assertLess(body.index("PROBE_WAKE.clear()"), body.index("PROBE_WAKE.wait(PROBE_INTERVAL_SEC)"))

    def test_probe_loop_logs_failure_instead_of_swallowing(self):
        """P-25：探测异常必须输出日志，不能静默 pass。"""
        source = (ROOT / "server" / "server.py").read_text(encoding="utf-8")
        start = source.index("def _probe_loop()")
        end = source.index("def start_probe_thread()")
        body = source[start:end]
        self.assertNotIn("except Exception:\n            pass", body)
        self.assertIn('devices_msg("logs", "PROBE_FAILED"', body)

    def test_save_validation_returns_specific_code(self):
        """P-16：单题校验失败时 code 与 error 必须指向同一个原因。"""
        status, body = self.request(
            "POST", "/api/questions/save",
            {"question": {"subject": "数学", "grade": 5, "type": "choice",
                          "stem": "", "options": ["1", "2"], "answer": "2"}},
        )
        self.assertEqual(status, 400)
        self.assertEqual(body["code"], "STEM_REQUIRED")
        self.assertEqual(body["field"], "stem")
        self.assertEqual(body["error"], "题目不能为空")

    def test_message_placeholders_are_filled(self):
        """P-12：带占位符的文案，Python 与 Java 调用点都必须传参。"""
        messages = json.loads(
            (ROOT / "shared" / "admin-messages.json").read_text(encoding="utf-8"))["errors"]
        with_params = {k for k, v in messages.items() if "{" in v}

        py_source = (ROOT / "server" / "server.py").read_text(encoding="utf-8")
        for code in re.findall(r'admin_msg\("errors", "([A-Z_]+)"\)', py_source):
            self.assertNotIn(code, with_params, f"admin_msg 缺参数：{code}")

        java_source = (
            ROOT / "app" / "src" / "main" / "java" / "com" / "kidslock" / "app"
            / "WebRemoteServer.java").read_text(encoding="utf-8")
        three_arg = re.findall(
            r'new ApiException\(\s*\d+\s*,\s*"([A-Z_]+)"\s*,\s*"[a-z_]*"\s*\)', java_source)
        for code in three_arg:
            self.assertNotIn(code, with_params, f"ApiException 缺参数：{code}")

    # ---------- 复审第二批：P-05 / P-17 / P-24 ----------

    def test_paths_are_not_absolute(self):
        """P-17：接口只返回文件名，不泄露服务器绝对路径。"""
        for path in ("/api/admin/bootstrap", "/api/questions", "/api/mastery"):
            status, body = self.request("GET", path)
            self.assertEqual(status, 200, path)
            value = body.get("path") or ""
            self.assertTrue(value, path)
            self.assertNotIn("/", value, f"{path} 仍返回绝对路径：{value}")
            self.assertNotIn("\\", value, f"{path} 仍返回绝对路径：{value}")

    def test_submit_ignores_bad_results(self):
        """P-24：results/child_id 异常不得 500，也不得写入脏键。"""
        cases = [
            {"child_id": "t_bad_results", "results": "not-json"},
            {"child_id": "t_bad_results", "results": '{"a":1}'},
            {"child_id": "t_bad_results",
             "results": json.dumps([1, "x", None, {"knowledge": "k1", "correct": True}],
                                   ensure_ascii=False)},
            {"child_id": "", "results": json.dumps([{"knowledge": "k2", "correct": True}],
                                                   ensure_ascii=False)},
            {"child_id": "t_bad_results", "results": json.dumps([{"knowledge": "", "correct": True}],
                                                                ensure_ascii=False)},
        ]
        for payload in cases:
            status, body = self.request_form("/api/submit", payload)
            self.assertEqual(status, 200, payload)
            self.assertIs(body.get("ok"), True, payload)

        status, body = self.request("GET", "/api/mastery")
        self.assertEqual(status, 200)
        self.assertNotIn("", body["mastery"], "空 child_id 被写进 mastery")
        self.assertIn("t_bad_results", body["mastery"])
        self.assertNotIn("", body["mastery"]["t_bad_results"], "空 knowledge 被写进 mastery")
        self.assertIn("k1", body["mastery"]["t_bad_results"])

    def test_mastery_concurrent_access(self):
        """P-05：并发提交与读取掌握度不得抛异常或丢数据。"""
        errors = []

        def worker(idx):
            for _ in range(4):
                status, _body = self.request_form("/api/submit", {
                    "child_id": "t_conc",
                    "results": json.dumps([{"knowledge": "k%d" % idx, "correct": True}],
                                          ensure_ascii=False),
                })
                if status != 200:
                    errors.append(("submit", status))

        def reader():
            for _ in range(12):
                status, _body = self.request("GET", "/api/mastery")
                if status != 200:
                    errors.append(("read", status))

        threads = [threading.Thread(target=worker, args=(i,)) for i in range(4)]
        threads.append(threading.Thread(target=reader))
        for t in threads:
            t.start()
        for t in threads:
            t.join(timeout=30)

        self.assertEqual(errors, [])
        status, body = self.request("GET", "/api/mastery")
        self.assertEqual(status, 200)
        self.assertIn("t_conc", body["mastery"])
        for idx in range(4):
            self.assertIn("k%d" % idx, body["mastery"]["t_conc"])

    def test_bank_mutations_are_atomic(self):
        """P-06：并发新增学科不得丢更新（读改写必须在同一临界区）。"""
        errors = []

        def worker(idx):
            for j in range(3):
                status, _body = self.request("POST", "/api/subjects", {
                    "action": "add",
                    "subject": {"name": "并发学科%d_%d" % (idx, j),
                                "prefix": "conc%d_%d" % (idx, j)},
                })
                if status != 200:
                    errors.append((idx, j, status))

        threads = [threading.Thread(target=worker, args=(i,)) for i in range(4)]
        for t in threads:
            t.start()
        for t in threads:
            t.join(timeout=30)

        self.assertEqual(errors, [])
        status, body = self.request("GET", "/api/subjects")
        self.assertEqual(status, 200)
        names = {s["name"] for s in body["subjects"]}
        missing = ["并发学科%d_%d" % (i, j)
                   for i in range(4) for j in range(3)
                   if "并发学科%d_%d" % (i, j) not in names]
        self.assertEqual(missing, [], "并发新增学科丢更新")

    def test_import_keeps_existing_questions(self):
        """P-06：导入不能覆盖并发窗口内的其它改动。"""
        status, body = self.request("GET", "/api/questions")
        self.assertEqual(status, 200)
        before = len(body["data"]["questions"])
        for i in range(3):
            self.request("POST", "/api/subjects", {
                "action": "add",
                "subject": {"name": "导入前学科%d" % i, "prefix": "pre%d" % i},
            })
        status, body = self.request(
            "POST", "/api/import?type=json",
            {"questions": [{"subject": "并发学科0_0", "grade": 5,
                            "stem": "导入原子性题%d" % j, "type": "choice",
                            "options": ["1", "2"], "answer": "1"} for j in range(3)]},
        )
        self.assertEqual(status, 200)
        self.assertEqual(body["added"], 3)
        status, body = self.request("GET", "/api/questions")
        self.assertEqual(len(body["data"]["questions"]), before + 3)
        status, body = self.request("GET", "/api/subjects")
        names = {s["name"] for s in body["subjects"]}
        for i in range(3):
            self.assertIn("导入前学科%d" % i, names)

    def test_import_reports_invalid_rows(self):
        """N-16：导入逐条校验，不合规计入 skipped_invalid 且不写入题库。"""
        status, body = self.request("GET", "/api/questions")
        self.assertEqual(status, 200)
        before = len(body["data"]["questions"])
        status, body = self.request(
            "POST", "/api/import?type=json",
            {"questions": [
                {"subject": "导入校验学科", "grade": 5, "type": "choice",
                 "stem": "合法导入题", "options": ["1", "2"], "answer": "1"},
                {"subject": "", "grade": 5, "type": "choice",
                 "stem": "空学科应跳过", "options": ["1", "2"], "answer": "1"},
                {"subject": "导入校验学科", "grade": 5, "type": "choice",
                 "stem": "答案不在选项", "options": ["1", "2"], "answer": "9"},
                {"subject": "导入校验学科", "grade": 0, "type": "choice",
                 "stem": "年级非法", "options": ["1", "2"], "answer": "1"},
            ]},
        )
        self.assertEqual(status, 200)
        self.assertEqual(body["added"], 1)
        self.assertEqual(body["skipped_invalid"], 3)
        status, body = self.request("GET", "/api/questions")
        self.assertEqual(len(body["data"]["questions"]), before + 1)
        stems = {q["stem"] for q in body["data"]["questions"]}
        self.assertIn("合法导入题", stems)
        for bad in ("空学科应跳过", "答案不在选项", "年级非法"):
            self.assertNotIn(bad, stems)

    def test_mastery_reset_rejects_stats_key(self):
        """N-45：不允许把内部 _stats 当 child_id 重置。"""
        status, body = self.request("POST", "/api/mastery/reset",
                                    {"child_id": "_stats"})
        self.assertEqual(status, 400)
        self.assertEqual(body["code"], "MASTERY_CHILD_INVALID")

    def test_import_normalizes_difficulty(self):
        """N-44：难度超出 1-5 时归一为 1，不把脏数据写进题库。"""
        status, body = self.request(
            "POST", "/api/import?type=json",
            {"questions": [{"subject": "难度校验学科", "grade": 5, "type": "choice",
                            "stem": "难度越界题", "options": ["1", "2"], "answer": "1",
                            "difficulty": 9}]},
        )
        self.assertEqual(status, 200)
        self.assertEqual(body["added"], 1)
        status, body = self.request("GET", "/api/questions")
        hit = [q for q in body["data"]["questions"] if q["stem"] == "难度越界题"]
        self.assertEqual(len(hit), 1)
        self.assertEqual(hit[0]["difficulty"], 1)

    def test_cross_origin_post_is_rejected(self):
        """N-38：Origin 与 Host 不同源时必须 403（含端口不一致）。"""
        for origin in ("http://evil.example.com",
                       "http://127.0.0.1:1"):
            status, body = self.request(
                "POST", "/api/subjects",
                {"action": "add", "subject": {"name": "跨域学科", "prefix": "xos"}},
                headers={"Origin": origin},
            )
            self.assertEqual(status, 403, origin)
            self.assertEqual(body["code"], "CSRF", origin)

    # ---------- 第四批：P-13 字段/请求体上限、P-22 登录限速 ----------

    def test_field_too_long_is_rejected(self):
        """P-13：字段超长返回 400 FIELD_TOO_LONG，并指向具体字段。"""
        base = {"subject": "数学", "grade": 5, "type": "choice",
                "options": ["1", "2"], "answer": "1"}

        cases = [
            ("stem", dict(base, stem="长" * 2001)),
            ("subject", dict(base, subject="学" * 33, stem="短题干")),
            ("explanation", dict(base, stem="短题干", explanation="解" * 4001)),
            ("options", dict(base, stem="短题干",
                             options=["选%d" % i for i in range(13)], answer="选0")),
        ]
        for field, question in cases:
            status, body = self.request("POST", "/api/questions/save",
                                        {"question": question})
            self.assertEqual(status, 400, field)
            self.assertEqual(body["code"], "FIELD_TOO_LONG", field)
            self.assertEqual(body["field"], field, field)
            self.assertIn("超长", body["error"], field)

        # 单选项超长
        status, body = self.request("POST", "/api/questions/save", {
            "question": dict(base, stem="短题干", options=["1" * 201, "2"], answer="2"),
        })
        self.assertEqual(status, 400)
        self.assertEqual(body["code"], "FIELD_TOO_LONG")
        self.assertEqual(body["field"], "options")

    def test_payload_too_large_is_rejected(self):
        """P-13：请求体超过单题上限时返回 413。"""
        question = {"subject": "数学", "grade": 5, "type": "choice",
                    "stem": "题", "options": ["1", "2"], "answer": "1",
                    "explanation": "解" * 300000}
        status, body = self.request("POST", "/api/questions/save", {"question": question})
        self.assertEqual(status, 413)
        self.assertEqual(body["code"], "PAYLOAD_TOO_LARGE")

    def test_login_lock_message_shows_seconds(self):
        """P-22：锁定期提示要带剩余秒数，便于用户判断何时重试。"""
        module = self.server_module
        payload = urllib.parse.urlencode({"password": "wrong-password"}).encode()
        try:
            for _ in range(module.LOGIN_MAX_FAILS):
                self.opener.open(urllib.request.Request(
                    f"http://127.0.0.1:{self.port}/login",
                    data=payload, method="POST"), timeout=5).read()
            page = self.opener.open(urllib.request.Request(
                f"http://127.0.0.1:{self.port}/login",
                data=payload, method="POST"), timeout=5).read().decode("utf-8", "replace")
            self.assertRegex(page, r"\d+\s*秒后重试")
            self.assertNotIn("密码错误", page)
        finally:
            module._reset_login_failures("127.0.0.1")

    def test_login_throttle_locks_and_persists(self):
        """P-22：5 次失败后按指数退避上锁，且计数落盘、可重新加载。"""
        module = self.server_module
        ip = "10.9.9.9"
        try:
            for _ in range(5):
                module._record_login_failure(ip)
            self.assertGreater(module._login_locked(ip), 0)

            state_file = module.LOGIN_FILE
            self.assertTrue(os.path.exists(state_file), "登录失败计数未落盘")
            with open(state_file, encoding="utf-8") as f:
                saved = json.load(f)
            self.assertIn(ip, saved.get("fails", {}))

            # 重新加载后仍然锁定（模拟服务重启）
            module.LOGIN_FAILS = {}
            module._load_login_fails()
            self.assertGreater(module._login_locked(ip), 0)

            module._reset_login_failures(ip)
            self.assertEqual(module._login_locked(ip), 0)
        finally:
            module._reset_login_failures(ip)

    def test_login_throttle_global_threshold(self):
        """P-22：不同 IP 累计失败达到全局阈值时也会上锁。"""
        module = self.server_module
        try:
            for i in range(module.LOGIN_GLOBAL_MAX_FAILS):
                module._record_login_failure("10.8.0.%d" % i)
            self.assertGreater(module._login_locked("10.7.7.7"), 0,
                               "全局阈值未触发锁定")
        finally:
            module._reset_login_failures("10.7.7.7")


    def test_route_renames_cutover(self):
        """路径改名后：新路径可用，旧路径不再保留（404）。"""
        status, body = self.request("GET", "/api/device-updates")
        self.assertEqual(status, 200)
        self.assertIn("files", body)

        status, body = self.request("GET", "/api/admin/audit")
        self.assertEqual(status, 200)
        self.assertIn("events", body)

        status, _ = self.request("GET", "/api/device-updates/adb/" + "0" * 64 + "/log")
        self.assertEqual(status, 404)

        for old in ("/api/updates", "/api/audit"):
            status, _ = self.request("GET", old)
            self.assertEqual(status, 404, old)

        base = "http://127.0.0.1:%d" % self.port
        with self.opener.open(base + "/online-qbank", timeout=5) as resp:
            self.assertEqual(resp.status, 200)
        for old in ("/admin", "/admin/", "/admin.html"):
            with self.assertRaises(urllib.error.HTTPError, msg=old) as ctx:
                self.opener.open(base + old, timeout=5)
            self.assertEqual(ctx.exception.code, 404, old)



if __name__ == "__main__":
    unittest.main(verbosity=2)
