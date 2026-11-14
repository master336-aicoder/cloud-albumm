package com.cloudalbum.library.api;

import java.time.Instant;

public record TimelineItemDto(Long id, Instant takenAt, Integer w, Integer h, String type,
                              String th, String ph, Boolean fav, Long videoMs) {
}