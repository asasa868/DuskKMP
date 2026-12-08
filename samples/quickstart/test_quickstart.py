"""验证准备与接入工具的目录边界和拒绝覆盖行为。"""

from pathlib import Path
import json
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]


class QuickstartTest(unittest.TestCase):
    def setUp(self):
        self.workspace = Path(tempfile.mkdtemp(prefix="quickstart-test-"))
        self.target = self.workspace / "新项目 带空格"

    def prepare(self):
        return subprocess.run([sys.executable, str(ROOT / "scripts/prepare_quickstart.py"), "--destination", str(self.target)], capture_output=True)

    def connect(self):
        return subprocess.run([sys.executable, str(ROOT / "samples/quickstart/connect.py"), "--project", str(self.target)], capture_output=True)

    def desktop_status(self, entry='Native', windows=None):
        if windows is not None:
            state = self.target / '.quickstart/desktop'
            state.mkdir(parents=True, exist_ok=True)
            (state / 'probe-Inspect.json').write_text(json.dumps(windows), encoding='utf-8-sig')
        runner = self.workspace / 'status-test.ps1'
        script = str(self.target / 'tools/desktop-session.ps1').replace("'", "''")
        runner.write_text("""[Console]::OutputEncoding = New-Object System.Text.UTF8Encoding
function Get-ScheduledTask {
    param([string]$TaskName)
    if ($TaskName -notlike '*-window-*') {
        [pscustomobject]@{ TaskName = $TaskName; State = 'Ready' }
    }
}
function Get-ScheduledTaskInfo { [pscustomobject]@{ LastRunTime = Get-Date; LastTaskResult = 0 } }
function New-ScheduledTaskPrincipal {}
function New-ScheduledTaskAction {}
function Register-ScheduledTask {}
function Start-ScheduledTask {}
function Unregister-ScheduledTask {}
function Start-Sleep {}
""" + f"& '{script}' -Action Status -Entry {entry} -TaskName DuskQuickstart-Test\nexit $LASTEXITCODE\n",
                          encoding='utf-8-sig')
        return subprocess.run(['powershell.exe', '-NoProfile', '-ExecutionPolicy', 'Bypass',
                               '-File', str(runner)], capture_output=True)

    def test_empty_project_contains_three_hosts_and_both_wrappers(self):
        self.assertEqual(self.prepare().returncode, 0)
        for name in ("gradlew", "gradlew.bat", "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties", "androidApp/src/main/AndroidManifest.xml", "src/wasmJsMain/resources/index.html", "src/desktopMain/kotlin/onboarding/Main.kt"):
            self.assertEqual((self.target / name).read_bytes(), (ROOT / "samples/quickstart-template" / name).read_bytes())
        build = (self.target / "build.gradle.kts").read_text(encoding="utf-8")
        self.assertIn('// 在这里添加框架依赖。', build)
        self.assertEqual(build.count('implementation("io.github.asasa868:dusk-starter:0.1.0-alpha01")'), 1)
        self.assertEqual((self.target / "tools/desktop-session.ps1").read_bytes(),
                         (ROOT / "samples/quickstart-template/tools/desktop-session.ps1").read_bytes())

    def test_existing_destination_is_untouched(self):
        self.target.mkdir()
        sentinel = self.target / "既有文件"
        sentinel.write_bytes(b"preserve")
        self.assertNotEqual(self.prepare().returncode, 0)
        self.assertEqual(sentinel.read_bytes(), b"preserve")
        self.assertEqual(list(self.target.iterdir()), [sentinel])

    def test_nested_destination_is_rejected(self):
        self.target = ROOT / "samples/quickstart-template/should-never-be-created"
        self.assertNotEqual(self.prepare().returncode, 0)
        self.assertFalse(self.target.exists())

    def test_connect_adds_exact_coordinate_and_page_without_source_substitution(self):
        self.assertEqual(self.prepare().returncode, 0)
        self.assertEqual(self.connect().returncode, 0)
        build = (self.target / "build.gradle.kts").read_text(encoding="utf-8")
        self.assertEqual(build.count('implementation("io.github.asasa868:dusk-starter:0.1.0-alpha01")'), 2)
        self.assertNotIn('// 在这里添加框架依赖。', build)
        self.assertEqual((self.target / "src/commonMain/kotlin/onboarding/App.kt").read_bytes(), (ROOT / "samples/quickstart/App.kt").read_bytes())
        self.assertNotIn("includeBuild", (self.target / "settings.gradle.kts").read_text(encoding="utf-8"))

    def test_repeated_connect_is_rejected_without_changes(self):
        self.assertEqual(self.prepare().returncode, 0)
        self.assertEqual(self.connect().returncode, 0)
        before = (self.target / "build.gradle.kts").read_bytes()
        self.assertNotEqual(self.connect().returncode, 0)
        self.assertEqual((self.target / "build.gradle.kts").read_bytes(), before)

    def test_modified_page_is_preserved_and_dependency_is_not_added(self):
        self.assertEqual(self.prepare().returncode, 0)
        page = self.target / "src/commonMain/kotlin/onboarding/App.kt"
        page.write_bytes(b"custom page")
        self.assertNotEqual(self.connect().returncode, 0)
        self.assertEqual(page.read_bytes(), b"custom page")
        build = (self.target / "build.gradle.kts").read_text(encoding="utf-8")
        self.assertIn('// 在这里添加框架依赖。', build)
        self.assertEqual(build.count('implementation("io.github.asasa868:dusk-starter:0.1.0-alpha01")'), 1)

    @unittest.skipUnless(sys.platform == 'win32', '交互式会话脚本仅支持微软桌面系统')
    def test_desktop_session_reports_environment_without_starting_application(self):
        self.assertEqual(self.prepare().returncode, 0)
        result = subprocess.run(['powershell.exe', '-NoProfile', '-ExecutionPolicy', 'Bypass',
                                 '-File', str(self.target / 'tools/desktop-session.ps1'),
                                 '-Action', 'Check'], capture_output=True)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn(b'CurrentSessionInteractive', result.stdout)

    @unittest.skipUnless(sys.platform == 'win32', '交互式会话脚本仅支持微软桌面系统')
    def test_desktop_session_rejects_foreign_task_name(self):
        self.assertEqual(self.prepare().returncode, 0)
        result = subprocess.run(['powershell.exe', '-NoProfile', '-ExecutionPolicy', 'Bypass',
                                 '-File', str(self.target / 'tools/desktop-session.ps1'),
                                 '-Action', 'Start', '-TaskName', 'OtherProject'], capture_output=True)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn(b'DuskQuickstart-', result.stderr)

    @unittest.skipUnless(sys.platform == 'win32', '交互式会话脚本仅支持微软桌面系统')
    def test_desktop_status_missing_probe_reports_startup_guidance(self):
        self.assertEqual(self.prepare().returncode, 0)
        self.assertTrue((self.target / 'tools/desktop-session.ps1').read_bytes().startswith(b'\xef\xbb\xbf'))
        for state_exists in (False, True):
            if state_exists:
                (self.target / '.quickstart/desktop').mkdir(parents=True)
            for entry in ('Native', 'Bash'):
                with self.subTest(state_exists=state_exists, entry=entry):
                    result = self.desktop_status(entry=entry)
                    output = (result.stdout + result.stderr).decode('utf-8', errors='replace')
                    self.assertNotEqual(result.returncode, 0)
                    self.assertIn('应用仍在构建或启动', output)
                    self.assertIn('请稍后重查', output)
                    self.assertIn('长时间无窗口', output)
                    self.assertIn('.quickstart/desktop/run.log', output)
                    self.assertNotIn('Get-Content', output)
                    self.assertEqual(result.stderr, b'')

    @unittest.skipUnless(sys.platform == 'win32', '交互式会话脚本仅支持微软桌面系统')
    def test_desktop_status_accepts_valid_window(self):
        self.assertEqual(self.prepare().returncode, 0)
        result = self.desktop_status(windows=[{
            'Id': 123, 'SessionId': 1, 'MainWindowHandle': 456, 'MainWindowTitle': 'DuskQuickstart',
        }])
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn(b'DuskQuickstart', result.stdout)

    @unittest.skipUnless(sys.platform == 'win32', '交互式会话脚本仅支持微软桌面系统')
    def test_desktop_status_rejects_unusable_window(self):
        self.assertEqual(self.prepare().returncode, 0)
        for invalid in ({'SessionId': 0}, {'MainWindowHandle': 0}, {'MainWindowTitle': 'OtherProject'}):
            with self.subTest(invalid=invalid):
                window = {'Id': 123, 'SessionId': 1, 'MainWindowHandle': 456, 'MainWindowTitle': 'DuskQuickstart'}
                window.update(invalid)
                result = self.desktop_status(windows=[window])
                self.assertNotEqual(result.returncode, 0)


if __name__ == "__main__":
    unittest.main()
