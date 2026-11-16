package com.cloudalbum.common.util;

/**
 * 标准 geohash（base32，12 位），用于地图聚合。纯 Java 实现，避免数据库方言差异。
 */
public final class GeoHash {

    private static final String BASE32 = "0123456789bcdefghjkmnpqrstuvwxyz";

    private GeoHash() {
    }

    public static String encode(double lat, double lon, int precision) {
        int p = Math.max(1, Math.min(12, precision));
        double minLat = -90, maxLat = 90;
        double minLon = -180, maxLon = 180;
        StringBuilder out = new StringBuilder(p);
        boolean even = true;
        int bit = 0;
        int ch = 0;
        while (out.length() < p) {
            if (even) {
                double mid = (minLon + maxLon) / 2;
                if (lon >= mid) {
                    ch |= 1 << (4 - bit);
                    minLon = mid;
                } else {
                    maxLon = mid;
                }
            } else {
                double mid = (minLat + maxLat) / 2;
                if (lat >= mid) {
                    ch |= 1 << (4 - bit);
                    minLat = mid;
                } else {
                    maxLat = mid;
                }
            }
            even = !even;
            if (bit < 4) {
                bit++;
            } else {
                out.append(BASE32.charAt(ch));
                bit = 0;
                ch = 0;
            }
        }
        return out.toString();
    }

    /** 返回 [minLat, minLon, maxLat, maxLon]。 */
    public static double[] decodeBounds(String hash) {
        double minLat = -90, maxLat = 90;
        double minLon = -180, maxLon = 180;
        boolean even = true;
        for (char c : hash.toCharArray()) {
            int cd = BASE32.indexOf(Character.toLowerCase(c));
            if (cd < 0) {
                break;
            }
            for (int mask = 16; mask != 0; mask >>= 1) {
                if (even) {
                    double mid = (minLon + maxLon) / 2;
                    if ((cd & mask) != 0) {
                        minLon = mid;
                    } else {
                        maxLon = mid;
                    }
                } else {
                    double mid = (minLat + maxLat) / 2;
                    if ((cd & mask) != 0) {
                        minLat = mid;
                    } else {
                        maxLat = mid;
                    }
                }
                even = !even;
            }
        }
        return new double[]{minLat, minLon, maxLat, maxLon};
    }

    /** zoom → geohash 精度（见 08 §6.13.8）。 */
    public static int precisionForZoom(int zoom) {
        if (zoom <= 3) return 3;
        if (zoom <= 6) return 4;
        if (zoom <= 9) return 5;
        if (zoom <= 12) return 6;
        return 7;
    }
}