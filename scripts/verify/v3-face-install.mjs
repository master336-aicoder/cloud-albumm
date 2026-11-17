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

const profile = fs.mkdtempSync(path.join(os.tmpdir(), 'v3-face-'))
const child = spawn(exe, ['--headless=new', '--disable-gpu', '--no-first-run', '--remote-debugging-port=0', `--user-data-dir=${profile}`, 'about:blank'], { stdio: 'ignore', windowsHide: true })
let ws = null
let exitCode = 0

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
    }
  }
  await new Promise((resolve, reject) => { ws.onopen = resolve; ws.onerror = () => reject(new Error('CDP 连接失败')) })
  const send = (method, params = {}) => new Promise((resolve, reject) => {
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
  fs.mkdirSync(OUT, { recursive: true })

  await send('Page.navigate', { url: WEB + '/people' })
  const reason = await waitFor(() => evaluate(`(() => {
    const el = document.querySelector('.face-reason')
    if (!el) return null
    const code = el.getAttribute('data-reason')
    if (!code || code === 'NO_LIBRARY') return null
    return { code, text: el.innerText.trim() }
  })()`), 25000)
  if (!reason) throw new Error('人物页未出现原因区')
  const hasJump = await evaluate(`!!document.querySelector('[data-action="goto-face-settings"]')`)
  if (!hasJump) throw new Error('未渲染“前往系统设置”按钮')

  await evaluate(`document.querySelector('[data-action="goto-face-settings"]').click()`)
  const jumped = await waitFor(() => evaluate(`location.pathname.includes('/settings/system') && location.search.includes('tab=components')`), 15000)
  if (!jumped) throw new Error('跳转未携带 tab=components')
  const highlighted = await waitFor(() => evaluate(`document.querySelector('[data-component-id="face.model"]')?.classList.contains('is-highlight') ?? false`), 8000, 250)
  const panel = await evaluate(`(() => {
    const row = document.querySelector('[data-component-id="face.model"]')
    const actions = Array.from(document.querySelectorAll('[data-action]')).map((n) => n.getAttribute('data-action'))
    const text = document.body.innerText
    return {
      url: location.href,
      highlighted: document.querySelector('[data-component-id="face.model"]')?.classList.contains('is-highlight') ?? false,
      inViewport: row ? (() => { const r = row.getBoundingClientRect(); return r.top >= 0 && r.bottom <= window.innerHeight })() : false,
      actions,
      forbidden: /(重启服务|启用人脸功能|关闭人脸功能|停止服务)/.test(text)
    }
  })()`)
  await shot('v3x-jump.png')

  const result = {
    scenario: 'v3-face-install',
    reason,
    jumpUrl: panel.url,
    hasJumpButton: hasJump,
    highlighted: Boolean(highlighted) || panel.highlighted,
    inViewport: panel.inViewport,
    actionButtons: panel.actions,
    forbiddenControls: panel.forbidden,
    pass: Boolean(jumped) && (Boolean(highlighted) || panel.highlighted) && !panel.forbidden
      && (panel.actions.includes('install-face-model') || panel.actions.includes('reinstall-face-model'))
  }
  fs.writeFileSync(path.join(OUT, 'v3x-jump.json'), JSON.stringify(result, null, 2))
  console.log(JSON.stringify(result, null, 2))
  if (!result.pass) exitCode = 1
} catch (error) {
  exitCode = 1
  console.error('V47 验证失败：', error.message)
} finally {
  if (ws) { try { ws.send(JSON.stringify({ id: 999998, method: 'Browser.close' })) } catch { /* ignore */ } }
  await sleep(1000)
  if (child && child.exitCode === null) { try { child.kill() } catch { /* ignore */ } }
  for (let i = 0; i < 3; i++) { try { fs.rmSync(profile, { recursive: true, force: true }); break } catch { await sleep(500) } }
}
process.exit(exitCode)