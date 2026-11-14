package com.cloudalbum.sync.service;

import com.cloudalbum.sync.domain.ChangeLog;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * SSE 推送：断线由客户端带 Last-Event-ID 重新拉取；多实例时替换为 Redis Pub/Sub。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SsePublisher {

    private final Set<SseEmitter> emitters = new CopyOnWriteArraySet<>();
    private final ObjectMapper objectMapper;

    public SseEmitter subscribe() {
        SseEmitter emitter = new SseEmitter(300_000L);
        emitters.add(emitter);
        emitter.onCompletion(() -> emitters.remove(emitter));
        emitter.onTimeout(() -> emitters.remove(emitter));
        emitter.onError(e -> emitters.remove(emitter));
        try {
            emitter.send(SseEmitter.event().comment("connected"));
        } catch (IOException e) {
            emitters.remove(emitter);
        }
        return emitter;
    }

    public void publish(ChangeLog change) {
        if (emitters.isEmpty()) {
            return;
        }
        try {
            Map<String, Object> data = Map.of(
                    "seq", change.getSeq(),
                    "type", change.getEntityType(),
                    "id", change.getEntityId(),
                    "op", change.getOp());
            String json = objectMapper.writeValueAsString(data);
            for (SseEmitter emitter : emitters) {
                try {
                    emitter.send(SseEmitter.event().id(String.valueOf(change.getSeq()))
                            .name(change.getEntityType().toLowerCase())
                            .data(json, MediaType.APPLICATION_JSON));
                } catch (Exception e) {
                    emitters.remove(emitter);
                }
            }
        } catch (Exception e) {
            log.debug("sse publish failed: {}", e.getMessage());
        }
    }

    public void publishTask(Long taskId, String type, int progress, String status) {
        if (emitters.isEmpty()) {
            return;
        }
        String json = "{\"taskId\":" + taskId + ",\"type\":\"" + type + "\",\"progress\":" + progress
                + ",\"status\":\"" + status + "\"}";
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().name("task").data(json, MediaType.APPLICATION_JSON));
            } catch (Exception e) {
                emitters.remove(emitter);
            }
        }
    }

    @Scheduled(fixedRate = 25_000)
    public void keepAlive() {
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().comment("keepalive"));
            } catch (Exception e) {
                emitters.remove(emitter);
            }
        }
    }
}