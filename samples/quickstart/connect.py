"""把最小接入依赖和完整示例页面写入已准备的空模板。"""

import argparse
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--project", required=True, type=Path)
    args = parser.parse_args()
    root = Path(__file__).resolve().parent
    project = args.project.resolve()
    build = project / "build.gradle.kts"
    page = project / "src/commonMain/kotlin/onboarding/App.kt"
    marker = "// 在这里添加框架依赖。"
    text = build.read_text(encoding="utf-8")
    if text.count(marker) != 1 or page.read_bytes() != (root.parent / "quickstart-template/src/commonMain/kotlin/onboarding/App.kt").read_bytes():
        raise SystemExit("接入目标必须是未修改的空模板，拒绝覆盖既有接入或页面")
    dependency = 'implementation("io.github.asasa868:dusk-starter:0.1.0-alpha01")'
    content = (root / "App.kt").read_bytes()
    build.write_text(text.replace(marker, dependency), encoding="utf-8")
    page.write_bytes(content)
    print("已添加候选依赖并替换空页面：" + str(project))


if __name__ == "__main__":
    main()
