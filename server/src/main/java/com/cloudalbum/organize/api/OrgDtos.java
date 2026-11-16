package com.cloudalbum.organize.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class OrgDtos {

    private OrgDtos() {
    }

    public record AlbumItem(Long id, String name, Long libraryId, Long parentId, String description,
                            Long coverAssetId, long assetCount, boolean smart, String kind, Instant createdAt) {
    }

    public record CreateAlbumRequest(@NotBlank @Size(max = 128) String name, @NotNull Long libraryId,
                                     @Size(max = 1024) String description, Long parentId,
                                     Boolean isSmart, Map<String, Object> rule, String kind) {
    }

    public record UpdateAlbumRequest(@Size(max = 128) String name, @Size(max = 1024) String description,
                                     Long coverAssetId, Long parentId) {
    }

    public record AlbumAssetsRequest(@NotEmpty List<Long> assetIds) {
    }

    public record AlbumAssetsResult(int added, int skipped) {
    }

    public record TagItem(Long id, String name, Long libraryId, Long parentId, String color, long count) {
    }

    public record CreateTagRequest(@NotBlank @Size(max = 64) String name, @NotNull Long libraryId,
                                   Long parentId, @Size(max = 16) String color) {
    }

    public record TagAssetsRequest(List<Long> tagIds, List<String> names) {
    }

    public record PersonItem(Long id, String name, Long libraryId, Long coverAssetId, int assetCount,
                             String coverUrl, int faceCount, boolean hidden, boolean excluded, int needsReview) {
    }

    public record UpdatePersonRequest(@Size(max = 64) String name, Boolean hidden, Boolean excluded) {
    }

    public record MergePeopleRequest(@NotNull Long sourceId, @NotNull Long targetId) {
    }

    public record CommentItem(Long id, Long assetId, Long userId, String userName, String content,
                              Instant createdAt) {
    }

    public record CommentRequest(@NotBlank @Size(max = 1024) String content) {
    }

    public record ReactionState(String kind, long count, boolean liked) {
    }

    public record FavoriteState(boolean favorite) {
    }

    public record DuplicateAsset(Long id, String path, long sizeBytes) {
    }

    public record DuplicateGroup(String reason, DuplicateAsset keeper, List<DuplicateAsset> copies,
                                 long reclaimBytes, Integer distance) {
    }

    /** 一键确认：只传入要删除的副本 ID（keeper 由前端保留）。 */
    public record DuplicateResolveRequest(@jakarta.validation.constraints.NotEmpty List<Long> assetIds) {
    }

    public record DuplicateResolveResult(int deleted, int skipped, long reclaimBytes) {
    }

    public record SavedSearchItem(Long id, String name, Map<String, Object> query, Instant createdAt) {
    }

    public record SavedSearchRequest(@NotBlank @Size(max = 128) String name,
                                     @NotNull Map<String, Object> query) {
    }
}