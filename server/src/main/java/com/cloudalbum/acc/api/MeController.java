package com.cloudalbum.acc.api;

import com.cloudalbum.acc.service.AuthService;
import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.security.CurrentUser;
import com.cloudalbum.common.security.SessionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class MeController {

    private final AuthService authService;
    private final SessionService sessionService;

    @GetMapping
    public ApiResponse<UserDto> me(@AuthenticationPrincipal CurrentUser user) {
        return ApiResponse.ok(authService.me(user.id()));
    }

    @PatchMapping
    public ApiResponse<UserDto> update(@AuthenticationPrincipal CurrentUser user,
                                       @Valid @RequestBody UpdateProfileRequest request) {
        return ApiResponse.ok(authService.updateProfile(user.id(), request));
    }

    @GetMapping("/sessions")
    public ApiResponse<List<SessionDto>> sessions(@AuthenticationPrincipal CurrentUser user) {
        List<SessionDto> items = sessionService.list(user.id()).stream()
                .map(s -> new SessionDto(s.id(), s.maskedIp(), s.userAgent(), s.createdAt(), s.lastSeenAt(),
                        s.id().equals(user.sessionId())))
                .toList();
        return ApiResponse.ok(items);
    }

    @DeleteMapping("/sessions/{id}")
    public ApiResponse<Void> revoke(@AuthenticationPrincipal CurrentUser user, @PathVariable String id) {
        SessionService.SessionInfo info = sessionService.find(id)
                .orElseThrow(() -> new BizException(ErrorCode.COM_005, "会话不存在"));
        if (!info.userId().equals(user.id())) {
            throw new BizException(ErrorCode.COM_004);
        }
        sessionService.revoke(id);
        return ApiResponse.ok();
    }

    @DeleteMapping("/sessions")
    public ApiResponse<Void> revokeOthers(@AuthenticationPrincipal CurrentUser user) {
        sessionService.revokeAllExcept(user.id(), user.sessionId());
        return ApiResponse.ok();
    }
}