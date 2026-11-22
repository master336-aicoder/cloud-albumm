---
feature_ids: [F-SYS-02, F-DOC-01, F-QA-01]
related_features: [F-SYS-01, F-FACE-01, F-FACE-02, F-MAP-01]
topics: [local-library, storage-backend, mount, default-album, idempotent-bootstrap, documentation, screenshots, acceptance, no-regression]
doc_kind: tasks
created: 2026-11-17
spec: ./spec.md
design: ./design.md
baseline_verifications:
  - ../face-cluster-and-system-status/verification-v3.md
  - ../map-place-labels/verification-v2.md
inherits: [服务保护(5173 禁重启 / 8080 可重启且必须记账), 验收口径(HTTP 200/202 不是成功判据), 配置基准(相对路径按进程工作目录解析), 脱敏与证据不外泄凭据, 幂等与重启纪律]
---

# 系统最终化（F-SYS-02 / F-DOC-01 / F-QA-01）编码任务清单

> **唯一实现依据**：`docs/features/system-finalization/design.md`（§1.1~§2.7 全部结论、OQ-1~OQ-9）。
> **需求依据**：`docs/features/system-finalization/spec.md`（`AC-L1..L18 / AC-D1..D14 / AC-SH1..SH12 / AC-R1..R8`）。
> **继承依据**：`../face-cluster-and-system-status/verification-v3.md`（5173=71016 未重启、8080 五步台账、65/65）、`../map-place-labels/verification-v2.md`（`data/maps` 正本、`web/public/fonts` 11 分片禁触、V7 404 注入范式）。
> **本文档只做任务规划**，不写任何业务代码、不改任何业务实现；编码由后续执行阶段按本清单推进。
> **范围红线**：不新增 HTTP 业务端点、不新增表/列/迁移、不改 `ScanTaskHandler / SmartQueryService / LocalFileSystemAdapter / PathGuard`、前端零改动。

---

## 0. 执行约定

### 0.1 标记、复杂度与完成定义

| 标记 | 含义 |
| --- | --- |
| **必改** | 直接决定某条 AC 成立，缺失即视为任务失败 |
| **建议** | 消除漂移、提升可观测性；不阻塞但强烈建议本轮完成 |
| **可选** | 依赖用户决策或外部条件；未执行须在 `verification.md` 记 `blocked/skipped` + 原因 |

复杂度：`XS` ≤0.5h，`S` 0.5–1.5h，`M` 1.5–3h，`L` 3–6h（含自测，不含阶段验收）。

**完成定义（DoD）**：任务同时满足三项——①产物落盘（代码/配置/文档/脚本/证据）；②有可复现的验证手段（单测、脚本、接口 JSON 或目录哈希）；③结论写入 `docs/features/system-finalization/verification.md` 对应 V 行（通过 / 未通过 / blocked + 原因 + 证据文件名）。

### 0.2 服务保护硬约束（最高优先级，任何任务不得违反）

1. **5173 全程禁止重启、禁止 kill、禁止改 `vite.config.*`**；每个阶段开始时记录 PID，阶段结束时复核 PID 不变（AC-SH10 / AC-R8）。
2. **禁止触碰 `web/public/fonts/**`**：不得创建、删除、移动、改写任何分片（Vite 监听会 `EBUSY`，直接摧毁 5173）。
3. **禁止向 `web/**` 写入任何运行期文件**；脚本临时文件只允许写 `data/tmp/**` 或系统临时目录。
4. **8080 允许重启**，每次必须五步留痕：①记录旧 PID + 完整命令行；②只停 8080 的 java 进程（按 PID，禁止 `Stop-Process -Name java`）；③用同一条命令行 + 新 jar（cwd=仓库根）启动；④采证；⑤复核 `/actuator/health`、`/api/v1/libraries`、`/api/v1/system/components` 三接口并记录新 PID。
5. **改后端代码后先打包再重启**：`server\mvnw.cmd -f server\pom.xml -DskipTests package`；8080 运行物是 `server/target/cloudalbum-server-0.1.0.jar`（非 `spring-boot:run`）。
6. **禁止用 `scripts/run-dev.ps1` / `run-dev.cmd` 重启 8080**（会连带拉起 Vite，等同重启 5173）。
7. **禁止修改目标目录**：不得 rename、移动、删除、改 ACL、写文件；只允许 `Files.exists/isDirectory/isReadable/toRealPath/list/readAttributes` 与只读 sha256。每次采集前后核对"文件数=390 + 文件名/大小集合哈希 + 抽样 sha256"。
8. 凭据只来自环境变量；证据、日志、报告、manifest 不得含口令、token、refresh cookie、分享口令、完整 URL 查询串、用户目录绝对路径。

### 0.3 阶段依赖与执行顺序

```text
P1 本地库引导（代码/配置/单测）
 └─ CP1 编译 + 单测 + 前端构建
     └─ P2 启动与恢复验证（R12 / R13 / 降级 / 只读 / 权限）
         └─ CP2 四元组 390 + 实体计数 + 目录哈希不变
P3 文档体系（可与 P1/P2 并行；不依赖运行态）
 └─ CP3 链接/元数据/口径校验退出码 0
P4 截图矩阵与脚本（positive 阶段依赖 P1/P2 的 390 资产；negative 依赖 8080 重启授权）
 └─ CP4 45 项 + manifest + REPORT + 连跑两次不翻倍
P5 总验收（依赖 P1~P4 全部结论）
 └─ CP5 V49~V75 + 单 jar 门禁 + 服务收口 + verification.md
```

**阶段并行建议**：P3 可在 P1 编码完成后立即启动；P4 的脚本基座（4.1/4.2/4.7）可在 P2 执行期间先行开发；positive 采集必须等 CP2 通过。

### 0.4 开放问题落地（与 spec/design 一致）

| 编号 | 落地方式 | 任务位置 |
| --- | --- | --- |
| **OQ-1**（【待用户确认】） | 默认相册判据 = `GET /albums/{id}` 的 `assetCount=390` 为主；`/albums/{id}/assets` 断言"≤200 且每条 `libraryId` 匹配 + 首尾抽样可查"，**不**按字面断言 390 条 | 1.6 / 2.8 / 5.1 |
| **OQ-2** | 截图矩阵追加 **F45 `/connect`**，总数 45 项；`result=data-dependent` | 4.2 / 5.4 |
| **OQ-3** | 扫描 ERROR 判据为"触发后 ≤5 min 内任务 FAILED + 库 ERROR"（重试 3 次耗尽） | 2.5 |
| **OQ-4** | 不修改 `BackendService`；零实体由初始化器前置校验 + 按 ID 补偿保证 | 1.3 / 1.7 |
| **OQ-6** | 校验/实体阶段失败 → 回滚（零实体）；扫描提交失败 → **不回滚**，结果 `SCAN_PENDING` | 1.7 / 1.8 |
| **OQ-7** | 路径只允许环境变量注入；`application*.yml` 不写真实路径 | 1.1 / 2.1 |
| **OQ-8**（【待用户确认】） | 命中同名 **MANUAL** 相册 → `state=PARTIAL` + `ALBUM_NAME_CONFLICT`，**不自动删除/改名** | 1.6 / 1.7 |
| **OQ-9** | F39 负向态由 8080 `--app.ai.face.enabled=false` 构造（R14），脚本只采集不重启 | 4.6 |

### 0.5 关键红线（逐条对应任务）

| 红线 | 落地任务 |
| --- | --- |
| 幂等键为语义键，**禁止写死实体 ID**（dev 内存库重启 ID 会变） | 1.4 / 1.6 / 2.3 |
| 先校验后落库；失败零实体 | 1.3 / 1.6 / 1.7 |
| 失败按 `相册→挂载→库→后端` 逆序补偿，仅删本次 `created` | 1.7 |
| `readOnly=true` 显式传，不依赖服务端默认 | 1.6 |
| 扫描只在 `assetCount < 阈值` 或 `lastScanAt == null` 时提交 | 1.8 |
| 完成判定四元组：任务 `SUCCEEDED` + `scanState=IDLE` + `lastScanAt` + `assetCount=390` | 2.2 / 2.3 / 5.1 |
| 默认相册 = SMART + 空规则（`isSmart=true`、`rule` 不传） | 1.6 |
| `toRealPath()` 归一 + `web/**`（含 `web/public/fonts`）拒绝 | 1.3 |
| 日志/摘要/证据只用 `<local-library-root>` 别名 | 1.2 / 2.7 / 4.8 |
| `doc/` 冻结、`docs/` 唯一现行入口 | 3.1 / 3.7 |
| 截图原子写、manifest 最后写、同名覆盖可重跑 | 4.1 / 4.7 / 4.8 |
| 不修改目标目录、不写 `web/**`、5173 不重启 | 0.2 / 2.1 / 2.5 / 5.9 |

---

## 1. P1 本地库引导（P1-01 ~ P1-10）

### 1.1 新增 `app.bootstrap.library.*` 配置契约（必改 · M）

- [ ] 目标：为启动初始化器提供唯一配置入口，且不含任何真实路径。
- 文件/组件：`server/src/main/java/com/cloudalbum/common/config/AppProperties.java` 新增 `Bootstrap` → `Bootstrap.Library` 嵌套类（`enabled/path/name/albumName/readOnly/includeSubdir/scanBelowAssetCount/forbiddenRoots/ownerUsername/failFast`）；`server/src/main/resources/application.yml` 新增 `app.bootstrap.library` 默认段（`enabled=true`、`album-name=默认相册`、`read-only=true`、`include-subdir=true`、`scan-below-asset-count=1`、`forbidden-roots=[web]`、`path` 为空、`fail-fast=false`）。
- 验收标准：AC-L13（相对路径按 cwd 解析后落库）、AC-L14（配置无个人路径）、AC-D9（启动参数口径）；`application*.yml` 全文不出现目标目录、`C:\Users`、`Administrator`。
- 验证方法：`mvnw -f server/pom.xml -DskipTests compile`；`rg -n "Baida|baidu_images|Administrator" server/src/main/resources` 零命中；配置绑定由 1.9 单测断言。
- 备注：`path` 只经 `APP_LOCAL_LIBRARY_ROOT` 注入（design §2.4.2）；`owner-username/fail-fast` 为内部键，前端与 OpenAPI 均不暴露。

### 1.2 新增路径别名工具 `LibraryRootAlias`（必改 · XS）

- [ ] 目标：把目标目录在日志/摘要中的表述固定为 `<local-library-root>`，且不泄露任何路径片段。
- 文件/组件：新增 `server/src/main/java/com/cloudalbum/system/bootstrap/LibraryRootAlias.java`，提供常量 `ALIAS` 与 `describe(Path)`（仅返回别名 + 可用性状态），**不改** `system/diagnostics/PathMasker.java`。
- 验收标准：AC-L14、AC-L16（管理员页真实路径仍按既有契约展示，不在此工具范围）。
- 验证方法：1.9 单测断言输出不含 `\`、盘符、用户名；2.7 正则扫描复用。

### 1.3 实现 `LocalLibraryPathPolicy` 前置校验（必改 · M）

- [ ] 目标：在创建任何实体之前完成路径判定，非法输入零实体。
- 文件/组件：新增 `server/src/main/java/com/cloudalbum/system/bootstrap/LocalLibraryPathPolicy.java` 与 `PathVerdict`（`state`：`OK/MISSING/NOT_DIR/UNREADABLE/FORBIDDEN/INVALID_CHARS/TOO_LONG`、`normalized`、`reasonCode`）。规则：空白→交由 bootstrap 记 `SKIPPED_NO_PATH`；长度 >1024→`ROOT_TOO_LONG`；含 `\x00-\x1F`/`\x7F`→`ROOT_INVALID_CHARS`；`Path.of(x).toAbsolutePath().normalize()`；`Files.exists/isDirectory/isReadable`（Windows 追加一次 `Files.list` 探测）；`toRealPath()` 归一（盘符大小写、短名、软链）；仓库根探测（cwd 向上 ≤3 层同时含 `web/` 与 `server/`），命中后 `real.startsWith(repo/web)` → `ROOT_FORBIDDEN`（固定追加 `web/public/fonts`）。
- 验收标准：AC-L12（不存在/文件/不可读/`web/**` → 拒绝且零实体）、AC-L13（相对路径无歧义）、AC-L15（只读）、AC-L18 前置。
- 验证方法：1.9 的 `LocalLibraryPathPolicyTest`（≥10 例，含 `c:\` 与 `C:\` 两种写法、尾分隔符、`.`/`..`、软链指向 `web/`）；V54 负向矩阵。
- 备注：`data/**` 之外的仓库内目录、系统盘根仅 WARN 不拒绝（design §2.1.3 C），不得扩大拒绝面。

### 1.4 新增仓库派生查询（必改 · S）

- [ ] 目标：让五层实体可用"语义键"查询，避免任何写死 ID。
- 文件/组件：`server/src/main/java/com/cloudalbum/library/repository/LibraryRepository.java` 新增 `Optional<Library> findFirstByNameAndOwnerIdOrderByIdAsc(String name, Long ownerId)`；`server/src/main/java/com/cloudalbum/acc/repository/AppUserRepository.java` 新增 `List<AppUser> findByRoleOrderByIdAsc(Role role)`；复用 `storage/repository/StorageBackendRepository.findByProtocolOrderByIdAsc("local")` 与 `organize/repository/AlbumRepository.findByLibraryIdAndNameIgnoreCase`。
- 验收标准：AC-L2/L4/L5/L11；不新增表、列、迁移，不改既有方法签名。
- 验证方法：`mvnw -f server/pom.xml -DskipTests compile`；1.9 单测通过派生查询完成复用断言。
- 备注：后端按 `protocol + toRealPath` 归一比较（`equalsIgnoreCase` + 去尾分隔符），不得把 `data/sample-photos` 误判为目标目录。

### 1.5 新增初始化结果快照 `BootstrapOutcome` / `BootstrapOutcomeRegistry`（必改 · S）

- [ ] 目标：让初始化结果可被日志、单测与验证脚本观察，且**不新增 HTTP 端点**。
- 文件/组件：新增 `server/src/main/java/com/cloudalbum/system/bootstrap/BootstrapOutcome.java`（`state ∈ OK/SKIPPED/FAILED/PARTIAL/BUSY`、`reasonCode`、`rootAlias/rootState`、`backendId/libraryId/albumId`、`entityCounts{backends,libraries,mounts,albums}`、`scan{submitted,taskId,skippedReason}`、`compensationFailed[]`、`elapsedMs`）与 `BootstrapOutcomeRegistry.java`（`volatile` 快照 + `current()`，仅包内可写）。
- 验收标准：AC-L1/L14（结果可观察、路径已脱敏）；design §2.2.2 组 6 字段清单。
- 验证方法：1.9 单测断言 `state` 与计数；2.2/2.3 从启动日志与快照复核。
- 备注：`backendId/libraryId/albumId` 仅内部与日志使用，不得进入截图 manifest/报告。

### 1.6 实现 `LocalLibraryBootstrap` 主流程（必改 · L）

- [ ] 目标：启动期幂等建立"后端 → 库 → 挂载 → 默认相册"，并完成条件扫描。
- 文件/组件：新增 `server/src/main/java/com/cloudalbum/system/bootstrap/LocalLibraryBootstrap.java`（`implements ApplicationRunner`、`@Order(800)`）。流程：`static ReentrantLock.tryLock()`（失败→`BUSY` 直接返回）→ `LocalLibraryPathPolicy.validate()` → 解析 OWNER（`ownerUsername` 优先，否则第一个 OWNER；无 OWNER→`FAILED(NO_OWNER)`）→ 后端（`findByProtocolOrderByIdAsc("local")` + `toRealPath` 归一比较，命中复用；否则 `BackendService.create(name, "local", rootPath, true, config)` **显式 readOnly=true**）→ 断言 `status=ONLINE` → 库（`name + ownerId` 查询，命中复用；否则 `LibraryService.create`，`timezone=Asia/Shanghai`）→ 挂载（`existsByLibraryIdAndBackendId` 命中复用；否则 `LibraryService.mount(includeSubdir=true)`）→ 相册（`findByLibraryIdAndNameIgnoreCase("默认相册")`：命中且 `smart=true` 复用；命中但 `MANUAL` → `PARTIAL/ALBUM_NAME_CONFLICT` 不删改【待用户确认 OQ-8】；未命中 `AlbumService.create(isSmart=true, rule 不传)`）。
- 验收标准：AC-L1~L5、AC-L11、AC-L17（只操作目标库，不碰 `家庭相册`）。
- 验证方法：1.9 单测（首次创建 + 重复复用）；V49（五层实体各 1 条且关联正确）。
- 备注：全流程异常捕获，`failFast=false` 时只 `log.warn` + 快照 `FAILED`，**不得让启动失败**；不建大事务，逐实体调用既有 `@Transactional` 服务。

### 1.7 实现逆序补偿与 `PARTIAL` 语义（必改 · M）

- [ ] 目标：失败时不留半套配置，且明确区分"回滚"与"可恢复降级"。
- 文件/组件：`LocalLibraryBootstrap` 内私有补偿方法：顺序固定 `album → mount → library → backend`，仅删除本次标记 `created=true` 的实体（`AlbumService.delete` / `LibraryService.unmount` / `LibraryService.delete` / `BackendService.delete`）；每步独立 try/catch，失败记入 `compensationFailed[]` 并把整体置 `PARTIAL`；扫描提交失败**不回滚**（`SCAN_PENDING`，OQ-6）。
- 验收标准：AC-L12（零实体）、AC-L18（可恢复降级）、AC-L5（同名冲突不误删）、AC-L17（不得按名称模糊删除）。
- 验证方法：1.9 异常注入单测（库创建失败、挂载失败、相册失败三组）；V54/V55。
- 备注：补偿删除会产生 `STORAGE_DELETE/LIBRARY_DELETE/ALBUM_DELETE` 审计，属 best-effort，须在结果摘要注明"审计不可回滚"。

### 1.8 实现"仅缺资产时提交扫描"（必改 · M）

- [ ] 目标：重启不重复触发扫描、不无限增长任务；扫描互斥按"已在扫描"而非失败处理。
- 文件/组件：`LocalLibraryBootstrap`：确认挂载存在后读取 `LibraryService.stats()`；仅当 `assetCount < scanBelowAssetCount` 或 `lastScanAt == null` 时调用 `LibraryService.scan(id, "INCREMENTAL", null, ownerId)`（**沿用缺省小时键**，禁止固定幂等键）；捕获 `ErrorCode.SYS_003` → 记 `scan.skippedReason=already-scanning`，`state` 不为 FAILED。
- 验收标准：AC-L6/L7/L10/L11。
- 验证方法：V50（四元组）、V53（连续 3 次 `assetCount` 与 SCAN 任务数不增）。
- 备注：202 只用于拿 `taskId`，不作为完成判据。

### 1.9 新增 bootstrap 单测（必改 · L）

- [ ] 目标：把路径负向矩阵与幂等 3 次固化为可重复单测。
- 文件/组件：新增 `server/src/test/java/com/cloudalbum/system/bootstrap/LocalLibraryPathPolicyTest.java`（≥10 例：空、超长、控制字符、不存在、是文件、不可读、软链、`web/**`、相对路径、盘符大小写）；新增 `.../LocalLibraryBootstrapTest.java`（`@SpringBootTest` + `@TempDir`：首次创建、同一上下文连续 3 次调用实体各 1、扫描任务数不增、非法目录零实体、`MANUAL` 冲突 `PARTIAL`、`failFast=true` 异常冒泡）。
- 验收标准：AC-L11/L12/L13/L18；单测数不低于 65，且新增用例全部通过。
- 验证方法：`server\mvnw.cmd -f server/pom.xml test`；surefire 摘要写入 `docs/_reports/`。
- 备注：单测临时目录只能在 `target/`、`@TempDir` 或 `data/tmp/**`，不得指向真实目标目录做写操作。

### 1.10 阶段检查点 CP1（必改 · S）

- [ ] 目标：确认 P1 产物可编译、可测、不破坏前端基线。
- 文件/组件：无新增文件；记录到 `docs/features/system-finalization/verification.md`（P1 段）。
- 验收标准：AC-R2（后端测试通过且不减少）、AC-R3（前端构建通过）、AC-R6（无依赖变更）。
- 验证方法：①`server\mvnw.cmd -f server\pom.xml -DskipTests compile`；②`server\mvnw.cmd -f server\pom.xml test`；③`npm --prefix web run build`；④`git diff -- server/pom.xml web/package.json` 为空。**本检查点不重启 5173/8080。**

---

## 2. P2 启动与恢复验证（P2-01 ~ P2-08）

> P2 全程遵守 §0.2；每次 8080 重启都必须先 `-DskipTests package`，再按五步台账执行。5173 只记录 PID，不碰。

### 2.1 建立执行基线与只读快照（必改 · M）

- [ ] 目标：为后续所有阶段提供可对照的"服务/目录/数据"基线。
- 文件/组件：记录 `5173` 与 `8080` 的 PID、命令行；采集 `GET /actuator/health`、`GET /api/v1/libraries`、`GET /api/v1/libraries/1/stats`（`家庭相册=24`）、`GET /api/v1/system/components`；目标目录记录"文件数=390 + 文件名/大小排序后的集合哈希 + 抽样 10 个文件 sha256"；产物写 `docs/_reports/p2-baseline.json`（不含绝对路径）。
- 验收标准：AC-L17（基准 24）、AC-L15（只读基准）、AC-SH10/AC-R8（服务基准）。
- 验证方法：文件数 = 390；集合哈希在 P2/P4/P5 三次采集一致；`5173 PID` 与 verification-v3 记录的 71016 一致性说明（若已变化须注明原因）。
- 备注：只读校验命令必须使用 `Get-ChildItem -File`（不递归写、不 touch）；哈希输出只保留摘要，不写绝对路径。

### 2.2 R12 重启 1：自动恢复与四元组（必改 · L）

- [ ] 目标：验证 dev 冷启动后五层实体自动重建、390 资产自动恢复。
- 文件/组件：五步台账写入 `docs/_reports/restart-r12.log` + `verification.md`；依赖 `LocalLibraryBootstrap` 与 `APP_LOCAL_LIBRARY_ROOT`。
- 验收标准：AC-L1~L7、AC-L10（重启 1）。
- 验证方法：V52——重启后 ≤5 min 轮询 `GET /tasks/{taskId}`=`SUCCEEDED`、`GET /libraries/{id}` `scanState=IDLE` 且 `lastScanAt` 非空、`GET /libraries/{id}/stats` `assetCount=390/imageCount=390/videoCount=0`；再核对 `本地下载图库` 后端 1、库 1、挂载 1、默认相册 1。
- 备注：禁止把 `202`、`SCANNING`、HTTP 200 当作完成；旧/新 PID 必须成对记录。

### 2.3 R13 重启 2 + 幂等 ≥3 次（必改 · L）

- [ ] 目标：证明重启不产生重复实体、不重复提交扫描。
- 文件/组件：台账写 `docs/_reports/restart-r13.log`；幂等快照写 `docs/_reports/idempotency.json`（含单测 3 次结果与两周重启计数）。
- 验收标准：AC-L10（重启 2）、AC-L11（幂等 ≥3 次、同时刻扫描任务 ≤1）。
- 验证方法：V53——重启 2 后实体计数与 R12 相同；`SCAN` 任务总数不增加；`GET /api/v1/libraries` 中同名库仍为 1；引用 1.9 单测"连续 3 次调用实体各 1"。
- 备注：若 dev 内存库每次重启 ID 变化，只允许比较"数量 + 语义 + 名称"，**禁止**断言 ID 相同。

### 2.4 prod file 连续重启验证（建议 · M）

- [ ] 目标：验证持久库场景下"全部命中 → 跳过扫描"。
- 文件/组件：`docs/_reports/restart-prod.log`；使用 `--spring.profiles.active=prod` + 独立 `APP_DATA_DIR`（临时目录，不污染仓库 `data/`）。
- 验收标准：AC-L10/L11（持久化语义）、AC-D8（H2 口径有实测支撑）。
- 验证方法：连续 2 次启动，实体计数不变、`SCAN` 任务数不增、启动日志出现 `SKIPPED`/复用摘要；退出后清理临时 `APP_DATA_DIR`。
- 备注：如用户不要求本轮执行，记为 `skipped(待用户确认)`，不得写成通过。

### 2.5 失败降级与恢复（必改 · L，**替代 design 的"移动目标目录"做法**）

- [ ] 目标：构造"目录不可用"并验证降级与恢复，且**不修改目标目录**。
- 文件/组件：在 `data/tmp/degrade-library/` 创建含 3~5 张 jpg 的临时目录（测试素材从 `data/tmp` 生成或复制现有样例，禁止从目标目录复制必要数据外的任何写操作）；以独立库名 `降级验证库` + `APP_LOCAL_LIBRARY_ROOT=data/tmp/degrade-library` 启动 8080（批次 R14a）；随后删除该临时目录模拟不可用；恢复时重建同名目录。
- 验收标准：AC-L18（不可用 → 后端 `OFFLINE`、库资产 0、扫描 `ERROR`；恢复 → 资产回到临时目录数量；目标库 390 与 `家庭相册=24` 不受影响）。
- 验证方法：V55——阶段 A：`test()` 后 `status=OFFLINE`、`stats.assetCount=0`、轮询 ≤5 min 内任务 `FAILED` + 库 `ERROR`（OQ-3，勿把首次失败当终态）；阶段 B：恢复目录 → `POST /storage/backends/{id}:test`=`ONLINE` → `POST /libraries/{id}:scan` → 四元组成立；阶段 C：清理临时库/后端（先删相册与挂载）。
- 备注：本任务**禁止** rename/移动/改 ACL 目标目录；若必须验证"目标目录失联"，只能引用既有设计结论并记 `blocked(no-safe-construction)`。

### 2.6 只读、权限与只读原件校验（必改 · M）

- [ ] 目标：证明 `readOnly=true` 生效、目标目录零写入、三角色权限正确。
- 文件/组件：`docs/_reports/dir-hash.json`、`docs/_reports/rbac.json`。
- 验收标准：AC-L3（`readOnly=true` + `ONLINE`）、AC-L15（文件数/哈希集合不变、无 `.part`/临时文件）、AC-L16（VIEWER/EDITOR 调 `POST /storage/backends` → 403 `CA-COM-004`；VIEWER 调 `POST /libraries/{id}:scan` → 403）。
- 验证方法：V56——再次采集目录快照与 2.1 对比；`GET /storage/backends?protocol=local` 断言目标后端 `readOnly=true`；三种角色令牌分别调用并记录状态码与错误码；`git status --short` 无目标目录文件。
- 备注：管理员设置页显示真实 `rootPath` 属既有契约，不计违规（Q7=A）。

### 2.7 脱敏扫描与演示库隔离（必改 · S）

- [ ] 目标：新增口径零泄露，演示库零改动。
- 文件/组件：`docs/_reports/privacy-scan.json`、`docs/_reports/demo-isolation.json`。
- 验收标准：AC-L14（新增日志/摘要/报告零命中 `C:\\Users\\`、`/Users/`、`Administrator`，且出现 `<local-library-root>`）、AC-L17（`家庭相册` 资产数仍为 24）。
- 验证方法：V57 + V74——对 `logs/**`、`docs/_reports/**`、`screenshots/final/**`（若已存在）做正则扫描；`GET /api/v1/libraries/1/stats` 前后比对。
- 备注：只扫描本轮新增产物，不把既有历史证据纳入失败判定。

### 2.8 阶段检查点 CP2（必改 · S）

- [ ] 目标：确认本地库链路在运行态成立，再进入文档/截图阶段。
- 文件/组件：`verification.md` P2 段汇总。
- 验收标准：AC-L1~L7、AC-L10~L18 全部有结论；AC-R2/R3 仍通过。
- 验证方法：①四元组（390/IDLE/lastScanAt/SUCCEEDED）复核；②实体计数 1/1/1/1；③目录哈希与基线一致；④`5173 PID` 未变；⑤`8080` 处于基线配置（人脸开启）且三接口可用；⑥`mvnw test` 与 `npm --prefix web run build` 再跑一次。

---

## 3. P3 文档体系（P3-01 ~ P3-12）

### 3.1 建立 `docs/README.md` 唯一现行索引（必改 · M）

- [ ] 目标：任何人从 `docs/README.md` 一跳到达 13 类现行文档。
- 文件/组件：新增 `docs/README.md`：13 类表格（类别 / 现行文档 / owner / last_reviewed / 更新触发点）+ 角色入口（新用户 / 开发 / 运维 / 验收）+ `doc/` 已冻结提示 + 最近核对日期（2026-11-17）。
- 验收标准：AC-D1（覆盖 13 类入口）、AC-D3（索引元数据）、AC-D11（触发点覆盖 ≥6 类事件）。
- 验证方法：V58（脚本 `links` 节 broken=0）；人工核对"13 行 × 1 链接"全可达。

### 3.2 新增文档模板 `docs/_templates/DOC_TEMPLATE.md`（必改 · S）

- [ ] 目标：统一新文档结构与元数据。
- 文件/组件：新增 `docs/_templates/DOC_TEMPLATE.md`：frontmatter（`doc_kind/owner/last_reviewed/update_triggers`）+ 用途 / 读者 / 前置条件 / 正文 / 验证方式 / 变更记录。
- 验收标准：AC-D4（模板存在且新文档结构一致）、AC-D3（4 个必填字段）。
- 验证方法：V58 `meta` 节；抽查 3 篇新文档结构与模板一致。

### 3.3 补齐产品 / 架构 / API / 数据模型四类（必改 · L）

- [ ] 目标：覆盖"产品/需求、架构、API、数据模型"四类，每类 ≥5 个实质小节。
- 文件/组件：新增 `docs/product/scope.md`、`docs/architecture/overview.md`、`docs/api/README.md`、`docs/data-model/README.md`；`docs/api/openapi.json` 由 3.10 生成。
- 验收标准：AC-D2（四类各 ≥5 节）、AC-D6/D7/D8/D9（口径统一）、AC-D10（API 可追溯）、AC-D11（表 ↔ V1~V5 对照）。
- 验证方法：V58/V59/V61；人工核对每文件 ≥5 个 `##` 小节。
- 备注：只链接 `doc/01~16` 历史基线，不复制大段表格（AC-D12 禁止项）。

### 3.4 补齐部署 / 运维 / 测试与验收三类（必改 · L）

- [ ] 目标：让部署、日常巡检与验收有唯一现行入口。
- 文件/组件：新增 `docs/deployment/README.md`（dev/prod/desktop/单 jar/升级回滚）、`docs/operations/runbook.md`（启停/巡检三接口/日志/指标/重启台账/备份）、`docs/testing/strategy.md`（分层命令 + 测试数 65 + 日期）、`docs/testing/acceptance-matrix.md`（V 编号 ↔ AC ↔ 证据）。
- 验收标准：AC-D2、AC-D6（测试数单一来源 65）、AC-D8（H2 语义与重扫限制）、AC-D14（证据互链，与 P4 双向）。
- 验证方法：V58/V59/V61/V62。
- 备注：`acceptance-matrix.md` 必须预留 `screenshots/final/REPORT.md` 与 `manifest.json` 链接位，P4 完成后回填。

### 3.5 补齐用户手册 / 安全 / 备份恢复 / 排障 / 开发规范五类（必改 · L）

- [ ] 目标：覆盖"用户手册、安全与权限、备份恢复、故障排查、开发规范"五类专项。
- 文件/组件：新增 `docs/user-guide/README.md`（登录/时间轴/库/相册/人物/地图/搜索/回收站/分享/设置，链接 `screenshots/final`）、`docs/security/README.md`（角色矩阵/令牌/审计/脱敏边界/密钥）、`docs/backup-restore/README.md`（备份项/导出/恢复/演练/回滚）、`docs/troubleshooting/README.md`（端口/H2/模型/地图/字体/文件锁/权限/存储）、`docs/development/README.md`（分支/提交/构建/测试/脚本/评审/文档触发点）。
- 验收标准：AC-D12（六类专项齐备，含发布说明）、AC-D3、AC-D11。
- 验证方法：V61（文件清单）+ V58（元数据/链接）。
- 备注：排障文档需登记"单库 >2000 计数截断""智能相册 `/assets` ≤200"两项既有限制（OQ-1/OQ-5）。

### 3.6 新增 `CHANGELOG.md` 与发布说明（必改 · S）

- [ ] 目标：本次三条主线可追溯，升级/回滚可执行。
- 文件/组件：新增根 `CHANGELOG.md`（Keep a Changelog 风格：Added / Changed / Fixed / Known issues）+ `docs/releases/v0.1.0.md`（版本、变更、已知问题、升级、回滚），两者互链。
- 验收标准：AC-D13（三条主线均有条目）、AC-D12、AC-D14（互链）。
- 验证方法：V62（条目计数 = 3 主线；双向链接可达）。

### 3.7 冻结 `doc/` 为历史基线（必改 · S）

- [ ] 目标：消除"双轨无说明"的误读风险。
- 文件/组件：仅修改 `doc/README.md` 顶部加"历史基线（冻结于 2026-11-17）"引用块 + 指向 `docs/README.md`；`doc/01`~`doc/16` 正文**不改内容**。
- 验收标准：AC-D1（`doc/README.md` 首屏含历史标识）、AC-D2（不重写历史）。
- 验证方法：V58 人工首屏核对；`git diff --stat -- doc` 仅 `doc/README.md` 变更。
- 备注：`doc/09` 的个人路径快照保留原样，只靠 banner 区分，不做内容清洗（避免制造新矛盾）。

### 3.8 统一 8 组口径（必改 · M）

- [ ] 目标：同一事实只有一个现行表述。
- 文件/组件：`docs/testing/strategy.md`（测试数 65 + 命令 + 日期）、`docs/development/README.md`（热重载、启动参数、Maven `D:\maven\repo` 生效入口）、`docs/deployment/README.md`（H2 dev 内存 / prod file、`APP_DATA_DIR`）、`docs/data-model/README.md`（Flyway V1~V5）、`README.md`（根，测试数与接口面改为链接）、`doc/16`/`doc/11` 只在 banner 下保留历史表述。
- 验收标准：AC-D6（测试数）、AC-D7（热重载不再写"安装后必须重启"）、AC-D8（H2）、AC-D9（瓦片 `data/maps`、Maven、模型 `data/models/face`、`run-dev.ps1`）、AC-D10（接口面以 openapi 为准）。
- 验证方法：V59（8 组关键词：现行唯一表述、历史文档含限定词）。
- 备注：本任务允许修改根 `README.md` 与 `docs/**`，**不允许**修改 `doc/01~16` 正文。

### 3.9 新增 `scripts/verify/check-doc-links.mjs`（必改 · M）

- [ ] 目标：零依赖校验链接、元数据、口径三节，可作门禁。
- 文件/组件：新增 `scripts/verify/check-doc-links.mjs`（Node 内置模块）：跳过 ``` 代码块与行内 code；正则 `[text](target)`；跳过 `http(s)://`/`mailto:`/`#anchor`；相对路径 `resolve(dirname(file), target.split('#')[0])` 后 `existsSync`（目录允许）；元数据解析首个 `---...---` 块校验 4 字段；口径节按 8 组关键词断言；输出三节文本 + `docs/_reports/docs-check.json`；退出码 `0/1/3`（通过 / 失败 / 目录缺失）。
- 验收标准：AC-D5（`broken=0` 且退出码 0）、AC-D3（缺字段 0）、AC-D6~D9（口径 0 冲突）。
- 验证方法：V58/V59——`node scripts/verify/check-doc-links.mjs --include-root` 退出码 0；故意构造坏链后重跑应退出码 1（自检一次后还原）。
- 备注：脚本不得写 `web/**`；报告目录 `docs/_reports/` 需随脚本创建。

### 3.10 生成 `docs/api/openapi.json` 快照（必改 · S）

- [ ] 目标：现行 API 契约可追溯、可再生成。
- 文件/组件：从运行中的 8080 `GET /v3/api-docs` 拉取并写入 `docs/api/openapi.json`；`docs/api/README.md` 写明再生成命令与"除 `info` 外 diff = 0"的门禁口径。
- 验收标准：AC-D10、AC-R7（本次不新增业务端点，diff 仅 `info`/时间类字段）。
- 验证方法：V60——再次生成后 diff 输出到 `docs/_reports/openapi.diff`，业务路径/方法/字段差异为空。
- 备注：生成过程只读接口，不重启服务；若 8080 正在 P2 重启窗口，顺延到 CP2 之后。

### 3.11 建立证据互链（必改 · S）

- [ ] 目标：文档 ↔ 报告 ↔ manifest 双向可达。
- 文件/组件：`docs/testing/acceptance-matrix.md` 增加 `screenshots/final/REPORT.md`、`screenshots/final/manifest.json`、各 `verification*.md` 链接；`docs/README.md` 的"测试与验收"行指向同一处；P4 生成的 `REPORT.md` 反向链接回 `acceptance-matrix.md` 与 `docs/README.md`。
- 验收标准：AC-D14（双向链接可达）、AC-SH12（报告可索引）。
- 验证方法：V62 + V69（链接脚本 broken=0；报告首段含两个反向链接）。

### 3.12 阶段检查点 CP3（必改 · S）

- [ ] 目标：文档门禁通过后再进入截图阶段。
- 文件/组件：`verification.md` P3 段 + `docs/_reports/docs-check.json`。
- 验收标准：AC-D1~D14 全部有结论。
- 验证方法：①`node scripts/verify/check-doc-links.mjs --include-root` 退出码 0；②13 类文件清单齐全且每类 ≥5 节；③`docs/api/openapi.json` diff 仅 `info`；④`git status` 无 `web/public/fonts`、无二进制误入库。

---

## 4. P4 截图矩阵与脚本（P4-01 ~ P4-09）

> 截图单轮 ≤30 min，页面等待 ≤20 s，视口 1440×1000；失败退出码 `0/1/2/3`（通过/断言失败/登录失败/环境问题），环境问题不得写成通过。

### 4.1 实现 `final-screenshots.mjs` 基座（必改 · L）

- [ ] 目标：复用既有 CDP 范式，具备探活、会话、原子写、退出码。
- 文件/组件：新增 `scripts/verify/final-screenshots.mjs`（Node 内置 `fetch/WebSocket/fs/crypto`）：自动发现 Edge/Chrome（可 `FINAL_BROWSER` 覆盖）；临时 profile + `DevToolsActivePort`；`Page.captureScreenshot`；完成态判定（`readyState` + 主区域非空 + 无 `.el-loading-mask` + 文案黑名单）；PNG 先写 `*.png.tmp` 再 `rename`；`bytes > 20 KB` 校验；`sha256` 用 `node:crypto`。
- 验收标准：AC-SH1（可产出 PNG）、AC-SH9（完成态与字节校验）、AC-SH11（可重跑）。
- 验证方法：CP4 首次单阶段运行；`screenshots/final/` 无 0 字节文件、无 `.tmp` 残留。
- 备注：脚本只写 `screenshots/final/**` 与 `data/tmp/**`，**禁止**写 `web/**`、禁止触碰 `web/public/fonts`。

### 4.2 定义 F01~F45 矩阵与断言（必改 · M）

- [ ] 目标：矩阵项 = manifest 条目 = 文件名前缀，路由覆盖零缺口。
- 文件/组件：脚本内矩阵常量（`id/title/route/role/state/waitFor/assert/resultIfUnreachable`）：F01~F44 按 `spec.md §8.3.1`，追加 **F45 `/connect`**（匿名，Web 模式提示态，`result=data-dependent`）。
- 验收标准：AC-SH1（≥44，实际 45）、AC-SH2（非 404 路由缺失 0，设置 6 tab 全覆盖）、AC-SH3（上传/挂载/分享/重装/校验/重载入口均有图）。
- 验证方法：V63——脚本导出 `screenshots/final/routes.json` 并与 `web/src/router/index.ts` 比对，缺失数 0；人工核对 F45 路由存在（`router/index.ts:30`）。

### 4.3 实现 `positive` 阶段（必改 · L）

- [ ] 目标：OWNER 会话采齐正常态与入口证据。
- 文件/组件：`FINAL_PHASE=positive`；登录 `FINAL_USER/FINAL_PASSWORD`；采集 F01~F38、F43、F44；F06/F20 断言 390；F29 断言 `face.model=NORMAL`；F33 只打开弹窗不提交；F43/F44 只触发校验/重载并断言 PID 不变。
- 验收标准：AC-SH4（390 可见）、AC-SH3（6 类入口）、AC-SH9（无 loading）、AC-SH10（重载不改变 8080 PID）。
- 验证方法：V64——F06 缩略图 ≥1 + 时间分组；F20 行内 `390`、`IDLE`、`lastScanAt` 非空；F10 网格非空。
- 备注：F08 需要真实 `assetId`，从 `GET /libraries/{id}/assets` 取第一条，禁止写死 ID。

### 4.4 实现 `viewer` 阶段（必改 · S）

- [ ] 目标：产出只读角色受限证据。
- 文件/组件：`FINAL_PHASE=viewer`；清 Cookie → 用 `FINAL_VIEWER_USER/FINAL_VIEWER_PASSWORD` 登录；采集 F03（`/403`）与 F42（访问 `/settings/storage` 期望重定向 `/403`）。
- 验收标准：AC-SH7（VIEWER 角色证据）、AC-L16（权限映射）。
- 验证方法：V66——F42 最终 URL 含 `/403`；`GET /403` 文案含"无权访问"；同时记录 VIEWER 调 `POST /storage/backends` 的 403 JSON。

### 4.5 实现 `guest` 阶段（必改 · M）

- [ ] 目标：产出匿名分享证据，且不残留数据。
- 文件/组件：`FINAL_PHASE=guest`；优先 `FINAL_SHARE_TOKEN`；否则 `POST /api/v1/shares` 创建最小限制的临时分享 → 采 F04（口令门）/F05（解锁后）→ `finally` 中 `DELETE /shares/{id}`；记录创建/删除时间与结果到 manifest `service.tempShare`。
- 验收标准：AC-SH7（匿名角色）、AC-SH5/AC-SH12（限制与记录）、AC-L18（无业务数据残留）。
- 验证方法：V66——F04 有口令输入框；F05 资产网格非空；截图后 `GET /shares` 不含临时项；manifest 无口令/token。
- 备注：临时分享属于"截图必需"的允许副作用，不得创建额外业务分享。

### 4.6 实现 `negative` 阶段（必改 · L）

- [ ] 目标：产出降级/缺失/空态证据，构造方式可复现。
- 文件/组件：`FINAL_PHASE=negative`；F39 由 8080 以 `--app.ai.face.enabled=false` 启动（台账 R14，脚本**只采集不重启**）；F40 由 CDP `Fetch` 仅拦截 `GET /api/v1/map/packs` 返回 404（其他请求放行）；F41 `/search?q=__none__` 空态；构造失败记 `blocked(negative-state)` 并引用 v3 证据。
- 验收标准：AC-SH5（F39/F40 各 1 张且原因明确）、AC-SH6（空态非错误页）、AC-SH10（8080 台账与恢复）。
- 验证方法：V65——F39 断言 `face.model` 降级标签 + `.face-reason`；F40 断言 `alertCount=1`、`toastCount=0`、`canvas` 仍在；F41 文案"无结果"且非错误页。
- 备注：负向阶段结束后必须按 R14' 恢复人脸开启，并在 CP4/CP5 复核 `face.model=NORMAL`。

### 4.7 实现 manifest 与 REPORT 渲染（必改 · M）

- [ ] 目标：证据可机器校验、可人工索引。
- 文件/组件：`screenshots/final/manifest.json`（`schemaVersion="1"`、`generatedAt`、`baseUrl`、`items[]`、`summary{total,pass,data-dependent,blocked,failed}`、`service{web,api,pid5173,apiRestartLedger,tempShare}`）；`screenshots/final/REPORT.md`（45 行矩阵 + 未通过/不可达清单 + 服务状态 + 时间 + 临时分享记录 + 反向链接）；**manifest 最后写**（`manifest.json.tmp` → rename）。
- 验收标准：AC-SH1（ID 集合一致）、AC-SH9（sha256/bytes）、AC-SH12（报告可索引）、AC-D14（互链）。
- 验证方法：V63/V67/V69——JSON schema 字段齐全；`summary.total = items.length = 45`；报告首段含 `docs/testing/acceptance-matrix.md` 与 `docs/README.md` 链接。

### 4.8 可重跑与脱敏自检（必改 · S）

- [ ] 目标：连跑不翻倍、证据不含敏感信息。
- 文件/组件：`final-screenshots.mjs` 重跑逻辑（读既有 manifest ID 集合 → 按 ID 覆盖 → 条目重建不追加）；脱敏自检（PNG 文件名/REPORT/manifest 正则扫描）。
- 验收标准：AC-SH11（连跑 2 次文件数不翻倍、ID 唯一）、AC-SH8（零命中口令/token/绝对路径）。
- 验证方法：V69（目录清单前后对比）；V67（正则扫描 `password|token|C:\\Users\\|Administrator` 零命中；`<local-library-root>` 允许）。

### 4.9 阶段检查点 CP4（必改 · S）

- [ ] 目标：截图证据达到"可索引、可校验、可重跑"。
- 文件/组件：`verification.md` P4 段 + 目录清单。
- 验收标准：AC-SH1~SH12 全部有结论。
- 验证方法：①先 `FINAL_PHASE=positive` 单跑；②再 `FINAL_PHASE=all` 全跑；③连跑第 2 次并比对文件数/ID；④`5173 PID` 未变；⑤8080 恢复基线且 `face.model=NORMAL`；⑥`node scripts/verify/check-doc-links.mjs` 仍为 0。

---

## 5. P5 总验收（P5-01 ~ P5-09）

### 5.1 复核 V49~V51（必改 · M）

- [ ] 目标：本地库核心判据归档。
- 文件/组件：`docs/_reports/entities.json`、`stats.json`、`sample-assets.json`、`album.json`、`album-assets.json`。
- 验收标准：AC-L1~L9。
- 验证方法：V49（五层实体各 1 + 关联正确）、V50（四元组 + 中文名首尾各 ≥5 抽样 + 缩略图可取）、V51（`assetCount=390` 为主判据；`/assets` ≤200 且 `libraryId` 全匹配 + 首尾抽样；OQ-1【待用户确认】）。

### 5.2 复核 V52~V57 与 V74（必改 · S）

- [ ] 目标：重启、幂等、负向、只读、权限、脱敏、隔离结论汇总。
- 文件/组件：`verification.md` P2 证据索引。
- 验收标准：AC-L10~L18、AC-R8。
- 验证方法：逐项引用 P2 证据文件（`restart-r12/r13`、`negative-matrix.json`、`degrade-before/after.json`、`dir-hash.json`、`rbac.json`、`privacy-scan.json`、`demo-isolation.json`），并核对结论与实测一致。

### 5.3 复核 V58~V62（必改 · S）

- [ ] 目标：文档质量门禁结论归档。
- 文件/组件：`docs/_reports/docs-check.json`、`openapi.diff`、`model-map.md`、`link-check.json`。
- 验收标准：AC-D1~D14。
- 验证方法：V58~V62 全部退出码 0 或差异为空；13 类文件清单与 `docs/README.md` 完全对应。

### 5.4 复核 V63~V69（必改 · S）

- [ ] 目标：截图证据结论归档。
- 文件/组件：`screenshots/final/manifest.json`、`REPORT.md`、`routes.json`、`privacy-scan.json`、`ledger.md`、`pids.json`。
- 验收标准：AC-SH1~SH12。
- 验证方法：V63（45 项 + 路由缺失 0）、V64（F06/F20=390）、V65（F39/F40/F41）、V66（三角色）、V67（脱敏/字节）、V68（5173 PID 不变 + 8080 台账）、V69（连跑两次不翻倍 + 互链）。

### 5.5 执行 V70 测试与构建门禁（必改 · M）

- [ ] 目标：确认后端测试与前端构建不回归。
- 文件/组件：surefire 摘要与构建日志写 `docs/_reports/`。
- 验收标准：AC-R2（测试数 ≥65 且全通过）、AC-R3（`vue-tsc --noEmit` + build 成功）、AC-R6（依赖无变更）。
- 验证方法：`server\mvnw.cmd -f server\pom.xml test`；`npm --prefix web run build`；`git diff -- server/pom.xml web/package.json` 为空。
- 备注：新增 bootstrap 单测后总数可能 >65，门禁判据为"不减少且全通过"。

### 5.6 执行 V71 发布物与文件卫生门禁（必改 · M）

- [ ] 目标：单 jar 可交付，工作区无污染。
- 文件/组件：运行 `scripts/build-single-jar.ps1`；输出写 `docs/_reports/release-gate.log`。
- 验收标准：AC-R4（`BUILD SUCCESS` + geo/字体门禁 11/11）、AC-R5（不写 `data/models/face`、`data/maps`、`web/public/fonts`，无二进制入库）、AC-R6。
- 验证方法：V71——`git status --short` 为空（或仅本轮预期文档/代码/证据）；字体分片数量与 sha256 与 v2 记录一致；构建日志含门禁计数。

### 5.7 执行 V72/V73 回归与契约 diff（必改 · M）

- [ ] 目标：V1~V48 不回归，契约零业务变更。
- 文件/组件：`docs/_reports/regression.json`、`openapi.diff`。
- 验收标准：AC-R1、AC-R7。
- 验证方法：V72——V1/V2/V3/V4/V6/V7/V18/V29~V48 抽样复跑或引用 v3/v2 证据并标"未变"；V73——openapi diff 除 `info` 外为空。
- 备注：历史未通过项（V5/V8/V10~V13/V17/V21/V22/V32 等）保持原结论，不得因本轮变更而"改判通过"。

### 5.8 产出 `verification.md` 与 V75 总检（必改 · L）

- [ ] 目标：形成唯一的本轮验收记录，所有结论可追溯。
- 文件/组件：新增 `docs/features/system-finalization/verification.md`（环境基线 + 重启台账 + V49~V75 表 + AC 覆盖表 + blocked/skipped 清单 + 证据索引 + 已知边界）；更新 `docs/testing/acceptance-matrix.md` 与 `screenshots/final/REPORT.md` 互链。
- 验收标准：AC-L / AC-D / AC-SH / AC-R 全部有结论；`blocked/skipped` 均写原因。
- 验证方法：V75——四元组 + 文档脚本 + 证据 manifest + 服务台账一次总检；所有"通过"均能指到证据文件名。

### 5.9 服务收口与阶段结束检查点 CP5（必改 · S）

- [ ] 目标：交付时服务处于基线状态，5173 未被触碰，8080 台账闭环。
- 文件/组件：`docs/_reports/ledger.md`、`pids.json`、`docs/_reports/final-dir-hash.json`。
- 验收标准：AC-SH10、AC-R8、AC-L15。
- 验证方法：①`5173 PID` 与 2.1 基线一致；②8080 处于 dev 基线（人脸开启）、三接口正常、记录最终 PID；③重启台账含 R12/R13/R14/R14' 或本轮实际批次（旧/新 PID、命令行、时间、三接口、结论）；④目标目录"文件数=390 + 集合哈希"与 2.1 一致；⑤`git status --short` 无 `web/public/fonts`、无目标目录文件；⑥`data/tmp/**` 中本轮构造目录已清理。

---

## 附录 A：AC → 任务覆盖矩阵

| AC | 覆盖任务 | AC | 覆盖任务 |
| --- | --- | --- | --- |
| AC-L1 | 1.5 / 1.6 / 2.2 / 5.1 | AC-D1 | 3.1 / 3.7 / 3.12 |
| AC-L2 | 1.4 / 1.6 / 2.2 / 5.1 | AC-D2 | 3.3 / 3.4 / 3.5 / 3.12 |
| AC-L3 | 1.6 / 2.6 / 5.1 | AC-D3 | 3.1 / 3.2 / 3.9 |
| AC-L4 | 1.4 / 1.6 / 2.2 / 5.1 | AC-D4 | 3.2 / 3.12 |
| AC-L5 | 1.4 / 1.6 / 5.1 | AC-D5 | 3.9 / 3.12 |
| AC-L6 | 1.8 / 2.2 / 5.1 | AC-D6 | 3.8 / 3.9 |
| AC-L7 | 1.8 / 2.2 / 5.1 | AC-D7 | 3.8 / 3.9 |
| AC-L8 | 5.1 | AC-D8 | 2.4 / 3.4 / 3.8 |
| AC-L9 | 1.6 / 5.1 | AC-D9 | 1.1 / 3.8 |
| AC-L10 | 2.2 / 2.3 / 2.4 / 5.2 | AC-D10 | 3.3 / 3.10 / 5.3 |
| AC-L11 | 1.4 / 1.6 / 1.9 / 2.3 / 5.2 | AC-D11 | 3.3 / 3.5 / 5.3 |
| AC-L12 | 1.3 / 1.7 / 1.9 / 2.5 / 5.2 | AC-D12 | 3.5 / 3.6 / 5.3 |
| AC-L13 | 1.1 / 1.3 / 1.9 / 5.2 | AC-D13 | 3.6 / 5.3 |
| AC-L14 | 1.1 / 1.2 / 2.7 / 5.2 | AC-D14 | 3.11 / 4.7 / 5.3 |
| AC-L15 | 2.1 / 2.6 / 5.9 | AC-SH1 | 4.1 / 4.2 / 5.4 |
| AC-L16 | 1.2 / 2.6 / 4.4 / 5.2 | AC-SH2 | 4.2 / 5.4 |
| AC-L17 | 1.6 / 1.7 / 2.1 / 2.7 / 5.2 | AC-SH3 | 4.2 / 4.3 / 5.4 |
| AC-L18 | 1.7 / 2.5 / 4.6 / 5.2 | AC-SH4 | 4.3 / 5.4 |
| AC-R1 | 5.7 | AC-SH5 | 4.6 / 5.4 |
| AC-R2 | 1.10 / 5.5 | AC-SH6 | 4.6 / 5.4 |
| AC-R3 | 1.10 / 5.5 | AC-SH7 | 4.4 / 4.5 / 5.4 |
| AC-R4 | 5.6 | AC-SH8 | 4.8 / 5.4 |
| AC-R5 | 5.6 / 5.9 | AC-SH9 | 4.1 / 4.7 / 5.4 |
| AC-R6 | 1.10 / 5.5 / 5.6 | AC-SH10 | 2.1 / 4.3 / 4.6 / 5.9 |
| AC-R7 | 3.10 / 5.7 | AC-SH11 | 4.1 / 4.8 / 5.4 |
| AC-R8 | 2.1 / 5.9 | AC-SH12 | 4.7 / 5.4 / 5.8 |

## 附录 B：V49~V75 → 任务与重启需求

| V | 任务 | 是否需要 8080 重启 | V | 任务 | 是否需要 8080 重启 |
| --- | --- | --- | --- | --- | --- |
| V49 | 1.6 / 2.2 / 5.1 | 是（R12） | V63 | 4.2 / 5.4 | 否 |
| V50 | 1.8 / 2.2 / 5.1 | 是（R12） | V64 | 4.3 / 5.4 | 否 |
| V51 | 1.6 / 5.1 | 是（R12） | V65 | 4.6 / 5.4 | 是（R14） |
| V52 | 2.2 | 是（R12） | V66 | 4.4 / 4.5 / 5.4 | 否 |
| V53 | 2.3 / 1.9 | 是（R13） | V67 | 4.8 / 5.4 | 否 |
| V54 | 1.3 / 1.9 / 2.5 | 是（降级批次） | V68 | 2.1 / 5.9 | 是（台账） |
| V55 | 2.5 | 是（降级批次 + 恢复） | V69 | 4.8 / 5.4 | 否 |
| V56 | 2.1 / 2.6 | 否 | V70 | 1.10 / 5.5 | 否 |
| V57 | 1.2 / 2.7 | 否 | V71 | 5.6 | 否 |
| V58 | 3.9 / 3.12 | 否 | V72 | 5.7 | 否 |
| V59 | 3.8 / 3.9 | 否 | V73 | 3.10 / 5.7 | 否 |
| V60 | 3.10 | 否 | V74 | 2.1 / 2.7 / 5.2 | 否 |
| V61 | 3.3 / 3.5 | 否 | V75 | 5.8 | 否 |
| V62 | 3.6 / 3.11 | 否 | — | — | — |

## 附录 C：本清单与 `design.md` 的关键差异

| # | 差异 | 原因与影响 |
| --- | --- | --- |
| 1 | 本清单新增 **P1~P5 阶段划分与 CP1~CP5 检查点** | `design.md` 只给验证设计与重启台账，未给执行阶段；阶段化便于逐步验收与并行（P3 可并行） |
| 2 | 降级构造改为**独立临时目录**（`data/tmp/degrade-library/`，任务 2.5），不移动/改权限目标目录 | 用户硬约束"禁止修改目标目录"优先于 design §2.1.3 E 的"目录被移动/删除"；AC-L18 判据改为"临时库降级 + 目标库 390 不回归" |
| 3 | 截图矩阵固定为 **45 项**（F01~F45，含 `/connect`） | design OQ-2 已处置；spec Q5 写 44，落地按 45，`AC-SH1` 的"≥44"仍满足 |
| 4 | OQ-1 判据固化为 **`assetCount=390` 主判据 + `/assets` ≤200 抽样 + `libraryId` 全匹配** | 与 design §2.6 一致；避免按字面断言 `/assets=390` 造成假失败 |
| 5 | OQ-8 固化为 **`PARTIAL/ALBUM_NAME_CONFLICT` 不删改** | 与 design 一致；任务中显式标注【待用户确认】，并在 `verification.md` 单列 |
| 6 | 新增 **2.1 目录哈希/服务基线快照** 作为 P2~P5 的前置 | design 只在验证方法中提及目录核对；前置化后可在每次重启/截图前证明"未触碰目标目录" |
| 7 | 新增 **5.9 服务收口** 为 CP5 强制门禁 | design R14' 只是台账一行；收口把"5173 PID 不变 + 8080 恢复基线 + 台账闭环 + 目录哈希一致"合并为交付条件 |
| 8 | 测试门禁口径改为 **"≥65 且全通过"** | design §2.7.4 写 65/65；新增 bootstrap 单测后总数会 >65，门禁按"不减少"执行 |
| 9 | 文档"变更日志/发布说明"合并为 **3.6 一个子任务（两个文件）** | 与 design 组 8 的 13 类一致，仅任务归并，不减少交付物 |
| 10 | 新增 **3.9 脚本自检一次坏链** 的要求 | design 未要求自检；自检可证明校验脚本不是"永远通过" |

## 附录 D：仍需用户决策项

| # | 决策项 | 当前默认（本清单） | 影响任务 |
| --- | --- | --- | --- |
| 1 | **OQ-1【待用户确认】**：`GET /albums/{id}/assets` 既有上限 200，`AC-L9` 的"390 条"改为"`assetCount=390` + 抽样" | 采纳 design 建议（不改业务代码） | 1.6 / 5.1 / 5.8 |
| 2 | **OQ-8【待用户确认】**：目标库存在同名 **MANUAL** "默认相册"时记 `PARTIAL(ALBUM_NAME_CONFLICT)`，不删除/改名 | 采纳 design 建议（需人工确认） | 1.6 / 1.7 / 5.2 |
| 3 | **2.4 prod file 连续重启**是否纳入本轮 | 标记"建议/可选"；未执行记 `skipped(待用户确认)` | 2.4 / 5.2 |
| 4 | **F45 `/connect`** 追加（不扩 F01~F44） | 已按 design OQ-2 追加，仅需知会确认 | 4.2 / 5.4 |
| 5 | **R14 负向重启批次时序**（F39 采集窗口内 8080 不可用于其他验收） | 排在 P4 negative 阶段，采完立即 R14' 恢复 | 4.6 / 5.9 |

---

> **本阶段结束语**：本文件只定义任务与验收关联，不包含实现代码；执行阶段完成后，结论统一回填 `docs/features/system-finalization/verification.md`。