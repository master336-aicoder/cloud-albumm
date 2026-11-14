package com.cloudalbum.library.service;

import com.cloudalbum.common.api.PageResult;
import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.library.api.LibraryOpsDtos;
import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.domain.AssetStatus;
import com.cloudalbum.library.repository.AssetRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class MissingService {

    private final AssetRepository assetRepository;
    private final ApplicationEventPublisher events;

    public PageResult<LibraryOpsDtos.MissingItem> missing(Long libraryId, int page, int size) {
        int pageNumber = Math.max(1, page);
        int pageSize = Math.min(Math.max(1, size), 100);
        var result = assetRepository.findMissing(libraryId, AssetStatus.MISSING,
                PageRequest.of(pageNumber - 1, pageSize));
        List<LibraryOpsDtos.MissingItem> items = result.getContent().stream()
                .map(a -> new LibraryOpsDtos.MissingItem(a.getId(), a.getTakenAt(), a.getWidth(), a.getHeight(),
                        a.isVideo() ? "video" : "image",
                        "/api/v1/assets/" + a.getId() + "/thumb?size=s",
                        a.getFileName(), a.getStorageKey(), a.getMissCount()))
                .toList();
        return new PageResult<>(items, result.getTotalElements(), pageNumber, pageSize, result.hasNext());
    }

    @Transactional
    public LibraryOpsDtos.BatchResult cleanup(LibraryOpsDtos.CleanupRequest request, Long actorId) {
        String action = request.action() == null ? "" : request.action().toUpperCase(java.util.Locale.ROOT);
        if (!"IGNORE".equals(action) && !"REMOVE_INDEX".equals(action)) {
            throw new BizException(ErrorCode.COM_002, "action 仅支持 IGNORE/REMOVE_INDEX");
        }
        int succeeded = 0;
        List<LibraryOpsDtos.BatchResult.Failure> failed = new ArrayList<>();
        for (Long id : request.assetIds()) {
            Asset asset = assetRepository.findById(id).orElse(null);
            if (asset == null || asset.getStatus() != AssetStatus.MISSING
                    || !asset.getLibraryId().equals(request.libraryId())) {
                failed.add(new LibraryOpsDtos.BatchResult.Failure(id, ErrorCode.LIB_003.getCode()));
                continue;
            }
            if ("IGNORE".equals(action)) {
                asset.setMissingIgnored(true);
                assetRepository.save(asset);
            } else {
                assetRepository.delete(asset);
            }
            succeeded++;
        }
        events.publishEvent(AuditEvent.of(actorId, "MISSING_CLEANUP", "LIBRARY", request.libraryId()));
        return new LibraryOpsDtos.BatchResult(succeeded, failed);
    }
}