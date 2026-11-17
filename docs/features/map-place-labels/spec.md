---
feature_ids: [F-MAP-01]
related_features: []
topics: [map, pmtiles, geojson, config]
doc_kind: spec
created: 2026-11-17
---

# F-MAP-01: 地图地名标注缺失修复

> Status: spec | Owner: TBD

## Why

地图页 `/map` 能渲染底图轮廓，但没有任何地名标注，用户无法判断地理方位。经排查，地名依赖离线 PMTiles 矢量瓦片的 symbol 图层；当后端未识别到瓦片包时，前端降级为仅用 `web/public/geo/china.json` 绘制 `china-fill` / `china-line` 两个图层，天然没有文字层，因此表现为"底图正常但无地名"。

## What

1. 修正离线瓦片包目录约定不一致问题，使后端默认能扫描到已下载的 `china.pmtiles`。
2. 消除发布物缺陷：单 jar 构建必须包含 `com.cloudalbum.geo.*`，避免 `/api/v1/map/*` 返回 404。
3. 前端在无瓦片包时给出可理解的降级提示（现有告警条保留），不新增在线依赖。
4. 统一配置、脚本、运维文档三处的目录基准，避免再次漂移。

## 现状证据

| 项 | 实际值 |
| --- | --- |
| 后端扫描目录 | `app.map.pack-dir` 默认 `./data/maps`，按进程工作目录解析 |
| 瓦片包落盘位置 | `server/data/maps/china.pmtiles`（矢量 z0-8，约 65MB） |
| 开发启动方式 | `scripts/run-dev.ps1` 工作目录为仓库根，`mvnw -f server/pom.xml spring-boot:run` |
| 接口表现 | `GET /api/v1/map/packs` 返回 `data: []` |
| 旧 jar | `server/target/cloudalbum-server-0.1.0.jar` 不含 `com.cloudalbum.geo.*`，`/api/v1/map/*` 404 |
| 修复后表现 | `tileType=1, minZoom=0, maxZoom=8`；页面显示"底图：china（z0-8）"，中文地名与字体 pbf 正常 |

## Acceptance Criteria

- [ ] AC-1: 按文档默认方式启动（`scripts/run-dev.ps1` 或等价命令）后，`GET /api/v1/map/packs` 返回非空列表，且包含 `china` 矢量包（`tileType=1`）。
- [ ] AC-2: 浏览器访问 `/map` 无需手工安装瓦片包即可显示中文地名（至少北京、上海、成都、香港、日本、韩国）。
- [ ] AC-3: `/fonts/Noto Sans Regular/*.pbf` 字体分片请求全部成功，浏览器控制台无字体或瓦片相关报错。
- [ ] AC-4: 执行单 jar 构建后，产物包含 `com.cloudalbum.geo` 相关类，`java -jar` 启动后 `/api/v1/map/packs`、`/api/v1/map/clusters` 均不返回 404。
- [ ] AC-5: 无瓦片包时页面仍可渲染内置中国底图，并显示明确的降级提示，不出现重复 toast。
- [ ] AC-6: 配置文档、启动脚本、运维手册对瓦片包目录的约定一致，并明确相对路径的解析基准。

## 方案候补（供设计阶段取舍）

1. 配置修正：`application-dev.yml` 增加 `app.map.pack-dir: ./server/data/maps`。
2. 启动脚本修正：`run-dev.ps1` 在 `server` 目录下启动。
3. 默值修正：`app.map.pack-dir` 默认值或下载/安装脚本默认 `PackDir` 统一到同一路径。
4. 补充启动自检：应用启动时记录扫描目录与识别到的包数量，便于定位配置漂移。

## Dependencies

- 离线瓦片包 `china.pmtiles` 已落盘且格式为 PMTiles v3 + MVT。
- 前端 MapLibre 与 `pmtiles` 协议、`@protomaps/basemaps` 样式已就绪。
- 后端 `GeoController`、`MapPackService` 已存在（仅旧 jar 缺失）。

## Risk

- 修改默认目录可能影响已有部署环境（相对路径基准变化）。
- 启动目录调整可能影响其它依赖工作目录的配置（日志、上传目录、数据目录）。
- Windows 环境下 Vite 的 esbuild 可执行文件存在崩溃风险，与本次修复无关，需在验证说明中区分。

## Open Questions

- 是否保留 `data/maps` 作为兼容回退（同时扫描两个目录）？
- 是否将"jar 包含 geo 模块"纳入发布前自动检查脚本？