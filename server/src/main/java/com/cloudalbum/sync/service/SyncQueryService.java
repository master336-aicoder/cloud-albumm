package com.cloudalbum.sync.service;

import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.sync.api.ChangeFeedDto;
import com.cloudalbum.sync.api.ChangeItemDto;
import com.cloudalbum.sync.repository.ChangeLogRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SyncQueryService {

    private final ChangeLogRepository changeLogRepository;
    private final ObjectMapper objectMapper;

    public ChangeFeedDto changes(long since, int limit) {
        if (since < 0) {
            throw new BizException(ErrorCode.SYN_001);
        }
        int size = Math.min(Math.max(limit, 1), 500);
        var page = changeLogRepository.findBySeqGreaterThanOrderBySeqAsc(since,
                PageRequest.of(0, size, Sort.by(Sort.Direction.ASC, "seq")));
        List<ChangeItemDto> items = page.getContent().stream()
                .map(change -> new ChangeItemDto(change.getSeq(), change.getEntityType(), change.getEntityId(),
                        change.getOp(), change.getOccurredAt(), readPayload(change.getPayloadJson())))
                .toList();
        long nextSeq = items.isEmpty() ? since : items.get(items.size() - 1).seq();
        return new ChangeFeedDto(items, nextSeq, page.hasNext(), false);
    }

    private Map<String, Object> readPayload(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {
            });
        } catch (Exception e) {
            return Map.of();
        }
    }
}