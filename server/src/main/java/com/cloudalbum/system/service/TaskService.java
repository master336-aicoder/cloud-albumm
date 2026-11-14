package com.cloudalbum.system.service;

import com.cloudalbum.common.api.PageResult;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.task.TaskStatus;
import com.cloudalbum.common.task.TaskType;
import com.cloudalbum.system.api.TaskDto;
import com.cloudalbum.system.domain.TaskEntity;
import com.cloudalbum.system.repository.TaskRepository;
import com.cloudalbum.system.task.InMemoryTaskEngine;
import com.cloudalbum.system.task.TaskLogStore;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class TaskService {

    private final TaskRepository taskRepository;
    private final InMemoryTaskEngine taskEngine;
    private final TaskLogStore logStore;

    public PageResult<TaskDto> list(String status, String type, int page, int size) {
        int pageNumber = Math.max(1, page);
        int pageSize = Math.min(Math.max(1, size), 100);
        PageRequest pageable = PageRequest.of(pageNumber - 1, pageSize, Sort.by(Sort.Direction.DESC, "id"));
        Page<TaskEntity> result;
        TaskStatus st = parseStatus(status);
        TaskType ty = parseType(type);
        if (st != null && ty != null) {
            result = taskRepository.findByStatusAndTypeOrderByIdDesc(st, ty, pageable);
        } else if (st != null) {
            result = taskRepository.findByStatusOrderByIdDesc(st, pageable);
        } else if (ty != null) {
            result = taskRepository.findByTypeOrderByIdDesc(ty, pageable);
        } else {
            result = taskRepository.findAllByOrderByIdDesc(pageable);
        }
        return new PageResult<>(result.getContent().stream().map(this::toDto).toList(),
                result.getTotalElements(), pageNumber, pageSize, result.hasNext());
    }

    public TaskDto get(Long id) {
        return toDto(find(id));
    }

    public TaskDto cancel(Long id) {
        return toDto(taskEngine.cancel(id));
    }

    public TaskDto retry(Long id) {
        return toDto(taskEngine.retry(id));
    }

    public List<String> logs(Long id, int tail) {
        find(id);
        return logStore.tail(id, Math.min(Math.max(tail, 1), 1000));
    }

    private TaskEntity find(Long id) {
        return taskRepository.findById(id).orElseThrow(() -> new BizException(ErrorCode.SYS_001));
    }

    private TaskDto toDto(TaskEntity task) {
        return new TaskDto(task.getId(), task.getType().name(), task.getStatus().name(),
                task.getProgress(), task.getTotalUnits(), task.getDoneUnits(), task.getAttempt(),
                task.getLastError(), task.getLibraryId(), task.getBackendId(),
                task.getCreatedAt(), task.getStartedAt(), task.getFinishedAt());
    }

    private TaskStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return TaskStatus.valueOf(status.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.COM_002, "任务状态非法");
        }
    }

    private TaskType parseType(String type) {
        if (type == null || type.isBlank()) {
            return null;
        }
        try {
            return TaskType.valueOf(type.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.COM_002, "任务类型非法");
        }
    }
}