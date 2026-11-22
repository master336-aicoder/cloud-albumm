---
doc_kind: deployment
owner: ops
last_reviewed: 2026-11-17
update_triggers: [环境变更, 启动参数变更, 发布]
---

# 部署指南

## 1. 环境要求

- JDK 21、Node.js 20+、npm、Windows PowerShell 5.1+。
- Maven 本地仓库 `D:\maven\repo`（用户级 `~/.m2/settings.xml`；脚本以 `MAVEN_ARGS` 兜底）。
- 离线资源：`data/maps/china.pmtiles`（约 65MB）、`web/public/fonts`（11 个 pbf）。

## 2. 开发启动

```powershell
powershell -ExecutionPolicy Bypass -File scripts/run-dev.ps1
```

后端 `8080`、前端 `5173`。脚本已带 `-Djavax.net.ssl.trustStoreType=WINDOWS-ROOT`（企业 TLS 拦截环境必需）。

## 3. 单 jar

```powershell
powershell -ExecutionPolicy Bypass -File scripts/build-single-jar.ps1
java -Djavax.net.ssl.trustStoreType=WINDOWS-ROOT -jar server/target/cloudalbum-server-0.1.0.jar --spring.profiles.active=prod
```

门禁：geo 类、`static/index.html`、`static/geo/china.json`、≥1 个合法字体分片（长度≥1024 且首字节非 `<`）。

## 4. 桌面端

```powershell
powershell -ExecutionPolicy Bypass -File scripts/build-sidecar.ps1
```

桌面端默认不预置人脸模型与瓦片包，缺失时走降级提示。

## 5. 本地库初始化

启动时通过环境变量注入目录，不在 yml 写真实路径：

```powershell
$env:APP_LOCAL_LIBRARY_ROOT = "C:\path\to\photos"
```

行为：幂等创建 `本地下载图库` 后端（只读）→ 库 → 挂载 → 智能相册 `默认相册`（空规则）→ 缺资产时提交扫描。日志只显示 `<local-library-root>`。

## 6. 升级与回滚

1. 备份 `${APP_DATA_DIR}`（含配置、缩略图、备份目录）。
2. 替换 jar，保留旧 jar。
3. 启动后核对 `/actuator/health`、`/api/v1/libraries`、`/api/v1/system/components`。
4. 回滚：停止服务，换回旧 jar 与数据目录。