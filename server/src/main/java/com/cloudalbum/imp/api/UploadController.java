package com.cloudalbum.imp.api;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.security.CurrentUser;
import com.cloudalbum.imp.service.UploadService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
public class UploadController {

    private final UploadService uploadService;

    @PostMapping("/uploads")
    public ResponseEntity<ApiResponse<UploadDtos.CreateUploadResponse>> create(
            @AuthenticationPrincipal CurrentUser user,
            @Valid @RequestBody UploadDtos.CreateUploadRequest request) {
        UploadDtos.CreateUploadResponse response = uploadService.create(user.id(), request);
        return ResponseEntity.status(response.instant() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(ApiResponse.ok(response));
    }

    @PutMapping(value = "/uploads/{id}/chunks/{index}", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public ResponseEntity<Void> putChunk(@AuthenticationPrincipal CurrentUser user, @PathVariable String id,
                                         @PathVariable int index, HttpServletRequest request)
            throws java.io.IOException {
        uploadService.putChunk(user.id(), id, index, request.getInputStream());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/uploads/{id}:resume")
    public ApiResponse<UploadDtos.ResumeResponse> resume(@AuthenticationPrincipal CurrentUser user,
                                                         @PathVariable String id) {
        return ApiResponse.ok(uploadService.resume(user.id(), id));
    }

    @GetMapping("/uploads/{id}")
    public ApiResponse<UploadDtos.UploadStatus> status(@AuthenticationPrincipal CurrentUser user,
                                                       @PathVariable String id) {
        return ApiResponse.ok(uploadService.status(user.id(), id));
    }

    @PostMapping("/uploads/{id}:complete")
    public ApiResponse<UploadDtos.CompleteResponse> complete(@AuthenticationPrincipal CurrentUser user,
                                                             @PathVariable String id,
                                                             @RequestBody(required = false) UploadDtos.CompleteRequest request) {
        return ApiResponse.ok(uploadService.complete(user.id(), id, request == null ? null : request.sha256()));
    }

    @DeleteMapping("/uploads/{id}")
    public ApiResponse<Void> cancel(@AuthenticationPrincipal CurrentUser user, @PathVariable String id) {
        uploadService.cancel(user.id(), id);
        return ApiResponse.ok();
    }

    @PostMapping("/ingest/local")
    public ApiResponse<UploadDtos.IngestResponse> ingest(@AuthenticationPrincipal CurrentUser user,
                                                         @Valid @RequestBody UploadDtos.IngestRequest request) {
        return ApiResponse.ok(uploadService.ingest(user.id(), request));
    }
}