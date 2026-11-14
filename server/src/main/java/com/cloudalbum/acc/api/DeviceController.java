package com.cloudalbum.acc.api;

import com.cloudalbum.acc.service.DeviceService;
import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.security.CurrentUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class DeviceController {

    private final DeviceService deviceService;

    @PostMapping("/device-pairings")
    public ResponseEntity<ApiResponse<DeviceDtos.PairingCodeResponse>> create(
            @AuthenticationPrincipal CurrentUser user,
            @RequestBody(required = false) DeviceDtos.CreatePairingRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(deviceService.createPairing(user.id(), request)));
    }

    @GetMapping("/device-pairings")
    public ApiResponse<List<DeviceDtos.DeviceDto>> list(@AuthenticationPrincipal CurrentUser user) {
        List<DeviceDtos.DeviceDto> items = user.isAdminLike()
                ? deviceService.listAll() : deviceService.list(user.id());
        return ApiResponse.ok(items);
    }

    @DeleteMapping("/device-pairings/{id}")
    public ApiResponse<Void> revoke(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id) {
        deviceService.revoke(id, user.id(), user.isAdminLike());
        return ApiResponse.ok();
    }

    @PostMapping("/client:pair")
    public ApiResponse<DeviceDtos.PairResponse> pair(@Valid @RequestBody DeviceDtos.PairRequest request,
                                                     jakarta.servlet.http.HttpServletRequest http) {
        return ApiResponse.ok(deviceService.pair(request, http.getRemoteAddr(),
                http.getHeader("User-Agent")));
    }

    @PostMapping("/client/refresh")
    public ApiResponse<DeviceDtos.PairResponse> refresh(@Valid @RequestBody DeviceDtos.RefreshRequest request,
                                                        jakarta.servlet.http.HttpServletRequest http) {
        return ApiResponse.ok(deviceService.refresh(request.refreshToken(), http.getRemoteAddr()));
    }
}