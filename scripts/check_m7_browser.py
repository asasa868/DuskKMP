# /// script
# dependencies = ["playwright"]
# ///
# @projectName DuskKMP
# @author Lzq
# @date "Created by Lzq on 2026/12/15 13:00"
# @version 0.1.0-alpha01
# @description 在真实安全上下文中运行网页阶段七宿主旅程，校验服务工作线程、点击分发与外开阻止。
"""运行 uv run scripts/check_m7_browser.py，在独立 Chrome 上下文核对阶段七网页宿主。"""
import argparse
from contextlib import contextmanager
from functools import partial
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import subprocess
import sys
import threading
import time
import urllib.request

from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / 'build/reports/alignment/m7/browser.json'
ORIGIN = 'http://127.0.0.1:8080'
FIXTURE = 'http://127.0.0.1:18891'


class Handler(SimpleHTTPRequestHandler):
    extensions_map = {**SimpleHTTPRequestHandler.extensions_map, '.wasm': 'application/wasm', '.js': 'text/javascript'}

    def log_message(self, *_):
        pass


@contextmanager
def serve(directory):
    server = ThreadingHTTPServer(('127.0.0.1', 8080), partial(Handler, directory=str(directory)))
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        yield server
    finally:
        server.shutdown()
        server.server_close()
        thread.join(5)


def fixture_ready():
    try:
        with urllib.request.urlopen(FIXTURE + '/metrics', timeout=1) as response:
            return response.status == 200
    except OSError:
        return False


@contextmanager
def fixture(log):
    if fixture_ready():
        yield
        return
    proc = subprocess.Popen([sys.executable, '-u', 'samples/http-fixture/server.py'], cwd=ROOT,
                            stdout=log, stderr=subprocess.STDOUT)
    try:
        for _ in range(40):
            time.sleep(0.15)
            if proc.poll() is not None:
                raise RuntimeError('HTTP 夹具启动失败')
            if fixture_ready():
                break
        else:
            raise TimeoutError('HTTP 夹具未就绪')
        yield
    finally:
        if proc.poll() is None:
            proc.terminate()
        proc.wait(10)


def subscriptions():
    with urllib.request.urlopen(FIXTURE + '/fixture/push/subscriptions', timeout=2) as response:
        return json.loads(response.read())


def check(browser, directory, log):
    context = browser.new_context()
    context.grant_permissions(['notifications'], origin=ORIGIN)
    events = []
    errors = []

    def record(message):
        if message.text.startswith('DuskM7 '):
            events.append(message.text)
            print(message.text, flush=True)

    def wait_for(predicate, timeout=80.0):
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            if errors:
                raise RuntimeError(errors)
            if predicate():
                return
            page.wait_for_timeout(100)
        raise TimeoutError(events)

    try:
        page = context.new_page()
        page.on('console', record)
        page.on('pageerror', lambda error: errors.append(str(error)))
        page.goto(ORIGIN + '/?m7', wait_until='domcontentloaded')
        wait_for(lambda: 'DuskM7 complete' in events)
        secure = page.evaluate('isSecureContext === true')
        worker = page.evaluate("""async () => {
            const reg = await navigator.serviceWorker.ready;
            return {
                active: !!(reg.active && reg.active.scriptURL.endsWith('/service-worker.js')),
                scriptURL: reg.active ? reg.active.scriptURL : '',
                scope: reg.scope
            };
        }""")
        permission = page.evaluate('Notification.permission')
        page.evaluate("""() => {
            window.__duskM7Clicks = [];
            navigator.serviceWorker.addEventListener('message', event => {
                if (event.data && event.data.duskPushClick !== undefined) {
                    window.__duskM7Clicks.push(String(event.data.duskPushClick));
                }
            });
            return navigator.serviceWorker.ready.then(reg => {
                reg.active.postMessage({type: 'dusk.click', clickUri: 'dusk://push/web', channelId: 'browser-real'});
                reg.active.postMessage({type: 'dusk.click', clickUri: 'dusk://push/web', channelId: 'browser-real'});
                return true;
            });
        }""")
        wait_for(lambda: page.evaluate('window.__duskM7Clicks.length') >= 2, timeout=10)
        clicks = page.evaluate('window.__duskM7Clicks')
        page.screenshot(path=str(OUTPUT.parent / 'browser.png'), full_page=True)
        if errors:
            raise RuntimeError(errors)
        if not secure or not worker['active']:
            raise ValueError(('安全上下文或服务工作线程异常', secure, worker))
        if clicks != ['dusk://push/web', 'dusk://push/web']:
            raise ValueError(('重复点击分发异常', clicks))
        if page.evaluate('navigator.onLine') is not True:
            raise ValueError('浏览器应在线')
        result = dict(
            browser=browser.version,
            events=events,
            secureContext=secure,
            serviceWorker=worker,
            notificationPermission=permission,
            serviceWorkerClicks=clicks,
            subscriptions=subscriptions(),
        )
        return result
    finally:
        context.close()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--webroot', type=Path, default=ROOT / 'build/tmp/m7/webroot')
    args = parser.parse_args()
    directory = args.webroot.resolve()
    if not (directory / 'index.html').is_file() or not (directory / 'service-worker.js').is_file():
        raise SystemExit(f'缺少网页产物 {directory}')
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    with (OUTPUT.parent / 'fixture-browser.log').open('wb') as log:
        with fixture(log), serve(directory), sync_playwright() as playwright:
            browser = playwright.chromium.launch(channel='chrome', headless=True)
            try:
                result = check(browser, directory, log)
            finally:
                browser.close()
    OUTPUT.write_text(json.dumps(result, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print('M7 browser OK', result['browser'], result['serviceWorker']['scope'], flush=True)


if __name__ == '__main__':
    main()
