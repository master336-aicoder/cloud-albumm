package com.cloudalbum.ai.api;

import com.cloudalbum.ai.service.AiService;
import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.security.CurrentUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class AiController {

    private final AiService aiService;

    public record AnalyzeRequest(Long libraryId, List<String> kinds) {
    }

    @PostMapping("/ai:analyze")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> analyze(@AuthenticationPrincipal CurrentUser user,
                                                                    @Valid @RequestBody AnalyzeRequest request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(ApiResponse.ok(aiService.analyze(user.id(), request.libraryId(), request.kinds())));
    }

    @GetMapping("/ai/search")
    public ApiResponse<Map<String, Object>> search(@RequestParam(defaultValue = "") String q) {
        return ApiResponse.ok(aiService.search(q));
    }
}