package com.cloudalbum.system.api;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.api.PageResult;
import com.cloudalbum.common.security.CurrentUser;
import com.cloudalbum.system.diagnostics.SystemComponentsDtos;
import com.cloudalbum.system.diagnostics.SystemComponentsService;
import com.cloudalbum.system.service.ConfigService;
import com.cloudalbum.system.service.SystemService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class SystemController {

    private final SystemService systemService;
    private final ConfigService configService;
    private final SystemComponentsService componentsService;

    @GetMapping("/system/metrics/summary")
    public ApiResponse<Map<String, Object>> summary() {
        return ApiResponse.ok(systemService.summary());
    }

    @GetMapping("/system/info")
    public ApiResponse<Map<String, Object>> info() {
        return ApiResponse.ok(Map.of("name", "CloudAlbum", "version", AppVersion.CURRENT, "runtime", "H2 in-memory"));
    }

    @GetMapping("/system/components")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN')")
    public ApiResponse<SystemComponentsDtos.SystemComponents> components() {
        return ApiResponse.ok(componentsService.probe());
    }

    @GetMapping("/audit-logs")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN')")
    public ApiResponse<PageResult<AuditLogDto>> auditLogs(@RequestParam(defaultValue = "1") int page,
                                                          @RequestParam(defaultValue = "20") int size,
                                                          @RequestParam(required = false) Long actorId,
                                                          @RequestParam(required = false) String action,
                                                          @RequestParam(required = false) String targetType,
                                                          @RequestParam(required = false) java.time.Instant from,
                                                          @RequestParam(required = false) java.time.Instant to) {
        return ApiResponse.ok(systemService.auditLogs(actorId, action, targetType, from, to, page, size));
    }

    @GetMapping("/configs")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN')")
    public ApiResponse<List<ConfigItemDto>> configs() {
        return ApiResponse.ok(configService.list());
    }

    @PutMapping("/configs")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN')")
    public ApiResponse<List<ConfigItemDto>> updateConfigs(@AuthenticationPrincipal CurrentUser user,
                                                          @RequestBody Map<String, String> values) {
        return ApiResponse.ok(configService.update(values, user.id()));
    }
}