package com.cloudalbum.ai.face;

import com.cloudalbum.common.event.AuditEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 人脸安装/重载审计：detail 只允许动作、状态、分类、耗时与脱敏来源 ID。 */
@Component
@RequiredArgsConstructor
public class FaceAuditPublisher {

    private final ApplicationEventPublisher publisher;

    public void installSubmit(Long actorId, Long taskId, String sourceId) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("sourceId", safeSource(sourceId));
        publish(actorId, "FACE_MODEL_INSTALL_SUBMIT", taskId, detail);
    }

    public void installResult(Long actorId, Long taskId, String status, String category) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("status", status);
        if (category != null && !category.isBlank()) {
            detail.put("category", category);
        }
        publish(actorId, "FACE_MODEL_INSTALL_RESULT", taskId, detail);
    }

    public void reload(Long actorId, String result, long elapsedMs) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("reloadResult", result);
        detail.put("durationMs", elapsedMs);
        publish(actorId, "FACE_ENGINE_RELOAD", null, detail);
    }

    private void publish(Long actorId, String action, Long targetId, Map<String, Object> detail) {
        try {
            publisher.publishEvent(new AuditEvent(actorId, action, "FACE_MODEL", targetId, detail, null));
        } catch (Exception ignored) {
            // best-effort：审计失败不阻断业务
        }
    }

    private static String safeSource(String sourceId) {
        if (sourceId == null || sourceId.isBlank()) {
            return "configured";
        }
        return sourceId.replaceAll("[^A-Za-z0-9_-]", "");
    }
}