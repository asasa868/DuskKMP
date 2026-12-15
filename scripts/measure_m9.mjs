/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 以独立桌面进程和无缓存浏览器导航采集原始样本。
 */
import {spawn, execFileSync} from 'node:child_process'
import {createServer} from 'node:http'
import {existsSync, readFileSync, mkdirSync, writeFileSync} from 'node:fs'
import {resolve, extname, sep} from 'node:path'
import {once} from 'node:events'
import {setTimeout as delay} from 'node:timers/promises'
import assert from 'node:assert/strict'

const out = resolve('build/reports/alignment/m9')
mkdirSync(out, {recursive:true})
function save(name, samples, engine) {
    assert.equal(samples.length, 10)
    for (const {start, store} of samples) {
        assert.ok(Number.isFinite(start) && start > 0)
        assert.equal(store.engine, engine)
        assert.equal(store.reopened, true)
        for (const times of [store.writeNs, store.readNs]) {
            assert.equal(times.length, 100)
            assert.ok(times.every(n => Number.isFinite(n) && n >= 0))
        }
    }
    writeFileSync(out + '/' + name + '.json', JSON.stringify(samples))
}
if (!process.argv.includes('--web-only')) {
const samples = []
for (let i = 0; i < 10; i++) {
    const output = execFileSync('java', ['-cp', 'apps/desktopApp/build/install/desktopApp/lib/*',
        'io.github.asasa868.dusk.samples.desktop.MainKt', '--m9', resolve('build/m9-store')],
        {encoding:'utf8', timeout:90000})
    const start = Number(output.match(/M9_START ([0-9.]+)/)?.[1])
    console.log('桌面', i, start)
    samples.push({start,store: JSON.parse(output.match(/M9_STORE (.*)/)[1])})
}
save('desktop', samples, 'SQLite')
}
const roots = ['kotlin-webpack/wasmJs/productionExecutable','processedResources/wasmJs/main'].map(x => resolve('apps/composeApp/build',x))
const server = createServer((req,res) => {
    const key = new URL(req.url, 'http://localhost').pathname.slice(1) || 'index.html'
    for (const root of roots) {
        const file = resolve(root,key)
        if (file.startsWith(root + sep) && existsSync(file)) {
            const types = {'.js':'text/javascript','.html':'text/html','.wasm':'application/wasm'}
            res.writeHead(200, {'Content-Type':types[extname(file)] || 'application/octet-stream','Cache-Control':'no-store'})
            return res.end(readFileSync(file))
        }
    }
    res.writeHead(404).end()
})
server.listen(0,'127.0.0.1')
await once(server,'listening')
const profile = resolve('build/m9-chrome-'+Date.now())
const chrome = spawn(process.env.CHROME_BIN || 'C:/Program Files/Google/Chrome/Application/chrome.exe',
    ['--headless','--no-first-run','--remote-debugging-port=0','--user-data-dir='+profile,'about:blank'],{stdio:'ignore'})
try {
    for (let n=0;n<100 && !existsSync(profile+'/DevToolsActivePort');n++) await delay(100)
    const port = readFileSync(profile+'/DevToolsActivePort','utf8').split(/\s+/)[0]
    let pages = []
    for (let n=0; n<60 && !pages.some(x=>x.type==='page'); n++) {
        await delay(200)
        const response = await fetch('http://127.0.0.1:'+port+'/json/list')
        const raw = await response.text()
        if (response.ok) pages = JSON.parse(raw)
    }
    assert.ok(pages.some(x => x.type === 'page'), '浏览器没有创建页面')
    const socket = new WebSocket(pages.find(x=>x.type==='page').webSocketDebuggerUrl)
    await once(socket,'open')
    let seq = 0
    async function call(method,params={}) {
        const id = ++seq
        socket.send(JSON.stringify({id,method,params}))
        for (;;) {
            const [msg] = await once(socket,'message',{signal:AbortSignal.timeout(15000)})
            const data = JSON.parse(msg.data)
            if (data.id === id) {assert.ok(!data.error,JSON.stringify(data.error));return data.result}
            if (data.method === 'Runtime.exceptionThrown') console.error(data.params.exceptionDetails.exception?.description)
        }
    }
    await call('Runtime.enable')
    const web=[]
    for (let i=0;i<10;i++) {
        await call('Page.navigate',{url:'http://127.0.0.1:'+server.address().port+'/?m9'})
        let value
        for (let n=0;n<240 && !value;n++) {
            await delay(250)
            const response=await call('Runtime.evaluate',{expression:'document.body?.dataset.m9Store && JSON.stringify([document.body.dataset.m9Start,document.body.dataset.m9Store,performance.timeOrigin])'})
            if (response.result.value) value=JSON.parse(response.result.value)
        }
        assert.ok(value,'缺少网页计时及存储结果')
        const [start,store,origin]=value
        assert.ok(!web.some(x=>x.origin===origin))
        console.log('网页',i,start)
        web.push({start:Number(start),store:JSON.parse(store),origin})
    }
    save('web',web,'IndexedDB')
    writeFileSync(out+'/browser.png',Buffer.from((await call('Page.captureScreenshot')).data,'base64'))
    await call('Browser.close')
    socket.close()
} finally {
    server.close()
    if (chrome.exitCode === null) chrome.kill()
}
