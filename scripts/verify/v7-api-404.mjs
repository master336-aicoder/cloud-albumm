import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { spawn } from 'node:child_process'

const WEB = 'http://localhost:5173'
const API = 'http://localhost:8080'
const OUT_DIR = 'screenshots/map-labels'
const USER = process.env.V7_USER
const PASS = process.env.V7_PASSWORD
const HEADFUL = process.env.V7_HEADFUL === '1'
const ROUNDS = 3

const startedAt = new Date().toISOString()
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))

async function waitFor(fn, timeoutMs, intervalMs = 500) {
  const deadline = Date.now() + timeoutMs
  while (Date.now() < deadline) {
    const value = await fn()
    if (value) return value
    await sleep(intervalMs)
  }
  return null
}

function fail(code, message) {
  const error = new Error(message)
  error.v7ExitCode = code
  throw error
}

function findBrowser() {
  const candidates = [
    process.env.V7_BROWSER,
    'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
    'C:/Program Files/Microsoft/Edge/Application/msedge.exe',
    'C:/Program Files/Google/Chrome/Application/chrome.exe'
  ].filter(Boolean)
  return candidates.find((candidate) => fs.existsSync(candidate)) || null
}

let child = null
let ws = null
let profileDir = ''
let exitCode = 0
let browserLabel = ''

const interceptedUrls = []
let intercepted = 0

async function main() {
  if (!USER || !PASS) {
    fail(3, '缺少 V7_USER / V7_PASSWORD 环境变量')
  }

  try {
    const web = await fetch(WEB + '/')
    if (!web.ok) fail(3, '前端 5173 不可用')
  } catch {
    fail(3, '前端 5173 不可用')
  }
  try {
    const health = await fetch(API + '/actuator/health')
    const body = await health.json()
    if (body.status !== 'UP') fail(3, '后端 8080 未就绪')
  } catch {
    fail(3, '后端 8080 未就绪')
  }

  const exe = findBrowser()
  if (!exe) fail(3, '未找到 Edge/Chrome，可用 V7_BROWSER 指定')
  browserLabel = path.basename(exe)

  profileDir = fs.mkdtempSync(path.join(os.tmpdir(), 'v7-'))
  const args = [
    HEADFUL ? '--start-maximized' : '--headless=new',
    '--disable-gpu',
    '--no-first-run',
    '--no-default-browser-check',
    '--disable-extensions',
    '--remote-debugging-port=0',
    `--user-data-dir=${profileDir}`,
    'about:blank'
  ]
  child = spawn(exe, args, { stdio: 'ignore', windowsHide: true })

  const portFile = path.join(profileDir, 'DevToolsActivePort')
  const port = await waitFor(() => {
    if (!fs.existsSync(portFile)) return 0
    const lines = fs.readFileSync(portFile, 'utf8').trim().split(/\r?\n/)
    return Number(lines[0]) || 0
  }, 30000, 250)
  if (!port) fail(3, '浏览器调试端口未就绪')

  const targets = await waitFor(async () => {
    const response = await fetch(`http://127.0.0.1:${port}/json/list`)
    const list = await response.json()
    return list.find((target) => target.type === 'page') ? list : null
  }, 15000, 300)
  if (!targets) fail(3, '未找到浏览器页面 target')
  const page = targets.find((target) => target.type === 'page')

  ws = new WebSocket(page.webSocketDebuggerUrl)
  let seq = 0
  const pending = new Map()

  ws.onmessage = (event) => {
    const message = JSON.parse(event.data)
    if (message.id && pending.has(message.id)) {
      const item = pending.get(message.id)
      pending.delete(message.id)
      if (message.error) item.reject(new Error(JSON.stringify(message.error)))
      else item.resolve(message.result)
      return
    }
    if (message.method === 'Fetch.requestPaused') {
      const requestId = message.params.requestId
      const url = new URL(message.params.request.url)
      if (url.pathname === '/api/v1/map/packs') {
        intercepted++
        interceptedUrls.push(url.pathname)
        const body = Buffer.from(JSON.stringify({ code: 'CA-COM-404', message: 'not found' })).toString('base64')
        send('Fetch.fulfillRequest', {
          requestId,
          responseCode: 404,
          responseHeaders: [{ name: 'Content-Type', value: 'application/json' }],
          body
        }).catch(() => {})
      } else {
        send('Fetch.continueRequest', { requestId }).catch(() => {})
      }
    }
  }

  await new Promise((resolve, reject) => {
    ws.onopen = resolve
    ws.onerror = () => reject(new Error('CDP 连接失败'))
  })

  const send = (method, params = {}) => new Promise((resolve, reject) => {
    const id = ++seq
    pending.set(id, { resolve, reject })
    ws.send(JSON.stringify({ id, method, params }))
  })

  const evaluate = async (expression) => {
    const result = await send('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true })
    if (result.exceptionDetails) {
      throw new Error(result.exceptionDetails.exception?.description || result.exceptionDetails.text)
    }
    return result.result.value
  }

  await send('Runtime.enable')
  await send('Page.enable')
  await send('Network.enable')
  await send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 1000, deviceScaleFactor: 1, mobile: false })

  await send('Page.navigate', { url: WEB + '/login' })
  const loginForm = await waitFor(() => evaluate(`!!document.querySelector('input[autocomplete="username"]')`), 20000)
  if (!loginForm) fail(2, '登录页未加载')
  await evaluate(`(() => {
    const set = (el, v) => {
      const descriptor = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')
      descriptor.set.call(el, v)
      el.dispatchEvent(new Event('input', { bubbles: true }))
    }
    const inputs = Array.from(document.querySelectorAll('input'))
    set(inputs[0], ${JSON.stringify(USER)})
    set(inputs[1], ${JSON.stringify(PASS)})
    document.querySelector('button.submit')?.click()
    return true
  })()`)
  const loggedIn = await waitFor(() => evaluate(`location.pathname !== '/login'`), 20000)
  if (!loggedIn) fail(2, '登录失败（检查凭据或后端状态）')

  await send('Fetch.enable', { patterns: [{ urlPattern: '*/api/v1/map/packs*', requestStage: 'Request' }] })

  const rounds = []
  let lastUi = null
  for (let round = 1; round <= ROUNDS; round++) {
    const before = intercepted
    if (round === 1) await send('Page.navigate', { url: WEB + '/map' })
    else await send('Page.reload', { ignoreCache: true })

    const ui = await waitFor(async () => {
      const snapshot = await evaluate(`(() => {
        const alerts = Array.from(document.querySelectorAll('.offline-hint')).map((node) => node.innerText.trim())
        const canvas = document.querySelector('.maplibre canvas')
        return {
          path: location.pathname,
          alertCount: alerts.length,
          alertTexts: alerts,
          toastCount: document.querySelectorAll('.el-message').length,
          canvas: canvas ? { w: canvas.width, h: canvas.height } : null
        }
      })()`)
      return snapshot && snapshot.canvas && snapshot.canvas.w > 0 && snapshot.alertCount >= 1 ? snapshot : null
    }, 30000, 1000)

    if (!ui) fail(1, `第 ${round} 轮：地图未完成加载或未出现状态条`)
    const roundIntercepted = intercepted - before
    rounds.push({ round, ...ui, intercepted: roundIntercepted })
    lastUi = ui

    const hasApiWarning = ui.alertTexts.some((text) => text.includes('地图服务不可用') && text.includes('geo 模块'))
    const hasEmptyHint = ui.alertTexts.some((text) => text.includes('未检测到瓦片包'))
    if (ui.alertCount !== 1) fail(1, `第 ${round} 轮：状态条数量 ${ui.alertCount} != 1`)
    if (!hasApiWarning) fail(1, `第 ${round} 轮：缺少“地图服务不可用/geo 模块”文案`)
    if (hasEmptyHint) fail(1, `第 ${round} 轮：不应出现“未检测到瓦片包”`)
    if (ui.toastCount !== 0) fail(1, `第 ${round} 轮：出现 ${ui.toastCount} 条 toast`)
    if (!ui.canvas || ui.canvas.w <= 0 || ui.canvas.h <= 0) fail(1, `第 ${round} 轮：canvas 尺寸异常`)
    if (roundIntercepted < 1) fail(1, `第 ${round} 轮：未拦截到 packs 列表接口`)
  }

  if (interceptedUrls.some((url) => url !== '/api/v1/map/packs')) {
    fail(1, '拦截范围越过 packs 列表接口')
  }

  fs.mkdirSync(OUT_DIR, { recursive: true })
  const screenshotPath = path.join(OUT_DIR, HEADFUL ? '03-api-404-headful.png' : '03-api-404.png')
  const shot = await send('Page.captureScreenshot', { format: 'png' })
  fs.writeFileSync(screenshotPath, Buffer.from(shot.data, 'base64'))

  const result = {
    scenario: 'v7-api-404',
    url: WEB + '/map',
    apiBase: API,
    browser: browserLabel,
    mode: HEADFUL ? 'headful' : 'headless',
    intercepted,
    rounds,
    alertCount: lastUi.alertCount,
    alertTexts: lastUi.alertTexts,
    toastCount: lastUi.toastCount,
    canvas: lastUi.canvas,
    screenshot: screenshotPath.replace(/\\/g, '/'),
    exitCode: 0,
    startedAt,
    finishedAt: new Date().toISOString()
  }
  fs.writeFileSync(path.join(OUT_DIR, 'v7-api-404.json'), JSON.stringify(result, null, 2))
  console.log(JSON.stringify({ exitCode: 0, intercepted, rounds: rounds.map((item) => ({ round: item.round, alertCount: item.alertCount, toastCount: item.toastCount, canvas: item.canvas })), screenshot: result.screenshot }, null, 2))
}

try {
  await main()
} catch (error) {
  exitCode = error.v7ExitCode || 1
  console.error('V7 失败：', error.message)
  if (exitCode === 3) {
    console.error('环境/凭据问题，未产生验收结论')
  }
} finally {
  if (ws) {
    try { await new Promise((resolve) => { const id = 999999; ws.send(JSON.stringify({ id, method: 'Fetch.disable' })); setTimeout(resolve, 300) }) } catch { /* ignore */ }
    try { ws.send(JSON.stringify({ id: 999998, method: 'Browser.close' })) } catch { /* ignore */ }
  }
  await sleep(1000)
  if (child && child.exitCode === null) {
    try { child.kill() } catch { /* ignore */ }
  }
  if (profileDir) {
    for (let i = 0; i < 3; i++) {
      try {
        fs.rmSync(profileDir, { recursive: true, force: true })
        break
      } catch {
        await sleep(500)
      }
    }
  }
}

process.exit(exitCode)