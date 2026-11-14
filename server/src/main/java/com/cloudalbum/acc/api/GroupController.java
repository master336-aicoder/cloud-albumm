package com.cloudalbum.acc.api;

import com.cloudalbum.acc.service.GroupService;
import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.security.CurrentUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/groups")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('OWNER','ADMIN')")
public class GroupController {

    private final GroupService groupService;

    @GetMapping
    public ApiResponse<List<AdminDtos.GroupItem>> list() {
        return ApiResponse.ok(groupService.list());
    }

    @PostMapping
    public ResponseEntity<ApiResponse<AdminDtos.GroupItem>> create(@AuthenticationPrincipal CurrentUser user,
                                                                   @Valid @RequestBody AdminDtos.CreateGroupRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(groupService.create(request, user.id())));
    }

    @GetMapping("/{id}/members")
    public ApiResponse<List<AdminDtos.MemberItem>> members(@PathVariable Long id) {
        return ApiResponse.ok(groupService.members(id));
    }

    @PostMapping("/{id}/members")
    public ApiResponse<AdminDtos.MemberItem> addMember(@AuthenticationPrincipal CurrentUser user,
                                                       @PathVariable Long id,
                                                       @RequestBody AdminDtos.AddMemberRequest request) {
        return ApiResponse.ok(groupService.addMember(id, request, user.id()));
    }

    @DeleteMapping("/{id}/members/{userId}")
    public ApiResponse<Void> removeMember(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id,
                                          @PathVariable Long userId) {
        groupService.removeMember(id, userId, user.id());
        return ApiResponse.ok();
    }
}