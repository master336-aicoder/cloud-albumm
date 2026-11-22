---
doc_kind: index
owner: tech-lead
last_reviewed: 2026-11-17
update_triggers: [新增特性, 目录调整, 发布, 口径变更]
---

# CloudAlbum 现行文档索引

> `docs/` 是本项目**唯一现行文档入口**；`doc/01~16` 已冻结为历史基线（见 `doc/README.md`）。

## 1. 13 类文档

| 类别 | 现行文档 | Owner | 更新触发点 |
| --- | --- | --- | --- |
| 产品与范围 | [product/scope.md](product/scope.md) | product | 需求变更、范围调整 |
| 架构 | [architecture/overview.md](architecture/overview.md) | tech-lead | 模块/依赖变更 |
| API | [api/README.md](api/README.md) | backend | 端点/契约变更 |
| 数据模型 | [data-model/README.md](data-model/README.md) | backend | 表/迁移变更 |
| 部署 | [deployment/README.md](deployment/README.md) | ops | 环境/启动参数变更 |
| 运维 | [operations/runbook.md](operations/runbook.md) | ops | 巡检/重启/备份流程变更 |
| 测试与验收 | [testing/strategy.md](testing/strategy.md) | qa | 测试分层/数量变更 |
| 验收矩阵 | [testing/acceptance-matrix.md](testing/acceptance-matrix.md) | qa | 每轮验收 |
| 用户手册 | [user-guide/README.md](user-guide/README.md) | product | 页面/交互变更 |
| 安全与权限 | [security/README.md](security/README.md) | security | 角色/令牌/审计变更 |
| 备份恢复 | [backup-restore/README.md](backup-restore/README.md) | ops | 备份格式/恢复流程 |
| 故障排查 | [troubleshooting/README.md](troubleshooting/README.md) | support | 新增已知问题 |
| 开发规范 | [development/README.md](development/README.md) | tech-lead | 规范/工具链变更 |

## 2. 发布与变更

- [CHANGELOG.md](../CHANGELOG.md)
- [docs/releases/v0.1.0.md](releases/v0.1.0.md)

## 3. 角色入口

- **新用户**：`user-guide/README.md` → `deployment/README.md`
- **开发**：`architecture/overview.md` → `development/README.md` → `api/README.md`
- **运维**：`deployment/README.md` → `operations/runbook.md` → `troubleshooting/README.md`
- **验收**：`testing/strategy.md` → `testing/acceptance-matrix.md` → `screenshots/final/REPORT.md`

## 4. 最近核对

- 2026-11-17：后端测试 **75/75**；前端 `vue-tsc + vite build`；单 jar 门禁通过。
- 文档校验：`node scripts/verify/check-doc-links.mjs --include-root`。

## 5. 约定

- 新文档必须包含 frontmatter 四字段（`doc_kind/owner/last_reviewed/update_triggers`）。
- 模板见 [_templates/DOC_TEMPLATE.md](_templates/DOC_TEMPLATE.md)。
- 历史文档只在 `doc/README.md` 入口标注冻结，不改正文。