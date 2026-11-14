package com.cloudalbum.organize.api;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.security.CurrentUser;
import com.cloudalbum.library.service.TimelineService;
import com.cloudalbum.organize.domain.Album;
import com.cloudalbum.organize.service.AlbumService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/albums")
@RequiredArgsConstructor
public class AlbumController {

    private final AlbumService albumService;

    @GetMapping
    public ApiResponse<List<OrgDtos.AlbumItem>> list(@RequestParam(required = false) Long libraryId) {
        return ApiResponse.ok(albumService.list(libraryId));
    }

    @GetMapping("/{id}")
    public ApiResponse<OrgDtos.AlbumItem> detail(@PathVariable Long id) {
        return ApiResponse.ok(albumService.detail(id));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ResponseEntity<ApiResponse<OrgDtos.AlbumItem>> create(@AuthenticationPrincipal CurrentUser user,
                                                                 @Valid @RequestBody OrgDtos.CreateAlbumRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(albumService.create(request, user.id())));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ApiResponse<OrgDtos.AlbumItem> update(@AuthenticationPrincipal CurrentUser user,
                                                 @PathVariable Long id,
                                                 @RequestBody OrgDtos.UpdateAlbumRequest request) {
        return ApiResponse.ok(albumService.update(id, request, user.id()));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ApiResponse<Void> delete(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id) {
        albumService.delete(id, user.id());
        return ApiResponse.ok();
    }

    @PostMapping("/{id}/assets")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ApiResponse<OrgDtos.AlbumAssetsResult> addAssets(@AuthenticationPrincipal CurrentUser user,
                                                            @PathVariable Long id,
                                                            @Valid @RequestBody OrgDtos.AlbumAssetsRequest request) {
        return ApiResponse.ok(albumService.addAssets(id, request.assetIds(), user.id()));
    }

    @DeleteMapping("/{id}/assets/{assetId}")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ApiResponse<Void> removeAsset(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id,
                                         @PathVariable Long assetId) {
        albumService.removeAsset(id, assetId, user.id());
        return ApiResponse.ok();
    }

    /** 相册条目：手动相册按排序，智能相册按规则动态求值。 */
    @GetMapping("/{id}/assets")
    public ApiResponse<List<com.cloudalbum.library.api.TimelineItemDto>> assets(@PathVariable Long id) {
        return ApiResponse.ok(albumService.assets(id));
    }
}