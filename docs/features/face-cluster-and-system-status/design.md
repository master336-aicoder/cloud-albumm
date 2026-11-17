---
feature_ids: [F-FACE-01, F-SYS-01]
related_features: [F-MAP-01]
topics: [face, ai-model, diagnostics, observability, system-status, toolchain, security]
doc_kind: design
created: 2026-11-17
spec: ./spec.md
baseline: ../map-place-labels/design-v2.md
inherits: [服务保护(8080/5173), 验收口径(非假通过), 配置基准(相对进程工作目录), 脱敏与证据不外泄凭据]
---

# F-FACE-01 / F-SYS-01 实现方案设计：人物识别可用性诊断 + 系统组件与工具包状态

> Status: design（本文件只描述技术设计与文件级改动，不含业务代码实现）
> 依据：`spec.md` 的 AC-F1~F14、AC-S1~S13、AC-X1~X4；继承约定取自 `../map-place-labels/spec-v2.md` / `design-v2.md` / `verification-v2.md`。
> 前提：采用 spec 第 13 章默认建议 **Q1=A、Q2=A、Q3=A、Q4=A、Q5=A+C、Q6=B、Q7=A、Q8=C、Q9=A、Q10=A、Q11=A、Q12=A**；与默认建议有偏差或需用户再确认的点单列在 §2.9.2。

## 结论速览

1. **"点不了"的主因已实证闭环**：`data/models`（即 `<repo>/data/models`）**当前不存在**（`ls data/models` → MISSING），`ModelRegistry.available()` 因 `readableModel()` 判 false（`ModelRegistry.java:45-56, 50-56`），`/ai/models` 返回 `available=false`（`ModelRegistry.java:73-82`），前端 `modelsReady=false`（`PeopleView.vue:33-36`），且 `loadModels()` 用 `.catch(() => [])` 把 404/403/超时全部吞掉（`PeopleView.vue:42-44`）→ 两个按钮仅置灰、零提示。次因链是安装脚本默认写 `server/data/models/face`（`scripts/fetch-face-models.ps1:4`、`.sh:6`），与后端读取的 `<repo>/data/models/face`（`ModelRegistry.java:24-26` + `run-dev.ps1` 固定 cwd=仓库根）**不是同一个目录**。
2. **四处口径必须收敛为一个"唯一事实源"**：模型文件事实（`ModelRegistry`）、引擎事实（`OnnxFaceEngine`）、对外诊断（`/ai/models`）、动作可用性（前端）当前各算一套。设计引入 `ModelReason` 枚举 + `FaceEngineStatus`（无依赖的事件式状态）+ `FaceModelDiagnosticsService`（唯一组装点），**避免 `ModelRegistry ↔ OnnxFaceEngine` 循环依赖**。
3. **"聚类被连坐"是产品缺陷不是配置问题**：后端 `FaceService.cluster()` 本就不校验模型（`FaceService.java:58-67`），前端却与"人物识别"共用 `modelsReady`（`PeopleView.vue:226-227`）。设计改为**两个独立 actionState**，各自持有 `disabled + reasonCode`。
4. **重复聚类"点了没反应"的根因是幂等键无时间因子**：`face-cluster:{libraryId}:{threshold}:{full}`（`FaceService.java:63`），命中即返回旧 `SUCCEEDED`（`InMemoryTaskEngine.java:89-94`）。设计按 Q6=B：`cluster()` 先按幂等键探测"已存在结果"，响应带 `existing=true`，前端二次确认后以 `force=true` 提交，`force` 时键追加随机 8 位后缀（总长 ≤ 96，受 `TaskEntity.java:65-66` 约束）。
5. **组件状态接口采用"并行 + 逐项隔离 + 硬超时"**：7 组件 + 4 组工具包，四态 `NORMAL/DEGRADED/MISSING/UNKNOWN`，响应内共享 `checkedAt`。**明确禁止**复用 `MapPackService.describe()`（`:92-97` 会算 65 MB sha256），改用只读 `readHeader()`（`PMTilesReader.java:36-75` 仅读 127 B）；存储只读 `storage_backend.status` 分组统计，**不建连**（不调用 `BackendService.runTest()` `:237-262`）。
6. **脱敏做成唯一工具**：`PathMasker` 统一输出 `<数据根>` / `<前端资源>` / `<工具>` 三种别名；`/ai/models` 按 Q8=C **移除 `path`**，改 `fileName + dirAlias`；`/system/components` 全字段过同一掩码。验收用同一组正则扫描响应全文。
7. **验证沿用零依赖 CDP**：复用 `scripts/verify/v7-api-404.mjs` 的浏览器探测/登录/`Fetch.enable` 注入骨架（`:33-274`），新增两个脚本，并对会话注入做到"只影响目标 URL、退出即失效"。

---

# 一、需求与存量功能关系分析

## 1.1 需求功能与存量功能对比

### 1.1.1 已实现功能

| 需求功能 | 存量功能 | 代码位置 | 匹配度 |
| --- | --- | --- | --- |
| 页面按钮随模型状态禁用 | `modelsReady` = 同时存在 `FACE_DETECT` 与 `FACE_EMBED` 且均 `available` | `web/src/views/people/PeopleView.vue:33-36` | 50%（能禁用，但不能解释、且两个动作被错误耦合） |
| 模型文件级可用判定（含 <1 KB 视为损坏） | `available()` = `enabled` 且两文件 `isReadable` 且 `size > 1024` | `server/src/main/java/com/cloudalbum/ai/face/ModelRegistry.java:45-56` | 75%（判定正确，但未对外表达"为什么"） |
| 模型清单接口 | `models()` → `ModelInfo{kind,version,available,path,bytes,license}` | `ModelRegistry.java:66-82`、`FaceController.java:44-47` | 50%（口径与 `available()` 不一致、`path` 为绝对路径） |
| 索引任务提交前拦截模型缺失 | `index()` 在 `!registry.available()` 抛 `COM_006`（409） | `server/src/main/java/com/cloudalbum/ai/face/FaceService.java:43-47` | 50%（文案缺目标目录、未含引擎状态） |
| 聚类不依赖 ONNX 模型 | `cluster()` 无 `registry` 校验；`FaceClusterTaskHandler` 只用已存 `face.embedding` | `FaceService.java:58-67`、`FaceClusterTaskHandler.java:58-119` | 100%（后端已正确，前端未对齐） |
| 任务幂等提交 | 幂等键查重 + 唯一索引兜底 | `server/src/main/java/com/cloudalbum/system/task/InMemoryTaskEngine.java:88-115` | 100%（机制可用，键设计缺时间因子） |
| 人脸动作角色限制 | `hasAnyRole('OWNER','ADMIN','EDITOR')` | `FaceController.java:28-42` | 100% |
| 系统设置多 tab 容器 | 概览/任务/配置/审计/备份与恢复 | `web/src/views/settings/SystemSettingsView.vue:255-400` | 100%（可扩展，无组件维度） |
| 系统指标汇总 | `summary()` 输出库/资产/后端/任务/会话 | `SystemService.java:33-48`、`SystemController.java:29-32` | 75%（可复用计数，无组件状态） |
| 瓦片包枚举与包头解析 | `list()` / `describe()` / `PMTilesReader.readHeader()` | `MapPackService.java:59-103`、`PMTilesReader.java:36-75` | 75%（`describe()` 计算整包 sha256，不可直接用于探测） |
| 存储后端状态记录（只读） | `status` / `lastCheckedAt` / `lastError` 持久化 | `StorageBackend.java:45-57`、`BackendService.java:237-262` | 100%（只读可复用） |
| 任务状态统计能力 | `countByStatus()`；`hasActiveTask()`；队列为可观测对象 | `TaskRepository.java:29`、`InMemoryTaskEngine.java:55,118-121` | 75%（无对外统计出口） |
| 系统设置权限保护 | 路由 `perms: ['MANAGE_SYSTEM']`；OWNER/ADMIN 全量权限 | `web/src/router/index.ts:172-176`、`Permission.java:10-17` | 100% |
| 零依赖 CDP 验证载体 | 浏览器探测 + 登录 + `Fetch.enable` 注入 + 断言 JSON | `scripts/verify/v7-api-404.mjs:33-274` | 100%（可直接复用骨架） |
| 字形分片"合法"判定口径 | 命名 `{256n}-{256n+255}.pbf` + 长度 ≥1024 + 首字节非 `0x3C` | `scripts/fetch-map-glyphs.ps1`（F-MAP-01 口径）、`check-release-artifact.ps1` | 50%（仅脚本侧，后端无扫描实现） |
| 前端统一错误归一 | `ApiError{status,code}`；`silent` 抑制 toast；401 单飞刷新重放 | `web/src/api/http.ts:105-179` | 100% |
| 媒体库上下文 | `libraries` / `currentId` / `current` | `web/src/stores/library.ts:8-12` | 100% |

### 1.1.2 需要扩展的功能

| 需求功能 | 存量功能 | 差异说明 | 扩展方向 |
| --- | --- | --- | --- |
| 模型可用判定统一 | `available()` 校验 size；`models()` 只校验 `isReadable`；引擎状态无出口 | **判定差异**：同一文件可能"接口说可用、引擎没加载"；`info()` 判定（`ModelRegistry.java:73-82`）比 `available()` 弱一档 | 引入 `ModelReason` 单一枚举 + `FaceEngineStatus`；`FaceModelDiagnosticsService` 统一组装 `available = 文件就绪 && 引擎 READY` |
| `/ai/models` 表达原因并脱敏 | 仅布尔 `available`；`path` 为绝对路径（`ModelRegistry.java:81`） | **契约差异**：缺 `reason`；`path` 泄露用户名 | 移除 `path`（Q8=C），新增 `reason`、`fileName`、`dirAlias`；URL 与 `kind/version/available/bytes/license` 不变 |
| 前端模型错误可解释 | `loadModels()` 静默吞错（`PeopleView.vue:42-44`） | **语义差异**：网络错误、404、403 全部退化成"空数组 ⇒ 未安装" | 引入 `modelProbe` 四态（`loading/ready/unavailable/probe-failed`）+ 8 类原因枚举 + 常驻原因区 + 重新检测 |
| 人物识别与聚类解耦 | 两者共用 `modelsReady`（`PeopleView.vue:226-227`） | **耦合差异**：聚类后端不依赖模型，前端却禁用 | 每个动作各自 `disabled + reasonCode`，阈值输入绑定"聚类可用性" |
| 聚类重复提交可感知 | 幂等键固定三要素（`FaceService.java:63`） | **交互差异**：命中返回旧任务，用户无感知 | `cluster()` 先探测既有任务 → 响应 `existing=true`；前端确认后 `force=true` 重跑 |
| 聚类空数据语义 | 无数据时任务成功但 0 结果（`FaceClusterTaskHandler.java:58`） | **语义差异**：静默成功 | 提交前 `countByLibraryId == 0` → `COM_002` "暂无可聚类人脸" |
| 安装脚本默认目录 | `server/data/models/face`（`fetch-face-models.ps1:4`、`.sh:6`） | **路径差异**：与后端读取 `<repo>/data/models/face` 不一致 | 默认改 `data/models/face`；保留 `-ModelDir` / 位置参数覆盖；输出"目标绝对路径 + 运行期读取路径 + 文件大小校验" |
| 系统设置新增状态面板 | 5 tab，`onTabChange` 惰性加载（`SystemSettingsView.vue:223-227`） | **能力差异**：无组件/工具包维度 | 新增 tab `components` + 独立面板组件；进入 tab 加载一次 + 手动重新检测 |
| 任务引擎可观测 | worker 数在 `props`、队列为内部 `BlockingQueue`（`InMemoryTaskEngine.java:55,73-77`） | **暴露差异**：无统计出口 | 新增只读 `TaskEngineStats stats()`（workers/queued/running/failed/maxAttempts） |
| 瓦片包探测只读化 | `describe()` 会 `sha256(path)` 全读 65 MB（`MapPackService.java:92-97,182-192`） | **成本差异**：直接复用会突破 P95 2 s | 新增 `scanHeaderFacts()`：只 `Files.size()` + `readHeader()`（127 B），不算哈希 |
| 字形状态后端可判定 | 仅脚本侧口径；dev 为 `web/public/fonts`，prod 为 jar 内 `static/fonts` | **位置差异**：两形态路径不同；jar 内不能 `Files.list` | 新增 `GlyphShardInspector`：优先配置目录 → classpath 资源枚举（`ResourcePatternResolver`）→ dev 目录；统一合法性口径 |
| 权限与原因优先级 | 后端 403 返回 `CA-COM-004`；前端未按角色判定 | **体验差异**：VIEWER 看到"模型未安装"而非"权限不足" | 前端先判 `isEditor`，再判模型；固定 8 类优先级常量（只追加） |

### 1.1.3 需要新增的功能或接口

**A. 后端人脸诊断模型层（无新表、无迁移）**
- `ModelReason`（`OK/DISABLED/DIR_MISSING/FILE_MISSING/FILE_TOO_SMALL/UNREADABLE/ENGINE_FAILED`）与 `ModelFileFacts`（`exists/readable/sizeBytes/reason`）：输入=文件系统事实；输出=可枚举原因；不改算法。
- `FaceEngineStatus`：进程内单例，仅保存 `NOT_ATTEMPTED/READY/FAILED` 与**脱敏后的失败分类**；由 `OnnxFaceEngine.init()` 写入。
- `FaceModelDiagnosticsService`：唯一组装点，供 `/ai/models`、`/ai:face-index` 拦截、`/system/components` 复用同一口径。

**B. 组件状态接口与探测编排（新接口 + 新服务，只读）**
- `GET /api/v1/system/components`（OWNER/ADMIN）：输入=`app.*` 配置与既有只读能力；输出=`components[] + toolchain[] + checkedAt`。
- 探测编排：每项独立 `try/catch` + 独立硬超时；单项失败只降级该项为 `UNKNOWN`。
- `PathMasker`：唯一路径/凭据掩码实现。

**C. 字形与工具链探测（只读、低开销）**
- `GlyphShardInspector`：输入=目录/资源集合；输出=`total/valid/invalid`，单次 ≤300 ms（上限 256 项，只读长度 + 首字节）。
- `ToolchainProbe`：人脸模型文件（2 条）、PMTiles CLI、字形分片、pmtiles 前端包。

**D. 前端可用性诊断与四态面板**
- `PeopleView` 原因区（常驻 DOM 文本）+ "重新检测"；动作可用性独立计算。
- `SystemComponentsPanel.vue`：四态徽标（颜色 + 文本）、检测时间、快照说明、缺失项指引、"立即测试存储"（显式触发既有 `:test`）。

**E. 验证与测试资产**
- `scripts/verify/v-face-unavailable.mjs`（C1~C8 + 优先级 + 重新检测）。
- `scripts/verify/v-system-components.mjs`（四态、7+4、脱敏、刷新语义、P95）。
- 后端单测：`FaceModelDiagnosticsTest`、`FaceClusterIdempotencyTest`、`SystemComponentsApiTest`、`PathMaskerTest`。

## 1.2 存量功能详细分析

### 1.2.1 模型可用判定链（三处口径 + 一个循环依赖陷阱）

| 维度 | 现状 | 设计约束 |
| --- | --- | --- |
| 目录解析 | `@Value("${app.ai.face.model-dir:./data/models/face}")` → `Path.of(...).toAbsolutePath().normalize()`（`ModelRegistry.java:24-26`）；相对基准 = 进程 cwd | 不得改成"相对 jar 目录"；指引文案必须由同一 `dirAlias` 生成，禁止硬编码第二套路径 |
| 文件判定 | `enabled && isReadable && size > 1024`（`:45-56`） | 该判定保留为**文件级事实**，名称不再叫"可用" |
| 接口判定 | `enabled && isReadable`，**未校验 size**（`:73-82`） | 必须与文件级事实合并为同一实现，禁止两套 |
| 引擎判定 | `detectSession != null && embedSession != null`（`OnnxFaceEngine.java:63-65`）；初始化失败只 `log.warn`（`:57-60`） | 新增状态出口；`ModelRegistry` **不得**注入 `OnnxFaceEngine`（后者已依赖前者，会形成构造器循环依赖） |
| 初始化时机 | `@PostConstruct`（`:45-61`）：文件不可用则**直接 return**，不记录"未尝试"原因 | 必须区分 `NOT_ATTEMPTED`（文件缺失）与 `FAILED`（加载异常），否则前端无法区分"未安装"与"引擎失败" |
| 恢复能力 | 引擎失败后无任何热加载入口；只能重启进程（spec R-F5） | 文案必须说明"重装后需重启后端"；"重新检测"只反映文件事实，不得宣称可热加载 |
| 对外消费 | 仅 `FaceController.models()` 与 `PeopleView`（全仓 grep 确认）；测试 `TreeAssetApiTest.java:363-366` 断言 `data[0]/data[1].available=false` | 契约变更面极小；测试断言基于 `available`，设计保持该字段语义为"文件+引擎"，在无模型目录的测试环境仍为 false |

### 1.2.2 任务提交与幂等语义

| 维度 | 现状 | 设计约束 |
| --- | --- | --- |
| 幂等键列 | `VARCHAR(96)` + 唯一索引（`TaskEntity.java:65-66`、`V1__schema.sql:374,380`） | `force` 后缀必须定长且总键长 ≤96；禁止塞入完整 UUID(36) 到长前缀后 |
| 命中行为 | 直接返回既有 `taskId/status`（`InMemoryTaskEngine.java:89-94`） | 不得改变默认（非 force）行为；只新增"能否观测到命中" |
| 入队时机 | 事务内提交需 `afterCommit` 入队（`:166-181`） | `cluster()` 的"预探测 + 提交"不得包在同一事务里导致读到未入队任务；预探测是只读查询 |
| 空数据 | `handle()` 对空 `pending` 直接成功（`FaceClusterTaskHandler.java:58,117`） | 拦截必须在提交前（`FaceService.cluster`），错误码 `COM_002`（400 语义），不得用 409 冒充并发冲突 |
| 并发 | face 接口无 `SYS_003` 分支（`FaceService.java:51-52` 只有 index 带分钟键） | 本设计不引入 `SYS_003`（避免改变既有并发语义）；`existing` 已能提示"进行中" |
| 权限 | 两个动作均 OWNER/ADMIN/EDITOR（`FaceController.java:28-42`） | 前端判定必须用角色而非权限点（EDITOR 不含 `MANAGE_SYSTEM`，但含 `EDIT_META`） |

### 1.2.3 组件探测的既有 I/O 风险（必须绕开）

| 风险点 | 事实 | 设计对策 |
| --- | --- | --- |
| 瓦片包哈希 | `describe()` 调 `sha256()` 全读文件（`MapPackService.java:92-97`；实现 `:182-192`），`china.pmtiles` 为 64,937,232 B | 探测只调 `Files.size()` + `readHeader()`（`PMTilesReader.java:36-75`，固定 127 B）→ 单包 ≤5 ms |
| 目录副作用 | `dir()` 无条件 `createDirectories`（`MapPackService.java:41-49`） | 探测**不得**调用 `dir()`；使用独立的只读路径解析，避免"探测把目录造出来"导致 `MISSING` 变 `NORMAL` 假象 |
| jar 内字形 | 生产为 `classpath:/static/fonts/**`，`Files.list` 不可用 | 用 `PathMatchingResourcePatternResolver.getResources("classpath*:static/fonts/*/*.pbf")` 枚举，读 `InputStream` 前 4 字节 |
| 存储探测 | `:test` 会建连并写 `status/lastCheckedAt`（`BackendService.java:237-262`） | 状态接口只做 `group by status` 计数；"立即测试"由前端显式调既有 `POST /storage/backends/{id}:test` |
| DB 探测 | 内存 H2；`count()` 为轻量查询 | 用 `SELECT 1` 语义的轻量查询 + 计时；≥1 s 记 `DEGRADED` |
| 引擎探测 | 不得重建 ONNX 会话（spec DFX 7.1） | 只读 `FaceEngineStatus`（内存字段） |
| 字形 deltas | dev 有 11 分片、prod jar 内有 11 分片；命名与首字节口径已由 F-MAP-01 固定 | 复用同一口径，禁止另立"前端 HEAD 探测"（Q3=A） |

### 1.2.4 前端错误归一化与静默语义

| 维度 | 现状 | 设计约束 |
| --- | --- | --- |
| 错误类型 | `toApiError()` 产出 `ApiError{status,code,message}`（`http.ts:105-131`） | 原因分类必须基于 `status/code`，**不得**解析后端文案 |
| 网络/超时 | 无 `status`；超时 `code=ECONNABORTED`（`http.ts:126-128`） | 归类为"后端不可达/超时"，优先级最高 |
| 404 | `isContractPending()` 把 404/405 视为"契约待接入"（`http.ts:40-42`） | 在人物页必须**区分**"后端缺模块"与"接口未上线"，但两者都归 404 类原因 |
| 403 | 后端 `COM_004`；`session` 无角色时也 403 | 前端优先用本地角色判定，避免多发一次 403 请求 |
| 401 | 拦截器先刷新再重放；失败后派发 `ca:unauthorized`（`http.ts:152-179`） | 401 不进入 8 类原因；显示"登录已过期"，由路由跳登录 |
| 500 | 归一为 `CA-COM-500` | 归入"检测失败（服务异常）"，**保留上一次已知状态**，不得改判为"未安装" |
| 静默 | `silent: true` 只抑制 toast（`http.ts:133-137`） | 人物页模型请求继续 `silent`，由页面自身渲染原因，避免 toast 与原因区重复 |
| 媒体库 | `/people` 允许 `libraryFilter=null` 且 `currentId` 可能为空 | "未选择媒体库"判定 = `currentLibraryId() === null`（`PeopleView.vue:38-40`） |
---

# 二、增量设计方案

## 2.1 实现模型

### 2.1.1 上下文视图

```plantuml
@startuml
skinparam componentStyle rectangle
left to right direction

actor "OWNER/ADMIN/EDITOR" as Editor
actor "OWNER/ADMIN" as Admin
actor "VIEWER/GUEST" as Viewer
component "人物页 /people" as People
component "系统设置 /settings/system" as Sys
component "后端 :8080\n/ai/models · /ai:face-index · /ai:face-cluster\n/system/components · /tasks" as BE
component "文件系统\n<repo>/data/models/face\ndata/maps · web/public/fonts\ndata/pmtiles-bin" as FS
component "ONNX Runtime" as ORT
component "任务引擎(进程内)" as Task
database "H2 内存库" as DB
component "存储后端记录\n(status/lastCheckedAt)" as ST

Admin --> Sys : 组件/工具包状态 + 重新检测（进入 tab 1 次 + 手动 1 次）
Admin --> Sys : 立即测试存储（显式触发既有 :test）
Editor --> People : 人物识别 / 聚类
Viewer --> People : 仅浏览（前端先判角色，不发起 AI 请求）
People --> BE : GET /ai/models（≤300 ms P95）
People --> BE : POST /ai:face-index · /ai:face-cluster（含 force）
Sys --> BE : GET /system/components（≤2 s P95，只读）
BE --> FS : 文件存在/长度/首 4 字节（不读整包、不算哈希）
BE --> ORT : 只读引擎状态（不重建会话）
BE --> Task : worker/队列/任务计数（内存 + 计数查询）
BE --> DB : 轻量只读查询（计时）
BE --> ST : 只读 status 分组（不建连）
@enduml
```

调用频率约束：`/ai/models` 仅在进入页 + 手动重新检测时调用；`/system/components` 仅在进入 tab + 手动重新检测时调用；**无轮询**（Q9=A）。

### 2.1.2 服务/组件总体架构

```plantuml
@startuml
skinparam componentStyle rectangle

package "ai.face（诊断口径单一事实源）" {
  [ModelRegistry\n文件事实 + ModelReason] as MR
  [FaceEngineStatus\nNOT_ATTEMPTED/READY/FAILED] as FES
  [OnnxFaceEngine\n写入引擎状态] as Engine
  [FaceModelDiagnosticsService\n唯一组装 available/reason] as FD
  [FaceService\nindex 拦截 / cluster 幂等+force] as FSvc
  [FaceController\n/ai/models（脱敏）] as FC
}

package "system.diagnostics（只读体检，新增）" {
  [SystemComponentsService\n并行编排 + 超时隔离] as SCS
  [BackendProbe] as P1
  [DatabaseProbe] as P2
  [FaceModelProbe] as P3
  [MapPackProbe\n只读 header] as P4
  [GlyphShardInspector] as P5
  [TaskEngineProbe] as P6
  [StorageStatusProbe\ngroup by status] as P7
  [ToolchainProbe] as P8
  [PathMasker\n唯一掩码实现] as Mask
  [SystemComponentsController\nOWNER/ADMIN] as SCC
}

package "既有只读能力（不改契约）" {
  [MapPackService.readHeaderFacts] as MPS
  [PMTilesReader.readHeader] as PMR
  [InMemoryTaskEngine.stats] as ITE
  [StorageBackendRepository.countGroupByStatus] as SBR
  [TaskRepository.countByStatus] as TR
}

package "前端（诊断消费方）" {
  [PeopleView\n原因区 + 双动作可用性] as PV
  [SystemComponentsPanel.vue\n四态 + 指引 + 快照] as SCP
  [face.ts / system.ts\n类型化客户端] as API
}

Engine --> FES : markReady / markFailed(脱敏)
MR --> FD : fileFacts
FES --> FD : engineState
FD --> FC : ModelStatus[]
FD --> FSvc : ready()/reason()
FSvc --> ITE : submit / findByIdempotencyKey
MPS --> PMR
P4 --> MPS
P6 --> ITE
P6 --> TR
P7 --> SBR
P3 --> FD
SCS --> P1
SCS --> P2
SCS --> P3
SCS --> P4
SCS --> P5
SCS --> P6
SCS --> P7
SCS --> P8
SCS --> Mask
SCC --> SCS
PV --> API
SCP --> API
@enduml
```

依赖方向约束：
1. `ai.face` **不得**依赖 `system.diagnostics`；反向可以（`system.diagnostics` 依赖 `ai.face` 的只读诊断服务）。
2. `ModelRegistry` **不得**依赖 `OnnxFaceEngine` / `FaceEngineStatus`（避免循环依赖）；`FaceEngineStatus` 为无依赖叶子组件。
3. `system.diagnostics` 内各 Probe 之间**不得**相互调用；共享能力只通过既有只读服务（`MapPackService`/`TaskSubmitter`/Repository）。
4. 前端**不得**在 `PeopleView` 内直接拼装 URL；所有请求经 `api/modules`。

### 2.1.3 实现设计

#### A. 前端模型探测与原因判定状态机

```plantuml
@startuml
start
:进入 /people（或点击"重新检测"）;
:modelProbe = { state: 'loading', reason: null };
fork
  :GET /ai/models（silent，2500 ms 超时）;
fork again
  :读取 auth.role 与 currentLibraryId();
end fork
if (请求超时 / 无响应 / status 未定义?) then (是)
  :probe-failed(reason=BACKEND_UNREACHABLE);
  :保留上一次 modelFacts（若有）;
elseif (status == 404 或 405?) then (是)
  :unavailable(reason=API_MISSING);
elseif (status == 401?) then (是)
  :走既有刷新；失败则跳登录（不进入原因区）;
elseif (status == 403?) then (是)
  :unavailable(reason=FORBIDDEN);
elseif (status >= 500?) then (是)
  :probe-failed(reason=SERVER_ERROR);
  :保留上一次 modelFacts;
else (200)
  if (任一模型 enabled=false / reason=DISABLED?) then (是)
    :unavailable(reason=DISABLED);
  elseif (reason ∈ {DIR_MISSING, FILE_MISSING}) then (是)
    :unavailable(reason=MODEL_MISSING);
  elseif (reason ∈ {FILE_TOO_SMALL, UNREADABLE}) then (是)
    :unavailable(reason=MODEL_CORRUPTED);
  elseif (reason == ENGINE_FAILED) then (是)
    :unavailable(reason=ENGINE_FAILED);
  else (OK)
    :ready;
  endif
endif
:按固定优先级选出唯一 actionReason;
:indexDisabled = !isEditor || !librarySelected || modelState != ready;
:clusterDisabled = !isEditor || !librarySelected;
stop
@enduml
```

分支处理策略：

| 分支 | 触发条件 | 处理策略 | 用户可见结果 |
| --- | --- | --- | --- |
| 未登录 | 401 且刷新失败 | 不渲染原因区；派发 `ca:unauthorized` | 跳登录页 |
| 检测失败 | 超时/网络/5xx | `probe-failed` + 保留上次已知状态 | "检测失败（服务异常）"+ 重试按钮 |
| 不可用 | 200 且 `available=false` | 按 `reason` 映射唯一分类 | 原因分类 + 摘要 + 指引 |
| 可用 | 200 且两模型 OK | `ready` | 按钮可点击，隐藏原因区 |

#### B. 组件状态探测编排（并行 + 隔离 + 硬超时）

```plantuml
@startuml
start
:checkedAt = Instant.now();\nelapsed = 0;
:提交 7 个组件探测 + 5 个工具包条目（固定顺序）;
fork
  :backend（常量 NORMAL）;
fork again
  :database（轻量查询 + 计时，阈值 1000 ms）;
fork again
  :face.model（FaceModelDiagnostics）;
fork again
  :map.pack（readHeader × N，上限 16 包）;
fork again
  :font.glyph（GlyphShardInspector，上限 256 项）;
fork again
  :task.engine（stats()）;
fork again
  :storage.backend（group by status，不建连）;
fork again
  :toolchain.*（yunet/embed/cli/glyph/pmtiles-web）;
end fork
:每项 orTimeout(500 ms) + 独立 try/catch;
if (单项超时或抛异常?) then (是)
  :该项 status=UNKNOWN，reason=PROBE_ERROR;
  :其余项照常返回;
endif
:整体 timeout(1800 ms) 兜底;
:按固定顺序组装 Response（保证幂等可 diff）;
stop
@enduml
```

| 决策 | 选择 | 理由 |
| --- | --- | --- |
| 并行还是串行 | **并行**（`CompletableFuture.supplyAsync` + 固定 `ExecutorService` 复用请求线程池/虚拟线程） | 串行最坏 7×500 ms > 2 s 预算；并行后 P95 取决于最慢单项 |
| 单项超时 | 500 ms（`orTimeout`） | 对齐 DFX 7.1 "单项探测 ≤500 ms" |
| 整体超时 | 1800 ms 兜底 | 留 200 ms 余量给序列化与网络，满足 P95 ≤2 s |
| 失败语义 | 失败项 `UNKNOWN` + `hint` 非空 | spec 7.2(1)/8.2.1(11) 要求不阻断 |
| 幂等 | 排序固定、字段稳定；仅 `checkedAt` 与计时变化 | spec 7.2(2) |
| 缓存 | **不做**服务端缓存 | 避免"重新检测"返回旧快照；单次成本已被限制在毫秒级 |
| 探测顺序 | 声明顺序 = 数组顺序 | 前端可直接按 id 渲染，UI 稳定 |

#### C. 聚类"重复提交可感知"流程（Q6=B）

```plantuml
@startuml
actor "OWNER/ADMIN/EDITOR" as U
participant "PeopleView" as P
participant "FaceService.cluster" as S
participant "TaskSubmitter" as T
participant "FaceClusterTaskHandler" as H

U -> P : 点击"聚类"
P -> P : 前置校验（isEditor && librarySelected）
P -> P : 若 faceCount 未知，则直接提交（由后端判空）
P -> S : POST /ai:face-cluster {libraryId, threshold, full=false, force=false}
S -> S : countByLibraryId == 0 ?
alt 无人脸
  S --> P : 400 COM_002 "暂无可聚类人脸，请先完成人物识别"
else 有人脸
  S -> T : findByIdempotencyKey("face-cluster:{lib}:{thr}:{full}")
  alt 命中且 SUCCEEDED
    S --> P : 202 {taskId: old, status: SUCCEEDED, existing: true}
    P --> U : 确认框"已存在同参数结果，是否重新聚类？"
    U -> P : 确认重新聚类
    P -> S : POST {..., force: true}
    S -> S : key = 基础键 + ":" + 8 位随机后缀（总长 ≤96）
    S -> T : submit(新键)
    S --> P : 202 {taskId: new, status: QUEUED, existing: false}
  else 命中且 QUEUED/RUNNING
    S --> P : 202 {taskId: old, status: QUEUED, existing: true}
    P --> U : 提示"已有聚类任务进行中 #id"
  else 未命中
    S -> T : submit(基础键)
    S --> P : 202 {taskId, status, existing: false}
  end
end
@enduml
```

事务与幂等约束：
1. `cluster()` 的"判空 + 预探测 + 提交"必须**不在同一写事务**内（预探测只读；提交内部自行 afterCommit 入队），避免读到未入队任务而误判"未命中"。
2. `force=true` 时键后缀使用 `UUID.randomUUID().toString().substring(0,8)`；基础键最长 `face-cluster:{20位libraryId}:0.45:false` ≈ 40 字符，加 9 字符仍远小于 96。
3. `force` **不改变** `threshold/full` 语义，仅改变幂等键；同一阈值连续两次 `force` 必得两个不同 `taskId`。

#### D. 脱敏规则（唯一实现）

| 输入形态 | 输出 | 示例 |
| --- | --- | --- |
| 数据根内绝对路径 | `<数据根>/<相对路径>` | `D:\coderarts\web-photos\data\models\face\yunet.onnx` → `<数据根>/models/face/yunet.onnx` |
| 前端静态资源绝对路径 | `<前端资源>/<相对路径>` | `D:\coderarts\web-photos\web\public\fonts\Noto Sans Regular\0-255.pbf` → `<前端资源>/fonts/Noto Sans Regular/0-255.pbf` |
| 工具二进制路径 | `<工具>/<文件名>` | `D:\coderarts\web-photos\data\pmtiles-bin\pmtiles.exe` → `<工具>/pmtiles.exe` |
| 无法归类的绝对路径 | `<数据根>/<仅文件名>`（并置 `reason=UNKNOWN_PATH` 不输出） | `C:\Users\x\a.onnx` → `<数据根>/a.onnx` |
| 连接串/协议路径 | 仅协议名 | `smb://host/share` → `smb` |
| 异常文本 | 仅分类 | `java.net.SocketTimeoutException: …` → `连接超时` |

禁止输出：盘符、`\Users\`、`/home/`、host、username、`password`、`token`、`secret`、`Authorization`、`configJson`、`lastError` 原文。

## 2.2 接口设计

### 2.2.1 总体设计

| 分类 | 契约 | 稳定性 | 变更策略 |
| --- | --- | --- | --- |
| 人脸诊断读取 | `GET /api/v1/ai/models` | 稳定（字段变更需同步前端与测试） | 移除 `path`；新增 `reason/fileName/dirAlias`；`kind/version/available/bytes/license` 不变 |
| 人物识别提交 | `POST /api/v1/ai:face-index` | 稳定 | 请求/成功响应不变；仅错误文案与判定口径收紧（409 → 明确"模型不可用"） |
| 聚类提交 | `POST /api/v1/ai:face-cluster` | 实验（新增字段） | 请求新增可选 `force`；成功响应新增可选 `existing`；其余不变 |
| 组件状态读取 | `GET /api/v1/system/components`（新增） | 实验 | 新接口，仅追加字段 |
| 系统信息 | `GET /api/v1/system/info`、`/system/metrics/summary` | 稳定 | **零变更** |
| 任务列表 | `GET /api/v1/tasks` | 稳定 | 零变更（复用于排障，不作为聚类判定依据） |
| 存储测试 | `POST /api/v1/storage/backends/{id}:test` | 稳定 | 零变更；仅由页面按钮显式调用 |

### 2.2.2 接口清单

#### ① `GET /api/v1/ai/models`（变更，Q8=C）

```java
// server/src/main/java/com/cloudalbum/ai/face/FaceDtos.java
public record ModelStatus(
        String kind,        // FACE_DETECT | FACE_EMBED
        String version,     // 非空；缺失时为空串
        boolean available,  // = 文件就绪 && 引擎 READY
        ModelReason reason, // OK/DISABLED/DIR_MISSING/FILE_MISSING/FILE_TOO_SMALL/UNREADABLE/ENGINE_FAILED
        String fileName,    // yunet.onnx / mobilefacenet.onnx
        String dirAlias,    // <数据根>/models/face
        long bytes,         // 不可读时为 0
        String license) {}
```

- **业务说明**：人物页与组件面板共用的模型诊断来源；也是安装脚本"是否装对位置"的唯一对账口径。
- **前置条件**：登录即可（保持现状，`SecurityConfig.java:63-64` 仅要求认证）。
- **后置条件**：无副作用（只读文件元信息与内存状态）。
- **异常映射**：404 → 前端"后端缺模块"；403 → "权限不足"；5xx → "检测失败"；网络/超时 → "后端不可达"。
- **一致性约束**：`available=false ⇒ reason != OK`；`reason=OK ⇒ available=true`（由 `FaceModelDiagnosticsService` 单元测试锁定）。
- **响应示例（模型未安装，即当前实况）**：

```json
{
  "code": 0,
  "message": "ok",
  "data": [
    {
      "kind": "FACE_DETECT",
      "version": "yunet-2023mar",
      "available": false,
      "reason": "DIR_MISSING",
      "fileName": "yunet.onnx",
      "dirAlias": "<数据根>/models/face",
      "bytes": 0,
      "license": "MIT"
    },
    {
      "kind": "FACE_EMBED",
      "version": "mbf-1.0",
      "available": false,
      "reason": "DIR_MISSING",
      "fileName": "mobilefacenet.onnx",
      "dirAlias": "<数据根>/models/face",
      "bytes": 0,
      "license": "see manifest"
    }
  ],
  "traceId": "…"
}
```

- **兼容性**：`TreeAssetApiTest.java:363-366` 只断言 `available`，不受新增字段影响；`path` 移除后全仓无第二消费点（已 grep 确认）。

#### ② `POST /api/v1/ai:face-cluster`（扩展 `force` + 响应 `existing`）

```java
// FaceDtos.java
public record FaceClusterRequest(Long libraryId, Double threshold, Boolean full, Boolean force) {}

public record TaskResponse(Long taskId, String status, Boolean existing) {}
```

- **业务说明**：提交聚类任务；`force=true` 表示用户已确认"重新聚类"，将绕过同参数幂等。
- **前置条件**：OWNER/ADMIN/EDITOR；`libraryId` 存在；该库 `face` 表非空。
- **后置条件**：新增一个 `FACE_CLUSTER` 任务（`force=true`）或返回既有任务（`force!=true`）。
- **异常映射**：库不存在 `LIB_001`(404)；无人脸 `COM_002`(400，"暂无可聚类人脸，请先完成人物识别")；角色不足 `COM_004`(403)。
- **调用示例（前端）**：

```ts
// 首次提交
const first = await faceApi.cluster(libraryId, threshold)          // force 缺省 → false
if (first.existing) {
  await ElMessageBox.confirm('已存在同参数聚类结果，是否重新聚类？', '重新聚类', { type: 'warning' })
  await faceApi.cluster(libraryId, threshold, false, true)         // force=true → 新 taskId
}
```

- **兼容性**：`face` 的 `TaskResponse` 与 `geo/map` 的 `TaskResponse` 为不同 record，互不影响；前端 `FaceTask` 增加可选 `existing?: boolean`。

#### ③ `GET /api/v1/system/components`（新增，Q1=A）

```java
// server/src/main/java/com/cloudalbum/system/diagnostics/SystemComponentsDtos.java
public record ComponentItem(
        String id,              // backend | database | face.model | map.pack | font.glyph | task.engine | storage.backend
        String group,           // component | toolchain
        String groupLabel,      // 组件 | 工具包（用于 4 组渲染）
        String name,            // 后端服务 / 数据库 / 人脸 AI 模型 / 离线瓦片包 / 字形分片 / 任务引擎 / 存储连接
        String status,          // NORMAL | DEGRADED | MISSING | UNKNOWN
        String summary,         // ≤120 字符，不含路径/凭据
        Map<String,Object> detail, // 仅数字/布尔/短字符串
        String hint,            // status != NORMAL 时非空
        Long durationMs) {}

public record SystemComponents(List<ComponentItem> components,
                               List<ComponentItem> toolchain,
                               String checkedAt,
                               String snapshotNote) {}
```

- **业务说明**：一次性只读环境体检，回答"模型装了吗/瓦片包装了吗/字形齐了吗/工具链齐了吗"。
- **前置条件**：OWNER/ADMIN（`@PreAuthorize("hasAnyRole('OWNER','ADMIN')")`，与 `MANAGE_SYSTEM` 对齐）。
- **后置条件**：**无持久化副作用**；存储 `lastCheckedAt` 不变；不写审计（默认）。
- **异常映射**：403 → `CA-COM-004`；单项探测异常 → 该项 `UNKNOWN`（不整体 5xx）；整体超时 → 200 + 各未完成项 `UNKNOWN`。
- **响应示例（节选）**：

```json
{
  "code": 0,
  "message": "ok",
  "data": {
    "checkedAt": "2026-11-17T09:12:33.512Z",
    "snapshotNote": "状态为检测时刻的快照，不代表实时连通性；存储状态反映上次检测结果",
    "components": [
      {
        "id": "backend",
        "group": "component",
        "name": "后端服务",
        "status": "NORMAL",
        "summary": "状态接口可达，版本 0.1.0",
        "detail": { "version": "0.1.0" },
        "hint": "",
        "durationMs": 1
      },
      {
        "id": "database",
        "group": "component",
        "name": "数据库",
        "status": "NORMAL",
        "summary": "只读查询成功（H2 内存库，重启需重扫）",
        "detail": { "queryMs": 4, "memory": true },
        "hint": "",
        "durationMs": 6
      },
      {
        "id": "face.model",
        "group": "component",
        "name": "人脸 AI 模型",
        "status": "MISSING",
        "summary": "模型目录不存在，人脸识别不可用（聚类仍可用）",
        "detail": { "yunetOk": false, "embedOk": false, "engine": "NOT_ATTEMPTED" },
        "hint": "执行 pwsh scripts/fetch-face-models.ps1，期望目录 <数据根>/models/face，装完需重启后端",
        "durationMs": 2
      },
      {
        "id": "map.pack",
        "group": "component",
        "name": "离线瓦片包",
        "status": "NORMAL",
        "summary": "1 个包可解析（china，z0-8）",
        "detail": { "total": 1, "parsable": 1, "invalid": 0 },
        "hint": "",
        "durationMs": 9
      },
      {
        "id": "font.glyph",
        "group": "component",
        "name": "字形分片",
        "status": "NORMAL",
        "summary": "11 个分片，全部合法",
        "detail": { "total": 11, "valid": 11, "invalid": 0, "source": "public" },
        "hint": "",
        "durationMs": 11
      },
      {
        "id": "storage.backend",
        "group": "component",
        "name": "存储连接",
        "status": "DEGRADED",
        "summary": "2 个后端：1 个在线，1 个状态未知（仅反映上次检测）",
        "detail": { "total": 2, "online": 1, "unknown": 1, "offline": 0 },
        "hint": "在存储设置页点击“测试连接”更新状态",
        "durationMs": 3
      }
    ],
    "toolchain": [
      {
        "id": "toolchain.face.yunet",
        "group": "toolchain",
        "groupLabel": "人脸模型文件",
        "name": "yunet.onnx",
        "status": "MISSING",
        "summary": "文件不存在（0 B）",
        "detail": { "bytes": 0 },
        "hint": "执行 pwsh scripts/fetch-face-models.ps1",
        "durationMs": 1
      }
    ]
  },
  "traceId": "…"
}
```

- **兼容性**：全新 URL，不影响 `/system/info` 与 `/system/metrics/summary`（spec 7.5(2)）。
- **审计**：默认不发布审计事件（理由见 §2.8）；如需合规审计，用 `AuditEvent.of(actor, "SYSTEM_COMPONENTS_VIEW", "SYSTEM", null)` 并做 60 s/actor 节流（可选）。
#### ④ `GET /api/v1/system/info`、`/system/metrics/summary`（零变更）

保持硬编码 `name/version/runtime` 与既有统计字段（`SystemController.java:34-37`、`SystemService.java:33-48`）。组件面板中的"版本"复用同一版本常量（建议抽 `AppVersion.CURRENT = "0.1.0"` 单一事实源，避免两处漂移）。

## 2.3 数据模型

### 2.3.1 设计目标

1. 支持场景：模型可用性解释（文件/引擎/开关/权限）、聚类幂等判定（既有任务探测）、环境体检快照（7 组件 + 4 组工具包）、脱敏输出。
2. 性能目标：`/ai/models` P95 ≤300 ms；`/system/components` P95 ≤2 s；单项 ≤500 ms；字形扫描 ≤300 ms；瓦片包探测不读整包。
3. 容量目标：组件/工具包条目共 12 条，`detail` 单条 ≤10 个键；响应 < 16 KB。
4. 兼容性：**不新增表、不新增列、不做迁移**；不复用 `task.payload` 存诊断信息；不改变 `face/person` 领域模型。
5. 生命周期：所有诊断对象均"单次请求内创建、请求结束即销毁"；仅 `FaceEngineStatus` 与 `TaskEngineStats` 为进程级只读快照。

### 2.3.2 模型实现

```plantuml
@startuml
enum ModelReason {
  OK
  DISABLED
  DIR_MISSING
  FILE_MISSING
  FILE_TOO_SMALL
  UNREADABLE
  ENGINE_FAILED
}
enum ComponentStatus {
  NORMAL
  DEGRADED
  MISSING
  UNKNOWN
}
enum EngineState {
  NOT_ATTEMPTED
  READY
  FAILED
}

class ModelRegistry {
  +fileFacts(kind) : ModelFileFacts
  +enabled() : boolean
  +dirAlias() : String
  +dirPath() : Path
}
class ModelFileFacts {
  exists : boolean
  readable : boolean
  sizeBytes : long
  reason : ModelReason
  fileName : String
  dirAlias : String
}
class FaceEngineStatus {
  state : EngineState
  failureCategory : String
  +markReady()
  +markSkipped()
  +markFailed(Throwable)
}
class FaceModelDiagnosticsService {
  +models() : ModelStatus[]
  +ready() : boolean
  +reason() : ModelReason
}
class FaceIndexGate {
  +assertReady() : void
}
class SystemComponentsService {
  +probe() : SystemComponents
}
class ComponentItem {
  id : String
  group : String
  name : String
  status : ComponentStatus
  summary : String
  detail : Map
  hint : String
  durationMs : Long
}
class TaskEngineStats {
  workers : int
  queued : int
  running : int
  failed : long
  maxAttempts : int
}
class GlyphScan {
  total : int
  valid : int
  invalid : int
  source : String
}
class PackFacts {
  name : String
  sizeBytes : long
  parsable : boolean
  minZoom : int
  maxZoom : int
}
class StorageStatusCount {
  online : long
  offline : long
  authFailed : long
  unknown : long
}

ModelRegistry --> ModelFileFacts : 产生 0..2
FaceModelDiagnosticsService --> ModelRegistry : 读取 1
FaceModelDiagnosticsService --> FaceEngineStatus : 读取 1
FaceModelDiagnosticsService --> ModelReason : 输出
FaceIndexGate --> FaceModelDiagnosticsService : 依赖 1
SystemComponentsService --> ComponentItem : 产生 2..12
SystemComponentsService --> ComponentStatus : 输出
SystemComponentsService --> TaskEngineStats : 读取 1
SystemComponentsService --> GlyphScan : 读取 0..1
SystemComponentsService --> PackFacts : 读取 0..16
SystemComponentsService --> StorageStatusCount : 读取 1
FaceModelDiagnosticsService --> ComponentItem : 间接（face.model）
@enduml
```

对象约束：
1. `ModelFileFacts` 不含绝对路径字段（`dirPath()` 仅用于内部拼接与掩码，不序列化）。
2. `FaceEngineStatus.failureCategory` 只允许 `模型文件格式不合法 / ONNX 运行库不可用 / 资源不足 / 未知` 四类字符串；**禁止**保存 `Throwable.toString()`/message。
3. `ComponentItem.detail` 的键名固定（`total/valid/invalid/workers/queued/running/failed/online/offline/unknown/bytes/queryMs/source`），新增键只追加；值只允许 `Number/Boolean/String(≤64)`。
4. `SystemComponents.checkedAt` 与所有项的 `checkedAt` 语义一致（响应级共享），故 `ComponentItem` 不重复携带；页面显示响应级时间。
5. 前端类型（`web/src/api/types.ts`）：

```ts
export type ComponentStatus = 'NORMAL' | 'DEGRADED' | 'MISSING' | 'UNKNOWN'

export interface SystemComponentItem {
  id: string
  group: 'component' | 'toolchain'
  groupLabel?: string
  name: string
  status: ComponentStatus
  summary: string
  detail?: Record<string, number | boolean | string>
  hint?: string
  durationMs?: number
}

export interface SystemComponents {
  components: SystemComponentItem[]
  toolchain: SystemComponentItem[]
  checkedAt: string
  snapshotNote: string
}
```

## 2.4 判定口径（组件 × 四态 / 工具包 × 四态）

### 2.4.1 七类组件

| id | 名称 | NORMAL | DEGRADED | MISSING | UNKNOWN | 数据来源（只读） | 单次预算 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `backend` | 后端服务 | 能组装出本响应（本条恒 NORMAL） | — | — | 组装前捕获到内部异常（极罕见） | 常量 + `AppVersion` | ≤1 ms |
| `database` | 数据库 | 轻量只读查询成功且 `queryMs < 1000` | `queryMs ≥ 1000` | 查询抛异常/连接不可用 | 探测超时（>500 ms） | `JdbcTemplate` / `TaskRepository.count()` | ≤100 ms |
| `face.model` | 人脸 AI 模型 | 两文件存在且 >1 KB 且引擎 READY | 两文件齐全但引擎非 READY（`NOT_ATTEMPTED`/`FAILED`） | 目录不存在，或任一文件缺失/≤1 KB | 探测异常 | `FaceModelDiagnosticsService` | ≤5 ms |
| `map.pack` | 离线瓦片包 | ≥1 个 `.pmtiles` 且全部可解析 header | 包存在但至少 1 个无法解析 | 无 `.pmtiles`，或目录不存在 | 探测异常 | `MapPackService.scanHeaderFacts()` | ≤50 ms |
| `font.glyph` | 字形分片 | ≥1 合法分片且 `invalid=0` | 存在非法分片（命名合法但内容非法/过短） | 无任何合法分片（含目录/资源不存在） | 探测异常 | `GlyphShardInspector` | ≤300 ms |
| `task.engine` | 任务引擎 | `workers ≥ 1` 且 `queued < queueCapacity` 且 `running < workers × 2` | `failed ≥ 10`（失败堆积）或 `queued ≥ workers × 10` | 引擎未启动（`running=false` 或 `workers=0`） | 探测异常 | `InMemoryTaskEngine.stats()` | ≤5 ms |
| `storage.backend` | 存储连接 | `total ≥ 1` 且全部 `ONLINE` | 存在 `UNKNOWN`/`OFFLINE`/`AUTH_FAILED` 但仍有可用后端 | `total = 0`（无存储后端） | 探测异常 | `StorageBackendRepository.countGroupByStatus()` | ≤10 ms |

补充约束：
1. `storage.backend.summary` 必须含"仅反映上次检测结果"或等价限定（spec R-S4）。
2. `database.summary` 必须含"内存库/重启需重扫"限定（AC-S12）。
3. `face.model.summary` 在 `MISSING` 时必须提示"聚类仍可用"（避免用户误以为整个人物功能不可用，AC-F5 与 AC-S5 的一致性）。

### 2.4.2 四组工具包（5 个条目 → 4 组）

| id | groupLabel | NORMAL | DEGRADED | MISSING | UNKNOWN | 判定实现 | 单次预算 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `toolchain.face.yunet` | 人脸模型文件 | 存在且 >1 KB | 存在但 ≤1 KB（LFS 指针/截断） | 不存在 | 探测异常/不可读 | `ModelRegistry.fileFacts(FACE_DETECT)` | ≤2 ms |
| `toolchain.face.embed` | 人脸模型文件 | 同上 | 同上 | 同上 | 同上 | `fileFacts(FACE_EMBED)` | ≤2 ms |
| `toolchain.pmtiles.cli` | PMTiles CLI | 文件存在、大小 >0 且（POSIX）`Files.isExecutable` | 存在但不可执行/为 0 字节 | 不存在 | 探测异常 | `Path` + `isExecutable` | ≤2 ms |
| `toolchain.font.glyph` | 字形分片 | 与 `font.glyph` 同源判定：至少 1 合法且 `invalid=0` | 存在非法分片 | 无合法分片 | 探测异常 | `GlyphShardInspector`（与组件共享同一结果，**不重复扫描**） | 0 ms（复用） |
| `toolchain.pmtiles.web` | pmtiles 前端包 | `web/node_modules/pmtiles/package.json` 可解析且 `version` 非空 | 磁盘不存在但 jar 内前端产物存在（`classpath:static/index.html`，说明"随构建产物打包，版本不可见"） | 两者都不存在 | 探测异常 | `Files` + `ClassPathResource` | ≤5 ms |

**"4 组"渲染口径**：前端按 `groupLabel` 分组渲染，得到 4 组（人脸模型文件 / PMTiles CLI / 字形分片 / pmtiles 前端包）；人脸模型组内渲染 2 条。这样同时满足 AC-S3 的"4 组条目"与"两个文件分别显示"。

### 2.4.3 状态优先级（同一组件内 reason 的判定顺序）

`face.model` 的 `reason` 判定顺序（**先命中先返回**）：

```
DISABLED            （app.ai.face.enabled=false，最高，不受文件影响）
 > DIR_MISSING      （模型目录不存在）
 > FILE_MISSING     （单文件不存在）
 > UNREADABLE       （存在但不可读）
 > FILE_TOO_SMALL   （存在且可读但 ≤1024 B）
 > ENGINE_FAILED    （文件就绪但引擎 FAILED / 引擎应就绪而 NOT_ATTEMPTED）
 > OK
```

`font.glyph` 的状态优先级：

```
探测异常 → UNKNOWN
 > valid = 0                     → MISSING
 > invalid > 0                   → DEGRADED
 > valid ≥ 1 且 invalid = 0      → NORMAL
```

`map.pack` 的状态优先级：

```
探测异常 → UNKNOWN
 > total = 0                     → MISSING
 > parsable < total              → DEGRADED
 > parsable = total ≥ 1          → NORMAL
```

### 2.4.4 字形合法性口径（与 F-MAP-01 同源，禁止另立）

| 规则 | 判据 | 说明 |
| --- | --- | --- |
| 命名 | 正则 `^(\d+)-(\d+)\.pbf$`，`start % 256 == 0`，`end == min(start+255, 65535)` | 与 `fetch-map-glyphs` / `check-release-artifact` 一致 |
| 长度 | `≥ 1024` | 过滤 0 字节与 HTML 短页 |
| 首字节 | `≠ 0x3C`（`<`）；建议同时判定 `∈ {0x0A,0x1A}` | 防止 SPA fallback 被当成字形 |
| 扫描位置优先级 | ① `app.system.glyph-dir`（显式配置） → ② `web/public/fonts/Noto Sans Regular`（存在时优先，等价 dev 形态） → ③ classpath `static/fonts/*/*.pbf`（prod/jar 兜底） | **必须是 public 优先**：dev 下 `web/public` 是页面实际读取源，若 classpath 优先会读到 `target/classes` 旧产物导致状态漂移；`source` 字段区分 `config/public/classpath` |
| 上限 | 最多扫描 256 项 | 超限时按字典序取前 256，并在 `detail.truncated=true` 标注 |
## 2.5 文件级改动清单

> 标记：**[必改]** 直接决定某条 AC；**[建议]** 消除漂移/提升可观测性/降低回归风险；**[可选]** 依赖开放问题或后续迭代。
> 复杂度：低（局部 + 无跨模块）/ 中（跨 2~3 文件或有契约变更）/ 高（编排 + 并发 + 契约变更）。
> "改动点"一律精确到**方法级**。

### 2.5.1 后端：人脸诊断与提交语义

| # | 文件 | 类型 | 改动点（方法级） | AC | 必改性 | 复杂度 |
| --- | --- | --- | --- | --- | --- | --- |
| B1 | `server/src/main/java/com/cloudalbum/ai/face/ModelRegistry.java` | 改 | 新增内部枚举 `ModelReason`；新增 `ModelFileFacts fileFacts(ModelKind)`（判定顺序见 §2.4.3）；新增 `String dirAlias()`；新增私有 `maskedDir()`；`available()` 保留但语义收窄为**文件级**（`enabled && 两文件 ok && size>1024`）；`models()` 与 `info()` **标记 `@Deprecated` 并改为委托** `FaceModelDiagnosticsService`（或直接删除 `models()/info()/ModelInfo`，见 B5）；删除 `ModelInfo.path` | AC-F8/F9 | 必改 | 中 |
| B2 | `server/src/main/java/com/cloudalbum/ai/face/FaceEngineStatus.java` | 新增 | `EngineState`（`NOT_ATTEMPTED/READY/FAILED`）+ `failureCategory`（4 类固定字符串）；`markReady()/markSkipped()/markFailed(Throwable)`（分类后**丢弃**原始 message）；`snapshot()` 返回不可变副本 | AC-F2/F8、AC-S5 | 必改 | 低 |
| B3 | `server/src/main/java/com/cloudalbum/ai/face/OnnxFaceEngine.java` | 改 | 注入 `FaceEngineStatus`；`init()`（`:45-61`）改为：`!registry.available()` → `status.markSkipped()`；成功 → `markReady()`；`catch` → `markFailed(e)` + 保留既有 `log.warn`（**日志不得打印模型绝对路径或用户名**，当前 `:58` 只打 message，保持不变）；`available()` 保持 `detectSession != null && embedSession != null` | AC-F2/F8 | 必改 | 低 |
| B4 | `server/src/main/java/com/cloudalbum/ai/face/FaceModelDiagnosticsService.java` | 新增 | `List<FaceDtos.ModelStatus> models()`：按 kind 组装 `available = fileFacts.ok && engine.state==READY`；`boolean ready()`；`ModelReason reason()`；`String dirAlias()`；**唯一允许**同时读取 `ModelRegistry` 与 `FaceEngineStatus` 的类 | AC-F8、AC-S5 | 必改 | 中 |
| B5 | `server/src/main/java/com/cloudalbum/ai/face/FaceDtos.java` | 改 | 新增 `ModelStatus`（见 §2.2.2①）；`FaceIndexRequest` 不变；`FaceClusterRequest` 增加 `Boolean force`；`TaskResponse` 增加 `Boolean existing`（`null` 视为 false） | AC-F8/F12 | 必改 | 低 |
| B6 | `server/src/main/java/com/cloudalbum/ai/face/FaceController.java` | 改 | `models()`（`:44-47`）返回 `FaceModelDiagnosticsService.models()`；`index/cluster` 签名不变（controller 不承载判定）；`@PreAuthorize` 保持不变 | AC-F8/F10 | 必改 | 低 |
| B7 | `server/src/main/java/com/cloudalbum/ai/face/FaceService.java` | 改 | `index()`（`:43-56`）：拦截由 `registry.available()` 改为 `diagnostics.ready()`，`COM_006` 文案改为"人脸模型不可用（原因：{reason}）。请执行 `pwsh scripts/fetch-face-models.ps1`，目标目录 `<数据根>/models/face`；安装后需重启后端"；`cluster()`（`:58-67`）：① `faceRepository.countByLibraryId(libraryId)==0` → `COM_002`；② 基础键计算抽为 `clusterKey(libraryId, threshold, full)`；③ 新增 `force` 分支：`force=true` → 键追加 `":" + 8 位随机`；④ 非 force 时先 `taskSubmitter.findByIdempotencyKey(key)` 探测既有任务，命中则直接返回 `TaskResponse(id, status, true)`；⑤ 响应增加 `existing` | AC-F10/F11/F12、AC-F5 | 必改 | 高 |
| B8 | `server/src/main/java/com/cloudalbum/common/task/TaskSubmitter.java` | 改 | 新增 `default Optional<TaskRef> findByIdempotencyKey(String key) { return Optional.empty(); }`（默认实现保持既有实现类零改动可编译；`InMemoryTaskEngine` 覆盖） | AC-F12 | 必改 | 低 |
| B9 | `server/src/main/java/com/cloudalbum/system/task/InMemoryTaskEngine.java` | 改 | 覆盖 `findByIdempotencyKey`（复用 `taskRepository.findByIdempotencyKey`）；新增 `TaskEngineStats stats()`（workers=`props.getTask().getWorkers()`、queued=`queue.size()`、running=`countByStatus(RUNNING)`、failed=`countByStatus(FAILED)`、maxAttempts）；`shutdown()` 与 worker 循环**不改** | AC-S5 | 必改 | 中 |
| B10 | `server/src/main/java/com/cloudalbum/geo/service/MapPackService.java` | 改 | 新增 `List<PackFacts> scanHeaderFacts()`：使用**独立只读目录解析**（不调用 `dir()`，避免 `createDirectories` 副作用），`Files.list` + `Files.size` + `PMTilesReader.readHeader`（127 B），最多 16 个包；`describe()` / `list()` / `sha256()` **保持不动**（在线接口语义不变） | AC-S5/S6 | 必改 | 中 |
| B11 | `server/src/main/java/com/cloudalbum/storage/repository/StorageBackendRepository.java` | 改 | 新增 `@Query("select b.status, count(b) from StorageBackend b group by b.status") List<Object[]> countGroupByStatus()`（不加载 `configJson`，不建连） | AC-S6 | 必改 | 低 |
| B12 | `server/src/main/java/com/cloudalbum/system/diagnostics/GlyphShardInspector.java` | 新增 | `GlyphScan scan()`：位置优先级 ①`app.system.glyph-dir` ②`web/public/fonts/Noto Sans Regular`（存在即用）③ classpath `static/fonts/*/*.pbf`（`PathMatchingResourcePatternResolver`）；合法性 = 命名 + `≥1024` + 首字节规则；上限 256；只读 `length` 与前 4 字节 | AC-S5、AC-F4 | 必改 | 高 |
| B13 | `server/src/main/java/com/cloudalbum/system/diagnostics/PathMasker.java` | 新增 | `String maskPath(Path)`、`String maskText(String)`（只保留协议/分类）、`String dataRootAlias()`；输入基准来自 `app.cache-dir`/`app.upload-dir` 的父级或 `APP_DATA_DIR`；**所有**对外 DTO 必经此实现 | AC-F9、AC-S8 | 必改 | 中 |
| B14 | `server/src/main/java/com/cloudalbum/system/diagnostics/SystemComponentsService.java` | 新增 | `SystemComponents probe()`：固定顺序提交 7 + 5 项；每项 `supplyAsync` + `orTimeout(500ms)` + 独立 `try/catch`；整体 `orTimeout(1800ms)`；`font.glyph` 与 `toolchain.font.glyph` **共享一次扫描结果**；组装时统一过 `PathMasker`；`checkedAt` 只取一次 | AC-S1~S13 | 必改 | 高 |
| B15 | `server/src/main/java/com/cloudalbum/system/diagnostics/SystemComponentsDtos.java` | 新增 | `ComponentItem` / `SystemComponents`（见 §2.2.2③）；`detail` 用 `LinkedHashMap` 保证键序稳定（幂等可 diff） | AC-S2/S3/S10 | 必改 | 低 |
| B16 | `server/src/main/java/com/cloudalbum/system/api/SystemController.java` | 改 | 新增 `@GetMapping("/system/components")` + `@PreAuthorize("hasAnyRole('OWNER','ADMIN')")`，注入 `SystemComponentsService`；`summary()/info()` **零变更** | AC-S1 | 必改 | 低 |
| B17 | `server/src/main/java/com/cloudalbum/system/diagnostics/ToolchainProbe.java` | 新增 | 5 个条目的判定（见 §2.4.2）；pmtiles 前端包 `version` 通过轻量 JSON 读取（仅读 `package.json` 的 `version` 字段，不反序列化全量依赖树） | AC-S3 | 必改 | 中 |
| B18 | `server/src/main/resources/application.yml` | 改 | 新增显式 `app.ai.face.model-dir: ./data/models/face` 与 `app.ai.face.enabled: true`；新增 `app.system.glyph-dir: ""`、`app.system.pmtiles-cli: data/pmtiles-bin/pmtiles.exe`、`app.system.pmtiles-web-pkg: web/node_modules/pmtiles/package.json`、`app.system.probe-timeout-ms: 500`；**不得**把 `map.pack-dir` 改为硬编码 | AC-F4、AC-S5 | 必改 | 低 |
| B19 | `server/src/main/java/com/cloudalbum/common/config/AppProperties.java` | 改 | 新增内部类 `Ai`（`face.modelDir/enabled`）与 `SystemProbe`（`glyphDir/pmtilesCli/pmtilesWebPkg/probeTimeoutMs`）；保持既有字段不变 | AC-F4、AC-S5 | 建议 | 低 |
| B20 | `server/src/main/java/com/cloudalbum/geo/api/GeoDtos.java` + `GeoController.java` | 改 | `MapPack` **追加** `displayPath`（`PathMasker` 结果）；`path` 保留以兼容既有调用方；前端不使用 `path`。标为建议：当前页面不展示 pack 路径（`MapView.vue` 无 `path` 引用） | AC-S8 | 建议 | 低 |
| B21 | `server/pom.xml` | 改 | surefire `systemPropertyVariables` 追加 `app.ai.face.model-dir=${project.build.directory}/test-face-models`，使 `/ai/models` 与 `face-index` 的回归断言与开发机是否装了模型解耦 | AC-X2 | 建议 | 低 |
| B22 | `server/src/main/java/com/cloudalbum/system/api/AppVersion.java` | 新增 | `public static final String CURRENT = "0.1.0"`；`SystemController.info()` 与组件面板共用 | AC-S13 | 可选 | 低 |

**B1 关键片段（文件事实 + 原因，非最终实现）**

```java
// ModelRegistry.java —— 只读、无副作用、不依赖引擎
public ModelFileFacts fileFacts(ModelKind kind) {
    Path path = kind == ModelKind.FACE_DETECT ? detectModel() : embedModel();
    if (!enabled) return ModelFileFacts.disabled(kind, fileNameOf(kind), dirAlias());
    if (!Files.isDirectory(modelDir)) return ModelFileFacts.missing(kind, fileNameOf(kind), dirAlias());
    if (!Files.exists(path)) return ModelFileFacts.missing(kind, fileNameOf(kind), dirAlias());
    if (!Files.isReadable(path)) return ModelFileFacts.unreadable(kind, fileNameOf(kind), dirAlias());
    long size;
    try { size = Files.size(path); } catch (Exception e) { return ModelFileFacts.unreadable(...); }
    if (size <= 1024) return ModelFileFacts.tooSmall(kind, fileNameOf(kind), dirAlias(), size);
    return ModelFileFacts.ok(kind, fileNameOf(kind), dirAlias(), size);
}

public String dirAlias() { return "<数据根>/models/face"; }
```

**B4 关键片段（唯一组装点）**

```java
// FaceModelDiagnosticsService.java
public List<FaceDtos.ModelStatus> models() {
    EngineState engine = engineStatus.state();
    return List.of(status(ModelKind.FACE_DETECT, engine), status(ModelKind.FACE_EMBED, engine));
}

private FaceDtos.ModelStatus status(ModelKind kind, EngineState engine) {
    ModelFileFacts facts = registry.fileFacts(kind);
    ModelReason reason = facts.reason();
    if (reason == ModelReason.OK && engine != EngineState.READY) {
        reason = ModelReason.ENGINE_FAILED;      // 文件就绪但引擎未就绪
    }
    return new FaceDtos.ModelStatus(kind.name(), versionOf(kind), reason == ModelReason.OK,
            reason, facts.fileName(), facts.dirAlias(), facts.sizeBytes(), licenseOf(kind));
}

public boolean ready() { return models().stream().allMatch(FaceDtos.ModelStatus::available); }
```

**B7 关键片段（聚类幂等 + force + 空数据）**

```java
// FaceService.cluster(...)
Library library = requireLibrary(request.libraryId());
if (faceRepository.countByLibraryId(library.getId()) == 0) {
    throw new BizException(ErrorCode.COM_002, "暂无可聚类人脸，请先完成人物识别");
}
double threshold = clamp(request.threshold());
boolean full = Boolean.TRUE.equals(request.full());
boolean force = Boolean.TRUE.equals(request.force());
String baseKey = "face-cluster:" + library.getId() + ":" + threshold + ":" + full;

if (force) {
    String key = baseKey + ":" + UUID.randomUUID().toString().substring(0, 8);   // 总长 << 96
    var ref = submitter().submit(TaskSpec.of(TaskType.FACE_CLUSTER, library.getId(), null, payload, key, userId));
    return new FaceDtos.TaskResponse(ref.taskId(), ref.status(), false);
}
var existing = submitter().findByIdempotencyKey(baseKey);
if (existing.isPresent()) {
    return new FaceDtos.TaskResponse(existing.get().taskId(), existing.get().status(), true);
}
var ref = submitter().submit(TaskSpec.of(TaskType.FACE_CLUSTER, library.getId(), null, payload, baseKey, userId));
return new FaceDtos.TaskResponse(ref.taskId(), ref.status(), false);
```

**B14 关键片段（并行 + 隔离 + 硬超时）**

```java
// SystemComponentsService.probe()
Instant checkedAt = Instant.now();
List<CompletableFuture<ComponentItem>> futures = List.of(
        guarded("backend", () -> backendProbe.probe()),
        guarded("database", () -> databaseProbe.probe()),
        guarded("face.model", () -> faceModelProbe.probe()),
        guarded("map.pack", () -> mapPackProbe.probe()),
        guarded("font.glyph", () -> glyphProbe.probe(sharedGlyphScan())),
        guarded("task.engine", () -> taskEngineProbe.probe()),
        guarded("storage.backend", () -> storageProbe.probe()));

private CompletableFuture<ComponentItem> guarded(String id, Supplier<ComponentItem> task) {
    return CompletableFuture.supplyAsync(task, probeExecutor)
            .orTimeout(probeTimeoutMs, TimeUnit.MILLISECONDS)      // 默认 500 ms
            .exceptionally(e -> ComponentItem.unknown(id, classify(e)));  // 只输出分类
}
// 汇总：CompletableFuture.allOf(...).orTimeout(1800, MILLISECONDS) 后按声明顺序取 getNow(unknown)
```

**B9 关键片段（任务引擎统计）**

```java
public TaskEngineStats stats() {
    return new TaskEngineStats(
            Math.max(0, props.getTask().getWorkers()),
            queue.size(),
            (int) taskRepository.countByStatus(TaskStatus.RUNNING),
            taskRepository.countByStatus(TaskStatus.FAILED),
            props.getTask().getMaxAttempts(),
            running);
}
```

**B10 关键片段（只读包头扫描，不算哈希）**

```java
public List<PackFacts> scanHeaderFacts() {
    Path dir = Path.of(packDir).toAbsolutePath().normalize();   // 不调用 dir()：避免 createDirectories
    if (!Files.isDirectory(dir)) return List.of();
    try (var stream = Files.list(dir)) {
        return stream.filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".pmtiles"))
                .sorted()
                .limit(16)
                .map(this::factsOf)          // size + PMTilesReader.readHeader(127B)，失败置 parsable=false
                .toList();
    } catch (Exception e) {
        throw new ProbeException("map.pack", e);   // 由编排层转 UNKNOWN
    }
}
```

### 2.5.2 后端与前端之间的类型契约

| 文件 | 改动 | AC | 必改性 | 复杂度 |
| --- | --- | --- | --- | --- |
| `web/src/api/modules/face.ts` | `ModelInfo` → `ModelStatus`（新增 `reason: ModelReason`、`fileName`、`dirAlias`；**删除** `path`）；`cluster(libraryId, threshold?, full?, force?)`；`FaceTask` 增加 `existing?: boolean` | AC-F8/F9/F12 | 必改 | 低 |
| `web/src/api/modules/system.ts` | 新增 `components(): Promise<SystemComponents>`，`request.get('/system/components', { silent: true })`（403/超时由页面自渲染） | AC-S1/S9 | 必改 | 低 |
| `web/src/api/types.ts` | 新增 `ComponentStatus`、`SystemComponentItem`、`SystemComponents`（见 §2.3.2 第 5 条） | AC-S2/S3 | 必改 | 低 |

### 2.5.3 前端：人物页原因区与动作可用性

| # | 文件 | 类型 | 改动点 | AC | 必改性 | 复杂度 |
| --- | --- | --- | --- | --- | --- | --- |
| F1 | `web/src/views/people/PeopleView.vue` | 改 | ① 删除 `modelsReady`（`:33-36`），改为 `modelProbe` 状态对象 + 两个 `computed`：`indexState`、`clusterState`（各自 `disabled + reasonCode + text + hint`）；② `loadModels()`（`:42-44`）不再 `.catch(() => [])`，改为 `try/catch` 分类并写 `probeError`，同时记录 `modelFacts`；③ 新增 `primaryReason` computed（按 §2.6 固定优先级取第一条）；④ 模板新增常驻原因区（`.face-reason`，DOM 文本含"原因分类 + 指引"），`v-if="primaryReason"`；⑤ 阈值输入绑定 `clusterState.disabled`；人物识别按钮绑定 `indexState.disabled`；聚类按钮绑定 `clusterState.disabled`；⑥ 新增"重新检测"按钮（`:icon="Refresh"`，`@click="recheck"`）；⑦ `clusterFaces()` 处理 `task.existing`（确认 → `force=true`）、`COM_002` 空数据文案；⑧ `recognizePeople()` 提交失败后保持 `finally` 复位（`:131-135` 已有，保留） | AC-F1~F7、F13/F14 | 必改 | 高 |
| F2 | `web/src/views/people/PeopleActionReason.vue` | 新增（可选拆出） | 纯展示组件：`props: { reasonCode, title, summary, hint, severity }`；用 `el-alert`（`type` 由 severity 决定）+ `data-reason="<code>"` 便于 DOM 断言；**不引入新依赖** | AC-F1/F2 | 建议 | 低 |
| F3 | `web/src/views/people/reasonPriority.ts` | 新增（建议） | 导出 `REASON_PRIORITY` 常量数组（8 项）+ `REASON_TEXT` 映射（分类名/摘要/指引模板）；**只允许追加**，禁止调整既有相对顺序 | AC-F2/F14 | 建议 | 低 |
| F4 | `web/src/views/settings/SystemSettingsView.vue` | 改 | ① `onTabChange()`（`:223-227`）增加 `if (tab === 'components' && !componentsLoaded.value) void loadComponents()`；② `<el-tabs>` 内新增 `<el-tab-pane label="组件与工具包" name="components">`，内嵌 `SystemComponentsPanel`；③ 不改变既有 5 个 tab 的加载时机与轮询（`taskStore.startPolling(5000)` `:231` 保持） | AC-S1/S9/S13 | 必改 | 中 |
| F5 | `web/src/views/settings/SystemComponentsPanel.vue` | 新增 | ① 进入即由父组件触发 1 次加载；② 顶部"重新检测"按钮 + `检查时间` + 快照说明；③ 两个区块（组件 / 工具包按 `groupLabel` 分组）；④ 四态徽标 = 颜色 + 文本（`正常/降级/缺失/未知`）+ `data-status`；⑤ `status != NORMAL` 时渲染 `hint`；⑥ 存储组的"立即测试"按钮显式调用 `storageApi.test(id)`（仅 OWNER/ADMIN 页面内可用），并刷新本面板；⑦ 接口 404 → 面板内提示"状态接口不可用（后端版本过低）"，不影响其他 tab | AC-S2~S12 | 必改 | 高 |

**F1 关键片段（动作可用性 + 原因唯一化）**

```ts
type ReasonCode =
  | 'BACKEND_UNREACHABLE' | 'API_MISSING' | 'FORBIDDEN' | 'DISABLED'
  | 'ENGINE_FAILED' | 'MODEL_CORRUPTED' | 'MODEL_MISSING' | 'NO_LIBRARY'

const modelState = ref<'loading' | 'ready' | 'unavailable' | 'probe-failed'>('loading')
const modelReason = ref<ModelReason | null>(null)
const probeError = ref<ReasonCode | null>(null)

const indexState = computed<ActionState>(() => {
  if (!auth.isEditor) return disabled('FORBIDDEN')
  if (!currentLibraryId()) return disabled('NO_LIBRARY')
  if (modelState.value === 'probe-failed') return disabled(probeError.value ?? 'BACKEND_UNREACHABLE')
  if (modelState.value !== 'ready') return disabled(mapModelReason(modelReason.value))
  return enabled()
})

// 聚类：不依赖模型；仅权限 + 媒体库（AC-F5）
const clusterState = computed<ActionState>(() => {
  if (!auth.isEditor) return disabled('FORBIDDEN')
  if (!currentLibraryId()) return disabled('NO_LIBRARY')
  return enabled()
})
```

**F1 关键片段（重新检测 ≤3 s）**

```ts
async function recheck(): Promise<void> {
  rechecking.value = true
  const controller = new AbortController()
  const timer = window.setTimeout(() => controller.abort(), 2500)   // 硬上限 2.5 s，留 0.5 s 渲染
  try {
    modelState.value = 'loading'
    const models = await faceApi.models({ signal: controller.signal })
    applyFacts(models)                                                // 写 modelFacts + modelState
  } catch (error) {
    probeError.value = classifyProbeError(error)                      // 不覆盖 modelReason 的"上一次值"
    modelState.value = 'probe-failed'
  } finally {
    window.clearTimeout(timer)
    rechecking.value = false
  }
}
```

**F5 关键片段（四态渲染，颜色 + 文本双通道）**

```vue
<el-tag :type="tagType(item.status)" :data-status="item.status">
  {{ statusText(item.status) }}
</el-tag>
<span class="hint" v-if="item.hint">{{ item.hint }}</span>
```

```ts
const statusText = (s: ComponentStatus) =>
  ({ NORMAL: '正常', DEGRADED: '降级', MISSING: '缺失', UNKNOWN: '未知' } as const)[s]
```

### 2.5.4 脚本：安装路径与一致性

| # | 文件 | 类型 | 改动点 | AC | 必改性 | 复杂度 |
| --- | --- | --- | --- | --- | --- | --- |
| S1 | `scripts/fetch-face-models.ps1` | 改 | `param([string]$ModelDir)` 默认值改 `data/models/face`（`:4`）；若 `$env:APP_DATA_DIR` 存在且未显式传参 → `<APP_DATA_DIR>/models/face`；安装后新增：两个文件的**实际字节数**、sha256、"目标绝对路径"、"运行期读取路径（= 后端 model-dir 解析结果）"、"一致=true/false"；≤1024 B 时输出"文件不完整（疑似 LFS 指针）"并以非 0 退出；结束提示"需重启后端加载"（`:35-36` 已有） | AC-F4、AC-S7 | 必改 | 中 |
| S2 | `scripts/fetch-face-models.sh` | 改 | 位置参数默认改 `data/models/face`（`:3,6`）；`APP_DATA_DIR` 支持；输出字段与 `.ps1` **逐字一致**（target/bytes/sha256/runtime-dir/consistent/exit） | AC-F4 | 必改 | 中 |
| S3 | `scripts/lib/face-model-probe.ps1` | 新增（可选） | `Resolve-FaceModelDir`：`-ModelDir` > `APP_DATA_DIR/models/face` > `data/models/face`，返回绝对路径；供 `fetch-face-models` 与后续诊断脚本共用（与 `map-pack-probe.ps1` 同思路） | AC-F4 | 可选 | 低 |
| S4 | `scripts/verify/v-face-unavailable.mjs` | 新增 | 复用 v7 骨架（浏览器探测/登录/CDP）；对 `/api/v1/ai/models` 做会话内注入（404 / 403 / 500 / 超时 / 断网模拟）；断言 `.face-reason` 文本、按钮 `disabled` 属性、`data-reason` 值；证据 `screenshots/face-status/v-face-*.png/.json` | AC-F1~F7、F13/F14 | 必改 | 高 |
| S5 | `scripts/verify/v-system-components.mjs` | 新增 | 断言 7 组件 + 4 组工具包、四态文本、`checkedAt` 与快照说明、脱敏正则、刷新语义（Network 计数：进入 1 次/按钮 1 次/静置 60 s 0 次）、P95 采样（重复 20 次取 P95）、`storage_lastCheckedAt` 前后不变 | AC-S2~S11 | 必改 | 高 |
| S6 | `scripts/verify/lib/cdp.mjs` | 新增（建议） | 从 `v7-api-404.mjs:33-153` 抽取 `findBrowser/spawn/connect/evaluate/waitFor`，避免三份复制；v7 脚本改为引用（**不得**改变 v7 的断言与证据路径） | AC-X3 | 建议 | 中 |

**S1 关键片段**

```powershell
param(
  [string]$ModelDir = "",
  [switch]$Force
)
$root = Split-Path $PSScriptRoot -Parent
if (-not $ModelDir) {
  $ModelDir = if ($env:APP_DATA_DIR) { Join-Path $env:APP_DATA_DIR "models/face" } else { "data/models/face" }
}
$dir = if ([IO.Path]::IsPathRooted($ModelDir)) { $ModelDir } else { Join-Path $root $ModelDir }
# …下载后…
foreach ($file in @("yunet.onnx", "mobilefacenet.onnx")) {
  $p = Join-Path $dir $file
  $bytes = (Get-Item -LiteralPath $p).Length
  if ($bytes -le 1024) { Write-Host "FAIL $file bytes=$bytes（疑似 LFS 指针/截断）"; exit 1 }
  Write-Host ("file={0} bytes={1} sha256={2}" -f $file, $bytes, (Get-FileHash $p -Algorithm SHA256).Hash)
}
Write-Host "target=$dir"
Write-Host "runtime-dir=$dir"     # 后端 model-dir 的默认解析结果（cwd=仓库根）
Write-Host "consistent=true"
```

### 2.5.5 测试与文档

| # | 文件 | 类型 | 改动点 | AC | 必改性 | 复杂度 |
| --- | --- | --- | --- | --- | --- | --- |
| T1 | `server/src/test/java/com/cloudalbum/ai/face/FaceModelDiagnosticsTest.java` | 新增 | 6 组文件事实（目录缺失/文件缺失/300 B/不可读/正常/disabled）+ 引擎 READY/FAILED/NOT_ATTEMPTED 组合 → 断言 `reason` 与 `available` 的一致性约束 | AC-F8/F9 | 必改 | 中 |
| T2 | `server/src/test/java/com/cloudalbum/ai/face/FaceClusterIdempotencyTest.java` | 新增 | ① 同参数两次（不同 `taskId` 或 `existing=true`）；② `force=true` 必新 `taskId`；③ 键长 ≤96；④ 空数据 → `COM_002` | AC-F11/F12 | 必改 | 中 |
| T3 | `server/src/test/java/com/cloudalbum/system/SystemComponentsApiTest.java` | 新增 | OWNER 200 + 7/5 条目 + 四态文本 + `checkedAt`；EDITOR/VIEWER 403；响应正则不含敏感词；存储 `lastCheckedAt` 前后不变 | AC-S1/S2/S3/S4/S6/S8 | 必改 | 高 |
| T4 | `server/src/test/java/com/cloudalbum/system/PathMaskerTest.java` | 新增 | Windows/Unix 路径、用户名、连接串、异常文本的掩码结果 | AC-F9/S8 | 必改 | 低 |
| T5 | `server/src/test/java/com/cloudalbum/api/TreeAssetApiTest.java` | 保持 | `/ai/models` 既有断言（`:363-366`）**不修改**；`POST /ai:face-index` 仍 409（`:368-371`），确认契约收紧后回归通过 | AC-X2 | 必改（仅验证） | 低 |
| T6 | `doc/16-部署与运维手册.md` | 改（建议） | 新增"人脸模型安装位置 = `data/models/face`（dev）/ `${APP_DATA_DIR}/models/face`（prod）"、"组件状态面板怎么读"、"存储状态是快照" | AC-F4 | 建议 | 低 |
| T7 | `doc/07-技术架构设计.md` | 改（可选） | 补"模型可用 = 文件 + 引擎"、"聚类不依赖模型"两条设计约束 | 一致性 | 可选 | 低 |
| T8 | `scripts/verify/README.md` | 改 | 追加两个新脚本的前置条件、env 变量、证据路径、退出码（与 v7 一致 0/1/2/3） | AC-X3 | 建议 | 低 |
## 2.6 前端错误原因优先级唯一化与"重新检测 ≤3 s"

### 2.6.1 八类原因定义（单一事实源）

前端唯一常量源：`web/src/views/people/reasonPriority.ts`（或内联常量），**只允许追加**到末尾，禁止调整既有相对顺序（spec 9.4(3)）。

| 优先级 | reasonCode | 分类文案（DOM 必含关键词） | 判定依据（唯一、互斥） | 摘要模板 | 可执行指引 |
| --- | --- | --- | --- | --- | --- |
| 1 | `BACKEND_UNREACHABLE` | 无法连接后端服务 | 请求无响应 / `status === undefined` / `code === 'ECONNABORTED'` | 无法连接后端服务（8080），检测未完成 | 检查后端是否启动、前端代理与连接设置后点击"重新检测" |
| 2 | `API_MISSING` | 后端版本缺少人脸模块 | `status === 404 \|\| status === 405` | 后端版本缺少人脸模块（接口不存在） | 部署包含 `ai/face` 模块的版本；联系管理员 |
| 3 | `FORBIDDEN` | 无执行权限 | `status === 403` **或** 本地 `!auth.isEditor`（本地优先，避免多发 403） | 无执行权限（需编辑者及以上） | 联系 OWNER/ADMIN 授予 EDITOR 及以上角色 |
| 4 | `DISABLED` | 人脸功能已被禁用 | `reason === 'DISABLED'` | 人脸功能已被禁用 | 设置 `app.ai.face.enabled=true` 并重启后端；联系管理员 |
| 5 | `ENGINE_FAILED` | 模型已安装但引擎加载失败 | `reason === 'ENGINE_FAILED'`（文件就绪、引擎非 READY） | 模型已安装但引擎加载失败（无法推理） | 校验模型来源/版本，查看后端 `face engine init failed` 日志，重装后**重启后端** |
| 6 | `MODEL_CORRUPTED` | 模型文件不完整或损坏 | `reason ∈ {FILE_TOO_SMALL, UNREADABLE}` | 模型文件不完整或损坏：`<fileName>` | 删除 `<数据根>/models/face/<fileName>` 后重新执行安装脚本 |
| 7 | `MODEL_MISSING` | 人脸模型未安装 | `reason ∈ {DIR_MISSING, FILE_MISSING}` | 人脸模型未安装（目录：`<数据根>/models/face`） | `pwsh scripts/fetch-face-models.ps1`（期望 `yunet.onnx` 与 `mobilefacenet.onnx`，均 >1 KB） |
| 8 | `NO_LIBRARY` | 请先选择媒体库 | `currentLibraryId() === null` | 请先选择或创建媒体库 | 顶部下拉选择媒体库，或到"媒体库设置"创建 |

映射实现（避免"文案解析"）：

```ts
const MODEL_REASON_TO_UI: Record<ModelReason, ReasonCode | null> = {
  OK: null,
  DISABLED: 'DISABLED',
  DIR_MISSING: 'MODEL_MISSING',
  FILE_MISSING: 'MODEL_MISSING',
  FILE_TOO_SMALL: 'MODEL_CORRUPTED',
  UNREADABLE: 'MODEL_CORRUPTED',
  ENGINE_FAILED: 'ENGINE_FAILED'
}
```

### 2.6.2 唯一化算法（同一时刻仅一条）

```
candidates = []
if (probeFailed)                      candidates.push(BACKEND_UNREACHABLE | API_MISSING | FORBIDDEN | SERVER_ERROR→BACKEND_UNREACHABLE)
if (!auth.isEditor)                   candidates.push(FORBIDDEN)
if (modelReason)                      candidates.push(map(modelReason))
if (!currentLibraryId())              candidates.push(NO_LIBRARY)

primary = candidates.sort(by REASON_PRIORITY).at(0)     # 未命中 → 不渲染原因区
render(primary)                                        # 只渲染一条；其余候选不渲染
```

约束：
1. 同一时刻**只渲染一条**原因（AC-F14）；不提供"同时显示多条"的列表。
2. `auth.isEditor=false` 与"模型未安装"同时成立时，只显示 `FORBIDDEN`（AC-F13）。
3. `probe-failed` 时**不得**复用上一次的 `reason` 作为主原因（避免把网络错误误报为"未安装"，spec 7.2(3)）；上一次状态仅用于"检测详情"（可选显示，非原因区）。
4. 原因区 DOM 必须常驻可查询：`<section class="face-reason" data-reason="MODEL_MISSING">`，文本同时包含分类关键词与指引关键词（AC-F1 判据）。
5. 两个动作各自持有 `disabled`：`clusterDisabled` **不**引入模型条件（AC-F5）。

### 2.6.3 "重新检测" ≤3 s 的实现方式

| 环节 | 设计 | 时延预算 |
| --- | --- | --- |
| 点击即反馈 | 立即置 `rechecking=true` + `modelState='loading'`（按钮 loading、原因区显示"检测中"） | ≤50 ms（纯本地渲染） |
| 请求单飞 | `recheckPromise` 复用一个 in-flight Promise；连点不产生并发请求 | 0 |
| 请求硬超时 | `AbortController` + 2500 ms 定时 abort | ≤2500 ms |
| 后端耗时 | `/ai/models` 只读 `Files.size/isReadable` + 内存引擎状态；P95 ≤300 ms | 典型 <10 ms |
| 状态重算 | 请求返回后同步执行 `applyFacts()`，Vue `computed` 立即重算三个按钮/原因区 | ≤16 ms（一帧） |
| 不刷新整页 | 不调用 `router.go` / `location.reload`；不重新加载 people 列表 | — |
| 兜底 | 若 2500 ms 未返回 → `probe-failed(BACKEND_UNREACHABLE)` + 保留可操作按钮 | 总 ≤2600 ms < 3 s |

验收口径：修复环境（如把合格模型放到 `<repo>/data/models/face` 并重启后端）后点击"重新检测"，**≤3 s 内**按钮 `disabled` 由 `true` 变 `false`（AC-F7）。

## 2.7 验证设计（V1 起编号）

> 命名空间说明：本节编号在本特性内独立（`docs/features/face-cluster-and-system-status/`），与 `map-place-labels` 的 V1~V19 **不共享含义**；证据统一归档 `screenshots/face-status/`。
> 服务保护：默认不重启 8080/5173。仅 V4（`enabled=false`）需要重启后端，按"记录 PID → 只停 8080 → 采集 → 恢复 → 复核 `/ai/models` 与 `/map/packs`"执行。

### 2.7.1 原因类与交互类（AC-F1~F14）

| 编号 | 主题 | 构造方式（不改产品代码） | 通过判据 | 证据 |
| --- | --- | --- | --- | --- |
| **V1** | 模型未安装（C1） | 确保 `<repo>/data/models` 不存在（当前实况） | 原因区 `data-reason="MODEL_MISSING"`；文本含"人脸模型未安装"与"fetch-face-models"；"人物识别"`disabled=true`；"聚类"`disabled=false`（有库时） | 截图 + DOM JSON |
| **V2** | 模型文件损坏（C2） | 在 `<repo>/data/models/face/` 放入 300 B 的 `yunet.onnx` | `data-reason="MODEL_CORRUPTED"`；文本含具体文件名；指引含"删除后重新执行安装脚本" | 截图 + JSON |
| **V3** | 引擎加载失败（C3） | 放入 >1 KB 随机字节的 `yunet.onnx`（内容非 ONNX），重启 8080（记录 PID） | `/ai/models` 返回 `reason=ENGINE_FAILED`；原因区 `data-reason="ENGINE_FAILED"`；指引含"重启后端" | 接口 JSON + 截图 + PID 记录 |
| **V4** | 功能被关闭（C4） | 以 `--app.ai.face.enabled=false` 重启 8080（记录 PID） | `reason=DISABLED`；原因区显示"人脸功能已被禁用"；指引含配置键与重启说明 | 截图 + 启动命令 |
| **V5** | 权限不足（C5） | 用 VIEWER 账号登录 | 两个按钮均 `disabled=true`；`data-reason="FORBIDDEN"`；**不出现**"模型未安装" | 截图 ×2（VIEWER vs EDITOR） |
| **V6** | 接口不存在（C6） | CDP `Fetch.enable` 仅对 `/api/v1/ai/models` 注入 404 | `data-reason="API_MISSING"`；文本含"后端版本缺少人脸模块"；不出现"模型未安装" | 截图 + 断言 JSON |
| **V7** | 后端不可达/超时（C7） | CDP 对 `/api/v1/ai/models` 注入 `failRequest` 或延迟 >2500 ms | `data-reason="BACKEND_UNREACHABLE"`；显示"检测未完成"；其余页面功能不受影响 | 截图 + JSON |
| **V8** | 未选择媒体库（C8） | 清空媒体库选择（`libraryFilter=null` 且库列表为空/未选） | `data-reason="NO_LIBRARY"`；指引含"选择媒体库" | 截图 |
| **V9** | 原因优先级唯一（AC-F14） | 同时构造 `FORBIDDEN` + `MODEL_MISSING`（VIEWER + 无模型）；再构造 `API_MISSING` + `MODEL_MISSING` | 只显示高优先级一条；`.face-reason` 数量 = 1 | 截图 + DOM 计数 |
| **V10** | 聚类不依赖模型（AC-F5） | 模型缺失 + 库内存在已索引人脸（先在有模型时索引，再移除模型并重启） | "聚类"可点击；提交成功返回 202 与新 `taskId`；任务 `SUCCEEDED` | 截图 + 任务 JSON |
| **V11** | 聚类空数据语义（AC-F11） | 无模型 + 新建空库（无 face） | 返回 400 `CA-COM-002`"暂无可聚类人脸"；任务列表**不新增**成功但 0 结果的聚类任务 | 接口 JSON + 任务列表 |
| **V12** | 重复聚类可感知（AC-F12） | 同阈值连续两次（非 force）；随后确认并 force | 第一次 `existing=false`；第二次 `existing=true` 且 `taskId` 相同 + 前端出现确认框；确认后 `taskId` 不同 | 交互截图 + 两次响应 JSON |
| **V13** | 重新检测 ≤3 s（AC-F7） | 从"模型未安装"状态 → 放入合格模型并重启 → 点击"重新检测"并计时 | 按钮 `disabled` 在 ≤3 s 内变 false；页面未整页刷新（`performance.navigation.type` 不变） | 录屏/时间戳 JSON |
| **V14** | 接口能表达原因（AC-F8/F9） | 依次构造 V1/V2/V3/V4 | `available=false ⇒ reason≠OK`；`reason=OK ⇒ available=true`；响应无 `path` 字段；`fileName/dirAlias` 存在 | 6 组响应 JSON |

### 2.7.2 组件状态类（AC-S1~S13）

| 编号 | 主题 | 构造方式 | 通过判据 | 证据 |
| --- | --- | --- | --- | --- |
| **V15** | 7 组件 + 4 组工具包齐全（AC-S2/S3） | 默认环境进 tab | `components` 长度 = 7，id 与清单一致；`toolchain` = 5 条、按 `groupLabel` 归为 4 组，人脸组含 `yunet.onnx` 与 `mobilefacenet.onnx` | 截图 + DOM JSON |
| **V16** | 四态可构造（AC-S4/S5） | ① `font.glyph`：临时在 `web/public/fonts/Noto Sans Regular` 放 `0-255` 复制为 `256-511.pbf` 的 0 字节文件 → `DEGRADED`；② 全部移走 → `MISSING`；③ 恢复 → `NORMAL`；④ 用 `SystemComponentsApiTest` 注入探针异常 → `UNKNOWN` | 状态文本与颜色通道均变化；判定与 §2.4 表一致 | 4 组截图 + 断言 JSON |
| **V17** | 权限（AC-S1） | EDITOR 与 VIEWER 登录 | tab 不可见；直接请求接口 → 403 + `CA-COM-004` | 截图 + 接口状态码 |
| **V18** | 脱敏（AC-S8/F9） | 对 `/ai/models`、`/system/components` 响应全文正则扫描 | 不含 `[A-Za-z]:\\\\`、`\\\\Users\\\\`、`/home/`、`/Users/`、`password`、`token`、`secret`、`Authorization`、`configJson`、`lastError`、`smb://`、`sftp://`、`s3://` | 扫描脚本输出 |
| **V19** | 不主动探测存储 + P95（AC-S6） | 记录所有后端 `lastCheckedAt` → 调用接口 20 次 → 再比对 | `lastCheckedAt` 全部不变；`/system/components` P95 ≤2000 ms；`/ai/models` P95 ≤300 ms；单项 `durationMs` ≤500 ms | 时间戳对照 + 20 次耗时 JSON |
| **V20** | 刷新语义（AC-S9/S10） | 进 tab 1 次、点"重新检测"1 次、静置 60 s | Network 记录：进入 1 次、按钮 1 次、静置 0 次；页面显示 `checkedAt` 与"快照"说明 | Network 截图 + DOM JSON |
| **V21** | 单项失败不阻断（AC-S11） | `SystemComponentsApiTest` 让 `map.pack` 探针抛异常 | 该项 `UNKNOWN`，其余 6 项正常；HTTP 仍 200 | 单测输出 |
| **V22** | 存储"立即测试"（AC-S6 反向） | 在面板点击"立即测试" | 仅此时调用 `POST /storage/backends/{id}:test`；调用后该后端 `lastCheckedAt` 变化；状态接口本身仍不触发 | 截图 + 时间戳对照 |
| **V23** | 既有 5 tab 不回归（AC-S13） | 依次切换概览/任务/配置/审计/备份 | 均可加载；`/system/info` 与 `/system/metrics/summary` 字段集合不变 | 截图 + 接口 diff |

### 2.7.3 构建与横切

| 编号 | 主题 | 通过判据 |
| --- | --- | --- |
| **V24** | 后端回归（AC-X2） | `mvnw -f server/pom.xml test` 通过且用例数不低于基线；`TreeAssetApiTest` 的 `/ai/models` 与 `face-index` 断言不改即通过 |
| **V25** | 前端构建（AC-X2） | `npm --prefix web run build`（含 `vue-tsc --noEmit`）通过；无新增 `any` |
| **V26** | 服务保护（AC-X1） | 5173 PID 全程不变；8080 每次重启均有 PID 记录，恢复后 `/ai/models` 与 `/map/packs` 正常 |
| **V27** | 证据归档（AC-X3） | `screenshots/face-status/` 下截图与 JSON 齐全；正则扫描无凭据 |
| **V28** | 无新增运行时依赖（AC-X4） | `web/package.json` 与 `server/pom.xml` 依赖清单无新增（验证脚本零依赖） |

### 2.7.4 验证载体（复用 CDP，Q11=A）

| 载体 | 复用方式 | 约束 |
| --- | --- | --- |
| `scripts/verify/v7-api-404.mjs` | 复用其"浏览器探测 → `--remote-debugging-port=0` → 读 `DevToolsActivePort` → 登录页赋值提交 → `Runtime.evaluate` 轮询 → 截图 → finally 清理"骨架（`:33-274`） | **不得**修改 v7 的断言与证据路径 |
| `scripts/verify/lib/cdp.mjs`（建议新增） | 抽取 `findBrowser/spawnBrowser/connect/send/evaluate/waitFor/shutdown` | v7 改为引用后需复跑 V18 证明未回归 |
| 会话内注入 | `Fetch.enable` + 事件内 `pathname` 精确匹配 | 仅匹配目标 URL；`/auth/**`、静态资源一律放行 |
| 登录 | 页面上下文登录（refresh cookie），token 仅内存 | 凭据来自 `FACE_USER/FACE_PASSWORD` 环境变量，缺失即 `exit 3` |
| 超时模拟 | 对目标 URL `Fetch.fulfillRequest` 延迟 >2500 ms（或 `Fetch.failRequest`） | 用于 V7；不影响其他接口 |

## 2.8 风险与回滚

| 编号 | 风险 | 等级 | 缓解 | 回滚 |
| --- | --- | --- | --- | --- |
| R-1 | `/ai/models` 移除 `path` 影响未知调用方 | 中 | 已 grep 确认仅 `FaceController` 与前端两个消费点；测试只断言 `available` | 恢复 `path` 字段（继续返回脱敏值不兼容）或同时返回 `legacyPath`（不建议） |
| R-2 | `available` 语义收紧（加入引擎状态）导致"文件齐但引擎失败"从"可用"变"不可用" | 中 | 这是修正而非回归；文案写明原因与重启指引；V3 专项覆盖 | `FaceModelDiagnosticsService.ready()` 退回"文件级"，仅界面提示引擎失败（会重新引入"假可用"） |
| R-3 | 聚类预探测增加一次 DB 查询，可能与提交产生竞态（并发两次点击） | 低 | 预探测为只读；并发下最终仍由唯一索引兜底（`uk_task_idem`） | 移除预探测，回退到 Q6=C（仅提示，不保证） |
| R-4 | `force` 随机后缀破坏"同参数任务可聚合分析" | 低 | `payload.threshold/full` 保留；任务列表可按 payload 过滤（后续增强） | 忽略 `force` 字段即可恢复旧行为 |
| R-5 | 组件探测 I/O 放大（包目录大、字形分片多） | 中 | 包上限 16、分片上限 256、只读 127 B / 4 B；单项 500 ms 超时；整体 1800 ms | 关闭 `app.system.*` 探测项或将接口临时下线 |
| R-6 | 字形位置优先级选错（dev 读到 `target/classes` 旧产物） | 中 | 明确 `public` 优先、`classpath` 兜底；`detail.source` 暴露判定来源，V16 可复核 | 调整 `app.system.glyph-dir` 指向期望目录 |
| R-7 | 存储 `status` 为陈旧值被误读为实时 | 中 | 摘要与 `snapshotNote` 双重限定；V19 证明不主动探测 | 无（文案层修正） |
| R-8 | H2 内存库"正常"被误读为"数据已持久化" | 中 | 数据库摘要强制含"内存库/重启需重扫" | 无（文案层修正） |
| R-9 | pmtiles 前端包在 prod 判定为 `DEGRADED` 引起误解 | 低 | 摘要写明"随构建产物打包，版本不可见"，并给 hint | 将 prod 该条改为 `NORMAL`（需用户决策 D4） |
| R-10 | 新增 `app.system.*` 不在 `ConfigService` 白名单，运维无法从页面修改 | 低 | 明确"仅 yml/env 生效"，写入 doc/16 | 无需回滚（不可从页面改是预期） |
| R-11 | 原因区新增 DOM 影响既有页面布局/断言 | 低 | 独立 `.face-reason` 区块，不改 toolbar 结构；V24/V25 回归 | 删除原因区块（保留按钮逻辑） |
| R-12 | 验证脚本把凭据写入证据 | 高 | 凭据仅来自 env；证据 JSON 只记录断言与时间；V27 正则复核 | 删除受影响证据并重跑 |
| R-13 | 测试环境"是否装了模型"导致 `/ai/models` 断言不稳定 | 中 | B21 固定 `target/test-face-models`（不存在） | 移除 surefire 属性，改为测试内 `@TestPropertySource` 覆盖（等价） |

**回滚策略（四类独立）**

1. **组件面板**：删除 `GET /system/components` 映射 + 前端 tab 与面板文件；其余功能零影响（无数据变更）。
2. **`/ai/models` 契约**：恢复 `path` 字段（同时保留 `dirAlias`），前端回退到 `ModelInfo`；V14 不再通过，其余不受影响。
3. **聚类语义**：忽略 `force` 字段、移除空数据拦截 → 回到当前行为（`existing` 恒 false）。
4. **脚本默认值**：显式传 `-ModelDir server/data/models/face` 即恢复旧位置；不修改已下载文件。

## 2.9 开放问题（Q1~Q12 落地与需确认项）

### 2.9.1 spec Q1~Q12 的落地确认

| 编号 | 决策 | 本设计的落地 |
| --- | --- | --- |
| Q1 | A（新增 `/system/components`） | §2.2.2③；独立 DTO + 独立权限，不动 `/system/info` |
| Q2 | A（OWNER/ADMIN） | `@PreAuthorize` + 路由 `MANAGE_SYSTEM` 双保险 |
| Q3 | A（后端扫描字形） | `GlyphShardInspector`；**不采用**前端 HEAD 探测 |
| Q4 | A（CLI 文件存在 + 可执行位） | 不执行 `--version`（避免 58 MB 二进制进入请求链路） |
| Q5 | A + C（只读 status + 显式"立即测试"） | 状态接口仅 `group by status`；测试按钮走既有 `:test` |
| Q6 | B（前端确认后 `force=true`） | §2.1.3C；`existing` 字段驱动确认框 |
| Q7 | A（默认 `data/models/face` + 可覆盖） | S1/S2；附加支持 `APP_DATA_DIR` |
| Q8 | C（移除 `path`，改 `fileName` + `dirAlias`） | §2.2.2①；需确认 D1（不兼容变更） |
| Q9 | A（进入 tab + 手动） | F4/F5；无轮询 |
| Q10 | A（不做一键安装） | 仅给命令与路径，不新增安装接口 |
| Q11 | A（复用 `scripts/verify/*.mjs`） | S4/S5/S6；零新增依赖 |
| Q12 | A（不纳入发布门禁） | 组件状态不进入 `check-release-artifact` 与构建链 |

### 2.9.2 需用户决策项（与 spec 默认建议的偏差/补充）

| 编号 | 问题 | 备选 | 默认建议 | 影响面 |
| --- | --- | --- | --- | --- |
| **D1** | `/ai/models` 按 Q8=C **移除 `path`** 属不兼容变更（spec 7.5(1) 已标注） | A. 移除（本设计）B. 保留 `path` 但返回脱敏值 C. 新增 `displayPath` 且保留 `path` | **A**（当前消费点仅 2 处，泄露面最小） | V14、R-1、前端 `ModelInfo` 类型 |
| **D2** | 组件状态接口是否写审计 | A. 不写（只读、无副作用）B. 每次写"查看组件状态" C. 60 s/actor 节流写 | **A**（避免高频只读产生审计噪声；spec 7.3(4) 允许不写） | `AuditEvent`、审计表噪声 |
| **D3** | 工具包"4 类"的渲染口径 | A. 5 条目按 `groupLabel` 归为 4 组（本设计）B. 合并为 4 个条目（人脸模型合并为一条） | **A**（既满足"4 组"又满足"两个文件分别显示"） | AC-S3 判据、DOM 断言 |
| **D4** | pmtiles 前端包在 **prod/jar** 形态的判定 | A. `DEGRADED` + "随构建产物打包，版本不可见" B. `NORMAL`（视为已打包） C. `UNKNOWN` | **A**（信息量最大，不谎报 NORMAL） | `toolchain.pmtiles.web` 状态、R-9 |
| **D5** | 新增 `app.system.*` / `app.ai.face.*` 是否纳入 `ConfigService` 白名单（页面可改） | A. 不纳入（仅 yml/env）B. 纳入并支持页面修改 | **A**（改 CWD 相对路径与探测路径风险高；需重启才生效，页面改了会误导） | 配置页、运维文档 |
| **D6** | 测试期固定 `app.ai.face.model-dir`（B21） | A. surefire 固定 `target/test-face-models` B. 不改 pom，测试依赖开发机是否装模型 | **A**（消除环境依赖，与 F-MAP-01 的 `target/test-maps` 做法一致） | `pom.xml`、V24 稳定性 |
| **D7** | 字形探测位置优先级 | A. `app.system.glyph-dir` > `web/public/fonts` > classpath B. classpath 优先 | **A**（dev 实际读取源是 public；classpath 优先会读 `target/classes` 旧产物） | V16、R-6 |
| **D8** | 是否抽取 `scripts/verify/lib/cdp.mjs` 并让 v7 引用 | A. 抽取（三脚本共用）B. 各自复制（不动 v7） | **A**，但**必须**复跑 v7 证明断言与证据不变；若用户不愿改 v7，则退 B | S6、AC-X3 |
| **D9** | "已存在同参数结果"的判定是否允许**跨用户** | A. 允许（按 library+threshold+full，与幂等键一致）B. 仅同创建人 | **A**（与现有幂等键语义一致，避免同一库重复计算） | V12、任务归属展示 |
| **D10** | `face.model` 在"文件齐全但引擎 FAILED"时组件态取 `DEGRADED`（非 `MISSING`） | A. `DEGRADED`（本设计）B. `MISSING`（因为推理不可用） | **A**（spec 8.2.1 表明确"文件齐全但引擎未就绪 = 降级"） | AC-S5 断言 |