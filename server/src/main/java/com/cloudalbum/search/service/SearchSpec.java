package com.cloudalbum.search.service;

import java.time.Instant;
import java.util.List;

public record SearchSpec(String q, List<Long> libraryIds, Instant from, Instant to, String camera,
                         String lens, String city, String country, List<Long> tagIds, Long personId,
                         String type, boolean favorite, Integer ratingMin, String sort,
                         Long viewerId, int page, int size) {
}