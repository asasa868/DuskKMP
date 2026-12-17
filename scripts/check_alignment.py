#!/usr/bin/env python3
"""逐期累计核对原始结果。归档时加 --record，复核时只读归档并重算摘要。"""
import argparse
import base64
from datetime import datetime
import hashlib
import importlib.util
import io
import json
import math
from pathlib import Path
import re
import shlex
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile

import check_android_journey as journey

ROOT = Path(__file__).resolve().parents[1]
TARGETS = {"Android": "testAndroidHostTest", "Desktop": "jvmTest", "Wasm": "wasmJsBrowserTest"}
IDS = [f"C{i:02}" for i in range(1, 16)] + ["F01", "F02", "F03"]
READER_PLATFORMS = {"Android": "android", "Desktop": "desktop", "Wasm": "web"}
_reader_spec = importlib.util.spec_from_file_location(
    "dusk_reader_journey_evidence", ROOT / "samples/reader-fixture/verify_journey.py")
reader_journey = importlib.util.module_from_spec(_reader_spec)
_reader_spec.loader.exec_module(reader_journey)


def require(condition, message):
    if not condition:
        raise ValueError(str(message))


def read(path):
    data = path.read_bytes()
    require(data.strip(), f"空证据 {path}")
    return data


def digest(data):
    return hashlib.sha256(data).hexdigest()


def git(*args):
    return subprocess.check_output(["git", *args], cwd=ROOT).strip()


def revision():
    # 提交前后使用同一组源码摘要，排除包管理器本地产物。
    names = git("ls-files", "--cached", "--others", "--exclude-standard", "-z",
                "--", ".", ":!kotlin-js-store").decode().strip("\0").split("\0")
    tree = hashlib.sha256()
    for name in sorted(names):
        tree.update(name.encode() + b"\0" + hashlib.sha256((ROOT / name).read_bytes()).digest())
    return {"commit": git("rev-parse", "HEAD").decode(), "sources": tree.hexdigest()}


def test_results(module):
    directory = "modules" if module.startswith("dusk-") else "apps"
    return ROOT / directory / module / "build/test-results"


def junit(path):
    suite = ET.fromstring(read(path))
    cases = suite.findall("testcase")
    require(suite.tag == "testsuite" and cases and len(cases) == int(suite.attrib["tests"]), path)
    for tag in ("failure", "error", "skipped"):
        count = tag if tag == "skipped" else tag + "s"
        require(suite.get(count) == "0" and suite.find(".//" + tag) is None, f"{path} {tag}")
    for case in cases:
        require(case.get("status", "run") == "run" and case.get("classname") and case.get("name"), path)
    return cases


def recovery(directory):
    result = json.loads(read(directory / "recovery.json"))
    device = read(directory / "device.log").decode().strip()
    require(device == result["device"] and ":" in device and "/" in device, "缺少 Android 系统指纹")
    old, new = [int(read(directory / f"pid-{phase}.log")) for phase in ("before", "after")]
    require(old > 0 and new > 0 and old != new and (old, new) == (result["old"], result["new"]), "进程未重建")
    commands = {c["name"]: c for c in json.loads(read(directory / "commands.json"))}
    serial = commands["device"]["command"][2]
    require(serial and commands["device"]["command"][1] == "-s", "缺少设备序列号")
    for name, code, action in [("kill", 0, "kill"), ("gone", 1, "pidof"), ("resume", 0, "start")]:
        command = commands[name]
        require(command["exitCode"] == code and action in command["command"] and
                command["command"][1:3] == ["-s", serial], name)
    for phase, state in [("before", "成功"), ("after", "初始")]:
        ui = ET.fromstring(read(directory / f"{phase}.xml"))
        texts = {node.get("text") for node in ui.iter("node")}
        require({"请求次数：1", "当前状态：" + state} <= texts, phase)
        require(result[phase]["completed"] == 1 and result[phase]["active"] == 0, phase)
    return serial + " / " + device


def browser(directory):
    reload = json.loads(read(directory / "reload.json"))
    require(reload["initial"] == reload["reloaded"] == {"visibilitychange": 1, "pagehide": 1}, "订阅数量异常")
    require(reload["device"].startswith("Chrome/"), "缺浏览器标识")
    ui = json.loads(read(directory / "browser-ui-result.json"))
    exit_state = ui["afterHostExit"]
    require(ui["result"] == "通过" and len(ui["terminalLogs"]) == 6 and
            exit_state["logCountBefore"] == exit_state["logCountAfter"] == 6 and
            exit_state["before"] == exit_state["after"] and exit_state["after"]["active"] == 0, "网页退出失败")
    require(read(directory / "browser-reload.png").startswith(b"\x89PNG\r\n\x1a\n"), "缺少重载截图")
    return reload["device"]


M2_IDS = [f"N{i:02}" for i in range(1, 8)] + [f"S{i:02}" for i in range(1, 6)] + ["X01", "X02", "X04"]
DEVICE_TESTS = {
    "N05": "contentUriRoundTrip", "S02": "deviceCipherAndRestart", "S03": "deviceCipherAndRestart",
    "S05": "roomMigratesExistingRow", "X01": "deviceCipherAndRestart", "X02": "deviceCipherAndRestart",
}


def check_platform(key, platform, record):
    expected = "通"
    if platform == "Desktop" and key in {"S02", "S03", "S05", "X01"}:
        expected = "替"
    if platform == "Wasm":
        if key in {"N01", "N03", "N04", "N05", "S02", "S03", "S05", "X01", "X04"}:
            expected = "替"
        if key == "X02":
            expected = "缺"
            require("ManagedTest.encryptedAndFlushUnavailable" in record["tests"], "缺少网页拒绝用例")
        if key == "X01":
            require("ManagedTest.serverConfirmsLogout" in record["tests"], "缺少托管登出用例")
        if key == "S02":
            require("quota" in record["devices"], "缺少浏览器配额实测")
    if platform == "Android" and key in DEVICE_TESTS:
        test = "AndroidSessionTest." + DEVICE_TESTS[key]
        require("androidDevice" in record["devices"] and record["tests"].get(test) == "m2/device.xml",
                f"{key} 缺少安卓设备报告")
    require(record["tests"] and record["status"] == expected, f"{key} {platform} 缺少用例或能力标记有误")


def check_quota(data):
    limit = data["restricted"]
    require(data["browser"].startswith("Chrome/") and data["host"]["secure"] is True and data["host"]["canvas"] > 0
            and any(url.startswith(data["origin"] + "/") and url.endswith(".wasm") and status == 200
                    for url, status in data["network"]), "网页宿主未加载")
    require(limit["overrideActive"] is True and 0 < limit["quota"] < data["before"]["quota"]
            and data["probe"] == {"error": "QuotaExceededError", "retained": True}, "配额失败或旧值未保留")


def check_hosts(evidence, devices):
    serial, avd, fingerprint = devices["androidDevice"]["name"].split(" / ")
    trace = evidence("instrument1.log").decode()
    commands = {c["name"]: c for c in json.loads(evidence("journey/commands.json"))}
    require(serial.startswith("emulator-") and ":" in fingerprint and "/" in fingerprint and fingerprint in trace
            and avd == evidence("journey/device-identity.log").decode().splitlines()[0]
            and f"'-s', '{serial}', 'shell', 'am', 'instrument'" in trace
            and commands["instrumentation"]["command"][1:3] == ["-s", serial]
            and commands["instrumentation-completed"]["exitCode"] == 0, "安卓设备身份或进程记录异常")
    journey = json.loads(evidence("journey/result.json"))
    exit_state = journey["afterNormalHostExit"]
    require(journey["result"] == "通过" and len(journey["checkpoints"]) == 10 and exit_state["terminalLogs"] == 7
            and exit_state["before"] == exit_state["after"] and exit_state["after"]["connections"] == 0
            and exit_state["after"]["active"] == 0, "安卓退出后仍有活动请求")
    for name in ("desktop.png", "browser.png"):
        require(evidence(name).startswith(b"\x89PNG\r\n\x1a\n"), name)
    desktop = evidence("desktop.log").decode()
    require("DuskKMP visible" in desktop and "窗口关闭 CLOSED" in desktop and "BUILD SUCCESSFUL" in desktop,
            "桌面窗口证据缺失")
    quota = json.loads(evidence("quota.json"))
    check_quota(quota)
    require(devices["quota"]["name"] == quota["browser"] and b"compiled with" in evidence("web.log"), "网页宿主不符")
    require(b"HTTP-01_READY 18891,18892" in evidence("runtime.log"), "夹具未就绪")
    for name in ("full-tests1.log", "apps2.log", "abi-final.log", "external-consumers.log"):
        require(b"BUILD SUCCESSFUL" in evidence(name), name)
    # 历史阶段的命令须与当时提交的工作流逐字一致。
    check_ci(evidence, git("show", "fd8b53295944d35d7c4aa80e7c359598d32a35d9:.github/workflows/ci.yml"))


def check_cache_report(html, command):
    # Gradle 把任务列表和问题计数放在报告里，单看构建成功无法排除警告模式。
    reports = [json.loads(line) for line in html.decode().splitlines()
               if line.startswith("{") and '"totalProblemCount"' in line]
    tasks = " ".join(token for token in shlex.split(command) if token.startswith(":"))
    require(len(reports) == 1 and tasks and reports[0]["requestedTasks"] == tasks
            and reports[0]["cacheAction"] == "storing" and reports[0]["totalProblemCount"] == 0,
            f"配置缓存报告与任务不符或存在问题 {tasks}")


def check_ci(evidence, source, *, check_reports=False):
    workflow = source.decode().splitlines()
    for job in ("common-and-wasm", "external-consumers", "android", "desktop"):
        start = workflow.index(f"  {job}:")
        cmd = next((line[line.index("./gradlew "):] for line in workflow[start:] if "./gradlew " in line), None)
        if check_reports:
            check_cache_report(evidence(f"cache-reports/ci-{job}-store.html"), cmd)
        for phase, result in (("store", "stored"), ("reuse", "reused")):
            log = evidence(f"ci-{job}-{phase}.log").decode()
            require(log.splitlines()[0] == cmd and "BUILD SUCCESSFUL" in log and "BUILD FAILED" not in log
                    and f"Configuration cache entry {result}." in log.splitlines(), f"{job} 缓存 {phase} 异常")


def collect_m2(directory, matrix, files):
    def evidence(name):
        path = directory / "m2" / name
        files.add(path)
        return read(path)

    devices = matrix["devices"]
    check_hosts(evidence, devices)
    tests = {}
    for platform, task in TARGETS.items():
        for module in ("network", "storage", "session"):
            folder = test_results(f"dusk-{module}") / task
            reports = sorted(folder.glob("TEST-*.xml"))
            require(reports, folder)
            for path in reports:
                files.add(path)
                host = ET.parse(path).getroot().get("hostname")
                for case in junit(path):
                    name = case.get("name")
                    cls = case.get("classname")
                    runner = {"Android": "androidHost", "Desktop": "desktop", "Wasm": "browser"}[platform]
                    device = devices[runner]["name"]
                    prefix = "wasmJsBrowserTest." if platform == "Wasm" else ""
                    require(cls.startswith(prefix + "io.github.asasa868.dusk." + module + "."), path)
                    if platform == "Wasm":
                        require(device.startswith("Chrome") and f"[wasmJs, browser, {device}," in name, path)
                    elif platform == "Desktop":
                        require(name.endswith("[jvm]") and device == f"{host} / AWT", path)
                    else:
                        require(host == device and "[" not in name, path)
                    key = cls.split(".")[-1] + "." + name.split("[")[0]
                    require((platform, key) not in tests, f"重复用例 {key}")
                    tests[platform, key] = (runner, path.relative_to(ROOT).as_posix())
    for name in ("device.xml", "journey/instrumentation-results.xml"):
        path = directory / "m2" / name
        files.add(path)
        trace = evidence("instrument1.log" if name == "device.xml" else "journey/instrumentation.log").decode()
        for case in junit(path):
            cls = case.get("classname")
            require(cls.startswith("io.github.asasa868.dusk.samples.android.") and
                    "INSTRUMENTATION_STATUS: test=" + case.get("name") in trace, path)
            key = cls.split(".")[-1] + "." + case.get("name")
            require(("Android", key) not in tests, f"重复用例 {key}")
            tests["Android", key] = ("androidDevice", "m2/" + name)
    for device in devices.values():
        path = device["evidence"]
        require((directory / path if path.startswith("m2/") else ROOT / path) in files, path)
    require(tests["Android", "AndroidJourneyTest.realControlsRecoverCancelAndReleaseHost"][1]
            == "m2/journey/instrumentation-results.xml", "缺少设备旅程")
    rows = []
    for item in matrix["items"][len(IDS):len(IDS) + len(M2_IDS)]:
        key, commit = item["id"], item["commit"]
        require(item["assertion"].strip() and item["title"].strip() and set(item["platforms"]) == set(TARGETS), key)
        require(len(commit) == 40 and all(c in "0123456789abcdef" for c in commit), key)
        git("merge-base", "--is-ancestor", commit, "HEAD")
        module = "storage" if key.startswith("S") else "session" if key in {"X01", "X02"} else "network"
        require(git("diff-tree", "--no-commit-id", "--name-only", "-r", commit, "--", f"dusk-{module}/src"), key)
        for platform, record in item["platforms"].items():
            check_platform(key, platform, record)
            runners = set()
            for test, report in record["tests"].items():
                runner, actual = tests[platform, test]
                require(report == actual and (runner == "androidDevice" or report.startswith(f"modules/dusk-{module}/")), test)
                runners.add(runner)
            if platform == "Wasm" and key == "S02":
                runners.add("quota")
            require(sorted(record["devices"]) == sorted(runners), key)
            rows.append(dict(id=key, platform=platform, commit=commit, assertion=item["assertion"],
                             hosts=[devices[r] for r in sorted(runners)], **record))
    return rows


M3_IDS = ["R01", "R02", "R03", "R04", "R05", "A01", "A02"]
M3_REQUIRED = {
    "R01": {"StackTest.stackRoundTrip", "StackTest.invalidEntryDropsWholeSnapshot"},
    "R02": {"GuardTest.boundedRedirect", "GuardTest.onceAfterRestore", "GuardTest.cancelAndError"},
    "R03": {"DispatchTest.detachedAndUnsafe"},
    "R04": {"ConfigTest.cacheSurvivesDowngrade", "ConfigTest.invalidRules"},
    "R05": {"PayloadTest.explicitParams", "PayloadTest.intersectHosts"},
    "A01": {"AuthTest.separateCapabilities"}, "A02": {"PromptTest.validLabels"},
}
M3_ADAPTERS = {
    "R03": ["AndroidLinkTest.rejectDangerousScheme", "StartupTest.firstArgument", "HistoryTest.sameOriginOnly"],
    "A01": ["AndroidErrorsTest.providerAndCancellation", "BrowserTest.cancelCallback", "BrowserTest.passkeyRequest"],
    "A02": ["AndroidBiometricTest.lockoutAndEnrollment", "UnsupportedTest.unsupported", "UnsupportedTest.unsupported"],
}


def check_m3_platform(key, platform, record):
    expected = "通" if platform == "Android" else {"R03": "替", "A01": "替", "A02": "缺"}.get(key, "通")
    require(record["status"] == expected, f"{key} {platform} 能力标记错误")
    required = set(M3_REQUIRED[key])
    if key in M3_ADAPTERS:
        required.add(M3_ADAPTERS[key][list(TARGETS).index(platform)])
    require(required <= record["tests"].keys(), f"{key} {platform} 关键用例不全")
    runner = {"Android": "androidHost", "Desktop": "desktop", "Wasm": "browser"}[platform]
    devices = [runner]
    if platform == "Android":
        devices.extend(["api26", "api34", "api37"])
        method = {"A01": "systemCredentials", "A02": "systemBiometrics"}.get(key, "intentAndRestore")
        require(record["deviceTest"] == "AndroidNavigationTest." + method, "设备断言不符")
    require(record["devices"] == devices, "执行设备不全")
    return runner


def collect_m3(directory, matrix, files):
    def evidence(name):
        path = directory / "m3" / name
        files.add(path)
        return read(path)

    check_ci(evidence, git("show", "def69aa3bb50fc8ed067e213fd03d5a5b3e0a484:.github/workflows/ci.yml"),
             check_reports=True)
    for filename, tasks in {
        "tests.log": [":dusk-navigation:allTests", ":dusk-auth:allTests"],
        "apps.log": [":checkAlpha02Dependencies", ":androidApp:assembleDebug", ":desktopApp:installDist",
                     ":composeApp:wasmJsBrowserDevelopmentWebpack"],
        "abi.log": [":dusk-navigation:checkKotlinAbi", ":dusk-auth:checkKotlinAbi"],
        "apks1.log": [":androidApp:assembleDebug", ":androidApp:assembleDebugAndroidTest"],
    }.items():
        trace = evidence(filename).decode()
        require("BUILD SUCCESSFUL" in trace and "BUILD FAILED" not in trace, filename)
        for task in tasks:
            require(any(f"> Task {task}{suffix}" in trace.splitlines()
                        for suffix in ("", " UP-TO-DATE", " FROM-CACHE")), task)
    require(b"EXTERNAL_CONSUMER_GATES_OK" in evidence("external-consumers.log"), "外部消费者失败")
    desktop = evidence("desktop-host.log").decode()
    require(all(value in desktop for value in ["DuskKMP visible", "DuskM3 desktop depth=2 biometric=Failure(error=UNSUPPORTED)",
                                               "窗口关闭 CLOSED", "BUILD SUCCESSFUL"]), "桌面宿主事件不完整")
    browser = json.loads(evidence("browser.json"))
    require(browser["browser"].startswith("Chrome/") and browser["host"] == dict(secure=True, passkey=True, path="/home")
            and any("passkey=SUBSTITUTE biometric=Failure(error=UNSUPPORTED)" in line for line in browser["events"])
            and any(url.endswith(".wasm") and status == 200 for url, status in browser["network"]), "网页宿主不符")
    devices = matrix["m3Devices"]
    require(set(devices) == {"api26", "api34", "api37"}, "缺少设备")
    for name, device in devices.items():
        serial, avd, fingerprint = device["name"].split(" / ")
        trace = evidence(name + ".log").decode()
        require(avd == "std_" + name and serial.startswith("emulator-") and avd in trace.splitlines()
                and fingerprint in trace.splitlines() and ":" in fingerprint and "/" in fingerprint
                and f"'-s', '{serial}', 'shell', 'am', 'instrument'" in trace
                and f"'-s', '{serial}', 'exec-out', 'run-as', 'io.github.asasa868.dusk.samples.android'" in trace
                and "OK (3 tests)" in trace.splitlines() and "INSTRUMENTATION_CODE: -1" in trace.splitlines(),
                "模拟器或运行器记录不符")
        require(device["evidence"] == "m3/" + name + ".xml", "缺少设备原始报告")
        raw = evidence(name + ".xml")
        require("XML=" + base64.b64encode(raw).decode() in trace.splitlines(), "设备报告和原始输出不符")
        cases = junit(directory / device["evidence"])
        require(len(cases) == 3 and {case.get("name") for case in cases} ==
                {"intentAndRestore", "systemBiometrics", "systemCredentials"}, name)
        for case in cases:
            require(case.get("classname") == "io.github.asasa868.dusk.samples.android.AndroidNavigationTest" and
                    "INSTRUMENTATION_STATUS: test=" + case.get("name") in trace.splitlines(), name)
        require("biometric=NOT_ENROLLED" in trace and ("credential=UNSUPPORTED passkey=UNSUPPORTED" if name == "api26"
                else "credential=NO_CREDENTIAL passkey=NATIVE") in trace, "系统结果未取证")
    rows = []
    start = len(IDS) + len(M2_IDS)
    for item in matrix["items"][start:start + len(M3_IDS)]:
        key, commit = item["id"], item["commit"]
        module = "auth" if key.startswith("A") else "navigation"
        require(set(item["platforms"]) == set(TARGETS) and item["title"].strip() and item["assertion"].strip(), key)
        require(len(commit) == 40 and all(c in "0123456789abcdef" for c in commit), key)
        git("merge-base", "--is-ancestor", commit, "HEAD")
        require(git("diff-tree", "--no-commit-id", "--name-only", "-r", commit, "--", f"dusk-{module}/src"), key)
        for platform, record in item["platforms"].items():
            runner = check_m3_platform(key, platform, record)
            folder = test_results(f"dusk-{module}") / TARGETS[platform]
            reports = set(folder.glob("TEST-*.xml"))
            require(reports, folder)
            files.update(reports)
            host = matrix["devices"][runner]["name"]
            allowed_hosts = {host.split(" / ")[0]}
            # 后续阶段在 Windows 构建机复测时，同一宿主机的测试报告可更新主机名。
            if runner in matrix.get("m7Devices", {}):
                allowed_hosts.add(matrix["m7Devices"][runner]["name"].split(" / ")[0])
            methods = {}
            for path in reports:
                suite = ET.parse(path).getroot()
                for case in junit(path):
                    cls, test = case.get("classname"), case.get("name")
                    prefix = "wasmJsBrowserTest." if platform == "Wasm" else ""
                    require(cls.startswith(prefix + "io.github.asasa868.dusk." + module + "."), path)
                    if platform == "Wasm":
                        require(host.startswith("Chrome") and f"[wasmJs, browser, {host}," in test, path)
                    else:
                        require(suite.get("hostname") in allowed_hosts and
                                (test.endswith("[jvm]") if platform == "Desktop" else "[" not in test), path)
                    method = cls.split(".")[-1] + "." + test.split("[")[0]
                    require(method not in methods, method)
                    methods[method] = path.relative_to(ROOT).as_posix()
            for method, path in record["tests"].items():
                require(methods.get(method) == path, method)
            rows.append(dict(id=key, platform=platform, commit=commit, assertion=item["assertion"],
                             hosts=[devices.get(r) or matrix["devices"][r] for r in record["devices"]], **record))
    return rows


M4_TESTS = {
    "F04": ("compose.overlay", "FeedbackTest.directSwitch", "Feedback.kt"),
    "R06": ("navigation.host", "HostTest.resizeAndBack", "DuskNavHost.kt"),
    "U01": ("compose.media", "PickerTest.selectionLimits", "DuskPhotoPicker.kt"),
    "U02": ("compose.theme", "ThemeTest.localeAndRestart", "DuskAppTheme.kt"),
    "U03": ("compose.activity", "HostReadyTest.firstReadyOnly", "DuskAppHost.kt"),
    "U04": ("compose.overlay", "OverlayTest.exclusiveAndFallback", "DuskOverlayHost.kt"),
    "U05": ("compose.screen", "ScreenTest.deduplicatePage", "DuskScreenHost.kt"),
    "X07": ("telemetry.event", "AnalyticsTest.privacyAndSinks", "TelemetryPlugin.kt"),
    "X08": ("telemetry.compose", "ExposureTest.continuousOnly", "DuskExposure.kt"),
    "X09": ("telemetry.jank", "FrameTest.marksOnce", "FrameMonitor.kt"),
}
M4_HOSTS = {"Android": ["androidHost", "api26", "api34", "api37"],
            "Desktop": ["desktop", "window"], "Wasm": ["browser", "web"]}
M4_EVENTS = {"fallback", "theme rtl light callback", "privacy exposure dispose first=1", "complete"}


def check_m4_platform(key, platform, record):
    native = platform == "Android" or key in {"U04", "U05", "X07", "X08"}
    require(record["status"] == ("通" if native else "替") and record["devices"] == M4_HOSTS[platform],
            f"{key} {platform} 能力或设备不符")
    require(set(record["tests"]) == {M4_TESTS[key][1]}, f"{key} {platform} 关键用例不符")
    if platform == "Android":
        require(record["deviceTest"] == "AndroidHostTest.hostAndCancel", "缺少宿主用例")
    if key == "U01":
        require(record["cancel"] == {"Android": "系统选择器返回", "Desktop": "仅空结果单测，原生对话框取消未验证",
                                     "Wasm": "文件输入模拟取消事件"}[platform], "选图取消证据类型不符")


def check_m4_hosts(evidence, devices, directory):
    require(set(devices) == {"api26", "api34", "api37", "window", "web"}, "宿主不全")
    for name in M4_HOSTS["Android"][1:]:
        device = devices[name]
        serial, avd, fingerprint = device["name"].split(" / ")
        lines = evidence(name + ".log").decode().splitlines()
        package = "io.github.asasa868.dusk.samples.android"
        require(serial.startswith("emulator-") and avd == "std_" + name and avd in lines and
                fingerprint in lines and ":" in fingerprint and "/" in fingerprint and
                any(f"'-s', '{serial}', 'shell', 'am', 'instrument'" in line and package + ".AndroidHostTest" in line
                    for line in lines) and any(f"'-s', '{serial}', 'exec-out', 'run-as', '{package}'" in line
                                               for line in lines), f"{name} 设备不符")
        raw = evidence(name + ".xml")
        require(device["evidence"] == f"m4/{name}.xml" and "XML=" + base64.b64encode(raw).decode() in lines and
                {"OK (1 test)", "INSTRUMENTATION_CODE: -1", "INSTRUMENTATION_STATUS: test=hostAndCancel"}
                <= set(lines), f"{name} 原始报告不符")
        cases = junit(directory / device["evidence"])
        require(len(cases) == 1 and cases[0].get("classname") == package + ".AndroidHostTest" and
                cases[0].get("name") == "hostAndCancel", name)
        # logcat 可能包含旧进程，只采信本次最后一个应用进程的事件。
        records = [line.split() for line in lines if " I DuskM4 " in line]
        events = {" ".join(parts[7:]) for parts in records if parts[2] == records[-1][2]}
        require(M4_EVENTS | {"cancel"} <= events and any(e.startswith("panes=detail") for e in events), name)
    desktop = evidence("desktop8.log").decode()
    require(devices["window"]["evidence"] == "m4/desktop8.log" and "锁屏模拟焦点，真实前台交互未验证" in
            devices["window"]["name"] and "M4 simulated focus event" in desktop and "DuskM4 visible=true" in desktop
            and "窗口关闭 CLOSED" in desktop and "BUILD SUCCESSFUL" in desktop and "BUILD FAILED" not in desktop,
            "桌面模拟焦点或关闭证据不符")
    evidence("WindowProbe.java")
    web = json.loads(evidence("browser.json"))
    require(devices["web"] == dict(name=web["browser"], evidence="m4/browser.json") and
            web["browser"].startswith("Chrome/") and web["host"]["secure"] is True and web["host"]["marks"] == 1 and
            any(url.endswith(".wasm") and status == 200 for url, status in web["network"]) and
            "DuskM4 cancel" in web["events"] and b"dispatchEvent(new Event('cancel'))" in evidence("browser.mjs") and
            evidence("browser.png").startswith(b"\x89PNG\r\n\x1a\n"), "网页宿主不符")
    for events in (desktop.splitlines(), web["events"]):
        require({"DuskM4 " + event for event in M4_EVENTS | {"wide", "narrow", "panes=detail,home"}} <= set(events),
                "缺少窗口事件")


def collect_m4(directory, matrix, files):
    def evidence(name):
        path = directory / "m4" / name
        files.add(path)
        return read(path)

    check_ci(evidence, git("show", "7d620e5a9ff6d5fee31aaff8c41b2c1774dd374d:.github/workflows/ci.yml"), check_reports=True)
    require(b"EXTERNAL_CONSUMER_GATES_OK" in evidence("external-consumers.log"), "外部消费者失败")
    modules = ["dusk-compose", "dusk-navigation", "dusk-telemetry", "composeApp"]
    for name, tasks in {
        "tests": [f":{module}:allTests" for module in modules],
        "apps": [":checkAlpha02Dependencies", ":androidApp:assembleDebug", ":desktopApp:installDist",
                 ":composeApp:wasmJsBrowserDevelopmentWebpack"],
        "abi": [f":{module}:checkKotlinAbi" for module in modules[:-1] + ["dusk-core"]],
        "apks": [":androidApp:assembleDebug", ":androidApp:assembleDebugAndroidTest"],
    }.items():
        trace = evidence(name + ".log").decode()
        require("BUILD SUCCESSFUL" in trace and "BUILD FAILED" not in trace, name)
        for task in tasks:
            require(any(f"> Task {task}{suffix}" in trace.splitlines()
                        for suffix in ("", " UP-TO-DATE", " FROM-CACHE")), task)
    devices = matrix["m4Devices"]
    check_m4_hosts(evidence, devices, directory)
    methods = platform_methods(matrix, modules, files)
    rows = []
    start = len(IDS) + len(M2_IDS) + len(M3_IDS)
    for item in matrix["items"][start:start + len(M4_TESTS)]:
        key, commit = item["id"], item["commit"]
        package, test, source = M4_TESTS[key]
        module = "dusk-" + package.split(".")[0]
        namespace = "io.github.asasa868.dusk." + package
        require(item["title"].strip() and item["assertion"].strip() and set(item["platforms"]) == set(TARGETS), key)
        require(len(commit) == 40 and all(c in "0123456789abcdef" for c in commit), key)
        git("merge-base", "--is-ancestor", commit, "HEAD")
        path = f"{module}/src/commonMain/kotlin/{namespace.replace('.', '/')}/{source}"
        require(git("diff-tree", "--no-commit-id", "--name-only", "-r", commit, "--", path), key)
        for platform, record in item["platforms"].items():
            check_m4_platform(key, platform, record)
            require(record["tests"][test] == methods[platform, module, namespace + "." + test], test)
            rows.append(dict(id=key, platform=platform, commit=commit, assertion=item["assertion"],
                             hosts=[devices.get(r) or matrix["devices"][r] for r in record["devices"]], **record))
    return rows


def platform_methods(matrix, modules, files, browser_runners=None, host_names=None):
    methods = {}
    for platform, task in TARGETS.items():
        key = M4_HOSTS[platform][0]
        runner = (host_names or {}).get(platform) or matrix["devices"][key]["name"]
        allowed_hosts = {runner.split(" / ")[0]}
        if not host_names and key in matrix.get("m7Devices", {}):
            allowed_hosts.add(matrix["m7Devices"][key]["name"].split(" / ")[0])
        for module in modules:
            if platform == "Wasm" and browser_runners is not None:
                runner = browser_runners[module]
                require(runner.startswith("ChromeHeadless"), runner)
            folder = test_results(module) / task
            reports = sorted(folder.glob("TEST-*.xml"))
            require(reports, folder)
            files.update(reports)
            for path in reports:
                host = ET.parse(path).getroot().get("hostname")
                for case in junit(path):
                    cls, test = case.get("classname"), case.get("name")
                    if platform == "Wasm":
                        require(cls.startswith("wasmJsBrowserTest.") and f"[wasmJs, browser, {runner}," in test, path)
                        cls = cls[len("wasmJsBrowserTest."):]
                    else:
                        require(host in allowed_hosts and
                                (test.endswith("[jvm]") if platform == "Desktop" else "[" not in test), path)
                    method = platform, module, cls + "." + test.split("[")[0]
                    require(method not in methods, path)
                    methods[method] = path.relative_to(ROOT).as_posix()
    return methods


M5_TESTS = {
    "P01": ("playback", "player/DuskPlayer.kt"),
    "P02": ("headers", "config/DuskMediaConfig.kt"),
    "P03": ("policies", "audio/DuskAudioFocusController.kt"),
    "P04": ("viewOwnership", "ui/DuskPlayerSurface.kt"),
    "P05": ("closedSession", "session/PlaybackSession.kt"),
    "K01": ("permissions", "DuskCamera.kt"),
    "K02": ("controls", "preview/DuskCameraPreview.kt"),
    "K03": ("cancelRecording", "capture/DuskCameraEngine.kt"),
    "K04": ("latestFrame", "analyzer/DuskFrame.kt"),
    "X06": ("signatures", "image/DuskImages.kt"),
}
M5_CASES = {"formatsCacheAndBackground", "captureFramesAndCopies"}
M5_LIMITS = {"Android": "模拟器，真实硬件未验证", "Desktop": "摄像头与播放运行库不可用",
             "Wasm": "模拟摄像头，真实硬件未验证"}


def check_m5_capture(lines):
    # 日志可能包含上一次运行。仅接受最后一次采集后的计数。
    starts = [i for i, line in enumerate(lines) if " I DuskM5 " in line and "front=" in line]
    require(starts, "没有采集帧")
    records = [line for line in lines[starts[-1]:] if " I DuskM5 " in line]
    require(int(records[0].split("frames=")[-1]) >= 3, "分析异常后没有继续采集")
    photos = [line for line in records if "photo=" in line]
    require(len(photos) == 1 and re.search(r"photo=([a-f0-9]{64}) after=\1 orientation=[1-8]$", photos[0]),
            "原图摘要或方向不符")
    for ext in ("mp4", "m3u8", "mpd"):
        counts = [line for line in records if f"{ext} first=" in line]
        require(len(counts) == 1 and re.search(r"first=[1-9]\d* replay=0$", counts[0]), f"{ext} 缓存未命中")


def check_m5_browser(web, server):
    events = web["events"]
    require(web["secure"] is True and web["browser"].startswith("Chrome/") and
            web["device"] == "Chrome simulated camera" and "DuskM5 camera=READY" in events and
            "DuskM5 session=Value(value=kotlin.Unit)" in events and "DuskM5 image=true type=image/jpeg" in events and
            "DuskM5 frame=RGBA bytes=307200" in events and events[-1] == "DuskM5 complete", "网页采集证据不符")
    playback = [s for s in events if s.startswith(("DuskM5 format=", "DuskM5 playback=", "DuskM5 video="))]
    require(len(playback) == 14 and re.fullmatch(r"DuskM5 video=video/webm;codecs=vp8 duration=[1-9]\d+", playback[0]),
            "缺少录制证据")
    require(playback[2::2] == [f"DuskM5 format={ext} round={i}" for ext in ("mp4", "m3u8", "mpd") for i in range(2)]
            and all(re.fullmatch(r"DuskM5 playback=ENDED error=null position=[1-9]\d+", s) for s in playback[1::2]),
            "网页回放未完成")
    names = ["clip.mp4", "clip.m3u8", "clip.mpd", "init-stream0.m4s"] + [f"clip{i}.ts" for i in range(3)]
    names += [f"chunk-stream0-{i:05}.m4s" for i in range(1, 4)]
    requests = re.findall(r'"GET /([^ ]+) HTTP/1.1" (\d+)', server)
    require(sorted(requests) == sorted((name, "200") for name in names) and
            sorted(url for url, code in web["network"] if code != 204) ==
            sorted("http://127.0.0.1:18953/" + name for name in names) and
            all(code in (200, 204) for _, code in web["network"]), "网页分段缺失或重复请求")


def check_m5_hosts(evidence, devices, directory):
    require(set(devices) == {"api26", "api34", "api37", "window", "web"}, "宿主不全")
    for name in M4_HOSTS["Android"][1:]:
        device = devices[name]
        serial, avd, fingerprint = device["name"].split(" / ")
        lines = evidence(name + ".log").decode().splitlines()
        package = "io.github.asasa868.dusk.samples.android"
        require(serial.startswith("emulator-") and avd == "std_" + name and avd in lines and
                fingerprint in lines and ":" in fingerprint and "/" in fingerprint and
                any(f"'-s', '{serial}', 'shell', 'am', 'instrument'" in line and package + ".MediaDeviceTest" in line
                    for line in lines) and any(f"'-s', '{serial}', 'exec-out', 'run-as', '{package}'" in line
                                               for line in lines), f"{name} 设备不符")
        raw = evidence(name + ".xml")
        require(device["evidence"] == f"m5/{name}.xml" and "XML=" + base64.b64encode(raw).decode() in lines and
                {"OK (2 tests)", "INSTRUMENTATION_CODE: -1"} <= set(lines), f"{name} 原始报告不符")
        cases = junit(directory / device["evidence"])
        require(len(cases) == 2 and {case.get("name") for case in cases} == M5_CASES and
                all(case.get("classname") == package + ".MediaDeviceTest" and
                    "INSTRUMENTATION_STATUS: test=" + case.get("name") in lines for case in cases), name)
        check_m5_capture(lines)
    desktop = evidence("desktop.log").decode()
    require(devices["window"]["evidence"] == "m5/desktop.log" and devices["window"]["name"] and
            all(s in desktop for s in ("DuskM5 session=Value", "DuskM5 camera=UNAVAILABLE", "DuskM5 complete",
                                       "DuskM5 playback=ERROR error=UNAVAILABLE", "BUILD SUCCESSFUL")), "桌面降级证据不符")
    web = json.loads(evidence("browser.json"))
    require(devices["web"] == dict(name=web["browser"], evidence="m5/browser.json"), "网页宿主不符")
    check_m5_browser(web, evidence("media-http3.log").decode())
    for name in ("browser.mjs", "fixture.py", "device.py", "browser3.log", "web-assets/clip.mpd", "web-assets/clip.m3u8"):
        evidence(name)


def check_m5_platform(key, platform, record):
    module = "camera" if key.startswith("K") else "media"
    test = module.title() + "ContractTest." + M5_TESTS[key][0]
    require(record["status"] == ("通" if platform == "Android" else "替") and record["devices"] == M4_HOSTS[platform]
            and record["limits"] == M5_LIMITS[platform] and set(record["tests"]) == {test}, f"{key} {platform} 证据不符")
    if platform == "Android":
        case = "formatsCacheAndBackground" if key.startswith("P") else "captureFramesAndCopies"
        require(record["deviceTest"] == "MediaDeviceTest." + case, key)


def collect_m5(directory, matrix, files):
    def evidence(name):
        path = directory / "m5" / name
        files.add(path)
        return read(path)

    check_ci(evidence, git("show", "647d577789d341f795fed8b259b1b479ea9844ce:.github/workflows/ci.yml"), check_reports=True)
    require(b"EXTERNAL_CONSUMER_GATES_OK" in evidence("external-consumers.log"), "外部消费者失败")
    modules = ["dusk-media", "dusk-camera"]
    for name, tasks in {
        "tests": [":dusk-media:allTests", ":dusk-camera:allTests", ":androidApp:assembleRelease"],
        "apps": [":checkAlpha02Dependencies", ":androidApp:assembleDebug", ":desktopApp:installDist",
                 ":composeApp:wasmJsBrowserDevelopmentWebpack"],
        "abi": [f":{module}:checkKotlinAbi" for module in modules],
    }.items():
        trace = evidence(name + ".log").decode()
        require("BUILD SUCCESSFUL" in trace and "BUILD FAILED" not in trace, name)
        for task in tasks:
            require(any(f"> Task {task}{suffix}" in trace.splitlines()
                        for suffix in ("", " UP-TO-DATE", " FROM-CACHE")), task)
    devices = matrix["m5Devices"]
    check_m5_hosts(evidence, devices, directory)
    methods = platform_methods(matrix, modules, files)
    for platform, cases in {
        "Android": ("AndroidMediaTest.errors", "AndroidCameraTest.rotations"),
        "Desktop": ("DesktopMediaTest.cacheAndImages", "DesktopCameraTest.absentDevice"),
        "Wasm": ("BrowserMediaTest.rejectedHeaders", "BrowserCameraTest.tracks"),
    }.items():
        for module, case in zip(modules, cases):
            require((platform, module, "io.github.asasa868.dusk." + module[5:] + "." + case) in methods, case)
    rows = []
    start = len(IDS) + len(M2_IDS) + len(M3_IDS) + len(M4_TESTS)
    for item in matrix["items"][start:start + len(M5_TESTS)]:
        key, commit = item["id"], item["commit"]
        package = "camera" if key.startswith("K") else "media"
        module = "dusk-" + package
        namespace = "io.github.asasa868.dusk." + package
        require(item["title"].strip() and item["assertion"].strip() and set(item["platforms"]) == set(TARGETS), key)
        require(re.fullmatch("[a-f0-9]{40}", commit), key)
        git("merge-base", "--is-ancestor", commit, "HEAD")
        path = f"{module}/src/commonMain/kotlin/{namespace.replace('.', '/')}/{M5_TESTS[key][1]}"
        require(git("diff-tree", "--no-commit-id", "--name-only", "-r", commit, "--", path), key)
        for platform, record in item["platforms"].items():
            check_m5_platform(key, platform, record)
            for test, xml in record["tests"].items():
                require(xml == methods[platform, module, namespace + "." + test], test)
            rows.append(dict(id=key, platform=platform, commit=commit, assertion=item["assertion"],
                             hosts=[devices.get(r) or matrix["devices"][r] for r in record["devices"]], **record))
    return rows


M6_TESTS = {
    # 模块与测试包、契约方法、安卓/桌面/网页的支持状态
    "W01": ("work.runtime", "cancelAndObserve", "通替替"),
    "W02": ("work.runtime", "ranges", "通替替"),
    "W03": ("work.runtime", "replayOnce", "通通通"),
    "W04": ("work.runtime", "progressBounds", "通替替"),
    "Q01": ("update.install", "discovery", "通替替"),
    "Q02": ("update.install", "verification", "通缺缺"),
    "Q03": ("update.install", "consent", "通替替"),
    "X03": ("notification.channel", "preserveImportance", "通缺缺"),
    "X05": ("share.file", "rejectEmpty", "通替替"),
}
M6_CASES = {"persistence", "channelsAndProgress", "grantAndRevoke", "verifyAndReject"}
M6_HOSTS = {"Android": ["androidHost", "api26", "api33", "api37"],
            "Desktop": ["desktop", "window"], "Wasm": ["browser", "web"]}


def check_m6_journey(events, desktop=False):
    if desktop:
        require(len(events) == 7 and events[0] != events[3] and all(
            re.fullmatch(r"DuskM6 pid=[1-9][0-9]*", events[i]) for i in (0, 3)), "进程未更换")
        events = events[1:3] + events[4:]
    require(len(events) == 5 and re.fullmatch(r"DuskM6 saved=\S+", events[0]), "缺少保存记录")
    key = events[0].split("=", 1)[1]
    require(events[1:] == ["DuskM6 complete", f"DuskM6 reopened={key} online={str(desktop).lower()}",
                           f"DuskM6 restored={key} calls=1", "DuskM6 complete"], "恢复状态、编号或次数不符")


def check_connected(evidence):
    # 首轮的失败只能由同设备、同用例、时间更晚的成功报告消除。
    first = ET.fromstring(evidence("connected-first.xml"))
    cases = first.findall(".//testcase")

    def key(case):
        return case.attrib["classname"], case.attrib["name"]

    require(first.tag == "testsuites" and len({key(c) for c in cases}) == len(cases) == int(first.get("tests")) == 16
            and first.get("errors") == first.get("skipped") == "0" and first.find(".//skipped") is None
            and first.find(".//error") is None, "连接测试报告缺项")
    require({c.get("name") for c in cases if c.get("classname") == journey.APP + ".M6DeviceTest"} == M6_CASES,
            "缺少 M6 设备测试")
    serials = {p.get("value") for p in first.findall(".//property[@name='device']")}
    require(len(serials) == 1 and next(iter(serials)).startswith("emulator-"), "设备不符")
    pending = {key(c) for c in cases if c.find("failure") is not None}
    require(len(pending) == int(first.get("failures")), "失败计数异常")
    retries = {tuple((journey.APP + "." + case).split("#")): label for label, case in journey.CASES.items()}
    for failed in sorted(pending):
        require(failed in retries, f"设备测试缺少复测 {failed}")
        name = retries[failed]
        trace = evidence(name + ".log").decode()
        raw = evidence(name + ".xml")
        journey.verify_report(raw, name, next(iter(serials)))
        require("BUILD SUCCESSFUL" in trace and "BUILD FAILED" not in trace and "AndroidTestRunner failed" not in trace
                and "INSTALL_FAILED" not in trace and datetime.fromisoformat(ET.fromstring(raw).attrib["timestamp"])
                > datetime.fromisoformat(first.attrib["timestamp"]), name)
        if name == "journey-final":
            require(tuple(re.findall(r"^CHECKPOINT (\S+)", trace, re.M)) == journey.PHASES, "设备旅程检查点不完整")


def check_m6_devices(evidence, devices):
    for name in M6_HOSTS["Android"][1:]:
        device = devices[name]
        log = name + ("-final.log" if name == "api26" else "-network.log")
        lines = evidence(log).decode().splitlines()
        require(device["evidence"] == "m6/" + log and lines[1] == "std_" + name and lines[3] == device["name"]
                and not any("INSTALL_FAILED" in s or "INSTRUMENTATION_FAILED" in s for s in lines)
                and "OK (1 test)" in lines and "OK (4 tests)" in lines and lines.count("INSTRUMENTATION_CODE: -1") == 2,
                name)
        # 设备记录必须先断网保存，再终止进程并恢复网络，最后才执行复测。
        steps = ("'svc', 'data', 'disable'", "saveXML=", "'am', 'force-stop'", "'svc', 'data', 'enable'", "restoreXML=")
        remaining = iter(lines)
        require(all(any(step in line for line in remaining) for step in steps), name)
        for stage, expected in (("save", {"persistence"}), ("restore", M6_CASES)):
            encoded, = [s.split("=", 1)[1] for s in lines if s.startswith(stage + "XML=")]
            suite = ET.fromstring(base64.b64decode(encoded, validate=True))
            cases = suite.findall("testcase")
            require(suite.tag == "testsuite" and not any(suite.find(".//" + tag) is not None for tag in ("failure", "error", "skipped"))
                    and {c.get("name") for c in cases} == expected and len(cases) == len(expected) == int(suite.get("tests"))
                    and all(c.get("classname") == "io.github.asasa868.dusk.samples.android.M6DeviceTest" and not list(c)
                            for c in cases) and all(suite.get(k) == "0" for k in ("errors", "failures", "skipped")), name)
        records = [s for s in lines if " I DuskM6 " in s]
        last = max(i for i, s in enumerate(records) if "offline id=" in s)
        key = records[last].split("offline id=")[1]
        result = records[last + 1:]
        progress = "progress=Value" if name == "api26" else "code=notification_denied"
        require(len(result) == 4 and result[0].endswith(f"restored id={key} count=1")
                and records[last].split()[2] != result[0].split()[2] and "channels=4" in result[1] and progress in result[1]
                and "share denied escape and revoked" in result[2] and "digest package version permission recheck passed" in result[3], name)


def collect_m6(directory, matrix, files):
    def evidence(name):
        path = directory / "m6" / name
        files.add(path)
        return read(path)

    check_ci(evidence, git("show", "140c4425155aad880b4de3ced56f371b385a76d9:.github/workflows/ci.yml"), check_reports=True)
    require(b"EXTERNAL_CONSUMER_GATES_OK" in evidence("external-consumers.log"), "外部消费者失败")
    devices = matrix["m6Devices"]
    check_connected(evidence)
    check_m6_devices(evidence, devices)
    web = json.loads(evidence("browser.json"))
    require(web["offlineReopen"] is True and devices["web"] == dict(name=web["browser"], evidence="m6/browser.json"), "网页未离线重开")
    check_m6_journey(web["events"])
    desktop = evidence("desktop.log").decode()
    require(devices["window"]["evidence"] == "m6/desktop.log" and desktop.count("BUILD SUCCESSFUL") == 2
            and "BUILD FAILED" not in desktop, "桌面启动失败")
    check_m6_journey([s for s in desktop.splitlines() if s.startswith("DuskM6 ")], desktop=True)
    modules = {"dusk-" + package.split('.')[0] for package, _, _ in M6_TESTS.values()}
    for log, tasks in {"tests": [f":{m}:allTests" for m in modules], "abi": [f":{m}:checkKotlinAbi" for m in modules],
                       "apps": [":checkAlpha02Dependencies", ":androidApp:assembleDebug", ":desktopApp:installDist",
                                ":composeApp:wasmJsBrowserDevelopmentWebpack"]}.items():
        trace = evidence(log + ".log").decode()
        require("BUILD SUCCESSFUL" in trace and "BUILD FAILED" not in trace and all(
            re.search(rf"^> Task {task}( UP-TO-DATE| FROM-CACHE)?$", trace, re.M) for task in tasks), log)
    methods = platform_methods(matrix, modules, files, devices["browserRunners"])
    rows = []
    for item in (row for row in matrix["items"] if row["id"] in M6_TESTS):
        key, commit = item["id"], item["commit"]
        package, method, statuses = M6_TESTS[key]
        module = "dusk-" + package.split('.')[0]
        require(set(item["platforms"]) == set(TARGETS) and item["title"].strip() and item["assertion"].strip()
                and re.fullmatch("[a-f0-9]{40}", commit), key)
        git("merge-base", "--is-ancestor", commit, "HEAD")
        require(git("diff-tree", "--no-commit-id", "--name-only", "-r", commit, "--", module + "/src"), key)
        for platform, status in zip(TARGETS, statuses):
            record = item["platforms"][platform]
            contract = module[5:].title() + "ContractTest." + method
            require(record["status"] == status and record["devices"] == M6_HOSTS[platform] and record["limits"].strip()
                    and contract in record["tests"] and any(test.startswith(module[5:].title() +
                        ("Browser" if platform == "Wasm" else platform) + "Test.") for test in record["tests"]), key)
            for test, xml in record["tests"].items():
                require(xml == methods[platform, module, f"io.github.asasa868.dusk.{package}.{test}"], test)
            hosts = [devices.get(r) or matrix["devices"][r] for r in record["devices"]]
            if platform == "Wasm":
                hosts[0] = dict(name=devices["browserRunners"][module], evidence=record["tests"][contract])
            rows.append(dict(id=key, platform=platform, commit=commit, assertion=item["assertion"], hosts=hosts, **record))
    return rows


M7_TESTS = {
    "V01": ("webview.core", "DuskWebViewContractTest.policyRejectsUnsafeSchemes", "通替替"),
    "V02": ("webview.bridge", "DuskWebViewContractTest.bridgeValidatesOriginAndStructure", "通替替"),
    "V03": ("webview.core", "DuskWebViewContractTest.controllerRecoveryAndRelease", "通替替"),
    "V04": ("webview.tabs", "DuskWebViewContractTest.hooksAndOpenerErrors", "通替替"),
    "R07": ("navigation.h5", "H5DestinationTest.allowedBridgeNavigatesAndFinishesThroughR05", "通替替"),
    "X10": ("push.adapter", "PushContractTest.activationZeroRegistration", "通替替"),
    "X11": ("push.client", "PushContractTest.clicksAndRouting", "通替替"),
}
M7_HOSTS = {"Android": ["androidHost", "api26", "api33", "api37"],
            "Desktop": ["desktop", "window"], "Wasm": ["browser", "web"]}
M7_LIMITS = {
    "Android": "模拟器 API 26、33、37；24–25 仅宿主分支；真实厂商推送未接入，使用本地通知与令牌替身；ARTEMIS 不可用，仅 adb 日志与截图",
    "Desktop": "Windows 11 构建机；JCEF 不可用，Skiko Direct3D 异常但窗口可见关闭；桌面托盘、常驻连接与外部浏览器为真实宿主",
    "Wasm": "Chrome 159 无头与本机 159；服务工作线程与点击为真实浏览器，Web Push 订阅缺少服务明确失败；无跨域渲染进程监听",
}
M7_CASES = {"webViewSecurityAndCrash", "pushDeferredClickAndH5", "notificationPermissionAndRealHost"}
M7_DEVICE = {
    "V01": "webViewSecurityAndCrash", "V02": "webViewSecurityAndCrash", "V03": "webViewSecurityAndCrash",
    "V04": "pushDeferredClickAndH5", "R07": "pushDeferredClickAndH5", "X10": "pushDeferredClickAndH5",
    "X11": "notificationPermissionAndRealHost",
}
M7_CLASSES = {
    "DuskWebViewContractTest": ("dusk-webview", "io.github.asasa868.dusk.webview.core"),
    "WebViewAndroidTest": ("dusk-webview", "io.github.asasa868.dusk.webview.core"),
    "WebViewDesktopTest": ("dusk-webview", "io.github.asasa868.dusk.webview.core"),
    "WebViewBrowserTest": ("dusk-webview", "io.github.asasa868.dusk.webview.core"),
    "H5DestinationTest": ("dusk-navigation", "io.github.asasa868.dusk.navigation.h5"),
    "PushContractTest": ("dusk-push", "io.github.asasa868.dusk.push.client"),
    "AndroidPushTest": ("dusk-push", "io.github.asasa868.dusk.push"),
    "PushDesktopTest": ("dusk-push", "io.github.asasa868.dusk.push"),
    "PushBrowserTest": ("dusk-push", "io.github.asasa868.dusk.push"),
}
M7_REQUIRED = {
    "V01": {
        "Android": {"DuskWebViewContractTest.policyRejectsUnsafeSchemes",
                    "DuskWebViewContractTest.pluginFreezesPolicyWithoutKernel",
                    "WebViewAndroidTest.scriptLiteralAndTokenWrapper"},
        "Desktop": {"DuskWebViewContractTest.policyRejectsUnsafeSchemes",
                    "DuskWebViewContractTest.pluginFreezesPolicyWithoutKernel",
                    "WebViewDesktopTest.embeddingUnavailableAndOpenerBlocked"},
        "Wasm": {"DuskWebViewContractTest.policyRejectsUnsafeSchemes",
                 "DuskWebViewContractTest.pluginFreezesPolicyWithoutKernel",
                 "WebViewBrowserTest.policyAndOpener"},
    },
    "V02": {
        "Android": {"DuskWebViewContractTest.bridgeValidatesOriginAndStructure",
                    "WebViewAndroidTest.scriptLiteralAndTokenWrapper"},
        "Desktop": {"DuskWebViewContractTest.bridgeValidatesOriginAndStructure",
                    "WebViewDesktopTest.embeddingUnavailableAndOpenerBlocked"},
        "Wasm": {"DuskWebViewContractTest.bridgeValidatesOriginAndStructure",
                 "WebViewBrowserTest.policyAndOpener"},
    },
    "V03": {
        "Android": {"DuskWebViewContractTest.controllerRecoveryAndRelease",
                    "DuskWebViewContractTest.hooksAndOpenerErrors",
                    "WebViewAndroidTest.scriptLiteralAndTokenWrapper"},
        "Desktop": {"DuskWebViewContractTest.controllerRecoveryAndRelease",
                    "DuskWebViewContractTest.hooksAndOpenerErrors",
                    "WebViewDesktopTest.embeddingUnavailableAndOpenerBlocked"},
        "Wasm": {"DuskWebViewContractTest.controllerRecoveryAndRelease",
                 "DuskWebViewContractTest.hooksAndOpenerErrors",
                 "WebViewBrowserTest.policyAndOpener"},
    },
    "V04": {
        "Android": {"DuskWebViewContractTest.hooksAndOpenerErrors",
                    "WebViewAndroidTest.scriptLiteralAndTokenWrapper"},
        "Desktop": {"DuskWebViewContractTest.hooksAndOpenerErrors",
                    "WebViewDesktopTest.embeddingUnavailableAndOpenerBlocked"},
        "Wasm": {"DuskWebViewContractTest.hooksAndOpenerErrors",
                 "WebViewBrowserTest.policyAndOpener"},
    },
    "R07": {platform: {"H5DestinationTest.intersectHosts",
                       "H5DestinationTest.externalOpenHasNoBridgeAndRecordsResult",
                       "H5DestinationTest.blockedRouteIsRejected",
                       "H5DestinationTest.allowedBridgeNavigatesAndFinishesThroughR05"}
            for platform in TARGETS},
    "X10": {
        "Android": {"PushContractTest.activationZeroRegistration",
                    "PushContractTest.invalidAndReplacedQueueIds",
                    "AndroidPushTest.messageDefaultsAndIdValidation"},
        "Desktop": {"PushContractTest.activationZeroRegistration",
                    "PushContractTest.invalidAndReplacedQueueIds",
                    "PushDesktopTest.parsesDesktopLineJson"},
        "Wasm": {"PushContractTest.activationZeroRegistration",
                 "PushContractTest.invalidAndReplacedQueueIds",
                 "PushBrowserTest.browserCapabilitiesDescribed",
                 "PushBrowserTest.adapterWithoutBackendOrVapidFailsExplicitly"},
    },
    "X11": {
        "Android": {"PushContractTest.clicksAndRouting",
                    "PushContractTest.permissionModel",
                    "AndroidPushTest.androidPermissionThresholds"},
        "Desktop": {"PushContractTest.clicksAndRouting",
                    "PushContractTest.permissionModel",
                    "PushDesktopTest.trayMatchesPermissionMode"},
        "Wasm": {"PushContractTest.clicksAndRouting",
                 "PushContractTest.permissionModel",
                 "PushBrowserTest.browserCapabilitiesDescribed"},
    },
}
# 历史提交按当时的源码目录核对，不能套用当前目录映射。
M7_COMMITS = {
    "V01": ["dusk-webview/src/commonMain/kotlin/io/github/asasa868/dusk/webview/core/DuskSafeWebView.kt"],
    "V02": ["dusk-webview/src/commonMain/kotlin/io/github/asasa868/dusk/webview/bridge/DuskJsBridge.kt"],
    "V03": ["dusk-webview/src/commonMain/kotlin/io/github/asasa868/dusk/webview/core/DuskWebViewController.kt",
            "dusk-webview/src/commonMain/kotlin/io/github/asasa868/dusk/webview/core/DuskWebViewHooks.kt"],
    "V04": ["dusk-webview/src/commonMain/kotlin/io/github/asasa868/dusk/webview/tabs/WebOpener.kt"],
    "R07": ["dusk-navigation/src/commonMain/kotlin/io/github/asasa868/dusk/navigation/h5/DuskH5Destination.kt"],
    "X10": ["dusk-push/src/commonMain/kotlin/io/github/asasa868/dusk/push/adapter/DuskPushChannelAdapter.kt"],
    "X11": ["dusk-push/src/commonMain/kotlin/io/github/asasa868/dusk/push/client/PushClient.kt"],
}
M7_DEVICE_EVENTS = {
    "web started=http://10.0.2.2:18891/fixture/web/view",
    "web finished=http://10.0.2.2:18891/fixture/web/view",
    "device web untrustedFrameRejected=true bridgeAck=true received=main",
    "web crash",
    "device web crashRebuilt=true events=crash,started,finished",
    "DuskM7 preActivation create=0 register=0 tokenReads=0",
    "DuskM7 activated create=1 register=1 token=token-sim",
    "DuskM7 duplicate register=1",
    "DuskM7 click routed=1",
    "DuskM7 repeatClick routed=2 message=1",
    "DuskM7 unregister unregister=1 token=none routed=2",
    "DuskM7 webview embedding=AVAILABLE:none allowed=true blockedFile=false mixed=true sslCancel=true",
    "DuskM7 external disabled=external_browser_disabled blocked=url_blocked",
    "DuskM7 h5 hosts=app.example.com blocked=BLOCKED external=OPEN_EXTERNAL allow=ALLOW",
    "device clickIntent=true",
    'DuskM7 h5 nav payload={"page":"detail"}',
    "DuskM7 h5 outcome=Bridged",
    "DuskM7 h5 finish key=entry payload=ok",
    "DuskM7 h5 outcome=Finished",
    'DuskM7 h5 bridge nav={"ok":true} finish={"ok":true}',
    "DuskM7 h5 decision=ALLOW complete=true",
    "device h5=true",
    "DuskM7 h5 disposed navigated=1 finished=1",
    "device real android token=android-local-vendor-real deliver=Value(value=kotlin.Unit)",
}
M7_DESKTOP_EVENTS = {
    "DuskM7 preActivation create=0 register=0 tokenReads=0",
    "DuskM7 activated create=1 register=1 token=token-sim",
    "DuskM7 duplicate register=1",
    'DuskM7 h5 nav payload={"page":"detail"}',
    "DuskM7 h5 outcome=Bridged",
    "DuskM7 h5 finish key=entry payload=ok",
    "DuskM7 h5 outcome=Finished",
    'DuskM7 h5 bridge nav={"ok":true} finish={"ok":true}',
    "DuskM7 click routed=1",
    "DuskM7 repeatClick routed=2 message=1",
    "DuskM7 unregister unregister=1 token=none routed=2",
    "DuskM7 webview embedding=UNSUPPORTED:jcef_unavailable allowed=true blockedFile=false mixed=true sslCancel=true",
    "DuskM7 external disabled=external_browser_disabled blocked=url_blocked",
    "DuskM7 h5 hosts=app.example.com blocked=BLOCKED external=OPEN_EXTERNAL allow=ALLOW",
    "DuskM7 real desktop tray=true notification=Value(value=kotlin.Unit) connection=1",
    "DuskM7 complete",
    "DuskM7 h5 disposed navigated=1 finished=1",
}
M7_BROWSER_EVENTS = {
    "DuskM7 preActivation create=0 register=0 tokenReads=0",
    "DuskM7 activated create=1 register=1 token=token-sim",
    "DuskM7 duplicate register=1",
    'DuskM7 h5 nav payload={"page":"detail"}',
    "DuskM7 h5 outcome=Bridged",
    "DuskM7 h5 finish key=entry payload=ok",
    "DuskM7 h5 outcome=Finished",
    'DuskM7 h5 bridge nav={"ok":true} finish={"ok":true}',
    "DuskM7 h5 decision=ALLOW complete=true",
    "DuskM7 click routed=1",
    "DuskM7 repeatClick routed=2 message=1",
    "DuskM7 unregister unregister=1 token=none routed=2",
    "DuskM7 webview embedding=AVAILABLE:none allowed=true blockedFile=false mixed=true sslCancel=true",
    "DuskM7 external disabled=external_browser_disabled blocked=url_blocked",
    "DuskM7 h5 hosts=app.example.com blocked=BLOCKED external=OPEN_EXTERNAL allow=ALLOW",
    "DuskM7 real web externalNoGesture=external_requires_gesture",
    "DuskM7 complete",
}


def decode_text(raw):
    try:
        return raw.decode("utf-8")
    except UnicodeDecodeError:
        return raw.decode("gb18030")


def check_m7_platform(key, platform, record):
    _, _, statuses = M7_TESTS[key]
    expected = statuses[list(TARGETS).index(platform)]
    require(record["status"] == expected and record["devices"] == M7_HOSTS[platform]
            and record["limits"] == M7_LIMITS[platform], f"{key} {platform} 证据不符")
    require(isinstance(record["tests"], dict) and set(record["tests"]) == M7_REQUIRED[key][platform],
            f"{key} {platform} 关键用例不符")
    if platform == "Android":
        require(record.get("deviceTest") == "M7DeviceTest." + M7_DEVICE[key], f"{key} 设备断言不符")


def check_m7_browser(web):
    events = web["events"]
    require(re.fullmatch(r"\d+\.\d+\.\d+\.\d+", web["browser"]) and web["secureContext"] is True
            and web["notificationPermission"] == "granted", "网页推送环境不符")
    sw = web["serviceWorker"]
    require(sw["active"] is True and sw["scriptURL"] == "http://127.0.0.1:8080/service-worker.js"
            and sw["scope"] == "http://127.0.0.1:8080/", "服务工作线程未激活")
    require(web["serviceWorkerClicks"] == ["dusk://push/web", "dusk://push/web"], "重复点击未分发")
    require(web["subscriptions"] == {"subscriptions": []}, "网页订阅结果不符")
    require(M7_BROWSER_EVENTS <= set(events) and events[-1] == "DuskM7 complete", "网页旅程事件不全")
    real = [e for e in events if e.startswith("DuskM7 real web sw=")]
    require(len(real) == 1 and "sw=Value(value=http://127.0.0.1:8080/)" in real[0]
            and "describe=sw=true secure=true notification=granted" in real[0]
            and "push=failed:" in real[0] and "code=push_subscribe_failed" in real[0],
            "网页真实订阅或失败结果不符")


def check_m7_devices(evidence, devices, directory):
    require(set(devices) == {"androidHost", "desktop", "api26", "api33", "api37", "window", "web", "browserRunners"},
            "M7 宿主不全")
    require(devices["androidHost"]["name"].startswith("DESKTOP-")
            and devices["desktop"]["name"] == devices["androidHost"]["name"] + " / AWT", "构建机宿主不符")
    package = "io.github.asasa868.dusk.samples.android"
    for name in ("api26", "api33", "api37"):
        device = devices[name]
        serial, avd, fingerprint = device["name"].split(" / ")
        identity = evidence(name + "-device.txt").decode().split()
        require(device["evidence"] == "m7/" + name + ".xml" and identity[0] == fingerprint
                and len(identity) >= 2 and identity[1].startswith("sdk_gphone"), f"{name} 设备身份不符")
        connected = evidence(name + "-connected.log").decode().splitlines()
        require("> Task :androidApp:connectedDebugAndroidTest" in connected
                and any(line.startswith(f"Running tests on devices: {avd}(AVD)") for line in connected)
                and any(line.startswith("BUILD SUCCESSFUL") for line in connected)
                and not any(token in line for line in connected
                            for token in ("BUILD FAILED", "AndroidTestRunner failed", "INSTALL_FAILED")),
                f"{name} 连接测试记录不符")
        raw = evidence(name + ".xml")
        root = ET.fromstring(raw)
        require(root.tag == "testsuites" and root.get("tests") == "3" and root.get("errors") == "0"
                and root.get("failures") == "0" and root.get("skipped") == "0", name)
        suites = root.findall("testsuite")
        require(len(suites) == 1, name)
        suite = suites[0]
        require(suite.get("name") == package + ".M7DeviceTest" and suite.get("tests") == "3"
                and all(suite.get(k) == "0" for k in ("errors", "failures", "skipped")), name)
        cases = suite.findall("testcase")
        require(len(cases) == 3 and {case.get("name") for case in cases} == M7_CASES
                and all(case.get("classname") == package + ".M7DeviceTest" and not list(case) for case in cases),
                name)
        prop = suite.find("./properties/property[@name='device']")
        require(prop is not None and prop.get("value") == serial, f"{name} 设备序列号不符")
        require(evidence(name + ".png").startswith(b"\x89PNG\r\n\x1a\n"), name)
        lines = evidence(name + "-logcat.log").decode().splitlines()
        records = [" ".join(line.split()[7:]) for line in lines if " I DuskM7 " in line]
        require(M7_DEVICE_EVENTS <= set(records), f"{name} 设备事件不全")
        critical = [event for event in M7_DEVICE_EVENTS if event not in {
            "DuskM7 h5 outcome=Bridged", "DuskM7 h5 outcome=Finished",
            "web started=http://10.0.2.2:18891/fixture/web/view",
            "web finished=http://10.0.2.2:18891/fixture/web/view"}]
        require(all(records.count(event) == 1 for event in critical), f"{name} 设备事件重复")
        require(records[-1] == "device real android token=android-local-vendor-real deliver=Value(value=kotlin.Unit)",
                name)
        if name == "api26":
            require("device permission api=26 mode=NOT_REQUIRED calls=0 outcome=Value(value=GRANTED)" in records
                    and not any(event.startswith("device notification denied=") for event in records), name)
        else:
            api = 33 if name == "api33" else 37
            require(f"device permission api={api} mode=REQUIRED calls=1 outcome=Value(value=GRANTED)" in records,
                    name)
            denied = [event for event in records if event.startswith("device notification denied=")]
            require(len(denied) == 1 and "code=notification_unavailable" in denied[0], name)
    require(devices["window"]["evidence"] == "m7/desktop.log"
            and devices["window"]["name"].startswith(devices["desktop"]["name"]), "桌面窗口宿主不符")
    desktop = decode_text(evidence("desktop.log"))
    lines = desktop.splitlines()
    events = [line for line in lines if line.startswith("DuskM7 ")]
    require(M7_DESKTOP_EVENTS <= set(events), "桌面旅程事件不全")
    require(sum(1 for line in events if re.fullmatch(r"DuskM7 window visible=true pid=[1-9][0-9]*", line)) == 1,
            "桌面窗口未可见")
    require("DuskKMP 窗口关闭 CLOSED" in lines and "[SKIKO] error: Render exception" in desktop
            and "RenderException" in desktop, "桌面关闭或渲染异常未记录")
    web = json.loads(evidence("browser.json"))
    require(devices["web"] == dict(name=web["browser"], evidence="m7/browser.json"), "网页宿主不符")
    check_m7_browser(web)
    require(evidence("browser.png").startswith(b"\x89PNG\r\n\x1a\n"), "缺少网页截图")
    require(b"HTTP-01_READY 18891,18892" in evidence("fixture-browser.log"), "浏览器夹具未就绪")


def collect_m7(directory, matrix, files):
    def evidence(name):
        path = directory / "m7" / name
        files.add(path)
        return read(path)

    check_ci(evidence, git("show", "2674c655c3341082e3f9c50e76eb042dd6592d68:.github/workflows/ci.yml"), check_reports=True)
    require(b"EXTERNAL_CONSUMER_GATES_OK" in evidence("external-consumers.log"), "外部消费者失败")
    for name, tasks in {
        "tests": [":dusk-webview:allTests", ":dusk-push:allTests", ":dusk-navigation:allTests"],
        "apps": [":checkAlpha02Dependencies", ":androidApp:assembleDebug", ":desktopApp:installDist",
                 ":composeApp:wasmJsBrowserDevelopmentWebpack"],
        "abi": [":dusk-webview:checkKotlinAbi", ":dusk-push:checkKotlinAbi",
                ":dusk-navigation:checkKotlinAbi", ":dusk-core:checkKotlinAbi"],
        "device-build": [":androidApp:assembleDebug", ":androidApp:assembleDebugAndroidTest"],
    }.items():
        trace = evidence(name + ".log").decode()
        require("BUILD SUCCESSFUL" in trace and "BUILD FAILED" not in trace, name)
        for task in tasks:
            require(any(f"> Task {task}{suffix}" in trace.splitlines()
                        for suffix in ("", " UP-TO-DATE", " FROM-CACHE")), task)
    devices = matrix["m7Devices"]
    check_m7_devices(evidence, devices, directory)
    sw = ROOT / "apps/composeApp/src/wasmJsMain/resources/service-worker.js"
    require(sw.is_file() and b"dusk.click" in read(sw) and b"notificationclick" in read(sw)
            and git("ls-files", "--", sw.relative_to(ROOT).as_posix()), "缺少服务工作线程")
    modules = ["dusk-webview", "dusk-push", "dusk-navigation"]
    methods = platform_methods(matrix, modules, files, devices["browserRunners"],
                               host_names={"Android": devices["androidHost"]["name"],
                                           "Desktop": devices["desktop"]["name"]})
    rows = []
    for item in (row for row in matrix["items"] if row["id"] in M7_TESTS):
        key, commit = item["id"], item["commit"]
        require(set(item["platforms"]) == set(TARGETS) and item["title"].strip() and item["assertion"].strip()
                and re.fullmatch(r"[a-f0-9]{40}", commit), key)
        git("merge-base", "--is-ancestor", commit, "HEAD")
        for path in M7_COMMITS[key]:
            require(git("diff-tree", "--no-commit-id", "--name-only", "-r", commit, "--", path), key)
        for platform, record in item["platforms"].items():
            check_m7_platform(key, platform, record)
            for test, xml in record["tests"].items():
                cls, method = test.split(".", 1)
                require(cls in M7_CLASSES, test)
                module, namespace = M7_CLASSES[cls]
                require(xml == methods[platform, module, namespace + "." + test], test)
            hosts = [devices.get(r) or matrix["devices"][r] for r in record["devices"]]
            if platform == "Wasm":
                hosts[0] = dict(name=devices["browserRunners"][module], evidence=next(iter(record["tests"].values())))
            rows.append(dict(id=key, platform=platform, commit=commit, assertion=item["assertion"],
                             hosts=hosts, **record))
    return rows


M8_TESTS = {
    "T01": ("harness/DuskTestHarness.kt", "dualHarnessesAreIsolatedAndCloseReliably harnessResetAndCloseNoResidual parallelWebPoliciesStayWithTheirHosts harnessRejectsLeakedActiveRuntimeTaskAtClose"),
    "T02": ("fakes/FakeDuskClock.kt", "fakeClockPermissionNetworkAndStore resetDetachesOldReferencesAndClosesObservers"),
    "T03": ("harness/DuskEventRecorder.kt", "eventRecorderVirtualTimeOrderAndTimeout"),
    "X12": ("network/RecordBuffer.kt", "capturesFrameworkTextAndRedactsBeforeBuffer ringBufferEvictsOldestAndClearResetsIds lateInstallAndReleaseDisableCapture metadataKindsAndPreviewBounds directRawClientIsNotObservedAndDisabledConfigSkipsHooks"),
    "X13": ("panel/DuskDebugPanel.kt", "flagsBaseUrlBindingsSnapshotAndFactoryRewrite"),
    "X14": ("data/LocalData.kt", "localDataLimitsMasksAndExportOmitsSecrets"),
}
M8_EXTRA = {
    "T03": ("JUnitRuleAndroidHostTest.ruleCleansUpOnFailure", "JUnitRuleDesktopTest.ruleCleansUpOnFailure",
            "WasmTestingTest.browserRecorderUsesSharedAssertions"),
    "X14": ("DebugAndroidHostTest.debugLifecycleDetachesOnClose", "DebugDesktopDataTest.sqliteRowsLimitsMasksAndExport",
            "DebugBrowserDataTest.indexedDbRowsMaskingLimitAndExport"),
}
M8_PANEL = "DuskM8 panel=true ring=2 late=blocked ports=18891,18892,18891 export=clean"


def check_m8_device(raw, serial, log):
    root = ET.fromstring(raw)
    suite, = root.findall("testsuite")
    cls = "io.github.asasa868.dusk.samples.android.M8DeviceTest"
    require(root.tag == "testsuites" and suite.get("name") == cls and
            suite.find("./properties/property[@name='device']").get("value") == serial, serial)
    for node in (root, suite):
        require(node.get("tests") == "3" and all(node.get(k) == "0" for k in ("failures", "errors", "skipped")), cls)
    cases = suite.findall("testcase")
    require(len(cases) == 3 and all(c.get("classname") == cls and not list(c) for c in cases) and
            {c.get("name") for c in cases} == {"harnessAndFakes", "debugNetworkControlPanel", "localDataAndReleaseDisabled"}, cls)
    for event in ("harness dual=true reset=true closes=2 residual=0", "fakes clock=250 net=online permission=cancelled storeObserved=3",
                  "device network kinds=text,over_limit,binary,event_stream,compressed baseUrl=18892 late=blocked ring=2",
                  "local rows=500 masked=true binary=true exportClean=true releaseDisabled=true"):
        require("DuskM8 " + event in log, event)
    require(re.search(r"DuskM8 panel mounted=true image=[1-9][0-9]+", log), "面板截图缺失")


def check_m8_browser(web):
    require(web["secure"] is True and "HeadlessChrome/" in web["browser"] and web["url"].endswith("/?m8")
            and web["events"] == ["DuskM8 cors=blocked", M8_PANEL], "浏览器安全上下文或跨域断言缺失")
    expected = [(18891, "host"), (18892, "host"), (18891, "host"), (18891, "no-cors"), (18891, "text")]
    require(web["requests"] == [f"http://127.0.0.1:{port}/fixture/debug/{route}" for port, route in expected], "地址切换顺序错误")


def collect_m8(directory, matrix, files):
    def evidence(name):
        path = directory / "m8" / name
        files.add(path)
        return read(path)

    check_ci(evidence, read(ROOT / ".github/workflows/ci.yml"), check_reports=True)
    require(b"EXTERNAL_CONSUMER_GATES_OK" in evidence("external-consumers.log") and
            json.loads(evidence("dependency-gates.json"))["result"] == "通过", "消费者或依赖门禁失败")
    for name, tasks in {
        "tests": [":dusk-testing:allTests", ":dusk-debug:allTests", ":androidApp:assembleRelease",
                  ":composeApp:wasmJsBrowserProductionWebpack", ":desktopApp:installDist"],
        "apps": [":checkAlpha02Dependencies", ":androidApp:assembleDebug", ":desktopApp:installDist",
                 ":composeApp:wasmJsBrowserDevelopmentWebpack"],
        "abi": [f":dusk-{m}:checkKotlinAbi" for m in ("core", "network", "storage", "webview", "testing", "debug")],
        "desktop": [":desktopApp:run", ":composeApp:wasmJsBrowserDevelopmentWebpack"],
    }.items():
        trace = evidence(name + ".log").decode()
        require("BUILD SUCCESSFUL" in trace and "BUILD FAILED" not in trace, name)
        for task in tasks:
            require(any(f"> Task {task}{suffix}" in trace.splitlines() for suffix in ("", " UP-TO-DATE", " FROM-CACHE")), task)
    desktop = evidence("desktop.log").decode()
    require(M8_PANEL in desktop and "DuskM8 window visible=true" in desktop, "缺桌面窗口记录")
    check_m8_browser(json.loads(evidence("browser.json")))
    require(evidence("browser.png").startswith(b"\x89PNG\r\n\x1a\n"), "缺网页截图")
    release = evidence("release.log").decode()
    require("panel=absent hooks=absent records=absent" in release and "Status: ok" in release and
            "force=true recordLogs=0 debugActivity=absent" in release and "does not exist" in release, "缺发布包实查")
    devices = matrix["m8Devices"]
    for api in (26, 33, 37):
        device = devices[f"api{api}"]
        trace = evidence(f"device{api}.log").decode()
        require(device["fingerprint"] == trace.splitlines()[0] and f"std_api{api}(AVD)" in trace
                and "BUILD SUCCESSFUL" in trace and "BUILD FAILED" not in trace, api)
        check_m8_device(evidence(f"api{api}.xml"), device["serial"], evidence(f"api{api}.log").decode("utf-16"))
    modules = ["dusk-testing", "dusk-debug"]
    methods = platform_methods(matrix, modules, files, dict.fromkeys(modules, devices["browser"]),
                               dict.fromkeys(("Android", "Desktop"), devices["host"]))
    rows = []
    for item in (row for row in matrix["items"] if row["id"] in M8_TESTS):
        key, commit = item["id"], item["commit"]
        path, names = M8_TESTS[key]
        module, cls = ("testing", "TestingContractTest") if key.startswith("T") else ("debug", "DebugContractTest")
        source = f"dusk-{module}/src/commonMain/kotlin/io/github/asasa868/dusk/{module}/{path}"
        require(re.fullmatch(r"[a-f0-9]{40}", commit) and item["title"].strip() and item["assertion"].strip(), key)
        git("merge-base", "--is-ancestor", commit, "HEAD")
        require(git("diff-tree", "--no-commit-id", "--name-only", "-r", commit, "--", source), source)
        require(set(item["platforms"]) == set(TARGETS), key)
        for index, platform in enumerate(TARGETS):
            tests = [cls + "." + name for name in names.split()]
            if key in M8_EXTRA:
                tests.append(M8_EXTRA[key][index])
            status = {"X12": "通通替", "X14": "通替替"}.get(key, "通通通")[index]
            record = item["platforms"][platform]
            expected = {test: methods[platform, "dusk-" + module, f"io.github.asasa868.dusk.{module}.{test}"] for test in tests}
            require(record["status"] == status and record["tests"] == expected and record["limits"].strip(), key)
            hosts = ([devices[f"api{api}"] for api in (26, 33, 37)] if platform == "Android" else
                     [devices["host" if platform == "Desktop" else "browser"]])
            rows.append(dict(id=key, platform=platform, commit=commit, assertion=item["assertion"], hosts=hosts, **record))
    return rows


M9_IDS = [f"E{i:02}" for i in range(1, 7)]
M8_ARCHIVE_SHA256 = "6530ac8d4c36e30091397623b9f761d0edbb9f62036fa4df823f1dfe0ef431b7"
M9_BUILD_TASKS = {
    ":allTests", ":checkKotlinAbi", ":checkAlpha02Dependencies", ":androidApp:assembleDebug",
    ":androidApp:assembleRelease", ":androidApp:lint", ":desktopApp:installDist",
    ":composeApp:wasmJsBrowserProductionWebpack", ":samples:recipes:check",
    ":publishAllPublicationsToIsolatedTestRepository",
}
M9_LIBRARIES = {"dusk-" + name for name in (
    "core state logging network starter storage session navigation auth compose telemetry media camera "
    "notification share work update webview push testing debug preset starter-full").split()}
M9_REQUIRED = {
    "E01": {"StartupScenario.measureColdStart"},
    "E02": {"StoreBenchmark.run"},
    "E03": {"RecipePluginCatalogTest.rejectsEmptyAndDuplicateChannels"},
    "E04": {"RecipePluginCatalogTest.delayedPluginsAreRegisteredExplicitly",
            "RecipePluginCatalogTest.simulatedCrashChannelsAreExplicit"},
    "E05": {"WanContractTest." + name for name in (
        "allFiftyThreeRequestsMatchAppendix nullableDataIsAcceptedOnlyForDeclaredOperations "
        "invalidArgumentsNeverReachTransport optionalNullsAreOmittedAndDefaultsCanBeOverridden "
        "sessionBusinessHttpAndMalformedResponsesRemainDistinct networkFailuresPreserveCategoryAndHttpStatus "
        "cancellationPropagatesWithoutBeingConvertedToFailure dynamicReadRejectsForeignEncodedAndSessionDestinations"
    ).split()} | {"ReaderPresenterTest." + name for name in (
        "firstPageSuccessLoadsMoreWithoutDuplicateArticlesAndStopsAtEnd failedNextPageKeepsItemsAndRetriesSamePage "
        "emptyListsAndChangingSearchDoNotReusePreviousResults "
        "sessionExpiryClearsAccountAndPrivateContentWithoutAutomaticWriteRetry "
        "successfulWriteRefreshesFromFirstPageAndFailedWriteIsNeverReplayed "
        "cancelledOldRequestCannotOverwriteCurrentPage cancellingWriteWarnsAboutUnknownOutcomeAndCloseCancelsTransport "
        "historyRejectsUnsafeAddressesAndKeepsLatestHundredUniqueRecords "
        "formValidatesDatesPasswordsNumbersAndWebAddresses sharingAndHierarchicalResponsesBecomeReadableItems "
        "malformedPaginationIsFailureInsteadOfSuccessfulEmptyContent "
        "harmonySectionsArtifactVersionsAndCommentRepliesRemainReadable "
        "fiveHomePagesMatchOriginalConsumerAndRespectPageOrigins"
    ).split()},
    "E06": {"FullPresetTest.independentPlansAndDeferredActivation", "FullPresetTest.rejectsDuplicatesAndInsecureNetwork"},
}
M9_ANDROID_REQUIRED = {
    "E01": {"BaselineProfileGenerator.startupAndHomeScroll", "StartupBenchmark.coldStart",
            "BenchmarkContractTest.startupRejectsInvalidClockValues"},
    "E02": {"KeyValueStoreBenchmark.mmkvAndDataStore"} | {"BenchmarkContractTest." + name for name in (
        "samplesRejectEmptyMismatchedAndNegativeDurations storageRejectsLostWritesAfterReopen "
        "storageRejectsClearThatDoesNotPersist").split()},
}
M9_PENDING = {
    ("E01", "Android"): {"physical-device"},
    ("E02", "Android"): {"physical-device", "page16k"},
    ("E03", "Android"): {"physical-device"},
    ("E04", "Android"): {"vendor-credentials"},
    ("E04", "Desktop"): {"vendor-credentials"},
    ("E04", "Wasm"): {"vendor-credentials"},
    **{("E05", platform): {"real-service-writes"} for platform in TARGETS},
}


def m9_text(raw):
    """识别构建机日志字节序，保留错误内容供门禁判断。"""
    return raw.decode("utf-16" if raw.startswith((b"\xff\xfe", b"\xfe\xff")) else "utf-8-sig")


def contained_file(directory, name):
    """拒绝绝对路径、父目录跳转及越界符号链接。"""
    require(isinstance(name, str), "证据路径必须为字符串")
    relative = Path(name)
    require(isinstance(name, str) and name and "\\" not in name and not relative.is_absolute()
            and ".." not in relative.parts and ":" not in name, f"非法证据路径 {name}")
    path = (directory / relative).resolve()
    require(path.is_relative_to(directory.resolve()), f"证据越界 {name}")
    return path


def m9_junit(raw, *, rejection=False):
    """复算嵌套报告计数，拒绝以汇总成功掩盖失败或跳过。"""
    root = ET.fromstring(raw)
    require(root.tag in {"testsuite", "testsuites"}, "测试报告根节点错误")
    cases = list(root.iter("testcase"))
    require(cases, "测试报告没有执行用例")
    names = {}
    for node in root.iter():
        if node.tag in {"testsuite", "testsuites"}:
            descendants = list(node.iter("testcase"))
            require(int(node.get("tests", "-1")) == len(descendants), "测试计数与实际用例不符")
            for tag, attribute in (("failure", "failures"), ("error", "errors"), ("skipped", "skipped")):
                actual = sum(case.find(tag) is not None for case in descendants)
                require(int(node.get(attribute, "-1")) == actual, f"测试汇总伪成功 {attribute}")
    for case in cases:
        cls, method = case.get("classname", ""), case.get("name", "")
        require(cls and method and case.get("status", "run") == "run", "测试身份缺失或未执行")
        key = cls.split(".")[-1] + "." + method.split("[", 1)[0]
        require(key not in names and case.find("skipped") is None and case.find("error") is None,
                f"重复、跳过或错误用例 {key}")
        failure = case.find("failure")
        if failure is not None:
            reason = " ".join(failure.itertext()) + " " + str(failure.attrib)
            require(rejection and key in {"StartupBenchmark.coldStart", "KeyValueStoreBenchmark.mmkvAndDataStore",
                                         "BaselineProfileGenerator.startup", "BaselineProfileGenerator.startupAndHomeScroll"}
                    and ("EMULATOR" in reason or "需要真实的 16 KB 页环境" in reason),
                    f"不允许的测试失败 {key}")
        names[key] = failure is None
    require(not rejection or not all(names.values()), "环境拒绝报告没有真实拒绝")
    return names


def m9_store(store, engine):
    """核验同一数据集的原始耗时和重开后的持久性。"""
    require(store["schemaVersion"] == 2 and store["engine"] == engine and store["dataset"] == "m9-v1"
            and store["count"] == store["verifiedCount"] == 100
            and all(store[key] is True for key in ("reopened", "removeVerified", "clearReopened"))
            and store["persistenceScope"] == "same-process-reopen", "存储结果缺少真实持久性断言")
    for key in ("writeNs", "readNs"):
        values = store[key]
        require(len(values) == 100 and all(type(value) is int and value >= 0 for value in values), "原始耗时不完整")
    require(all(type(store[key]) is int and store[key] >= 0 for key in ("openNs", "reopenNs")), "重开耗时缺失")


def m9_benchmark(data, platform):
    """独立验证桌面进程和网页导航的采样边界，不能冒充首个呈现帧。"""
    desktop = platform == "Desktop"
    require(platform in {"Desktop", "Wasm"} and data["schemaVersion"] == 2 and data["complete"] is True
            and data["iterationsRequested"] == len(data["samples"]) == 10
            and data["firstPresentedFrame"] == data["page16k"] == "not-measured", "基准样本不全或夸大边界")
    boundary = ("fresh-jvm-uptime-to-host-frame-callback" if desktop else
                "navigation-time-origin-to-host-frame-callback")
    cold = ("new-process-per-sample-os-file-cache-not-cleared" if desktop else
            "fresh-browser-context-and-navigation-shared-browser-process")
    require(data["startupBoundary"] == boundary and data["coldScope"] == cold
            and data["runner"]["os"] and data["runner"]["arch"] and data["runner"]["node"]
            and data["capturedAt"], "基准环境或冷启动边界不符")
    if not desktop:
        require("Chrome/" in data["browser"] and data["url"].endswith("?m9"), "浏览器身份不符")
    identities = set()
    for index, sample in enumerate(data["samples"]):
        require(type(sample["start"]) in {int, float} and math.isfinite(sample["start"])
                and sample["start"] > 0 and sample["index"] == index, "启动原始样本无效")
        identity = sample["pid" if desktop else "targetId"]
        require(identity and identity not in identities, "重复使用进程或网页采样目标")
        identities.add(identity)
        if not desktop:
            require(type(sample["origin"]) in {int, float} and math.isfinite(sample["origin"])
                    and sample["origin"] > 0, "网页导航时间原点缺失")
        m9_store(sample["store"], "SQLite" if desktop else "IndexedDB")


def m9_android_environment(data):
    """保留模拟器与页大小边界，环境信息不能替代兼容性实测。"""
    require(data["schemaVersion"] == 2 and data["capturedAtEpochMs"] > 0 and data["packageBytes"] > 0
            and data["benchmarkPackageBytes"] > 0 and data["fingerprint"] and data["model"]
            and data["sdk"] >= 28 and data["abi"] in data["supportedAbis"]
            and type(data["pageBytes"]) is int and data["pageBytes"] > 0
            and data["page16k"] == ("measured" if data["pageBytes"] == 16384 else "pending")
            and data["page16kScope"] == "runtime-page-size-only"
            and data["native16kCompatibility"] == data["packageSizeComparison"] == "not-measured"
            and data["packageSizeScope"] == "installed-base-and-split-apks", "安卓环境缺失或兼容性冒充通过")


def m9_consumers(data):
    """核对六种消费组合、发布入口和实际反例结果。"""
    require(data["result"] == "通过" and data["matrix"] is True and data["version"], "消费者未执行完整矩阵")
    rows = data["checks"]
    profiles = [row for row in rows if "profile" in row]
    require(len(profiles) == 6 and {row["profile"] for row in profiles} ==
            {"starter", "small", "full", "state", "debug", "testing"}, "消费者组合不全")
    for row in profiles:
        require(row.get("expectedFailure") is False and row.get("exitCode") == 0
                and len(row["android"]) == 2 and {a["variant"] for a in row["android"]} == {"debug", "release"}
                and row["releaseRuntime"]["verified"] is True, "消费者构建或发布入口未通过")
        require(all(re.fullmatch(r"[a-f0-9]{64}", apk["sha256"])
                    and isinstance(apk["permissions"], list) for apk in row["android"]), "消费者制品缺少摘要或权限记录")
    names = {row["name"]: row for row in rows}
    for name in ("consumer-wrong-coordinate", "missing-jvm-artifact", "wrong-module-link"):
        require(names[name]["expectedFailure"] is True, "消费者反例缺失")
    require(names["consumer-wrong-coordinate"]["exitCode"] != 0, "错误坐标冒充拒绝")


def m9_file(raw, spec):
    """摘要一致后继续按证据类型解析内容，不能只看文件存在。"""
    require(re.fullmatch(r"[a-f0-9]{64}", spec["sha256"]) and digest(raw) == spec["sha256"], "证据摘要不一致")
    kind = spec["kind"]
    if kind in {"junit", "junit-rejection"}:
        platform = spec["platform"]
        require(platform in TARGETS and (kind != "junit-rejection" or platform == "Android"), "测试平台声明不符")
        for case in ET.fromstring(raw).iter("testcase"):
            name = case.get("name", "")
            require((platform == "Desktop" and name.endswith("[jvm]"))
                    or (platform == "Wasm" and "[wasmJs, browser, Chrome" in name)
                    or (platform == "Android" and "[" not in name), "测试运行器与平台不符")
        return m9_junit(raw, rejection=kind == "junit-rejection")
    if kind == "gradle":
        trace = m9_text(raw)
        require(re.search(r"^BUILD SUCCESSFUL(?:\s|$)", trace, re.M) and "BUILD FAILED" not in trace
                and "FAILURE: Build failed" not in trace and spec["tasks"], "构建缺少真实成功结果")
        for task in spec["tasks"]:
            require(re.fullmatch(r":[\w:-]+", task) and re.search(
                r"^> Task " + re.escape(task) + r"(?: UP-TO-DATE| FROM-CACHE)?\s*$", trace, re.M),
                f"构建缺少实际任务 {task}")
        return None
    if kind == "json":
        data = json.loads(m9_text(raw))
        check = spec.get("check")
        require(check in {None, "benchmark", "android-environment", "android-storage", "consumers", "dependencies",
                          "reader-journey"},
                "未知结构化证据检查")
        if check == "reader-journey":
            require(spec.get("platform") in READER_PLATFORMS and isinstance(data, dict), "阅读旅程平台或摘要错误")
            return data
        if check == "benchmark":
            m9_benchmark(data, spec["platform"])
            return {"StartupScenario.measureColdStart": True, "StoreBenchmark.run": True}
        if check in {"android-environment", "android-storage"}:
            m9_android_environment(data)
            if check == "android-storage":
                require(data["measurementComplete"] is True and data["evidenceKind"] == "storage-samples"
                        and len(data["stores"]) == 2 and {s["engine"] for s in data["stores"]} == {"MMKV", "DataStore"},
                        "安卓存储对照未完成")
                for store in data["stores"]:
                    m9_store(store, store["engine"])
        if check == "consumers":
            m9_consumers(data)
        if check == "dependencies":
            require(data["result"] == "通过" and data["negativeOptionalModule"] == data["negativeCycle"] == "已拒绝"
                    and set(data["starterExports"]) == {"dusk-core", "dusk-state", "dusk-network", "dusk-logging"},
                    "依赖门禁不全")
        return None
    if kind == "artifact":
        format = spec["format"]
        require(format in {"zip", "wasm", "png", "profile"}, "未知制品格式")
        if format == "zip":
            with zipfile.ZipFile(io.BytesIO(raw)) as archive:
                require(archive.namelist() and archive.testzip() is None, "压缩制品损坏或为空")
                role = spec.get("role")
                if role in {"android-debug", "android-release"}:
                    require("AndroidManifest.xml" in archive.namelist() and "classes.dex" in archive.namelist(),
                            "安卓制品缺少清单或代码")
                if role == "desktop":
                    require("META-INF/MANIFEST.MF" in archive.namelist(), "桌面制品缺少实际入口清单")
        elif format in {"wasm", "png"}:
            require(raw.startswith(b"\0asm\1\0\0\0" if format == "wasm" else b"\x89PNG\r\n\x1a\n"), "制品文件头不符")
        else:
            require(any(re.match(r"[HSPL]*L[^;]+;", line) for line in m9_text(raw).splitlines()), "基线配置没有实际规则")
        return None
    require(kind == "text" and m9_text(raw).strip(), "未知或空文本证据")
    return None


def m9_platform_tests(key, platform):
    """按实现入口固定逐端最低断言集合。"""
    tests = set(M9_REQUIRED[key])
    if platform == "Android" and key in M9_ANDROID_REQUIRED:
        tests = set(M9_ANDROID_REQUIRED[key])
    if key == "E03":
        tests.add("HiltInjectionTest.generatedGraphDeliversToBothSinks" if platform == "Android" else
                  "RecipeHostFailureTest.explicitInjection")
    if key == "E04" and platform != "Android":
        tests.add("RecipeHostFailureTest.brokenDelayedRecipeReturnsFailureCode")
    return tests


def check_m9_row(row, item, specs, parsed):
    """待验必须给出有限原因与已验断言，禁止待验变成跳过门禁的后门。"""
    key, platform = row["id"], row["platform"]
    require(platform in TARGETS and row["limits"].strip() and row["hosts"]
            and all(isinstance(host, str) and host.strip() for host in row["hosts"]), "逐端环境或限制缺失")
    capability = "通" if platform == "Android" or key == "E06" else "替"
    require(row["capability"] == item["platforms"][platform]["status"] == capability, "能力标记不符")
    require(set(item["platforms"][platform]["tests"]) == m9_platform_tests(key, platform), "受版本管理的测试映射不符")
    pending, tests, unverified = row["pending"], row["tests"], row.get("unverifiedTests", {})
    allowed = M9_PENDING.get((key, platform), set())
    required = allowed - ({"physical-device"} if key == "E03" else set())
    if key == "E02" and platform == "Android" and "physical-device" not in pending:
        storage_report = tests.get("KeyValueStoreBenchmark.mmkvAndDataStore")
        require(storage_report in specs and specs[storage_report].get("check") == "android-storage-device",
                "真机存储通过必须关联实际设备证据")
        required -= {"physical-device"}
    require(required <= pending.keys() <= allowed and all(isinstance(reason, str) and reason.strip() for reason in pending.values()),
            "待验原因缺失或超出明确环境限制")
    require(row["verification"] == ("pending" if pending else "passed"), "待验冒充通过")
    require(set(tests).isdisjoint(unverified) and set(tests) | set(unverified) == m9_platform_tests(key, platform),
            "逐端关键测试不全或出现未经约定的测试")
    device_tests = {"BaselineProfileGenerator.startupAndHomeScroll", "StartupBenchmark.coldStart",
                    "KeyValueStoreBenchmark.mmkvAndDataStore", "HiltInjectionTest.generatedGraphDeliversToBothSinks"}
    require(all(test in device_tests and reason == "physical-device" and reason in pending
                and platform == "Android" for test, reason in unverified.items()), "不允许豁免普通契约测试")
    require(row["evidence"] and len(set(row["evidence"])) == len(row["evidence"])
            and set(row["evidence"]) <= specs.keys() and set(tests.values()) <= set(row["evidence"]), "证据引用缺失")
    for test, name in tests.items():
        spec = specs[name]
        require(spec["kind"] in {"junit", "json"} and parsed[name] and parsed[name].get(test) is True,
                f"测试没有真实成功证据 {test}")
        if spec["kind"] == "json":
            require(key in {"E01", "E02"} and spec.get("check") == "benchmark"
                    and spec.get("platform") == platform, "用其他平台基准冒充当前平台")
        else:
            require(spec.get("platform") == platform, f"测试报告平台不符 {platform} {name}")
    if key in {"E01", "E02"} and platform == "Android":
        require(any(specs[name].get("check") == "android-environment" for name in row["evidence"]), "缺少安卓原始环境证据")
    return {**row, "assertion": item["assertion"]}


def m9_consumer_evidence(manifest, folder, parsed):
    """将消费者汇总关联到原始运行日志与四组实际测试报告。"""
    profiles = {"starter", "small", "full", "state", "debug", "testing"}
    records = manifest["consumerEvidence"]
    require(set(records) == profiles, "消费者原始证据组合不全")
    specs = manifest["files"]
    reports = set()
    for profile, record in records.items():
        log = m9_text(read(contained_file(folder, record["log"])))
        runtime = m9_text(read(contained_file(folder, record["runtime"])))
        require(record["log"] in specs and record["runtime"] in specs and "BUILD SUCCESSFUL" in log
                and "BUILD FAILED" not in log and all("DUSK_GRAPH_OK " + profile + " " + target in log
                    for target in ("mobile", "multiplatform")), "消费者依赖图原始证据缺失")
        marker = "DUSK_CONSUMER_" + ("STATE" if profile == "debug" else profile.upper()) + "_OK"
        require("Status: ok" in runtime and marker in runtime and "Error:" not in runtime,
                "消费者压缩发布入口没有实际执行")
        require(set(record["tests"]) == {"AndroidDebug", "AndroidRelease", "Desktop", "Wasm"}, "消费者三端四任务证据不全")
        for target, names in record["tests"].items():
            names = [names] if isinstance(names, str) else names
            require(names and len(set(names)) == len(names) and not reports.intersection(names), "重复使用消费者测试报告")
            reports.update(names)
            methods = set()
            for name in names:
                platform = "Android" if target.startswith("Android") else target
                require(name in specs and specs[name]["kind"] == "junit" and specs[name].get("platform") == platform,
                        "消费者测试报告类型或平台不符")
                methods.update(parsed[name])
            require(any(test.startswith("EntryTest.") for test in methods), "消费者缺少入口测试")
            if profile == "testing":
                require({"TestingConsumerTest." + method for method in (
                    "advancesAndResets", "acceptsZeroAtUpperBound", "rejectsInvalidAdvanceWithoutChangingTime")} <= methods,
                    "消费者缺少测试工具边界断言")
    negatives = manifest["negativeConsumers"]
    expected = {"consumer-wrong-coordinate", "missing-jvm-artifact", "wrong-module-link"}
    require(set(negatives) == expected, "消费者原始拒绝证据不全")
    for name, filename in negatives.items():
        require(filename in specs, "消费者拒绝证据未登记")
        trace = m9_text(read(contained_file(folder, filename)))
        if name == "consumer-wrong-coordinate":
            require("BUILD FAILED" in trace and "99.99.99-missing" in trace, "错误坐标没有真实失败")
        else:
            require("dusk-network" in trace and ("制品阶段" if name == "missing-jvm-artifact" else "变体链接阶段") in trace,
                    "消费者完整性错误缺少实际定位")


def m9_reader_evidence(manifest, folder, parsed):
    """复算传输证据并绑定人工界面审计，传输成功不代替完整界面通过。"""
    specs = manifest["files"]
    summaries = {name: spec for name, spec in specs.items() if spec.get("check") == "reader-journey"}
    require(len(summaries) == 3 and {spec.get("platform") for spec in summaries.values()} == set(READER_PLATFORMS),
            "阅读旅程必须有三端独立传输摘要及界面审计")
    rows = {row["platform"]: row for row in manifest["rows"] if row["id"] == "E05"}
    results = {}
    for name, spec in summaries.items():
        platform = spec["platform"]
        events_name, audit_name = spec.get("events"), spec.get("uiAudit")
        require(isinstance(events_name, str) and isinstance(audit_name, str)
                and len({name, events_name, audit_name}) == 3
                and Path(events_name).parent == Path(audit_name).parent == Path(name).parent,
                "阅读旅程摘要、事件和界面审计必须同目录独立保存")
        require(events_name in specs and specs[events_name]["kind"] == "text"
                and audit_name in specs and specs[audit_name]["kind"] == "json"
                and {name, events_name, audit_name} <= set(rows[platform]["evidence"]),
                "阅读旅程缺少登记的原始事件、界面审计或 E05 引用")
        events = [json.loads(line) for line in m9_text(read(contained_file(folder, events_name))).splitlines() if line.strip()]
        require(events and all(isinstance(event, dict) and type(event.get("sequence")) is int
                               and event["sequence"] > 0 for event in events)
                and all(before["sequence"] < after["sequence"] for before, after in zip(events, events[1:])),
                "阅读旅程原始事件必须为依序且不重复的对象")
        expected = reader_journey.validate_events(events, READER_PLATFORMS[platform])
        require(expected["passed"] is True and json.dumps(parsed[name], sort_keys=True) == json.dumps(expected, sort_keys=True),
                "阅读旅程摘要与原始事件不符或传输未通过")
        audit = json.loads(m9_text(read(contained_file(folder, audit_name))))
        require(audit["schemaVersion"] == 1 and audit["platform"] == READER_PLATFORMS[platform]
                and audit["scope"] == "local-fixture-ui" and audit["productionServiceVerified"] is False
                and isinstance(audit["limitations"], list) and audit["limitations"]
                and all(isinstance(limit, str) and limit.strip() for limit in audit["limitations"]),
                "阅读界面审计必须声明逐端范围和线上未验证边界")
        steps = audit["steps"]
        require(isinstance(steps, list) and len(steps) == 9
                and all(isinstance(step, dict) and type(step.get("step")) is int for step in steps)
                and {step["step"] for step in steps} == set(range(1, 10)), "阅读界面审计必须覆盖九步并标记缺口")
        for step in steps:
            evidence = step["evidence"]
            status = step["verification"]
            require(status in {"passed", "partial", "unverified"}
                    and isinstance(step["observation"], str) and step["observation"].strip()
                    and isinstance(evidence, list) and all(isinstance(ref, str) for ref in evidence)
                    and len(set(evidence)) == len(evidence) and set(evidence) <= specs.keys(),
                    "阅读界面步骤缺少结论、观察或已登记证据")
            require(status == "unverified" or any(specs[ref].get("kind") == "artifact"
                    and specs[ref].get("format") == "png" for ref in evidence), "阅读界面已审步骤缺少实际截图")
        status = "passed" if all(step["verification"] == "passed" for step in steps) else "partial"
        require(audit["verification"] == status, "传输通过不能冒充完整界面验收通过")
        results[platform] = dict(transportVerification="passed", uiVerification=status, uiAudit=audit_name)
    return results


def m9_android_storage_device_evidence(manifest, folder, parsed):
    """将真机单项存储成功与同批环境和原始样本绑定。"""
    specs = manifest["files"]
    report_name = "device-real/junit/KeyValueStoreBenchmark.xml"
    environment_name = "device-real/benchmark/m9-storage-environment.json"
    storage_name = "device-real/benchmark/m9-storage.json"
    summary_name = "device-real/junit/instrument-summary.xml"
    names = (report_name, environment_name, storage_name, summary_name)
    require(all(name in specs for name in names), "缺少真机存储单项、环境、原始样本或汇总失败旁证")
    report_spec = specs[report_name]
    require(report_spec.get("kind") == "junit" and report_spec.get("platform") == "Android"
            and report_spec.get("check") == "android-storage-device"
            and report_spec.get("environment") == environment_name
            and report_spec.get("storage") == storage_name
            and report_spec.get("failureSummary") == summary_name
            and parsed[report_name] == {"KeyValueStoreBenchmark.mmkvAndDataStore": True},
            "真机存储报告未绑定专用证据或不是单项成功")
    report = ET.fromstring(m9_text(read(contained_file(folder, report_name))))
    require(report.get("hostname") == "OPPO-PESM10-api31" and report.get("tests") == "1"
            and report.get("failures") == report.get("errors") == report.get("skipped") == "0",
            "E02 单项成功报告设备身份或计数不符")
    environment = json.loads(m9_text(read(contained_file(folder, environment_name))))
    storage = json.loads(m9_text(read(contained_file(folder, storage_name))))
    require(specs[environment_name].get("kind") == specs[storage_name].get("kind") == "json"
            and specs[environment_name].get("check") == "android-environment"
            and specs[storage_name].get("check") == "android-storage"
            and environment["evidenceKind"] == "environment-only"
            and storage["evidenceKind"] == "storage-samples"
            and environment["fingerprint"] == storage["fingerprint"]
            and environment["fingerprint"].startswith("OPPO/PESM10/")
            and environment["capturedAtEpochMs"] == storage["capturedAtEpochMs"]
            and environment["benchmarkSuppressErrors"] == ""
            and environment["pageBytes"] == storage["pageBytes"] == 4096
            and environment["page16k"] == storage["page16k"] == "pending"
            and storage["measurementComplete"] is True,
            "E02 真机身份、无抑错参数或同批存储样本不符")
    summary = ET.fromstring(read(contained_file(folder, summary_name)))
    cases = list(summary.iter("testcase"))
    failed = {case.get("classname", "").split(".")[-1] + "." + case.get("name", "")
              for case in cases if case.find("failure") is not None}
    require(specs[summary_name].get("kind") == "text" and len(cases) == 12
            and failed == {"BaselineProfileGenerator.startup", "BaselineProfileGenerator.startupAndHomeScroll",
                           "StartupBenchmark.coldStart"}, "真机失败汇总未如实保留 E01 三项失败")


def m9_build_tasks(selector):
    """根选择器由各子项目执行，不能要求并不存在的根聚合任务。"""
    if selector in {":allTests", ":checkKotlinAbi", ":publishAllPublicationsToIsolatedTestRepository"}:
        modules = M9_LIBRARIES
        if selector == ":allTests":
            modules = (modules - {"dusk-starter", "dusk-starter-full"}) | {"composeApp", "samples:recipes"}
        return {":" + module + selector for module in modules}
    return {selector}


def collect_m9(directory, matrix):
    """复核不可改写的前期归档，再逐文件解析本期清单。"""
    archive = directory / "M8.json"
    archive_raw = read(archive)
    require(digest(archive_raw) == M8_ARCHIVE_SHA256 == matrix["m9Evidence"]["previousArchiveSha256"], "历史归档摘要不一致")
    previous = json.loads(archive_raw)
    expected_ids = [item["id"] for item in matrix["items"] if item["id"] not in M9_IDS]
    require(len(expected_ids) == 82 and len(previous["rows"]) == 246 and
            [(r["id"], r["platform"]) for r in previous["rows"]] ==
            [(key, platform) for key in expected_ids for platform in TARGETS], "历史结论不全")
    files = dict(previous["files"])
    for name, sha in files.items():
        require(digest(read(contained_file(ROOT, name))) == sha, f"历史证据摘要不一致 {name}")
    files[archive.relative_to(ROOT).as_posix()] = digest(archive_raw)
    folder = directory / "m9"
    manifest_path = folder / "manifest.json"
    raw = read(manifest_path)
    manifest = json.loads(raw)
    require(manifest["schemaVersion"] == 1 and manifest["files"], "本期证据清单为空或版本错误")
    files[manifest_path.relative_to(ROOT).as_posix()] = digest(raw)
    specs, parsed = manifest["files"], {}
    for name, spec in specs.items():
        path = contained_file(folder, name)
        require(path != manifest_path.resolve(), "清单不能自证")
        content = read(path)
        parsed[name] = m9_file(content, spec)
        files[path.relative_to(ROOT).as_posix()] = digest(content)
    if any(spec.get("check") == "android-storage-device" for spec in specs.values()):
        m9_android_storage_device_evidence(manifest, folder, parsed)
    builds = manifest["builds"]
    require(M9_BUILD_TASKS <= builds.keys(), "全量构建任务证据不全")
    for task, name in builds.items():
        require(name in specs and specs[name]["kind"] == "gradle"
                and m9_build_tasks(task) <= set(specs[name]["tasks"]), f"缺少任务证据 {task}")
    for check in ("dependencies", "consumers"):
        require(any(spec.get("kind") == "json" and spec.get("check") == check for spec in specs.values()),
                f"缺少 {check} 结构化门禁")
    for role, format in (("android-debug", "zip"), ("android-release", "zip"), ("desktop", "zip"), ("web", "wasm")):
        require(any(spec.get("kind") == "artifact" and spec.get("role") == role and spec.get("format") == format
                    for spec in specs.values()), f"缺少本期实际发行制品 {role}")
    artifacts = {spec["sha256"] for spec in specs.values() if spec["kind"] == "artifact" and spec["format"] == "zip"}
    for name, spec in specs.items():
        if spec.get("check") == "consumers":
            consumers = json.loads(m9_text(read(contained_file(folder, name))))
            require(all(apk["sha256"] in artifacts for row in consumers["checks"] if "profile" in row
                        for apk in row["android"]), "消费者制品摘要没有对应原始安装包")
    rows = manifest["rows"]
    m9_consumer_evidence(manifest, folder, parsed)
    require(len(rows) == 18 and {(r["id"], r["platform"]) for r in rows} ==
            {(key, platform) for key in M9_IDS for platform in TARGETS}, "本期必须六项三端十八行")
    items = {item["id"]: item for item in matrix["items"] if item["id"] in M9_IDS}
    indexed = {(row["id"], row["platform"]): row for row in rows}
    checked = [check_m9_row(indexed[key, platform], items[key], specs, parsed)
               for key in M9_IDS for platform in TARGETS]
    reader_results = m9_reader_evidence(manifest, folder, parsed)
    for row in checked:
        if row["id"] == "E05":
            row.update(reader_results[row["platform"]])
    all_rows = previous["rows"] + checked
    require(len(all_rows) == 264, "最终能力结论必须二百六十四行")
    return {**revision(), "rows": all_rows, "files": files}


def collect(directory, through="M1"):
    matrix = json.loads(read(ROOT / "gradle/alignment.json"))
    milestones = {"M1": IDS, "M2": IDS + M2_IDS, "M3": IDS + M2_IDS + M3_IDS}
    milestones["M4"] = milestones["M3"] + list(M4_TESTS)
    milestones["M5"] = milestones["M4"] + list(M5_TESTS)
    milestones["M6"] = milestones["M5"] + list(M6_TESTS)
    milestones["M7"] = milestones["M6"] + list(M7_TESTS)
    milestones["M8"] = milestones["M7"] + list(M8_TESTS)
    milestones["M9"] = milestones["M8"] + M9_IDS
    expected = milestones[matrix["milestone"]]
    require(matrix["platforms"] == list(TARGETS) and [row["id"] for row in matrix["items"]] == expected
            and len(milestones[through]) <= len(expected), "编号或平台不全")
    if through == "M9":
        return collect_m9(directory, matrix)
    files = set()
    tests = {}
    devices = {}
    runners = {}
    for platform, task in TARGETS.items():
        for module in ("core", "state", "logging", "starter"):
            folder = test_results(f"dusk-{module}") / task
            reports = sorted(folder.glob("TEST-*.xml"))
            require(reports, folder)
            for path in reports:
                files.add(path)
                for case in junit(path):
                    name = case.get("name")
                    if platform == "Wasm":
                        require("[wasmJs, browser, Chrome" in name, path)
                        runners[platform] = name.split("[")[-1].rstrip("]")
                    if platform == "Desktop":
                        require(name.endswith("[jvm]"), path)
                    cls = case.get("classname").split(".")[-1]
                    key = module + "/" + cls + "." + name.split("[")[0]
                    tests[platform, key] = path
                    if platform != "Wasm" and platform not in runners:
                        runners[platform] = task + " / " + ET.parse(path).getroot().attrib["hostname"]
    window = tests["Desktop", "core/DesktopPlatformTest.lastWindowClosesHost"]
    require(b"Dusk desktop window disposed CLOSED" in read(window), "桌面无实际窗口关闭记录")
    desktop_log = directory / "desktop-exit.log"
    trace = read(desktop_log).decode()
    require("DuskKMP visible" in trace and "窗口关闭 CLOSED" in trace and
            "Exception" not in trace and "Error was captured" not in trace, "桌面宿主退出异常")
    files.add(desktop_log)
    devices["Desktop"] = ET.parse(window).getroot().attrib["hostname"] + " / AWT"
    android = directory / "android"
    devices["Android"] = recovery(android / "recovery")
    devices["Wasm"] = browser(directory / "browser")
    for path in [android / "platform.xml", android / "journey2/instrumentation-results.xml"]:
        files.add(path)
        for case in junit(path):
            cls = case.get("classname")
            require(cls.startswith("io.github.asasa868.dusk.samples.android."), path)
            tests["Android", "device/" + cls.split(".")[-1] + "." + case.get("name")] = path
    platform_log = read(android / "platform.log")
    encoding = "utf-16" if platform_log.startswith((b"\xff\xfe", b"\xfe\xff")) else "utf-8"
    require("OK (2 tests)" in platform_log.decode(encoding), "设备测试未完成")
    journey = json.loads(read(android / "journey2/result.json"))
    require(("Android", "device/AndroidJourneyTest.realControlsRecoverCancelAndReleaseHost") in tests and
            journey["result"] == "通过" and len(journey["checkpoints"]) == 10 and
            journey["afterNormalHostExit"]["terminalLogs"] == 7 and
            journey["afterNormalHostExit"]["after"]["connections"] == 0, "安卓旅程未通过")
    for folder in [android / "recovery", android / "journey2", directory / "browser"]:
        files.update(p for p in folder.iterdir() if p.is_file() and p.stat().st_size)
    files.add(android / "platform.log")
    dependency = ROOT / "build/reports/alpha02/dependency-gates.json"
    graph = json.loads(read(dependency))
    require(graph["result"] == "通过" and set(graph["desktopSources"]) >= {"dusk-core", "dusk-state"} and
            graph["negativeOptionalModule"] == graph["negativeCycle"] == "已拒绝" and
            set(graph["starterExports"]) == {"dusk-core", "dusk-state", "dusk-network", "dusk-logging"}, dependency)
    files.add(dependency)
    web = ROOT / "apps/composeApp/build/kotlin-webpack/wasmJs/developmentExecutable"
    wasm = list(web.glob("*.wasm"))
    require(wasm and all(read(path).startswith(b"\0asm") for path in wasm), web)
    files.update(wasm)
    jars = list((ROOT / "apps/desktopApp/build/install/desktopApp/lib").glob("desktopApp-*.jar"))
    require(len(jars) == 1 and read(jars[0]).startswith(b"PK"), "桌面发行包缺失或有歧义")
    files.update(jars)
    files.update([web / "composeApp.js", ROOT / "apps/desktopApp/build/install/desktopApp/bin/desktopApp",
                  ROOT / "apps/androidApp/build/outputs/apk/debug/androidApp-debug.apk",
                  ROOT / "apps/androidApp/build/outputs/apk/androidTest/debug/androidApp-debug-androidTest.apk"])
    rows = []
    for item in matrix["items"][:len(IDS)]:
        require(item["assertion"].strip() and item["title"].strip(), item["id"])
        for platform in TARGETS:
            names = list(item["tests"])
            if "platformTests" in item:
                names.append(item["platformTests"][platform])
            require(names and devices[platform].strip(), item["id"])
            evidence = {name: tests[platform, name].relative_to(ROOT).as_posix() for name in names}
            rows.append(dict(id=item["id"], platform=platform, runner=runners[platform], host=devices[platform],
                             assertion=item["assertion"], tests=evidence))
    if through in {"M2", "M3", "M4", "M5", "M6", "M7", "M8"}:
        rows.extend(collect_m2(directory, matrix, files))
    if through in {"M3", "M4", "M5", "M6", "M7", "M8"}:
        rows.extend(collect_m3(directory, matrix, files))
    if through in {"M4", "M5", "M6", "M7", "M8"}:
        rows.extend(collect_m4(directory, matrix, files))
    if through in {"M5", "M6", "M7", "M8"}:
        rows.extend(collect_m5(directory, matrix, files))
    if through in {"M6", "M7", "M8"}:
        rows.extend(collect_m6(directory, matrix, files))
    if through in {"M7", "M8"}:
        rows.extend(collect_m7(directory, matrix, files))
    if through == "M8":
        rows.extend(collect_m8(directory, matrix, files))
    return {**revision(), "rows": rows,
            "files": {path.relative_to(ROOT).as_posix(): digest(read(path)) for path in sorted(files)}}


def verify(expected, current):
    for key in ("commit", "sources", "rows", "files"):
        require(current[key] and current[key] == expected[key], f"归档不一致 {key}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--through", required=True, choices=[f"M{i}" for i in range(1, 10)])
    parser.add_argument("--evidence", required=True, type=Path)
    parser.add_argument("--record", action="store_true", help="核对原始结果后保存当前提交和证据摘要")
    args = parser.parse_args()
    directory = args.evidence.resolve()
    path = directory / f"{args.through}.json"
    current = collect(directory, args.through)
    if args.record:
        path.write_text(json.dumps(current, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    verify(json.loads(read(path)), current)
    count = len(current["rows"])
    print(f"{args.through} OK {count // 3} × 3 = {count}  commit={current['commit']}  sources={current['sources']}")
    if args.through == "M9":
        pending = [row for row in current["rows"] if row.get("verification") == "pending"]
        print(f"证据完整性通过；本期待验 {len(pending)} 行，待验不计为能力验证通过")
        reader = [row for row in current["rows"] if row["id"] == "E05"]
        partial = sum(row["uiVerification"] == "partial" for row in reader)
        print(f"阅读旅程三端传输通过；界面完整 {3 - partial} 端、部分完成 {partial} 端，线上服务写入仍待验")


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, TypeError, AttributeError, KeyError, IndexError, ET.ParseError,
            zipfile.BadZipFile, subprocess.CalledProcessError) as error:
        sys.exit(f"对齐核对失败 {error}")
