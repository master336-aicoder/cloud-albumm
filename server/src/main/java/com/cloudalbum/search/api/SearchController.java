package com.cloudalbum.search.api;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.api.PageResult;
import com.cloudalbum.common.security.CurrentUser;
import com.cloudalbum.library.api.TimelineItemDto;
import com.cloudalbum.search.service.QueryParser;
import com.cloudalbum.search.service.SearchService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/search")
@RequiredArgsConstructor
public class SearchController {

    private final SearchService searchService;

    @GetMapping
    public ApiResponse<PageResult<TimelineItemDto>> search(
            @AuthenticationPrincipal CurrentUser user,
            @RequestParam(defaultValue = "") String q,
            @RequestParam(required = false) Long libraryId,
            @RequestParam(required = false) String libraryIds,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) String camera,
            @RequestParam(required = false) String lens,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) String country,
            @RequestParam(required = false) List<Long> tagId,
            @RequestParam(required = false) Long personId,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) Boolean fav,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "60") int size) {
        var spec = QueryParser.parse(q, libraryId, libraryIds, from, to, camera, lens, city, country,
                tagId, personId, type, fav, sort, user.id(), page, size);
        return ApiResponse.ok(searchService.search(spec));
    }

    @GetMapping("/suggest")
    public ApiResponse<Map<String, List<String>>> suggest(@RequestParam(defaultValue = "") String q) {
        return ApiResponse.ok(searchService.suggest(q));
    }
}