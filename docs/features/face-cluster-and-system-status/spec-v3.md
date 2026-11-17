---
feature_ids: [F-FACE-02]
related_features: [F-FACE-01, F-SYS-01, F-MAP-01]
topics: [face, ai-model, install, service-management, security, supply-chain, audit, observability]
doc_kind: spec-v3
created: 2026-11-17
baseline_spec: ./spec.md
baseline_design: ./design.md
baseline_tasks: ./tasks.md
baseline_tasks_v2: ./tasks-v2.md
baseline_verification: ./verification.md
inherits: [服务保护(8080/5173), 验收口径(非假通过), 配置基准(相对进程工作目录), 脱敏与证据不外泄凭据]
---

# F-FACE-02 增量需求规格 v3：人脸模型安装/修复 + 人脸服务受控管理

> Status: spec-v3（**增量需求规格**，不替换 `spec.md` / `design.md` / `tasks.md` / `tasks-v2.md`）
> 本文件只描述"要什么、怎么判成功"，**不含实现方案、不改任何业务代码**。
> 基线：`spec.md`（F-FACE-01 / F-SYS-01）的 AC-F1~F14、AC-S1~S13、AC-X1~X4 **全部保留且不得回归**；本版新增 `F-FACE-02` 与 AC-FI/FM/FP/FL/FX 编号空间（见 §0.3）。
> 继承：`../map-place-labels/spec-v2.md` 的服务保护、非假通过验收口径、配置基准=进程工作目录、证据脱敏。

---

## 0. 摘要与修订声明

### 0.1 摘要

| 项 | 内容 |
| --- | --- |
| 需求性质 | 1 个**新增运维能力**（在线安装/修复人脸模型）+ 1 个**受控服务管理**（重载引擎、查看引擎状态）+ 1 个**页面联动**（人物页 → 系统设置） |
| 影响页面 | `/settings/system`（组件与工具包 tab）、`/people`（原因区） |
| 是否新增接口 | 是：安装任务提交、服务管理（重载）、可选的引擎状态读取（见 Q11） |
| 是否改 HTTP 契约 | 是（仅**追加**）：`/ai/models` 追加引擎状态字段（向后兼容）；既有字段 `kind/version/available/reason/fileName/dirAlias/bytes/license` **不变** |
| 是否改数据模型 | 否（不新增表、不新增迁移；安装任务复用既有任务表，H2 内存，重启即丢失但文件保留） |
| 是否新增运行时依赖 | 否（下载复用 JDK `HttpClient` 范式，见 E14；哈希复用 JDK `MessageDigest`） |
| 是否可回滚 | 是：接口可下线、按钮可隐藏、已装模型文件可按"移走-移回"复原（无数据变更） |

### 0.2 对既有决策的**修订**（必须显式记录，避免与 v1 打架）

| 编号 | 既有决策 | 本版修订 | 理由 |
| --- | --- | --- | --- |
| **Q10（v1 spec §13）** | A：不做一键安装，只给命令 | **改为 B：提供受控安装入口（服务端来源白名单 + 锚点校验 + 任务式下载）** | 用户明确要求"在组件与工具包中提供安装及服务管理"；且历史缺陷 E17（脚本默认目录 ≠ 后端读取目录）会让"用户执行命令后仍不可用"，纯命令模式的失败率过高 |
| **Q2（v1 spec §13）** | A：组件状态接口 OWNER/ADMIN | **保持不变**；新增的安装/重载同样 OWNER/ADMIN | 安装与重载是写操作，风险高于只读体检 |
| **F-FACE-01 R-F5** | "引擎失败后只能重启进程" | **本版提供进程内重载（不重启进程）**；重启后端仍作为重载失败后的兜底 | 用户明确要求"重新加载模型/重启人脸引擎"且"不重启进程" |
| **Q5（v1 spec §13）** | A+C：只读 status + 显式"立即测试" | 保持；本版不改变存储语义 | 与本需求无关 |
| **v1 AC-F3 / V3** | 引擎失败指引含"重启后端" | **本版指引必须同时包含"可先在系统设置重载"与"重启后端"（兜底）两个动作** | 为保证既有 V3 断言（含"重启后端"）不回归（见 AC-FX1） |

### 0.3 编号空间（防止与既有 AC/V 冲突）

| 空间 | 取值 | 说明 |
| --- | --- | --- |
| AC | `AC-FI1..FI16`（安装）、`AC-FM1..FM9`（服务管理）、`AC-FP1..FP7`（权限安全）、`AC-FL1..FL5`（联动）、`AC-FX1..FX7`（兼容/不回归） | 既有 `AC-F1..F14`/`AC-S1..S13`/`AC-X1..X4` 不复用、不改写 |
| 验证 | `V29..V48` | 既有 `V1..V28` 编号与含义不变；`V1/V2/V3/V4/V6/V7` 为本版**必须不回归**的既有已通过项 |
| 证据目录 | `screenshots/face-status/`（沿用） | 新增文件统一前缀 `v3x-`（如 `v3x-install.png`），不得覆盖既有证据文件 |

---

## 1. Why

### 1.1 缺口一：系统设置只能"说哪里坏了"，不能"修"

`/settings/system` 的"组件与工具包"tab 已能识别 `face.model` 为 `MISSING/DEGRADED`，但**唯一给出的动作是一行命令**（E5：`SystemComponentsService.faceModel()` 的 `hint` 固定为 `pwsh scripts/fetch-face-models.ps1`）。而实测该脚本（E12）存在四个问题：

1. **无任何内容校验**：`Invoke-WebRequest` 直接 `-OutFile` 落盘，不校验 Content-Type、不校验 ONNX 结构、不计算/比对锚点哈希 → 代理返回 HTML、LFS 指针、截断文件都会被当作"下载成功"。
2. **无原子性**：直接写目标文件；网络中断会留下半截文件；且随后"≤1024 B 才判失败"（E13）无法识别"1.5 KB 的坏文件"。
3. **来源是 `main` 分支的易变地址**（E12 第 40/46 行）→ 同 URL 内容可漂移，供应链不可复现。
4. **必须让用户离开页面去执行命令**，且历史上正是"脚本写入目录 ≠ 后端读取目录"导致"装完仍不可用"（E12 与 v1 E17）。

因此，"只给命令"无法闭环"用户看到缺失 → 用户真正装好 → 面板变正常"这条链路。

### 1.2 缺口二：服务无受控管理面，恢复只能靠重启进程

现状（E6/E7）：`OnnxFaceEngine.init()` 只在 `@PostConstruct` 执行一次；失败后无任何重建入口；`FaceEngineStatus` 虽有 `READY/FAILED`（E8），但**失败分类 `failureCategory` 从不对外暴露**，用户只能去翻后端日志。结果是：

1. 任何一个引擎抖动都要**重启整个后端**，连带中断扫描、缩略图、上传、地图等无关能力（v1 R-F5 已记录）。
2. "重启引擎"与"重启整机"没有边界，容易误操作。
3. 排障无法回答"上一次加载是什么时候失败的、失败属于哪一类"。

### 1.3 缺口三：安装路径本身是新的攻击面

一旦把"安装"放进 Web 请求链路，就会引入三类风险，必须在需求阶段前置约束（不能留给实现"顺手处理"）：

1. **SSRF / 任意地址下载**：既有地图在线安装接口接受**客户端传入 URL**（E14：`GeoController` `installPack` 直接取 `request.url()`），若照搬到人脸模型，用户可让后端访问内网地址。
2. **内容伪装**：返回 200 + `text/html` 的 SPA fallback / 错误页被当成分片或模型（F-MAP-01 E9 已实测该形态，属**已发生过的假成功**）。
3. **敏感信息回显**：一旦未来改用带签名的镜像地址（预签名 query 参数），把 URL 原样回显即等于泄露凭据。

### 1.4 缺口四：人物页与系统设置之间没有通路

人物页原因区（E9/E10）只渲染"标题 + 摘要 + 一行命令"，`PeopleActionReason.vue` **没有任何操作插槽**，系统设置也无法被"定位到指定 tab"。用户被要求"去系统设置看看"，但既没有按钮，也没有落点。

---

## 2. What

### 2.1 安装 / 修复（F-FACE-02 · 安装侧）

1. 当 `face.model` 为 `MISSING` 或 `DEGRADED` 时，"组件与工具包"面板必须提供**可见、可点击**的"安装/修复人脸模型"操作（不能只给命令行）。
2. 点击后必须由**后端**执行安装（前端不直接下载），并以**异步任务**形式反馈进度与结果；页面不得因安装阻塞。
3. **是否联网下载：是**。体量约 13 MB（YuNet 约 0.2 MB + buffalo_sc 权重包约 13 MB），安装前必须明确告知体积、需联网、许可限制（YuNet 为 MIT；buffalo_sc 权重为**非商业研究用途**，不得再分发）。
4. **来源必须服务端固定**：客户端**不得**指定 URL；只允许服务端内置的官方地址白名单 + **sha256 锚点**；必须拒绝 HTML 响应与结构不合法的文件。
5. 进度与结果必须可见：下载进度、当前阶段（下载 / 校验 / 写入 / 重载）、失败分类（可枚举）、耗时。
6. 幂等：重复点击不得产生第二个并发安装；已安装且可用时"安装"变为"重装"并需二次确认。
7. 失败必须可解释且**可回滚**：不覆盖既有合法文件；中断/取消不留临时文件；已成功的单个文件可保留（见 Q6）。
8. 安装完成后**自动重载引擎（不重启进程）**，并明确报告重载结果；重载失败时给出"重启后端"的兜底指引。
9. 安装目录必须等于后端 `app.ai.face.model-dir` 的解析结果（默认 `<进程工作目录>/data/models/face`），前端不得拼接路径。

### 2.2 服务管理（F-FACE-02 · 管理侧）

1. 提供"重新加载模型 / 重启人脸引擎"的受控操作（OWNER/ADMIN），**不重启进程、不影响其他服务**。
2. 必须能查看：引擎状态（`NOT_ATTEMPTED / READY / FAILED / RELOADING`）、**最近失败分类**、最近尝试/成功时间、最近一次重载结果。
3. 重载期间必须互斥：不得并发重载、不得并发安装、不得让人脸索引任务读到半初始化引擎（见 AC-FM3/FM5）。
4. **明确不做运行时"关闭/启用人脸功能"开关**（默认决策 Q2=A）：`enabled` 为启动期配置，运行期改动会让已索引数据、任务提交与按钮可用性语义混乱；`DISABLED` 时只给"配置键 + 重启生效"指引。
5. **禁止提供"重启整个后端"的接口或页面按钮**（明确写为禁止项）。

### 2.3 权限与安全

1. 所有安装/重载/查看引擎管理信息的操作仅 `OWNER/ADMIN`（与 `MANAGE_SYSTEM` 一致）。
2. 写操作必须审计：提交、结果（含失败分类）；审计记录不得含 URL、绝对路径、token、异常原文。
3. 接口与页面不得返回：绝对路径、完整下载 URL（含任何查询串）、token、密钥、异常原文、`configJson`。
4. 安装来源必须校验：固定官方地址 + sha256 锚点 + 拒绝 HTML + 结构可加载；网络失败必须可回滚（无残留、无覆盖）。

### 2.4 与既有原因区联动

1. 人物页原因区在 `MODEL_MISSING / MODEL_CORRUPTED / ENGINE_FAILED` 时，对 OWNER/ADMIN 提供"前往系统设置"按钮，直达"组件与工具包"tab 并定位到 `face.model`。
2. EDITOR（无 `MANAGE_SYSTEM`）不得看到该按钮，改为"联系管理员处理"文案（不得给出无法访问的入口）。
3. 联动不得破坏既有原因区的 DOM 契约（`.face-reason` 数量仍为 1、`data-reason` 取值不变）。

### 2.5 明确不做（职责边界）

1. 不把模型文件纳入仓库、`web/dist` 或发布物（沿用 v1 Q4/AC-X4；`data/` 已在 `.gitignore`，见 E19）。
2. 不提供客户端自定义下载地址、不提供"上传任意 ONNX 文件"入口（本版只做官方白名单安装）。
3. 不提供运行时启停人脸功能（见 2.2.4）。
4. 不提供重启整个后端的接口/按钮。
5. 不改人脸算法、阈值语义、`person/face` 数据模型、既有任务幂等语义。
6. 不改 `/ai/models`、`/ai:face-index`、`/ai:face-cluster` 的既有字段与成功响应；只允许追加。
7. 不新增 Prometheus 指标、不做定时巡检与告警。
8. 不在本版修复 v1 已登记的未通过项（V5/V8/V10~V13/V17/V21/V22 等），但本版新增能力**不得使其更难执行**。

---

## 3. 现状证据（代码实际路径为准，2026-11-17 只读核对）

| 编号 | 位置 | 实测结论 |
| --- | --- | --- |
| **E1** | `web/src/views/settings/SystemComponentsPanel.vue:57` | 面板仅有"重新检测"按钮；**无任何安装/修复/重载按钮** |
| **E2** | `web/src/views/settings/SystemComponentsPanel.vue:63-88` | 组件行只有 `name / 状态标签 / summary / hint`；`hint` 为纯文本（`<p class="component-hint">`），不可复制成操作、无按钮；行上有 `data-status` 但**无 `data-component-id`** |
| **E3** | `web/src/views/settings/SystemComponentsPanel.vue:40-45` | 仅区分"404 → 状态接口不可用"，无"安装中/重载中"等过程态 |
| **E4** | `server/src/main/java/com/cloudalbum/system/diagnostics/SystemComponentsService.java:156-184` | `faceModel()` 只组装四态 + `reason/dirAlias/yunetOk/embedOk/engine`；**不发起安装、不触发重载** |
| **E5** | `SystemComponentsService.java:181-183` | `face.model` 非 NORMAL 时 `hint` 固定为 `执行 pwsh scripts/fetch-face-models.ps1，目标 <数据根>/models/face；安装后需重启后端` —— **只有命令，无结构化动作** |
| **E6** | `server/src/main/java/com/cloudalbum/ai/face/OnnxFaceEngine.java:46-65` | `init()` 由 `@PostConstruct` 调用一次；**无 `reload()`/重建入口**；失败只 `markFailed` + `log.warn` |
| **E7** | `OnnxFaceEngine.java:67-69`、`:288-301` | `available()` 依赖 `detectSession/embedSession`；`closeQuietly()` 为 `private`，**外部无法释放会话** |
| **E8** | `server/src/main/java/com/cloudalbum/ai/face/FaceEngineStatus.java:14-16,25-35,45-57` | 只有 `EngineState{NOT_ATTEMPTED,READY,FAILED}` + `failureCategory`（4 类中文字符串）；**无时间戳、无 RELOADING 态、无对外读取接口** |
| **E9** | `web/src/views/people/PeopleActionReason.vue:13-25` | 原因区为 `el-alert`，`props` 仅文本；**无插槽/无操作按钮** |
| **E10** | `web/src/views/people/PeopleView.vue:340-347` | 原因区仅在 `v-if="indexReasonText && primaryReason"` 时渲染，未传任何操作 |
| **E11** | `web/src/views/people/reasonPriority.ts:72-83` | `MODEL_CORRUPTED`/`MODEL_MISSING` 的 `hint` 只有命令行；`ENGINE_FAILED` 的 `hint` 为"修复后重启后端" |
| **E12** | `scripts/fetch-face-models.ps1:38-54` | 直接 `Invoke-WebRequest -OutFile` 落盘；**无 Content-Type 校验、无锚点/哈希校验、无原子写**；两个来源均为 `main` 分支易变地址（`:40`、`:46`） |
| **E13** | `scripts/fetch-face-models.ps1:61-72` | 仅在落盘后按 `bytes <= 1024` 判"文件不完整"；无结构校验；`:80` 提示"restart backend to load them" |
| **E14** | `server/src/main/java/com/cloudalbum/geo/service/MapPackTaskHandler.java:36-89` | **既有可复用范式**：流式下载 + `content-length` 进度 + `context.isCancelled()` 取消 + 头校验 + 可选 sha256 + `ATOMIC_MOVE` + `finally` 删临时文件 |
| **E15** | `server/src/main/java/com/cloudalbum/geo/api/GeoController.java:71-84` + `MapPackService.java:140-156` | 既有在线安装接口 `POST /api/v1/map/packs:install`（OWNER/ADMIN），但 **URL 由客户端传入**；且 `installOnline()` **未发布审计事件** |
| **E16** | `server/src/main/java/com/cloudalbum/common/task/TaskType.java:3-17` | 已有 `MAP_PACK_INSTALL`，**无 `FACE_MODEL_INSTALL`** |
| **E17** | `server/src/main/java/com/cloudalbum/system/task/InMemoryTaskEngine.java:54-65` + `common/task/TaskHandler.java` | 任务处理器按 Spring Bean 自动注册；任务具备 `progress/totalUnits/doneUnits/attempt/lastError`（`system/api/TaskDto.java`），并可取消/重试（`TaskController`） |
| **E18** | `server/src/main/java/com/cloudalbum/ai/face/FaceController.java:44-47` | `GET /ai/models` **无角色限制**（仅登录）；安装/重载端点**不存在** |
| **E19** | `server/src/main/resources/application.yml:66-71` + `.gitignore:18-19` | `app.ai.face.enabled=true`、`model-dir=./data/models/face` 已存在；`data/`、`server/data/` 已被忽略（模型不入库） |
| **E20** | `server/src/main/java/com/cloudalbum/ai/face/ModelRegistry.java:56-63,77-81` | `enabled` 为 `final`（构造注入）；`available()`=enabled && 两文件 OK；**运行期不可切换** |
| **E21** | `server/src/main/java/com/cloudalbum/ai/face/FaceService.java:44-50` | 模型不可用时 `index()` 抛 `COM_006`(409)，文案含"安装后需重启后端" |
| **E22** | `server/src/main/java/com/cloudalbum/system/api/SystemController.java:42-46` + `common/config/SecurityConfig.java:63-64` | 组件状态仅 OWNER/ADMIN；其余接口仅要求认证；403 统一 `CA-COM-004` |
| **E23** | `server/src/main/java/com/cloudalbum/common/event/AuditEvent.java:11-12` + `system/service/AuditService.java:24-41` | 审计为**异步 best-effort**，支持 `detail`（`Map<String,Object>`），失败仅记日志不阻断 |
| **E24** | `web/src/views/settings/SystemSettingsView.vue:18,224-228,367-369` | `activeTab` 固定初始 `'overview'`；`onTabChange` 未含 `components`；tab 存在但**不支持 `?tab=` 定位** |
| **E25** | `server/src/main/java/com/cloudalbum/acc/domain/Permission.java:8-13` | `MANAGE_SYSTEM` 仅 OWNER/ADMIN；EDITOR 不含 |
| **E26** | 文件系统实测 | `<repo>/data/models` **不存在** → 当前 `reason=DIR_MISSING`，是安装入口的天然可复现场景 |
| **E27** | `scripts/verify/*.mjs`（沿用 v1 V1/V2/V3/V4/V6/V7） | 已通过项依赖 `.face-reason` 数量=1、`data-reason` 取值、按钮 `disabled`；新增按钮不得改变这些断言 |

> 结论：本需求不是"从零造能力"，而是**把已有的只读诊断（E4/E5）接到可执行的受控动作（E14 范式）上**，并补齐现实缺失的三块：安装（E12 无校验、无按钮）、重载（E6/E7 无入口）、可观测（E8 无出口）。

---

## 4. 组件定位

### 4.1 核心职责
本组件负责把"人脸模型缺失/损坏/引擎失败"从**只能查看原因**升级为**可在系统设置内受控修复与恢复**（安装、校验、重载、状态追踪），且不重启进程、不影响其他服务。

### 4.2 核心输入

| 输入 | 来源 | 内容概要 |
| --- | --- | --- |
| 安装/重载指令 | OWNER/ADMIN 在"组件与工具包"的操作 | 动作类型（安装/重装/重载）、许可确认 |
| 服务端安装来源配置 | 运行配置（`app.ai.face.install.*`，新增） | 官方地址标识、sha256 锚点、超时/并发上限 |
| 模型文件事实 | 宿主机文件系统 | 两文件存在性/大小/可读性/哈希 |
| 引擎运行态 | 后端进程 | `state`、`failureCategory`、最近尝试/成功时间 |
| 任务执行上下文 | 任务引擎 | `progress/done/total`、取消标志、日志行 |
| 当前用户角色 | 登录态 | OWNER/ADMIN/EDITOR/VIEWER/GUEST |
| 人物页原因 | 前端探针（`/ai/models`） | 原因分类（用于决定是否展示"前往系统设置"） |

### 4.3 核心输出

| 输出 | 目标 | 内容概要 |
| --- | --- | --- |
| 安装任务句柄 | 发起安装的页面 | `taskId` + 初始状态 + 是否命中既有任务（幂等） |
| 安装/重载进度与结果 | 组件面板 | 百分比或已下载字节、阶段、成功/失败分类、耗时 |
| 引擎状态视图 | 组件面板 + 模型接口 | `engineState`、`failureCategory`、`lastAttemptAt/lastSucceededAt`、最近重载结果 |
| 审计事件 | 审计日志 | 提交/结果/重载，含结果分类，不含 URL/路径/凭据 |
| 联动入口 | 人物页原因区 | "前往系统设置"按钮（仅 OWNER/ADMIN） |
| 结构化日志 | 后端日志 | 仅分类与耗时，不含绝对路径/URL/异常原文 |

### 4.4 职责边界（不做什么）

1. 不负责"通用包管理"：只管理人脸所需的**两个**模型文件，不引入插件机制。
2. 不负责运行时启停人脸功能（见 2.2.4）。
3. 不负责重启后端进程。
4. 不改变人脸可用性判定口径（`available = 文件 OK && 引擎 READY`，沿用 v1 `FaceModelDiagnosticsService`）。
5. 不把模型文件置入版本库或发布物。
6. 不改变 `/ai:face-index`、`/ai:face-cluster` 的既有权限（EDITOR 及以上）。
7. 不新增数据库表、不做数据迁移。

---

## 5. 领域术语

**安装锚点（Install Anchor）**
: 服务端为"允许安装的两个模型文件"预先锁定的 sha256 值；只有内容哈希等于锚点才允许落到目标路径。

**来源白名单（Source Allowlist）**
: 服务端内置的、唯一允许的下载来源标识（官方地址），客户端**不可**指定或覆盖；缺省情况下不可通过请求参数改变。

**受控安装（Controlled Install）**
: 由服务端发起、带来源白名单与锚点校验、以异步任务执行、可取消、原子落盘、失败不覆盖既有文件的人脸模型安装方式。

**安装会话（Install Session）**
: 一次安装任务从提交到结束的全过程；同一时刻全系统只允许一个安装会话（同一幂等键）。

**部分安装（Partial Install）**
: 两个模型文件中仅一个成功落盘的状态；此时模型仍不可用（需要两个文件都 OK），但已成功文件可在下一次安装中复用（不重复下载）。

**引擎重载（Engine Reload）**
: 在**不重启进程**的前提下释放旧 ONNX 会话并重新加载模型；成功后引擎为 `READY`，失败时不得把原本可用的引擎降级（见 Q8）。

**重载中（Reloading）**
: 引擎正在释放/重建会话的中间态；此间不得接受人脸索引任务，也不得并发发起第二次重载或安装。

**安装后自动重载（Post-install Reload）**
: 安装任务在写入完成后自动触发一次引擎重载，并把重载结果作为安装结果的一部分对外报告。

**失败分类（Failure Category）**
: 安装或重载失败的可枚举根因，必须能映射到唯一分类与一条用户可理解的中文文案；**禁止**透传原始异常消息。

**敏感 URL 片段**
: 下载地址中的查询串、签名参数（如 `X-Amz-*`、`token`、`sig`）、内网主机名等；任何响应与日志都不得回显。

---

## 6. 角色与边界

### 6.1 核心角色

- **OWNER/ADMIN**：可安装/修复模型、重载引擎、查看引擎状态；对许可条款负责。
- **EDITOR**：可在人物页使用人物识别/聚类；**看不到**安装入口，原因区只显示"联系管理员"。
- **VIEWER/GUEST**：只读；不参与本需求任何动作。
- **运维/开发者**：通过面板与日志确认"是否装对位置、是否加载成功、失败属于哪一类"。

### 6.2 外部系统

- **后端服务（:8080）**：承载安装任务、重载、状态接口。
- **任务引擎（进程内）**：执行安装任务、上报进度、支持取消/重试。
- **宿主机文件系统**：`<数据根>/models/face` 目标目录与临时文件。
- **模型官方来源（外网）**：仅在安装任务内访问；不可由客户端指定。
- **ONNX Runtime**：会话释放与重建。
- **审计存储（H2 内存）**：记录写操作（best-effort）。
- **前端 dev server（:5173）**：页面与 HMR；**本需求全程不得重启**。

### 6.3 交互上下文

```plantuml
@startuml
skinparam componentStyle rectangle
left to right direction

actor "OWNER/ADMIN" as Admin
actor "EDITOR" as Editor
component "系统设置 /settings/system\n组件与工具包" as Panel
component "人物页 /people\n原因区" as People
component "后端 :8080\n安装任务 · 重载 · 状态" as BE
component "任务引擎(进程内)\n进度/取消/日志" as Task
component "宿主机文件系统\n<数据根>/models/face" as FS
component "官方模型来源\n(仅服务端白名单)" as Src
component "ONNX Runtime" as ORT
component "审计(异步)" as Audit

Admin --> Panel : 安装/重装 · 重载 · 重新检测
Editor --> People : 人物识别 / 聚类（不变）
Editor --> People : 看到“联系管理员”（无跳转）
People --> Admin : 原因区“前往系统设置”按钮
People --> BE : GET /ai/models（不变）
Panel --> BE : 安装/重载/状态（仅 OWNER/ADMIN）
BE --> Task : 提交安装任务 / 读取进度
BE --> Src : 白名单地址下载（锚点校验）
BE --> FS : 原子写入 / 读取文件事实
BE --> ORT : 释放并重建会话（不重启进程）
BE --> Audit : 提交/结果事件（脱敏）
@enduml
```

---

## 7. DFX 约束

### 7.1 性能

1. 安装任务提交接口响应 ≤ 500 ms（P95），不得在请求线程内下载。
2. 重载接口响应 ≤ 500 ms（P95），重载本身异步执行并可通过状态轮询观察（或同步等待但总时长 ≤ 30 s，见 Q7）。
3. 组件面板状态接口 `/system/components` 的既有 P95 ≤ 2 s **不得因新增字段而劣化**。
4. 安装过程中不得让 `/ai/models` P95 超过 300 ms（沿续 v1 DFX）。
5. 进度上报频率 ≤ 1 次/500 ms（避免任务表写放大）。

### 7.2 可靠性

1. 安装必须幂等：同一时刻最多 1 个安装会话；重复点击返回同一 `taskId` 并标记"已在进行中"。
2. 落盘必须原子：任何失败/取消/超时都不得留下可被误判为"已安装"的文件（临时文件必须清理）。
3. 安装失败不得改变既有可用的模型状态（`READY` 不得被安装失败打成 `MISSING`）。
4. 重载失败不得使原本 `READY` 的引擎变为不可用（必须先成功加载新会话再切换，或失败时保留旧会话；见 Q8）。
5. 引擎重载与安装必须互斥（不能一边替换文件一边加载）。
6. 单项失败隔离：安装失败不得影响组件面板其他 6 项、不得影响人物页的其他原因判定。
7. 任务记录为内存态：进程重启后任务记录可丢失，但**文件与引擎状态必须自洽**（重启后以文件+引擎为准，不依赖任务记录）。
8. 取消语义：取消后 ≤ 5 s 内停止下载并清理临时文件；任务状态为 `CANCELLED`。

### 7.3 安全性

1. 安装/重载/管理信息仅 OWNER/ADMIN；其他角色 403 + `CA-COM-004`。
2. 客户端不得指定下载地址；携带 URL/镜像参数的请求必须被拒绝（400 `CA-COM-002`）。
3. 必须校验：来源标识 ∈ 白名单、HTTP 200、Content-Type 非 `text/html`、首字节非 `0x3C`、长度 > 1 KB、sha256 == 锚点；任一失败则拒绝落盘。
4. 接口/页面/日志/审计/证据**不得**出现：绝对路径（含盘符与用户名）、完整下载 URL（含任何查询串）、token、密钥、`configJson`、异常原文。
5. 写操作必须审计（提交 + 结果）；审计失败不得阻断主流程（沿用 E23 异步语义）。
6. 安装目录必须落在 `app.ai.face.model-dir` 解析结果内；**禁止**写入 `web/` 目录（避免触发 5173 文件监听与 HMR/EBUSY）。
7. 不得因安装/重载而降低既有安全约束（CSP、鉴权、403 语义不变）。

### 7.4 可维护性

1. 失败分类必须**单一事实源**：安装与重载共用同一枚举，新增只能追加。
2. 引擎状态字段名稳定：`engineState / failureCategory / lastAttemptAt / lastSucceededAt / lastReloadResult`。
3. 安装来源与锚点必须来自配置/常量，不得散落在脚本、前端文案与后端代码三处各写一套。
4. 安装指引中的目录必须来自 `dirAlias`（`<数据根>/models/face`），禁止硬编码第二套路径。
5. 面板操作的 DOM 契约稳定：`data-component-id="face.model"`、`data-action="install-face-model"`、`data-action="reload-face-engine"`（供自动化断言）。

### 7.5 兼容性

1. `/ai/models` 既有字段不变；新增字段必须可缺省（前端按可选字段容错）。
2. `/ai:face-index`、`/ai:face-cluster` 请求/成功响应不变。
3. `/system/components` 组件数（7）与工具包条目数（5，归 4 组）**不变**；四态枚举**不新增第五态**（安装/重载过程态只在操作区表达）。
4. 不新增运行时依赖；后端测试与前端 `npm run build`（含 `vue-tsc --noEmit`）必须通过。
5. 脚本模式（`fetch-face-models.ps1/.sh`）必须保留可用，且与服务端安装口径一致（锚点、目录、失败分类不冲突）。
6. dev（Vite + `<repo>/data`）与 prod（`APP_DATA_DIR`）两种形态都必须能安装与重载。

---

## 8. 核心能力

## 8.1 人脸模型安装 / 修复（F-FACE-02-A）

### 8.1.1 业务规则

1. **入口可见性**：`face.model` 为 `MISSING` 或 `DEGRADED` 时，面板该行必须出现"安装/修复人脸模型"主操作；为 `NORMAL` 时出现"重装"次级操作；为 `UNKNOWN` 时**只**出现"重新检测"，不得出现安装。
   a. 验收条件：三种状态分别构造 → 按钮存在性与文案与规则一致。
2. **动作语义**：点击"安装/修复"= 提交服务端安装任务；**不得**由前端直接访问外网、不得在前端拼装下载地址。
   a. 验收条件：点击后产生一次安装任务提交请求；Network 中不存在前端对模型来源的直连请求。
3. **安装前告知**：必须展示体积（约 13 MB）、需联网、许可限制（非商业研究用途、不得再分发），并要求显式确认；未确认时按钮不可用。
   a. 验收条件：未勾选确认点击 → 无任务提交；勾选后可提交；文案包含"约 13 MB"与"非商业研究"关键词。
4. **来源与锚点强校验**：只允许服务端白名单来源 + sha256 锚点；拒绝 HTML、拒绝过小文件、拒绝哈希不匹配。
   a. 验收条件：以代理返回 HTML、返回 300 B 文件、返回哈希不匹配文件三种方式构造 → 均失败、目标目录不新增文件、失败分类分别为 `HTML_RESPONSE / SIZE_INVALID / CHECKSUM_MISMATCH`。
5. **客户端不得指定来源**：请求中若包含 URL/镜像地址字段 → 400 拒绝；服务端不接受覆盖白名单的参数。
   a. 验收条件：构造带 `url` 的请求 → 400 `CA-COM-002`，且不产生下载。
6. **原子写入与幂等**：每个文件先写临时文件、校验通过后原子替换；已存在且合法的文件默认跳过（不重复下载）。
   a. 验收条件：目标目录已有合法文件 → 任务报告 `skipped` 且不重写（文件 mtime 不变）。
7. **重复点击 / 并发**：同一时刻仅 1 个安装任务；重复点击返回同一 `taskId` 并提示"安装进行中"。
   a. 验收条件：连续两次点击（间隔 < 1 s）→ 第二次响应 `existing=true` 且 `taskId` 相同；任务表中该类型运行中任务数 = 1。
8. **重装确认**：`NORMAL` 状态下点击"重装"必须先二次确认（覆盖现有模型文件），确认后才提交，且必须产生**新** `taskId`。
   a. 验收条件：取消确认 → 无请求；确认 → 新 `taskId` 与旧任务不同。
9. **进度可视**：必须显示阶段（下载 / 校验 / 写入 / 重载）与进度；有 `content-length` 时显示百分比，无则显示已下载字节（不得伪造百分比）。
   a. 验收条件：安装过程中面板可见阶段文本与进度值；进度单调不减。
10. **结果可解释**：成功必须同时满足"两文件落盘 + 锚点校验通过 + 引擎 READY"；失败必须给出唯一分类与中文文案。
    a. 验收条件：成功 → `face.model=NORMAL` 且 `/ai/models` 两模型 `available=true`；失败 → 面板显示对应分类与"重试"入口。
11. **失败回滚**：失败/取消/超时不得覆盖既有合法文件、不得残留临时文件。
    a. 验收条件：安装失败后目标目录文件集合与安装前一致（哈希一致）；目录内无 `.downloading/.part` 等临时文件。
12. **部分安装语义**：若一个文件成功、另一个失败，必须明确报告"哪个文件失败"，且模型状态仍为 `MISSING/DEGRADED`（不得显示 NORMAL）；已成功文件在下次安装中复用。
    a. 验收条件：构造第二个文件下载失败 → 任务失败分类明确、面板状态非 NORMAL、首次成功文件保留且不重复下载。
13. **安装后自动重载**：安装成功后必须自动在进程内重载引擎一次，并把结果写入任务结果；**不得**自动重启进程。
    a. 验收条件：安装成功 → 无需人工重启，`/ai/models` 在 ≤ 30 s 内变为 `available=true`；任务结果包含重载结果字段；进程 PID 前后不变。
14. **重载失败兜底**：若安装成功但重载失败，模型状态必须为 `DEGRADED`（原因 `ENGINE_FAILED`），并同时给出"可重试重载"与"重启后端"两条指引。
    a. 验收条件：以合法大小但非 ONNX 内容构造 → 安装/校验阶段即可失败（分类 `SIZE_INVALID` 或 `LOAD_FAILED`）；若构造"锚点通过但加载失败"，则状态为 DEGRADED 且指引同时含"重载"与"重启后端"。
15. **取消与超时**：任务必须可取消；必须设置连接超时、读取超时与总时长上限。
    a. 验收条件：取消后任务 `CANCELLED`、临时文件清理、状态不变；断网构造 → `TIMEOUT` 或 `NETWORK_UNREACHABLE`，不落盘。
16. **禁止项**：禁止在"未通过校验"的情况下把文件放到最终路径；禁止把"下载完成"表述为"安装完成"；禁止在安装失败时把原因伪装成"未安装"。
    a. 验收条件：全部分支的失败文案均含分类关键词，且不出现"NORMAL/可用"字样。

### 8.1.2 交互流程

```plantuml
@startuml
actor "OWNER/ADMIN" as U
participant "组件与工具包面板" as P
participant "后端 安装任务" as BE
participant "任务引擎" as T
participant "官方来源(白名单)" as S
participant "文件系统 <数据根>/models/face" as FS
participant "ONNX 引擎" as E

U -> P : 看到 face.model=MISSING
P -> U : 展示体积/许可/确认项
U -> P : 勾选确认 → 点击“安装/修复”
P -> BE : 提交安装（无 URL 参数）
BE -> T : 创建安装任务（幂等键固定）→ 返回 taskId
P --> U : 进入“安装中”并开始轮询
T -> S : 下载（连接/读取超时、可取消）
S --> T : 200 + 二进制
T -> T : 校验 类型/首字节/长度/锚点sha256
T -> FS : 写临时文件 → 原子替换
T -> E : 安装完成后请求重载（进程内）
E --> T : READY / FAILED(分类)
T --> P : 进度与阶段更新（每≤500ms）
P -> BE : 查询任务（进度/状态/日志尾部）
T --> P : 结果：成功 / 失败分类 / 部分安装
P --> U : 结果提示 + 自动重新检测一次
@enduml
```

### 8.1.3 异常场景（可构造）

| 编号 | 异常 | 触发条件 | 系统行为 | 用户感知 |
| --- | --- | --- | --- | --- |
| I1 | 网络不可达 | 断网/代理拦截 | 不落盘，任务失败 | `NETWORK_UNREACHABLE` + "检查网络/代理后重试" |
| I2 | 上游返回 HTML | 代理返回错误页/SPA fallback | 拒绝落盘 | `HTML_RESPONSE` + "响应不是模型文件" |
| I3 | 哈希不匹配 | 上游内容漂移/篡改 | 拒绝落盘 | `CHECKSUM_MISMATCH` + "来源内容已变化，已拒绝安装" |
| I4 | 文件过小 | 返回 LFS 指针/截断 | 拒绝落盘 | `SIZE_INVALID` + "文件不完整" |
| I5 | 磁盘不可写/文件被占用 | 权限/Windows 文件锁 | 不覆盖原文件 | `DISK_ERROR` + "关闭占用或检查权限后重试" |
| I6 | 超时 | 读取超过上限 | 中止并清理 | `TIMEOUT` + "可重试" |
| I7 | 取消 | 用户点击取消 | 中止并清理 | 任务 `CANCELLED`，状态不变 |
| I8 | 重载失败 | 文件格式不可加载/运行库异常 | 保留旧会话（若原本可用），状态 DEGRADED | `LOAD_FAILED` + 分类 + "重试重载 / 重启后端" |
| I9 | 重复点击 | 连续点击安装 | 返回既有任务 | "安装进行中（#id）" |
| I10 | 无权限 | 非 OWNER/ADMIN 调用 | 403，不产生任务 | "无安装权限" |
| I11 | 客户端带 URL | 构造带来源参数请求 | 400，不产生任务 | "不支持自定义来源" |
| I12 | 安装中人物识别 | 安装/重载窗口内提交索引 | 拒绝（409/503） | "正在安装/重载模型，请稍后" |
| I13 | 重启进程 | 安装未完成时重启 | 临时文件清理/忽略；状态以文件为准 | 重启后重新检测得到真实状态 |

## 8.2 人脸服务受控管理（F-FACE-02-B）

### 8.2.1 业务规则

1. **重载入口**：面板 `face.model` 行必须始终提供"重新加载模型/重启人脸引擎"操作（OWNER/ADMIN），`NORMAL` 与 `DEGRADED` 均可触发。
   a. 验收条件：两种状态下按钮均存在且可点击；VIEWER/EDITOR 不可见。
2. **重载语义**：不重启进程，仅释放并重建 ONNX 会话；必须报告结果（成功 / 失败分类 / 耗时）。
   a. 验收条件：重载前后进程 PID 不变；成功后 `engineState=READY`；失败后状态为 `FAILED` + 分类。
3. **无模型时重载**：文件不具备（`MISSING`）时必须明确拒绝并给出安装指引，不得"空重载"后显示 READY。
   a. 验收条件：`data/models` 不存在时重载 → 409 `CA-COM-006`，文案含"请先安装模型"，`engineState` 保持 `NOT_ATTEMPTED`。
4. **重载互斥**：重载中不得再次重载、不得安装、不得提交人脸索引任务。
   a. 验收条件：重载窗口内并发重载 → 409 `CA-SYS-003`；索引提交 → 409/503 明确文案；窗口结束后恢复。
5. **失败不降级**：若引擎原本 `READY`，重载失败时必须保留旧会话并维持可用（见 Q8=A）。
   a. 验收条件：构造"新文件不可加载但旧会话可用" → `/ai/models` 仍 `available=true`，状态栏提示"重载失败，仍在使用旧模型"。
6. **状态可见**：必须展示 `engineState`、`failureCategory`、`lastAttemptAt`、`lastSucceededAt`、`lastReloadResult`。
   a. 验收条件：面板与 `/ai/models` 均可读到上述字段（`/ai/models` 允许可选）；字段值与后端日志分类一致。
7. **禁止项（整机重启）**：不得提供"重启后端"的接口或页面按钮；文案只能给出"人工重启后端"的操作步骤。
   a. 验收条件：全仓检索无 `restart`/`shutdown` 类管理端点；面板无该按钮。
8. **禁止项（运行时启停）**：本版不提供运行期关停/启用人脸功能；`DISABLED` 时只给配置键与重启说明。
   a. 验收条件：面板不存在启停开关；`DISABLED` 状态下显示 `app.ai.face.enabled` 配置键与"重启生效"文案。
9. **一致性**：安装/重载结束后，面板必须自动重新检测一次，使状态与引擎实际一致。
   a. 验收条件：安装成功后无需手动刷新，`face.model` 从 MISSING 变 NORMAL（或 DEGRADED + 明确原因）。

### 8.2.2 交互流程

```plantuml
@startuml
actor "OWNER/ADMIN" as U
participant "组件与工具包面板" as P
participant "后端 服务管理" as BE
participant "ONNX 引擎" as E
participant "状态/诊断" as D

U -> P : 点击“重新加载模型”
P -> BE : POST 重载（仅 OWNER/ADMIN）
BE -> D : 读取当前引擎状态
alt 文件不可用
  BE --> P : 409 需先安装模型
else 正在重载/正在安装
  BE --> P : 409 操作进行中
else 可重载
  BE -> E : 释放旧会话 → 加载新会话
  alt 新会话加载成功
    E --> BE : READY
    BE -> D : 记录 lastSucceededAt / lastReloadResult=SUCCEEDED
  else 加载失败
    E --> BE : FAILED(分类)
    BE -> E : 保留旧会话（若原本可用）
    BE -> D : 记录 lastAttemptAt / lastReloadResult=FAILED
  end
  BE --> P : 202/200 + 结果（脱敏）
  P -> BE : 重新检测组件状态
  P --> U : 更新状态 + 结果提示
end
@enduml
```

### 8.2.3 异常场景

| 异常 | 触发条件 | 系统行为 | 用户感知 |
| --- | --- | --- | --- |
| 无模型 | `data/models` 不存在 | 拒绝重载 | 409 + "请先安装模型" + 安装入口 |
| 并发热载 | 快速连点/多人同时操作 | 仅首个执行，其余 409 | "正在重载，请稍候" |
| 安装中重载 | 安装任务 RUNNING | 409 | "安装进行中" |
| 重载失败 | 文件损坏/运行库缺失 | 保留旧会话（若可用） | 分类 + 重试/重启指引 |
| 重载超时 | 加载超过上限 | 中止并保留旧会话 | `TIMEOUT` + 可重试 |
| 状态接口 403 | 非 OWNER/ADMIN | 403 `CA-COM-004` | 无入口/无权限 |
| 进程重启 | 人工重启 | 状态从 `NOT_ATTEMPTED` 重新初始化 | 重新检测后显示真实状态 |

## 8.3 权限与安全（F-FACE-02-C）

### 8.3.1 业务规则

1. **权限矩阵（必须可验证）**：

   | 动作 | OWNER | ADMIN | EDITOR | VIEWER/GUEST |
   | --- | --- | --- | --- | --- |
   | 查看组件与工具包 | ✔ | ✔ | ✘（403） | ✘（403） |
   | 安装/重装模型 | ✔ | ✔ | ✘ | ✘ |
   | 重载引擎 | ✔ | ✔ | ✘ | ✘ |
   | 查看引擎状态/失败分类 | ✔ | ✔ | ✘ | ✘ |
   | 人物识别/聚类（不变） | ✔ | ✔ | ✔ | ✘ |
   | 人物页"前往系统设置" | 显示 | 显示 | 不显示 | 不显示 |

   a. 验收条件：三角色分别验证，403 返回 `CA-COM-004`。
2. **审计**：安装提交、安装结果、重载各产生一条审计；字段包含操作者、动作、结果分类、耗时；不含 URL/路径/凭据。
   a. 验收条件：审计 tab 可按 `FACE_*` 过滤查到；detail 正则扫描无敏感词。
3. **脱敏**：响应/页面/日志/审计/证据统一不得出现绝对路径、完整 URL、token、异常原文。
   a. 验收条件：正则扫描零命中（词表沿用 v1 V18，追加 `https?://` 带查询串的正则）。
4. **来源不可覆盖**：`app.ai.face.install.*` 不得进入 `ConfigService` 白名单（页面不可改），仅 yml/env 生效（沿用 v1 D5 思路）。
   a. 验收条件：配置页无 `app.ai.face.install.*` 键；尝试通过 `/configs` 写入 → 422 `CA-SYS-004`。
5. **审计不阻断**：审计异步失败不得导致安装/重载失败。
   a. 验收条件：模拟审计写失败 → 安装仍成功，仅日志 WARN。

## 8.4 与人物页原因区联动（F-FACE-02-D）

### 8.4.1 业务规则

1. **按钮展示条件**：原因分类 ∈ {`MODEL_MISSING`, `MODEL_CORRUPTED`, `ENGINE_FAILED`} 且当前用户具备 `MANAGE_SYSTEM`。
   a. 验收条件：OWNER 在上述 3 类原因下均见按钮；`DISABLED/API_MISSING/FORBIDDEN/NO_LIBRARY/BACKEND_UNREACHABLE/SERVER_ERROR` 下**不**显示（这些不是"进设置就能修"的原因）。
2. **EDITOR 替代文案**：无 `MANAGE_SYSTEM` 时不得显示跳转按钮，显示"请联系管理员在系统设置中安装/重载模型"。
   a. 验收条件：EDITOR 登录 → 无按钮，文案含"联系管理员"。
3. **落点精确**：点击后必须打开 `/settings/system` 的"组件与工具包"tab，并高亮/滚动到 `face.model` 行；不得停留在"概览"。
   a. 验收条件：URL 含 `tab=components`（或等价定位参数）；落地后 `face.model` 行在视口内且有高亮标记。
4. **不破坏既有断言**：原因区仍只有 1 条（`.face-reason` 数量=1），`data-reason` 取值不变；新增按钮不得改变标题/摘要/指引文本中的既有关键词。
   a. 验收条件：V1/V2/V3/V6/V7 脚本断言零修改仍通过。
5. **引擎失败指引双动作**：`ENGINE_FAILED` 的指引必须同时包含"在系统设置重载"与"重启后端"，以保证既有 V3 断言不回归。
   a. 验收条件：文案同时命中"重载"与"重启后端"。

---

## 9. 数据约束

### 9.1 安装任务对外语义（必须可查询）

1. **taskId**：正整数；同一幂等键命中时返回既有 `taskId`。
2. **status**：沿用既有任务状态取值（`QUEUED/RUNNING/SUCCEEDED/FAILED/CANCELLED`）；不得新增未定义状态。
3. **stage**：`DOWNLOAD / VERIFY / WRITE / RELOAD / DONE`，可空；阶段名稳定。
4. **progress**：0~100 整数，单调不减；无 `content-length` 时允许为 `null` 并给出 `doneBytes`。
5. **failureCategory**：可枚举（见 9.2 表）；失败时非空，成功时为空。
6. **files**：至少包含 `yunet.onnx` 与 `mobilefacenet.onnx` 两条，含 `result ∈ {INSTALLED, SKIPPED, FAILED}`、`bytes`、**不含路径**。
7. **reloadResult**：`SUCCEEDED / FAILED / SKIPPED`，失败时带 `failureCategory`。
8. **durationMs**：非负整数。
9. **一致性**：`status=SUCCEEDED` ⇒ 两文件 `result≠FAILED` 且 `reloadResult≠FAILED`；`status=FAILED` ⇒ `failureCategory` 非空。

### 9.2 失败分类（单一事实源，只允许追加）

| 分类 | 含义 | 是否可重试 |
| --- | --- | --- |
| `NETWORK_UNREACHABLE` | DNS/连接/代理失败 | 是 |
| `HTTP_STATUS` | 非 200 响应 | 是（或换镜像需服务端配置） |
| `HTML_RESPONSE` | 内容为 HTML（fallback/错误页） | 是（通常需排查代理） |
| `CHECKSUM_MISMATCH` | 锚点哈希不匹配 | 否（需更新锚点/来源） |
| `SIZE_INVALID` | 长度 ≤ 1 KB | 是 |
| `DISK_ERROR` | 目录不可写/文件被占用/磁盘满 | 是（处理后） |
| `TIMEOUT` | 连接/读取/总时长超限 | 是 |
| `CANCELLED` | 用户取消 | 是 |
| `LOAD_FAILED` | 文件已落盘但引擎无法加载 | 是（重载/重启） |
| `CONCURRENT_OPERATION` | 已有安装/重载进行中 | 是（等待） |
| `UNKNOWN` | 无法归类 | 是 |

### 9.3 引擎状态对外语义

1. **engineState**：`NOT_ATTEMPTED / READY / FAILED / RELOADING`（新增 `RELOADING` 仅用于过程展示，不进入组件四态）。
2. **failureCategory**：沿用 v1 的 4 类（`模型文件格式不合法 / ONNX 运行库不可用 / 资源不足 / 未知`），不得新增自由文本。
3. **lastAttemptAt / lastSucceededAt**：ISO-8601，可为空。
4. **lastReloadResult**：`SUCCEEDED / FAILED / SKIPPED`，可为空。
5. **modelVersion**：沿用既有 `version` 字段语义，不得展示绝对路径。

### 9.4 脱敏规则

1. 路径：只允许 `<数据根>/models/face` 与文件名；不得出现盘符、用户名、`/home/`、`\Users\`。
2. URL：不得回显完整下载地址；只允许来源标识（如 `official`）或域名。
3. 异常：只输出分类，不输出 message/stack。
4. 日志：固定字段 `face.install action=<提交|结果> category=<枚举> durationMs=<n>`；不得打印路径与 URL。

### 9.5 前端过程态（页面内部）

1. **installPhase**：`idle / confirming / submitting / downloading / verifying / writing / reloading / done / failed`；必须可区分"下载中"与"已成功"。
2. **panelActionState**：每个操作独立持有 `disabled + reason`；安装中禁止重载，重载中禁止安装。
3. **组件四态不可扩展**：安装/重载过程只能体现在操作区，`face.model.status` 在过程中仍为 `MISSING/DEGRADED`（不得提前显示 NORMAL）。

---

## 10. 验收总表

> 所有 AC 的判据均要求"可构造、可观察、可归档"；**HTTP 200 不作为成功判据**；`skipped/blocked` 不得写成"通过"。

### 10.1 安装（AC-FI）

| AC | 内容 | 判据 | 证据形态 |
| --- | --- | --- | --- |
| **AC-FI1** | 缺失/降级时安装入口可见 | `MISSING`/`DEGRADED` 行出现"安装/修复"按钮；`NORMAL` 出现"重装"；`UNKNOWN` 无安装按钮 | 3 张截图 + DOM 断言（`data-action`） |
| **AC-FI2** | 安装由后端执行 | 点击仅产生安装任务提交请求；前端无对外网直连 | Network 记录 + 任务 JSON |
| **AC-FI3** | 安装前告知体积与许可 | 文案含"约 13 MB"与"非商业研究"；未确认时按钮不可用 | 截图 + DOM 文本断言 |
| **AC-FI4** | 客户端不可指定来源 | 带 URL/镜像参数的请求 → 400 `CA-COM-002`，无下载 | 接口响应 + 任务表无新增 |
| **AC-FI5** | HTML 响应被拒绝 | 上游返回 HTML → 失败分类 `HTML_RESPONSE`，目标目录不新增文件 | 接口/任务 JSON + 目录哈希对比 |
| **AC-FI6** | 哈希锚点生效 | 篡改锚点/替换内容 → `CHECKSUM_MISMATCH`，不落盘 | 任务 JSON + 目录对比 |
| **AC-FI7** | 过小文件被拒绝 | 返回 300 B → `SIZE_INVALID` | 任务 JSON |
| **AC-FI8** | 原子写与跳过 | 已有合法文件 → `SKIPPED` 且 mtime 不变；失败无临时文件残留 | 目录清单（mtime/hash） |
| **AC-FI9** | 重复点击幂等 | 连点两次 → 同 `taskId` + `existing=true`；运行中任务数=1 | 两次响应 JSON + 任务表 |
| **AC-FI10** | 重装需确认且产生新任务 | 取消 → 无请求；确认 → 新 `taskId` | 交互截图 + 任务 JSON |
| **AC-FI11** | 进度与阶段可见 | 阶段文本可见；有长度时百分比单调不减 | 录屏/连续截图 |
| **AC-FI12** | 成功判据完整 | 两文件落盘 + 锚点通过 + 引擎 READY → `face.model=NORMAL` 且 `/ai/models` 两模型 `available=true` | 面板截图 + 接口 JSON |
| **AC-FI13** | 安装后自动重载 | 无需重启，`available` 在 ≤30 s 内变 true；进程 PID 不变 | 时间戳 JSON + PID 记录 |
| **AC-FI14** | 重载失败兜底 | 状态 `DEGRADED`（`ENGINE_FAILED`）+ 指引同时含"重载"与"重启后端" | 截图 + 接口 JSON |
| **AC-FI15** | 取消与超时 | 取消 → `CANCELLED` + 清理；断网 → `NETWORK_UNREACHABLE/TIMEOUT` 且不落盘 | 任务 JSON + 目录清单 |
| **AC-FI16** | 部分安装语义 | 第二文件失败 → 任务失败并指明文件；状态非 NORMAL；首个成功文件保留 | 任务 JSON + 目录哈希 |

### 10.2 服务管理（AC-FM）

| AC | 内容 | 判据 | 证据形态 |
| --- | --- | --- | --- |
| **AC-FM1** | 重载入口可用 | `NORMAL`/`DEGRADED` 均可见可点；PID 不变 | 截图 + PID 记录 |
| **AC-FM2** | 重载结果可解释 | 成功 `engineState=READY`；失败 `FAILED` + 分类 + 耗时 | 接口 JSON + 面板截图 |
| **AC-FM3** | 重载与安装互斥 | 重载中重载 → 409 `CA-SYS-003`；重载中安装 → 409 | 两次响应 JSON |
| **AC-FM4** | 重载窗口拒绝索引任务 | 重载期间 `POST /ai:face-index` → 409/503 且文案明确 | 接口响应 |
| **AC-FM5** | 无模型时明确拒绝 | 409 `CA-COM-006` + "请先安装模型"；`engineState` 保持 `NOT_ATTEMPTED` | 接口 JSON |
| **AC-FM6** | 状态与最近错误可见 | 面板与 `/ai/models` 可见 `engineState/failureCategory/lastAttemptAt/lastSucceededAt/lastReloadResult` | 截图 + 接口 JSON |
| **AC-FM7** | 重载失败不降级 | 原 `READY` 且新加载失败 → 仍 `available=true`，提示"仍在使用旧模型" | 接口 JSON + 截图 |
| **AC-FM8** | 无整机重启入口 | 全仓无重启端点；面板无该按钮；文案只给人工步骤 | 检索结果 + 截图 |
| **AC-FM9** | 无运行时启停开关 | 面板无开关；`DISABLED` 时显示配置键与"重启生效" | 截图 + DOM 断言 |

### 10.3 权限与安全（AC-FP）

| AC | 内容 | 判据 | 证据形态 |
| --- | --- | --- | --- |
| **AC-FP1** | 角色矩阵正确 | OWNER/ADMIN 可用；EDITOR/VIEWER 安装/重载 → 403 `CA-COM-004` | 三角色截图 + 响应 JSON |
| **AC-FP2** | 写操作审计 | 提交 + 结果 + 重载均可在审计 tab 查到，含结果分类与耗时 | 审计截图 + 接口 JSON |
| **AC-FP3** | 审计不含敏感信息 | 审计 detail 正则扫描零命中（路径/URL/token/异常原文） | 扫描输出 |
| **AC-FP4** | 响应脱敏 | 接口/页面/日志无绝对路径、无完整 URL、无 token | 正则扫描（词表见 v1 V18 + URL 查询串） |
| **AC-FP5** | 配置不可从页面改 | `app.ai.face.install.*` 不在配置页；写入 → 422 `CA-SYS-004` | 截图 + 接口响应 |
| **AC-FP6** | 审计失败不阻断 | 模拟审计失败 → 安装仍成功，仅 WARN 日志 | 日志片段 |
| **AC-FP7** | 安装目录合规 | 文件只出现在 `<数据根>/models/face`；`web/` 下无新增 | 目录清单 + `git status` |

### 10.4 联动（AC-FL）

| AC | 内容 | 判据 | 证据形态 |
| --- | --- | --- | --- |
| **AC-FL1** | 原因区出现跳转按钮 | `MODEL_MISSING/MODEL_CORRUPTED/ENGINE_FAILED` + OWNER → 按钮存在；其他原因不出现 | 多场景截图 |
| **AC-FL2** | 跳转落点正确 | 点击打开 `/settings/system` 的 `components` tab 并高亮 `face.model` | 截图 + URL/DOM JSON |
| **AC-FL3** | EDITOR 替代文案 | EDITOR 无按钮，文案含"联系管理员" | 截图 |
| **AC-FL4** | 既有原因区断言不变 | `.face-reason` 数量=1、`data-reason` 不变、既有文案关键词保留 | V1/V2/V3/V6/V7 断言输出 |
| **AC-FL5** | 引擎失败指引双动作 | 文案同时含"重载"与"重启后端" | 文本断言 |

### 10.5 横切与不回归（AC-FX）

| AC | 内容 | 判据 |
| --- | --- | --- |
| **AC-FX1** | V1/V2/V3/V4/V6/V7 不回归 | 六项判据（原因分类、按钮 disabled、文本关键词）逐项不变；证据重采并归档 |
| **AC-FX2** | 既有 AC 不回归 | AC-F1~F14、AC-S1~S13 逐条仍成立（组件仍 7 项、工具包仍 5 条 4 组、四态未扩展） |
| **AC-FX3** | 服务保护 | 5173 PID 全程不变；不触碰 `web/public/fonts`；8080 仅在"加载后端改动"时按 5 步重启并记录 |
| **AC-FX4** | 构建通过 | 后端 `mvnw test` 通过且用例数不减少；前端 `npm run build`（含 `vue-tsc --noEmit`）通过 |
| **AC-FX5** | 无新增运行时依赖 | `server/pom.xml`、`web/package.json` 运行时依赖清单无新增 |
| **AC-FX6** | 验证可重复 | 安装后可用"移走-移回"复原 `MISSING` 场景；V1 可再次构造 |
| **AC-FX7** | 证据归档与脱敏 | `screenshots/face-status/` 新增 `v3x-*` 证据，正则扫描无凭据与绝对路径 |

---

## 11. Dependencies

1. **既有安装范式**：`MapPackTaskHandler`（E14）已验证"流式下载 + 进度 + 取消 + 哈希 + 原子落盘 + finally 清理"，本需求复用该范式，但**收紧**为"服务端固定来源"。
2. **既有任务能力**：`TaskType/TaskSpec/TaskSubmitter/TaskHandler/TaskLogStore`（E16/E17）支持新增安装任务类型与进度/取消/重试。
3. **既有诊断口径**：`ModelRegistry.fileFacts/dirAlias`（E20）、`FaceModelDiagnosticsService`、`FaceEngineStatus`（E8）为唯一事实源，不得另立第二套判定。
4. **既有权限与审计**：`MANAGE_SYSTEM`（E25）、`@PreAuthorize` 范式（E22）、`AuditEvent + AuditService`（E23）。
5. **既有前端基础**：`ElMessage/ElMessageBox/el-tag/el-button`、`taskApi`（进度/日志）、`errorMessage`、`formatDateTime`；不引入新 UI 依赖。
6. **既有验证载体**：`scripts/verify/*.mjs`（零依赖 CDP）；不引入 Playwright。
7. **外网与磁盘**：安装需可访问官方模型源（约 13 MB）；目标目录需可写；Windows 下需关注文件占用（见 R5）。
8. **锚点数据前置**：两个文件的 sha256 锚点必须在实施阶段实测锁定（本阶段不联网，不得凭空填写）。

---

## 12. Risk

| 编号 | 风险 | 等级 | 缓解 |
| --- | --- | --- | --- |
| **RV1** | 模型许可为"非商业研究用途"，被误当作可随产品分发 | **高** | 安装前显式告知 + 仓库 `data/` 忽略（E19）+ 文档写明"不得再分发"；发布门禁不包含模型文件 |
| **RV2** | 官方地址指向 `main` 分支，内容漂移导致"同 URL 不同文件" | **高** | 强制 sha256 锚点；不匹配即拒绝；锚点变更需显式提交 |
| **RV3** | 若沿用既有"客户端传 URL"范式，形成 SSRF | **高** | AC-FI4 禁止客户端指定来源；来源仅服务端配置 |
| **RV4** | 引擎重载与正在运行的索引任务并发 → 读到半初始化会话 | **高** | 重载/安装互斥 + 重载窗口拒绝新索引任务（AC-FM3/FM4）；实现需读写门闸 |
| **RV5** | Windows 下 ONNX 会话占用模型文件，导致覆盖失败 | **中** | 安装前释放会话再写入；失败分类 `DISK_ERROR` 并给出"先释放/重载"提示；不覆盖原文件 |
| **RV6** | 重载需双份内存（新旧会话并存）导致 OOM | **中** | 默认"先关旧再开新"（短灰窗）；若要求零灰窗则必须评估内存（Q8 备选） |
| **RV7** | 安装任务被 H2 内存重启清空，用户误判"安装丢失" | **中** | 状态以文件+引擎为准；面板自动重新检测；文案说明"任务记录为内存态" |
| **RV8** | 面板新增按钮破坏既有 V15/AC-S2/S3 的 DOM 计数断言 | **中** | 只追加按钮，不新增/删除组件条目；四态不扩展；AC-FX2 强制回归 |
| **RV9** | 原因区新增按钮破坏 V1/V3 的断言 | **中** | 保持 `.face-reason` 数量=1、`data-reason` 与文本关键词不变（AC-FL4） |
| **RV10** | 13 MB 下载在受限网络必然失败，导致"安装入口看起来永远不可用" | **中** | 失败分类明确 + 保留脚本模式 + 建议提供"校验本地已放置文件"（Q9） |
| **RV11** | 审计异步 best-effort 可能丢记录 | **低** | 明确"best-effort"；AC 只要求可查询；失败不阻断 |
| **RV12** | 安装过程写入触发 5173 文件监听（若误放到 `web/`） | **高** | AC-FP7 强制目录合规；禁止写 `web/` |

**回滚策略（相互独立）**

1. **接口层**：下线安装/重载端点 → 页面恢复为"只给命令 + 重新检测"（v1 行为）。
2. **页面层**：隐藏安装/重载按钮与"前往系统设置"按钮 → 不影响原因区与组件四态。
3. **文件层**：已安装模型可"移走-移回"（不删除），恢复 `MISSING` 场景；脚本模式仍可用。
4. **引擎层**：若重载逻辑不稳定，可只保留"重启后端"兜底（回退到 v1 R-F5 语义），但必须保留状态可见字段。

---

## 13. Open Questions（需用户决策，附默认建议）

| 编号 | 问题 | 备选 | 默认建议 | 不选默认的后果 |
| --- | --- | --- | --- | --- |
| **Q1** | 安装方式：后端接口下载 vs 前端展示命令 | A. 后端受控安装任务（推荐）；B. 仅展示可复制命令；C. 两者并存（默认命令，高级用户用接口） | **A**（可进度、可审计、可校验；B 已被 E12/E13 证明不可靠；C 维护两套口径） | 选 B：AC-FI2/FI11/FI13 无法成立，"装完仍不可用"的历史问题无法闭环 |
| **Q2** | 是否允许运行时启停人脸功能 | A. 不提供（仅配置+重启）；B. 提供 OWNER 级运行时开关 | **A**（`enabled` 为 final；运行期关停会让任务/按钮/已索引数据语义混乱） | 选 B：需追加 AC（关停后按钮行为、任务中断、审计、恢复策略） |
| **Q3** | 是否允许整机重启后端 | A. 禁止，只给人工步骤；B. 提供受控重启接口 | **A**（会中断扫描/上传/地图等无关服务，超出人脸职责边界） | 选 B：需引入进程生命周期管理、就绪探针、审计与误操作防护 |
| **Q4** | 模型来源与许可 | A. 官方 GitHub（YuNet MIT + buffalo_sc 非商业研究）+ 锚点；B. 内部镜像；C. 仅离线包 | **A**（唯一可与现有脚本口径一致且可实测锚点的来源）；镜像作为配置项预留 | 选 B/C：需用户提供镜像/离线包与锚点，否则安装不可用 |
| **Q5** | 安装超时与并发 | A. 连接 15 s / 读取 30 min / 总 10 min，并发 1；B. 并发 2；C. 不设上限 | **A**（与 E14 的既有超时一致；并发 1 最易保证原子与可解释） | 选 B/C：需处理多任务抢占文件、进度聚合与失败隔离 |
| **Q6** | 失败回滚粒度 | A. 单文件原子 + 保留已完成文件（幂等续装）；B. 整体回滚（删除本次新写入）；C. 不回滚 | **A**（避免重复下载 13 MB；语义可解释；不覆盖既有文件） | 选 B：失败后需重新下载全部；选 C：可能留下"半个模型"且无解释 |
| **Q7** | 安装后是否自动重载 | A. 自动重载一次并报告结果；B. 仅安装，由用户手动点重载 | **A**（否则用户装完仍是 MISSING/ENGINE_FAILED，体验断裂；且用户明确要求不重启进程） | 选 B：AC-FI13 改为"必须提示用户手动重载"，V1 场景修复链路变长 |
| **Q8** | 重载失败时是否保留旧会话 | A. 保留旧会话（可用性优先）；B. 直接置 FAILED（一致性优先） | **A**（重载是运维动作，不应让可用服务变不可用）；同时记录 `lastReloadResult=FAILED` | 选 B：一次失败的重载会让在线业务中断，风险高于收益 |
| **Q9** | 是否提供"校验本地已放置文件"（离线场景） | A. 提供（不联网，校验两个文件的锚点与结构）；B. 不提供 | **A**（内网/无外网环境唯一可行路径；可验证性高、风险低） | 选 B：受限网络下安装入口不可用，只能回到命令行 |
| **Q10** | 审计粒度 | A. 提交 + 结果各一条；B. 仅结果一条 | **A**（提交记录可追责"谁发起"，结果记录可追责"结果分类"） | 选 B：无法区分"发起后未完成（进程被杀）"与"未发起" |
| **Q11** | 引擎状态对外位置 | A. `/ai/models` 追加可选字段 + 面板 detail；B. 新增独立 `/ai/engine` 接口 | **A**（消费点已存在，减少接口面；追加字段兼容） | 选 B：需新增权限点、前端第二套请求与超时策略 |
| **Q12** | 许可确认交互强度 | A. 首次安装必须勾选确认（会话内记忆）；B. 仅展示文案不阻断 | **A**（许可为非商业研究，必须让操作者有明确确认动作） | 选 B：合规风险上升 |

---

## 14. 实施顺序建议（供设计/任务阶段参考）

1. **先补事实源**：把引擎状态扩展为可对外读取（`engineState/failureCategory/时间戳/重载结果`），并保证 `/ai/models` 追加字段不破坏既有断言。
2. **再做重载**：先实现"释放 + 重建 + 失败保留旧会话 + 互斥门闸"，因为安装的"自动重载"依赖它。
3. **再做安装**：任务类型 + 服务端固定来源 + 锚点 + 原子写 + 进度/取消 + 分类；先跑负向用例（HTML/哈希不符/过小/超时/取消）。
4. **再做审计与脱敏**：提交/结果/重载事件 + 全字段掩码 + 正则扫描。
5. **再做前端**：面板操作区（安装/重装/重载 + 阶段与分类 + 确认项）→ 自动重新检测。
6. **最后做联动**：原因区按钮（按角色）+ 系统设置 `?tab=` 定位 + 高亮；立即重跑 V1/V2/V3/V4/V6/V7 证明未回归。
7. **回归**：AC-FX1~FX7；5173 全程不重启；证据归档 `v3x-*`。

---

## 15. 与既有规格的关系

1. 本文件**不替换** `spec.md`（F-FACE-01/F-SYS-01）、`design.md`、`tasks.md`、`tasks-v2.md`、`verification.md`；上述文档的 AC 与 V 编号全部保持含义不变。
2. 本文件新增特性标识 **F-FACE-02**，`related_features` 指向 F-FACE-01 / F-SYS-01 / F-MAP-01，便于后续 design-v3 / tasks-v3 / verification-v3 交叉引用。
3. **修订点唯一**：v1 `Q10=A`（不做一键安装）在本版改为受控安装入口；其余 v1 决策（Q1/Q2/Q3/Q4/Q5/Q6/Q7/Q8/Q9/Q11/Q12）保持有效。
4. 若设计阶段需要改变 `/ai/models` 既有字段语义、或改变组件四态枚举，**必须先回到本文件修订 AC**，不得在设计阶段静默扩大契约变更。
5. 本文件不解决 v1 的未通过项（V5/V8/V10~V13/V17/V21/V22），但新增能力不得使其更难执行；其中 V8/V10~V13 依赖"模型已安装"，本版完成后应**更易**构造（这正是本需求的价值之一）。