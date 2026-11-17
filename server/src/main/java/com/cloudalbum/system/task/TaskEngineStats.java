package com.cloudalbum.system.task;

/** 任务引擎只读快照。 */
public record TaskEngineStats(int workers, int queued, long running, long failed, int maxAttempts,
                              boolean runningFlag) {
}