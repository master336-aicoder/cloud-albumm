package com.cloudalbum.system.task;

import com.cloudalbum.common.config.AppProperties;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.task.NonRetryableTaskException;
import com.cloudalbum.common.task.TaskContext;
import com.cloudalbum.common.task.TaskHandler;
import com.cloudalbum.common.task.TaskSpec;
import com.cloudalbum.common.task.TaskStatus;
import com.cloudalbum.common.task.TaskSubmitter;
import com.cloudalbum.common.task.TaskType;
import com.cloudalbum.system.domain.TaskEntity;
import com.cloudalbum.system.repository.TaskRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 进程内任务引擎：虚拟线程 + 有界队列 + 进度落库 + 幂等键 + 启动恢复。
 * 接口保持在 common.task，未来可替换 Redis Stream 实现。
 */
@Slf4j
@Component
public class InMemoryTaskEngine implements TaskSubmitter, ApplicationRunner {

    private final TaskRepository taskRepository;
    private final ObjectMapper objectMapper;
    private final AppProperties props;
    private final TaskLogStore logStore;
    private final List<TaskHandler> handlers;
    private final Map<TaskType, TaskHandler> handlerMap = new EnumMap<>(TaskType.class);
    private final BlockingQueue<Long> queue = new LinkedBlockingQueue<>();
    private final Map<Long, AtomicBoolean> cancelFlags = new ConcurrentHashMap<>();
    private ExecutorService executor;
    private volatile boolean running = true;

    public InMemoryTaskEngine(TaskRepository taskRepository, ObjectMapper objectMapper, AppProperties props,
                              TaskLogStore logStore, List<TaskHandler> handlers) {
        this.taskRepository = taskRepository;
        this.objectMapper = objectMapper;
        this.props = props;
        this.logStore = logStore;
        this.handlers = handlers;
    }

    @PostConstruct
    public void init() {
        handlers.forEach(handler -> handlerMap.put(handler.type(), handler));
        executor = Executors.newVirtualThreadPerTaskExecutor();
        for (int i = 0; i < Math.max(1, props.getTask().getWorkers()); i++) {
            executor.submit(this::workerLoop);
        }
        log.info("task engine started: workers={}, handlers={}", props.getTask().getWorkers(), handlerMap.keySet());
    }

    @PreDestroy
    public void shutdown() {
        running = false;
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    @Override
    public TaskRef submit(TaskSpec spec) {
        if (spec.idempotencyKey() != null && !spec.idempotencyKey().isBlank()) {
            TaskEntity existing = taskRepository.findByIdempotencyKey(spec.idempotencyKey()).orElse(null);
            if (existing != null) {
                return new TaskRef(existing.getId(), existing.getStatus().name());
            }
        }
        TaskEntity task = new TaskEntity();
        task.setType(spec.type());
        task.setStatus(TaskStatus.QUEUED);
        task.setLibraryId(spec.libraryId());
        task.setBackendId(spec.backendId());
        task.setPayloadJson(writeJson(spec.payload()));
        task.setCursorJson(spec.cursorJson());
        task.setIdempotencyKey(spec.idempotencyKey());
        task.setCreatedBy(spec.createdBy());
        try {
            task = taskRepository.save(task);
        } catch (DataIntegrityViolationException e) {
            TaskEntity existing = taskRepository.findByIdempotencyKey(spec.idempotencyKey()).orElse(null);
            if (existing != null) {
                return new TaskRef(existing.getId(), existing.getStatus().name());
            }
            throw e;
        }
        enqueue(task.getId());
        return new TaskRef(task.getId(), task.getStatus().name());
    }

    @Override
    public boolean hasActiveTask(Long libraryId, TaskType type) {
        return !taskRepository.findByLibraryIdAndTypeAndStatusIn(libraryId, type,
                List.of(TaskStatus.QUEUED, TaskStatus.RUNNING, TaskStatus.RESUMABLE)).isEmpty();
    }

    @Override
    public Optional<TaskRef> findByIdempotencyKey(String key) {
        return taskRepository.findByIdempotencyKey(key)
                .map(task -> new TaskRef(task.getId(), task.getStatus().name()));
    }

    @Override
    public void cancelTask(Long taskId, TaskType type) {
        TaskEntity task = taskRepository.findById(taskId)
                .orElseThrow(() -> new BizException(ErrorCode.SYS_001));
        if (task.getType() != type) {
            throw new BizException(ErrorCode.SYS_002, "任务类型不匹配");
        }
        cancel(taskId);
    }

    /** 只读快照：不改变 worker 循环与队列语义。 */
    public TaskEngineStats stats() {
        return new TaskEngineStats(
                props.getTask().getWorkers(),
                queue.size(),
                taskRepository.countByStatus(TaskStatus.RUNNING),
                taskRepository.countByStatus(TaskStatus.FAILED),
                props.getTask().getMaxAttempts(),
                running);
    }

    @Transactional
    public TaskEntity cancel(Long taskId) {
        TaskEntity task = taskRepository.findById(taskId)
                .orElseThrow(() -> new BizException(ErrorCode.SYS_001));
        if (task.getStatus().terminal()) {
            throw new BizException(ErrorCode.SYS_002);
        }
        cancelFlags.computeIfAbsent(taskId, id -> new AtomicBoolean(true)).set(true);
        task.setStatus(TaskStatus.CANCELLED);
        task.setFinishedAt(Instant.now());
        return taskRepository.save(task);
    }

    @Transactional
    public TaskEntity retry(Long taskId) {
        TaskEntity task = taskRepository.findById(taskId)
                .orElseThrow(() -> new BizException(ErrorCode.SYS_001));
        if (task.getStatus() != TaskStatus.FAILED && task.getStatus() != TaskStatus.RESUMABLE) {
            throw new BizException(ErrorCode.SYS_002);
        }
        task.setStatus(TaskStatus.QUEUED);
        task.setAttempt(0);
        task.setLastError(null);
        task.setFinishedAt(null);
        task = taskRepository.save(task);
        enqueue(taskId);
        return task;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<TaskEntity> interrupted = taskRepository.findByStatusInOrderByIdAsc(
                List.of(TaskStatus.RUNNING, TaskStatus.RESUMABLE));
        for (TaskEntity task : interrupted) {
            if (task.getStatus() == TaskStatus.RUNNING) {
                task.setStatus(TaskStatus.RESUMABLE);
                taskRepository.save(task);
            }
            queue.offer(task.getId());
            log.info("task recovered: id={} type={}", task.getId(), task.getType());
        }
    }

    /**
     * 事务内提交的任务必须等事务提交后再入队，否则 worker 读取不到任务记录，任务会永久停留在 QUEUED。
     */
    private void enqueue(Long taskId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()
                && TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    queue.offer(taskId);
                }
            });
        } else {
            queue.offer(taskId);
        }
    }

    private void workerLoop() {
        while (running) {
            try {
                Long taskId = queue.take();
                execute(taskId);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                log.error("worker loop error", e);
            }
        }
    }

    private void execute(Long taskId) {
        TaskEntity task = taskRepository.findById(taskId).orElse(null);
        if (task == null || task.getStatus() == TaskStatus.CANCELLED) {
            return;
        }
        task.setStatus(TaskStatus.RUNNING);
        task.setStartedAt(Instant.now());
        task.setAttempt(task.getAttempt() + 1);
        task.setLastError(null);
        task = taskRepository.save(task);
        Long finalId = task.getId();
        AtomicBoolean cancelled = cancelFlags.computeIfAbsent(finalId, id -> new AtomicBoolean(false));

        TaskHandler handler = handlerMap.get(task.getType());
        if (handler == null) {
            fail(task, "no handler for type " + task.getType(), false);
            cancelFlags.remove(finalId);
            return;
        }

        TaskContext context = new TaskContext(finalId, task.getType(), task.getLibraryId(), task.getBackendId(),
                readPayload(task.getPayloadJson()),
                (percent, done, total) -> updateProgress(finalId, percent, done, total),
                cancelled::get,
                message -> {
                    logStore.add(finalId, message);
                    log.debug("task {}: {}", finalId, message);
                });
        logStore.add(finalId, "started " + task.getType());
        try {
            handler.handle(context);
            TaskEntity latest = taskRepository.findById(finalId).orElse(task);
            if (cancelled.get() || latest.getStatus() == TaskStatus.CANCELLED) {
                latest.setStatus(TaskStatus.CANCELLED);
                latest.setFinishedAt(Instant.now());
                taskRepository.save(latest);
                logStore.add(finalId, "cancelled");
            } else {
                latest.setStatus(TaskStatus.SUCCEEDED);
                latest.setProgress(100);
                latest.setFinishedAt(Instant.now());
                taskRepository.save(latest);
                logStore.add(finalId, "succeeded");
            }
        } catch (Exception e) {
            log.warn("task failed id={} type={}", finalId, task.getType(), e);
            boolean retryable = !(e instanceof NonRetryableTaskException);
            fail(taskRepository.findById(finalId).orElse(task), e.getMessage(), retryable);
        } finally {
            cancelFlags.remove(finalId);
        }
    }

    private void fail(TaskEntity task, String message, boolean retryable) {
        task.setLastError(truncate(message == null ? "unknown error" : message, 1000));
        if (retryable && task.getAttempt() < props.getTask().getMaxAttempts()) {
            task.setStatus(TaskStatus.RESUMABLE);
            taskRepository.save(task);
            Long id = task.getId();
            executor.submit(() -> {
                try {
                    TimeUnit.SECONDS.sleep(1);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
                queue.offer(id);
            });
            logStore.add(task.getId(), "failed, will retry: " + task.getLastError());
        } else {
            task.setStatus(TaskStatus.FAILED);
            task.setFinishedAt(Instant.now());
            taskRepository.save(task);
            logStore.add(task.getId(), "failed: " + task.getLastError());
        }
    }

    private void updateProgress(Long taskId, int percent, long done, long total) {
        TaskEntity task = taskRepository.findById(taskId).orElse(null);
        if (task == null) {
            return;
        }
        if (percent >= 0) {
            task.setProgress(Math.min(percent, 100));
        }
        task.setDoneUnits(done);
        if (total > 0) {
            task.setTotalUnits(total);
        }
        taskRepository.save(task);
    }

    private Map<String, Object> readPayload(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {
            });
        } catch (Exception e) {
            return Map.of();
        }
    }

    private String writeJson(Map<String, Object> value) {
        try {
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (Exception e) {
            return "{}";
        }
    }

    private String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}