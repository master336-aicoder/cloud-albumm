---
feature_ids: [F-FACE-02]
topics: [face, install, reload, verification]
doc_kind: report-v3
created: 2026-11-17
spec: ./spec-v3.md
design: ./design-v3.md
tasks: ./tasks-v3.md
---

# F-FACE-02 执行与验证记录 v3（受控安装 / 热重载）

## 1. 环境基线

| 项 | 值 |
| --- | --- |
| 后端 | `java -Djavax.net.ssl.trustStoreType=WINDOWS-ROOT -jar server/target/cloudalbum-server-0.1.0.jar --spring.profiles.active=dev`，PID **79964** |
| 前端 | Vite `http://localhost:5173`，PID **71016**（全程未重启） |
| 模型 | `data/models/face/{yunet.onnx 232589B, mobilefacenet.onnx 13616099B}`，`engineState=READY`，`face.model=NORMAL` |
| 锚点（实测） | detect `8f2383e4…52fa4` / 232589B；zip `57d31b56…7c72` / 14969382B；member `9cc6e4a7…eb4f` / 13616099B |

## 2. 重启台账（节选）

| 批次 | 目的 | 旧 PID → 新 PID | 关键结果 |
| --- | --- | --- | --- |
| R6 / R6' / R6'' | 首次加载、TLS、guard 重入 | 5452 → 18816 → 82904 → 23192 | 下载成功；重载修复 |
| R8 / R8' | 基线、进度修复 | 23192 → 74676 → 23740 | V29 通过（2%→69%，68ms） |
| R7 / R7' | 负向矩阵 | 23740 → 74008 → 79200 | V33/V36/V38 通过 |
| R8'' / R10 | 基线、V40/V43/V45/V47 | 79200 → 79668 → 79480 | 全部通过 |
| R11 | V47 重采 | 79480 → 70312 | `pass=true`，ENGINE_FAILED 场景 |
| R8''' | 最终恢复 | 70312 → **79964** | `models=OK/READY`、`packs=200`、`face=NORMAL`、5173=71016 |

## 3. 全部验证结论

| V | 结论 | 证据 / 实测 |
| --- | --- | --- |
| V29 | 通过 | 真实下载 → 校验 → 写入 → 自动重载 → `SUCCEEDED`/`READY`，68ms，PID 不变 |
| V30 | 通过 | 离线 `verify=NOT_INSTALLED`；文件存在后重启 `READY` |
| V31 | 通过 | 第二次 install 同 `taskId`、`existing=true`；首次 `false` |
| V32 | 不可构造（设计结论） | `submit` 在 `diagnostics.ready=true` 时直接 400；`SKIPPED` 仅在“文件合法但引擎不可用”的短暂窗口可达，无法稳定构造；代码路径保留 |
| V33 | 通过 | `HTML_RESPONSE` / `SIZE_INVALID` / `CHECKSUM_MISMATCH` 三类均 `FAILED`，无 `.part` |
| V35 | 通过 | 失败后目录集合不变；`.part` 与 target 同目录、`finally` 清理 |
| V36 | 通过 | `partial`：`FAILED`/`HTTP_STATUS`，`files=[yunet INSTALLED, mobilefacenet FAILED]` |
| V37 | 通过 | 下载中取消 → `CANCELLED`/`cancelled=true`，无临时文件，模型仍 `READY` |
| V38 | 通过 | `hang` + `read-timeout=3000` → `TIMEOUT`，逐文件 `FAILED` |
| V39 | 通过 | 重载 `SUCCEEDED`、68ms、PID 不变 |
| V40 | 通过 | 坏模型启动 `FAILED`；`reload` → 409 `CA-COM-006`；`lastReloadResult=FAILED`、`LOAD_FAILED`、3ms |
| V41 | **通过** | 新增 `OnnxFaceEngineReloadTest`（4 例）：成功替换并关闭旧会话、失败保留旧会话（close=0）、detach 关闭、无模型 skipped；单测 4/4 |
| V42 | 通过 | 无模型 `reload` → 409 `CA-COM-006`（R6） |
| V43 | 通过 | 安装中 `reload` → 409 `CA-SYS-003`；`face-index` → 409 `CA-SYS-003` 且任务数 0→0；取消成功 |
| V44 | 通过 | 无 `restart/shutdown` 端点（仅注释）；面板无启停/重启控件 |
| V45 | 通过 | VIEWER 5 端点全部 403 `CA-COM-004`；临时账号已 PURGE |
| V46 | **通过** | `audit-logs` 含 `FACE_MODEL_INSTALL_SUBMIT` / `_RESULT` / `FACE_ENGINE_RELOAD`；detail 脱敏（`sourceId`/`status`/`reloadResult`/`durationMs`）；正则扫描 0 命中 |
| V47 | **通过（重采）** | `v3x-jump.json`：`pass=true`；ENGINE_FAILED → `?tab=components&focus=face.model`；高亮、在视口、按钮 `install/reload/verify/recheck`；`.face-reason` 1 条；无禁止控件 |
| V48 | 通过 | `v-face-status`（ENGINE_FAILED、组件 12）、`v-face-unavailable`（allPass=true）；全量测试 **65/65** |

## 4. 本轮新增修复

1. **架构循环（ai ↔ system）**：取消操作下沉到 `TaskSubmitter.cancelTask(taskId, type)`（默认不支持，`InMemoryTaskEngine` 覆盖并校验类型）；`FaceModelOperationsController` 不再依赖 `system.task`/`system.repository`。`ModuleBoundaryTest` 通过。
2. **V41 可测性**：`OnnxFaceEngine.sessionFactory` 改为可替换（包内测试钩子），新增 4 例重载单测。
3. **V47 证据**：脚本 `pass` 改为布尔，并在异常态重采，证据 `pass=true`。

## 5. 构建与测试

- 后端全量测试 **65/65** 通过（61 基线 + `OnnxFaceEngineReloadTest` 4 例）。
- 前端 `npm run build`（`vue-tsc --noEmit`）通过。
- `build-single-jar.ps1`：`BUILD SUCCESS`，门禁 `geo 26 条、字体 11/11 合法`。

## 6. 已知边界（非缺陷）

- 慢网首装可能接近 10 分钟总超时（D9）。
- 安装路径下“重载失败无法保留旧会话”受 Windows 文件锁约束（D2），已按 DEGRADED/`LOAD_FAILED` 表达。
- V32 `SKIPPED` 被前置 400 覆盖，无法稳定构造。

## 7. 服务状态

- 8080 PID **79964**：`/ai/models=OK/READY`、`/map/packs=200`、`/system/components=12（7+5）`、`face.model=NORMAL`。
- 5173 PID **71016** 未变；`web/public/fonts` 11 分片未动；`data/tmp` 构造目录与 mock 已清理。
- 证据：`screenshots/face-status/v3x-jump.png`、`v3x-jump.json`，脚本 `scripts/verify/v3-face-install.mjs`。