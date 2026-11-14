package com.cloudalbum.ai.service;

import com.cloudalbum.ai.spi.AiProvider;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.task.TaskSpec;
import com.cloudalbum.common.task.TaskSubmitter;
import com.cloudalbum.common.task.TaskType;
import com.cloudalbum.library.repository.LibraryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class AiService {

    private final AiProvider provider;
    private final TaskSubmitter taskSubmitter;
    private final LibraryRepository libraryRepository;

    public Map<String, Object> analyze(Long userId, Long libraryId, List<String> kinds) {
        if (libraryId == null) {
            throw new BizException(ErrorCode.COM_002, "libraryId 不能为空");
        }
        libraryRepository.findById(libraryId).orElseThrow(() -> new BizException(ErrorCode.LIB_001));
        List<String> normalized = (kinds == null ? List.of("FACE", "SCENE", "CLIP") : kinds).stream()
                .map(k -> k.toUpperCase(Locale.ROOT))
                .filter(k -> List.of("FACE", "SCENE", "CLIP").contains(k))
                .toList();
        if (normalized.isEmpty()) {
            throw new BizException(ErrorCode.COM_002, "kinds 非法");
        }
        var ref = taskSubmitter.submit(TaskSpec.of(TaskType.AI_ANALYZE, libraryId, null,
                Map.of("kinds", normalized), "ai:" + libraryId + ":" + String.join(",", normalized), userId));
        return Map.of("taskId", ref.taskId(), "status", ref.status(), "provider", provider.name(),
                "available", provider.available());
    }

    public Map<String, Object> search(String q) {
        if (!provider.available()) {
            throw new BizException(ErrorCode.COM_006, "AI 索引未启用（NoopAiProvider）");
        }
        return Map.of("items", List.of(), "score", 0);
    }
}