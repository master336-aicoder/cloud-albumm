package com.cloudalbum.ai.service;

import com.cloudalbum.common.task.TaskContext;
import com.cloudalbum.common.task.TaskHandler;
import com.cloudalbum.common.task.TaskType;
import com.cloudalbum.library.domain.AssetStatus;
import com.cloudalbum.library.repository.AssetRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** AI 分析任务：V0.1 为 Noop 占位，仅遍历资产并记录种类。 */
@Component
@RequiredArgsConstructor
public class AiAnalyzeTaskHandler implements TaskHandler {

    private final AssetRepository assetRepository;
    private final AiProviderHolder providerHolder;

    @Override
    public TaskType type() {
        return TaskType.AI_ANALYZE;
    }

    @Override
    public void handle(TaskContext context) {
        long total = assetRepository.countByLibraryIdAndStatus(context.libraryId(), AssetStatus.ACTIVE);
        context.log("ai analyze queued kinds=" + context.payload().getOrDefault("kinds", java.util.List.of())
                + ", provider=" + providerHolder.provider().name() + ", assets=" + total);
        context.progress(100, total, total);
    }

    @Component
    @RequiredArgsConstructor
    public static class AiProviderHolder {
        private final com.cloudalbum.ai.spi.AiProvider provider;

        public com.cloudalbum.ai.spi.AiProvider provider() {
            return provider;
        }
    }
}