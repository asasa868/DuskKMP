"""按隔离候选坐标运行仓外消费者，并验证制品与错误配置门禁。"""

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
import zipfile


MODULES = ("dusk-core", "dusk-state", "dusk-logging", "dusk-network", "dusk-starter")
PROFILES = ("starter", "small", "full", "state", "debug", "testing")
MATRIX_MODULES = tuple("dusk-" + name for name in (
    "core", "state", "logging", "network", "starter", "starter-full", "compose",
    "storage", "session", "navigation", "auth", "telemetry", "media", "camera",
    "notification", "share", "work", "update", "webview", "push", "preset", "debug", "testing",
))


def require(condition, message):
    """将未满足的门禁条件转为明确失败。"""
    if not condition:
        raise AssertionError(message)


def consumer_build_scripts(root):
    """列出消费者源码配置，排除构建目录与 macOS AppleDouble 旁车。"""
    source = root / "samples/consumer"
    for path in source.rglob("*.gradle.kts"):
        relative = path.relative_to(source)
        if path.name.startswith("._") or any(part in {"build", ".gradle"} for part in relative.parts):
            continue
        yield path


def candidate_version(root):
    """从发布工程唯一的根版本入口读取默认候选版本。"""
    versions = re.findall(r'^\s*version\s*=\s*"([^"]+)"\s*$', (root / "build.gradle.kts").read_text(encoding="utf-8"), re.MULTILINE)
    require(len(versions) == 1, "候选版本阶段：根工程必须有唯一版本入口")
    require(re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._+-]*", versions[0]), "候选版本格式不合法")
    return versions[0]


def bash_executable():
    """微软系统固定使用原生工具链，拒绝误入子系统。"""
    if sys.platform == "win32":
        executable = Path("C:/Program Files/Git/bin/bash.exe")
        require(executable.is_file(), "消费者执行阶段：缺少指定的原生命令解释器 " + str(executable))
        return str(executable)
    executable = shutil.which("bash")
    require(executable, "消费者执行阶段：缺少命令解释器")
    return executable


def integrity(repository, version=None, modules=MODULES):
    """校验当前候选的三端元数据、依赖坐标和实际文件。"""
    version = version or candidate_version(Path(__file__).resolve().parent.parent)
    group = repository / "io/github/asasa868"
    for module in modules:
        path = group / module / version / (module + "-" + version + ".module")
        require(path.is_file(), module + " 元数据阶段：缺少根 .module")
        root = json.loads(path.read_text(encoding="utf-8"))
        platforms = {row.get("attributes", {}).get("org.jetbrains.kotlin.platform.type") for row in root["variants"]}
        require({"jvm", "androidJvm", "wasm"}.issubset(platforms), module + " 变体阶段：缺少活跃平台")
        for platform, extension in (("jvm", ".jar"), ("androidJvm", ".aar"), ("wasm", ".klib")):
            variants = [variant for variant in root["variants"] if variant.get("attributes", {}).get("org.jetbrains.kotlin.platform.type") == platform]
            links = [variant["available-at"] for variant in variants if "available-at" in variant]
            require(links, module + " 变体链接阶段：缺少平台链接 " + platform)
            for link in links:
                target = (path.parent / link["url"]).resolve()
                require(target.is_relative_to(repository.resolve()) and target.is_file(), path.name + " 变体链接阶段：缺少 " + link["url"])
                metadata = json.loads(target.read_text(encoding="utf-8"))
                require(any(item["url"].endswith(extension) and item.get("size", 0) > 0
                            for variant in metadata.get("variants", [])
                            if variant.get("attributes", {}).get("org.gradle.category") != "documentation"
                            for item in variant.get("files", [])), module + " 制品阶段：缺少平台归档 " + platform)
    paths = [path for path in group.glob("*/" + version + "/*.module")]
    for path in paths:
        metadata = json.loads(path.read_text(encoding="utf-8"))
        for variant in metadata.get("variants", []):
            link = variant.get("available-at")
            if link:
                target = (path.parent / link["url"]).resolve()
                require(target.is_relative_to(repository.resolve()) and target.is_file(), path.name + " 变体链接阶段：缺少 " + link["url"])
                require(link.get("version") == version and target.parent.name == version, path.name + " 变体链接阶段：候选版本混用")
            for dependency in variant.get("dependencies", []):
                if dependency.get("group") == "io.github.asasa868":
                    selected = dependency.get("version", {}).get("requires")
                    require(selected == version, path.name + " 依赖阶段：候选版本混用")
                    module = dependency["module"]
                    require((group / module / version / (module + "-" + version + ".module")).is_file(),
                            path.name + " 依赖阶段：缺少候选模块 " + module)
            for item in variant.get("files", []):
                target = (path.parent / item["url"]).resolve()
                require(target.is_relative_to(repository.resolve()) and target.is_file(), path.name + " 制品阶段：缺少 " + item["url"])
                require(target.stat().st_size == item["size"], path.name + " 制品阶段：文件大小不符 " + item["url"])
                require(hashlib.sha256(target.read_bytes()).hexdigest() == item.get("sha256"), path.name + " 制品阶段：校验不符 " + item["url"])


def execute(root, repository, evidence, name, tasks, expected=True, version=None):
    """显式传入候选坐标并将完整执行命令与输出留痕。"""
    version = version or candidate_version(root)
    command = [bash_executable(), (root / "gradlew").as_posix(), "-p", (root / "samples/consumer").as_posix(), "-PduskTestRepository=" + repository.as_posix(), "-PduskCandidateVersion=" + version, "-Pksp.incremental=false", "-Pkotlin.incremental=false", "-Dorg.gradle.jvmargs=-Xmx3g -Dfile.encoding=UTF-8", "--no-configuration-cache", "--console=plain", "--max-workers=3", "--no-daemon"] + tasks
    with (evidence / (name + ".log")).open("w", encoding="utf-8") as log:
        log.write("命令：" + repr(command) + "\n")
        log.flush()
        process = subprocess.Popen(command, cwd=root, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace")
        for line in process.stdout:
            print(line, end="", flush=True)
            log.write(line)
            log.flush()
        code = process.wait()
    require((code == 0) == expected, name + " 执行阶段：退出码不符合预期 " + str(code))
    return {"name": name, "exitCode": code, "expectedFailure": not expected}


def android_analyzer(explicit):
    """定位用于检查最终应用包的官方分析工具。"""
    if explicit:
        require(explicit.is_file(), "安卓制品阶段：指定的包分析器不存在")
        return explicit
    found = shutil.which("apkanalyzer")
    if found:
        return Path(found)
    for key in ("ANDROID_SDK_ROOT", "ANDROID_HOME"):
        if os.environ.get(key):
            sdk = Path(os.environ[key])
            for name in ("apkanalyzer", "apkanalyzer.bat"):
                candidates = sorted(sdk.glob("cmdline-tools/*/bin/" + name))
                if candidates:
                    return candidates[-1]
    raise AssertionError("安卓制品阶段：缺少包分析器，请设置安卓开发工具包路径或传入 --apkanalyzer")


def successful_tests(directory, names):
    """要求指定消费者测试确实执行成功，拒绝空任务和跳过结果。"""
    cases = []
    for path in directory.rglob("TEST-*.xml"):
        suite = ET.parse(path).getroot()
        require(all(int(node.get(attribute, "0")) == 0 for node in suite.iter() if node.tag in ("testsuite", "testsuites")
                    for attribute in ("failures", "errors", "skipped")), str(directory) + " 测试阶段：缺少成功执行的完整测试集")
        cases.extend(suite.iter("testcase"))
    require(all(not any(case.find(tag) is not None for tag in ("failure", "error", "skipped")) for case in cases),
            str(directory) + " 测试阶段：缺少成功执行的完整测试集")
    for name in names:
        selected = [case for case in cases if case.get("classname") == "consumer." + name
                    or case.get("classname", "").endswith(".consumer." + name)]
        require(selected and all(not any(case.find(tag) is not None for tag in ("failure", "error", "skipped")) for case in selected),
                str(directory) + " 测试阶段：缺少成功执行的 " + name)
        if name == "TestingConsumerTest":
            require({"advancesAndResets", "acceptsZeroAtUpperBound", "rejectsInvalidAdvanceWithoutChangingTime"} <=
                    {case.get("name", "").split("[", 1)[0] for case in selected},
                    str(directory) + " 测试阶段：缺少成功执行的测试工具边界用例")


def declared_permissions(root, profile, variant):
    """只接受宿主源清单明确声明的权限，不给传递依赖隐式授权。"""
    source = root / "samples/consumer/mobile/src"
    paths = [source / "main/AndroidManifest.xml"]
    if profile == "full":
        paths.append(source / "full/AndroidManifest.xml")
    elif profile in ("starter", "small") or (profile == "debug" and variant == "debug"):
        paths.append(source / "network/AndroidManifest.xml")
    android = "{http://schemas.android.com/apk/res/android}"
    return {node.get(android + "name") for path in paths for node in ET.parse(path).getroot()
            if node.tag.startswith("uses-permission")}


def inspect_android(root, evidence, profile, analyzer):
    """从最终应用包核查合并权限、启动入口及压缩后的模块边界。"""
    build = root / "samples/consumer/mobile/build" / profile
    records = []
    android = "{http://schemas.android.com/apk/res/android}"
    for variant in ("debug", "release"):
        apks = list((build / "outputs/apk" / variant).glob("*.apk"))
        require(len(apks) == 1, profile + " 安卓制品阶段：缺少唯一应用包 " + variant)
        apk = apks[0]
        log = evidence / ("consumer-" + profile + "-" + variant + "-apk.log")
        with log.open("w", encoding="utf-8") as trace:
            def analyze(*arguments):
                command = [str(analyzer), *arguments, str(apk)]
                trace.write("命令：" + repr(command) + "\n")
                result = subprocess.run(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace")
                trace.write(result.stdout + "\n")
                require(result.returncode == 0, profile + " 安卓制品分析失败 " + variant)
                return result.stdout

            manifest = ET.fromstring(analyze("manifest", "print"))
            packages = analyze("dex", "packages", "--defined-only")
        permissions = {node.get(android + "name") for node in manifest if node.tag.startswith("uses-permission")}
        allowed = declared_permissions(root, profile, variant)
        own_permission = "consumer.mobile.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        generated = set()
        if own_permission in permissions:
            # 合并清单会把签名保护级别写成数值 0x2，源清单仍用名称 signature。
            require(any(node.get(android + "name") == own_permission and node.get(android + "protectionLevel") in {"signature", "0x2"}
                        for node in manifest.findall("permission")), profile + " 隐式权限阶段：宿主接收器权限缺少签名保护")
            generated.add(own_permission)
        require(permissions == allowed | generated, profile + " 隐式权限阶段：合并权限与宿主声明不一致 " + str(sorted(permissions ^ (allowed | generated))))
        activities = manifest.findall("./application/activity")
        require(any(node.get(android + "name") in (".EntryActivity", "consumer.mobile.EntryActivity") and
                    node.get(android + "exported") == "true" and
                    node.find("./intent-filter/action[@" + android + "name='android.intent.action.MAIN']") is not None and
                    node.find("./intent-filter/category[@" + android + "name='android.intent.category.LAUNCHER']") is not None for node in activities),
                profile + " 应用清单阶段：缺少可启动入口 " + variant)
        require("consumer.mobile.EntryActivity" in packages, profile + " 压缩入口阶段：入口类不在实际应用包中")
        if variant == "release":
            mapping = build / "outputs/mapping/release/mapping.txt"
            require(mapping.is_file(), profile + " 压缩入口阶段：缺少压缩映射")
            definitions = packages + mapping.read_text(encoding="utf-8")
            require("io.github.asasa868.dusk.debug" not in definitions and "io.github.asasa868.dusk.testing" not in definitions,
                    profile + " 发布应用包混入调试或测试工具")
        marker_profile = "state" if profile == "debug" and variant == "release" else profile
        marker = ("DUSK_CONSUMER_" + marker_profile.upper() + "_OK").encode()
        with zipfile.ZipFile(apk) as archive:
            require(any(marker in archive.read(name) for name in archive.namelist() if re.fullmatch(r"classes[0-9]*\.dex", name)),
                    profile + " 压缩入口阶段：缺少入口执行标记 " + variant)
        records.append({"variant": variant, "apk": str(apk), "permissions": sorted(permissions),
                        "sha256": hashlib.sha256(apk.read_bytes()).hexdigest()})
    return records


def record_negative(evidence, name, command, error):
    """记录完整性反例实际触发的拒绝结果，便于独立核验。"""
    (evidence / name).write_text("命令：" + command + "\n预期拒绝：" + str(error) + "\n", encoding="utf-8")


def reuse_positive(repository, evidence, version):
    """仅复用同一仓库和候选版本的完整正向消费者运行记录。"""
    path = evidence / "consumer-positive.log"
    require(path.is_file(), "消费者复用阶段：缺少正向运行日志")
    trace = path.read_text(encoding="utf-8")
    command = trace.splitlines()[0] if trace.splitlines() else ""
    require("-PduskTestRepository=" + repository.as_posix() in command and
            "-PduskCandidateVersion=" + version in command and
            "BUILD SUCCESSFUL" in trace and "BUILD FAILED" not in trace and
            "PLAIN_NETWORK_STATE_OK" in trace and "PLAIN_DEPENDENCIES_OK" in trace and
            "STATE_ONLY_RUN_OK" in trace and "STATE_ONLY_NO_KTOR_OK" in trace and
            "COMPOSE_NETWORK_STATE_OK" in trace and "PER_MODULE_NETWORK_STATE_LOGGING_DISABLED_OK" in trace and
            "PER_MODULE_DEPENDENCIES_OK" in trace and "NO_LOGGING_DEPENDENCIES_OK" in trace,
            "消费者复用阶段：正向证据缺少当前坐标或成功断言")
    return {"name": "consumer-positive", "exitCode": 0, "expectedFailure": False,
            "reused": True, "log": str(path)}


def wasm_lock_file(root, profile):
    """返回指定消费者组合的独立 Kotlin/Wasm Yarn 锁文件。"""
    require(profile in PROFILES, "Wasm 锁阶段：未知组合 " + profile)
    return root / "samples/consumer/kotlin-js-store" / profile / "yarn.lock"


def npm_dependencies(root):
    """读取当前组合生成的 npm 工作区声明，用于区分零依赖组合与缺锁。"""
    base = root / "samples/consumer/build/wasm"
    paths = [base / "package.json", *sorted((base / "packages").glob("*/package.json"))]
    dependencies = {}
    for path in paths:
        if not path.is_file():
            continue
        data = json.loads(path.read_text(encoding="utf-8"))
        for key in ("dependencies", "devDependencies", "optionalDependencies"):
            for name, selected in (data.get(key) or {}).items():
                dependencies.setdefault(name, set()).add(selected)
    return dependencies


def prepare_wasm_lock(root, repository, evidence, version, profile):
    """仅为新组合显式初始化锁文件；已有锁继续接受 Kotlin 一致性校验。"""
    path = wasm_lock_file(root, profile)
    created = not path.is_file()
    if created:
        execute(root, repository, evidence, "consumer-wasm-lock-" + profile,
                ["-PduskProfile=" + profile, ":kotlinWasmUpgradeYarnLock"], version=version)
    upgrade = "consumer-wasm-lock-" + profile + ".log" if created else None
    if path.is_file() and path.stat().st_size > 0:
        return {"path": str(path), "sha256": hashlib.sha256(path.read_bytes()).hexdigest(),
                "initialized": created, "upgradeLog": upgrade}
    # 零依赖组合不会生成锁文件，必须核对工作区声明后才能放行。
    require(not npm_dependencies(root), profile + " Wasm 锁阶段：存在 npm 依赖却缺少锁文件 " + str(path))
    return {"path": str(path), "sha256": None, "initialized": created, "empty": True, "upgradeLog": upgrade}


def send_to_recycle_bin(path):
    """按当前平台的系统回收接口移除既有消费者构建产物。"""
    if sys.platform == "win32":
        powershell = shutil.which("powershell.exe") or shutil.which("powershell")
        require(powershell, "消费者清理阶段：缺少 PowerShell 回收工具")
        escaped = str(path).replace("'", "''")
        command = ("& { . 'C:/tools/wbuild-recycle.ps1'; "
                   "Send-WBuildRecycleBin -LiteralPath '" + escaped + "' }")
        result = subprocess.run([powershell, "-NoProfile", "-NonInteractive", "-Command", command],
                                stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
                                encoding="utf-8", errors="replace")
    elif sys.platform == "darwin":
        trash = shutil.which("trash")
        require(trash, "消费者清理阶段：缺少 trash 回收工具")
        result = subprocess.run([trash, str(path)], stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                text=True, encoding="utf-8", errors="replace")
    elif sys.platform.startswith("linux"):
        gio = shutil.which("gio")
        require(gio, "消费者清理阶段：缺少 gio 回收工具")
        result = subprocess.run([gio, "trash", str(path)], stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                text=True, encoding="utf-8", errors="replace")
    else:
        raise AssertionError("消费者清理阶段：当前平台没有受支持的回收站接口")
    require(result.returncode == 0 and not path.exists(),
            "消费者清理阶段：未能将目录送入回收站 " + str(path) + "\n" + result.stdout)
    return result.stdout


def recycle_profile_outputs(root, evidence, profile):
    """只回收当前组合的两个隔离构建目录，并记录实际路径。"""
    require(profile in PROFILES, "消费者清理阶段：未知组合 " + profile)
    root = root.resolve()
    paths = [root / "samples/consumer" / target / "build" / profile
             for target in ("mobile", "multiplatform")]
    with (evidence / ("consumer-recycle-" + profile + ".log")).open("w", encoding="utf-8") as trace:
        for path in paths:
            require(not path.is_symlink(), "消费者清理阶段：拒绝回收符号链接 " + str(path))
            resolved = path.resolve()
            require(resolved.is_relative_to(root) and path.parent.name == "build",
                    "消费者清理阶段：目录越出仓库边界 " + str(resolved))
            if path.exists():
                message = "回收路径：" + str(resolved)
                print(message, flush=True)
                trace.write(message + "\n")
                trace.flush()
                output = send_to_recycle_bin(resolved)
                print(output, end="", flush=True)
                trace.write(output + "\n")
            else:
                message = "目录不存在：" + str(resolved)
                print(message, flush=True)
                trace.write(message + "\n")


def launch_release(apk, serial, evidence, profile):
    """在调用者指定的专用设备执行压缩入口并保留命令记录。"""
    adb = shutil.which("adb")
    require(adb, "压缩入口运行阶段：缺少设备桥接工具")
    with (evidence / ("consumer-" + profile + "-release-device.log")).open("w", encoding="utf-8") as log:
        def run(*arguments):
            command = [adb, "-s", serial, *arguments]
            log.write("命令：" + repr(command) + "\n")
            result = subprocess.run(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace", timeout=120)
            log.write(result.stdout + "\n")
            require(result.returncode == 0, profile + " 压缩入口运行阶段：设备命令失败")
            return result.stdout

        run("install", "-r", str(apk))
        try:
            run("shell", "am", "force-stop", "consumer.mobile")
            launch = run("shell", "am", "start", "-W", "-n", "consumer.mobile/.EntryActivity")
            require("Status: ok" in launch and "Error:" not in launch, profile + " 压缩入口运行阶段：启动失败")
            pid = run("shell", "pidof", "consumer.mobile").strip()
            require(re.fullmatch(r"[1-9][0-9]*", pid), profile + " 压缩入口运行阶段：无法确认当前应用进程")
            marker_profile = "state" if profile == "debug" else profile
            marker = "DUSK_CONSUMER_" + marker_profile.upper() + "_OK"
            deadline = time.monotonic() + 15
            while time.monotonic() < deadline:
                if marker in run("logcat", "-d", "--pid=" + pid, "-s", "DuskConsumer:I", "AndroidRuntime:E", "*:S"):
                    return {"verified": True, "device": serial, "pid": int(pid), "marker": marker}
                time.sleep(0.5)
            raise AssertionError(profile + " 压缩入口运行阶段：未观察到真实执行标记")
        finally:
            run("shell", "am", "force-stop", "consumer.mobile")


def consumer_matrix(root, repository, evidence, version, analyzer, device=None):
    """执行六种候选组合并核查三端测试证据和安卓最终制品。"""
    rows = []
    for profile in PROFILES:
        recycle_profile_outputs(root, evidence, profile)
        wasm_lock = prepare_wasm_lock(root, repository, evidence, version, profile)
        tasks = ["-PduskProfile=" + profile, ":mobile:assembleDebug", ":mobile:assembleRelease",
                 ":mobile:testDebugUnitTest", ":mobile:testReleaseUnitTest", ":mobile:consumerGraph",
                 ":multiplatform:jvmTest", ":multiplatform:wasmJsBrowserTest", ":multiplatform:consumerGraph",
                 "--rerun-tasks"]
        row = execute(root, repository, evidence, "consumer-matrix-" + profile, tasks, version=version)
        trace = (evidence / (row["name"] + ".log")).read_text(encoding="utf-8")
        require(all("DUSK_GRAPH_OK " + profile + " " + target in trace for target in ("mobile", "multiplatform")),
                profile + " 依赖图阶段：缺少断言完成标记")
        suites = ("EntryTest", "TestingConsumerTest") if profile == "testing" else ("EntryTest",)
        row["platforms"] = {}
        for platform, target, platform_tasks in (("android", "mobile", ("testDebugUnitTest", "testReleaseUnitTest")),
                                                 ("jvm", "multiplatform", ("jvmTest",)),
                                                 ("wasmJs", "multiplatform", ("wasmJsBrowserTest",))):
            reports = []
            for task in platform_tasks:
                report = root / "samples/consumer" / target / "build" / profile / "test-results" / task
                successful_tests(report, suites)
                reports.append({"task": ":" + target + ":" + task, "directory": str(report), "suites": list(suites)})
            row["platforms"][platform] = {"verified": True, "tests": reports}
        row["profile"] = profile
        row["wasmLock"] = wasm_lock
        row["android"] = inspect_android(root, evidence, profile, analyzer)
        row["releaseRuntime"] = (launch_release(Path(row["android"][1]["apk"]), device, evidence, profile)
                                  if device and device.strip() else {"verified": False, "pending": "device"})
        rows.append(row)
    return rows


def main():
    """执行候选完整性、正反消费者和可选三端矩阵门禁。"""
    root = Path(__file__).resolve().parent.parent
    parser = argparse.ArgumentParser()
    parser.add_argument("--repository", required=True, type=Path)
    parser.add_argument("--evidence", required=True, type=Path)
    parser.add_argument("--version", default=candidate_version(root))
    parser.add_argument("--matrix", action="store_true", help="额外执行六组安卓、虚拟机和浏览器消费者矩阵")
    parser.add_argument("--reuse-positive", action="store_true", help="仅复用同仓库、同候选版本且完整成功的现有正向消费者证据")
    parser.add_argument("--resume-device", action="store_true", help="对已完成的六组矩阵补跑压缩发布设备入口")
    parser.add_argument("--apkanalyzer", type=Path)
    parser.add_argument("--device", help="在专用设备安装并启动压缩发布包，校验实际入口日志")
    args = parser.parse_args()
    repository = args.repository.resolve()
    evidence = args.evidence.resolve()
    version = args.version
    require(re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._+-]*", version), "候选版本格式不合法")
    require(not (args.matrix and args.resume_device), "消费者阶段：不能同时重新构建矩阵并恢复设备验证")
    require(not (args.resume_device and args.reuse_positive), "消费者阶段：设备恢复不能复用正向阶段")
    require(not args.resume_device or (args.device and args.device.strip()),
            "压缩入口运行阶段：恢复设备验证必须提供专用设备序列号")
    modules = MATRIX_MODULES if args.matrix or args.resume_device else MODULES
    evidence.mkdir(parents=True, exist_ok=True)
    report = evidence / "consumer-gates.json"
    if not args.resume_device:
        report.write_text(json.dumps({"result": "未通过", "version": version, "matrix": args.matrix, "checks": []}, ensure_ascii=False, indent=2), encoding="utf-8")
    for path in consumer_build_scripts(root):
        text = path.read_text(encoding="utf-8")
        require(not re.search(r"\b(?:includeBuild|mavenLocal|project)\s*\(|\bdependencySubstitution\b", text), str(path) + " 仓外边界阶段：发现源码或本机仓库替换")
    integrity(repository, version, modules)
    if args.resume_device:
        staged = json.loads(report.read_text(encoding="utf-8"))
        require(staged.get("result") == "待设备" and staged.get("matrix") is True and staged.get("version") == version,
                "消费者恢复阶段：缺少同版本完整矩阵的待设备报告")
        profiles = [row for row in staged["checks"] if "profile" in row]
        require(len(profiles) == len(PROFILES) and {row["profile"] for row in profiles} == set(PROFILES),
                "消费者恢复阶段：六组矩阵构建证据不全")
        names = {row["name"] for row in staged["checks"]}
        require({"consumer-positive", "consumer-restored-positive", "consumer-wrong-coordinate",
                 "missing-jvm-artifact", "wrong-module-link"} <= names,
                "消费者恢复阶段：仓外完整性正反例证据不全")
        analyzer = android_analyzer(args.apkanalyzer)
        for row in profiles:
            require(row["releaseRuntime"] == {"verified": False, "pending": "device"},
                    "消费者恢复阶段：组合状态不匹配")
            trace = (evidence / (row["name"] + ".log")).read_text(encoding="utf-8")
            require("BUILD SUCCESSFUL" in trace and "BUILD FAILED" not in trace and
                    "kotlinWasmStoreYarnLock" in trace and
                    all("DUSK_GRAPH_OK " + row["profile"] + " " + target in trace
                        for target in ("mobile", "multiplatform")),
                    "消费者恢复阶段：缺少可复用的完整构建日志 " + row["profile"])
            lock = row.get("wasmLock", {})
            lock_path = Path(lock.get("path", "")).resolve()
            require(lock_path.is_relative_to(root.resolve()) and lock_path == wasm_lock_file(root, row["profile"]).resolve(),
                    "消费者恢复阶段：Wasm 锁文件越界 " + row["profile"])
            if lock.get("empty"):
                require(not lock_path.is_file() or lock_path.stat().st_size == 0,
                        "消费者恢复阶段：零依赖组合出现锁文件 " + row["profile"])
            else:
                require(lock_path.is_file() and lock_path.stat().st_size > 0
                        and hashlib.sha256(lock_path.read_bytes()).hexdigest() == lock.get("sha256"),
                        "消费者恢复阶段：Wasm 锁文件缺失或摘要变化 " + row["profile"])
            for platform, reports in row["platforms"].items():
                for item in reports["tests"]:
                    successful_tests(Path(item["directory"]), item["suites"])
            observed = inspect_android(root, evidence, row["profile"], analyzer)
            require([item["sha256"] for item in observed] == [item["sha256"] for item in row["android"]],
                    "消费者恢复阶段：待测应用包摘要已变化 " + row["profile"])
            row["android"] = observed
            row["releaseRuntime"] = launch_release(Path(observed[1]["apk"]), args.device, evidence, row["profile"])
            require(row["releaseRuntime"]["verified"], row["profile"] + " 压缩入口运行阶段：未执行成功")
        staged["result"] = "通过"
        report.write_text(json.dumps(staged, ensure_ascii=False, indent=2), encoding="utf-8")
        print("EXTERNAL_CONSUMER_GATES_OK", flush=True)
        return
    tasks = [":plain:run", ":plain:checkDependencies", ":state-only:run", ":state-only:checkDependencies", ":compose:run", ":per-module:run", ":per-module:checkDependencies", ":no-logging:run", ":no-logging:checkDependencies"]
    rows = ([reuse_positive(repository, evidence, version)] if args.reuse_positive else
            [execute(root, repository, evidence, "consumer-positive", tasks, version=version)])
    if args.matrix:
        rows.extend(consumer_matrix(root, repository, evidence, version, android_analyzer(args.apkanalyzer), args.device))
    rows.append(execute(root, repository, evidence, "consumer-wrong-coordinate", [":plain:compileKotlin"], False, version="99.99.99-missing"))
    wrong = (evidence / "consumer-wrong-coordinate.log").read_text(encoding="utf-8")
    require("dusk-starter:99.99.99-missing" in wrong and ":plain:compileKotlin" in wrong, "错误坐标未定位到模块与编译阶段")
    artifact = next((repository / "io/github/asasa868/dusk-network-jvm" / version).glob("dusk-network-jvm-" + version + ".jar"))
    quarantined = artifact.with_suffix(".jar.quarantined")
    require(not quarantined.exists(), "缺制品门禁阶段：隔离目标已存在")
    artifact.rename(quarantined)
    try:
        try:
            integrity(repository, version, modules)
        except AssertionError as error:
            require("dusk-network" in str(error) and "制品阶段" in str(error), "缺制品未定位到模块与阶段")
            record_negative(evidence, "consumer-missing-jvm-artifact.log", "integrity(候选仓，版本，完整矩阵)", error)
            rows.append({"name": "missing-jvm-artifact", "expectedFailure": True, "error": str(error)})
        else:
            raise AssertionError("缺平台制品门禁未失败")
    finally:
        quarantined.rename(artifact)
    metadata = repository / "io/github/asasa868/dusk-network" / version / ("dusk-network-" + version + ".module")
    original = metadata.read_bytes()
    bad = json.loads(original)
    next(row for row in bad["variants"] if row.get("attributes", {}).get("org.jetbrains.kotlin.platform.type") == "jvm")["available-at"]["url"] = "does-not-exist.module"
    metadata.write_text(json.dumps(bad), encoding="utf-8")
    try:
        try:
            integrity(repository, version, modules)
        except AssertionError as error:
            require("dusk-network" in str(error) and "变体链接阶段" in str(error), "错误链接未定位到模块与阶段")
            record_negative(evidence, "consumer-wrong-module-link.log", "integrity(候选仓，版本，完整矩阵)", error)
            rows.append({"name": "wrong-module-link", "expectedFailure": True, "error": str(error)})
        else:
            raise AssertionError("错误变体链接门禁未失败")
    finally:
        metadata.write_bytes(original)
    integrity(repository, version, modules)
    rows.append(execute(root, repository, evidence, "consumer-restored-positive", tasks, version=version))
    complete = (not args.matrix or all(row.get("releaseRuntime", {}).get("verified") is True
                                       for row in rows if "profile" in row))
    result = {"result": "通过" if complete else "待设备", "version": version, "matrix": args.matrix, "checks": rows}
    report.write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    print("EXTERNAL_CONSUMER_GATES_OK" if complete else "EXTERNAL_CONSUMER_GATES_PENDING_DEVICE", flush=True)


if __name__ == "__main__":
    main()
