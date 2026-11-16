# 地图瓦片包安装与底图回归

- 时间：2026-11-16T09:47:47.871Z
- 通过：6/6

| 用例 | 结果 | 详情 |
| --- | --- | --- |
| 已安装瓦片包时渲染 MapLibre 底图 | PASS | `{"hasMap":true,"alertText":"底图：demo2（z0-0） © OpenStreetMap contributors"}` |
| 瓦片包抽屉包含在线安装 | PASS | `{"drawerText":"离线瓦片包（PMTiles） demo2 1.2 KB · z0-0 · PNG 1e8d1874190e9027… 删除 在线安装 包名称（字母/数字/-_） PMTiles 下载地址（http/https） SHA-256（可选，强烈建议） 下载并安装 离线安装 包名称 选择 .pmtiles 文件（≤ 2GB） 上传安装 离线导入也可在运维侧直接拷贝到 data/maps/ 后点击“刷新”，"}` |
| 瓦片包抽屉包含离线安装 | PASS | `{"hasOffline":true}` |
| 已安装包列表展示 demo2 | PASS | `{"drawerText":"离线瓦片包（PMTiles） demo2 1.2 KB · z0-0 · PNG 1e8d1874190e9027… 删除 在线安装 包名称（字母/数字/-_） PMTiles 下载地址（http/https） SHA-256（可选，强烈建议） 下载并安装 离线安装 包名称 选择 .pmtiles 文件（≤ 2GB） "}` |
| 全程无控制台异常（底图瓦片缺失不视为失败） | PASS | `[]` |
| 全程无业务 HTTP>=400（排除瓦片 404） | PASS | `[]` |
