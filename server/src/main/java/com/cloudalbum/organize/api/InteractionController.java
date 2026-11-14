package com.cloudalbum.organize.api;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.security.CurrentUser;
import com.cloudalbum.organize.service.InteractionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class InteractionController {

    private final InteractionService interactionService;

    @PutMapping("/assets/{id}/favorite")
    public ApiResponse<OrgDtos.FavoriteState> favorite(@AuthenticationPrincipal CurrentUser user,
                                                       @PathVariable Long id) {
        return ApiResponse.ok(interactionService.favorite(user.id(), id, true));
    }

    @DeleteMapping("/assets/{id}/favorite")
    public ApiResponse<OrgDtos.FavoriteState> unfavorite(@AuthenticationPrincipal CurrentUser user,
                                                         @PathVariable Long id) {
        return ApiResponse.ok(interactionService.favorite(user.id(), id, false));
    }

    @GetMapping("/assets/{id}/comments")
    public ApiResponse<List<OrgDtos.CommentItem>> comments(@PathVariable Long id,
                                                           @RequestParam(defaultValue = "1") int page,
                                                           @RequestParam(defaultValue = "50") int size) {
        return ApiResponse.ok(interactionService.comments(id, page, size));
    }

    @PostMapping("/assets/{id}/comments")
    public ApiResponse<OrgDtos.CommentItem> comment(@AuthenticationPrincipal CurrentUser user,
                                                    @PathVariable Long id,
                                                    @Valid @RequestBody OrgDtos.CommentRequest request) {
        return ApiResponse.ok(interactionService.comment(user.id(), id, request.content()));
    }

    @DeleteMapping("/comments/{id}")
    public ApiResponse<Void> deleteComment(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id) {
        interactionService.deleteComment(id, user.id(), user.isOwner());
        return ApiResponse.ok();
    }

    @PutMapping("/assets/{id}/reactions/{kind}")
    public ApiResponse<OrgDtos.ReactionState> react(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id,
                                                    @PathVariable String kind) {
        return ApiResponse.ok(interactionService.react(user.id(), id, kind, true));
    }

    @DeleteMapping("/assets/{id}/reactions/{kind}")
    public ApiResponse<OrgDtos.ReactionState> unreact(@AuthenticationPrincipal CurrentUser user,
                                                      @PathVariable Long id, @PathVariable String kind) {
        return ApiResponse.ok(interactionService.react(user.id(), id, kind, false));
    }
}