---
doc_kind: testing
owner: qa
last_reviewed: 2026-11-17
update_triggers: [测试分层变更, 测试数变更, 新增验收脚本]
---

# 测试策略

## 1. 分层

| 层 | 范围 | 工具 |
| --- | --- | --- |
| 单元 | 服务/策略/诊断/路径 | JUnit 5 + AssertJ + Mockito |
| 集成 | Spring 上下文、API、权限 | `@SpringBootTest` + MockMvc |
| 架构 | 模块边界/循环 | ArchUnit |
| 前端 | 类型与构建 | `vue-tsc --noEmit` + Vite build |
| 页面验收 | 地图/人脸/组件/安装 | CDP（`scripts/verify/*.mjs`，零依赖） |

## 2. 命令

```powershell
.\server\mvnw.cmd -f server\pom.xml test
npm --prefix web run build
node scripts/verify/check-doc-links.mjs --include-root
```

## 3. 测试数（单一来源）

**75 个后端用例**（2026-11-17），含 52 基线 + 人脸诊断/重载/脱敏/地图启动 + 路径策略 10 例。

## 4. 验收脚本

- `v7-api-404.mjs`：地图包接口 404 降级。
- `v-face-status.mjs`：人物原因区与组件面板。
- `v-face-unavailable.mjs`：404/500/超时注入。
- `v3-face-install.mjs`：人物页跳转与面板高亮。
- `final-screenshots.mjs`：全功能截图矩阵。

## 5. 证据归档

- 截图：`screenshots/final/**`（manifest 最后写）。
- 报告：`docs/_reports/**`、`screenshots/final/REPORT.md`。
- 每轮结论：`docs/features/*/verification*.md`。

## 6. 门禁

全量测试全绿；前端构建通过；单 jar 门禁 `exit=0`；文档链接/元数据/口径三节退出码 0。