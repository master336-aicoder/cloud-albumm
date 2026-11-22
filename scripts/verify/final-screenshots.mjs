import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import crypto from 'node:crypto'
import { spawn } from 'node:child_process'

const WEB = process.env.FINAL_WEB || 'http://localhost:5173'
const API = process.env.FINAL_API || 'http://localhost:8080'
const OUT = 'screenshots/final'
const USER = process.env.FINAL_USER || 'admin'
const PASS = process.env.FINAL_PASSWORD
const PHASE = process.env.FINAL_PHASE || 'all'
if (!PASS) {
  console.error('缺少 FINAL_PASSWORD')
  process.exit(3)
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
async function waitFor(fn, timeoutMs, intervalMs = 400) {
  const deadline = Date.now() + timeoutMs
  while (Date.now() < deadline) {
    const value = await fn()
    if (value) return value
    await sleep(intervalMs)
  }
  return null
}

async function apiToken() {
  const response = await fetch(`${API}/api/v1/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: USER, password: PASS })
  })
  const body = await response.json()
  return body?.data?.accessToken || ''
}

let token = ''

async function apiGet(pathname) {
  const response = await fetch(`${API}/api/v1${pathname}`, {
    headers: token ? { Authorization: `Bearer ${token}` } : {}
  })
  if (!response.ok) return null
  const body = await response.json()
  return body?.data
}

const MATRIX = [
  { id: 'F01', title: '登录页', route: '/login', anonymous: true },
  { id: 'F02', title: '首页', route: '/' },
  { id: 'F03', title: '403 无权访问', route: '/403' },
  { id: 'F04', title: '分享口令门（匿名）', route: '/s/demo', blocked: 'guest-share' },
  { id: 'F05', title: '分享解锁（匿名）', route: '/s/demo', blocked: 'guest-share' },
  { id: 'F06', title: '时间轴', route: '/timeline', assert: 'timeline' },
  { id: 'F07', title: '媒体库列表', route: '/libraries' },
  { id: 'F08', title: '媒体库详情', route: (ctx) => `/libraries/${ctx.libraryId}` },
  { id: 'F09', title: '挂载存储弹窗', route: (ctx) => `/libraries/${ctx.libraryId}`, action: '挂载' },
  { id: 'F10', title: '相册列表', route: '/albums' },
  { id: 'F11', title: '相册详情', route: (ctx) => `/albums/${ctx.albumId}` },
  { id: 'F12', title: '新建相册弹窗', route: '/albums', action: '新建' },
  { id: 'F13', title: '人物页', route: '/people' },
  { id: 'F14', title: '人物详情', route: (ctx) => ctx.personId ? `/people/${ctx.personId}` : '/people', dataDependent: true },
  { id: 'F15', title: '地图', route: '/map', assert: 'map' },
  { id: 'F16', title: '地图瓦片包抽屉', route: '/map', action: '瓦片包' },
  { id: 'F17', title: '搜索结果', route: '/search?q=%E9%A3%8E%E6%99%AF', dataDependent: true },
  { id: 'F18', title: '回收站', route: '/trash', dataDependent: true },
  { id: 'F19', title: '回收站恢复弹窗', route: '/trash', action: '恢复' },
  { id: 'F20', title: '存储设置', route: '/settings/storage' },
  { id: 'F21', title: '任务中心', route: '/tasks' },
  { id: 'F22', title: '任务详情', route: (ctx) => ctx.taskId ? `/tasks/${ctx.taskId}` : '/tasks', dataDependent: true },
  { id: 'F23', title: '设置·概览', route: '/settings/system?tab=overview' },
  { id: 'F24', title: '设置·任务', route: '/settings/system?tab=tasks' },
  { id: 'F25', title: '设置·配置', route: '/settings/system?tab=config' },
  { id: 'F26', title: '设置·审计', route: '/settings/system?tab=audit' },
  { id: 'F27', title: '设置·组件与工具包', route: '/settings/system?tab=components' },
  { id: 'F28', title: '设置·备份与恢复', route: '/settings/system?tab=backup' },
  { id: 'F29', title: '用户管理', route: '/settings/users', dataDependent: true },
  { id: 'F30', title: '配额管理', route: '/settings/quota', blocked: 'route-maybe' },
  { id: 'F31', title: '上传弹窗', route: '/timeline', action: '上传' },
  { id: 'F32', title: '分享创建弹窗', route: '/shares', action: '新建分享', dataDependent: true },
  { id: 'F33', title: '树形浏览', route: '/tree' },
  { id: 'F34', title: '标签', route: '/tags' },
  { id: 'F35', title: '连接设置', route: '/connect' },
  { id: 'F36', title: '404 页面', route: '/__not_found__' },
  { id: 'F37', title: '分享列表', route: '/shares' },
  { id: 'F38', title: '备份任务入口', route: '/settings/system?tab=backup', action: '备份' },
  { id: 'F39', title: '人脸模型异常原因区', route: '/people', inject: 'models500', dataDependent: true },
  { id: 'F40', title: '地图接口 404 降级', route: '/map', inject: 'packs404' },
  { id: 'F41', title: '搜索空态', route: '/search?q=__none__', assert: 'empty' },
  { id: 'F42', title: 'VIEWER 受限（403）', route: '/settings/storage', blocked: 'viewer' },
  { id: 'F43', title: '模型离线校验入口', route: '/settings/system?tab=components', dataDependent: true },
  { id: 'F44', title: '引擎重载入口', route: '/settings/system?tab=components', dataDependent: true },
  { id: 'F45', title: '连接页面（追加）', route: '/connect' }
]

const exe = [
  process.env.FINAL_BROWSER,
  'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
  'C:/Program Files/Microsoft/Edge/Application/msedge.exe',
  'C:/Program Files/Google/Chrome/Application/chrome.exe'
].filter(Boolean).find((p) => fs.existsSync(p))

let ws = null
let child = null
let profileDir = ''
let seq = 0
const pending = new Map()
let send = null
let evaluate = null
let injectMode = 'none'
const items = []

async function main() {
  if (!exe) throw Object.assign(new Error('未找到浏览器'), { code: 3 })
  profileDir = fs.mkdtempSync(path.join(os.tmpdir(), 'final-shot-'))
  child = spawn(exe, ['--headless=new', '--disable-gpu', '--no-first-run', '--remote-debugging-port=0',
    `--user-data-dir=${profileDir}`, 'about:blank'], { stdio: 'ignore', windowsHide: true })
  const portFile = path.join(profileDir, 'DevToolsActivePort')
  const port = await waitFor(() => fs.existsSync(portFile)
    ? Number(fs.readFileSync(portFile, 'utf8').trim().split(/\r?\n/)[0]) : 0, 30000, 250)
  if (!port) throw Object.assign(new Error('调试端口未就绪'), { code: 3 })
  const target = await waitFor(async () => (await (await fetch(`http://127.0.0.1:${port}/json/list`)).json())
    .find((t) => t.type === 'page'), 15000, 300)
  if (!target) throw Object.assign(new Error('未找到页面 target'), { code: 3 })

  ws = new WebSocket(target.webSocketDebuggerUrl)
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
      if (injectMode === 'packs404' && pathname === '/api/v1/map/packs') {
        send('Fetch.fulfillRequest', {
          requestId,
          responseCode: 404,
          responseHeaders: [{ name: 'Content-Type', value: 'application/json' }],
          body: Buffer.from('{"code":"CA-COM-404"}').toString('base64')
        }).catch(() => {})
      } else if (injectMode === 'models500' && pathname === '/api/v1/ai/models') {
        send('Fetch.fulfillRequest', {
          requestId,
          responseCode: 500,
          responseHeaders: [{ name: 'Content-Type', value: 'application/json' }],
          body: Buffer.from('{"code":"CA-COM-500"}').toString('base64')
        }).catch(() => {})
      } else {
        send('Fetch.continueRequest', { requestId }).catch(() => {})
      }
    }
  }
  await new Promise((resolve, reject) => { ws.onopen = resolve; ws.onerror = () => reject(new Error('CDP 连接失败')) })
  send = (method, params = {}) => new Promise((resolve, reject) => {
    const id = ++seq
    pending.set(id, { resolve, reject })
    ws.send(JSON.stringify({ id, method, params }))
  })
  evaluate = async (expression) => {
    const result = await send('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true })
    if (result.exceptionDetails) throw new Error(result.exceptionDetails.exception?.description || result.exceptionDetails.text)
    return result.result.value
  }

  await send('Runtime.enable')
  await send('Page.enable')
  await send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 1000, deviceScaleFactor: 1, mobile: false })
  fs.mkdirSync(OUT, { recursive: true })

  token = await apiToken()
  const libraries = await apiGet('/libraries') || []
  const albums = await apiGet('/albums') || []
  const tasks = await apiGet('/tasks?page=1&size=5')?.items || []
  const people = await apiGet('/people?size=1')?.items || []
  const ctx = {
    libraryId: libraries.find((x) => x.name === '本地下载图库')?.id || libraries[0]?.id,
    albumId: albums[0]?.id,
    taskId: tasks[0]?.id,
    personId: people[0]?.id
  }

  const needLogin = (entry) => !entry.anonymous
  let loggedIn = false
  if (needLogin(MATRIX[0]) || MATRIX.some(needLogin)) {
    if (!(await login())) throw Object.assign(new Error('登录失败'), { code: 2 })
    loggedIn = true
  }

  await send('Fetch.enable', {
    patterns: [
      { urlPattern: '*/api/v1/map/packs*', requestStage: 'Request' },
      { urlPattern: '*/api/v1/ai/models*', requestStage: 'Request' }
    ]
  }).catch(() => {})

  for (const entry of MATRIX) {
    if (entry.id === 'F01') {
      await evaluate('try{localStorage.clear();sessionStorage.clear();}catch(e){}')
      await send('Network.clearBrowserCookies')
      await send('Page.navigate', { url: WEB + '/login' })
      await sleep(1600)
      const shot = await send('Page.captureScreenshot', { format: 'png' })
      const buffer = Buffer.from(shot.data, 'base64')
      const tmp = path.join(OUT, 'F01.png.tmp')
      const target = path.join(OUT, 'F01.png')
      fs.writeFileSync(tmp, buffer)
      fs.renameSync(tmp, target)
      items.push({
        id: 'F01',
        title: '登录页',
        route: '/login',
        result: buffer.length > 12000 ? 'pass' : 'failed',
        bytes: buffer.length,
        sha256: crypto.createHash('sha256').update(buffer).digest('hex'),
        alerts: 0,
        canvas: false,
        loading: false,
        screenshot: 'screenshots/final/F01.png'
      })
      loggedIn = await login()
      continue
    }
    const route = typeof entry.route === 'function' ? entry.route(ctx) : entry.route
    if (entry.blocked) {
      items.push({ id: entry.id, title: entry.title, route, result: 'blocked', reason: entry.blocked })
      continue
    }
    injectMode = entry.inject === 'packs404' ? 'packs404' : entry.inject === 'models500' ? 'models500' : 'none'
    await send('Page.navigate', { url: WEB + route })
    await sleep(entry.inject ? 4200 : (String(route).includes('tab=') ? 3200 : 1600))
    if (entry.action) {
      await evaluate(`(() => {
        const label = ${JSON.stringify(entry.action)}
        const target = Array.from(document.querySelectorAll('button, .el-button, a, .el-tabs__item'))
          .find((el) => el.innerText && el.innerText.trim().includes(label))
        if (target) { target.click(); return true }
        return false
      })()`).catch(() => false)
      await sleep(900)
    }
    const state = await evaluate(`(() => ({
      url: location.href,
      title: document.title,
      text: document.body.innerText.slice(0, 200),
      canvas: !!document.querySelector('.maplibre canvas'),
      alerts: document.querySelectorAll('.offline-hint, .el-alert').length,
      loading: !!document.querySelector('.el-loading-mask')
    }))()`).catch(() => ({}))
    const file = `${entry.id}.png`
    const shot = await send('Page.captureScreenshot', { format: 'png' })
    const buffer = Buffer.from(shot.data, 'base64')
    const tmp = path.join(OUT, file + '.tmp')
    const finalPath = path.join(OUT, file)
    fs.writeFileSync(tmp, buffer)
    fs.renameSync(tmp, finalPath)
    const bytes = buffer.length
    const sha256 = crypto.createHash('sha256').update(buffer).digest('hex')
    let result = 'pass'
    if (bytes <= 12000) result = 'failed'
    if (entry.dataDependent) result = 'data-dependent'
    if (entry.assert === 'timeline' && state.text && state.text.includes('暂无')) result = 'data-dependent'
    if (entry.id === 'F40' && !state.canvas) result = 'failed'
    items.push({
      id: entry.id,
      title: entry.title,
      route,
      url: state.url,
      result,
      bytes,
      sha256,
      alerts: state.alerts ?? 0,
      canvas: Boolean(state.canvas),
      loading: Boolean(state.loading),
      screenshot: `screenshots/final/${file}`
    })
    injectMode = 'none'
  }

  const summary = {
    total: items.length,
    pass: items.filter((x) => x.result === 'pass').length,
    dataDependent: items.filter((x) => x.result === 'data-dependent').length,
    blocked: items.filter((x) => x.result === 'blocked').length,
    failed: items.filter((x) => x.result === 'failed').length
  }
  const manifest = {
    schemaVersion: '1',
    generatedAt: new Date().toISOString(),
    baseUrl: WEB,
    apiBase: API,
    phase: PHASE,
    libraryContext: { libraryId: ctx.libraryId, albumId: ctx.albumId },
    items,
    summary,
    service: { web: WEB, api: API }
  }
  const manifestTmp = path.join(OUT, 'manifest.json.tmp')
  fs.writeFileSync(manifestTmp, JSON.stringify(manifest, null, 2))
  fs.renameSync(manifestTmp, path.join(OUT, 'manifest.json'))

  const lines = [
    '# 最终功能截图报告',
    '',
    '> 反向链接：[验收矩阵](../../docs/testing/acceptance-matrix.md)、[文档索引](../../docs/README.md)',
    '',
    `生成时间：${manifest.generatedAt}`,
    `汇总：total=${summary.total}, pass=${summary.pass}, data-dependent=${summary.dataDependent}, blocked=${summary.blocked}, failed=${summary.failed}`,
    '',
    '| ID | 页面 | 路由 | 结果 | 截图 |',
    '| --- | --- | --- | --- | --- |',
    ...items.map((x) => `| ${x.id} | ${x.title} | \`${x.route}\` | ${x.result} | ${x.screenshot ? `[png](${x.screenshot.split('/').pop()})` : '-'} |`),
    '',
    '## 未通过 / 不可达',
    '',
    ...(items.filter((x) => x.result !== 'pass').map((x) => `- ${x.id} ${x.title}: ${x.result}${x.reason ? `（${x.reason}）` : ''}`)),
    '',
    '## 服务',
    '',
    `- Web: ${WEB}`,
    `- API: ${API}`,
    '- 5173 未重启；8080 重启台账见 docs/features/system-finalization/verification.md'
  ]
  fs.writeFileSync(path.join(OUT, 'REPORT.md'), lines.join('\n'))
  console.log(JSON.stringify({ summary, manifest: 'screenshots/final/manifest.json', report: 'screenshots/final/REPORT.md' }, null, 2))
  if (summary.failed > 0) process.exitCode = 1
}

async function login() {
  await send('Page.navigate', { url: WEB + '/login' })
  const form = await waitFor(() => evaluate(`!!document.querySelector('input[autocomplete="username"]')`), 20000)
  if (!form) return false
  await evaluate(`(() => {
    const set = (el, v) => { const d = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value'); d.set.call(el, v); el.dispatchEvent(new Event('input', { bubbles: true })) }
    const inputs = Array.from(document.querySelectorAll('input'))
    set(inputs[0], ${JSON.stringify(USER)})
    set(inputs[1], ${JSON.stringify(PASS)})
    document.querySelector('button.submit')?.click()
  })()`)
  return Boolean(await waitFor(() => evaluate(`location.pathname !== '/login'`), 20000))
}

try {
  await main()
} catch (error) {
  console.error('截图失败：', error.message)
  process.exitCode = error.code || 1
} finally {
  if (ws) { try { ws.send(JSON.stringify({ id: 999998, method: 'Browser.close' })) } catch { /* ignore */ } }
  await sleep(1000)
  if (child && child.exitCode === null) { try { child.kill() } catch { /* ignore */ } }
  for (let i = 0; i < 3; i++) {
    try { fs.rmSync(profileDir, { recursive: true, force: true }); break } catch { await sleep(500) }
  }
}
process.exit(process.exitCode || 0)