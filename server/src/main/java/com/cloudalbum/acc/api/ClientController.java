package com.cloudalbum.acc.api;

import com.cloudalbum.acc.service.DeviceService;
import com.cloudalbum.common.api.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 客户端能力与协议版本协商（CLT-02）。 */
@RestController
@RequestMapping("/api/v1/client")
@RequiredArgsConstructor
public class ClientController {

    private final DeviceService deviceService;

    @GetMapping("/capabilities")
    public ApiResponse<DeviceDtos.CapabilitiesResponse> capabilities() {
        return ApiResponse.ok(deviceService.capabilities());
    }
}