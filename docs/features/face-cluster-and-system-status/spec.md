---
feature_ids: [F-FACE-01, F-SYS-01]
related_features: [F-MAP-01]
topics: [face, ai-model, diagnostics, observability, system-status, toolchain, security]
doc_kind: spec
created: 2026-11-17
baseline_features: ../map-place-labels/spec-v2.md
inherits: [服务保护(8080/5173), 验收口径(非假通过), 配置基准(相对进程工作目录), 脱敏与证据不外泄凭据]
---

# F-FACE-01 / F-SYS-01：人物识别可用性诊断 + 系统设置组件与工具包状态

> Status: spec（本文件为需求规格，不含实现方案，不改任何业务代码）
> 目录选择说明：本需求是**新特性**（诊断交互 + 可观测性面板），不属于 `map-place-labels`（F-MAP-01）的能力面，故新建目录。仅**继承**其仍然适用的项目约定：
> 1. **服务保护**：默认不重启 8080/5173，验证优先采用"会话内故障注入（CDP）"，需要重启时必须记录 PID → 仅停目标端口 → 采集 → 恢复并复核；禁止杀 5173。
> 2. **验收口径**：不以"HTTP 200"作为成功判据，必须校验内容语义（本文件对"模型可用""字形合法""组件正常"均给出可复现判据）。
> 3. **配置基准**：所有相对路径以**进程工作目录**为基准；开发态 cwd = 仓库根；生产由 `APP_DATA_DIR` 决定。
> 4. **脱敏**：证据、日志、页面、接口响应均不得出现账号口令、token、密钥、含用户名的绝对路径。

---

## 0. 摘要

| 项 | 内容 |
| --- | --- |
| 需求性质 | 1 个缺陷排查与修复（人物识别/聚类按钮不可用且无原因）+ 1 个可观测性增强（组件/工具包状态面板） |
| 影响页面 | `/people`（人物）、`/settings/system`（系统设置） |
| 是否新增接口 | 是，建议 1 个只读接口 `GET /api/v1/system/components`（见开放问题 Q1） |
| 是否改 HTTP 契约 | 是（小幅）：`/ai/models` 需补"不可用原因"并脱敏路径（见 AC-F8/F9） |
| 是否改数据模型 | 否（无新增表、无迁移） |
| 是否新增运行时依赖 | 否（探测复用既有服务与文件系统） |
| 是否可回滚 | 是（接口可下线、页面可回退；无数据变更） |

---

## 1. Why

### 1.1 缺陷侧：按钮"灰掉"但页面不说为什么

在 `/people` 页面，"人物识别"与"聚类"两个按钮的可用性完全由 `modelsReady` 决定，而 `modelsReady` 只来自一次 `/ai/models` 调用；一旦该调用失败或返回不可用，页面把结果吞掉（`catch(() => [])`），用户只看到两个灰按钮，**没有任何原因、没有下一步动作**。这直接违反"可解释的禁用态"原则：禁用必须给出原因与解法。

更严重的是四处**口径不一致**，导致"用户以为自己已经装好了"：

1. 后端读取模型目录与安装脚本写入目录**不是同一个**（见 E4/E6），按官方脚本安装后仍然禁用。
2. `/ai/models` 的 `available` 判定与运行期 `available()` 判定**不是同一套**（见 E3），可出现"接口说可用、引擎实际没加载"。
3. 引擎初始化失败只写一行 WARN 日志（见 E8），**没有任何对外状态**，任务以"0 结果成功"收场。
4. "聚类"本身**不依赖** ONNX 模型（见 E10），却和"人物识别"共用同一个禁用条件，属于**错误耦合**——模型缺失时聚类本应仍然可用。

### 1.2 可观测性侧：系统设置缺一张"环境体检表"

当前系统设置只有概览/任务/配置/审计/备份五个 tab；`/system/info` 返回的是硬编码的 `name/version/runtime`（见 E17），无法回答运维最常问的四个问题：**AI 模型装了吗？瓦片包装了吗？字形齐了吗？工具链齐了吗？** 每次排障都要回到命令行逐个 `ls`，且不同人得出的结论不一致（历史上已出现"200 即成功"的假通过，见 F-MAP-01 spec-v2 E9）。

因此需要一个**只读、可脱敏、可刷新、状态可区分**的体检视图，把"环境事实"从命令行搬到页面，并复用既有判定口径（尤其是字形合法性口径）。

---

## 2. What

### 2.1 人物识别/聚类可用性（F-FACE-01）

1. 页面必须在按钮**不可用时**显示**常驻原因区**（不仅是 tooltip），包含：原因分类 + 一行摘要 + 可执行的解决指引。
2. 原因分类至少覆盖：模型未安装、模型文件损坏、引擎加载失败、模型功能被显式关闭、权限不足、后端接口不存在（404）、后端不可达/超时、未选择媒体库。
3. **按动作分别判定可用性**：人物识别（依赖模型）与聚类（不依赖模型）不再共用同一个条件。
4. 提供"重新检测"入口，检测后即时更新按钮与原因，无需整页刷新。
5. 后端 `/ai/models` 必须能表达"为什么不可用"，并**脱敏**路径；`/ai:face-index` 的错误文案中的安装指引必须与实际路径一致。
6. 重复点击"聚类"必须产生可感知的结果（新建任务或明确提示已存在结果），不得静默返回旧任务。

### 2.2 组件与工具包状态（F-SYS-01）

1. 系统设置新增"组件与工具包"tab，展示 **7 类组件**：后端服务、数据库、人脸 AI 模型、离线瓦片包、字形分片、任务引擎、存储连接。
2. 展示 **4 类工具包**：人脸模型文件、PMTiles CLI、字形分片、pmtiles 前端包。
3. 每项输出：状态（正常/降级/缺失/未知）、摘要、检测时间、修复指引。
4. 数据来源：新增只读接口，**不主动执行**有副作用的探测（不跑 `storage:test`、不做模型推理、不读整包哈希）。
5. 权限：仅 OWNER/ADMIN 可见可访问（与 `MANAGE_SYSTEM` 一致）。
6. 刷新：进入 tab 自动加载 + 手动"重新检测"；默认不做高频轮询。
7. 脱敏：接口与页面均不得出现绝对路径（含用户名）、密钥、token、`configJson`、连接串。

### 2.3 明确不做（职责边界）

1. 不实现"一键安装模型/字体/瓦片包"（只给指引与命令，安装仍由脚本承担）。
2. 不改变人脸识别算法、聚类阈值语义、`person`/`face` 数据模型。
3. 不替换 `ModelRegistry` 的模型来源与许可证策略，不把模型纳入仓库分发。
4. 不新增定时健康巡检/告警通道（Prometheus 指标另立项）。
5. 不在本需求中修复 `map-place-labels` 已登记的既有技术债（`bytes=-N` Range 等）。
6. 不为 VIEWER/GUEST 开放系统状态面板（避免暴露部署信息）。

---

## 3. 现状证据（以代码实际路径为准，2026-11-17 只读核对）

| 编号 | 核查项 | 实测结论 |
| --- | --- | --- |
| E1 | `web/src/views/people/PeopleView.vue:226-227` | 两个按钮均为 `:disabled="!modelsReady"`；阈值输入框同样受控（:225） |
| E2 | `web/src/views/people/PeopleView.vue:33-36` | `modelsReady` = 同时存在 `FACE_DETECT` 且 `FACE_EMBED` 且两者 `available=true` |
| E3 | `web/src/views/people/PeopleView.vue:42-44` | `loadModels()` 用 `.catch(() => [])`：404 / 403 / 401 / 网络错误一律静默变空数组 → 按钮禁用且**零提示** |
| E4 | `server/src/main/java/com/cloudalbum/ai/face/ModelRegistry.java:24-26` | 默认 `app.ai.face.model-dir = ./data/models/face`，相对**进程 cwd**；`run-dev.ps1` 固定 cwd=仓库根 → 实际读取 `<repo>/data/models/face` |
| E5 | `server/src/main/java/com/cloudalbum/ai/face/ModelRegistry.java:45-56` | `available()` = `enabled` 且两文件可读且 **size > 1024** |
| E6 | `server/src/main/java/com/cloudalbum/ai/face/ModelRegistry.java:73-82` | `models()` 的 `available` = `enabled` 且 `Files.isReadable(path)`，**未校验 size** → 与 E5 口径不一致 |
| E7 | `server/src/main/java/com/cloudalbum/ai/face/ModelRegistry.java:81,84` | `ModelInfo.path` 是**绝对路径**（含 `C:\Users\<用户名>`），当前接口原样返回 |
| E8 | `server/src/main/java/com/cloudalbum/ai/face/OnnxFaceEngine.java:45-61` | 引擎初始化失败仅 `log.warn("face engine init failed")` 并置空 session；**无对外状态** |
| E9 | `server/src/main/java/com/cloudalbum/ai/face/FaceService.java:45-47` | `index()` 在 `!registry.available()` 时抛 `COM_006`(409)，文案指向 `scripts/fetch-face-models`（未说明目标目录） |
| E10 | `server/src/main/java/com/cloudalbum/ai/face/FaceService.java:58-67` | `cluster()` **不校验模型**；`FaceClusterTaskHandler` 仅使用已存 `face.embedding` → **聚类不依赖 ONNX 模型** |
| E11 | `server/src/main/java/com/cloudalbum/ai/face/FaceService.java:63` + `InMemoryTaskEngine.java:88-94` | cluster 幂等键 `face-cluster:{libraryId}:{threshold}:{full}` **无时间因子**；命中即返回旧任务 → 相同阈值重复点击返回旧 `SUCCEEDED`，用户感知"点了没反应" |
| E12 | `FaceService.java:51-52`；`LibraryService.java:209`；`MaintenanceService.java:52` | index 幂等键含"当前分钟"（同分钟复用）；`SYS_003`（任务已在进行中）**只**用于媒体库扫描/维护，face 接口**没有**并发拒绝分支 |
| E13 | `server/src/main/java/com/cloudalbum/ai/face/FaceController.java:28-42` | index/cluster 均 `hasAnyRole('OWNER','ADMIN','EDITOR')`；VIEWER/GUEST 会 403（`COM_004`）；前端**未做权限判断** |
| E14 | `FaceController.java:44-47` + `common/config/SecurityConfig.java:63-64` | `GET /ai/models` 无角色限制，仅要求登录 |
| E15 | 同上 | 后端版本缺 `ai/face` 模块时 `/ai/models` → 404，前端经 E3 静默禁用 |
| E16 | 文件系统实测 | `data/models/` **目录不存在** → E5 判定 false → **当前必然禁用**（本次"无法点击"的直接复现条件） |
| E17 | `scripts/fetch-face-models.ps1:4`、`scripts/fetch-face-models.sh:6` | 安装默认写入 `server/data/models/face`，与 E4 的读取路径**不一致** → 按官方脚本装完仍然禁用 |
| E18 | `application.yml:71-74, 63-129` | 无 `app.ai.face.*` 配置项；仅 `app.map.pack-dir` 有显式表达式；`data/pmtiles-bin/pmtiles.exe` 存在（58,970,112 B）；`web/node_modules/pmtiles/package.json` 存在；`web/public/fonts/Noto Sans Regular` 有 11 个分片 |
| E19 | `web/src/views/settings/SystemSettingsView.vue:255-400` | 现有 tab：概览/任务/配置/审计/备份-**与恢复**（仅 OWNER）；**无组件状态** |
| E20 | `server/src/main/java/com/cloudalbum/system/api/SystemController.java:29-37` | `/system/metrics/summary` 与 `/system/info`（硬编码 name/version/runtime）均无组件维度 |
| E21 | `server/src/main/java/com/cloudalbum/system/service/SystemService.java:33-48` | 已有 `tasks/tasksQueued/tasksFailed/backends/activeSessions` 等统计可复用 |
| E22 | `server/src/main/java/com/cloudalbum/storage/api/StorageController.java:26-29,58-62` | 存储后端接口整体 `OWNER/ADMIN`；`:test` 为**主动探测**（会建连/超时） |
| E23 | `server/src/main/java/com/cloudalbum/geo/api/GeoDtos.java:16-17` | `/map/packs` 返回 `path`（绝对路径）与 `sha256` |
| E24 | `web/src/router/index.ts:172-176` | 系统设置路由 `perms: ['MANAGE_SYSTEM']`；`acc/domain/Permission.java:12-16` OWNER/ADMIN 全量、EDITOR 不含 `MANAGE_SYSTEM` |
| E25 | `server/src/main/resources/application.yml:137-144` + `SecurityConfig.java:88` | `/actuator/health/**` 匿名放行；`show-details: when_authorized` |

> 结论：本次"无法点击"的**主因链**是 E16（模型目录不存在）→ E5 判定不可用 → E6 接口返回不可用 → E2/E3 前端禁用且静默。**次因链**是 E17（脚本写入路径 ≠ 后端读取路径），它会让用户在"已经执行安装脚本"之后仍然禁用，是本次必须一并闭环的部分。E10 说明"聚类被连坐禁用"是独立的产品缺陷，需单独纠正。

---

## 4. 组件定位

### 4.1 核心职责
本组件负责把"人脸 AI 与运行环境是否可用"从**隐式失败**变成**可解释、可执行、可验收的显式状态**，并提供一个只读环境体检视图。

### 4.2 核心输入

| 输入 | 来源 | 内容概要 |
| --- | --- | --- |
| 模型目录与启用开关 | 运行配置（`app.ai.face.model-dir` / `enabled`） | 目录路径、是否启用 |
| 模型文件系统事实 | 宿主机 | `yunet.onnx`、`mobilefacenet.onnx` 是否存在、字节数、可读性 |
| 引擎运行时状态 | 后端进程 | ONNX 会话是否加载成功 |
| 当前用户角色/权限 | 登录态 | OWNER/ADMIN/EDITOR/VIEWER/GUEST |
| 媒体库上下文 | 前端 store | 是否已选择/存在媒体库 |
| 人脸索引数据事实 | 数据库（只读统计） | 是否存在可聚类的人脸 |
| 瓦片包事实 | 包目录扫描 | 包数量、包元数据 |
| 字形分片事实 | 静态资源目录 | 分片数量与合法性 |
| 工具链事实 | 宿主机/构建产物 | PMTiles CLI、pmtiles 前端包是否存在 |
| 存储后端状态 | 既有后端记录 | `status`/`lastCheckedAt`/`lastError`（只读） |
| 任务引擎状态 | 任务引擎内存/统计 | worker 数、队列积压、运行中/失败计数 |

### 4.3 核心输出

| 输出 | 目标 | 内容概要 |
| --- | --- | --- |
| 不可用原因与指引 | `/people` 页面 | 原因分类、摘要、可执行命令/路径、重新检测入口 |
| 动作可用性布尔值 | `/people` 页面按钮 | 人物识别、聚类分别可用性 |
| 模型诊断信息 | `/ai/models` 调用方 | `available` + `reason` + 脱敏路径 + 期望目录别名 |
| 组件状态清单 | `/settings/system` 新 tab | 7 类组件 × 状态/摘要/检测时间/指引 |
| 工具包状态清单 | 同上 | 4 类工具包 × 存在性/版本/指引 |
| 结构化诊断日志 | 后端日志 | 仅在状态变化时输出，字段稳定、无敏感信息 |

### 4.4 职责边界（不做什么）

1. 不负责"安装"：不下载模型、不拉取字体、不生成瓦片包（安装仍由脚本完成）。
2. 不改变人脸算法与聚类语义（阈值、`τ_amb`、CANNOT_LINK 约束均不变）。
3. 不新增持久化实体，不新增数据库迁移。
4. 不把组件状态做成监控告警系统（无告警、无 Prometheus 指标新增）。
5. 不主动探测外部存储连接（不自动调用 `storage:test`）。
6. 不改变 `/api/v1/map/*`、`/api/v1/storage/*`、`/api/v1/people/*` 的既有语义。
7. 不修复 `map-place-labels` 已登记的既有技术债。

---

## 5. 领域术语

**模型可用（Model Ready）**
: 指"模型文件已安装且通过完整性校验，且推理引擎已成功加载"，三者同时成立；仅有文件存在不构成可用。

**模型损坏（Corrupted Model）**
: 指模型路径存在但内容不可用于推理，典型形态为 0 字节、Git LFS 指针文本、体积小于 1 KB、或推理引擎加载失败。

**动作可用性（Action Availability）**
: 指某个具体用户动作（人物识别 / 聚类）在其所需前置条件全部满足时可被执行；不同动作的前置条件集合不同，不得互相继承。

**不可用原因（Unavailable Reason）**
: 动作不可用的**可枚举根因**，必须能映射到唯一分类与一条可执行指引。

**组件状态（Component Status）**
: 系统依赖的运行组件在某一时刻的可判定状态，取值必须能区分 `正常 / 降级 / 缺失 / 未知` 四类。

**降级（Degraded）**
: 组件仍在工作，但能力或数据不完整（例如"部分存储后端离线""部分字形分片非法""任务失败堆积"）；降级不等于不可用。

**工具包（Toolchain）**
: 非运行期服务、但影响功能可复现性的外部依赖，包括人脸模型文件、PMTiles CLI、字形分片、pmtiles 前端包。

**脱敏路径（Masked Path）**
: 只保留"数据根别名 + 相对位置"的路径表达（如 `<数据根>/models/face`、`<数据根>/maps`），不得包含盘符、用户名、主机名或完整绝对路径。

**会话内故障注入**
: 在**不修改产品代码与配置**的前提下，仅对一次验证会话的指定请求返回预设状态码（沿用 F-MAP-01 V7 的做法）。

---

## 6. 角色与边界

### 6.1 核心角色

- 家庭使用者（OWNER/ADMIN）：需要知道"为什么点不了"以及"怎么修好"，也负责查看环境体检表。
- 编辑者（EDITOR）：可使用人物识别与聚类，但看不到系统设置面板。
- 只读用户（VIEWER/GUEST）：可使用人物浏览，不得触发 AI 任务，也不得看环境体检表。
- 运维/开发者：通过体检表确认模型/字体/瓦片包/工具链是否就位，减少命令行排障。

### 6.2 外部系统

- 后端服务（:8080）：提供 `/ai/models`、`/ai:face-*`、`/system/*`、`/map/packs`。
- 前端 dev server（:5173）：提供页面与 `/fonts/**` 静态资源。
- 宿主机文件系统：模型目录、瓦片包目录、字形目录、PMTiles CLI。
- ONNX Runtime：模型会话加载与推理能力。
- 存储后端（本地/SMB/SFTP/FTP/WebDAV/S3）：仅读取既有状态记录。
- 任务引擎（进程内）：worker 与队列状态。

### 6.3 交互上下文

```plantuml
@startuml
skinparam componentStyle rectangle
left to right direction

actor "OWNER/ADMIN" as Admin
actor "EDITOR" as Editor
actor "VIEWER/GUEST" as Viewer
component "人物页 /people" as People
component "系统设置 /settings/system" as Sys
component "后端 :8080\n/ai/models · /ai:face-index · /ai:face-cluster\n/system/* · /map/packs" as BE
component "宿主机文件系统\nmodels/face · maps · fonts · pmtiles-bin" as FS
component "ONNX Runtime" as ORT
component "任务引擎(进程内)" as Task
component "存储后端" as Storage

Admin --> Sys : 查看组件/工具包状态 + 重新检测
Admin --> People : 人物识别 / 聚类
Editor --> People : 人物识别 / 聚类
Viewer --> People : 仅浏览（不得触发 AI 任务）
People --> BE : 读取模型诊断 / 提交任务
Sys --> BE : 读取组件状态（只读，不主动探测存储）
BE --> FS : 只读检查文件存在/大小
BE --> ORT : 查询会话是否就绪
BE --> Task : 读取 worker/队列/任务统计
BE --> Storage : 仅读取既有 status（不建连）
@enduml
```

---

## 7. DFX 约束

### 7.1 性能

1. `/ai/models` 响应时间 ≤ 300 ms（P95）；该接口被页面首屏调用。
2. 组件状态接口响应时间 ≤ 2 s（P95）；单项探测耗时 ≤ 500 ms。
3. 组件状态接口**禁止**：读取 PMTiles 全文件、计算 65 MB 包哈希、加载/重建 ONNX 会话、建立外部存储连接。
4. 字形分片检查：只读文件长度与前 4 字节，单次 ≤ 300 ms（分片数上限 256）。

### 7.2 可靠性

1. 单项探测失败必须**隔离**：一个组件异常不得导致整个接口 5xx 或页面空白。
2. 组件状态接口必须幂等：连续调用结果一致（允许 `checkedAt` 变化）。
3. 前端原因区必须能区分"检测失败"与"检测结果为不可用"，不得把网络错误误报为"模型未安装"。
4. 人物识别提交失败后，按钮必须恢复可点击（不得因异常卡在 loading）。

### 7.3 安全性

1. 组件状态接口仅 `OWNER/ADMIN` 可访问，其他角色 403（沿用 `COM_004`）。
2. 接口与页面**不得**返回/渲染：绝对路径（含盘符与用户名）、`configJson`、密钥、令牌、密码、连接串、`lastError` 中的凭据片段。
3. `/ai/models` 的 `path` 必须脱敏（见 AC-F9）；`/map/packs` 的 `path` 若在页面展示，同样必须二次脱敏。
4. 状态接口为只读 GET，不得产生审计噪声以外的副作用；如需审计，仅记录"查看组件状态"，不含具体路径。
5. 验证证据（截图/JSON）不得包含账号口令或 token（沿用 F-MAP-01）。

### 7.4 可维护性

1. 原因分类与组件状态枚举必须**单一事实源**（一处定义，前后端共用同一语义），新增分类不得破坏既有取值。
2. 安装指引中的路径必须来自同一配置解析逻辑，禁止在文案中硬编码第二套路径。
3. 诊断输出字段名稳定：`status`、`reason`、`summary`、`hint`、`checkedAt` 语义不随版本漂移。
4. 组件状态判定口径必须可被自动化验证（每条状态至少一个可构造场景）。

### 7.5 兼容性

1. `/ai/models` 现有字段 `kind/version/available/bytes/license` 保持；`path` 语义变更为脱敏值（**不兼容点**，需在设计阶段评估是否保留原字段名，见 Q9）。
2. `/system/info` 与 `/system/metrics/summary` 契约不变。
3. `/ai:face-index` 与 `/ai:face-cluster` 的成功响应（202 + `taskId/status`）不变。
4. 不新增运行时依赖；不要求浏览器插件；在现有 `npm run build` 链路内可构建。
5. dev（Vite + `web/public/fonts`）与生产（jar 内 `static/fonts`）两种形态都必须能判定字形状态。

---

## 8. 核心能力

## 8.1 人物识别 / 聚类可用性诊断（F-FACE-01）

### 8.1.1 业务规则

1. **动作可用性独立判定**：人物识别与聚类必须分别计算可用性，禁止共用单一布尔值。
   a. 验收条件：模型缺失时，"聚类"仍可点击（满足权限与媒体库前置）；"人物识别"不可点击。
2. **人物识别前置**：模型可用（文件 + 大小 + 引擎）且用户具备 OWNER/ADMIN/EDITOR 且已选择媒体库。
   a. 验收条件：三者任一不满足 → 按钮禁用，并显示对应原因分类。
3. **聚类前置**：用户具备 OWNER/ADMIN/EDITOR 且已选择媒体库；**不以模型可用为前提**。
   a. 验收条件：模型缺失 + 存在已索引人脸 → 点击聚类可成功提交任务。
   b. 验收条件：模型缺失 + 无任何已索引人脸 → 提交被拒并提示"暂无可聚类人脸，请先完成人物识别"。
4. **原因必须常驻可见**：不可用原因不能只放在 tooltip 里。
   a. 验收条件：按钮禁用时，页面上存在一条常驻提示（文本可被 DOM 文本查询命中），包含原因分类与解决指引。
5. **原因优先级唯一**：同一时刻只显示一条主原因，按固定优先级选取，避免多条互相矛盾。
   a. 优先级（高→低）：后端不可用/超时 → 接口不存在(404) → 权限不足 → 模型功能被关闭 → 引擎加载失败 → 模型文件损坏 → 模型未安装 → 未选择媒体库。
   b. 验收条件：同时满足"权限不足"与"模型未安装"时，只显示"权限不足"。
6. **指引可执行**：每条原因必须附一条可直接执行的指引（命令或明确的人工步骤）。
   a. 引导中的模型目录必须等于后端实际读取目录（开发态 `<repo>/data/models/face`）。
   b. 验收条件：按指引执行后，"重新检测"可使状态变为可用（或给出下一层原因）。
7. **重新检测**：页面必须提供"重新检测"动作，检测结果即时反映到按钮与原因区。
   a. 验收条件：不刷新整页，点击后 ≤ 3 s 内按钮可用性发生变化（若环境已修复）。
8. **接口必须表达原因**：`/ai/models` 不能只返回布尔值；必须返回可枚举原因与脱敏路径。
   a. 验收条件：接口返回的原因与实际文件状态一一对应（见 8.1.3 构造矩阵）。
9. **重复聚类必须可感知**：相同参数重复点击必须产生新任务，或在提交前明确提示"已存在同参数结果，是否重新聚类"。
   a. 验收条件：连续点击两次"聚类"，第二次要么产生新 `taskId`，要么出现确认提示与"重新聚类"选项；不得静默返回旧任务。
10. **禁止项**：禁止在模型不可用时静默提交并产出 0 结果的任务。
    a. 验收条件：模型不可用时 `POST /ai:face-index` 返回明确错误，且任务列表中不新增"成功但 0 人脸"的 index 任务。
11. **禁止项**：禁止在文案中出现与实际配置不一致的路径（如 `server/data/models/face` 作为"应安装位置"）。
    a. 验收条件：全量检索页面文案与后端错误消息，不出现与 AC-F4 冲突的默认路径。

### 8.1.2 交互流程

```plantuml
@startuml
actor "OWNER/ADMIN/EDITOR" as U
participant "人物页 /people" as P
participant "后端 /ai/models" as M
participant "ModelRegistry" as R
participant "OnnxFaceEngine" as E
participant "任务引擎" as T

U -> P : 打开 /people
P --> P : 读取当前角色与媒体库
P -> M : GET /ai/models
M -> R : 文件存在？大小 > 1024？
R --> M : ok / missing / too-small / disabled
M -> E : 会话是否就绪？
E --> M : ready / failed
M --> P : available + reason + 脱敏路径
P -> P : 分别计算"人物识别"与"聚类"可用性
alt 人物识别不可用
  P --> U : 常驻原因条 + 解决指引 + 重新检测
else 可用
  U -> P : 点击"人物识别"
  P -> M : POST /ai:face-index
  M -> T : 提交 FACE_INDEX
  T --> P : taskId(status)
  P --> U : 进度提示（成功/失败可区分）
end
alt 聚类可用
  U -> P : 点击"聚类"
  P --> U : 若同参数已有结果，先确认"重新聚类？"
  P -> M : POST /ai:face-cluster
  M -> T : 提交 FACE_CLUSTER
  T --> P : taskId(status)
end
@enduml
```

### 8.1.3 异常场景与可构造矩阵

> 每一行都必须能在不改产品代码的前提下构造出来（优先用文件操作或会话内故障注入）。

| 编号 | 原因分类 | 构造方式（可复现） | 页面必须显示 | 指引必须包含 |
| --- | --- | --- | --- | --- |
| C1 | 模型未安装 | 确保 `<repo>/data/models/face` 不存在（当前实况即如此，E16） | "人脸模型未安装" + 目录别名 | `pwsh scripts/fetch-face-models.ps1` + 期望文件清单 |
| C2 | 模型文件损坏 | 在目录内存放 300 B 的 `yunet.onnx`（模拟 LFS 指针） | "模型文件不完整或损坏" + 具体文件 | 删除该文件后重新执行安装脚本 |
| C3 | 引擎加载失败 | 放入合法大小但内容非 ONNX 的 `.onnx`（如随机字节 > 1 KB） | "模型已安装但引擎加载失败" | 校验文件来源/版本，查看后端 `face engine init failed` 日志，重装 |
| C4 | 功能被关闭 | 以 `app.ai.face.enabled=false` 启动（或等价配置） | "人脸功能已被禁用" | 指出配置键与重启生效说明；说明联系管理员 |
| C5 | 权限不足 | 用 VIEWER 账号登录 | "无执行权限（需编辑者及以上）" | 联系 OWNER/ADMIN 授予 EDITOR 及以上 |
| C6 | 接口不存在 | 会话内仅对 `/api/v1/ai/models` 注入 404 | "后端版本缺少人脸模块" | 部署含 `ai/face` 模块的版本；说明联系管理员 |
| C7 | 后端不可达 | 会话内对 `/api/v1/ai/models` 注入网络失败/超时（或指向不可达地址） | "无法连接后端服务" | 检查 8080/代理/前端连接设置 |
| C8 | 未选择媒体库 | 清空媒体库选择且库列表为空/未选 | "请先选择媒体库" | 先创建或选择一个媒体库 |

补充异常：

| 异常 | 触发条件 | 系统行为 | 用户感知 |
| --- | --- | --- | --- |
| 检测请求返回 401 | 登录态过期 | 前端走既有刷新；刷新失败则跳登录，不显示"模型未安装" | "登录已过期" |
| 检测请求返回 500 | 后端内部错误 | 显示"检测失败（服务异常）"，保留上一次已知状态 | 明确是"检测失败"而非"未安装" |
| 聚类无数据 | face 表为空 | 提交前拦截或提交后返回明确业务错误 | "暂无可聚类人脸，请先完成人物识别" |
| 任务超时 | 索引/聚类超时 | 保留任务 id，提示可在任务中心查看 | 不静默成功 |
| 同参数重复聚类 | 相同阈值重复点击 | 弹确认，允许"重新聚类" | 用户可感知并选择 |
| 文件被并发删除 | 检测后模型被移走 | 再提交时后端返回明确错误 | 提示"模型状态已变化，请重新检测" |

### 8.1.4 验收口径说明（防假通过）

1. "按钮可点击"的判定：DOM 中按钮 `disabled` 属性为 false，且点击后能发起期望请求。
2. "原因已显示"的判定：页面存在可见文本，且文本命中"原因分类关键词 + 指引关键词"，不能只靠 `title` 属性。
3. "模型可用"的判定：`/ai/models` 的 `available=true` **且** 引擎状态为 ready **且** 实际提交 index 任务后能检出 ≥1 张人脸（对已知含人脸的样本）。
   a. 不接受"接口 200"作为可用判据。

---

## 8.2 系统设置：组件与工具包状态（F-SYS-01）

### 8.2.1 业务规则

1. **入口与权限**：系统设置新增 tab（建议名"组件与工具包"），仅 OWNER/ADMIN 可见；直接访问接口的其他角色必须 403。
   a. 验收条件：EDITOR/VIEWER 登录后该 tab 不可见，接口返回 403 + `CA-COM-004`。
2. **组件覆盖完整**：必须展示 7 类组件，缺一不可：后端服务、数据库、人脸 AI 模型、离线瓦片包、字形分片、任务引擎、存储连接。
   a. 验收条件：页面渲染 7 个组件条目，每个条目含名称、状态、摘要、检测时间。
3. **工具包覆盖完整**：必须展示 4 类工具包：人脸模型文件（两个文件分别列）、PMTiles CLI、字形分片、pmtiles 前端包。
   a. 验收条件：页面渲染 4 组条目；人脸模型组内至少分别显示 `yunet.onnx` 与 `mobilefacenet.onnx`。
4. **四态可区分**：每项状态必须落在 `正常 / 降级 / 缺失 / 未知` 四类之一，并有不同视觉标识（颜色 + 文本，不能只靠颜色）。
   a. 验收条件：三类场景（正常/降级/缺失）可分别构造并在页面看到不同状态文本。
5. **状态判定口径必须固定**（可复现）：

   | 组件 | 正常 | 降级 | 缺失 | 未知 |
   | --- | --- | --- | --- | --- |
   | 后端服务 | 状态接口可达 | — | — | 探测异常/超时 |
   | 数据库 | 一次轻量只读查询成功 | 查询慢（≥ 1 s） | 查询失败 | 未执行 |
   | 人脸 AI 模型 | 两文件存在且 > 1 KB 且引擎 ready | 文件齐全但引擎未就绪 | 文件缺失或任一 ≤ 1 KB | 探测异常 |
   | 离线瓦片包 | ≥1 个 `.pmtiles` 且可解析包头 | 包存在但无法解析 | 无 `.pmtiles` | 探测异常 |
   | 字形分片 | ≥1 个合法分片且无非法文件 | 存在非法分片（命名为合法但内容非法） | 无任何合法分片 | 探测异常 |
   | 任务引擎 | worker ≥ 1 且队列未满 | 存在失败任务堆积或运行中任务超阈值 | 引擎未启动/worker = 0 | 探测异常 |
   | 存储连接 | 全部后端 `ONLINE` | 部分 `UNKNOWN`/`OFFLINE` | 无存储后端 | 探测异常 |

   a. 验收条件：每类状态至少一个可构造场景，且判定结果与上表一致。
   b. 字形"合法分片"口径必须沿用 F-MAP-01 spec-v2 §5.3：文件名匹配 `{256n}-{256n+255}.pbf`、长度 ≥ 1024、首字节非 `<`(0x3C)。
6. **不主动探测外部系统**：存储连接只读既有 `status/lastCheckedAt`，不得在状态接口内建连或调用 `:test`。
   a. 验收条件：调用状态接口前后，存储后端的 `lastCheckedAt` 不发生变化。
7. **未安装必须给指引**：任一项为"缺失"时，必须给出对应安装/修复命令。
   a. 验收条件：人脸模型缺失 → 指引含 `scripts/fetch-face-models`；瓦片包缺失 → `scripts/fetch-china-pmtiles`；字形缺失 → `scripts/fetch-map-glyphs`；CLI 缺失 → 说明会被 `fetch-china-pmtiles` 自动下载或放置于 `data/pmtiles-bin/`。
8. **脱敏**：接口与页面均不得出现绝对路径、用户名、密钥、token、`configJson`、连接串。
   a. 验收条件：对状态接口响应全文做正则扫描，不含 `C:\\Users`、盘符绝对路径、`password`、`token`、`secret`、`Authorization`。
9. **刷新语义**：进入 tab 自动加载一次 + 提供"重新检测"按钮；默认不自动轮询。
   a. 验收条件：切换 tab 触发一次请求；点击按钮触发一次请求；静置 60 s 不产生额外请求。
10. **状态是快照，不是实时**：页面必须显示检测时间，并提示"状态为检测时刻的快照"。
    a. 验收条件：页面存在 `checkedAt` 渲染与简短说明。
11. **失败不阻断**：单项探测失败时页面仍渲染其余项，失败项显示"未知/检测失败"。
    a. 验收条件：模拟单个组件探测异常，其他 6 项仍正常显示。
12. **禁止项**：禁止把"数据库正常"表述为"数据已持久化"（当前为内存库，重启会丢索引）。
    a. 验收条件：数据库条目摘要必须包含"内存库/重启需重扫"的限定说明。

### 8.2.2 交互流程

```plantuml
@startuml
actor "OWNER/ADMIN" as U
participant "系统设置 /settings/system" as S
participant "后端 /system/components" as API
participant "文件系统" as FS
participant "ModelRegistry / OnnxFaceEngine" as MR
participant "MapPackService" as MP
participant "任务引擎" as T
participant "存储后端(只读)" as ST

U -> S : 打开"组件与工具包"
S -> API : GET /system/components
API -> API : 逐项探测（每项独立 try）
API -> MR : 模型文件 + 引擎状态
API -> FS : 瓦片包/字形/CLI/pmtiles 包
API -> MP : 包列表（只读元数据）
API -> T : worker/队列/任务统计
API -> ST : 读取既有 status（不建连）
API --> S : 组件[] + 工具包[] + checkedAt
S --> U : 状态列表 + 重新检测 + 缺失项指引
U -> S : 点击"重新检测"
S -> API : GET /system/components
@enduml
```

### 8.2.3 异常场景

| 异常 | 触发条件 | 系统行为 | 用户感知 |
| --- | --- | --- | --- |
| 状态接口 404 | 后端版本未含该接口 | 页面显示"状态接口不可用（后端版本过低）"，不影响其他 tab | 明确提示升级后端 |
| 状态接口 403 | 非 OWNER/ADMIN | 页面不展示该 tab（路由层已拦截） | 无入口 |
| 单项探测超时 | 文件系统慢/网络盘 | 该项标记"未知"，其余照常 | 只影响单项 |
| 瓦片包目录不存在 | 新部署未下载 | 瓦片包 = 缺失 + 下载指引 | 可执行指引 |
| 字形目录不存在 | 未构建前端/未补片 | 字形 = 缺失 + 补片指引 | 可执行指引 |
| 存储后端全部 OFFLINE | 外部存储不可达 | 存储连接 = 缺失/降级，文案说明"仅反映上次检测结果" | 不误报为"服务故障" |
| 内存库重启 | 进程重启 | 数据库仍"正常"，但摘要提示索引需重扫 | 不误导为"数据已持久化" |

---

## 9. 数据约束

### 9.1 模型诊断项（`/ai/models` 的对外语义）

1. **kind**：枚举，取值必须覆盖 `FACE_DETECT` 与 `FACE_EMBED`，未知类型不得导致前端报错。
2. **version**：非空字符串；缺失时允许为空但不得为 `null`。
3. **available**：布尔；语义必须等于"文件可读且 size > 1024 且（若引擎已初始化）会话可用"。
4. **reason**：枚举，必须能区分：`OK` / `DISABLED` / `DIR_MISSING` / `FILE_MISSING` / `FILE_TOO_SMALL` / `ENGINE_FAILED` / `UNREADABLE`。
5. **path**（脱敏）：必须为 `…/<相对位置>/<文件名>` 形式，不得包含盘符、用户名、主机名。
6. **bytes**：非负整数；不可读时为 0。
7. **license**：可空字符串；不得包含个人信息。
8. **一致性约束**：`available=false` 时 `reason` 不得为 `OK`；`reason=OK` 时 `available` 必须为 true。

### 9.2 组件状态项

1. **id**：稳定标识，只允许小写字母、数字、点、下划线（如 `backend`、`database`、`face.model`、`map.pack`、`font.glyph`、`task.engine`、`storage.backend`）。
2. **group**：`component` | `toolchain`。
3. **status**：`NORMAL` | `DEGRADED` | `MISSING` | `UNKNOWN`。
4. **summary**：≤ 120 字符，面向人；不得含路径与凭据。
5. **detail**：结构化计数（如 `count`、`valid`、`total`、`workers`、`queued`），只允许数字/布尔/短字符串。
6. **hint**：可空字符串；`status != NORMAL` 时必须非空，且必须包含可执行命令或明确人工步骤。
7. **checkedAt**：ISO-8601；同一响应内所有项共享同一时间戳。
8. **不外泄约束**：任何字段（含 `detail`）不得出现绝对路径、`configJson`、`lastError` 原文。

### 9.3 脱敏规则

1. 路径脱敏：仅保留"数据根别名 + 相对路径 + 文件名"；别名固定为 `<数据根>`、`<前端资源>`、`<工具>`。
2. 连接信息：仅保留协议名（`local`/`smb`/`sftp`/`ftp`/`webdav`/`s3`），不得保留 host/port/用户名/路径。
3. 错误信息：外部错误只保留分类（如"认证失败""连接超时"），不得透传原始异常消息。
4. 日志：结构化字段固定为 `component=<id> status=<enum> reason=<enum>`；不得打印路径。

### 9.4 前端可用性状态（页面内部）

1. **modelState**：`loading` | `ready` | `unavailable(reason)` | `probe-failed(reason)` 四类必须可区分。
2. **actionState**：每个动作独立持有 `disabled` + `reasonCode`；禁止共享同一个布尔值。
3. **reasonPriority**：固定顺序常量，新增原因只能追加，不得改变既有相对顺序。

---

## 10. 验收总表

### 10.1 F-FACE-01（人物识别 / 聚类）

| AC | 内容 | 判据 | 证据形态 |
| --- | --- | --- | --- |
| **AC-F1** | 不可用时常驻显示原因 | 按钮 disabled 时页面存在可见原因文本（含分类关键词） | 截图 + DOM 文本断言 |
| **AC-F2** | 8 类原因可分别构造并显示不同文案 | C1~C8 逐项构造，每项文案唯一且含分类关键词 | 8 张截图 + 断言 JSON |
| **AC-F3** | 每类原因给出可执行指引 | 每项指引含命令或明确人工步骤；模型项命令路径正确 | 文案全文比对 |
| **AC-F4** | 指引路径与后端读取路径一致 | 指引中模型目录 = `<repo>/data/models/face`；仓库内不再以 `server/data/models/face` 作为默认安装位置 | 全仓检索 + 实际执行 |
| **AC-F5** | 聚类不依赖模型可用 | 模型缺失 + 存在已索引人脸 → 聚类按钮可点击且任务成功 | 截图 + 任务状态 |
| **AC-F6** | 人物识别依赖模型可用 | 模型缺失 → 禁用 + 显示"模型未安装"；模型就绪 → 可点击 | 截图对照 |
| **AC-F7** | 重新检测生效 | 修复环境后点击"重新检测"，≤ 3 s 内按钮状态变化，无需刷新页面 | 操作录屏/前后截图 |
| **AC-F8** | 接口能表达原因 | `/ai/models` 返回 `reason` 且与文件事实一一对应；`available=false` 时 `reason≠OK` | 接口响应样例 6 组 |
| **AC-F9** | 接口与页面路径脱敏 | 响应中无 `C:\Users`、无盘符绝对路径；页面无绝对路径 | 正则扫描结果 |
| **AC-F10** | index 错误指引正确 | 模型缺失时 `POST /ai:face-index` 返回明确错误，消息含正确目录/脚本 | 接口响应 |
| **AC-F11** | cluster 语义正确 | 有数据 + 模型缺失 → 成功；无数据 → 明确提示（非静默成功） | 接口响应 + 任务列表 |
| **AC-F12** | 重复聚类可感知 | 相同阈值连续两次：第二次产生新 `taskId` 或出现确认提示 | 交互截图 + 任务列表 |
| **AC-F13** | 权限不足独立可见 | VIEWER 登录：按钮禁用 + "权限不足"，不显示"模型未安装" | 截图 |
| **AC-F14** | 原因优先级唯一 | 同时构造两个原因，仅显示高优先级那一条 | 截图 |

### 10.2 F-SYS-01（组件与工具包状态）

| AC | 内容 | 判据 | 证据形态 |
| --- | --- | --- | --- |
| **AC-S1** | 新增 tab 且权限正确 | OWNER/ADMIN 可见可用；EDITOR/VIEWER 无入口且接口 403 | 三种角色截图 + 接口状态码 |
| **AC-S2** | 7 类组件齐全 | 页面渲染 7 个组件条目，id 与清单一致 | 截图 + DOM 断言 |
| **AC-S3** | 4 类工具包齐全 | 页面渲染 4 组条目，含两个人脸模型文件 | 截图 + DOM 断言 |
| **AC-S4** | 四态可区分 | 正常/降级/缺失分别构造并显示不同状态文本与颜色 | 3 组截图 |
| **AC-S5** | 判定口径与规定一致 | 每类状态构造结果与 8.2.1 表一致 | 断言 JSON（逐项） |
| **AC-S6** | 不主动探测存储 | 调用接口前后 `lastCheckedAt` 不变；接口耗时 ≤ 2 s | 时间戳对比 + 耗时 |
| **AC-S7** | 缺失项有安装指引 | 每类缺失项都出现对应命令 | 文案比对 |
| **AC-S8** | 无敏感信息泄露 | 响应与页面不含绝对路径/用户名/密钥/token/configJson | 正则扫描 + 页面文本扫描 |
| **AC-S9** | 刷新语义正确 | 进入 tab 触发 1 次；点按钮触发 1 次；静置 60 s 无额外请求 | Network 记录 |
| **AC-S10** | 快照语义可见 | 页面显示检测时间与"快照"说明 | 截图 |
| **AC-S11** | 单项失败不阻断 | 模拟单项异常，其余项正常渲染，异常项显示"未知" | 截图 + 断言 |
| **AC-S12** | 数据库文案不误导 | 数据库摘要含"内存库/重启需重扫"限定 | 文案比对 |
| **AC-S13** | 既有 5 个 tab 不回归 | 概览/任务/配置/审计/备份仍可正常加载，`/system/info`、`/system/metrics/summary` 契约不变 | 回归截图 + 接口对比 |

### 10.3 横切验收

| AC | 内容 | 判据 |
| --- | --- | --- |
| **AC-X1** | 服务保护 | 验证期间 5173 未被重启/终止；8080 若需重启，PID 前后记录且恢复后 `/api/v1/map/packs` 与 `/ai/models` 均正常 |
| **AC-X2** | 构建不回归 | 后端测试通过（不低于现有基线），前端 `npm run build`（含 `vue-tsc --noEmit`）通过 |
| **AC-X3** | 证据归档 | 截图与断言 JSON 归档于 `screenshots/face-status/`，不含凭据 |
| **AC-X4** | 无新增运行时依赖 | `web/package.json` 与 `server/pom.xml` 的运行时依赖清单无新增（验证工具除外） |

---

## 11. Dependencies

1. **F-MAP-01 既有判定口径**：字形"合法分片"、瓦片包"单一读取源"、`APP_DATA_DIR`/`MAP_PACK_DIR` 优先级，必须复用而非另立一套。
2. **既有后端能力**：`ModelRegistry`、`OnnxFaceEngine`、`MapPackService`、`TaskRepository`、`StorageBackendRepository`、`SystemService` 均已存在，可作为只读数据源。
3. **既有前端能力**：`auth.can()/isAdmin`、`ApiError`（含 `status`/`code`）、`silent` 请求选项、Element Plus `el-alert`/`el-tag`/`el-tabs`。
4. **既有验证载体**：`scripts/verify/*.mjs`（Node 内置 fetch/WebSocket + CDP）可复用；不需要新增 E2E 框架。
5. **宿主机资源**：模型需可下载（外网）；`data/pmtiles-bin/pmtiles.exe` 已存在；`web/public/fonts` 已有 11 个分片；`data/maps/china.pmtiles` 已存在。
6. **权限体系**：`MANAGE_SYSTEM` 已存在（OWNER/ADMIN），无需新增权限点。

---

## 12. Risk

| 编号 | 风险 | 等级 | 缓解 |
| --- | --- | --- | --- |
| R-F1 | "聚类可用但无人脸数据"会让用户以为按钮没生效 | 中 | AC-F5(b) 要求明确空态文案与提交前置校验 |
| R-F2 | 修正 `fetch-face-models` 默认路径会改变已有本地安装位置 | 中 | 默认改为 `data/models/face`，保留 `-ModelDir` 覆盖；文档给出旧目录迁移一行命令；不动 `server/data/models` 存量文件 |
| R-F3 | `/ai/models` 的 `path` 语义变更（脱敏）可能影响其他调用方 | 中 | 当前仅 `PeopleView` 使用（已核对）；`path` 语义变更需在设计阶段确认是否保留兼容字段（Q9） |
| R-F4 | 原因分类过多导致文案维护成本上升 | 低 | 枚举单一事实源 + 前端常量映射 |
| R-F5 | 引擎"加载失败"无法在不重启的前提下恢复 | 中 | 指引明确"重装后需重启后端"；"重新检测"只能反映文件状态，不能热加载（文案需说明） |
| R-S1 | 组件状态接口引入 I/O 导致首屏变慢 | 中 | DFX 7.1 限速；逐项超时；仅读元数据/前 4 字节 |
| R-S2 | 状态接口成为新的信息泄露面 | 高 | AC-S8 正则扫描 + 9.3 脱敏规则 + 仅 OWNER/ADMIN |
| R-S3 | dev 环境 `web/public/fonts` 与生产 jar 内 `static/fonts` 路径不同，判定可能漂移 | 中 | 明确两形态判定路径，并都按同一合法性口径校验 |
| R-S4 | 存储 `status` 可能是陈旧值，被误读为实时 | 中 | AC-S6 + 页面显示 `lastCheckedAt` 与"快照"说明 |
| R-S5 | H2 内存库使"数据库正常"被误读为"数据持久化" | 中 | AC-S12 强制文案限定 |
| R-S6 | 状态面板与 `/system/info` 出现两套版本信息，后续漂移 | 低 | 版本信息单一来源，`/system/info` 保持兼容 |

---

## 13. Open Questions（需用户决策，附默认建议）

| 编号 | 问题 | 备选 | 默认建议 |
| --- | --- | --- | --- |
| **Q1** | 组件状态的数据来源：新增接口 vs 扩展现有接口 | A. 新增只读 `GET /api/v1/system/components`；B. 扩展 `/system/info`；C. 前端聚合 `/ai/models`+`/map/packs`+自探测 | **A**：契约清晰、可统一脱敏与权限；B 会破坏既有硬编码契约；C 无法获取数据库/任务引擎/CLI 事实 |
| **Q2** | 权限范围 | A. OWNER/ADMIN；B. 仅 OWNER；C. 所有登录用户 | **A**：与 `/configs`、`/audit-logs` 一致，且 `MANAGE_SYSTEM` 已覆盖 |
| **Q3** | 字形状态判定位置 | A. 后端接口内扫描（dev 扫 `web/public/fonts`，prod 扫 classpath）；B. 前端 HEAD 探测若干代表分片 | **A**：可给分片计数与合法性口径，且与发布门禁同源；B 只反映"请求可达"，易产生假成功（参照 F-MAP-01 E9） |
| **Q4** | PMTiles CLI 检测口径 | A. 文件存在 + 可执行位；B. 执行 `--version` | **A**：避免在主请求链路执行 58 MB 二进制；B 可作为后续"深度检测" |
| **Q5** | 存储连接是否主动测试 | A. 只读 `status`；B. 接口内主动建连；C. 提供"立即测试"按钮（走既有 `:test`） | **A + C**：接口保持只读与快速；主动测试交给用户显式触发 |
| **Q6** | 重复聚类的处理方式 | A. 每次生成新任务（幂等键加时间/请求号）；B. 前端确认后携带 `force=true`；C. 保持现状但提示"已有结果" | **B**：不改变默认行为，只在用户确认后强制重跑，避免误触重复聚类 |
| **Q7** | 模型安装脚本默认路径是否改为 `data/models/face` | A. 改默认值 + 保留 `-ModelDir`；B. 只改文档不改脚本；C. 改为读取环境变量 `APP_DATA_DIR` | **A**：与后端读取路径同源；C 作为附加支持但不作唯一入口 |
| **Q8** | `/ai/models` 的 `path` 字段处理 | A. 直接改为脱敏值（不兼容）；B. 保留 `path` 原值 + 新增 `displayPath`（兼容但仍有泄露）；C. 移除 `path`，只留 `fileName`+`dirAlias` | **C**：最小暴露面；当前仅 1 个前端使用点，改造成本低 |
| **Q9** | 组件状态的刷新策略 | A. 仅手动 + 进入 tab；B. 30 s 轮询；C. 60 s 轮询且仅页面可见时 | **A**：体检表不需要实时性，轮询会放大文件系统与 DB 压力 |
| **Q10** | 是否需要"一键安装"按钮 | A. 不做，只给命令；B. 后端提供安装触发接口 | **A**：安装涉及外网下载与 65 MB 落盘，属于运维动作，不宜放进 Web 请求链路 |
| **Q11** | 验证载体 | A. 复用 `scripts/verify/*.mjs`（CDP，零新增依赖）；B. 引入 Playwright | **A**：与 F-MAP-01 V7 保持一致；B 仅在 A 不可行时启用 |
| **Q12** | 是否把"组件状态"纳入发布门禁 | A. 不纳入；B. 构建时输出静态体检 JSON | **A**：门禁应与构建产物相关，不应依赖运行环境 |

---

## 14. 实施顺序建议（供设计/任务阶段参考）

1. **先修口径**：统一模型可用判定（文件大小 + 引擎状态）并让 `/ai/models` 能表达原因、脱敏路径（AC-F8/F9）。这是"能不能给出正确原因"的前提。
2. **再修路径**：统一安装脚本默认目录与后端读取目录（AC-F4），否则用户永远装不到正确位置。
3. **再改交互**：拆开"人物识别"与"聚类"的可用性判定，加入原因区与重新检测（AC-F1/F2/F5/F7）。
4. **再补语义**：聚类重复提交与空数据语义（AC-F11/F12）。
5. **最后做面板**：新增组件状态接口与 tab（AC-S1~S13），复用已修好的模型诊断与既有瓦片/字形口径。
6. **回归**：AC-X1~X4，并对照 F-MAP-01 的 AC-1~AC-11 做一次快速回归，确认未影响地图与发布物。

---

## 15. 与既有规格的关系

1. 本文件**不替换** `docs/features/map-place-labels/spec-v2.md`；该文件 AC-1~AC-11 仍然有效。
2. 本文件新增 `F-FACE-01`、`F-SYS-01` 两个特性标识，`related_features` 指向 `F-MAP-01`，便于后续设计/任务/验证文档交叉引用。
3. 若设计阶段需要调整 `/ai/models` 契约（Q8），必须同步更新 `map-place-labels` 相关验证记录中涉及该接口的条目（当前 V 系列未直接断言该接口，预计影响很小）。