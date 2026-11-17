import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { spawn } from 'node:child_process'

const WEB = 'http://localhost:5173'
const OUT = 'screenshots/face-status'
const USER = process.env.FACE_USER || 'admin'
const PASS = process.env.FACE_PASSWORD
if (!PASS) {
  console.error('缺少 FACE_PASSWORD')
  process.exit(3)
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
async function waitFor(fn, timeoutMs, intervalMs = 500) {
  const deadline = Date.now() + timeoutMs
  while (Date.now() < deadline) {
    const value = await fn()
    if (value) return value
    await sleep(intervalMs)
  }
  return null
}
const exe = [
  process.env.V7_BROWSER,
  'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
  'C:/Program Files/Microsoft/Edge/Application/msedge.exe',
  'C:/Program Files/Google/Chrome/Application/chrome.exe'
].filter(Boolean).find((p) => fs.existsSync(p))
if (!exe) { console.error('未找到浏览器'); process.exit(3) }

const profile = fs.mkdtempSync(path.join(os.tmpdir(), 'face-inject-'))
const child = spawn(exe, ['--headless=new', '--disable-gpu', '--no-first-run', '--remote-debugging-port=0', `--user-data-dir=${profile}`, 'about:blank'], { stdio: 'ignore', windowsHide: true })
let ws = null
let exitCode = 0
let mode = 'none'
let send = null
const injected = []

try {
  const portFile = path.join(profile, 'DevToolsActivePort')
  const port = await waitFor(() => fs.existsSync(portFile) ? Number(fs.readFileSync(portFile, 'utf8').trim().split(/\r?\n/)[0]) : 0, 30000, 250)
  if (!port) throw new Error('调试端口未就绪')
  const target = await waitFor(async () => (await (await fetch(`http://127.0.0.1:${port}/json/list`)).json()).find((t) => t.type === 'page'), 15000, 300)
  if (!target) throw new Error('未找到页面 target')

  ws = new WebSocket(target.webSocketDebuggerUrl)
  let seq = 0
  const pending = new Map()
  ws.onmessage = (event) => {
    const message = JSON.parse(event.data)
    if (message.id && pending.has(message.id)) {
      const item = pending.get(message.id)
      pending.delete(message.id)
      message.error ? item.reject(new Error(JSON.stringify(message.error))) : item.resolve(message.result)
      return
    }
    if (message.method === 'Fetch.requestPaused') {
      const requestId = message.params.requestId
      const pathname = new URL(message.params.request.url).pathname
      if (pathname !== '/api/v1/ai/models' || mode === 'none') {
        send('Fetch.continueRequest', { requestId }).catch(() => {})
        return
      }
      injected.push({ mode, pathname })
      if (mode === 'timeout') {
        send('Fetch.failRequest', { requestId, errorReason: 'TimedOut' }).catch(() => {})
      } else {
        const code = Number(mode)
        const body = Buffer.from(JSON.stringify({ code: code === 404 ? 'CA-COM-404' : 'CA-COM-500', message: 'injected' })).toString('base64')
        send('Fetch.fulfillRequest', {
          requestId,
          responseCode: code,
          responseHeaders: [{ name: 'Content-Type', value: 'application/json' }],
          body
        }).catch(() => {})
      }
    }
  }
  await new Promise((resolve, reject) => { ws.onopen = resolve; ws.onerror = () => reject(new Error('CDP 连接失败')) })
  send = (method, params = {}) => new Promise((resolve, reject) => {
    const id = ++seq
    pending.set(id, { resolve, reject })
    ws.send(JSON.stringify({ id, method, params }))
  })
  const evaluate = async (expression) => {
    const result = await send('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true })
    if (result.exceptionDetails) throw new Error(result.exceptionDetails.exception?.description || result.exceptionDetails.text)
    return result.result.value
  }
  const shot = async (name) => {
    const result = await send('Page.captureScreenshot', { format: 'png' })
    fs.writeFileSync(path.join(OUT, name), Buffer.from(result.data, 'base64'))
  }

  await send('Runtime.enable')
  await send('Page.enable')
  await send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 1000, deviceScaleFactor: 1, mobile: false })

  await send('Page.navigate', { url: WEB + '/login' })
  await waitFor(() => evaluate(`!!document.querySelector('input[autocomplete="username"]')`), 20000)
  await evaluate(`(() => {
    const set = (el, v) => { const d = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value'); d.set.call(el, v); el.dispatchEvent(new Event('input', { bubbles: true })) }
    const i = Array.from(document.querySelectorAll('input'))
    set(i[0], ${JSON.stringify(USER)}); set(i[1], ${JSON.stringify(PASS)})
    document.querySelector('button.submit')?.click()
  })()`)
  await waitFor(() => evaluate(`location.pathname !== '/login'`), 20000)
  await send('Page.navigate', { url: WEB + '/' })
  await sleep(2500)

  fs.mkdirSync(OUT, { recursive: true })
  await send('Fetch.enable', { patterns: [{ urlPattern: '*/api/v1/ai/models*', requestStage: 'Request' }] })

  const cases = [
    { mode: '404', expect: 'API_MISSING', keyword: '接口不可用', shot: 'v6-404.png' },
    { mode: '500', expect: 'SERVER_ERROR', keyword: '服务异常', shot: 'v6-500.png' },
    { mode: 'timeout', expect: 'BACKEND_UNREACHABLE', keyword: '后端不可达', shot: 'v7-timeout.png' }
  ]
  const rounds = []
  for (const testCase of cases) {
    mode = testCase.mode
    await send('Page.navigate', { url: WEB + '/people' })
    const ui = await waitFor(async () => {
      const snapshot = await evaluate(`(() => {
        const reasons = Array.from(document.querySelectorAll('.face-reason'))
        const buttons = Array.from(document.querySelectorAll('button'))
        const indexBtn = buttons.find((b) => b.innerText.trim().includes('人物识别'))
        const clusterBtn = buttons.find((b) => b.innerText.trim() === '聚类')
        return {
          count: reasons.length,
          codes: reasons.map((r) => r.getAttribute('data-reason')),
          text: reasons.map((r) => r.innerText.trim()).join(' | '),
          indexDisabled: indexBtn ? indexBtn.disabled : null,
          clusterDisabled: clusterBtn ? clusterBtn.disabled : null
        }
      })()`)
      return snapshot && snapshot.count === 1 && snapshot.codes[0] !== 'NO_LIBRARY' ? snapshot : null
    }, 25000, 500)
    if (!ui) throw new Error(`注入 ${testCase.mode}：未出现原因区`)
    const pass = ui.codes[0] === testCase.expect
      && ui.text.includes(testCase.keyword)
      && ui.indexDisabled === true

    rounds.push({ mode: testCase.mode, expect: testCase.expect, ...ui, pass })
    await shot(testCase.shot)
  }

  const result = {
    scenario: 'v6-v7-inject',
    rounds,
    injectedCount: injected.length,
    allPass: rounds.every((round) => round.pass),
    fingerprint: { web: WEB, browser: path.basename(exe) },
    finishedAt: new Date().toISOString()
  }
  fs.writeFileSync(path.join(OUT, 'v6-inject.json'), JSON.stringify(result, null, 2))
  console.log(JSON.stringify(result, null, 2))
  if (!result.allPass) exitCode = 1
} catch (error) {
  exitCode = 1
  console.error('注入验证失败：', error.message)
} finally {
  if (ws) { try { ws.send(JSON.stringify({ id: 999998, method: 'Browser.close' })) } catch { /* ignore */ } }
  await sleep(1000)
  if (child && child.exitCode === null) { try { child.kill() } catch { /* ignore */ } }
  for (let i = 0; i < 3; i++) { try { fs.rmSync(profile, { recursive: true, force: true }); break } catch { await sleep(500) } }
}
process.exit(exitCode)