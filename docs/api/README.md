---
doc_kind: api
owner: backend
last_reviewed: 2026-11-17
update_triggers: [端点变更, 错误码变更, 认证变更]
---

# API 指南

## 1. Base URL 与版本

- 开发：`http://localhost:8080/api/v1`（Vite `http://localhost:5173` 代理 `/api`）。
- 生产：单 jar 同源 `/api/v1`。
- OpenAPI：`docs/api/openapi.json`（来自 `GET /v3/api-docs`）。

## 2. 认证

- `POST /auth/login` 获取 access token（内存）+ refresh cookie。
- 受保护请求使用 `Authorization: Bearer <token>`。
- 分享访问使用分享会话令牌。

## 3. 错误格式

```json
{ "code": "CA-COM-006", "message": "资源状态冲突", "traceId": "..." }
```

常见：`CA-COM-003` 未登录、`CA-COM-004` 无权限、`CA-COM-006` 状态冲突、`CA-SYS-003` 任务进行中。

## 4. 端点分组

| 分组 | 示例 |
| --- | --- |
| 认证/用户 | `/auth/login`、`/users` |
| 媒体库 | `/libraries`、`/libraries/{id}:scan`、`/libraries/{id}/stats` |
| 资产/时间轴 | `/assets`、`/timeline` |
| 相册/人物 | `/albums`、`/people`、`/ai:face-index`、`/ai:face-cluster` |
| 存储 | `/storage/backends`、`/storage/backends/{id}:test` |
| 地图 | `/map/packs`、`/map/clusters` |
| 人脸模型 | `/ai/models`、`/ai/models:install`、`/ai/models:reload`、`/ai/models:verify` |
| 系统 | `/system/info`、`/system/components`、`/tasks`、`/audit-logs` |

## 5. 分页与上限

- 通用分页 `page/size`；`/albums/{id}/assets` 对智能相册有 **200 条上限**。
- 单库 `assetCount` 超过阈值时会截断计数（已知限制）。

## 6. OpenAPI 与契约门禁

重新生成：

```powershell
curl -s http://localhost:8080/v3/api-docs -o docs/api/openapi.json
```

除 `info` 外 diff 必须为空；`docs/_reports/openapi.diff` 记录结果。