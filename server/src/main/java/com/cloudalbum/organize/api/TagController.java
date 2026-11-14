package com.cloudalbum.organize.api;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.security.CurrentUser;
import com.cloudalbum.organize.service.TagService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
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

import java.util.List;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class TagController {

    private final TagService tagService;

    @GetMapping("/tags")
    public ApiResponse<List<OrgDtos.TagItem>> list(@RequestParam(required = false) Long libraryId,
                                                   @RequestParam(required = false) Long parentId) {
        return ApiResponse.ok(tagService.list(libraryId, parentId));
    }

    @PostMapping("/tags")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ResponseEntity<ApiResponse<OrgDtos.TagItem>> create(@AuthenticationPrincipal CurrentUser user,
                                                               @Valid @RequestBody OrgDtos.CreateTagRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(tagService.create(request, user.id())));
    }

    @DeleteMapping("/tags/{id}")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ApiResponse<Void> delete(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id) {
        tagService.delete(id, user.id());
        return ApiResponse.ok();
    }

    @GetMapping("/assets/{id}/tags")
    public ApiResponse<java.util.Map<String, List<OrgDtos.TagItem>>> assetTags(@PathVariable Long id) {
        return ApiResponse.ok(java.util.Map.of("tags", tagService.tagsOfAsset(id)));
    }

    @PostMapping("/assets/{id}/tags")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ApiResponse<List<OrgDtos.TagItem>> tagAsset(@AuthenticationPrincipal CurrentUser user,
                                                       @PathVariable Long id,
                                                       @RequestBody OrgDtos.TagAssetsRequest request) {
        return ApiResponse.ok(tagService.tagAsset(id, request, user.id()));
    }

    @DeleteMapping("/assets/{id}/tags/{tagId}")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ApiResponse<Void> untag(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id,
                                   @PathVariable Long tagId) {
        tagService.untag(id, tagId, user.id());
        return ApiResponse.ok();
    }
}