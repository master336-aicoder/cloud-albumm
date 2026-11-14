package com.cloudalbum.library.api;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.api.PageResult;
import com.cloudalbum.common.config.AppProperties;
import com.cloudalbum.common.security.CurrentUser;
import com.cloudalbum.library.service.MissingService;
import com.cloudalbum.library.service.TrashService;
import com.cloudalbum.library.service.ZipService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class LibraryOpsController {

    private final TrashService trashService;
    private final MissingService missingService;
    private final ZipService zipService;
    private final AppProperties props;

    @GetMapping("/trash")
    public ApiResponse<PageResult<LibraryOpsDtos.TrashItem>> trash(
            @RequestParam(required = false) Long libraryId,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(trashService.trash(libraryId, page, size));
    }

    @PostMapping("/trash:restore")
    public ApiResponse<java.util.Map<String, Integer>> restore(@AuthenticationPrincipal CurrentUser user,
                                                                @Valid @RequestBody LibraryOpsDtos.AssetIdsRequest request) {
        return ApiResponse.ok(java.util.Map.of("restored", trashService.restore(request.assetIds(), user.id())));
    }

    @DeleteMapping("/trash:purge")
    @PreAuthorize("hasAnyRole('OWNER')")
    public ApiResponse<java.util.Map<String, Integer>> purge(@AuthenticationPrincipal CurrentUser user,
                                                             @Valid @RequestBody LibraryOpsDtos.AssetIdsRequest request) {
        return ApiResponse.ok(java.util.Map.of("purged", trashService.purge(request.assetIds(), user.id())));
    }

    @GetMapping("/assets:zip")
    public ResponseEntity<org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody> zip(
            @AuthenticationPrincipal CurrentUser user,
            @RequestParam String ids, @RequestParam(defaultValue = "1") int volume) {
        List<Long> parsed = java.util.Arrays.stream(ids.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).map(Long::parseLong).toList();
        ZipService.ZipStream zip = zipService.open(parsed, volume, user.id());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, "application/zip")
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"album-package.zip\"")
                .header("X-Volume", String.valueOf(zip.volume()))
                .header("X-Volume-Count", String.valueOf(zip.volumeCount()))
                .body(zip.body());
    }

    @GetMapping("/assets/missing")
    public ApiResponse<PageResult<LibraryOpsDtos.MissingItem>> missing(
            @RequestParam(required = false) Long libraryId,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(missingService.missing(libraryId, page, size));
    }

    @PostMapping("/assets:cleanup")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ApiResponse<LibraryOpsDtos.BatchResult> cleanup(@AuthenticationPrincipal CurrentUser user,
                                                           @Valid @RequestBody LibraryOpsDtos.CleanupRequest request) {
        return ApiResponse.ok(missingService.cleanup(request, user.id()));
    }
}