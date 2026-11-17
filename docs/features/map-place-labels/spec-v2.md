---
feature_ids: [F-MAP-01]
related_features: [F-MAP-01]
topics: [maven, pmtiles, glyphs, config, verification]
doc_kind: spec-v2
created: 2026-11-17
baseline: ./spec.md
design_basis: ./design.md
tasks_basis: ./tasks.md
verification_basis: ./verification.md
---

# F-MAP-01 增量需求规格 v2：运行环境恢复、瓦片包唯一化、字形补齐与 V7 验证

> Status: spec-v2（增量修订，不替换 `spec.md`）
> 基线：`spec.md` 的 AC-1 ~ AC-6 **全部保留且必须不回归**（对应本文件 AC-11）；本版新增 AC-7 ~ AC-10，并对 AC-3 的**判定口径**做收紧（功能不变，只纠正"假通过"）。
> 本文档只描述"要什么、怎么判成功"，不含任何实现代码；`design.md` / `tasks.md` 需在 v2 确认后按本文件重新对齐。

## 0. 变更摘要与现状证据

### 0.1 五项补充需求与 AC 映射

| # | 补充需求 | 新增/修订 AC | 与既有 AC 的关系 |
| --- | --- | --- | --- |
| 1 | 恢复 `C:\Users\Administrator\.m2`，Maven 本地仓库改为 `D:\maven\repo` | AC-7（7.1~7.6） | 不直接对应 AC-1~AC-6，但为 AC-4/AC-9 的构建前提 |
| 2 | 瓦片包唯一化：默认加载 `data/maps/china.pmtiles`，允许删除重复副本 | AC-8（8.1~8.7） | 修订 AC-1/AC-6 的"开发态目录"取值；不改 AC-2/AC-4/AC-5 语义 |
| 3 | 新增 `fetch-map-glyphs`（ps1 + sh）：幂等补齐字形分片 | AC-9（9.1~9.7） | 支撑 AC-3；**修订 AC-3 判定口径**（200 不再等于成功） |
| 4 | 完成 V7：接口 404 场景的前端独立提示验证 | AC-10（10.1~10.6） | 补全 AC-5 尚未验证的一半（V7 原为"未执行"） |
| 5 | 既有 AC-1 ~ AC-6 不回归 | AC-11（11.1~11.6） | 全量回归门 |

### 0.2 本次只读核查得到的实证结论（可作为验收依据）

| 编号 | 核查项 | 实测结论 |
| --- | --- | --- |
| E1 | `C:\Users\Administrator\.m2` | **已是目录**（2026-11-17 00:48），内含 `repository/` 与 `wrapper/dists/`；无 `settings.xml`。备份 `.m2.broken-20261117` 是 **0 字节文件**，无可恢复内容，仅作证据 |
| E2 | Maven 实际生效发行版 | `server/.mvn/wrapper/maven-wrapper.properties`：wrapper 3.3.4、`distributionType=only-script`、distributionUrl 指向 **apache-maven-3.10.0**；发行版已解压到 `.m2/wrapper/dists/apache-maven-3.10.0/<hash>/` |
| E3 | 全局 settings 的 `localRepository` | `M2_HOME=D:\Programs\apache-maven-3.6.3`，其 `conf/settings.xml` 第 55 行**已配置** `<localRepository>D:\maven\repo</localRepository>`。但 mvnw 运行的是 3.10.0 wrapper 发行版，**不读该文件**，故当前 `D:\maven\repo` 对 mvnw **未生效**（mvnw 仍用 `.m2/repository`） |
| E4 | 其它可配置入口现状 | `%USERPROFILE%\.m2\settings.xml` 不存在；`MAVEN_OPTS`/`M2_HOME` 未在会话中设置（实测 `MAVEN_OPTS` 为空）；仓库根**无 `.mvn` 目录**，`server/.mvn` 只有 `wrapper/`；`mvnw.cmd` 未推导项目根（无 basedir 逻辑） |
| E5 | `D:\maven\repo` | 存在且已有 33 个坐标顶级目录（含 `org/`、`com/`、`io/` 等），具备直接复用条件 |
| E6 | 两处 `china.pmtiles` | `data/maps/china.pmtiles` 与 `server/data/maps/china.pmtiles` 均为 **64,937,232 B**，sha256 均为 `4418db7f16704e69a56dea61c7fe550ef97ff800507683117084c261cb9f6827` → **字节级完全相同** |
| E7 | 默认加载地址 | 见 5.2.1 矩阵：dev profile = `./server/data/maps`；无 profile / prod / desktop = `${APP_DATA_DIR:./data}/maps`；`MapPackService` 注解兜底 = `./data/maps`；脚本默认 = `server/data/maps` |
| E8 | 字形分片现状 | `web/public/fonts/Noto Sans Regular/` 共 8 个分片（736 KB）：`0-255`、`256-511`、`512-767`、`768-1023`、`1024-1279`、`1280-1535`、`8192-8447`、`8448-8703`；**未纳入 git**（`.gitignore` 未忽略，属未跟踪） |
| E9 | **AC-3 假通过证据** | 请求 `http://localhost:5173/fonts/Noto%20Sans%20Regular/1536-1791.pbf`（含 `Accept: */*` 与 `Sec-Fetch-Dest: empty`）→ **`200 text/html`**（Vite dev 的 SPA fallback 回 `index.html`）；同路径请求后端 `:8080` → `404 application/json`；已存在的 `0-255.pbf` → `200 application/octet-stream` |
| E10 | 已验证的字形上游 | `https://protomaps.github.io/basemaps-assets/fonts/Noto%20Sans%20Regular/{range}.pbf` 可用：`0-255.pbf` 下载后 sha256 = `62c6d49b15fa836eb6aa45e259c7ca6762f44b011b09e47776efbe4a6db1b397`，与本地 `0-255.pbf` **完全一致**（可判定现 8 个分片与该源同源）；抽查 `1536-1791`（110,716 B）、`6144-6399`（112,034 B）、`65280-65535`（7,552 B）均 `200 application/octet-stream` |
| E11 | V7 场景可构造性 | `GeoController` **无** `app.map.offline` 条件装配（仅 `MapPackStartupReporter` 有），无法用配置开关造 404；匿名访问 `/api/v1/map/packs` 返回 **401**（认证先于路由），故 V7 必须带登录态；后端静态资源对含 `.` 的路径**不做** SPA fallback（缺失 pbf 返回 404） |
| E12 | 前端验证基础设施 | `MapView` 已实现 `packsError` 三态与 4 条互斥 `el-alert`；`window.__map` 仅 DEV 注入；`geoApi.packs()` 为 `silent: true`，非 2xx → 统一 reject 为 `ApiError`（不弹 toast）；`web/package.json` **无 `test` 脚本**（仅 `dev`/`build`/`preview`/`typecheck`），亦无 playwright/puppeteer 依赖 |

> 结论提示：E3 + E4 共同说明"改 M2_HOME 的全局 settings.xml"这条最直觉的路径**在当前 mvnw 场景下无效**；E9 说明"AC-3 看 200"这条既有判据**已被实测证伪**。这两点是本次补充需求的核心 Why。

---

# 1. 组件定位

## 1.1 核心职责
本组件（本次增量）负责**为地图地名能力提供可复现、可验证的运行与构建环境**：修复本地 Maven 环境并统一本地仓库、把瓦片包收敛为唯一读取源、补齐字形分片、补全"接口不可用"提示的验证，并保证既有 6 条 AC 不回归。

## 1.2 核心输入

| 输入 | 来源 | 内容概要 |
| --- | --- | --- |
| 环境修复诉求 | 开发者 / 运维 | `.m2` 损坏现象（0 字节文件）、期望本地仓库地址 `D:\maven\repo` |
| 已下载瓦片包 | 文件系统 | `data/maps/china.pmtiles`、`server/data/maps/china.pmtiles`（同内容） |
| 字形上游分片 | 外部字体源 | `Noto Sans Regular` 的 256 个 Unicode 区间 pbf 分片 |
| 运行期配置 | `application*.yml` / 环境变量 | `app.map.pack-dir`、`MAP_PACK_DIR`、`APP_DATA_DIR` |
| 浏览器真实请求清单 | 地图页运行期 | `/fonts/**` 的实际请求区间与响应类型（用于判定缺失分片） |
| 故障注入指令 | 验证脚本 | "对 `/api/v1/map/packs` 返回 404"的临时指令（仅作用于验证会话） |

## 1.3 核心输出

| 输出 | 目标 | 内容概要 |
| --- | --- | --- |
| 可用的 Maven 环境 | 构建链（mvnw / IDE） | 有效本地仓库 = `D:\maven\repo`；构建可离线/在线成功 |
| 唯一瓦片包读取源 | 运行期后端 | 默认 `data/maps`（开发/单 jar 同源），生产为 `${APP_DATA_DIR}/maps` |
| 字形分片补齐结果 | `web/public/fonts/**` | 分片清单（新增/跳过/失败）、总字节、退出码 |
| V7 验证证据 | `screenshots/map-labels/**`、证据 JSON | 404 场景下"警告条唯一、toast 为 0、内置底图仍在"的断言结果 |
| 增量验证记录 | `verification-v2.md`（后续阶段产物） | AC-7~AC-11 与 AC-1~AC-6 回归结论 |

## 1.4 职责边界
本组件**不负责**：

1. 修改地图渲染逻辑（symbol 层、`labelsOnly`、`glyphs` 样式、`localIdeographFontFamily` 均按现状）。
2. 修改后端 HTTP 契约（`/api/v1/map/*` 的 URL、字段、状态码不变）。
3. 引入在线瓦片代理、远程字体依赖或新增生产运行时依赖。
4. 让 65 MB 瓦片包进入 git、`web/dist` 或单 jar（沿用 Q4=A）。
5. 修复 `packFile` 的 suffix Range（`bytes=-N`）等已知技术债（沿用 Q6=A）。
6. 改动任何与地图无关的数据目录基准（`cache-dir`/`upload-dir`/`backup-dir`/日志/H2）。

---

# 2. 领域术语

**有效本地仓库**
: Maven 在实际运行时真正使用的 `localRepository` 目录；对 mvnw 而言由"wrapper 下载的 Maven 发行版 + 用户级 settings + 命令行/属性"共同决定，而非由 `M2_HOME` 的全局 settings 决定。

**Wrapper 发行版**
: `server/mvnw.cmd` 依据 `.mvn/wrapper/maven-wrapper.properties` 下载并解压到 `%USERPROFILE%\.m2\wrapper\dists\` 下的 Maven 二进制；本项目为 apache-maven-3.10.0。
: 备注：与 `M2_HOME` 指向的 apache-maven-3.6.3 是两套独立安装，settings 互不共享。

**用户级 settings.xml**
: 位于 `%USERPROFILE%\.m2\settings.xml` 的 Maven 用户配置文件；同一次运行中优先级高于全局 settings，且被 wrapper 发行版与独立 mvn 共同读取。
: 备注：本项目当前不存在该文件。

**默认加载地址**
: 后端在**未设置任何环境变量**、按文档默认方式启动时实际扫描的瓦片包目录；其绝对值由 profile 配置与进程工作目录共同决定。

**单一读取源**
: 同一时刻后端只扫描一个目录，且该目录在配置、脚本、文档、探针四处为同一取值；不存在"双目录回退"或"隐式第二来源"。

**SPA fallback（假成功）**
: 前端 dev server 或后端静态资源层对未命中的路径返回 `index.html`（HTTP 200、`text/html`）；对字形请求而言，200 但内容为 HTML 即为假成功，等同分片缺失。

**字形分片**
: 以 Unicode 区间命名的 protobuf 字体文件，命名规则为 `{start}-{end}.pbf`，`start` 为 256 的倍数，`end = start + 255`（末段 `65535` 封顶）。

**故障注入（验证用）**
: 在**不修改产品代码与配置**的前提下，仅对某一次验证会话的指定请求返回预设状态码，用于复现异常分支。

---

# 3. 角色与边界

## 3.1 核心角色
- 开发者：执行构建、启动、补片，消费默认目录约定。
- 运维：部署单 jar / 生产 profile，设置 `APP_DATA_DIR` / `MAP_PACK_DIR`，解读启动自检与发布门禁。
- 测试/验收者：执行 V1~V10，采集截图、Network 与断言证据。

## 3.2 外部系统
- Maven Wrapper 发行版（3.10.0）：提供 `mvn` 执行入口，读取用户级 settings 与 `.mvn` 配置。
- Maven 仓库（`D:\maven\repo` 或远程 central/镜像）：提供依赖与插件。
- 字形上游（已验证）：`protomaps.github.io/basemaps-assets`。
- Vite dev server（:5173）：静态字体/国界、`/api` 代理到后端。
- Spring Boot（:8080）：`/api/v1/map/*`、`/fonts/**`、SPA 静态。
- 浏览器（Chrome/Edge）：真实渲染与 Network/Console 证据来源。

## 3.3 交互上下文

```plantuml
@startuml
skinparam componentStyle rectangle
left to right direction

actor "开发者/运维" as Ops
actor "测试/验收者" as QA
component "F-MAP-01 增量能力\n(环境/目录/字形/验证)" as Feat
component "Mvnw + Maven 发行版\n(3.10.0 wrapper)" as Mvn
database "本地仓库\nD:\\maven\\repo" as Repo
component "字形上游\nNoto Sans Regular" as GlyphSrc
component "Spring Boot :8080\n/api/v1/map/* /fonts/**" as Api
component "Vite dev :5173\n静态/代理" as Vite
component "浏览器 (CDP)" as Browser

Ops --> Feat : 执行脚本/构建
QA --> Feat : 执行 V7 与回归
Feat --> Mvn : 构建请求（settings 决定仓库）
Mvn --> Repo : 读写依赖
Feat --> GlyphSrc : 拉取缺失分片（校验后落盘）
Feat --> Api : 读取包列表/静态资源
Browser --> Vite : /fonts/**、/api 代理
Browser --> Api : /api/v1/map/**（登录态）
Feat --> Browser : 故障注入 + DOM 断言（仅验证会话）
@enduml
```

---

# 4. DFX 约束

## 4.1 性能
1. 补片脚本单分片下载在 30 s 内完成（正常网络）；默认目标集合不得触发全量 256 分片下载。
2. 默认补片增量体积应控制在 **≤ 2 MB**（仅补齐实测缺口时）；选择全量模式须显式开关并给出体积提示。
3. V7 验证脚本单次执行 ≤ 3 min（含浏览器启动与登录）。

## 4.2 可靠性
1. 补片、Maven 迁移、目录切换均必须**幂等**：重复执行不产生额外下载/写入，不改变已存在有效文件的哈希。
2. 任何落盘必须原子化：失败不得留下 0 字节或 HTML 伪装的 `.pbf`。
3. Maven 迁移后即使断网，已存在的 `D:\maven\repo` 依赖应可支撑离线构建（`-o` 至少能解析已缓存的编译依赖）。
4. V7 验证必须提供"环境恢复"承诺：结束后关闭临时浏览器进程/临时 profile，恢复被拦截前的网络行为。

## 4.3 安全性
1. 不得在脚本、日志、证据文件中写入登录密码、access token、refresh cookie。
2. 上游下载必须校验内容类型与非 HTML，避免把任意 HTML 当作可执行资源入库/打包。
3. 故障注入只作用于验证会话，不得在构建产物或运行配置中留下开关。
4. 删除文件、迁移仓库等破坏性动作必须可预演（dry-run）且需用户显式确认。

## 4.4 可维护性
1. 单一事实源：Maven 仓库地址只在一个"生效入口"定义（见 5.1）；瓦片目录只在 `application.yml` 的默认值 + `MAP_PACK_DIR` 覆盖两处表达。
2. `.ps1` 与 `.sh` 必须同构：相同默认值、相同分片清单、相同输出字段、相同退出码语义。
3. 脚本输出必须可被机器消费（固定字段名 + 退出码），便于回归与 CI 断言。

## 4.5 兼容性
1. **Maven**：同时兼容 wrapper（3.10.0）与 `M2_HOME`（3.6.3）两套安装；`-Dmaven.repo.local` 显式覆盖始终可用。
2. **瓦片目录**：prod 的 `APP_DATA_DIR` 语义不变；desktop 的默认值不变；单 jar 从任意 cwd 启动的默认值不劣于 v1。
3. **字形**：缺失分片补齐后不改变样式中的字体名与 `text-font` 取值；jar 内新增分片不得触发发布物体积告警阈值调整。
4. **验证脚本**：不得新增生产依赖；在无 Node 侧 E2E 框架的现状（E12）下仍可运行。

---

# 5. 核心能力

## 5.1 运行环境恢复与 Maven 本地仓库迁移（AC-7）

### 5.1.1 Why
`.m2` 曾被破坏为 0 字节文件，导致 `mvnw.cmd` 报 `ClassNotFoundException: org.apache.maven.cli.MavenCli` 与路径错误；上一阶段已把 `.m2` 重建为目录（E1），但存在两个未闭环问题：

1. 备份文件 `.m2.broken-20261117` 是 0 字节，**"恢复"实质是重建目录 + 重新下载**，需要确认仓库可持续可用（不能只靠当时的临时修复）。
2. `D:\maven\repo` 虽已在 `M2_HOME` 的全局 settings 中配置（E3），但 mvnw 实际运行 wrapper 下载的 Maven 3.10.0（E2），**该配置对 mvnw 无效**；若不做显式处理，C 盘 `.m2\repository` 会继续膨胀，用户的"改到 D 盘"目标落空，且再次损坏时构建会再次不可用。

### 5.1.2 What
1. 确认 `.m2` 已恢复为**目录**且可用（可写、wrapper 可运行）；保留 `.m2.broken-20261117` 作为事故证据（不删除，除非用户确认）。
2. 明确并落地 Maven 本地仓库到 `D:\maven\repo` 的**生效方式**，且该方式必须对 `server\mvnw.cmd` 生效。
3. 提供可验证手段（能一条命令读出"有效本地仓库"），并给出回滚方式。

**生效方式取舍（需求约束，非实现细节）**

| 方案 | 是否对 mvnw 生效 | 结论 |
| --- | --- | --- |
| 改 `M2_HOME`（3.6.3）的 `conf/settings.xml` | **否**（wrapper 用自带 3.10.0 的 conf，E2/E3） | 不可作唯一方案 |
| 新建 `%USERPROFILE%\.m2\settings.xml` 并写 `localRepository=D:\maven\repo` | **是**（用户级 settings 被所有发行版读取） | **推荐主方案** |
| 仓库根/`server` 下 `.mvn/maven.config` 写 `-Dmaven.repo.local` | **不稳定**（仓库根无 `.mvn`；wrapper 不推导 basedir，E4） | 不推荐（可作补充） |
| 构建脚本统一追加 `-Dmaven.repo.local=D:\maven\repo` | **是**（显式，但需覆盖全部调用点） | 推荐作为兜底/断言 |
| 全局 `MAVEN_OPTS=-Dmaven.repo.local=...` | 是，但影响本机其它项目 | 不推荐 |

### 5.1.3 Acceptance Criteria
- **AC-7.1**：`C:\Users\Administrator\.m2` 是目录（非 0 字节文件），可写；`mvnw.cmd -v` 能正常输出版本（3.10.0）。
- **AC-7.2**：存在**唯一的生效入口**使有效本地仓库 = `D:\maven\repo`，且该入口在文档中写明"为什么不是 `M2_HOME` 的 settings"。
- **AC-7.3**：`server\mvnw.cmd -f server\pom.xml help:evaluate -Dexpression=settings.localRepository -q -DforceStdout` 输出 `D:\maven\repo`（大小写不敏感，允许结尾分隔符差异）。
- **AC-7.4**：`server\mvnw.cmd -f server\pom.xml -DskipTests compile` 成功；构建后 `D:\maven\repo` 中可见本项目的依赖坐标（新增或已存在）。
- **AC-7.5**：显式兜底可用：在任意 cwd 执行 `server\mvnw.cmd -f server\pom.xml -Dmaven.repo.local=D:\maven\repo help:evaluate ...` 结果一致。
- **AC-7.6**：回滚方式明确且有效：移除用户级 settings 的 `localRepository` 行后，有效仓库回到 `.m2\repository`，构建仍可成功（证明回滚不破坏环境）。

**业务规则（含触发→预期）**
1. **禁止再犯规则**：文档必须记录"不要把 `.m2` 覆盖为文件"的误操作形态；验收条件：文档中出现该警示条目 → 视为满足。
2. **证据保留规则**：`.m2.broken-20261117`（0 字节）必须保留；验收条件：执行删除提议 → 必须要求用户显式确认后才可删。
3. **单一事实源规则**：仓库地址只在一个"生产级入口"定义；验收条件：grep 全仓后，`D:\maven\repo` 的**生效配置**出现在 1 处（文档/脚本中的**说明性引用**不计）。
4. **兜底可用规则**：即使生效入口失效，构建脚本仍能通过命令行属性指定仓库；验收条件：AC-7.5。
5. **禁止项**：禁止把 `localRepository` 写成依赖 cwd 的相对路径；验收条件：settings 中的取值必须是绝对路径（或含 `D:` 盘符）。

### 5.1.4 交互流程

```plantuml
@startuml
participant "开发者/CI" as Dev
participant "mvnw.cmd" as W
participant "Maven 3.10.0\n(wrapper dists)" as M
participant "用户级 settings.xml" as S
participant "D:\\maven\\repo" as Repo

Dev -> W : 执行 compile/package
W -> M : 启动（使用 wrapper 发行版）
M -> S : 读取 %USERPROFILE%\\.m2\\settings.xml
S --> M : localRepository = D:\\maven\\repo
M -> Repo : 解析/下载依赖
Repo --> M : 依赖就绪
M --> Dev : BUILD SUCCESS
note right of M
  不读取 M2_HOME 的 conf/settings.xml
  （3.6.3 配置对 mvnw 无效）
end note
@enduml
```

### 5.1.5 异常场景

| 异常 | 触发条件 | 系统行为 | 用户感知 |
| --- | --- | --- | --- |
| `.m2` 不可写 | 权限/杀软/OneDrive 同步 | 构建失败 | `mvnw` 报路径不可写；文档给出改用 `-Dmaven.repo.local` |
| 用户级 settings 不生效 | `user.home` 非 `C:\Users\Administrator`（服务账户/CI） | 仍用 `.m2\repository` | AC-7.3 失败；改用命令行属性兜底 |
| `D:\maven\repo` 不存在/无权限 | 盘符缺失、只读 | 下载失败 | 明确报错并提示检查盘符与权限 |
| 首次切换需大量下载 | 仓库不完整/断网 | 构建耗时或失败 | 输出"依赖未命中"清单；文档给出离线预置说明 |
| 仓库被并发写 | 两个构建同时进行 | Maven 自身加锁/报错 | 提示串行构建；不引入额外锁机制 |

### 5.1.6 风险
- **R-M1（高）**：误以为"改了 `M2_HOME` 的 settings 就生效"，实际 mvnw 不受影响（E2/E3），问题会以"C 盘继续增长"的形式隐性存在。缓解：AC-7.2 强制写明原因 + AC-7.3 强制可验证。
- **R-M2（中）**：用户级 settings 依赖 `user.home`；服务账户/CI 下失效。缓解：AC-7.5 命令行兜底。
- **R-M3（中）**：切换仓库后首次构建需重新下载，可能受网络/镜像影响。缓解：D 盘仓库已有 33 个坐标目录可复用；文档说明离线预置。
- **R-M4（低）**：`.m2` 再次被破坏时 settings 一并丢失。缓解：文档记录恢复步骤；备份仅存证不存内容。

---

## 5.2 瓦片包唯一化：默认加载 `data/maps/china.pmtiles`（AC-8）

### 5.2.1 Why
同一份 65 MB 瓦片包在仓库中存在两份**字节级完全相同**的副本（E6），且"读取哪一份"取决于 profile 与进程工作目录，导致：

1. 开发态默认读 `server/data/maps`（`application-dev.yml` 覆盖），而 `MapPackService` 注解兜底与 prod 默认又都是 `./data/maps` → 形成"同一语义两种取值"。
2. 两套目录长期并存，删除/移动任一副本都会引发"包去哪了"的误判（v1 的 P0-1 因此一直挂起）。
3. 65 MB ×2 的磁盘占用无收益；且副本不计入 git，无法靠版本控制自证一致性。

### 5.2.2 What
1. 明确二者的重复关系：**内容完全相同（sha256 一致）**，`data/maps/china.pmtiles` 作为唯一读取源。
2. 把**开发态默认加载地址**改为 `data/maps`，并让配置、脚本、探针、文档、页面文案指向同一取值。
3. 允许删除重复副本 `server/data/maps/china.pmtiles`（需用户确认，删除前保留哈希证据）。
4. 明确 prod / desktop / 单 jar 三种形态的兼容性边界，不改变 `APP_DATA_DIR` 语义。

**当前默认加载地址矩阵（改动前，实测）**

| 形态 | 生效配置 | 实际扫描目录（相对进程工作目录） |
| --- | --- | --- |
| 开发（`run-dev.ps1`，cwd=仓库根，profile=dev） | `application-dev.yml` → `${MAP_PACK_DIR:./server/data/maps}` | `<repo>/server/data/maps` |
| 生产（profile=prod，`APP_DATA_DIR`） | `application.yml` → `${MAP_PACK_DIR:${APP_DATA_DIR:./data}/maps}` | `<APP_DATA_DIR>/maps` |
| 桌面（profile=desktop） | `application-desktop.yml` → 同 application.yml | `<APP_DATA_DIR:./data>/maps` |
| 单 jar（无 profile，`java -jar`） | `application.yml` 默认 | `<cwd>/data/maps` |
| 配置缺失兜底 | `MapPackService` 注解 | `./data/maps` |
| 下载脚本默认 | `fetch-china-pmtiles` | `server/data/maps/china.pmtiles` |
| 安装脚本默认 | `install-map-pack` | `server/data/maps` |
| 启动探针默认 | `lib/map-pack-probe.ps1` | `server/data/maps` |

**改动点清单（需求层，不含实现）**

| 位置 | 现状 | 目标 |
| --- | --- | --- |
| `application-dev.yml` | `./server/data/maps` | 与全局默认同源：`${MAP_PACK_DIR:${APP_DATA_DIR:./data}/maps}`，或删除该覆盖键（等效于 `<repo>/data/maps`） |
| `application.yml` | `${MAP_PACK_DIR:${APP_DATA_DIR:./data}/maps}` | **保持不变**（禁止硬编码 `./data/maps`，否则破坏 `APP_DATA_DIR` 语义） |
| `application-desktop.yml` | `${MAP_PACK_DIR:${APP_DATA_DIR:./data}/maps}` | **保持不变**（禁止改仓库相对路径） |
| `MapPackService` 注解默认 | `./data/maps` | 保持（作为配置缺失兜底） |
| `scripts/fetch-china-pmtiles.ps1/.sh` | `server/data/maps/china.pmtiles` | `data/maps/china.pmtiles` |
| `scripts/install-map-pack.ps1/.sh` | `server/data/maps` | `data/maps` |
| `scripts/lib/map-pack-probe.ps1` | `server/data/maps` | `data/maps` |
| `scripts/run-dev.ps1` / `dev-desktop.ps1` | 通过探针间接取值 | 随探针默认值生效；输出必须显示 `data/maps` |
| `doc/07` / `doc/16` / 页面文案 | 描述 `server/data/maps` | 统一为"开发态 = 仓库根 `data/maps`；生产态 = `${APP_DATA_DIR}/maps`；相对路径基准 = 进程工作目录" |
| 重复副本 | `server/data/maps/china.pmtiles` 存在 | 删除（需用户确认）；`data/maps/china.pmtiles` 保留 |

### 5.2.3 Acceptance Criteria
- **AC-8.1**：按文档默认方式启动（`scripts/run-dev.ps1`）后，启动日志为 `map.pack-dir=<repo>\data\maps exists=true packs=1`。
- **AC-8.2**：`GET /api/v1/map/packs`（登录态）返回 `china`，`tileType=1`、`minZoom=0`、`maxZoom=8`、`installed=true`。
- **AC-8.3**：`data/maps/china.pmtiles` 存在且 sha256 仍为 `4418db7f...f6827`；`server/data/maps` 下不再存在 `.pmtiles`（目录可留空或删除）。
- **AC-8.4**：`fetch-china-pmtiles`、`install-map-pack`、`map-pack-probe` 三处默认值均为 `data/maps`；脚本结束时打印的"运行期读取路径"与启动日志的绝对路径**完全一致**。
- **AC-8.5**：`MAP_PACK_DIR` 覆盖优先级最高：设置后启动日志、探针输出、脚本写入比对均以该值为准。
- **AC-8.6**：prod 形态：以 `APP_DATA_DIR=<临时目录>` 启动，扫描 `<临时目录>/maps`（不是 `<cwd>/data/maps`）；desktop 形态：无包时不崩溃、走 AC-5 降级。
- **AC-8.7**：单 jar 形态：在仓库根 `java -jar` 命中 `<repo>/data/maps`；在其它 cwd 启动时未命中亦不报错（降级），并可通过 `MAP_PACK_DIR`/`APP_DATA_DIR` 命中。
- **AC-8.8**：文档/配置/脚本/探针/页面文案对"开发态目录"零冲突（沿用 AC-6 的验收方式）。

### 5.2.4 交互流程

```plantuml
@startuml
actor "开发者" as Dev
participant "run-dev.ps1\n(探针)" as Probe
participant "Spring Boot(dev)" as App
participant "MapPackService" as Svc
participant "data/maps" as D1
participant "服务器/桌面 (prod/desktop)" as P

Dev -> Probe : 启动
Probe -> Probe : 解析 MAP_PACK_DIR > data/maps
Probe --> Dev : 打印绝对路径 + 包数量
Dev -> App : spring-boot:run(profile=dev)
App -> Svc : dir()/list()
Svc -> D1 : 扫描 *.pmtiles
D1 --> Svc : china.pmtiles
Svc --> App : packs=[china]
App --> Dev : /api/v1/map/packs 200
P -> Svc : APP_DATA_DIR/maps（不受 dev 改动影响）
@enduml
```

### 5.2.5 异常场景

| 异常 | 触发条件 | 系统行为 | 用户感知 |
| --- | --- | --- | --- |
| 旧环境未迁移 | 开发机只有 `server/data/maps` | 启动日志 `packs=0` + 1 条 WARN | 页面"未检测到瓦片包"；文档给出迁移一行命令 |
| 删除副本后误以为丢包 | 用户只看了 `server/data/maps` | 后端仍命中 `data/maps` | 探针/日志显示真实路径 |
| `APP_DATA_DIR` 被误设 | 生产环境变量缺失/指向错误 | 扫描不到包 | 启动 WARN 明示绝对路径；`MAP_PACK_DIR` 可纠正 |
| 桌面端 cwd 漂移 | sidecar 安装目录 | 无包降级 | 页面提示"地名不可用"，不崩溃 |
| 从其它 cwd 跑单 jar | `java -jar` 在任意目录 | 回落 `./data/maps`=该 cwd | 文档明示；可用绝对路径变量纠正 |

### 5.2.6 风险
- **R-P1（高）**：dev 目录切换导致既有开发环境"包消失"（数据在 `server/data/maps`）。缓解：启动 WARN + 文档迁移说明 + 探针提示（可由用户决定是否提供自动迁移脚本）。
- **R-P2（高）**：误把 `application.yml` 的默认值硬编码为 `./data/maps`，破坏 prod 的 `APP_DATA_DIR` 语义。缓解：AC-8.6 必须独立验证 prod 形态。
- **R-P3（中）**：desktop 若跟随 dev 改仓库相对路径，sidecar 下必然失效。缓解：明确 `application-desktop.yml` **不改**。
- **R-P4（中）**：单 jar 从非仓库 cwd 启动时仍可能"找不到包"，与 v1 相同，但用户可能误判为回归。缓解：AC-8.7 明确"不劣于 v1"，并在文档标注前置条件。
- **R-P5（中）**：删除 65 MB 副本不可逆。缓解：删除前确认 sha256 一致（已具备 E6 证据）；保留 `fetch-china-pmtiles` 可再获取。
- **R-P6（低）**：两处目录长期并存造成"到底读哪个"的排障成本。缓解：AC-8.3 强制单源。

---

## 5.3 新增 `fetch-map-glyphs`：幂等补齐字形分片（AC-9）

### 5.3.1 Why
1. **AC-3 的既有判据已被证伪**：dev 环境下缺失分片返回 **200 + `text/html`**（E9），而 v1 的 V3 判据是"全部 200"，因此把 SPA fallback 当成了成功；真实结果是字形缺失，`map.on('error')` 又静默吞掉，问题被完全掩盖。
2. **分片不完整且未入库**：现仅 8 个分片（E8），实测请求缺口包括 `1536-1791`、`6144-6399`、`7680-7935` 等；`web/public/fonts` 未纳入 git，干净克隆必然缺字体（R3）。
3. **v1 把补片脚本标为"可选"且明确"上游 URL 未验证、不得硬编码"**；本版已实测上游可用且与本地同源（E10），可以给出**已验证**的默认上游，并要求脚本具备"防假成功"校验。

### 5.3.2 What
1. 新增 `scripts/fetch-map-glyphs.ps1` 与 `scripts/fetch-map-glyphs.sh`，默认目标 `web/public/fonts/Noto Sans Regular`。
2. 幂等补齐：已存在且**内容合法**的分片跳过；非法（0 字节/HTML）视为缺失并重下。
3. 目标分片集合由三部分构成：现有合法分片 ∪ **实测缺口集** ∪ 调用方显式指定的区间；仅在显式 `-All` 时才补齐 0~65535 全量。
4. **不硬编码未验证上游**：默认上游必须是本次已验证的地址（E10），并在文档中记录验证方式（与本地 `0-255.pbf` sha256 一致）；任何替换上游都必须带内容校验。
5. 与发布门禁联动：`check-release-artifact.ps1` 的字体断言需从"存在 `0-255.pbf`"升级为"至少 1 个分片存在且首字节非 HTML"，防止把 fallback 产物打进 jar。

**缺口判定规则（业务口径）**
1. 一次"字形请求失败"的判定：响应状态非 2xx，**或** 响应内容类型为 `text/html`，**或** 响应体首字节为 `<`。三者任一成立即视为缺失。
2. 分片命名必须符合 `{256n}-{256n+255}.pbf`（末段 `65280-65535.pbf`）；不符合命名的文件不参与校验。
3. 补片完成后，"实测缺口集"应为空。

### 5.3.3 Acceptance Criteria
- **AC-9.1**：两个脚本存在，默认输出目录为 `web/public/fonts/Noto Sans Regular`；在干净克隆（无任何 pbf）环境下可一键补齐"默认集合"并成功。
- **AC-9.2**：默认上游为已验证地址 `https://protomaps.github.io/basemaps-assets/fonts/Noto Sans Regular/{range}.pbf`；脚本支持显式覆盖上游，且覆盖后仍需通过同样的内容校验。
- **AC-9.3**：幂等：连续执行两次，第二次输出的"新增"数量为 0、"跳过"数量为第一次新增数；已存在分片的 sha256 不变。
- **AC-9.4**：防假成功：把上游指向一个返回 HTML 的地址（如 `http://localhost:5173/fonts/...`）时，脚本必须判定失败、**不落盘**任何 `.pbf`、退出码非 0。
- **AC-9.5**：默认集合执行后，`web/public/fonts/Noto Sans Regular` 至少包含 `0-255`、`1536-1791`、`6144-6399`、`7680-7935` 四个分片，且文件首字节不为 `<`。
- **AC-9.6**：`-All` 模式显式开启时才补齐 0~65535（256 个分片），并在开始前打印预估分片数与体积提示。
- **AC-9.7**：`.ps1` 与 `.sh` 使用同一分片清单与同一校验规则；两者输出字段（新增/跳过/失败/总字节/退出码）一致。
- **AC-9.8**：`check-release-artifact.ps1` 对字体仅断言"至少 1 个合法分片"；把 HTML 伪装成 `.pbf` 打入 jar 时校验必须失败（可用手工构造的坏 jar 验证）。

### 5.3.4 交互流程

```plantuml
@startuml
participant "调用方\n(开发/CI)" as Dev
participant "fetch-map-glyphs" as F
participant "本地字体目录" as Local
participant "已验证上游" as Up

Dev -> F : 执行（默认集合 / -Ranges / -All）
F -> Local : 列出现有分片
Local --> F : 8 个合法分片
F -> F : 计算缺失集 = 默认集合 − 合法分片
loop 每个缺失分片
  F -> Up : GET {range}.pbf
  Up --> F : 200 + octet-stream
  F -> F : 校验类型/首字节/长度
  F -> Local : 原子写入 .pbf
end
F --> Dev : 新增 n / 跳过 m / 失败 k / 总字节 / 退出码
@enduml
```

### 5.3.5 异常场景

| 异常 | 触发条件 | 系统行为 | 用户感知 |
| --- | --- | --- | --- |
| 上游不可达/超时 | 网络受限、限流 | 重试有限次后计入失败，不落盘 | 退出码非 0 + 失败清单；提示改用 `-BaseUrl` 或离线分片包 |
| 上游返回 HTML | 代理/SPA fallback/错误页 | 判定失败，不落盘 | 错误信息明确指出"响应为 HTML，疑似 fallback" |
| 磁盘已存在坏分片 | 历史 fallback 污染 | 视为缺失并覆盖 | 输出"修复 n 个非法分片" |
| 分片命名越界 | 传入非法区间 | 参数校验失败 | 明确提示合法命名规则 |
| 权限不足 | 目录只读 | 立即失败，不写半成品 | 指明目标目录与权限问题 |
| 并发执行 | 两个脚本同时跑 | 允许，但最终文件合法；可能出现重复下载 | 文档建议串行 |

### 5.3.6 风险
- **R-G1（中）**：上游可用性依赖第三方站点（E10 已验证但非 SLA）。缓解：`-BaseUrl` 可换镜像/内网源；离线分片包可作为兜底。
- **R-G2（高）**：若不校验内容类型，会把 200 HTML 存成 `.pbf`，形成"文件存在但地名不显示"的新假象。缓解：AC-9.4 强制负向用例。
- **R-G3（中）**：`-All` 会拉取大量 CJK 分片，体积显著增大（与"65 MB 包不入库"的节制原则冲突）。缓解：默认最小集 + 显式开关 + 体积提示。
- **R-G4（低）**：上游分片版本更新导致与现有 8 个分片不同源（字形微调）。缓解：文档记录"当前 8 个分片与该源 `0-255` sha256 一致"的校验时间与值。
- **R-G5（中）**：`.ps1` 与 `.sh` 行为漂移。缓解：AC-9.7 要求同清单/同字段/同退出码。

---

## 5.4 完成 V7：接口 404 场景的前端独立提示验证（AC-10）

### 5.4.1 Why
`verification.md` 中 V7 标记为"未执行"，理由是"需部署缺少 geo 模块的旧 jar 才能复现；发布物校验已阻断该形态"。这留下一处**验收空洞**：AC-5 要求"无包"与"接口不可用"两种降级提示可区分，而"接口不可用"这一半在页面上从未被真实验证过。

同时，实测发现三个约束使"照搬旧方案"不可行：
1. `GeoController` 没有 `app.map.offline` 条件装配（E11），不能用配置开关造 404。
2. 匿名访问 `/api/v1/map/packs` 返回 401（认证先于路由），必须带登录态才能观察 404 分支。
3. 前端没有 E2E 框架与 `test` 脚本（E12），无法沿用"npm test"式路径。

### 5.4.2 What
1. 定义**可复现、可自动化、不破坏现有环境**的 V7 验证方式：在验证会话内对 `/api/v1/map/packs` 注入 404，不修改产品代码/配置，不重启后端，不改 `MAP_PACK_DIR`。
2. 断言四件事：① 出现且**仅出现 1 条**"地图服务不可用"警告条；② **不出现**"未检测到瓦片包"信息条；③ toast 数量为 0；④ 内置中国底图仍渲染（canvas 存在且尺寸 > 0）。
3. 证据可归档、可重跑（幂等），并明确"与 V6 空目录场景可区分"。
4. 验证脚本不进入产品构建链、不新增生产依赖。

**方案取舍**

| 方案 | 可复现 | 可自动化 | 破坏环境 | 结论 |
| --- | --- | --- | --- | --- |
| 用缺 geo 的旧 jar 复现 | 差（需保留旧产物） | 差 | 需重启/替换后端 | 不采用（且发布门禁已阻断该形态） |
| 后端开关 `app.map.offline=false` | 不可行（无该装配，E11） | — | — | 不可用 |
| 停掉后端造成网络错误 | 可复现 | 可 | 会连带其它接口失败，页面噪声大 | 仅作备选（不是 404 语义） |
| **验证会话内拦截 `/api/v1/map/packs` 并返回 404** | 强 | 强（CDP/浏览器自动控制） | 无（不改代码/配置/端口） | **推荐** |
| 新增前端"故障注入"参数 | 强 | 强 | 会引入产品代码开关 | 不采用（违背"不改业务代码"） |

**推荐实现载体（需求约束）**
- 主选：使用本机已安装的 Chrome/Edge 无头模式 + DevTools 协议，对指定 URL 模式返回 404；登录通过登录页完成（或复用登录接口设置的 refresh cookie）。
- 备选：临时使用 Playwright（`channel: chrome`，不下载浏览器）执行路由拦截；**是否允许引入该验证工具需用户决策**，且不得写入 `web/package.json` 的 dependencies。

### 5.4.3 Acceptance Criteria
- **AC-10.1**：存在一个可重复执行的验证脚本（位置建议 `scripts/verify/`，具体路径由设计阶段确定），默认不参与 `npm run build`、不参与后端启动、不影响发布物。
- **AC-10.2**：场景构造**仅**影响 `/api/v1/map/packs`（含其 query），不影响 `/api/v1/map/clusters`、`/api/v1/map/assets` 与静态资源；验证会话结束后拦截失效。
- **AC-10.3**：断言通过：页面中 `.el-alert`（地图状态区）数量为 1，标题/描述包含"地图服务不可用"与"geo 模块"；**不包含**"未检测到瓦片包"。
- **AC-10.4**：断言通过：页面 toast（`.el-message`）数量为 0；连续刷新 3 次，每次仍为 1 条状态条、0 条 toast。
- **AC-10.5**：断言通过：内置中国底图 canvas 存在且宽高 > 0；与 V6（空目录）截图对比可区分（文案不同）。
- **AC-10.6**：证据归档：截图 `screenshots/map-labels/03-api-404.png` + 断言结果 `screenshots/map-labels/v7-api-404.json`（含时间、URL、拦截规则、断言明细、退出码）。
- **AC-10.7**：脚本在离线环境可运行（只访问本机 5173/8080）；脚本自身退出码 0/非 0 与断言结果一致。
- **AC-10.8**：脚本不得在仓库或证据中留存账号密码/token；如需登录凭据，从环境变量读取或交互输入。

### 5.4.4 交互流程

```plantuml
@startuml
actor "验收者/CI" as QA
participant "V7 验证脚本" as V
participant "无头浏览器" as B
participant "Vite :5173" as FE
participant "Spring Boot :8080" as BE

QA -> V : 执行（可选：账号来自环境变量）
V -> B : 启动（临时 profile，独立端口）
B -> FE : GET /login
B -> BE : POST /api/v1/auth/login（建立会话）
B -> FE : GET /map
V -> B : 仅对 */api/v1/map/packs* 注入 404
FE -> BE : 其它 /api 请求正常
V -> B : 读取 DOM（alert 数/文案/toast 数/canvas）
V -> B : 截图
V --> QA : 断言 JSON + 退出码（0=通过）
V -> B : 关闭浏览器、清理临时 profile
@enduml
```

### 5.4.5 异常场景

| 异常 | 触发条件 | 系统行为 | 用户感知 |
| --- | --- | --- | --- |
| 浏览器不可用 | 未安装 Chrome/Edge | 脚本立即失败并给出明确提示 | 提示安装或改用备选方案 |
| 登录失败 | 账号/密码错误、账号锁定 | 中止，不进入断言 | 明确"登录失败"而非"断言失败" |
| 拦截规则过宽 | 未限定 URL 模式 | 可能拦掉 clusters/assets | 断言 JSON 记录拦截清单；脚本预检规则 |
| 无头 WebGL 不可用 | 环境缺少 GPU/SwiftShader | canvas 尺寸断言失败 | 记录为环境限制，可用有头模式复跑 |
| 端口占用 | 5173/8080 已有其它服务 | 检测并提示，不强行占用 | 明确端口与占用进程提示 |
| 前端文案变更 | 后续改文案 | 断言失败 | 失败信息给出实际文本，便于同步用例 |

### 5.4.6 风险
- **R-V1（中）**：无头浏览器的 WebGL/字体行为与有头模式存在差异，可能影响 canvas 断言。缓解：允许以有头模式复跑一次作为交叉证据。
- **R-V2（中）**：登录流程（JWT 内存 token + refresh cookie + CSRF 豁免范围）可能随版本变化，脚本脆弱。缓解：凭据外部化、失败信息区分"登录失败"与"断言失败"。
- **R-V3（低）**：拦截规则若使用过宽匹配，会把其它接口一起打断，造成错误结论。缓解：AC-10.2 明确边界 + 脚本预检。
- **R-V4（低）**：验证脚本被误纳入构建/CI 阻塞。缓解：AC-10.1 明确"默认不参与"，放置独立目录。
- **R-V5（低）**：若不提供备选载体（Playwright），在浏览器缺失环境下无法验证。缓解：文档记录备选方案与所需前置。

---

## 5.5 既有 AC-1 ~ AC-6 不回归（AC-11）

### 5.5.1 Why
本次 4 项补充需求分别触及"构建环境""包目录""字体资源""前端提示"，都是 AC-1~AC-6 的支撑面；任何一处改动都可能让原有验收结论失效（尤其是 AC-3 的判据本身被修订）。因此必须把"不回归"作为独立交付项，而不是附带说明。

### 5.5.2 What
1. 保留 `spec.md` 的 AC-1~AC-6 原文；**仅**把 AC-3 的判定口径改为"非 HTML 的成功响应"，不改变其业务目标（字形可用）。
2. 重跑 V1~V10，其中 V7 由 AC-10 的自动化脚本产出证据；V3 按新口径采集。
3. 出具 `verification-v2.md`：逐条引用证据，标注"沿用 v1 证据 / 需重新采集"。

### 5.5.3 Acceptance Criteria
- **AC-11.1**：AC-1 通过：默认启动后 `/api/v1/map/packs` 非空且含 `china`（`tileType=1`），启动日志目录为 `<repo>\data\maps`。
- **AC-11.2**：AC-2 通过：`/map` 显示北京、上海、成都、香港、日本、韩国中文地名（截图归档）。
- **AC-11.3**：AC-3 通过（新口径）：`/fonts/Noto Sans Regular/*.pbf` 的响应**不含** `text/html` 200；缺失分片已补齐；Console 无 glyph 相关错误。
- **AC-11.4**：AC-4 通过：`build-single-jar.ps1` 门禁 `exit 0`；jar 含 `com/cloudalbum/geo/**`、`static/fonts/**`（至少 1 个合法分片）、`static/geo/china.json`；`java -jar` 启动后 `/api/v1/map/packs`、`/api/v1/map/clusters` 非 404。
- **AC-11.5**：AC-5 通过：V6（空目录，1 条信息条、0 toast、内置底图）与 AC-10（404，1 条警告条、0 toast）**两者均可独立复现且可区分**。
- **AC-11.6**：AC-6 通过：配置、脚本、探针、doc/07、doc/16、页面文案对"目录基准/开发态目录/生产态目录"的表述一致，且不再出现 `server/data/maps` 作为开发态默认值。
- **AC-11.7**：后端 `mvnw test` 通过（v1 基线 52/52，含新增用例不减少）；前端 `npm --prefix web run build`（含 `vue-tsc --noEmit`）通过。
- **AC-11.8**：**事实澄清**：`web/package.json` 无 `test` 脚本，故 V9 的"前端测试"应明确为 `npm run build`（类型检查 + 构建）；若用户要求真正的单元测试，需单独立项（见开放问题 Q7）。

### 5.5.4 交互流程（回归执行顺序）

```plantuml
@startuml
start
:AC-7 环境可用（mvnw + D:\\maven\\repo 生效）
:AC-8 目录唯一化（data/maps）
:AC-9 字形补齐（默认集合，非 HTML 校验）
:AC-10 V7 自动化（404 注入）
:AC-11 全量回归 V1~V10
if (全部断言通过?) then (是)
  :归档 verification-v2 + 截图/JSON
  stop
else (否)
  :定位失败项（环境/目录/字体/提示/回归）
  :回到对应能力修复后重跑
endif
@enduml
```

### 5.5.5 异常场景

| 异常 | 触发条件 | 系统行为 | 用户感知 |
| --- | --- | --- | --- |
| AC-3 旧证据失效 | 口径收紧后重跑 | 判为"需重新采集"，不判为功能回归 | 明确指出"旧 V3 的 200 是 HTML" |
| 目录切换导致 AC-1 假通过 | 只看接口非空 | 以启动日志绝对路径为准 | 失败信息给出实际路径 |
| 字体补齐后 jar 变大 | 新增分片 | 发布校验仍通过 | 记录体积变化，不触发门禁失败 |
| 前端构建失败 | vue-tsc 报错 | AC-11.7 失败 | 输出 TS 错误清单 |
| V6/V7 证据串味 | 两场景混用同一截图 | 证据 JSON 中记录场景标识 | 要求重跑对应场景 |

### 5.5.6 风险
- **R-R1（中）**：AC-3 口径修订可能被误解为"放宽标准"；实际是收紧（200 且非 HTML）。缓解：文档显式写出"旧判据已证伪"的实测证据（E9）。
- **R-R2（中）**：目录切换会同时影响 doc/07、doc/16、MapView 文案与发布校验，回归面较广。缓解：AC-11.6 + AC-8.8 的一致性验收。
- **R-R3（低）**：新增分片使 jar 体积增加，可能触碰发布体积约定。缓解：默认最小集，体积变化记录到验证文档。
- **R-R4（低）**：V7 自动化脚本依赖浏览器，回归环境不具备时无法执行。缓解：文档记录前置条件与备选载体。

---

# 6. 数据约束

## 6.1 配置键与生效入口

| 名称 | 取值约束 | 生效范围 |
| --- | --- | --- |
| `app.map.pack-dir` | 路径字符串；相对路径按**进程工作目录**解析；默认 `${MAP_PACK_DIR:${APP_DATA_DIR:./data}/maps}` | 后端所有 profile（dev 不得另设 `server/data/maps`） |
| `MAP_PACK_DIR` | 绝对或相对路径；优先级最高；相对路径同样按进程工作目录解析 | 后端、探针、fetch/install 脚本 |
| `APP_DATA_DIR` | 目录前缀；生产与桌面数据根 | 后端 prod/desktop，间接决定包目录 |
| Maven `localRepository` | 必须是绝对路径（建议 `D:\maven\repo`）；只能出现在**用户级** `settings.xml` 或命令行属性 | mvnw / mvn / IDE |
| `-Dmaven.repo.local` | 绝对路径；显式兜底，覆盖 settings | 单次构建 |

## 6.2 脚本对外契约

| 脚本 | 参数（约束） | 输出（必须包含） | 退出码 |
| --- | --- | --- | --- |
| `fetch-map-glyphs.ps1` / `.sh` | `-BaseUrl`（默认已验证地址）、`-Ranges`（逗号分隔的合法区间）、`-All`（布尔）、`-Force`（覆盖非法/旧文件）、`-DryRun`（只检查） | 新增/跳过/失败/缺失清单、总字节、目标绝对路径 | 0 全成功；非 0 有失败 |
| `fetch-china-pmtiles.ps1` / `.sh` | `-Out` 默认 `data/maps/china.pmtiles` | 写入绝对路径、与运行期读取路径一致性结论 | 0/non-0 |
| `install-map-pack.ps1` / `.sh` | `-PackDir` 默认 `data/maps` | 目标绝对路径、sha256、与运行期一致性结论 | 0/non-0 |
| `map-pack-probe.ps1` | `-PackDir` 默认 `data/maps` | `Dir`（绝对路径）、`Count` | 0 |
| `check-release-artifact.ps1` | `-Jar` 默认 `server/target/cloudalbum-server-0.1.0.jar` | 缺失条目清单；字体分片合法性 | 1 缺条目；2 jar 不存在 |
| V7 验证脚本（新增） | `-BaseUrl`（默认 `http://localhost:5173`）、`-ApiBase`（默认 `http://localhost:8080`）、凭据来自环境变量 | 断言明细 JSON、截图路径 | 0 通过；非 0 失败 |

## 6.3 文件与目录约束

1. **`.m2`**：必须是目录；不得为文件；`%USERPROFILE%\.m2\settings.xml` 若存在必须为合法 XML。
2. **备份**：`.m2.broken-20261117` 为 0 字节文件，仅作证据；不得作为恢复来源。
3. **本地仓库**：`D:\maven\repo` 必须存在且可写；不得依赖盘符相对路径。
4. **瓦片包**：`data/maps/*.pmtiles` 为唯一开发态读取源；`server/data/maps` 下不得再出现 `.pmtiles`。
5. **字形分片**：文件名严格匹配 `^(\d+)-(\d+)\.pbf$`，`start % 256 == 0`，`end == min(start+255, 65535)`；文件内容不得以 `<` 开头。
6. **证据产物**：`screenshots/map-labels/03-api-404.png`、`screenshots/map-labels/v7-api-404.json`；不得包含凭据。
7. **版本控制**：`data/`、`server/data/`、`web/dist/` 保持忽略；`web/public/fonts/**` 是否入库由既有 Q3 决策（建议入库），但**不因本版改变**。

## 6.4 日志与证据字段约束

| 字段/标识 | 用途 | 稳定性 |
| --- | --- | --- |
| `map.pack-dir=<abs> exists=<bool> packs=<n>` | 启动自检 | 稳定（AC-8.1 判据） |
| `新增/跳过/失败/总字节` | 补片脚本输出 | 稳定（AC-9.7 判据） |
| 断言 JSON 字段：`scenario/url/status/alertCount/alertText/toastCount/canvas/screenshot/exitCode` | V7 证据 | 稳定（AC-10.6 判据） |

---

# 7. 验收总表

| AC | 主题 | 关键判据 | 证据形态 |
| --- | --- | --- | --- |
| AC-7.1~7.6 | Maven 环境与仓库迁移 | `settings.localRepository=D:\maven\repo`；mvnw 构建成功；回滚可用 | 命令输出 + 构建日志 |
| AC-8.1~8.8 | 瓦片包唯一化 | 启动日志 `data\maps`、sha256 不变、单源、prod/desktop/单 jar 兼容 | 日志 + curl + 文档对照表 |
| AC-9.1~9.8 | 字形补齐 | 幂等、HTML 拒绝、默认集合含 3 个缺口分片、双脚本同构 | 脚本输出 + 目录清单 + 坏 jar 负向用例 |
| AC-10.1~10.8 | V7 验证 | 1 条警告条 / 0 toast / canvas 存在 / 与 V6 可区分 / 可重跑 | 截图 + JSON + 退出码 |
| AC-11.1~11.8 | 既有不回归 | AC-1~AC-6 逐条通过（AC-3 新口径）、后端测试与前端构建通过 | `verification-v2.md` 索引 |

---

# 8. 实施与验证顺序（供设计/任务阶段参考）

1. 先做 AC-7（构建环境），否则后续脚本改动无法编译验证。
2. 再做 AC-8（目录唯一化），并同步探针/脚本/文档，随后重跑 V1/V6/V8。
3. 再做 AC-9（字形补齐 + 校验），随后按新口径重跑 V3，并重跑单 jar 门禁（AC-4）。
4. 再做 AC-10（V7 自动化），产出 404 场景证据。
5. 最后 AC-11 全量回归，出具 `verification-v2.md`。

---

# 9. 开放问题（需用户决策）

| 编号 | 问题 | 备选 | 默认建议 |
| --- | --- | --- | --- |
| Q7-1 | Maven 仓库地址的生效方式 | A. 用户级 `settings.xml`（推荐）；B. 构建脚本统一加 `-Dmaven.repo.local`；C. `.mvn/maven.config`；D. `MAVEN_OPTS` | **A + B 兜底**（C 在当前 cwd 组合下不稳定，D 全局污染） |
| Q7-2 | 是否删除 `server/data/maps/china.pmtiles` | A. 删除（sha256 已证一致）；B. 保留但不再读取 | **A**（需显式确认后执行） |
| Q7-3 | `.m2.broken-20261117`（0 字节）如何处置 | A. 保留作证据；B. 归档后删除 | **A** |
| Q7-4 | 字形补齐范围 | A. 默认最小集（现有 + 实测缺口 + 显式 `-Ranges`）；B. `-All` 全量 0~65535 | **A**（避免体积与入库压力） |
| Q7-5 | V7 验证载体 | A. 无头 Chrome/Edge + CDP（零新增依赖）；B. `npx playwright`（需下载/安装，但不进产品依赖） | **A**；B 作为备选 |
| Q7-6 | AC-3 判定口径收紧是否认可 | A. 认可（200 且非 HTML 才算成功）；B. 保持旧口径 | **A**（旧口径已被 E9 证伪） |
| Q7-7 | 是否提供 dev 目录自动迁移 | A. 仅告警 + 文档一行命令；B. 脚本自动移动/复制 | **A**（B 涉及 65 MB 写入，需额外确认） |
| Q7-8 | 前端是否补 `test` 脚本 | A. 不补，V9 前端口径 = `npm run build`；B. 引入 vitest 并补最小用例 | **A**（本版不扩张范围） |