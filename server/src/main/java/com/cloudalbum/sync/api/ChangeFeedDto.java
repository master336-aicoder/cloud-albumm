package com.cloudalbum.sync.api;

import java.util.List;

public record ChangeFeedDto(List<ChangeItemDto> items, long nextSeq, boolean hasMore, boolean resyncRequired) {
}