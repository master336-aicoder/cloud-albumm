package com.cloudalbum.common.task;

import java.util.Optional;

/**
 * 任务提交端：业务模块只依赖本接口，具体引擎由 system 模块实现。
 */
public interface TaskSubmitter {

    TaskRef submit(TaskSpec spec);

    /** 是否存在排队/运行/可恢复的任务，用于业务状态（如媒体库 SCANNING）自校准。 */
    boolean hasActiveTask(Long libraryId, TaskType type);

    /** 按幂等键只读查询既有任务；默认无命中，具体实现可覆盖。 */
    default Optional<TaskRef> findByIdempotencyKey(String key) {
        return Optional.empty();
    }

    /** 取消指定类型的任务；默认不支持，具体实现可覆盖。 */
    default void cancelTask(Long taskId, TaskType type) {
        throw new UnsupportedOperationException("cancel not supported");
    }

    record TaskRef(Long taskId, String status) {
    }
}