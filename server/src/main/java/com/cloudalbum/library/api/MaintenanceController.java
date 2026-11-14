package com.cloudalbum.library.api;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.security.CurrentUser;
import com.cloudalbum.library.service.MaintenanceService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/libraries")
@RequiredArgsConstructor
public class MaintenanceController {

    private final MaintenanceService maintenanceService;

    @PostMapping("/{id}:maintain")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public org.springframework.http.ResponseEntity<ApiResponse<LibraryOpsDtos.MaintainResponse>> maintain(
            @AuthenticationPrincipal CurrentUser user, @PathVariable Long id,
            @RequestBody(required = false) LibraryOpsDtos.MaintainRequest request) {
        return org.springframework.http.ResponseEntity
                .status(org.springframework.http.HttpStatus.ACCEPTED)
                .body(ApiResponse.ok(maintenanceService.maintain(id,
                        request == null ? null : request.kind(), user.id())));
    }
}