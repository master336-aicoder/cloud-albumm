package com.cloudalbum.geo.api;

import java.util.List;

public final class GeoDtos {

    private GeoDtos() {
    }

    public record ClusterCell(String cell, double lat, double lon, int count, long coverAssetId, String city) {
    }

    public record MapAsset(long id, double lat, double lon, String thumb) {
    }

    public record MapPack(String name, String version, boolean installed, String attribution, String path) {
    }

    public record MapAssets(List<MapAsset> items, long total) {
    }
}