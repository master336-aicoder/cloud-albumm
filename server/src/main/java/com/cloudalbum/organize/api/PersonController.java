package com.cloudalbum.organize.api;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.security.CurrentUser;
import com.cloudalbum.organize.service.PersonService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/people")
@RequiredArgsConstructor
public class PersonController {

    private final PersonService personService;

    @GetMapping
    public ApiResponse<List<OrgDtos.PersonItem>> list(@RequestParam(required = false) Long libraryId,
                                                      @RequestParam(defaultValue = "false") boolean includeHidden,
                                                      @RequestParam(defaultValue = "false") boolean includeExcluded) {
        return ApiResponse.ok(personService.list(libraryId, includeHidden, includeExcluded));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ApiResponse<OrgDtos.PersonItem> update(@AuthenticationPrincipal CurrentUser user,
                                                  @PathVariable Long id,
                                                  @RequestBody OrgDtos.UpdatePersonRequest request) {
        return ApiResponse.ok(personService.update(id, request, user.id()));
    }

    @PostMapping("/merge")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN','EDITOR')")
    public ResponseEntity<ApiResponse<OrgDtos.PersonItem>> merge(@AuthenticationPrincipal CurrentUser user,
                                                                 @RequestBody OrgDtos.MergePeopleRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(personService.merge(request.sourceId(), request.targetId(), user.id())));
    }
}