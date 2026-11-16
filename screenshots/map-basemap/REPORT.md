# 地图底图与空数据提示回归（MAP-BASE-01）

## 缺陷

1. 进入地图页反复弹出“该媒体库暂无带 GPS 的资产”，一次操作可堆叠十几条。
2. 未安装 PMTiles 瓦片包时只有深色网格，不是地图。

## 根因

- `MapView.load()` 在空结果时调用 `ElMessage.info`；`load()` 被 `moveend`（MapLibre 初始化也会触发视图变更）、刷新、切换库、瓦片包安装/删除反复调用。
- `initMap()` 在无 raster 包时直接 return，模板走 SVG 网格分支。

## 修复

| 项 | 内容 |
| --- | --- |
| 提示 | 移除 `load()` 内 toast，改为页面内 `el-alert`（`emptyHint`），不叠加 |
| 默认底图 | 无包也初始化 MapLibre，使用内置中国国界 GeoJSON（`web/public/geo/china.json`，离线） |
| 默认视图 | `center=[104.2, 36]`、`zoom=3`，中国居中 |
| 切换 | 安装 raster 包后使用包底图 + attribution；删除包后自动回退中国底图 |
| 细节 | 空数据时“最密集单元”=0；地点列表显示“暂无地点数据” |

## 回归结果

| 用例 | 结果 |
| --- | --- |
| 未安装瓦片包也渲染 MapLibre 画布 | ✅ 826×480，无 SVG 分支 |
| 内置中国底图数据可访问 | ✅ `/geo/china.json` 200 |
| 空数据显示页面内提示 | ✅ “该媒体库暂无带 GPS 的资产”信息条 |
| 空数据不再重复弹出 toast | ✅ 连续刷新 3 次，计数 0 |
| 无控制台异常 / 无业务 HTTP ≥400 | ✅ |

**6/6 通过**。截图：`01-china-basemap.png`（中国轮廓底图）、`02-after-refresh.png`。

> 底图数据来源：DataV.GeoAtlas 中国国界（仅示意国界，随前端构建发布，不调用在线地图服务）。