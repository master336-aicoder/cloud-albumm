---
feature_ids: [F-FACE-02]
related_features: [F-FACE-01, F-SYS-01, F-MAP-01]
topics: [face, ai-model, install, service-management, security, supply-chain, audit, observability]
doc_kind: design-v3
created: 2026-11-17
spec: ./spec-v3.md
baseline_spec: ./spec.md
baseline_design: ./design.md
baseline_tasks: ./tasks-v2.md
baseline_verification: ./verification.md
inherits: [服务保护(8080 可重启 / 5173 禁重启), 验收口径(非假通过), 配置基准(相对进程工作目录), 脱敏与证据不外泄凭据]
---

# F-FACE-02 增量实现方案设计 v3：人脸模型受控安装/修复 + 人脸服务受控管理

> Status: design-v3（**增量设计**，不替换 `design.md`；`design.md` 的 §1~§2.9 结论全部保留）
> 依据：`spec-v3.md` 的 AC-FI1~FI16 / AC-FM1~FM9 / AC-FP1~FP7 / AC-FL1~FL5 / AC-FX1~FX7，以及继承的 AC-F1~F14 / AC-S1~S13 / AC-X1~X4。
> 只读核对基准：2026-11-17，仓库当前代码（行号均为实测）。
> 前提：采纳 spec-v3 默认建议 **Q1=A、Q2=A、Q3=A、Q4=A、Q5、Q6=A、Q7=A、Q8=A、Q9=A、Q10=A、Q11=A、Q12=A**；与默认建议存在张力或需二次确认的 10 项单列在 §2.9。

## 结论速览

1. **本需求不是"新建能力"，而是把只读诊断接到受控动作上**：`SystemComponentsService.faceModel()`（`:156-184`）已经能判定 `MISSING/DEGRADED`，但 `hint`（`:181-183`）只是一行命令，`SystemComponentsPanel.vue`（`:57`）只有"重新检测"。设计新增"服务端受控安装任务 + 进程内重载 + 离线校验"三个动作，全部复用既有任务体系（`TaskType/TaskHandler/InMemoryTaskEngine`）、既有下载范式（`MapPackTaskHandler:36-89`）、既有审计（`AuditEvent/AuditService`）。
2. **引擎必须可重入、可失败回退**：`OnnxFaceEngine`（`:46-65`）只有 `@PostConstruct` 一次性 `init()`，`closeQuietly()`（`:288-301`）为 `private`，`detect/embed` 直接读 `volatile` 字段（`:109`、`:236`）。设计引入 `ReadWriteLock` + 不可变 `Sessions` 快照，使"锁外新建 → 锁内交换 → 锁内关闭旧会话"成立：**失败天然保留旧会话**（新建在锁外，失败不触碰旧引用）。
3. **状态必须单一事实源可扩展**：`FaceEngineStatus`（`:14-20`）只有 3 态、无时间戳、无重载结果。设计扩为 4 态（+`RELOADING`）+ `lastAttemptAt/lastSucceededAt/lastReloadResult/lastReloadCategory/lastReloadElapsedMs`，并明确"`engineState` = 当前可用会话状态，`lastReload*` = 最近一次动作结果"这一语义划分（见 D4）。
4. **安装安全边界 = 服务端白名单 + 双锚点 + 拒绝 HTML + 原子写**：客户端**不得**传 URL（区别于既有 `GeoController:71-84` 的 `request.url()` 范式，那是 SSRF 面）；`buffalo_sc` 是 zip，需要"压缩包锚点 + 成员锚点"双校验（zip 内置 `ZipInputStream`，不新增依赖）。
5. **幂等键不能对安装用固定值**：`InMemoryTaskEngine.submit()`（`:88-95`）+ 唯一索引（`TaskEntity.idempotencyKey`）会让"固定键"在任务终态后永久占位 → 第二次安装永远返回旧 `FAILED` 任务。设计用"进程内活动任务判重 + 每次新随机键"，并把"重复点击"语义与"重试"语义拆开（见 §2.2.4）。
6. **安装失败不能自动重试**：`InMemoryTaskEngine.execute()`（`:259-261`）把 handler 异常一律交给 `fail(..., retryable=true)`（`:267-282`），会自动重试 3 次 → 13 MB 会被重复下载 3 遍。设计新增 `NonRetryableTaskException` 识别（引擎 1 处判定），安装任务全部失败都抛它（见 D6）。
7. **前端五类操作 + 一个跳转**：`安装/修复`、`重装`、`重新检测`（既有）、`重新加载引擎`、`离线校验`；人物页原因区新增"前往系统设置"（`?tab=components&focus=face.model`）。所有新增元素只"追加"，不改 `.face-reason` 数量与 `data-reason` 取值，保证 V1/V2/V3/V4/V6/V7 不回归。

---

# 一、需求与存量功能关系分析

## 1.1 需求功能与存量功能对比

### 1.1.1 已实现功能

| 需求功能 | 存量功能 | 代码位置 | 匹配度 |
| --- | --- | --- | --- |
| 面板能识别 `face.model` 缺失/降级 | `faceModel()` 按 `reason` 映射 `NORMAL/DEGRADED/MISSING`，并给 `summary/hint` | `SystemComponentsService.java:156-184` | 100%（判定可用，动作缺失） |
| 面板能手动刷新状态 | "重新检测"按钮 → `load()` → `systemApi.components()` | `SystemComponentsPanel.vue:34-46,57` | 100% |
| 组件面板权限收敛 | `@PreAuthorize("hasAnyRole('OWNER','ADMIN')")` | `SystemController.java:42-46` | 100% |
| 文件级事实与唯一原因 | `fileFacts()` 判定顺序 `DISABLED>DIR_MISSING>FILE_MISSING>UNREADABLE>FILE_TOO_SMALL>OK` | `ModelRegistry.java:86-114` | 100% |
| 模型可用性单一组装点 | `models()` / `ready()` / `reason()` / `engineState()` | `FaceModelDiagnosticsService.java:16-59` | 90%（缺时间戳/重载结果出口） |
| 索引提交前拦截模型不可用 | `index()` → `COM_006`(409) + 目录别名文案 | `FaceService.java:44-50` | 75%（文案仅提脚本 + 重启，未提"重载"） |
| 任务提交与幂等查重 | `submit()` 幂等键 + 唯一索引兜底；`findByIdempotencyKey()` | `InMemoryTaskEngine.java:88-128` | 100%（机制可用，键策略需按任务类型区分） |
| 任务进度/取消/日志/重试 | `updateProgress()`、`cancel()`、`retry()`、`TaskLogStore` | `InMemoryTaskEngine.java:141-168,291-304`、`TaskLogStore:16-45` | 75%（进度 0-100 与 done/total 可用；无"阶段"概念） |
| 流式下载 + 进度 + 取消 + 哈希 + 原子落盘 | `MapPackTaskHandler.handle()` | `MapPackTaskHandler.java:36-89` | 75%（范式可复用，但 URL 由 payload 传入、无 zip 成员校验） |
| 审计异步 best-effort + detail | `AuditEvent(actorId, actionType, targetType, targetId, detail, ip)` + `@Async` 落库 | `AuditEvent.java:8-13`、`AuditService.java:24-41` | 100% |
| 统一脱敏 | `PathMasker.maskPath/maskText/dataRootAlias` | `PathMasker.java:16-56` | 75%（无"URL 掩码"，安装需追加） |
| 错误码 409/400/403 语义 | `COM_006`(409)、`SYS_003`(409)、`COM_002`(400)、`COM_004`(403) | `ErrorCode.java:18,132,14,16` | 100% |
| 前端模型原因优先级与文案 | `REASON_PRIORITY`（9 项）+ `REASON_TEXT` + `MODEL_REASON_TO_UI` | `reasonPriority.ts:16-100` | 75%（`ENGINE_FAILED` 指引缺"设置内重载"；无跳转） |
| 人物页动作独立可用性 + 重新检测 | `indexDisabled`/`clusterDisabled` + `loadModels()`（2500 ms abort） | `PeopleView.vue:52-124` | 100% |
| 系统设置多 tab | `el-tabs` + `onTabChange` 惰性加载 | `SystemSettingsView.vue:224-228,256` | 75%（`activeTab` 固定 `'overview'` `:18`，不支持 `?tab=`） |
| 面板四态渲染 | `statusMeta` + `data-status` | `SystemComponentsPanel.vue:13-18,63-68` | 100%（无 `data-component-id`） |

### 1.1.2 需要扩展的功能

| 需求功能 | 存量功能 | 差异说明 | 扩展方向 |
| --- | --- | --- | --- |
| 面板"可修复"而非"只说哪里坏" | `face.model` 行仅有 `hint` 纯文本 | **能力差异**：无操作区；`hint` 一条命令无法闭环（脚本无校验、目录口径历史漂移） | `face.model` 行追加操作区：`安装/修复`、`重装`、`重新加载引擎`、`离线校验`；`hint` **保留**（AC-S7/V1 仍断言含 `fetch-face-models`） |
| 引擎可重载 | `init()` 只跑一次；`closeQuietly()` 私有 | **能力差异**：失败只能重启进程；且 `detect/embed` 与"重建"无同步机制 → 会读到半初始化会话 | `OnnxFaceEngine` 新增 `reload()`/`detach()`/`reattach()`；以 `ReadWriteLock` + 不可变 `Sessions` 快照保证一致性 |
| 引擎状态可解释 | `FaceEngineStatus` 3 态 + `failureCategory` | **表达差异**：无 `RELOADING`、无 `lastAttemptAt/lastSucceededAt`、无重载结果；`engineStatus` 只被诊断服务读取 | 扩 4 态 + 时间戳 + `lastReload*`；在 `/ai/models` 追加**可选**字段（Q11=A） |
| 组件面板过程态可见 | 四态 + `durationMs` | **语义差异**：spec 7.5(3) 禁止扩展第五态；安装/重载过程只能在操作区 | `face.model.detail` 追加 `installEnabled/installActiveTaskId/reloadState/lastReload*`；前端**不改**四态枚举 |
| 失败分类可枚举 | `classify()` 4 类中文（`:45-57`） | **口径差异**：安装需要 11 类（spec 9.2），重载要沿用 4 类（spec 9.3(2)） | 新增 `FaceOperationFailure`（11 类英文）作为动作分类单一事实源；4 类中文作为 `engineFailureCategory` 子分类保留（见 D5） |
| 安装任务进度含阶段 | `TaskDto` 只有 `progress/totalUnits/doneUnits` | **表达差异**：无 `stage/files/failureCategory/reloadResult`；直接改 `TaskDto` 会污染所有任务类型 | 新增**专用只读视图** `InstallTaskView`（从内存注册表读取），不改 `TaskDto` 契约 |
| 索引/重载/安装互斥 | `FaceService.index()` 仅判 `diagnostics.ready()` | **并发差异**：无动作互斥；重载窗口内提交索引会读半初始化引擎 | 新增进程内 `FaceOperationGuard`（`NONE/INSTALLING/RELOADING`）；`index()` 提交前 `assertIndexAllowed()` → 409 `SYS_003` |
| 人物页可跳转到修复入口 | 原因区 `el-alert` 无插槽 | **通路差异**：只有文案，没有落点；`activeTab` 不支持 `?tab=` | `PeopleActionReason` 增 `#actions` 插槽；`SystemSettingsView` 支持 `?tab=&focus=`；`SystemComponentsPanel` 支持高亮滚动 |
| 引擎失败指引双动作 | `ENGINE_FAILED.hint` 只有"修复后重启后端" | **文案差异**：AC-FL5 要求同时含"重载"与"重启后端"；V3 断言含"重启后端" | 文案改为"可先在系统设置重载；仍失败再重启后端"（两个关键词都保留） |
| 安装来源可审计 | `MapPackService.installOnline()` 未发审计（E15） | **合规差异**：人脸安装必须审计 | 提交/结果/重载各 1 条，`detail` 只含 `sourceId/category/durationMs/reloadResult` |

### 1.1.3 需要新增的功能或接口

**A. 后端安装域（新增包 `com.cloudalbum.ai.face.install`，无新表、无迁移）**

| 组件 | 输入 | 输出 | 核心逻辑 |
| --- | --- | --- | --- |
| `FaceModelSourceCatalog` | `app.ai.face.install.*` | `List<SourceSpec>`（`id/kind/url/archiveSha256/fileSha256/member/minBytes`） | 启动时校验来源形态（https，或显式允许的回环 http）；锚点缺失 → `enabled=false` 并在启动日志 WARN |
| `FaceModelFileVerifier` | 目标目录 + `SourceSpec` | `FileVerdict{present,bytes,result}` | 大小 > `minBytes`、首字节 ≠ `0x3C`、`sha256 == 锚点`；**唯一**校验实现（安装/离线校验共用） |
| `FaceModelDownloader` | `SourceSpec` + `TaskContext` + 预算 | 临时文件 `Path` | `HttpClient` 流式下载、`content-length` 进度、`isCancelled()` 检查、500 ms 节流上报；zip 需解包成员 |
| `FaceModelInstallTaskHandler` | `TaskContext`（payload=`{sourceId,reinstall}`） | 无（写注册表） | DOWNLOAD → VERIFY → WRITE → RELOAD；失败抛 `NonRetryableTaskException(category)` |
| `FaceModelInstallRegistry` | taskId | `InstallTaskView` | 进程内 `Map<taskId, snapshot>` + 活动任务 CAS；任务终止后保留 ≤10 分钟供查询 |
| `FaceModelInstaller` | actorId + `reinstall` 标志 | `InstallAccepted{taskId,existing,status}` | 锚点/开关预检 → 活动任务判重 → 互斥（`FaceOperationGuard`）→ 提交任务 |
| `FaceModelOperationsController` | HTTP | 见 §2.2.2 | 全部 `@PreAuthorize("hasAnyRole('OWNER','ADMIN')")` |

**B. 后端服务管理层（`com.cloudalbum.ai.face`）**

- `FaceOperationGuard`：进程内单例，`NONE/INSTALLING/RELOADING`，`tryBeginInstall/tryBeginReload/end/current`；`assertIndexAllowed()`。
- `FaceEngineReloader`：`ReloadResult reload(Trigger)`（`Trigger=MANUAL|INSTALL`）；`tryLock` 防并发；`orTimeout(30s)`；超时后异步关闭迟到会话；写状态 + 审计 + 结构化日志。
- `OnnxFaceEngine`：新增 `reload()/detachForInstall()/reattach()`；引入 `FaceSessionFactory`（包内可见接口，便于单测注入假会话）。
- `FaceEngineStatus`：4 态 + 时间戳 + `lastReload*`；保持"不保存异常原文/路径"。

**C. 前端（追加，不新建页面）**

- `web/src/api/modules/face.ts`：`install/reinstall/installStatus/cancelInstall/reload/verifyLocal`；`ModelStatus` 追加可选字段。
- `web/src/api/types.ts`：`FaceInstallView`、`FaceInstallFile`、`FaceReloadResult`、`FaceFailureCategory`。
- `SystemComponentsPanel.vue`：`face.model` 操作区 + 安装确认对话框 + 进度轮询 + 高亮。
- `SystemSettingsView.vue`：`?tab=` / `?focus=` 初始定位。
- `PeopleActionReason.vue` + `PeopleView.vue`：跳转按钮 / "联系管理员"文案。

**D. 验证资产（零新增依赖）**

- `server/src/test/java/.../face/install/*`（4 个测试类，见 §2.7.4）。
- `scripts/verify/mock-face-source.mjs`（Node 内置 `http`，固定端口 18765，可构造 HTML/短文件/慢速/挂起/哈希不符）。
- `scripts/verify/v3-face-install.mjs`（面板五类操作 + 跳转 + DOM 契约）。

## 1.2 存量功能详细分析

### 1.2.1 引擎生命周期（当前只有"一次性初始化"，且对外不可见）

| 维度 | 现状（实测行号） | 设计约束 |
| --- | --- | --- |
| 初始化时机 | `@PostConstruct init()`（`OnnxFaceEngine.java:46-65`）；文件不可用则 `markSkipped()` 直接 return | 必须区分"未尝试（文件缺失）"与"加载失败"；重载必须复用同一套分类逻辑 |
| 会话持有 | `volatile env/detectSession/embedSession`（`:42-44`） | 重载交换必须是**原子引用替换**，不得逐个置 null（会出现"只有一个会话可用"的中间态） |
| 并发安全 | `detect()`/`embed()` 直接读 `volatile`（`:109`、`:236`），无锁 | 重建期间必须阻止读半初始化会话 → 读锁 + 写锁；`detect/embed` 为读，`reload` 交换为写 |
| 失败处理 | `catch` → `markFailed` + `log.warn` + `closeQuietly()`（`:60-64`） | 失败必须保留旧会话（Q8=A）；`closeQuietly()` 需改为"只关闭传入的会话快照"，不能无条件清空当前引用 |
| 外部释放 | `closeQuietly()` 私有（`:288-301`） | Windows 下覆盖模型文件前必须释放会话（RV5）→ 需 `detachForInstall()` |
| 失败分类 | `FaceEngineStatus.classify()` 4 类中文（`:45-57`） | 保持 4 类中文不变（spec 9.3(2)）；安装分类另立枚举并映射（D5） |
| 对外出口 | 仅 `FaceModelDiagnosticsService`（`models/reason/ready/engineState`） | 追加时间戳与重载结果；`/ai/models` 追加可选字段，不改既有字段语义 |

### 1.2.2 任务体系（能力足够，但两个语义陷阱）

| 维度 | 现状 | 设计约束 |
| --- | --- | --- |
| 处理器注册 | `TaskHandler.type()`；引擎按 Bean 收集（`InMemoryTaskEngine.java:70-78`） | 新增 `FACE_MODEL_INSTALL` 只需新加一个 `@Component`，**不得**改注册机制 |
| 幂等键 | 唯一索引（`TaskEntity.idempotencyKey`）+ `submit()` 命中返回旧任务（`:88-95`） | **固定键在终态后仍存在** → 安装绝不能用固定键（否则重试永远是旧 `FAILED`）；见 §2.2.4 |
| 失败重试 | `execute()` 捕获异常 → `fail(..., retryable=true)`；`attempt < maxAttempts(3)` 则 `RESUMABLE` + 自动重新入队（`:259-282`） | 安装是"大文件 + 强副作用"，自动重试会重复下载并可能覆盖 → 必须可"不可重试"（D6） |
| 取消 | `cancel()` 置 `CANCELLED` + `cancelFlags`；handler 正常 return 时 `execute()` 依据 flag 置 `CANCELLED`（`:246-251`） | 取消时 handler **正常 return**（不抛异常），否则会走 `fail()` 进入重试 |
| 进度 | `updateProgress()` 每次写库（`:291-304`）；`TaskContext.progress(percent, done, total)` | 下载循环内必须 ≤1 次/500 ms 节流（DFX 7.1(5)、写放大） |
| 任务恢复 | `run()` 把 `RUNNING` 改 `RESUMABLE` 并重新入队（`:170-182`） | 进程重启后安装任务若被重新执行，必须能"已合法文件直接 SKIPPED"（幂等续装，Q6=A） |
| 任务记录 | H2 内存，重启丢失（spec DFX 7.2(7)） | 安装视图必须"以文件 + 引擎为准"，任务记录只作辅助（RV7） |

### 1.2.3 组件探针与诊断口径（不得另立第二套）

| 维度 | 现状 | 设计约束 |
| --- | --- | --- |
| `face.model` 四态 | `OK→NORMAL`；`ENGINE_FAILED/DISABLED→DEGRADED`；其余 `→MISSING`（`SystemComponentsService.java:158-164`） | **不改映射**；只追加 `detail` 键（`installEnabled/installActiveTaskId/reloadState/lastReload*`） |
| `face.model.hint` | 固定"执行 pwsh scripts/fetch-face-models.ps1…安装后需重启后端"（`:181-183`） | 必须**保留**该命令（AC-S7、V1 断言）；追加"或在下方安装/修复"一句 |
| 探测编排 | 8 线程池 + 单项 500 ms `orTimeout` + 整体 1800 ms（`:94-121`） | 追加字段不得引入 I/O；`lastReload*` 必须读内存快照（≤1 ms） |
| `dirAlias` | 固定 `<数据根>/models/face`（`ModelRegistry.java:117-119`） | 安装目标目录 = `registry.modelDir()` 的解析结果，**前端不得拼路径**（AC-FI9/AC-FP7） |
| 工具包条目 | 5 条 → 4 组（`ToolchainProbe` 形态，`:280-345`） | 条目数与分组**不变**；`toolchain.face.*` 的 `hint` 同步追加"面板可安装" |
| 脱敏 | `PathMasker` 三类别名 | 安装响应/日志/审计**不得**出现 URL（新增"URL 掩码"职责到 `PathMasker` 或安装域私有工具） |

### 1.2.4 前端现状（可扩展点与必须保持的断言）

| 维度 | 现状 | 设计约束 |
| --- | --- | --- |
| 设置页 tab | `activeTab` 固定 `'overview'`（`SystemSettingsView.vue:18`）；`onTabChange`（`:224-228`）只有 config/audit/tasks；`components` tab 已存在且 `lazy`（`:367-369`） | 支持 `?tab=components`；`components` 加载由面板 `onMounted` 负责，**不**在 `onTabChange` 重复加载（避免 V20 计数变成 2） |
| `?tab=` 不存在 | 无 `route.query` 读取 | 新增初始化 + `watch`，且**只接受白名单 tab 名**（防注入非法值） |
| 面板 DOM | 组件行只有 `data-status`（`:63-68`）；工具包行同样（`:80-88`） | 追加 `data-component-id`（仅组件行）；追加操作区容器 `class="component-actions"`；**不改** `v-for` 结构（保证条目数不变） |
| 原因区 DOM | `el-alert.face-reason` + `data-reason`（`PeopleActionReason.vue:13-25`）；渲染条件 `v-if="indexReasonText && primaryReason"`（`PeopleView.vue:340-347`） | 插槽放在 `el-alert` 默认插槽内 → `.face-reason` 数量仍为 1；`data-reason` 取值不变 |
| 动作可用性 | `indexDisabled/clusterDisabled`（`PeopleView.vue:52-61`） | 跳转按钮可见性用 `auth.isAdmin`（`MANAGE_SYSTEM` 同义），**不得**复用 `canEdit`（EDITOR 有 `EDIT_META` 但无 `MANAGE_SYSTEM`） |
| 错误文案 | `indexFaces` 409 文案"安装模型并重启后端"（`:144`） | 保留"重启后端"，追加"或在系统设置重载"（不破坏既有断言） |
| 前端构建 | `vue-tsc --noEmit` 严格；`any` 禁用 | 新类型必须精确（`FaceInstallView` 等），**禁止** `any` |

---

# 二、增量设计方案

## 2.1 实现模型

### 2.1.1 上下文视图

```plantuml
@startuml
skinparam componentStyle rectangle
left to right direction

actor "OWNER/ADMIN" as Admin
actor "EDITOR" as Editor
component "系统设置 /settings/system\n组件与工具包" as Panel
component "人物页 /people\n原因区" as People
component "后端 :8080\n安装任务 · 重载 · 离线校验 · 诊断" as BE
component "任务引擎(进程内)\n进度/取消/日志/重试" as Task
database "H2 内存库\n(任务记录 · 审计)" as DB
component "宿主机文件系统\n<数据根>/models/face\n.part / .downloading" as FS
component "官方模型来源\n(服务端白名单 + 双锚点)" as Src
component "ONNX Runtime\nOrtSession 释放/重建" as ORT
component "审计(异步 best-effort)" as Audit

Admin --> Panel : 安装/修复 · 重装 · 重新加载引擎\n离线校验 · 重新检测（≤1 次/动作）
Editor --> People : 人物识别 / 聚类（不变）
People --> BE : GET /ai/models（不变 + 可选字段）
People --> Admin : 原因区“前往系统设置”\n(仅 MODEL_MISSING/MODEL_CORRUPTED/ENGINE_FAILED)
Panel --> BE : 安装/重载/校验/状态（仅 OWNER/ADMIN）
BE --> Task : submit(FACE_MODEL_INSTALL)\n/cancel（≤5 s 生效）
BE --> Src : 仅任务内访问（无客户端 URL）
BE --> FS : .part → ATOMIC_MOVE\n读文件事实
BE --> ORT : 锁外新建 → 锁内交换 → 关旧
BE --> DB : 任务/审计（不新增表）
BE --> Audit : FACE_MODEL_INSTALL_SUBMIT/RESULT\nFACE_ENGINE_RELOAD（脱敏）
@enduml
```

调用频率与协议约束：

| 链路 | 协议 | 频率 | 超时 |
| --- | --- | --- | --- |
| 面板 → 安装/重载/校验 | HTTPS（同源 `/api/v1`） | 人工触发 | 提交 ≤500 ms（异步） |
| 面板 → 安装进度 | HTTPS GET | 1 次/秒，最长 11 分钟 | 每次 3 s |
| 面板 → `/ai/models`（重载后轮询） | HTTPS GET | 1 次/秒，最长 35 s | 3 s |
| 后端 → 官方来源 | HTTPS（配置固定） | 1 次/文件，串行 | 连接 15 s / 读 30 min / 总 10 min |
| 后端 → ONNX Runtime | 进程内 | 每次重载 2 个会话 | 30 s 上限 |

### 2.1.2 服务/组件总体架构

```plantuml
@startuml
skinparam componentStyle rectangle

package "ai.face（诊断与动作单一事实源）" {
  [ModelRegistry\n文件事实 + ModelReason] as MR
  [FaceEngineStatus\n4 态 + 时间戳 + lastReload*] as FES
  [OnnxFaceEngine\nSessions 快照 + 读写锁] as Engine
  [FaceSessionFactory\n(接口, 可注入假实现)] as SF
  [FaceModelDiagnosticsService\navailable/reason] as FD
  [FaceService\nindex 拦截 + guard] as FSvc
  [FaceController\n/ai/models] as FC
}

package "ai.face.install（新增）" {
  [FaceModelSourceCatalog\n白名单 + 双锚点] as CAT
  [FaceModelFileVerifier\n唯一校验实现] as VER
  [FaceModelDownloader\n流式 + 取消 + 节流] as DL
  [FaceModelInstallTaskHandler\nDOWNLOAD/VERIFY/WRITE/RELOAD] as H
  [FaceModelInstallRegistry\n活动任务 + 视图快照] as REG
  [FaceModelInstaller\n幂等 + 互斥 + 审计] as INS
  [FaceModelOperationsController\nOWNER/ADMIN] as OPS
}

package "ai.face（服务管理）" {
  [FaceOperationGuard\nNONE/INSTALLING/RELOADING] as GUARD
  [FaceEngineReloader\ntryLock + 30s 上限 + 审计] as RL
}

package "system.diagnostics（只读，仅追加 detail）" {
  [SystemComponentsService\nprobe()] as SCS
  [PathMasker] as Mask
}

package "前端" {
  [SystemComponentsPanel.vue\n五类操作 + 进度 + 高亮] as SCP
  [SystemSettingsView.vue\n?tab= / ?focus=] as SSV
  [PeopleActionReason.vue\n#actions 插槽] as PAR
  [PeopleView.vue\nprimaryReason + 跳转] as PV
  [face.ts / system.ts / types.ts] as API
}

Engine --> FES : markReady/markFailed/markReloading
Engine --> SF : 新建会话
Engine --> MR : 文件事实
SF --> Engine : Sessions
FD --> MR
FD --> FES
FD --> FC
FSvc --> FD
FSvc --> GUARD : assertIndexAllowed
H --> CAT
H --> DL
H --> VER
H --> REG : 进度/阶段/结果
H --> GUARD : begin/end INSTALLING
H --> RL : 安装后重载
H --> Engine : detachForInstall/reattach
INS --> REG
INS --> GUARD
INS --> CAT
RL --> GUARD : begin/end RELOADING
RL --> Engine : reload()
RL --> FES
OPS --> INS
OPS --> RL
OPS --> VER
OPS --> FD
SCS --> FD
SCS --> Mask
SCP --> API
SSV --> SCP
PAR --> PV
@enduml
```

依赖方向硬约束：

1. `ModelRegistry` 仍**不得**依赖 `OnnxFaceEngine`/`FaceEngineStatus`（避免构造器循环依赖）。
2. `FaceSessionFactory` 为叶子接口，`OnnxFaceEngine` 依赖它；默认实现 `OrtSessionFactory` 用 `OrtEnvironment`。
3. `install` 包不得反向被 `ai.face` 主包依赖（`FaceService` 只依赖 `FaceOperationGuard`，不依赖安装器）。
4. `system.diagnostics` 依赖 `ai.face` 的只读诊断（既有方向不变）；`ai.face` 不得依赖 `system.diagnostics`。
5. 前端不得在组件内拼 URL；全部走 `api/modules/*`。

### 2.1.3 实现设计

#### A. 安装任务状态机（对外 stage 与内部子阶段）

```plantuml
@startuml
[*] --> SUBMITTED : POST /ai/models:install
SUBMITTED --> GUARDED : tryBeginInstall()
GUARDED --> RESOLVE : 任务出队
RESOLVE --> DOWNLOAD : 来源/锚点就绪
RESOLVE --> FAILED : NO_SOURCE/锚点缺失(503 前置拦截)
DOWNLOAD --> VERIFY : 两文件落 .part 完成
DOWNLOAD --> FAILED : NETWORK_UNREACHABLE/TIMEOUT/HTTP_STATUS\nHTML_RESPONSE/SIZE_INVALID/CANCELLED/DISK_ERROR
VERIFY --> WRITE : 大小/首字节/sha256(含 zip 成员) 全部通过
VERIFY --> FAILED : CHECKSUM_MISMATCH/SIZE_INVALID
WRITE --> RELOAD : 逐文件 ATOMIC_MOVE 完成(或 SKIPPED)
WRITE --> FAILED : DISK_ERROR\n(失败后尝试 reattach 恢复旧模型)
RELOAD --> DONE : engineState=READY
RELOAD --> DONE_DEGRADED : LOAD_FAILED (文件已替换, 旧会话不可保留)
FAILED --> [*]
DONE --> [*]
DONE_DEGRADED --> [*]
@enduml
```

阶段映射（消除 spec 与需求表述差异，见 D8）：

| 内部子阶段 | 对外 `stage`（spec 9.1 固定 5 值） | 进度区间 | 说明 |
| --- | --- | --- | --- |
| `RESOLVE` | `DOWNLOAD` | 0–2% | 解析来源/锚点/目标目录；不对外暴露新枚举值 |
| `DOWNLOAD` | `DOWNLOAD` | 2–70% | 两文件顺序下载；累计字节 / 期望总字节 |
| `VERIFY` | `VERIFY` | 70–80% | 双锚点校验（zip 先校验包再校验成员） |
| `WRITE` | `WRITE` | 80–85% | 每文件独立 `.part` → `ATOMIC_MOVE`；`SKIPPED` 不占进度 |
| `RELOAD` | `RELOAD` | 85–99% | 安装后自动重载（Q7=A） |
| 完成 | `DONE` | 100% | 若重载失败但文件合法 → `DONE` + `reloadResult=FAILED`，任务 `FAILED` 分类 `LOAD_FAILED` |

分支处理策略：

| 分支 | 触发条件 | 处理策略 | 用户可见结果 |
| --- | --- | --- | --- |
| 无可用来源 | `install.enabled=false` 或锚点为空 | 提交阶段 503 `COM_009`，**不产生任务** | "安装来源未配置（请运维按文档配置锚点）" |
| 已有活动安装 | `registry.activeTask` 为非终态 | 返回既有 `taskId`，`existing=true` | "安装进行中（#id）" |
| 互斥命中 | `guard.tryBeginInstall()` 失败（RELOADING） | 409 `SYS_003`，不产生任务 | "正在重载引擎，请稍后" |
| 已安装且未确认重装 | `face.model=NORMAL` 且 `reinstall≠true` | 400 `COM_002` | "模型已安装；如需重装请确认" |
| 单文件失败 | 第二个文件失败 | 任务 `FAILED` + `files[].result=FAILED` + 首个成功文件保留（Q6=A） | "mobilefacenet.onnx 下载失败（分类），已保留 yunet.onnx" |
| 重载失败 | 文件已替换但加载失败 | `LOAD_FAILED` + 状态 `DEGRADED`（`ENGINE_FAILED`） | 指引同时含"重试重载"与"重启后端" |
| 取消 | `context.isCancelled()` | handler **正常 return** → 任务 `CANCELLED`；`finally` 删临时文件 | ≤5 s 内停止，状态不变 |

#### B. 重载状态机（含并发与超时）

```plantuml
@startuml
[*] --> IDLE_READY : 启动成功
[*] --> IDLE_NOT_ATTEMPTED : 文件缺失
[*] --> IDLE_FAILED : 启动加载失败

IDLE_READY --> RELOADING : reload(trigger)
IDLE_FAILED --> RELOADING : reload(trigger)
IDLE_NOT_ATTEMPTED --> REJECTED : 文件不可用\n409 CA-COM-006
IDLE_READY --> REJECTED : tryLock/guard 失败\n409 CA-SYS-003
IDLE_FAILED --> REJECTED : tryLock/guard 失败\n409 CA-SYS-003

RELOADING --> IDLE_READY : 新会话成立 → 交换 → 关旧\nlastReloadResult=SUCCEEDED
RELOADING --> IDLE_READY_OLD : 新会话失败但旧会话仍可用\nlastReloadResult=FAILED
RELOADING --> IDLE_FAILED : 新会话失败且无旧会话\nlastReloadResult=FAILED
RELOADING --> IDLE_READY_OLD : 超时(30 s) → 丢弃迟到会话\nlastReloadResult=FAILED / TIMEOUT
REJECTED --> [*]
IDLE_READY_OLD --> IDLE_READY : 再次 reload 成功
@enduml
```

关键实现决策（逐条给理由）：

| 决策 | 选择 | 理由 |
| --- | --- | --- |
| 新建会话的位置 | **锁外**新建（`OrtEnvironment.createSession`），锁内交换 | 加载 13 MB 可能 1–3 s；若在写锁内做，所有推理被阻塞，重载窗口不可控 |
| 交换粒度 | 不可变 `Sessions(env, detect, embed)` 单引用替换 | 避免"detect 已换、embed 未换"的中间态；`detect/embed` 读一次引用即用同一代会话 |
| 旧会话关闭时机 | 写锁内、交换后立即关闭 | 写锁排除所有读锁持有者，交换后无人引用旧快照，关闭安全且无内存翻倍（缓解 RV6） |
| 失败保留旧会话 | 天然成立（新建在锁外失败 → 旧引用未动） | 精确满足 Q8=A，不需要"回滚"代码路径 |
| 超时处理 | `orTimeout(30s)` + `AtomicReference<Sessions>` 接收迟到结果，迟到则关闭 | 线程中断不可靠（ORT 不响应中断）；防会话泄漏（DFX 7.2(4)） |
| 并发保护 | `ReentrantLock.tryLock()`（不等）+ `FaceOperationGuard` | 快速失败（409）优于排队；guard 同时挡住安装与索引 |
| 状态语义 | `engineState` = 当前可用会话；`lastReloadResult` = 最近动作 | 否则 AC-FM2 与 AC-FM7 互相矛盾（D4） |
| 安装期释放会话 | `detachForInstall()` 写锁内关闭并置 `NOT_ATTEMPTED`；失败 `reattach()` | Windows 下 ONNX 占用模型文件，覆盖会 `DISK_ERROR`（RV5） |

**安装路径下的 Q8 边界（必须显式记录）**：只有"纯重载（文件未变）"能保留旧会话。安装需要替换文件，Windows 必须先释放旧会话，因此"安装成功 + 重载失败"时**旧会话不可保留**，状态为 `DEGRADED/ENGINE_FAILED`。这不是实现缺陷，而是 OS 文件锁的必然结果（列为 D2）。

#### C. 动作互斥与索引门闸

```plantuml
@startuml
start
:提交动作（安装/重载）;
if (guard.current() == NONE?) then (是)
  :CAS 到 INSTALLING 或 RELOADING;
  :执行;
  :finally end() → NONE;
else (否)
  :409 CA-SYS-003;
  :不产生任务/不加载会话;
endif
stop

start
:POST /ai:face-index;
if (guard.current() != NONE?) then (是)
  :409 CA-SYS-003\n"正在安装/重载人脸模型，请稍后";
  :不新增任务;
else (否)
  :原有 diagnostics.ready() 判定;
  :提交任务（语义不变）;
endif
stop
@enduml
```

约束：
1. 门闸只在**提交阶段**与**动作执行期间**生效，不改 `FaceIndexTaskHandler` 内部（已提交的索引任务可继续跑；其推理受引擎读锁保护）。
2. 已提交索引任务若持有读锁，重载写锁会等待其完成（单图 <1 s），不会死锁（加锁顺序固定：先 guard 再写锁）。
3. guard 为进程内单例；单实例部署下等价于全局互斥（spec 6.2）。多实例部署不在本版范围（写入 §2.9 D 项）。

#### D. 前端状态机（面板操作区）

```plantuml
@startuml
start
:进入 tab / 点击“重新检测”;
:GET /system/components;
if (face.model 存在?) then (是)
  :渲染 5 类操作（按状态）;
else (否)
  :仅提示“状态接口不可用”;
endif

:用户点击操作;
if (动作 == 安装/修复 或 重装?) then (是)
  if (许可已确认(会话内)?) then (否)
    :弹出确认（约 13 MB / 需联网 / 非商业研究）;
  endif
  :POST 安装（reinstall 由状态决定）;
  :installPhase=submitting;
  :1 s 轮询 installStatus;
elseif (动作 == 重新加载引擎?) then (是)
  :POST reload → 202;
  :1 s 轮询 /ai/models（≤35 s）;
elseif (动作 == 离线校验?) then (是)
  :POST verify（同步 ≤5 s）;
else (重新检测)
  :load();
endif

:动作结束 → 自动 load() 一次;
:更新四态 + 操作区结果;
stop
@enduml
```

## 2.2 接口设计

### 2.2.1 总体设计

| 分类 | 契约 | 稳定性 | 变更策略 |
| --- | --- | --- | --- |
| 模型诊断读取 | `GET /api/v1/ai/models` | 稳定 | **仅追加**可选字段（`engineState/failureCategory/lastAttemptAt/lastSucceededAt/lastReloadResult/lastReloadCategory/lastReloadElapsedMs`）；既有 `kind/version/available/reason/fileName/dirAlias/bytes/license` 不变 |
| 安装提交 | `POST /api/v1/ai/models:install`（新增） | 实验 | 新接口；请求体只允许 `{reinstall}`，**出现任何 URL/镜像字段 → 400** |
| 安装查询 | `GET /api/v1/ai/models/install/{taskId}`（新增） | 实验 | 只读；未命中 → 404 `COM_005` |
| 安装取消 | `POST /api/v1/ai/models/install/{taskId}:cancel`（新增） | 实验 | 复用 `InMemoryTaskEngine.cancel()`；仅允许 `FACE_MODEL_INSTALL` |
| 引擎重载 | `POST /api/v1/ai/models:reload`（新增） | 实验 | 202 + 受理信息；结果经 `/ai/models` + `lastReload*` 观察 |
| 离线校验 | `POST /api/v1/ai/models:verify`（新增） | 实验 | 同步只读，≤5 s |
| 组件状态 | `GET /api/v1/system/components` | 稳定 | `face.model.detail` **追加**键；条目数 7 + 5（4 组）不变；四态不扩展 |
| 任务通用接口 | `/api/v1/tasks*` | 稳定 | **零变更**（安装任务仍可在任务中心看到、可取消/重试） |
| 索引/聚类 | `/api/v1/ai:face-index`、`/ai:face-cluster` | 稳定 | 请求/成功响应不变；`index` 新增"动作进行中 → 409 `SYS_003`"分支（错误路径扩展） |
| 配置 | `/api/v1/configs` | 稳定 | `app.ai.face.install.*`/`app.ai.face.reload.*` **不进白名单** → 写入 422 `SYS_004` |

### 2.2.2 接口清单

#### ① `POST /api/v1/ai/models:install`（新增，OWNER/ADMIN）

```java
public record InstallRequest(Boolean reinstall, Boolean confirmLicense) {}
public record InstallAccepted(Long taskId, String status, Boolean existing) {}
```

- **业务说明**：提交服务端受控安装任务；同一时刻仅 1 个活动安装会话。
- **前置条件**：OWNER/ADMIN；`app.ai.face.install.enabled=true` 且两个来源锚点非空；无 `RELOADING`；若 `face.model=NORMAL` 则 `reinstall=true` 且 `confirmLicense=true`。
- **后置条件**：新增 1 个 `FACE_MODEL_INSTALL` 任务（或返回既有活动任务）；不触碰目标文件（下载发生在任务内）。
- **异常映射**：

| 情形 | HTTP | 错误码 | 文案（不含路径/URL） |
| --- | --- | --- | --- |
| 请求含 `url`/`mirror`/`source` 等未定义字段 | 400 | `CA-COM-002` | 不支持自定义下载来源 |
| 来源未配置/锚点为空 | 503 | `CA-COM-009` | 安装来源未配置，请运维按部署手册配置锚点 |
| 重载进行中 | 409 | `CA-SYS-003` | 正在重载人脸引擎，请稍后 |
| 已安装未确认重装 | 400 | `CA-COM-002` | 模型已安装；如需重装请确认 |
| 非 OWNER/ADMIN | 403 | `CA-COM-004` | 无权执行此操作 |

- **幂等语义**：命中活动任务 → 200/202 + `existing=true` + 同一 `taskId`；**不保证**历史终态任务可复用（见 §2.2.4）。
- **审计**：提交成功即发 `FACE_MODEL_INSTALL_SUBMIT`（`detail={sourceId, reinstall}`）。

#### ② `GET /api/v1/ai/models/install/{taskId}`（新增，OWNER/ADMIN）

```java
public record InstallFileResult(String fileName, String result, long bytes) {}
public record InstallTaskView(Long taskId, String status, String stage, Integer progress,
                              Long doneBytes, Long totalBytes, String failureCategory,
                              List<InstallFileResult> files, String reloadResult,
                              String reloadCategory, Long durationMs, Boolean cancelled) {}
```

- **业务说明**：安装任务的阶段化视图（面板轮询用）。`stage ∈ {DOWNLOAD,VERIFY,WRITE,RELOAD,DONE}`（spec 9.1(3)，**不新增枚举**）；`progress` 可为 `null`（无 `content-length` 时用 `doneBytes`，不伪造百分比）。
- **一致性约束**（spec 9.1(9)）：
  - `status=SUCCEEDED` ⇒ 两文件 `result ≠ FAILED` 且 `reloadResult ≠ FAILED`；
  - `status=FAILED` ⇒ `failureCategory` 非空；
  - `status=CANCELLED` ⇒ `cancelled=true`，`failureCategory=CANCELLED`（可选）。
- **脱敏**：`files[].fileName` 只允许 `yunet.onnx`/`mobilefacenet.onnx`；**不含** `path`；`failureCategory` 只允许枚举名。
- **未命中**：`404 CA-COM-005`（任务记录为内存态，重启后 404 属预期；前端提示"任务记录已随重启清理，请以模型状态为准"）。

#### ③ `POST /api/v1/ai/models/install/{taskId}:cancel`（新增，OWNER/ADMIN）

- **业务说明**：取消进行中的安装（≤5 s 停止下载并清理临时文件）。
- **前置条件**：任务存在、`type=FACE_MODEL_INSTALL`、非终态。
- **后置条件**：任务 → `CANCELLED`；目标目录文件集合不变；无 `.part`/`.downloading` 残留。
- **异常映射**：任务不存在 `404 CA-SYS-001`；已终态 `409 CA-SYS-002`；非本人/非 OWNER-ADMIN `403 CA-COM-004`。
- **实现复用**：直接调用 `InMemoryTaskEngine.cancel(taskId)`（不重复实现），仅在 controller 层校验 `type`。

#### ④ `POST /api/v1/ai/models:reload`（新增，OWNER/ADMIN）

```java
public record ReloadAccepted(String status, String startedAt) {}
```

- **业务说明**：进程内重载引擎（不重启 PID）。**异步**执行，立即返回 202。
- **前置条件**：文件事实可用（两文件 `OK`）；无 `INSTALLING`；无并发重载。
- **后置条件**：`engineState` 经历 `RELOADING → READY|FAILED(保留旧会话则仍 READY)`；写 `lastAttemptAt/lastSucceededAt/lastReload*`；发 `FACE_ENGINE_RELOAD` 审计。
- **异常映射**：

| 情形 | HTTP | 错误码 | 文案 |
| --- | --- | --- | --- |
| 模型文件不可用（`MISSING`） | 409 | `CA-COM-006` | 请先安装人脸模型（`<数据根>/models/face`）后再重载 |
| 安装进行中 | 409 | `CA-SYS-003` | 安装进行中，请稍后 |
| 并发重载 | 409 | `CA-SYS-003` | 正在重载，请稍候 |
| `enabled=false` | 409 | `CA-COM-006` | 人脸功能已关闭（`app.ai.face.enabled=false`），需改配置并重启 |

- **可观测**：`GET /ai/models` 的 `lastReloadResult`（`SUCCEEDED/FAILED`）+ `lastReloadElapsedMs` + `lastReloadCategory`；`engineState=RELOADING` 期间前端显示"重载中"。
- **为什么异步（D7）**：DFX 7.1(2) 要求 P95 ≤500 ms；同步加载 13 MB 必然超。spec 8.2.2 的"202/200 + 结果"中 202 分支被采用，结果通过状态字段观察。

#### ⑤ `POST /api/v1/ai/models:verify`（新增，OWNER/ADMIN）

```java
public record VerifyFileView(String fileName, boolean present, long bytes, String result) {}
public record VerifyResult(String verdict, List<VerifyFileView> files) {}
```

- **业务说明**：**离线**校验已放置到 `<数据根>/models/face` 的两个文件（不联网、不加载会话）。
- **校验口径（D3）**：`present` + `bytes > minBytes` + 首字节 ≠ `0x3C` + `sha256 == 锚点`。
  **不**创建 ONNX 会话：锚点一致即等价于"内容与官方一致 ⇒ 结构合法"；可加载性由 `reload` 判定（避免与运行中引擎争用、避免 13 MB 二次加载）。
- **异常映射**：锚点未配置 → 503 `COM_009`；目录不存在 → 200 + `verdict=NOT_INSTALLED`（不是错误）。
- **性能**：同步哈希 2 文件（≤15 MB）预算 ≤5 s；实测应 <500 ms（本地盘）。
- **审计**：不审计（只读、无副作用）；仅结构化日志 `face.verify verdict=… elapsedMs=…`。

#### ⑥ `GET /api/v1/ai/models`（既有，仅追加）

```java
public record ModelStatus(
        String kind, String version, boolean available,
        ModelReason reason, String fileName, String dirAlias, long bytes, String license,
        // 追加（可空；null 不序列化，见 spring.jackson.default-property-inclusion=non_null）
        String engineState, String failureCategory,
        String lastAttemptAt, String lastSucceededAt,
        String lastReloadResult, String lastReloadCategory, Long lastReloadElapsedMs) {}
```

- **兼容性**：既有字段名与语义不变；`TreeAssetApiTest` 只断言 `available`，不受影响；前端按可选字段容错。
- **一致性**：`engineState` 为 `READY` ⇒ `available=true`（文件 OK 时）；`failureCategory` 仅 4 类中文。

#### ⑦ `GET /api/v1/system/components`（既有，`face.model.detail` 追加）

追加键（全部为短字符串/布尔/数字，符合既有 `detail` 约束）：

| 键 | 类型 | 语义 |
| --- | --- | --- |
| `installEnabled` | boolean | 来源与锚点是否就绪（false 时前端不渲染安装按钮，只留脚本 hint） |
| `installActiveTaskId` | number/null | 活动安装任务 id（前端进入 tab 即恢复"安装中"状态） |
| `reloadState` | string | `IDLE/RELOADING`（过程态只在操作区表达，**不进**四态） |
| `lastReloadResult` | string/null | `SUCCEEDED/FAILED/SKIPPED` |
| `lastReloadElapsedMs` | number/null | 最近一次重载耗时 |
| `lastAttemptAt` / `lastSucceededAt` | string/null | ISO-8601 |

> `face.model.status`（四态）与 `hint` **不变**；`hint` 文本追加"或在下方安装/修复"一句，`pwsh scripts/fetch-face-models.ps1` 命令**必须保留**。

### 2.2.3 请求/响应示例（脱敏后）

安装提交（第二次点击命中活动任务）：

```json
{ "code": 0, "message": "ok", "data": { "taskId": 91, "status": "RUNNING", "existing": true } }
```

安装视图（下载中，无 `content-length` 时不伪造百分比）：

```json
{
  "code": 0,
  "data": {
    "taskId": 91, "status": "RUNNING", "stage": "DOWNLOAD",
    "progress": null, "doneBytes": 4718592, "totalBytes": null,
    "failureCategory": null,
    "files": [
      { "fileName": "yunet.onnx", "result": "PENDING", "bytes": 0 },
      { "fileName": "mobilefacenet.onnx", "result": "PENDING", "bytes": 0 }
    ],
    "reloadResult": null, "reloadCategory": null, "durationMs": 18342, "cancelled": false
  }
}
```

### 2.2.4 幂等键与"重试"语义（关键设计，避免唯一索引占位陷阱）

| 项 | 设计 | 理由 |
| --- | --- | --- |
| 幂等键形态 | `face-model-install:{seq}`，`seq` 为进程内 `AtomicLong`（长度 < 40，远小于 96 上限） | 固定键在 `TaskEntity` 唯一索引下**永久占位**（`InMemoryTaskEngine.submit:88-95`）→ 第二次安装永远返回旧 `FAILED` |
| "重复点击"判定 | 不用幂等键，用 `FaceModelInstallRegistry.activeTaskId`（非终态即命中） | 语义更准（"正在安装"而不是"曾安装过"）；避免依赖数据库残留 |
| 并发保护 | `synchronized` 内"判活动 + 生成 key + submit + 记 active"；跨进程不保证（单实例，spec 6.2） | 进程内 CAS 足够；唯一索引仍兜底同键并发 |
| 重试 | 用户再次点击 → 新 `taskId`；payload 携带 `reinstall`；已合法文件 `SKIPPED`（Q6=A）不重复下载 | 幂等续装；进度可解释 |
| 任务中心"重试" | `POST /tasks/{id}:retry` 仍可用（对 `FAILED` 任务）：重新入队同一 payload → 因已有合法文件而 `SKIPPED` | 与前端"重新安装"等价，不新增语义 |

## 2.3 数据模型

### 2.3.1 设计目标

1. **不新增表、不新增列、不做迁移**（spec 0.1）；任务复用 `task` 表，安装阶段/文件结果放在进程内注册表。
2. 支持场景：安装进度与阶段、失败分类、部分安装、重载结果、离线校验、脱敏输出。
3. 性能：安装视图读取 ≤5 ms（纯内存）；`/ai/models` 追加字段后 P95 仍 ≤300 ms；`/system/components` P95 仍 ≤2 s。
4. 生命周期：安装视图在任务终态后保留 10 分钟（面板轮询窗口 11 分钟）后清理；`FaceEngineStatus` 为进程级单例。
5. 兼容：`ModelStatus` 追加字段可缺省；`TaskDto` 零变更；`SystemComponents` 条目数不变。

### 2.3.2 模型实现

```plantuml
@startuml
skinless
enum ModelReason {
  OK
  DISABLED
  DIR_MISSING
  FILE_MISSING
  FILE_TOO_SMALL
  UNREADABLE
  ENGINE_FAILED
}
enum EngineState {
  NOT_ATTEMPTED
  READY
  FAILED
  RELOADING
}
enum FaceFailure {
  NETWORK_UNREACHABLE
  HTTP_STATUS
  HTML_RESPONSE
  CHECKSUM_MISMATCH
  SIZE_INVALID
  DISK_ERROR
  TIMEOUT
  CANCELLED
  LOAD_FAILED
  CONCURRENT_OPERATION
  UNKNOWN
}
enum ReloadOutcome {
  SUCCEEDED
  FAILED
  SKIPPED
}
enum InstallFileResult {
  PENDING
  INSTALLED
  SKIPPED
  FAILED
}
enum OperationState {
  NONE
  INSTALLING
  RELOADING
}

class FaceEngineStatus {
  state : EngineState
  failureCategory : String
  lastAttemptAt : Instant
  lastSucceededAt : Instant
  lastReloadResult : ReloadOutcome
  lastReloadCategory : FaceFailure
  lastReloadElapsedMs : long
  +markReloading()
  +markReady()
  +markFailed(Throwable)
  +markReload(ReloadOutcome, FaceFailure, long)
  +snapshot() : Snapshot
}
class Sessions {
  env : OrtEnvironment
  detect : OrtSession
  embed : OrtSession
}
class OnnxFaceEngine {
  sessions : volatile Sessions
  readWriteLock : ReentrantReadWriteLock
  +reload() : ReloadResult
  +detachForInstall() : void
  +reattach() : ReloadResult
  +available() : boolean
  +detect(BufferedImage) : List
  +embed(BufferedImage) : byte[]
}
class FaceOperationGuard {
  state : OperationState
  +tryBeginInstall() : boolean
  +tryBeginReload() : boolean
  +end() : void
  +assertIndexAllowed() : void
}
class SourceSpec {
  id : String
  kind : ModelKind
  url : String
  archiveSha256 : String
  fileSha256 : String
  member : String
  minBytes : long
}
class InstallSnapshot {
  taskId : Long
  status : String
  stage : String
  progress : Integer
  doneBytes : Long
  totalBytes : Long
  failureCategory : FaceFailure
  files : List
  reloadResult : ReloadOutcome
  reloadCategory : FaceFailure
  durationMs : Long
}
class FaceModelInstallRegistry {
  activeTaskId : Long
  snapshots : Map
  +begin(actorId) : Long
  +update(taskId, stage, percent, done, total)
  +fileResult(taskId, fileName, result, bytes)
  +finish(taskId, status, category, reloadResult)
  +view(taskId) : InstallSnapshot
}

OnnxFaceEngine --> Sessions : 持有 0..1
OnnxFaceEngine --> FaceEngineStatus : 写 1
OnnxFaceEngine --> FaceOperationGuard : 读 1
FaceModelInstallRegistry --> InstallSnapshot : 产生 0..N
FaceModelInstallRegistry --> FaceOperationGuard : 写 1
InstallSnapshot --> FaceFailure : 输出
InstallSnapshot --> InstallFileResult : 含 0..2
SourceSpec --> FaceFailure : 不产生
@enduml
```

对象约束：

1. `Sessions` 不含路径，不序列化；关闭顺序固定 `detect → embed → 保持 env 复用`。
2. `FaceEngineStatus` **禁止**保存 `Throwable.message`/`toString()`；`failureCategory` 仅 4 类中文。
3. `FaceFailure` 为动作层单一事实源（spec 9.2 全 11 值，**只允许追加**）；`engineFailureCategory`（4 类中文）由 `classify()` 生成，二者映射见 D5。
4. `InstallSnapshot.files` 固定两条（`yunet.onnx`、`mobilefacenet.onnx`），顺序稳定；不含 `path`。
5. 前端类型（`web/src/api/types.ts` 追加）：

```ts
export type FaceFailureCategory =
  | 'NETWORK_UNREACHABLE' | 'HTTP_STATUS' | 'HTML_RESPONSE' | 'CHECKSUM_MISMATCH'
  | 'SIZE_INVALID' | 'DISK_ERROR' | 'TIMEOUT' | 'CANCELLED'
  | 'LOAD_FAILED' | 'CONCURRENT_OPERATION' | 'UNKNOWN'

export type FaceInstallStage = 'DOWNLOAD' | 'VERIFY' | 'WRITE' | 'RELOAD' | 'DONE'
export type FaceInstallFileResult = 'PENDING' | 'INSTALLED' | 'SKIPPED' | 'FAILED'
export type FaceReloadResult = 'SUCCEEDED' | 'FAILED' | 'SKIPPED'

export interface FaceInstallFile { fileName: string; result: FaceInstallFileResult; bytes: number }
export interface FaceInstallView {
  taskId: number
  status: string
  stage: FaceInstallStage | null
  progress: number | null
  doneBytes: number | null
  totalBytes: number | null
  failureCategory: FaceFailureCategory | null
  files: FaceInstallFile[]
  reloadResult: FaceReloadResult | null
  reloadCategory: FaceFailureCategory | null
  durationMs: number | null
  cancelled: boolean
}
```

## 2.4 安装/重载的关键判定口径（单一事实源）

### 2.4.1 下载与校验的拒绝矩阵（AC-FI5/FI6/FI7/AC-FP7）

| 检查项 | 判据 | 失败分类 | 是否可达最终路径 |
| --- | --- | --- | --- |
| 来源标识 | 请求中任何 `url/mirror/source/endpoint` 字段 → 400 | 不产生任务 | 否 |
| 来源形态 | `https://`；`http://` 仅当 `allow-http-loopback=true` 且 host ∈ {`127.0.0.1`,`localhost`}；启动时校验，非法则 `installEnabled=false` + WARN | `NO_SOURCE`（启用层拒绝） | 否 |
| HTTP 状态 | 仅 200（`HttpClient.Redirect.NORMAL` 后仍非 200 → 拒） | `HTTP_STATUS` | 否 |
| 内容类型 | `content-type` 含 `text/html` → 拒 | `HTML_RESPONSE` | 否 |
| 首字节 | `0x3C`（`<`）→ 拒 | `HTML_RESPONSE` | 否 |
| 长度 | `< minBytes`（默认 1024）→ 拒 | `SIZE_INVALID` | 否 |
| 压缩包锚点 | zip 的 `sha256 != archiveSha256` → 拒 | `CHECKSUM_MISMATCH` | 否 |
| 成员锚点 | 解包成员 `w600k_mbf.onnx` 的 `sha256 != fileSha256` → 拒 | `CHECKSUM_MISMATCH` | 否 |
| 文件锚点 | 单文件 `sha256 != fileSha256` → 拒 | `CHECKSUM_MISMATCH` | 否 |
| 目标目录 | 必须是 `registry.modelDir()` 解析结果；不得以任何形式指向 `web/` 下 | `DISK_ERROR`（前置拒绝） | 否 |
| 原子写 | 仅 `Files.move(part, target, ATOMIC_MOVE)`；跨文件系统不允许（`.part` 与 target 同目录） | `DISK_ERROR` | 否 |

**拒绝即不留痕**：任一检查失败 → 删除 `.part`、不触碰 target、不关闭旧会话（下载与校验阶段完全"旁路"）。

### 2.4.2 写入阶段的可回滚序列（解决 Windows 文件占用与"安装失败不得降级"）

```plantuml
@startuml
start
:两文件 .part 均通过校验;
if (target 已存在且校验通过?) then (是)
  :result=SKIPPED（不写、不动会话、mtime 不变）;
else (否)
  :detachForInstall()（写锁内关旧会话）;
  :Files.move(.part → target, ATOMIC_MOVE);
  if (move 失败?) then (是)
    :result=FAILED 分类 DISK_ERROR;
    :reattach()（用当前文件重建会话）;
    :整理结果 → 任务 FAILED;
    stop
  endif
  :result=INSTALLED;
  :RELOAD（安装后自动重载）;
endif
stop
@enduml
```

要点：
1. `SKIPPED` 判定在 `detach` **之前**，因此"已合法文件"路径完全不动会话（保障 DFX 7.2(3)：安装失败不改变既有可用状态）。
2. `detach → move` 窗口极小（move 是元数据操作）；`move` 失败立即 `reattach()` 恢复旧模型可用性（`reattach` 复用 `reload()` 的实现）。
3. 仅"确有文件被替换"时才重载；全 `SKIPPED` 时 `reloadResult=SKIPPED`（AC-FI8）。

### 2.4.3 失败分类的判定顺序（互斥、可解释）

```plantuml
@startuml
start
if (已取消?) then (是)
  :CANCELLED;
elseif (互斥/并发命中?) then (是)
  :CONCURRENT_OPERATION;
elseif (来源未配置?) then (是)
  :NO_SOURCE→(对外映射 UNKNOWN + hint 配置指引);
elseif (连接/DNS/代理失败?) then (是)
  :NETWORK_UNREACHABLE;
elseif (超时(读/总)?) then (是)
  :TIMEOUT;
elseif (HTTP 非 200?) then (是)
  :HTTP_STATUS;
elseif (HTML 特征?) then (是)
  :HTML_RESPONSE;
elseif (长度不足?) then (是)
  :SIZE_INVALID;
elseif (锚点不符?) then (是)
  :CHECKSUM_MISMATCH;
elseif (写盘/移动失败?) then (是)
  :DISK_ERROR;
elseif (加载失败?) then (是)
  :LOAD_FAILED;
else
  :UNKNOWN;
endif
stop
@enduml
```

分类 → 用户文案（面板展示，前端常量表，只允许追加）：

| 分类 | 文案 | 可重试 |
| --- | --- | --- |
| `NETWORK_UNREACHABLE` | 无法连接模型来源（检查网络/代理后重试） | 是 |
| `HTTP_STATUS` | 来源返回异常状态（可重试；持续失败需服务端换源） | 是 |
| `HTML_RESPONSE` | 响应不是模型文件（多为代理/门户页拦截） | 是 |
| `CHECKSUM_MISMATCH` | 来源内容已变化，已拒绝安装（需运维更新锚点） | 否 |
| `SIZE_INVALID` | 文件不完整（疑似截断或指针文件） | 是 |
| `DISK_ERROR` | 写入失败（检查权限/占用/磁盘空间后重试） | 是 |
| `TIMEOUT` | 下载超时（可重试） | 是 |
| `CANCELLED` | 已取消 | 是 |
| `LOAD_FAILED` | 文件已安装但引擎无法加载（可重试重载；仍失败请重启后端） | 是 |
| `CONCURRENT_OPERATION` | 已有安装/重载进行中，请稍后 | 是 |
| `UNKNOWN` | 安装失败（查看后端日志分类后重试） | 是 |

### 2.4.4 时间预算与节流

| 项 | 值 | 依据 |
| --- | --- | --- |
| 连接超时 | 15 s | Q5（对齐 `MapPackTaskHandler:44-47`） |
| 读取超时 | 30 min | Q5 |
| 任务总时长上限 | 10 min | Q5（超时 → `TIMEOUT`；已成功文件保留，重试时 `SKIPPED`） |
| 并发安装会话 | 1 | Q5；`max-concurrent` 仅允许 1，配置 >1 视为非法（启动 WARN 并降为 1） |
| 进度上报节流 | 500 ms | DFX 7.1(5) 写放大 |
| 重载上限 | 30 s | spec 7.1(2)/Q7 |
| 安装视图保留 | 10 min（终态后） | 面板轮询 ≤11 min，留 1 min 余量 |
| 取消生效 | ≤5 s | DFX 7.2(8)（下载循环每块检查） |

## 2.5 文件级改动清单（逐项对照现状代码）

> 标记：**[必改]** 直接决定某条 AC；**[建议]** 消除漂移/提升可测性；**[可选]** 依赖开放问题。
> 改动点一律到**方法/字段级**；行号为 2026-11-17 实测。

### 2.5.1 后端：引擎与状态（F-FACE-02-B 的基础）

| # | 文件 | 现状（行号） | 改动点 | AC |
| --- | --- | --- | --- | --- |
| B1 | `ai/face/OnnxFaceEngine.java` | `volatile` 三字段（`:42-44`）；`init()`（`:46-65`）；`available()`（`:67-69`）；`detect/embed` 直读字段（`:109`、`:236`）；`closeQuietly()` 私有（`:288-301`） | **[必改]** 字段改为单个 `volatile Sessions`（`env/detect/embed` 不可变快照）+ `ReentrantReadWriteLock`；`init()` 改为调用 `reload()` 的"首次装载"分支；新增 `reload()`：锁外 `FaceSessionFactory` 新建 → 写锁内交换 → 写锁内关闭旧会话；新增 `detachForInstall()`（写锁内关闭 + 置空）与 `reattach()`（= `reload()`）；`detect/embed` 改为"读锁 + 取一次快照引用"；`closeQuietly(Sessions)` 改为**只关闭传入快照**（不再清空当前引用） | AC-FM1/FM2/FM7、AC-FI13、DFX 7.2(4) |
| B2 | `ai/face/FaceSessionFactory.java`（新增） | — | **[必改]** 接口 `Sessions create(ModelRegistry)`（包内可见）；`OrtSessionFactory` 为默认实现（`SessionOptions` 参数与现状一致：`setIntraOpNumThreads(min(4,cpu))`）；仅用于可测性与"超时丢弃" | AC-FM2、单测 |
| B3 | `ai/face/FaceEngineStatus.java` | 3 态（`:14-16`）；`Snapshot(state, failureCategory)`（`:18-20`）；`markReady/markSkipped/markFailed`（`:25-35`）；`classify()`（`:45-57`） | **[必改]** `EngineState` 追加 `RELOADING`（仅过程态，不进组件四态）；`Snapshot` 追加 `lastAttemptAt/lastSucceededAt/lastReloadResult/lastReloadCategory/lastReloadElapsedMs`；新增 `markReloading()`、`markReload(outcome,category,elapsedMs)`；`markReady` 记录 `lastSucceededAt`；`markFailed` 记录 `lastAttemptAt`；`classify()` 4 类中文**保持不变**；追加 `lastFailureCategoryOrNull()` | AC-FM2/FM6、spec 9.3 |
| B4 | `ai/face/FaceOperationGuard.java`（新增） | — | **[必改]** `OperationState{NONE,INSTALLING,RELOADING}`；`tryBeginInstall/tryBeginReload`（CAS，失败 false）、`end()`（`finally` 必调）、`assertIndexAllowed()`（非 NONE → `BizException(SYS_003, "正在安装/重载人脸模型，请稍后")`）；单例 `@Component` | AC-FM3/FM4、AC-FI9 |
| B5 | `ai/face/FaceEngineReloader.java`（新增） | — | **[必改]** `reload(Trigger)`：①`guard.tryBeginReload()` 失败 → 409；②`registry` 文件不可用 → 409 `COM_006`；③`status.markReloading()`；④`engine.reload()` 包 `orTimeout(reloadTimeoutMs=30000)`；⑤记录 `markReload(...)`；⑥发 `FACE_ENGINE_RELOAD` 审计；⑦结构化日志 `face.reload action=result trigger=… category=… elapsedMs=… pid=…`（不含路径/URL）；`finally guard.end()` | AC-FM1/FM2/FM6 |
| B6 | `ai/face/FaceService.java` | `index()` 拦截（`:44-50`） | **[必改]** `index()` 开头（`requireLibrary` 之后、`diagnostics.ready()` 之前）调用 `guard.assertIndexAllowed()`；`COM_006` 文案追加"或在系统设置重载引擎后再试"（保留 `fetch-face-models` 与"重启后端"关键词） | AC-FM4、AC-FL4 |
| B7 | `ai/face/FaceModelDiagnosticsService.java` | `models()`（`:16-29`）；`reason()`（`:35-51`） | **[必改]** `models()` 追加 7 个可选字段（来自 `FaceEngineStatus.snapshot()`）；`reason()` **不改**（顺序与语义不变）；新增 `engineSnapshot()` 供组件探针复用 | AC-FM6、AC-FI12 |
| B8 | `ai/face/FaceDtos.java` | `ModelStatus`（既有 8 字段） | **[必改]** 追加 7 个可空字段（见 §2.2.2⑥）；其余 record 不变 | AC-FM6 |
| B9 | `ai/face/FaceController.java` | `models()`（`:44-47`） | **[建议]** 不改路由；`models()` 委托不变（字段扩展在 DTO 层） | 兼容 |
| B10 | `common/task/NonRetryableTaskException.java`（新增） | — | **[必改]** 携带 `FaceFailure` 的受检/运行时异常（放 `common.task` 避免安装域依赖引擎上下文） | AC-FI11/FI15、D6 |
| B11 | `system/task/InMemoryTaskEngine.java` | `execute()` 失败分支（`:259-261`） | **[必改]** 失败时判定 `e instanceof NonRetryableTaskException` → `fail(task, msg, false)`；其余异常保持 `retryable=true`（**只加判定，不改重试策略**） | AC-FI15、D6 |
| B12 | `common/task/TaskType.java` | 枚举（`:3-12`，无安装类型） | **[必改]** 追加 `FACE_MODEL_INSTALL`（**只追加，不改既有值顺序**） | AC-FI2 |
| B13 | `common/config/AppProperties.java` | `Face`（`:50-53`）、`SystemProbe`（`:56-61`） | **[必改]** `Face` 追加 `install = new Install()`、`reload = new Reload()`；`Install{enabled, connectTimeoutMs, readTimeoutMs, totalTimeoutMs, maxConcurrent, minBytes, allowHttpLoopback, sources: Map<String, Source>}`；`Source{detect: Endpoint, embed: Endpoint, id}`；`Endpoint{url, sha256, member, memberSha256, expectedBytes}`；`Reload{timeoutMs=30000}` | AC-FI4/FI5、AC-FM1 |
| B14 | `resources/application.yml` | `app.ai.face`（`:66-69`）、`app.system`（`:70-74`） | **[必改]** 追加 `app.ai.face.install.*` 与 `app.ai.face.reload.timeout-ms: 30000`（结构见 §2.5.4）；**占位锚点必须写空字符串**并在实施阶段实测填入（不得凭空填写，spec §11(8)） | AC-FI5/FI6 |
| B15 | `ai/face/install/FaceModelSourceCatalog.java`（新增） | — | **[必改]** 解析 `sources`；启动校验来源形态（见 §2.4.1 第 2 行）；锚点缺失 → `enabled=false` + `log.warn("face install disabled: anchor missing")`；提供 `sources()` 与 `enabled()` | AC-FI4、AC-FP5 |
| B16 | `ai/face/install/FaceModelFileVerifier.java`（新增） | — | **[必改]** `FileVerdict verify(Path target, Endpoint spec)`（大小/首字节/sha256）；`sha256(Path)` 用 `MessageDigest`（不读整包进内存，流式 64 KB buffer）；安装与离线校验共用 | AC-FI6/FI8、AC-FM5 前置 |
| B17 | `ai/face/install/FaceModelDownloader.java`（新增） | — | **[必改]** `DownloadResult download(Endpoint, Path partFile, TaskContext, Budget)`：`HttpClient`（`connectTimeout`/`Request.timeout`）；`content-length` 进度；每块检查 `isCancelled()`；500 ms 节流；zip 成员解包（`ZipInputStream`，只取指定 member）；不跟随到非 http(s) | AC-FI15/FI11 |
| B18 | `ai/face/install/FaceModelInstallTaskHandler.java`（新增） | — | **[必改]** 实现 `TaskHandler`（`type=FACE_MODEL_INSTALL`）；流程 = §2.1.3A；全程写 `registry`；所有失败抛 `NonRetryableTaskException`（取消时**正常 return**）；`finally` 清理 `.part`/`.downloading`；结束时发 `FACE_MODEL_INSTALL_RESULT` 审计 | AC-FI2/FI8/FI12/FI13/FI16 |
| B19 | `ai/face/install/FaceModelInstallRegistry.java`（新增） | — | **[必改]** `activeTaskId`（`AtomicReference<Long>`）+ `snapshots`（`ConcurrentHashMap`）；`begin/view/update/fileResult/finish/clear`；终态 10 min 后清理（`Instant` 兜底，无定时器依赖：读取时顺带清理） | AC-FI9/FI11 |
| B20 | `ai/face/install/FaceModelInstaller.java`（新增） | — | **[必改]** `submit(actorId, reinstall)`：开关/锚点预检（503）→ 活动任务判重（existing）→ `guard.tryBeginInstall()`（409）→ 若 `NORMAL && !reinstall` → 400 → 生成 `face-model-install:{seq}` → `submit(TaskSpec)` → 记 active → 发提交审计 | AC-FI2/FI9/FI10 |
| B21 | `ai/face/install/FaceModelOperationsController.java`（新增） | — | **[必改]** 5 个端点（install / install 查询 / cancel / reload / verify）；全部 `@PreAuthorize("hasAnyRole('OWNER','ADMIN')")`；`install` 请求体**白名单校验**（出现未知字段 → 400）：用 `@JsonIgnoreProperties(ignoreUnknown=false)` 或在 service 内显式解析原始 Map | AC-FI4、AC-FP1 |
| B22 | `system/diagnostics/SystemComponentsService.java` | `faceModel()`（`:156-184`）、`hint`（`:181-183`） | **[必改]** `detail` 追加 6 键（§2.2.2⑦）；`hint` 追加"或在下方安装/修复（OWNER/ADMIN）"并**保留**脚本命令；注入 `FaceModelInstallRegistry`（只读 `activeTaskId`）与 `FaceEngineStatus`（只读 `RELOADING`）；**不得**新增 I/O | AC-S7、AC-FI1 |
| B23 | `system/diagnostics/SystemComponentsDtos.java` | `ComponentItem`（既有） | **[建议]** 无需改结构（detail 允许追加键）；仅确认值类型为 `String/Number/Boolean` | AC-S5 |
| B24 | `system/api/SystemController.java` | `components()`（`:42-46`） | **[建议]** 零变更（权限已就位） | AC-S1 |

### 2.5.2 后端：审计与脱敏

| # | 文件 | 改动点 | AC |
| --- | --- | --- | --- |
| B25 | `ai/face/FaceAuditPublisher.java`（新增） | **[必改]** 统一发布 3 类事件（提交/结果/重载），`detail` 只允许 `sourceId/category/durationMs/reloadResult/skippedFiles`；URL/路径/hash 一律不写；用 `ApplicationEventPublisher`（与既有模式一致） | AC-FP2/F3 |
| B26 | `system/diagnostics/PathMasker.java` | **[必改]** 追加 `maskUrl(String)` → 仅返回 `"<来源>"`（安装域内部使用）；不得改动既有 `maskPath/maskText` 语义 | AC-FP4 |
| B27 | `application.yml` 日志格式 | **[建议]** 增补结构化字段约定（不改 `logging.pattern`，只在日志内容中固定 `face.install action=…` / `face.reload action=…` / `face.verify verdict=…`） | AC-FP4、spec 9.4(4) |

### 2.5.3 后端：测试（可测性设计，避免"必须真实下载 13 MB"）

| # | 文件 | 覆盖 | AC |
| --- | --- | --- | --- |
| T1 | `test/.../face/OnnxFaceEngineReloadTest.java`（新增） | 用 `FaceSessionFactory` 假实现：①首次装载成功；②reload 成功（会话引用被替换、旧会话被 close 一次）；③reload 失败（工厂抛异常）→ 旧会话**未关闭**且 `available()=true`；④超时（工厂阻塞 > 阈值）→ 迟到会话被关闭、状态 `FAILED/TIMEOUT`；⑤`detect()` 并发 8 线程 + reload 交替 → 无 `NullPointerException`（读写锁契约） | AC-FM2/FM7 |
| T2 | `test/.../face/install/FaceModelInstallTest.java`（新增） | `com.sun.net.httpserver.HttpServer`（JDK 自带）构造：HTML / 300 B / 哈希不符 / 200 OK / 慢速 / 挂起；断言分类、临时文件清理、`SKIPPED` 不重写（mtime 不变）、部分安装；`@TestPropertySource` 指向 `127.0.0.1` + `allow-http-loopback=true` | AC-FI5/FI6/FI7/FI8/FI15/FI16 |
| T3 | `test/.../face/FaceOperationGuardTest.java`（新增） | 互斥矩阵：INSTALLING 下 tryBeginReload=false、RELOADING 下 tryBeginInstall=false、`assertIndexAllowed` 抛 `SYS_003`、`end()` 后恢复 | AC-FM3/FM4 |
| T4 | `test/.../face/install/FaceModelInstallApiTest.java`（新增） | OWNER 202 + `existing` 语义；EDITOR/VIEWER 403 `COM_004`；请求带 `url` → 400 `COM_002`；NORMAL 未确认重装 → 400；`/ai/models` 追加字段存在且既有字段不变 | AC-FI4/FI9/FI10、AC-FP1、AC-FX2 |

> 测试**不得**依赖开发机模型、**不得**真实访问外网；`@TempDir` 作为 `app.ai.face.model-dir`。

### 2.5.4 配置结构（`application.yml` 追加，锚点必须实测）

```yaml
app:
  ai:
    face:
      install:
        enabled: true
        connect-timeout-ms: 15000
        read-timeout-ms: 1800000      # 30 min
        total-timeout-ms: 600000      # 10 min
        max-concurrent: 1             # 仅允许 1
        min-bytes: 1024
        allow-http-loopback: false    # 仅自动化测试开启（测试用 @TestPropertySource）
        sources:
          official:
            id: official
            detect:
              url: "https://github.com/opencv/opencv_zoo/raw/<pinned-tag>/models/face_detection_yunet/face_detection_yunet_2023mar.onnx"
              sha256: ""              # 实测锁定（Get-FileHash / sha256sum），实施阶段填写
              expected-bytes: 0
            embed:
              url: "https://github.com/deepinsight/insightface/releases/download/<pinned-tag>/buffalo_sc.zip"
              sha256: ""              # 压缩包锚点
              member: "w600k_mbf.onnx"
              member-sha256: ""       # 成员锚点
              expected-bytes: 0
      reload:
        timeout-ms: 30000
```

约束：
1. **锚点为空 → `installEnabled=false`**（前端隐藏安装按钮、只留脚本 hint；提交 503）。这是"不凭空填充锚点"的强制实现（spec §11(8)）。
2. `app.ai.face.install.*`/`app.ai.face.reload.*` **不进** `ConfigService.DEFAULTS`（`ConfigService.java:21-38`）→ 页面写入自动 422 `SYS_004`（AC-FP5，无需新增代码）。
3. URL 中**不得**包含查询串/签名参数；若未来使用镜像签名地址，锚点与 URL 分离并只回显 `sourceId`（spec 3.1 缺口三）。
4. 脚本模式（`scripts/fetch-face-models.ps1:38-54`）保留可用，但需与服务端口径一致：**追加锚点校验与成员校验**（S1）。

## 2.6 前端设计（面板五类操作 + 联动跳转）

### 2.6.1 操作区可见性矩阵（AC-FI1/FI10、AC-FM1/FM5/FM9）

| `face.model.status` | 安装/修复 | 重装 | 重新检测 | 重新加载引擎 | 离线校验 | 备注 |
| --- | --- | --- | --- | --- | --- | --- |
| `MISSING` | ✔（主按钮） | ✘ | ✔（既有） | ✔（可点，后端 409 指引） | ✔ | 安装按钮**仅当** `installEnabled=true` |
| `DEGRADED`（`ENGINE_FAILED`） | ✔（文案"修复"） | ✘ | ✔ | ✔（主按钮） | ✔ | 指引双动作（重载 / 重启后端） |
| `DEGRADED`（`DISABLED`） | ✘ | ✘ | ✔ | ✘（禁用 + 提示配置键） | ✔ | 面板显示 `app.ai.face.enabled` 与"重启生效"（AC-FM9） |
| `NORMAL` | ✘ | ✔（二次确认） | ✔ | ✔ | ✔ | 重装需勾选许可确认 |
| `UNKNOWN` | ✘ | ✘ | ✔ | ✘ | ✘ | spec 8.1.1(1)：`UNKNOWN` 只允许"重新检测" |
| 安装进行中 | ✘ | ✘ | ✔ | ✘（禁用 + "安装进行中 #id"） | ✘ | 展示阶段/进度 + 取消 |
| 重载进行中 | ✘ | ✘ | ✔ | ✘（禁用） | ✘ | 展示"重载中…"（来自 `reloadState`） |

DOM 契约（供自动化断言，spec 7.4(5)）：

| 元素 | 选择器 | 说明 |
| --- | --- | --- |
| 组件行 | `[data-component-id="face.model"]` | 新增（仅组件行） |
| 安装按钮 | `[data-action="install-face-model"]` | `MISSING`/`DEGRADED` 时渲染 |
| 重装按钮 | `[data-action="reinstall-face-model"]` | `NORMAL` 时渲染 |
| 重载按钮 | `[data-action="reload-face-engine"]` | 除 `UNKNOWN` 外渲染 |
| 校验按钮 | `[data-action="verify-face-model"]` | 除 `UNKNOWN` 外渲染 |
| 重新检测 | `[data-action="recheck-components"]` | 既有按钮补 `data-action`（不改文案） |
| 进度区 | `[data-face-install-progress]` | 含 `data-stage`、`data-progress` |
| 结果区 | `[data-face-install-result]` | 含 `data-category`、`data-task-id` |
| 高亮态 | `.component-row.is-highlight` | 由 `?focus=` 触发，2.5 s 后移除 |

### 2.6.2 安装确认与许可（Q12=A，AC-FI3）

- 首次安装（或重装）弹出 `ElMessageBox.confirm`，内容必须含："约 13 MB"、"需要联网"、"YuNet 为 MIT；buffalo_sc 权重限非商业研究用途，不得再分发"。
- 确认结果写入 `sessionStorage`（key `face-install-consent=1`）→ 会话内记忆（刷新页面不重复确认，关闭浏览器失效）。
- 未确认 → 不发起请求（按钮点击即校验，**不**依赖按钮 disabled，便于自动化构造"未确认点击 → 无请求"）。
- 重装（`NORMAL`）**必须**二次确认（AC-FI10）；取消 → 无请求。

### 2.6.3 进度轮询（替代 SSE 的理由与实现）

| 决策 | 选择 | 理由 |
| --- | --- | --- |
| SSE vs 轮询 | **轮询**（1 s） | 既有 SSE 仅服务于同步变更流（`SyncController:44`，事件为资产变更）；为安装新增 SSE 通道需新权限与连接生命周期管理，收益低 |
| 轮询上限 | 11 min（> 任务 10 min 上限） | 保证能看到 `TIMEOUT` 结果 |
| 结束条件 | `status ∈ {SUCCEEDED, FAILED, CANCELLED}` | 终态即停；`onBeforeUnmount` 强制停 |
| 进度展示 | `progress!=null` → 百分比；否则显示 `已下载 X MB` | spec 9.1(4)：**不得伪造百分比** |
| 阶段文案 | `DOWNLOAD→下载中`、`VERIFY→校验中`、`WRITE→写入中`、`RELOAD→重载中`、`DONE→已完成` | spec 8.1.1(9) |
| 结束动作 | 自动 `load()` 一次（重新检测） | AC-FM9 一致性 |
| 失败展示 | 分类 + 文案 + "重试"（= 重新提交） | AC-FI10 结果可解释 |

### 2.6.4 重载交互（异步 + 结果观察）

1. 点击 → `POST /ai/models:reload` → 202。
2. 立即置本地 `reloading=true`，按钮 loading；启动 `/ai/models` 轮询（1 s，≤35 s）。
3. 结束条件：`engineState != 'RELOADING'` 且 `lastReloadResult` 有值；或 35 s 超时。
4. 结果展示：
   - `lastReloadResult=SUCCEEDED` → "重载成功（耗时 X ms）"。
   - `lastReloadResult=FAILED` 且 `available=true` → "重载失败，仍在使用旧模型（分类）"+ 重试/重启后端指引（AC-FM7）。
   - `lastReloadResult=FAILED` 且 `available=false` → "重载失败（分类）"+ 重试/安装/重启后端指引（AC-FM2）。
5. 完成后自动 `load()` 一次刷新组件状态。

### 2.6.5 联动跳转（AC-FL1~FL5）

| 环节 | 实现 |
| --- | --- |
| 按钮可见性 | `PeopleView`：`showSettingsLink = auth.isAdmin && ['MODEL_MISSING','MODEL_CORRUPTED','ENGINE_FAILED'].includes(primaryReason)` |
| EDITOR 替代 | `auth.isEditor && !auth.isAdmin` → 原因区插槽渲染文本"请联系管理员在系统设置中安装/重载模型"（无按钮） |
| 跳转 | `router.push({ name: 'system-settings', query: { tab: 'components', focus: 'face.model' } })` |
| tab 定位 | `SystemSettingsView`：`activeTab = normalizeTab(route.query.tab)`（白名单 `overview/tasks/config/audit/components/backup`）；`watch(route.query.tab)` 只在值变化时赋值（不重复加载） |
| 高亮滚动 | `SystemComponentsPanel`：`onMounted` 后 `nextTick` → `querySelector('[data-component-id="face.model"]')?.scrollIntoView({block:'center'})` → 加 `.is-highlight`；2.5 s 后移除 |
| DOM 契约 | `PeopleActionReason` 用 `el-alert` 默认插槽承载 `#actions` → `.face-reason` 数量仍为 1；`data-reason` 取值不变 |
| 文案双动作 | `reasonPriority.ts` 的 `ENGINE_FAILED.hint` → "可在系统设置中重新加载引擎；仍失败请重启后端"（同时含"重载"语义与"重启后端"） |

### 2.6.6 权限不足提示（AC-FP1/AC-FL3）

| 场景 | 前端行为 |
| --- | --- |
| EDITOR/VIEWER 直接输入 `/settings/system` | 路由 `perms:['MANAGE_SYSTEM']`（`router/index.ts:176`）拦截 → 既有 403 页；本设计不新增页面 |
| EDITOR 在 `/people` | 无跳转按钮 + "联系管理员"文案（AC-FL3） |
| 接口 403（越权直接调用） | `errorMessage` 展示 `CA-COM-004`；不重试、不轮询 |
| 安装/重载按钮 | 仅 ADMIN/OWNER 能看到 tab，因此按钮天然不可见；**不**在面板内做二次角色判断（避免两套判定源） |

### 2.6.7 前端文件级改动清单

| # | 文件 | 现状（行号） | 改动点 | AC |
| --- | --- | --- | --- | --- |
| F1 | `web/src/api/modules/face.ts` | `ModelStatus`（`:26-35`）；`faceApi`（`:43-66`） | **[必改]** `ModelStatus` 追加 7 可选字段；新增 `install(reinstall?)`、`reinstall()`（= `install(true)`）、`installStatus(taskId)`、`cancelInstall(taskId)`、`reloadEngine()`、`verifyLocal()`；全部 `silent:true`（页面自渲染） | AC-FI2/FI11、AC-FM1 |
| F2 | `web/src/api/types.ts` | `ComponentStatus`（`:412`）、`SystemComponents`（`:426`） | **[必改]** 追加 `FaceFailureCategory/FaceInstallStage/FaceInstallFile/FaceInstallView/FaceReloadResult`（§2.3.2 第 5 条）；`SystemComponentItem.detail` 保持 `Record<string, number|boolean|string>` | AC-FI11 |
| F3 | `web/src/views/settings/SystemSettingsView.vue` | `activeTab`（`:18`）、`onTabChange`（`:224-228`）、tabs（`:256`）、components tab（`:367-369`） | **[必改]** `activeTab` 从 `route.query.tab` 初始化（白名单）；`watch` 同步；**不**在 `onTabChange` 中加载 components（由面板 `onMounted` 负责，保持 V20 的"进入 1 次"计数） | AC-FL2 |
| F4 | `web/src/views/settings/SystemComponentsPanel.vue` | 行渲染（`:63-68`、`:80-88`）、`load()`（`:34-46`） | **[必改]** 组件行追加 `data-component-id`；`face.model` 行追加操作区（5 类按钮，按 §2.6.1）+ 安装确认 + 进度/结果区 + 取消；`?focus=` 高亮滚动；轮询（安装 1 s/11 min，重载 1 s/35 s）；新增本地状态 `installView/reloading/installPhase`；`statusMeta` 与四态渲染**不变** | AC-FI1/FI3/FI10/FI11、AC-FM1/FM6/FM9、AC-FL2 |
| F5 | `web/src/views/people/PeopleActionReason.vue` | 纯文本 prop（`:4-10`）、模板（`:13-25`） | **[必改]** 追加 `#actions` 具名插槽（放在 `el-alert` 默认插槽末尾）；新增可选 props `actionsVisible`（默认 false）；**不改** `class/data-reason` | AC-FL1~FL4 |
| F6 | `web/src/views/people/PeopleView.vue` | `primaryReason`（`:43-50`）；原因区渲染（`:340-347`）；`indexFaces` 409 文案（`:144`）；`recognizePeople` 409 文案（`:238`） | **[必改]** 新增 `canManageSystem = auth.isAdmin`、`showSettingsLink` computed、`goSettings()`；模板给 `PeopleActionReason` 传插槽（按钮或"联系管理员"文本）；409 文案追加"或在系统设置重载引擎"（保留"重启后端"） | AC-FL1/FL2/FL3/FL5 |
| F7 | `web/src/views/people/reasonPriority.ts` | `REASON_TEXT`（`:35-90`） | **[必改]** `ENGINE_FAILED.hint` 追加"系统设置 → 重新加载引擎"；`MODEL_MISSING/MODEL_CORRUPTED.hint` 追加"或在系统设置的组件与工具包中安装"；**必须保留** `fetch-face-models` 与"重启后端"关键词（V1/V3） | AC-FL4/FL5 |

> 前端**不新增** UI 依赖（沿用 `el-button/el-tag/el-alert/el-progress/el-message-box`）；不新增 `any`。

## 2.7 验证设计（V29 起编号，V1~V28 含义不变）

> 口径：HTTP 200 **不是**成功判据；`skipped/blocked` 不写成"通过"。
> 服务保护（**优先级最高**）：**5173 全程不重启**、**不触碰 `web/public/fonts`**；8080 允许重启，但每次按"记录 PID → 只停 8080 → 同命令行重启 → 采证 → 恢复并复核三接口"5 步并留痕。
> 构造目录：安装/重载相关构造**只**使用 `data/tmp/**` 与 `data/models/face/**`；证据前缀 `v3x-`。

### 2.7.1 重启批次编排（把重启次数压到最少）

| 批次 | 时机 | 追加启动参数 | 服务对象 | 说明 |
| --- | --- | --- | --- | --- |
| **R6** | 安装功能合入后 | 无（默认基线） | V29/V31/V32/V39/V42/V45/V47/V48 | 加载新 jar；此时 `data/models` 不存在 |
| **R7** | 失败与长窗口构造 | `--app.ai.face.install.allow-http-loopback=true --app.ai.face.install.sources.official.detect.url=http://127.0.0.1:18765/html.onnx --app.ai.face.install.sources.official.detect.sha256=<实施阶段实测锚点> --app.ai.face.install.read-timeout-ms=3000 --app.ai.face.model-dir=./data/tmp/face-bad` | V33（拒绝矩阵）、V36（部分）、V37（取消）、V38（超时）、V40（重载失败）、V43（互斥）、V44（禁止项，可选） | 一次重启同时服务 mock 端点（`/html`、`/short`、`/bad-hash`、`/slow`、`/hang`）与坏模型目录；**两文件都必须放**（>1 KB 随机字节）才能进入加载分支 |
| **R8** | 恢复基线 | 无 | V46/V48 复核 | 必须恢复并复核 `/ai/models`、`/map/packs`、`/system/components` 三接口后才可推进 |

> mock 服务：`node scripts/verify/mock-face-source.mjs`（固定端口 18765，零依赖）；启动后把 PID 记入证据 JSON，验证结束关闭。
> 注意：R7 会把 `model-dir` 指向 `data/tmp/face-bad`，因此**V33/V36/V37/V38 的安装目标也在 `data/tmp/face-bad`**，不会污染 `data/models/face` 基线。

### 2.7.2 安装类（AC-FI1~FI16）

> 编号严格收敛在 `V29..V48`（spec-v3 §0.3 声明的验证空间），共 20 项；一项可含多个可构造场景（沿用 V16 的多态写法），但**每个场景必须单独给出判据与证据**。

| 编号 | 主题 | 构造方式 | 通过判据 | 证据 |
| --- | --- | --- | --- | --- |
| **V29** | 安装成功 + 自动重载（AC-FI2/FI12/FI13） | 基线 `data/models` 不存在 → 面板"安装/修复"→ 勾选许可 → 提交 | 任务 `SUCCEEDED`；`files[].result=INSTALLED`（两条）；`reloadResult=SUCCEEDED`；提交到 `available=true` ≤30 s；`/ai/models` 两模型 `available=true`；`face.model=NORMAL`；**PID 前后一致**；`durationMs` 已记录 | `v3x-install-success.png`、`v3x-install.json`、PID 记录 |
| **V30** | 离线替代路径（AC-FI12 的兜底口径） | 外网不可达时：把两个合法文件放入 `data/models/face` → "离线校验" → "重新加载引擎" | `verdict=OK`；`engineState=READY`；`available=true`；**必须显式标注"未执行真实下载"，V29 记为 `blocked`** | `v3x-verify-local.json`、`v3x-reload.json` |
| **V31** | 重复点击幂等（AC-FI9） | 安装进行中连点 2 次（间隔 <1 s） | 第二次 `existing=true` 且 `taskId` 相同；`GET /tasks?type=FACE_MODEL_INSTALL` 中活动任务数 = 1 | `v3x-dup-click.json` |
| **V32** | 重装确认 + 新 taskId + SKIPPED（AC-FI8/FI10） | `NORMAL` 下点"重装"：先取消确认 → 再确认 | 取消 → **无请求**（Network 计数 0）；确认 → `taskId` ≠ 首次；`files[].result=SKIPPED`；两文件 `mtime`/`sha256` 前后一致 | `v3x-reinstall.png`、`v3x-reinstall.json` |
| **V33** | 负向拒绝矩阵（AC-FI5/FI6/FI7） | R7 + mock 三端点：`/html`（text/html + 首字节 `<`）、`/short`（300 B）、`/bad-hash`（>1 KB 随机字节） → 各提交一次 | 三次任务分别 `FAILED` 且分类为 `HTML_RESPONSE` / `SIZE_INVALID` / `CHECKSUM_MISMATCH`；目标目录**零新增文件**；无 `.part`；`face.model` 状态不变 | `v3x-reject-matrix.json`、目录清单（3 份哈希） |
| **V34** | 客户端不可指定来源（AC-FI4） | `POST /ai/models:install` 带 `{"url":"http://169.254.169.254/latest/meta-data/"}`；再带 `{"mirror":"..."}` | 均 400 `CA-COM-002`；`GET /tasks` 无新增；后端日志无出站请求痕迹 | `v3x-url-reject.json` |
| **V35** | 原子写与无残留（AC-FI8/FI11） | ①失败构造（同 V33 的 `/short`）后比对目录；②安装成功后再看临时文件 | 目录文件集合与哈希与安装前一致；无 `.part`/`.downloading`；`.part` 与 target 同目录（同盘） | `v3x-atomic.json` |
| **V36** | 部分安装语义（AC-FI16） | R7 + mock：`detect` 返回 200 合法内容、`embed` 返回 500 | 任务 `FAILED`；`files[0]=INSTALLED`、`files[1]=FAILED`；`face.model ≠ NORMAL`；`yunet.onnx` 保留且不重复下载（`doneBytes` 表明仅 1 份） | `v3x-partial.json`、目录清单 |
| **V37** | 取消与清理（AC-FI15） | R7 + mock `/slow`（每 200 ms 写 64 KB，持续 60 s）→ 提交后 3 s 点"取消" | ≤5 s 任务 `CANCELLED`；`cancelled=true`；目录不变；无临时文件；`face.model` 状态不变 | `v3x-cancel.json`、目录清单、计时 |
| **V38** | 超时（AC-FI15 反向） | R7 + mock `/hang`（不写响应体）+ 启动参数把 `read-timeout-ms` 降到 3000（仅本批次） | 任务 `FAILED` 分类 `TIMEOUT`；不落盘；无临时文件 | `v3x-timeout.json` |

### 2.7.3 服务管理类（AC-FM1~FM9）

| 编号 | 主题 | 构造方式 | 通过判据 | 证据 |
| --- | --- | --- | --- | --- |
| **V39** | 重载成功（AC-FM1/FM2/FM6） | `NORMAL` 状态点"重新加载引擎" | 202；≤30 s 内 `engineState=READY` 且 `lastReloadResult=SUCCEEDED`；`lastReloadElapsedMs>0`；`lastAttemptAt/lastSucceededAt` 有值；PID 不变 | `v3x-reload-ok.png`、`v3x-reload-ok.json` |
| **V40** | 重载失败（无旧会话，AC-FM2） | R7 同批 `--app.ai.face.model-dir=./data/tmp/face-bad`（两文件 >1 KB 随机字节，锚点不匹配） | `engineState=FAILED`；`failureCategory=模型文件格式不合法`；`lastReloadResult=FAILED`；`lastReloadCategory=LOAD_FAILED`；指引含"重试重载"与"重启后端" | `v3x-reload-fail.json`、日志片段 |
| **V41** | 重载失败不降级（AC-FM7） | 单测 T1③（`FaceSessionFactory` 注入失败），无法用 E2E 构造（Windows 文件占用使"旧会话仍可用 + 新文件不可加载"不可稳定构造） | 旧会话 `close` 计数=0；`available()` 仍 true；`lastReloadResult=FAILED`；`available=true` | surefire 报告 + 断言输出 |
| **V42** | 无模型重载明确拒绝（AC-FM5） | 基线（`data/models` 不存在）点"重新加载引擎" | 409 `CA-COM-006`；文案含"请先安装"；`engineState` 仍 `NOT_ATTEMPTED` | `v3x-reload-nomodel.json` |
| **V43** | 动作互斥（AC-FM3/FM4） | R7 + `/slow` 安装进行中：①再点安装 ②点重载 ③`POST /ai:face-index` | ①`existing=true`（同 taskId）②409 `CA-SYS-003` ③409 `CA-SYS-003` 且**不新增**索引任务 | `v3x-mutex.json`、任务列表 |

### 2.7.4 权限 / 安全 / 联动 / 不回归

| 编号 | 主题 | 构造方式 | 通过判据 | 证据 |
| --- | --- | --- | --- | --- |
| **V44** | 禁止项核查（AC-FM8/FM9） | ①全仓检索 `restart`/`shutdown` 管理端点；②面板 DOM 扫描开关类控件；③`--app.ai.face.enabled=false` 启动（R9 可选） | ①无管理端点；②无启停开关/重启按钮；③`DISABLED` 时显示 `app.ai.face.enabled` 与"重启生效"；文案只给人工步骤 | 检索输出 + `v3x-forbidden.json` |
| **V45** | 权限与配置边界（AC-FP1/AC-FP5） | EDITOR、VIEWER 直接调用 5 个新端点；配置页检索 `app.ai.face.install`；`PUT /configs` 写入该键 | 5 端点全部 403 `CA-COM-004` 且任务数无新增；`/ai/models` 仍 200（既有语义）；配置页无该键；写入 422 `CA-SYS-004` | 三角色响应 JSON + 配置截图 |
| **V46** | 审计与脱敏（AC-FP2/F3/F4） | 完成 V29/V39 后查审计；对响应/DOM/证据/日志正则扫描 | 可查到 `FACE_MODEL_INSTALL_SUBMIT`、`FACE_MODEL_INSTALL_RESULT`、`FACE_ENGINE_RELOAD`；`detail` 无 URL/路径/hash；正则零命中（`https?://[^\s"]+\?`、盘符、`\Users\`、`/home/`、`token`、`Authorization`、`configJson`） | `v3x-audit.json`、`v3x-mask-scan.txt` |
| **V47** | 联动与原因区契约（AC-FL1~FL5） | ①OWNER 在模型缺失下点"前往系统设置"；②EDITOR 登录 `/people`；③依次构造 `MODEL_MISSING`/`MODEL_CORRUPTED`/`ENGINE_FAILED` | ①URL 含 `tab=components&focus=face.model`、组件 tab 激活、`[data-component-id="face.model"]` 在视口内且 `.is-highlight`；②无按钮 + 文本含"联系管理员"；③`.face-reason` 数量恒为 1、`data-reason` 取值不变、`ENGINE_FAILED` 文本同时含"重载"与"重启后端"、`MODEL_MISSING` 仍含 `fetch-face-models` | `v3x-jump.png`、`v3x-editor-reason.png`、`v3x-dom-contract.json` |
| **V48** | 不回归 + 目录合规 + 构建（AC-FX1~FX7） | ①原样复跑 `v-face-status.mjs`、`v-face-unavailable.mjs`、`v-system-components.mjs`；②`git status --short` + 目录清单；③`mvnw test` + `npm run build` + 依赖 diff | ①V1/V2/V3/V4/V6/V7 断言零修改通过；7 组件 + 5 工具包（4 组）；四态未扩展；②`web/` 无新增、`web/public/fonts` 仍 11 分片、5173 PID 不变、文件只在 `data/models/face`；③全绿且用例数不减、无新增运行时依赖 | `v3x-regression.json`、`v3x-paths.json`、`v3x-build.txt`、`v3x-deps.txt` |

### 2.7.5 编号对照与覆盖检查

```plantuml
@startuml
left to right direction
rectangle "AC-FI（16）" as FI
rectangle "AC-FM（9）" as FM
rectangle "AC-FP（7）" as FP
rectangle "AC-FL（5）" as FL
rectangle "AC-FX（7）" as FX
rectangle "V29~V38（安装 10 项）" as V1
rectangle "V39~V43（管理 5 项）" as V2
rectangle "V44~V48（权限/联动/回归 5 项）" as V3
FI --> V1
FM --> V2
FP --> V3
FL --> V3
FX --> V3
@enduml
```

覆盖缺口声明（不假通过）：
1. 若外网不可达，V29 标 `blocked` 并用 V30（离线校验 + 重载）作为替代路径，**不得**把"手工放置 + 校验 + 重载"写成"在线安装通过"。
2. V36（部分安装）与 V37（取消）依赖 mock 长窗口；若 mock 端口不可用，标 `blocked`，不得用"单测通过"替代 E2E。
3. V40（重载失败无旧会话）必须由 R7 的 `--app.ai.face.model-dir=./data/tmp/face-bad` 构造；**禁止**在真实模型目录上构造坏文件（会破坏 V47/V48 基线）。
4. V41（重载失败不降级）只能由单测 T1 覆盖（E2E 无法稳定构造"旧会话可用 + 新文件不可加载"），必须在 `verification-v3` 中如实标注"E2E 未覆盖"。
5. V44 的 `enabled=false` 子项需一次重启（R9，可选）；若批次预算不足，标 `skipped` 并注明原因。
6. V33/V36/V38 的"锚点"必须使用**实施阶段实测值**；若 R7 用了占位锚点导致"分类走成 CHECKSUM_MISMATCH 而非目标分类"，该子项记为**未通过**并重跑。

## 2.8 风险与回滚

### 2.8.1 风险表

| 编号 | 风险 | 等级 | 缓解 | 回滚 |
| --- | --- | --- | --- | --- |
| **RV1** | 模型许可为"非商业研究用途"被误当作可分发 | 高 | 安装确认强提示（Q12=A）+ `data/` 已忽略（`.gitignore:18-19`）+ 发布门禁不含模型 | 删除已下载文件；文档声明 |
| **RV2** | 上游地址内容漂移（`main` 分支）→ 同 URL 不同文件 | 高 | 强制双锚点；不匹配即 `CHECKSUM_MISMATCH`；URL 固定到 pinned tag | 更新锚点需显式提交 + 重跑 V33 |
| **RV3** | 照搬 `GeoController.installPack` 的"客户端传 URL"范式 → SSRF | 高 | 请求体白名单校验（未知字段 400）+ 来源只来自配置 | 下线接口（见 2.8.2） |
| **RV4** | 重载与推理并发 → 读到半初始化会话 | 高 | `Sessions` 不可变快照 + 读写锁；重载写锁内交换；guard 挡新任务 | 关闭重载入口，仅保留重启后端兜底 |
| **RV5** | Windows 下 ONNX 占用模型文件 → 覆盖失败 | 中 | `.part` 校验通过后 `detachForInstall()`；`move` 失败 `reattach()` 恢复；分类 `DISK_ERROR` + 指引 | 手工"移走-移回" |
| **RV6** | 重载需双份内存（新旧会话并存）→ OOM | 中 | 新建在锁外、交换后立即关旧；`RELOADING` 期间拒绝新推理任务；失败分类含"资源不足" | 降低并发/重启后端 |
| **RV7** | 安装任务被内存重启清空 → 用户误判"安装丢失" | 中 | 面板自动 `load()`；404 时提示"任务记录已随重启清理，请以模型状态为准"；状态以文件 + 引擎为准 | 无需回滚 |
| **RV8** | 面板新增按钮破坏 V15/AC-S2/S3 的条目数断言 | 中 | 只追加操作区与 `data-component-id`，不改 `v-for` 结构；四态不扩展；V48 强制回归 | 移除操作区（保留 hint） |
| **RV9** | 原因区插槽破坏 V1/V3 的 `.face-reason` 计数与文案关键词 | 中 | 插槽置于 `el-alert` 默认插槽内；`.face-reason` 仍 1；关键词保留；V47 专项 | 移除插槽（保留纯文本） |
| **RV10** | 受限网络下 13 MB 安装必然失败 → "入口永远不可用" | 中 | 失败分类明确 + **离线校验/脚本模式**兜底（Q9=A）+ V30 替代路径 | 使用脚本 + 离线校验 |
| **RV11** | 审计异步 best-effort 丢记录 | 低 | 明确 best-effort；AC 只要求"可查询"；失败仅 WARN | 无需回滚 |
| **RV12** | 安装写入误落 `web/` → 触发 5173 文件监听/EBUSY | 高 | 目标目录强制 `registry.modelDir()`；构造只在 `data/tmp`/`data/models`；V48 断言 `git status` | 无法回滚 5173（只能预防） |
| **RV13** | 固定幂等键导致二次安装永远返回旧 `FAILED` 任务 | 高 | 每次新 `seq` 键 + 活动任务判重（§2.2.4）；单测 T4 覆盖 | 改为按分钟桶键（退路） |
| **RV14** | 引擎自动重试导致 13 MB 重复下载 3 次 | 高 | `NonRetryableTaskException`（D6）+ T2 断言 `attempt=1` | 不改引擎则退化为"任务内自吞异常 + 显式 FAILED 标记"（不推荐） |
| **RV15** | 重载异步 202 被误判为"已成功" | 中 | 判据只认 `lastReloadResult` + `engineState`；V39/V40 的断言基于状态字段而非 202 | 改同步（违反 DFX 500 ms，不推荐） |

### 2.8.2 回滚策略（相互独立，可单独执行）

| 层 | 操作 | 影响面 | 验证回滚后不回归 |
| --- | --- | --- | --- |
| 接口层 | 摘除 `FaceModelOperationsController` 的 5 个映射（保留 `/ai/models` 与 `/system/components`） | 面板操作区变为不可用；脚本模式 + 重新检测仍可用（v1 行为） | V48 复跑 |
| 开关层 | `app.ai.face.install.enabled=false` → `installEnabled=false` → 前端只渲染脚本 hint；提交返回 503 | 不动代码；可即时生效（重启生效） | V47 文案断言不变 |
| 页面层 | 隐藏操作区与"前往系统设置"按钮（`v-if` 常量） | 原因区回到纯文本；`.face-reason` 计数与 `data-reason` 不变 | V47/V48 |
| 文件层 | 已安装模型"移走-移回"（不删除） | 恢复 `MISSING` 场景；不涉及数据 | 可再次构造 V1 |
| 引擎层 | 关闭重载入口，退回"重启后端兜底"（v1 R-F5 语义） | 保留 `engineState/lastReload*` 字段（只读） | V42/V44 |
| 幂等层 | 若 `seq` 键有异常，退化为"分钟桶键" `face-model-install:{epochSecond/60}` | 同一分钟内不可重试（可接受） | T4 |

## 2.9 开放问题（与 spec-v3 Q1~Q12 的落地与冲突）

### 2.9.1 Q1~Q12 落地确认

| 编号 | spec-v3 默认建议 | 本设计的落地 | 是否一致 |
| --- | --- | --- | --- |
| **Q1** | A 后端受控安装任务 | §2.2.2①、§2.5.1 B15~B21 | 一致 |
| **Q2** | A 不做运行时启停 | 无启停接口/开关；`DISABLED` 只给配置键 + 重启（V44） | 一致 |
| **Q3** | A 禁止整机重启入口 | 无任何 restart/shutdown 端点或按钮（V44） | 一致 |
| **Q4** | A 官方 GitHub + sha256 锚点 | `sources.official` 配置；**锚点留空 + 实测填入**（§2.5.4 约束 1） | 一致（**锚点是实施阻塞项**，见 D1） |
| **Q5** | 连接 15 s / 下载 30 min / 总 10 min / 并发 1 | §2.4.4 全量落地；**串行两文件**共享 10 min | 一致（有超时风险，见 D9） |
| **Q6** | A 单文件原子 + 保留已完成 | §2.4.2；`SKIPPED` 复用已合法文件 | 一致 |
| **Q7** | A 安装后自动重载 | `RELOAD` 阶段 + 任务结束字段 `reloadResult` | 一致 |
| **Q8** | A 重载失败保留旧会话 | 纯重载路径满足（§2.1.3B）；**安装路径不满足**（D2） | **部分冲突** |
| **Q9** | A 提供离线"校验本地文件" | §2.2.2⑤；口径为"大小/首字节/锚点"，不含会话加载（D3） | 一致（口径需确认） |
| **Q10** | A 提交 + 结果各一条审计 | §2.5.2 B25（+ 重载一条） | 一致 |
| **Q11** | A `/ai/models` 追加可选字段 | §2.2.2⑥（7 字段） | 一致 |
| **Q12** | A 首次安装必须勾选确认（会话内记忆） | §2.6.2（`sessionStorage`） | 一致 |

### 2.9.2 与 spec-v3 存在张力 / 需用户决策的项（单列）

| 编号 | 冲突/决策点 | spec-v3 原文约束 | 本设计选择 | 备选 | 不选本设计的后果 |
| --- | --- | --- | --- | --- | --- |
| **D1** | 锚点来源 | §11(8)"锚点必须在实施阶段实测锁定，不得凭空填写" | 配置留空 → `installEnabled=false`；实施阶段用 `Get-FileHash`/`sha256sum` 实测并写入 yml + `verification-v3` | A. 由用户提供锚点；B. 实施阶段线上实测（需网络） | 锚点缺失 → 安装入口不可用（V29/V33 全部 blocked） |
| **D2** | **Q8=A 在安装路径的边界** | AC-FM7"原 READY + 新加载失败 → 仍 available=true" | 纯重载满足；**安装替换文件后无法保留旧会话**（Windows 文件占用），状态 `DEGRADED/ENGINE_FAILED` | A. 接受（本设计）；B. 安装改为"写入旁路目录 + 切换 model-dir"（需 `ModelRegistry` 可变更，破坏 §2.3"不新增表"以外的约束、且需二次重启）；C. 安装不做自动重载（违反 Q7） | 若选 B：需新增"活动模型目录"概念，`ModelRegistry` 从 `final` 变可变，风险与工作量显著上升；若误判 A，会与 AC-FM7 的字面表述冲突 |
| **D3** | 离线校验是否"加载会话" | AC-FI12/§8.1.1(4)"结构可加载"；Q9"校验锚点与结构" | **不加载**：锚点一致 ⇒ 内容与官方一致 ⇒ 结构合法；可加载性由 `reload` 判定 | A. 本设计；B. 校验时新建临时会话（与运行中引擎并存的第二份内存，且 Windows 下与活动会话共享同一文件句柄无冲突但内存翻倍） | 若坚持 B：`verify` 耗时会从 <500 ms 升至 1–3 s，且内存峰值 +13 MB |
| **D4** | `engineState` 失败语义（AC-FM2 vs AC-FM7） | AC-FM2"失败 → engineState=FAILED + 分类"；AC-FM7"失败但旧会话可用 → 仍 available=true" | `engineState` = **当前可用会话状态**；`lastReloadResult` = 最近动作结果；两字段并存 | A. 本设计；B. `engineState` 只反映最近动作（则 AC-FM7 的 `available` 必须另立字段） | 选 B：`available` 语义要改（`FaceModelDiagnosticsService` 与 `/ai/models` 契约变更，V14/AC-F8 回归风险） |
| **D5** | 失败分类"单一事实源"（DFX 7.4(1) vs 9.2/9.3(2)） | 7.4(1)"安装与重载共用同一枚举"；9.3(2)"引擎 `failureCategory` 沿用 4 类中文" | `FaceFailure`（11 类英文）为动作层枚举；`engineFailureCategory`（4 类中文）为引擎子分类；`lastReloadCategory=LOAD_FAILED` + `failureCategory=模型文件格式不合法` 并存 | A. 本设计（双字段 + 映射）；B. 把 4 类中文并入 11 类（违反 9.3(2) 的"不得新增自由文本"）；C. 只保留 4 类（无法表达 `CHECKSUM_MISMATCH` 等） | 选 C：AC-FI5/FI6/FI7 的"分类可枚举"不成立 |
| **D6** | 安装任务禁止自动重试的实现方式 | DFX 7.2(1)(3)、AC-FI15；既有引擎 `retryable=true` 固定 | 新增 `NonRetryableTaskException` + 引擎 1 处 `instanceof` 判定 | A. 本设计（最小侵入、可复用）；B. 在引擎内按 `TaskType` 白名单（硬编码类型，扩展差）；C. handler 自吞异常（会"假成功"，**禁止**） | 选 B：类型耦合；选 C：直接违反"HTTP 200/任务成功不作为判据"的原则 |
| **D7** | 重载接口同步 vs 异步 | DFX 7.1(2)"响应 ≤500 ms P95"；§8.2.2"202/200 + 结果" | **异步 202**；结果经 `/ai/models` 的 `lastReload*` 观察 | A. 本设计；B. 同步等待（≤30 s，违反 500 ms P95，但前端一次拿到结果） | 选 B：DFX 7.1(2) 不成立；V39 的 P95 采样会失败 |
| **D8** | 阶段枚举命名 | spec 9.1(3) 固定 `DOWNLOAD/VERIFY/WRITE/RELOAD/DONE`；需求表述为 `RESOLVE/DOWNLOAD/VERIFY/INSTALL/RELOAD` | 对外只用 spec 5 值；`RESOLVE` 合入 `DOWNLOAD`（0–2%）、`INSTALL` 即 `WRITE`；内部日志保留子阶段名 | A. 本设计；B. 对外扩为 6 值（破坏 9.1(3) 的"阶段名稳定"） | 选 B：`stage` 契约变更，需改 spec |
| **D9** | 串行下载 vs 并行 + 总 10 min | Q5"总 10 min、并发 1" | 串行（并发 1 指"安装会话"，不是"文件"）；总 10 min 不变；超时后重试复用已完成文件 | A. 本设计；B. 两文件并行（进度聚合复杂、峰值带宽翻倍）；C. 总时长放宽到 15 min（改 Q5） | 选 C：需用户确认；当前默认在慢网络下首装可能 `TIMEOUT`（可重试） |
| **D10** | 测试期允许回环 http 来源 | 安全要求"来源只能服务端配置""禁止客户端指定" | `allow-http-loopback` 默认 false，仅测试 profile 开启；启动校验来源形态，非法即 `installEnabled=false` | A. 本设计；B. 只允许 https，测试用"注入 `SourceCatalog` 假实现"（单测可行，E2E 困难） | 选 B：V33/V36/V37/V38 的 E2E 构造受限（只能靠单测），覆盖率下降 |
| **D11** | 前端进度通道 | §8.1.2 允许"SSE 或轮询" | **轮询 1 s**（复用 `taskApi`/新查询接口） | A. 本设计；B. 新开 SSE 通道 | 选 B：新增连接生命周期与权限点，收益低 |
| **D12** | 多实例部署下的互斥 | spec 6.2"单实例、单租户" | 进程内 guard（不跨进程） | A. 本设计；B. 引入分布式锁（新依赖，违反 AC-FX5） | 选 B：违反"无新增运行时依赖" |

### 2.9.3 实施顺序（供 tasks-v3 参考）

```plantuml
@startuml
left to right direction
rectangle "P15 事实源\nFaceEngineStatus 4 态\n+ 时间戳 + lastReload*" as P1
rectangle "P16 引擎可重载\nSessions 快照 + 读写锁\n+ FaceSessionFactory" as P2
rectangle "P17 安装域\nCatalog/Verifier/Downloader\n/Handler/Registry/Installer" as P3
rectangle "P18 互斥与门闸\nguard + NonRetryable\n+ index 拦截" as P4
rectangle "P19 接口与审计\n5 端点 + 3 事件 + 脱敏" as P5
rectangle "P20 前端\n面板操作区 + 进度 + 跳转" as P6
rectangle "P21 验证\nV29~V48 + 回归" as P7
P1 --> P2
P2 --> P3
P3 --> P4
P4 --> P5
P5 --> P6
P6 --> P7
@enduml
```

1. **先补事实源**（状态可读）：否则安装/重载结果无法对外表达，V39~V42 无从判定。
2. **再做重载**：安装的"自动重载"依赖它；`FaceSessionFactory` 同时解决可测性。
3. **再做安装**：先用单测（T2）跑通负向分类，再做 E2E（V33）。
4. **再做门闸**：互斥与索引 409 必须在接口对外之前就位，否则 V43 会暴露并发缺陷。
5. **再补审计与脱敏**：与接口同批，避免"先上线后补审计"。
6. **再做前端**：面板 → 跳转；跳转完成后**立即**复跑 V47/V48（原因区与面板 DOM 契约最易回归）。
7. **最后验证与收口**：R6 → R7 → R8，证据 `v3x-*`，`verification-v3` 逐项结论。

## 附录 A：AC 覆盖矩阵（本设计章节 → AC）

| AC | 覆盖章节 | 关键实现点 |
| --- | --- | --- |
| AC-FI1 | §2.6.1 | 操作区可见性矩阵 + `data-action` |
| AC-FI2 | §2.2.2①、§2.5.1 B20 | 只提交任务，前端不直连外网 |
| AC-FI3 | §2.6.2 | 确认对话框关键词（约 13 MB / 非商业研究） |
| AC-FI4 | §2.4.1、B21 | 请求体白名单校验（未知字段 400） |
| AC-FI5 | §2.4.1、B17 | `content-type` + 首字节 `0x3C` |
| AC-FI6 | §2.4.1、B16 | 双锚点（zip + 成员） |
| AC-FI7 | §2.4.1 | `minBytes=1024` |
| AC-FI8 | §2.4.2 | `.part` + `ATOMIC_MOVE` + `SKIPPED` 前置 |
| AC-FI9 | §2.2.4 | 活动任务判重 + `seq` 键 |
| AC-FI10 | §2.6.2 | 重装二次确认 → `reinstall=true` |
| AC-FI11 | §2.1.3A、§2.4.4 | 阶段 + 节流 + `progress` 可空 |
| AC-FI12 | §2.2.2⑥、B18 | 两文件 + 锚点 + `engineState=READY` |
| AC-FI13 | §2.1.3B、B5 | 安装后 `reload()`，PID 不变 |
| AC-FI14 | §2.6.4 | `DEGRADED` + 双动作指引 |
| AC-FI15 | §2.1.3A、D6 | 取消正常 return；超时 → `TIMEOUT` |
| AC-FI16 | §2.4.2、§2.6.3 | 逐文件结果 + 保留已完成 |
| AC-FM1 | §2.2.2④、§2.6.1 | 始终可见的"重新加载引擎" |
| AC-FM2 | §2.1.3B、B5 | 分类 + 耗时 + `lastReload*` |
| AC-FM3 | §2.1.3C | `tryLock` + guard → 409 `SYS_003` |
| AC-FM4 | §2.1.3C、B6 | `assertIndexAllowed()` |
| AC-FM5 | §2.2.2④、§2.6.4 | 无文件 → 409 `COM_006` |
| AC-FM6 | §2.2.2⑥⑦、B3/B7 | 5 个状态字段双出口 |
| AC-FM7 | §2.1.3B、D4 | 新建失败不触碰旧快照 |
| AC-FM8 | §2.9.1 Q3、V44 | 无 restart/shutdown 端点 |
| AC-FM9 | §2.6.1、V44 | 无启停开关 + `DISABLED` 指引 |
| AC-FP1 | §2.6.6、V45 | 5 端点 `@PreAuthorize` + 403 |
| AC-FP2 | §2.5.2 B25 | 3 类事件 + 结果分类 + 耗时 |
| AC-FP3 | §2.5.2 B25 | `detail` 仅枚举/数字；无 URL/路径 |
| AC-FP4 | §2.5.2 B26/B27 | 结构化日志 + 正则扫描 |
| AC-FP5 | §2.5.4 约束 2 | 不进 `ConfigService` 白名单 |
| AC-FP6 | §2.5.2 B25 | 异步 best-effort（沿用 `AuditService`） |
| AC-FP7 | §2.4.1 目标目录行、V48 | 只写 `registry.modelDir()` |
| AC-FL1 | §2.6.5 | 3 类原因 + `auth.isAdmin` |
| AC-FL2 | §2.6.5 | `?tab=components&focus=face.model` + 高亮 |
| AC-FL3 | §2.6.5 | EDITOR → "联系管理员" |
| AC-FL4 | §2.6.5、F5 | 插槽不破 `.face-reason` 计数与 `data-reason` |
| AC-FL5 | §2.6.5、F7 | 文案含"重载" + "重启后端" |
| AC-FX1~FX7 | §2.7、V48 | 回归 / 服务保护 / 构建 / 依赖 / 证据 / 可重复 |

## 附录 B：本设计**不**做的事（防扩大范围）

1. 不新增表、不新增迁移、不改 `task`/`face`/`person` 领域模型。
2. 不提供运行时启停人脸功能；不提供整机重启接口/按钮。
3. 不提供"上传任意 ONNX"入口；不提供客户端自定义 URL/镜像。
4. 不改 `/ai:face-index`、`/ai:face-cluster` 的请求/成功响应；只新增错误分支。
5. 不改组件四态枚举、条目数（7 + 5/4 组）、`ToolchainProbe` 分组。
6. 不改 `scripts/fetch-face-models.*` 的默认目录口径（只追加校验与输出字段）。
7. 不引入新运行时依赖（JDK `HttpClient`/`MessageDigest`/`ZipInputStream`、Node 内置 `http`）。
