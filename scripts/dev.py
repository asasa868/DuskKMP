"""诊断开发环境并只管理本次启动的进程。"""

import argparse
import os
from pathlib import Path
import re
import shutil
import signal
import socket
import subprocess
import sys
import time


ROOT = Path(__file__).resolve().parent.parent
PACKAGE = "io.github.asasa868.dusk.samples.android"


class EnvironmentError(RuntimeError):
    """可定位到工具或目标的开发环境错误。"""


def require_command(name):
    path = shutil.which(name)
    if not path:
        raise EnvironmentError("环境诊断：缺少命令 " + name)
    return path


def output(command):
    result = subprocess.run(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace")
    if result.returncode:
        raise EnvironmentError("环境诊断：命令失败 " + command[0] + "：" + result.stdout.strip())
    return result.stdout


def require_java():
    java = require_command("java")
    version = output([java, "-version"])
    match = re.search(r'version "([0-9]+)', version)
    if not match or int(match.group(1)) != 21:
        raise EnvironmentError("环境诊断：受测工具链需要 JDK 21，当前为 " + (version.splitlines()[0] if version else "未知"))


def require_node():
    node = require_command("node")
    version = output([node, "--version"]).strip()
    match = re.fullmatch(r"v?([0-9]+)[.][0-9]+[.][0-9]+.*", version)
    if not match or int(match.group(1)) < 20:
        raise EnvironmentError("web 环境诊断：需要 Node 20 或更新版本，当前 " + (version or "未知"))


def select_android_device(serial=None):
    adb = require_command("adb")
    devices = {}
    for line in output([adb, "devices"]).splitlines()[1:]:
        parts = line.split()
        if len(parts) >= 2:
            devices[parts[0]] = parts[1]
    if serial:
        if serial not in devices:
            raise EnvironmentError("android 设备选择：指定序列号不存在：" + serial)
        if devices[serial] != "device":
            raise EnvironmentError("android 设备选择：" + serial + " 状态为 " + devices[serial] + "；请先完成授权或恢复连接")
        return serial
    unauthorized = [key for key, value in devices.items() if value == "unauthorized"]
    if unauthorized:
        raise EnvironmentError("android 设备选择：存在未授权设备：" + ", ".join(unauthorized))
    available = [key for key, value in devices.items() if value == "device"]
    if len(available) != 1:
        raise EnvironmentError("android 设备选择：已授权设备数量为 " + str(len(available)) + "；需要恰好一台，或导出 ANDROID_SERIAL 指定目标")
    return available[0]


def require_free_port(port):
    with socket.socket() as probe:
        try:
            probe.bind(("127.0.0.1", port))
        except OSError as error:
            raise EnvironmentError("web/夹具端口检查：端口 " + str(port) + " 已占用；请修改 DUSK_WEB_PORT 或释放自己的服务") from error


class Children:
    """退出时按逆序结束本次创建的进程树，不接管已有模拟器或外部服务。"""

    def __init__(self):
        self.processes = []

    def start(self, arguments):
        options = {"cwd": ROOT}
        if os.name == "nt":
            options["creationflags"] = subprocess.CREATE_NEW_PROCESS_GROUP
        else:
            options["start_new_session"] = True
        process = subprocess.Popen(arguments, **options)
        self.processes.append(process)
        return process

    def stop(self):
        for process in reversed(self.processes):
            if process.poll() is not None:
                continue
            if os.name == "nt":
                subprocess.run(["taskkill", "/PID", str(process.pid), "/T", "/F"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            else:
                os.killpg(process.pid, signal.SIGTERM)
            try:
                process.wait(timeout=10)
            except subprocess.TimeoutExpired:
                if os.name != "nt":
                    os.killpg(process.pid, signal.SIGKILL)
                process.wait(timeout=5)


def run(target):
    if sys.platform == "darwin" and os.environ.get("WBUILD_LOCAL") != "1":
        raise EnvironmentError("本工作区默认在 Windows 构建机执行；请经 ~/.wbuild/win 在隔离目录运行 bash dev " + target + "。明确要求本地构建时才设置 WBUILD_LOCAL=1")
    require_java()
    bash = require_command("bash")
    serial = None
    web_port = 8080
    if target == "android":
        serial = select_android_device(os.environ.get("ANDROID_SERIAL"))
    if target == "web":
        require_node()
        value = os.environ.get("DUSK_WEB_PORT", "8080")
        if not value.isdigit() or not 1 <= int(value) <= 65535:
            raise EnvironmentError("web 端口配置：DUSK_WEB_PORT 必须是 1 到 65535 的整数")
        web_port = int(value)
        require_free_port(web_port)
    for port in (18891, 18892):
        require_free_port(port)
    children = Children()
    launched_android = False
    try:
        fixture = children.start([sys.executable, "-u", "samples/http-fixture/server.py"])
        deadline = time.monotonic() + 10
        while True:
            if fixture.poll() is not None:
                raise EnvironmentError("HTTP 夹具启动阶段失败；请检查上方端口或服务日志")
            try:
                with socket.create_connection(("127.0.0.1", 18891), timeout=.2):
                    break
            except OSError:
                if time.monotonic() >= deadline:
                    raise EnvironmentError("HTTP 夹具启动阶段超时")
                time.sleep(.1)
        tasks = {"desktop": ":desktopApp:installDist", "web": ":composeApp:wasmJsBrowserDevelopmentWebpack", "android": ":androidApp:installDebug"}
        build = children.start([bash, "gradlew", tasks[target], "--console=plain", "--no-daemon"])
        code = build.wait()
        if code:
            return code
        if target == "web":
            runtime = ROOT / "apps/composeApp/build/kotlin-webpack/wasmJs/developmentExecutable"
            web = children.start([sys.executable, "-u", "samples/http-fixture/web.py", "--root", str(runtime), "--port", str(web_port)])
            print("浏览器打开 http://127.0.0.1:" + str(web_port) + "；按 Ctrl+C 退出并释放本次服务。", flush=True)
            return web.wait()
        if target == "desktop":
            executable = ROOT / "apps/desktopApp/build/install/desktopApp/bin/desktopApp"
            command = ["cmd", "/c", str(executable) + ".bat"] if os.name == "nt" else [str(executable)]
            return children.start(command).wait()
        adb = require_command("adb")
        output([adb, "-s", serial, "shell", "am", "start", "-n", PACKAGE + "/.MainActivity"])
        launched_android = True
        pid = output([adb, "-s", serial, "shell", "pidof", "-s", PACKAGE]).strip()
        if not pid:
            raise EnvironmentError("android 启动阶段：没有读到应用进程")
        return children.start([adb, "-s", serial, "logcat", "--pid=" + pid]).wait()
    finally:
        if launched_android:
            subprocess.run([require_command("adb"), "-s", serial, "shell", "am", "force-stop", PACKAGE], check=False)
        children.stop()


def main():
    parser = argparse.ArgumentParser(description="启动一个目标；退出后回收本次服务、应用和日志流，不关闭已有模拟器。环境变量请见 .env.example。")
    parser.add_argument("target", choices=("android", "desktop", "web"))
    args = parser.parse_args()
    signal.signal(signal.SIGTERM, lambda *_: (_ for _ in ()).throw(KeyboardInterrupt()))
    if hasattr(signal, "SIGBREAK"):
        signal.signal(signal.SIGBREAK, lambda *_: (_ for _ in ()).throw(KeyboardInterrupt()))
    try:
        return run(args.target)
    except EnvironmentError as error:
        print("错误：" + str(error), file=sys.stderr)
        return 2
    except KeyboardInterrupt:
        return 130


if __name__ == "__main__":
    sys.exit(main())
