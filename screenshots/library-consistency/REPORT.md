# 媒体库状态与挂载目录回归

- 时间：2026-11-16T07:18:56.937Z
- 通过：8/8

| 用例 | 结果 | 详情 |
| --- | --- | --- |
| 媒体库表格展示“挂载目录”列 | PASS | `{"headers":["名称","资产 / 容量","挂载目录","扫描状态","最近扫描","时区","操作"]}` |
| 挂载目录回显后端 rootPath | PASS | `{"sample":["名称","\t","资产 / 容量","\t","挂载目录","\t","扫描状态","\t"]}` |
| 编辑对话框回显挂载目录 | PASS | `{"dialog":"编辑媒体库 名称 挂载目录 local 演示图库 · ./data/sample-photos mock 模拟网盘 · / 描述 时区 包含规则 排除规则 包含/排除规则与挂载校验由后端执行；前端按契约提交。 取消 保存"}` |
| 扫描触发后库状态进入扫描流程 | PASS | `{"tags":["local","mock","IDLE"]}` |
| 前端轮询自动同步为 IDLE | PASS | `{"state":"local,mock,IDLE","seconds":1}` |
| 库状态与最新扫描任务一致 | PASS | `{"scanState":"IDLE","task":"#2 SUCCEEDED","backend":["local:./data/sample-photos","mock:/"]}` |
| 全程无控制台异常 | PASS | `[]` |
| 全程无 HTTP>=400 | PASS | `[]` |
