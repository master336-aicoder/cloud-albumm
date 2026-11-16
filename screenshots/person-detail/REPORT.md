# 人物详情一致性回归（PERSON-ASSET-01）

## 缺陷

人物页卡片显示“N 张照片”，点击进入详情页却是空列表。

## 根因

- 人脸聚类（`FaceClusterTaskHandler`）只写 `face.person_id`，未维护 `person_asset` 关联与 `person.cover_asset_id`。
- 人物卡片的照片数取 `faceCount`（人脸数），而人物详情走 `GET /api/v1/search?personId=`，其过滤条件是 `exists (select 1 from person_asset ...)`。
- `person_asset` 为空 → 详情返回 0 条；卡片因人脸数非零而显示“多张照片”。

## 修复

1. `PersonService.recompute`：重算统计的同时按 `face.asset_id` 去重重建 `person_asset`，并回填封面（`cover_asset_id`）。
2. `PersonService.syncLibrary(libraryId)`：按库批量重建（一次查询人脸、批量删/插），在 `FACE_INDEX`、`FACE_CLUSTER` 任务结束时调用。
3. `PersonService.toItem` 改为公开，`FaceService.split` 直接复用它，返回的 `assetCount` 与详情一致。
4. 新增 `PersonAssetReconciler`：启动时检测“有人脸但无关联”的人物，自动按库重建一次（修复历史数据）。
5. 前端人物卡片照片数由 `faceCount ?? assetCount` 改为 `assetCount`（照片数语义）。

## 回归结果

| 用例 | 结果 |
| --- | --- |
| 人物卡片加载 | ✅ |
| 存在照片数 >0 的卡片 | ✅（2 张照片） |
| 详情页 URL `/people/2` | ✅ |
| 详情页照片数与卡片一致且非空 | ✅（expected=2, actual=2） |
| 无控制台异常 | ✅ |
| 无业务 HTTP ≥400 | ✅ |

**6/6 通过**。后端 `TreeAssetApiTest#personDetailAssetsDeriveFromFaces`（@Order(10)）同时覆盖：`person_asset` 生成、封面回填、`/people` 的 `assetCount/faceCount`、`/search?personId=` 返回照片。

截图：`01-person-detail.png`（人物详情，2 张照片）。