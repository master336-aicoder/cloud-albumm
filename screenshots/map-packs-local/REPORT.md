# 本地 PMTiles 瓦片包默认加载回归（MAP-PACK-LOCAL）

## 目标

把中国区域瓦片包放到 `data/maps` 下，地图页**无需任何操作**即默认使用本地底图（即使没有带 GPS 的照片）。

## 数据

| 项 | 值 |
| --- | --- |
| 文件 | `server/data/maps/china.pmtiles`（运行时为 `${APP_DATA_DIR}/maps`） |
| 格式 | PMTiles v3，MVT 矢量，内部 gzip |
| 范围 | bbox `73.5,3.8,135.1,53.6`，z0-8 |
| 大小 | 约 65MB（2429 个瓦片条目） |
| 来源 | Protomaps 每日构建 `20261116.pmtiles`，经 `pmtiles extract` 远程裁剪 |
| 生成 | `scripts/fetch-china-pmtiles.ps1` / `.sh`（可重复执行） |

## 实现

1. `MapPackService.list()` 扫描目录即识别 `.pmtiles`（无需安装界面/清单）。
2. 前端 `activePack`：本地栅格包 → 本地矢量包 → 内置中国国界，自动选择。
3. 矢量包渲染：注册 `pmtiles://` 协议，`@protomaps/basemaps` light 样式（过滤 symbol，无在线字体依赖）。
4. 新增 `GET /api/v1/map/packs/{name}.pmtiles`：匿名只读、支持 Range（206），供 pmtiles 协议按区间读取；单次最多 32MB。

## 回归结果

| 用例 | 结果 |
| --- | --- |
| 地图画布已渲染 | ✅ 835×480 |
| 默认使用本地瓦片包 china | ✅ `底图：china（z0-8）` |
| 统计显示已安装瓦片包 | ✅ “离线瓦片包 1 个” |
| PMTiles 通过 Range 读取 | ✅ 多个 206 请求 |
| 空数据不再重复弹出 toast | ✅ 连续刷新 3 次，计数 0 |
| 无控制台异常 / 无业务 HTTP ≥400 | ✅ |

**7/7 通过**；后端全量 **51/51**。

截图：`01-china-vector.png`（中国矢量底图）、`02-after-refresh.png`。