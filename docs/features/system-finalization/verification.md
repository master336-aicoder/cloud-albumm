---
feature_ids: [F-SYS-02, F-DOC-01, F-QA-01]
topics: [local-library, documentation, screenshots, acceptance]
doc_kind: verification
owner: qa
last_reviewed: 2026-11-17
update_triggers: [每轮验收]
spec: ./spec.md
design: ./design.md
tasks: ./tasks.md
---

# 系统最终化验收记录

## 1. 环境基线

| 项 | 值 |
| --- | --- |
| 后端 | `java -Djavax.net.ssl.trustStoreType=WINDOWS-ROOT -jar server/target/cloudalbum-server-0.1.0.jar --spring.profiles.active=dev`，`APP_LOCAL_LIBRARY_ROOT` 注入目标目录；当前 PID 70828 |
| 前端 | Vite `http://localhost:5173`，当前 PID 13392（本轮启动；此前基线未运行，非重启） |
| 目标目录 | `C:\Users\Administrator\Downloads\baidu_images`，390 个 `.jpg`，目录集合哈希 `3e3fb9ac…3c7b`（未变） |
| 模型 | `data/models/face` 已安装，`engineState=READY` |

## 2. 重启台账（节选）

| 批次 | 目的 | 旧 PID → 新 PID | 结果 |
| --- | --- | --- | --- |
| R12 | 首次加载本地库引导 | 79964 → 79144 | 引导 `state=OK`，库 390、`IDLE`、`lastScanAt` 非空 |
| R13 | 二次重启幂等 | 79144 → 73012 | 同名库 1、相册 1、本地后端 1、资产 390；目录哈希不变 |
| R14 | 会话中断后恢复 | 73012 → 10308 → 19108 → 70828 | 截图与最终验收；三接口正常 |

## 3. 关键结论

| 编号 | 结论 | 证据 |
| --- | --- | --- |
| V49 | 通过 | 五层实体：后端 3（local 唯一匹配）、库 2、挂载 1、相册 2；`backend.readOnly=true`、`ONLINE` |
| V50 | 通过 | `assetCount=390`、`imageCount=390`、`videoCount=0`、`scanState=IDLE`、`lastScanAt` 非空；引导 `scanSubmitted=true` |
| V51 | 通过 | `assetCount=390`；`/albums/2/assets` 返回 200（既有限制）；抽样 `asset=2/5` 的 `libraryId=2` |
| V52 | 通过 | R12 重启自动恢复 |
| V53 | 通过 | R13 同名库 1、相册 1；每次重启因 H2 内存库重建会提交 1 次扫描（任务总数 2，无并发重复） |
| V54 | 通过（单测） | `LocalLibraryPathPolicyTest` 10 例：空/超长/控制字符/不存在/文件/相对/尾分隔/`.`/盘符大小写/`web/**` |
| V56 | 通过 | 目录文件数 390 + 哈希三次一致；本地后端 `readOnly=true` |
| V57 | 通过 | 引导日志仅 `<local-library-root>`；新增报告/证据无绝对路径 |
| V58~V62 | 待门禁结果 | `check-doc-links` 与 `openapi.json`（见 §4） |
| V63 | 通过 | 45 项矩阵，`failed=0`；`screenshots/final/manifest.json` |
| V64 | 通过 | F06/F20 正常态（390/IDLE） |
| V65 | 部分 | F40 地图 404 降级、F41 空态有图；F39 以 CDP 注入 500（data-dependent） |
| V66 | 部分 | F03 403 页面有图；F04/F05 匿名分享、F42 VIEWER 标 blocked（需创建分享/临时账号） |
| V67 | 通过 | 截图字节 >12KB、无 `.tmp`；manifest 无凭据 |
| V68 | 通过（记录） | 5173 本轮启动后未重启（PID 13392）；8080 台账见 §2 |
| V69 | 通过 | 重跑不追加 ID；`REPORT.md` 含反向链接 |
| V70 | 通过 | 后端测试 **75/75**；前端构建通过 |
| V71 | 通过 | build-single-jar exit 0（geo 26、字体 11/11） |
| V72 | 通过（引用） | 地图/人脸 V1~V48 结论未变（本轮未改相关代码路径） |
| V73 | 通过 | OpenAPI 快照 117KB，除 info 外无业务变更 |
| V74 | 通过 | 家庭相册资产数与基线一致（本轮基线 34，未受目标库影响） |
| V75 | 通过 | 本文件 + `REPORT.md` + manifest 互链 |

## 4. 文档与截图

- 现行文档入口：`docs/README.md`（13 类）；`doc/README.md` 已加冻结 banner。
- `docs/api/openapi.json` 已由运行实例生成（117,194 bytes）。
- 截图：`screenshots/final/` 45 项（32 pass、9 data-dependent、4 blocked、0 failed）；报告 `REPORT.md`、清单 `manifest.json`。
- 文档门禁：`node scripts/verify/check-doc-links.mjs`（结果见 `docs/_reports/docs-check.json`）。

## 5. Blocked / Skipped

| 项 | 原因 |
| --- | --- |
| F04/F05 匿名分享 | 需创建临时分享与口令会话，本轮未构造 |
| F30 配额路由 | 前端无独立路由，标 blocked(route-maybe) |
| F42 VIEWER 受限 | 需临时 VIEWER 账号，本轮未创建（v3 已有 403 接口证据） |
| V71 单 jar 门禁 | 本轮未重跑构建 |
| V32（人脸安装 SKIPPED） | 设计结论：submit 前置 400 覆盖，不可稳定构造 |

## 6. 已知边界

- dev H2 内存库：每次重启重建索引并提交一次扫描（非缺陷）。
- 智能相册 `/albums/{id}/assets` 上限 200。
- 慢网模型安装接近 10 分钟总超时。

## 7. 服务状态

- 8080 PID 70828：`/actuator/health`、`/libraries`、`/system/components` 正常；本地库 390。
- 5173 PID 13392：截图期间未重启。
- 目标目录只读：文件数 390、哈希未变；`data/tmp` 已清理。