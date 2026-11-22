# Changelog

## [0.1.0] - 2026-11-17

### Added

- 本地库启动初始化：`LocalLibraryBootstrap` 幂等创建本地只读后端、媒体库、挂载与智能相册“默认相册”，仅缺资产时提交扫描。
- 系统设置“组件与工具包”：7 组件 + 5 工具包、四态、检测时间与快照说明。
- 人脸模型受控安装/修复/重装、重新加载引擎、离线校验；安装进度与失败分类。
- 最终文档体系：`docs/README.md` 索引与 13 类现行文档、`check-doc-links.mjs` 门禁、全功能截图矩阵。

### Changed

- 地图瓦片包与字形路径统一（`data/maps`、`web/public/fonts`）；单 jar 匿名放行 `/fonts/**`、`/geo/**`。
- `/ai/models` 移除绝对路径，返回 `reason`、`fileName`、`dirAlias` 与重载状态。
- 聚类与模型解耦：模型缺失时“人物识别”禁用但“聚类”可用。
- 取消操作下沉到 `TaskSubmitter.cancelTask`，消除 `ai ↔ system` 架构循环。

### Fixed

- 地图页地名缺失（瓦片目录、字体放行、发布物门禁）。
- 人物页仅灰按钮无原因（错误分类与常驻原因区）。
- 人脸安装下载进度缺失、超时误归 NETWORK、部分安装结果不可见。
- 企业 TLS 拦截导致 Java 下载 PKIX 失败（`WINDOWS-ROOT`）。

### Known issues

- 智能相册 `/albums/{id}/assets` 最多 200 条；单库超 2000 资产统计截断。
- 慢网首装可能接近 10 分钟总超时。
- V32 `SKIPPED`、V41 早期项等历史结论见各 `verification*.md`。