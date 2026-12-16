# @projectName DuskKMP
# @author Lzq
# @date 2026/12/16
# @version 0.1.0-alpha02
# @description 检查真实传输日志的旅程证据，仅报告传输结果，不代替三端界面验收。

import argparse
import json
from pathlib import Path


REQUIRED = {
    "首页": {"B01"}, "体系": {"B06"}, "公众号": {"B43"}, "导航": {"B07"},
    "登录与账号": {"B10", "B39"}, "收藏": {"B13", "B14", "B18"},
    "待办": {"B24", "B26", "B27", "B28"}, "消息": {"B40", "B41", "B42"}, "搜索": {"B23"},
}


def validate_events(events, platform):
    """检查最近一次重置后的完整旅程，失败响应不能冒充成功证据。"""
    reset = max((index + 1 for index, event in enumerate(events) if event.get("kind") == "reset"), default=0)
    rows = events[reset:]
    requests = [row for row in rows if row.get("kind") == "request"]
    successful = [row for row in requests if row.get("status") == 200 and row.get("businessCode") == 0 and row.get("contractValid") is True]
    codes = {row.get("code") for row in successful}
    missing = {name: sorted(expected - codes) for name, expected in REQUIRED.items() if expected - codes}
    if not any(row.get("kind") == "original" and row.get("status") == 200 for row in rows):
        missing["原文"] = ["original"]
    invalid = [row.get("sequence") for row in requests if not row.get("contractValid")]
    faults = sorted({row["fault"] for row in requests if row.get("fault")})
    return {
        "platform": platform, "scope": "本地夹具真实传输", "passed": not missing and not invalid,
        "requestCount": len(requests), "successfulCodes": sorted(codes), "missing": missing,
        "invalidContractSequences": invalid, "observedFailureModes": faults,
        "uiVerification": "需要主工作器实际验证界面、主题持久化、历史恢复和失败文案",
        "productionServiceVerification": "未验证，夹具不代表线上服务",
    }


def main():
    """读取独立平台日志并输出可供主工作器归档的传输检查结果。"""
    parser = argparse.ArgumentParser(description="校验阅读夹具传输日志")
    parser.add_argument("--events", type=Path, required=True)
    parser.add_argument("--platform", choices=("android", "desktop", "web"), required=True)
    args = parser.parse_args()
    try:
        rows = [json.loads(line) for line in args.events.read_text(encoding="utf-8").splitlines() if line.strip()]
        if any(not isinstance(row, dict) for row in rows):
            raise ValueError("事件必须是对象")
        result = validate_events(rows, args.platform)
    except (OSError, ValueError) as error:
        parser.exit(2, f"读取传输日志失败：{type(error).__name__}\n")
    print(json.dumps(result, ensure_ascii=False, indent=2))
    raise SystemExit(0 if result["passed"] else 1)


if __name__ == "__main__":
    main()
