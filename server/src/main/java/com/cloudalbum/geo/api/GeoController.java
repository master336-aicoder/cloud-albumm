package com.cloudalbum.geo.api;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.security.CurrentUser;
import com.cloudalbum.common.task.TaskSpec;
import com.cloudalbum.common.task.TaskSubmitter;
import com.cloudalbum.common.task.TaskType;
import com.cloudalbum.geo.service.GeoClusterService;
import com.cloudalbum.geo.service.MapPackService;
import com.cloudalbum.geo.service.PMTilesReader;
import com.cloudalbum.library.repository.LibraryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class GeoController {

    private final GeoClusterService geoClusterService;
    private final MapPackService mapPackService;
    private final LibraryRepository libraryRepository;
    private final ObjectProvider<TaskSubmitter> taskSubmitterProvider;

    public record GeoIndexRequest(Long libraryId, Boolean force) {
    }

    @GetMapping("/map/clusters")
    public ApiResponse<List<GeoDtos.ClusterCell>> clusters(@RequestParam Long libraryId,
                                                           @RequestParam(defaultValue = "8") int zoom,
                                                           @RequestParam String bbox,
                                                           @RequestParam(defaultValue = "500") int limit) {
        return ApiResponse.ok(geoClusterService.clusters(libraryId, clampZoom(zoom), parseBbox(bbox), clampLimit(limit)));
    }

    @GetMapping("/map/assets")
    public ApiResponse<GeoDtos.MapAssets> assets(@RequestParam Long libraryId,
                                                 @RequestParam String cell,
                                                 @RequestParam(defaultValue = "200") int limit) {
        if (cell == null || cell.isBlank()) {
            throw new BizException(ErrorCode.COM_002, "cell 不能为空");
        }
        List<GeoDtos.MapAsset> items = geoClusterService.assets(libraryId, cell, clampLimit(limit));
        return ApiResponse.ok(new GeoDtos.MapAssets(items, items.size()));
    }

    @GetMapping("/map/packs")
    public ApiResponse<List<GeoDtos.MapPack>> packs() {
        return ApiResponse.ok(mapPackService.list());
    }

    /** 在线安装：提交下载任务（202）。 */
    @PostMapping("/map/packs:install")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN')")
    public ResponseEntity<ApiResponse<GeoDtos.TaskResponse>> installPack(
            @AuthenticationPrincipal CurrentUser user,
            @RequestBody GeoDtos.InstallRequest request) {
        if (request == null) {
            throw new BizException(ErrorCode.COM_002, "请求体不能为空");
        }
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(ApiResponse.ok(mapPackService.installOnline(
                        request.name(), request.url(), request.sha256(), user.id())));
    }

    /** 离线安装：上传本地 .pmtiles。 */
    @PostMapping("/map/packs/upload")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN')")
    public ApiResponse<GeoDtos.MapPack> uploadPack(@RequestParam String name,
                                                   @RequestParam("file") org.springframework.web.multipart.MultipartFile file) {
        return ApiResponse.ok(mapPackService.installUpload(name, file));
    }

    @DeleteMapping("/map/packs/{name}")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN')")
    public ApiResponse<Void> deletePack(@PathVariable String name) {
        mapPackService.delete(name);
        return ApiResponse.ok();
    }

    /** 离线瓦片：PMTiles Range 读取（gzip 内部压缩已解压）。 */
    @GetMapping("/map/tiles/{pack}/{z}/{x}/{y}.{ext}")
    public ResponseEntity<byte[]> tile(@PathVariable String pack, @PathVariable int z,
                                       @PathVariable int x, @PathVariable int y) {
        PMTilesReader.Tile tile = mapPackService.tile(pack, z, x, y);
        if (tile == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .cacheControl(org.springframework.http.CacheControl.maxAge(java.time.Duration.ofDays(7)).cachePublic())
                .contentType(org.springframework.http.MediaType.parseMediaType(tile.contentType()))
                .body(tile.data());
    }

    /** 重解析库内 EXIF GPS（本地离线任务）。 */
    @PostMapping("/ai:geo-index")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> geoIndex(@AuthenticationPrincipal CurrentUser user,
                                                                     @RequestBody GeoIndexRequest request) {
        if (request == null || request.libraryId() == null) {
            throw new BizException(ErrorCode.COM_002, "libraryId 不能为空");
        }
        libraryRepository.findById(request.libraryId()).orElseThrow(() -> new BizException(ErrorCode.LIB_001));
        String key = "geo:" + request.libraryId() + ":"
                + (Boolean.TRUE.equals(request.force()) ? System.currentTimeMillis() : LocalDate.now());
        TaskSubmitter.TaskRef ref = taskSubmitterProvider.getObject().submit(TaskSpec.of(
                TaskType.GEO_INDEX, request.libraryId(), null, Map.of(), key, user.id()));
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(ApiResponse.ok(Map.of("taskId", ref.taskId(), "status", ref.status())));
    }

    private static int clampZoom(int zoom) {
        return Math.max(1, Math.min(18, zoom));
    }

    private static int clampLimit(int limit) {
        return Math.max(1, Math.min(500, limit));
    }

    /** bbox=minLon,minLat,maxLon,maxLat（WGS84）。 */
    private static double[] parseBbox(String raw) {
        String[] parts = raw == null ? new String[0] : raw.split(",");
        if (parts.length != 4) {
            throw new BizException(ErrorCode.COM_002, "bbox 需为 minLon,minLat,maxLon,maxLat");
        }
        try {
            double minLon = Double.parseDouble(parts[0].trim());
            double minLat = Double.parseDouble(parts[1].trim());
            double maxLon = Double.parseDouble(parts[2].trim());
            double maxLat = Double.parseDouble(parts[3].trim());
            if (minLon < -180 || maxLon > 180 || minLat < -90 || maxLat > 90
                    || minLon >= maxLon || minLat >= maxLat) {
                throw new BizException(ErrorCode.COM_002, "bbox 超出范围或顺序错误");
            }
            return new double[]{minLon, minLat, maxLon, maxLat};
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.COM_002, "bbox 数字格式错误");
        }
    }
}