package com.cloudalbum.common.task;

/**
 * 任务提交端：业务模块只依赖本接口，具体引擎由 system 模块实现。
 */
public interface TaskSubmitter {

    TaskRef submit(TaskSpec spec);

    /** 是否存在排队/运行/可恢复的任务，用于业务状态（如媒体库 SCANNING）自校准。 */
    boolean hasActiveTask(Long libraryId, TaskType type);

    record TaskRef(Long taskId, String status) {
    }
}