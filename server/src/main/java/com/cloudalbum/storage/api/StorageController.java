package com.cloudalbum.storage.api;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.security.CurrentUser;
import com.cloudalbum.storage.service.BackendService;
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
import java.util.Map;

@RestController
@RequestMapping("/api/v1/storage/backends")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('OWNER','ADMIN')")
public class StorageController {

    private final BackendService backendService;

    @GetMapping
    public ApiResponse<List<StorageBackendDto>> list(@RequestParam(required = false) String protocol) {
        return ApiResponse.ok(backendService.list(protocol));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<StorageBackendDto>> create(
            @AuthenticationPrincipal CurrentUser user,
            @Valid @RequestBody CreateBackendRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(backendService.create(request, user.id())));
    }

    @PatchMapping("/{id}")
    public ApiResponse<StorageBackendDto> update(@AuthenticationPrincipal CurrentUser user,
                                                 @PathVariable Long id,
                                                 @Valid @RequestBody UpdateBackendRequest request) {
        return ApiResponse.ok(backendService.update(id, request, user.id()));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id) {
        backendService.delete(id, user.id());
        return ApiResponse.ok();
    }

    @PostMapping({"/{id}:test", "/{id}/test"})
    public ApiResponse<ConnectionTestDto> test(@PathVariable Long id) {
        return ApiResponse.ok(backendService.test(id));
    }

    @PostMapping({"/{id}:probe", "/{id}/probe"})
    public ApiResponse<Map<String, Object>> probe(@PathVariable Long id) {
        return ApiResponse.ok(backendService.probe(id));
    }

    @GetMapping("/{id}/browse")
    public ApiResponse<List<BrowseItemDto>> browse(@PathVariable Long id,
                                                   @RequestParam(defaultValue = "") String path,
                                                   @RequestParam(defaultValue = "200") int limit) {
        return ApiResponse.ok(backendService.browse(id, path, limit));
    }
}