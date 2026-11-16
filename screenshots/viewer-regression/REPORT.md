# 查看器翻页回归报告

- 时间：2026-11-16T07:04:37.129Z
- 通过：15/15

| 用例 | 结果 | 详情 |
| --- | --- | --- |
| 直接访问查看器并补全列表 | PASS | `{"path":"/assets/28","items":63,"leftDis":false,"rightDis":false,"activeIdx":3,"imgOk":26}` |
| 直接访问时左右箭头均可用（非同时禁用） | PASS | `{"leftDis":false,"rightDis":false}` |
| 极小原图放大预览且提示可见 | PASS | `{"w":160,"h":160,"natural":"1x1","hint":true,"hintText":"原图 1×1，已放大预览"}` |
| 点击下一张切换资产 | PASS | `{"path":"/assets/26","items":63,"leftDis":false,"rightDis":false,"activeIdx":4,"imgOk":26}` |
| 点击上一张回到原资产 | PASS | `{"path":"/assets/28","items":63,"leftDis":false,"rightDis":false,"activeIdx":3,"imgOk":26}` |
| 键盘 ArrowRight 翻到下一张 | PASS | `{"path":"/assets/26","items":63,"leftDis":false,"rightDis":false,"activeIdx":4,"imgOk":26}` |
| 键盘 ArrowLeft 翻回上一张 | PASS | `{"path":"/assets/28","items":63,"leftDis":false,"rightDis":false,"activeIdx":3,"imgOk":26}` |
| 胶片点击末张且“下一张”禁用 | PASS | `{"path":"/assets/51","items":63,"leftDis":false,"rightDis":true,"activeIdx":62,"imgOk":64}` |
| 胶片点击首张且“上一张”禁用 | PASS | `{"path":"/assets/178","items":63,"leftDis":true,"rightDis":false,"activeIdx":0,"imgOk":64}` |
| 胶片点击第二张切换并高亮 | PASS | `{"path":"/assets/177","items":63,"leftDis":false,"rightDis":false,"activeIdx":1,"imgOk":64}` |
| 评论输入框内方向键不触发翻页 | PASS | `{"before":{"path":"/assets/28","caret":1},"after":{"path":"/assets/28","caret":2,"active":true}}` |
| 时间轴入口进入查看器（含列表与箭头） | PASS | `{"path":"/assets/178","items":60,"leftDis":true,"rightDis":false,"activeIdx":0,"imgOk":26}` |
| 时间轴入口下“下一张”可用 | PASS | `{"path":"/assets/177","items":60,"leftDis":false,"rightDis":false,"activeIdx":1,"imgOk":26}` |
| 全程无控制台异常 | PASS | `[]` |
| 全程无 HTTP>=400 | PASS | `[]` |
