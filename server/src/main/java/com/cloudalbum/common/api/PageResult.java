package com.cloudalbum.common.api;

import java.util.List;

/**
 * Offset 分页模型：管理类列表使用。
 */
public record PageResult<T>(List<T> items, long total, int page, int size, boolean hasMore) {

    public static <T> PageResult<T> of(List<T> items, long total, int page, int size) {
        boolean hasMore = (long) page * size < total;
        return new PageResult<>(items, total, page, size, hasMore);
    }
}