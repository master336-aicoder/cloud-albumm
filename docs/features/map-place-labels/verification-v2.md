---
feature_ids: [F-MAP-01]
topics: [maven, pmtiles, glyphs, verification]
doc_kind: report-v2
created: 2026-11-17
spec: ./spec-v2.md
design: ./design-v2.md
tasks: ./tasks-v2.md
baseline: ./verification.md
---

# F-MAP-01 验证记录 v2（Maven 仓库 / 瓦片包正本化 / 字形补齐 / V7）

> 本文件替代 v1 中已失效的结论；V3 的“全部 200 即通过”**已作废**。凡沿用 v1 证据的条目均显式标注。

## 1. 环境基线（2026-11-17）

| 项 | 实测 |
| --- | --- |
| `C:\Users\Administrator\.m2` | 目录（已恢复；异常文件备份为 `.m2.broken-20261117`，0 字节，保留） |
| 用户级 `settings.xml` | 新建，仅 `<localRepository>D:\maven\repo</localRepository>`；sha256 `e0dac4a9…c47765d` |
| Maven Wrapper | Apache Maven 3.10.0（`mvnw -v`） |
| `settings.localRepository` | `D:\maven\repo`（`help:evaluate -DforceStdout`） |
| 瓦片包正本 | `data/maps/china.pmtiles`，64,937,232 B，sha256 `4418db7f16704e69a56dea61c7fe550ef97ff800507683117084c261cb9f6827` |
| 重复副本 | `server/data/maps/china.pmtiles`（同 sha256）→ 已删除；该目录下 `*.pmtiles` = 0 |
| 服务 | 8080 = Spring Boot（dev profile）；5173 = Vite；验证期间 PID 见 §5 |

## 2. AC-7 Maven 仓库

| AC | 结果 | 证据 |
| --- | --- | --- |
| 7.1 `.m2` 可写目录 | 通过 | 目录属性 + 文件写入成功 |
| 7.2 用户级 settings 生效 | 通过 | `help:evaluate` 输出 `D:\maven\repo`；`M2_HOME`（3.6.3）settings 对 mvnw 无效 |
| 7.3 输出 `D:\maven\repo` | 通过 | 同上 |
| 7.4 编译成功 | 通过 | `mvnw -f server/pom.xml -o -q -DskipTests compile` → `exit=0`；`D:\maven\repo\org\springframework\boot` 命中 |
| 7.5 命令行兜底 | 通过 | `MAVEN_ARGS=-Dmaven.repo.local=D:/maven/repo` 生效；`-Dmaven.repo.local` 作为参数在 PowerShell 5.1 调用 `.cmd` 时会被切分（点号），故脚本统一改用 `MAVEN_ARGS` |
| 7.6 回滚演练 | 通过 | 注释 `localRepository` → 有效仓库回落 `C:\Users\Administrator\.m2\repository`，离线 compile `exit=0`；恢复后 sha256 与备份一致（`match=True`） |

## 3. AC-8 瓦片包正本化

| AC | 结果 | 证据 |
| --- | --- | --- |
| 8.1 dev 默认 `data/maps` | 通过 | `application-dev.yml` 已删除 `app.map` 覆盖键；继承 `${MAP_PACK_DIR:${APP_DATA_DIR:./data}/maps}`；启动日志 `map.pack-dir=D:\coderarts\web-photos\data\maps exists=true packs=1` |
| 8.2 接口返回 china | 通过 | `[{name:china, tileType:1, minZoom:0, maxZoom:8, installed:true}]` |
| 8.3 副本删除且哈希不变 | 通过 | `prune-duplicate-map-packs.ps1` dry-run：`identical=true action=delete(dry-run)`；`-Apply`：`action=deleted`；主副本 sha256 未变 |
| 8.4 脚本/探针一致 | 通过 | `Resolve-MapPackDir`（`MAP_PACK_DIR` > `APP_DATA_DIR/maps` > `data/maps`）；fetch/install 双脚本默认值同步 |
| 8.5 探针输出一致 | 通过 | 探针与启动日志均指向 `<repo>/data/maps` |
| 8.6 prod 同源 | 通过 | `APP_DATA_DIR=<temp>` + 8081 → `map.pack-dir=<temp>\maps exists=false packs=0` |
| 8.7 desktop / 其它 cwd | 通过 | desktop + 空 `MAP_PACK_DIR`（8082）→ `packs=0` + 1 条 WARN；cwd=`server`（8083）→ `<repo>\server\data\maps exists=true packs=0`，不报错 |
| 8.8 文档一致 | 通过 | doc/16 §5.2/§5.3/§5.4、doc/07 §16.4/§16.5、doc/09 §3.1、README 已对齐；`doc/14` 标注为历史记录 |

## 4. AC-9 字形补齐

| AC | 结果 | 证据 |
| --- | --- | --- |
| 9.1 双脚本与默认目录 | 通过 | `scripts/fetch-map-glyphs.ps1` / `.sh`，默认 `web/public/fonts/Noto Sans Regular` |
| 9.2 已验证上游 | 通过 | `https://protomaps.github.io/basemaps-assets/fonts/Noto%20Sans%20Regular/{range}.pbf`；`0-255` 锚点 sha256 `62c6d49b…b397` |
| 9.3 幂等 | 通过 | 二次执行：`planned=11 added=0 skipped=11 bytes=0`（ps1/sh 一致） |
| 9.4 拒绝 HTML | 通过 | 指向返回 `200 text/html` 的本地服务：11 项全部 `失败 …（疑似 SPA fallback）`，`exit=1`，落盘 `.pbf` 数 = 0 |
| 9.5 缺口补齐 | 通过 | 新增 `1536-1791`、`6144-6399`、`7680-7935`；`bytes=358199`；目录共 11 个分片 |
| 9.6 `-All` | 通过 | `-All -DryRun` → `planned=256 skipped=11`，提示 20~30 MB，未实际全量下载 |
| 9.7 ps1/sh 同构 | 通过 | 输出字段、退出码一致；ps1 `target=D:\…`、sh `target=/d/…`（同一目录） |
| 9.8 门禁合法分片 | 通过 | 正常 jar：`字体分片 11 个（合法 11 个）`、`exit=0`；坏 jar（HTML 伪装 `.pbf`）：`缺少…（合法分片）`、`exit=1` |

补充：字形临时文件已从目标目录迁至 `data/glyph-tmp`（同盘原子重命名），避免 Vite 监听 `web/public/fonts` 触发 `EBUSY` 崩溃；该崩溃已在执行中实际复现并修复。

## 5. AC-10 / V18（V7）接口 404

- 脚本：`scripts/verify/v7-api-404.mjs`（Node 内置 fetch/WebSocket，无新增依赖）。
- 拦截仅 `pathname === '/api/v1/map/packs'`；`*.pmtiles`、`/clusters`、`/assets`放行。
- 结果：3 轮全部通过；`intercepted=3`；每轮 `alertCount=1`、`toastCount=0`、`canvas=826×480`；`exitCode=0`。
- 文案：`地图服务不可用（请确认后端版本包含 geo 模块）`，与 V6 的“未检测到瓦片包”可区分。
- 证据：`screenshots/map-labels/03-api-404.png`、`screenshots/map-labels/v7-api-404.json`（已检查不含账号/密码/token）。
- 执行前后端口 PID 未变（8080=21692、5173=71016）。

## 6. AC-11 回归（V1~V10 / V19）

| 项 | 状态 | 说明 |
| --- | --- | --- |
| V1 接口与扫描目录 | 重采通过 | 启动日志 `<repo>\data\maps packs=1` |
| V2 地名渲染 | 未重采 | 沿用 `01-with-pack.png`（v1，当时已显示北京市/上海市/成都市/香港等）；当前构建后地名逻辑未变 |
| V3 字形请求 | **作废** | 旧“全部 200”口径失效；由 V19 替代 |
| V4 Range | 重采通过 | `206`、`Content-Range: bytes 0-126/64937232`、`Accept-Ranges: bytes` |
| V5 发布物校验 | 重采通过 | `build-single-jar.ps1` → `BUILD SUCCESS`，门禁 `exit=0`（geo 25 条、字体 11/11 合法） |
| V6 空目录降级 | 后端侧通过 | dev+`APP_DATA_DIR`/desktop 空目录均 `packs=0` + 1 条 WARN；页面截图未重采（沿用 `02-no-pack.png`） |
| V7 接口 404 | 由 V18 替代并通过 | 见 §5 |
| V8 文档一致性 | 通过 | `grep server/data/maps` 仅余说明性引用/历史报告/工具默认参数 |
| V9 自动化 | 通过 | 后端 52/52（根 cwd 与 `cwd=server` 均通过，包目录钉 `target/test-maps`）；前端 `vue-tsc --noEmit && vite build` 成功 |
| V10 esbuild | 未复现 | 本次 Vite 启动正常 |
| V19 AC-3 新口径 | 部分通过 | dev 5173：11 分片 `200` 且首字节 `0a`；不存在区间 `65280-65535` → `200 text/html`（首字节 `3c`，证明 200≠成功）；构建后 8080 三个新增分片 `200 application/octet-stream`；其余 8 个在构建前已验证 `200` |

## 7. 证据索引

| 文件 | 内容 |
| --- | --- |
| `screenshots/map-labels/01-with-pack.png` | 有包态中文地名（v1 采集，沿用） |
| `screenshots/map-labels/02-no-pack.png` | 空包降级提示（v1 采集，沿用） |
| `screenshots/map-labels/03-api-404.png` | V7 接口 404 警告条 |
| `screenshots/map-labels/v7-api-404.json` | V7 三轮断言数据（无凭据） |
| `screenshots/map-labels/negative-html-glyph.jar` | HTML 伪装字体的坏 jar（991 B） |

## 8. 回滚与已知限制

- **Maven**：删除 `~/.m2/settings.xml` 的 `localRepository` 行，或设置 `MAVEN_REPO_LOCAL` 覆盖。
- **目录**：恢复 `application-dev.yml` 的 `app.map.pack-dir` 覆盖键与脚本默认值。
- **字形/验证脚本**：删除新增脚本不影响运行期；字体分片可重新执行 `fetch-map-glyphs` 生成。
- **技术债**：`bytes=-N` 后缀 Range 未修复（v1 Q6=A）。
- **保留证据**：`.m2.broken-20261117`（0 字节）不删除。

## 9. Q8 决策落地

| 编号 | 落地 |
| --- | --- |
| Q8-1 | `server/data/maps` 副本已删除（先 dry-run 后 `-Apply`） |
| Q8-2 | surefire 固定 `target/test-maps`；并补 `useManifestOnlyJar=false` + `disableClassPathURLCheck=true` 解决 D 盘仓库跨根导致 classpath 失效 |
| Q8-3 | V7 强制 `V7_USER`/`V7_PASSWORD`，缺失 `exit=3` |
| Q8-4 | 上游有效；`-FromJar`/`-FromDir` 兜底已实现 |
| Q8-5 | `-All` 仅 `-DryRun` 验证提示 |
| Q8-6 | 新增 `prune-duplicate-map-packs.ps1`（默认 dry-run） |
| Q8-7 | 11 个分片在工作区且未被忽略；**未执行 `git add`** |
| Q8-8 | Windows 脚本默认 `D:\maven\repo`（以正斜杠注入 `MAVEN_ARGS`）；`.sh` 未写死 |
| Q8-9 | 默认无头，支持 `V7_HEADFUL=1` 复跑 |

## 10. 未完成/待补充

1. **V2/V6 页面截图未重采**：重采脚本已备（`data/shot-map.mjs`），但执行阶段达到命令调用上限，未能运行。当前 `01-with-pack.png`、`02-no-pack.png` 为 v1 证据。
2. **V19 后端全量 11 分片**：仅对 3 个新增分片在构建后复测 `200`；其余 8 个在构建前已 `200`，建议补一轮全量。
3. 未执行 `git add` / `git commit`（按要求）。