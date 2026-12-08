"""用命令替身覆盖启动器诊断，并真实检查自建进程端口回收。"""

import importlib.util
import os
from pathlib import Path
import socket
import subprocess
import sys
import time
import unittest
from unittest.mock import patch


spec = importlib.util.spec_from_file_location("dusk_dev", Path(__file__).with_name("dev.py"))
dev = importlib.util.module_from_spec(spec)
spec.loader.exec_module(dev)


class DiagnosticTest(unittest.TestCase):
    def test_missing_java_has_tool_name(self):
        with patch.object(dev.shutil, "which", return_value=None):
            with self.assertRaisesRegex(dev.EnvironmentError, "java"):
                dev.require_java()

    def test_wrong_jdk_has_required_version(self):
        with patch.object(dev, "require_command", return_value="java"), patch.object(dev, "output", return_value='openjdk version "25.0.1"'):
            with self.assertRaisesRegex(dev.EnvironmentError, "JDK 21"):
                dev.require_java()

    def test_jdk21_passes(self):
        with patch.object(dev, "require_command", return_value="java"), patch.object(dev, "output", return_value='openjdk version "21.0.13"'):
            dev.require_java()

    def select(self, devices, serial=None):
        with patch.object(dev, "require_command", return_value="adb"), patch.object(dev, "output", return_value="List of devices attached\n" + devices):
            return dev.select_android_device(serial)

    def test_missing_adb_has_tool_name(self):
        with patch.object(dev.shutil, "which", return_value=None):
            with self.assertRaisesRegex(dev.EnvironmentError, "adb"):
                dev.select_android_device()

    def test_zero_devices_is_explicit(self):
        with self.assertRaisesRegex(dev.EnvironmentError, "数量为 0"):
            self.select("")

    def test_multiple_devices_require_serial(self):
        with self.assertRaisesRegex(dev.EnvironmentError, "数量为 2"):
            self.select("emulator-1 device\nemulator-2 device\n")

    def test_unauthorized_device_is_explicit(self):
        with self.assertRaisesRegex(dev.EnvironmentError, "未授权设备"):
            self.select("emulator-1 unauthorized\n")

    def test_selected_unauthorized_has_serial_and_state(self):
        with self.assertRaisesRegex(dev.EnvironmentError, "emulator-1 状态为 unauthorized"):
            self.select("emulator-1 unauthorized\n", "emulator-1")

    def test_selected_missing_device_is_explicit(self):
        with self.assertRaisesRegex(dev.EnvironmentError, "指定序列号不存在：missing"):
            self.select("emulator-1 device\n", "missing")

    def test_single_device_passes(self):
        self.assertEqual(self.select("emulator-1 device\n"), "emulator-1")

    def test_serial_selects_one_of_multiple_devices(self):
        self.assertEqual(self.select("emulator-1 device\nemulator-2 device\n", "emulator-2"), "emulator-2")

    def test_missing_node_has_tool_name(self):
        with patch.object(dev.shutil, "which", return_value=None):
            with self.assertRaisesRegex(dev.EnvironmentError, "node"):
                dev.require_command("node")

    def test_old_node_version_is_explicit(self):
        with patch.object(dev, "require_command", return_value="node"), patch.object(dev, "output", return_value="v18.20.0"):
            with self.assertRaisesRegex(dev.EnvironmentError, "Node 20"):
                dev.require_node()

    def test_unknown_node_version_is_explicit(self):
        with patch.object(dev, "require_command", return_value="node"), patch.object(dev, "output", return_value="unknown"):
            with self.assertRaisesRegex(dev.EnvironmentError, "Node 20"):
                dev.require_node()

    def test_supported_node_passes(self):
        with patch.object(dev, "require_command", return_value="node"), patch.object(dev, "output", return_value="v22.12.0"):
            dev.require_node()

    def test_occupied_port_is_not_killed(self):
        with socket.socket() as listener:
            listener.bind(("127.0.0.1", 0))
            listener.listen()
            port = listener.getsockname()[1]
            with self.assertRaisesRegex(dev.EnvironmentError, "端口 " + str(port) + " 已占用"):
                dev.require_free_port(port)
            with socket.create_connection(("127.0.0.1", port), timeout=1):
                pass

    def test_own_process_releases_port_and_external_listener_survives(self):
        with socket.socket() as external:
            external.bind(("127.0.0.1", 0))
            external.listen()
            with socket.socket() as reserve:
                reserve.bind(("127.0.0.1", 0))
                port = reserve.getsockname()[1]
            children = dev.Children()
            code = "import socket,time; s=socket.socket(); s.bind(('127.0.0.1', " + str(port) + ")); s.listen(); time.sleep(60)"
            process = children.start([sys.executable, "-c", code])
            try:
                deadline = time.monotonic() + 5
                while True:
                    try:
                        with socket.create_connection(("127.0.0.1", port), timeout=.1):
                            break
                    except OSError:
                        if time.monotonic() >= deadline:
                            self.fail("自建服务未就绪")
                        time.sleep(.05)
            finally:
                children.stop()
            self.assertIsNotNone(process.poll())
            dev.require_free_port(port)
            with socket.create_connection(("127.0.0.1", external.getsockname()[1]), timeout=1):
                pass


if __name__ == "__main__":
    unittest.main(verbosity=2)
