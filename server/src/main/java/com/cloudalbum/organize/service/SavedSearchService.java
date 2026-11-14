package com.cloudalbum.organize.service;

import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.organize.api.OrgDtos;
import com.cloudalbum.organize.domain.SavedSearch;
import com.cloudalbum.organize.repository.SavedSearchRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SavedSearchService {

    private final SavedSearchRepository repository;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher events;

    public List<OrgDtos.SavedSearchItem> list(Long userId) {
        return repository.findByUserIdOrderByIdAsc(userId).stream()
                .map(s -> new OrgDtos.SavedSearchItem(s.getId(), s.getName(), read(s.getQueryJson()),
                        s.getCreatedAt()))
                .toList();
    }

    @Transactional
    public OrgDtos.SavedSearchItem save(Long userId, OrgDtos.SavedSearchRequest request) {
        SavedSearch saved = repository.findByUserIdAndName(userId, request.name().trim())
                .orElseGet(SavedSearch::new);
        saved.setUserId(userId);
        saved.setName(request.name().trim());
        try {
            saved.setQueryJson(objectMapper.writeValueAsString(request.query()));
        } catch (Exception e) {
            throw new BizException(ErrorCode.COM_002, "query 非法");
        }
        saved = repository.save(saved);
        events.publishEvent(AuditEvent.of(userId, "SAVED_SEARCH_SAVE", "SAVED_SEARCH", saved.getId()));
        return new OrgDtos.SavedSearchItem(saved.getId(), saved.getName(), request.query(), saved.getCreatedAt());
    }

    @Transactional
    public void delete(Long userId, Long id) {
        SavedSearch saved = repository.findById(id)
                .filter(s -> s.getUserId().equals(userId))
                .orElseThrow(() -> new BizException(ErrorCode.COM_005, "保存搜索不存在"));
        repository.delete(saved);
    }

    private Map<String, Object> read(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            return Map.of();
        }
    }
}