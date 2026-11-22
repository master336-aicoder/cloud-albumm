---
feature_ids: [F-SYS-02, F-DOC-01, F-QA-01]
related_features: [F-SYS-01, F-FACE-01, F-FACE-02, F-MAP-01]
topics: [local-library, storage-backend, mount, default-album, idempotent-seed, documentation, screenshots, acceptance, no-regression]
doc_kind: spec
created: 2026-11-17
baseline_specs:
  - ../face-cluster-and-system-status/spec.md
  - ../face-cluster-and-system-status/spec-v3.md
  - ../map-place-labels/spec.md
  - ../map-place-labels/spec-v2.md
inherits: [服务保护(5173 禁重启 / 8080 可重启且必须记账), 验收口径(HTTP 200 不是成功判据), 配置基准(相对路径按进程工作目录解析), 脱敏与证据不外泄凭据, 幂等与重启纪律]
---

# 系统最终化（F-SYS-02 / F-DOC-01 / F-QA-01）：本地库配置与默认相册挂载 · 生命周期文档补齐 · 最终版全功能截图

> **Status**：`spec`（第一阶段产物，只描述"要什么、怎么判成功"）。
> **范围**：环境配置 + 文档体系 + 全功能验收；**不含实现方案，不改任何业务代码**。
> **基线保留**：`F-FACE-01/F-FACE-02/F-SYS-01/F-MAP-01` 的既有 AC 与 V1~V48 结论**全部保留且不得回归**；本文件新增编号空间 `AC-L / AC-D / AC-SH / AC-R` 与 `V49~V75`（见 §0.2）。
> **继承约定**（来自 `spec-v3.md`、`spec-v2.md` 与 `verification-v3.md`）：
> 1. 5173 全程禁止重启、禁止 kill、禁止改 `vite.config.*`、禁止触碰 `web/public/fonts/**`；
> 2. 8080 允许重启，但必须 5 步留痕（旧 PID → 只停 8080 → 同命令行 + 新 jar → 采证 → 三接口复核 + 新 PID）；
> 3. 配置基准 = 进程工作目录；dev 与 prod 的 `APP_DATA_DIR` 语义不变；
> 4. 凭证只来自环境变量；证据、日志、报告不得含口令、token、完整 URL 查询串、用户目录绝对路径；
> 5. 幂等：重复执行不产生重复实体；重启后以"配置事实 + 文件事实 + 资产事实"为准，不依赖内存任务记录。

---

## 0. 摘要与范围

### 0.1 三条主线的交付物

| 主线 | 编号 | 交付物 | 影响面 |
| --- | --- | --- | --- |
| 本地库配置与挂载 | F-SYS-02 | 目标目录成为可用的"本地存储后端 + 媒体库 + 挂载 + 默认相册"，扫描完成且资产可浏览；重启后自动恢复 | 配置、启动初始化、存储/库/相册数据、扫描任务、UI 可见性 |
| 文档生命周期补齐 | F-DOC-01 | 现行文档索引 + 13 类文档落点 + 链接校验 + 口径清理 + 变更日志 | `README.md`、`docs/**`、`doc/**`（冻结为历史基线） |
| 最终版全功能截图 | F-QA-01 | 覆盖全部路由、设置 tab、关键弹窗与关键状态的截图矩阵、manifest、报告与索引 | 前端页面、验证脚本、`screenshots/final/**` |

### 0.2 编号空间（防止与既有 AC/V 冲突）

| 空间 | 取值 | 用途 |
| --- | --- | --- |
| AC | `AC-L1..L18` | 本地库配置与默认相册挂载 |
| AC | `AC-D1..D14` | 文档生命周期补齐 |
| AC | `AC-SH1..SH12` | 最终版截图与证据 |
| AC | `AC-R1..R8` | 不回归、构建测试、服务保护 |
| 验证 | `V49..V75` | 新增验证编号；既有 `V1..V48` 编号与含义**不变** |
| 证据目录 | `screenshots/final/` | 新增文件统一落此目录；**不得覆盖**既有证据 |

> 备注：既有 `AC-S1..S13` 已属 F-SYS-01，本文件截图编号改用 `AC-SH*`，避免语义冲突。

### 0.3 本文件明确**不做**的事

1. 不新增、不改写任何业务接口契约；不新增业务表、列或迁移（初始化复用既有实体的既有契约）。
2. 不修改扫描、缩略图、人脸、地图、分享、权限、搜索等业务算法。
3. 不把目标目录的 390 张照片复制、移动、改名、写入或纳入 git / `web/dist` / 发布物。
4. 不修复 v1~v3 已登记的未通过/不可构造项（V5/V8/V10~V13/V17/V21/V22/V32 等），但本次变更不得使其更难执行。
5. 不重写 `doc/01`~`doc/16` 历史需求基线；只在其上加"历史基线"标识，并在 `docs/` 建现行文档。
6. 不引入生产运行时依赖；新增验证脚本只允许 Node 内置模块（沿用 CDP 范式）。
7. 不把"接口 200 / 任务 202 / 文件存在"当作成功判据。

---

## 1. Why

### 1.1 真实素材进不了系统，"媒体库"只有一个演示库

当前仓库只自带演示链路：Flyway 种子创建 `storage_backend(1)=local ./data/sample-photos`、`library(1)=家庭相册`、`album(1)=2026 春节`（`V2__seed.sql:14-22`），演示初始化器只生成 24 张示例图并扫描库 1（`DemoDataInitializer.java:41-65`）。因此：

1. 用户指定的真实目录（390 张 `.jpg`，实测无子目录）**没有任何入口被接入**，时间轴/相册/搜索看到的仍是演示图。
2. 即便手工在 UI 新建库与挂载，也没有"默认相册"这一业务对象：全仓检索 `默认相册` **零命中**，种子相册只有"2026 春节"。用户说"挂载到默认相册"时，系统里并不存在这个落点，必须先在需求层把"默认相册"定义清楚。
3. 目标目录在仓库之外（用户目录），而现有本地适配器接受任意绝对路径（`LocalFileSystemAdapter.java:43-51`），系统既没有"允许/禁止仓库外路径"的显式规则，也没有"该目录是否可读、是否为 Vite 监听目录"的前置校验。

### 1.2 dev 是 H2 内存库，任何"配置"在重启后都会消失

`application.yml:23` 的 dev 数据源是 `jdbc:h2:mem:cloudalbum`，prod 才是 file（`application-prod.yml:11`）。这意味着：

1. 通过 UI 新建的存储后端、媒体库、挂载、相册，**重启即全部丢失**；仅"文件系统上的照片"还在。
2. 若只做一次手工配置，"库在 UI 可见、资产数 390"这条验收在重启后必然失败。
3. 因此本需求不能只写"去页面点几下"，必须把**持久化语义**写成需求：启动期幂等恢复、或切换持久化库、或种子脚本；并明确"重启后如何判成功"（配置恢复 + 自动重扫完成）。
4. 同时必须守住既有基线：dev 内存库是 `doc/07`、`doc/16` 的既定事实，切 file 会改变 Flyway 种子行为与 V1~V48 证据口径，不能默认做。

### 1.3 文档"有基线、无现行入口"，且存在与代码矛盾的口径

现状（详见 §3 E8~E14）：

1. `doc/README.md` 是 01~16 的索引，但 `docs/` 下**没有** `README.md`；`docs/SOP.md` 只有 24 行流程；`docs/features/` 有模板与两个特性记录，但没有特性索引。
2. 仓库**没有** `CHANGELOG` / 发布说明；没有用户手册、安全与权限、备份恢复、故障排查、开发规范/贡献指南等交付文档。
3. 至少 4 处与代码/验证结论矛盾：
   - 测试数：`README.md:28,150` 与 `doc/13:164` 写 32；`verification-v3.md` 实测 65/65；`doc/14` 又写 48/51。
   - 模型安装：`doc/16:317` 仍写"安装后需重启后端"，而 F-FACE-02 已交付进程内热重载并通过 V39/V40。
   - 接口面：`doc/11:689` 仍是手工维护的 105 项、47 已实现基线，而仓库已有 springdoc（`server/pom.xml:87-89`），实际契约以 `/v3/api-docs` 为准。
   - H2 语义：`doc/16:322` 只写"dev 内存，重启后索引需重扫"，未覆盖"库/挂载/相册配置如何恢复"的新要求。
4. `doc/14` 已自标历史；`doc/09` 是单机环境快照（含用户目录绝对路径），却与通用部署文档混在同一索引里。

结果是：新人或验收者无法判断"该读哪一份、哪份是现行、哪份已作废"。

### 1.4 证据碎片化，缺少"最终版"全功能视图

现有证据分散在根目录 `screenshots/01-timeline.png`…`20-mobile-drawer.png` 与 `screenshots/{face-status,map-labels,library-mounts,...}`；没有统一 manifest、没有"功能覆盖矩阵"、没有角色/正常/降级/空态的成组证据。用户要求"对系统功能最终版重新截图，要求覆盖所有功能"，本质是要求一套**可索引、可重跑、可审计**的验收证据，而不是零散截图。

---

## 2. What

### 2.1 本地库配置与默认相册挂载（F-SYS-02）

1. 把 `C:\Users\Administrator\Downloads\baidu_images` 配置为**本地存储后端**（`protocol=local`），并创建一个**媒体库**挂载该后端；最终在该库内提供"默认相册"，且默认相册可见、包含该库资产。
2. 数据链路必须按现有模型成立：`存储后端 → 媒体库挂载 → 媒体库 → 资产 → 相册`；不得绕过任一层直接"造资产"。
3. 路径规则必须显式化：绝对/相对语义、目录存在与可读、仓库外是否允许、是否允许写入、是否允许包含子目录、是否禁止指向 `web/**`。
4. 配置必须**可恢复**：给出并验证"重启后仍存在"的语义（默认采用启动期幂等恢复；可选的持久化库方案只在文档中登记，不默认启用）。
5. 扫描必须可触发、可判定完成、可核对数量：目标目录 390 个 `.jpg`，全部属于允许的图片格式；扫描完成后资产数应为 390（允许"不支持格式/隐藏文件"导致的差异，但必须给出清单与原因）。
6. 失败必须降级：目录不存在/不可读/被占用时，不得让整个系统不可用，也不得留下"半套配置"（只有后端没有库，或只有库没有挂载）。
7. 任何对外摘要、日志、证据不得泄露用户目录绝对路径与凭据；管理员设置页按现状展示真实路径属于既有契约，需在文档中写明"这是授权可见，不是泄露"。
8. 重启后必须能自动或半自动恢复到"库可见、挂载存在、默认相册存在、资产数 > 0"，且不产生重复实体。

### 2.2 文档生命周期补齐（F-DOC-01）

1. 盘点现有 `doc/`、`docs/`、`README.md`、`BACKLOG.md`、`deploy/`、`screenshots/`，输出"已有 / 缺失 / 过时"清单（本文件 §8.2.1）。
2. 必须覆盖：产品/需求、架构、API、数据模型、部署、运维、测试与验收、用户手册、变更日志/发布说明、安全与权限、备份恢复、故障排查、开发规范/贡献指南（13 类）。
3. 明确"双轨"：`doc/01`~`doc/16` 冻结为**历史需求基线**（加 banner，不再作为日常入口）；`docs/` 为**唯一现行入口**，由 `docs/README.md` 索引。
4. 文档必须有元数据（`doc_kind` / `owner` / `last_reviewed` / `update_triggers`）、模板、维护责任与更新触发点。
5. 必须消除与代码矛盾的旧口径（Maven 仓库、瓦片包目录、模型路径、启动参数、测试数、热重载、H2 语义、接口面）。
6. 必须提供可执行的链接校验（0 死链）与证据索引（截图报告、验证记录、发布说明互链）。

### 2.3 最终版全功能截图（F-QA-01）

1. 建立功能覆盖矩阵：全部前端路由、系统设置全部 tab、关键弹窗与工具入口、角色与状态。
2. 用现有 CDP 脚本范式自动化截图；默认只读，必要时通过 API 创建临时分享并在截图后清理；不得重启 5173。
3. 证据统一归档到 `screenshots/final/`：固定命名、`manifest.json`、`REPORT.md`，并有索引链接。
4. 必须覆盖关键状态：正常、缺失/降级、空态，各至少一张；必须有角色证据（OWNER 可管理、VIEWER 受限、匿名分享）。
5. 截图与证据不得含口令、token、完整 URL 查询串、用户目录绝对路径；不得出现加载中/骨架屏/空白页冒充完成态。

### 2.4 验收纪律（全局）

1. "可构造、可观察、可归档"三条件缺一不可；`blocked` 必须写原因，禁止写成"通过"。
2. 不回归：V1~V48 结论不被破坏；后端测试、前端构建、发布物门禁全部通过。
3. 服务保护优先于进度：任何会破坏 5173 或使 8080 无法恢复的操作一律禁止。

---

## 3. 现状证据（以代码/实测为准，2026-11-17 只读核对）

### 3.1 数据模型与入口

| 编号 | 位置 | 实测结论 |
| --- | --- | --- |
| **E1** | `server/src/main/java/com/cloudalbum/storage/domain/StorageBackend.java`、`storage/api/CreateBackendRequest.java:9-14` | 存储后端字段：`name / protocol / rootPath / readOnly / config / status / capabilities / lastCheckedAt / lastError`；协议白名单含 `local`；`rootPath` 仅限制长度 ≤1024，**未限制仓库内外** |
| **E2** | `storage/service/BackendService.java:64-85`、`:183-230` | 创建后端：协议校验 → 保存 → 立即连接测试并落 `ONLINE/OFFLINE`；`readOnly` 未传时**默认 true**（`:76`）；local/mock 不要求远程参数 |
| **E3** | `storage/adapter/local/LocalFileSystemAdapter.java:43-51`、`common/util/PathGuard.java:34-58` | 本地适配器启动时要求 `rootPath` 是已存在目录；`PathGuard` 阻止 `..`、绝对路径与软链接逃逸，但这是**根目录内的相对路径**规则，根目录本身可为仓库外绝对路径 |
| **E4** | `library/api/LibraryController.java:47-53,87-97,99-104,114-119` | 媒体库入口：`POST /api/v1/libraries`（OWNER/ADMIN/EDITOR）、`POST /{id}:scan`（202）、`POST /{id}/backends`（挂载）、`PUT /{id}/backends`（整体设置挂载） |
| **E5** | `library/service/LibraryService.java:66-87,125-132,197-231,274-287` | 创建库可携带 `backendIds` 一次性挂载；挂载重复 → `LIB_005`；扫描前将库置 `SCANNING`，重复扫描 → `SYS_003`；资产上限 50,000 → `LIB_009` |
| **E6** | `organize/api/AlbumController.java:43-49,66-72`、`organize/service/AlbumService.java:51-83,127-165,209-216` | 相册必须属于某媒体库；手动相册通过 `album_asset` 显式加入资产，单次最多 500；`assetCount` 由关联表统计 |
| **E7** | `organize/service/SmartQueryService.java:21-73` | 智能相册规则为白名单字段；**空规则 `{}` 等价于"该库全部 ACTIVE 资产"**，随扫描自动包含新资产；这是当前代码已支持的"默认相册"候选语义 |
| **E8** | 全仓检索 `默认相册`（`server/src/main/java`、`web/src`） | **零命中**：系统当前不存在"默认相册"实体、常量或种子 |
| **E9** | `server/src/main/resources/db/migration/V2__seed.sql:14-22` | 种子只创建 1 个本地后端（`./data/sample-photos`）、1 个库（`家庭相册`）、1 个相册（`2026 春节`） |

### 3.2 持久化与扫描

| 编号 | 位置 | 实测结论 |
| --- | --- | --- |
| **E10** | `server/src/main/resources/application.yml:22-30`、`application-prod.yml:10-12`、`application-dev.yml:1-9` | dev = `jdbc:h2:mem:cloudalbum`；prod = `jdbc:h2:file:${APP_DATA_DIR}/db/cloudalbum`；dev 只覆盖 `app.demo.seed=true` |
| **E11** | `system/demo/DemoDataInitializer.java:40-65` | 既有启动初始化范式：`ApplicationRunner` + `app.demo.seed` 开关 + 只生成示例图并对库 1 提交一次扫描（键 `demo-initial-scan:{id}`）；不创建后端/库/相册 |
| **E12** | `indexing/scan/ScanTaskHandler.java:59-108,110-200` | 扫描：无挂载 → 库 `IDLE`；按挂载逐目录遍历；按扩展名白名单过滤；完成后写 `scanState=IDLE`、`assetCount`、`totalBytes`；异常 → `ERROR` 并抛出 |
| **E13** | `common/config/AppProperties.java:116-122`、`application.yml:116-121` | 允许图片扩展名含 `jpg/jpeg/png/webp/gif/bmp/tif/tiff/heic/heif/avif`；视频含 `mp4/mov/...`；目标目录实测 390 个文件**全部为 `.jpg`**、0 个子目录 |
| **E14** | `library/api/LibraryDto.java:6-14`、`storage/api/StorageBackendDto.java:6-10`、`web/src/views/settings/LibrarySettingsView.vue:276-291`、`StorageSettingsView.vue:405` | 库与后端 DTO **原样返回 `rootPath`**，设置页直接展示；`PathMasker` 只被 `SystemComponentsService.java:59` 使用 → "无绝对路径泄露"必须限定在证据/日志/新增摘要，不能误判为"管理员页面也不许显示" |

### 3.3 文档现状

| 编号 | 位置 | 实测结论 |
| --- | --- | --- |
| **E15** | `doc/README.md:18-34`、`doc/01..16` | 存在 16 篇需求/设计/测试/部署基线 + 索引；`doc/14` 自标"历史记录"（`:206`）；`doc/09` 为单机环境快照（含 `C:\Users\Administrator\...`） |
| **E16** | `docs/` 目录 | 只有 `SOP.md`（24 行）、`features/TEMPLATE.md`、`features/face-cluster-and-system-status/**`、`features/map-place-labels/**`；**无 `docs/README.md`**、无 `docs/features/README.md` |
| **E17** | 仓库根 | **无 `CHANGELOG` / 发布说明**；`README.md:28,150` 写"32 个测试"，`doc/13:164` 写"32 个测试"，`verification-v3.md:65` 实测"65/65"，`doc/14:33` 写"48 个"，索引又写"51 个后端用例" |
| **E18** | `doc/16-部署与运维手册.md:317,322,385` | 仍写"模型安装后需重启后端"；只写"dev 内存，重启后索引需重扫"；备份章节存在但无独立可执行清单 |
| **E19** | `doc/11-接口设计.md:670-689,3086` | 手工维护"105 项接口 / 47 已实现"基线；`server/pom.xml:23,87-89` 已引入 springdoc 2.6.0，`/v3/api-docs` 才是实际契约 |
| **E20** | `doc/07-技术架构设计.md:76,806` | 已登记"V1.0 目标 Go+React+PG vs 实际 Java+Vue+H2"偏差；登记了可选 H2 file 模式（`:806`），但未与本需求联动 |

### 3.4 截图与自动化

| 编号 | 位置 | 实测结论 |
| --- | --- | --- |
| **E21** | `screenshots/01-timeline.png`…`20-mobile-drawer.png`、`screenshots/{face-status,map-labels,library-mounts,...}/` | 既有截图分散、无 manifest/索引；`screenshots/final/` **不存在** |
| **E22** | `scripts/verify/v3-face-install.mjs:1-80`、`v7-api-404.mjs`、`scripts/verify/README.md` | 已具备零依赖 CDP 范式：自动发现 Edge/Chrome、临时 profile、`DevToolsActivePort`、`Page.captureScreenshot`、DOM 断言、退出码 0/1/2/3、证据目录 |
| **E23** | `web/src/router/index.ts:23-192` | 路由共 25 条（含 `/login`、`/setup`、`/s/:token`、/403、18 条业务路由、7 条设置路由、404） |
| **E24** | `web/src/views/settings/SystemSettingsView.vue:267-415` | 系统设置 6 个 tab：`overview / tasks / config / audit / components / backup`；`components` 为 lazy |
| **E25** | `web/src/layouts/DefaultLayout.vue:213`、`web/src/components/common/UploadDrawer.vue` | 存在"上传"抽屉入口；可作为截图矩阵项 |

### 3.5 目标目录实测

| 项 | 实测值 |
| --- | --- |
| 目录 | `C:\Users\Administrator\Downloads\baidu_images` 存在 |
| 文件 | 390 个，全部 `.jpg`；无子目录 |
| 大小/命名 | 形如 `建筑_0001.jpg`…（中文文件名，属允许字符） |
| 仓库边界 | 位于仓库之外；不属于 `web/**`、`data/**` |

---

## 4. 组件定位

### 4.1 核心职责

本组件负责把"真实本地照片目录"接入为可浏览资产，并让项目文档与验收证据达到可交付、可复现、可审计的最终状态。

### 4.2 核心输入

| 输入 | 来源 | 内容概要 |
| --- | --- | --- |
| 目标目录 | 用户给定（配置/环境变量） | 绝对路径；必须存在、可读；当前为 390 个 jpg |
| 初始化命名 | 用户/默认约定 | 存储后端名、媒体库名、默认相册名 |
| 既有实体契约 | 后端 API | 存储后端、库、挂载、相册、扫描任务 |
| 扫描事实 | 文件系统 + 扫描任务 | 文件数、扩展名、可读性、扫描状态、资产统计 |
| 文档基线 | `doc/`、`docs/`、`README.md` | 01~16 历史基线、SOP、特性记录 |
| 截图任务清单 | 本文件 §8.3 矩阵 | 路由、tab、弹窗、角色、状态 |
| 登录凭据 | 环境变量（演示账号见 README） | 仅用于自动化；不得写入证据 |
| 服务台账 | 执行者 | 5173/8080 的 PID、重启记录 |

### 4.3 核心输出

| 输出 | 目标 | 内容概要 |
| --- | --- | --- |
| 可用媒体库 | 系统 | 1 个本地后端 + 1 个媒体库 + 1 条挂载 + 1 个默认相册（幂等） |
| 资产 | 时间轴/相册/搜索 | 390 个 ACTIVE 资产；统计与目录一致 |
| 扫描结论 | 验收者 | 任务终态、库扫描状态、`lastScanAt`、资产/字节统计 |
| 恢复结论 | 运维/验收者 | 重启后实体数量、资产恢复时间、重复实体数 |
| 文档索引 | 全体角色 | `docs/README.md` 与 13 类文档落点、链接校验结果 |
| 变更日志 | 发布/运维 | 本次 Added/Changed/Fixed/Known issues |
| 截图证据 | 验收/发布 | `screenshots/final/*.png` + `manifest.json` + `REPORT.md` |
| 脱敏摘要 | 日志/报告 | 路径别名、来源标识、结果分类；无凭据 |

### 4.4 职责边界

1. 不负责改造存储 SPI、扫描算法、缩略图、分享、权限模型。
2. 不负责把 dev 默认切到 H2 file；持久化库只作为文档中的可选方案。
3. 不负责设计"用户自定义默认相册"的产品功能；只交付本实例的默认相册语义。
4. 不负责清理用户目录中的重复/坏图；扫描只索引，不修改原件。
5. 不负责补做未实现的移动端/桌面端功能截图（仅截当前 Web 可达页面与桌面设置页）。
6. 不负责修复历史未通过项；只保证不回归。
7. 不负责把个人目录路径"美化"进产品 UI；管理员设置页的真实路径展示是既有契约。

---

## 5. 领域术语

**本地存储后端（Local Storage Backend）**
: 协议为 `local`、以宿主机某个绝对目录为根的一类存储后端；系统只读/读写访问该目录，不搬移原件。

**媒体库（Library）**
: 一组存储后端挂载 + 资产索引的逻辑集合，是相册、时间轴、扫描的归属单位。

**挂载（Mount）**
: 把某个存储后端接入某个媒体库的关系；一个库可挂载多个后端，一个后端可被多个库挂载。

**默认相册（Default Album）**
: 本需求定义的、每个媒体库内唯一的"全量资产相册"；用于让"新接入的库"有一个用户可直接点开的资产落点。
: 备注：系统当前不存在该实体（E8），本需求必须给出可验证的定义与唯一性规则。

**资产（Asset）**
: 一张照片或一个视频在系统中的元数据记录；只有扫描通过扩展名/大小校验并成功入库的文件才计为资产。

**扫描完成（Scan Completed）**
: 扫描任务到达终态 `SUCCEEDED`，且媒体库 `scanState=IDLE`、`lastScanAt` 已更新、资产数与目录事实一致的状态。

**幂等初始化（Idempotent Initialization）**
: 重复执行（含每次进程重启）都不会产生重复后端/库/挂载/相册，也不会重复提交扫描的初始化方式。

**重启恢复（Restart Recovery）**
: 进程重启后，配置类实体自动重建或从持久库读回，资产在限定时间内重新可用；不依赖内存任务记录。

**现行文档（Current Documentation）**
: 位于 `docs/`、由 `docs/README.md` 索引、与当前代码一致的文档；`doc/01`~`doc/16` 不再承担该职责。

**历史基线（Historical Baseline）**
: `doc/01`~`doc/16` 的需求/设计快照；保留可追溯性，但不得作为现行操作依据。

**功能覆盖矩阵（Feature Coverage Matrix）**
: 截图项与路由/tab/弹窗/角色/状态的对应表；每项必须有截图文件与结果记录。

**证据清单（Evidence Manifest）**
: 描述每张截图的 ID、标题、路由、角色、状态、视口、文件、哈希、采集时间、结论的机器可读文件。

**路径别名（Path Alias）**
: 对外摘要/日志/证据中替代用户目录绝对路径的固定标识（如 `<local-library-root>`），用于可读性与脱敏的平衡。

---

## 6. 角色与边界

### 6.1 核心角色

- **OWNER/ADMIN**：配置本地后端、创建库与挂载、创建默认相册、触发扫描、执行降级态构造与恢复；对"把哪个目录接入系统"负责。
- **EDITOR**：可编辑库/相册/资产；**不可**管理存储后端（`/storage/backends` 仅 OWNER/ADMIN）。
- **VIEWER/GUEST**：只读浏览；不得看到管理入口，不得执行配置。
- **运维/开发者**：执行启动初始化、重启台账、文档维护、构建与发布门禁。
- **测试/验收者**：执行 AC/V、采集截图、核对 manifest、复核不回归。
- **文档守护人**：维护 `docs/README.md`、链接校验、口径一致性、变更日志。

### 6.2 外部系统

- **后端服务（:8080）**：提供存储/库/相册/扫描/任务/系统设置接口；本次允许按纪律重启。
- **前端 dev server（:5173）**：页面与 HMR；**全程不得重启**。
- **H2（dev 内存 / prod file）**：承载实体与任务；dev 重启清空。
- **宿主机文件系统**：目标目录（只读访问）与 `data/**`（缩略图、缓存）。
- **扫描任务引擎**：执行资产索引、上报进度与终态。
- **浏览器 + CDP**：截图与 DOM 断言载体。
- **springdoc `/v3/api-docs`**：API 现行契约来源。
- **既有验证脚本与证据**：V1~V48 的回归基线。

### 6.3 交互上下文

```plantuml
@startuml
skinparam componentStyle rectangle
left to right direction

actor "OWNER/ADMIN" as Admin
actor "EDITOR/VIEWER" as Other
actor "运维/开发者" as Ops
actor "测试/验收者" as QA

component "系统最终化\n本地库挂载 · 文档 · 证据" as Feat
component "后端 :8080\n存储/库/相册/扫描/任务" as BE
component "前端 :5173\n页面/HMR(禁重启)" as FE
database "H2\ndev 内存 / prod file" as DB
component "宿主机文件系统\n目标目录(390 jpg)" as FS
component "扫描任务引擎" as Task
component "浏览器 + CDP" as Browser
component "springdoc\n/v3/api-docs" as API

Admin --> FE : 配置/挂载/相册/扫描
Other --> FE : 只读浏览（受限入口）
Ops --> Feat : 启动初始化 · 重启台账 · 构建
QA --> Feat : 执行 AC/V · 截图 · 复核
Feat --> BE : 复用既有接口（不新增业务契约）
BE --> DB : 实体/任务
BE --> FS : 只读扫描目标目录
BE --> Task : 提交扫描/查询终态
Feat --> Browser : CDP 驱动截图与断言
FE --> BE : /api/v1 同源请求
Feat --> API : 采集现行 API 快照
@enduml
```

---

## 7. DFX 约束

### 7.1 性能

1. 初始化提交（后端/库/挂载/相册的建立）在**请求线程内不得扫描**；单个管理接口 P95 ≤ 2 s。
2. 首次扫描 390 个 jpg 的资产入库应在 **≤ 5 min** 内完成（本机、本地盘）；重启后的自动恢复（配置 + 扫描）应在 **≤ 5 min** 内达到资产数 390。
3. 时间轴/库列表首屏在资产 390 时 P95 ≤ 2 s；缩略图按需生成，不要求首屏全量。
4. 截图自动化单轮执行 ≤ 30 min（含登录、页面等待、负向状态构造与恢复）；单张页面等待上限 20 s。
5. 文档链接校验脚本执行 ≤ 10 s（仅本地文件）。

### 7.2 可靠性

1. 初始化必须幂等：连续执行 ≥3 次，后端/库/挂载/默认相册各 1 条；同一时刻扫描任务 ≤1 个。
2. 重启恢复必须自洽：dev 内存库重启后，允许实体 ID 变化，但"数量与语义"必须一致；资产允许通过重扫恢复，不得要求保留任务记录。
3. 扫描失败不得破坏其他库：一个库 `ERROR` 时，其他库仍可浏览与扫描。
4. 任何"半套配置"都不可接受：初始化失败时必须回滚到执行前状态，或明确记录未完成项并阻止"已成功"判定。
5. 证据写入必须原子：截图先写临时文件再改名；`manifest.json` 最后写；失败不得留下 0 字节 PNG。
6. 截图失败可重跑：同名覆盖，不产生重复目录/重复 manifest 条目。

### 7.3 安全性

1. 目标目录默认**只读**接入（后端 `readOnly=true`）；扫描不得写、删、移、改名原件。
2. 路径校验必须拒绝：不存在、非目录、不可读、指向 `<repo>/web/**`、含控制字符、长度 >1024；允许仓库外绝对路径（这是本地库的正常形态）。
3. 凭证只从环境变量读取；证据、日志、报告、manifest 不得含口令、JWT、refresh cookie、分享解锁口令。
4. 证据/日志/新增摘要中的用户目录路径必须使用固定别名（`<local-library-root>`）；管理员设置页可显示真实路径（既有契约，文档需说明）。
5. 新增脚本不得写入 `web/**`、不得触碰 `web/public/fonts/**`、不得修改产品配置；临时文件只允许写 `data/tmp/**` 或系统临时目录。
6. 临时创建分享用于匿名截图时，必须在截图后删除，并在报告中记录创建/删除时间与结果。

### 7.4 可维护性

1. 路径只允许一个生效入口（配置/环境变量）；不得在脚本、文档、代码中写第二套默认值。
2. 默认相册必须只有一个语义定义与一个名称常量；文档、种子、脚本、验收必须引用同一口径。
3. 文档必须可机器检查：frontmatter 字段、索引覆盖、相对链接、口径关键词。
4. 截图矩阵与 manifest 必须同源：矩阵项 ID = manifest ID = 文件名前缀；新增项只能追加。
5. 任何失败分类/结论必须进入 `verification-*.md` 对应 V 行，禁止只写在聊天记录里。

### 7.5 兼容性

1. 不新增业务端点、不改既有响应字段；初始化只能调用既有接口或等价服务能力。
2. dev/prod/desktop 的 `APP_DATA_DIR` 语义不变；`data/maps`、`data/models/face` 等既有路径不变。
3. 后端 `mvnw test` 与前端 `npm run build`（含 `vue-tsc --noEmit`）必须通过；测试数不得减少。
4. 既有证据文件不得被覆盖；新证据只进 `screenshots/final/`。
5. Windows 与 Linux 若需脚本，必须同构（参数、输出字段、退出码一致）。
6. 迁移/回滚：初始化产生的实体可按"删除库/卸载/删除后端"回滚；不得删除目标目录文件。

---

## 8. 核心能力

## 8.1 本地库配置与默认相册挂载（F-SYS-02）

### 8.1.1 业务规则

1. **接入对象明确**：必须把目标目录注册为 `protocol=local` 的存储后端，且只允许 1 个"同一目录"的本地后端。
   a. 验收条件：连续执行/重启后，`GET /api/v1/storage/backends?protocol=local` 中 `rootPath` 归一化等于目标目录的条目数 = 1。
2. **目录前置校验**：注册前必须校验目录存在、是目录、可读、不是 `web/**`；不满足时禁止注册。
   a. 验收条件：构造不存在目录/文件路径/`<repo>/web/...` → 明确失败，且不产生后端、库、挂载、相册中的任何一条。
3. **仓库外路径允许、相对路径不得歧义**：允许目标目录位于仓库外（用户下载目录）；配置值必须是绝对路径或可解析为唯一绝对路径，禁止依赖"碰巧的当前目录"。
   a. 验收条件：以仓库根与其它 cwd 各执行一次初始化，均指向同一目标目录且只产生 1 条后端。
4. **只读接入**：该后端必须以 `readOnly=true` 接入；系统不得在目标目录产生任何文件。
   a. 验收条件：初始化与扫描前后，目录文件数 = 390、文件列表哈希集合不变、目录内无新增临时文件。
5. **媒体库唯一**：必须创建或复用 1 个媒体库（默认名 `本地下载图库`）承载该后端，归属 OWNER，时区默认 `Asia/Shanghai`。
   a. 验收条件：`GET /api/v1/libraries` 中同名库条目数 = 1，`ownerId` 为 OWNER。
6. **挂载幂等**：库与后端之间必须存在且仅存在 1 条启用挂载，默认包含子目录（当前无子目录，语义保持一致）。
   a. 验收条件：重复初始化后 `libraries[].backends` 中该后端出现次数 = 1，`enabled=true`，`includeSubdir=true`。
7. **默认相册存在且唯一**：必须在目标媒体库内提供 1 个"默认相册"；默认采用**空规则智能相册**语义（该库全部 ACTIVE 资产，随扫描自动包含新资产）。
   a. 验收条件：`GET /api/v1/albums?libraryId={id}` 中名称为 `默认相册` 的条目数 = 1；其 `assetCount` 与库 `assetCount` 一致。
   b. 备选语义（仅当用户否决默认方案时）：手动相册 + 批量加入当前资产；此时必须额外说明"后续扫描不自动新增"。
8. **扫描触发**：首次接入或资产数为 0 时，必须触发一次 `INCREMENTAL` 扫描；已有资产且 `lastScanAt` 非空时不得重复触发。
   a. 验收条件：重启前后任务中心 `SCAN` 任务不因重启而无限增长；资产数已恢复后再次重启，任务数不增加。
9. **扫描完成判定**：必须以"任务终态 + 库状态 + 统计"三重判定，不得只看 202。
   a. 验收条件：任务 `status=SUCCEEDED`、库 `scanState=IDLE`、`lastScanAt` 更新、`stats.assetCount=390`，四者同时成立才记为通过。
10. **资产数量核对**：目录内允许格式文件数 = 390；扫描后 `assetCount` 必须等于该数；任何差异必须给出"不支持格式/隐藏/不可读"清单。
    a. 验收条件：`GET /api/v1/libraries/{id}/stats` → `assetCount=390`、`imageCount=390`、`videoCount=0`。
11. **格式兼容**：`.jpg` 必须在允许扩展名内（E13）；中文文件名不得导致遗漏。
    a. 验收条件：随机抽查 ≥5 个中文名文件（含首尾编号）在资产列表可查、缩略图可取。
12. **默认相册内容一致**：默认相册必须能看到该库资产，且不混入其他库资产。
    a. 验收条件：`GET /api/v1/albums/{albumId}/assets` 返回条目数 = 390，且每个资产的 `libraryId` = 目标库。
13. **失败降级**：目录不可用（不存在/无权限/被占用）时，必须保持"库可见但不产出假资产"，其他库不受影响。
    a. 验收条件：构造不可用目录 → 后端 `OFFLINE`、库资产 0、扫描 `ERROR`；`家庭相册` 仍可正常浏览；恢复目录后重新初始化 → 资产 390。
14. **重启恢复**：重启后必须自动恢复到"后端 1 + 库 1 + 挂载 1 + 默认相册 1 + 资产 390"，且无重复实体。
    a. 验收条件：连续重启 2 次，每次 ≤5 min 后核对上述 5 项；实体计数不增长。
15. **配置持久化语义必须二选一并落文档**：
    - 方案 A（默认推荐）：启动期幂等初始化（每次启动检查并补齐），不切换数据库；
    - 方案 B（可选）：dev 切 H2 file 持久化，需单独评估对 V1~V48 与 Flyway 种子的影响。
    a. 验收条件：文档明确写出所选方案、回滚方式与"dev 索引仍需重扫"的限制；方案 A 下重启恢复 AC 仍成立。
16. **脱敏**：新增摘要/日志/证据必须使用 `<local-library-root>` 别名；管理员设置页显示真实路径是既有契约，需在文档标注。
    a. 验收条件：正则扫描新增日志/报告/manifest 零命中 `C:\\Users\\`、`/Users/`、`Administrator`；设置页截图可按既有契约出现真实路径（不计为违规）。
17. **权限**：存储后端管理仅 OWNER/ADMIN；库/相册编辑允许 EDITOR；VIEWER 只读。
    a. 验收条件：VIEWER 调 `POST /api/v1/storage/backends` → 403 `CA-COM-004`；OWNER 成功。
18. **禁止项**：禁止把目标目录写进仓库、`web/**`、`web/dist`、发布物；禁止把"下载/扫描完成"表述为"相册已整理完成"；禁止在未校验目录时写"已接入"。
    a. 验收条件：`git status` 无目标目录文件；扫描结束文案只描述索引结果，不承诺整理/去重。

### 8.1.2 交互流程

```plantuml
@startuml
actor "OWNER/ADMIN 或运维" as U
participant "系统最终化能力" as F
participant "后端 :8080" as BE
participant "宿主机文件系统" as FS
participant "扫描任务" as T
participant "页面 :5173" as UI

U -> F : 提供目标目录 + 命名
F -> FS : 校验 存在/目录/可读/非 web
alt 校验失败
  F --> U : 明确失败（定位码，无绝对路径）
else 校验通过
  F -> BE : 查询同目录本地后端
  alt 已存在
    F -> BE : 复用后端
  else 不存在
    F -> BE : 创建本地后端（只读）
  end
  F -> BE : 查询/创建媒体库
  F -> BE : 查询/建立挂载（幂等）
  F -> BE : 查询/创建默认相册（空规则全量）
  F -> T : 条件满足时提交扫描
  T -> FS : 只读遍历 390 个文件
  T --> BE : 资产入库 + 统计
  BE --> UI : 库/资产/相册可见
  F --> U : 结果摘要（别名路径 + 数量 + 状态）
end
@enduml
```

### 8.1.3 异常场景

1. **目录不存在**
   a. 触发条件：配置指向已删除/未挂载的盘符。
   b. 系统行为：拒绝注册；不创建任何实体；日志只写原因码与别名。
   c. 用户感知：明确"目录不存在/不可访问"，给出检查路径的说明；不出现"已接入"。

2. **目录是文件或含控制字符**
   a. 触发条件：误传文件路径/非法字符。
   b. 系统行为：前置拒绝。
   c. 用户感知：`CA-COM-002` 类参数错误语义 + 可读文案。

3. **目录指向 `web/**`**
   a. 触发条件：把前端源码/字体目录当图库。
   b. 系统行为：拒绝；不得写任何文件（防止 Vite 监听崩溃）。
   c. 用户感知："该目录属于应用资源目录，禁止接入"。

4. **重复执行**
   a. 触发条件：初始化脚本/启动初始化执行 ≥2 次。
   b. 系统行为：复用既有后端/库/挂载/相册；不重复提交扫描。
   c. 用户感知：结果摘要显示"已存在/复用"，实体数不变。

5. **扫描进行中再次触发**
   a. 触发条件：库已 `SCANNING`。
   b. 系统行为：拒绝并返回既有任务语义（`CA-SYS-003`）。
   c. 用户感知："该媒体库正在扫描"。

6. **目录不可读/文件被占用**
   a. 触发条件：权限变化、杀软锁定。
   b. 系统行为：后端 `OFFLINE`；扫描 `ERROR`；不产生假资产。
   c. 用户感知：库可见但资产 0，提示检查权限；其他库不受影响。

7. **资产数超过上限**
   a. 触发条件：目录文件数 > 50,000。
   b. 系统行为：扫描拒绝（`CA-LIB-009`），不继续入库。
   c. 用户感知：明确上限与建议（分批/切持久化评估）。

8. **重启后资产未回来**
   a. 触发条件：dev 内存库重启，自动恢复未执行或扫描失败。
   b. 系统行为：保留配置实体（若恢复成功）但资产 0；不得显示"扫描完成"。
   c. 用户感知：库存在、资产 0、状态提示"需重新扫描"，并提供触发入口。

9. **半套配置**
   a. 触发条件：创建后端成功但库/挂载失败。
   b. 系统行为：回滚已创建项，或全部标记未完成并阻止成功判定。
   c. 用户感知：结果摘要明确"未完成项"，不出现"成功"。

10. **权限不足**
    a. 触发条件：EDITOR/VIEWER 调用后端管理。
    b. 系统行为：403 `CA-COM-004`，不产生数据。
    c. 用户感知："无权管理存储后端"。

---

## 8.2 文档生命周期补齐（F-DOC-01）

### 8.2.1 现状盘点（已有 / 缺失 / 过时）

**已有**

| 类别 | 现有落点 | 说明 |
| --- | --- | --- |
| 需求基线 | `doc/01`~`doc/06`、`doc/README.md` | 产品/功能/存储/NFR/架构选型/版本规划 |
| 架构设计 | `doc/05`、`doc/07`、`doc/08` | 含技术选型、模块、DDL、详细设计 |
| 环境 | `doc/09` | 单机环境快照 |
| 计划 | `doc/10` | 多端排期 |
| API | `doc/11` | 手工接口基线（已落后） |
| 桌面端 | `doc/12` | 实现说明 |
| 存储协议 | `doc/13` | 适配器说明 |
| 测试 | `doc/14` | 历史测试报告 |
| 覆盖矩阵 | `doc/15` | 需求覆盖基线 |
| 部署运维 | `doc/16`、`deploy/*` | 单 jar/systemd/nginx/备份章节 |
| 开发 SOP | `docs/SOP.md` | 6 步流程 |
| 特性记录 | `docs/features/{face-cluster-and-system-status,map-place-labels}/**` | spec/design/tasks/verification v1~v3 |
| 模板 | `docs/features/TEMPLATE.md` | 仅特性 spec 模板 |
| 根索引 | `README.md` | 快速开始 + 能力表 |

**缺失**

1. `docs/README.md`（现行文档唯一索引）与 `docs/features/README.md`（特性索引）。
2. `CHANGELOG.md` 与发布说明（版本、变更、已知问题、升级/回滚）。
3. 用户手册（登录、时间轴、库、相册、人物、地图、搜索、回收站、分享、任务、设置）。
4. 安全与权限专项（角色矩阵、认证/令牌、审计、脱敏、密钥）。
5. 备份与恢复专项（H2 file、`data/`、缩略图、回滚演练）。
6. 故障排查专项（端口、H2、模型、地图、字体、文件锁、权限）。
7. 开发规范/贡献指南（分支、提交、测试、脚本、评审、文档更新触发点）。
8. 现行 API 参考（`/v3/api-docs` 快照 + 错误码）与数据模型（迁移 V1~V5 + 实体对照）。
9. 文档质量门禁（链接校验、口径关键词校验）。

**过时/矛盾**

| 位置 | 现状 | 处理 |
| --- | --- | --- |
| `README.md:28,150`、`doc/13:164` | 32 个测试 | 统一为实际测试总数，并注明日期/命令 |
| `doc/14:33`、`doc/README.md:32` | 48/51 个用例 | 标记历史；由现行测试文档取代 |
| `doc/16:317` | 模型安装后需重启后端 | 改为"可热重载；重启仅兜底" |
| `doc/16:322` | dev 内存，重启后索引需重扫 | 补充"配置恢复方式与恢复时限" |
| `doc/11:689,3086` | 105 接口 / 47 已实现 | 标记历史；现行以 openapi 快照为准 |
| `doc/09` | 含个人目录绝对路径 | 标记"单机环境快照，非通用部署指南" |
| `doc/07:76` | Go/React/PG 目标 vs 实际 Java/Vue/H2 | 已在 §1.4 登记，索引需标注 |
| `doc/14:206` | 瓦片包历史路径 | 已标历史，保持 |
| `doc/` 整体 | 与 `docs/` 双轨无说明 | 统一加"历史基线"banner |

### 8.2.2 目标文档树（现行入口）

```text
docs/
├── README.md                     # 唯一现行索引（分类 + 链接 + 最近核对日期）
├── SOP.md                        # 既有工作流，归入开发规范
├── product/
│   └── scope.md                  # 当前交付范围与已实现能力（引用 doc/01/02 历史基线）
├── architecture/
│   └── overview.md               # 现行架构与关键决策（引用 doc/07/08）
├── api/
│   ├── README.md                 # 鉴权/响应/分页/幂等/错误码 + 接口索引
│   └── openapi.json              # /v3/api-docs 快照（可重新生成）
├── data-model/
│   └── README.md                 # 实体/表/关系 + Flyway V1~V5 对照
├── deployment/
│   └── README.md                 # dev/prod/desktop/单 jar（引用 doc/16）
├── operations/
│   └── runbook.md                # 启动/巡检/日志/指标/重启台账
├── testing/
│   ├── strategy.md               # 分层测试 + 命令 + 测试数
│   └── acceptance-matrix.md      # V 编号 ↔ AC ↔ 证据
├── user-guide/
│   └── README.md                 # 全功能使用手册（链接 screenshots/final）
├── security/
│   └── README.md                 # 角色矩阵/令牌/审计/脱敏/密钥
├── backup-restore/
│   └── README.md                 # 备份项 + 恢复步骤 + 演练
├── troubleshooting/
│   └── README.md                 # 常见故障定位表
├── development/
│   └── README.md                 # 环境/构建/测试/脚本/提交规范/评审
├── releases/
│   └── v0.1.0.md                 # 发布说明（与 CHANGELOG 互链）
├── features/
│   ├── README.md                 # 特性索引
│   └── {feature}/...
└── decisions/                    # 既有目录；若使用则写 ADR
CHANGELOG.md                      # 根目录，Keep a Changelog 风格
```

### 8.2.3 业务规则

1. **唯一现行入口**：`docs/README.md` 必须列出 13 类文档并链接到实际文件；`doc/README.md` 必须改为"历史基线索引"。
   a. 验收条件：从 `docs/README.md` 可一跳到达每一类文档；`doc/README.md` 首屏含"历史基线"标识。
2. **必须覆盖 13 类**：产品/需求、架构、API、数据模型、部署、运维、测试与验收、用户手册、变更日志/发布说明、安全与权限、备份恢复、故障排查、开发规范/贡献指南。
   a. 验收条件：逐类存在文件且含最小大纲（每类至少 5 个实质小节）。
3. **元数据必填**：每篇现行文档 frontmatter 必须含 `doc_kind`、`owner`（角色）、`last_reviewed`（日期）、`update_triggers`（列表）。
   a. 验收条件：脚本扫描所有 `docs/**/*.md`，缺失字段数 = 0。
4. **模板化**：新增文档必须从模板创建（至少包含用途、读者、前置条件、正文、验证方式、变更记录）。
   a. 验收条件：`docs/_templates/` 下存在 ≥1 个通用模板，且新文档结构一致。
5. **口径单一来源**：同一事实（测试数、热重载、H2 语义、瓦片目录、Maven 仓库、模型路径、启动参数）只允许一个现行表述；历史文档必须带"历史/作废"限定。
   a. 验收条件：关键词校验脚本对现行文档零命中矛盾句式；历史文档全部带限定词。
6. **API 文档自动化**：`docs/api/openapi.json` 必须可由 `/v3/api-docs` 重新生成；接口索引与快照一致；`doc/11` 标记历史。
   a. 验收条件：重新生成后 diff 为 0（除版本/时间字段），接口数量与快照一致。
7. **数据模型可追溯**：必须覆盖 Flyway V1~V5 与实体/表/关系，并标注核对日期。
   a. 验收条件：模型文档中每张表可对应到迁移脚本；新增字段/表无遗漏。
8. **链接零死链**：`README.md` 与 `docs/**/*.md` 的相对链接必须全部可达（排除代码块、外部 URL、锚点）。
   a. 验收条件：`node scripts/verify/check-doc-links.mjs` 退出码 0，broken=0。
9. **证据索引**：`docs/testing/acceptance-matrix.md` 必须链接 `screenshots/final/REPORT.md`、`manifest.json` 与各 verification 文档。
   a. 验收条件：双向链接存在（文档→证据、报告→文档）。
10. **变更日志**：根 `CHANGELOG.md` 必须按 Added/Changed/Fixed/Known issues 记录本次变更，并与 `docs/releases/v0.1.0.md` 互链。
    a. 验收条件：本次三条主线均在 CHANGELOG 有对应条目。
11. **维护责任与触发点**：每类文档必须写 owner 角色与更新触发点（API 变更、配置键变更、脚本变更、迁移、发布、截图矩阵变更）。
    a. 验收条件：触发点表覆盖 ≥6 类事件；每类文档至少 1 个触发点。
12. **禁止项**：禁止在现行文档中复制大段历史表格（应链接）；禁止写入真实口令/token/私钥；禁止把个人绝对路径写进通用文档（环境快照除外并标注）。
    a. 验收条件：敏感词扫描零命中；重复大表检测为 0（或明确标注"摘录"）。

### 8.2.4 交互流程

```plantuml
@startuml
actor "文档守护人" as D
participant "docs/README 索引" as IDX
participant "13 类现行文档" as DOC
participant "链接/口径校验脚本" as CHK
participant "CHANGELOG/发布说明" as REL
actor "开发/运维/验收" as U

D -> IDX : 分类登记 + 最近核对日期
D -> DOC : 按模板补齐/更新
D -> CHK : 执行链接与口径校验
alt 校验失败
  CHK --> D : broken/矛盾清单
  D -> DOC : 修正后重跑
else 校验通过
  CHK --> D : 通过 + 报告
  D -> REL : 记录本次变更
  U -> IDX : 按角色进入对应文档
  DOC --> U : 现行口径 + 证据链接
end
@enduml
```

### 8.2.5 异常场景

1. **历史文档被继续当现行使用**：`doc/README.md` 未标注 → 读者按旧口径操作；处理：加 banner + 索引重定向 + 关键词扫描。
2. **链接失效**：文件移动/改名 → 校验脚本失败；处理：CI/本地门禁阻断，修复后重跑。
3. **API 快照过期**：代码新增接口但未重新生成 → diff 非空；处理：发布前强制重新生成并提交。
4. **测试数再次漂移**：多人各写一份 → 单一来源（测试文档）+ 其他处只链接。
5. **文档范围蔓延**：试图重写 01~16 → 明确冻结；新增内容只进 `docs/`。
6. **路径/凭据泄露**：文档示例含真实口令 → 扫描失败；改用环境变量占位符。
7. **截图与文档脱节**：矩阵项改名 → 双向链接校验失败；以 manifest ID 为准。

---

## 8.3 最终版全功能截图（F-QA-01）

### 8.3.1 功能覆盖矩阵

> 说明：矩阵按"路由 + 设置 tab + 关键弹窗 + 角色/状态"组织；`data-dependent` 表示依赖数据存在，若不可达必须截"不可达/空态"并记录原因，**不得**标记通过。

| ID | 页面/功能 | 路由/入口 | 角色 | 状态 | 必截内容 |
| --- | --- | --- | --- | --- | --- |
| F01 | 登录 | `/login` | 匿名 | 正常 | 表单、品牌、错误提示位 |
| F02 | 首启向导（已初始化） | `/setup` | 匿名 | 已初始化 | 重定向/提示（不得伪造向导） |
| F03 | 无权访问 | `/403` | VIEWER | 受限 | 403 文案 |
| F04 | 分享密码门 | `/s/{token}` | 匿名 | 需口令 | 口令输入框 |
| F05 | 分享相册（已解锁） | `/s/{token}` | 匿名 | 正常 | 资产网格/下载限制 |
| F06 | 时间轴 | `/` | OWNER | 正常 | 资产缩略图、时间分组 |
| F07 | 目录浏览 | `/libraries/{id}/explorer` | OWNER | 正常 | 树 + 列表 |
| F08 | 资产详情/查看器 | `/assets/{id}` | OWNER | 正常 | 大图 + 元数据 |
| F09 | 相册列表 | `/albums` | OWNER | 正常 | 默认相册可见 |
| F10 | 相册详情 | `/albums/{id}` | OWNER | 正常 | 390 资产/空态 |
| F11 | 人物 | `/people` | OWNER | 正常/空态 | 人物网格或原因区 |
| F12 | 人物详情 | `/people/{id}` | OWNER | data-dependent | 可达则详情；否则 404 证据 |
| F13 | 地图 | `/map` | OWNER | 正常 | 底图 + 地名 + 聚类 |
| F14 | 搜索 | `/search` | OWNER | 正常 | 查询与结果 |
| F15 | 分享管理 | `/shares` | OWNER | 正常 | 列表/状态 |
| F16 | 重复照片 | `/duplicates` | OWNER | 正常/空态 | 分组/提示 |
| F17 | 回收站 | `/trash` | OWNER | 正常/空态 | 列表/空态 |
| F18 | 任务中心 | `/tasks` | OWNER | 正常 | 扫描任务终态 |
| F19 | 存储设置 | `/settings/storage` | OWNER | 正常 | 后端列表/测试 |
| F20 | 媒体库设置 | `/settings/libraries` | OWNER | 正常 | 目标库 + 390 |
| F21 | 用户与权限 | `/settings/users` | OWNER | 正常 | 角色矩阵 |
| F22 | 设备配对 | `/settings/devices` | OWNER | 正常 | 配对入口 |
| F23 | 账户与安全 | `/settings/security` | OWNER | 正常 | 会话/口令 |
| F24 | 桌面设置 | `/settings/desktop` | OWNER | 正常 | 双模式说明 |
| F25 | 系统设置·概览 | `/settings/system?tab=overview` | OWNER | 正常 | 指标/健康 |
| F26 | 系统设置·任务 | `?tab=tasks` | OWNER | 正常 | 任务列表 |
| F27 | 系统设置·配置 | `?tab=config` | OWNER | 正常 | 白名单配置 |
| F28 | 系统设置·审计 | `?tab=audit` | OWNER | 正常 | 审计过滤 |
| F29 | 系统设置·组件与工具包 | `?tab=components` | OWNER | 正常 | 12 项（7+5）、`face.model=NORMAL` |
| F30 | 系统设置·备份与恢复 | `?tab=backup` | OWNER | 正常 | 导出/恢复入口 |
| F31 | 挂载管理弹窗 | `/settings/libraries` → 挂载 | OWNER | 正常 | 后端勾选/已挂载 |
| F32 | 分享创建弹窗 | `/shares` → 新建 | OWNER | 正常 | 口令/有效期/限制 |
| F33 | 重装确认弹窗 | `?tab=components` → 重装 | OWNER | NORMAL | 体积/许可/二次确认（**不提交**） |
| F34 | 上传抽屉 | 布局"上传" | OWNER | 正常 | 拖拽/队列 |
| F35 | 目录树展开 | Explorer | OWNER | 正常 | 多级树 |
| F36 | 树内搜索 | Explorer | OWNER | 正常 | 搜索结果 |
| F37 | 树批量选择 | Explorer | OWNER | 正常 | 多选/批量工具条 |
| F38 | 树右键菜单 | Explorer | OWNER | 正常 | 上下文菜单 |
| F39 | 降级态：人脸组件 | `?tab=components` | OWNER | DEGRADED | `face.model` 红色标签 + 原因 + 入口 |
| F40 | 缺失/降级态：地图接口 | `/map` | OWNER | 404 注入 | 警告条唯一、toast=0、底图仍在 |
| F41 | 空态：搜索无结果 | `/search?q=...` | OWNER | 空态 | "无结果"且不是错误页 |
| F42 | 只读角色受限 | `/settings/storage` | VIEWER | 403/重定向 | 受限证据 |
| F43 | 离线校验结果 | `?tab=components` → 离线校验 | OWNER | NORMAL | verdict + 文件结果 |
| F44 | 引擎重载结果 | `?tab=components` → 重新加载 | OWNER | NORMAL | 成功/耗时（PID 不变） |

> 覆盖核对：路由 25 条中，公共页 5 条、业务页 13 条、设置页 7 条已全部落入 F01~F30；系统设置 6 个 tab 全覆盖；组件与工具包操作区 4 类动作覆盖 F33/F43/F44 + F29/F39。

### 8.3.2 业务规则

1. **矩阵完整性**：F01~F44 每项必须有 1 张 PNG + 1 条 manifest 记录；缺项即失败。
   a. 验收条件：manifest 条目数 ≥44，且 ID 集合 = 矩阵 ID 集合。
2. **路由完整性**：以 `web/src/router/index.ts` 为准，所有非 404 路由必须至少被一项覆盖。
   a. 验收条件：脚本比对路由清单与矩阵路由集合，缺失数 = 0。
3. **状态完整性**：正常、缺失/降级、空态各 ≥1 张；并记录构造方式与恢复结果。
   a. 验收条件：F06/F20 为正常；F39/F40 为降级/缺失；F41（或 F16/F17）为空态。
4. **角色完整性**：OWNER 正常、VIEWER 受限、匿名分享三类角色均出现。
   a. 验收条件：F01/F06（OWNER）、F42（VIEWER）、F04/F05（匿名）。
5. **只读采集**：截图过程不得新增/删除业务数据；分享可为截图临时创建并在结束后删除；重装/安装动作只打开弹窗不提交。
   a. 验收条件：截图前后库/相册/资产计数不变；临时分享已删除；无安装任务新增。
6. **命名与归档**：文件名 `screenshots/final/{ID}-{slug}.png`；清单 `manifest.json`；报告 `REPORT.md`。
   a. 验收条件：目录内无匿名文件；ID 前缀与矩阵一致。
7. **脱敏**：PNG/JSON/MD 不得含口令、JWT、refresh cookie、分享口令、完整 URL 查询串、用户目录绝对路径。
   a. 验收条件：正则扫描（含 OCR 文本辅助可选）零命中；`<local-library-root>` 别名允许。
8. **页面完成态**：不得在骨架屏/全局 loading/错误 toast 未消失时截图。
   a. 验收条件：每张图主内容区可见、文本可读、无"加载中"占位。
9. **服务保护**：截图前后 5173 PID 不变；8080 若为构造降级态重启，必须有 5 步台账并复核三接口。
   a. 验收条件：台账含旧/新 PID、命令行、时间窗、恢复结果；5173 PID 前后一致。
10. **可重跑**：重复执行覆盖同名文件与 manifest，不产生重复条目/目录。
    a. 验收条件：连续执行 2 次，文件数不翻倍，manifest ID 仍唯一。
11. **证据可校验**：每张 PNG 字节数 > 20 KB 且 SHA-256 写入 manifest。
    a. 验收条件：哈希校验与文件一致；0 字节/空白页失败。
12. **报告可索引**：`REPORT.md` 必须含矩阵结论、限制、时间、角色、服务状态；被 `docs/testing/acceptance-matrix.md` 与 `docs/README.md` 链接。
    a. 验收条件：双向链接可达；报告含"未通过/不可达"清单（如有）。

### 8.3.3 自动化要求

1. 新增 `scripts/verify/final-screenshots.mjs`（零依赖，复用 E22 范式）；默认输出 `screenshots/final/`。
2. 环境变量：`FINAL_USER`、`FINAL_PASSWORD`、`FINAL_VIEWER_USER`、`FINAL_VIEWER_PASSWORD`、可选 `FINAL_SHARE_TOKEN`、`FINAL_BROWSER`、`FINAL_BASE`（默认 `http://localhost:5173`）。
3. 视口固定 1440×1000；每步等待选择器/文本，禁止固定 `sleep` 作为唯一等待手段。
4. 失败退出码沿用 `0/1/2/3`（通过/断言失败/登录失败/环境问题）；**环境问题不得写成通过**。
5. 负向态 F39 通过 8080 以 `--app.ai.face.enabled=false` 启动构造（不破坏模型文件）；F40 通过 CDP `Fetch` 仅拦截 `GET /api/v1/map/packs` 返回 404，其他请求放行。
6. 分享截图：优先使用 `FINAL_SHARE_TOKEN`；否则通过 API 创建 1 个临时分享（限制项最小），截图后删除并记录。
7. 脚本必须写 `manifest.json`（最后写）与 `REPORT.md` 模板；不得写口令。

### 8.3.4 交互流程

```plantuml
@startuml
actor "验收者" as QA
participant "final-screenshots.mjs" as S
participant "浏览器/CDP" as B
participant "前端 :5173" as FE
participant "后端 :8080" as BE
participant "screenshots/final" as OUT

QA -> S : 设置凭据/可选分享 token
S -> FE : 探活 + 记录时间
S -> B : 启动临时 profile（无头）
S -> B : 登录（OWNER）
loop 矩阵项
  S -> B : 导航/点击/等待完成态
  alt 数据不可达
    S -> B : 截"不可达/空态"并记 data-dependent
  else 正常
    S -> B : Page.captureScreenshot
  end
  S -> OUT : 写 PNG（原子改名）
end
S -> B : 切换 VIEWER / 匿名分享
S -> B : 负向态（仅 F39/F40）
S -> OUT : 写 manifest.json + REPORT.md
S --> QA : 退出码 + 未通过清单
@enduml
```

### 8.3.5 异常场景

1. **5173/8080 未就绪**：脚本退出码 3，不截图；不得重试到影响服务。
2. **登录失败/账号锁定**：退出码 2；报告区分"登录失败"与"断言失败"。
3. **浏览器缺失**：退出码 3；给出可用浏览器路径。
4. **页面慢/骨架屏未结束**：等待超时后记为失败（不得截 loading）。
5. **数据依赖项不可达**（人物详情/重复照片）：截空态/404，记 `data-dependent`；不计"通过"，也不掩盖。
6. **负向态构造失败**：记 `blocked(negative-state)`；F39/F40 仍必须有既有 v3 证据引用，报告注明。
7. **临时分享创建失败**：F04/F05 记 `blocked(share-unavailable)`，不得伪造分享页。
8. **截图脱敏命中**：立即删除该证据并修正，报告标记失败。
9. **8080 重启后未恢复**：按台账恢复并复核三接口；截图轮次作废重跑。
10. **证据目录写入失败**：退出码 3，不产生半套 manifest。

---

## 8.4 不回归与验收纪律（F-SYS-02/F-DOC-01/F-QA-01 共用）

1. 既有 `AC-F1~F14`、`AC-S1~S13`、`AC-X1~X4`、`AC-FI/FM/FP/FL/FX`、`AC-7/8/9/10/11` 全部保留；本文件只追加。
2. V1~V48 的编号、含义、结论不得改写；必测项（V1/V2/V3/V4/V6/V7/V29~V48 中可执行项）原样复跑或引用证据并注明"未变"。
3. `skipped/blocked` 必须写原因；禁止把 `blocked` 汇总成"通过"。
4. 文档与截图是交付物，不是"聊天的附件"：必须落盘、可索引、可复核。
5. 任何"看起来成功"但无法复现的操作（手工点一次、没有 manifest、没有 V 行）不计为通过。

---

## 9. 数据约束

> 本章只定义业务对象的逻辑约束；不规定表结构、索引或存储实现。

### 9.1 存储后端（StorageBackend）

1. **name**：非空，≤64 字符；本需求默认 `本地下载图库`。
2. **protocol**：本需求固定 `local`。
3. **rootPath**：非空，≤1024；必须解析为绝对路径；必须存在、是目录、可读；禁止指向 `<repo>/web/**`。
4. **readOnly**：本需求必须为 `true`（只读接入）。
5. **status**：连接测试通过为 `ONLINE`；目录不可用为 `OFFLINE`；不得因扫描失败把后端误置为 `ONLINE`。
6. **唯一性**：同一 `protocol + 归一化 rootPath` 只允许 1 条（应用层幂等；不要求新增数据库唯一索引）。
7. **删除约束**：仍被库挂载的后端不得删除（既有 `CA-STO-004`）。

### 9.2 媒体库（Library）

1. **name**：非空，≤64；本需求默认 `本地下载图库`。
2. **ownerId**：必须为 OWNER 用户；默认演示 OWNER。
3. **timezone**：默认 `Asia/Shanghai`；非法时区拒绝。
4. **dedupMode**：沿用既有默认 `MERGE`，本需求不修改。
5. **唯一性**：同一 `name + ownerId` 只允许 1 条（应用层幂等）。
6. **scanState**：取值为既有 `IDLE / SCANNING / ERROR`；本需求完成态必须是 `IDLE` 且 `lastScanAt` 非空。
7. **assetCount / totalBytes**：必须与扫描结果一致；不得手工伪造。

### 9.3 挂载（LibraryBackend）

1. **libraryId + backendId**：必须同时存在；同一组合只允许 1 条。
2. **includeSubdir**：本需求为 `true`（当前目录无子目录，语义保持）。
3. **enabled**：必须为 `true`；禁用视同未挂载。
4. **一致性**：卸载挂载会使该后端在该库的资产转为 MISSING 语义（既有行为）；本需求不得卸载。

### 9.4 相册（Album）

1. **libraryId**：非空；默认相册必须属于目标媒体库。
2. **name**：非空，≤128；本需求默认 `默认相册`。
3. **isSmart / kind**：默认方案为智能相册（`isSmart=true`，`kind=SMART`），规则为空对象 `{}`；备选方案为手动相册（`kind=MANUAL`）。
4. **ruleJson**：智能相册只允许白名单字段；空规则合法。
5. **唯一性**：同一 `libraryId + name` 只允许 1 条（应用层幂等）。
6. **assetCount**：智能相册为动态计数；手动相册为关联计数；必须与库资产数一致（默认方案下）。
7. **内容边界**：默认相册不得包含其他库资产；加入/移除必须走既有相册契约。

### 9.5 资产（Asset）

1. **libraryId**：必须为可浏览库；同一资产只属于 1 个库。
2. **status**：默认相册只统计 `ACTIVE`；`MISSING/DELETED` 不计入。
3. **fileName/扩展名**：必须在允许图片扩展名内（`.jpg` 等）；中文文件名合法。
4. **数量**：目标目录当前 390 个 `.jpg` → 期望 `ACTIVE=390`。
5. **只读**：系统不得修改资产源文件；缩略图等派生件只写 `data/**`。

### 9.6 初始化输入（逻辑参数，键名由设计阶段定稿，语义不变）

| 参数 | 约束 | 默认 |
| --- | --- | --- |
| 目标目录 | 绝对路径；存在/可读/非 `web/**` | 用户给定目录（环境变量注入） |
| 后端名称 | ≤64 | `本地下载图库` |
| 媒体库名称 | ≤64 | `本地下载图库` |
| 默认相册名称 | ≤128 | `默认相册` |
| 默认相册语义 | SMART 空规则 / MANUAL 全量 | SMART 空规则 |
| 是否包含子目录 | 布尔 | `true` |
| 是否只读 | 布尔 | `true` |
| 启动恢复开关 | 布尔；false 时仅手动脚本 | `true` |
| 恢复资产阈值 | 整数；资产数 ≥ 阈值则跳过扫描 | `1` |
| 路径别名 | 固定字符串 | `<local-library-root>` |

> 禁止：把绝对路径、用户名、口令写进可提交的默认配置；路径通过环境变量/本机配置注入。

### 9.7 证据清单（manifest.json）

1. **schemaVersion**：字符串，首版 `1`。
2. **generatedAt**：ISO-8601。
3. **baseUrl**：`http://localhost:5173`（不得含查询串/凭据）。
4. **items[]**：每项含 `id`（F01…）、`title`、`route`、`role`、`state`、`viewport`、`file`、`sha256`、`bytes`、`capturedAt`、`result`（`pass / data-dependent / blocked`）、`note`。
5. **summary**：`total / pass / data-dependent / blocked / failed`；`blocked` 必须附原因。
6. **service**：`web`/`api` 探活结果、`pid5173`（执行者填入）、`apiRestartLedger`（可选）。
7. **脱敏**：不得含口令/token/完整 URL 查询串/用户目录绝对路径。

### 9.8 文档元数据（frontmatter）

1. **doc_kind**：如 `index / product / architecture / api / data-model / deployment / operations / testing / user-guide / security / backup-restore / troubleshooting / development / release / feature-spec`。
2. **owner**：角色名（非个人账号）。
3. **last_reviewed**：ISO 日期。
4. **update_triggers**：字符串数组，至少 1 项。
5. **links**：文档内相对链接必须可达；外部链接允许但不得作为唯一依据。

---

## 10. 验收总表

> 判据要求"可构造、可观察、可归档"；HTTP 200 / 任务 202 / 文件存在均**不是**成功判据；`blocked` 不计通过。

### 10.1 本地库配置与默认相册（AC-L）

| AC | 内容 | 判据 | 证据形态 |
| --- | --- | --- | --- |
| **AC-L1** | 数据链路正确 | 后端 → 库 → 挂载 → 相册 → 资产 五层均可由既有 API 观察到 | 接口 JSON |
| **AC-L2** | 本地后端唯一 | 同目录 `protocol=local` 后端 = 1 | `GET /storage/backends` |
| **AC-L3** | 后端只读在线 | `readOnly=true`、`status=ONLINE` | 接口 JSON + test 响应 |
| **AC-L4** | 媒体库唯一且已挂载 | 同名库 = 1；挂载条目 = 1 且 `enabled=true` | `GET /libraries` |
| **AC-L5** | 默认相册唯一 | 该库内 `默认相册` = 1 | `GET /albums?libraryId=` |
| **AC-L6** | 扫描完成三重判定 | 任务 `SUCCEEDED` + `scanState=IDLE` + `lastScanAt` 非空 | 任务 JSON + 库 JSON |
| **AC-L7** | 资产数 390 | `stats.assetCount=390`、`imageCount=390`、`videoCount=0` | stats JSON |
| **AC-L8** | 格式兼容 | 中文名抽样 ≥5 个可查；无因扩展名遗漏 | 资产列表 + 缩略图 |
| **AC-L9** | 默认相册内容一致 | 相册资产数 = 390，`libraryId` 全为目标库 | 相册资产 JSON |
| **AC-L10** | 重启恢复 | 连续重启 2 次，每次 ≤5 min 后五层实体存在且资产 390 | 重启台账 + 接口 JSON |
| **AC-L11** | 幂等 | 初始化 ≥3 次，实体各 1；同时刻扫描任务 ≤1 | 计数快照 |
| **AC-L12** | 目录校验负向 | 不存在/文件/不可读/`web/**` → 拒绝且零实体 | 接口响应 + 计数 |
| **AC-L13** | 路径边界 | 仓库外绝对路径可用；相对歧义被拒绝 | 两种 cwd 执行结果 |
| **AC-L14** | 脱敏 | 新增日志/报告/manifest 零命中用户目录；别名存在 | 正则扫描 |
| **AC-L15** | 只读无副作用 | 目录文件数/哈希集合不变，无新增临时文件 | 目录清单 |
| **AC-L16** | 权限 | VIEWER/EDITOR 管理后端 → 403 `CA-COM-004` | 三角色响应 |
| **AC-L17** | 演示库隔离 | `家庭相册` 资产数不变 | 前后 JSON |
| **AC-L18** | 失败降级可恢复 | 不可用目录 → 后端 OFFLINE/库 0/扫描 ERROR；恢复后 390 | 两阶段 JSON + 截图 |

### 10.2 文档生命周期（AC-D）

| AC | 内容 | 判据 | 证据形态 |
| --- | --- | --- | --- |
| **AC-D1** | 唯一现行索引 | `docs/README.md` 覆盖 13 类入口 | 文件 + 索引表 |
| **AC-D2** | 13 类落点齐全 | 每类文件存在且 ≥5 个实质小节 | 文件清单 |
| **AC-D3** | 元数据完整 | 缺字段数 = 0 | 扫描输出 |
| **AC-D4** | 模板可用 | 通用模板存在且新文档结构一致 | 模板 + 样例 |
| **AC-D5** | 链接零死链 | broken=0，退出码 0 | 脚本输出 |
| **AC-D6** | 测试数统一 | 现行文档测试数一致；历史文档标注 | 关键行摘录 |
| **AC-D7** | 热重载口径统一 | 现行文档不再写"安装后必须重启" | 关键词扫描 |
| **AC-D8** | H2/持久化口径统一 | 写明 dev 内存、恢复方式、重扫限制、prod file | 关键段落 |
| **AC-D9** | 路径/启动口径统一 | 瓦片 `data/maps`、Maven `D:\maven\repo` 生效入口、模型 `data/models/face`、`run-dev.ps1` | 关键词扫描 |
| **AC-D10** | API 可追溯 | openapi 快照可再生成且索引一致；`doc/11` 标历史 | 生成 diff |
| **AC-D11** | 数据模型可追溯 | 每表对应迁移 V1~V5 | 对照表 |
| **AC-D12** | 六类专项齐备 | 用户手册/安全/备份恢复/排障/开发规范/发布说明 | 文件清单 |
| **AC-D13** | 变更日志 | 本次三条主线均有条目，与发布说明互链 | `CHANGELOG.md` |
| **AC-D14** | 证据互链 | 文档 ↔ 报告 ↔ manifest 双向可达 | 链接校验 |

### 10.3 最终版截图（AC-SH）

| AC | 内容 | 判据 | 证据形态 |
| --- | --- | --- | --- |
| **AC-SH1** | 矩阵完整 | ≥44 项，ID 集合一致 | manifest + 目录 |
| **AC-SH2** | 路由覆盖 | 非 404 路由缺失数 = 0；设置 6 tab 全覆盖 | 路由比对输出 |
| **AC-SH3** | 入口覆盖 | 上传/挂载/分享/重装/校验/重载入口均有图 | 截图 |
| **AC-SH4** | 正常态 | 时间轴/库/相册显示 390 资产 | 截图 + stats |
| **AC-SH5** | 降级/缺失态 | F39/F40 各 1 张，且原因明确 | 截图 + JSON |
| **AC-SH6** | 空态 | F41（或 F16/F17）1 张，非错误页 | 截图 |
| **AC-SH7** | 角色证据 | OWNER/VIEWER/匿名各 ≥1 | 截图 + 403 响应 |
| **AC-SH8** | 脱敏 | PNG/JSON/MD 零命中口令/token/绝对路径 | 正则扫描 |
| **AC-SH9** | 页面完成态 | 无 loading/骨架屏/空白页；字节 >20 KB | 人工复核 + 哈希 |
| **AC-SH10** | 服务保护 | 5173 PID 前后一致；8080 重启有台账并恢复 | 台账 + 三接口 |
| **AC-SH11** | 可重跑幂等 | 连跑 2 次文件不翻倍、ID 唯一 | 目录清单 |
| **AC-SH12** | 报告归档 | `REPORT.md` + 索引链接 | 报告 + 链接校验 |

### 10.4 不回归（AC-R）

| AC | 内容 | 判据 | 证据形态 |
| --- | --- | --- | --- |
| **AC-R1** | V1~V48 不回归 | 必测项复跑通过或引用未变证据 | 验证记录 |
| **AC-R2** | 后端测试 | `mvnw test` 通过，测试数不减少 | surefire 摘要 |
| **AC-R3** | 前端构建 | `npm --prefix web run build`（含 vue-tsc）通过 | 构建日志 |
| **AC-R4** | 发布物门禁 | `build-single-jar.ps1` 通过（geo/字体 11/11） | 门禁输出 |
| **AC-R5** | 文件卫生 | 不写 `data/models/face`、`data/maps`、`web/public/fonts`；无二进制入库 | `git status` + 目录哈希 |
| **AC-R6** | 零新增运行时依赖 | 无 `pom.xml`/`package.json` 依赖变化 | diff |
| **AC-R7** | 契约零变更 | 本次不新增业务端点；既有响应字段不变 | openapi diff |
| **AC-R8** | 服务纪律 | 5173 未重启；8080 每次重启 5 步留痕 | 台账 |

### 10.5 建议验证编号映射（V49~V75）

| V | 对应 AC | 主题 |
| --- | --- | --- |
| V49 | AC-L1~L5 | 实体建立与关系 |
| V50 | AC-L6~L8 | 扫描完成与 390 |
| V51 | AC-L9 | 默认相册内容 |
| V52 | AC-L10 | 重启恢复 1 |
| V53 | AC-L10~L11 | 重启恢复 2 + 幂等 |
| V54 | AC-L12~L13 | 路径校验负向 |
| V55 | AC-L18 | 失败降级与恢复 |
| V56 | AC-L15~L16 | 只读与权限 |
| V57 | AC-L14 | 脱敏扫描 |
| V58 | AC-D1~D5 | 索引/元数据/链接 |
| V59 | AC-D6~D9 | 口径一致性 |
| V60 | AC-D10 | API 快照 |
| V61 | AC-D11~D12 | 数据模型/六类专项 |
| V62 | AC-D13~D14 | 变更日志/互链 |
| V63 | AC-SH1~SH3 | 矩阵/路由/入口覆盖 |
| V64 | AC-SH4 | 正常态 390 |
| V65 | AC-SH5~SH6 | 降级/缺失/空态 |
| V66 | AC-SH7 | 角色与分享 |
| V67 | AC-SH8~SH9 | 证据脱敏/完成态 |
| V68 | AC-SH10 | 服务保护台账 |
| V69 | AC-SH11~SH12 | 重跑/报告归档 |
| V70 | AC-R2~R3 | 后端/前端构建测试 |
| V71 | AC-R4~R6 | 发布物/依赖/卫生 |
| V72 | AC-R1 | 既有 V 抽样回归 |
| V73 | AC-R7 | 契约 diff |
| V74 | AC-L17 | 演示库隔离 |
| V75 | 全部 | 最终总检 |

---

## 11. 依赖

| 依赖 | 说明 | 风险级别 |
| --- | --- | --- |
| 既有实体与接口 | 存储后端/库/相册/扫描/任务契约已可用（E1~E7） | 低 |
| F-FACE-02 已交付 | 组件面板与热重载（V39~V48）是 F29/F33/F43/F44 的前提 | 低 |
| F-MAP-01 已交付 | 地图包与降级提示（V6/V7/V18）是 F13/F40 的前提 | 低 |
| 目标目录可读 | 390 个 jpg 存在（§3.5） | 中（用户目录可能变化） |
| 浏览器与 CDP | 本机 Edge/Chrome | 中（无头 WebGL 差异） |
| springdoc | `/v3/api-docs` 可用（E19） | 低 |
| 演示账号 | README 已公开；仅用于开发/验收 | 低 |
| dev H2 内存 + Flyway | 重启清空（E10）；需要幂等恢复 | 高（核心约束） |
| 5173/8080 现状 | 服务须保持可用；重启有纪律 | 高 |

---

## 12. 风险

| 编号 | 风险 | 影响 | 缓解 |
| --- | --- | --- | --- |
| R-1 | dev 内存库导致"配置不持久" | 重启后验收失败 | 默认幂等启动恢复；AC-L10/L11 强制；方案 B 仅文档登记 |
| R-2 | 启动恢复拖慢启动或重复扫描 | 启动变慢/任务堆积 | 资产数阈值跳过扫描；扫描互斥；AC-L11 |
| R-3 | 个人绝对路径进入仓库/证据 | 隐私泄露 | 环境变量注入 + 别名 + AC-L14/SH8 |
| R-4 | 390 张缩略图首次生成压力 | 首屏慢/CPU 高 | 按需生成；验收只要求资产数达标；分批查看 |
| R-5 | 截图依赖数据与文案 | 自动化脆弱 | 稳定选择器 + `data-dependent` 记录 + 不伪造 |
| R-6 | 负向态构造影响 8080 | 服务中断 | 用 `app.ai.face.enabled=false` 而非破坏模型；台账 + 恢复 |
| R-7 | 文档范围蔓延 | 工期/质量下降 | 冻结 doc/；13 类最小大纲；只链接不复制 |
| R-8 | 双文档目录继续冲突 | 读者误用旧口径 | `doc/README` banner + 现行索引 + 关键词校验 |
| R-9 | 路径脱敏与既有 UI 冲突 | 误改产品契约 | 明确范围：证据/日志/摘要；管理员页照旧 |
| R-10 | 目标目录被用户移动/删除 | 恢复失败 | 降级 AC-L18；重新初始化可恢复 |
| R-11 | 截图临时分享未清理 | 数据残留/安全风险 | 优先 env token；否则创建-截图-删除并记录 |
| R-12 | 测试数/接口数再次漂移 | 文档失真 | 单一来源 + openapi 快照 + 发布门禁 |

---

## 13. 开放问题与默认建议（逐项）

| 编号 | 问题 | 选项 | 默认建议 | 理由 |
| --- | --- | --- | --- | --- |
| **Q1** | 配置持久化方式 | A 启动期幂等初始化 + 手动脚本；B dev 切 H2 file；C 仅 UI 手工 | **A** | 不改既有 dev 基线；B 会影响 Flyway 种子/V1~V48，需单独立项；C 不满足重启验收 |
| **Q2** | "默认相册"定义 | A 手动相册 + 批量加入当前 390；B 每库智能相册（空规则=全量）；C 复用种子"2026 春节" | **B** | 代码已支持空规则全量（E7）；自动包含后续资产；无 500 条批量上限；C 语义错误 |
| **Q3** | 是否新建独立媒体库 | A 新建 `本地下载图库`；B 挂到 `家庭相册` | **A** | 隔离演示库 24 张；计数/验收清晰；避免改动既有库（AC-L17） |
| **Q4** | 文档范围边界 | A 13 类最小大纲 + 索引/校验，`doc/` 冻结；B 全量重写 01~16 | **A** | 成本可控；历史基线保留可追溯；避免制造新矛盾 |
| **Q5** | 截图矩阵粒度 | A 路由 + 设置 tab + 关键弹窗 + 状态（44 项）；B 每个按钮/弹窗都截 | **A** | 覆盖"所有功能"且可维护；B 成本高且易碎 |
| **Q6** | 是否允许修改种子数据 | A 新增启动初始化能力（不改 Flyway 种子）；B 修改 `V2__seed.sql` | **A** | 不改基线/V1~V48；路径不应写进 SQL；幂等更可控 |
| **Q7** | 路径脱敏范围 | A 仅证据/日志/新增摘要；管理员设置页保留真实路径；B 全系统掩码 | **A** | 全系统掩码会改既有 UI/DTO 契约，风险高；Q7=A 与 AC-L14 一致 |
| **Q8** | 是否允许 8080 重启构造降级态 | A 允许（`app.ai.face.enabled=false`，台账+恢复）；B 不构造，复用 v3 证据 | **A** | 最终版证据需时效；用配置关闭比破坏模型安全 |
| **Q9** | 截图账号 | A 复用演示 admin/family；B 新建专用只读账号 | **A** | README 已公开演示账号；免创建/清理；仍从环境变量读取 |
| **Q10** | 是否全量复跑 V1~V48 | A 只复跑必测项 + 引用 v3 证据；B 全量 48 项 | **A** | 风险面小；B 成本高且部分项不可构造（V32 等） |

---

## 14. 待用户确认清单

1. **Q1=A**：接受"启动期幂等恢复"，不改 dev H2 内存基线（重启后自动重扫至 390）。
2. **Q2=B**：接受"默认相册 = 每库智能相册（空规则）"。
3. **Q3=A**：接受新建独立媒体库 `本地下载图库`，不混入家庭相册。
4. **Q4=A**：接受 `doc/` 冻结为历史基线、`docs/` 作为唯一现行入口。
5. **Q5=A**：接受 44 项截图矩阵粒度（路由 + tab + 关键弹窗 + 关键状态）。
6. **Q6=A**：接受新增启动初始化能力，不改 Flyway 种子 SQL。
7. **Q7=A**：接受"证据/日志脱敏，管理员页保留真实路径"。
8. **Q8=A**：接受为降级态截图重启 8080（关闭人脸开关），并按台账恢复。
9. **Q9=A**：接受复用演示账号（凭据仅从环境变量读取）。
10. **Q10=A**：接受抽样复跑 V1~V48，其余引用既有证据并标注"未变"。

---

> **本阶段结束语**：本文件只定义需求与验收，不包含实现方案；`design.md` 与 `tasks.md` 由后续阶段按本文件生成。