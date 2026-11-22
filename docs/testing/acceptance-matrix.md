---
doc_kind: acceptance
owner: qa
last_reviewed: 2026-11-17
update_triggers: [每轮验收, AC 变更, 新增证据]
---

# 验收矩阵

## 1. 本地库（AC-L1~L18 → V49~V57）

| V | 判据 | 证据 |
| --- | --- | --- |
| V49 | 五层实体各 1、关联正确 | `docs/_reports/entities.json` |
| V50 | 任务 SUCCEEDED + `scanState=IDLE` + `lastScanAt` + 390 | `docs/_reports/stats.json` |
| V51 | `assetCount=390`；`/assets` ≤200 且抽样 `libraryId` 匹配 | `docs/_reports/album-assets.json` |
| V52 | 重启 1 恢复 | `docs/_reports/restart-r12.log` |
| V53 | 重启 2 幂等、同名库 1 | `docs/_reports/restart-r13.log` |
| V54 | 负向路径零实体 | `docs/_reports/negative-matrix.json` |
| V55 | 降级可恢复 | `docs/_reports/degrade-before/after.json` |
| V56 | 只读、目录哈希、三角色 | `docs/_reports/dir-hash.json`、`rbac.json` |
| V57 | 脱敏零命中 | `docs/_reports/privacy-scan.json` |

## 2. 文档（AC-D1~D14 → V58~V62）

| V | 判据 | 证据 |
| --- | --- | --- |
| V58 | 13 类索引 + 链接 broken=0 | `docs/_reports/docs-check.json` |
| V59 | 8 组口径唯一 | 同上 |
| V60 | openapi 快照可再生成 | `docs/_reports/openapi.diff` |
| V61 | 13 类文件齐全、每类 ≥5 节 | `docs/_reports/docs-check.json` |
| V62 | CHANGELOG/发布说明互链 | `CHANGELOG.md` |

## 3. 截图（AC-SH1~SH12 → V63~V69）

| V | 判据 | 证据 |
| --- | --- | --- |
| V63 | 45 项、非 404 路由缺口 0 | `screenshots/final/routes.json`、`manifest.json` |
| V64 | 正常态 390 可见 | `screenshots/final/F06*`、`F20*` |
| V65 | 降级/空态可区分 | `F39*`、`F40*`、`F41*` |
| V66 | 三角色证据 | viewer/guest 目录项 |
| V67 | 脱敏与字节校验 | `docs/_reports/privacy-scan.json` |
| V68 | 5173 PID 不变、8080 台账 | `screenshots/final/manifest.json` |
| V69 | 连跑不翻倍、报告互链 | `REPORT.md` |

## 4. 回归（AC-R1~R8 → V70~V75）

- V70 测试与构建；V71 单 jar 门禁；V72 V1–V48 抽样；V73 契约 diff；V74 演示库隔离；V75 总检。

## 5. 证据入口

- 最终截图报告：[`../../screenshots/final/REPORT.md`](../../screenshots/final/REPORT.md)
- 机器清单：[`../../screenshots/final/manifest.json`](../../screenshots/final/manifest.json)
- 本轮验收：[`../features/system-finalization/verification.md`](../features/system-finalization/verification.md)

## 6. 规则

HTTP 200/202 不是成功判据；“blocked/skipped”必须写原因，历史未通过项不得改判。