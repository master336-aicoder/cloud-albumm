package com.cloudalbum.tree.api;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.security.CurrentUser;
import com.cloudalbum.tree.service.TreeService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/tree")
@RequiredArgsConstructor
public class TreeController {

    private final TreeService treeService;

    @GetMapping("/{source}")
    public ApiResponse<TreeDtos.TreePage> children(@PathVariable String source,
                                                   @RequestParam(required = false) String parent,
                                                   @RequestParam(defaultValue = "200") int limit,
                                                   @RequestParam(required = false) String cursor,
                                                   @RequestParam(defaultValue = "false") boolean includeStat) {
        return ApiResponse.ok(treeService.children(source, parent, limit, cursor, includeStat));
    }

    @GetMapping("/path")
    public ApiResponse<List<TreeDtos.TreeNode>> path(@RequestParam String id) {
        return ApiResponse.ok(treeService.path(id));
    }

    @GetMapping("/search")
    public ApiResponse<TreeDtos.TreeSearch> search(@RequestParam String source,
                                                   @RequestParam(defaultValue = "") String q,
                                                   @RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(treeService.search(source, q, limit));
    }

    @PostMapping("/move")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ApiResponse<TreeDtos.MoveResponse> move(@AuthenticationPrincipal CurrentUser user,
                                                   @Valid @RequestBody TreeDtos.MoveRequest request) {
        return ApiResponse.ok(treeService.move(request));
    }

    @PostMapping("/mkdir")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ApiResponse<TreeDtos.TreeNode> mkdir(@Valid @RequestBody TreeDtos.MkdirRequest request) {
        return ApiResponse.ok(treeService.mkdir(request));
    }

    @PostMapping("/delete")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ApiResponse<Void> delete(@Valid @RequestBody TreeDtos.DeleteRequest request) {
        treeService.delete(request);
        return ApiResponse.ok();
    }

    @PostMapping("/copy")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ApiResponse<TreeDtos.TreeNode> copy(@Valid @RequestBody TreeDtos.CopyRequest request) {
        return ApiResponse.ok(treeService.copy(request));
    }
}