package com.cloudalbum.share.api;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.api.PageResult;
import com.cloudalbum.common.security.CurrentUser;
import com.cloudalbum.share.service.ShareService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

@RestController
@RequestMapping("/api/v1/shares")
@RequiredArgsConstructor
public class ShareController {

    private final ShareService shareService;

    @GetMapping
    public ApiResponse<PageResult<ShareDtos.ShareItem>> list(@AuthenticationPrincipal CurrentUser user,
                                                             @RequestParam(defaultValue = "1") int page,
                                                             @RequestParam(defaultValue = "20") int size,
                                                             @RequestParam(required = false) String status) {
        return ApiResponse.ok(shareService.list(user.id(), page, size, status));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<ShareDtos.ShareItem>> create(@AuthenticationPrincipal CurrentUser user,
                                                                   @Valid @RequestBody ShareDtos.CreateShareRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(shareService.create(user.id(), request)));
    }

    @PatchMapping("/{id}")
    public ApiResponse<ShareDtos.ShareItem> update(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id,
                                                   @RequestBody ShareDtos.UpdateShareRequest request) {
        return ApiResponse.ok(shareService.update(user.id(), id, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id) {
        shareService.delete(user.id(), id);
        return ApiResponse.ok();
    }

    @GetMapping("/{id}/accesses")
    public ApiResponse<PageResult<ShareDtos.AccessItem>> accesses(@AuthenticationPrincipal CurrentUser user,
                                                                  @PathVariable Long id,
                                                                  @RequestParam(defaultValue = "1") int page,
                                                                  @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(shareService.accesses(user.id(), id, page, size));
    }
}