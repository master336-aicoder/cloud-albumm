---
feature_ids: [F-MAP-01]
related_features: []
topics: [map, pmtiles, config, release]
doc_kind: design
created: 2026-11-17
spec: ./spec.md
---

# F-MAP-01 实现方案设计：地图地名标注缺失修复

> Status: design | 依据 `docs/features/map-place-labels/spec.md`（AC-1 ~ AC-6）

## 结论速览

地名不显示的**主因不是渲染代码**，而是"后端扫描目录 ≠ 瓦片包落盘目录"导致 `/api/v1/map/packs` 返回 `[]`，前端因此回落到内置中国国界（`china-fill` / `china-line` 两个 fill/line 图层，天然没有 symbol 文字层）。发布物陈旧（jar 内前端静态资源为旧版、早期 jar 缺 `com.cloudalbum.geo.*`）会以完全相同的方式复现同一现象。

采用「**显式配置 + 默认值统一 + 启动自检 + 发布产物校验**」组合：不在候补方案 2（改后端工作目录）上做取舍，因为它会连带改变 `cache-dir` / `upload-dir` / `backup-dir` / 日志 / H2 库路径的相对基准，影响面远超本缺陷。

---

# 一、需求与存量功能关系分析

## 1.1 需求功能与存量功能对比

### 1.1.1 已实现功能

| 需求功能 | 存量功能 | 代码位置 | 匹配度 |
| --- | --- | --- | --- |
| 列出本地瓦片包（名称/类型/缩放/bbox/大小） | `MapPackService.list()` 扫描目录内 `*.pmtiles`，`describe()` 解析 header | `server/src/main/java/com/cloudalbum/geo/service/MapPackService.java:38-96` | 100% |
| PMTiles 原文件按字节区间读取（供 `pmtiles://` 协议） | `GeoController.packFile()` 返回 206 + `Content-Range` + `Accept-Ranges`，单次上限 32MB | `server/src/main/java/com/cloudalbum/geo/api/GeoController.java:105-155` | 100% |
| 矢量包渲染 + 中文地名 symbol 层 | `basemapLayers(..., { labelsOnly: true, lang: 'zh-Hans' })` 追加标注层并统一 `text-font` | `web/src/views/map/MapView.vue:145-176` | 100%（`@protomaps/basemaps@5.7.2` 已验证支持 `labelsOnly`/`lang`） |
| 字形服务接入 | 样式 `glyphs: '/fonts/{fontstack}/{range}.pbf'` + `localIdeographFontFamily` 本地生成 CJK 字形 | `web/src/views/map/MapView.vue:199-210` | 75%（字形文件未纳入版本控制，见 1.1.2） |
| 无瓦片包时仍渲染底图 | 内置 `web/public/geo/china.json` → `china-fill` / `china-line` | `web/src/views/map/MapView.vue:176-196` | 100% |
| 无包时页面内提示（不叠加 toast） | `el-alert`：`内置中国底图（离线国界）`；`load()` 内不再 `ElMessage.info` | `web/src/views/map/MapView.vue:390-420` | 100%（回归见 `screenshots/map-basemap/REPORT.md`） |
| 本地包免安装默认加载 | `activePack = rasterPack ?? vectorPack`，按 `installed` + `tileType` 自动选包 | `web/src/views/map/MapView.vue:58-62` | 75%（仅当后端扫描命中目录时成立） |
| Range 读取回归证据 | 多个 206 请求通过 | `screenshots/map-packs-local/REPORT.md` | 100% |
| `geo` 模块源码存在且被打包 | `server/src/main/java/com/cloudalbum/geo/**`；当前 `server/target/cloudalbum-server-0.1.0.jar` 内含 24 个 `com/cloudalbum/geo` 条目 | `server/pom.xml`（`build` 段无任何 `exclude`） | 75%（可打包，但**无任何产物校验**，旧 jar 曾整体缺失该模块） |

### 1.1.2 需要扩展的功能

| 需求功能 | 存量功能 | 差异说明 | 扩展方向 |
| --- | --- | --- | --- |
| 瓦片包目录基准可预期 | `@Value("${app.map.pack-dir:./data/maps}")`，`Path.of(packDir).toAbsolutePath().normalize()` | **输入差异**：默认值只在注解里，`application.yml` 的 `app` 段完全没有 `map` 配置，文档 `doc/07` 却写了 `app.map.pack-dir: ${APP_DATA_DIR:./data}/maps`；运行时实际按进程工作目录解析为 `<cwd>/data/maps`。`run-dev.ps1` 的 cwd 为仓库根 → `<repo>/data/maps`，而包在 `<repo>/server/data/maps` | 在 `application.yml` 显式声明 `app.map.pack-dir: ${MAP_PACK_DIR:${APP_DATA_DIR:./data}/maps}`；`application-dev.yml` 覆盖为 `${MAP_PACK_DIR:./server/data/maps}`；`application-desktop.yml` 显式声明，避免桌面端依赖 cwd |
| 开发一键启动即可命中包 | `scripts/run-dev.ps1:19-25` 在仓库根启动 `mvnw -f server/pom.xml spring-boot:run` | **业务差异**：脚本既不设置包目录，也不校验包目录存在；`dev-desktop.ps1` 同样 `-WorkingDirectory $root` | 脚本启动前解析并打印包目录绝对路径与包数量（只读检查，不改变 cwd），缺失时给出 fetch 脚本提示 |
| 下载/安装脚本与实际读取路径一致 | `fetch-china-pmtiles.ps1:9` 默认 `Out=server/data/maps/china.pmtiles`；`install-map-pack.ps1:10` / `.sh:8` 默认 `PackDir=server/data/maps` | **路径差异**：脚本写 `server/data/maps`，运行期读 `<cwd>/data/maps`（生产态另由 `APP_DATA_DIR` 决定），三处约定互不校验 | 脚本默认值与 profile 对齐（开发态 `server/data/maps`、生产态 `${APP_DATA_DIR}/maps`），并在脚本结束时打印"本次写入绝对路径 + 运行期读取路径"及不一致告警 |
| 启动自检（候补方案 4） | 无；`MapPackService.list()` 仅在被调用时扫描，失败 `log.warn` 后返回空列表 | **可观测性差异**：目录不存在、路径漂移、header 解析失败（`installed=false`）在日志中不可区分 | 新增 `MapPackStartupReporter`（`ApplicationReadyEvent`，只打日志不阻塞启动），输出目录绝对路径、是否存在、包数量、逐包 `tileType/minZoom/maxZoom/installed` |
| 降级提示可定位原因 | `geoApi.packs()` 用 `request.get('/map/packs', { silent: true })`，调用方 `loadPacks()` 再 `.catch(() => [])` | **语义差异**：HTTP 404（旧 jar）/网络失败/空列表三种情况全部塌陷为 `[]`，页面只显示"内置中国底图"，用户与运维无法判断是"没装包"还是"后端缺模块" | `packs()` 保留失败原因（区分 `404/非 2xx` 与网络错误）；`MapView` 增加 `packsError` 状态，提示文案区分"未检测到瓦片包"与"地图接口不可用（请确认后端版本）"；仍复用 `el-alert`，不新增 toast |
| 发布物完整性 | `scripts/build-single-jar.ps1`：`vite build` → 清空 `server/src/main/resources/static` → 复制 `web/dist/*` → `mvnw package` | **产物差异**：现 jar 含 `com/cloudalbum/geo`（24 项）但**不含** `static/fonts/`、`static/geo/`，`index-*.js` 哈希与最新 `web/dist` 不一致 → 说明该 jar 是旧前端产物；构建链无任何断言，无法发现"缺模块/缺字体/前端未更新" | 新增 `scripts/check-release-artifact.ps1`，在 `build-single-jar.ps1`、`build-sidecar.ps1` 末尾调用；校验 geo 类、`static/index.html`、`static/fonts/...`、`static/geo/china.json` 存在，失败即阻断 |
| 字形分片可复现 | `web/public/fonts/Noto Sans Regular/*.pbf` 共 8 个分片（736KB），当前为**未跟踪文件**（`git status: ?? web/public/fonts/`；`.gitignore` 未忽略） | **输入差异**：干净克隆后 `web/dist` 无字体，symbol 层 `glyphs` 请求 404，AC-3 不成立；分片仅覆盖 U+0000–U+35FF（0-255…8448-8703），CJK 依赖 `localIdeographFontFamily` 由浏览器本地渲染 | 二选一（见开放问题）：纳入版本控制；或新增 `scripts/fetch-map-glyphs.ps1/.sh` 并从 Protomaps 官方 glyphs 源获取，构建前校验目录非空 |
| 文档与配置一致（AC-6） | `doc/16-部署与运维手册.md:206-220`、`doc/07-技术架构设计.md:1330-1338`、`web/src/views/map/MapView.vue:368/509` 的文案不一致（`data/maps` / `server/data/maps` / `${APP_DATA_DIR}/maps` 混用；`doc/07` 还列了代码中不存在的 `default-pack`） | **约定差异**：未声明"相对路径按进程工作目录解析"这一基准 | 统一为"相对路径基准 = 进程工作目录；开发态 = 仓库根 → `server/data/maps`；生产态 = `${APP_DATA_DIR}/maps`；桌面态 = 桌面数据目录 `/maps`"，同步修订四处文案与配置样例 |

### 1.1.3 需要新增的功能或接口

**A. 启动自检（后端，新增类，输入=运行期配置，输出=结构化日志）**
- 读取 `MapPackService.dir()` 与实际 `list()` 结果。
- 输出：`packDir`（绝对路径）、`exists`、`packCount`、逐包 `name/tileType/minZoom/maxZoom/installed/size`。
- 空列表时一条 `WARN`，含"如何安装"的提示（脚本名）；依赖 `app.map.offline`（默认 true）。

**B. 发布产物校验（脚本，输入=jar 与 `web/dist`，输出=退出码）**
- 必检项：`BOOT-INF/classes/com/cloudalbum/geo/api/GeoController.class`、`.../geo/service/MapPackService.class`、`BOOT-INF/classes/static/index.html`、`BOOT-INF/classes/static/fonts/Noto Sans Regular/0-255.pbf`、`BOOT-INF/classes/static/geo/china.json`。
- 可选强校验：jar 内 `static/geo` 与 `web/dist/geo` 内容一致（防止前端未重建）。

**C. 字形资源获取/校验（脚本，可选）**
- 输入：输出目录（默认 `web/public/fonts/Noto Sans Regular`）；输出：分片清单与缺失告警。
- 与发布校验共用"字体分片非空"判定。

**D. 前端包状态三态（契约扩展，非新增端点）**
- `no-pack` / `api-error` / `ok`，驱动不同 `el-alert` 文案；不引入新 HTTP 接口。

> 依赖关系：A 仅依赖 `MapPackService`（不改其契约）；B 依赖构建顺序；C 依赖 `web/public`；D 依赖既有 `/api/v1/map/packs` 的响应码语义。

## 1.2 存量功能详细分析

### 1.2.1 `MapPackService`（`com.cloudalbum.geo.service.MapPackService`）

| 维度 | 现状 | 设计约束 |
| --- | --- | --- |
| 接口契约 | `dir()` 返回规范化绝对路径并在需要时 `createDirectories`；`path(name)` 用 `[a-zA-Z0-9_-]{1,64}` 白名单防穿越；`list()` 返回 `List<MapPack>`（永不抛异常）；`describe(path)` 解析 header 失败时 `installed=false` 但**仍计入列表** | 不改方法签名；新增配置键必须保持"默认值可用"语义 |
| 业务规则 | 仅 `.pmtiles` 后缀参与扫描（大小写不敏感）；`tileType` 1=矢量、2/3/4/5=栅格；`list()` 无排序，多包时前端 `find` 结果取决于文件系统顺序 | 本需求不引入多包优先级（超出 AC 范围）；自检日志需打印全部包，便于发现"命中错包" |
| 扩展点 | 无钩子；目录路径只由单个 `@Value` 注入 | 优先"配置显式化"而非"代码扫描多目录"，避免隐式双源（见开放问题 1） |
| 约束 | 相对路径以**进程工作目录**为基准；`dir()` 有"创建目录"副作用（空目录也会被创建，容易被误判为"已配置"）；异常被吞掉，仅 `log.warn` 且不带路径 | 自检必须打印绝对路径，不能只看"目录存在" |

### 1.2.2 `GeoController.packFile`（Range 读取）

- 契约：`GET /api/v1/map/packs/{name}.pmtiles`，可选 `Range: bytes=start-end`。
- 规则：可读性校验 → 416（`start>end` 或越界）→ 206；响应头含 `Accept-Ranges: bytes`、`Content-Range: bytes start-end/size`；单次最多 32MB。
- 约束：解析只支持 `bytes=start-end` / `bytes=start-`，对 `bytes=-N`（suffix range）会落入 `parts[0].isBlank()` 分支而得到 `start=0`，语义偏差；`name` 非法时 `path()` 返回 `__invalid__.pmtiles` → 404（安全兜底）。
- 设计动作：不改实现；在验证用例中显式覆盖 `bytes=0-126`、`bytes=起始-`，并记录 suffix range 为已知限制（不在本缺陷范围）。

### 1.2.3 前端 `MapView` 选包与渲染

- `rasterPack` 要求 `installed && tileType ∈ {2,3,4,5}`；`vectorPack` 要求 `installed && tileType === 1`；`activePack = rasterPack ?? vectorPack`。
- 矢量分支：`pmtiles://${origin}/api/v1/map/packs/{name}.pmtiles` + `namedFlavor('light')` + 全量 `basemapLayers` + `labelsOnly` 中文标注层，`text-font` 统一为 `Noto Sans Regular`。
- 无包分支：仅 `geojson` + fill + line，**无 symbol 层**——这是"底图正常但无地名"的直接表现层原因。
- `glyphs` 为相对根路径，dev 由 Vite 提供 `web/public/fonts`，生产由 `SpaWebConfig` 的 `classpath:/static/` 提供 → 字体必须进入 `web/dist` 才会进 jar。
- `map.on('error', () => {})` 静默吞掉所有渲染错误（含 glyph 404），**掩盖了 AC-3 的失败信号**；设计将验证手段前移到浏览器 Network + 发布校验，而非改该错误处理（避免噪声回归）。

---
# 二、增量设计方案

## 2.1 实现模型

### 2.1.1 上下文视图

```plantuml
@startuml
skinparam componentStyle rectangle
left to right direction

actor "浏览器 / 地图页" as Browser
component "Vite Dev Server\n(:5173, 静态 /fonts /geo)" as Vite
component "Spring Boot (:8080)\nGeoController (/api/v1/map/*)" as Api
component "SpaWebConfig\nclasspath:/static/" as Spa
database "文件系统\n<MAP_PACK_DIR>" as FS

Browser --> Vite : GET /fonts/{stack}/{range}.pbf（dev）\nGET /geo/china.json
Browser --> Api : GET /api/v1/map/packs（JSON，每次进页/刷新）
Browser --> Api : GET /api/v1/map/packs/{name}.pmtiles\nRange: bytes=…（多次，偶发）
Browser --> Api : GET /api/v1/map/clusters?bbox=…（移动/缩放，频繁）
Browser --> Spa : GET /assets/*.js、/fonts/*.pbf（prod 单 jar）
Api --> FS : Files.list(PMTiles) / FileChannel 读区间
Spa --> FS : classpath:/static（打包期固化）
@enduml
```

要点：字体与 `china.json` 有两条来源（dev 走 Vite、prod 走 jar 内静态资源），这两条路径都是**构建产物**，不是运行期配置；瓦片包是唯一"运行期按目录扫描"的输入，因此目录基准漂移是唯一会造成"有包却不显示地名"的运行期变量。

### 2.1.2 服务/组件总体架构

```plantuml
@startuml
skinparam componentStyle rectangle

package "后端 geo 模块" {
  [GeoController\n/map/packs, /map/packs/{name}.pmtiles] as Ctrl
  [MapPackService\ndir() / path() / list() / describe()] as Svc
  [MapPackStartupReporter\n(新增，只读诊断)] as Reporter
  [PMTilesReader\nheader / directory / tile] as Reader
}
package "配置" {
  [application.yml\napp.map.pack-dir] as Cfg
  [application-dev.yml\napp.map.pack-dir=./server/data/maps] as CfgDev
  [application-desktop.yml\napp.map.pack-dir] as CfgDesk
}
package "构建与运维脚本" {
  [run-dev.ps1\n包目录探针（只读）] as RunDev
  [fetch-china-pmtiles.ps1/.sh] as Fetch
  [install-map-pack.ps1/.sh] as Install
  [build-single-jar.ps1\n→ check-release-artifact.ps1] as Build
}
package "前端" {
  [MapView.vue\nactivePack / glyphs / 降级 alert] as View
  [geo.ts\npacks(): 区分 404 与网络错误] as ApiTs
}

Cfg --> Svc
CfgDev --> Svc
CfgDesk --> Svc
Ctrl --> Svc
Svc --> Reader
Reporter --> Svc : ApplicationReadyEvent
View --> ApiTs
ApiTs --> Ctrl
Build --> Fetch : 文档引用
Install --> Svc : 写入同一目录
RunDev --> Svc : 启动后探针校验
@enduml
```

依赖频率：`View → /map/packs` 每次进页 1 次；`clusters` 随视口变化（十几到几十次）；`.pmtiles` Range 请求由 pmtiles 协议按需发起（首次 2~5 次，之后缓存）。

### 2.1.3 实现设计文档

#### 根因链条（三因同象）

```plantuml
@startuml
start
:用户打开 /map;
:前端 loadPacks() → GET /api/v1/map/packs;
if (后端是否为旧 jar？) then (是：无 com.cloudalbum.geo)
  :404 → catch(()=>[]) → packs=[];
else (否)
  if (MapPackService.dir() 解析到哪个目录？) then (cwd=/repo → /repo/data/maps)
    :目录无 .pmtiles → packs=[];
  else (cwd=/repo/server → /repo/server/data/maps)
    :packs=[china]
  endif
endif
if (packs 为空？) then (是)
  :activePack=null;
  :渲染 china.json 的 fill/line（无 symbol 层）;
  :页面仅显示“内置中国底图”提示;
  :结果：底图有轮廓、无任何地名;
  stop
else (否)
  :注册 pmtiles:// 协议;
  :basemapLayers + labelsOnly(zh-Hans);
  :symbol 层请求 glyphs /fonts/Noto Sans Regular/*.pbf;
  if (字体存在于产物？) then (否)
    :glyph 404 → map.on('error') 静默吞掉 → 地名仍不显示;
  else (是)
    :地名显示（CJK 由 localIdeographFontFamily 本地渲染）;
  endif
endif
stop
@enduml
```

| 链条 | 触发条件 | 证据 | 归属 AC |
| --- | --- | --- | --- |
| **因 1：目录基准漂移** | `run-dev.ps1` 以仓库根为 cwd，`@Value` 默认 `./data/maps` | `MapPackService.java:38-42`、`scripts/run-dev.ps1:19-25`、`server/data/maps/china.pmtiles` 存在而 `<repo>/data/maps` 不存在 | AC-1、AC-2、AC-6 |
| **因 2：旧 jar 缺模块** | 旧产物早于 `com.cloudalbum.geo` 引入，`/api/v1/map/*` 404 | `server/pom.xml` `build` 段无 exclude（说明不是排除配置问题）；当前 jar 已含 24 个 geo 条目；spec 现状证据 | AC-4 |
| **因 3：产物未重建/缺字形** | 当前 jar 的 `static/assets/index-*.js` 哈希 ≠ `web/dist`，且 jar 内无 `static/fonts`、`static/geo` | `unzip -l` 对比结果；`web/public/fonts` 为未跟踪文件 | AC-2、AC-3 |

#### 候补方案取舍（spec 4 个候补）

| 方案 | 内容 | 取舍 | 理由 |
| --- | --- | --- | --- |
| 候补 1：配置修正 | `application-dev.yml` 加 `app.map.pack-dir: ./server/data/maps` | **采纳（作为 dev 显式覆盖）** | 最小改动即让 AC-1 成立；但单独使用会把"开发态特例"固化，且生产/桌面仍依赖隐式默认值 |
| 候补 2：启动脚本修正 | `run-dev.ps1` 改为在 `server` 目录启动 | **不采纳** | 会把 cwd 基准从 `<repo>` 改为 `<repo>/server`，连带改变 `cache-dir/upload-dir/backup-dir`、`logging.file`、H2 相对路径；仓库根 `data/` 与 `server/data/` 已两套并存，改动会制造第三套；且 `run-prod.ps1` 在用户任意 cwd 运行，问题依旧 |
| 候补 3：默值/脚本统一 | 运行期默认值与 `install-map-pack`、`fetch-china-pmtiles` 默认 `PackDir` 对齐 | **采纳（主方案）** | 一处配置定义"契约"，脚本与运行期同源；且保留 env 覆盖能力 |
| 候补 4：启动自检 | 启动时记录扫描目录与识别包数 | **采纳（增强可观测性）** | 本缺陷复现成本高、现象易被误判为"前端渲染坏"；一条 WARN 即可定位，成本极低 |
| 补充 A：发布产物校验 | `check-release-artifact.ps1` 断言 geo/静态资源/字体 | **采纳** | 因 2、因 3 无法被运行期配置修复，必须由构建门禁覆盖 |
| 补充 B：前端三态提示 | 区分"无包"与"接口不可用" | **采纳** | AC-5 要求"明确降级提示"；当前把 404 与空列表合并，运维无法判断根因 |
| 补充 C：双目录回退扫描 | 同时扫描 `./data/maps` 与 `./server/data/maps` | **不采纳（默认）**，列为开放问题 | 隐式多源会让"到底读的是哪个目录"更难诊断，且与 AC-6"约定一致"方向相反 |

**推荐组合：候补 3 + 候补 1 + 候补 4 + 补充 A/B。** 效果：开发态由 `application-dev.yml` 显式指向 `server/data/maps`；生产/桌面由 `${APP_DATA_DIR}/maps` 同源于既有数据目录约定；任何漂移都能在启动日志与发布校验两处被发现。

#### 配置解析优先级（设计约定）

```
MAP_PACK_DIR（最高，运维逃生口）
  > profile 内的 app.map.pack-dir
  > APP_DATA_DIR + /maps
  > ./data/maps（相对进程工作目录）
```

相对路径一律"按进程工作目录解析"，并在启动自检日志中打印解析后的绝对路径（这是 AC-6 的核心可验证对象）。

#### 影响面分析

| 场景 | 当前行为 | 改动后行为 | 影响 |
| --- | --- | --- | --- |
| 开发（`run-dev.ps1` / `dev-desktop.ps1`，cwd=仓库根） | `<repo>/data/maps`（无包） | `<repo>/server/data/maps`（命中 china） | 仅地图生效；其它 `./data/*` 基准不变 |
| 生产（`run-prod.ps1`，设 `APP_DATA_DIR=<repo>/data`） | `./data/maps` 相对**调用者 cwd**（可能完全错误） | `${APP_DATA_DIR}/maps` = `<repo>/data/maps` | 与 `cache/uploads/backup/db` 同源，正确；已有部署需把包放到 `$APP_DATA_DIR/maps` |
| 单 jar 手工 `java -jar`（未设 `APP_DATA_DIR`） | `./data/maps` 相对当前 cwd | 同上（默认值不变） | 不回归；可用 `MAP_PACK_DIR` 显式指定 |
| 桌面（sidecar，profile=desktop） | `./data/maps` 相对 sidecar cwd | 显式 `${APP_DATA_DIR:./data}/maps` | 桌面端默认不带 65MB 包，走 AC-5 降级路径；不引入崩溃风险 |
| 其它工作目录相关配置（`cache-dir`、`upload-dir`、`backup-dir`、`logging.file`、H2 url） | 各自 `./data/...` | **不改** | 这是拒绝候补 2 的直接原因 |
| 前端 dev（Vite 5173） | `/fonts/*` 来自 `web/public` | 不变 | 字体缺失时不报错而是静默失败，故新增构建校验 |
| 单 jar 前端静态资源 | 可能为陈旧 dist（当前即如此） | 构建脚本强制重建 + 校验 | 消除"代码已修、产物仍旧"的假阴性 |

#### 启动自检时序

```plantuml
@startuml
participant "Spring Boot" as Boot
participant "MapPackStartupReporter" as Rep
participant "MapPackService" as Svc
participant "文件系统" as FS
participant "运维/日志" as Log

Boot -> Rep : ApplicationReadyEvent
Rep -> Svc : dir()
Svc -> FS : toAbsolutePath().normalize()
Svc --> Rep : Path（已 createDirectories）
Rep -> Svc : list()
Svc -> FS : Files.list(*.pmtiles) + readHeader
FS --> Svc : entries
Svc --> Rep : List<MapPack>
Rep -> Log : INFO map.pack-dir=<abs> exists=<bool> packs=<n>
alt packs 为空
  Rep -> Log : WARN 未识别到瓦片包 /map 将降级为内置底图（无地名）
end
@enduml
```

自检**只读 + 只记日志**：不修改 `MapPackService` 契约、不阻塞启动、不因目录缺失而失败（否则会与"无包也可用"的降级矩阵冲突）。

## 2.2 接口设计

### 2.2.1 总体设计

| 分类 | 接口/契约 | 稳定性 | 变更策略 |
| --- | --- | --- | --- |
| 配置契约 | `app.map.pack-dir`、`app.map.offline`、环境变量 `MAP_PACK_DIR` / `APP_DATA_DIR` | 稳定 | 只新增键；默认值语义不变（`./data/maps`） |
| HTTP 契约 | `GET /api/v1/map/packs`、`GET /api/v1/map/packs/{name}.pmtiles`、`GET /api/v1/map/clusters` | 稳定 | 本需求**不改** URL/字段/状态码 |
| 日志契约 | 启动自检 INFO/WARN 行（固定字段名） | 实验（供人读与脚本 grep） | 字段名保持稳定，新增字段只追加 |
| 脚本契约 | `fetch-china-pmtiles` / `install-map-pack` / `check-release-artifact` 参数 | 稳定 | 新增可选参数，不破坏既有调用 |
| 前端内部契约 | `geoApi.packs()` 失败原因透出（`no-pack` / `api-error`） | 稳定（组件内） | 仅 `MapView` 消费 |

### 2.2.2 接口清单

#### ① 配置：`app.map.pack-dir`

```yaml
# server/src/main/resources/application.yml（app 段内新增）
app:
  map:
    offline: true
    # 相对路径按“进程工作目录”解析；生产由 APP_DATA_DIR 决定，运维可用 MAP_PACK_DIR 覆盖
    pack-dir: ${MAP_PACK_DIR:${APP_DATA_DIR:./data}/maps}
```

```yaml
# server/src/main/resources/application-dev.yml（新增覆盖）
app:
  map:
    # 开发态 cwd = 仓库根（run-dev.ps1 / dev-desktop.ps1 均 Set-Location root）
    pack-dir: ${MAP_PACK_DIR:./server/data/maps}
```

```yaml
# server/src/main/resources/application-desktop.yml（新增，显式化避免依赖 sidecar cwd）
app:
  map:
    pack-dir: ${MAP_PACK_DIR:${APP_DATA_DIR:./data}/maps}
```

- **业务说明**：声明瓦片包扫描目录，使配置、脚本、文档三处同源。
- **前置条件**：目录不存在时由 `MapPackService.dir()` 创建（保持现行为）。
- **后置条件**：`GET /map/packs` 扫描到该目录；启动自检打印其绝对路径。
- **异常映射**：路径非法/不可创建 → `list()` 返回空（现状），自检输出 `exists=false` 的 WARN。
- **兼容性**：未设置任何新变量时行为与现状完全一致（`./data/maps`），不破坏既有部署。

#### ② 启动自检日志（新增 `MapPackStartupReporter`）

```java
// 关键片段（非最终实现）：只读诊断，不参与业务
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.map.offline", havingValue = "true", matchIfMissing = true)
public class MapPackStartupReporter {
    private final MapPackService mapPackService;

    @EventListener(ApplicationReadyEvent.class)
    public void report() {
        Path dir = mapPackService.dir();
        List<GeoDtos.MapPack> packs = mapPackService.list();
        log.info("map.pack-dir={} exists={} packs={}", dir, Files.isDirectory(dir), packs.size());
        packs.forEach(p -> log.info("map.pack name={} tileType={} z={}-{} installed={} size={}",
                p.name(), p.tileType(), p.minZoom(), p.maxZoom(), p.installed(), p.size()));
        if (packs.isEmpty()) {
            log.warn("map.pack 未识别到瓦片包（{}），/map 将降级为内置中国国界底图（无地名）。"
                    + "开发态请执行 scripts/fetch-china-pmtiles.ps1 或把 .pmtiles 放入该目录。", dir);
        }
    }
}
```

- **前置条件**：`MapPackService` 已就绪；`app.map.offline` 默认 true。
- **后置条件**：启动日志可回答"读的是哪个目录、有几个包、header 是否可解析"，不改变任何运行状态。
- **异常映射**：`list()` 内部已吞异常；自检不做额外兜底，避免重复告警。

#### ③ 发布产物校验（新增 `scripts/check-release-artifact.ps1`）

```powershell
# 关键片段：任一缺失即 exit 1，阻断发布
param([string]$Jar = "server/target/cloudalbum-server-0.1.0.jar")
$required = @(
  "BOOT-INF/classes/com/cloudalbum/geo/api/GeoController.class",
  "BOOT-INF/classes/com/cloudalbum/geo/service/MapPackService.class",
  "BOOT-INF/classes/static/index.html",
  "BOOT-INF/classes/static/geo/china.json",
  "BOOT-INF/classes/static/fonts/Noto Sans Regular/0-255.pbf"
)
$zip = [System.IO.Compression.ZipFile]::OpenRead((Resolve-Path $Jar))
try {
  $names = $zip.Entries | ForEach-Object { $_.FullName }
  $missing = $required | Where-Object { $names -notcontains $_ }
  if ($missing) { $missing | ForEach-Object { Write-Error "缺少发布条目：$_" }; exit 1 }
  Write-Host "发布物校验通过：geo + 静态资源 + 字形齐全"
} finally { $zip.Dispose() }
```

- **业务说明**：把"jar 必须含 geo 模块与前端产物"从口头约定变成门禁（对应 spec 开放问题 2）。
- **调用点**：`build-single-jar.ps1`、`build-sidecar.ps1` 末尾（`-DskipTests package` 之后）。
- **异常映射**：退出码 1 → 上层脚本抛出"发布物校验失败"，不产出可发布 jar。

#### ④ 前端包状态三态（`geo.ts` + `MapView.vue`）

```ts
// web/src/api/modules/geo.ts：保留失败原因，避免 404 与空列表塌陷
packs(): Promise<MapPack[]> {
  return request.get<MapPack[]>('/map/packs', { silent: true })
}

// web/src/views/map/MapView.vue：三态驱动提示
const packsError = ref<'none' | 'api' | 'empty'>('none')
async function loadPacks(): Promise<void> {
  try {
    packs.value = await geoApi.packs()
    packsError.value = packs.value.length ? 'none' : 'empty'
  } catch {
    packs.value = []
    packsError.value = 'api'
  }
}
```

| 状态 | 触发 | 提示（复用 `el-alert`，不新增 toast） |
| --- | --- | --- |
| `none` | 有包且 `installed` | 成功条：`底图：china（z0-8）` |
| `empty` | 200 且 `[]` | 信息条：`未检测到瓦片包（目录：…）`；`/map` 使用内置中国国界，**地名不可用**，安装后自动切换 |
| `api` | 非 2xx / 网络错误 | 警告条：`地图服务不可用（请确认后端版本包含 geo 模块）`，可重试刷新 |

- **前置条件**：`request` 层已支持 `silent`（不弹全局 toast），现网已满足。
- **后置条件**：同一时刻最多 1 条地图状态提示 + 0 个 toast；满足 AC-5"不出现重复 toast"。
- **异常映射**：错误对象只用于分类，不在页面暴露堆栈。

#### ⑤ HTTP 契约（不变，仅验证）

| 请求 | 期望 | 失败语义 |
| --- | --- | --- |
| `GET /api/v1/map/packs` | 200，`data[0].name=china`、`tileType=1`、`minZoom=0`、`maxZoom=8`、`installed=true` | 404 → 旧 jar / 缺 geo 模块 |
| `GET /api/v1/map/packs/china.pmtiles` + `Range: bytes=0-126` | 206，`Content-Range: bytes 0-126/<size>`，`Accept-Ranges: bytes` | 404 → 目录未命中；416 → 区间非法 |
| `GET /api/v1/map/clusters?libraryId=1&zoom=3&bbox=…` | 200（无包时也 200） | 404 → 旧 jar；400 → bbox 非法 |
| `GET /fonts/Noto%20Sans%20Regular/0-255.pbf` | 200，`application/x-protobuf` | 404 → 字体未进产物 |

## 2.3 数据模型

### 2.3.1 设计目标

- **无新增领域对象与持久化结构**：瓦片包仍是文件系统实体（`.pmtiles`），元数据每次扫描由 `PMTilesReader.Header` 解析得到。
- 新增的 `MapPackStartupReport` 只是启动期诊断值对象（不落库、不对外暴露）。
- 兼容性目标：`GeoDtos.MapPack` 字段零变更，前端 `MapPack` 类型零变更 → 无 API 兼容风险。

### 2.3.2 模型实现

```plantuml
@startuml
class MapPack <<record>> {
  name
  version
  installed
  attribution
  path
  size
  minZoom
  maxZoom
  bbox
  sha256
  tileType
}
class MapPackService {
  dir() : Path
  path(name) : Path
  list() : List<MapPack>
  describe(path) : MapPack
  tile(pack, z, x, y) : Tile
}
class MapPackStartupReporter {
  report() : void
}
class PMTilesHeader <<record>> {
  tileType
  minZoom
  maxZoom
  minLon
  minLat
  maxLon
  maxLat
}

MapPackService --> MapPack : 产生 0..*
MapPackStartupReporter --> MapPackService : 读取
MapPackService --> PMTilesHeader : 解析 0..1
@enduml
```

生命周期：进程启动 → 自检扫描（0 或 N 个 `MapPack`）→ 前端每次进页调用 `list()` 重新扫描 → 安装/删除包后前端手动"刷新"重新扫描。包对象是**瞬时值对象**，不缓存、无持久状态，因此本需求不需要数据迁移。
---

## 2.4 文件级改动清单

> 标记：**[必改]** 直接影响 AC；**[建议]** 提升可观测性/一致性；**[可选]** 依赖开放问题决策。本阶段仅设计，不含实施。

| # | 文件 | 类型 | 改动要点 | 关键片段 |
| --- | --- | --- | --- | --- |
| 1 | `server/src/main/resources/application.yml` | 配置 | 在 `app` 段新增 `map.offline`、`map.pack-dir`，与 `cache-dir` 等保持同一 `${APP_DATA_DIR}` 基准 | 见 2.2.2 ① |
| 2 | `server/src/main/resources/application-dev.yml` | 配置 | 覆盖为 `${MAP_PACK_DIR:./server/data/maps}`，声明"dev cwd=仓库根" | 见 2.2.2 ① |
| 3 | `server/src/main/resources/application-desktop.yml` | 配置 | 显式声明 `${MAP_PACK_DIR:${APP_DATA_DIR:./data}/maps}`，解除对 sidecar cwd 的隐式依赖 | 见 2.2.2 ① |
| 4 | `server/src/main/java/com/cloudalbum/geo/service/MapPackStartupReporter.java` | 新增类 | `ApplicationReadyEvent` 只读自检；`@ConditionalOnProperty(app.map.offline, matchIfMissing=true)` | 见 2.2.2 ② |
| 5 | `server/src/main/java/com/cloudalbum/geo/service/MapPackService.java` | 微调（建议） | 仅把 `list()` 扫描失败日志补上目录与异常类名（`log.warn("map.packs scan failed dir={}", dir, e)`）；**契约不变** | 1 行日志增强 |
| 6 | `scripts/run-dev.ps1` | 脚本 | 后端启动前只读探针：解析包目录、统计 `*.pmtiles`、打印绝对路径；不一致时提示；**不改 cwd、不改 `./data` 基准** | 见下方 A |
| 7 | `scripts/dev-desktop.ps1` | 脚本 | 复用 A 的探针函数（可抽 `scripts/lib/map-pack-probe.ps1`） | 同 A |
| 8 | `scripts/fetch-china-pmtiles.ps1` / `.sh` | 脚本 | 默认 `Out` 保持 `server/data/maps/china.pmtiles`（= dev 配置）；结束时打印**写入绝对路径**与"运行期读取路径（dev）" | 见下方 B |
| 9 | `scripts/install-map-pack.ps1` / `.sh` | 脚本 | 默认 `PackDir` 保持 `server/data/maps`；结束时对比目标目录是否为运行期目录，不一致则 `Write-Warning` | 同 B |
| 10 | `scripts/build-single-jar.ps1` | 脚本 | `package` 改 `clean package`；末尾调用 `check-release-artifact.ps1` | 见下方 C |
| 11 | `scripts/check-release-artifact.ps1` | 新增脚本 | 断言 geo 类 + `static/index.html` + `static/geo/china.json` + `static/fonts/.../0-255.pbf`；失败 `exit 1` | 见 2.2.2 ③ |
| 12 | `scripts/build-sidecar.ps1` | 脚本 | 同样改为 `clean package` 并调用校验（sidecar 与单 jar 共用同一产物） | 同 C |
| 13 | `scripts/fetch-map-glyphs.ps1` / `.sh` | 新增脚本（可选） | 从 Protomaps 官方 glyphs 源拉取 `Noto Sans Regular` 全量分片到 `web/public/fonts/`；幂等、跳过已存在 | 见下方 D |
| 14 | `web/src/api/modules/geo.ts` | 前端 | `packs()` 不再静默吞错，交由调用方分类；保持 `silent: true`（不弹 toast） | 见 2.2.2 ④ |
| 15 | `web/src/views/map/MapView.vue` | 前端 | ① `packsError` 三态 + 两条 `el-alert` 文案；② 副标题与抽屉文案去掉会漂移的 `data/maps` 字面值，改为"本地瓦片包目录"；③ 保留 `glyphs` 与 `localIdeographFontFamily` | 见 2.2.2 ④ |
| 16 | `doc/16-部署与运维手册.md` | 文档 | §5.1/§5.2 统一表述：相对路径基准 = 进程工作目录；dev=`server/data/maps`、prod=`${APP_DATA_DIR}/maps`、desktop=桌面数据目录 `/maps`；补充"地名依赖矢量包 symbol 层 + 字形"说明 | 表格重写（见 2.7 约定） |
| 17 | `doc/07-技术架构设计.md` | 文档 | §16.4 配置样例与真实 `application.yml` 对齐；删除不存在的 `default-pack`；§16.5 降级矩阵明确"无包 = 无地名" | YAML 样例修订 |
| 18 | `web/public/fonts/`（含 `Noto Sans Regular/*.pbf`） | 资源（可选） | 若决策"纳入版本控制"：`git add` 8 个分片（736KB），并在 `.gitignore` 中确认为白名单 | 无（资源提交） |

### A. `run-dev.ps1` 包目录探针（关键片段）

```powershell
# 只读探针：不改变 cwd，不影响 cache/upload/log 的相对基准
$packDir = if ($env:MAP_PACK_DIR) { $env:MAP_PACK_DIR } else { Join-Path $root "server/data/maps" }
$packs = @(Get-ChildItem -Path $packDir -Filter *.pmtiles -File -ErrorAction SilentlyContinue)
Write-Host "瓦片包目录: $packDir （识别 $($packs.Count) 个）" -ForegroundColor Cyan
if ($packs.Count -eq 0) {
    Write-Warning "未发现 .pmtiles；/map 将使用内置中国国界底图（无地名）。执行 scripts/fetch-china-pmtiles.ps1 可下载 china 包。"
}
```

### B. 脚本写入路径与运行期路径对齐提示（关键片段）

```powershell
# fetch/install 脚本末尾
$absOut = (Resolve-Path $Out).Path
Write-Host "已写入: $absOut"
if ($absOut -ne (Join-Path $root "server/data/maps/china.pmtiles")) {
    Write-Warning "写入路径与开发态默认读取路径(server/data/maps)不一致，请确认 MAP_PACK_DIR。"
}
```

### C. `build-single-jar.ps1` 构建门禁（关键片段）

```powershell
& "$root/server/mvnw.cmd" -f "$root/server/pom.xml" -DskipTests clean package
if ($LASTEXITCODE -ne 0) { throw "后端打包失败" }
& "$PSScriptRoot/check-release-artifact.ps1" -Jar "$root/server/target/cloudalbum-server-0.1.0.jar"
if ($LASTEXITCODE -ne 0) { throw "发布物校验失败：jar 缺少 geo 模块或前端/字形资源" }
```

### D. 字形分片获取（可选，关键片段）

```powershell
param([string]$Out = "web/public/fonts/Noto Sans Regular")
New-Item -ItemType Directory -Force $Out | Out-Null
$base = "https://raw.githubusercontent.com/protomaps/basemaps/main/assets/fonts/Noto Sans Regular"
# 仅补齐缺失分片，幂等
$ranges = 0..255 | ForEach-Object { "$($_ * 256)-$([math]::Min($_ * 256 + 255, 65535)).pbf" }
foreach ($r in $ranges) { if (-not (Test-Path (Join-Path $Out $r))) { curl.exe -sSL -o (Join-Path $Out $r) "$base/$r" } }
```

> 说明：字形 URL 需在实施时确认上游路径；脚本必须幂等、失败可重试，并在 `check-release-artifact.ps1` 中校验"至少包含 `0-255.pbf`"。

## 2.5 验证方案

| 步骤 | 对应 AC | 操作 | 通过判据 |
| --- | --- | --- | --- |
| V1 接口校验（dev） | AC-1 | `scripts/run-dev.ps1` 启动后 `curl -s -H "Authorization: Bearer <token>" http://localhost:8080/api/v1/map/packs` | 200；`data` 非空；`china` 的 `tileType=1`、`minZoom=0`、`maxZoom=8`、`installed=true`；启动日志含 `map.pack-dir=<repo>\server\data\maps packs=1` |
| V2 页面地名渲染 | AC-2 | 浏览器打开 `/map`（登录后），必要时刷新 | 顶部提示为成功条 `底图：china（z0-8）`；z3/z5 下可见北京、上海、成都、香港、日本、韩国中文地名；截图归档 `screenshots/map-labels/` |
| V3 字体 pbf | AC-3 | DevTools → Network 过滤 `pbf`；并检查 Console | 所有 `/fonts/Noto Sans Regular/*.pbf` 为 200（允许 0 请求，若全部走 `localIdeographFontFamily` 本地渲染，则需在 Console 无 glyph 相关错误）；无 `Failed to load glyphs`、无瓦片 4xx/5xx |
| V4 Range 请求 | AC-2/AC-4 | `curl -s -D- -o NUL -H "Range: bytes=0-126" http://localhost:8080/api/v1/map/packs/china.pmtiles` | `206`；`Content-Range: bytes 0-126/<size>`；`Accept-Ranges: bytes`；pmtiles 协议在 Network 中呈现多个 206 |
| V5 单 jar 回归 | AC-4 | `scripts/build-single-jar.ps1`（含 clean + 校验）→ `scripts/run-prod.ps1` | 校验脚本通过；jar 内含 `com/cloudalbum/geo/**`、`static/fonts/**`、`static/geo/china.json`；`/api/v1/map/packs` 与 `/api/v1/map/clusters` 均非 404（packs 200 非空） |
| V6 无包降级 | AC-5 | 以 `MAP_PACK_DIR=<临时空目录>` 启动后端，刷新 `/map` 3 次 | 仍渲染内置中国国界；仅 1 条信息条 `未检测到瓦片包…地名不可用`；toast 计数 0；启动日志 1 条 WARN |
| V7 接口异常态 | AC-5 | 让 `/map/packs` 返回 404（如停用 geo 模块的旧 jar，或代理返回 404） | 页面显示警告条 `地图服务不可用（请确认后端版本包含 geo 模块）`，与"无包"提示区分；无重复 toast |
| V8 文档一致性 | AC-6 | 对照 `application*.yml`、`run-dev.ps1`、`fetch/install` 脚本、`doc/07`、`doc/16`、`MapView` 文案 | 五处对"相对路径基准/开发态目录/生产态目录"的表述完全一致，无 `data/maps` 与 `server/data/maps` 混用 |
| V9 自动化回归 | 全部 | `npm --prefix web test`、`server\mvnw.cmd -f server/pom.xml test` | 前端既有用例通过；后端全量通过（参考基线 51/51） |
| V10 已知无关项隔离 | Risk | 观察 Vite 启动日志 | 若出现 esbuild 崩溃，记录为 Windows 环境既有风险，不计入本需求失败 |

补充：V2/V3 建议使用 `screenshots/current-map/`、`screenshots/map-labels/` 既有截图对比法（同视口、同 zoom）。

## 2.6 风险与回滚

| 风险 | 触发条件 | 影响 | 缓解 | 回滚 |
| --- | --- | --- | --- | --- |
| R1 默认值语义变化影响既有部署 | 已有部署未设 `APP_DATA_DIR` 且 cwd 不在 `data/` 同级 | 升级后扫描目录变化，可能出现"包不见了" | 启动自检打印绝对路径；提供 `MAP_PACK_DIR` 逃生口；发布说明中单列此项 | 删除 `app.map.pack-dir` 行即恢复 `./data/maps`（注解默认值仍在） |
| R2 dev 覆盖依赖"cwd=仓库根" | 用户从其它目录调用 `run-dev.ps1` 的等价命令 | 相对路径再次漂移 | 探针打印绝对路径，且 `run-dev.ps1` 自身 `Set-Location $root` | 用 `MAP_PACK_DIR` 绝对路径覆盖 |
| R3 字体未纳入版本控制 | 干净克隆 / CI 构建 | `glyphs` 404 → 地名不显示（且被 `map.on('error')` 静默） | 决策后提交字体或加 fetch 脚本；构建门禁校验 `0-255.pbf` | 移除字形依赖不可行（会退化地名为无），只能补资源 |
| R4 65MB 包不会随仓库分发 | `server/data/` 被 `.gitignore` 忽略 | 新环境无包 → 地名缺失，AC-2 仅对"已下发数据目录"成立 | 启动 WARN + 页面提示 + `fetch-china-pmtiles` 指引；文档明示 | 无需回滚（属既有事实），需在验收说明中标注前置条件 |
| R5 发布门禁阻断既有不合规产物 | 历史 jar 缺资源 | `build-single-jar.ps1` 直接失败 | 校验脚本输出缺失条目清单，便于一次修复 | 以 `-SkipArtifactCheck` 临时跳过（仅限调试，需用户确认是否提供） |
| R6 桌面端无包 | sidecar 未预置 `maps/` | 桌面端无名地名（降级可用） | 明确走 AC-5 路径；如需地名，后续单独评估包体积 | 无需回滚 |
| R7 多包场景选中非预期包 | 目录内存在多个 `.pmtiles` | 可能选了小范围/无标注的包 | 自检日志列出全部包与 bbox/zoom，便于定位 | 删除多余包或统一命名规范（超出本需求） |
| R8 前端提示改动的样式回归 | `el-alert` 文案/数量变化 | 页面布局轻微变化 | 复用现有 `.offline-hint` 样式与位置，只改文案与条件 | 还原 `MapView.vue` 提示段落 |

**整体回滚策略**：改动分为三类，可独立回退——① 配置（3 个 yml，删除即回到注解默认值）；② 新增诊断与脚本（删文件 + 移除调用点，业务零影响）；③ 前端提示（单文件段落回退）。`MapPackService` / `GeoController` 契约不改，因此不存在 API 级回滚成本。

## 2.7 需要用户决策的开放问题

| 编号 | 问题 | 备选 | 建议 |
| --- | --- | --- | --- |
| Q1 | 是否保留 `data/maps` 作为兼容回退（同时扫描两个目录）？ | A. 不扫描多目录（推荐）；B. 主目录为空时回退 `<cwd>/data/maps`；C. 永远同时扫描并合并 | 选 **A**：多目录会让"读到哪个包"不可解释，与 AC-6 冲突；用启动自检 + `MAP_PACK_DIR` 覆盖替代兼容逻辑 |
| Q2 | 是否将"jar 含 geo 模块"纳入发布前自动检查？ | A. 阻断构建（推荐）；B. 仅告警；C. 不检查 | 选 **A**，并同步覆盖 `build-sidecar.ps1` |
| Q3 | 字体 pbf 如何入库？ | A. 提交 `web/public/fonts`（736KB，推荐）；B. 新增 fetch 脚本、不入库；C. 两者并存（入库 + 校验） | 倾向 **C**：入库保证可复现，脚本用于补全/升级分片 |
| Q4 | 65MB `china.pmtiles` 是否进入发行物（安装包/镜像）？ | A. 不进，保留 fetch 脚本 + 文档（现状）；B. 作为可选资源包随发布提供；C. 直接打入单 jar | 选 **A** 或 **B**；**C 不可取**（jar 膨胀 65MB 且更新困难） |
| Q5 | 桌面端是否需要预置瓦片包以支持离线地名？ | A. 不预置，走降级提示；B. 单独提供"地图资源包"下载 | 需产品决策，默认 **A** |
| Q6 | 是否修复 `packFile` 的 suffix Range（`bytes=-N`）支持？ | A. 本次不修（推荐，超出 AC）；B. 顺手补齐 | 选 **A**，作为独立技术债记录 |

## 2.8 实施顺序建议（供后续任务分解参考）

1. 配置三件套（#1-#3）+ 启动自检（#4-#5）→ 立即满足 AC-1。
2. 前端三态与文案（#14-#15）→ 满足 AC-5，并为验证提供可区分信号。
3. 脚本对齐与探针（#6-#9）→ 满足 AC-6 的脚本侧。
4. 构建门禁（#10-#12）+ 字体资源决策（#13/#18）→ 满足 AC-3、AC-4。
5. 文档修订（#16-#17）→ 收敛 AC-6。
6. 按 2.5 执行 V1-V9，归档截图与日志。