# CloudAlbum · 自托管云相册（基础架构）

> 项目代号 **CloudAlbum**。本仓库是依据 `doc/` 需求与设计文档落地的基础代码基线：
> **Java 21 + Spring Boot 3.3 + JPA + H2 内存库 + Flyway** 后端，**Vue 3 + TypeScript + Vite 5 + Pinia + Element Plus** 前端。

## 1. 当前实现范围

基础架构已打通一条可运行的纵向链路：

| 能力 | 状态 |
| --- | --- |
| 统一响应 `{code,message,data,traceId}`、错误码全表、全局异常 | ✅ |
| Argon2id 登录、access/refresh 双令牌、HttpOnly Cookie、失败锁定、首启向导、CSRF 双提交（可配置） | ✅ |
| 账户管理：用户 CRUD/启停/角色、家庭组与成员、资源级 ACL、配额 | ✅ |
| 存储 SPI：`StorageAdapter` + 本地文件系统 + Mock + SMB 2/3、FTP/FTPS、SFTP、WebDAV、S3 兼容适配器 + 能力探测 + 配置 AES-GCM 加密 | ✅ |
| 本地目录扫描（SHA-256、尺寸、dHash、占位色、增量比对、移动识别、多副本合并、MISSING/墓碑） | ✅ |
| 分片上传（8 MB、乱序幂等、断点续传、秒传、合并校验、原子落位）+ 客户端本地备份登记 | ✅ |
| 时间轴 keyset 分页、缩略图按需生成（S/M/L）、原件 Range 流式取流、变体选择、离线预览降级 | ✅ |
| 批量操作、回收站恢复/清除、流式 ZIP（分卷）、缺失视图/清理、四类维护任务 | ✅ |
| 组织：相册/嵌套/智能相册、层级标签、人物、收藏/评论/点赞、去重建议、保存搜索 | ✅ |
| 分享：密码/有效期/次数/禁下载/禁原图/水印、访客令牌、访问审计、收集上传 | ✅ |
| 结构化检索（查询语法 + 相机/地点/标签/人物/时间/评分）、搜索建议 | ✅ |
| 树形导航（自研 TreeView，能力模型对齐 jsTree / ADR-013）：dir/album/tag/person/storage/library 六源、祖先链、树内搜索、懒加载、虚拟滚动、多选、右键菜单、内联重命名、深链、拖拽移动 | ✅ |
| 变更流 `change_log` + `/sync/changes` + `/sync/push` + SSE `/events` | ✅ |
| 系统：任务引擎、审计过滤、指标、元数据备份导出/恢复、配置白名单 | ✅ |
| 设备配对与客户端能力协商；AI 分析契约（Noop Provider 占位） | ✅ |
| Flyway V1 全量表 + V2 种子 + V3 需求校准 + V4 功能面增量（含 saved_search/device_pairing/sync_op） | ✅ |
| ArchUnit 模块边界、单元测试 + MockMvc 全链路集成测试（32 个） | ✅ |
| 桌面端（Tauri 2）：远程/单机双模式、设备配对令牌、托盘/自启、监视文件夹、拖拽上传、系统通知、自动更新 | ✅ |
| Windows 安装包（NSIS/MSI）、sidecar（Jar + jlink 运行时）、桌面构建脚本 | ✅ |

**按设计文档保留的后续项**：FFmpeg 转码、HEIC/RAW 原生解码、人脸/CLIP 真实模型、移动客户端（Flutter）。桌面端已交付，详见 [`doc/12-桌面端实现说明.md`](./doc/12-%E6%A1%8C%E9%9D%A2%E7%AB%AF%E5%AE%9E%E7%8E%B0%E8%AF%B4%E6%98%8E.md)；设计偏差登记见 `doc/07` §1.4。

## 2. 目录结构

```text
web-photos/
├── doc/                     # 需求与设计基线
├── server/                  # Spring Boot 单模块
│   ├── mvnw / mvnw.cmd      # Maven Wrapper（自包含）
│   ├── pom.xml
│   └── src/main/java/com/cloudalbum/
│       ├── common/          # 响应、异常、安全、任务端口、工具、配置
│       ├── acc/             # 账户、登录、首启向导、会话
│       ├── storage/         # SPI、local/mock/smb/ftp/sftp/webdav/s3 适配器、后端管理
│       ├── library/         # 媒体库、资产、时间轴
│       ├── indexing/        # 扫描、媒体探测、缩略图
│       ├── vie/             # 取流、预览、Range
│       ├── search/          # 关键词检索
│       ├── sync/            # 变更流、SSE
│       ├── system/          # 任务引擎、审计、配置、指标、演示数据
│       └── ai|imp|organize|share/  # 端口与领域骨架
├── web/                     # Vue 3 + Vite 前端
│   └── src/{api,stores,router,layouts,views,components,utils,styles}
├── scripts/                 # run-dev / demo-seed / build-single-jar
└── data/                    # 运行期派生件、上传临时区、示例素材（git 忽略）
```

## 3. 快速开始

### 3.1 环境

- JDK 21（必须）
- Node.js 18+（建议 20/22；本机以 Node 26 验证）
- 无需预装 Maven：仓库自带 `server/mvnw.cmd` / `server/mvnw`

> 本机已配置的完整环境清单（JDK/Node/Python/Maven/Gradle 版本、环境变量、PATH、中间件与 IDE 路径、自检与排障）见 [`doc/09-本地开发环境配置.md`](./doc/09-本地开发环境配置.md)。

### 3.2 一键开发

```powershell
.\scripts\run-dev.ps1
```

- 后端：<http://localhost:8080>
- 前端：<http://localhost:5173>
- Swagger：<http://localhost:8080/swagger-ui.html>

### 3.3 手动启动

```powershell
# 后端（默认内存库 + 种子数据；启动后自动生成 24 张示例图并触发扫描）
.\server\mvnw.cmd -f server/pom.xml spring-boot:run "-Dspring-boot.run.profiles=dev"

# 前端
npm --prefix web install
npm --prefix web run dev
```

> Maven 本地仓库默认 `D:\maven\repo`（用户级 `~/.m2/settings.xml`）。如需临时切换：
>
> ```powershell
> .\server\mvnw.cmd -f server/pom.xml -Dmaven.repo.local=$env:MAVEN_REPO_LOCAL spring-boot:run "-Dspring-boot.run.profiles=dev"
> ```

### 3.4 默认账号

| 账号 | 口令 | 角色 |
| --- | --- | --- |
| `admin` | `CloudAlbum@2026` | OWNER |
| `family` | `Family@2026` | VIEWER |

### 3.5 单 Jar 交付（前端内嵌）

```powershell
# 构建（Windows）
.\scripts\build-single-jar.ps1

# 生产启动（H2 file + 演示数据关闭 + 优雅停机）
$env:APP_SECRET_KEY = "<32 字节 Base64>"
.\scripts\run-prod.ps1 -Port 8080 -DataDir D:/CloudAlbum/data
```

```bash
# Linux
./scripts/run-prod.sh
# 或 systemd：deploy/cloudalbum.service
```

前端构建产物会复制到 `server/src/main/resources/static/`，由 Spring Boot 直接托管。生产部署（Windows/Linux、systemd、Nginx、备份/升级/回滚）见 [`doc/16-部署与运维手册.md`](./doc/16-部署与运维手册.md)。

### 3.6 Windows 桌面端（Tauri 2）

```powershell
# 开发：启动 Vite + 可选后端，并打开 Tauri 窗口
.\scripts\dev-desktop.ps1

# 构建 sidecar（服务端 Jar + jlink 精简 JRE）与安装包
.\scripts\build-sidecar.ps1
.\scripts\build-desktop.ps1 -Bundle nsis
```

- 两种模式：**远程客户端**（连接已有实例，设备配对 + 静默续期）与 **单机模式**（内置 sidecar + H2 file，无需 Docker）。
- 原生能力：托盘常驻、开机自启、监视文件夹自动导入（5 s 防抖）、窗口拖拽上传、系统通知、多窗口查看器、在文件管理器中定位、签名更新。
- 令牌使用系统凭据库（不可用时 AES-256-GCM）加密，不以明文落盘。
- 安装包产物：`desktop/src-tauri/target/release/bundle/nsis/`（MSI 加 `-Bundle msi`）。
- 详细架构、命令表、权限与验收矩阵见 [`doc/12-桌面端实现说明.md`](./doc/12-%E6%A1%8C%E9%9D%A2%E7%AB%AF%E5%AE%9E%E7%8E%B0%E8%AF%B4%E6%98%8E.md)。

## 4. 验证命令

```powershell
# 后端：单元测试 + 架构测试 + 登录/健康冒烟
.\server\mvnw.cmd -f server/pom.xml test

# 前端：类型检查 + 生产构建
npm --prefix web run build
```

已验证结果：
- `mvn test`：32 个测试全部通过（ArchUnit 4 条规则、PathGuard/ByteRange/资产状态、本地/WebDAV 适配器、登录冒烟、5 组全链路功能集成测试）。
- 启动后 Flyway 依次应用 V1/V2/V3/V4；`/actuator/health` 返回 `UP`。
- 演示扫描完成后时间轴返回资产，缩略图返回 `200 image/jpeg`，原件支持 `206 Range`。
- 上传/分片/秒传、相册/标签、分享密码解锁、ZIP、回收站、树导航、备份导出、设备配对均已由集成测试覆盖。

## 5. 关键约定

- **统一响应**：成功 `code=0`；错误 `code="CA-<域>-<3位>"`，HTTP 状态语义化；响应含 `traceId`，与日志 MDC 一致。
- **安全**：无状态 JWT，access 15 min / refresh 7 d，refresh 存 HttpOnly Cookie 并可轮换；Argon2id（64 MiB、t=3、p=4）；登录失败 5 次锁定 15 min。
- **图片鉴权**：`<img>/<video>` 无法设置 Authorization 头，媒体端点兼容 `?access_token=` 查询参数（仅 access token）。
- **存储只读优先**：`StorageCapabilities.canWrite()` 决定可写操作；原件零改写。
- **派生件**：内容寻址落磁盘（`data/cache/{backendId}/{hash2}/{hash}/{size}.jpg`），数据库只存相对路径。
- **迁移**：DDL 由 Flyway 持有，JPA `ddl-auto=none`；切换 PostgreSQL 只需改数据源（见 `doc/08` §12.4）。
- **环境变量**：生产建议设置 `APP_SECRET_KEY`（32 字节 Base64）；未设置时开发模式使用临时密钥，重启后令牌失效。

## 6. 主要接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/v1/auth/login` | 登录，返回 access + refresh Cookie |
| POST | `/api/v1/auth/refresh` | 刷新 access |
| GET | `/api/v1/setup/status` | 首启状态 |
| POST | `/api/v1/setup` | 首启初始化（仅无 OWNER 时） |
| GET | `/api/v1/me` | 当前用户与权限 |
| GET/POST | `/api/v1/storage/backends` | 存储后端列表/创建 |
| POST | `/api/v1/storage/backends/{id}:test` | 连接测试 |
| GET | `/api/v1/storage/backends/{id}/browse?path=` | 目录浏览 |
| GET/POST | `/api/v1/libraries` | 媒体库列表/创建 |
| POST | `/api/v1/libraries/{id}:scan` | 触发扫描任务 |
| GET | `/api/v1/libraries/{id}/timeline` | 时间轴（游标分页） |
| GET | `/api/v1/assets/{id}` | 资产详情 |
| GET | `/api/v1/assets/{id}/thumb?size=s` | 缩略图（强缓存） |
| GET | `/api/v1/assets/{id}/content` | 原件取流（Range） |
| GET | `/api/v1/search?q=&camera=&from=&tagId=&sort=` | 结构化检索 |
| POST | `/api/v1/uploads`、`PUT /api/v1/uploads/{id}/chunks/{index}` | 创建上传/分片 |
| POST | `/api/v1/uploads/{id}:complete` | 合并完成并建索引 |
| GET | `/api/v1/albums`、`/api/v1/tags`、`/api/v1/people` | 组织与元数据 |
| POST | `/api/v1/shares`、`GET /api/v1/s/{token}` | 分享管理与访客元信息 |
| GET | `/api/v1/tree/{source}` | 树形导航（懒加载） |
| GET/POST | `/api/v1/trash`、`/api/v1/assets:zip` | 回收站与批量打包 |
| POST | `/api/v1/backup:export`、`/api/v1/backup:restore` | 元数据备份/恢复 |
| GET/POST | `/api/v1/users`、`/api/v1/groups`、`/api/v1/acl/grants` | 账户与权限管理 |
| GET | `/api/v1/tasks` | 任务中心 |
| GET | `/api/v1/sync/changes?since=0`、`POST /api/v1/sync/push` | 增量同步 |
| POST | `/api/v1/device-pairings`、`/api/v1/client:pair` | 桌面/移动设备配对（10 min 一次性码） |
| POST | `/api/v1/client/refresh` | 设备令牌轮换 |
| GET/DELETE | `/api/v1/device-pairings` | 已配对设备列表/远程下线 |
| GET | `/api/v1/client/capabilities` | 客户端能力协商 |
| POST | `/api/v1/ingest/local` | 监视文件夹路径登记（不复制原件） |
| GET | `/actuator/health` | 健康探针 |

完整清单见 `doc/07` §10.4 与 `doc/08` 第 7 章；运行期 OpenAPI 见 `/v3/api-docs`。

## 7. 已知边界

- H2 为**内存数据库**：进程重启后索引需重扫，原件不受影响；需要持久化时按 `doc/08` §12.3 切换到 H2 file 或 PostgreSQL。
- 单实例、单租户；无 Redis/MQ；任务队列、SSE 均为进程内实现。
- 单库资产上限默认 50,000（`app.library.max-assets`）。
- 已实现 `local`、`mock`、`smb`（SMB 2.0.2+，SMB1 需显式开启）、`ftp`/`ftps`、`sftp`、`webdav`、`s3`（AWS/MinIO/OSS/R2）；符号链接默认不跟随，SFTP 主机密钥变更需人工确认。
- 视频仅直链播放；不兼容编码的异步转码、HEIC/AVIF/JXL 原生解码为后续项。
- AI 能力由 `NoopAiProvider` 占位，接口契约已冻结。
- 分享水印作用于缩略图派生件；原件零改写。
- 前端分享页、相册、人物页面已实现（密码解锁、相册详情、人物命名/合并）；视频转码与 HEIC/AVIF 原生解码仍为后续。

## 8. 文档索引

- [需求分析](doc/README.md)
- [功能需求](doc/02-功能需求.md)
- [存储协议与适配层](doc/03-存储协议与适配层.md)
- [非功能需求](doc/04-非功能需求.md)
- [技术架构设计](doc/07-技术架构设计.md)
- [详细设计](doc/08-详细设计.md)
- [本地开发环境配置](doc/09-本地开发环境配置.md)
- [开发计划](doc/10-开发计划.md)
- [接口设计与接口文档](doc/11-接口设计.md)
- [桌面端实现说明](doc/12-桌面端实现说明.md)
- [存储协议实现说明](doc/13-存储协议实现说明.md)
- [功能测试案例与执行报告](doc/14-功能测试案例与执行报告.md)
- [需求覆盖矩阵](doc/15-需求覆盖矩阵.md)
- [部署与运维手册](doc/16-部署与运维手册.md)

---

# 关于作者

> 源码猿（master336）—— 一个把「踩过的坑」写成「别人脚下的路」的技术作者。

## 一句话介绍

**源码猿（master336）**，现就职于**某公司**，担任**高级技术架构师 / 产品售前专家**（腾讯云开发者社区认证）。长期深耕 Java 后端与分布式架构，近年将主要精力投向 **AI Agent、大模型私有化部署与工程化落地**，坚持用「能跑通、可复现、讲原理」的标准写每一篇文章。

## 身份与平台

| 平台 | 主页 | 身份 / 荣誉 |
| --- | --- | --- |
| CSDN 博客 | [master336.blog.csdn.net](https://master336.blog.csdn.net) | 人工智能领域**新星创作者**，原力等级 **298**，累计获赞 **461** 次、评论 **86** 条 |
| 腾讯云开发者社区 | [cloud.tencent.com/developer/user/1558800](https://cloud.tencent.com/developer/user/1558800) | 认证作者 · 某公司｜高级技术架构师、产品售前专家 |

## 技术视野

作者的写作版图横跨「从底层到应用、从传统工程到 AI 原生」的完整链路：

- **后端与架构**：Java、Spring / SpringBoot / SpringCloud、微服务架构、Maven
- **数据与存储**：MySQL、Redis、PostgreSQL、Greenplum、GaussDB、ETL 与大数据处理
- **运维与基础设施**：Linux、Nginx、操作系统、网络协议（TCP/UDP、HTTP/HTTPS、OSI 七层模型）、RabbitMQ
- **前端与客户端**：JavaScript、CSS、Vue.js、HTML、Android、微信小程序
- **AI 与智能化**：机器学习、NLP、图像处理、数据分析、AIGC
- **AI 工程化（近期主线）**：AI Agent 架构与多智能体协同、Ollama / ComfyUI 私有大模型部署、MCP 协议、Skill 资产化、大模型评测与上下文召回

## 写作风格

不同于「Hello World 式」的速食教程，作者的文章有三个鲜明特点：

1. **讲透原理** —— 不满足于告诉你「怎么做」，更在意解释「为什么这么做」；
2. **给出可落地的工程** —— 完整目录结构、核心代码、硬件选型、避坑清单，拿来就能改；
3. **有数据、有出处** —— 明确区分哪些是实测、哪些是预测、哪些不可横向比较，拒绝拍脑袋结论。

近期在腾讯云开发者社区连续产出《用 CodeArts 把一个自托管云相册真正做完》《Ollama 私有大模型部署与生态配置完全指南》《从零构建 AI Agent：一份写给工程师的深度开发指南》《一次讲透 HTTP 与 HTTPS》等长文，几乎保持日更节奏。

## 联系方式

- CSDN：[https://master336.blog.csdn.net](https://master336.blog.csdn.net)
- 腾讯云开发者社区：[https://cloud.tencent.com/developer/user/1558800](https://cloud.tencent.com/developer/user/1558800)

---

## ☕ 支持作者

看到这里，说明你已经陪我读到了文章的最后。

如果这些文字曾经帮你**少踩一个坑、少熬一个夜、少走一次弯路**，那它就是有价值的。写作这件事，靠的不只是兴趣，还有一台够用的机器、几个付费的实验环境、以及愿意花在查证与实测上的时间。

**你的每一份支持，都会变成下一篇文章里的一个真实实验、一次更深入的拆解。**

> 不用有压力 —— 一杯咖啡的钱，就足够让我开心很久。
> 当然，一个点赞、一条评论、一次转发，同样是最好的鼓励。

### 打赏渠道

<div align="center">

| 微信支付 | 支付宝 |
| :---: | :---: |
| ![微信支付二维码](images/wx.png) | ![支付宝二维码](images/zfb.jpg) |
| *推荐使用微信支付* | *支持信用卡 / 花呗付款* |

</div>

### 不打烊的支持方式

如果不方便打赏，下面这些同样珍贵：

- 👍 **点赞** —— 让更多人看到这篇内容
- ⭐ **收藏** —— 下次要用时能第一时间找到
- 💬 **评论** —— 你的问题常常是下一篇选题的起点
- 🔗 **转发** —— 把有用的东西分享给需要的朋友

感谢每一位读到这里的人。我们下篇文章见。

---

*Made with ❤️ by 源码猿（master336）*
