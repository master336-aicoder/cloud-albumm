---
doc_kind: data-model
owner: backend
last_reviewed: 2026-11-17
update_triggers: [迁移变更, 实体字段变更, 索引变更]
---

# 数据模型

## 1. 数据库形态

- dev：H2 内存库，重启即清空（`application.yml`）。
- prod：H2 file，位于 `${APP_DATA_DIR}`。
- 启动顺序：Flyway → `DemoDataInitializer(@Order(10))` → `LocalLibraryBootstrap(@Order(800))`。

## 2. 迁移

Flyway 脚本 `server/src/main/resources/db/migration/V1~V5`；不新增迁移用于启动初始化。

## 3. 核心实体

| 实体 | 关键字段 | 说明 |
| --- | --- | --- |
| `StorageBackend` | protocol/rootPath/readOnly/status | 本地路径后端 `protocol=local` |
| `LibraryBackend` | libraryId/backendId/includeSubdir/enabled | 库与后端挂载 |
| `Library` | name/ownerId/scanState/lastScanAt/assetCount | 媒体库 |
| `Asset` | libraryId/status/video/sizeBytes | 资产 |
| `Album` | libraryId/name/smart/kind/ruleJson/assetCount | 手动/智能相册 |
| `TaskEntity` | type/status/idempotencyKey | 任务与幂等 |

## 4. 关系与幂等

`StorageBackend → LibraryBackend → Library → Asset → Album`。
启动初始化使用语义键：`local + toRealPath`、`name+ownerId`、`libraryId+backendId`、`libraryId+name`，不写死 ID。

## 5. 已知限制

- `/albums/{id}/assets` 最多返回 200 条；`assetCount` 才是权威计数。
- 单库超过 2000 资产时部分统计截断。
- H2 内存库重启后需重建索引（扫描），不保留自增 ID。

## 6. 只读校验

目标目录仅只读探测：文件数 + `name|size` 排序集合 SHA-256；禁止 rename/ACL/写入。