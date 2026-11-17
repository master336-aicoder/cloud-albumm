package com.cloudalbum.ai.face;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.security.CurrentUser;
import com.cloudalbum.organize.api.OrgDtos;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class FaceController {

    private final FaceService faceService;
    private final FaceModelDiagnosticsService diagnostics;

    @PostMapping("/ai:face-index")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ResponseEntity<ApiResponse<FaceDtos.TaskResponse>> index(@AuthenticationPrincipal CurrentUser user,
                                                                    @RequestBody FaceDtos.FaceIndexRequest request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(ApiResponse.ok(faceService.index(user.id(), request)));
    }

    @PostMapping("/ai:face-cluster")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ResponseEntity<ApiResponse<FaceDtos.TaskResponse>> cluster(@AuthenticationPrincipal CurrentUser user,
                                                                      @RequestBody FaceDtos.FaceClusterRequest request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(ApiResponse.ok(faceService.cluster(user.id(), request)));
    }

    @GetMapping("/ai/models")
    public ApiResponse<List<FaceDtos.ModelStatus>> models() {
        return ApiResponse.ok(diagnostics.models());
    }

    @GetMapping("/assets/{assetId}/faces")
    public ApiResponse<List<FaceDtos.FaceItem>> faces(@PathVariable Long assetId) {
        return ApiResponse.ok(faceService.facesOfAsset(assetId));
    }

    @PostMapping("/people/{id}:split")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ApiResponse<OrgDtos.PersonItem> split(@AuthenticationPrincipal CurrentUser user,
                                                 @PathVariable Long id,
                                                 @RequestBody FaceDtos.SplitRequest request) {
        return ApiResponse.ok(faceService.split(id, request.faceIds(), user.id()));
    }

    @PostMapping("/people/{id}:reset")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ApiResponse<Void> reset(@PathVariable Long id) {
        faceService.reset(id);
        return ApiResponse.ok();
    }
}