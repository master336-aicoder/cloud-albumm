package com.cloudalbum.library.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record AssetDetailDto(
        Long id, Long libraryId, String fileName, String mime, long sizeBytes,
        Instant takenAt, boolean timeInferred, Integer width, Integer height, Integer orientation,
        CameraDto camera, GpsDto gps, String description,
        List<VariantDto> variants, List<String> tags, List<String> albums,
        MyStateDto myState, CountsDto counts, LinksDto links, long version) {

    public record CameraDto(String make, String model, String lens, BigDecimal focalLengthMm,
                            BigDecimal apertureF, String exposureTime, Integer iso) {
    }

    public record GpsDto(BigDecimal lat, BigDecimal lon, String city, String country) {
    }

    public record VariantDto(String size, Integer width, Integer height, Long bytes) {
    }

    public record MyStateDto(boolean favorite, Integer rating) {
    }

    public record CountsDto(long comments, long likes) {
    }

    public record LinksDto(String thumbS, String thumbM, String content, String download) {
    }
}