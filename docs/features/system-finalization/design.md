---
feature_ids: [F-SYS-02, F-DOC-01, F-QA-01]
related_features: [F-SYS-01, F-FACE-01, F-FACE-02, F-MAP-01]
topics: [local-library, storage-backend, mount, default-album, idempotent-bootstrap, documentation, screenshots, acceptance, no-regression]
doc_kind: design
created: 2026-11-17
spec: ./spec.md
baseline_specs:
  - ../face-cluster-and-system-status/spec-v3.md
  - ../face-cluster-and-system-status/design-v3.md
  - ../face-cluster-and-system-status/verification-v3.md
inherits: [服务保护(5173 禁重启 / 8080 可重启且必须记账), 验收口径(HTTP 200 不是成功判据), 配置基准(相对路径按进程工作目录解析), 脱敏与证据不外泄凭据, 幂等与重启纪律]
---

# 系统最终化（F-SYS-02 / F-DOC-01 / F-QA-01）增量实现方案设计

> **Status**：`design`（第二阶段产物）。**只描述"怎么建"，不含业务算法改造、不含 tasks 拆分。**
> **依据**：`spec.md` 的 `AC-L1..L18 / AC-D1..D14 / AC-SH1..SH12 / AC-R1..R8`，以及继承的 `AC-F* / AC-S* / AC-X* / AC-FI/FM/FP/FL/FX`。
> **只读核对基准**：2026-11-17，仓库当前代码（行号均为实测）；目标目录实测 390 个 `.jpg`、0 子目录。
> **默认决策**：采纳 `spec.md §13` 全部默认建议 **Q1=A、Q2=B、Q3=A、Q4=A、Q5=A、Q6=A、Q7=A、Q8=A、Q9=A、Q10=A**；与默认建议或 spec 判据存在张力的 **9 项单列于 §2.6**（含 2 项必须先裁决）。
> **路径口述约定**：本文件以别名 `<local-library-root>` 指代目标目录；真实绝对路径只允许出现在本机环境变量与管理员设置页（既有契约），不写入本文件、日志、报告与 manifest。

---

## 结论速览（10 条设计决策）

1. **不新增业务端点、不新增表、不改 Flyway 种子**：五层链路（后端 → 挂载 → 库 → 资产 → 相册）全部走既有服务与接口，唯一新增能力是**启动期幂等初始化器** `LocalLibraryBootstrap implements ApplicationRunner`（`@Order(800)`），与 `DemoDataInitializer`（`@Order(10)`）同范式、互不干扰。
2. **幂等键是"语义键"而不是 ID**：`local + realpath`（后端）、`name + ownerId`（库）、`libraryId + backendId`（挂载）、`libraryId + name`（相册）。dev 内存库每次重启 ID 都会变，**任何脚本/文档都不得写死实体 ID**。
3. **"先校验、再落库、失败逆序补偿"**：路径不存在/是文件/不可读/指向 `web/**` 时**零实体**；创建中途失败按 `相册 → 挂载 → 库 → 后端` 逆序删除本次创建项（仅删本次标记为 `created` 的），消除"半套配置"。
4. **扫描只在"缺资产"时提交**：`assetCount < 阈值(1)` 或 `lastScanAt == null` 才调用既有 `LibraryService.scan()`；`SCANNING` 互斥天然保证"同时刻扫描任务 ≤ 1"，重复触发 `CA-SYS-003` 视为"已在扫描"而非失败。
5. **完成判定是四元组**：任务 `SUCCEEDED` + 库 `scanState=IDLE` + `lastScanAt` 非空 + `stats.assetCount=390`；`202` 与 `scanState=SCANNING` 都不算完成。
6. **默认相册 = SMART + 空规则**（`isSmart=true`、`rule=null`），名称常量 `默认相册`；`assetCount` 由 `SmartQueryService` 动态统计，随扫描自动包含新资产；**不混入 `家庭相册`**。
7. **只读与不写原件**：`readOnly=true` 由初始化器显式传入；`LocalFileSystemAdapter` 的写路径全部被 `requireWritable()` 拒绝；初始化与扫描不产生 `.part`/临时文件（目标目录哈希集合前后一致）。
8. **脱敏边界明确**：新增摘要/日志只输出 `<local-library-root>` + 计数 + 状态码；**不改** `StorageBackendDto/LibraryDto` 的 `rootPath` 原样返回，也不改设置页展示（既有契约，Q7=A）。
9. **文档与证据双轨**：`doc/` 冻结只在 `doc/README.md` 建立"历史基线索引"（不做 16 篇大改）；`docs/README.md` 是唯一现行入口 + 13 类落点；新增 `scripts/verify/check-doc-links.mjs`（零依赖，一次输出链接/元数据/口径三节）。
10. **截图 44 + 1 项**：在 spec 的 F01~F44 之后**追加 F45（`/connect`）**以满足 AC-SH2"非 404 路由全覆盖"；`scripts/verify/final-screenshots.mjs` 分四阶段（OWNER → VIEWER → 匿名分享 → 负向态），原子写 + `manifest.json` 最后写 + 同名覆盖可重跑。

---

# 一、需求与存量功能关系分析

## 1.1 需求功能与存量功能对比

### 1.1.1 已实现功能

> 判定口径：代码已存在且**语义与需求一致**，本需求只需"调用/查询/断言"，不改其行为。

| 需求功能 | 存量功能 | 代码位置 | 匹配度 |
| --- | --- | --- | --- |
| 存储后端实体含 `protocol/rootPath/readOnly/status/lastError` | `StorageBackend` 字段与默认 `readOnly=true` | `storage/domain/StorageBackend.java:29-57` | 100% |
| 创建本地后端并立即连接测试 | `create()`：协议白名单 → 保存 → `runTest()` 落 `ONLINE/OFFLINE` | `storage/service/BackendService.java:64-85`、`:237-262` | 100%（语义可用，缺"先校验"） |
| `readOnly` 缺省为 `true` | `backend.setReadOnly(request.readOnly() == null \|\| request.readOnly())` | `storage/service/BackendService.java:76` | 100% |
| 本地适配器根路径解析 | `Path.of(rootPath).toAbsolutePath().normalize()` + `Files.isDirectory` | `storage/adapter/local/LocalFileSystemAdapter.java:43-51` | 100% |
| 根目录内路径逃逸防护 | `PathGuard.resolve` 拒绝 `..`、绝对路径、软链逃逸 | `common/util/PathGuard.java:34-58` | 100%（仅管根内相对路径） |
| 适配器按后端缓存 | Caffeine `maximumSize=50` / `expireAfterAccess=30m` | `storage/service/AdapterFactory.java:37-48` | 100% |
| 媒体库列表/创建（可携带 `backendIds` 一次挂载） | `list()/create()` → `mountInternal()` | `library/service/LibraryService.java:53-87` | 100% |
| 挂载/卸载/整体设置挂载 | `mount/unmount/setMounts` + `LIB_005/LIB_006` | `library/service/LibraryService.java:124-172`、`library/api/LibraryController.java:99-119` | 100% |
| 库统计（image/video/bytes/scanState/lastScanAt） | `stats()` 按 `ACTIVE` 聚合 | `library/service/LibraryService.java:187-194` | 100% |
| 扫描提交 + 库 `SCANNING` 互斥 + 幂等键 | `scan()`：陈旧 SCANNING 自校准 → 仍 SCANNING 抛 `SYS_003` → 提交任务 | `library/service/LibraryService.java:196-231` | 100% |
| 扫描实现（遍历/扩展名白名单/哈希/EXIF/GPS/MISSING/合并） | `ScanTaskHandler.handle/walk/indexFile` | `indexing/scan/ScanTaskHandler.java:66-113`、`:115-153`、`:155-274` | 100% |
| 扫描完成写 `IDLE + assetCount + totalBytes + lastScanAt` | `updateScanState(IDLE, count, bytes)` | `library/service/LibraryService.java:233-250` | 100% |
| 扩展名白名单含 `jpg`、中文文件名合法 | `MediaInspector.isAllowed`（扩展名小写比较）+ `app.library.allowed-extensions` | `indexing/metadata/MediaInspector.java:49-52,124-129`、`application.yml:116-121` | 100% |
| 相册必属媒体库 + 智能相册空规则 = 全量 ACTIVE | `create()` 的 `smart` 判定 + `SmartQueryService.matchingAssetIds` | `organize/service/AlbumService.java:51-83`、`organize/service/SmartQueryService.java:21-73` | 100% |
| 智能相册 `assetCount` 动态统计 | `toItem()` → `smartQueryService.count()` | `organize/service/AlbumService.java:209-216`、`SmartQueryService.java:75-77` | 100% |
| 按库过滤相册 | `GET /api/v1/albums?libraryId=` | `organize/api/AlbumController.java:33-36` | 100% |
| 相册同名查询（幂等用） | `findByLibraryIdAndNameIgnoreCase` | `organize/repository/AlbumRepository.java:12` | 100% |
| 任务提交幂等 + 活动任务判定 | `submit()` 唯一键命中返回旧任务；`hasActiveTask()` | `system/task/InMemoryTaskEngine.java:88-129` | 100% |
| 启动期"幂等初始化 + 提交扫描"范式 | `DemoDataInitializer implements ApplicationRunner`（`@Order(10)`，键 `demo-initial-scan:{id}`） | `system/demo/DemoDataInitializer.java:30-66` | 100%（形态可复用） |
| 启动恢复中断任务 | `run()` 把 `RUNNING` 改 `RESUMABLE` 并重新入队 | `system/task/InMemoryTaskEngine.java:181-193` | 100% |
| 存储管理权限仅 OWNER/ADMIN | 类级 `@PreAuthorize("hasAnyRole('OWNER','ADMIN')")` | `storage/api/StorageController.java:26-29` | 100% |
| 库/相册编辑权限 OWNER/ADMIN/EDITOR | 方法级 `@PreAuthorize` | `library/api/LibraryController.java:47-53,99-119`、`organize/api/AlbumController.java:43-72` | 100% |
| 组件与工具包面板（12 项，7+5）与 `?tab=` | `SystemSettingsView` 6 tab + `SystemComponentsPanel` | `web/src/views/settings/SystemSettingsView.vue:267-416`、`SystemComponentsPanel.vue:206-253` | 100%（F-FACE-02 已交付） |
| 创建后端/挂载/相册的 UI 入口 | 新建后端对话框、挂载管理对话框、相册页 | `StorageSettingsView.vue:446-497`、`LibrarySettingsView.vue:367-392` | 100% |
| CDP 零依赖验证范式 | 浏览器探测 + 临时 profile + `DevToolsActivePort` + `Page.captureScreenshot` | `scripts/verify/v3-face-install.mjs:25-70`、`v7-api-404.mjs:117-178` | 100%（骨架可复用） |

### 1.1.2 需要扩展的功能

| 需求功能 | 存量功能 | 差异说明 | 扩展方向 |
| --- | --- | --- | --- |
| 启动后自动恢复"后端 + 库 + 挂载 + 相册 + 资产" | 只有 `DemoDataInitializer` 生成示例图并扫描库 1 | **能力差异**：没有任何"真实目录接入"的启动期能力；且 demo 初始化器不创建后端/库/相册 | 新增 `bootstrap` 包下的 `LocalLibraryBootstrap`（只调用既有服务，见 §2.1.3 A） |
| 目标目录"先校验后接入" | `BackendService.create()` **先 `save()` 再 `runTest()`**（`:79-81`） | **顺序差异**：目录不可用时仍会留下 `OFFLINE` 后端 → 半套配置 | 初始化器内前置 `LocalLibraryPathPolicy.validate()`；失败零实体；中途失败逆序补偿 |
| 同目录本地后端唯一 | 无 `protocol + rootPath` 查询 | **约束差异**：应用层无唯一性检查（`V2__seed.sql:14-16` 已有一个本地后端） | 复用 `findByProtocolOrderByIdAsc("local")` + 归一化比较；新增内部查询方法（非契约、非迁移） |
| 同 `name + ownerId` 的库唯一 | 无该查询（只有 `findAllByOrderByIdAsc`） | **约束差异**：UI 可创建同名库 | 新增 `Optional<Library> findFirstByNameAndOwnerId(...)` 派生查询 |
| 默认相册"每库唯一 + 空规则全量" | 有 SMART 能力，但全仓无"默认相册"语义（spec E8） | **语义差异**：需要名称常量与唯一性规则 | 常量 `DEFAULT_ALBUM_NAME = "默认相册"`；按 `libraryId + name` 幂等复用；不改相册求值逻辑 |
| 扫描完成"三重判定"可观察 | `scan()` 返回 `taskId/status`；库状态由任务写入 | **表达差异**：单次调用拿不到"任务终态 + 库状态 + 统计"的组合结论 | 新增**只读**初始化结果视图（内存快照），并把四元组判定写进验证脚本；不新增 HTTP 端点 |
| 摘要/日志脱敏到 `<local-library-root>` | `PathMasker` 只服务"数据根"三类别名（`system/diagnostics/PathMasker.java:16-56`），且只被 `SystemComponentsService` 使用 | **职责差异**：`PathMasker` 语义是"数据根"，直接复用会把目标目录错误映射为 `<数据根>/xxx` | 新增独立常量/工具 `LibraryRootAlias`（只用于 bootstrap 日志与结果摘要）；**不改** `PathMasker` |
| 文档"唯一现行入口 + 13 类落点" | `docs/` 只有 `SOP.md` + 特性记录；`doc/README.md` 是唯一索引 | **结构差异**：无双轨说明、无元数据、无模板、无链接校验 | 新建 `docs/README.md` + 12 个分类目录文件 + `_templates/` + `check-doc-links.mjs` |
| 截图"矩阵 + manifest + 报告" | 既有截图分散且无索引（`screenshots/` 20 张 + 14 个子目录） | **治理差异**：无 ID、无哈希、无角色/状态分组 | 新增 `scripts/verify/final-screenshots.mjs` + `screenshots/final/{ID}-{slug}.png` + `manifest.json` + `REPORT.md` |
| 截图负向态可构造 | 有 `app.ai.face.enabled` 配置与 404 注入范式 | **能力差异**：无"按阶段采集"的脚本编排 | 脚本分阶段运行（`FINAL_PHASE=positive\|negative`），负向阶段只采 F39/F40 |
| 证据可校验 | 既有 PNG 无哈希 | **可信差异**：无法证明"未被替换" | manifest 写入 `sha256/bytes`；脚本内校验 `bytes > 20 KB` |

### 1.1.3 需要新增的功能或接口

> 分组原则：**不新增 HTTP 业务端点**；新增内容全部是"进程内组件 / 文件 / 脚本 / 文档"。

**A. 后端启动初始化域（新增包 `com.cloudalbum.system.bootstrap`，无表、无迁移）**

| 组件 | 输入 | 输出 | 核心逻辑 |
| --- | --- | --- | --- |
| `BootstrapProperties`（`AppProperties.Bootstrap.Library` 嵌套） | `app.bootstrap.library.*` | 强类型配置 | `enabled/path/name/albumName/readOnly/includeSubdir/scanBelowAssetCount/forbiddenRoots` |
| `LibraryRootAlias` | 目标目录 `Path` | 固定别名 `<local-library-root>` | 只暴露别名与"是否可用"，**不暴露任何路径片段** |
| `LocalLibraryPathPolicy` | 原始配置字符串 | `PathVerdict{state, normalized, reason}` | 空/长度/控制字符 → 解析绝对路径（`toAbsolutePath().normalize()`）→ 存在性/目录/可读 → `toRealPath()` 归一（盘符大小写、短名、软链）→ 拒绝 `web/**` |
| `LocalLibraryBootstrap`（`ApplicationRunner`，`@Order(800)`） | 配置 + OWNER 用户 | `BootstrapOutcome`（内存快照）+ 审计（由既有服务发出） | 加锁 → 校验 → 后端 → 库 → 挂载 → 相册 → 条件扫描 → 记录结果；异常全捕获（**不得让启动失败**） |
| `BootstrapOutcomeRegistry` | 结果快照 | 只读查询（供日志/测试断言） | 进程内 `volatile` 快照，避免新增 HTTP 端点 |

**B. 后端仓库扩展（仅派生查询，无迁移、无契约变更）**

- `StorageBackendRepository`：复用既有 `findByProtocolOrderByIdAsc("local")`（已存在，`storage/repository/StorageBackendRepository.java:13`）。
- `LibraryRepository`：新增 `Optional<Library> findFirstByNameAndOwnerIdOrderByIdAsc(String name, Long ownerId)`。
- `AppUserRepository`：新增 `List<AppUser> findByRoleOrderByIdAsc(Role role)`（用于解析 OWNER 作为 actorId）。
- `AlbumRepository`：复用既有 `findByLibraryIdAndNameIgnoreCase`。

**C. 文档体系（文件，无运行时依赖）**

`docs/README.md`、`docs/_templates/DOC_TEMPLATE.md`、13 类落点文件、`docs/features/README.md`、根 `CHANGELOG.md`、`docs/releases/v0.1.0.md`、`scripts/verify/check-doc-links.mjs`。

**D. 截图与证据（文件 + 脚本）**

`scripts/verify/final-screenshots.mjs`、`screenshots/final/{F01..F45}-{slug}.png`、`screenshots/final/manifest.json`、`screenshots/final/REPORT.md`。

**E. 验证文档**

`docs/features/system-finalization/verification.md`（本轮执行后产出，设计只定义结构与 V 编号）。

---

## 1.2 存量功能详细分析

### 1.2.1 存储后端创建链路（最大风险点：先落库、后测试）

| 维度 | 现状（实测） | 设计约束 |
| --- | --- | --- |
| 接口契约 | `POST /api/v1/storage/backends`，入参 `name/protocol/rootPath/readOnly/config`，`rootPath ≤ 1024` | 只调用既有契约；`readOnly` 显式传 `true` |
| 默认值陷阱 | `request.readOnly() == null \|\| request.readOnly()` → null 视为 `true`（`BackendService.java:76`） | 显式传 `true`，并在验证中断言 `readOnly=true`（AC-L3） |
| **顺序** | `repository.save()` 先发生（`:79`），随后 `runTest()`（`:81`） | 目录非法时**必然留下 OFFLINE 后端** → 初始化器必须**前置校验**，且失败时按 ID 删除已创建后端 |
| 连接测试 | `runTest()` 捕获 `StorageException` → `OFFLINE` + `lastError`；`adapterFactory.get()` 构造时即校验 `Files.isDirectory` | 目录被移动/删除后：下一次 `test()` 变 `OFFLINE`（可用于 AC-L18 第一阶段） |
| 适配器缓存 | 30 分钟 `expireAfterAccess`，`evict()` 只在 `update/delete` 调用 | 目录恢复后**复用同一后端**即可恢复（缓存中的 root `Path` 指向同一路径）；不得"删了重建" |
| 唯一性 | 无 `protocol+rootPath` 查询；种子已有 1 个 `local`（`./data/sample-photos`） | 归一化比较：`toRealPath().toString()` 大小写不敏感 + 尾分隔符归一；**不得**误判 `data/sample-photos` 为目标目录 |
| 副作用 | `create()` 发 `STORAGE_CREATE` 审计（`:82-83`），事务内异步 | 补偿删除时审计记录可能保留（best-effort），在结果摘要中说明"审计不可回滚" |

### 1.2.2 媒体库与挂载

| 维度 | 现状 | 设计约束 |
| --- | --- | --- |
| 创建库 | `create()` 不校验同名；`ownerId = 当前用户`；`timezone` 默认 `Asia/Shanghai`（`Library.java:41`） | 幂等：先按 `name + ownerId` 查询；命中则复用，不改名、不改时区 |
| 一次挂载 | `CreateLibraryRequest.backendIds` 支持创建即挂载（`LibraryService.java:80-84`） | 采用"先建库、再单独 `POST /{id}/backends`"两步，便于失败时精确定位补偿点 |
| 重复挂载 | `LIB_005`（`LibraryService.java:279-281`） | 幂等：先查 `existsByLibraryIdAndBackendId`，命中不重复调用 |
| 挂载语义 | `includeSubdir=true`、`enabled=true` 为默认（`LibraryBackend.java:32-36`） | 显式传 `includeSubdir=true`；不使用 `PUT /{id}/backends`（整体覆盖会卸载其它后端） |
| 卸载副作用 | `unmountInternal()` 把该后端在本库的 `ACTIVE` 资产置 `MISSING` | **禁止**为"清理重复"而卸载；回滚时才允许，且需说明资产语义变化 |
| 统计 | `stats()` 只统计 `ACTIVE`，`imageCount` 按 `video=false` | AC-L7 用 `/stats`，不读 `library.assetCount` 字段单独判断 |

### 1.2.3 相册与智能规则（含两处硬上限）

| 维度 | 现状 | 设计约束 |
| --- | --- | --- |
| 智能判定 | `smart = Boolean.TRUE.equals(isSmart) \|\| rule != null`（`AlbumService.java:65`） | 显式传 `isSmart=true` 且 `rule` 不传（null）→ `kind=SMART`、`ruleJson=null` |
| 空规则求值 | `readRule(null)` → `Map.of()`；SQL 只有 `library_id + status='ACTIVE'` | 与 spec Q2=B 完全一致；随扫描自动包含新资产 |
| 计数上限（1） | `toItem().assetCount` = `matchingAssetIds(..., 2000).size()`（`SmartQueryService.java:75-77`） | 390 不受影响；**登记**：单库 > 2000 时 `assetCount` 会截断（既有限制，不改） |
| 计数上限（2） | `GET /albums/{id}/assets` 对智能相册调用 `smartAssetIds(album, 200)` → **最多 200 条**（`AlbumService.java:197-207`） | **与 AC-L9"返回条目数=390"冲突**，单列 §2.6 OQ-1；设计判据改为"`assetCount=390` + `/assets` ≤200 抽样 + `libraryId` 全匹配" |
| 相册归属 | `create()` 校验库存在 + EDIT 权限（`permissionService`） | 初始化器以 OWNER 身份调用，天然通过 |
| 同名 | 无唯一约束（`album` 表无唯一索引） | 应用层按 `findByLibraryIdAndNameIgnoreCase` 复用；**不重建** |
| 与家庭相册隔离 | 库 1 的相册 `2026 春节` 与目标库无关 | 初始化器只操作目标库；AC-L17 通过前后 `GET /libraries/1/stats` 比对 |

### 1.2.4 扫描任务与完成判定

| 维度 | 现状 | 设计约束 |
| --- | --- | --- |
| 提交入口 | `POST /libraries/{id}:scan?mode=INCREMENTAL` → `202 {taskId,status}` | **202 不是完成**；只用来拿 `taskId` |
| 库互斥 | 已 `SCANNING` 且存在活动任务 → `CA-SYS-003`；陈旧 `SCANNING`（无活动任务）→ 自校准 `IDLE` | 启动初始化器捕获 `SYS_003` → 记录 `already-scanning`，不视为失败 |
| 幂等键 | 缺省 `scan:{libraryId}:{MODE}:{yyyyMMddHH}`（`LibraryService.java:215-218`） | 启动扫描**沿用缺省键**（同小时最多一次），**禁止**用固定键（终态后永久占位） |
| 命中已结束任务 | 库状态按任务终态校准：`FAILED → ERROR`，其余 `→ IDLE`，`lastScanAt` 为空时补 `now` | 这是"重启后同小时再初始化"的安全网，需在验证中覆盖 |
| 无挂载 | 直接 `updateScanState(IDLE)` 并返回（不报错） | 初始化器必须先确认挂载存在再提交扫描 |
| 失败 | `catch` → 库 `ERROR` 并抛出 → 引擎 `fail(retryable=true)` → **自动重试 3 次**（`InMemoryTaskEngine` 默认 `max-attempts: 3`） | AC-L18 的"扫描 ERROR"需等待重试耗尽；验证脚本以"≤5 min 内出现 `ERROR`"为判据，不把第一次失败当终态 |
| 资产上限 | `library.assetCount >= 50_000` → `LIB_009` | 390 不受影响；错误处理路径登记 |
| MISSING 语义 | 未见于 `seen` 的 `ACTIVE` → `MISSING`，第二次未见 → `DELETED` | dev 重启重扫时资产是新建（ID 不同），不产生墓碑；**不得**手工改状态 |
| 完成四元组 | `updateScanState(IDLE, count, bytes)` 写 `lastScanAt`（`:240-242`） | 判据取自 `/tasks/{id}` + `/libraries/{id}` + `/libraries/{id}/stats` |

### 1.2.5 启动初始化范式与 H2 语义

| 维度 | 现状 | 设计约束 |
| --- | --- | --- |
| dev 数据源 | `jdbc:h2:mem:cloudalbum`（`application.yml:23`）；Flyway 每次重放 V1~V5 | 每次重启：种子重建（`admin=1`、`家庭相册=1`、`2026 春节=1`），bootstrap 创建的实体 ID **可能变化** |
| prod 数据源 | `jdbc:h2:file:${APP_DATA_DIR}/db/cloudalbum`（`application-prod.yml:11`） | 重启后实体保留；bootstrap 走"全部命中 → 跳过"，任务数不增加 |
| 运行器顺序 | `ApplicationRunner` 在上下文就绪后执行；`DemoDataInitializer` `@Order(10)`；`InMemoryTaskEngine` 未标 `@Order`（默认最低） | 新 bootstrap 用 `@Order(800)`：在 demo 之后、在 HTTP 就绪之前；不依赖任务引擎 runner 顺序（`submit()` 只写库+入队，worker 在 `@PostConstruct` 已启动） |
| 启动异常后果 | `ApplicationRunner` 抛异常 → Spring Boot 启动失败（进程退出） | bootstrap **必须捕获所有异常**；失败只降级（`log.warn` + 结果快照 `FAILED`） |
| 线程安全 | 单例 runner，单线程执行 | 仍加进程内 `ReentrantLock.tryLock()`：防"手工触发 + 测试并发调用"重入；失败即跳过并记录 |
| 事务边界 | 既有服务方法各自 `@Transactional` | bootstrap **不**自建大事务：逐实体调用，失败按逆序补偿（补偿本身也是独立事务） |
| 事务内提交任务 | `InMemoryTaskEngine.enqueue()` 注册 `afterCommit`（`:198-210`） | 扫描只能在"库已提交"后提交，否则 worker 读不到库记录；调用顺序必须是"库+挂载提交 → scan" |

### 1.2.6 前端设置页与截图可达性（DOM 契约）

| 页面/入口 | 真实选择器（实测） | 截图用途 |
| --- | --- | --- |
| 新建存储后端 | `button.backend-add` / 对话框标题"新建存储后端" / 输入项"名称/根路径/只读" / 按钮文本"创建并测试" | F19、F31 的上下文证据（**不提交**） |
| 挂载管理 | 对话框标题"挂载管理"、`.backend-option`、按钮"保存" | F31 |
| 媒库列表行 | `资产数`（`row.assetCount.toLocaleString()`）、`scanState` tag、`lastScanAt` | F20（390 与 IDLE 可见） |
| 系统设置 6 tab | `el-tab-pane` name：`overview/tasks/config/audit/components/backup` | F25~F30、F39、F43、F44 |
| 组件面板 | `[data-component-id="face.model"]`、`[data-action="install-face-model"\|"reload-face-engine"\|"verify-face-model"\|"recheck-components"]` | F29、F33、F39、F43、F44 |
| 上传入口 | 侧栏文本"上传" → `UploadDrawer` | F34 |
| 人物原因区 | `.face-reason` + `data-reason` | F11（配合 v3 证据） |
| 分享口令门 | `ShareGalleryView` 的 `password` 输入 + 解锁按钮 | F04、F05 |

### 1.2.7 文档与证据现状（决定"补齐"的最小心智负担）

| 维度 | 现状 | 设计约束 |
| --- | --- | --- |
| `doc/` | 17 个文件（01~16 + README），`doc/14` 已自标历史、`doc/09` 含本机路径 | 冻结：`doc/README.md` 顶部加"历史基线"说明 + 指向 `docs/README.md`；其余 16 篇**不改内容**（避免制造新矛盾） |
| `docs/` | 仅 `SOP.md` + `features/**`（无 README） | 新增 `README.md` + 12 类目录文件 + `_templates/` + `features/README.md` |
| 口径矛盾 | 测试数 32 / 48 / 51 / 65；模型"需重启"；接口 105/47 | 单一来源：`docs/testing/strategy.md`（65，含命令与日期）；其余位置改为链接或明确"历史" |
| 链接 | 无校验 | 新增 `check-doc-links.mjs`：代码块/外部 URL/锚点排除，输出 `broken=0` 与 JSON 报告 |
| 证据 | 分散、无索引、无哈希 | `screenshots/final/` 新增，**不覆盖**既有；`REPORT.md` 与 `manifest.json` 双向链接 `docs/testing/acceptance-matrix.md` |
---

# 二、增量设计方案

## 2.1 实现模型

### 2.1.1 上下文视图

```plantuml
@startuml
skinparam componentStyle rectangle
left to right direction

actor "运维/执行者" as Ops
actor "OWNER/ADMIN" as Admin
actor "VIEWER" as Viewer
actor "匿名分享访客" as Guest
actor "验收者" as QA

component "启动初始化器\nLocalLibraryBootstrap\n(@Order(800))" as Boot
component "后端 :8080\nstorage/library/organize/task" as BE
component "前端 :5173\n(全程禁重启)" as FE
database "H2\ndev=mem / prod=file" as DB
component "宿主机文件系统\n<local-library-root>\n390 jpg (只读)" as FS
component "数据根 data/**\n缩略图/缓存/备份" as DATA
component "浏览器 + CDP\n(final-screenshots.mjs)" as CDP
component "docs/**\n13 类现行文档" as DOC
component "screenshots/final\npng+manifest+report" as EV

Ops --> Boot : 环境变量注入根路径\n(APP_LOCAL_LIBRARY_ROOT)
Boot --> BE : 调用既有服务\n(Backend/Library/Album/scan)
Admin --> FE : 配置/挂载/相册/扫描
Viewer --> FE : 只读浏览
Guest --> FE : /s/{token}
FE --> BE : 同源 /api/v1
BE --> DB : 实体/任务/审计
BE --> FS : Files.list / openRead\n(不写、不删、不改名)
BE --> DATA : 缩略图/缓存(派生件)
QA --> CDP : 采集 45 项
CDP --> FE : 页面导航/断言/截图
CDP --> BE : 只读 API + 临时分享(可删)
QA --> DOC : 链接/口径校验
QA --> EV : 哈希/清单复核
@enduml
```

| 链路 | 协议 | 频率 | 超时/上限 |
| --- | --- | --- | --- |
| 运维 → 初始化器 | 进程内（启动一次） | 每次启动 1 次 | 单次 ≤ 5 min（含扫描），失败不阻塞启动 |
| 初始化器 → 既有服务 | 进程内方法调用（各自事务） | 后端/库/挂载/相册各 1 次；扫描条件触发 | 单次管理操作 ≤ 2 s（DFX 7.1(1)） |
| 后端 → 目标目录 | 本地文件系统只读 | 扫描时 1 次遍历（390 个 stat + 390 次 sha256 + EXIF） | 首次 ≤ 5 min |
| 前端 → 后端 | HTTPS/HTTP 同源 | 页面加载 + 轮询 | 页面等待 ≤ 20 s |
| 截图脚本 → 前端 | CDP WebSocket | 每项 1 次导航 + 1 次截图 | 单轮 ≤ 30 min |
| 截图脚本 → 后端 | 同源 REST（登录/临时分享/清理） | 每轮 ≤ 5 次 | 每次 ≤ 3 s |
| 文档校验 | 本地文件系统 | 每次门禁 1 次 | ≤ 10 s |

### 2.1.2 服务/组件总体架构

```plantuml
@startuml
skinparam componentStyle rectangle

package "system.bootstrap（新增，无表/无端点）" {
  [BootstrapProperties\napp.bootstrap.library.*] as BP
  [LibraryRootAlias\n<local-library-root>] as ALIAS
  [LocalLibraryPathPolicy\n解析/归一/拒绝] as POLICY
  [LocalLibraryBootstrap\nApplicationRunner @Order(800)] as BOOT
  [BootstrapOutcomeRegistry\n内存只读快照] as REG
}

package "storage（既有，不改契约）" {
  [BackendService\ncreate/test/update/delete] as BS
  [AdapterFactory\nCaffeine 30m] as AF
  [LocalFileSystemAdapter\nreadOnly 生效] as LFS
  [StorageController\nOWNER/ADMIN] as SC
}

package "library（既有）" {
  [LibraryService\ncreate/mount/scan/stats] as LS
  [LibraryAccessGuard] as LAG
  [LibraryController] as LC
  [LibraryBackendRepository] as LBR
}

package "organize（既有）" {
  [AlbumService\ncreate/toItem/assets] as AS
  [SmartQueryService\n空规则=全量] as SQS
  [AlbumController] as AC
}

package "indexing / system（既有）" {
  [ScanTaskHandler\nDISCOVER→INDEX→MISSING] as STH
  [InMemoryTaskEngine\n幂等键/互斥/重试] as TE
  [DemoDataInitializer\n@Order(10)] as DEMO
  [AppUserRepository] as UR
}

package "验证与文档（新增文件）" {
  [final-screenshots.mjs\n零依赖 CDP] as SHOT
  [check-doc-links.mjs\n零依赖] as DOCCHK
  [docs/README.md\n13 类索引] as DOCIDX
}

BOOT --> BP
BOOT --> POLICY
BOOT --> ALIAS
BOOT --> REG
BOOT --> BS : create(只读, 显式)
BOOT --> LS : create / mount / scan / stats
BOOT --> AS : create(智能空规则)
BOOT --> UR : 解析 OWNER
BS --> AF
AF --> LFS
LS --> LBR
LS --> LAG
AS --> SQS
TE --> STH
STH --> AF
STH --> LFS
SHOT --> DOCIDX : 报告互链
DOCCHK --> DOCIDX
@enduml
```

**依赖方向硬约束**

1. `system.bootstrap` 只能依赖 `storage/library/organize/common` 的**公开服务方法**，不得直接操作 `Asset`/`AlbumAsset` 写入（禁用"绕过五层造资产"）。
2. `system.bootstrap` 不得被任何业务包反向依赖；不得注册 `@RestController`。
3. 不得修改 `ScanTaskHandler`、`SmartQueryService`、`LocalFileSystemAdapter`、`PathGuard` 的既有行为（避免 V1~V48 回归）。
4. `LibraryRootAlias` 只被 bootstrap 使用；不得替换 `PathMasker`（其语义是"数据根"）。
5. 前端**零改动**（本需求无 UI 变更）；截图脚本不得写 `web/**`。

### 2.1.3 实现设计文档

#### A. 启动初始化主流程（含补偿）

```plantuml
@startuml
start
:读取 app.bootstrap.library.* + 环境变量;
if (enabled=false 或 path 为空?) then (是)
  :记录 SKIPPED(no-path)\nWARN 一次（别名）;
  stop
endif
if (tryLock 失败?) then (是)
  :记录 BUSY（并发初始化）;
  stop
endif
:LocalLibraryPathPolicy.validate(path);
if (verdict != OK?) then (否)
  :记录 FAILED(ROOT_*)\n零实体（AC-L12）;
  stop
endif
:解析 OWNER 用户（actorId）;
:查询 local 后端（realpath 比对）;
if (命中?) then (是)
  :复用 backendId\ncreatedBackend=false;
else (否)
  :BackendService.create(readOnly=true);
  :createdBackend=true;
endif
if (backend.status != ONLINE?) then (否)
  :记录 FAILED(BACKEND_OFFLINE)\n补偿：删除本次创建的后端;
  stop
endif
:查询 library(name+ownerId);
if (命中?) then (是)
  :复用 libraryId;
else (否)
  :LibraryService.create(name, ownerId, timezone);
  :createdLibrary=true;
endif
if (挂载存在?) then (是)
  :复用 mount;
else (否)
  :LibraryService.mount(libraryId, backendId, includeSubdir=true);
  :createdMount=true;
endif
:查询 album(libraryId,"默认相册");
if (命中?) then (是)
  :复用 albumId;
else (否)
  :AlbumService.create(isSmart=true, rule=null);
  :createdAlbum=true;
endif
:读取 Library.stats;
if (assetCount < 阈值 或 lastScanAt==null?) then (是)
  :LibraryService.scan(INCREMENTAL)\n捕获 SYS_003=已在扫描;
else (否)
  :跳过扫描（重启不增任务）;
endif
:写 BootstrapOutcome 快照 + INFO 摘要（别名+计数）;
:释放锁;
stop

note right of :记录 FAILED(ROOT_*)
  任何阶段失败都执行
  逆序补偿：
  album→mount→library→backend
  仅删除本次 created 的实体
end note
@enduml
```

阶段与判定表：

| 阶段 | 成功判据 | 失败码（内部枚举，非新 HTTP 码） | 补偿动作 | 用户可见结果 |
| --- | --- | --- | --- | --- |
| `RESOLVE_CONFIG` | `enabled=true` 且 `path` 非空 | `SKIPPED_NO_PATH` | 无 | 系统正常启动，无本地库 |
| `VALIDATE_ROOT` | 存在 + 是目录 + 可读 + 非 `web/**` | `ROOT_MISSING / ROOT_NOT_DIR / ROOT_UNREADABLE / ROOT_FORBIDDEN / ROOT_INVALID_CHARS / ROOT_TOO_LONG` | 无（零实体） | 启动成功，摘要写原因码 + 别名 |
| `ENSURE_BACKEND` | `protocol=local`、`readOnly=true`、`status=ONLINE` | `BACKEND_CREATE_FAILED / BACKEND_OFFLINE` | 删除本次后端（`STORAGE_DELETE` 审计） | 启动成功，摘要 `FAILED` |
| `ENSURE_LIBRARY` | 存在同名同 owner=1 条 | `LIBRARY_CREATE_FAILED` | 删除本次库 | 同上 |
| `ENSURE_MOUNT` | 该库该后端挂载存在且 `enabled=true` | `MOUNT_FAILED` | 卸载+删库+删后端（本次） | 同上 |
| `ENSURE_ALBUM` | 该库 `默认相册` = 1 条 | `ALBUM_CREATE_FAILED` | 同上 | 同上 |
| `SUBMIT_SCAN` | 提交成功或已在扫描 | `SCAN_SUBMIT_FAILED` | **不回滚实体**（配置已完整，仅缺资产） | 库可见、资产 0、摘要 `SCAN_PENDING` |
| `DONE` | 以上全部 | — | — | 摘要 `OK`（实体计数 + 扫描状态） |

> **关键取舍**：`SUBMIT_SCAN` 失败**不**触发实体回滚。理由是"配置完整 + 资产 0"是可恢复降级态（spec 8.1.3 异常 8），而回滚会把"库可见"也丢掉，反而更难恢复。此取舍写入 §2.6 OQ-6。

#### B. 幂等键与并发保护

| 实体 | 语义键（查询条件） | 归一化规则 | 重复执行结果 |
| --- | --- | --- | --- |
| 存储后端 | `protocol='local'` 且 `normalizeRealPath(rootPath) == normalizeRealPath(配置)` | `toRealPath().toString()`，去尾分隔符，`Locale.ROOT` 小写 | 复用，`created=false`；实体数恒为 1 |
| 媒体库 | `name == 配置名` 且 `ownerId == OWNER.id` | `trim()`，大小写敏感（中文名无歧义） | 复用；同名同 owner 恒为 1 |
| 挂载 | `libraryId + backendId` | — | 复用；组合恒为 1 |
| 默认相册 | `libraryId` 且 `name` 忽略大小写等于 `默认相册` | `findByLibraryIdAndNameIgnoreCase` | 复用；`assetCount` 重新计算，不写库 |
| 扫描任务 | 由 `LibraryService.scan()` 内部处理（缺省小时键 + `SCANNING` 互斥） | — | 同小时命中旧任务 → 状态校准；不同小时且已有资产 → **前置跳过** |

并发保护三层：

1. **进程内锁**：`LocalLibraryBootstrap` 持 `static final ReentrantLock`，`tryLock(0)` 失败 → `BUSY`，不排队（避免启动线程阻塞）。
2. **库级扫描互斥**：`LibraryService.scan()` 的 `SCANNING` 判定 + `hasActiveTask()` 自校准；第二个调用得到 `CA-SYS-003`，初始化器按"已在扫描"处理。
3. **任务级幂等**：`TaskEntity.idempotencyKey` 唯一索引兜底（`submit()` 捕获 `DataIntegrityViolationException` 后返回旧任务）。

≥3 次幂等的可执行路径（**不新增端点**）：

| 触发方式 | 覆盖场景 | 断言 |
| --- | --- | --- |
| 连续 3 次 dev 重启（H2 清空） | 冷启动下的实体重建 | 每次重启后：`local` 后端（同 realpath）=1、同名库=1、挂载=1、默认相册=1 |
| 单测内连续 3 次调用 bootstrap（同一上下文） | 热路径重复执行 | 实体计数不变、扫描任务数不增（第 2/3 次因资产已达阈值跳过） |
| prod file 连续 2 次重启 | 持久库命中跳过 | 实体计数不变、`SCAN` 任务数不增 |

#### C. 路径与安全解析规则

| 输入形态 | 解析/判定 | 结果 |
| --- | --- | --- |
| 空字符串 / 仅空白 | 不解析 | `SKIPPED_NO_PATH`（不报错） |
| 长度 > 1024 | 长度校验（与 DTO 上限一致） | `ROOT_TOO_LONG` |
| 含 `\x00-\x1F` / `\x7F` | 控制字符校验 | `ROOT_INVALID_CHARS` |
| 相对路径（如 `./photos`） | `Path.of(x).toAbsolutePath().normalize()`，**按进程工作目录**（继承配置基准） | 记录解析后的绝对路径（日志仍只打别名） |
| Windows 盘符大小写不一致（`c:\...` vs `C:\...`） | `toRealPath()` 取真实大小写；比较时 `equalsIgnoreCase` | 视为同一后端，不重复创建 |
| 8.3 短名 / 尾分隔符 / `.`/`..` | `normalize()` + `toRealPath()` | 归一为唯一真实路径 |
| 符号链接（目录本身是链接） | `toRealPath()` 解析目标；日志写"已解析软链"，不写目标路径 | 允许（但目标不得落在 `web/**`） |
| 不存在 | `Files.exists` 为 false | `ROOT_MISSING`，零实体 |
| 是文件 | `Files.isDirectory` 为 false | `ROOT_NOT_DIR` |
| 存在但不可读 | `Files.isReadable` 为 false（Windows 上另以一次 `Files.list` 探测） | `ROOT_UNREADABLE` |
| 指向 `<repo>/web/**`（含 `web/public/fonts/**`） | 仓库根探测：从 cwd 向上 ≤3 层寻找同时含 `web/` 与 `server/` 的目录；命中则 `real.startsWith(repo/web)` → 拒绝 | `ROOT_FORBIDDEN`（保护 5173 HMR） |
| 指向 `data/**` 之外的仓库内目录（如 `server/**`） | 未列入禁止项，但日志 WARN（"仓库内目录，建议只读"） | 允许（不扩大拒绝面，避免误伤） |
| 指向系统盘根（`C:\`） | 未列入硬禁止；日志 WARN（"根目录过大，扫描可能超时"） | 允许（是否拒绝由运维判断） |

**不修改目标目录的保证**：bootstrap 只做 `Files.exists/isDirectory/isReadable/toRealPath/list` 与扫描的 `list/openRead/readAttributes`；`LocalFileSystemAdapter` 的 `openWrite/delete/mkdir/move` 全部先走 `requireWritable()`（`readOnly=true` 时抛 `PROTOCOL_UNSUPPORTED`）。缩略图/缓存只写 `app.cache-dir`。

#### D. 扫描触发与完成判定

```plantuml
@startuml
[*] --> IDLE : 启动/上轮完成
IDLE --> NEED_CHECK : bootstrap 读取 stats
NEED_CHECK --> SKIP : assetCount>=1 且 lastScanAt!=null
NEED_CHECK --> SUBMITTING : assetCount<1 或 lastScanAt==null
SUBMITTING --> SCANNING : scan() 成功（库置 SCANNING）
SUBMITTING --> SCANNING : 409 SYS_003（已在扫描，等价）
SUBMITTING --> FAILED_SUBMIT : 其他异常（不回滚实体）
SCANNING --> IDLE : 任务 SUCCEEDED + updateScanState(IDLE,count,bytes)
SCANNING --> ERROR : 任务失败（重试 3 次耗尽）+ updateScanState(ERROR)
ERROR --> SCANNING : 人工/初始化器再次 scan（目录恢复后）
SKIP --> [*]
FAILED_SUBMIT --> [*]
IDLE --> [*] : 四元组成立
@enduml
```

完成判定（四元组，任一不成立即"未完成"）：

| 项 | 取值来源 | 期望 | 反例（不计通过） |
| --- | --- | --- | --- |
| 任务终态 | `GET /api/v1/tasks/{taskId}` → `status` | `SUCCEEDED` | `QUEUED/RUNNING/RESUMABLE/FAILED`；`202` 响应 |
| 库扫描态 | `GET /api/v1/libraries/{id}` → `scanState` | `IDLE` | `SCANNING`（含残留）、`ERROR` |
| 扫描时间 | 同上 → `lastScanAt` | 非空且 ≥ 本次提交时间 − 5 min | 旧值（上次扫描遗留） |
| 资产统计 | `GET /api/v1/libraries/{id}/stats` | `assetCount=390`、`imageCount=390`、`videoCount=0` | `assetCount=0` 或 ≠390 |

#### E. 失败降级与恢复（AC-L18）

```plantuml
@startuml
state "正常：ONLINE / 390 / IDLE" as OK
state "目录不可用：OFFLINE / 0 / ERROR" as DEGRADED
state "配置完整但缺资产：? / 0 / IDLE" as PARTIAL
state "无实体：零后端/零库/零相册" as NONE
state "家庭相册：不受影响" as DEMO

OK --> DEGRADED : 目录被移动/权限变更\n+ 触发 scan
DEGRADED --> OK : 目录恢复\n+ test() → ONLINE\n+ scan()
DEGRADED --> PARTIAL : 仅 test() 成功但未 scan
PARTIAL --> OK : scan()
OK --> NONE : 回滚（删相册→卸载→删库→删后端）
NONE --> OK : 目录可用 + 重启/再次初始化
OK --> DEMO : 同实例共存（库 1 保持 24 张）
@enduml
```

恢复步骤（必须在设计中固定顺序，避免缓存/状态错位）：

1. 恢复目录（同一路径，不改名）。
2. `POST /api/v1/storage/backends/{id}:test` → 断言 `status=ONLINE`。
3. `POST /api/v1/libraries/{id}:scan` → 拿 `taskId`。
4. 四元组判定 → 390。
5. 断言 `家庭相册` 的 `assetCount` 仍为 24（AC-L17）。

> 若目录被"移动后改回同一路径"，`AdapterFactory` 缓存中的 `LocalFileSystemAdapter.root` 仍指向该路径，无需 `evict`；若运维改的是**后端配置里的 rootPath**，则必须走 `PATCH /storage/backends/{id}`（内部已 `evict`）。

#### F. 重启恢复时序（AC-L10）

```plantuml
@startuml
actor "执行者" as Ops
participant "8080 (旧 PID)" as Old
participant "8080 (新 PID)" as New
participant "Flyway/H2" as DB
participant "LocalLibraryBootstrap" as Boot
participant "目标目录" as FS
participant "任务引擎" as Task

Ops -> Old : 记录 PID/三接口基线
Ops -> Old : 只停 8080（不动 5173）
Ops -> New : 同命令行 + 新 jar 启动（env 注入根路径）
New -> DB : Flyway V1~V5（dev 内存重放）
New -> Boot : ApplicationRunner（@Order 800）
Boot -> FS : validate + list 探测
Boot -> DB : 查询/创建 后端→库→挂载→相册（幂等）
Boot -> Task : 条件满足时 submit(SCAN)
Task -> FS : 只读遍历 390
Task -> DB : 资产 + stats + lastScanAt
Ops -> New : 轮询四元组（≤5 min）
Ops -> New : 三接口复核 + 记录新 PID
@enduml
```

#### G. 文档体系设计（落点、模板、校验）

| 层 | 设计 |
| --- | --- |
| 索引层 | `docs/README.md`：13 类表格（类别 / 现行文档 / owner / last_reviewed / 更新触发点）+ "`doc/` 已冻结"提示 + 最近核对日期 |
| 冻结层 | `doc/README.md`：顶部加"历史基线（冻结于 2026-11-17）"引用块 + 指向 `docs/README.md`；正文 16 篇不动 |
| 模板层 | `docs/_templates/DOC_TEMPLATE.md`：frontmatter（`doc_kind/owner/last_reviewed/update_triggers`）+ 用途/读者/前置条件/正文/验证方式/变更记录 |
| 内容层 | 13 类最小大纲（每类 ≥5 个实质小节），见 §2.2.2 的"文档契约"组 |
| 校验层 | `check-doc-links.mjs`：三节输出（links / meta / wording），退出码 0/1/3，报告 `docs/_reports/docs-check.json` |
| 追溯层 | `docs/testing/acceptance-matrix.md` ↔ `screenshots/final/REPORT.md` ↔ `manifest.json` 双向链接 |

链接校验算法（零依赖）：逐文件读取 → 跳过 ``` 代码块与行内 `code` → 用正则提取 `[text](target)` → 跳过 `http(s)://`、`mailto:`、`#anchor` → 对相对路径 `resolve(dirname(file), target.split('#')[0])` → 检查 `existsSync`（目录允许）→ 汇总 `broken[]`。元数据校验：解析首个 `---...---` 块，检查 4 个必填字段。口径校验：对 8 组关键词（测试数、热重载、H2、瓦片目录、Maven 仓库、模型目录、启动参数、接口数量）在**现行文档**中断言"唯一表述存在"，在历史文档中断言"含历史限定词"。

#### H. 截图流水线设计（45 项）

```plantuml
@startuml
[*] --> PRECHECK : 探活 5173/8080 + 记录时间
PRECHECK --> ENV_FAIL : 不可用
PRECHECK --> LOGIN_OWNER : 可用
LOGIN_OWNER --> PHASE_POSITIVE : OWNER 会话
LOGIN_OWNER --> LOGIN_FAIL : 登录失败
PHASE_POSITIVE --> PHASE_VIEWER : F01~F44 采集中
PHASE_VIEWER --> PHASE_GUEST : 受限证据
PHASE_GUEST --> PHASE_NEGATIVE : 匿名分享证据
PHASE_NEGATIVE --> WRITE_MANIFEST : F39/F40（或 blocked）
WRITE_MANIFEST --> DONE : manifest→REPORT→退出码 0/1
ENV_FAIL --> [*] : 退出码 3
LOGIN_FAIL --> [*] : 退出码 2
@enduml
```

阶段与状态构造：

| 阶段 | 账号/会话 | 构造方式 | 覆盖项 |
| --- | --- | --- | --- |
| `positive` | OWNER（`FINAL_USER/FINAL_PASSWORD`） | 390 资产已就绪、`scanState=IDLE`；`face.model=NORMAL` | F06~F38、F43、F44 |
| `viewer` | VIEWER（`FINAL_VIEWER_USER/FINAL_VIEWER_PASSWORD`） | 清 Cookie → 重新登录；访问 `/settings/storage` 期望重定向 `/403` | F03、F42 |
| `guest` | 匿名 | 优先 `FINAL_SHARE_TOKEN`；否则 `POST /shares` 临时创建 → 截图 → `DELETE /shares/{id}` | F04、F05 |
| `negative` | OWNER | 8080 以 `--app.ai.face.enabled=false` 启动（台账）；CDP `Fetch` 仅拦截 `GET /api/v1/map/packs` 返回 404 | F39、F40、F33 |

原子写与可重跑：

1. 每张图写 `{ID}-{slug}.png.tmp` → `rename` 为最终名（同分区原子）。
2. `bytes > 20 KB` 校验，失败则删除并记 `result=failed`。
3. `sha256` 用 `node:crypto` 计算后写入条目。
4. `manifest.json` **最后写**（先写 `manifest.json.tmp` 再 rename）；条目按 ID 排序。
5. 重跑：先读取既有 manifest 的 ID 集合，按 ID 覆盖 PNG；条目重建（不追加重复），`generatedAt` 更新。
6. `REPORT.md` 由同一进程渲染（矩阵表 45 行 + `data-dependent/blocked` 清单 + 服务状态 + 时间 + 临时分享创建/删除记录）。

#### I. 事务与补偿设计

| 事务边界 | 参与实体 | 失败策略 |
| --- | --- | --- |
| T1（既有）`BackendService.create` | `storage_backend` + 审计 | 内部事务提交后才返回；bootstrap 记录 `backendId` 与 `created=true` |
| T2（既有）`LibraryService.create` | `library` + 审计 | 失败 → 删除 T1 创建的后端 |
| T3（既有）`LibraryService.mount` | `library_backend` + 审计 | 失败 → 删库 + 删后端（本次） |
| T4（既有）`AlbumService.create` | `album` + 审计 + `EntityChangedEvent` | 失败 → 卸载 + 删库 + 删后端（本次） |
| T5（既有）`LibraryService.scan` | `library.scan_state` + `task` | 失败 → **不回滚实体**（保留可恢复降级态） |

补偿顺序固定为 `album → mount → library → backend`（外键无级联，先删引用方）。每一步补偿独立 try/catch：补偿失败只记录 `compensationFailed[]`，并把整体结果置 `PARTIAL`（禁止报"成功"）。
---

## 2.2 接口设计

### 2.2.1 总体设计

| 分组 | 接口来源 | 稳定性 | 本需求动作 |
| --- | --- | --- | --- |
| 存储后端管理 | `storage/api/StorageController.java:26-75` | **稳定**（不改） | 复用：`GET ?protocol=local`、`POST`、`POST {id}:test` |
| 媒体库 | `library/api/LibraryController.java:37-119` | **稳定**（不改） | 复用：`GET`、`POST`、`POST {id}/backends`、`POST {id}:scan`、`GET {id}`、`GET {id}/stats` |
| 相册 | `organize/api/AlbumController.java:33-86` | **稳定**（不改） | 复用：`GET ?libraryId=`、`POST`、`GET {id}`、`GET {id}/assets` |
| 任务/系统 | `system/api/TaskController.java:24-51`、`SystemController.java:32-68` | **稳定**（不改） | 复用：`GET /tasks/{id}`、`GET /system/metrics/summary`、`GET /system/components` |
| 权限失败 | `common/exception/ErrorCode` | **稳定** | 断言 `403 CA-COM-004`；`409 CA-SYS-003` |
| 启动初始化器 | 新增 `LocalLibraryBootstrap` | **内部（非 HTTP）** | 新增；无端点、无 OpenAPI 条目 |
| 仓库派生查询 | 新增 3 个 `findXxx` 方法 | **内部** | 新增；不改既有方法签名 |
| 配置键 | `app.bootstrap.library.*` | **实验（新增）** | 新增；只读消费，无热更新 |
| 截图脚本 | `node scripts/verify/final-screenshots.mjs` | **实验（新增 CLI）** | 新增；环境变量 + 退出码 0/1/2/3 |
| 文档校验 | `node scripts/verify/check-doc-links.mjs` | **实验（新增 CLI）** | 新增；退出码 0/1/3 |

**版本与变更策略**

1. 本需求**不新增/不改写任何 HTTP 端点、DTO 字段**（AC-R7）。`/v3/api-docs` 重新生成后除 `info`/时间类字段外应 **diff = 0**。
2. 初始化器只在"进程内"被调用；外部触发一律通过"重启"或既有端点（`scan`/`test`），**不引入后门**。
3. 脚本 CLI 的参数、输出字段、退出码在 Windows/Linux 同构（仅 Node 内置模块）。

### 2.2.2 接口清单

#### 组 1：存储后端（复用）

| 项 | 契约 |
| --- | --- |
| 签名 | `GET /api/v1/storage/backends?protocol=local` → `ApiResponse<List<StorageBackendDto>>` |
| 业务说明 | 列出本地后端，用于断言"同目录唯一" |
| 前置条件 | Bearer access token；角色 OWNER/ADMIN |
| 后置条件 | 无副作用（不触发连接测试、不 evict 缓存） |
| 异常映射 | 401/403 → `CA-COM-004` |
| 调用示例 | `curl -H "Authorization: Bearer $T" "http://localhost:8080/api/v1/storage/backends?protocol=local"` |

| 项 | 契约 |
| --- | --- |
| 签名 | `POST /api/v1/storage/backends` → `201` + `StorageBackendDto` |
| 入参 | `name`(≤64)、`protocol="local"`、`rootPath`(≤1024)、`readOnly=true`、`config={}` |
| 后置条件 | 保存实体 → 立即 `test()` → `status=ONLINE` 或 `OFFLINE`；发 `STORAGE_CREATE` 审计 |
| 异常映射 | 协议非法 `CA-STO-005`；参数缺失 `CA-COM-002`；目录非法 → **不抛错但 `OFFLINE`**（见 OQ-4） |
| 调用示例 | `curl -X POST -H "Authorization: Bearer $T" -H "Content-Type: application/json" -d '{"name":"本地下载图库","protocol":"local","rootPath":"<local-library-root>","readOnly":true}' http://localhost:8080/api/v1/storage/backends` |

| 项 | 契约 |
| --- | --- |
| 签名 | `POST /api/v1/storage/backends/{id}:test` → `ConnectionTestDto{ok,latencyMs,code,message}` |
| 业务说明 | 降级恢复第一步：把 `OFFLINE` 刷新为 `ONLINE` |
| 前置条件 | 后端存在；目录已恢复 |
| 后置条件 | 更新 `status/lastCheckedAt/lastError` |
| 异常映射 | 后端不存在 `CA-STO-001` |
| 调用示例 | `curl -X POST -H "Authorization: Bearer $T" http://localhost:8080/api/v1/storage/backends/3:test` |

#### 组 2：媒体库（复用）

| 项 | 契约 |
| --- | --- |
| 签名 | `POST /api/v1/libraries` → `201` + `LibraryDto` |
| 入参 | `name`(≤64)、`description`、`timezone="Asia/Shanghai"`、`backendIds`（本设计**不传**，改为两步） |
| 后置条件 | 创建库；发 `LIBRARY_CREATE` 审计 |
| 异常映射 | 时区非法 `CA-COM-002`；权限 `CA-COM-004` |
| 调用示例 | `curl -X POST -H "Authorization: Bearer $T" -H "Content-Type: application/json" -d '{"name":"本地下载图库","timezone":"Asia/Shanghai"}' http://localhost:8080/api/v1/libraries` |

| 项 | 契约 |
| --- | --- |
| 签名 | `POST /api/v1/libraries/{id}/backends` → `LibraryDto` |
| 入参 | `backendId`、`includeSubdir=true` |
| 后置条件 | 新增 1 条 `library_backend`（`enabled=true`）；发 `LIBRARY_MOUNT` |
| 异常映射 | 重复挂载 `CA-LIB-005`；库不存在 `CA-LIB-001`；后端不存在 `CA-STO-001` |
| 调用示例 | `curl -X POST -H "Authorization: Bearer $T" -H "Content-Type: application/json" -d '{"backendId":3,"includeSubdir":true}' http://localhost:8080/api/v1/libraries/2/backends` |

| 项 | 契约 |
| --- | --- |
| 签名 | `POST /api/v1/libraries/{id}:scan?mode=INCREMENTAL` → `202 {taskId,status}`；可选 `Idempotency-Key` |
| 前置条件 | 库存在且未在扫描；`assetCount < 50000` |
| 后置条件 | 库 `scanState=SCANNING`；生成/复用 `SCAN` 任务；发 `LIBRARY_SCAN` 审计 |
| 异常映射 | 正在扫描 `409 CA-SYS-003`；超上限 `CA-LIB-009` |
| 调用示例 | `curl -X POST -H "Authorization: Bearer $T" "http://localhost:8080/api/v1/libraries/2:scan?mode=INCREMENTAL"` |

| 项 | 契约 |
| --- | --- |
| 签名 | `GET /api/v1/libraries/{id}` 与 `GET /api/v1/libraries/{id}/stats` |
| 业务说明 | 完成判定的第 2~4 项（`scanState`、`lastScanAt`、`assetCount/imageCount/videoCount`） |
| 注意 | `library.assetCount` 字段与 `stats.assetCount` 在扫描完成时一致；**以 `stats` 为准** |
| 调用示例 | `curl -H "Authorization: Bearer $T" http://localhost:8080/api/v1/libraries/2/stats` |

#### 组 3：相册（复用）

| 项 | 契约 |
| --- | --- |
| 签名 | `POST /api/v1/albums` → `201` + `AlbumItem` |
| 入参 | `name="默认相册"`、`libraryId`、`isSmart=true`、**不传 `rule`**（=null 空规则） |
| 后置条件 | `kind=SMART`、`rule_json=null`；`assetCount` 动态求值；发 `ALBUM_CREATE` |
| 异常映射 | 库不存在 `CA-LIB-001`；规则字段非法 `CA-ORG-008`（本设计不触发）；权限 `CA-COM-004` |
| 调用示例 | `curl -X POST -H "Authorization: Bearer $T" -H "Content-Type: application/json" -d '{"name":"默认相册","libraryId":2,"isSmart":true}' http://localhost:8080/api/v1/albums` |

| 项 | 契约 |
| --- | --- |
| 签名 | `GET /api/v1/albums?libraryId={id}` → `List<AlbumItem>` |
| 业务说明 | 断言该库内 `默认相册` = 1 条（AC-L5） |
| 字段 | `id/name/libraryId/parentId/description/coverAssetId/assetCount/smart/kind/createdAt` |
| 调用示例 | `curl -H "Authorization: Bearer $T" "http://localhost:8080/api/v1/albums?libraryId=2"` |

| 项 | 契约 |
| --- | --- |
| 签名 | `GET /api/v1/albums/{id}` → `AlbumItem`；`GET /api/v1/albums/{id}/assets` → `List<TimelineItemDto>` |
| 业务说明 | `assetCount` 用于 390 判定；`/assets` 用于抽样与 `libraryId` 一致性 |
| **已知上限** | 智能相册 `/assets` 最多 **200** 条（`AlbumService.java:200`）；`assetCount` 最多统计 **2000**（`SmartQueryService.java:76`）→ 见 OQ-1 |
| 调用示例 | `curl -H "Authorization: Bearer $T" http://localhost:8080/api/v1/albums/2` |

#### 组 4：任务与系统（复用）

| 项 | 契约 |
| --- | --- |
| 签名 | `GET /api/v1/tasks/{id}` → `TaskDto{id,type,status,progress,doneUnits,totalUnits,lastError,...}` |
| 业务说明 | 扫描完成判定第 1 项；`status ∈ QUEUED/RUNNING/RESUMABLE/SUCCEEDED/FAILED/CANCELLED` |
| 调用示例 | `curl -H "Authorization: Bearer $T" http://localhost:8080/api/v1/tasks/12` |

| 项 | 契约 |
| --- | --- |
| 签名 | `GET /api/v1/system/components` → 12 项（7 组件 + 5 工具包） |
| 业务说明 | F29 断言 `face.model=NORMAL`（组件 id `face.model`）；F39 断言 `DISABLED/DEGRADED` |
| 调用示例 | `curl -H "Authorization: Bearer $T" http://localhost:8080/api/v1/system/components` |

#### 组 5：权限负向（复用）

| 角色 | 请求 | 期望 |
| --- | --- | --- |
| VIEWER | `POST /api/v1/storage/backends` | `403` + `CA-COM-004`，零实体 |
| EDITOR | 同上 | `403`（类级 `hasAnyRole('OWNER','ADMIN')`） |
| VIEWER | `POST /api/v1/libraries/{id}:scan` | `403` |
| VIEWER（前端） | 访问 `/settings/storage` | 路由守卫重定向 `/403`（F42） |

#### 组 6：启动初始化器（内部契约）

| 项 | 契约 |
| --- | --- |
| 类型 | `class LocalLibraryBootstrap implements ApplicationRunner`（`@Order(800)`） |
| 入口 | `run(ApplicationArguments)`；无返回值，异常全捕获 |
| 只读出口 | `BootstrapOutcomeRegistry.current()` → `BootstrapOutcome{state, reasonCode, backendId, libraryId, albumId, mountCreated, scanTaskId, scanState, counts, elapsedMs}` |
| 副作用 | 仅通过既有服务创建/查询实体；日志只含别名与计数 |
| 幂等 | 见 §2.1.3 B |
| 失败语义 | 不抛异常、不退出进程；`state ∈ {OK, SKIPPED, FAILED, PARTIAL, BUSY}` |

**结果快照字段（供验证脚本与单测断言）**

| 字段 | 取值 | 脱敏 |
| --- | --- | --- |
| `rootAlias` | 固定 `<local-library-root>` | 是 |
| `rootState` | `OK/MISSING/NOT_DIR/UNREADABLE/FORBIDDEN/INVALID` | 是 |
| `backendId/libraryId/albumId` | 实体 ID（**仅内部与日志用**） | 允许（非路径） |
| `entityCounts` | `{backends, libraries, mounts, albums}` | 是 |
| `scan` | `{submitted, taskId, skippedReason}` | 是 |
| `elapsedMs` | 整数 | 是 |

#### 组 7：脚本 CLI 契约

| 脚本 | 参数/环境变量 | 输出 | 退出码 |
| --- | --- | --- | --- |
| `final-screenshots.mjs` | `FINAL_USER/FINAL_PASSWORD`、`FINAL_VIEWER_USER/FINAL_VIEWER_PASSWORD`、`FINAL_SHARE_TOKEN?`、`FINAL_BASE`、`FINAL_BROWSER`、`FINAL_PHASE=positive\|viewer\|guest\|negative\|all`、`FINAL_VIEWPORT=1440x1000`、`FINAL_HEADFUL=1?` | `screenshots/final/*.png`、`manifest.json`、`REPORT.md`、stdout JSON 摘要 | `0` 全通过 / `1` 断言失败 / `2` 登录失败 / `3` 环境问题 |
| `check-doc-links.mjs` | `DOC_ROOT=docs`、`--include-root`（含根 README/CHANGELOG） | 三节文本 + `docs/_reports/docs-check.json` | `0` 通过 / `1` 存在 broken/缺字段/口径冲突 / `3` 目录缺失 |

#### 组 8：文档契约（13 类）

| 类 | 文件 | 最小大纲（≥5 节） |
| --- | --- | --- |
| 索引 | `docs/README.md` | 分类索引 / 角色入口 / 双轨说明 / 最近核对 / 更新触发点 |
| 产品/需求 | `docs/product/scope.md` | 目标用户 / 已实现能力 / 明确不做 / 术语 / 历史基线引用 |
| 架构 | `docs/architecture/overview.md` | 分层 / 模块边界 / 关键决策 / 部署形态 / 演进与偏差 |
| API | `docs/api/README.md` + `openapi.json` | 鉴权 / 统一响应 / 分页 / 幂等 / 错误码 / 快照再生成 |
| 数据模型 | `docs/data-model/README.md` | 实体关系 / 表清单 / Flyway V1~V5 对照 / 状态机 / 约束 |
| 部署 | `docs/deployment/README.md` | 环境要求 / dev / prod / 桌面 / 单 jar / 升级回滚 |
| 运维 | `docs/operations/runbook.md` | 启停 / 巡检三接口 / 日志 / 指标 / 重启台账 / 备份 |
| 测试与验收 | `docs/testing/strategy.md` + `acceptance-matrix.md` | 分层 / 命令 / 测试数（65）/ 矩阵 / 证据索引 |
| 用户手册 | `docs/user-guide/README.md` | 登录 / 时间轴 / 库 / 相册 / 人物 / 地图 / 搜索 / 回收站 / 分享 / 设置 |
| 安全与权限 | `docs/security/README.md` | 角色矩阵 / 令牌 / 审计 / 脱敏边界 / 密钥 |
| 备份恢复 | `docs/backup-restore/README.md` | 备份项 / 导出 / 恢复 / 演练 / 回滚 |
| 故障排查 | `docs/troubleshooting/README.md` | 端口 / H2 / 模型 / 地图 / 字体 / 文件锁 / 权限 / 存储 |
| 开发规范 | `docs/development/README.md` | 分支 / 提交 / 构建 / 测试 / 脚本 / 评审 / 文档触发点 |
| 变更日志/发布 | `CHANGELOG.md` + `docs/releases/v0.1.0.md` | Added/Changed/Fixed/Known issues / 升级 / 回滚 |

#### 组 9：证据契约（manifest schema v1）

| 字段 | 类型 | 约束 |
| --- | --- | --- |
| `schemaVersion` | string | `"1"` |
| `generatedAt` | string | ISO-8601 |
| `baseUrl` | string | `http://localhost:5173`（无查询串/凭据） |
| `items[].id/title/route/role/state/viewport/file/sha256/bytes/capturedAt/result/note` | — | `result ∈ {pass, data-dependent, blocked, failed}` |
| `summary.total/pass/data-dependent/blocked/failed` | number | `total = items.length` |
| `service.web/api/pid5173/apiRestartLedger/tempShare` | — | 不含口令/token/绝对路径 |

---

## 2.3 数据模型

### 2.3.1 设计目标

1. **零新增表、零新增列、零迁移**：复用 `V1~V5` 既有结构；初始化只写既有实体。
2. **五层关系可观察**：后端 → 挂载 → 库 → 资产 → 相册，每一层都能由既有接口读到。
3. **语义唯一**：同目录后端 1 条、同库默认相册 1 条、同库同后端挂载 1 条；不依赖数据库唯一索引（H2/PG 可移植）。
4. **可回滚**：删除顺序固定；删除目标库不影响 `家庭相册`；删除任何实体不影响目标目录文件。
5. **与 `spec.md §5` 术语一致**：默认相册 = "每库唯一的全量资产相册"，落地为 `Album(smart=true, rule=null)`。

### 2.3.2 模型实现

```plantuml
@startuml
skinparam classAttributeIconSize 0

class StorageBackend {
  name : String
  protocol : String
  rootPath : String
  readOnly : boolean
  status : BackendStatus
  lastCheckedAt : Instant
  lastError : String
}

class LibraryBackend {
  libraryId : Long
  backendId : Long
  includeSubdir : boolean
  enabled : boolean
}

class Library {
  name : String
  ownerId : Long
  timezone : String
  assetCount : long
  totalBytes : long
  scanState : ScanState
  lastScanAt : Instant
  dedupMode : String
}

class Asset {
  libraryId : Long
  backendId : Long
  storageKey : String
  fileName : String
  mime : String
  sizeBytes : long
  contentHash : String
  takenAt : Instant
  status : AssetStatus
}

class Album {
  libraryId : Long
  ownerId : Long
  name : String
  smart : boolean
  kind : String
  ruleJson : String
  assetCount : long
}

StorageBackend "1" -- "0..*" LibraryBackend : 被挂载
Library "1" -- "0..*" LibraryBackend : 拥有挂载
Library "1" -- "0..*" Asset : 索引归属
Library "1" -- "0..*" Album : 相册归属
Asset "0..*" -- "0..1" Album : 智能规则动态匹配\n(不落关联表)
@enduml
```

| 关系 | 基数 | 本设计写入值 | 唯一性策略 |
| --- | --- | --- | --- |
| `StorageBackend ↔ LibraryBackend` | 1 : 0..* | 目标后端 1 条挂载 | 应用层按 `libraryId+backendId` |
| `Library ↔ LibraryBackend` | 1 : 0..* | 1 条（`enabled=true`） | 同上 |
| `Library ↔ Asset` | 1 : 0..* | 390 条 `ACTIVE`，`video=false` | 扫描器按 `backendId+storageKey` upsert |
| `Library ↔ Album` | 1 : 0..* | 2 条（`默认相册` + 可能的其它） | `libraryId+name`（忽略大小写） |
| `Album ↔ Asset` | 0..* : 0..* | **智能相册不落 `album_asset`** | 由 `SmartQueryService` 动态求值 |

**生命周期与状态流转**

| 对象 | 创建 | 状态变化 | 销毁 |
| --- | --- | --- | --- |
| 目标后端 | bootstrap `create` 或 UI 创建 | `UNKNOWN → ONLINE`（test）；`ONLINE → OFFLINE`（目录失联） | 仅当无挂载（`CA-STO-004`） |
| 目标库 | bootstrap 或 UI | `IDLE → SCANNING → IDLE / ERROR` | 先删相册与挂载，再删库 |
| 挂载 | bootstrap 或 UI | `enabled=true`（本设计不改） | `unmount` → 该后端在本库资产置 `MISSING` |
| 默认相册 | bootstrap 或 UI | 无状态字段；`assetCount` 动态求值 | 删除相册不删资产 |
| 资产 | 扫描器 | `PENDING → ACTIVE`；未见 → `MISSING` → `DELETED` | 墓碑化，不物理删原件 |

**关键约束（与 spec §9 对齐）**

1. `rootPath` 期望值 = 配置路径的 `toRealPath()` 字符串（保留真实大小写）；比较用 `equalsIgnoreCase`。
2. `readOnly=true`、`protocol="local"`、`name="本地下载图库"`、`library.name="本地下载图库"`、`album.name="默认相册"`。
3. `album.smart=true`、`album.kind="SMART"`、`album.rule_json=NULL`（空规则）。
4. `library.timezone="Asia/Shanghai"`、`dedupMode="MERGE"`（默认，不改）。
5. 资产 `status=ACTIVE` 计入；`MISSING/DELETED` 不计入。
6. **不写 `album_asset`**（智能相册），因此不需要 500 条批量加入，也不会触发 `CA-LIB-008`。
---

## 2.4 配置与运行参数

### 2.4.1 `app.bootstrap.library.*`（新增，唯一生效入口）

| 键 | 类型 | 默认 | 来源 | 说明 |
| --- | --- | --- | --- | --- |
| `enabled` | boolean | `true` | `APP_BOOTSTRAP_LIBRARY_ENABLED` | `false` 时仅保留手动脚本/手工 UI，不做启动恢复 |
| `path` | string | `""` | `APP_LOCAL_LIBRARY_ROOT`（推荐） | **禁止**在 `application*.yml` 写真实路径；空 → `SKIPPED_NO_PATH` |
| `name` | string | `本地下载图库` | `APP_BOOTSTRAP_LIBRARY_NAME` | 后端名与库名共用同一常量（可分别覆盖：`...BACKEND_NAME` / `...LIBRARY_NAME` 为可选扩展，不默认暴露） |
| `album-name` | string | `默认相册` | `APP_BOOTSTRAP_LIBRARY_ALBUM_NAME` | 常量单一来源，文档/脚本/验收引用同名 |
| `read-only` | boolean | `true` | `APP_BOOTSTRAP_LIBRARY_READ_ONLY` | 显式传给 `CreateBackendRequest.readOnly` |
| `include-subdir` | boolean | `true` | `APP_BOOTSTRAP_LIBRARY_INCLUDE_SUBDIR` | 传给 `MountBackendRequest.includeSubdir` |
| `scan-below-asset-count` | int | `1` | `APP_BOOTSTRAP_LIBRARY_SCAN_BELOW_ASSET_COUNT` | `assetCount < 阈值` 或 `lastScanAt==null` 才提交扫描（spec 9.6 的"恢复资产阈值"） |
| `forbidden-roots` | list | `["web"]` | 一般不改 | 相对仓库根的禁止目录；实现里固定追加 `web/public/fonts` |
| `owner-username` | string | `""` | `APP_BOOTSTRAP_LIBRARY_OWNER_USERNAME` | 为空则取"第一个 OWNER"；生产多 OWNER 时可指定 |
| `fail-fast` | boolean | `false` | `APP_BOOTSTRAP_LIBRARY_FAIL_FAST` | `true` 仅供单测（让异常冒泡）；**生产默认 false**，保证启动不被阻断 |

Spring Boot 宽松绑定自动把 `APP_BOOTSTRAP_LIBRARY_*` 映射到 `app.bootstrap.library.*`；`path` 单独用 `APP_LOCAL_LIBRARY_ROOT` 更直观（两者均可，实现里以显式 `@Value`/属性绑定读取，不新增第二套默认值）。

### 2.4.2 启动命令与 H2 语义

| 场景 | 命令（要点） | 数据语义 | 期望结果 |
| --- | --- | --- | --- |
| dev 重启 | `java -Djavax.net.ssl.trustStoreType=WINDOWS-ROOT -jar server/target/cloudalbum-server-0.1.0.jar --spring.profiles.active=dev` + `APP_LOCAL_LIBRARY_ROOT` | H2 `mem` 重放 V1~V5 | 每次重启重建种子；bootstrap 重建 4 类实体并重扫 390 |
| prod 重启 | 同上 + `--spring.profiles.active=prod` + `APP_DATA_DIR` | H2 `file` 保留实体 | bootstrap 全部命中 → 跳过扫描，任务数不增 |
| 单测 | `BOOTSTRAP_LIBRARY_ENABLED=true` + 临时目录（`@TempDir`） | 上下文内 H2 mem | 3 次调用实体各 1；非法目录零实体 |
| 负向截图 | 同上 + `--app.ai.face.enabled=false` | 与 dev 相同 | `face.model=DISABLED`；F39 可采 |

配置纪律：

1. `application.yml` 只放"开关 + 默认名 + 阈值"，**不放路径**（AC-L14/D 脱敏与 AC-L13 可移植）。
2. 目标目录在仓库外、由环境变量注入；`run-dev.ps1`/`run-prod.ps1` 是否默认注入由执行者决定，**不得**把真实路径提交进脚本。
3. 解析基准仍是**进程工作目录**（继承 `spec-v3`/`spec-v2` 配置基准）；初始化器把相对路径解析为绝对路径后再落库，避免"换个 cwd 就变成另一条后端"。

---

## 2.5 风险与回滚

### 2.5.1 风险清单（在 spec §12 基础上补充技术风险）

| 编号 | 风险 | 触发条件 | 影响 | 缓解 |
| --- | --- | --- | --- | --- |
| R-1 | 初始化器抛异常导致启动失败 | 未捕获异常 / `fail-fast=true` 误用 | 8080 不可用，5173 连带白屏 | 全捕获；`fail-fast` 默认 false；单测覆盖异常注入 |
| R-2 | "半套配置" | 库建好、挂载失败 | 库可见但 0 资产且无挂载 | 逆序补偿 + `PARTIAL` 结果；验证脚本断言实体计数 |
| R-3 | 390 张首次扫描超 5 min | 磁盘慢/杀软拦截 | AC-L7/L10 超时 | 只读扫描 + 无缩略图生成；阈值跳过重复扫描；先测一次 `test()` |
| R-4 | 扫描失败自动重试 3 次 | 目录瞬时不可读 | `ERROR` 延迟可见（约数分钟） | 判据放宽到"≤5 min 内出现 ERROR"；日志记录 `attempt` |
| R-5 | 智能相册 `/assets` 200 上限被误判为失败 | 直接数 `/assets` 条数 | AC-L9 假失败 | 以 `assetCount` 为主判据（OQ-1），`/assets` 抽样 |
| R-6 | 路径比较在 Windows 大小写/短名下误判重复 | 手工输入 `c:\...` | 创建第二条后端 | `toRealPath()` + `equalsIgnoreCase`；验证两种写法 |
| R-7 | `web/**` 保护被绕过（软链指向） | 链接目录 | 5173 HMR 抖动/EBUSY | `toRealPath()` 后再判 `startsWith(repo/web)` |
| R-8 | 临时分享未清理 | 脚本中断 | 数据残留 | `FINAL_SHARE_TOKEN` 优先；`finally` 删除并写 manifest |
| R-9 | 截图把 loading 当完成态 | 等待策略不足 | 证据失真 | 完成态判定：`readyState` + 主区域非空 + 无 `.el-loading-mask` + 文案黑名单 |
| R-10 | 文档口径再次漂移 | 多人各写一份 | 验收争议 | 单一来源 + `check-doc-links.mjs` 口径节 + 发布前门禁 |
| R-11 | 回滚误删 `家庭相册` | 按名称模糊删除 | 演示库丢失 | 回滚只按"本次创建的 ID + 名称常量"精确删除；AC-L17 前后比对 |
| R-12 | 5173 被重启 | 误操作/脚本写 `web/**` | 证据链断裂（PID 变化） | 脚本只写 `data/tmp` 与 `screenshots/final`；启动前后记录 PID |

### 2.5.2 回滚矩阵

| 对象 | 回滚动作（顺序固定） | 命令要点 | 验证 | 不可回滚项 |
| --- | --- | --- | --- | --- |
| 初始化实体 | 相册 → 挂载 → 库 → 后端 | `DELETE /albums/{id}` → `DELETE /libraries/{id}/backends/{backendId}` → `DELETE /libraries/{id}` → `DELETE /storage/backends/{id}` | `GET /libraries` 不含目标库；`local` 后端数回到 1（演示后端） | `STORAGE_CREATE/LIBRARY_CREATE/ALBUM_CREATE` 审计（best-effort） |
| 扫描任务 | 取消运行中任务（可选） | `POST /tasks/{id}:cancel` | `status=CANCELLED` | 已入库资产的 MISSING 语义变化 |
| 目标目录 | **不执行任何操作** | — | 文件数 390、哈希集合不变 | — |
| 配置 | 清空 `APP_LOCAL_LIBRARY_ROOT` 或 `enabled=false` | 重启 8080 | 启动日志 `SKIPPED_NO_PATH` | — |
| 文档 | `git revert` 本次提交 | — | `check-doc-links.mjs` 退出码 0 | `doc/README.md` 的冻结 banner 可保留 |
| 截图证据 | 删除 `screenshots/final/`（整目录） | — | 既有 `screenshots/**.png` 不受影响 | 已发布的报告引用需同步移除 |
| 代码 | revert `system/bootstrap` + 3 个仓库方法 | — | `mvnw test` 65/65 | 已创建实体需按上表删除 |

---

## 2.6 开放问题与冲突单列

> 本节只列"与 spec 判据/默认建议存在张力"的项；**不改变 spec 的 AC 编号与含义**，只给出设计处置，供裁决。

| 编号 | 冲突/问题 | 事实依据 | 影响 | 设计处置（推荐） | 是否需裁决 |
| --- | --- | --- | --- | --- | --- |
| **OQ-1** | AC-L9 要求 `GET /albums/{id}/assets` 返回 **390** 条；实现上限 **200** | `AlbumService.java:197-207`（`smartAssetIds(album, 200)`） | 若按字面断言必失败 | 主判据改为 `GET /albums/{id}` 的 `assetCount=390`；`/assets` 断言"≤200 且每条 `libraryId` 匹配 + 首尾抽样可查"；V51 记录该上限为既有契约限制，**不改业务代码** | **是**（判据口径） |
| **OQ-2** | AC-SH2 要求"非 404 路由全覆盖"，但 F01~F44 未含 `/connect` | `web/src/router/index.ts:37-42`（26 条路由） | 路由覆盖缺口 | **追加 F45**（`/connect`，Web 模式下为"桌面连接不可用"提示态，`result=data-dependent`）；总数 45 ≥ 44，不破坏矩阵 | 否（设计已处置，需知会） |
| **OQ-3** | AC-L18 要求"扫描 `ERROR`"，但引擎对失败任务自动重试 3 次 | `app.task.max-attempts=3`、`InMemoryTaskEngine.execute()` 失败分支 | 错误态延迟可见 | 判据改为"触发扫描后 **≤5 min 内** 任务 `FAILED` + 库 `ERROR`"；验证脚本轮询而非立即断言 | 否 |
| **OQ-4** | `BackendService.create()` 先落库后测试，目录非法仍留 `OFFLINE` 后端 | `BackendService.java:79-81` | "零实体"只能靠初始化器前置校验保证 | 初始化器前置校验 + 失败按 ID 删除；**不修改** `BackendService`（避免影响既有 V 与 UI 行为）；UI 手工创建非法目录的既有行为不在本需求 AC 范围 | 否（边界需在文档写明） |
| **OQ-5** | 智能相册 `assetCount` 上限 2000 | `SmartQueryService.java:75-77` | 单库 >2000 时计数截断 | 390 不受影响；在 `docs/data-model` 与 `docs/troubleshooting` 登记 | 否 |
| **OQ-6** | `SUBMIT_SCAN` 失败是否回滚实体 | spec 8.1.3 异常 8（保留配置、资产 0）vs AC-L12（零实体） | 两种"失败"语义不同 | **区分阶段**：校验/实体阶段失败 → 回滚（零实体）；扫描提交失败 → 不回滚（配置完整、可恢复）；结果码分别 `FAILED` / `SCAN_PENDING` | 否（需在 verification 写清） |
| **OQ-7** | 路径是否允许写进 `application-dev.yml` | spec 9.6 禁止；AC-L13 要求 cwd 无关 | 写死路径会破坏可移植与脱敏 | **只允许环境变量注入**；`application.yml` 只有空默认；验证时用 `APP_LOCAL_LIBRARY_ROOT` | 否 |
| **OQ-8** | 目标库内已存在同名"默认相册"但为 **MANUAL** | 无唯一约束；UI 可手工创建 | 复用会得到非"全量"相册 | 复用前断言 `smart=true`；若命中 MANUAL → 结果 `PARTIAL` + 原因 `ALBUM_NAME_CONFLICT`，**不自动删除/改名**（需人工确认），并在 verification 单列 | **是**（异常处置口径） |
| **OQ-9** | F39/F40 负向态需要重启 8080 | Q8=A 已授权 | 服务中断 1 次 | 由执行者按 §2.7.3 台账执行；`final-screenshots.mjs` 的 `FINAL_PHASE=negative` **只采集不重启**；失败记 `blocked(negative-state)` 并引用 v3 证据 | 否（已授权） |

---

## 2.7 验证设计

### 2.7.1 V49~V75 映射（编号只追加，V1~V48 含义不变）

| V | AC | 方法 | 证据 |
| --- | --- | --- | --- |
| V49 | L1~L5 | 按名称/路径查询五层实体；断言各 1 条与关联正确 | `bootstrap-outcome.json`、`entities.json` |
| V50 | L6~L8 | 轮询四元组；资产名抽样（中文名首尾各 ≥5） | `stats.json`、`sample-assets.json` |
| V51 | L9 | `assetCount=390` + `/assets` ≤200 抽样 + `libraryId` 全匹配（OQ-1） | `album.json`、`album-assets.json` |
| V52 | L10 | 重启 1：五层 + 390（≤5 min） | `restart-r12.log`、三接口 JSON |
| V53 | L10~L11 | 重启 2 + 幂等（连续重启/单测 3 次） | `restart-r13.log`、`idempotency.json` |
| V54 | L12~L13 | 不存在/文件/不可读/`web/**`/相对路径两 cwd | `negative-matrix.json` |
| V55 | L18 | 目录移走 → OFFLINE/0/ERROR；恢复 → 390 | `degrade-before.json`、`degrade-after.json` |
| V56 | L15~L16 | 目录文件数/哈希集合不变；三角色 403 | `dir-hash.json`、`rbac.json` |
| V57 | L14 | 正则扫描日志/报告/manifest（`C:\\Users\\`、`/Users/`、`Administrator`） | `privacy-scan.json` |
| V58 | D1~D5 | 索引一跳、13 类、元数据、模板、`broken=0` | `docs-check.json` |
| V59 | D6~D9 | 8 组口径关键词唯一表述 | `wording-check.json` |
| V60 | D10 | 重新生成 `openapi.json` 并 diff | `openapi.diff` |
| V61 | D11~D12 | 表 ↔ 迁移对照；六类专项齐备 | `model-map.md`、文件清单 |
| V62 | D13~D14 | CHANGELOG 三主线 + 双向链接 | `link-check.json` |
| V63 | SH1~SH3 | 45 项 + 路由比对 + 入口清单 | `manifest.json`、`routes.json` |
| V64 | SH4 | F06/F20 显示 390 | `F06-*`、`F20-*` |
| V65 | SH5~SH6 | F39/F40/F41 | 截图 + `manifest.items[].result` |
| V66 | SH7 | F01/F06（OWNER）、F42（VIEWER）、F04/F05（匿名） | 截图 + 403 JSON |
| V67 | SH8~SH9 | 脱敏扫描 + 完成态/字节校验 | `privacy-scan.json`、`manifest.json` |
| V68 | SH10 | 5173 PID 不变；8080 台账 | `ledger.md`、`pids.json` |
| V69 | SH11~SH12 | 连跑 2 次文件不翻倍；报告互链 | 目录清单、`REPORT.md` |
| V70 | R2~R3 | `mvnw test` 65/65；`npm --prefix web run build` | surefire 摘要、构建日志 |
| V71 | R4~R6 | `build-single-jar.ps1`；依赖 diff；`git status` | 门禁输出、`diff` |
| V72 | R1 | V1/V2/V3/V4/V6/V7/V18/V29~V48 抽样复跑或引用"未变" | `regression.json` |
| V73 | R7 | `openapi` diff 零业务变更 | `openapi.diff` |
| V74 | L17 | `家庭相册` 资产数前后不变（24） | `demo-isolation.json` |
| V75 | 全部 | 总检（四元组 + 文档 + 证据 + 服务） | 汇总 `REPORT.md` |

### 2.7.2 截图矩阵（F01~F45，追加 F45）

| ID | 路由/入口 | 角色 | 状态 | 断言与等待要点 |
| --- | --- | --- | --- | --- |
| F01 | `/login` | 匿名 | 正常 | `input[autocomplete=username]` 可见；`button.submit` 存在 |
| F02 | `/setup` | 匿名 | 已初始化 | 断言被重定向到 `/login`（或页面提示已初始化） |
| F03 | `/403` | VIEWER | 受限 | 含"无权访问"文案 |
| F04 | `/s/{token}` | 匿名 | 需口令 | `input` 口令框 + 解锁按钮 |
| F05 | `/s/{token}` | 匿名 | 已解锁 | 资产网格非空；下载限制提示（如设限） |
| F06 | `/` | OWNER | 正常 | 缩略图 ≥1 + 时间分组；`stats.assetCount=390` |
| F07 | `/libraries/{id}/explorer` | OWNER | 正常 | 树 + 列表；根节点为目标库 |
| F08 | `/assets/{id}` | OWNER | 正常 | 大图 `img` 自然宽 >0 + 元数据区 |
| F09 | `/albums` | OWNER | 正常 | "默认相册"卡片可见且计数 390 |
| F10 | `/albums/{id}` | OWNER | 正常 | 网格非空（首屏） |
| F11 | `/people` | OWNER | 正常/空态 | 人物网格或原因区（`.face-reason`） |
| F12 | `/people/{id}` | OWNER | data-dependent | 可达则详情；否则记 404 证据 |
| F13 | `/map` | OWNER | 正常 | `canvas` 宽高 >0 + 聚类/地名层 |
| F14 | `/search` | OWNER | 正常 | 输入查询 → 结果列表非空 |
| F15 | `/shares` | OWNER | 正常 | 列表或空态（不创建业务分享，除临时项） |
| F16 | `/duplicates` | OWNER | 正常/空态 | 分组或"无重复"提示 |
| F17 | `/trash` | OWNER | 正常/空态 | 列表或空态 |
| F18 | `/tasks` | OWNER | 正常 | 至少 1 条 `SCAN` 且 `SUCCEEDED` |
| F19 | `/settings/storage` | OWNER | 正常 | `本地下载图库` 行 + `测试` 按钮（不点击） |
| F20 | `/settings/libraries` | OWNER | 正常 | 目标库行：资产数 390、`IDLE`、`lastScanAt` 非空 |
| F21 | `/settings/users` | OWNER | 正常 | 角色列（OWNER/VIEWER） |
| F22 | `/settings/devices` | OWNER | 正常 | 配对入口 |
| F23 | `/settings/security` | OWNER | 正常 | 会话/口令区 |
| F24 | `/settings/desktop` | OWNER | 正常 | 双模式说明 |
| F25 | `?tab=overview` | OWNER | 正常 | 指标卡 + 实例信息 |
| F26 | `?tab=tasks` | OWNER | 正常 | 任务表 |
| F27 | `?tab=config` | OWNER | 正常 | 白名单键列表 |
| F28 | `?tab=audit` | OWNER | 正常 | 过滤条 + 记录 |
| F29 | `?tab=components` | OWNER | 正常 | 12 项（7+5）；`face.model=NORMAL` |
| F30 | `?tab=backup` | OWNER | 正常 | 导出/恢复入口（不提交） |
| F31 | 挂载管理弹窗 | OWNER | 正常 | 对话框"挂载管理" + "已挂载"标签 |
| F32 | 分享创建弹窗 | OWNER | 正常 | 口令/有效期/限制字段（不提交） |
| F33 | 重装确认弹窗 | OWNER | NORMAL | 二次确认（**不提交**） |
| F34 | 上传抽屉 | OWNER | 正常 | 拖拽区 + 队列 |
| F35 | Explorer 树展开 | OWNER | 正常 | 多级节点展开 |
| F36 | 树内搜索 | OWNER | 正常 | 搜索结果区 |
| F37 | 树批量选择 | OWNER | 正常 | 多选 + 批量工具条 |
| F38 | 树右键菜单 | OWNER | 正常 | 上下文菜单可见 |
| F39 | `?tab=components` | OWNER | DEGRADED | `face.model` 红色/降级标签 + 原因 + 入口 |
| F40 | `/map` | OWNER | 404 注入 | 警告条唯一、toast=0、`canvas` 仍在 |
| F41 | `/search?q=__none__` | OWNER | 空态 | "无结果"文案，非错误页 |
| F42 | `/settings/storage` | VIEWER | 受限 | 重定向 `/403` |
| F43 | `?tab=components` → 离线校验 | OWNER | NORMAL | verdict + 文件结果（不写模型目录） |
| F44 | `?tab=components` → 重新加载 | OWNER | NORMAL | 成功/耗时；**PID 不变** |
| **F45** | `/connect` | 匿名 | Web 不可达 | 渲染连接页/提示；`result=data-dependent`（OQ-2） |

### 2.7.3 重启台账模板（8080 专用，5173 全程不动）

| 批次 | 目的 | 旧 PID | 新 PID | 时间窗 | 命令行（脱敏） | 三接口复核 | 结果 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| R12 | 首轮恢复（AC-L10 第 1 次） |  |  |  | `java … --spring.profiles.active=dev` + env | `/actuator/health`、`/libraries`、`/system/components` |  |
| R13 | 二次恢复 + 幂等（AC-L10/L11） |  |  |  | 同 R12 | 同上 + `/tasks` 计数 |  |
| R14 | F39 负向（`--app.ai.face.enabled=false`） |  |  |  | 同上 + 关闭人脸 | `/system/components`（`face.model=DISABLED`） |  |
| R14' | 恢复基线（重新打开人脸） |  |  |  | 同 R12 | 三接口 + `face.model=NORMAL` |  |

纪律（继承 v3）：只停 8080；不改 5173；不 kill 无关进程；每次重启必须记录"旧 PID → 新 PID、命令行、时间窗、三接口、恢复结论"；5173 PID 前后一致（AC-SH10）。

### 2.7.4 不回归门禁

| 门禁 | 命令 | 通过标准 |
| --- | --- | --- |
| 后端测试 | `.\server\mvnw.cmd -f server/pom.xml test` | 65/65（不减少；新增 bootstrap 单测后可增加） |
| 前端构建 | `npm --prefix web run build` | `vue-tsc --noEmit` + 构建成功（前端零改动） |
| 发布物 | `.\scripts\build-single-jar.ps1` | `BUILD SUCCESS` + geo/字体门禁通过 |
| 契约 | 重新生成 `docs/api/openapi.json` | 除 `info` 外 diff 为空 |
| 文件卫生 | `git status --short` | 无目标目录文件、无 `data/models/face`、无 `web/public/fonts` 变更 |
| 依赖 | `git diff -- server/pom.xml web/package.json` | 无变更（AC-R6） |
| V 抽样 | V1/V2/V3/V4/V6/V7/V18/V29~V48 | 复跑通过或引用 v3 证据并标"未变" |

### 2.7.5 证据目录结构

```text
screenshots/final/
├── F01-login.png … F45-connect.png
├── manifest.json          # schemaVersion=1，最后写
└── REPORT.md              # 矩阵结论 / 限制 / 服务状态 / 临时分享记录

docs/_reports/
├── docs-check.json        # 链接/元数据/口径
├── openapi.diff
├── privacy-scan.json
├── idempotency.json
├── restart-r12.log / restart-r13.log / restart-r14.log
└── regression.json
```

> **完成标志**：`design.md` 到此结束；`tasks.md` 由 `spec-task-agent` 依据本文件生成，本阶段不产出任务拆分、不写业务代码。