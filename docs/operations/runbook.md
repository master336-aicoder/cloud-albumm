---
doc_kind: operations
owner: ops
last_reviewed: 2026-11-17
update_triggers: [巡检项变更, 重启流程变更, 告警策略]
---

# 运维手册

## 1. 启停

- 开发：`scripts/run-dev.ps1`（同时起 5173/8080）。
- 生产：`scripts/run-prod.ps1 -DataDir <dir>`（单 jar）。
- 手工启动必须带 `-Djavax.net.ssl.trustStoreType=WINDOWS-ROOT`。

## 2. 巡检三接口

```powershell
curl http://localhost:8080/actuator/health
curl -H "Authorization: Bearer <token>" http://localhost:8080/api/v1/libraries
curl -H "Authorization: Bearer <token>" http://localhost:8080/api/v1/system/components
```

关注：库 `scanState`、`lastScanAt`、`assetCount`；组件四态与 `face.model`。

## 3. 日志

- 位置：`${APP_DATA_DIR}/logs`。
- 人脸/地图安装日志只输出分类与 `<local-library-root>`，不含绝对路径。
- 审计：`GET /api/v1/audit-logs`（OWNER/ADMIN）。

## 4. 重启五步台账

1. 记录旧 PID 与完整命令行。
2. 只停 8080 的 java 进程（按 PID）。
3. 用同一命令行 + 新 jar（cwd=仓库根）启动。
4. 采集证据。
5. 复核 health/libraries/components 并记录新 PID。

## 5. 备份

- 备份范围：`${APP_DATA_DIR}`（配置、缩略图、备份包、日志）。
- 系统设置 → 备份与恢复可导出/导入；恢复前停止写入。

## 6. 常见操作

- 触发扫描：`POST /api/v1/libraries/{id}:scan`。
- 清理临时文件：`data/tmp/**` 可安全删除；勿删除 `data/maps`、`data/models/face`。
- 人脸模型：系统设置 → 组件与工具包 → 安装/修复、重新加载引擎。