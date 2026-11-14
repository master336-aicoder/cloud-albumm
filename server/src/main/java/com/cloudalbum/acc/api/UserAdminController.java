package com.cloudalbum.acc.api;

import com.cloudalbum.acc.service.QuotaService;
import com.cloudalbum.acc.service.UserAdminService;
import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.api.PageResult;
import com.cloudalbum.common.security.CurrentUser;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('OWNER','ADMIN')")
public class UserAdminController {

    private final UserAdminService userService;
    private final QuotaService quotaService;

    @GetMapping
    public ApiResponse<PageResult<AdminDtos.UserItem>> list(@RequestParam(defaultValue = "1") int page,
                                                            @RequestParam(defaultValue = "20") int size,
                                                            @RequestParam(required = false) String role,
                                                            @RequestParam(required = false) String status) {
        return ApiResponse.ok(userService.list(page, size, role, status));
    }

    @GetMapping("/{id}")
    public ApiResponse<AdminDtos.UserItem> get(@PathVariable Long id) {
        return ApiResponse.ok(userService.get(id));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<AdminDtos.UserItem>> create(@AuthenticationPrincipal CurrentUser user,
                                                                  @Valid @RequestBody AdminDtos.CreateUserRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(userService.create(request, user.id())));
    }

    @PatchMapping("/{id}")
    public ApiResponse<AdminDtos.UserItem> update(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id,
                                                  @Valid @RequestBody AdminDtos.UpdateUserRequest request) {
        return ApiResponse.ok(userService.update(id, request, user.id(), user.role()));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id,
                                    @RequestParam(defaultValue = "PURGE") String mode,
                                    @RequestParam(required = false) Long transferTo) {
        userService.delete(id, mode, transferTo, user.id(), user.role());
        return ApiResponse.ok();
    }

    @GetMapping("/{id}/quota")
    public ApiResponse<AdminDtos.QuotaDto> quota(@PathVariable Long id) {
        return ApiResponse.ok(quotaService.get(id));
    }

    @PutMapping("/{id}/quota")
    public ApiResponse<AdminDtos.QuotaDto> updateQuota(@AuthenticationPrincipal CurrentUser user,
                                                       @PathVariable Long id,
                                                       @RequestBody AdminDtos.UpdateQuotaRequest request) {
        return ApiResponse.ok(quotaService.update(id, request, user.id()));
    }
}