package com.cloudalbum.common.task;

/**
 * 任务处理器：实现类注册为 Spring Bean 即可被引擎发现。
 */
public interface TaskHandler {

    TaskType type();

    void handle(TaskContext context) throws Exception;
}