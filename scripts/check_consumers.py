"""按隔离候选坐标运行仓外消费者，并验证制品与错误配置门禁。"""

import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys


MODULES = ("dusk-core", "dusk-state", "dusk-logging", "dusk-network", "dusk-starter")
VERSION = "0.1.0-alpha01"


def require(condition, message):
    if not condition:
        raise AssertionError(message)


def integrity(repository):
    group = repository / "io/github/asasa868"
    for module in MODULES:
        path = group / module / VERSION / (module + "-" + VERSION + ".module")
        require(path.is_file(), module + " 元数据阶段：缺少根 .module")
        root = json.loads(path.read_text(encoding="utf-8"))
        platforms = {row.get("attributes", {}).get("org.jetbrains.kotlin.platform.type") for row in root["variants"]}
        require({"jvm", "androidJvm", "wasm"}.issubset(platforms), module + " 变体阶段：缺少活跃平台")
    for path in group.rglob("*.module"):
        metadata = json.loads(path.read_text(encoding="utf-8"))
        for variant in metadata.get("variants", []):
            link = variant.get("available-at")
            if link:
                target = (path.parent / link["url"]).resolve()
                require(target.is_relative_to(repository.resolve()) and target.is_file(), path.name + " 变体链接阶段：缺少 " + link["url"])
            for item in variant.get("files", []):
                target = (path.parent / item["url"]).resolve()
                require(target.is_relative_to(repository.resolve()) and target.is_file(), path.name + " 制品阶段：缺少 " + item["url"])
                require(target.stat().st_size == item["size"], path.name + " 制品阶段：文件大小不符 " + item["url"])
                if "sha256" in item:
                    require(hashlib.sha256(target.read_bytes()).hexdigest() == item["sha256"], path.name + " 制品阶段：校验不符 " + item["url"])


def execute(root, repository, evidence, name, tasks, expected=True):
    command = [shutil.which("bash"), str(root / "gradlew"), "-p", str(root / "samples/consumer"), "-PduskTestRepository=" + str(repository), "--no-configuration-cache", "--console=plain", "--max-workers=3", "--no-daemon"] + tasks
    with (evidence / (name + ".log")).open("w", encoding="utf-8") as log:
        log.write("命令：" + repr(command) + "\n")
        process = subprocess.Popen(command, cwd=root, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace")
        for line in process.stdout:
            print(line, end="", flush=True)
            log.write(line)
        code = process.wait()
    require((code == 0) == expected, name + " 执行阶段：退出码不符合预期 " + str(code))
    return {"name": name, "exitCode": code, "expectedFailure": not expected}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--repository", required=True, type=Path)
    parser.add_argument("--evidence", required=True, type=Path)
    args = parser.parse_args()
    root = Path(__file__).resolve().parent.parent
    repository = args.repository.resolve()
    evidence = args.evidence.resolve()
    evidence.mkdir(parents=True, exist_ok=True)
    for path in (root / "samples/consumer").rglob("*.gradle.kts"):
        text = path.read_text(encoding="utf-8")
        require(all(token not in text for token in ("includeBuild(", "mavenLocal(", "dependencySubstitution", "project(")), str(path) + " 仓外边界阶段：发现源码或本机仓库替换")
    integrity(repository)
    tasks = [":plain:run", ":plain:checkDependencies", ":state-only:run", ":state-only:checkDependencies", ":compose:run", ":per-module:run", ":per-module:checkDependencies", ":no-logging:run", ":no-logging:checkDependencies", "--refresh-dependencies"]
    rows = [execute(root, repository, evidence, "consumer-positive", tasks)]
    rows.append(execute(root, repository, evidence, "consumer-wrong-coordinate", ["-PduskCandidateVersion=99.99.99-missing", ":plain:compileKotlin"], False))
    wrong = (evidence / "consumer-wrong-coordinate.log").read_text(encoding="utf-8")
    require("dusk-starter:99.99.99-missing" in wrong and ":plain:compileKotlin" in wrong, "错误坐标未定位到模块与编译阶段")
    artifact = next((repository / "io/github/asasa868/dusk-network-jvm" / VERSION).glob("dusk-network-jvm-" + VERSION + ".jar"))
    quarantined = artifact.with_suffix(".jar.quarantined")
    artifact.rename(quarantined)
    try:
        try:
            integrity(repository)
        except AssertionError as error:
            require("dusk-network" in str(error) and "制品阶段" in str(error), "缺制品未定位到模块与阶段")
            rows.append({"name": "missing-jvm-artifact", "expectedFailure": True, "error": str(error)})
        else:
            raise AssertionError("缺平台制品门禁未失败")
    finally:
        quarantined.rename(artifact)
    metadata = repository / "io/github/asasa868/dusk-network" / VERSION / ("dusk-network-" + VERSION + ".module")
    original = metadata.read_bytes()
    bad = json.loads(original)
    next(row for row in bad["variants"] if row.get("attributes", {}).get("org.jetbrains.kotlin.platform.type") == "jvm")["available-at"]["url"] = "does-not-exist.module"
    metadata.write_text(json.dumps(bad), encoding="utf-8")
    try:
        try:
            integrity(repository)
        except AssertionError as error:
            require("dusk-network" in str(error) and "变体链接阶段" in str(error), "错误链接未定位到模块与阶段")
            rows.append({"name": "wrong-module-link", "expectedFailure": True, "error": str(error)})
        else:
            raise AssertionError("错误变体链接门禁未失败")
    finally:
        metadata.write_bytes(original)
    integrity(repository)
    rows.append(execute(root, repository, evidence, "consumer-restored-positive", tasks))
    result = {"result": "通过", "version": VERSION, "checks": rows}
    (evidence / "consumer-gates.json").write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    print("EXTERNAL_CONSUMER_GATES_OK", flush=True)


if __name__ == "__main__":
    main()
