package com.cloudalbum.common.task;

/**
 * 任务提交端口：业务模块只依赖本接口，具体引擎由 system 模块实现。
 */
public interface TaskSubmitter {

    TaskRef submit(TaskSpec spec);

    record TaskRef(Long taskId, String status) {
    }
}