---
feature_ids: [F-MAP-01]
topics: [map, verification, pmtiles]
doc_kind: report
created: 2026-11-17
---

# F-MAP-01 执行与验证记录

## 运行环境

- 后端：`java -jar server/target/cloudalbum-server-0.1.0.jar --spring.profiles.active=dev`，工作目录为仓库根。
- 前端：Vite 5.4.21，`http://localhost:5173`（CORS 白名单仅 `localhost:5173`，`127.0.0.1` 不可用）。
- 瓦片包：`server/data/maps/china.pmtiles`，64,937,232 B，tileType=1（矢量），z0-8，bbox `73.5,3.8,135.1,53.6`。

## 验收结果

| 项 | 结果 | 证据 |
| --- | --- | --- |
| V1 接口与扫描目录 | 通过 | 启动日志 `map.pack-dir=D:\coderarts\web-photos\server\data\maps exists=true packs=1`；`GET /api/v1/map/packs` 返回 `china`、`tileType=1`、`z0-8`、`installed=true` |
| V2 地名渲染 | 通过 | `screenshots/map-labels/01-with-pack.png`：北京市、中国、成都市、上海市、香港 Hong Kong、台湾、韩国、日本、大阪市等中文地名可见 |
| V3 字形请求 | 通过 | `/fonts/Noto Sans Regular/*.pbf` 请求全部 200；无 glyph 相关控制台错误 |
| V4 Range 读取 | 通过 | `GET /api/v1/map/packs/china.pmtiles` + `Range: bytes=0-126` → `206`、`Content-Range: bytes 0-126/64937232`、`Accept-Ranges: bytes` |
| V5 发布物校验 | 通过 | `scripts/check-release-artifact.ps1` → `exit 0`（geo 25 条、字体分片 8 个、static/index.html 与 static/geo/china.json 均存在）；修复前旧 jar → `exit 1`（缺 static/geo 与 fonts），门禁有效 |
| V6 空目录降级 | 通过 | `MAP_PACK_DIR=<空目录>` 启动：日志 `packs=0` 且恰 1 条 WARN；页面仅 1 条“未检测到瓦片包 … 地名不可用”，画布 826×480，内置中国底图；截图 `screenshots/map-labels/02-no-pack.png` |
| V7 接口 404 提示 | 未执行 | 需部署缺少 geo 模块的 jar 才能复现；发布物校验已阻断该形态，故未单独构造实验 |
| V8 文档一致性 | 通过 | 3 个 yml、启动探针、fetch/install 脚本、doc/07、doc/16、页面文案对目录基准表述一致 |
| V9 自动化测试 | 通过 | 后端 `mvnw test` 52/52 全绿（含新增 `MapPackStartupReporterTest` 2 例）；前端 `vue-tsc --noEmit && vite build` 成功 |
| V10 esbuild 隔离 | 通过（未复现） | 本次 Vite 启动正常，未出现 `STATUS_STACK_BUFFER_OVERRUN` |

## 过程中发现并修复的环境/发布问题

1. **Maven 本地目录损坏**：`C:\Users\Administrator\.m2` 被变为 0 字节文件，导致 `mvnw.cmd` 报 `ClassNotFoundException: org.apache.maven.cli.MavenCli` 与“系统找不到指定的路径”。已备份为 `.m2.broken-20261117` 并重建目录，随后依赖重新下载、构建成功。
2. **单 jar 静态资源被拦截**：`/fonts/**`（glyphs）与 `/geo/**`（内置国界）未在匿名放行列表，单 jar 下返回 401，会导致发布形态仍然无地名。已在 `SecurityConfig.anonymousEndpoints()` 加入这两条路径。
3. **配置文件换行被吞**：`application-dev.yml` 编辑后出现 `seed: true  map:` 同行，Spring 启动报 YAML `mapping values are not allowed here`；已修复并重新打包验证。

## 残留清查裁决

| 位置 | 裁决 |
| --- | --- |
| `scripts/fetch-china-pmtiles.ps1/.sh` 顶部注释 | 已统一为 `server/data/maps`（开发态默认） |
| `doc/14-功能测试案例与执行报告.md`、`screenshots/*/REPORT.md` | 保留：历史测试报告，记录当时的实际路径与行为，不作为配置约定 |
| `server/target/classes/**` | 构建产物，忽略 |
| `docs/features/map-place-labels/*` | 本次规格/设计/任务/验证文档，保留 |

## 开放问题执行情况（对应 design Q1-Q6）

- Q1 = A：不扫描双目录；`data/maps/china.pmtiles` 重复副本**未删除**，等待用户确认后清理。
- Q2 = A：发布物校验阻断构建，未提供 `-SkipArtifactCheck`。
- Q3 = C（部分）：8 个字体分片已在工作区且未被忽略；`fetch-map-glyphs` 脚本未新增（上游 URL 未验证，避免硬编码）。
- Q4 = A：65MB 包不进入发行物，仓库与 `web/dist` 均无 `.pmtiles`。
- Q5 = A：桌面端不预置包，走降级提示。
- Q6 = A：未修复 `bytes=-N` 后缀 Range，已在 doc/16 §5.3 登记为技术债。