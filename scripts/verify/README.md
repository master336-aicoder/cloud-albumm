# scripts/verify

本目录存放前端页面的自动化验收脚本（Node 内置 `fetch` / `WebSocket` 驱动 CDP，无第三方依赖）。

## v7-api-404.mjs

验证「地图瓦片包列表接口返回 404」时的前端降级提示，即 AC-10 / V18。

### 前置条件

1. 前端 Vite 运行在 `http://localhost:5173`（仅 `localhost` 可用，`127.0.0.1` 不可用）。
2. 后端运行在 `http://localhost:8080`，且处于**有包正常态**（`GET /api/v1/map/packs` 返回 `china`）。
3. 本机安装 Edge 或 Chrome；也可用 `V7_BROWSER` 指定可执行文件路径。
4. 需要 dev 环境的登录账号。

### 执行

```powershell
$env:V7_USER = "admin"
$env:V7_PASSWORD = "<password>"
node scripts/verify/v7-api-404.mjs
```

```bash
V7_USER=admin V7_PASSWORD='<password>' node scripts/verify/v7-api-404.mjs
```

可选变量：

| 变量 | 作用 |
| --- | --- |
| `V7_BROWSER` | 指定浏览器可执行文件 |
| `V7_HEADFUL=1` | 有头模式复跑（无头 WebGL 失败时使用） |

### 断言与证据

- 仅拦截 `*/api/v1/map/packs*`，事件内再按 `pathname === '/api/v1/map/packs'` 精确匹配；`*.pmtiles`、`/clusters`、`/assets` 一律放行。
- 连续 3 轮刷新，每轮断言：状态条数量 = 1、文案含「地图服务不可用」「geo 模块」、不含「未检测到瓦片包」、toast = 0、canvas 宽高 > 0、本轮拦截数 ≥ 1。
- 证据：`screenshots/map-labels/03-api-404.png` 与 `screenshots/map-labels/v7-api-404.json`（不含账号、密码、token）。
- 与 V6 的区分：V6 是「接口成功但无包」，文案为「未检测到瓦片包」；本脚本是「接口 404」，文案为「地图服务不可用」。

### 退出码

| 码 | 含义 |
| --- | --- |
| 0 | 全部断言通过 |
| 1 | 断言失败 |
| 2 | 登录失败 |
| 3 | 环境/凭据问题（端口未就绪、浏览器缺失等） |

### 排查

- `前端 5173 不可用`：确认 Vite 启动，使用 `localhost` 而非 `127.0.0.1`。
- `后端 8080 未就绪`：检查 `/actuator/health` 与瓦片包目录。
- `登录失败`：确认账号为 dev demo 账号，或改用 `V7_USER` / `V7_PASSWORD`。
- `canvas 尺寸异常`：用 `V7_HEADFUL=1` 复跑，证据写入 `03-api-404-headful.png`，不覆盖无头证据。
## v-face-status.mjs

验证人物页“不可用原因区”与系统设置“组件与工具包”面板。

### 前置条件

1. 前端 `http://localhost:5173`，后端 `http://localhost:8080`。
2. 登录账号具备 OWNER/ADMIN；模型缺失场景为天然原因场景。
3. 本机安装 Edge/Chrome（可用 `V7_BROWSER` 指定）。

### 执行

```powershell
$env:FACE_PASSWORD = "<password>"
node scripts/verify/v-face-status.mjs
```

可选 `FACE_USER`（默认 `admin`）。

### 断言与证据

- `/people`：`.face-reason` 数量为 1、`data-reason` 为原因码、文本含分类与指引；“人物识别”按钮 disabled；“聚类”按钮 enabled（模型缺失下仍可用）。
- `/settings/system` → “组件与工具包”：`.component-row` 为 12（7 组件 + 5 工具包），状态文本为中文四态。
- 证据：`screenshots/face-status/01-people-reason.png`、`screenshots/face-status/02-system-components.png`。
- 退出码：0 通过 / 1 断言失败 / 3 凭据或环境问题。
## v-face-unavailable.mjs

对 `/api/v1/ai/models` 做**浏览器会话内**注入，验证原因分类：

| 注入 | 期望 `data-reason` | 期望文案 |
| --- | --- | --- |
| 404 | `API_MISSING` | 接口不可用 |
| 500 | `SERVER_ERROR` | 检测失败（服务异常） |
| `TimedOut` | `BACKEND_UNREACHABLE` | 后端不可达 |

### 执行

```powershell
$env:FACE_PASSWORD = "<password>"
node scripts/verify/v-face-unavailable.mjs
```

证据：`screenshots/face-status/v6-404.png`、`v6-500.png`、`v7-timeout.png`、`v6-inject.json`。
退出码：0 全部通过 / 1 断言失败 / 3 凭据或环境问题。

> 注入仅作用于浏览器会话，退出即失效；不修改产品代码、yml 或 8080/5173 进程。