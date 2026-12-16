/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 采集独立桌面进程及全新浏览器上下文的原始样本，明确首帧和冷启动边界。
 */
import assert from 'node:assert/strict'
import {spawn} from 'node:child_process'
import {mkdirSync, writeFileSync} from 'node:fs'
import {resolve} from 'node:path'
import {setTimeout as delay} from 'node:timers/promises'

// 网页模式连接已由调用方启动的浏览器，不创建用户配置目录或常驻服务。
// 用法：node samples/benchmark/tools/collect-desktop-web.mjs --platform web --cdp http://127.0.0.1:9222 --url http://127.0.0.1:8080/?m9
const options = new Map()
for (let index = 2; index < process.argv.length; index += 2) {
    const name = process.argv[index]
    const value = process.argv[index + 1]
    assert.ok(['--platform', '--cdp', '--url', '--output', '--java', '--classpath', '--store'].includes(name), '未知参数：' + name)
    assert.ok(value && !value.startsWith('--') && !options.has(name), '参数缺少值或重复：' + name)
    options.set(name, value)
}
assert.notEqual(process.platform, 'darwin', '本采集任务禁止在苹果电脑执行，请在指定验证机运行')
const platform = options.get('--platform') || 'desktop'
assert.ok(['desktop', 'web', 'all'].includes(platform), '平台参数无效')
if (platform !== 'desktop') {
    assert.ok(options.has('--cdp') && options.has('--url'), '网页采集需要浏览器调试地址和已构建宿主地址')
    assert.equal(new URL(options.get('--url')).search, '?m9', '必须使用基准页面入口')
}
const output = resolve(options.get('--output') || 'build/reports/alignment/m9')
mkdirSync(output, {recursive: true})
const iterations = 10

function validateStore(store, engine) {
    assert.equal(store.schemaVersion, 2, '需要重新构建包含新版证据字段的宿主')
    assert.equal(store.engine, engine)
    assert.equal(store.dataset, 'm9-v1')
    assert.equal(store.count, 100)
    assert.equal(store.verifiedCount, 100)
    assert.equal(store.reopened, true)
    assert.equal(store.removeVerified, true)
    assert.equal(store.clearReopened, true)
    assert.equal(store.persistenceScope, 'same-process-reopen')
    for (const times of [store.writeNs, store.readNs]) {
        assert.equal(times.length, 100)
        assert.ok(times.every(value => Number.isSafeInteger(value) && value >= 0), '存在无效的原始耗时')
    }
    for (const value of [store.openNs, store.reopenNs]) assert.ok(Number.isSafeInteger(value) && value >= 0)
}

function save(name, report) {
    writeFileSync(resolve(output, name + '-raw.json'), JSON.stringify(report, null, 2))
}

function report(boundary) {
    return {schemaVersion: 2, capturedAt: new Date().toISOString(), runner: {
        node: process.version, os: process.platform, arch: process.arch,
    }, iterationsRequested: iterations, complete: false, startupBoundary: boundary,
    firstPresentedFrame: 'not-measured', page16k: 'not-measured', samples: []}
}

async function desktop() {
    const result = report('fresh-jvm-uptime-to-host-frame-callback')
    result.coldScope = 'new-process-per-sample-os-file-cache-not-cleared'
    save('desktop', result)
    for (let index = 0; index < iterations; index++) {
        const child = spawn(options.get('--java') || 'java', ['-cp',
            options.get('--classpath') || 'apps/desktopApp/build/install/desktopApp/lib/*',
            'io.github.asasa868.dusk.samples.desktop.MainKt', '--m9',
            resolve(options.get('--store') || 'build/m9-store')], {stdio: ['ignore', 'pipe', 'pipe']})
        let stdout = ''
        let stderr = ''
        let timedOut = false
        const timer = setTimeout(() => { timedOut = true; child.kill('SIGKILL') }, 90000)
        try {
            child.stdout.setEncoding('utf8').on('data', data => { stdout += data })
            child.stderr.setEncoding('utf8').on('data', data => { stderr += data })
            const code = await new Promise((done, fail) => { child.once('error', fail); child.once('close', done) })
            writeFileSync(resolve(output, 'desktop-' + index + '.log'), stdout + '\n' + stderr)
            assert.ok(!timedOut, '桌面进程超时，已终止')
            assert.equal(code, 0, '桌面进程失败：' + stderr)
            const starts = [...stdout.matchAll(/^M9_START ([0-9.]+)\r?$/gm)]
            const stores = [...stdout.matchAll(/^M9_STORE (.+)\r?$/gm)]
            assert.equal(starts.length, 1, '桌面启动样本缺失或重复')
            assert.equal(stores.length, 1, '桌面存储样本缺失或重复')
            const start = Number(starts[0][1])
            const store = JSON.parse(stores[0][1])
            assert.ok(Number.isFinite(start) && start > 0)
            validateStore(store, 'SQLite')
            result.samples.push({index, pid: child.pid, start, store})
            save('desktop', result)
        } finally {
            clearTimeout(timer)
            if (child.exitCode === null && child.signalCode === null) {
                child.kill('SIGKILL')
                await new Promise(done => child.once('close', done))
            }
        }
    }
    result.complete = true
    save('desktop', result)
}

class Cdp {
    sequence = 0
    pending = new Map()

    constructor(socket) {
        this.socket = socket
        socket.addEventListener('message', event => {
            const response = JSON.parse(event.data)
            const pending = this.pending.get(response.id)
            if (!pending) return
            clearTimeout(pending.timer)
            this.pending.delete(response.id)
            if (response.error) pending.fail(new Error(JSON.stringify(response.error)))
            else pending.done(response.result)
        })
        socket.addEventListener('close', () => this.rejectPending())
        socket.addEventListener('error', () => this.rejectPending())
    }

    rejectPending() {
        for (const pending of this.pending.values()) {
            clearTimeout(pending.timer)
            pending.fail(new Error('浏览器调试连接关闭'))
        }
        this.pending.clear()
    }

    call(method, params = {}, sessionId) {
        const id = ++this.sequence
        return new Promise((done, fail) => {
            const timer = setTimeout(() => {
                this.pending.delete(id)
                fail(new Error('浏览器调试调用超时：' + method))
            }, 15000)
            this.pending.set(id, {done, fail, timer})
            try { this.socket.send(JSON.stringify({id, method, params, sessionId})) }
            catch (error) { clearTimeout(timer); this.pending.delete(id); fail(error) }
        })
    }
}

async function web() {
    const response = await fetch(new URL('/json/version', options.get('--cdp')), {signal: AbortSignal.timeout(15000)})
    assert.ok(response.ok, '无法查询浏览器调试端点')
    const version = await response.json()
    const socket = new WebSocket(version.webSocketDebuggerUrl)
    const cdp = new Cdp(socket)
    const result = report('navigation-time-origin-to-host-frame-callback')
    result.coldScope = 'fresh-browser-context-and-navigation-shared-browser-process'
    result.browser = version.Browser
    result.url = options.get('--url')
    save('web', result)
    try {
        await new Promise((done, fail) => {
            const timer = setTimeout(() => fail(new Error('浏览器调试连接超时')), 15000)
            socket.addEventListener('open', () => { clearTimeout(timer); done() }, {once: true})
            socket.addEventListener('error', () => { clearTimeout(timer); fail(new Error('浏览器调试连接失败')) }, {once: true})
        })
        for (let index = 0; index < iterations; index++) {
            const {browserContextId} = await cdp.call('Target.createBrowserContext', {disposeOnDetach: true})
            try {
                const {targetId} = await cdp.call('Target.createTarget', {url: 'about:blank', browserContextId})
                const {sessionId} = await cdp.call('Target.attachToTarget', {targetId, flatten: true})
                const call = (method, params) => cdp.call(method, params, sessionId)
                await call('Network.enable')
                await call('Network.setCacheDisabled', {cacheDisabled: true})
                await call('Network.setBypassServiceWorker', {bypass: true})
                const navigation = await call('Page.navigate', {url: result.url})
                assert.ok(!navigation.errorText, navigation.errorText)
                const deadline = Date.now() + 120000
                let value
                while (Date.now() < deadline) {
                    const observation = await call('Runtime.evaluate', {expression:
                        'document.body?.dataset.m9Store ? JSON.stringify({start: document.body.dataset.m9Start, store: document.body.dataset.m9Store, origin: performance.timeOrigin, href: location.href}) : null'})
                    assert.ok(!observation.exceptionDetails, '页面证据读取失败')
                    if (observation.result.value) { value = JSON.parse(observation.result.value); break }
                    await delay(250)
                }
                assert.ok(value, '页面没有提供启动和存储结果')
                const start = Number(value.start)
                const store = JSON.parse(value.store)
                assert.ok(Number.isFinite(start) && start > 0)
                assert.ok(Number.isFinite(value.origin) && value.origin > 0)
                assert.equal(value.href, new URL(result.url).href)
                validateStore(store, 'IndexedDB')
                const timings = await call('Runtime.evaluate', {expression: 'JSON.stringify({navigation: performance.getEntriesByType("navigation").map(e => e.toJSON()), paint: performance.getEntriesByType("paint").map(e => e.toJSON()), resources: performance.getEntriesByType("resource").map(e => e.toJSON()), memory: performance.memory ? {usedJSHeapSize: performance.memory.usedJSHeapSize, totalJSHeapSize: performance.memory.totalJSHeapSize} : null})'})
                assert.ok(!timings.exceptionDetails && timings.result.value, '网页性能记录缺失')
                const performance = JSON.parse(timings.result.value)
                assert.equal(performance.navigation.length, 1, '导航性能记录缺失或重复')
                assert.ok(performance.resources.some(row => new URL(row.name).pathname.endsWith('.wasm')), '没有实际加载网页模块')
                result.samples.push({index, targetId, start, origin: value.origin, store, performance})
                save('web', result)
                if (index === iterations - 1) {
                    const screenshot = await call('Page.captureScreenshot', {format: 'png'})
                    writeFileSync(resolve(output, 'web-last.png'), Buffer.from(screenshot.data, 'base64'))
                }
            } finally {
                await cdp.call('Target.disposeBrowserContext', {browserContextId})
            }
        }
        result.complete = true
        save('web', result)
    } finally {
        cdp.rejectPending()
        socket.close()
    }
}

if (platform !== 'web') await desktop()
if (platform !== 'desktop') await web()
