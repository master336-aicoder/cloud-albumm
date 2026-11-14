package com.cloudalbum.system.api;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.api.PageResult;
import com.cloudalbum.system.service.TaskService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/tasks")
@RequiredArgsConstructor
public class TaskController {

    private final TaskService taskService;

    @GetMapping
    public ApiResponse<PageResult<TaskDto>> list(@RequestParam(required = false) String status,
                                                 @RequestParam(required = false) String type,
                                                 @RequestParam(defaultValue = "1") int page,
                                                 @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(taskService.list(status, type, page, size));
    }

    @GetMapping("/{id}")
    public ApiResponse<TaskDto> get(@PathVariable Long id) {
        return ApiResponse.ok(taskService.get(id));
    }

    @PostMapping({"/{id}:cancel", "/{id}/cancel"})
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ApiResponse<TaskDto> cancel(@PathVariable Long id) {
        return ApiResponse.ok(taskService.cancel(id));
    }

    @PostMapping({"/{id}:retry", "/{id}/retry"})
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ApiResponse<TaskDto> retry(@PathVariable Long id) {
        return ApiResponse.ok(taskService.retry(id));
    }

    @GetMapping("/{id}/logs")
    public ApiResponse<List<String>> logs(@PathVariable Long id,
                                          @RequestParam(defaultValue = "200") int tail) {
        return ApiResponse.ok(taskService.logs(id, tail));
    }
}