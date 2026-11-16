# 页面样式回归（操作列 / 主题色）

- 时间：2026-11-16T07:39:52.541Z
- 通过：14/14
- 操作列样本：37

| 用例 | 结果 | 详情 |
| --- | --- | --- |
| 01-libraries 操作列单行且不溢出 | PASS | `{"cells":2,"bad":[],"primary":"rgb(79, 70, 229)","headerBg":"rgb(248, 250, 252)"}` |
| 02-users 操作列单行且不溢出 | PASS | `{"cells":5,"bad":[],"primary":"rgb(79, 70, 229)","headerBg":"rgb(248, 250, 252)"}` |
| 03-devices 操作列单行且不溢出 | PASS | `{"cells":1,"bad":[],"primary":"rgb(79, 70, 229)","headerBg":"rgb(248, 250, 252)"}` |
| 04-security 操作列单行且不溢出 | PASS | `{"cells":9,"bad":[],"primary":"rgb(79, 70, 229)","headerBg":"rgb(248, 250, 252)"}` |
| 05-desktop 操作列单行且不溢出 | PASS | `{"cells":0,"bad":[],"primary":"rgb(79, 70, 229)","headerBg":null}` |
| 06-system 操作列单行且不溢出 | PASS | `{"cells":4,"bad":[],"primary":"rgb(79, 70, 229)","headerBg":"rgb(248, 250, 252)"}` |
| 07-shares 操作列单行且不溢出 | PASS | `{"cells":0,"bad":[],"primary":"rgb(79, 70, 229)","headerBg":null}` |
| 08-tasks 操作列单行且不溢出 | PASS | `{"cells":4,"bad":[],"primary":"rgb(79, 70, 229)","headerBg":"rgb(248, 250, 252)"}` |
| users-tab-家庭组 操作列单行且不溢出 | PASS | `{"cells":6,"bad":[]}` |
| users-tab-资源 ACL 操作列单行且不溢出 | PASS | `{"cells":6,"bad":[]}` |
| 主按钮配色为品牌色 #4f46e5 | PASS | `{"note":"逐页记录于上一行 primary 字段"}` |
| 操作列样本数 | PASS | `{"checkedCells":37}` |
| 全程无控制台异常 | PASS | `[]` |
| 全程无 HTTP>=400 | PASS | `[]` |
