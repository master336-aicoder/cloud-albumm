package com.cloudalbum.organize.api;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.security.CurrentUser;
import com.cloudalbum.library.api.LibraryDtos;
import com.cloudalbum.library.api.LibraryOpsDtos;
import com.cloudalbum.organize.service.AssetBatchService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class AssetBatchController {

    private final AssetBatchService batchService;

    @PostMapping("/assets:batch")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ApiResponse<LibraryOpsDtos.BatchResult> batch(@AuthenticationPrincipal CurrentUser user,
                                                         @Valid @RequestBody LibraryDtos.BatchRequest request) {
        return ApiResponse.ok(batchService.batch(user.id(), request));
    }
}