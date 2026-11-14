package com.cloudalbum.vie.service;

import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.util.ByteRange;
import com.cloudalbum.indexing.thumbnail.ThumbnailService;
import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.domain.AssetVariant;
import com.cloudalbum.library.domain.SizeCode;
import com.cloudalbum.library.repository.AssetVariantRepository;
import com.cloudalbum.storage.service.AdapterFactory;
import com.cloudalbum.storage.service.BackendService;
import com.cloudalbum.storage.spi.StorageAdapter;
import com.cloudalbum.storage.spi.StorageException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 取流服务：原件优先，后端不可达时降级到 M 档预览图。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ContentService {

    private final AdapterFactory adapterFactory;
    private final BackendService backendService;
    private final AssetVariantRepository variantRepository;
    private final ThumbnailService thumbnailService;

    public StreamedContent open(Asset asset, ByteRange range) {
        try {
            StorageAdapter adapter = adapterFactory.get(backendService.getEntity(asset.getBackendId()));
            InputStream stream = adapter.openRead(asset.getStorageKey(), range);
            long length = range == null ? asset.getSizeBytes() : range.length();
            return new StreamedContent(stream, asset.getMime(), length, range != null, false);
        } catch (StorageException ex) {
            log.warn("original unavailable asset={} code={} fallback to preview", asset.getId(), ex.storageCode());
            AssetVariant preview = variantRepository.findByAssetIdAndSizeCode(asset.getId(), SizeCode.M).orElse(null);
            if (preview != null) {
                Path path = thumbnailService.resolve(preview);
                if (Files.exists(path)) {
                    try {
                        return new StreamedContent(Files.newInputStream(path), "image/jpeg",
                                Files.size(path), false, true);
                    } catch (Exception e) {
                        log.warn("preview open failed asset={}", asset.getId(), e);
                    }
                }
            }
            throw new BizException(ErrorCode.VIE_003, "原件不可用且无预览图");
        }
    }

    public record StreamedContent(InputStream stream, String mime, long length,
                                  boolean partial, boolean degraded) implements AutoCloseable {

        @Override
        public void close() throws Exception {
            stream.close();
        }
    }
}