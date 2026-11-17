---
feature_ids: [F-MAP-01]
topics: [map, pmtiles, config, release]
doc_kind: tasks
created: 2026-11-17
spec: ./spec.md
design: ./design.md
---

# F-MAP-01 编码任务清单：地图地名标注缺失修复

> 唯一设计依据：`docs/features/map-place-labels/design.md`（18 项改动清单、V1–V10、R1–R8、Q1–Q6）
> 需求依据：`docs/features/map-place-labels/spec.md`（AC-1 – AC-6）
>
> 本文档只做任务规划，**不包含任何代码实现**。执行者按 P0→P5 顺序推进，每个阶段末尾有检查点。

## 0. 标记与复杂度约定

| 标记 | 含义 |
| --- | --- |
| **必改** | 直接决定某个 AC 成立，不可省略 |
| **建议** | 提升可观测性/一致性，可延后但不建议省略 |
| **可选** | 依赖开放问题决策，默认按 design.md 建议值规划 |

复杂度：`XS` ≤0.5h，`S` 0.5–1.5h，`M` 1.5–3h，`L` 3–6h（含自测，不含阶段验收）。

## 1. 实施前现状核对（关键，勿跳过）

本次规划对工作区做了只读核对，发现 **1 处与 design.md 记录不一致**，会直接影响 V1 的判据有效性：

| 项 | design.md 记录 | 实测现状 | 影响 |
| --- | --- | --- | --- |
| `<repo>/data/maps` | 不存在（因 1 的触发条件） | **存在 `china.pmtiles`，64,937,232 B，mtime 2026-11-17 00:02** | 未改配置时默认值 `./data/maps` 也可能命中包，AC-1 会"假通过"；故 V1 必须以**启动日志中的绝对路径**为判据，而非仅看接口非空 |
| `web/src/views/map/MapView.vue` | 待改（#15） | **已有未提交改动**：symbol 标注层 + `labelsOnly/zh-Hans` + `glyphs` + `localIdeographFontFamily` + `__map` 调试句柄（`git diff` 24 增 4 删） | P4 只需在此基础叠加三态与文案，**不要重写渲染段** |
| `web/src/api/modules/geo.ts` | 待改（#14） | `packs()` 已 `silent: true` 且不 catch | P4-2 为核对项，预计零改动 |
| `web/public/fonts/` | 未跟踪 | 未跟踪（8 个分片，736KB），`.gitignore` 未忽略 | P2-1 直接 `git add` 即可 |
| `server/src/main/resources/static/` | — | 已被 `.gitignore` 第 3 行忽略（构建产物，符合预期） | 构建脚本清空/重建该目录合法 |

> 备注：`data/` 与 `server/data/` 均被 `.gitignore` 第 18-19 行忽略，65MB 包不入库（与 Q4=A、R4 一致）。

---

## P0 配置修复（AC-1、AC-6）

**阶段目标**：让开发/生产/桌面三条路径的扫描目录都"显式可预期"，消除"后端扫描目录 ≠ 包落盘目录"。**不改任何工作目录（cwd）**，`cache-dir`/`upload-dir`/`backup-dir`/日志/H2 相对基准一律不动（design 拒绝候补 2 的理由）。

- [ ] **P0-1 【必改｜Q1 派生｜待用户确认】清理重复瓦片包副本，确认单一读取源**（复杂度 S）
  - 目标：确认 `data/maps/china.pmtiles`（11-17 00:02，64,937,232 B）是临时规避动作产生的重复副本；按 Q1 默认方案 A（不扫描多目录）决定保留还是删除，避免两套目录长期并存导致"读到哪个包不可解释"。
  - 涉及文件：`data/maps/china.pmtiles`（仅保留 `server/data/maps/china.pmtiles` 为开发态唯一源）；若用户选择保留，则在 tasks 中记录为"环境残留，不进版本控制"。
  - 验收：AC-1、AC-6
  - 验证：V1（启动日志绝对路径必须是 `<repo>\server\data\maps`，且 `packs=1`）、V8
  - 说明：**默认按删除规划**；删除前需用户确认（65MB 文件，且不计入 git）。若不删，V1 判据仍以日志路径为准，任务不算失败。

- [ ] **P0-2 【必改】在 `application.yml` 声明 `app.map` 配置段**（复杂度 XS）
  - 目标：在 `app` 段（`cache-dir` 之前）新增 `map.offline: true` 与 `map.pack-dir: ${MAP_PACK_DIR:${APP_DATA_DIR:./data}/maps}`，并用注释写明"相对路径按进程工作目录解析；生产由 `APP_DATA_DIR` 决定；运维可用 `MAP_PACK_DIR` 覆盖"。
  - 涉及文件：`server/src/main/resources/application.yml`（`app:` 段，现第 63-129 行）
  - 验收：AC-1、AC-6
  - 验证：V1、V8
  - 说明：默认值语义与 `@Value("${app.map.pack-dir:./data/maps}")` 保持一致（未设变量时仍为 `./data/maps`），不破坏既有部署（R1）。

- [ ] **P0-3 【必改】在 `application-dev.yml` 覆盖开发态包目录**（复杂度 XS）
  - 目标：`app.map.pack-dir: ${MAP_PACK_DIR:./server/data/maps}`，并注释"dev cwd = 仓库根（`run-dev.ps1` / `dev-desktop.ps1` 均 `Set-Location $root`）"。
  - 涉及文件：`server/src/main/resources/application-dev.yml`（现仅 8 行，追加在 `app:` 段内）
  - 验收：AC-1
  - 验证：V1（日志 `map.pack-dir=<repo>\server\data\maps packs=1`）
  - 说明：这是 AC-1 的最小成立条件；风险 R2（从其它目录手工启动）由 P3-3 探针 + `MAP_PACK_DIR` 兜底。

- [ ] **P0-4 【必改｜Q5 默认 A｜待用户确认】在 `application-desktop.yml` 显式声明包目录**（复杂度 XS）
  - 目标：`app.map.pack-dir: ${MAP_PACK_DIR:${APP_DATA_DIR:./data}/maps}`，解除对 sidecar cwd 的隐式依赖；按 Q5 默认 A（桌面端不预置 65MB 包，走 AC-5 降级）。
  - 涉及文件：`server/src/main/resources/application-desktop.yml`（`app:` 段，现第 20-32 行）
  - 验收：AC-1、AC-6、AC-5（桌面无包降级不崩）
  - 验证：V5（jar 校验）、V6（空目录降级）、V8
  - 说明：若用户改选 Q5=B（单独提供资源包下载），本任务仅需把注释改为"可选资源包解压到该目录"，配置值不变。

- [ ] **P0-5 【建议】核对 `application-prod.yml` 不需要重复声明**（复杂度 XS）
  - 目标：确认 prod profile 的 `app.cache-dir` 等已用 `${APP_DATA_DIR:./data}`，`map.pack-dir` 从 `application.yml` 继承即得 `${APP_DATA_DIR}/maps`，**不新增重复键**，并在阶段检查点记录该结论（防止实现者擅自加第四处定义）。
  - 涉及文件：`server/src/main/resources/application-prod.yml`（只读核对，预期零改动）
  - 验收：AC-6
  - 验证：V8（五处表述一致）
  - 说明：design #1–#3 仅列 3 个 yml，本条是"确认不越界"的守卫项。

- [ ] **P0-6 【建议】补全 `MapPackService.list()` 扫描失败日志**（复杂度 XS）
  - 目标：把 `log.warn("map packs scan failed: {}", e.getMessage())`（现第 71 行）改为带目录与异常类型：`log.warn("map.packs scan failed dir={}", dir, e)`；**方法签名、返回值、异常吞噬语义零变更**。
  - 涉及文件：`server/src/main/java/com/cloudalbum/geo/service/MapPackService.java`（仅 1 行）
  - 验收：AC-1（可观测性），不改变 AC 契约
  - 验证：V1、V9（`mvnw test` 基线 51/51 不回归）
  - 说明：不新增钩子、不做多目录扫描（Q1=A）。

**阶段检查点 CP-P0**
- [ ] **CP-P0 检查点**：① `server\mvnw.cmd -f server/pom.xml -q -DskipTests compile` 通过；② `scripts/run-dev.ps1` 启动后 `GET /api/v1/map/packs` 返回 `data[0].name=china`、`tileType=1`、`minZoom=0`、`maxZoom=8`、`installed=true`（V1）；③ 启动日志出现 `map.pack-dir=<repo>\server\data\maps packs=1`（P3 未完成前，用临时 `@Value` 生效路径或 `/api` 响应 `path` 字段印证）；④ 记录 P0-5 结论。

---

## P1 发布产物校验（AC-4）

**阶段目标**：把"jar 必须含 geo 模块 + 前端产物 + 字形"从口头约定变成构建门禁。本阶段只交付**脚本与接入**；"校验通过"的正式判据在 P2 重建产物后成立（CP-P1 对旧 jar 预期**失败**，这是门禁有效的证明）。

- [ ] **P1-1 【必改｜Q2 默认 A：阻断构建】新增 `scripts/check-release-artifact.ps1`**（复杂度 M）
  - 目标：用 `[System.IO.Compression.ZipFile]` 只读打开 jar，断言 5 个必检条目全部存在：`BOOT-INF/classes/com/cloudalbum/geo/api/GeoController.class`、`.../geo/service/MapPackService.class`、`BOOT-INF/classes/static/index.html`、`BOOT-INF/classes/static/geo/china.json`、`BOOT-INF/classes/static/fonts/Noto Sans Regular/0-255.pbf`；任一缺失打印"缺少发布条目：<条目>"并 `exit 1`；全部存在打印通过信息。参数 `-Jar` 默认 `server/target/cloudalbum-server-0.1.0.jar`，支持绝对路径；jar 不存在时给明确错误（`exit 2`，与"缺条目"区分）。
  - 涉及文件：`scripts/check-release-artifact.ps1`（新增）
  - 验收：AC-4、AC-3（字体断言）、AC-2（静态资源断言）
  - 验证：V5
  - 说明：**必须在脚本内判定字体分片"至少 1 个且非空"**，与 P2-1 共用同一判定，不再单列任务（同文件改动合并，避免来回）。jar 内 `.pmtiles` 不作为必检项（Q4=A：65MB 包不分发）。

- [ ] **P1-2 【必改】`build-single-jar.ps1` 改为 clean 构建并接入门禁**（复杂度 S）
  - 目标：`-DskipTests package` → `-DskipTests clean package`；保留现有"清空 static → 复制 `web/dist/*`"逻辑；`package` 成功后调用 `check-release-artifact.ps1`，非 0 退出码时 `throw "发布物校验失败：jar 缺少 geo 模块或前端/字形资源"`。
  - 涉及文件：`scripts/build-single-jar.ps1`（现 18 行）
  - 验收：AC-4
  - 验证：V5
  - 说明：R5——门禁会阻断历史不合规产物属预期；是否提供 `-SkipArtifactCheck` 见 P1-4（默认不实现）。

- [ ] **P1-3 【必改】`build-sidecar.ps1` 同步 clean 构建与门禁**（复杂度 S）
  - 目标：`[1/4]` 步骤的 `-q -DskipTests package` → `-q -DskipTests clean package`；在**复制 jar 到 `desktop/src-tauri/resources` 之前**调用 `check-release-artifact.ps1`（先校验后复制，避免把坏产物带进安装包）；失败即 throw 并终止。
  - 涉及文件：`scripts/build-sidecar.ps1`（现第 19-35 行）
  - 验收：AC-4
  - 验证：V5
  - 说明：sidecar 与单 jar 共用同一产物（design #12）。

- [ ] **P1-4 【可选｜Q2 备选 B｜待用户确认】门禁逃生开关 `-SkipArtifactCheck`**（复杂度 XS）
  - 目标：若用户确认需要调试逃生口，在两个构建脚本与校验脚本间传递 `-SkipArtifactCheck`，触发时打印醒目的"已跳过发布物校验"黄色告警。
  - 涉及文件：`scripts/check-release-artifact.ps1`、`scripts/build-single-jar.ps1`、`scripts/build-sidecar.ps1`
  - 验收：无 AC 直接对应（运维可用性，对应 R5）
  - 验证：V5（带开关时命令仍可完成，且日志有告警）
  - 说明：**默认不实现**（Q2 建议 A 为阻断）；需求未明确前不写死逃生口。

**阶段检查点 CP-P1**
- [ ] **CP-P1 检查点**：对**当前未重建的旧 jar** 执行 `pwsh scripts/check-release-artifact.ps1`，预期 `exit 1` 且缺失清单包含 `static/fonts/Noto Sans Regular/0-255.pbf`、`static/geo/china.json`——**失败即通过**（证明门禁有效）；脚本退出码与错误信息分类（缺条目 vs jar 不存在）符合 P1-1 定义。正式通过判据移至 CP-P2。

---

## P2 字体/静态资源（AC-3）

**阶段目标**：让 "glyph 请求 404 → symbol 层静默不显示" 这条因 3 在产物层面可复现、可校验、可阻断。

- [ ] **P2-1 【必改｜Q3 默认 C：入库 + 校验｜待用户确认】将字形分片纳入版本控制**（复杂度 S）
  - 目标：确认 `web/public/fonts/Noto Sans Regular/` 下 8 个分片（`0-255`、`256-511`、`512-767`、`768-1023`、`1024-1279`、`1280-1535`、`8192-8447`、`8448-8703`，共 736KB）全部 `git add`，并核查 `.gitignore` 未对其生效（当前为 `??` 未跟踪，非忽略）。
  - 涉及文件：`web/public/fonts/Noto Sans Regular/*.pbf`（新增入版本控制）
  - 验收：AC-3
  - 验证：V3（`/fonts/Noto Sans Regular/*.pbf` 全 200 或 0 请求且 Console 无 glyph 错误）、V5（jar 内 `0-255.pbf` 存在）
  - 说明：分片仅覆盖 U+0000–U+35FF，CJK 由 `localIdeographFontFamily` 浏览器本地渲染（design 1.1.2）；干净克隆后必须仍有字体，否则 R3 复发。

- [ ] **P2-2 【可选｜Q3 备选 A/B｜待用户确认】新增 `scripts/fetch-map-glyphs.ps1` 与 `.sh`**（复杂度 M）
  - 目标：幂等补齐缺失分片到 `web/public/fonts/Noto Sans Regular`（跳过已存在、失败可重试、结束打印分片数与总字节）；上游 URL 在实施时以 Protomaps 官方 glyphs 源实际路径确认，**不得硬编码未验证地址**。
  - 涉及文件：`scripts/fetch-map-glyphs.ps1`（新增）、`scripts/fetch-map-glyphs.sh`（新增）
  - 验收：AC-3
  - 验证：V3
  - 说明：**若 Q3 选 A（仅入库）则本任务取消**；选 C 时保留，用于补全/升级分片。design 2.4 D 的 URL 片段仅为示意。

- [ ] **P2-3 【必改】重建前端产物并核对字体与 `china.json` 落位**（复杂度 S）
  - 目标：执行 `npm --prefix web run build`，确认 `web/dist/fonts/Noto Sans Regular/0-255.pbf` 与 `web/dist/geo/china.json` 均存在（`public/` 目录透传）；不得手工拷贝绕过构建。
  - 涉及文件：`web/dist/**`（构建产物，不入库）、`web/public/fonts/**`、`web/public/geo/china.json`
  - 验收：AC-2、AC-3
  - 验证：V3、V5（后续 `build-single-jar.ps1` 复制 `web/dist/*` 后 jar 内可见）
  - 说明：这是"代码已修、产物仍旧"（因 3）的唯一根治动作，必须先于 CP-P2 的 jar 校验。

- [ ] **P2-4 【必改｜Q4 默认 A：核对】确认 65MB 包不进入发布物**（复杂度 XS）
  - 目标：核对 `server/data/maps/` 与 `data/maps/` 均被 `.gitignore` 忽略、`china.pmtiles` 不在 `web/dist`、不在 jar 必检清单内；在发布校验脚本中**不**要求 jar 含 `.pmtiles`。
  - 涉及文件：`.gitignore`（只读核对）、`scripts/check-release-artifact.ps1`（必检清单）
  - 验收：AC-4（不因缺包阻断）、AC-5（无包可降级）
  - 验证：V5、V6
  - 说明：Q4 选 B（可选资源包）时，本任务追加"发行物清单文档登记"，但不改校验脚本。

**阶段检查点 CP-P2**
- [ ] **CP-P2 检查点**：① `npm --prefix web test` 通过（V9 前半）；② `npm --prefix web run build` 成功且 `web/dist/fonts`、`web/dist/geo` 非空（P2-3）；③ 执行 `scripts/build-single-jar.ps1`，`check-release-artifact.ps1` **exit 0**，`unzip -l` 可见 `com/cloudalbum/geo/**`、`static/fonts/**`、`static/geo/china.json`（V5）；④ `unzip -l` 中 `static/assets/index-*.js` 哈希与最新 `web/dist/assets/index-*.js` 一致。

---

## P3 启动自检（AC-1 可观测性、AC-5 提示依据、AC-6 脚本侧）

**阶段目标**：让"读的是哪个目录、有几个包、header 是否可解析"在启动日志里一眼可见；让启动/下载/安装脚本与运行期读取路径同源。自检**只读 + 只记日志，不阻塞启动**。

- [ ] **P3-1 【必改】新增 `MapPackStartupReporter`**（复杂度 M）
  - 目标：新增 `@Slf4j @Component`，`@EventListener(ApplicationReadyEvent.class)`；调用 `mapPackService.dir()` 与 `list()`；输出 `map.pack-dir={} exists={} packs={}` 一行 INFO；逐包输出 `map.pack name={} tileType={} z={}-{} installed={} size={}`；`packs` 为空时输出 1 条 WARN，文案含脚本名（`scripts/fetch-china-pmtiles.ps1`）与"降级为内置中国国界底图（无地名）"。类上标注 `@ConditionalOnProperty(name="app.map.offline", havingValue="true", matchIfMissing=true)`。
  - 涉及文件：`server/src/main/java/com/cloudalbum/geo/service/MapPackStartupReporter.java`（新增）
  - 验收：AC-1、AC-5、AC-6
  - 验证：V1（日志字段与值）、V6（空目录仅 1 条 WARN）
  - 说明：**不得**捕获异常后 `throw`（目录缺失不得导致启动失败）；不缓存 `list()` 结果；不改 `MapPackService` 契约。日志字段名固定，供 CP-P3 用 `grep` 校验。

- [ ] **P3-2 【建议】为自检补充单元测试**（复杂度 S）
  - 目标：覆盖两个分支：① 空目录 → 不抛异常且走 WARN 分支；② 1 个可解析包 → INFO 分支被调用（用 mock 的 `MapPackService` 或临时目录内构造最小 PMTiles 头）。若项目测试栈不支持 mock（确认 `spring-boot-starter-test` 是否已含 Mockito），则退化为"临时目录 + 真实 `MapPackService`"实现，不新增依赖。
  - 涉及文件：`server/src/test/java/com/cloudalbum/geo/service/MapPackStartupReporterTest.java`（新增）
  - 验收：AC-1（回归保护）
  - 验证：V9（后端全量 51/51 + 新增用例通过）
  - 说明：不引入新测试框架依赖；用例需可离线运行（不依赖 65MB 包）。

- [ ] **P3-3 【建议】`run-dev.ps1` 增加瓦片包目录只读探针**（复杂度 S）
  - 目标：在后端 `Start-Process` **之前**打印 `瓦片包目录: <绝对路径>（识别 N 个）`（`MAP_PACK_DIR` 优先，否则 `<root>/server/data/maps`），`N=0` 时 `Write-Warning` 并提示 `scripts/fetch-china-pmtiles.ps1`；**禁止 `Set-Location` 到 `server`**（保留 `Set-Location $root`），确保 `cache/upload/backup/log/H2` 相对基准不变（R2）。
  - 涉及文件：`scripts/run-dev.ps1`（现第 1-34 行）
  - 验收：AC-1、AC-6
  - 验证：V1（探针输出与启动日志绝对路径一致）、V8
  - 说明：探针函数建议抽到 `scripts/lib/map-pack-probe.ps1`（`Get-MapPackSummary -Root -PackDir`），供 P3-4 复用；若不想新增目录，可内联 6 行并保证两脚本逻辑一致。

- [ ] **P3-4 【建议】`dev-desktop.ps1` 复用同一探针**（复杂度 S）
  - 目标：在 `[启动后端]` 分支前调用 P3-3 的探针函数，输出同样格式；`-SkipServer` 时也输出一行（便于仅前端调试时确认包目录）。
  - 涉及文件：`scripts/dev-desktop.ps1`（现第 24-31 行）、`scripts/lib/map-pack-probe.ps1`（若 P3-3 抽取）
  - 验收：AC-6
  - 验证：V8
  - 说明：两脚本必须用**同一个**路径解析优先级（`MAP_PACK_DIR` > `server/data/maps`），不得各自硬编码。

- [ ] **P3-5 【建议】`fetch-china-pmtiles.ps1/.sh` 结束打印写入路径与运行期路径比对**（复杂度 XS）
  - 目标：脚本结束后输出 `已写入: <绝对路径>`，并与开发态运行期读取路径 `<root>/server/data/maps/china.pmtiles` 比较，不一致时告警"请确认 `MAP_PACK_DIR`"；默认 `Out` 保持 `server/data/maps/china.pmtiles`（两脚本同值）。
  - 涉及文件：`scripts/fetch-china-pmtiles.ps1`（末尾追加 3 行）、`scripts/fetch-china-pmtiles.sh`（末尾追加 3 行）
  - 验收：AC-6
  - 验证：V8
  - 说明：两个脚本改动**必须成对**，否则 V8 会当场发现不一致（这是本任务的验收手段）。

- [ ] **P3-6 【建议】`install-map-pack.ps1/.sh` 结束做目录一致性告警**（复杂度 XS）
  - 目标：默认 `PackDir` 保持 `server/data/maps`；结束后解析目标绝对路径，与运行期目录不一致时 `Write-Warning`/`echo WARN`；`.sh` 需处理 `$PACK_DIR` 为相对路径（拼 `$ROOT`）后的 `realpath` 归一。
  - 涉及文件：`scripts/install-map-pack.ps1`（`Write-Host "installed $target"` 之后）、`scripts/install-map-pack.sh`（末尾 `echo "sha256=$HASH"` 之后）
  - 验收：AC-6
  - 验证：V8
  - 说明：不改名称校验、SHA-256 校验、manifest 写入逻辑（避免把安全兜底改坏）。

**阶段检查点 CP-P3**
- [ ] **CP-P3 检查点**：① `server\mvnw.cmd -f server/pom.xml test` 全绿（V9 后半，基线 51/51 + P3-2 新增）；② dev 启动后 `grep "map.pack-dir=" server.log 或控制台` 得到唯一一行且路径为 `<repo>\server\data\maps`、`packs=1`；③ 以 `MAP_PACK_DIR=<临时空目录>` 启动，日志恰好 1 条 `map.pack` WARN 且进程正常就绪（V6 后端侧）；④ `run-dev.ps1` 探针输出与 ② 的绝对路径完全一致。

---

## P4 前端三态提示（AC-5、AC-2 保持）

**阶段目标**：把"404 / 网络错误 / 空列表"三种塌陷为 `[]` 的语义拆开，页面能区分"没装包"与"后端缺模块"；**不新增在线依赖，不新增 toast**。渲染层（symbol 标注 + glyphs）已在工作区存在，本阶段只叠加状态与文案。

- [ ] **P4-1 【必改】`MapView.vue` 三态提示 + 文案去字面路径 + 提示唯一性**（复杂度 M，单文件一次改完）
  - 目标：
    1. 新增 `const packsError = ref<'none' | 'api' | 'empty'>('none')`；`loadPacks()` 改为 `try/catch`：成功且非空 → `none`；成功且空 → `empty`；抛错 → `api`。
    2. 模板：`!activePack && packsError === 'empty'` 显示 info 条 `未检测到瓦片包（目录：…）` + "地名不可用，安装后自动切换"；`packsError === 'api'` 显示 warning 条 `地图服务不可用（请确认后端版本包含 geo 模块）`；`activePack` 存在时保留现有 success 条 `底图：${name}（z…-…）`。复用现有 `.offline-hint` 样式与位置，**同一时刻最多 1 条地图状态条**（`emptyHint` 属"无 GPS 资产"，与状态条互斥判断需显式处理），`toast` 计数必须为 0（`geoApi.packs()` 已 `silent: true`）。
    3. 文案去字面值：副标题（第 368 行）`默认加载本地 PMTiles 瓦片包（data/maps）` → `默认加载本地 PMTiles 瓦片包`；抽屉（第 509 行）`拷贝到 <code>data/maps/</code>` → `拷贝到本地瓦片包目录（见部署手册 §5.1）`。
  - 涉及文件：`web/src/views/map/MapView.vue`（`loadPacks` 第 77-79 行、模板第 394-417 行、副标题第 368 行、抽屉第 509 行）
  - 验收：AC-5、AC-2（有包时成功条与地名保持）、AC-6（文案不再写死目录）
  - 验证：V6（空目录：1 条信息条、0 toast、内置底图仍在）、V7（接口 404：警告条，与 empty 可区分）、V2（有包：success 条 + 地名）、V3（Console 无 glyph 错误）
  - 说明：**不要动**已存在的 symbol 标注层、`glyphs`、`localIdeographFontFamily`、`map.on('error')` 静默处理（design 明确不改错误处理，避免噪声回归）；`__map` 调试句柄保留（仅 DEV 注入）。

- [ ] **P4-2 【建议｜核对项】确认 `geo.ts` / HTTP 层无需改动**（复杂度 XS）
  - 目标：核查 `geoApi.packs()`（`silent: true`、不 catch）与 `request.get` 的错误抛出行为，确认 P4-1 的 `catch` 能得到非 2xx 与网络错误两类拒绝；若 `request` 层已把非 2xx 归一为 reject 且不弹 toast，则**零改动**并记录结论；若会弹全局 toast，则只在 `packs()` 调用处补 `silent` 传参（不改请求封装）。
  - 涉及文件：`web/src/api/modules/geo.ts`（第 47-49 行）、`web/src/api/http.ts`（只读核对）
  - 验收：AC-5（无重复 toast）
  - 验证：V7、V6
  - 说明：design #14 的"保留失败原因"在前端只需 `catch` 分类，**不新增响应字段、不改后端**。

**阶段检查点 CP-P4**
- [ ] **CP-P4 检查点**：① `npm --prefix web run build` 无 TS/ESLint 错误；② `npm --prefix web test` 通过（V9）；③ 有包/空包/404 三种场景各刷新 3 次，页面状态条数量恒为 1、toast 恒为 0（V6、V7）；④ 有包场景 z3/z5 下截图中可见北京、上海、成都、香港、日本、韩国中文地名，归档 `screenshots/map-labels/`（V2）。

---

## P5 文档与总验收（AC-6 收敛 + V1–V10）

**阶段目标**：把"相对路径基准"这一件事在配置、脚本、文档、页面文案五处说成同一句话；并把 V1–V9 的证据一次性归档。

- [ ] **P5-1 【必改】修订 `doc/16-部署与运维手册.md` §5.1/§5.2**（复杂度 M）
  - 目标：统一表述为"相对路径基准 = 进程工作目录；开发态（`run-dev.ps1`，cwd=仓库根）读 `server/data/maps`；生产态读 `${APP_DATA_DIR}/maps`；桌面态读桌面数据目录 `/maps`；运维可用 `MAP_PACK_DIR` 覆盖"；把第 212/214/272 行的 `data/maps/` 字面值改为上述相对表述；新增两小节：① 地名依赖"矢量包 symbol 层 + 字形 pbf"，无包=无地名；② 启动自检日志字段（`map.pack-dir/exists/packs`、`map.pack ...`）与"1 条 WARN 的含义"。
  - 涉及文件：`doc/16-部署与运维手册.md`（第 206-220 行、第 272 行）
  - 验收：AC-6、AC-5（降级说明）、AC-4（发布校验脚本的运维入口）
  - 验证：V8
  - 说明：需同时写明 `check-release-artifact.ps1` 的位置与失败含义（发布门禁），否则运维看到 `exit 1` 无处置指引。

- [ ] **P5-2 【必改】修订 `doc/07-技术架构设计.md` §16.4/§16.5**（复杂度 S）
  - 目标：YAML 样例与真实 `application.yml` 对齐（含 `map.offline`、`map.pack-dir` 的 `${MAP_PACK_DIR:${APP_DATA_DIR:./data}/maps}` 完整写法与解析优先级）；**删除代码中不存在的 `default-pack: cn`**（现第 1335 行）；§16.5 降级矩阵补一行"无瓦片包 = 使用内置 `china.json` fill/line，无 symbol 层 ⇒ 无地名"。
  - 涉及文件：`doc/07-技术架构设计.md`（第 1330-1338 行及降级矩阵段）
  - 验收：AC-6
  - 验证：V8
  - 说明：文档中的配置样例必须与 P0-2/P0-3/P0-4 的三段 yml **逐字符核对**，避免再次漂移。

- [ ] **P5-3 【建议】全仓 `data/maps` 残留清查**（复杂度 S）
  - 目标：`grep -rn "data/maps" --include=*.md --include=*.ps1 --include=*.sh --include=*.yml --include=*.vue` 产出残留清单（`doc/09`、`doc/14`、`README` 等 design 未列处），逐条判定"保留（指定为示例路径并标注基准）/ 改写为相对表述"，并把裁决结果记入本文件附录；同一含义不得出现两种写法。
  - 涉及文件：全仓文档与脚本（只读扫描 + 定点修订）
  - 验收：AC-6
  - 验证：V8
  - 说明：超出 design 18 项清单的部分只做**一致性修订**，不新增技术要求（避免范围膨胀）。

- [ ] **P5-4 【必改】按 design §2.5 执行 V1–V9 并归档证据**（复杂度 M）
  - 目标：逐项执行并落盘证据：V1（curl `/map/packs` JSON + 启动日志行）、V2（`screenshots/map-labels/` 截图，同视口同 zoom 对比 `screenshots/current-map/`）、V3（DevTools Network `pbf` 过滤 + Console 截图）、V4（`curl -D- -H "Range: bytes=0-126"` 输出，含 `206`/`Content-Range`/`Accept-Ranges`）、V5（校验脚本输出 + `unzip -l` 对比）、V6（`MAP_PACK_DIR=<空目录>` 3 次刷新）、V7（404 场景警告条）、V8（五处文案对照表）、V9（前后端测试输出）。V10 单独记录"若出现 esbuild 崩溃，判定为 Windows 环境既有风险，不计入失败"。
  - 涉及文件：`screenshots/map-labels/`（新增证据）、`docs/features/map-place-labels/`（证据索引段）、必要时 `screenshots/map-labels/REPORT.md`
  - 验收：AC-1 – AC-6 全部
  - 验证：V1–V10
  - 说明：V5 必须在"clean 构建 + P2-3 重建前端"之后执行；V2 的前置条件是包已落盘（R4：65MB 包不入库，验收说明需标注该前置条件）。

- [ ] **P5-5 【建议】登记已知限制与技术债**（复杂度 XS）
  - 目标：在文档中登记 4 条明确不做的项及理由：① Q1=A 不扫描双目录（替代方案：`MAP_PACK_DIR`）；② Q4=A/B 65MB 包不随仓库分发（`fetch-china-pmtiles` 兜底）；③ Q5=A 桌面端不预置包，走 AC-5 降级；④ Q6=A 不修 `packFile` 的 suffix Range（`bytes=-N` 会得到 `start=0`，作为独立技术债）。
  - 涉及文件：`doc/16-部署与运维手册.md`（已知限制小节）或本文件"决策记录"段
  - 验收：AC-5、AC-6（边界说明）
  - 验证：V4（记录 suffix Range 为例外）、V8
  - 说明：登记即闭环，不为 Q6 写代码（design 2.7 明确推荐 A）。

**阶段检查点 CP-P5（最终验收门）**
- [ ] **CP-P5 检查点**：① AC-1 – AC-6 逐条勾选通过（引用 P5-4 证据）；② V1–V10 全部有结论（含 V10 的隔离说明）；③ 五个"路径表述"位置（3 个 yml + 脚本探针 + doc/07 + doc/16 + 页面文案）零冲突（V8 对照表签字）；④ 回滚演练确认三类改动（配置 / 新增诊断与脚本 / 前端提示）可独立回退，且 `MapPackService`、`GeoController` 契约未变。

---

## 附录 A：任务总览

| 编号 | 标记 | 主要文件 | AC | V | 复杂度 |
| --- | --- | --- | --- | --- | --- |
| P0-1 | 必改（待确认） | `data/maps/`、`server/data/maps/` | AC-1/AC-6 | V1/V8 | S |
| P0-2 | 必改 | `application.yml` | AC-1/AC-6 | V1/V8 | XS |
| P0-3 | 必改 | `application-dev.yml` | AC-1 | V1 | XS |
| P0-4 | 必改（待确认） | `application-desktop.yml` | AC-1/AC-5/AC-6 | V5/V6/V8 | XS |
| P0-5 | 建议 | `application-prod.yml`（核对） | AC-6 | V8 | XS |
| P0-6 | 建议 | `MapPackService.java`（1 行日志） | AC-1 | V1/V9 | XS |
| P1-1 | 必改 | `check-release-artifact.ps1`（新增） | AC-4/AC-3 | V5 | M |
| P1-2 | 必改 | `build-single-jar.ps1` | AC-4 | V5 | S |
| P1-3 | 必改 | `build-sidecar.ps1` | AC-4 | V5 | S |
| P1-4 | 可选（待确认） | 三个脚本（开关） | — | V5 | XS |
| P2-1 | 必改（待确认） | `web/public/fonts/**`（入库） | AC-3 | V3/V5 | S |
| P2-2 | 可选（待确认） | `fetch-map-glyphs.ps1/.sh`（新增） | AC-3 | V3 | M |
| P2-3 | 必改 | `web/dist/**`（重建产物） | AC-2/AC-3 | V3/V5 | S |
| P2-4 | 必改（核对） | `.gitignore`、校验脚本 | AC-4/AC-5 | V5/V6 | XS |
| P3-1 | 必改 | `MapPackStartupReporter.java`（新增） | AC-1/AC-5/AC-6 | V1/V6 | M |
| P3-2 | 建议 | `MapPackStartupReporterTest.java`（新增） | AC-1 | V9 | S |
| P3-3 | 建议 | `run-dev.ps1`（+可选 `lib/map-pack-probe.ps1`） | AC-1/AC-6 | V1/V8 | S |
| P3-4 | 建议 | `dev-desktop.ps1` | AC-6 | V8 | S |
| P3-5 | 建议 | `fetch-china-pmtiles.ps1/.sh` | AC-6 | V8 | XS |
| P3-6 | 建议 | `install-map-pack.ps1/.sh` | AC-6 | V8 | XS |
| P4-1 | 必改 | `MapView.vue`（1 文件一次改完） | AC-2/AC-5/AC-6 | V2/V3/V6/V7 | M |
| P4-2 | 建议（核对） | `geo.ts`、`http.ts` | AC-5 | V6/V7 | XS |
| P5-1 | 必改 | `doc/16-部署与运维手册.md` | AC-6/AC-5/AC-4 | V8 | M |
| P5-2 | 必改 | `doc/07-技术架构设计.md` | AC-6 | V8 | S |
| P5-3 | 建议 | 全仓文档/脚本（清查） | AC-6 | V8 | S |
| P5-4 | 必改 | `screenshots/map-labels/**`、证据索引 | 全部 | V1–V10 | M |
| P5-5 | 建议 | `doc/16`（已知限制） | AC-5/AC-6 | V4/V8 | XS |

**统计**：6 个阶段 / 27 个子任务（必改 15、建议 10、可选 2；其中 P0-1、P0-4、P1-4、P2-1、P2-2 共 5 项标记"待用户确认"）/ 6 个阶段检查点。合计约 3.6 人日（含验证，不含用户决策等待）。

## 附录 B：依赖与并行建议

```
P0（配置）──┬──> P3-1/3-2（自检，依赖 MapPackService）
            ├──> P3-3/3-4（启动探针，依赖 dev 目录约定）
            ├──> P3-5/3-6（下载/安装脚本，依赖路径约定）
            └──> P4-1（前端三态，独立于后端改动）

P2-1/2-2/2-3（字体+重建 dist）──> P1 校验真正通过（CP-P2）
P1-1（校验脚本）可先写 ──> CP-P1 对旧 jar 预期失败（门禁自证）

P0 + P4 ──> P5-4（V1/V6/V7 需要两者完成）
P1 + P2 ──> P5-4（V5 需要 clean 构建 + 新 dist）
P5-1/5-2/5-3 依赖 P0 与 P3 的最终文案 ──> P5-4（V8）
```

- 可并行：P1（脚本）与 P2（字体）分属不同文件，可同时进行，但 P2-3 必须先于 CP-P2 的 jar 校验。
- 必须串行：P0 → P3（自检读的是最终配置）；P2-3 → CP-P2 → P5-4(V5)。
- 单文件合并原则：`MapView.vue` 的三态 + 两处文案合并为 P4-1；`check-release-artifact.ps1` 的 geo/静态/字体断言全部在 P1-1 内一次写完。

## 附录 C：仍需用户决策的事项（对应 design Q1–Q6）

| 编号 | 待决策 | 本任务清单的默认规划 | 影响任务 |
| --- | --- | --- | --- |
| Q1 | 是否保留 `data/maps` 兼容回退 | A：不扫描多目录；并清理 `data/maps/china.pmtiles` 重复副本 | P0-1、P5-5 |
| Q2 | 是否阻断构建 | A：阻断（`exit 1`），不提供逃生开关 | P1-1/1-2/1-3、P1-4（可选，默认不实现） |
| Q3 | 字体如何入库 | C：入库 + fetch 脚本并存 | P2-1（必做）、P2-2（若选 A 则取消） |
| Q4 | 65MB 包是否进发行物 | A：不进，fetch 脚本 + 文档 | P2-4、P5-1、P5-5 |
| Q5 | 桌面端是否预置包 | A：不预置，走降级提示 | P0-4、P5-5 |
| Q6 | 是否修 suffix Range | A：本次不修，登记技术债 | P5-5 |

> 以上 6 项均按 design.md §2.7 的建议值规划；若用户改选其它备选，只需按"影响任务"列做局部调整，主链路（P0-1→P3→P5-4）不变。