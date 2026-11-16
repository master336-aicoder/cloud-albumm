package com.cloudalbum.library.api;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.api.CursorPage;
import com.cloudalbum.common.security.CurrentUser;
import com.cloudalbum.library.service.LibraryService;
import com.cloudalbum.library.service.TimelineService;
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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/libraries")
@RequiredArgsConstructor
public class LibraryController {

    private final LibraryService libraryService;
    private final TimelineService timelineService;

    @GetMapping
    public ApiResponse<List<LibraryDto>> list() {
        return ApiResponse.ok(libraryService.list());
    }

    @GetMapping("/{id}")
    public ApiResponse<LibraryDto> get(@PathVariable Long id) {
        return ApiResponse.ok(libraryService.get(id));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ResponseEntity<ApiResponse<LibraryDto>> create(@AuthenticationPrincipal CurrentUser user,
                                                         @Valid @RequestBody CreateLibraryRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(libraryService.create(request, user.id())));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ApiResponse<LibraryDto> update(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id,
                                          @Valid @RequestBody UpdateLibraryRequest request) {
        return ApiResponse.ok(libraryService.update(id, request, user.id()));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN')")
    public ApiResponse<Void> delete(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id) {
        libraryService.delete(id, user.id());
        return ApiResponse.ok();
    }

    @GetMapping("/{id}/timeline")
    public ApiResponse<CursorPage<TimelineItemDto>> timeline(@PathVariable Long id,
                                                             @RequestParam(required = false) String cursor,
                                                             @RequestParam(defaultValue = "60") int limit) {
        return ApiResponse.ok(timelineService.timeline(id, cursor, limit));
    }

    @GetMapping("/{id}/timeline/unknown")
    public ApiResponse<List<TimelineItemDto>> unknown(@PathVariable Long id,
                                                       @RequestParam(defaultValue = "60") int limit) {
        return ApiResponse.ok(timelineService.unknownTime(id, limit));
    }

    @GetMapping("/{id}/stats")
    public ApiResponse<LibraryStatsDto> stats(@PathVariable Long id) {
        return ApiResponse.ok(libraryService.stats(id));
    }

    @PostMapping({"/{id}:scan", "/{id}/scan"})
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> scan(
            @AuthenticationPrincipal CurrentUser user,
            @PathVariable Long id,
            @RequestParam(defaultValue = "INCREMENTAL") String mode,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        var ref = libraryService.scan(id, mode, idempotencyKey, user.id());
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(ApiResponse.ok(Map.of("taskId", ref.taskId(), "status", ref.status())));
    }

    @PostMapping("/{id}/backends")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ApiResponse<LibraryDto> mount(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id,
                                         @Valid @RequestBody MountBackendRequest request) {
        return ApiResponse.ok(libraryService.mount(id, request, user.id()));
    }

    @DeleteMapping("/{id}/backends/{backendId}")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ApiResponse<Void> unmount(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id,
                                     @PathVariable Long backendId) {
        libraryService.unmount(id, backendId, user.id());
        return ApiResponse.ok();
    }

    @PutMapping("/{id}/backends")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ApiResponse<LibraryDto> setMounts(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id,
                                             @Valid @RequestBody SetMountsRequest request) {
        return ApiResponse.ok(libraryService.setMounts(id, request.backendIds(), user.id()));
    }
}