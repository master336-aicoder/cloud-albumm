---
feature_ids: [F-FACE-02]
related_features: [F-FACE-01, F-SYS-01, F-MAP-01]
topics: [face, ai-model, install, service-management, security, supply-chain, audit, observability]
doc_kind: tasks-v3
created: 2026-11-17
spec: ./spec-v3.md
design: ./design-v3.md
baseline_spec: ./spec.md
baseline_design: ./design.md
baseline_tasks: ./tasks.md
baseline_tasks_v2: ./tasks-v2.md
baseline_verification: ./verification.md
inherits: [服务保护(5173 禁重启 / 8080 可重启须记账), 验收口径(非假通过), 配置基准(相对进程工作目录), 脱敏与证据不外泄凭据]
---

# F-FACE-02 编码任务清单 v3（受控安装 / 引擎热重载 / 服务管理）

> **唯一实现依据**：`docs/features/face-cluster-and-system-status/design-v3.md`（D1~D12、AC-FI1~FI16 / AC-FM1~FM9 / AC-FP1~FP7 / AC-FL1~FL5 / AC-FX1~FX7、V29~V48）。
> **需求依据**：`docs/features/face-cluster-and-system-status/spec-v3.md`。
> **增量性质**：不替换 `tasks.md`（T01~T51 / P1~P7）、`tasks-v2.md`（T52~T76 / P8~P14）。本文件任务号自 **T77** 起，阶段自 **P15** 起。
> **本文档只做任务规划**，不写任何业务代码；执行由编码 Agent 按 §0.4 顺序推进。
> **验收口径**：HTTP 200 / 202 **不是**成功判据；`skipped` / `blocked` 不写成"通过"；"接口存在"不是"验证已执行"。

---

## 0. 执行约定

### 0.1 标记与复杂度

| 标记 | 含义 |
| --- | --- |
| **必改** | 直接决定某条 AC 成立，不可省略 |
| **建议** | 消除漂移 / 提升可观测性与可测性，可不阻塞但强烈建议 |
| **可选** | 依赖用户决策或后续迭代 |

复杂度：`XS` ≤0.5h，`S` 0.5–1.5h，`M` 1.5–3h，`L` 3–6h（含自测，不含阶段验收）。

**完成定义（DoD）**：任务同时满足三项才算完成：①代码/配置已落盘且编译通过；②有可复现的验证手段（单测、脚本或接口证据）；③结论写入 `verification-v3.md` 对应 V 编号行（通过 / 未通过 / blocked + 原因 + 证据文件名）。

### 0.2 服务保护硬约束（最高优先级，任何任务不得违反）

1. **5173 全程禁止重启、禁止 kill、禁止改 `vite.config.*`**；前端改动一律靠 HMR 生效，全程 PID 必须前后一致。
2. **禁止触碰 `web/public/fonts/**`**：不得创建/删除/移动任何文件（Vite 监听会 `EBUSY` 崩溃，直接摧毁 5173）。
3. **禁止向 `web/**` 写入任何运行期文件**；安装/构造只允许写 `data/tmp/**` 与 `data/models/face/**`。
4. **8080 允许重启**，每次必须 5 步并留痕：①记录旧 PID + 完整命令行；②只停 8080 的 java 进程（按 PID，禁止 `Stop-Process -Name java`）；③用**同一条命令行 + 新 jar**（cwd=仓库根）重启；④采集证据；⑤恢复并复核 `GET /api/v1/ai/models`、`GET /api/v1/map/packs`、`GET /api/v1/system/components` 三者，记录新 PID。
5. **改后端代码后必须先打包再重启**：`server\mvnw.cmd -f server\pom.xml -DskipTests package`；8080 跑的是 `java -jar server/target/cloudalbum-server-0.1.0.jar`（非 `spring-boot:run`）。
6. **禁止用 `scripts/run-dev.ps1` 重启 8080**（会连带拉起 Vite，等于重启 5173）。
7. 凭据只来自环境变量（`FACE_USER` / `FACE_PASSWORD`）；证据文件不得含口令、token、完整 URL、绝对路径、用户名。

### 0.3 design-v3 决策 D1~D12 的任务落地位置

| 决策 | 结论（design-v3） | 落地任务 |
| --- | --- | --- |
| **D1** | 锚点必须实测；缺失 → `installEnabled=false` + 安装入口不可用 | **T107 → T108 → T109**（先实测、再写配置、再验证） |
| **D2** | 安装路径下"重载失败不保留旧会话"（Windows 文件锁必然） | T90 / T93 实现；T132（V40）如实记录 |
| **D3** | 离线校验**不**创建 ONNX 会话；可加载性由 reload 判定 | T101 |
| **D4** | `engineState`=当前可用会话；`lastReloadResult`=最近动作结果 | T88 / T95 / T114 |
| **D5** | `FaceFailure`（11 类英文）为动作层单一事实源；引擎 `failureCategory` 仍 4 类中文 | T88 / T102 / T116 |
| **D6** | `NonRetryableTaskException` + 引擎 1 处 `instanceof` 判定 | **T78** |
| **D7** | 重载异步 202，结果经 `/ai/models` 的 `lastReload*` 观察 | T100 / T114 |
| **D8** | 对外 `stage` 只用 `DOWNLOAD/VERIFY/WRITE/RELOAD/DONE` | T98 / T113 |
| **D9** | 两文件串行下载；总时长上限 10 min；超时重试时已合法文件 SKIPPED | T82 / T83 |
| **D10** | `allow-http-loopback` 默认 false，仅测试 profile 开启 | T79 / T126 |
| **D11** | 进度用轮询 1 s（非 SSE） | T113 / T114 |
| **D12** | 互斥为进程内 guard（单实例，不引分布式锁） | T92 |

### 0.4 阶段依赖与执行顺序（编号 = 实际执行顺序）

```
P15 安装域骨架（T77~T87）
  └─> P16 引擎热重载 + guard + Handler RELOAD（T88~T94）
        └─> P17 API / 诊断出口 / 审计（T95~T106）
              └─> P20-a 锚点实测与写配置（T107~T108）   ← P18 的硬前置
                    └─> P20-b R6 加载 + 可用性冒烟（T109）
                          └─> P18 前端面板操作矩阵与进度（T110~T117，HMR）
                                └─> P19 人物页联动（T118~T122，HMR）
                                      └─> P20-c 离线兜底与脚本口径（T123~T124）
                                            └─> P21 测试（T125~T130）
                                                  └─> P22 验证与文档（T131~T138）
```

**硬依赖（违反即返工）**：
1. T85 的 `RELOAD` 子步骤必须等 T90/T93；T86 的 `guard.tryBeginInstall()` 必须等 T92（P15 只留调用点）。
2. T108 写配置必须严格在 T107 实测之后；**禁止**凭空填写锚点。
3. T109（R6）必须在 P18 页面验证之前，否则安装按钮可见性（AC-FI1/FI3/FI10）无法构造。
4. T120 的 `?tab=` 白名单以 `SystemSettingsView.vue` 实测 tab 名为准（`overview/tasks/config/audit/components/backup`）。
5. T131 复用 T109 的 R6；若 P18~P21 期间后端有改动 → 重新打包并追加一次 R6'。
6. 未完成 R8（T135）前，不得声明"本特性已验证"。

### 0.5 与既有任务清单的边界（不重复）

| 既有范围 | 本文件是否覆盖 | 说明 |
| --- | --- | --- |
| T01~T51（P1~P7：诊断口径、原因区、聚类、组件面板、脚本、脚本验证） | **不覆盖** | 已交付；本文件仅在 T120/T121/T122 中**追加文案**，且必须保留既有断言关键词 |
| T52~T76（P8~P14：偏差修正、补测、脚本能力、重启批次） | **不覆盖** | `verification.md` 已收口；未通过项（V5/V8/V10~V13/V17/V21/V22、B9）**不在本版修复**，但本版新增能力不得使其更难执行 |
| V1~V28 | **不重写** | V1/V2/V3/V4/V6/V7 为"必须不回归"项，由 T135（V48）原样复跑 |
| `task` 表 / 迁移 / 依赖 | **均不改** | 复用 `TaskEntity`；不新增表、列、运行时依赖 |

### 0.6 关键红线（逐条落到任务）

| 红线 | 落点 |
| --- | --- |
| 幂等键**禁止固定值**（否则 `TaskEntity.idempotencyKey` 唯一索引在终态后永久占位，第二次安装永远返回旧 `FAILED`） | T84、T129（V31） |
| 安装失败**不得自动重试**（13 MB 会被重复下载 3 遍） | T78、T126（`attempt=1`） |
| `SKIPPED` 判定必须在 `detachForInstall()` **之前**（已合法文件不动会话、mtime 不变） | T85（V32/V35） |
| 写盘只能 `.part` → `Files.move(..., ATOMIC_MOVE)`，`.part` 与 target **同目录** | T82 / T85（V35） |
| Windows 覆盖前必须 `detachForInstall()`；`move` 失败立即 `reattach()` | T90 / T93（V40） |
| 来源只来自服务端配置；请求体出现 `url/mirror/source/endpoint` → 400，**不产生任务、无出站请求** | T80 / T97（V34） |
| 双锚点：压缩包 `sha256` + 成员 `memberSha256`；单文件 `sha256` | T80 / T81 / T107（V33） |
| `reload`：**锁外新建 → 写锁内交换 → 写锁内关旧**；失败不触碰旧快照 | T90（V41） |
| 互斥：安装/重载/索引提交 → 409 `CA-SYS-003`；guard 在 `finally` 必 `end()` | T92 / T94（V43） |
| 面板四态**不扩展**、条目数 7 + 5（4 组）**不变** | T104 / T105 / T111（V48） |
| 原因区 `.face-reason` 数量恒为 1、`data-reason` 取值不变 | T118 / T121（V47） |
| 脱敏：响应/日志/审计/证据不得出现绝对路径、完整 URL（含查询串）、token、异常原文 | T102 / T103 / T137（V46） |

---

## 1. P15 后端安装任务基建（T77~T87）

**阶段目标**：把"新增一种任务类型 + 受控来源 + 校验 + 下载 + 视图注册 + 幂等"做成可运行骨架，**不含引擎依赖部分**（RELOAD 子步骤与 guard 接线在 P16）。本阶段不改任何对外 HTTP 契约。

- [ ] **T77 【必改｜S】新增任务类型 `FACE_MODEL_INSTALL`（不改注册机制）**
  - **目标**：`TaskType` 追加 `FACE_MODEL_INSTALL`（**只追加，不改既有 12 个值的顺序与名称**）；确认 `TaskHandler` 仍按 Spring Bean 自动注册、`InMemoryTaskEngine` 构造收集逻辑**零改动**；确认 `GET /tasks?type=FACE_MODEL_INSTALL` 可过滤。
  - **文件**：`server/src/main/java/com/cloudalbum/common/task/TaskType.java:3-12`（枚举追加）；只读核对 `server/src/main/java/com/cloudalbum/system/task/InMemoryTaskEngine.java:70-78`、`server/src/main/java/com/cloudalbum/system/api/TaskController.java`
  - **验收**：AC-FI2（安装必须由后端任务执行）；判据：枚举 diff 仅 +1，既有类型值不变。
  - **验证**：V29 前置、V31（活动任务计数）。
  - **完成判据**：`mvnw -DskipTests compile` 通过；`git diff` 中 `TaskType.java` 仅新增一行。

- [ ] **T78 【必改｜S】`NonRetryableTaskException` + 引擎单点判定（禁止自动重试）**
  - **目标**：新增运行时异常，携带 `FaceFailure category`（放 `common.task`，避免安装域反向依赖引擎上下文）；`InMemoryTaskEngine.execute()` 失败分支加**一处**判定：`e instanceof NonRetryableTaskException` → `fail(task, msg, false)`；其余异常保持 `retryable=true`（**只加判定，不改重试次数/`attempt` 语义/worker 循环**）。
  - **文件**：`server/src/main/java/com/cloudalbum/common/task/NonRetryableTaskException.java`（新增）；`server/src/main/java/com/cloudalbum/system/task/InMemoryTaskEngine.java`（`execute()` 失败分支 `:259-282`）
  - **验收**：AC-FI15（取消/超时后不重复下载）、AC-FI16（部分安装不重复拉取已成功文件）；判据：安装任务失败后 `attempt=1` 且不再入队；既有类型（如 `MAP_PACK_INSTALL`）仍按原策略重试。
  - **验证**：V37/V38（任务 JSON `attempt=1`）、V36；T126（P21）断言。
  - **完成判据**：单测断言 `attempt=1`（T126/T129 落地）+ 代码走查确认判定是唯一改动点。

- [ ] **T79 【必改｜M】`app.ai.face.install.*` / `reload.*` 配置结构与 yml 骨架（锚点写空）**
  - **目标**：`AppProperties.Face` 追加 `install`、`reload`；结构 `Install{enabled,connectTimeoutMs,readTimeoutMs,totalTimeoutMs,maxConcurrent,minBytes,allowHttpLoopback,sources}`、`Source{id,detect:Endpoint,embed:Endpoint}`、`Endpoint{url,sha256,member,memberSha256,expectedBytes}`、`Reload{timeoutMs=30000}`；`application.yml` 追加完整键（`read-timeout-ms: 1800000`、`total-timeout-ms: 600000`、`max-concurrent: 1`、`min-bytes: 1024`、`allow-http-loopback: false`）；**两个来源的 `sha256`/`member-sha256`/`expected-bytes` 一律写空/0**；`max-concurrent > 1` 启动 WARN 并降为 1。
  - **文件**：`server/src/main/java/com/cloudalbum/common/config/AppProperties.java`（`Face` :50-53）、`server/src/main/resources/application.yml`（`app.ai.face` :66-69）
  - **验收**：AC-FI4（来源只能来自配置）、AC-FI5/FI6（锚点载体）、AC-FM1（`reload.timeout-ms`）；判据：空锚点**不导致启动失败**，且 `--app.ai.face.install.enabled` 可命令行覆盖。
  - **验证**：V33/V34；V29 前置；T109（`installEnabled=false` 分支）。
  - **备注**：**禁止**在 T79 填入任何猜测值；锚点由 T107/T108 落地。

- [ ] **T80 【必改｜M】`FaceModelSourceCatalog`（来源白名单 + 启动形态校验 + 双锚点就绪判定）**
  - **目标**：解析 `sources` 为 `SourceSpec{id,kind,url,archiveSha256,fileSha256,member,minBytes}`；启动校验：①`https://`；或 `http://` 仅当 `allowHttpLoopback=true` 且 host ∈ {`127.0.0.1`,`localhost`}；②URL **不得**含查询串（防签名凭据回显）；③必需锚点非空（detect 需 `sha256`；embed 需 `sha256` + `member` + `memberSha256`）；任一不满足 → `enabled=false` + `log.warn("face install disabled: <reason-code>")`（只写原因码，不写 URL/路径）；提供 `boolean enabled()`、`SourceSpec source(String sourceId)`、`List<SourceSpec> sources()`。
  - **文件**：`server/src/main/java/com/cloudalbum/ai/face/install/FaceModelSourceCatalog.java`（新增，含 `SourceSpec` record）
  - **验收**：AC-FI4（客户端不可覆盖）、AC-FI6（锚点必需）、AC-FP5（不可由页面改）、AC-FI1（`installEnabled` 数据源）。
  - **验证**：V33（来源形态）、V34（400 分支）、T109（`installEnabled` 真/假两态）。
  - **完成判据**：锚点为空的默认 yml 启动后 `enabled()=false` 且 WARN 仅含原因码；`allow-http-loopback=true` + `127.0.0.1` 时 `enabled()=true`（测试 profile）。

- [ ] **T81 【必改｜M】`FaceModelFileVerifier`（唯一校验实现，安装与离线校验共用）**
  - **目标**：`FileVerdict verify(Path target, Endpoint spec)` → `{present,bytes,result}`；判据固定顺序：`!present → NOT_INSTALLED`；`bytes <= minBytes → SIZE_INVALID`；首字节 `0x3C` → `HTML_RESPONSE`；`sha256 != 锚点 → CHECKSUM_MISMATCH`；否则 `OK`。`sha256(Path)` 用 `MessageDigest` **流式 64 KB buffer**（不得整文件读入内存）；`result` 只允许枚举名。
  - **文件**：`server/src/main/java/com/cloudalbum/ai/face/install/FaceModelFileVerifier.java`（新增，含 `FileVerdict` / `VerdictResult`）
  - **验收**：AC-FI6、AC-FI7、AC-FI8（`SKIPPED` 前置判定依赖此实现）、AC-FM5 前置；判据：同一实现被 `POST /ai/models:verify` 与安装任务共同调用（全仓仅一份哈希逻辑）。
  - **验证**：V33（三种分类）、V35（不落盘）、V30（`verdict`）。
  - **备注**：`minBytes` 来自配置，**不得**在类内硬编码 1024。

- [ ] **T82 【必改｜L】`FaceModelDownloader`（流式 + 取消 + 节流 + 拒绝矩阵 + zip 成员）**
  - **目标**：`DownloadResult download(SourceSpec spec, Path partFile, TaskContext ctx, Budget budget)`：`java.net.http.HttpClient`（connect 15 s / read 30 min / 总 10 min 由 `Budget` 计时）；`Redirect.NORMAL` 后仍非 200 → `HTTP_STATUS`；`content-type` 含 `text/html` → `HTML_RESPONSE`；首字节 `0x3C` → `HTML_RESPONSE`；`content-length` 驱动 `progress`（百分比），无 `content-length` 时 `percent=null` 只报 `doneBytes`；**每块检查 `ctx.isCancelled()`**；进度上报 **≤1 次/500 ms**；zip 用 `import java.util.zip.ZipInputStream` 只取指定 `member`，并在落盘前校验成员 `sha256`；`partFile` 必须与最终 target **同目录**；不跟随非 http(s) 跳转；失败抛带分类的 `NonRetryableTaskException`（取消除外）。
  - **文件**：`server/src/main/java/com/cloudalbum/ai/face/install/FaceModelDownloader.java`（新增，含 `DownloadResult` / `Budget`）
  - **验收**：AC-FI5、AC-FI11（阶段与进度、不伪造百分比）、AC-FI15（取消 ≤5 s）、AC-FI6（成员锚点）。
  - **验证**：V33、V37、V38；T126（P21）。
  - **备注**：**不得**复用 `MapPackTaskHandler` 的"URL 由 payload 传入"范式；URL 只能来自 `SourceSpec`。

- [ ] **T83 【必改｜M】`FaceModelInstallRegistry`（活动任务 + 阶段化视图 + 惰性清理）**
  - **目标**：`AtomicReference<Long> activeTaskId` + `ConcurrentHashMap<Long, InstallSnapshot> snapshots`；`begin(actorId)`、`update(taskId,stage,percent,done,total)`、`fileResult(taskId,fileName,result,bytes)`、`finish(taskId,status,category,reloadResult)`、`view(taskId)`、`activeTaskId()`；`files` 固定两条（`yunet.onnx`、`mobilefacenet.onnx`）顺序稳定、**不含 path**；终态后保留 10 min（**读取时顺带清理，禁止新增 `@Scheduled`/独立线程**）；`view` 读取 ≤5 ms；`progress` 可为 `null`。
  - **文件**：`server/src/main/java/com/cloudalbum/ai/face/install/FaceModelInstallRegistry.java`（新增，含 `InstallSnapshot` / `InstallFileSnapshot`）
  - **验收**：AC-FI9（活动任务判重数据源）、AC-FI11（阶段/进度/耗时）、AC-FI16（逐文件结果）。
  - **验证**：V31、V29、V36。

- [ ] **T84 【必改｜M】安装幂等键策略：随机 seq 键 + 活动任务判重（避开唯一索引永久占位）**
  - **目标**：**禁止**固定幂等键；键形如 `face-model-install:{seq}`（进程内 `AtomicLong`，总长 <40，远小于 96）；"重复点击"用 `registry.activeTaskId()` 判非终态，**不用**幂等键；在 `synchronized` 块内完成"判活动 → 生成 key → `submit(TaskSpec)` → 记 active"；若唯一索引并发命中（抛出约束异常）→ 捕获并返回既有任务（不得冒泡 500）；**终态任务不复用**（第二次安装必须得到新 `taskId`）。
  - **文件**：`server/src/main/java/com/cloudalbum/ai/face/install/FaceModelInstaller.java`（`submit` 的键生成与并发段）
  - **验收**：AC-FI9、AC-FI10（重装必须产生新 `taskId`）；判据：终态后再安装 ≠ 返回旧 `FAILED`。
  - **验证**：V31、V32；T129（P21 专项）。
  - **备注**：退路（仅当 seq 异常）为"分钟桶键"，需在 `verification-v3` 记录（design §2.8.2 幂等层）。

- [ ] **T85 【必改｜L】`FaceModelInstallTaskHandler` 骨架（DOWNLOAD/VERIFY/WRITE + SKIPPED + ATOMIC_MOVE + 清理）**
  - **目标**：实现 `TaskHandler`（`type()=FACE_MODEL_INSTALL`），`payload={sourceId,reinstall}`；流程 `RESOLVE(对外 DOWNLOAD 0–2%) → DOWNLOAD(2–70%) → VERIFY(70–80%) → WRITE(80–85%) →（RELOAD 在 T93 接线）`；**`SKIPPED` 判定必须在 `detachForInstall()` 之前**（已合法文件：不写、不动会话、mtime 不变）；WRITE 逐文件 `.part` → `Files.move(part,target,ATOMIC_MOVE)`；仅确有文件替换时进入 RELOAD；**取消 → 正常 `return`**（抛异常会走 `fail()` 进重试）；其他失败 → `throw new NonRetryableTaskException(category)`；`finally` 删除所有 `.part`/`.downloading`；目标目录必须取 `modelRegistry.modelDir()` 解析结果（**不得**指向 `web/**`）；每阶段写 `registry`；留 RELOAD 调用点与审计调用点。
  - **文件**：`server/src/main/java/com/cloudalbum/ai/face/install/FaceModelInstallTaskHandler.java`（新增）
  - **验收**：AC-FI2、AC-FI8、AC-FI11、AC-FI12、AC-FI15、AC-FI16、AC-FP7；判据：失败后目标目录哈希与文件集合不变、无 `.part`。
  - **验证**：V33、V35、V36、V37、V38。
  - **备注**：本任务**不**实现重载；不能"假成功"（禁止 handler 自吞异常）。

- [ ] **T86 【必改｜M】`FaceModelInstaller.submit()` 提交编排（预检 / 判重 / 400 / 任务提交）**
  - **目标**：`submit(actorId, reinstall)`：①`catalog.enabled()` 且两来源锚点就绪，否则 503 `COM_009`（**不产生任务**）；②活动任务 → 返回既有 `existing=true` + 同 `taskId`；③`guard.tryBeginInstall()` 失败 → 409 `SYS_003`（T92 接线）；④`face.model=NORMAL && reinstall != true` → 400 `COM_002`"模型已安装；如需重装请确认"；⑤按 T84 生成键并 `submit(TaskSpec)`；⑥记 active；⑦发提交审计（T102 接线）。**请求线程内不得下载**（提交响应 ≤500 ms）。
  - **文件**：`server/src/main/java/com/cloudalbum/ai/face/install/FaceModelInstaller.java`（新增）
  - **验收**：AC-FI2、AC-FI4、AC-FI9、AC-FI10、AC-FM3。
  - **验证**：V31、V32、V34、V43。

- [ ] **T87 【建议｜XS】`install` 包依赖方向固化（防构造循环）**
  - **目标**：确立单向依赖 `install → common.task / ai.face(FaceOperationGuard, ModelRegistry, FaceEngineReloader)`；**`ai.face` 主包不得反向依赖 `install`**（`FaceService` 只依赖 guard）；`install` **不得**依赖 `system.diagnostics`；补 `package-info.java` 说明 + 类注释。
  - **文件**：`server/src/main/java/com/cloudalbum/ai/face/install/package-info.java`（新增）
  - **验收**：AC-FX4（可编译）、AC-FX5（无新依赖）；判据：`install` 包 import 清单不含 `system.diagnostics` / `system.service`。
  - **验证**：CP-P15 静态核对。

**阶段检查点 CP-P15**
- [ ] **CP-P15【编译 / 枚举 / 依赖方向 / 服务保护】**
  1. `server\mvnw.cmd -f server\pom.xml -DskipTests compile` → BUILD SUCCESS；
  2. `TaskType` diff 仅 +1 且既有值顺序未变；新增 7 个类均在 `ai.face.install`（除 `NonRetryableTaskException` 在 `common.task`）；
  3. `install` 包 import 白名单核对通过（无 `system.diagnostics`）；
  4. 空锚点配置下 `FaceModelSourceCatalog` 构造不抛异常（代码走查 + T109 实测）；
  5. 5173 PID 未变、8080 未重启（本阶段不加载，禁止声称"接口已生效"）。

---

## 2. P16 引擎热重载与动作守卫（T88~T94）

**阶段目标**：让引擎"可重载、可失败回退、可被互斥保护"，并把 T85/T86 的 RELOAD 与 guard 调用点接上。本阶段不改 HTTP 契约（`/ai/models` 字段在 P17）。

- [ ] **T88 【必改｜M】`FaceEngineStatus` 扩 4 态 + 时间戳 + `lastReload*`（事实源）**
  - **目标**：`EngineState` 追加 `RELOADING`（**仅过程态，不进组件四态**）；`Snapshot` 追加 `lastAttemptAt`/`lastSucceededAt`（`Instant`）/`lastReloadResult`（`SUCCEEDED|FAILED|SKIPPED`）/`lastReloadCategory`（`FaceFailure`）/`lastReloadElapsedMs`；新增 `markReloading()`、`markReload(outcome,category,elapsedMs)`；`markReady()` 写 `lastSucceededAt`，`markFailed()` 写 `lastAttemptAt`；`classify()` 4 类中文**保持不变**；新增 `lastFailureCategoryOrNull()`；**禁止**保存 `Throwable.message/toString/stack` 或任何路径。
  - **文件**：`server/src/main/java/com/cloudalbum/ai/face/FaceEngineStatus.java:14-57`
  - **验收**：AC-FM2、AC-FM6、AC-FI14（分类映射）；判据：`failureCategory` 只可能是 4 类中文之一。
  - **验证**：V39、V40、V41。

- [ ] **T89 【必改｜M】`FaceSessionFactory` 接口 + `OrtSessionFactory` 默认实现（可测性叶子）**
  - **目标**：包内可见接口 `Sessions create(ModelRegistry registry)`；`Sessions(OrtEnvironment env, OrtSession detect, OrtSession embed)` 为不可变 record；默认实现参数与现状一致（`SessionOptions.setIntraOpNumThreads(min(4,cpu))`）；支持测试注入假实现（用于"超时丢弃迟到会话"与"失败保留旧会话"）。
  - **文件**：`server/src/main/java/com/cloudalbum/ai/face/FaceSessionFactory.java`（新增）、`server/src/main/java/com/cloudalbum/ai/face/OnnxFaceEngine.java`（构造注入）
  - **验收**：AC-FM2（可解释结果）、AC-FM7（可测构造）；判据：`Sessions` 不含路径、不可序列化。
  - **验证**：V41（T125 单测载体）。

- [ ] **T90 【必改｜L】`OnnxFaceEngine`：不可变 `Sessions` 快照 + 读写锁 + `reload/detach/reattach`**
  - **目标**：三个 `volatile` 字段（`:42-44`）合并为 `volatile Sessions sessions` + `ReentrantReadWriteLock`；`init()` 改为调用 `reload()` 的"首次装载"分支（文件不可用 → `markSkipped` 并 return）；`reload()`：**锁外**由 `FaceSessionFactory` 新建 → **写锁内**单引用交换 → **写锁内**关闭旧快照（`detect → embed → 复用 env`）；新建失败 → **旧引用完全不动**（天然满足 Q8=A）；`detachForInstall()`：写锁内关闭并置 `null` + `markSkipped()`；`reattach()` = `reload()`；`detect()/embed()`：读锁 + **取一次快照引用**全程使用（`:109`、`:236`）；`closeQuietly(Sessions)` 改为**只关闭传入快照**（不再清空当前引用，`:288-301`）；`available()` = `sessions != null`。
  - **文件**：`server/src/main/java/com/cloudalbum/ai/face/OnnxFaceEngine.java`（`:42-44`、`:46-65`、`:67-69`、`:109`、`:236`、`:288-301`）
  - **验收**：AC-FM1、AC-FM2、AC-FM7（失败保留旧会话）、AC-FI13、DFX 7.2(4)（无会话泄漏）。
  - **验证**：V39、V40、V41；T125（P21）。
  - **备注**：**加锁顺序固定：先 guard 再写锁**；禁止在写锁内做 `createSession`。

- [ ] **T91 【必改｜M】`FaceEngineReloader`（互斥 + 30 s 上限 + 迟到会话丢弃 + 状态/审计/日志）**
  - **目标**：`ReloadResult reload(Trigger)`（`Trigger=MANUAL|INSTALL`）：①`guard.tryBeginReload()` 失败 → 409 `SYS_003`；②文件事实不可用 → 409 `COM_006`（"请先安装"）；③`enabled=false` → 409 `COM_006`（含配置键文案）；④`status.markReloading()`；⑤`engine.reload()` 经 `CompletableFuture.orTimeout(props.face.reload.timeoutMs=30000)`，迟到结果用 `AtomicReference<Sessions>` 接收并**关闭**；⑥`markReload(outcome,category,elapsedMs)`；⑦调用审计发布（T102）；⑧结构化日志 `face.reload action=result trigger=… category=… elapsedMs=… pid=…`（**不含路径/URL**）；⑨`finally guard.end()`。
  - **文件**：`server/src/main/java/com/cloudalbum/ai/face/FaceEngineReloader.java`（新增）
  - **验收**：AC-FM1、AC-FM2、AC-FM5、AC-FM6、AC-FI14。
  - **验证**：V39、V40、V42。

- [ ] **T92 【必改｜M】`FaceOperationGuard`（NONE/INSTALLING/RELOADING + CAS + `assertIndexAllowed`）**
  - **目标**：`@Component` 进程内单例；`AtomicReference<OperationState>` CAS `tryBeginInstall()` / `tryBeginReload()`（失败返回 `false`，**不排队**）；`end()`（`finally` 必调）；`current()`；`assertIndexAllowed()`：非 `NONE` → `throw new BizException(ErrorCode.SYS_003, "正在安装/重载人脸模型，请稍后")`；**加锁顺序固定：先 guard 再引擎写锁**（防死锁，写入类注释）。
  - **文件**：`server/src/main/java/com/cloudalbum/ai/face/FaceOperationGuard.java`（新增）
  - **验收**：AC-FM3、AC-FM4、AC-FI9（安装互斥）。
  - **验证**：V43；T127（P21）。

- [ ] **T93 【必改｜S】Handler `RELOAD` 阶段 + Installer `guard` 接线 + 安装路径 Q8 边界**
  - **目标**：①`FaceModelInstallTaskHandler` 在 WRITE 后调用 `reloader.reload(INSTALL)`；**全 `SKIPPED` → `reloadResult=SKIPPED` 且不重载**；成功 → `DONE`；重载失败但文件合法 → 任务 `FAILED` 分类 `LOAD_FAILED` + `reloadResult=FAILED`（**安装路径不保留旧会话**，design D2，需显式注释说明是 OS 文件锁必然）；②`FaceModelInstaller` 提交阶段只做 `tryBeginInstall()` 预检，**guard 的 `end()` 由 handler 的 `finally` 负责**（避免提交后未执行导致永久 `INSTALLING`）；③所有异常分支与取消分支都保证 `end()` 被执行。
  - **文件**：`server/src/main/java/com/cloudalbum/ai/face/install/FaceModelInstallTaskHandler.java`、`server/src/main/java/com/cloudalbum/ai/face/install/FaceModelInstaller.java`
  - **验收**：AC-FI13（安装后自动重载、PID 不变）、AC-FI14、AC-FI12（成功判据含 `READY`）、AC-FM3。
  - **验证**：V29、V40、V43。
  - **备注**：若"安装成功 + 重载失败"要求"仍 available"，属 design D2 已知冲突，**不得**在实现里绕过 Windows 文件锁（禁止"不替换文件"假实现）。

- [ ] **T94 【必改｜S】`FaceService.index()` 增加 guard 门闸 + 409 文案**
  - **目标**：`index()` 在 `requireLibrary` 之后、`diagnostics.ready()` 之前调用 `guard.assertIndexAllowed()`（不新增任务、不改既有 409 分支）；`COM_006` 文案追加"或在系统设置重载引擎后再试"，**保留** `pwsh scripts/fetch-face-models.ps1`、`<数据根>/models/face`、"重启后端"关键词。
  - **文件**：`server/src/main/java/com/cloudalbum/ai/face/FaceService.java:44-50`
  - **验收**：AC-FM4、AC-FL5（关键词不回归）。
  - **验证**：V43 ③（索引 409 且任务不新增）、V47。

**阶段检查点 CP-P16**
- [ ] **CP-P16【编译 / 既有单测 / 并发契约走查 / 服务保护】**
  1. `server\mvnw.cmd -f server\pom.xml -DskipTests compile` 通过；`mvnw test -Dtest=TreeAssetApiTest` 通过（既有 `/ai/models` 断言**未修改**）；
  2. 走查 4 项：①锁外新建、锁内交换、锁内关旧；②新建失败旧引用未动；③加锁顺序（先 guard 后写锁）；④`finally guard.end()` 覆盖取消/异常/重载超时三分支；
  3. `detachForInstall` 只在确有文件替换时调用；`SKIPPED` 分支不调用；
  4. 5173 PID 未变；8080 未重启（统一在 T109 加载）。

---

## 3. P17 API、诊断出口与审计（T95~T106）

**阶段目标**：把 5 个端点、`/ai/models` 追加字段、`/system/components` detail/hint 追加、3 类审计与脱敏全部就位。**本阶段不重启**，接口冒烟在 T109（R6）。

- [ ] **T95 【必改｜S】`ModelStatus` 追加 7 可选字段 + `FaceModelDiagnosticsService` 出口**
  - **目标**：`FaceDtos.ModelStatus` 追加可空字段 `engineState`、`failureCategory`、`lastAttemptAt`、`lastSucceededAt`、`lastReloadResult`、`lastReloadCategory`、`lastReloadElapsedMs`（既有 `kind/version/available/reason/fileName/dirAlias/bytes/license` 名称与语义**不变**）；`models()` 从 `FaceEngineStatus.snapshot()` 填充（`null` 由 `spring.jackson.default-property-inclusion=non_null` 省略）；新增 `engineSnapshot()` 供组件探针复用；`reason()` **不改**（顺序与语义不变）。
  - **文件**：`server/src/main/java/com/cloudalbum/ai/face/FaceDtos.java`（`ModelStatus`）、`server/src/main/java/com/cloudalbum/ai/face/FaceModelDiagnosticsService.java:16-51`
  - **验收**：AC-FM6（状态可见）、AC-FI12（成功判据）、AC-FX2（既有字段不回归）。
  - **验证**：V39、V46；T128（P21）。

- [ ] **T96 【必改｜M】`FaceModelOperationsController`：5 个端点 + OWNER/ADMIN**
  - **目标**：新增 `POST /api/v1/ai/models:install`（202 `InstallAccepted{taskId,status,existing}`）、`GET /api/v1/ai/models/install/{taskId}`、`POST /api/v1/ai/models/install/{taskId}:cancel`、`POST /api/v1/ai/models:reload`（202 `ReloadAccepted{status,startedAt}`）、`POST /api/v1/ai/models:verify`；全部 `@PreAuthorize("hasAnyRole('OWNER','ADMIN')")`；**不得**新增任何 `restart`/`shutdown` 端点；`/ai/models` 既有路由与权限（仅登录）**零变更**。
  - **文件**：`server/src/main/java/com/cloudalbum/ai/face/install/FaceModelOperationsController.java`（新增）；只读核对 `server/src/main/java/com/cloudalbum/ai/face/FaceController.java:44-47`
  - **验收**：AC-FI2、AC-FM1、AC-FP1、AC-FM8（禁止项）。
  - **验证**：V34、V39、V42、V45。

- [ ] **T97 【必改｜M】安装请求体白名单：任何 `url/mirror/source/endpoint` → 400**
  - **目标**：`install` 仅允许 `{reinstall, confirmLicense}`；出现 `url`/`mirror`/`source`/`endpoint` 或**任何未知字段** → 400 `COM_002`"不支持自定义下载来源"，**不产生任务、无出站请求**；实现二选一并在注释声明：①`@JsonIgnoreProperties(ignoreUnknown=false)` 的请求 record；②显式解析原始 `Map<String,Object>` 并白名单校验。
  - **文件**：`FaceModelOperationsController.java`（`InstallRequest` 与解析）、`FaceModelInstaller.java`
  - **验收**：AC-FI4、AC-FP1；判据：`GET /tasks` 无新增、后端日志无出站痕迹。
  - **验证**：V34；T128（P21）。
  - **备注**：**禁止**照搬 `GeoController:71-84` 的"客户端传 URL"范式。

- [ ] **T98 【必改｜S】安装/校验 DTO + 一致性约束 + `stage` 五值**
  - **目标**：定义 `InstallTaskView`、`InstallFileResult`、`VerifyFileView`、`VerifyResult`；`stage ∈ {DOWNLOAD,VERIFY,WRITE,RELOAD,DONE}`（**不新增枚举值**）；`progress` 可为 `null`；一致性：`SUCCEEDED ⇒ 两文件 result≠FAILED 且 reloadResult≠FAILED`、`FAILED ⇒ failureCategory 非空`、`CANCELLED ⇒ cancelled=true`；`files[].fileName` 只允许两文件名、**不含 path**；任务未命中 → 404 `COM_005`。
  - **文件**：`server/src/main/java/com/cloudalbum/ai/face/install/FaceModelInstallDtos.java`（新增，或追加到 `FaceDtos.java`）
  - **验收**：AC-FI11、AC-FI12、AC-FI16、AC-FP4（不含路径）。
  - **验证**：V29、V31、V36。

- [ ] **T99 【必改｜S】安装取消端点（复用引擎 `cancel()`，仅限本任务类型）**
  - **目标**：`cancel(taskId)`：任务存在且 `type=FACE_MODEL_INSTALL` 且非终态；直接调用 `InMemoryTaskEngine.cancel(taskId)`（**不重复实现**）；404 `SYS_001` / 409 `SYS_002` / 403 `COM_004`；取消后 ≤5 s 停下载并清理临时文件（依赖 T85 每块检查 + `finally`）。
  - **文件**：`FaceModelOperationsController.java`（cancel 映射）、`FaceModelInstaller.java`（类型与状态校验）
  - **验收**：AC-FI15；判据：`status=CANCELLED`、目录集合不变、无 `.part`。
  - **验证**：V37。

- [ ] **T100 【必改｜S】重载端点（异步 202；三类拒绝分支）**
  - **目标**：`reload()` 调用 `reloader.reload(MANUAL)` 并立即 202；`MISSING` → 409 `COM_006`"请先安装人脸模型（`<数据根>/models/face`）后再重载"；`INSTALLING` 或并发重载 → 409 `SYS_003`；`DISABLED` → 409 `COM_006`（`app.ai.face.enabled` + "重启生效"）；**不在请求线程内等待加载**（DFX 7.1(2) ≤500 ms）。
  - **文件**：`FaceModelOperationsController.java`（reload 映射）、`FaceEngineReloader.java`
  - **验收**：AC-FM1、AC-FM2、AC-FM3、AC-FM5。
  - **验证**：V39、V42、V43。

- [ ] **T101 【必改｜S】离线校验端点（同步只读；不加载会话）**
  - **目标**：`verify()` 返回 `VerifyResult{verdict, files[]}`；`verdict ∈ {OK, NOT_INSTALLED, DEGRADED}`；判据 `present + bytes>minBytes + 首字节≠0x3C + sha256==锚点`（D3：**不创建 ONNX 会话**）；锚点未配置 → 503 `COM_009`；目录不存在 → 200 `NOT_INSTALLED`（不是错误）；**不写审计**，仅日志 `face.verify verdict=… elapsedMs=…`；≤5 s。
  - **文件**：`FaceModelOperationsController.java`（verify 映射）、`FaceModelFileVerifier.java`
  - **验收**：AC-FI12（兜底口径）、AC-FP7。
  - **验证**：V30。

- [ ] **T102 【必改｜M】`FaceAuditPublisher`：3 类事件 + 脱敏 detail**
  - **目标**：统一发布 `FACE_MODEL_INSTALL_SUBMIT`、`FACE_MODEL_INSTALL_RESULT`、`FACE_ENGINE_RELOAD`；用 `ApplicationEventPublisher.publishEvent(new AuditEvent(actorId, actionType, targetType, targetId, detail, ip))`；`detail` **只允许** `sourceId`/`category`/`durationMs`/`reloadResult`/`skippedFiles`；**禁止** URL、绝对路径、hash、token、异常原文；异步 best-effort（沿用 `AuditService` `@Async @EventListener`，失败仅 WARN）；接入 Installer / Handler / Reloader。
  - **文件**：`server/src/main/java/com/cloudalbum/ai/face/FaceAuditPublisher.java`（新增）；只读核对 `server/src/main/java/com/cloudalbum/common/event/AuditEvent.java:7-14`、`server/src/main/java/com/cloudalbum/system/service/AuditService.java:24-41`
  - **验收**：AC-FP2、AC-FP3、AC-FP6。
  - **验证**：V46。

- [ ] **T103 【必改｜XS】来源展示脱敏工具（install 包内私有，不改 `PathMasker`）**
  - **目标**：新增 `SourceIdOnly.display(SourceSpec)`，只返回 `sourceId`（或白名单域名），供响应/日志/审计统一使用；**不放** `system.diagnostics.PathMasker`（避免 `ai.face → system.diagnostics` 反向依赖，见 design §2.1.2 约束 4）；`PathMasker.maskPath/maskText` 语义**不动**。
  - **文件**：`server/src/main/java/com/cloudalbum/ai/face/install/SourceIdOnly.java`（新增）
  - **验收**：AC-FP4；判据：任何安装相关输出不含 `https?://`、`?`、`X-Amz-`、`token`。
  - **验证**：V46（正则零命中）。
  - **备注**：本任务与 design B26 的落点不同，已登记在附录 C（D-V3-1）。

- [ ] **T104 【必改｜M】`SystemComponentsService.faceModel()`：detail 追加 7 键 + hint 追加一句**
  - **目标**：`detail` 追加 `installEnabled`（`catalog.enabled()`）、`installActiveTaskId`、`reloadState`（`IDLE|RELOADING`）、`lastReloadResult`、`lastReloadElapsedMs`、`lastAttemptAt`、`lastSucceededAt`；`hint` 追加"或在下方安装/修复（OWNER/ADMIN）"，**保留** `pwsh scripts/fetch-face-models.ps1` 与 `dirAlias`；注入 `FaceModelInstallRegistry`（只读 `activeTaskId`）与 `FaceEngineStatus`（只读快照，经 `engineSnapshot()`）；**不得**新增 I/O（单次读取 ≤1 ms）；四态映射（`OK→NORMAL`；`ENGINE_FAILED/DISABLED→DEGRADED`；其余→`MISSING`）与条目数**不变**。
  - **文件**：`server/src/main/java/com/cloudalbum/system/diagnostics/SystemComponentsService.java:156-184`
  - **验收**：AC-S7（hint 保留命令）、AC-FI1（`installEnabled` 数据源）、AC-FM6、AC-FM9、AC-FX2。
  - **验证**：V15、V47、V48。

- [ ] **T105 【建议｜XS】`toolchain.face.*` hint 追加"面板可安装"（条目/分组不变）**
  - **目标**：`toolchain.face.yunet`、`toolchain.face.embed` 的 `hint` 追加"可在系统设置组件面板安装/修复"；**条目数 5、分组 4、id/groupLabel 不变**。
  - **文件**：`SystemComponentsService.java`（toolchain 分支 `:280-345`）
  - **验收**：AC-S7、AC-FX2。
  - **验证**：V48（条目数/分组断言）。

- [ ] **T106 【必改｜XS】配置边界核对：`app.ai.face.install.*` / `reload.*` 不进白名单**
  - **目标**：核对 `ConfigService.DEFAULTS`（`:21-38`）不含上述键 → `PUT /api/v1/configs` 写入 → 422 `SYS_004`；配置页无该键；若误加入则移除；**不得**把锚点或 URL 暴露到配置页/响应。
  - **文件**：`server/src/main/java/com/cloudalbum/system/service/ConfigService.java`（只读核对，必要时移除）、`server/src/main/resources/application.yml`
  - **验收**：AC-FP5；判据：配置页检索 `app.ai.face.install` 为空；写入返回 422 `CA-SYS-004`。
  - **验证**：V45。

**阶段检查点 CP-P17**
- [ ] **CP-P17【编译 / 既有单测 / 契约静态核对 / 服务保护】**
  1. `server\mvnw.cmd -f server\pom.xml -DskipTests compile` 通过；`mvnw test -Dtest=TreeAssetApiTest` 通过；
  2. 契约静态核对：`ModelStatus` 既有 8 字段名/类型未变、7 个新字段可空；`stage` 仅 5 值；`files[]` 无 `path`；5 端点权限注解齐全；`/ai/models` 权限未变；
  3. `SystemComponentsService` 新增字段均来自内存快照（无文件 I/O、无建连）；
  4. 5173 PID 未变、8080 未重启；**本阶段不得声称"接口已验证"**（冒烟在 T109）。

---

## 4. P20-a 锚点实测与配置落地（T107~T108，P18 硬前置）

**阶段目标**：把"安装入口是否可用"的决定性事实（官方文件哈希）**先实测、再写配置**。本阶段不得凭空填写任何哈希。

- [ ] **T107 【必改｜S｜D1 阻塞项】官方来源锚点与字节数实测（只写 `data/tmp`）**
  - **目标**：①确认 pinned tag（**禁止** `main` 分支地址）；②把两个官方文件下载/提取到 `data/tmp/face-anchor/`（**禁止**写入 `data/models/face`，**禁止**触碰 `web/**`）；③计算并二次复核：`detect.sha256`（YuNet onnx）、`embed.sha256`（`buffalo_sc.zip` 压缩包锚点）、`memberSha256`（成员 `w600k_mbf.onnx`）、`expectedBytes`（两个，压缩包与成员各一）；④记录 `sourceId=official`、域名与路径（**证据中不得含查询串/凭据**）；⑤输出 `data/tmp/face-anchor/anchors.json` 与证据 `screenshots/face-status/v3x-anchors.json`。**若外网不可达：不得猜测** → 标 `blocked(anchor-unavailable)`，进入 T108 的空锚点分支。
  - **文件**：`data/tmp/face-anchor/**`（构造目录，允许删除）；证据 `screenshots/face-status/v3x-anchors.json`；`Get-FileHash -Algorithm SHA256` / `sha256sum`
  - **验收**：AC-FI6（锚点真实）、AC-FX5（不新增依赖）、AC-FX7（证据脱敏）；判据：两次独立计算一致；证据无用户名/绝对路径/完整 URL。
  - **验证**：V33（锚点值被使用）、V29 前置。
  - **备注**：`data/tmp` 与 `data/models/face` 之外**禁止**落任何文件；下载失败只允许记 `blocked`。

- [ ] **T108 【必改｜XS】写入 `application.yml`（实测值）或空锚点 + `installEnabled=false`（不可得时）**
  - **目标**：把 T107 实测值写入 `app.ai.face.install.sources.official.detect.sha256/expected-bytes` 与 `...embed.sha256/member/member-sha256/expected-bytes`；URL 固定为 pinned tag；顺序严格为"**先实测 → 再写配置 → 再验证**"。若 T107 为 `blocked`：**保持空字符串** + `install.enabled=false`，并在 `verification-v3` 预置 `blocked` 说明（V29/V33 相应子项随之为 blocked）。
  - **文件**：`server/src/main/resources/application.yml`（`app.ai.face.install.sources.official`）
  - **验收**：AC-FI6、AC-FP5；判据：yml 中不存在 `main` 分支地址、不存在查询串、不存在占位假哈希。
  - **验证**：V33、V29；T109（`installEnabled` 真/假）。
  - **备注**：这些键**不进** `ConfigService` 白名单（T106）。

**阶段检查点 CP-P20a**
- [ ] **CP-P20a【锚点决定可审计 / 配置与证据一致】**
  1. `data/tmp/face-anchor/anchors.json` 存在，三份 sha256 + 两份字节数齐全，且与 yml 逐字一致（或明确记录 `blocked`）；
  2. yml 中无 `main`、无 `?`/签名参数、无虚构值；
  3. `data/models/face` 未被本阶段写入；`git status --short` 中 `web/**` 无变化；
  4. 5173 PID 未变（本阶段不重启）。

---

## 5. P20-b R6 加载与可用性冒烟（T109）

- [ ] **T109 【必改｜S】R6：打包 + 五步重启 + `installEnabled` 与 5 端点冒烟**
  - **目标**：①`server\mvnw.cmd -f server\pom.xml -DskipTests package`（jar 时间戳为本次构建）；②按 §0.2 五步重启 8080（记录旧 PID → 只停 8080 → 同命令行 + 新 jar → 采证 → 复核三接口），新 PID 写入重启台账（**R6**，P22 复用）；③`GET /system/components` 校验 `face.model.detail.installEnabled`（锚点就绪 = true / 空锚点 = false）、`reloadState=IDLE`、`lastReloadResult=null`，条目数 7 + 5（4 组）；④5 端点冒烟：OWNER `install` → 202 + `existing` 字段（**若开始真实下载，3 s 内调用 cancel 并记录，不得污染基线**）、`GET install/{taskId}` 200、`verify` 200（`NOT_INSTALLED`）、无模型时 `reload` 409 `COM_006`、EDITOR 403 `COM_004`。
  - **文件**：`server/target/cloudalbum-server-0.1.0.jar`；证据 `screenshots/face-status/v3x-r6.json`、`data/server-run-v3.out.log`
  - **验收**：AC-FI1（`installEnabled`）、AC-FI2、AC-FM1、AC-FM5、AC-FP1。
  - **验证**：V29 前置、V39、V42、V45。
  - **完成判据**：三接口恢复 200；5173 PID 不变；`web/public/fonts` 仍 11 分片；R6 5 步留痕完整。

**阶段检查点 CP-P20b**
- [ ] **CP-P20b【新代码已加载 / 锚点决定生效 / 服务已恢复】**
  1. `installEnabled` 与 T107 决定一致（true 则按钮后续可见；false 则仅脚本 hint）；
  2. 5 端点状态码符合契约（202/200/400/403/404/409/503 按场景）；
  3. 重启台账 R6 行完整（旧/新 PID、参数、时间窗、恢复结果、5173 PID）；
  4. `git status --short` 无 `web/**`、`data/models/face` 未被意外写入。

---

## 6. P18 前端面板操作矩阵与进度（T110~T117，HMR）

**阶段目标**：在"组件与工具包"tab 内实现 5 类操作、安装确认、阶段化进度、失败分类、取消与高亮；**不改四态枚举与条目数**。前置：T109 已加载新后端。

- [ ] **T110 【必改｜M】前端类型与 API（严格类型，禁止 `any`）**
  - **目标**：`types.ts` 追加 `FaceFailureCategory`（11 值）、`FaceInstallStage`（5 值）、`FaceInstallFileResult`、`FaceReloadResult`、`FaceInstallFile`、`FaceInstallView`（design §2.3.2 第 5 条逐字段一致）；`SystemComponentItem.detail` 保持 `Record<string, number|boolean|string>`；`face.ts` 的 `ModelStatus` 追加 7 可选字段，新增 `install(reinstall?)`、`reinstall()`（=`install(true)`）、`installStatus(taskId)`、`cancelInstall(taskId)`、`reloadEngine()`、`verifyLocal()`，全部 `silent: true`。
  - **文件**：`web/src/api/types.ts`、`web/src/api/modules/face.ts:26-66`
  - **验收**：AC-FI2、AC-FI11、AC-FM1；判据：`vue-tsc --noEmit` 通过、无 `any`。
  - **验证**：V29、V31、V39。

- [ ] **T111 【必改｜M】组件行 `data-component-id` + `face.model` 操作区可见性矩阵**
  - **目标**：组件行追加 `data-component-id`（**仅组件行**，`v-for` 结构不变）；`face.model` 行追加 `class="component-actions"`，按 4 态 × 5 操作矩阵渲染：`MISSING` → 安装/修复（主）+ 重载 + 校验 + 重新检测；`DEGRADED(ENGINE_FAILED)` → 修复 + 重载（主）+ 校验；`DEGRADED(DISABLED)` → 仅重新检测 + 校验 + 展示 `app.ai.face.enabled` 与"重启生效"；`NORMAL` → 重装 + 重载 + 校验；`UNKNOWN` → **仅**重新检测；安装中 → 全部禁用 + 阶段/进度 + 取消；重载中 → 除重新检测外禁用 + "重载中…"；`installEnabled=false` → **不渲染**安装/重装；`data-action` 严格为 `install-face-model`/`reinstall-face-model`/`reload-face-engine`/`verify-face-model`/`recheck-components`；四态 `statusMeta` 与 `data-status` **不变**。
  - **文件**：`web/src/views/settings/SystemComponentsPanel.vue`（组件行 `:63-68`、toolchain 行 `:80-88`、`load()` `:34-46`）
  - **验收**：AC-FI1、AC-FI10、AC-FM1、AC-FM5、AC-FM9、AC-FX2。
  - **验证**：V47（DOM）、V44（无开关/无重启按钮）。

- [ ] **T112 【必改｜M】安装确认与重装二次确认（未确认零请求）**
  - **目标**：首次安装/重装弹 `ElMessageBox.confirm`，文案含"约 13 MB"、"需要联网"、"YuNet 为 MIT；buffalo_sc 权重限非商业研究用途，不得再分发"；确认结果写 `sessionStorage`（`face-install-consent=1`），刷新不重复确认；**未确认时点击不发请求**（在点击处理器内校验，**不依赖** `disabled`，便于自动化构造）；`NORMAL` 重装**必须**二次确认：取消 → 0 请求，确认 → 新 `taskId`。
  - **文件**：`SystemComponentsPanel.vue`（操作区与提交前校验）、`face.ts`
  - **验收**：AC-FI3、AC-FI10。
  - **验证**：V32。

- [ ] **T113 【必改｜L】安装进度轮询（1 s / ≤11 min）+ 阶段 + 失败 + 取消**
  - **目标**：提交后 `installPhase=submitting`；1 s 轮询 `installStatus(taskId)`，上限 11 min；终态（`SUCCEEDED/FAILED/CANCELLED`）即停；`onBeforeUnmount` 强制停；`progress != null` 显示百分比，否则显示"已下载 X MB"（**不伪造百分比**）；`stage` 文案 `DOWNLOAD→下载中`/`VERIFY→校验中`/`WRITE→写入中`/`RELOAD→重载中`/`DONE→已完成`；DOM 契约 `[data-face-install-progress]`（`data-stage`/`data-progress`）、`[data-face-install-result]`（`data-category`/`data-task-id`）；结束自动 `load()` **一次**；失败展示分类 + 中文文案 + "重试"（重新提交）；取消按钮调用 `cancelInstall`。
  - **文件**：`SystemComponentsPanel.vue`（新增 `installView`/`installPhase`/轮询/清理）
  - **验收**：AC-FI11、AC-FI15、AC-FI16、AC-FM9（结束后自检一致）。
  - **验证**：V29、V36、V37。

- [ ] **T114 【必改｜M】重载交互（202 → 轮询 `/ai/models` → 三态结果）**
  - **目标**：点击 → `reloadEngine()` → 202 后置 `reloading=true` + 按钮 loading；启动 `/ai/models` 1 s 轮询（≤35 s）；结束条件 `engineState !== 'RELOADING' && lastReloadResult` 有值（或超时）；展示：`SUCCEEDED` → "重载成功（耗时 X ms）"；`FAILED && available` → "重载失败，仍在使用旧模型（分类）" + 重试/重启后端；`FAILED && !available` → "重载失败（分类）" + 重试/安装/重启后端；完成后 `load()` 一次；**禁止**把 202 当成功。
  - **文件**：`SystemComponentsPanel.vue`
  - **验收**：AC-FM1、AC-FM2、AC-FM7、AC-FI14。
  - **验证**：V39、V40。

- [ ] **T115 【必改｜S】离线校验按钮与结果展示**
  - **目标**：`verify-face-model` → `verifyLocal()`（同步）；展示 `verdict` 与两文件 `result/bytes`；`NOT_INSTALLED` 用友好提示（非错误弹窗）；`DEGRADED` 展示分类并给"重新安装"入口；≤5 s 内 loading 复位；**前端不直连来源**（Network 仅同源 `/api/v1`）。
  - **文件**：`SystemComponentsPanel.vue`
  - **验收**：AC-FI12（兜底）、AC-FP7。
  - **验证**：V30。

- [ ] **T116 【必改｜S】失败分类文案表 + 禁止"假成功"表述**
  - **目标**：新增前端常量 `FACE_FAILURE_TEXT`（11 类中文 + 是否可重试，**只允许追加**）；`data-category` 使用枚举名；失败文案必须命中分类关键词，**不得**出现"NORMAL/可用"字样；"下载完成"不得表述为"安装完成"。
  - **文件**：`web/src/views/settings/faceFailure.ts`（新增）或 `SystemComponentsPanel.vue` 内常量
  - **验收**：AC-FI11、AC-FI14、AC-FI16、AC-FI12（成功表述）。
  - **验证**：V33、V36。

- [ ] **T117 【必改｜S】`?focus=face.model` 高亮滚动（2.5 s 自动移除）**
  - **目标**：`onMounted` 与 `watch(() => route.query.focus)`：`focus === 'face.model'` → `nextTick` 后 `querySelector('[data-component-id="face.model"]')?.scrollIntoView({block:'center'})` → 加 `.is-highlight`，2.5 s 后移除；元素缺失时静默（不抛错）；**不得**改变组件条目数量。
  - **文件**：`SystemComponentsPanel.vue`
  - **验收**：AC-FL2（落点与高亮）。
  - **验证**：V47。

**阶段检查点 CP-P18**
- [ ] **CP-P18【构建 / 操作矩阵 / 确认 / 轮询 / 服务保护】**
  1. `npm --prefix web run build`（含 `vue-tsc --noEmit`）通过，无 `any`、无新增 UI 依赖；
  2. 4 态 × 5 操作矩阵 DOM 断言（含 `UNKNOWN` 仅重新检测、`DISABLED` 无安装/重载、`installEnabled=false` 无安装按钮）；
  3. 确认对话框含"约 13 MB"与"非商业研究"；未确认点击 → Network 提交计数 0；重装取消 → 0 请求；
  4. 进度轮询 1 s、终态即停、`onBeforeUnmount` 停；`progress=null` 时不显示百分比；
  5. 5173 PID 未变（HMR 生效）、`web/public/fonts` 未被触碰。

---

## 7. P19 人物页联动（T118~T122，HMR）

**阶段目标**：打通"人物页原因 → 系统设置组件 tab → `face.model` 高亮"，并保证既有原因区 DOM 契约零回归。

- [ ] **T118 【必改｜M】`PeopleActionReason` 追加 `#actions` 插槽（不破 `.face-reason` 契约）**
  - **目标**：在 `el-alert` **默认插槽末尾**（`face-reason-hint` 之后）新增 `<slot name="actions" />`；新增可选 prop `actionsVisible`（默认 `false`）；**不改** `class="face-reason"`、`:data-reason`、`title`、`summary`、`hint` 文本；`.face-reason` 元素数量仍为 1。
  - **文件**：`web/src/views/people/PeopleActionReason.vue:13-25`
  - **验收**：AC-FL1、AC-FL4。
  - **验证**：V47、V48（V1/V2/V3/V6/V7 断言零修改）。

- [ ] **T119 【必改｜S】`PeopleView`：跳转按钮（仅 ADMIN/OWNER）+ EDITOR 替代文案**
  - **目标**：`canManageSystem = auth.isAdmin`；`showSettingsLink = canManageSystem && ['MODEL_MISSING','MODEL_CORRUPTED','ENGINE_FAILED'].includes(primaryReason)`；`goSettings()` → `router.push({ name:'system-settings', query:{ tab:'components', focus:'face.model' } })`；OWNER/ADMIN 渲染按钮 `data-action="goto-face-settings"`（文案"前往系统设置"）；`auth.isEditor && !auth.isAdmin` → 渲染纯文本"请联系管理员在系统设置中安装/重载模型"（**无按钮**）；VIEWER/GUEST 不渲染；其余原因（`DISABLED/API_MISSING/FORBIDDEN/NO_LIBRARY/BACKEND_UNREACHABLE/SERVER_ERROR`）**不渲染**。
  - **文件**：`web/src/views/people/PeopleView.vue`（`primaryReason` `:43-50`、原因区 `:340-347`、`auth` 引入）
  - **验收**：AC-FL1、AC-FL3；判据：EDITOR 无按钮且含"联系管理员"。
  - **验证**：V47。

- [ ] **T120 【必改｜S】`SystemSettingsView` 支持 `?tab=`（白名单，不重复加载）**
  - **目标**：`activeTab` 初始值 = `normalizeTab(route.query.tab)`，白名单为**实测 tab 名** `overview/tasks/config/audit/components/backup`，非法值回落 `overview`；`watch(() => route.query.tab)` **仅在值变化且合法**时赋值；**不在** `onTabChange` 中加载 `components`（由面板 `onMounted` 负责，保持 V20"进入 1 次"计数）；`components` tab 保持 `lazy`；既有 5 个 tab 位置与 `auth.isOwner` 条件不变。
  - **文件**：`web/src/views/settings/SystemSettingsView.vue:18`、`:224-228`、`:256`、`:367-369`
  - **验收**：AC-FL2、AC-FX2（既有 tab 不回归）。
  - **验证**：V47、V20（Network 计数）。

- [ ] **T121 【必改｜S】`reasonPriority.ts` 文案：`ENGINE_FAILED` 双动作 + 缺失/损坏追加安装指引**
  - **目标**：`ENGINE_FAILED.hint` → "可在系统设置中重新加载引擎；仍失败请重启后端"（**同时含"重载"语义与"重启后端"**）；`MODEL_MISSING`/`MODEL_CORRUPTED.hint` 追加"或在系统设置的组件与工具包中安装"，**保留** `pwsh scripts/fetch-face-models.ps1`、`<数据根>/models/face` 与既有分类关键词；`REASON_PRIORITY` 数组顺序**不变**（只允许追加）。
  - **文件**：`web/src/views/people/reasonPriority.ts:35-90`
  - **验收**：AC-FL4、AC-FL5、AC-FX1。
  - **验证**：V47、V48。

- [ ] **T122 【必改｜XS】409 文案追加"或在系统设置重载引擎"（保留"重启后端"）**
  - **目标**：`indexFaces`/`recognizePeople` 的 409 分支提示追加"或在系统设置重载引擎后再试"，**保留**"重启后端"与既有"模型不可用/暂无可聚类人脸"关键词；**不得**解析后端原始 `message`。
  - **文件**：`web/src/views/people/PeopleView.vue:144`、`:238`
  - **验收**：AC-FL5、AC-FM9。
  - **验证**：V47。

**阶段检查点 CP-P19**
- [ ] **CP-P19【构建 / 原因区契约零回归 / 联动落点 / 服务保护】**
  1. `npm --prefix web run build` 通过；
  2. **原样复跑** `scripts/verify/v-face-status.mjs`、`v-face-unavailable.mjs`、`v-system-components.mjs`，断言**零修改**且 V1/V2/V3/V4/V6/V7 通过；
  3. V47：URL 含 `tab=components&focus=face.model`、组件 tab 激活、`[data-component-id="face.model"]` 在视口内且 `.is-highlight`；EDITOR 无按钮 + "联系管理员"；
  4. `.face-reason` 数量恒为 1、`data-reason` 取值不变、`ENGINE_FAILED` 同时含"重载"与"重启后端"、`MODEL_MISSING` 含 `fetch-face-models`；
  5. 5173 PID 未变、`web/public/fonts` 11 分片。

---

## 8. P20-c 离线兜底与脚本口径（T123~T124）

- [ ] **T123 【必改｜S｜待用户确认】离线 / FromJar 兜底路径（不新增客户端来源）**
  - **目标**：当 T107 外网不可得时：①检查 `data/models/face` 是否已有合法文件、`data/tmp/face-offline/` 是否有运维提供的离线包；②对离线包计算 sha256 作为锚点候选（写入 yml 前仍须"先实测"）；③若需 `file://` 或本地 HTTP 来源：**必须先获用户确认**（会扩展来源形态白名单）；未确认前**只允许**"脚本放置 + 离线校验 + 重载"路径，**不得**新增 `file://` 协议支持；④在 `verification-v3` 明确写"未执行真实在线下载"。
  - **文件**：`data/tmp/face-offline/**`（构造目录）、`FaceModelSourceCatalog.java`（仅确认后才改来源形态）
  - **验收**：AC-FI12（兜底）、AC-FX6（可复原）、AC-FI4（客户端仍不可指定来源）。
  - **验证**：V30。
  - **备注**：本任务为 design Q9 的落地；`file://` 属新决策（附录 D D-V3-4）。

- [ ] **T124 【建议｜S】`fetch-face-models.ps1/.sh` 追加锚点与成员校验（口径与服务端一致）**
  - **目标**：两脚本追加"压缩包锚点 + 成员锚点 + 单文件锚点"校验，失败非 0 退出并输出分类名；与服务端 `FaceModelFileVerifier` **同口令径**（大小阈值、首字节、sha256）；**不改**默认目录（`data/models/face` / `APP_DATA_DIR`）、**不改**为客户端可配 URL；两脚本同一次提交、输出字段名一致。
  - **文件**：`scripts/fetch-face-models.ps1:38-72`、`scripts/fetch-face-models.sh`
  - **验收**：AC-FX5（脚本模式保留）、AC-FP7、AC-FI6（口径一致）。
  - **验证**：V48（脚本 dry-run / 输出一致性）。

**阶段检查点 CP-P20c**
- [ ] **CP-P20c【兜底可走通 / 脚本一致 / 目录合规】**
  1. 锚点决定与配置一致（实测值 或 `installEnabled=false` + `blocked` 记录）；
  2. 离线路径：`verify → reload → available=true`（无外网）；证据注明"未执行真实下载"；
  3. 脚本 dry-run 输出分类字段且不触发网络下载；
  4. `web/**` 无新增、`web/public/fonts` 未动、5173 PID 不变。

---

## 9. P21 测试（T125~T130）

**阶段目标**：把负向分类、并发契约、幂等与不可重试变成可自动回归的断言。**全程不访问外网、不依赖开发机模型。**

- [ ] **T125 【必改｜L】`OnnxFaceEngineReloadTest`（假 `FaceSessionFactory`）**
  - **目标**：①首次装载成功 → `READY`；②`reload` 成功 → `Sessions` 引用被替换且旧会话 `close` 恰好 1 次；③工厂抛异常 → 旧会话 **close 计数 0**、`available()=true`、`lastReloadResult=FAILED`；④工厂阻塞超阈值 → 迟到会话被关闭、状态 `FAILED` + `TIMEOUT`；⑤8 线程 `detect()` 与 `reload()` 交替（≥1 万次）→ 无 `NullPointerException`、无死锁。
  - **文件**：`server/src/test/java/com/cloudalbum/ai/face/OnnxFaceEngineReloadTest.java`（新增）
  - **验收**：AC-FM2、AC-FM7。
  - **验证**：V41（**E2E 无法覆盖，只能由此单测覆盖并如实标注**）。

- [ ] **T126 【必改｜L】`FaceModelInstallTest`（JDK `HttpServer` 负向矩阵）**
  - **目标**：构造 `/html`（`text/html` + 首字节 `<`）、`/short`（300 B）、`/bad-hash`（>1 KB 随机）、`/ok`、`/slow`、`/hang`；断言分类 `HTML_RESPONSE`/`SIZE_INVALID`/`CHECKSUM_MISMATCH`/`TIMEOUT`；断言失败/取消后**无 `.part`/`.downloading`**、目标目录哈希不变；断言已有合法文件 → `SKIPPED` 且 **mtime 不变**；断言部分安装（`files[0]=INSTALLED`、`files[1]=FAILED`、`face.model≠NORMAL`）；断言不可重试任务 `attempt=1`；使用 `@TempDir` + `@TestPropertySource(properties="app.ai.face.install.allow-http-loopback=true")`；**不得**真实访问外网。
  - **文件**：`server/src/test/java/com/cloudalbum/ai/face/install/FaceModelInstallTest.java`（新增）
  - **验收**：AC-FI5、AC-FI6、AC-FI7、AC-FI8、AC-FI15、AC-FI16。
  - **验证**：V33、V35、V36、V37、V38。

- [ ] **T127 【必改｜M】`FaceOperationGuardTest`（互斥矩阵 + 并发）**
  - **目标**：`INSTALLING` 下 `tryBeginReload=false`；`RELOADING` 下 `tryBeginInstall=false`；`assertIndexAllowed` 抛 `BizException(SYS_003)`；`end()` 后恢复 `NONE` 且可再次获取；50 线程并发 `tryBeginInstall` **仅 1 成功**。
  - **文件**：`server/src/test/java/com/cloudalbum/ai/face/FaceOperationGuardTest.java`（新增）
  - **验收**：AC-FM3、AC-FM4。
  - **验证**：V43。

- [ ] **T128 【必改｜M】`FaceModelInstallApiTest`（权限 / 400 / existing / 契约）**
  - **目标**：OWNER → 202 + `existing` 语义（第二次同 `taskId`）；EDITOR/VIEWER → 5 端点全部 403 `CA-COM-004`；请求带 `url`/`mirror` → 400 `CA-COM-002` 且 `GET /tasks` 无新增；`NORMAL` 未确认重装 → 400；`install/{taskId}` 未命中 → 404 `CA-COM-005`；`/ai/models` 追加 7 字段存在且既有 8 字段名/类型不变。
  - **文件**：`server/src/test/java/com/cloudalbum/ai/face/install/FaceModelInstallApiTest.java`（新增）
  - **验收**：AC-FI4、AC-FI9、AC-FI10、AC-FP1、AC-FX2。
  - **验证**：V34、V45。

- [ ] **T129 【必改｜M】幂等键 / 不可重试专项（RV13 / RV14 回归锚）**
  - **目标**：①终态任务后再次 `install` → **新 `taskId`**（不得返回旧 `FAILED`）；②同键并发 `submit` 由唯一索引兜底，**不得 500**；③`NonRetryableTaskException` 任务 `attempt=1` 且不进入 `RESUMABLE`；④`POST /tasks/{id}:retry` 仍可用，重试时已合法文件 `SKIPPED`。
  - **文件**：`server/src/test/java/com/cloudalbum/ai/face/install/FaceModelInstallIdempotencyTest.java`（新增）
  - **验收**：AC-FI9、AC-FI10、AC-FI15。
  - **验证**：V31、V32。

- [ ] **T130 【必改｜M】`mock-face-source.mjs`（零依赖 mock 来源，固定端口 18765）**
  - **目标**：Node 内置 `http`；端点 `/html`、`/short`（300 B）、`/bad-hash`（>1 KB）、`/ok`（长度可配）、`/slow`（每 200 ms 写 64 KB，持续 60 s）、`/hang`（不写响应体）；`--port`（默认 18765）与优雅关闭；启动写 PID 到 `data/tmp/mock-face-source.pid`；**不写 `web/**`**。
  - **文件**：`scripts/verify/mock-face-source.mjs`（新增）
  - **验收**：AC-FI5、AC-FI6、AC-FI7、AC-FI15。
  - **验证**：V33、V36、V37、V38。

**阶段检查点 CP-P21**
- [ ] **CP-P21【单测全绿 / 用例数不减 / 无外网依赖 / 服务保护】**
  1. `server\mvnw.cmd -f server\pom.xml test` 全绿，用例数 **≥ 61 + 新增数**（记录具体数字）；
  2. 5 个新测试类均被执行（surefire 报告可见）；
  3. `TreeAssetApiTest` **未修改**即通过；
  4. 测试无外网访问（`allow-http-loopback` + 本地 `HttpServer`/mock）；
  5. 5173/8080 PID 未变（本阶段不重启）。

---

## 10. P22 验证与文档（T131~T138）

**阶段目标**：按 R6→R7→R8 采集 V29~V48，证据归档 `v3x-*`，收口 `verification-v3.md`。**服务保护优先**。

- [ ] **T131 【必改｜L】R6 复核 + V29 / V31 / V32 / V39 / V42 / V45 / V46**
  - **目标**：复用 T109 的 R6 PID；若 P18~P21 期间后端有改动 → 重新打包并追加一次重启（记 **R6'**）。逐项采集：
    - **V29**：任务 `SUCCEEDED`、两文件 `INSTALLED`、`reloadResult=SUCCEEDED`、提交到 `available=true` ≤30 s、`face.model=NORMAL`、**PID 不变**、`durationMs` 有值；
    - **V31**：连点两次 → `existing=true` 同 `taskId`、`GET /tasks?type=FACE_MODEL_INSTALL` 活动任务数 = 1；
    - **V32**：重装取消 → **0 请求**；确认 → 新 `taskId`；两文件 `SKIPPED` 且 `mtime`/`sha256` 前后一致；
    - **V39**：202 → `engineState=READY` + `lastReloadResult=SUCCEEDED` + `lastReloadElapsedMs>0` + `lastAttemptAt/lastSucceededAt` 有值 + PID 不变；
    - **V42**：无模型 reload → 409 `CA-COM-006` + 文案含"请先安装" + `engineState=NOT_ATTEMPTED`；
    - **V45**：EDITOR/VIEWER 5 端点 403 `CA-COM-004` 且任务数无新增；配置页无 `app.ai.face.install`；`PUT /configs` → 422 `CA-SYS-004`；
    - **V46**：审计可查到 `FACE_MODEL_INSTALL_SUBMIT`/`FACE_MODEL_INSTALL_RESULT`/`FACE_ENGINE_RELOAD`；`detail` 正则零命中（`https?://[^\s"]+\?`、盘符、`\Users\`、`/home/`、`token`、`Authorization`、`configJson`）。
  - **文件/证据**：`screenshots/face-status/v3x-install-success.png`、`v3x-install.json`、`v3x-dup-click.json`、`v3x-reinstall.png/json`、`v3x-reload-ok.png/json`、`v3x-reload-nomodel.json`、`v3x-audit.json`、`v3x-mask-scan.txt`
  - **验收**：AC-FI2/FI9/FI10/FI11/FI12/FI13、AC-FM1/FM2/FM5/FM6、AC-FP1/FP2/FI3/FI4/FI5。
  - **验证**：V29、V31、V32、V39、V42、V45、V46。
  - **备注**：**V29 若外网不可达 → 标 `blocked`**，用 V30 作替代路径，**不得**把"手工放置 + 校验 + 重载"写成"在线安装通过"。

- [ ] **T132 【必改｜L】R7：mock + 坏模型目录 → V33 / V35 / V36 / V37 / V38 / V40 / V43**
  - **目标**：启动 `node scripts/verify/mock-face-source.mjs`（记录 PID）→ 执行 R7 重启：`--app.ai.face.install.allow-http-loopback=true`、`--app.ai.face.install.sources.official.detect.url=http://127.0.0.1:18765/{html|short|bad-hash}`、`--app.ai.face.install.read-timeout-ms=3000`、`--app.ai.face.model-dir=./data/tmp/face-bad`（**两文件都放 >1 KB 随机字节**才能进入加载分支）；逐项采集：
    - **V33**：三次任务分别 `FAILED` 且分类 `HTML_RESPONSE`/`SIZE_INVALID`/`CHECKSUM_MISMATCH`；目标目录**零新增**、无 `.part`；`face.model` 状态不变；
    - **V35**：失败后目录文件集合/哈希与安装前一致；成功后无临时文件；`.part` 与 target 同目录；
    - **V36**：`detect` 200 合法内容 + `embed` 500 → 任务 `FAILED`、`files[0]=INSTALLED`、`files[1]=FAILED`、`face.model≠NORMAL`、`yunet.onnx` 保留且不重复下载；
    - **V37**：`/slow` 提交后 3 s 点取消 → ≤5 s `CANCELLED` + `cancelled=true` + 目录不变 + 无临时文件；
    - **V38**：`/hang` + `read-timeout-ms=3000` → `TIMEOUT`、不落盘、无临时文件；
    - **V40**：`--app.ai.face.model-dir=./data/tmp/face-bad`（两文件 >1 KB 随机）→ `engineState=FAILED`、`failureCategory=模型文件格式不合法`、`lastReloadResult=FAILED`、`lastReloadCategory=LOAD_FAILED`、指引含"重试重载"与"重启后端"；
    - **V43**：`/slow` 安装中：①再点安装 `existing=true` 同 taskId；②点重载 409 `CA-SYS-003`；③`POST /ai:face-index` 409 `CA-SYS-003` 且**不新增索引任务**；
    - 结束后关闭 mock 服务并记录。
  - **文件/证据**：`data/tmp/face-bad/**`、`v3x-reject-matrix.json`、`v3x-atomic.json`、`v3x-partial.json`、`v3x-cancel.json`、`v3x-timeout.json`、`v3x-reload-fail.json`、`v3x-mutex.json`
  - **验收**：AC-FI5/FI6/FI7/FI8/FI15/FI16、AC-FM3/FM4。
  - **验证**：V33、V35、V36、V37、V38、V40、V43。
  - **备注**：锚点必须用 T107 实测值；若分类走成 `CHECKSUM_MISMATCH` 而非目标分类 → 该子项**未通过**并重跑；**禁止**在真实模型目录构造坏文件。

- [ ] **T133 【必改｜M】V30：离线校验 + 重载替代路径**
  - **目标**：外网不可达时：把两个合法文件放入 `data/models/face`（或恢复清理后的基线）→ 面板"离线校验"→"重新加载引擎"；断言 `verdict=OK`、`engineState=READY`、`available=true`；证据显式标注"未执行真实下载"，V29 记 `blocked`。
  - **文件/证据**：`data/models/face/**`、`v3x-verify-local.json`、`v3x-reload.json`
  - **验收**：AC-FI12（兜底口径）。
  - **验证**：V30。
  - **备注**：构造后按 AC-FX6 记录"移走-移回可复原 `MISSING`"。

- [ ] **T134 【必改｜L】V44（禁止项）+ V47（联动与原因区契约）**
  - **目标**：
    - **V44**：①全仓检索 `restart`/`shutdown` 管理端点（应为 0，仅允许文档提及"人工重启"）；②面板 DOM 扫描无启停开关/重启按钮；③可选 R9：`--app.ai.face.enabled=false` 一次重启 → `DISABLED` 时显示 `app.ai.face.enabled` 与"重启生效"，无启停控件；
    - **V47**：①OWNER 在模型缺失下点"前往系统设置" → URL 含 `tab=components&focus=face.model`、组件 tab 激活、`[data-component-id="face.model"]` 在视口内且 `.is-highlight`；②EDITOR 登录 `/people` → 无按钮 + 文本含"联系管理员"；③依次构造 `MODEL_MISSING`/`MODEL_CORRUPTED`/`ENGINE_FAILED` → `.face-reason` 恒为 1、`data-reason` 取之不变、`ENGINE_FAILED` 含"重载"+"重启后端"、`MODEL_MISSING` 含 `fetch-face-models`。
  - **文件/证据**：`v3x-forbidden.json`、`v3x-jump.png`、`v3x-editor-reason.png`、`v3x-dom-contract.json`
  - **验收**：AC-FM8、AC-FM9、AC-FL1、AC-FL2、AC-FL3、AC-FL4、AC-FL5。
  - **验证**：V44、V47。
  - **备注**：V44 ③（R9）若批次预算不足 → 标 `skipped` 并注明原因；**不得**为构造而改产品代码。

- [ ] **T135 【必改｜L】R8 恢复 + V48（不回归 / 目录合规 / 构建 / 依赖）**
  - **目标**：①执行 R8（默认参数重启，记录旧/新 PID），复核 `/ai/models`、`/map/packs`、`/system/components` 三接口；②**V48**：原样复跑 `v-face-status.mjs`、`v-face-unavailable.mjs`、`v-system-components.mjs`（断言**零修改**）→ V1/V2/V3/V4/V6/V7 通过；7 组件 + 5 工具包（4 组）、四态未扩展；③`git status --short` + 目录清单：`web/**` 无新增、`web/public/fonts` 仍 11 分片、5173 PID 不变、模型文件只在 `data/models/face`；④`mvnw test` + `npm run build` 全绿、用例数不减；⑤`server/pom.xml`、`web/package.json` 运行时依赖 diff 为空。
  - **文件/证据**：`v3x-regression.json`、`v3x-paths.json`、`v3x-build.txt`、`v3x-deps.txt`
  - **验收**：AC-FX1~FX7、AC-FP7。
  - **验证**：V48。
  - **备注**：**未完成 R8 恢复前不得声明"已验证"**。

- [ ] **T136 【建议｜L】`scripts/verify/v3-face-install.mjs`（页面级自动化）**
  - **目标**：零依赖 CDP：①登录 → 进入 `/settings/system?tab=components&focus=face.model`；②断言 5 类操作的 `data-action` 与可见性矩阵（按 4 态构造）；③断言确认对话框关键词与"未确认 0 请求"（Network 计数）；④提交后断言 1 s 轮询的 `data-stage`/`data-progress` 与终态 `data-face-install-result`；⑤断言"前往系统设置"跳转 URL 与 `.is-highlight`；⑥证据 `v3x-*`，不含凭据/完整 URL。
  - **文件**：`scripts/verify/v3-face-install.mjs`（新增）、`scripts/verify/README.md`（用法追加）
  - **验收**：AC-FI1、AC-FI3、AC-FI11、AC-FL1、AC-FL2。
  - **验证**：V29、V32、V47。
  - **备注**：不引入 Playwright；退出码 `0/1/3` 语义与既有脚本一致。

- [ ] **T137 【必改｜M】新建 `verification-v3.md`（逐项结论收口）**
  - **目标**：新建 `docs/features/face-cluster-and-system-status/verification-v3.md`：①环境基线（8080 命令行/PID、5173 PID、模型目录状态、锚点决定）；②R6/R6'/R7/R8（+R9 可选）重启台账（旧/新 PID、参数、时间窗、恢复结果、5173 PID）；③V29~V48 **逐项**结论（通过/未通过/blocked + 原因 + 证据文件 + 执行时间 + 被测 PID）；④D1~D12 与 D-V3-1~4 落地状态；⑤未通过项 + 跟进措施；⑥证据索引（`v3x-*`）。**禁止**把 blocked 写成通过、**禁止**写入绝对路径/用户名/凭据/完整 URL。
  - **文件**：`docs/features/face-cluster-and-system-status/verification-v3.md`（新增）
  - **验收**：AC-FX7、AC-FX3。
  - **验证**：V29~V48 索引表。

- [ ] **T138 【建议｜S】文档更新（部署运维 / 架构 / 验证脚本说明）**
  - **目标**：①`doc/16-部署与运维手册.md`：新增"人脸模型受控安装（约 13 MB / 许可限制 / 锚点配置 / 目录口径）""重载与失败分类""离线校验与脚本兜底""回滚（接口/开关/页面/文件/引擎）"；②`doc/07-技术架构设计.md`：补"安装域组件职责""Sessions 快照 + 读写锁 + guard 互斥""FaceFailure 与 4 类中文映射"；③`scripts/verify/README.md`：新脚本用法、env 变量、证据路径、退出码；④同步脚本帮助文本的锚点校验口径。文档不得出现含用户名的绝对路径与完整 URL。
  - **文件**：`doc/16-部署与运维手册.md`、`doc/07-技术架构设计.md`、`scripts/verify/README.md`
  - **验收**：AC-FX7、AC-FP4。
  - **验证**：V48（文档检索）。
  - **备注**：不改 `doc/14` 等历史文档。

**阶段检查点 CP-P22（最终）**
- [ ] **CP-P22【全项有结论 / 服务恢复 / 证据合规 / 构建全绿】**
  1. V29~V48 每项有结论，无空白；`blocked` 均写明原因与替代验证（如 V30）；
  2. `screenshots/face-status/v3x-*` ≥15 个证据文件，正则扫描零命中；
  3. 8080 处于 R8 后的默认参数运行态（PID 记录完整）；5173 PID 全程未变；`web/public/fonts` 仍 11 分片；`web/**` 无新增；
  4. `mvnw test` 全绿且用例数不减、`npm run build`（含 `vue-tsc`）通过、运行时依赖无新增；
  5. `verification-v3.md` 已落盘并索引 V29~V48；D1~D12 与 D-V3-1~4 的落地状态已列明。

---

## 附录 A：AC → 任务覆盖矩阵

| AC | 覆盖任务 |
| --- | --- |
| AC-FI1 | T80（数据源）、T104（installEnabled）、T109（实测）、T111（按钮矩阵）、T136 |
| AC-FI2 | T77、T85、T86、T96、T110、T131 |
| AC-FI3 | T112、T136 |
| AC-FI4 | T79、T80、T97、T106、T128、T131 |
| AC-FI5 | T81、T82、T126、T132 |
| AC-FI6 | T80、T81、T107、T108、T126、T132 |
| AC-FI7 | T81、T126、T132 |
| AC-FI8 | T81、T85、T126、T132 |
| AC-FI9 | T83、T84、T86、T128、T129、T131 |
| AC-FI10 | T84、T86、T112、T128、T131 |
| AC-FI11 | T82、T83、T98、T113、T116、T131、T136 |
| AC-FI12 | T85、T95、T101、T115、T131、T133 |
| AC-FI13 | T90、T93、T131 |
| AC-FI14 | T88、T93、T114、T116、T132 |
| AC-FI15 | T78、T82、T85、T99、T113、T126、T129、T132 |
| AC-FI16 | T85、T98、T113、T116、T126、T131、T132 |
| AC-FM1 | T91、T96、T100、T110、T114、T131 |
| AC-FM2 | T88、T89、T90、T91、T95、T114、T125、T131 |
| AC-FM3 | T92、T93、T100、T127、T131、T132 |
| AC-FM4 | T92、T94、T127、T132 |
| AC-FM5 | T100、T109、T111、T131 |
| AC-FM6 | T88、T95、T104、T131 |
| AC-FM7 | T90、T114、T125 |
| AC-FM8 | T96、T134 |
| AC-FM9 | T104、T111、T113、T122、T134 |
| AC-FP1 | T96、T128、T131 |
| AC-FP2 | T102、T131 |
| AC-FP3 | T102、T131 |
| AC-FP4 | T98、T103、T131、T137 |
| AC-FP5 | T80、T106、T108、T131 |
| AC-FP6 | T102 |
| AC-FP7 | T85、T101、T115、T124、T135 |
| AC-FL1 | T118、T119、T134、T136 |
| AC-FL2 | T117、T120、T134、T136 |
| AC-FL3 | T119、T134 |
| AC-FL4 | T118、T121、T134、T135 |
| AC-FL5 | T121、T122、T134 |
| AC-FX1 | T121、T135 |
| AC-FX2 | T95、T105、T111、T120、T128、T135 |
| AC-FX3 | T109、T132、T135、T137 |
| AC-FX4 | T87、T135 |
| AC-FX5 | T79、T87、T107、T124、T135 |
| AC-FX6 | T123、T133、T135 |
| AC-FX7 | T107、T137、T138 |

## 附录 B：V29~V48 → 任务与重启需求

| V | 主题 | 任务 | 重启 | 关键证据 |
| --- | --- | --- | --- | --- |
| V29 | 安装成功 + 自动重载 | T131 | 复用 R6 | `v3x-install-success.png`、`v3x-install.json` |
| V30 | 离线替代路径 | T133 | 否 | `v3x-verify-local.json`、`v3x-reload.json` |
| V31 | 重复点击幂等 | T131 | 否 | `v3x-dup-click.json` |
| V32 | 重装确认 + SKIPPED | T131 | 否 | `v3x-reinstall.png/json` |
| V33 | 负向拒绝矩阵 | T132 | **R7** | `v3x-reject-matrix.json` |
| V34 | 客户端不可指定来源 | T128、T131 | 否 | `v3x-url-reject.json` |
| V35 | 原子写与无残留 | T126、T132 | **R7** | `v3x-atomic.json` |
| V36 | 部分安装语义 | T132 | **R7** | `v3x-partial.json` |
| V37 | 取消与清理 | T132 | **R7** | `v3x-cancel.json` |
| V38 | 超时 | T132 | **R7** | `v3x-timeout.json` |
| V39 | 重载成功 | T131 | 复用 R6 | `v3x-reload-ok.png/json` |
| V40 | 重载失败（无旧会话） | T132 | **R7** | `v3x-reload-fail.json` |
| V41 | 重载失败不降级 | T125（单测） | 否 | surefire 报告（E2E 未覆盖，如实标注） |
| V42 | 无模型重载拒绝 | T131 | 复用 R6 | `v3x-reload-nomodel.json` |
| V43 | 动作互斥 + 索引 409 | T127、T132 | **R7** | `v3x-mutex.json` |
| V44 | 禁止项核查 | T134 | 可选 R9 | `v3x-forbidden.json` |
| V45 | 权限与配置边界 | T128、T131 | 复用 R6 | 三角色 JSON + 配置截图 |
| V46 | 审计与脱敏 | T131 | 复用 R6 | `v3x-audit.json`、`v3x-mask-scan.txt` |
| V47 | 联动与原因区契约 | T134、T136 | 否 | `v3x-jump.png`、`v3x-dom-contract.json` |
| V48 | 不回归 + 目录合规 + 构建 | T135 | **R8** | `v3x-regression/paths/build/deps` |

## 附录 C：本清单与 `design-v3.md` 的关键差异

| # | 差异 | 理由 / 影响 |
| --- | --- | --- |
| **C1** | 脱敏"URL 掩码"落在**安装域私有** `SourceIdOnly`（T103），而 design B26 写的是给 `PathMasker` 增加 `maskUrl` | design §2.1.2 依赖约束 4 明确"`ai.face` 不得依赖 `system.diagnostics`"，B26 与之冲突；本清单选择不破坏依赖方向。`PathMasker` 语义零改动。**需用户确认（D-V3-1）** |
| **C2** | R6 提前到 **T109（P20-b）**，即 P18 之前；P22 的 T131 复用并复核 | 前端页面必须连到含新端点的后端；否则 AC-FI1/FI3/FI10 的按钮与提交无法构造。若严格按 P18→P19→P20 顺序，则 P18/P19 的安装类断言只能标 `blocked`。**需用户确认（D-V3-2）** |
| **C3** | 阶段执行顺序为 `P17 → P20-a → P20-b → P18 → P19 → P20-c → P21 → P22` | P20-a（锚点）决定 `installEnabled`，进而决定安装按钮是否存在；P20-c（离线/脚本）不阻塞前端，故后置。阶段编号仍保留用户给定的 P18~P22 语义 |
| **C4** | 新增 `FaceModelInstallIdempotencyTest`（T129） | design 的 T4 未单列"终态后必须新 `taskId`"与"`attempt=1`"两条；这两条直接对应 RV13/RV14（高风险），必须可回归 |
| **C5** | 新增前端常量文件 `web/src/views/settings/faceFailure.ts`（T116） | design §2.4.3 给出 11 类中文文案表，但未指定落点；单文件便于"只允许追加"与断言 |
| **C6** | `VerifyResult.verdict` 增加 `DEGRADED` | design 只举例 `OK/NOT_INSTALLED`；`DEGRADED` 用于"文件存在但校验项不通过"，避免把所有非 OK 都当"未安装"（与 AC-FI16"不得伪装成未安装"一致） |
| **C7** | 跳转按钮新增 `data-action="goto-face-settings"` | design 的 DOM 契约表未列该元素；补上便于 V47/V136 断言，且不影响 `.face-reason` 计数 |
| **C8** | `FaceModelInstallRegistry` 清理明确"读取时惰性清理，禁止 `@Scheduled`" | design 已如此表述；本清单写为硬约束，避免实现引入线程/定时器违反 AC-FX5 |
| **C9** | design **D2**（安装成功 + 重载失败 → `DEGRADED`，旧会话不可保留）作为**已知边界**写入 T93/T132/V40，不作为缺陷 | 该冲突源于 Windows 文件占用；若用户要求"仍可用"，需改 design（旁路目录 + model-dir 切换），工作量显著上升 |
| **C10** | E2E **不**校验"202 = 重载成功" | 与 design RV15 一致：只以 `lastReloadResult` + `engineState` 判定；T114 显式写"禁止把 202 当成功" |

## 附录 D：仍需用户决策项

| 编号 | 决策点 | 本清单默认 | 若改选的影响 |
| --- | --- | --- | --- |
| **D1（design）** | 两个官方来源的 sha256 锚点来源与网络可达性 | 实施阶段实测（T107）；不可得 → `installEnabled=false` + V29/V33 标 `blocked` | 若由用户提供锚点，可跳过 T107 的下载；若长期不可达，在线安装入口实际上不可用，只能走 V30 |
| **D2（design）** | 安装成功 + 重载失败时无法保留旧会话（→ `DEGRADED/ENGINE_FAILED`） | 接受（`T93`/`V40` 记录） | 选"必须仍可用"需引入旁路目录 + 可切换 `model-dir`，改动 `ModelRegistry`（当前 `final`），周期显著增加 |
| **D3（design）** | 离线校验是否加载 ONNX 会话 | 不加载（T101，≤5 s） | 选加载：耗时升至 1–3 s，内存峰值 +13 MB |
| **D9（design）** | 两文件串行下载 + 总 10 min 是否接受 | 接受（T82）；慢网首装可能 `TIMEOUT`（可重试 + 已成功文件 SKIPPED） | 放宽到 15 min 需改 Q5；并行下载需重做进度聚合 |
| **D-V3-1** | 脱敏落点：`SourceIdOnly`（安装域私有） vs `PathMasker.maskUrl` | 前者（C1） | 选后者需放宽"`ai.face` 不得依赖 `system.diagnostics`"约束 |
| **D-V3-2** | R6 是否提前到 P20-b（P18 之前执行） | 提前（C2） | 严格按阶段顺序则 P18/P19 的安装类断言需标 `blocked`，V29/V32 推迟 |
| **D-V3-3** | `?tab=` 白名单取值 | **已核对关闭**：实测 tab 名为 `overview/tasks/config/audit/components/backup`（`SystemSettingsView.vue:257/277/317/339/367/371`），与本清单 T120 一致 | 若后续新增 tab，需同步 `normalizeTab` 白名单，否则新 tab 无法被 query 定位 |
| **D-V3-4** | 离线/FromJar 兜底是否引入 `file://` 或本地 HTTP 来源 | **不引入**（T123 只允许"脚本放置 + 离线校验 + 重载"） | 引入需扩展来源形态白名单（`allow-http-loopback` 之外），并新增启动校验与 V33 子项 |
| **D-V3-5** | 验证账号：V45/V47 需 EDITOR 与 VIEWER 登录态 | 建议创建一次性账号（验证后删除/改密） | 不创建则 V45/V47 的三角色证据缺失，只能标 `blocked` |
| **D-V3-6** | 8080 重启预算：R6（T109）+ R7（T132）+ R8（T135）+ 可选 R9（V44 ③） | 接受 3~4 次，逐次记账 | 压缩到 2 次则 V44 ③ 标 `skipped`，`DISABLED` 分支只能靠单测/代码走查 |