#!/usr/bin/env python3
"""逐期累计核对原始结果。归档时加 --record，复核时只读归档并重算摘要。"""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
TARGETS = {"Android": "testAndroidHostTest", "Desktop": "jvmTest", "Wasm": "wasmJsBrowserTest"}
IDS = [f"C{i:02}" for i in range(1, 16)] + ["F01", "F02", "F03"]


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
    workflow = read(ROOT / ".github/workflows/ci.yml").decode().splitlines()
    for job in ("common-and-wasm", "external-consumers", "android", "desktop"):
        start = workflow.index(f"  {job}:")
        cmd = next((line[line.index("./gradlew "):] for line in workflow[start:] if "./gradlew " in line), None)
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
            folder = ROOT / f"dusk-{module}/build/test-results" / task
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
                    tests[platform, key] = (runner, str(path.relative_to(ROOT)))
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
    for item in matrix["items"][len(IDS):]:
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
                require(report == actual and (runner == "androidDevice" or report.startswith(f"dusk-{module}/")), test)
                runners.add(runner)
            if platform == "Wasm" and key == "S02":
                runners.add("quota")
            require(sorted(record["devices"]) == sorted(runners), key)
            rows.append(dict(id=key, platform=platform, commit=commit, assertion=item["assertion"],
                             hosts=[devices[r] for r in sorted(runners)], **record))
    return rows


def collect(directory, through="M1"):
    matrix = json.loads(read(ROOT / "gradle/alignment.json"))
    expected = {"M1": IDS, "M2": IDS + M2_IDS}[matrix["milestone"]]
    require(matrix["platforms"] == list(TARGETS) and [row["id"] for row in matrix["items"]] == expected
            and (through == "M1" or matrix["milestone"] == through), "编号或平台不全")
    files = set()
    tests = {}
    devices = {}
    runners = {}
    for platform, task in TARGETS.items():
        for module in ("core", "state", "logging", "starter"):
            folder = ROOT / f"dusk-{module}/build/test-results" / task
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
    web = ROOT / "composeApp/build/kotlin-webpack/wasmJs/developmentExecutable"
    wasm = list(web.glob("*.wasm"))
    require(wasm and all(read(path).startswith(b"\0asm") for path in wasm), web)
    files.update(wasm)
    jars = list((ROOT / "desktopApp/build/install/desktopApp/lib").glob("desktopApp-*.jar"))
    require(len(jars) == 1 and read(jars[0]).startswith(b"PK"), "桌面发行包缺失或有歧义")
    files.update(jars)
    files.update([web / "composeApp.js", ROOT / "desktopApp/build/install/desktopApp/bin/desktopApp",
                  ROOT / "androidApp/build/outputs/apk/debug/androidApp-debug.apk",
                  ROOT / "androidApp/build/outputs/apk/androidTest/debug/androidApp-debug-androidTest.apk"])
    rows = []
    for item in matrix["items"][:len(IDS)]:
        require(item["assertion"].strip() and item["title"].strip(), item["id"])
        for platform in TARGETS:
            names = list(item["tests"])
            if "platformTests" in item:
                names.append(item["platformTests"][platform])
            require(names and devices[platform].strip(), item["id"])
            evidence = {name: str(tests[platform, name].relative_to(ROOT)) for name in names}
            rows.append(dict(id=item["id"], platform=platform, runner=runners[platform], host=devices[platform],
                             assertion=item["assertion"], tests=evidence))
    if through == "M2":
        rows.extend(collect_m2(directory, matrix, files))
    return {**revision(), "rows": rows,
            "files": {str(path.relative_to(ROOT)): digest(read(path)) for path in sorted(files)}}


def verify(expected, current):
    for key in ("commit", "sources", "rows", "files"):
        require(current[key] and current[key] == expected[key], f"归档不一致 {key}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--through", required=True, choices=["M1", "M2"])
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


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, TypeError, AttributeError, KeyError, IndexError, ET.ParseError, subprocess.CalledProcessError) as error:
        sys.exit(f"对齐核对失败 {error}")
