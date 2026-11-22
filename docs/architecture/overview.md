---
doc_kind: architecture
owner: tech-lead
last_reviewed: 2026-11-17
update_triggers: [模块调整, 依赖变更, 新增外部服务]
---

# 架构概览

## 1. 技术栈

- 后端：Spring Boot 3 + Spring Security + JPA/H2 + Flyway；ONNX Runtime（人脸）；Java 21。
- 前端：Vue 3 + Vite + Element Plus + MapLibre + pmtiles。
- 构建：Maven（`server/mvnw.cmd`）+ npm（`web/`）；单 jar 内嵌前端。

## 2. 模块划分

| 模块 | 职责 |
| --- | --- |
| `common` | 配置、异常、任务接口、审计事件、安全 |
| `acc` | 用户、角色、配额、认证 |
| `library` | 媒体库、挂载、扫描状态、资产 |
| `organize` | 相册、标签、人物、智能查询 |
| `storage` | 存储后端与协议适配（local/smb/s3 等） |
| `ai` | 人脸索引/聚类、模型诊断与受控安装 |
| `geo` | PMTiles 读取、地图包、地点聚合 |
| `system` | 设置、任务引擎、审计、组件诊断、启动初始化 |

依赖单向：业务模块依赖 `common`；`system.diagnostics` 只读依赖 `ai.face`；`ai.face` 不依赖 `system`（取消操作经 `TaskSubmitter`）。

## 3. 请求链路

浏览器 → Vite（dev，`/api` 代理）或单 jar 静态资源 → Spring Security → Controller → Service → Repository/存储适配。

## 4. 离线优先与静态资源

- 地图瓦片正本 `data/maps`；字形 `web/public/fonts`（11 分片）。
- 单 jar 下 `/fonts/**`、`/geo/**` 匿名只读；否则地名无法显示。

## 5. 数据与任务

- dev 使用 H2 内存库；重启后 `LocalLibraryBootstrap` 幂等恢复本地库并触发扫描。
- 任务引擎：`TaskSubmitter` 提交、`TaskHandler` 执行、幂等键与可重试判定。

## 6. 扩展点与边界

- 新增协议：扩展 `storage` 适配器。
- 新增任务：实现 `TaskHandler` 并注册 `TaskType`。
- 新增组件状态：在 `SystemComponentsService` 增加只读探测项。
- 不新增 HTTP 端点或表用于启动初始化。