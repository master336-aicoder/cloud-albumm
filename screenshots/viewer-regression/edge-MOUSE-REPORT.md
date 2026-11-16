# 查看器真实鼠标回归（edge）

- 时间：2026-11-16T07:03:30.168Z
- UA：Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) HeadlessChrome/157.0.0.0 Safari/537.36 Edg/157.0.0.0
- 通过：10/10

| 用例 | 结果 | 详情 |
| --- | --- | --- |
| 浏览器环境 | PASS | `{"label":"edge","ua":"Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) HeadlessChrome/157.0.0.0 Safari/537.36 Edg/157.0.0.0"}` |
| 右箭头命中测试 | PASS | `{"x":1056,"y":519,"w":44,"h":64,"disabled":false,"hitTag":"svg","hitInsideArrow":true}` |
| 左箭头命中测试（当前资产非首张，应可点） | PASS | `{"x":258,"y":519,"w":44,"h":64,"disabled":false,"hitTag":"svg","hitInsideArrow":true}` |
| 真实鼠标点击“下一张”生效 | PASS | `{"from":"/assets/28","to":"/assets/26","counter":"5 / 63","active":4}` |
| 真实鼠标点击“上一张”生效 | PASS | `{"from":"/assets/26","to":"/assets/28","counter":"4 / 63","active":3}` |
| 连续点击“下一张”持续生效 | PASS | `{"first":"/assets/28","second":"/assets/26","third":"/assets/42"}` |
| 左滑手势翻到下一张 | PASS | `{"viewport":{"w":1440,"h":1000},"canvas":{"x":657,"y":519,"w":866,"h":805},"from":"/assets/42","to":"/assets/35"}` |
| 右滑手势翻到上一张 | PASS | `{"from":"/assets/35","to":"/assets/42"}` |
| 全程无控制台异常 | PASS | `[]` |
| 全程无 HTTP>=400 | PASS | `[]` |
