"""准备仓外空多平台模板；接入步骤留给首次使用者执行。"""

import argparse
from pathlib import Path
import shutil


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--destination", required=True, type=Path)
    args = parser.parse_args()
    root = Path(__file__).resolve().parent.parent
    target = args.destination.resolve()
    if target.exists():
        raise SystemExit("目标已经存在，请使用新的空目录，避免覆盖既有工程")
    source = root / "samples/quickstart-template"
    if target == source or source in target.parents or target in source.parents:
        raise SystemExit("目标不能与模板目录互相包含")
    shutil.copytree(source, target, ignore=shutil.ignore_patterns("build", ".gradle", ".kotlin", "node_modules", "local.properties"))
    print("已准备空模板：" + str(target))


if __name__ == "__main__":
    main()
