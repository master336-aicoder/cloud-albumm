---
feature_ids: [F-FACE-01, F-SYS-01]
related_features: [F-MAP-01]
topics: [face, ai-model, diagnostics, observability, system-status, toolchain, security, verification]
doc_kind: tasks-v2
created: 2026-11-17
spec: ./spec.md
design: ./design.md
tasks_v1: ./tasks.md
verification_v1: ./verification.md
inherits: ../map-place-labels/spec-v2.md
inherits_design: ../map-place-labels/design-v2.md
inherits_verification: ../map-place-labels/verification-v2.md
---

# F-FACE-01 / F-SYS-01 编码任务清单 v2（增量：偏差修正 + 补测 + 未验证项闭环）

> **性质**：本文件是 `tasks.md`（T01~T51，P1~P7）的**增量分册**，不是替代。`tasks.md` 保留为"首轮实施记录 + AC 覆盖矩阵"；本文件只覆盖 **P8 起** 的新增任务。
> **驱动依据**：`verification.md` §4「未执行项」+ 本轮对当前代码的只读复核（见 §0.4 偏差表）。
> **本文档只做任务规划**，不含业务代码实现；执行阶段由编码 Agent 按 P8 → P14 推进。
> **验收口径**：沿用 F-MAP-01 / `tasks.md` §0.1 的"非假通过"原则，**HTTP 200 不作为可用判据**，**"接口存在"不作为"验证已执行"的判据**。

---

## 0. 执行约定

### 0.1 标记、复杂度与完成定义

| 标记 | 含义 |
| --- | --- |
| **必改** | 当前实现与 `design.md` 存在偏差，或直接决定一条未通过 AC 成立 |
| **建议** | 提升可观测性/可复现性，可不阻塞但强烈建议本轮完成 |
| **可选** | 依赖用户决策或后续迭代 |

复杂度：`XS` ≤0.5h，`S` 0.5–1.5h，`M` 1.5–3h，`L` 3–6h（含自测，不含阶段验收）。

**完成定义（DoD）**：每个任务只有同时满足以下三项才算完成，否则标 `未完成`：
1. 产出的**证据文件**已落盘到 `screenshots/face-status/`（截图 `*.png` 或断言 `*.json`）；
2. 证据中记录了 **执行时间、被测 PID、构造方式**；
3. 结论写入 `verification.md` 对应 V 编号行（通过 / 未通过 / 阻塞 + 原因）。

### 0.2 服务保护硬约束（本条优先级最高，任何任务不得违反）

1. **5173 全程禁止重启、禁止 kill、禁止改 `vite.config.*`**。前端改动由 HMR 生效。
2. **5173 监听目录不得被扰动**：`web/public/fonts/**` 内**禁止**创建/删除/移动任何文件（F-MAP-01 已实测 Vite 监听触发 `EBUSY` 崩溃）。字形四态构造必须走 `app.system.glyph-dir` 指向临时目录（见 T56/T68）。
3. **8080 允许重启**，但每次必须依次完成 5 步并留痕：
   1. **记录旧 PID + 完整命令行**；
   2. **只停 8080 的 java 进程**（按 PID，禁止 `Stop-Process -Name java`）；
   3. 用**同一条命令行**（或已声明的构造参数）重启，cwd = 仓库根；
   4. 采集证据；
   5. **恢复**并复核 `GET /api/v1/ai/models`、`GET /api/v1/map/packs`、`GET /api/v1/system/components` 三者正常，记录新 PID。
4. **改后端代码后必须先重新打包再重启**：当前 8080 运行的是 `java -jar server/target/cloudalbum-server-0.1.0.jar`，**不是** `spring-boot:run`。若只 `mvn test` 就重启，加载的仍是旧 jar → 会造成"假通过"。
5. **禁止使用 `scripts/run-dev.ps1` 重启 8080**：该脚本会**同时启动前端 Vite**，等于重启 5173。
6. 凭据只来自环境变量（`FACE_USER` / `FACE_PASSWORD`），证据文件不得含口令、token、绝对路径、用户名。

**本轮只读实测基线（2026-11-17，执行前必须复核）**

| 项 | 实测值 |
| --- | --- |
| 8080 | PID **71688**；`D:\Programs\Java\jdk-21\bin\java.exe -jar server/target/cloudalbum-server-0.1.0.jar --spring.profiles.active=dev` |
| 5173 | PID **71016**；`node .../vite/bin/vite.js` |
| 模型目录 | `data/models` **不存在** → `reason=DIR_MISSING`（C1 天然场景） |
| 其他基线 | `data/maps` 1 包；`web/public/fonts/Noto Sans Regular` **11** 分片；`data/pmtiles-bin/pmtiles.exe` 存在 |
| 证据目录 | `screenshots/face-status/` 仅 `01-people-reason.png`、`02-system-components.png`（**无任何 JSON 断言**） |
| 后端测试目录 | `server/src/test/java/com/cloudalbum/ai/face/` **空目录**；`server/src/test/java/com/cloudalbum/system/` **不存在** |

**PID 采集 / 停止 / 启动标准命令**

```powershell
# 查端口 PID
powershell -NoProfile -Command 'Get-NetTCPConnection -State Listen -LocalPort 8080 | Select-Object OwningProcess'
# 记录完整命令行（替换 <PID>）
powershell -NoProfile -Command 'Get-CimInstance Win32_Process -Filter "ProcessId=<PID>" | Select-Object ProcessId,CommandLine | Format-List'
# 重新打包（改后端代码后必须执行）
server\mvnw.cmd -f server\pom.xml -DskipTests package
# 只停 8080
powershell -NoProfile -Command 'Stop-Process -Id <OLD_PID>'
# 后台启动（默认基线参数，cwd=仓库根）
powershell -NoProfile -Command 'Start-Process -FilePath "java" -ArgumentList "-jar","server/target/cloudalbum-server-0.1.0.jar","--spring.profiles.active=dev" -WorkingDirectory "D:\coderarts\web-photos" -RedirectStandardOutput "data\server-run-v2.out.log" -RedirectStandardError "data\server-run-v2.err.log"'
```

**重启记录模板（每次重启追加一行到 `verification.md` §重启记录）**

| 批次 | 目的 | 旧 PID | 新 PID | 时间窗 | 启动参数（追加项） | 恢复后 `/ai/models` | 恢复后 `/map/packs` | 5173 PID |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| R1 | 加载 P8 修正 | | | | 无 | | | 必须仍为 71016 |

### 0.3 重启批次编排（把重启次数压到最少）

| 批次 | 时机 | 追加启动参数 | 服务对象 | 说明 |
| --- | --- | --- | --- | --- |
| **R1** | P8 末尾（打包后） | 无 | 全部 P8 修正、T67/T68 基线 | 唯一一次"加载新代码"重启 |
| **R2** | P12 开始 | `--app.ai.face.model-dir=./data/tmp/face-corrupt --app.system.glyph-dir=./data/tmp/glyph-v16` | **V3**（引擎失败）+ **V16**（三态） | 一次重启同时构造两个故障域；V16 的三态在同一进程内靠**增删临时目录文件**切换，无需再重启 |
| **R3** | P12 中段 | `--app.ai.face.enabled=false`（model-dir/glyph 回默认） | **V4**（功能关闭） | 命令行参数覆盖，**不改 yml 文件**，回滚=去掉参数 |
| **R4** | P12 末尾 | 无（默认基线） | 恢复基线 | 复核三接口 + 5173 PID |
| **R5** | P13（可选，依赖 D11） | 无（默认基线） | **V10/V12/V13** | 安装模型后重启，使引擎 `READY`；之后用"移走-移回"构造，**不再重启** |

> 合计：**必需 4 次**（R1~R4），**可选 1 次**（R5）。每次都必须完整填写 §0.2 的重启记录模板。

### 0.4 当前实现与 `design.md` 的偏差（本轮必须处理）

| # | 偏差 | 证据位置 | 影响的 AC/V | 处理任务 |
| --- | --- | --- | --- | --- |
| **B1** | 组件探测**串行**执行，无单项 `orTimeout(500ms)`、无整体 `1800ms` 兜底；`app.system.probe-timeout-ms` 配置存在但**未被使用**；`fontGlyph()` / `scanGlyphs()` 无整体 try/catch | `SystemComponentsService.java:47-69`；`AppProperties.java:60` | AC-S6、AC-S11、V19、V21 | **T52** |
| **B2** | `face.model` 四态映射偏差：`FILE_TOO_SMALL/UNREADABLE` 被判为 `DEGRADED`（design §2.4.1 要求 `MISSING`）；`detail` 缺 `yunetOk/embedOk/engine` | `SystemComponentsService.java:99-117` | AC-S5、V16 | **T53** |
| **B3** | `storage.backend` 仅在 `offline>0` 时 `DEGRADED`；`unknown>0` 仍判 `NORMAL` | `SystemComponentsService.java:229-236` | AC-S5、V16 | **T54** |
| **B4** | `map.pack` 的 `detail` 缺 `parsable/invalid`，只有 `total/bytes`（design 固定键） | `SystemComponentsService.java:128-141` | AC-S5、V16 | **T55** |
| **B5** | 字形扫描：①显式 `glyph-dir` 为空时**回落到 public**，导致 `MISSING` 在 dev 环境下**不可构造**；②**无 classpath 兜底**，prod/jar 形态必然 `MISSING`（spec 7.5(5) 要求两形态都能判定） | `SystemComponentsService.java:321-335` | AC-S4、AC-S5、AC-S7、V16 | **T56** |
| **B6** | `InMemoryTaskEngine.stats()` 未实现（design B9/T26），组件面板改用 `taskRepository.countByStatus(QUEUED)` 近似；无 `queue.size()`、无 `maxAttempts`、无 `running` 标志 | `SystemComponentsService.java:167-200`；`InMemoryTaskEngine` 无 `stats()` | AC-S5、V15 | **T57** |
| **B7** | 版本号两处硬编码 `"0.1.0"`（`SystemController.info()` 与 `backend()`），design B22 的 `AppVersion.CURRENT` 未落地 | `SystemController.java:39`；`SystemComponentsService.java:74` | AC-S13、R-S6 | **T57** |
| **B8** | 前端把 **5xx** 与网络失败同样归为 `BACKEND_UNREACHABLE`（design §2.1.3A 要求 5xx → `probe-failed(SERVER_ERROR)`，"检测失败（服务异常）"） | `PeopleView.vue:88-102`；`reasonPriority.ts:34-39` | AC-F2、AC-F14、V6 | **T58** |
| **B9** | 面板**无"立即测试存储"按钮**（design F5 ⑥ / T39），V22 无法执行 | `SystemComponentsPanel.vue:54-58` | AC-S6（反向）、V22 | **T59** |
| **B10** | design T1/T2/T3/T4 要求的 4 个后端测试类**全部缺失**；`verification.md` 的 "52/52" 不含这些用例 | `server/src/test/java/com/cloudalbum/ai/face/`（空）；`.../system/`（不存在） | AC-X2、AC-F8/F12、AC-S1/S11 | **T60~T63** |

> 偏差之外，`verification.md` §4 列出的 **V2/V3/V4/V5/V6/V7/V10~V13/V16/V19** 属"已实现但未验证"，由 **T64~T73** 闭环。

### 0.5 已交付（本轮**不要求**改代码，除非 T52~T59 明确覆盖）

| 阶段 | 交付内容 | 本轮结论 |
| --- | --- | --- |
| P1 | `ModelRegistry.fileFacts/dirAlias`、`FaceEngineStatus`、`FaceModelDiagnosticsService`、`ModelStatus`（无 `path`）、`FaceController.models()`、`FaceService.index()` 拦截、`app.ai.face.*` | **已交付**（代码复核一致） |
| P2 | `reasonPriority.ts`、`PeopleActionReason.vue`、`PeopleView` 双动作独立可用性 + 重新检测（2.5s 超时） | **已交付**（`PeopleView.vue:34-116, 326-339`） |
| P3 | `TaskSubmitter.findByIdempotencyKey`、`InMemoryTaskEngine` 覆盖、`cluster()` 判空 + `force` + `existing`、前端二次确认 | **已交付**（`FaceService.java:61-86`） |
| P4 | `PathMasker`、`MapPackService.scanHeaderFacts`（只读 127B、不调 `dir()`）、`countGroupByStatus`、`/system/components`（7+5）、`app.system.*` | **已交付**（B1~B7 为偏差修补） |
| P5 | `types.ts` / `systemApi.components()` / 第 6 个 tab（`lazy`）/ `SystemComponentsPanel` 四态 + 快照 | **已交付**（B9 为缺口） |
| P6 | `fetch-face-models.ps1/.sh` 默认 `data/models/face` + `APP_DATA_DIR`、surefire `test-face-models`、`TreeAssetApiTest` 未改即通过 | **已交付**（脚本默认值与 pom 已核对） |
| P7 部分 | `v-face-status.mjs`（仅默认环境两项）、`doc/16` §317/§320、`doc/07` §1344、`scripts/verify/README.md` | **部分交付**：脚本**无注入能力**（T64），**无组件专项脚本**（T65），**无 JSON 断言归档**（T74） |
| — | T47（抽取 `cdp.mjs` 并改 v7） | **未做，且本轮仍不做**：`v7-api-404.mjs` 保持原样，新脚本各自带骨架（见 D15） |

### 0.6 任务依赖图

```
T52（编排超时/隔离）───┐
T53/T54/T55（四态映射）─┤
T56（字形位置语义）─────┼─> R1（打包+重启）─> T67（基线/V1/V8/V9/V14）
T57（stats/版本）───────┤                      │
T58（前端 500 区分）────┘                      ├─> T68（V2/V10/V16/V19，无重启）
                                              │       └─> 依赖 T56、T59
T60/T61/T62/T63（单测）──> CP-P9（全量 test）  │
T64/T65/T66（验证脚本）───────────────────────┴─> T69（R2：V3+V16）─> T70（R3：V4）─> R4
                                                                    │
                                                    T71（V10~V13，依赖 D11/R5）
                                                    T72（V5/V17）
                                                    T73（V15/V20/V22/V23）
                                                                    ↓
                                                    T74（脱敏/服务保护/依赖）/ T75 / T76（verification.md 收口）
```

---

## 1. P8 实现偏差修正（B1~B9）

**阶段目标**：把当前实现与 `design.md` 的 9 处偏差收敛，使 V16/V19/V21/V22/V6 具备可执行条件。**本阶段是本轮唯一"改后端代码"的阶段**，末尾统一执行 R1。

- [ ] **T52 【必改｜M｜改代码】组件探测改为"并行 + 逐项硬超时 + 整体兜底 + 单项隔离"**
  - **目标**：`probe()` 改为固定顺序声明 7 组件 + 5 工具包，每项 `CompletableFuture.supplyAsync(..., probeExecutor).orTimeout(probeTimeoutMs, MS)`（取 `props.getSystem().getProbeTimeoutMs()`，默认 500），`.exceptionally(e -> unknownItem(id, 分类))`；整体 `allOf(...).orTimeout(1800, MS)` 后按**声明顺序**取值，未完成项由 `getNow(unknown)` 兜底；`font.glyph` 与 `toolchain.font.glyph` 共享**一次** `GlyphStats`（保持"不重复扫描"）；`checkedAt` 只取一次；`probeExecutor` 用固定大小线程池（如 `Executors.newFixedThreadPool(8, daemon)`），不新增依赖。
  - **文件**：`server/src/main/java/com/cloudalbum/system/diagnostics/SystemComponentsService.java`（`probe()`、新增 `guarded()`/`unknownItem()`/`ProbeException`）
  - **验收**：AC-S6（P95 ≤2s、单项 `durationMs` ≤500）、AC-S11（单项异常 → `UNKNOWN`，其余照常、HTTP 仍 200）
  - **验证**：V19（20 次采样）、V21（注入异常，配合 T62）
  - **完成判据**：①单测 `SystemComponentsApiTest` 中"`map.pack` 抛异常"用例 HTTP=200 且该项 `UNKNOWN`、其余 6 项 `NORMAL`；②20 次采样 P95 ≤2000ms 且所有 `durationMs` ≤500。
  - **备注**：**严禁**在 `probe()` 内调用 `MapPackService.describe()` / `dir()` / `BackendService.runTest()`；探测异常只保留分类字符串，不透传异常 message。

- [ ] **T53 【必改｜XS｜改代码】修正 `face.model` 四态映射与 `detail` 键**
  - **目标**：`reason` → 状态映射改为：`OK → NORMAL`；`ENGINE_FAILED → DEGRADED`（D10=A）；`DISABLED → DEGRADED`；`DIR_MISSING | FILE_MISSING | FILE_TOO_SMALL | UNREADABLE → MISSING`。`detail` 补 `yunetOk`、`embedOk`、`engine`（`NOT_ATTEMPTED/READY/FAILED`）；`summary` 保持"MISSING 时提示聚类仍可用"；`hint` 保持含 `scripts/fetch-face-models` 与 `dirAlias`。
  - **文件**：`SystemComponentsService.java`（`faceModel()`）
  - **验收**：AC-S5（判定口径与 design §2.4.1 一致）、AC-S4（`MISSING` 可构造）
  - **验证**：V16（`face.model` 四态构造）、V15
  - **完成判据**：单测覆盖 `DIR_MISSING/FILE_MISSING/FILE_TOO_SMALL/UNREADABLE → MISSING` 与 `ENGINE_FAILED/DISABLED → DEGRADED`。

- [ ] **T54 【必改｜XS｜改代码】修正 `storage.backend` 降级判据**
  - **目标**：`total=0 → MISSING`；`offline>0 || unknown>0 || authFailed>0 → DEGRADED`（仍有可用后端时）；`全部 ONLINE → NORMAL`；`summary` 必须含"仅反映上次检测结果"。
  - **文件**：`SystemComponentsService.java`（`storageBackend()`）
  - **验收**：AC-S5、AC-S6（不建连）
  - **验证**：V16、V19（`lastCheckedAt` 前后不变）
  - **完成判据**：单测构造"1 ONLINE + 1 UNKNOWN" → `DEGRADED`；"0 条" → `MISSING`。

- [ ] **T55 【建议｜XS｜改代码】`map.pack` 补 `parsable/invalid` 计数**
  - **目标**：`detail` 增加 `parsable`、`invalid`（`invalid = total - parsable`），保留 `total/bytes`；`summary` 在 `DEGRADED` 时说明"X 个无法解析"。
  - **文件**：`SystemComponentsService.java`（`mapPack()`）
  - **验收**：AC-S5
  - **验证**：V16（包不可解析 → `DEGRADED`）
  - **备注**：`PackFacts` 已含 `parsable`，无需改 `MapPackService`。

- [ ] **T56 【必改｜M｜改代码】字形扫描：显式配置不回落 + classpath 兜底**
  - **目标**：①`app.system.glyph-dir` **非空时只扫该目录**（即使 `total=0` 也返回 `MISSING`，**不得**回落 public）——这是 `MISSING` 可构造且不扰动 5173 监听目录的前提；②public 次优先（dev 形态）；③**新增** classpath `static/fonts/*/*.pbf` 兜底（`PathMatchingResourcePatternResolver`，读 `InputStream` 长度与前 4 字节），`source=classpath`（prod/jar 形态）；④保留合法性口径（命名 `start%256==0 && end==min(start+255,65535)`、`≥1024`、首字节 ≠ `0x3C`）与 256 项上限。
  - **文件**：`SystemComponentsService.java`（`scanGlyphs()`/`scanGlyphDir()`/新增 `scanGlyphsFromClasspath()`）
  - **验收**：AC-S5（prod 形态可判定）、AC-S4（MISSING 可构造）、AC-F4（两形态判定一致）
  - **验证**：V16（三态）、V15（`detail.source`）
  - **完成判据**：①`--app.system.glyph-dir=data/tmp/glyph-v16`（空目录）→ `font.glyph=MISSING`；②同目录放入 1 合法分片 → `NORMAL`；③放入 0 字节同名分片 → `DEGRADED`；④`source` 分别 `config/public/classpath` 可区分。
  - **备注**：**禁止**在 `web/public/fonts` 内做任何写操作（违反服务保护 §0.2-2）。若 classpath 扫描超时，按 T52 的超时机制降级为 `UNKNOWN`。

- [ ] **T57 【建议｜S｜改代码】`TaskEngineStats` + `AppVersion.CURRENT` 单一事实源**
  - **目标**：`InMemoryTaskEngine` 新增只读 `stats()` → `{workers, queued=queue.size(), running, failed, maxAttempts, runningFlag}`；`SystemComponentsService.taskEngine()` 改用 `stats()`（保留现有四态判据）；新增 `AppVersion.CURRENT="0.1.0"`，`SystemController.info()` 与 `backend()` 共用；`/system/info` 字段集合不变。
  - **文件**：`server/src/main/java/com/cloudalbum/system/task/InMemoryTaskEngine.java`、`.../system/diagnostics/TaskEngineStats.java`（新增）、`.../system/api/AppVersion.java`（新增）、`SystemController.java`、`SystemComponentsService.java`
  - **验收**：AC-S5（任务引擎四态）、AC-S13（`/system/info` 契约不变）
  - **验证**：V15、V23
  - **备注**：不改变 worker 循环、`shutdown()`、`afterCommit` 入队语义。

- [ ] **T58 【必改｜S｜改代码】前端区分"5xx 检测失败"与"后端不可达"**
  - **目标**：`loadModels()` 增加 `probeError` 三值区分：网络/超时 → `BACKEND_UNREACHABLE`；`status >= 500` → `SERVER_ERROR`；`404/405 → API_MISSING`；`403 → FORBIDDEN`。`reasonPriority.ts` 新增 `SERVER_ERROR` 文案（"检测失败（服务异常）"，优先级紧随 `BACKEND_UNREACHABLE`），`REASON_PRIORITY` **只在相应位置追加**，不得打乱既有 8 项相对顺序；`primaryReason` 使用 `probeError ?? 'BACKEND_UNREACHABLE'`；`probe-failed` 时保留上一次 `modelReason` 但**不作为**主原因。
  - **文件**：`web/src/views/people/PeopleView.vue`（`loadModels()`、`primaryReason`）、`web/src/views/people/reasonPriority.ts`
  - **验收**：AC-F2（原因分类唯一且文案可区分）、AC-F14（优先级唯一）、AC-F1
  - **验证**：V6（注入 500 与 404 文案不同）、V7（超时 → 后端不可达）
  - **完成判据**：注入 500 时 `.face-reason` 文本含"服务异常"且**不含**"无法连接"；注入 404 时文本含"缺少人脸模块"。
  - **备注**：401 仍走既有刷新/跳登录，**不进原因区**；不得解析后端 `message`。

- [ ] **T59 【建议｜S｜改代码】面板新增"立即测试存储"（显式触发既有 `:test`）**
  - **目标**：存储组件行增加"立即测试"按钮，调用既有 `storageApi.test(id)`（每个后端一行，或聚合"测试全部"），成功后**局部刷新**面板并提示"已更新检测时间"；**禁止**在进入 tab 或"重新检测"时自动调用。
  - **文件**：`web/src/views/settings/SystemComponentsPanel.vue`（新增操作区）、`web/src/api/modules/storage.ts`（复用 `test()`，已有 `:29`）
  - **验收**：AC-S6（反向：只有显式操作改变 `lastCheckedAt`）
  - **验证**：V22
  - **备注**：按钮仅 OWNER/ADMIN 页面内可见（本 tab 本身已受 `MANAGE_SYSTEM` 保护）；不在后端新增接口。

**阶段检查点 CP-P8**
- [ ] **CP-P8【编译 / 打包 / 单测 / R1 重启 / 基线复核】**
  1. `server\mvnw.cmd -f server\pom.xml -DskipTests package` → BUILD SUCCESS，且 `server/target/cloudalbum-server-0.1.0.jar` 时间戳为本次构建；
  2. `npm --prefix web run build`（含 `vue-tsc --noEmit`）通过；
  3. 执行 **R1**（记录 PID 71688 → 新 PID），重启后 `GET /api/v1/system/components`：`components=7`（`face.model=MISSING` 且 detail 含 `yunetOk/embedOk/engine`）、`toolchain=5`（4 组）、`map.pack.detail` 含 `parsable`、`storage.backend` 判定与 §2.4.1 一致；
  4. `GET /api/v1/ai/models` 仍 `reason=DIR_MISSING`、无 `path`；`GET /api/v1/map/packs` 正常；
  5. 5173 PID 仍为 71016；`web/public/fonts` 仍 11 分片（未被动过）。

---

## 2. P9 后端补测（B10：4 个缺失测试类）

**阶段目标**：把"判定口径"与"聚类语义"变成可自动回归的断言，并为 V16(UNKNOWN)/V21 提供注入能力。**本阶段不改业务逻辑**，只新增测试；不重启服务。

- [ ] **T60 【必改｜M｜新增测试】`FaceModelDiagnosticsTest`**
  - **目标**：6 组文件事实（目录缺失 / 单文件缺失 / 300 B / 不可读 / 正常 / `enabled=false`）× 3 种引擎态（`READY/FAILED/NOT_ATTEMPTED`）→ 断言 `reason`、`available`，以及一致性约束 `available=false ⇒ reason≠OK`、`reason=OK ⇒ available=true`；断言 `fileName` 非空、`dirAlias` 固定为 `<数据根>/models/face` 且**不含盘符/用户名**。
  - **文件**：`server/src/test/java/com/cloudalbum/ai/face/FaceModelDiagnosticsTest.java`（**新建，当前为不存在**）
  - **验收**：AC-F8、AC-F9
  - **验证**：V14（6 组响应口径的单测化）
  - **备注**：用 `@TempDir` + `@TestPropertySource(properties="app.ai.face.model-dir=<temp>")`；`EngineState` 通过 `FaceEngineStatus` 测试实例注入；**不得**依赖开发机是否装了模型。

- [ ] **T61 【必改｜M｜新增测试】`FaceClusterIdempotencyTest`**
  - **目标**：断言：①同参数两次（非 force）→ 第二次 `existing=true` 且 `taskId` 相同；②`force=true` 两次 → `taskId` **不同**；③`force` 键长 ≤96（含最长 libraryId）；④空库 → `CA-COM-002`（400）且**不新增**任务；⑤模型缺失时 `cluster` 仍成功（不校验 registry）。
  - **文件**：`server/src/test/java/com/cloudalbum/ai/face/FaceClusterIdempotencyTest.java`（**新建**）
  - **验收**：AC-F11、AC-F12、AC-F5
  - **验证**：V11、V12
  - **备注**：构造 `library` + `face` 记录用既有 Repository（H2 内存）；不下载模型。

- [ ] **T62 【必改｜L｜新增测试】`SystemComponentsApiTest`（含 UNKNOWN 注入）**
  - **目标**：OWNER 200 + `components=7` + `toolchain=5` + 四态文本 + `checkedAt` 共享 + 响应正则扫描（见 T75 词表）零命中 + `storage.lastCheckedAt` 前后不变；**注入 `map.pack` 探针抛异常 → 该项 `UNKNOWN`、其余 6 项正常、HTTP 仍 200**（V21）；EDITOR/VIEWER → 403 + `CA-COM-004`；`font.glyph` 三态用临时 `app.system.glyph-dir` 构造（依赖 T56）。
  - **文件**：`server/src/test/java/com/cloudalbum/system/SystemComponentsApiTest.java`（**新建，目录需一并创建**）
  - **验收**：AC-S1、AC-S3、AC-S4、AC-S5、AC-S6、AC-S8、AC-S11、AC-S12
  - **验证**：V16、V17、V18、V19、V21
  - **备注**：UNKNOWN 注入用 `@MockitoBean`/`@SpyBean` 覆盖 `MapPackService.scanHeaderFacts` 抛 `RuntimeException`（**不改生产代码**）；不得调用 `:test`。

- [ ] **T63 【必改｜S｜新增测试】`PathMaskerTest`**
  - **目标**：Windows 路径（`D:\...\Users\<名>\...`）、Unix 路径（`/home/<名>/...`）、连接串（`smb://host/share` → 仅 `smb`）、异常文本（`SocketTimeoutException` → "连接超时"）的掩码结果；断言输出**不含**盘符、`Users`、`/home/`、host、username。
  - **文件**：`server/src/test/java/com/cloudalbum/system/PathMaskerTest.java`（**新建**）
  - **验收**：AC-F9、AC-S8
  - **验证**：V18
  - **备注**：测试数据用**虚构**用户名（如 `alice`），不得使用本机真实路径。

**阶段检查点 CP-P9**
- [ ] **CP-P9【单测全绿 / 基线不退化】**
  1. `server\mvnw.cmd -f server\pom.xml test` 全量通过，用例数 **≥ 52 + 新增**（记录具体数字）；
  2. 4 个新测试类均被执行（surefire 报告可见）；
  3. `TreeAssetApiTest` 的 `/ai/models` 与 `face-index` 断言**未修改**且通过；
  4. 5173/8080 PID 未变（本阶段不重启）。

---

## 3. P10 验证脚本能力建设（V5/V6/V7/V9/V15~V23 的载体）

**阶段目标**：把"未执行"的验证变成**可一键复跑**的脚本。零新增依赖（Node 内置 `fetch`/`WebSocket`）。**不修改 `v7-api-404.mjs`**。

- [ ] **T64 【必改｜L｜新增脚本】`scripts/verify/v-face-unavailable.mjs`（CDP 注入版）**
  - **目标**：复用 `v-face-status.mjs` 骨架（浏览器探测 → `--remote-debugging-port=0` → `ReadDevToolsActivePort` → 登录 → `Runtime.evaluate` → 截图），**新增** `Fetch.enable` + `Fetch.requestPaused` 注入，仅匹配 `pathname === '/api/v1/ai/models'`（其余一律 `Fetch.continueRequest`）：①`fulfill 404` → `API_MISSING`；②`fulfill 500` → `SERVER_ERROR`（依赖 T58）；③`failRequest('TimedOut')` → `BACKEND_UNREACHABLE`；④`fulfill 403` → `FORBIDDEN`。每轮断言 `.face-reason` 数量 == 1、`data-reason` 精确匹配、文本含"分类关键词 + 指引关键词"、按钮 `disabled` 符合预期；写 `screenshots/face-status/v6-*.png` 与 `v6-inject.json`。
  - **文件**：`scripts/verify/v-face-unavailable.mjs`（新建）
  - **验收**：AC-F1、AC-F2、AC-F3、AC-F6、AC-F13、AC-F14、AC-X3
  - **验证**：V6、V7、V9（部分）
  - **退出码**：`0` 全通过 / `1` 断言失败 / `3` 缺 `FACE_PASSWORD` 或浏览器
  - **备注**：注入只在**浏览器会话内**生效，退出即失效，不改产品代码与配置；证据 JSON 只含断言与时间，不含凭据与 URL 凭据片段。

- [ ] **T65 【必改｜L｜新增脚本】`scripts/verify/v-system-components.mjs`**
  - **目标**：①断言 `components=7`、`toolchain=5` 且按 `groupLabel` 归 4 组、人脸组含 `yunet.onnx` 与 `mobilefacenet.onnx`（V15）；②四态 `data-status` 与中文标签双通道（V16，配合 R2 构造）；③`checkedAt` 与 `snapshotNote` 可见（V20/S10）；④脱敏正则扫描（V18）；⑤**Network 计数**：进入 tab 1 次、点"重新检测"1 次、静置 60 s **0** 次（V20）；⑥`/system/components` 采样 20 次取 P95 ≤2000ms、单项 `durationMs` ≤500、`/ai/models` P95 ≤300ms（V19）；⑦调用前后所有后端 `lastCheckedAt` 不变（V19）；⑧既有 5 个 tab 可切换加载（V23）。
  - **文件**：`scripts/verify/v-system-components.mjs`（新建）
  - **验收**：AC-S2~S11、AC-S13
  - **验证**：V15、V16、V18、V19、V20、V23
  - **完成判据**：输出 `screenshots/face-status/v19-p95.json`（20 组耗时 + P95 + `lastCheckedAt` before/after）与 `v20-network.json`（3 段计数）。
  - **备注**：**禁止**在脚本内调用 `:test`（V22 由 T73 手动/按钮路径执行）。

- [ ] **T66 【建议｜M｜改脚本】`v-face-status.mjs` 增补 V1/V2/V13/V8 断言与 JSON 归档**
  - **目标**：在既有脚本上补：①写出 `v1-baseline.json`（`.face-reason` 的 `data-reason`、文本、两个按钮 `disabled`）；②V2（300 B 模型）采集分支（环境已构造时执行，否则 `skipped` 并写明原因）；③V13 计时（点击"重新检测" → 轮询按钮 `disabled` 变化 → 记录 `elapsedMs`，并断言 `location.reload` 未发生：`performance.getEntriesByType('navigation')[0].type === 'navigate'` 且页面时间戳未重置）；④V8（无库）分支：**若模型不可用则显式 `skipped`**（`NO_LIBRARY` 优先级最低，模型缺失时必然显示 `MODEL_MISSING`，见 §附录 A 注 3）。
  - **文件**：`scripts/verify/v-face-status.mjs`
  - **验收**：AC-F1、AC-F2、AC-F7、AC-X3
  - **验证**：V1、V2、V8、V13
  - **备注**：不得改动 `v7-api-404.mjs`；脚本必须支持 `--only=<v1|v2|v8|v13>` 以便分批执行。

**阶段检查点 CP-P10**
- [ ] **CP-P10【脚本可跑 / 无误伤】**
  1. 两个新脚本在默认环境可运行到"断言失败但流程完整"（不抛未捕获异常），退出码语义正确；
  2. `v7-api-404.mjs` **未被修改**（`git diff --stat` 为空），且不在本轮复跑要求内；
  3. 5173/8080 PID 未变；脚本运行后 `screenshots/face-status/` 新增文件不含凭据。

---

## 4. P11 无重启验证批次（V1/V8/V9/V14 基线 + V2/V10/V16 构造 + V19 采样）

**阶段目标**：在不重启 8080 的前提下，完成尽可能多的验证项并归档。前置：P8 已完成且 R1 已生效。

- [ ] **T67 【必改｜S｜执行验证】基线复核 + V1 / V8 / V9 / V14 采集**
  - **目标**：
    1. 复核环境基线（§0.2 表：PID、`data/models` 不存在、11 分片、1 包）；
    2. **V1**：`/people` 显示 `data-reason="MODEL_MISSING"`、文本含"人脸模型未安装"与 `fetch-face-models`、`<数据根>/models/face`；人物识别 `disabled=true`；聚类 `disabled=false`（EDITOR+ 且有库）；截图 `v1-model-missing.png`；
    3. **V9**：`VIEWER` + 无模型 → 仅显示 `FORBIDDEN`（需 T72 的账号）；`注入 404 + 无模型` → 仅显示 `API_MISSING`；断言 `.face-reason` 数量 == 1；
    4. **V14**：用浏览器上下文 `fetch` 采 `/api/v1/ai/models` 响应，断言 `available=false ⇒ reason≠OK`、无 `path` 字段、有 `fileName/dirAlias`；写 `v14-models.json`；
    5. **V8**：若模型不可用 → 记 `skipped(优先级被 MODEL_MISSING 覆盖)`；若已装模型（R5）→ 用 CDP 对 `/api/v1/libraries` 注入 `[]` 构造 `NO_LIBRARY`。
  - **文件/命令**：`scripts/verify/v-face-status.mjs --only=v1`、`v-face-unavailable.mjs`；证据 `screenshots/face-status/v1-*.png`、`v9-*.png`、`v14-models.json`
  - **验收**：AC-F1、AC-F8、AC-F9、AC-F14、AC-X3
  - **验证**：V1、V8、V9、V14
  - **备注**：全程**不重启**；V9 的 VIEWER 场景依赖 T72 的账号准备。

- [ ] **T68 【必改｜M｜执行验证】V2（300 B 模型，无重启）+ V10（移走模型，无重启）+ V19（P95 20 次）+ V16（需 R2）**
  - **目标**：
    1. **V2（C2，无需重启）**：在 `data/models/face/` 放**两个** 300 B 文件（`yunet.onnx` 与 `mobilefacenet.onnx`），页面点"重新检测" → `data-reason="MODEL_CORRUPTED"`、文本含具体文件名与"删除后重新执行安装脚本"；采 `v2-corrupt-300b.png` 与 `/ai/models` JSON（`reason=FILE_TOO_SMALL`）；**采集后删除两个文件并复核 `reason=DIR_MISSING`**；
        > 说明：`/ai/models` 每次请求实时读文件，**不需要重启后端**（`verification.md` §4 写"需重启"是过度保守，本轮纠正）。
    2. **V10（C5 聚类不依赖模型，无重启、不丢数据）**：把 `data/models/face/*.onnx` **同盘 rename** 到 `data/models/face.bak-v10/`（`Move-Item`，不删除）→ `/ai/models` 立即 `available=false`、人物识别禁用、**聚类仍可点击**、`POST /ai:face-cluster` 返回 202 且 `taskId` 非空；采 `v10-cluster-without-model.png` + 任务 JSON；**采集后移回并按位序复核 `available=true`**；
        > 前提：需要一次"模型已安装且索引已完成"的基线（D11/R5）。若未安装模型 → 本项标 `blocked(依赖 D11)`，**不得**用"模型从未安装"宣称通过 AC-F5。
    3. **V19**：`v-system-components.mjs` 采样 20 次 → P95 ≤2000ms、`/ai/models` P95 ≤300ms、全部 `durationMs` ≤500、`lastCheckedAt` 前后全等；输出 `v19-p95.json`；
    4. **V16**：在 **R2** 进程（`glyph-dir=./data/tmp/glyph-v16`）下，通过**增删临时目录文件**得到三态：空目录 → `MISSING`；放 1 个合法分片副本 → `NORMAL`；放 1 个 0 字节 `256-511.pbf` → `DEGRADED`；每态点"重新检测"并截图 `v16-missing/normal/degraded.png`；`UNKNOWN` 由 T62 单测覆盖。
  - **文件/命令**：`Move-Item`/`Remove-Item`（仅 `data/models/face` 与 `data/tmp/glyph-v16`，**严禁**触碰 `web/public/fonts`）
  - **验收**：AC-F2、AC-F3、AC-F5、AC-S4、AC-S5、AC-S6、AC-S11
  - **验证**：V2、V10、V16、V19
  - **完成判据**：①V2 后目录恢复为"不存在/空"；②V10 后 `/ai/models` 恢复 `available=true`（若模型已装）；③V19 的 20 组耗时 JSON 完整；④V16 三张截图 + `data-status` 断言。
  - **备注**：V16 依赖 T56 与 **R2**；若 R2 尚未执行，先把 V16 标 `blocked` 并在 CP-P12 后补采。

**阶段检查点 CP-P11**
- [ ] **CP-P11【V1/V2/V8/V9/V10/V14/V16/V19 有结论】**
  1. 每项均有截图或 JSON，无"未采集"；`skipped/blocked` 必须写明原因；
  2. `data/models/face` 与 `web/public/fonts` 均恢复到基线（分别为"不存在/空"与 11 分片）；
  3. 5173 PID 仍 71016；8080 PID 与本阶段开始时一致（本阶段**只允许 R2** 一次）。

---

## 5. P12 需重启验证批次（V3 / V4），严格按 §0.2 执行

**阶段目标**：闭环"引擎加载失败"与"功能被关闭"两类原因，并证明命令行参数构造可**无损回滚**。

- [ ] **T69 【必改｜M｜执行验证·需重启】R2：V3（引擎加载失败）+ V16（字形三态）**
  - **目标**：
    1. 构造：`data/tmp/face-corrupt/` 放**两个** >1 KB 的随机字节文件（`yunet.onnx`、`mobilefacenet.onnx`，各 4 KB；`[IO.File]::WriteAllBytes`），确保 `fileFacts=OK`（>1024 且可读）→ 才可能进入引擎加载分支；
    2. 执行 **R2** 重启（记录旧 PID → 新 PID），参数 `--app.ai.face.model-dir=./data/tmp/face-corrupt --app.system.glyph-dir=./data/tmp/glyph-v16`；
    3. **V3** 断言：`/ai/models` → `available=false`、`reason=ENGINE_FAILED`；页面 `data-reason="ENGINE_FAILED"`、文本含"引擎加载失败"、指引含"重启后端"；截图 `v3-engine-failed.png` + JSON；后端日志出现 `face engine init failed` 且**不含**绝对路径/用户名；
    4. **V16** 三态（同进程内增删 `data/tmp/glyph-v16` 文件，不重启）→ 3 张截图 + 断言 JSON；
    5. 证据齐全后进入 T70（**不要**在此批次直接恢复）。
  - **文件/命令**：`data/tmp/face-corrupt`、`data/tmp/glyph-v16`；R2 启动参数见 §0.3
  - **验收**：AC-F2、AC-F8、AC-S4、AC-S5
  - **验证**：V3、V14（第 3 组响应）、V16
  - **备注**：**必须两个文件都放**，只放 `yunet.onnx` 会因 `mobilefacenet.onnx` 缺失而得到 `FILE_MISSING`（不是 `ENGINE_FAILED`）；`data/tmp` **不得**位于 `web/public` 下。

- [ ] **T70 【必改｜M｜执行验证·需重启】R3：V4（`enabled=false`）+ R4 恢复基线**
  - **目标**：
    1. 执行 **R3** 重启：`--spring.profiles.active=dev --app.ai.face.enabled=false`（**不改 yml**，参数即回滚点；默认 `model-dir` 与 `glyph-dir`）；
    2. **V4** 断言：`/ai/models` → `reason=DISABLED`（优先级高于 `DIR_MISSING`）；页面 `data-reason="DISABLED"`、文本含"人脸功能已被禁用"、指引含配置键与"重启"；截图 `v4-disabled.png` + JSON；
    3. 执行 **R4** 恢复：默认参数重启，复核 `/ai/models` 回到 `DIR_MISSING`、`/map/packs` 与 `/system/components` 正常；清理 `data/tmp/face-corrupt` 与 `data/tmp/glyph-v16`（保留目录结构与说明文件即可）；
    4. 在 `verification.md` 补齐 R2/R3/R4 三行重启记录（旧 PID / 新 PID / 时间窗 / 参数 / 恢复结果 / 5173 PID=71016）。
  - **文件/命令**：§0.2 标准命令 + §0.3 参数
  - **验收**：AC-F2、AC-F3、AC-F8、AC-X1
  - **验证**：V4、V14（第 4 组响应）
  - **备注**：**未完成 R4 恢复前，禁止推进 P13**（§0.2-3）。

**阶段检查点 CP-P12**
- [ ] **CP-P12【V3/V4/V16 有结论 / 服务已恢复】**
  1. V3、V4 各有截图 + 接口 JSON + 日志证据；
  2. R2/R3/R4 三行重启记录完整，8080 处于**默认参数**运行态且三接口正常；
  3. `data/tmp` 已清理；`data/models` 仍为"D 不存在/空"（除非进入 R5）；
  4. 5173 PID 全程 71016。

---

## 6. P13 任务链路与页面交互验证（V10~V13 / V5 / V15 / V17 / V20 / V22 / V23）

**阶段目标**：把"代码路径已实现"升级为"任务真实跑通"。**本阶段的重启只允许 R5（可选）**。

- [ ] **T71 【必改｜L｜执行验证·依赖 D11】V10 / V11 / V12 / V13（聚类与重新检测链路）**
  - **目标**：
    1. **前置**：按 D11 决策安装模型（`pwsh scripts/fetch-face-models.ps1`）→ 执行 **R5** 使引擎 `READY` → 断言 `/ai/models` 两模型 `available=true`；用 1 个已知含人脸的样本库执行"人物识别"，得到 `face` 记录（`SUCCEEDED` 且 `person` 非空）；
    2. **V10**：`Move-Item data/models/face/*.onnx data/models/face.bak-v10/`（**不重启**）→ 人物识别 `disabled=true`、聚类 `disabled=false`、`POST /ai:face-cluster` 202 + 新 `taskId` → 任务 `SUCCEEDED`；采 `v10-cluster-without-model.png` + `v10-tasks.json` → **移回文件**并复核 `available=true`；
    3. **V11**：新建空库（`POST /api/v1/libraries`，无 face）→ `POST /ai:face-cluster` 返回 **400 `CA-COM-002`** 且 `GET /api/v1/tasks` **不新增** `FACE_CLUSTER` 成功任务；采 `v11-empty-library.json`；
    4. **V12**：同阈值连续两次（非 force）→ 第一次 `existing=false`、第二次 `existing=true` 且 `taskId` 相同 + 页面弹"已存在同参数聚类结果，是否重新聚类？"；确认后 `force=true` → `taskId` **不同**；采 `v12-existing.png` + `v12-resubmit.json`；
    5. **V13**：`Move-Item` 移走模型 → 页面显示 `MODEL_MISSING` → 移回 → 点"重新检测" → 计时至按钮 `disabled` 由 true 变 false，`elapsedMs ≤ 3000`，且 `performance.getEntriesByType('navigation')[0].type === 'navigate'`（未整页刷新）；采 `v13-recheck.json`。
  - **文件/命令**：`scripts/verify/v-face-status.mjs --only=v13`；`curl`/浏览器 fetch 采任务接口
  - **验收**：AC-F5、AC-F6、AC-F7、AC-F11、AC-F12
  - **验证**：V10、V11、V12、V13
  - **备注**：①**必须**用"移走-移回"而非"移除后重启"——H2 内存库重启会清空 `face` 数据，重启构造会自毁前置条件；②若 D11 决定不下载模型 → 本任务整体标 `blocked`，改为执行 T61 单测并在 `verification.md` 如实标注"页面链路未验证"；③V11 的空库用 API 创建，不删除既有库。

- [ ] **T72 【必改｜S｜执行验证】V5（VIEWER 403）+ V17（权限）**
  - **目标**：
    1. 按 D12 决策准备账号（默认建议：通过"用户管理"创建一次性 `viewer_verify` 账号并授予 VIEWER，验证后删除或改密）；
    2. **V5**：VIEWER 登录 `/people` → 两个按钮均 `disabled=true`、`data-reason="FORBIDDEN"`、文本**不含**"模型未安装"；采 `v5-viewer.png` 与 EDITOR 对照截图 `v5-editor.png`；
    3. **V17**：EDITOR 与 VIEWER 登录 `/settings/system` → **无**"组件与工具包"tab；直接请求 `GET /api/v1/system/components` → **403 + `CA-COM-004`**；采 `v17-editor-tabs.png` + 两个 403 JSON。
  - **文件/命令**：`scripts/verify/v-face-unavailable.mjs`（多账号模式，新增 `FACE_USER2/FACE_PASSWORD2` 或 `--user=viewer`）、`curl` 取 403
  - **验收**：AC-F13、AC-S1
  - **验证**：V5、V17
  - **备注**：VIEWER 的 `FORBIDDEN` 优先级高于 `MODEL_MISSING`（`REASON_PRIORITY` 第 3 vs 第 7），因此**无模型时也可测**；DELETE 账号前先采集证据。

- [ ] **T73 【建议｜M｜执行验证】V15 / V20 / V22 / V23（面板细节）**
  - **目标**：
    1. **V15**：面板 7 组件 + 工具包 4 组（5 条），人脸组含 `yunet.onnx` 与 `mobilefacenet.onnx`；采 `v15-panel.png` + DOM JSON；
    2. **V20**：进入 tab 1 次请求、点"重新检测"1 次、静置 60 s 0 次（Network 记录）；`checkedAt` 与"快照"说明可见；采 `v20-network.json`；
    3. **V22**：点击"立即测试"（T59）→ 仅此时调用 `POST /api/v1/storage/backends/{id}:test`，该后端 `lastCheckedAt` 变化；同时证明"重新检测"不触发 `:test`；采 `v22-storage-test.json`；
    4. **V23**：依次切换概览/任务/配置/审计/备份与恢复 → 均正常加载；`/system/info` 与 `/system/metrics/summary` 字段集合与基线 diff 为空。
  - **文件/命令**：`scripts/verify/v-system-components.mjs`；证据 `screenshots/face-status/v15/v20/v22/v23-*`
  - **验收**：AC-S2、AC-S3、AC-S6（反向）、AC-S7、AC-S8、AC-S9、AC-S10、AC-S13
  - **验证**：V15、V20、V22、V23
  - **备注**：V22 依赖 T59；若 T59 未做 → 标 `blocked(功能未实现)`，不得用"手动 curl `:test`"替代（判据是**页面按钮**路径）。

**阶段检查点 CP-P13**
- [ ] **CP-P13【任务链路与页面交互有结论】**
  1. V10~V13、V5、V15、V17、V20、V22、V23 均有截图/JSON 或 `blocked` 说明；
  2. `data/models/face` 恢复到"已安装"或"空"（与 D11 决策一致），且 `/ai/models` 状态与之一致；
  3. 8080 处于 R5 后的正常状态（若执行），5173 PID 仍未变。

---

## 7. P14 归档与收尾

- [ ] **T74 【必改｜S｜执行验证】V18 / V27 脱敏扫描与服务保护收尾**
  - **目标**：①对 `/ai/models`、`/system/components`、两个脚本产出的全部 JSON、两张面板截图做正则扫描：`[A-Za-z]:\\\\`、`\\\\Users\\\\`、`/home/`、`/Users/`、`password`、`token`、`secret`、`Authorization`、`configJson`、`lastError`、`smb://`、`sftp://`、`s3://` → **零命中**；②汇总所有 8080 重启记录，确认 5173 PID 全程 71016；③最终复核 `/ai/models`、`/map/packs`、`/system/components` 三接口；④比对 `web/package.json` 与 `server/pom.xml` 依赖清单无新增（V28）。
  - **文件/命令**：`screenshots/face-status/**`、`web/package.json`、`server/pom.xml`（只读）
  - **验收**：AC-X1、AC-X3、AC-X4
  - **验证**：V18、V26、V27、V28
  - **完成判据**：输出 `v18-mask-scan.txt`（扫描命令 + 命中数=0）与 `v26-pid-table.json`（每批次旧/新 PID）。

- [ ] **T75 【必改｜S｜执行验证】V24 / V25 构建回归**
  - **目标**：`server\mvnw.cmd -f server\pom.xml test` 全量通过且用例数 ≥ CP-P9 记录值；`npm --prefix web run build`（含 `vue-tsc --noEmit`）通过；记录两者输出摘要到 `v24-test.txt` / `v25-build.txt`。
  - **文件/命令**：见上
  - **验收**：AC-X2
  - **验证**：V24、V25
  - **备注**：若为 V13 临时改过前端，必须在此前恢复；构建产物不提交。

- [ ] **T76 【必改｜S｜文档】更新 `verification.md`：把 §4「未执行项」替换为逐项结论**
  - **目标**：为 V1~V28 每行补 `结果（通过/未通过/blocked）+ 证据文件 + 执行时间 + 被测 PID`；新增"§重启记录"表（R1~R5）；新增"§与 design 的偏差处理结果"（B1~B10 逐条对应 T52~T63）；保留"未通过项 + 跟进措施"，**禁止**把 `blocked` 写成"通过"；核对 `doc/16` §317/§320 与 `doc/07` §1344 是否与最终实现一致（不一致则补一段说明）。
  - **文件**：`docs/features/face-cluster-and-system-status/verification.md`、`doc/16-部署与运维手册.md`、`doc/07-技术架构设计.md`（按需）
  - **验收**：AC-X3
  - **验证**：V1~V28（索引表）
  - **备注**：`verification.md` 的旧结论（如"仅 10 次采样最大 52ms"）保留并标注"被 V19 取代"，不删除历史。

**阶段检查点 CP-P14（最终）**
- [ ] **CP-P14【全项有结论 / 服务恢复 / 文档收口】**
  1. V1~V28 每项都有"通过 / 未通过 / blocked + 原因"，无空白；
  2. `screenshots/face-status/` 内含 ≥ 20 个证据文件（截图 + JSON + 扫描输出），正则扫描零命中；
  3. 8080 正常运行（PID 已记录）、5173 PID 仍 71016（全程未重启）；
  4. `verification.md` 已更新，D11~D16 的最终决策与落地状态已列明。

---

## 附录 A：V 编号 → 任务 → 构造方式 → 重启需求 → 证据

| V | 主题 | 任务 | 构造方式（可复现） | 重启 | 证据 |
| --- | --- | --- | --- | --- | --- |
| V1 | 模型未安装 | T67 | 保持 `data/models` 不存在（天然） | 否 | `v1-model-missing.png`、`v1-baseline.json` |
| V2 | 模型文件损坏 | T68 | `data/models/face/` 放两个 300 B 文件 → 重新检测 → 删除 | **否**（实时读文件） | `v2-corrupt-300b.png`、`v2-models.json` |
| V3 | 引擎加载失败 | T69 | `data/tmp/face-corrupt/` 放**两个** >1 KB 随机字节 → R2 | **是（R2）** | `v3-engine-failed.png`、`v3-models.json`、R2 日志 |
| V4 | 功能被关闭 | T70 | R3 启动参数 `--app.ai.face.enabled=false` | **是（R3）** | `v4-disabled.png`、`v4-models.json` |
| V5 | 权限不足 | T72 | VIEWER 账号登录 | 否 | `v5-viewer.png`、`v5-editor.png` |
| V6 | 接口不存在 / 500 | T64 | CDP `Fetch.fulfillRequest` 404 / 500 | 否 | `v6-404.png`、`v6-500.png`、`v6-inject.json` |
| V7 | 后端不可达/超时 | T64 | CDP `Fetch.failRequest('TimedOut')` | 否 | `v7-timeout.png` |
| V8 | 未选择媒体库 | T67 | 需"模型 available + 库为空"（CDP 注入 `/libraries→[]`）；模型缺失时**必然**被 `MODEL_MISSING` 覆盖 | 否（依赖 R5） | `v8-no-library.png`；无法构造时标 `skipped` |
| V9 | 原因优先级唯一 | T67 | VIEWER+无模型；注入 404+无模型 | 否 | `v9-*.png`、DOM 计数 |
| V10 | 聚类不依赖模型 | T71 | 模型已装且已索引 → **移走**模型文件（不重启）→ 聚类 | 否 | `v10-cluster-without-model.png`、`v10-tasks.json` |
| V11 | 聚类空数据 | T71 | 新建空库 → `POST /ai:face-cluster` | 否 | `v11-empty-library.json` |
| V12 | 重复聚类可感知 | T71 | 同阈值两次 + force | 否 | `v12-existing.png`、`v12-resubmit.json` |
| V13 | 重新检测 ≤3 s | T71 | 移走→移回模型 → 点重新检测计时 | 否 | `v13-recheck.json` |
| V14 | 接口表达原因 | T67/T69/T70 | V1/V2/V3/V4 四组响应 + 一致性断言 | 否 | `v14-models.json`（4~6 组） |
| V15 | 7 组件 + 4 组工具包 | T73 | 默认环境进 tab | 否 | `v15-panel.png`、`v15-dom.json` |
| V16 | 四态可构造 | T68/T69 | R2 进程 + `data/tmp/glyph-v16` 增删文件（MISSING/NORMAL/DEGRADED）；UNKNOWN 走 T62 | **是（R2）** | `v16-*.png`、`v16-assert.json` |
| V17 | 权限 | T72 | EDITOR/VIEWER 登录 + 直接请求接口 | 否 | `v17-*.png`、403 JSON |
| V18 | 脱敏 | T74 | 全量证据 + 两接口正则扫描 | 否 | `v18-mask-scan.txt` |
| V19 | 不主动探测 + P95 | T68 | 20 次采样 + `lastCheckedAt` 前后对比 | 否 | `v19-p95.json` |
| V20 | 刷新语义 | T73 | 进入 1 次 / 按钮 1 次 / 静置 60 s | 否 | `v20-network.json` |
| V21 | 单项失败不阻断 | T62 | 单测注入 `map.pack` 抛异常 | 否 | surefire 报告 |
| V22 | 存储显式测试 | T73 | 面板"立即测试"按钮 | 否（依赖 T59） | `v22-storage-test.json` |
| V23 | 既有 5 tab 不回归 | T73 | 逐 tab 切换 + 接口 diff | 否 | `v23-*.png`、`v23-diff.json` |
| V24 | 后端回归 | T75 | `mvnw test` | 否 | `v24-test.txt` |
| V25 | 前端构建 | T75 | `npm run build` | 否 | `v25-build.txt` |
| V26 | 服务保护 | T74 | 重启记录汇总 + 5173 PID | 否 | `v26-pid-table.json` |
| V27 | 证据归档 | T74 | 文件清单 + 凭据扫描 | 否 | `v18-mask-scan.txt` |
| V28 | 无新增依赖 | T74 | 依赖清单 diff | 否 | `v28-deps-diff.txt` |

> **注 1**：`verification.md` §4 把 V2 写成"需重启"，实测 `/ai/models` 每次请求实时读文件，**不需要重启**；本轮以 T68 的实测为准。
> **注 2**：V3 必须两个模型文件同时存在（>1 KB），否则 `FILE_MISSING` 会先命中，拿不到 `ENGINE_FAILED`。
> **注 3**：`NO_LIBRARY` 是优先级最低的原因（第 8）；模型缺失时页面必然显示 `MODEL_MISSING`。因此 V8 只能在"模型可用 + 无库"下成立，不可强行宣称。
> **注 4**：V10/V12/V13 依赖一次真实的"模型就绪 + 已有索引数据"。**不可**用"移除模型后重启"构造：H2 内存库重启会清空 `face` 表，前置条件会被自己破坏。

---

## 附录 B：需用户决策项（D11~D16，附默认建议）

| 编号 | 决策点 | 备选 | 默认建议 | 影响任务 | 不选默认的后果 |
| --- | --- | --- | --- | --- | --- |
| **D11** | 是否接受**真实下载**人脸模型（外网，YuNet ~0.2 MB + `buffalo_sc.zip` ~13 MB；权重为非商业研究许可） | A. 下载到 `data/models/face`（不入仓库）；B. 不下载，页面链路只做单测级验证；C. 用内部镜像/离线包 | **A** | T71（V10/V12/V13）、T68（V8）、R5 | 选 B：V10/V12/V13/V8 只能标 `blocked`，AC-F5/F12/F7 的**页面**证据缺失（仅单测通过） |
| **D12** | 是否创建临时 **VIEWER** 账号用于 403 验证 | A. 建 `viewer_verify`（验证后删除/改密）；B. 复用既有 VIEWER 账号；C. 不建，仅单测覆盖 403 | **A** | T72（V5/V17）、T67（V9） | 选 C：AC-F13/AC-S1 的页面证据缺失 |
| **D13** | 是否接受 T56 的语义修正（显式 `glyph-dir` **不回落** + classpath 兜底） | A. 接受（推荐）；B. 仅加 classpath、保持回落 | **A** | T56、T68（V16）、T69 | 选 B：`MISSING` 在 dev 仍不可构造，V16 只能靠"清空 `web/public/fonts`"（**高风险，禁止**） |
| **D14** | 是否接受 **R1~R4** 共 4 次 8080 重启 | A. 接受，逐次记录 PID；B. 只做 R1，其余延后 | **A** | T69、T70、CP-P12 | 选 B：V3/V4/V16 无法闭环，AC-F2 的"8 类原因可分别构造"不成立 |
| **D15** | 是否抽取 `scripts/verify/lib/cdp.mjs` 并让 `v7-api-404.mjs` 引用（design D8 默认 A） | A. 抽取 + 复跑 v7；B. **不抽取**，新脚本自带骨架，v7 保持原样 | **B（本轮改默认）** | T64、T65 | 选 A：需额外复跑 v7 三轮并证明 `intercepted=3`；本轮以"零回归风险"优先 |
| **D16** | 是否本轮实现面板"立即测试存储"按钮（B9） | A. 实现（推荐）；B. 仅文档说明用手动 `:test` | **A** | T59、T73（V22） | 选 B：V22 判据不成立，AC-S6 反向验证缺页面证据 |

> 说明：D11 涉及第三方权重许可（YuNet 为 MIT；`buffalo_sc` 权重为非商业研究用途），**不得**把模型提交进仓库或随发布物分发；仅落在本机 `data/models/face`（已被 `.gitignore` 覆盖则无需额外配置，执行前需确认）。

---

## 附录 C：为什么新开 `tasks-v2.md` 而不覆盖 `tasks.md`

1. `tasks.md` 已承载 **AC→任务覆盖矩阵（附录 A）** 与"与 design 的差异解释（附录 B）"，是首轮实施的可审计记录；覆盖会丢失这份映射。
2. 本轮 25 个任务（T52~T76）全部是**增量**：7 个偏差修补 + 4 个补测 + 3 个脚本 + 10 个验证执行 + 1 个文档收口。把它们塞回 `tasks.md` 会破坏原有 P1~P7 的阶段边界与检查点。
3. 因此：`tasks.md` = 首轮规划与实施记录（T01~T51）；`tasks-v2.md` = 本轮增量（T52~T76）。两者通过 `verification.md` 的 V 编号对齐，互不覆盖。
4. 若团队只允许单一任务文件，建议在 `tasks.md` 末尾追加"P8~P14 见 `tasks-v2.md`"一行指针，**不要**合并内容。

---

## 附录 D：风险与回滚

| 编号 | 风险 | 等级 | 缓解 | 回滚 |
| --- | --- | --- | --- | --- |
| RV-1 | 4 次 8080 重启期间 5173 连接中断导致页面报错 | 中 | 每次重启前完成记录、重启后用 `waitFor` 轮询三接口；不刷新页面 | 立即按 R4 默认参数重启 |
| RV-2 | V16 误在 `web/public/fonts` 创建临时文件 → Vite `EBUSY` 崩溃（5173 不可逆） | **高** | T56 提供 `glyph-dir` 构造；任务中**明令禁止**触碰 public 目录；执行前 `git status` 确认无该目录改动 | 无法回滚（5173 崩溃后只能由用户重启，故必须预防） |
| RV-3 | V3 只放一个模型文件 → 得到 `FILE_MISSING` 而非 `ENGINE_FAILED`，产生假结论 | 中 | T69 明确"两个文件都要放 >1 KB"；采集前先断言 `/ai/models` 两模型 `reason=ENGINE_FAILED` | 补齐第二个文件后重新 R2 |
| RV-4 | V10 用"移除模型 + 重启"构造 → H2 清空 `face`，任务 400 | 中 | T71 强制"移走-移回、不重启"；执行前先确认 `countByLibraryId>0` | 重新索引（依赖 D11） |
| RV-5 | 改后端代码后未重新打包就重启 → 验证的是旧 jar | **高** | CP-P8 第 1 步强制 `package` + 校验 jar 时间戳；重启记录含"jar mtime" | 重新 package 并按批次重启 |
| RV-6 | 临时账号/模型文件残留 | 低 | T72 验证后删除账号；T70/T74 清理 `data/tmp`；`data/models` 按 D11 决策保留或清空 | 手动清理并在 `verification.md` 记录 |
| RV-7 | 证据泄露凭据/绝对路径 | **高** | 凭据仅来自 env；T74 全量正则扫描；截图不截登录框 | 删除受影响证据并重采 |
| RV-8 | 面板"立即测试"误在"重新检测"中被自动调用 | 中 | T59 明确按钮独立路径；T73 断言 `:test` 仅在点击时出现 | 移除按钮（不影响其他 AC） |

---

## 附录 E：本轮任务总览（T52~T76，25 项）

| 阶段 | 任务号 | 内容 | 类别 |
| --- | --- | --- | --- |
| P8 | T52~T59 | 编排超时/隔离、四态映射 ×3、字形语义、stats/版本、前端 500、立即测试 | 必改 6 / 建议 2 |
| P9 | T60~T63 | 4 个后端测试类补齐 | 必改 4 |
| P10 | T64~T66 | 注入脚本、组件专项脚本、既有脚本增补 | 必改 2 / 建议 1 |
| P11 | T67~T68 | 基线/V1/V8/V9/V14；V2/V10/V16/V19 | 必改 2 |
| P12 | T69~T70 | R2：V3+V16；R3：V4 + R4 恢复 | 必改 2 |
| P13 | T71~T73 | V10~V13；V5/V17；V15/V20/V22/V23 | 必改 2 / 建议 1 |
| P14 | T74~T76 | 脱敏+服务保护、构建回归、verification 收口 | 必改 3 |