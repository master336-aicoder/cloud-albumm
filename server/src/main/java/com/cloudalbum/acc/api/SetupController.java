package com.cloudalbum.acc.api;

import com.cloudalbum.acc.service.SetupService;
import com.cloudalbum.common.api.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class SetupController {

    private final SetupService setupService;

    @GetMapping("/setup/status")
    public ApiResponse<SetupStatusResponse> status() {
        return ApiResponse.ok(setupService.status());
    }

    @PostMapping("/setup")
    public ResponseEntity<ApiResponse<SetupResponse>> initialize(@Valid @RequestBody SetupRequest request,
                                                                HttpServletRequest http) {
        SetupService.SetupResult result = setupService.initialize(request, clientIp(http), http.getHeader("User-Agent"));
        ResponseCookie cookie = ResponseCookie.from(AuthController.REFRESH_COOKIE, result.tokens().refreshToken())
                .httpOnly(true).secure(http.isSecure()).sameSite("Lax").path("/api/v1/auth")
                .maxAge(Duration.ofSeconds(result.tokens().expiresIn())).build();
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(ApiResponse.ok(new SetupResponse(result.tokens().accessToken(),
                        result.tokens().expiresIn(), result.user())));
    }

    private String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        return forwarded != null && !forwarded.isBlank() ? forwarded.split(",")[0].trim() : request.getRemoteAddr();
    }
}