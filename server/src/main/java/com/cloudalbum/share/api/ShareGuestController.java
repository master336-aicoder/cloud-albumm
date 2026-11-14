package com.cloudalbum.share.api;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.api.CursorPage;
import com.cloudalbum.library.api.TimelineItemDto;
import com.cloudalbum.share.service.ShareGuestService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 匿名访客分享端点（SecurityConfig 已放行 /s/**）。 */
@RestController
@RequestMapping("/api/v1/s")
@RequiredArgsConstructor
public class ShareGuestController {

    private final ShareGuestService guestService;

    @GetMapping("/{token}")
    public ApiResponse<ShareDtos.ShareMeta> meta(@PathVariable String token,
                                                 @RequestHeader(value = "User-Agent", required = false) String userAgent,
                                                 HttpServletRequest request) {
        return ApiResponse.ok(guestService.meta(token, request.getRemoteAddr(), userAgent));
    }

    @PostMapping("/{token}:unlock")
    public ApiResponse<ShareDtos.UnlockResponse> unlock(@PathVariable String token,
                                                        @Valid @RequestBody ShareDtos.UnlockRequest body,
                                                        @RequestHeader(value = "User-Agent", required = false) String userAgent,
                                                        HttpServletRequest request) {
        return ApiResponse.ok(guestService.unlock(token, body.password(), request.getRemoteAddr(), userAgent));
    }

    @GetMapping("/{token}/items")
    public ApiResponse<CursorPage<TimelineItemDto>> items(@PathVariable String token,
                                                          @CookieValue(value = "share_session", required = false) String cookie,
                                                          @RequestHeader(value = "X-Share-Session", required = false) String header,
                                                          @RequestParam(required = false) String share_session,
                                                          @RequestParam(required = false) String cursor,
                                                          @RequestParam(defaultValue = "60") int limit) {
        return ApiResponse.ok(guestService.items(token, session(cookie, header, share_session), cursor, limit));
    }

    @GetMapping("/{token}/assets/{id}/thumb")
    public ResponseEntity<Object> thumb(@PathVariable String token, @PathVariable Long id,
                                        @RequestParam(defaultValue = "s") String size,
                                        @CookieValue(value = "share_session", required = false) String cookie,
                                        @RequestHeader(value = "X-Share-Session", required = false) String header,
                                        @RequestParam(required = false) String share_session) {
        return guestService.thumb(token, session(cookie, header, share_session), id, size);
    }

    @GetMapping("/{token}/assets/{id}/content")
    public ResponseEntity<Object> content(@PathVariable String token, @PathVariable Long id,
                                          @RequestHeader(value = "Range", required = false) String range,
                                          @CookieValue(value = "share_session", required = false) String cookie,
                                          @RequestHeader(value = "X-Share-Session", required = false) String header,
                                          @RequestParam(required = false) String share_session,
                                          @RequestHeader(value = "User-Agent", required = false) String userAgent,
                                          HttpServletRequest request) {
        return guestService.content(token, session(cookie, header, share_session), id, range, false,
                request.getRemoteAddr(), userAgent);
    }

    @GetMapping("/{token}/assets/{id}/download")
    public ResponseEntity<Object> download(@PathVariable String token, @PathVariable Long id,
                                           @RequestHeader(value = "Range", required = false) String range,
                                           @CookieValue(value = "share_session", required = false) String cookie,
                                           @RequestHeader(value = "X-Share-Session", required = false) String header,
                                           @RequestParam(required = false) String share_session,
                                           @RequestHeader(value = "User-Agent", required = false) String userAgent,
                                           HttpServletRequest request) {
        return guestService.content(token, session(cookie, header, share_session), id, range, true,
                request.getRemoteAddr(), userAgent);
    }

    @PostMapping("/{token}/uploads")
    public ApiResponse<ShareDtos.CollectionUploadResponse> upload(@PathVariable String token,
                                                                  @Valid @RequestBody ShareDtos.CollectionUploadRequest request) {
        return ApiResponse.ok(guestService.collectionUpload(token, request));
    }

    private String session(String cookie, String header, String param) {
        if (cookie != null && !cookie.isBlank()) {
            return cookie;
        }
        if (header != null && !header.isBlank()) {
            return header;
        }
        return param;
    }
}