---
feature_ids: [F-MAP-01]
topics: [maven, pmtiles, glyphs, config, verification]
doc_kind: tasks-v2
created: 2026-11-17
spec: ./spec-v2.md
design: ./design-v2.md
baseline_tasks: ./tasks.md
baseline_verification: ./verification.md
---

# F-MAP-01 编码任务清单 v2：运行环境恢复、瓦片包正本化、字形补齐与 V7 验证

> 唯一设计依据：`docs/features/map-place-labels/design-v2.md`（AC-7~AC-11、V11~V19、Q8-1~Q8-9）。
> 需求依据：`docs/features/map-place-labels/spec-v2.md`（AC-7~AC-11；AC-1~AC-6 全部保留，AC-3 仅收紧判定口径）。
> 基线任务：`docs/features/map-place-labels/tasks.md`（v1，P0~P5）；本清单**不重复** v1 已交付项，只做增量与纠偏。
>
> 本文档只做任务规划，**不含业务代码实现**。执行顺序 P6 → P7 → P8 → P9 → P10，每阶段末尾有检查点。

## 0. 约定、现状基线与服务保护

### 0.1 标记与复杂度

| 标记 | 含义 |
| --- | --- |
| **必改** | 直接决定某个 AC 成立，不可省略 |
| **建议** | 消除漂移/提升可观测性，可延后但不建议省略 |
| **可选** | 依赖开放问题决策，按 design-v2 默认建议规划 |

复杂度：`XS` ≤0.5h，`S` 0.5–1.5h，`M` 1.5–3h，`L` 3–6h（含自测，不含阶段验收）。

### 0.2 待确认项的执行边界（强制）

本清单按 `design-v2 §2.11` 的**默认建议**落为任务；凡标注 **【待用户确认】** 的任务：

1. 用户书面确认前，只允许执行到 **只读核验 / dry-run / 草稿**；
2. **禁止**执行破坏性动作：删除 `.pmtiles`、`git add` 字体、修改 `server/pom.xml`、全量 `-All` 下载；
3. 用户改选非默认备选时，按任务内"备选路径"调整，不得擅自混用。

### 0.3 服务保护硬约束（8080 / 5173）

1. 本清单默认 **不重启** 任何服务；P6、P7、P8、P9 全部可在现有进程上完成。
2. 唯一允许重启的场景：**P10-7 的 V6 空目录对照采集**（需临时更换 `MAP_PACK_DIR` 启动后端）。
3. 重启必须四步：**记录**（`Get-CimInstance Win32_Process` 取 PID 与命令行）→ **仅停止 8080**（禁止杀 5173）→ 以临时空目录启动同形态后端 → 采集后 **恢复** 原启动方式并验证 `map.pack-dir=<repo>\data\maps exists=true packs=1` 与 `GET /api/v1/map/packs` 200。
4. 恢复失败时的回退命令：在仓库根执行 `java -jar server/target/cloudalbum-server-0.1.0.jar --spring.profiles.active=dev`（`verification.md` 的原始方式）。
5. 全过程（PID、中断时间窗、恢复结果）必须写入 `verification-v2.md`；**未恢复前禁止推进后续任务**。
6. 禁止修改 Vite 代理目标与 CORS 白名单（`localhost:5173` 是唯一可用来源）。

### 0.4 现状基线（2026-11-17 只读核对）

| 项 | 实测 | 对任务的影响 |
| --- | --- | --- |
| `C:\Users\Administrator\.m2` | 目录，含 `repository/`、`wrapper/` | AC-7.1 前置已满足 |
| `C:\Users\Administrator\.m2\settings.xml` | **不存在** | P6-1 需新建 |
| `C:\Users\Administrator\.m2.broken-20261117` | 0 字节文件，存在 | 仅存证，不删除（沿用 v1 Q7-3=A） |
| `D:\maven\repo` | 存在，已有大量坐标目录 | 可直接复用 |
| `data/maps/china.pmtiles` 与 `server/data/maps/china.pmtiles` | **两份均存在**（design-v2 记录同大小、同 sha256 `4418db7f…f6827`） | P7-6 删除前必须重新核对哈希 |
| `scripts/lib/map-pack-probe.ps1` | 存在，默认 `server/data/maps` | P7-2 改为共享解析 |
| `scripts/verify/` | **不存在** | P9-1 需新建目录与脚本 |
| `server/pom.xml` | **无 surefire 配置** | P7-7 需新增 |
| `scripts/fetch-map-glyphs.*` | **不存在** | P8 全阶段新增 |
| 残留 `server/data/maps` 字样 | 命中 `fetch-china-pmtiles.ps1/.sh`、`install-map-pack.ps1/.sh`、`map-pack-probe.ps1`、`application-dev.yml` 共 6 个文件 | P7 逐处改；P10-5 收口 |

### 0.5 任务依赖图

```
P6（Maven 生效）──> 所有构建/测试类任务（P7-7/P7-8/P8 门禁/P10-7）
P7（目录正本化）──┬─> P8-5（补片后需 dev 起服验证字体）
                  ├─> P9（需要“有包正常态”作为 404 对照）
                  └─> P10-6（V19 需要 dev/prod 两轮请求）
P8-1/8-2（双脚本）──> P8-5/8-6/8-7（执行与负向）
P9-1 ──> P9-3（执行 V18）──> P10-7（V6/V7 成对归档）
P10-5 依赖 P7-10 的残留清单；P10-8 依赖 P10-1~P10-7 全部完成
```

---

## P6 Maven 仓库迁移（AC-7 / V11）

**阶段目标**：让 `server\mvnw.cmd`（wrapper 3.10.0）**真正**读取 `D:\maven\repo`，并保留命令行兜底与可验证的回滚路径。本阶段只改机器级配置与构建脚本，不触碰业务代码与运行配置。

- [ ] **P6-0 【必改｜只读｜复杂度 XS】实施前现状复核与证据留存**
  - **目标**：在执行任何写操作前，一次性固定 6 项事实：①`.m2` 是目录且可写；②`.m2\settings.xml` 不存在；③`D:\maven\repo` 存在可写；④两份 `china.pmtiles` 的大小与 sha256 一致；⑤8080/5173 的 PID 与启动命令行；⑥`.m2.broken-20261117` 为 0 字节且保留。
  - **涉及文件**：`C:\Users\Administrator\.m2\`、`C:\Users\Administrator\.m2.broken-20261117`、`D:\maven\repo\`、`D:\coderarts\web-photos\data\maps\china.pmtiles`、`D:\coderarts\web-photos\server\data\maps\china.pmtiles`（全部只读）
  - **验收标准**：AC-7.1、AC-8.3（哈希前置证据）
  - **验证方法**：V11 前置；V12-①（删除前哈希）
  - **备注**：输出整理为 `verification-v2.md` 的"环境基线"段；本任务不修改任何文件。

- [ ] **P6-1 【必改｜复杂度 XS】新建用户级 Maven settings.xml（唯一自动生效入口）**
  - **目标**：创建 `C:\Users\Administrator\.m2\settings.xml`，**只写**一个 `<localRepository>D:\maven\repo</localRepository>`；不复制、不覆盖、不删除 `M2_HOME`（`D:\Programs\apache-maven-3.6.3`）的全局 settings；不写相对路径；不新增 mirror/profile。
  - **涉及文件**：`C:\Users\Administrator\.m2\settings.xml`（新增，机器级，不入仓库）
  - **验收标准**：AC-7.2（唯一生效入口）、AC-7.3（输出 `D:\maven\repo`）
  - **验证方法**：V11-②（`help:evaluate -Dexpression=settings.localRepository -DforceStdout`）
  - **备注**：用户级与全局 settings 是合并关系（用户级优先），因此不会丢失全局 mirror/profile；此结论需写入 P10-1/P10-3 文档。

- [ ] **P6-2 【必改｜Q8-8 默认 A｜待用户确认｜复杂度 S】新增 `scripts/lib/maven-env.ps1` 兜底参数函数**
  - **目标**：提供唯一兜底函数 `Get-MavenRepoArgs`：`MAVEN_REPO_LOCAL` 优先，未设置时默认 `D:\maven\repo`，返回 `-Dmaven.repo.local=<repo>` 参数数组；该函数不读 settings、不判断目录是否存在。
  - **涉及文件**：`D:\coderarts\web-photos\scripts\lib\maven-env.ps1`（新增）
  - **验收标准**：AC-7.5（显式兜底可用）
  - **验证方法**：V11-④（在任意 cwd 追加该参数后结果一致）
  - **备注**：Q8-8 默认 A = Windows 脚本默认 D 盘、`.sh` 不写死。若用户选 B（只读 env、无默认值），则 `Get-MavenRepoArgs` 在 env 缺失时返回空数组，调用点不加参数；**该分支需用户确认后才实现**。

- [ ] **P6-3 【必改｜复杂度 M】四个构建/启动调用点接入兜底参数**
  - **目标**：在 `build-single-jar.ps1`（mvnw 调用行）、`build-sidecar.ps1`（mvnw 调用行，且保持"先门禁后复制"顺序）、`run-dev.ps1`（`Start-Process` 的 `-Command` 字符串内拼接参数，逐项加引号）、`dev-desktop.ps1`（`-ArgumentList` 数组追加）四处接入 `Get-MavenRepoArgs`；不得改变构建语义、不得改变 cwd（`Set-Location $root` 保持）。
  - **涉及文件**：`scripts\build-single-jar.ps1`、`scripts\build-sidecar.ps1`、`scripts\run-dev.ps1`（约第 20-24 行）、`scripts\dev-desktop.ps1`（约第 30-32 行）
  - **验收标准**：AC-7.4（compile 成功）、AC-7.5
  - **验证方法**：V11-③④；V5（构建链不回归）
  - **备注**：`run-dev.ps1` 若把数组直接塞进 `-Command` 会被拼成不可解析文本（design-v2 §2.4 A 已警示）；改完后必须实跑一次启动脚本确认参数被 Maven 接收。

- [ ] **P6-4 【建议｜Q8-8 默认 A｜待用户确认｜复杂度 S】核对 `.sh` 侧构建入口不写死 D 盘**
  - **目标**：`grep` 全部 `.sh`，确认无构建入口依赖默认仓库；若存在，只读 `MAVEN_REPO_LOCAL`，不写死 `D:\maven\repo`；在文档中记录"跨平台以 env 为准"。
  - **涉及文件**：`scripts\*.sh`（只读核对；必要时 `scripts\lib\` 下新增 sh 版函数）
  - **验收标准**：AC-7.2、AC-7.5
  - **验证方法**：V11-④（以 `MAVEN_REPO_LOCAL` 覆盖后结果一致）
  - **备注**：当前仓库无 `.sh` 构建脚本（`run-prod.sh` 不是构建入口），预计本任务为**核对 + 记录**，零代码改动；结论写入 `verification-v2.md`。

- [ ] **P6-5 【必改｜复杂度 S】回滚演练（AC-7.6），演练后字节级恢复**
  - **目标**：备份 `settings.xml` → 注释 `localRepository` 行 → 确认有效仓库回落到 `C:\Users\Administrator\.m2\repository` 且 `-DskipTests compile` 仍成功 → 恢复文件并用 sha256 比对确认与备份一致。
  - **涉及文件**：`C:\Users\Administrator\.m2\settings.xml`（临时修改后恢复）
  - **验收标准**：AC-7.6
  - **验证方法**：V11-⑤
  - **备注**：破坏性低但影响机器级环境，**必须**在恢复后再继续 P7；若恢复失败，按 `P6-1` 内容手工重建并记录。

**阶段检查点 CP-P6**
- [ ] **CP-P6【构建检查点】**：① `server\mvnw.cmd -v` 输出 3.10.0；② `settings.localRepository` 输出 `D:\maven\repo`（大小写不敏感、允许尾部分隔符差异）；③ `server\mvnw.cmd -f server\pom.xml -DskipTests compile` → BUILD SUCCESS；④ `D:\maven\repo` 中出现/命中本项目依赖坐标；⑤ 在任意 cwd 追加 `-Dmaven.repo.local=D:\maven\repo` 复测一致；⑥ 回滚演练完成且文件已恢复（sha256 一致）；⑦ 8080/5173 未被重启（PID 与 P6-0 记录一致）。

---

## P7 瓦片包正本化与测试解耦（AC-8 / V12~V15 / AC-11.7 / V9）

**阶段目标**：让"默认加载 `data/maps/china.pmtiles`"成为配置、脚本、探针、测试四处唯一的取值；在 **sha256 一致** 的前提下删除 `server/data/maps` 副本；并用 surefire 把测试与 cwd/65MB 包解耦。

- [ ] **P7-1 【必改｜复杂度 XS】删除 `application-dev.yml` 的 `app.map` 覆盖键**
  - **目标**：移除 `app.map.pack-dir: "${MAP_PACK_DIR:./server/data/maps}"`（含其注释），保留 `logging` 与 `app.demo.seed`；dev 继承 `application.yml` 的 `${MAP_PACK_DIR:${APP_DATA_DIR:./data}/maps}`；**不得**修改 `application.yml` 的表达式，**不得**改 `application-desktop.yml`。
  - **涉及文件**：`D:\coderarts\web-photos\server\src\main\resources\application-dev.yml`
  - **验收标准**：AC-8.1、AC-8.4、AC-8.6（不动 prod 语义）
  - **验证方法**：V13-①②（启动日志 `<repo>\data\maps`）；V15（无 dev 覆盖残留）
  - **备注**：v1 的 P0-3 方向被**反转**——不再是"覆盖到 server/data/maps"，而是"删除覆盖、继承全局"。

- [ ] **P7-2 【必改｜复杂度 S】`map-pack-probe.ps1` 新增唯一解析函数 `Resolve-MapPackDir`**
  - **目标**：优先级 `MAP_PACK_DIR` > `APP_DATA_DIR/maps` > `data/maps`；相对路径统一以 `$Root`（仓库根）为基准并归一为绝对路径；`Get-MapPackSummary` 内部改为调用该函数，不保留第二套默认值。
  - **涉及文件**：`D:\coderarts\web-photos\scripts\lib\map-pack-probe.ps1`
  - **验收标准**：AC-8.4、AC-8.5、AC-8.8
  - **验证方法**：V13（探针输出与日志一致）；V15（脚本默认值一致）
  - **备注**：该函数是 P7-3/P7-4 与 `run-dev.ps1`/`dev-desktop.ps1` 的**唯一**目录来源；禁止在其它脚本内再写第三套优先级。

- [ ] **P7-3 【必改｜复杂度 S】`fetch-china-pmtiles.ps1/.sh` 默认值与比对基准改为 `data/maps`（成对提交）**
  - **目标**：`Out`/`OUT` 默认 `data/maps/china.pmtiles`；末尾"运行期读取路径"改用与探针同源的优先级（ps1 调 `Resolve-MapPackDir`，sh 用 `${MAP_PACK_DIR:-${APP_DATA_DIR:-./data}/maps}`）；注释同步；**不得**改动下载/构建逻辑与参数名。
  - **涉及文件**：`scripts\fetch-china-pmtiles.ps1`、`scripts\fetch-china-pmtiles.sh`
  - **验收标准**：AC-8.4（"脚本打印的运行期路径"与启动日志绝对路径完全一致）
  - **验证方法**：V13；V15（成对一致性）
  - **备注**：两侧必须同一次提交；只改一侧会被 V15 当场发现。

- [ ] **P7-4 【必改｜复杂度 S】`install-map-pack.ps1/.sh` 默认值与比对基准改为 `data/maps`（成对提交）**
  - **目标**：`PackDir`/`PACK_DIR` 默认 `data/maps`；结束一致性告警改用共享优先级；**不动** magic 校验、sha256 校验、manifest 写入逻辑。
  - **涉及文件**：`scripts\install-map-pack.ps1`、`scripts\install-map-pack.sh`
  - **验收标准**：AC-8.4、AC-8.8
  - **验证方法**：V15
  - **备注**：`.sh` 需处理相对路径拼接 `$ROOT` 后的 `realpath` 归一。

- [ ] **P7-5 【必改｜Q8-6 默认 A｜待用户确认｜复杂度 M】新增 `prune-duplicate-map-packs.ps1`（默认 dry-run）**
  - **目标**：枚举 `-Primary`（默认 `data/maps`）与 `-Duplicate`（默认 `server/data/maps`）的 `*.pmtiles` 并按文件名配对；**仅对同名同大小文件**计算 SHA256；输出 `pair=<name> size=<n> sha256=<hex> identical=<bool> action=<keep|delete|skip>`；无 `-Apply` 时**零写操作**；哈希不一致 `exit 1` 且拒绝删除；主副本缺失时 `action=keep-duplicate`（提示先迁移）。
  - **涉及文件**：`D:\coderarts\web-photos\scripts\prune-duplicate-map-packs.ps1`（新增）
  - **验收标准**：AC-8.3
  - **验证方法**：V12-②（dry-run 输出 `identical=true action=delete(dry-run)`）
  - **备注**：Q8-6 默认 A；若用户选 B（手工 `Remove-Item`），本任务取消，P7-6 改为手工删除并记录命令。

- [ ] **P7-6 【必改｜Q8-1 默认 A｜待用户确认｜复杂度 M】执行唯一化迁移（哈希核对 → dry-run → 用户确认后删除）**
  - **目标**：①重算两侧 sha256 并确认均为 `4418db7f16704e69a56dea61c7fe550ef97ff800507683117084c261cb9f6827`；②执行 P7-5 dry-run 并留存输出；③**用户显式确认后**再 `-Apply` 删除 `server/data/maps/china.pmtiles`；④复核主副本哈希不变、`server/data/maps` 下 `*.pmtiles` 计数为 0。
  - **涉及文件**：`D:\coderarts\web-photos\data\maps\china.pmtiles`（保留）、`D:\coderarts\web-photos\server\data\maps\china.pmtiles`（删除）
  - **验收标准**：AC-8.3
  - **验证方法**：V12-①②③④
  - **备注**：**AC-8.3 判据只到"`server/data/maps` 下无 `*.pmtiles`"，不要求目录不存在**——`MapPackService.dir()` 的 `createDirectories` 会重建空目录，这是既有行为，不是回归。65 MB 删除不可逆，删除前必须留有哈希文本证据。

- [ ] **P7-7 【必改｜Q8-2 默认 A｜待用户确认｜复杂度 S】`server/pom.xml` 增加 surefire 测试包目录固定**
  - **目标**：在 `build/plugins` 增加 `maven-surefire-plugin` 配置，`systemPropertyVariables` 设 `app.map.pack-dir=${project.build.directory}/test-maps`，使测试不读仓库真实包、不因 cwd 变化而漂移；不改变任何测试用例、不新增依赖。
  - **涉及文件**：`D:\coderarts\web-photos\server\pom.xml`
  - **验收标准**：AC-11.7（后端测试通过且不依赖 cwd）
  - **验证方法**：V9（`mvnw test` 全绿、用例数不减少）；V12（测试后 `server/data/maps` 不再被重建出包）
  - **备注**：Q8-2 默认 A；若用户选 B（不改 pom），则必须在 P7-8 与 `verification-v2.md` 登记"测试依赖 cwd"事实，且 AC-8.3 口径不变。

- [ ] **P7-8 【必改｜复杂度 S】`cwd=server` 风险正面验证（顺序受 P7-7 约束）**
  - **目标**：分别执行 ①仓库根 `server\mvnw.cmd -f server\pom.xml test`；②`cd server && .\mvnw.cmd test`；确认 surefire 已把包目录钉在 `server/target/test-maps`，两种 cwd 下都不读 65 MB 包、不触发 `packs=1` 的哈希计算；若 `server/data/maps` 仍被 `dir()` 重建为空目录，按 AC-8.3 口径判定为**预期**并记录。
  - **涉及文件**：`server\pom.xml`（只读验证）、`server\target\test-maps`（构建产物）
  - **验收标准**：AC-8.3（口径）、AC-11.7
  - **验证方法**：V9；V12-③
  - **备注**：**必须先完成 P7-7 再执行本任务**；否则 cwd=server 的测试会把刚删掉的 `server/data/maps` 重建为空目录，污染 AC-8.3 证据。

- [ ] **P7-9 【建议｜复杂度 M】prod / desktop / 单 jar 三形态回归（不另起 8080 实例）**
  - **目标**：①`run-prod.ps1 -DataDir <临时目录>` 验证扫描 `<临时目录>/maps`（不是 `<cwd>/data/maps`）；②desktop profile 空目录启动不崩溃、`packs=0` + 1 条 WARN；③仓库根 `java -jar` 命中 `<repo>/data/maps`；④其它 cwd `java -jar` 未命中不报错，`MAP_PACK_DIR` 可纠正。全部使用**非 8080 端口**或短时进程后立即停止，避免与现有服务冲突。
  - **涉及文件**：`scripts\run-prod.ps1`、`server/target/cloudalbum-server-0.1.0.jar`、`application-prod.yml`/`application-desktop.yml`（只读）
  - **验收标准**：AC-8.6、AC-8.7
  - **验证方法**：V14-①②③④
  - **备注**：若必须占用 8080，按 §0.3 四步执行并恢复；建议优先用 `--server.port=8081` 等临时端口。

- [ ] **P7-10 【建议｜复杂度 S】`server/data/maps` 残留清查（只出清单，不改文档）**
  - **目标**：对 `*.ps1`/`*.sh`/`*.yml`/`*.vue`/`*.md` 扫描 `server/data/maps`，逐条标注"必改 / 说明性引用（需标注基准）/ 历史报告（保留）"，作为 P10-5 的输入；本任务**不改**任何文件。
  - **涉及文件**：全仓（只读扫描），输出清单写入 `verification-v2.md` 草稿或任务附录
  - **验收标准**：AC-8.8、AC-11.6（前置）
  - **验证方法**：V15

**阶段检查点 CP-P7**
- [ ] **CP-P7【构建+测试+接口检查点】**：① `scripts\run-dev.ps1` 启动后日志为 `map.pack-dir=D:\coderarts\web-photos\data\maps exists=true packs=1`；② 探针输出 `…\data\maps（识别 1 个）`，与日志绝对路径完全一致；③ 登录态 `GET /api/v1/map/packs` 返回 `china`、`tileType=1`、`minZoom=0`、`maxZoom=8`、`installed=true`；④ `server/data/maps` 下 `*.pmtiles` 计数为 0，主副本 sha256 仍为 `4418db7f…f6827`；⑤ `server\mvnw.cmd -f server\pom.xml test` 全绿且用例数 ≥52；⑥ `cd server && mvnw test` 不再读取真实包；⑦ 8080/5173 若被重启，已按 §0.3 恢复并记录（PID + 时间窗）。

---

## P8 `fetch-map-glyphs` 脚本（AC-9 / V16~V17）

**阶段目标**：新增双脚本（`.ps1` / `.sh`）幂等补齐字形分片，并用"锚点哈希 + 三重校验 + `.part` 原子替换"杜绝"200 HTML 存成 `.pbf`"的假成功；同步升级发布门禁的字体断言。

- [ ] **P8-1 【必改｜复杂度 L】新增 `fetch-map-glyphs.ps1`（主实现）**
  - **目标**：
    1. 参数：`-Out`（默认 `web/public/fonts/Noto Sans Regular`）、`-BaseUrl`（默认 spec-v2 E10 已验证地址）、`-Ranges`、`-All`、`-Force`、`-DryRun`、`-FromJar`、`-FromDir`、`-TimeoutSec`（默认 30）；
    2. 默认集合**固定 11 个**（基线 8：`0-255`、`256-511`、`512-767`、`768-1023`、`1024-1279`、`1280-1535`、`8192-8447`、`8448-8703`；缺口 3：`1536-1791`、`6144-6399`、`7680-7935`），`-Ranges` 与其取并集；
    3. 已有文件判定"合法"才跳过：命名 `^\d+-\d+\.pbf$`、`start % 256 == 0`、`end == min(start+255,65535)`、长度 ≥1024、首字节 ∈ `{0x0A,0x1A}`；
    4. **锚点校验**：当本次要写入 `0-255.pbf`（含 `-Force` 重下）时，其 sha256 必须等于 `62c6d49b15fa836eb6aa45e259c7ca6762f44b011b09e47776efbe4a6db1b397`，不匹配立即 `exit 3` 且不落盘任何分片；
    5. 三重校验：HTTP 200 + Content-Type 不含 `text/html` + 长度/首字节合法；任一失败计入 `failed` 并删除临时文件；
    6. 原子写：`.<range>.pbf.<pid>.part` → 校验通过后 `Move-Item -Force` 替换；失败/中断（`finally`/`trap`）清理全部 `.part`；
    7. 输出固定字段：`target/planned/added/skipped/failed/bytes/source/failedRanges`；退出码 0 全成功 / 1 有失败 / 2 参数错误 / 3 锚点失败。
  - **涉及文件**：`D:\coderarts\web-photos\scripts\fetch-map-glyphs.ps1`（新增）
  - **验收标准**：AC-9.1、AC-9.2、AC-9.3、AC-9.4、AC-9.5、AC-9.6、AC-9.7
  - **验证方法**：V16-①②③④；V17-①
  - **备注**：禁止硬编码任何**未验证** URL；默认地址的唯一依据是 spec-v2 E10 + 本次锚点复核；`-Force` 只影响"是否跳过"，**不豁免**三重校验。

- [ ] **P8-2 【必改｜复杂度 L】新增 `fetch-map-glyphs.sh`（与 ps1 同构）**
  - **目标**：用 `curl` 实现与 P8-1 **逐字一致**的默认集合顺序、校验阈值（1024 / `0x0A,0x1A` / 非 `0x3C`）、锚点哈希常量、输出字段、退出码、临时文件命名模式；支持 `OUT`/`BASE_URL`/`RANGES`/`ALL`/`FORCE`/`DRY_RUN`/`FROM_JAR`/`FROM_DIR`/`TIMEOUT_SEC` 环境变量。
  - **涉及文件**：`D:\coderarts\web-photos\scripts\fetch-map-glyphs.sh`（新增）
  - **验收标准**：AC-9.7（同清单/同规则/同字段/同退出码）
  - **验证方法**：V16-⑤（两脚本各跑一次比对）
  - **备注**：Windows 下通过 git-bash 执行；文件行尾 LF；`chmod +x`（如仓库记录可执行位）。

- [ ] **P8-3 【必改｜复杂度 M】`check-release-artifact.ps1` 字体断言升级为"至少 1 个合法分片"**
  - **目标**：遍历 `BOOT-INF/classes/static/fonts/*/*.pbf`，逐个判定 `Length ≥ 1024` 且首字节 ≠ `0x3C`；合法数为 0 时计入缺失清单并 `exit 1`；输出 `字体分片 N 个（合法 M 个）`；保持 `0/1/2` 退出码语义不变。
  - **涉及文件**：`D:\coderarts\web-photos\scripts\check-release-artifact.ps1`
  - **验收标准**：AC-9.8
  - **验证方法**：V17-②（坏 jar 必须 `exit 1`）；V5（正常 jar `exit 0`）
  - **备注**：判定口径必须与 P8-1/P8-2 共享（命名 + 长度 + 首字节），避免"脚本合法、门禁不合法"的双口径。

- [ ] **P8-4 【必改｜复杂度 M】离线兜底来源 `-FromJar` / `-FromDir`**
  - **目标**：`-FromJar` 从已构建单 jar 的 `BOOT-INF/classes/static/fonts/Noto Sans Regular/*.pbf` 提取缺失分片；`-FromDir` 从本地目录复制；两者均走与上游相同的**三重校验**，失败不落盘；输出 `source=upstream|jar|dir`。
  - **涉及文件**：`scripts\fetch-map-glyphs.ps1`、`scripts\fetch-map-glyphs.sh`
  - **验收标准**：AC-9.2、AC-9.7
  - **验证方法**：V16-⑤；V17-①（负向时改用兜底来源仍须校验）
  - **备注**：与 P8-1/P8-2 同文件，建议在首次提交中一次写完，避免二次改同一区域。

- [ ] **P8-5 【必改｜复杂度 S】执行默认集合补齐并核对缺口**
  - **目标**：先 `-DryRun` 记录 `planned` 与目标绝对路径，再实跑；确认目录新增 `1536-1791`、`6144-6399`、`7680-7935`，总增量 ≈0.33 MB（≤2 MB），所有分片首字节 ∈ `{0x0A,0x1A}`。
  - **涉及文件**：`D:\coderarts\web-photos\web\public\fonts\Noto Sans Regular\*.pbf`
  - **验收标准**：AC-9.1、AC-9.5
  - **验证方法**：V16-①
  - **备注**：默认集合在干净克隆下会下载 11 个；本机已有 8 个合法分片，故实际只下载 3 个缺口。

- [ ] **P8-6 【必改｜复杂度 S】幂等复跑与双脚本输出比对**
  - **目标**：立即二次执行：`added=0`、`skipped` = 原合法数 + 首次 added、`bytes=0`；对 `.ps1` 与 `.sh` 各跑一次，逐字段比对 `target/planned/added/skipped/failed/bytes/source` 与退出码。
  - **涉及文件**：`scripts\fetch-map-glyphs.ps1`、`scripts\fetch-map-glyphs.sh`、字体目录（只读校验）
  - **验收标准**：AC-9.3、AC-9.7
  - **验证方法**：V16-②⑤
  - **备注**：幂等判据不读全文件、不重算哈希（仅长度 + 首字节），8 分片校验应 ≤ 数毫秒。

- [ ] **P8-7 【必改｜复杂度 M】两项负向用例（防假成功）**
  - **目标**：①`-BaseUrl http://localhost:5173/fonts/Noto%20Sans%20Regular` + 输出到**临时目录** → `failed>0`、无新 `.pbf`、`exit 1`，错误信息含"疑似 fallback"；②手工构造"HTML 伪装 `.pbf`"的坏 jar（仅用于验证，放证据目录）→ `check-release-artifact.ps1` `exit 1` 且提示无合法分片；验证后删除临时字体目录，坏 jar 保留作证据。
  - **涉及文件**：`scripts\fetch-map-glyphs.ps1`/`.sh`（只执行）、`screenshots\map-labels\negative-html-glyph.jar`（新增证据）、临时输出目录（用后删除）
  - **验收标准**：AC-9.4、AC-9.8
  - **验证方法**：V17-①②
  - **备注**：**禁止**把负向用例输出写到正式字体目录；坏 jar 体积应保持很小（仅一个 HTML 伪装的 entry）。

- [ ] **P8-8 【建议｜Q8-5 默认 A｜待用户确认｜复杂度 XS】`-All` 只验证提示，不实际全量下载**
  - **目标**：`-All -DryRun` 打印 `planned=256` 与"预估 20~30 MB"提示；不执行 256 分片真实下载；在 `verification-v2.md` 记录该决策。
  - **涉及文件**：`scripts\fetch-map-glyphs.ps1`/`.sh`（只执行）
  - **验收标准**：AC-9.6
  - **验证方法**：V16-④
  - **备注**：Q8-5 默认 A；若用户选 B（完整执行），需追加一次真实全量与体积记录，时间/流量成本另计。

- [ ] **P8-9 【可选｜Q8-4 默认 A 优先 B 兜底｜待用户确认｜复杂度 XS】上游失效时的处置预案**
  - **目标**：若 P8-5 实施时上游 403/404 或锚点不匹配，**先**按 E10 地址 + 锚点校验尝试，**再**改走 `-FromJar`/`-FromDir`，**最后**由用户提供新镜像 URL；脚本内不新增未验证默认值。
  - **涉及文件**：`scripts\fetch-map-glyphs.ps1`/`.sh`（仅参数与文档注释）、`verification-v2.md`（记录）
  - **验收标准**：AC-9.2
  - **验证方法**：V16-①；V17-①
  - **备注**：该项不是"新增功能"，而是**不得越界**的约束；若需要新镜像，必须由用户给出并记录验证哈希。

- [ ] **P8-10 【建议｜Q8-7 默认 A｜待用户确认｜复杂度 S】字形分片入库（11 个）**
  - **目标**：确认 `.gitignore` 未忽略 `web/public/fonts/**`，将 8 个原分片 + 3 个补齐分片 `git add`（不 commit，除非用户另行要求）；在验证文档记录总体积（≈1.07 MB）。
  - **涉及文件**：`D:\coderarts\web-photos\web\public\fonts\Noto Sans Regular\*.pbf`、`.gitignore`（只读核对）
  - **验收标准**：AC-9.1（干净克隆可复现）
  - **验证方法**：V16-①；`git status` 清单核对
  - **备注**：Q8-7 默认 A；若用户选 B（不入库、只靠脚本），本任务取消，并在 AC-9.1 验收中注明"干净克隆需先联网执行脚本"。

**阶段检查点 CP-P8**
- [ ] **CP-P8【脚本+构建+页面检查点】**：① 字体目录存在 `0-255`、`1536-1791`、`6144-6399`、`7680-7935` 且首字节均 ≠ `<`（十六进制非 `0x3C`）；② 二次执行 `added=0`、`bytes=0`；③ 负向用例 `exit 1` 且正式目录无新增脏文件；④ `npm --prefix web run build` 成功后 `web\dist\fonts\Noto Sans Regular\` 含新分片；⑤ `build-single-jar.ps1` 的门禁对正常 jar `exit 0`、对坏 jar `exit 1`；⑥ 8080/5173 未被重启（或已按 §0.3 恢复）。

---

## P9 V7 自动化验证（接口 404 场景）（AC-10 / V18）

**阶段目标**：用 Node 26 内置 `fetch` + `WebSocket` 驱动无头 Edge 的 CDP，**仅**对 `/api/v1/map/packs` 注入 404，断言"1 条警告条 / 0 toast / canvas 存在 / 与 V6 可区分"，且不污染现有服务与仓库配置。

- [ ] **P9-1 【必改｜Q8-3 默认 A｜待用户确认｜复杂度 L】新增 `scripts/verify/v7-api-404.mjs`**
  - **目标**：
    1. **零新增依赖**：只用 Node 内置 `fetch`/`WebSocket`；不加入 `web/package.json`；
    2. 浏览器探测顺序 Edge → Chrome → `$env:V7_BROWSER`；临时 `user-data-dir` 于 `%TEMP%\v7-<guid>`；调试端口默认 9333，占用则用 `0` 并回读 `/json/version`；
    3. 前置探活 `:5173`（`/`）与 `:8080`（`/actuator/health`）；后端必须处于"有包"正常态；
    4. 凭据 `V7_USER`/`V7_PASSWORD` **必填**，缺失 `exit 3`；登录用页面上下文 `fetch('/api/v1/auth/login')`，refresh cookie 由浏览器写入，access token 仅存内存；
    5. `Fetch.enable` 的 `urlPattern` 仅 `*/api/v1/map/packs*`；事件处理内用精确白名单（pathname 为 `/api/v1/map/packs`，可带 query），**显式排除** `*.pmtiles`、`/clusters`、`/assets`；命中回 404 JSON（`code:'CA-COM-404'`），其余 `continueRequest`；
    6. 3 轮 `Page.reload(ignoreCache=true)`，每轮断言 A1~A7：`.offline-hint` 数 ==1、文案含"地图服务不可用"与"geo 模块"、不含"未检测到瓦片包"、`.el-message` ==0、`.maplibre canvas` 存在且宽高 >0、`intercepted >= 1`、被 fulfill 的 URL 全部匹配列表接口；
    7. 证据：`screenshots\map-labels\03-api-404.png`（覆盖写）+ `screenshots\map-labels\v7-api-404.json`（字段 `scenario/url/apiBase/browser/intercepted/rounds[3]/alertCount/alertTexts/toastCount/canvas/screenshot/exitCode/startedAt/finishedAt`）；
    8. `finally` 中 `Fetch.disable` → `Browser.close` → 删除临时 profile；异常路径同样执行；
    9. 退出码：0 通过 / 1 断言失败 / 2 登录失败 / 3 环境失败；不写 `.env`、不改 yml、不重启 8080/5173。
  - **涉及文件**：`D:\coderarts\web-photos\scripts\verify\v7-api-404.mjs`（新增）
  - **验收标准**：AC-10.1、AC-10.2、AC-10.3、AC-10.4、AC-10.5、AC-10.6、AC-10.7、AC-10.8
  - **验证方法**：V18
  - **备注**：Q8-3 默认 A（强制 env）；若用户选 B（内置 demo 账号），必须在 README 与证据 JSON 中**不落盘**密码，且只允许 dev 环境。

- [ ] **P9-2 【建议｜复杂度 S】新增 `scripts/verify/README.md`**
  - **目标**：写清前置条件（浏览器、端口、后端"有包"态）、凭据 env、探测与端口回退规则、证据位置、与 V6 的区分说明、`V7_HEADFUL=1` 有头复跑方法、环境失败排查表。
  - **涉及文件**：`D:\coderarts\web-photos\scripts\verify\README.md`（新增）
  - **验收标准**：AC-10.1、AC-10.7
  - **验证方法**：V18（按 README 可复跑）

- [ ] **P9-3 【必改｜复杂度 S】执行 V18 并归档证据（零重启）**
  - **目标**：在现有 8080/5173 进程上执行脚本；确认 3 轮断言全过、`intercepted >= 1`、`exitCode=0`；核对截图与 JSON 均已落盘且不含任何凭据。
  - **涉及文件**：`screenshots\map-labels\03-api-404.png`、`screenshots\map-labels\v7-api-404.json`
  - **验收标准**：AC-10.3~AC-10.6、AC-10.8
  - **验证方法**：V18
  - **备注**：执行前后各记录一次 8080/5173 的 PID，证明"未重启"；单次执行应 ≤3 min（DFX 4.1）。

- [ ] **P9-4 【可选｜Q8-9 默认 A｜待用户确认｜复杂度 XS】无头失败时的有头交叉证据**
  - **目标**：仅当 canvas 断言因无头 WebGL 失败时，以 `V7_HEADFUL=1` 复跑一次，证据写 `screenshots\map-labels\03-api-404-headful.png`（**不覆盖** 03 无头证据），并在 JSON 标注模式。
  - **涉及文件**：`scripts\verify\v7-api-404.mjs`、`screenshots\map-labels\03-api-404-headful.png`
  - **验收标准**：AC-10.5
  - **验证方法**：V18（交叉证据）
  - **备注**：Q8-9 默认 A（默认无头、失败才允许有头）；若用户选 B（每次都有头），则脚本默认改有头，耗时上升。

**阶段检查点 CP-P9**
- [ ] **CP-P9【页面+证据检查点】**：① `node scripts/verify/v7-api-404.mjs` 单次 ≤3 min、`exitCode=0`；② 3 轮 `alertCount=1`、文案含"地图服务不可用/geo 模块"、不含"未检测到瓦片包"、`toastCount=0`、`canvas > 0`；③ `intercepted ≥ 1` 且被 fulfill 的 URL 100% 为列表接口；④ `03-api-404.png` 与 `v7-api-404.json` 存在，JSON 无账号/密码/token；⑤ 8080/5173 的 PID 与执行前一致；⑥ `web/package.json` 与 `npm run build` 未被改动。

---

## P10 文档与全量回归（AC-11 / V15 / V19 / V1~V10）

**阶段目标**：把"目录基准 / Maven 生效入口 / 字形合法性"写进文档并全仓收口；按 **AC-3 新口径** 重采 V3（旧证据作废）；重跑 V1~V10；出具 `verification-v2.md`。

- [ ] **P10-1 【必改｜复杂度 M】修订 `doc/16-部署与运维手册.md`**
  - **目标**：①§5.1/§5.2/§5.3 统一为"相对基准 = 进程工作目录；dev = `<repo>/data/maps`；prod = `${APP_DATA_DIR}/maps`；desktop 不变；`MAP_PACK_DIR` 最高优先级"；②补"`cd server && mvnw` 时命中 `<repo>/server/data/maps`（无包）"的说明；③新增 Maven 小节：用户级 settings 路径、为什么 `M2_HOME` 的 settings 对 mvnw 无效、`MAVEN_REPO_LOCAL` 兜底、`.m2` 误覆盖为文件的恢复步骤与"禁止再犯"警示；④补包迁移一行命令（`prune` dry-run → `-Apply`）与恢复路径（`fetch-china-pmtiles`）；⑤补"字形缺失 ⇒ 静默无地名"与"裸 200 `text/html` 是 fallback，不算成功"。
  - **涉及文件**：`D:\coderarts\web-photos\doc\16-部署与运维手册.md`
  - **验收标准**：AC-8.8、AC-11.6
  - **验证方法**：V15

- [ ] **P10-2 【必改｜复杂度 S】修订 `doc/07-技术架构设计.md`**
  - **目标**：§16.4 配置样例注明"dev 不覆盖、继承全局表达式"，样例与 `application.yml` 逐字符对齐；§16.5 降级矩阵补"字形缺失 ⇒ 无地名"与"200 `text/html` 是 SPA fallback"；删除与代码不符的历史字段（若仍存在）。
  - **涉及文件**：`D:\coderarts\web-photos\doc\07-技术架构设计.md`
  - **验收标准**：AC-11.6
  - **验证方法**：V15

- [ ] **P10-3 【建议｜复杂度 S】修订 `doc/09-本地开发环境配置.md`**
  - **目标**：新增"本地仓库 = `D:\maven\repo`、用户级 `settings.xml` 路径、mvnw 不读 `M2_HOME` 的原因、`MAVEN_REPO_LOCAL` 兜底、`.m2` 误覆盖为文件的恢复步骤"；与 P10-1 的 Maven 小节不重复冲突（可互相引用）。
  - **涉及文件**：`D:\coderarts\web-photos\doc\09-本地开发环境配置.md`
  - **验收标准**：AC-7.2
  - **验证方法**：V11-②（文档命令可照抄执行）

- [ ] **P10-4 【可选｜复杂度 XS】`README.md` 追加兜底示例一行**
  - **目标**：构建命令旁追加 `-Dmaven.repo.local=%MAVEN_REPO_LOCAL%` 示例，**不改默认命令**。
  - **涉及文件**：`D:\coderarts\web-photos\README.md`
  - **验收标准**：AC-7.5
  - **验证方法**：V11-④

- [ ] **P10-5 【必改｜复杂度 M】全仓残留清查收口（基于 P7-10 清单）**
  - **目标**：把"开发态默认 = `server/data/maps`"的表述全部改为 `data/maps`；历史报告（`doc/14`、`screenshots/*/REPORT.md`）保留但标注"历史记录，非配置约定"；同一含义不得出现两种写法；产出最终对照表。
  - **涉及文件**：全仓 `*.md`、`*.ps1`、`*.sh`、`*.yml`、`*.vue`（定点修订）
  - **验收标准**：AC-8.8、AC-11.6
  - **验证方法**：V15（`grep -rn "server/data/maps"` 残留清单 + 对照表）

- [ ] **P10-6 【必改｜复杂度 M】V19：AC-3 新口径重采（旧 V3 证据作废）**
  - **目标**：对字体目录内**实际存在**的每个分片，分别经 5173（dev）与 8080（后端）请求：`200` 且 `Content-Type` 非 `text/html` 且首字节非 `0x3C`；额外请求一个**不存在区间**作为对照（dev 返回 `200 text/html`），用该对照证明"200 ≠ 成功"；Console 无 glyph 错误；在 `verification-v2.md` 明确写"`verification.md` 第 22 行 V3 的'全部 200'判据作废，不得沿用"。
  - **涉及文件**：`D:\coderarts\web-photos\web\public\fonts\Noto Sans Regular\*.pbf`（请求对象）、`screenshots\map-labels\`（证据）、`verification-v2.md`
  - **验收标准**：AC-11.3
  - **验证方法**：V19（`curl -D-` 头文本 + Network/Console 截图）
  - **备注**：不另起 prod 实例，直接用现有 8080；前端 5173 与后端 8080 各一轮。

- [ ] **P10-7 【必改｜复杂度 L】V1~V10 重跑（按 design-v2 §2.8.2 口径）**
  - **目标**：
    1. V1 **重采**：启动日志路径判据改为 `<repo>\data\maps`；
    2. V2 重采 `screenshots\map-labels\01-with-pack.png`（确认目录切换后 AutoPack 仍命中，地名可见）；
    3. V3 由 P10-6（V19）替代，标注"旧证据作废"；
    4. V4 沿用 + 复跑一次 Range（`206` / `Content-Range` / `Accept-Ranges`）；
    5. V5 重采（clean 构建 + 新字体分片 + 新门禁）；
    6. V6 重采 `screenshots\map-labels\02-no-pack.png`（**需按 §0.3 四步重启后端**：记录 PID → 仅停 8080 → 以 `MAP_PACK_DIR=<临时空目录>` 启动 → 采集 → 恢复并验证 `packs=1` 与接口 200）；
    7. V7 由 P9-3 的 V18 替代；
    8. V8 重采（文档改动面大）；
    9. V9 重跑：后端 `mvnw test`（≥52，surefire 已解耦）+ 前端 `npm --prefix web run build`；
    10. V10 沿用并记录"未复现即通过，出现 esbuild 崩溃判为环境既有风险"。
  - **涉及文件**：`screenshots\map-labels\01-with-pack.png`、`screenshots\map-labels\02-no-pack.png`、`screenshots\map-labels\` 其余证据、`server\target\cloudalbum-server-0.1.0.jar`（重建）、`verification-v2.md`
  - **验收标准**：AC-11.1、AC-11.2、AC-11.4、AC-11.5、AC-11.7、AC-11.8
  - **验证方法**：V1~V10 + V19
  - **备注**：V6 是**唯一**允许重启后端的任务；恢复未成功前禁止提交验收结论。

- [ ] **P10-8 【必改｜复杂度 M】出具 `verification-v2.md`**
  - **目标**：按"环境基线 → AC-7~AC-11 逐条结论 → V11~V19 → V1~V10 回归（沿用/重采标注）→ 证据索引 → 回滚演练 → 开放问题落地记录"组织；每条结论必须引用具体证据路径或命令输出；AC-11.8 的"前端无 test 脚本，口径 = `npm run build`"必须显式写明。
  - **涉及文件**：`D:\coderarts\web-photos\docs\features\map-place-labels\verification-v2.md`（新增）
  - **验收标准**：AC-11.1~AC-11.8
  - **验证方法**：V11~V19 + V1~V10
  - **备注**：不得复制 `verification.md` 的旧结论；凡未重采的必须注明"沿用 v1 证据"及理由。

- [ ] **P10-9 【建议｜复杂度 XS】回滚演练与已知限制登记**
  - **目标**：①验证三类独立回退（Maven：删 `localRepository` 行 / 设 `MAVEN_REPO_LOCAL`；目录：恢复 dev 覆盖键与脚本默认值；字形与验证：删新增脚本不影响运行期）；②登记延续技术债：`packFile` 的 suffix Range（`bytes=-N`）不修（v1 Q6=A）；③记录 `.m2.broken-20261117` 保留决策（v1 Q7-3=A）。
  - **涉及文件**：`doc\16-部署与运维手册.md`（已知限制小节）、`verification-v2.md`
  - **验收标准**：AC-11.6（边界说明）
  - **验证方法**：V11-⑤；V15

**阶段检查点 CP-P10（最终验收门）**
- [ ] **CP-P10【全量检查点】**：① AC-7.1~7.6、AC-8.1~8.8、AC-9.1~9.8、AC-10.1~10.8、AC-11.1~11.8 逐条有结论且引用证据；② V11~V19 全部有结论；③ V1~V10 有"沿用/重采"标注，V3 明确作废重采；④ 后端 `mvnw test` ≥52 全绿且 surefire 钉 `target/test-maps`；⑤ 前端 `npm --prefix web run build`（含 `vue-tsc --noEmit`）通过；⑥ `server/data/maps` 下 `*.pmtiles` = 0，主副本 sha256 未变；⑦ 8080/5173 已恢复（PID + `/api/v1/map/packs` 200 + 日志 `data\maps packs=1`）；⑧ `git status` 仅含预期新增/修改（新增脚本、字体分片、验证证据、`verification-v2.md`；机器级 `settings.xml` 不在仓库）；⑨ **未执行 `git commit`**（除非用户明确要求）。

---

## 附录 A 任务总览

| 编号 | 标记 | 复杂度 | 主要文件 | AC | V |
| --- | --- | --- | --- | --- | --- |
| P6-0 | 必改（只读） | XS | `.m2`、两处 pmtiles、端口进程 | AC-7.1/8.3 | V11/V12 |
| P6-1 | 必改 | XS | `C:\Users\Administrator\.m2\settings.xml`（新增） | AC-7.2/7.3 | V11-② |
| P6-2 | 必改（Q8-8 待确认） | S | `scripts\lib\maven-env.ps1`（新增） | AC-7.5 | V11-④ |
| P6-3 | 必改 | M | 4 个构建/启动脚本 | AC-7.4/7.5 | V11-③④ |
| P6-4 | 建议（Q8-8 待确认） | S | `scripts\*.sh`（核对） | AC-7.2/7.5 | V11-④ |
| P6-5 | 必改 | S | `settings.xml`（临时改后恢复） | AC-7.6 | V11-⑤ |
| P7-1 | 必改 | XS | `application-dev.yml` | AC-8.1/8.4/8.6 | V13/V15 |
| P7-2 | 必改 | S | `scripts\lib\map-pack-probe.ps1` | AC-8.4/8.5/8.8 | V13/V15 |
| P7-3 | 必改 | S | `fetch-china-pmtiles.ps1/.sh` | AC-8.4 | V13/V15 |
| P7-4 | 必改 | S | `install-map-pack.ps1/.sh` | AC-8.4/8.8 | V15 |
| P7-5 | 必改（Q8-6 待确认） | M | `prune-duplicate-map-packs.ps1`（新增） | AC-8.3 | V12-② |
| P7-6 | 必改（Q8-1 待确认） | M | 两处 `china.pmtiles` | AC-8.3 | V12-①~④ |
| P7-7 | 必改（Q8-2 待确认） | S | `server\pom.xml` | AC-11.7 | V9 |
| P7-8 | 必改 | S | `server\pom.xml`/`target\test-maps`（验证） | AC-8.3/11.7 | V9/V12 |
| P7-9 | 建议 | M | `run-prod.ps1`、jar、prod/desktop yml | AC-8.6/8.7 | V14 |
| P7-10 | 建议 | S | 全仓（只读扫描） | AC-8.8/11.6 | V15 |
| P8-1 | 必改 | L | `fetch-map-glyphs.ps1`（新增） | AC-9.1~9.7 | V16/V17 |
| P8-2 | 必改 | L | `fetch-map-glyphs.sh`（新增） | AC-9.7 | V16-⑤ |
| P8-3 | 必改 | M | `check-release-artifact.ps1` | AC-9.8 | V17-②/V5 |
| P8-4 | 必改 | M | 两个 glyph 脚本（兜底来源） | AC-9.2/9.7 | V16/V17 |
| P8-5 | 必改 | S | `web\public\fonts\Noto Sans Regular\*.pbf` | AC-9.1/9.5 | V16-① |
| P8-6 | 必改 | S | 两个 glyph 脚本（执行比对） | AC-9.3/9.7 | V16-②⑤ |
| P8-7 | 必改 | M | 两个 glyph 脚本、坏 jar 证据 | AC-9.4/9.8 | V17-①② |
| P8-8 | 建议（Q8-5 待确认） | XS | 两个 glyph 脚本（`-All` 提示） | AC-9.6 | V16-④ |
| P8-9 | 可选（Q8-4 待确认） | XS | 两个 glyph 脚本（预案） | AC-9.2 | V16/V17 |
| P8-10 | 建议（Q8-7 待确认） | S | `web\public\fonts\**`（入库） | AC-9.1 | V16-① |
| P9-1 | 必改（Q8-3 待确认） | L | `scripts\verify\v7-api-404.mjs`（新增） | AC-10.1~10.8 | V18 |
| P9-2 | 建议 | S | `scripts\verify\README.md`（新增） | AC-10.1/10.7 | V18 |
| P9-3 | 必改 | S | `screenshots\map-labels\03-*`、`v7-api-404.json` | AC-10.3~10.6 | V18 |
| P9-4 | 可选（Q8-9 待确认） | XS | `03-api-404-headful.png` | AC-10.5 | V18 |
| P10-1 | 必改 | M | `doc\16-部署与运维手册.md` | AC-8.8/11.6 | V15 |
| P10-2 | 必改 | S | `doc\07-技术架构设计.md` | AC-11.6 | V15 |
| P10-3 | 建议 | S | `doc\09-本地开发环境配置.md` | AC-7.2 | V11-② |
| P10-4 | 可选 | XS | `README.md` | AC-7.5 | V11-④ |
| P10-5 | 必改 | M | 全仓文档/脚本（收口） | AC-8.8/11.6 | V15 |
| P10-6 | 必改 | M | 字体分片请求、证据、`verification-v2.md` | AC-11.3 | V19 |
| P10-7 | 必改 | L | 证据目录、jar、`verification-v2.md` | AC-11.1~11.7 | V1~V10 |
| P10-8 | 必改 | M | `docs\features\map-place-labels\verification-v2.md`（新增） | AC-11.1~11.8 | V11~V19 |
| P10-9 | 建议 | XS | `doc\16`、`verification-v2.md` | AC-11.6 | V11-⑤/V15 |

**统计**：5 个阶段 / **39 个子任务**（必改 28、建议 8、可选 3；其中标注"待用户确认" 9 项）/ **5 个阶段检查点**。合计约 **9.5 人日**（含验证，不含用户决策等待）。

## 附录 B 待用户确认事项（Q8-1~Q8-9，均按默认值规划）

| 编号 | 问题 | 默认建议（本清单已按此规划） | 备选路径（若用户改选） | 影响任务 |
| --- | --- | --- | --- | --- |
| Q8-1 | 是否删除 `server/data/maps/china.pmtiles` | **A**：先 dry-run，哈希一致后 `-Apply` | B：保留但不再读取 → P7-6 只做哈希与单源证据，不删除 | P7-5、P7-6、CP-P7 |
| Q8-2 | 测试与仓库数据解耦方式 | **A**：surefire 固定 `target/test-maps` | B：不改 pom → 必须在 P7-8 与验证文档登记"测试依赖 cwd" | P7-7、P7-8、P10-8 |
| Q8-3 | V7 登录凭据来源 | **A**：强制 `V7_USER`/`V7_PASSWORD`，缺失即 `exit 3` | B：内置 dev demo 账号（仍不得落盘密码） | P9-1、P9-2、P9-3 |
| Q8-4 | 字形上游实施时已失效 | **A**：先按 E10 地址 + 锚点校验；失效走 `-FromJar`/`-FromDir`；**B 兜底**：用户提供新镜像并记录哈希 | B：直接等用户给镜像 → P8-5 阻塞 | P8-1、P8-5、P8-9 |
| Q8-5 | `-All` 是否真的执行一次 | **A**：只验证 `planned=256` 与体积提示，不实际全量下载 | B：完整执行并记录体积/耗时 | P8-8、V16-④ |
| Q8-6 | 是否新增 `prune-duplicate-map-packs.ps1` | **A**：新增（默认 dry-run，可归档证据） | B：手工 `Remove-Item` + 文档一行命令 → P7-5 取消 | P7-5、P7-6、P10-1 |
| Q8-7 | `web/public/fonts` 是否本版入库 | **A**：入库（8 原有 + 3 补齐，≈1.07 MB） | B：不入库、只靠脚本 → P8-10 取消，AC-9.1 需注明联网前置 | P8-10、P10-8 |
| Q8-8 | Maven 兜底默认值是否写死 `D:\maven\repo` | **A**：Windows 脚本默认 D 盘；`.sh` 只读 `MAVEN_REPO_LOCAL` | B：两侧都不写死、只读 env → P6-2 缺失时不追加参数 | P6-2、P6-3、P6-4 |
| Q8-9 | V7 是否同时归档"有头模式"交叉证据 | **A**：默认无头，失败时允许 `V7_HEADFUL=1` 复跑 | B：每次都有头（耗时上升） | P9-1、P9-4 |

> 以上 9 项在用户书面确认前，按 §0.2 只执行到只读/dry-run；**不得**把默认值当作已确认事实写入验收结论。

## 附录 C 与 `tasks.md`（v1）的差异

| # | 维度 | v1 | v2 | 原因 |
| --- | --- | --- | --- | --- |
| 1 | 阶段 | P0~P5（配置/门禁/字体/探针/前端/文档） | **新增 P6（Maven）、P9（V7 自动化）**；P7/P8/P10 为 v1 对应阶段的纠偏与收敛 | spec-v2 新增 AC-7、AC-10 |
| 2 | 重复副本方向 | P0-1 默认删除 `data/maps/china.pmtiles`，保留 `server/data/maps` | **反转**：保留 `data/maps` 为唯一源，删除 `server/data/maps` 副本 | AC-8.1/8.3 要求 dev 默认 `data/maps` |
| 3 | dev 配置 | P0-3 新增覆盖 `server/data/maps` | **删除该覆盖键**，继承全局表达式 | 消除"同一语义两种取值" |
| 4 | 字形脚本 | P2-2 "可选"，URL 未验证，仅打印统计 | **必改**：双脚本、11 个默认区间、锚点哈希、三重校验、`.part` 原子写、离线兜底、退出码 0/1/2/3 | AC-9 全量 |
| 5 | AC-3 判据 | "请求全部 200"（V3 已判通过） | **旧证据作废**：改判 `200 且非 text/html 且首字节非 0x3C` | spec-v2 E9 证明 SPA fallback 假通过 |
| 6 | V7 | "未执行，需旧 jar" | **CDP 自动化**（仅拦列表接口），产出 `03-api-404.png` + JSON | AC-10 |
| 7 | 测试解耦 | 无 | 新增 surefire `target/test-maps` + `cwd=server` 验证 | design-v2 §2.5.2 风险 |
| 8 | 删除工具 | 手工 `Remove-Item` | 新增 `prune-duplicate-map-packs.ps1`（默认 dry-run） | DFX 4.3 "破坏性动作可预演" |
| 9 | 服务保护 | 未约定 | 新增 §0.3 四步重启与恢复硬约束 | 保护运行中的 8080/5173 |
| 10 | 文档 | doc/16、doc/07 | 增加 **doc/09 Maven 小节**；doc/16 增 Maven/恢复/迁移/fallback 说明 | AC-7.2 需写明生效入口原因 |

> v1 已交付且不冲突的项（`MapPackStartupReporter`、三态提示、`geo.ts silent`、`check-release-artifact` 的 geo/静态断言、`build-*` 的 clean 构建）**不重复**；本清单只在其上叠加。

## 附录 D 本清单明确不做（防范围膨胀）

1. 不修改 `MapPackService` / `GeoController` / 地图渲染逻辑的契约与行为（仅 P7 配置与测试配置）。
2. 不新增后端 HTTP 接口、不改 `/api/v1/map/*` 的 URL/字段/状态码。
3. 不让 65 MB 包进 git / `web/dist` / 单 jar（沿用 v1 Q4=A）。
4. 不修 `packFile` 的 suffix Range（`bytes=-N`），仅登记为技术债（v1 Q6=A）。
5. 不引入 Playwright/Puppeteer，不新增 `web/package.json` 依赖，不补前端 `test` 脚本（v1 Q7-8=A）。
6. 不改 `application-desktop.yml` 与 `application-prod.yml` 的表达式。
7. 不改 `cache-dir`/`upload-dir`/`backup-dir`/日志/H2 的相对基准。
8. 不删除 `C:\Users\Administrator\.m2.broken-20261117`（v1 Q7-3=A）。