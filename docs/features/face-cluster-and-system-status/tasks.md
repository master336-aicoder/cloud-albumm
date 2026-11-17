---
feature_ids: [F-FACE-01, F-SYS-01]
related_features: [F-MAP-01]
topics: [face, ai-model, diagnostics, observability, system-status, toolchain, security]
doc_kind: tasks
created: 2026-11-17
spec: ./spec.md
design: ./design.md
inherits: ../map-place-labels/spec-v2.md
inherits_design: ../map-place-labels/design-v2.md
inherits_verification: ../map-place-labels/verification-v2.md
---

# F-FACE-01 / F-SYS-01 编码任务清单：人物识别可用性诊断 + 系统组件与工具包状态

> **唯一设计依据**：`docs/features/face-cluster-and-system-status/design.md`（默认决策 D1~D10、AC-F1~F14、AC-S1~S13、AC-X1~X4、V1~V28）。
> **需求依据**：`docs/features/face-cluster-and-system-status/spec.md`。
> **继承约定**：`../map-place-labels/spec-v2.md`（服务保护 8080/5173、非假通过验收口径、配置基准=进程工作目录）、`design-v2.md`、`verification-v2.md`（证据归档与脱敏）。
>
> 本文档**只做任务规划，不含业务代码实现**。执行顺序 P1 → P2 → P3 → P4 → P5 → P6 → P7，每阶段末尾设检查点。

---

## 0. 约定、边界与服务保护

### 0.1 标记、复杂度与验收口径

| 标记 | 含义 |
| --- | --- |
| **必改** | 直接决定某条 AC 成立，不可省略 |
| **建议** | 消除漂移 / 提升可观测性 / 降低回归风险，可延后但不建议省略 |
| **可选** | 依赖开放问题决策或后续迭代 |

复杂度：`XS` ≤0.5h，`S` 0.5–1.5h，`M` 1.5–3h，`L` 3–6h（含自测，不含阶段验收）。

验收口径（沿用 F-MAP-01，**禁止假通过**）：
1. "按钮可点击" = DOM `disabled` 为 false，且点击后能发起期望请求；不接受"看起来不灰"。
2. "原因已显示" = 页面存在可见文本，且同时命中"原因分类关键词 + 指引关键词"；不能只靠 `title` 属性。
3. "模型可用" = `/ai/models` 的 `available=true` **且** 引擎状态 READY **且** 实际提交 index 任务能检出 ≥1 张脸；**HTTP 200 不作为可用判据**。
4. "组件正常" = 与该组件在 design §2.4 判定表一致，并有可构造场景复现。

### 0.2 服务保护硬约束（8080 / 5173）

1. **5173 默认不重启、不 kill、不改代理目标与 CORS 白名单**；前端改动由 Vite HMR 生效。全流程 5173 PID 必须前后一致（AC-X1）。
2. **8080 允许重启，但仅限"加载本次后端改动"**，且必须四步：**记录**（`Get-CimInstance Win32_Process` 取 PID 与完整命令行）→ **只停 8080** → 用原启动方式（`scripts/run-dev.ps1`）启动 → 采集后 **恢复并复核**。
3. 每次 8080 重启必须在 `verification-v2` 风格记录中留下：重启前 PID、重启后 PID、时间窗、恢复后 `GET /api/v1/ai/models` 与 `GET /api/v1/map/packs` 的实测结果。**未恢复前禁止推进下一阶段**。
4. 允许重启的阶段与理由：P1（新诊断口径）、P3（聚类 force/existing）、P4（新组件接口）、P6（surefire 仅测试态，不需要重启）。P2/P5 为纯前端，**禁止**重启任何服务。
5. 所有验证的凭据只来自环境变量（`FACE_USER`/`FACE_PASSWORD`），证据截图与 JSON 不得包含口令与 token（AC-X3）。

### 0.3 待确认项（D1~D10）的执行边界

本清单按 design §2.9.2 的**默认建议**规划，凡标注 **【待用户确认】** 的任务执行边界如下：

1. 用户书面确认前，**只允许**：只读核对、`-DryRun` / 临时目录 dry-run、草稿与差异说明（diff 说明，不落盘共享契约）；
2. **禁止**：删除 `/ai/models` 的 `path` 字段、改 `server/pom.xml` 的 surefire、默认值改写 `scripts/fetch-face-models.*`、重构 `scripts/verify/v7-api-404.mjs`、把 `app.system.*` 加入 `ConfigService` 白名单、写审计事件；
3. 用户改选非默认备选时，按任务内"备选路径"执行，**不得混用**两套口径。

| 编号 | 待确认内容 | 本清单默认 |
| --- | --- | --- |
| D1 | `/ai/models` 移除 `path`（不兼容变更） | A：移除，改 `fileName + dirAlias` |
| D2 | 组件状态接口是否写审计 | A：不写 |
| D3 | 工具包"4 组"渲染口径 | A：5 条目按 `groupLabel` 归 4 组 |
| D4 | pmtiles 前端包在 prod/jar 形态判定 | A：`DEGRADED` + "随构建产物打包，版本不可见" |
| D5 | `app.ai.face.*` / `app.system.*` 是否进 `ConfigService` 白名单 | A：不纳入（仅 yml/env） |
| D6 | 测试期固定 `app.ai.face.model-dir` | A：surefire 指向 `target/test-face-models` |
| D7 | 字形探测位置优先级 | A：`app.system.glyph-dir` > `web/public/fonts` > classpath |
| D8 | 是否抽取 `scripts/verify/lib/cdp.mjs` | A：抽取，但必须复跑 v7 证明断言与证据不变 |
| D9 | "已存在同参数结果"是否跨用户 | A：允许（按 library+threshold+full） |
| D10 | `face.model` 文件齐但引擎 FAILED 的组件态 | A：`DEGRADED` |

### 0.4 现状基线（2026-11-17 只读核对，任务执行前需复核）

| 项 | 实测 | 影响 |
| --- | --- | --- |
| `<repo>/data/models` | **不存在**（`data/` 下无 `models`） | 现状必然 `MODEL_MISSING`（C1/V1 的天然场景） |
| `ModelRegistry` | `available()` 校验 size>1024；`info()` 只校验 `isReadable`；`ModelInfo.path` 为绝对路径 | T02/T05/T06 收敛口径 |
| `OnnxFaceEngine.init()` | 失败仅 `log.warn`，无对外状态；文件不可用直接 `return` | T03/T04 补状态出口 |
| `FaceService.cluster()` | 无模型校验、无判空、幂等键无时间因子 | T19/T20 修正 |
| `PeopleView.vue` | 两个按钮与阈值输入共用 `modelsReady`；`loadModels()` 为 `.catch(() => [])` | T14/T15 解耦与原因区 |
| `SystemSettingsView.vue` | 5 个 tab（概览/任务/配置/审计/备份与恢复），`onTabChange` 惰性加载 | T37/T38 新增第 6 个 tab |
| `MapPackService.describe()` | 调用 `sha256()` 全读 65 MB 包；`dir()` 会 `createDirectories` | T24 必须绕开，不得用于探测 |
| `StorageBackendRepository` | 仅基础 JPA 方法，无分组统计 | T25 新增只读分组计数 |
| `server/pom.xml` surefire | 仅有 `app.map.pack-dir=target/test-maps` | T43 追加 model-dir |
| `scripts/fetch-face-models.ps1` | 默认 `server/data/models/face`（与后端读取不一致） | T40/T41 改默认 |
| `scripts/verify/` | 仅 `v7-api-404.mjs` 与 README | T45/T46/T47 新增 |
| `data/maps`、`web/public/fonts`、`data/pmtiles-bin` | 均存在（1 包 / 11 分片 / CLI） | 组件面板的 NORMAL 基线场景 |

### 0.5 任务依赖图

```
T01（只读基线）
  └─> P1（T02→T03→T04→T05→T06→T07→T08；T09 配置；T10 单测）
        └─> P2（T11→T12→T13→T14；T15/T16 文案与复位）
              ├─> P3（T17→T18→T19→T20；T21 单测；T22 口径回归）
              └─> P4（T23→T24/T25/T26/T27→T28→T29→T30→T31/T32/T33；T34 单测）
                    └─> P5（T35→T36→T37→T38；T39 立即测试）
                          └─> P6（T40/T41→T42；T43→T44）
                                └─> P7（T45/T46/T47 → T48 → T49/T50 → T51）
```

依赖硬约束：`T05` 必须先于 `T07/T08`；`T19` 必须先于 `T20`；`T29` 必须先于 `T30`；`T38` 必须先于 `T49/T50` 的页面类断言。

### 0.6 关键约束红线（逐条落到任务）

| 红线 | 落点 |
| --- | --- |
| 探测**不得**调用 `MapPackService.describe()`（会算 65 MB sha256） | T24、T30 |
| 瓦片包探测**不得**调用 `dir()`（会 `createDirectories` 造成 MISSING→NORMAL 假象） | T24 |
| 存储探测**不得**建连、不得调用 `BackendService.runTest()` / `:test` | T25、T30；显式 `:test` 只在 T39 |
| 字形扫描**只读**长度 + 前 4 字节，**上限 256 项**，单次 ≤300 ms | T27 |
| 单项探测 ≤500 ms（`orTimeout`），整体 ≤1800 ms 兜底 | T30 |
| `PathMasker` 为**唯一**掩码实现，其余类不得自行拼接掩码 | T23、T29、T30 |
| `/ai/models` **移除** `path`，改 `fileName + dirAlias`（D1） | T02、T06、T07、T11 |
| 聚类**不依赖**模型可用性（前端仅校验角色 + 媒体库；后端不校验 registry） | T14、T19 |
| `force` 幂等键后缀固定 8 位随机，总键长 ≤96 | T19、T21 |
| 同一时刻只渲染**一条**主原因，优先级固定且只允许追加 | T12、T14 |
| `ai.face` 不得依赖 `system.diagnostics`；`ModelRegistry` 不得依赖 `OnnxFaceEngine` | T02、T03、T05 |

---

## P1 后端模型诊断与接口（AC-F8 / F9 / F10 · V14）

**阶段目标**：把"模型文件事实 + 引擎状态 + 对外原因"收敛为单一事实源，让 `/ai/models` 能表达 `reason` 并脱敏；`face-index` 的拦截与文案指向真实目录。本阶段不新增表、不改算法、不改聚类语义。

- [ ] **T01 【必改｜复杂度 XS】实施前只读基线核对与服务 PID 固定**
  - **目标**：一次性固定 6 项事实：①`<repo>/data/models` 不存在（现状）；②`GET /api/v1/ai/models` 当前返回含绝对 `path` 的 2 条记录；③`data/maps` 包数、`web/public/fonts` 分片数、`data/pmtiles-bin/pmtiles.exe` 存在；④8080/5173 的 PID 与完整命令行；⑤`server/pom.xml` surefire 现状；⑥`scripts/fetch-face-models.ps1/.sh` 当前默认目录。全程只读，不改任何文件。
  - **涉及文件**：`data/models`（不存在）、`server/src/main/resources/application.yml`、`server/pom.xml`、`scripts/fetch-face-models.ps1`、`scripts/fetch-face-models.sh`（只读）；PID 采集用 `Get-CimInstance Win32_Process`
  - **验收标准**：AC-X1（服务保护基线）、AC-F8（现状留证）、AC-S6（组件探测前置事实）
  - **验证方法**：V14 前置、V19 前置、V26
  - **备注**：结论写入验证记录"环境基线"段；未记录 PID 前禁止任何 8080 重启。

- [ ] **T02 【必改｜复杂度 M】`ModelRegistry` 收敛为"文件事实 + 可枚举原因"（唯一文件口径）**
  - **目标**：新增 `ModelReason`（`OK/DISABLED/DIR_MISSING/FILE_MISSING/FILE_TOO_SMALL/UNREADABLE`）与 `ModelFileFacts{exists,readable,sizeBytes,reason,fileName,dirAlias}`；新增 `ModelKind`（`FACE_DETECT/FACE_EMBED`，与 `/ai/models` 的 `kind` 字符串同名映射）与 `fileFacts(ModelKind)`，判定顺序严格按 design §2.4.3（`DISABLED > DIR_MISSING > FILE_MISSING > UNREADABLE > FILE_TOO_SMALL > OK`）；新增 `dirAlias()` 返回固定别名 `<数据根>/models/face`；新增私有 `maskedDir()`（内部使用，不序列化）；`available()` 语义收窄为**文件级**（`enabled && 两文件 ok && size>1024`）；删除 `ModelInfo.path`（D1）。
  - **涉及文件**：`server/src/main/java/com/cloudalbum/ai/face/ModelRegistry.java`（`ModelRegistry`、新增 `fileFacts`/`dirAlias`/`maskedDir`、`available`、`models`/`info`）
  - **验收标准**：AC-F8、AC-F9
  - **验证方法**：V14（6 组文件事实）、V1/V2（页面侧后续）
  - **备注**：`ModelRegistry` **不得**注入 `OnnxFaceEngine`/`FaceEngineStatus`（循环依赖红线）；`fileFacts` 只读 `Files.isDirectory/isExists/isReadable/size`，不读内容；【待用户确认 D1】：确认前只新增字段与内部方法，**不得**删除 `path` 的对外接线（接线由 T06/T07 在确认后执行）。

- [ ] **T03 【必改｜复杂度 XS】新增 `FaceEngineStatus`（无依赖叶子组件，脱敏失败分类）**
  - **目标**：实现进程内单例，仅保存 `EngineState{NOT_ATTEMPTED,READY,FAILED}` 与 `failureCategory`（**只允许**"模型文件格式不合法 / ONNX 运行库不可用 / 资源不足 / 未知"四类字符串）；提供 `markReady()`、`markSkipped()`、`markFailed(Throwable)`（分类后**丢弃**原始 message/stack 文本）、`state()`、`snapshot()`（不可变副本）；**禁止**保存 `Throwable.toString()` 或任何路径。
  - **涉及文件**：`server/src/main/java/com/cloudalbum/ai/face/FaceEngineStatus.java`（新增）
  - **验收标准**：AC-F2（区分"未安装"与"引擎失败"）、AC-F8、AC-S5
  - **验证方法**：V3、V14
  - **备注**：该类为无依赖叶子，供 `OnnxFaceEngine` 写、`FaceModelDiagnosticsService` 读；不得反向依赖 `ModelRegistry`。

- [ ] **T04 【必改｜复杂度 XS】`OnnxFaceEngine.init()` 写入引擎状态并区分"未尝试/失败"**
  - **目标**：注入 `FaceEngineStatus`；`init()` 中 `!registry.available()` → `markSkipped()`（对应 `NOT_ATTEMPTED`，语义"文件不满足所以未尝试"）；加载成功 → `markReady()`；`catch` → `markFailed(e)` 并保留既有 `log.warn`；日志**不得**出现模型绝对路径或用户名；`available()` 语义保持 `detectSession != null && embedSession != null` 不变。
  - **涉及文件**：`server/src/main/java/com/cloudalbum/ai/face/OnnxFaceEngine.java`（`init()`、`available()`）
  - **验收标准**：AC-F2、AC-F8
  - **验证方法**：V3（随机字节模型 → `ENGINE_FAILED`）、V14
  - **备注**：本任务只在初始化路径写状态；**不新增**热加载入口（design R-F5：恢复只能重启，文案需说明）。

- [ ] **T05 【必改｜复杂度 M】新增 `FaceModelDiagnosticsService`（唯一组装点）**
  - **目标**：作为**唯一**同时读取 `ModelRegistry` 与 `FaceEngineStatus` 的类；实现 `List<FaceDtos.ModelStatus> models()`（`available = fileFacts.ok && engine == READY`；文件 OK 但引擎非 READY → `reason=ENGINE_FAILED`）、`boolean ready()`（两模型均 available）、`ModelReason reason()`（取**最高优先级**的不可用原因：`DISABLED > DIR_MISSING > FILE_MISSING > UNREADABLE > FILE_TOO_SMALL > ENGINE_FAILED > OK`）、`String dirAlias()`；保证一致性约束 `available=false ⇒ reason≠OK`、`reason=OK ⇒ available=true`。
  - **涉及文件**：`server/src/main/java/com/cloudalbum/ai/face/FaceModelDiagnosticsService.java`（新增）
  - **验收标准**：AC-F8、AC-F9、AC-S5
  - **验证方法**：V14（含一致性约束断言）、V19 前置
  - **备注**：`ai.face` 不得依赖 `system.diagnostics`；`reason()` 供 `FaceService.index` 的文案与组件面板 `face.model` 共用。

- [ ] **T06 【必改｜复杂度 XS】`FaceDtos` 契约落地：`ModelStatus` + `force` + `existing`**
  - **目标**：新增 `ModelStatus(kind, version, available, reason, fileName, dirAlias, bytes, license)`（**不含 `path`**）；`FaceClusterRequest` 增加 `Boolean force`；`TaskResponse` 增加 `Boolean existing`（`null` 视为 false）；`FaceIndexRequest` 与其余 DTO **不变**；`kind` 未知值不得导致前端报错（前端按字符串容错）。
  - **涉及文件**：`server/src/main/java/com/cloudalbum/ai/face/FaceDtos.java`
  - **验收标准**：AC-F8、AC-F12、AC-F9
  - **验证方法**：V12（`existing` 字段）、V14（响应样例 6 组）
  - **备注**：【待用户确认 D1】确认前只提交 `force/existing` 两个纯新增字段；`ModelStatus` 与 `path` 移除同步等 T07 接线，避免半截契约。

- [ ] **T07 【必改｜复杂度 XS】`FaceController.models()` 改由诊断服务提供并移除绝对路径**
  - **目标**：`models()` 返回 `FaceModelDiagnosticsService.models()`（替换 `ModelRegistry.models()`），保持 `GET /ai/models` 路径不变、保持"仅要求登录"的既有权限（`SecurityConfig` 不改）；`index/cluster` 签名与 `@PreAuthorize` **保持不变**（controller 不承载判定）；如 `ModelRegistry.models()/info()/ModelInfo` 已无引用则删除（单一事实源），否则 `@Deprecated` 并委托。
  - **涉及文件**：`server/src/main/java/com/cloudalbum/ai/face/FaceController.java`（`models()`）；必要时 `ModelRegistry.java`（删除或标注废弃）
  - **验收标准**：AC-F8、AC-F9
  - **验证方法**：V14（响应无 `path`、含 `reason/fileName/dirAlias`）
  - **备注**：【待用户确认 D1】未确认前保留 `path` 但**不得**返回绝对路径（可返回 `dirAlias` 值），确认后再完全移除；全仓已核对仅 `PeopleView` 使用该字段。

- [ ] **T08 【必改｜复杂度 S】`FaceService.index()` 拦截改用诊断口径，文案指向真实目录**
  - **目标**：把 `!registry.available()` 改为 `!diagnostics.ready()`；`COM_006` 文案改为包含"人脸模型不可用（原因：{reason}）"+"执行 `pwsh scripts/fetch-face-models.ps1`"+"目标目录 `<数据根>/models/face`"+"安装后需重启后端"；路径文案**必须**来自 `diagnostics.dirAlias()`，禁止硬编码第二套路径；`index` 幂等键（含当前分钟）**保持不变**。
  - **涉及文件**：`server/src/main/java/com/cloudalbum/ai/face/FaceService.java`（`index()`、构造依赖）
  - **验收标准**：AC-F10、AC-F4（文案侧）、AC-F6（后端侧）
  - **验证方法**：V1（模型缺失时 409 且文案含正确目录/脚本）、V14
  - **备注**：**禁止**在模型不可用时静默提交并产出 0 结果任务（spec 8.1.1-10）；`SYS_003` 并发分支**不引入**（不改变既有并发语义）。

- [ ] **T09 【必改｜复杂度 S】显式化 `app.ai.face.*` 配置并接入 `AppProperties`**
  - **目标**：在 `application.yml` 增加显式 `app.ai.face.model-dir: ./data/models/face` 与 `app.ai.face.enabled: true`（与 `ModelRegistry` 注解默认值一致，不改变 dev/prod 语义；**不得**动 `app.map.pack-dir` 表达式）；`AppProperties` 新增内部类 `Ai`（`face.modelDir/enabled`），保持既有 `Task` 等字段不变；配置**不**加入 `ConfigService` 白名单（D5=A）。
  - **涉及文件**：`server/src/main/resources/application.yml`（`app:` 段）、`server/src/main/java/com/cloudalbum/common/config/AppProperties.java`（新增 `Ai` 内部类）
  - **验收标准**：AC-F4（配置基准同源）、AC-S5（`face.model` 判定可复现）
  - **验证方法**：V1、V4（`--app.ai.face.enabled=false` 场景）、V14
  - **备注**：相对路径基准必须仍是**进程工作目录**（继承约定），不得改为"相对 jar 目录"；`application-dev.yml`/`application-desktop.yml` 无需改动。

- [ ] **T10 【必改｜复杂度 M】新增 `FaceModelDiagnosticsTest`（覆盖 6 组文件事实 × 3 种引擎态）**
  - **目标**：构造目录缺失/单文件缺失/300 B 文件/不可读/正常/`enabled=false` 六组，叠加引擎 `READY/FAILED/NOT_ATTEMPTED`，断言 `reason` 取值、`available` 与 `reason` 的一致性约束、`fileName/dirAlias` 非空且不含盘符与用户名。
  - **涉及文件**：`server/src/test/java/com/cloudalbum/ai/face/FaceModelDiagnosticsTest.java`（新增）
  - **验收标准**：AC-F8、AC-F9
  - **验证方法**：V14（单测即断言载体）
  - **备注**：测试用临时目录（`@TempDir`）或 `@TestPropertySource` 指定，不依赖开发机是否装了模型；断言中**不得**写入真实绝对路径。

**阶段检查点 CP-P1**
- [ ] **CP-P1【编译 / 单测 / 接口 / 服务保护】**
  1. `server/mvnw -f server/pom.xml -DskipTests compile` → BUILD SUCCESS；
  2. `server/mvnw -f server/pom.xml test -Dtest=FaceModelDiagnosticsTest` 通过；
  3. **允许重启一次 8080** 加载新代码（记录 PID → 只停 8080 → 原方式启动），重启后 `GET /api/v1/ai/models` 实测：`available=false`、`reason=DIR_MISSING`（因 `data/models` 不存在）、含 `fileName+dirAlias`、**无绝对路径**；
  4. `GET /api/v1/map/packs` 仍正常（证明未误伤）；`grep` 响应全文无 `[A-Za-z]:\\`、`Users`、`/home/`；
  5. 5173 PID 与 T01 一致（未重启）。

---

## P2 前端原因展示与按钮解耦（AC-F1 / F2 / F3 / F5 / F6 / F7 / F13 / F14 · V1 / V2 / V5~V9 / V13）

**阶段目标**：把"禁用的黑盒"变成"常驻可解释的原因区"，并把人物识别与聚类的可用性**分别**判定。本阶段纯前端，**不重启任何服务**。

- [ ] **T11 【必改｜复杂度 S】`face.ts` 类型切换为 `ModelStatus` 并支持可中断探测**
  - **目标**：`ModelInfo` → `ModelStatus`（新增 `reason: ModelReason`、`fileName`、`dirAlias`；删除 `path`）；导出 `ModelReason` 联合类型（7 值）；`models()` 透传 `signal`（`AbortController` 用）且保持 `silent: true`；`cluster()` 增加可选 `force` 参数；`FaceTask` 增加可选 `existing?: boolean`；**不改** `index/assetFaces/split/reset` 语义。
  - **涉及文件**：`web/src/api/modules/face.ts`
  - **验收标准**：AC-F8、AC-F9、AC-F12
  - **验证方法**：V14（类型与响应一致）、V12（`existing` 透传）
  - **备注**：【待用户确认 D1】确认前保留 `path?: string` 可选字段但**页面不得使用**，确认后删除；`signal` 若 `request` 封装未暴露则通过 axios config 透传，`http.ts` 的 401 刷新与 toast 语义**不得**改动。

- [ ] **T12 【必改｜复杂度 S】新增 `reasonPriority.ts`（8 类原因单一事实源）**
  - **目标**：导出 `REASON_PRIORITY`（固定数组，顺序=`BACKEND_UNREACHABLE > API_MISSING > FORBIDDEN > DISABLED > ENGINE_FAILED > MODEL_CORRUPTED > MODEL_MISSING > NO_LIBRARY`，**只允许追加**）、`REASON_TEXT`（分类名/摘要模板/可执行指引）、`MODEL_REASON_TO_UI`（`ModelReason → ReasonCode|null`）；指引模板中的目录固定为 `<数据根>/models/face`，命令固定为 `pwsh scripts/fetch-face-models.ps1`。
  - **涉及文件**：`web/src/views/people/reasonPriority.ts`（新增）
  - **验收标准**：AC-F2、AC-F3、AC-F13、AC-F14、AC-F4（文案侧）
  - **验证方法**：V1/V2/V5/V6/V7/V8/V9（逐类文案与优先级唯一）
  - **备注**：**禁止**解析后端 `message` 归类；原因判断只能基于 `status`/`code`/`reason` 字段（design §1.2.4）。

- [ ] **T13 【建议｜复杂度 XS】新增 `PeopleActionReason.vue` 常驻原因区组件**
  - **目标**：纯展示组件，`props { reasonCode, title, summary, hint, severity }`；用 `el-alert`（`type` 由 severity 决定）渲染，根节点带 `class="face-reason"` 与 `data-reason="<code>"`，文本同时包含分类关键词与指引；`hint` 用可选择文本（便于复制命令）；**不引入新依赖**。
  - **涉及文件**：`web/src/views/people/PeopleActionReason.vue`（新增）
  - **验收标准**：AC-F1（常驻 DOM 可查询）、AC-F2
  - **验证方法**：V1/V2/V6（DOM `data-reason` 与文本断言）
  - **备注**：若不拆组件（内联到 `PeopleView`），DOM 契约（`class`/`data-reason`）**必须**保留，否则 V 脚本失效。

- [ ] **T14 【必改｜复杂度 L】`PeopleView` 状态机改造：四态探测 + 双动作独立可用性 + 重新检测**
  - **目标**：删除 `modelsReady`（`:33-36`）与阈值输入的共用禁用；新增 `modelState`（`loading/ready/unavailable/probe-failed`）、`modelReason`、`probeError`、`rechecking`；新增 `indexState` 与 `clusterState` 两个 computed（各自 `disabled + reasonCode`）：`indexState` = 角色 → 媒体库 → 探测失败 → 模型不可用；`clusterState` = **仅**角色 + 媒体库（**不引入模型条件**）；新增 `primaryReason`（按 `REASON_PRIORITY` 排序取第一条，**只渲染一条**）；`loadModels()` 改为 `try/catch` 分类（不再 `.catch(() => [])`），400/401/403/404/500/超时分别归类，`5xx`/超时进入 `probe-failed` 并**保留上次 `modelReason`**；新增 `recheck()`（`AbortController` 2500 ms 硬超时 + in-flight 单飞 + 不整页刷新）；模板新增 `<PeopleActionReason>`（`v-if="primaryReason"`）与"重新检测"按钮（`:icon="Refresh"`）；阈值输入绑定 `clusterState.disabled`，人物识别按钮绑定 `indexState.disabled`，聚类按钮绑定 `clusterState.disabled`。
  - **涉及文件**：`web/src/views/people/PeopleView.vue`（`<script setup>` 与 toolbar 模板、`:224-229`）
  - **验收标准**：AC-F1、AC-F2、AC-F5、AC-F6、AC-F7、AC-F13、AC-F14
  - **验证方法**：V1、V2、V5、V6、V7、V8、V9、V13
  - **备注**：`probe-failed` **不得**复用上次 `reason` 作为主原因（防止把网络错误误报为"未安装"）；`401` 不进入原因区（走既有刷新/跳登录）；原因区独立 `.face-reason` 区块，不改 toolbar 结构（降低布局回归风险）。

- [ ] **T15 【必改｜复杂度 S】人物识别/聚类提交路径：失败必复位、错误可读、空数据有提示**
  - **目标**：`recognizePeople()` 与 `clusterFaces()` 在异常路径用 `finally` 复位 `faceRunning`（保证按钮恢复可点击）；`index` 的 `COM_006` 与 `cluster` 的 `COM_002` 分别给出"模型不可用（去修模型）"与"暂无可聚类人脸，请先完成人物识别"的可读文案；`403` 显示"无执行权限（需编辑者及以上）"而非"模型未安装"；**不**把后端原始 `message` 直接透传到原因区。
  - **涉及文件**：`web/src/views/people/PeopleView.vue`（`indexFaces`/`clusterFaces`/`recognizePeople` 的 catch/finally）
  - **验收标准**：AC-F11（空数据语义前端侧）、AC-F13、AC-F4（错误文案不含错误目录）
  - **验证方法**：V5、V11（前端提示与后端 400 一致）、V12
  - **备注**：`recognizePeople()` 内部"索引→等待→聚类"链路的超时提示保留，但**不得**在模型不可用时发起索引（由 `indexState.disabled` 前置拦截）。

- [ ] **T16 【建议｜复杂度 XS】人物页文案与空态去歧义（"索引人脸"→"人物识别"、目录口径统一）**
  - **目标**：空态描述改为"安装本地模型（`pwsh scripts/fetch-face-models.ps1`，目标 `<数据根>/models/face`）后，点击上方'人物识别'"；页面副标题补充"聚类不依赖模型，可单独执行"；全页不出现 `server/data/models/face`。
  - **涉及文件**：`web/src/views/people/PeopleView.vue`（`:217` 副标题、`:249` 空态描述）
  - **验收标准**：AC-F4、AC-F5（用户理解"聚类仍可用"）
  - **验证方法**：V1（文案全文比对）
  - **备注**：与 T12 的指引模板保持**逐字一致**的目录别名与命令。

**阶段检查点 CP-P2**
- [ ] **CP-P2【构建 / 页面 / 原因类 / 服务保护】**
  1. `npm --prefix web run build`（含 `vue-tsc --noEmit`）通过，无新增 `any`；
  2. V1（模型缺失）、V2（300 B 文件）、V5（VIEWER）、V6（注入 404）、V7（注入失败/超时）、V8（无媒体库）、V9（优先级唯一）逐一采集：`.face-reason` 数量恒为 **1**，`data-reason` 与预期一致，按钮 `disabled` 符合预期；
  3. 模型缺失时"聚类"按钮 `disabled=false`（有库、EDITOR 及以上），"人物识别"`disabled=true`（AC-F5 前置）；
  4. 5173 **未重启**（PID 不变），8080 使用 CP-P1 后的进程，未再重启。

---

## P3 重复聚类确认与 `force`（AC-F11 / F12 · V10 / V11 / V12）

**阶段目标**：让"重复点击聚类"可感知：先探测既有同参数任务并返回 `existing=true`，用户确认后以 `force=true` 产生新任务；无脸数据时提交前拦截。**默认行为（非 force）不变**。

- [ ] **T17 【必改｜复杂度 XS】`TaskSubmitter` 新增 `findByIdempotencyKey` 默认实现**
  - **目标**：在接口上新增 `default Optional<TaskRef> findByIdempotencyKey(String key) { return Optional.empty(); }`，保证既有实现类**零改动可编译**；语义"按幂等键只读查询既有任务"。
  - **涉及文件**：`server/src/main/java/com/cloudalbum/common/task/TaskSubmitter.java`
  - **验收标准**：AC-F12
  - **验证方法**：V12（预探测命中/未命中）
  - **备注**：接口层用默认方法而非抽象方法，避免影响其它实现。

- [ ] **T18 【必改｜复杂度 S】`InMemoryTaskEngine` 覆盖 `findByIdempotencyKey`（复用仓库查询）**
  - **目标**：覆盖 `findByIdempotencyKey`，委托 `taskRepository.findByIdempotencyKey` 并映射为 `TaskRef(id, status.name())`；**不改** `submit()` 的命中行为、`shutdown()`、worker 循环与 `afterCommit` 入队逻辑。
  - **涉及文件**：`server/src/main/java/com/cloudalbum/system/task/InMemoryTaskEngine.java`（新增覆盖方法）
  - **验收标准**：AC-F12
  - **验证方法**：V12
  - **备注**：`stats()` 留到 P4（T26），本任务只做查询能力，避免一次改动过大。

- [ ] **T19 【必改｜复杂度 L】`FaceService.cluster()`：判空 + 基础键抽取 + `force` 后缀 + `existing` 探测**
  - **目标**：①`faceRepository.countByLibraryId(libraryId) == 0` → 抛 `COM_002`（400 语义）"暂无可聚类人脸，请先完成人物识别"；②把幂等键抽为 `clusterKey(libraryId, threshold, full)`（`face-cluster:{lib}:{thr}:{full}`）；③`force=true` → 键追加 `":" + UUID 前 8 位`，**总键长 ≤96**（`TaskEntity` 列约束）；④非 force 时先 `findByIdempotencyKey(baseKey)` 探测，命中直接返回 `TaskResponse(id, status, true)`（**不提交**）；⑤未命中按基础键提交并返回 `existing=false`；⑥`force` **不改变** `threshold/full` 语义；⑦`registry` 依赖从 `cluster()` 路径**移除**（聚类不依赖模型）。
  - **涉及文件**：`server/src/main/java/com/cloudalbum/ai/face/FaceService.java`（`cluster()`、私有 `clusterKey()`）
  - **验收标准**：AC-F11、AC-F12、AC-F5（后端不校验模型）
  - **验证方法**：V10（模型缺失可聚类）、V11（空数据 400）、V12（两次提交/force 新 id）
  - **备注**：判空 + 预探测 + 提交**不得**包在同一写事务里（预探测只读，提交自带 `afterCommit` 入队）；不引入 `SYS_003`；`payload` 仍保留 `threshold/full`。

- [ ] **T20 【必改｜复杂度 S】前端：`existing` 二次确认与 `force=true` 重提**
  - **目标**：`clusterFaces()` 首次提交后：若 `task.existing === true` 且 `status === 'SUCCEEDED'` → `ElMessageBox.confirm('已存在同参数聚类结果，是否重新聚类？')`，确认后以 `force=true` 重提并展示新 `taskId`；若 `existing=true` 且 `QUEUED/RUNNING` → 提示"已有聚类任务进行中 #id"（不重复提交）；取消则不发请求；`force` 提交后按钮 loading 复位。
  - **涉及文件**：`web/src/views/people/PeopleView.vue`（`clusterFaces()`）、`web/src/api/modules/face.ts`（`cluster(..., force)` 已在 T11）
  - **验收标准**：AC-F12
  - **验证方法**：V12（截图 + 两次响应 JSON）
  - **备注**：**不得**静默返回旧任务（spec 8.1.1-9）；确认框文案固定，便于 V12 断言。

- [ ] **T21 【必改｜复杂度 M】新增 `FaceClusterIdempotencyTest`（键长 / force / 空数据）**
  - **目标**：断言：①同参数两次（非 force）第二次 `existing=true` 且同 `taskId`；②`force=true` 两次必得**不同** `taskId`；③`force` 键总长 ≤96（含最长 libraryId 场景）；④空库 → `COM_002` 且**不新增**任务；⑤模型缺失不影响 `cluster` 成功（若环境无模型）。
  - **涉及文件**：`server/src/test/java/com/cloudalbum/ai/face/FaceClusterIdempotencyTest.java`（新增）
  - **验收标准**：AC-F11、AC-F12、AC-F5
  - **验证方法**：V11、V12（单测即自动化载体）
  - **备注**：测试需构造 `libraryId` 与 `face` 记录；不得依赖真实模型文件。

- [ ] **T22 【必改｜复杂度 S】聚类口径回归：任务列表不出现"成功但 0 人脸"的新任务**
  - **目标**：在模型缺失 + 库内有已索引人脸的场景下提交聚类，确认 202 且任务最终 `SUCCEEDED`；在空库场景确认 400 且 `GET /api/v1/tasks` **不新增** `FACE_CLUSTER` 成功任务；记录两次请求的 `taskId/status/existing` 证据。
  - **涉及文件**：只读核对 `FaceService`/`FaceClusterTaskHandler`/`/api/v1/tasks`（无代码改动，除 T19 已改）
  - **验收标准**：AC-F11、AC-F5
  - **验证方法**：V10、V11、V12
  - **备注**：V10 的"模型缺失 + 已有已索引人脸"需要先在**有模型时**完成一次索引，再移除模型并重启 8080（遵循 0.2 重启规则）；若无模型可用，则用已有开发数据构造，并在证据中说明前置条件。

**阶段检查点 CP-P3**
- [ ] **CP-P3【编译 / 单测 / 接口 / 服务保护】**
  1. `server/mvnw -f server/pom.xml test -Dtest=FaceClusterIdempotencyTest` 通过；
  2. **重启一次 8080**（记录 PID）后实测 `POST /api/v1/ai:face-cluster`：第一次 `existing=false`；第二次 `existing=true` 且同 `taskId`；`force=true` 返回新 `taskId`；
  3. 空库返回 400 `CA-COM-002`，任务列表无新增 0 结果聚类任务；
  4. 恢复后 `GET /api/v1/map/packs` 与 `GET /api/v1/ai/models` 正常；5173 PID 不变。

---

## P4 组件状态后端接口（AC-S1 ~ S8 / S11 / S12 · V15 后端侧 / V16 / V17 / V19 / V21）

**阶段目标**：新增只读 `GET /api/v1/system/components`，一次返回 7 个组件 + 5 个工具包条目（前端归 4 组），四态可区分、单项隔离、硬超时、全字段脱敏。**不新增表、不建连、不读整包、不重建 ONNX 会话**。

- [ ] **T23 【必改｜复杂度 M】新增 `PathMasker`（唯一掩码实现）**
  - **目标**：实现 `maskPath(Path)`（数据根内 → `<数据根>/<相对路径>`；前端资源 → `<前端资源>/<相对路径>`；工具二进制 → `<工具>/<文件名>`；无法归类 → `<数据根>/<仅文件名>`）、`maskText(String)`（连接串只留协议名；异常只留分类如"连接超时"）、`dataRootAlias()`；路径基准来自 `app.cache-dir` / `app.upload-dir` 的父级或 `APP_DATA_DIR`（**进程工作目录**语义）。
  - **涉及文件**：`server/src/main/java/com/cloudalbum/system/diagnostics/PathMasker.java`（新增）
  - **验收标准**：AC-F9、AC-S8
  - **验证方法**：V18（响应全文正则扫描）、V14
  - **备注**：**单一实现红线**——`SystemComponentsService`/`ToolchainProbe` 等**不得**自行拼接掩码；`/ai/models` 的 `dirAlias` 由 `ModelRegistry.dirAlias()` 常量提供，不反向依赖本类（依赖方向约束）。

- [ ] **T24 【必改｜复杂度 M】`MapPackService.scanHeaderFacts()`：只读包头、不算哈希、不建目录**
  - **目标**：新增 `List<PackFacts> scanHeaderFacts()`（`PackFacts{name,sizeBytes,parsable,minZoom,maxZoom}`）；使用**独立只读目录解析**（`Path.of(packDir).toAbsolutePath().normalize()`，**不得**调用 `dir()`）；`Files.isDirectory` 不存在返回空列表；`Files.list` 过滤 `.pmtiles`、字典序排序、**上限 16**；每包只 `Files.size()` + `PMTilesReader.readHeader()`（127 B），失败置 `parsable=false`；`describe()`/`list()`/`sha256()` **保持不动**。
  - **涉及文件**：`server/src/main/java/com/cloudalbum/geo/service/MapPackService.java`（新增 `scanHeaderFacts`、`PackFacts`）
  - **验收标准**：AC-S5（瓦片包四态）、AC-S6（不建连/低开销）、性能 AC（≤50 ms/项）
  - **验证方法**：V16（包存在但不可解析 → `DEGRADED`）、V19（P95 与 `durationMs`）
  - **备注**：**红线**：调用 `describe()` 会计算 65 MB sha256，禁止；调用 `dir()` 会创建目录导致 MISSING→NORMAL 假象，禁止。

- [ ] **T25 【必改｜复杂度 XS】`StorageBackendRepository.countGroupByStatus()`（只读分组，不建连）**
  - **目标**：新增 `@Query("select b.status, count(b) from StorageBackend b group by b.status") List<Object[]> countGroupByStatus()`；不加载 `configJson`、不触发连接、不改实体与既有方法。
  - **涉及文件**：`server/src/main/java/com/cloudalbum/storage/repository/StorageBackendRepository.java`
  - **验收标准**：AC-S6（`lastCheckedAt` 不变）、AC-S5（存储四态）
  - **验证方法**：V19（调用前后 `lastCheckedAt` 全等）、V22（反向：仅"立即测试"会变）
  - **备注**：**禁止**在探测链路调用 `BackendService.runTest()` / `POST /storage/backends/{id}:test`。

- [ ] **T26 【必改｜复杂度 S】`InMemoryTaskEngine.stats()` + `TaskEngineStats`**
  - **目标**：新增 `TaskEngineStats{workers,queued,running,failed,maxAttempts,runningFlag}` 与 `stats()`（workers=`props.getTask().getWorkers()`、queued=`queue.size()`、running=`countByStatus(RUNNING)`、failed=`countByStatus(FAILED)`、maxAttempts）；只读，不改变 worker 循环与队列行为。
  - **涉及文件**：`server/src/main/java/com/cloudalbum/system/task/InMemoryTaskEngine.java`（`stats()`）、`server/src/main/java/com/cloudalbum/system/diagnostics/TaskEngineStats.java`（新增 record，归属以不破坏模块方向为准）
  - **验收标准**：AC-S5（任务引擎四态：workers=0 → MISSING；failed≥10/queued≥workers×10 → DEGRADED）
  - **验证方法**：V16（任务引擎状态构造）、V21（探测异常 → UNKNOWN）
  - **备注**：`stats()` 中 `queue.size()` 与计数查询均为内存/轻量操作；不新增缓存。

- [ ] **T27 【必改｜复杂度 L】新增 `GlyphShardInspector`（三级位置 + 合法性口径 + 上限 256）**
  - **目标**：实现 `GlyphScan scan()` 返回 `{total, valid, invalid, source, truncated}`；位置优先级 **①`app.system.glyph-dir`（非空）→ ②`web/public/fonts/Noto Sans Regular`（存在即用，dev 实际读取源）→ ③classpath `static/fonts/*/*.pbf`（`PathMatchingResourcePatternResolver` 兜底）**；合法性口径与 F-MAP-01 同源：命名 `^(\d+)-(\d+)\.pbf$` 且 `start%256==0` 且 `end==min(start+255,65535)`、长度 `≥1024`、首字节 `≠0x3C`（建议同时接受 `0x0A/0x1A`）；只读 `length` 与前 4 字节；**最多 256 项**，超限按字典序取前 256 并置 `truncated=true`。
  - **涉及文件**：`server/src/main/java/com/cloudalbum/system/diagnostics/GlyphShardInspector.java`（新增）、`server/src/main/java/com/cloudalbum/system/diagnostics/GlyphScan.java`（record）
  - **验收标准**：AC-S5（字形四态）、AC-F4（dev/prod 两形态判定）
  - **验证方法**：V16（0 字节同名分片 → `DEGRADED`；全部移走 → `MISSING`；恢复 → `NORMAL`）、性能（≤300 ms）
  - **备注**：**public 优先**是硬约束（classpath 优先会读到 `target/classes` 旧产物导致状态漂移，design R-6）；`source` 必须暴露 `config/public/classpath` 便于断言。

- [ ] **T28 【必改｜复杂度 S】新增 `ToolchainProbe`（5 条目 / 4 组判定）**
  - **目标**：实现 5 个条目：`toolchain.face.yunet`、`toolchain.face.embed`（复用 `ModelRegistry.fileFacts`，NORMAL=`>1 KB`，DEGRADED=`存在但 ≤1 KB`，MISSING=`不存在`）、`toolchain.pmtiles.cli`（存在 + `size>0` + `Files.isExecutable`）、`toolchain.font.glyph`（**复用同一次 `GlyphScan`**，不重复扫描）、`toolchain.pmtiles.web`（读 `package.json` 的 `version` 字段；prod 无磁盘包但 jar 内有 `classpath:static/index.html` → `DEGRADED` + "随构建产物打包，版本不可见"，D4=A）；每条 `groupLabel` 按 D3=A 标注（人脸模型文件 / PMTiles CLI / 字形分片 / pmtiles 前端包）。
  - **涉及文件**：`server/src/main/java/com/cloudalbum/system/diagnostics/ToolchainProbe.java`（新增）
  - **验收标准**：AC-S3（4 组 + 两个模型文件分别显示）、AC-S7（缺失项指引）
  - **验证方法**：V15（toolchain 5 条、4 组）、V18（脱敏）
  - **备注**：**禁止**执行 `pmtiles --version`（58 MB 二进制不进请求链路，Q4=A）；`package.json` 只解析 `version`，不反序列化依赖树。

- [ ] **T29 【必改｜复杂度 S】新增 `SystemComponentsDtos`（稳定字段与键序）**
  - **目标**：定义 `ComponentItem{id,group,groupLabel,name,status,summary,detail,hint,durationMs}` 与 `SystemComponents{components,toolchain,checkedAt,snapshotNote}`；`ComponentStatus` 四态；`detail` 用 `LinkedHashMap` 保证键序稳定（幂等可 diff）；`summary ≤120` 字符；`hint` 在 `status != NORMAL` 时非空；`id` 只允许小写字母/数字/点/下划线。
  - **涉及文件**：`server/src/main/java/com/cloudalbum/system/diagnostics/SystemComponentsDtos.java`（新增）
  - **验收标准**：AC-S2、AC-S3、AC-S10
  - **验证方法**：V15（字段与条目数）、V20（`checkedAt` 渲染）
  - **备注**：`detail` 值只允许 `Number/Boolean/String(≤64)`；键名固定（`total/valid/invalid/workers/queued/running/failed/online/offline/unknown/bytes/queryMs/source`），只追加。

- [ ] **T30 【必改｜复杂度 L】新增 `SystemComponentsService`（并行 + 逐项隔离 + 硬超时 + 统一脱敏）**
  - **目标**：`probe()` 固定顺序提交 **7 组件 + 5 工具包条目**；每项 `supplyAsync` + `orTimeout(500 ms)` + 独立 `try/catch`（失败 → `status=UNKNOWN` + `hint` 非空，**不影响其余项**）；整体 `orTimeout(1800 ms)` 兜底后按声明顺序组装（超时项 `UNKNOWN`）；`font.glyph` 与 `toolchain.font.glyph` **共享一次扫描结果**；`checkedAt` 只取一次；所有字段组装前过 `PathMasker`；判定表严格按 design §2.4.1（含：`database` 摘要必须含"内存库/重启需重扫"；`storage.backend` 摘要必须含"仅反映上次检测结果"；`face.model` MISSING 必须提示"聚类仍可用"；`face.model` 文件齐但引擎非 READY → `DEGRADED`（D10=A））。
  - **涉及文件**：`server/src/main/java/com/cloudalbum/system/diagnostics/SystemComponentsService.java`（新增；含 `backend/database/face.model/map.pack/font.glyph/task.engine/storage.backend` 七个探测分支）
  - **验收标准**：AC-S2~S8、AC-S11、AC-S12、AC-S6
  - **验证方法**：V15、V16、V19、V21、V22
  - **备注**：`database` 用轻量只读查询 + 计时（≥1 s → `DEGRADED`；抛异常 → `MISSING`；>500 ms 被单项超时截断 → `UNKNOWN`）；`backend` 恒 `NORMAL`；**禁止**服务端缓存（避免"重新检测"返回旧快照）。

- [ ] **T31 【必改｜复杂度 XS】`SystemController` 新增 `GET /system/components`（OWNER/ADMIN）**
  - **目标**：新增映射 `@GetMapping("/system/components")` + `@PreAuthorize("hasAnyRole('OWNER','ADMIN')")`，注入 `SystemComponentsService`，返回 `ApiResponse<SystemComponents>`；`summary()/info()`、`/audit-logs`、`/configs` **零变更**；**不写审计**（D2=A）。
  - **涉及文件**：`server/src/main/java/com/cloudalbum/system/api/SystemController.java`
  - **验收标准**：AC-S1（接口 403/200）、AC-S13（既有契约不变）
  - **验证方法**：V17（EDITOR/VIEWER → 403 + `CA-COM-004`）、V23（既有接口 diff）
  - **备注**：403 错误码沿用全局 `COM_004`，不新增错误码；错误响应不得含路径。

- [ ] **T32 【建议｜复杂度 XS】版本单一事实源 `AppVersion.CURRENT`**
  - **目标**：新增 `AppVersion.CURRENT = "0.1.0"`，`SystemController.info()` 与组件面板 `backend.version` 共用；不改变 `/system/info` 响应字段集合（`name/version/runtime`）。
  - **涉及文件**：`server/src/main/java/com/cloudalbum/system/api/AppVersion.java`（新增）、`server/src/main/java/com/cloudalbum/system/api/SystemController.java`（`info()`）
  - **验收标准**：AC-S13（字段集合不变）、R-S6（避免两处版本漂移）
  - **验证方法**：V23（接口 diff）
  - **备注**：`runtime` 仍为 `"H2 in-memory"` 字面值，不得改为动态探测（避免行为变化）。

- [ ] **T33 【必改｜复杂度 S】显式化 `app.system.*` 探测配置**
  - **目标**：`application.yml` 新增 `app.system.glyph-dir: ""`、`app.system.pmtiles-cli: data/pmtiles-bin/pmtiles.exe`、`app.system.pmtiles-web-pkg: web/node_modules/pmtiles/package.json`、`app.system.probe-timeout-ms: 500`；`AppProperties` 新增内部类 `SystemProbe`（上述四值），既有字段不变；配置**不**进 `ConfigService` 白名单（D5=A）。
  - **涉及文件**：`server/src/main/resources/application.yml`、`server/src/main/java/com/cloudalbum/common/config/AppProperties.java`
  - **验收标准**：AC-S5、AC-F4（路径同源）
  - **验证方法**：V15（CLI/pmtiles 包可判定）、V16
  - **备注**：相对路径基准仍是**进程工作目录**；`glyph-dir` 为空时走 T27 的 public/classpath 兜底。

- [ ] **T34 【必改｜复杂度 L】后端单测：`SystemComponentsApiTest` + `PathMaskerTest`**
  - **目标**：`SystemComponentsApiTest`：OWNER 200 + `components=7` + `toolchain=5`（4 组）+ 四态文本 + `checkedAt` 共享 + 响应正则无敏感词 + `storage.lastCheckedAt` 前后不变 + 让 `map.pack` 探针抛异常时该项 `UNKNOWN` 其余正常（HTTP 仍 200）+ EDITOR/VIEWER 403；`PathMaskerTest`：Windows/Unix 路径、含用户名路径、连接串、异常文本的掩码结果。
  - **涉及文件**：`server/src/test/java/com/cloudalbum/system/SystemComponentsApiTest.java`（新增）、`server/src/test/java/com/cloudalbum/system/PathMaskerTest.java`（新增）
  - **验收标准**：AC-S1、AC-S2、AC-S3、AC-S4、AC-S6、AC-S8、AC-S11
  - **验证方法**：V17、V18、V19、V21（单测即自动化载体）
  - **备注**：脱敏正则集合固定为：`[A-Za-z]:\\\\`、`\\\\Users\\\\`、`/home/`、`/Users/`、`password`、`token`、`secret`、`Authorization`、`configJson`、`lastError`、`smb://`、`sftp://`、`s3://`。

**阶段检查点 CP-P4**
- [ ] **CP-P4【编译 / 单测 / 接口 / 性能 / 服务保护】**
  1. `server/mvnw -f server/pom.xml test -Dtest=SystemComponentsApiTest+PathMaskerTest` 通过；
  2. **重启一次 8080**（记录 PID）后：`GET /api/v1/system/components` 返回 `components=7`、`toolchain=5`；`backend` 与 `database` 为 `NORMAL`，`face.model=MISSING` 且摘要含"聚类仍可用"，`map.pack`/`font.glyph` 为 `NORMAL`，`storage.backend` 摘要含"仅反映上次检测"；
  3. 响应全文正则扫描**零命中**敏感词；无 `path`/`configJson`/`lastError`；
  4. 连续调用 20 次：`checkedAt` 变化但条目顺序与 id 集合不变（幂等）；`durationMs` 全部 ≤500；P95 ≤2000 ms；
  5. 调用前后所有存储后端 `lastCheckedAt` 不变（未主动探测）；
  6. `GET /api/v1/system/info`、`/system/metrics/summary` 字段集合未变；5173 PID 不变。

---

## P5 系统设置前端 tab（AC-S1 ~ S13 · V15 / V16 / V17 / V20 / V22 / V23）

**阶段目标**：在系统设置新增"组件与工具包"tab，渲染四态（颜色 + 文本双通道）、检测时间与快照说明、缺失项指引、手动重新检测，并保持既有 5 个 tab 与轮询行为不变。纯前端，**不重启服务**。

- [ ] **T35 【必改｜复杂度 XS】前端类型：`ComponentStatus` / `SystemComponentItem` / `SystemComponents`**
  - **目标**：在 `types.ts` 新增三组类型（`group: 'component' | 'toolchain'`、`detail?: Record<string, number|boolean|string>`、`hint?`、`durationMs?`）；不改动既有 `SystemInfo` 等类型。
  - **涉及文件**：`web/src/api/types.ts`
  - **验收标准**：AC-S2、AC-S3
  - **验证方法**：V15（DOM 渲染字段齐全）
  - **备注**：`status` 用联合类型而非 `string`，保证 `vue-tsc` 能捕获拼写错误。

- [ ] **T36 【必改｜复杂度 XS】`systemApi.components()` 客户端方法**
  - **目标**：新增 `components(): Promise<SystemComponents>`，`request.get('/system/components', { silent: true })`（403/404/超时由页面自渲染，不弹全局 toast）。
  - **涉及文件**：`web/src/api/modules/system.ts`
  - **验收标准**：AC-S1、AC-S9
  - **验证方法**：V20（Network 计数：进入 1 次、按钮 1 次、静置 0 次）
  - **备注**：**禁止**轮询；不新增拦截器逻辑。

- [ ] **T37 【必改｜复杂度 M】`SystemSettingsView` 新增 tab 与惰性加载**
  - **目标**：在 `<el-tabs>` 内新增 `<el-tab-pane label="组件与工具包" name="components">`（置于"备份与恢复"之前或之后，保持既有 5 个 tab 的位置与权限条件不变）；`onTabChange()` 增加 `if (tab === 'components' && !componentsLoaded.value) void loadComponents()`；**不改** `taskStore.startPolling(5000)` 与既有 tab 的加载时机；tab 可见性依赖路由 `MANAGE_SYSTEM`（不改路由）。
  - **涉及文件**：`web/src/views/settings/SystemSettingsView.vue`（`onTabChange` `:223-227`、tabs 模板 `:255-400`）
  - **验收标准**：AC-S1（ENTRY）、AC-S9、AC-S13
  - **验证方法**：V17（EDITOR/VIEWER 无入口）、V20（进入触发 1 次）、V23（既有 tab 不回归）
  - **备注**：不引入新 tab 框架；`el-tabs` 的 `@tab-change` 已在用，按同一模式扩展。

- [ ] **T38 【必改｜复杂度 L】新增 `SystemComponentsPanel.vue`（四态 + 4 组 + 快照 + 指引 + 重新检测）**
  - **目标**：①顶部"重新检测"按钮 + 检测时间（`checkedAt` 本地化渲染）+ `snapshotNote` 文本；②两个区块：`components`（7 条）与 `toolchain`（按 `groupLabel` 归 4 组，人脸组内 2 条）；③四态徽标 = `el-tag` **颜色 + 中文文本**（正常/降级/缺失/未知）+ `data-status`；④`status != NORMAL` 时渲染 `hint`（可复制命令）；⑤接口 404 → 面板内提示"状态接口不可用（后端版本过低）"，不影响其他 tab；⑥单项 `UNKNOWN` 正常渲染为"未知/检测失败"并保留其余 6 项；⑦"重新检测"期间按钮 loading，重复点击不产生并发请求。
  - **涉及文件**：`web/src/views/settings/SystemComponentsPanel.vue`（新增）
  - **验收标准**：AC-S2、AC-S3、AC-S4、AC-S5、AC-S7、AC-S8、AC-S10、AC-S11、AC-S12
  - **验证方法**：V15、V16、V20、V21
  - **备注**：文本与颜色**双通道**（不能只靠颜色）；页面**不得**渲染任何绝对路径（后端已脱敏，前端也不得拼 `path`）；`database` 的"内存库/重启需重扫"与 `storage` 的"仅反映上次检测"必须在摘要中可见（AC-S12 / R-S4）。

- [ ] **T39 【建议｜复杂度 S】面板"立即测试存储"（显式触发既有 `:test`）**
  - **目标**：在存储组件行提供"立即测试"按钮，调用既有 `storageApi.test(id)`（仅 OWNER/ADMIN 页面内可用），成功后局部刷新面板并提示"已更新检测时间"；**不得**在进入 tab 或"重新检测"时自动调用。
  - **涉及文件**：`web/src/views/settings/SystemComponentsPanel.vue`、`web/src/api/modules/storage.ts`（复用既有 `test`）
  - **验收标准**：AC-S6（反向验证：只有显式操作会改变 `lastCheckedAt`）
  - **验证方法**：V22
  - **备注**：Q5=A+C 的显式触发部分；若目标 `storage.ts` 无 `test` 方法，则按既有后端 `POST /storage/backends/{id}:test` 补一个客户端方法，**不改**后端。

**阶段检查点 CP-P5**
- [ ] **CP-P5【构建 / 页面 / 权限 / 刷新语义】**
  1. `npm --prefix web run build`（含 `vue-tsc --noEmit`）通过；
  2. V15：tab 内 7 个组件条目 + 工具包 4 组（5 条），人脸组含 `yunet.onnx` 与 `mobilefacenet.onnx`；
  3. V16：临时构造字形 `DEGRADED`（0 字节同名分片）与 `MISSING`（全部移走）、恢复 `NORMAL`，三种状态文本与颜色均不同；构造后**必须复原** `web/public/fonts` 并复核 11 分片；
  4. V17：EDITOR/VIEWER 无 tab 入口且直接请求接口 403；
  5. V20：进入 tab 1 次请求、点"重新检测"1 次、静置 60 s 0 次；
  6. V23：概览/任务/配置/审计/备份与恢复均可正常加载；
  7. 5173 PID 不变（HMR 生效），8080 使用 CP-P4 后的进程。

---

## P6 脚本路径与测试解耦（AC-F4 · AC-X2 · V13 / V24）

**阶段目标**：让安装脚本默认写入目录与后端读取目录**同源**，并把测试与开发机"是否装了模型"解耦。本阶段不改运行期 Java 逻辑（除 `pom.xml` 测试配置），**不重启服务**。

- [ ] **T40 【必改｜复杂度 M】`fetch-face-models.ps1` 默认目录与安装后校验**
  - **目标**：`param` 默认改为 `""`，解析优先级 `-ModelDir`（显式）→ `$env:APP_DATA_DIR/models/face` → `data/models/face`；相对路径以**仓库根**为基准归一为绝对路径；安装后逐文件输出：`file=`、`bytes=`、`sha256=`、`target=`（目标绝对路径）、`runtime-dir=`（后端 `model-dir` 默认解析结果，cwd=仓库根）、`consistent=true|false`；任一文件 `≤1024 B` → 输出"文件不完整（疑似 LFS 指针/截断）"并**非 0 退出**；结束保留"需重启后端"提示。
  - **涉及文件**：`scripts/fetch-face-models.ps1`
  - **验收标准**：AC-F4、AC-S7（缺失项指引命令可用）
  - **验证方法**：V13 前置（不下载）、AC-F4 全仓检索
  - **备注**：**禁止**在验证中真实执行下载；用 `-DryRun` 或临时目录 + 已存在占位文件核对输出字段；不改下载 URL 与解压逻辑；`server/data/models/face` 不再作为默认值（保留为可显式传入的历史位置）。

- [ ] **T41 【必改｜复杂度 M】`fetch-face-models.sh` 与 `.ps1` 逐字同构**
  - **目标**：位置参数默认 `data/models/face`；支持 `APP_DATA_DIR`；输出字段与退出码与 `.ps1` **逐字一致**（`file/bytes/sha256/target/runtime-dir/consistent`）；`≤1024 B` 非 0 退出。
  - **涉及文件**：`scripts/fetch-face-models.sh`
  - **验收标准**：AC-F4
  - **验证方法**：V13（两侧输出一致性）
  - **备注**：两侧必须**同一次提交**；只改一侧会在 AC-F4 检索与输出比对时暴露。

- [ ] **T42 【可选｜复杂度 XS】新增 `scripts/lib/face-model-probe.ps1` 的 `Resolve-FaceModelDir`**
  - **目标**：实现唯一解析函数（`-ModelDir` > `APP_DATA_DIR/models/face` > `data/models/face`，返回绝对路径），供 `fetch-face-models` 与后续诊断脚本共用（与 `map-pack-probe.ps1` 同思路）。
  - **涉及文件**：`scripts/lib/face-model-probe.ps1`（新增）、`scripts/fetch-face-models.ps1`（改为调用该函数）
  - **验收标准**：AC-F4（单一解析源）
  - **验证方法**：V13
  - **备注**：若用户希望 minimize 改动，可跳过本任务；但 T40/T41 内部**不得**出现第二套优先级实现（可接受"脚本内联但语义一致"）。**禁止**在未确认时改动 `run-dev.ps1` 的 cwd 约定。

- [ ] **T43 【必改｜待用户确认 D6｜复杂度 XS】`server/pom.xml` surefire 固定 `app.ai.face.model-dir`**
  - **目标**：在既有 `<systemPropertyVariables>` 中追加 `app.ai.face.model-dir=${project.build.directory}/test-face-models`（与 `app.map.pack-dir=target/test-maps` 并列）；不改 surefire 版本、`useManifestOnlyJar`、`disableClassPathURLCheck` 等既有配置。
  - **涉及文件**：`server/pom.xml`（`maven-surefire-plugin` `:192-198`）
  - **验收标准**：AC-X2（测试不受开发机模型影响）、AC-F8（测试环境 `available=false` 稳定）
  - **验证方法**：V24
  - **备注**：【待用户确认 D6】确认前只允许输出 pom diff 说明；备选 B = 不改 pom，改在测试内 `@TestPropertySource(properties="app.ai.face.model-dir=...")`（等价，需 T10/T21 配合）。

- [ ] **T44 【必改｜复杂度 XS】`TreeAssetApiTest` 既有断言回归核对（不修改断言）**
  - **目标**：确认 `/ai/models` 既有断言（只断言 `available=false`）在移除 `path`、新增 `reason/fileName/dirAlias` 后仍通过；确认 `POST /ai:face-index` 仍返回 409（模型不可用时）；**不修改测试断言**（design T5）。
  - **涉及文件**：`server/src/test/java/com/cloudalbum/api/TreeAssetApiTest.java`（只读核对 `:363-371`）
  - **验收标准**：AC-X2
  - **验证方法**：V24
  - **备注**：若断言依赖 `path` 字段存在，则**先报告冲突**再决定是调整断言（需用户确认）还是保留兼容字段；不得擅自放宽断言。

**阶段检查点 CP-P6**
- [ ] **CP-P6【脚本 dry-run / 全量测试 / 文案检索 / 服务保护】**
  1. `fetch-face-models.ps1 -DryRun`（或临时目录占位）输出包含 6 个字段，`consistent=true`，且不产生网络下载；`.sh` 输出字段与之一致；
  2. `server/mvnw -f server/pom.xml test` 全量通过，用例数**不低于**基线；`TreeAssetApiTest` 未修改即通过；
  3. 全仓 `grep -n "server/data/models/face"` 仅剩说明性/历史/显式参数引用，**无默认值**（AC-F4）；
  4. 页面文案与后端错误消息中的目录均为 `<数据根>/models/face`；
  5. 5173/8080 PID 与本阶段开始时一致（本阶段无需重启）。

---

## P7 文档与回归（V1 ~ V28 · AC-X1 ~ X4）

**阶段目标**：用零依赖 CDP 把 8 类原因、四态、脱敏、刷新语义、服务保护全部自动化/半自动化采集，归档证据，更新运维文档，并给出与设计的一致性结论。

- [ ] **T45 【必改｜复杂度 L】新增 `scripts/verify/v-face-unavailable.mjs`**
  - **目标**：复用 `v7-api-404.mjs` 骨架（浏览器探测 → `--remote-debugging-port=0` → 读 `DevToolsActivePort` → 登录 → `Runtime.evaluate` → 截图 → `finally` 清理）；对 `/api/v1/ai/models` 做**会话内**注入（404 / 403 / 500 / `failRequest` / 延迟 >2500 ms），断言 `.face-reason` 的 `data-reason`、文本关键词、按钮 `disabled` 属性、`.face-reason` 数量恒为 1；覆盖 C1/C2/C5/C6/C7/C8 + 优先级（V9）；凭据来自 `FACE_USER`/`FACE_PASSWORD`，缺失 `exit 3`；证据写入 `screenshots/face-status/`。
  - **涉及文件**：`scripts/verify/v-face-unavailable.mjs`（新增）
  - **验收标准**：AC-F1、AC-F2、AC-F3、AC-F6、AC-F7、AC-F13、AC-F14、AC-X3
  - **验证方法**：V1、V2、V5、V6、V7、V8、V9、V13
  - **备注**：注入只匹配目标 `pathname`，`/auth/**` 与静态资源一律放行；**不得**修改 v7 脚本；证据 JSON 只记录断言与时间，不写凭据。

- [ ] **T46 【必改｜复杂度 L】新增 `scripts/verify/v-system-components.mjs`**
  - **目标**：断言 `components=7`、`toolchain=5`（4 组）、四态文本与 `data-status`、`checkedAt` 与 `snapshotNote` 可见、脱敏正则（同 T34）、刷新语义（Network 计数：进入 1 / 按钮 1 / 静置 60 s 0）、`/system/components` 20 次采样 P95 ≤2000 ms、单项 `durationMs` ≤500 ms、`/ai/models` P95 ≤300 ms、调用前后存储 `lastCheckedAt` 不变；证据写入 `screenshots/face-status/`。
  - **涉及文件**：`scripts/verify/v-system-components.mjs`（新增）
  - **验收标准**：AC-S2 ~ S11、AC-X3
  - **验证方法**：V15、V18、V19、V20、V21
  - **备注**：四态构造（V16）通过文件操作 + `SystemComponentsApiTest` 注入完成，脚本只负责页面断言；**禁止**在脚本内调用 `:test`（除 V22 的显式点击路径）。

- [ ] **T47 【建议｜待用户确认 D8｜复杂度 M】抽取 `scripts/verify/lib/cdp.mjs` 并让 v7 引用**
  - **目标**：从 `v7-api-404.mjs` 抽取 `findBrowser/spawnBrowser/connect/send/evaluate/waitFor/shutdown` 为共享模块，v7 改为引用；抽取后**必须**复跑 `v7-api-404.mjs`（3 轮）证明 `intercepted=3`、`alertCount=1`、`toastCount=0`、证据路径不变（沿用 F-MAP-01 V18）。
  - **涉及文件**：`scripts/verify/lib/cdp.mjs`（新增）、`scripts/verify/v7-api-404.mjs`（改为引用）、`scripts/verify/v-face-unavailable.mjs`、`scripts/verify/v-system-components.mjs`（引用）
  - **验收标准**：AC-X3、F-MAP-01 AC-11（不回归）
  - **验证方法**：V26 前置、v7 复跑
  - **备注**：【待用户确认 D8】确认前**只允许**新增共享模块草稿，**不得**改动 v7；备选 B = 三个脚本各自复制，不动 v7（本任务取消）。

- [ ] **T48 【建议｜复杂度 S】文档更新（安装位置 / 面板读法 / 脚本前置条件）**
  - **目标**：`doc/16-部署与运维手册.md` 新增"人脸模型安装位置 = `data/models/face`（dev）/ `${APP_DATA_DIR}/models/face`（prod）""组件状态面板怎么读（四态 + 快照语义）""存储状态是上次检测结果"；`doc/07-技术架构设计.md` 补"模型可用 = 文件 + 引擎""聚类不依赖模型"；`scripts/verify/README.md` 追加两个新脚本的前置条件、env 变量、证据路径、退出码（0/1/2/3）。
  - **涉及文件**：`doc/16-部署与运维手册.md`、`doc/07-技术架构设计.md`、`scripts/verify/README.md`
  - **验收标准**：AC-F4（文档与配置一致）、AC-X3
  - **验证方法**：AC-F4 全仓检索
  - **备注**：`doc/14` 等历史文档不改；文档中不得出现含用户名的绝对路径。

- [ ] **T49 【必改｜复杂度 L】采集 V1 ~ V14 并归档（原因类 / 交互类）**
  - **目标**：按 V1~V14 逐项构造与采集（C1 目录缺失、C2 300 B、C3 随机字节 + 重启、C4 `enabled=false` + 重启、C5 VIEWER、C6 注入 404、C7 注入失败/超时、C8 无库、V9 优先级、V10 模型缺失可聚类、V11 空库 400、V12 重复聚类与 force、V13 重新检测 ≤3 s、V14 6 组响应）；证据归档 `screenshots/face-status/`，JSON 只含断言与时间戳。
  - **涉及文件**：`screenshots/face-status/`（新增证据目录）、`docs/features/face-cluster-and-system-status/verification.md`（后续验证阶段产物，本任务只产证据）
  - **验收标准**：AC-F1 ~ F14、AC-X3
  - **验证方法**：V1 ~ V14
  - **备注**：V3/V4 需**重启 8080**（记录 PID，阶段末恢复）；V13 需"放入合格模型并重启 → 点击重新检测"，若不下载模型则用已存在的合法 ONNX 的副本，并在证据中说明来源；**禁止**为构造场景修改产品代码。

- [ ] **T50 【必改｜复杂度 L】采集 V15 ~ V28 并归档（组件 / 构建 / 横切）**
  - **目标**：V15（7+4）、V16（四态，含复原）、V17（权限）、V18（脱敏扫描）、V19（P95 + `lastCheckedAt` 不变）、V20（刷新语义）、V21（单项不阻断）、V22（立即测试）、V23（既有 5 tab）、V24（后端全量测试）、V25（前端构建）、V26（服务保护 PID）、V27（证据归档）、V28（无新增依赖）；逐项记录通过/未通过与证据文件名。
  - **涉及文件**：`screenshots/face-status/`、`web/package.json`、`server/pom.xml`（依赖清单只读比对）
  - **验收标准**：AC-S1 ~ S13、AC-X1 ~ X4
  - **验证方法**：V15 ~ V28
  - **备注**：V16 的临时字形文件**必须**清理并复核 `web/public/fonts` 11 分片（Vite 监听 `EBUSY` 风险，参考 F-MAP-01）；V28 的比对基准 = T01 记录的依赖清单。

- [ ] **T51 【必改｜复杂度 S】服务保护收尾与基线对比**
  - **目标**：汇总所有 8080 重启记录（前/后 PID、时间窗、命令、恢复结果），确认 5173 PID 全程不变；确认恢复后 `GET /api/v1/ai/models`、`GET /api/v1/map/packs`、`GET /api/v1/system/components` 均正常；确认未新增运行时依赖；记录"与 design 的差异"与"未通过项 + 跟进措施"。
  - **涉及文件**：验证记录（`verification.md`，P7 之后由验证阶段产出）、`server/pom.xml`、`web/package.json`（只读）
  - **验收标准**：AC-X1、AC-X3、AC-X4
  - **验证方法**：V26、V27、V28
  - **备注**：**未完成本任务前，本特性不得声明"已验证"**；若 8080 未能恢复原形态，按 design §2.8 的回滚策略处理（组件面板下线 / `path` 兼容 / 忽略 `force` / 脚本显式 `-ModelDir`）。

**阶段检查点 CP-P7（最终）**
- [ ] **CP-P7【全量回归 / 证据 / 服务保护 / 结论】**
  1. V1 ~ V28 全部有结论（通过 / 未通过 + 原因 + 跟进），无"未采集"项；
  2. `screenshots/face-status/` 证据齐全，正则扫描无凭据、无绝对路径；
  3. 后端测试 ≥ 基线、前端 `npm run build` 通过；
  4. 8080 处于恢复后的可用状态且 PID 记录完整；5173 全程未重启；
  5. 明确列出【待用户确认】项的当前落地状态（D1~D10）。

---

## 附录 A：AC → 任务覆盖矩阵

| AC | 任务 |
| --- | --- |
| AC-F1 | T13、T14、T45 |
| AC-F2 | T03、T12、T13、T14、T45 |
| AC-F3 | T12、T14、T45 |
| AC-F4 | T08、T40、T41、T42、T48、T49 |
| AC-F5 | T14、T19、T22、T49 |
| AC-F6 | T08、T14、T45、T49 |
| AC-F7 | T14、T45、T49 |
| AC-F8 | T02、T05、T06、T07、T10、T11、T14 |
| AC-F9 | T02、T05、T06、T07、T10、T23、T49 |
| AC-F10 | T08、T49 |
| AC-F11 | T15、T19、T21、T22、T49 |
| AC-F12 | T06、T17、T18、T19、T20、T21、T49 |
| AC-F13 | T12、T14、T45、T49 |
| AC-F14 | T12、T14、T45、T49 |
| AC-S1 | T31、T34、T37、T50 |
| AC-S2 | T29、T35、T38、T50 |
| AC-S3 | T28、T29、T38、T50 |
| AC-S4 | T27、T28、T30、T34、T38、T50 |
| AC-S5 | T02、T24、T26、T27、T30、T33、T34、T38、T50 |
| AC-S6 | T01、T24、T25、T30、T34、T39、T50 |
| AC-S7 | T28、T30、T38、T50 |
| AC-S8 | T23、T29、T30、T34、T38、T50 |
| AC-S9 | T36、T37、T38、T50 |
| AC-S10 | T29、T38、T50 |
| AC-S11 | T30、T34、T38、T50 |
| AC-S12 | T30、T34、T38、T50 |
| AC-S13 | T31、T32、T37、T50 |
| AC-X1 | T01、T51 |
| AC-X2 | T43、T44、T50 |
| AC-X3 | T45、T46、T48、T50、T51 |
| AC-X4 | T51 |

## 附录 B：本清单相对 design 的差异与解释

| # | 差异 | 解释 / 影响 |
| --- | --- | --- |
| 1 | 设计 §14 建议"先修路径，再改交互"；本清单把脚本默认路径放在 **P6**（P2~P5 之后） | 阶段顺序由本次任务指令指定。期间 `/ai/models` 的 `dirAlias` 已正确（`<数据根>/models/face`），页面原因与指引不会给出错误目录；但 **AC-F4 的"全仓无旧默认值"直到 CP-P6 才闭环**，故 CP-P1~CP-P5 不得宣称 AC-F4 通过。 |
| 2 | 设计 B1 允许"`models()/info()` 标 `@Deprecated` 委托 **或** 删除" | 本清单选**删除**（T07），以满足"单一事实源"；若需过渡期兼容，改为 `@Deprecated` 委托，任务边界不变。 |
| 3 | 设计引入 `ModelKind`，现有代码中不存在该枚举 | 作为实现细节由 T02 新增（`FACE_DETECT/FACE_EMBED`），与 `/ai/models` 的 `kind` 字符串同名映射；不改变对外契约。 |
| 4 | 设计 V3/V4 需要重启 8080；本清单默认"不重启" | 例外管理：仅在 P1/P3/P4 与 V3/V4 采集时允许**记录 PID → 只停 8080 → 恢复**（§0.2）；5173 永久禁止重启。 |
| 5 | 设计 §2.4.2 工具包是"5 条目"，spec 写"4 类" | 按 D3=A：5 条目按 `groupLabel` 归 **4 组**渲染（T28/T38），AC-S3 的 DOM 断言按"4 组 + 人脸组 2 条"执行。 |
| 6 | `PathMasker` 与 `ai.face` 的归属 | `PathMasker` 放 `system.diagnostics`（T23），`ai.face` **不依赖**它；`/ai/models` 的脱敏靠 `ModelRegistry.dirAlias()` 常量 + 移除 `path`，以满足"ai.face 不得依赖 system.diagnostics"。 |
| 7 | 文档任务（T48）未含 `doc/14` 历史文档 | 与 design T6/T7 一致：只改 `doc/16`、`doc/07`、`scripts/verify/README.md`，历史文档保持原样。 |
| 8 | 视觉/交互未新增组件库或图表依赖 | 遵守 AC-X4：只用 Element Plus 既有 `el-alert/el-tag/el-tabs/el-button`；四态用颜色 + 文本双通道，不引入图标库。 |

## 附录 C：仍需用户决策项（执行前需书面确认）

| 编号 | 决策点 | 本清单默认 | 若改选，受影响任务 |
| --- | --- | --- | --- |
| D1 | `/ai/models` 是否移除 `path`（不兼容） | A：移除，改 `fileName + dirAlias` | T02、T06、T07、T11、T44、T49 |
| D2 | `/system/components` 是否写审计 | A：不写 | T31 |
| D3 | 工具包"4 类"渲染口径 | A：5 条归 4 组 | T28、T38、T50 |
| D4 | prod/jar 形态 pmtiles 前端包判定 | A：`DEGRADED` + 说明 | T28、T38 |
| D5 | `app.ai.face.*` / `app.system.*` 是否进 `ConfigService` 白名单 | A：不纳入 | T09、T33 |
| D6 | surefire 是否固定 `app.ai.face.model-dir` | A：固定 `target/test-face-models` | T43、T44 |
| D7 | 字形探测位置优先级 | A：`glyph-dir` > public > classpath | T27、T50 |
| D8 | 是否抽取 `scripts/verify/lib/cdp.mjs` 并改 v7 | A：抽取 + 复跑 v7 | T45、T46、T47 |
| D9 | "已存在同参数结果"是否跨用户 | A：允许（library+threshold+full） | T19、T21 |
| D10 | 文件齐但引擎 FAILED 的组件态 | A：`DEGRADED` | T30、T34 |