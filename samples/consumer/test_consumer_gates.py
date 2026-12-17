"""
@projectName DuskKMP
@author Lzq
@date 2026/12/16
@version 0.1.0-alpha02
@description 验证消费者门禁的测试证据、隐式权限与压缩入口失败分支。
"""

import importlib.util
import hashlib
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import Mock, patch
import zipfile


SPEC = importlib.util.spec_from_file_location("consumer_gates", Path(__file__).resolve().parents[2] / "scripts/check_consumers.py")
GATES = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(GATES)


class ConsumerGateTest(unittest.TestCase):
    """使用隔离文件与模拟工具输出，避免依赖构建环境。"""

    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        self.build = self.root / "samples/consumer/mobile/build/state"
        self.permission = ""
        self.packages = "consumer.mobile.EntryActivity"
        self.manifest = (
            '<manifest xmlns:android="http://schemas.android.com/apk/res/android">{permission}'
            '<application><activity android:name="consumer.mobile.EntryActivity" android:exported="true">'
            '<intent-filter><action android:name="android.intent.action.MAIN" />'
            '<category android:name="android.intent.category.LAUNCHER" /></intent-filter>'
            '</activity></application></manifest>'
        )
        source = self.root / "samples/consumer/mobile/src"
        source.mkdir(parents=True)
        for name in ("main", "network", "full"):
            (source / name).mkdir()
            (source / name / "AndroidManifest.xml").write_text(self.manifest.format(permission=""), encoding="utf-8")
        for variant in ("debug", "release"):
            apk = self.build / "outputs/apk" / variant / "consumer.apk"
            apk.parent.mkdir(parents=True)
            with zipfile.ZipFile(apk, "w") as archive:
                archive.writestr("classes.dex", b"DUSK_CONSUMER_STATE_OK")
        self.mapping = self.build / "outputs/mapping/release/mapping.txt"
        self.mapping.parent.mkdir(parents=True)
        self.mapping.write_text("consumer.EntryKt -> a.b:\n", encoding="utf-8")

    def analyze(self, command, **kwargs):
        output = self.manifest.format(permission=self.permission) if command[1] == "manifest" else self.packages
        return subprocess.CompletedProcess(command, 0, output)

    def inspect(self):
        with patch.object(GATES.subprocess, "run", side_effect=self.analyze):
            return GATES.inspect_android(self.root, self.root, "state", Path("apkanalyzer"))

    def test_accepts_both_variants_with_no_permissions(self):
        records = self.inspect()
        self.assertEqual(["debug", "release"], [row["variant"] for row in records])
        self.assertTrue(all(row["permissions"] == [] for row in records))

    def test_passes_exact_candidate_version_to_consumer(self):
        (self.root / "build.gradle.kts").write_text('allprojects {\n    version = "0.1.0-alpha02"\n}\n', encoding="utf-8")
        self.assertEqual("0.1.0-alpha02", GATES.candidate_version(self.root))
        process = Mock(stdout=["成功\n"])
        process.wait.return_value = 0
        with patch.object(GATES.subprocess, "Popen", return_value=process) as start:
            GATES.execute(self.root, self.root, self.root, "candidate", [":plain:run"], version="0.1.0-alpha01")
            self.assertIn("-PduskCandidateVersion=0.1.0-alpha01", start.call_args.args[0])
            GATES.execute(self.root, self.root, self.root, "root-candidate", [":plain:run"])
            self.assertIn("-PduskCandidateVersion=0.1.0-alpha02", start.call_args.args[0])
        for call in start.call_args_list:
            self.assertIn("-Dorg.gradle.jvmargs=-Xmx3g -Dfile.encoding=UTF-8", call.args[0])
        with patch.object(GATES.sys, "platform", "win32"), patch.object(GATES.Path, "is_file", return_value=True), patch.object(GATES.shutil, "which", return_value="C:/Windows/System32/bash.exe"):
            self.assertEqual(str(GATES.Path("C:/Program Files/Git/bin/bash.exe")), GATES.bash_executable())
        with patch.object(GATES.sys, "platform", "win32"), patch.object(GATES.Path, "is_file", return_value=False):
            with self.assertRaisesRegex(AssertionError, "原生命令解释器"):
                GATES.bash_executable()
        for declaration in ('', 'version = "bad/version"', 'version = "one"\nversion = "two"'):
            with self.subTest(declaration=declaration):
                (self.root / "build.gradle.kts").write_text(declaration, encoding="utf-8")
                with self.assertRaises(AssertionError):
                    GATES.candidate_version(self.root)

    def test_consumer_source_scan_ignores_build_outputs_and_appledouble(self):
        source = self.root / "samples/consumer"
        expected = source / "mobile/build.gradle.kts"
        expected.parent.mkdir(parents=True, exist_ok=True)
        expected.write_text("plugins {}", encoding="utf-8")
        (source / "._build.gradle.kts").write_bytes(b"\x00\xa3metadata")
        generated = source / "mobile/build/generated.gradle.kts"
        generated.parent.mkdir(parents=True, exist_ok=True)
        generated.write_bytes(b"\x00\xa3generated")

        self.assertEqual([expected], list(GATES.consumer_build_scripts(self.root)))

    def test_rejects_implicit_permission(self):
        for permission in ("CAMERA", "RECORD_AUDIO", "POST_NOTIFICATIONS", "REQUEST_INSTALL_PACKAGES", "INTERNET"):
            with self.subTest(permission=permission):
                self.permission = '<uses-permission android:name="android.permission.' + permission + '" />'
                with self.assertRaisesRegex(AssertionError, "隐式权限阶段"):
                    self.inspect()
        self.permission = '<uses-permission android:name="consumer.mobile.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION" />'
        with self.assertRaisesRegex(AssertionError, "签名保护"):
            self.inspect()
        self.permission = ('<uses-permission android:name="consumer.mobile.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION" />'
                           '<permission android:name="consumer.mobile.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION" '
                           'android:protectionLevel="0x2" />')
        records = self.inspect()
        self.assertTrue(all(row["permissions"] == ["consumer.mobile.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"]
                            for row in records))
        self.permission = '<uses-permission android:name="android.permission.INTERNET" />'
        host = self.root / "samples/consumer/mobile/src/main/AndroidManifest.xml"
        host.write_text(self.manifest.format(permission=self.permission), encoding="utf-8")
        self.assertTrue(all(row["permissions"] == ["android.permission.INTERNET"] for row in self.inspect()))
        self.permission = ""
        with self.assertRaisesRegex(AssertionError, "隐式权限阶段"):
            self.inspect()

    def test_rejects_missing_launch_activity(self):
        self.packages = "consumer.OtherActivity"
        with self.assertRaisesRegex(AssertionError, "入口类"):
            self.inspect()

    def test_rejects_obfuscated_debug_tool_in_release_mapping(self):
        self.mapping.write_text("io.github.asasa868.dusk.debug.DuskDebug -> a.b:\n", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "混入调试或测试工具"):
            self.inspect()

    def test_rejects_missing_entry_marker(self):
        apk = self.build / "outputs/apk/release/consumer.apk"
        with zipfile.ZipFile(apk, "w") as archive:
            archive.writestr("classes.dex", b"other entry")
        with self.assertRaisesRegex(AssertionError, "缺少入口执行标记"):
            self.inspect()

    def test_release_runtime_reads_only_current_process_without_clearing_device_logs(self):
        for pid in ("4321", "", "4321 4322"):
            commands = []

            def run(command, **kwargs):
                commands.append(command)
                output = ("Status: ok\n" if "start" in command else pid if "pidof" in command
                          else "DUSK_CONSUMER_STATE_OK" if "logcat" in command else "")
                return subprocess.CompletedProcess(command, 0, output)

            with self.subTest(pid=pid), patch.object(GATES.shutil, "which", return_value="adb"), patch.object(GATES.subprocess, "run", side_effect=run):
                if pid == "4321":
                    result = GATES.launch_release(self.root / "release.apk", "dedicated-device", self.root, "debug")
                    self.assertTrue(result["verified"])
                    self.assertEqual(4321, result["pid"])
                    self.assertEqual("DUSK_CONSUMER_STATE_OK", result["marker"])
                    self.assertTrue(any("--pid=4321" in command for command in commands))
                else:
                    with self.assertRaisesRegex(AssertionError, "无法确认当前应用进程"):
                        GATES.launch_release(self.root / "release.apk", "dedicated-device", self.root, "debug")
                self.assertFalse(any("-c" in command for command in commands))
                self.assertEqual(["shell", "am", "force-stop", "consumer.mobile"], commands[-1][3:])

    def test_requires_executed_successful_test_evidence(self):
        result = self.root / "TEST-consumer.EntryTest.xml"
        for status in ("", "<skipped />", "<failure />", "<error />"):
            with self.subTest(status=status):
                result.write_text('<testsuite><testcase classname="consumer.EntryTest" name="opens">' + status + '</testcase></testsuite>', encoding="utf-8")
                if status:
                    with self.assertRaisesRegex(AssertionError, "缺少成功执行"):
                        GATES.successful_tests(self.root, ("EntryTest",))
                else:
                    GATES.successful_tests(self.root, ("EntryTest",))
        with self.assertRaisesRegex(AssertionError, "缺少成功执行"):
            GATES.successful_tests(self.root, ("TestingConsumerTest",))
        for attributes in ('failures="1"', 'errors="1"', 'skipped="1"'):
            with self.subTest(attributes=attributes):
                result.write_text('<testsuite ' + attributes + '><testcase classname="consumer.EntryTest" name="opens" /></testsuite>', encoding="utf-8")
                with self.assertRaisesRegex(AssertionError, "缺少成功执行"):
                    GATES.successful_tests(self.root, ("EntryTest",))

    def test_accepts_wasm_runner_namespace_but_requires_consumer_class(self):
        result = self.root / "TEST-wasmJsBrowserTest.consumer.EntryTest.xml"
        result.write_text(
            '<testsuite name="wasmJsBrowserTest.consumer.EntryTest" tests="1" skipped="0" failures="0" errors="0">'
            '<testcase classname="wasmJsBrowserTest.consumer.EntryTest" name="opens[wasmJs, browser, ChromeHeadless]" />'
            '</testsuite>', encoding="utf-8")
        GATES.successful_tests(self.root, ("EntryTest",))
        result.write_text(
            '<testsuite tests="1" skipped="0" failures="0" errors="0">'
            '<testcase classname="wasmJsBrowserTest.other.EntryTest" name="opens" />'
            '</testsuite>', encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "缺少成功执行"):
            GATES.successful_tests(self.root, ("EntryTest",))


class CandidateIntegrityTest(unittest.TestCase):
    """以最小三端发布仓库验证候选制品与依赖拒绝行为。"""

    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        self.group = self.root / "io/github/asasa868"
        self.version = "0.1.0-alpha02"
        variants = []
        self.targets = []
        for platform, suffix, extension in (("jvm", "jvm", "jar"), ("androidJvm", "android", "aar"), ("wasm", "wasm-js", "klib")):
            module = "dusk-state-" + suffix
            directory = self.group / module / self.version
            directory.mkdir(parents=True)
            filename = module + "-" + self.version + "." + extension
            (directory / filename).write_bytes(b"candidate")
            target = directory / (module + "-" + self.version + ".module")
            target.write_text(json.dumps({"variants": [{"files": [{"url": filename, "size": 9, "sha256": hashlib.sha256(b"candidate").hexdigest()}]}]}), encoding="utf-8")
            self.targets.append(target)
            variants.append({"attributes": {"org.jetbrains.kotlin.platform.type": platform},
                             "available-at": {"url": "../../" + module + "/" + self.version + "/" + target.name, "version": self.version}})
        directory = self.group / "dusk-state" / self.version
        directory.mkdir(parents=True)
        self.metadata = directory / ("dusk-state-" + self.version + ".module")
        self.metadata.write_text(json.dumps({"variants": variants}), encoding="utf-8")

    def inspect(self):
        GATES.integrity(self.root, self.version, ("dusk-state",))

    def test_accepts_exact_candidate_and_ignores_unselected_old_version(self):
        old = self.group / "dusk-state" / "old"
        old.mkdir()
        (old / "broken.module").write_text("invalid", encoding="utf-8")
        self.inspect()

    def test_rejects_missing_platform_and_mixed_candidate_links(self):
        original = self.metadata.read_text(encoding="utf-8")
        for mutate, message in ((lambda data: data["variants"].pop(), "缺少活跃平台"),
                                (lambda data: data["variants"][0]["available-at"].update(version="old"), "候选版本混用"),
                                (lambda data: data["variants"][0].pop("available-at"), "缺少平台链接")):
            with self.subTest(message=message):
                data = json.loads(original)
                mutate(data)
                self.metadata.write_text(json.dumps(data), encoding="utf-8")
                with self.assertRaisesRegex(AssertionError, message):
                    self.inspect()

    def test_rejects_missing_and_mixed_dependency_artifacts(self):
        original = self.targets[0].read_text(encoding="utf-8")
        for version, message in (("old", "候选版本混用"), (self.version, "缺少候选模块")):
            with self.subTest(version=version):
                data = json.loads(original)
                data["variants"][0]["dependencies"] = [{"group": "io.github.asasa868", "module": "dusk-missing", "version": {"requires": version}}]
                self.targets[0].write_text(json.dumps(data), encoding="utf-8")
                with self.assertRaisesRegex(AssertionError, message):
                    self.inspect()

    def test_rejects_corrupt_and_absent_artifacts(self):
        artifact = next(self.targets[0].parent.glob("*.jar"))
        for payload in (b"changed!!", b""):
            with self.subTest(payload=payload):
                artifact.write_bytes(payload)
                with self.assertRaisesRegex(AssertionError, "制品阶段"):
                    self.inspect()
        quarantine = artifact.with_suffix(".quarantined")
        artifact.rename(quarantine)
        try:
            with self.assertRaisesRegex(AssertionError, "制品阶段"):
                self.inspect()
        finally:
            quarantine.rename(artifact)


class ConsumerMatrixTest(unittest.TestCase):
    """检查六种组合确实请求三端测试、压缩包和设备证据。"""

    def test_wasm_locks_are_profile_scoped_and_initialized_only_when_missing(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            repository = root / "candidate"
            evidence = root / "evidence"
            evidence.mkdir()
            paths = [GATES.wasm_lock_file(root, profile) for profile in GATES.PROFILES]
            self.assertEqual(len(paths), len({str(path) for path in paths}))

            def initialize(*arguments, **kwargs):
                profile = arguments[3].removeprefix("consumer-wasm-lock-")
                path = GATES.wasm_lock_file(root, profile)
                path.parent.mkdir(parents=True)
                path.write_text("profile lock " + profile, encoding="utf-8")
                return {"name": arguments[3]}

            with patch.object(GATES, "execute", side_effect=initialize) as execute:
                first = GATES.prepare_wasm_lock(root, repository, evidence, "candidate", "full")
                second = GATES.prepare_wasm_lock(root, repository, evidence, "candidate", "full")

            self.assertTrue(first["initialized"])
            self.assertEqual("consumer-wasm-lock-full.log", first["upgradeLog"])
            self.assertFalse(second["initialized"])
            self.assertIsNone(second["upgradeLog"])
            self.assertEqual(first["sha256"], second["sha256"])
            execute.assert_called_once()

    def test_zero_dependency_profile_has_no_wasm_lock(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            repository = root / "candidate"
            evidence = root / "evidence"
            evidence.mkdir()
            base = root / "samples/consumer/build/wasm"
            (base / "packages/work").mkdir(parents=True)
            (base / "package.json").write_text(json.dumps({"dependencies": {}}), encoding="utf-8")
            (base / "packages/work/package.json").write_text(json.dumps({"devDependencies": {}}), encoding="utf-8")

            with patch.object(GATES, "execute") as execute:
                result = GATES.prepare_wasm_lock(root, repository, evidence, "candidate", "state")

            self.assertTrue(result["empty"])
            self.assertIsNone(result["sha256"])
            execute.assert_called_once()

            (base / "packages/work/package.json").write_text(
                json.dumps({"dependencies": {"ws": "8.20.1"}}), encoding="utf-8")
            with patch.object(GATES, "execute"), self.assertRaisesRegex(AssertionError, "存在 npm 依赖"):
                GATES.prepare_wasm_lock(root, repository, evidence, "candidate", "state")

    def test_reuses_only_complete_positive_evidence_for_same_candidate(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            evidence = root / "evidence"
            evidence.mkdir()
            repository = root / "candidate"
            path = evidence / "consumer-positive.log"
            markers = ("PLAIN_NETWORK_STATE_OK PLAIN_DEPENDENCIES_OK STATE_ONLY_RUN_OK STATE_ONLY_NO_KTOR_OK "
                       "COMPOSE_NETWORK_STATE_OK PER_MODULE_NETWORK_STATE_LOGGING_DISABLED_OK "
                       "PER_MODULE_DEPENDENCIES_OK NO_LOGGING_DEPENDENCIES_OK")
            command = "['bash', '-PduskTestRepository=" + repository.as_posix() + "', " + \
                      "'-PduskCandidateVersion=candidate']"
            path.write_text(command + "\n" + markers + "\nBUILD SUCCESSFUL in 1s\n", encoding="utf-8")

            result = GATES.reuse_positive(repository, evidence, "candidate")

            self.assertTrue(result["reused"])
            self.assertEqual("consumer-positive", result["name"])
            self.assertEqual(str(path), result["log"])
            path.write_text(command + "\nPLAIN_NETWORK_STATE_OK\nBUILD FAILED\n", encoding="utf-8")
            with self.assertRaisesRegex(AssertionError, "成功断言"):
                GATES.reuse_positive(repository, evidence, "candidate")

    def test_recycles_only_profile_outputs_through_system_recycle_api(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            evidence = root / "evidence"
            evidence.mkdir()
            outputs = [root / "samples/consumer" / target / "build/starter"
                       for target in ("mobile", "multiplatform")]
            for output in outputs:
                output.mkdir(parents=True)
                (output / "result.txt").write_text("old output", encoding="utf-8")

            def recycle(command, **kwargs):
                output = next(path for path in outputs if str(path.resolve()) in command[-1])
                output.rename(root / (output.parent.parent.name + "-recycled"))
                return subprocess.CompletedProcess(command, 0, "sent to recycle bin")

            with patch.object(GATES.sys, "platform", "win32"), patch.object(GATES.shutil, "which", return_value="powershell.exe"), patch.object(GATES.subprocess, "run", side_effect=recycle) as run:
                GATES.recycle_profile_outputs(root, evidence, "starter")

            self.assertEqual(2, run.call_count)
            self.assertTrue(all(not output.exists() for output in outputs))
            self.assertTrue(all("wbuild-recycle.ps1" in call.args[0][-1] for call in run.call_args_list))
            self.assertIn("回收路径：", (evidence / "consumer-recycle-starter.log").read_text(encoding="utf-8"))

    def test_refuses_unknown_profiles_and_symlinked_output_directories(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            evidence = root / "evidence"
            evidence.mkdir()
            with self.assertRaisesRegex(AssertionError, "未知组合"):
                GATES.recycle_profile_outputs(root, evidence, "other")

            outside = root / "outside"
            outside.mkdir()
            linked = root / "samples/consumer/mobile/build/starter"
            linked.parent.mkdir(parents=True)
            linked.symlink_to(outside, target_is_directory=True)
            with self.assertRaisesRegex(AssertionError, "符号链接"):
                GATES.recycle_profile_outputs(root, evidence, "starter")

    def test_matrix_records_device_as_pending_without_holding_a_device(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)

            def execute(*arguments, **kwargs):
                name = arguments[3]
                profile = name.removeprefix("consumer-matrix-") if name.startswith("consumer-matrix-") else name.removeprefix("consumer-wasm-lock-")
                if name.startswith("consumer-wasm-lock-"):
                    path = GATES.wasm_lock_file(root, profile)
                    path.parent.mkdir(parents=True)
                    path.write_text("lock " + profile, encoding="utf-8")
                else:
                    (root / (name + ".log")).write_text("> Task :kotlinWasmStoreYarnLock\nDUSK_GRAPH_OK " + profile + " mobile\nDUSK_GRAPH_OK " + profile + " multiplatform\nBUILD SUCCESSFUL\n", encoding="utf-8")
                return {"name": name}

            with patch.object(GATES, "execute", side_effect=execute), patch.object(GATES, "successful_tests"), patch.object(GATES, "inspect_android", return_value=[{"apk": "debug.apk"}, {"apk": "release.apk"}]), patch.object(GATES, "launch_release") as launches:
                rows = GATES.consumer_matrix(root, root, root, "candidate", Path("analyzer"))

            self.assertEqual(len(GATES.PROFILES), len(rows))
            self.assertTrue(all(row["releaseRuntime"] == {"verified": False, "pending": "device"} for row in rows))
            launches.assert_not_called()

    def test_failed_rerun_invalidates_previous_success_report(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            report = root / "consumer-gates.json"
            report.write_text('{"result": "通过"}', encoding="utf-8")
            with patch.object(GATES.sys, "argv", ["check_consumers.py", "--repository", str(root), "--evidence", str(root)]), patch.object(GATES, "integrity", side_effect=AssertionError("缺少候选制品")):
                with self.assertRaisesRegex(AssertionError, "缺少候选制品"):
                    GATES.main()
            self.assertEqual("未通过", json.loads(report.read_text(encoding="utf-8"))["result"])

    def test_runs_all_six_profiles_on_three_platforms(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)

            def execute(*arguments, **kwargs):
                name = arguments[3]
                profile = name.removeprefix("consumer-matrix-") if name.startswith("consumer-matrix-") else name.removeprefix("consumer-wasm-lock-")
                if name.startswith("consumer-wasm-lock-"):
                    path = GATES.wasm_lock_file(root, profile)
                    path.parent.mkdir(parents=True)
                    path.write_text("lock " + profile, encoding="utf-8")
                else:
                    (root / (name + ".log")).write_text("> Task :kotlinWasmStoreYarnLock\nDUSK_GRAPH_OK " + profile + " mobile\nDUSK_GRAPH_OK " + profile + " multiplatform\nBUILD SUCCESSFUL\n", encoding="utf-8")
                return {"name": name}

            with patch.object(GATES, "execute", side_effect=execute) as builds, patch.object(GATES, "successful_tests") as tests, patch.object(GATES, "inspect_android", return_value=[{"apk": "debug.apk"}, {"apk": "release.apk"}]), patch.object(GATES, "launch_release", return_value={"verified": True}) as launches:
                rows = GATES.consumer_matrix(root, root, root, "candidate", Path("analyzer"), "exclusive-device")

            self.assertEqual(list(GATES.PROFILES), [row["profile"] for row in rows])
            self.assertEqual(24, tests.call_count)
            self.assertEqual(6, launches.call_count)
            matrix_calls = [call for call in builds.call_args_list if call.args[3].startswith("consumer-matrix-")]
            for row, build in zip(rows, matrix_calls):
                self.assertEqual({"android", "jvm", "wasmJs"}, set(row["platforms"]))
                self.assertTrue(all(value["verified"] for value in row["platforms"].values()))
                self.assertTrue({":mobile:assembleRelease", ":mobile:testDebugUnitTest", ":mobile:testReleaseUnitTest", ":multiplatform:jvmTest", ":multiplatform:wasmJsBrowserTest"} <= set(build.args[4]))
                self.assertFalse(any(task.endswith(":clean") for task in build.args[4]))
                self.assertEqual("candidate", build.kwargs["version"])


if __name__ == "__main__":
    unittest.main()
