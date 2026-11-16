package com.cloudalbum.common.task;

public enum TaskType {
    SCAN, THUMBNAIL, DEDUP, BACKUP, IMPORT, TRANSCODE, REINDEX, VERIFY_HASH, REBUILD_THUMBS, AI_ANALYZE,
    /** 地图：重解析 EXIF GPS（07 §16.3） */
    GEO_INDEX,
    /** 人脸：检测 + 特征索引（07 §16.2） */
    FACE_INDEX,
    /** 人脸：增量聚类 */
    FACE_CLUSTER
}