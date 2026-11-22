# 最终功能截图报告

> 反向链接：[验收矩阵](../../docs/testing/acceptance-matrix.md)、[文档索引](../../docs/README.md)

生成时间：2026-11-20T03:26:02.803Z
汇总：total=45, pass=32, data-dependent=9, blocked=4, failed=0

| ID | 页面 | 路由 | 结果 | 截图 |
| --- | --- | --- | --- | --- |
| F01 | 登录页 | `/login` | pass | [png](F01.png) |
| F02 | 首页 | `/` | pass | [png](F02.png) |
| F03 | 403 无权访问 | `/403` | pass | [png](F03.png) |
| F04 | 分享口令门（匿名） | `/s/demo` | blocked | - |
| F05 | 分享解锁（匿名） | `/s/demo` | blocked | - |
| F06 | 时间轴 | `/timeline` | pass | [png](F06.png) |
| F07 | 媒体库列表 | `/libraries` | pass | [png](F07.png) |
| F08 | 媒体库详情 | `/libraries/2` | pass | [png](F08.png) |
| F09 | 挂载存储弹窗 | `/libraries/2` | pass | [png](F09.png) |
| F10 | 相册列表 | `/albums` | pass | [png](F10.png) |
| F11 | 相册详情 | `/albums/1` | pass | [png](F11.png) |
| F12 | 新建相册弹窗 | `/albums` | pass | [png](F12.png) |
| F13 | 人物页 | `/people` | pass | [png](F13.png) |
| F14 | 人物详情 | `/people` | data-dependent | [png](F14.png) |
| F15 | 地图 | `/map` | pass | [png](F15.png) |
| F16 | 地图瓦片包抽屉 | `/map` | pass | [png](F16.png) |
| F17 | 搜索结果 | `/search?q=%E9%A3%8E%E6%99%AF` | data-dependent | [png](F17.png) |
| F18 | 回收站 | `/trash` | data-dependent | [png](F18.png) |
| F19 | 回收站恢复弹窗 | `/trash` | pass | [png](F19.png) |
| F20 | 存储设置 | `/settings/storage` | pass | [png](F20.png) |
| F21 | 任务中心 | `/tasks` | pass | [png](F21.png) |
| F22 | 任务详情 | `/tasks` | data-dependent | [png](F22.png) |
| F23 | 设置·概览 | `/settings/system?tab=overview` | pass | [png](F23.png) |
| F24 | 设置·任务 | `/settings/system?tab=tasks` | pass | [png](F24.png) |
| F25 | 设置·配置 | `/settings/system?tab=config` | pass | [png](F25.png) |
| F26 | 设置·审计 | `/settings/system?tab=audit` | pass | [png](F26.png) |
| F27 | 设置·组件与工具包 | `/settings/system?tab=components` | pass | [png](F27.png) |
| F28 | 设置·备份与恢复 | `/settings/system?tab=backup` | pass | [png](F28.png) |
| F29 | 用户管理 | `/settings/users` | data-dependent | [png](F29.png) |
| F30 | 配额管理 | `/settings/quota` | blocked | - |
| F31 | 上传弹窗 | `/timeline` | pass | [png](F31.png) |
| F32 | 分享创建弹窗 | `/shares` | data-dependent | [png](F32.png) |
| F33 | 树形浏览 | `/tree` | pass | [png](F33.png) |
| F34 | 标签 | `/tags` | pass | [png](F34.png) |
| F35 | 连接设置 | `/connect` | pass | [png](F35.png) |
| F36 | 404 页面 | `/__not_found__` | pass | [png](F36.png) |
| F37 | 分享列表 | `/shares` | pass | [png](F37.png) |
| F38 | 备份任务入口 | `/settings/system?tab=backup` | pass | [png](F38.png) |
| F39 | 人脸模型异常原因区 | `/people` | data-dependent | [png](F39.png) |
| F40 | 地图接口 404 降级 | `/map` | pass | [png](F40.png) |
| F41 | 搜索空态 | `/search?q=__none__` | pass | [png](F41.png) |
| F42 | VIEWER 受限（403） | `/settings/storage` | blocked | - |
| F43 | 模型离线校验入口 | `/settings/system?tab=components` | data-dependent | [png](F43.png) |
| F44 | 引擎重载入口 | `/settings/system?tab=components` | data-dependent | [png](F44.png) |
| F45 | 连接页面（追加） | `/connect` | pass | [png](F45.png) |

## 未通过 / 不可达

- F04 分享口令门（匿名）: blocked（guest-share）
- F05 分享解锁（匿名）: blocked（guest-share）
- F14 人物详情: data-dependent
- F17 搜索结果: data-dependent
- F18 回收站: data-dependent
- F22 任务详情: data-dependent
- F29 用户管理: data-dependent
- F30 配额管理: blocked（route-maybe）
- F32 分享创建弹窗: data-dependent
- F39 人脸模型异常原因区: data-dependent
- F42 VIEWER 受限（403）: blocked（viewer）
- F43 模型离线校验入口: data-dependent
- F44 引擎重载入口: data-dependent

## 服务

- Web: http://localhost:5173
- API: http://localhost:8080
- 5173 未重启；8080 重启台账见 docs/features/system-finalization/verification.md