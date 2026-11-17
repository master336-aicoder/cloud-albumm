---
feature_ids: [F-MAP-01]
related_features: [F-MAP-01]
topics: [maven, pmtiles, glyphs, config, verification]
doc_kind: design-v2
created: 2026-11-17
spec: ./spec-v2.md
baseline_design: ./design.md
baseline_tasks: ./tasks.md
baseline_verification: ./verification.md
---

# F-MAP-01 实现方案设计 v2：运行环境恢复、瓦片包唯一化、字形补齐与 V7 验证

> Status: design-v2（增量设计，不替换 `design.md`）
> 依据：`spec-v2.md` 的 AC-7 ~ AC-11；`spec.md` 的 AC-1 ~ AC-6 **全部保留**（AC-3 仅收紧判定口径）。
> 范围声明：本文档只描述技术设计与文件级改动，不含业务代码实现；`MapPackService` / `GeoController` / 地图渲染逻辑契约均不变。

## 结论速览

1. **Maven 问题的真正病灶不是 `.m2` 被损坏，而是"生效入口不匹配"**：`.m2` 已是目录（实测），但 `mvnw` 运行的是 wrapper 下载的 **Maven 3.10.0**，它**不读** `M2_HOME`（3.6.3）的 `conf/settings.xml`。本次实测 `help:evaluate -Dexpression=settings.localRepository` 输出 `C:\Users\Administrator\.m2\repository`，证明 `D:\maven\repo` 对 mvnw **当前完全未生效**。因此主方案是**用户级 `%USERPROFILE%\.m2\settings.xml`** + 构建脚本 `-Dmaven.repo.local` 兜底。
2. **瓦片包的唯一化前提已具备**：两处文件同为 64,937,232 B、sha256 同为 `4418db7f…f6827`（字节级一致）。dev 默认目录改为仓库根 `data/maps` 后，`server/data/maps` 副本可删。**关键风险**：`MapPackService.dir()` 有 `createDirectories` 副作用，`cwd=server` 的构建/测试路径会把 `server/data/maps` 重建为空目录 → 验收口径必须写成"该目录下无 `*.pmtiles`"，而非"目录不存在"。
3. **字形脚本不能照抄 v1 的示意 URL**：仓库内**没有任何**既有下载来源记录（grep 全仓仅 `spec-v2` E10 与 `design.md` 的示意片段）。唯一可确认的事实是：本次复核本地 `0-255.pbf` 的 sha256 = `62c6d49b…b397`，与 spec-v2 E10 记录的"该上游下载结果"一致 → 只能作为**锚点**使用。故脚本内置**锚点哈希校验**，不匹配即拒绝该源；离线时改走 `-FromJar` / `-FromDir` 从已构建产物或本地文件补齐。
4. **V7 可零依赖自动化**：Node 26 内置 `fetch` + `WebSocket`，可直接用 CDP。用 `Fetch.enable` 只对 `/api/v1/map/packs`（列表接口，不含 `*.pmtiles`）`fulfillRequest` 404，登录走"页面上下文 `fetch('/api/v1/auth/login')` + refresh cookie"，**不改代码、不改配置、不重启后端、不留开关**。
5. **AC-3 口径必须改判据**：dev 下缺失分片返回 `200 text/html`（Vite SPA fallback），旧判据"全 200"是假通过。新判据 = `200 且 Content-Type 非 text/html 且首字节非 0x3C`。

---

# 一、需求与存量功能关系分析

## 1.1 需求功能与存量功能对比

### 1.1.1 已实现功能

| 需求功能 | 存量功能 | 代码位置 | 匹配度 |
| --- | --- | --- | --- |
| `.m2` 为目录且可从 wrapper 运行 | `.m2/` 已重建为目录，含 `repository/`、`wrapper/dists/apache-maven-3.10.0/`；`mvnw -v` 实测输出 3.10.0 | `C:\Users\Administrator\.m2\`（文件系统，非仓库内） | 100% |
| wrapper 发行版锁定 | `wrapperVersion=3.3.4`、`distributionUrl=…/apache-maven-3.10.0-bin.zip` | `server/.mvn/wrapper/maven-wrapper.properties:1-3` | 100% |
| 启动自检打印绝对路径与包数 | `ApplicationReadyEvent` 监听；`map.pack-dir={} exists={} packs={}` + 逐包 INFO + 空列表 1 条 WARN | `server/src/main/java/com/cloudalbum/geo/service/MapPackStartupReporter.java:28-48` | 100% |
| 扫描目录绝对化与目录自愈 | `dir()` = `Path.of(packDir).toAbsolutePath().normalize()` + `createDirectories`（吞异常） | `server/src/main/java/com/cloudalbum/geo/service/MapPackService.java:38-49` | 100% |
| 扫描失败带目录日志 | `log.warn("map.packs scan failed dir={}", dir, e)` | 同上 `:70-72` | 100% |
| 前端三态提示（none/api/empty） | `packsError` 三态 + 互斥 `el-alert` 分支（warning 含"地图服务不可用…geo 模块"，info 含"未检测到瓦片包"） | `web/src/views/map/MapView.vue:31`、`:79-88`、`:412-429` | 100% |
| 非 2xx 不弹全局 toast | `geoApi.packs()` 传 `silent: true`；拦截器 `showError` 遇 `silent` 直接返回 | `web/src/api/modules/geo.ts:47-49`、`web/src/api/http.ts:133-137` | 100% |
| 发布物门禁（geo + 静态资源 + 至少 1 个字体分片） | `check-release-artifact.ps1` 断言 4 个必需条目 + `static/fonts/*/*.pbf` 数量 > 0 且长度 > 0 | `scripts/check-release-artifact.ps1:21-34` | 75%（字体断言未校验"是否 HTML 伪装"） |
| 构建脚本已接入门禁与 clean 构建 | `build-single-jar.ps1:15-19`、`build-sidecar.ps1:19-32` | 同左 | 100% |
| dev 启动探针（只读） | `Get-MapPackSummary` / `Write-MapPackSummary`，`run-dev.ps1:5-6`、`dev-desktop.ps1:16-17` 复用 | `scripts/lib/map-pack-probe.ps1:1-35` | 75%（默认目录为 `server/data/maps`，需改） |
| 启动探针与接口返回的包元数据 | `list()` → `describe()` 解析 header（tileType/minZoom/maxZoom/bbox/sha256） | `MapPackService.java:76-103` | 100% |

### 1.1.2 需要扩展的功能

| 需求功能 | 存量功能 | 差异说明 | 扩展方向 |
| --- | --- | --- | --- |
| Maven 本地仓库 = `D:\maven\repo` 且对 mvnw 生效 | `%USERPROFILE%\.m2\settings.xml` **不存在**；`M2_HOME` 的全局 settings 第 55 行写了 `<localRepository>D:\maven\repo</localRepository>`，但对 wrapper 发行版无效 | **输入差异**：写配置的位置与实际读取的位置不是同一个文件（E3/E4）。实测 mvnw 有效仓库 = `C:\Users\Administrator\.m2\repository` | 新建用户级 `settings.xml`（唯一自动生效入口）；脚本以 `MAVEN_REPO_LOCAL`（默认 `D:\maven\repo`）追加 `-Dmaven.repo.local` 兜底 |
| 开发态默认包目录 = 仓库根 `data/maps` | `application-dev.yml:11` 覆盖为 `${MAP_PACK_DIR:./server/data/maps}`；`application.yml:71-74` 已是 `${MAP_PACK_DIR:${APP_DATA_DIR:./data}/maps}` | **取值差异**：同一语义两种默认值；dev 指向 `server/data/maps`，全局指向 `${APP_DATA_DIR:./data}/maps` | 删除 `application-dev.yml` 的 `app.map` 覆盖键，令 dev 继承全局单一取值（cwd=仓库根 ⇒ `<repo>/data/maps`） |
| 探针 / 下载 / 安装脚本默认目录与运行期同源 | 探针 `server/data/maps`（`lib/map-pack-probe.ps1:8`）；`fetch-china-pmtiles.ps1:9` / `.sh:10` 默认 `server/data/maps/china.pmtiles`；`install-map-pack.ps1:10` / `.sh:8` 默认 `server/data/maps` | **路径差异**：三处脚本 + dev 配置 + 文档各有一套取值 | 统一改为"`MAP_PACK_DIR` > `${APP_DATA_DIR:-./data}/maps`（相对仓库根）> 无包降级"，四处脚本同步 |
| 运行期路径比对告警 | `fetch-china-pmtiles` 与 `install-map-pack` 末尾已与"运行期目录"比对告警，但运行期默认值仍是 `server/data/maps` | **判据差异**：比对基准随默认值一起漂移，告警永远"看起来一致" | 比对基准函数化（与探针共用同一解析逻辑），默认值改为 `${APP_DATA_DIR:-./data}/maps` |
| 字体分片自举与合法性 | 目录内有 8 个分片（736 KB），**无任何生成/下载脚本**；`.gitignore` 未忽略（可入库） | **可复现性差异**：干净克隆必缺字体；`web/dist` 无字体 ⇒ jar 无字体 ⇒ 地名不显示 | 新增 `fetch-map-glyphs.ps1/.sh`（默认最小集 + 锚点校验 + 双校验落盘）；门禁升级为"分片内容合法" |
| 发布门禁的字体断言 | `check-release-artifact.ps1:33-34` 只判断 `Length > 0` | **语义差异**：HTML 伪装成 `.pbf` 也能过门禁（长度 > 0） | 增加"读首字节 ≠ `<`(0x3C) 且长度 ≥ 1024"判定，输出分片计数 |
| V7（接口 404）验证 | `verification.md` 记为"未执行"；前端 `api` 分支代码已就绪但从未被真实触发 | **验证手段缺失**：无法用配置开关造 404（`GeoController` 无 `app.map.offline` 条件装配），匿名访问返回 401 | 新增 `scripts/verify/v7-api-404.mjs`：CDP `Fetch.enable` 仅拦截列表接口返回 404，断言 1 条警告条 / 0 toast / canvas 存在 |
| AC-3 判定口径 | v1 V3 判据 = "请求全部 200"；实测缺失分片为 `200 text/html` | **判据错误**：SPA fallback 造成假通过 | V3/V19 判据改为 `200 且 Content-Type 非 text/html 且首字节非 0x3C` |
| 文档目录表述 | `doc/16:209/214/282` 与 `doc/07:1330-1336` 描述 dev=`server/data/maps`；`doc/16:38` 给出 `cd server && ./mvnw` 的 cwd=server 构建命令 | **口径差异**：文档同时承担"dev 目录"与"相对基准"两种含义，且未说明 cwd 变化的影响 | 统一为"相对基准 = 进程工作目录；dev=`<repo>/data/maps`；prod=`${APP_DATA_DIR}/maps`；desktop 不变"；补 Maven 生效入口说明 |

### 1.1.3 需要新增的功能或接口

**A. Maven 环境（无运行时代码，纯配置 + 脚本参数）**
- 用户级 `settings.xml`：唯一自动生效入口，绝对路径 `D:\maven\repo`。
- 构建脚本兜底参数：`-Dmaven.repo.local=<repo>`，来源 `MAVEN_REPO_LOCAL`（默认 `D:\maven\repo`），作用于 `run-dev` / `dev-desktop` / `build-single-jar` / `build-sidecar` 四个调用点。输入=环境变量；输出=额外 CLI 参数；不改变构建语义。

**B. 瓦片包唯一化（配置 + 脚本 + 可预演的删除工具）**
- 配置：删除 `application-dev.yml` 的 `app.map` 覆盖键（继承 `application.yml`）。
- 脚本：`fetch-china-pmtiles`、`install-map-pack`、`map-pack-probe` 默认目录改为 `${APP_DATA_DIR:-./data}/maps`（相对仓库根）。
- 新增 `scripts/prune-duplicate-map-packs.ps1`：对"主目录 + 候选重复目录"逐文件算 sha256，默认 `-DryRun` 只打印，`-Apply` 才删除；删除前要求主副本存在且哈希一致。输入=`-Primary`（默认 `data/maps`）、`-Duplicate`（默认 `server/data/maps`）；输出=比对表、dry-run 结论、删除清单；退出码 0=一致或已删除，1=哈希不一致（拒绝删除）。

**C. 字形补齐（两个同构脚本）**
- `fetch-map-glyphs.ps1` / `.sh`：输入=输出目录、BaseUrl、区间集合、`-All`、`-Force`、`-DryRun`、`-FromJar`/`-FromDir`；输出=固定字段统计 + 退出码；副作用=原子写 `.pbf`。
- 门禁增强：`check-release-artifact.ps1` 对字体分片做"内容合法性"判定（首字节/长度）。

**D. V7 验证（独立目录、非构建链）**
- `scripts/verify/v7-api-404.mjs`：输入=baseUrl/apiBase/凭据（env）/调试端口；输出=`screenshots/map-labels/03-api-404.png` + `v7-api-404.json` + 退出码；副作用=临时浏览器进程与临时 profile（退出即清理）。

> 依赖关系：C 依赖 A（构建需可运行）与 B（dev 起服可验证）；D 依赖 B+C（需要"有包"的正常态作为对照）；AC-11 回归依赖 A~D 全部完成。

## 1.2 存量功能详细分析

### 1.2.1 Maven 配置解析链（决定性事实）

| 维度 | 现状 | 设计约束 |
| --- | --- | --- |
| 执行入口 | `server/mvnw.cmd` → PowerShell 片段解析 `maven-wrapper.properties` → 使用 `%USERPROFILE%/.m2/wrapper/dists/apache-maven-3.10.0/<hash>/bin/mvn` | 不得改 wrapper 版本（改动会触发重新下载） |
| settings 读取顺序 | 命令级 `-s` > 用户级 `%USERPROFILE%\.m2\settings.xml` > 全局 `$M2_HOME/conf/settings.xml`；**用户级与全局是合并关系，用户级优先** | 新建用户级 settings **不会**丢弃全局 settings 里的 mirror/profile；只需写 `localRepository` |
| 实测有效值 | `help:evaluate -Dexpression=settings.localRepository -DforceStdout` → `C:\Users\Administrator\.m2\repository` | AC-7.3 逐字对齐该命令的输出 |
| 属性覆盖 | 命令行 `-Dmaven.repo.local=` 优先级高于 settings | 兜底手段必须能被 `help:evaluate` 同样观测到 |
| 约束 | `localRepository` 必须是绝对路径；相对路径会被解释为相对 `user.dir`，在多 cwd 场景不可解释 | settings 内**只允许**写 `D:\maven\repo`；禁止相对路径 |

### 1.2.2 包目录解析链与探针

- 解析链（dev）：`MAP_PACK_DIR`（环境变量）→ `app.map.pack-dir`（profile 覆盖）→ `application.yml` 默认 `${APP_DATA_DIR:./data}/maps` → 注解兜底 `./data/maps`（`MapPackService:38`）。
- 相对基准：`Path.of(packDir).toAbsolutePath()` 以 **`user.dir`（进程工作目录）** 为基准；`run-dev.ps1:3` 固定 `Set-Location $root`，故 dev 下基准 = 仓库根。
- 探针（`scripts/lib/map-pack-probe.ps1`）与后端**各自实现**了默认值（探针第 8 行、yml 第 74 行），两者只有"碰巧一致"的约束，没有共享解析函数——这是本需求要消除的漂移点。
- 副作用：`dir()` 无条件 `createDirectories`，因此"目录存在"不能作为"包已安装"的判据；必须用 `packs` 数量与 `exists` 组合。
- cwd 敏感性：同一配置文件在 `cwd=<repo>` 与 `cwd=<repo>/server` 下解析到**两个不同目录**。`doc/16:38` 的 `cd server && ./mvnw … package` 正是 cwd=server 的官方路径之一。

### 1.2.3 字体分片与发布门禁

- 分片命名：`{256n}-{256n+255}.pbf`（末段 `65280-65535`）；本地 8 个分片均为合法命名，首字节实测全部为 `0x0A`（protobuf field tag），长度 64,220–127,726 B。
- 同源性：本地 `0-255.pbf` sha256 = `62c6d49b15fa836eb6aa45e259c7ca6762f44b011b09e47776efbe4a6db1b397`，与 spec-v2 E10 记录一致 → 可作为"上游同源锚点"。
- 请求路径：dev 由 Vite 静态服务 `web/public/fonts/**`；prod 由 jar 内 `classpath:/static/fonts/**`。两者都是**构建产物**，缺失时 dev 表现为 `200 text/html`（fallback），prod 表现为 `401/404`。
- 门禁：现有断言只要求"至少 1 个 pbf 且长度 > 0"，无法识别 HTML 伪装；且不校验命名合法性。
- 约束：`web/public/fonts` 未被 `.gitignore` 忽略（可入库），因此脚本补齐的分片不会被 git 排除。

### 1.2.4 前端提示与 404 语义

- 三态真实来源：`packs()` 非 2xx → axios 拒绝 → `toApiError` 归一并 `silent` 静默 → `loadPacks` 置 `api`；200 + `[]` → `empty`；有包 → `none`。
- 401 特殊路径：拦截器遇到 401 会先尝试 `refreshSession()`；refreshed 成功后**重放原请求**（`http.ts:152-171`）。因此 V7 必须保证登录态有效，否则观察到的是 "401 → refresh → 仍失败 → 401 分支"，而非 404 分支。
- `__map` 调试句柄仅在 `import.meta.env.DEV` 注入（`MapView.vue:226-228`），V7 断言 canvas 时可用 DOM 选择器，不依赖该句柄。
- 认证先于路由：`SecurityConfig.anonymousEndpoints()` 只放行 `/api/v1/map/packs/*.pmtiles`（注意是**带 `.pmtiles` 的字节接口**，`MapView.vue:86` 处），**不放行** `/api/v1/map/packs` 列表接口 → 匿名 401。
---

# 二、增量设计方案

## 2.1 实现模型

### 2.1.1 上下文视图

```plantuml
@startuml
skinparam componentStyle rectangle
left to right direction

actor "开发者" as Dev
actor "验收者/CI" as QA
component "mvnw.cmd\n(wrapper 3.3.4)" as W
component "Maven 3.10.0\n(wrapper dists)" as M
component "用户级 settings.xml\n%USERPROFILE%\\.m2\\settings.xml" as S
database "本地仓库\nD:\\maven\\repo" as Repo
component "Spring Boot :8080\ndev profile" as App
database "瓦片包唯一源\n<repo>/data/maps" as Maps
component "Vite dev :5173\nweb/public/fonts" as Vite
component "字形上游(锚点已验)\nprotomaps.github.io" as Glyph
component "无头 Edge\n(临时 profile + CDP)" as Browser

Dev --> W : 构建/测试（可选 -Dmaven.repo.local 兜底）
W --> M : 启动 wrapper 发行版
M --> S : 读取用户级 settings
S --> Repo : localRepository=D:\\maven\\repo
Dev --> App : run-dev.ps1（cwd=仓库根）
App --> Maps : 扫描 *.pmtiles（相对 cwd）
QA --> Vite : /fonts/**、/api 代理
Browser --> Vite : 页面与字体请求
QA --> Browser : CDP Fetch 注入 404（仅列表接口）
Dev --> Glyph : fetch-map-glyphs（锚点校验后落盘）
@enduml
```

通信频率：`App → Maps` 每次列表调用扫描一次（进页/刷新）；`Browser → Vite` 字体请求在 symbol 层首次渲染时集中发起（数条）；CDP 注入仅在 V7 会话内生效。

### 2.1.2 服务/组件总体架构（本次增量部分）

```plantuml
@startuml
skinparam componentStyle rectangle

package "配置（唯一事实源）" {
  [application.yml\napp.map.pack-dir] as CfgMain
  [application-dev.yml\n(删除 app.map 覆盖)] as CfgDev
  [application-desktop.yml\n(不改)] as CfgDesk
  [%USERPROFILE%\\.m2\\settings.xml\nlocalRepository] as CfgMvn
}

package "脚本" {
  [lib/maven-env.ps1\n(新增: 兜底参数)] as MvnEnv
  [lib/map-pack-probe.ps1\n(默认值改为 APP_DATA_DIR 基准)] as Probe
  [fetch-china-pmtiles.ps1/.sh] as FetchPack
  [install-map-pack.ps1/.sh] as InstallPack
  [fetch-map-glyphs.ps1/.sh\n(新增)] as Glyphs
  [prune-duplicate-map-packs.ps1\n(新增, dry-run 默认)] as Prune
  [check-release-artifact.ps1\n(字体断言升级)] as Gate
  [verify/v7-api-404.mjs\n(新增, 独立于构建)] as V7
}

package "后端（不改契约）" {
  [MapPackService] as Svc
  [MapPackStartupReporter] as Reporter
  [GeoController /map/packs] as Ctrl
}

CfgMain --> Svc
CfgDev --> Svc : 继承，无覆盖键
CfgDesk --> Svc : 保持 APP_DATA_DIR 语义
CfgMvn --> MvnEnv : 主生效入口
MvnEnv --> FetchPack : 构建上下文
Probe --> Svc : 同一解析优先级
FetchPack --> Probe
InstallPack --> Probe
Glyphs --> Gate : 分片合法性口径共享
Prune --> Svc : 只比对文件系统
V7 --> Ctrl : 仅会话内注入 404
Reporter --> Svc
@enduml
```

依赖频率与方向约束：
- `Probe` / `FetchPack` / `InstallPack` **只允许**通过同一个解析函数得到运行期目录（禁止各自硬编码第二套默认值）。
- `Glyphs` 与 `Gate` 共享"分片合法性"判定（命名 + 长度 + 首字节），避免"脚本认为合法、门禁认为不合法"的双口径。
- `V7` 不进入 `npm run build`、不进入后端启动链、不新增 `web/package.json` 依赖。

### 2.1.3 实现设计文档

#### A. Maven 生效链（含判据观测点）

```plantuml
@startuml
start
:开发者执行 build/test 脚本;
:lib/maven-env.ps1 解析 MAVEN_REPO_LOCAL
（未设置则默认 D:\\maven\\repo）;
if (settings.xml 存在且 localRepository 合法?) then (是)
  :Maven 读取用户级 settings → D:\\maven\\repo;
else (否)
  :Maven 回落 .m2/repository（AC-7.3 将失败）;
endif
if (命令行附加 -Dmaven.repo.local) then (是)
  :命令行属性覆盖 settings（同值时无差异）;
endif
:Maven 解析依赖 → BUILD;
:观测点 help:evaluate settings.localRepository;
stop
@enduml
```

| 分支 | 触发条件 | 处理策略 |
| --- | --- | --- |
| 主路径 | settings.xml 存在、值为绝对路径 | 直接生效；`help:evaluate` 输出 `D:\maven\repo` |
| 兜底路径 | settings 缺失 / 服务账户 `user.home` 不同 / CI | 脚本追加 `-Dmaven.repo.local`，不依赖 `user.home` |
| 失败路径 | `D:\maven\repo` 不存在或只读 | 构建报"仓库不可写/无法解析依赖"，文档给出盘符与权限检查项 |
| 回滚路径 | 删除 settings.xml 中 `localRepository` 行 | 有效仓库回到 `.m2/repository`，构建仍可成功（AC-7.6） |

#### B. 包目录解析（统一优先级，四处共用）

```
MAP_PACK_DIR（绝对或相对 cwd）
  > ${APP_DATA_DIR:-./data}/maps（相对 cwd；dev 的 cwd = 仓库根）
  > 无包降级（不报错）
```

| 形态 | 解析结果（cwd=仓库根） | 说明 |
| --- | --- | --- |
| dev（`run-dev.ps1`） | `<repo>/data/maps` | 与 prod 同源表达式，仅 cwd 不同 |
| prod（`run-prod.ps1`，`APP_DATA_DIR=<repo>/data`） | `<repo>/data/maps` | `APP_DATA_DIR` 语义不变 |
| desktop（sidecar） | `<APP_DATA_DIR:./data>/maps`（相对 sidecar cwd） | `application-desktop.yml` **不改** |
| 单 jar（任意 cwd） | `<cwd>/data/maps` | 与 v1 一致（不劣化），可用 `MAP_PACK_DIR` 纠正 |
| cwd=server（`doc/16:38` 的 `cd server && ./mvnw`） | `<repo>/server/data/maps` | 见 2.5.2 的测试适配 |

#### C. 字形补齐状态机（单分片粒度）

```plantuml
@startuml
start
:枚举目标区间（默认 11 个 / -All 256 个 / -Ranges 显式）;
while (还有未处理区间?) is (有)
  if (目标文件存在且合法?) then (是)
    :skipped++;
  else (否)
    if (-DryRun?) then (是)
      :planned++;
    else (否)
      :下载到 .pbf.part;
      if (状态码==200 且 Content-Type 非 html 且首字节∈{0x0A,0x1A}?) then (是)
        :Move .part → .pbf（原子替换）;
        :added++;
      else (否)
        :删除 .part;
        :failed++（记录原因）;
      endif
    endif
  endif
endwhile
:输出 target/planned/added/skipped/failed/bytes;
if (failed>0?) then (是)
  :exit 1;
else (否)
  :exit 0;
endif
stop
@enduml
```

失败回滚语义：**逐分片事务**——单个分片失败不影响其它分片；任何失败都不得覆盖已有合法文件；`.part` 临时文件在失败与中断时删除；重复执行即为重试（幂等）。

#### D. V7 会话隔离

```plantuml
@startuml
start
:创建临时 user-data-dir + 独立调试端口;
:启动无头 Edge → 连接 CDP;
:Fetch.enable（仅 */api/v1/map/packs）;
:页面内登录（写 refresh cookie，token 仅内存）;
:navigate /map（正常态请求可放行）;
:reload ×3 → 每轮断言 + 计数;
:截图 + 写 JSON;
:Fetch.disable → 关闭浏览器 → 删除临时 profile;
stop
@enduml
```

隔离承诺：不写仓库配置、不改端口、不重启后端、不持久化任何凭据；拦截随浏览器进程退出而消失（即使异常退出，也不影响后续正常验证，因为拦截规则只存在于该会话）。
## 2.2 接口设计

### 2.2.1 总体设计

| 分类 | 契约 | 稳定性 | 变更策略 |
| --- | --- | --- | --- |
| 构建配置契约 | `%USERPROFILE%\.m2\settings.xml` 的 `localRepository` | 稳定（机器级） | 只允许一个键；值必须绝对路径 |
| 构建脚本契约 | `MAVEN_REPO_LOCAL`（可选）→ `-Dmaven.repo.local` | 实验 | 新增可选参数，不改变默认构建行为（同值时零差异） |
| 运行期配置契约 | `app.map.pack-dir` / `MAP_PACK_DIR` / `APP_DATA_DIR` | 稳定 | 键名与表达式不变；仅删除 dev 的覆盖键（等价于继承） |
| 脚本 CLI 契约 | `fetch-china-pmtiles`、`install-map-pack`、`map-pack-probe`、`prune-duplicate-map-packs`、`fetch-map-glyphs` | 稳定 | 只改默认值，不改参数名/语义 |
| 脚本输出契约 | `field=value` 固定字段 + 退出码 | 实验（供人读与 CI grep） | 字段名稳定，新增只追加 |
| 发布门禁契约 | `check-release-artifact.ps1` 退出码 `0/1/2` | 稳定 | 断言增强（更严），不改变退出码语义 |
| 验证证据契约 | `v7-api-404.json` 字段集合 | 实验 | 字段只追加，不改名 |
| HTTP 契约 | `/api/v1/map/*`、`/fonts/**` | 稳定 | **本次零变更**（V7 仅在会话内注入状态码） |

### 2.2.2 接口清单

#### ① Maven 用户级配置：`%USERPROFILE%\.m2\settings.xml`（新增）

```xml
<?xml version="1.0" encoding="UTF-8"?>
<settings xmlns="http://maven.apache.org/SETTINGS/1.2.0"
          xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
          xsi:schemaLocation="http://maven.apache.org/SETTINGS/1.2.0 https://maven.apache.org/xsd/settings-1.2.0.xsd">
  <!-- 唯一自动生效入口：wrapper 发行版（3.10.0）与系统 mvn（3.6.3）都会读取本文件。
       禁止写相对路径；禁止在本文件之外的“自动生效”位置重复定义 localRepository。 -->
  <localRepository>D:\maven\repo</localRepository>
</settings>
```

- **业务说明**：让 mvnw 真正使用 `D:\maven\repo`（当前实测仍为 `.m2\repository`）。
- **前置条件**：`%USERPROFILE%` = `C:\Users\Administrator`（实测成立）；`.m2` 为目录（实测成立）。
- **后置条件**：`help:evaluate` 输出 `D:\maven\repo`；构建产物写入该仓库。
- **异常映射**：路径不存在 → Maven 自动创建（若盘符/权限不足则构建失败并报错）；XML 非法 → Maven 启动报 `settings.xml` 解析错误。
- **兼容性**：用户级 settings 与全局 settings 为**合并**关系（用户级优先），不会丢弃 `M2_HOME` 中的 mirror/profile；保留全局 settings 现状（其 `localRepository` 行对 mvnw 无效、对系统 mvn 有效，文档需标注这一点）。

#### ② 运行期配置：`app.map.pack-dir`（删覆盖、保表达式）

```yaml
# server/src/main/resources/application.yml（现状，不改动，仅作为单一事实源引用）
app:
  map:
    offline: true
    # 相对路径按进程工作目录解析；生产由 APP_DATA_DIR 决定，运维可用 MAP_PACK_DIR 覆盖。
    pack-dir: "${MAP_PACK_DIR:${APP_DATA_DIR:./data}/maps}"
```

```yaml
# server/src/main/resources/application-dev.yml（改动：删除 app.map 段）
logging:
  level:
    com.cloudalbum: DEBUG
    org.springframework.security: INFO

app:
  demo:
    seed: true
# 说明：不再覆盖 app.map.pack-dir。
# dev 的 cwd = 仓库根（run-dev.ps1:3 / dev-desktop.ps1:14 均 Set-Location $root），
# 继承 application.yml 后解析为 <repo>/data/maps，与生产表达式同源。
```

- **业务说明**：消除"开发态特例"，使 dev/prod 共用同一个表达式，仅 cwd 不同。
- **前置条件**：启动进程的 cwd 为仓库根（`run-dev.ps1` / `dev-desktop.ps1` 已保证）。
- **后置条件**：启动日志 `map.pack-dir=<repo>\data\maps exists=true packs=1`。
- **异常映射**：cwd 非仓库根（例如在 `server` 目录手工 `mvnw spring-boot:run`）→ 解析为 `<repo>/server/data/maps`（无包）→ 日志 `packs=0` + 1 条 WARN；用 `MAP_PACK_DIR` 纠正。
- **兼容性**：`APP_DATA_DIR` 语义不变；desktop 的 yml 不改；单 jar 默认值不变。

#### ③ 脚本公共契约（默认值与输出字段）

| 脚本 | 默认值（改动后） | 关键参数 | 输出字段 | 退出码 |
| --- | --- | --- | --- | --- |
| `fetch-china-pmtiles.ps1/.sh` | `Out=<repo>/data/maps/china.pmtiles` | `-Out` / `OUT`、`-Build`、`-Maxzoom`、`-Bbox` | `已写入=`、`运行期目录=`、`一致=true|false` | 0/非 0（同现状） |
| `install-map-pack.ps1/.sh` | `PackDir=<repo>/data/maps` | `-PackDir` / `-d`、`-Name`、`-Url/-File`、`-Sha256` | `installed=`、`sha256=`、`运行期目录=` | 0/非 0（同现状） |
| `map-pack-probe.ps1` | `Dir=<repo>/data/maps`（`MAP_PACK_DIR` > `${APP_DATA_DIR:-./data}/maps`） | `-Root`、`-PackDir` | `Dir=`、`Count=` | 0（恒为诊断） |
| `prune-duplicate-map-packs.ps1`（新增） | `Primary=data/maps`、`Duplicate=server/data/maps` | `-DryRun`（默认）、`-Apply`、`-Algorithm SHA256` | `pair=`、`sha256=`、`action=keep|delete|skip` | 0=一致/已处理；1=哈希不一致拒绝删除 |
| `fetch-map-glyphs.ps1/.sh`（新增） | `Out=web/public/fonts/Noto Sans Regular` | `-BaseUrl`、`-Ranges`、`-All`、`-Force`、`-DryRun`、`-FromJar`、`-FromDir` | `target=`、`planned=`、`added=`、`skipped=`、`failed=`、`bytes=`、`source=` | 0 全成功；1 有失败；2 参数错误；3 上游锚点校验失败 |
| `check-release-artifact.ps1` | 同现状 | `-Jar` | 缺失条目清单 + `字体分片 N 个（合法 M 个）` | 0/1/2（语义不变） |
| `verify/v7-api-404.mjs`（新增） | `baseUrl=http://localhost:5173`、`apiBase=http://localhost:8080` | `--base-url`、`--api-base`、`--debug-port`、env 凭据 | 断言 JSON（见 2.3.3） | 0 通过；1 断言失败；2 登录失败；3 环境失败 |

#### ④ 字形脚本的分片目标集合（默认最小集，显式常量）

```
基线（必须可复原）：0-255, 256-511, 512-767, 768-1023, 1024-1279, 1280-1535,
                    8192-8447, 8448-8703
实测缺口（必须补齐）：1536-1791, 6144-6399, 7680-7935
合计 11 个区间；预计增量 ≈ 0.33 MB（实测 1536-1791 = 110,716 B，6144-6399 = 112,034 B）
-All：0..255 共 256 个区间；开始前打印 `planned=256` 与"预估 20~30 MB"提示
```

> 口径说明：默认集合 = **基线 ∪ 缺口**。在原 8 个分片已存在时，实际只下载 3 个缺口（满足"默认增量 ≤ 2 MB"）；在干净克隆时下载 11 个（满足 AC-9.1 的一键可用）。

#### ⑤ 日志/证据字段（稳定字段名）

| 字段 | 产生方 | 判据用途 |
| --- | --- | --- |
| `map.pack-dir=<abs> exists=<bool> packs=<n>` | `MapPackStartupReporter` | AC-8.1 / AC-11.1 |
| `map.pack name=… tileType=… z=…-… installed=… size=…` | 同上 | 排障（多包/错包） |
| `target= / planned= / added= / skipped= / failed= / bytes=` | `fetch-map-glyphs` | AC-9.3 / AC-9.6 / AC-9.7 |
| `scenario / url / intercepted / rounds[] / alertCount / alertTexts / toastCount / canvas / screenshot / exitCode` | `v7-api-404.mjs` | AC-10.3~10.6 |

## 2.3 数据模型

### 2.3.1 设计目标

- **不新增领域实体、不新增持久化结构、不改 `GeoDtos.MapPack`**：本次全部产出均为"文件系统状态 + 诊断值对象 + 证据文件"。
- 支持场景：包目录比对（唯一化）、分片清单比对（幂等补齐）、验证证据归档（可重跑、可区分场景）。
- 容量目标：包比对仅读 2 个 65 MB 文件的哈希（一次性，非运行期）；分片清单 ≤ 256 项；证据 JSON < 50 KB。
- 兼容性：证据 JSON 字段只追加；脚本输出字段只追加；不存在数据库迁移。

### 2.3.2 模型实现

```plantuml
@startuml
class MapPackFile {
  name
  absolutePath
  sizeBytes
  sha256
  modifiedAt
}
class PackPair {
  primary : MapPackFile
  duplicate : MapPackFile
  identical : boolean
}
class GlyphShard {
  rangeStart
  rangeEnd
  fileName
  sizeBytes
  firstByte
  state : missing | valid | invalid
}
class GlyphFetchResult {
  target
  planned
  added
  skipped
  failed
  bytes
  failedRanges
  source : upstream | jar | dir
}
class V7Round {
  round
  alertCount
  alertTexts
  toastCount
  canvasWidth
  canvasHeight
}
class V7Report {
  scenario
  url
  apiBase
  browser
  intercepted
  rounds
  screenshot
  exitCode
}

PackPair --> MapPackFile : primary 1
PackPair --> MapPackFile : duplicate 1
GlyphFetchResult --> GlyphShard : 统计 0..*
V7Report --> V7Round : rounds 3
@enduml
```

生命周期：
- `PackPair` 只在 `prune-duplicate-map-packs` 单次执行内存在（不落库）；执行后应只剩 `data/maps`。
- `GlyphShard` 每次脚本执行重新扫描目录得到，不缓存；已合法文件不重算哈希（仅读前 4 字节 + 长度）。
- `V7Report` 每次验证写一个新文件（覆盖同名文件，幂等），`rounds` 固定 3 条。
- 无技术字段（id/createdAt 等）进入领域对象；证据文件的时间戳只写在 JSON 顶层，不进入对象契约。
## 2.4 文件级改动清单

> 标记：**[必改]** 直接决定某个 AC；**[建议]** 消除漂移/提升可观测性；**[可选]** 依赖开放问题。
> 覆盖率说明：本清单覆盖 spec-v2 §5.2.2 的"改动点清单"全部行，并新增脚本/验证/文档条目。

| # | 文件 | 类型 | 改动要点 | 对应 AC |
| --- | --- | --- | --- | --- |
| 1 | `C:\Users\Administrator\.m2\settings.xml` | 新增（机器级，不入仓库） | 唯一自动生效入口：`<localRepository>D:\maven\repo</localRepository>`（内容见 2.2.2 ①） | AC-7.2/7.3 |
| 2 | `scripts/lib/maven-env.ps1` | 新增 | `Get-MavenRepoArgs`：`MAVEN_REPO_LOCAL` 优先，默认 `D:\maven\repo`；返回 `-Dmaven.repo.local=…` 参数数组 | AC-7.5 |
| 3 | `scripts/build-single-jar.ps1` | 改（1 行 → 参数化） | 第 15 行 mvnw 调用追加兜底参数；`Set-Location $root` 保持 | AC-7.4/7.5 |
| 4 | `scripts/build-sidecar.ps1` | 改（1 行 → 参数化） | 第 19 行同上；门禁调用顺序不变（先校验后复制） | AC-7.4/7.5 |
| 5 | `scripts/run-dev.ps1` | 改（2 处） | ① 探针默认值由共享函数解析（自动生效）；② 第 20-24 行 `Start-Process` 命令字符串拼接兜底参数（注意引号与空格） | AC-7.5/8.1 |
| 6 | `scripts/dev-desktop.ps1` | 改（1 处） | 第 30-32 行 `-ArgumentList` 追加兜底参数 | AC-7.5 |
| 7 | `server/src/main/resources/application-dev.yml` | 改（删 4 行） | 删除 `app.map.pack-dir` 覆盖键（见 2.2.2 ②） | AC-8.1/8.4 |
| 8 | `scripts/lib/map-pack-probe.ps1` | 改 | 默认值 `server/data/maps` → `${APP_DATA_DIR:-./data}/maps`；新增 `Resolve-MapPackDir`（唯一解析函数），`Get-MapPackSummary` 内部调用它 | AC-8.4/8.8 |
| 9 | `scripts/fetch-china-pmtiles.ps1` / `.sh` | 改（默认值 + 比对基准） | `Out` 默认 `data/maps/china.pmtiles`；末尾"运行期目录"改用与探针相同的优先级；注释同步 | AC-8.4 |
| 10 | `scripts/install-map-pack.ps1` / `.sh` | 改（默认值 + 比对基准） | `PackDir` 默认 `data/maps`；比对基准同上；安装校验逻辑（magic/sha256/manifest）**不动** | AC-8.4 |
| 11 | `scripts/prune-duplicate-map-packs.ps1` | 新增（建议） | sha256 比对 → 默认 dry-run → `-Apply` 才删除；拒绝删除"主副本缺失或哈希不一致"的文件 | AC-8.3 |
| 12 | `scripts/fetch-map-glyphs.ps1` | 新增 | 默认最小集、锚点校验、双校验、`.part` 原子写、失败不落盘、固定输出字段 | AC-9.1~9.7 |
| 13 | `scripts/fetch-map-glyphs.sh` | 新增 | 与 #12 同集合/同字段/同退出码（curl 实现） | AC-9.7 |
| 14 | `scripts/check-release-artifact.ps1` | 改 | 字体断言升级为"至少 1 个合法分片"：长度 ≥ 1024 且首字节非 `0x3C`（并输出合法/总分片数） | AC-9.8 |
| 15 | `scripts/verify/v7-api-404.mjs` | 新增 | 无头 Edge + CDP；仅拦截列表接口返回 404；3 轮断言 + 截图 + JSON；finally 清理 | AC-10.1~10.8 |
| 16 | `scripts/verify/README.md` | 新增（建议） | 前置条件、凭据 env、端口/浏览器探测、证据位置、与 V6 的区分说明 | AC-10.1/10.7 |
| 17 | `server/pom.xml` | 改（建议） | surefire `systemPropertyVariables`：`app.map.pack-dir=${project.build.directory}/test-maps`，使测试与 cwd/仓库数据解耦 | AC-11.7（风险消除） |
| 18 | `doc/16-部署与运维手册.md` | 改 | §5.1/§5.2/§5.3：dev 目录改 `data/maps`；补包迁移一行命令；补"cwd=server 时目录不同"的说明；新增 Maven 仓库/`.m2` 恢复小节 | AC-8.8/11.6 |
| 19 | `doc/07-技术架构设计.md` | 改 | §16.4 配置样例注明"dev 不覆盖、继承全局表达式"；§16.5 降级矩阵补"字形缺失 ⇒ 静默无地名"；补"裸 200 text/html 是 fallback，不算成功" | AC-11.6 |
| 20 | `doc/09-本地开发环境配置.md` | 改（建议） | 增"本地仓库 = `D:\maven\repo`、用户级 settings 路径、mvnw 不读 `M2_HOME` 的原因、`MAVEN_REPO_LOCAL` 兜底、`.m2` 误覆盖为文件的恢复步骤" | AC-7.2 |
| 21 | `README.md` | 改（可选） | 构建命令追加兜底示例一行（不改变默认命令） | AC-7.5 |

### A. `scripts/lib/maven-env.ps1`（关键片段，非最终实现）

```powershell
# 唯一兜底入口：仅当需要绕过 settings 时使用；与 settings 同值时对结果零影响。
function Get-MavenRepoArgs {
    param([string]$DefaultRepo = "D:\maven\repo")
    $repo = if ($env:MAVEN_REPO_LOCAL) { $env:MAVEN_REPO_LOCAL } else { $DefaultRepo }
    return @("-Dmaven.repo.local=$repo")
}
```

调用点改造（`build-single-jar.ps1`）：

```powershell
. "$PSScriptRoot/lib/maven-env.ps1"
$mvnRepo = Get-MavenRepoArgs
& "$root/server/mvnw.cmd" -f "$root/server/pom.xml" @mvnRepo -DskipTests clean package
```

`run-dev.ps1` 注意点：该处用 `Start-Process powershell -ArgumentList @("-Command", "…字符串…")`，
参数需拼进命令字符串并逐项加引号，禁止把数组直接塞进 `-Command`（会被拼成一段不可解析文本）。

### B. `scripts/lib/map-pack-probe.ps1`（默认值与共享解析）

```powershell
function Resolve-MapPackDir {
    param([string]$Root, [string]$PackDir)
    if (-not $PackDir) {
        if ($env:MAP_PACK_DIR) { $PackDir = $env:MAP_PACK_DIR }
        elseif ($env:APP_DATA_DIR) { $PackDir = Join-Path $env:APP_DATA_DIR "maps" }
        else { $PackDir = "data/maps" }
    }
    if (-not [System.IO.Path]::IsPathRooted($PackDir)) { $PackDir = Join-Path $Root $PackDir }
    return [System.IO.Path]::GetFullPath($PackDir)
}
```

说明：`$env:APP_DATA_DIR` 为相对路径时，同样以 `$Root`（仓库根）为基准——与后端 cwd=仓库根 的语义一致；
`Get-MapPackSummary`、`fetch-china-pmtiles`、`install-map-pack` 均调用该函数，禁止各自实现第二套。

### C. `fetch-china-pmtiles.ps1 / .sh` 与 `install-map-pack.ps1 / .sh`（默认值）

```powershell
# fetch-china-pmtiles.ps1
param([string]$Out = "data/maps/china.pmtiles", ...)
# 末尾：$runtimeDir = Resolve-MapPackDir -Root (Split-Path $PSScriptRoot -Parent)
```

```bash
# fetch-china-pmtiles.sh
OUT=${OUT:-data/maps/china.pmtiles}
RUNTIME_DIR="${MAP_PACK_DIR:-${APP_DATA_DIR:-./data}/maps}"
```

```powershell
# install-map-pack.ps1
param([string]$PackDir = "data/maps", ...)
```

```bash
# install-map-pack.sh
PACK_DIR="${MAP_PACK_DIR:-${APP_DATA_DIR:-./data}/maps}"   # 默认值；-d 可覆盖
```

关键约束：`.ps1` 与 `.sh` 的默认值必须成对提交；任何一侧单独修改都会被 V15（一致性核对）当场发现。
### D. `scripts/prune-duplicate-map-packs.ps1`（新增，破坏性动作必须可预演）

```powershell
param(
    [string]$Primary = "data/maps",
    [string]$Duplicate = "server/data/maps",
    [switch]$Apply,
    [string]$Algorithm = "SHA256"
)
# 规则（伪代码级）：
# 1) 枚举两侧 *.pmtiles，按文件名配对；
# 2) 只对“两侧同名同大小”的文件计算哈希（避免对 65MB ×2 做无意义全读）；
# 3) 哈希不一致 → 打印 pair=... identical=false 并 exit 1（绝不删除）；
# 4) 主副本不存在但重复副本存在 → 打印 keep-duplicate（提示先迁移，不删除）；
# 5) identical=true 且 -Apply 未指定 → 打印 action=delete(dry-run) 并 exit 0；
# 6) identical=true 且 -Apply → 删除重复副本，重新枚举确认已无 *.pmtiles。
```

输出字段：`pair=<name> size=<n> sha256=<hex> identical=<bool> action=<keep|delete|skip>`。
安全约束：**默认不加 `-Apply` 时不做任何写操作**；`-Apply` 必须在 spec-v2 Q7-2 已获确认后执行；删除完成后仍保留空目录（由 `dir()` 重建，属预期）。

### E. `scripts/check-release-artifact.ps1` 字体断言升级（关键片段）

```powershell
# 现状：$glyphs = 长度 > 0 的 pbf 条目
# 目标：至少 1 个“内容合法”的分片
$glyphEntries = @($zip.Entries | Where-Object { $_.FullName -like "BOOT-INF/classes/static/fonts/*/*.pbf" })
$valid = @()
foreach ($e in $glyphEntries) {
    if ($e.Length -lt 1024) { continue }
    $stream = $e.Open(); try { $first = $stream.ReadByte() } finally { $stream.Dispose() }
    if ($first -ne 0x3C) { $valid += $e.FullName }   # 0x3C = '<'，HTML 伪装
}
if ($valid.Count -eq 0) { $missing += "BOOT-INF/classes/static/fonts/**/[合法分片]" }
Write-Host ("  字体分片 {0} 个（合法 {1} 个）" -f $glyphEntries.Count, $valid.Count)
```

判定口径（与 `fetch-map-glyphs` 共享）：
1. 文件名匹配 `^\d+-\d+\.pbf$`，`start % 256 == 0`，`end == min(start+255, 65535)`；
2. 长度 ≥ 1024；
3. 首字节 ∈ `{0x0A, 0x1A}`（protobuf field tag；本仓库 8/8 实测为 `0x0A`），且必须 ≠ `0x3C`。

## 2.5 瓦片包唯一化与迁移方案

### 2.5.1 迁移步骤（必须按序，且可预演）

| 步骤 | 操作 | 判据/证据 |
| --- | --- | --- |
| S1 现状确认 | 枚举两处 `.pmtiles`：`data/maps`、`server/data/maps` | 均存在 `china.pmtiles`，各 64,937,232 B |
| S2 哈希比对 | `Get-FileHash data/maps/china.pmtiles -Algorithm SHA256` 与 `… server/data/maps …` | 两者均为 `4418db7f16704e69a56dea61c7fe550ef97ff800507683117084c261cb9f6827`（spec-v2 E6，本次大小复核一致） |
| S3 预演 | `pwsh scripts/prune-duplicate-map-packs.ps1`（不带 `-Apply`） | 输出 `identical=true action=delete(dry-run)`，无写操作 |
| S4 删除 | 用户确认后 `-Apply`；或手工 `Remove-Item server/data/maps/china.pmtiles` | 删除后 `server/data/maps` 下无 `*.pmtiles` |
| S5 复核 | 重算主副本哈希；`GET /api/v1/map/packs` 仍返回 `china` | 哈希不变；`installed=true`、`z0-8` |

不可逆性：65 MB 删除不可恢复，但 `fetch-china-pmtiles` 可重新获取（需联网，`build=20261116` 参数需按当时可用构建调整）。

### 2.5.2 关键风险：`mvn` 测试上下文 `cwd=server`（必须正面处理）

**事实链**：
1. 测试默认 profile 为 `default`，读 `application.yml` → `pack-dir=${MAP_PACK_DIR:${APP_DATA_DIR:./data}/maps}`；
2. 相对路径以 `user.dir`（Maven 启动时的进程 cwd）为基准，**不是** `pom.xml` 所在目录；
3. `doc/16:38` 的官方 Linux 构建命令是 `cd server && ./mvnw -q -DskipTests package`（cwd=server）；IDE 直接运行 `server` 模块时 cwd 亦常为 `server`；
4. 因此同一份配置在 cwd=仓库根 时命中 `<repo>/data/maps`（存在包），在 cwd=server 时命中 `<repo>/server/data/maps`（删除后不存在）。

**影响评估（逐项实测/推演）**：

| 场景 | 命中目录 | 对测试的影响 | 判定 |
| --- | --- | --- | --- |
| 仓库根 `server\mvnw.cmd -f server\pom.xml test` | `<repo>/data/maps`（有包） | 3 个 `@SpringBootTest` 上下文启动时 `MapPackStartupReporter` 会 `describe()` 该包 → 计算 65 MB sha256；日志出现 `packs=1` | **不失败**，但有性能与日志噪声 |
| `cd server && ./mvnw test` | `<repo>/server/data/maps`（已删除） | `dir()` 会 `createDirectories` 重建空目录；`packs=0` + 1 条 WARN | **不失败**，但会重建被删目录 |
| CI 干净克隆（两处均无包） | 不存在 | `packs=0` | **不失败** |
| 断言层面 | — | 唯一相关断言是 `TreeAssetApiTest:359-361`：`/api/v1/map/packs` → 200 且 `$.data` 为数组 | **与包是否存在无关** |

**适配方案（推荐，最小且彻底）**：在 `server/pom.xml` 的 `build/plugins` 增加 surefire 配置，把测试期包目录钉在构建目录内：

```xml
<plugin>
  <groupId>org.apache.maven.plugins</groupId>
  <artifactId>maven-surefire-plugin</artifactId>
  <configuration>
    <systemPropertyVariables>
      <!-- 与 cwd / 仓库真实数据解耦；避免测试期读取 65MB 包并计算哈希 -->
      <app.map.pack-dir>${project.build.directory}/test-maps</app.map.pack-dir>
    </systemPropertyVariables>
  </configuration>
</plugin>
```

- 生效原理：系统属性优先级高于 `application.yml`；`@SpringBootTest(properties=…)` 未声明该键，无冲突。
- 影响面：仅测试；生产/开发启动行为不变；`MapPackStartupReporterTest` 是纯单元（`ReflectionTestUtils` 注入），不受影响。
- 若不采纳该方案：测试仍然全绿，但必须在任务与验证记录中登记"测试依赖 cwd"这一事实，且 AC-8.3 的验收必须以 `*.pmtiles` 计数为准（见下）。

**AC 口径澄清（写入验收文档）**：
- AC-8.3 判据 = `data/maps/china.pmtiles` 存在且哈希不变，**且 `server/data/maps` 下 `*.pmtiles` 计数为 0**；
- **不**要求 `server/data/maps` 目录本身不存在（`MapPackService.dir()` 会重建空目录，这是既有行为，不是回归）。

### 2.5.3 启动自检与探针在迁移后的表现

| 观察点 | 迁移后预期 | 说明 |
| --- | --- | --- |
| 启动日志 | `map.pack-dir=D:\coderarts\web-photos\data\maps exists=true packs=1` | `MapPackStartupReporter` 无需改代码 |
| `run-dev.ps1` 探针 | `瓦片包目录: D:\coderarts\web-photos\data\maps（识别 1 个）` | 探针改用共享解析函数后自动一致 |
| `fetch-china-pmtiles` 结束 | `已写入: …\data\maps\china.pmtiles` + `一致=true` | 默认值改为 `data/maps` |
| prod（`APP_DATA_DIR=<repo>/data`） | `<repo>/data/maps` 命中 | 表达式不变，语义不变 |
| desktop | 无包 → `packs=0` + 1 条 WARN + 页面降级 | `application-desktop.yml` 不改 |

### 2.5.4 已删除副本的恢复路径（写文档，不写代码）

1. 若本地已无任何副本：`pwsh scripts/fetch-china-pmtiles.ps1`（默认写 `data/maps`）；
2. 若有单 jar 内含包（不推荐，Q4=A 不入包）：`scripts/install-map-pack.ps1 -File <path> -PackDir data/maps`；
3. 恢复后必须重算哈希并与 `4418db7f…f6827` 比对（防拿到不同 build）。
## 2.6 `fetch-map-glyphs` 设计（脚本新增）

### 2.6.1 上游来源确认结论（必须先说清楚"依据"）

| 检查项 | 本次核查结果 | 结论 |
| --- | --- | --- |
| 仓库 `scripts/` 内已有字形下载来源 | 无任何 `fonts` 下载脚本；`fetch-face-models.*` 与地图字形无关 | 无既有来源可复用 |
| 仓库内文档记录的来源 | 仅 `docs/features/map-place-labels/spec-v2.md` E10 记录"实测可用"，`design.md:538` 的 `raw.githubusercontent.com/...` 是**未验证的示意片段** | 唯一条目化来源 = spec-v2 E10 |
| 本地分片是否可作锚点 | 实测 `0-255.pbf` sha256 = `62c6d49b15fa836eb6aa45e259c7ca6762f44b011b09e47776efbe4a6db1b397`，与 E10 记录的"该上游下载结果"**完全一致** | **可作为同源锚点**（1/8 抽样，非全量证明） |
| 其余 7 个分片 | 无独立哈希记录（本次已实测全部 8 个哈希，落地为脚本内可选对照表） | 只能验证"格式合法"，不能证明"同源" |

**因此脚本的来源策略分三层**（都必须在输出中打印 `source=`）：

1. `source=upstream`（默认）：`BaseUrl=https://protomaps.github.io/basemaps-assets/fonts/Noto%20Sans%20Regular`（spec-v2 E10 已实测为 `200 application/octet-stream`）。**首次补齐前必须通过锚点校验**：若本次要下载 `0-255.pbf`，其 sha256 必须等于 `62c6d49b…b397`；不匹配 → `exit 3`，拒绝继续，提示改用 `-BaseUrl` 或层 2/3。
2. `source=jar`（离线兜底）：`-FromJar <path>` 从已构建单 jar 的 `BOOT-INF/classes/static/fonts/Noto Sans Regular/*.pbf` 提取缺失分片（同样的合法性校验）。用于"上游不可达但本机有合规产物"。
3. `source=dir`（本地兜底）：`-FromDir <path>` 从本地目录（例如另一台机器的 `web/public/fonts/Noto Sans Regular`、`web/dist/fonts/...`、`server/src/main/resources/static/fonts/...`）复制缺失分片并校验。

> 明确说明：**脚本不得硬编码任何未验证 URL**。默认 URL 的唯一依据是 spec-v2 E10 + 本次锚点哈希复核；若实施时该 URL 已失效（403/404），必须由用户决策改用镜像，而不是脚本自行猜测。

### 2.6.2 参数与默认集合

| 参数（ps1 / sh） | 默认 | 语义 |
| --- | --- | --- |
| `-Out` / `OUT` | `web/public/fonts/Noto Sans Regular` | 目标目录（相对仓库根；不存在则创建） |
| `-BaseUrl` / `BASE_URL` | 见上（已验证地址） | 上游基址，不含 `{range}.pbf` |
| `-Ranges` / `RANGES` | 空 | 显式区间，逗号分隔（如 `1536-1791,6144-6399`）；与默认集合**并集** |
| `-All` / `ALL=1` | 关 | 0..255 全量（256 个） |
| `-Force` / `FORCE=1` | 关 | 忽略本地合法性，全部重下（仍走三重校验） |
| `-DryRun` / `DRY_RUN=1` | 关 | 只计算 planned/skipped/failed，不写盘 |
| `-FromJar` / `FROM_JAR` | 空 | jar 兜底来源 |
| `-FromDir` / `FROM_DIR` | 空 | 目录兜底来源 |
| `-TimeoutSec` / `TIMEOUT_SEC` | 30 | 单分片超时（DFX 4.1：30 s） |

默认集合（常量，双脚本必须逐字一致）：

```
DEFAULT_RANGES = 0-255,256-511,512-767,768-1023,1024-1279,1280-1535,
                 1536-1791,6144-6399,7680-7935,8192-8447,8448-8703
```

### 2.6.3 三重校验（防假成功的核心）

对**每个**待写入分片，必须同时满足：

| # | 校验 | 判定 | 失败处理 |
| --- | --- | --- | --- |
| 1 | HTTP 状态码 | `== 200`（`curl -f` 失败即非 0；ps1 用 `curl.exe` 取码） | 计入 `failed`，不落盘 |
| 2 | Content-Type | 不包含 `text/html`（允许 `application/octet-stream`、`application/x-protobuf`、`binary/octet-stream`、空值但内容合法） | 计入 `failed`，错误信息标注"疑似 fallback" |
| 3 | 内容 | 长度 ≥ 1024 且首字节 ∈ `{0x0A,0x1A}` 且 ≠ `0x3C` | 计入 `failed`，删除临时文件 |

补充：`-Force` 只影响"是否跳过已存在文件"，**不豁免**上述校验；不合法内容永远不能落盘为 `.pbf`。

### 2.6.4 原子写与失败回滚

```
目标文件: <Out>/<range>.pbf
临时文件: <Out>/.<range>.pbf.<pid>.part     ← 隐藏前缀 + 进程号，避免并发互踩
流程: 下载 → 校验(1/2/3) → Move-Item -Force（同卷原子替换）→ added++
失败: 删除 .part → failed++（已有旧文件保持不变）
中断: finally/EXIT trap 清理所有 .part
```

并发约定：允许两个脚本同时执行（结果仍合法），但会产生重复下载；文档建议串行（DFX 4.2）。

### 2.6.5 幂等与全量模式

- 幂等判据：目标文件存在 + 命名合法 + 长度 ≥ 1024 + 首字节合法 → `skipped++`，**不读全文件、不重算哈希**（8 分片校验成本 ≈ 数毫秒）。
- 连续两次执行：第二次 `added=0`，`skipped` = 第一次 `added + 原有合法数`；`bytes=0`（DFX 4.2 / AC-9.3）。
- `-All`：开始前打印 `planned=256` + `预估 20~30 MB`；完成后打印 `bytes`；不改变任何样式配置（字体名仍为 `Noto Sans Regular`）。

### 2.6.6 双脚本同构约束（`.ps1` / `.sh`）

| 维度 | 约束 |
| --- | --- |
| 默认集合 | 必须来自同一常量清单（逐字一致，含顺序） |
| 校验规则 | 状态码 + Content-Type + 首字节 + 长度，阈值一致（1024 / `{0x0A,0x1A}` / `0x3C`） |
| 锚点哈希 | `62c6d49b…b397` 常量一致 |
| 输出字段 | `target/planned/added/skipped/failed/bytes/source/failedRanges` 一致 |
| 退出码 | 0 全成功 / 1 有失败 / 2 参数错误 / 3 锚点校验失败 |
| 临时文件 | 同一命名模式（`.<range>.pbf.<pid>.part`） |

### 2.6.7 关键片段（ps1，非最终实现）

```powershell
param(
  [string]$Out = "web/public/fonts/Noto Sans Regular",
  [string]$BaseUrl = "https://protomaps.github.io/basemaps-assets/fonts/Noto%20Sans%20Regular",
  [string[]]$Ranges = @(), [switch]$All, [switch]$Force, [switch]$DryRun,
  [string]$FromJar, [string]$FromDir, [int]$TimeoutSec = 30
)
$AnchorSha = "62c6d49b15fa836eb6aa45e259c7ca6762f44b011b09e47776efbe4a6db1b397"  # 0-255.pbf 同源锚点

function Test-Shard([string]$path) {
  if (-not (Test-Path -LiteralPath $path)) { return $false }
  $len = (Get-Item -LiteralPath $path).Length
  if ($len -lt 1024) { return $false }
  $fs = [IO.File]::OpenRead($path)
  try { $b = $fs.ReadByte() } finally { $fs.Dispose() }
  return ($b -eq 0x0A -or $b -eq 0x1A)
}

# 下载：先落 .part，校验 Content-Type 与内容后再原子替换
$tmp = Join-Path $dir (".{0}.pbf.{1}.part" -f $range, $PID)
$ct  = & curl.exe -sS -L --fail --max-time $TimeoutSec -o $tmp -w "%{content_type}" "$BaseUrl/$range.pbf"
if ($LASTEXITCODE -ne 0 -or $ct -match 'text/html') { Remove-Item $tmp -Force; $failed++; continue }
if (-not (Test-Shard $tmp)) { Remove-Item $tmp -Force; $failed++; continue }
Move-Item -Force $tmp $dst
```

### 2.6.8 异常场景

| 异常 | 触发 | 系统行为 | 用户感知 |
| --- | --- | --- | --- |
| 上游返回 HTML（`http://localhost:5173/fonts/...`） | 误把 dev server 当上游 | 校验 2/3 失败，不落盘 | `failed=1` + "响应为 HTML，疑似 SPA fallback"；`exit 1`（AC-9.4） |
| 上游锚点不匹配 | 上游换版本/镜像 | `exit 3`，不下载任何分片 | 提示改用已验证镜像或 `-FromJar`/`-FromDir` |
| 网络超时 | 限流/离线 | 单分片失败计入 `failed`，已成功的保留 | 可重跑（幂等） |
| 目标目录只读 | 权限 | 立即失败，不写半成品 | 输出目标绝对路径与权限提示 |
| 磁盘已有 HTML 伪装分片 | 历史污染 | 视为 invalid → 重新下载并覆盖 | 输出"修复 n 个非法分片" |
| `-All` 误用 | 未评估体积 | 打印 planned/预估体积后再执行 | 需显式确认开关，不静默全量 |

### 2.6.9 与构建链的关系

- 脚本**不自动**被 `build-single-jar.ps1` 调用（避免构建隐式联网）。
- 构建门禁只断言"jar 内有合法分片"（2.4 E）；若门禁失败，提示执行 `fetch-map-glyphs` 后重建。
- 推荐调用顺序（文档化）：`fetch-map-glyphs` → `npm --prefix web run build` → `build-single-jar.ps1`。
## 2.7 V7 自动化验证设计（接口 404 场景）

### 2.7.1 载体选型与前置条件

| 项 | 决策 | 依据 |
| --- | --- | --- |
| 运行环境 | Node 26（实测 `typeof WebSocket === 'function'`、`fetch` 可用） | 零新增依赖；`web/package.json` 不改 |
| 浏览器 | 本机 Edge（实测 `C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe` 存在），Chrome 作为备选（探测顺序 Edge → Chrome → `$env:V7_BROWSER`） | 无需下载浏览器 |
| 协议 | Chrome DevTools Protocol（CDP），HTTP 发现 + WebSocket 命令 | 只用浏览器自带能力 |
| 登录 | 页面上下文 `fetch('/api/v1/auth/login')`（同源 /login 页），浏览器自动写 refresh cookie；access token 仅存内存 | 避免读取/写入 localStorage token，避免凭据落盘 |
| 服务前置 | `:5173`（Vite）与 `:8080`（后端）均已就绪；后端处于"有包"正常态（对照 V6） | 实测两端口在跑；AC-10 需要与 empty 场景可区分 |
| 凭据 | 环境变量 `V7_USER` / `V7_PASSWORD` **必填**；缺失立即 `exit 3` | AC-10.8 禁止在脚本/证据中留存账号密码 |

### 2.7.2 会话流程

```plantuml
@startuml
participant "验证脚本\n(v7-api-404.mjs)" as V
participant "无头 Edge\n(临时 profile)" as B
participant "Vite :5173" as FE
participant "Spring Boot :8080" as BE

V -> V : 探测浏览器/端口 → 创建临时 user-data-dir
V -> B : spawn(--headless=new --remote-debugging-port=<port>)
V -> B : GET /json/version（上限 10 s）
V -> B : PUT /json/new?http://localhost:5173/login
V -> B : Page.enable / Runtime.enable / Network.enable
V -> B : Fetch.enable(patterns=[*/api/v1/map/packs])
V -> B : Runtime.evaluate(fetch('/api/v1/auth/login', ...))
B -> FE : POST /api/v1/auth/login（代理到 BE）
FE -> BE : 认证
BE --> B : 200 + Set-Cookie(refresh)
V -> B : Page.navigate(/map)
B -> FE : GET /map、/api/v1/map/packs → 拦截 404
V -> B : 轮询断言 DOM（上限 15 s）
loop 3 轮
  V -> B : Page.reload(ignoreCache=true)
  V -> B : 断言 alert/toast/canvas
end
V -> B : Page.captureScreenshot
V -> V : 写 v7-api-404.json
V -> B : Fetch.disable → Browser.close → 清理临时 profile
@enduml
```

### 2.7.3 CDP 关键实现（片段级，非最终实现）

```js
// 1) 仅拦截“列表接口”：精确匹配 /api/v1/map/packs（可带 query），不匹配 *.pmtiles
await send('Fetch.enable', {
  patterns: [{ urlPattern: '*/api/v1/map/packs*', requestStage: 'Request' }]
})
const isListApi = (u) => /\/api\/v1\/map\/packs(\?|$)/.test(new URL(u).pathname + (new URL(u).search || ''))

// 2) 事件处理：匹配则 404，其余原样放行
on('Fetch.requestPaused', async ({ requestId, request }) => {
  if (isListApi(request.url)) {
    intercepted++
    await send('Fetch.fulfillRequest', {
      requestId,
      responseCode: 404,
      responseHeaders: [{ name: 'Content-Type', value: 'application/json' }],
      body: Buffer.from(JSON.stringify({ code: 'CA-COM-404', message: '接口不存在' })).toString('base64')
    })
  } else {
    await send('Fetch.continueRequest', { requestId })
  }
})
```

关键实现约束：
1. `isListApi` 必须同时排除 `.pmtiles` 字节接口（否则 AC-10.2 失效）与 `/clusters`、`/assets`；
2. `Fetch.enable` 的 `urlPattern` 是粗过滤，**真正的白名单在事件处理里**（双重保险）；
3. 登录请求（`/api/v1/auth/login`）与 refresh（`/api/v1/auth/refresh`）不匹配 pattern，不会被拦截；
4. 404 响应必须是 JSON（前端 `toApiError` 走 `status=404` 分支，`packsError='api'`），不能返回 HTML。

### 2.7.4 断言项（每轮都执行）

| # | 断言 | 取值方式 | 通过判据 | 对应 AC |
| --- | --- | --- | --- | --- |
| A1 | 地图状态条数量 | `document.querySelectorAll('.offline-hint').length` | `=== 1` | AC-10.3 |
| A2 | 状态条文案 | `Array.from(.offline-hint).map(e => e.textContent)` | 含"地图服务不可用"、含"geo 模块" | AC-10.3 |
| A3 | 不含空包文案 | 同上 | 不含"未检测到瓦片包" | AC-10.3 / 与 V6 区分 |
| A4 | toast 数量 | `document.querySelectorAll('.el-message').length` | `=== 0` | AC-10.4 |
| A5 | 内置底图 canvas | `document.querySelector('.maplibre canvas')` | 存在且 `width > 0 && height > 0` | AC-10.5 |
| A6 | 拦截命中 | 脚本侧 `intercepted` 计数 | `>= 1`（每轮 reload 至少 1 次） | AC-10.2 |
| A7 | 非目标接口未被拦 | 脚本记录被 fulfill 的 URL 清单 | 全部匹配 `/api/v1/map/packs` | AC-10.2 |

判定汇总：3 轮全部满足 → `exitCode=0`；任一轮失败 → `exitCode=1` 并在 JSON 中标注 `failedRound` 与实测文本。

### 2.7.5 证据归档与"不污染"承诺

| 证据 | 路径 | 内容 |
| --- | --- | --- |
| 截图 | `screenshots/map-labels/03-api-404.png` | 第 3 轮结束时的整页截图（覆盖写，保证幂等） |
| 断言结果 | `screenshots/map-labels/v7-api-404.json` | `scenario=v7-api-404`、`url`、`apiBase`、`browser`、`intercepted`、`rounds[3]`、`alertCount`、`alertTexts`、`toastCount`、`canvas`、`screenshot`、`exitCode`、`startedAt/finishedAt` |
| 控制台（可选） | 同 JSON 的 `consoleErrors` 数组 | 只记录 `error` 级，且过滤掉地图渲染的已知静默项 |

"不污染"的 6 条硬约束：
1. 临时 `user-data-dir` 位于 `%TEMP%\v7-<guid>`，退出即删（不复用用户 profile，不残留 cookie）；
2. 调试端口默认 `9333`，被占用则改用 `0`（由浏览器分配）并读取 `/json/version` 实际端口；
3. 不写 `.env`、不改 `application*.yml`、不设 `MAP_PACK_DIR`、不重启 8080/5173；
4. `Fetch.disable` + 关闭浏览器在 `finally` 中执行（异常路径同样执行）；
5. 不修改 `screenshots/map-labels/01-*.png`、`02-no-pack.png`（V2/V6 证据），V7 只写 `03-api-404.png` 与 `v7-api-404.json`；
6. 脚本不进入 `npm run build`、不加入 `web/package.json`、不被后端构建引用（AC-10.1）。

### 2.7.6 异常场景

| 异常 | 触发 | 脚本行为 | 退出码 |
| --- | --- | --- | --- |
| 浏览器不存在 | 未装 Edge/Chrome | 打印探测路径清单与 `V7_BROWSER` 用法 | 3 |
| 调试端口不可用 | 被占用/防火墙 | 回退端口 0；仍失败则报错 | 3 |
| 5173/8080 未就绪 | 服务未启动 | 先做 HTTP 探活（`/`、`/actuator/health`），失败即退出 | 3 |
| 凭据缺失 | 未设 env | 立即退出，不发起任何登录 | 3 |
| 登录失败 | 账号锁定/密码错 | 区分"登录失败"与"断言失败" | 2 |
| 页面 3 s 内无 alert | 前端异常/白屏 | 记录 DOM 快照与 consoleErrors | 1 |
| 无头 WebGL 不可用 | 缺 GPU/SwiftShader | canvas 断言失败，提示用 `V7_HEADFUL=1` 有头复跑 | 1 |
| 拦截规则误伤 | 正则写错 | A7 断言直接失败（记录被 fulfill 的 URL） | 1 |
## 2.8 验证矩阵（V11 ~ V19）与回归项

### 2.8.1 新增验证项

| 编号 | 主题 | 对应 AC | 操作 | 通过判据 | 证据 |
| --- | --- | --- | --- | --- | --- |
| **V11** | Maven 环境与仓库生效 | AC-7.1~7.6 | ① `server\mvnw.cmd -v`；② `help:evaluate -Dexpression=settings.localRepository -DforceStdout`；③ `-DskipTests compile`；④ 追加 `-Dmaven.repo.local=D:\maven\repo` 复测；⑤ 临时删除 `localRepository` 行复测后恢复 | ① 3.10.0；② 输出 `D:\maven\repo`；③ BUILD SUCCESS 且 D 盘出现/命中本项目坐标；④ 结果一致；⑤ 回落到 `.m2\repository` 且仍能构建 | 命令输出文本 + 构建日志 + `D:\maven\repo` 目录清单 |
| **V12** | 瓦片包哈希与唯一化 | AC-8.3 | ① 删除前两处 `Get-FileHash`；② `prune` dry-run；③ `-Apply` 后复核；④ 重算主副本哈希 | ① 两者均 `4418db7f…f6827`；② `identical=true action=delete(dry-run)`；③ `server/data/maps` 无 `*.pmtiles`；④ 主副本哈希不变 | 哈希文本 + dry-run/apply 输出 + 目录清单 |
| **V13** | dev 默认目录与自检 | AC-8.1/8.2/8.5 | ① `scripts/run-dev.ps1`；② 读启动日志；③ 带登录态 `GET /api/v1/map/packs`；④ 设 `MAP_PACK_DIR` 后重启复测 | ① 探针输出 `…\data\maps（识别 1 个）`；② 日志 `map.pack-dir=<repo>\data\maps exists=true packs=1`；③ `china`、`tileType=1`、`z0-8`、`installed=true`；④ 日志/探针/接口路径均以 `MAP_PACK_DIR` 为准 | 日志片段 + curl JSON + 探针输出 |
| **V14** | prod / desktop / 单 jar 形态 | AC-8.6/8.7 | ① `run-prod.ps1 -DataDir <临时目录>`（其中放 `maps/china.pmtiles` 或空）；② desktop profile 空目录启动；③ 仓库根 `java -jar`（无 `APP_DATA_DIR`）；④ 其它 cwd `java -jar` | ① 扫描 `<临时目录>/maps`，不是 `<cwd>/data/maps`；② 不崩溃、`packs=0` + 1 条 WARN；③ 命中 `<repo>/data/maps`；④ 未命中亦不报错，`MAP_PACK_DIR` 可纠正 | 三次启动日志对照 + 目录清单 |
| **V15** | 配置/脚本/探针/文档一致性 | AC-8.4/8.8/11.6 | `grep -rn "server/data/maps" --include=*.ps1 --include=*.sh --include=*.yml --include=*.vue --include=*.md` + 人工对照表 | 配置、探针、`fetch`/`install` 默认值、doc/07、doc/16、页面文案对"相对基准/dev/prod"表述一致；无把 `server/data/maps` 说成开发态默认值的残留 | 残留清单 + 对照表（并入 `verification-v2.md`） |
| **V16** | 字形补齐幂等与默认集合 | AC-9.1/9.3/9.5/9.6/9.7 | ① 首次 `fetch-map-glyphs`（默认集）；② 立即二次执行；③ `-DryRun`；④ `-All` 仅验证提示与 `planned=256`（不实际全量下载，或按用户决策执行）；⑤ `.ps1`/`.sh` 各跑一次比对输出 | ① 存在 `0-255`、`1536-1791`、`6144-6399`、`7680-7935` 且首字节 ≠ `<`；② `added=0`、`skipped` 递增、`bytes=0`；③ `planned` 与实际缺失一致；④ 打印预估体积；⑤ 两脚本字段与退出码一致 | 脚本输出 + 目录清单（含大小/首字节） |
| **V17** | 字形防假成功（负向） | AC-9.4 / AC-9.8 | ① `-BaseUrl http://localhost:5173/fonts/Noto%20Sans%20Regular` 指向 SPA fallback；② 手工构造"HTML 伪装 `.pbf`"的坏 jar | ① `failed>0`、无新 `.pbf` 落盘、`exit 1`；② `check-release-artifact.ps1` `exit 1` 并指出"无合法分片" | 脚本输出 + 坏 jar 文件名与门禁输出 |
| **V18** | V7 接口 404 自动化 | AC-10.1~10.8 | `node scripts/verify/v7-api-404.mjs`（凭据来自 env）；读 JSON 与截图 | 3 轮均 `alertCount=1`、文案含"地图服务不可用/geo 模块"、不含"未检测到瓦片包"、`toastCount=0`、canvas > 0；`intercepted>=1`；`exitCode=0` | `03-api-404.png` + `v7-api-404.json` |
| **V19** | AC-3 新口径 | AC-11.3 | 逐一对目标目录内**实际存在**的分片发请求（dev 5173 与 prod 8080 各一轮）；含一次"故意请求不存在区间"的对照 | 已存在分片：`200` 且 `Content-Type` 非 `text/html`；不存在区间在 dev 返回 `200 text/html`（对照证据）→ 证明"200 ≠ 成功"；Console 无 glyph 错误 | `curl -D-` 头文本 + Network/Console 截图 |

### 2.8.2 回归项（V1 ~ V10 重跑口径）

| 编号 | v1 结论 | 本版口径 | 备注 |
| --- | --- | --- | --- |
| V1 | 通过 | **重采**：路径判据由 `server\data\maps` 改为 `data\maps` | 对应 AC-11.1 |
| V2 | 通过 | 沿用截图，**重采一次**（目录切换后需确认 AutoPack 仍命中） | 对应 AC-11.2 |
| V3 | 通过 | **判据作废，必须重采**：200 + 非 HTML | 对应 AC-11.3 / V19 |
| V4 | 通过 | 沿用（Range 逻辑未改），复跑一次确认路径未漂移 | 对应 AC-11.4 |
| V5 | 通过 | **重采**（clean 构建 + 新字体分片 + 新门禁） | 对应 AC-11.4 |
| V6 | 通过 | **重采**（与 V18 成对归档，用于"可区分"证明） | 对应 AC-11.5 |
| V7 | 未执行 | **由 V18 替代并产出证据** | 对应 AC-10 / AC-11.5 |
| V8 | 通过 | **重采**（文档改动面较大） | 对应 AC-11.6 / V15 |
| V9 | 通过（52/52） | **重跑**（含 surefire 解耦后的用例数不减少） | 对应 AC-11.7 |
| V10 | 通过（未复现） | 沿用，记录"环境既有风险" | 不计入失败 |

### 2.8.3 执行顺序（依赖关系）

```plantuml
@startuml
start
:V11 Maven 环境（否则后续构建不可验证）;
:V12 包唯一化（哈希 → dry-run → 删除）;
:V13 dev 默认目录 + 自检;
:V15 一致性核对（配置/脚本/文档一次性收口）;
:V16/V17 字形补齐 + 负向;
:V14 prod/desktop/单 jar 形态;
:V18 V7 接口 404;
:V19 + V1~V10 全量回归;
:出具 verification-v2.md;
stop
@enduml
```

必须串行：V11 → V12 → V13（配置生效后才能观测目录）。V15 应在 V13/V14 之后做最终核对（避免文档先改、脚本后改造成中间态）。

## 2.9 风险与回滚

| 编号 | 风险 | 触发条件 | 影响 | 缓解 | 回滚 |
| --- | --- | --- | --- | --- | --- |
| R-V2-1（高） | 误以为"改 `M2_HOME` settings 已生效" | 只改全局 settings、不建用户级 settings | C 盘 `.m2/repository` 继续增长；用户目标落空 | AC-7.3 用 `help:evaluate` 强制可验证；文档写明原因（mvnw 用 3.10.0） | 无需回滚（属于"未生效"而非"改错"）；补建 settings.xml 即可 |
| R-V2-2（高） | dev 目录切换导致既有开发机"包消失" | 开发机只有 `server/data/maps`、且未迁移 | 启动 `packs=0` + 页面降级 | 启动 WARN + 探针提示 + 文档迁移一行命令（`prune` dry-run 可先看差异） | `MAP_PACK_DIR=server/data/maps` 立刻恢复；或把包复制到 `data/maps` |
| R-V2-3（高） | 误把 `application.yml` 默认值硬编码为 `./data/maps` | 为"图省事"改表达式 | prod 的 `APP_DATA_DIR` 语义被破坏 | 明确"只删 dev 覆盖键、不动表达式"；AC-8.6 独立验证 prod | 恢复表达式 `${MAP_PACK_DIR:${APP_DATA_DIR:./data}/maps}` |
| R-V2-4（中） | 测试 `cwd=server` 时重建空目录被误判为"删除失败" | `dir()` 的 `createDirectories` 副作用 | 验收误判 / 反复删目录 | AC-8.3 口径改为"无 `*.pmtiles`"；surefire 解耦（2.5.2） | 无需回滚（仅口径问题） |
| R-V2-5（中） | 删除 65 MB 副本不可逆 | `-Apply` 或手工删除 | 数据丢失（可由脚本重新获取） | 删除前哈希一致 + dry-run；`fetch-china-pmtiles` 可重建 | 重新下载并比对 `4418db7f…f6827` |
| R-V2-6（中） | 字形上游失效/改版 | 第三方站点变更 | 脚本 `exit 3`，无法补齐 | 内置锚点哈希拦截"静默换源"；`-FromJar`/`-FromDir` 离线兜底 | 使用本地/产物来源；或由用户提供新镜像 URL |
| R-V2-7（高） | 把 200 HTML 存成 `.pbf` | 缺少 Content-Type 校验 | "文件存在但地名不显示"的新假象 | 三重校验 + AC-9.4 负向用例 + 门禁首字节校验 | 删除非法分片后重跑脚本 |
| R-V2-8（中） | V7 验证脚本被误纳入构建/CI 阻塞 | 有人把 `scripts/verify` 加入流水线 | 无浏览器环境构建失败 | 独立目录 + 不进入 `npm run build` + README 标注 | 从流水线移除调用 |
| R-V2-9（中） | 无头 WebGL 差异导致 canvas 断言误报 | 环境缺 GPU | V18 假失败 | 允许 `V7_HEADFUL=1` 有头复跑作为交叉证据 | 以有头复跑结果为准并记录 |
| R-V2-10（低） | 双脚本（ps1/sh）漂移 | 只改一侧 | V16 输出不一致 | 同集合/同字段/同退出码约束 + V16 双跑比对 | 以 `.ps1` 为基准对齐 `.sh`（或反之，需记录） |
| R-V2-11（低） | `-Dmaven.repo.local` 兜底被写成唯一入口 | 脚本硬编码且 settings 缺失 | 换机器/CI 无 D 盘时失败 | settings 为主、`MAVEN_REPO_LOCAL` 可覆盖（默认值仅作本机便利） | 设置 `MAVEN_REPO_LOCAL` 指向可用仓库 |

**整体回滚策略（三类独立回退）**：
1. **Maven**：删除 `.m2/settings.xml` 的 `localRepository` 行（AC-7.6 已验证回滚路径），或设 `MAVEN_REPO_LOCAL` 指向别处；
2. **目录/脚本**：恢复 `application-dev.yml` 的 `packDir` 覆盖键与脚本默认值，即可回到 v1 行为（包仍在 `data/maps`，只是 dev 不命中）；
3. **字形/验证**：删除新增脚本与 `scripts/verify/`，不影响任何运行期行为；`.pbf` 分片可保留（幂等、无副作用）。

## 2.10 实施顺序建议（供任务阶段参考，不在本阶段执行）

1. **T1（AC-7）**：settings.xml + `maven-env.ps1` + 4 个调用点 → V11。
2. **T2（AC-8 配置）**：删 dev 覆盖键 + 探针共享函数 + fetch/install 默认值 → V13。
3. **T3（AC-8 迁移）**：哈希核对 + `prune` dry-run + （用户确认后）删除 → V12。
4. **T4（AC-9）**：`fetch-map-glyphs.ps1/.sh` + 门禁升级 → V16/V17。
5. **T5（AC-10）**：`scripts/verify/v7-api-404.mjs` + README → V18。
6. **T6（文档 + 回归）**：doc/07、doc/16、doc/09、README → V15/V14/V19 + V1~V10 → `verification-v2.md`。

并行建议：T4 与 T5 文件互不相交，可并行；T1 必须先于一切构建类验证。

## 2.11 需用户决策的开放问题

| 编号 | 问题 | 备选 | 默认建议 | 影响 |
| --- | --- | --- | --- | --- |
| Q8-1 | 是否立即删除 `server/data/maps/china.pmtiles` | A. 先 dry-run 后删除；B. 保留但不再读取 | **A**（哈希已证一致；保留等于长期双源） | V12、R-V2-5 |
| Q8-2 | 测试与仓库数据解耦方式 | A. surefire 固定 `target/test-maps`（推荐）；B. 不改 pom，接受"测试依赖 cwd"并记录 | **A**（消除 65 MB 哈希与空目录重建两个噪声） | 2.5.2、V9 |
| Q8-3 | V7 登录凭据来源 | A. 强制 env（`V7_USER`/`V7_PASSWORD`，缺失即失败）；B. 允许脚本内置 dev demo 账号 | **A**（AC-10.8 明令不留存凭据） | V18 |
| Q8-4 | 字形上游若在实施时已失效 | A. 先按 spec-v2 E10 地址 + 锚点校验尝试；失效则用 `-FromJar`/`-FromDir`；B. 由用户先提供新镜像 URL | **A 优先，B 兜底**（不硬编码未验证地址） | 2.6.1、V16 |
| Q8-5 | `-All` 是否真的执行一次 | A. 只验证提示与 `planned=256`，不实际下载（省流量/体积）；B. 完整执行并记录体积 | **A**（DFX 要求避免无谓全量） | V16 |
| Q8-6 | 是否新增 `prune-duplicate-map-packs.ps1` | A. 新增（可预演、可复现、可归档证据）；B. 手工 `Remove-Item` + 文档一行命令 | **A**（DFX 4.3 要求破坏性动作可预演） | 2.4 D、V12 |
| Q8-7 | `web/public/fonts` 是否本版入库 | A. 入库（8 个原分片 + 3 个补齐分片，≈1.07 MB）；B. 只靠脚本，不入库 | **A**（干净克隆可复现，Q3=C 已定方向） | V16、AC-9.1 |
| Q8-8 | Maven 兜底默认值是否写死 `D:\maven\repo` | A. Windows 脚本默认 D 盘、`.sh` 不写死（用 `MAVEN_REPO_LOCAL`）；B. 两侧都不写死，只读 env | **A**（符合本机实际；跨平台不劣化） | 2.4 A、R-V2-11 |
| Q8-9 | V7 是否同时归档"有头模式"交叉证据 | A. 默认无头，失败时允许 `V7_HEADFUL=1` 复跑；B. 每次都有头 | **A**（无头快、可 CI；有头仅作兜底） | R-V2-9 |