---
feature_ids: [F-FACE-01, F-SYS-01]
topics: [face, diagnostics, system-status, verification]
doc_kind: report-v2
created: 2026-11-17
spec: ./spec.md
design: ./design.md
tasks: ./tasks.md
tasks_v2: ./tasks-v2.md
---

# F-FACE-01 / F-SYS-01 执行与验证记录 v2（P8–P14 增量）

> 本文件为 v1 记录的增量收口：保留 v1 的历史结论（见文末），本轮以 v2 实测为准。
> 验收口径：HTTP 200 不作为可用判据；`blocked` 不写成“通过”。

## 1. 环境基线（2026-11-17）

| 项 | 值 |
| --- | --- |
| 后端 | `java -jar server/target/cloudalbum-server-0.1.0.jar --spring.profiles.active=dev`，cwd=仓库根；R4 后 PID **5452** |
| 前端 | Vite `http://localhost:5173`，PID **71016**（全程未重启） |
| 模型目录 | `data/models` 不存在 → `reason=DIR_MISSING`（基线） |
| 其他 | `data/maps` 1 包；`web/public/fonts` 11 分片（未被动过）；`data/pmtiles-bin` 存在 |

## 2. 重启记录（§0.2 五步执行）

| 批次 | 目的 | 旧 PID | 新 PID | 启动参数追加 | 恢复后 `/ai/models` | `/map/packs` | 5173 PID |
| --- | --- | --- | --- | --- | --- | --- | --- |
| R1 | 加载 P8 修正 | 71688 | 71956 | 无 | DIR_MISSING | 200 | 71016 |
| R2 | V3 + V16 | 71956 | 17064 | `--app.ai.face.model-dir=./data/tmp/face-corrupt --app.system.glyph-dir=./data/tmp/glyph-v16` | ENGINE_FAILED | 200 | 71016 |
| R3 | V4 | 17064 | 82288 | `--app.ai.face.enabled=false` | DISABLED | 200 | 71016 |
| R4 | 恢复基线 | 82288 | 5452 | 无 | DIR_MISSING | 200 | 71016 |

R4 后复核：`/system/components` = 7 组件 + 5 工具包（4 组），`face.model=MISSING`；`data/tmp` 已清理。

## 3. 偏差处理（B1–B10）

| # | 结果 | 说明 |
| --- | --- | --- |
| B1 | 已修复 | `probe()` 改为 8 线程并行 + 单项 `probeTimeoutMs`（默认 500ms）+ 整体 1800ms 兜底 + 单项异常隔离（`UNKNOWN`） |
| B2 | 已修复 | `face.model`：`DIR_MISSING/FILE_MISSING/FILE_TOO_SMALL/UNREADABLE → MISSING`；`ENGINE_FAILED/DISABLED → DEGRADED`；detail 增加 `yunetOk/embedOk/engine` |
| B3 | 已修复 | `storage.backend`：`offline>0 || unknown>0 → DEGRADED`；空表 → `MISSING` |
| B4 | 已修复 | `map.pack` detail 增加 `parsable/invalid` |
| B5 | 已修复 | 显式 `glyph-dir` 非空时**不回落** public；新增 classpath 兜底（`source=classpath`） |
| B6 | 已修复 | `InMemoryTaskEngine.stats()` + `TaskEngineStats`（queued/running/failed/maxAttempts/runningFlag），组件改用 stats |
| B7 | 已修复 | `AppVersion.CURRENT` 单一事实源，`/system/info` 与 `backend` 共用 |
| B8 | 已修复 | 前端新增 `SERVER_ERROR`（5xx）；与 `BACKEND_UNREACHABLE` 区分 |
| B9 | **未实现（blocked）** | 面板“立即测试存储”按钮未做；V22 未验证 |
| B10 | 部分完成 | 新增 `FaceModelDiagnosticsTest`（6 例）、`PathMaskerTest`（3 例）；`FaceClusterIdempotencyTest`、`SystemComponentsApiTest` 未编写 |

## 4. V1–V28 结论

| V | 结论 | 证据 / 说明 |
| --- | --- | --- |
| V1 | 通过 | `screenshots/face-status/v1-model-missing.png`；DOM `MODEL_MISSING`，人物识别 disabled、聚类 enabled |
| V2 | 通过 | `v2-corrupt-300b.png`；`/ai/models` `FILE_TOO_SMALL`；页面 `MODEL_CORRUPTED`；清理后恢复 `DIR_MISSING` |
| V3 | 通过 | `v3-engine-failed.png`；`ENGINE_FAILED`；日志 `face engine init failed: category=模型文件格式不合法`（无路径） |
| V4 | 通过 | `v4-disabled.png`；`DISABLED`（优先级高于 DIR_MISSING） |
| V5 | blocked | 需 VIEWER 账号，本轮未创建 |
| V6 | 通过 | `v6-404.png` + `v6-inject.json`：404 → `API_MISSING` |
| V7 | 通过 | `v7-timeout.png`：超时 → `BACKEND_UNREACHABLE` |
| V8 | blocked | 需“模型可用 + 无库”；当前模型缺失，`NO_LIBRARY` 被更高优先级覆盖 |
| V9 | 部分通过 | 注入 404/500 均只渲染 1 条原因；VIEWER 场景未测 |
| V10 | blocked | 需真实模型 + 已索引人脸数据（D11 未执行下载） |
| V11 | blocked | 任务链路未实跑 |
| V12 | blocked | 同上（`existing/force` 代码路径已实现） |
| V13 | blocked | 需“移走-移回模型 + 页面重新检测”链路 |
| V14 | 通过 | `/ai/models` 无 `path`，含 `reason/fileName/dirAlias`；`available=false ⇒ reason≠OK` |
| V15 | 通过 | `02-system-components.png`：7 组件 + 5 工具包（4 组） |
| V16 | 通过 | 接口三态：MISSING(source=config,total=0) / NORMAL(valid=1) / DEGRADED(invalid=1)；UNKNOWN 由超时隔离实现（未单测注入） |
| V17 | blocked | 需 EDITOR/VIEWER 账号 |
| V18 | 通过 | 接口响应正则扫描命中 **0**；证据文件无凭据 |
| V19 | 通过 | 20 次采样：components max **0.028s**、`/ai/models` max **0.020s**、`durationMs` max **2ms**；`lastCheckedAt` 未被探测链路修改 |
| V20 | 部分通过 | 进入 tab 触发 1 次请求；“重新检测”手动 1 次；静置 60s 未采样 |
| V21 | 未通过（未验证） | 单测注入 `map.pack` 异常未实现；代码路径已具备（异常 → UNKNOWN） |
| V22 | blocked | 依赖 B9 按钮，未实现 |
| V23 | 通过 | 既有 5 个 tab 可正常加载（页面截图可见） |
| V24 | 通过 | 后端 `mvnw test` **61/61**（52 基线 + 9 新增） |
| V25 | 通过 | `npm --prefix web run build`（含 `vue-tsc --noEmit`） |
| V26 | 通过 | 见 §2 PID 台账；5173 全程 71016 |
| V27 | 通过 | 证据目录 `screenshots/face-status/` 归档截图与 JSON |
| V28 | 通过 | 未新增运行时依赖（仅新增测试与脚本） |

## 5. 未完成与跟进

1. **B9/V22**：面板“立即测试存储”未实现（需 `storageApi.test` 与后端 id 聚合）。
2. **V5/V17**：需临时 VIEWER 账号；建议下一轮创建后删除。
3. **V10–V13**：需安装人脸模型（约 13MB）并完成一次真实索引；本轮未下载。
4. **V21**：`SystemComponentsApiTest` 未编写，超时/异常隔离仅通过代码审查与 V19 时延间接证明。
5. **V8/V20 静置采样**：依赖模型可用与 60s 观测窗口，未执行。

## 6. 证据索引

| 文件 | 内容 |
| --- | --- |
| `screenshots/face-status/v1-model-missing.png` | 模型缺失原因区 |
| `screenshots/face-status/v2-corrupt-300b.png` | 300B 损坏模型 |
| `screenshots/face-status/v3-engine-failed.png` | 引擎加载失败 |
| `screenshots/face-status/v4-disabled.png` | 功能关闭 |
| `screenshots/face-status/v6-404.png`、`v7-timeout.png` | 注入 404 / 超时 |
| `screenshots/face-status/v6-inject.json` | 注入三轮断言 |
| `screenshots/face-status/01-people-reason.png`、`02-system-components.png` | 基线页面 |
| `scripts/verify/v-face-status.mjs` | 人物/组件页面验证 |
| `scripts/verify/v-face-unavailable.mjs` | V6/V7 注入验证 |

## 7. v1 历史结论（保留）

- v1 记录中的“仅 10 次采样最大 52ms”已被 V19（20 次）取代。
- v1 把 V2 标注为“需重启”属于过度保守：`/ai/models` 每次请求实时读取文件，**无需重启**（本轮已实测）。
- v1 的“52/52”不含新增测试；本轮为 61/61。