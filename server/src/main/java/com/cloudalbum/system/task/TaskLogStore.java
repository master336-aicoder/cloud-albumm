package com.cloudalbum.system.task;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 任务日志：每任务保留最近 1000 行（内存环形缓冲）。
 */
@Component
public class TaskLogStore {

    private static final int MAX_LINES = 1_000;
    private final Map<Long, Deque<String>> logs = new ConcurrentHashMap<>();

    public void add(Long taskId, String message) {
        Deque<String> deque = logs.computeIfAbsent(taskId, id -> new ArrayDeque<>());
        synchronized (deque) {
            deque.addLast("[" + Instant.now() + "] " + message);
            while (deque.size() > MAX_LINES) {
                deque.removeFirst();
            }
        }
    }

    public List<String> tail(Long taskId, int count) {
        Deque<String> deque = logs.get(taskId);
        if (deque == null) {
            return List.of();
        }
        synchronized (deque) {
            int skip = Math.max(0, deque.size() - Math.min(count, MAX_LINES));
            return deque.stream().skip(skip).toList();
        }
    }

    public void clear(Long taskId) {
        logs.remove(taskId);
    }
}