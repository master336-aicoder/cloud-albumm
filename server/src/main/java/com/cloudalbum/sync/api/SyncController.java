package com.cloudalbum.sync.api;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.sync.service.SsePublisher;
import com.cloudalbum.sync.service.SyncPushService;
import com.cloudalbum.sync.service.SyncQueryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.cloudalbum.common.security.CurrentUser;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class SyncController {

    private final SyncQueryService syncQueryService;
    private final SyncPushService syncPushService;
    private final SsePublisher ssePublisher;

    @GetMapping("/sync/changes")
    public ApiResponse<ChangeFeedDto> changes(@RequestParam(defaultValue = "0") long since,
                                              @RequestParam(defaultValue = "500") int limit) {
        return ApiResponse.ok(syncQueryService.changes(since, limit));
    }

    @PostMapping("/sync/push")
    public ApiResponse<SyncDtos.PushResponse> push(@AuthenticationPrincipal CurrentUser user,
                                                   @Valid @RequestBody(required = false) List<SyncDtos.PushOperation> operations) {
        return ApiResponse.ok(syncPushService.push(user.id(), operations));
    }

    @GetMapping(value = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events() {
        return ssePublisher.subscribe();
    }
}