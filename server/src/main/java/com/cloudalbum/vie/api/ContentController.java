package com.cloudalbum.vie.api;

import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.util.ByteRange;
import com.cloudalbum.common.util.HashUtil;
import com.cloudalbum.indexing.thumbnail.ThumbnailService;
import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.domain.AssetVariant;
import com.cloudalbum.library.domain.SizeCode;
import com.cloudalbum.library.service.AssetService;
import com.cloudalbum.vie.service.ContentService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 浏览取流：缩略图强缓存、原件 Range、下载 Content-Disposition。
 */
@RestController
@RequestMapping("/api/v1/assets")
@RequiredArgsConstructor
public class ContentController {

    private final AssetService assetService;
    private final ThumbnailService thumbnailService;
    private final ContentService contentService;

    @GetMapping("/{id}/thumb")
    public ResponseEntity<FileSystemResource> thumb(@PathVariable Long id,
                                                    @RequestParam(defaultValue = "s") String size,
                                                    @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        SizeCode code;
        try {
            code = SizeCode.parse(size);
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.VIE_005);
        }
        Asset asset = assetService.getEntity(id);
        AssetVariant variant = thumbnailService.ensure(asset, code);
        Path path = thumbnailService.resolve(variant);
        if (!Files.exists(path)) {
            throw new BizException(ErrorCode.VIE_001);
        }
        String version = asset.getContentHash() == null ? "id" + asset.getId() : HashUtil.short8(asset.getContentHash());
        String etag = "\"" + version + "-" + code.name().toLowerCase() + "\"";
        if (etag.equals(ifNoneMatch)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                    .eTag(etag)
                    .cacheControl(org.springframework.http.CacheControl.maxAge(java.time.Duration.ofDays(365)).cachePublic().immutable())
                    .build();
        }
        try {
            return ResponseEntity.ok()
                    .contentType(MediaType.IMAGE_JPEG)
                    .contentLength(Files.size(path))
                    .eTag(etag)
                    .header("X-Variant-Status", variant.getStatus().name())
                    .cacheControl(org.springframework.http.CacheControl.maxAge(java.time.Duration.ofDays(365)).cachePublic().immutable())
                    .body(new FileSystemResource(path));
        } catch (Exception e) {
            throw new BizException(ErrorCode.VIE_001);
        }
    }

    @GetMapping("/{id}/content")
    public ResponseEntity<StreamingResponseBody> content(
            @PathVariable Long id,
            @RequestParam(defaultValue = "original") String variant,
            @RequestHeader(value = HttpHeaders.RANGE, required = false) String rangeHeader) {
        if ("original".equalsIgnoreCase(variant)) {
            return stream(id, rangeHeader, false);
        }
        if ("m".equalsIgnoreCase(variant)) {
            Asset asset = assetService.getEntity(id);
            AssetVariant preview = thumbnailService.ensure(asset, SizeCode.M);
            Path path = thumbnailService.resolve(preview);
            if (!Files.exists(path)) {
                throw new BizException(ErrorCode.VIE_001);
            }
            try {
                long length = Files.size(path);
                StreamingResponseBody body = outputStream -> {
                    try {
                        Files.copy(path, outputStream);
                    } catch (java.io.IOException e) {
                        throw new java.io.IOException("stream failed", e);
                    }
                };
                return ResponseEntity.ok()
                        .contentType(MediaType.IMAGE_JPEG)
                        .contentLength(length)
                        .header("X-Variant-Status", preview.getStatus().name())
                        .body(body);
            } catch (Exception e) {
                throw new BizException(ErrorCode.VIE_001);
            }
        }
        throw new BizException(ErrorCode.VIE_005);
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<StreamingResponseBody> download(
            @PathVariable Long id,
            @RequestHeader(value = HttpHeaders.RANGE, required = false) String rangeHeader) {
        return stream(id, rangeHeader, true);
    }

    private ResponseEntity<StreamingResponseBody> stream(Long id, String rangeHeader, boolean download) {
        Asset asset = assetService.getEntity(id);
        ByteRange range = null;
        if (rangeHeader != null && !rangeHeader.isBlank()) {
            range = ByteRange.parse(rangeHeader, asset.getSizeBytes());
            if (range == null) {
                throw new BizException(ErrorCode.VIE_004);
            }
        }
        ContentService.StreamedContent content = contentService.open(asset, range);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(content.mime()));
        headers.setContentLength(content.length());
        headers.set(HttpHeaders.ACCEPT_RANGES, "bytes");
        if (content.partial()) {
            headers.set(HttpHeaders.CONTENT_RANGE,
                    "bytes " + range.startInclusive() + "-" + range.endInclusive() + "/" + asset.getSizeBytes());
        }
        if (content.degraded()) {
            headers.set("X-Degraded", "preview");
        }
        if (download) {
            headers.setContentDisposition(ContentDisposition.attachment()
                    .filename(asset.getFileName(), StandardCharsets.UTF_8).build());
        }
        StreamingResponseBody body = outputStream -> {
            try (content) {
                content.stream().transferTo(outputStream);
            } catch (Exception e) {
                throw new java.io.IOException("stream failed", e);
            }
        };
        return ResponseEntity.status(content.partial() ? HttpStatus.PARTIAL_CONTENT : HttpStatus.OK)
                .headers(headers).body(body);
    }
}