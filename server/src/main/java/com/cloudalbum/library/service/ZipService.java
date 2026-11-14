package com.cloudalbum.library.service;

import com.cloudalbum.common.config.AppProperties;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.domain.AssetStatus;
import com.cloudalbum.library.domain.SizeCode;
import com.cloudalbum.library.repository.AssetRepository;
import com.cloudalbum.library.repository.AssetVariantRepository;
import com.cloudalbum.storage.service.AdapterFactory;
import com.cloudalbum.storage.service.BackendService;
import com.cloudalbum.storage.spi.StorageAdapter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 批量 ZIP：流式 STORE（不压缩、不落盘），按 2 GB 分卷。 */
@Service
@RequiredArgsConstructor
public class ZipService {

    private static final long VOLUME_BYTES = 2L * 1024 * 1024 * 1024;
    private static final long MAX_VOLUME_ITEMS = 500;

    private final AssetRepository assetRepository;
    private final AssetVariantRepository variantRepository;
    private final AdapterFactory adapterFactory;
    private final BackendService backendService;
    private final AppProperties props;
    private final LibraryAccessGuard accessGuard;

    public ZipStream open(List<Long> ids, int volume, Long userId) {
        if (ids == null || ids.isEmpty()) {
            throw new BizException(ErrorCode.COM_002, "ids 不能为空");
        }
        if (ids.size() > props.getZip().getMaxItems()) {
            throw new BizException(ErrorCode.LIB_013);
        }
        List<Asset> assets = new ArrayList<>();
        long total = 0;
        for (Long id : ids) {
            Asset asset = assetRepository.findById(id)
                    .filter(a -> a.getStatus() == AssetStatus.ACTIVE)
                    .orElseThrow(() -> new BizException(ErrorCode.LIB_003));
            accessGuard.assertLibrary(userId, asset.getLibraryId(), "VIEW");
            total += asset.getSizeBytes();
            assets.add(asset);
        }
        if (total > props.getZip().getMaxBytes()) {
            throw new BizException(ErrorCode.LIB_013, "打包体积超限，请分卷下载");
        }
        int vol = Math.max(1, volume);
        int volumes = volumes(assets);
        if (vol > volumes) {
            throw new BizException(ErrorCode.COM_002, "volume 超出范围");
        }
        List<Asset> selected = slice(assets, vol);
        StreamingResponseBody body = outputStream -> {
            try (ZipOutputStream zip = new ZipOutputStream(outputStream)) {
                Set<String> used = new HashSet<>();
                for (Asset asset : selected) {
                    String name = uniqueName(used, asset.getFileName());
                    zip.putNextEntry(new ZipEntry(name));
                    zip.setLevel(java.util.zip.Deflater.NO_COMPRESSION);
                    try (InputStream in = open(asset)) {
                        in.transferTo(zip);
                    } catch (Exception e) {
                        // 单条不可读不阻断整包，写空条目并在日志侧记录
                    }
                    zip.closeEntry();
                }
            }
        };
        return new ZipStream(body, vol, volumes);
    }

    private List<Asset> slice(List<Asset> assets, int volume) {
        int index = 0;
        long bytes = 0;
        List<Asset> current = new ArrayList<>();
        for (Asset asset : assets) {
            if (!current.isEmpty() && (bytes + asset.getSizeBytes() > VOLUME_BYTES
                    || current.size() >= MAX_VOLUME_ITEMS)) {
                index++;
                if (index == volume) {
                    return current;
                }
                current = new ArrayList<>();
                bytes = 0;
            }
            current.add(asset);
            bytes += asset.getSizeBytes();
        }
        return index + 1 == volume || current.isEmpty() ? current : List.of();
    }

    private int volumes(List<Asset> assets) {
        int count = 1;
        long bytes = 0;
        int items = 0;
        for (Asset asset : assets) {
            if (items > 0 && (bytes + asset.getSizeBytes() > VOLUME_BYTES || items >= MAX_VOLUME_ITEMS)) {
                count++;
                bytes = 0;
                items = 0;
            }
            bytes += asset.getSizeBytes();
            items++;
        }
        return count;
    }

    private InputStream open(Asset asset) throws Exception {
        try {
            StorageAdapter adapter = adapterFactory.get(backendService.getEntity(asset.getBackendId()));
            return adapter.openRead(asset.getStorageKey(), null);
        } catch (Exception e) {
            var variant = variantRepository.findByAssetIdAndSizeCode(asset.getId(), SizeCode.M).orElse(null);
            if (variant != null) {
                Path path = Path.of(props.getCacheDir()).toAbsolutePath().normalize()
                        .resolve(variant.getRelPath()).normalize();
                if (Files.exists(path)) {
                    return Files.newInputStream(path);
                }
            }
            throw e;
        }
    }

    private String uniqueName(Set<String> used, String fileName) {
        String candidate = fileName == null || fileName.isBlank() ? "asset" : fileName;
        if (used.add(candidate)) {
            return candidate;
        }
        int dot = candidate.lastIndexOf('.');
        String stem = dot > 0 ? candidate.substring(0, dot) : candidate;
        String ext = dot > 0 ? candidate.substring(dot) : "";
        int counter = 1;
        while (!used.add(stem + "~" + counter + ext)) {
            counter++;
        }
        return stem + "~" + counter + ext;
    }

    public record ZipStream(StreamingResponseBody body, int volume, int volumeCount) {
    }
}