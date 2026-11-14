package com.cloudalbum.storage.spi;

/**
 * 单层列举参数：游标为上一页最后一个条目名（afterKey）。
 */
public record ListOptions(int limit, String afterKey, boolean includeHidden) {

    public static ListOptions firstPage() {
        return new ListOptions(500, null, false);
    }

    public ListOptions normalize() {
        int size = limit <= 0 ? 500 : Math.min(limit, 5_000);
        return new ListOptions(size, afterKey, includeHidden);
    }
}