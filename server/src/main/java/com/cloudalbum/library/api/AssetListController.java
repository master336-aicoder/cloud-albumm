package com.cloudalbum.library.api;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.api.PageResult;
import com.cloudalbum.common.security.CurrentUser;
import com.cloudalbum.library.service.AssetQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 资产列表：按库/目录/相册/标签/人物筛选，供目录浏览与树联动使用。
 */
@RestController
@RequestMapping("/api/v1/assets")
@RequiredArgsConstructor
public class AssetListController {

    private final AssetQueryService assetQueryService;

    @GetMapping
    public ApiResponse<PageResult<TimelineItemDto>> list(
            @AuthenticationPrincipal CurrentUser user,
            @RequestParam(required = false) Long libraryId,
            @RequestParam(required = false) String path,
            @RequestParam(required = false) Long albumId,
            @RequestParam(required = false) Long tagId,
            @RequestParam(required = false) Long personId,
            @RequestParam(defaultValue = "taken_desc") String sort,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "60") int size) {
        return ApiResponse.ok(assetQueryService.list(user.id(), libraryId, path, albumId, tagId,
                personId, sort, page, size));
    }
}