package com.cloudalbum.organize.api;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.security.CurrentUser;
import com.cloudalbum.organize.service.DuplicateService;
import com.cloudalbum.organize.service.SavedSearchService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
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
public class OrganizeMiscController {

    private final DuplicateService duplicateService;
    private final SavedSearchService savedSearchService;

    @GetMapping("/duplicates")
    public ApiResponse<List<OrgDtos.DuplicateGroup>> duplicates(@RequestParam(required = false) Long libraryId) {
        return ApiResponse.ok(duplicateService.suggest(libraryId));
    }

    @PostMapping("/duplicates:resolve")
    public ApiResponse<OrgDtos.DuplicateResolveResult> resolveDuplicates(@AuthenticationPrincipal CurrentUser user,
                                                                         @Valid @RequestBody OrgDtos.DuplicateResolveRequest request) {
        return ApiResponse.ok(duplicateService.resolve(request.assetIds(), user.id()));
    }

    @GetMapping("/saved-searches")
    public ApiResponse<List<OrgDtos.SavedSearchItem>> savedSearches(@AuthenticationPrincipal CurrentUser user) {
        return ApiResponse.ok(savedSearchService.list(user.id()));
    }

    @PostMapping("/saved-searches")
    public ApiResponse<OrgDtos.SavedSearchItem> saveSearch(@AuthenticationPrincipal CurrentUser user,
                                                            @Valid @RequestBody OrgDtos.SavedSearchRequest request) {
        return ApiResponse.ok(savedSearchService.save(user.id(), request));
    }

    @DeleteMapping("/saved-searches/{id}")
    public ApiResponse<Void> deleteSearch(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id) {
        savedSearchService.delete(user.id(), id);
        return ApiResponse.ok();
    }
}