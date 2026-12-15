# /// script
# dependencies = ["playwright"]
# ///
# @projectName DuskKMP
# @author Lzq
# @date "Created by Lzq on 2026/12/15 09:11"
# @version 0.1.0-alpha01
# @description 在离线浏览器中保存并重开队列，校验联网后仅重放一次。
"""运行 uv run scripts/check_work_browser.py，在独立 Chrome 上下文中验证离线队列。"""
import json
from pathlib import Path
import re
from urllib.parse import urlsplit

from playwright.sync_api import sync_playwright
from check_alignment import check_m6_journey

ROOT = Path(__file__).resolve().parents[1]
BUILD = ROOT / 'apps/composeApp/build'
BUNDLE = BUILD / 'kotlin-webpack/wasmJs/developmentExecutable'
RESOURCES = BUILD / 'processedResources/wasmJs/main'
OUTPUT = ROOT / 'build/reports/alignment/m6/browser.json'
ORIGIN = 'http://127.0.0.1:8080'


def local_asset(route):
    # 离线时仅提供已构建的应用外壳，业务请求遵守浏览器网络状态。
    url = urlsplit(route.request.url)
    if url.netloc == '127.0.0.1:8080':
        for folder in (BUNDLE, RESOURCES):
            path = (folder / (url.path.lstrip('/') or 'index.html')).resolve()
            if path.is_relative_to(folder) and path.is_file():
                route.fulfill(path=path)
                return
    route.abort()


def check(browser):
    context = browser.new_context(offline=True)
    events = []
    errors = []

    def record(message):
        if message.text.startswith('DuskM6 '):
            events.append(message.text)
            print(message.text, flush=True)

    def wait_for(prefix):
        for _ in range(650):
            if errors:
                raise RuntimeError(errors)
            if events and events[-1].startswith(prefix):
                return
            page.wait_for_timeout(100)
        raise TimeoutError((prefix, events))

    try:
        context.route('**/*', local_asset)
        for phase in ('save', 'restore'):
            page = context.new_page()
            page.on('console', record)
            page.on('pageerror', lambda error: errors.append(str(error)))
            page.goto(f'{ORIGIN}/?work-{phase}', wait_until='networkidle')
            if page.evaluate('navigator.onLine'):
                raise RuntimeError('网页应处于离线状态')
            if phase == 'restore':
                wait_for('DuskM6 reopened=')
                if events[-1] != f'DuskM6 reopened={work_id} online=false':
                    raise ValueError(events)
                context.set_offline(False)
                page.wait_for_function('navigator.onLine')
            wait_for('DuskM6 complete')
            if phase == 'save':
                match = re.fullmatch(r'DuskM6 saved=([^ ]+)', events[0])
                if not match or len(events) != 2:
                    raise ValueError(events)
                work_id = match[1]
            page.close()
        if errors:
            raise RuntimeError(errors)
        check_m6_journey(events)
        return dict(browser=browser.version, events=events, offlineReopen=True)
    finally:
        context.close()


if __name__ == '__main__':
    with sync_playwright() as playwright:
        browser = playwright.chromium.launch(channel='chrome', headless=True)
        try:
            result = check(browser)
            OUTPUT.parent.mkdir(parents=True, exist_ok=True)
            OUTPUT.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
        finally:
            browser.close()
