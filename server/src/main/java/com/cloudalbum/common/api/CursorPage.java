package com.cloudalbum.common.api;

import java.util.List;

/**
 * Cursor 分页模型：时间轴/检索等深翻页场景使用。
 */
public record CursorPage<T>(List<T> items, String nextCursor, boolean hasMore) {
}