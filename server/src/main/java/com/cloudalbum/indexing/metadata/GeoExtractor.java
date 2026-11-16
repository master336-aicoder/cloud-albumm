package com.cloudalbum.indexing.metadata;

import org.apache.commons.imaging.Imaging;
import org.apache.commons.imaging.common.ImageMetadata;
import org.apache.commons.imaging.formats.tiff.TiffImageMetadata;
import org.springframework.stereotype.Component;

import java.io.InputStream;

/**
 * 本地 EXIF GPS 解析（Apache Commons Imaging，纯 Java，无外网）。
 * 仅接受 WGS84 合法坐标；(0,0) 视为无效。
 */
@Component
public class GeoExtractor {

    public record GeoPoint(double lat, double lon) {
    }

    public GeoPoint extract(InputStream inputStream) {
        try {
            ImageMetadata metadata = Imaging.getMetadata(inputStream, null);
            if (!(metadata instanceof TiffImageMetadata tiff)) {
                return null;
            }
            TiffImageMetadata.GPSInfo gps = tiff.getGPS();
            if (gps == null) {
                return null;
            }
            double lat = gps.getLatitudeAsDegreesNorth();
            double lon = gps.getLongitudeAsDegreesEast();
            return valid(lat, lon) ? new GeoPoint(lat, lon) : null;
        } catch (Exception ignored) {
            // 无 EXIF / 解码失败：不阻塞索引
            return null;
        }
    }

    public static boolean valid(double lat, double lon) {
        if (Double.isNaN(lat) || Double.isNaN(lon)) {
            return false;
        }
        if (lat == 0 && lon == 0) {
            return false;
        }
        return lat >= -90 && lat <= 90 && lon >= -180 && lon <= 180;
    }
}