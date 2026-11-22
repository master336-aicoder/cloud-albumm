---
doc_kind: development
owner: tech-lead
last_reviewed: 2026-11-17
update_triggers: [工具链变更, 规范变更]
---

# 开发规范

## 1. 分支与提交

- 主分支 `master`；提交信息使用 `feat/fix/docs/test(scope): 摘要`。
- 提交前必须通过后端测试与前端构建；不提交运行期数据与凭据。

## 2. 构建

```powershell
.\server\mvnw.cmd -f server\pom.xml -DskipTests package
npm --prefix web run build
powershell -ExecutionPolicy Bypass -File scripts/build-single-jar.ps1
```

Maven 本地仓库 `D:\maven\repo`；脚本以 `MAVEN_ARGS` 兜底。

## 3. 测试

`.\server\mvnw.cmd -f server\pom.xml test`（当前 75 例）；前端 `vue-tsc --noEmit`。

## 4. 热重载与启动参数

- 前端热重载由 Vite 提供；**禁止在 `web/public/fonts` 生成临时文件**（会触发 EBUSY）。
- 手工启动后端必须带 `-Djavax.net.ssl.trustStoreType=WINDOWS-ROOT`。

## 5. 脚本

- 运维脚本：`scripts/*.ps1`、`.sh`。
- 验证脚本：`scripts/verify/*.mjs`（Node 内置 fetch/WebSocket，无第三方依赖）。
- 临时产物只写 `data/tmp/**` 或系统临时目录。

## 6. 评审与文档触发点

- 变更模块边界、接口、配置、启动参数时，同步更新 `docs/` 对应文档并在 `docs/README.md` 记录 last_reviewed。
- 每轮验收更新 `docs/features/*/verification*.md` 与 `docs/testing/acceptance-matrix.md`。