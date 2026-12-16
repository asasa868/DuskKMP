/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 在验证机管理网页基准服务、独立浏览器及全部临时资源，采集生产包体积。
 */
import assert from 'node:assert/strict'
import {spawn, execFileSync} from 'node:child_process'
import {createServer} from 'node:http'
import {existsSync, readFileSync, mkdirSync, writeFileSync, readdirSync, statSync} from 'node:fs'
import {resolve, extname, sep} from 'node:path'
import {once} from 'node:events'
import {gzipSync, brotliCompressSync} from 'node:zlib'
import {setTimeout as delay} from 'node:timers/promises'

assert.equal(process.platform, 'win32', '只允许在指定的 Windows 验证机执行')
const output = resolve('build/reports/alignment/m9')
mkdirSync(output, {recursive: true})
const collector = resolve('samples/benchmark/tools/collect-desktop-web.mjs')
async function collect(args) {
    const child = spawn(process.execPath, [collector, ...args, '--output', output], {stdio: 'inherit'})
    const [code] = await once(child, 'exit')
    assert.equal(code, 0, '基准采集失败，原始结果已保留')
}
if (!process.argv.includes('--web-only')) await collect(['--platform', 'desktop'])
const roots = ['kotlin-webpack/wasmJs/productionExecutable', 'processedResources/wasmJs/main']
    .map(path => resolve('apps/composeApp/build', path))
assert.ok(roots.every(existsSync), '请先构建网页生产包')
const artifacts = []
function record(directory, root) {
    for (const name of readdirSync(directory)) {
        const file = resolve(directory, name)
        if (statSync(file).isDirectory()) record(file, root)
        else {
            const data = readFileSync(file)
            artifacts.push({path: file.slice(root.length + 1).replaceAll('\\', '/'), bytes: data.length,
                gzipBytes: gzipSync(data).length, brotliBytes: brotliCompressSync(data).length})
        }
    }
}
record(roots[0], roots[0])
writeFileSync(resolve(output, 'web-package.json'), JSON.stringify({schemaVersion: 1,
    scope: 'productionExecutable', compression: 'offline-estimate-server-sends-identity',
    artifacts, totalBytes: artifacts.reduce((sum, row) => sum + row.bytes, 0)}, null, 2))
const server = createServer((request, response) => {
    try {
        const key = decodeURIComponent(new URL(request.url, 'http://localhost').pathname).slice(1) || 'index.html'
        for (const root of roots) {
            const file = resolve(root, key)
            if (file.startsWith(root + sep) && existsSync(file) && statSync(file).isFile()) {
                const types = {'.js': 'text/javascript', '.html': 'text/html', '.wasm': 'application/wasm'}
                response.writeHead(200, {'Content-Type': types[extname(file)] || 'application/octet-stream', 'Cache-Control': 'no-store'})
                response.end(readFileSync(file))
                return
            }
        }
        response.writeHead(404).end()
    } catch { response.writeHead(400).end() }
})
server.listen(0, '127.0.0.1')
await once(server, 'listening')
const profile = resolve('build/m9-chrome-' + Date.now())
const chrome = spawn(process.env.CHROME_BIN || 'C:/Program Files/Google/Chrome/Application/chrome.exe',
    ['--headless', '--no-first-run', '--remote-debugging-port=0', '--user-data-dir=' + profile, 'about:blank'], {stdio: 'ignore'})
let chromeError
chrome.once('error', error => { chromeError = error })
try {
    for (let attempt = 0; attempt < 100 && !existsSync(resolve(profile, 'DevToolsActivePort')); attempt++) {
        assert.ok(!chromeError, String(chromeError))
        await delay(100)
    }
    const port = Number(readFileSync(resolve(profile, 'DevToolsActivePort'), 'utf8').split(/\s+/)[0])
    assert.ok(Number.isSafeInteger(port) && port > 0)
    await collect(['--platform', 'web', '--cdp', 'http://127.0.0.1:' + port,
        '--url', 'http://127.0.0.1:' + server.address().port + '/?m9'])
} finally {
    server.closeAllConnections()
    await new Promise(done => server.close(done))
    if (chrome.pid && chrome.exitCode === null) {
        // 只终止本脚本创建的进程树，不触碰其他浏览器或共享服务。
        try { execFileSync('taskkill', ['/PID', String(chrome.pid), '/T', '/F'], {stdio: 'ignore'}) }
        catch (error) { if (chrome.exitCode === null) throw error }
    }
    if (existsSync(profile)) {
        // 临时浏览器配置进入系统回收站，便于故障时恢复取证。
        execFileSync('powershell', ['-NoProfile', '-Command',
            'Add-Type -AssemblyName Microsoft.VisualBasic; [Microsoft.VisualBasic.FileIO.FileSystem]::DeleteDirectory($env:DUSK_TASK_PROFILE, [Microsoft.VisualBasic.FileIO.UIOption]::OnlyErrorDialogs, [Microsoft.VisualBasic.FileIO.RecycleOption]::SendToRecycleBin)'],
            {env: {...process.env, DUSK_TASK_PROFILE: profile}, stdio: 'inherit'})
    }
}
