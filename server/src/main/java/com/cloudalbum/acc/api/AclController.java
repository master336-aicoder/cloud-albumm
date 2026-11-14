package com.cloudalbum.acc.api;

import com.cloudalbum.acc.service.AclService;
import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.security.CurrentUser;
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
@RequestMapping("/api/v1/acl/grants")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('OWNER','ADMIN')")
public class AclController {

    private final AclService aclService;

    @GetMapping
    public ApiResponse<List<AdminDtos.GrantItem>> list(@RequestParam(required = false) String resourceType,
                                                       @RequestParam(required = false) Long resourceId) {
        return ApiResponse.ok(aclService.list(resourceType, resourceId));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<AdminDtos.GrantItem>> create(@AuthenticationPrincipal CurrentUser user,
                                                                  @RequestBody AdminDtos.CreateGrantRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(aclService.create(request, user.id())));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> revoke(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id) {
        aclService.revoke(id, user.id());
        return ApiResponse.ok();
    }
}